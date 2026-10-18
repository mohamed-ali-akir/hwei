import { describe, expect, it, vi } from "vitest";
import { API_URL, isBackendUp, sendMessage } from "./api";

describe("sendMessage", () => {
  it("envoie le message en JSON et renvoie la réponse", async () => {
    const fetchFn = vi.fn().mockResolvedValue(
      new Response(JSON.stringify({ reply: "ok", agent: "echo", timestamp: "2026-10-18T08:00:00Z" })),
    );

    const response = await sendMessage("salut", fetchFn);

    expect(fetchFn).toHaveBeenCalledWith(`${API_URL}/api/v1/chat`, expect.objectContaining({
      method: "POST",
      body: JSON.stringify({ message: "salut" }),
    }));
    expect(response.reply).toBe("ok");
  });

  it("lève une erreur si le serveur répond en erreur", async () => {
    const fetchFn = vi.fn().mockResolvedValue(new Response("", { status: 500 }));

    await expect(sendMessage("salut", fetchFn)).rejects.toThrow("500");
  });

  it("explique en clair quand le serveur est injoignable", async () => {
    const fetchFn = vi.fn().mockRejectedValue(new TypeError("Failed to fetch"));

    await expect(sendMessage("salut", fetchFn)).rejects.toThrow("Impossible de joindre le serveur Hwei");
  });
});

describe("isBackendUp", () => {
  it("renvoie false si le serveur est injoignable", async () => {
    const fetchFn = vi.fn().mockRejectedValue(new TypeError("Failed to fetch"));

    expect(await isBackendUp(fetchFn)).toBe(false);
  });
});
