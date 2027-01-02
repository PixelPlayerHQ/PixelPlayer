#include <windows.h>

#include <initguid.h>

#include <audioclient.h>
#include <mmdeviceapi.h>
#include <propsys.h>

#include <functiondiscoverykeys_devpkey.h>
#include <wrl/client.h>

#include <functional>
#include <memory>
#include <mutex>
#include <string>
#include <utility>
#include <vector>

#include "miniaudio_output.h"
#include "text.h"

namespace pixelplayer {

namespace {

using Microsoft::WRL::ComPtr;

/** Every thread may use COM without asking for it from here on. */
void prepareCom() {
  static const HRESULT isReady = [] {
    CO_MTA_USAGE_COOKIE cookie;
    return CoIncrementMTAUsage(&cookie);
  }();
  (void)isReady;
}

std::wstring idOf(IMMDevice* device) {
  LPWSTR text = nullptr;
  if (!device || FAILED(device->GetId(&text))) return {};
  std::wstring id = text;
  CoTaskMemFree(text);
  return id;
}

/** What the system calls back when something about the devices changes. */
class DeviceListener final : public IMMNotificationClient {
 public:
  explicit DeviceListener(std::function<void()> onChange) : onChange_(std::move(onChange)) {}

  /** When it returns, nothing is called any more. */
  void stop() {
    const std::lock_guard<std::mutex> lock(mutex_);
    onChange_ = nullptr;
  }

  ULONG STDMETHODCALLTYPE AddRef() override { return static_cast<ULONG>(InterlockedIncrement(&users_)); }
  ULONG STDMETHODCALLTYPE Release() override {
    const LONG users = InterlockedDecrement(&users_);
    if (users == 0) delete this;
    return static_cast<ULONG>(users);
  }
  HRESULT STDMETHODCALLTYPE QueryInterface(REFIID id, void** result) override {
    if (id != __uuidof(IUnknown) && id != __uuidof(IMMNotificationClient)) {
      *result = nullptr;
      return E_NOINTERFACE;
    }
    AddRef();
    *result = static_cast<IMMNotificationClient*>(this);
    return S_OK;
  }

  HRESULT STDMETHODCALLTYPE OnDeviceStateChanged(LPCWSTR, DWORD) override { return report(); }
  HRESULT STDMETHODCALLTYPE OnDeviceAdded(LPCWSTR) override { return report(); }
  HRESULT STDMETHODCALLTYPE OnDeviceRemoved(LPCWSTR) override { return report(); }
  HRESULT STDMETHODCALLTYPE OnDefaultDeviceChanged(EDataFlow flow, ERole role, LPCWSTR) override {
    return flow == eRender && role == eMultimedia ? report() : S_OK;
  }
  HRESULT STDMETHODCALLTYPE OnPropertyValueChanged(LPCWSTR, const PROPERTYKEY key) override {
    const bool isShown = key == PKEY_AudioEngine_DeviceFormat || key == PKEY_Device_FriendlyName;
    return isShown ? report() : S_OK;
  }

 private:
  ~DeviceListener() = default;

  HRESULT report() {
    const std::lock_guard<std::mutex> lock(mutex_);
    if (onChange_) onChange_();
    return S_OK;
  }

  LONG users_ = 1;
  std::mutex mutex_;
  std::function<void()> onChange_;
};

class SystemOutput final : public MiniaudioOutput {
 public:
  SystemOutput() : MiniaudioOutput(ma_backend_wasapi) {
    prepareCom();
    CoCreateInstance(__uuidof(MMDeviceEnumerator), nullptr, CLSCTX_ALL, IID_PPV_ARGS(&system_));
  }
  ~SystemOutput() override { SystemOutput::onChange(nullptr); }

  std::vector<Device> devices() override {
    std::vector<Device> devices;
    ComPtr<IMMDevice> standard;
    ComPtr<IMMDeviceCollection> list;
    if (!system_ || FAILED(system_->EnumAudioEndpoints(eRender, DEVICE_STATE_ACTIVE, &list))) return devices;
    system_->GetDefaultAudioEndpoint(eRender, eMultimedia, &standard);
    const std::wstring standardId = idOf(standard.Get());
    UINT count = 0;
    list->GetCount(&count);
    for (UINT i = 0; i < count; i++) {
      ComPtr<IMMDevice> item;
      ComPtr<IPropertyStore> properties;
      if (FAILED(list->Item(i, &item)) || FAILED(item->OpenPropertyStore(STGM_READ, &properties))) continue;
      const std::wstring id = idOf(item.Get());
      Device device{narrow(id), {}, id == standardId, 48'000};
      PROPVARIANT value;
      PropVariantInit(&value);
      if (SUCCEEDED(properties->GetValue(PKEY_Device_FriendlyName, &value)) && value.vt == VT_LPWSTR) device.name = narrow(value.pwszVal);
      PropVariantClear(&value);
      if (SUCCEEDED(properties->GetValue(PKEY_AudioEngine_DeviceFormat, &value)) && value.vt == VT_BLOB &&
          value.blob.cbSize >= sizeof(PCMWAVEFORMAT)) {
        device.sampleRate = static_cast<int>(reinterpret_cast<const WAVEFORMATEX*>(value.blob.pBlobData)->nSamplesPerSec);
      }
      PropVariantClear(&value);
      if (!device.id.empty()) devices.push_back(std::move(device));
    }
    return devices;
  }

  void onChange(std::function<void()> onChange) override {
    if (listener_) {
      listener_->stop();
      system_->UnregisterEndpointNotificationCallback(listener_.Get());
      listener_.Reset();
    }
    if (!onChange || !system_) return;
    listener_.Attach(new DeviceListener(std::move(onChange)));
    system_->RegisterEndpointNotificationCallback(listener_.Get());
  }

  /** The buffer that is filled ahead, and what the driver holds behind it. */
  int latencyFrames() const override {
    REFERENCE_TIME latency = 0;
    static_cast<IAudioClient*>(device().wasapi.pAudioClientPlayback)->GetStreamLatency(&latency);
    return static_cast<int>(device().wasapi.actualBufferSizeInFramesPlayback + latency * sampleRate() / 10'000'000);
  }

 protected:
  bool nameDevice(const Device& device, ma_device_id& id) const override {
    const std::wstring name = wide(device.id);
    name.copy(reinterpret_cast<wchar_t*>(id.wasapi), sizeof id.wasapi / sizeof id.wasapi[0] - 1);
    return true;
  }

 private:
  ComPtr<IMMDeviceEnumerator> system_;
  ComPtr<DeviceListener> listener_;
};

}  // namespace

std::unique_ptr<Output> makeSystemOutput() { return std::make_unique<SystemOutput>(); }

}  // namespace pixelplayer
