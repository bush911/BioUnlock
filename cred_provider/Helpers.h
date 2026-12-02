#pragma once

#include "Common.h"

std::string Base64EncodeUtf8(const std::wstring& input);
bool Base64DecodeToWString(const std::string& b64, std::wstring& output);

void SecureWipeWString(std::wstring& s);

void SplitDomainAndUsername(const std::wstring& qualifiedName, std::wstring& domain, std::wstring& username);

HRESULT RetrieveNegotiateAuthPackage(_Out_ ULONG* pulAuthPackage);

HRESULT PackKerbInteractiveUnlockLogon(
    CREDENTIAL_PROVIDER_USAGE_SCENARIO cpus,
    const std::wstring& domain,
    const std::wstring& username,
    const std::wstring& password,
    _Outptr_result_bytebuffer_(*pcbOut) BYTE** ppbOut,
    _Out_ DWORD* pcbOut);

HRESULT DupFieldDescriptor(
    const BIO_FIELD_DESCRIPTOR_DEF& def,
    _Outptr_ CREDENTIAL_PROVIDER_FIELD_DESCRIPTOR** ppcpfd);

HBITMAP CreateSimpleLogoBitmap();
