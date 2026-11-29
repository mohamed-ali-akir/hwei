import { formatDateTime } from "./format";
import type { MemoryCategory, PendingAction } from "./types";

export const MEMORY_CATEGORY_LABEL: Record<MemoryCategory, string> = {
  PREFERENCE: "Préférence",
  PERSONNE: "Personne",
  PROJET: "Projet",
  ETUDES: "Études",
  AUTRE: "Autre",
};

/** Une ligne à relire avant de confirmer ; `long` pour un texte affiché en entier sur plusieurs lignes. */
export interface ActionDetail {
  label: string;
  value: string;
  long?: boolean;
}

function text(value: unknown): string {
  return typeof value === "string" ? value : "";
}

function host(url: string): string {
  try {
    return new URL(url).host;
  } catch {
    return "";
  }
}

/**
 * Ce qui sera vraiment exécuté, lu dans le contenu de l'action et non dans le résumé : le résumé est
 * écrit pour être court, et seul le contenu dit par exemple les notes d'une tâche ou l'adresse exacte.
 */
export function actionDetails(action: PendingAction): ActionDetail[] {
  const p = action.payload;
  const rows: ActionDetail[] = (() => {
    switch (action.kind) {
      case "mail.send":
        return [
          { label: "À", value: Array.isArray(p.to) ? p.to.map(text).join(", ") : text(p.to) },
          { label: "Objet", value: text(p.subject) },
          { label: "Texte", value: text(p.body), long: true },
        ];
      case "calendar.create_event":
        return [
          { label: "Lieu", value: text(p.location) },
          { label: "Description", value: text(p.description), long: true },
        ];
      case "memory.remember":
        return [
          { label: "Souvenir", value: text(p.fact), long: true },
          { label: "Catégorie", value: MEMORY_CATEGORY_LABEL[text(p.category) as MemoryCategory] ?? text(p.category) },
        ];
      case "task.create":
      case "task.update":
        return [
          { label: "Titre", value: text(p.title) },
          { label: "Échéance", value: formatDateTime(text(p.dueAt)) },
          { label: "Rappel", value: formatDateTime(text(p.remindAt)) },
          { label: "Notes", value: text(p.notes), long: true },
        ];
      case "pc.open_project":
        return [{ label: "Projet", value: text(p.project) }];
      case "pc.run_profile":
        return [{ label: "Profil", value: text(p.profile) }];
      case "pc.open_url": {
        const url = text(p.url);
        return [
          { label: "Site", value: host(url) },
          { label: "Adresse", value: url, long: true },
        ];
      }
      default:
        // memory.forget, task.complete, calendar.delete_event : le résumé nomme déjà l'élément visé.
        return [];
    }
  })();
  return rows.filter((row) => row.value.trim() !== "");
}
