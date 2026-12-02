#include "Helpers.h"

#ifndef SECURITY_WIN32
#define SECURITY_WIN32
#endif
#include <security.h>

#include <cmath>
#include <cstring>
#include <new>

std::string Base64EncodeUtf8(const std::wstring& input)
{
    if (input.empty())
    {
        return std::string("-");
    }

    int utf8Len = WideCharToMultiByte(
        CP_UTF8, 0, input.data(), static_cast<int>(input.size()),
        nullptr, 0, nullptr, nullptr);
    if (utf8Len <= 0)
    {
        return std::string();
    }

    std::string utf8(static_cast<size_t>(utf8Len), '\0');
    WideCharToMultiByte(
        CP_UTF8, 0, input.data(), static_cast<int>(input.size()),
        utf8.data(), utf8Len, nullptr, nullptr);

    DWORD b64Len = 0;
    if (!CryptBinaryToStringA(
            reinterpret_cast<const BYTE*>(utf8.data()),
            static_cast<DWORD>(utf8.size()),
            CRYPT_STRING_BASE64 | CRYPT_STRING_NOCRLF,
            nullptr,
            &b64Len))
    {
        return std::string();
    }

    std::string result(b64Len, '\0');
    if (!CryptBinaryToStringA(
            reinterpret_cast<const BYTE*>(utf8.data()),
            static_cast<DWORD>(utf8.size()),
            CRYPT_STRING_BASE64 | CRYPT_STRING_NOCRLF,
            result.data(),
            &b64Len))
    {
        return std::string();
    }

    if (!result.empty() && result.back() == '\0')
    {
        result.pop_back();
    }
    return result;
}

bool Base64DecodeToWString(const std::string& b64, std::wstring& output)
{
    output.clear();
    if (b64.empty() || b64 == "-")
    {
        return true;
    }

    DWORD binLen = 0;
    if (!CryptStringToBinaryA(
            b64.data(),
            static_cast<DWORD>(b64.size()),
            CRYPT_STRING_BASE64,
            nullptr,
            &binLen,
            nullptr,
            nullptr))
    {
        return false;
    }

    if (binLen == 0)
    {
        return true;
    }

    std::vector<BYTE> raw(binLen, 0);
    if (!CryptStringToBinaryA(
            b64.data(),
            static_cast<DWORD>(b64.size()),
            CRYPT_STRING_BASE64,
            raw.data(),
            &binLen,
            nullptr,
            nullptr))
    {
        SecureZeroMemory(raw.data(), raw.size());
        return false;
    }

    int wideLen = MultiByteToWideChar(
        CP_UTF8, MB_ERR_INVALID_CHARS,
        reinterpret_cast<const char*>(raw.data()),
        static_cast<int>(binLen),
        nullptr, 0);
    if (wideLen <= 0)
    {
        SecureZeroMemory(raw.data(), raw.size());
        return false;
    }

    output.resize(static_cast<size_t>(wideLen));
    MultiByteToWideChar(
        CP_UTF8, MB_ERR_INVALID_CHARS,
        reinterpret_cast<const char*>(raw.data()),
        static_cast<int>(binLen),
        output.data(),
        wideLen);

    SecureZeroMemory(raw.data(), raw.size());
    return true;
}

void SecureWipeWString(std::wstring& s)
{
    if (!s.empty())
    {
        SecureZeroMemory(s.data(), s.size() * sizeof(wchar_t));
    }
    s.clear();
}

void SplitDomainAndUsername(const std::wstring& qualifiedName, std::wstring& domain, std::wstring& username)
{
    size_t slashPos = qualifiedName.find(L'\\');
    if (slashPos != std::wstring::npos)
    {
        domain = qualifiedName.substr(0, slashPos);
        username = qualifiedName.substr(slashPos + 1);
    }
    else
    {
        domain.clear();
        username = qualifiedName;
    }
}

HRESULT RetrieveNegotiateAuthPackage(_Out_ ULONG* pulAuthPackage)
{
    if (!pulAuthPackage)
    {
        return E_INVALIDARG;
    }
    *pulAuthPackage = 0;

    HANDLE hLsa = nullptr;
    NTSTATUS status = LsaConnectUntrusted(&hLsa);
    if (status < 0)
    {
        BioLog(L"LsaConnectUntrusted failed: 0x%08X", static_cast<unsigned int>(status));
        return HRESULT_FROM_NT(status);
    }

    LSA_STRING name{};
    name.Buffer = const_cast<PCHAR>(NEGOSSP_NAME_A);
    name.Length = static_cast<USHORT>(std::strlen(NEGOSSP_NAME_A));
    name.MaximumLength = name.Length;

    ULONG authPkg = 0;
    status = LsaLookupAuthenticationPackage(hLsa, &name, &authPkg);
    LsaDeregisterLogonProcess(hLsa);

    if (status < 0)
    {
        BioLog(L"LsaLookupAuthenticationPackage failed: 0x%08X", static_cast<unsigned int>(status));
        return HRESULT_FROM_NT(status);
    }

    *pulAuthPackage = authPkg;
    return S_OK;
}

static void CopyUnicodeStringIntoPackedBuffer(
    const std::wstring& src,
    BYTE* pbBase,
    BYTE*& pbCursor,
    UNICODE_STRING& outField)
{
    const size_t byteLen = src.size() * sizeof(wchar_t);
    outField.Length = static_cast<USHORT>(byteLen);
    outField.MaximumLength = static_cast<USHORT>(byteLen);
    if (byteLen > 0)
    {
        std::memcpy(pbCursor, src.data(), byteLen);
        outField.Buffer = reinterpret_cast<PWSTR>(static_cast<ULONG_PTR>(pbCursor - pbBase));
        pbCursor += byteLen;
    }
    else
    {
        outField.Buffer = nullptr;
    }
}

HRESULT PackKerbInteractiveUnlockLogon(
    CREDENTIAL_PROVIDER_USAGE_SCENARIO cpus,
    const std::wstring& domain,
    const std::wstring& username,
    const std::wstring& password,
    _Outptr_result_bytebuffer_(*pcbOut) BYTE** ppbOut,
    _Out_ DWORD* pcbOut)
{
    if (!ppbOut || !pcbOut)
    {
        return E_INVALIDARG;
    }
    *ppbOut = nullptr;
    *pcbOut = 0;

    const size_t domainBytes = domain.size() * sizeof(wchar_t);
    const size_t userBytes = username.size() * sizeof(wchar_t);
    const size_t passBytes = password.size() * sizeof(wchar_t);

    if (domainBytes > 0xFFFE || userBytes > 0xFFFE || passBytes > 0xFFFE)
    {
        return E_INVALIDARG;
    }

    const size_t totalSize = sizeof(KERB_INTERACTIVE_UNLOCK_LOGON) + domainBytes + userBytes + passBytes;
    BYTE* pbBuffer = static_cast<BYTE*>(CoTaskMemAlloc(totalSize));
    if (!pbBuffer)
    {
        return E_OUTOFMEMORY;
    }
    SecureZeroMemory(pbBuffer, totalSize);

    auto* pUnlock = reinterpret_cast<KERB_INTERACTIVE_UNLOCK_LOGON*>(pbBuffer);
    pUnlock->Logon.MessageType = (cpus == CPUS_UNLOCK_WORKSTATION)
        ? KerbWorkstationUnlockLogon
        : KerbInteractiveLogon;
    pUnlock->LogonId.LowPart = 0;
    pUnlock->LogonId.HighPart = 0;

    BYTE* pbCursor = pbBuffer + sizeof(KERB_INTERACTIVE_UNLOCK_LOGON);
    CopyUnicodeStringIntoPackedBuffer(domain, pbBuffer, pbCursor, pUnlock->Logon.LogonDomainName);
    CopyUnicodeStringIntoPackedBuffer(username, pbBuffer, pbCursor, pUnlock->Logon.UserName);
    CopyUnicodeStringIntoPackedBuffer(password, pbBuffer, pbCursor, pUnlock->Logon.Password);

    *ppbOut = pbBuffer;
    *pcbOut = static_cast<DWORD>(totalSize);
    return S_OK;
}

HRESULT DupFieldDescriptor(
    const BIO_FIELD_DESCRIPTOR_DEF& def,
    _Outptr_ CREDENTIAL_PROVIDER_FIELD_DESCRIPTOR** ppcpfd)
{
    if (!ppcpfd)
    {
        return E_INVALIDARG;
    }
    *ppcpfd = nullptr;

    auto* pDesc = static_cast<CREDENTIAL_PROVIDER_FIELD_DESCRIPTOR*>(
        CoTaskMemAlloc(sizeof(CREDENTIAL_PROVIDER_FIELD_DESCRIPTOR)));
    if (!pDesc)
    {
        return E_OUTOFMEMORY;
    }

    pDesc->dwFieldID = def.dwFieldID;
    pDesc->cpft = def.cpft;
    pDesc->guidFieldType = def.guidFieldType;
    pDesc->pszLabel = nullptr;

    if (def.pszLabel)
    {
        HRESULT hr = SHStrDupW(def.pszLabel, &pDesc->pszLabel);
        if (FAILED(hr))
        {
            CoTaskMemFree(pDesc);
            return hr;
        }
    }

    *ppcpfd = pDesc;
    return S_OK;
}

HBITMAP CreateSimpleLogoBitmap()
{
    const int w = 64;
    const int h = 64;

    BITMAPINFO bmi{};
    bmi.bmiHeader.biSize = sizeof(BITMAPINFOHEADER);
    bmi.bmiHeader.biWidth = w;
    bmi.bmiHeader.biHeight = -h; // top-down
    bmi.bmiHeader.biPlanes = 1;
    bmi.bmiHeader.biBitCount = 32;
    bmi.bmiHeader.biCompression = BI_RGB;

    uint32_t* pixels = nullptr;
    HDC hdc = GetDC(nullptr);
    HBITMAP hBmp = CreateDIBSection(hdc, &bmi, DIB_RGB_COLORS, reinterpret_cast<void**>(&pixels), nullptr, 0);
    if (hdc)
    {
        ReleaseDC(nullptr, hdc);
    }
    if (!hBmp || !pixels)
    {
        return nullptr;
    }

    // Draw a crisp circular cyan/slate emblem with a centered fingerprint-like arc motif
    const float cx = (w - 1) * 0.5f;
    const float cy = (h - 1) * 0.5f;
    for (int y = 0; y < h; ++y)
    {
        for (int x = 0; x < w; ++x)
        {
            const float dx = static_cast<float>(x) - cx;
            const float dy = static_cast<float>(y) - cy;
            const float r2 = dx * dx + dy * dy;

            uint32_t argb = 0xFF0F172A; // deep slate background (safe even if alpha is flattened)
            if (r2 <= 28.0f * 28.0f)
            {
                argb = 0xFF1E293B;
                // Concentric bright teal rings representing fingerprint ridges
                const float r = std::sqrtf(r2);
                const bool ring1 = (r >= 19.0f && r <= 21.5f);
                const bool ring2 = (r >= 13.0f && r <= 15.5f) && (dy < 11.0f);
                const bool ring3 = (r >= 7.0f && r <= 9.5f) && (dy < 8.0f);
                const bool core  = (r <= 3.5f);
                if (ring1 || ring2 || ring3 || core)
                {
                    argb = 0xFF38BDF8; // sky cyan accent
                }
            }
            pixels[y * w + x] = argb;
        }
    }

    return hBmp;
}
