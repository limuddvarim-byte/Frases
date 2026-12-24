// Compara a frase original com a corrigida pela IA, palavra por palavra (o mesmo do WordDiff do Android),
// e aplica as trocas escolhidas mantendo a formatação.
import { RichText, PLAIN } from "./richtext.mjs";

const wordChar = (c) => /[\p{L}\p{N}'’]/u.test(c);

function tokens(s) {
  const out = [];
  let i = 0;
  while (i < s.length) {
    const c = s[i];
    let j = i + 1;
    if (wordChar(c)) while (j < s.length && wordChar(s[j])) j++;
    else if (/\s/.test(c)) while (j < s.length && /\s/.test(s[j])) j++;
    out.push({ start: i, end: j, text: s.slice(i, j) });
    i = j;
  }
  return out;
}

function make(a, b, i0, i1, j0, j1, origLen, corrLen) {
  const start = i0 < a.length ? a[i0].start : origLen;
  const end = i1 > i0 ? a[i1 - 1].end : start;
  let rep = "";
  for (let k = j0; k < j1; k++) rep += b[k].text;
  const rs = j0 < b.length ? b[j0].start : corrLen;
  const re = j1 > j0 ? b[j1 - 1].end : rs;
  return { start, end, replacement: rep, rs, re, kind: "" };
}

/** Trocas (posições no texto original) para chegar ao texto corrigido. */
export function diff(original, corrected) {
  const a = tokens(original), b = tokens(corrected);
  const n = a.length, m = b.length;
  const lcs = Array.from({ length: n + 1 }, () => new Int32Array(m + 1));
  for (let i = n - 1; i >= 0; i--) {
    for (let j = m - 1; j >= 0; j--) {
      lcs[i][j] = a[i].text === b[j].text ? lcs[i + 1][j + 1] + 1 : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
    }
  }
  const out = [];
  let i = 0, j = 0, ci = -1, cj = -1;
  while (i < n || j < m) {
    if (i < n && j < m && a[i].text === b[j].text) {
      if (ci >= 0) {
        out.push(make(a, b, ci, i, cj, j, original.length, corrected.length));
        ci = -1;
      }
      i++;
      j++;
    } else {
      if (ci < 0) {
        ci = i;
        cj = j;
      }
      if (j < m && (i >= n || lcs[i][j + 1] >= lcs[i + 1][j])) j++;
      else i++;
    }
  }
  if (ci >= 0) out.push(make(a, b, ci, i, cj, j, original.length, corrected.length));

  // Junta trocas separadas só por um espaço (ex.: "I m" -> "I'm")
  const merged = [];
  for (const c of out) {
    const p = merged[merged.length - 1];
    if (p) {
      const between = original.slice(p.end, c.start);
      if (between.length <= 2 && between.trim() === "") {
        merged[merged.length - 1] = { start: p.start, end: c.end, replacement: corrected.slice(p.rs, c.re), rs: p.rs, re: c.re, kind: "" };
        continue;
      }
    }
    merged.push(c);
  }
  return merged;
}

/**
 * Aplica as trocas no texto formatado. Um estilo que cobria pelo menos metade da palavra trocada passa a
 * cobrir a palavra nova inteira. Devolve o novo texto e as posições das palavras novas.
 */
export function apply(rich, changes) {
  const out = rich.clone();
  const sorted = [...changes].sort((x, y) => y.start - x.start);
  for (const c of sorted) {
    const len = c.end - c.start;
    let style;
    if (len > 0) {
      style = { ...PLAIN };
      for (const k of Object.keys(PLAIN)) {
        const counts = new Map();
        for (let p = c.start; p < c.end; p++) {
          const v = out.styleAt(p)[k];
          const key = typeof v === "number" ? Math.round(v * 1000) : v;
          counts.set(key, (counts.get(key) || 0) + 1);
        }
        for (let p = c.start; p < c.end; p++) {
          const v = out.styleAt(p)[k];
          const key = typeof v === "number" ? Math.round(v * 1000) : v;
          if (counts.get(key) * 2 >= len && v !== PLAIN[k]) {
            style[k] = v;
            break;
          }
        }
      }
    } else {
      // Inserção: só herda o que está dos dois lados
      style = { ...PLAIN };
      if (c.start > 0 && c.start < out.length) {
        const l = out.styleAt(c.start - 1), r = out.styleAt(c.start);
        for (const k of Object.keys(PLAIN)) if (l[k] === r[k]) style[k] = l[k];
      }
    }
    out.splice(c.start, c.end, c.replacement, style);
  }
  const ranges = [];
  let shift = 0;
  for (const c of [...sorted].reverse()) {
    const s = c.start + shift;
    ranges.push([s, s + c.replacement.length]);
    shift += c.replacement.length - (c.end - c.start);
  }
  return { rich: out, ranges };
}

/**
 * O que mostrar numa troca. Um ponto, uma vírgula ou um espaço sozinho não diz nada: vai junto a palavra do lado.
 */
export function shown(change, original) {
  const from = original.slice(change.start, change.end), to = change.replacement;
  if (/[\p{L}\p{N}]/u.test(from) && /[\p{L}\p{N}]/u.test(to)) return { from: from.trim(), to: to.trim() };
  const left = original.slice(0, change.start).match(/\S*$/)[0], right = original.slice(change.end).match(/^\S*/)[0];
  // O espaço a mais precisa aparecer
  const see = (s) => s.trim().replace(/ {2,}/g, (x) => "\u00a0".repeat(x.length));
  return { from: see(left + from + right), to: see(left + to + right) };
}

const LABELS = { ocr: "leitura OCR", apostrophe: "apóstrofo", spacing: "espaço", duplicate: "repetida", spelling: "ortografia", grammar: "gramática", agreement: "concordância", punctuation: "pontuação", capital: "maiúscula" };

/** Nome do tipo de correção, usando o que a IA disse sobre cada troca. */
export function kindOf(change, original, fixes) {
  const orig = original.slice(change.start, change.end).trim();
  const rep = change.replacement.trim();
  for (const f of fixes || []) {
    const fo = String(f.original || "").trim(), ff = String(f.fixed || "").trim();
    if ((fo && orig && (fo === orig || orig.includes(fo) || fo.includes(orig))) || (ff && ff === rep)) return LABELS[String(f.kind || "").toLowerCase()] || "correção";
  }
  if (orig && orig !== rep && orig.toLowerCase() === rep.toLowerCase()) return LABELS.capital;
  if (/\d/.test(orig)) return LABELS.ocr;
  if (orig.replace(/ /g, "").toLowerCase() === rep.replace(/ /g, "").toLowerCase()) return LABELS.spacing;
  return LABELS.spelling;
}

export { RichText };
