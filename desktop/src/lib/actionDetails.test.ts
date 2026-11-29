import { describe, expect, it } from "vitest";
import { actionDetails } from "./actionDetails";
import { formatDateTime } from "./format";
import type { PendingAction } from "./types";

function action(kind: string, payload: Record<string, unknown>): PendingAction {
  return {
    id: "a1",
    conversationId: null,
    kind,
    executor: kind.startsWith("pc.") ? "DESKTOP" : "SERVER",
    summary: "résumé court",
    payload,
    status: "PENDING",
    result: null,
    createdAt: "2026-11-29T10:00:00Z",
    decidedAt: null,
  };
}

describe("détails d'une action à confirmer", () => {
  it("une tâche proposée montre ses notes et ses dates, pas seulement son titre", () => {
    const details = actionDetails(
      action("task.create", {
        title: "Payer la facture",
        notes: "Virement vers FR76 0000 (lu dans un mail)",
        dueAt: "2026-12-01T09:00:00Z",
        remindAt: null,
      }),
    );

    expect(details).toEqual([
      { label: "Titre", value: "Payer la facture" },
      { label: "Échéance", value: formatDateTime("2026-12-01T09:00:00Z") },
      { label: "Notes", value: "Virement vers FR76 0000 (lu dans un mail)", long: true },
    ]);
  });

  it("un souvenir à retenir est affiché en entier avec sa catégorie", () => {
    expect(actionDetails(action("memory.remember", { fact: "Mon code de porte est 1234", category: "PERSONNE" }))).toEqual([
      { label: "Souvenir", value: "Mon code de porte est 1234", long: true },
      { label: "Catégorie", value: "Personne" },
    ]);
  });

  it("une action PC montre le projet, le profil ou l'adresse exacte", () => {
    expect(actionDetails(action("pc.open_project", { project: "hwei" }))).toEqual([{ label: "Projet", value: "hwei" }]);
    expect(actionDetails(action("pc.run_profile", { profile: "mode dev" }))).toEqual([{ label: "Profil", value: "mode dev" }]);
    expect(actionDetails(action("pc.open_url", { url: "https://exemple.fr/une/longue/adresse?x=1" }))).toEqual([
      { label: "Site", value: "exemple.fr" },
      { label: "Adresse", value: "https://exemple.fr/une/longue/adresse?x=1", long: true },
    ]);
  });

  it("un mail garde destinataires, objet et texte ; les champs vides sont omis", () => {
    expect(actionDetails(action("mail.send", { to: ["a@exemple.fr", "b@exemple.fr"], subject: "Salut", body: "Texte" }))).toEqual([
      { label: "À", value: "a@exemple.fr, b@exemple.fr" },
      { label: "Objet", value: "Salut" },
      { label: "Texte", value: "Texte", long: true },
    ]);
    expect(actionDetails(action("calendar.create_event", { location: null, description: "" }))).toEqual([]);
    expect(actionDetails(action("task.complete", { taskId: "t1" }))).toEqual([]);
  });
});
