// Contadores do dia e datas: as mesmas regras do app Android.
export const ACTIVE = 0, LEARNED = 1, DELETED = 2;

/** Início e fim (exclusivo) do dia de hoje, no horário do computador. */
export function today(now = new Date()) {
  const s = new Date(now.getFullYear(), now.getMonth(), now.getDate());
  const e = new Date(now.getFullYear(), now.getMonth(), now.getDate() + 1);
  return [s.getTime(), e.getTime()];
}

/**
 * Total: frases adicionadas hoje, menos as apagadas por erro de digitação (as aprendidas continuam).
 * Aprendidas: marcadas como aprendidas hoje.
 */
export function counters(phrases, goal, now = new Date(), resets = {}) {
  const [dayStart, to] = today(now);
  // "Zerar contagem": conta só o que aconteceu depois do último zerar (de hoje ou de todos os tempos)
  const from = Math.max(dayStart, resets.day || 0, resets.all || 0);
  let total = 0, learned = 0;
  for (const p of phrases) {
    if (p.created >= from && p.created < to && p.status !== DELETED) total++;
    if (p.status === LEARNED && p.statusAt >= from && p.statusAt < to) learned++;
  }
  const rate = total === 0 ? (learned > 0 ? 100 : 0) : Math.min(100, Math.round((learned * 100) / total));
  const hit = learned >= goal;
  return {
    total,
    learned,
    rate,
    goal,
    hit,
    chip: hit ? "Meta batida!" : `Faltam ${goal - learned}`,
    progress: Math.min(100, Math.round((learned * 100) / Math.max(1, goal))),
    line: `${learned} ${learned === 1 ? "aprendida" : "aprendidas"} ÷ ${total} no total = ${rate}% · ${hit ? "aprendendo bastante!" : rate >= 50 ? "bom ritmo, continue" : "abaixo da meta"}`,
  };
}

/** Contagem de todos os tempos (desde o último "zerar"): frases adicionadas (menos as apagadas por engano) e aprendidas. */
export function allTime(phrases, resets = {}) {
  const from = resets.all || 0;
  let total = 0, learned = 0;
  for (const p of phrases) {
    if (p.created >= from && p.status !== DELETED) total++;
    if (p.status === LEARNED && p.statusAt >= from) learned++;
  }
  return { total, learned, since: from };
}

/** Frases que aparecem na lista: as ativas, mais novas primeiro. */
export function activeList(phrases) {
  return phrases.filter((p) => p.status === ACTIVE).sort((a, b) => b.created - a.created || (a.id < b.id ? 1 : -1));
}

const WEEK = ["Domingo", "Segunda-feira", "Terça-feira", "Quarta-feira", "Quinta-feira", "Sexta-feira", "Sábado"];
const MONTHS = ["janeiro", "fevereiro", "março", "abril", "maio", "junho", "julho", "agosto", "setembro", "outubro", "novembro", "dezembro"];

export function todayLabel(now = new Date()) {
  return `${WEEK[now.getDay()]}, ${now.getDate()} de ${MONTHS[now.getMonth()]}`;
}

function two(n) {
  return String(n).padStart(2, "0");
}

/** "5 de dezembro de 2026 às 14:32" (ou "Hoje às 14:32" / "Ontem às …"). */
export function whenLabel(t, now = new Date()) {
  const d = new Date(t);
  const time = `${two(d.getHours())}:${two(d.getMinutes())}`;
  const [from] = today(now);
  if (t >= from && t < from + 86400000) return `Hoje às ${time}`;
  if (t >= from - 86400000 && t < from) return `Ontem às ${time}`;
  return `${d.getDate()} de ${MONTHS[d.getMonth()]} de ${d.getFullYear()} às ${time}`;
}

export function weekdayOf(t) {
  return WEEK[new Date(t).getDay()];
}

/** "Hoje", "Ontem" ou "Sexta-feira, 11 de dezembro" (com o ano, se não for o deste ano). */
export function dayLabel(start, now = new Date()) {
  const [from] = today(now);
  const d = new Date(start);
  if (start >= from && start < from + 86400000) return "Hoje";
  const y = new Date(from);
  y.setDate(y.getDate() - 1);
  if (start >= y.getTime() && start < from) return "Ontem";
  return `${WEEK[d.getDay()]}, ${d.getDate()} de ${MONTHS[d.getMonth()]}${d.getFullYear() !== now.getFullYear() ? ` de ${d.getFullYear()}` : ""}`;
}

/**
 * As frases da lista (as ativas) separadas por dia, do dia mais novo para o mais antigo:
 * [{start, label, ids}]. Para "Apagar as frases de um dia".
 */
export function dayGroups(phrases, now = new Date()) {
  const days = new Map();
  for (const p of activeList(phrases)) {
    const d = new Date(p.created);
    const start = new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime();
    if (!days.has(start)) days.set(start, { start, label: dayLabel(start, now), ids: [] });
    days.get(start).ids.push(p.id);
  }
  return [...days.values()].sort((a, b) => b.start - a.start);
}
