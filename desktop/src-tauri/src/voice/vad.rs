//! Détection d'activité vocale par énergie, avec un bruit de fond qui s'adapte à la pièce.
//! Whisper n'est réveillé que pour des segments où quelqu'un parle : le micro peut rester
//! à l'écoute en permanence sans faire tourner le processeur.

/// Trame de 30 ms à 16 kHz.
pub const FRAME: usize = 480;
const START_FRAMES: usize = 3; // 90 ms de parole pour démarrer un segment
const END_SILENCE_FRAMES: usize = 25; // 750 ms de silence pour le terminer
const PRE_ROLL_FRAMES: usize = 10; // 300 ms gardées avant le début détecté
const MIN_SPEECH_FRAMES: usize = 10; // segments de moins de 300 ms de parole ignorés
const MAX_FRAMES: usize = 500; // 15 s maximum par segment
const MIN_THRESHOLD: f32 = 0.006;

pub struct Vad {
    noise_floor: f32,
    buffer: Vec<f32>,
    pre_roll: std::collections::VecDeque<Vec<f32>>,
    segment: Vec<f32>,
    in_speech: bool,
    speech_run: usize,
    silence_run: usize,
    speech_frames: usize,
    frames: usize,
}

impl Default for Vad {
    fn default() -> Self {
        Self {
            noise_floor: 0.002,
            buffer: Vec::new(),
            pre_roll: std::collections::VecDeque::new(),
            segment: Vec::new(),
            in_speech: false,
            speech_run: 0,
            silence_run: 0,
            speech_frames: 0,
            frames: 0,
        }
    }
}

fn rms(frame: &[f32]) -> f32 {
    (frame.iter().map(|s| s * s).sum::<f32>() / frame.len() as f32).sqrt()
}

impl Vad {
    /// Ajoute du son (16 kHz mono) et renvoie les segments de parole terminés.
    pub fn push(&mut self, samples: &[f32]) -> Vec<Vec<f32>> {
        self.buffer.extend_from_slice(samples);
        let mut segments = Vec::new();
        while self.buffer.len() >= FRAME {
            let frame: Vec<f32> = self.buffer.drain(..FRAME).collect();
            if let Some(segment) = self.frame(frame) {
                segments.push(segment);
            }
        }
        segments
    }

    fn threshold(&self) -> f32 {
        (self.noise_floor * 3.0).max(MIN_THRESHOLD)
    }

    fn frame(&mut self, frame: Vec<f32>) -> Option<Vec<f32>> {
        let energy = rms(&frame);
        let speech = energy > self.threshold();
        // Le bruit de fond suit vite le niveau des trames silencieuses, et très lentement celui des autres
        // (moitié du chemin en 40 s environ) : sans cela, un bruit qui s'installe au-dessus du seuil serait
        // pris pour une parole sans fin. Une phrase, bien plus courte, ne relève presque pas le seuil.
        let rate = if speech { 0.0005 } else { 0.05 };
        self.noise_floor += (energy - self.noise_floor) * rate;

        if !self.in_speech {
            self.speech_run = if speech { self.speech_run + 1 } else { 0 };
            self.pre_roll.push_back(frame);
            if self.pre_roll.len() > PRE_ROLL_FRAMES {
                self.pre_roll.pop_front();
            }
            if self.speech_run >= START_FRAMES {
                self.in_speech = true;
                self.segment = self.pre_roll.drain(..).flatten().collect();
                self.frames = self.segment.len() / FRAME;
                self.speech_frames = self.speech_run;
                self.silence_run = 0;
            }
            return None;
        }

        self.segment.extend_from_slice(&frame);
        self.frames += 1;
        if speech {
            self.speech_frames += 1;
            self.silence_run = 0;
        } else {
            self.silence_run += 1;
        }
        if self.silence_run >= END_SILENCE_FRAMES || self.frames >= MAX_FRAMES {
            return self.finish();
        }
        None
    }

    fn finish(&mut self) -> Option<Vec<f32>> {
        self.in_speech = false;
        self.speech_run = 0;
        self.silence_run = 0;
        let segment = std::mem::take(&mut self.segment);
        let long_enough = self.speech_frames >= MIN_SPEECH_FRAMES;
        self.speech_frames = 0;
        self.frames = 0;
        long_enough.then_some(segment)
    }

    /// Oublie tout segment en cours (ex. pendant que Hwei parle lui-même).
    pub fn reset(&mut self) {
        let floor = self.noise_floor;
        *self = Self::default();
        self.noise_floor = floor;
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn tone(frames: usize, amplitude: f32) -> Vec<f32> {
        (0..frames * FRAME).map(|i| amplitude * ((i as f32) * 0.3).sin()).collect()
    }

    #[test]
    fn le_silence_ne_produit_aucun_segment() {
        let mut vad = Vad::default();
        assert!(vad.push(&tone(200, 0.001)).is_empty());
    }

    #[test]
    fn une_phrase_suivie_de_silence_donne_un_segment_avec_le_debut() {
        let mut vad = Vad::default();
        vad.push(&tone(30, 0.001));
        assert!(vad.push(&tone(40, 0.2)).is_empty(), "le segment n'est pas fini tant qu'on parle");

        let segments = vad.push(&tone(30, 0.001));

        assert_eq!(segments.len(), 1);
        // pré-enregistrement + parole + silence de fin
        assert!(segments[0].len() >= 40 * FRAME);
    }

    #[test]
    fn un_bruit_bref_est_ignore() {
        let mut vad = Vad::default();
        vad.push(&tone(30, 0.001));
        vad.push(&tone(4, 0.3)); // claquement de 120 ms
        assert!(vad.push(&tone(40, 0.001)).is_empty());
    }

    #[test]
    fn un_segment_trop_long_est_coupe() {
        let mut vad = Vad::default();
        let segments = vad.push(&tone(MAX_FRAMES + 20, 0.2));
        assert_eq!(segments.len(), 1);
    }

    #[test]
    fn le_seuil_s_adapte_a_un_bruit_de_fond_constant() {
        let mut vad = Vad::default();
        // Ventilateur : bruit continu modéré, jamais pris pour de la parole une fois le seuil adapté.
        vad.push(&tone(300, 0.005));
        assert!(vad.push(&tone(300, 0.005)).is_empty());
    }

    #[test]
    fn un_bruit_continu_au_dessus_du_seuil_finit_par_etre_ignore() {
        let mut vad = Vad::default();
        // Bruit qui s'installe au-dessus du seuil (ventilateur qui accélère, musique) : pris pour de la parole
        // au début, il ne doit pas réveiller Whisper toutes les 15 s pour toujours.
        vad.push(&tone(1000, 0.03));
        assert!(vad.push(&tone(2000, 0.03)).is_empty());
    }
}
