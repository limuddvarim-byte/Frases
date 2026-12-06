// Juntar linhas de texto (as mesmas regras do Android).

/** Junta as linhas: com espaço (legenda numa frase só) ou uma por linha. */
export function join(lines, merge) {
  let sb = "";
  for (const raw of lines) {
    const t = String(raw).trim().replace(/\s+/g, " ");
    if (!t) continue;
    if (!sb) {
      sb = t;
    } else if (merge) {
      const last = sb.length - 1;
      const hyphenBreak = sb[last] === "-" && last > 0 && /\p{L}/u.test(sb[last - 1]) && /\p{Ll}/u.test(t[0]);
      sb = hyphenBreak ? sb.slice(0, last) + t : sb + " " + t;
    } else {
      sb += "\n" + t;
    }
  }
  return sb;
}

export const MAX_SENT = 4000;

/** Texto enviado de outro app ("Enviar frase p/ app"): numa linha só, sem espaços sobrando. */
export function cleanSent(text) {
  if (text == null) return "";
  let t = join(String(text).replace(/\u00a0/g, " ").split(/\r\n|\r|\n|\u2028|\u2029/), true);
  if (t.length > MAX_SENT) t = t.slice(0, MAX_SENT).trim();
  return t;
}
