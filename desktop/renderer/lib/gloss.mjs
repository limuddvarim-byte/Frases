// Tradução embaixo de cada bloco da frase (no azul do app, com as expressões em laranja), a frase
// natural e o "como entender" embaixo, o meaning em itálico e as contas do consumo do ChatGPT. As mesmas regras do app Android (Gloss.java).
import { RichText, escapeHtml } from "./richtext.mjs";

// Aspas e traços que o ChatGPT às vezes troca: contam como iguais
const SAME = { "’": "'", "‘": "'", "`": "'", "´": "'", "“": '"', "”": '"', "„": '"', "–": "-", "—": "-", "…": "." };

/** Texto comparável: minúsculas, aspas iguais e espaços juntos. Devolve o texto e de onde veio cada letra. */
function fold(s) {
  let out = "";
  const at = [];
  let space = false;
  for (let i = 0; i < s.length; i++) {
    const ch = s[i];
    if (/\s/.test(ch)) {
      if (!space && out) {
        out += " ";
        at.push(i);
      }
      space = true;
      continue;
    }
    space = false;
    out += (SAME[ch] || ch).toLowerCase();
    at.push(i);
  }
  if (out.endsWith(" ")) {
    out = out.slice(0, -1);
    at.pop();
  }
  return { out, at };
}

/**
 * Onde cada parte traduzida fica no texto da frase: [{start, end, p, x, l, i}], cobrindo a frase
 * inteira na ordem (l = ao pé da letra; i = qual bloco é, contando só os blocos). Null se o inglês das
 * partes não bater com a frase (aí a tradução vai inteira embaixo).
 */
export function alignChunks(text, chunks) {
  if (!text || !Array.isArray(chunks) || !chunks.length) return null;
  const F = fold(text);
  const marks = [];
  let cur = 0;
  let bi = -1;
  for (const c of chunks) {
    // A tradução da frase inteira não fica embaixo de nenhuma palavra
    if (c.t !== undefined) continue;
    bi++;
    const e = fold(String(c.e || "").replace(/\*\*/g, "")).out;
    if (!e) {
      // Parte sem inglês: a tradução vai junto da parte anterior
      if (marks.length && c.p) marks[marks.length - 1].p += ` ${c.p}`;
      continue;
    }
    const k = F.out.indexOf(e, cur);
    if (k < 0) return null;
    // Pulou palavras da frase: não serve
    if (/[\p{L}\p{N}]/u.test(F.out.slice(cur, k))) return null;
    marks.push({ k, p: String(c.p || ""), x: c.x ? 1 : 0, l: String(c.l || ""), i: bi });
    cur = k + e.length;
  }
  if (!marks.length || /[\p{L}\p{N}]/u.test(F.out.slice(cur))) return null;
  return marks.map((m, i) => ({
    start: i === 0 ? 0 : F.at[m.k],
    end: i + 1 < marks.length ? F.at[marks[i + 1].k] : text.length,
    p: m.p,
    x: m.x,
    l: m.l,
    i: m.i,
  }));
}

/** Só letras e números, em minúsculas: para comparar textos sem ligar para pontuação e espaços. */
const lettersOnly = (s) => String(s ?? "").toLowerCase().replace(/[^\p{L}\p{N}]+/gu, "");

/** A tradução natural da frase inteira, guardada junto das palavras ("" nas traduções antigas). */
export function wholeTranslation(chunks) {
  const w = (chunks || []).find((c) => c && c.t !== undefined);
  return w ? String(w.t || "").trim() : "";
}

/** A tradução inteira numa linha (quando as partes não se alinham com a frase). */
export function fullTranslation(chunks) {
  return wholeTranslation(chunks) || (chunks || []).filter((c) => c.t === undefined).map((c) => String(c.p || "").trim()).filter(Boolean).join(" ");
}

/**
 * A frase natural, embaixo de todos os blocos. Só aparece quando diz algo diferente do que já está
 * embaixo dos blocos (a mesma tradução duas vezes não ajuda).
 */
export function wholeLine(chunks) {
  const whole = wholeTranslation(chunks);
  if (!whole) return "";
  const joined = (chunks || []).filter((c) => c && c.t === undefined).map((c) => String(c.p || "")).join(" ");
  return lettersOnly(joined) === lettersOnly(whole) ? "" : whole;
}

/** HTML do "como entender" das partes difíceis (cinza-claro e itálico, embaixo da tradução). */
export function notesHtml(nt) {
  return (nt || []).map((n) => `<div class="nt-item"><b class="nt-w">${escapeHtml(n.w)}</b>: ${escapeHtml(n.d)}</div>`).join("");
}

/** "(pergunta)", "(passado)": a palavra não tem tradução e o português diz o papel dela. */
export const isRole = (p) => /^\([^()]+\)[\s.,!?;:…"'”’]*$/u.test(String(p || "").trim());

/** "—": o português não diz este bloco (como o "does" que abre uma pergunta). Sem letra nenhuma, também. */
export const isDash = (p) => !/[\p{L}\p{N}]/u.test(String(p ?? ""));

/**
 * As palavras de um texto: [{w, a, b}], com w em minúsculas e [a, b) onde ela fica no texto. O hífen
 * separa ("vê-las" = "vê" e "las": o "them" de "see them" é o "-las").
 */
function words(s) {
  const out = [];
  for (const m of String(s ?? "").matchAll(/[\p{L}\p{N}]+(?:['’][\p{L}\p{N}]+)*/gu)) {
    out.push({ w: m[0].normalize("NFC").toLowerCase().replace(/’/g, "'"), a: m.index, b: m.index + m[0].length });
  }
  return out;
}

/** Os pedaços da frase natural que um bloco traz: "Acho … não" são dois. */
export function pieceTexts(p) {
  return String(p ?? "")
    .split(/\s*(?:…|\.\.\.)\s*/u)
    .map((x) => x.trim())
    .filter((x) => /[\p{L}\p{N}]/u.test(x));
}

/**
 * Onde o português de cada bloco fica na frase natural. Devolve {t, blocks, all, reordered}: em
 * blocks, para cada bloco (na ordem), {dash, found, spans: [{a, b, rank}]}, com [a, b) o pedaço em t e
 * rank a posição dele na frase em português (1, 2, 3...). all = todo bloco que tem português achou o
 * seu pedaço; reordered = o português põe os pedaços em outra ordem que o inglês. Null sem frase natural.
 */
export function placePieces(chunks) {
  const t = wholeTranslation(chunks);
  const blocks = (chunks || []).filter((c) => c && c.t === undefined);
  if (!t || !blocks.length) return null;
  const T = words(t);
  const taken = new Array(T.length).fill(false);
  const res = blocks.map((c) => ({ dash: isDash(c.p) || isRole(c.p), found: true, spans: [] }));
  const todo = [];
  blocks.forEach((c, bi) => {
    if (res[bi].dash) return;
    const ps = pieceTexts(c.p);
    ps.forEach((x, pi) => todo.push({ bi, pi, w: words(x).map((y) => y.w) }));
  });
  // Os pedaços maiores primeiro: um pedaço curto ("que") não fica com palavras de um maior. Entre dois
  // lugares possíveis, o mais perto de onde o bloco está no inglês.
  todo.sort((x, y) => y.w.length - x.w.length || x.bi - y.bi || x.pi - y.pi);
  for (const q of todo) {
    const want = ((q.bi + 0.5) / blocks.length) * T.length - q.w.length / 2;
    let best = -1;
    for (let k = 0; k + q.w.length <= T.length; k++) {
      let ok = true;
      for (let j = 0; ok && j < q.w.length; j++) ok = !taken[k + j] && T[k + j].w === q.w[j];
      if (ok && (best < 0 || Math.abs(k - want) < Math.abs(best - want))) best = k;
    }
    if (best < 0) {
      res[q.bi].found = false;
      continue;
    }
    for (let j = 0; j < q.w.length; j++) taken[best + j] = true;
    res[q.bi].spans.push({ pi: q.pi, k: best, a: T[best].a, b: T[best + q.w.length - 1].b });
  }
  const all = res.every((r) => r.dash || r.found);
  const spans = [];
  for (const r of res) {
    if (!r.found) r.spans = [];
    r.spans.sort((x, y) => x.pi - y.pi);
    spans.push(...r.spans);
  }
  [...spans].sort((x, y) => x.k - y.k).forEach((s, i) => (s.rank = i + 1));
  const reordered = spans.some((s, i) => i > 0 && s.rank < spans[i - 1].rank);
  return {
    t,
    all,
    reordered,
    blocks: res.map((r) => ({ dash: r.dash, found: r.found, spans: r.spans.map((s) => ({ a: s.a, b: s.b, rank: s.rank })) })),
  };
}

/** A posição de um pedaço na frase em português: ① a ⑳, depois (21), (22)... */
export const rankMark = (n) => (n >= 1 && n <= 20 ? String.fromCodePoint(0x245f + n) : `(${n})`);

/**
 * O português embaixo de um bloco: "—" em cinza quando o português não diz o bloco; com a posição de
 * cada pedaço na frase em português (①, ②...) quando o português muda a ordem; e, nas expressões, a
 * tradução ao pé da letra numa linha cinza pequena.
 */
export function blockPtHtml(s, placed) {
  const p = String(s.p || "").trim();
  let pt;
  if (!s.x && isRole(p)) pt = `<span class="gp gn">${escapeHtml(p)}</span>`;
  else if (isDash(p)) pt = `<span class="gp gn gd">—</span>`;
  else {
    const at = placed && placed.all && placed.reordered ? placed.blocks[s.i] : null;
    const ps = pieceTexts(p);
    const body = at && at.spans.length === ps.length
      ? ps.map((x, k) => `${escapeHtml(x)}<span class="gord">${rankMark(at.spans[k].rank)}</span>`).join(" … ")
      : escapeHtml(p) || "&nbsp;";
    pt = `<span class="gp">${body}</span>`;
  }
  const l = String(s.l || "").trim();
  const lit = s.x && l && lettersOnly(l) !== lettersOnly(p) ? `<span class="glit">ao pé da letra: ${escapeHtml(l)}</span>` : "";
  return pt + lit;
}

/**
 * A frase natural embaixo de todos os blocos, com cada pedaço marcado com o bloco de onde vem (para
 * destacar os dois juntos). "" quando ela é igual ao que já está embaixo dos blocos.
 */
export function wholeHtml(chunks, placed) {
  const whole = wholeLine(chunks);
  if (!whole) return "";
  if (!placed || placed.t !== whole) return `<span class="gl-whole">${escapeHtml(whole)}</span>`;
  const marks = [];
  placed.blocks.forEach((b, i) => b.spans.forEach((x) => marks.push({ a: x.a, b: x.b, i })));
  marks.sort((x, y) => x.a - y.a);
  let html = "";
  let cur = 0;
  for (const m of marks) {
    if (m.a < cur) continue;
    html += escapeHtml(whole.slice(cur, m.a)) + `<span class="wp" data-b="${m.i}">${escapeHtml(whole.slice(m.a, m.b))}</span>`;
    cur = m.b;
  }
  return `<span class="gl-whole">${html}${escapeHtml(whole.slice(cur))}</span>`;
}

/** HTML da frase com a tradução embaixo de cada parte. */
export function glossHtml(content, chunks) {
  const rt = RichText.decode(content);
  const parts = alignChunks(rt.text, chunks);
  if (!parts) {
    const all = fullTranslation(chunks);
    return `<span class="gl-text" data-s="0">${rt.toHTML()}</span>${all ? `<span class="gl-full">${escapeHtml(all)}</span>` : ""}`;
  }
  const placed = placePieces(chunks);
  let html = "";
  for (const s of parts) {
    // Sem os espaços das pontas: o espaço entre as partes vem do próprio layout
    let a = s.start, b = s.end;
    while (a < b && /\s/.test(rt.text[a])) a++;
    while (b > a && /\s/.test(rt.text[b - 1])) b--;
    if (a === b) continue;
    const en = rt.slice(a, b).toHTML();
    // data-s: onde o inglês desta parte começa na frase (para o Selecionador de contexto); data-b: qual
    // bloco é (para destacar o pedaço dele na frase natural)
    html += `<span class="g${s.x ? " gx" : ""}" data-b="${s.i}"><span class="ge" data-s="${a}">${en}</span>${blockPtHtml(s, placed)}</span>`;
  }
  return html + wholeHtml(chunks, placed);
}

/** HTML do meaning: a expressão e a explicação em inglês, em itálico. */
export function meaningHtml(mn) {
  return (mn || [])
    .map((m) => {
      const ex = m.ex ? ` <span class="mn-ex">Example: “${escapeHtml(m.ex)}”</span>` : "";
      return `<div class="mn-item"><b class="mn-w">${escapeHtml(m.w)}</b>: ${escapeHtml(m.d)}${ex}</div>`;
    })
    .join("");
}

// ---------- Consumo do ChatGPT ----------

/** Preço médio por token quando ainda não há histórico: uma tradução gasta mais saída que entrada. */
const MIX_OUTPUT = 0.6;

/** Contas do consumo: tokens usados, dólares gastos, saldo que sobra e quanto ainda dá para usar. */
export function usageSummary(settings, price) {
  const u = settings?.gptUsage || {};
  const input = u.input || 0, output = u.output || 0, cached = u.cached || 0, cost = u.cost || 0;
  const tokens = input + output;
  const perToken = tokens >= 2000 && cost > 0
    ? cost / tokens
    : ((1 - MIX_OUTPUT) * price.input + MIX_OUTPUT * price.output) / 1e6;
  const perPhrase = u.phrases >= 3 && u.phrasesCost > 0 ? u.phrasesCost / u.phrases : perToken * 150;
  const balance = settings?.gptBalance || 0;
  const left = balance > 0 ? Math.max(0, balance - (settings.gptBalanceUsed || 0)) : null;
  return {
    input,
    output,
    cached,
    tokens,
    cost,
    calls: u.calls || 0,
    phrases: u.phrases || 0,
    since: u.since || 0,
    balance,
    left,
    tokensLeft: left == null ? null : Math.floor(left / perToken),
    phrasesLeft: left == null ? null : Math.floor(left / perPhrase),
  };
}

const NUM = new Intl.NumberFormat("pt-BR");

/** 1234567 → "1,2 milhão"; 45300 → "45,3 mil"; 812 → "812". */
export function fmtCount(n) {
  n = Math.max(0, Math.round(n || 0));
  if (n >= 1e9) return `${(n / 1e9).toLocaleString("pt-BR", { maximumFractionDigits: 1 })} ${n >= 2e9 ? "bilhões" : "bilhão"}`;
  if (n >= 1e6) return `${(n / 1e6).toLocaleString("pt-BR", { maximumFractionDigits: 1 })} ${n >= 2e6 ? "milhões" : "milhão"}`;
  if (n >= 1e4) return `${(n / 1e3).toLocaleString("pt-BR", { maximumFractionDigits: 1 })} mil`;
  return NUM.format(n);
}

/** Dólares: centavos quando dá, mais casas quando o valor é pequeno ("US$ 0,0042"). */
export function fmtUsd(v) {
  v = Math.max(0, v || 0);
  const digits = v === 0 || v >= 1 ? 2 : v >= 0.01 ? 3 : 4;
  return `US$ ${v.toLocaleString("pt-BR", { minimumFractionDigits: digits, maximumFractionDigits: digits })}`;
}
