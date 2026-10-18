import { FormEvent, useEffect, useRef, useState } from "react";
import { isBackendUp, sendMessage } from "./api";

interface Message {
  id: number;
  from: "user" | "hwei";
  text: string;
}

export default function App() {
  const [messages, setMessages] = useState<Message[]>([]);
  const [input, setInput] = useState("");
  const [pending, setPending] = useState(false);
  const [online, setOnline] = useState<boolean | null>(null);
  const nextId = useRef(0);

  useEffect(() => {
    const check = () => isBackendUp().then(setOnline);
    check();
    const timer = setInterval(check, 10_000);
    return () => clearInterval(timer);
  }, []);

  const push = (from: Message["from"], text: string) =>
    setMessages((previous) => [...previous, { id: nextId.current++, from, text }]);

  async function handleSubmit(event: FormEvent) {
    event.preventDefault();
    const message = input.trim();
    if (!message || pending) return;

    push("user", message);
    setInput("");
    setPending(true);
    try {
      const response = await sendMessage(message);
      push("hwei", response.reply);
    } catch (error) {
      push("hwei", error instanceof Error ? error.message : "Erreur inconnue");
    } finally {
      setPending(false);
    }
  }

  return (
    <main className="shell">
      <header className="header">
        <span className="logo">Hwei</span>
        <span className={`status status--${online === null ? "unknown" : online ? "on" : "off"}`}>
          {online === null ? "Connexion…" : online ? "En ligne" : "Serveur injoignable"}
        </span>
      </header>

      <section className="messages" aria-live="polite">
        {messages.length === 0 && <p className="empty">Demande-moi quelque chose.</p>}
        {messages.map((m) => (
          <p key={m.id} className={`bubble bubble--${m.from}`}>
            {m.text}
          </p>
        ))}
        {pending && <p className="bubble bubble--hwei bubble--pending">Hwei réfléchit…</p>}
      </section>

      <form className="prompt" onSubmit={handleSubmit}>
        <input
          autoFocus
          value={input}
          onChange={(e) => setInput(e.target.value)}
          placeholder="Qu'est-ce que j'ai demain ?"
          aria-label="Message pour Hwei"
        />
        <button type="submit" disabled={pending || !input.trim()}>
          Envoyer
        </button>
      </form>
    </main>
  );
}
