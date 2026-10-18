import { describe, expect, it } from "vitest";
import { readSse, SseParser, type SseMessage } from "./sse";

function parse(chunks: string[]): SseMessage[] {
  const messages: SseMessage[] = [];
  const parser = new SseParser((m) => messages.push(m));
  chunks.forEach((c) => parser.push(c));
  parser.end();
  return messages;
}

describe("SseParser", () => {
  it("lit des événements nommés", () => {
    expect(parse(["event: message\ndata: {\"a\":1}\n\nevent: done\ndata: {}\n\n"])).toEqual([
      { event: "message", data: '{"a":1}' },
      { event: "done", data: "{}" },
    ]);
  });

  it("supporte un découpage arbitraire, y compris au milieu d'un CRLF", () => {
    const text = "event:progress\r\ndata:{\"x\":\"é\"}\r\n\r\nevent:done\r\ndata:{}\r\n\r\n";
    const oneByOne = parse([...text]);

    expect(oneByOne).toEqual([
      { event: "progress", data: '{"x":"é"}' },
      { event: "done", data: "{}" },
    ]);
  });

  it("ignore les commentaires de maintien de connexion", () => {
    expect(parse([":ping\n\n", "data: ok\n\n"])).toEqual([{ event: "message", data: "ok" }]);
  });

  it("joint les lignes data multiples", () => {
    expect(parse(["data: a\ndata: b\n\n"])).toEqual([{ event: "message", data: "a\nb" }]);
  });

  it("émet un dernier événement même sans ligne vide finale", () => {
    expect(parse(["event: done\ndata: {}"])).toEqual([{ event: "done", data: "{}" }]);
  });
});

describe("readSse", () => {
  it("lit un flux d'octets découpé au milieu d'un caractère UTF-8", async () => {
    const bytes = new TextEncoder().encode("data: café\n\n");
    const stream = new ReadableStream<Uint8Array>({
      start(controller) {
        controller.enqueue(bytes.slice(0, 10)); // coupe le « é » en deux
        controller.enqueue(bytes.slice(10));
        controller.close();
      },
    });
    const messages: SseMessage[] = [];

    await readSse(stream, (m) => messages.push(m));

    expect(messages).toEqual([{ event: "message", data: "café" }]);
  });
});
