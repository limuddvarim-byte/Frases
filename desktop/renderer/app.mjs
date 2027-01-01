// Tela do Rascunho de Frases no computador: contadores, editor, lista, revisão com IA,
// leitor de texto de imagens, configurações (com a sincronização) e bloqueio por PIN.
import {
  themed,
  RichText, TEXT_COLORS, TEXT_COLOR_NAMES, HIGHLIGHTS, HIGHLIGHT_NAMES, CUSTOM, SIZES, SIZE_NAMES,
  toHex, fromHex, escapeHtml, styleCss,
} from "./lib/richtext.mjs";
import * as wd from "./lib/worddiff.mjs";
import { counters, allTime, activeList, dayGroups, todayLabel, weekdayOf, LEARNED, DELETED } from "./lib/stats.mjs";
import { join, joinPhotos } from "./lib/textjoin.mjs";
import { icon } from "./lib/icons.mjs";
import { reviewPrompt, meaningPrompt, boldParts, highlightParts, AI_TARGETS } from "./lib/prompts.mjs";
import { glossHtml, meaningHtml, notesHtml, usageSummary, fmtCount, fmtUsd } from "./lib/gloss.mjs";
import { REPEAT_MIN, REPEAT_MAX, GAP_REPEAT_MS, GAP_NEXT_MS, clampRepeat, withRepeat, nextStep, wordSpans, estimateTimes, cleanTimes, wordAt } from "./lib/training.mjs";
import { EX_COLORS, EX_PALETTE, hexColor, exTooLight, EX_MIN, EX_MAX, TERM_MAX, DEF_MAX, clampCount, exColor, exMark, markSegments, plainExample, exampleForTranslation, exampleGlossHtml } from "./lib/examples.mjs";
import { Editor } from "./editor.mjs";

const rf = window.rf;
const reduceMotion = matchMedia("(prefers-reduced-motion: reduce)");

const S = {
  phrases: [],
  settings: {},
  sync: {},
  draft: null,
  version: "",
  platform: "",
  hasApiKey: false,
  gpt: { model: "", price: { input: 0, cached: 0, output: 0 } },
  tts: { hasKey: false },
  lock: { enabled: false, hasPin: false },
  locked: false,
  update: null,
};

// ---------- Utilidades ----------

function h(tag, props, ...kids) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(props || {})) {
    if (v == null || v === false) continue;
    if (k === "class") el.className = v;
    else if (k === "html") el.innerHTML = v;
    else if (k === "text") el.textContent = v;
    else if (k === "style") el.style.cssText = v;
    else if (k.startsWith("on") && typeof v === "function") el.addEventListener(k.slice(2), v);
    else el.setAttribute(k, v === true ? "" : String(v));
  }
  for (const c of kids.flat(Infinity)) {
    if (c == null || c === false) continue;
    el.append(c instanceof Node ? c : document.createTextNode(String(c)));
  }
  return el;
}

function ic(name, size = 22, extra = "") {
  const t = document.createElement("template");
  t.innerHTML = icon(name, size, extra);
  return t.content.firstElementChild;
}

function iconBtn(name, title, onclick, extra = "") {
  return h("button", { class: `icon-btn ${extra}`, type: "button", title, "aria-label": title, onclick }, ic(name, 22));
}

const anim = () => S.settings.animations !== false && !reduceMotion.matches;
const MOD = () => (S.platform === "darwin" ? "⌘" : "Ctrl");

function applyAnimClass() {
  document.body.classList.toggle("no-anim", !anim());
}

/** Tira um elemento com a animação de saída (classe "out"). */
function removeAnimated(el, after) {
  if (!el || el._removing) return;
  el._removing = true;
  const done = () => {
    if (!el.isConnected) return;
    el.remove();
    after?.();
  };
  if (!anim()) return done();
  el.classList.add("out");
  el.addEventListener("animationend", (e) => e.target === el && done());
  setTimeout(done, 450);
}

function replay(el, cls) {
  if (!el || !anim()) return;
  el.classList.remove(cls);
  void el.offsetWidth;
  el.classList.add(cls);
  el.addEventListener("animationend", () => el.classList.remove(cls), { once: true });
}

function two(n) {
  return String(n).padStart(2, "0");
}

function clock(t) {
  const d = new Date(t);
  return `${two(d.getHours())}:${two(d.getMinutes())}`;
}

function accLabel(acc) {
  if (!acc) return "Desligado";
  const mac = S.platform === "darwin";
  return acc
    .split("+")
    .map((k) => (k === "CommandOrControl" ? (mac ? "⌘" : "Ctrl") : k === "Alt" && mac ? "⌥" : k))
    .join(mac ? " " : "+");
}

function richHtml(content) {
  return RichText.decode(content).toHTML();
}

/** HTML do texto formatado com alguns trechos marcados (para a revisão com IA). */
function htmlWithMarks(rt, ranges, cls) {
  const cuts = new Set([0, rt.length]);
  for (const r of rt.runs()) {
    cuts.add(r.start);
    cuts.add(r.end);
  }
  for (const [a, b] of ranges) {
    cuts.add(a);
    cuts.add(b);
  }
  const pts = [...cuts].sort((x, y) => x - y);
  let html = "";
  for (let k = 0; k < pts.length - 1; k++) {
    const a = pts[k], b = pts[k + 1];
    if (b <= a) continue;
    const st = styleCss(rt.styleAt(a));
    const marked = ranges.some(([x, y]) => a >= x && b <= y && y > x);
    html += `<span${marked ? ` class="${cls}"` : ""}${st ? ` style="${st}"` : ""}>${escapeHtml(rt.text.slice(a, b))}</span>`;
  }
  return html;
}

function fold(s) {
  return String(s).normalize("NFD").replace(/[̀-ͯ]/g, "").toLowerCase();
}

// ---------- Pílulas (avisos rápidos) ----------

const pillsEl = document.getElementById("pills");

function pill(text, iconName = null) {
  const el = h("div", { class: "pill", role: "status" }, iconName ? ic(iconName, 18) : null, h("span", { text }));
  pillsEl.append(el);
  while (pillsEl.children.length > 3) pillsEl.firstElementChild.remove();
  setTimeout(() => removeAnimated(el), 2300);
}

// ---------- Camadas (diálogos, menus) e tecla Esc ----------

const layersEl = document.getElementById("layers");
const stack = [];

function pushLayer(layer) {
  stack.push(layer);
  return layer;
}

function dropLayer(layer) {
  const i = stack.indexOf(layer);
  if (i >= 0) stack.splice(i, 1);
}

function topLayer() {
  return stack[stack.length - 1] || null;
}

function dialog({ label, cls = "", dismissable = true, onClose = null } = {}) {
  const box = h("div", { class: `dialog ${cls}`, role: "dialog", "aria-modal": "true", "aria-label": label || "" });
  const scrim = h("div", { class: "scrim" }, box);
  const prevFocus = document.activeElement;
  let closed = false;
  const layer = {
    kind: "dialog",
    close() {
      if (closed) return;
      closed = true;
      dropLayer(layer);
      removeAnimated(scrim);
      onClose?.();
      if (prevFocus && prevFocus.isConnected && !stack.length) prevFocus.focus?.({ preventScroll: true });
    },
    get closed() {
      return closed;
    },
    dismissable,
  };
  scrim.addEventListener("mousedown", (e) => {
    if (e.target === scrim && layer.dismissable) layer.close();
  });
  layersEl.append(scrim);
  pushLayer(layer);
  return { box, scrim, layer, close: () => layer.close() };
}

/** Pergunta simples com botões; devolve o valor do botão escolhido (ou null). */
function ask({ title, text, body = null, buttons }) {
  return new Promise((resolve) => {
    let value = null;
    const d = dialog({ label: title, onClose: () => resolve(value) });
    const row = h("div", { class: "actions-row" });
    for (const b of buttons) {
      row.append(
        h("button", {
          class: `btn ${b.cls || "secondary"}`,
          type: "button",
          text: b.label,
          onclick: () => {
            value = b.value;
            d.close();
          },
        }),
      );
    }
    d.box.append(h("h3", { text: title }), text ? h("p", { text }) : null, body, row);
    row.lastElementChild?.focus();
  });
}

// Popover (paletas de cor e tamanho)
let popLayer = null;

function closePop() {
  popLayer?.close();
}

function popover(anchor, content) {
  closePop();
  const el = h("div", { class: "pop" }, content);
  document.body.append(el);
  const r = anchor.getBoundingClientRect();
  const w = el.offsetWidth, ht = el.offsetHeight;
  let x = Math.min(Math.max(8, r.left), innerWidth - w - 8);
  let y = r.bottom + 8;
  if (y + ht > innerHeight - 8 && r.top - ht - 8 > 8) {
    y = r.top - ht - 8;
    el.style.transformOrigin = "bottom left";
  }
  el.style.left = `${x}px`;
  el.style.top = `${Math.max(8, y)}px`;
  // Clicar na paleta não tira a seleção do editor
  el.addEventListener("mousedown", (e) => {
    if (!e.target.closest("input")) e.preventDefault();
  });
  const layer = pushLayer({
    kind: "pop",
    el,
    anchor,
    close() {
      dropLayer(layer);
      if (popLayer === layer) popLayer = null;
      removeAnimated(el);
    },
  });
  popLayer = layer;
  return el;
}

// Menu de contexto das frases
let menuLayer = null;

function openMenu(x, y, items) {
  closeMenu();
  const el = h("div", { class: "menu", role: "menu" });
  for (const it of items) {
    if (it === "sep") {
      el.append(h("hr"));
      continue;
    }
    if (it.chips) {
      el.append(
        h(
          "div",
          { class: "menu-group", role: "group", "aria-label": it.label },
          h("div", { class: "menu-label" }, ic(it.icon, 18), h("span", { text: it.label })),
          h(
            "div",
            { class: "menu-chips" },
            it.chips.map((c) =>
              h(
                "button",
                {
                  type: "button",
                  role: "menuitem",
                  "aria-label": `${it.label} ${c.label}`,
                  onclick: () => {
                    closeMenu();
                    c.action();
                  },
                },
                c.label,
              ),
            ),
          ),
        ),
      );
      continue;
    }
    el.append(
      h(
        "button",
        {
          type: "button",
          role: "menuitem",
          class: it.danger ? "danger" : "",
          onclick: () => {
            closeMenu();
            it.action();
          },
        },
        ic(it.icon, 18),
        h("span", { text: it.label }),
      ),
    );
  }
  document.body.append(el);
  const w = el.offsetWidth, ht = el.offsetHeight;
  el.style.left = `${Math.min(x, innerWidth - w - 8)}px`;
  el.style.top = `${Math.min(y, innerHeight - ht - 8)}px`;
  const layer = pushLayer({
    kind: "menu",
    el,
    close() {
      dropLayer(layer);
      if (menuLayer === layer) menuLayer = null;
      removeAnimated(el);
    },
  });
  menuLayer = layer;
  el.querySelector("button")?.focus({ preventScroll: true });
  el.addEventListener("keydown", (e) => {
    const btns = [...el.querySelectorAll("button")];
    const i = btns.indexOf(document.activeElement);
    if (e.key === "ArrowDown") btns[(i + 1) % btns.length].focus();
    else if (e.key === "ArrowUp") btns[(i - 1 + btns.length) % btns.length].focus();
    else return;
    e.preventDefault();
  });
}

function closeMenu() {
  menuLayer?.close();
}

document.addEventListener("mousedown", (e) => {
  if (popLayer && !popLayer.el.contains(e.target) && !popLayer.anchor.contains(e.target)) closePop();
  if (menuLayer && !menuLayer.el.contains(e.target)) closeMenu();
});
window.addEventListener("blur", () => closeMenu());
window.addEventListener("resize", () => {
  closeMenu();
  closePop();
});

// ---------- Interruptor ----------

function toggle(checked, onchange, label) {
  const input = h("input", { type: "checkbox", role: "switch", "aria-label": label || "" });
  input.checked = !!checked;
  input.addEventListener("change", () => onchange(input.checked));
  const el = h("label", { class: "switch" }, input, h("span", { class: "track" }), h("span", { class: "thumb" }));
  el.input = input;
  return el;
}

function checkMark(on) {
  return h("span", { class: `check ${on ? "on" : ""}` }, ic("check", 14));
}

// ---------- Contagem animada ----------

function countTo(el, to, suffix = "") {
  const from = el._value ?? 0;
  el._value = to;
  cancelAnimationFrame(el._raf);
  if (!anim() || from === to) {
    el.textContent = `${to}${suffix}`;
    return;
  }
  const t0 = performance.now(), dur = 650;
  const step = (t) => {
    const k = Math.min(1, (t - t0) / dur);
    const e = 1 - Math.pow(1 - k, 3);
    el.textContent = `${Math.round(from + (to - from) * e)}${suffix}`;
    if (k < 1) el._raf = requestAnimationFrame(step);
  };
  el._raf = requestAnimationFrame(step);
}

// =====================================================================
// Tela principal
// =====================================================================

const appEl = document.getElementById("app");
const ui = {};
let editor;
let editorOpen = false;
let shownHit = null;
let query = "";
const cards = new Map();
const exitReason = new Map();

function buildMain() {
  // Topo
  ui.date = h("div", { class: "date" });
  ui.syncBtn = iconBtn("cloud_off", "Sincronização", onSyncButton);
  ui.syncBtn.append(h("span", { class: "dot" }));
  ui.splitBtn = iconBtn("split", "Lado a lado: metade da tela, para usar junto com outro programa", onSplit);
  ui.pinBtn = iconBtn("pin", "Ficar por cima das outras janelas", onPinToggle);
  ui.ocrBtn = iconBtn("camera", `Ler texto de uma imagem (${MOD()}+O)`, () => openOcr());
  ui.trainBtn = iconBtn("listen", `Treino: ouvir as frases com áudio (${MOD()}+T)`, () => trainDialog());
  ui.settingsBtn = iconBtn("settings", `Configurações (${MOD()}+,)`, () => openSettings());
  const top = h(
    "header",
    { class: "top" },
    h(
      "div",
      { class: "brand" },
      h("div", { class: "mark" }, ic("pencil", 22)),
      h("div", { class: "brand-text" }, ui.date, h("h1", { class: "title", text: "Rascunho de Frases" })),
    ),
    h("div", { class: "actions" }, ui.syncBtn, ui.ocrBtn, ui.trainBtn, ui.splitBtn, ui.pinBtn, ui.settingsBtn),
  );

  // Contadores
  ui.nTotal = h("span", { class: "val", text: "0" });
  ui.nLearned = h("span", { class: "val", text: "0" });
  ui.nRate = h("span", { class: "val", text: "0%" });
  ui.goalText = h("span", { class: "goal-text" });
  ui.chip = h("span", { class: "chip" });
  ui.fill = h("div", { class: "fill" });
  ui.rate = h("div", { class: "rate" });
  // Clicar nos contadores esconde; a barra que fica no lugar mostra de novo
  ui.stats = h(
    "section",
    {
      class: "stats enter", style: "--i:0", tabindex: "0", "aria-label": "Contadores de hoje. Enter para esconder", title: "Clique para esconder",
      onclick: () => !getSelection()?.toString() && setStatsHidden(true),
      onkeydown: (e) => {
        if (e.key !== "Enter" && e.key !== " ") return;
        e.preventDefault();
        setStatsHidden(true);
      },
    },
    h(
      "div",
      { class: "nums" },
      h("div", { class: "num" }, h("span", { class: "lbl", text: "Total hoje" }), ui.nTotal),
      h("div", { class: "num learned" }, h("span", { class: "lbl", text: "Aprendidas" }), ui.nLearned),
      h("div", { class: "num" }, h("span", { class: "lbl", text: "Taxa" }), ui.nRate),
    ),
    h("div", { class: "goal" }, ui.goalText, ui.chip),
    h("div", { class: "bar", role: "progressbar", "aria-label": "Meta do dia" }, ui.fill),
    ui.rate,
  );

  ui.statsBar = h("button", { class: "stats-bar", type: "button", title: "Mostrar os contadores", "aria-label": "Mostrar os contadores e a meta do dia", onclick: () => setStatsHidden(false) }, h("span", { text: "Meta do dia" }), ic("chevron_down", 16));
  renderStatsHidden();

  ui.updateSlot = h("div");
  const left = h("div", { class: "col col-left" }, ui.updateSlot, ui.stats, ui.statsBar, buildEditor());

  // Lista
  ui.listCount = h("span", { class: "list-count" });
  ui.search = h("input", {
    class: "search",
    type: "search",
    placeholder: "Buscar frase",
    "aria-label": "Buscar frase",
    spellcheck: "false",
  });
  ui.search.addEventListener("input", () => {
    query = ui.search.value.trim();
    renderList(false);
  });
  ui.search.addEventListener("keydown", (e) => {
    if (e.key === "Escape" && ui.search.value) {
      e.stopPropagation();
      ui.search.value = "";
      query = "";
      renderList(false);
    }
  });
  // Traduzir (só com a tradução do ChatGPT ligada): traduz as frases que ainda não têm tradução
  ui.trBtn = h("button", { class: "icon-btn tr-btn", type: "button", hidden: true, onclick: () => onTranslateAll() }, ic("translate", 20));
  ui.trProg = h("span", { class: "tts-prog tr-prog", hidden: true });
  // Alto-falante (só com o áudio do ElevenLabs ligado): baixa o áudio de todas as frases
  ui.ttsBtn = h("button", { class: "icon-btn tts-btn", type: "button", hidden: true, onclick: () => onTtsAll() }, ic("speaker", 20));
  ui.ttsProg = h("span", { class: "tts-prog", hidden: true });
  // Gerador de exemplos de uso (só com ele ligado nas configurações)
  ui.exBtn = h(
    "button",
    { class: "icon-btn ex-btn", type: "button", hidden: true, title: "Gerador de exemplos de uso", "aria-label": "Gerador de exemplos de uso", onclick: () => examplesDialog() },
    ic("examples", 20),
  );
  ui.ankiBtn = h(
    "button",
    { class: "icon-btn anki-btn", type: "button", title: "Enviar as frases traduzidas ao Anki", "aria-label": "Enviar as frases traduzidas ao Anki", onclick: () => sendToAnki() },
    ankiIcon(),
  );
  ui.list = h("div", { class: "list", role: "list" });
  watchSelection();
  ui.empty = h("div", { class: "empty" });
  const right = h(
    "section",
    { class: "col col-right", "aria-label": "Frases" },
    h(
      "div",
      { class: "list-head" },
      h("h2", { text: "Frases" }),
      ui.listCount,
      ui.trBtn,
      ui.trProg,
      ui.ttsBtn,
      ui.ttsProg,
      ui.exBtn,
      ui.ankiBtn,
      h("span", { class: "spacer" }),
      h("div", { class: "search-wrap" }, ic("search", 16), ui.search),
    ),
    ui.list,
    ui.empty,
  );
  ui.right = right;

  appEl.replaceChildren(top, h("main", { class: "main" }, left, right));
}

// ---------- Contadores ----------

const resets = () => ({ day: S.settings.dayResetAt || 0, all: S.settings.allResetAt || 0 });

function refreshCounters() {
  const c = counters(S.phrases, S.settings.dailyGoal || 10, new Date(), resets());
  countTo(ui.nTotal, c.total);
  countTo(ui.nLearned, c.learned);
  countTo(ui.nRate, c.rate, "%");
  ui.goalText.innerHTML = `Meta: <b>${c.learned} de ${c.goal}</b> aprendidas`;
  if (ui.chip.textContent !== c.chip) {
    ui.chip.textContent = c.chip;
    ui.chip.classList.toggle("hit", c.hit);
    if (shownHit !== null) replay(ui.chip, "pop-anim");
  }
  if (shownHit === false && c.hit) pill("Meta do dia batida!", "target");
  shownHit = c.hit;
  ui.fill.style.width = `${c.progress}%`;
  ui.fill.classList.toggle("hit", c.hit);
  ui.fill.parentElement.setAttribute("aria-valuenow", String(c.progress));
  ui.rate.textContent = c.line;
  ui.date.textContent = todayLabel();
}

// ---------- Editor ----------

function buildEditor() {
  ui.editorLabel = h("span", { class: "editor-label", text: "Escrever nova frase…" });
  ui.undo = iconBtn("undo", `Desfazer (${MOD()}+Z)`, (e) => {
    e.stopPropagation();
    editor.undo();
  });
  ui.redo = iconBtn("redo", `Refazer (${MOD()}+Y)`, (e) => {
    e.stopPropagation();
    editor.redo();
  });
  ui.discard = iconBtn("close", "Descartar rascunho", (e) => {
    e.stopPropagation();
    onDiscard();
  });
  for (const b of [ui.undo, ui.redo, ui.discard]) b.addEventListener("mousedown", (e) => e.preventDefault());
  const head = h(
    "div",
    { class: "editor-head", role: "button", tabindex: "0", "aria-expanded": "false" },
    h("span", { class: "plus" }, ic("plus", 18)),
    ui.editorLabel,
    h("div", { class: "editor-tools" }, ui.undo, ui.redo, ui.discard),
    h("span", { class: "icon-btn chev", "aria-hidden": "true" }, ic("chevron_down", 22)),
  );
  head.addEventListener("click", () => setOpen(!editorOpen, !editorOpen));
  head.addEventListener("keydown", (e) => {
    if (e.key === "Enter" || e.key === " ") {
      e.preventDefault();
      setOpen(!editorOpen, !editorOpen);
    }
  });
  ui.editorHead = head;

  // Barra de formatação
  const fmt = (title, content, onClick, extra = "") => {
    const b = h("button", { class: `fmt ${extra}`, type: "button", title, "aria-label": title }, content);
    b.addEventListener("mousedown", (e) => e.preventDefault());
    b.addEventListener("click", onClick);
    return b;
  };
  ui.fB = fmt(`Negrito (${MOD()}+B)`, h("span", { class: "letter", style: "font-weight:700", text: "B" }), () => editor.toggle("b"));
  ui.fI = fmt(`Itálico (${MOD()}+I)`, h("span", { class: "letter", style: "font-style:italic;font-family:Georgia,serif", text: "I" }), () => editor.toggle("i"));
  ui.fU = fmt(`Sublinhado (${MOD()}+U)`, h("span", { class: "letter", style: "text-decoration:underline", text: "U" }), () => editor.toggle("u"));
  ui.fX = fmt("Riscado", h("span", { class: "letter", style: "text-decoration:line-through", text: "S" }), () => editor.toggle("x"));
  ui.fSize = fmt("Tamanho da letra", [ic("text_size", 20), ic("chevron_down", 14)], () => sizePop(ui.fSize));
  ui.colorLine = h("span", { class: "swatch-line" });
  ui.fColor = fmt("Cor do texto", [ic("palette", 20), ui.colorLine], () => colorPop(ui.fColor, "fg"));
  ui.hlLine = h("span", { class: "swatch-line none" });
  ui.fHl = fmt("Marca-texto (fundo)", [ic("highlighter", 20), ui.hlLine], () => colorPop(ui.fHl, "bg"));
  ui.fClear = fmt("Limpar formatação", ic("clear_format", 20), () => editor.clearFormat());
  const bar = h(
    "div",
    { class: "fmt-bar", role: "toolbar", "aria-label": "Formatação" },
    ui.fB, ui.fI, ui.fU, ui.fX,
    h("span", { class: "fmt-sep" }),
    ui.fSize, ui.fColor, ui.fHl,
    h("span", { class: "fmt-sep" }),
    ui.fClear,
  );

  ui.textbox = h("div", { class: "textbox", "data-placeholder": "Digite ou cole a frase em inglês…", "aria-label": "Frase" });
  ui.hint = h("span", { class: "hint" });
  ui.count = h("span", { text: "" });
  ui.aiSwitch = toggle(S.settings.aiEnabled, async (v) => {
    await setSettings({ aiEnabled: v });
    pill(!v ? "Salvando sem corrigir" : fixOffline() ? "O corretor sem internet vai revisar antes de salvar" : "A IA vai revisar antes de salvar");
  }, "Revisar antes de salvar");
  ui.aiSwitch.input.id = "aiSwitch";
  ui.saveBtn = h(
    "button",
    { class: "btn primary", type: "button", onclick: () => onSave(), title: `Salvar (${MOD()}+Enter)` },
    ic("check", 20),
    "Salvar frase",
    h("span", { class: "kbd", text: `${MOD()}+Enter` }),
  );
  ui.saveBtn.addEventListener("mousedown", (e) => e.preventDefault());

  const body = h(
    "div",
    { class: "editor-body" },
    bar,
    h("div", { class: "textbox-wrap" }, ui.textbox),
    h("div", { class: "editor-meta" }, ui.hint, ui.count),
    h(
      "div",
      { class: "ai-row" },
      ic("sparkle", 18),
      h("label", { class: "txt", for: "aiSwitch", text: "Revisar antes de salvar" }),
      ui.aiSwitch,
    ),
    h("div", { class: "save-row" }, ui.saveBtn),
  );
  ui.editorCard = h(
    "section",
    { class: "editor-card enter", style: "--i:1", "aria-label": "Editor" },
    head,
    h("div", { class: "editor-panel" }, h("div", { class: "editor-inner" }, body)),
  );

  // Arrastar texto ou imagem para o editor
  ui.editorCard.addEventListener("dragover", (e) => {
    if ([...(e.dataTransfer?.types || [])].some((t) => t === "Files" || t === "text/plain")) ui.editorCard.classList.add("drop");
  });
  ui.editorCard.addEventListener("dragleave", (e) => {
    if (!ui.editorCard.contains(e.relatedTarget)) ui.editorCard.classList.remove("drop");
  });
  ui.editorCard.addEventListener("drop", () => ui.editorCard.classList.remove("drop"));

  editor = new Editor(ui.textbox, {
    onChange: () => {
      updateEditorMeta();
      scheduleDraft();
    },
    onState: (st) => updateToolbar(st),
    onSubmit: () => onSave(),
    onHint: (t) => showHint(t),
  });
  return ui.editorCard;
}

function setOpen(open, focus = false) {
  editorOpen = open;
  ui.editorCard.classList.toggle("open", open);
  ui.editorHead.setAttribute("aria-expanded", String(open));
  updateEditorMeta();
  if (open && focus) setTimeout(() => editor.focus(true), anim() ? 60 : 0);
  if (!open && ui.editorCard.contains(document.activeElement)) ui.editorHead.focus({ preventScroll: true });
}

function updateEditorMeta() {
  const n = editor.rt.text.trim().length;
  ui.count.textContent = n ? `${n} ${n === 1 ? "caractere" : "caracteres"}` : "";
  ui.editorLabel.textContent = editorOpen ? "Nova frase" : n ? "Continuar rascunho…" : "Escrever nova frase…";
  ui.undo.disabled = !editor.canUndo();
  ui.redo.disabled = !editor.canRedo();
}

let hintTimer = null;
function showHint(text) {
  ui.hint.textContent = text;
  ui.hint.classList.add("show");
  clearTimeout(hintTimer);
  hintTimer = setTimeout(() => ui.hint.classList.remove("show"), 2600);
}

function updateToolbar(st) {
  ui.fB.classList.toggle("on", !!st.b);
  ui.fI.classList.toggle("on", !!st.i);
  ui.fU.classList.toggle("on", !!st.u);
  ui.fX.classList.toggle("on", !!st.x);
  ui.fSize.classList.toggle("on", st.sz !== undefined && Math.abs(st.sz - 1) > 0.001);
  ui.colorLine.style.background = st.fg === undefined ? "linear-gradient(90deg,#2557d6,#c2410c,#0f766e)" : st.fg ? themed(st.fg) : "";
  ui.hlLine.classList.toggle("none", !st.bg && st.bg !== undefined);
  ui.hlLine.style.background = st.bg === undefined ? "linear-gradient(90deg,#ffe58f,#bbf7d0,#bfdbfe)" : st.bg ? themed(st.bg, true) : "";
  for (const [b, on] of [[ui.fB, st.b], [ui.fI, st.i], [ui.fU, st.u], [ui.fX, st.x]]) b.setAttribute("aria-pressed", String(!!on));
  updateEditorMeta();
}

function colorPop(anchor, attr) {
  if (popLayer?.anchor === anchor) return closePop();
  const cur = editor.current()[attr];
  const list = attr === "fg" ? TEXT_COLORS : HIGHLIGHTS;
  const names = attr === "fg" ? TEXT_COLOR_NAMES : HIGHLIGHT_NAMES;
  const pick = (v) => {
    closePop();
    if (attr === "fg") editor.setColor(v);
    else editor.setHighlight(v);
  };
  const sw = (v, name) =>
    h(
      "button",
      {
        class: `sw ${v === 0 && attr === "bg" ? "none" : ""} ${cur === v ? "sel" : ""}`,
        type: "button",
        title: name,
        "aria-label": name,
        style: v ? `background:${themed(v, attr === "bg")}` : attr === "fg" ? "background:var(--ink)" : "",
        onclick: () => pick(v),
      },
    );
  const more = h("div", { class: "more" }, h("div", {}, h("div", { class: "swatches wide" }, CUSTOM.map((v) => {
    const b = sw(v, toHex(v));
    return b;
  }))));
  const picker = h("input", { type: "color", value: cur ? toHex(cur) : attr === "fg" ? "#2557D6" : "#FFE58F", title: "Escolher qualquer cor" });
  picker.addEventListener("change", () => pick(fromHex(picker.value)));
  const moreBtn = h("button", { class: "btn ghost small", type: "button", text: "Mais cores" });
  moreBtn.addEventListener("click", () => {
    more.classList.toggle("open");
    moreBtn.textContent = more.classList.contains("open") ? "Menos cores" : "Mais cores";
  });
  popover(
    anchor,
    h(
      "div",
      {},
      h("h4", { text: attr === "fg" ? "Cor do texto" : "Marca-texto" }),
      h("div", { class: "swatches" }, list.map((v, i) => sw(v, names[i]))),
      more,
      h("div", { class: "row" }, moreBtn, h("span", { style: "flex:1" }), h("span", { class: "list-count", text: "Outra:" }), picker),
    ),
  );
}

function sizePop(anchor) {
  if (popLayer?.anchor === anchor) return closePop();
  const cur = editor.current().sz;
  popover(
    anchor,
    h(
      "div",
      { class: "size-list" },
      h("h4", { text: "Tamanho da letra" }),
      SIZES.map((sz, i) =>
        h(
          "button",
          {
            type: "button",
            class: `size-opt ${cur !== undefined && Math.abs(cur - sz) < 0.001 ? "sel" : ""}`,
            onclick: () => {
              closePop();
              editor.setSize(sz);
            },
          },
          h("span", { text: SIZE_NAMES[i] }),
          h("span", { style: `font-size:${16 * sz}px;font-weight:600`, text: "Aa" }),
        ),
      ),
    ),
  );
}

let draftTimer = null;
function scheduleDraft() {
  clearTimeout(draftTimer);
  draftTimer = setTimeout(() => {
    rf.setDraft(editor.isEmpty() ? null : editor.rt.encode());
  }, 500);
}

function onDiscard() {
  if (editor.isEmpty()) {
    setOpen(false);
    return;
  }
  editor.setContent(new RichText(""), { undoable: true });
  rf.setDraft(null);
  pill("Rascunho descartado (use ↶ para voltar)");
  editor.focus(true);
}

function putTextInEditor(text) {
  text = String(text || "").trim();
  if (!text) {
    pill(`Nada copiado: copie um texto (${MOD()}+C) e aperte o atalho de novo`);
    return;
  }
  if (editor.isEmpty()) editor.setContent(new RichText(text), { undoable: true });
  else editor.append(text);
  setOpen(true, true);
  pill("Texto colocado no editor");
}

// ---------- Salvar ----------

async function onSave() {
  const content = editor.content();
  if (!content.text.trim()) {
    setOpen(true, true);
    replay(ui.textbox, "shake");
    pill("Escreva uma frase primeiro");
    return;
  }
  if (!S.settings.aiEnabled) return savePhrase(content.encode(), false);
  openReview(content);
}

/** Corrigir no próprio computador: quando a pessoa escolheu, ou sem a chave da OpenAI. */
const fixOffline = () => !!S.settings.offlineFix || !S.hasApiKey;

async function savePhrase(json, fixed) {
  const plain = RichText.decode(json).text;
  const p = await rf.addPhrase(json, plain);
  if (!p) return pill("Não deu para salvar a frase");
  if (!S.phrases.some((x) => x.id === p.id)) S.phrases.push(p);
  editor.setContent(new RichText(""));
  clearTimeout(draftTimer);
  rf.setDraft(null);
  updateEditorMeta();
  if (query) {
    ui.search.value = "";
    query = "";
  }
  refreshAll(true);
  ui.right.scrollTo({ top: 0, behavior: anim() ? "smooth" : "auto" });
  pill(fixed ? "Frase corrigida e salva" : "Frase salva", "check");
  if (editorOpen) editor.focus(true);
}

// ---------- Lista ----------

function visibleList() {
  const all = activeList(S.phrases);
  if (!query) return { list: all, total: all.length };
  const q = fold(query);
  return { list: all.filter((p) => fold(p.plain).includes(q)), total: all.length };
}

function renderList(animate) {
  applyCtxClass();
  const { list, total } = visibleList();
  const doAnim = animate && anim();
  const keep = new Set(list.map((p) => p.id));
  for (const [id, el] of cards) {
    if (keep.has(id)) continue;
    cards.delete(id);
    exitCard(el, doAnim ? exitReason.get(id) || "fade" : null);
    exitReason.delete(id);
  }
  let ref = ui.list.firstElementChild;
  let i = 0;
  for (const p of list) {
    let el = cards.get(p.id);
    const isNew = !el;
    if (isNew) {
      el = makeCard(p);
      cards.set(p.id, el);
    } else fillCard(el, p);
    el._p = p;
    while (ref && ref.classList.contains("exiting")) ref = ref.nextElementSibling;
    if (el !== ref) ui.list.insertBefore(el, ref);
    else ref = ref.nextElementSibling;
    if (isNew) {
      if (animate === "boot" && anim()) {
        el.classList.add("enter");
        el.style.setProperty("--i", String(Math.min(i, 12) + 2));
        el.addEventListener("animationend", () => el.classList.remove("enter"), { once: true });
      } else if (doAnim) enterCard(el);
    }
    i++;
  }
  ui.listCount.textContent = query ? `${list.length} de ${total}` : total === 1 ? "1 frase" : `${total} frases`;
  if (list.length === 0) {
    ui.empty.replaceChildren(
      ic(query ? "search" : "pencil", 40),
      ...(query
        ? ["Nenhuma frase com esse texto."]
        : ["Nenhuma frase na lista.", h("br"), "Escreva no editor, cole um texto ou leia o texto de uma imagem."]),
    );
    ui.empty.hidden = false;
  } else ui.empty.hidden = true;
}

/**
 * Mouse em cima de um bloco: ele e o pedaço dele na frase natural ficam destacados (e o contrário, com o
 * mouse num pedaço da frase natural).
 */
function hoverBlocks(box) {
  const mark = (b) => {
    for (const el of box.querySelectorAll(".g.hl, .wp.hl")) el.classList.remove("hl");
    if (b != null) for (const el of box.querySelectorAll(`.g[data-b="${b}"], .wp[data-b="${b}"]`)) el.classList.add("hl");
  };
  box.addEventListener("mouseover", (e) => mark(e.target.closest(".g[data-b], .wp[data-b]")?.dataset.b ?? null));
  box.addEventListener("mouseleave", () => mark(null));
}

/**
 * O texto da frase (com a tradução embaixo de cada bloco e o "como entender" das partes difíceis, se
 * houver) e o meaning em itálico.
 */
function fillCard(card, p) {
  const tr = trOn() && p.tr ? p.tr : null;
  // Definição em inglês: aparece mesmo sem a tradução
  const def = !tr && isDef(p);
  const nt = def || (tr && Array.isArray(p.nt) && p.nt.length) ? p.nt : null;
  const text = card.querySelector(".text");
  // Identificador de expressões: as expressões ficam sublinhadas, no inglês e na tradução embaixo
  text.classList.toggle("expr", !!tr && exprOn());
  const key = JSON.stringify([p.content, tr, nt, p.mn || null]);
  if (card._key === key) return;
  card._key = key;
  text.classList.toggle("gloss", !!tr);
  text.dataset.s = "0";
  text.innerHTML = tr ? glossHtml(p.content, tr) : richHtml(p.content);
  const notes = card.querySelector(".notes");
  notes.hidden = !nt;
  notes.lang = def ? "en" : "pt-BR";
  notes.innerHTML = nt ? `<div class="nt-title">${!def ? "Como entender" : enKind(p) === "parts" ? "Structure in parts" : "How to understand"}</div>${notesHtml(nt)}` : "";
  const mn = card.querySelector(".meaning");
  mn.hidden = !p.mn;
  mn.innerHTML = p.mn ? meaningHtml(p.mn) : "";
}

function makeCard(p) {
  const text = h("div", { class: "text" });
  const notes = h("div", { class: "notes", lang: "pt-BR", hidden: true });
  const meaning = h("div", { class: "meaning", lang: "en", hidden: true });
  const del = h("button", { class: "del", type: "button", text: "Apagar", title: "Marcar como aprendida ou apagar (Delete)" });
  const card = h(
    "article",
    { class: "card", tabindex: "0", role: "listitem", title: "Clique para copiar · botão direito para mais opções" },
    h("div", { class: "body" }, text, notes, meaning),
    h("span", { class: "copied" }, ic("check", 15), "Copiada"),
    h("span", { class: "speaking" }, ic("speaker", 15), "Tocando"),
    del,
  );
  card._p = p;
  fillCard(card, p);
  hoverBlocks(text);
  card.addEventListener("click", (e) => {
    if (card._longPress) {
      card._longPress = false;
      return;
    }
    if (e.target.closest(".del")) return;
    if (getSelection()?.toString()) return;
    copyPhrase(card._p, card);
  });
  // Segurar o clique na frase também abre o menu (como o toque longo no celular)
  let pressTimer = null, pressAt = null;
  const cancelPress = () => {
    clearTimeout(pressTimer);
    pressAt = null;
  };
  card.addEventListener("pointerdown", (e) => {
    if (e.button !== 0 || e.target.closest(".del")) return;
    card._longPress = false;
    pressAt = { x: e.clientX, y: e.clientY };
    clearTimeout(pressTimer);
    pressTimer = setTimeout(() => {
      if (!pressAt || getSelection()?.toString()) return;
      card._longPress = true;
      phraseMenu(card._p, card, pressAt.x, pressAt.y);
      pressAt = null;
    }, 550);
  });
  card.addEventListener("pointermove", (e) => {
    if (pressAt && Math.hypot(e.clientX - pressAt.x, e.clientY - pressAt.y) > 6) cancelPress();
  });
  for (const ev of ["pointerup", "pointerleave", "pointercancel"]) card.addEventListener(ev, cancelPress);
  del.addEventListener("click", (e) => {
    e.stopPropagation();
    openDeleteSheet(card._p);
  });
  card.addEventListener("contextmenu", (e) => {
    e.preventDefault();
    phraseMenu(card._p, card, e.clientX, e.clientY);
  });
  card.addEventListener("keydown", (e) => {
    if (e.target !== card) return;
    if (e.key === "Enter" || e.key === " ") {
      e.preventDefault();
      copyPhrase(card._p, card);
    } else if (e.key === "Delete" || e.key === "Backspace") {
      e.preventDefault();
      openDeleteSheet(card._p);
    } else if (e.key === "ContextMenu" || (e.shiftKey && e.key === "F10")) {
      e.preventDefault();
      const r = card.getBoundingClientRect();
      phraseMenu(card._p, card, r.left + 24, r.top + 24);
    } else if (e.key === "ArrowDown" || e.key === "ArrowUp") {
      e.preventDefault();
      const sib = e.key === "ArrowDown" ? card.nextElementSibling : card.previousElementSibling;
      sib?.focus();
    }
  });
  return card;
}

function phraseMenu(p, card, x, y) {
  // Um "Copiar" só: o jeito de copiar (ChatGPT ou com formatação) fica em Configurações → Copiar frases
  const rt = RichText.decode(p.content);
  // Selecionador de contexto: com um pedaço da frase selecionado, "Entender significado" vem primeiro
  const sel = ctxOn() ? selectionInCard() : null;
  const aiGroup = (label, iconName, prompt) => ({
    label,
    icon: iconName,
    chips: AI_TARGETS.map((t) => ({ label: t.name, action: () => askAi(t, prompt) })),
  });
  const marked = highlightParts(rt).length > 0;
  openMenu(x, y, [
    sel && sel.card === card ? { label: "Entender significado", icon: "book", action: () => understandSel(sel) } : null,
    sel && sel.card === card ? { label: "Explicação com gramática", icon: "layers", action: () => understandSel(sel, true) } : null,
    { label: "Copiar", icon: "copy", action: () => copyPhrase(p, card) },
    ttsOn() ? { label: "Escutar áudio", icon: "speaker", action: () => playPhrase(p, card) } : null,
    ...Object.entries(EN_KINDS).map(([k, t]) => enOn() === k || enKind(p) === k
      ? { label: enKind(p) === k ? `Refazer ${t.the}` : explained(p) ? `Trocar ${t.by}` : t.name, icon: k === "parts" ? "layers" : "book", action: () => translateOne(p, card, k) }
      : null),
    isDef(p) ? { label: `Tirar ${EN_KINDS[enKind(p)].the}`, icon: "close", action: () => clearExtra(p, "tr") } : null,
    trOn() ? { label: p.tr ? "Refazer a tradução linha a linha" : "Tradução linha a linha", icon: "translate", action: () => translateOne(p, card, "tr") } : null,
    trOn() && p.tr ? { label: "Tirar a tradução linha a linha", icon: "close", action: () => clearExtra(p, "tr") } : null,
    marked ? { label: p.mn ? "Meaning de novo" : "Meaning (em inglês)", icon: "book", action: () => askMeaning(p, card) } : null,
    p.mn ? { label: "Tirar o meaning", icon: "close", action: () => clearExtra(p, "mn") } : null,
    p.tr ? { label: "Enviar ao Anki", icon: "send", action: () => sendToAnki(p) } : null,
    "sep",
    aiGroup("Revisar gramática e pontuação", "sparkle", reviewPrompt(rt)),
    boldParts(rt).length ? aiGroup("Significado do negrito", "book", meaningPrompt(rt)) : null,
    "sep",
    { label: "Informações", icon: "info", action: () => showInfo(p) },
    "sep",
    { label: "Frase aprendida", icon: "check", action: () => setStatus(p, LEARNED) },
    { label: "Apagar…", icon: "trash", danger: true, action: () => openDeleteSheet(p) },
  ].filter(Boolean));
}

/** Níveis de inglês e como ficam a tradução e as explicações em cada um (os mesmos textos do celular). */
const LEVELS = [
  ["A1", "Não sei nada: português bem simples, com cada palavra explicada."],
  ["A2", "Sei o básico: cada palavra explicada, com menos detalhe nas mais comuns."],
  ["B1", "Intermediário: cada palavra, com mais atenção às expressões e aos tempos verbais."],
  ["B2", "Intermediário avançado: só phrasal verbs, expressões e palavras menos comuns."],
  ["C1", "Avançado: só o que é difícil, com as diferenças de sentido e de tom."],
  ["C2", "Quase nativo: só as sutilezas."],
];

// ---------- Selecionador de contexto ("Entender significado") ----------

/** Com o Selecionador ligado, o texto das frases pode ser selecionado (o português embaixo, não). */
function applyCtxClass() {
  document.body.classList.toggle("ctx-on", ctxOn());
  if (!ctxOn()) hideCtxBtn();
}

/** Um ponto da seleção como (nó de texto, posição), mesmo quando a seleção para entre elementos. */
function textPoint(node, offset) {
  if (node.nodeType === Node.TEXT_NODE) return [node, offset];
  const kids = node.childNodes;
  if (offset < kids.length) {
    const t = document.createTreeWalker(kids[offset], NodeFilter.SHOW_TEXT).nextNode();
    if (t) return [t, 0];
  }
  for (let k = Math.min(offset, kids.length) - 1; k >= 0; k--) {
    const w = document.createTreeWalker(kids[k], NodeFilter.SHOW_TEXT);
    let last = null;
    for (let t = w.nextNode(); t; t = w.nextNode()) last = t;
    if (kids[k].nodeType === Node.TEXT_NODE) last = kids[k];
    if (last) return [last, last.length];
  }
  return [node, offset];
}

/** Onde um ponto da seleção fica no texto da frase (as partes em inglês têm data-s = onde começam). */
function plainOffset(node, offset) {
  const [n, o] = textPoint(node, offset);
  const el = n.nodeType === Node.TEXT_NODE ? n.parentElement : n;
  if (!el) return null;
  // Na frase natural embaixo das palavras: conta como o fim da frase
  if (el.closest(".gl-whole")) {
    const ges = el.closest(".text")?.querySelectorAll(".ge") || [];
    const last = ges[ges.length - 1];
    return last ? Number(last.dataset.s) + last.textContent.length : null;
  }
  // No português (embaixo de uma parte, ou a tradução inteira): conta como o fim do inglês dessa parte
  const pt = el.closest(".gp, .glit, .gl-full");
  if (pt) {
    const en = !pt.classList.contains("gl-full") ? pt.parentElement.querySelector(".ge") : pt.parentElement.querySelector(".gl-text");
    return en ? Number(en.dataset.s) + en.textContent.length : null;
  }
  const base = el.closest("[data-s]");
  if (!base) return null;
  const r = document.createRange();
  r.selectNodeContents(base);
  try {
    r.setEnd(n, o);
  } catch {
    return null;
  }
  return Number(base.dataset.s) + r.toString().length;
}

/** A seleção atual, se estiver dentro do texto de uma frase: {card, p, start, end, rect}. */
function selectionInCard() {
  const sel = getSelection();
  if (!sel || sel.isCollapsed || !sel.rangeCount) return null;
  const r = sel.getRangeAt(0);
  const box = r.commonAncestorContainer.nodeType === Node.TEXT_NODE ? r.commonAncestorContainer.parentElement : r.commonAncestorContainer;
  const text = box?.closest?.(".card .text");
  if (!text) return null;
  const card = text.closest(".card");
  const start = plainOffset(r.startContainer, r.startOffset);
  const end = plainOffset(r.endContainer, r.endOffset);
  if (start == null || end == null || end <= start || !card?._p) return null;
  const plain = RichText.decode(card._p.content).text;
  if (!/[\p{L}\p{N}]/u.test(plain.slice(start, end))) return null;
  return { card, p: card._p, start, end, rect: r.getBoundingClientRect(), text: plain.slice(start, end).trim() };
}

let ctxBtn = null;
function hideCtxBtn() {
  ctxBtn?.remove();
  ctxBtn = null;
}

/** O botão "Entender significado" logo acima do que foi selecionado. */
function showCtxBtn(sel) {
  hideCtxBtn();
  const go = (iconName, label, title, grammar) =>
    h("button", { class: "ctx-btn", type: "button", title, onclick: () => {
      hideCtxBtn();
      understandSel(sel, grammar);
    } }, ic(iconName, 16), label);
  ctxBtn = h("div", { class: "ctx-btns" },
    go("book", "Entender significado", "Explicar o que foi selecionado", false),
    go("layers", "Explicação com gramática", "Explicar a gramática do que foi selecionado", true));
  // Sem tirar a seleção ao clicar
  ctxBtn.addEventListener("mousedown", (e) => e.preventDefault());
  document.body.append(ctxBtn);
  const w = ctxBtn.offsetWidth, ht = ctxBtn.offsetHeight;
  const x = Math.min(Math.max(8, sel.rect.left + sel.rect.width / 2 - w / 2), innerWidth - w - 8);
  let y = sel.rect.top - ht - 8;
  if (y < 8) y = sel.rect.bottom + 8;
  ctxBtn.style.left = `${x}px`;
  ctxBtn.style.top = `${y}px`;
}

function watchSelection() {
  const check = () =>
    setTimeout(() => {
      if (!ctxOn()) return hideCtxBtn();
      const sel = selectionInCard();
      if (sel) showCtxBtn(sel);
      else hideCtxBtn();
    }, 0);
  document.addEventListener("mouseup", (e) => {
    if (!e.target.closest?.(".ctx-btns")) check();
  });
  document.addEventListener("keyup", (e) => {
    if (e.shiftKey || e.key === "Shift") check();
  });
  document.addEventListener("selectionchange", () => {
    if (ctxBtn && getSelection()?.isCollapsed) hideCtxBtn();
  });
  document.addEventListener("scroll", hideCtxBtn, { capture: true, passive: true });
  addEventListener("resize", hideCtxBtn);
}

/** Pop-up quadrado com a explicação da parte selecionada (cinza-claro e itálico), ou com a gramática dela. */
async function understandSel(sel, grammar = false) {
  hideCtxBtn();
  const lang = grammar || S.settings.ctxLang === "en" ? "en" : "pt-BR";
  const title = grammar ? "Explicação com gramática" : "Entender significado";
  const d = dialog({ label: title, cls: "ctx-dialog" });
  const body = h("div", { class: "ctx-body", lang }, h("div", { class: "ctx-wait" }, h("span", { class: "spinner" }), "Explicando…"));
  const closeBtn = h("button", { class: "btn secondary", type: "button", text: "Fechar", onclick: () => d.close() });
  d.box.append(
    h("div", { class: "ctx-head" }, ic(grammar ? "layers" : "book", 18), h("h3", { text: title })),
    h("div", { class: "ctx-sel", lang: "en", text: `“${sel.text}”` }),
    body,
    h("div", { class: "actions-row" }, closeBtn),
  );
  closeBtn.focus();
  const r = await rf.gptUnderstand(sel.p.id, sel.start, sel.end, grammar);
  if (d.layer.closed) return;
  if (r?.ok) {
    // A gramática vem sempre em inglês, seja qual for o idioma do Selecionador
    const en = grammar || lang === "en";
    // Só um pedaço de uma estrutura maior: a estrutura inteira vem primeiro
    body.replaceChildren(
      ...[
        r.f ? h("p", { class: "ctx-f" }, en ? "Complete structure: " : "Estrutura completa: ", h("b", { lang: "en", text: `“${r.f}”` })) : null,
        r.g ? h("p", { class: "ctx-g" }, "Grammar: ", h("b", { text: r.g })) : null,
        r.u ? h("p", { class: "ctx-u" }, "How it is built: ", h("b", { lang: "en", text: r.u })) : null,
        // Em português, a tradução; em inglês, só a explicação
        r.tr && !en ? h("p", { class: "ctx-tr" }, "Tradução: ", h("b", { text: r.tr })) : null,
        h("p", { class: "ctx-d", text: r.d }),
        r.ex ? h("p", { class: "ctx-ex", lang: "en", text: `Example: “${r.ex}”` }) : null,
      ].filter(Boolean),
    );
  } else {
    body.replaceChildren(h("p", { class: "ctx-err", text: r?.error || "Não deu para explicar agora. Tente de novo." }));
    if (r?.keyProblem) {
      closeBtn.textContent = "Ver a chave";
      closeBtn.onclick = () => {
        d.close();
        apiKeyDialog();
      };
    }
  }
}

// ---------- Gerador de exemplos de uso ----------

/** Gerador de exemplos de uso ligado (precisa da chave da OpenAI). */
const exOn = () => !!(S.settings.examplesEnabled && S.hasApiKey);

/**
 * Um exemplo com a palavra/expressão sublinhada ou em negrito, na cor escolhida. O ícone de tradução
 * pede a tradução linha a linha (ChatGPT) e mostra o português embaixo de cada bloco; tocar de novo
 * volta ao exemplo sozinho (a tradução fica guardada enquanto a tela está aberta). O ▶ toca o exemplo na voz do
 * ElevenLabs e o ícone do Anki faz um card dele (sempre com o áudio) com a definição e a pronúncia atrás.
 */
function exampleLine(text, term, i, mark, sense, d) {
  const segs = markSegments(text, term).map((p) => (p.m ? h("span", { class: `ex-m ${mark}`, text: p.t }) : document.createTextNode(p.t)));
  const plain = plainExample(text);
  const line = h("span", { class: "ex-t", lang: "en" }, ...segs);
  const gloss = h("div", { class: "ex-gloss", lang: "en", hidden: true });
  hoverBlocks(gloss);
  const notes = h("div", { class: "ex-notes", hidden: true });
  const trBtn = h("button", { class: "icon-btn ex-tr", type: "button", title: "Tradução linha a linha", "aria-label": "Tradução linha a linha", "aria-pressed": "false" }, ic("translate", 18));
  let got = null;
  let busy = false;
  const show = (on) => {
    line.hidden = on;
    gloss.hidden = !on;
    notes.hidden = !on || !notes.childElementCount;
    trBtn.classList.toggle("on", on);
    trBtn.setAttribute("aria-pressed", String(on));
    trBtn.title = on ? "Esconder a tradução" : "Tradução linha a linha";
  };
  trBtn.onclick = async (e) => {
    e.stopPropagation();
    if (busy) return;
    if (got) return show(gloss.hidden);
    busy = true;
    trBtn.classList.add("busy");
    trBtn.replaceChildren(h("span", { class: "spinner tiny" }));
    const r = await rf.gptTranslateLine(exampleForTranslation(text, term));
    busy = false;
    trBtn.classList.remove("busy");
    trBtn.replaceChildren(ic("translate", 18));
    if (!r?.ok) return gptError(r || {}, "traduzir o exemplo");
    got = r;
    gloss.innerHTML = exampleGlossHtml(text, term, mark, r.c);
    notes.innerHTML = r.n?.length ? `<div class="nt-title">Como entender</div>${notesHtml(r.n)}` : "";
    show(true);
  };
  const playBtn = h("button", { class: "icon-btn ex-play", type: "button", title: "Ouvir o exemplo", "aria-label": "Ouvir o exemplo" }, ic("play", 18));
  const playIcon = (on) => {
    playBtn.replaceChildren(ic(on ? "stop" : "play", 18));
    playBtn.title = on ? "Parar" : "Ouvir o exemplo";
    playBtn.setAttribute("aria-label", playBtn.title);
  };
  let loading = false;
  playBtn.onclick = async (e) => {
    e.stopPropagation();
    if (player?.card === playBtn) return stopAudio();
    if (loading || !(await needTts(d))) return;
    loading = true;
    playBtn.replaceChildren(h("span", { class: "spinner tiny" }));
    const r = await rf.ttsAudio(plain);
    loading = false;
    playIcon(false);
    if (d.layer.closed) return;
    if (r?.error) return pill(r.error, "speaker");
    playIcon(true);
    await playBytes(r.bytes, { card: playBtn, onStop: () => playIcon(false) });
  };
  const ankiBtn = h("button", { class: "icon-btn ex-anki", type: "button", title: "Enviar este exemplo ao Anki", "aria-label": "Enviar este exemplo ao Anki" }, ankiIcon());
  ankiBtn.onclick = async (e) => {
    e.stopPropagation();
    if (ankiBusy || !(await needTts(d))) return;
    ankiBusy = true;
    try {
      const deck = await askDeck("O exemplo vai na frente, com o áudio; a classe da palavra, a pronúncia e a definição em inglês vão atrás.", true);
      if (!deck) return;
      ankiBtn.replaceChildren(h("span", { class: "spinner tiny" }));
      ankiDone(await rf.ankiExample({ term, ex: text, c: sense.c, p: sense.p, d: sense.d }, deck.name));
    } finally {
      ankiBtn.replaceChildren(ankiIcon());
      ankiBusy = false;
    }
  };
  return h(
    "li",
    {
      class: "ex-item",
      title: "Clique para copiar",
      tabindex: "0",
      onclick: async () => {
        await rf.copy({ text: plain });
        pill("Exemplo copiado", "copy");
      },
      onkeydown: (e) => e.target === e.currentTarget && (e.key === "Enter" || e.key === " ") && (e.preventDefault(), e.currentTarget.click()),
    },
    h("span", { class: "ex-n", text: `${i + 1} - ` }),
    h("div", { class: "ex-body" }, line, gloss, notes),
    h("div", { class: "ex-tools" }, playBtn, trBtn, ankiBtn),
  );
}

/** Tela do gerador: palavra/expressão, definição (opcional) e quantidade; depois, só os exemplos. */
function examplesDialog() {
  if (!exOn()) return;
  const d = dialog({ label: "Gerador de exemplos de uso", cls: "ex-dialog", onClose: () => stopAudio() });
  let count = clampCount(S.settings.examplesCount);
  let busy = false;
  const term = h("input", { class: "input", type: "text", maxlength: String(TERM_MAX), lang: "en", spellcheck: "false", autocomplete: "off", placeholder: "ex.: pick, back away, get off your high horse", "aria-label": "Palavra, expressão ou phrasal verb" });
  const def = h("textarea", { class: "input ex-def", rows: "2", maxlength: String(DEF_MAX), lang: "en", spellcheck: "false", placeholder: "ex.: to move backwards because you are afraid", "aria-label": "Definição em inglês (opcional)" });
  const num = h("span", { class: "ex-num", "aria-live": "polite" });
  const minus = h("button", { class: "icon-btn ex-step", type: "button", title: "Menos", "aria-label": "Menos exemplos" }, ic("minus", 18));
  const plus = h("button", { class: "icon-btn ex-step", type: "button", title: "Mais", "aria-label": "Mais exemplos" }, ic("plus", 18));
  const hint = h("span", { class: "ex-hint" });
  const errMsg = h("p", { class: "ex-err-msg" });
  const errNote = h("p", { class: "ex-err-note", lang: "en" });
  const err = h("div", { class: "ex-err", role: "alert", hidden: true }, errMsg, errNote);
  const go = h("button", { class: "btn primary ex-go", type: "button" });
  const renderCount = () => {
    num.textContent = String(count);
    minus.disabled = count <= EX_MIN;
    plus.disabled = count >= EX_MAX;
    hint.textContent = def.value.trim() ? (count === 1 ? "exemplo com essa definição" : "exemplos com essa definição") : count === 1 ? "exemplo para cada significado" : "exemplos para cada significado";
  };
  const step = (k) => {
    count = clampCount(count + k);
    renderCount();
  };
  minus.onclick = () => step(-1);
  plus.onclick = () => step(1);
  def.addEventListener("input", renderCount);
  const setBusy = (v) => {
    busy = v;
    for (const el of [term, def, minus, plus]) el.disabled = v;
    if (!v) renderCount();
    go.disabled = v;
    go.replaceChildren(...(v ? [h("span", { class: "spinner tiny" }), "Gerando exemplos…"] : [ic("examples", 18), "Gerar exemplos"]));
  };
  const showErr = (msg, note = "") => {
    errMsg.textContent = msg;
    errNote.textContent = note;
    errNote.hidden = !note;
    err.hidden = false;
    replay(err, "shake");
  };
  const closeBtn = () => h("button", { class: "icon-btn", type: "button", title: "Fechar", "aria-label": "Fechar", onclick: () => d.close() }, ic("close", 20));

  const form = h(
    "div",
    { class: "ex-form" },
    h("div", { class: "ex-head" }, ic("examples", 20), h("h3", { text: "Gerador de exemplos de uso" }), h("span", { class: "spacer" }), closeBtn()),
    h("label", { class: "ex-field" }, h("span", { text: "Palavra / Expressão / Phrasal verb" }), term),
    h("label", { class: "ex-field" }, h("span", {}, "Definição ", h("i", { text: "(em inglês, opcional: sem ela, o app ensina os significados)" })), def),
    h("div", { class: "ex-field" }, h("span", { text: "Quantidade de exemplos" }), h("div", { class: "ex-count" }, minus, num, plus, hint)),
    err,
    h("div", { class: "ex-actions" }, go),
  );
  const results = h("div", { class: "ex-results", hidden: true });
  d.box.append(form, results);

  const showForm = () => {
    stopAudio();
    results.hidden = true;
    results.replaceChildren();
    form.hidden = false;
    d.box.classList.remove("showing");
    term.focus();
    term.select();
  };
  const showResults = (t, hasDef, senses) => {
    const mark = exMark(S.settings.examplesMark);
    const list = h("div", { class: "ex-list" });
    list.style.setProperty("--ex-color", themed(fromHex(exColor(S.settings.examplesColor)[2])));
    for (const s of senses) {
      // Sem definição: os exemplos separados por significado, cada um com a definição e como usar
      if (!hasDef && s.d) {
        const many = senses.length > 1;
        list.append(
          h(
            "div",
            { class: "ex-sense", lang: "en" },
            h("div", {}, h("span", { class: "ex-sense-k", text: many ? `Meaning ${senses.indexOf(s) + 1}` : "Meaning" }), s.c ? h("span", { class: "ex-sense-c", title: "O que a palavra é neste significado", text: s.c }) : null, s.p ? h("span", { class: "ex-sense-p", title: "Pronúncia (inglês americano)", text: s.p }) : null),
            h("p", { class: "ex-sense-d", text: s.d }),
            s.u ? h("p", { class: "ex-sense-u" }, h("b", { text: "How to use it: " }), s.u) : null,
          ),
        );
      }
      list.append(h("ol", { class: "ex-ol" }, ...s.ex.map((e, i) => exampleLine(e, t, i, mark, s, d))));
    }
    results.replaceChildren(
      h(
        "div",
        { class: "ex-head" },
        h("button", { class: "btn ghost small ex-back", type: "button", title: "Gerar outros exemplos", onclick: showForm }, ic("back", 16), "Nova busca"),
        h("b", { class: "ex-term", lang: "en", text: t }),
        h("span", { class: "spacer" }),
        closeBtn(),
      ),
      list,
    );
    form.hidden = true;
    results.hidden = false;
    d.box.classList.add("showing");
    list.focus?.();
  };
  go.onclick = async () => {
    if (busy) return;
    const t = term.value.replace(/\s+/g, " ").trim();
    const df = def.value.replace(/\s+/g, " ").trim();
    if (!t) {
      replay(term, "shake");
      return term.focus();
    }
    err.hidden = true;
    setBusy(true);
    if (count !== S.settings.examplesCount) setSettings({ examplesCount: count });
    const r = await rf.gptExamples(t, df, count);
    if (d.layer.closed) return;
    setBusy(false);
    if (r?.ok) return showResults(t, !!df, r.senses);
    if (r?.why) return showErr(r.error, r.note);
    showErr(r?.error || "Não deu para gerar os exemplos agora. Tente de novo.");
    if (r?.keyProblem) {
      d.close();
      gptError(r, "gerar exemplos");
    }
  };
  for (const el of [term, def]) {
    el.addEventListener("keydown", (e) => {
      if (e.key === "Enter" && !e.shiftKey) {
        e.preventDefault();
        go.click();
      }
    });
  }
  setBusy(false);
  // Só se a pessoa ainda não entrou noutro campo
  setTimeout(() => document.activeElement !== def && term.focus(), 50);
}

/** Abre o ChatGPT, o Claude ou o Gemini com o pedido (em inglês) e deixa o pedido copiado para colar. */
async function askAi(target, prompt) {
  await rf.copy({ text: prompt });
  await rf.openExternal(target.url(prompt));
  pill(
    target.prefills
      ? `Abrindo o ${target.name} com o pedido (também ficou copiado, se precisar colar)`
      : `Abrindo o ${target.name}: cole o pedido com ${MOD()}+V e envie`,
    "chat",
  );
}

// ---------- ChatGPT: tradução embaixo das partes e meaning ----------

const trOn = () => !!(S.settings.translateEnabled && S.hasApiKey);
const trAuto = () => !!(S.settings.translateAuto && trOn());
/** Definição em inglês: as frases novas vêm com o "How to understand", no lugar da tradução em português. */
const defOn = () => !!(S.settings.defineEnabled && S.hasApiKey);
/** Explicar estrutura em partes: as frases novas vêm com cada termo, expressão e colocação explicados em inglês. */
const partsOn = () => !!(S.settings.partsEnabled && S.hasApiKey);
/** O jeito de explicar em inglês que está ligado ("" = nenhum). */
const enOn = () => (partsOn() ? "parts" : defOn() ? "def" : "");
/** Os nomes de cada jeito: no botão, no menu da frase e nos avisos. */
const EN_KINDS = {
  def: { name: "Definição em inglês", the: "a definição em inglês", by: "pela definição em inglês", gone: "Definição em inglês tirada", short: "a definição" },
  parts: { name: "Estrutura em partes (inglês)", the: "a estrutura em partes (inglês)", by: "pela estrutura em partes (inglês)", gone: "Estrutura em partes tirada", short: "a estrutura em partes" },
};
/** O que a frase tem em inglês, no lugar da tradução: "def", "parts" ou "". */
const enKind = (p) => (!isDef(p) ? "" : p.nt[0].k ? "parts" : "def");
/** A frase tem uma explicação em inglês (e não a tradução). */
const isDef = (p) => !p.tr && !!p.nt?.[0]?.en;
const explained = (p) => !!p.tr || isDef(p);
/** Identificador de expressões: sublinha as expressões da tradução linha a linha (inglês e português). */
const exprOn = () => trOn() && !!S.settings.exprEnabled;
/** Selecionador de contexto: selecionar parte da frase e "Entender significado". */
const ctxOn = () => !!(S.settings.ctxEnabled && S.hasApiKey);
let trProgress = null;

function renderTranslate() {
  if (!ui.trBtn) return;
  ui.exBtn.hidden = !exOn();
  const on = trOn() || !!enOn();
  const what = EN_KINDS[enOn()]?.name || "Tradução linha a linha";
  ui.trBtn.hidden = !on;
  ui.trProg.hidden = !on || !trProgress;
  if (!on) return;
  const busy = !!trProgress;
  const list = activeList(S.phrases);
  const missing = list.filter((p) => !explained(p)).length;
  ui.trBtn.replaceChildren(ic(busy ? "stop" : "translate", busy ? 16 : 20));
  ui.trBtn.classList.toggle("busy", busy);
  ui.trBtn.classList.toggle("done", !busy && list.length > 0 && missing === 0);
  ui.trProg.textContent = busy && trProgress.total ? `${trProgress.done}/${trProgress.total}` : busy ? "…" : "";
  const title = busy
    ? `${what}: ${trProgress.done} de ${trProgress.total} (clique para parar)`
    : missing
      ? `${what} ${missing === 1 ? "da frase que ainda não tem" : `das ${missing} frases que ainda não têm`} (ChatGPT)`
      : `Todas as frases já têm ${enOn() ? "tradução ou explicação em inglês" : "tradução linha a linha"} (clique para refazer todas)`;
  ui.trBtn.title = title;
  ui.trBtn.setAttribute("aria-label", title);
}

/** Erro do ChatGPT: avisa e, se for a chave ou os créditos, abre as configurações. */
function gptError(r, what) {
  pill(r.made ? `${r.error} (${r.made} ${r.made === 1 ? "frase traduzida" : "frases traduzidas"} antes)` : r.error || `Não deu para ${what} agora`, "translate");
  if (r.keyProblem) openSettings("ai");
}

/** kind: "tr" (tradução) ou "def" (definição em inglês); sem ele, cada frase refaz o que já tem. */
async function runTranslate(ids, force = false, alt = false, kind = "") {
  trProgress = { done: 0, total: 0 };
  renderTranslate();
  const r = await rf.gptTranslate(ids, force, alt, kind);
  if (r?.busy) return null;
  trProgress = null;
  renderTranslate();
  return r;
}

async function onTranslateAll() {
  if (trProgress) {
    rf.gptCancel();
    return;
  }
  const list = activeList(S.phrases);
  if (!list.length) return pill("Nenhuma frase na lista", "translate");
  let ids = list.filter((p) => !explained(p)).map((p) => p.id);
  let force = false;
  if (!ids.length) {
    // Todas já têm tradução: pergunta antes de gastar tokens de novo
    const again = await ask({
      title: enOn() ? "Refazer as explicações de todas?" : "Refazer a tradução linha a linha de todas?",
      text: enOn()
        ? "Todas as frases já têm a tradução ou uma explicação em inglês. Cada uma refaz a que tem (gasta tokens). Para uma frase só: botão direito nela."
        : `${list.length === 1 ? "A frase já tem tradução linha a linha" : `As ${list.length} frases já têm tradução linha a linha`}. Refazer troca as traduções (gasta tokens). Para uma frase só: botão direito nela → Refazer a tradução linha a linha.`,
      buttons: [
        { label: "Cancelar", value: false, cls: "ghost" },
        { label: "Refazer", value: true, cls: "primary" },
      ],
    });
    if (!again || trProgress) return;
    // As traduções escondidas (com a tradução desligada) ficam como estão
    ids = list.filter((p) => isDef(p) || trOn()).map((p) => p.id);
    force = true;
  }
  const def = !!enOn();
  const r = await runTranslate(ids, force);
  if (!r) return;
  if (r.error) gptError(r, def ? "explicar" : "traduzir");
  else if (def) pill(`${r.made} ${r.made === 1 ? "frase explicada" : "frases explicadas"}${r.failed && !r.cancelled ? ` · ${r.failed} sem resposta, clique no botão de novo` : ""}`, "book");
  else if (r.cancelled) pill(`Parado: ${r.made} ${r.made === 1 ? "frase traduzida" : "frases traduzidas"}`, "translate");
  else if (r.failed) pill(`${r.made} ${r.made === 1 ? "frase traduzida" : "frases traduzidas"} · ${r.failed} sem resposta, clique no botão de novo`, "translate");
  else pill(r.made === 1 ? "Frase traduzida" : `${r.made} frases traduzidas`, "translate");
}

async function translateOne(p, card, kind) {
  if (trProgress) return pill("Espere terminar a tradução linha a linha que está andando", "translate");
  // Já traduzida: "Refazer" pede outra tradução possível (o sentido anterior não bateu com o contexto)
  const en = EN_KINDS[kind];
  const def = !!en;
  const again = !!p.tr && !def;
  card?.classList.add("loading-audio");
  const r = await runTranslate([p.id], true, again, kind);
  card?.classList.remove("loading-audio");
  if (!r) return;
  if (r.error) gptError(r, def ? "explicar em inglês" : "traduzir");
  else if (def) pill(r.made ? `${en.name} embaixo da frase` : `O ChatGPT não mandou ${en.short}. Tente de novo.`, "book");
  else if (!r.made) pill("O ChatGPT não mandou a tradução linha a linha. Tente de novo.", "translate");
  else pill(again ? "Outra tradução linha a linha: o ChatGPT tentou outro sentido" : "Frase traduzida", "translate");
}

async function askMeaning(p, card) {
  card?.classList.add("loading-audio");
  const slow = setTimeout(() => pill("Pedindo o meaning ao ChatGPT…", "book"), 350);
  const r = await rf.gptMeaning(p.id);
  clearTimeout(slow);
  card?.classList.remove("loading-audio");
  if (r?.error) return gptError(r, "pedir o meaning");
  pill("Meaning embaixo da frase", "book");
}

async function clearExtra(p, which) {
  const en = EN_KINDS[enKind(p)];
  await rf.gptClear(p.id, which);
  pill(which === "tr" ? en ? en.gone : "Tradução linha a linha tirada" : "Meaning tirado", "check");
}

// ---------- Anki ----------

const ankiIcon = () => h("img", { class: "anki-ic", src: "anki.png", alt: "", draggable: "false" });
let ankiBusy = false;

/** O baralho do último envio (ou o do app). */
const lastDeck = () => S.settings.ankiDecks?.[0] || "Rascunho de Frases";

/**
 * Pergunta o baralho: os que a pessoa tem no Anki deste computador, os já usados aqui ou um nome novo.
 * Devolve {name}, "tts" (ligar o áudio antes) ou null (cancelou).
 */
async function askDeck(text, audio) {
  const input = h("input", { class: "input deck-name", type: "text", maxlength: "100", spellcheck: "false", autocomplete: "off", "aria-label": "Baralho do Anki", value: lastDeck() });
  input.value = lastDeck();
  const list = h("div", { class: "deck-list", role: "listbox", "aria-label": "Seus baralhos" });
  let names = [];
  const render = () => {
    const typed = input.value.trim().toLowerCase();
    // Escrevendo um nome: só os parecidos. Com um baralho da lista escolhido: todos
    const some = names.some((n) => n.toLowerCase() === typed) ? names : names.filter((n) => n.toLowerCase().includes(typed));
    list.hidden = !some.length;
    list.replaceChildren(
      ...some.map((n) =>
        h(
          "button",
          {
            class: `deck-item${n.toLowerCase() === typed ? " sel" : ""}`,
            type: "button",
            role: "option",
            "aria-selected": String(n.toLowerCase() === typed),
            onclick: () => {
              input.value = n;
              render();
            },
          },
          h("span", { text: n.replaceAll("::", " › ") }),
          ic("check", 16),
        ),
      ),
    );
  };
  const setNames = (more) => {
    const seen = new Set();
    names = [...(S.settings.ankiDecks || []), ...more, "Rascunho de Frases"].filter((n) => !seen.has(n.toLowerCase()) && seen.add(n.toLowerCase()));
    render();
  };
  setNames([]);
  rf.ankiDecks().then((more) => setNames(more || []));
  input.addEventListener("input", render);
  const body = h(
    "div",
    { class: "deck-pick" },
    h("label", { class: "deck-label" }, h("span", { text: "Baralho" }), input),
    list,
    h("p", { class: "deck-hint", text: "Escolha um baralho ou escreva o nome de um novo. Um card que já está no Anki continua no baralho em que está." }),
  );
  const asked = ask({
    title: "Enviar ao Anki",
    text,
    body,
    buttons: [
      { label: "Cancelar", value: "", cls: "ghost" },
      ...(audio ? [] : [{ label: "Ligar o áudio", value: "tts", cls: "ghost" }]),
      { label: audio ? "Enviar" : "Enviar sem áudio", value: "go", cls: "primary deck-go" },
    ],
  });
  const go = body.parentElement.querySelector(".deck-go");
  input.addEventListener("keydown", (e) => e.key === "Enter" && (e.preventDefault(), go.click()));
  const got = await asked;
  return got === "go" ? { name: input.value } : got || null;
}

/** O aviso depois de montar os cards. */
function ankiDone(r) {
  if (r?.decks) S.settings.ankiDecks = r.decks;
  if (r?.error) return pill(r.error, "send");
  const what = `${r.sent === 1 ? "1 card" : `${r.sent} cards`}${r.silent && r.silent < r.sent ? ` (${r.silent} sem áudio)` : ""}`;
  pill(r.noAnki ? `O Anki não abriu: instale o Anki e abra o arquivo da pasta (${what})` : `${what} no Anki, em “${r.deck}”: confirme a importação na janela dele`, "send");
}

/** Os exemplos do gerador precisam da voz: explica e leva às configurações. Devolve se já está ligada. */
async function needTts(d) {
  if (ttsOn()) return true;
  const go = await ask({
    title: "Ligar o áudio",
    text: "O áudio dos exemplos usa as vozes do ElevenLabs. Coloque a chave e escolha a voz em Configurações → Áudio das frases.",
    buttons: [
      { label: "Agora não", value: "", cls: "ghost" },
      { label: "Ligar o áudio", value: "go", cls: "primary" },
    ],
  });
  if (go) {
    d.close();
    openSettings("tts");
  }
  return false;
}

/**
 * Envia ao Anki as frases que têm tradução (ou só uma): gera os áudios que faltam e abre o pacote no Anki.
 * Enviar de novo não duplica: cada frase é sempre o mesmo card.
 */
async function sendToAnki(one = null) {
  if (ankiBusy) return;
  const all = one ? [one] : activeList(S.phrases);
  const list = all.filter((p) => p.tr);
  if (!all.length) return pill("Nenhuma frase na lista", "send");
  if (!list.length) return pill("Só vão para o Anki as frases com tradução. Traduza as frases primeiro.", "translate");
  ankiBusy = true;
  try {
    const texts = list.map((p) => p.plain);
    const audio = ttsOn();
    const missing = audio ? (await rf.ttsCached(texts)).filter((x) => !x).length : 0;
    const n = list.length, left = all.length - n;
    const lines = [
      n === 1 ? "1 frase vai virar card: a frase na frente e a tradução atrás." : `${n} frases vão virar cards: a frase na frente e a tradução atrás.`,
      left ? `${left === 1 ? "1 frase sem tradução fica" : `${left} frases sem tradução ficam`} de fora.` : "",
      !audio ? "O áudio das frases está desligado: os cards vão sem áudio." : missing ? `${missing === 1 ? "1 áudio ainda não existe e vai ser gerado" : `${missing} áudios ainda não existem e vão ser gerados`} no ElevenLabs (gasta créditos).` : "",
    ];
    const deck = await askDeck(lines.filter(Boolean).join(" "), audio);
    if (deck === "tts") return openSettings("tts");
    if (!deck) return;
    if (missing) {
      if (ttsProgress) return pill("Espere terminar de baixar os áudios e envie de novo", "speaker");
      ttsProgress = { done: 0, total: 0 };
      renderTts();
      const r = await rf.ttsAll(texts);
      ttsProgress = null;
      if (r?.busy) return pill("Espere terminar de baixar os áudios e envie de novo", "speaker");
      renderTts(true);
      if (r?.error) {
        pill(r.error, "speaker");
        if (r.keyProblem || r.folderProblem) openSettings("tts");
        return;
      }
      if (r?.cancelled) return pill("Envio ao Anki parado", "send");
    }
    ankiDone(await rf.ankiSend(list.map((p) => p.id), audio, deck.name));
  } finally {
    ankiBusy = false;
  }
}

// ---------- Áudio das frases (ElevenLabs) ----------

const ttsOn = () => !!(S.settings.ttsEnabled && S.settings.ttsVoiceId && S.tts?.hasKey);
let ttsProgress = null;
let ttsAllCached = false;
let ttsCheckTimer = null;
let player = null;

function audioType(bytes) {
  const b = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes);
  return b[0] === 0x52 && b[1] === 0x49 && b[2] === 0x46 && b[3] === 0x46 ? "audio/wav" : "audio/mpeg";
}

function stopAudio() {
  if (!player) return;
  const p = player;
  player = null;
  p.audio.pause();
  URL.revokeObjectURL(p.url);
  p.card?.classList.remove("speaking");
  p.onStop?.();
}

async function playBytes(bytes, { card = null, onStop = null } = {}) {
  stopAudio();
  const url = URL.createObjectURL(new Blob([bytes], { type: audioType(bytes) }));
  const audio = new Audio(url);
  const me = { audio, url, card, onStop };
  player = me;
  card?.classList.add("speaking");
  audio.onended = () => player === me && stopAudio();
  try {
    await audio.play();
    return true;
  } catch {
    if (player === me) stopAudio();
    pill("Não deu para tocar o áudio", "speaker");
    return false;
  }
}

async function playPhrase(p, card) {
  if (player?.card === card) return stopAudio();
  const slow = setTimeout(() => pill("Gerando o áudio…", "speaker"), 350);
  card?.classList.add("loading-audio");
  const r = await rf.ttsAudio(p.plain);
  clearTimeout(slow);
  card?.classList.remove("loading-audio");
  if (r?.error) {
    pill(r.error, "speaker");
    if (r.folderProblem) openSettings("tts");
    return;
  }
  await playBytes(r.bytes, { card });
  if (!r.cached) scheduleTtsCheck();
}

function scheduleTtsCheck() {
  clearTimeout(ttsCheckTimer);
  ttsCheckTimer = setTimeout(() => renderTts(true), 250);
}

async function renderTts(check = false) {
  if (!ui.ttsBtn) return;
  const on = ttsOn();
  ui.ttsBtn.hidden = !on;
  ui.ttsProg.hidden = !on || !ttsProgress;
  if (!on) return;
  const busy = !!ttsProgress;
  if (check && !busy) {
    const texts = activeList(S.phrases).map((p) => p.plain);
    const got = texts.length ? await rf.ttsCached(texts) : [];
    ttsAllCached = got.length > 0 && got.every(Boolean);
  }
  ui.ttsBtn.replaceChildren(ic(busy ? "stop" : "speaker", busy ? 16 : 20));
  ui.ttsBtn.classList.toggle("busy", busy);
  ui.ttsBtn.classList.toggle("done", !busy && ttsAllCached);
  ui.ttsProg.textContent = busy && ttsProgress.total ? `${ttsProgress.done}/${ttsProgress.total}` : busy ? "…" : "";
  const voice = S.settings.ttsVoiceName || "escolhida";
  const title = busy
    ? `Baixando áudios: ${ttsProgress.done} de ${ttsProgress.total} (clique para parar)`
    : ttsAllCached
      ? `Todas as frases já têm áudio (voz ${voice}). Para ouvir: botão direito numa frase → Escutar áudio`
      : `Baixar o áudio de todas as frases (voz ${voice})`;
  ui.ttsBtn.title = title;
  ui.ttsBtn.setAttribute("aria-label", title);
}

async function onTtsAll() {
  if (ttsProgress) {
    rf.ttsCancel();
    return;
  }
  const texts = activeList(S.phrases).map((p) => p.plain);
  if (!texts.length) return pill("Nenhuma frase na lista", "speaker");
  ttsProgress = { done: 0, total: 0 };
  renderTts();
  const r = await rf.ttsAll(texts);
  ttsProgress = null;
  if (r?.busy) return;
  if (r?.error) {
    pill(r.made ? `${r.error} (${r.made} ${r.made === 1 ? "áudio baixado" : "áudios baixados"} antes)` : r.error, "speaker");
    if (r.keyProblem || r.folderProblem) openSettings("tts");
  } else if (r.cancelled) pill(`Parado: ${r.made} ${r.made === 1 ? "áudio baixado" : "áudios baixados"}`, "speaker");
  else if (!r.missing) pill("Todas as frases já tinham áudio", "speaker");
  else pill(`Áudio pronto em ${r.made} ${r.made === 1 ? "frase" : "frases"} · botão direito numa frase → Escutar áudio`, "speaker");
  renderTts(true);
}

// ---------- Aba de treino ----------
// As frases da lista que já têm áudio (sem tradução nem explicação). O play do meio toca todas, de
// cima para baixo, cada uma quantas vezes foi pedida; o ▶ de cada frase toca só ela. A frase que
// está tocando fica com o contorno azul e a lista acompanha. Dá para esconder as frases (só os
// áudios) e trocar a voz. Função de teste: a palavra que o áudio está falando fica destacada.

let train = null;

const trainRepeat = (p) => clampRepeat(S.settings.trainRepeats?.[p.id] ?? 1);

/** Toca um áudio da aba de treino; `onEnded` só quando ele chega ao fim (parar não conta). */
function trainPlayBytes(bytes, { onEnded, onHalt }) {
  stopAudio();
  const url = URL.createObjectURL(new Blob([bytes], { type: audioType(bytes) }));
  const audio = new Audio(url);
  const me = { audio, url, card: null, ended: false };
  me.onStop = () => !me.ended && onHalt?.();
  player = me;
  audio.onended = () => {
    if (player !== me) return;
    me.ended = true;
    stopAudio();
    onEnded?.();
  };
  return audio.play().then(
    () => me,
    () => {
      if (player === me) stopAudio();
      return null;
    },
  );
}

function trainDialog() {
  if (train) return;
  const T = { items: [], run: null, token: 0, loading: false, regen: null };
  const d = dialog({
    label: "Treino",
    cls: "train-dialog",
    onClose: () => {
      trainStop(T);
      train = null;
      ui.trainBtn?.classList.remove("on");
    },
  });
  train = T;
  T.d = d;
  ui.trainBtn?.classList.add("on");
  T.voiceBtn = h("button", { class: "train-voice", type: "button", title: "Trocar a voz dos áudios", onclick: () => trainVoice(T) });
  T.hideBtn = h("button", { class: "icon-btn", type: "button", onclick: () => trainSetHidden(T, !S.settings.trainHideText) });
  T.sub = h("p", { class: "train-sub", "aria-live": "polite" });
  T.list = h("div", { class: "train-list", role: "list", "aria-label": "Frases com áudio" });
  T.playBtn = h("button", { class: "train-play", type: "button", onclick: () => (T.run ? trainStop(T) : trainStart(T, 0, false)) });
  T.playLbl = h("span", { class: "train-play-lbl" });
  d.box.append(
    h(
      "div",
      { class: "train-head" },
      ic("listen", 22),
      h("h3", { text: "Treino" }),
      h("span", { class: "spacer" }),
      T.voiceBtn,
      T.hideBtn,
      h("button", { class: "icon-btn", type: "button", title: "Fechar", "aria-label": "Fechar", onclick: () => d.close() }, ic("close", 20)),
    ),
    T.sub,
    T.list,
    h("div", { class: "train-foot" }, T.playBtn, T.playLbl),
  );
  // Espaço toca e para (fora dos botões, que já respondem ao espaço)
  d.box.addEventListener("keydown", (e) => {
    if (e.key === " " && !e.target.closest("button, input")) {
      e.preventDefault();
      T.playBtn.click();
    }
  });
  T.refresh = () => !T.run && !T.regen && trainLoad(T);
  trainHead(T);
  trainLoad(T);
  setTimeout(() => T.playBtn.focus(), 50);
}

function trainHead(T) {
  const hidden = !!S.settings.trainHideText;
  T.hideBtn.replaceChildren(ic(hidden ? "eye" : "eye_off", 20));
  T.hideBtn.classList.toggle("on", hidden);
  const t = hidden ? "Mostrar as frases" : "Esconder as frases (só os áudios)";
  T.hideBtn.title = t;
  T.hideBtn.setAttribute("aria-label", t);
  T.hideBtn.setAttribute("aria-pressed", String(hidden));
  T.voiceBtn.replaceChildren(ic("speaker", 16), h("span", { text: S.settings.ttsVoiceName || "Voz" }), ic("chevron_down", 16));
  T.voiceBtn.hidden = !ttsOn();
  const playing = !!T.run && !T.run.one;
  T.playBtn.replaceChildren(ic(T.run ? "stop" : "play", T.run ? 26 : 30));
  T.playBtn.classList.toggle("on", !!T.run);
  T.playBtn.disabled = !T.items.length || !!T.regen;
  const lbl = T.run ? (playing ? "Parar" : "Parar esta frase") : "Tocar todas";
  T.playLbl.textContent = lbl;
  T.playBtn.title = T.run ? "Parar (espaço)" : "Tocar todas as frases, de cima para baixo (espaço)";
  T.playBtn.setAttribute("aria-label", T.playBtn.title);
}

async function trainLoad(T) {
  const my = ++T.token;
  T.loading = true;
  if (!ttsOn()) {
    T.items = [];
    trainEmpty(T, "O áudio das frases está desligado.", "Ligue em Configurações → Áudio das frases para ouvir as frases aqui.", "Abrir as configurações", () => {
      T.d.close();
      openSettings("tts");
    });
    return trainHead(T);
  }
  const list = activeList(S.phrases);
  const got = list.length ? await rf.ttsCached(list.map((p) => p.plain)) : [];
  if (my !== T.token || T.d.layer.closed) return;
  T.loading = false;
  T.items = list.filter((_, i) => got[i]).map((p) => ({ p, text: p.plain }));
  trainRender(T);
}

function trainEmpty(T, title, text, btnLabel, onclick) {
  T.sub.textContent = "";
  T.list.replaceChildren(
    h(
      "div",
      { class: "train-empty" },
      h("div", { class: "train-empty-ic" }, ic("listen", 30)),
      h("b", { text: title }),
      h("p", { text }),
      btnLabel ? h("button", { class: "btn primary", type: "button", text: btnLabel, onclick }) : null,
    ),
  );
}

function trainRender(T) {
  trainHead(T);
  const n = T.items.length;
  if (!n && !T.regen) {
    const all = activeList(S.phrases).length;
    trainEmpty(
      T,
      "Nenhuma frase com áudio ainda.",
      all ? "Baixe o áudio das frases da lista para treinar aqui." : "Escreva uma frase na tela inicial para começar.",
      all ? "Baixar o áudio das frases" : null,
      async () => {
        T.list.replaceChildren(h("div", { class: "train-empty" }, h("span", { class: "spinner" }), h("p", { text: "Baixando os áudios…" })));
        await onTtsAll();
        if (!T.d.layer.closed) trainLoad(T);
      },
    );
    return;
  }
  T.sub.textContent = T.regen
    ? `Gerando os áudios com a voz ${S.settings.ttsVoiceName || "nova"}: ${T.regen.done} de ${T.regen.total}`
    : `${n} ${n === 1 ? "frase com áudio" : "frases com áudio"} · o ▶ de cada frase toca só ela; o play de baixo toca todas`;
  const hidden = !!S.settings.trainHideText;
  T.list.replaceChildren(
    ...T.items.map((it, i) => {
      const play = h("button", { class: "icon-btn tc-play", type: "button", onclick: () => trainPlayOne(T, i) });
      const rep = h("button", { class: "tc-rep", type: "button", onclick: () => trainRepeatPop(T, i, rep) });
      const text = h("div", { class: "tc-text", lang: "en" });
      it.words = [];
      if (hidden) text.append(h("span", { class: "tc-hidden", text: `Áudio ${i + 1}` }));
      else {
        let at = 0;
        for (const [a, b] of wordSpans(it.text)) {
          if (a > at) text.append(it.text.slice(at, a));
          const w = h("span", { class: "w", text: it.text.slice(a, b) });
          it.words.push(w);
          text.append(w);
          at = b;
        }
        if (at < it.text.length) text.append(it.text.slice(at));
      }
      const el = h("div", { class: "train-card", role: "listitem" }, play, text, rep);
      el.classList.toggle("pending", !!it.pending);
      it.el = el;
      it.playEl = play;
      it.repEl = rep;
      trainCardState(T, i);
      return el;
    }),
  );
}

/** Botões e contorno de uma frase: tocando (azul), repetição de agora, esperando o áudio novo. */
function trainCardState(T, i) {
  const it = T.items[i];
  if (!it?.el) return;
  const on = T.run?.i === i;
  it.el.classList.toggle("playing", on);
  const single = on && T.run.one;
  it.playEl.replaceChildren(ic(single ? "stop" : "play", single ? 16 : 18));
  it.playEl.disabled = !!it.pending;
  const label = single ? "Parar esta frase" : `Tocar só esta frase${trainRepeat(it.p) > 1 ? ` (${trainRepeat(it.p)} vezes)` : ""}`;
  it.playEl.title = label;
  it.playEl.setAttribute("aria-label", label);
  const r = trainRepeat(it.p);
  it.repEl.replaceChildren(ic("repeat", 15), h("span", { text: on && r > 1 ? `${T.run.round}/${r}` : `${r}×` }));
  it.repEl.classList.toggle("set", r > 1);
  it.repEl.title = `Repetir: ${r} ${r === 1 ? "vez" : "vezes"} (clique para mudar)`;
  it.repEl.setAttribute("aria-label", it.repEl.title);
  if (!on) for (const w of it.words || []) w.classList.remove("on");
}

function trainRepeatPop(T, i, anchor) {
  const it = T.items[i];
  const cur = trainRepeat(it.p);
  const grid = h("div", { class: "rep-grid", role: "radiogroup", "aria-label": "Quantas vezes tocar esta frase" });
  for (let n = REPEAT_MIN; n <= REPEAT_MAX; n++) {
    grid.append(
      h("button", {
        type: "button",
        role: "radio",
        "aria-checked": String(n === cur),
        class: n === cur ? "sel" : "",
        text: `${n}×`,
        onclick: async () => {
          closePop();
          const keep = new Set(S.phrases.map((p) => p.id));
          await setSettings({ trainRepeats: withRepeat(S.settings.trainRepeats, it.p.id, n, keep) });
          T.items.forEach((_, k) => trainCardState(T, k));
        },
      }),
    );
  }
  const pop = popover(anchor, h("div", { class: "rep-pop" }, h("div", { class: "rep-title", text: "Repetir esta frase" }), grid));
  pop.querySelector(".sel")?.focus();
}

async function trainSetHidden(T, v) {
  await setSettings({ trainHideText: v });
  trainRender(T);
  pill(v ? "Frases escondidas: só os áudios" : "Frases à mostra", v ? "eye_off" : "eye");
}

function trainStart(T, i, one) {
  trainStop(T);
  if (!T.items[i]) return;
  T.run = { i, round: 1, one, token: ++T.token };
  trainHead(T);
  trainStep(T, T.run.token);
}

function trainPlayOne(T, i) {
  if (T.run?.one && T.run.i === i) return trainStop(T);
  trainStart(T, i, true);
}

function trainStop(T) {
  const was = T.run;
  T.run = null;
  T.token++;
  cancelAnimationFrame(T.raf);
  clearTimeout(T.gap);
  if (player && !player.card && !player.preview) stopAudio();
  if (was && !T.d.layer.closed) {
    T.items.forEach((_, k) => trainCardState(T, k));
    trainHead(T);
  }
}

async function trainStep(T, token) {
  const run = T.run;
  if (!run || run.token !== token) return;
  const it = T.items[run.i];
  T.items.forEach((_, k) => trainCardState(T, k));
  if (run.round === 1 && it.el) it.el.scrollIntoView({ block: "center", behavior: anim() ? "smooth" : "auto" });
  const r = await rf.ttsAudio(it.text);
  if (T.run !== run || run.token !== token) return;
  if (r?.error) {
    pill(r.error, "speaker");
    return trainStop(T);
  }
  const me = await trainPlayBytes(r.bytes, {
    onEnded: () => {
      if (T.run !== run) return;
      cancelAnimationFrame(T.raf);
      for (const w of it.words || []) w.classList.remove("on");
      const next = nextStep(run.i, run.round, T.items.map((x) => trainRepeat(x.p)), run.one);
      if (!next) {
        trainStop(T);
        if (!run.one) pill("Fim do treino", "listen");
        return;
      }
      const gap = next.i === run.i ? GAP_REPEAT_MS : GAP_NEXT_MS;
      run.i = next.i;
      run.round = next.round;
      T.items.forEach((_, k) => trainCardState(T, k));
      T.gap = setTimeout(() => trainStep(T, token), gap);
    },
    // Parou por fora (outro áudio começou): o treino para também
    onHalt: () => T.run === run && trainStop(T),
  });
  if (!me) {
    if (T.run === run) {
      pill("Não deu para tocar o áudio", "speaker");
      trainStop(T);
    }
    return;
  }
  // Função de teste: a palavra que o áudio está falando
  if (S.settings.wordHighlight && it.words?.length) {
    let times = cleanTimes(r.times);
    let last = -2;
    const tick = () => {
      if (T.run !== run || player !== me) return;
      if (!times && me.audio.duration > 0 && Number.isFinite(me.audio.duration)) times = estimateTimes(it.text, me.audio.duration * 1000);
      const k = times ? wordAt(times, me.audio.currentTime * 1000) : -1;
      if (k !== last) {
        it.words[last]?.classList.remove("on");
        it.words[k]?.classList.add("on");
        last = k;
      }
      T.raf = requestAnimationFrame(tick);
    };
    T.raf = requestAnimationFrame(tick);
  }
}

/** Trocar a voz: os áudios das frases do treino são gerados de novo com a voz nova. */
async function trainVoice(T) {
  trainStop(T);
  const before = S.settings.ttsVoiceId;
  const texts = T.items.map((it) => it.text);
  const picked = await voicePicker();
  if (T.d.layer.closed) return;
  trainHead(T);
  if (!picked || S.settings.ttsVoiceId === before || !texts.length) return trainLoad(T);
  if (ttsProgress) {
    pill("Espere terminar de baixar os áudios da lista para trocar a voz aqui", "speaker");
    return trainLoad(T);
  }
  const got = await rf.ttsCached(texts);
  const missing = got.filter((x) => !x).length;
  if (!missing) {
    pill(`Voz trocada: ${S.settings.ttsVoiceName || "nova"} · as frases já tinham áudio com esta voz`, "speaker");
    return trainLoad(T);
  }
  T.items.forEach((it, i) => (it.pending = !got[i]));
  T.regen = { done: 0, total: missing };
  trainRender(T);
  ttsProgress = { done: 0, total: 0 };
  renderTts();
  const r = await rf.ttsAll(texts);
  ttsProgress = null;
  T.regen = null;
  renderTts(true);
  if (r?.error) pill(r.error, "speaker");
  else if (r?.cancelled) pill(`Parado: ${r.made} ${r.made === 1 ? "áudio gerado" : "áudios gerados"} com a voz nova`, "speaker");
  else if (r && !r.busy) pill(`Voz trocada: ${r.made} ${r.made === 1 ? "áudio novo" : "áudios novos"}`, "speaker");
  if (!T.d.layer.closed) trainLoad(T);
}

/** Progresso dos áudios com a voz nova (vem junto com o do alto-falante da lista). */
async function trainTtsProgress(d) {
  const T = train;
  if (!T?.regen || d.done < 0) return;
  T.regen = { done: d.done, total: d.total || T.regen.total };
  const got = await rf.ttsCached(T.items.map((it) => it.text));
  if (!T.regen) return;
  T.items.forEach((it, i) => {
    it.pending = !got[i];
    it.el?.classList.toggle("pending", it.pending);
    if (it.el) trainCardState(T, i);
  });
  T.sub.textContent = `Gerando os áudios com a voz ${S.settings.ttsVoiceName || "nova"}: ${T.regen.done} de ${T.regen.total}`;
}

function enterCard(el) {
  const ht = el.offsetHeight;
  el.animate(
    [
      { opacity: 0, transform: "translateY(-10px) scale(0.98)", height: "0px", minHeight: "0px", paddingTop: "0px", paddingBottom: "0px", marginBottom: "-10px" },
      { opacity: 1, transform: "none", height: `${ht}px`, minHeight: `${ht}px`, marginBottom: "0px" },
    ],
    { duration: 420, easing: "cubic-bezier(0.2, 0.8, 0.2, 1)" },
  );
  el.animate([{ backgroundColor: "var(--blue-tint)" }, { backgroundColor: "var(--bg)" }], { duration: 1200, easing: "ease-out" });
}

function exitCard(el, reason) {
  el.classList.add("exiting");
  el.removeAttribute("tabindex");
  if (!reason) {
    el.remove();
    return;
  }
  const ht = el.offsetHeight;
  el.style.pointerEvents = "none";
  const tint = reason === "learned" ? "var(--teal-tint)" : reason === "deleted" ? "var(--orange-tint)" : "var(--bg)";
  const border = reason === "learned" ? "var(--teal)" : reason === "deleted" ? "var(--orange)" : "var(--line)";
  const a = el.animate(
    [
      { opacity: 1, transform: "none", height: `${ht}px`, minHeight: `${ht}px`, marginBottom: "0px", backgroundColor: "var(--bg)", borderColor: "var(--line)" },
      { opacity: 1, transform: "scale(1.01)", height: `${ht}px`, minHeight: `${ht}px`, marginBottom: "0px", backgroundColor: tint, borderColor: border, offset: 0.3 },
      { opacity: 0, transform: `translateX(${reason === "learned" ? 40 : -40}px) scale(0.96)`, height: "0px", minHeight: "0px", paddingTop: "0px", paddingBottom: "0px", marginBottom: "-10px", backgroundColor: tint, borderColor: border, borderWidth: "0px" },
    ],
    { duration: 520, easing: "cubic-bezier(0.4, 0, 0.2, 1)", fill: "forwards" },
  );
  a.onfinish = () => el.remove();
  setTimeout(() => el.remove(), 900);
}

/**
 * Copia a frase. "chat" (padrão): negrito como **palavra**, que o ChatGPT entende ao colar;
 * "rich": com a formatação para Word, Google Docs e e-mail; "plain": só o texto.
 */
async function copyPhrase(p, card) {
  const rt = RichText.decode(p.content);
  const mode = S.settings.copyMode === "rich" ? "rich" : "chat";
  let data;
  if (mode === "chat" && rt.hasEmphasis()) data = { text: rt.toMarkdown() };
  else data = { text: rt.text, html: rt.toClipboardHTML() };
  await rf.copy(data);
  if (card && anim()) {
    card.classList.remove("flash");
    void card.offsetWidth;
    card.classList.add("flash");
    setTimeout(() => card.classList.remove("flash"), 1200);
  }
  const msg = {
    chat: rt.hasEmphasis() ? "Frase copiada · negrito como **palavra** para o ChatGPT" : "Frase copiada",
    rich: "Frase copiada com a formatação",
  };
  pill(msg[mode], "copy");
}

async function setStatus(p, status) {
  exitReason.set(p.id, status === LEARNED ? "learned" : "deleted");
  const r = await rf.setStatus(p.id, status);
  if (!r) {
    exitReason.delete(p.id);
    return pill("Essa frase não existe mais");
  }
  const i = S.phrases.findIndex((x) => x.id === r.id);
  if (i >= 0) S.phrases[i] = r;
  refreshAll(true);
  pill(status === LEARNED ? "+1 aprendida" : "Frase apagada", status === LEARNED ? "check" : "trash");
}

/** Apaga de uma vez as frases com esses ids (das configurações): elas saem da lista e do total. */
async function deletePhrases(ids, done) {
  for (const id of ids) exitReason.set(id, "deleted");
  const out = await rf.deletePhrases(ids);
  for (const id of ids) if (!out.some((r) => r.id === id)) exitReason.delete(id);
  for (const r of out) {
    const i = S.phrases.findIndex((x) => x.id === r.id);
    if (i >= 0) S.phrases[i] = r;
  }
  refreshAll(true);
  pill(out.length ? done(out.length) : "Nenhuma frase para apagar", "trash");
  return out.length;
}

const phrasesWord = (n) => `${n} ${n === 1 ? "frase" : "frases"}`;

function openDeleteSheet(p) {
  const d = dialog({ label: "Apagar frase" });
  const opt = (cls, iconName, title, sub, status) =>
    h(
      "button",
      { class: `option ${cls}`, type: "button", onclick: () => (d.close(), setStatus(p, status)) },
      h("span", { class: "circ" }, ic(iconName, 22)),
      h("span", {}, h("b", { text: title }), h("span", { class: "sub", text: sub })),
    );
  const learned = opt("learned", "check", "Frase aprendida", "Sai da lista e conta nas aprendidas de hoje", LEARNED);
  d.box.append(
    h("h3", { text: "Apagar frase" }),
    h("div", { class: "quote", html: richHtml(p.content) }),
    h(
      "div",
      { class: "options" },
      learned,
      opt("typo", "trash", "Apagar", "Foi engano ou erro de digitação: sai da lista e do total", DELETED),
    ),
    h("div", { class: "actions-row" }, h("button", { class: "btn ghost", type: "button", text: "Cancelar", onclick: () => d.close() })),
  );
  learned.focus();
}

function showInfo(p) {
  const d = dialog({ label: "Informações" });
  const when = new Date(p.created);
  d.box.append(
    h("h3", { text: "Informações" }),
    h("div", { class: "quote", html: richHtml(p.content) }),
    h(
      "dl",
      { class: "info-grid" },
      h("dt", { text: "Adicionada em" }),
      h("dd", { text: `${two(when.getDate())}/${two(when.getMonth() + 1)}/${when.getFullYear()} (${weekdayOf(p.created)})` }),
      h("dt", { text: "Horário" }),
      h("dd", { text: clock(p.created) }),
    ),
    h("div", { class: "actions-row" }, h("button", { class: "btn primary", type: "button", text: "Fechar", onclick: () => d.close() })),
  );
  d.box.querySelector(".btn").focus();
}

function refreshAll(animate) {
  refreshCounters();
  renderList(animate);
  renderTranslate();
  if (ttsOn()) scheduleTtsCheck();
}

// ---------- Topo: sincronização, lado a lado, por cima ----------

function renderSyncButton() {
  const on = !!(S.sync.url && S.sync.code);
  const st = S.sync.status?.state || "idle";
  const btn = ui.syncBtn;
  btn.replaceChildren(ic(on ? "cloud_sync" : "cloud_off", 22), h("span", { class: `dot ${on && st === "ok" ? "ok" : on && st === "error" ? "err" : ""}` }));
  btn.classList.toggle("spin", on && st === "syncing");
  let title = "Sincronização desligada: clique para configurar";
  if (on) {
    if (st === "syncing") title = "Sincronizando…";
    else if (st === "error") title = `Erro ao sincronizar: ${S.sync.lastError || S.sync.status?.message || ""}`;
    else if (S.sync.lastSyncAt) title = `Sincronizado às ${clock(S.sync.lastSyncAt)} · clique para sincronizar agora`;
    else title = "Sincronizar agora";
  }
  btn.title = title;
  btn.setAttribute("aria-label", title);
  settingsUI?.renderSync?.();
}

async function onSyncButton() {
  if (!(S.sync.url && S.sync.code)) return openSettings("sync");
  const r = await rf.syncNow();
  if (r?.error) pill(r.error);
  else if (r && !r.skipped) pill(r.received ? `Sincronizado · ${r.received} ${r.received === 1 ? "mudança recebida" : "mudanças recebidas"}` : "Tudo sincronizado", "cloud");
}

async function onSplit() {
  const on = await rf.snapWindow();
  ui.splitBtn.classList.toggle("on", !!on);
  pill(on ? "Janela na metade da tela: abra o outro programa ao lado" : "Janela de volta ao tamanho anterior", "split");
}

async function onPinToggle() {
  const v = !S.settings.alwaysOnTop;
  await setSettings({ alwaysOnTop: v });
  pill(v ? "A janela fica por cima das outras" : "A janela volta ao normal", "pin");
}

function renderPin() {
  ui.pinBtn.classList.toggle("on", !!S.settings.alwaysOnTop);
  ui.pinBtn.setAttribute("aria-pressed", String(!!S.settings.alwaysOnTop));
}

function renderStatsHidden() {
  ui.stats.hidden = !!S.settings.statsHidden;
  ui.statsBar.hidden = !S.settings.statsHidden;
}

async function setStatsHidden(v) {
  await setSettings({ statsHidden: v });
  renderStatsHidden();
  (v ? ui.statsBar : ui.stats).focus({ preventScroll: true });
}

async function setSettings(patch) {
  const r = await rf.setSettings(patch);
  if (r?.settings) S.settings = r.settings;
  applyAnimClass();
  renderPin();
  if (ui.aiSwitch) ui.aiSwitch.input.checked = !!S.settings.aiEnabled;
  if ("dailyGoal" in patch) refreshCounters();
  if ("ttsEnabled" in patch) renderTts(true);
  if ("examplesEnabled" in patch) renderTranslate();
  if ("translateEnabled" in patch || "translateAuto" in patch || "exprEnabled" in patch || "ctxEnabled" in patch || "defineEnabled" in patch || "partsEnabled" in patch) {
    renderTranslate();
    renderList(false);
  }
  applyCtxClass();
  return r;
}

// ---------- Atualização ----------

function showUpdate(r) {
  if (!r?.available) return;
  S.update = r;
  const close = iconBtn("close", "Dispensar", () => removeAnimated(banner));
  const banner = h(
    "div",
    { class: "update-banner" },
    ic("download", 22),
    h("div", { class: "t" }, h("b", { text: `Versão nova: ${r.version}` }), "Baixe e instale por cima: suas frases continuam aqui."),
    h("button", { class: "btn primary small", type: "button", text: "Baixar", onclick: () => rf.openExternal(r.url) }),
    close,
  );
  ui.updateSlot.replaceChildren(banner);
}

// =====================================================================
// Revisão com IA
// =====================================================================

function openReview(content) {
  const original = content.text;
  const json = content.encode();
  let state = "loading";
  let changes = [];
  let checked = [];
  let fixes = [];
  let errText = "";
  let keyProblem = false;
  let autoTimer = null;

  const offline = fixOffline();
  const title = offline ? "Correção sem internet" : "Revisão com IA";
  const d = dialog({ label: title, cls: "review", onClose: () => clearTimeout(autoTimer) });
  const origCard = h("div", { class: "r-card orig" });
  const middle = h("div");
  const btnAccept = h("button", { class: "btn primary", type: "button" });
  const btnKeep = h("button", { class: "btn secondary", type: "button" });
  const btnEdit = h("button", { class: "btn ghost", type: "button", text: "Editar" });
  d.box.append(
    h("div", { class: "review-head" }, ic("sparkle", 22), h("h3", { text: title }), h("span", { class: "tag", text: "Inglês" })),
    h("div", { class: "r-label" }, "Sua frase"),
    origCard,
    middle,
    h("div", { class: "note" }, ic("info", 18), offline
      ? "Corrige palavras, espaços, pontuação e gramática no próprio computador, sem gastar nada. Desmarque o que não quiser mudar: a formatação fica como está."
      : "A IA só corrige erros de digitação em inglês. Ela não muda o sentido, as gírias nem a sua formatação (cores, negrito, itálico…)."),
    h("div", { class: "actions-row" }, btnEdit, btnKeep, btnAccept),
  );

  const finish = (j, fixed) => {
    d.close();
    savePhrase(j, fixed);
  };
  btnEdit.onclick = () => {
    d.close();
    setOpen(true, true);
  };
  btnKeep.onclick = () => finish(json, false);
  btnAccept.onclick = () => {
    if (state === "error") {
      if (keyProblem) {
        d.close();
        openSettings("ai", true);
      } else run();
      return;
    }
    if (state === "none") return finish(json, false);
    const sel = changes.filter((_, i) => checked[i]);
    if (!sel.length) return finish(json, false);
    const { rich } = wd.apply(content, sel);
    finish(rich.encode(), true);
  };

  function selectedApplied() {
    const sel = changes.filter((_, i) => checked[i]);
    return wd.apply(content, sel);
  }

  function render() {
    middle.replaceChildren();
    btnAccept.disabled = state === "loading";
    if (state === "loading") {
      origCard.innerHTML = content.toHTML();
      middle.append(
        h(
          "div",
          { class: "r-loading shimmer" },
          h("span", { class: "spinner" }),
          h("div", {}, h("b", { text: offline ? "Revisando…" : "Revisando com IA…" }), h("span", { text: offline ? "Procurando erros de palavras, pontuação e gramática" : "Procurando erros de digitação em inglês" })),
        ),
      );
      btnAccept.textContent = "Aceitar e salvar";
      btnKeep.textContent = "Salvar sem revisar";
    } else if (state === "error") {
      origCard.innerHTML = content.toHTML();
      const box = h("div", { class: "r-error" }, h("b", { text: keyProblem ? "Problema com a chave da API" : "Não deu para revisar" }), errText);
      middle.append(box);
      replay(box, "shake");
      btnAccept.textContent = keyProblem ? "Abrir configurações" : "Tentar de novo";
      btnKeep.textContent = "Salvar sem revisar";
    } else if (state === "none") {
      origCard.innerHTML = content.toHTML();
      middle.append(
        h("div", { class: "r-arrow enter" }, ic("arrow_down", 22)),
        h("div", { class: "r-label teal enter", style: "--i:1" }, ic("check", 16), "Nenhum erro encontrado · salvando…"),
        h("div", { class: "r-card suggest enter", style: "--i:1", html: content.toHTML() }),
      );
      btnAccept.textContent = "Salvar";
      btnKeep.textContent = "Manter original";
    } else {
      const marks = changes.filter((c, i) => checked[i] && c.end > c.start).map((c) => [c.start, c.end]);
      origCard.innerHTML = htmlWithMarks(content, marks, "wrong");
      const { rich, ranges } = selectedApplied();
      const list = h("div", { class: "changes" });
      changes.forEach((c, i) => {
        const { from, to } = wd.shown(c, original);
        const row = h(
          "div",
          {
            class: `change ${checked[i] ? "" : "off"}`,
            role: "checkbox",
            tabindex: "0",
            "aria-checked": String(checked[i]),
            style: `animation-delay:${80 + i * 40}ms`,
            "aria-label": `Trocar ${from || "espaço"} por ${to || "nada"}, ${c.kind}`,
          },
          checkMark(checked[i]),
          h("span", { class: "txt" }, h("span", { class: "from", text: from || "(espaço)" }), "  →  ", h("span", { class: "to", text: to || "(removida)" })),
          h("span", { class: "kind", text: c.kind }),
        );
        const flip = () => {
          checked[i] = !checked[i];
          render();
          middle.querySelectorAll(".change")[i]?.focus();
        };
        row.addEventListener("click", flip);
        row.addEventListener("keydown", (e) => {
          if (e.key === " " || e.key === "Enter") {
            e.preventDefault();
            flip();
          }
        });
        list.append(row);
      });
      const first = !middle._shown;
      middle._shown = true;
      middle.append(
        h("div", { class: first ? "r-arrow enter" : "r-arrow" }, ic("arrow_down", 22)),
        h("div", { class: `r-label blue ${first ? "enter" : ""}`, style: "--i:1" }, ic("sparkle", 16), "Sugestão corrigida"),
        h("div", { class: `r-card suggest ${first ? "enter" : ""}`, style: "--i:1", html: htmlWithMarks(rich, ranges, "fixed") }),
        h("div", { class: `changes-title ${first ? "enter" : ""}`, style: "--i:2", text: changes.length === 1 ? "1 correção" : `${changes.length} correções` }),
        list,
      );
      if (!first) list.querySelectorAll(".change").forEach((r) => (r.style.animation = "none"));
      const n = checked.filter(Boolean).length;
      btnAccept.textContent = n === 0 ? "Salvar sem correções" : n === changes.length ? "Aceitar e salvar" : `Aceitar ${n} e salvar`;
      btnKeep.textContent = "Manter original";
    }
  }

  async function run() {
    state = "loading";
    render();
    const r = await rf.review(original, offline);
    if (d.layer.closed) return;
    if (r?.error) {
      state = "error";
      errText = r.error;
      keyProblem = !!r.keyProblem;
    } else {
      fixes = r.fixes || [];
      changes = wd.diff(original, r.corrected).map((c) => ({ ...c, kind: wd.kindOf(c, original, fixes) }));
      checked = changes.map(() => true);
      state = changes.length ? "result" : "none";
      if (state === "none") autoTimer = setTimeout(() => !d.layer.closed && finish(json, false), 1100);
    }
    render();
    btnAccept.focus({ preventScroll: true });
  }
  run();
}

// =====================================================================
// Configurações
// =====================================================================

let settingsUI = null;

/** Os temas: o valor guardado, o nome e a explicação. */
const THEMES = [
  ["light", "Claro", "Fundo branco"],
  ["amoled", "Preto AMOLED", "Fundo preto de verdade: poupa bateria em tela AMOLED"],
  ["auto", "Automático", "Segue o sistema: claro de dia, Preto AMOLED no modo escuro"],
];

function openSettings(focusKey = null, openKey = false) {
  if (settingsUI) {
    settingsUI.scrollTo(focusKey);
    if (openKey) apiKeyDialog();
    return;
  }
  closeMenu();
  closePop();
  const scrim = h("div", { class: "drawer-scrim" });
  const body = h("div", { class: "drawer-body" });
  // "Auxílio de aprendizado": uma página dentro das configurações, com o próprio "Voltar"
  const learnBody = h("div", { class: "drawer-body learn", hidden: true });
  const heading = h("h2", { text: "Configurações" });
  const back = () => (learnBody.hidden ? close() : showLearn(false));
  function showLearn(on) {
    learnBody.hidden = !on;
    body.hidden = on;
    heading.textContent = on ? "Auxílio de aprendizado" : "Configurações";
    drawer.setAttribute("aria-label", heading.textContent);
    if (on) learnBody.scrollTop = 0;
    else renderGptRows();
  }
  const drawer = h(
    "aside",
    { class: "drawer", role: "dialog", "aria-modal": "true", "aria-label": "Configurações" },
    h("div", { class: "drawer-head" }, iconBtn("back", "Voltar", () => back()), heading),
    body,
    learnBody,
  );
  layersEl.append(scrim, drawer);
  scrim.addEventListener("mousedown", () => close());
  const layer = pushLayer({ kind: "settings", close: () => back() });
  const sections = {};
  let n = 0;
  const section = (key, title, ...content) => {
    const el = h("section", { class: "s-section", style: `animation-delay:${Math.min(n++, 8) * 35}ms` }, h("h3", { text: title }), ...content);
    sections[key] = el;
    body.append(el);
    return el;
  };
  const row = (iconName, iconCls, title, sub, right, opts = {}) => {
    const t = h("div", { class: "t" }, h("b", { text: title }), sub != null ? h("span", { text: sub }) : null);
    const r = h("div", { class: `s-row ${opts.onclick ? "click" : ""}`, onclick: opts.onclick || null }, iconName ? h("span", { class: `ico ${iconCls}` }, ic(iconName, 20)) : null, t, right);
    r.sub = t.querySelector("span");
    return r;
  };

  // Meta diária
  const goalN = h("span", { class: "n", text: String(S.settings.dailyGoal || 10) });
  let goalTimer = null;
  const setGoal = (v) => {
    v = Math.max(1, Math.min(100, v));
    goalN.textContent = String(v);
    replay(goalN, "bump");
    clearTimeout(goalTimer);
    goalTimer = setTimeout(() => setSettings({ dailyGoal: v }), 350);
  };
  const stepper = h(
    "div",
    { class: "stepper" },
    h("button", { type: "button", "aria-label": "Diminuir meta", text: "−", onclick: () => setGoal(+goalN.textContent - 1) }),
    goalN,
    h("button", { type: "button", "aria-label": "Aumentar meta", text: "+", onclick: () => setGoal(+goalN.textContent + 1) }),
  );
  section(
    "goal",
    "Meta diária",
    h("div", { class: "s-card" }, row("target", "teal", "Frases aprendidas por dia", null, stepper)),
    h("p", { class: "s-note", text: "Padrão: 10. Os contadores de hoje zeram à meia-noite." }),
  );

  // Contadores: hoje e todos os tempos, com "zerar"
  const dayRow = row("refresh", "teal", "Hoje", "", null);
  const allRow = row("layers", "gray", "Todos os tempos", "", null);
  const resetBtn = (which) => {
    const b = h("button", { class: "btn secondary small", type: "button", text: "Zerar" });
    b.onclick = async () => {
      const all = which === "all";
      const v = await ask({
        title: all ? "Zerar a contagem de todos os tempos?" : "Zerar a contagem de hoje?",
        text: all
          ? "Os contadores de todos os tempos e os de hoje voltam a zero a partir de agora. As frases da lista não são apagadas."
          : "Total, aprendidas e taxa de hoje voltam a zero a partir de agora. As frases da lista não são apagadas.",
        buttons: [
          { label: "Cancelar", value: false, cls: "ghost" },
          { label: "Zerar", value: true, cls: "danger" },
        ],
      });
      if (!v) return;
      S.settings = await rf.resetCounters(which);
      refreshCounters();
      renderCounts();
      pill(all ? "Contagem de todos os tempos zerada" : "Contagem de hoje zerada", "refresh");
    };
    return b;
  };
  dayRow.append(resetBtn("day"));
  allRow.append(resetBtn("all"));
  const renderCounts = () => {
    const c = counters(S.phrases, S.settings.dailyGoal || 10, new Date(), resets());
    const a = allTime(S.phrases, resets());
    const words = (t, l) => `${t} ${t === 1 ? "frase" : "frases"} · ${l} ${l === 1 ? "aprendida" : "aprendidas"}`;
    dayRow.sub.textContent = words(c.total, c.learned);
    allRow.sub.textContent = words(a.total, a.learned) + (a.since ? ` · desde ${new Date(a.since).toLocaleDateString("pt-BR")} às ${clock(a.since)}` : "");
  };
  renderCounts();
  section(
    "counters",
    "Contadores",
    h("div", { class: "s-card" }, dayRow, allRow),
    h("p", { class: "s-note", text: "Zerar não apaga frases: os contadores só passam a contar de novo a partir de agora. Com a sincronização ligada, o celular também zera." }),
  );

  // Apagar frases: as de um dia escolhido ou todas
  const delDayBtn = h("button", { class: "btn secondary small", type: "button", text: "Escolher dia" });
  const delAllBtn = h("button", { class: "btn secondary small", type: "button", text: "Apagar todas" });
  const delDayRow = row("trash", "orange", "Frases de um dia", "", delDayBtn);
  const delAllRow = row("layers", "gray", "Frases de todos os dias", "", delAllBtn);
  const renderDelete = () => {
    const days = dayGroups(S.phrases);
    const n = days.reduce((k, d) => k + d.ids.length, 0);
    delDayRow.sub.textContent = n ? `Escolha o dia · ${days.length === 1 ? "1 dia" : `${days.length} dias`} com frases na lista` : "Nenhuma frase na lista";
    delAllRow.sub.textContent = n ? `${phrasesWord(n)} na lista` : "Nenhuma frase na lista";
    delDayBtn.disabled = delAllBtn.disabled = !n;
  };
  const afterDelete = () => {
    renderDelete();
    renderCounts();
  };
  const confirmDelete = async (ids, title, what) => {
    const v = await ask({
      title,
      text: `${what} ${ids.length === 1 ? "sai" : "saem"} da lista e do total. As frases já marcadas como aprendidas continuam contando.${S.sync.url && S.sync.code ? " Com a sincronização ligada, somem no celular também." : ""}`,
      buttons: [
        { label: "Cancelar", value: false, cls: "ghost" },
        { label: "Apagar", value: true, cls: "danger" },
      ],
    });
    return !!v;
  };
  delDayBtn.onclick = () => {
    const days = dayGroups(S.phrases);
    if (!days.length) return renderDelete();
    const d = dialog({ label: "Apagar as frases de um dia" });
    const pick = async (day) => {
      d.close();
      // "de hoje", "de ontem", "de sexta-feira, 11 de dezembro"
      const of = `de ${day.label.charAt(0).toLowerCase()}${day.label.slice(1)}`;
      if (!(await confirmDelete(day.ids, `Apagar ${day.ids.length === 1 ? "a frase" : `as ${day.ids.length} frases`} ${of}?`, day.ids.length === 1 ? "A frase" : "Elas"))) return;
      await deletePhrases(day.ids, (k) => `${phrasesWord(k)} ${of} ${k === 1 ? "apagada" : "apagadas"}`);
      afterDelete();
    };
    d.box.append(
      h("h3", { text: "Apagar as frases de um dia" }),
      h("p", { text: "Escolha o dia. Só as frases da lista adicionadas nesse dia são apagadas." }),
      h(
        "div",
        { class: "day-list" },
        days.map((day) =>
          h("button", { class: "day-opt", type: "button", onclick: () => pick(day) }, h("b", { text: day.label }), h("span", { text: phrasesWord(day.ids.length) })),
        ),
      ),
      h("div", { class: "actions-row" }, h("button", { class: "btn ghost", type: "button", text: "Cancelar", onclick: () => d.close() })),
    );
    d.box.querySelector(".day-opt")?.focus();
  };
  delAllBtn.onclick = async () => {
    const ids = activeList(S.phrases).map((p) => p.id);
    if (!ids.length) return renderDelete();
    if (!(await confirmDelete(ids, ids.length === 1 ? "Apagar a frase da lista?" : `Apagar todas as ${ids.length} frases da lista?`, ids.length === 1 ? "A frase" : "Todas"))) return;
    await deletePhrases(ids, (k) => (k === 1 ? "1 frase apagada" : `${k} frases apagadas`));
    afterDelete();
  };
  renderDelete();
  section(
    "delete",
    "Apagar frases",
    h("div", { class: "s-card" }, delDayRow, delAllRow),
    h("p", { class: "s-note", text: "Apaga as frases da lista: elas saem da lista e do total, como “Apagar” numa frase. As já marcadas como aprendidas não são apagadas e continuam contando." }),
  );

  // Sincronização (o endereço do servidor do app já vem preenchido)
  const defaultUrl = S.sync.defaultUrl;
  const urlIn = h("input", { class: "input", type: "url", placeholder: defaultUrl, spellcheck: "false", value: S.sync.url || defaultUrl });
  const useDefault = h("button", { class: "link-btn", type: "button", text: "Usar o padrão" });
  const urlNote = h("p", { class: "s-note", style: "margin:2px 0 0" }, "Já vem com o servidor do app. Só troque se tiver outro; vazio volta ao padrão. ", useDefault);
  const syncDefaultBtn = () => (useDefault.hidden = urlIn.value.trim().replace(/\/+$/, "") === defaultUrl || !urlIn.value.trim());
  useDefault.onclick = () => {
    urlIn.value = defaultUrl;
    syncDefaultBtn();
    replay(urlIn, "pop-anim");
  };
  urlIn.addEventListener("input", syncDefaultBtn);
  syncDefaultBtn();
  const codeIn = h("input", { class: "input mono", placeholder: "XXXX-XXXX-XXXX-XXXX-XXXX", spellcheck: "false", autocomplete: "off", value: S.sync.code || "" });
  const genBtn = h("button", { class: "btn secondary small", type: "button", text: "Gerar" });
  const copyCode = iconBtn("copy", "Copiar código", async () => {
    if (!codeIn.value.trim()) return pill("Gere ou cole um código primeiro");
    await rf.copy({ text: codeIn.value.trim() });
    pill("Código copiado", "copy");
  });
  genBtn.onclick = async () => {
    if (codeIn.value.trim()) {
      const v = await ask({
        title: "Gerar um código novo?",
        text: "Um código novo começa uma sincronização separada: o celular só vai ver estas frases se usar o mesmo código. As frases daqui não se perdem.",
        buttons: [
          { label: "Cancelar", value: false, cls: "ghost" },
          { label: "Gerar novo", value: true, cls: "primary" },
        ],
      });
      if (!v) return;
    }
    codeIn.value = await rf.newSyncCode();
    replay(codeIn, "pop-anim");
  };
  const saveSync = h("button", { class: "btn primary small", type: "button" }, ic("cloud_sync", 18), "Salvar e sincronizar");
  const nowBtn = h("button", { class: "btn secondary small", type: "button", text: "Sincronizar agora" });
  const offBtn = h("button", { class: "btn ghost small", type: "button", text: "Desligar" });
  const status = h("div", { class: "sync-status" });
  saveSync.onclick = async () => {
    saveSync.disabled = true;
    const r = await rf.configureSync(urlIn.value, codeIn.value);
    saveSync.disabled = false;
    await reloadSyncState();
    if (r.ok) pill(r.off ? "Sincronização desligada" : "Sincronização ligada", "cloud");
    else {
      pill(r.error || "Não deu para sincronizar");
      replay(r.saved ? status : urlIn.value.trim() ? codeIn : urlIn, "shake");
    }
  };
  nowBtn.onclick = () => onSyncButton();
  offBtn.onclick = async () => {
    const v = await ask({
      title: "Desligar a sincronização?",
      text: "As frases continuam neste computador. Para voltar, cole o mesmo endereço e código.",
      buttons: [
        { label: "Cancelar", value: false, cls: "ghost" },
        { label: "Desligar", value: true, cls: "primary" },
      ],
    });
    if (!v) return;
    codeIn.value = "";
    await rf.configureSync("", "");
    await reloadSyncState();
    pill("Sincronização desligada", "cloud_off");
  };
  const renderSync = () => {
    const on = !!(S.sync.url && S.sync.code);
    const st = S.sync.status?.state || "idle";
    nowBtn.hidden = !on;
    offBtn.hidden = !on;
    let cls = "", iconName = "cloud_off", text = "Desligada. Gere um código (ou cole o do celular) e toque em “Salvar e sincronizar”.";
    if (on) {
      if (st === "syncing") [cls, iconName, text] = ["busy", "refresh", "Sincronizando…"];
      else if (st === "error" || S.sync.lastError) [cls, iconName, text] = ["err", "cloud_off", S.sync.lastError || S.sync.status?.message || "Erro ao sincronizar"];
      else if (S.sync.lastSyncAt) [cls, iconName, text] = ["ok", "check", `Sincronizado às ${clock(S.sync.lastSyncAt)}${S.sync.status?.message ? ` · ${S.sync.status.message}` : ""}`];
      else [cls, iconName, text] = ["", "cloud", "Ligada"];
    }
    status.className = `sync-status ${cls}`;
    status.replaceChildren(ic(iconName, 18), h("span", { text }));
  };
  section(
    "sync",
    "Sincronização",
    h(
      "div",
      { class: "s-card" },
      row("cloud_sync", "", "Celular e computador juntos", "Frases, contadores e meta ficam iguais nos dois, pelo servidor no Cloudflare. Desligada, tudo continua funcionando só aqui.", null),
      h("div", { class: "field" }, h("label", { text: "Endereço do servidor" }), urlIn, urlNote),
      h(
        "div",
        { class: "field" },
        h("label", { text: "Código de sincronização" }),
        h("div", { class: "inline" }, codeIn, genBtn, copyCode),
        h("p", { class: "s-note", style: "margin:2px 0 0", text: "Use o mesmo código no celular. Quem tem o código vê as suas frases: guarde como uma senha." }),
      ),
      h("div", { class: "sync-btns" }, saveSync, nowBtn, offBtn, h("span", { style: "flex:1" }), h("button", { class: "btn ghost small", type: "button", text: "Ajuda", onclick: () => rf.openExternal("https://github.com/limuddvarim-byte/Frases#sincronizar-celular-e-computador-cloudflare") })),
      status,
    ),
  );
  renderSync();

  // Segurança
  const lockSwitch = toggle(S.lock.enabled, async (v) => {
    if (v) {
      lockSwitch.input.checked = false;
      const ok = await pinSetupDialog();
      if (ok) {
        S.lock = { enabled: true, hasPin: true };
        lockSwitch.input.checked = true;
        pill("Bloqueio ativado", "lock");
      }
    } else {
      await rf.disablePin();
      S.lock = { enabled: false, hasPin: false };
      pill("Bloqueio desativado");
    }
    renderLockRows();
  }, "Bloquear o app");
  const changePin = row("key", "gray", "Alterar PIN", null, ic("chevron_right", 20), {
    onclick: async () => {
      if (await pinSetupDialog()) pill("PIN alterado", "check");
    },
  });
  const lockNowRow = row("lock", "gray", "Bloquear agora", `Atalho: ${MOD()}+L`, ic("chevron_right", 20), { onclick: () => (close(), rf.lockNow()) });
  const afterSeg = h("div", { class: "segment", role: "radiogroup", "aria-label": "Bloquear depois de" });
  const afterOpts = [[0, "Imediatamente"], [60000, "1 min"], [300000, "5 min"], [900000, "15 min"]];
  const renderAfter = () => {
    afterSeg.replaceChildren(
      ...afterOpts.map(([ms, label]) =>
        h("button", {
          type: "button",
          role: "radio",
          "aria-checked": String((S.settings.lockAfterMs || 0) === ms),
          class: (S.settings.lockAfterMs || 0) === ms ? "sel" : "",
          text: label,
          onclick: async () => {
            await setSettings({ lockAfterMs: ms });
            renderAfter();
          },
        }),
      ),
    );
  };
  renderAfter();
  const afterRow = h("div", { class: "field" }, h("label", { text: "Bloquear depois de minimizar ou sair da janela por" }), afterSeg);
  const renderLockRows = () => {
    for (const r of [changePin, lockNowRow, afterRow]) r.classList.toggle("disabled", !S.lock.enabled);
  };
  renderLockRows();
  section(
    "lock",
    "Segurança",
    h("div", { class: "s-card" }, row("lock", "", "Bloquear o app", "Pede um PIN de 4 números ao abrir", lockSwitch), changePin, lockNowRow, afterRow),
  );

  // ChatGPT (API da OpenAI): revisão, tradução e meaning
  const keyRow = row("key", "gray", "Chave da API da OpenAI", S.hasApiKey ? "Configurada" : "Não configurada", ic("chevron_right", 20), {
    onclick: async () => {
      await apiKeyDialog();
      renderGptRows();
    },
  });
  // Um corretor só: no próprio computador, o ChatGPT ou nenhum
  const fixer = () => (!S.settings.aiEnabled ? "off" : fixOffline() ? "offline" : "ai");
  const FIXERS = [
    ["offline", "Sem internet", "Palavras, espaços, pontuação e gramática, no próprio computador e sem gastar nada"],
    ["ai", "IA (ChatGPT)", "O ChatGPT entende o contexto e corrige os erros de digitação (gasta tokens)"],
    ["off", "Desligado", "As frases são salvas como você escreveu"],
  ];
  const fixSel = h("select", { class: "input fixer", "aria-label": "Corretor" }, ...FIXERS.map(([v, name]) => h("option", { value: v, text: name })));
  const fixRow = row("sparkle", "", "Corretor", "", fixSel);
  fixSel.onchange = async () => {
    const v = fixSel.value;
    // Sem a chave não há IA: se a pessoa desistir de colocar, fica como estava
    if (v === "ai" && !S.hasApiKey && !(await apiKeyDialog())) return renderGptRows();
    await setSettings(v === "off" ? { aiEnabled: false } : { aiEnabled: true, offlineFix: v === "offline" });
    renderGptRows();
  };
  const trSw = toggle(trOn(), async (v) => {
    trSw.input.checked = false;
    if (v && !S.hasApiKey && !(await apiKeyDialog())) return renderGptRows();
    await setSettings({ translateEnabled: v });
    renderGptRows();
    pill(trOn() ? "Tradução linha a linha ligada: o botão fica ao lado da contagem de frases" : "Tradução linha a linha desligada", "translate");
  }, "Tradução linha a linha");
  const autoSw = toggle(trAuto(), async (v) => {
    autoSw.input.checked = false;
    if (v && !S.hasApiKey && !(await apiKeyDialog())) return renderGptRows();
    const hadEn = EN_KINDS[enOn()];
    await setSettings({ translateAuto: v });
    renderGptRows();
    pill(trAuto() && hadEn ? `Tradução automática ligada · ${hadEn.the} foi desligada` : trAuto() ? "Tradução automática ligada: toda frase nova já vem com a tradução linha a linha" : "Tradução automática desligada", "translate");
  }, "Tradução linha a linha automática");
  const defSw = toggle(defOn(), async (v) => {
    defSw.input.checked = false;
    if (v && !S.hasApiKey && !(await apiKeyDialog())) return renderGptRows();
    await setEnKind("def", v);
  }, "Definição em inglês");
  const partsSw = toggle(partsOn(), async (v) => {
    partsSw.input.checked = false;
    if (v && !S.hasApiKey && !(await apiKeyDialog())) return renderGptRows();
    await setEnKind("parts", v);
  }, "Explicar estrutura em partes (Inglês)");
  /** Só um de cada vez: a definição, a estrutura em partes ou a tradução automática. */
  async function setEnKind(kind, v) {
    const off = trAuto() ? "a tradução automática" : enOn() && enOn() !== kind ? EN_KINDS[enOn()].the : "";
    await setSettings({ [kind === "parts" ? "partsEnabled" : "defineEnabled"]: v });
    renderGptRows();
    const name = EN_KINDS[kind].name;
    pill(!v ? `${name} desligada` : off ? `${name} ligada · ${off} foi desligada` : `${name} ligada: as frases novas vêm explicadas em inglês`, "book");
  }
  // Identificador de expressões e Selecionador de contexto: só um dos dois ligado
  const exprSw = toggle(exprOn(), async (v) => {
    exprSw.input.checked = false;
    if (v && !S.hasApiKey && !(await apiKeyDialog())) return renderGptRows();
    const hadCtx = !!S.settings.ctxEnabled;
    await setSettings({ exprEnabled: v });
    renderGptRows();
    pill(
      !v ? "Identificador de expressões desligado"
        : hadCtx ? "Identificador de expressões ligado · o Selecionador de contexto foi desligado"
          : "Identificador de expressões ligado: as expressões ficam sublinhadas na frase e na tradução",
      "book",
    );
  }, "Identificador de expressões");
  const ctxSw = toggle(ctxOn(), async (v) => {
    ctxSw.input.checked = false;
    if (v && !S.hasApiKey && !(await apiKeyDialog())) return renderGptRows();
    const hadExpr = !!S.settings.exprEnabled;
    await setSettings({ ctxEnabled: v });
    renderGptRows();
    pill(
      !v ? "Selecionador de contexto desligado"
        : hadExpr ? "Selecionador de contexto ligado · o Identificador de expressões foi desligado"
          : "Selecionador de contexto ligado: selecione parte de uma frase",
      "highlighter",
    );
  }, "Selecionador de contexto");
  const langField = (key, label) => {
    const seg = h("div", { class: "segment", role: "radiogroup", "aria-label": label });
    const render = () =>
      seg.replaceChildren(
        ...[["pt", "Português (Brasil)"], ["en", "Inglês"]].map(([v, t]) => {
          const on = (S.settings[key] === "en" ? "en" : "pt") === v;
          return h("button", {
            type: "button",
            role: "radio",
            "aria-checked": String(on),
            class: on ? "sel" : "",
            text: t,
            onclick: async () => {
              await setSettings({ [key]: v });
              render();
            },
          });
        }),
      );
    render();
    const f = h("div", { class: "field" }, h("label", { text: label }), seg);
    f.render = render;
    return f;
  };
  const ctxLang = langField("ctxLang", "Explicações do Selecionador em");
  // Nível de inglês: as traduções e as explicações do ChatGPT seguem o nível
  const levelSeg = h("div", { class: "segment", role: "radiogroup", "aria-label": "Nível de inglês" });
  const levelHint = h("p", { class: "level-hint" });
  const renderLevel = () => {
    const cur = LEVELS.some(([v]) => v === S.settings.level) ? S.settings.level : "A1";
    levelHint.textContent = LEVELS.find(([v]) => v === cur)[1];
    levelSeg.replaceChildren(
      ...LEVELS.map(([v, hint]) =>
        h("button", {
          type: "button",
          role: "radio",
          "aria-checked": String(v === cur),
          title: hint,
          class: v === cur ? "sel" : "",
          text: v,
          onclick: async () => {
            await setSettings({ level: v });
            renderLevel();
          },
        }),
      ),
    );
  };
  renderLevel();
  const levelField = h("div", { class: "field" }, h("label", { text: "Nível de inglês" }), levelSeg, levelHint);
  // Gerador de exemplos de uso: liga o botão ao lado da contagem; destaque e cor dos exemplos
  const exSw = toggle(exOn(), async (v) => {
    exSw.input.checked = false;
    if (v && !S.hasApiKey && !(await apiKeyDialog())) return renderGptRows();
    await setSettings({ examplesEnabled: v });
    renderGptRows();
    pill(exOn() ? "Gerador de exemplos de uso ligado: o botão fica ao lado da contagem de frases" : "Gerador de exemplos de uso desligado", "examples");
  }, "Gerador de exemplos de uso");
  const exPreview = h("p", { class: "ex-preview", lang: "en" });
  const exMarkSeg = h("div", { class: "segment", role: "radiogroup", "aria-label": "Destaque da expressão nos exemplos" });
  const exColorRow = h("div", { class: "ex-swatches", role: "radiogroup", "aria-label": "Cor dos exemplos" });
  const exPalette = h("div", { class: "ex-palette", hidden: true });
  const renderExLook = () => {
    const mark = exMark(S.settings.examplesMark);
    const color = exColor(S.settings.examplesColor);
    exMarkSeg.replaceChildren(
      ...[["u", "Sublinhado"], ["b", "Negrito"]].map(([v, t]) =>
        h("button", {
          type: "button",
          role: "radio",
          "aria-checked": String(mark === v),
          class: mark === v ? "sel" : "",
          text: t,
          onclick: async () => {
            await setSettings({ examplesMark: v });
            renderExLook();
          },
        }),
      ),
    );
    const custom = color[0] === "custom";
    const pick = async (v) => {
      await setSettings({ examplesColor: v });
      renderExLook();
    };
    exColorRow.replaceChildren(
      ...EX_COLORS.map(([k, name, hex]) =>
        h("button", {
          type: "button",
          role: "radio",
          class: `ex-swatch${color[0] === k ? " sel" : ""}`,
          style: `--sw:${themed(fromHex(hex))}`,
          title: name,
          "aria-label": name,
          "aria-checked": String(color[0] === k),
          onclick: () => pick(k),
        }),
      ),
      // A paleta: qualquer cor (o botão mostra a cor escolhida nela)
      h(
        "button",
        {
          type: "button",
          class: `ex-swatch ex-more${custom ? " sel custom" : ""}${exPalette.hidden ? "" : " open"}`,
          style: custom ? `--sw:${themed(fromHex(color[2]))}` : "",
          title: "Paleta de cores",
          "aria-label": "Paleta de cores",
          "aria-expanded": String(!exPalette.hidden),
          onclick: () => {
            exPalette.hidden = !exPalette.hidden;
            renderExLook();
          },
        },
        custom ? "" : ic("palette", 14),
      ),
      h("span", { class: "ex-swatch-name", text: color[1] }),
    );
    exPalette.replaceChildren(
      h(
        "div",
        { class: "ex-grid", role: "radiogroup", "aria-label": "Paleta de cores" },
        ...EX_PALETTE.flat().map((hex) =>
          h("button", {
            type: "button",
            role: "radio",
            class: `ex-tile${color[2] === hex ? " sel" : ""}`,
            style: `--sw:${themed(fromHex(hex))}`,
            title: hex.toUpperCase(),
            "aria-label": hex.toUpperCase(),
            "aria-checked": String(color[2] === hex),
            onclick: () => pick(hex),
          }),
        ),
      ),
      h(
        "label",
        { class: "ex-other", title: "Escolher qualquer cor" },
        ic("plus", 14),
        "Outra cor",
        h("input", { type: "color", value: color[2], "aria-label": "Outra cor", onchange: (e) => hexColor(e.target.value) && pick(e.target.value) }),
      ),
      h("span", { class: "ex-light", hidden: !exTooLight(color[2]), text: "Cor clara: pode ficar difícil de ler no tema claro." }),
    );
    exPreview.style.setProperty("--ex-color", themed(fromHex(color[2])));
    exPreview.replaceChildren(h("span", { class: "ex-n", text: "1 - " }), h("span", { class: "ex-t" }, "I always ", h("span", { class: `ex-m ${mark}`, text: "pick" }), " the window seat."));
  };
  renderExLook();
  const exMarkField = h("div", { class: "field" }, h("label", { text: "Destaque da expressão nos exemplos" }), exMarkSeg);
  const exColorField = h("div", { class: "field" }, h("label", { text: "Cor dos exemplos" }), exColorRow, exPalette, exPreview);
  const learnRow = row("book", "", "Auxílio de aprendizado", "", ic("chevron_right", 20), { onclick: () => showLearn(true) });
  const renderGptRows = () => {
    keyRow.sub.textContent = S.hasApiKey ? "Configurada" : "Não configurada";
    fixSel.value = fixer();
    fixRow.sub.textContent = FIXERS.find(([v]) => v === fixSel.value)[2];
    trSw.input.checked = trOn();
    autoSw.input.checked = trAuto();
    defSw.input.checked = defOn();
    partsSw.input.checked = partsOn();
    learnRow.sub.textContent = [
      `Nível ${LEVELS.some(([v]) => v === S.settings.level) ? S.settings.level : "A1"}`,
      enOn() && (partsOn() ? "estrutura em partes" : "definição em inglês"), trOn() && (trAuto() ? "tradução automática" : "tradução"), exprOn() && "identificador", ctxOn() && "selecionador", exOn() && "exemplos",
    ].filter(Boolean).join(" · ");
    exprSw.input.checked = exprOn();
    ctxSw.input.checked = ctxOn();
    ctxLang.classList.toggle("disabled", !ctxOn());
    exSw.input.checked = exOn();
    exMarkField.classList.toggle("disabled", !exOn());
    exColorField.classList.toggle("disabled", !exOn());
  };
  renderGptRows();
  section("fix", "Correção antes de salvar", h("div", { class: "s-card" }, fixRow));
  section(
    "ai",
    "ChatGPT (API da OpenAI)",
    h("div", { class: "s-card" }, learnRow, keyRow),
  );
  learnBody.append(
    h(
      "div",
      { class: "s-card" },
      levelField,
      row("translate", "", "Tradução linha a linha", "Botão ao lado da contagem: o português fica embaixo de cada parte da frase", trSw),
      row("refresh", "", "Tradução linha a linha automática", "Toda frase nova já é traduzida ao salvar (gasta tokens a cada frase)", autoSw),
      row("info", "", "Definição em inglês", "Toda frase nova vem com o “How to understand”: a frase num inglês mais fácil e cada palavra definida em inglês, sem português (gasta tokens a cada frase)", defSw),
      row("layers", "", "Explicar estrutura em partes (Inglês)", "Não traduz: embaixo de cada frase nova, os termos, expressões e colocações dela, explicados em inglês (gasta tokens a cada frase)", partsSw),
      row("book", "", "Identificador de expressões", "Sublinha as expressões e phrasal verbs na frase e na tradução linha a linha", exprSw),
      row("highlighter", "", "Selecionador de contexto", "Selecione uma palavra, letra ou parte da frase e clique em “Entender significado” (a tradução e a explicação) ou em “Explicação com gramática” (sempre em inglês)", ctxSw),
      ctxLang,
      row("examples", "", "Gerador de exemplos de uso", "Botão ao lado da contagem: exemplos de uma palavra, expressão ou phrasal verb, do fácil ao difícil", exSw),
      exMarkField,
      exColorField,
    ),
    h("p", {
      class: "s-note",
      text: `Sempre o modelo ${S.gpt.model}, que lê a frase inteira, interpreta e confere a própria resposta antes de mostrar. O nível de inglês muda o jeito de traduzir e explicar (vale para as próximas; use Refazer nas frases já traduzidas). Com a Definição em inglês ou com Explicar estrutura em partes (Inglês), as frases novas não são traduzidas: ligar uma desliga a outra e a tradução automática. As frases já traduzidas continuam com a tradução; para trocar uma, clique com o botão direito nela. Meaning: clique com o botão direito numa frase com uma palavra em negrito ou sublinhado e escolha “Meaning”: a explicação em inglês fica embaixo da frase, em itálico. Com a tradução automática, cada frase nova vai para o ChatGPT logo depois de salvar; as frases que já estavam na lista continuam pelo botão de tradução. O Identificador de expressões só sublinha as expressões que a tradução linha a linha já marcou (não gasta tokens). O Identificador e o Selecionador de contexto não funcionam juntos: ligar um desliga o outro. A Explicação com gramática vem sempre em inglês. No Selecionador em Inglês vem só a explicação, em inglês, sem tradução. O Gerador de exemplos de uso pede e recebe tudo em inglês; se a definição escrita estiver errada para a palavra, os exemplos não são gerados, para você não aprender errado.`,
    }),
  );

  // Consumo do ChatGPT: tokens usados e quanto ainda dá para usar com o saldo da conta
  const usedRow = row("bolt", "teal", "Tokens usados", "", null);
  const resetUsage = h("button", { class: "btn secondary small", type: "button", text: "Zerar" });
  resetUsage.onclick = async () => {
    const v = await ask({
      title: "Zerar a contagem de tokens?",
      text: "A contagem de tokens e de dólares gastos volta a zero. O saldo que você informou continua valendo.",
      buttons: [
        { label: "Cancelar", value: false, cls: "ghost" },
        { label: "Zerar", value: true, cls: "danger" },
      ],
    });
    if (!v) return;
    S.settings = await rf.gptResetUsage();
    renderUsage();
    pill("Contagem de tokens zerada", "refresh");
  };
  usedRow.append(resetUsage);
  const balIn = h("input", { class: "input", type: "number", min: "0", step: "0.01", placeholder: "Ex.: 5,00", "aria-label": "Saldo da conta em dólares", style: "width:120px" });
  const balSave = h("button", { class: "btn primary small", type: "button", text: "Salvar" });
  balSave.onclick = async () => {
    const v = Number(String(balIn.value).replace(",", "."));
    if (!(v >= 0)) return replay(balIn, "shake");
    S.settings = await rf.gptBalance(v);
    renderUsage();
    pill(v ? `Saldo de ${fmtUsd(v)} salvo` : "Saldo apagado", "check");
  };
  balIn.addEventListener("keydown", (e) => e.key === "Enter" && balSave.click());
  const leftRow = row("target", "gray", "Dá para usar", "", null);
  const renderUsage = () => {
    const u = usageSummary(S.settings, S.gpt.price);
    usedRow.sub.textContent = u.tokens
      ? `${fmtCount(u.tokens)} (${fmtCount(u.input)} de entrada · ${fmtCount(u.output)} de saída) · ${fmtUsd(u.cost)} gastos`
        + (u.phrases ? ` · ${fmtCount(u.phrases)} ${u.phrases === 1 ? "frase traduzida" : "frases traduzidas"}` : "")
        + (u.since ? ` · desde ${new Date(u.since).toLocaleDateString("pt-BR")}` : "")
      : "Nenhum ainda";
    if (document.activeElement !== balIn) balIn.value = u.balance ? String(u.balance) : "";
    leftRow.sub.textContent = u.left == null
      ? "Informe o saldo da sua conta da OpenAI para ver quanto ainda dá para usar"
      : `${fmtUsd(u.left)} de ${fmtUsd(u.balance)} · ≈ ${fmtCount(u.tokensLeft)} tokens · ≈ ${fmtCount(u.phrasesLeft)} frases traduzidas`;
    leftRow.classList.toggle("warn", u.left != null && u.left < 0.05);
  };
  renderUsage();
  section(
    "usage",
    "Consumo do ChatGPT",
    h(
      "div",
      { class: "s-card" },
      usedRow,
      h(
        "div",
        { class: "field" },
        h("label", { text: "Saldo da conta da OpenAI (US$)" }),
        h(
          "div",
          { class: "inline" },
          balIn,
          balSave,
          h("span", { style: "flex:1" }),
          h("button", { class: "btn ghost small", type: "button", text: "Ver o saldo no site", onclick: () => rf.openExternal("https://platform.openai.com/settings/organization/billing/overview") }),
        ),
      ),
      leftRow,
    ),
    h("p", {
      class: "s-note",
      text: `Conta os tokens usados neste computador. Preço do ${S.gpt.model}: US$ ${S.gpt.price.input.toLocaleString("pt-BR", { minimumFractionDigits: 2 })} por milhão de tokens de entrada e US$ ${S.gpt.price.output.toLocaleString("pt-BR", { minimumFractionDigits: 2 })} por milhão de saída. A OpenAI não informa o saldo pela API: copie o valor de “Credit balance” no site e salve aqui; o app desconta o que gastar daqui em diante.`,
    }),
  );

  // Áudio das frases (ElevenLabs)
  const ttsSw = toggle(S.settings.ttsEnabled && S.tts.hasKey, async (v) => {
    ttsSw.input.checked = false;
    if (v && !S.tts.hasKey && !(await elevenKeyDialog())) return renderTtsRows();
    if (v && !S.settings.ttsVoiceId && !(await voicePicker())) return renderTtsRows();
    await setSettings({ ttsEnabled: v });
    renderTtsRows();
    pill(S.settings.ttsEnabled ? "Áudio ligado: o alto-falante fica ao lado da contagem de frases" : "Áudio desligado", "speaker");
  }, "Ouvir as frases");
  const elKeyRow = row("key", "gray", "Chave da API do ElevenLabs", "", ic("chevron_right", 20), {
    onclick: async () => {
      await elevenKeyDialog();
      renderTtsRows();
    },
  });
  const voiceRow = row("speaker", "gray", "Voz", "", ic("chevron_right", 20), {
    onclick: async () => {
      if (!S.tts.hasKey && !(await elevenKeyDialog())) return renderTtsRows();
      await voicePicker();
      renderTtsRows();
    },
  });
  // Pasta dos áudios: cada frase vira um mp3 com o texto no nome
  const changeFolder = async (fn) => {
    const r = await fn();
    if (!r || r.cancelled) return;
    if (r.error) return pill(r.error, "folder");
    S.tts = { ...S.tts, folder: r.folder, folderDefault: r.folderDefault };
    renderTtsRows();
    pill(r.moved ? `Pasta trocada · ${r.moved} ${r.moved === 1 ? "áudio foi" : "áudios foram"} para lá` : "Pasta dos áudios trocada", "folder");
  };
  const folderDefaultBtn = h("button", { class: "btn secondary small", type: "button", text: "Usar a padrão", title: "Voltar para a pasta Música › Rascunho de Frases", onclick: () => changeFolder(rf.ttsDefaultFolder) });
  const folderRow = row("folder", "gray", "Pasta dos áudios", "", null);
  folderRow.classList.add("folder-row");
  folderRow.sub.classList.add("path");
  folderRow.querySelector(".t").append(
    h(
      "div",
      { class: "row-btns" },
      h("button", {
        class: "btn secondary small",
        type: "button",
        text: "Abrir a pasta",
        onclick: async () => {
          const r = await rf.ttsOpenFolder();
          if (r?.error) pill(r.error, "folder");
        },
      }),
      h("button", { class: "btn secondary small", type: "button", text: "Trocar…", onclick: () => changeFolder(rf.ttsChooseFolder) }),
      folderDefaultBtn,
    ),
  );
  // Função de teste: a palavra que o áudio está falando, na aba de treino
  const wordSw = toggle(!!S.settings.wordHighlight, async (v) => {
    await setSettings({ wordHighlight: v });
    pill(v ? "Destacar a palavra falada: ligado (teste) · abra o Treino e toque uma frase" : "Destacar a palavra falada: desligado", "listen");
  }, "Destacar a palavra falada (teste)");
  const renderTtsRows = () => {
    ttsSw.input.checked = ttsOn();
    wordSw.input.checked = !!S.settings.wordHighlight;
    elKeyRow.sub.textContent = S.tts.hasKey ? "Configurada" : "Não configurada";
    voiceRow.sub.textContent = S.settings.ttsVoiceName || (S.settings.ttsVoiceId ? "Escolhida" : "Escolher uma voz");
    folderRow.sub.textContent = S.tts.folder || "";
    folderRow.sub.title = S.tts.folder || "";
    folderDefaultBtn.hidden = !!S.tts.folderDefault;
    renderTts(true);
  };
  renderTtsRows();
  section(
    "tts",
    "Áudio das frases",
    h(
      "div",
      { class: "s-card" },
      row("speaker", "", "Ouvir as frases", "A pronúncia de cada frase, com uma voz do ElevenLabs", ttsSw),
      elKeyRow,
      voiceRow,
      folderRow,
      row("listen", "", "Destacar a palavra falada (teste)", "No Treino, a palavra que o áudio está falando fica marcada em cada frase", wordSw),
    ),
    h("p", {
      class: "s-note",
      text: "Ligado, aparece um alto-falante ao lado da contagem de frases: ele baixa o áudio de todas de uma vez. Para ouvir uma frase, clique nela com o botão direito (ou segure o clique) e escolha “Escutar áudio”. O fone no topo abre o Treino, com todas as frases que já têm áudio. Cada frase vira um arquivo mp3 com o texto no nome, na pasta dos áudios (dá para usar em outros programas). Cada frase gasta créditos do ElevenLabs só na primeira vez. Destacar a palavra falada é um teste: os áudios gerados com ele ligado guardam o tempo de cada palavra; nos outros, o tempo é estimado.",
    }),
  );

  // Copiar frases
  const copySeg = h("div", { class: "segment", role: "radiogroup", "aria-label": "Ao copiar uma frase" });
  const renderCopy = () => {
    const cur = S.settings.copyMode === "rich" ? "rich" : "chat";
    copySeg.replaceChildren(
      ...[["chat", "Para ChatGPT e chats"], ["rich", "Com formatação"]].map(([v, label]) =>
        h("button", {
          type: "button",
          role: "radio",
          "aria-checked": String(cur === v),
          class: cur === v ? "sel" : "",
          text: label,
          onclick: async () => {
            await setSettings({ copyMode: v });
            renderCopy();
          },
        }),
      ),
    );
  };
  renderCopy();
  section(
    "copy",
    "Copiar frases",
    h("div", { class: "s-card" }, h("div", { class: "field" }, h("label", { text: "Ao clicar numa frase, copiar" }), copySeg)),
    h("p", {
      class: "s-note",
      text: "Para ChatGPT e chats: o negrito vai como **palavra**, que o ChatGPT entende e mantém ao colar. Com formatação: para Word, Google Docs e e-mail. Vale para o clique na frase e para o “Copiar” do botão direito.",
    }),
  );

  // Leitor de texto
  section(
    "ocr",
    "Leitor de texto (imagens)",
    h(
      "div",
      { class: "s-card" },
      row("layers", "", "Juntar linhas de legenda", "Liga por padrão ao abrir o leitor", toggle(S.settings.mergeLines, (v) => setSettings({ mergeLines: v }), "Juntar linhas de legenda")),
    ),
  );

  // Atalho "Enviar frase p/ app"
  const presets = ["CommandOrControl+Alt+F", "CommandOrControl+Shift+F", "CommandOrControl+Alt+V", "Alt+Shift+F", ""];
  if (S.settings.shortcut && !presets.includes(S.settings.shortcut)) presets.unshift(S.settings.shortcut);
  const sel = h("select", { class: "input", style: "width:auto", "aria-label": "Atalho" }, presets.map((p) => h("option", { value: p, text: accLabel(p) })));
  sel.value = S.settings.shortcut || "";
  const scNote = h("p", { class: "s-note" });
  const renderScNote = (ok = true) => {
    scNote.className = ok ? "s-note" : "s-note warn";
    scNote.textContent = ok
      ? `Em qualquer programa, copie um texto (${MOD()}+C) e aperte o atalho: ele vai direto para o editor, numa frase só.${S.platform === "linux" ? " No Linux, basta selecionar o texto." : ""}`
      : "Esse atalho já está sendo usado por outro programa. Escolha outro.";
  };
  renderScNote(true);
  sel.addEventListener("change", async () => {
    const r = await setSettings({ shortcut: sel.value });
    renderScNote(r.shortcutOk !== false);
    if (r.shortcutOk !== false) pill(sel.value ? `Atalho: ${accLabel(sel.value)}` : "Atalho desligado", "keyboard");
  });
  section(
    "shortcut",
    "Enviar frase p/ app",
    h("div", { class: "s-card" }, row("keyboard", "", "Atalho de teclado", "Manda o texto copiado para o editor", sel)),
    scNote,
  );

  // Janela
  section(
    "window",
    "Janela",
    h(
      "div",
      { class: "s-card" },
      S.platform === "win32" || S.platform === "darwin"
        ? row(
            "power",
            "",
            S.platform === "win32" ? "Iniciar com o Windows" : "Abrir ao ligar o Mac",
            S.platform === "win32"
              ? `Abre minimizado quando você liga o computador, com o atalho ${accLabel(S.settings.shortcut) || "de enviar frase"} já pronto`
              : "Abre sozinho quando você entra no Mac",
            toggle(
              S.settings.startAtLogin,
              async (v) => {
                await setSettings({ startAtLogin: v });
                const sys = S.platform === "win32" ? "o Windows" : "o Mac";
                pill(v ? `Vai abrir junto com ${sys}` : `Não abre mais junto com ${sys}`, "power");
              },
              S.platform === "win32" ? "Iniciar com o Windows" : "Abrir ao ligar o Mac",
            ),
          )
        : null,
      row("pin", "", "Ficar por cima das outras janelas", "Para escrever enquanto assiste a um vídeo", toggle(S.settings.alwaysOnTop, (v) => setSettings({ alwaysOnTop: v }), "Ficar por cima")),
      row("split", "", "Lado a lado", "Coloca a janela na metade direita da tela (ou volta ao tamanho anterior)", ic("chevron_right", 20), { onclick: () => onSplit() }),
    ),
  );

  // Aparência
  const theme = () => (THEMES.some(([v]) => v === S.settings.theme) ? S.settings.theme : "light");
  const themeSel = h("select", { class: "input fixer", "aria-label": "Tema" }, ...THEMES.map(([v, name]) => h("option", { value: v, text: name })));
  themeSel.value = theme();
  const themeRow = row("palette", "", "Tema", THEMES.find(([v]) => v === theme())[2], themeSel);
  themeSel.addEventListener("change", async () => {
    await setSettings({ theme: themeSel.value });
    themeRow.sub.textContent = THEMES.find(([v]) => v === theme())[2];
  });
  section(
    "look",
    "Aparência",
    h(
      "div",
      { class: "s-card" },
      themeRow,
      row("bolt", "", "Animações", reduceMotion.matches ? "O sistema pede menos movimento: animações reduzidas" : "Transições de botões, listas e menus", toggle(S.settings.animations !== false, (v) => setSettings({ animations: v }), "Animações")),
    ),
  );

  // Atalhos
  const keys = [
    [`${MOD()}+Enter`, "Salvar a frase"],
    [`${MOD()}+B / I / U`, "Negrito, itálico, sublinhado"],
    [`${MOD()}+Z / ${MOD()}+Y`, "Desfazer e refazer"],
    [`${MOD()}+O`, "Ler texto de uma imagem"],
    [`${MOD()}+V`, "Com uma imagem copiada: ler o texto dela"],
    [`${MOD()}+F`, "Buscar nas frases"],
    [`${MOD()}+,`, "Configurações"],
  ];
  section(
    "keys",
    "Atalhos do teclado",
    h("div", { class: "s-card" }, h("dl", { class: "info-grid", style: "padding:14px 16px;gap:10px 18px" }, keys.map(([k, t]) => [h("dt", {}, h("span", { class: "kbd-chip", text: k })), h("dd", { style: "font-weight:500", text: t })]))),
  );

  // Atualizações
  const upBtn = h("button", { class: "btn secondary small", type: "button", text: "Verificar atualizações" });
  upBtn.onclick = async () => {
    upBtn.disabled = true;
    upBtn.textContent = "Procurando…";
    const r = await rf.checkUpdate();
    upBtn.disabled = false;
    upBtn.textContent = "Verificar atualizações";
    if (r?.error) pill(r.error);
    else if (r?.available) {
      showUpdate(r);
      const v = await ask({
        title: `Versão ${r.version} disponível`,
        text: "Baixe o instalador e abra: ele instala por cima, sem perder suas frases.",
        buttons: [
          { label: "Depois", value: false, cls: "ghost" },
          { label: "Baixar", value: true, cls: "primary" },
        ],
      });
      if (v) rf.openExternal(r.url);
    } else pill("Você já tem a versão mais nova", "check");
  };
  section(
    "updates",
    "Atualizações",
    h("div", { class: "s-card" }, row("download", "", `Versão ${S.version}`, "Instala a nova versão por cima, sem perder suas frases", upBtn)),
  );

  function scrollTo(key) {
    const el = key && sections[key];
    if (!el) return;
    if (!learnBody.hidden) showLearn(false);
    el.scrollIntoView({ behavior: anim() ? "smooth" : "auto", block: "start" });
    const card = el.querySelector(".s-card");
    if (card && anim()) card.animate([{ boxShadow: "0 0 0 0 rgba(37,87,214,0)" }, { boxShadow: "0 0 0 4px rgba(37,87,214,0.25)" }, { boxShadow: "0 0 0 0 rgba(37,87,214,0)" }], { duration: 1400, delay: 250 });
    if (key === "sync" && !urlIn.value) setTimeout(() => urlIn.focus({ preventScroll: true }), 300);
  }

  function close() {
    if (!settingsUI) return;
    clearTimeout(goalTimer);
    if (+goalN.textContent !== (S.settings.dailyGoal || 10)) setSettings({ dailyGoal: +goalN.textContent });
    dropLayer(layer);
    settingsUI = null;
    removeAnimated(scrim);
    removeAnimated(drawer);
    ui.settingsBtn.focus({ preventScroll: true });
  }

  settingsUI = {
    scrollTo,
    renderSync,
    refresh() {
      renderCounts();
      renderCopy();
      if (document.activeElement !== goalN) goalN.textContent = String(S.settings.dailyGoal || 10);
      renderGptRows();
      renderUsage();
      renderTtsRows();
    },
  };
  setTimeout(() => scrollTo(focusKey), anim() ? 200 : 0);
  if (openKey) setTimeout(() => apiKeyDialog(), anim() ? 260 : 0);
}

async function reloadSyncState() {
  const st = await rf.state();
  S.sync = st.sync;
  renderSyncButton();
}

/** Chave da API da OpenAI (ChatGPT). Conferida antes de salvar. Devolve true se ficou salva. */
function apiKeyDialog() {
  return new Promise((resolve) => {
    let ok = false;
    const d = dialog({ label: "Chave da API da OpenAI", onClose: () => resolve(ok) });
    const input = h("input", { class: "input mono", type: "password", placeholder: "sk-…", autocomplete: "off", spellcheck: "false", "aria-label": "Chave da API da OpenAI" });
    const err = h("p", { class: "s-note warn", style: "margin:8px 0 0", hidden: true });
    const save = h("button", { class: "btn primary", type: "button", text: "Salvar" });
    const remove = h("button", { class: "btn ghost", type: "button", text: "Remover chave" });
    remove.hidden = !S.hasApiKey;
    save.onclick = async () => {
      const v = input.value.trim();
      if (!v) return replay(input, "shake");
      save.disabled = true;
      save.textContent = "Conferindo…";
      const r = await rf.setApiKey(v);
      save.disabled = false;
      save.textContent = "Salvar";
      if (!r?.ok) {
        err.textContent = r?.error || "Não deu para conferir a chave.";
        err.hidden = false;
        replay(input, "shake");
        return;
      }
      S.hasApiKey = true;
      if (r.settings) S.settings = r.settings;
      ok = true;
      d.close();
      settingsUI?.refresh();
      renderTranslate();
      pill("Chave da OpenAI salva", "check");
    };
    remove.onclick = async () => {
      const r = await rf.setApiKey("");
      S.hasApiKey = false;
      if (r?.settings) S.settings = r.settings;
      d.close();
      settingsUI?.refresh();
      renderTranslate();
      renderList(false);
      pill("Chave da OpenAI removida");
    };
    input.addEventListener("keydown", (e) => e.key === "Enter" && save.click());
    d.box.append(
      h("h3", { text: "Chave da API da OpenAI" }),
      h("p", { text: `A revisão, a tradução linha a linha e o meaning usam o ChatGPT (modelo ${S.gpt.model}) com a sua chave da API da OpenAI. Ela fica guardada só neste computador, protegida pelo sistema.` }),
      input,
      err,
      h("p", { style: "margin-top:10px;font-size:13px" }, h("a", { href: "#", text: "Criar uma chave em platform.openai.com (API keys)", onclick: (e) => (e.preventDefault(), rf.openExternal("https://platform.openai.com/api-keys")) })),
      h("p", { class: "s-note", style: "margin:4px 0 0", text: "A conta precisa ter créditos (Billing). Cada uso gasta poucos tokens; o consumo aparece nas configurações." }),
      h("div", { class: "actions-row" }, remove, h("span", { style: "flex:1" }), h("button", { class: "btn ghost", type: "button", text: "Cancelar", onclick: () => d.close() }), save),
    );
    setTimeout(() => input.focus(), 50);
  });
}

/** Chave da API do ElevenLabs. Conferida antes de salvar. Devolve true se ficou salva. */
function elevenKeyDialog() {
  return new Promise((resolve) => {
    let ok = false;
    const d = dialog({ label: "Chave da API do ElevenLabs", onClose: () => resolve(ok) });
    const input = h("input", { class: "input mono", type: "password", placeholder: "sk_…", autocomplete: "off", spellcheck: "false", "aria-label": "Chave da API do ElevenLabs" });
    const err = h("p", { class: "s-note warn", style: "margin:8px 0 0", hidden: true });
    const save = h("button", { class: "btn primary", type: "button", text: "Salvar" });
    const remove = h("button", { class: "btn ghost", type: "button", text: "Remover chave" });
    remove.hidden = !S.tts.hasKey;
    save.onclick = async () => {
      const v = input.value.trim();
      if (!v) return replay(input, "shake");
      save.disabled = true;
      save.textContent = "Conferindo…";
      const r = await rf.ttsSetKey(v);
      save.disabled = false;
      save.textContent = "Salvar";
      if (!r?.ok) {
        err.textContent = r?.error || "Não deu para conferir a chave.";
        err.hidden = false;
        replay(input, "shake");
        return;
      }
      S.tts = { ...S.tts, hasKey: true };
      if (r.settings) S.settings = r.settings;
      ok = true;
      d.close();
      pill("Chave do ElevenLabs salva", "check");
    };
    remove.onclick = async () => {
      const r = await rf.ttsSetKey("");
      S.tts = { ...S.tts, hasKey: false };
      if (r?.settings) S.settings = r.settings;
      d.close();
      renderTts();
      pill("Chave do ElevenLabs removida");
    };
    input.addEventListener("keydown", (e) => e.key === "Enter" && save.click());
    d.box.append(
      h("h3", { text: "Chave da API do ElevenLabs" }),
      h("p", { text: "O áudio das frases usa a sua chave do ElevenLabs. Ela fica guardada só neste computador, protegida pelo sistema." }),
      input,
      err,
      h("p", { style: "margin-top:10px;font-size:13px" }, h("a", { href: "#", text: "Abrir as chaves no site do ElevenLabs (Developers → API Keys)", onclick: (e) => (e.preventDefault(), rf.openExternal("https://elevenlabs.io/app/developers/api-keys")) })),
      h("p", { class: "s-note", style: "margin:4px 0 0", text: "Na chave, ative Text to Speech e Voices (leitura e escrita), ou desligue “Restrict key”. Vozes da biblioteca precisam de um plano pago do ElevenLabs." }),
      h("div", { class: "actions-row" }, remove, h("span", { style: "flex:1" }), h("button", { class: "btn ghost", type: "button", text: "Cancelar", onclick: () => d.close() }), save),
    );
    setTimeout(() => input.focus(), 50);
  });
}

/** Escolher a voz: as da sua conta (inclui as padrão do ElevenLabs) ou da biblioteca. Devolve true se escolheu. */
function voicePicker() {
  return new Promise((resolve) => {
    let picked = false;
    const d = dialog({ label: "Voz do áudio", cls: "voice-dialog", onClose: () => (stopAudio(), resolve(picked)) });
    let tab = "mine", page = 0, lib = [], searchTimer = null, token = 0;
    const seg = h("div", { class: "segment", role: "tablist", "aria-label": "Vozes" });
    const search = h("input", { class: "input", type: "search", placeholder: "Buscar na biblioteca (ex.: calm, british, teacher)", spellcheck: "false", "aria-label": "Buscar vozes na biblioteca" });
    const listEl = h("div", { class: "voice-list", role: "listbox", "aria-label": "Vozes" });
    const more = h("button", { class: "btn secondary small", type: "button", text: "Mostrar mais", hidden: true });
    const note = h("p", { class: "s-note", style: "margin:10px 0 0" });
    const msg = (text, cls = "") => listEl.replaceChildren(h("div", { class: `voice-msg ${cls}` }, cls === "busy" ? h("span", { class: "spinner" }) : null, h("span", { text })));

    const preview = async (v, btn) => {
      if (player?.preview === v.id) return stopAudio();
      btn.replaceChildren(h("span", { class: "spinner tiny" }));
      const r = await rf.ttsPreview(v.preview);
      btn.replaceChildren(ic("play", 18));
      if (r?.error) return pill(r.error, "speaker");
      if (d.layer.closed) return;
      btn.replaceChildren(ic("stop", 16));
      btn.classList.add("on");
      const okPlay = await playBytes(r.bytes, { onStop: () => (btn.replaceChildren(ic("play", 18)), btn.classList.remove("on")) });
      if (okPlay && player) player.preview = v.id;
    };

    const item = (v, fromLib) => {
      const sel = !fromLib && v.id === S.settings.ttsVoiceId;
      const prev = h("button", { class: "icon-btn small", type: "button", title: `Ouvir a voz ${v.name}`, "aria-label": `Ouvir a voz ${v.name}` }, ic("play", 18));
      prev.hidden = !v.preview;
      prev.onclick = (e) => {
        e.stopPropagation();
        preview(v, prev);
      };
      const el = h(
        "div",
        { class: `voice ${sel ? "sel" : ""}`, role: "option", "aria-selected": String(sel), tabindex: "0" },
        checkMark(sel),
        h("div", { class: "t" }, h("b", { text: v.name }), h("span", { text: v.info || "" })),
        prev,
        fromLib ? h("span", { class: "use", text: v.added ? "Usar" : "Adicionar" }) : null,
      );
      const pick = async () => {
        if (el.classList.contains("busy")) return;
        el.classList.add("busy");
        const r = await rf.ttsPick({ id: v.id, name: v.name, ownerId: fromLib ? v.ownerId : undefined, added: !!v.added });
        el.classList.remove("busy");
        if (r?.error) {
          replay(el, "shake");
          return pill(r.error, "speaker");
        }
        S.settings = r.settings;
        picked = true;
        d.close();
        renderTts(true);
        pill(`Voz: ${v.name}`, "speaker");
      };
      el.addEventListener("click", pick);
      el.addEventListener("keydown", (e) => {
        if (e.target === el && (e.key === "Enter" || e.key === " ")) {
          e.preventDefault();
          pick();
        }
      });
      return el;
    };

    async function loadMine() {
      const my = ++token;
      msg("Carregando as suas vozes…", "busy");
      const r = await rf.ttsVoices();
      if (my !== token) return;
      if (r?.error) return msg(r.error, "err");
      if (!r.voices.length) return msg("Nenhuma voz na sua conta. Procure uma na biblioteca.");
      listEl.replaceChildren(...r.voices.map((v) => item(v, false)));
    }

    async function loadLib(reset) {
      const my = ++token;
      if (reset) {
        page = 0;
        lib = [];
        msg("Procurando vozes…", "busy");
      }
      more.disabled = true;
      const r = await rf.ttsLibrary(search.value, page);
      more.disabled = false;
      if (my !== token) return;
      if (r?.error) return msg(r.error, "err");
      lib.push(...r.voices);
      if (!lib.length) msg("Nenhuma voz com esse nome ou estilo.");
      else listEl.replaceChildren(...lib.map((v) => item(v, true)));
      more.hidden = !r.more;
    }

    more.onclick = () => {
      page++;
      loadLib(false);
    };
    search.addEventListener("input", () => {
      clearTimeout(searchTimer);
      searchTimer = setTimeout(() => loadLib(true), 400);
    });

    const setTab = (t) => {
      tab = t;
      stopAudio();
      seg.replaceChildren(
        ...[["mine", "Suas vozes"], ["lib", "Biblioteca"]].map(([v, label]) =>
          h("button", { type: "button", role: "tab", "aria-selected": String(tab === v), class: tab === v ? "sel" : "", text: label, onclick: () => tab !== v && setTab(v) }),
        ),
      );
      search.hidden = tab !== "lib";
      more.hidden = true;
      note.textContent =
        tab === "lib"
          ? "Vozes em inglês da comunidade do ElevenLabs. Ao escolher, a voz entra na sua conta. No plano grátis, as vozes da biblioteca não funcionam pela API: use as suas vozes ou um plano pago."
          : "As vozes padrão do ElevenLabs e as que você adicionou. Toque em ▶ para ouvir antes de escolher.";
      if (tab === "lib") {
        loadLib(true);
        setTimeout(() => search.focus(), 50);
      } else loadMine();
    };

    d.box.append(
      h("h3", { text: "Voz do áudio" }),
      seg,
      search,
      listEl,
      more,
      note,
      h("div", { class: "actions-row" }, h("button", { class: "btn ghost", type: "button", text: "Fechar", onclick: () => d.close() })),
    );
    setTab("mine");
  });
}

// =====================================================================
// PIN
// =====================================================================

function pinEntry(onComplete) {
  let pin = "";
  let enabled = true;
  const dots = h("div", { class: "dots", "aria-hidden": "true" }, [0, 1, 2, 3].map(() => h("i")));
  const paint = () => [...dots.children].forEach((d, i) => d.classList.toggle("on", i < pin.length));
  const press = (k) => {
    if (!enabled) return;
    if (k === "back") pin = pin.slice(0, -1);
    else if (pin.length < 4) pin += k;
    paint();
    if (pin.length === 4) {
      const p = pin;
      enabled = false;
      setTimeout(() => onComplete(p), anim() ? 120 : 0);
    }
  };
  const key = (k, label) => {
    const b = h("button", { class: `key ${k === "back" ? "plain" : ""}`, type: "button", "aria-label": k === "back" ? "Apagar" : k }, label);
    b.addEventListener("click", () => press(k));
    b.dataset.k = k;
    return b;
  };
  const pad = h("div", { class: "keypad" }, ["1", "2", "3", "4", "5", "6", "7", "8", "9"].map((k) => key(k, k)), h("span"), key("0", "0"), key("back", ic("backspace", 24)));
  const onKey = (e) => {
    let k = null;
    if (/^[0-9]$/.test(e.key)) k = e.key;
    else if (e.key === "Backspace") k = "back";
    if (!k) return false;
    e.preventDefault();
    const b = pad.querySelector(`[data-k="${k}"]`);
    if (b && anim()) {
      b.classList.add("press");
      setTimeout(() => b.classList.remove("press"), 120);
    }
    press(k);
    return true;
  };
  return {
    el: h("div", {}, dots, pad),
    onKey,
    reset() {
      pin = "";
      enabled = true;
      paint();
    },
    shake() {
      replay(dots, "shake");
    },
    setEnabled(v) {
      enabled = v;
    },
  };
}

/** Criar ou trocar o PIN (digitar duas vezes). */
function pinSetupDialog() {
  return new Promise((resolve) => {
    let ok = false;
    let first = null;
    const d = dialog({ label: "PIN", onClose: () => (document.removeEventListener("keydown", onKey, true), resolve(ok)) });
    const title = h("h3", { text: "Crie um PIN", style: "text-align:center" });
    const sub = h("p", { text: "4 números para abrir o app", style: "text-align:center" });
    const entry = pinEntry(async (pin) => {
      if (first == null) {
        first = pin;
        title.textContent = "Confirme o PIN";
        sub.textContent = "Digite os mesmos 4 números";
        sub.style.color = "";
        entry.reset();
      } else if (pin !== first) {
        first = null;
        entry.shake();
        entry.reset();
        title.textContent = "Crie um PIN";
        sub.textContent = "Os PINs não eram iguais. Tente de novo.";
        sub.style.color = "var(--orange)";
      } else {
        ok = await rf.setPin(pin);
        d.close();
      }
    });
    const onKey = (e) => {
      if (topLayer() !== d.layer) return;
      if (entry.onKey(e)) e.stopPropagation();
    };
    document.addEventListener("keydown", onKey, true);
    d.box.style.width = "min(360px, 100%)";
    d.box.append(title, sub, entry.el, h("div", { class: "actions-row", style: "justify-content:center" }, h("button", { class: "btn ghost", type: "button", text: "Cancelar", onclick: () => d.close() })));
  });
}

let lockEl = null;
let pendingSent = null;

function showLock() {
  if (lockEl) return;
  S.locked = true;
  closeMenu();
  closePop();
  const sub = h("div", { class: "sub", text: "Digite seu PIN" });
  let waitTimer = null;
  const entry = pinEntry(async (pin) => {
    const r = await rf.checkPin(pin);
    if (r.ok) return hideLock();
    entry.shake();
    entry.reset();
    if (r.waitMs > 0) {
      entry.setEnabled(false);
      const until = Date.now() + r.waitMs;
      const tick = () => {
        const s = Math.ceil((until - Date.now()) / 1000);
        if (s <= 0) {
          entry.setEnabled(true);
          sub.textContent = "Digite seu PIN";
          sub.classList.remove("err");
          return;
        }
        sub.textContent = `Muitas tentativas. Tente de novo em ${s} s`;
        sub.classList.add("err");
        waitTimer = setTimeout(tick, 500);
      };
      tick();
    } else {
      sub.textContent = "PIN incorreto";
      sub.classList.add("err");
    }
  });
  lockEl = h("div", { class: "lock", role: "dialog", "aria-modal": "true", "aria-label": "App bloqueado" }, h("div", { class: "mark" }, ic("pencil", 32)), h("h2", { text: "Rascunho de Frases" }), sub, entry.el);
  lockEl._entry = entry;
  lockEl._stop = () => clearTimeout(waitTimer);
  document.body.append(lockEl);
  document.activeElement?.blur?.();
}

function hideLock() {
  if (!lockEl) return;
  S.locked = false;
  lockEl._stop();
  const el = lockEl;
  lockEl = null;
  removeAnimated(el);
  if (pendingSent != null) {
    const t = pendingSent;
    pendingSent = null;
    putTextInEditor(t);
  }
}

// =====================================================================
// Leitor de texto de imagens
// =====================================================================

let ocrUI = null;

function preselect(lines, height) {
  if (lines.length <= 3) {
    for (const l of lines) l.sel = true;
    return;
  }
  let any = false;
  for (const l of lines) {
    if (l.box.y + l.box.h / 2 > height * 0.55) {
      l.sel = true;
      any = true;
    }
  }
  if (!any) for (const l of lines) l.sel = true;
}

/** As imagens de uma lista de arquivos colados ou arrastados. */
const imageFiles = (dt) => [...(dt?.files || [])].filter((f) => f.type.startsWith("image/"));

/**
 * Até duas imagens: a segunda é a continuação da legenda e completa a frase da primeira.
 * srcs: as imagens para já abrir.
 */
function openOcr(srcs = []) {
  if (ocrUI) {
    if (srcs.length) ocrUI.load(srcs);
    return;
  }
  closeMenu();
  closePop();
  const newShot = () => ({ lines: [], w: 0, h: 0, url: null, seq: 0, reading: false, error: "" });
  const o = {
    shots: [newShot()],
    i: 0,
    s: 1, tx: 0, ty: 0, fitted: true, merge: !!S.settings.mergeLines, full: false, drag: null,
    // A imagem que está na tela
    get shot() { return this.shots[this.i]; },
    get lines() { return this.shot.lines; },
    get w() { return this.shot.w; },
    get h() { return this.shot.h; },
    get reading() { return this.shot.reading; },
  };

  const img = h("img", { alt: "", draggable: "false" });
  const canvas = h("div", { class: "canvas" }, img);
  const msg = h("div", { class: "stage-msg", hidden: true });
  const openBtn = h("button", { class: "btn primary", type: "button" }, ic("image", 20), "Abrir imagem");
  const pasteBtn = h("button", { class: "btn secondary", type: "button" }, ic("paste", 20), "Colar imagem");
  const dropTitle = h("h3");
  const dropText = h("div");
  const drop = h(
    "div",
    { class: "drop-zone" },
    h("div", { class: "big" }, ic("image", 36)),
    dropTitle,
    dropText,
    h("div", { class: "row" }, openBtn, pasteBtn),
  );
  const fitBtn = iconBtn("zoom_out", "Ver a imagem inteira (0)", () => fit(true));
  const fullBtn = iconBtn("fullscreen", "Tela cheia (F)", () => setFull(!o.full));
  const tools = h("div", { class: "stage-tools", hidden: true }, fitBtn, fullBtn);
  const fullCount = h("span");
  const fullAll = h("button", { class: "btn secondary small", type: "button" });
  const fullUse = h("button", { class: "btn primary small", type: "button", text: "Usar texto" });
  const fullBar = h("div", { class: "full-bar" }, fullCount, fullAll, fullUse);
  const addBtn = h("button", { class: "btn small", type: "button", title: "Adicionar a segunda imagem, com a continuação da legenda", onclick: () => addSecond() }, ic("plus", 18), "2ª imagem");
  const tabs = [0, 1].map((n) => h("button", { class: "btn small", type: "button", text: `Imagem ${n + 1}`, onclick: () => showShot(n) }));
  const swapBtn = iconBtn("swap", "Trocar a ordem das imagens", () => swapShots());
  const removeBtn = iconBtn("close", "Tirar esta imagem", () => removeShot());
  const photoBar = h("div", { class: "photo-bar", hidden: true }, addBtn, ...tabs, swapBtn, removeBtn);
  const stage = h("div", { class: "stage empty" }, drop, canvas, tools, photoBar, msg, fullBar);

  const selInfo = h("span");
  const allBtn = h("button", { class: "btn ghost small", type: "button" });
  const lines = h("div", { class: "lines" });
  const mergeSw = toggle(o.merge, (v) => {
    o.merge = v;
    update();
  }, "Juntar linhas da legenda numa frase");
  const preview = h("div", { class: "preview none" });
  const useBtn = h("button", { class: "btn primary block", type: "button" }, ic("check", 20), "Usar texto", h("span", { class: "kbd", text: "Enter" }));
  const side = h(
    "div",
    { class: "ocr-side" },
    h("div", { class: "sec sel-row" }, selInfo, allBtn),
    lines,
    h("div", { class: "sec merge-row" }, ic("layers", 18), h("span", { text: "Juntar linhas da legenda numa frase" }), mergeSw),
    h("div", { class: "sec" }, h("div", { class: "preview-label" }, h("span", { text: "Texto extraído" })), preview),
    h("div", { class: "sec", style: "border-bottom:0" }, useBtn),
  );
  const el = h(
    "div",
    { class: "ocr", role: "dialog", "aria-modal": "true", "aria-label": "Ler texto da imagem" },
    h(
      "div",
      { class: "ocr-top" },
      iconBtn("back", "Voltar (Esc)", () => close()),
      h("h2", { text: "Ler texto da imagem" }),
      iconBtn("image", `Abrir outra imagem (${MOD()}+O)`, () => openFile()),
      iconBtn("paste", `Colar imagem (${MOD()}+V)`, () => pasteImage()),
    ),
    h("div", { class: "ocr-body" }, stage, side),
  );
  layersEl.append(el);
  const layer = pushLayer({
    kind: "ocr",
    close() {
      if (o.full) setFull(false);
      else close();
    },
  });

  function setMsg(text, spin = false, autoHideMs = 0) {
    clearTimeout(o.msgTimer);
    if (!text) {
      msg.hidden = true;
      return;
    }
    msg.replaceChildren(...[spin ? h("span", { class: "spinner", style: "width:16px;height:16px;border-width:2px" }) : null, h("span", { text })].filter(Boolean));
    msg.hidden = false;
    if (anim()) replay(msg, "pop-anim");
    if (autoHideMs) o.msgTimer = setTimeout(() => (msg.hidden = true), autoHideMs);
  }

  function apply(smooth = false) {
    canvas.classList.toggle("smooth", smooth && anim());
    canvas.style.transform = `translate(${o.tx}px, ${o.ty}px) scale(${o.s})`;
    canvas.style.setProperty("--inv", String(1 / o.s));
  }

  function fit(smooth = false) {
    if (!o.w) return;
    const sw = stage.clientWidth, sh = stage.clientHeight;
    const pad = o.full ? 20 : 32;
    o.s = Math.min((sw - pad * 2) / o.w, (sh - pad * 2 - (o.full ? 60 : 0)) / o.h, 4);
    o.tx = (sw - o.w * o.s) / 2;
    o.ty = (sh - o.h * o.s - (o.full ? 60 : 0)) / 2;
    o.fitted = true;
    apply(smooth);
  }

  function zoomAt(mx, my, k) {
    const ns = Math.max(0.05, Math.min(10, o.s * k));
    o.tx = mx - ((mx - o.tx) * ns) / o.s;
    o.ty = my - ((my - o.ty) * ns) / o.s;
    o.s = ns;
    o.fitted = false;
    apply(false);
  }

  function setFull(v) {
    o.full = v;
    el.classList.toggle("full", v);
    fullBtn.replaceChildren(ic(v ? "fullscreen_exit" : "fullscreen", 22));
    fullBtn.title = v ? "Sair da tela cheia (F)" : "Tela cheia (F)";
    requestAnimationFrame(() => fit(true));
  }

  stage.addEventListener(
    "wheel",
    (e) => {
      if (!o.w) return;
      e.preventDefault();
      const r = stage.getBoundingClientRect();
      zoomAt(e.clientX - r.left, e.clientY - r.top, Math.exp(-e.deltaY * (e.ctrlKey ? 0.01 : 0.0016)));
    },
    { passive: false },
  );
  stage.addEventListener("pointerdown", (e) => {
    if (!o.w || e.button !== 0 || e.target.closest(".stage-tools, .photo-bar, .full-bar, .stage-msg, .drop-zone")) return;
    o.drag = { x: e.clientX, y: e.clientY, tx: o.tx, ty: o.ty, moved: false, box: e.target.closest(".box") };
    stage.setPointerCapture(e.pointerId);
  });
  stage.addEventListener("pointermove", (e) => {
    const d = o.drag;
    if (!d) return;
    const dx = e.clientX - d.x, dy = e.clientY - d.y;
    if (!d.moved && Math.hypot(dx, dy) > 4) {
      d.moved = true;
      stage.classList.add("dragging");
    }
    if (d.moved) {
      o.tx = d.tx + dx;
      o.ty = d.ty + dy;
      o.fitted = false;
      apply(false);
    }
  });
  const endDrag = () => {
    const d = o.drag;
    o.drag = null;
    stage.classList.remove("dragging");
    if (d && !d.moved && d.box) {
      const l = o.lines[+d.box.dataset.i];
      if (l) {
        l.sel = !l.sel;
        update();
      }
    }
  };
  stage.addEventListener("pointerup", endDrag);
  stage.addEventListener("pointercancel", () => {
    o.drag = null;
    stage.classList.remove("dragging");
  });
  stage.addEventListener("dblclick", (e) => {
    if (!o.w || e.target.closest(".box, .stage-tools, .photo-bar, .full-bar, .drop-zone")) return;
    if (o.fitted) {
      const r = stage.getBoundingClientRect();
      zoomAt(e.clientX - r.left, e.clientY - r.top, 2);
      apply(true);
    } else fit(true);
  });
  stage.addEventListener("dragover", (e) => {
    if ([...(e.dataTransfer?.types || [])].includes("Files")) {
      e.preventDefault();
      stage.classList.add("over");
    }
  });
  stage.addEventListener("dragleave", () => stage.classList.remove("over"));
  stage.addEventListener("drop", (e) => {
    stage.classList.remove("over");
    const fs = imageFiles(e.dataTransfer);
    if (fs.length) {
      e.preventDefault();
      e.stopPropagation();
      load(fs);
    }
  });

  const toggleAll = () => {
    const all = o.lines.length && o.lines.every((l) => l.sel);
    for (const l of o.lines) l.sel = !all;
    update();
  };
  allBtn.onclick = toggleAll;
  fullAll.onclick = toggleAll;
  openBtn.onclick = () => openFile();
  pasteBtn.onclick = () => pasteImage();
  const use = () => {
    const text = buildText();
    // Espera a leitura das duas imagens, para a frase não ir pela metade
    if (!text || o.shots.some((sh) => sh.reading)) return;
    close();
    putTextInEditor(text);
  };
  useBtn.onclick = use;
  fullUse.onclick = use;

  async function openFile() {
    const r = await rf.ocrOpen();
    if (!r) return;
    if (r.error) return pill(r.error);
    if (r.more) pill("São no máximo duas imagens: usei as duas primeiras");
    load(r.images);
  }

  async function pasteImage() {
    const r = await rf.clipboardImage();
    if (!r) return pill("Nenhuma imagem copiada. Tire um print ou copie uma imagem primeiro.");
    load([r]);
  }

  function buildText() {
    return joinPhotos(o.shots.map((sh) => sh.lines.filter((l) => l.sel).map((l) => l.text)), o.merge);
  }

  function drawBoxes() {
    canvas.querySelectorAll(".box").forEach((b) => b.remove());
    o.lines.forEach((l, i) => {
      const pad = Math.max(3, l.box.h * 0.18);
      const b = h("div", {
        class: "box",
        "data-i": String(i),
        title: l.text,
        style: `left:${l.box.x - pad}px;top:${l.box.y - pad}px;width:${l.box.w + pad * 2}px;height:${l.box.h + pad * 2}px;animation-delay:${Math.min(i, 20) * 35}ms`,
      });
      canvas.append(b);
    });
  }

  function update() {
    const total = o.lines.length;
    const n = o.lines.filter((l) => l.sel).length;
    const allSel = total > 0 && n === total;
    canvas.querySelectorAll(".box").forEach((b) => b.classList.toggle("sel", !!o.lines[+b.dataset.i]?.sel));
    const info = total === 0 ? (o.w ? (o.reading ? "Lendo o texto…" : "Nenhuma linha de texto") : "Nenhuma imagem") : null;
    const two = o.shots.length > 1;
    const which = two ? `Imagem ${o.i + 1}: ` : "";
    if (info) selInfo.textContent = two ? which + info.toLowerCase() : info;
    else selInfo.replaceChildren(which, h("b", { text: `${n} de ${total}` }), total === 1 ? " linha selecionada" : " linhas selecionadas");
    fullCount.replaceChildren(...selInfo.cloneNode(true).childNodes);
    allBtn.hidden = total === 0;
    fullAll.hidden = total === 0;
    allBtn.textContent = allSel ? "Limpar seleção" : "Selecionar tudo";
    fullAll.textContent = allBtn.textContent;
    lines.replaceChildren(
      ...o.lines.map((l, i) => {
        const r = h("div", { class: `line-row ${l.sel ? "sel" : ""}`, role: "checkbox", "aria-checked": String(l.sel), tabindex: "0", style: `animation-delay:${Math.min(i, 15) * 25}ms` }, checkMark(l.sel), h("span", { text: l.text }));
        r.style.animation = o.listShown ? "none" : "";
        const flip = () => {
          l.sel = !l.sel;
          update();
          lines.children[i]?.focus();
        };
        r.addEventListener("click", flip);
        r.addEventListener("keydown", (e) => {
          if (e.key === " " || e.key === "Enter") {
            e.preventDefault();
            e.stopPropagation();
            flip();
          }
        });
        const box = () => canvas.querySelector(`.box[data-i="${i}"]`);
        r.addEventListener("mouseenter", () => box()?.style.setProperty("border-color", "#ffd166"));
        r.addEventListener("mouseleave", () => box()?.style.removeProperty("border-color"));
        return r;
      }),
    );
    if (o.lines.length) o.listShown = true;
    const text = buildText();
    preview.textContent = text || "Nenhum texto selecionado";
    preview.classList.toggle("none", !text);
    useBtn.disabled = fullUse.disabled = !text || o.shots.some((sh) => sh.reading);
    photoBar.hidden = !two && !o.w;
    addBtn.hidden = two;
    tabs.forEach((b, n) => {
      b.hidden = !two;
      b.classList.toggle("on", n === o.i);
      b.setAttribute("aria-pressed", String(n === o.i));
    });
    swapBtn.hidden = !two || o.shots.some((sh) => !sh.w);
    removeBtn.hidden = !two;
  }

  /** Abre o lugar da segunda imagem, para arrastar, colar ou abrir. */
  function addSecond() {
    if (o.shots.length > 1) return;
    o.shots.push(newShot());
    o.i = 1;
    display();
    openBtn.focus();
  }

  function showShot(n) {
    if (n === o.i || !o.shots[n]) return;
    o.i = n;
    display();
  }

  function swapShots() {
    o.shots.reverse();
    o.i = 1 - o.i;
    update();
  }

  /** Tira a imagem que está na tela e mostra a outra. */
  function removeShot() {
    if (o.shots.length < 2) return;
    const [gone] = o.shots.splice(o.i, 1);
    o.i = 0;
    display();
    if (gone.url) URL.revokeObjectURL(gone.url);
  }

  /** Põe na tela a imagem escolhida, do jeito que ela está (lendo, pronta ou ainda sem imagem). */
  function display() {
    const sh = o.shot;
    const second = o.i === 1;
    dropTitle.textContent = second ? "Agora a segunda imagem: a continuação da legenda" : "Escolha uma imagem com texto em inglês";
    dropText.textContent = second
      ? `Arraste para cá, cole com ${MOD()}+V ou abra um arquivo. O texto dela completa a frase da primeira.`
      : `Arraste a imagem para cá, cole com ${MOD()}+V (por exemplo, um print da tela do vídeo) ou abra um arquivo. Se a legenda continua em outra cena, dá para usar duas imagens. Funciona sem internet.`;
    stage.classList.toggle("empty", !sh.w);
    canvas.hidden = !sh.w;
    tools.hidden = !sh.w;
    canvas.querySelector(".scanline")?.remove();
    if (sh.w) {
      img.src = sh.url;
      for (const e of [canvas, img]) {
        e.style.width = `${sh.w}px`;
        e.style.height = `${sh.h}px`;
      }
      if (sh.reading) canvas.append(h("div", { class: "scanline" }));
    } else img.removeAttribute("src");
    o.listShown = false;
    drawBoxes();
    fit(false);
    update();
    if (sh.reading) setMsg("Lendo o texto…", true);
    else if (sh.error) setMsg(sh.error);
    else if (sh.w && !sh.lines.length) setMsg("Nenhuma linha de texto encontrada");
    else setMsg("");
  }

  /** Abre uma imagem no lugar da que está na tela, ou duas de uma vez (a mais antiga é o começo da legenda). */
  async function load(srcs) {
    if (srcs.length < 2) return loadInto(o.shot, srcs[0]);
    const time = (x) => x.time || x.lastModified || 0;
    const two = srcs.slice(0, 2);
    if (srcs.length > 2) pill("São no máximo duas imagens: usei as duas primeiras");
    if (time(two[0]) && time(two[1])) two.sort((a, b) => time(a) - time(b));
    for (const sh of o.shots) if (sh.url) URL.revokeObjectURL(sh.url);
    o.shots = two.map(newShot);
    o.i = 0;
    display();
    const [a, b] = o.shots;
    await loadInto(a, two[0]);
    await loadInto(b, two[1]);
  }

  async function loadInto(sh, src) {
    const seq = ++sh.seq;
    const stale = () => seq !== sh.seq || !ocrUI || !o.shots.includes(sh);
    let bytes;
    try {
      if (src instanceof File) {
        if (src.size > 40 * 1024 * 1024) return pill("Imagem grande demais (máximo 40 MB)");
        bytes = new Uint8Array(await src.arrayBuffer());
      } else bytes = src.bytes instanceof Uint8Array ? src.bytes : new Uint8Array(src.bytes);
    } catch {
      return pill("Não deu para abrir a imagem");
    }
    const url = URL.createObjectURL(new Blob([bytes]));
    const probe = new Image();
    probe.src = url;
    try {
      await probe.decode();
    } catch {
      URL.revokeObjectURL(url);
      if (!stale()) pill("Não deu para abrir a imagem");
      return;
    }
    if (stale()) return URL.revokeObjectURL(url);
    const old = sh.url;
    Object.assign(sh, { url, w: probe.naturalWidth, h: probe.naturalHeight, lines: [], reading: true, error: "" });
    if (sh === o.shot) {
      display();
      if (anim()) canvas.animate([{ opacity: 0, transform: `translate(${o.tx}px, ${o.ty + 12}px) scale(${o.s * 0.97})` }, { opacity: 1, transform: canvas.style.transform }], { duration: 380, easing: "cubic-bezier(0.2,0.8,0.2,1)" });
    } else update();
    if (old) URL.revokeObjectURL(old);
    // Os pontos da imagem vão prontos para o leitor; uma foto enorme vai menor (as letras continuam legíveis)
    const k = Math.min(1, 2600 / Math.max(sh.w, sh.h));
    const cv = new OffscreenCanvas(Math.max(1, Math.round(sh.w * k)), Math.max(1, Math.round(sh.h * k)));
    const g = cv.getContext("2d");
    g.fillStyle = "#fff";
    g.fillRect(0, 0, cv.width, cv.height);
    g.drawImage(probe, 0, 0, cv.width, cv.height);
    const r = await rf.ocrRead({ data: g.getImageData(0, 0, cv.width, cv.height).data, w: cv.width, h: cv.height });
    if (stale()) return;
    sh.reading = false;
    if (r?.error) sh.error = r.error;
    else {
      sh.lines = (r.lines || []).map((l) => ({ ...l, box: { x: l.box.x / k, y: l.box.y / k, w: l.box.w / k, h: l.box.h / k }, sel: false }));
      preselect(sh.lines, sh.h);
    }
    if (sh !== o.shot) return update();
    canvas.querySelector(".scanline")?.remove();
    drawBoxes();
    update();
    if (sh.error) setMsg(sh.error);
    else setMsg(sh.lines.length ? "Clique nos textos para escolher · role para ampliar" : "Nenhuma linha de texto encontrada", false, sh.lines.length ? 3200 : 0);
  }

  const onResize = () => o.fitted && fit(false);
  window.addEventListener("resize", onResize);

  function close() {
    if (!ocrUI) return;
    ocrUI = null;
    dropLayer(layer);
    window.removeEventListener("resize", onResize);
    removeAnimated(el, () => o.shots.forEach((sh) => sh.url && URL.revokeObjectURL(sh.url)));
  }

  ocrUI = {
    load,
    openFile,
    pasteImage,
    onKey(e) {
      const mod = e.ctrlKey || e.metaKey;
      if (e.target.closest?.("input, select, textarea")) return false;
      if (mod && e.key.toLowerCase() === "a" && o.lines.length) {
        toggleAll();
        return true;
      }
      if (mod && e.key.toLowerCase() === "o") {
        openFile();
        return true;
      }
      if (!mod && e.key === "Enter" && !e.target.closest?.(".line-row, button")) {
        use();
        return true;
      }
      if (!mod && (e.key === "f" || e.key === "F") && o.w) {
        setFull(!o.full);
        return true;
      }
      if (!mod && e.key === "0" && o.w) {
        fit(true);
        return true;
      }
      return false;
    },
  };
  display();
  if (srcs.length) load(srcs);
  else openBtn.focus();
}

// =====================================================================
// Teclado, colar e arrastar (janela toda)
// =====================================================================

function isTyping(el) {
  return !!el?.closest?.("input, select, textarea, [contenteditable='true']");
}

document.addEventListener(
  "keydown",
  (e) => {
    if (lockEl) {
      if (!lockEl._entry.onKey(e) && !(e.key === "Tab")) e.preventDefault();
      e.stopPropagation();
      return;
    }
    const mod = e.ctrlKey || e.metaKey;
    const top = topLayer();
    if (e.key === "Escape") {
      if (top) {
        e.preventDefault();
        e.stopPropagation();
        top.close();
      } else if (document.activeElement === ui.textbox && editor.isEmpty()) {
        setOpen(false);
      }
      return;
    }
    if (top?.kind === "ocr" && ocrUI?.onKey(e)) {
      e.preventDefault();
      return;
    }
    if (mod && !e.altKey && e.key === ",") {
      e.preventDefault();
      openSettings();
      return;
    }
    if (top && top.kind !== "pop" && top.kind !== "menu") return;
    if (mod && !e.altKey && !e.shiftKey && e.key.toLowerCase() === "o") {
      e.preventDefault();
      openOcr();
    } else if (mod && !e.altKey && e.key.toLowerCase() === "f") {
      e.preventDefault();
      ui.search.focus();
      ui.search.select();
    } else if (mod && !e.altKey && !e.shiftKey && e.key.toLowerCase() === "t") {
      e.preventDefault();
      trainDialog();
    } else if (mod && !e.altKey && !e.shiftKey && e.key.toLowerCase() === "l") {
      e.preventDefault();
      if (S.lock.enabled) rf.lockNow();
      else pill("Ligue o bloqueio nas configurações primeiro", "lock");
    } else if (mod && !e.altKey && e.key.toLowerCase() === "n") {
      e.preventDefault();
      setOpen(true, true);
    } else if (!mod && !e.altKey && e.key.length === 1 && e.key !== " " && !isTyping(e.target)) {
      // Começar a digitar em qualquer lugar escreve no editor
      if (!editorOpen) setOpen(true, false);
      editor.focus(true);
    }
  },
  true,
);

document.addEventListener("paste", (e) => {
  if (lockEl) return;
  const files = imageFiles(e.clipboardData);
  const hasText = !!e.clipboardData?.getData("text/plain");
  const top = topLayer();
  if (top?.kind === "ocr") {
    if (files[0] && !isTyping(e.target)) {
      e.preventDefault();
      ocrUI?.load(files);
    }
    return;
  }
  if (top && top.kind !== "pop" && top.kind !== "menu") return;
  if (files[0] && (!hasText || !isTyping(e.target))) {
    e.preventDefault();
    openOcr(files);
  } else if (hasText && !isTyping(e.target)) {
    e.preventDefault();
    putTextInEditor(e.clipboardData.getData("text/plain"));
  }
});

window.addEventListener("dragover", (e) => {
  if ([...(e.dataTransfer?.types || [])].includes("Files")) e.preventDefault();
});
window.addEventListener("drop", (e) => {
  const files = imageFiles(e.dataTransfer);
  if (!e.dataTransfer?.types?.includes("Files")) return;
  e.preventDefault();
  ui.editorCard?.classList.remove("drop");
  if (lockEl) return;
  if (files.length) openOcr(files);
  else pill("Arraste uma imagem (PNG, JPG…) para ler o texto");
});

// =====================================================================
// Início
// =====================================================================

async function boot() {
  const st = await rf.state();
  Object.assign(S, st);
  applyAnimClass();
  reduceMotion.addEventListener?.("change", applyAnimClass);
  buildMain();
  renderPin();
  renderSyncButton();
  refreshCounters();
  renderList("boot");
  renderTranslate();
  renderTts(true);
  if (S.draft) {
    editor.setContent(S.draft);
    setOpen(true, false);
  } else setOpen(innerWidth >= 900, false);
  updateEditorMeta();
  if (S.locked) showLock();
  // No próximo quadro; com a janela minimizada (aberta pelo Windows ao ligar) não há quadros,
  // então um relógio garante que o app fica pronto do mesmo jeito.
  let booted = false;
  const finishBoot = () => {
    if (booted) return;
    booted = true;
    appEl.classList.remove("booting");
    appEl.removeAttribute("aria-busy");
    if (!S.locked && editorOpen) editor.focus(true);
  };
  requestAnimationFrame(finishBoot);
  setTimeout(finishBoot, 400);

  rf.on("data", (d) => {
    if (d.phrases) S.phrases = d.phrases;
    if (d.settings) S.settings = d.settings;
    applyAnimClass();
    renderPin();
    ui.aiSwitch.input.checked = !!S.settings.aiEnabled;
    refreshAll(true);
    renderTts();
    settingsUI?.refresh();
    train?.refresh();
  });
  rf.on("sync", (d) => {
    S.sync = { ...S.sync, status: d.status, lastSyncAt: d.lastSyncAt, lastError: d.lastError };
    renderSyncButton();
  });
  rf.on("send-text", (text) => {
    if (lockEl) {
      pendingSent = text;
      return;
    }
    if (ocrUI) topLayer()?.close();
    putTextInEditor(text);
  });
  rf.on("gpt", (d) => {
    if (!trProgress) return;
    if (d.done >= 0) trProgress = d;
    renderTranslate();
  });
  // Tradução linha a linha automática de uma frase nova: a frase fica "carregando" até a tradução chegar
  rf.on("gpt-auto", (d) => {
    for (const id of d.ids || []) cards.get(id)?.classList.toggle("loading-audio", !!d.busy);
    if (d.busy) return;
    // Vai tentar de novo sozinho: um aviso só, na primeira vez
    if (d.waiting && !d.keyProblem) {
      if (d.first && d.error) pill(enOn() ? "A frase nova ainda não tem a explicação em inglês · o app tenta de novo sozinho" : "A frase nova ainda não foi traduzida · o app tenta de novo sozinho", "translate");
    } else if (d.error && (!d.waiting || d.first)) gptError(d, enOn() ? "explicar a frase nova" : "traduzir a frase nova");
    else if (d.failed) pill(enOn() ? `A explicação da frase nova não veio · clique com o botão direito nela → ${EN_KINDS[enOn()].name}` : "A tradução linha a linha da frase nova não veio · clique com o botão direito nela → Tradução linha a linha", "translate");
  });
  rf.on("tts", (d) => {
    if (!ttsProgress) return;
    if (d.done >= 0) ttsProgress = d;
    renderTts();
    trainTtsProgress(d);
  });
  rf.on("lock", () => showLock());
  rf.on("update", (r) => showUpdate(r));

  // Virada do dia: data e contadores
  let day = todayLabel();
  setInterval(() => {
    if (todayLabel() !== day) {
      day = todayLabel();
      refreshCounters();
    }
  }, 30_000);
}

boot();
