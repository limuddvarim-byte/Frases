// Pedidos prontos para mandar uma frase ao ChatGPT, ao Claude ou ao Gemini: revisar a gramática e a
// pontuação, ou explicar o significado da expressão em negrito. Em inglês, pedindo resposta em inglês.
// Os mesmos textos do app Android (AiPrompts.java): os testes dos dois conferem a mesma frase de exemplo.

/** Junta espaços e quebras de linha num espaço só. */
function oneLine(s) {
  return String(s).replace(/\s+/g, " ").trim();
}

const isBold = (st) => !!st?.b;
/** Destaque que o meaning e a tradução explicam: negrito ou sublinhado. */
const isMarked = (st) => !!(st?.b || st?.u);

function partsBy(rt, on) {
  const out = [];
  let k = 0;
  while (k < rt.text.length) {
    if (!on(rt.styles[k])) {
      k++;
      continue;
    }
    let j = k;
    while (j < rt.text.length && on(rt.styles[j])) j++;
    const part = oneLine(rt.text.slice(k, j));
    if (part) out.push(part);
    k = j;
  }
  return out;
}

function withMarks(rt, on) {
  let out = "";
  let k = 0;
  while (k < rt.text.length) {
    const b = on(rt.styles[k]);
    let j = k;
    while (j < rt.text.length && on(rt.styles[j]) === b) j++;
    const piece = rt.text.slice(k, j);
    if (!b) out += piece;
    else {
      const m = /^(\s*)([\s\S]*?)(\s*)$/.exec(piece);
      out += m[2] ? `${m[1]}**${oneLine(m[2])}**${m[3]}` : piece;
    }
    k = j;
  }
  return oneLine(out);
}

/**
 * Trechos em negrito da frase, na ordem, sem espaços nas pontas.
 * @param {{text: string, styles: Array<{b: boolean}>}} rt
 */
export function boldParts(rt) {
  return partsBy(rt, isBold);
}

/** A frase numa linha, com o negrito como **palavra**. */
export function withBoldMarks(rt) {
  return withMarks(rt, isBold);
}

/** Trechos em negrito ou sublinhados (o que o meaning explica). */
export function highlightParts(rt) {
  return partsBy(rt, isMarked);
}

/** A frase numa linha, com o negrito e o sublinhado como **palavra** (para o ChatGPT pela API). */
export function withHighlightMarks(rt) {
  return withMarks(rt, isMarked);
}

function quoteList(parts) {
  const q = parts.map((p) => `"${p}"`);
  if (q.length <= 1) return q.join("");
  return `${q.slice(0, -1).join(", ")} and ${q[q.length - 1]}`;
}

/** Revisar gramática, ortografia e pontuação. */
export function reviewPrompt(rt) {
  return [
    "Please proofread this English sentence. Correct any grammar, spelling and punctuation mistakes, if there are any, keeping my original meaning and wording as much as possible.",
    "",
    `Sentence: "${oneLine(rt.text)}"`,
    "",
    "Reply only in English, in this format:",
    "Corrected sentence: (the corrected sentence, or the same sentence if it is already correct)",
    'Changes: (each change with a short explanation of why it was needed, or "No mistakes found.")',
  ].join("\n");
}

/** Significado da expressão em negrito no contexto da frase (e correção, se estiver errada ou incompleta). */
export function meaningPrompt(rt) {
  const parts = boldParts(rt);
  const many = parts.length > 1;
  const expr = many ? "expressions" : "expression";
  const each = many ? "each bold expression" : "the bold expression";
  return [
    `I am learning English. In the sentence below, I marked in bold the ${expr} I want to understand: ${quoteList(parts)}.`,
    "",
    `Sentence: "${withBoldMarks(rt)}"`,
    "",
    "Please:",
    `1. Check whether ${each} is correct and complete as used in this sentence. If it is wrong or incomplete (for example, a missing word or particle, or the wrong preposition), correct it and show the full ${expr} and the corrected sentence.`,
    `2. Explain what ${many ? "each one" : "it"} means in this context, in simple English.`,
    `3. Give 2 more example sentences using ${many ? "each one" : "it"} with the same meaning.`,
    "",
    "Reply only in English.",
  ].join("\n");
}

/**
 * Onde abrir o pedido. ChatGPT e Claude aceitam o texto no endereço (?q=); o Gemini não,
 * então o pedido também vai copiado para colar.
 */
export const AI_TARGETS = [
  { id: "chatgpt", name: "ChatGPT", url: (p) => `https://chatgpt.com/?q=${encodeURIComponent(p)}`, prefills: true },
  { id: "claude", name: "Claude", url: (p) => `https://claude.ai/new?q=${encodeURIComponent(p)}`, prefills: true },
  { id: "gemini", name: "Gemini", url: () => "https://gemini.google.com/app", prefills: false },
];
