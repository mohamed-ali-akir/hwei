//! Jeton d'API du backend, rangé dans le gestionnaire d'identifiants du système
//! (Gestionnaire d'identifiants Windows) plutôt qu'en clair dans un fichier.

const SERVICE: &str = "dev.hwei.desktop";
const ACCOUNT: &str = "api-token";

fn entry() -> Result<keyring::Entry, String> {
    keyring::Entry::new(SERVICE, ACCOUNT).map_err(|e| format!("Coffre d'identifiants indisponible : {e}"))
}

pub fn get_token() -> Result<Option<String>, String> {
    match entry()?.get_password() {
        Ok(token) => Ok(Some(token)),
        Err(keyring::Error::NoEntry) => Ok(None),
        Err(e) => Err(format!("Lecture du jeton impossible : {e}")),
    }
}

pub fn set_token(token: &str) -> Result<(), String> {
    let token = token.trim();
    if token.len() < 32 {
        return Err("Le jeton doit faire au moins 32 caractères (valeur de HWEI_API_TOKEN)".into());
    }
    entry()?
        .set_password(token)
        .map_err(|e| format!("Enregistrement du jeton impossible : {e}"))
}
