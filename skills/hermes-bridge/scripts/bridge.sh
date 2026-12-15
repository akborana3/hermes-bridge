#!/usr/bin/env bash
set -euo pipefail
umask 077
here="$(cd "$(dirname "$0")" && pwd)"
cd "$here/../../../relay"
test -f server.js || { echo "Run the script in the Hermes Bridge checkout."; exit 1; }
node -e 'if(+process.versions.node.split(".")[0]<22)process.exit(1)' || { echo 'Node 22+ required'; exit 1; }
case "${1:-status}" in
  init)
    npm ci --ignore-scripts --no-fund --no-audit
    if [[ -e tokens.env ]]; then echo "Existing tokens.env kept."; exit 0; fi
    if [[ -z "${DEVICE_TOKEN:-}" ]]; then
      read -rs -p 'Enter the device token privately on the host: ' DEVICE_TOKEN </dev/tty
      echo
    fi
    [[ "$DEVICE_TOKEN" =~ ^[0-9a-f]{64}$ ]] || { echo 'Expected the 64-character phone token'; exit 1; }
    set -C
    printf 'BIND_HOST=127.0.0.1\nPORT=3000\nDEVICE_TOKEN=%s\nAGENT_TOKEN=%s\n' "$DEVICE_TOKEN" "$(openssl rand -hex 32)" >tokens.env
    echo "Paired configuration saved privately. Start the relay next."
    ;;
  serve)
    export BIND_HOST=127.0.0.1
    exec node --env-file=tokens.env server.js
    ;;
  start)
    if bash "$here/bridge.sh" status >/dev/null 2>&1; then echo "Relay already up"; exit 0; fi
    nohup bash "$here/bridge.sh" serve </dev/null >>relay.log 2>&1 &
    pid=$!
    for n in {1..15}; do
      sleep 1
      kill -0 "$pid" 2>/dev/null || break
      if bash "$here/bridge.sh" status; then exit 0; fi
    done
    echo "Relay unavailable. Check relay.log privately."; exit 1
    ;;
  status|ping|listen)
    exec node "$here/client.cjs" "$1"
    ;;
  *) echo "Use init, start, serve, status, ping or listen"; exit 2 ;;
esac
