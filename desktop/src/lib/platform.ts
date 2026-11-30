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

export type VoiceMode = "off" | "pushToTalk" | "wakeWord";

export interface VoiceSettings {
  mode: VoiceMode;
  pushToTalkShortcut: string;
  model: string;
  speakReplies: boolean;
}

export interface Settings {
  backendUrl: string;
  shortcut: string;
  editorCommand: string;
  projects: Project[];
  profiles: Profile[];
  voice: VoiceSettings;
}

export const DEFAULT_VOICE: VoiceSettings = {
  mode: "off",
  pushToTalkShortcut: "Alt+H",
  model: "base-q5_1",
  speakReplies: true,
};

export const DEFAULT_SETTINGS: Settings = {
  backendUrl: "http://127.0.0.1:8080",
  shortcut: "Alt+Space",
  editorCommand: "code",
  projects: [],
  profiles: [],
  voice: DEFAULT_VOICE,
};

export interface VoiceModel {
  id: string;
  label: string;
  size: number;
  installed: boolean;
}

/** Événement du module vocal natif. */
export interface VoiceEventPayload {
  kind: "listening" | "transcribing" | "command" | "notUnderstood" | "idle" | "error";
  text: string | null;
}

export const isTauri = (): boolean => typeof window !== "undefined" && "__TAURI_INTERNALS__" in window;

const SETTINGS_KEY = "hwei.settings";
const TOKEN_KEY = "hwei.token";

function readLocal<T>(key: string, fallback: T, storage: () => Storage = () => localStorage): T {
  try {
    const raw = storage().getItem(key);
    return raw ? (JSON.parse(raw) as T) : fallback;
  } catch {
    return fallback;
  }
}

function writeLocal(key: string, value: unknown, storage: () => Storage = () => localStorage): void {
  try {
    storage().setItem(key, JSON.stringify(value));
  } catch {
    // stockage indisponible (navigation privée) : réglage gardé pour la session seulement
  }
}

// Hors de l'appli (npm run dev), le jeton reste le temps de l'onglet : jamais en clair et pour toujours
// dans localStorage, où n'importe quel script de la même origine le relirait plus tard.
const session = () => sessionStorage;

/**
 * Même règle que la partie native (`is_local_backend` dans approval.rs) : le jeton ne part que vers
 * un backend qui tourne sur ce PC, en http://127.0.0.1 ou http://localhost, sans identifiants dans l'adresse.
 */
export function isLocalBackend(raw: unknown): boolean {
  if (typeof raw !== "string") {
    return false;
  }
  let url: URL;
  try {
    url = new URL(raw);
  } catch {
    return false;
  }
  return (
    url.protocol === "http:" &&
    url.username === "" &&
    url.password === "" &&
    (url.hostname === "127.0.0.1" || url.hostname === "localhost")
  );
}

const LOCAL_BACKEND_ERROR = "Le backend doit tourner sur ce PC (http://127.0.0.1 ou http://localhost)";

const isObject = (value: unknown): value is Record<string, unknown> =>
  typeof value === "object" && value !== null && !Array.isArray(value);
const isString = (value: unknown): value is string => typeof value === "string";
const isStringOrNull = (value: unknown) => value === undefined || value === null || isString(value);

function isProject(value: unknown): value is Project {
  return isObject(value) && isString(value.name) && isString(value.path) && isStringOrNull(value.description);
}

function isStep(value: unknown): value is Step {
  if (!isObject(value)) {
    return false;
  }
  switch (value.type) {
    case "openProject":
      return isString(value.project);
    case "openUrl":
      return isString(value.url);
    case "run":
      return (
        isString(value.program) &&
        (value.args === undefined || (Array.isArray(value.args) && value.args.every(isString))) &&
        isStringOrNull(value.cwd)
      );
    default:
      return false;
  }
}

function isProfile(value: unknown): value is Profile {
  return (
    isObject(value) &&
    isString(value.name) &&
    isStringOrNull(value.description) &&
    Array.isArray(value.steps) &&
    value.steps.every(isStep)
  );
}

/**
 * Réglages relus dans localStorage (hors de l'appli) : n'importe quel script de la même origine a pu y
 * écrire. On ne garde que les champs du bon type, et jamais une adresse de backend hors de ce PC,
 * sinon le jeton de la session partirait vers une autre machine.
 */
export function sanitizeStoredSettings(stored: unknown): Settings {
  const raw = isObject(stored) ? stored : {};
  const voice = isObject(raw.voice) ? raw.voice : {};
  const modes: VoiceMode[] = ["off", "pushToTalk", "wakeWord"];
  return {
    backendUrl: isLocalBackend(raw.backendUrl) ? (raw.backendUrl as string) : DEFAULT_SETTINGS.backendUrl,
    shortcut: isString(raw.shortcut) ? raw.shortcut : DEFAULT_SETTINGS.shortcut,
    editorCommand: isString(raw.editorCommand) ? raw.editorCommand : DEFAULT_SETTINGS.editorCommand,
    projects: Array.isArray(raw.projects) ? raw.projects.filter(isProject) : [],
    profiles: Array.isArray(raw.profiles) ? raw.profiles.filter(isProfile) : [],
    voice: {
      mode: modes.includes(voice.mode as VoiceMode) ? (voice.mode as VoiceMode) : DEFAULT_VOICE.mode,
      pushToTalkShortcut: isString(voice.pushToTalkShortcut) ? voice.pushToTalkShortcut : DEFAULT_VOICE.pushToTalkShortcut,
      model: isString(voice.model) ? voice.model : DEFAULT_VOICE.model,
      speakReplies: typeof voice.speakReplies === "boolean" ? voice.speakReplies : DEFAULT_VOICE.speakReplies,
    },
  };
}

export async function loadSettings(): Promise<Settings> {
  if (isTauri()) {
    return invoke<Settings>("get_settings");
  }
  return sanitizeStoredSettings(readLocal<unknown>(SETTINGS_KEY, {}));
}

/** @throws Error avec un message lisible si les réglages sont refusés */
export async function saveSettings(settings: Settings): Promise<Settings> {
  if (isTauri()) {
    return invoke<Settings>("save_settings", { settings });
  }
  if (!isLocalBackend(settings.backendUrl)) {
    throw new Error(LOCAL_BACKEND_ERROR);
  }
  writeLocal(SETTINGS_KEY, settings);
  return settings;
}

/**
 * Jeton lu par l'interface, hors de l'appli seulement. Dans l'appli il reste dans le coffre, côté Rust,
 * et n'est jamais rendu au JavaScript : la valeur est alors toujours `null` (voir {@link hasToken}).
 */
export async function loadToken(): Promise<string | null> {
  if (isTauri()) {
    return null;
  }
  const legacy = readLocal<string | null>(TOKEN_KEY, null);
  if (legacy) {
    // Ancien emplacement : le jeton passe dans la session et quitte localStorage.
    writeLocal(TOKEN_KEY, legacy, session);
    try {
      localStorage.removeItem(TOKEN_KEY);
    } catch {
      // stockage indisponible : rien à nettoyer
    }
  }
  return readLocal<string | null>(TOKEN_KEY, null, session);
}

/** Un jeton est-il enregistré ? Seule information dont l'écran des réglages a besoin. */
export async function hasToken(): Promise<boolean> {
  if (isTauri()) {
    return invoke<boolean>("has_api_token");
  }
  return (await loadToken()) !== null;
}

export async function saveToken(token: string): Promise<void> {
  if (isTauri()) {
    return invoke("set_api_token", { token });
  }
  if (token.trim().length < 32) {
    throw new Error("Le jeton doit faire au moins 32 caractères (valeur de HWEI_API_TOKEN)");
  }
  writeLocal(TOKEN_KEY, token.trim(), session);
}

export async function openUrl(url: string): Promise<void> {
  if (isTauri()) {
    return invoke("open_url", { url });
  }
  window.open(url, "_blank", "noopener,noreferrer");
}

/** La partie native relit l'action chez le backend et ne lance qu'une action confirmée. */
export async function executePcAction(actionId: string): Promise<string> {
  if (!isTauri()) {
    throw new Error("Les actions sur le PC ne sont possibles que dans l'appli Hwei");
  }
  return invoke<string>("execute_pc_action", { actionId });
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

export async function voiceModels(): Promise<VoiceModel[]> {
  return isTauri() ? invoke<VoiceModel[]>("voice_models") : [];
}

export async function downloadVoiceModel(id: string): Promise<void> {
  return invoke("download_voice_model", { id });
}

/** Coupe le micro pendant que Hwei parle, pour qu'il ne s'entende pas lui-même. */
export async function setVoiceMuted(muted: boolean): Promise<void> {
  if (isTauri()) {
    await invoke("voice_mute", { muted });
  }
}

/** @returns une fonction de désabonnement */
export async function onVoiceEvent(handler: (event: VoiceEventPayload) => void): Promise<() => void> {
  if (!isTauri()) {
    return () => {};
  }
  const { listen } = await import("@tauri-apps/api/event");
  return listen<VoiceEventPayload>("voice", (event) => handler(event.payload));
}

export async function onModelDownload(
  handler: (progress: { id: string; received: number; total: number }) => void,
): Promise<() => void> {
  if (!isTauri()) {
    return () => {};
  }
  const { listen } = await import("@tauri-apps/api/event");
  return listen<{ id: string; received: number; total: number }>("voice-download", (event) => handler(event.payload));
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
