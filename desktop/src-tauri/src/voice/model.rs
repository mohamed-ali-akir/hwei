//! Modèles Whisper : catalogue, téléchargement vérifié par SHA-256 et emplacement local.
//!
//! Le fichier est écrit dans un `.part` puis renommé seulement si l'empreinte correspond :
//! un téléchargement coupé ou altéré ne peut jamais être chargé.

use sha2::{Digest, Sha256};
use std::fs;
use std::io::{Read, Write};
use std::path::{Path, PathBuf};
use std::time::Duration;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ModelInfo {
    pub id: &'static str,
    pub file: &'static str,
    pub size: u64,
    pub sha256: &'static str,
    pub label: &'static str,
}

pub const MODELS: &[ModelInfo] = &[
    ModelInfo {
        id: "base-q5_1",
        file: "ggml-base-q5_1.bin",
        size: 59_707_625,
        sha256: "422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898",
        label: "Rapide (60 Mo)",
    },
    ModelInfo {
        id: "small-q5_1",
        file: "ggml-small-q5_1.bin",
        size: 190_085_487,
        sha256: "ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb",
        label: "Précis (190 Mo)",
    },
];

const BASE_URL: &str = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/";

pub fn find(id: &str) -> Option<&'static ModelInfo> {
    MODELS.iter().find(|m| m.id == id)
}

pub fn path(dir: &Path, model: &ModelInfo) -> PathBuf {
    dir.join(model.file)
}

/// Un modèle est considéré présent si le fichier final existe avec la bonne taille
/// (l'empreinte a été vérifiée au téléchargement).
pub fn is_installed(dir: &Path, model: &ModelInfo) -> bool {
    fs::metadata(path(dir, model)).map(|m| m.len() == model.size).unwrap_or(false)
}

/// Délais du téléchargement : connexion et en-têtes rapides, et une limite globale (190 Mo en une heure,
/// soit 53 ko/s) pour qu'un téléchargement bloqué ne garde pas le verrou « téléchargement en cours » à vie.
fn agent() -> ureq::Agent {
    ureq::Agent::new_with_config(
        ureq::Agent::config_builder()
            .timeout_connect(Some(Duration::from_secs(15)))
            .timeout_recv_response(Some(Duration::from_secs(30)))
            .timeout_global(Some(Duration::from_secs(60 * 60)))
            .build(),
    )
}

/// Télécharge le modèle ; `progress` reçoit (octets reçus, taille totale).
pub fn download(dir: &Path, model: &ModelInfo, progress: &mut dyn FnMut(u64, u64)) -> Result<PathBuf, String> {
    fs::create_dir_all(dir).map_err(|e| format!("Dossier des modèles inaccessible : {e}"))?;
    let url = format!("{BASE_URL}{}", model.file);
    let mut response = agent().get(&url).call().map_err(|e| format!("Téléchargement impossible : {e}"))?;
    let reader = response.body_mut().with_config().limit(model.size + 1).reader();
    install_from(dir, model, reader, progress)
}

/// Écrit le contenu, vérifie taille et empreinte, puis installe le fichier de façon atomique.
pub fn install_from(
    dir: &Path,
    model: &ModelInfo,
    mut reader: impl Read,
    progress: &mut dyn FnMut(u64, u64),
) -> Result<PathBuf, String> {
    let part = dir.join(format!("{}.part", model.file));
    let result = (|| {
        let mut file = fs::File::create(&part).map_err(|e| format!("Écriture impossible : {e}"))?;
        let mut hasher = Sha256::new();
        let mut buffer = vec![0u8; 256 * 1024];
        let mut received = 0u64;
        loop {
            let n = reader.read(&mut buffer).map_err(|e| format!("Téléchargement interrompu : {e}"))?;
            if n == 0 {
                break;
            }
            received += n as u64;
            if received > model.size {
                return Err("Fichier plus gros que prévu : téléchargement refusé".to_string());
            }
            hasher.update(&buffer[..n]);
            file.write_all(&buffer[..n]).map_err(|e| format!("Écriture impossible : {e}"))?;
            progress(received, model.size);
        }
        file.sync_all().map_err(|e| format!("Écriture impossible : {e}"))?;
        if received != model.size {
            return Err(format!("Téléchargement incomplet ({received} octets sur {})", model.size));
        }
        let digest: String = hasher.finalize().iter().map(|b| format!("{b:02x}")).collect();
        if digest != model.sha256 {
            return Err("Empreinte du modèle incorrecte : fichier rejeté".to_string());
        }
        Ok(())
    })();
    match result {
        Ok(()) => {
            let target = path(dir, model);
            fs::rename(&part, &target).map_err(|e| format!("Installation impossible : {e}"))?;
            Ok(target)
        }
        Err(error) => {
            let _ = fs::remove_file(&part);
            Err(error)
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn fake_model(content: &[u8]) -> ModelInfo {
        let digest: String = Sha256::digest(content).iter().map(|b| format!("{b:02x}")).collect();
        ModelInfo {
            id: "test",
            file: "test.bin",
            size: content.len() as u64,
            sha256: Box::leak(digest.into_boxed_str()),
            label: "test",
        }
    }

    #[test]
    fn un_fichier_conforme_est_installe() {
        let dir = tempfile::tempdir().unwrap();
        let model = fake_model(b"modele whisper");
        let mut last = 0;

        let path = install_from(dir.path(), &model, &b"modele whisper"[..], &mut |r, _| last = r).unwrap();

        assert!(path.exists());
        assert!(is_installed(dir.path(), &model));
        assert_eq!(last, 14);
    }

    #[test]
    fn un_fichier_altere_est_rejete_sans_laisser_de_trace() {
        let dir = tempfile::tempdir().unwrap();
        let model = fake_model(b"modele whisper");

        let error = install_from(dir.path(), &model, &b"modele pirate!"[..], &mut |_, _| {}).unwrap_err();

        assert!(error.contains("Empreinte"));
        assert!(!is_installed(dir.path(), &model));
        assert_eq!(fs::read_dir(dir.path()).unwrap().count(), 0, "le .part doit être supprimé");
    }

    #[test]
    fn un_telechargement_tronque_est_rejete() {
        let dir = tempfile::tempdir().unwrap();
        let model = fake_model(b"modele whisper");

        assert!(install_from(dir.path(), &model, &b"modele"[..], &mut |_, _| {}).unwrap_err().contains("incomplet"));
    }

    #[test]
    fn le_catalogue_est_coherent() {
        for model in MODELS {
            assert_eq!(model.sha256.len(), 64);
            assert!(find(model.id).is_some());
        }
    }
}
