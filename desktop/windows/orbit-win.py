#!/usr/bin/env python3
"""Orbit for Windows: a window around the Orbit background service (orbitd).

Pairing, status, files and clipboard work. Phone-screen viewing, remote input and pictures in the
clipboard are not available on Windows yet.
"""

import base64
import hashlib
import io
import json
import os
import socket
import re
import subprocess
import sys
import tempfile
import threading
import tkinter as tk
import urllib.parse
import urllib.request
from pathlib import Path
from tkinter import filedialog

VERSION = "0.1.0"
IS_WINDOWS = os.name == "nt"
NO_WINDOW = 0x08000000 | 0x00000008  # CREATE_NO_WINDOW | DETACHED_PROCESS

RELEASE_API = "https://api.github.com/repos/8mno/Orbit/releases/latest"
RELEASE_URL_PREFIX = "https://github.com/8mno/Orbit/releases/download/"

C = {
    "bg": "#07060d", "panel": "#100d1c", "raised": "#181428", "line": "#2a2342",
    "text": "#edeaf7", "muted": "#9b96b3", "accent": "#8b5cf6", "accent_hover": "#7c4dec",
    "accent_soft": "#2e1f5e", "ok": "#34d399", "warn": "#fbbf24", "err": "#f87171",
}
FONT = "Segoe UI" if IS_WINDOWS else "TkDefaultFont"
QR_DARK, QR_LIGHT = "#2e1065", "#f5f3ff"


# --- talking to the service -------------------------------------------------------------------

def config_dir():
    override = os.environ.get("ORBIT_CONFIG_DIR")
    if override:
        return Path(override)
    if IS_WINDOWS and os.environ.get("APPDATA"):
        return Path(os.environ["APPDATA"]) / "Orbit"
    base = os.environ.get("XDG_CONFIG_HOME") or str(Path.home() / ".config")
    return Path(base) / "orbit"


def parse_ticket(text):
    values = dict(line.split("=", 1) for line in text.splitlines() if "=" in line)
    try:
        port = int(values.get("port", ""))
    except ValueError:
        return None
    secret = values.get("secret", "").strip()
    if not (0 < port < 65536) or len(secret) < 32:
        return None
    return port, secret


def request(command, timeout=3):
    """Sends one command to orbitd and returns its JSON reply."""
    payload = (command + "\n").encode("utf-8")
    if IS_WINDOWS:
        ticket = parse_ticket((config_dir() / "control.ticket").read_text())
        if ticket is None:
            raise RuntimeError("the Orbit service has not started yet")
        connection = socket.create_connection(("127.0.0.1", ticket[0]), timeout=timeout)
        connection.sendall((ticket[1] + "\n").encode("ascii"))
    else:
        runtime = os.environ.get("XDG_RUNTIME_DIR")
        path = Path(runtime) / "orbit.sock" if runtime else config_dir() / "orbit.sock"
        connection = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
        connection.settimeout(timeout)
        connection.connect(str(path))
    with connection:
        connection.sendall(payload)
        reply = bytearray()
        while b"\n" not in reply:
            chunk = connection.recv(4096)
            if not chunk:
                break
            reply.extend(chunk)
    if not reply:
        raise RuntimeError("the Orbit service gave no answer")
    result = json.loads(bytes(reply).split(b"\n", 1)[0].decode("utf-8"))
    if isinstance(result, dict) and "error" in result:
        raise RuntimeError(str(result["error"]))
    return result


def app_folder():
    return Path(sys.executable).parent if getattr(sys, "frozen", False) else Path(__file__).resolve().parent


def start_daemon():
    """Starts orbitd (kept next to this program) without a console window; True if it was launched."""
    name = "orbitd.exe" if IS_WINDOWS else "orbitd"
    for folder in (app_folder(), app_folder().parent):
        daemon = folder / name
        if daemon.is_file():
            config_dir().mkdir(parents=True, exist_ok=True)
            log = open(config_dir() / "orbitd.log", "ab")
            subprocess.Popen([str(daemon)], stdout=log, stderr=log, stdin=subprocess.DEVNULL,
                             creationflags=NO_WINDOW if IS_WINDOWS else 0)
            return True
    return False


def stop_daemon():
    if IS_WINDOWS:
        subprocess.run(["taskkill", "/IM", "orbitd.exe", "/F"], capture_output=True, creationflags=NO_WINDOW)


def lan_address():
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


def qr_photo(text):
    """A themed QR code as a Tk image, or None when the qrcode package is missing."""
    try:
        import qrcode
        code = qrcode.QRCode(box_size=6, border=1, error_correction=qrcode.constants.ERROR_CORRECT_M)
        code.add_data(text)
        code.make(fit=True)
        buffer = io.BytesIO()
        code.make_image(fill_color=QR_DARK, back_color=QR_LIGHT).save(buffer, "PNG")
        return tk.PhotoImage(data=base64.b64encode(buffer.getvalue()))
    except (ImportError, OSError, ValueError):
        return None


def version_tuple(text):
    match = re.fullmatch(r"v?(\d+)\.(\d+)\.(\d+)", str(text).strip())
    return tuple(int(part) for part in match.groups()) if match else None


def newer_release(release, current):
    """(version text, installer url, checksums url) when the release is newer than `current`, else None."""
    latest = version_tuple(release.get("tag_name", ""))
    mine = version_tuple(current)
    if latest is None or mine is None or latest <= mine:
        return None
    urls = {a.get("name"): str(a.get("browser_download_url", "")) for a in release.get("assets", [])}
    installer = urls.get("Orbit-Setup.exe", "")
    if not installer.startswith(RELEASE_URL_PREFIX):
        return None
    return ".".join(str(part) for part in latest), installer, urls.get("SHA256SUMS", "")


def fetch_update(current):
    request_obj = urllib.request.Request(RELEASE_API, headers={"Accept": "application/vnd.github+json"})
    with urllib.request.urlopen(request_obj, timeout=10) as response:
        return newer_release(json.load(response), current)


def expected_checksum(sums_text, name):
    for line in sums_text.splitlines():
        parts = line.split()
        if len(parts) == 2 and parts[1].lstrip("*") == name and re.fullmatch(r"[0-9a-fA-F]{64}", parts[0]):
            return parts[0].lower()
    return None


def download_installer(installer_url, sums_url):
    """Downloads Orbit-Setup.exe, checks it against the release's checksums and returns its path."""
    if not sums_url.startswith(RELEASE_URL_PREFIX):
        raise RuntimeError("this release has no checksums, so it was not installed")
    with urllib.request.urlopen(sums_url, timeout=15) as response:
        wanted = expected_checksum(response.read().decode("utf-8", "replace"), "Orbit-Setup.exe")
    if wanted is None:
        raise RuntimeError("the release checksums do not list the installer")
    target = Path(tempfile.mkdtemp(prefix="orbit-update-")) / "Orbit-Setup.exe"
    digest = hashlib.sha256()
    with urllib.request.urlopen(installer_url, timeout=30) as response, open(target, "wb") as output:
        while True:
            chunk = response.read(1 << 16)
            if not chunk:
                break
            digest.update(chunk)
            output.write(chunk)
    if digest.hexdigest() != wanted:
        target.unlink(missing_ok=True)
        raise RuntimeError("the download did not match its checksum")
    return target


def describe_device(report):
    parts = []
    if report.get("osVersion"):
        parts.append(str(report["osVersion"]))
    battery = report.get("batteryPercent")
    if isinstance(battery, int):
        parts.append("Battery {}%{}".format(battery, " (charging)" if report.get("charging") else ""))
    return " · ".join(parts)


# --- small widgets ---------------------------------------------------------------------------

def card(parent, **options):
    frame = tk.Frame(parent, bg=C["panel"], highlightbackground=C["line"], highlightthickness=1, **options)
    return frame


def text_label(parent, text, size=10, weight="normal", color="text", bg="panel", **options):
    return tk.Label(parent, text=text, bg=C[bg], fg=C[color], font=(FONT, size, weight),
                    anchor="w", justify="left", **options)


def button(parent, text, command, primary=False, danger=False, state="normal"):
    background = C["accent"] if primary else C["raised"]
    hover = C["accent_hover"] if primary else C["accent_soft"]
    foreground = "#ffffff" if primary else (C["err"] if danger else C["text"])
    widget = tk.Button(parent, text=text, command=command, bg=background, fg=foreground,
                       activebackground=hover, activeforeground=foreground, disabledforeground=C["muted"],
                       relief="flat", bd=0, padx=16, pady=8, cursor="hand2", font=(FONT, 10),
                       highlightthickness=1, highlightbackground=C["accent"] if primary else C["line"],
                       state=state)
    widget.bind("<Enter>", lambda _e: widget.config(bg=hover) if str(widget["state"]) == "normal" else None)
    widget.bind("<Leave>", lambda _e: widget.config(bg=background))
    return widget


def pill(parent, text, kind, bg="raised"):
    palette = {"online": C["ok"], "offline": C["muted"], "accent": "#c4b5fd", "warn": C["warn"]}
    return tk.Label(parent, text=text, bg=C[bg], fg=palette[kind], font=(FONT, 9), padx=8, pady=1)


# --- the window ------------------------------------------------------------------------------

class OrbitWindow(tk.Tk):
    PAGES = (("home", "Home"), ("devices", "Devices"), ("send", "Send"))

    def __init__(self, manage_daemon=True):
        super().__init__()
        self.title("Orbit")
        self.geometry("1000x680")
        self.minsize(820, 560)
        self.configure(bg=C["bg"])
        self.manage_daemon = manage_daemon
        self.daemon_started = False
        self.status = None
        self.rendered = None
        self.invite_image = None
        self.invite_link = None
        self.nav_buttons = {}
        self.pages = {}
        self.current = "home"

        sidebar = tk.Frame(self, bg=C["panel"], width=210)
        sidebar.pack(side="left", fill="y")
        sidebar.pack_propagate(False)
        text_label(sidebar, "Orbit", 20, "bold").pack(anchor="w", padx=20, pady=(22, 18))
        for key, title in self.PAGES:
            item = tk.Label(sidebar, text=title, bg=C["panel"], fg=C["muted"], anchor="w",
                            font=(FONT, 11), padx=16, pady=9, cursor="hand2")
            item.pack(fill="x", padx=10, pady=2)
            item.bind("<Button-1>", lambda _e, k=key: self.show(k))
            self.nav_buttons[key] = item
        text_label(sidebar, "Orbit {}".format(VERSION), 9, color="muted").pack(side="bottom", anchor="w", padx=20, pady=16)

        right = tk.Frame(self, bg=C["bg"])
        right.pack(side="left", fill="both", expand=True)
        self.strip = tk.Frame(right, bg=C["panel"])
        self.strip.pack(fill="x")
        self.strip_dot = tk.Label(self.strip, text="●", bg=C["panel"], fg=C["muted"], font=(FONT, 12))
        self.strip_dot.pack(side="left", padx=(16, 8), pady=10)
        strip_text = tk.Frame(self.strip, bg=C["panel"])
        strip_text.pack(side="left", pady=8)
        self.strip_title = text_label(strip_text, "Starting…", 11, "bold")
        self.strip_title.pack(anchor="w")
        self.strip_detail = text_label(strip_text, "", 9, color="muted")
        self.strip_detail.pack(anchor="w")
        self.update_banner = card(right)
        self.update_info = None
        self.notice = text_label(right, "", 10, color="accent", bg="bg")
        self.notice.pack(fill="x", padx=24, pady=(8, 0))
        self.pending = card(right)
        self.stage = tk.Frame(right, bg=C["bg"])
        self.stage.pack(fill="both", expand=True, padx=24, pady=(8, 16))

        for key, _title in self.PAGES:
            page = tk.Frame(self.stage, bg=C["bg"])
            self.pages[key] = page
        self.build_home()
        self.build_devices()
        self.build_send()
        self.show("home")
        self.protocol("WM_DELETE_WINDOW", self.destroy)
        self.tick()
        if manage_daemon:
            self.after(3000, self.check_for_update)

    # updates
    def check_for_update(self):
        def worker():
            try:
                found = fetch_update(VERSION)
            except (OSError, ValueError, json.JSONDecodeError):
                return
            if found:
                self.after(0, lambda: self.offer_update(found))

        threading.Thread(target=worker, daemon=True).start()

    def offer_update(self, found):
        version, installer, sums = found
        for child in self.update_banner.winfo_children():
            child.destroy()
        text_label(self.update_banner, "Orbit {} is available".format(version), 11, "bold").pack(side="left", padx=16, pady=12)
        button(self.update_banner, "Later", self.update_banner.pack_forget).pack(side="right", padx=(0, 16), pady=10)
        self.update_now = button(self.update_banner, "Update now", lambda: self.install_update(installer, sums), primary=True)
        self.update_now.pack(side="right", padx=8, pady=10)
        self.update_banner.pack(fill="x", padx=24, pady=(8, 0), after=self.strip)

    def install_update(self, installer, sums):
        self.update_now.config(state="disabled", text="Downloading\u2026")

        def worker():
            try:
                path = download_installer(installer, sums)
            except (OSError, RuntimeError) as error:
                self.after(0, lambda: (self.update_now.config(state="normal", text="Update now"), self.say(str(error), error=True)))
                return
            self.after(0, lambda: self.run_installer(path))

        threading.Thread(target=worker, daemon=True).start()

    def run_installer(self, path):
        stop_daemon()
        try:
            subprocess.Popen([str(path), "/SILENT", "/CLOSEAPPLICATIONS", "/NORESTART"])
        except OSError as error:
            self.say("Could not start the installer: {}".format(error), error=True)
            return
        self.destroy()

    # navigation and feedback
    def show(self, key):
        self.current = key
        for name, page in self.pages.items():
            page.pack_forget()
        self.pages[key].pack(fill="both", expand=True)
        for name, item in self.nav_buttons.items():
            selected = name == key
            item.config(bg=C["accent_soft"] if selected else C["panel"], fg=C["text"] if selected else C["muted"])

    def say(self, message, error=False):
        self.notice.config(text=message, fg=C["err"] if error else C["accent"])
        self.after(6000, lambda: self.notice.config(text="") if self.notice.cget("text") == message else None)

    def act(self, command, done=None):
        try:
            request(command, timeout=60)
            if done:
                self.say(done)
        except (OSError, RuntimeError, ValueError) as error:
            self.say(str(error), error=True)
        self.refresh()

    # pages
    def heading(self, page, text):
        text_label(page, text, 20, "bold", bg="bg").pack(anchor="w", pady=(8, 12))

    def build_home(self):
        page = self.pages["home"]
        self.heading(page, "Home")
        hero = card(page)
        hero.pack(fill="x")
        inner = tk.Frame(hero, bg=C["panel"])
        inner.pack(fill="x", padx=20, pady=18)
        self.hero_title = text_label(inner, "", 16, "bold")
        self.hero_title.pack(anchor="w")
        self.hero_detail = text_label(inner, "", 10, color="muted", wraplength=640)
        self.hero_detail.pack(anchor="w", pady=(4, 0))
        text_label(page, "Quick actions", 12, "bold", bg="bg").pack(anchor="w", pady=(18, 8))
        row = tk.Frame(page, bg=C["bg"])
        row.pack(fill="x")
        self.quick = [
            button(row, "Send files", self.send_files_to_active, primary=True),
            button(row, "Send clipboard", self.send_clipboard_to_active),
            button(row, "Send text", lambda: self.show("send")),
        ]
        for widget in self.quick:
            widget.pack(side="left", padx=(0, 10))
        info = card(page)
        info.pack(fill="x", pady=(18, 0))
        self.info_label = text_label(info, "", 10, color="muted", wraplength=700)
        self.info_label.pack(anchor="w", padx=20, pady=14)
        text_label(page, "Phone screen and remote control are not available on Windows yet.",
                   9, color="muted", bg="bg", wraplength=700).pack(anchor="w", pady=(14, 0))
        button(page, "Quit Orbit completely", self.quit_everything, danger=True).pack(anchor="w", pady=(14, 0))

    def build_devices(self):
        page = self.pages["devices"]
        self.heading(page, "Devices")
        self.devices_box = tk.Frame(page, bg=C["bg"])
        self.devices_box.pack(fill="x")
        pairing = card(page)
        pairing.pack(fill="x", pady=(16, 0))
        body = tk.Frame(pairing, bg=C["panel"])
        body.pack(fill="x", padx=20, pady=18)
        left = tk.Frame(body, bg=C["panel"])
        left.pack(side="left", fill="both", expand=True)
        text_label(left, "Pair a new phone", 13, "bold").pack(anchor="w")
        steps = ("1.  Press Start pairing. A QR code appears here.",
                 "2.  On the phone open Orbit, go to Devices and tap Scan QR code.",
                 "3.  That is all. The phone connects and pairs by itself.")
        for step in steps:
            text_label(left, step, 10, color="muted", wraplength=380).pack(anchor="w", pady=(8, 0))
        self.invite_buttons = tk.Frame(left, bg=C["panel"])
        self.invite_buttons.pack(anchor="w", pady=(16, 0))
        self.start_button = button(self.invite_buttons, "Start pairing", lambda: self.act("pair-start"), primary=True)
        self.start_button.pack(side="left")
        self.stop_button = button(self.invite_buttons, "Cancel", lambda: self.act("pair-stop"))
        self.qr_side = tk.Frame(body, bg=C["panel"])
        self.qr_side.pack(side="right", padx=(24, 0))
        self.qr_frame = tk.Frame(self.qr_side, bg=QR_LIGHT, padx=10, pady=10)
        self.qr_label = tk.Label(self.qr_frame, bg=QR_LIGHT)
        self.qr_label.pack()
        self.qr_note = text_label(self.qr_side, "", 9, color="muted", wraplength=240)

    def build_send(self):
        page = self.pages["send"]
        self.heading(page, "Send to phone")
        box = card(page)
        box.pack(fill="x")
        inner = tk.Frame(box, bg=C["panel"])
        inner.pack(fill="x", padx=20, pady=18)
        text_label(inner, "Text or link", 13, "bold").pack(anchor="w")
        self.text_box = tk.Text(inner, height=6, bg=C["raised"], fg=C["text"], insertbackground=C["text"],
                                relief="flat", highlightthickness=1, highlightbackground=C["line"],
                                highlightcolor=C["accent"], font=(FONT, 10), padx=10, pady=8, wrap="word")
        self.text_box.pack(fill="x", pady=10)
        row = tk.Frame(inner, bg=C["panel"])
        row.pack(anchor="w")
        button(row, "Send text", self.send_text_to_active, primary=True).pack(side="left", padx=(0, 10))
        button(row, "Send files…", self.send_files_to_active).pack(side="left", padx=(0, 10))
        button(row, "Send clipboard", self.send_clipboard_to_active).pack(side="left", padx=(0, 10))
        button(row, "Send copied picture", self.send_picture_to_active).pack(side="left")
        text_label(inner, "Files you receive are saved in Downloads\\Orbit.", 9, color="muted").pack(anchor="w", pady=(12, 0))

    # actions
    def active_device(self):
        if not self.status:
            return None
        connected = set(self.status.get("connected") or [])
        for device in self.status.get("paired") or []:
            if str(device.get("deviceId")) in connected:
                return device
        return None

    def need_device(self):
        device = self.active_device()
        if device is None:
            self.say("Connect a phone first.", error=True)
        return device

    def send_files_to_active(self):
        device = self.need_device()
        if device:
            self.send_files(str(device["deviceId"]), device.get("name", "phone"))

    def send_files(self, device_id, name):
        paths = filedialog.askopenfilenames(title="Send to {}".format(name))
        for path in paths:
            self.act("send-file {} {}".format(device_id, path), "Sent {}".format(os.path.basename(path)))

    def send_clipboard_to_active(self):
        device = self.need_device()
        if device:
            self.act("send-clipboard " + str(device["deviceId"]), "Clipboard sent")

    def send_picture_to_active(self):
        device = self.need_device()
        if device:
            self.act("send-clipboard-image " + str(device["deviceId"]), "Picture sent")

    def send_text_to_active(self):
        device = self.need_device()
        text = self.text_box.get("1.0", "end").strip()
        if device and text:
            self.act("send-text {} {}".format(device["deviceId"], json.dumps(text)), "Text sent")

    def quit_everything(self):
        stop_daemon()
        self.destroy()

    # refreshing
    def refresh(self):
        try:
            self.status = request("status")
        except (OSError, RuntimeError, ValueError, json.JSONDecodeError) as error:
            self.status = None
            if self.manage_daemon and not self.daemon_started:
                self.daemon_started = True
                if start_daemon():
                    self.set_strip("muted", "Starting Orbit…", "")
                    return
            self.set_strip("err", "Orbit service not running", str(error))
        else:
            self.render()

    def tick(self):
        self.refresh()
        self.after(2000, self.tick)

    def set_strip(self, kind, title, detail):
        self.strip_dot.config(fg=C.get(kind, C["muted"]))
        self.strip_title.config(text=title)
        self.strip_detail.config(text=detail)

    def render(self):
        status = self.status
        paired = status.get("paired") or []
        connected = set(status.get("connected") or [])
        reports = {str(r.get("deviceId")): r for r in (status.get("deviceStatus") or [])}
        active = self.active_device()
        if active:
            self.set_strip("ok", "Connected", "{} is online".format(active.get("name", "Your phone")))
            self.hero_title.config(text="{} is connected".format(active.get("name", "Your phone")))
            self.hero_detail.config(text=describe_device(reports.get(str(active.get("deviceId")), {})) or "Ready to send files, text and clipboard.")
        elif paired:
            self.set_strip("warn", "Waiting for your phone", "Open Orbit on the phone, on the same Wi-Fi")
            self.hero_title.config(text="Waiting for your phone")
            self.hero_detail.config(text="Open Orbit on the phone while it is on the same Wi-Fi network as this PC.")
        else:
            self.set_strip("muted", "No phone paired yet", "Open Devices to pair one")
            self.hero_title.config(text="Pair your first phone")
            self.hero_detail.config(text="Go to Devices, press Start pairing and scan the code with Orbit on your phone.")
        for widget in self.quick:
            widget.config(state="normal" if active else "disabled")
        self.info_label.config(text="This PC: {}   ·   Port {}   ·   Fingerprint {}…".format(
            status.get("deviceName", "PC"), status.get("port", "?"), str(status.get("fingerprint", ""))[:16]))

        pending = status.get("pending")
        for child in self.pending.winfo_children():
            child.destroy()
        if pending:
            text_label(self.pending, "{} wants to pair. Check that the code on the phone is {}".format(
                pending.get("deviceName", "A device"), pending.get("code", "?")), 11, "bold",
                wraplength=640).pack(side="left", padx=16, pady=12)
            button(self.pending, "Reject", lambda: self.act("reject")).pack(side="right", padx=(0, 16), pady=10)
            button(self.pending, "Accept", lambda: self.act("accept"), primary=True).pack(side="right", padx=8, pady=10)
            self.pending.pack(fill="x", padx=24, pady=(8, 0), before=self.stage)
        else:
            self.pending.pack_forget()

        signature = json.dumps([paired, sorted(connected), reports], sort_keys=True)
        if signature != self.rendered:
            self.rendered = signature
            self.render_devices(paired, connected, reports)
        self.render_invite(status)

    def render_devices(self, paired, connected, reports):
        for child in self.devices_box.winfo_children():
            child.destroy()
        if not paired:
            empty = card(self.devices_box)
            empty.pack(fill="x")
            text_label(empty, "No devices paired yet. Use the card below to add your phone.", 10, color="muted").pack(padx=20, pady=18, anchor="w")
            return
        for device in paired:
            device_id = str(device.get("deviceId", ""))
            name = str(device.get("name", "Unknown device"))
            online = device_id in connected
            tile = tk.Frame(self.devices_box, bg=C["raised"], highlightbackground=C["line"], highlightthickness=1)
            tile.pack(fill="x", pady=(0, 10))
            top = tk.Frame(tile, bg=C["raised"])
            top.pack(fill="x", padx=16, pady=(14, 6))
            disc = tk.Label(top, text=(name[:1] or "?").upper(), bg="#4f46e5", fg=C["text"], width=3,
                            font=(FONT, 16, "bold"))
            disc.pack(side="left", padx=(0, 14))
            details = tk.Frame(top, bg=C["raised"])
            details.pack(side="left")
            text_label(details, name, 12, "bold", bg="raised").pack(anchor="w")
            pill(details, "Connected" if online else "Offline", "online" if online else "offline").pack(anchor="w", pady=2)
            text_label(details, describe_device(reports.get(device_id, {})) or "Waiting for the phone to report in", 9, color="muted", bg="raised").pack(anchor="w")
            actions = tk.Frame(tile, bg=C["raised"])
            actions.pack(fill="x", padx=16, pady=(4, 14))
            state = "normal" if online else "disabled"
            button(actions, "Send file…", lambda i=device_id, n=name: self.send_files(i, n), state=state).pack(side="left", padx=(0, 8))
            button(actions, "Send clipboard", lambda i=device_id: self.act("send-clipboard " + i, "Clipboard sent"), state=state).pack(side="left", padx=(0, 8))
            button(actions, "Send picture", lambda i=device_id: self.act("send-clipboard-image " + i, "Picture sent"), state=state).pack(side="left", padx=(0, 8))
            button(actions, "Unpair", lambda i=device_id: self.act("unpair " + i, "Unpaired"), danger=True).pack(side="left")

    def render_invite(self, status):
        invite = status.get("invite")
        if not invite:
            self.qr_frame.pack_forget()
            self.qr_note.pack_forget()
            self.stop_button.pack_forget()
            self.start_button.config(state="normal")
            self.invite_link = None
            return
        self.start_button.config(state="disabled")
        if not self.stop_button.winfo_ismapped():
            self.stop_button.pack(side="left", padx=(10, 0))
        host = lan_address()
        if host is None:
            self.qr_note.config(text="No network address found. Connect to Wi-Fi first.")
            self.qr_note.pack()
            return
        link = pairing_link(host, status.get("port", 17160), status.get("fingerprint", ""), invite.get("token", ""), status.get("deviceName", "PC"))
        if link != self.invite_link:
            self.invite_link = link
            self.invite_image = qr_photo(link)
            if self.invite_image is not None:
                self.qr_label.config(image=self.invite_image)
        if self.invite_image is not None:
            self.qr_frame.pack()
        self.qr_note.config(text="Scan with Orbit on your phone. Open for {} more seconds.".format(invite.get("secondsLeft", 0)))
        self.qr_note.pack(pady=(8, 0))


def run_in_background():
    """Used at sign-in: make sure the service is running, then leave without opening a window."""
    try:
        request("status")
    except (OSError, RuntimeError, ValueError):
        start_daemon()
    return 0


def main():
    if "--background" in sys.argv:
        return run_in_background()
    selftest = "--selftest" in sys.argv
    window = OrbitWindow(manage_daemon=not selftest)
    if selftest:
        window.after(1200, window.destroy)
        window.mainloop()
        print("selftest ok")
        return 0
    window.mainloop()
    return 0


if __name__ == "__main__":
    sys.exit(main())
