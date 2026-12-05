//! Machine à états de l'écoute, indépendante du micro et de Whisper (donc testable).
//!
//! - Mot d'activation : chaque segment de parole est transcrit ; « Hey Hwei » seul ouvre une fenêtre
//!   d'écoute de quelques secondes pour la commande, « Hey Hwei, … » donne directement la commande.
//! - Appuyer pour parler : tout ce qui est capté entre l'appui et le relâchement devient la commande.
//! - Pendant que Hwei parle, le micro est ignoré pour qu'il ne s'entende pas lui-même.

use super::resample::TARGET_RATE;
use super::vad::Vad;
use super::wake::{self, Wake};
use std::time::{Duration, Instant};

pub const AWAKE_WINDOW: Duration = Duration::from_secs(8);
const MIN_PTT_SAMPLES: usize = (TARGET_RATE as usize) * 3 / 10; // 300 ms
const MAX_PTT_SAMPLES: usize = (TARGET_RATE as usize) * 30; // 30 s

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Mode {
    Off,
    PushToTalk,
    WakeWord,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum VoiceEvent {
    /// Mot d'activation entendu : Hwei attend la commande.
    Listening,
    /// Transcription en cours (après un appui pour parler).
    Transcribing,
    /// Commande prête à envoyer à l'agent chef.
    Command(String),
    /// Rien d'exploitable n'a été compris.
    NotUnderstood,
    /// La fenêtre d'écoute s'est refermée sans commande.
    Idle,
    Error(String),
}

pub trait Transcriber {
    fn transcribe(&mut self, audio: &[f32]) -> Result<String, String>;
}

pub struct Listener<T: Transcriber> {
    transcriber: T,
    mode: Mode,
    vad: Vad,
    awake_until: Option<Instant>,
    push_to_talk: Option<Vec<f32>>,
    muted: bool,
}

impl<T: Transcriber> Listener<T> {
    pub fn new(transcriber: T, mode: Mode) -> Self {
        Self { transcriber, mode, vad: Vad::default(), awake_until: None, push_to_talk: None, muted: false }
    }

    pub fn set_muted(&mut self, muted: bool) {
        self.muted = muted;
        self.vad.reset();
    }

    /// Ajoute du son à 16 kHz mono.
    pub fn on_audio(&mut self, samples: &[f32], now: Instant) -> Vec<VoiceEvent> {
        let mut events = Vec::new();
        if let Some(buffer) = &mut self.push_to_talk {
            if buffer.len() < MAX_PTT_SAMPLES {
                buffer.extend_from_slice(samples);
            }
            return events;
        }
        if self.awake_until.is_some_and(|until| now > until) {
            self.awake_until = None;
            events.push(VoiceEvent::Idle);
        }
        if self.muted || self.mode != Mode::WakeWord {
            return events;
        }
        for segment in self.vad.push(samples) {
            let text = match self.transcriber.transcribe(&segment) {
                Ok(text) => clean_transcript(&text),
                Err(error) => {
                    events.push(VoiceEvent::Error(error));
                    continue;
                }
            };
            if text.is_empty() {
                continue;
            }
            match wake::detect(&text) {
                Wake::WithCommand(command) => {
                    self.awake_until = None;
                    events.push(VoiceEvent::Command(command));
                }
                Wake::Alone => {
                    self.awake_until = Some(now + AWAKE_WINDOW);
                    events.push(VoiceEvent::Listening);
                }
                Wake::None if self.awake_until.is_some() => {
                    self.awake_until = None;
                    events.push(VoiceEvent::Command(text));
                }
                Wake::None => {}
            }
        }
        events
    }

    /// Début de l'appui. Un second appui sans relâchement (répétition de la touche) garde l'enregistrement en cours.
    pub fn start_push_to_talk(&mut self) {
        if self.mode != Mode::Off && self.push_to_talk.is_none() {
            self.push_to_talk = Some(Vec::with_capacity(TARGET_RATE as usize * 5));
        }
    }

    /// Fin de l'appui. `emit` reçoit « transcription en cours » avant le travail de Whisper, qui peut durer
    /// plusieurs secondes, puis le résultat.
    pub fn stop_push_to_talk(&mut self, mut emit: impl FnMut(VoiceEvent)) {
        let Some(audio) = self.push_to_talk.take() else {
            return;
        };
        self.vad.reset();
        if audio.len() < MIN_PTT_SAMPLES {
            emit(VoiceEvent::NotUnderstood);
            return;
        }
        emit(VoiceEvent::Transcribing);
        match self.transcriber.transcribe(&audio) {
            Ok(text) => {
                let text = clean_transcript(&text);
                // Dire « Hey Hwei » par habitude en appuyant sur le raccourci ne doit pas gêner.
                let command = match wake::detect(&text) {
                    Wake::WithCommand(command) => command,
                    Wake::Alone => String::new(),
                    Wake::None => text,
                };
                emit(if command.is_empty() { VoiceEvent::NotUnderstood } else { VoiceEvent::Command(command) });
            }
            Err(error) => emit(VoiceEvent::Error(error)),
        }
    }
}

/// Phrases que Whisper « entend » parfois dans le silence ou la musique (sous-titres de vidéos).
const HALLUCINATIONS: &[&str] = &[
    "sous titres realises par la communaute d amara org",
    "sous titrage st 501",
    "sous titrage societe radio canada",
    "merci d avoir regarde cette video",
    "merci d avoir regarde",
    "abonnez vous",
    "merci",
];

/// Retire les annotations (« [Musique] », « (rires) ») et les hallucinations connues.
pub fn clean_transcript(text: &str) -> String {
    let mut out = String::new();
    let mut depth = 0i32;
    for c in text.chars() {
        match c {
            '[' | '(' => depth += 1,
            ']' | ')' => depth = (depth - 1).max(0),
            _ if depth == 0 => out.push(c),
            _ => {}
        }
    }
    let trimmed = collapse_repetitions(&out.split_whitespace().collect::<Vec<_>>().join(" "));
    let normalized = wake::normalize(&trimmed);
    if normalized.is_empty() || HALLUCINATIONS.contains(&normalized.as_str()) {
        return String::new();
    }
    trimmed
}

/// Whisper répète parfois la même phrase sur un audio court : on ne garde qu'un exemplaire.
fn collapse_repetitions(text: &str) -> String {
    let mut sentences: Vec<&str> = Vec::new();
    let mut start = 0;
    for (index, c) in text.char_indices() {
        if matches!(c, '.' | '?' | '!') {
            let end = index + c.len_utf8();
            sentences.push(text[start..end].trim());
            start = end;
        }
    }
    if start < text.len() && !text[start..].trim().is_empty() {
        sentences.push(text[start..].trim());
    }
    let mut kept: Vec<&str> = Vec::new();
    for sentence in sentences {
        if kept.last().is_none_or(|last| wake::normalize(last) != wake::normalize(sentence)) {
            kept.push(sentence);
        }
    }
    kept.join(" ")
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::voice::vad::FRAME;
    use std::cell::RefCell;
    use std::collections::VecDeque;
    use std::rc::Rc;

    struct Scripted(VecDeque<&'static str>);

    impl Transcriber for Scripted {
        fn transcribe(&mut self, _audio: &[f32]) -> Result<String, String> {
            Ok(self.0.pop_front().unwrap_or("").to_string())
        }
    }

    fn listener(lines: &[&'static str], mode: Mode) -> Listener<Scripted> {
        Listener::new(Scripted(lines.iter().copied().collect()), mode)
    }

    fn stop<T: Transcriber>(l: &mut Listener<T>) -> Vec<VoiceEvent> {
        let mut events = Vec::new();
        l.stop_push_to_talk(|event| events.push(event));
        events
    }

    fn speech() -> Vec<f32> {
        let mut audio: Vec<f32> = vec![0.001; 20 * FRAME];
        audio.extend((0..40 * FRAME).map(|i| 0.2 * ((i as f32) * 0.3).sin()));
        audio.extend(vec![0.001; 30 * FRAME]);
        audio
    }

    #[test]
    fn mot_d_activation_avec_commande_dans_la_meme_phrase() {
        let mut l = listener(&["Hey Hwei, quelle heure est-il ?"], Mode::WakeWord);

        let events = l.on_audio(&speech(), Instant::now());

        assert_eq!(events, vec![VoiceEvent::Command("quelle heure est-il ?".into())]);
    }

    #[test]
    fn mot_d_activation_seul_puis_commande() {
        let mut l = listener(&["Hey Hwei.", "Ajoute une tâche pour demain."], Mode::WakeWord);
        let now = Instant::now();

        assert_eq!(l.on_audio(&speech(), now), vec![VoiceEvent::Listening]);
        assert_eq!(
            l.on_audio(&speech(), now + Duration::from_secs(2)),
            vec![VoiceEvent::Command("Ajoute une tâche pour demain.".into())]
        );
    }

    #[test]
    fn la_fenetre_d_ecoute_se_referme_toute_seule() {
        let mut l = listener(&["Hey Hwei", "Une conversation qui ne lui est pas adressée"], Mode::WakeWord);
        let now = Instant::now();
        l.on_audio(&speech(), now);

        let events = l.on_audio(&speech(), now + AWAKE_WINDOW + Duration::from_secs(1));

        assert_eq!(events, vec![VoiceEvent::Idle]);
    }

    #[test]
    fn les_conversations_ordinaires_sont_ignorees() {
        let mut l = listener(&["On mange quoi ce soir ?"], Mode::WakeWord);

        assert!(l.on_audio(&speech(), Instant::now()).is_empty());
    }

    #[test]
    fn rien_n_est_ecoute_pendant_que_hwei_parle() {
        let mut l = listener(&["Hey Hwei, répète"], Mode::WakeWord);
        l.set_muted(true);

        assert!(l.on_audio(&speech(), Instant::now()).is_empty());
    }

    #[test]
    fn appuyer_pour_parler_transcrit_tout_l_enregistrement() {
        let mut l = listener(&["Ouvre mon projet StagePilot"], Mode::PushToTalk);
        l.start_push_to_talk();
        l.on_audio(&speech(), Instant::now());

        assert_eq!(
            stop(&mut l),
            vec![VoiceEvent::Transcribing, VoiceEvent::Command("Ouvre mon projet StagePilot".into())]
        );
    }

    #[test]
    fn appui_trop_court_ou_mot_d_activation_seul_n_envoie_rien() {
        let mut l = listener(&["Hey Hwei"], Mode::PushToTalk);
        l.start_push_to_talk();
        l.on_audio(&[0.1; 100], Instant::now());
        assert_eq!(stop(&mut l), vec![VoiceEvent::NotUnderstood]);

        l.start_push_to_talk();
        l.on_audio(&speech(), Instant::now());
        assert_eq!(stop(&mut l), vec![VoiceEvent::Transcribing, VoiceEvent::NotUnderstood]);
    }

    /// Vérifie, au moment où Whisper est appelé, que l'interface a déjà été prévenue.
    struct Witness(Rc<RefCell<Vec<VoiceEvent>>>);

    impl Transcriber for Witness {
        fn transcribe(&mut self, _audio: &[f32]) -> Result<String, String> {
            assert_eq!(*self.0.borrow(), vec![VoiceEvent::Transcribing], "annoncée avant le travail de Whisper");
            Ok("Ouvre mon projet".into())
        }
    }

    #[test]
    fn la_transcription_est_annoncee_avant_que_whisper_ne_travaille() {
        let emitted = Rc::new(RefCell::new(Vec::new()));
        let mut l = Listener::new(Witness(Rc::clone(&emitted)), Mode::PushToTalk);
        l.start_push_to_talk();
        l.on_audio(&speech(), Instant::now());

        l.stop_push_to_talk(|event| emitted.borrow_mut().push(event));

        assert_eq!(*emitted.borrow(), vec![VoiceEvent::Transcribing, VoiceEvent::Command("Ouvre mon projet".into())]);
    }

    #[test]
    fn un_second_appui_sans_relachement_garde_ce_qui_a_ete_dit() {
        let mut l = listener(&["Ouvre mon projet StagePilot"], Mode::PushToTalk);
        l.start_push_to_talk();
        l.on_audio(&speech(), Instant::now());

        l.start_push_to_talk(); // répétition de la touche maintenue

        assert_eq!(
            stop(&mut l),
            vec![VoiceEvent::Transcribing, VoiceEvent::Command("Ouvre mon projet StagePilot".into())]
        );
    }

    #[test]
    fn le_mode_push_to_talk_n_ecoute_pas_en_continu() {
        let mut l = listener(&["Hey Hwei, test"], Mode::PushToTalk);

        assert!(l.on_audio(&speech(), Instant::now()).is_empty());
    }

    #[test]
    fn les_annotations_et_hallucinations_sont_retirees() {
        assert_eq!(clean_transcript("[Musique] Hey Hwei (rires)"), "Hey Hwei");
        assert_eq!(clean_transcript("Sous-titres réalisés par la communauté d'Amara.org"), "");
        assert_eq!(clean_transcript(" Merci. "), "");
        assert_eq!(clean_transcript("Merci pour le résumé"), "Merci pour le résumé");
        assert_eq!(clean_transcript("Qu'est-ce que j'ai demain ? Qu'est-ce que j'ai demain ?"), "Qu'est-ce que j'ai demain ?");
        assert_eq!(clean_transcript("Oui. Non. Oui."), "Oui. Non. Oui.");
    }
}
