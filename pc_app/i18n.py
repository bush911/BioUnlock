from __future__ import annotations

from .windows_utils import is_windows_chinese_locale


def resolve_lang(pref: str) -> str:
    if pref in ("zh", "en"):
        return pref
    return "zh" if is_windows_chinese_locale() else "en"


STRINGS: dict[str, dict[str, str]] = {
    "zh": {
        "app_title": "BioUnlock PC",
        "subtitle": "局域网硬件签名手机指纹解锁 · 密码仅通过 Windows DPAPI 加密存本地",
        "tray_tooltip": "BioUnlock PC (点击打开面板)",
        "tray_show": "显示主窗口",
        "tray_lock": "立即锁屏电脑",
        "tray_exit": "退出 BioUnlock",
        "btn_guide": "使用指南",
        "btn_github": "GitHub",
        "btn_hide_tray": "隐藏到托盘",
        "theme_label": "主题",
        "theme_system": "跟随系统",
        "theme_light": "浅色",
        "theme_dark": "深色",
        "lang_label": "语言",
        "lang_system": "自动",
        "lang_zh": "中文",
        "lang_en": "EN",
        "sec_system": "1. 系统状态与安全开关",
        "hello_checking": "检查中...",
        "hello_warn": "⚠ 系统开启了「仅允许对此设备上的 Microsoft 账户使用 Windows Hello 登录」，请点击右侧关闭！",
        "hello_ok": "✔ 系统「仅允许 Windows Hello 登录」已关闭，兼容密码凭据解锁",
        "btn_signin_options": "打开登录选项",
        "cp_checking": "锁屏插件状态检查中...",
        "cp_pipe_connected": "锁屏界面已连接",
        "cp_pipe_waiting": "等待锁屏",
        "cp_ok": "✔ 锁屏插件 BioUnlockCP.dll 已注册安装 ({state})",
        "cp_uninstalled": "⚠ 锁屏插件尚未安装到 System32，请点击右侧「安装锁屏插件」",
        "cp_missing_dll": "⚠ 未找到 BioUnlockCP.dll（请放在程序同目录或先运行 build_cp.ps1）",
        "btn_install_cp": "安装锁屏插件(管理员)",
        "btn_uninstall_cp": "卸载锁屏插件(管理员)",
        "autostart_label": "开机自动启动 BioUnlock PC（初次测试期建议关闭：如无法解锁，重启即恢复原生 PIN）",
        "sec_creds": "2. Windows 账户凭据（供锁屏放行）",
        "pwd_ok": "✔ Windows 密码已通过本机 DPAPI 加密保存",
        "pwd_missing": "⚠ 尚未保存 Windows 账户密码（请在下方输入微软账户密码，非 PIN）",
        "pwd_label": "微软账户 / Windows 密码（非 PIN）:",
        "btn_save_pwd": "DPAPI 加密保存",
        "btn_clear_pwd": "清除密码",
        "custom_cred_label": "可选自定义域/用户名（留空自动读取锁屏用户）:",
        "sec_pairing": "3. 局域网连接与手机配对",
        "net_no_ip": "未检测到局域网 IP",
        "net_info": "局域网地址: {ips}   |   HTTP 端口: {port}   |   电脑名: {pc}",
        "btn_gen_code": "生成 6 位配对码",
        "pair_inactive": "未开启配对",
        "pair_active": "{code}  ({rem}s 有效)",
        "btn_test_lock": "测试立即锁屏",
        "paired_devices": "已配对手机:",
        "btn_unpair": "取消选中设备配对",
        "sec_log": "运行日志",
        "btn_refresh": "刷新状态",
        "guide_title": "BioUnlock PC 使用指南",
        "guide_header": "BioUnlock PC 快速使用指南",
        "guide_visit_github": "访问 GitHub 仓库",
        "btn_close": "关闭",
        "guide_body": (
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
        ),
        "err_title": "操作失败",
        "warn_title": "提示",
        "msg_autostart_err": "修改开机自启注册表失败: {err}",
        "msg_signin_err": "无法打开 Windows 登录选项: {err}",
        "msg_dll_missing_title": "未找到 DLL",
        "msg_dll_missing_body": "未在 {dir} 或 output 目录中找到 BioUnlockCP.dll。\n请确保便携包内文件完整，或先运行 scripts\\build_cp.ps1。",
        "msg_script_missing_title": "未找到脚本",
        "msg_script_missing_body": "缺少 {name} 脚本，请确认发行包文件完整。",
        "msg_pwd_empty": "请输入您的 Windows 登录密码（注意不是 4/6 位 PIN 码）。",
        "msg_dpapi_err": "DPAPI 加密失败: {err}",
        "msg_lock_no_cp_title": "锁屏插件尚未安装",
        "msg_lock_no_cp_body": "检测到 BioUnlockCP.dll 尚未安装。锁屏后需要手动输入 PIN 解锁。\n是否仍要立即测试锁屏？",
        "msg_lock_no_pwd_title": "尚未保存密码",
        "msg_lock_no_pwd_body": "您尚未保存 Windows 登录密码，手机将无法自动解锁（可用 PIN 兜底）。\n确定立即锁屏吗？",
        "msg_already_running": "BioUnlock PC 已在后台运行，请点击任务栏右下角系统托盘图标打开窗口。",
        "log_started": "BioUnlock PC v{ver} 启动完成。当前账户: {user} (SID: {sid})",
        "log_autostart_on": "已开启开机自动启动",
        "log_autostart_off": "已关闭开机自动启动",
        "log_install_uac": "已请求管理员权限运行 install_cp.ps1，完成后请点击刷新状态。",
        "log_uninstall_uac": "已请求管理员权限运行 uninstall_cp.ps1，完成后请点击刷新状态。",
        "log_pwd_saved": "Windows 密码已使用 DPAPI 加密保存到本地配置。",
        "log_pwd_cleared": "已清除本地保存的密码。",
        "log_pair_code": "已生成 6 位配对码: {code} (有效期 {ttl} 秒)",
        "log_unpaired": "已取消设备配对: {id}",
        "paired_item": "{name}   (ID: {id}...  配对时间: {time})",
    },
    "en": {
        "app_title": "BioUnlock PC",
        "subtitle": "LAN Hardware-Signed Fingerprint Unlock · Password stored locally via Windows DPAPI",
        "tray_tooltip": "BioUnlock PC (Click to open)",
        "tray_show": "Show Window",
        "tray_lock": "Lock PC Now",
        "tray_exit": "Exit BioUnlock",
        "btn_guide": "Guide",
        "btn_github": "GitHub",
        "btn_hide_tray": "Hide to Tray",
        "theme_label": "Theme",
        "theme_system": "System",
        "theme_light": "Light",
        "theme_dark": "Dark",
        "lang_label": "Lang",
        "lang_system": "Auto",
        "lang_zh": "中文",
        "lang_en": "EN",
        "sec_system": "1. System Status & Safety",
        "hello_checking": "Checking...",
        "hello_warn": "⚠ \"Only allow Windows Hello sign-in\" is ON. Click the right button to turn it OFF!",
        "hello_ok": "✔ \"Windows Hello only\" is OFF; password credential sign-in is enabled",
        "btn_signin_options": "Sign-in Options",
        "cp_checking": "Checking lock-screen plugin...",
        "cp_pipe_connected": "Lock Screen Connected",
        "cp_pipe_waiting": "Standby",
        "cp_ok": "✔ BioUnlockCP.dll installed and registered ({state})",
        "cp_uninstalled": "⚠ Lock-screen plugin is not installed in System32. Click Install Plugin.",
        "cp_missing_dll": "⚠ BioUnlockCP.dll not found beside EXE or in output\\. Run build_cp.ps1.",
        "btn_install_cp": "Install Plugin (Admin)",
        "btn_uninstall_cp": "Uninstall Plugin (Admin)",
        "autostart_label": "Start BioUnlock PC automatically on sign-in (keep OFF during initial testing for easy PIN recovery)",
        "sec_creds": "2. Windows Credentials (Local DPAPI)",
        "pwd_ok": "✔ Windows sign-in password encrypted and stored locally via DPAPI",
        "pwd_missing": "⚠ Windows password not saved yet (enter your account password below, NOT PIN)",
        "pwd_label": "Windows / MS Password (NOT PIN):",
        "btn_save_pwd": "Save with DPAPI",
        "btn_clear_pwd": "Clear",
        "custom_cred_label": "Optional Domain\\Username (blank = auto detect locked user):",
        "sec_pairing": "3. LAN Connection & Paired Phones",
        "net_no_ip": "No LAN IPv4 detected",
        "net_info": "LAN IP: {ips}   |   HTTP Port: {port}   |   PC Name: {pc}",
        "btn_gen_code": "Generate 6-Digit Code",
        "pair_inactive": "Inactive",
        "pair_active": "{code}  ({rem}s left)",
        "btn_test_lock": "Test Lock PC",
        "paired_devices": "Paired Devices:",
        "btn_unpair": "Unpair Selected",
        "sec_log": "Activity Log",
        "btn_refresh": "Refresh",
        "guide_title": "BioUnlock PC Guide",
        "guide_header": "BioUnlock PC Quick Start Guide",
        "guide_visit_github": "Open GitHub Repo",
        "btn_close": "Close",
        "guide_body": (
            "1. BioUnlockPC.exe & BioUnlockCP.dll\n"
            "• BioUnlockPC.exe is the companion service & control panel; BioUnlockCP.dll is the Windows lock-screen Credential Provider.\n"
            "• Click \"Install Plugin (Admin)\" to register BioUnlockCP.dll in System32 and open LAN firewall ports (47891/TCP, 47892/UDP).\n\n"
            "2. Initial Setup\n"
            "• Turn OFF \"For improved security, only allow Windows Hello sign-in for Microsoft accounts\" in Windows Sign-in options.\n"
            "• Save your Windows / Microsoft account password (NOT PIN) in Section 2 (encrypted locally via DPAPI).\n"
            "• Connect your phone and PC to the same Wi-Fi, click \"Generate 6-Digit Code\", and pair inside the Android app.\n\n"
            "3. Daily Use & PIN Fallback\n"
            "• Closing the window (×) minimizes BioUnlock PC to the system tray.\n"
            "• DHCP IP changes and random Wi-Fi MAC addresses are handled automatically without re-pairing.\n"
            "• Windows Hello PIN always remains on the lock screen as a fallback.\n"
        ),
        "err_title": "Error",
        "warn_title": "Notice",
        "msg_autostart_err": "Failed to update autostart registry entry: {err}",
        "msg_signin_err": "Failed to open Windows Sign-in options: {err}",
        "msg_dll_missing_title": "DLL Not Found",
        "msg_dll_missing_body": "BioUnlockCP.dll was not found in {dir} or output\\.\nEnsure package files are complete or run scripts\\build_cp.ps1.",
        "msg_script_missing_title": "Script Not Found",
        "msg_script_missing_body": "Missing {name}. Please check your package directory.",
        "msg_pwd_empty": "Please enter your Windows sign-in password (not your 4/6-digit PIN).",
        "msg_dpapi_err": "DPAPI encryption failed: {err}",
        "msg_lock_no_cp_title": "Plugin Not Installed",
        "msg_lock_no_cp_body": "BioUnlockCP.dll is not installed yet. You will need to unlock with PIN manually.\nLock PC now?",
        "msg_lock_no_pwd_title": "Password Not Saved",
        "msg_lock_no_pwd_body": "Windows password is not saved yet, so phone unlock won't succeed (PIN fallback remains).\nLock PC now?",
        "msg_already_running": "BioUnlock PC is already running in the background. Click its system tray icon to open.",
        "log_started": "BioUnlock PC v{ver} ready. Account: {user} (SID: {sid})",
        "log_autostart_on": "Autostart enabled",
        "log_autostart_off": "Autostart disabled",
        "log_install_uac": "Elevated install_cp.ps1 requested; click Refresh once finished.",
        "log_uninstall_uac": "Elevated uninstall_cp.ps1 requested; click Refresh once finished.",
        "log_pwd_saved": "Windows password encrypted with DPAPI and saved locally.",
        "log_pwd_cleared": "Cleared saved local password.",
        "log_pair_code": "Generated 6-digit pairing code: {code} (valid for {ttl}s)",
        "log_unpaired": "Unpaired device: {id}",
        "paired_item": "{name}   (ID: {id}...  Paired: {time})",
    },
}


def tr(lang: str, key: str, **kwargs) -> str:
    table = STRINGS.get(lang) or STRINGS["zh"]
    template = table.get(key) or STRINGS["en"].get(key) or key
    return template.format(**kwargs) if kwargs else template
