import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { HweiApi } from "../lib/api";
import { DesktopActionRunner } from "../lib/desktopActions";
import { connectEvents } from "../lib/events";
import { executePcAction, isTauri, loadSettings, loadToken, notify, saveSettings, saveToken, type Settings } from "../lib/platform";
import type { PendingAction, Task } from "../lib/types";

export type ConnectionStatus = "loading" | "needs-token" | "offline" | "unauthorized" | "online";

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
}

const Context = createContext<HweiContext | null>(null);

export function HweiProvider({ children }: { children: ReactNode }) {
  const [settings, setSettings] = useState<Settings | null>(null);
  const [token, setToken] = useState<string | null>(null);
  const [status, setStatus] = useState<ConnectionStatus>("loading");
  const [reminder, setReminder] = useState<Task | null>(null);
  const [attempt, setAttempt] = useState(0);
  const listeners = useRef(new Set<ActionListener>());

  useEffect(() => {
    void Promise.all([loadSettings(), loadToken()]).then(([loadedSettings, loadedToken]) => {
      setSettings(loadedSettings);
      setToken(loadedToken);
      if (!loadedToken) {
        setStatus("needs-token");
      }
    });
  }, []);

  const api = useMemo(
    () => (settings && token ? new HweiApi(settings.backendUrl, token) : null),
    [settings?.backendUrl, token],
  );

  // Vérifie la connexion, puis garde le flux d'événements ouvert tant que l'API est la même.
  useEffect(() => {
    if (!api || !settings) {
      return;
    }
    let cancelled = false;
    let stop = () => {};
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
    setToken(next.trim());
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
