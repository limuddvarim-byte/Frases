// Rascunho de Frases para computador: janela, dados, sincronização, IA, leitor de imagens e atalhos.
import { app, BrowserWindow, Menu, ipcMain, protocol, dialog, clipboard, ClipboardItem, shell, globalShortcut, safeStorage, powerMonitor, nativeImage, nativeTheme, screen } from "electron";
import path from "node:path";
import fs from "node:fs";
import { fileURLToPath } from "node:url";
import { explained, Store, ACTIVE, LEARNED, DELETED } from "./store.js";
import { Secure } from "./secure.js";
import { syncOnce, newCode, normalizeUrl, codeOk, formatCode, SyncError, DEFAULT_SYNC_URL } from "./sync.js";
import * as ai from "./ai.js";
import { isDefinition, isParts } from "./ai.js";
import * as openai from "./openai.js";
import * as ocr from "./ocr.js";
import { AutoQueue } from "./autoqueue.js";
import * as updates from "./updates.js";
import * as tts from "./tts.js";
import { timesFromAlignment } from "../renderer/lib/training.mjs";
import { applyStartAtLogin, openedAtLogin } from "./startup.js";
import { cleanSent } from "../renderer/lib/textjoin.mjs";
import { RichText } from "../renderer/lib/richtext.mjs";
import { fullTranslation } from "../renderer/lib/gloss.mjs";
import { plainExample } from "../renderer/lib/examples.mjs";

const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.join(HERE, "..");
const RENDERER = path.join(ROOT, "renderer");
const ICON = path.join(ROOT, "build", "icon.png");

if (process.env.RF_USER_DATA) app.setPath("userData", process.env.RF_USER_DATA);
app.setAppUserModelId("com.rascunhodefrases.desktop");

protocol.registerSchemesAsPrivileged([
  { scheme: "app", privileges: { standard: true, secure: true, supportFetchAPI: true, codeCache: true } },
]);

if (!app.requestSingleInstanceLock()) {
  app.quit();
}

let win = null;
let store, secure;
let locked = false;
let hiddenAt = 0;
let syncing = null;
let syncTimer = null;
let lastSyncTry = 0;
let syncStatus = { state: "idle", message: "" };
// Áudio das frases (ElevenLabs)
let audioCache = null;
let legacyAudioDir = null;
// Tempo de cada palavra dos áudios (função de teste "Destacar a palavra falada")
let wordTimes = null;
let ttsFetch = fetch;
let ttsBatch = null;
// ChatGPT (API da OpenAI)
let gptFetch = fetch;
let gptBatch = null;
/** Tradução linha a linha automática: as frases novas esperando a vez. @type {AutoQueue} */
let autoQueue = null;

const MIME = {
  ".html": "text/html; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".js": "text/javascript; charset=utf-8",
  ".mjs": "text/javascript; charset=utf-8",
  ".svg": "image/svg+xml",
  ".png": "image/png",
  ".ttf": "font/ttf",
  ".woff2": "font/woff2",
  ".json": "application/json",
};

function send(channel, payload) {
  if (win && !win.isDestroyed()) win.webContents.send(channel, payload);
}

function publicState() {
  const s = store.settings;
  return {
    phrases: store.phrases.map(({ dirty, ...p }) => p),
    settings: { ...s, window: undefined },
    sync: { url: store.sync.url, defaultUrl: DEFAULT_SYNC_URL, code: store.sync.code, lastSyncAt: store.sync.lastSyncAt, lastError: store.sync.lastError, status: syncStatus },
    draft: store.draft,
    version: app.getVersion(),
    // RF_TEST_PLATFORM: só para os testes da tela mostrarem as opções do Windows
    platform: process.env.RF_TEST_PLATFORM || process.platform,
    hasApiKey: secure.hasGptKey(),
    gpt: { model: openai.MODEL, price: openai.PRICE },
    tts: { hasKey: secure.hasElevenKey(), ...audioFolderState() },
    lock: { enabled: secure.lockEnabled(), hasPin: secure.hasPin() },
    locked,
  };
}

// ---------- Pasta dos áudios das frases ----------

/** A pasta padrão: "Rascunho de Frases" dentro da pasta Música. */
function defaultAudioDir() {
  // Só nos testes automáticos: uma pasta temporária no lugar da pasta Música
  if (process.env.RF_AUDIO_DEFAULT) return path.resolve(process.env.RF_AUDIO_DEFAULT);
  for (const where of ["music", "documents", "home"]) {
    try {
      return path.join(app.getPath(where), "Rascunho de Frases");
    } catch {
      // essa pasta não existe neste sistema
    }
  }
  return path.join(app.getPath("userData"), "Áudios");
}

function audioDir() {
  return store.settings.ttsAudioDir || defaultAudioDir();
}

function audioFolderState() {
  return { folder: audioDir(), folderDefault: !store.settings.ttsAudioDir };
}

/** Troca a pasta dos áudios ("" = a padrão) e leva para ela os áudios que já existem. */
function setAudioFolder(dir) {
  if (ttsBatch) return { error: "Espere terminar de baixar os áudios para trocar a pasta." };
  const target = dir || defaultAudioDir();
  try {
    fs.mkdirSync(target, { recursive: true });
    const probe = path.join(target, `.rascunho-${process.pid}.tmp`);
    fs.writeFileSync(probe, "");
    fs.rmSync(probe, { force: true });
  } catch {
    return { error: "Não dá para salvar arquivos nessa pasta. Escolha outra." };
  }
  let moved = 0;
  try {
    moved = audioCache.moveTo(target);
  } catch {
    // os que não foram ficam na pasta antiga
  }
  store.setAudioDir(dir);
  audioCache = new tts.AudioCache(audioDir(), legacyAudioDir);
  return { ok: true, moved, ...audioFolderState() };
}

// ---------- Sincronização ----------

function setSyncStatus(state, message = "") {
  syncStatus = { state, message, at: Date.now() };
  send("sync", { status: syncStatus, lastSyncAt: store.sync.lastSyncAt, lastError: store.sync.lastError });
}

async function runSync(reason = "") {
  if (!store.sync.url || !store.sync.code) return { skipped: true };
  if (syncing) return syncing;
  lastSyncTry = Date.now();
  setSyncStatus("syncing");
  syncing = (async () => {
    try {
      const r = await syncOnce(store, fetch);
      setSyncStatus("ok", r.received ? `${r.received} ${r.received === 1 ? "mudança recebida" : "mudanças recebidas"}` : "");
      return r;
    } catch (e) {
      const message = e instanceof SyncError ? e.message : "Não deu para sincronizar agora.";
      store.setSyncState({ lastError: message });
      setSyncStatus("error", message);
      return { error: message, auth: !!e.auth };
    } finally {
      syncing = null;
      // Mudanças feitas enquanto sincronizava vão na próxima
      if (store.dirtyRecords().length && !store.sync.lastError) scheduleSync(1500);
    }
  })();
  void reason;
  return syncing;
}

function scheduleSync(ms = 2000) {
  clearTimeout(syncTimer);
  if (!store.sync.url || !store.sync.code) return;
  syncTimer = setTimeout(() => runSync("agendada"), ms);
}

// ---------- Bloqueio ----------

function lockNow() {
  if (!secure.lockEnabled() || locked) return;
  locked = true;
  send("lock", true);
}

function maybeLockAfterAway() {
  if (!hiddenAt || !secure.lockEnabled()) return;
  const away = Date.now() - hiddenAt;
  hiddenAt = 0;
  if (away >= (store.settings.lockAfterMs || 0)) lockNow();
}

// ---------- Atalho "Enviar frase p/ app" ----------

let registeredShortcut = null;

function registerShortcut() {
  if (registeredShortcut) {
    globalShortcut.unregister(registeredShortcut);
    registeredShortcut = null;
  }
  const acc = store.settings.shortcut;
  if (!acc) return true;
  try {
    const ok = globalShortcut.register(acc, sendClipboardToEditor);
    if (ok) registeredShortcut = acc;
    return ok;
  } catch {
    return false;
  }
}

async function sendClipboardToEditor() {
  // No Linux, o texto só selecionado (sem copiar) já vale; nos outros, o que foi copiado
  let text = "";
  if (process.platform === "linux" && clipboard.selection) text = await clipboard.selection.readText().catch(() => "");
  if (!text.trim()) text = await clipboard.readText().catch(() => "");
  text = cleanSent(text);
  showWindow();
  send("send-text", text);
}

function showWindow() {
  if (!win) return;
  if (win.isMinimized()) win.restore();
  win.show();
  win.focus();
}

// ---------- Janela ----------

function boundsOk(b) {
  if (!b || !b.width || !b.height) return false;
  return screen.getAllDisplays().some((d) => {
    const a = d.workArea;
    return b.x < a.x + a.width - 80 && b.x + b.width > a.x + 80 && b.y >= a.y - 20 && b.y < a.y + a.height - 80;
  });
}

/** O tema escolhido: a janela inteira segue o nativeTheme (o CSS usa prefers-color-scheme). */
function applyTheme() {
  const t = store.settings.theme;
  nativeTheme.themeSource = t === "amoled" ? "dark" : t === "auto" ? "system" : "light";
}
const windowColor = () => (nativeTheme.shouldUseDarkColors ? "#000000" : "#FFFFFF");
nativeTheme.on("updated", () => win?.setBackgroundColor(windowColor()));

function createWindow() {
  applyTheme();
  const saved = store.settings.window;
  const opts = {
    width: 1160,
    height: 820,
    minWidth: 380,
    minHeight: 560,
    title: "Rascunho de Frases",
    backgroundColor: windowColor(),
    show: false,
    autoHideMenuBar: true,
    alwaysOnTop: !!store.settings.alwaysOnTop,
    webPreferences: {
      preload: path.join(ROOT, "preload.cjs"),
      contextIsolation: true,
      sandbox: true,
      nodeIntegration: false,
      spellcheck: true,
    },
  };
  if (fs.existsSync(ICON)) opts.icon = nativeImage.createFromPath(ICON);
  if (boundsOk(saved)) Object.assign(opts, { x: saved.x, y: saved.y, width: saved.width, height: saved.height });
  win = new BrowserWindow(opts);
  win.setMenu(null);
  win.webContents.session.setSpellCheckerLanguages(["en-US"]);
  if (saved?.maximized) win.maximize();

  win.once("ready-to-show", () => {
    if (process.env.RF_HIDDEN) return;
    if (openedAtLogin()) {
      // Aberto pelo Windows ao ligar o computador: fica minimizado na barra de tarefas
      win.minimize();
      if (!win.isVisible()) {
        win.showInactive();
        win.minimize();
      }
    } else {
      win.show();
    }
  });
  win.webContents.setWindowOpenHandler(({ url }) => {
    openExternal(url);
    return { action: "deny" };
  });
  win.webContents.on("will-navigate", (e, url) => {
    if (!url.startsWith("app://")) e.preventDefault();
  });
  win.webContents.on("context-menu", (_e, params) => contextMenu(params));

  let boundsTimer = null;
  const saveBounds = () => {
    clearTimeout(boundsTimer);
    boundsTimer = setTimeout(() => {
      if (!win || win.isDestroyed() || win.isMinimized()) return;
      const b = win.getNormalBounds();
      store.data.settings.window = { ...b, maximized: win.isMaximized() };
      store.scheduleSave();
    }, 400);
  };
  win.on("resize", saveBounds);
  win.on("move", saveBounds);
  win.on("minimize", () => (hiddenAt = Date.now()));
  win.on("hide", () => (hiddenAt = Date.now()));
  win.on("restore", maybeLockAfterAway);
  win.on("show", maybeLockAfterAway);
  win.on("focus", () => {
    maybeLockAfterAway();
    if (Date.now() - lastSyncTry > 20000) runSync("foco");
  });
  win.on("closed", () => (win = null));

  win.loadURL("app://local/index.html");
}

// "Lado a lado": metade direita da tela, para usar junto com outro programa (como a tela dividida do celular)
let snapPrev = null;

function snapWindow() {
  if (!win) return false;
  if (snapPrev) {
    win.setBounds(snapPrev);
    snapPrev = null;
    return false;
  }
  const area = screen.getDisplayMatching(win.getBounds()).workArea;
  if (win.isMaximized()) win.unmaximize();
  if (win.isFullScreen()) win.setFullScreen(false);
  snapPrev = win.getBounds();
  const width = Math.max(420, Math.round(area.width / 2));
  win.setBounds({ x: area.x + area.width - width, y: area.y, width, height: area.height });
  return true;
}

// Menu do botão direito nas caixas de texto (com sugestões de ortografia em inglês)
function contextMenu(params) {
  const items = [];
  if (params.misspelledWord && params.dictionarySuggestions?.length) {
    for (const s of params.dictionarySuggestions.slice(0, 5)) items.push({ label: s, click: () => win?.webContents.replaceMisspelling(s) });
    items.push({ type: "separator" });
  }
  if (params.isEditable) {
    const f = params.editFlags || {};
    items.push(
      { label: "Recortar", role: "cut", enabled: !!f.canCut },
      { label: "Copiar", role: "copy", enabled: !!f.canCopy },
      { label: "Colar", role: "paste", enabled: !!f.canPaste },
      { type: "separator" },
      { label: "Selecionar tudo", role: "selectAll" },
    );
  } else if (params.selectionText?.trim()) {
    items.push({ label: "Copiar", role: "copy" });
  }
  if (items.length) Menu.buildFromTemplate(items).popup({ window: win });
}

function openExternal(url) {
  try {
    const u = new URL(url);
    const ok = [
      "github.com", "platform.openai.com", "dash.cloudflare.com", "objects.githubusercontent.com", "elevenlabs.io",
      // Revisar a frase ou pedir o significado do negrito numa IA
      "chatgpt.com", "claude.ai", "gemini.google.com",
    ];
    if (u.protocol !== "https:" || !ok.some((h) => u.hostname === h || u.hostname.endsWith("." + h))) return;
    // Só nos testes automáticos: guarda o endereço em vez de abrir o navegador
    if (process.env.RF_NO_EXTERNAL) (globalThis.__rfOpened ||= []).push(u.toString());
    else shell.openExternal(u.toString());
  } catch {
    // endereço inválido
  }
}

// ---------- IPC ----------

function handlers() {
  /** As frases novas vão sozinhas para o ChatGPT: com a tradução, a definição em inglês ou a estrutura em partes. */
  const autoOn = () => {
    const st = store.settings;
    return !!((st.defineEnabled || st.partsEnabled || (st.translateAuto && st.translateEnabled)) && secure.gptKey());
  };
  const settingsOut = () => ({ ...store.settings, window: undefined });
  ipcMain.handle("state", () => publicState());

  ipcMain.handle("phrase:add", (_e, content, plain) => {
    const p = store.add(String(content), String(plain));
    scheduleSync();
    // Tradução linha a linha automática ou definição em inglês: a frase nova já vai para o ChatGPT
    if (autoOn() && String(plain).trim()) {
      setTimeout(() => autoQueue.add(p.id), 0);
    }
    const { dirty, ...rest } = p;
    return rest;
  });

  ipcMain.handle("phrase:status", (_e, id, status) => {
    if (![ACTIVE, LEARNED, DELETED].includes(status)) return null;
    const p = store.setStatus(String(id), status);
    scheduleSync();
    if (!p) return null;
    const { dirty, ...rest } = p;
    return rest;
  });

  // Apagar as frases de um dia ou todas (das configurações)
  ipcMain.handle("phrases:delete", (_e, ids) => {
    if (!Array.isArray(ids)) return [];
    const out = store.deleteMany(ids.slice(0, 100000).map(String));
    if (out.length) scheduleSync();
    return out.map(({ dirty, ...rest }) => rest);
  });

  ipcMain.handle("settings:set", (_e, patch) => {
    const before = { ...store.settings };
    store.setSettings(patch);
    const s = store.settings;
    if (s.theme !== before.theme) applyTheme();
    if (s.alwaysOnTop !== before.alwaysOnTop && win) win.setAlwaysOnTop(!!s.alwaysOnTop);
    if (s.startAtLogin !== before.startAtLogin) applyStartAtLogin(app, s.startAtLogin);
    if (s.ttsEnabled && !secure.hasElevenKey()) store.setSettings({ ttsEnabled: false });
    if (s.translateEnabled && !secure.hasGptKey()) store.setSettings({ translateEnabled: false });
    if (before.translateAuto && !store.settings.translateAuto) autoQueue?.clear();
    let shortcutOk = true;
    if (s.shortcut !== before.shortcut) shortcutOk = registerShortcut();
    if (s.dailyGoal !== before.dailyGoal) scheduleSync();
    return { settings: { ...s, window: undefined }, shortcutOk };
  });

  ipcMain.handle("counters:reset", (_e, which) => {
    store.resetCounters(which === "all" ? "all" : "day");
    scheduleSync();
    return { ...store.settings, window: undefined };
  });

  ipcMain.handle("draft:set", (_e, json) => store.setDraft(json ? String(json) : null));

  // ---------- ChatGPT (API da OpenAI): revisão, tradução e meaning ----------

  const gptFail = (e) => ({ error: e?.message || "Não deu para falar com a OpenAI agora.", keyProblem: !!e?.keyProblem, temporary: !!e?.temporary });
  const phraseOut = (p) => {
    if (!p) return null;
    const { dirty, ...rest } = p;
    return rest;
  };
  // Cada pedido soma os tokens gastos no consumo (configurações → Consumo do ChatGPT)
  const gptOpts = () => ({
    fetchImpl: gptFetch,
    // Nível de inglês escolhido nas configurações
    level: store.settings.level,
    onUsage: (u) => store.addGptUsage(u, openai.costOf(u)),
  });

  ipcMain.handle("ai:hasKey", () => secure.hasGptKey());
  ipcMain.handle("ai:setKey", async (_e, rawKey) => {
    const key = openai.cleanKey(rawKey);
    if (!key) {
      secure.setGptKey("");
      store.setSettings({ translateEnabled: false });
      return { ok: true, hasKey: false, settings: settingsOut() };
    }
    if (openai.isOldKey(key)) return { ok: false, error: "Essa é uma chave da Anthropic (sk-ant-…). Agora a IA do app é o ChatGPT: crie uma chave em platform.openai.com." };
    try {
      // Confere a chave e o acesso ao modelo sem gastar tokens
      await openai.checkKey(key, gptFetch);
      secure.setGptKey(key);
      setTimeout(() => autoQueue.kick(), 0);
      return { ok: true, hasKey: true, settings: settingsOut() };
    } catch (e) {
      return { ok: false, ...gptFail(e) };
    }
  });
  ipcMain.handle("ai:review", async (_e, phrase, offline) => {
    if (offline) {
      try {
        return await ocr.fixText(phrase);
      } catch {
        return { error: "O corretor sem internet não abriu. Tente de novo." };
      }
    }
    const key = secure.gptKey();
    if (!key) return { error: "Coloque a chave da API da OpenAI nas configurações para usar a correção com IA.", keyProblem: true };
    try {
      return await ai.review(key, String(phrase), gptOpts());
    } catch (e) {
      return gptFail(e);
    }
  });

  // Traduz as frases que ainda não têm tradução, algumas ao mesmo tempo, avisando o progresso
  // alt: "Refazer" numa frase já traduzida pede outra tradução possível (vai junto a anterior)
  ipcMain.handle("gpt:translate", async (_e, rawIds, force, alt, kind) => {
    // Espera a tradução automática de uma frase nova que esteja andando
    while (gptBatch?.auto) await gptBatch.done;
    return translateIds(rawIds, force, false, !!alt, kind);
  });
  // Tradução linha a linha automática: as frases novas, uma depois da outra (sem atrapalhar o botão)
  autoQueue = new AutoQueue({
    load: () => store.settings.translateQueue,
    save: (list) => store.saveTranslateQueue(list),
    ready: () => !gptBatch && autoOn(),
    needs: (id) => {
      const p = store.find(id);
      return !!p && p.status === ACTIVE && !explained(p);
    },
    run: (ids) => translateIds(ids, false, true),
    report: (ids, r) => send("gpt-auto", { ids, busy: !r, ...r }),
  });
  // O que ficou esperando da última vez em que o app foi usado
  setTimeout(() => autoQueue.kick(), 6000);
  // kind: "tr" (tradução), "def" (definição em inglês) ou "parts" (estrutura em partes, em inglês); sem ele, cada frase refaz o que já tem, e as que
  // não têm nada seguem a configuração
  async function translateIds(rawIds, force, auto = false, alt = false, kind = "") {
    const kindOf = (p) => {
      if (kind) return kind === "def" || kind === "parts" ? kind : "tr";
      if (p.tr) return "tr";
      if (isDefinition(p.nt)) return isParts(p.nt) ? "parts" : "def";
      return store.settings.partsEnabled ? "parts" : store.settings.defineEnabled ? "def" : "tr";
    };
    if (gptBatch) return { busy: true };
    const key = secure.gptKey();
    if (!key) return { error: "Coloque a chave da API da OpenAI nas configurações para traduzir.", keyProblem: true };
    const ids = [...new Set((Array.isArray(rawIds) ? rawIds : []).map(String))];
    const todo = ids.map((id) => store.find(id)).filter((p) => p && p.status === ACTIVE && (force || !explained(p)) && String(p.plain || "").trim());
    let finish;
    const batch = (gptBatch = { cancel: false, auto, done: new Promise((ok) => (finish = ok)) });
    let made = 0, failed = 0;
    send("gpt", { done: 0, total: todo.length });
    try {
      for (let k = 0; k < todo.length && !batch.cancel;) {
        const span = Math.min(ai.BATCH, todo.length - k);
        // Lê de novo antes de mandar: a frase pode ter sido traduzida (ou apagada) no meio do caminho,
        // por exemplo pela sincronização com o celular. Assim nada já traduzido vai de novo ao ChatGPT.
        const group = todo
          .slice(k, k + span)
          .map((p) => store.find(p.id))
          .filter((p) => p && p.status === ACTIVE && (force || !explained(p)));
        if (!group.length) {
          k += span;
          send("gpt", { done: k, total: todo.length });
          continue;
        }
        const lines = group.map((p) => ai.lineFor(p.content));
        let got, cost = 0;
        try {
          const opts = gptOpts();
          const count = opts.onUsage;
          opts.onUsage = (u) => {
            cost += openai.costOf(u);
            count(u);
          };
          // Cada frase vai do seu jeito; se um dos pedidos falhar, vale o que o outro trouxe
          const kinds = group.map(kindOf);
          got = new Array(group.length).fill(null);
          const errors = [];
          const part = async (k) => {
            const at = kinds.flatMap((d, i) => (d === k ? [i] : []));
            if (!at.length) return;
            try {
              const some = at.map((i) => lines[i]);
              const r = k !== "tr"
                ? (await (k === "parts" ? ai.partsLines : ai.defineLines)(key, some, opts)).map((n) => n && { c: null, n })
                : await ai.translateLines(key, some, opts, alt ? at.map((i) => ai.previousOf(group[i].tr)) : []);
              at.forEach((i, j) => (got[i] = r[j]));
            } catch (e) {
              errors.push(e);
            }
          };
          await Promise.all([part("tr"), part("def"), part("parts")]);
          if (errors.length && got.every((g) => !g)) throw errors[0];
        } catch (e) {
          // As respostas vieram cortadas: estas ficam sem tradução, e as próximas continuam
          if (!e?.retry) throw e;
          got = [];
        }
        let ok = 0;
        group.forEach((p, i) => {
          if (got[i]) {
            // Os blocos com a frase natural e o "como entender" das partes difíceis
            store.setExtras(p.id, { tr: got[i].c, nt: got[i].n });
            ok++;
          } else failed++;
        });
        made += ok;
        // Para estimar quantas frases ainda dá para traduzir com o saldo
        if (ok) store.countTranslated(ok, cost);
        k += span;
        send("gpt", { done: k, total: todo.length });
      }
      if (made) scheduleSync();
      return { made, failed, total: todo.length, cancelled: batch.cancel };
    } catch (e) {
      if (made) scheduleSync();
      return { made, failed, total: todo.length, ...gptFail(e) };
    } finally {
      gptBatch = null;
      finish();
      send("gpt", { done: -1, total: 0 });
      // Frases novas que chegaram durante uma tradução pelo botão
      if (!auto) setTimeout(() => autoQueue.kick(), 0);
    }
  }
  ipcMain.handle("gpt:cancel", () => {
    if (gptBatch) gptBatch.cancel = true;
    return true;
  });
  ipcMain.handle("gpt:meaning", async (_e, id) => {
    const key = secure.gptKey();
    if (!key) return { error: "Coloque a chave da API da OpenAI nas configurações para ver o meaning.", keyProblem: true };
    const p = store.find(String(id));
    if (!p) return { error: "Frase não encontrada." };
    try {
      const mn = await ai.meaning(key, p.content, gptOpts());
      const out = phraseOut(store.setExtras(p.id, { mn }));
      scheduleSync();
      return { ok: true, phrase: out };
    } catch (e) {
      return gptFail(e);
    }
  });
  // "Entender significado" (Selecionador de contexto): a parte selecionada da frase, explicada
  ipcMain.handle("gpt:understand", async (_e, id, start, end, grammar) => {
    const key = secure.gptKey();
    if (!key) return { error: "Coloque a chave da API da OpenAI nas configurações para entender o significado.", keyProblem: true };
    const p = store.find(String(id));
    if (!p) return { error: "Frase não encontrada." };
    try {
      const text = RichText.decode(p.content).text;
      const got = await ai.understand(key, text, start, end, store.settings.ctxLang, { ...gptOpts(), grammar: !!grammar });
      return { ok: true, ...got };
    } catch (e) {
      return gptFail(e);
    }
  });
  // Gerador de exemplos de uso: exemplos de uma palavra, phrasal verb ou expressão (tudo em inglês)
  ipcMain.handle("gpt:examples", async (_e, term, def, n) => {
    const key = secure.gptKey();
    if (!key) return { error: "Coloque a chave da API da OpenAI nas configurações para gerar exemplos.", keyProblem: true };
    try {
      return await ai.examples(key, String(term ?? ""), String(def ?? ""), n, gptOpts());
    } catch (e) {
      return gptFail(e);
    }
  });
  // Tradução linha a linha de um exemplo do gerador (não fica guardada: só aparece embaixo do exemplo)
  ipcMain.handle("gpt:translateLine", async (_e, line) => {
    const key = secure.gptKey();
    if (!key) return { error: "Coloque a chave da API da OpenAI nas configurações para traduzir.", keyProblem: true };
    const l = String(line ?? "").replace(/\s+/g, " ").trim();
    if (!/[\p{L}\p{N}]/u.test(l)) return { error: "Não há o que traduzir." };
    if (l.length > 600) return { error: "O exemplo é grande demais para traduzir." };
    try {
      const [got] = await ai.translateLines(key, [l], gptOpts());
      if (!got) return { error: "A tradução não veio. Tente de novo." };
      return { ok: true, c: got.c, n: got.n };
    } catch (e) {
      return gptFail(e);
    }
  });
  // Tira a tradução ("tr", com as explicações antigas do Identificador) ou o meaning ("mn") de uma frase
  ipcMain.handle("gpt:clear", (_e, id, which) => {
    if (which !== "tr" && which !== "mn") return null;
    const out = phraseOut(store.setExtras(String(id), which === "tr" ? { tr: null, nt: null } : { mn: null }));
    scheduleSync();
    return out;
  });
  ipcMain.handle("gpt:balance", (_e, dollars) => {
    store.setGptBalance(dollars);
    return settingsOut();
  });
  ipcMain.handle("gpt:resetUsage", () => {
    store.resetGptUsage();
    return settingsOut();
  });

  // ---------- Áudio das frases (ElevenLabs) ----------

  const fail = (e) => ({ error: e?.message || "Não deu para falar com o ElevenLabs agora.", keyProblem: !!e?.keyProblem, folderProblem: !!e?.folderProblem });

  ipcMain.handle("tts:setKey", async (_e, rawKey) => {
    const key = tts.cleanKey(rawKey);
    if (!key) {
      secure.setElevenKey("");
      store.setSettings({ ttsEnabled: false });
      return { ok: true, hasKey: false, settings: settingsOut() };
    }
    try {
      // Confere a chave pedindo as vozes da conta (que a tela de escolher voz já usa)
      const voices = await tts.listVoices(key, ttsFetch);
      secure.setElevenKey(key);
      return { ok: true, hasKey: true, voices, settings: settingsOut() };
    } catch (e) {
      return { ok: false, ...fail(e) };
    }
  });
  ipcMain.handle("tts:voices", async () => {
    try {
      return { voices: await tts.listVoices(secure.elevenKey(), ttsFetch) };
    } catch (e) {
      return fail(e);
    }
  });
  ipcMain.handle("tts:library", async (_e, query, page) => {
    try {
      return await tts.searchLibrary(secure.elevenKey(), String(query || ""), Number(page) || 0, ttsFetch);
    } catch (e) {
      return fail(e);
    }
  });
  ipcMain.handle("tts:pick", async (_e, v) => {
    let id = String(v?.id || "");
    const name = String(v?.name || "");
    if (!id) return { error: "Voz inválida." };
    try {
      // Voz da biblioteca: entra na sua conta do ElevenLabs para poder ser usada
      if (v.ownerId && !v.added) id = await tts.addLibraryVoice(secure.elevenKey(), String(v.ownerId), id, name, ttsFetch);
      store.setVoice(id, name);
      return { ok: true, settings: settingsOut() };
    } catch (e) {
      return fail(e);
    }
  });
  ipcMain.handle("tts:preview", async (_e, url) => {
    try {
      return { bytes: await tts.fetchPreview(String(url || ""), ttsFetch) };
    } catch (e) {
      return fail(e);
    }
  });
  ipcMain.handle("tts:cached", (_e, texts) => {
    const voice = store.settings.ttsVoiceId;
    return (Array.isArray(texts) ? texts : []).map((t) => !!voice && audioCache.has(voice, String(t)));
  });
  // O mesmo áudio pedido duas vezes ao mesmo tempo (ouvir e enviar ao Anki) é gerado, e pago, uma vez só
  const making = new Map();
  const audioFor = (text) => {
    const k = `${store.settings.ttsVoiceId}|${text}`;
    if (!making.has(k)) making.set(k, makeAudio(text).finally(() => making.delete(k)));
    return making.get(k);
  };
  const makeAudio = async (text) => {
    const voice = store.settings.ttsVoiceId;
    if (!voice) throw new tts.TtsError("Escolha uma voz nas configurações.");
    const cached = audioCache.read(voice, text);
    if (cached) return { bytes: cached, cached: true, times: wordTimes.read(voice, text) };
    audioCache.ensureDir();
    // Com a função de teste ligada, o áudio vem com o tempo de cada letra (mesmo preço)
    if (store.settings.wordHighlight) {
      const r = await tts.speakWithTimes(secure.elevenKey(), voice, text, ttsFetch);
      audioCache.write(voice, text, r.bytes);
      const times = timesFromAlignment(tts.spokenText(text), r.alignment);
      if (times) wordTimes.write(voice, text, times);
      return { bytes: r.bytes, cached: false, times };
    }
    const bytes = await tts.speak(secure.elevenKey(), voice, text, ttsFetch);
    audioCache.write(voice, text, bytes);
    return { bytes, cached: false, times: null };
  };
  ipcMain.handle("tts:audio", async (_e, text) => {
    try {
      return await audioFor(String(text || ""));
    } catch (e) {
      return fail(e);
    }
  });
  // Baixa o áudio de todas as frases da lista, uma de cada vez, avisando o progresso
  ipcMain.handle("tts:all", async (_e, rawTexts) => {
    if (ttsBatch) return { busy: true };
    const voice = store.settings.ttsVoiceId;
    const texts = [...new Set((Array.isArray(rawTexts) ? rawTexts : []).map((t) => tts.spokenText(t)).filter(Boolean))];
    const missing = texts.filter((t) => !audioCache.has(voice, t));
    const batch = (ttsBatch = { cancel: false });
    let made = 0;
    try {
      send("tts", { done: 0, total: missing.length });
      for (const t of missing) {
        if (batch.cancel) break;
        await audioFor(t);
        made++;
        send("tts", { done: made, total: missing.length });
      }
      return { made, total: texts.length, missing: missing.length, cancelled: batch.cancel };
    } catch (e) {
      return { made, total: texts.length, missing: missing.length, ...fail(e) };
    } finally {
      ttsBatch = null;
      send("tts", { done: -1, total: 0 });
    }
  });
  ipcMain.handle("tts:cancel", () => {
    if (ttsBatch) ttsBatch.cancel = true;
    return true;
  });

  // ---------- Anki ----------

  // Um card por frase traduzida, num pacote .apkg que o Anki abre e importa. Os áudios que faltam já foram
  // gerados antes (tts:all); withAudio = false: a pessoa quis enviar sem áudio
  const ankiModule = () => import("./anki.js");
  /** Monta o pacote e abre no Anki, que pede para confirmar a importação. */
  const openInAnki = async (anki, rawCards, media, rawDeck) => {
    const deck = anki.cleanDeck(rawDeck);
    const r = anki.stampCards(rawCards, store.settings.ankiSent, Math.floor(Date.now() / 1000));
    const dir = path.join(app.getPath("userData"), "anki");
    fs.mkdirSync(dir, { recursive: true });
    // Os pacotes antigos já foram importados (os de agora há pouco podem estar na janela do Anki)
    for (const f of fs.readdirSync(dir)) {
      const old = path.join(dir, f);
      try {
        if (f.endsWith(".apkg") && Date.now() - fs.statSync(old).mtimeMs > 3600e3) fs.rmSync(old, { force: true });
      } catch {
        // em uso: sai na próxima vez
      }
    }
    const file = path.join(dir, `Rascunho de Frases ${Date.now()}.apkg`);
    fs.writeFileSync(file, anki.buildPackage(r.cards, media, dir, Date.now(), deck));
    store.saveAnkiSent(r.sent, deck);
    const out = { ok: true, sent: rawCards.length, file, deck, decks: store.settings.ankiDecks };
    if (process.env.RF_NO_EXTERNAL) {
      (globalThis.__rfOpened ||= []).push(file);
      return out;
    }
    if (!(await shell.openPath(file))) return out;
    // Sem o Anki instalado: mostra o arquivo, para importar depois
    shell.showItemInFolder(file);
    return { ...out, noAnki: true };
  };
  const ankiFail = (e) => ({ error: `Não deu para montar os cards do Anki (${e?.code || e?.message || e}).` });
  const ankiMedia = (voice, text) => `rascunho-${tts.audioKey(voice, text)}.mp3`;

  ipcMain.handle("anki:decks", async () => {
    try {
      return await (await ankiModule()).installedDecks(app.getPath("temp"));
    } catch {
      return [];
    }
  });
  ipcMain.handle("anki:send", async (_e, rawIds, withAudio, deck) => {
    const voice = store.settings.ttsVoiceId;
    const list = (Array.isArray(rawIds) ? rawIds : []).map((id) => store.find(String(id))).filter((p) => p && p.status === ACTIVE && fullTranslation(p.tr));
    if (!list.length) return { error: "Nenhuma frase com tradução para enviar ao Anki." };
    try {
      const anki = await ankiModule();
      const media = new Map();
      let silent = 0;
      const cards = list.map((p) => {
        const bytes = withAudio && voice ? audioCache.read(voice, p.plain) : null;
        if (!bytes) {
          silent++;
          return anki.cardOf(p);
        }
        const name = ankiMedia(voice, p.plain);
        media.set(name, bytes);
        return anki.cardOf(p, name);
      });
      return { ...(await openInAnki(anki, cards, media, deck)), silent };
    } catch (e) {
      return ankiFail(e);
    }
  });
  // Um exemplo do gerador: vai sempre com o áudio (gerado agora, se a pessoa ainda não ouviu)
  ipcMain.handle("anki:example", async (_e, raw, deck) => {
    const e = Object.fromEntries(["term", "ex", "c", "p", "d"].map((k) => [k, String(raw?.[k] ?? "").replace(/\s+/g, " ").trim().slice(0, 1000)]));
    const plain = plainExample(e.ex);
    if (!plain || !e.d) return { error: "Esse exemplo não tem definição para enviar ao Anki." };
    let bytes;
    try {
      ({ bytes } = await audioFor(plain));
    } catch (x) {
      return fail(x);
    }
    try {
      const anki = await ankiModule();
      const name = ankiMedia(store.settings.ttsVoiceId, plain);
      return await openInAnki(anki, [anki.exampleCard(e, store.settings.examplesMark, name)], new Map([[name, bytes]]), deck);
    } catch (x) {
      return ankiFail(x);
    }
  });

  ipcMain.handle("tts:chooseFolder", async () => {
    // RF_PICK_FOLDER: só nos testes automáticos, no lugar da janela de escolher pasta
    let dir = process.env.RF_PICK_FOLDER;
    if (!dir) {
      const r = await dialog.showOpenDialog(win, {
        title: "Pasta dos áudios das frases",
        defaultPath: audioDir(),
        buttonLabel: "Usar esta pasta",
        properties: ["openDirectory", "createDirectory", "promptToCreate"],
      });
      if (r.canceled || !r.filePaths?.length) return { cancelled: true };
      dir = r.filePaths[0];
    }
    dir = path.resolve(dir);
    return setAudioFolder(dir === defaultAudioDir() ? "" : dir);
  });
  ipcMain.handle("tts:defaultFolder", () => setAudioFolder(""));
  ipcMain.handle("tts:openFolder", async () => {
    const dir = audioDir();
    try {
      fs.mkdirSync(dir, { recursive: true });
    } catch {
      return { error: "Essa pasta não está disponível. Escolha outra." };
    }
    if (process.env.RF_NO_EXTERNAL) {
      (globalThis.__rfOpened ||= []).push(dir);
      return { ok: true };
    }
    const err = await shell.openPath(dir);
    return err ? { error: "Não deu para abrir a pasta." } : { ok: true };
  });

  ipcMain.handle("pin:set", (_e, pin) => {
    if (!/^\d{4}$/.test(String(pin))) return false;
    secure.setPin(String(pin));
    secure.setLockEnabled(true);
    return true;
  });
  ipcMain.handle("pin:check", (_e, pin) => {
    const r = secure.checkPin(String(pin));
    if (r.ok) locked = false;
    return r;
  });
  ipcMain.handle("pin:disable", () => {
    secure.clearPin();
    locked = false;
    return true;
  });

  ipcMain.handle("ocr:read", async (_e, image) => {
    try {
      return { lines: await ocr.readLines(image) };
    } catch {
      return { error: "Não deu para ler o texto desta imagem." };
    }
  });
  ipcMain.handle("ocr:open", async () => {
    const r = await dialog.showOpenDialog(win, {
      title: "Escolher imagem com texto (até duas)",
      properties: ["openFile", "multiSelections"],
      filters: [{ name: "Imagens", extensions: ["png", "jpg", "jpeg", "webp", "bmp", "gif"] }],
    });
    if (r.canceled || !r.filePaths[0]) return null;
    const images = [];
    for (const file of r.filePaths.slice(0, 2)) {
      const stat = fs.statSync(file);
      if (stat.size > 40 * 1024 * 1024) return { error: "Imagem grande demais (máximo 40 MB)." };
      images.push({ bytes: fs.readFileSync(file), name: path.basename(file), time: stat.mtimeMs });
    }
    return { images, more: r.filePaths.length > 2 };
  });
  ipcMain.handle("clipboard:image", async () => {
    try {
      for (const item of await clipboard.read()) {
        const type = item.types.find((t) => t.startsWith("image/"));
        if (!type) continue;
        const blob = await item.getType(type);
        return { bytes: new Uint8Array(await blob.arrayBuffer()), name: "imagem colada" };
      }
    } catch {
      // nada que dê para ler
    }
    return null;
  });
  ipcMain.handle("clipboard:write", async (_e, data) => {
    // Com HTML: a formatação vale ao colar em Word, Google Docs e e-mail; o texto vale no resto
    const text = String(data && typeof data === "object" ? data.text ?? "" : data ?? "");
    const html = data && typeof data === "object" && data.html ? String(data.html) : "";
    if (html) await clipboard.write([new ClipboardItem({ "text/plain": text, "text/html": html })]);
    else await clipboard.writeText(text);
    return true;
  });

  ipcMain.handle("sync:newCode", () => newCode());
  ipcMain.handle("sync:config", async (_e, rawUrl, rawCode) => {
    // Endereço em branco = servidor padrão do app
    const url = String(rawUrl || "").trim() ? normalizeUrl(rawUrl) : DEFAULT_SYNC_URL;
    const code = rawCode ? formatCode(rawCode) : "";
    if (!String(rawUrl || "").trim() && !code) {
      // Desligar: guarda o endereço que já estava e apaga só o código
      store.setSyncConfig(store.sync.url, "");
      setSyncStatus("idle");
      return { ok: true, off: true };
    }
    if (!url) return { ok: false, error: "Endereço do servidor inválido." };
    if (!codeOk(code)) return { ok: false, error: "O código precisa ter pelo menos 16 letras ou números." };
    store.setSyncConfig(url, code);
    const r = await runSync("configuração");
    return r.error ? { ok: false, error: r.error, saved: true } : { ok: true, ...r };
  });
  ipcMain.handle("sync:now", () => runSync("manual"));

  ipcMain.handle("update:check", async () => {
    try {
      const r = await updates.check(app.getVersion());
      store.data.settings.lastUpdateCheck = Date.now();
      store.scheduleSave();
      return r;
    } catch {
      return { error: "Não deu para procurar atualizações agora." };
    }
  });
  ipcMain.handle("open:external", (_e, url) => openExternal(String(url)));
  ipcMain.handle("window:focus", () => showWindow());
  ipcMain.handle("window:snap", () => snapWindow());
  ipcMain.handle("lock:now", () => {
    lockNow();
    return locked;
  });
}

// ---------- Início ----------

app.on("second-instance", () => showWindow());

app.whenReady().then(async () => {
  const dir = app.getPath("userData");
  store = new Store(dir);
  secure = new Secure(dir, safeStorage);
  locked = secure.lockEnabled();
  // Antes os áudios ficavam aqui, com um código no nome: vão para a pasta escolhida aos poucos
  legacyAudioDir = path.join(dir, "audio");
  audioCache = new tts.AudioCache(audioDir(), legacyAudioDir);
  wordTimes = new tts.WordTimes(path.join(dir, "timings"));
  // Só nos testes automáticos: um ElevenLabs e uma OpenAI de mentira, sem internet
  if (process.env.RF_FAKE_TTS) {
    try {
      ttsFetch = (await import("../test/fake-eleven.mjs")).fakeElevenFetch;
    } catch {
      // app empacotado: não tem a pasta de testes
    }
  }
  if (process.env.RF_FAKE_GPT) {
    try {
      gptFetch = (await import("../test/fake-openai.mjs")).fakeOpenAiFetch;
    } catch {
      // app empacotado: não tem a pasta de testes
    }
  }

  protocol.handle("app", async (req) => {
    const url = new URL(req.url);
    const rel = decodeURIComponent(url.pathname).replace(/^\/+/, "") || "index.html";
    const file = path.normalize(path.join(RENDERER, rel));
    if (!file.startsWith(RENDERER + path.sep)) return new Response("não encontrado", { status: 404 });
    try {
      const body = await fs.promises.readFile(file);
      return new Response(body, { headers: { "content-type": MIME[path.extname(file)] || "application/octet-stream" } });
    } catch {
      return new Response("não encontrado", { status: 404 });
    }
  });

  handlers();
  store.onChange((what) => {
    if (what === "phrases" || what === "settings") send("data", { phrases: store.phrases.map(({ dirty, ...p }) => p), settings: { ...store.settings, window: undefined } });
  });
  createWindow();
  registerShortcut();
  // Reaplica a cada abertura: depois de uma atualização, o Windows continua achando o app
  if (store.settings.startAtLogin) applyStartAtLogin(app, true);

  powerMonitor.on("lock-screen", () => {
    hiddenAt = hiddenAt || Date.now();
    if ((store.settings.lockAfterMs || 0) === 0) lockNow();
  });
  powerMonitor.on("suspend", () => (hiddenAt = hiddenAt || Date.now()));
  powerMonitor.on("resume", () => {
    runSync("retorno");
    // A internet leva um instante para voltar
    setTimeout(() => autoQueue?.kick(), 8000);
  });

  setTimeout(() => runSync("início"), 1500);
  setInterval(() => {
    if (win && !win.isMinimized()) runSync("periódica");
  }, 60_000);
  setTimeout(() => ocr.warmUp(), 4000);

  // Procura versão nova uma vez por dia
  setTimeout(async () => {
    if (process.env.RF_NO_UPDATES) return;
    if (Date.now() - (store.settings.lastUpdateCheck || 0) < 20 * 3600_000) return;
    try {
      const r = await updates.check(app.getVersion());
      store.data.settings.lastUpdateCheck = Date.now();
      store.scheduleSave();
      if (r.available) send("update", r);
    } catch {
      // sem internet: tenta amanhã
    }
  }, 8000);
});

app.on("window-all-closed", () => app.quit());

app.on("will-quit", () => {
  globalShortcut.unregisterAll();
  try {
    store?.flush();
  } catch {
    // nada a fazer
  }
  ocr.shutdown();
});
