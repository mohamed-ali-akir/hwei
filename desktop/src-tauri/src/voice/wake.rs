//! Reconnaissance du mot d'activation « Hey Hwei » dans un texte transcrit par Whisper.
//!
//! « Hwei » n'est pas un mot français : Whisper l'écrit de plusieurs façons (« Hey way », « Et houé »…).
//! On normalise le texte puis on cherche une salutation suivie d'une variante connue du nom.
//! Exiger la salutation évite les faux déclenchements sur des mots courants comme « oui » ou « way ».

const GREETINGS: &[&str] = &["hey", "he", "hei", "eh", "e", "et", "hay", "ok", "okay", "salut", "dis"];
const NAMES: &[&str] = &[
    "hwei", "hwey", "hway", "huey", "hoey", "way", "wei", "wey", "whey", "ouai", "oue", "houe", "houee", "ouei",
    "oway", "hue",
];

/// Minuscules, sans accents ni ponctuation, espaces simples.
pub fn normalize(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    for c in text.chars().flat_map(char::to_lowercase) {
        let base = match c {
            'à' | 'â' | 'ä' => 'a',
            'é' | 'è' | 'ê' | 'ë' => 'e',
            'î' | 'ï' => 'i',
            'ô' | 'ö' => 'o',
            'ù' | 'û' | 'ü' => 'u',
            'ç' => 'c',
            c if c.is_alphanumeric() => c,
            _ => ' ',
        };
        out.push(base);
    }
    out.split_whitespace().collect::<Vec<_>>().join(" ")
}

/// Résultat de la recherche du mot d'activation.
#[derive(Debug, PartialEq, Eq)]
pub enum Wake {
    /// Pas de mot d'activation.
    None,
    /// Mot d'activation seul : la commande viendra dans le segment suivant.
    Alone,
    /// Mot d'activation suivi d'une commande dans la même phrase.
    WithCommand(String),
}

pub fn detect(text: &str) -> Wake {
    let normalized = normalize(text);
    let words: Vec<&str> = normalized.split(' ').filter(|w| !w.is_empty()).collect();
    // Le mot d'activation doit être au début (on tolère un mot parasite avant, ex. « Euh, hey Hwei »).
    for start in 0..words.len().min(2) {
        let rest = &words[start..];
        let name_at = if rest.first().is_some_and(|w| *w == "hwei" || *w == "hwey") {
            Some(0)
        } else if rest.len() >= 2 && GREETINGS.contains(&rest[0]) && NAMES.contains(&rest[1]) {
            Some(1)
        } else {
            None
        };
        if let Some(index) = name_at {
            let command = rest[index + 1..].join(" ");
            return if command.is_empty() { Wake::Alone } else { Wake::WithCommand(original_tail(text, index + start + 1)) };
        }
    }
    Wake::None
}

/// Garde la commande telle que Whisper l'a écrite (accents, majuscules), après les `skip` premiers mots.
fn original_tail(text: &str, skip: usize) -> String {
    let mut words = text.split_whitespace();
    let mut skipped = 0;
    let mut remaining = String::new();
    for word in words.by_ref() {
        if normalize(word).is_empty() {
            continue; // ponctuation isolée
        }
        skipped += 1;
        if skipped == skip {
            break;
        }
    }
    for word in words {
        if !remaining.is_empty() {
            remaining.push(' ');
        }
        remaining.push_str(word);
    }
    remaining.trim_start_matches([',', '.', '!', '?', ' ', '-']).trim().to_string()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn les_variantes_transcrites_par_whisper_sont_reconnues() {
        for text in ["Hey Hwei !", "Hé, Hwei.", "Hey way", "Et houé ?", "Hey Wei", "hwei"] {
            assert_eq!(detect(text), Wake::Alone, "{text}");
        }
    }

    #[test]
    fn la_commande_dans_la_meme_phrase_est_extraite_intacte() {
        assert_eq!(
            detect("Hey Hwei, qu'est-ce que j'ai demain ?"),
            Wake::WithCommand("qu'est-ce que j'ai demain ?".into())
        );
        assert_eq!(detect("Euh, hey way ouvre mon projet"), Wake::WithCommand("ouvre mon projet".into()));
    }

    #[test]
    fn les_phrases_ordinaires_ne_declenchent_rien() {
        for text in [
            "Oui, c'est ça.",
            "Il faut trouver la bonne way pour le faire",
            "Je vais au cinéma ce soir",
            "On se voit lundi, hey",
            "",
        ] {
            assert_eq!(detect(text), Wake::None, "{text}");
        }
    }

    #[test]
    fn la_normalisation_retire_accents_et_ponctuation() {
        assert_eq!(normalize("  Héé, Hwei ! Çà  "), "hee hwei ca");
    }
}
