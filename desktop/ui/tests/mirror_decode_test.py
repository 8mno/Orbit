#!/usr/bin/env python3
"""Pushes a real H.264 stream through the mirror window's decoder and checks that frames come out.

Usage: mirror_decode_test.py <annex-b .h264 file>   (run under xvfb with XDG_RUNTIME_DIR set)
"""
import importlib.util
import os
import socket
import sys
import threading
from pathlib import Path

import gi

gi.require_version("Gtk", "3.0")
from gi.repository import GLib, Gtk  # noqa: E402

ui_path = Path(__file__).resolve().parents[1] / "orbit-ui.py"
spec = importlib.util.spec_from_file_location("orbit_ui", ui_path)
orbit_ui = importlib.util.module_from_spec(spec)
spec.loader.exec_module(orbit_ui)

stream = Path(sys.argv[1]).read_bytes()
gst, missing = orbit_ui.load_gstreamer()
if gst is None:
    print("GStreamer is not usable; missing:", missing)
    sys.exit(1)

socket_path = orbit_ui.mirror_socket_path()
if socket_path.exists():
    socket_path.unlink()
server = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
server.bind(str(socket_path))
server.listen(1)


def serve():
    connection, _ = server.accept()
    for start in range(0, len(stream), 4096):
        connection.sendall(stream[start:start + 4096])
    # Keep the connection open so the pipeline does not end before the last frame is shown.
    threading.Event().wait(5)


threading.Thread(target=serve, daemon=True).start()

window = orbit_ui.MirrorWindow(gst, "a" * 32, "Test phone", lambda: None)
loop = GLib.MainLoop()


def check():
    sample = window.sink.get_property("last-sample")
    if sample is None:
        print("FAIL: no decoded frame reached the video sink")
        code = 1
    else:
        caps = sample.get_caps().get_structure(0)
        print("decoded frame: {}x{}".format(caps.get_value("width"), caps.get_value("height")))
        code = 0
    window.shutdown()
    loop.quit()
    os._exit(code)


GLib.timeout_add_seconds(5, check)
loop.run()
