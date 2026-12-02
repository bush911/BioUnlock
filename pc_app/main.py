from __future__ import annotations

import argparse
import ctypes
import sys
import time
import tkinter as tk
import webbrowser
from pathlib import Path
from tkinter import messagebox, scrolledtext, ttk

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
from pc_app.lan_server import BioUnlockLanServer
from pc_app.pipe_server import BioUnlockPipeServer
from pc_app.tray_icon import TrayIcon
from pc_app.windows_utils import (
    get_autostart_enabled,
    get_current_user_sid,
    get_current_username_display,
    get_lan_ipv4_addresses,
    get_passwordless_only_enabled,
    is_cp_registered,
    lock_workstation,
    open_windows_signin_settings,
    run_elevated_powershell,
    set_autostart_enabled,
)

SINGLE_INSTANCE_MUTEX = r"Local\BioUnlockPC_SingleInstance_Mutex"
ERROR_ALREADY_EXISTS = 183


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

        self.root = tk.Tk()
        self.root.title("BioUnlock PC")
        self.root.geometry("780x780")
        self.root.minsize(700, 680)
        self.root.configure(bg="#0B1114")

        self._icon_path = find_icon_path()
        if self._icon_path is not None:
            try:
                self.root.iconbitmap(default=str(self._icon_path))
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
        self.tray = TrayIcon(
            tooltip="BioUnlock PC (双击打开面板)",
            on_show=lambda: self.root.after(0, self.show_window),
            on_lock=lambda: self.root.after(0, self._test_lock),
            on_exit=lambda: self.root.after(0, self.quit_app),
            icon_path=self._icon_path,
        )

        self._autostart_var = tk.BooleanVar(value=get_autostart_enabled())
        self._password_var = tk.StringVar()
        self._domain_var = tk.StringVar(value=self.config_store.config.custom_domain)
        self._user_var = tk.StringVar(value=self.config_store.config.custom_username)
        self._guide_win: tk.Toplevel | None = None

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
            f"BioUnlock PC v{APP_VERSION} 启动完成。当前账户: {get_current_username_display()} (SID: {get_current_user_sid()})"
        )

    def _build_ui(self) -> None:
        style = ttk.Style()
        try:
            style.theme_use("clam")
        except Exception:
            pass
        style.configure("Card.TFrame", background="#162225")
        style.configure("Bg.TFrame", background="#0B1114")
        style.configure("Title.TLabel", background="#0B1114", foreground="#F8FAFC", font=("Microsoft YaHei UI", 16, "bold"))
        style.configure("Sub.TLabel", background="#0B1114", foreground="#94A3B8", font=("Microsoft YaHei UI", 9))
        style.configure("CardTitle.TLabel", background="#162225", foreground="#34D399", font=("Microsoft YaHei UI", 11, "bold"))
        style.configure("CardText.TLabel", background="#162225", foreground="#E2E8F0", font=("Microsoft YaHei UI", 9))
        style.configure("CardMuted.TLabel", background="#162225", foreground="#94A3B8", font=("Microsoft YaHei UI", 9))
        style.configure("Warn.TLabel", background="#162225", foreground="#F87171", font=("Microsoft YaHei UI", 9, "bold"))
        style.configure("Ok.TLabel", background="#162225", foreground="#34D399", font=("Microsoft YaHei UI", 9, "bold"))

        main = ttk.Frame(self.root, style="Bg.TFrame", padding=14)
        main.pack(fill=tk.BOTH, expand=True)

        # Header with emerald badges & quick actions
        hdr = ttk.Frame(main, style="Bg.TFrame")
        hdr.pack(fill=tk.X, pady=(0, 10))

        hdr_top = ttk.Frame(hdr, style="Bg.TFrame")
        hdr_top.pack(fill=tk.X)

        title_wrap = ttk.Frame(hdr_top, style="Bg.TFrame")
        title_wrap.pack(side=tk.LEFT, anchor=tk.W)
        ttk.Label(title_wrap, text="BioUnlock PC", style="Title.TLabel").pack(side=tk.LEFT)
        tk.Label(
            title_wrap,
            text=f" v{APP_VERSION} ",
            bg="#059669",
            fg="#FFFFFF",
            font=("Microsoft YaHei UI", 8, "bold"),
            padx=5,
            pady=1,
        ).pack(side=tk.LEFT, padx=(8, 4))
        tk.Label(
            title_wrap,
            text=" GPL-3.0 ",
            bg="#F8FAFC",
            fg="#111827",
            font=("Microsoft YaHei UI", 8, "bold"),
            padx=5,
            pady=1,
        ).pack(side=tk.LEFT)

        hdr_btns = ttk.Frame(hdr_top, style="Bg.TFrame")
        hdr_btns.pack(side=tk.RIGHT)
        tk.Button(
            hdr_btns,
            text="使用指南",
            command=self._show_guide_dialog,
            bg="#233438",
            fg="#E2E8F0",
            relief=tk.FLAT,
            padx=9,
            pady=3,
        ).pack(side=tk.LEFT, padx=(0, 6))
        tk.Button(
            hdr_btns,
            text="GitHub",
            command=lambda: webbrowser.open(GITHUB_REPO_URL),
            bg="#233438",
            fg="#6EE7B7",
            relief=tk.FLAT,
            padx=9,
            pady=3,
        ).pack(side=tk.LEFT, padx=(0, 6))
        tk.Button(
            hdr_btns,
            text="隐藏到托盘",
            command=self.hide_to_tray,
            bg="#1C2A2E",
            fg="#CBD5E1",
            relief=tk.FLAT,
            padx=9,
            pady=3,
        ).pack(side=tk.LEFT)

        ttk.Label(
            hdr,
            text="局域网硬件签名手机指纹解锁 · Windows 密码仅以 DPAPI 加密存本地，绝不上传云端",
            style="Sub.TLabel",
        ).pack(anchor=tk.W, pady=(4, 0))

        # 1. System & Safety card
        sys_card = ttk.Frame(main, style="Card.TFrame", padding=12)
        sys_card.pack(fill=tk.X, pady=(0, 10))
        ttk.Label(sys_card, text="1. 系统状态与安全开关", style="CardTitle.TLabel").pack(anchor=tk.W, pady=(0, 6))

        self._hello_status_lbl = ttk.Label(sys_card, text="检查中...", style="CardText.TLabel", wraplength=540)
        self._hello_row = ttk.Frame(sys_card, style="Card.TFrame")
        self._hello_row.pack(fill=tk.X, pady=2)
        self._hello_status_lbl.pack(in_=self._hello_row, side=tk.LEFT, fill=tk.X, expand=True)
        tk.Button(
            self._hello_row,
            text="打开系统登录选项",
            command=self._open_signin_options,
            bg="#233438",
            fg="#F8FAFC",
            relief=tk.FLAT,
            padx=10,
            pady=3,
        ).pack(side=tk.RIGHT)

        self._cp_row = ttk.Frame(sys_card, style="Card.TFrame")
        self._cp_row.pack(fill=tk.X, pady=(6, 2))
        self._cp_status_lbl = ttk.Label(self._cp_row, text="锁屏插件状态检查中...", style="CardText.TLabel")
        self._cp_status_lbl.pack(side=tk.LEFT, fill=tk.X, expand=True)
        tk.Button(
            self._cp_row,
            text="卸载锁屏插件(管理员)",
            command=self._uninstall_cp,
            bg="#7F1D1D",
            fg="#FECACA",
            relief=tk.FLAT,
            padx=8,
            pady=3,
        ).pack(side=tk.RIGHT, padx=(6, 0))
        tk.Button(
            self._cp_row,
            text="安装锁屏插件(管理员)",
            command=self._install_cp,
            bg="#059669",
            fg="#FFFFFF",
            relief=tk.FLAT,
            padx=8,
            pady=3,
        ).pack(side=tk.RIGHT)

        autostart_row = ttk.Frame(sys_card, style="Card.TFrame")
        autostart_row.pack(fill=tk.X, pady=(8, 0))
        self._autostart_chk = tk.Checkbutton(
            autostart_row,
            text="开机自动启动 BioUnlock PC（初次测试期建议关闭：如无法解锁，重启电脑即自动恢复原生 PIN 登录）",
            variable=self._autostart_var,
            command=self._toggle_autostart,
            bg="#162225",
            fg="#FDE68A",
            selectcolor="#0E171A",
            activebackground="#162225",
            activeforeground="#FDE68A",
            font=("Microsoft YaHei UI", 9, "bold"),
            wraplength=690,
            justify=tk.LEFT,
        )
        self._autostart_chk.pack(anchor=tk.W)

        # 2. Windows Credentials card
        cred_card = ttk.Frame(main, style="Card.TFrame", padding=12)
        cred_card.pack(fill=tk.X, pady=(0, 10))
        ttk.Label(cred_card, text="2. Windows 账户凭据（供锁屏放行）", style="CardTitle.TLabel").pack(anchor=tk.W, pady=(0, 6))

        self._pwd_status_lbl = ttk.Label(cred_card, text="", style="CardText.TLabel")
        self._pwd_status_lbl.pack(anchor=tk.W, pady=(0, 6))

        pwd_row = ttk.Frame(cred_card, style="Card.TFrame")
        pwd_row.pack(fill=tk.X, pady=2)
        ttk.Label(pwd_row, text="微软账户 / Windows 密码（非 PIN）:", style="CardText.TLabel").pack(side=tk.LEFT)
        tk.Entry(
            pwd_row,
            textvariable=self._password_var,
            show="*",
            bg="#0E171A",
            fg="#F8FAFC",
            insertbackground="#F8FAFC",
            relief=tk.FLAT,
            width=26,
        ).pack(side=tk.LEFT, padx=8, ipady=3)
        tk.Button(
            pwd_row,
            text="DPAPI 加密保存",
            command=self._save_password,
            bg="#059669",
            fg="#FFFFFF",
            relief=tk.FLAT,
            padx=10,
            pady=3,
        ).pack(side=tk.LEFT, padx=(0, 6))
        tk.Button(
            pwd_row,
            text="清除密码",
            command=self._clear_password,
            bg="#233438",
            fg="#F8FAFC",
            relief=tk.FLAT,
            padx=8,
            pady=3,
        ).pack(side=tk.LEFT)

        opt_row = ttk.Frame(cred_card, style="Card.TFrame")
        opt_row.pack(fill=tk.X, pady=(6, 0))
        ttk.Label(opt_row, text="可选自定义域/用户名（留空自动读取锁屏用户）:", style="CardMuted.TLabel").pack(side=tk.LEFT)
        tk.Entry(
            opt_row,
            textvariable=self._domain_var,
            bg="#0E171A",
            fg="#CBD5E1",
            insertbackground="#F8FAFC",
            relief=tk.FLAT,
            width=16,
        ).pack(side=tk.LEFT, padx=(8, 4), ipady=2)
        ttk.Label(opt_row, text="\\", style="CardMuted.TLabel").pack(side=tk.LEFT)
        tk.Entry(
            opt_row,
            textvariable=self._user_var,
            bg="#0E171A",
            fg="#CBD5E1",
            insertbackground="#F8FAFC",
            relief=tk.FLAT,
            width=22,
        ).pack(side=tk.LEFT, padx=(4, 0), ipady=2)

        # 3. Pairing & Devices card
        pair_card = ttk.Frame(main, style="Card.TFrame", padding=12)
        pair_card.pack(fill=tk.X, pady=(0, 10))
        ttk.Label(pair_card, text="3. 局域网连接与手机配对", style="CardTitle.TLabel").pack(anchor=tk.W, pady=(0, 6))

        self._net_lbl = ttk.Label(pair_card, text="", style="CardText.TLabel")
        self._net_lbl.pack(anchor=tk.W, pady=(0, 6))

        pair_ctrl = ttk.Frame(pair_card, style="Card.TFrame")
        pair_ctrl.pack(fill=tk.X, pady=2)
        tk.Button(
            pair_ctrl,
            text="生成 6 位配对码",
            command=self._generate_pairing_code,
            bg="#059669",
            fg="#FFFFFF",
            relief=tk.FLAT,
            padx=12,
            pady=5,
            font=("Microsoft YaHei UI", 9, "bold"),
        ).pack(side=tk.LEFT)
        self._pair_code_lbl = tk.Label(
            pair_ctrl,
            text="未开启配对",
            bg="#162225",
            fg="#34D399",
            font=("Consolas", 14, "bold"),
            padx=12,
        )
        self._pair_code_lbl.pack(side=tk.LEFT)
        tk.Button(
            pair_ctrl,
            text="测试立即锁屏",
            command=self._test_lock,
            bg="#D97706",
            fg="#FFFFFF",
            relief=tk.FLAT,
            padx=10,
            pady=5,
        ).pack(side=tk.RIGHT)

        dev_hdr = ttk.Frame(pair_card, style="Card.TFrame")
        dev_hdr.pack(fill=tk.X, pady=(8, 2))
        ttk.Label(dev_hdr, text="已配对手机:", style="CardMuted.TLabel").pack(side=tk.LEFT)
        tk.Button(
            dev_hdr,
            text="取消选中设备配对",
            command=self._remove_selected_device,
            bg="#233438",
            fg="#F8FAFC",
            relief=tk.FLAT,
            padx=8,
            pady=2,
        ).pack(side=tk.RIGHT)

        self._device_list = tk.Listbox(
            pair_card,
            height=3,
            bg="#0E171A",
            fg="#E2E8F0",
            selectbackground="#064E3B",
            relief=tk.FLAT,
            font=("Microsoft YaHei UI", 9),
        )
        self._device_list.pack(fill=tk.X, pady=(2, 0))

        # 4. Log card
        log_card = ttk.Frame(main, style="Card.TFrame", padding=12)
        log_card.pack(fill=tk.BOTH, expand=True)
        log_hdr = ttk.Frame(log_card, style="Card.TFrame")
        log_hdr.pack(fill=tk.X, pady=(0, 4))
        ttk.Label(log_hdr, text="运行日志", style="CardTitle.TLabel").pack(side=tk.LEFT)
        tk.Button(
            log_hdr,
            text="刷新状态",
            command=self._refresh_status,
            bg="#233438",
            fg="#F8FAFC",
            relief=tk.FLAT,
            padx=8,
            pady=2,
        ).pack(side=tk.RIGHT)

        self._log_text = scrolledtext.ScrolledText(
            log_card,
            height=8,
            bg="#0E171A",
            fg="#CBD5E1",
            relief=tk.FLAT,
            font=("Consolas", 9),
            state=tk.DISABLED,
        )
        self._log_text.pack(fill=tk.BOTH, expand=True)

    def _show_guide_dialog(self) -> None:
        if self._guide_win is not None and self._guide_win.winfo_exists():
            self._guide_win.lift()
            self._guide_win.focus_force()
            return

        win = tk.Toplevel(self.root)
        self._guide_win = win
        win.title("BioUnlock PC 使用指南")
        win.geometry("620x520")
        win.configure(bg="#0B1114")
        win.transient(self.root)
        if self._icon_path is not None:
            try:
                win.iconbitmap(str(self._icon_path))
            except Exception:
                pass

        frame = ttk.Frame(win, style="Card.TFrame", padding=16)
        frame.pack(fill=tk.BOTH, expand=True, padx=14, pady=14)
        ttk.Label(frame, text="BioUnlock PC 快速使用指南", style="CardTitle.TLabel").pack(anchor=tk.W, pady=(0, 8))

        guide_box = scrolledtext.ScrolledText(
            frame,
            wrap=tk.WORD,
            bg="#0E171A",
            fg="#E2E8F0",
            relief=tk.FLAT,
            font=("Microsoft YaHei UI", 10),
            padx=12,
            pady=10,
        )
        guide_box.pack(fill=tk.BOTH, expand=True)
        guide_text = (
            "1. 电脑端软件与锁屏插件的关系\n"
            "• BioUnlockPC.exe 是后台服务与控制面板；BioUnlockCP.dll 是 Windows 原生锁屏插件。\n"
            "• 两者需配合工作：点击主界面「安装锁屏插件(管理员)」即可自动注册 BioUnlockCP.dll 并放行防火墙端口（47891/TCP、47892/UDP）。\n\n"
            "2. 初次配置步骤\n"
            "• 关闭 Windows「登录选项」中的「仅允许对此设备上的 Microsoft 账户使用 Windows Hello 登录」。\n"
            "• 在第 2 栏输入您的微软账户 / Windows 登录密码（注意不是 PIN 码），密码仅以 Windows DPAPI 加密存放在本机配置中。\n"
            "• 手机与电脑连接同一 Wi-Fi 后，点击「生成 6 位配对码」，在手机 App 扫描完成绑定。\n\n"
            "3. 日常使用与安全兜底\n"
            "• 点击窗口右上角关闭 (×) 会自动隐藏到系统托盘后台待命，双击托盘图标可重新打开。\n"
            "• 电脑 DHCP 换 IP 或开启 Wi-Fi 随机 MAC 均不影响已配对设备，手机端会自动重搜定位。\n"
            "• 若遇到无法解锁，锁屏界面始终保留 Windows 原生 PIN；重启电脑后如未开自启则插件自动休眠。\n"
        )
        guide_box.insert("1.0", guide_text)
        guide_box.configure(state=tk.DISABLED)

        btn_row = ttk.Frame(frame, style="Card.TFrame")
        btn_row.pack(fill=tk.X, pady=(10, 0))
        tk.Button(
            btn_row,
            text="访问 GitHub 仓库",
            command=lambda: webbrowser.open(GITHUB_REPO_URL),
            bg="#233438",
            fg="#6EE7B7",
            relief=tk.FLAT,
            padx=10,
            pady=4,
        ).pack(side=tk.LEFT)
        tk.Button(
            btn_row,
            text="关闭",
            command=win.destroy,
            bg="#059669",
            fg="#FFFFFF",
            relief=tk.FLAT,
            padx=16,
            pady=4,
        ).pack(side=tk.RIGHT)

    def _log_threadsafe(self, msg: str) -> None:
        stamp = time.strftime("%H:%M:%S")
        line = f"[{stamp}] {msg}\n"

        def append() -> None:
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
        hello_only = get_passwordless_only_enabled()
        if hello_only:
            self._hello_status_lbl.configure(
                text="⚠ 检测到系统开启了「仅允许对此设备上的 Microsoft 账户使用 Windows Hello 登录」，请点击右侧关闭它，否则锁屏无法放行！",
                style="Warn.TLabel",
            )
        else:
            self._hello_status_lbl.configure(
                text="✔ 系统「仅允许 Windows Hello 登录」已关闭，兼容密码凭据解锁",
                style="Ok.TLabel",
            )

        cp_ok = is_cp_registered()
        dll_built = find_cp_dll() is not None
        if cp_ok:
            pipe_state = "锁屏界面已连接" if self.pipe_server.is_locked else "等待锁屏"
            self._cp_status_lbl.configure(
                text=f"✔ 锁屏插件 BioUnlockCP.dll 已注册安装 ({pipe_state})",
                style="Ok.TLabel",
            )
        elif dll_built:
            self._cp_status_lbl.configure(
                text="⚠ 锁屏插件尚未安装到 System32，请点击右侧「安装锁屏插件」",
                style="Warn.TLabel",
            )
        else:
            self._cp_status_lbl.configure(
                text="⚠ 未找到 BioUnlockCP.dll（请将其放在程序同目录或先运行 build_cp.ps1 编译）",
                style="Warn.TLabel",
            )

        has_pwd = bool(self.config_store.config.dpapi_password_b64)
        if has_pwd:
            self._pwd_status_lbl.configure(text="✔ Windows 密码已通过本机 DPAPI 加密保存", style="Ok.TLabel")
        else:
            self._pwd_status_lbl.configure(text="⚠ 尚未保存 Windows 账户密码（请在下方输入您的微软账户密码）", style="Warn.TLabel")

        ips = get_lan_ipv4_addresses()
        ip_str = ", ".join(ips) if ips else "未检测到局域网 IP"
        self._net_lbl.configure(
            text=f"本机局域网地址: {ip_str}   |   HTTP 端口: {self.lan_server.actual_http_port}   |   电脑名: {self.config_store.config.pc_name}"
        )

        self._device_list.delete(0, tk.END)
        self._displayed_device_ids: list[str] = []
        for dev in self.config_store.list_devices():
            self._displayed_device_ids.append(dev.deviceId)
            self._device_list.insert(tk.END, f"{dev.deviceName}   (ID: {dev.deviceId[:12]}...  配对时间: {dev.pairedAt[:19]})")

    def _tick_pairing_timer(self) -> None:
        code, rem = self.pairing_manager.get_active()
        if code:
            self._pair_code_lbl.configure(text=f"{code}  ({rem}s 有效)", fg="#34D399")
        else:
            self._pair_code_lbl.configure(text="未开启配对", fg="#94A3B8")
        self.root.after(1000, self._tick_pairing_timer)

    def _toggle_autostart(self) -> None:
        want = bool(self._autostart_var.get())
        try:
            script_arg = None if getattr(sys, "frozen", False) else Path(__file__).resolve()
            set_autostart_enabled(want, script_arg)
            self._log_threadsafe(f"已{'开启' if want else '关闭'}开机自动启动")
        except Exception as exc:
            self._autostart_var.set(get_autostart_enabled())
            messagebox.showerror("设置失败", f"修改开机自启注册表失败: {exc}")

    def _open_signin_options(self) -> None:
        try:
            open_windows_signin_settings()
        except Exception as exc:
            messagebox.showerror("打开失败", f"无法打开 Windows 登录选项: {exc}")

    def _install_cp(self) -> None:
        if find_cp_dll() is None:
            messagebox.showwarning(
                "未找到 DLL",
                f"未在 {get_app_dir()} 或 output 目录中找到 BioUnlockCP.dll。\n"
                "请确保便携包内的 BioUnlockCP.dll 与本程序位于同一目录，或先运行 scripts\\build_cp.ps1 编译。",
            )
            return
        script_path = find_script("install_cp.ps1")
        if script_path is None:
            messagebox.showerror("未找到脚本", "缺少 install_cp.ps1 安装脚本，请确认发行包文件完整。")
            return
        ok = run_elevated_powershell(script_path)
        if ok:
            self._log_threadsafe("已请求管理员权限运行 install_cp.ps1，完成后请点击刷新状态。")
            self.root.after(2500, self._refresh_status)

    def _uninstall_cp(self) -> None:
        script_path = find_script("uninstall_cp.ps1")
        if script_path is None:
            messagebox.showerror("未找到脚本", "缺少 uninstall_cp.ps1 卸载脚本，请确认发行包文件完整。")
            return
        ok = run_elevated_powershell(script_path)
        if ok:
            self._log_threadsafe("已请求管理员权限运行 uninstall_cp.ps1，完成后请点击刷新状态。")
            self.root.after(2500, self._refresh_status)

    def _save_password(self) -> None:
        pwd = self._password_var.get()
        if not pwd:
            messagebox.showwarning("提示", "请输入您的 Windows 登录密码（注意不是 4/6 位 PIN 码）。")
            return
        try:
            enc = dpapi_encrypt(pwd)
            self.config_store.set_credentials(enc, self._domain_var.get(), self._user_var.get())
            self._password_var.set("")
            self._log_threadsafe("Windows 密码已使用 DPAPI 加密保存到本地配置。")
            self._refresh_status()
        except Exception as exc:
            messagebox.showerror("保存失败", f"DPAPI 加密失败: {exc}")

    def _clear_password(self) -> None:
        self.config_store.clear_password()
        self._password_var.set("")
        self._log_threadsafe("已清除本地保存的密码。")
        self._refresh_status()

    def _generate_pairing_code(self) -> None:
        code, ttl = self.pairing_manager.start_pairing()
        self._log_threadsafe(f"已生成 6 位配对码: {code} (有效期 {int(ttl)} 秒)")
        self._pair_code_lbl.configure(text=f"{code}  ({int(ttl)}s 有效)", fg="#34D399")

    def _remove_selected_device(self) -> None:
        sel = self._device_list.curselection()
        if not sel:
            return
        idx = sel[0]
        if idx < len(self._displayed_device_ids):
            dev_id = self._displayed_device_ids[idx]
            if self.config_store.remove_device(dev_id):
                self._log_threadsafe(f"已取消设备配对: {dev_id}")
                self._refresh_status()

    def _test_lock(self) -> None:
        if not is_cp_registered():
            if not messagebox.askyesno(
                "锁屏插件尚未安装",
                "检测到 BioUnlockCP.dll 尚未安装。锁屏后本次需要您手动输入 PIN 解锁。\n是否仍要立即测试锁屏？",
            ):
                return
        elif not self.config_store.config.dpapi_password_b64:
            if not messagebox.askyesno(
                "尚未保存密码",
                "您还没有保存 Windows 登录密码，手机将无法完成自动解锁（可用 PIN 兜底）。\n确定立即锁屏吗？",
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
    secret = "BioUnlockSelfCheck#2026"
    if dpapi_decrypt(dpapi_encrypt(secret)) != secret:
        print("SELF_CHECK_FAIL: DPAPI round-trip mismatch", file=sys.stderr)
        return 3
    if is_valid_ecdsa_p256_public_key("not-valid-key"):
        print("SELF_CHECK_FAIL: key validator false positive", file=sys.stderr)
        return 4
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
    parser.add_argument("--minimized", action="store_true", help="启动时最小化到系统托盘")
    parser.add_argument("--self-check", action="store_true", help="运行打包自检后立即退出")
    args = parser.parse_args()

    if args.self_check:
        raise SystemExit(_run_self_check())

    mutex_handle, already_running = _acquire_single_instance_mutex()
    if already_running:
        if mutex_handle:
            ctypes.windll.kernel32.CloseHandle(mutex_handle)
        ctypes.windll.user32.MessageBoxW(
            0,
            "BioUnlock PC 已在后台运行，请点击任务栏右下角系统托盘图标打开窗口。",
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
