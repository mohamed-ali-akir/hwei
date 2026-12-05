//! Appli PC de Hwei : fenêtre de chat, raccourcis globaux, icône dans la zone de notification,
//! exécution locale des actions PC confirmées et voix (« Hey Hwei », appuyer pour parler).

mod actions;
mod approval;
mod backend;
mod secrets;
mod settings;
mod shortcuts;
mod voice;

use serde::Serialize;
use settings::{Settings, VoiceMode};
use std::collections::{HashMap, HashSet};
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, AtomicU32, Ordering};
use std::sync::{Arc, Mutex};
use tauri::ipc::{Channel, InvokeResponseBody};
use tauri::menu::{Menu, MenuItem};
use tauri::tray::{MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent};
use tauri::{AppHandle, Emitter, Manager, State, WindowEvent};
use tauri_plugin_global_shortcut::{GlobalShortcutExt, Shortcut, ShortcutState};
use tauri_plugin_opener::OpenerExt;
use voice::listener::{Mode, VoiceEvent};

struct AppState {
    config_dir: PathBuf,
    models_dir: PathBuf,
    settings: Mutex<Settings>,
    /// Raccourcis actuellement enregistrés : (afficher Hwei, appuyer pour parler).
    shortcuts: Mutex<(Option<Shortcut>, Option<Shortcut>)>,
    voice: voice::Voice,
    downloading: AtomicBool,
    /// Actions PC déjà lancées par cette appli (identifiants), pour ne jamais en lancer une deux fois.
    executed: Mutex<HashSet<String>>,
    /// Flux SSE ouverts pour l'interface : identifiant -> drapeau d'annulation.
    streams: Mutex<HashMap<u32, Arc<AtomicBool>>>,
    next_stream: AtomicU32,
}

const MAIN_WINDOW: &str = "main";

fn show_main_window(app: &AppHandle) {
    if let Some(window) = app.get_webview_window(MAIN_WINDOW) {
        let _ = window.unminimize();
        let _ = window.show();
        let _ = window.set_focus();
    }
}

fn toggle_main_window(app: &AppHandle) {
    if let Some(window) = app.get_webview_window(MAIN_WINDOW) {
        let visible = window.is_visible().unwrap_or(false);
        let focused = window.is_focused().unwrap_or(false);
        if visible && focused {
            let _ = window.hide();
        } else {
            show_main_window(app);
        }
    }
}

fn parse_shortcut(text: &str) -> Result<Shortcut, String> {
    text.parse().map_err(|e| format!("Raccourci invalide « {text} » : {e}"))
}

/// Gestionnaire de raccourcis du système, vu par `shortcuts::register`.
struct SystemShortcuts<'a>(&'a tauri_plugin_global_shortcut::GlobalShortcut<tauri::Wry>);

impl shortcuts::Registry<Shortcut> for SystemShortcuts<'_> {
    fn unregister_all(&self) -> Result<(), String> {
        self.0.unregister_all().map_err(|e| e.to_string())
    }

    fn register(&self, shortcut: Shortcut) -> Result<(), String> {
        self.0.register(shortcut).map_err(|e| e.to_string())
    }

    fn unregister(&self, shortcut: Shortcut) -> Result<(), String> {
        self.0.unregister(shortcut).map_err(|e| e.to_string())
    }
}

/// Enregistre les raccourcis demandés ; en cas d'échec, aucun raccourci ne reste pris au système.
fn register_shortcuts(app: &AppHandle, settings: &Settings) -> Result<(Option<Shortcut>, Option<Shortcut>), String> {
    let main = parse_shortcut(&settings.shortcut)?;
    let ptt = if settings.voice.mode == VoiceMode::Off {
        None
    } else {
        Some(parse_shortcut(&settings.voice.push_to_talk_shortcut)?)
    };
    shortcuts::register(
        &SystemShortcuts(app.global_shortcut()),
        (main, settings.shortcut.as_str()),
        ptt.map(|ptt| (ptt, settings.voice.push_to_talk_shortcut.as_str())),
    )
}

fn voice_mode(mode: VoiceMode) -> Mode {
    match mode {
        VoiceMode::Off => Mode::Off,
        VoiceMode::PushToTalk => Mode::PushToTalk,
        VoiceMode::WakeWord => Mode::WakeWord,
    }
}

fn configure_voice(state: &AppState, settings: &Settings) {
    let model = voice::model::find(&settings.voice.model).unwrap_or(&voice::model::MODELS[0]);
    state.voice.configure(voice_mode(settings.voice.mode), voice::model::path(&state.models_dir, model));
}

/// Événement envoyé à l'interface (`listen("voice", …)` côté JavaScript).
#[derive(Clone, Serialize)]
struct VoicePayload {
    kind: &'static str,
    text: Option<String>,
}

impl From<VoiceEvent> for VoicePayload {
    fn from(event: VoiceEvent) -> Self {
        match event {
            VoiceEvent::Listening => Self { kind: "listening", text: None },
            VoiceEvent::Transcribing => Self { kind: "transcribing", text: None },
            VoiceEvent::Command(text) => Self { kind: "command", text: Some(text) },
            VoiceEvent::NotUnderstood => Self { kind: "notUnderstood", text: None },
            VoiceEvent::Idle => Self { kind: "idle", text: None },
            VoiceEvent::Error(text) => Self { kind: "error", text: Some(text) },
        }
    }
}

#[tauri::command]
fn get_settings(state: State<'_, AppState>) -> Settings {
    state.settings.lock().expect("verrou des réglages").clone()
}

#[tauri::command]
fn save_settings(app: AppHandle, state: State<'_, AppState>, settings: Settings) -> Result<Settings, String> {
    settings.validate()?;
    let previous = state.settings.lock().expect("verrou des réglages").clone();
    let shortcuts_changed = settings.shortcut != previous.shortcut
        || settings.voice.mode != previous.voice.mode
        || settings.voice.push_to_talk_shortcut != previous.voice.push_to_talk_shortcut;
    if shortcuts_changed {
        match register_shortcuts(&app, &settings) {
            Ok(registered) => *state.shortcuts.lock().expect("verrou des raccourcis") = registered,
            Err(error) => {
                // On remet les anciens raccourcis plutôt que de laisser l'utilisateur sans aucun.
                if let Ok(restored) = register_shortcuts(&app, &previous) {
                    *state.shortcuts.lock().expect("verrou des raccourcis") = restored;
                }
                return Err(error);
            }
        }
    }
    if let Err(error) = settings::save(&state.config_dir, &settings) {
        // Rien n'est enregistré : les raccourcis actifs reviennent à ceux des réglages toujours en vigueur.
        if shortcuts_changed {
            if let Ok(restored) = register_shortcuts(&app, &previous) {
                *state.shortcuts.lock().expect("verrou des raccourcis") = restored;
            }
        }
        return Err(error);
    }
    if settings.voice != previous.voice {
        configure_voice(&state, &settings);
    }
    *state.settings.lock().expect("verrou des réglages") = settings.clone();
    Ok(settings)
}

/// L'écran des réglages sait seulement si un jeton est enregistré : sa valeur ne quitte jamais la partie native.
#[tauri::command]
fn has_api_token() -> Result<bool, String> {
    secrets::get_token().map(|token| token.is_some())
}

#[tauri::command]
fn set_api_token(token: String) -> Result<(), String> {
    secrets::set_token(&token)
}

const NO_TOKEN: &str = "Jeton d'API absent : renseigne-le dans les réglages";

fn backend_url(state: &AppState) -> String {
    state.settings.lock().expect("verrou des réglages").backend_url.clone()
}

/// Appel de l'API pour l'interface : le chemin est vérifié, le jeton est joint ici, depuis le coffre.
#[tauri::command]
async fn api_request(
    state: State<'_, AppState>,
    method: String,
    path: String,
    body: Option<String>,
) -> Result<backend::ApiResponse, String> {
    let request = backend::prepare(&backend_url(&state), &method, &path, body)?;
    tauri::async_runtime::spawn_blocking(move || {
        let token = secrets::get_token()?.ok_or(NO_TOKEN)?;
        backend::request(&request, &token)
    })
    .await
    .map_err(|e| format!("Requête interrompue : {e}"))?
}

/// Ouvre un flux SSE (`/api/v1/chat`, `/api/v1/events`) et le relaie à l'interface par `on_event` :
/// messages JSON pour l'en-tête, la fin et les erreurs, binaire pour les morceaux du corps.
/// Rend l'identifiant à passer à `api_stream_cancel`.
#[tauri::command]
fn api_stream(
    app: AppHandle,
    state: State<'_, AppState>,
    method: String,
    path: String,
    body: Option<String>,
    on_event: Channel,
) -> Result<u32, String> {
    let request = backend::prepare(&backend_url(&state), &method, &path, body)?;
    let token = secrets::get_token()?.ok_or(NO_TOKEN)?;
    let id = state.next_stream.fetch_add(1, Ordering::SeqCst);
    let cancelled = Arc::new(AtomicBool::new(false));
    state.streams.lock().expect("verrou des flux").insert(id, cancelled.clone());
    std::thread::spawn(move || {
        backend::stream(&request, &token, &cancelled, |event| {
            let message = match event {
                backend::StreamEvent::Chunk(bytes) => InvokeResponseBody::Raw(bytes),
                other => match serde_json::to_string(&other) {
                    Ok(json) => InvokeResponseBody::Json(json),
                    Err(_) => return false,
                },
            };
            on_event.send(message).is_ok()
        });
        app.state::<AppState>().streams.lock().expect("verrou des flux").remove(&id);
    });
    Ok(id)
}

/// L'interface n'écoute plus ce flux : la connexion se ferme dès le prochain morceau reçu.
#[tauri::command]
fn api_stream_cancel(state: State<'_, AppState>, id: u32) {
    if let Some(cancelled) = state.streams.lock().expect("verrou des flux").remove(&id) {
        cancelled.store(true, Ordering::SeqCst);
    }
}

/// Ouvre la page de connexion Google dans le navigateur par défaut (bouton des réglages). Rien d'autre :
/// un script injecté dans la WebView ne doit pas pouvoir ouvrir une page de son choix sans confirmation.
#[tauri::command]
fn open_url(app: AppHandle, url: String) -> Result<(), String> {
    if !settings::is_google_sign_in_url(&url) {
        return Err(format!("Adresse refusée : seule la page de connexion Google peut être ouverte ici ({url})"));
    }
    app.opener().open_url(url, None::<&str>).map_err(|e| e.to_string())
}

/// Relit l'action chez le backend, avec le jeton gardé côté Rust, sans bloquer l'interface.
async fn fetch_approved_action(backend: String, action_id: String) -> Result<approval::ApprovedAction, String> {
    let id = action_id.clone();
    let action = tauri::async_runtime::spawn_blocking(move || {
        let token = secrets::get_token()?.ok_or(NO_TOKEN)?;
        approval::fetch(&backend, &token, &id)
    })
    .await
    .map_err(|e| format!("Vérification interrompue : {e}"))??;
    approval::check(&action_id, &action)
}

/// Fenêtre native du système, que le JavaScript de la WebView ne peut ni ouvrir ni valider.
/// Bloquante : à appeler hors du fil principal. Une fenêtre qui n'a pas pu s'ouvrir vaut un refus.
fn confirm_on_pc(app: &AppHandle, summary: &str) -> bool {
    show_main_window(app);
    let window = app.get_webview_window(MAIN_WINDOW);
    let text = format!("{summary}\n\nOK lance cette action sur ce PC ; Annuler ne lance rien.");
    let (answer, reply) = std::sync::mpsc::channel();
    // Comme tauri-plugin-dialog : la fenêtre est créée sur le fil principal (exigé par macOS),
    // puis attendue sur un fil à part pour ne pas bloquer la boucle d'événements.
    let posted = app.run_on_main_thread(move || {
        let mut dialog = rfd::AsyncMessageDialog::new()
            .set_title("Hwei : action à confirmer sur ce PC")
            .set_description(text)
            .set_level(rfd::MessageLevel::Warning)
            // Boutons standard : des libellés personnalisés exigeraient les Common Controls v6 sous Windows.
            .set_buttons(rfd::MessageButtons::OkCancel);
        if let Some(window) = &window {
            dialog = dialog.set_parent(window);
        }
        let pending = dialog.show();
        std::thread::spawn(move || {
            let _ = answer.send(tauri::async_runtime::block_on(pending));
        });
    });
    if posted.is_err() {
        return false;
    }
    // « Annuler », la croix de la fenêtre et Échap reviennent comme une annulation.
    matches!(reply.recv(), Ok(rfd::MessageDialogResult::Ok))
}

/// Exécute une action PC confirmée. L'interface ne donne que l'identifiant : l'action est relue chez le
/// backend (type, contenu, statut « confirmée »), revérifiée contre la liste blanche locale, puis
/// confirmée une dernière fois dans une fenêtre native qui montre exactement ce qui sera lancé.
#[tauri::command]
async fn execute_pc_action(app: AppHandle, action_id: String) -> Result<String, String> {
    let state = app.state::<AppState>();
    // Une même action n'est lancée qu'une fois par cette appli, même si l'interface la redemande.
    let first_time = state.executed.lock().expect("verrou des actions").insert(action_id.clone());
    if !first_time {
        return Err("Cette action a déjà été lancée sur ce PC".into());
    }
    let settings = state.settings.lock().expect("verrou des réglages").clone();
    let action = match fetch_approved_action(settings.backend_url.clone(), action_id.clone()).await {
        Ok(action) => action,
        Err(error) => {
            // Pas encore confirmée ou backend injoignable : on pourra réessayer plus tard.
            state.executed.lock().expect("verrou des actions").remove(&action_id);
            return Err(error);
        }
    };
    let handle = app.clone();
    // La fenêtre de confirmation bloque jusqu'à la réponse : on attend hors du fil des commandes.
    tauri::async_runtime::spawn_blocking(move || {
        let launcher = actions::SystemLauncher {
            open: |url: &str| handle.opener().open_url(url, None::<&str>).map_err(|e| e.to_string()),
        };
        actions::execute_confirmed(&settings, &action.kind, &action.payload, &launcher, |summary| {
            confirm_on_pc(&handle, summary)
        })
    })
    .await
    .map_err(|e| format!("Action interrompue : {e}"))?
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct VoiceModelView {
    id: &'static str,
    label: &'static str,
    size: u64,
    installed: bool,
}

#[tauri::command]
fn voice_models(state: State<'_, AppState>) -> Vec<VoiceModelView> {
    voice::model::MODELS
        .iter()
        .map(|m| VoiceModelView {
            id: m.id,
            label: m.label,
            size: m.size,
            installed: voice::model::is_installed(&state.models_dir, m),
        })
        .collect()
}

#[derive(Clone, Serialize)]
struct DownloadProgress {
    id: &'static str,
    received: u64,
    total: u64,
}

/// Télécharge un modèle Whisper (vérifié par SHA-256) sans bloquer l'interface.
#[tauri::command]
async fn download_voice_model(app: AppHandle, id: String) -> Result<(), String> {
    let model = voice::model::find(&id).ok_or_else(|| format!("Modèle inconnu : {id}"))?;
    let state = app.state::<AppState>();
    if state.downloading.swap(true, Ordering::SeqCst) {
        return Err("Un téléchargement est déjà en cours".into());
    }
    let dir = state.models_dir.clone();
    let emitter = app.clone();
    let result = tauri::async_runtime::spawn_blocking(move || {
        let mut last_percent = u64::MAX;
        voice::model::download(&dir, model, &mut |received, total| {
            let percent = received * 100 / total.max(1);
            if percent != last_percent {
                last_percent = percent;
                let _ = emitter.emit("voice-download", DownloadProgress { id: model.id, received, total });
            }
        })
    })
    .await;
    // Le verrou est rendu avant toute sortie, même si la tâche de téléchargement a été interrompue.
    state.downloading.store(false, Ordering::SeqCst);
    result.map_err(|e| format!("Téléchargement interrompu : {e}"))??;
    // Le modèle vient d'arriver : la voix peut démarrer si elle était déjà activée.
    let settings = state.settings.lock().expect("verrou des réglages").clone();
    configure_voice(&state, &settings);
    Ok(())
}

/// L'interface signale qu'elle lit une réponse à voix haute : le micro est ignoré pendant ce temps.
#[tauri::command]
fn voice_mute(state: State<'_, AppState>, muted: bool) {
    state.voice.mute(muted);
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        // Doit être le premier plugin : une seconde instance réveille simplement la première.
        .plugin(tauri_plugin_single_instance::init(|app, _args, _cwd| show_main_window(app)))
        .plugin(tauri_plugin_opener::init())
        .plugin(tauri_plugin_notification::init())
        .plugin(tauri_plugin_autostart::init(
            tauri_plugin_autostart::MacosLauncher::LaunchAgent,
            Some(vec!["--hidden"]),
        ))
        .plugin(
            tauri_plugin_global_shortcut::Builder::new()
                .with_handler(|app, shortcut, event| {
                    let Some(state) = app.try_state::<AppState>() else { return };
                    let (main, ptt) = *state.shortcuts.lock().expect("verrou des raccourcis");
                    if Some(*shortcut) == ptt {
                        state.voice.push_to_talk(event.state() == ShortcutState::Pressed);
                    } else if Some(*shortcut) == main && event.state() == ShortcutState::Pressed {
                        toggle_main_window(app);
                    }
                })
                .build(),
        )
        .setup(|app| {
            let config_dir = app.path().app_config_dir()?;
            let models_dir = app.path().app_data_dir()?.join("models");
            let loaded = settings::load(&config_dir);

            let handle = app.handle().clone();
            let voice = voice::Voice::start(move |event| {
                if matches!(event, VoiceEvent::Command(_) | VoiceEvent::Listening) {
                    show_main_window(&handle);
                }
                let _ = handle.emit("voice", VoicePayload::from(event));
            });
            app.manage(AppState {
                config_dir,
                models_dir,
                settings: Mutex::new(loaded.clone()),
                shortcuts: Mutex::new((None, None)),
                voice,
                downloading: AtomicBool::new(false),
                executed: Mutex::new(HashSet::new()),
                streams: Mutex::new(HashMap::new()),
                next_stream: AtomicU32::new(1),
            });
            let state = app.state::<AppState>();
            match register_shortcuts(app.handle(), &loaded) {
                Ok(registered) => *state.shortcuts.lock().expect("verrou des raccourcis") = registered,
                Err(error) => eprintln!("{error}"),
            }
            configure_voice(&state, &loaded);

            let show = MenuItem::with_id(app, "show", "Afficher Hwei", true, None::<&str>)?;
            let quit = MenuItem::with_id(app, "quit", "Quitter Hwei", true, None::<&str>)?;
            let menu = Menu::with_items(app, &[&show, &quit])?;
            let mut tray = TrayIconBuilder::with_id("hwei")
                .tooltip("Hwei")
                .menu(&menu)
                .show_menu_on_left_click(false)
                .on_menu_event(|app, event| match event.id.as_ref() {
                    "show" => show_main_window(app),
                    "quit" => app.exit(0),
                    _ => {}
                })
                .on_tray_icon_event(|tray, event| {
                    if let TrayIconEvent::Click { button: MouseButton::Left, button_state: MouseButtonState::Up, .. } = event {
                        toggle_main_window(tray.app_handle());
                    }
                });
            if let Some(icon) = app.default_window_icon() {
                tray = tray.icon(icon.clone());
            }
            tray.build(app)?;

            // Lancé au démarrage de Windows : on reste discret dans la zone de notification.
            if !std::env::args().any(|arg| arg == "--hidden") {
                show_main_window(app.handle());
            }
            Ok(())
        })
        .on_window_event(|window, event| {
            // Fermer la fenêtre la cache seulement : Hwei continue de tourner pour les rappels et la voix.
            if let WindowEvent::CloseRequested { api, .. } = event {
                if window.label() == MAIN_WINDOW {
                    let _ = window.hide();
                    api.prevent_close();
                }
            }
        })
        .invoke_handler(tauri::generate_handler![
            get_settings,
            save_settings,
            has_api_token,
            set_api_token,
            api_request,
            api_stream,
            api_stream_cancel,
            open_url,
            execute_pc_action,
            voice_models,
            download_voice_model,
            voice_mute
        ])
        .run(tauri::generate_context!())
        .expect("erreur au lancement de Hwei");
}
