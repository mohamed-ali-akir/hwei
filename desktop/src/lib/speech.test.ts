import { describe, expect, it, vi } from "vitest";
import { createSpeaker, speakableText } from "./speech";

describe("speakableText", () => {
  it("retire le Markdown, les liens, les émojis et les identifiants", () => {
    expect(
      speakableText("✅ **Fait** : voir [l'agenda](https://calendar.google.com) — id 3f2b1c4d-1111-2222-3333-444455556666"),
    ).toBe("Fait : voir l'agenda — id");
    expect(speakableText("Ouvre https://docs.rs maintenant")).toBe("Ouvre le lien maintenant");
  });
});

describe("createSpeaker", () => {
  it("coupe le micro pendant la lecture puis le rouvre", async () => {
    class FakeUtterance {
      lang = "";
      voice: unknown = null;
      onend: (() => void) | null = null;
      onerror: (() => void) | null = null;
      constructor(readonly text: string) {}
    }
    vi.stubGlobal("SpeechSynthesisUtterance", FakeUtterance);
    const spoken: FakeUtterance[] = [];
    const synth = {
      cancel: vi.fn(),
      getVoices: () => [{ lang: "en-US" }, { lang: "fr-FR", name: "Hortense" }],
      speak: (u: FakeUtterance) => {
        spoken.push(u);
        setTimeout(() => u.onend?.(), 0);
      },
    } as unknown as SpeechSynthesis;
    const states: boolean[] = [];

    await createSpeaker((s) => states.push(s), synth).speak("Bonjour **Ali**");

    expect(spoken[0].text).toBe("Bonjour Ali");
    expect(spoken[0].lang).toBe("fr-FR");
    expect(states).toEqual([true, false]);
    vi.unstubAllGlobals();
  });

  it("ne fait rien sans synthèse vocale disponible", async () => {
    const onSpeaking = vi.fn();

    await createSpeaker(onSpeaking, undefined).speak("Bonjour");

    expect(onSpeaking).not.toHaveBeenCalled();
  });
});
