#!/usr/bin/env python3
"""Kleiner HA-WebSocket-Helfer (PC-seitig, Bibliothek: websockets).

Aufruf:
  python ha_ws.py '<json-befehl>'            -> ein Befehl, Ergebnis als JSON
  python ha_ws.py save <url_path> <datei>    -> Lovelace-Config eines Dashboards speichern
  python ha_ws.py get  <url_path>            -> Lovelace-Config ausgeben

Token aus Umgebungsvariable HA_TOKEN, z. B.:
  HA_TOKEN=$(ssh -p 2222 root@homeassistant.local cat /config/.ssh/ha_token) python ha_ws.py ...
"""
import asyncio
import json
import os
import sys

import websockets

HA_WS = os.environ.get("HA_WS", "ws://192.168.0.112:8123/api/websocket")


async def call(cmds):
    async with websockets.connect(HA_WS, max_size=None) as ws:
        await ws.recv()
        await ws.send(json.dumps({"type": "auth", "access_token": os.environ["HA_TOKEN"]}))
        if json.loads(await ws.recv())["type"] != "auth_ok":
            raise SystemExit("auth fehlgeschlagen")
        out = []
        for i, c in enumerate(cmds, 1):
            await ws.send(json.dumps({"id": i, **c}))
            while True:
                r = json.loads(await ws.recv())
                if r.get("id") == i and r.get("type") == "result":
                    out.append(r)
                    break
        return out


def main():
    a = sys.argv[1:]
    if a[0] == "save":
        with open(a[2], encoding="utf-8") as f:
            cfg = json.load(f)
        cmds = [{"type": "lovelace/config/save", "url_path": a[1], "config": cfg}]
    elif a[0] == "get":
        cmds = [{"type": "lovelace/config", "url_path": a[1]}]
    else:
        cmds = [json.loads(a[0])]
    for r in asyncio.run(call(cmds)):
        print(json.dumps(r, ensure_ascii=False, indent=1))


if __name__ == "__main__":
    main()
