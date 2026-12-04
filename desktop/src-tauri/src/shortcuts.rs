//! Enregistrement des raccourcis globaux, séparé de Tauri pour pouvoir être testé.
//!
//! L'appli ne réagit qu'aux raccourcis qu'elle a notés comme enregistrés : un raccourci pris au système
//! sans être noté serait volé aux autres applis sans rien faire. En cas d'échec, rien ne reste donc pris.

/// Ce que l'appli demande au système (le gestionnaire de tauri-plugin-global-shortcut dans l'appli).
pub trait Registry<S: Copy> {
    fn unregister_all(&self) -> Result<(), String>;
    fn register(&self, shortcut: S) -> Result<(), String>;
    fn unregister(&self, shortcut: S) -> Result<(), String>;
}

/// Enregistre le raccourci principal puis, s'il y en a un, celui pour parler. Chaque raccourci est donné
/// avec son texte (pour le message d'erreur). Si le second échoue, le premier est retiré aussi.
pub fn register<S: Copy>(
    registry: &impl Registry<S>,
    main: (S, &str),
    push_to_talk: Option<(S, &str)>,
) -> Result<(Option<S>, Option<S>), String> {
    registry.unregister_all()?;
    registry
        .register(main.0)
        .map_err(|e| format!("Raccourci « {} » indisponible (déjà utilisé par une autre appli ?) : {e}", main.1))?;
    if let Some((shortcut, text)) = push_to_talk {
        if let Err(e) = registry.register(shortcut) {
            let _ = registry.unregister(main.0);
            return Err(format!("Raccourci « {text} » indisponible : {e}"));
        }
    }
    Ok((Some(main.0), push_to_talk.map(|(shortcut, _)| shortcut)))
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::cell::RefCell;

    /// Faux système : garde les raccourcis pris et refuse ceux déjà utilisés par « une autre appli ».
    struct Fake {
        taken: RefCell<Vec<u32>>,
        busy: Vec<u32>,
    }

    impl Fake {
        fn new(busy: &[u32]) -> Self {
            Self { taken: RefCell::new(vec![99]), busy: busy.to_vec() }
        }
    }

    impl Registry<u32> for Fake {
        fn unregister_all(&self) -> Result<(), String> {
            self.taken.borrow_mut().clear();
            Ok(())
        }

        fn register(&self, shortcut: u32) -> Result<(), String> {
            if self.busy.contains(&shortcut) {
                return Err("déjà pris".into());
            }
            self.taken.borrow_mut().push(shortcut);
            Ok(())
        }

        fn unregister(&self, shortcut: u32) -> Result<(), String> {
            self.taken.borrow_mut().retain(|s| *s != shortcut);
            Ok(())
        }
    }

    #[test]
    fn les_deux_raccourcis_sont_enregistres_a_la_place_des_anciens() {
        let fake = Fake::new(&[]);

        assert_eq!(register(&fake, (1, "Alt+Space"), Some((2, "Alt+H"))), Ok((Some(1), Some(2))));
        assert_eq!(*fake.taken.borrow(), vec![1, 2]);
    }

    #[test]
    fn si_le_raccourci_pour_parler_est_pris_aucun_raccourci_ne_reste_enregistre() {
        let fake = Fake::new(&[2]);

        let error = register(&fake, (1, "Alt+Space"), Some((2, "Alt+H"))).unwrap_err();

        assert!(error.contains("Alt+H"), "{error}");
        assert!(fake.taken.borrow().is_empty(), "le raccourci principal reste pris : {:?}", fake.taken.borrow());
    }

    #[test]
    fn un_raccourci_principal_pris_est_signale() {
        let fake = Fake::new(&[1]);

        assert!(register(&fake, (1, "Alt+Space"), None).unwrap_err().contains("Alt+Space"));
        assert!(fake.taken.borrow().is_empty());
    }
}
