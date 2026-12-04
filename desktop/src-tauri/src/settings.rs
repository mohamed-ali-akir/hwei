//! Réglages locaux de l'appli PC, dont la liste blanche des projets et profils.
//!
//! Ils sont stockés en JSON dans le dossier de configuration de l'utilisateur et écrits
//! de façon atomique (fichier temporaire puis renommage) : une coupure ne peut pas les corrompre.

use serde::{Deserialize, Serialize};
use std::fs;
use std::io::Write;
use std::path::{Path, PathBuf};

const FILE_NAME: &str = "settings.json";
const MAX_PROJECTS: usize = 100;
const MAX_PROFILES: usize = 50;
const MAX_STEPS: usize = 20;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase", default)]
pub struct Settings {
    /// Adresse du backend Hwei.
    pub backend_url: String,
    /// Raccourci global pour afficher ou masquer Hwei, ex. `Alt+Space`.
    pub shortcut: String,
    /// Commande de l'éditeur de code, ex. `code` pour VS Code.
    pub editor_command: String,
    pub projects: Vec<Project>,
    pub profiles: Vec<Profile>,
    pub voice: VoiceSettings,
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub enum VoiceMode {
    Off,
    PushToTalk,
    WakeWord,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase", default)]
pub struct VoiceSettings {
    pub mode: VoiceMode,
    /// Raccourci à maintenir enfoncé pour parler (actif dans les deux modes vocaux).
    pub push_to_talk_shortcut: String,
    /// Identifiant du modèle Whisper (voir `voice::model::MODELS`).
    pub model: String,
    /// Lire les réponses à voix haute quand la question a été posée à l'oral.
    pub speak_replies: bool,
}

impl Default for VoiceSettings {
    fn default() -> Self {
        Self { mode: VoiceMode::Off, push_to_talk_shortcut: "Alt+H".into(), model: "base-q5_1".into(), speak_replies: true }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Project {
    pub name: String,
    pub path: String,
    #[serde(default)]
    pub description: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Profile {
    pub name: String,
    #[serde(default)]
    pub description: Option<String>,
    pub steps: Vec<Step>,
}

/// Une étape d'un profil de travail. Les programmes sont lancés sans shell :
/// les arguments ne peuvent pas être interprétés comme des commandes supplémentaires.
#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(tag = "type", rename_all = "camelCase")]
pub enum Step {
    OpenProject { project: String },
    OpenUrl { url: String },
    Run {
        program: String,
        #[serde(default)]
        args: Vec<String>,
        #[serde(default)]
        cwd: Option<String>,
    },
}

impl Default for Settings {
    fn default() -> Self {
        Self {
            backend_url: "http://127.0.0.1:8080".into(),
            shortcut: "Alt+Space".into(),
            editor_command: "code".into(),
            projects: Vec::new(),
            profiles: Vec::new(),
            voice: VoiceSettings::default(),
        }
    }
}

/// Même règle que le backend : lettres, chiffres, espace, point, tiret et tiret bas.
pub fn is_valid_name(name: &str) -> bool {
    let len = name.chars().count();
    (1..=64).contains(&len)
        && name
            .chars()
            .all(|c| c.is_alphanumeric() || matches!(c, ' ' | '.' | '_' | '-'))
        && name.trim() == name
}

pub fn is_web_url(raw: &str) -> bool {
    match url::Url::parse(raw) {
        Ok(url) => {
            matches!(url.scheme(), "http" | "https")
                && url.host().is_some()
                && url.username().is_empty()
                && url.password().is_none()
        }
        Err(_) => false,
    }
}

/// Seule page que l'interface peut faire ouvrir sans confirmation : la connexion Google, dont le backend
/// donne l'adresse (`hwei.google.authorization-url`). Toute autre adresse passe par une action confirmée.
pub fn is_google_sign_in_url(raw: &str) -> bool {
    match url::Url::parse(raw) {
        Ok(url) => {
            url.scheme() == "https"
                && url.host_str() == Some("accounts.google.com")
                && url.port().is_none()
                && url.username().is_empty()
                && url.password().is_none()
                && url.path() == "/o/oauth2/v2/auth"
                && url.fragment().is_none()
        }
        Err(_) => false,
    }
}

impl Settings {
    pub fn validate(&self) -> Result<(), String> {
        let backend = url::Url::parse(&self.backend_url).map_err(|_| "Adresse du backend invalide".to_string())?;
        if !matches!(backend.scheme(), "http" | "https") {
            // Seul http:// est accepté ensuite (backend local) : le message ne propose plus https:// (ré-audit, 04/12/2026).
            return Err("L'adresse du backend doit commencer par http:// (ex. http://127.0.0.1:8080)".into());
        }
        if !crate::approval::is_local_backend(&self.backend_url) {
            return Err("Le backend doit tourner sur ce PC : http://127.0.0.1:<port> ou http://localhost:<port>".into());
        }
        if self.shortcut.trim().is_empty() {
            return Err("Le raccourci ne peut pas être vide".into());
        }
        if self.editor_command.trim().is_empty() || self.editor_command.contains(['\\', '/', '&', '|', ';']) {
            return Err("La commande de l'éditeur doit être un simple nom de programme (ex. code)".into());
        }
        if self.voice.mode != VoiceMode::Off {
            let ptt = self.voice.push_to_talk_shortcut.trim();
            if ptt.is_empty() {
                return Err("Le raccourci pour parler ne peut pas être vide".into());
            }
            if ptt.eq_ignore_ascii_case(self.shortcut.trim()) {
                return Err("Le raccourci pour parler doit être différent de celui qui affiche Hwei".into());
            }
            if crate::voice::model::find(&self.voice.model).is_none() {
                return Err(format!("Modèle vocal inconnu : {}", self.voice.model));
            }
        }
        if self.projects.len() > MAX_PROJECTS || self.profiles.len() > MAX_PROFILES {
            return Err("Trop de projets ou de profils".into());
        }
        let mut names = std::collections::HashSet::new();
        for project in &self.projects {
            if !is_valid_name(&project.name) {
                return Err(format!("Nom de projet invalide : « {} »", project.name));
            }
            if !names.insert(project.name.to_lowercase()) {
                return Err(format!("Projet en double : « {} »", project.name));
            }
            if !Path::new(&project.path).is_absolute() {
                return Err(format!("Le chemin du projet « {} » doit être absolu", project.name));
            }
        }
        let mut profile_names = std::collections::HashSet::new();
        for profile in &self.profiles {
            if !is_valid_name(&profile.name) {
                return Err(format!("Nom de profil invalide : « {} »", profile.name));
            }
            if !profile_names.insert(profile.name.to_lowercase()) {
                return Err(format!("Profil en double : « {} »", profile.name));
            }
            if profile.steps.is_empty() || profile.steps.len() > MAX_STEPS {
                return Err(format!("Le profil « {} » doit avoir entre 1 et {MAX_STEPS} étapes", profile.name));
            }
            for step in &profile.steps {
                match step {
                    Step::OpenProject { project } => {
                        if self.project(project).is_none() {
                            return Err(format!("Le profil « {} » utilise un projet inconnu : « {project} »", profile.name));
                        }
                    }
                    Step::OpenUrl { url } => {
                        if !is_web_url(url) {
                            return Err(format!("URL invalide dans « {} » : {url}", profile.name));
                        }
                    }
                    Step::Run { program, .. } => {
                        if program.trim().is_empty() {
                            return Err(format!("Programme vide dans « {} »", profile.name));
                        }
                    }
                }
            }
        }
        Ok(())
    }

    pub fn project(&self, name: &str) -> Option<&Project> {
        let wanted = name.to_lowercase();
        self.projects.iter().find(|p| p.name.to_lowercase() == wanted)
    }

    pub fn profile(&self, name: &str) -> Option<&Profile> {
        let wanted = name.to_lowercase();
        self.profiles.iter().find(|p| p.name.to_lowercase() == wanted)
    }
}

pub fn path_in(dir: &Path) -> PathBuf {
    dir.join(FILE_NAME)
}

/// Charge les réglages ; un fichier absent donne les valeurs par défaut,
/// un fichier illisible est mis de côté (renommé) plutôt que d'empêcher le démarrage.
pub fn load(dir: &Path) -> Settings {
    let path = path_in(dir);
    match fs::read_to_string(&path) {
        Ok(content) => match serde_json::from_str::<Settings>(&content) {
            Ok(settings) => settings,
            Err(error) => {
                eprintln!("Réglages illisibles ({error}), sauvegarde et retour aux valeurs par défaut");
                let _ = fs::rename(&path, dir.join("settings.invalid.json"));
                Settings::default()
            }
        },
        Err(_) => Settings::default(),
    }
}

pub fn save(dir: &Path, settings: &Settings) -> Result<(), String> {
    settings.validate()?;
    fs::create_dir_all(dir).map_err(|e| format!("Impossible de créer le dossier de réglages : {e}"))?;
    let json = serde_json::to_string_pretty(settings).map_err(|e| e.to_string())?;
    let tmp = dir.join("settings.json.tmp");
    {
        let mut file = fs::File::create(&tmp).map_err(|e| format!("Écriture impossible : {e}"))?;
        file.write_all(json.as_bytes()).map_err(|e| format!("Écriture impossible : {e}"))?;
        file.sync_all().map_err(|e| format!("Écriture impossible : {e}"))?;
    }
    fs::rename(&tmp, path_in(dir)).map_err(|e| format!("Enregistrement impossible : {e}"))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn absolute(path: &str) -> String {
        if cfg!(windows) {
            format!("C:\\{path}")
        } else {
            format!("/{path}")
        }
    }

    fn valid() -> Settings {
        Settings {
            projects: vec![Project { name: "StagePilot".into(), path: absolute("dev\\stagepilot"), description: None }],
            profiles: vec![Profile {
                name: "mode dev".into(),
                description: None,
                steps: vec![
                    Step::OpenProject { project: "stagepilot".into() },
                    Step::OpenUrl { url: "http://localhost:8010".into() },
                    Step::Run { program: "docker".into(), args: vec!["compose".into(), "up".into()], cwd: None },
                ],
            }],
            ..Settings::default()
        }
    }

    #[test]
    fn les_reglages_par_defaut_sont_valides() {
        assert!(Settings::default().validate().is_ok());
        assert!(valid().validate().is_ok());
    }

    #[test]
    fn un_nom_dangereux_est_refuse() {
        for name in ["a & del", "", " espace", "x".repeat(65).as_str(), "a;b"] {
            assert!(!is_valid_name(name), "{name}");
        }
        assert!(is_valid_name("mode dev"));
        assert!(is_valid_name("Projet_été-2026"));
    }

    #[test]
    fn seules_les_url_web_sont_acceptees() {
        assert!(is_web_url("https://docs.rs"));
        assert!(!is_web_url("file:///C:/Windows"));
        assert!(!is_web_url("javascript:alert(1)"));
        assert!(!is_web_url("https://user:pw@site.fr"));
    }

    #[test]
    fn l_interface_ne_peut_ouvrir_que_la_connexion_google() {
        assert!(is_google_sign_in_url(
            "https://accounts.google.com/o/oauth2/v2/auth?client_id=x&redirect_uri=http%3A%2F%2F127.0.0.1%3A8080%2Fcb&state=s"
        ));
        for url in [
            "https://exemple.fr/o/oauth2/v2/auth",
            "http://accounts.google.com/o/oauth2/v2/auth",
            "https://accounts.google.com.exemple.fr/o/oauth2/v2/auth",
            "https://accounts.google.com:8443/o/oauth2/v2/auth",
            "https://moi@accounts.google.com/o/oauth2/v2/auth",
            "https://accounts.google.com/ServiceLogin?continue=https://exemple.fr",
            "https://accounts.google.com/o/oauth2/v2/auth/../../../logout",
            "file:///C:/Windows",
        ] {
            assert!(!is_google_sign_in_url(url), "{url}");
        }
    }

    #[test]
    fn un_profil_ne_peut_pas_viser_un_projet_inconnu() {
        let mut settings = valid();
        settings.profiles[0].steps.push(Step::OpenProject { project: "inconnu".into() });
        assert!(settings.validate().unwrap_err().contains("projet inconnu"));
    }

    #[test]
    fn les_anciens_reglages_sans_voix_restent_lisibles() {
        let old: Settings = serde_json::from_str(r#"{"backendUrl":"http://127.0.0.1:8080","shortcut":"Alt+Space"}"#).unwrap();
        assert_eq!(old.voice, VoiceSettings::default());
    }

    #[test]
    fn le_raccourci_pour_parler_doit_differer_du_raccourci_principal() {
        let mut settings = valid();
        settings.voice.mode = VoiceMode::WakeWord;
        settings.voice.push_to_talk_shortcut = "alt+space".into();
        assert!(settings.validate().is_err());
        settings.voice.push_to_talk_shortcut = "Alt+H".into();
        assert!(settings.validate().is_ok());
        settings.voice.model = "inconnu".into();
        assert!(settings.validate().is_err());
    }

    #[test]
    fn un_chemin_relatif_est_refuse() {
        let mut settings = valid();
        settings.projects[0].path = "relatif".into();
        assert!(settings.validate().is_err());
    }

    #[test]
    fn un_editeur_avec_chemin_ou_operateur_est_refuse() {
        let mut settings = valid();
        settings.editor_command = "code & calc".into();
        assert!(settings.validate().is_err());
    }

    #[test]
    fn enregistrer_puis_recharger_redonne_les_memes_reglages() {
        let dir = tempfile::tempdir().unwrap();
        save(dir.path(), &valid()).unwrap();
        assert_eq!(load(dir.path()), valid());
    }

    #[test]
    fn un_fichier_corrompu_est_mis_de_cote() {
        let dir = tempfile::tempdir().unwrap();
        fs::write(path_in(dir.path()), "{ pas du json").unwrap();
        assert_eq!(load(dir.path()), Settings::default());
        assert!(dir.path().join("settings.invalid.json").exists());
    }

    #[test]
    fn un_backend_hors_de_ce_pc_est_refuse() {
        let mut settings = valid();
        settings.backend_url = "https://pc.tailnet.ts.net".into();
        assert!(settings.validate().unwrap_err().contains("sur ce PC"));
        settings.backend_url = "http://localhost:9090".into();
        assert!(settings.validate().is_ok());
    }

    #[test]
    fn des_reglages_invalides_ne_sont_pas_enregistres() {
        let dir = tempfile::tempdir().unwrap();
        let mut settings = valid();
        settings.backend_url = "ftp://x".into();
        assert!(!settings.validate().unwrap_err().contains("https://"));
        assert!(save(dir.path(), &settings).is_err());
        assert!(!path_in(dir.path()).exists());
    }
}
