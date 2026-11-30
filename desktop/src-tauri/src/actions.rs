//! Exécution des actions PC confirmées par l'utilisateur.
//!
//! Le backend n'envoie que des intentions (« ouvrir le projet StagePilot ») : tout est revérifié ici
//! contre la liste blanche locale. Un nom inconnu, une URL non web ou un chemin disparu sont refusés.

use crate::settings::{is_web_url, Settings, Step};
use serde_json::Value;
use std::path::Path;

/// Ce qui touche réellement au système, isolé pour pouvoir tester la logique sans rien lancer.
pub trait Launcher {
    fn spawn(&self, program: &str, args: &[String], cwd: Option<&str>, hidden: bool) -> Result<(), String>;
    fn open_url(&self, url: &str) -> Result<(), String>;
}

/// Réponse rendue quand l'utilisateur refuse dans la fenêtre de confirmation native.
pub const REFUSED_ON_PC: &str = "Refusée dans la fenêtre de confirmation de Hwei : rien n'a été lancé sur ce PC";

/// Ce que l'action va réellement lancer, en clair (programme, arguments, adresse), tiré des réglages
/// de ce PC et non du texte de l'IA : c'est ce texte que la fenêtre de confirmation native affiche.
pub fn describe(settings: &Settings, kind: &str, payload: &Value) -> Result<String, String> {
    match kind {
        "pc.open_project" => {
            let name = string(payload, "project")?;
            describe_project(settings, name)
        }
        "pc.open_url" => {
            let url = string(payload, "url")?;
            describe_url(url)
        }
        "pc.run_profile" => {
            let name = string(payload, "profile")?;
            let profile = settings
                .profile(name)
                .ok_or_else(|| format!("Profil inconnu sur ce PC : « {name} »"))?;
            let mut lines = vec![format!("Lancer le profil « {} » :", profile.name)];
            for step in &profile.steps {
                let line = match step {
                    Step::OpenProject { project } => describe_project(settings, project)?,
                    Step::OpenUrl { url } => describe_url(url)?,
                    Step::Run { program, args, cwd } => match cwd {
                        Some(dir) => format!("Lancer : {} (dossier : {dir})", command_line(program, args)),
                        None => format!("Lancer : {}", command_line(program, args)),
                    },
                };
                lines.push(format!("• {line}"));
            }
            Ok(lines.join("\n"))
        }
        other => Err(format!("Action inconnue pour l'appli PC : {other}")),
    }
}

fn describe_project(settings: &Settings, name: &str) -> Result<String, String> {
    let project = settings
        .project(name)
        .ok_or_else(|| format!("Projet inconnu sur ce PC : « {name} »"))?;
    Ok(format!(
        "Ouvrir le projet « {} » : {}",
        project.name,
        command_line(&settings.editor_command, std::slice::from_ref(&project.path))
    ))
}

fn describe_url(url: &str) -> Result<String, String> {
    if !is_web_url(url) {
        return Err(format!("Adresse refusée : {url}"));
    }
    Ok(format!("Ouvrir dans le navigateur : {url}"))
}

/// Ligne de commande lisible : chaque argument entre guillemets, pour qu'un espace ou un argument vide se voie.
fn command_line(program: &str, args: &[String]) -> String {
    let mut line = program.to_string();
    for arg in args {
        line.push_str(&format!(" \"{arg}\""));
    }
    line
}

/// Lance l'action seulement si `confirm` l'accepte. `confirm` reçoit la description de [`describe`] et,
/// dans l'appli, ouvre une fenêtre native : un script injecté dans la WebView peut confirmer une carte,
/// mais il ne peut ni afficher ni valider cette fenêtre-là.
pub fn execute_confirmed(
    settings: &Settings,
    kind: &str,
    payload: &Value,
    launcher: &dyn Launcher,
    confirm: impl FnOnce(&str) -> bool,
) -> Result<String, String> {
    let summary = describe(settings, kind, payload)?;
    if !confirm(&summary) {
        return Err(REFUSED_ON_PC.into());
    }
    execute(settings, kind, payload, launcher)
}

pub fn execute(settings: &Settings, kind: &str, payload: &Value, launcher: &dyn Launcher) -> Result<String, String> {
    match kind {
        "pc.open_project" => {
            let name = string(payload, "project")?;
            open_project(settings, name, launcher)
        }
        "pc.open_url" => {
            let url = string(payload, "url")?;
            open_url(url, launcher)
        }
        "pc.run_profile" => {
            let name = string(payload, "profile")?;
            let profile = settings
                .profile(name)
                .ok_or_else(|| format!("Profil inconnu sur ce PC : « {name} »"))?;
            let mut report = Vec::new();
            for step in &profile.steps {
                let result = match step {
                    Step::OpenProject { project } => open_project(settings, project, launcher),
                    Step::OpenUrl { url } => open_url(url, launcher),
                    Step::Run { program, args, cwd } => launcher
                        .spawn(program, args, cwd.as_deref(), false)
                        .map(|()| format!("Lancé : {program} {}", args.join(" "))),
                };
                match result {
                    Ok(line) => report.push(format!("✓ {line}")),
                    // On s'arrête à la première erreur : la suite dépend souvent de l'étape précédente.
                    Err(error) => {
                        report.push(format!("✗ {error}"));
                        return Err(report.join("\n"));
                    }
                }
            }
            Ok(report.join("\n"))
        }
        other => Err(format!("Action inconnue pour l'appli PC : {other}")),
    }
}

fn open_project(settings: &Settings, name: &str, launcher: &dyn Launcher) -> Result<String, String> {
    let project = settings
        .project(name)
        .ok_or_else(|| format!("Projet inconnu sur ce PC : « {name} »"))?;
    if !Path::new(&project.path).is_dir() {
        return Err(format!("Le dossier du projet « {} » n'existe plus : {}", project.name, project.path));
    }
    launcher.spawn(&settings.editor_command, std::slice::from_ref(&project.path), None, true)?;
    Ok(format!("Projet « {} » ouvert dans l'éditeur", project.name))
}

fn open_url(url: &str, launcher: &dyn Launcher) -> Result<String, String> {
    if !is_web_url(url) {
        return Err(format!("Adresse refusée : {url}"));
    }
    launcher.open_url(url)?;
    Ok(format!("Page ouverte : {url}"))
}

fn string<'a>(payload: &'a Value, field: &str) -> Result<&'a str, String> {
    payload
        .get(field)
        .and_then(Value::as_str)
        .ok_or_else(|| format!("Champ « {field} » manquant"))
}

/// Lanceur réel : programmes démarrés sans shell, détachés de Hwei.
pub struct SystemLauncher<F: Fn(&str) -> Result<(), String>> {
    pub open: F,
}

impl<F: Fn(&str) -> Result<(), String>> Launcher for SystemLauncher<F> {
    fn spawn(&self, program: &str, args: &[String], cwd: Option<&str>, hidden: bool) -> Result<(), String> {
        let mut last_error = None;
        // Sous Windows, des outils comme « code » sont des scripts .cmd que Command ne trouve pas sans extension.
        for candidate in candidates(program) {
            let mut command = std::process::Command::new(&candidate);
            command.args(args);
            if let Some(dir) = cwd {
                command.current_dir(dir);
            }
            #[cfg(windows)]
            if hidden {
                use std::os::windows::process::CommandExt;
                const CREATE_NO_WINDOW: u32 = 0x0800_0000;
                command.creation_flags(CREATE_NO_WINDOW);
            }
            #[cfg(not(windows))]
            let _ = hidden;
            match command.spawn() {
                Ok(_) => return Ok(()),
                Err(error) if error.kind() == std::io::ErrorKind::NotFound => last_error = Some(error),
                Err(error) => return Err(format!("Impossible de lancer {program} : {error}")),
            }
        }
        Err(format!(
            "Programme introuvable : {program} ({})",
            last_error.map(|e| e.to_string()).unwrap_or_default()
        ))
    }

    fn open_url(&self, url: &str) -> Result<(), String> {
        (self.open)(url)
    }
}

fn candidates(program: &str) -> Vec<String> {
    if cfg!(windows) && Path::new(program).extension().is_none() {
        vec![program.to_string(), format!("{program}.cmd"), format!("{program}.bat")]
    } else {
        vec![program.to_string()]
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::settings::{Profile, Project};
    use serde_json::json;
    use std::cell::RefCell;

    #[derive(Default)]
    struct Recorder {
        spawned: RefCell<Vec<(String, Vec<String>)>>,
        opened: RefCell<Vec<String>>,
        fail_program: Option<String>,
    }

    impl Launcher for Recorder {
        fn spawn(&self, program: &str, args: &[String], _cwd: Option<&str>, _hidden: bool) -> Result<(), String> {
            if self.fail_program.as_deref() == Some(program) {
                return Err(format!("Programme introuvable : {program}"));
            }
            self.spawned.borrow_mut().push((program.into(), args.to_vec()));
            Ok(())
        }

        fn open_url(&self, url: &str) -> Result<(), String> {
            self.opened.borrow_mut().push(url.into());
            Ok(())
        }
    }

    fn settings(project_dir: &str) -> Settings {
        Settings {
            projects: vec![Project { name: "Hwei".into(), path: project_dir.into(), description: None }],
            profiles: vec![Profile {
                name: "mode dev".into(),
                description: None,
                steps: vec![
                    Step::OpenProject { project: "hwei".into() },
                    Step::Run { program: "docker".into(), args: vec!["compose".into(), "up".into()], cwd: None },
                    Step::OpenUrl { url: "http://localhost:1420".into() },
                ],
            }],
            ..Settings::default()
        }
    }

    #[test]
    fn ouvrir_un_projet_de_la_liste_lance_l_editeur_sur_son_dossier() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().to_string_lossy().to_string();
        let recorder = Recorder::default();

        let result = execute(&settings(&path), "pc.open_project", &json!({"project": "HWEI"}), &recorder);

        assert!(result.is_ok());
        assert_eq!(recorder.spawned.borrow()[0], ("code".to_string(), vec![path]));
    }

    #[test]
    fn un_projet_hors_liste_est_refuse_sans_rien_lancer() {
        let recorder = Recorder::default();

        let result = execute(&settings("C:\\x"), "pc.open_project", &json!({"project": "C:\\Windows"}), &recorder);

        assert!(result.unwrap_err().contains("inconnu"));
        assert!(recorder.spawned.borrow().is_empty());
    }

    #[test]
    fn un_dossier_disparu_est_signale() {
        let recorder = Recorder::default();
        let missing = std::env::temp_dir().join("hwei-dossier-inexistant-42");

        let result = execute(&settings(&missing.to_string_lossy()), "pc.open_project", &json!({"project": "hwei"}), &recorder);

        assert!(result.unwrap_err().contains("n'existe plus"));
    }

    #[test]
    fn une_url_non_web_est_refusee() {
        let recorder = Recorder::default();

        assert!(execute(&Settings::default(), "pc.open_url", &json!({"url": "file:///C:/"}), &recorder).is_err());
        assert!(recorder.opened.borrow().is_empty());
    }

    #[test]
    fn un_profil_execute_ses_etapes_dans_l_ordre() {
        let dir = tempfile::tempdir().unwrap();
        let recorder = Recorder::default();

        let report = execute(&settings(&dir.path().to_string_lossy()), "pc.run_profile", &json!({"profile": "Mode Dev"}), &recorder)
            .unwrap();

        assert_eq!(report.lines().count(), 3);
        assert_eq!(recorder.spawned.borrow().len(), 2);
        assert_eq!(recorder.opened.borrow()[0], "http://localhost:1420");
    }

    #[test]
    fn un_profil_s_arrete_a_la_premiere_erreur() {
        let dir = tempfile::tempdir().unwrap();
        let recorder = Recorder { fail_program: Some("docker".into()), ..Recorder::default() };

        let error = execute(&settings(&dir.path().to_string_lossy()), "pc.run_profile", &json!({"profile": "mode dev"}), &recorder)
            .unwrap_err();

        assert!(error.contains("✗"));
        assert!(recorder.opened.borrow().is_empty(), "l'étape suivante ne doit pas s'exécuter");
    }

    #[test]
    fn une_action_inconnue_est_refusee() {
        assert!(execute(&Settings::default(), "pc.format_disk", &json!({}), &Recorder::default()).is_err());
    }

    #[test]
    fn refusee_dans_la_fenetre_native_l_action_ne_lance_rien() {
        let dir = tempfile::tempdir().unwrap();
        let recorder = Recorder::default();

        let error = execute_confirmed(
            &settings(&dir.path().to_string_lossy()),
            "pc.run_profile",
            &json!({"profile": "mode dev"}),
            &recorder,
            |_| false,
        )
        .unwrap_err();

        assert_eq!(error, REFUSED_ON_PC);
        assert!(recorder.spawned.borrow().is_empty());
        assert!(recorder.opened.borrow().is_empty());
    }

    #[test]
    fn la_fenetre_native_montre_exactement_ce_qui_sera_lance() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().to_string_lossy().to_string();
        let recorder = Recorder::default();
        let mut shown = String::new();

        let result = execute_confirmed(&settings(&path), "pc.run_profile", &json!({"profile": "mode dev"}), &recorder, |summary| {
            shown = summary.to_string();
            true
        });

        assert!(result.is_ok());
        assert_eq!(
            shown,
            format!(
                "Lancer le profil « mode dev » :\n• Ouvrir le projet « Hwei » : code \"{path}\"\n\
                 • Lancer : docker \"compose\" \"up\"\n• Ouvrir dans le navigateur : http://localhost:1420"
            )
        );
        assert_eq!(recorder.spawned.borrow().len(), 2);
    }

    #[test]
    fn une_action_invalide_est_refusee_avant_toute_fenetre() {
        let mut asked = false;

        let error = execute_confirmed(&Settings::default(), "pc.open_url", &json!({"url": "file:///C:/"}), &Recorder::default(), |_| {
            asked = true;
            true
        })
        .unwrap_err();

        assert!(error.contains("refusée"));
        assert!(!asked, "aucune fenêtre pour une action déjà refusée par la liste blanche");
    }
}
