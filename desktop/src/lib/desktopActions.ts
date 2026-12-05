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
 * Un compte rendu qui n'a pas pu partir (réseau coupé) est gardé et renvoyé au prochain rattrapage :
 * sans cela, l'action resterait « confirmée » chez le backend et serait relancée au redémarrage.
 * Un seul compte rendu part à la fois pour une action : un second appel attend celui en cours.
 */
export class DesktopActionRunner {
  private readonly started = new Set<string>();
  private readonly unreported = new Map<string, { success: boolean; detail: string }>();
  private readonly reporting = new Map<string, Promise<void>>();

  constructor(
    private readonly api: HweiApi,
    private readonly execute: Executor,
    private readonly onDone?: (action: PendingAction, success: boolean, detail: string) => void,
  ) {}

  async handle(action: PendingAction): Promise<void> {
    if (action.executor !== "DESKTOP" || action.status !== "APPROVED") {
      return;
    }
    const outcome = this.unreported.get(action.id);
    if (outcome) {
      return this.report(action, outcome.success, outcome.detail);
    }
    if (this.started.has(action.id)) {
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
    this.unreported.set(action.id, { success, detail });
    return this.report(action, success, detail);
  }

  private report(action: PendingAction, success: boolean, detail: string): Promise<void> {
    const inFlight = this.reporting.get(action.id);
    if (inFlight) {
      return inFlight;
    }
    const sending = this.sendReport(action, success, detail).finally(() => this.reporting.delete(action.id));
    this.reporting.set(action.id, sending);
    return sending;
  }

  private async sendReport(action: PendingAction, success: boolean, detail: string): Promise<void> {
    try {
      await this.api.reportResult(action.id, success, detail);
    } catch (error) {
      if (!(error instanceof ApiError && error.status === 409)) {
        throw error; // gardé dans unreported : renvoyé au prochain rattrapage
      }
      this.unreported.delete(action.id);
      return;
    }
    this.unreported.delete(action.id);
    this.onDone?.(action, success, detail);
  }

  /**
   * Rattrape les actions confirmées pendant que l'appli était fermée ou déconnectée. Un compte rendu en échec
   * n'arrête pas le rattrapage des suivantes ; la première erreur est relevée une fois toutes traitées.
   */
  async catchUp(): Promise<void> {
    const errors: unknown[] = [];
    for (const action of await this.api.desktopApprovedActions()) {
      try {
        await this.handle(action);
      } catch (error) {
        errors.push(error);
      }
    }
    if (errors.length > 0) {
      throw errors[0];
    }
  }
}
