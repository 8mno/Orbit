#!/usr/bin/python3
"""Lightweight GTK3 control window for the Orbit local-network daemon."""

import json
import os
import re
import socket
from pathlib import Path

import gi

gi.require_version("Gtk", "3.0")
from gi.repository import Gdk, GLib, Gtk


POLL_SECONDS = 3
DEVICE_ID_RE = re.compile(r"^[0-9a-f]{32}$")

CSS = b"""
window {
  background-color: #07060d;
  color: #edeaf7;
}
headerbar {
  background: #100d1c;
  color: #edeaf7;
  border-bottom: 1px solid #2a2342;
}
.card {
  background-color: #100d1c;
  border: 1px solid #2a2342;
  border-radius: 12px;
}
.title {
  color: #edeaf7;
  font-size: 18px;
  font-weight: bold;
}
.muted {
  color: #9b96b3;
}
.accent {
  color: #b794fa;
}
button.suggested-action {
  background: #6d28d9;
  color: #ffffff;
}
button.destructive-action {
  color: #fca5a5;
}
"""


def control_socket_path():
    runtime = os.environ.get("XDG_RUNTIME_DIR")
    if runtime:
        return Path(runtime) / "orbit.sock"

    config = os.environ.get("ORBIT_CONFIG_DIR")
    if config:
        return Path(config) / "orbit.sock"

    xdg_config = os.environ.get("XDG_CONFIG_HOME")
    if xdg_config:
        return Path(xdg_config) / "orbit" / "orbit.sock"

    home = os.environ.get("HOME")
    if home:
        return Path(home) / ".config" / "orbit" / "orbit.sock"

    return Path(".orbit") / "orbit.sock"


def request(command):
    path = control_socket_path()
    payload = (command + "\n").encode("utf-8")
    response = bytearray()

    with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as connection:
        connection.settimeout(2.0)
        connection.connect(str(path))
        connection.sendall(payload)

        while b"\n" not in response:
            chunk = connection.recv(4096)
            if not chunk:
                break
            response.extend(chunk)

    if not response:
        raise RuntimeError("Orbit daemon returned an empty response")

    line = bytes(response).split(b"\n", 1)[0]
    result = json.loads(line.decode("utf-8"))
    if "error" in result:
        raise RuntimeError(str(result["error"]))
    return result


def add_class(widget, name):
    widget.get_style_context().add_class(name)


class OrbitWindow(Gtk.Window):
    def __init__(self):
        super().__init__(title="Orbit")
        self.set_default_size(720, 560)
        self.set_border_width(18)
        self.set_position(Gtk.WindowPosition.CENTER)

        header = Gtk.HeaderBar()
        header.set_show_close_button(True)
        header.set_title("Orbit")
        header.set_subtitle("Your devices, in sync")
        self.set_titlebar(header)

        root = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=14)
        self.add(root)

        status_card = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=7)
        status_card.set_border_width(16)
        add_class(status_card, "card")
        root.pack_start(status_card, False, False, 0)

        self.status_title = Gtk.Label()
        self.status_title.set_xalign(0)
        add_class(self.status_title, "title")
        status_card.pack_start(self.status_title, False, False, 0)

        self.status_details = Gtk.Label()
        self.status_details.set_xalign(0)
        self.status_details.set_line_wrap(True)
        add_class(self.status_details, "muted")
        status_card.pack_start(self.status_details, False, False, 0)

        self.pending_card = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=10)
        self.pending_card.set_border_width(16)
        add_class(self.pending_card, "card")
        root.pack_start(self.pending_card, False, False, 0)

        pending_heading = Gtk.Label(label="Pairing request")
        pending_heading.set_xalign(0)
        add_class(pending_heading, "title")
        self.pending_card.pack_start(pending_heading, False, False, 0)

        self.pending_details = Gtk.Label()
        self.pending_details.set_xalign(0)
        self.pending_details.set_line_wrap(True)
        self.pending_card.pack_start(self.pending_details, False, False, 0)

        pending_actions = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=8)
        self.pending_card.pack_start(pending_actions, False, False, 0)

        accept = Gtk.Button.new_with_label("Accept pairing")
        add_class(accept, "suggested-action")
        accept.connect("clicked", lambda _button: self.run_action("accept"))
        pending_actions.pack_start(accept, False, False, 0)

        reject = Gtk.Button.new_with_label("Reject")
        reject.connect("clicked", lambda _button: self.run_action("reject"))
        pending_actions.pack_start(reject, False, False, 0)

        devices_card = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=10)
        devices_card.set_border_width(16)
        add_class(devices_card, "card")
        root.pack_start(devices_card, True, True, 0)

        devices_heading = Gtk.Label(label="Paired devices")
        devices_heading.set_xalign(0)
        add_class(devices_heading, "title")
        devices_card.pack_start(devices_heading, False, False, 0)

        self.devices_list = Gtk.ListBox()
        self.devices_list.set_selection_mode(Gtk.SelectionMode.NONE)
        devices_card.pack_start(self.devices_list, True, True, 0)

        footer = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=8)
        root.pack_start(footer, False, False, 0)

        refresh = Gtk.Button.new_with_label("Refresh")
        refresh.connect("clicked", lambda _button: self.refresh())
        footer.pack_start(refresh, False, False, 0)

        footer_label = Gtk.Label(label="Local network • TLS 1.3")
        footer_label.set_xalign(1)
        add_class(footer_label, "muted")
        footer.pack_end(footer_label, True, True, 0)

        self.pending_card.hide()
        self.connect("destroy", Gtk.main_quit)
        self.refresh()
        GLib.timeout_add_seconds(POLL_SECONDS, self.refresh)

    def show_error(self, message):
        dialog = Gtk.MessageDialog(
            transient_for=self,
            flags=Gtk.DialogFlags.MODAL,
            message_type=Gtk.MessageType.ERROR,
            buttons=Gtk.ButtonsType.CLOSE,
            text="Orbit action failed",
        )
        dialog.format_secondary_text(message)
        dialog.run()
        dialog.destroy()

    def run_action(self, command):
        try:
            request(command)
            self.refresh()
        except (OSError, RuntimeError, ValueError) as error:
            self.show_error(str(error))
            self.refresh()

    def clear_devices(self):
        for child in self.devices_list.get_children():
            self.devices_list.remove(child)

    def render_devices(self, devices):
        self.clear_devices()
        if not devices:
            empty = Gtk.Label(label="No paired devices yet")
            empty.set_xalign(0)
            add_class(empty, "muted")
            self.devices_list.add(empty)
            self.devices_list.show_all()
            return

        for device in devices:
            row = Gtk.ListBoxRow()
            line = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=10)
            line.set_border_width(7)
            row.add(line)

            details = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=3)
            name = Gtk.Label(label=str(device.get("name", "Unknown device")))
            name.set_xalign(0)
            add_class(name, "title")
            device_id = str(device.get("deviceId", ""))
            fingerprint = str(device.get("fingerprint", ""))
            subtitle = Gtk.Label(label=device_id)
            subtitle.set_xalign(0)
            add_class(subtitle, "muted")
            details.pack_start(name, False, False, 0)
            details.pack_start(subtitle, False, False, 0)
            line.pack_start(details, True, True, 0)

            if DEVICE_ID_RE.fullmatch(device_id):
                unpair = Gtk.Button.new_with_label("Unpair")
                add_class(unpair, "destructive-action")
                unpair.connect("clicked", lambda _button, identity=device_id: self.run_action("unpair " + identity))
                line.pack_end(unpair, False, False, 0)

            self.devices_list.add(row)

        self.devices_list.show_all()

    def refresh(self):
        try:
            status = request("status")
            device_name = str(status.get("deviceName", "Orbit device"))
            protocol = status.get("protocolVersion", "?")
            port = status.get("port", "?")
            self.status_title.set_text(device_name + " is ready")
            self.status_details.set_text(
                "Device ID: {}\nOrbit Link protocol {} • TCP port {}".format(
                    status.get("deviceId", "unknown"), protocol, port
                )
            )

            pending = status.get("pending")
            if pending:
                self.pending_details.set_text(
                    "{} wants to pair. Compare this code on both devices: {}".format(
                        pending.get("deviceName", "Unknown device"),
                        pending.get("code", "Unavailable"),
                    )
                )
                self.pending_card.show_all()
            else:
                self.pending_card.hide()

            self.render_devices(status.get("paired") or [])
        except (OSError, RuntimeError, ValueError, json.JSONDecodeError) as error:
            self.status_title.set_text("Orbit daemon unavailable")
            self.status_details.set_text(
                "The background service is not responding. It should start automatically "
                "when you sign in.\n" + str(error)
            )
            self.pending_card.hide()
            self.render_devices([])

        return True


def main():
    provider = Gtk.CssProvider()
    provider.load_from_data(CSS)
    Gtk.StyleContext.add_provider_for_screen(
        Gdk.Screen.get_default(),
        provider,
        Gtk.STYLE_PROVIDER_PRIORITY_APPLICATION,
    )

    window = OrbitWindow()
    show_pending = window.pending_card.get_visible()
    window.show_all()
    if show_pending:
        window.pending_card.show_all()
    else:
        window.pending_card.hide()
    Gtk.main()


if __name__ == "__main__":
    main()
