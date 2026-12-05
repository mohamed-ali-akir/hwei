// @vitest-environment jsdom
import { act } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { Shell } from "../App";
import { DEFAULT_SETTINGS } from "../lib/platform";
import type { Briefing, ChatEvent, Conversation, Memory, PendingAction, Task } from "../lib/types";
import { ActionCard } from "./ActionCard";
import { BriefingCard } from "./BriefingCard";
import { ChatView } from "./ChatView";
import { MemoryView } from "./MemoryView";
import { SettingsView } from "./SettingsView";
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
  memories: vi.fn(),
  updateMemory: vi.fn(),
  deleteMemory: vi.fn(),
  listConversations: vi.fn(),
  messages: vi.fn(),
  openActions: vi.fn(),
  deleteConversation: vi.fn(),
  chat: vi.fn(),
  googleStatus: vi.fn(),
  usage: vi.fn(),
};

const hwei = {
  api,
  reminder: null,
  status: "online",
  settings: DEFAULT_SETTINGS,
  voiceCommand: null as { id: number; text: string } | null,
  voiceState: "idle",
  voiceNotice: null,
  dismissReminder: vi.fn(),
  onAction: vi.fn(() => () => {}),
  consumeVoiceCommand: vi.fn(),
  speak: vi.fn(),
  updateSettings: vi.fn(),
  updateToken: vi.fn(),
  retry: vi.fn(),
};

vi.mock("../hooks/useHwei", () => ({
  useHwei: () => hwei,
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

  it("garde la tâche saisie quand elle ne peut pas être ajoutée", async () => {
    api.tasks.mockResolvedValue([]);
    api.createTask.mockRejectedValue(new Error("Serveur injoignable"));
    await render(<TasksView />);
    const title = container.querySelector('[aria-label="Intitulé de la tâche"]') as HTMLInputElement;

    await typeIn(title, "Réviser le partiel");
    await click(button("Ajouter"));

    expect(container.querySelector('[role="alert"]')?.textContent).toBe("Serveur injoignable");
    expect(title.value).toBe("Réviser le partiel");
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

/** Saisie comme au clavier : React n'écoute que l'événement « input » posé après la nouvelle valeur. */
async function typeIn(element: Element | null | undefined, value: string) {
  expect(element, "champ introuvable").toBeTruthy();
  const proto = element instanceof HTMLTextAreaElement ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
  await act(async () => {
    Object.getOwnPropertyDescriptor(proto, "value")!.set!.call(element, value);
    element!.dispatchEvent(new Event("input", { bubbles: true }));
  });
}

const MEMORY: Memory = {
  id: "s1",
  content: "Je suis en BTS SIO",
  category: "ETUDES",
  createdAt: "2026-11-30T09:00:00Z",
  updatedAt: "2026-11-30T09:00:00Z",
};

describe("MemoryView", () => {
  it("corrige un souvenir avec le texte saisi, sans les espaces autour, puis recharge la liste", async () => {
    api.memories.mockResolvedValue([MEMORY]);
    api.updateMemory.mockResolvedValue(MEMORY);
    await render(<MemoryView />);

    expect(container.textContent).toContain("Je suis en BTS SIO");

    await click(button("Modifier"));
    await typeIn(container.querySelector('[aria-label="Souvenir"]'), "  Je suis en BTS SIO option SLAM  ");
    await click(button("Enregistrer"));

    expect(api.updateMemory).toHaveBeenCalledWith("s1", "Je suis en BTS SIO option SLAM", "ETUDES");
    expect(api.memories).toHaveBeenCalledTimes(2);
  });

  it("n'oublie un souvenir qu'après la confirmation de l'utilisateur", async () => {
    api.memories.mockResolvedValue([MEMORY]);
    api.deleteMemory.mockResolvedValue(undefined);
    const confirm = vi.spyOn(window, "confirm").mockReturnValue(false);
    await render(<MemoryView />);

    await click(container.querySelector('[aria-label="Oublier : Je suis en BTS SIO"]'));
    expect(confirm).toHaveBeenCalledWith("Oublier « Je suis en BTS SIO » ?");
    expect(api.deleteMemory).not.toHaveBeenCalled();

    confirm.mockReturnValue(true);
    await click(container.querySelector('[aria-label="Oublier : Je suis en BTS SIO"]'));
    expect(api.deleteMemory).toHaveBeenCalledWith("s1");
  });
});

const CONVERSATIONS: Conversation[] = [
  { id: "c1", title: "Révisions", createdAt: "2026-11-30T09:00:00Z", updatedAt: "2026-11-30T09:00:00Z" },
  { id: "c2", title: "Stage", createdAt: "2026-11-30T08:00:00Z", updatedAt: "2026-11-30T08:00:00Z" },
];

/** Réponse datée juste après la question, que la discussion date de l'heure réelle de l'envoi. */
function reply(content: string): ChatEvent {
  const createdAt = new Date(Date.now() + 1000).toISOString();
  return { type: "message", data: { id: `r-${content}`, role: "ASSISTANT", content, agent: "chef", createdAt } };
}

describe("ChatView", () => {
  beforeEach(() => {
    // jsdom ne sait pas faire défiler la discussion.
    Element.prototype.scrollIntoView = vi.fn();
    api.listConversations.mockResolvedValue(CONVERSATIONS);
    api.openActions.mockResolvedValue([]);
    api.briefing.mockResolvedValue(BRIEFING);
    api.messages.mockImplementation(async (id: string) =>
      id === "c2" ? [{ id: "m-c2", role: "USER", content: "Message du stage", agent: null, createdAt: "2026-11-30T08:00:00Z" }] : [],
    );
  });

  async function sendIn(conversation: number, text: string) {
    await click(container.querySelectorAll(".conversation")[conversation]);
    await typeIn(container.querySelector('[aria-label="Message pour Hwei"]'), text);
    await click(button("Envoyer"));
  }

  it("affiche la réponse dans la discussion où la question a été posée", async () => {
    api.chat.mockImplementation(async (_id: string | null, _text: string, onEvent: (e: ChatEvent) => void) => {
      onEvent(reply("Le 12 juin."));
    });
    await render(<ChatView />);

    await sendIn(0, "Quand est l'épreuve ?");

    expect(api.chat).toHaveBeenCalledWith("c1", "Quand est l'épreuve ?", expect.any(Function), expect.any(AbortSignal));
    expect([...container.querySelectorAll(".bubble")].map((b) => b.textContent)).toEqual([
      "Quand est l'épreuve ?",
      "Le 12 juin.",
    ]);
  });

  it("la suite d'une réponse en cours ne s'affiche pas dans la discussion ouverte entre-temps", async () => {
    let emit: (e: ChatEvent) => void = () => {};
    let finish: () => void = () => {};
    api.chat.mockImplementation((_id: string | null, _text: string, onEvent: (e: ChatEvent) => void) => {
      emit = onEvent;
      return new Promise<void>((resolve) => (finish = resolve));
    });
    await render(<ChatView />);
    await sendIn(0, "Quand est l'épreuve ?");

    await click(container.querySelectorAll(".conversation")[1]);
    await act(async () => emit(reply("Le 12 juin.")));
    await act(async () => emit({ type: "error", data: { message: "Erreur de la discussion Révisions" } }));
    await act(async () => finish());

    expect(container.querySelector("li.active")?.textContent).toContain("Stage");
    expect(container.textContent).toContain("Message du stage");
    expect(container.textContent).not.toContain("Le 12 juin.");
    expect(container.textContent).not.toContain("Erreur de la discussion Révisions");
  });

  it("une décision revenue après un changement de discussion n'y fait pas apparaître la carte", async () => {
    const pending = { ...ACTION, conversationId: "c1" };
    api.openActions.mockResolvedValue([pending]);
    let decided: (action: PendingAction) => void = () => {};
    api.approve.mockReturnValue(new Promise<PendingAction>((resolve) => (decided = resolve)));
    await render(<ChatView />);
    await click(container.querySelectorAll(".conversation")[0]);
    await click(button("Confirmer"));

    await click(container.querySelectorAll(".conversation")[1]);
    await act(async () => decided({ ...pending, status: "EXECUTED", result: "Mail envoyé" }));

    expect(container.textContent).toContain("Message du stage");
    expect(container.textContent).not.toContain("Envoyer un mail à Léa");
  });

  it("range les messages par date réelle, quel que soit le nombre de décimales des secondes", async () => {
    // Le backend écrit « 08:00:00Z » quand les millisecondes sont nulles, « 08:00:00.500Z » sinon.
    api.messages.mockResolvedValue([
      { id: "m2", role: "ASSISTANT", content: "Réponse", agent: "chef", createdAt: "2026-11-30T08:00:00.500Z" },
      { id: "m1", role: "USER", content: "Question", agent: null, createdAt: "2026-11-30T08:00:00Z" },
    ]);
    await render(<ChatView />);

    await click(container.querySelectorAll(".conversation")[0]);

    expect([...container.querySelectorAll(".bubble")].map((b) => b.textContent)).toEqual(["Question", "Réponse"]);
  });

  it("l'échec du chargement d'une discussion quittée ne s'affiche pas dans celle ouverte ensuite", async () => {
    let fail: (e: Error) => void = () => {};
    api.messages.mockImplementation((id: string) =>
      id === "c1" ? new Promise((_, reject) => (fail = reject)) : Promise.resolve([]),
    );
    await render(<ChatView />);
    await click(container.querySelectorAll(".conversation")[0]);

    await click(container.querySelectorAll(".conversation")[1]);
    await act(async () => fail(new Error("Discussion Révisions illisible")));

    expect(container.querySelector("li.active")?.textContent).toContain("Stage");
    expect(container.textContent).not.toContain("Discussion Révisions illisible");
  });

  it("ne supprime une discussion qu'après la confirmation de l'utilisateur", async () => {
    api.deleteConversation.mockResolvedValue(undefined);
    const confirm = vi.spyOn(window, "confirm").mockReturnValue(false);
    await render(<ChatView />);

    await click(container.querySelector('[aria-label="Supprimer Stage"]'));
    expect(confirm).toHaveBeenCalledWith("Supprimer la conversation « Stage » ?");
    expect(api.deleteConversation).not.toHaveBeenCalled();

    confirm.mockReturnValue(true);
    await click(container.querySelector('[aria-label="Supprimer Stage"]'));
    expect(api.deleteConversation).toHaveBeenCalledWith("c2");
  });
});

describe("SettingsView", () => {
  beforeEach(() => {
    api.googleStatus.mockResolvedValue({ configured: true, connected: true, email: "etudiant@exemple.fr", connectedAt: null });
    api.usage.mockResolvedValue({ costUsd: 1.5, budgetUsd: 10, requests: 3 });
    hwei.updateSettings.mockReset().mockResolvedValue(undefined);
    hwei.updateToken.mockReset().mockResolvedValue(undefined);
    hwei.retry.mockReset();
  });

  it("affiche le compte Google connecté et le coût du mois", async () => {
    await render(<SettingsView />);

    expect(container.textContent).toContain("Connecté : etudiant@exemple.fr");
    expect(container.textContent).toContain("1.50 $ sur 10.00 $ · 3 appels au modèle");
  });

  it("n'enregistre le jeton que s'il a été saisi, puis vide le champ", async () => {
    await render(<SettingsView />);

    await click(button("Enregistrer"));
    expect(hwei.updateSettings).toHaveBeenCalledWith(DEFAULT_SETTINGS);
    expect(hwei.updateToken).not.toHaveBeenCalled();

    const token = container.querySelector<HTMLInputElement>('input[type="password"]');
    await typeIn(token, "jeton-factice-0123456789abcdef0123456789");
    await click(button("Enregistrer"));

    expect(hwei.updateToken).toHaveBeenCalledWith("jeton-factice-0123456789abcdef0123456789");
    expect(token?.value).toBe("");
    expect(hwei.retry).toHaveBeenCalledTimes(2);
  });

  it("refuse des profils qui ne sont pas une liste JSON, sans rien enregistrer", async () => {
    await render(<SettingsView />);

    await typeIn(container.querySelector('[aria-label="Profils de travail (JSON)"]'), '{"name": "mode dev"}');
    await click(button("Enregistrer les réglages"));

    expect(container.querySelector('[role="status"]')?.textContent).toBe("Profils : Les profils doivent être une liste JSON");
    expect(hwei.updateSettings).not.toHaveBeenCalled();
  });
});

describe("Shell", () => {
  afterEach(() => {
    hwei.voiceCommand = null;
  });

  it("une commande dictée depuis un autre onglet rouvre la discussion et y est envoyée", async () => {
    Element.prototype.scrollIntoView = vi.fn();
    api.listConversations.mockResolvedValue([]);
    api.briefing.mockResolvedValue(BRIEFING);
    api.tasks.mockResolvedValue([]);
    api.chat.mockResolvedValue(undefined);
    hwei.consumeVoiceCommand.mockImplementation(() => {
      hwei.voiceCommand = null;
    });
    await render(<Shell />);
    await click(button("Tâches"));
    expect(container.querySelector('[aria-label="Message pour Hwei"]')).toBeNull();

    hwei.voiceCommand = { id: 1, text: "Ajoute une tâche pour demain" };
    await render(<Shell />);

    expect(container.querySelector('[aria-label="Message pour Hwei"]')).not.toBeNull();
    expect(api.chat).toHaveBeenCalledTimes(1);
    expect(api.chat).toHaveBeenCalledWith(null, "Ajoute une tâche pour demain", expect.any(Function), expect.any(AbortSignal));
  });
});
