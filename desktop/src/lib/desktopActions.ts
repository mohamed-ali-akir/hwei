import { ApiError, type HweiApi } from "./api";
import type { PendingAction } from "./types";

export type Executor = (kind: string, payload: Record<string, unknown>) => Promise<string>;

/**
 * Exécute sur ce PC les actions confirmées par l'utilisateur, puis en rend compte au backend.
 * Une action n'est jamais lancée deux fois en parallèle ; si une autre fenêtre l'a déjà traitée,
 * le backend répond 409 et on l'ignore.
 */
export class DesktopActionRunner {
  private readonly inFlight = new Set<string>();

  constructor(
    private readonly api: HweiApi,
    private readonly execute: Executor,
    private readonly onDone?: (action: PendingAction, success: boolean, detail: string) => void,
  ) {}

  async handle(action: PendingAction): Promise<void> {
    if (action.executor !== "DESKTOP" || action.status !== "APPROVED" || this.inFlight.has(action.id)) {
      return;
    }
    this.inFlight.add(action.id);
    let success = true;
    let detail: string;
    try {
      detail = await this.execute(action.kind, action.payload);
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
    } finally {
      this.inFlight.delete(action.id);
    }
  }

  /** Rattrape les actions confirmées pendant que l'appli était fermée ou déconnectée. */
  async catchUp(): Promise<void> {
    for (const action of await this.api.desktopApprovedActions()) {
      await this.handle(action);
    }
  }
}
