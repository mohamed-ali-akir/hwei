import { describe, expect, it, vi } from "vitest";
import { ApiError, HweiApi } from "./api";
import type { ChatEvent } from "./types";

function sseResponse(text: string): Response {
  return new Response(text, { headers: { "Content-Type": "text/event-stream" } });
}

describe("HweiApi", () => {
  it("envoie le jeton et vise la bonne adresse, même avec une barre finale", async () => {
    const fetchFn = vi.fn().mockResolvedValue(Response.json([]));
    const api = new HweiApi("http://127.0.0.1:8080/", "secret", fetchFn);

    await api.tasks();

    const [url, init] = fetchFn.mock.calls[0];
    expect(url).toBe("http://127.0.0.1:8080/api/v1/tasks?filter=OPEN");
    expect(init.headers.Authorization).toBe("Bearer secret");
  });

  it("remonte le message du ProblemDetail", async () => {
    const fetchFn = vi.fn().mockResolvedValue(
      Response.json({ title: "Opération impossible", detail: "L'action est déjà dans l'état EXECUTED" }, { status: 409 }),
    );

    await expect(new HweiApi("http://x", "t", fetchFn).approve("1")).rejects.toMatchObject({
      status: 409,
      message: "L'action est déjà dans l'état EXECUTED",
    });
  });

  it("explique un jeton refusé et un serveur injoignable", async () => {
    const unauthorized = new HweiApi("http://x", "t", vi.fn().mockResolvedValue(new Response(null, { status: 401 })));
    const offline = new HweiApi("http://x", "t", vi.fn().mockRejectedValue(new TypeError("Failed to fetch")));

    await expect(unauthorized.tasks()).rejects.toThrow("Jeton d'API refusé");
    await expect(offline.tasks()).rejects.toThrow("Impossible de joindre le serveur Hwei");
    expect(await unauthorized.ping()).toBe("unauthorized");
    expect(await offline.ping()).toBe("offline");
  });

  it("ne transforme pas une annulation en erreur réseau", async () => {
    const abort = new DOMException("annulé", "AbortError");
    const api = new HweiApi("http://x", "t", vi.fn().mockRejectedValue(abort));

    await expect(api.tasks()).rejects.toBe(abort);
  });

  it("une réponse 204 ne tente pas de lire du JSON", async () => {
    const api = new HweiApi("http://x", "t", vi.fn().mockResolvedValue(new Response(null, { status: 204 })));

    await expect(api.deleteTask("1")).resolves.toBeUndefined();
  });

  it("lit le flux de réponse du chat dans l'ordre", async () => {
    const fetchFn = vi.fn().mockResolvedValue(
      sseResponse(
        'event:conversation\ndata:{"id":"c1","title":"Salut"}\n\n' +
          'event:progress\ndata:{"agent":"Agenda","detail":"lecture"}\n\n' +
          'event:message\ndata:{"id":"m1","role":"ASSISTANT","content":"Bonjour"}\n\n' +
          "event:done\ndata:{}\n\n",
      ),
    );
    const events: ChatEvent[] = [];

    await new HweiApi("http://x", "t", fetchFn).chat(null, "Salut", (e) => events.push(e));

    expect(events.map((e) => e.type)).toEqual(["conversation", "progress", "message", "done"]);
    expect(JSON.parse(fetchFn.mock.calls[0][1].body)).toEqual({ conversationId: null, message: "Salut" });
  });

  it("ApiError reste une Error", () => {
    expect(new ApiError("x", 500)).toBeInstanceOf(Error);
  });
});
