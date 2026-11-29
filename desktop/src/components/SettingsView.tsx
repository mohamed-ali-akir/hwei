import { useEffect, useState, type FormEvent } from "react";
import { useHwei } from "../hooks/useHwei";
import {
  downloadVoiceModel,
  errorMessage,
  getAutostart,
  isTauri,
  onModelDownload,
  openUrl,
  setAutostart,
  voiceModels,
  type Profile,
  type Project,
  type Settings,
  type VoiceMode,
  type VoiceModel,
} from "../lib/platform";
import type { GoogleStatus, MonthlyUsage } from "../lib/types";

const STATUS_TEXT = {
  loading: "Connexion…",
  "needs-token": "Jeton d'API manquant",
  offline: "Serveur injoignable",
  unauthorized: "Jeton refusé",
  online: "Connecté",
} as const;

const PROFILE_EXAMPLE = `[
  {
    "name": "mode dev",
    "description": "Ouvre Hwei, lance la base et le front",
    "steps": [
      { "type": "openProject", "project": "Hwei" },
      { "type": "run", "program": "docker", "args": ["compose", "up", "-d"], "cwd": "C:\\\\chemin\\\\vers\\\\hwei" },
      { "type": "openUrl", "url": "http://localhost:1420" }
    ]
  }
]`;

export function SettingsView() {
  const { api, settings, status, updateSettings, updateToken, retry } = useHwei();
  const [draft, setDraft] = useState<Settings>(settings);
  const [profilesText, setProfilesText] = useState(JSON.stringify(settings.profiles, null, 2));
  const [token, setToken] = useState("");
  const [google, setGoogle] = useState<GoogleStatus | null>(null);
  const [usage, setUsage] = useState<MonthlyUsage | null>(null);
  const [autostart, setAutostartState] = useState<boolean | null>(null);
  const [message, setMessage] = useState<{ ok: boolean; text: string } | null>(null);
  const [models, setModels] = useState<VoiceModel[]>([]);
  const [download, setDownload] = useState<{ id: string; percent: number } | null>(null);

  useEffect(() => {
    voiceModels().then(setModels, () => setModels([]));
    let stop = () => {};
    let disposed = false;
    void onModelDownload(({ id, received, total }) =>
      setDownload({ id, percent: Math.round((received / Math.max(total, 1)) * 100) }),
    ).then((unlisten) => (disposed ? unlisten() : (stop = unlisten)));
    return () => {
      disposed = true;
      stop();
    };
  }, []);

  async function installModel(id: string) {
    setDownload({ id, percent: 0 });
    await attempt(async () => {
      await downloadVoiceModel(id);
      setModels(await voiceModels());
    }, "Modèle vocal installé.");
    setDownload(null);
  }

  const selectedModel = models.find((m) => m.id === draft.voice.model);

  useEffect(() => setDraft(settings), [settings]);

  useEffect(() => {
    if (!api || status !== "online") {
      return;
    }
    api.googleStatus().then(setGoogle, () => setGoogle(null));
    api.usage().then(setUsage, () => setUsage(null));
  }, [api, status]);

  useEffect(() => {
    getAutostart().then(setAutostartState, () => setAutostartState(null));
  }, []);

  async function attempt(operation: () => Promise<unknown>, success: string) {
    setMessage(null);
    try {
      await operation();
      setMessage({ ok: true, text: success });
    } catch (e) {
      setMessage({ ok: false, text: errorMessage(e) });
    }
  }

  async function saveConnection(event: FormEvent) {
    event.preventDefault();
    await attempt(async () => {
      await updateSettings({ ...settings, backendUrl: draft.backendUrl.trim() });
      if (token.trim()) {
        await updateToken(token);
        setToken("");
      }
      retry();
    }, "Connexion enregistrée.");
  }

  async function savePreferences(event: FormEvent) {
    event.preventDefault();
    let profiles: Profile[];
    try {
      const parsed: unknown = JSON.parse(profilesText || "[]");
      if (!Array.isArray(parsed)) {
        throw new Error("Les profils doivent être une liste JSON");
      }
      profiles = parsed as Profile[];
    } catch (e) {
      setMessage({ ok: false, text: `Profils : ${errorMessage(e)}` });
      return;
    }
    await attempt(() => updateSettings({ ...draft, backendUrl: settings.backendUrl, profiles }), "Réglages enregistrés.");
  }

  function updateProject(index: number, patch: Partial<Project>) {
    setDraft({ ...draft, projects: draft.projects.map((p, i) => (i === index ? { ...p, ...patch } : p)) });
  }

  return (
    <div className="page settings">
      <header className="page-header">
        <h1>Réglages</h1>
        <span className={`status status--${status}`}>{STATUS_TEXT[status]}</span>
      </header>

      {message && <div className={message.ok ? "notice" : "error"} role="status">{message.text}</div>}

      <form className="card" onSubmit={(e) => void saveConnection(e)}>
        <h2>Connexion au serveur</h2>
        <label>
          Adresse du serveur Hwei
          <input value={draft.backendUrl} placeholder="http://127.0.0.1:8080"
            onChange={(e) => setDraft({ ...draft, backendUrl: e.target.value })} />
        </label>
        {isTauri() && (
          <p className="muted small">
            Le serveur doit tourner sur ce PC : seules les adresses http://127.0.0.1:… et http://localhost:… sont acceptées,
            pour que le jeton ne parte jamais vers une autre machine. L'iPhone, lui, passe par Tailscale (docs/iphone.md).
          </p>
        )}
        <label>
          Jeton d'API (valeur de HWEI_API_TOKEN dans .env)
          <input type="password" autoComplete="off" value={token} onChange={(e) => setToken(e.target.value)}
            placeholder={status === "needs-token" ? "Colle ton jeton ici" : "Laisser vide pour garder le jeton actuel"} />
        </label>
        <div className="row">
          <button type="submit" className="primary">Enregistrer</button>
          <button type="button" onClick={retry}>Tester la connexion</button>
        </div>
      </form>

      <section className="card">
        <h2>Google (agenda et mails)</h2>
        {!google ? (
          <p className="muted">Disponible une fois connecté au serveur.</p>
        ) : !google.configured ? (
          <p className="muted">
            Ajoute GOOGLE_CLIENT_ID et GOOGLE_CLIENT_SECRET dans le fichier .env du serveur (voir le README), puis redémarre-le.
          </p>
        ) : google.connected ? (
          <div className="row">
            <span>Connecté{google.email ? ` : ${google.email}` : ""}</span>
            <button type="button" onClick={() => void attempt(async () => {
              await api!.googleDisconnect();
              setGoogle(await api!.googleStatus());
            }, "Compte Google déconnecté.")}>
              Déconnecter
            </button>
          </div>
        ) : (
          <div className="row">
            <button type="button" className="primary" onClick={() => void attempt(async () => {
              const { authorizationUrl } = await api!.googleConnect();
              await openUrl(authorizationUrl);
            }, "Termine la connexion dans ton navigateur, puis clique sur Actualiser.")}>
              Connecter mon compte Google
            </button>
            <button type="button" onClick={() => api!.googleStatus().then(setGoogle, () => {})}>Actualiser</button>
          </div>
        )}
      </section>

      <section className="card">
        <h2>Coût de l'IA ce mois-ci</h2>
        {usage ? (
          <p>
            {usage.costUsd.toFixed(2)} $ sur {Number(usage.budgetUsd) === 0 ? "un budget illimité" : `${Number(usage.budgetUsd).toFixed(2)} $`}
            {" "}· {usage.requests} appel{usage.requests > 1 ? "s" : ""} au modèle
          </p>
        ) : (
          <p className="muted">Indisponible.</p>
        )}
      </section>

      <form className="card" onSubmit={(e) => void savePreferences(e)}>
        <h2>Appli PC</h2>
        <div className="grid-2">
          <label>
            Raccourci pour afficher Hwei
            <input value={draft.shortcut} onChange={(e) => setDraft({ ...draft, shortcut: e.target.value })} placeholder="Alt+Space" />
          </label>
          <label>
            Commande de l'éditeur de code
            <input value={draft.editorCommand} onChange={(e) => setDraft({ ...draft, editorCommand: e.target.value })} placeholder="code" />
          </label>
        </div>
        {isTauri() && autostart !== null && (
          <label className="checkbox">
            <input type="checkbox" checked={autostart} onChange={(e) => {
              const enabled = e.target.checked;
              void attempt(async () => {
                await setAutostart(enabled);
                setAutostartState(enabled);
              }, enabled ? "Hwei se lancera au démarrage de Windows." : "Lancement automatique désactivé.");
            }} />
            Lancer Hwei au démarrage de Windows
          </label>
        )}

        <h3>Voix</h3>
        {!isTauri() ? (
          <p className="muted small">La voix n'est disponible que dans l'appli Hwei.</p>
        ) : (
          <>
            <p className="muted small">
              Tout est transcrit sur ton PC par Whisper : aucun son n'est envoyé sur Internet.
              Dis « Hey Hwei » (prononcé « hé ouéï »), puis ta demande, ou maintiens le raccourci pendant que tu parles.
            </p>
            <div className="grid-2">
              <label>
                Mode
                <select value={draft.voice.mode}
                  onChange={(e) => setDraft({ ...draft, voice: { ...draft.voice, mode: e.target.value as VoiceMode } })}>
                  <option value="off">Désactivée</option>
                  <option value="pushToTalk">Raccourci seulement (appuyer pour parler)</option>
                  <option value="wakeWord">« Hey Hwei » + raccourci</option>
                </select>
              </label>
              <label>
                Raccourci à maintenir pour parler
                <input value={draft.voice.pushToTalkShortcut} placeholder="Alt+H"
                  onChange={(e) => setDraft({ ...draft, voice: { ...draft.voice, pushToTalkShortcut: e.target.value } })} />
              </label>
              <label>
                Modèle de reconnaissance
                <select value={draft.voice.model}
                  onChange={(e) => setDraft({ ...draft, voice: { ...draft.voice, model: e.target.value } })}>
                  {models.map((m) => (
                    <option key={m.id} value={m.id}>{m.label}{m.installed ? " ✓" : ""}</option>
                  ))}
                </select>
              </label>
              <div className="row">
                {selectedModel && !selectedModel.installed && (
                  <button type="button" disabled={download !== null} onClick={() => void installModel(selectedModel.id)}>
                    Télécharger le modèle ({Math.round(selectedModel.size / 1_000_000)} Mo)
                  </button>
                )}
                {selectedModel?.installed && <span className="muted small">Modèle installé</span>}
              </div>
            </div>
            {download && (
              <div className="progress-bar" role="progressbar" aria-valuenow={download.percent} aria-valuemin={0} aria-valuemax={100}>
                <div style={{ width: `${download.percent}%` }} />
              </div>
            )}
            <label className="checkbox">
              <input type="checkbox" checked={draft.voice.speakReplies}
                onChange={(e) => setDraft({ ...draft, voice: { ...draft.voice, speakReplies: e.target.checked } })} />
              Lire les réponses à voix haute quand je parle à Hwei
            </label>
          </>
        )}

        <h3>Projets que Hwei peut ouvrir</h3>
        <p className="muted small">Seuls les noms et descriptions sont envoyés au serveur, jamais les chemins.</p>
        {draft.projects.map((project, index) => (
          <div key={index} className="project-row">
            <input value={project.name} placeholder="Nom (ex. StagePilot)" aria-label="Nom du projet"
              onChange={(e) => updateProject(index, { name: e.target.value })} />
            <input value={project.path} placeholder="Chemin absolu du dossier" aria-label="Chemin du projet"
              onChange={(e) => updateProject(index, { path: e.target.value })} />
            <input value={project.description ?? ""} placeholder="Description (facultative)" aria-label="Description du projet"
              onChange={(e) => updateProject(index, { description: e.target.value || null })} />
            <button type="button" className="icon" aria-label={`Retirer ${project.name}`}
              onClick={() => setDraft({ ...draft, projects: draft.projects.filter((_, i) => i !== index) })}>
              ×
            </button>
          </div>
        ))}
        <button type="button" onClick={() => setDraft({ ...draft, projects: [...draft.projects, { name: "", path: "", description: null }] })}>
          Ajouter un projet
        </button>

        <h3>Profils de travail</h3>
        <p className="muted small">
          Suites d'étapes que Hwei peut lancer après ta confirmation : openProject, openUrl ou run (programme lancé sans shell).
        </p>
        <textarea className="code" rows={10} value={profilesText} spellCheck={false}
          onChange={(e) => setProfilesText(e.target.value)} placeholder={PROFILE_EXAMPLE} aria-label="Profils de travail (JSON)" />

        <div className="row">
          <button type="submit" className="primary">Enregistrer les réglages</button>
        </div>
      </form>
    </div>
  );
}
