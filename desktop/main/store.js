// Dados do app no computador: frases, configurações e rascunho, num arquivo JSON na pasta do usuário.
// Grava num arquivo temporário e troca de nome, para nunca deixar o arquivo pela metade.
import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";
import { DEFAULT_SYNC_URL } from "./sync.js";
import { isDefinition, cleanChunks, cleanLevel, cleanMeaning, cleanNotes, explainLang } from "./ai.js";
import { clampCount, exColorValue, exMark } from "../renderer/lib/examples.mjs";
import { cleanRepeats } from "../renderer/lib/training.mjs";

export const ACTIVE = 0, LEARNED = 1, DELETED = 2;

const DEFAULT_SETTINGS = {
  dailyGoal: 10,
  goalModified: 0,
  goalDirty: false,
  dayResetAt: 0,
  dayResetModified: 0,
  dayResetDirty: false,
  allResetAt: 0,
  allResetModified: 0,
  allResetDirty: false,
  copyMode: "chat",
  aiEnabled: true,
  /** Corrige no próprio computador, sem o ChatGPT (sem chave, é sempre assim). */
  offlineFix: false,
  mergeLines: true,
  animations: true,
  // "light", "amoled" (preto puro) ou "auto" (segue o sistema)
  theme: "light",
  alwaysOnTop: false,
  startAtLogin: false,
  // Áudio das frases (ElevenLabs): ligado/desligado e a voz escolhida
  ttsEnabled: false,
  ttsVoiceId: "",
  ttsVoiceName: "",
  // Pasta onde ficam os áudios ("" = a padrão, na pasta Música)
  ttsAudioDir: "",
  // Aba de treino: frases escondidas (só os áudios) e quantas vezes tocar cada frase (id → 2 a 10)
  trainHideText: false,
  // Os contadores e a meta do dia escondidos (fica só a barra que mostra de novo)
  statsHidden: false,
  trainRepeats: {},
  // Função de teste: na aba de treino, destaca a palavra que o áudio está falando
  wordHighlight: false,
  // ChatGPT (API da OpenAI): botão "Traduzir" na lista
  translateEnabled: false,
  // Tradução linha a linha automática: toda frase nova já é traduzida ao salvar
  translateAuto: false,
  // Definição em inglês: as frases novas vêm com as definições em inglês, no lugar da tradução em português
  defineEnabled: false,
  // Explicar estrutura em partes: as frases novas vêm com cada termo, expressão e colocação explicados em inglês
  partsEnabled: false,
  // As frases novas que ainda esperam a tradução automática (só o autoqueue.js mexe)
  translateQueue: [],
  // Último envio ao Anki: id da frase → [resumo do card, hora] (só o main.js mexe)
  ankiSent: {},
  /** Baralhos do Anki já usados aqui: o primeiro é o do último envio. */
  ankiDecks: [],
  // Identificador de expressões (sublinha as expressões na frase e na tradução linha a linha) e
  // Selecionador de contexto ("Entender significado" ao selecionar parte da frase): só um dos dois
  // fica ligado. Idioma do "Entender significado": "pt" (tradução e explicação em português do
  // Brasil) ou "en" (só a explicação, em inglês)
  exprEnabled: false,
  ctxEnabled: false,
  ctxLang: "pt",
  // Nível de inglês (A1 a C2): as traduções e as explicações do ChatGPT seguem o nível
  level: "A1",
  // Gerador de exemplos de uso (botão ao lado da contagem de frases): destaque da expressão nos
  // exemplos ("u" sublinhado ou "b" negrito), cor dos exemplos e a última quantidade escolhida
  examplesEnabled: false,
  examplesMark: "u",
  examplesColor: "blue",
  examplesCount: 5,
  // Consumo do ChatGPT neste computador: tokens e dólares (preço do gpt-6-luna)
  gptUsage: null,
  // Saldo da conta da OpenAI informado pelo usuário (US$) e quanto foi gasto desde então
  gptBalance: 0,
  gptBalanceUsed: 0,
  gptBalanceAt: 0,
  shortcut: "CommandOrControl+Alt+F",
  lockAfterMs: 0,
  lastUpdateCheck: 0,
  window: null,
};

// Configurações que vão para o celular pela sincronização: id do registro → campo daqui
const SYNCED = {
  goal: { key: "dailyGoal", clean: (v) => Math.max(1, Math.min(100, Math.round(Number(v) || 10))) },
  dayReset: { key: "dayResetAt", clean: (v) => Math.max(0, Math.round(Number(v) || 0)) },
  allReset: { key: "allResetAt", clean: (v) => Math.max(0, Math.round(Number(v) || 0)) },
};
const INTERNAL = new Set(Object.keys(SYNCED).flatMap((id) => [`${id}Modified`, `${id}Dirty`, id === "goal" ? null : SYNCED[id].key]).filter(Boolean));

/** Contagem vazia do consumo do ChatGPT. */
export function emptyUsage(since = 0) {
  return { input: 0, cached: 0, output: 0, cost: 0, calls: 0, phrases: 0, phrasesCost: 0, since };
}

// Só mudam pelos próprios métodos (não por setSettings)
const OWN = new Set(["translateQueue", "ankiSent", "ankiDecks", "ttsVoiceId", "ttsVoiceName", "ttsAudioDir", "gptUsage", "gptBalance", "gptBalanceUsed", "gptBalanceAt"]);

/** A frase já tem a tradução linha a linha ou a definição em inglês. */
export const explained = (p) => !!p.tr || isDefinition(p.nt);

/** Tradução e meaning de uma frase, como vêm da sincronização (só o que for válido). */
function extrasOf(d) {
  const out = {};
  const tr = cleanChunks(d?.tr);
  const mn = cleanMeaning(d?.mn);
  const nt = cleanNotes(d?.nt);
  if (tr) out.tr = tr;
  if (mn) out.mn = mn;
  if (nt) out.nt = nt;
  return out;
}

const DEFAULT_SYNC = { url: DEFAULT_SYNC_URL, code: "", lastSeq: 0, lastSyncAt: 0, lastError: "" };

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

  /**
   * Apaga de uma vez as frases da lista com esses ids (as aprendidas ou já apagadas ficam como estão).
   * Vai para o celular pela sincronização. Devolve as frases apagadas.
   */
  deleteMany(ids) {
    const want = new Set(ids);
    const t = this.now();
    const out = [];
    for (const p of this.data.phrases) {
      if (!want.has(p.id) || p.status !== ACTIVE) continue;
      p.status = DELETED;
      p.statusAt = t;
      p.modified = Math.max(t, p.modified + 1);
      p.dirty = true;
      out.push(p);
    }
    if (out.length) this.changed("phrases");
    return out;
  }

  /**
   * Tradução ({tr}), meaning ({mn}) ou explicações do Identificador de expressões ({nt}) de uma frase;
   * null apaga. Vai para o celular pela sincronização.
   */
  setExtras(id, patch) {
    const p = this.find(id);
    if (!p) return null;
    for (const k of ["tr", "mn", "nt"]) {
      if (!(k in patch)) continue;
      const v = k === "tr" ? cleanChunks(patch[k]) : k === "mn" ? cleanMeaning(patch[k]) : patch[k] == null ? null : cleanNotes(patch[k]);
      if (v) p[k] = v;
      else delete p[k];
    }
    const t = this.now();
    p.modified = Math.max(t, p.modified + 1);
    p.dirty = true;
    this.changed("phrases");
    return p;
  }

  // ---------- Consumo do ChatGPT ----------

  get gptUsage() {
    return this.data.settings.gptUsage || emptyUsage(0);
  }

  /** Soma os tokens de um pedido. */
  addGptUsage(u, cost) {
    const s = this.data.settings;
    const g = { ...emptyUsage(this.now()), ...(s.gptUsage || {}) };
    g.input += u.input || 0;
    g.cached += u.cached || 0;
    g.output += u.output || 0;
    g.cost += cost;
    g.calls += 1;
    s.gptUsage = g;
    if (s.gptBalance > 0) s.gptBalanceUsed = (s.gptBalanceUsed || 0) + cost;
    this.changed("settings");
    return g;
  }

  /** Frases traduzidas e quanto custaram (para estimar quantas mais o saldo traduz). */
  saveTranslateQueue(list) {
    if (JSON.stringify(list) === JSON.stringify(this.data.settings.translateQueue)) return;
    this.data.settings.translateQueue = list;
    this.scheduleSave();
  }

  /** Guarda o último envio ao Anki (sem as frases que já saíram do app; dos exemplos, os 1000 últimos) e o baralho dele. */
  saveAnkiSent(sent, deck) {
    const all = Object.entries(sent);
    const ex = new Set(all.filter(([id]) => id.startsWith("ex-")).sort((a, b) => b[1][1] - a[1][1]).slice(0, 1000).map(([id]) => id));
    this.data.settings.ankiSent = Object.fromEntries(all.filter(([id]) => ex.has(id) || this.find(id)));
    this.data.settings.ankiDecks = [deck, ...(this.data.settings.ankiDecks || []).filter((d) => d !== deck)].slice(0, 12);
    this.scheduleSave();
  }

  countTranslated(phrases, cost) {
    const g = { ...emptyUsage(this.now()), ...(this.data.settings.gptUsage || {}) };
    g.phrases += phrases;
    g.phrasesCost += cost;
    this.data.settings.gptUsage = g;
    this.changed("settings");
  }

  /** Zera a contagem de tokens (o saldo informado continua valendo). */
  resetGptUsage() {
    this.data.settings.gptUsage = emptyUsage(this.now());
    this.changed("settings");
  }

  /** Saldo da conta da OpenAI em dólares, como aparece no site (0 = não informado). */
  setGptBalance(dollars) {
    const s = this.data.settings;
    const v = Math.round(Math.max(0, Math.min(100000, Number(dollars) || 0)) * 100) / 100;
    s.gptBalance = v;
    s.gptBalanceUsed = 0;
    s.gptBalanceAt = v ? this.now() : 0;
    this.changed("settings");
    return s;
  }

  // ---------- Configurações ----------

  get settings() {
    return this.data.settings;
  }

  setSettings(patch) {
    const s = this.data.settings;
    for (const [k, v] of Object.entries(patch || {})) {
      if (!(k in DEFAULT_SETTINGS) || INTERNAL.has(k)) continue;
      if (k === "dailyGoal") this.setSynced("goal", v);
      else if (k === "copyMode") s.copyMode = v === "rich" ? "rich" : "chat";
      else if (OWN.has(k)) continue; // só pelos próprios métodos
      else if (k === "ttsEnabled") s.ttsEnabled = !!v && !!s.ttsVoiceId;
      else if (k === "trainHideText" || k === "statsHidden" || k === "wordHighlight") s[k] = !!v;
      else if (k === "trainRepeats") s.trainRepeats = cleanRepeats(v);
      else if (k === "ctxLang") s.ctxLang = explainLang(v);
      else if (k === "level") s.level = cleanLevel(v);
      else if (k === "examplesEnabled") s.examplesEnabled = !!v;
      else if (k === "examplesMark") s.examplesMark = exMark(v);
      else if (k === "examplesColor") s.examplesColor = exColorValue(v);
      else if (k === "examplesCount") s.examplesCount = clampCount(v);
      else if (k === "exprEnabled") {
        s.exprEnabled = !!v;
        // Não dá para usar junto com o Selecionador de contexto; e sublinha as partes da tradução
        if (s.exprEnabled) {
          s.ctxEnabled = false;
          s.translateEnabled = true;
        }
      } else if (k === "ctxEnabled") {
        s.ctxEnabled = !!v;
        if (s.ctxEnabled) s.exprEnabled = false;
      } else if (k === "translateEnabled") {
        s.translateEnabled = !!v;
        if (!s.translateEnabled) {
          s.exprEnabled = false;
          s.translateAuto = false;
        }
      } else if (k === "translateAuto") {
        s.translateAuto = !!v;
        // Precisa da tradução linha a linha ligada
        if (s.translateAuto) {
          s.translateEnabled = true;
          s.defineEnabled = false;
          s.partsEnabled = false;
        }
      } else if (k === "defineEnabled") {
        s.defineEnabled = !!v;
        // As frases novas vêm em inglês: a tradução automática para o português para
        if (s.defineEnabled) s.translateAuto = s.partsEnabled = false;
      } else if (k === "partsEnabled") {
        s.partsEnabled = !!v;
        // Só um jeito de explicar as frases novas de cada vez
        if (s.partsEnabled) s.translateAuto = s.defineEnabled = false;
      }
      else s[k] = v;
    }
    this.changed("settings");
    return s;
  }

  /** Voz do ElevenLabs para o áudio das frases (vazia = nenhuma; desliga o áudio). */
  setVoice(id, name) {
    const s = this.data.settings;
    s.ttsVoiceId = String(id || "");
    s.ttsVoiceName = s.ttsVoiceId ? String(name || "").slice(0, 100) : "";
    if (!s.ttsVoiceId) s.ttsEnabled = false;
    this.changed("settings");
    return s;
  }

  /** Pasta dos áudios das frases ("" volta para a padrão). */
  setAudioDir(dir) {
    this.data.settings.ttsAudioDir = String(dir || "");
    this.changed("settings");
    return this.data.settings;
  }

  /** Muda uma configuração sincronizada e marca para enviar. */
  setSynced(id, value) {
    const s = this.data.settings;
    const { key, clean } = SYNCED[id];
    const v = clean(value);
    if (v === s[key]) return false;
    s[key] = v;
    s[`${id}Modified`] = Math.max(this.now(), (s[`${id}Modified`] || 0) + 1);
    s[`${id}Dirty`] = true;
    return true;
  }

  /** Zera os contadores de hoje ("day") ou de todos os tempos ("all"), sem apagar frases. */
  resetCounters(which) {
    const id = which === "all" ? "allReset" : "dayReset";
    this.setSynced(id, Math.max(this.now(), (this.data.settings[SYNCED[id].key] || 0) + 1));
    this.changed("settings");
    return this.data.settings;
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
    // Endereço vazio (de uma versão anterior do app) vale como o servidor padrão
    if (!this.data.sync.url) this.data.sync.url = DEFAULT_SYNC_URL;
    return this.data.sync;
  }

  /** Endereço vazio = servidor padrão. Código vazio = sincronização desligada. */
  setSyncConfig(url, code) {
    url = url || DEFAULT_SYNC_URL;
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
    const s = this.data.settings;
    for (const id of Object.keys(SYNCED)) if (s[`${id}Modified`] > 0) s[`${id}Dirty`] = true;
    this.scheduleSave();
  }

  /** Registros que mudaram aqui e ainda não foram para o servidor. */
  dirtyRecords() {
    const out = this.data.phrases.filter((p) => p.dirty).map((p) => {
      // tr e mn vão sempre (null = sem): assim apagar a tradução também chega no outro aparelho
      const data = { content: p.content, plain: p.plain, created: p.created, status: p.status, statusAt: p.statusAt, tr: p.tr || null, mn: p.mn || null, nt: p.nt || null };
      return { id: p.id, kind: "phrase", modified: p.modified, data };
    });
    const s = this.data.settings;
    for (const [id, { key }] of Object.entries(SYNCED)) {
      if (s[`${id}Dirty`]) out.push({ id, kind: "setting", modified: s[`${id}Modified`], data: { value: s[key] } });
    }
    return out;
  }

  /** Depois de enviar: limpa a marca, se ninguém mexeu de novo enquanto enviava. */
  markClean(records) {
    for (const r of records) {
      if (r.kind === "phrase") {
        const p = this.find(r.id);
        if (p && p.modified === r.modified) p.dirty = false;
      } else if (SYNCED[r.id] && this.data.settings[`${r.id}Modified`] === r.modified) {
        this.data.settings[`${r.id}Dirty`] = false;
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
          ...extrasOf(d),
        };
        if (!p) {
          this.data.phrases.push(next);
          changedPhrases++;
        } else {
          // Veio de um aparelho com o app antigo (sem tradução nem meaning): fica o que já estava aqui
          if (p.content === next.content) {
            if (!next.tr && p.tr && !("tr" in d)) next.tr = p.tr;
            if (!next.mn && p.mn && !("mn" in d)) next.mn = p.mn;
            if (!next.nt && p.nt && !("nt" in d)) next.nt = p.nt;
          }
          const same = p.content === next.content && p.status === next.status && p.statusAt === next.statusAt && p.created === next.created
            && JSON.stringify(p.tr || null) === JSON.stringify(next.tr || null) && JSON.stringify(p.mn || null) === JSON.stringify(next.mn || null)
            && JSON.stringify(p.nt || null) === JSON.stringify(next.nt || null);
          delete p.tr;
          delete p.mn;
          delete p.nt;
          Object.assign(p, next);
          if (!same) changedPhrases++;
        }
      } else if (r.kind === "setting" && SYNCED[r.id]) {
        const s = this.data.settings;
        const { key, clean } = SYNCED[r.id];
        if ((s[`${r.id}Modified`] || 0) > r.modified) continue;
        const v = clean(d.value);
        if (v !== s[key]) changedSettings++;
        s[key] = v;
        s[`${r.id}Modified`] = r.modified;
        s[`${r.id}Dirty`] = false;
      }
    }
    if (changedPhrases) this.changed("phrases");
    if (changedSettings) this.changed("settings");
    if (!changedPhrases && !changedSettings) this.scheduleSave();
    return changedPhrases + changedSettings;
  }
}
