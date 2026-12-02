#include "BioUnlockCredential.h"
#include "BioUnlockProvider.h"
#include "Helpers.h"

#include <utility>

CBioUnlockCredential::CBioUnlockCredential(
    CBioUnlockProvider* pParent,
    CREDENTIAL_PROVIDER_USAGE_SCENARIO cpus,
    std::wstring sid,
    std::wstring qualifiedUserName,
    std::wstring displayName)
    : _cRef(1)
    , _pParent(pParent)
    , _cpus(cpus)
    , _strSid(std::move(sid))
    , _strQualifiedUserName(std::move(qualifiedUserName))
    , _strDisplayName(std::move(displayName))
    , _pCredEvents(nullptr)
    , _hasPendingUnlock(false)
{
    InitializeCriticalSection(&_cs);
    DllAddRef();
}

CBioUnlockCredential::~CBioUnlockCredential()
{
    ClearPendingUnlock();
    if (_pCredEvents)
    {
        _pCredEvents->Release();
        _pCredEvents = nullptr;
    }
    DeleteCriticalSection(&_cs);
    DllRelease();
}

void CBioUnlockCredential::DetachProvider()
{
    EnterCriticalSection(&_cs);
    _pParent = nullptr;
    LeaveCriticalSection(&_cs);
}

void CBioUnlockCredential::SetPendingUnlock(
    const std::wstring& domain,
    const std::wstring& username,
    const std::wstring& password)
{
    EnterCriticalSection(&_cs);
    SecureWipeWString(_strPassword);
    _strOverrideDomain = domain;
    _strOverrideUser = username;
    _strPassword = password;
    _hasPendingUnlock = true;
    LeaveCriticalSection(&_cs);
}

void CBioUnlockCredential::ClearPendingUnlock()
{
    EnterCriticalSection(&_cs);
    SecureWipeWString(_strPassword);
    _strOverrideDomain.clear();
    _strOverrideUser.clear();
    _hasPendingUnlock = false;
    LeaveCriticalSection(&_cs);
}

bool CBioUnlockCredential::HasPendingUnlock() const
{
    EnterCriticalSection(&_cs);
    bool val = _hasPendingUnlock;
    LeaveCriticalSection(&_cs);
    return val;
}

IFACEMETHODIMP_(ULONG) CBioUnlockCredential::AddRef()
{
    return InterlockedIncrement(&_cRef);
}

IFACEMETHODIMP_(ULONG) CBioUnlockCredential::Release()
{
    LONG cRef = InterlockedDecrement(&_cRef);
    if (cRef == 0)
    {
        delete this;
    }
    return static_cast<ULONG>(cRef);
}

IFACEMETHODIMP CBioUnlockCredential::QueryInterface(REFIID riid, _COM_Outptr_ void** ppv)
{
    if (!ppv)
    {
        return E_INVALIDARG;
    }
    *ppv = nullptr;

    if (riid == IID_IUnknown ||
        riid == IID_ICredentialProviderCredential ||
        riid == IID_ICredentialProviderCredential2)
    {
        *ppv = static_cast<ICredentialProviderCredential2*>(this);
        AddRef();
        return S_OK;
    }

    return E_NOINTERFACE;
}

IFACEMETHODIMP CBioUnlockCredential::Advise(_In_ ICredentialProviderCredentialEvents* pcpce)
{
    EnterCriticalSection(&_cs);
    if (_pCredEvents)
    {
        _pCredEvents->Release();
        _pCredEvents = nullptr;
    }
    if (pcpce)
    {
        _pCredEvents = pcpce;
        _pCredEvents->AddRef();
    }
    LeaveCriticalSection(&_cs);
    return S_OK;
}

IFACEMETHODIMP CBioUnlockCredential::UnAdvise()
{
    EnterCriticalSection(&_cs);
    if (_pCredEvents)
    {
        _pCredEvents->Release();
        _pCredEvents = nullptr;
    }
    LeaveCriticalSection(&_cs);
    return S_OK;
}

IFACEMETHODIMP CBioUnlockCredential::SetSelected(_Out_ BOOL* pbAutoLogon)
{
    if (!pbAutoLogon)
    {
        return E_INVALIDARG;
    }
    *pbAutoLogon = HasPendingUnlock() ? TRUE : FALSE;
    BioLog(L"Credential::SetSelected autoLogon=%d", *pbAutoLogon ? 1 : 0);
    return S_OK;
}

IFACEMETHODIMP CBioUnlockCredential::SetDeselected()
{
    return S_OK;
}

IFACEMETHODIMP CBioUnlockCredential::GetFieldState(
    DWORD dwFieldID,
    _Out_ CREDENTIAL_PROVIDER_FIELD_STATE* pcpfs,
    _Out_ CREDENTIAL_PROVIDER_FIELD_INTERACTIVE_STATE* pcpfis)
{
    if (!pcpfs || !pcpfis)
    {
        return E_INVALIDARG;
    }

    *pcpfis = CPFIS_NONE;
    switch (dwFieldID)
    {
    case BIO_FI_TILEIMAGE:
        *pcpfs = CPFS_DISPLAY_IN_BOTH;
        return S_OK;
    case BIO_FI_LABEL:
    case BIO_FI_STATUS:
        *pcpfs = CPFS_DISPLAY_IN_SELECTED_TILE;
        return S_OK;
    default:
        return E_INVALIDARG;
    }
}

IFACEMETHODIMP CBioUnlockCredential::GetStringValue(DWORD dwFieldID, _Outptr_ PWSTR* ppwsz)
{
    if (!ppwsz)
    {
        return E_INVALIDARG;
    }
    *ppwsz = nullptr;

    switch (dwFieldID)
    {
    case BIO_FI_LABEL:
        return SHStrDupW(L"\u624B\u673A\u6307\u7EB9\u89E3\u9501 (BioUnlock)", ppwsz);
    case BIO_FI_STATUS:
        return SHStrDupW(L"\u8BF7\u5728\u624B\u673A App \u4E0A\u6309\u4E0B\u6307\u7EB9\u4EE5\u89E3\u9501", ppwsz);
    default:
        return E_INVALIDARG;
    }
}

IFACEMETHODIMP CBioUnlockCredential::GetBitmapValue(DWORD dwFieldID, _Outptr_ HBITMAP* phbmp)
{
    if (!phbmp)
    {
        return E_INVALIDARG;
    }
    *phbmp = nullptr;

    if (dwFieldID == BIO_FI_TILEIMAGE)
    {
        *phbmp = CreateSimpleLogoBitmap();
        return (*phbmp != nullptr) ? S_OK : E_FAIL;
    }
    return E_INVALIDARG;
}

IFACEMETHODIMP CBioUnlockCredential::GetCheckboxValue(DWORD, _Out_ BOOL*, _Outptr_ PWSTR*)
{
    return E_NOTIMPL;
}

IFACEMETHODIMP CBioUnlockCredential::GetSubmitButtonValue(DWORD, _Out_ DWORD*)
{
    return E_NOTIMPL;
}

IFACEMETHODIMP CBioUnlockCredential::GetComboBoxValueCount(DWORD, _Out_ DWORD*, _Out_ DWORD*)
{
    return E_NOTIMPL;
}

IFACEMETHODIMP CBioUnlockCredential::GetComboBoxValueAt(DWORD, DWORD, _Outptr_ PWSTR*)
{
    return E_NOTIMPL;
}

IFACEMETHODIMP CBioUnlockCredential::SetStringValue(DWORD, _In_ PCWSTR)
{
    return E_NOTIMPL;
}

IFACEMETHODIMP CBioUnlockCredential::SetCheckboxValue(DWORD, BOOL)
{
    return E_NOTIMPL;
}

IFACEMETHODIMP CBioUnlockCredential::SetComboBoxSelectedValue(DWORD, DWORD)
{
    return E_NOTIMPL;
}

IFACEMETHODIMP CBioUnlockCredential::CommandLinkClicked(DWORD)
{
    return E_NOTIMPL;
}

IFACEMETHODIMP CBioUnlockCredential::GetSerialization(
    _Out_ CREDENTIAL_PROVIDER_GET_SERIALIZATION_RESPONSE* pcpgsr,
    _Out_ CREDENTIAL_PROVIDER_CREDENTIAL_SERIALIZATION* pcpcs,
    _Outptr_result_maybenull_ PWSTR* ppwszOptionalStatusText,
    _Out_ CREDENTIAL_PROVIDER_STATUS_ICON* pcpsiOptionalStatusIcon)
{
    if (!pcpgsr || !pcpcs || !ppwszOptionalStatusText || !pcpsiOptionalStatusIcon)
    {
        return E_INVALIDARG;
    }

    *pcpgsr = CPGSR_NO_CREDENTIAL_FINISHED;
    ZeroMemory(pcpcs, sizeof(*pcpcs));
    *ppwszOptionalStatusText = nullptr;
    *pcpsiOptionalStatusIcon = CPSI_NONE;

    std::wstring domain;
    std::wstring username;
    std::wstring password;
    bool hasUnlock = false;

    EnterCriticalSection(&_cs);
    if (_hasPendingUnlock)
    {
        hasUnlock = true;
        domain = _strOverrideDomain;
        username = _strOverrideUser;
        password = std::move(_strPassword);
        SecureWipeWString(_strPassword);
        _strOverrideDomain.clear();
        _strOverrideUser.clear();
        _hasPendingUnlock = false;
    }
    LeaveCriticalSection(&_cs);

    if (!hasUnlock)
    {
        BioLog(L"GetSerialization called with no pending unlock; waiting for phone trigger.");
        return S_OK;
    }

    if (username.empty())
    {
        SplitDomainAndUsername(_strQualifiedUserName, domain, username);
    }

    ULONG authPkg = 0;
    HRESULT hr = RetrieveNegotiateAuthPackage(&authPkg);
    if (FAILED(hr))
    {
        SecureWipeWString(password);
        SHStrDupW(L"BioUnlock: \u65E0\u6CD5\u83B7\u53D6 Negotiate \u8BA4\u8BC1\u5305", ppwszOptionalStatusText);
        *pcpsiOptionalStatusIcon = CPSI_ERROR;
        return S_OK;
    }

    BYTE* pbPacked = nullptr;
    DWORD cbPacked = 0;
    hr = PackKerbInteractiveUnlockLogon(_cpus, domain, username, password, &pbPacked, &cbPacked);
    SecureWipeWString(password);

    if (FAILED(hr) || !pbPacked)
    {
        SHStrDupW(L"BioUnlock: \u51ED\u636E\u5E8F\u5217\u5316\u5931\u8D25", ppwszOptionalStatusText);
        *pcpsiOptionalStatusIcon = CPSI_ERROR;
        return S_OK;
    }

    pcpcs->ulAuthenticationPackage = authPkg;
    pcpcs->clsidCredentialProvider = CLSID_BioUnlockProvider;
    pcpcs->cbSerialization = cbPacked;
    pcpcs->rgbSerialization = pbPacked;

    *pcpgsr = CPGSR_RETURN_CREDENTIAL_FINISHED;
    BioLog(L"GetSerialization returning credential for user=%s (domain=%s, size=%lu)",
        username.c_str(), domain.c_str(), cbPacked);
    return S_OK;
}

IFACEMETHODIMP CBioUnlockCredential::ReportResult(
    NTSTATUS ntsStatus,
    NTSTATUS ntsSubstatus,
    _Outptr_result_maybenull_ PWSTR* ppwszOptionalStatusText,
    _Out_ CREDENTIAL_PROVIDER_STATUS_ICON* pcpsiOptionalStatusIcon)
{
    BioLog(L"ReportResult status=0x%08X substatus=0x%08X",
        static_cast<unsigned int>(ntsStatus),
        static_cast<unsigned int>(ntsSubstatus));

    CBioUnlockProvider* pParent = nullptr;
    EnterCriticalSection(&_cs);
    pParent = _pParent;
    LeaveCriticalSection(&_cs);

    if (pParent)
    {
        pParent->SendResultLine(ntsStatus, ntsSubstatus);
    }

    if (ppwszOptionalStatusText)
    {
        *ppwszOptionalStatusText = nullptr;
        if (ntsStatus < 0)
        {
            SHStrDupW(
                L"\u89E3\u9501\u5931\u8D25\uFF0C\u8BF7\u4F7F\u7528 PIN \u767B\u5F55\u6216\u68C0\u67E5 PC \u7AEF\u5BC6\u7801/\u767B\u5F55\u9009\u9879\u8BBE\u7F6E",
                ppwszOptionalStatusText);
        }
    }
    if (pcpsiOptionalStatusIcon)
    {
        *pcpsiOptionalStatusIcon = (ntsStatus < 0) ? CPSI_ERROR : CPSI_SUCCESS;
    }

    return S_OK;
}

IFACEMETHODIMP CBioUnlockCredential::GetUserSid(_Outptr_result_maybenull_ PWSTR* ppszSid)
{
    if (!ppszSid)
    {
        return E_INVALIDARG;
    }
    *ppszSid = nullptr;
    if (_strSid.empty())
    {
        return S_FALSE;
    }
    return SHStrDupW(_strSid.c_str(), ppszSid);
}
