#!/usr/bin/python3
"""Lightweight GTK3 control window for the Orbit local-network daemon."""

import hashlib
import io
import json
import math
import os
import platform
import queue
import re
import shutil
import socket
import stat
import subprocess
import sys
import tarfile
import tempfile
import threading
import time
import urllib.parse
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
CHECK_INTERVAL_SECONDS = 6 * 3600
RESTART_DELAY_SECONDS = 2
DEVICE_ID_RE = re.compile(r"^[0-9a-f]{32}$")

CSS = b"""
window {
  background-color: #07060d;
  color: #edeaf7;
  font-size: 14px;
}
headerbar {
  background: #100d1c;
  color: #edeaf7;
  border-bottom: 1px solid #2a2342;
}
.card {
  background-color: #100d1c;
  border: 1px solid #2a2342;
  border-radius: 14px;
}
.title {
  color: #edeaf7;
  font-size: 16px;
  font-weight: bold;
}
.page-title {
  color: #edeaf7;
  font-size: 20px;
  font-weight: bold;
}
.muted {
  color: #9b96b3;
}
.accent {
  color: #b794fa;
}
.online {
  color: #34d399;
}
.warning-text {
  color: #fbbf24;
}
.error-text {
  color: #f87171;
}
button {
  background: #181428;
  color: #edeaf7;
  border: 1px solid #2a2342;
  border-radius: 10px;
  padding: 6px 14px;
}
button:hover {
  background: #221b38;
}
button:disabled {
  color: #8a85a3;
}
button.suggested-action {
  background: #7c3aed;
  border-color: #7c3aed;
  color: #ffffff;
}
button.suggested-action:hover {
  background: #6d28d9;
}
button.suggested-action:disabled {
  background: #2e1f5e;
  border-color: #2e1f5e;
  color: #b0a8d0;
}
button.destructive-action {
  background: #181428;
  color: #f87171;
  border-color: #4a2330;
}
button.tile {
  padding: 14px 8px;
  border-radius: 14px;
}
.sidebar {
  background-color: #100d1c;
  border-right: 1px solid #2a2342;
}
.brand {
  color: #edeaf7;
  font-size: 20px;
  font-weight: bold;
}
.nav-list, .nav-list row {
  background: transparent;
}
.nav-list row {
  padding: 10px 14px;
  margin: 2px 10px;
  border-radius: 10px;
  color: #9b96b3;
}
.nav-list row:hover {
  background: #181428;
}
.nav-list row:selected {
  background: #2e1f5e;
  color: #edeaf7;
}
.avatar-initial {
  background-color: #4f46e5;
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
  font-size: 28px;
  font-weight: bold;
}
.strip {
  background-color: #100d1c;
  border-bottom: 1px solid #2a2342;
}
.update-banner {
  background-color: #1e1640;
  border-bottom: 1px solid #5b3fb0;
}
.device-card {
  background-color: #181428;
  border: 1px solid #2a2342;
  border-radius: 14px;
}
.device-card-active {
  border-color: #8b5cf6;
}
.qr-frame {
  background-color: #f5f3ff;
  border-radius: 16px;
  padding: 12px;
}
.step-num {
  background-color: #2e1f5e;
  color: #c4b5fd;
  border-radius: 9999px;
  font-weight: bold;
}
button.flat-icon {
  padding: 6px 8px;
}
.pill {
  border-radius: 9999px;
  padding: 2px 10px;
  font-size: 12px;
}
.pill-online {
  background-color: rgba(52, 211, 153, 0.14);
  color: #34d399;
}
.pill-offline {
  background-color: rgba(155, 150, 179, 0.14);
  color: #9b96b3;
}
.pill-accent {
  background-color: rgba(139, 92, 246, 0.2);
  color: #c4b5fd;
}
.pill-warning {
  background-color: rgba(251, 191, 36, 0.14);
  color: #fbbf24;
}
.pill-error {
  background-color: rgba(248, 113, 113, 0.14);
  color: #f87171;
}
.banner {
  background-color: rgba(251, 191, 36, 0.12);
  border-radius: 12px;
}
.dropzone {
  border: 2px dashed #3b2d6b;
  border-radius: 14px;
  background-color: #100d1c;
}
.dropzone-active {
  border-color: #8b5cf6;
  background-color: #181428;
}
switch {
  background: #2a2342;
  border: 1px solid #3b2d6b;
}
switch:checked {
  background: #8b5cf6;
}
switch slider {
  background: #edeaf7;
}
progressbar trough {
  background: #2a2342;
  min-height: 8px;
  border-radius: 9999px;
}
progressbar progress {
  background: #8b5cf6;
  min-height: 8px;
  border-radius: 9999px;
}
stackswitcher button {
  border-radius: 0;
  padding: 8px 18px;
}
stackswitcher button:checked {
  background: #7c3aed;
  color: #ffffff;
}
entry, textview, textview text {
  background: #181428;
  color: #edeaf7;
  border-radius: 8px;
}
scrolledwindow, viewport {
  background: transparent;
}
"""


# Visible keyboard focus (docs/UI_SPEC.md 1.9). Kept apart from CSS so an unsupported property in it cannot affect the rest of the styling.
FOCUS_CSS = b"""
button:focus, entry:focus, switch:focus, stackswitcher button:focus, .nav-list row:focus {
  outline-color: #b794fa;
  outline-style: solid;
  outline-width: 2px;
  outline-offset: -2px;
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


# --- backup and restore (begin) ---
BACKUP_FILES = (
    "identity-cert.der",
    "identity-key.der",
    "trusted.json",
    "features.json",
    "quiet-hours.json",
    "settings.json",
    "device-name",
)
BACKUP_MANIFEST = "orbit-backup.json"
BACKUP_MAX_FILE = 20 * 1024 * 1024
OPENSSL_CIPHER = ["enc", "-aes-256-cbc", "-pbkdf2", "-iter", "200000", "-salt"]


def backup_member_allowed(name):
    if name in BACKUP_FILES or name == BACKUP_MANIFEST:
        return True
    parts = name.split("/")
    return len(parts) == 2 and parts[0] == "photos" and parts[1] not in ("", ".", "..") and "\\" not in parts[1]


def run_openssl(arguments, password):
    environment = dict(os.environ, ORBIT_BACKUP_PASSWORD=password)
    result = subprocess.run(
        ["openssl"] + OPENSSL_CIPHER + arguments + ["-pass", "env:ORBIT_BACKUP_PASSWORD"],
        env=environment, capture_output=True, timeout=60, check=False,
    )
    return result.returncode == 0


def create_backup(directory, destination, password):
    """Writes the settings, pairing and identity in `directory` to an encrypted file. Returns how many files it holds."""
    if not password:
        raise ValueError("Choose a password for the backup.")
    if shutil.which("openssl") is None:
        raise RuntimeError("openssl is not installed. Install it with: sudo apt install openssl")
    directory = Path(directory)
    with tempfile.TemporaryDirectory() as work:
        archive = Path(work) / "backup.tar.gz"
        count = 0
        with tarfile.open(archive, "w:gz") as tar:
            manifest = json.dumps({"format": 1, "kind": "desktop"}).encode()
            info = tarfile.TarInfo(BACKUP_MANIFEST)
            info.size = len(manifest)
            tar.addfile(info, io.BytesIO(manifest))
            for name in BACKUP_FILES:
                path = directory / name
                if path.is_file():
                    tar.add(path, arcname=name, recursive=False)
                    count += 1
            photos = directory / "photos"
            if photos.is_dir():
                for path in sorted(photos.iterdir()):
                    if path.is_file() and path.stat().st_size <= BACKUP_MAX_FILE:
                        tar.add(path, arcname="photos/" + path.name, recursive=False)
                        count += 1
        if not (directory / "identity-key.der").is_file():
            raise RuntimeError("There is no Orbit identity to back up yet. Start Orbit once first.")
        destination = Path(destination)
        if not run_openssl(["-in", str(archive), "-out", str(destination)], password):
            raise RuntimeError("openssl could not encrypt the backup.")
        os.chmod(destination, 0o600)
        return count


def restore_backup(directory, source, password):
    """Replaces the files in `directory` with the ones from an encrypted backup. Returns how many files were restored."""
    if shutil.which("openssl") is None:
        raise RuntimeError("openssl is not installed. Install it with: sudo apt install openssl")
    directory = Path(directory)
    with tempfile.TemporaryDirectory() as work:
        archive = Path(work) / "backup.tar.gz"
        if not run_openssl(["-d", "-in", str(source), "-out", str(archive)], password):
            raise ValueError("Wrong password, or this is not an Orbit backup.")
        try:
            with tarfile.open(archive, "r:gz") as tar:
                members = tar.getmembers()
                names = [member.name for member in members]
                if BACKUP_MANIFEST not in names:
                    raise ValueError("This is not an Orbit desktop backup.")
                payload = {}
                for member in members:
                    if member.name == BACKUP_MANIFEST:
                        continue
                    if not member.isreg() or not backup_member_allowed(member.name) or member.size > BACKUP_MAX_FILE:
                        raise ValueError("The backup contains something unexpected ({}).".format(member.name))
                    payload[member.name] = tar.extractfile(member).read()
        except (tarfile.TarError, EOFError, OSError) as error:
            raise ValueError("Wrong password, or this is not an Orbit backup.") from error
        if "identity-key.der" not in payload or "identity-cert.der" not in payload:
            raise ValueError("The backup has no identity, so it cannot restore pairing.")
        directory.mkdir(parents=True, exist_ok=True)
        os.chmod(directory, 0o700)
        for name, data in payload.items():
            target = directory / name
            target.parent.mkdir(parents=True, exist_ok=True)
            temporary = target.with_name(target.name + ".restoring")
            fd = os.open(temporary, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
            with os.fdopen(fd, "wb") as handle:
                handle.write(data)
            os.replace(temporary, target)
        return len(payload)
# --- backup and restore (end) ---


def lan_address():
    """This computer's address on the local network, or None."""
    probe = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        probe.connect(("192.0.2.1", 9))
        return probe.getsockname()[0]
    except OSError:
        return None
    finally:
        probe.close()


def pairing_link(host, port, fingerprint, token, name):
    return "orbit://pair?" + urllib.parse.urlencode({"h": host, "p": port, "f": fingerprint, "t": token, "n": name})


# Deep violet modules on a pale lavender ground: on-brand and still high contrast for any scanner.
QR_DARK = "#2e1065"
QR_LIGHT = "#f5f3ff"


def qr_png(text):
    """PNG bytes of a QR code for `text`, from python3-qrcode or the qrencode tool, or None when neither is installed."""
    try:
        import qrcode  # type: ignore
        buffer = io.BytesIO()
        code = qrcode.QRCode(box_size=7, border=1, error_correction=qrcode.constants.ERROR_CORRECT_M)
        code.add_data(text)
        code.make(fit=True)
        code.make_image(fill_color=QR_DARK, back_color=QR_LIGHT).save(buffer, "PNG")
        return buffer.getvalue()
    except ImportError:
        pass
    except (OSError, ValueError):
        return None
    tool = shutil.which("qrencode")
    if tool:
        try:
            result = subprocess.run([tool, "-t", "PNG", "-o", "-", "-s", "7", "-m", "1", "--foreground=" + QR_DARK.lstrip("#"), "--background=" + QR_LIGHT.lstrip("#"), text], capture_output=True, timeout=10, check=True)
            return result.stdout
        except (OSError, subprocess.SubprocessError):
            return None
    return None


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
        "sums": urls.get("SHA256SUMS"),
        "notes": str(release.get("body") or "").strip(),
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


def verify_download(path, sums_url, asset_name):
    """Checks the file against the release's SHA256SUMS; releases without one are accepted (TLS still protects the download)."""
    if not sums_url:
        return
    if not sums_url.startswith(RELEASE_URL_PREFIX):
        raise RuntimeError("refusing to read checksums from an unexpected address")
    with urllib.request.urlopen(sums_url, timeout=15) as response:
        sums = response.read().decode("utf-8", "replace")
    expected = None
    for line in sums.splitlines():
        parts = line.split(None, 1)
        if len(parts) == 2 and parts[1].strip().lstrip("*") == asset_name:
            expected = parts[0].lower()
    if not expected or not re.fullmatch(r"[0-9a-f]{64}", expected):
        raise RuntimeError("the release has no checksum for {}".format(asset_name))
    digest = hashlib.sha256()
    with open(path, "rb") as handle:
        for chunk in iter(lambda: handle.read(256 * 1024), b""):
            digest.update(chunk)
    if digest.hexdigest() != expected:
        raise RuntimeError("the download is corrupted (checksum mismatch)")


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
        self.image.show()
        self.initial.show()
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


DEFAULT_SETTINGS = {
    "launchOnStartup": True,
    "minimizeToTray": True,
    "autoUpdateCheck": True,
    "notifyUpdates": True,
    "activityClearedAt": 0,
}


def settings_path():
    return config_dir() / "settings.json"


def load_settings():
    """The saved settings merged over the defaults; the second value is True on the very first run."""
    settings = dict(DEFAULT_SETTINGS)
    try:
        saved = json.loads(settings_path().read_text())
    except (OSError, ValueError):
        return settings, True
    if isinstance(saved, dict):
        for key, default in DEFAULT_SETTINGS.items():
            if isinstance(saved.get(key), type(default)):
                settings[key] = saved[key]
    return settings, False


def save_settings(settings):
    try:
        directory = config_dir()
        directory.mkdir(parents=True, exist_ok=True)
        temporary = directory / "settings.json.tmp"
        temporary.write_text(json.dumps(settings, indent=2))
        os.replace(temporary, settings_path())
    except OSError:
        pass


def autostart_file():
    base = os.environ.get("XDG_CONFIG_HOME") or os.path.join(os.path.expanduser("~"), ".config")
    return Path(base) / "autostart" / "orbit-ui.desktop"


def set_autostart(enabled):
    """Starts the Orbit window (hidden in the tray) at login, or stops doing so."""
    path = autostart_file()
    if not enabled:
        try:
            path.unlink()
        except OSError:
            pass
        return
    appimage = os.environ.get("APPIMAGE")
    command = '"{}" --background'.format(appimage) if appimage else "orbit-ui --background"
    try:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(
            "[Desktop Entry]\nType=Application\nName=Orbit\nExec={}\nTerminal=false\n"
            "X-GNOME-Autostart-enabled=true\n".format(command)
        )
    except OSError:
        pass


def os_name():
    try:
        return str(platform.freedesktop_os_release().get("PRETTY_NAME", "Linux"))
    except (OSError, AttributeError):
        return "Linux"


def format_bytes(count):
    gigabyte = 1024 ** 3
    if count >= gigabyte:
        return "{:.1f} GB".format(count / gigabyte)
    return "{} MB".format(int(count // (1024 ** 2)))


def label(text="", css=None, wrap=False, selectable=False, xalign=0):
    widget = Gtk.Label(label=text)
    widget.set_xalign(xalign)
    widget.set_line_wrap(wrap)
    widget.set_selectable(selectable)
    if css:
        add_class(widget, css)
    return widget


def brand_asset(name):
    """The Orbit logo files: next to a source checkout, in the installed package or inside an AppImage."""
    here = Path(__file__).resolve()
    for folder in (here.parents[2] / "branding", Path("/usr/share/orbit"), here.parents[1] / "share" / "orbit"):
        candidate = folder / name
        if candidate.is_file():
            return str(candidate)
    return None


def brand_image(name, height, fallback_icon="network-workgroup-symbolic"):
    """The real logo scaled to `height` pixels, or a theme icon when the file is not installed."""
    path = brand_asset(name)
    if path:
        try:
            pixbuf = GdkPixbuf.Pixbuf.new_from_file(path)
            width = max(1, round(pixbuf.get_width() * height / pixbuf.get_height()))
            image = Gtk.Image.new_from_pixbuf(pixbuf.scale_simple(width, height, GdkPixbuf.InterpType.BILINEAR))
            image.get_accessible().set_name("Orbit")
            return image
        except GLib.Error:
            pass
    return icon_image(fallback_icon, height)


def icon_image(name, size=18):
    theme = Gtk.IconTheme.get_default()
    if not theme.has_icon(name):
        name = "applications-other-symbolic"
    image = Gtk.Image.new_from_icon_name(name, Gtk.IconSize.BUTTON)
    image.set_pixel_size(size)
    return image


def card(spacing=10, padding=16, horizontal=False):
    box = Gtk.Box(
        orientation=Gtk.Orientation.HORIZONTAL if horizontal else Gtk.Orientation.VERTICAL,
        spacing=spacing,
    )
    box.set_border_width(padding)
    add_class(box, "card")
    return box


def push_button(text, callback=None, css=None, icon=None):
    button = Gtk.Button()
    content = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=8)
    if icon:
        content.pack_start(icon_image(icon), False, False, 0)
    content.pack_start(Gtk.Label(label=text), False, False, 0)
    content.set_halign(Gtk.Align.CENTER)
    button.add(content)
    if css:
        add_class(button, css)
    if callback:
        button.connect("clicked", callback)
    return button


def tile_button(text, icon, callback):
    button = Gtk.Button()
    content = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=6)
    content.pack_start(icon_image(icon, 24), False, False, 0)
    content.pack_start(Gtk.Label(label=text), False, False, 0)
    button.add(content)
    add_class(button, "tile")
    button.connect("clicked", callback)
    return button


def pill(text, kind):
    widget = Gtk.Label(label=text)
    add_class(widget, "pill")
    add_class(widget, "pill-" + kind)
    widget.set_halign(Gtk.Align.START)
    widget.set_valign(Gtk.Align.CENTER)
    return widget


def empty_state(icon, text, button_text=None, callback=None):
    box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=10)
    box.set_border_width(12)
    glyph = icon_image(icon, 40)
    glyph.set_opacity(0.6)
    box.pack_start(glyph, False, False, 0)
    message = label(text, "muted", wrap=True, xalign=0.5)
    message.set_justify(Gtk.Justification.CENTER)
    box.pack_start(message, False, False, 0)
    if button_text and callback:
        action = push_button(button_text, callback, "suggested-action")
        action.set_halign(Gtk.Align.CENTER)
        box.pack_start(action, False, False, 0)
    return box


def toggle_row(title, helper, active, callback):
    row = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=12)
    text = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=2)
    text.pack_start(label(title), False, False, 0)
    if helper:
        text.pack_start(label(helper, "muted", wrap=True), False, False, 0)
    row.pack_start(text, True, True, 0)
    switch = Gtk.Switch()
    switch.set_active(active)
    switch.set_valign(Gtk.Align.CENTER)
    switch.connect("notify::active", lambda widget, _param: callback(widget.get_active()))
    row.pack_end(switch, False, False, 0)
    return row, switch


def value_row(name, value, selectable=True):
    box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=2)
    box.pack_start(label(name, "muted"), False, False, 0)
    box.pack_start(label(value, wrap=True, selectable=selectable), False, False, 0)
    return box


def progress_row(text, fraction):
    box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=4)
    box.pack_start(label(text), False, False, 0)
    bar = Gtk.ProgressBar()
    bar.set_fraction(max(0.0, min(1.0, fraction)))
    box.pack_start(bar, False, False, 0)
    return box


def format_size(count):
    value = float(count)
    for unit in ("B", "KB", "MB", "GB"):
        if value < 1024 or unit == "GB":
            return "{:.0f} {}".format(value, unit) if unit == "B" else "{:.1f} {}".format(value, unit)
        value /= 1024


def transfer_row(entry):
    total = entry.get("total") or 0
    done = entry.get("done") or 0
    fraction = done / total if total else 0.0
    verb = "Sending" if entry.get("direction") == "sending" else "Receiving"
    speed = entry.get("bytesPerSecond") or 0
    text = "{} {} · {}% · {} of {}".format(verb, entry.get("name", "file"), int(fraction * 100), format_size(done), format_size(total))
    if speed:
        text += " · {}/s".format(format_size(speed))
    return progress_row(text, fraction)


def clear_children(container):
    for child in container.get_children():
        container.remove(child)


def activity_row(entry):
    icons = {
        "connection": "network-wireless-symbolic",
        "sent": "go-up-symbolic",
        "received": "go-down-symbolic",
        "failure": "dialog-warning-symbolic",
    }
    row = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=10)
    marker = icon_image(icons.get(entry.get("kind"), "emblem-default-symbolic"), 16)
    add_class(marker, "warning-text" if entry.get("kind") == "failure" else "accent")
    row.pack_start(marker, False, False, 0)
    text = label(str(entry.get("text", "")))
    text.set_ellipsize(3)
    row.pack_start(text, True, True, 0)
    row.pack_end(label(relative_time(entry.get("at", 0)), "muted"), False, False, 0)
    return row


def clipboard_row(entry, on_copy):
    row = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=10)
    marker = Gtk.Label(label="\u2193" if entry.get("direction") == "received" else "\u2191")
    add_class(marker, "accent")
    row.pack_start(marker, False, False, 0)
    text = str(entry.get("text", ""))
    shown = " ".join(text.split())[:160]
    preview = label(shown)
    preview.set_ellipsize(3)
    preview.set_tooltip_text(text[:600])
    row.pack_start(preview, True, True, 0)
    row.pack_end(push_button("Copy", lambda _b: on_copy(text)), False, False, 0)
    row.pack_end(label(relative_time(entry.get("at", 0)), "muted"), False, False, 0)
    return row


def release_note_lines(notes, limit=12):
    """The user-facing lines of a release description: bullets become dots, headings and the footer are dropped."""
    lines = []
    for raw in str(notes or "").splitlines():
        line = raw.strip()
        if not line or line.startswith("#") or line.startswith("Commit ") or line.startswith("SHA256"):
            continue
        if line[:2] in ("- ", "* "):
            line = "\u2022 " + line[2:].strip()
        lines.append(line)
    return lines[:limit]


def notification_row(entry, on_reply=None):
    box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=2)
    head = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=10)
    app = str(entry.get("app", "")).rsplit(".", 1)[-1] or "app"
    title = label("{} \u00b7 {}".format(app, entry.get("title", "")), "title")
    title.set_ellipsize(3)
    head.pack_start(title, True, True, 0)
    head.pack_end(label(relative_time(entry.get("at", 0)), "muted"), False, False, 0)
    box.pack_start(head, False, False, 0)
    body = label(" ".join(str(entry.get("body", "")).split())[:240], "muted")
    body.set_ellipsize(3)
    box.pack_start(body, False, False, 0)
    if on_reply is not None and entry.get("replyId"):
        reply = push_button("Reply", lambda _b, e=entry: on_reply(e))
        reply.set_halign(Gtk.Align.START)
        box.pack_start(reply, False, False, 0)
    return box


NAV_ITEMS = [
    ("home", "Home", "go-home-symbolic"),
    ("transfer", "File Transfer", "document-send-symbolic"),
    ("clipboard", "Clipboard", "edit-paste-symbolic"),
    ("notifications", "Notifications", "preferences-system-notifications-symbolic"),
    ("remote", "Remote Control", "input-mouse-symbolic"),
    ("battery", "Battery", "battery-good-symbolic"),
    ("devices", "Devices", "phone-symbolic"),
    ("settings", "Settings", "preferences-system-symbolic"),
]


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


class Tray:
    """A notification-area icon. Uses the classic GTK status icon, which XFCE's panel supports without extra libraries."""

    def __init__(self, window):
        self.window = window
        self.icon = None
        try:
            theme = Gtk.IconTheme.get_default()
            name = "orbit" if theme.has_icon("orbit") else "network-workgroup"
            self.icon = Gtk.StatusIcon.new_from_icon_name(name)
            self.icon.set_tooltip_text("Orbit")
            self.icon.connect("activate", lambda _icon: window.toggle_visibility())
            self.icon.connect("popup-menu", self.on_menu)
        except (GLib.Error, TypeError, AttributeError):
            self.icon = None

    def available(self):
        try:
            return self.icon is not None and self.icon.is_embedded()
        except (GLib.Error, AttributeError):
            return False

    def on_menu(self, icon, button, time):
        menu = Gtk.Menu()
        show = Gtk.MenuItem(label="Open Orbit")
        show.connect("activate", lambda _item: self.window.present_window())
        menu.append(show)
        quit_item = Gtk.MenuItem(label="Quit Orbit window")
        quit_item.connect("activate", lambda _item: Gtk.main_quit())
        menu.append(quit_item)
        menu.show_all()
        menu.popup(None, None, Gtk.StatusIcon.position_menu, icon, button, time)


def mirror_socket_path():
    runtime = os.environ.get("XDG_RUNTIME_DIR")
    if runtime:
        return Path(runtime) / "orbit-mirror.sock"
    config = os.environ.get("ORBIT_CONFIG_DIR")
    if config:
        return Path(config) / "orbit-mirror.sock"
    return config_dir() / "orbit-mirror.sock"


MIRROR_PACKAGES = {
    "appsrc": "gstreamer1.0-plugins-base",
    "videoconvert": "gstreamer1.0-plugins-base",
    "h264parse": "gstreamer1.0-plugins-bad",
    "avdec_h264": "gstreamer1.0-libav",
    "gtksink": "gstreamer1.0-gtk3",
}
MIRROR_BASE_PACKAGES = "gir1.2-gst-plugins-base-1.0 gstreamer1.0-plugins-good"

# Name, longest side in pixels, frames per second, kilobits per second.
MIRROR_PRESETS = [
    ("Smooth (light on this PC)", 960, 30, 2500),
    ("Balanced", 1280, 30, 4000),
    ("Sharp", 1600, 24, 6000),
]


def load_gstreamer():
    """Returns (Gst, "") when the video decoder is usable, otherwise (None, apt packages to install)."""
    try:
        gi.require_version("Gst", "1.0")
        from gi.repository import Gst
        Gst.init(None)
    except (ValueError, ImportError):
        return None, MIRROR_BASE_PACKAGES + " " + " ".join(sorted(set(MIRROR_PACKAGES.values())))
    missing = sorted({package for element, package in MIRROR_PACKAGES.items() if Gst.ElementFactory.find(element) is None})
    if missing:
        return None, " ".join(missing)
    return Gst, ""


class MirrorWindow(Gtk.Window):
    """Shows the phone's screen and turns mouse input into taps and swipes."""

    def __init__(self, gst, device_id, device_name, on_closed):
        super().__init__(title="{} · Orbit".format(device_name))
        self.gst = gst
        self.device_id = device_id
        self.on_closed = on_closed
        self.video_size = (0, 0)
        self.screen_size = (0, 0)
        self.press = None
        self.closed = False
        self.inputs = queue.Queue(maxsize=64)
        self.set_default_size(420, 820)

        layout = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=6)
        layout.set_border_width(8)
        self.add(layout)

        bar = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=6)
        for text, command in (("Back", "back"), ("Home", "home"), ("Recents", "recents")):
            bar.pack_start(push_button(text, lambda _b, c=command: self.send_input("remote {} {}".format(self.device_id, c))), False, False, 0)
        bar.pack_end(push_button("Stop", lambda _b: self.close(), "suggested-action"), False, False, 0)
        layout.pack_start(bar, False, False, 0)

        typing = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=6)
        self.text_entry = Gtk.Entry()
        self.text_entry.set_placeholder_text("Text for the selected field on the phone")
        self.text_entry.set_max_length(500)
        self.text_entry.connect("activate", self.send_text)
        typing.pack_start(self.text_entry, True, True, 0)
        typing.pack_start(push_button("Set text", self.send_text), False, False, 0)
        layout.pack_start(typing, False, False, 0)

        self.stack = Gtk.Stack()
        self.message = label("Waiting for the phone. Tap Allow on the phone when Android asks.", "muted", wrap=True, xalign=0.5)
        self.stack.add_named(self.message, "message")
        self.pipeline = self.build_pipeline()
        self.stack.add_named(self.video_box, "video")
        layout.pack_start(self.stack, True, True, 0)

        self.stats = label("", "muted")
        layout.pack_start(self.stats, False, False, 0)
        layout.pack_start(label("Click = tap · drag = swipe · hold = long press · wheel = scroll · right-click = Back", "muted", wrap=True), False, False, 0)

        self.connect("delete-event", self.on_delete)
        threading.Thread(target=self.input_loop, daemon=True).start()
        threading.Thread(target=self.stream_loop, daemon=True).start()
        self.timer = GLib.timeout_add_seconds(1, self.poll_status)
        self.show_all()
        self.stack.set_visible_child_name("message")
        self.pipeline.set_state(self.gst.State.PLAYING)

    # ----- video -----

    def build_pipeline(self):
        Gst = self.gst
        description = (
            "appsrc name=src is-live=true format=time block=false max-bytes=1500000 "
            "caps=video/x-h264,stream-format=byte-stream "
            "! h264parse ! avdec_h264 max-threads=2 ! videoconvert ! gtksink name=sink sync=false"
        )
        try:
            pipeline = Gst.parse_launch(description.replace("block=false", "block=false leaky-type=downstream"))
        except GLib.Error:
            pipeline = Gst.parse_launch(description)
        self.source = pipeline.get_by_name("src")
        self.sink = pipeline.get_by_name("sink")
        widget = self.sink.get_property("widget")
        self.video_box = Gtk.EventBox()
        self.video_box.set_above_child(True)
        self.video_box.add_events(
            Gdk.EventMask.BUTTON_PRESS_MASK | Gdk.EventMask.BUTTON_RELEASE_MASK | Gdk.EventMask.SCROLL_MASK
        )
        self.video_box.connect("button-press-event", self.on_press)
        self.video_box.connect("button-release-event", self.on_release)
        self.video_box.connect("scroll-event", self.on_scroll)
        self.video_box.add(widget)
        bus = pipeline.get_bus()
        bus.add_signal_watch()
        bus.connect("message::error", self.on_pipeline_error)
        return pipeline

    def on_pipeline_error(self, _bus, message):
        error, _debug = message.parse_error()
        self.show_message("The video decoder stopped: {}".format(error.message))

    def stream_loop(self):
        """Feeds the daemon's raw H.264 stream into the decoder."""
        Gst = self.gst
        try:
            with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as connection:
                connection.connect(str(mirror_socket_path()))
                while not self.closed:
                    chunk = connection.recv(65536)
                    if not chunk:
                        break
                    self.source.emit("push-buffer", Gst.Buffer.new_wrapped(chunk))
        except OSError as error:
            GLib.idle_add(self.show_message, "Could not reach the Orbit service: {}".format(error))
            return
        if not self.closed:
            GLib.idle_add(self.show_message, "Screen sharing ended.")

    # ----- state -----

    def show_message(self, text):
        self.message.set_text(text)
        self.stack.set_visible_child_name("message")
        return False

    def poll_status(self):
        if self.closed:
            return False

        def worker():
            try:
                mirror = request("status").get("mirror")
            except (OSError, RuntimeError, ValueError):
                return
            GLib.idle_add(self.apply_status, mirror)

        threading.Thread(target=worker, daemon=True).start()
        return True

    def apply_status(self, mirror):
        if self.closed:
            return False
        if not mirror:
            self.show_message("Screen sharing ended.")
            return False
        state = mirror.get("state")
        if state == "started":
            size = (mirror.get("width", 0), mirror.get("height", 0))
            if size != self.video_size and size[0] and size[1]:
                self.video_size = size
                self.fit_window(size)
            self.screen_size = (mirror.get("screenWidth", 0), mirror.get("screenHeight", 0))
            self.stack.set_visible_child_name("video")
            self.stats.set_text("{}×{} · {} fps · {:.1f} Mbps".format(
                size[0], size[1], mirror.get("fps", 0), mirror.get("kbps", 0) / 1000.0))
        elif state == "requested":
            self.show_message("Waiting for the phone. Tap Allow on the phone when Android asks.")
        elif state == "denied":
            self.show_message(mirror.get("message") or "Screen sharing was declined on the phone.")
        else:
            self.show_message(mirror.get("message") or "Screen sharing stopped.")
        return False

    def fit_window(self, size):
        screen = Gdk.Screen.get_default()
        available = max(300, screen.get_height() - 180)
        height = min(available, 900)
        width = max(240, int(height * size[0] / size[1]))
        self.resize(width + 16, height + 150)

    # ----- input -----

    def video_rect(self):
        """Where the picture sits inside the widget (it is centred and keeps its aspect ratio)."""
        allocation = self.video_box.get_allocation()
        vw, vh = self.video_size
        if not vw or not vh or allocation.width <= 0 or allocation.height <= 0:
            return None
        scale = min(allocation.width / vw, allocation.height / vh)
        width, height = vw * scale, vh * scale
        return ((allocation.width - width) / 2, (allocation.height - height) / 2, width, height)

    def to_phone(self, x, y):
        rect = self.video_rect()
        sw, sh = self.screen_size
        if rect is None or not sw or not sh:
            return None
        left, top, width, height = rect
        fx, fy = (x - left) / width, (y - top) / height
        if not (0 <= fx <= 1 and 0 <= fy <= 1):
            return None
        return min(sw - 1, int(fx * sw)), min(sh - 1, int(fy * sh))

    def on_press(self, _widget, event):
        if event.button == 3:
            self.send_input("remote {} back".format(self.device_id))
        elif event.button == 1:
            self.press = (event.x, event.y, event.time)
        return True

    def on_release(self, _widget, event):
        if event.button != 1 or self.press is None:
            return True
        x0, y0, t0 = self.press
        self.press = None
        start = self.to_phone(x0, y0)
        end = self.to_phone(event.x, event.y)
        if start is None or end is None:
            return True
        held = max(0, event.time - t0)
        if math.hypot(event.x - x0, event.y - y0) < 8:
            if held > 450:
                self.send_input("remote {} tap {} {} {}".format(self.device_id, start[0], start[1], min(held, 1500)))
            else:
                self.send_input("remote {} tap {} {}".format(self.device_id, start[0], start[1]))
        else:
            self.send_input("remote {} swipe {} {} {} {} {}".format(
                self.device_id, start[0], start[1], end[0], end[1], max(100, min(held, 1500))))
        return True

    def on_scroll(self, _widget, event):
        point = self.to_phone(event.x, event.y)
        if point is None:
            return True
        sw, sh = self.screen_size
        step = int(sh * 0.2)
        if event.direction == Gdk.ScrollDirection.UP:
            start, end = max(0, point[1] - step), min(sh - 1, point[1] + step)
        elif event.direction == Gdk.ScrollDirection.DOWN:
            start, end = min(sh - 1, point[1] + step), max(0, point[1] - step)
        else:
            return True
        self.send_input("remote {} swipe {} {} {} {} 250".format(self.device_id, point[0], start, point[0], end))
        return True

    def send_text(self, _widget):
        text = self.text_entry.get_text().strip()
        if text:
            self.send_input("remote {} text {}".format(self.device_id, text))
            self.text_entry.set_text("")

    def send_input(self, command):
        if not self.inputs.full():
            self.inputs.put(command)

    def input_loop(self):
        while True:
            command = self.inputs.get()
            if command is None:
                return
            try:
                request(command, 3.0)
            except (OSError, RuntimeError, ValueError):
                pass

    # ----- closing -----

    def on_delete(self, _window, _event):
        self.shutdown()
        return False

    def shutdown(self):
        if self.closed:
            return
        self.closed = True
        try:
            self.inputs.put_nowait(None)
        except queue.Full:
            pass
        try:
            self.pipeline.set_state(self.gst.State.NULL)
        except Exception:
            pass

        def worker():
            try:
                request("mirror-stop " + self.device_id)
            except (OSError, RuntimeError, ValueError):
                pass

        threading.Thread(target=worker, daemon=True).start()
        self.on_closed()


class OrbitWindow(Gtk.Window):
    def __init__(self):
        super().__init__(title="Orbit")
        self.set_default_size(1000, 680)
        # Smallest size the layout is designed for (docs/UI_SPEC.md 1.4).
        self.set_size_request(900, 600)
        self.set_icon_name("orbit")
        icon_file = brand_asset("icons/orbit-128.png")
        if icon_file:
            try:
                self.set_icon_from_file(icon_file)
            except GLib.Error:
                pass
        self.set_position(Gtk.WindowPosition.CENTER)
        self._rendered = None
        self._activity_rendered = None
        self._battery_rendered = None
        self.remote_enabled = False
        self.home_target = None
        self.update_release = None
        self.missing_command = ""
        self.paired_devices = []
        self.settings, first_run = load_settings()
        if first_run:
            # Starting with the computer is on by default (docs/UI_SPEC.md section 10).
            save_settings(self.settings)
            set_autostart(self.settings["launchOnStartup"])

        header = Gtk.HeaderBar()
        header.set_show_close_button(True)
        header.set_title("Orbit")
        self.set_titlebar(header)

        outer = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=0)
        self.add(outer)
        self.stack = Gtk.Stack()
        self.stack.set_transition_type(Gtk.StackTransitionType.CROSSFADE)
        self.nav_list = Gtk.ListBox()
        self.about_list = Gtk.ListBox()
        outer.pack_start(self.build_sidebar(), False, False, 0)

        content = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=0)
        outer.pack_start(content, True, True, 0)
        content.pack_start(self.build_strip(), False, False, 0)
        content.pack_start(self.build_update_banner(), False, False, 0)

        body = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=12)
        body.set_border_width(18)
        content.pack_start(body, True, True, 0)
        self.build_pending_card()
        body.pack_start(self.pending_card, False, False, 0)
        body.pack_start(self.stack, True, True, 0)
        self.notice = label("", "accent", wrap=True)
        body.pack_start(self.notice, False, False, 0)

        self.build_home()
        self.build_transfer()
        self.build_clipboard()
        self.build_notifications()
        self.build_remote()
        self.build_battery()
        self.build_devices()
        self.build_share()
        self.build_settings()
        self.build_about()
        self.add_nav_rows()

        self.tray = Tray(self)
        self.connect("delete-event", self.on_delete)
        self.connect("destroy", Gtk.main_quit)
        self.check_requirements()
        if self.settings["autoUpdateCheck"]:
            self.check_updates(manual=False, startup=True)
        else:
            self.set_update_status("Automatic update checks are off. Use Check for updates.")
        self.refresh()
        GLib.timeout_add_seconds(POLL_SECONDS, self.refresh)
        GLib.timeout_add_seconds(1800, self.periodic_update_check)

    def periodic_update_check(self):
        if self.settings["autoUpdateCheck"]:
            self.check_updates(manual=False)
        return True

    def notify_update(self, latest):
        """Shows a desktop notification once per new version, even while the window is hidden."""
        if not self.settings["notifyUpdates"]:
            return
        marker = config_dir() / "update-notified"
        try:
            if marker.read_text().strip() == latest["version"]:
                return
        except OSError:
            pass
        try:
            marker.parent.mkdir(parents=True, exist_ok=True)
            marker.write_text(latest["version"])
        except OSError:
            pass
        try:
            subprocess.Popen(
                ["notify-send", "-a", "Orbit", "-i", "orbit", "Orbit update available",
                 "Version {} is ready. Open Orbit > Settings > Updates to install it.".format(latest["version"])],
                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
            )
        except OSError:
            pass

    # ----- window behaviour -----

    def on_delete(self, _window, _event):
        if self.settings["minimizeToTray"] and self.tray.available():
            self.hide()
            return True
        return False

    def toggle_visibility(self):
        if self.get_visible():
            self.hide()
        else:
            self.present_window()

    def present_window(self):
        self.show()
        self.present()

    # ----- structure -----

    def build_sidebar(self):
        sidebar = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=0)
        sidebar.set_size_request(220, -1)
        add_class(sidebar, "sidebar")
        brand = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=10)
        brand.set_border_width(18)
        if brand_asset("orbit-lockup.png"):
            brand.pack_start(brand_image("orbit-lockup.png", 46), False, False, 0)
        else:
            brand.pack_start(brand_image("orbit-mark.png", 28), False, False, 0)
            brand.pack_start(label("Orbit", "brand"), False, False, 0)
        sidebar.pack_start(brand, False, False, 0)

        for lst in (self.nav_list, self.about_list):
            add_class(lst, "nav-list")
            lst.set_selection_mode(Gtk.SelectionMode.SINGLE)
            lst.connect("row-selected", self.on_row_selected)
        sidebar.pack_start(self.nav_list, False, False, 0)
        sidebar.pack_start(Gtk.Box(), True, True, 0)
        sidebar.pack_start(self.about_list, False, False, 0)

        footer = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=2)
        footer.set_border_width(16)
        footer.pack_start(label("Orbit v{}".format(installed_version_label()), "muted"), False, False, 0)
        footer.pack_start(label("Connected. Together.", "accent"), False, False, 0)
        sidebar.pack_start(footer, False, False, 0)
        return sidebar

    def add_nav_rows(self):
        self.nav_rows = {}
        entries = [(self.nav_list, item) for item in NAV_ITEMS]
        entries.append((self.about_list, ("about", "About Orbit", "help-about-symbolic")))
        for lst, (name, title, icon) in entries:
            row = Gtk.ListBoxRow()
            row.page_name = name
            line = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=12)
            line.pack_start(icon_image(icon), False, False, 0)
            line.pack_start(Gtk.Label(label=title, xalign=0), True, True, 0)
            row.add(line)
            lst.add(row)
            self.nav_rows[name] = (lst, row)
        self.navigating = False
        self.navigate("home")

    def on_row_selected(self, lst, row):
        if row is None or self.navigating:
            return
        self.navigate(row.page_name)

    def navigate(self, name):
        """Shows a page and highlights its sidebar row; pages without a row (such as Share) clear the highlight."""
        self.navigating = True
        try:
            self.stack.set_visible_child_name(name)
            for key, (lst, row) in self.nav_rows.items():
                if key == name:
                    lst.select_row(row)
                else:
                    if lst.get_selected_row() is row:
                        lst.unselect_row(row)
        finally:
            self.navigating = False

    def build_strip(self):
        strip = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=10)
        strip.set_border_width(14)
        add_class(strip, "strip")
        self.strip_dot = label("●", "muted")
        strip.pack_start(self.strip_dot, False, False, 0)
        column = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=0)
        self.strip_title = label("Starting…", "title")
        self.strip_detail = label("", "muted")
        column.pack_start(self.strip_title, False, False, 0)
        column.pack_start(self.strip_detail, False, False, 0)
        strip.pack_start(column, True, True, 0)
        return strip

    def build_update_banner(self):
        banner = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=12)
        banner.set_border_width(12)
        add_class(banner, "update-banner")
        column = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=2)
        self.banner_title = label("", "title")
        self.banner_notes = label("", "muted", wrap=True)
        self.banner_notes.set_max_width_chars(80)
        column.pack_start(self.banner_title, False, False, 0)
        column.pack_start(self.banner_notes, False, False, 0)
        banner.pack_start(column, True, True, 0)
        banner.pack_end(push_button("Not now", lambda _b: self.dismiss_update_banner()), False, False, 0)
        self.banner_update = push_button("Update now", lambda b: self.apply_update(b), "suggested-action")
        banner.pack_end(self.banner_update, False, False, 0)
        banner.pack_end(push_button("What's new", lambda _b: self.open_updates()), False, False, 0)
        banner.set_no_show_all(True)
        banner.hide()
        self.update_banner = banner
        return banner

    def dismiss_update_banner(self):
        self.update_banner.hide()

    def open_updates(self):
        self.navigate("settings")
        self.settings_categories.select_row(self.settings_rows["updates"])

    def new_page(self, name, title=None):
        """A scrolling page in the stack; returns the box to fill."""
        scroller = Gtk.ScrolledWindow()
        scroller.set_policy(Gtk.PolicyType.NEVER, Gtk.PolicyType.AUTOMATIC)
        box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=14)
        box.set_border_width(2)
        scroller.add(box)
        self.stack.add_named(scroller, name)
        if title:
            box.pack_start(label(title, "page-title"), False, False, 0)
        return box

    def build_pending_card(self):
        self.pending_card = card(10)
        self.pending_card.pack_start(label("Pairing request", "title"), False, False, 0)
        self.pending_details = label("", wrap=True)
        self.pending_card.pack_start(self.pending_details, False, False, 0)
        actions = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=8)
        self.pending_card.pack_start(actions, False, False, 0)
        actions.pack_start(push_button("Accept pairing", lambda _b: self.run_action("accept"), "suggested-action"), False, False, 0)
        actions.pack_start(push_button("Reject", lambda _b: self.run_action("reject")), False, False, 0)
        self.pending_card.set_no_show_all(True)

    def require_target(self, action):
        """Runs action(device_id, name) for the connected phone, or sends the user to Devices."""
        if self.home_target is None:
            self.set_notice("Connect your phone first.")
            self.navigate("devices")
            return
        action(*self.home_target)

    def device_card(self, parent, heading):
        box = card(14, 16, horizontal=True)
        parent.pack_start(box, True, True, 0)
        avatar = Avatar(64)
        box.pack_start(avatar, False, False, 0)
        text = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=3)
        box.pack_start(text, True, True, 0)
        tag = pill(heading, "offline")
        text.pack_start(tag, False, False, 0)
        name = label("—", "title")
        text.pack_start(name, False, False, 0)
        detail = label("", "muted", wrap=True)
        text.pack_start(detail, False, False, 0)
        state = pill("Offline", "offline")
        text.pack_start(state, False, False, 0)
        return {"avatar": avatar, "name": name, "detail": detail, "state": state, "tag": tag}

    # ----- pages -----

    def build_home(self):
        page = self.new_page("home")

        self.missing_card = card(8)
        page.pack_start(self.missing_card, False, False, 0)
        self.missing_card.pack_start(label("Missing on this computer", "title"), False, False, 0)
        self.missing_details = label("", "muted", wrap=True, selectable=True)
        self.missing_card.pack_start(self.missing_details, False, False, 0)
        copy_command = push_button("Copy command", self.copy_install_command)
        copy_command.set_halign(Gtk.Align.START)
        self.missing_card.pack_start(copy_command, False, False, 0)

        self.update_card = card(8)
        page.pack_start(self.update_card, False, False, 0)
        self.update_card.pack_start(label("Update available", "title"), False, False, 0)
        self.update_details = label("", "muted", wrap=True, selectable=True)
        self.update_card.pack_start(self.update_details, False, False, 0)
        self.update_notes = label("", "muted", wrap=True)
        self.update_card.pack_start(self.update_notes, False, False, 0)
        self.update_progress = Gtk.ProgressBar()
        self.update_progress.set_no_show_all(True)
        self.update_card.pack_start(self.update_progress, False, False, 0)
        update_buttons = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=8)
        self.update_button = push_button("Update now", self.apply_update, "suggested-action")
        update_buttons.pack_start(self.update_button, False, False, 0)
        self.restart_button = push_button("Restart Orbit", self.restart_orbit)
        self.restart_button.set_no_show_all(True)
        update_buttons.pack_start(self.restart_button, False, False, 0)
        self.update_card.pack_start(update_buttons, False, False, 0)

        hero = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=18)
        hero.set_border_width(18)
        add_class(hero, "hero")
        page.pack_start(hero, False, False, 0)
        hero.pack_start(brand_image("orbit-mark.png", 64), False, False, 0)
        hero_text = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=4)
        hero_text.set_valign(Gtk.Align.CENTER)
        hero.pack_start(hero_text, True, True, 0)
        hero_text.pack_start(label("Orbit", "big"), False, False, 0)
        self.home_summary = label("Looking for your devices…", "muted")
        hero_text.pack_start(self.home_summary, False, False, 0)

        cards = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=14)
        page.pack_start(cards, False, False, 0)
        self.home_pc = self.device_card(cards, "This Device")
        self.home_phone = self.device_card(cards, "Paired phone")
        add_class(self.home_phone["avatar"], "phone-avatar")
        self.home_phone["tag"].hide()
        self.home_phone["tag"].set_no_show_all(True)

        actions = card(10)
        page.pack_start(actions, False, False, 0)
        actions.pack_start(label("Quick Actions", "title"), False, False, 0)
        grid = Gtk.Grid()
        grid.set_column_spacing(10)
        grid.set_row_spacing(10)
        grid.set_column_homogeneous(True)
        actions.pack_start(grid, False, False, 0)
        tiles = [
            ("Send Files", "document-send-symbolic", lambda _b: self.require_target(self.send_file)),
            ("Share Link", "emblem-shared-symbolic", lambda _b: self.navigate("share")),
            ("Sync Clipboard", "edit-paste-symbolic", lambda _b: self.require_target(lambda i, _n: self.send_clipboard(i))),
            ("Send Text", "mail-send-symbolic", lambda _b: self.navigate("share")),
            ("Control Phone", "input-mouse-symbolic", lambda _b: self.navigate("remote")),
            ("View Notifications", "preferences-system-notifications-symbolic", lambda _b: self.navigate("notifications")),
            ("Find Phone", "find-location-symbolic", lambda _b: self.require_target(lambda i, _n: self.phone_command("find-phone {} start".format(i)))),
            ("Quiet Mode", "notifications-disabled-symbolic", lambda _b: self.toggle_quiet_mode()),
        ]
        for index, (text, icon, callback) in enumerate(tiles):
            grid.attach(tile_button(text, icon, callback), index % 4, index // 4, 1, 1)

        self.phone_card = card(8)
        self.phone_card.set_no_show_all(True)
        page.pack_start(self.phone_card, False, False, 0)
        self.ring_row = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=10)
        self.ring_row.pack_start(label("Your phone is ringing.", "title"), True, True, 0)
        self.ring_row.pack_end(push_button("Stop ringing", lambda _b: self.stop_ringing(), "suggested-action"), False, False, 0)
        self.phone_card.pack_start(self.ring_row, False, False, 0)
        self.media_box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=6)
        self.media_title = label("", "title", wrap=True)
        self.media_artist = label("", "muted", wrap=True)
        self.media_box.pack_start(label("Playing on your phone", "muted"), False, False, 0)
        self.media_box.pack_start(self.media_title, False, False, 0)
        self.media_box.pack_start(self.media_artist, False, False, 0)
        media_buttons = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=8)
        media_buttons.pack_start(push_button("Previous", lambda _b: self.media_command("previous")), False, False, 0)
        self.media_play = push_button("Play / Pause", lambda _b: self.media_command("playpause"), "suggested-action")
        media_buttons.pack_start(self.media_play, False, False, 0)
        media_buttons.pack_start(push_button("Next", lambda _b: self.media_command("next")), False, False, 0)
        self.media_box.pack_start(media_buttons, False, False, 0)
        self.phone_card.pack_start(self.media_box, False, False, 0)

        self.home_info = card(8)
        page.pack_start(self.home_info, False, False, 0)
        self.home_info_body = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=8)
        self.home_info.pack_start(label("Device Info", "title"), False, False, 0)
        self.home_info.pack_start(self.home_info_body, False, False, 0)

        self.home_transfers_card = card(8)
        self.home_transfers_card.set_no_show_all(True)
        self.home_transfers_card.pack_start(label("Transferring", "title"), False, False, 0)
        self.home_transfers_box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=8)
        self.home_transfers_card.pack_start(self.home_transfers_box, False, False, 0)
        page.pack_start(self.home_transfers_card, False, False, 0)

        activity_card = card(8)
        page.pack_start(activity_card, False, False, 0)
        heading = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=8)
        heading.pack_start(label("Recent Activity", "title"), True, True, 0)
        heading.pack_end(push_button("Clear All", self.clear_activity), False, False, 0)
        activity_card.pack_start(heading, False, False, 0)
        self.activity_box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=6)
        activity_card.pack_start(self.activity_box, False, False, 0)
        self.missing_card.set_no_show_all(True)
        self.update_card.set_no_show_all(True)

    def build_transfer(self):
        page = self.new_page("transfer", "File Transfer")
        tabs = Gtk.Stack()
        switcher = Gtk.StackSwitcher()
        switcher.set_stack(tabs)
        switcher.set_halign(Gtk.Align.START)
        page.pack_start(switcher, False, False, 0)
        self.transfer_active_card = card(8)
        self.transfer_active_card.set_no_show_all(True)
        self.transfer_active_card.pack_start(label("In progress", "title"), False, False, 0)
        self.transfer_active_box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=8)
        self.transfer_active_card.pack_start(self.transfer_active_box, False, False, 0)
        page.pack_start(self.transfer_active_card, False, False, 0)
        page.pack_start(tabs, False, False, 0)

        send = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=12)
        zone = Gtk.EventBox()
        add_class(zone, "dropzone")
        zone.drag_dest_set(Gtk.DestDefaults.ALL, [], Gdk.DragAction.COPY)
        zone.drag_dest_add_uri_targets()
        zone.connect("drag-data-received", self.on_drop)
        zone_box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=10)
        zone_box.set_border_width(28)
        zone_box.pack_start(icon_image("document-send-symbolic", 40), False, False, 0)
        zone_box.pack_start(label("Drag and drop files here", "title", xalign=0.5), False, False, 0)
        zone_box.pack_start(label("Supports all file types · no size limit", "muted", xalign=0.5), False, False, 0)
        choose = push_button("Send Files…", lambda _b: self.require_target(self.send_file), "suggested-action")
        choose.set_halign(Gtk.Align.CENTER)
        zone_box.pack_start(choose, False, False, 0)
        zone.add(zone_box)
        send.pack_start(zone, False, False, 0)
        self.transfer_banner = label("Connect your phone to send files.", "warning-text", wrap=True)
        send.pack_start(self.transfer_banner, False, False, 0)
        tabs.add_titled(send, "send", "Send")

        receive = card(10)
        receive.pack_start(label("Receiving", "title"), False, False, 0)
        receive.pack_start(value_row("Saved to", str(Path.home() / "Downloads" / "Orbit")), False, False, 0)
        receive.pack_start(label("Files your phone sends are saved here automatically.", "muted", wrap=True), False, False, 0)
        folder = push_button("Open folder", self.open_downloads)
        folder.set_halign(Gtk.Align.START)
        receive.pack_start(folder, False, False, 0)
        tabs.add_titled(receive, "receive", "Receive")

        history = card(8)
        history.pack_start(label("Transfer history", "title"), False, False, 0)
        self.history_box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=6)
        history.pack_start(self.history_box, False, False, 0)
        tabs.add_titled(history, "history", "History")

    def on_drop(self, _widget, _context, _x, _y, data, _info, _time):
        paths = []
        for uri in data.get_uris():
            try:
                path, _host = GLib.filename_from_uri(uri)
            except GLib.Error:
                continue
            if os.path.isfile(path):
                paths.append(path)
            elif os.path.isdir(path):
                for folder, _dirs, names in os.walk(path):
                    for name in sorted(names):
                        full = os.path.join(folder, name)
                        if os.path.isfile(full) and not os.path.islink(full):
                            paths.append(full)
        if len(paths) > 500:
            self.set_notice("That is {} files; drop at most 500 at a time.".format(len(paths)))
            return
        if not paths:
            self.set_notice("Nothing to send in what you dropped.")
            return
        if self.home_target is None:
            self.set_notice("Connect your phone first.")
            return
        self.send_files(self.home_target[0], paths)

    def open_downloads(self, _button):
        directory = Path.home() / "Downloads" / "Orbit"
        try:
            directory.mkdir(parents=True, exist_ok=True)
            subprocess.Popen(["xdg-open", str(directory)])
        except OSError as error:
            self.set_notice("Could not open the folder: {}".format(error))

    def build_clipboard(self):
        page = self.new_page("clipboard", "Clipboard")
        send = card(10)
        page.pack_start(send, False, False, 0)
        send.pack_start(label("Send to phone", "title"), False, False, 0)
        send.pack_start(label("Copy text on this computer, then send it. It lands in your phone's clipboard.", "muted", wrap=True), False, False, 0)
        button = push_button("Send clipboard", lambda _b: self.require_target(lambda i, _n: self.send_clipboard(i)), "suggested-action", "edit-paste-symbolic")
        button.set_halign(Gtk.Align.START)
        send.pack_start(button, False, False, 0)
        picture = push_button("Send copied picture", lambda _b: self.require_target(lambda i, _n: self.send_clipboard_image(i)), None, "image-x-generic-symbolic")
        picture.set_halign(Gtk.Align.START)
        send.pack_start(picture, False, False, 0)
        send.pack_start(label("Copy a picture (a screenshot, say), then send it. Pictures up to 10 MB, PNG or JPEG.", "muted", wrap=True), False, False, 0)
        info = card(8)
        page.pack_start(info, False, False, 0)
        info.pack_start(label("How it works", "title"), False, False, 0)
        info.pack_start(label("Android lets an app read the clipboard only while it is on screen, so the phone sends its clipboard on request from the Orbit app. Text and pictures are synced.", "muted", wrap=True), False, False, 0)
        history = card(8)
        page.pack_start(history, False, False, 0)
        history.pack_start(label("Clipboard history", "title"), False, False, 0)
        self.clipboard_box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=8)
        history.pack_start(self.clipboard_box, False, False, 0)

    def build_notifications(self):
        page = self.new_page("notifications", "Notifications")
        info = card(10)
        page.pack_start(info, False, False, 0)
        info.pack_start(label("Phone notifications", "title"), False, False, 0)
        info.pack_start(label("While your phone is connected, its notifications appear on this computer as desktop notifications. The phone must allow Orbit notification access first.", "muted", wrap=True), False, False, 0)
        self.notifications_state = pill("Phone offline", "offline")
        info.pack_start(self.notifications_state, False, False, 0)
        listing = card(8)
        page.pack_start(listing, False, False, 0)
        listing.pack_start(label("Recent", "title"), False, False, 0)
        self.notification_box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=10)
        listing.pack_start(self.notification_box, False, False, 0)

    def build_remote(self):
        page = self.new_page("remote", "Remote Control")
        phone_to_pc = card(10)
        page.pack_start(phone_to_pc, False, False, 0)
        phone_to_pc.pack_start(label("Phone controls this computer", "title"), False, False, 0)
        phone_to_pc.pack_start(label("When this is on, your phone can move the mouse, type, and see this screen. It turns off by itself when the service restarts.", "muted", wrap=True), False, False, 0)
        self.remote_label = label("", "muted", wrap=True)
        phone_to_pc.pack_start(self.remote_label, False, False, 0)
        self.remote_button = push_button("Enable remote input", self.toggle_remote_input, "suggested-action")
        self.remote_button.set_halign(Gtk.Align.START)
        phone_to_pc.pack_start(self.remote_button, False, False, 0)

        pc_to_phone = card(10)
        page.pack_start(pc_to_phone, False, False, 0)
        pc_to_phone.pack_start(label("This computer controls your phone", "title"), False, False, 0)
        pc_to_phone.pack_start(label("See your phone's screen here and control it with the mouse. Android asks for permission on the phone every time. To tap and swipe, turn on Orbit in the phone's Accessibility settings.", "muted", wrap=True), False, False, 0)
        quality_row = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=8)
        quality_row.pack_start(label("Quality"), False, False, 0)
        self.mirror_quality = Gtk.ComboBoxText()
        for name, _size, _fps, _kbps in MIRROR_PRESETS:
            self.mirror_quality.append_text(name)
        self.mirror_quality.set_active(0)
        quality_row.pack_start(self.mirror_quality, False, False, 0)
        pc_to_phone.pack_start(quality_row, False, False, 0)
        self.mirror_button = push_button("Show phone screen", lambda _b: self.require_target(self.start_mirroring), "suggested-action", "video-display-symbolic")
        self.mirror_button.set_halign(Gtk.Align.START)
        pc_to_phone.pack_start(self.mirror_button, False, False, 0)
        self.mirror_note = label("", "muted", wrap=True)
        pc_to_phone.pack_start(self.mirror_note, False, False, 0)

    def build_battery(self):
        page = self.new_page("battery", "Battery & Status")
        self.battery_body = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=14)
        page.pack_start(self.battery_body, False, False, 0)

    def build_devices(self):
        page = self.new_page("devices", "Devices")
        devices_card = card(12)
        page.pack_start(devices_card, False, False, 0)
        header = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=10)
        header.pack_start(label("Your devices", "title"), False, False, 0)
        self.devices_summary = label("", "muted")
        self.devices_summary.set_halign(Gtk.Align.END)
        header.pack_end(self.devices_summary, False, False, 0)
        devices_card.pack_start(header, False, False, 0)
        self.devices_list = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=12)
        devices_card.pack_start(self.devices_list, False, False, 0)
        self.devices_hint = label("The active device is the one Home shows and the quick actions send to.", "muted", wrap=True)
        self.devices_hint.set_no_show_all(True)
        devices_card.pack_start(self.devices_hint, False, False, 0)

        pairing = card(14)
        page.pack_start(pairing, False, False, 0)
        pairing.pack_start(label("Pair a new phone", "title"), False, False, 0)
        body = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=28)
        pairing.pack_start(body, False, False, 0)
        steps = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=12)
        for number, text in enumerate((
            "Press Start pairing. A QR code appears here.",
            "On the phone open Orbit, go to Devices and tap Scan QR code.",
            "That is all. The phone connects and pairs by itself.",
        ), 1):
            line = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=12)
            badge = Gtk.Label(label=str(number))
            badge.set_size_request(26, 26)
            badge.set_valign(Gtk.Align.START)
            add_class(badge, "step-num")
            line.pack_start(badge, False, False, 0)
            line.pack_start(label(text, "muted", wrap=True), True, True, 0)
            steps.pack_start(line, False, False, 0)
        self.invite_start = push_button("Start pairing", self.start_invite, "suggested-action", "phone-symbolic")
        self.invite_start.set_halign(Gtk.Align.START)
        steps.pack_start(self.invite_start, False, False, 4)
        steps.pack_start(label("No camera on the phone? Open Orbit there, go to Devices and pick this computer: a matching code then appears on both screens for you to accept.", "muted", wrap=True), False, False, 0)
        body.pack_start(steps, True, True, 0)

        self.invite_box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=10)
        self.invite_box.set_no_show_all(True)
        self.invite_box.set_valign(Gtk.Align.START)
        frame = Gtk.Box(orientation=Gtk.Orientation.VERTICAL)
        add_class(frame, "qr-frame")
        frame.set_halign(Gtk.Align.CENTER)
        self.invite_image = Gtk.Image()
        frame.pack_start(self.invite_image, False, False, 0)
        self.invite_box.pack_start(frame, False, False, 0)
        self.invite_note = label("", "muted", wrap=True, xalign=0.5)
        self.invite_note.set_max_width_chars(34)
        self.invite_note.set_justify(Gtk.Justification.CENTER)
        self.invite_box.pack_start(self.invite_note, False, False, 0)
        self.invite_link = label("", "muted", wrap=True, selectable=True)
        self.invite_link.set_max_width_chars(34)
        self.invite_link.set_line_wrap_mode(2)
        self.invite_box.pack_start(self.invite_link, False, False, 0)
        cancel = push_button("Cancel", self.stop_invite)
        cancel.set_halign(Gtk.Align.CENTER)
        self.invite_box.pack_start(cancel, False, False, 0)
        body.pack_start(self.invite_box, False, False, 0)
        self.invite_shown = None

    def build_share(self):
        page = self.new_page("share", "Share Link / Send Text")
        box = card(10)
        page.pack_start(box, False, False, 0)
        box.pack_start(label("Text or link", "title"), False, False, 0)
        self.share_view = Gtk.TextView()
        self.share_view.set_wrap_mode(Gtk.WrapMode.WORD_CHAR)
        self.share_view.set_size_request(-1, 110)
        box.pack_start(self.share_view, False, False, 0)
        send = push_button("Send to phone", self.send_share, "suggested-action", "mail-send-symbolic")
        send.set_halign(Gtk.Align.START)
        box.pack_start(send, False, False, 0)
        box.pack_start(label("A link or text arrives on your phone as a notification and is copied to its clipboard. Links are never opened automatically.", "muted", wrap=True), False, False, 0)

    def send_share(self, _button):
        buffer = self.share_view.get_buffer()
        text = buffer.get_text(buffer.get_start_iter(), buffer.get_end_iter(), False).strip()
        if not text:
            self.set_notice("Type some text or paste a link first.")
            return
        if len(text.encode("utf-8")) > 128 * 1024:
            self.set_notice("That text is too long (limit 128 KiB).")
            return

        def send(device_id, _name):
            self.run_in_background(
                "send-text {} {}".format(device_id, json.dumps(text)),
                "Sending…",
                "Sent to your phone.",
            )
            buffer.set_text("")

        self.require_target(send)

    def build_about(self):
        page = self.new_page("about", "About Orbit")
        box = card(8)
        page.pack_start(box, False, False, 0)
        logo = brand_image("orbit-lockup.png", 84)
        logo.set_halign(Gtk.Align.START)
        box.pack_start(logo, False, False, 0)
        box.pack_start(label("Version {}".format(installed_version_label()), "accent"), False, False, 0)
        box.pack_start(label("Connected. Together.", "muted"), False, False, 0)
        box.pack_start(label("A personal Android and Linux link, inspired by KDE Connect. KDE Connect is a separate project by the KDE community; Orbit shares no branding with it.", "muted", wrap=True), False, False, 0)
        box.pack_start(value_row("Source", "github.com/8mno/Orbit"), False, False, 0)
        update = push_button("Check for updates", lambda _b: self.check_updates(manual=True))
        update.set_halign(Gtk.Align.START)
        box.pack_start(update, False, False, 0)

    def build_settings(self):
        page = self.new_page("settings", "Settings")
        layout = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=14)
        page.pack_start(layout, True, True, 0)
        categories = Gtk.ListBox()
        add_class(categories, "nav-list")
        categories.set_size_request(170, -1)
        layout.pack_start(categories, False, False, 0)
        self.settings_stack = Gtk.Stack()
        layout.pack_start(self.settings_stack, True, True, 0)

        sections = [
            ("general", "General", self.settings_general),
            ("appearance", "Appearance", self.settings_appearance),
            ("devices", "Devices", self.settings_devices),
            ("features", "Features", self.settings_features),
            ("notifications", "Notifications", self.settings_notifications),
            ("privacy", "Privacy", self.settings_privacy),
            ("updates", "Updates", self.settings_updates),
            ("backup", "Backup", self.settings_backup),
            ("advanced", "Advanced", self.settings_advanced),
        ]
        rows = {}
        for name, title, builder in sections:
            body = card(14)
            body.pack_start(label(title, "title"), False, False, 0)
            builder(body)
            self.settings_stack.add_named(body, name)
            row = Gtk.ListBoxRow()
            row.section = name
            row.add(Gtk.Label(label=title, xalign=0))
            categories.add(row)
            rows[name] = row
        categories.connect("row-selected", lambda _l, row: row and self.settings_stack.set_visible_child_name(row.section))
        categories.select_row(rows["general"])
        self.settings_categories = categories
        self.settings_rows = rows

    def current_computer_name(self):
        for path in (config_dir() / "device-name", Path("/etc/hostname")):
            try:
                text = path.read_text().strip()
            except OSError:
                continue
            if text:
                return text[:64]
        return "linux"

    def save_computer_name(self, _button):
        name = "".join(ch for ch in self.name_entry.get_text().strip() if ch.isprintable())[:64]
        if not name:
            self.set_notice("Type a name first.")
            return
        try:
            config_dir().mkdir(parents=True, exist_ok=True)
            (config_dir() / "device-name").write_text(name + "\n")
        except OSError as error:
            self.set_notice("Could not save the name: {}".format(error))
            return
        self.restart_daemon()
        self.set_notice("Saved. Your phone shows \"{}\" after it reconnects.".format(name))

    def restart_daemon(self):
        """Restarts orbitd so it picks up a new name (systemd install or AppImage)."""
        try:
            active = subprocess.run(["systemctl", "--user", "is-active", "--quiet", "orbitd"], check=False).returncode == 0
        except OSError:
            active = False
        if active:
            subprocess.run(["systemctl", "--user", "restart", "orbitd"], check=False)
            return
        binary = shutil.which("orbitd")
        appdir = os.environ.get("APPDIR")
        if not binary and appdir and (Path(appdir) / "usr/bin/orbitd").exists():
            binary = str(Path(appdir) / "usr/bin/orbitd")
        if not binary:
            return
        subprocess.run(["pkill", "-x", "orbitd"], check=False)
        time.sleep(0.5)
        subprocess.Popen([binary], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, stdin=subprocess.DEVNULL, start_new_session=True)

    def setting_changed(self, key, value):
        self.settings[key] = value
        save_settings(self.settings)
        if key == "launchOnStartup":
            set_autostart(value)

    def settings_general(self, body):
        picture = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=16)
        self.settings_avatar = Avatar(80)
        self.settings_avatar.set_content(load_photo("self"), "Orbit")
        picture.pack_start(self.settings_avatar, False, False, 0)
        column = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=8)
        picture.pack_start(column, True, True, 0)
        column.pack_start(label("This computer's picture", "title"), False, False, 0)
        column.pack_start(label("Shown on your phone and here. Any image works; it is cropped to a square.", "muted", wrap=True), False, False, 0)
        buttons = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=8)
        buttons.pack_start(push_button("Choose picture…", self.choose_photo), False, False, 0)
        buttons.pack_start(push_button("Remove", self.remove_photo), False, False, 0)
        column.pack_start(buttons, False, False, 0)
        body.pack_start(picture, False, False, 0)
        body.pack_start(label("Computer name", "title"), False, False, 0)
        body.pack_start(label("The name your phone shows for this computer. Saving restarts Orbit's background service for a moment.", "muted", wrap=True), False, False, 0)
        name_row = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=8)
        self.name_entry = Gtk.Entry()
        self.name_entry.set_max_length(64)
        self.name_entry.set_text(self.current_computer_name())
        name_row.pack_start(self.name_entry, True, True, 0)
        name_row.pack_start(push_button("Save name", self.save_computer_name, "suggested-action"), False, False, 0)
        body.pack_start(name_row, False, False, 0)
        row, _s = toggle_row("Launch on startup", "Start Orbit automatically when you log in.", self.settings["launchOnStartup"], lambda v: self.setting_changed("launchOnStartup", v))
        body.pack_start(row, False, False, 0)
        row, _s = toggle_row("Minimize to tray", "Keep Orbit running in the notification area when the window is closed.", self.settings["minimizeToTray"], lambda v: self.setting_changed("minimizeToTray", v))
        body.pack_start(row, False, False, 0)
        row, _s = toggle_row("Check for updates", "Checks on start and every few hours.", self.settings["autoUpdateCheck"], lambda v: self.setting_changed("autoUpdateCheck", v))
        body.pack_start(row, False, False, 0)

    def settings_appearance(self, body):
        body.pack_start(value_row("Theme", "Dark (the only theme)", False), False, False, 0)
        body.pack_start(label("Orbit uses one dark theme with a violet accent so it looks the same on every screen.", "muted", wrap=True), False, False, 0)

    def settings_devices(self, body):
        body.pack_start(label("Pairing, sending files and unpairing happen on the Devices page.", "muted", wrap=True), False, False, 0)
        button = push_button("Open Devices", lambda _b: self.navigate("devices"))
        button.set_halign(Gtk.Align.START)
        body.pack_start(button, False, False, 0)

    FEATURE_SWITCHES = [
        ("clipboardFromPhone", "Clipboard from the phone", "Let the phone put text and pictures on this computer's clipboard."),
        ("clipboardAutoSync", "Send my clipboard to the phone automatically", "When you copy text here while a phone is connected, it is sent to the phone's clipboard. Pictures and long text still go by hand."),
        ("notificationsFromPhone", "Phone notifications", "Show the phone's notifications on this desktop."),
        ("filesFromPhone", "Receive files from the phone", "Turn off to refuse every file the phone sends."),
        ("textFromPhone", "Receive shared text and links", "Text and links shared from the phone's share sheet."),
        ("screenForPhone", "Show this screen on the phone", "Lets the phone see and control this computer, and only while \"Phone controls this computer\" on the Remote Control page is on."),
        ("keepHistory", "Keep history", "Remember recent clipboard items and phone notifications. Turning this off also clears them."),
    ]

    def settings_features(self, body):
        body.pack_start(label("Turn off what you do not use. Paired phones then cannot use it at all.", "muted", wrap=True), False, False, 0)
        self.feature_switches = {}
        self.syncing_features = False
        for name, title, helper in self.FEATURE_SWITCHES:
            row, switch = toggle_row(title, helper, True, lambda active, n=name: self.set_feature(n, active))
            self.feature_switches[name] = switch
            body.pack_start(row, False, False, 0)
        button = push_button("Open Remote Control", lambda _b: self.navigate("remote"))
        button.set_halign(Gtk.Align.START)
        body.pack_start(button, False, False, 0)

    def set_feature(self, name, active):
        if self.syncing_features:
            return
        try:
            request("feature {} {}".format(name, "on" if active else "off"))
        except (OSError, RuntimeError, ValueError) as error:
            self.show_error(str(error))

    def sync_features(self, features):
        self.syncing_features = True
        try:
            for name, switch in getattr(self, "feature_switches", {}).items():
                if name in features and switch.get_active() != bool(features[name]):
                    switch.set_active(bool(features[name]))
        finally:
            self.syncing_features = False

    NOTIFICATION_SWITCHES = [
        ("quietMode", "Quiet mode", "Hold back every pop-up until you turn this off. Nothing is lost; it all still appears in Orbit."),
        ("popupPhoneNotifications", "Phone notifications", "Show each phone notification as a desktop pop-up. They still appear in the list in Orbit."),
        ("popupFiles", "Files sent and received", "Pop up when a file reaches this computer or your phone."),
        ("popupText", "Text and links from the phone", "Pop up when the phone shares text or a link."),
        ("popupConnection", "Phone connected or disconnected", "Pop up when the link to your phone starts or ends."),
    ]

    def settings_notifications(self, body):
        body.pack_start(label("Choose which events show a desktop pop-up. Pairing requests and the notice that your phone is viewing this screen always show. Install libnotify-bin (notify-send) if pop-ups do not appear.", "muted", wrap=True), False, False, 0)
        if not hasattr(self, "feature_switches"):
            self.feature_switches = {}
            self.syncing_features = False
        for name, title, helper in self.NOTIFICATION_SWITCHES:
            row, switch = toggle_row(title, helper, True, lambda active, n=name: self.set_feature(n, active))
            self.feature_switches[name] = switch
            body.pack_start(row, False, False, 0)
        self.build_quiet_hours(body)
        row, _s = toggle_row("Update available", "Pop up once when a new version of Orbit is ready.", self.settings["notifyUpdates"], lambda v: self.setting_changed("notifyUpdates", v))
        body.pack_start(row, False, False, 0)
        test = push_button("Send a test pop-up", self.send_test_popup)
        test.set_halign(Gtk.Align.START)
        body.pack_start(test, False, False, 0)

    def build_quiet_hours(self, body):
        self.syncing_quiet = True
        row, self.quiet_switch = toggle_row("Quiet hours", "Hold back pop-ups every day between these hours (24-hour clock).", False, lambda active: self.quiet_hours_changed())
        body.pack_start(row, False, False, 0)
        hours = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=8)
        self.quiet_start = Gtk.SpinButton.new_with_range(0, 23, 1)
        self.quiet_end = Gtk.SpinButton.new_with_range(0, 23, 1)
        self.quiet_start.set_value(22)
        self.quiet_end.set_value(7)
        for spin in (self.quiet_start, self.quiet_end):
            spin.connect("value-changed", lambda _s: self.quiet_hours_changed())
        hours.pack_start(label("From", "muted"), False, False, 0)
        hours.pack_start(self.quiet_start, False, False, 0)
        hours.pack_start(label("to", "muted"), False, False, 0)
        hours.pack_start(self.quiet_end, False, False, 0)
        body.pack_start(hours, False, False, 0)
        self.syncing_quiet = False

    def quiet_hours_changed(self):
        if getattr(self, "syncing_quiet", True):
            return
        if self.quiet_switch.get_active():
            command = "quiet-hours {} {}".format(int(self.quiet_start.get_value()), int(self.quiet_end.get_value()))
        else:
            command = "quiet-hours off"
        self.phone_command(command)

    def sync_quiet_hours(self, hours):
        if not hasattr(self, "quiet_switch"):
            return
        self.syncing_quiet = True
        try:
            self.quiet_switch.set_active(bool(hours))
            if hours:
                self.quiet_start.set_value(hours.get("start", 22))
                self.quiet_end.set_value(hours.get("end", 7))
        finally:
            self.syncing_quiet = False

    def send_test_popup(self, _button):
        try:
            subprocess.Popen(["notify-send", "-a", "Orbit", "-i", "orbit", "Orbit", "Pop-ups are working."],
                             stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        except OSError:
            self.show_error("notify-send is not installed. Install libnotify-bin.")

    def settings_privacy(self, body):
        body.pack_start(value_row("Network scope", "Local network only. TLS 1.3, no accounts, no cloud, no analytics.", False), False, False, 0)
        forget = push_button("Forget all paired devices…", self.forget_all, "destructive-action")
        forget.set_halign(Gtk.Align.START)
        body.pack_start(forget, False, False, 0)

    def settings_backup(self, body):
        body.pack_start(label("Keep your pairing and settings in one password-protected file. After a reinstall, restore it and your phone connects again without pairing.", "muted", wrap=True), False, False, 0)
        body.pack_start(label("The file contains this computer's private key. Keep it somewhere safe and use a password you will remember.", "muted", wrap=True), False, False, 0)
        self.backup_password = Gtk.Entry()
        self.backup_password.set_visibility(False)
        self.backup_password.set_placeholder_text("Backup password")
        body.pack_start(self.backup_password, False, False, 0)
        row = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=8)
        create = push_button("Create backup…", self.create_backup_clicked, "suggested-action")
        restore = push_button("Restore backup…", self.restore_backup_clicked)
        row.pack_start(create, False, False, 0)
        row.pack_start(restore, False, False, 0)
        body.pack_start(row, False, False, 0)
        body.pack_start(label("Phone side: Settings, Backup in the Orbit app. A phone backup restores that phone's pairing; this one restores the PC's.", "muted", wrap=True), False, False, 0)

    def choose_backup_file(self, save):
        dialog = Gtk.FileChooserDialog(
            title="Save backup" if save else "Choose a backup",
            transient_for=self,
            action=Gtk.FileChooserAction.SAVE if save else Gtk.FileChooserAction.OPEN,
        )
        dialog.add_buttons("Cancel", Gtk.ResponseType.CANCEL, "Save" if save else "Open", Gtk.ResponseType.OK)
        if save:
            dialog.set_current_name("orbit-pc-{}.orbitbackup".format(time.strftime("%Y%m%d")))
            dialog.set_do_overwrite_confirmation(True)
        response = dialog.run()
        chosen = dialog.get_filename() if response == Gtk.ResponseType.OK else None
        dialog.destroy()
        return chosen

    def create_backup_clicked(self, _button):
        password = self.backup_password.get_text()
        if not password:
            self.set_notice("Type a password for the backup first.")
            return
        destination = self.choose_backup_file(True)
        if not destination:
            return
        try:
            count = create_backup(config_dir(), destination, password)
        except (OSError, RuntimeError, ValueError) as error:
            self.set_notice("Backup failed: {}".format(error))
            return
        self.set_notice("Backup saved ({} files).".format(count))

    def restore_backup_clicked(self, _button):
        password = self.backup_password.get_text()
        if not password:
            self.set_notice("Type the backup's password first.")
            return
        source = self.choose_backup_file(False)
        if not source:
            return
        dialog = Gtk.MessageDialog(
            transient_for=self,
            flags=Gtk.DialogFlags.MODAL,
            message_type=Gtk.MessageType.QUESTION,
            buttons=Gtk.ButtonsType.YES_NO,
            text="Restore this backup?",
        )
        dialog.format_secondary_text("This replaces this computer's pairing, identity and settings with the ones in the backup. Orbit's background service restarts.")
        response = dialog.run()
        dialog.destroy()
        if response != Gtk.ResponseType.YES:
            return
        try:
            count = restore_backup(config_dir(), source, password)
        except (OSError, RuntimeError, ValueError) as error:
            self.set_notice("Restore failed: {}".format(error))
            return
        self.restart_daemon()
        self.settings = load_settings()
        self.set_notice("Restored {} files. Your phone reconnects by itself.".format(count))
        self.refresh()

    def settings_updates(self, body):
        body.pack_start(value_row("Installed version", installed_version_label(), False), False, False, 0)
        self.update_status = label("Checking for updates\u2026", "muted", wrap=True)
        body.pack_start(self.update_status, False, False, 0)
        self.update_status_notes = label("", "muted", wrap=True)
        self.update_status_notes.set_no_show_all(True)
        body.pack_start(self.update_status_notes, False, False, 0)
        self.update_status_progress = Gtk.ProgressBar()
        self.update_status_progress.set_no_show_all(True)
        body.pack_start(self.update_status_progress, False, False, 0)
        buttons = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=8)
        self.update_button2 = push_button("Update now", self.apply_update, "suggested-action")
        self.update_button2.set_no_show_all(True)
        buttons.pack_start(self.update_button2, False, False, 0)
        self.restart_button2 = push_button("Restart Orbit", self.restart_orbit, "suggested-action")
        self.restart_button2.set_no_show_all(True)
        buttons.pack_start(self.restart_button2, False, False, 0)
        self.check_button = push_button("Check for updates", lambda _b: self.check_updates(manual=True))
        buttons.pack_start(self.check_button, False, False, 0)
        body.pack_start(buttons, False, False, 0)

    def settings_advanced(self, body):
        self.advanced_box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=10)
        body.pack_start(self.advanced_box, False, False, 0)
        body.pack_start(value_row("Data folder", str(config_dir())), False, False, 0)
        body.pack_start(label("Wake-on-LAN", "title"), False, False, 0)
        body.pack_start(label("Lets your phone switch this computer on when it is off or asleep. It also has to be enabled in the computer's BIOS/UEFI, and it works over a network cable, rarely over Wi-Fi.", "muted", wrap=True), False, False, 0)
        self.wol_status = label("", "muted", wrap=True)
        body.pack_start(self.wol_status, False, False, 0)
        self.wol_button = push_button("Turn on Wake-on-LAN", self.enable_wake_on_lan)
        self.wol_button.set_halign(Gtk.Align.START)
        body.pack_start(self.wol_button, False, False, 0)
        self.refresh_wol_status()
        diagnostics = push_button("Run diagnostics", self.run_diagnostics)
        diagnostics.set_halign(Gtk.Align.START)
        body.pack_start(diagnostics, False, False, 0)

    def wired_connection(self):
        """Name of the active wired NetworkManager connection, or None."""
        try:
            out = subprocess.run(["nmcli", "-t", "-f", "NAME,TYPE", "connection", "show", "--active"],
                                 capture_output=True, text=True, timeout=5).stdout
        except (OSError, subprocess.SubprocessError):
            return None
        for line in out.splitlines():
            name, _sep, kind = line.rpartition(":")
            if kind == "802-3-ethernet" and name:
                return name.replace("\\:", ":")
        return None

    def refresh_wol_status(self):
        name = self.wired_connection()
        self.wol_connection = name
        if name is None:
            self.wol_status.set_text("No active wired connection was found, so there is nothing to set up here. Wake-on-LAN needs a network cable.")
            self.wol_button.set_sensitive(False)
            return
        try:
            value = subprocess.run(["nmcli", "-g", "802-3-ethernet.wake-on-lan", "connection", "show", name],
                                   capture_output=True, text=True, timeout=5).stdout.strip()
        except (OSError, subprocess.SubprocessError):
            value = ""
        enabled = "magic" in value
        self.wol_status.set_text("Connection \"{}\": Wake-on-LAN is {}.".format(name, "on" if enabled else "off"))
        self.wol_button.set_sensitive(not enabled)

    def enable_wake_on_lan(self, _button):
        name = getattr(self, "wol_connection", None)
        if not name:
            return
        try:
            result = subprocess.run(["nmcli", "connection", "modify", name, "802-3-ethernet.wake-on-lan", "magic"],
                                    capture_output=True, text=True, timeout=10)
        except (OSError, subprocess.SubprocessError) as error:
            self.show_error("Could not run nmcli: {}".format(error))
            return
        if result.returncode != 0:
            self.show_error((result.stderr or "nmcli failed").strip())
            return
        self.set_notice("Wake-on-LAN is set. It takes effect the next time the network connects (or after a restart).")
        self.refresh_wol_status()

    def forget_all(self, _button):
        if not self.paired_devices:
            self.set_notice("No paired devices.")
            return
        dialog = Gtk.MessageDialog(
            transient_for=self,
            flags=Gtk.DialogFlags.MODAL,
            message_type=Gtk.MessageType.WARNING,
            buttons=Gtk.ButtonsType.CANCEL,
            text="Forget all devices?",
        )
        dialog.format_secondary_text("Every paired phone is removed. You will need to pair again.")
        dialog.add_button("Forget all", Gtk.ResponseType.YES)
        response = dialog.run()
        dialog.destroy()
        if response != Gtk.ResponseType.YES:
            return
        for device in self.paired_devices:
            device_id = str(device.get("deviceId", ""))
            if DEVICE_ID_RE.fullmatch(device_id):
                try:
                    request("unpair " + device_id)
                except (OSError, RuntimeError, ValueError) as error:
                    self.show_error(str(error))
                    break
        self.refresh()

    def run_diagnostics(self, _button):
        doctor = shutil.which("orbit-doctor")
        if not doctor:
            self.set_notice("orbit-doctor was not found.")
            return

        def worker():
            try:
                result = subprocess.run([doctor], capture_output=True, text=True, timeout=20, check=False)
                text = (result.stdout + result.stderr).strip() or "No output."
            except (OSError, subprocess.SubprocessError) as error:
                text = "Could not run diagnostics: {}".format(error)
            GLib.idle_add(self.show_text, "Diagnostics", text)

        threading.Thread(target=worker, daemon=True).start()

    def show_text(self, title, text):
        dialog = Gtk.MessageDialog(
            transient_for=self,
            flags=Gtk.DialogFlags.MODAL,
            message_type=Gtk.MessageType.INFO,
            buttons=Gtk.ButtonsType.CLOSE,
            text=title,
        )
        dialog.format_secondary_text(text)
        dialog.run()
        dialog.destroy()
        return False

    def clear_activity(self, _button):
        self.settings["activityClearedAt"] = int(time.time())
        save_settings(self.settings)
        self._activity_rendered = None
        self.refresh()

    # ----- rendering -----

    def update_home(self, status, paired, connected, reports):
        name = str(status.get("deviceName", "This computer"))
        self.home_pc["avatar"].set_content(load_photo("self"), name)
        self.home_pc["name"].set_text(name)
        self.home_pc["detail"].set_text("{} · port {}".format(os_name(), status.get("port", "?")))
        self.home_pc["tag"].set_text("This Device")
        self.set_pill(self.home_pc["state"], "Online", "online")

        phone = self.choose_phone(paired, connected)
        self.home_target = None
        report = {}
        if phone is None:
            self.home_phone["avatar"].set_content(None, "?")
            self.home_phone["name"].set_text("No phone paired")
            self.home_phone["detail"].set_text("Open Orbit on your phone to pair")
            self.set_pill(self.home_phone["state"], "Not paired", "offline")
            self.home_summary.set_text("Pair your phone to get started.")
            strip = ("offline", "No phone paired", "Open Orbit on your phone to pair")
        else:
            device_id = str(phone.get("deviceId", ""))
            phone_name = self.device_label(device_id, str(phone.get("name", "Phone")))
            is_connected = device_id in connected
            report = reports.get(device_id) or {}
            self.home_phone["avatar"].set_content(load_photo(device_id), phone_name)
            self.home_phone["name"].set_text(phone_name)
            extra = describe_device_status(report) if is_connected else ""
            self.home_phone["detail"].set_text(extra or ("Waiting for connection" if not is_connected else ""))
            self.set_pill(self.home_phone["state"], "Online" if is_connected else "Offline", "online" if is_connected else "offline")
            if is_connected:
                self.home_summary.set_text("Your devices are connected and ready to go.")
                strip = ("online", "Connected", "Both devices are online")
                if DEVICE_ID_RE.fullmatch(device_id):
                    self.home_target = (device_id, phone_name)
            else:
                self.home_summary.set_text("Waiting for {} to connect.".format(phone_name))
                strip = ("warning-text", "Waiting for {}".format(phone_name), "Your phone reconnects by itself when it is on the same Wi-Fi")
        self.set_strip(*strip)
        self.transfer_banner.set_visible(self.home_target is None)
        self.notifications_state.set_text("Phone connected" if self.home_target else "Phone offline")
        self.set_pill(self.notifications_state, "Phone connected" if self.home_target else "Phone offline", "online" if self.home_target else "offline")
        self.update_info_cards(report if self.home_target else {})
        ringing = bool(status.get("findPhone")) and self.home_target is not None
        media = status.get("media") if self.home_target else None
        self.ring_row.set_visible(ringing)
        self.media_box.set_visible(bool(media))
        if media:
            self.media_title.set_text(str(media.get("title", "")) or "Unknown")
            line = " \u00b7 ".join(part for part in (str(media.get("artist", "")), str(media.get("app", ""))) if part)
            self.media_artist.set_text(line)
            self.media_play.set_label("Pause" if media.get("playing") else "Play")
        self.phone_card.set_visible(ringing or bool(media))

        self.render_list("clipboard", self.clipboard_box, status.get("clipboardHistory") or [],
                         lambda e: clipboard_row(e, self.copy_to_clipboard),
                         ("edit-paste-symbolic", "Nothing yet. Text copied on your phone or sent to it shows up here."))
        self.render_list("notifications", self.notification_box, status.get("notifications") or [],
                         lambda e: notification_row(e, self.reply_to),
                         ("preferences-system-notifications-symbolic", "No phone notifications yet."))

        running = status.get("transfers") or []
        for box, holder in ((self.home_transfers_box, self.home_transfers_card), (self.transfer_active_box, self.transfer_active_card)):
            clear_children(box)
            for entry in running:
                box.pack_start(transfer_row(entry), False, False, 0)
            box.show_all()
            holder.set_visible(bool(running))

        cleared = self.settings.get("activityClearedAt", 0)
        activity = [entry for entry in (status.get("activity") or []) if entry.get("at", 0) > cleared]
        signature = json.dumps(activity)
        if signature != self._activity_rendered:
            self._activity_rendered = signature
            clear_children(self.activity_box)
            clear_children(self.history_box)
            if not activity:
                self.activity_box.pack_start(label("Nothing yet. Files you send or receive show up here.", "muted"), False, False, 0)
            for entry in activity[:6]:
                self.activity_box.pack_start(activity_row(entry), False, False, 0)
            transfers = [entry for entry in activity if entry.get("kind") != "connection"]
            if not transfers:
                self.history_box.pack_start(empty_state("document-send-symbolic", "No transfers yet."), False, False, 0)
            for entry in transfers:
                self.history_box.pack_start(activity_row(entry), False, False, 0)
            self.activity_box.show_all()
            self.history_box.show_all()

    def render_list(self, key, box, items, make_row, empty):
        rendered = getattr(self, "_rendered_lists", None)
        if rendered is None:
            rendered = self._rendered_lists = {}
        signature = json.dumps(items)
        if rendered.get(key) == signature:
            return
        rendered[key] = signature
        clear_children(box)
        if not items:
            box.pack_start(empty_state(*empty), False, False, 0)
        for entry in items:
            box.pack_start(make_row(entry), False, False, 0)
        box.show_all()

    def toggle_quiet_mode(self):
        quiet = not bool(getattr(self, "last_features", {}).get("quietMode"))
        if self.phone_command("feature quietMode {}".format("on" if quiet else "off")):
            self.set_notice("Quiet mode is on. Pop-ups are held back." if quiet else "Quiet mode is off.")

    def phone_command(self, command):
        try:
            request(command)
        except (OSError, RuntimeError, ValueError) as error:
            self.show_error(str(error))
            return False
        return True

    def stop_ringing(self):
        if self.home_target:
            self.phone_command("find-phone {} stop".format(self.home_target[0]))

    def media_command(self, action):
        if self.home_target:
            self.phone_command("media {} {}".format(self.home_target[0], action))

    def reply_to(self, entry):
        device_id = str(entry.get("deviceId", ""))
        reply_id = str(entry.get("replyId", ""))
        if not DEVICE_ID_RE.fullmatch(device_id) or not reply_id:
            self.show_error("This notification cannot be answered from here.")
            return
        dialog = Gtk.Dialog(title="Reply", transient_for=self, modal=True)
        dialog.add_button("Cancel", Gtk.ResponseType.CANCEL)
        send = dialog.add_button("Send", Gtk.ResponseType.OK)
        send.get_style_context().add_class("suggested-action")
        area = dialog.get_content_area()
        area.set_border_width(14)
        area.set_spacing(8)
        area.pack_start(label("{}: {}".format(str(entry.get("app", "")).rsplit(".", 1)[-1], entry.get("title", "")), "title", wrap=True), False, False, 0)
        area.pack_start(label(" ".join(str(entry.get("body", "")).split())[:240], "muted", wrap=True), False, False, 0)
        field = Gtk.Entry()
        field.set_max_length(500)
        field.set_activates_default(True)
        area.pack_start(field, False, False, 0)
        dialog.set_default_response(Gtk.ResponseType.OK)
        dialog.show_all()
        response = dialog.run()
        text = " ".join(field.get_text().split())
        dialog.destroy()
        if response == Gtk.ResponseType.OK and text:
            if self.phone_command("reply {}\t{}\t{}".format(device_id, reply_id, text)):
                self.set_notice("Reply sent.")

    def copy_to_clipboard(self, text):
        Gtk.Clipboard.get(Gdk.SELECTION_CLIPBOARD).set_text(text, -1)
        self.set_notice("Copied.")

    def set_pill(self, widget, text, kind):
        widget.set_text(text)
        context = widget.get_style_context()
        for other in ("online", "offline", "warning", "error"):
            context.remove_class("pill-" + other)
        context.add_class("pill-" + kind)

    def set_strip(self, kind, title, detail):
        context = self.strip_dot.get_style_context()
        for other in ("online", "warning-text", "error-text", "muted"):
            context.remove_class(other)
        context.add_class({"offline": "muted"}.get(kind, kind))
        self.strip_title.set_text(title)
        self.strip_detail.set_text(detail)

    def update_info_cards(self, report):
        signature = json.dumps(report, sort_keys=True)
        if signature == self._battery_rendered:
            return
        self._battery_rendered = signature
        for box in (self.home_info_body, self.battery_body):
            clear_children(box)
        if not report:
            self.home_info_body.pack_start(label("Connect your phone to see its details.", "muted"), False, False, 0)
            self.battery_body.pack_start(empty_state("battery-good-symbolic", "Waiting for your phone to connect.", "Find devices", lambda _b: self.navigate("devices")), False, False, 0)
            self.home_info_body.show_all()
            self.battery_body.show_all()
            return
        rows = []
        if report.get("osVersion"):
            rows.append(value_row("System", str(report["osVersion"]), False))
        battery = report.get("batteryPercent")
        if isinstance(battery, int):
            rows.append(progress_row("Battery {}%{}".format(battery, " · charging" if report.get("charging") else ""), battery / 100))
        total = report.get("storageTotalBytes")
        free = report.get("storageFreeBytes")
        if isinstance(total, int) and isinstance(free, int) and total > 0:
            used = max(0, total - free)
            rows.append(progress_row("Storage {} / {}".format(format_bytes(used), format_bytes(total)), used / total))
        for row in rows:
            self.home_info_body.pack_start(row, False, False, 0)
        self.home_info_body.show_all()

        detail = card(10)
        detail.pack_start(label(str(report.get("deviceName", "Phone")), "title"), False, False, 0)
        updated = report.get("updatedAt")
        if isinstance(updated, int):
            detail.pack_start(label("Updated " + relative_time(updated), "muted"), False, False, 0)
        for row in [
            value_row("System", str(report.get("osVersion", "—")), False),
            progress_row("Battery {}%{}".format(battery, " · charging" if report.get("charging") else ""), battery / 100) if isinstance(battery, int) else label("Battery: not reported", "muted"),
        ]:
            detail.pack_start(row, False, False, 0)
        if isinstance(total, int) and isinstance(free, int) and total > 0:
            used = max(0, total - free)
            detail.pack_start(progress_row("Storage {} / {}".format(format_bytes(used), format_bytes(total)), used / total), False, False, 0)
        self.battery_body.pack_start(detail, False, False, 0)
        self.battery_body.show_all()

    def update_advanced(self, status):
        signature = json.dumps([status.get("deviceId"), status.get("fingerprint"), status.get("port")])
        if signature == getattr(self, "_advanced_rendered", None):
            return
        self._advanced_rendered = signature
        clear_children(self.advanced_box)
        self.advanced_box.pack_start(value_row("Device ID", str(status.get("deviceId", "unknown"))), False, False, 0)
        self.advanced_box.pack_start(value_row("Fingerprint", str(status.get("fingerprint", "unknown"))), False, False, 0)
        self.advanced_box.pack_start(value_row("Protocol", "Orbit Link {} · TCP port {}".format(status.get("protocolVersion", "?"), status.get("port", "?"))), False, False, 0)
        self.advanced_box.show_all()

    def start_invite(self, _button):
        self.run_action("pair-start")

    def stop_invite(self, _button):
        self.run_action("pair-stop")

    def update_invite(self, status):
        invite = status.get("invite")
        if not invite:
            self.invite_box.hide()
            self.invite_start.set_sensitive(True)
            self.invite_shown = None
            return
        self.invite_start.set_sensitive(False)
        host = lan_address()
        if host is None:
            self.invite_note.set_text("This computer has no network address to share. Connect to your Wi-Fi first.")
        else:
            link = pairing_link(host, status.get("port", 17160), status.get("fingerprint", ""), invite.get("token", ""), status.get("deviceName", "PC"))
            if link != self.invite_shown:
                self.invite_shown = link
                data = qr_png(link)
                pixbuf = None
                if data:
                    loader = GdkPixbuf.PixbufLoader.new_with_type("png")
                    try:
                        loader.write(data)
                    finally:
                        loader.close()
                    pixbuf = loader.get_pixbuf()
                self.invite_has_qr = pixbuf is not None
                if pixbuf is not None:
                    self.invite_image.set_from_pixbuf(pixbuf)
                    self.invite_link.set_text(link)
                else:
                    self.invite_link.set_text(link + "\n\nInstall qrencode (sudo apt install qrencode) to see this as a code you can scan.")
            self.invite_note.set_text("Scan it with Orbit on your phone. Open for {} more seconds, one phone at a time.".format(invite.get("secondsLeft", 0)))
        self.invite_box.set_no_show_all(False)
        self.invite_box.show_all()
        if not getattr(self, "invite_has_qr", False):
            self.invite_image.hide()

    def choose_phone(self, paired, connected):
        """The device Home shows and actions target: the one picked on Devices, else the first connected, else the first paired."""
        if not paired:
            return None
        chosen = self.settings.get("activeDevice")
        for device in paired:
            if str(device.get("deviceId", "")) == chosen:
                return device
        for device in paired:
            if str(device.get("deviceId", "")) in connected:
                return device
        return paired[0]

    def device_label(self, device_id, name):
        alias = (self.settings.get("deviceAliases") or {}).get(device_id)
        return alias if isinstance(alias, str) and alias.strip() else name

    def make_active(self, device_id):
        self.settings["activeDevice"] = device_id
        save_settings(self.settings)
        self.refresh()

    def rename_device(self, device_id, current):
        dialog = Gtk.Dialog(title="Rename device", transient_for=self, flags=Gtk.DialogFlags.MODAL)
        dialog.add_buttons("Cancel", Gtk.ResponseType.CANCEL, "Save", Gtk.ResponseType.OK)
        entry = Gtk.Entry()
        entry.set_text(current)
        entry.set_activates_default(True)
        dialog.get_content_area().pack_start(label("Only changes the name shown on this computer. Leave empty to use the device's own name.", "muted", wrap=True), False, False, 8)
        dialog.get_content_area().pack_start(entry, False, False, 8)
        dialog.set_default_response(Gtk.ResponseType.OK)
        dialog.show_all()
        response = dialog.run()
        name = entry.get_text().strip()[:64]
        dialog.destroy()
        if response != Gtk.ResponseType.OK:
            return
        aliases = dict(self.settings.get("deviceAliases") or {})
        if name:
            aliases[device_id] = name
        else:
            aliases.pop(device_id, None)
        self.settings["deviceAliases"] = aliases
        save_settings(self.settings)
        self.refresh()

    def clear_devices(self):
        clear_children(self.devices_list)

    def render_devices(self, devices, connected, reports):
        self.clear_devices()
        if not devices:
            self.devices_list.add(empty_state("phone-symbolic", "No devices paired yet. Use the pairing card below to add your phone."))
            self.devices_list.show_all()
            self.devices_summary.set_text("")
            self.devices_hint.hide()
            return

        online_count = sum(1 for device in devices if str(device.get("deviceId", "")) in connected)
        self.devices_summary.set_text("{} paired \u00b7 {} connected".format(len(devices), online_count))
        self.devices_hint.set_no_show_all(len(devices) < 2)
        if len(devices) > 1:
            self.devices_hint.show()
        else:
            self.devices_hint.hide()
        active = self.choose_phone(devices, connected)
        active_id = str(active.get("deviceId", "")) if active else ""

        for device in devices:
            device_id = str(device.get("deviceId", ""))
            valid_id = bool(DEVICE_ID_RE.fullmatch(device_id))
            online = device_id in connected
            device_name = self.device_label(device_id, str(device.get("name", "Unknown device")))
            is_active = device_id == active_id and len(devices) > 1

            tile = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=12)
            tile.set_border_width(14)
            add_class(tile, "device-card")
            if is_active:
                add_class(tile, "device-card-active")

            top = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=14)
            avatar = Avatar(56)
            avatar.set_content(load_photo(device_id), device_name)
            top.pack_start(avatar, False, False, 0)

            details = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=4)
            details.set_valign(Gtk.Align.CENTER)
            details.pack_start(label(device_name, "title"), False, False, 0)
            badges = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=6)
            badges.pack_start(pill("Connected" if online else "Offline", "online" if online else "offline"), False, False, 0)
            if is_active:
                badges.pack_start(pill("Active", "accent"), False, False, 0)
            details.pack_start(badges, False, False, 0)
            summary = describe_device_status(reports.get(device_id, {}))
            details.pack_start(label(summary if summary else "Waiting for the phone to report in", "muted"), False, False, 0)
            top.pack_start(details, True, True, 0)

            if valid_id:
                menu = Gtk.MenuButton()
                menu.set_image(icon_image("view-more-symbolic"))
                menu.set_tooltip_text("More")
                menu.set_valign(Gtk.Align.START)
                add_class(menu, "flat-icon")
                popover = Gtk.Popover()
                options = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=6)
                options.set_border_width(10)
                if len(devices) > 1 and device_id != active_id:
                    options.pack_start(push_button("Make active", lambda _b, i=device_id, p=popover: (p.popdown(), self.make_active(i))), False, False, 0)
                options.pack_start(push_button("Rename\u2026", lambda _b, i=device_id, n=device_name, p=popover: (p.popdown(), self.rename_device(i, n))), False, False, 0)
                options.pack_start(push_button("Unpair", lambda _b, i=device_id, n=device_name, p=popover: (p.popdown(), self.confirm_unpair(i, n)), "destructive-action"), False, False, 0)
                options.show_all()
                popover.add(options)
                menu.set_popover(popover)
                top.pack_end(menu, False, False, 0)
            tile.pack_start(top, False, False, 0)

            if valid_id:
                actions = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=8)
                send = push_button("Send file\u2026", lambda _b, i=device_id, n=device_name: self.send_file(i, n), None, "document-send-symbolic")
                send.set_sensitive(online)
                actions.pack_start(send, False, False, 0)
                clipboard = push_button("Send clipboard", lambda _b, i=device_id: self.send_clipboard(i), None, "edit-paste-symbolic")
                clipboard.set_sensitive(online)
                actions.pack_start(clipboard, False, False, 0)
                tile.pack_start(actions, False, False, 0)
            self.devices_list.add(tile)
        self.devices_list.show_all()

    def refresh(self):
        try:
            status = request("status")
            self.last_features = status.get("features") or {}
            self.sync_features(self.last_features)
            self.sync_quiet_hours(status.get("quietHours"))
            self.remote_enabled = bool(status.get("remoteControlEnabled"))
            if self.remote_enabled:
                viewing = status.get("screenShare")
                self.remote_label.set_text(
                    "Remote input from your phone is ON (turns off when the service restarts)."
                    + ("\nYour phone is viewing this screen right now." if viewing else "")
                )
                self.remote_button.set_label("Disable remote input")
            else:
                self.remote_label.set_text("Remote input from your phone is off.")
                self.remote_button.set_label("Enable remote input")

            self.update_invite(status)
            pending = status.get("pending")
            if pending:
                self.pending_details.set_text(
                    "{} wants to pair. Compare this code on both devices: {}".format(
                        pending.get("deviceName", "Unknown device"),
                        pending.get("code", "Unavailable"),
                    )
                )
                self.pending_card.set_no_show_all(False)
                self.pending_card.show_all()
            else:
                self.pending_card.hide()

            paired = status.get("paired") or []
            self.paired_devices = paired
            connected = set(status.get("connected") or [])
            reports = {
                str(report.get("deviceId", "")): report
                for report in (status.get("deviceStatus") or [])
            }
            self.update_home(status, paired, connected, reports)
            self.update_advanced(status)
            signature = json.dumps([paired, sorted(connected), reports], sort_keys=True)
            if signature != self._rendered:
                self._rendered = signature
                self.render_devices(paired, connected, reports)
        except (OSError, RuntimeError, ValueError, json.JSONDecodeError) as error:
            self.set_strip("error-text", "Orbit service not running", "It should start when you sign in. {}".format(error))
            self.pending_card.hide()
            self.home_target = None
            if self._rendered is not None:
                self._rendered = None
                self.render_devices([], set(), {})

        return True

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

    def set_update_status(self, text, available=False, notes="", busy=False):
        self.update_status.set_text(text)
        self.update_status_notes.set_text(notes)
        self.update_status_notes.set_visible(bool(notes))
        self.update_button2.set_visible(available)
        self.update_button2.set_sensitive(not busy)
        self.check_button.set_sensitive(not busy)
        return False

    def check_updates(self, manual, startup=False):
        """Looks for a newer release on GitHub: at most once a day automatically, on demand otherwise."""
        marker = config_dir() / "update-check"
        if not manual:
            if os.environ.get("ORBIT_NO_UPDATE_CHECK"):
                return
            if not startup:
                try:
                    if time.time() - marker.stat().st_mtime < CHECK_INTERVAL_SECONDS:
                        return
                except OSError:
                    pass
        else:
            self.set_notice("Checking for updates…")
        if getattr(self, "update_release", None) is None:
            self.set_update_status("Checking for updates\u2026", busy=True)

        def worker():
            try:
                latest = fetch_latest_release()
                try:
                    marker.parent.mkdir(parents=True, exist_ok=True)
                    marker.touch()
                except OSError:
                    pass
            except (OSError, ValueError) as error:
                GLib.idle_add(self.set_update_status, "Could not check for updates ({}). Orbit retries by itself.".format(error))
                if manual:
                    GLib.idle_add(self.set_notice, "Could not check for updates: {}".format(error))
                return
            if latest and latest["build"] > installed_build():
                GLib.idle_add(self.show_update, latest)
            else:
                GLib.idle_add(self.set_update_status, "Orbit is up to date (version {}).".format(installed_version_label()))
                if manual:
                    GLib.idle_add(self.set_notice, "Orbit is up to date.")

        threading.Thread(target=worker, daemon=True).start()

    def show_update(self, latest):
        self.notify_update(latest)
        self.update_release = latest
        self.update_button.set_sensitive(True)
        self.restart_button.hide()
        appimage = os.environ.get("APPIMAGE")
        if appimage and latest["appimage"]:
            text = "Version {} is available. Orbit replaces this AppImage and restarts.".format(latest["version"])
        elif latest["deb"]:
            text = "Version {} is available. Orbit downloads the package and installs it (you will be asked for your password).".format(latest["version"])
        else:
            text = "Version {} is available, but it has no download for this install.".format(latest["version"])
            self.update_button.set_sensitive(False)
        self.update_details.set_text(text)
        lines = release_note_lines(latest.get("notes", ""))
        self.update_notes.set_text("\n".join(lines))
        self.update_card.set_no_show_all(False)
        self.update_card.show_all()
        self.update_progress.hide()
        self.restart_button.hide()
        self.update_status_progress.hide()
        self.restart_button2.hide()
        self.set_update_status(text, available=bool(latest["deb"] or latest["appimage"]), notes="\n".join(lines))
        self.banner_title.set_text("Orbit {} is ready to install".format(latest["version"]))
        self.banner_notes.set_text("\n".join(lines[:3]))
        self.banner_notes.set_visible(bool(lines))
        self.banner_update.set_sensitive(bool(latest["deb"] or latest["appimage"]))
        self.update_banner.set_no_show_all(False)
        self.update_banner.show_all()
        return False

    def set_update_progress(self, percent):
        self.update_progress.show()
        self.update_progress.set_fraction(percent / 100)
        self.update_status_progress.show()
        self.update_status_progress.set_fraction(percent / 100)
        self.set_notice("Downloading update… {}%".format(percent))
        return False

    def apply_update(self, _button):
        latest = self.update_release
        if not latest:
            return
        self.update_button.set_sensitive(False)
        self.update_button2.set_sensitive(False)
        appimage = os.environ.get("APPIMAGE")

        def progress(percent):
            GLib.idle_add(self.set_update_progress, percent)

        def worker():
            try:
                if appimage and latest["appimage"]:
                    staged = appimage + ".new"
                    download(latest["appimage"], staged, progress)
                    GLib.idle_add(self.set_notice, "Checking the download…")
                    verify_download(staged, latest.get("sums"), "Orbit-x86_64.AppImage")
                    os.chmod(staged, os.stat(staged).st_mode | stat.S_IXUSR)
                    os.replace(staged, appimage)
                    # The running service is the old version; stop it so the next launch starts the new one.
                    subprocess.run(["pkill", "-x", "orbitd"], check=False)
                    GLib.idle_add(self.update_done, "Updated to version {}.".format(latest["version"]), True)
                else:
                    directory = Path.home() / "Downloads" / "Orbit"
                    directory.mkdir(parents=True, exist_ok=True)
                    target = directory / "orbit-desktop.deb"
                    download(latest["deb"], str(target), progress)
                    GLib.idle_add(self.set_notice, "Checking the download…")
                    verify_download(str(target), latest.get("sums"), "orbit-desktop.deb")
                    self.missing_command = "sudo apt install " + str(target)
                    if shutil.which("pkexec"):
                        GLib.idle_add(self.set_notice, "Installing… enter your password when asked.")
                        result = subprocess.run(
                            ["pkexec", "apt-get", "install", "-y", str(target)],
                            capture_output=True, text=True, timeout=600, check=False,
                        )
                        if result.returncode == 0:
                            subprocess.run(["systemctl", "--user", "restart", "orbitd"], check=False)
                            GLib.idle_add(self.update_done, "Updated to version {}.".format(latest["version"]), True)
                            return
                    GLib.idle_add(self.update_done, "Downloaded and verified. Install with: " + self.missing_command, False)
            except (OSError, RuntimeError, ValueError, subprocess.SubprocessError) as error:
                GLib.idle_add(self.update_done, "Update failed: {}".format(error), False)

        threading.Thread(target=worker, daemon=True).start()

    def update_done(self, message, restart=False):
        self.update_banner.hide()
        self.update_details.set_text(message)
        self.update_status.set_text(message)
        self.set_notice(message)
        self.update_progress.hide()
        self.update_status_progress.hide()
        if restart:
            self.update_button.hide()
            self.restart_button.show()
            self.update_button2.hide()
            self.restart_button2.show()
            self.set_notice(message + " Reopening Orbit…")
            GLib.timeout_add_seconds(RESTART_DELAY_SECONDS, self.restart_orbit, None)
        else:
            self.update_button.set_sensitive(True)
            self.update_button2.set_sensitive(True)
        return False

    def restart_orbit(self, _button):
        """Starts the freshly installed version in place of this window."""
        appimage = os.environ.get("APPIMAGE")
        try:
            if appimage:
                os.execv(appimage, [appimage])
            os.execvp("orbit-ui", ["orbit-ui"])
        except OSError as error:
            self.set_notice("Close and reopen Orbit to finish updating ({}).".format(error))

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

    def start_mirroring(self, device_id, name):
        if getattr(self, "mirror_window", None) is not None:
            self.mirror_window.present()
            return
        gst, missing = load_gstreamer()
        if gst is None:
            self.mirror_note.set_text("Screen mirroring needs a few more packages. Run: sudo apt install " + missing)
            self.missing_command = "sudo apt install " + missing
            return
        self.mirror_note.set_text("")
        _label, max_size, fps, kbps = MIRROR_PRESETS[max(0, self.mirror_quality.get_active())]
        try:
            request("mirror-start {} {} {} {}".format(device_id, max_size, fps, kbps))
        except (OSError, RuntimeError, ValueError) as error:
            self.mirror_note.set_text("Could not ask the phone: {}".format(error))
            return
        self.mirror_window = MirrorWindow(gst, device_id, name, self.mirror_closed)
        self.mirror_button.set_sensitive(False)

    def mirror_closed(self):
        self.mirror_window = None
        self.mirror_button.set_sensitive(True)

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

    def send_clipboard_image(self, device_id):
        self.run_in_background(
            "send-clipboard-image " + device_id,
            "Sending picture…",
            "Picture sent.",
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


def installed_version_label():
    build = installed_build()
    if build <= 0:
        return "dev"
    return "{}.{}.{}".format(build // 1_000_000, build // 1_000 % 1_000, build % 1_000)


def main():
    for data in (CSS, FOCUS_CSS):
        provider = Gtk.CssProvider()
        try:
            provider.load_from_data(data)
        except GLib.Error as error:
            print("orbit-ui: stylesheet part skipped: {}".format(error), file=sys.stderr)
            continue
        Gtk.StyleContext.add_provider_for_screen(
            Gdk.Screen.get_default(),
            provider,
            Gtk.STYLE_PROVIDER_PRIORITY_APPLICATION,
        )

    window = OrbitWindow()
    window.show_all()
    if not window.pending_card.get_visible():
        window.pending_card.hide()
    window.update_card.hide()
    window.missing_card.hide()
    window.navigate("home")
    if "--background" in sys.argv and window.tray.available():
        window.hide()
    Gtk.main()


if __name__ == "__main__":
    main()
