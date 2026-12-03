from __future__ import annotations

import ctypes
import ipaddress
import os
import socket
import sys
import winreg
from pathlib import Path

import win32api
import win32con
import win32security

from .config import CP_CLSID

RUN_KEY_PATH = r"Software\Microsoft\Windows\CurrentVersion\Run"
RUN_VALUE_NAME = "BioUnlockPC"
PASSWORDLESS_KEY_PATH = r"SOFTWARE\Microsoft\Windows NT\CurrentVersion\PasswordLess\Device"
CP_REG_PATH = rf"SOFTWARE\Microsoft\Windows\CurrentVersion\Authentication\Credential Providers\{CP_CLSID}"
CP_DLL_SYSTEM32 = Path(os.environ.get("SystemRoot", r"C:\Windows")) / "System32" / "BioUnlockCP.dll"


def get_current_user_sid() -> str:
    token = win32security.OpenProcessToken(
        win32api.GetCurrentProcess(),
        win32con.TOKEN_QUERY,
    )
    try:
        user_sid, _attrs = win32security.GetTokenInformation(token, win32security.TokenUser)
        return win32security.ConvertSidToStringSid(user_sid)
    finally:
        win32api.CloseHandle(token)


def get_current_username_display() -> str:
    try:
        # NameSamCompatible (2) or NameUserPrincipal (8)
        return win32api.GetUserNameEx(win32con.NameSamCompatible)
    except Exception:
        return os.environ.get("USERNAME", "")


def get_lan_ipv4_addresses() -> list[str]:
    ips: list[str] = []
    seen: set[str] = set()
    try:
        # Prefer active non-virtual interfaces first via socket route probe
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        try:
            sock.connect(("8.8.8.8", 80))
            primary = sock.getsockname()[0]
            if primary and not primary.startswith("127.") and not primary.startswith("169.254."):
                ips.append(primary)
                seen.add(primary)
        except OSError:
            pass
        finally:
            sock.close()
    except Exception:
        pass

    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            ip = str(info[4][0])
            if ip in seen:
                continue
            try:
                ip_obj = ipaddress.ip_address(ip)
                if not ip_obj.is_loopback and not ip_obj.is_link_local:
                    ips.append(ip)
                    seen.add(ip)
            except ValueError:
                continue
    except OSError:
        pass
    return ips


def get_passwordless_only_enabled() -> bool:
    try:
        with winreg.OpenKey(winreg.HKEY_LOCAL_MACHINE, PASSWORDLESS_KEY_PATH, 0, winreg.KEY_READ | winreg.KEY_WOW64_64KEY) as key:
            val, _ = winreg.QueryValueEx(key, "DevicePasswordLessBuildVersion")
            return int(val) > 0
    except FileNotFoundError:
        return False
    except Exception:
        return False


def is_cp_registered() -> bool:
    dll_exists = CP_DLL_SYSTEM32.exists()
    reg_exists = False
    try:
        with winreg.OpenKey(winreg.HKEY_LOCAL_MACHINE, CP_REG_PATH, 0, winreg.KEY_READ | winreg.KEY_WOW64_64KEY):
            reg_exists = True
    except OSError:
        reg_exists = False
    return dll_exists and reg_exists


def get_autostart_enabled(value_name: str = RUN_VALUE_NAME) -> bool:
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY_PATH, 0, winreg.KEY_READ) as key:
            val, _ = winreg.QueryValueEx(key, value_name)
            return bool(str(val).strip())
    except FileNotFoundError:
        return False
    except OSError:
        return False


def set_autostart_enabled(
    enabled: bool,
    script_path: Path | None = None,
    value_name: str = RUN_VALUE_NAME,
) -> None:
    if enabled:
        if getattr(sys, "frozen", False) and script_path is None:
            cmd = f'"{Path(sys.executable).resolve()}" --minimized'
        else:
            target = script_path or (Path(__file__).resolve().parent / "main.py")
            py_dir = Path(sys.executable).resolve().parent
            pythonw = py_dir / "pythonw.exe"
            exe = pythonw if pythonw.exists() else Path(sys.executable).resolve()
            cmd = f'"{exe}" "{target}" --minimized'
        with winreg.CreateKeyEx(winreg.HKEY_CURRENT_USER, RUN_KEY_PATH, 0, winreg.KEY_SET_VALUE) as key:
            winreg.SetValueEx(key, value_name, 0, winreg.REG_SZ, cmd)
    else:
        try:
            with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY_PATH, 0, winreg.KEY_SET_VALUE) as key:
                winreg.DeleteValue(key, value_name)
        except FileNotFoundError:
            pass


def lock_workstation() -> bool:
    return bool(ctypes.windll.user32.LockWorkStation())


def open_windows_signin_settings() -> None:
    os.startfile("ms-settings:signinoptions")  # type: ignore[attr-defined]


def is_windows_dark_mode() -> bool:
    try:
        with winreg.OpenKey(
            winreg.HKEY_CURRENT_USER,
            r"Software\Microsoft\Windows\CurrentVersion\Themes\Personalize",
            0,
            winreg.KEY_READ,
        ) as key:
            val, _ = winreg.QueryValueEx(key, "AppsUseLightTheme")
            return int(val) == 0
    except Exception:
        return False


def is_windows_chinese_locale() -> bool:
    try:
        lang_id = ctypes.windll.kernel32.GetUserDefaultUILanguage()
        return (int(lang_id) & 0x3FF) == 0x04
    except Exception:
        return True


def apply_window_titlebar_theme(hwnd: int, is_dark: bool, bg_hex: str) -> None:
    if not hwnd:
        return
    try:
        dark_val = ctypes.c_int(1 if is_dark else 0)
        ctypes.windll.dwmapi.DwmSetWindowAttribute(
            hwnd,
            20,  # DWMWA_USE_IMMERSIVE_DARK_MODE
            ctypes.byref(dark_val),
            ctypes.sizeof(dark_val),
        )
        hex_clean = bg_hex.lstrip("#")
        if len(hex_clean) == 6:
            r = int(hex_clean[0:2], 16)
            g = int(hex_clean[2:4], 16)
            b = int(hex_clean[4:6], 16)
            colorref = ctypes.c_int((b << 16) | (g << 8) | r)
            ctypes.windll.dwmapi.DwmSetWindowAttribute(
                hwnd,
                35,  # DWMWA_CAPTION_COLOR
                ctypes.byref(colorref),
                ctypes.sizeof(colorref),
            )
    except Exception:
        pass


def run_elevated_powershell(ps_script_path: Path) -> bool:
    params = f'-NoProfile -ExecutionPolicy Bypass -File "{ps_script_path}"'
    res = ctypes.windll.shell32.ShellExecuteW(
        None,
        "runas",
        "powershell.exe",
        params,
        str(ps_script_path.parent),
        1,
    )
    return int(res) > 32
