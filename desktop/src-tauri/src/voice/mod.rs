//! Voix (V2) : mot d'activation « Hey Hwei » et appui pour parler, transcription locale par Whisper.
//!
//! Tout tourne sur un thread dédié qui possède le micro et le modèle. Le reste de l'appli lui
//! envoie des commandes par canal ; il répond par des [`VoiceEvent`] transmis à l'interface.

mod audio;
mod engine;
pub mod listener;
pub mod model;
mod resample;
mod vad;
pub mod wake;

use listener::{Listener, Mode, VoiceEvent};
use std::path::PathBuf;
use std::sync::mpsc::{self, Receiver, RecvTimeoutError, Sender};
use std::thread::JoinHandle;
use std::time::{Duration, Instant};

enum Command {
    Configure { mode: Mode, model: PathBuf },
    PushToTalk(bool),
    Mute(bool),
    Shutdown,
}

/// Point d'entrée utilisé par l'appli. Arrête proprement le thread vocal à sa destruction.
pub struct Voice {
    commands: Sender<Command>,
    thread: Option<JoinHandle<()>>,
}

impl Voice {
    pub fn start(on_event: impl Fn(VoiceEvent) + Send + 'static) -> Self {
        let (commands, receiver) = mpsc::channel();
        let thread = std::thread::Builder::new()
            .name("hwei-voice".into())
            .spawn(move || run(receiver, on_event))
            .expect("création du thread vocal");
        Self { commands, thread: Some(thread) }
    }

    pub fn configure(&self, mode: Mode, model: PathBuf) {
        let _ = self.commands.send(Command::Configure { mode, model });
    }

    pub fn push_to_talk(&self, pressed: bool) {
        let _ = self.commands.send(Command::PushToTalk(pressed));
    }

    /// Coupe l'écoute pendant que Hwei parle, pour qu'il ne s'entende pas lui-même.
    pub fn mute(&self, muted: bool) {
        let _ = self.commands.send(Command::Mute(muted));
    }
}

impl Drop for Voice {
    fn drop(&mut self) {
        let _ = self.commands.send(Command::Shutdown);
        if let Some(thread) = self.thread.take() {
            let _ = thread.join();
        }
    }
}

struct Active {
    listener: Listener<engine::WhisperTranscriber>,
    audio: Receiver<Vec<f32>>,
    // Le micro reste ouvert tant que ce flux existe.
    _stream: cpal::Stream,
}

fn run(commands: Receiver<Command>, on_event: impl Fn(VoiceEvent)) {
    let mut active: Option<Active> = None;
    let mut muted = false;
    loop {
        // Les commandes sont prioritaires ; entre deux, on traite le son capté.
        let command = if active.is_some() {
            match commands.recv_timeout(Duration::from_millis(30)) {
                Ok(command) => Some(command),
                Err(RecvTimeoutError::Timeout) => None,
                Err(RecvTimeoutError::Disconnected) => return,
            }
        } else {
            match commands.recv() {
                Ok(command) => Some(command),
                Err(_) => return,
            }
        };

        match command {
            Some(Command::Shutdown) => return,
            Some(Command::Configure { mode, model }) => {
                active = None; // libère le micro et le modèle avant d'en ouvrir d'autres
                if mode != Mode::Off {
                    match activate(mode, &model) {
                        Ok(mut started) => {
                            started.listener.set_muted(muted);
                            active = Some(started);
                        }
                        Err(error) => on_event(VoiceEvent::Error(error)),
                    }
                }
            }
            Some(Command::PushToTalk(pressed)) => {
                if let Some(a) = active.as_mut() {
                    if pressed {
                        a.listener.start_push_to_talk();
                    } else {
                        drain(a, &on_event);
                        a.listener.stop_push_to_talk().into_iter().for_each(&on_event);
                    }
                }
            }
            Some(Command::Mute(value)) => {
                muted = value;
                if let Some(a) = active.as_mut() {
                    a.listener.set_muted(value);
                }
            }
            None => {}
        }

        if let Some(a) = active.as_mut() {
            drain(a, &on_event);
        }
    }
}

fn drain(active: &mut Active, on_event: &impl Fn(VoiceEvent)) {
    while let Ok(samples) = active.audio.try_recv() {
        for event in active.listener.on_audio(&samples, Instant::now()) {
            on_event(event);
        }
    }
}

fn activate(mode: Mode, model: &std::path::Path) -> Result<Active, String> {
    if !model.exists() {
        return Err("Le modèle vocal n'est pas installé : télécharge-le dans les réglages.".into());
    }
    let transcriber = engine::WhisperTranscriber::load(model)?;
    let (sink, audio) = mpsc::channel();
    let stream = audio::open_microphone(sink)?;
    Ok(Active { listener: Listener::new(transcriber, mode), audio, _stream: stream })
}
