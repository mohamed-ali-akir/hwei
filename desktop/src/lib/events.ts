import type { HweiApi } from "./api";

export interface EventStreamOptions {
  onEvent: (type: string, data: unknown) => void;
  onStatus?: (connected: boolean) => void;
  /** Délais d'attente avant reconnexion (ms), croissants ; le dernier est répété. */
  backoff?: number[];
  sleep?: (ms: number, signal: AbortSignal) => Promise<void>;
}

const DEFAULT_BACKOFF = [1_000, 2_000, 5_000, 10_000, 30_000];

function defaultSleep(ms: number, signal: AbortSignal): Promise<void> {
  return new Promise((resolve) => {
    const timer = setTimeout(resolve, ms);
    signal.addEventListener("abort", () => {
      clearTimeout(timer);
      resolve();
    }, { once: true });
  });
}

/**
 * Reste connecté au flux d'événements du backend : en cas de coupure (serveur redémarré, veille du PC),
 * on se reconnecte avec un délai croissant, remis à zéro dès qu'une connexion aboutit.
 *
 * @returns une fonction qui arrête définitivement la connexion
 */
export function connectEvents(api: HweiApi, options: EventStreamOptions): () => void {
  const controller = new AbortController();
  const backoff = options.backoff ?? DEFAULT_BACKOFF;
  const sleep = options.sleep ?? defaultSleep;

  void (async () => {
    let attempt = 0;
    while (!controller.signal.aborted) {
      try {
        await api.events((type, data) => {
          if (type === "ready") {
            attempt = 0;
            options.onStatus?.(true);
          }
          options.onEvent(type, data);
        }, controller.signal);
      } catch {
        // coupure ou serveur absent : on réessaie ci-dessous
      }
      if (controller.signal.aborted) {
        break;
      }
      options.onStatus?.(false);
      await sleep(backoff[Math.min(attempt, backoff.length - 1)], controller.signal);
      attempt++;
    }
  })();

  return () => controller.abort();
}
