// Lecture des réponses à voix haute avec les voix installées dans Windows (API Web Speech de la WebView).

/** Nettoie un texte pour la lecture : sans balises Markdown, liens, émojis ni identifiants techniques. */
export function speakableText(text: string): string {
  return text
    .replace(/```[\s\S]*?```/g, " ")
    .replace(/\[([^\]]+)\]\([^)]+\)/g, "$1")
    .replace(/https?:\/\/\S+/g, "le lien")
    .replace(/\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\b/gi, "")
    .replace(/[*_#>`|]/g, " ")
    .replace(/\p{Extended_Pictographic}/gu, "")
    .replace(/\s+/g, " ")
    .trim();
}

export interface Speaker {
  speak(text: string): Promise<void>;
  cancel(): void;
}

/**
 * @param onSpeaking appelé avec true au début et false à la fin (ou en cas d'erreur),
 *                   pour couper le micro pendant la lecture
 */
export function createSpeaker(onSpeaking: (speaking: boolean) => void, synth: SpeechSynthesis | undefined = globalThis.speechSynthesis): Speaker {
  // Lecture en cours : une lecture interrompue par cancel() signale sa fin plus tard (événement « interrupted »),
  // alors que la suivante a déjà commencé. Seule la lecture en cours peut rouvrir le micro.
  let current: SpeechSynthesisUtterance | null = null;
  return {
    speak(text: string) {
      const clean = speakableText(text);
      if (!synth || !clean) {
        return Promise.resolve();
      }
      synth.cancel();
      return new Promise<void>((resolve) => {
        const utterance = new SpeechSynthesisUtterance(clean);
        utterance.lang = "fr-FR";
        const voice = synth.getVoices().find((v) => v.lang.toLowerCase().startsWith("fr"));
        if (voice) {
          utterance.voice = voice;
        }
        const done = () => {
          if (current === utterance) {
            current = null;
            onSpeaking(false);
          }
          resolve();
        };
        utterance.onend = done;
        utterance.onerror = done;
        current = utterance;
        onSpeaking(true);
        synth.speak(utterance);
      });
    },
    cancel() {
      current = null;
      synth?.cancel();
      onSpeaking(false);
    },
  };
}
