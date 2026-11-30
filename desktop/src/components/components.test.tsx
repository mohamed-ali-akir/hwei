// @vitest-environment jsdom
import { act } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { Briefing, PendingAction, Task } from "../lib/types";
import { ActionCard } from "./ActionCard";
import { BriefingCard } from "./BriefingCard";
import { TasksView } from "./TasksView";

// Seul ce que les composants utilisent est simulé : l'API et le contexte de useHwei.
const api = {
  approve: vi.fn(),
  reject: vi.fn(),
  briefing: vi.fn(),
  tasks: vi.fn(),
  createTask: vi.fn(),
  completeTask: vi.fn(),
  reopenTask: vi.fn(),
  deleteTask: vi.fn(),
};

vi.mock("../hooks/useHwei", () => ({
  useHwei: () => ({ api, reminder: null }),
}));

(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

let container: HTMLDivElement;
let root: Root;

async function render(element: React.ReactElement) {
  await act(async () => root.render(element));
}

async function click(element: Element | null | undefined) {
  expect(element, "élément introuvable").toBeTruthy();
  await act(async () => (element as HTMLElement).click());
}

function button(label: string): HTMLButtonElement | undefined {
  return [...container.querySelectorAll("button")].find((b) => b.textContent?.trim() === label);
}

beforeEach(() => {
  Object.values(api).forEach((fn) => fn.mockReset());
  container = document.createElement("div");
  document.body.append(container);
  root = createRoot(container);
});

afterEach(async () => {
  await act(async () => root.unmount());
  container.remove();
  vi.restoreAllMocks();
});

const ACTION: PendingAction = {
  id: "6f1c2a8e-0000-4000-8000-000000000001",
  conversationId: null,
  kind: "mail.send",
  executor: "SERVER",
  summary: "Envoyer un mail à Léa",
  payload: { to: ["lea@example.com"], subject: "Réunion", body: "On se voit à 14 h ?" },
  status: "PENDING",
  result: null,
  createdAt: "2026-11-30T09:00:00Z",
  decidedAt: null,
};

describe("ActionCard", () => {
  it("montre le contenu réel de l'action avant les boutons de décision", async () => {
    await render(<ActionCard action={ACTION} onChange={() => {}} />);

    expect(container.textContent).toContain("Envoyer un mail à Léa");
    expect(container.textContent).toContain("lea@example.com");
    expect(container.textContent).toContain("On se voit à 14 h ?");
    expect(button("Confirmer")).toBeTruthy();
    expect(button("Refuser")).toBeTruthy();
  });

  it("confirme ou refuse auprès du backend et rend l'action mise à jour", async () => {
    const onChange = vi.fn();
    api.approve.mockResolvedValue({ ...ACTION, status: "APPROVED" });
    api.reject.mockResolvedValue({ ...ACTION, status: "REJECTED" });
    await render(<ActionCard action={ACTION} onChange={onChange} />);

    await click(button("Confirmer"));
    await click(button("Refuser"));

    expect(api.approve).toHaveBeenCalledWith(ACTION.id);
    expect(api.reject).toHaveBeenCalledWith(ACTION.id);
    expect(onChange.mock.calls.map(([action]) => action.status)).toEqual(["APPROVED", "REJECTED"]);
  });

  it("affiche l'erreur du backend sans changer l'action", async () => {
    const onChange = vi.fn();
    api.approve.mockRejectedValue(new Error("Action expirée"));
    await render(<ActionCard action={ACTION} onChange={onChange} />);

    await click(button("Confirmer"));

    expect(container.querySelector(".error")?.textContent).toBe("Action expirée");
    expect(onChange).not.toHaveBeenCalled();
  });

  it("une action déjà décidée n'a plus de boutons, seulement son statut et son résultat", async () => {
    await render(<ActionCard action={{ ...ACTION, status: "EXECUTED", result: "Mail envoyé" }} onChange={() => {}} />);

    expect(button("Confirmer")).toBeUndefined();
    expect(container.querySelector(".action-status")?.textContent).toBe("Effectuée · Mail envoyé");
  });
});

const TASK: Task = {
  id: "t1",
  title: "Rendre le dossier",
  notes: null,
  dueAt: null,
  remindAt: null,
  doneAt: null,
  createdAt: "2026-11-30T09:00:00Z",
  updatedAt: "2026-11-30T09:00:00Z",
};

describe("TasksView", () => {
  it("liste les tâches à faire puis les terminées", async () => {
    api.tasks.mockImplementation(async (filter: string) => (filter === "OPEN" ? [TASK] : []));
    await render(<TasksView />);

    expect(container.textContent).toContain("Rendre le dossier");

    await click(container.querySelector('[role="tab"][aria-selected="false"]'));

    expect(api.tasks).toHaveBeenLastCalledWith("DONE");
    expect(container.textContent).toContain("Aucune tâche terminée.");
  });

  it("ne supprime une tâche qu'après la confirmation de l'utilisateur", async () => {
    api.tasks.mockResolvedValue([TASK]);
    api.deleteTask.mockResolvedValue(undefined);
    const confirm = vi.spyOn(window, "confirm").mockReturnValue(false);
    await render(<TasksView />);

    await click(container.querySelector('[aria-label="Supprimer Rendre le dossier"]'));
    expect(confirm).toHaveBeenCalledWith("Supprimer « Rendre le dossier » ?");
    expect(api.deleteTask).not.toHaveBeenCalled();

    confirm.mockReturnValue(true);
    await click(container.querySelector('[aria-label="Supprimer Rendre le dossier"]'));
    expect(api.deleteTask).toHaveBeenCalledWith("t1");
  });

  it("affiche l'erreur quand une tâche ne peut pas être terminée", async () => {
    api.tasks.mockResolvedValue([TASK]);
    api.completeTask.mockRejectedValue(new Error("Serveur injoignable"));
    await render(<TasksView />);

    await click(container.querySelector('[aria-label="Terminer Rendre le dossier"]'));

    expect(api.completeTask).toHaveBeenCalledWith("t1");
    expect(container.querySelector('[role="alert"]')?.textContent).toBe("Serveur injoignable");
  });
});

const BRIEFING: Briefing = {
  date: "2026-11-30",
  events: { items: [], unavailable: "Google n'est pas connecté." },
  tasks: { items: [{ ...TASK, dueAt: "2026-11-30T17:00:00Z" }], unavailable: null },
  unreadMails: { items: [{ id: "m1", from: "Léa", subject: null, unread: true }], unavailable: null },
  summary: null,
  aiAvailable: true,
};

describe("BriefingCard", () => {
  it("affiche chaque section, y compris celles indisponibles, puis le résumé demandé à l'IA", async () => {
    api.briefing.mockImplementation(async (summary: boolean) =>
      summary ? { ...BRIEFING, summary: "Journée calme." } : BRIEFING,
    );
    await render(<BriefingCard />);

    expect(api.briefing).toHaveBeenCalledWith(false);
    expect(container.textContent).toContain("Google n'est pas connecté.");
    expect(container.textContent).toContain("Rendre le dossier");
    expect(container.textContent).toContain("(sans objet)");

    await click(button("Résumer ma journée avec l'IA"));

    expect(api.briefing).toHaveBeenLastCalledWith(true);
    expect(container.querySelector(".briefing-summary")?.textContent).toBe("Journée calme.");
  });

  it("affiche l'erreur si le brief ne peut pas être chargé", async () => {
    api.briefing.mockRejectedValue(new Error("Impossible de joindre le serveur Hwei"));
    await render(<BriefingCard />);

    expect(container.textContent).toBe("Impossible de joindre le serveur Hwei");
  });
});
