import { useState } from "react";
import { actionDetails } from "../lib/actionDetails";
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

/** Détails utiles à relire avant de confirmer (destinataires et texte d'un mail, notes d'une tâche, adresse…). */
function Details({ action }: { action: PendingAction }) {
  const details = actionDetails(action);
  if (details.length === 0) {
    return null;
  }
  return (
    <div className="action-details">
      {details.map(({ label, value, long }) =>
        long ? (
          <div key={label}>
            <strong>{label} :</strong>
            <pre>{value}</pre>
          </div>
        ) : (
          <div key={label}>
            <strong>{label} :</strong> {value}
          </div>
        ),
      )}
    </div>
  );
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
