// Aba de treino: as frases que já têm áudio, tocadas uma depois da outra (de cima para baixo, como na
// lista), cada uma quantas vezes a pessoa escolher; e, como função de teste, a palavra que o áudio
// está falando. A mesma lógica do app Android (Training.java), com os mesmos números.

export const REPEAT_MIN = 1;
export const REPEAT_MAX = 10;
/** Pausa entre as repetições de uma frase e entre uma frase e a próxima (ms). */
export const GAP_REPEAT_MS = 600;
export const GAP_NEXT_MS = 1000;
/** Repetições guardadas no máximo (as de frases apagadas saem primeiro). */
export const REPEATS_MAX_KEPT = 2000;

/** Quantas vezes tocar (1 a 10). */
export function clampRepeat(n) {
  const v = Math.round(Number(n));
  return Number.isFinite(v) ? Math.max(REPEAT_MIN, Math.min(REPEAT_MAX, v)) : REPEAT_MIN;
}

/** As repetições guardadas, só as válidas: {id da frase: 2 a 10} (1 é o normal e não precisa guardar). */
export function cleanRepeats(o) {
  const out = {};
  if (!o || typeof o !== "object" || Array.isArray(o)) return out;
  let n = 0;
  for (const [k, v] of Object.entries(o)) {
    if (n >= REPEATS_MAX_KEPT) break;
    const r = clampRepeat(v);
    if (!k || k.length > 100 || r === 1) continue;
    out[k] = r;
    n++;
  }
  return out;
}

/** Muda as repetições de uma frase; só ficam as das frases que ainda existem (ids em `keep`). */
export function withRepeat(repeats, id, n, keep = null) {
  const out = {};
  for (const [k, v] of Object.entries(cleanRepeats(repeats))) if (!keep || keep.has(k)) out[k] = v;
  const r = clampRepeat(n);
  if (r === 1) delete out[id];
  else out[id] = r;
  return cleanRepeats(out);
}

/**
 * Depois de tocar a frase `i` pela `round`ª vez, a próxima: {i, round}, ou null no fim. `counts` são as
 * repetições de cada frase da lista (lidas a cada passo: mudar durante o treino já vale). Tocando só
 * uma frase (`one`), repete só ela.
 */
export function nextStep(i, round, counts, one = false) {
  if (round < clampRepeat(counts[i])) return { i, round: round + 1 };
  if (one) return null;
  return i + 1 < counts.length ? { i: i + 1, round: 1 } : null;
}

const SPACE = /\s/;

/** As palavras da frase: [início, fim) de cada trecho sem espaço, na ordem. */
export function wordSpans(text) {
  const t = String(text ?? "");
  const out = [];
  let k = 0;
  while (k < t.length) {
    while (k < t.length && SPACE.test(t[k])) k++;
    if (k >= t.length) break;
    const a = k;
    while (k < t.length && !SPACE.test(t[k])) k++;
    out.push([a, k]);
  }
  return out;
}

const isLetterOrDigit = (c) => /[\p{L}\p{N}]/u.test(c);

/**
 * Tempo de cada palavra (ms, [início, fim]) quando o áudio não guardou os tempos: proporcional ao
 * número de letras, com uma pausa depois da vírgula e do ponto. Os áudios gerados com a função de
 * teste ligada guardam os tempos de verdade (do ElevenLabs).
 */
export function estimateTimes(text, durationMs) {
  const t = String(text ?? "");
  const words = wordSpans(t).map(([a, b]) => t.slice(a, b));
  const dur = Number(durationMs);
  if (!words.length || !(dur > 0)) return [];
  const lead = Math.min(150, dur * 0.04);
  const tail = Math.min(250, dur * 0.06);
  const parts = words.map((w) => {
    let letters = 0;
    for (const c of w) if (isLetterOrDigit(c)) letters++;
    const end = w.replace(/["'”’)\]]+$/, "");
    const last = end[end.length - 1] || "";
    const pause = ".!?…".includes(last) ? 4 : ",;:".includes(last) || last === "—" || last === "–" ? 2.5 : 0;
    return { speak: Math.max(1, letters) + 1.2, pause };
  });
  const total = parts.reduce((n, p) => n + p.speak + p.pause, 0);
  const span = dur - lead - tail;
  let at = lead;
  return parts.map((p) => {
    const s = at;
    const e = at + (span * p.speak) / total;
    at = e + (span * p.pause) / total;
    return [Math.round(s), Math.round(e)];
  });
}

/**
 * Tempo de cada palavra a partir do alinhamento letra por letra do ElevenLabs ({characters,
 * character_start_times_seconds, character_end_times_seconds}). Null se não bater com as palavras da frase.
 */
export function timesFromAlignment(text, al) {
  const chars = al?.characters, st = al?.character_start_times_seconds, en = al?.character_end_times_seconds;
  if (!Array.isArray(chars) || !Array.isArray(st) || !Array.isArray(en)) return null;
  if (!chars.length || chars.length !== st.length || chars.length !== en.length) return null;
  const out = [];
  let cur = null;
  for (let i = 0; i < chars.length; i++) {
    const c = String(chars[i] ?? "");
    if (!c.trim()) {
      if (cur) out.push(cur);
      cur = null;
      continue;
    }
    const s = Math.round(Number(st[i]) * 1000), e = Math.round(Number(en[i]) * 1000);
    if (!Number.isFinite(s) || !Number.isFinite(e) || s < 0) return null;
    if (!cur) cur = [s, Math.max(s, e)];
    else cur[1] = Math.max(cur[1], e);
  }
  if (cur) out.push(cur);
  return out.length === wordSpans(text).length ? out : null;
}

/** Tempos guardados, limpos: [[início, fim], ...] em ms. Null se não der para usar. */
export function cleanTimes(w) {
  if (!Array.isArray(w) || !w.length || w.length > 2000) return null;
  const out = [];
  for (const p of w) {
    if (!Array.isArray(p) || p.length !== 2) return null;
    const s = Math.round(Number(p[0])), e = Math.round(Number(p[1]));
    if (!Number.isFinite(s) || !Number.isFinite(e) || s < 0 || e < s) return null;
    out.push([s, e]);
  }
  return out;
}

/** A palavra que o áudio está falando em `ms` (-1 antes da primeira). Entre duas palavras, fica a anterior. */
export function wordAt(times, ms) {
  let k = -1;
  for (let i = 0; i < (times?.length || 0); i++) {
    if (ms >= times[i][0]) k = i;
    else break;
  }
  return k;
}
