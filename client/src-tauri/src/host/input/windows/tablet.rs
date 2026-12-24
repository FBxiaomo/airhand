//! Native Windows tablet contacts scoped to one authorized desktop session.
//! Dynamic User32 lookup keeps older Windows hosts usable without this capability.

use airhand_proto::session::{DisplayInfo, MAX_TOUCH_POINTS, TouchPhase};
use windows::Win32::Foundation::{ERROR_NOT_READY, HMODULE, POINT};
use windows::Win32::System::LibraryLoader::{GetModuleHandleW, GetProcAddress};
use windows::Win32::UI::Controls::{
    HSYNTHETICPOINTERDEVICE, POINTER_FEEDBACK_MODE, POINTER_FEEDBACK_NONE, POINTER_TYPE_INFO,
    POINTER_TYPE_INFO_0,
};
use windows::Win32::UI::Input::Pointer::{
    POINTER_FLAG_CANCELED, POINTER_FLAG_DOWN, POINTER_FLAG_INCONTACT, POINTER_FLAG_INRANGE,
    POINTER_FLAG_UP, POINTER_FLAG_UPDATE, POINTER_FLAGS, POINTER_INFO, POINTER_TOUCH_INFO,
};
use windows::Win32::UI::WindowsAndMessaging::{POINTER_INPUT_TYPE, PT_TOUCH};
use windows::core::{BOOL, PCSTR, s, w};

type Create = unsafe extern "system" fn(
    POINTER_INPUT_TYPE,
    u32,
    POINTER_FEEDBACK_MODE,
) -> HSYNTHETICPOINTERDEVICE;
type Inject =
    unsafe extern "system" fn(HSYNTHETICPOINTERDEVICE, *const POINTER_TYPE_INFO, u32) -> BOOL;
type Destroy = unsafe extern "system" fn(HSYNTHETICPOINTERDEVICE);

#[derive(Clone, Copy)]
struct Api {
    create: Create,
    inject: Inject,
    destroy: Destroy,
}

impl Api {
    fn load() -> Option<Self> {
        unsafe {
            let module = GetModuleHandleW(w!("user32.dll")).ok()?;
            fn proc(module: HMODULE, name: PCSTR) -> Option<unsafe extern "system" fn() -> isize> {
                unsafe { GetProcAddress(module, name) }
            }
            Some(Self {
                create: std::mem::transmute::<_, Create>(proc(
                    module,
                    s!("CreateSyntheticPointerDevice"),
                )?),
                inject: std::mem::transmute::<_, Inject>(proc(
                    module,
                    s!("InjectSyntheticPointerInput"),
                )?),
                destroy: std::mem::transmute::<_, Destroy>(proc(
                    module,
                    s!("DestroySyntheticPointerDevice"),
                )?),
            })
        }
    }
}

const ACTIVE: POINTER_FLAGS = POINTER_FLAGS(POINTER_FLAG_INRANGE.0 | POINTER_FLAG_INCONTACT.0);
const N: usize = MAX_TOUCH_POINTS as usize;

#[derive(Clone, Copy, PartialEq, Eq)]
struct VirtualBounds {
    x: i32,
    y: i32,
    w: i32,
    h: i32,
}

impl VirtualBounds {
    fn current() -> Self {
        use windows::Win32::UI::WindowsAndMessaging::{
            GetSystemMetrics, SM_CXVIRTUALSCREEN, SM_CYVIRTUALSCREEN, SM_XVIRTUALSCREEN,
            SM_YVIRTUALSCREEN,
        };
        crate::host::dpi_aware(|| unsafe {
            Self {
                x: GetSystemMetrics(SM_XVIRTUALSCREEN),
                y: GetSystemMetrics(SM_YVIRTUALSCREEN),
                w: GetSystemMetrics(SM_CXVIRTUALSCREEN),
                h: GetSystemMetrics(SM_CYVIRTUALSCREEN),
            }
        })
    }
}

// InjectSyntheticPointerInput takes pixels from the top-left of the *virtual*
// screen. DisplayInfo uses the Windows desktop origin (primary monitor at 0,0).
fn pixel(d: &DisplayInfo, v: VirtualBounds, x: f32, y: f32) -> Option<POINT> {
    fn axis(
        origin: i32,
        length: u32,
        virtual_origin: i32,
        virtual_len: i32,
        p: f32,
    ) -> Option<i32> {
        let offset = i64::from(origin) - i64::from(virtual_origin);
        if offset < 0 || offset + i64::from(length) > i64::from(virtual_len) {
            return None;
        }
        if length == 0 || !p.is_finite() || !(0.0..=1.0).contains(&p) {
            return None;
        }
        (offset + (f64::from(length - 1) * f64::from(p)).round() as i64)
            .try_into()
            .ok()
    }
    Some(POINT {
        x: axis(d.x, d.width, v.x, v.w, x)?,
        y: axis(d.y, d.height, v.y, v.h, y)?,
    })
}

#[derive(Default)]
struct Contacts {
    points: [Option<POINT>; N],
}

impl Contacts {
    fn frame(&self, changed: Option<(usize, POINT, POINTER_FLAGS)>) -> Vec<POINTER_TYPE_INFO> {
        (0..N)
            .filter_map(|id| {
                let (point, flags) = match changed {
                    Some((slot, point, flags)) if slot == id => (point, flags),
                    _ => (self.points[id]?, ACTIVE | POINTER_FLAG_UPDATE),
                };
                Some(POINTER_TYPE_INFO {
                    r#type: PT_TOUCH,
                    Anonymous: POINTER_TYPE_INFO_0 {
                        touchInfo: POINTER_TOUCH_INFO {
                            pointerInfo: POINTER_INFO {
                                pointerType: PT_TOUCH,
                                pointerId: id as u32 + 1,
                                pointerFlags: flags,
                                ptPixelLocation: point,
                                ..Default::default()
                            },
                            ..Default::default()
                        },
                    },
                })
            })
            .collect()
    }

    fn change(
        &mut self,
        id: u8,
        phase: TouchPhase,
        point: Option<POINT>,
    ) -> Option<Vec<POINTER_TYPE_INFO>> {
        let id = usize::from(id);
        let prev = *self.points.get(id)?;
        let (point, flags, next) = match phase {
            TouchPhase::Down if prev.is_none() => {
                let point = point?;
                (point, ACTIVE | POINTER_FLAG_DOWN, Some(point))
            }
            TouchPhase::Move if prev.is_some() => {
                let point = point?;
                (point, ACTIVE | POINTER_FLAG_UPDATE, Some(point))
            }
            // Windows requires UP at the last injected position, not the coordinate
            // of the release packet (which may be stale after view/layout changes).
            TouchPhase::Up if prev.is_some() => (prev?, POINTER_FLAG_UP, None),
            TouchPhase::Cancel if prev.is_some() => {
                (prev?, POINTER_FLAG_UP | POINTER_FLAG_CANCELED, None)
            }
            _ => return None,
        };
        let frame = self.frame(Some((id, point, flags)));
        self.points[id] = next;
        Some(frame)
    }
}

pub(super) struct Tablet {
    api: Api,
    device: Option<HSYNTHETICPOINTERDEVICE>,
    contacts: Contacts,
    target: Option<(DisplayInfo, VirtualBounds)>,
}

impl Tablet {
    pub(super) fn new() -> Option<Self> {
        let mut tablet = Self {
            api: Api::load()?,
            device: None,
            contacts: Contacts::default(),
            target: None,
        };
        tablet.ensure_device().then_some(tablet)
    }

    fn ensure_device(&mut self) -> bool {
        if self.device.is_none() {
            let d = unsafe { (self.api.create)(PT_TOUCH, N as u32, POINTER_FEEDBACK_NONE) };
            if !d.is_invalid() {
                self.device = Some(d);
            }
        }
        self.device.is_some()
    }

    fn send(&mut self, frame: &[POINTER_TYPE_INFO]) {
        if frame.is_empty() {
            return;
        }
        if let Some(device) = self.device {
            let inject = || {
                crate::host::dpi_aware(|| unsafe {
                    (self.api.inject)(device, frame.as_ptr(), frame.len() as u32).ok()
                })
            };
            let mut result = inject();
            // Windows can reject frames arriving less than one timestamp quantum
            // apart. Retry only this explicitly retryable error, once.
            if result
                .as_ref()
                .is_err_and(|e| e.code() == windows::core::HRESULT::from_win32(ERROR_NOT_READY.0))
            {
                std::thread::sleep(std::time::Duration::from_millis(2));
                result = inject();
            }
            if let Err(error) = result {
                // Failed injection invalidates our local contact state: discard the
                // device so Windows cancels outstanding contacts, never replay DOWN.
                tracing::debug!("tablet injection failed: {error}");
                self.clear();
            }
        }
    }

    pub(super) fn touch(
        &mut self,
        display: &DisplayInfo,
        id: u8,
        phase: TouchPhase,
        x: f32,
        y: f32,
    ) {
        self.touch_on(display, VirtualBounds::current(), id, phase, x, y);
    }

    fn touch_on(
        &mut self,
        display: &DisplayInfo,
        bounds: VirtualBounds,
        id: u8,
        phase: TouchPhase,
        x: f32,
        y: f32,
    ) {
        if self
            .target
            .as_ref()
            .is_some_and(|(previous, v)| previous != display || *v != bounds)
        {
            self.clear();
        }
        // A stale packet cannot re-create a released touch device.
        let point = pixel(display, bounds, x, y);
        if self.device.is_none()
            && (phase != TouchPhase::Down || point.is_none() || !self.ensure_device())
        {
            return;
        }
        if let Some(frame) = self.contacts.change(id, phase, point) {
            self.target = Some((display.clone(), bounds));
            self.send(&frame);
        }
    }

    pub(super) fn active(&self) -> bool {
        self.contacts.points.iter().any(Option::is_some)
    }

    pub(super) fn tick(&mut self) {
        if self
            .target
            .as_ref()
            .is_some_and(|(_, bounds)| *bounds != VirtualBounds::current())
        {
            self.clear();
            return;
        }
        // Stationary UPDATE frames let native recognizers distinguish a long press
        // from a tap; update only while actual fingers remain down.
        let frame = self.contacts.frame(None);
        self.send(&frame);
    }

    pub(super) fn clear(&mut self) {
        if let Some(device) = self.device.take() {
            if self.active()
                && crate::host::desktop::user_desktop()
                && self
                    .target
                    .as_ref()
                    .is_some_and(|(_, bounds)| *bounds == VirtualBounds::current())
            {
                let mut frame = self.contacts.frame(None);
                for contact in &mut frame {
                    // Only PT_TOUCH has been placed in this union by Contacts::frame.
                    contact.Anonymous.touchInfo.pointerInfo.pointerFlags =
                        POINTER_FLAG_UP | POINTER_FLAG_CANCELED;
                }
                let _ = crate::host::dpi_aware(|| unsafe {
                    (self.api.inject)(device, frame.as_ptr(), frame.len() as u32).ok()
                });
            }
            unsafe { (self.api.destroy)(device) };
        }
        self.contacts = Contacts::default();
        self.target = None;
    }
}

impl Drop for Tablet {
    fn drop(&mut self) {
        self.clear();
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn display() -> DisplayInfo {
        DisplayInfo {
            index: 1,
            name: "virtual".into(),
            x: -1920,
            y: 100,
            width: 1920,
            height: 1080,
            primary: false,
        }
    }

    fn info(frame: &[POINTER_TYPE_INFO], i: usize) -> POINTER_INFO {
        unsafe { frame[i].Anonymous.touchInfo.pointerInfo }
    }

    fn left() -> VirtualBounds {
        VirtualBounds {
            x: -1920,
            y: 0,
            w: 3840,
            h: 1280,
        }
    }

    #[test]
    fn coordinates_stay_on_the_extension() {
        assert_eq!(
            pixel(&display(), left(), 0.0, 0.0),
            Some(POINT { x: 0, y: 100 })
        );
        assert_eq!(
            pixel(&display(), left(), 1.0, 1.0),
            Some(POINT { x: 1919, y: 1179 })
        );
        assert_eq!(pixel(&display(), left(), f32::NAN, 0.0), None);
        assert_eq!(pixel(&display(), left(), 1.01, 0.0), None);
    }

    #[test]
    fn above_and_offset_screens_use_virtual_desktop_pixel_origin() {
        let d = DisplayInfo {
            x: 0,
            y: -1080,
            ..display()
        };
        let v = VirtualBounds {
            x: -1920,
            y: -1080,
            w: 5760,
            h: 2160,
        };
        assert_eq!(pixel(&d, v, 0.0, 0.0), Some(POINT { x: 1920, y: 0 }));
        assert_eq!(pixel(&d, v, 1.0, 1.0), Some(POINT { x: 3839, y: 1079 }));
        let right = DisplayInfo {
            x: 1920,
            y: 0,
            ..display()
        };
        assert_eq!(pixel(&right, v, 0.0, 0.0), Some(POINT { x: 3840, y: 1080 }));
        assert_eq!(
            pixel(
                &d,
                VirtualBounds {
                    x: 0,
                    y: 0,
                    w: 1920,
                    h: 1080
                },
                0.5,
                0.5
            ),
            None
        );
    }

    #[test]
    fn tap_move_lift_and_stationary_long_press_frames() {
        let mut contacts = Contacts::default();
        let a = POINT { x: 10, y: 20 };
        let b = POINT { x: 20, y: 40 };
        let frame = contacts.change(0, TouchPhase::Down, Some(a)).unwrap();
        assert_eq!(info(&frame, 0).pointerFlags, ACTIVE | POINTER_FLAG_DOWN);
        assert_eq!(
            info(&contacts.frame(None), 0).pointerFlags,
            ACTIVE | POINTER_FLAG_UPDATE
        );
        let frame = contacts.change(0, TouchPhase::Move, Some(b)).unwrap();
        assert_eq!(info(&frame, 0).ptPixelLocation, b);
        let frame = contacts.change(0, TouchPhase::Up, Some(a)).unwrap();
        assert_eq!(info(&frame, 0).ptPixelLocation, b);
        assert_eq!(info(&frame, 0).pointerFlags, POINTER_FLAG_UP);
        assert!(contacts.frame(None).is_empty());
    }

    #[test]
    fn all_contacts_present_and_cancel_only_its_slot() {
        let mut contacts = Contacts::default();
        let p = POINT::default();
        assert!(
            contacts
                .change(MAX_TOUCH_POINTS, TouchPhase::Down, Some(p))
                .is_none()
        );
        assert!(contacts.change(1, TouchPhase::Move, Some(p)).is_none());
        contacts.change(0, TouchPhase::Down, Some(p)).unwrap();
        let frame = contacts.change(1, TouchPhase::Down, Some(p)).unwrap();
        assert_eq!(frame.len(), 2);
        assert_eq!(info(&frame, 0).pointerFlags, ACTIVE | POINTER_FLAG_UPDATE);
        assert_eq!(info(&frame, 1).pointerId, 2);
        assert!(contacts.change(1, TouchPhase::Down, Some(p)).is_none());
        let frame = contacts.change(0, TouchPhase::Cancel, None).unwrap();
        assert_eq!(
            info(&frame, 0).pointerFlags,
            POINTER_FLAG_UP | POINTER_FLAG_CANCELED
        );
        assert_eq!(contacts.frame(None).len(), 1);
        assert!(contacts.change(0, TouchPhase::Up, None).is_none());
        assert!(contacts.change(0, TouchPhase::Down, Some(p)).is_some());
    }

    #[test]
    fn display_change_and_release_destroy_the_session_device() {
        use std::sync::atomic::{AtomicUsize, Ordering};
        static CREATED: AtomicUsize = AtomicUsize::new(0);
        static DESTROYED: AtomicUsize = AtomicUsize::new(0);
        unsafe extern "system" fn create(
            _: POINTER_INPUT_TYPE,
            _: u32,
            _: POINTER_FEEDBACK_MODE,
        ) -> HSYNTHETICPOINTERDEVICE {
            CREATED.fetch_add(1, Ordering::Relaxed);
            HSYNTHETICPOINTERDEVICE(std::ptr::dangling_mut())
        }
        unsafe extern "system" fn inject(
            _: HSYNTHETICPOINTERDEVICE,
            _: *const POINTER_TYPE_INFO,
            _: u32,
        ) -> BOOL {
            BOOL(1)
        }
        unsafe extern "system" fn destroy(_: HSYNTHETICPOINTERDEVICE) {
            DESTROYED.fetch_add(1, Ordering::Relaxed);
        }
        // These fake function pointers never invoke any host input API.
        let mut tablet = Tablet {
            api: Api {
                create,
                inject,
                destroy,
            },
            device: None,
            contacts: Contacts::default(),
            target: None,
        };
        tablet.touch_on(&display(), left(), 0, TouchPhase::Down, 0.5, 0.5);
        assert!(tablet.active());
        let mut resized = display();
        resized.width = 1280;
        tablet.touch_on(&resized, left(), 0, TouchPhase::Move, 0.5, 0.5);
        assert!(!tablet.active());
        assert_eq!(DESTROYED.load(Ordering::Relaxed), 1);
        tablet.touch_on(&resized, left(), 0, TouchPhase::Up, 0.5, 0.5);
        assert_eq!(CREATED.load(Ordering::Relaxed), 1);
        tablet.touch_on(&resized, left(), 0, TouchPhase::Down, 0.5, 0.5);
        assert!(tablet.active());
        tablet.clear();
        assert!(!tablet.active());
        assert_eq!(CREATED.load(Ordering::Relaxed), 2);
        assert_eq!(DESTROYED.load(Ordering::Relaxed), 2);
    }
}
