//! Transcription locale avec whisper.cpp : aucun son ne quitte le PC.

use super::listener::Transcriber;
use std::path::Path;
use whisper_rs::{FullParams, SamplingStrategy, WhisperContext, WhisperContextParameters, WhisperState};

pub struct WhisperTranscriber {
    // Le contexte doit vivre aussi longtemps que l'état qui en dépend.
    _context: WhisperContext,
    state: WhisperState,
    threads: i32,
}

impl WhisperTranscriber {
    pub fn load(model: &Path) -> Result<Self, String> {
        let path = model.to_str().ok_or("Chemin du modèle invalide")?;
        let context = WhisperContext::new_with_params(path, WhisperContextParameters::default())
            .map_err(|e| format!("Modèle vocal illisible : {e}"))?;
        let state = context.create_state().map_err(|e| format!("Initialisation de Whisper impossible : {e}"))?;
        let threads = std::thread::available_parallelism().map(|n| n.get().min(4)).unwrap_or(2) as i32;
        Ok(Self { _context: context, state, threads })
    }
}

impl Transcriber for WhisperTranscriber {
    fn transcribe(&mut self, audio: &[f32]) -> Result<String, String> {
        let mut params = FullParams::new(SamplingStrategy::Greedy { best_of: 1 });
        params.set_language(Some("fr"));
        params.set_n_threads(self.threads);
        params.set_translate(false);
        params.set_no_context(true);
        params.set_suppress_blank(true);
        params.set_print_progress(false);
        params.set_print_realtime(false);
        params.set_print_special(false);
        params.set_print_timestamps(false);
        // Oriente la transcription vers l'orthographe du nom de l'assistant.
        params.set_initial_prompt("Hey Hwei,");
        self.state.full(params, audio).map_err(|e| format!("Transcription impossible : {e}"))?;
        let mut text = String::new();
        for segment in self.state.as_iter() {
            text.push_str(&segment.to_string());
        }
        Ok(text.trim().to_string())
    }
}
