// Dans l'appli, l'interface ne connaît pas le jeton d'API : chaque appel passe par la partie native
// (commandes Rust `api_request` et `api_stream`), qui vérifie le chemin et joint le jeton tiré du coffre.
// Cet adaptateur imite `fetch` pour que HweiApi n'ait pas à savoir par où passent ses requêtes.

import { Channel, invoke } from "@tauri-apps/api/core";

/** Ce dont l'adaptateur a besoin de Tauri, remplaçable dans les tests. */
export interface NativeBridge {
  invoke<T>(command: string, args: Record<string, unknown>): Promise<T>;
  /** Crée un canal Tauri ; l'objet rendu est passé tel quel à la commande. */
  channel(onMessage: (message: unknown) => void): unknown;
}

interface NativeResponse {
  status: number;
  contentType: string;
  body: string;
}

type StreamControl =
  | { kind: "head"; status: number; contentType: string }
  | { kind: "end" }
  | { kind: "error"; message: string };

const tauriBridge: NativeBridge = {
  invoke: (command, args) => invoke(command, args),
  channel: (onMessage) => new Channel<unknown>(onMessage),
};

/** Statuts pour lesquels `new Response` refuse un corps. */
const NULL_BODY_STATUS = new Set([101, 204, 205, 304]);

function message(error: unknown): string {
  return typeof error === "string" ? error : error instanceof Error ? error.message : "Erreur inconnue";
}

function abortError(signal?: AbortSignal | null): unknown {
  return signal?.reason ?? new DOMException("Requête annulée", "AbortError");
}

function bytes(chunk: unknown): Uint8Array {
  if (chunk instanceof Uint8Array) {
    return chunk;
  }
  if (chunk instanceof ArrayBuffer) {
    return new Uint8Array(chunk);
  }
  if (ArrayBuffer.isView(chunk)) {
    return new Uint8Array(chunk.buffer, chunk.byteOffset, chunk.byteLength);
  }
  return Uint8Array.from(chunk as number[]);
}

function isChunk(message: unknown): boolean {
  return message instanceof ArrayBuffer || ArrayBuffer.isView(message) || Array.isArray(message);
}

function response(status: number, contentType: string, body: BodyInit | null): Response {
  return new Response(NULL_BODY_STATUS.has(status) ? null : body, {
    status,
    headers: contentType ? { "Content-Type": contentType } : {},
  });
}

/** Rejette dès que `signal` est annulé, sans attendre la partie native. */
function abortable<T>(promise: Promise<T>, signal?: AbortSignal | null): Promise<T> {
  if (!signal) {
    return promise;
  }
  return new Promise<T>((resolve, reject) => {
    const onAbort = () => reject(abortError(signal));
    signal.addEventListener("abort", onAbort, { once: true });
    promise.then(resolve, reject).finally(() => signal.removeEventListener("abort", onAbort));
  });
}

function stream(
  bridge: NativeBridge,
  method: string,
  path: string,
  body: string | null,
  signal?: AbortSignal | null,
): Promise<Response> {
  return new Promise<Response>((resolve, reject) => {
    let controller: ReadableStreamDefaultController<Uint8Array> | null = null;
    let streamId: number | null = null;
    let finished = false;

    const stop = () => {
      finished = true;
      signal?.removeEventListener("abort", onAbort);
      if (streamId !== null) {
        void bridge.invoke("api_stream_cancel", { id: streamId }).catch(() => {});
      }
    };
    const fail = (error: unknown) => {
      if (controller) {
        try {
          controller.error(error);
        } catch {
          // flux déjà fermé
        }
      } else {
        reject(error);
      }
    };
    function onAbort() {
      if (!finished) {
        stop();
        fail(abortError(signal));
      }
    }
    signal?.addEventListener("abort", onAbort, { once: true });

    const channel = bridge.channel((received) => {
      if (finished) {
        return;
      }
      if (isChunk(received)) {
        controller?.enqueue(bytes(received));
        return;
      }
      const control = received as StreamControl;
      if (control.kind === "head") {
        const readable = new ReadableStream<Uint8Array>({
          start: (c) => {
            controller = c;
          },
          // Le lecteur abandonne le flux (cancel) : la partie native ferme la connexion.
          cancel: () => stop(),
        });
        resolve(response(control.status, control.contentType, readable));
      } else if (control.kind === "end") {
        finished = true;
        signal?.removeEventListener("abort", onAbort);
        if (controller) {
          controller.close();
        } else {
          reject(new TypeError("Flux terminé sans réponse"));
        }
      } else {
        finished = true;
        signal?.removeEventListener("abort", onAbort);
        fail(new TypeError(control.message));
      }
    });

    bridge.invoke<number>("api_stream", { method, path, body, onEvent: channel }).then(
      (id) => {
        streamId = id;
        // Annulé avant que l'identifiant n'arrive : on prévient la partie native maintenant.
        if (finished && signal?.aborted) {
          void bridge.invoke("api_stream_cancel", { id }).catch(() => {});
        }
      },
      (error) => {
        if (!finished) {
          finished = true;
          signal?.removeEventListener("abort", onAbort);
          reject(new TypeError(message(error)));
        }
      },
    );
  });
}

/**
 * `fetch` qui passe par la partie native. `input` est un chemin d'API (`/api/v1/...`) : l'adresse du
 * backend et le jeton viennent des réglages et du coffre, côté Rust. Les flux SSE (en-tête
 * `Accept: text/event-stream`) arrivent par morceaux dans le corps de la réponse.
 */
export function createNativeFetch(bridge: NativeBridge = tauriBridge): typeof fetch {
  return async (input, init = {}) => {
    const path = typeof input === "string" ? input : input instanceof URL ? input.href : input.url;
    const method = (init.method ?? "GET").toUpperCase();
    if (init.body != null && typeof init.body !== "string") {
      throw new TypeError("Seul un corps JSON en texte est accepté");
    }
    const body = (init.body as string | null | undefined) ?? null;
    const signal = init.signal;
    if (signal?.aborted) {
      throw abortError(signal);
    }
    if ((new Headers(init.headers).get("Accept") ?? "").includes("text/event-stream")) {
      return stream(bridge, method, path, body, signal);
    }
    let result: NativeResponse;
    try {
      result = await abortable(bridge.invoke<NativeResponse>("api_request", { method, path, body }), signal);
    } catch (error) {
      if (signal?.aborted) {
        throw error;
      }
      throw new TypeError(message(error));
    }
    return response(result.status, result.contentType, result.body);
  };
}

export const nativeFetch = createNativeFetch();
