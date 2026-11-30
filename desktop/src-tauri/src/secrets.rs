//! Jeton d'API du backend, rangé dans le gestionnaire d'identifiants du système
//! (Gestionnaire d'identifiants Windows) plutôt qu'en clair dans un fichier.

const SERVICE: &str = "dev.hwei.desktop";
const ACCOUNT: &str = "api-token";

fn entry() -> Result<keyring::Entry, String> {
    keyring::Entry::new(SERVICE, ACCOUNT).map_err(|e| format!("Coffre d'identifiants indisponible : {e}"))
}

pub fn get_token() -> Result<Option<String>, String> {
    read(&entry()?)
}

pub fn set_token(token: &str) -> Result<(), String> {
    store(&entry()?, token)
}

/// Lecture séparée de l'entrée du coffre, pour pouvoir la tester avec le coffre factice de `keyring`.
fn read(entry: &keyring::Entry) -> Result<Option<String>, String> {
    match entry.get_password() {
        Ok(token) => Ok(Some(token)),
        Err(keyring::Error::NoEntry) => Ok(None),
        Err(e) => Err(format!("Lecture du jeton impossible : {e}")),
    }
}

fn store(entry: &keyring::Entry, token: &str) -> Result<(), String> {
    let token = token.trim();
    if token.len() < 32 {
        return Err("Le jeton doit faire au moins 32 caractères (valeur de HWEI_API_TOKEN)".into());
    }
    entry
        .set_password(token)
        .map_err(|e| format!("Enregistrement du jeton impossible : {e}"))
}

#[cfg(test)]
mod tests {
    use super::*;
    use keyring::mock::{self, MockCredential};

    /// Entrée du coffre factice : rien n'est écrit dans le vrai Gestionnaire d'identifiants.
    fn fake_entry() -> keyring::Entry {
        let builder = mock::default_credential_builder();
        keyring::Entry::new_with_credential(builder.build(None, SERVICE, ACCOUNT).unwrap())
    }

    const TOKEN: &str = "jeton-factice-de-test-0123456789abcdef";

    #[test]
    fn sans_jeton_enregistre_la_lecture_rend_none() {
        assert_eq!(read(&fake_entry()).unwrap(), None);
    }

    #[test]
    fn le_jeton_est_enregistre_sans_les_espaces_autour() {
        let entry = fake_entry();

        store(&entry, &format!("  {TOKEN}\n")).unwrap();

        assert_eq!(read(&entry).unwrap().as_deref(), Some(TOKEN));
    }

    #[test]
    fn un_jeton_trop_court_est_refuse_sans_rien_ecrire() {
        let entry = fake_entry();

        let error = store(&entry, "   court   ").unwrap_err();

        assert!(error.contains("32 caractères"), "{error}");
        assert_eq!(read(&entry).unwrap(), None);
    }

    #[test]
    fn une_panne_du_coffre_donne_une_erreur_lisible_sans_le_jeton() {
        let entry = fake_entry();
        store(&entry, TOKEN).unwrap();
        let credential: &MockCredential = entry.get_credential().downcast_ref().unwrap();
        credential.set_error(keyring::Error::PlatformFailure("coffre verrouillé".into()));

        let error = read(&entry).unwrap_err();

        assert!(error.starts_with("Lecture du jeton impossible"), "{error}");
        assert!(!error.contains(TOKEN));
    }
}
