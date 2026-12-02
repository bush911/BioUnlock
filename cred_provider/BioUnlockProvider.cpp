#include "BioUnlockProvider.h"
#include "Helpers.h"

#include <new>
#include <sstream>

namespace
{
struct WorkerContext
{
    CBioUnlockProvider* pSelf;
    HANDLE hStopDup;
};
}

CBioUnlockProvider::CBioUnlockProvider()
    : _cRef(1)
    , _cpus(CPUS_INVALID)
    , _dwGitCookie(0)
    , _upAdviseContext(0)
    , _hStopEvent(nullptr)
    , _hWorkerThread(nullptr)
    , _hPipe(INVALID_HANDLE_VALUE)
    , _autoUnlockReady(FALSE)
    , _autoUnlockIndex(0)
    , _readySentForCurrentPipe(false)
{
    InitializeCriticalSection(&_csState);
    InitializeCriticalSection(&_csPipe);
    DllAddRef();
}

CBioUnlockProvider::~CBioUnlockProvider()
{
    UnAdvise();
    ClearCredentials();
    DeleteCriticalSection(&_csPipe);
    DeleteCriticalSection(&_csState);
    DllRelease();
}

void CBioUnlockProvider::ClearCredentials()
{
    std::vector<CBioUnlockCredential*> oldCreds;
    EnterCriticalSection(&_csState);
    oldCreds.swap(_creds);
    LeaveCriticalSection(&_csState);

    for (CBioUnlockCredential* cred : oldCreds)
    {
        if (cred)
        {
            cred->DetachProvider();
            cred->Release();
        }
    }
}

IFACEMETHODIMP_(ULONG) CBioUnlockProvider::AddRef()
{
    return InterlockedIncrement(&_cRef);
}

IFACEMETHODIMP_(ULONG) CBioUnlockProvider::Release()
{
    LONG cRef = InterlockedDecrement(&_cRef);
    if (cRef == 0)
    {
        delete this;
    }
    return static_cast<ULONG>(cRef);
}

IFACEMETHODIMP CBioUnlockProvider::QueryInterface(REFIID riid, _COM_Outptr_ void** ppv)
{
    if (!ppv)
    {
        return E_INVALIDARG;
    }
    *ppv = nullptr;

    if (riid == IID_IUnknown || riid == IID_ICredentialProvider)
    {
        *ppv = static_cast<ICredentialProvider*>(this);
        AddRef();
        return S_OK;
    }
    if (riid == IID_ICredentialProviderSetUserArray)
    {
        *ppv = static_cast<ICredentialProviderSetUserArray*>(this);
        AddRef();
        return S_OK;
    }

    return E_NOINTERFACE;
}

IFACEMETHODIMP CBioUnlockProvider::SetUsageScenario(CREDENTIAL_PROVIDER_USAGE_SCENARIO cpus, DWORD dwFlags)
{
    UNREFERENCED_PARAMETER(dwFlags);

    if (cpus != CPUS_UNLOCK_WORKSTATION && cpus != CPUS_LOGON)
    {
        return E_NOTIMPL;
    }

    // Boot-safety guard: if BioUnlockPC is NOT running (pipe does not exist),
    // return E_NOTIMPL immediately in <1ms so stock Windows login runs cleanly.
    if (!WaitNamedPipeW(BIOUNLOCK_PIPE_NAME, NMPWAIT_NOWAIT))
    {
        DWORD err = GetLastError();
        if (err == ERROR_FILE_NOT_FOUND)
        {
            BioLog(L"SetUsageScenario(%d): Pipe not present (BioUnlockPC offline). Bypassing.", static_cast<int>(cpus));
            return E_NOTIMPL;
        }
        // ERROR_SEM_TIMEOUT / ERROR_PIPE_BUSY means the pipe server IS running.
    }

    EnterCriticalSection(&_csState);
    _cpus = cpus;
    LeaveCriticalSection(&_csState);

    BioLog(L"SetUsageScenario(%d) accepted.", static_cast<int>(cpus));
    return S_OK;
}

IFACEMETHODIMP CBioUnlockProvider::SetSerialization(_In_ const CREDENTIAL_PROVIDER_CREDENTIAL_SERIALIZATION* pcpcs)
{
    UNREFERENCED_PARAMETER(pcpcs);
    return E_NOTIMPL;
}

IFACEMETHODIMP CBioUnlockProvider::SetUserArray(_In_ ICredentialProviderUserArray* users)
{
    if (!users)
    {
        return E_INVALIDARG;
    }

    ClearCredentials();

    DWORD count = 0;
    HRESULT hr = users->GetCount(&count);
    if (FAILED(hr))
    {
        return hr;
    }

    std::vector<CBioUnlockCredential*> newCreds;
    newCreds.reserve(count);

    for (DWORD i = 0; i < count; ++i)
    {
        ICredentialProviderUser* pUser = nullptr;
        hr = users->GetAt(i, &pUser);
        if (FAILED(hr) || !pUser)
        {
            continue;
        }

        PWSTR pszSid = nullptr;
        PWSTR pszQualified = nullptr;
        PWSTR pszDisplay = nullptr;

        pUser->GetSid(&pszSid);
        if (FAILED(pUser->GetStringValue(PKEY_Identity_QualifiedUserName, &pszQualified)) || !pszQualified)
        {
            if (pszQualified)
            {
                CoTaskMemFree(pszQualified);
                pszQualified = nullptr;
            }
            pUser->GetStringValue(PKEY_Identity_UserName, &pszQualified);
        }
        pUser->GetStringValue(PKEY_Identity_DisplayName, &pszDisplay);

        std::wstring sid = pszSid ? pszSid : L"";
        std::wstring qualified = pszQualified ? pszQualified : L"";
        std::wstring display = pszDisplay ? pszDisplay : qualified;

        if (pszSid) CoTaskMemFree(pszSid);
        if (pszQualified) CoTaskMemFree(pszQualified);
        if (pszDisplay) CoTaskMemFree(pszDisplay);
        pUser->Release();

        auto* pCred = new (std::nothrow) CBioUnlockCredential(
            this,
            _cpus,
            sid,
            qualified,
            display);
        if (pCred)
        {
            newCreds.push_back(pCred);
            BioLog(L"User[%lu] SID=%s Qualified=%s", i, sid.c_str(), qualified.c_str());
        }
    }

    EnterCriticalSection(&_csState);
    _creds = std::move(newCreds);
    _readySentForCurrentPipe = false;
    LeaveCriticalSection(&_csState);

    SendReadyMessages();
    return S_OK;
}

IFACEMETHODIMP CBioUnlockProvider::Advise(_In_ ICredentialProviderEvents* pcpe, UINT_PTR upAdviseContext)
{
    UnAdvise();

    if (!pcpe)
    {
        return E_INVALIDARG;
    }

    IGlobalInterfaceTable* pGit = nullptr;
    HRESULT hr = CoCreateInstance(
        CLSID_StdGlobalInterfaceTable,
        nullptr,
        CLSCTX_INPROC_SERVER,
        IID_PPV_ARGS(&pGit));
    if (FAILED(hr) || !pGit)
    {
        BioLog(L"Advise: CoCreateInstance GIT failed 0x%08X", static_cast<unsigned int>(hr));
        return hr;
    }

    DWORD cookie = 0;
    hr = pGit->RegisterInterfaceInGlobal(pcpe, IID_ICredentialProviderEvents, &cookie);
    pGit->Release();
    if (FAILED(hr))
    {
        BioLog(L"Advise: RegisterInterfaceInGlobal failed 0x%08X", static_cast<unsigned int>(hr));
        return hr;
    }

    HANDLE hStop = CreateEventW(nullptr, TRUE, FALSE, nullptr);
    if (!hStop)
    {
        IGlobalInterfaceTable* pGitCleanup = nullptr;
        if (SUCCEEDED(CoCreateInstance(CLSID_StdGlobalInterfaceTable, nullptr, CLSCTX_INPROC_SERVER, IID_PPV_ARGS(&pGitCleanup))))
        {
            pGitCleanup->RevokeInterfaceFromGlobal(cookie);
            pGitCleanup->Release();
        }
        return HRESULT_FROM_WIN32(GetLastError());
    }

    HANDLE hStopDup = nullptr;
    if (!DuplicateHandle(
            GetCurrentProcess(),
            hStop,
            GetCurrentProcess(),
            &hStopDup,
            0,
            FALSE,
            DUPLICATE_SAME_ACCESS))
    {
        DWORD err = GetLastError();
        CloseHandle(hStop);
        IGlobalInterfaceTable* pGitCleanup = nullptr;
        if (SUCCEEDED(CoCreateInstance(CLSID_StdGlobalInterfaceTable, nullptr, CLSCTX_INPROC_SERVER, IID_PPV_ARGS(&pGitCleanup))))
        {
            pGitCleanup->RevokeInterfaceFromGlobal(cookie);
            pGitCleanup->Release();
        }
        return HRESULT_FROM_WIN32(err);
    }

    auto* pCtx = new (std::nothrow) WorkerContext{ this, hStopDup };
    if (!pCtx)
    {
        CloseHandle(hStopDup);
        CloseHandle(hStop);
        IGlobalInterfaceTable* pGitCleanup = nullptr;
        if (SUCCEEDED(CoCreateInstance(CLSID_StdGlobalInterfaceTable, nullptr, CLSCTX_INPROC_SERVER, IID_PPV_ARGS(&pGitCleanup))))
        {
            pGitCleanup->RevokeInterfaceFromGlobal(cookie);
            pGitCleanup->Release();
        }
        return E_OUTOFMEMORY;
    }

    EnterCriticalSection(&_csState);
    _dwGitCookie = cookie;
    _upAdviseContext = upAdviseContext;
    _hStopEvent = hStop;
    LeaveCriticalSection(&_csState);

    AddRef(); // held by worker thread
    HANDLE hThread = CreateThread(nullptr, 0, WorkerThreadProc, pCtx, 0, nullptr);
    if (!hThread)
    {
        DWORD err = GetLastError();
        delete pCtx;
        CloseHandle(hStopDup);
        Release();
        UnAdvise();
        return HRESULT_FROM_WIN32(err);
    }

    EnterCriticalSection(&_csState);
    _hWorkerThread = hThread;
    LeaveCriticalSection(&_csState);

    BioLog(L"Advise succeeded, worker thread started.");
    return S_OK;
}

IFACEMETHODIMP CBioUnlockProvider::UnAdvise()
{
    HANDLE hThread = nullptr;
    HANDLE hStop = nullptr;
    DWORD cookie = 0;

    EnterCriticalSection(&_csState);
    hThread = _hWorkerThread;
    _hWorkerThread = nullptr;
    hStop = _hStopEvent;
    _hStopEvent = nullptr;
    cookie = _dwGitCookie;
    _dwGitCookie = 0;
    _upAdviseContext = 0;
    _autoUnlockReady = FALSE;
    LeaveCriticalSection(&_csState);

    if (hStop)
    {
        SetEvent(hStop);
    }

    EnterCriticalSection(&_csPipe);
    if (_hPipe != INVALID_HANDLE_VALUE)
    {
        CancelIoEx(_hPipe, nullptr);
        CloseHandle(_hPipe);
        _hPipe = INVALID_HANDLE_VALUE;
    }
    LeaveCriticalSection(&_csPipe);

    if (hThread)
    {
        WaitForSingleObject(hThread, 2000);
        CloseHandle(hThread);
    }

    if (hStop)
    {
        CloseHandle(hStop);
    }

    if (cookie != 0)
    {
        IGlobalInterfaceTable* pGit = nullptr;
        if (SUCCEEDED(CoCreateInstance(CLSID_StdGlobalInterfaceTable, nullptr, CLSCTX_INPROC_SERVER, IID_PPV_ARGS(&pGit))) && pGit)
        {
            pGit->RevokeInterfaceFromGlobal(cookie);
            pGit->Release();
        }
    }

    return S_OK;
}

IFACEMETHODIMP CBioUnlockProvider::GetFieldDescriptorCount(_Out_ DWORD* pdwCount)
{
    if (!pdwCount)
    {
        return E_INVALIDARG;
    }
    *pdwCount = BIO_FI_NUM_FIELDS;
    return S_OK;
}

IFACEMETHODIMP CBioUnlockProvider::GetFieldDescriptorAt(
    DWORD dwIndex,
    _Outptr_ CREDENTIAL_PROVIDER_FIELD_DESCRIPTOR** ppcpfd)
{
    if (!ppcpfd)
    {
        return E_INVALIDARG;
    }
    *ppcpfd = nullptr;

    if (dwIndex >= BIO_FI_NUM_FIELDS)
    {
        return E_INVALIDARG;
    }

    return DupFieldDescriptor(s_rgBioFieldDescriptors[dwIndex], ppcpfd);
}

IFACEMETHODIMP CBioUnlockProvider::GetCredentialCount(
    _Out_ DWORD* pdwCount,
    _Out_ DWORD* pdwDefault,
    _Out_ BOOL* pbAutoLogonWithDefault)
{
    if (!pdwCount || !pdwDefault || !pbAutoLogonWithDefault)
    {
        return E_INVALIDARG;
    }

    EnterCriticalSection(&_csState);
    *pdwCount = static_cast<DWORD>(_creds.size());
    if (_autoUnlockReady && _autoUnlockIndex < _creds.size())
    {
        *pdwDefault = _autoUnlockIndex;
        *pbAutoLogonWithDefault = TRUE;
        _autoUnlockReady = FALSE;
        BioLog(L"GetCredentialCount: auto-unlock armed for index=%lu", _autoUnlockIndex);
    }
    else
    {
        *pdwDefault = CREDENTIAL_PROVIDER_NO_DEFAULT;
        *pbAutoLogonWithDefault = FALSE;
    }
    LeaveCriticalSection(&_csState);

    return S_OK;
}

IFACEMETHODIMP CBioUnlockProvider::GetCredentialAt(
    DWORD dwIndex,
    _Outptr_ ICredentialProviderCredential** ppcpc)
{
    if (!ppcpc)
    {
        return E_INVALIDARG;
    }
    *ppcpc = nullptr;

    EnterCriticalSection(&_csState);
    CBioUnlockCredential* pCred = (dwIndex < _creds.size()) ? _creds[dwIndex] : nullptr;
    if (pCred)
    {
        pCred->AddRef();
    }
    LeaveCriticalSection(&_csState);

    if (!pCred)
    {
        return E_INVALIDARG;
    }

    HRESULT hr = pCred->QueryInterface(IID_PPV_ARGS(ppcpc));
    pCred->Release();
    return hr;
}

DWORD WINAPI CBioUnlockProvider::WorkerThreadProc(LPVOID lpParam)
{
    auto* pCtx = static_cast<WorkerContext*>(lpParam);
    if (pCtx)
    {
        CBioUnlockProvider* pSelf = pCtx->pSelf;
        HANDLE hStopDup = pCtx->hStopDup;
        delete pCtx;
        if (pSelf)
        {
            pSelf->WorkerLoop(hStopDup);
            pSelf->Release();
        }
        if (hStopDup)
        {
            CloseHandle(hStopDup);
        }
    }
    return 0;
}

bool CBioUnlockProvider::WritePipeString(const std::string& text)
{
    if (text.empty())
    {
        return true;
    }

    EnterCriticalSection(&_csPipe);
    HANDLE hPipe = _hPipe;
    if (hPipe == INVALID_HANDLE_VALUE)
    {
        LeaveCriticalSection(&_csPipe);
        return false;
    }

    OVERLAPPED ov{};
    ov.hEvent = CreateEventW(nullptr, TRUE, FALSE, nullptr);
    if (!ov.hEvent)
    {
        LeaveCriticalSection(&_csPipe);
        return false;
    }

    DWORD bytesWritten = 0;
    BOOL ok = WriteFile(hPipe, text.data(), static_cast<DWORD>(text.size()), &bytesWritten, &ov);
    if (!ok)
    {
        DWORD err = GetLastError();
        if (err == ERROR_IO_PENDING)
        {
            DWORD waitRes = WaitForSingleObject(ov.hEvent, 500);
            if (waitRes == WAIT_OBJECT_0)
            {
                ok = GetOverlappedResult(hPipe, &ov, &bytesWritten, FALSE);
            }
            else
            {
                CancelIoEx(hPipe, &ov);
                ok = FALSE;
            }
        }
    }

    CloseHandle(ov.hEvent);
    LeaveCriticalSection(&_csPipe);
    return ok != FALSE;
}

void CBioUnlockProvider::SendReadyMessages()
{
    EnterCriticalSection(&_csPipe);
    bool pipeOpen = (_hPipe != INVALID_HANDLE_VALUE);
    LeaveCriticalSection(&_csPipe);
    if (!pipeOpen)
    {
        return;
    }

    std::vector<std::string> lines;
    EnterCriticalSection(&_csState);
    if (!_readySentForCurrentPipe && !_creds.empty())
    {
        const char* scenario = (_cpus == CPUS_UNLOCK_WORKSTATION) ? "UNLOCK" : "LOGON";
        for (CBioUnlockCredential* pCred : _creds)
        {
            if (!pCred) continue;
            std::string sidB64 = Base64EncodeUtf8(pCred->GetSidString());
            std::string userB64 = Base64EncodeUtf8(pCred->GetQualifiedUserName());
            lines.push_back("READY " + sidB64 + " " + userB64 + " " + scenario + "\n");
        }
        _readySentForCurrentPipe = true;
    }
    LeaveCriticalSection(&_csState);

    for (const std::string& line : lines)
    {
        WritePipeString(line);
    }
}

void CBioUnlockProvider::SendResultLine(NTSTATUS ntsStatus, NTSTATUS ntsSubstatus)
{
    char buf[96]{};
    _snprintf_s(
        buf,
        _countof(buf),
        _TRUNCATE,
        "RESULT 0x%08X 0x%08X\n",
        static_cast<unsigned int>(ntsStatus),
        static_cast<unsigned int>(ntsSubstatus));
    WritePipeString(std::string(buf));
}

void CBioUnlockProvider::TriggerCredentialsChanged()
{
    DWORD cookie = 0;
    UINT_PTR adviseCtx = 0;
    EnterCriticalSection(&_csState);
    cookie = _dwGitCookie;
    adviseCtx = _upAdviseContext;
    LeaveCriticalSection(&_csState);

    if (cookie == 0)
    {
        return;
    }

    IGlobalInterfaceTable* pGit = nullptr;
    HRESULT hr = CoCreateInstance(
        CLSID_StdGlobalInterfaceTable,
        nullptr,
        CLSCTX_INPROC_SERVER,
        IID_PPV_ARGS(&pGit));
    if (FAILED(hr) || !pGit)
    {
        BioLog(L"TriggerCredentialsChanged: GIT create failed 0x%08X", static_cast<unsigned int>(hr));
        return;
    }

    ICredentialProviderEvents* pEvents = nullptr;
    hr = pGit->GetInterfaceFromGlobal(cookie, IID_PPV_ARGS(&pEvents));
    pGit->Release();
    if (SUCCEEDED(hr) && pEvents)
    {
        hr = pEvents->CredentialsChanged(adviseCtx);
        BioLog(L"CredentialsChanged returned 0x%08X", static_cast<unsigned int>(hr));
        pEvents->Release();
    }
    else
    {
        BioLog(L"GetInterfaceFromGlobal failed 0x%08X", static_cast<unsigned int>(hr));
    }
}

void CBioUnlockProvider::HandlePipeCommand(const std::string& rawLine)
{
    std::string line = rawLine;
    while (!line.empty() && (line.back() == '\r' || line.back() == '\n'))
    {
        line.pop_back();
    }
    if (line.empty())
    {
        return;
    }

    if (line == "PING")
    {
        WritePipeString("PONG\n");
        return;
    }

    if (line.rfind("UNLOCK ", 0) == 0)
    {
        std::istringstream iss(line);
        std::string cmd, sidB64, domainB64, userB64, passB64;
        iss >> cmd >> sidB64 >> domainB64 >> userB64 >> passB64;

        std::wstring targetSid, domain, user, password;
        bool ok = Base64DecodeToWString(sidB64, targetSid)
            && Base64DecodeToWString(domainB64, domain)
            && Base64DecodeToWString(userB64, user)
            && Base64DecodeToWString(passB64, password);

        if (!passB64.empty())
        {
            SecureZeroMemory(passB64.data(), passB64.size());
        }

        if (!ok || password.empty())
        {
            SecureWipeWString(password);
            BioLog(L"UNLOCK command malformed or empty password.");
            SendResultLine(static_cast<NTSTATUS>(0xC000000D), 0); // STATUS_INVALID_PARAMETER
            return;
        }

        DWORD matchedIdx = MAXDWORD;
        EnterCriticalSection(&_csState);
        for (DWORD i = 0; i < static_cast<DWORD>(_creds.size()); ++i)
        {
            if (!_creds[i]) continue;
            if (!targetSid.empty() && _wcsicmp(_creds[i]->GetSidString().c_str(), targetSid.c_str()) == 0)
            {
                matchedIdx = i;
                break;
            }
        }
        if (matchedIdx == MAXDWORD && targetSid.empty() && !_creds.empty())
        {
            matchedIdx = 0;
        }

        if (matchedIdx != MAXDWORD)
        {
            _creds[matchedIdx]->SetPendingUnlock(domain, user, password);
            _autoUnlockIndex = matchedIdx;
            _autoUnlockReady = TRUE;
        }
        LeaveCriticalSection(&_csState);

        SecureWipeWString(password);

        if (matchedIdx == MAXDWORD)
        {
            BioLog(L"UNLOCK target SID not found in user array.");
            SendResultLine(static_cast<NTSTATUS>(0xC0000064), 0); // STATUS_NO_SUCH_USER
            return;
        }

        BioLog(L"UNLOCK accepted for credential index %lu, triggering CredentialsChanged.", matchedIdx);
        TriggerCredentialsChanged();
    }
}

void CBioUnlockProvider::WorkerLoop(HANDLE hStop)
{
    HRESULT hrCom = CoInitializeEx(nullptr, COINIT_MULTITHREADED);

    HANDLE hReadEvent = CreateEventW(nullptr, TRUE, FALSE, nullptr);
    if (!hStop || !hReadEvent)
    {
        if (hReadEvent) CloseHandle(hReadEvent);
        if (SUCCEEDED(hrCom)) CoUninitialize();
        return;
    }

    while (WaitForSingleObject(hStop, 0) != WAIT_OBJECT_0)
    {
        HANDLE hPipe = CreateFileW(
            BIOUNLOCK_PIPE_NAME,
            GENERIC_READ | GENERIC_WRITE,
            0,
            nullptr,
            OPEN_EXISTING,
            FILE_FLAG_OVERLAPPED,
            nullptr);

        if (hPipe == INVALID_HANDLE_VALUE)
        {
            DWORD err = GetLastError();
            if (err == ERROR_PIPE_BUSY)
            {
                WaitNamedPipeW(BIOUNLOCK_PIPE_NAME, 200);
                if (WaitForSingleObject(hStop, 50) == WAIT_OBJECT_0) break;
            }
            else
            {
                if (WaitForSingleObject(hStop, 400) == WAIT_OBJECT_0) break;
            }
            continue;
        }

        EnterCriticalSection(&_csPipe);
        _hPipe = hPipe;
        LeaveCriticalSection(&_csPipe);

        EnterCriticalSection(&_csState);
        _readySentForCurrentPipe = false;
        LeaveCriticalSection(&_csState);

        BioLog(L"Connected to BioUnlockBridge pipe.");
        SendReadyMessages();

        std::string lineBuffer;
        char readBuf[4096]{};

        while (WaitForSingleObject(hStop, 0) != WAIT_OBJECT_0)
        {
            ResetEvent(hReadEvent);
            OVERLAPPED ov{};
            ov.hEvent = hReadEvent;

            DWORD bytesRead = 0;
            BOOL ok = ReadFile(hPipe, readBuf, sizeof(readBuf), &bytesRead, &ov);
            if (!ok)
            {
                DWORD err = GetLastError();
                if (err == ERROR_IO_PENDING)
                {
                    HANDLE waits[2] = { hReadEvent, hStop };
                    DWORD waitRes = WaitForMultipleObjects(2, waits, FALSE, INFINITE);
                    if (waitRes == WAIT_OBJECT_0 + 1)
                    {
                        CancelIoEx(hPipe, &ov);
                        break;
                    }
                    if (waitRes != WAIT_OBJECT_0)
                    {
                        CancelIoEx(hPipe, &ov);
                        break;
                    }
                    if (!GetOverlappedResult(hPipe, &ov, &bytesRead, FALSE))
                    {
                        break;
                    }
                }
                else
                {
                    break;
                }
            }

            if (bytesRead == 0)
            {
                break;
            }

            lineBuffer.append(readBuf, bytesRead);
            SecureZeroMemory(readBuf, bytesRead);

            size_t pos = 0;
            while ((pos = lineBuffer.find('\n')) != std::string::npos)
            {
                std::string oneLine = lineBuffer.substr(0, pos);
                SecureZeroMemory(lineBuffer.data(), pos + 1);
                lineBuffer.erase(0, pos + 1);
                HandlePipeCommand(oneLine);
                if (!oneLine.empty())
                {
                    SecureZeroMemory(oneLine.data(), oneLine.size());
                }
            }
        }

        if (!lineBuffer.empty())
        {
            SecureZeroMemory(lineBuffer.data(), lineBuffer.size());
            lineBuffer.clear();
        }

        EnterCriticalSection(&_csPipe);
        if (_hPipe == hPipe)
        {
            _hPipe = INVALID_HANDLE_VALUE;
        }
        LeaveCriticalSection(&_csPipe);
        CloseHandle(hPipe);

        BioLog(L"Disconnected from BioUnlockBridge pipe.");
        if (WaitForSingleObject(hStop, 300) == WAIT_OBJECT_0)
        {
            break;
        }
    }

    CloseHandle(hReadEvent);
    if (SUCCEEDED(hrCom))
    {
        CoUninitialize();
    }
}
