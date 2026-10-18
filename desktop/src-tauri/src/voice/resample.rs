//! Conversion du son du micro (souvent 44,1 ou 48 kHz, parfois stéréo) vers le format attendu
//! par Whisper : mono, 16 kHz, f32.

pub const TARGET_RATE: u32 = 16_000;

/// Mélange les canaux entrelacés en mono.
pub fn to_mono(samples: &[f32], channels: usize) -> Vec<f32> {
    if channels <= 1 {
        return samples.to_vec();
    }
    samples
        .chunks_exact(channels)
        .map(|frame| frame.iter().sum::<f32>() / channels as f32)
        .collect()
}

/// Rééchantillonneur incrémental par moyenne sur la fenêtre de chaque échantillon de sortie.
/// La moyenne joue le rôle de filtre passe-bas : pas de repliement gênant pour la reconnaissance vocale.
/// Fonctionne par morceaux successifs sans perte ni doublon aux frontières.
pub struct Resampler {
    step: f64,
    position: f64,
    pending: Vec<f32>,
}

impl Resampler {
    pub fn new(input_rate: u32) -> Self {
        Self { step: f64::from(input_rate) / f64::from(TARGET_RATE), position: 0.0, pending: Vec::new() }
    }

    pub fn process(&mut self, input: &[f32]) -> Vec<f32> {
        if (self.step - 1.0).abs() < f64::EPSILON {
            return input.to_vec();
        }
        self.pending.extend_from_slice(input);
        let mut output = Vec::with_capacity((self.pending.len() as f64 / self.step) as usize + 1);
        loop {
            let start = self.position;
            let end = start + self.step;
            if end.ceil() as usize > self.pending.len() {
                break;
            }
            let first = start.floor() as usize;
            let last = (end.ceil() as usize).max(first + 1);
            let window = &self.pending[first..last];
            output.push(window.iter().sum::<f32>() / window.len() as f32);
            self.position = end;
        }
        // On jette ce qui est déjà consommé pour garder un tampon de petite taille.
        let consumed = self.position.floor() as usize;
        self.pending.drain(..consumed.min(self.pending.len()));
        self.position -= consumed as f64;
        output
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn le_stereo_est_melange_en_mono() {
        assert_eq!(to_mono(&[1.0, 0.0, 0.5, 0.5], 2), vec![0.5, 0.5]);
        assert_eq!(to_mono(&[0.3, 0.4], 1), vec![0.3, 0.4]);
    }

    #[test]
    fn une_seconde_a_48_khz_donne_une_seconde_a_16_khz() {
        let mut resampler = Resampler::new(48_000);
        let out = resampler.process(&vec![0.25; 48_000]);
        assert!((out.len() as i64 - 16_000).abs() <= 1, "{}", out.len());
        assert!(out.iter().all(|s| (s - 0.25).abs() < 1e-6));
    }

    #[test]
    fn le_decoupage_en_morceaux_ne_change_pas_la_duree() {
        let mut whole = Resampler::new(44_100);
        let expected = whole.process(&vec![0.1; 44_100]).len();

        let mut chunked = Resampler::new(44_100);
        let total: usize = (0..441).map(|_| chunked.process(&[0.1; 100]).len()).sum();

        assert!((total as i64 - expected as i64).abs() <= 1, "{total} vs {expected}");
        assert!((total as i64 - 16_000).abs() <= 2);
    }

    #[test]
    fn a_16_khz_rien_ne_change() {
        let mut resampler = Resampler::new(16_000);
        assert_eq!(resampler.process(&[0.1, 0.2]), vec![0.1, 0.2]);
    }
}
