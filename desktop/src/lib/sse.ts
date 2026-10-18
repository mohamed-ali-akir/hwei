// Lecture d'un flux Server-Sent Events depuis une réponse fetch.
// EventSource ne permet ni POST ni en-tête Authorization : on lit donc le flux nous-mêmes.

export interface SseMessage {
  event: string;
  data: string;
}

/**
 * Découpe un texte SSE arrivant par morceaux. Gère les fins de ligne \n, \r\n et \r,
 * les lignes `data:` multiples, les commentaires (`: ping`) et les morceaux coupés n'importe où.
 */
export class SseParser {
  private buffer = "";
  private event = "message";
  private data: string[] = [];

  constructor(private readonly onMessage: (message: SseMessage) => void) {}

  push(chunk: string): void {
    this.buffer += chunk;
    let match: RegExpMatchArray | null;
    // Une ligne n'est traitée que lorsqu'elle est complète ; « \r » seul en fin de morceau peut précéder « \n ».
    while ((match = this.buffer.match(/\r\n|\n|\r(?!$)/)) && match.index !== undefined) {
      const line = this.buffer.slice(0, match.index);
      this.buffer = this.buffer.slice(match.index + match[0].length);
      this.line(line);
    }
  }

  /** À appeler en fin de flux : un dernier événement sans ligne vide finale est quand même émis. */
  end(): void {
    if (this.buffer.length > 0) {
      this.line(this.buffer.replace(/\r$/, ""));
      this.buffer = "";
    }
    this.dispatch();
  }

  private line(line: string): void {
    if (line === "") {
      this.dispatch();
      return;
    }
    if (line.startsWith(":")) {
      return;
    }
    const colon = line.indexOf(":");
    const field = colon === -1 ? line : line.slice(0, colon);
    let value = colon === -1 ? "" : line.slice(colon + 1);
    if (value.startsWith(" ")) {
      value = value.slice(1);
    }
    if (field === "event") {
      this.event = value || "message";
    } else if (field === "data") {
      this.data.push(value);
    }
  }

  private dispatch(): void {
    if (this.data.length > 0) {
      this.onMessage({ event: this.event, data: this.data.join("\n") });
    }
    this.event = "message";
    this.data = [];
  }
}

/** Lit tout le flux et appelle {@link onMessage} pour chaque événement, jusqu'à la fin ou l'annulation. */
export async function readSse(body: ReadableStream<Uint8Array>, onMessage: (message: SseMessage) => void): Promise<void> {
  const parser = new SseParser(onMessage);
  // En mode « stream », un caractère UTF-8 coupé entre deux paquets est recollé correctement.
  const decoder = new TextDecoder();
  const reader = body.getReader();
  try {
    for (;;) {
      const { value, done } = await reader.read();
      if (done) {
        break;
      }
      parser.push(decoder.decode(value, { stream: true }));
    }
    parser.push(decoder.decode());
    parser.end();
  } finally {
    reader.releaseLock();
  }
}
