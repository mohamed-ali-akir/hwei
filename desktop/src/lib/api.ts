import { readSse } from "./sse";
import type {
  Briefing,
  ChatEvent,
  Conversation,
  GoogleStatus,
  Memory,
  MemoryCategory,
  Message,
  MonthlyUsage,
  PendingAction,
  Task,
  TaskDraft,
} from "./types";

/** Erreur de l'API, avec le message lisible du ProblemDetail renvoyé par le backend. */
export class ApiError extends Error {
  constructor(
    message: string,
    readonly status: number,
  ) {
    super(message);
    this.name = "ApiError";
  }
}

const NETWORK_ERROR = "Impossible de joindre le serveur Hwei. Est-il lancé ?";

type Fetch = typeof fetch;

export interface CatalogEntry {
  name: string;
  description?: string | null;
}

export class HweiApi {
  /**
   * @param token jeton Bearer à joindre ; `null` dans l'appli, où la partie native le joint elle-même
   *   (voir nativeFetch.ts) et où `baseUrl` reste vide.
   */
  constructor(
    private readonly baseUrl: string,
    private readonly token: string | null,
    private readonly fetchFn: Fetch = (...args) => fetch(...args),
  ) {}

  // --- Conversations et chat ---

  listConversations(): Promise<Conversation[]> {
    return this.json("GET", "/api/v1/conversations?limit=50");
  }

  messages(conversationId: string): Promise<Message[]> {
    return this.json("GET", `/api/v1/conversations/${encodeURIComponent(conversationId)}/messages`);
  }

  deleteConversation(conversationId: string): Promise<void> {
    return this.json("DELETE", `/api/v1/conversations/${encodeURIComponent(conversationId)}`);
  }

  /** Envoie un message et appelle {@link onEvent} au fil de la réponse, jusqu'à l'événement `done`. */
  async chat(
    conversationId: string | null,
    message: string,
    onEvent: (event: ChatEvent) => void,
    signal?: AbortSignal,
  ): Promise<void> {
    const response = await this.request("POST", "/api/v1/chat", { conversationId, message }, "text/event-stream", signal);
    if (!response.body) {
      throw new ApiError("Réponse vide du serveur", response.status);
    }
    await readSse(response.body, ({ event, data }) => {
      onEvent({ type: event, data: JSON.parse(data) } as ChatEvent);
    });
  }

  // --- Actions ---

  openActions(): Promise<PendingAction[]> {
    return this.json("GET", "/api/v1/actions");
  }

  desktopApprovedActions(): Promise<PendingAction[]> {
    return this.json("GET", "/api/v1/actions?desktopApproved=true");
  }

  approve(id: string): Promise<PendingAction> {
    return this.json("POST", `/api/v1/actions/${encodeURIComponent(id)}/approve`);
  }

  reject(id: string): Promise<PendingAction> {
    return this.json("POST", `/api/v1/actions/${encodeURIComponent(id)}/reject`);
  }

  reportResult(id: string, success: boolean, detail: string): Promise<PendingAction> {
    return this.json("POST", `/api/v1/actions/${encodeURIComponent(id)}/result`, {
      success,
      detail: detail.slice(0, 4000),
    });
  }

  // --- Tâches ---

  tasks(filter: "OPEN" | "DONE" = "OPEN"): Promise<Task[]> {
    return this.json("GET", `/api/v1/tasks?filter=${filter}`);
  }

  createTask(draft: TaskDraft): Promise<Task> {
    return this.json("POST", "/api/v1/tasks", draft);
  }

  updateTask(id: string, draft: TaskDraft): Promise<Task> {
    return this.json("PUT", `/api/v1/tasks/${encodeURIComponent(id)}`, draft);
  }

  completeTask(id: string): Promise<Task> {
    return this.json("POST", `/api/v1/tasks/${encodeURIComponent(id)}/complete`);
  }

  reopenTask(id: string): Promise<Task> {
    return this.json("POST", `/api/v1/tasks/${encodeURIComponent(id)}/reopen`);
  }

  deleteTask(id: string): Promise<void> {
    return this.json("DELETE", `/api/v1/tasks/${encodeURIComponent(id)}`);
  }

  // --- Mémoire ---

  memories(): Promise<Memory[]> {
    return this.json("GET", "/api/v1/memories");
  }

  updateMemory(id: string, content: string, category: MemoryCategory): Promise<Memory> {
    return this.json("PUT", `/api/v1/memories/${encodeURIComponent(id)}`, { content, category });
  }

  deleteMemory(id: string): Promise<void> {
    return this.json("DELETE", `/api/v1/memories/${encodeURIComponent(id)}`);
  }

  // --- Divers ---

  briefing(summary: boolean): Promise<Briefing> {
    return this.json("GET", `/api/v1/briefing?summary=${summary}`);
  }

  usage(): Promise<MonthlyUsage> {
    return this.json("GET", "/api/v1/usage");
  }

  googleStatus(): Promise<GoogleStatus> {
    return this.json("GET", "/api/v1/integrations/google");
  }

  googleConnect(): Promise<{ authorizationUrl: string }> {
    return this.json("POST", "/api/v1/integrations/google/connect");
  }

  googleDisconnect(): Promise<void> {
    return this.json("DELETE", "/api/v1/integrations/google");
  }

  putCatalog(projects: CatalogEntry[], profiles: CatalogEntry[]): Promise<unknown> {
    return this.json("PUT", "/api/v1/pc/catalog", { projects, profiles });
  }

  /** Vérifie que le serveur répond et que le jeton est accepté. */
  async ping(): Promise<"ok" | "unauthorized" | "offline"> {
    try {
      await this.json("GET", "/api/v1/usage");
      return "ok";
    } catch (error) {
      return error instanceof ApiError && error.status === 401 ? "unauthorized" : "offline";
    }
  }

  /** Flux d'événements temps réel (rappels, actions mises à jour). */
  async events(onEvent: (type: string, data: unknown) => void, signal: AbortSignal): Promise<void> {
    const response = await this.request("GET", "/api/v1/events", undefined, "text/event-stream", signal);
    if (!response.body) {
      throw new ApiError("Flux d'événements vide", response.status);
    }
    await readSse(response.body, ({ event, data }) => onEvent(event, JSON.parse(data)));
  }

  private async json<T>(method: string, path: string, body?: unknown): Promise<T> {
    const response = await this.request(method, path, body, "application/json");
    if (response.status === 204) {
      return undefined as T;
    }
    return (await response.json()) as T;
  }

  private async request(
    method: string,
    path: string,
    body: unknown,
    accept: string,
    signal?: AbortSignal,
  ): Promise<Response> {
    const headers: Record<string, string> = { Accept: accept };
    if (this.token) {
      headers.Authorization = `Bearer ${this.token}`;
    }
    if (body !== undefined) {
      headers["Content-Type"] = "application/json";
    }
    let response: Response;
    try {
      response = await this.fetchFn(this.baseUrl.replace(/\/+$/, "") + path, {
        method,
        headers,
        body: body === undefined ? undefined : JSON.stringify(body),
        signal,
      });
    } catch (error) {
      if (error instanceof DOMException && error.name === "AbortError") {
        throw error;
      }
      throw new ApiError(NETWORK_ERROR, 0);
    }
    if (!response.ok) {
      throw new ApiError(await problemMessage(response), response.status);
    }
    return response;
  }
}

async function problemMessage(response: Response): Promise<string> {
  if (response.status === 401) {
    return "Jeton d'API refusé : vérifie-le dans les réglages.";
  }
  try {
    const problem = (await response.json()) as { detail?: string; title?: string };
    if (problem.detail) {
      return problem.detail;
    }
    if (problem.title) {
      return problem.title;
    }
  } catch {
    // corps absent ou non JSON
  }
  return `Le serveur Hwei a répondu ${response.status}`;
}
