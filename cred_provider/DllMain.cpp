#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#include <windows.h>
#include <initguid.h>
#include "Common.h"
#include "BioUnlockProvider.h"

#include <new>

static LONG g_cRef = 0;

void DllAddRef()
{
    InterlockedIncrement(&g_cRef);
}

void DllRelease()
{
    InterlockedDecrement(&g_cRef);
}

class CClassFactory final : public IClassFactory
{
public:
    CClassFactory() : _cRef(1)
    {
        DllAddRef();
    }

    IFACEMETHODIMP_(ULONG) AddRef() override
    {
        return InterlockedIncrement(&_cRef);
    }

    IFACEMETHODIMP_(ULONG) Release() override
    {
        LONG cRef = InterlockedDecrement(&_cRef);
        if (cRef == 0)
        {
            delete this;
        }
        return static_cast<ULONG>(cRef);
    }

    IFACEMETHODIMP QueryInterface(REFIID riid, _COM_Outptr_ void** ppv) override
    {
        if (!ppv)
        {
            return E_INVALIDARG;
        }
        *ppv = nullptr;
        if (riid == IID_IUnknown || riid == IID_IClassFactory)
        {
            *ppv = static_cast<IClassFactory*>(this);
            AddRef();
            return S_OK;
        }
        return E_NOINTERFACE;
    }

    IFACEMETHODIMP CreateInstance(_In_opt_ IUnknown* pUnkOuter, REFIID riid, _COM_Outptr_ void** ppv) override
    {
        if (!ppv)
        {
            return E_INVALIDARG;
        }
        *ppv = nullptr;
        if (pUnkOuter != nullptr)
        {
            return CLASS_E_NOAGGREGATION;
        }

        try
        {
            auto* pProvider = new (std::nothrow) CBioUnlockProvider();
            if (!pProvider)
            {
                return E_OUTOFMEMORY;
            }
            HRESULT hr = pProvider->QueryInterface(riid, ppv);
            pProvider->Release();
            return hr;
        }
        catch (...)
        {
            return E_UNEXPECTED;
        }
    }

    IFACEMETHODIMP LockServer(BOOL bLock) override
    {
        if (bLock)
        {
            DllAddRef();
        }
        else
        {
            DllRelease();
        }
        return S_OK;
    }

private:
    ~CClassFactory()
    {
        DllRelease();
    }

    LONG _cRef;
};

STDAPI DllCanUnloadNow()
{
    return (g_cRef > 0) ? S_FALSE : S_OK;
}

STDAPI DllGetClassObject(_In_ REFCLSID rclsid, _In_ REFIID riid, _Outptr_ void** ppv)
{
    if (!ppv)
    {
        return E_INVALIDARG;
    }
    *ppv = nullptr;

    if (rclsid != CLSID_BioUnlockProvider)
    {
        return CLASS_E_CLASSNOTAVAILABLE;
    }

    try
    {
        auto* pFactory = new (std::nothrow) CClassFactory();
        if (!pFactory)
        {
            return E_OUTOFMEMORY;
        }
        HRESULT hr = pFactory->QueryInterface(riid, ppv);
        pFactory->Release();
        return hr;
    }
    catch (...)
    {
        return E_UNEXPECTED;
    }
}

BOOL APIENTRY DllMain(HMODULE hModule, DWORD ulReason, LPVOID lpReserved)
{
    UNREFERENCED_PARAMETER(lpReserved);
    if (ulReason == DLL_PROCESS_ATTACH)
    {
        DisableThreadLibraryCalls(hModule);
    }
    return TRUE;
}
