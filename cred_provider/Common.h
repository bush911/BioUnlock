#pragma once

#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif

#include <windows.h>
#include <objbase.h>
#include <unknwn.h>
#include <credentialprovider.h>
#include <cguid.h>
#include <shlguid.h>
#include <propkey.h>
#include <shlwapi.h>
#include <ntsecapi.h>
#include <wincrypt.h>
#include <guiddef.h>

#include <cstddef>
#include <cstdint>
#include <cstdio>
#include <string>
#include <vector>

// {7A8E4B21-9C3D-4F18-B6A2-5D9E1C7F4023}
DEFINE_GUID(CLSID_BioUnlockProvider,
    0x7a8e4b21, 0x9c3d, 0x4f18, 0xb6, 0xa2, 0x5d, 0x9e, 0x1c, 0x7f, 0x40, 0x23);

inline constexpr wchar_t BIOUNLOCK_PIPE_NAME[] = L"\\\\.\\pipe\\BioUnlockBridge";
inline constexpr wchar_t BIOUNLOCK_LOG_PATH[]  = L"C:\\Windows\\Temp\\BioUnlockCP.log";

enum BIOUNLOCK_FIELD_ID
{
    BIO_FI_TILEIMAGE = 0,
    BIO_FI_LABEL     = 1,
    BIO_FI_STATUS    = 2,
    BIO_FI_NUM_FIELDS = 3
};

struct BIO_FIELD_DESCRIPTOR_DEF
{
    DWORD dwFieldID;
    CREDENTIAL_PROVIDER_FIELD_TYPE cpft;
    PCWSTR pszLabel;
    GUID guidFieldType;
};

// Note: CPFG_CREDENTIAL_PROVIDER_LOGO / LABEL come from <credentialprovider.h>
inline const BIO_FIELD_DESCRIPTOR_DEF s_rgBioFieldDescriptors[BIO_FI_NUM_FIELDS] =
{
    { BIO_FI_TILEIMAGE, CPFT_TILE_IMAGE, L"Image",  CPFG_CREDENTIAL_PROVIDER_LOGO  },
    { BIO_FI_LABEL,     CPFT_LARGE_TEXT, L"Title",  CPFG_CREDENTIAL_PROVIDER_LABEL },
    { BIO_FI_STATUS,    CPFT_SMALL_TEXT, L"Status", GUID_NULL                      },
};

inline void BioLog(const wchar_t* fmt, ...)
{
    HANDLE hFile = CreateFileW(
        BIOUNLOCK_LOG_PATH,
        FILE_APPEND_DATA,
        FILE_SHARE_READ | FILE_SHARE_WRITE,
        nullptr,
        OPEN_ALWAYS,
        FILE_ATTRIBUTE_NORMAL,
        nullptr);
    if (hFile == INVALID_HANDLE_VALUE)
    {
        return;
    }

    SYSTEMTIME st{};
    GetLocalTime(&st);

    wchar_t msgBuf[1024]{};
    va_list args;
    va_start(args, fmt);
    _vsnwprintf_s(msgBuf, _countof(msgBuf), _TRUNCATE, fmt, args);
    va_end(args);

    wchar_t lineBuf[1152]{};
    int len = _snwprintf_s(
        lineBuf,
        _countof(lineBuf),
        _TRUNCATE,
        L"[%04u-%02u-%02u %02u:%02u:%02u.%03u] [TID:%lu] %s\r\n",
        st.wYear, st.wMonth, st.wDay,
        st.wHour, st.wMinute, st.wSecond, st.wMilliseconds,
        GetCurrentThreadId(),
        msgBuf);
    if (len > 0)
    {
        char utf8Buf[2400]{};
        int utf8Len = WideCharToMultiByte(CP_UTF8, 0, lineBuf, len, utf8Buf, sizeof(utf8Buf), nullptr, nullptr);
        if (utf8Len > 0)
        {
            DWORD written = 0;
            WriteFile(hFile, utf8Buf, static_cast<DWORD>(utf8Len), &written, nullptr);
        }
    }

    CloseHandle(hFile);
}

void DllAddRef();
void DllRelease();
