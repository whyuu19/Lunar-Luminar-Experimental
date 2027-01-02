// SPDX-License-Identifier: AGPL-3.0-or-later
// SPDX-FileCopyrightText: 2026 Jareer Abdullah and Concat contributors

//! Turning a timeline plus a timestamp into one finished frame.
//!
//! Rendering has one backend-neutral description and one backend boundary:
//!
//! 1. [`FramePlan`] is the declarative render command list for one instant.
//!    [`plan_frame`] creates its ordered layers from evaluated timeline data;
//!    the executor supplies decoded pictures, masks, and evaluated effect
//!    passes. Planning reads no pixels and performs no media IO.
//! 2. [`Compositor`] consumes that plan and returns a [`Frame`]. The frame
//!    surface and plan contain no WGPU handles, Android views, or UI state.
//!
//! The production adapter is [`WgpuCompositor`], which can draw on a hardware
//! or platform software adapter. The host's Android monitor path and export
//! path populate the same plan and use the same compositor semantics. The
//! CPU compositor is compiled only as a test reference for parity checks.

pub mod compositor;
pub mod gpu;
pub mod metrics;
pub mod plan;
pub mod upscale;
#[cfg(test)]
mod reference;
#[cfg(test)]
mod transitions;

pub use compositor::Compositor;
pub use gpu::WgpuCompositor;
pub use metrics::ssim;
pub use plan::{
    Backdrop, Crop, FramePlan, Geometry, PlannedLayer, PlannedTreatment, Shading, Transition, Warp,
    detached_clip, plan_frame,
};
#[cfg(test)]
pub(crate) use reference::CpuCompositor;
/// The wgpu the compositor is built on, for callers that share its device.
pub use wgpu;
