import { describe, expect, it, vi } from "vitest";
import type { HweiApi } from "./api";
import { connectEvents } from "./events";

describe("connectEvents", () => {
  it("se reconnecte avec un délai croissant puis repart de zéro après une connexion réussie", async () => {
    const delays: number[] = [];
    let calls = 0;
    let stop = () => {};
    const events = vi.fn(async (onEvent: (type: string, data: unknown) => void) => {
      calls++;
      if (calls === 3) {
        onEvent("ready", {});
      }
      if (calls >= 5) {
        stop();
      }
      throw new TypeError("coupure");
    });
    const statuses: boolean[] = [];

    await new Promise<void>((resolve) => {
      stop = connectEvents({ events } as unknown as HweiApi, {
        onEvent: () => {},
        onStatus: (connected) => statuses.push(connected),
        backoff: [10, 20, 40],
        sleep: async (ms) => {
          delays.push(ms);
          if (delays.length === 4) {
            resolve();
          }
        },
      });
    });

    expect(delays).toEqual([10, 20, 10, 20]);
    expect(statuses).toContain(true);
  });

  it("transmet les événements reçus", async () => {
    const received: string[] = [];
    let stop = () => {};
    const events = vi.fn(async (onEvent: (type: string, data: unknown) => void) => {
      onEvent("ready", {});
      onEvent("reminder", { title: "TP" });
      stop();
    });

    await new Promise<void>((resolve) => {
      stop = connectEvents({ events } as unknown as HweiApi, {
        onEvent: (type) => {
          received.push(type);
          if (type === "reminder") {
            resolve();
          }
        },
      });
    });

    expect(received).toEqual(["ready", "reminder"]);
  });
});
