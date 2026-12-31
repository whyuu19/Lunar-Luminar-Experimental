// SPDX-License-Identifier: AGPL-3.0-or-later
// SPDX-FileCopyrightText: 2026 Jareer and Concat contributors
// SPDX-FileCopyrightText: 2026 CapCraft contributors

//! The Java VM, app context, and Android native preview-window bridge.
//!
//! Surface callbacks acquire an ANativeWindow on the calling JNI thread and
//! transfer that acquired reference to one dedicated owner thread. That
//! thread serializes create/resize/destroy events, owns the wgpu instance,
//! surface and GPU monitor, and drops the surface before releasing the native
//! window. Preview-frame submission is wired in a later integration slice.

#![allow(unsafe_code)]

use std::ffi::c_void;
use std::sync::atomic::{AtomicBool, AtomicPtr, AtomicU64, AtomicU8, Ordering};
use std::sync::mpsc::{self, Sender};
use std::sync::{Mutex, OnceLock};

use concat_export::PreviewSources;
use concat_host::preview::FrameSpec;

use raw_window_handle::{AndroidNdkWindowHandle, RawWindowHandle};

use jni_sys::{JNI_VERSION_1_6, JNIEnv, JavaVM, jclass, jint, jlong, jobject};

static VM: AtomicPtr<JavaVM> = AtomicPtr::new(std::ptr::null_mut());
static NEXT_SURFACE_GENERATION: AtomicU64 = AtomicU64::new(1);

// 0 CPU fallback, 1 initializing, 2 GPU surface/device ready (not presenting), 3 GPU fallback.
static RENDERER_STATE: AtomicU8 = AtomicU8::new(0);

#[link(name = "android")]
unsafe extern "C" {
    /// Returns an acquired native-window reference for this Java Surface.
    fn ANativeWindow_fromSurface(env: *mut JNIEnv, surface: jobject) -> *mut c_void;
    /// Releases one acquired native-window reference.
    fn ANativeWindow_release(window: *mut c_void);
}

enum SurfaceCommand {
    Created { generation: u64, window: usize, width: i32, height: i32 },
    Changed { generation: u64, width: i32, height: i32 },
    Destroyed { generation: u64 },
    /// A coalesced notification that the one-slot frame mailbox has work.
    FrameReady,
}

struct PendingFrame {
    sources: PreviewSources,
    spec: FrameSpec,
    session_generation: u64,
    request_id: u64,
    surface_generation: u64,
}

static FRAME_MAILBOX: OnceLock<Mutex<Option<PendingFrame>>> = OnceLock::new();
static LATEST_FRAME_META: OnceLock<Mutex<(u64, u64)>> = OnceLock::new();
static FRAME_WAKE_QUEUED: AtomicBool = AtomicBool::new(false);

fn latest_frame_meta() -> &'static Mutex<(u64, u64)> {
    LATEST_FRAME_META.get_or_init(|| Mutex::new((0, 0)))
}

fn frame_mailbox() -> &'static Mutex<Option<PendingFrame>> {
    FRAME_MAILBOX.get_or_init(|| Mutex::new(None))
}

/// Called from a decode/preview worker. Replaces any older pending frame and
/// sends at most one wake-up to the serialized Surface owner.
pub(crate) fn submit_gpu_frame(
    sources: PreviewSources,
    spec: FrameSpec,
    session_generation: u64,
    request_id: u64,
    surface_generation: u64,
) -> Result<(), String> {
    if request_id == 0 || surface_generation == 0 {
        return Err("GPU frame request has an invalid generation".to_owned());
    }
    {
        let mut latest = latest_frame_meta().lock().map_err(|_| "GPU frame generation lock poisoned")?;
        if request_id < latest.0 {
            return Ok(());
        }
        *latest = (request_id, session_generation);
    }
    {
        let mut slot = frame_mailbox().lock().map_err(|_| "GPU frame mailbox poisoned")?;
        if slot.as_ref().is_some_and(|pending| pending.request_id > request_id) {
            return Ok(());
        }
        *slot = Some(PendingFrame {
            sources,
            spec,
            session_generation,
            request_id,
            surface_generation,
        });
    }
    if !FRAME_WAKE_QUEUED.swap(true, Ordering::AcqRel) {
        let Some(owner) = surface_owner() else {
            FRAME_WAKE_QUEUED.store(false, Ordering::Release);
            return Err("Android Surface owner is unavailable".to_owned());
        };
        if owner.send(SurfaceCommand::FrameReady).is_err() {
            FRAME_WAKE_QUEUED.store(false, Ordering::Release);
            return Err("Android Surface owner has stopped".to_owned());
        }
    }
    Ok(())
}

struct GpuSurfaceRuntime {
    // Rust drops fields in declaration order: Surface must go before Instance.
    surface: wgpu::Surface<'static>,
    _instance: wgpu::Instance,
    config: wgpu::SurfaceConfiguration<Vec<wgpu::TextureFormat>>,
    monitor: concat_host::preview::Monitor,
    adapter_name: String,
    backend: wgpu::Backend,
}

impl GpuSurfaceRuntime {
    fn create(window: usize, width: u32, height: u32) -> Result<Self, String> {
        let window = std::ptr::NonNull::new(window as *mut c_void)
            .ok_or_else(|| "Android native window is null".to_owned())?;
        let mut failures = Vec::new();
        for backend in [wgpu::Backends::VULKAN, wgpu::Backends::GL] {
            match Self::try_backend(window, width, height, backend) {
                Ok(runtime) => return Ok(runtime),
                Err(error) => failures.push(format!("{backend:?}: {error}")),
            }
        }
        Err(format!("no compatible Android GPU surface ({})", failures.join("; ")))
    }

    fn try_backend(
        window: std::ptr::NonNull<c_void>,
        width: u32,
        height: u32,
        backends: wgpu::Backends,
    ) -> Result<Self, String> {
        let mut descriptor = wgpu::InstanceDescriptor::new_without_display_handle();
        descriptor.backends = backends;
        let instance = wgpu::Instance::new(descriptor);
        let raw_window_handle =
            RawWindowHandle::AndroidNdk(AndroidNdkWindowHandle::new(window));
        // SAFETY: window is an acquired ANativeWindow reference transferred
        // to this owner thread. The owner retains it until Surface and
        // Instance have been dropped.
        let surface = unsafe {
            instance.create_surface_unsafe(wgpu::SurfaceTargetUnsafe::RawHandle {
                raw_display_handle: None,
                raw_window_handle,
            })
        }
        .map_err(|error| format!("surface creation failed: {error}"))?;

        let adapter = pollster::block_on(instance.request_adapter(&wgpu::RequestAdapterOptions {
            power_preference: wgpu::PowerPreference::HighPerformance,
            compatible_surface: Some(&surface),
            force_fallback_adapter: false,
        }))
        .map_err(|error| format!("compatible adapter request failed: {error}"))?;
        let info = adapter.get_info();
        let adapter_limits = adapter.limits();
        let required_limits = wgpu::Limits::default()
            .or_worse_values_from(&adapter_limits)
            .using_resolution(adapter_limits);
        let (device, queue) = pollster::block_on(adapter.request_device(
            &wgpu::DeviceDescriptor {
                label: Some("Lunar Android preview"),
                required_limits,
                ..Default::default()
            },
        ))
        .map_err(|error| format!("device request failed on {}: {error}", info.name))?;

        let mut config = surface
            .get_default_config(&adapter, width.max(1), height.max(1))
            .ok_or_else(|| format!("adapter {} exposes no surface configuration", info.name))?;
        config.desired_maximum_frame_latency = 1;
        surface.configure(&device, &config);

        log::info!(
            "android GPU surface ready: adapter={} backend={:?} format={:?} present={:?}",
            info.name,
            info.backend,
            config.format,
            config.present_mode
        );
        let monitor = concat_host::preview::Monitor::with_gpu(device, queue);
        Ok(Self {
            _instance: instance,
            surface,
            config,
            monitor,
            adapter_name: info.name,
            backend: info.backend,
        })
    }

    /// Composites decoded frame sources on this Surface's owner thread and
    /// presents them without reading the result back to the CPU.
    ///
    /// The caller must serialize this with resize and destruction. Source
    /// preparation may happen on a worker, but both GPU submissions happen
    /// here through the Monitor's one compositor-owned queue.
    fn present_sources(
        &mut self,
        sources: &concat_export::PreviewSources,
        spec: concat_host::preview::FrameSpec,
    ) -> Result<(), String> {
        let composed = self.monitor.texture_of(sources, spec)?;
        let surface_frame = self
            .surface
            .get_current_texture()
            .map_err(|error| format!("could not acquire Android surface frame: {error:?}"))?;
        let target = surface_frame
            .texture
            .create_view(&wgpu::TextureViewDescriptor::default());
        self.monitor
            .present_texture(&composed, &target, self.config.format)?;
        surface_frame.present();
        Ok(())
    }

    fn resize(&mut self, width: u32, height: u32) -> Result<(), String> {
        if width == 0 || height == 0 {
            return Ok(());
        }
        if self.config.width == width && self.config.height == height {
            return Ok(());
        }
        self.config.width = width;
        self.config.height = height;
        self.monitor.configure_surface(&self.surface, &self.config)?;
        log::debug!(
            "android GPU surface resized: {}x{} adapter={} backend={:?}",
            width,
            height,
            self.adapter_name,
            self.backend
        );
        Ok(())
    }
}

struct ActiveSurface {
    generation: u64,
    window: usize,
    width: u32,
    height: u32,
    gpu: Option<GpuSurfaceRuntime>,
}

impl ActiveSurface {
    fn release(self) {
        let Self { generation, window, gpu, .. } = self;
        drop(gpu);
        // SAFETY: this owner thread owns the acquired ANativeWindow reference.
        unsafe { ANativeWindow_release(window as *mut c_void) };
        log::info!("android surface: released generation {generation}");
    }
}

static SURFACE_OWNER: OnceLock<Option<Sender<SurfaceCommand>>> = OnceLock::new();

/// The sole owner of acquired ANativeWindow references and Android GPU state.
/// Commands are FIFO; no Surface outlives the acquired native-window reference.
fn surface_owner() -> Option<&'static Sender<SurfaceCommand>> {
    SURFACE_OWNER
        .get_or_init(|| {
            let (sender, receiver) = mpsc::channel::<SurfaceCommand>();
            let spawned = std::thread::Builder::new()
                .name("lunar-surface-owner".to_owned())
                .spawn(move || {
                    let mut active: Option<ActiveSurface> = None;
                    while let Ok(command) = receiver.recv() {
                        match command {
                            SurfaceCommand::Created { generation, window, width, height } => {
                                RENDERER_STATE.store(1, Ordering::Release);
                                if let Some(old) = active.take() {
                                    old.release();
                                }
                                let width = width.max(1) as u32;
                                let height = height.max(1) as u32;
                                let gpu = match GpuSurfaceRuntime::create(window, width, height) {
                                    Ok(runtime) => { RENDERER_STATE.store(2, Ordering::Release); Some(runtime) },
                                    Err(error) => {
                                        RENDERER_STATE.store(3, Ordering::Release);
                                        log::warn!(
                                            "android GPU initialization failed for generation {generation}; Bitmap fallback remains active: {error}"
                                        );
                                        None
                                    }
                                };
                                active = Some(ActiveSurface {
                                    generation,
                                    window,
                                    width,
                                    height,
                                    gpu,
                                });
                                log::info!(
                                    "android surface: generation {generation} accepted ({width}x{height}), gpu={}",
                                    active.as_ref().is_some_and(|surface| surface.gpu.is_some())
                                );
                            }
                            SurfaceCommand::Changed { generation, width, height } => {
                                if let Some(surface) = active.as_mut()
                                    && surface.generation == generation
                                {
                                    let width = width.max(0) as u32;
                                    let height = height.max(0) as u32;
                                    surface.width = width;
                                    surface.height = height;
                                    if let Some(gpu) = surface.gpu.as_mut()
                                        && let Err(error) = gpu.resize(width, height)
                                    {
                                        log::warn!(
                                            "android GPU surface resize failed for generation {generation}; Bitmap fallback remains active: {error}"
                                        );
                                        surface.gpu = None;
                                        RENDERER_STATE.store(3, Ordering::Release);
                                    }
                                }
                            }
                            SurfaceCommand::Destroyed { generation } => {
                                if active.as_ref().is_some_and(|surface| surface.generation == generation) {
                                    if let Some(surface) = active.take() {
                                        surface.release();
                                    }
                                    RENDERER_STATE.store(0, Ordering::Release);
                                }
                            }
                            SurfaceCommand::FrameReady => {
                                // Drain one latest frame. Clearing the wake flag before
                                // checking the slot closes the producer/consumer race:
                                // a concurrent producer either leaves work for this loop
                                // or enqueues the next single wake-up.
                                loop {
                                    let pending = {
                                        let mut slot = frame_mailbox()
                                            .lock()
                                            .unwrap_or_else(|poisoned| poisoned.into_inner());
                                        let pending = slot.take();
                                        FRAME_WAKE_QUEUED.store(false, Ordering::Release);
                                        pending
                                    };
                                    let Some(request) = pending else { break };
                                    let current = *latest_frame_meta()
                                        .lock()
                                        .unwrap_or_else(|poisoned| poisoned.into_inner());
                                    if request.request_id != current.0 || request.session_generation != current.1 {
                                        log::debug!("discarded stale GPU frame request {} from session {}", request.request_id, request.session_generation);
                                    } else if let Some(surface) = active.as_mut()
                                        && surface.generation == request.surface_generation
                                    {
                                        if let Some(gpu) = surface.gpu.as_mut() {
                                            match gpu.present_sources(&request.sources, request.spec) {
                                                Ok(()) => RENDERER_STATE.store(4, Ordering::Release),
                                                Err(error) => {
                                                    log::warn!("GPU frame {} presentation failed: {error}", request.request_id);
                                                    RENDERER_STATE.store(3, Ordering::Release);
                                                }
                                            }
                                        }
                                    }
                                    let has_more = frame_mailbox()
                                        .lock()
                                        .unwrap_or_else(|poisoned| poisoned.into_inner())
                                        .is_some();
                                    if !has_more || FRAME_WAKE_QUEUED.swap(true, Ordering::AcqRel) {
                                        break;
                                    }
                                }
                            }
                        }
                    }
                    if let Some(surface) = active {
                        surface.release();
                    }
                    RENDERER_STATE.store(0, Ordering::Release);
                });
            spawned.ok().map(|_| sender)
        })
        .as_ref()
}

/// Native renderer state for diagnostics. State 2 is surface/device ready, not GPU preview active.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_artcraftandroid_capcraft_engine_NativePreviewSurface_rendererState(
    _env: *mut JNIEnv,
    _class: jclass,
) -> jint {
    RENDERER_STATE.load(Ordering::Acquire) as jint
}

/// Called by the system when System.loadLibrary loads this library.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn JNI_OnLoad(vm: *mut JavaVM, _reserved: *mut c_void) -> jint {
    VM.store(vm, Ordering::Release);
    JNI_VERSION_1_6
}

/// NativeContext.init(context): keeps a global reference to the app context
/// and gives it, with the VM, to ndk-context. Later calls do nothing.
///
/// # Safety
/// Called by the Java VM with a valid environment and a live context object.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_artcraftandroid_capcraft_NativeContext_init(
    env: *mut JNIEnv,
    _class: jclass,
    context: jobject,
) {
    static DONE: std::sync::Once = std::sync::Once::new();
    let vm = VM.load(Ordering::Acquire);
    if vm.is_null() || env.is_null() || context.is_null() {
        log::warn!("android: no Java VM or context to hand to the engine");
        return;
    }
    DONE.call_once(|| {
        // SAFETY: env is this calling thread's valid JNI environment.
        let global = unsafe {
            match (**env).NewGlobalRef {
                Some(new_global_ref) => new_global_ref(env, context),
                None => std::ptr::null_mut(),
            }
        };
        if global.is_null() {
            log::warn!("android: could not keep the app's context");
            return;
        }
        // SAFETY: VM and global reference remain valid for the process lifetime.
        unsafe { ndk_context::initialize_android_context(vm.cast(), global.cast()) };
        log::info!("android: context handed to the engine");
    });
}

/// SurfaceHolder.Callback.surfaceCreated. The ANativeWindow reference returned
/// by fromSurface is transferred to the surface-owner thread.
///
/// # Safety
/// Called by the VM with a valid JNI environment and live Surface object.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_artcraftandroid_capcraft_engine_NativePreviewSurface_surfaceCreated(
    env: *mut JNIEnv,
    _class: jclass,
    surface: jobject,
    width: jint,
    height: jint,
) -> jlong {
    if env.is_null() || surface.is_null() {
        return 0;
    }
    // SAFETY: env and surface are valid for this JNI callback.
    let window = unsafe { ANativeWindow_fromSurface(env, surface) };
    if window.is_null() {
        log::warn!("android surface: ANativeWindow_fromSurface returned null");
        return 0;
    }
    let generation = NEXT_SURFACE_GENERATION.fetch_add(1, Ordering::Relaxed);
    let Some(owner) = surface_owner() else {
        // SAFETY: fromSurface returned one acquired reference not yet transferred.
        unsafe { ANativeWindow_release(window) };
        log::error!("android surface: could not start the owner thread");
        return 0;
    };
    if owner.send(SurfaceCommand::Created {
        generation,
        window: window as usize,
        width,
        height,
    }).is_err() {
        // SAFETY: send failed, so ownership was not transferred.
        unsafe { ANativeWindow_release(window) };
        return 0;
    }
    generation as jlong
}

/// SurfaceHolder.Callback.surfaceChanged. The generation prevents a delayed
/// resize callback from changing the dimensions of a newer surface.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_artcraftandroid_capcraft_engine_NativePreviewSurface_surfaceChanged(
    _env: *mut JNIEnv,
    _class: jclass,
    generation: jlong,
    width: jint,
    height: jint,
) {
    if generation <= 0 {
        return;
    }
    if let Some(owner) = surface_owner() {
        let _ = owner.send(SurfaceCommand::Changed {
            generation: generation as u64,
            width,
            height,
        });
    }
}

/// SurfaceHolder.Callback.surfaceDestroyed. Release is serialized on the
/// owner thread after all earlier surface commands.
///
/// # Safety
/// Called by the VM; this callback does not retain or dereference Java objects.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_artcraftandroid_capcraft_engine_NativePreviewSurface_surfaceDestroyed(
    _env: *mut JNIEnv,
    _class: jclass,
    generation: jlong,
) {
    if generation <= 0 {
        return;
    }
    if let Some(owner) = surface_owner() {
        let _ = owner.send(SurfaceCommand::Destroyed { generation: generation as u64 });
    }
}
