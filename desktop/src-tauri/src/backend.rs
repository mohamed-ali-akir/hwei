//! Passerelle vers le backend local : l'interface demande seulement « tel chemin de l'API », et c'est la
//! partie native qui joint le jeton tiré du coffre d'identifiants. Le jeton ne passe donc jamais par le
//! JavaScript de la fenêtre : un script injecté dans la WebView ne peut ni le lire ni l'envoyer ailleurs.

use crate::approval::is_local_backend;
use serde::Serialize;
use std::io::{ErrorKind, Read};
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::Duration;

/// Un message de chat est borné bien en dessous côté backend : au-delà, la demande ne vient pas de l'appli.
const MAX_BODY: usize = 1 << 20;
const MAX_PATH: usize = 2048;
/// Une requête simple (hors flux) peut attendre l'IA, par exemple le résumé du brief du matin.
const REQUEST_TIMEOUT: Duration = Duration::from_secs(300);
const CONNECT_TIMEOUT: Duration = Duration::from_secs(5);

/// Requête vérifiée, prête à partir vers le backend configuré.
#[derive(Debug, Clone, PartialEq)]
pub struct Prepared {
    method: String,
    url: String,
    body: Option<String>,
}

/// Réponse d'une requête simple, rendue telle quelle à l'interface (sans le jeton, qui n'y figure jamais).
#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ApiResponse {
    pub status: u16,
    pub content_type: String,
    pub body: String,
}

/// Ce que la partie native envoie à l'interface au fil d'un flux SSE.
#[derive(Debug, PartialEq, Serialize)]
#[serde(tag = "kind", rename_all = "camelCase", rename_all_fields = "camelCase")]
pub enum StreamEvent {
    /// Statut et type de la réponse, toujours en premier.
    Head { status: u16, content_type: String },
    /// Morceau du corps, envoyé en binaire (jamais sérialisé en JSON).
    #[serde(skip_serializing)]
    Chunk(Vec<u8>),
    /// Fin normale du flux.
    End,
    /// Backend injoignable ou connexion coupée.
    Error { message: String },
}

pub fn is_allowed_method(method: &str) -> bool {
    matches!(method, "GET" | "POST" | "PUT" | "PATCH" | "DELETE")
}

/// Seules les routes de l'API et de l'actuator sont joignables, sans moyen de sortir de ces préfixes
/// (« .. », barres encodées, « // ») ni de glisser un autre hôte ou un fragment dans l'adresse.
pub fn is_allowed_path(path: &str) -> bool {
    if path.len() > MAX_PATH || !(path.starts_with("/api/v1/") || path.starts_with("/actuator/")) {
        return false;
    }
    // Caractères d'URL ordinaires seulement : les identifiants passent par encodeURIComponent côté interface.
    if !path.bytes().all(|b| b.is_ascii_alphanumeric() || b"-._~/?&=%".contains(&b)) {
        return false;
    }
    let route = path.split('?').next().unwrap_or_default();
    let lower = route.to_ascii_lowercase();
    !route.contains("//")
        && !route.split('/').any(|segment| segment == "." || segment == "..")
        && !lower.contains("%2e")
        && !lower.contains("%2f")
        && !lower.contains("%5c")
}

/// Vérifie la demande de l'interface et construit l'adresse sur le backend des réglages (jamais une
/// adresse fournie par l'interface).
pub fn prepare(backend_url: &str, method: &str, path: &str, body: Option<String>) -> Result<Prepared, String> {
    if !is_local_backend(backend_url) {
        return Err("Le backend doit tourner sur ce PC (http://127.0.0.1 ou http://localhost)".into());
    }
    let method = method.to_ascii_uppercase();
    if !is_allowed_method(&method) {
        return Err(format!("Méthode refusée : {method}"));
    }
    if !is_allowed_path(path) {
        return Err(format!("Chemin refusé : {path}"));
    }
    if let Some(body) = &body {
        if matches!(method.as_str(), "GET" | "DELETE") {
            return Err(format!("Une requête {method} n'a pas de corps"));
        }
        if body.len() > MAX_BODY {
            return Err("Requête trop volumineuse".into());
        }
        serde_json::from_str::<serde::de::IgnoredAny>(body).map_err(|_| "Le corps de la requête doit être du JSON".to_string())?;
    }
    let url = format!("{}{path}", backend_url.trim_end_matches('/'));
    // Ceinture et bretelles : l'adresse finale doit rester sur le même backend local.
    let same_backend = match (url::Url::parse(backend_url), url::Url::parse(&url)) {
        (Ok(base), Ok(full)) => base.host() == full.host() && base.port_or_known_default() == full.port_or_known_default(),
        _ => false,
    };
    if !same_backend || !is_local_backend(&url) {
        return Err(format!("Chemin refusé : {path}"));
    }
    Ok(Prepared { method, url, body })
}

fn agent(timeout: Option<Duration>) -> ureq::Agent {
    ureq::Agent::new_with_config(
        ureq::Agent::config_builder()
            // Un 401 ou un 409 est une réponse à rendre à l'interface, pas une panne.
            .http_status_as_error(false)
            .max_redirects(0)
            // Le jeton ne part jamais vers un proxy défini dans l'environnement (HTTP_PROXY…).
            .proxy(None)
            .timeout_connect(Some(CONNECT_TIMEOUT))
            .timeout_global(timeout)
            .build(),
    )
}

fn call(agent: &ureq::Agent, request: &Prepared, token: &str, accept: &str) -> Result<ureq::http::Response<ureq::Body>, ureq::Error> {
    let auth = format!("Bearer {token}");
    let url = request.url.as_str();
    match request.method.as_str() {
        "GET" => agent.get(url).header("Authorization", &auth).header("Accept", accept).call(),
        "DELETE" => agent.delete(url).header("Authorization", &auth).header("Accept", accept).call(),
        method => {
            let builder = match method {
                "POST" => agent.post(url),
                "PUT" => agent.put(url),
                _ => agent.patch(url),
            }
            .header("Authorization", &auth)
            .header("Accept", accept);
            match &request.body {
                Some(body) => builder.header("Content-Type", "application/json").send(body.as_str()),
                None => builder.send_empty(),
            }
        }
    }
}

fn content_type(response: &ureq::http::Response<ureq::Body>) -> String {
    response
        .headers()
        .get("content-type")
        .and_then(|value| value.to_str().ok())
        .unwrap_or_default()
        .to_string()
}

/// Requête simple : la réponse entière est rendue d'un coup.
pub fn request(request: &Prepared, token: &str) -> Result<ApiResponse, String> {
    let mut response = call(&agent(Some(REQUEST_TIMEOUT)), request, token, "application/json")
        .map_err(|e| format!("Impossible de joindre le serveur Hwei : {e}"))?;
    let status = response.status().as_u16();
    let content_type = content_type(&response);
    let body = response
        .body_mut()
        .read_to_string()
        .map_err(|e| format!("Réponse du serveur Hwei illisible : {e}"))?;
    Ok(ApiResponse { status, content_type, body })
}

/// Flux SSE : `emit` reçoit l'en-tête, puis chaque morceau, puis la fin ou l'erreur. Il rend `false` quand
/// l'interface n'écoute plus ; `cancelled` passe à vrai quand elle annule. Dans les deux cas la connexion
/// est fermée, ce qui prévient le backend.
pub fn stream(request: &Prepared, token: &str, cancelled: &AtomicBool, mut emit: impl FnMut(StreamEvent) -> bool) {
    let response = match call(&agent(None), request, token, "text/event-stream") {
        Ok(response) => response,
        Err(e) => {
            emit(StreamEvent::Error { message: format!("Impossible de joindre le serveur Hwei : {e}") });
            return;
        }
    };
    let head = StreamEvent::Head { status: response.status().as_u16(), content_type: content_type(&response) };
    if cancelled.load(Ordering::SeqCst) || !emit(head) {
        return;
    }
    let mut reader = response.into_body().into_reader();
    let mut buffer = vec![0u8; 16 * 1024];
    loop {
        // Une lecture bloque jusqu'au prochain morceau : le flux des événements envoie un « ping » toutes
        // les 25 s, donc une annulation est prise en compte au plus tard à ce moment-là.
        let read = reader.read(&mut buffer);
        if cancelled.load(Ordering::SeqCst) {
            return;
        }
        match read {
            Ok(0) => {
                emit(StreamEvent::End);
                return;
            }
            Ok(n) => {
                if !emit(StreamEvent::Chunk(buffer[..n].to_vec())) {
                    return;
                }
            }
            Err(e) if e.kind() == ErrorKind::Interrupted => {}
            Err(e) => {
                emit(StreamEvent::Error { message: format!("Flux du serveur Hwei interrompu : {e}") });
                return;
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;
    use std::net::TcpListener;
    use std::thread::JoinHandle;

    const BACKEND: &str = "http://127.0.0.1:8080";

    #[test]
    fn seules_les_routes_de_l_api_et_de_l_actuator_sont_joignables() {
        for ok in [
            "/api/v1/tasks?filter=OPEN",
            "/api/v1/conversations/6f1c2a8e-0000-4000-8000-000000000001/messages",
            "/api/v1/chat",
            "/api/v1/events",
            "/actuator/health",
        ] {
            assert!(is_allowed_path(ok), "{ok}");
        }
        for ko in [
            "",
            "/",
            "/api/v1",
            "/api/v2/tasks",
            "/swagger-ui/index.html",
            "/v3/api-docs",
            "api/v1/tasks",
            "http://pirate.example/api/v1/tasks",
            "//pirate.example/api/v1/tasks",
            "/api/v1/../../swagger-ui/index.html",
            "/api/v1/./tasks",
            "/api/v1/%2e%2e/%2E%2E/swagger-ui",
            "/api/v1/tasks%2f..%2fx",
            "/api/v1/tasks%5c..",
            "/api/v1//tasks",
            "/api/v1/tasks#fragment",
            "/api/v1/tasks@pirate.example",
            "/api/v1/tasks\\..\\x",
            "/api/v1/tasks extra",
            "/api/v1/tasks\r\nHost: pirate.example",
            "/api/v1/tâches",
        ] {
            assert!(!is_allowed_path(ko), "{ko:?}");
        }
        assert!(!is_allowed_path(&format!("/api/v1/{}", "a".repeat(MAX_PATH))));
    }

    #[test]
    fn la_requete_part_vers_le_backend_des_reglages_et_nulle_part_ailleurs() {
        let prepared = prepare("http://127.0.0.1:8080/", "post", "/api/v1/chat", Some("{\"message\":\"Salut\"}".into())).unwrap();
        assert_eq!(prepared.url, "http://127.0.0.1:8080/api/v1/chat");
        assert_eq!(prepared.method, "POST");

        assert!(prepare("http://192.168.1.10:8080", "GET", "/api/v1/tasks", None).unwrap_err().contains("sur ce PC"));
        assert!(prepare("https://pc.tailnet.ts.net", "GET", "/api/v1/tasks", None).is_err());
        assert!(prepare(BACKEND, "GET", "/swagger-ui/index.html", None).unwrap_err().contains("Chemin refusé"));
        assert!(prepare(BACKEND, "TRACE", "/api/v1/tasks", None).unwrap_err().contains("Méthode refusée"));
        assert!(prepare(BACKEND, "GET", "/api/v1/tasks", Some("{}".into())).is_err());
        assert!(prepare(BACKEND, "POST", "/api/v1/tasks", Some("pas du json".into())).is_err());
        assert!(prepare(BACKEND, "POST", "/api/v1/tasks", Some(format!("\"{}\"", "x".repeat(MAX_BODY)))).is_err());
    }

    /// Faux backend : répond `response` à une seule requête et rend la requête reçue.
    fn one_shot_server(response: &'static str) -> (String, JoinHandle<String>) {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let backend = format!("http://127.0.0.1:{}", listener.local_addr().unwrap().port());
        let server = std::thread::spawn(move || {
            let (mut stream, _) = listener.accept().unwrap();
            let mut request = Vec::new();
            let mut buffer = [0u8; 4096];
            // En-têtes, puis corps éventuel annoncé par Content-Length.
            loop {
                let read = stream.read(&mut buffer).unwrap();
                request.extend_from_slice(&buffer[..read]);
                let text = String::from_utf8_lossy(&request).to_string();
                if let Some(end) = text.find("\r\n\r\n") {
                    let length = text
                        .lines()
                        .find_map(|line| line.to_ascii_lowercase().strip_prefix("content-length:").map(|v| v.trim().parse::<usize>().unwrap()))
                        .unwrap_or(0);
                    if request.len() >= end + 4 + length {
                        break;
                    }
                }
                if read == 0 {
                    break;
                }
            }
            stream.write_all(response.as_bytes()).unwrap();
            String::from_utf8_lossy(&request).to_string()
        });
        (backend, server)
    }

    #[test]
    fn le_jeton_est_ajoute_par_la_partie_native_et_une_erreur_http_est_rendue_telle_quelle() {
        let (backend, server) = one_shot_server(
            "HTTP/1.1 409 Conflict\r\nContent-Type: application/problem+json\r\nContent-Length: 18\r\nConnection: close\r\n\r\n{\"detail\":\"deja\"}\n",
        );
        let prepared = prepare(&backend, "POST", "/api/v1/tasks", Some("{\"title\":\"Courses\"}".into())).unwrap();

        let response = request(&prepared, "jeton-secret").unwrap();

        let received = server.join().unwrap();
        assert!(received.starts_with("POST /api/v1/tasks "), "{received}");
        assert!(received.to_lowercase().contains("authorization: bearer jeton-secret"), "{received}");
        assert!(received.ends_with("{\"title\":\"Courses\"}"), "{received}");
        assert_eq!(response.status, 409);
        assert_eq!(response.content_type, "application/problem+json");
        assert_eq!(response.body, "{\"detail\":\"deja\"}\n");
    }

    /// Variables d'environnement posées le temps d'un test et retirées à la fin, même s'il échoue en cours de
    /// route : elles sont communes à tout le processus de test.
    struct EnvGuard(&'static [&'static str]);

    impl Drop for EnvGuard {
        fn drop(&mut self) {
            for name in self.0 {
                std::env::remove_var(name);
            }
        }
    }

    #[test]
    fn un_proxy_de_l_environnement_ne_voit_jamais_passer_le_jeton() {
        // Proxy injoignable : si la requête passait par lui, elle échouerait.
        let _proxy = EnvGuard(&["ALL_PROXY", "HTTP_PROXY"]);
        std::env::set_var("ALL_PROXY", "http://127.0.0.1:9");
        std::env::set_var("HTTP_PROXY", "http://127.0.0.1:9");
        let (backend, server) =
            one_shot_server("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n");
        let prepared = prepare(&backend, "DELETE", "/api/v1/tasks/1", None).unwrap();

        let response = request(&prepared, "jeton-secret");

        assert_eq!(response.unwrap().status, 204);
        assert!(server.join().unwrap().starts_with("DELETE /api/v1/tasks/1 "));
    }

    #[test]
    fn un_flux_arrive_dans_l_ordre_en_tete_morceaux_puis_fin() {
        let (backend, server) = one_shot_server(
            "HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\nevent:message\ndata:{}\n\nevent:done\ndata:{}\n\n",
        );
        let prepared = prepare(&backend, "GET", "/api/v1/events", None).unwrap();
        let mut events = Vec::new();

        stream(&prepared, "jeton-secret", &AtomicBool::new(false), |event| {
            events.push(event);
            true
        });

        let received = server.join().unwrap();
        assert!(received.to_lowercase().contains("accept: text/event-stream"), "{received}");
        assert_eq!(events.first(), Some(&StreamEvent::Head { status: 200, content_type: "text/event-stream".into() }));
        assert_eq!(events.last(), Some(&StreamEvent::End));
        let body: Vec<u8> = events
            .iter()
            .filter_map(|event| match event {
                StreamEvent::Chunk(bytes) => Some(bytes.clone()),
                _ => None,
            })
            .flatten()
            .collect();
        assert_eq!(String::from_utf8(body).unwrap(), "event:message\ndata:{}\n\nevent:done\ndata:{}\n\n");
    }

    #[test]
    fn un_flux_annule_ou_abandonne_s_arrete_sans_rien_envoyer_de_plus() {
        let (backend, server) = one_shot_server("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n: ping\n\n");
        let prepared = prepare(&backend, "GET", "/api/v1/events", None).unwrap();
        let mut events = Vec::new();
        stream(&prepared, "t", &AtomicBool::new(false), |event| {
            events.push(event);
            false
        });
        server.join().unwrap();
        assert_eq!(events.len(), 1, "{events:?}");

        let (backend, server) = one_shot_server("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n: ping\n\n");
        let prepared = prepare(&backend, "GET", "/api/v1/events", None).unwrap();
        let mut count = 0;
        stream(&prepared, "t", &AtomicBool::new(true), |_| {
            count += 1;
            true
        });
        server.join().unwrap();
        assert_eq!(count, 0);
    }

    #[test]
    fn un_backend_injoignable_donne_une_erreur_lisible() {
        let port = TcpListener::bind("127.0.0.1:0").unwrap().local_addr().unwrap().port();
        let prepared = prepare(&format!("http://127.0.0.1:{port}"), "GET", "/api/v1/events", None).unwrap();
        let mut events = Vec::new();
        stream(&prepared, "t", &AtomicBool::new(false), |event| {
            events.push(event);
            true
        });
        assert!(matches!(&events[..], [StreamEvent::Error { message }] if message.contains("joindre")), "{events:?}");
        assert!(request(&prepared, "t").unwrap_err().contains("joindre"));
    }

    #[test]
    fn les_messages_de_controle_ont_la_forme_attendue_par_l_interface() {
        let head = StreamEvent::Head { status: 200, content_type: "text/event-stream".into() };
        assert_eq!(serde_json::to_string(&head).unwrap(), r#"{"kind":"head","status":200,"contentType":"text/event-stream"}"#);
        assert_eq!(serde_json::to_string(&StreamEvent::End).unwrap(), r#"{"kind":"end"}"#);
        assert_eq!(
            serde_json::to_string(&StreamEvent::Error { message: "x".into() }).unwrap(),
            r#"{"kind":"error","message":"x"}"#
        );
    }
}
