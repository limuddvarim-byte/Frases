// Texto formatado: o mesmo formato JSON do app Android (SpanCodec), para as frases sincronizadas
// aparecerem iguais nos dois. {"t": "texto", "s": [["b", início, fim], ["fg", início, fim, cor], ...]}
// Cores são inteiros ARGB com sinal, como no Android (0xFF2557D6 = -14329898).
//
// Aqui o texto é guardado letra por letra (como o Fmt do Android): cada letra tem negrito, itálico,
// sublinhado, riscado, cor, marca-texto e tamanho. Assim formatar uma letra só é simples.

export const TEXT_COLORS = [0, 0xff2557d6, 0xffc2410c, 0xff0f766e, 0xff7c3aed, 0xffbe185d, 0xffdc2626, 0xff8a5a2b].map(toInt);
export const TEXT_COLOR_NAMES = ["Preto (padrão)", "Azul", "Laranja", "Verde", "Roxo", "Rosa", "Vermelho", "Marrom"];
export const HIGHLIGHTS = [0, 0xffffe58f, 0xffbbf7d0, 0xffbfdbfe, 0xfffbcfe8, 0xfffed7aa, 0xffe9d5ff].map(toInt);
export const HIGHLIGHT_NAMES = ["Sem marca-texto", "Amarelo", "Verde", "Azul", "Rosa", "Laranja", "Lilás"];
export const CUSTOM = [
  0xff16181d, 0xff4b5563, 0xff9ca3af, 0xff1e3a8a, 0xff2563eb,
  0xff0ea5e9, 0xff0891b2, 0xff0d9488, 0xff15803d, 0xff65a30d,
  0xffca8a04, 0xffd97706, 0xffea580c, 0xffb91c1c, 0xffe11d48,
  0xffdb2777, 0xffc026d3, 0xff9333ea, 0xff6d28d9, 0xff78350f,
].map(toInt);
export const SIZES = [0.85, 1, 1.3, 1.6];
export const SIZE_NAMES = ["Pequeno", "Normal", "Grande", "Enorme"];
export const FLAGS = ["b", "i", "u", "x"];

/** Inteiro ARGB de 32 bits com sinal (como o int do Java). */
export function toInt(n) {
  return n | 0;
}

/** Cor ARGB → CSS. */
export function css(argb) {
  const n = argb >>> 0;
  const a = ((n >>> 24) & 255) / 255;
  const r = (n >>> 16) & 255, g = (n >>> 8) & 255, b = n & 255;
  return a >= 0.999 ? `rgb(${r}, ${g}, ${b})` : `rgba(${r}, ${g}, ${b}, ${Math.round(a * 1000) / 1000})`;
}

const luma = (rgb) => {
  const [r, g, b] = rgb.map((v) => {
    const c = v / 255;
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
};

/**
 * A cor escolhida pela pessoa, como aparece no tema Preto AMOLED: o texto clareia até dar para ler no preto e
 * o marca-texto escurece. Só muda o que aparece; a cor guardada é a mesma. Igual ao Night.java do Android.
 */
export function nightColor(argb, highlight = false) {
  const n = argb >>> 0;
  const base = [(n >>> 16) & 255, (n >>> 8) & 255, n & 255];
  const a = n & 0xff000000;
  if (!highlight && Math.max(...base) - Math.min(...base) < 16 && luma(base) < 0.05) return toInt(a | 0xf2f4f8);
  // Marca-texto: as cores são pastéis; mais vivas, continuam diferentes entre si depois de escurecer
  const top = Math.max(...base);
  const from = highlight ? base.map((v) => Math.max(0, 2 * v - top)) : base;
  let c = from;
  for (let k = 1; k <= 20 && (highlight ? luma(c) > 0.07 : luma(c) < 0.3); k++) {
    c = from.map((v) => (highlight ? Math.floor((v * (20 - k)) / 20) : v + Math.floor(((255 - v) * k) / 20)));
  }
  return toInt(a | (c[0] << 16) | (c[1] << 8) | c[2]);
}

/** A cor na tela, nos dois temas: o CSS escolhe qual vale. */
export const themed = (argb, highlight = false) => `light-dark(${css(argb)}, ${css(nightColor(argb, highlight))})`;

/** "#RRGGBB" → inteiro ARGB opaco. */
export function fromHex(hex) {
  const m = /^#?([0-9a-f]{6})$/i.exec(String(hex).trim());
  if (!m) return 0;
  return toInt(0xff000000 | parseInt(m[1], 16));
}

export function toHex(argb) {
  return "#" + ((argb >>> 0) & 0xffffff).toString(16).padStart(6, "0").toUpperCase();
}

export const PLAIN = Object.freeze({ b: false, i: false, u: false, x: false, fg: 0, bg: 0, sz: 1 });

function sameStyle(p, q) {
  return p.b === q.b && p.i === q.i && p.u === q.u && p.x === q.x && p.fg === q.fg && p.bg === q.bg && Math.abs(p.sz - q.sz) < 0.001;
}

export class RichText {
  /** @param {string} text @param {Array<object>} styles um estilo por letra */
  constructor(text = "", styles = null) {
    this.text = text;
    this.styles = styles || Array.from({ length: text.length }, () => ({ ...PLAIN }));
  }

  get length() {
    return this.text.length;
  }

  clone() {
    return new RichText(this.text, this.styles.map((s) => ({ ...s })));
  }

  styleAt(i) {
    return this.styles[i] || PLAIN;
  }

  isPlain() {
    return this.styles.every((s) => sameStyle(s, PLAIN));
  }

  /** Troca [a, b) por `insert` (cada letra nova recebe `style`, ou o estilo dado por letra). */
  splice(a, b, insert = "", style = PLAIN) {
    a = Math.max(0, Math.min(this.length, a));
    b = Math.max(a, Math.min(this.length, b));
    const added = Array.isArray(style) ? style.map((s) => ({ ...s })) : Array.from({ length: insert.length }, () => ({ ...style }));
    this.text = this.text.slice(0, a) + insert + this.text.slice(b);
    this.styles.splice(a, b - a, ...added);
  }

  slice(a, b) {
    return new RichText(this.text.slice(a, b), this.styles.slice(a, b).map((s) => ({ ...s })));
  }

  /** Verdadeiro se todas as letras de [a, b) têm o atributo. */
  covered(attr, a, b) {
    if (b <= a) return false;
    for (let k = a; k < b; k++) if (!this.styles[k][attr]) return false;
    return true;
  }

  setAttr(attr, a, b, value) {
    for (let k = Math.max(0, a); k < Math.min(this.length, b); k++) this.styles[k][attr] = value;
  }

  /** Valor igual em todo o trecho, ou undefined se variar. */
  uniform(attr, a, b) {
    let v;
    for (let k = a; k < b; k++) {
      const s = this.styles[k][attr];
      if (v === undefined) v = s;
      else if (v !== s) return undefined;
    }
    return v;
  }

  clearFormat(a, b) {
    for (let k = Math.max(0, a); k < Math.min(this.length, b); k++) this.styles[k] = { ...PLAIN };
  }

  /** Tira espaços do começo e do fim mantendo a formatação. */
  trim() {
    let s = 0, e = this.length;
    while (e > 0 && /\s/.test(this.text[e - 1])) e--;
    while (s < e && /\s/.test(this.text[s])) s++;
    return this.slice(s, e);
  }

  /** Trechos com o mesmo estilo, na ordem. */
  runs() {
    const out = [];
    let k = 0;
    while (k < this.length) {
      let j = k + 1;
      while (j < this.length && sameStyle(this.styles[j], this.styles[k])) j++;
      out.push({ start: k, end: j, text: this.text.slice(k, j), style: this.styles[k] });
      k = j;
    }
    return out;
  }

  equals(o) {
    if (!o || o.text !== this.text) return false;
    for (let k = 0; k < this.length; k++) if (!sameStyle(this.styles[k], o.styles[k])) return false;
    return true;
  }

  // ---------- JSON (mesmo formato do Android) ----------

  static decode(json) {
    if (json == null) return new RichText("");
    let o;
    try {
      o = typeof json === "string" ? JSON.parse(json) : json;
    } catch {
      return new RichText(String(json));
    }
    if (!o || typeof o !== "object") return new RichText(String(json));
    const rt = new RichText(typeof o.t === "string" ? o.t : "");
    const n = rt.length;
    for (const e of Array.isArray(o.s) ? o.s : []) {
      if (!Array.isArray(e) || e.length < 3) continue;
      const a = Math.max(0, Math.min(n, Number(e[1]) | 0));
      const b = Math.max(0, Math.min(n, Number(e[2]) | 0));
      if (b <= a) continue;
      for (let k = a; k < b; k++) {
        const s = rt.styles[k];
        switch (e[0]) {
          case "b": s.b = true; break;
          case "i": s.i = true; break;
          case "bi": s.b = true; s.i = true; break;
          case "u": s.u = true; break;
          case "x": s.x = true; break;
          case "fg": s.fg = toInt(Number(e[3]) || 0); break;
          case "bg": s.bg = toInt(Number(e[3]) || 0); break;
          case "sz": s.sz = Number(e[3]) || 1; break;
          default: break;
        }
      }
    }
    return rt;
  }

  encode() {
    const spans = [];
    const n = this.length;
    for (const f of FLAGS) {
      let k = 0;
      while (k < n) {
        if (!this.styles[k][f]) { k++; continue; }
        let j = k;
        while (j < n && this.styles[j][f]) j++;
        spans.push([f, k, j]);
        k = j;
      }
    }
    for (const attr of ["fg", "bg", "sz"]) {
      let k = 0;
      while (k < n) {
        let j = k;
        const v = this.styles[k][attr];
        while (j < n && (attr === "sz" ? Math.abs(this.styles[j].sz - v) < 0.001 : this.styles[j][attr] === v)) j++;
        const empty = attr === "sz" ? Math.abs(v - 1) < 0.001 : v === 0;
        if (!empty) spans.push([attr, k, j, attr === "sz" ? Math.round(v * 1000) / 1000 : v]);
        k = j;
      }
    }
    return JSON.stringify({ t: this.text, s: spans });
  }

  // ---------- Copiar para outros programas ----------

  /** Tem negrito, itálico ou riscado em alguma letra? */
  hasEmphasis() {
    return this.styles.some((s) => s.b || s.i || s.x);
  }

  /**
   * Texto com o negrito em Markdown (**palavra**), que o ChatGPT e outros chats entendem
   * mesmo quando a caixa de texto deles não aceita formatação. Itálico vira *palavra* e riscado ~~palavra~~.
   */
  toMarkdown() {
    let out = "";
    let k = 0;
    const key = (s) => `${s.b ? 1 : 0}${s.i ? 1 : 0}${s.x ? 1 : 0}`;
    while (k < this.length) {
      let j = k + 1;
      const st = this.styles[k];
      while (j < this.length && key(this.styles[j]) === key(st)) j++;
      const text = this.text.slice(k, j);
      if (!st.b && !st.i && !st.x) out += text;
      else {
        const mark = (st.b && st.i ? "***" : st.b ? "**" : st.i ? "*" : "");
        // Marcas não podem encostar em espaço nem atravessar linhas: marca cada pedaço de cada linha
        out += text
          .split("\n")
          .map((line) => {
            const m = /^(\s*)([\s\S]*?)(\s*)$/.exec(line);
            if (!m[2]) return line;
            let core = `${mark}${m[2]}${mark}`;
            if (st.x) core = `~~${core}~~`;
            return m[1] + core + m[3];
          })
          .join("\n");
      }
      k = j;
    }
    return out;
  }

  /** HTML com etiquetas comuns (<strong>, <em>…), que Word, Google Docs e e-mails reconhecem ao colar. */
  toClipboardHTML() {
    let html = "";
    for (const r of this.runs()) {
      const s = r.style;
      let t = escapeHtml(r.text).replace(/\n/g, "<br>");
      if (s.x) t = `<s>${t}</s>`;
      if (s.u) t = `<u>${t}</u>`;
      if (s.i) t = `<em>${t}</em>`;
      if (s.b) t = `<strong>${t}</strong>`;
      const st = [];
      if (s.fg) st.push(`color:${css(s.fg)}`);
      if (s.bg) st.push(`background-color:${css(s.bg)}`);
      if (Math.abs(s.sz - 1) > 0.001) st.push(`font-size:${s.sz}em`);
      html += st.length ? `<span style="${st.join(";")}">${t}</span>` : t;
    }
    return `<meta charset="utf-8"><span>${html}</span>`;
  }

  // ---------- HTML ----------

  toHTML() {
    let html = "";
    for (const r of this.runs()) {
      const st = styleCss(r.style);
      const t = escapeHtml(r.text);
      html += st ? `<span style="${st}">${t}</span>` : `<span>${t}</span>`;
    }
    return html;
  }
}

export function styleCss(s) {
  const out = [];
  if (s.b) out.push("font-weight:700");
  if (s.i) out.push("font-style:italic");
  const deco = [s.u ? "underline" : "", s.x ? "line-through" : ""].filter(Boolean).join(" ");
  if (deco) out.push(`text-decoration:${deco}`);
  if (s.fg) out.push(`color:${themed(s.fg)}`);
  if (s.bg) out.push(`background-color:${themed(s.bg, true)}`, "border-radius:3px", "box-decoration-break:clone", "-webkit-box-decoration-break:clone");
  if (Math.abs(s.sz - 1) > 0.001) out.push(`font-size:${s.sz}em`);
  return out.join(";");
}

export function escapeHtml(t) {
  return String(t).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);
}

/** Texto puro de um conteúdo salvo. */
export function plainOf(json) {
  return RichText.decode(json).text;
}

/**
 * Estilo das letras digitadas: o mesmo que o Android faz.
 * - Ao lado de um trecho formatado (no começo ou no fim dele), o que se digita sai no estilo padrão.
 * - No meio de um trecho formatado, continua o estilo dele.
 * - Digitando por cima de uma seleção (ou a correção automática trocando uma palavra), fica o estilo
 *   da primeira letra trocada.
 * - Estilos "pendentes" (ligados sem nada selecionado) valem para o que for digitado.
 * @param {RichText} old texto antes @param {number} at início da troca @param {number} removed letras trocadas
 * @param {object} pending ex.: { b: true, fg: -14329898 }
 */
export function typedStyle(old, at, removed, pending = null) {
  let base;
  if (removed > 0) {
    base = { ...old.styleAt(at) };
  } else {
    base = { ...PLAIN };
    if (at > 0 && at < old.length) {
      const l = old.styleAt(at - 1), r = old.styleAt(at);
      for (const k of Object.keys(PLAIN)) {
        if (k === "sz" ? Math.abs(l.sz - r.sz) < 0.001 : l[k] === r[k]) base[k] = l[k];
      }
    }
  }
  if (pending) for (const [k, v] of Object.entries(pending)) if (v !== undefined && v !== null) base[k] = v;
  return base;
}

/**
 * Descobre o que mudou entre dois textos (o que o teclado inseriu/apagou).
 * Usa a posição do cursor depois da mudança para acertar inserções em letras repetidas ("aa" → "aaa").
 */
export function diffText(before, after, caret = -1) {
  const delta = after.length - before.length;
  if (delta > 0 && caret >= delta && caret <= after.length) {
    const s = caret - delta;
    if (after.slice(0, s) === before.slice(0, s) && after.slice(caret) === before.slice(s)) {
      return { start: s, removed: 0, inserted: after.slice(s, caret) };
    }
  }
  let p = 0;
  const max = Math.min(before.length, after.length);
  while (p < max && before[p] === after[p]) p++;
  let q = 0;
  while (q < max - p && before[before.length - 1 - q] === after[after.length - 1 - q]) q++;
  return { start: p, removed: before.length - p - q, inserted: after.slice(p, after.length - q) };
}
