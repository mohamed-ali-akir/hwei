import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { HweiApi } from "../lib/api";
import { DesktopActionRunner } from "../lib/desktopActions";
import { connectEvents } from "../lib/events";
import { nativeFetch } from "../lib/nativeFetch";
import {
  executePcAction,
  hasToken,
  isTauri,
  loadSettings,
  loadToken,
  notify,
  onVoiceEvent,
  saveSettings,
  saveToken,
  setVoiceMuted,
  type Settings,
} from "../lib/platform";
import { createSpeaker } from "../lib/speech";
import type { PendingAction, Task } from "../lib/types";

export type ConnectionStatus = "loading" | "needs-token" | "offline" | "unauthorized" | "online";

export type VoiceState = "idle" | "listening" | "transcribing";

export interface VoiceCommand {
  id: number;
  text: string;
}

type ActionListener = (action: PendingAction) => void;

interface HweiContext {
  api: HweiApi | null;
  settings: Settings;
  status: ConnectionStatus;
  updateSettings: (settings: Settings) => Promise<void>;
  updateToken: (token: string) => Promise<void>;
  retry: () => void;
  /** S'abonne aux mises à jour d'actions poussées par le backend. */
  onAction: (listener: ActionListener) => () => void;
  /** Dernier rappel reçu, pour l'afficher dans l'interface. */
  reminder: Task | null;
  dismissReminder: () => void;
  voiceState: VoiceState;
  /** Message bref du module vocal (« pas compris », erreur de micro…). */
  voiceNotice: string | null;
  /** Commande dictée, en attente d'envoi par la discussion. */
  voiceCommand: VoiceCommand | null;
  consumeVoiceCommand: (id: number) => void;
  /** Lit une réponse à voix haute (micro coupé pendant la lecture). */
  speak: (text: string) => void;
}

const Context = createContext<HweiContext | null>(null);

/** Délai avant de réessayer quand le serveur ne répond pas au démarrage. */
export const OFFLINE_RETRY_MS = 5_000;

export function HweiProvider({ children }: { children: ReactNode }) {
  const [settings, setSettings] = useState<Settings | null>(null);
  // Hors de l'appli seulement : dans l'appli le jeton ne quitte jamais la partie native.
  const [token, setToken] = useState<string | null>(null);
  const [tokenSaved, setTokenSaved] = useState(false);
  const [status, setStatus] = useState<ConnectionStatus>("loading");
  const [reminder, setReminder] = useState<Task | null>(null);
  const [attempt, setAttempt] = useState(0);
  const listeners = useRef(new Set<ActionListener>());
  const [voiceState, setVoiceState] = useState<VoiceState>("idle");
  const [voiceNotice, setVoiceNotice] = useState<string | null>(null);
  const [voiceCommand, setVoiceCommand] = useState<VoiceCommand | null>(null);
  const nextCommandId = useRef(1);
  const speaker = useMemo(() => createSpeaker((speaking) => void setVoiceMuted(speaking)), []);

  // Les messages du module vocal (« pas compris »…) disparaissent d'eux-mêmes.
  useEffect(() => {
    if (!voiceNotice) {
      return;
    }
    const timer = setTimeout(() => setVoiceNotice(null), 6_000);
    return () => clearTimeout(timer);
  }, [voiceNotice]);

  useEffect(() => {
    let unlisten = () => {};
    let disposed = false;
    void onVoiceEvent((event) => {
      switch (event.kind) {
        case "listening":
          setVoiceState("listening");
          setVoiceNotice(null);
          break;
        case "transcribing":
          setVoiceState("transcribing");
          break;
        case "command":
          setVoiceState("idle");
          setVoiceNotice(null);
          setVoiceCommand({ id: nextCommandId.current++, text: event.text ?? "" });
          break;
        case "notUnderstood":
          setVoiceState("idle");
          setVoiceNotice("Je n'ai pas compris, tu peux répéter ?");
          break;
        case "idle":
          setVoiceState("idle");
          break;
        case "error":
          setVoiceState("idle");
          setVoiceNotice(event.text ?? "Erreur du module vocal");
          break;
      }
    }).then((stop) => {
      if (disposed) {
        stop();
      } else {
        unlisten = stop;
      }
    });
    return () => {
      disposed = true;
      unlisten();
      speaker.cancel();
    };
  }, [speaker]);

  useEffect(() => {
    void Promise.all([loadSettings(), loadToken(), hasToken().catch(() => false)]).then(
      ([loadedSettings, loadedToken, saved]) => {
        setSettings(loadedSettings);
        setToken(loadedToken);
        setTokenSaved(saved);
        if (!saved) {
          setStatus("needs-token");
        }
      },
    );
  }, []);

  // Dans l'appli, les requêtes passent par Rust (adresse des réglages, jeton du coffre) : baseUrl reste vide.
  // L'API est recréée quand l'adresse change, pour relancer la connexion.
  const api = useMemo(() => {
    if (!settings || !tokenSaved) {
      return null;
    }
    return isTauri() ? new HweiApi("", null, nativeFetch) : token ? new HweiApi(settings.backendUrl, token) : null;
  }, [settings?.backendUrl, token, tokenSaved]);

  // Vérifie la connexion, puis garde le flux d'événements ouvert tant que l'API est la même.
  useEffect(() => {
    if (!api || !settings) {
      return;
    }
    let cancelled = false;
    let stop = () => {};
    let retryTimer: ReturnType<typeof setTimeout> | undefined;
    // Seule l'appli PC exécute les actions : un simple onglet de navigateur ne doit jamais les marquer en échec.
    const runner = isTauri()
      ? new DesktopActionRunner(api, executePcAction, (action, success, detail) => {
          void notify(success ? "Action effectuée" : "Action échouée", `${action.summary}\n${detail}`);
        })
      : null;

    void api.ping().then((result) => {
      if (cancelled) {
        return;
      }
      if (result !== "ok") {
        setStatus(result);
        // Le bandeau annonce une reconnexion automatique : serveur pas encore démarré (démarrage de Windows),
        // on réessaie tout seul. Un jeton refusé, lui, attend une correction dans les réglages.
        if (result === "offline") {
          retryTimer = setTimeout(() => setAttempt((n) => n + 1), OFFLINE_RETRY_MS);
        }
        return;
      }
      setStatus("online");
      void syncCatalog(api, settings);
      stop = connectEvents(api, {
        onStatus: (connected) => {
          setStatus(connected ? "online" : "offline");
          if (connected) {
            void runner?.catchUp().catch(() => {});
          }
        },
        onEvent: (type, data) => {
          if (type === "action") {
            const action = data as PendingAction;
            listeners.current.forEach((listener) => listener(action));
            void runner?.handle(action).catch(() => {});
          } else if (type === "reminder") {
            const task = data as Task;
            setReminder(task);
            void notify("Rappel Hwei", task.title);
          }
        },
      });
    });
    return () => {
      cancelled = true;
      clearTimeout(retryTimer);
      stop();
    };
  }, [api, attempt]);

  const updateSettings = useCallback(
    async (next: Settings) => {
      const saved = await saveSettings(next);
      setSettings(saved);
      if (api && saved.backendUrl === settings?.backendUrl) {
        await syncCatalog(api, saved);
      }
    },
    [api, settings?.backendUrl],
  );

  const updateToken = useCallback(async (next: string) => {
    await saveToken(next);
    if (!isTauri()) {
      setToken(next.trim());
    }
    setTokenSaved(true);
    setStatus("loading");
  }, []);

  const onAction = useCallback((listener: ActionListener) => {
    listeners.current.add(listener);
    return () => {
      listeners.current.delete(listener);
    };
  }, []);

  if (!settings) {
    return <div className="splash">Hwei démarre…</div>;
  }

  return (
    <Context.Provider
      value={{
        api,
        settings,
        status,
        updateSettings,
        updateToken,
        retry: () => {
          setStatus("loading");
          setAttempt((n) => n + 1);
        },
        onAction,
        reminder,
        dismissReminder: () => setReminder(null),
        voiceState,
        voiceNotice,
        voiceCommand,
        consumeVoiceCommand: (id) => setVoiceCommand((current) => (current?.id === id ? null : current)),
        speak: (text) => void speaker.speak(text),
      }}
    >
      {children}
    </Context.Provider>
  );
}

/** Déclare au backend les projets et profils autorisés (noms seulement, jamais les chemins). */
async function syncCatalog(api: HweiApi, settings: Settings): Promise<void> {
  try {
    await api.putCatalog(
      settings.projects.map(({ name, description }) => ({ name, description: description ?? null })),
      settings.profiles.map(({ name, description }) => ({ name, description: description ?? null })),
    );
  } catch {
    // réessayé à la prochaine connexion
  }
}

export function useHwei(): HweiContext {
  const context = useContext(Context);
  if (!context) {
    throw new Error("useHwei doit être utilisé dans HweiProvider");
  }
  return context;
}
