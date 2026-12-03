//! Vérifie auprès du backend qu'une action PC a bien été confirmée avant de la lancer.
//!
//! L'interface ne transmet plus que l'identifiant de l'action : le type et le contenu viennent de la
//! réponse du backend, et seule une action exécutée par le PC, au statut « confirmée », est acceptée.
//! Un script injecté dans la WebView ne peut donc plus lancer une action que personne n'a validée.

use serde_json::Value;
use std::time::Duration;

/// Action relue chez le backend et prête à être passée à `actions::execute`.
#[derive(Debug, PartialEq)]
pub struct ApprovedAction {
    pub kind: String,
    pub payload: Value,
}

/// Un identifiant d'action est un UUID : rien d'autre ne doit pouvoir se glisser dans l'URL.
pub fn is_action_id(id: &str) -> bool {
    id.len() == 36
        && id.chars().enumerate().all(|(i, c)| {
            if matches!(i, 8 | 13 | 18 | 23) {
                c == '-'
            } else {
                c.is_ascii_hexdigit()
            }
        })
}

/// Le backend tourne sur ce PC : la partie native ne parle qu'à http://127.0.0.1 ou http://localhost
/// (la fenêtre, elle, ne joint plus aucun serveur : sa CSP n'autorise que l'IPC de Tauri),
/// et le jeton d'API ne doit jamais partir vers une autre machine.
pub fn is_local_backend(raw: &str) -> bool {
    match url::Url::parse(raw) {
        Ok(url) => {
            url.scheme() == "http"
                && url.username().is_empty()
                && url.password().is_none()
                && match url.host() {
                    Some(url::Host::Domain(domain)) => domain.eq_ignore_ascii_case("localhost"),
                    Some(url::Host::Ipv4(ip)) => ip == std::net::Ipv4Addr::LOCALHOST,
                    _ => false,
                }
        }
        Err(_) => false,
    }
}

/// Relit l'action `GET /api/v1/actions/{id}` avec le jeton gardé côté Rust.
pub fn fetch(backend_url: &str, token: &str, id: &str) -> Result<Value, String> {
    if !is_action_id(id) {
        return Err(format!("Identifiant d'action invalide : {id}"));
    }
    if !is_local_backend(backend_url) {
        return Err("Le backend doit tourner sur ce PC (http://127.0.0.1 ou http://localhost)".into());
    }
    let url = format!("{}/api/v1/actions/{id}", backend_url.trim_end_matches('/'));
    let agent = ureq::Agent::new_with_config(
        ureq::Agent::config_builder()
            .timeout_global(Some(Duration::from_secs(10)))
            // Comme backend.rs : une redirection n'est pas suivie, seule la réponse du backend local compte.
            .max_redirects(0)
            // Le jeton ne part jamais vers un proxy défini dans l'environnement (HTTP_PROXY…).
            .proxy(None)
            .build(),
    );
    let mut response = agent
        .get(&url)
        .header("Authorization", format!("Bearer {token}"))
        .call()
        .map_err(|e| format!("Impossible de vérifier l'action auprès du backend : {e}"))?;
    let body = response
        .body_mut()
        .read_to_string()
        .map_err(|e| format!("Réponse du backend illisible : {e}"))?;
    serde_json::from_str(&body).map_err(|e| format!("Réponse du backend illisible : {e}"))
}

/// N'accepte que l'action demandée, exécutée par le PC et confirmée par l'utilisateur.
pub fn check(expected_id: &str, action: &Value) -> Result<ApprovedAction, String> {
    let field = |name: &str| action.get(name).and_then(Value::as_str).unwrap_or_default();
    if field("id") != expected_id {
        return Err("Le backend a renvoyé une autre action que celle demandée".into());
    }
    if field("executor") != "DESKTOP" {
        return Err("Cette action n'est pas exécutée par l'appli PC".into());
    }
    if field("status") != "APPROVED" {
        return Err(format!("Action non confirmée (statut : {})", field("status")));
    }
    let kind = field("kind");
    if kind.is_empty() {
        return Err("Action sans type".into());
    }
    let payload = action.get("payload").cloned().unwrap_or(Value::Null);
    if !payload.is_object() {
        return Err("Action sans contenu".into());
    }
    Ok(ApprovedAction { kind: kind.to_string(), payload })
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    const ID: &str = "6f1c2a8e-0000-4000-8000-000000000001";

    fn action(status: &str, executor: &str) -> Value {
        json!({"id": ID, "kind": "pc.open_project", "executor": executor, "status": status,
               "payload": {"project": "hwei"}})
    }

    #[test]
    fn une_action_pc_confirmee_est_acceptee_avec_le_contenu_du_backend() {
        let approved = check(ID, &action("APPROVED", "DESKTOP")).unwrap();
        assert_eq!(approved.kind, "pc.open_project");
        assert_eq!(approved.payload, json!({"project": "hwei"}));
    }

    #[test]
    fn une_action_en_attente_refusee_ou_deja_executee_est_refusee() {
        for status in ["PENDING", "REJECTED", "EXECUTED", "FAILED", "EXPIRED"] {
            let error = check(ID, &action(status, "DESKTOP")).unwrap_err();
            assert!(error.contains("non confirmée"), "{status} : {error}");
        }
    }

    #[test]
    fn une_action_du_serveur_ou_une_autre_action_est_refusee() {
        assert!(check(ID, &action("APPROVED", "SERVER")).is_err());
        assert!(check("6f1c2a8e-0000-4000-8000-000000000002", &action("APPROVED", "DESKTOP")).is_err());
        assert!(check(ID, &json!({"id": ID, "executor": "DESKTOP", "status": "APPROVED"})).is_err());
    }

    #[test]
    fn seul_un_uuid_peut_servir_d_identifiant() {
        assert!(is_action_id(ID));
        assert!(!is_action_id("../../api/v1/actions"));
        assert!(!is_action_id("6f1c2a8e-0000-4000-8000-00000000000g"));
        assert!(!is_action_id("6f1c2a8e00000-4000-8000-000000000001"));
        assert!(fetch("http://127.0.0.1:9", "jeton", "../x").unwrap_err().contains("invalide"));
    }

    #[test]
    fn seul_un_backend_sur_ce_pc_recoit_le_jeton() {
        for ok in ["http://127.0.0.1:8080", "http://localhost:8080/", "http://LOCALHOST:1"] {
            assert!(is_local_backend(ok), "{ok}");
        }
        for ko in [
            "https://pc.tailnet.ts.net",
            "http://192.168.1.10:8080",
            "http://127.0.0.1.pirate.example",
            "http://localhost.pirate.example",
            "http://user:pw@127.0.0.1:8080",
            "https://127.0.0.1:8080",
            "ftp://127.0.0.1",
            "pas une url",
        ] {
            assert!(!is_local_backend(ko), "{ko}");
        }
        assert!(fetch("http://192.168.1.10:8080", "jeton", ID).unwrap_err().contains("sur ce PC"));
    }

    #[test]
    fn l_action_est_relue_chez_le_backend_avec_le_jeton() {
        use std::io::{Read, Write};
        let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let port = listener.local_addr().unwrap().port();
        let server = std::thread::spawn(move || {
            let (mut stream, _) = listener.accept().unwrap();
            let mut buffer = [0u8; 4096];
            let read = stream.read(&mut buffer).unwrap();
            let request = String::from_utf8_lossy(&buffer[..read]).to_string();
            let body = action("APPROVED", "DESKTOP").to_string();
            let response = format!(
                "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}",
                body.len()
            );
            stream.write_all(response.as_bytes()).unwrap();
            request
        });

        let fetched = fetch(&format!("http://127.0.0.1:{port}/"), "jeton-secret", ID).unwrap();

        let request = server.join().unwrap();
        assert!(request.starts_with(&format!("GET /api/v1/actions/{ID} ")), "{request}");
        assert!(request.to_lowercase().contains("authorization: bearer jeton-secret"), "{request}");
        assert_eq!(check(ID, &fetched).unwrap().kind, "pc.open_project");
    }

    #[test]
    fn une_redirection_du_backend_n_est_pas_suivie() {
        use std::io::{Read, Write};
        // Second serveur qui répondrait une action confirmée : il ne doit jamais être joint.
        let elsewhere = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let elsewhere_port = elsewhere.local_addr().unwrap().port();
        elsewhere.set_nonblocking(true).unwrap();
        let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let port = listener.local_addr().unwrap().port();
        let server = std::thread::spawn(move || {
            let (mut stream, _) = listener.accept().unwrap();
            let mut buffer = [0u8; 4096];
            let _ = stream.read(&mut buffer).unwrap();
            let response = format!(
                "HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:{elsewhere_port}/api/v1/actions/{ID}\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
            );
            stream.write_all(response.as_bytes()).unwrap();
        });

        let result = fetch(&format!("http://127.0.0.1:{port}"), "jeton-secret", ID);

        server.join().unwrap();
        assert!(result.is_err(), "{result:?}");
        assert!(elsewhere.accept().is_err(), "la redirection a été suivie");
    }
}
