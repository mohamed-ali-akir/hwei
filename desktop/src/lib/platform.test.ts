import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { loadToken, saveToken } from "./platform";

function fakeStorage(): Storage {
  const values = new Map<string, string>();
  return {
    get length() {
      return values.size;
    },
    clear: () => values.clear(),
    getItem: (key) => values.get(key) ?? null,
    key: (index) => [...values.keys()][index] ?? null,
    removeItem: (key) => void values.delete(key),
    setItem: (key, value) => void values.set(key, value),
  };
}

describe("jeton hors de l'appli (navigateur)", () => {
  beforeEach(() => {
    vi.stubGlobal("localStorage", fakeStorage());
    vi.stubGlobal("sessionStorage", fakeStorage());
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it("garde le jeton dans la session, jamais dans localStorage", async () => {
    await saveToken("x".repeat(40));

    expect(localStorage.length).toBe(0);
    expect(sessionStorage.getItem("hwei.token")).toContain("x".repeat(40));
    expect(await loadToken()).toBe("x".repeat(40));
  });

  it("retire de localStorage un jeton enregistré par une ancienne version", async () => {
    localStorage.setItem("hwei.token", JSON.stringify("y".repeat(40)));

    expect(await loadToken()).toBe("y".repeat(40));
    expect(localStorage.getItem("hwei.token")).toBeNull();
  });
});
