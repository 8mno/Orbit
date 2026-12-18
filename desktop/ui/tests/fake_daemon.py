#!/usr/bin/python3
"""A stand-in for orbitd that answers `status` with a busy, realistic reply so the window renders every card in CI."""

import json
import os
import socket
import sys
import time
from pathlib import Path


def main():
    path = Path(os.environ["XDG_RUNTIME_DIR"]) / "orbit.sock"
    path.parent.mkdir(parents=True, exist_ok=True)
    if path.exists():
        path.unlink()
    now = int(time.time())
    device = "a" * 32
    status = {
        "deviceId": "b" * 32,
        "deviceName": "Test PC",
        "fingerprint": "c" * 64,
        "protocolVersion": 1,
        "port": 17160,
        "paired": [{"deviceId": device, "name": "Test Phone", "fingerprint": "d" * 64}],
        "deviceStatus": [
            {
                "deviceId": device,
                "deviceName": "Test Phone",
                "platform": "android",
                "osVersion": "Android 15",
                "batteryPercent": 78,
                "charging": True,
                "storageTotalBytes": 256 * 1024**3,
                "storageFreeBytes": 200 * 1024**3,
                "updatedAt": now,
            }
        ],
        "remoteControlEnabled": False,
        "pending": {"deviceId": "e" * 32, "deviceName": "New Phone", "code": "123456"},
        "connected": [device],
        "clipboardHistory": [{"text": "https://example.org/some/long/link", "direction": "received", "at": 1700000000}],
        "notifications": [{"app": "com.whatsapp", "title": "Sam", "body": "See you at 6?", "at": 1700000000}],
        "features": {"clipboardFromPhone": True, "clipboardAutoSync": True, "notificationsFromPhone": False, "filesFromPhone": True, "textFromPhone": True, "screenForPhone": True, "keepHistory": True, "popupPhoneNotifications": True, "popupFiles": True, "popupText": True, "popupConnection": True, "quietMode": False},
        "transfers": [
            {"id": "t1", "deviceId": "a" * 32, "name": "holiday-video.mp4", "direction": "sending", "done": 734003200, "total": 2147483648, "bytesPerSecond": 9437184}
        ],
        "activity": [
            {"kind": "sent", "text": "Sent photo.jpg", "at": now - 30},
            {"kind": "received", "text": "Received notes.txt", "at": now - 300},
            {"kind": "failure", "text": "Could not send big.iso", "at": now - 900},
            {"kind": "connection", "text": "Test Phone connected", "at": now - 4000},
        ],
    }
    with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as server:
        server.bind(str(path))
        server.listen(8)
        print("fake daemon ready", flush=True)
        while True:
            connection, _ = server.accept()
            with connection:
                data = b""
                while b"\n" not in data:
                    chunk = connection.recv(4096)
                    if not chunk:
                        break
                    data += chunk
                command = data.decode().strip().split(" ")[0]
                reply = status if command == "status" else {"ok": True}
                connection.sendall((json.dumps(reply) + "\n").encode())


if __name__ == "__main__":
    sys.exit(main())
