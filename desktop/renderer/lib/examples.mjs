// Gerador de exemplos de uso: as cores que a pessoa pode escolher, a quantidade de exemplos e o texto
// de cada exemplo com a palavra/expressão marcada. O ChatGPT devolve a expressão entre [[ e ]].
// As mesmas regras do app Android (Examples.java).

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
export const exColor = (key) => EX_COLORS.find((c) => c[0] === key) || EX_COLORS[0];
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

/**
 * A resposta do ChatGPT já limpa: {ok: true, senses: [{d, ex}]} ou {ok: false, why, note}.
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
      d: oneLine(s?.d).slice(0, 200),
      ex: (Array.isArray(s?.ex) ? s.ex : []).map(oneLine).filter((e) => plainExample(e)).slice(0, clampCount(n)),
    }))
    .filter((s) => s.ex.length);
  return { ok: true, senses };
}
