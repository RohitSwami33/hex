//! Local adapter for Telegram's TinyASR (`dkaraush/tinyasr`) on macOS.
//!
//! Loads the uncompressed `.tzf` model pack and `silero_vad.onnx` from
//! `<Application Support>/hex/models/tinyasr/` (plus optional `tinypar.tpar`
//! when present). Runs entirely on-device with zero network calls.

use std::path::PathBuf;
use std::thread;

use color_eyre::eyre::{Result, WrapErr, bail, eyre};

use crate::transcription::models::{TranscriptionSelection, models_dir};
use crate::transcription::transcript::{Heard, TimestampLevel, Transcript, TranscriptSegment};

pub(crate) const MODEL_DIR_NAME: &str = "tinyasr";
pub(crate) const ENGLISH_ASR_FILENAME: &str = "en-es-it-pt.tzf";
pub(crate) const HINDI_ASR_FILENAME: &str = "hi-mr-ur.tzf";
pub(crate) const VAD_FILENAME: &str = "silero_vad.onnx";
pub(crate) const PARA_FILENAME: &str = "tinypar.tpar";
pub(crate) const APPROX_DOWNLOAD_BYTES: u64 = 79_000_000;

pub(crate) fn model_dir() -> Result<PathBuf> {
    Ok(models_dir()?.join(MODEL_DIR_NAME))
}

pub(crate) fn asr_filename_for(language: &str) -> &'static str {
    let base = language.trim().to_ascii_lowercase();
    let code = base.split(['-', '_']).next().unwrap_or("");
    match code {
        "hi" | "mr" | "ur" => HINDI_ASR_FILENAME,
        _ => ENGLISH_ASR_FILENAME,
    }
}

pub(crate) fn asr_path() -> Result<PathBuf> {
    Ok(model_dir()?.join(ENGLISH_ASR_FILENAME))
}

pub(crate) fn asr_path_for(language: &str) -> Result<PathBuf> {
    Ok(model_dir()?.join(asr_filename_for(language)))
}

pub(crate) fn vad_path() -> Result<PathBuf> {
    Ok(model_dir()?.join(VAD_FILENAME))
}

pub(crate) fn is_installed() -> bool {
    let (Ok(en), Ok(vad)) = (asr_path_for("en"), vad_path()) else {
        return false;
    };
    en.is_file() && vad.is_file()
}

pub(crate) struct TinyAsr {
    models: tinyasr::Models,
    selection: TranscriptionSelection,
}

impl TinyAsr {
    pub(crate) fn load(selection: &TranscriptionSelection) -> Result<Self> {
        let mut language = selection.language.trim().to_ascii_lowercase();
        if language.is_empty() || language == "auto" {
            language = "en".into();
        }
        let filename = asr_filename_for(&language);
        let asr = asr_path_for(&language)?;
        let vad = vad_path()?;
        if !asr.is_file() || !vad.is_file() {
            bail!(
                "TinyASR model files not found in {}; expected {filename} and {VAD_FILENAME}",
                model_dir()?.display()
            );
        }

        let mut models = tinyasr::Models::load_file(&asr, &vad)
            .map_err(|err| eyre!("failed to load TinyASR model: {err}"))?;

        let threads = thread::available_parallelism()
            .map(|n| n.get().clamp(1, 4))
            .unwrap_or(2);
        models.set_threads(threads);

        let para = model_dir()?.join(PARA_FILENAME);
        if para.is_file() {
            models
                .set_para_file(Some(&para))
                .map_err(|err| eyre!("failed to load TinyASR tinypar model: {err}"))?;
        }

        if !models
            .langs()
            .iter()
            .any(|code| code.eq_ignore_ascii_case(&language))
        {
            bail!(
                "TinyASR model pack at {} does not support language '{language}' (available: {})",
                asr.display(),
                models.langs().join(", ")
            );
        }

        let mut normalized = selection.clone();
        normalized.language = language;
        Ok(Self {
            models,
            selection: normalized,
        })
    }

    pub(crate) fn matches_selection(&self, selection: &TranscriptionSelection) -> bool {
        let wanted = if selection.language.trim().is_empty() || selection.language == "auto" {
            "en"
        } else {
            selection.language.trim()
        };
        self.selection.model == selection.model
            && self.selection.language.eq_ignore_ascii_case(wanted)
    }

    pub(crate) fn transcribe(&mut self, samples: &[f32]) -> Result<Heard> {
        self.transcribe_timed(samples)
            .map(|transcript| Heard::new(transcript.text, Some(self.selection.language.clone())))
    }

    pub(crate) fn transcribe_segments(&mut self, samples: &[f32]) -> Result<Transcript> {
        self.transcribe_in(samples, &self.selection.language)
    }

    pub(crate) fn transcribe_segments_in(
        &mut self,
        samples: &[f32],
        language: &str,
    ) -> Result<Transcript> {
        let lang = if language.trim().is_empty() || language == "auto" {
            &self.selection.language
        } else {
            language.trim()
        };
        self.transcribe_in(samples, lang)
    }

    pub(crate) fn transcribe_timed(&mut self, samples: &[f32]) -> Result<Transcript> {
        self.transcribe_in(samples, &self.selection.language)
    }

    pub(crate) fn timestamps(&self) -> TimestampLevel {
        TimestampLevel::Word
    }

    fn transcribe_in(&self, samples: &[f32], language: &str) -> Result<Transcript> {
        if samples.is_empty() {
            return Ok(Transcript::default());
        }

        // Prepend ~0.5 s of silence to avoid upstream VAD onset trimming at t=0.
        const ONSET_PAD_SAMPLES: usize = 8_000;
        let offset_ms = (ONSET_PAD_SAMPLES as f32 / tinyasr::SAMPLE_RATE as f32 * 1000.0) as i64;

        let mut tx = tinyasr::Transcription::new(&self.models, language, tinyasr::DEFAULT_BEAM)
            .map_err(|err| eyre!("TinyASR init failed: {err}"))
            .wrap_err("starting TinyASR transcription")?;

        let pad = vec![0.0f32; ONSET_PAD_SAMPLES];
        tx.push(&pad);
        tx.push(samples);
        tx.finish();

        let mut segments = Vec::new();
        let mut words = Vec::new();
        let mut full_text = String::new();

        for piece in tx {
            if piece.is_empty() {
                continue;
            }
            let mut piece_text = String::new();
            let piece_start = (piece[0].start * 1000.0).round() as i64;
            let piece_end = (piece[piece.len() - 1].end * 1000.0).round() as i64;

            for w in piece {
                if !w.join && !piece_text.is_empty() {
                    piece_text.push(' ');
                }
                piece_text.push_str(&w.text);
                words.push(TranscriptSegment {
                    start_ms: ((w.start * 1000.0).round() as i64 - offset_ms).max(0),
                    end_ms: ((w.end * 1000.0).round() as i64 - offset_ms).max(0),
                    text: w.text,
                });
            }

            if !piece_text.is_empty() {
                if !full_text.is_empty() {
                    full_text.push(' ');
                }
                full_text.push_str(&piece_text);
                segments.push(TranscriptSegment {
                    start_ms: (piece_start - offset_ms).max(0),
                    end_ms: (piece_end - offset_ms).max(0),
                    text: piece_text,
                });
            }
        }

        Ok(Transcript {
            text: full_text,
            segments,
            words,
        })
    }
}
