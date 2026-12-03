from __future__ import annotations

import threading
from pathlib import Path
from typing import Callable

import win32api
import win32con
import win32gui

WM_TRAYICON = win32con.WM_USER + 20
CMD_SHOW = 1001
CMD_LOCK = 1002
CMD_EXIT = 1003


class TrayIcon:
    """Lightweight Windows system tray icon implemented directly via win32gui."""

    def __init__(
        self,
        tooltip: str,
        on_show: Callable[[], None],
        on_lock: Callable[[], None],
        on_exit: Callable[[], None],
        icon_path: Path | None = None,
        show_label: str = "显示主窗口",
        lock_label: str = "立即锁屏电脑",
        exit_label: str = "退出 BioUnlock",
    ) -> None:
        self.tooltip = tooltip
        self._on_show = on_show
        self._on_lock = on_lock
        self._on_exit = on_exit
        self._icon_path = icon_path
        self._show_label = show_label
        self._lock_label = lock_label
        self._exit_label = exit_label
        self._hwnd = 0
        self._thread: threading.Thread | None = None
        self._ready = threading.Event()
        self._class_name = "BioUnlockTrayWindowClass"
        self._icon = None

    def update_labels(self, tooltip: str, show_label: str, lock_label: str, exit_label: str) -> None:
        self.tooltip = tooltip
        self._show_label = show_label
        self._lock_label = lock_label
        self._exit_label = exit_label
        if self._hwnd and self._icon:
            try:
                nid = (
                    self._hwnd,
                    1,
                    win32gui.NIF_TIP,
                    WM_TRAYICON,
                    self._icon,
                    self.tooltip[:127],
                )
                win32gui.Shell_NotifyIcon(win32gui.NIM_MODIFY, nid)
            except Exception:
                pass

    def start(self) -> None:
        if self._thread and self._thread.is_alive():
            return
        self._ready.clear()
        self._thread = threading.Thread(target=self._run, name="BioUnlockTray", daemon=True)
        self._thread.start()
        self._ready.wait(timeout=2.0)

    def stop(self) -> None:
        if self._hwnd:
            try:
                win32gui.PostMessage(self._hwnd, win32con.WM_CLOSE, 0, 0)
            except Exception:
                pass
        if self._thread and self._thread.is_alive():
            self._thread.join(timeout=1.5)

    def _run(self) -> None:
        hinst = win32api.GetModuleHandle(None)
        wc = win32gui.WNDCLASS()
        wc.hInstance = hinst
        wc.lpszClassName = self._class_name
        wc.lpfnWndProc = {
            win32con.WM_DESTROY: self._on_destroy,
            win32con.WM_COMMAND: self._on_command,
            WM_TRAYICON: self._on_tray_msg,
        }
        try:
            class_atom = win32gui.RegisterClass(wc)
        except win32gui.error:
            class_atom = self._class_name

        self._hwnd = win32gui.CreateWindow(
            class_atom,
            "BioUnlockTray",
            0,
            0,
            0,
            win32con.CW_USEDEFAULT,
            win32con.CW_USEDEFAULT,
            0,
            0,
            hinst,
            None,
        )

        self._icon = None
        if self._icon_path and self._icon_path.exists():
            try:
                self._icon = win32gui.LoadImage(
                    0,
                    str(self._icon_path),
                    win32con.IMAGE_ICON,
                    0,
                    0,
                    win32con.LR_LOADFROMFILE | win32con.LR_DEFAULTSIZE,
                )
            except Exception:
                self._icon = None

        if not self._icon:
            try:
                self._icon = win32gui.LoadIcon(0, win32con.IDI_SHIELD)
            except Exception:
                self._icon = win32gui.LoadIcon(0, win32con.IDI_APPLICATION)

        nid = (
            self._hwnd,
            1,
            win32gui.NIF_ICON | win32gui.NIF_MESSAGE | win32gui.NIF_TIP,
            WM_TRAYICON,
            self._icon,
            self.tooltip[:127],
        )
        win32gui.Shell_NotifyIcon(win32gui.NIM_ADD, nid)
        self._ready.set()
        win32gui.PumpMessages()

    def _on_destroy(self, hwnd: int, msg: int, wparam: int, lparam: int) -> int:
        try:
            win32gui.Shell_NotifyIcon(win32gui.NIM_DELETE, (hwnd, 1))
        except Exception:
            pass
        win32gui.PostQuitMessage(0)
        return 0

    def _on_tray_msg(self, hwnd: int, msg: int, wparam: int, lparam: int) -> int:
        if lparam == win32con.WM_LBUTTONDBLCLK or lparam == win32con.WM_LBUTTONUP:
            self._on_show()
        elif lparam == win32con.WM_RBUTTONUP:
            menu = win32gui.CreatePopupMenu()
            win32gui.AppendMenu(menu, win32con.MF_STRING, CMD_SHOW, self._show_label)
            win32gui.AppendMenu(menu, win32con.MF_STRING, CMD_LOCK, self._lock_label)
            win32gui.AppendMenu(menu, win32con.MF_SEPARATOR, 0, "")
            win32gui.AppendMenu(menu, win32con.MF_STRING, CMD_EXIT, self._exit_label)
            pos = win32gui.GetCursorPos()
            win32gui.SetForegroundWindow(hwnd)
            win32gui.TrackPopupMenu(
                menu,
                win32con.TPM_LEFTALIGN,
                pos[0],
                pos[1],
                0,
                hwnd,
                None,
            )
            win32gui.PostMessage(hwnd, win32con.WM_NULL, 0, 0)
        return 0

    def _on_command(self, hwnd: int, msg: int, wparam: int, lparam: int) -> int:
        cmd_id = win32api.LOWORD(wparam)
        if cmd_id == CMD_SHOW:
            self._on_show()
        elif cmd_id == CMD_LOCK:
            self._on_lock()
        elif cmd_id == CMD_EXIT:
            self._on_exit()
        return 0
