// Types des réponses de l'API Hwei (miroir des records Java du backend).

export type Role = "USER" | "ASSISTANT";

export interface Conversation {
  id: string;
  title: string;
  createdAt: string;
  updatedAt: string;
}

export interface Message {
  id: string;
  role: Role;
  content: string;
  agent: string | null;
  createdAt: string;
}

export type ActionStatus = "PENDING" | "APPROVED" | "REJECTED" | "EXECUTED" | "FAILED" | "EXPIRED";

export interface PendingAction {
  id: string;
  conversationId: string | null;
  kind: string;
  executor: "SERVER" | "DESKTOP";
  summary: string;
  payload: Record<string, unknown>;
  status: ActionStatus;
  result: string | null;
  createdAt: string;
  decidedAt: string | null;
}

export interface Task {
  id: string;
  title: string;
  notes: string | null;
  dueAt: string | null;
  remindAt: string | null;
  doneAt: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface TaskDraft {
  title: string;
  notes?: string | null;
  dueAt?: string | null;
  remindAt?: string | null;
}

export type MemoryCategory = "PREFERENCE" | "PERSONNE" | "PROJET" | "ETUDES" | "AUTRE";

export interface Memory {
  id: string;
  content: string;
  category: MemoryCategory;
  createdAt: string;
  updatedAt: string;
}

export interface GoogleStatus {
  configured: boolean;
  connected: boolean;
  email: string | null;
  connectedAt: string | null;
}

export interface MonthlyUsage {
  costUsd: number;
  budgetUsd: number;
  requests: number;
}

export interface Section<T> {
  items: T[];
  unavailable: string | null;
}

export interface CalendarEvent {
  id: string;
  title: string;
  start: string | null;
  end: string | null;
  allDayStart: string | null;
  allDayEnd: string | null;
  location: string | null;
}

export interface MailSummary {
  id: string;
  from: string | null;
  subject: string | null;
  unread: boolean;
}

export interface Briefing {
  date: string;
  events: Section<CalendarEvent>;
  tasks: Section<Task>;
  unreadMails: Section<MailSummary>;
  summary: string | null;
  aiAvailable: boolean;
}

/** Événements du flux SSE d'une réponse de chat. */
export type ChatEvent =
  | { type: "conversation"; data: Conversation }
  | { type: "progress"; data: { agent: string; detail: string } }
  | { type: "action"; data: PendingAction }
  | { type: "message"; data: Message }
  | { type: "error"; data: { message: string } }
  | { type: "done"; data: Record<string, never> };
