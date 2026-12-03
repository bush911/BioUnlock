from __future__ import annotations

import argparse
import base64
import ctypes
import math
import struct
import sys
import time
import tkinter as tk
import webbrowser
import zlib
from pathlib import Path
from tkinter import messagebox, scrolledtext

# Ensure direct execution (`python pc_app/main.py`) resolves `pc_app` package
_ROOT_DIR = Path(__file__).resolve().parent.parent
if __package__ in (None, "") and str(_ROOT_DIR) not in sys.path:
    sys.path.insert(0, str(_ROOT_DIR))

from pc_app.config import APP_VERSION, ConfigStore, GITHUB_REPO_URL
from pc_app.crypto_utils import (
    PairingManager,
    dpapi_decrypt,
    dpapi_encrypt,
    is_valid_ecdsa_p256_public_key,
)
from pc_app.i18n import STRINGS, resolve_lang, tr
from pc_app.lan_server import BioUnlockLanServer
from pc_app.pipe_server import BioUnlockPipeServer
from pc_app.tray_icon import TrayIcon
from pc_app.windows_utils import (
    apply_window_titlebar_theme,
    get_autostart_enabled,
    get_current_user_sid,
    get_current_username_display,
    get_lan_ipv4_addresses,
    get_passwordless_only_enabled,
    is_cp_registered,
    is_windows_dark_mode,
    lock_workstation,
    open_windows_signin_settings,
    run_elevated_powershell,
    set_autostart_enabled,
)

SINGLE_INSTANCE_MUTEX = r"Local\BioUnlockPC_SingleInstance_Mutex"
ERROR_ALREADY_EXISTS = 183

ACCENT_SPECS: dict[str, dict[str, str]] = {
    "emerald": {"light": "#059669", "dark": "#10B981", "dark_title": "#34D399", "sel": "#064E3B"},
    "blue":    {"light": "#2563EB", "dark": "#3B82F6", "dark_title": "#60A5FA", "sel": "#1E3A8A"},
    "violet":  {"light": "#7C3AED", "dark": "#8B5CF6", "dark_title": "#A78BFA", "sel": "#4C1D95"},
    "rose":    {"light": "#E11D48", "dark": "#F43F5E", "dark_title": "#FB7185", "sel": "#881337"},
    "amber":   {"light": "#D97706", "dark": "#F59E0B", "dark_title": "#FBBF24", "sel": "#78350F"},
    "slate":   {"light": "#475569", "dark": "#64748B", "dark_title": "#94A3B8", "sel": "#334155"},
}

DARK_PALETTE = {
    "bg": "#0A0D0F",
    "card": "#151A1E",
    "sub": "#0E1417",
    "fg": "#F1F5F9",
    "muted": "#94A3B8",
    "sec_btn_bg": "#1F262B",
    "sec_btn_fg": "#E2E8F0",
    "ok": "#34D399",
    "warn": "#F87171",
    "amber": "#FDE68A",
    "danger_bg": "#7F1D1D",
    "danger_fg": "#FECACA",
    "badge_bg": "#FFFFFF",
    "badge_fg": "#111827",
    "list_sel_fg": "#FFFFFF",
    "log_fg": "#CBD5E1",
}

LIGHT_PALETTE = {
    "bg": "#F3F5F5",
    "card": "#FFFFFF",
    "sub": "#EEF1F4",
    "fg": "#111827",
    "muted": "#64748B",
    "sec_btn_bg": "#E8ECEF",
    "sec_btn_fg": "#1E293B",
    "ok": "#059669",
    "warn": "#DC2626",
    "amber": "#B45309",
    "danger_bg": "#FEE2E2",
    "danger_fg": "#991B1B",
    "badge_bg": "#FFFFFF",
    "badge_fg": "#111827",
    "list_sel_fg": "#FFFFFF",
    "log_fg": "#1E293B",
}


class RoundedCard(tk.Canvas):
    """Borderless rounded card container matching Material 3 Expressive style."""

    def __init__(self, parent: tk.Misc, bg_outer: str, bg_card: str, radius: int = 16, pad: int = 12) -> None:
        super().__init__(parent, bg=bg_outer, highlightthickness=0, bd=0)
        self._bg_card = bg_card
        self._radius = radius
        self._pad = pad
        self.body = tk.Frame(self, bg=bg_card)
        self._win_id = self.create_window(pad, pad, window=self.body, anchor="nw")
        self._rect_id: int | None = None
        self.bind("<Configure>", self._on_canvas_configure)
        self.body.bind("<Configure>", self._on_body_configure)

    def _draw_rounded(self, w: int, h: int) -> None:
        if self._rect_id is not None:
            self.delete(self._rect_id)
        if w < 10 or h < 10:
            return
        r = min(self._radius, w // 2, h // 2)
        pts = [
            r, 0,
            w - r, 0,
            w, 0,
            w, r,
            w, h - r,
            w, h,
            w - r, h,
            r, h,
            0, h,
            0, h - r,
            0, r,
            0, 0,
        ]
        self._rect_id = self.create_polygon(pts, smooth=True, fill=self._bg_card, outline="")
        self.tag_lower(self._rect_id)

    def _on_canvas_configure(self, event: tk.Event) -> None:
        w = max(40, event.width)
        inner_w = max(20, w - 2 * self._pad)
        self.itemconfigure(self._win_id, width=inner_w)
        h = max(self.winfo_height(), self.body.winfo_reqheight() + 2 * self._pad)
        self._draw_rounded(w, h)

    def _on_body_configure(self, event: tk.Event) -> None:
        target_h = event.height + 2 * self._pad
        if target_h != int(self.cget("height") or 0):
            self.configure(height=target_h)
        w = max(self.winfo_width(), event.width + 2 * self._pad)
        self._draw_rounded(w, target_h)


def _pt_seg_dist(px: float, py: float, ax: float, ay: float, bx: float, by: float) -> float:
    vx, vy = bx - ax, by - ay
    wx, wy = px - ax, py - ay
    seg_len_sq = vx * vx + vy * vy
    t = max(0.0, min(1.0, (wx * vx + wy * vy) / seg_len_sq)) if seg_len_sq > 1e-9 else 0.0
    dx, dy = px - (ax + t * vx), py - (ay + t * vy)
    return math.hypot(dx, dy)


def _hex_rgb(hex_color: str) -> tuple[int, int, int]:
    h = hex_color.lstrip("#")
    return int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16)


def _png_chunk(tag: bytes, data: bytes) -> bytes:
    crc = zlib.crc32(tag + data) & 0xFFFFFFFF
    return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", crc)


def _make_swatch_photo(size: int, bg_hex: str, swatch_hex: str, selected: bool) -> tk.PhotoImage:
    """Render an anti-aliased circular color swatch PNG into a PhotoImage (no Pillow needed)."""
    bg_r, bg_g, bg_b = _hex_rgb(bg_hex)
    sw_r, sw_g, sw_b = _hex_rgb(swatch_hex)
    cx = cy = (size - 1) / 2.0
    rows = bytearray()

    for y in range(size):
        rows.append(0)
        for x in range(size):
            dist = math.hypot(x - cx, y - cy)
            r, g, b = float(bg_r), float(bg_g), float(bg_b)

            if selected:
                ring_cov = max(0.0, min(1.0, 0.95 + 0.5 - abs(dist - 11.0)))
                disc_cov = max(0.0, min(1.0, 8.2 + 0.5 - dist))
                sw_cov = max(ring_cov, disc_cov)
                r = r * (1.0 - sw_cov) + sw_r * sw_cov
                g = g * (1.0 - sw_cov) + sw_g * sw_cov
                b = b * (1.0 - sw_cov) + sw_b * sw_cov

                d1 = _pt_seg_dist(x, y, cx - 3.2, cy + 0.2, cx - 0.8, cy + 2.6)
                d2 = _pt_seg_dist(x, y, cx - 0.8, cy + 2.6, cx + 3.5, cy - 2.2)
                chk_cov = max(0.0, min(1.0, 0.85 + 0.5 - min(d1, d2)))
                if chk_cov > 0.0:
                    r = r * (1.0 - chk_cov) + 255.0 * chk_cov
                    g = g * (1.0 - chk_cov) + 255.0 * chk_cov
                    b = b * (1.0 - chk_cov) + 255.0 * chk_cov
            else:
                disc_cov = max(0.0, min(1.0, 9.2 + 0.5 - dist))
                r = r * (1.0 - disc_cov) + sw_r * disc_cov
                g = g * (1.0 - disc_cov) + sw_g * disc_cov
                b = b * (1.0 - disc_cov) + sw_b * disc_cov

            rows.extend((int(round(r)), int(round(g)), int(round(b))))

    ihdr = struct.pack(">IIBBBBB", size, size, 8, 2, 0, 0, 0)
    idat = zlib.compress(bytes(rows), 9)
    png_bytes = (
        b"\x89PNG\r\n\x1a\n"
        + _png_chunk(b"IHDR", ihdr)
        + _png_chunk(b"IDAT", idat)
        + _png_chunk(b"IEND", b"")
    )
    return tk.PhotoImage(data=base64.b64encode(png_bytes).decode("ascii"))


def get_app_dir() -> Path:
    if getattr(sys, "frozen", False):
        return Path(sys.executable).resolve().parent
    return _ROOT_DIR


def get_bundle_dir() -> Path:
    if getattr(sys, "frozen", False):
        meipass = getattr(sys, "_MEIPASS", None)
        if meipass:
            return Path(meipass)
        return Path(sys.executable).resolve().parent
    return Path(__file__).resolve().parent


def find_cp_dll() -> Path | None:
    app_dir = get_app_dir()
    for candidate in (app_dir / "BioUnlockCP.dll", app_dir / "output" / "BioUnlockCP.dll"):
        if candidate.exists():
            return candidate
    return None


def find_script(filename: str) -> Path | None:
    app_dir = get_app_dir()
    for candidate in (app_dir / filename, app_dir / "scripts" / filename):
        if candidate.exists():
            return candidate
    return None


def find_icon_path() -> Path | None:
    for candidate in (
        get_bundle_dir() / "assets" / "biounlock.ico",
        get_app_dir() / "pc_app" / "assets" / "biounlock.ico",
    ):
        if candidate.exists():
            return candidate
    return None


class BioUnlockApp:
    def __init__(self, start_minimized: bool = False) -> None:
        try:
            ctypes.windll.shcore.SetProcessDpiAwareness(1)
        except Exception:
            pass

        self.config_store = ConfigStore()
        self.pairing_manager = PairingManager()
        self.pipe_server = BioUnlockPipeServer(
            on_log=self._log_threadsafe,
            on_state_change=self._schedule_refresh,
        )
        self.lan_server = BioUnlockLanServer(
            config_store=self.config_store,
            pipe_server=self.pipe_server,
            pairing_manager=self.pairing_manager,
            on_log=self._log_threadsafe,
            on_ui_refresh=self._schedule_refresh,
        )

        self.root = tk.Tk()
        self.root.geometry("780x850")
        self.root.minsize(720, 740)

        self._icon_path = find_icon_path()
        if self._icon_path is not None:
            try:
                self.root.iconbitmap(default=str(self._icon_path))
            except Exception:
                pass

        lang = self._active_lang()
        self.tray = TrayIcon(
            tooltip=tr(lang, "tray_tooltip"),
            on_show=lambda: self.root.after(0, self.show_window),
            on_lock=lambda: self.root.after(0, self._test_lock),
            on_exit=lambda: self.root.after(0, self.quit_app),
            icon_path=self._icon_path,
            show_label=tr(lang, "tray_show"),
            lock_label=tr(lang, "tray_lock"),
            exit_label=tr(lang, "tray_exit"),
        )

        self._autostart_var = tk.BooleanVar(value=get_autostart_enabled())
        self._password_var = tk.StringVar()
        self._domain_var = tk.StringVar(value=self.config_store.config.custom_domain)
        self._user_var = tk.StringVar(value=self.config_store.config.custom_username)
        self._guide_win: tk.Toplevel | None = None
        self._main_frame: tk.Frame | None = None
        self._log_lines: list[str] = []
        self._displayed_device_ids: list[str] = []
        self._swatch_imgs: list[tk.PhotoImage] = []

        self._build_ui()
        self.root.protocol("WM_DELETE_WINDOW", self.hide_to_tray)

        self.pipe_server.start()
        self.lan_server.start()
        self.tray.start()

        self._refresh_status()
        self._tick_pairing_timer()

        if start_minimized:
            self.root.withdraw()

        self._log_threadsafe(
            tr(
                self._active_lang(),
                "log_started",
                ver=APP_VERSION,
                user=get_current_username_display(),
                sid=get_current_user_sid(),
            )
        )

    def _active_lang(self) -> str:
        return resolve_lang(self.config_store.config.language)

    def _is_dark(self) -> bool:
        mode = self.config_store.config.theme_mode
        if mode == "dark":
            return True
        if mode == "light":
            return False
        return is_windows_dark_mode()

    def _palette(self) -> tuple[bool, dict[str, str]]:
        is_dark = self._is_dark()
        base = dict(DARK_PALETTE if is_dark else LIGHT_PALETTE)
        accent_key = self.config_store.config.accent_color
        spec = ACCENT_SPECS.get(accent_key) or ACCENT_SPECS["emerald"]
        base["primary"] = spec["dark"] if is_dark else spec["light"]
        base["accent_title"] = spec["dark_title"] if is_dark else spec["light"]
        base["list_sel"] = spec["sel"]
        return is_dark, base

    def _t(self, key: str, **kwargs) -> str:
        return tr(self._active_lang(), key, **kwargs)

    def _apply_titlebar_theme(self, is_dark: bool, bg_hex: str) -> None:
        try:
            self.root.update_idletasks()
            hwnd = ctypes.windll.user32.GetParent(self.root.winfo_id()) or self.root.winfo_id()
            apply_window_titlebar_theme(hwnd, is_dark, bg_hex)
        except Exception:
            pass

    def _rebuild_ui(self) -> None:
        if self._guide_win is not None and self._guide_win.winfo_exists():
            self._guide_win.destroy()
            self._guide_win = None
        if self._main_frame is not None:
            self._main_frame.destroy()
            self._main_frame = None
        self._build_ui()
        self._refresh_status()

    def _set_theme(self, mode: str) -> None:
        if mode not in ("system", "light", "dark"):
            mode = "system"
        if self.config_store.config.theme_mode == mode:
            return
        self.config_store.set_ui_prefs(mode, self.config_store.config.accent_color, self.config_store.config.language)
        self._rebuild_ui()

    def _select_accent(self, key: str) -> None:
        if self.config_store.config.accent_color == key:
            return
        self.config_store.set_ui_prefs(self.config_store.config.theme_mode, key, self.config_store.config.language)
        self._rebuild_ui()

    def _set_language(self, lang_code: str) -> None:
        if lang_code not in ("system", "zh", "en"):
            lang_code = "system"
        if self.config_store.config.language == lang_code:
            return
        self.config_store.set_ui_prefs(self.config_store.config.theme_mode, self.config_store.config.accent_color, lang_code)
        lang = self._active_lang()
        self.tray.update_labels(
            tr(lang, "tray_tooltip"),
            tr(lang, "tray_show"),
            tr(lang, "tray_lock"),
            tr(lang, "tray_exit"),
        )
        self._rebuild_ui()

    def _build_ui(self) -> None:
        self._swatch_imgs = []
        is_dark, pal = self._palette()
        self._pal = pal
        self._is_dark_flag = is_dark
        bg = pal["bg"]
        card_bg = pal["card"]
        sub_bg = pal["sub"]
        fg = pal["fg"]
        muted = pal["muted"]
        primary = pal["primary"]
        accent_title = pal["accent_title"]
        sec_bg = pal["sec_btn_bg"]
        sec_fg = pal["sec_btn_fg"]

        self.root.title(self._t("app_title"))
        self.root.configure(bg=bg)
        self._apply_titlebar_theme(is_dark, bg)

        main = tk.Frame(self.root, bg=bg, padx=16, pady=12)
        main.pack(fill=tk.BOTH, expand=True)
        self._main_frame = main

        # Header top row
        hdr = tk.Frame(main, bg=bg)
        hdr.pack(fill=tk.X, pady=(0, 8))

        hdr_top = tk.Frame(hdr, bg=bg)
        hdr_top.pack(fill=tk.X)

        title_wrap = tk.Frame(hdr_top, bg=bg)
        title_wrap.pack(side=tk.LEFT, anchor=tk.W)
        tk.Label(title_wrap, text=self._t("app_title"), bg=bg, fg=fg, font=("Microsoft YaHei UI", 16, "bold")).pack(side=tk.LEFT)
        tk.Label(
            title_wrap,
            text=f" v{APP_VERSION} ",
            bg=primary,
            fg="#FFFFFF",
            font=("Microsoft YaHei UI", 8, "bold"),
            padx=5,
            pady=1,
        ).pack(side=tk.LEFT, padx=(8, 4))
        tk.Label(
            title_wrap,
            text=" GPL-3.0 ",
            bg=pal["badge_bg"],
            fg=pal["badge_fg"],
            font=("Microsoft YaHei UI", 8, "bold"),
            padx=5,
            pady=1,
        ).pack(side=tk.LEFT)

        hdr_btns = tk.Frame(hdr_top, bg=bg)
        hdr_btns.pack(side=tk.RIGHT)
        for txt, color_fg, cmd in (
            (self._t("btn_guide"), sec_fg, self._show_guide_dialog),
            (self._t("btn_github"), accent_title, lambda: webbrowser.open(GITHUB_REPO_URL)),
            (self._t("btn_hide_tray"), sec_fg, self.hide_to_tray),
        ):
            tk.Button(
                hdr_btns,
                text=txt,
                command=cmd,
                bg=sec_bg,
                fg=color_fg,
                activebackground=sec_bg,
                activeforeground=color_fg,
                relief=tk.FLAT,
                font=("Microsoft YaHei UI", 9),
                padx=9,
                pady=3,
                cursor="hand2",
            ).pack(side=tk.LEFT, padx=(6, 0))

        # Subtitle row (full width so English copy never clips right-side controls)
        tk.Label(
            hdr,
            text=self._t("subtitle"),
            bg=bg,
            fg=muted,
            anchor=tk.W,
            font=("Microsoft YaHei UI", 9),
        ).pack(fill=tk.X, pady=(4, 6))

        # Dedicated Appearance & Language toolbar card
        pref_wrap = RoundedCard(hdr, bg_outer=bg, bg_card=card_bg, radius=14, pad=7)
        pref_wrap.pack(fill=tk.X, pady=(0, 2))
        pref_card = pref_wrap.body

        cur_theme = self.config_store.config.theme_mode
        if cur_theme not in ("system", "light", "dark"):
            cur_theme = "system"
        cur_lang = self.config_store.config.language
        if cur_lang not in ("system", "zh", "en"):
            cur_lang = "system"

        for side, lbl_key, prefix, options, current, on_pick in (
            (tk.LEFT, "theme_label", "theme", ("system", "light", "dark"), cur_theme, self._set_theme),
            (tk.RIGHT, "lang_label", "lang", ("system", "zh", "en"), cur_lang, self._set_language),
        ):
            area = tk.Frame(pref_card, bg=card_bg)
            area.pack(side=side)
            tk.Label(
                area,
                text=self._t(lbl_key),
                bg=card_bg,
                fg=muted,
                font=("Microsoft YaHei UI", 8),
            ).pack(side=tk.LEFT, padx=(0, 6))
            seg = tk.Frame(area, bg=sub_bg, padx=2, pady=2)
            seg.pack(side=tk.LEFT)
            for opt in options:
                active = current == opt
                tk.Button(
                    seg,
                    text=self._t(f"{prefix}_{opt}"),
                    command=lambda v=opt, cb=on_pick: cb(v),
                    bg=primary if active else sub_bg,
                    fg="#FFFFFF" if active else muted,
                    activebackground=primary if active else sec_bg,
                    activeforeground="#FFFFFF" if active else fg,
                    relief=tk.FLAT,
                    bd=0,
                    font=("Microsoft YaHei UI", 8, "bold") if active else ("Microsoft YaHei UI", 8),
                    padx=8,
                    pady=2,
                    cursor="hand2",
                ).pack(side=tk.LEFT, padx=1)

        swatch_wrap = tk.Frame(pref_card, bg=card_bg)
        swatch_wrap.pack(expand=True)
        cur_accent = self.config_store.config.accent_color
        for key, spec in ACCENT_SPECS.items():
            swatch = spec["dark"] if is_dark else spec["light"]
            img = _make_swatch_photo(26, card_bg, swatch, selected=(key == cur_accent))
            self._swatch_imgs.append(img)
            lbl = tk.Label(swatch_wrap, image=img, bg=card_bg, bd=0, padx=0, pady=0, cursor="hand2")
            lbl.pack(side=tk.LEFT, padx=3)
            lbl.bind("<Button-1>", lambda _e, k=key: self._select_accent(k))

        # 1. System & Safety card
        sys_wrap = RoundedCard(main, bg_outer=bg, bg_card=card_bg, radius=16, pad=12)
        sys_wrap.pack(fill=tk.X, pady=(0, 8))
        sys_card = sys_wrap.body
        tk.Label(sys_card, text=self._t("sec_system"), bg=card_bg, fg=accent_title, font=("Microsoft YaHei UI", 10, "bold")).pack(anchor=tk.W, pady=(0, 6))

        self._hello_row = tk.Frame(sys_card, bg=card_bg)
        self._hello_row.pack(fill=tk.X, pady=2)
        self._hello_status_lbl = tk.Label(
            self._hello_row,
            text=self._t("hello_checking"),
            bg=card_bg,
            fg=fg,
            font=("Microsoft YaHei UI", 9, "bold"),
            justify=tk.LEFT,
            anchor=tk.W,
            wraplength=540,
        )
        self._hello_status_lbl.pack(side=tk.LEFT, fill=tk.X, expand=True)
        tk.Button(
            self._hello_row,
            text=self._t("btn_signin_options"),
            command=self._open_signin_options,
            bg=sec_bg,
            fg=sec_fg,
            relief=tk.FLAT,
            font=("Microsoft YaHei UI", 9),
            padx=10,
            pady=3,
            cursor="hand2",
        ).pack(side=tk.RIGHT)

        cp_row = tk.Frame(sys_card, bg=card_bg)
        cp_row.pack(fill=tk.X, pady=(6, 2))
        self._cp_status_lbl = tk.Label(
            cp_row,
            text=self._t("cp_checking"),
            bg=card_bg,
            fg=fg,
            font=("Microsoft YaHei UI", 9, "bold"),
            anchor=tk.W,
        )
        self._cp_status_lbl.pack(side=tk.LEFT, fill=tk.X, expand=True)
        tk.Button(
            cp_row,
            text=self._t("btn_uninstall_cp"),
            command=self._uninstall_cp,
            bg=pal["danger_bg"],
            fg=pal["danger_fg"],
            relief=tk.FLAT,
            font=("Microsoft YaHei UI", 9),
            padx=8,
            pady=3,
            cursor="hand2",
        ).pack(side=tk.RIGHT, padx=(6, 0))
        tk.Button(
            cp_row,
            text=self._t("btn_install_cp"),
            command=self._install_cp,
            bg=primary,
            fg="#FFFFFF",
            relief=tk.FLAT,
            font=("Microsoft YaHei UI", 9),
            padx=8,
            pady=3,
            cursor="hand2",
        ).pack(side=tk.RIGHT)

        autostart_row = tk.Frame(sys_card, bg=card_bg)
        autostart_row.pack(fill=tk.X, pady=(8, 0))
        tk.Checkbutton(
            autostart_row,
            text=self._t("autostart_label"),
            variable=self._autostart_var,
            command=self._toggle_autostart,
            bg=card_bg,
            fg=pal["amber"],
            selectcolor=sub_bg,
            activebackground=card_bg,
            activeforeground=pal["amber"],
            font=("Microsoft YaHei UI", 9, "bold"),
            wraplength=690,
            justify=tk.LEFT,
        ).pack(anchor=tk.W)

        # 2. Windows Credentials card
        cred_wrap = RoundedCard(main, bg_outer=bg, bg_card=card_bg, radius=16, pad=12)
        cred_wrap.pack(fill=tk.X, pady=(0, 8))
        cred_card = cred_wrap.body
        tk.Label(cred_card, text=self._t("sec_creds"), bg=card_bg, fg=accent_title, font=("Microsoft YaHei UI", 10, "bold")).pack(anchor=tk.W, pady=(0, 6))

        self._pwd_status_lbl = tk.Label(cred_card, text="", bg=card_bg, fg=fg, font=("Microsoft YaHei UI", 9, "bold"), anchor=tk.W)
        self._pwd_status_lbl.pack(anchor=tk.W, pady=(0, 6))

        pwd_row = tk.Frame(cred_card, bg=card_bg)
        pwd_row.pack(fill=tk.X, pady=2)
        tk.Label(pwd_row, text=self._t("pwd_label"), bg=card_bg, fg=fg, font=("Microsoft YaHei UI", 9)).pack(side=tk.LEFT)
        tk.Entry(
            pwd_row,
            textvariable=self._password_var,
            show="*",
            bg=sub_bg,
            fg=fg,
            insertbackground=fg,
            relief=tk.FLAT,
            width=24,
        ).pack(side=tk.LEFT, padx=8, ipady=4)
        tk.Button(
            pwd_row,
            text=self._t("btn_save_pwd"),
            command=self._save_password,
            bg=primary,
            fg="#FFFFFF",
            relief=tk.FLAT,
            font=("Microsoft YaHei UI", 9),
            padx=10,
            pady=3,
            cursor="hand2",
        ).pack(side=tk.LEFT, padx=(0, 6))
        tk.Button(
            pwd_row,
            text=self._t("btn_clear_pwd"),
            command=self._clear_password,
            bg=sec_bg,
            fg=sec_fg,
            relief=tk.FLAT,
            font=("Microsoft YaHei UI", 9),
            padx=8,
            pady=3,
            cursor="hand2",
        ).pack(side=tk.LEFT)

        opt_row = tk.Frame(cred_card, bg=card_bg)
        opt_row.pack(fill=tk.X, pady=(6, 0))
        tk.Label(opt_row, text=self._t("custom_cred_label"), bg=card_bg, fg=muted, font=("Microsoft YaHei UI", 9)).pack(side=tk.LEFT)
        tk.Entry(
            opt_row,
            textvariable=self._domain_var,
            bg=sub_bg,
            fg=fg,
            insertbackground=fg,
            relief=tk.FLAT,
            width=15,
        ).pack(side=tk.LEFT, padx=(8, 4), ipady=3)
        tk.Label(opt_row, text="\\", bg=card_bg, fg=muted, font=("Microsoft YaHei UI", 9)).pack(side=tk.LEFT)
        tk.Entry(
            opt_row,
            textvariable=self._user_var,
            bg=sub_bg,
            fg=fg,
            insertbackground=fg,
            relief=tk.FLAT,
            width=20,
        ).pack(side=tk.LEFT, padx=(4, 0), ipady=3)

        # 3. Pairing & Devices card
        pair_wrap = RoundedCard(main, bg_outer=bg, bg_card=card_bg, radius=16, pad=12)
        pair_wrap.pack(fill=tk.X, pady=(0, 8))
        pair_card = pair_wrap.body
        tk.Label(pair_card, text=self._t("sec_pairing"), bg=card_bg, fg=accent_title, font=("Microsoft YaHei UI", 10, "bold")).pack(anchor=tk.W, pady=(0, 6))

        self._net_lbl = tk.Label(pair_card, text="", bg=card_bg, fg=fg, font=("Microsoft YaHei UI", 9), anchor=tk.W)
        self._net_lbl.pack(anchor=tk.W, pady=(0, 6))

        pair_ctrl = tk.Frame(pair_card, bg=card_bg)
        pair_ctrl.pack(fill=tk.X, pady=2)
        tk.Button(
            pair_ctrl,
            text=self._t("btn_gen_code"),
            command=self._generate_pairing_code,
            bg=primary,
            fg="#FFFFFF",
            relief=tk.FLAT,
            padx=12,
            pady=5,
            font=("Microsoft YaHei UI", 9, "bold"),
            cursor="hand2",
        ).pack(side=tk.LEFT)
        self._pair_code_lbl = tk.Label(
            pair_ctrl,
            text=self._t("pair_inactive"),
            bg=card_bg,
            fg=muted,
            font=("Consolas", 14, "bold"),
            padx=12,
        )
        self._pair_code_lbl.pack(side=tk.LEFT)
        tk.Button(
            pair_ctrl,
            text=self._t("btn_test_lock"),
            command=self._test_lock,
            bg="#D97706",
            fg="#FFFFFF",
            relief=tk.FLAT,
            font=("Microsoft YaHei UI", 9),
            padx=10,
            pady=5,
            cursor="hand2",
        ).pack(side=tk.RIGHT)

        dev_hdr = tk.Frame(pair_card, bg=card_bg)
        dev_hdr.pack(fill=tk.X, pady=(8, 2))
        tk.Label(dev_hdr, text=self._t("paired_devices"), bg=card_bg, fg=muted, font=("Microsoft YaHei UI", 9)).pack(side=tk.LEFT)
        tk.Button(
            dev_hdr,
            text=self._t("btn_unpair"),
            command=self._remove_selected_device,
            bg=sec_bg,
            fg=sec_fg,
            relief=tk.FLAT,
            font=("Microsoft YaHei UI", 9),
            padx=8,
            pady=2,
            cursor="hand2",
        ).pack(side=tk.RIGHT)

        self._device_list = tk.Listbox(
            pair_card,
            height=3,
            bg=sub_bg,
            fg=fg,
            selectbackground=pal["list_sel"],
            selectforeground=pal["list_sel_fg"],
            relief=tk.FLAT,
            highlightthickness=0,
            font=("Microsoft YaHei UI", 9),
        )
        self._device_list.pack(fill=tk.X, pady=(2, 0))

        # 4. Log card
        log_wrap = RoundedCard(main, bg_outer=bg, bg_card=card_bg, radius=16, pad=12)
        log_wrap.pack(fill=tk.BOTH, expand=True)
        log_card = log_wrap.body
        log_hdr = tk.Frame(log_card, bg=card_bg)
        log_hdr.pack(fill=tk.X, pady=(0, 4))
        tk.Label(log_hdr, text=self._t("sec_log"), bg=card_bg, fg=accent_title, font=("Microsoft YaHei UI", 10, "bold")).pack(side=tk.LEFT)
        tk.Button(
            log_hdr,
            text=self._t("btn_refresh"),
            command=self._refresh_status,
            bg=sec_bg,
            fg=sec_fg,
            relief=tk.FLAT,
            font=("Microsoft YaHei UI", 9),
            padx=8,
            pady=2,
            cursor="hand2",
        ).pack(side=tk.RIGHT)

        self._log_text = scrolledtext.ScrolledText(
            log_card,
            height=6,
            bg=sub_bg,
            fg=pal["log_fg"],
            relief=tk.FLAT,
            highlightthickness=0,
            font=("Consolas", 9),
            state=tk.DISABLED,
        )
        self._log_text.pack(fill=tk.BOTH, expand=True)
        if self._log_lines:
            self._log_text.configure(state=tk.NORMAL)
            self._log_text.insert(tk.END, "".join(self._log_lines))
            self._log_text.see(tk.END)
            self._log_text.configure(state=tk.DISABLED)

    def _show_guide_dialog(self) -> None:
        if self._guide_win is not None and self._guide_win.winfo_exists():
            self._guide_win.lift()
            self._guide_win.focus_force()
            return

        is_dark, pal = self._palette()
        win = tk.Toplevel(self.root)
        self._guide_win = win
        win.title(self._t("guide_title"))
        win.geometry("620x500")
        win.configure(bg=pal["bg"])
        win.transient(self.root)
        if self._icon_path is not None:
            try:
                win.iconbitmap(str(self._icon_path))
            except Exception:
                pass
        try:
            win.update_idletasks()
            hwnd = ctypes.windll.user32.GetParent(win.winfo_id()) or win.winfo_id()
            apply_window_titlebar_theme(hwnd, is_dark, pal["bg"])
        except Exception:
            pass

        card_wrap = RoundedCard(win, bg_outer=pal["bg"], bg_card=pal["card"], radius=16, pad=14)
        card_wrap.pack(fill=tk.BOTH, expand=True, padx=14, pady=14)
        frame = card_wrap.body
        tk.Label(frame, text=self._t("guide_header"), bg=pal["card"], fg=pal["accent_title"], font=("Microsoft YaHei UI", 11, "bold")).pack(anchor=tk.W, pady=(0, 8))

        guide_box = scrolledtext.ScrolledText(
            frame,
            wrap=tk.WORD,
            bg=pal["sub"],
            fg=pal["fg"],
            relief=tk.FLAT,
            highlightthickness=0,
            font=("Microsoft YaHei UI", 10),
            padx=12,
            pady=10,
        )
        guide_box.pack(fill=tk.BOTH, expand=True)
        guide_box.insert("1.0", self._t("guide_body"))
        guide_box.configure(state=tk.DISABLED)

        btn_row = tk.Frame(frame, bg=pal["card"])
        btn_row.pack(fill=tk.X, pady=(10, 0))
        tk.Button(
            btn_row,
            text=self._t("guide_visit_github"),
            command=lambda: webbrowser.open(GITHUB_REPO_URL),
            bg=pal["sec_btn_bg"],
            fg=pal["accent_title"],
            relief=tk.FLAT,
            padx=10,
            pady=4,
            cursor="hand2",
        ).pack(side=tk.LEFT)
        tk.Button(
            btn_row,
            text=self._t("btn_close"),
            command=win.destroy,
            bg=pal["primary"],
            fg="#FFFFFF",
            relief=tk.FLAT,
            padx=16,
            pady=4,
            cursor="hand2",
        ).pack(side=tk.RIGHT)

    def _log_threadsafe(self, msg: str) -> None:
        stamp = time.strftime("%H:%M:%S")
        line = f"[{stamp}] {msg}\n"

        def append() -> None:
            self._log_lines.append(line)
            if len(self._log_lines) > 400:
                self._log_lines = self._log_lines[-400:]
            if not hasattr(self, "_log_text") or not self._log_text.winfo_exists():
                return
            self._log_text.configure(state=tk.NORMAL)
            self._log_text.insert(tk.END, line)
            self._log_text.see(tk.END)
            self._log_text.configure(state=tk.DISABLED)

        try:
            self.root.after(0, append)
        except Exception:
            pass

    def _schedule_refresh(self) -> None:
        try:
            self.root.after(0, self._refresh_status)
        except Exception:
            pass

    def _refresh_status(self) -> None:
        pal = self._pal
        hello_only = get_passwordless_only_enabled()
        if hello_only:
            self._hello_status_lbl.configure(text=self._t("hello_warn"), fg=pal["warn"])
        else:
            self._hello_status_lbl.configure(text=self._t("hello_ok"), fg=pal["ok"])

        cp_ok = is_cp_registered()
        dll_built = find_cp_dll() is not None
        if cp_ok:
            pipe_state = self._t("cp_pipe_connected") if self.pipe_server.is_locked else self._t("cp_pipe_waiting")
            self._cp_status_lbl.configure(text=self._t("cp_ok", state=pipe_state), fg=pal["ok"])
        elif dll_built:
            self._cp_status_lbl.configure(text=self._t("cp_uninstalled"), fg=pal["warn"])
        else:
            self._cp_status_lbl.configure(text=self._t("cp_missing_dll"), fg=pal["warn"])

        has_pwd = bool(self.config_store.config.dpapi_password_b64)
        if has_pwd:
            self._pwd_status_lbl.configure(text=self._t("pwd_ok"), fg=pal["ok"])
        else:
            self._pwd_status_lbl.configure(text=self._t("pwd_missing"), fg=pal["warn"])

        ips = get_lan_ipv4_addresses()
        ip_str = ", ".join(ips) if ips else self._t("net_no_ip")
        self._net_lbl.configure(
            text=self._t("net_info", ips=ip_str, port=self.lan_server.actual_http_port, pc=self.config_store.config.pc_name)
        )

        self._device_list.delete(0, tk.END)
        self._displayed_device_ids = []
        for dev in self.config_store.list_devices():
            self._displayed_device_ids.append(dev.deviceId)
            self._device_list.insert(
                tk.END,
                self._t("paired_item", name=dev.deviceName, id=dev.deviceId[:12], time=dev.pairedAt[:19]),
            )

    def _tick_pairing_timer(self) -> None:
        code, rem = self.pairing_manager.get_active()
        if code:
            self._pair_code_lbl.configure(text=self._t("pair_active", code=code, rem=rem), fg=self._pal["accent_title"])
        else:
            self._pair_code_lbl.configure(text=self._t("pair_inactive"), fg=self._pal["muted"])
        self.root.after(1000, self._tick_pairing_timer)

    def _toggle_autostart(self) -> None:
        want = bool(self._autostart_var.get())
        try:
            script_arg = None if getattr(sys, "frozen", False) else Path(__file__).resolve()
            set_autostart_enabled(want, script_arg)
            self._log_threadsafe(self._t("log_autostart_on" if want else "log_autostart_off"))
        except Exception as exc:
            self._autostart_var.set(get_autostart_enabled())
            messagebox.showerror(self._t("err_title"), self._t("msg_autostart_err", err=exc))

    def _open_signin_options(self) -> None:
        try:
            open_windows_signin_settings()
        except Exception as exc:
            messagebox.showerror(self._t("err_title"), self._t("msg_signin_err", err=exc))

    def _install_cp(self) -> None:
        if find_cp_dll() is None:
            messagebox.showwarning(
                self._t("msg_dll_missing_title"),
                self._t("msg_dll_missing_body", dir=get_app_dir()),
            )
            return
        script_path = find_script("install_cp.ps1")
        if script_path is None:
            messagebox.showerror(
                self._t("msg_script_missing_title"),
                self._t("msg_script_missing_body", name="install_cp.ps1"),
            )
            return
        ok = run_elevated_powershell(script_path)
        if ok:
            self._log_threadsafe(self._t("log_install_uac"))
            self.root.after(2500, self._refresh_status)

    def _uninstall_cp(self) -> None:
        script_path = find_script("uninstall_cp.ps1")
        if script_path is None:
            messagebox.showerror(
                self._t("msg_script_missing_title"),
                self._t("msg_script_missing_body", name="uninstall_cp.ps1"),
            )
            return
        ok = run_elevated_powershell(script_path)
        if ok:
            self._log_threadsafe(self._t("log_uninstall_uac"))
            self.root.after(2500, self._refresh_status)

    def _save_password(self) -> None:
        pwd = self._password_var.get()
        if not pwd:
            messagebox.showwarning(self._t("warn_title"), self._t("msg_pwd_empty"))
            return
        try:
            enc = dpapi_encrypt(pwd)
            self.config_store.set_credentials(enc, self._domain_var.get(), self._user_var.get())
            self._password_var.set("")
            self._log_threadsafe(self._t("log_pwd_saved"))
            self._refresh_status()
        except Exception as exc:
            messagebox.showerror(self._t("err_title"), self._t("msg_dpapi_err", err=exc))

    def _clear_password(self) -> None:
        self.config_store.clear_password()
        self._password_var.set("")
        self._log_threadsafe(self._t("log_pwd_cleared"))
        self._refresh_status()

    def _generate_pairing_code(self) -> None:
        code, ttl = self.pairing_manager.start_pairing()
        self._log_threadsafe(self._t("log_pair_code", code=code, ttl=int(ttl)))
        self._pair_code_lbl.configure(text=self._t("pair_active", code=code, rem=int(ttl)), fg=self._pal["accent_title"])

    def _remove_selected_device(self) -> None:
        sel = self._device_list.curselection()
        if not sel:
            return
        idx = sel[0]
        if idx < len(self._displayed_device_ids):
            dev_id = self._displayed_device_ids[idx]
            if self.config_store.remove_device(dev_id):
                self._log_threadsafe(self._t("log_unpaired", id=dev_id))
                self._refresh_status()

    def _test_lock(self) -> None:
        if not is_cp_registered():
            if not messagebox.askyesno(
                self._t("msg_lock_no_cp_title"),
                self._t("msg_lock_no_cp_body"),
            ):
                return
        elif not self.config_store.config.dpapi_password_b64:
            if not messagebox.askyesno(
                self._t("msg_lock_no_pwd_title"),
                self._t("msg_lock_no_pwd_body"),
            ):
                return
        lock_workstation()

    def show_window(self) -> None:
        self.root.deiconify()
        self.root.lift()
        self.root.focus_force()

    def hide_to_tray(self) -> None:
        self.root.withdraw()

    def quit_app(self) -> None:
        try:
            self.lan_server.stop()
        except Exception:
            pass
        try:
            self.pipe_server.stop()
        except Exception:
            pass
        try:
            self.tray.stop()
        except Exception:
            pass
        self.root.destroy()

    def run(self) -> None:
        self.root.mainloop()


def _run_self_check() -> int:
    ico = find_icon_path()
    if ico is None or not ico.exists():
        print(f"SELF_CHECK_FAIL: missing icon at {ico}", file=sys.stderr)
        return 2
    if set(STRINGS["zh"].keys()) != set(STRINGS["en"].keys()):
        print("SELF_CHECK_FAIL: i18n key mismatch", file=sys.stderr)
        return 5
    secret = "BioUnlockSelfCheck#2026"
    if dpapi_decrypt(dpapi_encrypt(secret)) != secret:
        print("SELF_CHECK_FAIL: DPAPI round-trip mismatch", file=sys.stderr)
        return 3
    if is_valid_ecdsa_p256_public_key("not-valid-key"):
        print("SELF_CHECK_FAIL: key validator false positive", file=sys.stderr)
        return 4
    tmp_root: tk.Tk | None = None
    try:
        tmp_root = tk.Tk()
        tmp_root.withdraw()
        img = _make_swatch_photo(26, "#FFFFFF", "#059669", True)
        if img.width() != 26 or img.height() != 26:
            print("SELF_CHECK_FAIL: swatch photo dimensions mismatch", file=sys.stderr)
            return 6
    except Exception as exc:
        print(f"SELF_CHECK_FAIL: swatch photo render failed: {exc}", file=sys.stderr)
        return 6
    finally:
        if tmp_root is not None:
            try:
                tmp_root.destroy()
            except Exception:
                pass
    print(f"SELF_CHECK_OK v{APP_VERSION} icon={ico}")
    return 0


def _acquire_single_instance_mutex() -> tuple[int, bool]:
    kernel32 = ctypes.windll.kernel32
    kernel32.SetLastError(0)
    handle = kernel32.CreateMutexW(None, False, SINGLE_INSTANCE_MUTEX)
    last_err = kernel32.GetLastError()
    return handle, (last_err == ERROR_ALREADY_EXISTS)


def main() -> None:
    parser = argparse.ArgumentParser(description="BioUnlock PC Companion App")
    parser.add_argument("--minimized", action="store_true", help="Start minimized to tray")
    parser.add_argument("--self-check", action="store_true", help="Run packaged self-check and exit")
    args = parser.parse_args()

    if args.self_check:
        raise SystemExit(_run_self_check())

    mutex_handle, already_running = _acquire_single_instance_mutex()
    if already_running:
        if mutex_handle:
            ctypes.windll.kernel32.CloseHandle(mutex_handle)
        lang = resolve_lang("system")
        ctypes.windll.user32.MessageBoxW(
            0,
            tr(lang, "msg_already_running"),
            "BioUnlock PC",
            0x40,
        )
        return

    try:
        app = BioUnlockApp(start_minimized=args.minimized)
        app.run()
    finally:
        if mutex_handle:
            ctypes.windll.kernel32.CloseHandle(mutex_handle)


if __name__ == "__main__":
    main()
