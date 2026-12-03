from __future__ import annotations

import base64
import ctypes
import json
import socket
import sys
import tempfile
import threading
import time
import unittest
import urllib.error
import urllib.request
from pathlib import Path

import win32file
import win32pipe
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

ROOT_DIR = Path(__file__).resolve().parent.parent.parent
if str(ROOT_DIR) not in sys.path:
    sys.path.insert(0, str(ROOT_DIR))

from pc_app.config import ConfigStore, DISCOVERY_MAGIC
from pc_app.i18n import STRINGS
from pc_app.crypto_utils import (
    ChallengeManager,
    PairingManager,
    build_signed_message,
    dpapi_decrypt,
    dpapi_encrypt,
    is_valid_ecdsa_p256_public_key,
    verify_ecdsa_p256_signature,
)
from pc_app.lan_server import BioUnlockLanServer
from pc_app.pipe_server import BioUnlockPipeServer
from pc_app.windows_utils import get_autostart_enabled, get_current_user_sid, set_autostart_enabled


def _generate_ec_p256_pair() -> tuple[ec.EllipticCurvePrivateKey, str]:
    priv = ec.generate_private_key(ec.SECP256R1())
    pub_der = priv.public_key().public_bytes(
        encoding=serialization.Encoding.DER,
        format=serialization.PublicFormat.SubjectPublicKeyInfo,
    )
    return priv, base64.b64encode(pub_der).decode("ascii")


def _sign_ec_p256(priv: ec.EllipticCurvePrivateKey, message: bytes) -> str:
    sig_der = priv.sign(message, ec.ECDSA(hashes.SHA256()))
    return base64.b64encode(sig_der).decode("ascii")


def _http_json(url: str, method: str = "GET", payload: dict | None = None) -> tuple[int, dict]:
    body = json.dumps(payload).encode("utf-8") if payload is not None else None
    headers = {"Content-Type": "application/json"} if body is not None else {}
    req = urllib.request.Request(url, data=body, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=5) as resp:
            return resp.status, json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as exc:
        return exc.code, json.loads(exc.read().decode("utf-8"))


class TestBioUnlockCore(unittest.TestCase):
    def test_dpapi_round_trip(self) -> None:
        secret = "P@ssw0rd!中文测试#2026"
        enc = dpapi_encrypt(secret)
        self.assertNotIn(secret, enc)
        self.assertEqual(dpapi_decrypt(enc), secret)

    def test_ecdsa_p256_verify_and_tamper_rejection(self) -> None:
        priv, pub_b64 = _generate_ec_p256_pair()
        self.assertTrue(is_valid_ecdsa_p256_public_key(pub_b64))
        self.assertFalse(is_valid_ecdsa_p256_public_key("not-base64!"))

        msg = build_signed_message("cid-1", "nonce-1", "unlock")
        sig_b64 = _sign_ec_p256(priv, msg)
        self.assertTrue(verify_ecdsa_p256_signature(pub_b64, msg, sig_b64))
        self.assertFalse(verify_ecdsa_p256_signature(pub_b64, msg + b"x", sig_b64))
        self.assertFalse(verify_ecdsa_p256_signature(pub_b64, build_signed_message("cid-1", "nonce-1", "lock"), sig_b64))

    def test_challenge_single_use_and_expiry(self) -> None:
        cm = ChallengeManager(ttl_seconds=0.15)
        ch = cm.create_challenge("dev-1", "unlock")
        self.assertIsNone(cm.consume(ch.challenge_id, "dev-other", "unlock"))
        self.assertIsNone(cm.consume(ch.challenge_id, "dev-1", "lock"))
        self.assertIsNotNone(cm.consume(ch.challenge_id, "dev-1", "unlock"))
        # Replay rejected
        self.assertIsNone(cm.consume(ch.challenge_id, "dev-1", "unlock"))

        ch2 = cm.create_challenge("dev-1", "unlock")
        time.sleep(0.2)
        self.assertIsNone(cm.consume(ch2.challenge_id, "dev-1", "unlock"))

    def test_autostart_registry_toggle(self) -> None:
        test_val = "BioUnlockPC_UnitTest"
        try:
            set_autostart_enabled(False, value_name=test_val)
            self.assertFalse(get_autostart_enabled(value_name=test_val))

            set_autostart_enabled(True, Path(__file__).resolve(), value_name=test_val)
            self.assertTrue(get_autostart_enabled(value_name=test_val))

            set_autostart_enabled(False, value_name=test_val)
            self.assertFalse(get_autostart_enabled(value_name=test_val))
        finally:
            set_autostart_enabled(False, value_name=test_val)

    def test_named_pipe_ready_unlock_result_and_waitnamedpipe(self) -> None:
        pipe_name = rf"\\.\pipe\BioUnlockTestPipe_{int(time.time() * 1000)}"
        pipe_srv = BioUnlockPipeServer(pipe_name=pipe_name)
        pipe_srv.start()
        try:
            # Verify WaitNamedPipeW returns non-zero (mimics C++ Credential Provider SetUsageScenario probe)
            win32pipe.WaitNamedPipe(pipe_name, win32pipe.NMPWAIT_NOWAIT)
            self.assertNotEqual(ctypes.windll.kernel32.WaitNamedPipeW(pipe_name, 1), 0)

            sid = get_current_user_sid()
            qual = r"MicrosoftAccount\test@example.com"
            captured: dict[str, str] = {}
            client_err: list[Exception] = []

            def fake_logon_ui() -> None:
                try:
                    h = win32file.CreateFile(
                        pipe_name,
                        win32file.GENERIC_READ | win32file.GENERIC_WRITE,
                        0,
                        None,
                        win32file.OPEN_EXISTING,
                        0,
                        None,
                    )
                    try:
                        ready_line = (
                            f"READY {base64.b64encode(sid.encode()).decode()} "
                            f"{base64.b64encode(qual.encode()).decode()} UNLOCK\n"
                        ).encode("utf-8")
                        win32file.WriteFile(h, ready_line)

                        _hr, data = win32file.ReadFile(h, 4096)
                        cmd = data.decode("utf-8").strip()
                        captured["cmd"] = cmd
                        win32file.WriteFile(h, b"RESULT 0x00000000 0x00000000\n")
                    finally:
                        win32file.CloseHandle(h)
                except Exception as exc:
                    client_err.append(exc)

            t = threading.Thread(target=fake_logon_ui, daemon=True)
            t.start()

            deadline = time.monotonic() + 3.0
            while not pipe_srv.is_locked and time.monotonic() < deadline:
                time.sleep(0.02)
            self.assertTrue(pipe_srv.is_locked)

            res = pipe_srv.send_unlock("", "", "Secret!@#中文", target_sid=sid, timeout=3.0)
            t.join(timeout=2.0)

            self.assertEqual(client_err, [])
            self.assertTrue(res.ok)
            parts = captured["cmd"].split(" ")
            self.assertEqual(parts[0], "UNLOCK")
            self.assertEqual(base64.b64decode(parts[1]).decode("utf-8"), sid)
            self.assertEqual(base64.b64decode(parts[2]).decode("utf-8"), "MicrosoftAccount")
            self.assertEqual(base64.b64decode(parts[3]).decode("utf-8"), "test@example.com")
            self.assertEqual(base64.b64decode(parts[4]).decode("utf-8"), "Secret!@#中文")

            # Verify empty domain/sid sentinel "-" prevents space-separated token shifting
            t2_captured: dict[str, str] = {}
            t2_err: list[Exception] = []

            def fake_logon_empty_domain() -> None:
                try:
                    h = win32file.CreateFile(
                        pipe_name,
                        win32file.GENERIC_READ | win32file.GENERIC_WRITE,
                        0,
                        None,
                        win32file.OPEN_EXISTING,
                        0,
                        None,
                    )
                    try:
                        win32file.WriteFile(h, b"READY - - UNLOCK\n")
                        _hr, data = win32file.ReadFile(h, 4096)
                        t2_captured["cmd"] = data.decode("utf-8").strip()
                        win32file.WriteFile(h, b"RESULT 0x00000000 0x00000000\n")
                    finally:
                        win32file.CloseHandle(h)
                except Exception as exc:
                    t2_err.append(exc)

            t2 = threading.Thread(target=fake_logon_empty_domain, daemon=True)
            t2.start()
            deadline = time.monotonic() + 3.0
            while not pipe_srv.is_locked and time.monotonic() < deadline:
                time.sleep(0.02)
            res2 = pipe_srv.send_unlock("", "localuser", "LocalPwd123", target_sid="", timeout=3.0)
            t2.join(timeout=2.0)
            self.assertEqual(t2_err, [])
            self.assertTrue(res2.ok)
            parts2 = t2_captured["cmd"].split(" ")
            self.assertEqual(len(parts2), 5)
            self.assertEqual(parts2[1], "-")
            self.assertEqual(parts2[2], "-")
            self.assertEqual(base64.b64decode(parts2[3]).decode("utf-8"), "localuser")
            self.assertEqual(base64.b64decode(parts2[4]).decode("utf-8"), "LocalPwd123")
        finally:
            pipe_srv.stop()

        # After stop, WaitNamedPipeW must fail with ERROR_FILE_NOT_FOUND (2) so cold-boot bypass triggers
        ctypes.windll.kernel32.SetLastError(0)
        res_after = ctypes.windll.kernel32.WaitNamedPipeW(pipe_name, 1)
        self.assertEqual(res_after, 0)

    def test_end_to_end_lan_pair_status_unlock_lock(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            cfg_path = Path(tmp) / "config.json"
            store = ConfigStore(path=cfg_path)
            store.config.http_port = 0
            store.config.udp_port = 0
            store.set_credentials(dpapi_encrypt("TestWinPwd!99"), "", "")

            pipe_name = rf"\\.\pipe\BioUnlockE2E_{int(time.time() * 1000)}"
            pipe_srv = BioUnlockPipeServer(pipe_name=pipe_name)
            pipe_srv.start()

            lock_called = threading.Event()
            lan_srv = BioUnlockLanServer(
                config_store=store,
                pipe_server=pipe_srv,
                pairing_manager=PairingManager(),
                challenge_manager=ChallengeManager(),
                lock_fn=lambda: (lock_called.set(), True)[1],
            )
            lan_srv.start(host="127.0.0.1")

            try:
                base_url = f"http://127.0.0.1:{lan_srv.actual_http_port}"
                unlock_priv, unlock_pk_b64 = _generate_ec_p256_pair()
                lock_priv, lock_pk_b64 = _generate_ec_p256_pair()
                device_id = "oneplus13-test-device"

                # 1. Start pairing & test wrong code rejected
                code, _ttl = lan_srv.pairing_manager.start_pairing()
                st, _ = _http_json(
                    f"{base_url}/api/pair",
                    "POST",
                    {
                        "pairingCode": "000000" if code != "000000" else "999999",
                        "deviceId": device_id,
                        "deviceName": "OnePlus 13",
                        "unlockPublicKeyB64": unlock_pk_b64,
                        "lockPublicKeyB64": lock_pk_b64,
                    },
                )
                self.assertEqual(st, 403)

                # 2. Pair with real code
                st, pair_res = _http_json(
                    f"{base_url}/api/pair",
                    "POST",
                    {
                        "pairingCode": code,
                        "deviceId": device_id,
                        "deviceName": "OnePlus 13",
                        "unlockPublicKeyB64": unlock_pk_b64,
                        "lockPublicKeyB64": lock_pk_b64,
                    },
                )
                self.assertEqual(st, 200)
                self.assertTrue(pair_res["ok"])

                # 3. UDP discovery check
                udp = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
                udp.settimeout(2.0)
                try:
                    udp.sendto(DISCOVERY_MAGIC, ("127.0.0.1", lan_srv.actual_udp_port))
                    raw, _ = udp.recvfrom(2048)
                    disc = json.loads(raw.decode("utf-8"))
                    self.assertEqual(disc["type"], "BIOUNLOCK_PC_V1")
                    self.assertEqual(disc["port"], lan_srv.actual_http_port)
                finally:
                    udp.close()

                # 4. Status before lock
                st, status_res = _http_json(f"{base_url}/api/status?deviceId={device_id}")
                self.assertEqual(st, 200)
                self.assertFalse(status_res["locked"])

                # 5. Simulate LogonUI connecting
                sid = get_current_user_sid()
                done_client = threading.Event()

                def sim_client() -> None:
                    h = win32file.CreateFile(
                        pipe_name,
                        win32file.GENERIC_READ | win32file.GENERIC_WRITE,
                        0,
                        None,
                        win32file.OPEN_EXISTING,
                        0,
                        None,
                    )
                    try:
                        win32file.WriteFile(
                            h,
                            (
                                f"READY {base64.b64encode(sid.encode()).decode()} "
                                f"{base64.b64encode(b'MicrosoftAccount\\user@outlook.com').decode()} UNLOCK\n"
                            ).encode(),
                        )
                        _hr, _d = win32file.ReadFile(h, 4096)
                        win32file.WriteFile(h, b"RESULT 0x00000000 0x00000000\n")
                    finally:
                        win32file.CloseHandle(h)
                        done_client.set()

                ct = threading.Thread(target=sim_client, daemon=True)
                ct.start()
                for _ in range(50):
                    if pipe_srv.is_locked:
                        break
                    time.sleep(0.02)
                self.assertTrue(pipe_srv.is_locked)

                # 6. Challenge + Unlock
                st, ch = _http_json(
                    f"{base_url}/api/challenge",
                    "POST",
                    {"deviceId": device_id, "action": "unlock"},
                )
                self.assertEqual(st, 200)
                msg = build_signed_message(ch["challengeId"], ch["nonceB64"], "unlock")
                sig = _sign_ec_p256(unlock_priv, msg)
                st, unlock_res = _http_json(
                    f"{base_url}/api/unlock",
                    "POST",
                    {"deviceId": device_id, "challengeId": ch["challengeId"], "signatureB64": sig},
                )
                self.assertEqual(st, 200)
                self.assertTrue(unlock_res["ok"])
                self.assertTrue(done_client.wait(timeout=2.0))

                # 7. Replay of same challenge rejected
                st, _ = _http_json(
                    f"{base_url}/api/unlock",
                    "POST",
                    {"deviceId": device_id, "challengeId": ch["challengeId"], "signatureB64": sig},
                )
                self.assertEqual(st, 403)

                # 8. Challenge + Lock
                st, ch_lock = _http_json(
                    f"{base_url}/api/challenge",
                    "POST",
                    {"deviceId": device_id, "action": "lock"},
                )
                self.assertEqual(st, 200)
                lock_msg = build_signed_message(ch_lock["challengeId"], ch_lock["nonceB64"], "lock")
                lock_sig = _sign_ec_p256(lock_priv, lock_msg)
                st, lock_res = _http_json(
                    f"{base_url}/api/lock",
                    "POST",
                    {"deviceId": device_id, "challengeId": ch_lock["challengeId"], "signatureB64": lock_sig},
                )
                self.assertEqual(st, 200)
                self.assertTrue(lock_res["ok"])
                self.assertTrue(lock_called.is_set())
            finally:
                lan_srv.stop()
                pipe_srv.stop()

    def test_ui_prefs_and_i18n_parity(self) -> None:
        self.assertEqual(set(STRINGS["zh"].keys()), set(STRINGS["en"].keys()))
        with tempfile.TemporaryDirectory() as tmp:
            cfg_path = Path(tmp) / "config.json"
            store = ConfigStore(path=cfg_path)
            self.assertEqual(store.config.theme_mode, "system")
            self.assertEqual(store.config.accent_color, "emerald")
            self.assertEqual(store.config.language, "system")

            store.set_ui_prefs("dark", "blue", "en")
            reloaded = ConfigStore(path=cfg_path)
            self.assertEqual(reloaded.config.theme_mode, "dark")
            self.assertEqual(reloaded.config.accent_color, "blue")
            self.assertEqual(reloaded.config.language, "en")


if __name__ == "__main__":
    unittest.main()
