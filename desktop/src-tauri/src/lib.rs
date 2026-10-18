//! Appli PC de Hwei : fenêtre de chat, raccourci global, icône dans la zone de notification
//! et exécution locale des actions PC confirmées.

mod actions;
mod secrets;
mod settings;

use settings::Settings;
use std::path::PathBuf;
use std::sync::Mutex;
use tauri::menu::{Menu, MenuItem};
use tauri::tray::{MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent};
use tauri::{AppHandle, Manager, State, WindowEvent};
use tauri_plugin_global_shortcut::{GlobalShortcutExt, Shortcut, ShortcutState};
use tauri_plugin_opener::OpenerExt;

struct AppState {
    config_dir: PathBuf,
    settings: Mutex<Settings>,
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

fn register_shortcut(app: &AppHandle, shortcut: &str) -> Result<(), String> {
    let parsed: Shortcut = shortcut
        .parse()
        .map_err(|e| format!("Raccourci invalide « {shortcut} » : {e}"))?;
    let manager = app.global_shortcut();
    manager.unregister_all().map_err(|e| e.to_string())?;
    manager
        .register(parsed)
        .map_err(|e| format!("Raccourci « {shortcut} » indisponible (déjà utilisé par une autre appli ?) : {e}"))
}

#[tauri::command]
fn get_settings(state: State<'_, AppState>) -> Settings {
    state.settings.lock().expect("verrou des réglages").clone()
}

#[tauri::command]
fn save_settings(app: AppHandle, state: State<'_, AppState>, settings: Settings) -> Result<Settings, String> {
    settings.validate()?;
    let previous_shortcut = state.settings.lock().expect("verrou des réglages").shortcut.clone();
    if settings.shortcut != previous_shortcut {
        if let Err(error) = register_shortcut(&app, &settings.shortcut) {
            // On garde l'ancien raccourci plutôt que de laisser l'utilisateur sans aucun.
            let _ = register_shortcut(&app, &previous_shortcut);
            return Err(error);
        }
    }
    settings::save(&state.config_dir, &settings)?;
    *state.settings.lock().expect("verrou des réglages") = settings.clone();
    Ok(settings)
}

#[tauri::command]
fn get_api_token() -> Result<Option<String>, String> {
    secrets::get_token()
}

#[tauri::command]
fn set_api_token(token: String) -> Result<(), String> {
    secrets::set_token(&token)
}

/// Ouvre une page web dans le navigateur par défaut (connexion Google, liens d'événements…).
#[tauri::command]
fn open_url(app: AppHandle, url: String) -> Result<(), String> {
    if !settings::is_web_url(&url) {
        return Err(format!("Adresse refusée : {url}"));
    }
    app.opener().open_url(url, None::<&str>).map_err(|e| e.to_string())
}

/// Exécute une action PC déjà confirmée, après vérification contre la liste blanche locale.
#[tauri::command]
fn execute_pc_action(
    app: AppHandle,
    state: State<'_, AppState>,
    kind: String,
    payload: serde_json::Value,
) -> Result<String, String> {
    let settings = state.settings.lock().expect("verrou des réglages").clone();
    let launcher = actions::SystemLauncher {
        open: |url: &str| app.opener().open_url(url, None::<&str>).map_err(|e| e.to_string()),
    };
    actions::execute(&settings, &kind, &payload, &launcher)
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
                .with_handler(|app, _shortcut, event| {
                    if event.state() == ShortcutState::Pressed {
                        toggle_main_window(app);
                    }
                })
                .build(),
        )
        .setup(|app| {
            let config_dir = app.path().app_config_dir()?;
            let loaded = settings::load(&config_dir);
            if let Err(error) = register_shortcut(app.handle(), &loaded.shortcut) {
                eprintln!("{error}");
            }
            app.manage(AppState { config_dir, settings: Mutex::new(loaded) });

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
            // Fermer la fenêtre la cache seulement : Hwei continue de tourner pour les rappels.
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
            get_api_token,
            set_api_token,
            open_url,
            execute_pc_action
        ])
        .run(tauri::generate_context!())
        .expect("erreur au lancement de Hwei");
}
