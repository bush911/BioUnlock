from __future__ import annotations

import json
import os
import socket
import threading
import uuid
from dataclasses import dataclass, field, asdict
from pathlib import Path
from typing import Any


APP_VERSION = "1.2.0"
GITHUB_REPO_URL = "https://github.com/bush911/BioUnlock"

CP_CLSID = "{7A8E4B21-9C3D-4F18-B6A2-5D9E1C7F4023}"
PIPE_NAME = r"\\.\pipe\BioUnlockBridge"
DEFAULT_HTTP_PORT = 47891
DEFAULT_UDP_PORT = 47892
DISCOVERY_MAGIC = b"BIOUNLOCK_DISCOVER_V1"


def get_default_config_path() -> Path:
    base = os.environ.get("LOCALAPPDATA") or str(Path.home())
    return Path(base) / "BioUnlock" / "config.json"


@dataclass
class PairedDevice:
    deviceId: str
    deviceName: str
    unlockPublicKeyB64: str
    lockPublicKeyB64: str
    pairedAt: str

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "PairedDevice":
        return cls(
            deviceId=str(data["deviceId"]),
            deviceName=str(data.get("deviceName", "Android Device")),
            unlockPublicKeyB64=str(data["unlockPublicKeyB64"]),
            lockPublicKeyB64=str(data["lockPublicKeyB64"]),
            pairedAt=str(data.get("pairedAt", "")),
        )


@dataclass
class AppConfig:
    pc_id: str = field(default_factory=lambda: str(uuid.uuid4()))
    pc_name: str = field(default_factory=socket.gethostname)
    http_port: int = DEFAULT_HTTP_PORT
    udp_port: int = DEFAULT_UDP_PORT
    dpapi_password_b64: str = ""
    custom_domain: str = ""
    custom_username: str = ""
    theme_mode: str = "system"
    accent_color: str = "emerald"
    language: str = "system"
    paired_devices: dict[str, dict[str, Any]] = field(default_factory=dict)


class ConfigStore:
    def __init__(self, path: Path | None = None) -> None:
        self.path = path or get_default_config_path()
        self._lock = threading.RLock()
        self.config = self._load()

    def _load(self) -> AppConfig:
        if not self.path.exists():
            cfg = AppConfig()
            self._write_locked(cfg)
            return cfg
        try:
            raw = json.loads(self.path.read_text(encoding="utf-8"))
            cfg = AppConfig(
                pc_id=str(raw.get("pc_id") or uuid.uuid4()),
                pc_name=str(raw.get("pc_name") or socket.gethostname()),
                http_port=int(raw.get("http_port") or DEFAULT_HTTP_PORT),
                udp_port=int(raw.get("udp_port") or DEFAULT_UDP_PORT),
                dpapi_password_b64=str(raw.get("dpapi_password_b64") or ""),
                custom_domain=str(raw.get("custom_domain") or ""),
                custom_username=str(raw.get("custom_username") or ""),
                theme_mode=str(raw.get("theme_mode") or "system"),
                accent_color=str(raw.get("accent_color") or "emerald"),
                language=str(raw.get("language") or "system"),
                paired_devices=dict(raw.get("paired_devices") or {}),
            )
            return cfg
        except Exception:
            cfg = AppConfig()
            self._write_locked(cfg)
            return cfg

    def _write_locked(self, cfg: AppConfig) -> None:
        self.path.parent.mkdir(parents=True, exist_ok=True)
        tmp_path = self.path.with_suffix(".json.tmp")
        tmp_path.write_text(
            json.dumps(asdict(cfg), ensure_ascii=False, indent=2),
            encoding="utf-8",
        )
        os.replace(tmp_path, self.path)

    def save(self) -> None:
        with self._lock:
            self._write_locked(self.config)

    def set_credentials(self, dpapi_password_b64: str, custom_domain: str, custom_username: str) -> None:
        with self._lock:
            self.config.dpapi_password_b64 = dpapi_password_b64
            self.config.custom_domain = custom_domain.strip()
            self.config.custom_username = custom_username.strip()
            self._write_locked(self.config)

    def set_ui_prefs(self, theme_mode: str, accent_color: str, language: str) -> None:
        with self._lock:
            self.config.theme_mode = theme_mode
            self.config.accent_color = accent_color
            self.config.language = language
            self._write_locked(self.config)

    def clear_password(self) -> None:
        with self._lock:
            self.config.dpapi_password_b64 = ""
            self._write_locked(self.config)

    def add_device(self, device: PairedDevice) -> None:
        with self._lock:
            self.config.paired_devices[device.deviceId] = asdict(device)
            self._write_locked(self.config)

    def remove_device(self, device_id: str) -> bool:
        with self._lock:
            removed = self.config.paired_devices.pop(device_id, None) is not None
            if removed:
                self._write_locked(self.config)
            return removed

    def get_device(self, device_id: str) -> PairedDevice | None:
        with self._lock:
            data = self.config.paired_devices.get(device_id)
            return PairedDevice.from_dict(data) if data else None

    def list_devices(self) -> list[PairedDevice]:
        with self._lock:
            return [PairedDevice.from_dict(v) for v in self.config.paired_devices.values()]
