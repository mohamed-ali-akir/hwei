import { useCallback, useEffect, useState } from "react";
import { useHwei } from "../hooks/useHwei";
import { formatDateTime } from "../lib/format";
import { errorMessage } from "../lib/platform";
import type { Memory, MemoryCategory } from "../lib/types";

const CATEGORIES: Record<MemoryCategory, string> = {
  PREFERENCE: "Préférence",
  PERSONNE: "Personne",
  PROJET: "Projet",
  ETUDES: "Études",
  AUTRE: "Autre",
};

/** « Ce que Hwei sait de moi » : tout est visible, modifiable et supprimable. */
export function MemoryView() {
  const { api } = useHwei();
  const [memories, setMemories] = useState<Memory[]>([]);
  const [editing, setEditing] = useState<{ id: string; content: string; category: MemoryCategory } | null>(null);
  const [error, setError] = useState<string | null>(null);

  const refresh = useCallback(() => {
    api?.memories().then(setMemories, (e) => setError(errorMessage(e)));
  }, [api]);

  useEffect(refresh, [refresh]);

  async function run(operation: () => Promise<unknown>) {
    setError(null);
    try {
      await operation();
      setEditing(null);
      refresh();
    } catch (e) {
      setError(errorMessage(e));
    }
  }

  return (
    <div className="page">
      <header className="page-header">
        <h1>Ce que Hwei sait de toi</h1>
      </header>
      <p className="muted">
        Hwei retient les faits durables que tu lui confies pour mieux t'aider. Tu peux les corriger ou les supprimer à
        tout moment ; dis-lui aussi « oublie que… ».
      </p>
      {error && <div className="error" role="alert">{error}</div>}
      <ul className="list">
        {memories.length === 0 && <li className="muted">Hwei ne sait encore rien de toi.</li>}
        {memories.map((memory) =>
          editing?.id === memory.id ? (
            <li key={memory.id} className="list-item editing">
              <select
                value={editing.category}
                onChange={(e) => setEditing({ ...editing, category: e.target.value as MemoryCategory })}
                aria-label="Catégorie"
              >
                {Object.entries(CATEGORIES).map(([value, label]) => (
                  <option key={value} value={value}>{label}</option>
                ))}
              </select>
              <input
                value={editing.content}
                maxLength={500}
                onChange={(e) => setEditing({ ...editing, content: e.target.value })}
                aria-label="Souvenir"
              />
              <button type="button" className="primary" disabled={!editing.content.trim()}
                onClick={() => void run(() => api!.updateMemory(memory.id, editing.content.trim(), editing.category))}>
                Enregistrer
              </button>
              <button type="button" onClick={() => setEditing(null)}>Annuler</button>
            </li>
          ) : (
            <li key={memory.id} className="list-item">
              <span className="tag">{CATEGORIES[memory.category]}</span>
              <div className="list-content">
                <div>{memory.content}</div>
                <div className="muted small">{formatDateTime(memory.updatedAt)}</div>
              </div>
              <button type="button" onClick={() => setEditing({ id: memory.id, content: memory.content, category: memory.category })}>
                Modifier
              </button>
              <button type="button" className="icon" aria-label={`Oublier : ${memory.content}`}
                onClick={() => void run(() => api!.deleteMemory(memory.id))}>
                ×
              </button>
            </li>
          ),
        )}
      </ul>
    </div>
  );
}
