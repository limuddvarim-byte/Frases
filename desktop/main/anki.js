// Envio das frases ao Anki: um pacote .apkg com um card por frase (Front = a frase com a formatação e o
// áudio do ElevenLabs no fim; Back = a tradução), que o próprio Anki importa. O formato é o do Anki antigo
// (um banco SQLite dentro de um zip), que todas as versões abrem. O Android faz igual (AnkiPackage.java).
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import zlib from "node:zlib";
import { DatabaseSync } from "node:sqlite";
import { RichText, css, escapeHtml } from "../renderer/lib/richtext.mjs";
import { alignChunks, placePieces, wholeTranslation } from "../renderer/lib/gloss.mjs";
import { markSegments, plainExample } from "../renderer/lib/examples.mjs";

// Sempre os mesmos (e iguais aos do Android): enviar de novo atualiza os cards em vez de duplicar
export const DECK = "Rascunho de Frases";
export const DECK_ID = 1735700400001;
export const MODEL_ID = 1735700400002;
/** O texto da frase em cima de um marca-texto (as cores são claras, também no modo noturno do Anki). */
const INK = "rgb(22, 24, 29)";
export const CARD_CSS = ".card {\n  font-family: arial;\n  font-size: 20px;\n  text-align: center;\n  color: black;\n  background-color: white;\n}\n";

/** A frase em HTML, com a formatação do app (negrito, itálico, sublinhado, riscado, cores e tamanho); marks = [[a, b]]: o que também vai destacado. */
export function frontHtml(content, marks = []) {
  const rt = RichText.decode(content);
  for (const [a, b] of marks) {
    rt.setAttr("b", a, b, true);
    rt.setAttr("u", a, b, true);
  }
  let html = "";
  for (const r of rt.runs()) {
    const s = r.style;
    let t = escapeHtml(r.text).replace(/\n/g, "<br>");
    if (s.x) t = `<s>${t}</s>`;
    if (s.u) t = `<u>${t}</u>`;
    if (s.i) t = `<i>${t}</i>`;
    if (s.b) t = `<b>${t}</b>`;
    const st = [];
    if (s.fg || s.bg) st.push(`color: ${s.fg ? css(s.fg) : INK}`);
    if (s.bg) st.push(`background-color: ${css(s.bg)}`);
    if (Math.abs(s.sz - 1) > 0.001) st.push(`font-size: ${Math.round(s.sz * 100)}%`);
    html += st.length ? `<span style="${st.join("; ")}">${t}</span>` : t;
  }
  return html.trim();
}

/** Onde ficam as expressões na frase em inglês: [[a, b]], sem a pontuação das pontas. */
export function expressionMarks(content, chunks) {
  const text = RichText.decode(content).text;
  const out = [];
  for (const s of alignChunks(text, chunks) || []) {
    if (!s.x) continue;
    let { start: a, end: b } = s;
    while (a < b && !/[\p{L}\p{N}]/u.test(text[a])) a++;
    while (b > a && !/[\p{L}\p{N}]/u.test(text[b - 1])) b--;
    if (a < b) out.push([a, b]);
  }
  return out;
}

const strong = (t) => `<b><u>${escapeHtml(t)}</u></b>`;

/** A tradução em HTML, com o português de cada expressão também em negrito e sublinhado. */
export function backHtml(chunks) {
  const blocks = (chunks || []).filter((c) => c && c.t === undefined);
  const t = wholeTranslation(chunks);
  // Traduções antigas, sem a frase natural: o português de cada bloco
  if (!t) return blocks.map((c) => [String(c.p || "").trim(), c.x]).filter(([p]) => p).map(([p, x]) => (x && /[\p{L}\p{N}]/u.test(p) ? strong(p) : escapeHtml(p))).join(" ");
  const spans = (placePieces(chunks)?.blocks || []).flatMap((b, i) => (blocks[i].x ? b.spans : [])).sort((x, y) => x.a - y.a);
  let html = "", cur = 0;
  for (const s of spans) {
    html += escapeHtml(t.slice(cur, s.a)) + strong(t.slice(s.a, s.b));
    cur = s.b;
  }
  return html + escapeHtml(t.slice(cur));
}

/** O card de uma frase traduzida: {guid, front, back}. audio = o nome do mp3 no Anki ("" = sem áudio). */
export function cardOf(p, audio = "") {
  return { guid: p.id, front: frontHtml(p.content, expressionMarks(p.content, p.tr)) + (audio ? ` [sound:${audio}]` : ""), back: backHtml(p.tr) };
}

const sha1 = (s) => crypto.createHash("sha1").update(s).digest("hex");

/**
 * O card de um exemplo de uso: na frente, o exemplo com a expressão em negrito ou sublinhada e o áudio; atrás,
 * a expressão com a transcrição fonética e a classe ("adjective") e, embaixo, a definição em inglês. e = {term, ex, c, p, d}; mark = "b" ou "u".
 */
export function exampleCard(e, mark, audio) {
  const tag = mark === "b" ? "b" : "u";
  const front = markSegments(e.ex, e.term).map((s) => (s.m ? `<${tag}>${escapeHtml(s.t)}</${tag}>` : escapeHtml(s.t))).join("");
  const head = `<div><b>${escapeHtml(e.term)}</b>${e.p ? ` <span style="color: rgb(120, 126, 138)">${escapeHtml(e.p)}</span>` : ""}${e.c ? ` <i style="color: rgb(120, 126, 138)">${escapeHtml(e.c)}</i>` : ""}</div>`;
  return {
    // O mesmo exemplo é sempre o mesmo card, nos dois apps
    guid: `ex-${sha1(`${e.term.toLowerCase()}\x1f${plainExample(e.ex)}`).slice(0, 20)}`,
    front: `${front} [sound:${audio}]`,
    back: `${head}<div style="margin-top: 10px">${escapeHtml(e.d)}</div>`,
  };
}

/** O nome do baralho como o Anki aceita ("" ou inválido = o do app). "Inglês::Frases" é um sub-baralho. */
export function cleanDeck(name) {
  const parts = String(name ?? "").replace(/[\s"\x00-\x1f]+/g, " ").split("::").map((p) => p.trim()).filter(Boolean);
  return parts.join("::").slice(0, 100).trim() || DECK;
}

/** O número do baralho: o Anki junta pelo nome, mas cada nome precisa do seu. */
export const deckId = (name) => (name === DECK ? DECK_ID : name === "Default" ? 1 : 1600000000000 + parseInt(sha1(name.toLowerCase()).slice(0, 9), 16));

/**
 * Quando cada card mudou, em segundos: o Anki só troca o card que já tem por um mais novo. Um card igual ao do
 * último envio fica com a mesma hora, e o que a pessoa mudou nele dentro do Anki continua. sent = {guid: [resumo, hora]}.
 */
export function stampCards(cards, sent, nowSec) {
  const next = { ...sent };
  const out = cards.map((c) => {
    const sig = sha1(`${c.front}\x1f${c.back}`).slice(0, 16);
    const old = sent?.[c.guid];
    const mod = old && old[0] === sig ? old[1] : Math.max(nowSec, (old?.[1] || 0) + 1);
    next[c.guid] = [sig, mod];
    return { ...c, mod };
  });
  return { cards: out, sent: next };
}

const SCHEMA = `
CREATE TABLE col (id integer primary key, crt integer not null, mod integer not null, scm integer not null, ver integer not null, dty integer not null, usn integer not null, ls integer not null, conf text not null, models text not null, decks text not null, dconf text not null, tags text not null);
CREATE TABLE notes (id integer primary key, guid text not null, mid integer not null, mod integer not null, usn integer not null, tags text not null, flds text not null, sfld integer not null, csum integer not null, flags integer not null, data text not null);
CREATE TABLE cards (id integer primary key, nid integer not null, did integer not null, ord integer not null, mod integer not null, usn integer not null, type integer not null, queue integer not null, due integer not null, ivl integer not null, factor integer not null, reps integer not null, lapses integer not null, left integer not null, odue integer not null, odid integer not null, flags integer not null, data text not null);
CREATE TABLE revlog (id integer primary key, cid integer not null, usn integer not null, ease integer not null, ivl integer not null, lastIvl integer not null, factor integer not null, time integer not null, type integer not null);
CREATE TABLE graves (usn integer not null, oid integer not null, type integer not null);
CREATE INDEX ix_notes_usn ON notes (usn);
CREATE INDEX ix_cards_usn ON cards (usn);
CREATE INDEX ix_revlog_usn ON revlog (usn);
CREATE INDEX ix_cards_nid ON cards (nid);
CREATE INDEX ix_cards_sched ON cards (did, queue, due);
CREATE INDEX ix_revlog_cid ON revlog (cid);
CREATE INDEX ix_notes_csum ON notes (csum);
`;

const field = (name, ord) => ({ name, ord, sticky: false, rtl: false, font: "Arial", size: 20, media: [] });
const deck = (id, name) => ({ id, name, mod: 0, usn: 0, desc: "", dyn: 0, collapsed: false, browserCollapsed: false, conf: 1, extendNew: 10, extendRev: 50, newToday: [0, 0], revToday: [0, 0], lrnToday: [0, 0], timeToday: [0, 0] });

/** As quatro configurações do banco (JSON), como o Anki espera. */
export function collectionJson(deckName = DECK) {
  const model = {
    id: MODEL_ID, name: DECK, type: 0, mod: 1735700400, usn: -1, sortf: 0, did: DECK_ID, tags: [], vers: [], css: CARD_CSS,
    flds: [field("Front", 0), field("Back", 1)],
    // Só a frase na frente e só a tradução atrás, sem nenhuma linha a mais
    tmpls: [{ name: "Card 1", ord: 0, qfmt: "{{Front}}", afmt: "{{Back}}", bqfmt: "", bafmt: "", did: null }],
    req: [[0, "any", [0]]],
    latexPre: "\\documentclass[12pt]{article}\n\\special{papersize=3in,5in}\n\\usepackage{amssymb,amsmath}\n\\pagestyle{empty}\n\\setlength{\\parindent}{0in}\n\\begin{document}\n",
    latexPost: "\\end{document}",
  };
  return {
    conf: { activeDecks: [1], curDeck: 1, newSpread: 0, collapseTime: 1200, timeLim: 0, estTimes: true, dueCounts: true, curModel: String(MODEL_ID), nextPos: 1, sortType: "noteFld", sortBackwards: false, addToCur: true },
    models: { [MODEL_ID]: model },
    decks: { 1: deck(1, "Default"), [deckId(deckName)]: deck(deckId(deckName), deckName) },
    dconf: {
      1: {
        id: 1, name: "Default", mod: 0, usn: 0, maxTaken: 60, autoplay: true, timer: 0, replayq: true,
        new: { bury: true, delays: [1, 10], initialFactor: 2500, ints: [1, 4, 7], order: 1, perDay: 20, separate: true },
        rev: { bury: true, ease4: 1.3, fuzz: 0.05, ivlFct: 1, maxIvl: 36500, minSpace: 1, perDay: 200 },
        lapse: { delays: [10], leechAction: 0, leechFails: 8, minInt: 1, mult: 0 },
      },
    },
  };
}

/** O primeiro campo sem HTML (é por ele que o Anki ordena e acha repetidos). */
const sortField = (html) => html.replace(/<br>/g, " ").replace(/<[^>]*>/g, "").replace(/&lt;/g, "<").replace(/&gt;/g, ">").replace(/&quot;/g, '"').replace(/&#39;/g, "'").replace(/&amp;/g, "&");

function collectionBytes(cards, dir, now, deckName) {
  const file = path.join(dir, `colecao-${process.pid}-${now}.anki2`);
  const db = new DatabaseSync(file);
  try {
    db.exec("PRAGMA journal_mode = MEMORY; BEGIN");
    db.exec(SCHEMA);
    const c = collectionJson(deckName);
    const did = deckId(deckName);
    db.prepare("INSERT INTO col VALUES (1, ?, ?, ?, 11, 0, 0, 0, ?, ?, ?, ?, '{}')").run(Math.floor(now / 1000), now, now, JSON.stringify(c.conf), JSON.stringify(c.models), JSON.stringify(c.decks), JSON.stringify(c.dconf));
    const note = db.prepare("INSERT INTO notes VALUES (?, ?, ?, ?, -1, '', ?, ?, ?, 0, '')");
    const card = db.prepare("INSERT INTO cards VALUES (?, ?, ?, 0, ?, -1, 0, 0, ?, 0, 0, 0, 0, 0, 0, 0, 0, '')");
    cards.forEach((x, i) => {
      const id = now + i;
      const sf = sortField(x.front);
      note.run(id, x.guid, MODEL_ID, x.mod, `${x.front}\x1f${x.back}`, sf, parseInt(sha1(sf).slice(0, 8), 16));
      card.run(id, id, did, x.mod, i + 1);
    });
    db.exec("COMMIT");
  } finally {
    db.close();
  }
  try {
    return fs.readFileSync(file);
  } finally {
    fs.rmSync(file, { force: true });
  }
}

/** Um zip simples: [nome, bytes]. Os mp3 vão sem comprimir (já são comprimidos). */
export function zip(files) {
  const parts = [], dir = [];
  let at = 0;
  for (const [name, data, deflate] of files) {
    const n = Buffer.from(name, "utf8");
    const body = deflate ? zlib.deflateRawSync(data) : data;
    const h = Buffer.alloc(30);
    h.writeUInt32LE(0x04034b50, 0);
    h.writeUInt16LE(20, 4);
    h.writeUInt16LE(0x0800, 6);
    h.writeUInt16LE(deflate ? 8 : 0, 8);
    h.writeUInt16LE(0, 10);
    h.writeUInt16LE(0x21, 12);
    h.writeUInt32LE(zlib.crc32(data), 14);
    h.writeUInt32LE(body.length, 18);
    h.writeUInt32LE(data.length, 22);
    h.writeUInt16LE(n.length, 26);
    const d = Buffer.alloc(46);
    d.writeUInt32LE(0x02014b50, 0);
    d.writeUInt16LE(20, 4);
    h.copy(d, 6, 4, 30);
    d.writeUInt32LE(at, 42);
    parts.push(h, n, body);
    dir.push(d, n);
    at += h.length + n.length + body.length;
  }
  const central = Buffer.concat(dir);
  const end = Buffer.alloc(22);
  end.writeUInt32LE(0x06054b50, 0);
  end.writeUInt16LE(files.length, 8);
  end.writeUInt16LE(files.length, 10);
  end.writeUInt32LE(central.length, 12);
  end.writeUInt32LE(at, 16);
  return Buffer.concat([...parts, central, end]);
}

/**
 * O pacote do Anki. cards: [{guid, front, back, mod}]; media: Map do nome do mp3 para os bytes. dir é onde o
 * banco temporário é criado.
 */
export function buildPackage(cards, media, dir, now = Date.now(), deckName = DECK) {
  const files = [["collection.anki2", collectionBytes(cards, dir, now, deckName), true]];
  const names = {};
  [...media].forEach(([name, bytes], i) => {
    names[i] = name;
    files.push([String(i), bytes, false]);
  });
  files.push(["media", Buffer.from(JSON.stringify(names), "utf8"), true]);
  return zip(files);
}

// ---------- Os baralhos que a pessoa já tem ----------

/** As pastas em que o Anki guarda as coleções neste computador. */
function ankiBases() {
  if (process.env.RF_ANKI_DIR) return [process.env.RF_ANKI_DIR]; // só nos testes automáticos
  const home = os.homedir();
  return [
    process.env.ANKI_BASE,
    process.platform === "win32" && process.env.APPDATA && path.join(process.env.APPDATA, "Anki2"),
    process.platform === "darwin" && path.join(home, "Library", "Application Support", "Anki2"),
    process.platform === "linux" && path.join(process.env.XDG_DATA_HOME || path.join(home, ".local", "share"), "Anki2"),
  ].filter(Boolean);
}

/**
 * Os nomes dos baralhos do Anki instalado (o perfil usado por último), para escolher sem digitar. Lê uma cópia da
 * coleção: a original não é tocada, nem com o Anki aberto. Não achou ou não deu para ler: [] (dá para escrever o nome).
 */
export async function installedDecks(tmp) {
  let col = null;
  for (const base of ankiBases()) {
    for (const d of await fs.promises.readdir(base, { withFileTypes: true }).catch(() => [])) {
      const file = path.join(base, d.name, "collection.anki2");
      const st = d.isDirectory() && (await fs.promises.stat(file).catch(() => null));
      if (!st || st.size > 1e9) continue;
      const wal = await fs.promises.stat(`${file}-wal`).catch(() => null);
      const at = Math.max(st.mtimeMs, wal?.mtimeMs || 0);
      if (!col || at > col.at) col = { file, at, wal: !!wal };
    }
  }
  if (!col) return [];
  const copy = path.join(tmp, `baralhos-${process.pid}-${Date.now()}.anki2`);
  let db = null;
  try {
    await fs.promises.copyFile(col.file, copy);
    if (col.wal) await fs.promises.copyFile(`${col.file}-wal`, `${copy}-wal`);
    db = new DatabaseSync(copy);
    const table = db.prepare("SELECT count(*) n FROM sqlite_master WHERE type = 'table' AND name = 'decks'").get().n > 0;
    const names = table
      ? db.prepare("SELECT name FROM decks NOT INDEXED").all().map((r) => String(r.name).split("\x1f").join("::"))
      : Object.values(JSON.parse(db.prepare("SELECT decks FROM col").get().decks)).map((d) => String(d.name));
    return names.sort((a, b) => a.localeCompare(b));
  } catch {
    return [];
  } finally {
    db?.close();
    for (const end of ["", "-wal", "-shm"]) fs.rmSync(copy + end, { force: true });
  }
}
