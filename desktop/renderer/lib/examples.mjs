// Gerador de exemplos de uso: as cores que a pessoa pode escolher (prontas ou na paleta), a quantidade de exemplos e o texto
// de cada exemplo com a palavra/expressão marcada. O ChatGPT devolve a expressão entre [[ e ]].
// As mesmas regras do app Android (Examples.java).
import { escapeHtml } from "./richtext.mjs";
import { alignChunks, fullTranslation, placePieces, blockPtHtml, wholeHtml } from "./gloss.mjs";

/** [chave, nome, cor] — a primeira é a padrão (o azul do app). */
export const EX_COLORS = [
  ["blue", "Azul", "#2557d6"],
  ["black", "Preto", "#16181d"],
  ["gray", "Cinza", "#5b6170"],
  ["green", "Verde", "#15803d"],
  ["orange", "Laranja", "#c2410c"],
  ["purple", "Roxo", "#7c3aed"],
  ["red", "Vermelho", "#b91c1c"],
];
/**
 * A paleta de cores: 12 tons (colunas), do mais claro ao mais escuro (linhas). Qualquer outra cor
 * também vale (guardada como "#rrggbb").
 */
export const EX_PALETTE = [
  ["#ef4444", "#f97316", "#f59e0b", "#22c55e", "#14b8a6", "#06b6d4", "#0ea5e9", "#3b82f6", "#6366f1", "#8b5cf6", "#ec4899", "#6b7280"],
  ["#dc2626", "#ea580c", "#d97706", "#16a34a", "#0d9488", "#0891b2", "#0284c7", "#2563eb", "#4f46e5", "#7c3aed", "#db2777", "#4b5563"],
  ["#b91c1c", "#c2410c", "#b45309", "#15803d", "#0f766e", "#0e7490", "#0369a1", "#1d4ed8", "#4338ca", "#6d28d9", "#be185d", "#374151"],
  ["#991b1b", "#9a3412", "#92400e", "#166534", "#115e59", "#155e75", "#075985", "#1e40af", "#3730a3", "#5b21b6", "#9d174d", "#1f2937"],
  ["#7f1d1d", "#7c2d12", "#78350f", "#14532d", "#134e4a", "#164e63", "#0c4a6e", "#1e3a8a", "#312e81", "#4c1d95", "#831843", "#111827"],
];
const HEX = /^#?([0-9a-f]{6})$/i;
/** "#rrggbb" em minúsculas, ou "" se não for uma cor. */
export const hexColor = (v) => {
  const m = HEX.exec(String(v ?? "").trim());
  return m ? `#${m[1].toLowerCase()}` : "";
};
/** [chave, nome, cor] de uma cor pronta ou de uma cor da paleta ("custom"). */
export const exColor = (key) => {
  const hex = hexColor(key);
  if (hex) return EX_COLORS.find((c) => c[2] === hex) || ["custom", `Personalizada · ${hex.toUpperCase()}`, hex];
  return EX_COLORS.find((c) => c[0] === key) || EX_COLORS[0];
};
/** O que fica guardado: a chave de uma cor pronta ou "#rrggbb". */
export const exColorValue = (key) => {
  const c = exColor(key);
  return c[0] === "custom" ? c[2] : c[0];
};
/** Contraste da cor com o fundo branco (1 a 21). Abaixo de 3, o texto fica difícil de ler. */
export function contrastOnWhite(hex) {
  const h = hexColor(hex);
  if (!h) return 21;
  const lin = (i) => {
    const c = parseInt(h.slice(i, i + 2), 16) / 255;
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  };
  const l = 0.2126 * lin(1) + 0.7152 * lin(3) + 0.0722 * lin(5);
  return 1.05 / (l + 0.05);
}
export const exTooLight = (hex) => contrastOnWhite(hex) < 3;
/** Destaque da expressão: "u" (sublinhado) ou "b" (negrito). */
export const exMark = (v) => (v === "b" ? "b" : "u");

export const EX_MIN = 1;
export const EX_MAX = 20;
export const EX_DEFAULT = 5;
export const clampCount = (n) => {
  const v = Math.round(Number(n));
  return Number.isFinite(v) && v > 0 ? Math.max(EX_MIN, Math.min(EX_MAX, v)) : EX_DEFAULT;
};
/** Até quantos significados vêm quando não há definição. */
export const EX_SENSES = 6;
export const TERM_MAX = 80;
export const DEF_MAX = 300;

const oneLine = (s) => String(s ?? "").replace(/\s+/g, " ").trim();

/**
 * O exemplo em pedaços: [{t, m}] (m = é a palavra/expressão pedida). Usa as marcas [[ ]] do
 * ChatGPT; se não vierem, procura o termo no exemplo (sem diferenciar maiúsculas).
 */
export function markSegments(text, term = "") {
  const s = oneLine(text);
  const out = [];
  const push = (t, m) => {
    t = t.replace(/\[\[|\]\]/g, "");
    if (!t) return;
    const last = out[out.length - 1];
    if (last && last.m === m) last.t += t;
    else out.push({ t, m });
  };
  const re = /\[\[(.+?)\]\]/g;
  let at = 0;
  let any = false;
  for (let m; (m = re.exec(s)); ) {
    push(s.slice(at, m.index), false);
    push(m[1], true);
    any = true;
    at = re.lastIndex;
  }
  push(s.slice(at), false);
  if (any || !out.length) return out;
  // Sem marcas: o termo como está escrito
  const plain = out[0].t;
  const want = oneLine(term).toLowerCase();
  const i = want ? plain.toLowerCase().indexOf(want) : -1;
  if (i < 0) return out;
  return [
    { t: plain.slice(0, i), m: false },
    { t: plain.slice(i, i + want.length), m: true },
    { t: plain.slice(i + want.length), m: false },
  ].filter((p) => p.t);
}

/** O exemplo sem as marcas (para copiar). */
export const plainExample = (text) => markSegments(text).map((p) => p.t).join("");

/** Por que os exemplos não foram gerados, em português (a nota do ChatGPT, em inglês, vem embaixo). */
export function exProblem(why, term) {
  const t = `“${oneLine(term)}”`;
  if (why === "wrong_definition") return `Essa definição não está certa para ${t}. Os exemplos não foram gerados, para você não aprender errado.`;
  if (why === "not_english") return "Escreva em inglês: a palavra ou expressão e a definição precisam estar em inglês.";
  return `${t} não parece uma palavra, expressão ou phrasal verb do inglês. Confira como está escrito.`;
}

/** A transcrição fonética, sempre entre barras ("" quando não veio). */
export function cleanIpa(v) {
  const t = oneLine(String(v ?? "").replace(/[/[\]]/g, " ")).slice(0, 120);
  return t ? `/${t}/` : "";
}

/** O que o termo é naquele significado: "adjective", "phrasal verb"... ("" quando não veio). */
export const cleanClass = (v) => oneLine(String(v ?? "").replace(/[()[\]/."]/g, " ")).slice(0, 40).trim().toLowerCase();

/**
 * A resposta do ChatGPT já limpa: {ok: true, senses: [{c, d, p, u, ex}]} (c = a classe, p = a pronúncia) ou {ok: false, why, note}.
 * Corta em `n` exemplos por significado (e em 1 significado quando há definição).
 */
export function parseExamples(data, n, hasDef) {
  if (!data || data.ok !== true) {
    const why = ["unknown_term", "not_english", "wrong_definition"].includes(data?.why) ? data.why : "unknown_term";
    return { ok: false, why, note: oneLine(data?.note).slice(0, 400) };
  }
  const list = Array.isArray(data.senses) ? data.senses : [];
  const senses = list
    .slice(0, hasDef ? 1 : EX_SENSES)
    .map((s) => ({
      c: cleanClass(s?.c),
      d: oneLine(s?.d).slice(0, 400),
      p: cleanIpa(s?.p),
      // Como usar: só vem quando a definição também é do ChatGPT
      u: hasDef ? "" : oneLine(s?.u).slice(0, 500),
      ex: (Array.isArray(s?.ex) ? s.ex : []).map(oneLine).filter((e) => plainExample(e)).slice(0, clampCount(n)),
    }))
    .filter((s) => s.ex.length);
  return { ok: true, senses };
}

/**
 * Os significados depois da conferência: troca a classe, a definição, a pronúncia, o uso e os exemplos errados (k e n contam a partir
 * de 1) e tira o significado que o termo não tem (menos quando não sobraria nenhum).
 */
export function fixSenses(senses, check) {
  const out = senses.map((s) => ({ ...s, ex: [...s.ex] }));
  const drop = new Set();
  for (const f of Array.isArray(check?.fix) ? check.fix : []) {
    const s = out[Number(f?.k) - 1];
    if (!s) continue;
    if (f.drop === true) drop.add(s);
    s.c = cleanClass(f.c) || s.c;
    s.d = oneLine(f.d).slice(0, 400) || s.d;
    s.p = cleanIpa(f.p) || s.p;
    s.u = oneLine(f.u).slice(0, 500) || s.u;
  }
  for (const f of Array.isArray(check?.ex) ? check.ex : []) {
    const s = out[Number(f?.k) - 1];
    const i = Number(f?.n) - 1;
    if (s?.ex[i] !== undefined && plainExample(f.s)) s.ex[i] = oneLine(f.s);
  }
  const kept = out.filter((s) => !drop.has(s));
  return kept.length ? kept : out;
}

// ---------- Tradução linha a linha de um exemplo ----------

/** A linha que vai para a tradução: a palavra/expressão pedida entre ** (como uma parte marcada pelo estudante). */
export function exampleForTranslation(text, term = "") {
  return markSegments(text, term)
    .map((p) => (p.m ? `**${p.t}**` : p.t))
    .join("");
}

/**
 * HTML do exemplo traduzido: cada bloco com o inglês (com a expressão destacada) em cima e o português
 * embaixo, e a frase natural quando ela diz algo diferente do que está embaixo dos blocos (como nas
 * frases da lista). Se os blocos não baterem com o exemplo, a tradução vai inteira embaixo.
 */
export function exampleGlossHtml(text, term, mark, chunks) {
  const segs = markSegments(text, term);
  const plain = segs.map((s) => s.t).join("");
  const flags = [];
  for (const s of segs) for (let i = 0; i < s.t.length; i++) flags.push(s.m);
  const en = (a, b) => {
    let html = "";
    for (let i = a; i < b; ) {
      let j = i;
      while (j < b && flags[j] === flags[i]) j++;
      const t = escapeHtml(plain.slice(i, j));
      html += flags[i] ? `<span class="ex-m ${exMark(mark)}">${t}</span>` : t;
      i = j;
    }
    return html;
  };
  const parts = alignChunks(plain, chunks);
  if (!parts) {
    const all = fullTranslation(chunks);
    return `<span class="ge ex-whole-en">${en(0, plain.length)}</span>${all ? `<span class="gl-full">${escapeHtml(all)}</span>` : ""}`;
  }
  const placed = placePieces(chunks);
  let html = "";
  for (const s of parts) {
    let a = s.start, b = s.end;
    while (a < b && /\s/.test(plain[a])) a++;
    while (b > a && /\s/.test(plain[b - 1])) b--;
    if (a === b) continue;
    html += `<span class="g${s.x ? " gx" : ""}" data-b="${s.i}"><span class="ge">${en(a, b)}</span>${blockPtHtml(s)}</span>`;
  }
  return html + wholeHtml(chunks, placed);
}
