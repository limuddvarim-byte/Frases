// Juntar linhas de texto (as mesmas regras do Android).

/** Põe b depois de a com um espaço, ou sem nada quando a palavra foi partida por um hífen. */
function glue(a, b) {
  const last = a.length - 1;
  const hyphenBreak = a[last] === "-" && last > 0 && /\p{L}/u.test(a[last - 1]) && /\p{Ll}/u.test(b[0]);
  return hyphenBreak ? a.slice(0, last) + b : a + " " + b;
}

/** Junta as linhas: com espaço (legenda numa frase só) ou uma por linha. */
export function join(lines, merge) {
  let out = "";
  for (const raw of lines) {
    const t = String(raw).trim().replace(/\s+/g, " ");
    if (!t) continue;
    if (!out) out = t;
    else out = merge ? glue(out, t) : out + "\n" + t;
  }
  return out;
}

/**
 * Junta o texto das fotos (uma lista de linhas para cada): a segunda continua a frase da primeira, na
 * mesma linha. As reticências que a legenda usa só para dizer "continua" ("I knew…" / "…you'd come") saem.
 */
export function joinPhotos(parts, merge) {
  let out = "";
  for (const p of parts) {
    let t = join(p, merge);
    if (!t) continue;
    if (!out) {
      out = t;
      continue;
    }
    const rest = t.replace(/^(?:\.{2,}|…)\s*/, "");
    if (rest && rest !== t) {
      out = out.replace(/\s*(?:\.{2,}|…)$/, "") || out;
      t = rest;
    }
    out = glue(out, t);
  }
  return out;
}

export const MAX_SENT = 4000;

/** Texto enviado de outro app ("Enviar frase p/ app"): numa linha só, sem espaços sobrando. */
export function cleanSent(text) {
  if (text == null) return "";
  let t = join(String(text).replace(/\u00a0/g, " ").split(/\r\n|\r|\n|\u2028|\u2029/), true);
  if (t.length > MAX_SENT) t = t.slice(0, MAX_SENT).trim();
  return t;
}
