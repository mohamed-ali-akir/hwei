// @vitest-environment jsdom
import { act } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { HweiProvider, OFFLINE_RETRY_MS, useHwei } from "./useHwei";

// Le fournisseur est testé seul : l'API, le flux d'événements, la voix et la partie native sont simulés.
const { ping } = vi.hoisted(() => ({ ping: vi.fn() }));

vi.mock("../lib/api", () => ({
  HweiApi: class {
    ping = ping;
    putCatalog = async () => {};
  },
}));

vi.mock("../lib/events", () => ({ connectEvents: () => () => {} }));

vi.mock("../lib/speech", () => ({ createSpeaker: () => ({ speak: async () => {}, cancel: () => {} }) }));

vi.mock("../lib/platform", async (importOriginal) => {
  const real = await importOriginal<typeof import("../lib/platform")>();
  return {
    ...real,
    isTauri: () => false,
    loadSettings: async () => real.DEFAULT_SETTINGS,
    loadToken: async () => "jeton-de-test-".repeat(3),
    hasToken: async () => true,
    onVoiceEvent: async () => () => {},
    setVoiceMuted: async () => {},
    notify: async () => {},
  };
});

(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

let container: HTMLDivElement;
let root: Root;

function Status() {
  return <span id="status">{useHwei().status}</span>;
}

async function start() {
  await act(async () => root.render(<HweiProvider><Status /></HweiProvider>));
  // Réglages chargés, puis premier essai de connexion.
  await act(async () => {
    await vi.advanceTimersByTimeAsync(0);
  });
}

const status = () => container.querySelector("#status")?.textContent;

beforeEach(() => {
  vi.useFakeTimers();
  ping.mockReset();
  container = document.createElement("div");
  document.body.append(container);
  root = createRoot(container);
});

afterEach(() => {
  act(() => root.unmount());
  container.remove();
  vi.useRealTimers();
});

describe("HweiProvider", () => {
  it("réessaie tout seul quand le serveur ne répond pas encore au démarrage", async () => {
    ping.mockResolvedValueOnce("offline").mockResolvedValue("ok");

    await start();
    expect(status()).toBe("offline");
    expect(ping).toHaveBeenCalledTimes(1);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(OFFLINE_RETRY_MS);
    });

    expect(ping).toHaveBeenCalledTimes(2);
    expect(status()).toBe("online");
  });

  it("ne réessaie pas avec un jeton refusé : il faut le corriger dans les réglages", async () => {
    ping.mockResolvedValue("unauthorized");

    await start();
    await act(async () => {
      await vi.advanceTimersByTimeAsync(OFFLINE_RETRY_MS * 3);
    });

    expect(status()).toBe("unauthorized");
    expect(ping).toHaveBeenCalledTimes(1);
  });
});
