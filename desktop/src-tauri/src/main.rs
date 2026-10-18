// Évite d'ouvrir une console en plus de la fenêtre en version release sous Windows.
#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

fn main() {
    hwei_desktop_lib::run()
}
