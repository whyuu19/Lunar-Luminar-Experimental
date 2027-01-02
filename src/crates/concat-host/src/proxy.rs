// SPDX-License-Identifier: AGPL-3.0-or-later
// SPDX-FileCopyrightText: 2026 Jareer Abdullah and Concat contributors

//! Proxies: a smaller copy of a large file, written once into the
//! project's cache, that playback and the filmstrips read instead of the
//! original.
//!
//! A 4K file decodes at a few frames a second on a laptop without
//! hardware decode; its quarter-size copy decodes at dozens. So a file
//! larger than HD gets one, written on the scheduler's proxy lane - one
//! at a time, on two threads, so the machine stays usable meanwhile - and
//! adopted into the reader pool as the file's stand-in. A request that
//! asks for the proxy reads it; the paused monitor and the export never
//! do, and see the original. The copy is named after the file's path,
//! size and modification time, so a file replaced on disk gets a fresh
//! one and the old copy is swept with the rest of the cache.

use std::collections::{HashMap, HashSet};
use std::sync::atomic::{AtomicBool, Ordering};
use std::hash::{Hash, Hasher};
use std::path::{Path, PathBuf};
use std::sync::{Mutex, OnceLock};

use concat_core::frame::Signal;
use concat_media::decode::{DecodeOptions, Decoder, FrameSource};
use concat_media::{ColorRange, EncodeOptions, Encoder, FrameSink, Priority, RateMode, VideoCodec};

/// A file with more pixels than this gets a proxy: anything larger than
/// full HD.
const PIXELS_WITHOUT_PROXY: u64 = 1920 * 1080;
/// The proxy's long side is the original's divided by this, and never
/// shorter than [`SHORTEST_LONG_SIDE`].
const DIVISOR: u32 = 4;
const SHORTEST_LONG_SIDE: u32 = 960;

/// Whether a `width` by `height` file is worth a proxy.
pub fn wanted(width: u32, height: u32) -> bool {
    u64::from(width) * u64::from(height) > PIXELS_WITHOUT_PROXY
}

/// The proxy's size for a `width` by `height` original: the long side a
/// quarter of the original's, not under [`SHORTEST_LONG_SIDE`] and never
/// over the original, the aspect kept, both sides even.
pub fn size_for(width: u32, height: u32) -> (u32, u32) {
    let (width, height) = (width.max(2), height.max(2));
    let long = width.max(height);
    let target = (long / DIVISOR).max(SHORTEST_LONG_SIDE).min(long);
    let scale = f64::from(target) / f64::from(long);
    let side = |px: u32| (((f64::from(px) * scale).round() as u32) & !1).max(2);
    (side(width), side(height))
}

/// Where the proxy of `media` lives under `project`: named by the file's
/// path, size and modification time, and by the range it is read as,
/// since the copy is written from the corrected picture and a correction
/// changed is a different copy - and by whether the file is HDR, whose
/// proxy keeps its signal, so the tone-mapped copies earlier builds wrote
/// of one are written again. None for a file that cannot be stat'ed,
/// which cannot be read either.
pub fn path_for(
    project: &Path,
    media: &str,
    range: Option<ColorRange>,
    hdr: bool,
) -> Option<PathBuf> {
    let meta = std::fs::metadata(media).ok()?;
    let mut hasher = std::collections::hash_map::DefaultHasher::new();
    media.hash(&mut hasher);
    meta.len().hash(&mut hasher);
    if let Some(range) = range {
        range.name().hash(&mut hasher);
    }
    if hdr {
        "hdr".hash(&mut hasher);
    }
    if let Ok(modified) = meta.modified()
        && let Ok(since) = modified.duration_since(std::time::UNIX_EPOCH)
    {
        since.as_secs().hash(&mut hasher);
    }
    Some(
        project
            .join("cache")
            .join("proxy")
            .join(format!("{:016x}.mp4", hasher.finish())),
    )
}

/// The proxy of `media` under `project`, read as `range`, when it has
/// been written - an HDR one or an SDR one, whichever there is: a
/// filmstrip reads either.
pub fn existing(project: &Path, media: &str, range: Option<ColorRange>) -> Option<PathBuf> {
    [true, false]
        .into_iter()
        .filter_map(|hdr| path_for(project, media, range, hdr))
        .find(|path| path.is_file())
}

/// The state of one proxy request, exposed to the application layer.
#[derive(Clone, Debug)]
pub struct Status {
    /// notNeeded, notStarted, queued, generating, ready, failed or cancelled.
    pub state: String,
    /// A recoverable reason when generation failed.
    pub detail: Option<String>,
}

#[derive(Clone, Debug)]
enum TaskState {
    Queued,
    Generating,
    Failed(String),
    Cancelled,
}

struct Task {
    state: TaskState,
    cancel: std::sync::Arc<AtomicBool>,
    /// True once the scheduler closure has completely stopped touching the target.
    finished: bool,
}

fn tasks() -> &'static Mutex<HashMap<PathBuf, Task>> {
    static TASKS: OnceLock<Mutex<HashMap<PathBuf, Task>>> = OnceLock::new();
    TASKS.get_or_init(|| Mutex::new(HashMap::new()))
}

/// Queues a proxy only once. Failed or cancelled requests are not retried
/// every frame; the application must explicitly call `retry`.
pub fn ensure(
    project: &Path,
    media: &str,
    width: u32,
    height: u32,
    range: Option<ColorRange>,
    hdr: bool,
) -> bool {
    schedule(project, media, width, height, range, hdr, false)
}

/// Explicitly retries a failed or cancelled proxy request.
pub fn retry(
    project: &Path,
    media: &str,
    width: u32,
    height: u32,
    range: Option<ColorRange>,
    hdr: bool,
) -> bool {
    schedule(project, media, width, height, range, hdr, true)
}

fn schedule(
    project: &Path,
    media: &str,
    width: u32,
    height: u32,
    range: Option<ColorRange>,
    hdr: bool,
    retry: bool,
) -> bool {
    if !wanted(width, height) {
        return false;
    }
    let Some(target) = path_for(project, media, range, hdr) else {
        return false;
    };
    let pool = crate::scheduler().pool();
    if target.is_file() {
        if pool.proxy_of(Path::new(media)).as_deref() != Some(target.as_path()) {
            pool.adopt_proxy(Path::new(media), target);
        }
        return true;
    }

    let cancellation = std::sync::Arc::new(AtomicBool::new(false));
    {
        let mut book = tasks().lock().unwrap_or_else(|poisoned| poisoned.into_inner());
        if let Some(existing) = book.get(&target) {
            match &existing.state {
                TaskState::Queued | TaskState::Generating => return true,
                TaskState::Cancelled if !existing.finished => return true,
                TaskState::Failed(_) | TaskState::Cancelled if !retry => return false,
                TaskState::Failed(_) | TaskState::Cancelled => {}
            }
        }
        book.insert(target.clone(), Task {
            state: TaskState::Queued,
            cancel: std::sync::Arc::clone(&cancellation),
            finished: false,
        });
    }

    let source = media.to_owned();
    let size = size_for(width, height);
    crate::scheduler().submit(Priority::Proxy, move || {
        {
            let mut book = tasks().lock().unwrap_or_else(|poisoned| poisoned.into_inner());
            let Some(task) = book.get_mut(&target) else { return; };
            if cancellation.load(Ordering::Acquire) {
                task.state = TaskState::Cancelled;
                task.finished = true;
                return;
            }
            task.state = TaskState::Generating;
        }

        let result = write_cancellable(&source, &target, size, range, &cancellation);
        let mut book = tasks().lock().unwrap_or_else(|poisoned| poisoned.into_inner());
        let Some(task) = book.get_mut(&target) else { return; };
        if !std::sync::Arc::ptr_eq(&task.cancel, &cancellation) {
            return;
        }
        if cancellation.load(Ordering::Acquire) {
            task.state = TaskState::Cancelled;
            task.finished = true;
            return;
        }
        match result {
            Ok(()) => {
                crate::scheduler().pool().adopt_proxy(Path::new(&source), target.clone());
                book.remove(&target);
                log::info!("{source}: proxy written to {}", target.display());
            }
            Err(error) => {
                log::warn!("{source}: no proxy: {error}");
                if let Some(task) = book.get_mut(&target) {
                    task.state = TaskState::Failed(error);
                    task.finished = true;
                }
            }
        }
    });
    true
}

/// Reads the current state for a source. Missing source media is a recoverable
/// error rather than a reason to stop the timeline.
pub fn status(
    project: &Path,
    media: &str,
    width: u32,
    height: u32,
    range: Option<ColorRange>,
    hdr: bool,
) -> Status {
    if !wanted(width, height) {
        return Status { state: "notNeeded".to_owned(), detail: None };
    }
    let Some(target) = path_for(project, media, range, hdr) else {
        return Status { state: "failed".to_owned(), detail: Some("Source media is unavailable.".to_owned()) };
    };
    if target.is_file() {
        return Status { state: "ready".to_owned(), detail: None };
    }
    let book = tasks().lock().unwrap_or_else(|poisoned| poisoned.into_inner());
    match book.get(&target).map(|task| &task.state) {
        Some(TaskState::Queued) => Status { state: "queued".to_owned(), detail: None },
        Some(TaskState::Generating) => Status { state: "generating".to_owned(), detail: None },
        Some(TaskState::Failed(error)) => Status { state: "failed".to_owned(), detail: Some(error.clone()) },
        Some(TaskState::Cancelled) => Status { state: "cancelled".to_owned(), detail: None },
        None => Status { state: "notStarted".to_owned(), detail: None },
    }
}

/// Cancels a queued or running proxy for one source.
pub fn cancel(project: &Path, media: &str, range: Option<ColorRange>, hdr: bool) -> bool {
    let Some(target) = path_for(project, media, range, hdr) else { return false; };
    let mut book = tasks().lock().unwrap_or_else(|poisoned| poisoned.into_inner());
    let Some(task) = book.get_mut(&target) else { return false; };
    task.cancel.store(true, Ordering::Release);
    task.state = TaskState::Cancelled;
    true
}

/// Cancels all proxy work owned by a project.
pub fn cancel_project(project: &Path) -> usize {
    let prefix = project.join("cache").join("proxy");
    let mut book = tasks().lock().unwrap_or_else(|poisoned| poisoned.into_inner());
    let mut cancelled = 0;
    for (path, task) in book.iter_mut() {
        if path.starts_with(&prefix) && matches!(&task.state, TaskState::Queued | TaskState::Generating) {
            task.cancel.store(true, Ordering::Release);
            task.state = TaskState::Cancelled;
            cancelled += 1;
        }
    }
    cancelled
}

/// Removes stale proxy files, leaving every queued or active task alone.
pub fn sweep(project: &Path, keep: &HashSet<PathBuf>) -> usize {
    let dir = project.join("cache").join("proxy");
    let Ok(entries) = std::fs::read_dir(&dir) else { return 0; };
    let book = tasks().lock().unwrap_or_else(|poisoned| poisoned.into_inner());
    let mut removed = 0;
    for entry in entries.flatten() {
        let path = entry.path();
        let active = book.get(&path).is_some_and(|task| {
            !task.finished
                || matches!(&task.state, TaskState::Queued | TaskState::Generating)
        });
        if path.extension().is_some_and(|extension| extension == "mp4")
            && !keep.contains(&path) && !active && std::fs::remove_file(&path).is_ok()
        {
            removed += 1;
        }
    }
    removed
}

/// Writes the proxy of `source`, read as `range`, at `size` to `target`:
/// H.264, a fast preset, two threads, in software, into a temporary name
/// that is moved into place only when whole, so a copy that is there is a
/// copy that is complete. The copy is tagged video range and converted to
/// match, so it is read as it is and needs no correction of its own. An
/// HDR source's copy keeps its signal - HEVC in ten bits, HLG or PQ as the
/// source is, on the hardware encoder where there is one - so an HDR
/// timeline plays it as the original draws when paused.
pub fn write(
    source: &str,
    target: &Path,
    size: (u32, u32),
    range: Option<ColorRange>,
) -> Result<(), String> {
    write_cancellable(source, target, size, range, &AtomicBool::new(false))
}

/// Writes a proxy while observing cancellation between decoded frames.
pub fn write_cancellable(
    source: &str,
    target: &Path,
    (width, height): (u32, u32),
    range: Option<ColorRange>,
    cancellation: &AtomicBool,
) -> Result<(), String> {
    let info = concat_media::probe(source).map_err(|error| error.to_string())?;
    let (rate, signal) = info
        .video
        .as_ref()
        .map(|video| (video.frame_rate, video.signal))
        .ok_or_else(|| "no video stream".to_owned())?;
    let hdr = matches!(signal, Signal::Hlg | Signal::Pq);
    if let Some(folder) = target.parent() {
        std::fs::create_dir_all(folder)
            .map_err(|error| format!("{}: {error}", folder.display()))?;
    }
    // Written beside the target under a name the muxer still knows the
    // format of, and moved into place only when whole.
    let partial = target.with_extension("part.mp4");
    let options = DecodeOptions::default()
        .scaled_to(width, height)
        .in_software()
        .threaded(2)
        .in_range(range)
        .deep(hdr);
    let mut decoder = Decoder::open(source, &options).map_err(|error| error.to_string())?;
    let encoding = EncodeOptions {
        codec: if hdr {
            VideoCodec::Hevc
        } else {
            VideoCodec::H264
        },
        preset: "veryfast".to_owned(),
        crf: 23,
        // A proxy is a working copy: the CRF says how good, and no
        // bitrate target ever applies to it.
        rate_mode: RateMode::Vbr,
        bitrate_kbps: 0,
        ten_bit: false,
        color_range: ColorRange::Limited,
        // HEVC in ten bits costs the CPU far more than H.264 does; the
        // media engine does it for nothing where there is one.
        hardware: hdr,
        threads: 2,
        software_only: false,
    };
    let mut encoder = if hdr {
        Encoder::create_hdr(&partial, width, height, rate, &encoding, signal)
    } else {
        Encoder::create(&partial, width, height, rate, &encoding)
    }
    .map_err(|error| error.to_string())?;
    let result = (|| {
        loop {
            if cancellation.load(Ordering::Acquire) {
                return Err("proxy generation cancelled".to_owned());
            }
            let Some(frame) = decoder.next_frame().map_err(|error| error.to_string())? else {
                break;
            };
            if cancellation.load(Ordering::Acquire) {
                return Err("proxy generation cancelled".to_owned());
            }
            encoder.write_frame(&frame).map_err(|error| error.to_string())?;
        }
        encoder.finish().map_err(|error| error.to_string())
    })();
    // Windows will not rename or delete a file something still holds open,
    // and a finished encoder keeps its output open until it is dropped.
    drop(encoder);
    drop(decoder);
    if cancellation.load(Ordering::Acquire) {
        let _ = std::fs::remove_file(&partial);
        return Err("proxy generation cancelled".to_owned());
    }
    match result {
        Ok(()) if cancellation.load(Ordering::Acquire) => {
            let _ = std::fs::remove_file(&partial);
            Err("proxy generation cancelled".to_owned())
        }
        Ok(()) => std::fs::rename(&partial, target)
            .map_err(|error| format!("{}: {error}", target.display())),
        Err(error) => {
            let _ = std::fs::remove_file(&partial);
            Err(error)
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// An HDR file's proxy keeps its signal: HEVC, HLG as the file is,
    /// its grey coming back as the same signal - under a name of its own,
    /// so the tone-mapped copy an earlier build wrote is written again.
    #[test]
    fn an_hdr_file_gets_an_hdr_proxy() {
        use concat_core::frame::{Depth, Frame};
        use concat_core::time::FrameRate;
        if !VideoCodec::Hevc.available() {
            eprintln!("no HEVC encoder in the linked FFmpeg; skipped");
            return;
        }
        let dir = std::env::temp_dir().join(format!("concat-proxy-hdr-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).expect("temp dir");
        let media = dir.join("iphone.mp4");
        let value = (0.6f64 * 65_535.0).round() as u16;
        {
            let mut encoder = Encoder::create_hdr(
                &media,
                640,
                360,
                FrameRate::THIRTY,
                &EncodeOptions {
                    codec: VideoCodec::Hevc,
                    preset: "ultrafast".to_owned(),
                    hardware: false,
                    ..EncodeOptions::default()
                },
                Signal::Hlg,
            )
            .expect("encodes");
            let pixel: Vec<u8> = [value, value, value, u16::MAX]
                .iter()
                .flat_map(|channel| channel.to_le_bytes())
                .collect();
            let frame = Frame::from_rgba64(640, 360, pixel.repeat(640 * 360), Signal::Hlg)
                .expect("a deep frame");
            for _ in 0..6 {
                encoder.write_frame(&frame).expect("writes");
            }
            encoder.finish().expect("finishes");
        }
        let source = media.to_string_lossy().into_owned();
        let project = dir.join("project");
        let target = path_for(&project, &source, None, true).expect("a path");
        assert_ne!(
            Some(&target),
            path_for(&project, &source, None, false).as_ref()
        );
        write(&source, &target, (320, 180), None).expect("writes the proxy");
        let info = concat_media::probe(&target).expect("probes");
        let video = info.video.expect("has pictures");
        assert_eq!((video.codec.as_str(), video.signal), ("hevc", Signal::Hlg));
        let mut decoder =
            Decoder::open(&target, &DecodeOptions::default().deep(true)).expect("opens");
        let frame = decoder.next_frame().expect("decodes").expect("a frame");
        assert_eq!(frame.depth(), Depth::Sixteen);
        let at = ((90 * 320 + 160) * 8) as usize;
        let got = u16::from_le_bytes([frame.pixels()[at], frame.pixels()[at + 1]]);
        assert!(
            got.abs_diff(value) < 1_000,
            "the HLG grey {value} came back {got}"
        );
        assert_eq!(existing(&project, &source, None), Some(target));
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn only_files_larger_than_hd_get_a_proxy() {
        assert!(!wanted(1920, 1080));
        assert!(!wanted(1280, 720));
        assert!(wanted(3840, 2160));
        assert!(wanted(2560, 1440));
        assert!(!wanted(0, 0));
    }

    #[test]
    fn a_proxy_is_a_quarter_of_the_long_side_but_never_tiny_or_larger() {
        assert_eq!(size_for(3840, 2160), (960, 540));
        assert_eq!(size_for(7680, 4320), (1920, 1080));
        // A tall file keeps its way up.
        assert_eq!(size_for(2160, 3840), (540, 960));
        // A file too small for a quarter gets the floor, never upscaled.
        assert_eq!(size_for(2560, 1440), (960, 540));
        assert_eq!(size_for(640, 480), (640, 480));
        // Odd sizes come out even, and nothing is ever under two.
        let (w, h) = size_for(3841, 2161);
        assert!(w % 2 == 0 && h % 2 == 0);
        assert_eq!(size_for(1, 1), (2, 2));
    }

    /// A proxy written from a file larger than HD is a quarter of it, is
    /// adopted by the pool, and serves a moving request while the paused
    /// one still reads the original.
    #[test]
    fn a_written_proxy_is_read_for_a_moving_picture_only() {
        use concat_core::frame::Frame;
        use concat_core::time::FrameRate;
        let dir = std::env::temp_dir().join(format!("concat-proxy-write-{}", std::process::id()));
        std::fs::create_dir_all(&dir).expect("temp dir");
        let media = dir.join("big.mp4");
        {
            let mut encoder = Encoder::create(
                &media,
                2560,
                1440,
                FrameRate::THIRTY,
                &EncodeOptions {
                    preset: "ultrafast".to_owned(),
                    hardware: false,
                    ..EncodeOptions::default()
                },
            )
            .expect("encodes");
            for index in 0..6u8 {
                let mut frame = Frame::black(2560, 1440);
                frame.fill([index * 40, 20, 200, 255]);
                encoder.write_frame(&frame).expect("writes");
            }
            encoder.finish().expect("finishes");
        }
        let project = dir.join("project");
        let source = media.to_string_lossy().into_owned();
        assert!(
            ensure(&project, &source, 2560, 1440, None, false),
            "worth a proxy"
        );
        crate::scheduler().drain();
        let proxy = existing(&project, &source, None).expect("the proxy was written");
        let info = concat_media::probe(&proxy).expect("probes");
        let video = info.video.expect("has pictures");
        assert_eq!((video.width, video.height), (960, 540));
        let pool = crate::scheduler().pool();
        assert_eq!(
            pool.proxy_of(Path::new(&source)).as_deref(),
            Some(proxy.as_path())
        );
        // Second time round: nothing to write, still adopted.
        assert!(ensure(&project, &source, 2560, 1440, None, false));
        let time = FrameRate::THIRTY.time_of_frame(2);
        let moving = pool
            .frame(&concat_media::FrameRequest::new(&source, time, 480, 270).from_proxy(true))
            .expect("reads the proxy");
        assert_eq!((moving.width(), moving.height()), (480, 270));
        let paused = pool
            .frame(&concat_media::FrameRequest::new(&source, time, 480, 270))
            .expect("reads the original");
        assert_eq!((paused.width(), paused.height()), (480, 270));
        // A file not worth a proxy is left alone.
        assert!(!ensure(&project, &source, 1280, 720, None, false));
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn the_proxy_path_follows_the_file_and_changes_when_the_file_does() {
        let dir = std::env::temp_dir().join(format!("concat-proxy-path-{}", std::process::id()));
        std::fs::create_dir_all(&dir).expect("temp dir");
        let media = dir.join("clip.mp4");
        std::fs::write(&media, b"one").expect("writes");
        let project = dir.join("project");
        let first = path_for(&project, &media.to_string_lossy(), None, false).expect("a path");
        assert!(first.starts_with(project.join("cache").join("proxy")));
        assert!(existing(&project, &media.to_string_lossy(), None).is_none());
        // Read as another range, the file is another proxy too: the copy
        // holds the corrected picture.
        let full = path_for(
            &project,
            &media.to_string_lossy(),
            Some(ColorRange::Full),
            false,
        )
        .expect("a path");
        assert_ne!(first, full, "a file read as full range is another proxy");
        std::fs::write(&media, b"one more byte").expect("writes");
        let second = path_for(&project, &media.to_string_lossy(), None, false).expect("a path");
        assert_ne!(first, second, "a changed file is another proxy");
        assert!(
            path_for(
                &project,
                &dir.join("missing.mp4").to_string_lossy(),
                None,
                false
            )
            .is_none()
        );
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn a_sweep_keeps_what_is_named_and_what_is_being_written() {
        let scratch =
            std::env::temp_dir().join(format!("concat-proxy-sweep-{}", std::process::id()));
        let dir = scratch.join("cache").join("proxy");
        std::fs::create_dir_all(&dir).expect("a proxy folder");
        let kept = dir.join("1111111111111111.mp4");
        let stale = dir.join("2222222222222222.mp4");
        let busy = dir.join("3333333333333333.mp4");
        let partial = dir.join("4444444444444444.mp4.part");
        for file in [&kept, &stale, &busy, &partial] {
            std::fs::write(file, b"x").expect("writes");
        }
        tasks()
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner())
            .insert(
                busy.clone(),
                Task {
                    state: TaskState::Generating,
                    cancel: std::sync::Arc::new(AtomicBool::new(false)),
                    finished: false,
                },
            );
        let keep: HashSet<PathBuf> = [kept.clone()].into_iter().collect();
        assert_eq!(sweep(&scratch, &keep), 1);
        assert!(kept.is_file() && busy.is_file() && partial.is_file());
        assert!(!stale.is_file());
        tasks()
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner())
            .remove(&busy);
        let _ = std::fs::remove_dir_all(&scratch);
    }
}
