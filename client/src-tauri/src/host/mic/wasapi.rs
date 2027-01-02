//! Windows 的录音设备（WASAPI 的端点）。虚拟麦克风（见 [`super::usb`]）插上之后，Windows 过一会儿才发布它的录音设备；
//! 用户也可能在声音设置里停用了它。
//!
//! 按接口名找（`PKEY_DeviceInterface_FriendlyName`，USB 麦克风的就是它的产品名），不按显示名：显示名前面的"麦克风"
//! 随系统语言变。打开转发期间通过 COM `IPolicyConfig` 自动把系统默认录音设备切到虚拟麦克风，关闭或退出时还原。

use std::ffi::c_void;

use anyhow::{Context, Result};
use tracing::{info, warn};
use windows::Win32::Foundation::PROPERTYKEY;
use windows::Win32::Media::Audio::*;
use windows::Win32::System::Com::StructuredStorage::PropVariantClear;
use windows::Win32::System::Com::{
    CLSCTX_ALL, COINIT_MULTITHREADED, CoCreateInstance, CoInitializeEx, CoTaskMemFree, STGM_READ,
};
use windows::Win32::System::Variant::VT_LPWSTR;
use windows::Win32::UI::Shell::PropertiesSystem::IPropertyStore;
use windows::core::{GUID, HRESULT, IUnknown, Interface, PCWSTR, PWSTR};

/// 设备的接口名（`PKEY_DeviceInterface_FriendlyName`，不随系统语言变）
const PKEY_DEVICE_INTERFACE_FRIENDLY_NAME: PROPERTYKEY = PROPERTYKEY {
    fmtid: GUID::from_u128(0x026e516e_b814_414b_83cd_856d6fef4822),
    pid: 2,
};

/// Windows 音频策略客户端（`CPolicyConfigClient`）与 `IPolicyConfig` 接口标识（Win7/10/11 通用）。
const CLSID_POLICY_CONFIG_CLIENT: GUID = GUID::from_u128(0x870af99c_171d_4f9e_af0d_e63df40c2bc9);
const IID_IPOLICY_CONFIG: GUID = GUID::from_u128(0xf8679f50_850a_41cf_9c72_430f290290c8);

/// 录音默认设备的三个系统角色：控制台、多媒体、通信（会议/语音软件常读取通信角色）。
const ROLES: [ERole; 3] = [eConsole, eMultimedia, eCommunications];

/// 一个录音设备现在怎么样
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(crate) enum Endpoint {
    /// 程序可以选它录音
    Active,
    /// 在声音设置里停用了
    Disabled,
    /// 没有（还没发布、拔掉了）
    Missing,
}

/// 三个角色当前默认录音设备的端点 ID 快照（不包含虚拟麦克风本身）。
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub(crate) struct DefaultCaptureSnapshot {
    pub(crate) roles: [Option<String>; 3],
}

impl DefaultCaptureSnapshot {
    /// 合并“打开前”与“插入前”的默认设备快照：优先保留非虚拟麦克风的当前默认设备，
    /// 若插上虚拟麦克风时被 Windows PnP 抢先切换，则回退使用插入前记录的原设备。
    pub(crate) fn resolve_previous(current: &Self, pre_plug: Option<&Self>) -> Self {
        let mut merged = DefaultCaptureSnapshot::default();
        for i in 0..ROLES.len() {
            merged.roles[i] = current.roles[i]
                .clone()
                .or_else(|| pre_plug.and_then(|p| p.roles[i].clone()));
        }
        merged
    }
}

/// 默认录音设备接管守卫：创建时将系统默认录音设备切到虚拟麦克风，丢弃时还原。
/// 若转发期间用户手动把默认麦克风切去了别的设备，还原时会尊重用户的选择不再覆盖。
pub(crate) struct DefaultCaptureGuard {
    target_id: String,
    previous: DefaultCaptureSnapshot,
}

impl DefaultCaptureGuard {
    /// 将系统默认录音设备切换到接口名为 `name` 的活动设备。
    /// 策略接口不可用或被系统限制时只记录告警并返回 `None`，不阻断虚拟麦克风写入。
    pub(crate) fn acquire(name: &str, pre_plug: Option<&DefaultCaptureSnapshot>) -> Option<Self> {
        let en = match unsafe { enumerator() } {
            Ok(en) => en,
            Err(e) => {
                warn!("can't enumerate audio devices to switch default microphone: {e:#}");
                return None;
            }
        };
        let target_id = match unsafe { active_capture_id(&en, name) } {
            Ok(Some(id)) => id,
            Ok(None) => return None,
            Err(e) => {
                warn!("can't inspect {name} endpoint id: {e:#}");
                return None;
            }
        };
        let current = unsafe { snapshot_with(&en, name) };
        let previous = DefaultCaptureSnapshot::resolve_previous(&current, pre_plug);
        let policy = match unsafe { PolicyConfig::create() } {
            Ok(p) => p,
            Err(e) => {
                warn!("can't create IPolicyConfig to switch default microphone: {e:#}");
                return None;
            }
        };
        let mut switched = 0usize;
        for (idx, role) in ROLES.into_iter().enumerate() {
            match unsafe { policy.set_default_endpoint(&target_id, role) } {
                Ok(()) => switched += 1,
                Err(e) => warn!(role = role.0, idx, "SetDefaultEndpoint({name}) failed: {e:#}"),
            }
        }
        if switched == 0 {
            return None;
        }
        info!(
            device = name,
            switched_roles = switched,
            has_previous = previous.roles.iter().any(Option::is_some),
            "switched Windows default recording device to the virtual microphone"
        );
        Some(Self {
            target_id,
            previous,
        })
    }
}

impl Drop for DefaultCaptureGuard {
    fn drop(&mut self) {
        if !self.previous.roles.iter().any(Option::is_some) {
            return;
        }
        let Ok(en) = (unsafe { enumerator() }) else {
            return;
        };
        let Ok(policy) = (unsafe { PolicyConfig::create() }) else {
            return;
        };
        let mut restored = 0usize;
        for (idx, role) in ROLES.into_iter().enumerate() {
            let Some(prev_id) = self.previous.roles[idx].as_deref() else {
                continue;
            };
            let current_id = unsafe { default_capture_id(&en, role) };
            // 用户在转发期间手动切去了其它麦克风，则不覆盖用户选择
            if !should_restore_role(current_id.as_deref(), &self.target_id, prev_id) {
                continue;
            }
            if !unsafe { endpoint_is_active(&en, prev_id) } {
                continue;
            }
            match unsafe { policy.set_default_endpoint(prev_id, role) } {
                Ok(()) => restored += 1,
                Err(e) => warn!(role = role.0, "restoring previous default microphone failed: {e:#}"),
            }
        }
        if restored > 0 {
            info!(
                restored_roles = restored,
                "restored previous Windows default recording device"
            );
        }
    }
}

fn should_restore_role(current_id: Option<&str>, target_id: &str, prev_id: &str) -> bool {
    prev_id != target_id && current_id == Some(target_id)
}

/// 拍摄当前系统默认录音设备快照，自动跳过接口名为 `exclude_name` 的虚拟麦克风。
pub(crate) fn snapshot_default_capture_excluding(exclude_name: &str) -> DefaultCaptureSnapshot {
    let Ok(en) = (unsafe { enumerator() }) else {
        return DefaultCaptureSnapshot::default();
    };
    unsafe { snapshot_with(&en, exclude_name) }
}

/// 接口名是 `name` 的录音设备现在怎么样
pub(crate) fn capture_endpoint(name: &str) -> Result<Endpoint> {
    unsafe {
        let en = enumerator()?;
        Ok(match find_capture(&en, name)? {
            None => Endpoint::Missing,
            Some(d) if d.GetState()? == DEVICE_STATE_ACTIVE => Endpoint::Active,
            Some(_) => Endpoint::Disabled,
        })
    }
}

unsafe fn enumerator() -> Result<IMMDeviceEnumerator> {
    unsafe {
        // 每个线程都要初始化 COM（重复调用没关系）
        let _ = CoInitializeEx(None, COINIT_MULTITHREADED);
        CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL)
            .context("can't create MMDeviceEnumerator")
    }
}

unsafe fn snapshot_with(en: &IMMDeviceEnumerator, exclude_name: &str) -> DefaultCaptureSnapshot {
    let mut snap = DefaultCaptureSnapshot::default();
    for (idx, role) in ROLES.into_iter().enumerate() {
        let Ok(dev) = (unsafe { en.GetDefaultAudioEndpoint(eCapture, role) }) else {
            continue;
        };
        if unsafe { device_matches_name(&dev, exclude_name) } {
            continue;
        }
        snap.roles[idx] = unsafe { device_id(&dev) };
    }
    snap
}

unsafe fn default_capture_id(en: &IMMDeviceEnumerator, role: ERole) -> Option<String> {
    let dev = unsafe { en.GetDefaultAudioEndpoint(eCapture, role) }.ok()?;
    unsafe { device_id(&dev) }
}

unsafe fn active_capture_id(en: &IMMDeviceEnumerator, name: &str) -> Result<Option<String>> {
    let Some(dev) = (unsafe { find_capture(en, name)? }) else {
        return Ok(None);
    };
    if unsafe { dev.GetState()? } != DEVICE_STATE_ACTIVE {
        return Ok(None);
    }
    Ok(unsafe { device_id(&dev) })
}

unsafe fn endpoint_is_active(en: &IMMDeviceEnumerator, id: &str) -> bool {
    let wide = encode_wide(id);
    let Ok(dev) = (unsafe { en.GetDevice(PCWSTR(wide.as_ptr())) }) else {
        return false;
    };
    unsafe { dev.GetState() }.ok() == Some(DEVICE_STATE_ACTIVE)
}

unsafe fn device_id(dev: &IMMDevice) -> Option<String> {
    let raw: PWSTR = unsafe { dev.GetId() }.ok()?;
    let id = unsafe { raw.to_string() }.ok();
    unsafe { CoTaskMemFree(Some(raw.0.cast())) };
    id
}

unsafe fn device_matches_name(device: &IMMDevice, name: &str) -> bool {
    let Ok(store) = (unsafe { device.OpenPropertyStore(STGM_READ) }) else {
        return false;
    };
    unsafe { string_prop(&store, &PKEY_DEVICE_INTERFACE_FRIENDLY_NAME) }
        .is_some_and(|n| same_name(&n, name))
}

/// 接口名是 `name` 的录音设备：用着的优先，其次是停用了的
unsafe fn find_capture(en: &IMMDeviceEnumerator, name: &str) -> Result<Option<IMMDevice>> {
    unsafe {
        let all = en.EnumAudioEndpoints(
            eCapture,
            DEVICE_STATE(DEVICE_STATE_ACTIVE.0 | DEVICE_STATE_DISABLED.0),
        )?;
        let mut disabled = None;
        for i in 0..all.GetCount()? {
            let Ok(device) = all.Item(i) else { continue };
            if !device_matches_name(&device, name) {
                continue;
            }
            if device.GetState()? == DEVICE_STATE_ACTIVE {
                return Ok(Some(device));
            }
            disabled = Some(device);
        }
        Ok(disabled)
    }
}

/// `found` 是不是 `name`：Windows 给重名的设备加上"2- "这样的前缀
fn same_name(found: &str, name: &str) -> bool {
    found == name
        || found
            .strip_suffix(name)
            .and_then(|p| p.strip_suffix("- "))
            .is_some_and(|n| !n.is_empty() && n.bytes().all(|b| b.is_ascii_digit()))
}

unsafe fn string_prop(store: &IPropertyStore, key: &PROPERTYKEY) -> Option<String> {
    unsafe {
        let mut v = store.GetValue(key).ok()?;
        let s = (v.Anonymous.Anonymous.vt == VT_LPWSTR)
            .then(|| v.Anonymous.Anonymous.Anonymous.pwszVal.to_string().ok())
            .flatten();
        let _ = PropVariantClear(&mut v);
        s
    }
}

fn encode_wide(s: &str) -> Vec<u16> {
    s.encode_utf16().chain(std::iter::once(0)).collect()
}

/// `IPolicyConfig`（`{f8679f50-850a-41cf-9c72-430f290290c8}`）COM 虚表最小定义。
/// 仅需使用槽 2（`IUnknown::Release`）和槽 13（`SetDefaultEndpoint`）。
#[repr(C)]
struct IPolicyConfigVtbl {
    query_interface: *const c_void, // 0
    add_ref: *const c_void,         // 1
    release: unsafe extern "system" fn(*mut c_void) -> u32, // 2
    _get_mix_format: *const c_void,         // 3
    _get_device_format: *const c_void,      // 4
    _reset_device_format: *const c_void,    // 5
    _set_device_format: *const c_void,      // 6
    _get_processing_period: *const c_void,  // 7
    _set_processing_period: *const c_void,  // 8
    _get_share_mode: *const c_void,         // 9
    _set_share_mode: *const c_void,         // 10
    _get_property_value: *const c_void,     // 11
    _set_property_value: *const c_void,     // 12
    set_default_endpoint: unsafe extern "system" fn(*mut c_void, PCWSTR, ERole) -> HRESULT, // 13
}

#[repr(C)]
struct IPolicyConfigRaw {
    vtbl: *const IPolicyConfigVtbl,
}

struct PolicyConfig {
    raw: *mut IPolicyConfigRaw,
}

impl PolicyConfig {
    unsafe fn create() -> Result<Self> {
        unsafe {
            let _ = CoInitializeEx(None, COINIT_MULTITHREADED);
            let unk: IUnknown = CoCreateInstance(&CLSID_POLICY_CONFIG_CLIENT, None, CLSCTX_ALL)
                .context("CoCreateInstance(CPolicyConfigClient) failed")?;
            let mut ptr: *mut c_void = std::ptr::null_mut();
            let hr = (unk.vtable().QueryInterface)(
                unk.as_raw(),
                &IID_IPOLICY_CONFIG,
                &mut ptr,
            );
            hr.ok().context("QueryInterface(IPolicyConfig) failed")?;
            if ptr.is_null() {
                anyhow::bail!("IPolicyConfig returned null pointer");
            }
            Ok(Self {
                raw: ptr.cast::<IPolicyConfigRaw>(),
            })
        }
    }

    unsafe fn set_default_endpoint(&self, device_id: &str, role: ERole) -> Result<()> {
        let wide = encode_wide(device_id);
        let hr = unsafe {
            let vtbl = (*self.raw).vtbl;
            ((*vtbl).set_default_endpoint)(self.raw.cast(), PCWSTR(wide.as_ptr()), role)
        };
        hr.ok().context("IPolicyConfig::SetDefaultEndpoint failed")
    }
}

impl Drop for PolicyConfig {
    fn drop(&mut self) {
        unsafe {
            let vtbl = (*self.raw).vtbl;
            ((*vtbl).release)(self.raw.cast());
        }
    }
}

#[cfg(test)]
pub(crate) mod tests {
    use super::*;
    use airhand_proto::media::AUDIO_SAMPLE_RATE;

    #[test]
    fn names_with_a_number_from_windows_match() {
        let name = "Airhand Microphone";
        assert!(same_name("Airhand Microphone", name));
        assert!(same_name("2- Airhand Microphone", name));
        assert!(same_name("12- Airhand Microphone", name));
        assert!(!same_name("- Airhand Microphone", name));
        assert!(!same_name("My Airhand Microphone", name));
        assert!(!same_name("x- Airhand Microphone", name));
        assert!(!same_name("Airhand Microphone 2", name));
    }

    #[test]
    fn resolve_previous_falls_back_to_pre_plug_when_windows_auto_switched() {
        let pre = DefaultCaptureSnapshot {
            roles: [
                Some("phys-console".into()),
                Some("phys-media".into()),
                Some("phys-comm".into()),
            ],
        };
        // 模拟插上虚拟麦克风后 eConsole 被系统自动抢切（因此 exclude 后为空），而通信设备用户改成了 headset
        let current = DefaultCaptureSnapshot {
            roles: [None, None, Some("headset-comm".into())],
        };
        let resolved = DefaultCaptureSnapshot::resolve_previous(&current, Some(&pre));
        assert_eq!(
            resolved.roles,
            [
                Some("phys-console".into()),
                Some("phys-media".into()),
                Some("headset-comm".into()),
            ]
        );
    }

    #[test]
    fn restore_respects_manual_user_switch_and_never_restores_self() {
        assert!(should_restore_role(Some("virt-id"), "virt-id", "phys-id"));
        assert!(!should_restore_role(Some("user-picked"), "virt-id", "phys-id"));
        assert!(!should_restore_role(None, "virt-id", "phys-id"));
        assert!(!should_restore_role(Some("virt-id"), "virt-id", "virt-id"));
    }

    /// 真实 Windows COM 冒烟测试：验证 `CPolicyConfigClient` 与 `IPolicyConfig::SetDefaultEndpoint` 虚表偏移正确。
    /// 仅在存在活动默认录音设备时对其进行幂等设置（设为它自己），不改变宿主机配置。
    #[test]
    fn policy_config_com_vtable_matches_windows() {
        unsafe {
            let policy = PolicyConfig::create().expect("CPolicyConfigClient should implement IPolicyConfig");
            let en = enumerator().expect("MMDeviceEnumerator should initialize");
            if let Some(current_id) = default_capture_id(&en, eConsole) {
                policy
                    .set_default_endpoint(&current_id, eConsole)
                    .expect("idempotent SetDefaultEndpoint on current default capture device");
            }
        }
    }

    /// 从虚拟麦克风的录音设备录音（共享模式，系统换成 48 kHz 单声道 float），像本机的程序那样
    pub(crate) struct Recorder {
        client: IAudioClient,
        capture: IAudioCaptureClient,
    }

    impl Recorder {
        pub(crate) fn open() -> Result<Self> {
            unsafe {
                let name = crate::host::mic::usb::NAME;
                let device = find_capture(&enumerator()?, name)?
                    .filter(|d| d.GetState().ok() == Some(DEVICE_STATE_ACTIVE))
                    .with_context(|| format!("no recording device named {name}"))?;
                let client: IAudioClient = device.Activate(CLSCTX_ALL, None)?;
                let wave = WAVEFORMATEX {
                    wFormatTag: 3, // WAVE_FORMAT_IEEE_FLOAT
                    nChannels: 1,
                    nSamplesPerSec: AUDIO_SAMPLE_RATE,
                    nAvgBytesPerSec: AUDIO_SAMPLE_RATE * 4,
                    nBlockAlign: 4,
                    wBitsPerSample: 32,
                    cbSize: 0,
                };
                client.Initialize(
                    AUDCLNT_SHAREMODE_SHARED,
                    AUDCLNT_STREAMFLAGS_AUTOCONVERTPCM | AUDCLNT_STREAMFLAGS_SRC_DEFAULT_QUALITY,
                    2_000_000,
                    0,
                    &wave,
                    None,
                )?;
                let capture: IAudioCaptureClient = client.GetService()?;
                client.Start()?;
                Ok(Self { client, capture })
            }
        }

        pub(crate) fn read(&mut self, out: &mut Vec<f32>) -> Result<()> {
            unsafe {
                while self.capture.GetNextPacketSize()? > 0 {
                    let (mut data, mut frames, mut flags) = (std::ptr::null_mut(), 0u32, 0u32);
                    self.capture
                        .GetBuffer(&mut data, &mut frames, &mut flags, None, None)?;
                    if flags & AUDCLNT_BUFFERFLAGS_SILENT.0 as u32 != 0 || data.is_null() {
                        out.resize(out.len() + frames as usize, 0.0);
                    } else {
                        let s = std::slice::from_raw_parts(data.cast::<f32>(), frames as usize);
                        out.extend_from_slice(s);
                    }
                    self.capture.ReleaseBuffer(frames)?;
                }
                Ok(())
            }
        }
    }

    impl Drop for Recorder {
        fn drop(&mut self) {
            unsafe {
                let _ = self.client.Stop();
            }
        }
    }
}
