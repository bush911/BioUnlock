<div align="center">

<img src="docs/images/hero_banner.png" alt="BioUnlock Banner" width="100%" />

# BioUnlock

**纯局域网 · 硬件密钥签名 · 使用 Android 手机指纹解锁 & 远程锁屏 Windows 11**

[English](README.md) | **简体中文**

[![Platform Windows](https://img.shields.io/badge/Windows-11%20x64-059669?style=flat-square&logo=windows)](https://github.com/bush911/BioUnlock/releases)
[![Platform Android](https://img.shields.io/badge/Android-11%2B-059669?style=flat-square&logo=android)](https://github.com/bush911/BioUnlock/releases)
[![License GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-111827?style=flat-square)](LICENSE)
[![Zero Cloud](https://img.shields.io/badge/Network-LAN%20Only%20%C2%B7%20Zero%20Cloud-10B981?style=flat-square)](#-安全架构与通信流程)

</div>

---

## 核心特性

- **零云端纯局域网运行**：无任何第三方服务器、无账号体系、无统计遥测；所有认证仅在手机与电脑所在的同一局域网（Wi-Fi）内点对点完成。
- **硬件级指纹私钥签名**：手机端使用 `AndroidKeyStore` 生成硬件保护的 **ECDSA P-256 (`secp256r1`)** 非对称密钥，解锁私钥强制绑定强生物识别（`BIOMETRIC_STRONG`），每次解锁均对电脑下发的一次性挑战码（`Challenge + Nonce`，15 秒 TTL、单次即焚）进行现场指纹签名，且手机系统指纹库一旦变更硬件密钥即自动作废。
- **Windows DPAPI 本机凭据保护**：您的 Windows 登录密码**绝不离开电脑、绝不通过网络传输**，仅在电脑本机通过 Windows DPAPI（绑定当前用户 SID）加密保存；锁屏通信管道严格配置 `PIPE_SDDL` ACL（仅限 `SYSTEM` 与程序所有者访问）。
- **DHCP 与随机 MAC 无忧**：设备识别基于持久化 UUID 与硬件公私钥而非 MAC 地址，电脑开启随机 Wi-Fi MAC 完全不影响已配对设备；路由器 DHCP 更换电脑 IP 后，手机端刷新或发起解锁时会自动通过 UDP 广播静默重搜并更新 IP。
- **远程锁屏与多重兜底**：支持从手机一键远程锁定在线电脑；锁屏界面始终保留 Windows 原生 PIN / 密码作为兜底通道，未启用开机自启动时，重启电脑后锁屏插件自动休眠，绝不锁死系统。
- **极简低功耗与多色双语主题**：Android 端采用 Material Design 3 Expressive 圆角卡片与十二瓣花朵章设计，与 Windows 11 桌面端同步支持跟随系统 / 浅色 / 深色模式、多款主题强调色（手机端另支持 Android 12+ 壁纸动态取色）及中英文切换；手机端无后台常驻服务、无多余权限申请。

---

## 界面预览

<div align="center">

<table>
  <tr>
    <td align="center"><img src="docs/images/screenshot_android_unlock.png" alt="电脑已锁屏 · 点击指纹解锁" height="500" /></td>
    <td align="center"><img src="docs/images/screenshot_android_lock.png" alt="电脑已解锁 · 点击远程锁屏" height="500" /></td>
    <td align="center"><img src="docs/images/screenshot_android_tools.png" alt="工具页（配对管理、主题取色与设置）" height="500" /></td>
  </tr>
  <tr>
    <td align="center"><sub>电脑已锁屏 · 点击指纹解锁</sub></td>
    <td align="center"><sub>电脑已解锁 · 点击远程锁屏</sub></td>
    <td align="center"><sub>工具页（配对管理、主题取色与设置）</sub></td>
  </tr>
</table>

<br />

<img src="docs/images/screenshot_pc_companion.png" alt="BioUnlock Windows PC App" width="640" />
<br />
<sub>Windows 11 PC 端伴侣程序（支持深浅主题、多色强调、中英切换与配对管理）</sub>

</div>

---

## 安全架构与通信流程

项目由三部分协同构成：
1. **Android App**（`android_app/`，Kotlin + Jetpack Compose + BiometricPrompt + AndroidKeyStore）
2. **Windows 桌面伴侣**（`pc_app/`，Python + Win32 Named Pipe 服务端 + LAN HTTP/UDP 服务）
3. **Windows 锁屏凭据插件**（`cred_provider/`，64 位原生 C++ `ICredentialProvider` v2 `BioUnlockCP.dll`，运行于 `LogonUI.exe` 进程内）

```mermaid
sequenceDiagram
    autonumber
    participant Phone as Android 手机<br/>(AndroidKeyStore)
    participant PC as BioUnlockPC.exe<br/>(LAN HTTP:47891)
    participant Pipe as ACL 命名管道<br/>(\\.\pipe\BioUnlockBridge)
    participant CP as BioUnlockCP.dll<br/>(Windows LogonUI)

    Note over CP,Pipe: 电脑锁屏后，LogonUI 加载插件并上报 READY
    Phone->>PC: POST /api/challenge (deviceId, action="unlock")
    PC-->>Phone: 返回一次性 challengeId + nonceB64 (TTL 15s)
    Note over Phone: 弹出强生物识别指纹验证框<br/>验证通过后使用 P-256 私钥签名
    Phone->>PC: POST /api/unlock (challengeId, signatureB64)
    Note over PC: 销毁已用 Challenge，验签，DPAPI 解密本机密码
    PC->>Pipe: 发送 UNLOCK 凭据指令 (Base64)
    Pipe->>CP: LogonUI 调用 CredentialsChanged 自动提交登录凭据
    CP-->>Pipe: 返回 NTSTATUS 放行结果 (0x00000000)
    PC-->>Phone: 返回解锁成功状态码
```

> 电脑端便携发行包内的 **`BioUnlockPC.exe`** 负责常驻托盘、管理配对密钥与 DPAPI 本地密码；**`BioUnlockCP.dll`** 是由软件界面一键注册到 `System32` 的 Windows 系统锁屏插件，两者通过本地 ACL 加密命名管道联动，缺一不可。

---

## 快速上手（普通用户）

### 1. 下载成品安装包
前往 **[GitHub Releases](https://github.com/bush911/BioUnlock/releases)** 下载最新版本中的以下两个文件：
- **电脑端**：`BioUnlock-PC-vX.X.X-win64.zip`（包含 `BioUnlockPC.exe`、`BioUnlockCP.dll` 及安装/卸载脚本）
- **手机端**：`BioUnlock-vX.X.X-release.apk`（支持 Android 11 及以上版本）

### 2. 配置 Windows 11 电脑端
1. 将下载的电脑端压缩包解压到**本地固定目录**（不要在压缩包预览窗口中直接双击运行）。
2. 双击运行 **`BioUnlockPC.exe`**：
   - 在第 1 栏点击 **「打开系统登录选项」**，在 Windows 设置中**关闭** *「为了提高安全性，仅允许对此设备上的 Microsoft 账户使用 Windows Hello 登录」*（否则 Windows 会拒绝任何第三方密码凭据放行）。
   - 点击 **「安装锁屏插件(管理员)」**，在 UAC 弹窗点击确认，脚本会自动将同目录下的 `BioUnlockCP.dll` 注册至 `System32` 并配置私有网络防火墙放行（TCP `47891`、UDP `47892`）。
   - 在第 2 栏输入您的 **Microsoft 账户 / Windows 登录密码**（注意：**不是** 4/6 位数字 PIN 码），点击 **「DPAPI 加密保存」**。
   - **安全建议**：初次测试期先保持「开机自动启动」为**未勾选**状态，确认 `Win + L` 锁屏后可稳定用手机指纹解锁，再按需勾选。

### 3. 手机端配对与日常使用
1. 在手机安装 `BioUnlock-vX.X.X-release.apk`，确保手机与电脑连接在**同一 Wi-Fi 局域网**下。
2. 电脑端点击 **「生成 6 位配对码」**（60 秒有效）。
3. 打开手机 App，点击 **「扫描局域网中的电脑」** 选中您的电脑，输入 6 位配对码并点击 **「验证手机指纹并完成配对」**。
4. 以后电脑锁屏时，打开手机 App 验证指纹即可秒速解锁；电脑在线且已解锁时，主徽章会自动切换为锁屏状态，点击即可一键远程锁屏。

---

## 常见问题（FAQ）

<details>
<summary><b>1. 路由器 DHCP 换了电脑 IP，或者电脑 Wi-Fi 开启了随机 MAC 地址，还能用吗？</b></summary>

- **随机 MAC**：完全不受影响。手机与电脑之间通过随机生成的永久 `pcId` 和 ECDSA P-256 密钥对认证，不依赖网卡 MAC 地址。
- **DHCP 更换 IP**：当原保存的 IP 超时或不可达时，手机端在点击刷新状态或发起解锁时会自动发送局域网 UDP 广播（端口 `47892`），按 `pcId` 匹配到新 IP 并自动静默更新，无需重新配对。

</details>

<details>
<summary><b>2. 解压运行 EXE 或安装插件时 Windows SmartScreen / 杀毒软件弹出提示怎么办？</b></summary>

- 本项目完全开源且无商业代码签名证书，新编译的独立 `.exe` 与系统级 Credential Provider `.dll` 在初次运行时可能会触发 SmartScreen“未知发布者”提示。
- 如果您希望完全自主审计并自行编译所有二进制文件，请直接参考下方「从源码构建」章节，使用 MSVC 与 Gradle 从本仓库源码亲自构建。

</details>

<details>
<summary><b>3. 万一忘记或无法通过手机指纹解锁，会把我锁在系统外面吗？</b></summary>

- **不会**。`BioUnlockCP.dll` 仅作为附加凭据提供程序注册在 Windows 登录界面，系统原生的 **Windows Hello PIN / 账户密码登录方式始终并存**，随时可以切回 PIN 解锁。
- 此外，当 `BioUnlockPC.exe` 未启动（例如尚未启用开机自启并在冷启动进入登录界面时），`BioUnlockCP.dll` 检测到本地命名管道不可达会立刻主动隐藏自身，零干扰原生登录体验。

</details>

<details>
<summary><b>4. 如何彻底卸载锁屏插件？</b></summary>

- 在 `BioUnlockPC.exe` 界面点击 **「卸载锁屏插件(管理员)」**，或直接以管理员身份运行安装目录 / `scripts/` 下的 `uninstall_cp.ps1`，即可移除注册表项、防火墙规则并删除 `System32\BioUnlockCP.dll`。

</details>

---

## 从源码构建（Build from Source）

<details>
<summary><b>点击展开：C++ 锁屏插件 / PC 桌面端 / Android App 完整本地编译指南</b></summary>

### 1. 编译 Windows 锁屏插件（`BioUnlockCP.dll`, x64）
需要 Windows 10/11 + Visual Studio 2022 Build Tools (MSVC C++ x64)：
```powershell
# 如本机未安装 MSVC Build Tools，可先运行自动安装脚本：
powershell -ExecutionPolicy Bypass -File .\scripts\install_msvc.ps1

# 编译 64 位原生 Credential Provider v2 至 output\BioUnlockCP.dll：
powershell -ExecutionPolicy Bypass -File .\scripts\build_cp.ps1
```

### 2. 运行或打包 PC 伴侣客户端（`BioUnlockPC.exe`）
需要 Python 3.11+（已在 Python 3.13 验证通过）：
```powershell
pip install -r .\pc_app\requirements.txt

# 运行 PC 端单元测试（7 项核心测试）：
python -m unittest discover -s .\pc_app\tests -v

# 直接以源码运行或调试：
python .\pc_app\main.py

# 使用 PyInstaller 打包免 Python 环境的独立 EXE 与便携发行 ZIP（输出至 output\）：
pip install pyinstaller
powershell -ExecutionPolicy Bypass -File .\scripts\build_pc_exe.ps1
```

### 3. 编译 Android 客户端（Release APK）
需要 JDK 17+（推荐 JDK 21）及 Android SDK（Platform 35 / Build-Tools 35.0.0）：
1. 在 `android_app/local.properties` 配置您的 `sdk.dir`。
2. 如需签名发布版本，请自行生成本地 Keystore 并填写 `android_app/signing/keystore.properties`（**切勿提交个人私钥至公开仓库**）：
   ```properties
   storeFile=signing/your_release.jks
   storePassword=YOUR_STORE_PASSWORD
   keyAlias=your_alias
   keyPassword=YOUR_KEY_PASSWORD
   ```
3. 运行单元测试与编译 Release APK：
   ```powershell
   cd .\android_app
   gradle testDebugUnitTest assembleRelease --no-daemon
   ```
   输出的 APK 位于 `android_app\app\build\outputs\apk\release\app-release.apk`。

</details>

---

## 免责声明

- 本项目仅在本地局域网内传输加密挑战码与硬件签名，不连接任何第三方网络或云服务。
- 本软件涉及 Windows 系统自定义凭据提供程序（Credential Provider），请先充分测试确认工作正常后再开启开机自启动，并请妥善记牢系统原 PIN / 密码。
- 本软件按 **“现状”（AS IS）** 提供，遵循 GPL-3.0 开源协议，不附带任何明示或暗示的担保；因使用、误操作或系统环境差异导致的任何直接或间接损失，作者及贡献者不承担法律责任。

---

## 致谢

本项目的需求定义、安全架构设计及真机测试验证由作者独立完成；在代码实现、界面样式调试与文档整理过程中，借助了 **Gemini** 的辅助开发，特此致谢。

同时感谢所有底层开源组件以及 Android、Windows 开发者社区的贡献。

---

## 开源协议

本项目基于 **[GNU General Public License v3.0 (GPL-3.0)](LICENSE)** 协议开源。
