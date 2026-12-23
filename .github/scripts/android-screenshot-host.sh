#!/usr/bin/env bash
# An isolated desktop and relay on a fresh GitHub runner; never a user's desktop.
set -euo pipefail
: "${QA_DIR:?}" "${QA_HOST_CONFIG:?}" "${GITHUB_ENV:?}"
umask 077
mkdir -p "$QA_DIR"/{bin,relay}
downloads="$QA_DIR/downloads"
sudo apt-get -qq update
sudo apt-get -y -qq --no-install-recommends install \
  "$downloads/Airhand_0.5.8-rc.5_linux-x64.deb" xvfb xauth dbus-x11 openbox x11-utils x11-xserver-utils xfonts-base acl iptables
tar -xzf "$downloads/airhand-server_0.5.8-rc.5_linux-x64.tar.gz" --strip-components=1 -C "$QA_DIR/bin" \
  --no-same-owner --no-same-permissions airhand-server_0.5.8-rc.5_linux-x64/airhand-server
env -i PATH=/usr/bin:/bin AIRHAND_LISTEN=127.0.0.1:4433 \
  AIRHAND_CERT="$QA_DIR/relay/cert.pem" AIRHAND_KEY="$QA_DIR/relay/key.pem" AIRHAND_DB="$QA_DIR/relay/state.sqlite" \
  "$QA_DIR/bin/airhand-server" >"$QA_DIR/relay.log" 2>&1 </dev/null &
relay=$!
echo "$relay" > "$QA_DIR/relay.pid"
for _ in $(seq 1 50); do
  kill -0 "$relay" || { echo "::error::QA relay exited"; exit 1; }
  [[ -s "$QA_DIR/relay/cert.pem" ]] && break
  sleep .2
done
fp="$(openssl x509 -in "$QA_DIR/relay/cert.pem" -outform DER | sha256sum | cut -d' ' -f1)"
[[ "$fp" =~ ^[0-9a-f]{64}$ ]]
echo "AIRHAND_SERVER_FP=$fp" >> "$GITHUB_ENV"

# Separate account + home + X server + D-Bus session; block this test desktop's non-loopback IP traffic.
sudo useradd --create-home --shell /bin/bash airhandqa
uid="$(id -u airhandqa)"
home="$(getent passwd airhandqa | cut -d: -f6)"
sudo chmod 700 "$home"
sudo iptables -I OUTPUT -m owner --uid-owner "$uid" ! -d 127.0.0.0/8 -j REJECT
sudo ip6tables -I OUTPUT -m owner --uid-owner "$uid" ! -d ::1/128 -j REJECT
sudo -u airhandqa mkdir -m 700 -p "$home/config/airhand" "$home/run" "$home/cache" "$home/data"
config="$home/config/airhand/config.toml"
printf 'server = "127.0.0.1:4433"\nserver_fp = "%s"\ncheck_updates = false\nhw_encoder = "software"\nremote_terminal = false\n[code]\n' "$fp" |
  sudo -u airhandqa tee "$config" >/dev/null
sudo -u airhandqa chmod 600 "$config"
# The capture contains this actual X11 desktop, not a synthetic mobile layout or any real account.
sudo -u airhandqa env -i PATH=/usr/bin:/bin HOME="$home" USER=airhandqa LOGNAME=airhandqa LANG=C.UTF-8 \
  XDG_CONFIG_HOME="$home/config" XDG_DATA_HOME="$home/data" XDG_CACHE_HOME="$home/cache" XDG_RUNTIME_DIR="$home/run" \
  XDG_SESSION_TYPE=x11 GDK_BACKEND=x11 LIBGL_ALWAYS_SOFTWARE=1 NO_AT_BRIDGE=1 \
  dbus-run-session -- xvfb-run -a -s '-screen 0 1280x720x24 -nolisten tcp' bash -c '
    set -eu
    cd "$HOME"
    xset s off
    xsetroot -solid "#253546"
    openbox >/dev/null 2>&1 &
    xmessage -geometry 680x200+70+75 -fg "#e3edf7" -bg "#152536" -title "Airhand | QA Desktop" -buttons "Session:0" "AIRHAND   /   LIVE SESSION

Linux QA desktop
Android session capture" &
    exec airhand --background
  ' >"$QA_DIR/host.log" 2>&1 </dev/null &
host=$!
# Expose only the two ephemeral pairing fields needed by the UI test, not host keys or tokens.
for _ in $(seq 1 90); do
  kill -0 "$host" || { echo "::error::Isolated QA desktop exited"; exit 1; }
  if sudo -u airhandqa python3 - "$config" > "$QA_HOST_CONFIG.tmp" <<'PY'
import base64, pathlib, re, sys, tomllib
try:
    c = tomllib.loads(pathlib.Path(sys.argv[1]).read_text())
    entries=c["code"]
    n = int(next((r["code"] for r in entries.get("relay",[]) if r.get("server")=="127.0.0.1:4433"), entries.get("code")))
    p = c["host"]["pairing"]
    valid = 0 <= n <= 999999 and re.fullmatch(rb"[0-9]{6}", base64.b64decode(p, validate=True))
    if not valid: raise ValueError()
except (KeyError, TypeError, ValueError, OSError):
    sys.exit(1)
print(f'[code]\ncode = {n}\n[host]\npairing = "{p}"')
PY
  then
    mv "$QA_HOST_CONFIG.tmp" "$QA_HOST_CONFIG"
    echo "Isolated QA desktop has registered at the pinned loopback relay."
    exit 0
  fi
  sleep 1
done
echo "::error::Isolated QA desktop did not register or save its temporary pairing code"
exit 1
