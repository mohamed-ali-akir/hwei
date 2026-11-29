import { invoke } from "@tauri-apps/api/core";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { hasToken, loadToken, saveToken } from "./platform";

vi.mock("@tauri-apps/api/core", async (original) => ({
  ...(await original<typeof import("@tauri-apps/api/core")>()),
  invoke: vi.fn(async (command: string) => (command === "has_api_token" ? true : "jeton-du-coffre")),
}));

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

describe("jeton dans l'appli (Tauri)", () => {
  beforeEach(() => {
    vi.stubGlobal("window", { __TAURI_INTERNALS__: {} });
    vi.mocked(invoke).mockClear();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it("n'est jamais rendu au JavaScript : l'interface sait seulement s'il existe", async () => {
    expect(await loadToken()).toBeNull();
    expect(await hasToken()).toBe(true);

    expect(vi.mocked(invoke).mock.calls.map(([command]) => command)).toEqual(["has_api_token"]);
  });
});
