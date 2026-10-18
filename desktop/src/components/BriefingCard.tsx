import { useEffect, useState } from "react";
import { useHwei } from "../hooks/useHwei";
import { formatDateTime, formatDay, formatTime, isOverdue } from "../lib/format";
import { errorMessage } from "../lib/platform";
import type { Briefing } from "../lib/types";

export function BriefingCard() {
  const { api } = useHwei();
  const [briefing, setBriefing] = useState<Briefing | null>(null);
  const [loadingSummary, setLoadingSummary] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!api) {
      return;
    }
    api.briefing(false).then(setBriefing, (e) => setError(errorMessage(e)));
  }, [api]);

  async function summarize() {
    if (!api) {
      return;
    }
    setLoadingSummary(true);
    try {
      setBriefing(await api.briefing(true));
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setLoadingSummary(false);
    }
  }

  if (error) {
    return <div className="briefing error">{error}</div>;
  }
  if (!briefing) {
    return <div className="briefing muted">Préparation du brief…</div>;
  }

  return (
    <section className="briefing">
      <h2>{formatDay(briefing.date)}</h2>
      {briefing.summary ? (
        <p className="briefing-summary">{briefing.summary}</p>
      ) : briefing.aiAvailable ? (
        <button type="button" className="link" disabled={loadingSummary} onClick={() => void summarize()}>
          {loadingSummary ? "Rédaction du résumé…" : "Résumer ma journée avec l'IA"}
        </button>
      ) : null}
      <div className="briefing-grid">
        <div>
          <h3>Agenda</h3>
          {briefing.events.unavailable ? (
            <p className="muted">{briefing.events.unavailable}</p>
          ) : briefing.events.items.length === 0 ? (
            <p className="muted">Rien de prévu.</p>
          ) : (
            <ul>
              {briefing.events.items.map((event) => (
                <li key={event.id}>
                  <span className="muted">{event.start ? formatTime(event.start) : "Journée"}</span> {event.title}
                </li>
              ))}
            </ul>
          )}
        </div>
        <div>
          <h3>À faire</h3>
          {briefing.tasks.unavailable ? (
            <p className="muted">{briefing.tasks.unavailable}</p>
          ) : briefing.tasks.items.length === 0 ? (
            <p className="muted">Aucune échéance aujourd'hui.</p>
          ) : (
            <ul>
              {briefing.tasks.items.map((task) => (
                <li key={task.id} className={isOverdue(task.dueAt) ? "overdue" : ""}>
                  {task.title} <span className="muted">{formatDateTime(task.dueAt)}</span>
                </li>
              ))}
            </ul>
          )}
        </div>
        <div>
          <h3>Mails non lus</h3>
          {briefing.unreadMails.unavailable ? (
            <p className="muted">{briefing.unreadMails.unavailable}</p>
          ) : briefing.unreadMails.items.length === 0 ? (
            <p className="muted">Boîte de réception à jour.</p>
          ) : (
            <ul>
              {briefing.unreadMails.items.map((mail) => (
                <li key={mail.id}>
                  <strong>{mail.subject || "(sans objet)"}</strong>
                  <div className="muted">{mail.from}</div>
                </li>
              ))}
            </ul>
          )}
        </div>
      </div>
    </section>
  );
}
