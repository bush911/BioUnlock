from __future__ import annotations

import json
import socket
import threading
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Any, Callable

from .config import ConfigStore, DISCOVERY_MAGIC, PairedDevice
from .crypto_utils import (
    ChallengeManager,
    PairingManager,
    build_signed_message,
    dpapi_decrypt,
    is_valid_ecdsa_p256_public_key,
    verify_ecdsa_p256_signature,
)
from .pipe_server import BioUnlockPipeServer
from .windows_utils import (
    get_current_user_sid,
    get_lan_ipv4_addresses,
    is_cp_registered,
    lock_workstation,
)


class _BioUnlockHTTPServer(ThreadingHTTPServer):
    allow_reuse_address = True
    daemon_threads = True

    def __init__(self, server_address: tuple[str, int], handler_cls, app_ctx: "BioUnlockLanServer") -> None:
        self.app_ctx = app_ctx
        super().__init__(server_address, handler_cls)


class _BioUnlockRequestHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, format: str, *args: Any) -> None:
        # Suppress noisy stderr HTTP logging
        return

    def _send_json(self, status_code: int, payload: dict[str, Any]) -> None:
        body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(status_code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def _read_json_body(self) -> dict[str, Any] | None:
        try:
            length = int(self.headers.get("Content-Length", "0"))
        except ValueError:
            return None
        if length <= 0 or length > 65536:
            return None
        raw = self.rfile.read(length)
        try:
            obj = json.loads(raw.decode("utf-8"))
            return obj if isinstance(obj, dict) else None
        except Exception:
            return None

    def do_GET(self) -> None:
        ctx: BioUnlockLanServer = self.server.app_ctx  # type: ignore[attr-defined]
        path, _, query = self.path.partition("?")

        if path == "/api/info":
            cfg = ctx.config_store.config
            ips = get_lan_ipv4_addresses()
            self._send_json(200, {
                "pcId": cfg.pc_id,
                "pcName": cfg.pc_name,
                "port": ctx.actual_http_port,
                "ips": ips,
                "pairingActive": ctx.pairing_manager.is_active(),
                "cpInstalled": is_cp_registered(),
            })
            return

        if path == "/api/status":
            device_id = ""
            for part in query.split("&"):
                if part.startswith("deviceId="):
                    device_id = part.split("=", 1)[1]
            device = ctx.config_store.get_device(device_id) if device_id else None
            if device is None:
                self._send_json(403, {"error": "UNKNOWN_DEVICE", "message": "该设备未配对或已被移除"})
                return

            cfg = ctx.config_store.config
            self._send_json(200, {
                "pcId": cfg.pc_id,
                "pcName": cfg.pc_name,
                "locked": ctx.pipe_server.is_locked,
                "cpInstalled": is_cp_registered(),
                "hasPassword": bool(cfg.dpapi_password_b64),
            })
            return

        self._send_json(404, {"error": "NOT_FOUND"})

    def do_POST(self) -> None:
        ctx: BioUnlockLanServer = self.server.app_ctx  # type: ignore[attr-defined]
        path, _, _ = self.path.partition("?")
        data = self._read_json_body()
        if data is None:
            self._send_json(400, {"error": "BAD_JSON", "message": "请求格式无效"})
            return

        if path == "/api/pair":
            self._handle_pair(ctx, data)
            return
        if path == "/api/challenge":
            self._handle_challenge(ctx, data)
            return
        if path == "/api/unlock":
            self._handle_unlock(ctx, data)
            return
        if path == "/api/lock":
            self._handle_lock(ctx, data)
            return

        self._send_json(404, {"error": "NOT_FOUND"})

    def _handle_pair(self, ctx: BioUnlockLanServer, data: dict[str, Any]) -> None:
        code = str(data.get("pairingCode") or "").strip()
        device_id = str(data.get("deviceId") or "").strip()
        device_name = str(data.get("deviceName") or "Android Device").strip()[:64]
        unlock_pk = str(data.get("unlockPublicKeyB64") or "").strip()
        lock_pk = str(data.get("lockPublicKeyB64") or "").strip()

        if not code or not device_id or not unlock_pk or not lock_pk:
            self._send_json(400, {"error": "MISSING_FIELDS", "message": "配对参数不完整"})
            return

        for pk_b64 in (unlock_pk, lock_pk):
            if not is_valid_ecdsa_p256_public_key(pk_b64):
                self._send_json(400, {"error": "INVALID_KEY", "message": "无效的设备 P-256 公钥"})
                return

        if not ctx.pairing_manager.consume(code):
            self._send_json(403, {"error": "INVALID_PAIRING_CODE", "message": "配对码错误或已过期"})
            return

        device = PairedDevice(
            deviceId=device_id,
            deviceName=device_name,
            unlockPublicKeyB64=unlock_pk,
            lockPublicKeyB64=lock_pk,
            pairedAt=datetime.now(timezone.utc).isoformat(),
        )
        ctx.config_store.add_device(device)
        ctx._log(f"手机配对成功: {device_name} ({device_id[:8]}...)")
        ctx._notify_ui()

        cfg = ctx.config_store.config
        self._send_json(200, {
            "ok": True,
            "pcId": cfg.pc_id,
            "pcName": cfg.pc_name,
        })

    def _handle_challenge(self, ctx: BioUnlockLanServer, data: dict[str, Any]) -> None:
        device_id = str(data.get("deviceId") or "").strip()
        action = str(data.get("action") or "").strip()
        if action not in ("unlock", "lock"):
            self._send_json(400, {"error": "BAD_ACTION", "message": "不支持的操作类型"})
            return

        device = ctx.config_store.get_device(device_id)
        if device is None:
            self._send_json(403, {"error": "UNKNOWN_DEVICE", "message": "设备未配对"})
            return

        entry = ctx.challenge_manager.create_challenge(device_id, action)  # type: ignore[arg-type]
        self._send_json(200, {
            "challengeId": entry.challenge_id,
            "nonceB64": entry.nonce_b64,
            "ttlSeconds": 15,
        })

    def _handle_unlock(self, ctx: BioUnlockLanServer, data: dict[str, Any]) -> None:
        device_id = str(data.get("deviceId") or "").strip()
        challenge_id = str(data.get("challengeId") or "").strip()
        sig_b64 = str(data.get("signatureB64") or "").strip()

        device = ctx.config_store.get_device(device_id)
        if device is None:
            self._send_json(403, {"error": "UNKNOWN_DEVICE", "message": "设备未配对"})
            return

        challenge = ctx.challenge_manager.consume(challenge_id, device_id, "unlock")
        if challenge is None:
            self._send_json(403, {"error": "INVALID_CHALLENGE", "message": "挑战码已过期或已使用，请重试"})
            return

        msg = build_signed_message(challenge.challenge_id, challenge.nonce_b64, "unlock")
        if not verify_ecdsa_p256_signature(device.unlockPublicKeyB64, msg, sig_b64):
            ctx._log(f"解锁验签失败: 来自设备 {device.deviceName}")
            self._send_json(403, {"error": "BAD_SIGNATURE", "message": "指纹签名验证失败"})
            return

        cfg = ctx.config_store.config
        if not cfg.dpapi_password_b64:
            self._send_json(400, {"error": "NO_PASSWORD", "message": "电脑端尚未保存 Windows 登录密码"})
            return

        try:
            password = dpapi_decrypt(cfg.dpapi_password_b64)
        except Exception as exc:
            ctx._log(f"DPAPI 解密失败: {exc}")
            self._send_json(500, {"error": "DPAPI_ERROR", "message": "本地凭据解密失败，请重新保存密码"})
            return

        try:
            target_sid = ""
            try:
                target_sid = get_current_user_sid()
            except Exception:
                pass
            result = ctx.pipe_server.send_unlock(
                domain=cfg.custom_domain,
                username=cfg.custom_username,
                password=password,
                target_sid=target_sid,
            )
        finally:
            password = ""

        ctx._log(f"手机[{device.deviceName}]指纹解锁结果: ok={result.ok} ({result.code}) {result.message}")
        status = 200 if result.ok else 409
        self._send_json(status, {
            "ok": result.ok,
            "code": result.code,
            "message": result.message,
        })

    def _handle_lock(self, ctx: BioUnlockLanServer, data: dict[str, Any]) -> None:
        device_id = str(data.get("deviceId") or "").strip()
        challenge_id = str(data.get("challengeId") or "").strip()
        sig_b64 = str(data.get("signatureB64") or "").strip()

        device = ctx.config_store.get_device(device_id)
        if device is None:
            self._send_json(403, {"error": "UNKNOWN_DEVICE", "message": "设备未配对"})
            return

        challenge = ctx.challenge_manager.consume(challenge_id, device_id, "lock")
        if challenge is None:
            self._send_json(403, {"error": "INVALID_CHALLENGE", "message": "挑战码已过期或已使用"})
            return

        msg = build_signed_message(challenge.challenge_id, challenge.nonce_b64, "lock")
        if not verify_ecdsa_p256_signature(device.lockPublicKeyB64, msg, sig_b64):
            self._send_json(403, {"error": "BAD_SIGNATURE", "message": "设备签名验证失败"})
            return

        ok = ctx.lock_fn()
        ctx._log(f"手机[{device.deviceName}]请求远程锁屏 -> {'成功' if ok else '失败'}")
        self._send_json(200 if ok else 500, {
            "ok": ok,
            "message": "电脑已锁定" if ok else "调用系统锁屏失败",
        })


class BioUnlockLanServer:
    def __init__(
        self,
        config_store: ConfigStore,
        pipe_server: BioUnlockPipeServer,
        pairing_manager: PairingManager | None = None,
        challenge_manager: ChallengeManager | None = None,
        on_log: Callable[[str], None] | None = None,
        on_ui_refresh: Callable[[], None] | None = None,
        lock_fn: Callable[[], bool] = lock_workstation,
    ) -> None:
        self.config_store = config_store
        self.pipe_server = pipe_server
        self.pairing_manager = pairing_manager or PairingManager()
        self.challenge_manager = challenge_manager or ChallengeManager()
        self._on_log = on_log
        self._on_ui_refresh = on_ui_refresh
        self.lock_fn = lock_fn

        self._http_server: _BioUnlockHTTPServer | None = None
        self._http_thread: threading.Thread | None = None
        self._udp_sock: socket.socket | None = None
        self._udp_thread: threading.Thread | None = None
        self._running = False
        self.actual_http_port: int = config_store.config.http_port
        self.actual_udp_port: int = config_store.config.udp_port

    def _log(self, msg: str) -> None:
        if self._on_log:
            try:
                self._on_log(msg)
            except Exception:
                pass

    def _notify_ui(self) -> None:
        if self._on_ui_refresh:
            try:
                self._on_ui_refresh()
            except Exception:
                pass

    def start(self, host: str = "0.0.0.0") -> None:
        if self._running:
            return
        self._running = True

        http_port = self.config_store.config.http_port
        self._http_server = _BioUnlockHTTPServer((host, http_port), _BioUnlockRequestHandler, self)
        self.actual_http_port = self._http_server.server_address[1]
        self._http_thread = threading.Thread(
            target=self._http_server.serve_forever,
            name="BioUnlockHTTP",
            daemon=True,
        )
        self._http_thread.start()

        udp_port = self.config_store.config.udp_port
        self._udp_sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        self._udp_sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        self._udp_sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
        self._udp_sock.settimeout(0.5)
        self._udp_sock.bind((host, udp_port))
        self.actual_udp_port = self._udp_sock.getsockname()[1]

        self._udp_thread = threading.Thread(
            target=self._udp_loop,
            name="BioUnlockUDP",
            daemon=True,
        )
        self._udp_thread.start()
        self._log(f"局域网服务已监听 HTTP:{self.actual_http_port} / UDP:{self.actual_udp_port}")

    def stop(self) -> None:
        self._running = False
        if self._http_server is not None:
            try:
                self._http_server.shutdown()
                self._http_server.server_close()
            except Exception:
                pass
            self._http_server = None
        if self._udp_sock is not None:
            try:
                self._udp_sock.close()
            except Exception:
                pass
            self._udp_sock = None
        if self._http_thread and self._http_thread.is_alive():
            self._http_thread.join(timeout=1.5)
        if self._udp_thread and self._udp_thread.is_alive():
            self._udp_thread.join(timeout=1.5)
        self._log("局域网服务已停止")

    def _udp_loop(self) -> None:
        while self._running and self._udp_sock is not None:
            try:
                payload, addr = self._udp_sock.recvfrom(1024)
            except socket.timeout:
                continue
            except OSError:
                break

            if payload.strip() != DISCOVERY_MAGIC:
                continue

            cfg = self.config_store.config
            ips = get_lan_ipv4_addresses()
            preferred_ip = ips[0] if ips else ""
            # Try to match subnet with requester IP when possible
            req_prefix = ".".join(addr[0].split(".")[:3])
            for candidate in ips:
                if candidate.startswith(req_prefix + "."):
                    preferred_ip = candidate
                    break

            reply = json.dumps({
                "type": "BIOUNLOCK_PC_V1",
                "pcId": cfg.pc_id,
                "pcName": cfg.pc_name,
                "port": self.actual_http_port,
                "ip": preferred_ip,
                "ips": ips,
                "pairingActive": self.pairing_manager.is_active(),
            }, ensure_ascii=False).encode("utf-8")
            try:
                self._udp_sock.sendto(reply, addr)
            except OSError:
                pass
