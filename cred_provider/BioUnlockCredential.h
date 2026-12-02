#pragma once

#include "Common.h"

class CBioUnlockProvider;

class CBioUnlockCredential final : public ICredentialProviderCredential2
{
public:
    CBioUnlockCredential(
        CBioUnlockProvider* pParent,
        CREDENTIAL_PROVIDER_USAGE_SCENARIO cpus,
        std::wstring sid,
        std::wstring qualifiedUserName,
        std::wstring displayName);

    void DetachProvider();

    // Sets one-shot credentials for immediate auto-unlock consumption.
    void SetPendingUnlock(
        const std::wstring& domain,
        const std::wstring& username,
        const std::wstring& password);

    void ClearPendingUnlock();
    bool HasPendingUnlock() const;
    const std::wstring& GetSidString() const { return _strSid; }
    const std::wstring& GetQualifiedUserName() const { return _strQualifiedUserName; }

    // IUnknown
    IFACEMETHODIMP_(ULONG) AddRef() override;
    IFACEMETHODIMP_(ULONG) Release() override;
    IFACEMETHODIMP QueryInterface(REFIID riid, _COM_Outptr_ void** ppv) override;

    // ICredentialProviderCredential
    IFACEMETHODIMP Advise(_In_ ICredentialProviderCredentialEvents* pcpce) override;
    IFACEMETHODIMP UnAdvise() override;
    IFACEMETHODIMP SetSelected(_Out_ BOOL* pbAutoLogon) override;
    IFACEMETHODIMP SetDeselected() override;
    IFACEMETHODIMP GetFieldState(
        DWORD dwFieldID,
        _Out_ CREDENTIAL_PROVIDER_FIELD_STATE* pcpfs,
        _Out_ CREDENTIAL_PROVIDER_FIELD_INTERACTIVE_STATE* pcpfis) override;
    IFACEMETHODIMP GetStringValue(DWORD dwFieldID, _Outptr_ PWSTR* ppwsz) override;
    IFACEMETHODIMP GetBitmapValue(DWORD dwFieldID, _Outptr_ HBITMAP* phbmp) override;
    IFACEMETHODIMP GetCheckboxValue(DWORD dwFieldID, _Out_ BOOL* pbChecked, _Outptr_ PWSTR* ppwszLabel) override;
    IFACEMETHODIMP GetSubmitButtonValue(DWORD dwFieldID, _Out_ DWORD* pdwAdjacentTo) override;
    IFACEMETHODIMP GetComboBoxValueCount(DWORD dwFieldID, _Out_ DWORD* pcItems, _Out_ DWORD* pdwSelectedItem) override;
    IFACEMETHODIMP GetComboBoxValueAt(DWORD dwFieldID, DWORD dwItem, _Outptr_ PWSTR* ppwszItem) override;
    IFACEMETHODIMP SetStringValue(DWORD dwFieldID, _In_ PCWSTR pwz) override;
    IFACEMETHODIMP SetCheckboxValue(DWORD dwFieldID, BOOL bChecked) override;
    IFACEMETHODIMP SetComboBoxSelectedValue(DWORD dwFieldID, DWORD dwSelectedItem) override;
    IFACEMETHODIMP CommandLinkClicked(DWORD dwFieldID) override;
    IFACEMETHODIMP GetSerialization(
        _Out_ CREDENTIAL_PROVIDER_GET_SERIALIZATION_RESPONSE* pcpgsr,
        _Out_ CREDENTIAL_PROVIDER_CREDENTIAL_SERIALIZATION* pcpcs,
        _Outptr_result_maybenull_ PWSTR* ppwszOptionalStatusText,
        _Out_ CREDENTIAL_PROVIDER_STATUS_ICON* pcpsiOptionalStatusIcon) override;
    IFACEMETHODIMP ReportResult(
        NTSTATUS ntsStatus,
        NTSTATUS ntsSubstatus,
        _Outptr_result_maybenull_ PWSTR* ppwszOptionalStatusText,
        _Out_ CREDENTIAL_PROVIDER_STATUS_ICON* pcpsiOptionalStatusIcon) override;

    // ICredentialProviderCredential2
    IFACEMETHODIMP GetUserSid(_Outptr_result_maybenull_ PWSTR* ppszSid) override;

private:
    ~CBioUnlockCredential();

    LONG _cRef;
    mutable CRITICAL_SECTION _cs;
    CBioUnlockProvider* _pParent;
    CREDENTIAL_PROVIDER_USAGE_SCENARIO _cpus;
    std::wstring _strSid;
    std::wstring _strQualifiedUserName;
    std::wstring _strDisplayName;

    ICredentialProviderCredentialEvents* _pCredEvents;

    std::wstring _strOverrideDomain;
    std::wstring _strOverrideUser;
    std::wstring _strPassword;
    bool _hasPendingUnlock;
};
