// Pont vers la partie native (Tauri). Dans un simple navigateur (npm run dev), on retombe sur
// des équivalents web pour pouvoir développer l'interface sans lancer l'appli complète.

import { invoke } from "@tauri-apps/api/core";

export interface Project {
  name: string;
  path: string;
  description?: string | null;
}

export type Step =
  | { type: "openProject"; project: string }
  | { type: "openUrl"; url: string }
  | { type: "run"; program: string; args?: string[]; cwd?: string | null };

export interface Profile {
  name: string;
  description?: string | null;
  steps: Step[];
}

export interface Settings {
  backendUrl: string;
  shortcut: string;
  editorCommand: string;
  projects: Project[];
  profiles: Profile[];
}

export const DEFAULT_SETTINGS: Settings = {
  backendUrl: "http://127.0.0.1:8080",
  shortcut: "Alt+Space",
  editorCommand: "code",
  projects: [],
  profiles: [],
};

export const isTauri = (): boolean => typeof window !== "undefined" && "__TAURI_INTERNALS__" in window;

const SETTINGS_KEY = "hwei.settings";
const TOKEN_KEY = "hwei.token";

function readLocal<T>(key: string, fallback: T): T {
  try {
    const raw = localStorage.getItem(key);
    return raw ? (JSON.parse(raw) as T) : fallback;
  } catch {
    return fallback;
  }
}

function writeLocal(key: string, value: unknown): void {
  try {
    localStorage.setItem(key, JSON.stringify(value));
  } catch {
    // stockage indisponible (navigation privée) : réglage gardé pour la session seulement
  }
}

export async function loadSettings(): Promise<Settings> {
  if (isTauri()) {
    return invoke<Settings>("get_settings");
  }
  return { ...DEFAULT_SETTINGS, ...readLocal<Partial<Settings>>(SETTINGS_KEY, {}) };
}

/** @throws Error avec un message lisible si les réglages sont refusés */
export async function saveSettings(settings: Settings): Promise<Settings> {
  if (isTauri()) {
    return invoke<Settings>("save_settings", { settings });
  }
  writeLocal(SETTINGS_KEY, settings);
  return settings;
}

export async function loadToken(): Promise<string | null> {
  if (isTauri()) {
    return invoke<string | null>("get_api_token");
  }
  return readLocal<string | null>(TOKEN_KEY, null);
}

export async function saveToken(token: string): Promise<void> {
  if (isTauri()) {
    return invoke("set_api_token", { token });
  }
  if (token.trim().length < 32) {
    throw new Error("Le jeton doit faire au moins 32 caractères (valeur de HWEI_API_TOKEN)");
  }
  writeLocal(TOKEN_KEY, token.trim());
}

export async function openUrl(url: string): Promise<void> {
  if (isTauri()) {
    return invoke("open_url", { url });
  }
  window.open(url, "_blank", "noopener,noreferrer");
}

export async function executePcAction(kind: string, payload: Record<string, unknown>): Promise<string> {
  if (!isTauri()) {
    throw new Error("Les actions sur le PC ne sont possibles que dans l'appli Hwei");
  }
  return invoke<string>("execute_pc_action", { kind, payload });
}

export async function notify(title: string, body: string): Promise<void> {
  try {
    if (isTauri()) {
      const notification = await import("@tauri-apps/plugin-notification");
      let granted = await notification.isPermissionGranted();
      if (!granted) {
        granted = (await notification.requestPermission()) === "granted";
      }
      if (granted) {
        notification.sendNotification({ title, body });
      }
      return;
    }
    if ("Notification" in window) {
      if (Notification.permission === "default") {
        await Notification.requestPermission();
      }
      if (Notification.permission === "granted") {
        new Notification(title, { body });
      }
    }
  } catch {
    // une notification manquée ne doit jamais casser l'appli
  }
}

export async function getAutostart(): Promise<boolean | null> {
  if (!isTauri()) {
    return null;
  }
  const autostart = await import("@tauri-apps/plugin-autostart");
  return autostart.isEnabled();
}

export async function setAutostart(enabled: boolean): Promise<void> {
  if (!isTauri()) {
    return;
  }
  const autostart = await import("@tauri-apps/plugin-autostart");
  await (enabled ? autostart.enable() : autostart.disable());
}

/** Erreurs renvoyées par les commandes Rust (chaînes) ou JavaScript, en texte lisible. */
export function errorMessage(error: unknown): string {
  if (typeof error === "string") {
    return error;
  }
  if (error instanceof Error) {
    return error.message;
  }
  return "Erreur inconnue";
}
