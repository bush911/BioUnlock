from __future__ import annotations

import base64
import threading
import time
from dataclasses import dataclass
from typing import Callable

import pywintypes
import win32api
import win32con
import win32event
import win32file
import win32pipe
import win32security
import winerror

from .config import PIPE_NAME


PIPE_SDDL = "D:(A;;GA;;;SY)(A;;GA;;;OW)"


def _b64_encode(text: str) -> str:
    if not text:
        return "-"
    return base64.b64encode(text.encode("utf-8")).decode("ascii")


def _b64_decode(b64: str) -> str:
    if not b64 or b64 == "-":
        return ""
    return base64.b64decode(b64.encode("ascii")).decode("utf-8", errors="replace")


def format_ntstatus_message(status_val: int, substatus_val: int) -> str:
    code = status_val & 0xFFFFFFFF
    sub = substatus_val & 0xFFFFFFFF
    mapping = {
        0x00000000: "解锁成功",
        0xC000006D: "登录失败：请核对保存的 Windows 密码，并检查系统设置中已关闭“仅允许 Windows Hello 登录”",
        0xC000006A: "密码错误：电脑端保存的 Windows 账户密码与系统不匹配",
        0xC0000064: "未找到匹配的 Windows 用户账户",
        0xC0000072: "账户已被禁用",
        0xC0000234: "失败次数过多导致账户暂时锁定，请先使用 PIN 解锁",
        0xC000000D: "传递的凭据参数无效",
    }
    if code == 0xC000006D and sub in mapping:
        return mapping[sub]
    return mapping.get(code, f"Windows 登录返回错误状态 0x{code:08X} (sub=0x{sub:08X})")


@dataclass
class UnlockResult:
    ok: bool
    code: str
    message: str


@dataclass
class PipeClientInfo:
    key: int
    handle: object
    write_lock: threading.Lock
    sid: str = ""
    qualified_user: str = ""
    scenario: str = ""
    ready: bool = False
    connected_at: float = 0.0
    disconnected_event: threading.Event | None = None


class BioUnlockPipeServer:
    def __init__(
        self,
        pipe_name: str = PIPE_NAME,
        on_log: Callable[[str], None] | None = None,
        on_state_change: Callable[[], None] | None = None,
    ) -> None:
        self.pipe_name = pipe_name
        self._on_log = on_log
        self._on_state_change = on_state_change

        self._lock = threading.RLock()
        self._clients: dict[int, PipeClientInfo] = {}
        self._stop_event = win32event.CreateEvent(None, True, False, None)
        self._listening_ready = threading.Event()
        self._accept_thread: threading.Thread | None = None
        self._running = False

        self._pending_unlock_event = threading.Event()
        self._pending_unlock_result: tuple[int, int] | None = None

        self._sa = self._build_security_attributes()

    @staticmethod
    def _build_security_attributes() -> win32security.SECURITY_ATTRIBUTES:
        sd = win32security.ConvertStringSecurityDescriptorToSecurityDescriptor(
            PIPE_SDDL,
            win32security.SDDL_REVISION_1,
        )
        sa = win32security.SECURITY_ATTRIBUTES()
        sa.SECURITY_DESCRIPTOR = sd
        sa.bInheritHandle = False
        return sa

    def _log(self, msg: str) -> None:
        if self._on_log:
            try:
                self._on_log(msg)
            except Exception:
                pass

    def _notify_state(self) -> None:
        if self._on_state_change:
            try:
                self._on_state_change()
            except Exception:
                pass

    def _create_pipe_instance(self):
        return win32pipe.CreateNamedPipe(
            self.pipe_name,
            win32pipe.PIPE_ACCESS_DUPLEX | win32file.FILE_FLAG_OVERLAPPED,
            win32pipe.PIPE_TYPE_BYTE | win32pipe.PIPE_READMODE_BYTE | win32pipe.PIPE_WAIT,
            win32pipe.PIPE_UNLIMITED_INSTANCES,
            16384,
            16384,
            0,
            self._sa,
        )

    def start(self) -> None:
        with self._lock:
            if self._running:
                return
            win32event.ResetEvent(self._stop_event)
            self._listening_ready.clear()
            self._running = True
            first_pipe = self._create_pipe_instance()
            self._accept_thread = threading.Thread(
                target=self._accept_loop,
                args=(first_pipe,),
                name="BioUnlockPipeAccept",
                daemon=True,
            )
            self._accept_thread.start()
        self._listening_ready.wait(timeout=2.0)
        self._log(f"命名管道服务已启动: {self.pipe_name}")

    def stop(self) -> None:
        with self._lock:
            if not self._running:
                return
            self._running = False
            win32event.SetEvent(self._stop_event)
            thread = self._accept_thread
            self._accept_thread = None

        if thread and thread.is_alive():
            thread.join(timeout=2.0)

        with self._lock:
            clients = list(self._clients.values())
            self._clients.clear()
        for c in clients:
            try:
                win32api.CloseHandle(c.handle)
            except Exception:
                pass
        self._notify_state()
        self._log("命名管道服务已停止")

    def _accept_loop(self, current_pipe) -> None:
        ov = pywintypes.OVERLAPPED()
        ov.hEvent = win32event.CreateEvent(None, True, False, None)
        try:
            while self._running:
                win32event.ResetEvent(ov.hEvent)
                connected = False
                pending = False
                try:
                    rc = win32pipe.ConnectNamedPipe(current_pipe, ov)
                    if rc in (0, winerror.ERROR_PIPE_CONNECTED):
                        connected = True
                    elif rc == winerror.ERROR_IO_PENDING:
                        pending = True
                    else:
                        self._log(f"ConnectNamedPipe 返回未知状态: {rc}")
                except pywintypes.error as exc:
                    if exc.winerror == winerror.ERROR_PIPE_CONNECTED:
                        connected = True
                    elif exc.winerror == winerror.ERROR_IO_PENDING:
                        pending = True
                    else:
                        self._log(f"ConnectNamedPipe 异常: {exc}")
                        self._listening_ready.set()
                        time.sleep(0.2)
                        continue

                self._listening_ready.set()

                if pending:
                    wait_res = win32event.WaitForMultipleObjects(
                        [ov.hEvent, self._stop_event],
                        False,
                        win32event.INFINITE,
                    )
                    if wait_res == win32event.WAIT_OBJECT_0:
                        connected = True
                    else:
                        try:
                            win32file.CancelIoEx(current_pipe, ov)
                        except Exception:
                            pass
                        break

                if not connected or not self._running:
                    break

                accepted_pipe = current_pipe
                # Immediately allocate the next listening instance so WaitNamedPipeW never misses
                try:
                    current_pipe = self._create_pipe_instance()
                except Exception as exc:
                    self._log(f"创建下一管道实例失败: {exc}")
                    current_pipe = None

                t = threading.Thread(
                    target=self._client_loop,
                    args=(accepted_pipe,),
                    name="BioUnlockPipeClient",
                    daemon=True,
                )
                t.start()

                if current_pipe is None:
                    break
        finally:
            if current_pipe is not None:
                try:
                    win32api.CloseHandle(current_pipe)
                except Exception:
                    pass
            try:
                win32api.CloseHandle(ov.hEvent)
            except Exception:
                pass

    def _client_loop(self, h_pipe) -> None:
        key = int(h_pipe)
        disc_event = threading.Event()
        info = PipeClientInfo(
            key=key,
            handle=h_pipe,
            write_lock=threading.Lock(),
            connected_at=time.monotonic(),
            disconnected_event=disc_event,
        )
        with self._lock:
            self._clients[key] = info

        ov_read = pywintypes.OVERLAPPED()
        ov_read.hEvent = win32event.CreateEvent(None, True, False, None)
        buf = win32file.AllocateReadBuffer(4096)
        line_buf = bytearray()

        try:
            while self._running:
                win32event.ResetEvent(ov_read.hEvent)
                nbytes = 0
                try:
                    hr, data_view = win32file.ReadFile(h_pipe, buf, ov_read)
                    if hr == 0:
                        nbytes = len(data_view)
                    elif hr == winerror.ERROR_IO_PENDING:
                        wait_res = win32event.WaitForMultipleObjects(
                            [ov_read.hEvent, self._stop_event],
                            False,
                            win32event.INFINITE,
                        )
                        if wait_res != win32event.WAIT_OBJECT_0:
                            try:
                                win32file.CancelIoEx(h_pipe, ov_read)
                            except Exception:
                                pass
                            break
                        nbytes = win32file.GetOverlappedResult(h_pipe, ov_read, False)
                    else:
                        break
                except pywintypes.error as exc:
                    if exc.winerror == winerror.ERROR_IO_PENDING:
                        wait_res = win32event.WaitForMultipleObjects(
                            [ov_read.hEvent, self._stop_event],
                            False,
                            win32event.INFINITE,
                        )
                        if wait_res != win32event.WAIT_OBJECT_0:
                            try:
                                win32file.CancelIoEx(h_pipe, ov_read)
                            except Exception:
                                pass
                            break
                        try:
                            nbytes = win32file.GetOverlappedResult(h_pipe, ov_read, False)
                        except pywintypes.error:
                            break
                    else:
                        break

                if nbytes <= 0:
                    break

                line_buf.extend(bytes(buf)[:nbytes])
                while True:
                    nl_idx = line_buf.find(b"\n")
                    if nl_idx < 0:
                        break
                    raw_line = bytes(line_buf[:nl_idx]).decode("utf-8", errors="replace").strip()
                    del line_buf[: nl_idx + 1]
                    if raw_line:
                        self._handle_line(info, raw_line)
        finally:
            with self._lock:
                self._clients.pop(key, None)
            disc_event.set()
            try:
                win32pipe.DisconnectNamedPipe(h_pipe)
            except Exception:
                pass
            try:
                win32api.CloseHandle(h_pipe)
            except Exception:
                pass
            try:
                win32api.CloseHandle(ov_read.hEvent)
            except Exception:
                pass
            self._notify_state()

    def _handle_line(self, info: PipeClientInfo, line: str) -> None:
        if line == "PONG":
            return

        if line.startswith("READY "):
            parts = line.split(" ")
            sid = _b64_decode(parts[1]) if len(parts) > 1 else ""
            qual = _b64_decode(parts[2]) if len(parts) > 2 else ""
            scenario = parts[3] if len(parts) > 3 else "UNLOCK"
            with self._lock:
                info.sid = sid
                info.qualified_user = qual
                info.scenario = scenario
                info.ready = True
            self._log(f"锁屏插件已就绪: 用户={qual or sid} ({scenario})")
            self._notify_state()
            return

        if line.startswith("RESULT "):
            parts = line.split(" ")
            try:
                st = int(parts[1], 16) if len(parts) > 1 else 0
                sub = int(parts[2], 16) if len(parts) > 2 else 0
            except ValueError:
                st, sub = 0xC0000001, 0
            with self._lock:
                self._pending_unlock_result = (st, sub)
                self._pending_unlock_event.set()
            return

    def _write_line(self, info: PipeClientInfo, text: str) -> bool:
        data = text.encode("utf-8")
        ov = pywintypes.OVERLAPPED()
        ov.hEvent = win32event.CreateEvent(None, True, False, None)
        try:
            with info.write_lock:
                try:
                    hr, _written = win32file.WriteFile(info.handle, data, ov)
                    if hr == winerror.ERROR_IO_PENDING:
                        wait_res = win32event.WaitForSingleObject(ov.hEvent, 2000)
                        if wait_res != win32event.WAIT_OBJECT_0:
                            win32file.CancelIoEx(info.handle, ov)
                            return False
                        win32file.GetOverlappedResult(info.handle, ov, False)
                    return True
                except pywintypes.error as exc:
                    if exc.winerror == winerror.ERROR_IO_PENDING:
                        wait_res = win32event.WaitForSingleObject(ov.hEvent, 2000)
                        if wait_res != win32event.WAIT_OBJECT_0:
                            return False
                        win32file.GetOverlappedResult(info.handle, ov, False)
                        return True
                    return False
        finally:
            try:
                win32api.CloseHandle(ov.hEvent)
            except Exception:
                pass

    @property
    def is_locked(self) -> bool:
        with self._lock:
            return any(c.ready for c in self._clients.values())

    def get_locked_user_info(self) -> tuple[str, str]:
        with self._lock:
            for c in self._clients.values():
                if c.ready:
                    return c.sid, c.qualified_user
            return "", ""

    def _pick_ready_client(self, target_sid: str = "") -> PipeClientInfo | None:
        with self._lock:
            ready_clients = [c for c in self._clients.values() if c.ready]
            if not ready_clients:
                return None
            if target_sid:
                for c in ready_clients:
                    if c.sid.lower() == target_sid.lower():
                        return c
            return ready_clients[0]

    def send_unlock(
        self,
        domain: str,
        username: str,
        password: str,
        target_sid: str = "",
        timeout: float = 6.0,
    ) -> UnlockResult:
        if not password:
            return UnlockResult(ok=False, code="NO_PASSWORD", message="电脑端尚未保存 Windows 登录密码")

        client = self._pick_ready_client(target_sid)
        if client is None:
            return UnlockResult(
                ok=False,
                code="NOT_LOCKED",
                message="电脑当前未处于锁屏界面，或锁屏插件尚未连接",
            )

        sid_to_use = target_sid or client.sid
        user_to_use = username
        domain_to_use = domain
        if not user_to_use and client.qualified_user:
            if "\\" in client.qualified_user:
                d_part, u_part = client.qualified_user.split("\\", 1)
                if not domain_to_use:
                    domain_to_use = d_part
                user_to_use = u_part
            else:
                user_to_use = client.qualified_user

        with self._lock:
            self._pending_unlock_result = None
            self._pending_unlock_event.clear()

        cmd = (
            f"UNLOCK {_b64_encode(sid_to_use)} "
            f"{_b64_encode(domain_to_use)} "
            f"{_b64_encode(user_to_use)} "
            f"{_b64_encode(password)}\n"
        )
        if not self._write_line(client, cmd):
            return UnlockResult(ok=False, code="PIPE_WRITE_FAILED", message="向锁屏插件发送解锁指令失败")

        self._log("已向锁屏界面下发指纹认证解锁指令，等待系统验证...")
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            if self._pending_unlock_event.wait(timeout=0.05):
                with self._lock:
                    res = self._pending_unlock_result
                if res is None:
                    break
                st, sub = res
                msg = format_ntstatus_message(st, sub)
                return UnlockResult(ok=(st == 0), code=f"0x{st & 0xFFFFFFFF:08X}", message=msg)

            # On successful unlock, LogonUI tears down and disconnects the pipe immediately.
            if client.disconnected_event and client.disconnected_event.is_set():
                time.sleep(0.05)
                if self._pending_unlock_event.is_set():
                    with self._lock:
                        res = self._pending_unlock_result
                    if res is not None:
                        st, sub = res
                        return UnlockResult(
                            ok=(st == 0),
                            code=f"0x{st & 0xFFFFFFFF:08X}",
                            message=format_ntstatus_message(st, sub),
                        )
                return UnlockResult(ok=True, code="0x00000000", message="锁屏界面已放行，电脑已解锁")

        return UnlockResult(
            ok=False,
            code="TIMEOUT",
            message="等待锁屏系统响应超时，请稍后再试或使用 PIN 登录",
        )
