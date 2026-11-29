import { describe, expect, it } from "vitest";
import { HweiApi } from "./api";
import { createNativeFetch, type NativeBridge } from "./nativeFetch";
import type { ChatEvent } from "./types";

const encoder = new TextEncoder();

/** Fausse partie native : enregistre les commandes et garde le canal ouvert par `api_stream`. */
function fakeBridge(handlers: Record<string, (args: Record<string, unknown>) => unknown>) {
  const calls: { command: string; args: Record<string, unknown> }[] = [];
  let send: (message: unknown) => void = () => {};
  const bridge: NativeBridge = {
    invoke: async <T,>(command: string, args: Record<string, unknown>) => {
      calls.push({ command, args });
      const handler = handlers[command];
      if (!handler) {
        throw `commande inconnue : ${command}`;
      }
      return (await handler(args)) as T;
    },
    channel: (onMessage) => {
      send = onMessage;
      return { canal: true };
    },
  };
  return { bridge, calls, send: (message: unknown) => send(message) };
}

describe("nativeFetch (appli : jeton gardé côté Rust)", () => {
  it("une requête simple passe par api_request, sans jeton ni adresse côté JavaScript", async () => {
    const { bridge, calls } = fakeBridge({
      api_request: () => ({ status: 200, contentType: "application/json", body: '[{"id":"t1"}]' }),
    });
    const api = new HweiApi("", null, createNativeFetch(bridge));

    const tasks = await api.createTask({ title: "Courses" } as never);

    expect(tasks).toEqual([{ id: "t1" }]);
    expect(calls).toEqual([
      { command: "api_request", args: { method: "POST", path: "/api/v1/tasks", body: '{"title":"Courses"}' } },
    ]);
    expect(JSON.stringify(calls)).not.toMatch(/Bearer|Authorization|127\.0\.0\.1/);
  });

  it("rend les erreurs du backend et les refus de la partie native comme fetch", async () => {
    const problem = fakeBridge({
      api_request: () => ({ status: 409, contentType: "application/problem+json", body: '{"detail":"Déjà confirmée"}' }),
    });
    const refused = fakeBridge({ api_request: () => Promise.reject("Chemin refusé : /swagger-ui") });
    const empty = fakeBridge({ api_request: () => ({ status: 204, contentType: "", body: "" }) });

    await expect(new HweiApi("", null, createNativeFetch(problem.bridge)).approve("1")).rejects.toMatchObject({
      status: 409,
      message: "Déjà confirmée",
    });
    await expect(createNativeFetch(refused.bridge)("/swagger-ui")).rejects.toThrow(new TypeError("Chemin refusé : /swagger-ui"));
    await expect(new HweiApi("", null, createNativeFetch(empty.bridge)).deleteTask("1")).resolves.toBeUndefined();
  });

  it("relaie un flux SSE morceau par morceau, dans l'ordre, jusqu'à la fin", async () => {
    const native = fakeBridge({
      api_stream: () => {
        // Les messages arrivent après la réponse de la commande, comme dans Tauri, coupés n'importe où
        // et sous les trois formes possibles (ArrayBuffer, tableau d'octets, Uint8Array).
        setTimeout(() => {
          native.send({ kind: "head", status: 200, contentType: "text/event-stream" });
          native.send(encoder.encode('event:conversation\ndata:{"id":"c1","title":"Salut"}\n\nevent:mess').buffer);
          native.send(Array.from(encoder.encode('age\ndata:{"id":"m1","role":"ASSISTANT","content":"Bonjour"}\n\n')));
          native.send(encoder.encode("event:done\ndata:{}\n\n"));
          native.send({ kind: "end" });
        });
        return 7;
      },
    });
    const events: ChatEvent[] = [];

    await new HweiApi("", null, createNativeFetch(native.bridge)).chat(null, "Salut", (e) => events.push(e));

    expect(events.map((e) => e.type)).toEqual(["conversation", "message", "done"]);
    expect(native.calls[0]).toEqual({
      command: "api_stream",
      args: { method: "POST", path: "/api/v1/chat", body: '{"conversationId":null,"message":"Salut"}', onEvent: { canal: true } },
    });
  });

  it("un jeton refusé sur un flux donne le message lisible de l'API", async () => {
    const native = fakeBridge({
      api_stream: () => {
        setTimeout(() => {
          native.send({ kind: "head", status: 401, contentType: "" });
          native.send({ kind: "end" });
        });
        return 1;
      },
    });

    const api = new HweiApi("", null, createNativeFetch(native.bridge));

    await expect(api.events(() => {}, new AbortController().signal)).rejects.toThrow("Jeton d'API refusé");
  });

  it("une coupure du flux ou un backend injoignable deviennent des erreurs", async () => {
    const cut = fakeBridge({
      api_stream: () => {
        setTimeout(() => {
          cut.send({ kind: "head", status: 200, contentType: "text/event-stream" });
          cut.send({ kind: "error", message: "Flux du serveur Hwei interrompu" });
        });
        return 1;
      },
    });
    const offline = fakeBridge({
      api_stream: () => {
        setTimeout(() => offline.send({ kind: "error", message: "Impossible de joindre le serveur Hwei" }));
        return 2;
      },
    });

    await expect(new HweiApi("", null, createNativeFetch(cut.bridge)).events(() => {}, new AbortController().signal))
      .rejects.toThrow("Flux du serveur Hwei interrompu");
    await expect(new HweiApi("", null, createNativeFetch(offline.bridge)).events(() => {}, new AbortController().signal))
      .rejects.toThrow("Impossible de joindre le serveur Hwei");
  });

  it("annuler le flux prévient la partie native et rend une AbortError", async () => {
    const controller = new AbortController();
    const native = fakeBridge({
      api_stream: () => {
        setTimeout(() => {
          native.send({ kind: "head", status: 200, contentType: "text/event-stream" });
          native.send(encoder.encode("event:ready\ndata:{}\n\n"));
        });
        return 42;
      },
      api_stream_cancel: () => undefined,
    });
    const received: string[] = [];

    const reading = new HweiApi("", null, createNativeFetch(native.bridge)).events((type) => {
      received.push(type);
      controller.abort();
    }, controller.signal);

    await expect(reading).rejects.toMatchObject({ name: "AbortError" });
    expect(received).toEqual(["ready"]);
    expect(native.calls.at(-1)).toEqual({ command: "api_stream_cancel", args: { id: 42 } });
  });

  it("une annulation avant l'identifiant du flux est quand même transmise", async () => {
    const controller = new AbortController();
    let answer: (id: number) => void = () => {};
    const native = fakeBridge({
      api_stream: () => new Promise<number>((resolve) => (answer = resolve)),
      api_stream_cancel: () => undefined,
    });

    const pending = createNativeFetch(native.bridge)("/api/v1/events", {
      headers: { Accept: "text/event-stream" },
      signal: controller.signal,
    });
    controller.abort();
    await expect(pending).rejects.toMatchObject({ name: "AbortError" });
    answer(9);
    await new Promise((resolve) => setTimeout(resolve));

    expect(native.calls.at(-1)).toEqual({ command: "api_stream_cancel", args: { id: 9 } });
  });
});
