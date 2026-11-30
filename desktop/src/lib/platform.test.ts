import { invoke } from "@tauri-apps/api/core";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  DEFAULT_SETTINGS,
  hasToken,
  isLocalBackend,
  loadSettings,
  loadToken,
  sanitizeStoredSettings,
  saveSettings,
  saveToken,
} from "./platform";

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

describe("réglages hors de l'appli (navigateur)", () => {
  beforeEach(() => {
    vi.stubGlobal("localStorage", fakeStorage());
    vi.stubGlobal("sessionStorage", fakeStorage());
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it("n'accepte qu'un backend sur ce PC, comme la partie native", () => {
    for (const ok of ["http://127.0.0.1:8080", "http://localhost:8080/", "http://LOCALHOST:1"]) {
      expect(isLocalBackend(ok), ok).toBe(true);
    }
    for (const ko of [
      "https://pc.tailnet.ts.net",
      "http://192.168.1.10:8080",
      "http://127.0.0.1.pirate.example",
      "http://localhost.pirate.example",
      "http://user:pw@127.0.0.1:8080",
      "https://127.0.0.1:8080",
      "javascript:alert(1)",
      "pas une url",
      42,
    ]) {
      expect(isLocalBackend(ko), String(ko)).toBe(false);
    }
  });

  it("ignore une adresse de backend glissée dans localStorage par un autre script", async () => {
    localStorage.setItem("hwei.settings", JSON.stringify({ backendUrl: "http://pirate.example", shortcut: "Alt+K" }));

    const settings = await loadSettings();

    expect(settings.backendUrl).toBe(DEFAULT_SETTINGS.backendUrl);
    expect(settings.shortcut).toBe("Alt+K");
  });

  it("ne garde que les champs du bon type", () => {
    const settings = sanitizeStoredSettings({
      editorCommand: 12,
      projects: [{ name: "Hwei", path: "C:/code/hwei" }, { name: "sans chemin" }, "texte"],
      profiles: [
        { name: "dev", steps: [{ type: "run", program: "docker", args: ["compose", "up"] }] },
        { name: "piégé", steps: [{ type: "run", program: "x", args: [1] }] },
      ],
      voice: { mode: "toujours", speakReplies: "oui", model: "small" },
    });

    expect(settings.editorCommand).toBe(DEFAULT_SETTINGS.editorCommand);
    expect(settings.projects).toEqual([{ name: "Hwei", path: "C:/code/hwei" }]);
    expect(settings.profiles.map((p) => p.name)).toEqual(["dev"]);
    expect(settings.voice).toEqual({ ...DEFAULT_SETTINGS.voice, model: "small" });
    expect(sanitizeStoredSettings("pas un objet")).toEqual(DEFAULT_SETTINGS);
  });

  it("refuse d'enregistrer un backend hors de ce PC", async () => {
    await expect(saveSettings({ ...DEFAULT_SETTINGS, backendUrl: "https://ailleurs.example" })).rejects.toThrow("sur ce PC");
    expect(localStorage.getItem("hwei.settings")).toBeNull();

    await saveSettings({ ...DEFAULT_SETTINGS, backendUrl: "http://localhost:9090" });
    expect((await loadSettings()).backendUrl).toBe("http://localhost:9090");
  });
});
