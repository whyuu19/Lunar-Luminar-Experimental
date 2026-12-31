// SPDX-License-Identifier: AGPL-3.0-or-later
// SPDX-FileCopyrightText: 2026 Jareer and Concat contributors
// SPDX-FileCopyrightText: 2026 CapCraft contributors

//! The Java VM, app context, and Android native preview-window bridge.
//!
//! Surface callbacks acquire an ANativeWindow on the calling JNI thread and
//! transfer that acquired reference to one dedicated owner thread. That
//! thread serializes create/resize/destroy events and is the only thread that
//! releases the native-window reference. GPU objects are deliberately not
//! created here; Phase 2C will add them to this same owner.

#![allow(unsafe_code)]

use std::ffi::c_void;
use std::sync::atomic::{AtomicPtr, AtomicU64, Ordering};
use std::sync::mpsc::{self, Sender};
use std::sync::{OnceLock};

use jni_sys::{JNI_VERSION_1_6, JNIEnv, JavaVM, jclass, jint, jlong, jobject};

static VM: AtomicPtr<JavaVM> = AtomicPtr::new(std::ptr::null_mut());
static NEXT_SURFACE_GENERATION: AtomicU64 = AtomicU64::new(1);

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
}

static SURFACE_OWNER: OnceLock<Option<Sender<SurfaceCommand>>> = OnceLock::new();

/// The sole owner of acquired ANativeWindow references. Commands are FIFO,
/// so a destroy always follows the create that transferred its reference.
fn surface_owner() -> Option<&'static Sender<SurfaceCommand>> {
    SURFACE_OWNER
        .get_or_init(|| {
            let (sender, receiver) = mpsc::channel::<SurfaceCommand>();
            let spawned = std::thread::Builder::new()
                .name("lunar-surface-owner".to_owned())
                .spawn(move || {
                    let mut active: Option<(u64, usize)> = None;
                    while let Ok(command) = receiver.recv() {
                        match command {
                            SurfaceCommand::Created { generation, window, width, height } => {
                                if let Some((_, old)) = active.take() {
                                    // SAFETY: this thread owns the acquired reference.
                                    unsafe { ANativeWindow_release(old as *mut c_void) };
                                }
                                active = Some((generation, window));
                                log::info!(
                                    "android surface: acquired generation {generation} ({width}x{height})"
                                );
                            }
                            SurfaceCommand::Changed { generation, width, height } => {
                                if active.as_ref().is_some_and(|(current, _)| *current == generation) {
                                    log::debug!(
                                        "android surface: generation {generation} resized to {width}x{height}"
                                    );
                                }
                            }
                            SurfaceCommand::Destroyed { generation } => {
                                if active.as_ref().is_some_and(|(current, _)| *current == generation) {
                                    if let Some((_, window)) = active.take() {
                                        // SAFETY: this thread owns the acquired reference.
                                        unsafe { ANativeWindow_release(window as *mut c_void) };
                                    }
                                    log::info!("android surface: released generation {generation}");
                                }
                            }
                        }
                    }
                    if let Some((generation, window)) = active {
                        // SAFETY: this thread still owns the acquired reference.
                        unsafe { ANativeWindow_release(window as *mut c_void) };
                        log::info!("android surface: released generation {generation} on owner shutdown");
                    }
                });
            spawned.ok().map(|_| sender)
        })
        .as_ref()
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
