from __future__ import annotations

import base64
import os
import secrets
import threading
import time
import uuid
from dataclasses import dataclass
from typing import Literal

import win32crypt
from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

CRYPTPROTECT_UI_FORBIDDEN = 0x1


def dpapi_encrypt(plaintext: str) -> str:
    raw = plaintext.encode("utf-8")
    protected = win32crypt.CryptProtectData(
        raw,
        "BioUnlockCredential",
        None,
        None,
        None,
        CRYPTPROTECT_UI_FORBIDDEN,
    )
    return base64.b64encode(protected).decode("ascii")


def dpapi_decrypt(b64_blob: str) -> str:
    if not b64_blob:
        return ""
    raw = base64.b64decode(b64_blob.encode("ascii"))
    _desc, decrypted = win32crypt.CryptUnprotectData(
        raw,
        None,
        None,
        None,
        CRYPTPROTECT_UI_FORBIDDEN,
    )
    return decrypted.decode("utf-8")


def is_valid_ecdsa_p256_public_key(public_key_spki_b64: str) -> bool:
    try:
        spki_der = base64.b64decode(public_key_spki_b64.encode("ascii"), validate=True)
        pub_key = serialization.load_der_public_key(spki_der)
        return isinstance(pub_key, ec.EllipticCurvePublicKey) and isinstance(pub_key.curve, ec.SECP256R1)
    except (ValueError, TypeError):
        return False


def verify_ecdsa_p256_signature(
    public_key_spki_b64: str,
    message: bytes,
    signature_der_b64: str,
) -> bool:
    try:
        spki_der = base64.b64decode(public_key_spki_b64.encode("ascii"), validate=True)
        sig_der = base64.b64decode(signature_der_b64.encode("ascii"), validate=True)
        pub_key = serialization.load_der_public_key(spki_der)
        if not isinstance(pub_key, ec.EllipticCurvePublicKey):
            return False
        if not isinstance(pub_key.curve, ec.SECP256R1):
            return False
        pub_key.verify(sig_der, message, ec.ECDSA(hashes.SHA256()))
        return True
    except (InvalidSignature, ValueError, TypeError):
        return False


def build_signed_message(challenge_id: str, nonce_b64: str, action: Literal["unlock", "lock"]) -> bytes:
    return f"{challenge_id}:{nonce_b64}:{action}".encode("utf-8")


@dataclass
class ChallengeEntry:
    challenge_id: str
    device_id: str
    action: Literal["unlock", "lock"]
    nonce_b64: str
    expires_at: float


class ChallengeManager:
    def __init__(self, ttl_seconds: float = 15.0) -> None:
        self._ttl = ttl_seconds
        self._lock = threading.Lock()
        self._items: dict[str, ChallengeEntry] = {}

    def _purge_expired_locked(self, now: float) -> None:
        expired = [k for k, v in self._items.items() if v.expires_at <= now]
        for k in expired:
            del self._items[k]

    def create_challenge(self, device_id: str, action: Literal["unlock", "lock"]) -> ChallengeEntry:
        now = time.monotonic()
        entry = ChallengeEntry(
            challenge_id=str(uuid.uuid4()),
            device_id=device_id,
            action=action,
            nonce_b64=base64.b64encode(os.urandom(32)).decode("ascii"),
            expires_at=now + self._ttl,
        )
        with self._lock:
            self._purge_expired_locked(now)
            self._items[entry.challenge_id] = entry
        return entry

    def consume(
        self,
        challenge_id: str,
        device_id: str,
        action: Literal["unlock", "lock"],
    ) -> ChallengeEntry | None:
        now = time.monotonic()
        with self._lock:
            self._purge_expired_locked(now)
            entry = self._items.get(challenge_id)
            if not entry:
                return None
            if entry.device_id != device_id or entry.action != action:
                return None
            # Single-use consumption
            del self._items[challenge_id]
            return entry


class PairingManager:
    def __init__(self, ttl_seconds: float = 120.0) -> None:
        self._ttl = ttl_seconds
        self._lock = threading.Lock()
        self._code: str | None = None
        self._expires_at: float = 0.0

    def start_pairing(self) -> tuple[str, float]:
        code = f"{secrets.randbelow(1_000_000):06d}"
        expires_at = time.monotonic() + self._ttl
        with self._lock:
            self._code = code
            self._expires_at = expires_at
        return code, self._ttl

    def clear(self) -> None:
        with self._lock:
            self._code = None
            self._expires_at = 0.0

    def get_active(self) -> tuple[str | None, int]:
        now = time.monotonic()
        with self._lock:
            if self._code is None or self._expires_at <= now:
                self._code = None
                self._expires_at = 0.0
                return None, 0
            return self._code, max(0, int(self._expires_at - now))

    def is_active(self) -> bool:
        code, _ = self.get_active()
        return code is not None

    def consume(self, submitted_code: str) -> bool:
        now = time.monotonic()
        with self._lock:
            if self._code is None or self._expires_at <= now:
                self._code = None
                self._expires_at = 0.0
                return False
            matched = secrets.compare_digest(self._code, submitted_code.strip())
            if matched:
                self._code = None
                self._expires_at = 0.0
            return matched
