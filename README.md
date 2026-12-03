<div align="center">

<img src="docs/images/hero_banner.png" alt="BioUnlock Banner" width="100%" />

# BioUnlock

**Zero-Cloud LAN Unlock & Remote Lock for Windows 11 via Android Hardware-Backed Fingerprint Signing**

**English** | [简体中文](README_ZH.md)

[![Platform Windows](https://img.shields.io/badge/Windows-11%20x64-059669?style=flat-square&logo=windows)](https://github.com/bush911/BioUnlock/releases)
[![Platform Android](https://img.shields.io/badge/Android-11%2B-059669?style=flat-square&logo=android)](https://github.com/bush911/BioUnlock/releases)
[![License GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-111827?style=flat-square)](LICENSE)
[![Zero Cloud](https://img.shields.io/badge/Network-LAN%20Only%20%C2%B7%20Zero%20Cloud-10B981?style=flat-square)](#-architecture--security-flow)

</div>

---

## Key Features

- **Strict LAN-Only & Zero Cloud**: No cloud servers, no accounts, and no telemetry. Every interaction takes place directly over your local Wi-Fi network.
- **Hardware-Backed Fingerprint Cryptography**: The Android app generates **ECDSA P-256 (`secp256r1`)** key pairs inside `AndroidKeyStore`. The unlock key strictly enforces `BIOMETRIC_STRONG` authentication per signature over a single-use 15-second challenge+nonce and invalidates automatically if phone fingerprints change.
- **Windows DPAPI Local Credential Storage**: Your Windows account password **never leaves your PC or enters the network**. It is encrypted at rest on your PC using Windows DPAPI bound to your user account, and the lock-screen Named Pipe enforces a strict `PIPE_SDDL` ACL (`SYSTEM` & owner only).
- **Resilient to DHCP & Random MACs**: Pairing relies on a persistent PC UUID and hardware public keys, so randomized Wi-Fi MAC addresses never break pairing. If your PC gets a new DHCP IP, refreshing or unlocking automatically rediscovers the PC over LAN UDP broadcast.
- **Remote Lock & Safe PIN Fallback**: Remotely lock your unlocked PC with one tap. Windows Hello PIN and password tiles always remain accessible on the lock screen; if autostart is kept disabled, rebooting leaves the plugin dormant as an automatic fail-safe.
- **Customizable Bilingual UI**: Built with Material Design 3 Expressive on Android and a matching themed Windows 11 companion app — supporting System / Light / Dark modes, preset accent colors (plus Android 12+ Material You dynamic color), dynamic English / Simplified Chinese switching on both ends, and zero background services on Android.

---

## Screenshots

<div align="center">

<table>
  <tr>
    <td align="center"><img src="docs/images/screenshot_android_unlock.png" alt="PC Locked - Tap to Unlock" height="500" /></td>
    <td align="center"><img src="docs/images/screenshot_android_lock.png" alt="PC Unlocked - Tap to Lock" height="500" /></td>
    <td align="center"><img src="docs/images/screenshot_android_tools.png" alt="Tools - Pairing, Theme Colors & Settings" height="500" /></td>
  </tr>
  <tr>
    <td align="center"><sub>PC Locked · Tap to Unlock</sub></td>
    <td align="center"><sub>PC Unlocked · Tap to Lock</sub></td>
    <td align="center"><sub>Tools (Pairing, Theme Colors &amp; Settings)</sub></td>
  </tr>
</table>

<br />

<img src="docs/images/screenshot_pc_companion.png" alt="BioUnlock Windows PC App" width="640" />
<br />
<sub>Windows 11 PC Companion App (Themes, Accent Colors, EN/ZH &amp; Pairing)</sub>

</div>

---

## Architecture & Security Flow

BioUnlock consists of three cooperating components:
1. **Android Client** (`android_app/`, Kotlin + Jetpack Compose + BiometricPrompt + AndroidKeyStore)
2. **Windows Companion App** (`pc_app/`, Python + Win32 Named Pipe server + LAN HTTP/UDP server)
3. **Windows Credential Provider v2** (`cred_provider/`, native x64 C++ `BioUnlockCP.dll` running inside `LogonUI.exe`)

```mermaid
sequenceDiagram
    autonumber
    participant Phone as Android Phone<br/>(AndroidKeyStore)
    participant PC as BioUnlockPC.exe<br/>(LAN HTTP:47891)
    participant Pipe as ACL Named Pipe<br/>(\\.\pipe\BioUnlockBridge)
    participant CP as BioUnlockCP.dll<br/>(Windows LogonUI)

    Note over CP,Pipe: When locked, LogonUI loads BioUnlockCP and sends READY
    Phone->>PC: POST /api/challenge (deviceId, action="unlock")
    PC-->>Phone: One-time challengeId + nonceB64 (TTL 15s)
    Note over Phone: BiometricPrompt authenticates fingerprint<br/>and unlocks P-256 key to sign challenge
    Phone->>PC: POST /api/unlock (challengeId, signatureB64)
    Note over PC: Consumes challenge, verifies signature, decrypts password via DPAPI
    PC->>Pipe: Send UNLOCK credential payload (Base64)
    Pipe->>CP: LogonUI submits credentials via CredentialsChanged
    CP-->>Pipe: Return NTSTATUS result (0x00000000)
    PC-->>Phone: Return localized success/error code
```

> Inside the Windows portable package, **`BioUnlockPC.exe`** manages the system tray service, pairing keys, and DPAPI credential storage, while **`BioUnlockCP.dll`** is the Windows lock-screen plugin registered into `System32` directly from the app's **Install Lock Screen Plugin** button. Both work together over a local ACL-protected Named Pipe.

---

## Quick Start (End Users)

### 1. Download Release Binaries
Download the latest artifacts from **[GitHub Releases](https://github.com/bush911/BioUnlock/releases)**:
- **Windows PC**: `BioUnlock-PC-vX.X.X-win64.zip` (includes `BioUnlockPC.exe`, `BioUnlockCP.dll`, and install/uninstall scripts)
- **Android Phone**: `BioUnlock-vX.X.X-release.apk` (Android 11+ / API 30+)

### 2. Set Up Windows 11 PC
1. Extract `BioUnlock-PC-vX.X.X-win64.zip` into a permanent local folder (do not launch inside a ZIP preview window).
2. Run **`BioUnlockPC.exe`**:
   - Click **"Sign-in Options"** and turn **OFF** *"For improved security, only allow Windows Hello sign-in for Microsoft accounts on this device"*.
   - Click **"Install Plugin (Admin)"** and approve the UAC prompt to copy `BioUnlockCP.dll` to `System32`, register its COM CLSID, and open Private/Domain firewall ports (TCP `47891` & UDP `47892`).
   - Enter your **Windows / Microsoft account password** (NOT your PIN) and click **"Save with DPAPI"**.
   - **Safety tip**: Leave autostart unchecked until you confirm unlocking works reliably after locking with `Win + L`.

### 3. Pair & Unlock from Android
1. Install `BioUnlock-vX.X.X-release.apk` on your phone and connect both devices to the **same Wi-Fi network**.
2. Click **"Generate 6-Digit Code"** on the PC app (valid for 60 seconds).
3. Open BioUnlock on your phone, tap **Scan LAN for PCs**, select your PC, enter the 6-digit code, and tap **Verify Fingerprint & Pair**.
4. Whenever your PC is locked, open BioUnlock and tap the center fingerprint badge to unlock instantly; when your PC is unlocked and online, the hero badge switches to lock mode so one tap locks it remotely.

---

## FAQ

<details>
<summary><b>1. Do DHCP IP changes or randomized Wi-Fi MAC addresses break pairing?</b></summary>

- **Random MAC**: No. Device identity uses a persistent random `pcId` and hardware ECDSA P-256 keys, independent of Wi-Fi MAC addresses.
- **DHCP IP change**: If the saved PC IP times out or becomes unreachable, refreshing status or triggering unlock automatically broadcasts UDP discovery (`47892`) on the LAN and updates the PC's IP silently.

</details>

<details>
<summary><b>2. Why does Windows SmartScreen warn when launching the unsigned EXE/DLL?</b></summary>

- Open-source builds without a commercial Authenticode certificate may trigger SmartScreen's "Unknown publisher" prompt on first launch.
- Users who prefer full supply-chain verification can inspect the source code and build `BioUnlockCP.dll`, `BioUnlockPC.exe`, and the Android APK locally using the instructions below.

</details>

<details>
<summary><b>3. What if fingerprint unlock fails or my phone is unavailable?</b></summary>

- Windows Hello PIN and standard password sign-in remain untouched on the lock screen at all times.
- If `BioUnlockPC.exe` is not running (e.g., on a cold boot with autostart disabled), `BioUnlockCP.dll` detects that the Named Pipe is unavailable and hides itself cleanly.

</details>

<details>
<summary><b>4. How do I uninstall the Credential Provider plugin?</b></summary>

- Click **Uninstall Plugin (Admin)** inside `BioUnlockPC.exe`, or run `uninstall_cp.ps1` as Administrator to remove the registry keys, firewall rules, and `System32\BioUnlockCP.dll`.

</details>

---

## Build from Source

<details>
<summary><b>Expand complete build instructions (C++ Credential Provider, Python PC Companion & EXE, Android APK)</b></summary>

### 1. Build Windows Credential Provider (`BioUnlockCP.dll`, x64)
Requires Windows 10/11 and Visual Studio 2022 Build Tools (MSVC C++ x64):
```powershell
# Optional: install MSVC Build Tools automatically via winget
powershell -ExecutionPolicy Bypass -File .\scripts\install_msvc.ps1

# Compile 64-bit native Credential Provider v2 to output\BioUnlockCP.dll
powershell -ExecutionPolicy Bypass -File .\scripts\build_cp.ps1
```

### 2. Run or Package PC Companion App (`BioUnlockPC.exe`)
Requires Python 3.11+ (verified on Python 3.13):
```powershell
pip install -r .\pc_app\requirements.txt

# Run PC unit tests (7 tests)
python -m unittest discover -s .\pc_app\tests -v

# Run from source
python .\pc_app\main.py

# Package standalone EXE & portable release ZIP into output\
pip install pyinstaller
powershell -ExecutionPolicy Bypass -File .\scripts\build_pc_exe.ps1
```

### 3. Build Android Client (Release APK)
Requires JDK 17+ (JDK 21 recommended) and Android SDK (Platform 35 / Build-Tools 35.0.0):
1. Configure `sdk.dir` in `android_app/local.properties`.
2. Generate your own release keystore and configure `android_app/signing/keystore.properties` (**never commit private signing keys**):
   ```properties
   storeFile=signing/your_release.jks
   storePassword=YOUR_STORE_PASSWORD
   keyAlias=your_alias
   keyPassword=YOUR_KEY_PASSWORD
   ```
3. Run unit tests and assemble the release APK:
   ```powershell
   cd .\android_app
   gradle testDebugUnitTest assembleRelease --no-daemon
   ```
   Output APK: `android_app\app\build\outputs\apk\release\app-release.apk`.

</details>

---

## Disclaimer

- BioUnlock operates strictly over your local Wi-Fi network without third-party servers or telemetry.
- Because this software registers a custom Windows Credential Provider, always test unlocking thoroughly before enabling autostart and keep your Windows PIN/password accessible.
- THE SOFTWARE IS PROVIDED **"AS IS"**, WITHOUT WARRANTY OF ANY KIND under GPL-3.0. In no event shall the authors or contributors be liable for any claim, damages, account lockout, or other liability arising from its use.

---

## Acknowledgments

The product design, security architecture, and real-device testing of this project were independently directed and verified by the author. Special thanks to **Gemini** for assisting with code implementation, UI refinement, and documentation.

Thanks as well to the maintainers of all underlying open-source libraries and the broader Android & Windows developer communities.

---

## License

This project is licensed under the **[GNU General Public License v3.0 (GPL-3.0)](LICENSE)**.
