// Dados do app no computador: frases, configurações e rascunho, num arquivo JSON na pasta do usuário.
// Grava num arquivo temporário e troca de nome, para nunca deixar o arquivo pela metade.
import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";

export const ACTIVE = 0, LEARNED = 1, DELETED = 2;

const DEFAULT_SETTINGS = {
  dailyGoal: 10,
  goalModified: 0,
  goalDirty: false,
  aiEnabled: true,
  mergeLines: true,
  animations: true,
  alwaysOnTop: false,
  shortcut: "CommandOrControl+Alt+F",
  lockAfterMs: 0,
  lastUpdateCheck: 0,
  window: null,
};

const DEFAULT_SYNC = { url: "", code: "", lastSeq: 0, lastSyncAt: 0, lastError: "" };

export class Store {
  constructor(dir, { now = () => Date.now() } = {}) {
    this.dir = dir;
    this.file = path.join(dir, "frases.json");
    this.now = now;
    this.timer = null;
    this.listeners = new Set();
    this.data = { v: 1, phrases: [], settings: { ...DEFAULT_SETTINGS }, sync: { ...DEFAULT_SYNC }, draft: null };
    this.load();
  }

  load() {
    for (const f of [this.file, this.file + ".bak"]) {
      try {
        const o = JSON.parse(fs.readFileSync(f, "utf8"));
        this.data = {
          v: 1,
          phrases: Array.isArray(o.phrases) ? o.phrases.filter((p) => p && typeof p.id === "string") : [],
          settings: { ...DEFAULT_SETTINGS, ...(o.settings || {}) },
          sync: { ...DEFAULT_SYNC, ...(o.sync || {}) },
          draft: typeof o.draft === "string" ? o.draft : null,
        };
        return;
      } catch {
        // tenta a cópia de segurança, ou começa vazio
      }
    }
  }

  onChange(fn) {
    this.listeners.add(fn);
    return () => this.listeners.delete(fn);
  }

  changed(what) {
    this.scheduleSave();
    for (const fn of this.listeners) fn(what);
  }

  scheduleSave() {
    clearTimeout(this.timer);
    this.timer = setTimeout(() => this.flush(), 150);
  }

  flush() {
    clearTimeout(this.timer);
    this.timer = null;
    fs.mkdirSync(this.dir, { recursive: true });
    const tmp = this.file + ".tmp";
    fs.writeFileSync(tmp, JSON.stringify(this.data));
    try {
      if (fs.existsSync(this.file)) fs.copyFileSync(this.file, this.file + ".bak");
    } catch {
      // sem cópia de segurança desta vez
    }
    fs.renameSync(tmp, this.file);
  }

  // ---------- Frases ----------

  get phrases() {
    return this.data.phrases;
  }

  find(id) {
    return this.data.phrases.find((p) => p.id === id);
  }

  add(content, plain) {
    const t = this.now();
    const p = { id: crypto.randomUUID(), content, plain, created: t, status: ACTIVE, statusAt: 0, modified: t, dirty: true };
    this.data.phrases.push(p);
    this.changed("phrases");
    return p;
  }

  setStatus(id, status) {
    const p = this.find(id);
    if (!p) return null;
    const t = this.now();
    p.status = status;
    p.statusAt = t;
    p.modified = Math.max(t, p.modified + 1);
    p.dirty = true;
    this.changed("phrases");
    return p;
  }

  // ---------- Configurações ----------

  get settings() {
    return this.data.settings;
  }

  setSettings(patch) {
    const s = this.data.settings;
    for (const [k, v] of Object.entries(patch || {})) {
      if (!(k in DEFAULT_SETTINGS) || k === "goalModified" || k === "goalDirty") continue;
      if (k === "dailyGoal") {
        const g = Math.max(1, Math.min(100, Math.round(Number(v) || 10)));
        if (g !== s.dailyGoal) {
          s.dailyGoal = g;
          s.goalModified = Math.max(this.now(), s.goalModified + 1);
          s.goalDirty = true;
        }
      } else {
        s[k] = v;
      }
    }
    this.changed("settings");
    return s;
  }

  get draft() {
    return this.data.draft;
  }

  setDraft(json) {
    this.data.draft = json || null;
    this.scheduleSave();
  }

  // ---------- Sincronização ----------

  get sync() {
    return this.data.sync;
  }

  setSyncConfig(url, code) {
    const s = this.data.sync;
    const changed = s.url !== url || s.code !== code;
    s.url = url;
    s.code = code;
    if (changed) {
      // Servidor ou código novo: começa do zero e manda tudo deste computador para lá
      s.lastSeq = 0;
      s.lastError = "";
      this.markAllDirty();
    }
    this.changed("sync");
  }

  setSyncState(patch) {
    Object.assign(this.data.sync, patch);
    this.changed("sync");
  }

  markAllDirty() {
    for (const p of this.data.phrases) p.dirty = true;
    if (this.data.settings.goalModified > 0) this.data.settings.goalDirty = true;
    this.scheduleSave();
  }

  /** Registros que mudaram aqui e ainda não foram para o servidor. */
  dirtyRecords() {
    const out = this.data.phrases.filter((p) => p.dirty).map((p) => ({
      id: p.id,
      kind: "phrase",
      modified: p.modified,
      data: { content: p.content, plain: p.plain, created: p.created, status: p.status, statusAt: p.statusAt },
    }));
    const s = this.data.settings;
    if (s.goalDirty) out.push({ id: "goal", kind: "setting", modified: s.goalModified, data: { value: s.dailyGoal } });
    return out;
  }

  /** Depois de enviar: limpa a marca, se ninguém mexeu de novo enquanto enviava. */
  markClean(records) {
    for (const r of records) {
      if (r.kind === "phrase") {
        const p = this.find(r.id);
        if (p && p.modified === r.modified) p.dirty = false;
      } else if (r.id === "goal" && this.data.settings.goalModified === r.modified) {
        this.data.settings.goalDirty = false;
      }
    }
    this.scheduleSave();
  }

  /** Aplica o que veio do servidor; a versão mais nova vence. Devolve quantas coisas mudaram aqui. */
  applyRemote(records) {
    let changedPhrases = 0, changedSettings = 0;
    for (const r of records) {
      const d = r.data || {};
      if (r.kind === "phrase") {
        const p = this.find(r.id);
        if (p && p.modified > r.modified) continue;
        const next = {
          id: r.id,
          content: String(d.content ?? ""),
          plain: String(d.plain ?? ""),
          created: Number(d.created) || r.modified,
          status: [ACTIVE, LEARNED, DELETED].includes(d.status) ? d.status : ACTIVE,
          statusAt: Number(d.statusAt) || 0,
          modified: r.modified,
          dirty: false,
        };
        if (!p) {
          this.data.phrases.push(next);
          changedPhrases++;
        } else {
          const same = p.content === next.content && p.status === next.status && p.statusAt === next.statusAt && p.created === next.created;
          Object.assign(p, next);
          if (!same) changedPhrases++;
        }
      } else if (r.kind === "setting" && r.id === "goal") {
        const s = this.data.settings;
        if (s.goalModified > r.modified) continue;
        const g = Math.max(1, Math.min(100, Math.round(Number(d.value) || 10)));
        if (g !== s.dailyGoal) changedSettings++;
        s.dailyGoal = g;
        s.goalModified = r.modified;
        s.goalDirty = false;
      }
    }
    if (changedPhrases) this.changed("phrases");
    if (changedSettings) this.changed("settings");
    if (!changedPhrases && !changedSettings) this.scheduleSave();
    return changedPhrases + changedSettings;
  }
}
