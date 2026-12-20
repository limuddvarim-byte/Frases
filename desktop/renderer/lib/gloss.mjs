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
 * Onde cada parte traduzida fica no texto da frase: [{start, end, p, x}], cobrindo a frase inteira
 * na ordem. Null se o inglês das partes não bater com a frase (aí a tradução vai inteira embaixo).
 */
export function alignChunks(text, chunks) {
  if (!text || !Array.isArray(chunks) || !chunks.length) return null;
  const F = fold(text);
  const marks = [];
  let cur = 0;
  for (const c of chunks) {
    // A tradução da frase inteira não fica embaixo de nenhuma palavra
    if (c.t !== undefined) continue;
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
    marks.push({ k, p: String(c.p || ""), x: c.x ? 1 : 0 });
    cur = k + e.length;
  }
  if (!marks.length || /[\p{L}\p{N}]/u.test(F.out.slice(cur))) return null;
  return marks.map((m, i) => ({
    start: i === 0 ? 0 : F.at[m.k],
    end: i + 1 < marks.length ? F.at[marks[i + 1].k] : text.length,
    p: m.p,
    x: m.x,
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

/** HTML da frase com a tradução embaixo de cada parte. */
export function glossHtml(content, chunks) {
  const rt = RichText.decode(content);
  const parts = alignChunks(rt.text, chunks);
  if (!parts) {
    const all = fullTranslation(chunks);
    return `<span class="gl-text" data-s="0">${rt.toHTML()}</span>${all ? `<span class="gl-full">${escapeHtml(all)}</span>` : ""}`;
  }
  let html = "";
  for (const s of parts) {
    // Sem os espaços das pontas: o espaço entre as partes vem do próprio layout
    let a = s.start, b = s.end;
    while (a < b && /\s/.test(rt.text[a])) a++;
    while (b > a && /\s/.test(rt.text[b - 1])) b--;
    if (a === b) continue;
    const en = rt.slice(a, b).toHTML();
    const pt = escapeHtml(s.p.trim());
    // O papel da palavra (sem tradução) fica em cinza e itálico
    const gp = !s.x && isRole(s.p) ? "gp gn" : "gp";
    // data-s: onde o inglês desta parte começa na frase (para o Selecionador de contexto)
    html += `<span class="g${s.x ? " gx" : ""}"><span class="ge" data-s="${a}">${en}</span><span class="${gp}">${pt || "&nbsp;"}</span></span>`;
  }
  const whole = wholeLine(chunks);
  if (whole) html += `<span class="gl-whole">${escapeHtml(whole)}</span>`;
  return html;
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
