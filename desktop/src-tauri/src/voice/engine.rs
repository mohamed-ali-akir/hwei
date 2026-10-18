//! Transcription locale avec whisper.cpp : aucun son ne quitte le PC.

use super::listener::Transcriber;
use std::path::Path;
use whisper_rs::{FullParams, SamplingStrategy, WhisperContext, WhisperContextParameters, WhisperState};

/// Vocabulaire donné à Whisper pour l'orthographe du nom. Ce n'est PAS « Hey Hwei, » : le prompt est lu
/// comme le texte qui précède, et Whisper sauterait alors le mot d'activation réellement prononcé.
const PROMPT: &str = "Conversation en français avec Hwei, un assistant personnel.";

pub struct WhisperTranscriber {
    // Le contexte doit vivre aussi longtemps que l'état qui en dépend.
    _context: WhisperContext,
    state: WhisperState,
    threads: i32,
    prompt: Option<String>,
}

impl WhisperTranscriber {
    pub fn load(model: &Path) -> Result<Self, String> {
        let path = model.to_str().ok_or("Chemin du modèle invalide")?;
        let context = WhisperContext::new_with_params(path, WhisperContextParameters::default())
            .map_err(|e| format!("Modèle vocal illisible : {e}"))?;
        let state = context.create_state().map_err(|e| format!("Initialisation de Whisper impossible : {e}"))?;
        let threads = std::thread::available_parallelism().map(|n| n.get().min(8)).unwrap_or(2) as i32;
        Ok(Self { _context: context, state, threads, prompt: Some(PROMPT.to_string()) })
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
        if let Some(prompt) = &self.prompt {
            params.set_initial_prompt(prompt);
        }
        // Whisper encode toujours 30 s (1 500 trames) ; pour une commande de quelques secondes,
        // on limite l'encodeur à la durée réelle (+ marge) : plusieurs fois plus rapide.
        params.set_audio_ctx(audio_context(audio.len()));
        self.state.full(params, audio).map_err(|e| format!("Transcription impossible : {e}"))?;
        let mut text = String::new();
        for segment in self.state.as_iter() {
            text.push_str(&segment.to_string());
        }
        Ok(text.trim().to_string())
    }
}

/// 50 trames d'encodeur par seconde de son, avec une marge, entre 256 et 1 500 (30 s).
fn audio_context(samples: usize) -> i32 {
    let seconds = samples as f64 / 16_000.0;
    ((seconds * 50.0).ceil() as i32 + 64).clamp(256, 1500)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::voice::listener::{Listener, Mode, VoiceEvent};
    use std::time::Instant;

    /// Lit un WAV PCM 16 bits mono à 16 kHz (en parcourant les blocs, pas seulement l'en-tête standard).
    fn read_wav(path: &str) -> Vec<f32> {
        let bytes = std::fs::read(path).expect("WAV de test");
        let mut offset = 12;
        while offset + 8 <= bytes.len() {
            let id = &bytes[offset..offset + 4];
            let size = u32::from_le_bytes(bytes[offset + 4..offset + 8].try_into().unwrap()) as usize;
            if id == b"data" {
                return bytes[offset + 8..offset + 8 + size]
                    .chunks_exact(2)
                    .map(|b| f32::from(i16::from_le_bytes([b[0], b[1]])) / 32768.0)
                    .collect();
            }
            offset += 8 + size + (size % 2);
        }
        panic!("pas de bloc data dans le WAV");
    }

    fn with_silence(audio: Vec<f32>) -> Vec<f32> {
        let mut stream = vec![0.0f32; 16_000];
        stream.extend(audio);
        stream.extend(vec![0.0f32; 16_000]);
        stream
    }

    /// Essai réel sur des enregistrements :
    /// `HWEI_TEST_MODEL=…/ggml-base-q5_1.bin HWEI_TEST_AUDIO=…/dossier cargo test --release -- --ignored`
    /// Le dossier contient neutre.wav, en-hey-way.wav, commande.wav et question.wav.
    #[test]
    #[ignore = "nécessite un modèle Whisper et des enregistrements"]
    fn scenario_reel_du_mot_d_activation() {
        let model = std::env::var("HWEI_TEST_MODEL").expect("HWEI_TEST_MODEL");
        let dir = std::env::var("HWEI_TEST_AUDIO").expect("HWEI_TEST_AUDIO");
        let raw = |name: &str| read_wav(&format!("{dir}/{name}"));
        // Mot d'activation prononcé « à l'anglaise » (hey ouéï), comme on le dira en vrai.
        let wav = |name: &str| match name {
            "wake" => with_silence(raw("en-hey-way.wav")),
            "wake+question" => {
                let mut audio = raw("en-hey-way.wav");
                audio.extend(vec![0.0f32; 3_200]); // 200 ms de pause, même phrase
                audio.extend(raw("question.wav"));
                with_silence(audio)
            }
            other => with_silence(raw(other)),
        };
        struct Logged(WhisperTranscriber);
        impl Transcriber for Logged {
            fn transcribe(&mut self, audio: &[f32]) -> Result<String, String> {
                let text = self.0.transcribe(audio);
                eprintln!("  transcription : {text:?}");
                text
            }
        }
        let transcriber = Logged(WhisperTranscriber::load(Path::new(&model)).unwrap());
        let mut listener = Listener::new(transcriber, Mode::WakeWord);
        let now = Instant::now();

        let mut step = |name: &str, offset: u64| {
            let started = Instant::now();
            let events = listener.on_audio(&wav(name), now + std::time::Duration::from_secs(offset));
            eprintln!("{name} -> {events:?} en {:?}", started.elapsed());
            events
        };

        assert!(step("neutre.wav", 0).is_empty(), "une conversation ordinaire ne doit rien déclencher");
        assert_eq!(step("wake", 10), vec![VoiceEvent::Listening]);
        let command = step("commande.wav", 12);
        assert!(matches!(&command[..], [VoiceEvent::Command(c)] if c.to_lowercase().contains("tâche")), "{command:?}");
        // Selon la longueur de la pause, la commande arrive dans le même segment ou juste après : les deux sont corrects.
        let direct = step("wake+question", 30);
        assert!(
            matches!(direct.last(), Some(VoiceEvent::Command(c)) if c.to_lowercase().contains("demain") && c.matches("demain").count() == 1),
            "{direct:?}"
        );
    }
}
