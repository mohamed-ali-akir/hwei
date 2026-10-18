// Sprint 2 : raccourci global Alt+Espace, icône dans la barre des tâches, notifications.
// Sprint 5 : commandes système (ouvrir un projet, lancer Docker…) exposées à l'agent PC.

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .run(tauri::generate_context!())
        .expect("erreur au lancement de Hwei");
}
