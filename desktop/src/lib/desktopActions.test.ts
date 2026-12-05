import { describe, expect, it, vi } from "vitest";
import { ApiError, type HweiApi } from "./api";
import { DesktopActionRunner } from "./desktopActions";
import type { PendingAction } from "./types";

function action(overrides: Partial<PendingAction> = {}): PendingAction {
  return {
    id: "a1",
    conversationId: null,
    kind: "pc.open_project",
    executor: "DESKTOP",
    summary: "Ouvrir Hwei",
    payload: { project: "Hwei" },
    status: "APPROVED",
    result: null,
    createdAt: "",
    decidedAt: "",
    ...overrides,
  };
}

function fakeApi(report = vi.fn().mockResolvedValue({})) {
  return { reportResult: report, desktopApprovedActions: vi.fn().mockResolvedValue([]) } as unknown as HweiApi & {
    reportResult: typeof report;
  };
}

describe("DesktopActionRunner", () => {
  it("exécute une action confirmée et rend compte du succès", async () => {
    const api = fakeApi();
    const execute = vi.fn().mockResolvedValue("Projet ouvert");

    await new DesktopActionRunner(api, execute).handle(action());

    // Seul l'identifiant part vers la partie native, qui relit l'action chez le backend.
    expect(execute).toHaveBeenCalledWith("a1");
    expect(api.reportResult).toHaveBeenCalledWith("a1", true, "Projet ouvert");
  });

  it("rend compte d'un échec renvoyé par la partie native", async () => {
    const api = fakeApi();

    await new DesktopActionRunner(api, vi.fn().mockRejectedValue("Projet inconnu sur ce PC")).handle(action());

    expect(api.reportResult).toHaveBeenCalledWith("a1", false, "Projet inconnu sur ce PC");
  });

  it("ignore les actions non confirmées ou exécutées par le serveur", async () => {
    const execute = vi.fn();
    const runner = new DesktopActionRunner(fakeApi(), execute);

    await runner.handle(action({ status: "PENDING" }));
    await runner.handle(action({ executor: "SERVER" }));

    expect(execute).not.toHaveBeenCalled();
  });

  it("ne lance jamais deux fois la même action en parallèle", async () => {
    let finish: (value: string) => void = () => {};
    const execute = vi.fn().mockReturnValue(new Promise<string>((resolve) => (finish = resolve)));
    const runner = new DesktopActionRunner(fakeApi(), execute);

    const first = runner.handle(action());
    await runner.handle(action());
    finish("ok");
    await first;

    expect(execute).toHaveBeenCalledTimes(1);
  });

  it("renvoie le compte rendu perdu au rattrapage, sans relancer l'action", async () => {
    const report = vi.fn().mockRejectedValueOnce(new TypeError("Failed to fetch")).mockResolvedValue({});
    const api = fakeApi(report);
    const execute = vi.fn().mockResolvedValue("Projet ouvert");
    const onDone = vi.fn();
    const runner = new DesktopActionRunner(api, execute, onDone);

    await expect(runner.handle(action())).rejects.toThrow("Failed to fetch");
    vi.mocked(api.desktopApprovedActions).mockResolvedValue([action()]);
    await runner.catchUp();

    expect(execute).toHaveBeenCalledTimes(1);
    expect(report).toHaveBeenCalledTimes(2);
    expect(report).toHaveBeenLastCalledWith("a1", true, "Projet ouvert");
    expect(onDone).toHaveBeenCalledTimes(1);
  });

  it("n'envoie pas un second compte rendu tant que le premier est en route", async () => {
    let answer: (value: unknown) => void = () => {};
    const report = vi.fn().mockReturnValue(new Promise((resolve) => (answer = resolve)));
    const api = fakeApi(report);
    const onDone = vi.fn();
    const runner = new DesktopActionRunner(api, vi.fn().mockResolvedValue("ok"), onDone);

    const first = runner.handle(action());
    await vi.waitFor(() => expect(report).toHaveBeenCalledTimes(1));
    // L'événement revient (ou le rattrapage passe) pendant que le compte rendu est en route.
    const second = runner.handle(action());
    answer({});
    await Promise.all([first, second]);

    expect(report).toHaveBeenCalledTimes(1);
    expect(onDone).toHaveBeenCalledTimes(1);
  });

  it("un compte rendu en échec n'empêche pas le rattrapage des actions suivantes", async () => {
    const report = vi.fn((id: string) => (id === "a1" ? Promise.reject(new TypeError("Failed to fetch")) : Promise.resolve({})));
    const api = fakeApi(report as unknown as ReturnType<typeof vi.fn>);
    vi.mocked(api.desktopApprovedActions).mockResolvedValue([action({ id: "a1" }), action({ id: "a2" })]);
    const execute = vi.fn().mockResolvedValue("ok");
    const runner = new DesktopActionRunner(api, execute);

    await expect(runner.catchUp()).rejects.toThrow("Failed to fetch");

    expect(execute).toHaveBeenCalledWith("a2");
    expect(report).toHaveBeenCalledWith("a2", true, "ok");
  });

  it("ne relance pas une action déjà traitée si son événement revient", async () => {
    const execute = vi.fn().mockResolvedValue("ok");
    const runner = new DesktopActionRunner(fakeApi(), execute);

    await runner.handle(action());
    await runner.handle(action());
    await runner.catchUp();

    expect(execute).toHaveBeenCalledTimes(1);
  });

  it("ignore un conflit : l'action a déjà été traitée ailleurs", async () => {
    const api = fakeApi(vi.fn().mockRejectedValue(new ApiError("déjà fait", 409)));

    await expect(new DesktopActionRunner(api, vi.fn().mockResolvedValue("ok")).handle(action())).resolves.toBeUndefined();
  });
});
