import { useCallback, useEffect, useState, type FormEvent } from "react";
import { useHwei } from "../hooks/useHwei";
import { formatDateTime, fromLocalInput, isOverdue } from "../lib/format";
import { errorMessage } from "../lib/platform";
import type { Task } from "../lib/types";

export function TasksView() {
  const { api, reminder } = useHwei();
  const [filter, setFilter] = useState<"OPEN" | "DONE">("OPEN");
  const [tasks, setTasks] = useState<Task[]>([]);
  const [title, setTitle] = useState("");
  const [due, setDue] = useState("");
  const [remind, setRemind] = useState("");
  const [error, setError] = useState<string | null>(null);

  const refresh = useCallback(() => {
    api?.tasks(filter).then(setTasks, (e) => setError(errorMessage(e)));
  }, [api, filter]);

  useEffect(refresh, [refresh, reminder]);

  /** @returns vrai si l'opération a réussi */
  async function run(operation: () => Promise<unknown>): Promise<boolean> {
    setError(null);
    try {
      await operation();
      refresh();
      return true;
    } catch (e) {
      setError(errorMessage(e));
      return false;
    }
  }

  async function create(event: FormEvent) {
    event.preventDefault();
    if (!api || !title.trim()) {
      return;
    }
    const created = await run(() =>
      api.createTask({ title: title.trim(), dueAt: fromLocalInput(due), remindAt: fromLocalInput(remind) }),
    );
    if (!created) {
      return; // la saisie reste là pour réessayer
    }
    setTitle("");
    setDue("");
    setRemind("");
  }

  return (
    <div className="page">
      <header className="page-header">
        <h1>Tâches</h1>
        <div className="tabs" role="tablist">
          <button type="button" role="tab" aria-selected={filter === "OPEN"} onClick={() => setFilter("OPEN")}>
            À faire
          </button>
          <button type="button" role="tab" aria-selected={filter === "DONE"} onClick={() => setFilter("DONE")}>
            Terminées
          </button>
        </div>
      </header>

      {filter === "OPEN" && (
        <form className="task-form" onSubmit={(e) => void create(e)}>
          <input value={title} onChange={(e) => setTitle(e.target.value)} placeholder="Nouvelle tâche" maxLength={300}
            aria-label="Intitulé de la tâche" />
          <label>
            Échéance
            <input type="datetime-local" value={due} onChange={(e) => setDue(e.target.value)} />
          </label>
          <label>
            Rappel
            <input type="datetime-local" value={remind} onChange={(e) => setRemind(e.target.value)} />
          </label>
          <button type="submit" className="primary" disabled={!title.trim()}>
            Ajouter
          </button>
        </form>
      )}

      {error && <div className="error" role="alert">{error}</div>}

      <ul className="list">
        {tasks.length === 0 && <li className="muted">{filter === "OPEN" ? "Rien à faire. 🎉" : "Aucune tâche terminée."}</li>}
        {tasks.map((task) => (
          <li key={task.id} className="list-item">
            <input
              type="checkbox"
              checked={task.doneAt !== null}
              aria-label={task.doneAt ? `Rouvrir ${task.title}` : `Terminer ${task.title}`}
              onChange={() => void run(() => (task.doneAt ? api!.reopenTask(task.id) : api!.completeTask(task.id)))}
            />
            <div className="list-content">
              <div className={task.doneAt ? "done" : ""}>{task.title}</div>
              <div className="muted small">
                {task.dueAt && (
                  <span className={!task.doneAt && isOverdue(task.dueAt) ? "overdue" : ""}>
                    Échéance {formatDateTime(task.dueAt)}
                  </span>
                )}
                {task.remindAt && <span> · Rappel {formatDateTime(task.remindAt)}</span>}
                {task.notes && <span> · {task.notes}</span>}
              </div>
            </div>
            <button
              type="button"
              className="icon"
              aria-label={`Supprimer ${task.title}`}
              onClick={() => window.confirm(`Supprimer « ${task.title} » ?`) && void run(() => api!.deleteTask(task.id))}
            >
              ×
            </button>
          </li>
        ))}
      </ul>
    </div>
  );
}
