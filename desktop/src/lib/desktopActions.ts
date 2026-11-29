import { ApiError, type HweiApi } from "./api";
import type { PendingAction } from "./types";

/**
 * Lance l'action sur le PC. Seul l'identifiant est transmis : la partie native relit l'action chez le
 * backend et refuse tout ce qui n'est pas confirmé.
 */
export type Executor = (actionId: string) => Promise<string>;

/**
 * Exécute sur ce PC les actions confirmées par l'utilisateur, puis en rend compte au backend.
 * Une action n'est jamais lancée deux fois par cette fenêtre, même si son événement revient pendant
 * le compte rendu ; si une autre fenêtre l'a déjà traitée, le backend répond 409 et on l'ignore.
 */
export class DesktopActionRunner {
  private readonly started = new Set<string>();

  constructor(
    private readonly api: HweiApi,
    private readonly execute: Executor,
    private readonly onDone?: (action: PendingAction, success: boolean, detail: string) => void,
  ) {}

  async handle(action: PendingAction): Promise<void> {
    if (action.executor !== "DESKTOP" || action.status !== "APPROVED" || this.started.has(action.id)) {
      return;
    }
    this.started.add(action.id);
    let success = true;
    let detail: string;
    try {
      detail = await this.execute(action.id);
    } catch (error) {
      success = false;
      detail = typeof error === "string" ? error : error instanceof Error ? error.message : "Échec de l'action";
    }
    try {
      await this.api.reportResult(action.id, success, detail);
      this.onDone?.(action, success, detail);
    } catch (error) {
      if (!(error instanceof ApiError && error.status === 409)) {
        throw error;
      }
    }
  }

  /** Rattrape les actions confirmées pendant que l'appli était fermée ou déconnectée. */
  async catchUp(): Promise<void> {
    for (const action of await this.api.desktopApprovedActions()) {
      await this.handle(action);
    }
  }
}
