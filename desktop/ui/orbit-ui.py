#!/usr/bin/python3
"""Lightweight GTK3 control window for the Orbit local-network daemon."""

import json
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
from gi.repository import Gdk, GLib, Gtk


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
        self.set_default_size(720, 600)
        self.set_border_width(18)
        self.set_position(Gtk.WindowPosition.CENTER)
        self._rendered = None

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
        root.pack_start(self.missing_card, False, False, 0)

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
        root.pack_start(self.update_card, False, False, 0)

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
        root.pack_start(devices_card, True, True, 0)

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
