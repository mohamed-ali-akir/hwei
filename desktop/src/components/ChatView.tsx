import { useCallback, useEffect, useRef, useState, type FormEvent, type KeyboardEvent } from "react";
import { useHwei } from "../hooks/useHwei";
import { formatDateTime } from "../lib/format";
import { errorMessage } from "../lib/platform";
import type { Conversation, Message, PendingAction } from "../lib/types";
import { ActionCard } from "./ActionCard";
import { BriefingCard } from "./BriefingCard";

type TimelineItem =
  | { kind: "message"; at: string; message: Message }
  | { kind: "action"; at: string; action: PendingAction }
  | { kind: "error"; at: string; text: string };

const FINAL_STATUSES = new Set(["EXECUTED", "FAILED", "REJECTED"]);

export function ChatView() {
  const { api, onAction, status, settings, voiceCommand, consumeVoiceCommand, speak } = useHwei();
  const [conversations, setConversations] = useState<Conversation[]>([]);
  const [currentId, setCurrentId] = useState<string | null>(null);
  const [messages, setMessages] = useState<Message[]>([]);
  const [actions, setActions] = useState<Map<string, PendingAction>>(new Map());
  const [errors, setErrors] = useState<{ at: string; text: string }[]>([]);
  const [progress, setProgress] = useState<string | null>(null);
  const [input, setInput] = useState("");
  const [sending, setSending] = useState(false);
  const currentRef = useRef<string | null>(null);
  const endRef = useRef<HTMLDivElement>(null);
  const abortRef = useRef<AbortController | null>(null);

  currentRef.current = currentId;

  const refreshConversations = useCallback(() => {
    api?.listConversations().then(setConversations, () => {});
  }, [api]);

  const loadConversation = useCallback(
    async (id: string | null) => {
      setCurrentId(id);
      setErrors([]);
      setProgress(null);
      if (!api || !id) {
        setMessages([]);
        setActions(new Map());
        return;
      }
      try {
        const [loaded, open] = await Promise.all([api.messages(id), api.openActions()]);
        if (currentRef.current !== id) {
          return; // l'utilisateur a changé de conversation entre-temps
        }
        setMessages(loaded);
        setActions(new Map(open.filter((a) => a.conversationId === id).map((a) => [a.id, a])));
      } catch (e) {
        if (currentRef.current === id) {
          setErrors([{ at: new Date().toISOString(), text: errorMessage(e) }]);
        }
      }
    },
    [api],
  );

  useEffect(refreshConversations, [refreshConversations, status]);

  // Mises à jour poussées par le backend (action confirmée ailleurs, exécutée, expirée…).
  useEffect(
    () =>
      onAction((action) => {
        if (action.conversationId !== currentRef.current) {
          return;
        }
        setActions((previous) => new Map(previous).set(action.id, action));
        if (FINAL_STATUSES.has(action.status) && api && action.conversationId) {
          // Le backend a ajouté un compte rendu dans la conversation.
          api.messages(action.conversationId).then((loaded) => {
            if (currentRef.current === action.conversationId) {
              setMessages(loaded);
            }
          }, () => {});
        }
      }),
    [onAction, api],
  );

  useEffect(() => {
    endRef.current?.scrollIntoView({ behavior: "smooth", block: "end" });
  }, [messages, actions, progress, errors]);

  useEffect(() => () => abortRef.current?.abort(), []);

  // Une commande dictée (« Hey Hwei… » ou appui pour parler) part directement dans la discussion.
  useEffect(() => {
    if (voiceCommand && api && !sending) {
      consumeVoiceCommand(voiceCommand.id);
      void send(undefined, voiceCommand.text, true);
    }
  }, [voiceCommand, api, sending]);

  async function send(event?: FormEvent, dictated?: string, spoken = false) {
    event?.preventDefault();
    const text = (dictated ?? input).trim();
    if (!api || !text || sending) {
      return;
    }
    const now = new Date().toISOString();
    if (dictated === undefined) {
      setInput("");
    }
    setSending(true);
    setProgress("Hwei réfléchit…");
    setMessages((previous) => [
      ...previous,
      { id: `local-${now}`, role: "USER", content: text, agent: null, createdAt: now },
    ]);
    const controller = new AbortController();
    abortRef.current = controller;
    // Conversation de ce flux : si l'utilisateur en ouvre une autre pendant la réponse,
    // la suite du flux ne doit ni s'afficher dans celle-ci ni l'y ramener.
    let streamConversation = currentRef.current;
    const visible = () => currentRef.current === streamConversation;
    try {
      await api.chat(
        streamConversation,
        text,
        (e) => {
          switch (e.type) {
            case "conversation":
              if (visible() && currentRef.current !== e.data.id) {
                currentRef.current = e.data.id;
                setCurrentId(e.data.id);
              }
              streamConversation = e.data.id;
              break;
            case "progress":
              if (visible()) {
                setProgress(`${e.data.agent} : ${e.data.detail}`);
              }
              break;
            case "action":
              if (visible()) {
                setActions((previous) => new Map(previous).set(e.data.id, e.data));
              }
              break;
            case "message":
              if (visible()) {
                setMessages((previous) => [...previous, e.data]);
              }
              if (spoken && settings.voice.speakReplies) {
                speak(e.data.content);
              }
              break;
            case "error":
              if (visible()) {
                setErrors((previous) => [...previous, { at: new Date().toISOString(), text: e.data.message }]);
              }
              break;
            case "done":
              break;
          }
        },
        controller.signal,
      );
    } catch (e) {
      if (!(e instanceof DOMException && e.name === "AbortError") && visible()) {
        setErrors((previous) => [...previous, { at: new Date().toISOString(), text: errorMessage(e) }]);
      }
    } finally {
      setSending(false);
      setProgress(null);
      refreshConversations();
    }
  }

  function onKeyDown(event: KeyboardEvent<HTMLTextAreaElement>) {
    if (event.key === "Enter" && !event.shiftKey && !event.nativeEvent.isComposing) {
      event.preventDefault();
      void send();
    }
  }

  async function remove(conversation: Conversation) {
    if (!api || !window.confirm(`Supprimer la conversation « ${conversation.title} » ?`)) {
      return;
    }
    try {
      await api.deleteConversation(conversation.id);
      if (currentId === conversation.id) {
        void loadConversation(null);
      }
      refreshConversations();
    } catch (e) {
      setErrors([{ at: new Date().toISOString(), text: errorMessage(e) }]);
    }
  }

  // Triées comme dates : en texte, « 08:00:00.500Z » passerait avant « 08:00:00Z ».
  const timeline: TimelineItem[] = [
    ...messages.map((message): TimelineItem => ({ kind: "message", at: message.createdAt, message })),
    ...[...actions.values()].map((action): TimelineItem => ({ kind: "action", at: action.createdAt, action })),
    ...errors.map((error): TimelineItem => ({ kind: "error", at: error.at, text: error.text })),
  ].sort((a, b) => Date.parse(a.at) - Date.parse(b.at));

  return (
    <div className="chat">
      <aside className="conversations">
        <button type="button" className="primary new-conversation" onClick={() => void loadConversation(null)}>
          Nouvelle discussion
        </button>
        <ul>
          {conversations.map((conversation) => (
            <li key={conversation.id} className={conversation.id === currentId ? "active" : ""}>
              <button type="button" className="conversation" onClick={() => void loadConversation(conversation.id)}>
                <span className="conversation-title">{conversation.title}</span>
                <span className="muted small">{formatDateTime(conversation.updatedAt)}</span>
              </button>
              <button
                type="button"
                className="icon"
                aria-label={`Supprimer ${conversation.title}`}
                onClick={() => void remove(conversation)}
              >
                ×
              </button>
            </li>
          ))}
        </ul>
      </aside>

      <section className="thread">
        <div className="messages" aria-live="polite">
          {timeline.length === 0 && <BriefingCard />}
          {timeline.map((item) => {
            if (item.kind === "message") {
              const m = item.message;
              return (
                <div key={m.id} className={`bubble bubble--${m.role === "USER" ? "user" : "hwei"}`}>
                  {m.content}
                </div>
              );
            }
            if (item.kind === "action") {
              return (
                <ActionCard
                  key={item.action.id}
                  action={item.action}
                  onChange={(updated) => {
                    // L'utilisateur a pu changer de discussion pendant l'attente : la carte ne s'affiche que chez elle.
                    if (updated.conversationId === currentRef.current) {
                      setActions((previous) => new Map(previous).set(updated.id, updated));
                    }
                  }}
                />
              );
            }
            return (
              <div key={`error-${item.at}`} className="bubble bubble--error" role="alert">
                {item.text}
              </div>
            );
          })}
          {progress && <div className="progress">{progress}</div>}
          <div ref={endRef} />
        </div>

        <form className="prompt" onSubmit={(e) => void send(e)}>
          <textarea
            autoFocus
            rows={2}
            value={input}
            onChange={(e) => setInput(e.target.value)}
            onKeyDown={onKeyDown}
            maxLength={8000}
            placeholder={status === "online" ? "Demande quelque chose à Hwei…" : "Serveur Hwei hors ligne"}
            aria-label="Message pour Hwei"
          />
          <button type="submit" className="primary" disabled={sending || !input.trim() || !api}>
            Envoyer
          </button>
        </form>
      </section>
    </div>
  );
}
