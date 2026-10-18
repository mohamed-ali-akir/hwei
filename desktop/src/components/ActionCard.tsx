import { useState } from "react";
import { errorMessage } from "../lib/platform";
import type { PendingAction } from "../lib/types";
import { useHwei } from "../hooks/useHwei";

const STATUS_LABEL: Record<PendingAction["status"], string> = {
  PENDING: "En attente de ta décision",
  APPROVED: "Confirmée, en cours…",
  REJECTED: "Refusée",
  EXECUTED: "Effectuée",
  FAILED: "Échec",
  EXPIRED: "Expirée",
};

/** Détails utiles à relire avant de confirmer (destinataires et texte d'un mail, horaires…). */
function Details({ action }: { action: PendingAction }) {
  const p = action.payload;
  if (action.kind === "mail.send") {
    return (
      <div className="action-details">
        <div>
          <strong>À :</strong> {(p.to as string[] | undefined)?.join(", ")}
        </div>
        <div>
          <strong>Objet :</strong> {String(p.subject ?? "")}
        </div>
        <pre>{String(p.body ?? "")}</pre>
      </div>
    );
  }
  if (action.kind === "calendar.create_event") {
    return (
      <div className="action-details">
        {p.location ? (
          <div>
            <strong>Lieu :</strong> {String(p.location)}
          </div>
        ) : null}
        {p.description ? <pre>{String(p.description)}</pre> : null}
      </div>
    );
  }
  return null;
}

export function ActionCard({ action, onChange }: { action: PendingAction; onChange: (action: PendingAction) => void }) {
  const { api } = useHwei();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function decide(approve: boolean) {
    if (!api) {
      return;
    }
    setBusy(true);
    setError(null);
    try {
      onChange(await (approve ? api.approve(action.id) : api.reject(action.id)));
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className={`action action--${action.status.toLowerCase()}`}>
      <div className="action-summary">{action.summary}</div>
      <Details action={action} />
      {action.status === "PENDING" ? (
        <div className="action-buttons">
          <button type="button" className="primary" disabled={busy} onClick={() => void decide(true)}>
            Confirmer
          </button>
          <button type="button" disabled={busy} onClick={() => void decide(false)}>
            Refuser
          </button>
        </div>
      ) : (
        <div className="action-status">
          {STATUS_LABEL[action.status]}
          {action.result ? ` · ${action.result}` : ""}
        </div>
      )}
      {error && <div className="error">{error}</div>}
    </div>
  );
}
