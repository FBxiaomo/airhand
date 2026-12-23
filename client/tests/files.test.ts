// 剪贴板里的文件（src/lib/files.ts）：粘贴键、内存里拼的 ZIP
import assert from "node:assert/strict";
import { test } from "node:test";
import { crc32, isPasteKey, ZipWriter, LocalFiles, download } from "../src/lib/files.ts";

test("粘贴键：Ctrl+V、⌘V、Shift+Insert，别的组合不算", () => {
  const key = (code: string, mods: Partial<KeyboardEvent> = {}) =>
    ({ code, ctrlKey: false, metaKey: false, altKey: false, shiftKey: false, ...mods }) as KeyboardEvent;
  assert.ok(isPasteKey(key("KeyV", { ctrlKey: true })));
  assert.ok(isPasteKey(key("KeyV", { metaKey: true })));
  assert.ok(isPasteKey(key("Insert", { shiftKey: true })));
  assert.ok(!isPasteKey(key("KeyV")));
  assert.ok(!isPasteKey(key("KeyV", { ctrlKey: true, altKey: true })));
  assert.ok(!isPasteKey(key("KeyC", { ctrlKey: true })));
});

test("CRC-32 和标准的一样", () => {
  const enc = new TextEncoder();
  assert.equal(crc32([enc.encode("123456789")]), 0xcbf43926);
  // 分成几段算的和整段一样
  assert.equal(crc32([enc.encode("1234"), enc.encode("56789")]), 0xcbf43926);
  assert.equal(crc32([]), 0);
});

test("ZIP：本地头、中央目录、结尾的偏移和个数对得上，名字是 UTF-8", async () => {
  const zip = new ZipWriter();
  zip.dir("文件夹");
  zip.file("文件夹/a.txt", [new TextEncoder().encode("hello")], Date.UTC(2024, 0, 2, 3, 4, 6));
  const bytes = new Uint8Array(await zip.finish().arrayBuffer());
  const dv = new DataView(bytes.buffer);
  assert.equal(dv.getUint32(0, true), 0x04034b50);
  // 第 11 位：UTF-8
  assert.equal(dv.getUint16(6, true) & 0x0800, 0x0800);
  const end = bytes.length - 22;
  assert.equal(dv.getUint32(end, true), 0x06054b50);
  assert.equal(dv.getUint16(end + 10, true), 2);
  const cdSize = dv.getUint32(end + 12, true);
  const cdOffset = dv.getUint32(end + 16, true);
  assert.equal(cdOffset + cdSize, end);
  assert.equal(dv.getUint32(cdOffset, true), 0x02014b50);
  // 第二个条目（文件）：中央目录里记着它的本地头在哪、CRC
  const nameLen = dv.getUint16(cdOffset + 28, true);
  const second = cdOffset + 46 + nameLen;
  assert.equal(dv.getUint32(second + 16, true), crc32([new TextEncoder().encode("hello")]));
  const local = dv.getUint32(second + 42, true);
  assert.equal(dv.getUint32(local, true), 0x04034b50);
  const n = dv.getUint16(local + 26, true);
  assert.equal(new TextDecoder().decode(bytes.subarray(local + 30, local + 30 + n)), "文件夹/a.txt");
  assert.equal(new TextDecoder().decode(bytes.subarray(local + 30 + n, local + 30 + n + 5)), "hello");
});

test("explicit picker exposes only selected file names; duplicate and invalid names are not offers", async () => {
  const files = LocalFiles.fromFiles([new File(["a"], "same.txt"), new File(["b"], "same.txt"),
    new File(["x"], "../bad"), new File(["z"], "ok.txt")])!;
  assert.deepEqual(files.items().map((v) => v.path), [["same.txt"], ["ok.txt"]]);
  assert.equal(new TextDecoder().decode(await files.read(["same.txt"], 0, 1)), "a");
  await assert.rejects(files.read(["absent.txt"], 0, 1), (e) => e === "notFound");
});

test("download cancellation aborts current writer and closes remote read even before reply", async () => {
  const before = Object.getOwnPropertyDescriptor(globalThis, "window");
  let aborts = 0, writes = 0, commits = 0, closes = 0;
  let release!: (v: Uint8Array) => void, started!: () => void;
  const ready = new Promise<void>((r) => { started = r; });
  Object.defineProperty(globalThis, "window", { configurable: true, value: {
    showSaveFilePicker: async () => ({
      createWritable: async () => ({
        write: async () => { writes++; }, close: async () => { commits++; }, abort: async () => { aborts++; },
      }),
    }),
  } });
  const api = {
    remoteRead: () => new Promise<Uint8Array>((r) => { release = r; started(); }),
    remoteClose: () => { closes++; },
  } as any;
  try {
    const controller = new AbortController();
    const result = download(api, 1, 1, [{ path: ["a.txt"], kind: "file", size: 1, mtime: null }], () => {}, controller.signal);
    await ready;
    controller.abort();
    assert.equal(await result, false);
    release(new Uint8Array([1]));
    await new Promise((r) => setTimeout(r, 0));
    assert.deepEqual([writes, commits, aborts, closes], [0, 0, 1, 1]);
  } finally {
    if (before) Object.defineProperty(globalThis, "window", before);
    else Reflect.deleteProperty(globalThis, "window");
  }
});

test("multiple file download uses a fresh folder and leaves preexisting files untouched", async () => {
  const before = Object.getOwnPropertyDescriptor(globalThis, "window");
  const miss = () => new DOMException("not found", "NotFoundError");
  class Dir {
    dirs = new Map<string, Dir>();
    files = new Map<string, number[]>();
    async getDirectoryHandle(name: string, opts?: { create: boolean }) {
      if (this.files.has(name)) throw new DOMException("file exists", "TypeMismatchError");
      if (!this.dirs.has(name)) {
        if (!opts?.create) throw miss();
        this.dirs.set(name, new Dir());
      }
      return this.dirs.get(name)!;
    }
    async getFileHandle(name: string, opts?: { create: boolean }) {
      if (this.dirs.has(name)) throw new DOMException("directory exists", "TypeMismatchError");
      if (!this.files.has(name)) {
        if (!opts?.create) throw miss();
        this.files.set(name, []);
      }
      return { createWritable: async () => {
        const bytes: number[] = [];
        return { write: async (v: Uint8Array) => { bytes.push(...v); },
          close: async () => { this.files.set(name, bytes); }, abort: async () => {} };
      } };
    }
  }
  const parent = new Dir();
  const existing = await parent.getDirectoryHandle("Airhand files", { create: true });
  existing.files.set("a.txt", [99]);
  parent.files.set("Airhand files (2)", [77]);
  Object.defineProperty(globalThis, "window", { configurable: true, value: { showDirectoryPicker: async () => parent } });
  const api = { remoteRead: async () => new Uint8Array([7]), remoteClose() {} } as any;
  try {
    assert.equal(await download(api, 1, 1, ["a.txt", "b.txt"].map((name) =>
      ({ path: [name], kind: "file", size: 1, mtime: null })), () => {}), true);
    assert.deepEqual(existing.files.get("a.txt"), [99]);
    assert.deepEqual(parent.files.get("Airhand files (2)"), [77]);
    assert.deepEqual(parent.dirs.get("Airhand files (3)")!.files.get("a.txt"), [7]);
    assert.deepEqual(parent.dirs.get("Airhand files (3)")!.files.get("b.txt"), [7]);
  } finally {
    if (before) Object.defineProperty(globalThis, "window", before);
    else Reflect.deleteProperty(globalThis, "window");
  }
});

test("transient IO failure reopens at the last written chunk, never duplicates data", async () => {
  const before = Object.getOwnPropertyDescriptor(globalThis,"window");
  const chunks: number[] = [], offsets: number[] = [], closed: number[] = [];
  let tries=0, commits=0, aborts=0;
  Object.defineProperty(globalThis,"window",{configurable:true,value:{
    showSaveFilePicker: async (options:any) => {
      assert.equal(options.suggestedName,"one.bin");
      return {createWritable:async()=>({write:async(c:Uint8Array)=>chunks.push(...c),close:async()=>{commits++},abort:async()=>{aborts++}})};
    },
  }});
  const api={
    remoteRead: async (_sid:number,_clip:number,_file:number,_path:string[],_size:number,_mtime:number,offset:number)=>{
      offsets.push(offset); tries++;
      if(tries===2)throw "io"; return new Uint8Array(offset===0?[1,2]:[3,4]);
    },remoteClose:(_sid:number,id:number)=>closed.push(id),
  } as any;
  try{
    assert.equal(await download(api,1,8,[{path:["folder","one.bin"],kind:"file",size:4,mtime:null}],()=>{}),true);
    assert.deepEqual(offsets,[0,2,2]);assert.deepEqual(chunks,[1,2,3,4]);
    assert.equal(new Set(closed).size,2);assert.deepEqual([commits,aborts],[1,0]);
  }finally{if(before)Object.defineProperty(globalThis,"window",before);else Reflect.deleteProperty(globalThis,"window");}
});
test("revoked or oversized replies never retry or commit a partial download", async () => {
  const before=Object.getOwnPropertyDescriptor(globalThis,"window");
  let writes=0,commits=0,aborts=0,reads=0;
  Object.defineProperty(globalThis,"window",{configurable:true,value:{showSaveFilePicker:async()=>({createWritable:async()=>({write:async()=>{writes++},close:async()=>{commits++},abort:async()=>{aborts++}})})}});
  const item={path:["one.bin"],kind:"file" as const,size:1,mtime:null};
  try{
    const api={remoteRead:async()=>{reads++;throw "expired"},remoteClose(){}} as any;
    await assert.rejects(download(api,1,1,[item],()=>{}),e=>e==="expired");
    assert.equal(reads,1);
    api.remoteRead=async()=>{reads++;return new Uint8Array([1,2])};
    await assert.rejects(download(api,1,1,[item],()=>{}),e=>e==="io");
    assert.deepEqual([writes,commits,aborts,reads],[0,0,2,2]);
  }finally{if(before)Object.defineProperty(globalThis,"window",before);else Reflect.deleteProperty(globalThis,"window");}
});
