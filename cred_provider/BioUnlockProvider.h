#pragma once

#include "Common.h"
#include "BioUnlockCredential.h"

class CBioUnlockProvider final
    : public ICredentialProvider
    , public ICredentialProviderSetUserArray
{
public:
    CBioUnlockProvider();

    void SendResultLine(NTSTATUS ntsStatus, NTSTATUS ntsSubstatus);

    // IUnknown
    IFACEMETHODIMP_(ULONG) AddRef() override;
    IFACEMETHODIMP_(ULONG) Release() override;
    IFACEMETHODIMP QueryInterface(REFIID riid, _COM_Outptr_ void** ppv) override;

    // ICredentialProvider
    IFACEMETHODIMP SetUsageScenario(CREDENTIAL_PROVIDER_USAGE_SCENARIO cpus, DWORD dwFlags) override;
    IFACEMETHODIMP SetSerialization(_In_ const CREDENTIAL_PROVIDER_CREDENTIAL_SERIALIZATION* pcpcs) override;
    IFACEMETHODIMP Advise(_In_ ICredentialProviderEvents* pcpe, UINT_PTR upAdviseContext) override;
    IFACEMETHODIMP UnAdvise() override;
    IFACEMETHODIMP GetFieldDescriptorCount(_Out_ DWORD* pdwCount) override;
    IFACEMETHODIMP GetFieldDescriptorAt(DWORD dwIndex, _Outptr_ CREDENTIAL_PROVIDER_FIELD_DESCRIPTOR** ppcpfd) override;
    IFACEMETHODIMP GetCredentialCount(
        _Out_ DWORD* pdwCount,
        _Out_ DWORD* pdwDefault,
        _Out_ BOOL* pbAutoLogonWithDefault) override;
    IFACEMETHODIMP GetCredentialAt(DWORD dwIndex, _Outptr_ ICredentialProviderCredential** ppcpc) override;

    // ICredentialProviderSetUserArray
    IFACEMETHODIMP SetUserArray(_In_ ICredentialProviderUserArray* users) override;

private:
    ~CBioUnlockProvider();

    static DWORD WINAPI WorkerThreadProc(LPVOID lpParam);
    void WorkerLoop(HANDLE hStop);
    bool WritePipeString(const std::string& text);
    void SendReadyMessages();
    void HandlePipeCommand(const std::string& line);
    void TriggerCredentialsChanged();
    void ClearCredentials();

    LONG _cRef;
    mutable CRITICAL_SECTION _csState;
    mutable CRITICAL_SECTION _csPipe;

    CREDENTIAL_PROVIDER_USAGE_SCENARIO _cpus;
    std::vector<CBioUnlockCredential*> _creds;

    DWORD _dwGitCookie;
    UINT_PTR _upAdviseContext;
    HANDLE _hStopEvent;
    HANDLE _hWorkerThread;
    HANDLE _hPipe;

    BOOL _autoUnlockReady;
    DWORD _autoUnlockIndex;
    bool _readySentForCurrentPipe;
};
