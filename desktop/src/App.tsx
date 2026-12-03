import { useEffect, useState } from "react";
import { ChatView } from "./components/ChatView";
import { MemoryView } from "./components/MemoryView";
import { SettingsView } from "./components/SettingsView";
import { TasksView } from "./components/TasksView";
import { HweiProvider, useHwei } from "./hooks/useHwei";
import { formatDateTime } from "./lib/format";

type View = "chat" | "tasks" | "memory" | "settings";

const VIEWS: { id: View; label: string }[] = [
  { id: "chat", label: "Discussion" },
  { id: "tasks", label: "Tâches" },
  { id: "memory", label: "Mémoire" },
  { id: "settings", label: "Réglages" },
];

export function Shell() {
  const { status, reminder, dismissReminder, retry, voiceState, voiceNotice, voiceCommand, settings } = useHwei();
  const [view, setView] = useState<View>("chat");

  // Une commande dictée part dans la discussion : elle doit être affichée pour l'envoyer.
  useEffect(() => {
    if (voiceCommand) {
      setView("chat");
    }
  }, [voiceCommand]);

  // Sans jeton ou avec un jeton refusé, rien ne marche : on ouvre directement les réglages.
  useEffect(() => {
    if (status === "needs-token" || status === "unauthorized") {
      setView("settings");
    }
  }, [status]);

  return (
    <div className="app">
      <nav className="nav" aria-label="Navigation principale">
        <span className="logo">Hwei</span>
        {VIEWS.map((v) => (
          <button key={v.id} type="button" className={view === v.id ? "active" : ""} aria-current={view === v.id}
            onClick={() => setView(v.id)}>
            {v.label}
          </button>
        ))}
        {settings.voice.mode !== "off" && (
          <span className={`voice voice--${voiceState}`} role="status" aria-live="polite">
            {voiceState === "listening"
              ? "🎙️ Je t'écoute…"
              : voiceState === "transcribing"
                ? "🎙️ Je transcris…"
                : settings.voice.mode === "wakeWord"
                  ? "🎙️ « Hey Hwei »"
                  : `🎙️ ${settings.voice.pushToTalkShortcut}`}
          </span>
        )}
        <span className={`dot dot--${status}`} title={status} />
      </nav>

      {status === "offline" && (
        <div className="banner" role="alert">
          Le serveur Hwei ne répond pas. Reconnexion automatique en cours…
          <button type="button" className="link" onClick={retry}>Réessayer maintenant</button>
        </div>
      )}

      {voiceNotice && (
        <div className="banner banner--voice" role="status">
          {voiceNotice}
        </div>
      )}

      {reminder && (
        <div className="banner banner--reminder" role="alert">
          ⏰ Rappel : <strong>{reminder.title}</strong>
          {reminder.dueAt && <span className="muted"> (échéance {formatDateTime(reminder.dueAt)})</span>}
          <button type="button" className="link" onClick={dismissReminder}>OK</button>
        </div>
      )}

      <main className="main">
        {view === "chat" && <ChatView />}
        {view === "tasks" && <TasksView />}
        {view === "memory" && <MemoryView />}
        {view === "settings" && <SettingsView />}
      </main>
    </div>
  );
}

export default function App() {
  return (
    <HweiProvider>
      <Shell />
    </HweiProvider>
  );
}
