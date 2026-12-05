#!/usr/bin/python3
"""Lightweight GTK3 control window for the Orbit local-network daemon."""

import json
import math
import os
import re
import shutil
import socket
import stat
import subprocess
import threading
import time
import urllib.request
from pathlib import Path

import gi

gi.require_version("Gtk", "3.0")
gi.require_version("Gdk", "3.0")
gi.require_version("GdkPixbuf", "2.0")
from gi.repository import Gdk, GdkPixbuf, GLib, Gtk


POLL_SECONDS = 3
QUICK_TIMEOUT = 2.0
# `send-file` answers only after the phone has accepted and verified the whole file.
TRANSFER_TIMEOUT = 3600.0
RELEASE_API = "https://api.github.com/repos/8mno/Orbit/releases/latest"
RELEASE_URL_PREFIX = "https://github.com/8mno/Orbit/releases/download/"
CHECK_INTERVAL_SECONDS = 24 * 3600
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
.online {
  color: #4ade80;
}
button {
  background: #181428;
  color: #edeaf7;
  border: 1px solid #2a2342;
}
button:disabled {
  color: #6b6684;
}
button.suggested-action {
  background: #6d28d9;
  color: #ffffff;
}
button.destructive-action {
  color: #fca5a5;
}
stacksidebar {
  background: #100d1c;
  border-radius: 12px;
  border: 1px solid #2a2342;
}
stacksidebar row {
  padding: 10px 14px;
  color: #9b96b3;
}
stacksidebar row:selected {
  background: #2e1f5e;
  color: #edeaf7;
}
.avatar-initial {
  background-color: #8b5cf6;
  color: #edeaf7;
  border-radius: 9999px;
}
.hero {
  background-color: #181428;
  border: 1px solid #3b2d6b;
  border-radius: 16px;
}
.big {
  color: #edeaf7;
  font-size: 22px;
  font-weight: bold;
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


def request(command, timeout=QUICK_TIMEOUT):
    path = control_socket_path()
    payload = (command + "\n").encode("utf-8")
    response = bytearray()

    with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as connection:
        connection.settimeout(timeout)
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


def config_dir():
    override = os.environ.get("ORBIT_CONFIG_DIR")
    if override:
        return Path(override)
    base = os.environ.get("XDG_CONFIG_HOME") or os.path.join(os.path.expanduser("~"), ".config")
    return Path(base) / "orbit"


def installed_build():
    """Release run number this install was built from (0 for local builds)."""
    candidates = []
    appdir = os.environ.get("APPDIR")
    if appdir:
        candidates.append(Path(appdir) / "usr/share/orbit/build")
    candidates.append(Path("/usr/share/orbit/build"))
    for path in candidates:
        try:
            return int(path.read_text().strip())
        except (OSError, ValueError):
            continue
    return 0


def fetch_latest_release():
    """Returns {"version", "build", "appimage", "deb"} for the newest release, or None."""
    request_obj = urllib.request.Request(RELEASE_API, headers={"Accept": "application/vnd.github+json"})
    with urllib.request.urlopen(request_obj, timeout=10) as response:
        release = json.load(response)
    match = re.fullmatch(r"v(\d+)\.(\d+)\.(\d+)", str(release.get("tag_name", "")))
    if not match:
        return None
    major, minor, patch = (int(part) for part in match.groups())
    urls = {}
    for asset in release.get("assets", []):
        url = str(asset.get("browser_download_url", ""))
        if url.startswith(RELEASE_URL_PREFIX):
            urls[asset.get("name")] = url
    return {
        "version": "{}.{}.{}".format(major, minor, patch),
        "build": major * 1_000_000 + minor * 1_000 + patch,
        "appimage": urls.get("Orbit-x86_64.AppImage"),
        "deb": urls.get("orbit-desktop.deb"),
    }


def download(url, target, progress=None):
    if not url.startswith(RELEASE_URL_PREFIX):
        raise RuntimeError("refusing to download from an unexpected address")
    with urllib.request.urlopen(url, timeout=30) as response, open(target, "wb") as output:
        total = int(response.headers.get("Content-Length") or 0)
        done = 0
        while True:
            chunk = response.read(256 * 1024)
            if not chunk:
                break
            output.write(chunk)
            done += len(chunk)
            if progress and total:
                progress(done * 100 // total)
        if total and done != total:
            raise RuntimeError("download was incomplete")


def photos_dir():
    return config_dir() / "photos"


def load_photo(key):
    """The saved picture for "self" or a device id, or None."""
    try:
        return GdkPixbuf.Pixbuf.new_from_file(str(photos_dir() / (key + ".img")))
    except GLib.Error:
        return None


def save_own_photo(source):
    """Crops the chosen image to a square, scales it to 256 px and stores it as this computer's picture."""
    pixbuf = GdkPixbuf.Pixbuf.new_from_file(source)
    pixbuf = pixbuf.apply_embedded_orientation() or pixbuf
    side = min(pixbuf.get_width(), pixbuf.get_height())
    square = pixbuf.new_subpixbuf(
        (pixbuf.get_width() - side) // 2, (pixbuf.get_height() - side) // 2, side, side
    )
    scaled = square.scale_simple(256, 256, GdkPixbuf.InterpType.BILINEAR)
    directory = photos_dir()
    directory.mkdir(parents=True, exist_ok=True)
    temporary = directory / ".self.tmp"
    scaled.savev(str(temporary), "jpeg", ["quality"], ["85"])
    os.replace(temporary, directory / "self.img")


def relative_time(seconds):
    age = max(0, int(time.time() - seconds))
    if age < 60:
        return "just now"
    if age < 3600:
        return "{} min ago".format(age // 60)
    if age < 86400:
        return "{} h ago".format(age // 3600)
    return "{} d ago".format(age // 86400)


def circle_pixbuf(pixbuf, size):
    """The picture scaled to size x size with everything outside the inscribed circle transparent."""
    scaled = pixbuf.scale_simple(size, size, GdkPixbuf.InterpType.BILINEAR)
    if not scaled.get_has_alpha():
        scaled = scaled.add_alpha(False, 0, 0, 0)
    data = bytearray(scaled.get_pixels())
    stride = scaled.get_rowstride()
    radius = size / 2
    for y in range(size):
        for x in range(size):
            distance = math.hypot(x + 0.5 - radius, y + 0.5 - radius)
            if distance > radius:
                data[y * stride + x * 4 + 3] = 0
            elif distance > radius - 1:
                data[y * stride + x * 4 + 3] = int(255 * (radius - distance))
    return GdkPixbuf.Pixbuf.new_from_bytes(
        GLib.Bytes.new(bytes(data)), GdkPixbuf.Colorspace.RGB, True, 8, size, size, stride
    )


class Avatar(Gtk.Stack):
    """A round device picture, or the device's initial on a violet disc when there is no picture."""

    def __init__(self, size):
        super().__init__()
        self.size = size
        self.image = Gtk.Image()
        self.initial = Gtk.Label()
        self.initial.set_size_request(size, size)
        add_class(self.initial, "avatar-initial")
        self.add_named(self.image, "photo")
        self.add_named(self.initial, "initial")
        self.set_valign(Gtk.Align.CENTER)
        self.set_halign(Gtk.Align.START)
        self.set_content(None, "?")

    def set_content(self, pixbuf, name):
        if pixbuf is not None:
            self.image.set_from_pixbuf(circle_pixbuf(pixbuf, self.size))
            self.set_visible_child_name("photo")
        else:
            letter = (name or "?").strip()[:1].upper() or "?"
            self.initial.set_markup(
                '<span weight="bold" size="{}">{}</span>'.format(
                    int(self.size * 0.45 * 0.75 * 1024), GLib.markup_escape_text(letter)
                )
            )
            self.set_visible_child_name("initial")


def add_class(widget, name):
    widget.get_style_context().add_class(name)


def describe_device_status(report):
    """One line of real telemetry reported by the phone, or an empty string."""
    parts = []
    os_version = report.get("osVersion")
    if os_version:
        parts.append(str(os_version))
    battery = report.get("batteryPercent")
    if isinstance(battery, int):
        text = "Battery {}%".format(battery)
        if report.get("charging"):
            text += " (charging)"
        parts.append(text)
    return " • ".join(parts)


class OrbitWindow(Gtk.Window):
    def __init__(self):
        super().__init__(title="Orbit")
        self.set_default_size(940, 680)
        self.set_border_width(18)
        self.set_position(Gtk.WindowPosition.CENTER)
        self._rendered = None

        header = Gtk.HeaderBar()
        header.set_show_close_button(True)
        header.set_title("Orbit")
        header.set_subtitle("Your devices, in sync")
        self.set_titlebar(header)

        outer = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=18)
        self.add(outer)

        self.stack = Gtk.Stack()
        self.stack.set_transition_type(Gtk.StackTransitionType.CROSSFADE)
        sidebar = Gtk.StackSidebar()
        sidebar.set_stack(self.stack)
        sidebar.set_size_request(160, -1)
        outer.pack_start(sidebar, False, False, 0)

        root = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=14)
        outer.pack_start(root, True, True, 0)

        home_page = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=14)
        devices_page = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=14)
        settings_page = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=14)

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

        remote_row = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=10)
        status_card.pack_start(remote_row, False, False, 0)
        self.remote_label = Gtk.Label()
        self.remote_label.set_xalign(0)
        add_class(self.remote_label, "muted")
        remote_row.pack_start(self.remote_label, True, True, 0)
        self.remote_button = Gtk.Button.new_with_label("Enable remote input")
        self.remote_button.connect("clicked", self.toggle_remote_input)
        remote_row.pack_end(self.remote_button, False, False, 0)
        self.remote_enabled = False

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

        self.missing_card = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=8)
        self.missing_card.set_border_width(16)
        add_class(self.missing_card, "card")
        settings_page.pack_start(self.missing_card, False, False, 0)

        missing_heading = Gtk.Label(label="Missing on this computer")
        missing_heading.set_xalign(0)
        add_class(missing_heading, "title")
        self.missing_card.pack_start(missing_heading, False, False, 0)

        self.missing_details = Gtk.Label()
        self.missing_details.set_xalign(0)
        self.missing_details.set_line_wrap(True)
        self.missing_details.set_selectable(True)
        add_class(self.missing_details, "muted")
        self.missing_card.pack_start(self.missing_details, False, False, 0)

        self.missing_command = ""
        copy_command = Gtk.Button.new_with_label("Copy command")
        copy_command.set_halign(Gtk.Align.START)
        copy_command.connect("clicked", self.copy_install_command)
        self.missing_card.pack_start(copy_command, False, False, 0)

        self.update_card = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=8)
        self.update_card.set_border_width(16)
        add_class(self.update_card, "card")
        settings_page.pack_start(self.update_card, False, False, 0)

        update_heading = Gtk.Label(label="Update available")
        update_heading.set_xalign(0)
        add_class(update_heading, "title")
        self.update_card.pack_start(update_heading, False, False, 0)

        self.update_details = Gtk.Label()
        self.update_details.set_xalign(0)
        self.update_details.set_line_wrap(True)
        self.update_details.set_selectable(True)
        add_class(self.update_details, "muted")
        self.update_card.pack_start(self.update_details, False, False, 0)

        self.update_release = None
        self.update_button = Gtk.Button.new_with_label("Update now")
        self.update_button.set_halign(Gtk.Align.START)
        self.update_button.connect("clicked", self.apply_update)
        self.update_card.pack_start(self.update_button, False, False, 0)

        devices_card = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=10)
        devices_card.set_border_width(16)
        add_class(devices_card, "card")
        devices_page.pack_start(devices_card, True, True, 0)

        self.build_home(home_page)
        self.build_settings(settings_page)
        self.stack.add_titled(home_page, "home", "Home")
        self.stack.add_titled(devices_page, "devices", "Devices")
        self.stack.add_titled(settings_page, "settings", "Settings")
        root.pack_start(self.stack, True, True, 0)

        devices_heading = Gtk.Label(label="Paired devices")
        devices_heading.set_xalign(0)
        add_class(devices_heading, "title")
        devices_card.pack_start(devices_heading, False, False, 0)

        self.devices_list = Gtk.ListBox()
        self.devices_list.set_selection_mode(Gtk.SelectionMode.NONE)
        devices_card.pack_start(self.devices_list, True, True, 0)

        self.notice = Gtk.Label()
        self.notice.set_xalign(0)
        self.notice.set_line_wrap(True)
        add_class(self.notice, "accent")
        root.pack_start(self.notice, False, False, 0)

        footer = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=8)
        root.pack_start(footer, False, False, 0)

        refresh = Gtk.Button.new_with_label("Refresh")
        refresh.connect("clicked", lambda _button: self.refresh())
        footer.pack_start(refresh, False, False, 0)

        updates_button = Gtk.Button.new_with_label("Check for updates")
        updates_button.connect("clicked", lambda _button: self.check_updates(manual=True))
        footer.pack_start(updates_button, False, False, 0)

        footer_label = Gtk.Label(label="Local network • TLS 1.3")
        footer_label.set_xalign(1)
        add_class(footer_label, "muted")
        footer.pack_end(footer_label, True, True, 0)

        self.pending_card.hide()
        self.missing_card.set_no_show_all(True)
        self.missing_card.hide()
        self.update_card.set_no_show_all(True)
        self.update_card.hide()
        self.connect("destroy", Gtk.main_quit)
        self.check_requirements()
        self.check_updates(manual=False)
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

    def build_home(self, page):
        hero = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=4)
        hero.set_border_width(18)
        add_class(hero, "hero")
        page.pack_start(hero, False, False, 0)
        welcome = Gtk.Label(label="Welcome back")
        welcome.set_xalign(0)
        add_class(welcome, "big")
        hero.pack_start(welcome, False, False, 0)
        self.home_summary = Gtk.Label(label="Looking for your devices…")
        self.home_summary.set_xalign(0)
        add_class(self.home_summary, "muted")
        hero.pack_start(self.home_summary, False, False, 0)

        cards = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=14)
        page.pack_start(cards, False, False, 0)
        self.home_pc = self.device_card(cards, "This computer")
        self.home_phone = self.device_card(cards, "Paired phone")

        actions_card = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=10)
        actions_card.set_border_width(16)
        add_class(actions_card, "card")
        page.pack_start(actions_card, False, False, 0)
        actions_title = Gtk.Label(label="Quick actions")
        actions_title.set_xalign(0)
        add_class(actions_title, "title")
        actions_card.pack_start(actions_title, False, False, 0)
        actions = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=8)
        actions_card.pack_start(actions, False, False, 0)
        self.home_target = None
        self.home_send_files = Gtk.Button.new_with_label("Send files…")
        self.home_send_files.connect("clicked", lambda _b: self.home_target and self.send_file(*self.home_target))
        actions.pack_start(self.home_send_files, False, False, 0)
        self.home_send_clipboard = Gtk.Button.new_with_label("Send clipboard")
        self.home_send_clipboard.connect("clicked", lambda _b: self.home_target and self.send_clipboard(self.home_target[0]))
        actions.pack_start(self.home_send_clipboard, False, False, 0)

        activity_card = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=8)
        activity_card.set_border_width(16)
        add_class(activity_card, "card")
        page.pack_start(activity_card, True, True, 0)
        activity_title = Gtk.Label(label="Recent activity")
        activity_title.set_xalign(0)
        add_class(activity_title, "title")
        activity_card.pack_start(activity_title, False, False, 0)
        self.activity_box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=6)
        activity_card.pack_start(self.activity_box, False, False, 0)
        self._activity_rendered = None

    def device_card(self, parent, heading):
        card = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=14)
        card.set_border_width(16)
        add_class(card, "card")
        parent.pack_start(card, True, True, 0)
        avatar = Avatar(64)
        card.pack_start(avatar, False, False, 0)
        text = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=2)
        card.pack_start(text, True, True, 0)
        tag = Gtk.Label(label=heading)
        tag.set_xalign(0)
        add_class(tag, "accent")
        text.pack_start(tag, False, False, 0)
        name = Gtk.Label(label="—")
        name.set_xalign(0)
        add_class(name, "title")
        text.pack_start(name, False, False, 0)
        detail = Gtk.Label()
        detail.set_xalign(0)
        detail.set_line_wrap(True)
        add_class(detail, "muted")
        text.pack_start(detail, False, False, 0)
        return {"avatar": avatar, "name": name, "detail": detail}

    def build_settings(self, page):
        card = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=16)
        card.set_border_width(16)
        add_class(card, "card")
        page.pack_start(card, False, False, 0)
        self.settings_avatar = Avatar(96)
        self.settings_avatar.set_content(load_photo("self"), "Orbit")
        card.pack_start(self.settings_avatar, False, False, 0)
        column = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=8)
        card.pack_start(column, True, True, 0)
        title = Gtk.Label(label="This computer's picture")
        title.set_xalign(0)
        add_class(title, "title")
        column.pack_start(title, False, False, 0)
        hint = Gtk.Label(label="Shown on your phone and here. Any image works; it is cropped to a square.")
        hint.set_xalign(0)
        hint.set_line_wrap(True)
        add_class(hint, "muted")
        column.pack_start(hint, False, False, 0)
        buttons = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=8)
        column.pack_start(buttons, False, False, 0)
        choose = Gtk.Button.new_with_label("Choose picture…")
        choose.connect("clicked", self.choose_photo)
        buttons.pack_start(choose, False, False, 0)
        remove = Gtk.Button.new_with_label("Remove")
        remove.connect("clicked", self.remove_photo)
        buttons.pack_start(remove, False, False, 0)

    def choose_photo(self, _button):
        dialog = Gtk.FileChooserDialog(
            title="Choose a picture for this computer",
            transient_for=self,
            action=Gtk.FileChooserAction.OPEN,
        )
        images = Gtk.FileFilter()
        images.set_name("Images")
        images.add_pixbuf_formats()
        dialog.add_filter(images)
        dialog.add_button("Cancel", Gtk.ResponseType.CANCEL)
        dialog.add_button("Use picture", Gtk.ResponseType.OK)
        response = dialog.run()
        path = dialog.get_filename()
        dialog.destroy()
        if response != Gtk.ResponseType.OK or not path:
            return
        try:
            save_own_photo(path)
        except (GLib.Error, OSError) as error:
            self.show_error("Could not use that picture: {}".format(error))
            return
        self.photos_changed()

    def remove_photo(self, _button):
        try:
            (photos_dir() / "self.img").unlink()
        except OSError:
            pass
        self.photos_changed()

    def photos_changed(self):
        self.settings_avatar.set_content(load_photo("self"), "Orbit")
        self._rendered = None
        self._activity_rendered = None

        def worker():
            try:
                request("refresh-photo")
            except (OSError, RuntimeError, ValueError):
                pass  # Nobody connected: the phone gets the picture the next time it connects.

        threading.Thread(target=worker, daemon=True).start()
        self.refresh()

    def update_home(self, status, paired, connected, reports):
        name = str(status.get("deviceName", "This computer"))
        self.home_pc["avatar"].set_content(load_photo("self"), name)
        self.home_pc["name"].set_text(name)
        self.home_pc["detail"].set_text("Online · port {}".format(status.get("port", "?")))

        phone = paired[0] if paired else None
        self.home_target = None
        if phone is None:
            self.home_phone["avatar"].set_content(None, "?")
            self.home_phone["name"].set_text("No phone paired")
            self.home_phone["detail"].set_text("Open Orbit on your phone to pair")
            self.home_summary.set_text("Pair your phone to get started.")
        else:
            device_id = str(phone.get("deviceId", ""))
            phone_name = str(phone.get("name", "Phone"))
            is_connected = device_id in connected
            self.home_phone["avatar"].set_content(load_photo(device_id), phone_name)
            self.home_phone["name"].set_text(phone_name)
            detail = "Online" if is_connected else "Offline"
            extra = describe_device_status(reports.get(device_id) or {}) if is_connected else ""
            self.home_phone["detail"].set_text(detail + (" · " + extra if extra else ""))
            self.home_summary.set_text(
                "Your devices are connected and ready." if is_connected else "Waiting for {} to connect.".format(phone_name)
            )
            if is_connected and DEVICE_ID_RE.fullmatch(device_id):
                self.home_target = (device_id, phone_name)
        self.home_send_files.set_sensitive(self.home_target is not None)
        self.home_send_clipboard.set_sensitive(self.home_target is not None)

        activity = status.get("activity") or []
        signature = json.dumps(activity)
        if signature != self._activity_rendered:
            self._activity_rendered = signature
            for child in self.activity_box.get_children():
                self.activity_box.remove(child)
            if not activity:
                empty = Gtk.Label(label="Nothing yet. Files you send or receive show up here.")
                empty.set_xalign(0)
                add_class(empty, "muted")
                self.activity_box.pack_start(empty, False, False, 0)
            markers = {"connection": "●", "sent": "↑", "received": "↓", "failure": "!"}
            for entry in activity[:6]:
                row = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=10)
                marker = Gtk.Label(label=markers.get(entry.get("kind"), "•"))
                add_class(marker, "accent")
                row.pack_start(marker, False, False, 0)
                text = Gtk.Label(label=str(entry.get("text", "")))
                text.set_xalign(0)
                text.set_ellipsize(3)
                row.pack_start(text, True, True, 0)
                when = Gtk.Label(label=relative_time(entry.get("at", 0)))
                add_class(when, "muted")
                row.pack_end(when, False, False, 0)
                self.activity_box.pack_start(row, False, False, 0)
            self.activity_box.show_all()

    def check_requirements(self):
        """Asks orbit-doctor which optional packages are missing and shows the install command."""
        doctor = shutil.which("orbit-doctor")
        if not doctor:
            return

        def worker():
            try:
                result = subprocess.run(
                    [doctor, "--packages"],
                    capture_output=True,
                    text=True,
                    timeout=15,
                    check=False,
                )
                packages = result.stdout.strip()
            except (OSError, subprocess.SubprocessError):
                return
            if packages:
                GLib.idle_add(self.show_missing, packages)

        threading.Thread(target=worker, daemon=True).start()

    def show_missing(self, packages):
        self.missing_command = "sudo apt install " + packages
        self.missing_details.set_text(
            "Some Orbit features need extra packages (clipboard, remote input, notifications).\n"
            + self.missing_command
        )
        self.missing_card.set_no_show_all(False)
        self.missing_card.show_all()
        return False

    def copy_install_command(self, _button):
        clipboard = Gtk.Clipboard.get(Gdk.SELECTION_CLIPBOARD)
        clipboard.set_text(self.missing_command, -1)
        self.set_notice("Install command copied. Paste it in a terminal.")

    def check_updates(self, manual):
        """Looks for a newer release on GitHub: at most once a day automatically, on demand otherwise."""
        marker = config_dir() / "update-check"
        if not manual:
            if os.environ.get("ORBIT_NO_UPDATE_CHECK"):
                return
            try:
                if time.time() - marker.stat().st_mtime < CHECK_INTERVAL_SECONDS:
                    return
            except OSError:
                pass
        else:
            self.set_notice("Checking for updates…")

        def worker():
            try:
                latest = fetch_latest_release()
                try:
                    marker.parent.mkdir(parents=True, exist_ok=True)
                    marker.touch()
                except OSError:
                    pass
            except (OSError, ValueError) as error:
                if manual:
                    GLib.idle_add(self.set_notice, "Could not check for updates: {}".format(error))
                return
            if latest and latest["build"] > installed_build():
                GLib.idle_add(self.show_update, latest)
            elif manual:
                GLib.idle_add(self.set_notice, "Orbit is up to date.")

        threading.Thread(target=worker, daemon=True).start()

    def show_update(self, latest):
        self.update_release = latest
        appimage = os.environ.get("APPIMAGE")
        if appimage and latest["appimage"]:
            text = "Version {} is available. Orbit will replace this AppImage and ask you to reopen it.".format(latest["version"])
        elif latest["deb"]:
            text = "Version {} is available. Orbit will download the package; install it with the command shown afterwards.".format(latest["version"])
        else:
            text = "Version {} is available, but it has no download for this install.".format(latest["version"])
            self.update_button.set_sensitive(False)
        self.update_details.set_text(text)
        self.update_card.set_no_show_all(False)
        self.update_card.show_all()
        return False

    def apply_update(self, _button):
        latest = self.update_release
        if not latest:
            return
        self.update_button.set_sensitive(False)
        appimage = os.environ.get("APPIMAGE")

        def progress(percent):
            GLib.idle_add(self.set_notice, "Downloading update… {}%".format(percent))

        def worker():
            try:
                if appimage and latest["appimage"]:
                    staged = appimage + ".new"
                    download(latest["appimage"], staged, progress)
                    os.chmod(staged, os.stat(staged).st_mode | stat.S_IXUSR)
                    os.replace(staged, appimage)
                    # The running service is the old version; stop it so the next launch starts the new one.
                    subprocess.run(["pkill", "-x", "orbitd"], check=False)
                    GLib.idle_add(self.update_done, "Updated. Close and reopen Orbit to use version {}.".format(latest["version"]))
                else:
                    directory = Path.home() / "Downloads" / "Orbit"
                    directory.mkdir(parents=True, exist_ok=True)
                    target = directory / "orbit-desktop.deb"
                    download(latest["deb"], str(target), progress)
                    self.missing_command = "sudo apt install " + str(target)
                    GLib.idle_add(self.update_done, "Downloaded. Install with: " + self.missing_command)
            except (OSError, RuntimeError, ValueError) as error:
                GLib.idle_add(self.update_done, "Update failed: {}".format(error))

        threading.Thread(target=worker, daemon=True).start()

    def update_done(self, message):
        self.update_details.set_text(message)
        self.set_notice(message)
        self.update_button.set_sensitive(True)
        return False

    def set_notice(self, message):
        self.notice.set_text(message)

    def run_action(self, command):
        try:
            request(command)
            self.refresh()
        except (OSError, RuntimeError, ValueError) as error:
            self.show_error(str(error))
            self.refresh()

    def run_in_background(self, command, working, done, timeout=QUICK_TIMEOUT):
        """Runs a daemon command off the GTK thread and reports the outcome in the notice line."""
        self.set_notice(working)

        def worker():
            try:
                request(command, timeout)
                GLib.idle_add(self.set_notice, done)
            except (OSError, RuntimeError, ValueError) as error:
                GLib.idle_add(self.set_notice, "Failed: {}".format(error))

        threading.Thread(target=worker, daemon=True).start()

    def toggle_remote_input(self, _button):
        self.run_action("remote-disable" if self.remote_enabled else "remote-enable")

    def send_file(self, device_id, name):
        dialog = Gtk.FileChooserDialog(
            title="Send files to {}".format(name),
            transient_for=self,
            action=Gtk.FileChooserAction.OPEN,
        )
        dialog.set_select_multiple(True)
        dialog.add_button("Cancel", Gtk.ResponseType.CANCEL)
        dialog.add_button("Send", Gtk.ResponseType.OK)
        response = dialog.run()
        paths = dialog.get_filenames()
        dialog.destroy()
        if response != Gtk.ResponseType.OK or not paths:
            return
        self.send_files(device_id, paths)

    def send_files(self, device_id, paths):
        """Sends files one after another and reports progress and failures in the notice line."""
        total = len(paths)

        def worker():
            failures = []
            for index, path in enumerate(paths, start=1):
                base = os.path.basename(path)
                GLib.idle_add(self.set_notice, "Sending {} ({}/{})".format(base, index, total))
                for attempt in range(3):
                    try:
                        request("send-file {} {}".format(device_id, path), TRANSFER_TIMEOUT)
                        break
                    except (OSError, RuntimeError, ValueError) as error:
                        lost = any(
                            text in str(error)
                            for text in ("disconnected", "not connected", "no longer available")
                        )
                        if lost and attempt < 2:
                            # The phone reconnects by itself; the retry resumes from the bytes it kept.
                            GLib.idle_add(self.set_notice, "Connection lost. Retrying {}…".format(base))
                            time.sleep(8)
                            continue
                        failures.append("{}: {}".format(base, error))
                        break
            if failures:
                GLib.idle_add(self.set_notice, "Failed: " + "; ".join(failures))
            elif total == 1:
                GLib.idle_add(self.set_notice, "Sent {}.".format(os.path.basename(paths[0])))
            else:
                GLib.idle_add(self.set_notice, "Sent {} files.".format(total))

        threading.Thread(target=worker, daemon=True).start()

    def send_clipboard(self, device_id):
        self.run_in_background(
            "send-clipboard " + device_id,
            "Sending clipboard…",
            "Clipboard sent.",
        )

    def confirm_unpair(self, device_id, name):
        dialog = Gtk.MessageDialog(
            transient_for=self,
            flags=Gtk.DialogFlags.MODAL,
            message_type=Gtk.MessageType.QUESTION,
            buttons=Gtk.ButtonsType.YES_NO,
            text="Unpair {}?".format(name),
        )
        dialog.format_secondary_text(
            "It will lose access immediately and must be paired again to reconnect."
        )
        response = dialog.run()
        dialog.destroy()
        if response == Gtk.ResponseType.YES:
            self.run_action("unpair " + device_id)

    def clear_devices(self):
        for child in self.devices_list.get_children():
            self.devices_list.remove(child)

    def render_devices(self, devices, connected, reports):
        self.clear_devices()
        if not devices:
            empty = Gtk.Label(label="No paired devices yet")
            empty.set_xalign(0)
            add_class(empty, "muted")
            self.devices_list.add(empty)
            self.devices_list.show_all()
            return

        for device in devices:
            device_id = str(device.get("deviceId", ""))
            valid_id = bool(DEVICE_ID_RE.fullmatch(device_id))
            online = device_id in connected
            device_name = str(device.get("name", "Unknown device"))

            row = Gtk.ListBoxRow()
            line = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=10)
            line.set_border_width(7)
            row.add(line)

            details = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=3)
            name = Gtk.Label(label=device_name)
            name.set_xalign(0)
            add_class(name, "title")
            details.pack_start(name, False, False, 0)

            state = Gtk.Label(label="● Connected" if online else "○ Offline")
            state.set_xalign(0)
            add_class(state, "online" if online else "muted")
            details.pack_start(state, False, False, 0)

            summary = describe_device_status(reports.get(device_id, {}))
            subtitle = Gtk.Label(label=summary if summary else device_id)
            subtitle.set_xalign(0)
            add_class(subtitle, "muted")
            details.pack_start(subtitle, False, False, 0)
            line.pack_start(details, True, True, 0)

            if valid_id:
                unpair = Gtk.Button.new_with_label("Unpair")
                add_class(unpair, "destructive-action")
                unpair.connect(
                    "clicked",
                    lambda _button, i=device_id, n=device_name: self.confirm_unpair(i, n),
                )
                line.pack_end(unpair, False, False, 0)

                clipboard = Gtk.Button.new_with_label("Send clipboard")
                clipboard.set_sensitive(online)
                clipboard.connect(
                    "clicked", lambda _button, i=device_id: self.send_clipboard(i)
                )
                line.pack_end(clipboard, False, False, 0)

                send = Gtk.Button.new_with_label("Send file…")
                send.set_sensitive(online)
                send.connect(
                    "clicked",
                    lambda _button, i=device_id, n=device_name: self.send_file(i, n),
                )
                line.pack_end(send, False, False, 0)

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

            self.remote_enabled = bool(status.get("remoteControlEnabled"))
            if self.remote_enabled:
                self.remote_label.set_text(
                    "Remote input from your phone is ON (turns off when the service restarts)"
                )
                self.remote_button.set_label("Disable remote input")
            else:
                self.remote_label.set_text("Remote input from your phone is off")
                self.remote_button.set_label("Enable remote input")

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

            paired = status.get("paired") or []
            connected = set(status.get("connected") or [])
            reports = {
                str(report.get("deviceId", "")): report
                for report in (status.get("deviceStatus") or [])
            }
            self.update_home(status, paired, connected, reports)
            signature = json.dumps([paired, sorted(connected), reports], sort_keys=True)
            if signature != self._rendered:
                self._rendered = signature
                self.render_devices(paired, connected, reports)
        except (OSError, RuntimeError, ValueError, json.JSONDecodeError) as error:
            self.status_title.set_text("Orbit daemon unavailable")
            self.status_details.set_text(
                "The background service is not responding. It should start automatically "
                "when you sign in.\n" + str(error)
            )
            self.pending_card.hide()
            if self._rendered is not None:
                self._rendered = None
                self.render_devices([], set(), {})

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
    # show_all() would reveal the pairing card even when no request is pending.
    pairing_pending = window.pending_card.get_visible()
    window.show_all()
    if not pairing_pending:
        window.pending_card.hide()
    Gtk.main()


if __name__ == "__main__":
    main()
