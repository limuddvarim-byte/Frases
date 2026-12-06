// Editor de texto formatado. Funciona como o do celular:
// - selecione uma letra, uma palavra ou tudo e toque no estilo ou na cor;
// - sem seleção, o estilo vale para o que você digitar em seguida;
// - depois de formatar uma seleção, o que for digitado ao lado dela volta ao estilo padrão.
// O texto fica num modelo letra por letra (RichText) e a caixa é redesenhada a partir dele.
import { RichText, PLAIN, typedStyle, diffText } from "./lib/richtext.mjs";

const TYPE_MERGE_MS = 900;

export class Editor {
  /**
   * @param {HTMLElement} el caixa editável
   * @param {{onChange?: Function, onState?: Function, onSubmit?: Function, onHint?: Function}} cb
   */
  constructor(el, cb = {}) {
    this.el = el;
    this.cb = cb;
    this.rt = new RichText("");
    this.pending = null;
    this.pendingAt = -1;
    this.composing = false;
    this.undoStack = [];
    this.redoStack = [];
    this.lastKind = "";
    this.lastAt = 0;
    this.savedSel = null;
    this.ignoreSel = false;

    el.contentEditable = "true";
    el.spellcheck = true;
    el.setAttribute("role", "textbox");
    el.setAttribute("aria-multiline", "true");
    el.setAttribute("lang", "en");

    el.addEventListener("beforeinput", (e) => this.onBeforeInput(e));
    el.addEventListener("input", () => this.onInput());
    el.addEventListener("compositionstart", () => (this.composing = true));
    el.addEventListener("compositionend", () => {
      this.composing = false;
      this.onInput();
    });
    el.addEventListener("keydown", (e) => this.onKey(e));
    el.addEventListener("paste", (e) => {
      // Imagens coladas aqui não entram no texto
      if (!e.clipboardData?.getData("text/plain")) e.preventDefault();
    });
    document.addEventListener("selectionchange", () => this.onSelectionChange());
    this.render(null);
  }

  // ---------- Seleção ----------

  /** Posição (em letras) de um ponto do DOM dentro da caixa. */
  offsetOf(node, offset) {
    let count = 0;
    let done = false;
    const walk = (n) => {
      if (done) return;
      if (n === node && n.nodeType !== Node.TEXT_NODE) {
        for (let k = 0; k < offset && k < n.childNodes.length; k++) walk(n.childNodes[k]);
        done = true;
        return;
      }
      if (n.nodeType === Node.TEXT_NODE) {
        if (n === node) {
          count += Math.min(offset, n.data.length);
          done = true;
          return;
        }
        count += n.data.length;
      } else if (n.nodeName === "BR") {
        if (!this.isTailBr(n)) count += 1;
      } else {
        for (const c of n.childNodes) {
          walk(c);
          if (done) return;
        }
      }
    };
    walk(this.el);
    return count;
  }

  isTailBr(n) {
    return n.dataset?.tail === "1" || (n === this.el.lastChild && n.nodeName === "BR") ||
      (n.parentNode !== this.el && n.parentNode?.lastChild === n && n.parentNode === this.el.lastChild && !n.nextSibling && n.parentNode.childNodes.length === 1);
  }

  getSel() {
    const s = window.getSelection();
    if (!s || s.rangeCount === 0) return null;
    const r = s.getRangeAt(0);
    if (!this.el.contains(r.startContainer) || !this.el.contains(r.endContainer)) return null;
    const a = this.offsetOf(r.startContainer, r.startOffset);
    const b = this.offsetOf(r.endContainer, r.endOffset);
    return { start: Math.min(a, b), end: Math.max(a, b) };
  }

  /** Ponto do DOM para uma posição em letras. */
  pointAt(pos) {
    let left = pos;
    const walker = document.createTreeWalker(this.el, NodeFilter.SHOW_TEXT);
    let last = null;
    for (let n = walker.nextNode(); n; n = walker.nextNode()) {
      last = n;
      if (left <= n.data.length) return { node: n, offset: left };
      left -= n.data.length;
    }
    if (last) return { node: last, offset: last.data.length };
    return { node: this.el, offset: 0 };
  }

  setSel(start, end = start) {
    const s = window.getSelection();
    if (!s) return;
    const a = this.pointAt(start), b = this.pointAt(end);
    this.ignoreSel = true;
    s.setBaseAndExtent(a.node, a.offset, b.node, b.offset);
    this.savedSel = { start, end };
    setTimeout(() => (this.ignoreSel = false), 0);
  }

  /** Seleção atual, ou a última conhecida (ao clicar num botão da barra a caixa perde o foco). */
  sel() {
    return this.getSel() || this.savedSel || { start: this.rt.length, end: this.rt.length };
  }

  onSelectionChange() {
    const s = this.getSel();
    if (!s) return;
    this.savedSel = s;
    if (this.ignoreSel) return;
    if (this.pending && (s.start !== s.end || s.start !== this.pendingAt)) {
      this.pending = null;
      this.pendingAt = -1;
    }
    this.emitState();
  }

  // ---------- Desenho ----------

  render(sel = this.getSel()) {
    const html = this.rt.toHTML() + (this.rt.text.endsWith("\n") ? '<br data-tail="1">' : "");
    this.el.innerHTML = html;
    this.el.classList.toggle("is-empty", this.rt.length === 0);
    if (sel && document.activeElement === this.el) this.setSel(sel.start, sel.end);
    else if (sel) this.savedSel = sel;
  }

  domText() {
    let t = "";
    const walk = (n) => {
      if (n.nodeType === Node.TEXT_NODE) t += n.data;
      else if (n.nodeName === "BR") {
        if (!this.isTailBr(n)) t += "\n";
      } else if (n.nodeName === "DIV" && n !== this.el && t && !t.endsWith("\n")) {
        t += "\n";
        for (const c of n.childNodes) walk(c);
      } else for (const c of n.childNodes) walk(c);
    };
    walk(this.el);
    return t.replace(/​/g, "");
  }

  // ---------- Digitação ----------

  pushUndo(kind) {
    const now = Date.now();
    if (kind === "type" && this.lastKind === "type" && now - this.lastAt < TYPE_MERGE_MS) {
      this.lastAt = now;
      return;
    }
    this.undoStack.push({ rt: this.rt.clone(), sel: this.savedSel ? { ...this.savedSel } : null });
    if (this.undoStack.length > 120) this.undoStack.shift();
    this.redoStack = [];
    this.lastKind = kind;
    this.lastAt = now;
  }

  /** Troca [a, b) pelo texto, com o estilo certo para letras digitadas. */
  replaceRange(a, b, text, kind = "type") {
    this.pushUndo(kind);
    const pend = this.pending && this.pendingAt === a && b === a ? this.pending : null;
    const style = typedStyle(this.rt, a, b - a, pend);
    this.rt.splice(a, b, text, style);
    const caret = a + text.length;
    if (this.pending) this.pendingAt = caret;
    this.render({ start: caret, end: caret });
    this.changed();
  }

  onBeforeInput(e) {
    const t = e.inputType;
    if (t === "insertParagraph" || t === "insertLineBreak") {
      e.preventDefault();
      const s = this.sel();
      this.replaceRange(s.start, s.end, "\n", "line");
    } else if (t === "insertFromPaste" || t === "insertFromDrop" || t === "insertFromPasteAsQuotation") {
      e.preventDefault();
      const text = (e.dataTransfer?.getData("text/plain") || "").replace(/\r\n?/g, "\n");
      if (!text) return;
      const s = this.sel();
      this.replaceRange(s.start, s.end, text, "paste");
    } else if (t === "historyUndo") {
      e.preventDefault();
      this.undo();
    } else if (t === "historyRedo") {
      e.preventDefault();
      this.redo();
    } else if (t === "formatBold" || t === "formatItalic" || t === "formatUnderline" || t === "formatStrikeThrough") {
      e.preventDefault();
      this.toggle({ formatBold: "b", formatItalic: "i", formatUnderline: "u", formatStrikeThrough: "x" }[t]);
    } else if (t.startsWith("format")) {
      e.preventDefault();
    }
  }

  onInput() {
    if (this.composing) return;
    const now = this.domText();
    if (now === this.rt.text) {
      // O navegador pode ter mexido na estrutura (ex.: colocou um <b>): volta ao que o modelo diz
      if (this.el.querySelector("b,i,u,strike,font,div,p")) this.render();
      return;
    }
    const sel = this.getSel();
    const d = diffText(this.rt.text, now, sel ? sel.end : -1);
    const kind = d.removed > 0 && !d.inserted ? "delete" : "type";
    this.pushUndo(kind);
    const pend = this.pending && d.removed === 0 && this.pendingAt === d.start ? this.pending : null;
    const style = typedStyle(this.rt, d.start, d.removed, pend);
    this.rt.splice(d.start, d.start + d.removed, d.inserted, style);
    const caret = sel ? sel.end : d.start + d.inserted.length;
    if (this.pending) this.pendingAt = pend ? caret : -1;
    if (!pend && this.pending && d.removed > 0) this.pending = null;
    this.render({ start: caret, end: caret });
    this.changed();
  }

  onKey(e) {
    const mod = e.ctrlKey || e.metaKey;
    if (mod && e.key === "Enter") {
      e.preventDefault();
      this.cb.onSubmit?.();
      return;
    }
    if (!mod || e.altKey) return;
    const k = e.key.toLowerCase();
    if (k === "z" && !e.shiftKey) {
      e.preventDefault();
      this.undo();
    } else if (k === "y" || (k === "z" && e.shiftKey)) {
      e.preventDefault();
      this.redo();
    } else if (k === "b" || k === "i" || k === "u") {
      e.preventDefault();
      this.toggle(k === "b" ? "b" : k === "i" ? "i" : "u");
    }
  }

  // ---------- Formatação ----------

  /** Estilo que vale agora: da seleção, do que está pendente, ou de dentro do trecho onde está o cursor. */
  current() {
    const s = this.sel();
    const out = {};
    if (s.start < s.end) {
      for (const f of ["b", "i", "u", "x"]) out[f] = this.rt.covered(f, s.start, s.end);
      for (const a of ["fg", "bg", "sz"]) out[a] = this.rt.uniform(a, s.start, s.end);
      out.selection = true;
      return out;
    }
    const inh = typedStyle(this.rt, s.start, 0, null);
    Object.assign(out, inh);
    if (this.pending && this.pendingAt === s.start) Object.assign(out, this.pending);
    out.selection = false;
    return out;
  }

  apply(attr, value, label) {
    const s = this.sel();
    if (s.start < s.end) {
      this.pushUndo("format");
      if (attr === "clear") this.rt.clearFormat(s.start, s.end);
      else this.rt.setAttr(attr, s.start, s.end, value);
      this.render(s);
      this.focusKeep(s);
      this.changed();
    } else {
      this.pending = { ...(this.pendingAt === s.start ? this.pending || {} : {}) };
      if (attr === "clear") Object.assign(this.pending, PLAIN);
      else this.pending[attr] = value;
      this.pendingAt = s.start;
      this.focusKeep(s);
      if (label) this.cb.onHint?.(label);
      this.emitState();
    }
  }

  toggle(flag) {
    const s = this.sel();
    const names = { b: "Negrito", i: "Itálico", u: "Sublinhado", x: "Riscado" };
    if (s.start < s.end) {
      this.apply(flag, !this.rt.covered(flag, s.start, s.end));
    } else {
      const on = !this.current()[flag];
      this.apply(flag, on, `${names[flag]} ${on ? "ligado" : "desligado"} para o que você digitar`);
    }
  }

  setColor(argb) {
    this.apply("fg", argb, argb ? "Cor escolhida para o que você digitar" : "Cor padrão para o que você digitar");
  }

  setHighlight(argb) {
    this.apply("bg", argb, argb ? "Marca-texto para o que você digitar" : "Sem marca-texto para o que você digitar");
  }

  setSize(sz) {
    this.apply("sz", sz, "Tamanho escolhido para o que você digitar");
  }

  clearFormat() {
    this.apply("clear", null, "Formatação padrão para o que você digitar");
  }

  focusKeep(s) {
    if (document.activeElement !== this.el) this.el.focus({ preventScroll: true });
    this.setSel(s.start, s.end);
  }

  // ---------- Desfazer ----------

  undo() {
    const prev = this.undoStack.pop();
    if (!prev) return;
    this.redoStack.push({ rt: this.rt.clone(), sel: this.savedSel ? { ...this.savedSel } : null });
    this.rt = prev.rt;
    this.lastKind = "";
    this.render(prev.sel || { start: this.rt.length, end: this.rt.length });
    this.changed();
  }

  redo() {
    const next = this.redoStack.pop();
    if (!next) return;
    this.undoStack.push({ rt: this.rt.clone(), sel: this.savedSel ? { ...this.savedSel } : null });
    this.rt = next.rt;
    this.lastKind = "";
    this.render(next.sel || { start: this.rt.length, end: this.rt.length });
    this.changed();
  }

  canUndo() {
    return this.undoStack.length > 0;
  }

  canRedo() {
    return this.redoStack.length > 0;
  }

  // ---------- Conteúdo ----------

  changed() {
    this.cb.onChange?.();
    this.emitState();
  }

  emitState() {
    this.cb.onState?.(this.current());
  }

  isEmpty() {
    return this.rt.text.trim().length === 0;
  }

  /** @param {RichText|string} content JSON salvo ou RichText */
  setContent(content, { undoable = false, caretEnd = true } = {}) {
    if (undoable) this.pushUndo("set");
    else {
      this.undoStack = [];
      this.redoStack = [];
    }
    this.rt = content instanceof RichText ? content.clone() : RichText.decode(content);
    this.pending = null;
    this.pendingAt = -1;
    const end = this.rt.length;
    this.render(caretEnd ? { start: end, end } : null);
    this.changed();
  }

  /** Coloca um texto no fim (com espaço antes, se precisar). */
  append(text) {
    this.pushUndo("set");
    const needsSpace = this.rt.length > 0 && !/\s$/.test(this.rt.text);
    const at = this.rt.length;
    this.rt.splice(at, at, (needsSpace ? " " : "") + text, PLAIN);
    const end = this.rt.length;
    this.render({ start: end, end });
    this.changed();
  }

  clear() {
    this.setContent(new RichText(""));
  }

  content() {
    return this.rt.trim();
  }

  focus(atEnd = true) {
    this.el.focus({ preventScroll: true });
    if (atEnd) this.setSel(this.rt.length, this.rt.length);
  }
}
