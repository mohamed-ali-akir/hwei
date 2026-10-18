import { describe, expect, it } from "vitest";
import { fromLocalInput, isOverdue, toLocalInput } from "./format";

describe("format", () => {
  it("un champ datetime-local fait l'aller-retour sans décalage horaire", () => {
    const iso = fromLocalInput("2026-10-21T18:00");

    expect(iso).not.toBeNull();
    expect(toLocalInput(iso)).toBe("2026-10-21T18:00");
  });

  it("une valeur vide ou invalide donne null ou une chaîne vide", () => {
    expect(fromLocalInput("")).toBeNull();
    expect(fromLocalInput("pas une date")).toBeNull();
    expect(toLocalInput(null)).toBe("");
  });

  it("détecte une échéance dépassée", () => {
    const now = new Date("2026-10-19T10:00:00Z");

    expect(isOverdue("2026-10-19T09:00:00Z", now)).toBe(true);
    expect(isOverdue("2026-10-19T11:00:00Z", now)).toBe(false);
    expect(isOverdue(null, now)).toBe(false);
  });
});
