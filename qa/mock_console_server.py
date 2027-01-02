#!/usr/bin/env python3
"""Disposable loopback static + synthetic WebSocket console server for browser QA recording.

Serves the built frontend (`client/dist`) and a synthetic `/ws` console endpoint strictly on 127.0.0.1.
No real network access, credentials, or remote hosts are ever contacted.
"""
import argparse, asyncio, base64, hashlib, json, mimetypes, struct
from pathlib import Path

WS_MAGIC = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"


def ws_frame(payload: bytes, opcode: int = 1) -> bytes:
    n = len(payload)
    header = bytearray([0x80 | opcode])
    if n < 126:
        header.append(n)
    elif n < 65536:
        header.append(126)
        header.extend(struct.pack("!H", n))
    else:
        header.append(127)
        header.extend(struct.pack("!Q", n))
    return bytes(header) + payload


async def ws_read(reader: asyncio.StreamReader):
    try:
        hdr = await reader.readexactly(2)
    except asyncio.IncompleteReadError:
        return None, None
    opcode = hdr[0] & 0x0F
    masked = (hdr[1] & 0x80) != 0
    length = hdr[1] & 0x7F
    if length == 126:
        length = struct.unpack("!H", await reader.readexactly(2))[0]
    elif length == 127:
        length = struct.unpack("!Q", await reader.readexactly(8))[0]
    mask = await reader.readexactly(4) if masked else b""
    data = bytearray(await reader.readexactly(length))
    if masked:
        for i in range(length):
            data[i] ^= mask[i & 3]
    return opcode, bytes(data)


class QaConsoleServer:
    def __init__(self, dist: Path, lang: str = "zh"):
        self.dist = dist.resolve()
        self.lang = lang
        self.active_ws: list[asyncio.StreamWriter] = []
        self.active_ch: int = 1
        self.mic_packets_received = 0

    async def broadcast_event(self, event: dict):
        msg = json.dumps({"type": "event", "ch": self.active_ch, "event": event}, ensure_ascii=False).encode("utf-8")
        frame = ws_frame(msg, opcode=1)
        dead = []
        for w in list(self.active_ws):
            try:
                w.write(frame)
                await w.drain()
            except Exception:
                dead.append(w)
        for w in dead:
            if w in self.active_ws:
                self.active_ws.remove(w)

    async def handle(self, reader: asyncio.StreamReader, writer: asyncio.StreamWriter):
        try:
            raw = await reader.readuntil(b"\r\n\r\n")
        except Exception:
            writer.close()
            return
        lines = raw.decode("iso-8859-1", "replace").split("\r\n")
        if not lines or " " not in lines[0]:
            writer.close()
            return
        method, target, *_ = lines[0].split(" ")
        path = target.split("?", 1)[0]
        headers = {}
        for line in lines[1:]:
            if ":" in line:
                k, v = line.split(":", 1)
                headers[k.strip().lower()] = v.strip()

        if path == "/ws" and headers.get("upgrade", "").lower() == "websocket":
            await self.handle_ws(reader, writer, headers)
            return

        if method == "POST" and path == "/__qa/mic_state":
            clen = int(headers.get("content-length", "0"))
            body = await reader.readexactly(clen) if clen > 0 else b"{}"
            req = json.loads(body.decode("utf-8"))
            await self.broadcast_event({
                "type": "mic",
                "state": req.get("state", "ready"),
                "detail": req.get("detail"),
            })
            resp = json.dumps({"ok": True, "micPackets": self.mic_packets_received}).encode("utf-8")
            await self.send_http(writer, 200, "application/json", resp)
            writer.close()
            return

        if method == "GET" and path == "/__qa/stats":
            resp = json.dumps({"micPackets": self.mic_packets_received}).encode("utf-8")
            await self.send_http(writer, 200, "application/json", resp)
            writer.close()
            return

        # Static files from built client/dist
        rel = "index.html" if path in ("", "/") else path.lstrip("/")
        file_path = (self.dist / rel).resolve()
        if not file_path.is_relative_to(self.dist) or not file_path.is_file():
            file_path = self.dist / "index.html"
        ctype, _ = mimetypes.guess_type(str(file_path))
        if file_path.suffix == ".wasm":
            ctype = "application/wasm"
        elif file_path.suffix == ".js":
            ctype = "application/javascript; charset=utf-8"
        elif not ctype:
            ctype = "application/octet-stream"
        await self.send_http(writer, 200, ctype, file_path.read_bytes())
        writer.close()

    async def send_http(self, writer: asyncio.StreamWriter, status: int, ctype: str, body: bytes):
        reason = "OK" if status == 200 else "Error"
        head = (
            f"HTTP/1.1 {status} {reason}\r\n"
            f"Content-Type: {ctype}\r\n"
            f"Content-Length: {len(body)}\r\n"
            f"Cache-Control: no-store\r\n"
            f"Connection: close\r\n\r\n"
        ).encode("ascii")
        writer.write(head + body)
        await writer.drain()

    async def handle_ws(self, reader: asyncio.StreamReader, writer: asyncio.StreamWriter, headers: dict):
        key = headers.get("sec-websocket-key", "")
        accept = base64.b64encode(hashlib.sha1((key + WS_MAGIC).encode("ascii")).digest()).decode("ascii")
        handshake = (
            "HTTP/1.1 101 Switching Protocols\r\n"
            "Upgrade: websocket\r\n"
            "Connection: Upgrade\r\n"
            f"Sec-WebSocket-Accept: {accept}\r\n\r\n"
        ).encode("ascii")
        writer.write(handshake)
        await writer.drain()
        self.active_ws.append(writer)

        async def send_json(obj: dict):
            writer.write(ws_frame(json.dumps(obj, ensure_ascii=False).encode("utf-8"), opcode=1))
            await writer.drain()

        await send_json({"type": "server", "state": {"state": "connected"}})
        try:
            while True:
                opcode, data = await ws_read(reader)
                if opcode is None or opcode == 8:
                    break
                if opcode == 9:
                    writer.write(ws_frame(data or b"", opcode=10))
                    await writer.drain()
                    continue
                if opcode == 2:
                    # Binary frame from console worker (e.g. mic packet type=2)
                    if data and data[0] == 2:
                        self.mic_packets_received += 1
                    continue
                if opcode != 1:
                    continue
                msg = json.loads(data.decode("utf-8"))
                cmd = msg.get("cmd")
                req_id = msg.get("id")
                if cmd == "ping" and req_id is not None:
                    await send_json({"type": "reply", "id": req_id, "ok": None})
                elif cmd == "appInfo" and req_id is not None:
                    await send_json({
                        "type": "reply",
                        "id": req_id,
                        "ok": {
                            "version": "0.6.2",
                            "server": "127.0.0.1:4433",
                            "pinned": False,
                            "hostname": "QA-Controller",
                            "lang": self.lang,
                        },
                    })
                elif cmd == "connect" and req_id is not None:
                    ch = int(msg.get("ch", 1))
                    self.active_ch = ch
                    code = str(msg.get("code", "123456"))
                    await send_json({
                        "type": "reply",
                        "id": req_id,
                        "ok": {
                            "sid": 1,
                            "code": code,
                            "hostName": "QA-Windows-PC",
                            "hostOs": "Windows 11",
                            "resume": [1] * 16,
                            "hostKey": "ab" * 32,
                            "safety": "482 913",
                        },
                    })
                    await asyncio.sleep(0.08)
                    await send_json({
                        "type": "event",
                        "ch": ch,
                        "event": {
                            "type": "hello",
                            "hostname": "QA-Windows-PC",
                            "os": "Windows 11",
                            "version": "0.6.2",
                            "displays": [{"index": 0, "name": "Primary", "x": 0, "y": 0, "width": 1920, "height": 1080, "primary": True}],
                            "current": 0,
                            "shown": [0],
                            "maxStreams": 1,
                            "codecs": ["h264"],
                            "platform": "windows",
                            "touch": False,
                            "actions": [],
                        },
                    })
                    await send_json({
                        "type": "event",
                        "ch": ch,
                        "event": {"type": "mic", "state": "ready", "detail": None},
                    })
                elif cmd == "mic":
                    enabled = bool(msg.get("enabled"))
                    if enabled:
                        await send_json({
                            "type": "event",
                            "ch": self.active_ch,
                            "event": {"type": "mic", "state": "preparing", "detail": None},
                        })
                    else:
                        await send_json({
                            "type": "event",
                            "ch": self.active_ch,
                            "event": {"type": "mic", "state": "ready", "detail": None},
                        })
                elif req_id is not None:
                    await send_json({"type": "reply", "id": req_id, "ok": None})
        except Exception:
            pass
        finally:
            if writer in self.active_ws:
                self.active_ws.remove(writer)
            writer.close()


async def serve(dist: Path, port: int, lang: str):
    srv = QaConsoleServer(dist, lang)
    server = await asyncio.start_server(srv.handle, "127.0.0.1", port)
    print(f"QA mock console serving {dist} on http://127.0.0.1:{port}/", flush=True)
    async with server:
        await server.serve_forever()


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--dist", type=Path, required=True)
    p.add_argument("--port", type=int, default=1420)
    p.add_argument("--lang", default="zh")
    a = p.parse_args()
    asyncio.run(serve(a.dist, a.port, a.lang))


if __name__ == "__main__":
    main()
