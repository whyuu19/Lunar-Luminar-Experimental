// SPDX-License-Identifier: AGPL-3.0-or-later
// SPDX-FileCopyrightText: 2026 CapCraft contributors

//! GIF export uses the same immutable offline project snapshot as video export.
//! The intermediate video is rendered without the interactive preview monitor;
//! this module only converts those finished frames into a looping GIF.

use std::fs::File;
use std::io::BufWriter;
use std::path::Path;
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};

use concat_export::ClipKind;
use concat_media::{DecodeOptions, Decoder, FrameSource};

use crate::export::{ExportJobSnapshot, ExportListener, ExportSettings, fraction_of};
use crate::library::even;
use crate::session::MobileSession;
use crate::{MobileError, context};

/// How a GIF is made.
#[derive(Debug, Clone, uniffi::Record)]
pub struct GifSettings {
    /// Where the GIF is written.
    pub output: String,
    /// The picture's short side in pixels; the long side follows the
    /// canvas's shape.
    pub short_side: u32,
    /// Pictures per second.
    pub fps: u32,
}

/// The frame size for a canvas of `width` by `height` at `short_side`,
/// even on both sides and within what a GIF can hold.
pub(crate) fn gif_size(width: u32, height: u32, short_side: u32) -> (u32, u32) {
    let short = width.min(height).max(1) as f64;
    let scale = f64::from(short_side.clamp(64, 1080)) / short;
    let size = |side: u32| even(((f64::from(side) * scale).round() as u32).clamp(2, 4096));
    (size(width), size(height))
}

/// The delay after each picture, in the hundredths of a second GIF counts in.
pub(crate) fn gif_delay(fps: u32) -> u16 {
    (100.0 / f64::from(fps.clamp(1, 50))).round() as u16
}

/// Draws the project through the offline export renderer, then converts its
/// completed frames to GIF. Both steps share the exporter's single-flight job
/// and cancellation handle, but neither reads the preview monitor or cache.
#[uniffi::export]
pub fn start_gif_export(
    session: Arc<MobileSession>,
    settings: GifSettings,
    listener: Arc<dyn ExportListener>,
) -> Result<(), MobileError> {
    let output = Path::new(&settings.output);
    if settings.output.trim().is_empty()
        || output.extension().and_then(|value| value.to_str()).map_or(true, |ext| !ext.eq_ignore_ascii_case("gif"))
        || ![240, 320, 480].contains(&settings.short_side)
        || ![8, 10, 15].contains(&settings.fps)
    {
        return Err(MobileError::Failed(
            "Choose a supported GIF destination, size, and frame rate.".to_owned(),
        ));
    }

    let app = context()?;
    let job = app
        .exporter
        .begin()
        .map_err(|_| MobileError::Busy("An export is already running.".to_owned()))?;
    let view = session.view();
    if view.duration_us <= 0 {
        return Err(MobileError::Failed("There is nothing to export.".to_owned()));
    }

    let duration_us = view.duration_us;
    let (width, height) = gif_size(view.width, view.height, settings.short_side);
    let intermediate = output.with_file_name(format!(
        "{}.render.mp4",
        output.file_stem().and_then(|value| value.to_str()).unwrap_or("capcraft"),
    ));
    let video_settings = ExportSettings {
        resolution: settings.short_side,
        fps: settings.fps,
        bitrate_kbps: crate::export::suggested_bitrate_kbps(width, height, settings.fps),
        hevc: false,
        output: intermediate.to_string_lossy().into_owned(),
    };
    let snapshot: ExportJobSnapshot = session.export_snapshot(&video_settings)?;
    let mut request = snapshot.request;
    request.width = width;
    request.height = height;
    // GIF is silent: omit audio-only and sound-treatment clips, and do not
    // probe or mix audio streams embedded in otherwise visual clips.
    request
        .clips
        .retain(|clip| !matches!(clip.kind, ClipKind::Audio | ClipKind::SoundLayer));
    for clip in &mut request.clips {
        clip.has_audio = Some(false);
    }

    let _ = std::fs::remove_file(&intermediate);
    listener.on_stage("preparing".to_owned());
    std::thread::Builder::new()
        .name("capcraft-gif-export".to_owned())
        .spawn(move || {
            let cancel = job.cancel_handle();
            let mut last_stage: Option<&'static str> = None;
            let mut last_fraction = -1.0f32;
            let rendered = concat_host::export::run(&request, &cancel, |progress| {
                if last_stage != Some(progress.stage) {
                    last_stage = Some(progress.stage);
                    listener.on_stage(progress.stage.to_owned());
                }
                let fraction = (fraction_of(progress) * 0.9).clamp(0.0, 0.9);
                if fraction - last_fraction >= 0.005 {
                    last_fraction = fraction;
                    listener.on_progress(fraction);
                }
            });
            let result = match rendered {
                Ok(_) if !cancel.load(Ordering::Relaxed) => {
                    listener.on_stage("encoding gif".to_owned());
                    write_video_as_gif(
                        &intermediate,
                        &settings,
                        width,
                        height,
                        duration_us,
                        &cancel,
                        &|fraction| listener.on_progress((0.9 + fraction * 0.1).clamp(0.9, 1.0)),
                    )
                }
                Ok(_) => Err("export cancelled".to_owned()),
                Err(message) => Err(message),
            };
            let _ = std::fs::remove_file(&intermediate);
            match result {
                Ok(()) => {
                    listener.on_progress(1.0);
                    listener.on_done(settings.output.clone());
                }
                Err(message) => {
                    let _ = std::fs::remove_file(&settings.output);
                    listener.on_failed(message, job.cancelled());
                }
            }
            drop(job);
        })
        .map_err(|error| MobileError::Failed(format!("could not start the export: {error}")))?;
    Ok(())
}

/// Converts the offline-rendered MP4 into a GIF. Cancellation is checked
/// between decoded pictures and the source dimensions are validated.
fn write_video_as_gif(
    video: &Path,
    settings: &GifSettings,
    width: u32,
    height: u32,
    duration_us: i64,
    cancelled: &AtomicBool,
    progress: &dyn Fn(f32),
) -> Result<(), String> {
    if cancelled.load(Ordering::Relaxed) {
        return Err("export cancelled".to_owned());
    }
    let mut decoder = Decoder::open(video, &DecodeOptions::default())
        .map_err(|error| format!("could not read the rendered GIF frames: {error}"))?;
    let file = File::create(&settings.output)
        .map_err(|error| format!("could not create the GIF: {error}"))?;
    let mut encoder = gif::Encoder::new(BufWriter::new(file), width as u16, height as u16, &[])
        .map_err(|error| format!("could not initialize the GIF encoder: {error}"))?;
    encoder
        .set_repeat(gif::Repeat::Infinite)
        .map_err(|error| error.to_string())?;

    let fps = settings.fps;
    let estimated_total = ((duration_us.max(0) as f64 / 1_000_000.0) * f64::from(fps))
        .ceil()
        .max(1.0) as u64;
    let delay = gif_delay(fps);
    let mut written = 0_u64;
    loop {
        if cancelled.load(Ordering::Relaxed) {
            return Err("export cancelled".to_owned());
        }
        let decoded = decoder
            .next_frame()
            .map_err(|error| format!("could not decode a rendered frame: {error}"))?;
        let Some(frame) = decoded else { break };
        if frame.width() != width || frame.height() != height {
            return Err("the offline renderer returned an unexpected GIF frame size".to_owned());
        }
        let mut rgba: Vec<u8> = if frame.bytes_per_pixel() == 4 {
            frame.into_pixels()
        } else {
            frame.pixels().chunks_exact(2).map(|pair| pair[1]).collect()
        };
        if rgba.len() != width as usize * height as usize * 4 {
            return Err("a rendered GIF frame had an invalid pixel buffer".to_owned());
        }
        let mut picture = gif::Frame::from_rgba_speed(width as u16, height as u16, &mut rgba, 10);
        picture.delay = delay;
        encoder
            .write_frame(&picture)
            .map_err(|error| format!("could not write a GIF frame: {error}"))?;
        written += 1;
        progress((written as f32 / estimated_total as f32).clamp(0.0, 0.99));
    }
    if cancelled.load(Ordering::Relaxed) {
        return Err("export cancelled".to_owned());
    }
    if written == 0 {
        return Err("the offline render did not contain a GIF frame".to_owned());
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::{gif_delay, gif_size};

    #[test]
    fn a_tall_canvas_keeps_its_shape_at_the_short_side() {
        assert_eq!(gif_size(1080, 1920, 480), (480, 852));
        assert_eq!(gif_size(1920, 1080, 320), (568, 320));
    }

    #[test]
    fn delays_are_in_hundredths() {
        assert_eq!(gif_delay(10), 10);
        assert_eq!(gif_delay(15), 7);
        assert_eq!(gif_delay(0), 100);
    }
}
