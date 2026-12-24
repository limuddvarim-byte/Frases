// Limpeza do texto lido de imagens e correção de palavras em inglês, sem internet. O vocabulário (words.txt)
// tem cerca de 300 mil palavras, com quantas vezes cada uma aparece em legendas de filmes.
// O Android tem as mesmas regras em Words.java, e os testes dos dois usam os mesmos exemplos.

/** Cada palavra: letras e números, com as aspas de dentro ("don't" é uma só). */
const TOKEN = /[\p{L}\p{N}]+(?:['’][\p{L}]+)*/gu;

/** Abreviações escritas sem a aspa. "were", "well", "ill" e outras que são palavras de verdade ficam de fora. */
const APOSTROPHE = {
  dont: "don't", doesnt: "doesn't", didnt: "didn't", isnt: "isn't", arent: "aren't", wasnt: "wasn't", werent: "weren't",
  couldnt: "couldn't", wouldnt: "wouldn't", shouldnt: "shouldn't", havent: "haven't", hasnt: "hasn't", hadnt: "hadn't",
  aint: "ain't", cant: "can't", wont: "won't", im: "I'm", ive: "I've", youre: "you're", youve: "you've", youll: "you'll",
  theyre: "they're", theyve: "they've", theyll: "they'll", weve: "we've", thats: "that's", whats: "what's", hes: "he's",
  alot: "a lot", alots: "a lot", infact: "in fact", atleast: "at least", aswell: "as well", eachother: "each other", incase: "in case", noone: "no one",
  shes: "she's", whos: "who's", theres: "there's", heres: "here's", wheres: "where's", itll: "it'll", yall: "y'all",
};

/** Letras com o mesmo desenho em maiúscula e minúscula: são as que o leitor troca. */
const SAME_SHAPE = "CKOPSUVWXZ";

/** Palavras comuns que também são nome, título ou lugar: a maiúscula no meio da frase pode estar certa. */
const MAYBE_NAME = new Set(
  ("will chase carol chance christian chip chuck cliff colt cash candy crystal olive opal otto pat penny peg pop pa summer sunny sky skip " +
    "sue victor violet vera wade ward west woody kitty kit captain colonel sergeant sir santa saint uncle professor president pastor " +
    "officer prince princess king chief coach state states street school church park city club county company station world war union " +
    "united university cross white south zoo valley sheriff senator secretary congress court christ christmas scotch swiss polish pole " +
    "poles cuban college center prime minister price stone wood woods wolf snow storm star stars swift shaw page parker porter potter pope " +
    "powers king kings knight o ok us usa pc uk xbox china turkey sunday saturday spring sun stark oscar constitution commander corporal " +
    "private super superior supreme volume chapter part plan code operation project phase point section zone unit x v c k").split(" "),
);

/** Uma letra solta que faz sentido sozinha: "rock n roll", "u", "r", "y". */
const LONE_OK = "aiounry";

/** Depois destas palavras, uma letra maiúscula solta é um nome de verdade ("Plan B", "vitamin C"). */
const LETTER_AFTER = new Set("plan vitamin letter letters option type grade section exhibit hepatitis group team unit gate class model level malcolm mr mrs ms agent form row the an a".split(" "));

/** Palavras que vêm depois de "I": servem para saber se um "1" ou "|" solto é o "I". */
const AFTER_I = new Set(
  ("am was have had do did don't didn't can can't could couldn't will won't would wouldn't should shouldn't know think want need love like " +
    "hate mean guess just never always really still got get see saw said say told tell thought knew feel felt hope swear wish believe " +
    "remember understand promise ain't gotta wanna haven't wasn't must might may went go came come made make").split(" "),
);

/** As palavras miúdas, que o leitor cola na vizinha. */
const SMALL = new Set("a i i'm i'll i've i'd the to of and is it in on for you my me we he she they that this what not be are was do don't can so at with your his her if but or as all out up no it's you're".split(" "));

/** O começo da fala que pede vírgula: "Yes, I do", "Well, that's it". */
const OPENER = /((?:^|[.!?]\s+)["'“(-]*\s*)(yes|yeah|yep|no|nope|well|oh|okay|ok|actually|anyway|by the way) (?=(?:i|i'm|i'll|i've|i'd|he|he's|he'll|she|she's|she'll|it|it's|it'll|we|we're|we'll|we've|they|they're|they'll|that|that's|there|there's|this|don't|let's|you|you're|you'll)(?![\p{L}']))/giu;
/** A perguntinha do fim: "don't you?". */
const TAG = /(?<=\p{L}\s)([\p{L}\p{N}']+) ((?:don't|doesn't|didn't|isn't|aren't|wasn't|weren't|won't|wouldn't|couldn't|shouldn't|can't|haven't|hasn't|hadn't) (?:i|you|he|she|it|we|they)\s*[.?!]?\s*)$/iu;
const NOT_TAG = new Set("why and or but if that what when how because so where who which then well yes no oh".split(" "));
/** Duas frases ligadas por "but". */
const BUT = /((?:[\p{L}\p{N}']+ ){2}[\p{L}\p{N}']+) (but (?:i|i'm|i'll|i've|i'd|he|he's|he'll|she|she's|she'll|it|it's|it'll|we|we're|we'll|we've|they|they're|they'll|that|that's|there|there's|this|don't|let's|you|you're)(?![\p{L}']))/giu;
const NOT_BUT = new Set("nothing anything everything all anyone everyone nobody none not no can't couldn't who".split(" "));
const NAMES = /(?<![\p{L}'@#])(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday|january|february|september|october|november|december|english|american|brazilian|portuguese|brazil|america|europe|england|christmas)(?![\p{L}])/gu;
/** Abreviações: o ponto delas não termina a frase. */
const SHORT = new Set("mr mrs ms dr st vs etc jr sr prof".split(" "));
/** Perguntas pela ordem das palavras: "where are you", "what time is it", "do you know". "Do it now" não é. */
const LEAD = /^(?:(?:and|but|so|well|hey|oh|ok|okay|yes|yeah|no|wait|then)[, ]+)+/i;
const ASK = /^(?:(?:what|where|when|why|who|how|which|whose)(?: (?:time|day|year|kind of \p{L}+|else|much|many|many \p{L}+|long|old|far|often|big|come))? (?:do|does|did|is|are|was|were|am|can|could|will|would|should|have|has|don't|doesn't|didn't|isn't|aren't|wasn't|weren't|can't|couldn't|won't|wouldn't|shouldn't|haven't|hasn't)(?![\p{L}'])(?! (?:done|over|important))|(?:who|what|where|how|when)['’]s |(?:do|have|don't|haven't) (?:i|you|we|they)(?![\p{L}'])(?! (?:dare|ever|worry))|(?!do |have |don't |haven't )(?:do|does|did|is|are|was|were|am|can|could|will|would|should|have|has|don't|doesn't|didn't|isn't|aren't|wasn't|weren't|can't|couldn't|won't|wouldn't|shouldn't|haven't|hasn't) (?:i|you|he|she|it|we|they|this|that|there|your|my|anybody|anyone|someone|somebody)(?![\p{L}']))/iu;
const ASK_TAG = /, (?:don't|doesn't|didn't|isn't|aren't|wasn't|weren't|won't|wouldn't|couldn't|shouldn't|can't|haven't|hasn't|hadn't) (?:i|you|he|she|it|we|they)[.\s]*$/i;

const isUpper = (c) => c !== c.toLowerCase();
const isLower = (c) => c !== c.toUpperCase();
const allUpper = (w) => w === w.toUpperCase() && w !== w.toLowerCase();
const capital = (w) => w[0].toUpperCase() + w.slice(1);

export class Words {
  /** @param {string} text o words.txt: palavra, tabulação e quantas vezes aparece, uma por linha */
  constructor(text) {
    this.count = new Map();
    /** Nomes próprios: "Paris", "Susan". */
    this.names = new Set();
    /** As palavras que podem ser sugeridas (as mais usadas), separadas pelo tamanho. */
    this.byLength = [];
    for (const line of text.split("\n")) {
      const t = line.indexOf("\t");
      if (t < 1) continue;
      const w = line.slice(0, t), n = +line.slice(t + 1);
      const low = w.toLowerCase();
      this.count.set(low, n);
      if (w !== low) this.names.add(low);
      if (n >= 15 && w === low) (this.byLength[w.length] ??= []).push([w, n]);
    }
  }

  /** Quantas vezes a palavra aparece nas legendas; -1 se não existe. */
  freq(w) {
    return this.count.get(w.toLowerCase()) ?? -1;
  }

  /** Se a palavra existe, contando as contrações ("she'll", "dog's") e os números. */
  known(w) {
    const low = w.toLowerCase().replace(/’/g, "'");
    // "sayin", "doin": o "g" que falta é o jeito de falar
    if (low.length >= 5 && low.endsWith("in") && this.freq(`${low}g`) >= 20) return true;
    if (this.count.has(low) || /^\d+(?:st|nd|rd|th|s|am|pm|k|m|d)?$/.test(low)) return true;
    const q = low.indexOf("'");
    if (q < 1) return false;
    const a = low.slice(0, q), b = low.slice(q + 1);
    if (/^(?:s|ll|d|ve|re|m|am|all)$/.test(b)) return this.count.has(a) || a === "y" || a === "ma";
    if (b === "t") return /^(?:don|doesn|didn|isn|aren|wasn|weren|couldn|wouldn|shouldn|haven|hasn|hadn|ain|can|won|mustn|needn|mightn|shan|daren|oughtn)$/.test(a);
    return /^(?:o'clock|c'mon|ma'am|y'all'd|y'know|d'you|who'd've|i'd've|o'\w+|d'\w+)$/.test(low);
  }

  // ---------- Texto lido de uma imagem ----------

  /**
   * Arruma os enganos de quem lê imagem: "l" no lugar de "I", "0" no de "o", maiúscula no meio da palavra ou da
   * frase, letras e riscos soltos. Só mexe quando o resultado é uma palavra de verdade.
   */
  clean(text) {
    return String(text ?? "").split("\n").map((l) => this.cleanLine(l)).filter(Boolean).join("\n");
  }

  cleanLine(line) {
    let s = line.replace(/[‘`´]/g, "'").replace(/[“”]/g, '"').replace(/\s+/g, " ").trim();
    // O risco que é um "I" ("| swear"), e os riscos e símbolos soltos
    s = s.replace(/(^|[\s"(-])[|!1](?=(?:'(?:m|ll|ve|d)\b| ([\p{L}']+)))/gu, (all, before, next) => (next === undefined || AFTER_I.has(next.toLowerCase()) ? `${before}I` : all));
    s = s.replace(/(^|\s)[|\\/_~^*=+<>{}[\]«»°®©•·¢§¥€£¬¦]+(?=\s|$)/gu, "$1").replace(/\s+/g, " ").trim();
    const letters = [...s].filter((c) => /\p{L}/u.test(c));
    const upperLine = letters.filter(isUpper).length > letters.length * 0.6;
    s = s.replace(TOKEN, (w, at, all) => this.cleanWord(w, all, at, upperLine));
    s = this.dropStray(s);
    return this.lowerCase(s, upperLine).replace(/\s+/g, " ").trim();
  }

  cleanWord(w, all, at, upperLine) {
    // "l" no lugar do "I": "l don't", "l'm", "lt's", "lf", "ln", "ls"
    // Letras soletradas ("l-o-l'd") ficam
    if (/^\p{L}(?:['’]|$)/u.test(w) && ((all[at - 1] === "-" && /\p{L}/u.test(all[at - 2] || "")) || all[at + 1] === "-")) return w;
    if (!upperLine) w = w.replace(/(['’])(?:II|Il|lI)$/, "$1ll");
    if (!upperLine && /^l(?:['’](?:m|ll|ve|d)|t|t['’](?:s|ll|d)|f|n|s|sn['’]t)?$/.test(w)) return `I${w.slice(1)}`;
    if (/^\d+$/.test(w) || /^\d+(?:st|nd|rd|th|s|am|pm|k|m|D)$/i.test(w)) return w;
    const inner = [...w.slice(1)];
    const odd = !allUpper(w) && inner.some(isUpper) && !/^(?:Mc|Mac|O['’]|D['’]|De|Di|La|Le|Van|i(?=[A-Z])|[A-Z]{2,}(?:['’]?s)?$)/.test(w);
    if (!odd && this.known(w)) return w;
    // Muda as letras que o leitor confunde até dar uma palavra conhecida
    const variants = [];
    const add = (v) => {
      if (v !== w && /^[\p{L}'’]+$/u.test(v) && this.known(v)) variants.push(v);
    };
    const lows = upperLine ? w.toUpperCase() : w;
    for (const v of [lows, w.replace(/I/g, "l"), upperLine ? w.replace(/[l1]/g, "I") : w.replace(/^[l1]/, "I"), w.replace(/0/g, "o").replace(/1/g, "l").replace(/5/g, "s").replace(/8/g, "B"), w.replace(/0/g, "o").replace(/1/g, "i").replace(/5/g, "s"), w.replace(/rn/g, "m"), w.replace(/vv/gi, "w"), w.replace(/ii/g, "ll"), w.replace(/li/g, "ll")]) {
      add(v);
      // A maiúscula do meio da palavra: "wHat" vira "what", "WHaT" vira "WHAT"
      if (odd || /\d/.test(w)) add(upperLine ? v.toUpperCase() : v[0] + v.slice(1).toLowerCase());
    }
    if (variants.length) {
      const good = odd && !upperLine ? variants.filter((v) => v.slice(1) === v.slice(1).toLowerCase()) : variants;
      const best = (good.length ? good : variants).reduce((a, b) => (this.freq(b) > this.freq(a) ? b : a));
      if (this.freq(best) >= 5 || best.includes("'")) return best;
    }
    // Duas palavras coladas: "goingto", "Idon't"
    if (w.length >= 5 && (isLower(w[0]) || /^I[a-z]/.test(w))) return this.split(w) || w;
    return w;
  }

  /** Duas palavras muito usadas coladas ("goingto", "ofthe"), separadas; uma delas tem de ser das miúdas. */
  split(w, min = 2000) {
    let best = "", top = 0;
    for (let i = 1; i < w.length; i++) {
      const a = w.slice(0, i), b = w.slice(i);
      if (a.length === 1 && a !== "a" && a !== "I") continue;
      if (b.length === 1 || !isLower(b[0]) || a.endsWith("'") || b.startsWith("'")) continue;
      if (!SMALL.has(a.toLowerCase()) && !SMALL.has(b)) continue;
      const fa = a.includes("'") && this.known(a) ? min : this.freq(a), fb = b.includes("'") && this.known(b) ? min : this.freq(b);
      const f = Math.min(fa, fb);
      if (f >= min && f > top) {
        top = f;
        best = `${a} ${b}`;
      }
    }
    return best;
  }

  /** Tira as letras soltas que não querem dizer nada ("I don't x know"). */
  dropStray(s) {
    const parts = s.split(" ");
    const word = (p) => (p || "").replace(/[^\p{L}\p{N}']/gu, "").toLowerCase();
    const out = parts.filter((p, i) => {
      if (!/^\p{L}[,;:]?$/u.test(p)) return true;
      const c = p[0];
      if (LONE_OK.includes(c.toLowerCase())) return true;
      // Letras soltas em sequência ("a b c", "F B I") são soletradas
      if (/^\p{L}[,;:.]?$/u.test(parts[i - 1] || "") && !/^[aiAI]$/.test(parts[i - 1])) return true;
      if (/^\p{L}[,;:.]?$/u.test(parts[i + 1] || "") && !/^[aiAI]$/.test(parts[i + 1])) return true;
      if (isLower(c)) return false;
      // Maiúscula no meio da linha costuma ser nome ("the F train"); nas pontas, só depois de "Plan", "vitamin"...
      if (i > 0 && i < parts.length - 1) return true;
      return LETTER_AFTER.has(word(parts[i - 1])) || (i > 0 && /^\p{Lu}/u.test(parts[i - 1]) && !/^I\b/.test(parts[i - 1]));
    });
    return out.join(" ");
  }

  /** A maiúscula do nada no meio da frase ("I don't know What you want"), só nas letras de mesmo desenho. */
  lowerCase(s, upperLine) {
    if (upperLine) return s;
    const list = [...s.matchAll(TOKEN)];
    const caps = list.filter((m) => isUpper(m[0][0])).length;
    // Título: quase todas as palavras com maiúscula
    if (list.length > 2 && caps > list.length * 0.6) return s;
    const start = (i) => i === 0 || /[.!?:"'“(\[♪#/-]\s*$/.test(s.slice(0, list[i].index));
    let out = "", last = 0;
    list.forEach((m, i) => {
      const w = m[0], low = w.toLowerCase();
      if (start(i) || !SAME_SHAPE.includes(w[0]) || w.slice(1) !== low.slice(1) || w.length < 2 || MAYBE_NAME.has(low)) return;
      if (/['’]s$/.test(w) && !/^(?:what|who|where|when|why|how|she|it)['’]s$/.test(low)) return;
      const f = this.freq(low.replace(/['’].*$/, ""));
      if (f < 300 || this.names.has(low.replace(/['’].*$/, ""))) return;
      // Ao lado de outra maiúscula costuma ser nome ("Central Park")
      const near = (j) => list[j] && !start(j) && isUpper(list[j][0][0]) && !/^I(?:['’]|$)/.test(list[j][0]);
      if (near(i - 1) || near(i + 1)) return;
      out += s.slice(last, m.index) + low[0];
      last = m.index + 1;
    });
    return out + s.slice(last);
  }

  // ---------- Correção de palavras ----------

  /**
   * Corrige as palavras que não existem, as aspas que faltam e os espaços.
   * @returns {{text: string, fixes: Array<{original: string, fixed: string, kind: string}>}}
   */
  fix(text) {
    const fixes = [];
    const put = (original, fixed, kind) => {
      if (original !== fixed) fixes.push({ original, fixed, kind });
      return fixed;
    };
    const src = String(text ?? "");
    let s = src.replace(TOKEN, (w, at) => {
      const low = w.toLowerCase();
      if (w === "i") return put(w, "I", "spelling");
      if (/^i['’](?:m|ll|ve|d)$/.test(w)) return put(w, `I${w.slice(1)}`, "spelling");
      const full = APOSTROPHE[low];
      if (full && (w === low || w === capital(low))) return put(w, w === low ? full : capital(full), full.includes(" ") ? "spacing" : "apostrophe");
      if (low === "lets" && /(?:^|[.!?,;:"-]\s*)$/.test(src.slice(0, at))) return put(w, `${w.slice(0, 3)}'s`, "apostrophe");
      const best = this.suggest(w, src, at);
      return best ? put(w, best, best.includes(" ") ? "spacing" : "spelling") : w;
    });
    return { text: this.punctuate(s, fixes), fixes };
  }

  /** Espaços, pontuação e maiúsculas. Endereços da internet ficam como estão. */
  punctuate(text, fixes) {
    if (/:\/\/|www\.|\S@\S/.test(text)) return text;
    let s = text;
    const go = (re, to, kind, was = "", now = "") => {
      s = s.replace(re, (...m) => {
        const out = typeof to === "function" ? to(...m) : to.replace(/\$(\d)/g, (_, n) => m[n] ?? "");
        if (out !== m[0]) fixes.push({ original: was, fixed: now, kind });
        return out;
      });
    };
    // Espaços: repetidos, antes da pontuação, por dentro dos parênteses e o que falta depois da pontuação
    go(/(\S)[ \u00a0]{2,}(?=\S)/gu, "$1 ", "spacing");
    go(/,(?: *,)+/gu, ",", "punctuation", "", ",");
    go(/([\p{L}\p{N}'")]) +([,;]|[!?]+|\.(?!\.))(?=\p{L})/gu, "$1$2 ", "spacing");
    go(/([\p{L}\p{N}'")]) +([,.!?;:]+)(?=\s|$)/gu, "$1$2", "spacing");
    go(/\( +(?=\S)/gu, "(", "spacing");
    go(/([^\s(]) +\)/gu, "$1)", "spacing");
    go(/([\p{L}\p{N}])([,;])(?=\p{L})/gu, "$1$2 ", "spacing");
    go(/(\p{Ll}{2}|\bI)(\.+)(?=\p{Lu}\p{Ll}|I\b)/gu, "$1$2 ", "spacing");
    go(/(\p{Ll}{2}\.)(?=\p{Ll}{2})(?!(?:com|net|org|br|io|tv|co|gov|edu|app|js|exe|txt|pdf|jpg|png|mp3|mp4)(?!\p{L}))/gu, "$1 ", "spacing");
    go(/(\p{L})([!?]+)(?=\p{L})/gu, "$1$2 ", "spacing");
    // Pontuação repetida ou misturada
    go(/,(?=[.!?])/gu, "", "punctuation");
    go(/(^|[^.!?])\.\.(?![.!?])/gu, "$1...", "punctuation", "", "...");
    go(/\.{4,}/gu, "...", "punctuation", "", "...");
    go(/\?\.(?!\.)/gu, "?", "punctuation", "", "?");
    // Vírgulas: "Yes, I do", "You know him, don't you", "I love you, but I can't stay"
    go(OPENER, "$1$2, ", "punctuation", "", ",");
    go(TAG, (all, a, b) => (NOT_TAG.has(a.toLowerCase()) ? all : `${a}, ${b}`), "punctuation", "", ",");
    go(BUT, (all, a, b) => (NOT_BUT.has(a.split(" ").at(-1).toLowerCase()) ? all : `${a}, ${b}`), "punctuation", "", ",");
    // Maiúsculas: dias, meses e idiomas, e o começo de cada frase
    go(NAMES, (w) => capital(w), "capital");
    const count = (s.match(TOKEN) || []).length;
    const last = s.trim().split(/[.!?]\s+|\n/).at(-1).replace(/^[-"'“(\s]+/, "").replace(LEAD, "");
    const ask = ASK.test(last) || ASK_TAG.test(last);
    // Uma ou duas palavras podem ser só uma expressão guardada: ficam sem ponto
    const whole = count >= 3 || (count === 2 && ask);
    const sentence = whole || /[.!?]$/.test(s.trim());
    if (sentence) go(/^((?:- *|["'“(])*)(\p{Ll})(\p{Ll}*)(?![\p{L}\p{N}])/u, (all, a, b, c) => a + b.toUpperCase() + c, "capital");
    go(/([\p{L}\p{N}.]+)([.!?])(\s+["“(-]?)(\p{Ll})(\p{Ll}*)(?![\p{L}\p{N}])/gu, (all, w, p, sp, b, c) =>
      p === "." && (w.includes(".") || SHORT.has(w.toLowerCase())) ? all : w + p + sp + b.toUpperCase() + c, "capital");
    // O fim: a pergunta com "?", e o ponto que falta
    if (whole) {
      if (/[\p{L}\p{N}]\s*$/u.test(s)) go(/([\p{L}\p{N}])(\s*)$/u, `$1${ask ? "?" : "."}$2`, "punctuation", "", ask ? "?" : ".");
      else if (ask) go(/([\p{L}\p{N}])\.(\s*)$/u, "$1?$2", "punctuation", ".", "?");
    }
    return s;
  }

  /** A palavra certa para uma que não existe; "" quando existe ou não há uma parecida o bastante. */
  suggest(w, all = w, at = 0) {
    const low = w.toLowerCase().replace(/’/g, "'");
    if (w.length < 3 || /\d/.test(w) || !/^[a-z']+$/.test(low)) return "";
    // Sigla ou nome próprio desconhecido, e palavra esticada ("nooo"): ficam
    if (allUpper(w) || /(.)\1\1/.test(low) || w.slice(1) !== low.slice(1)) return "";
    const begins = /(?:^|[.!?"]\s*)$/.test(all.slice(0, at));
    if (isUpper(w[0]) && !begins) return "";
    // "nothin'": o "g" que falta é o jeito de falar
    if (/['’]/.test(all[at + w.length] || "") && low.endsWith("in") && this.known(`${low}g`)) return "";
    const known = this.known(low);
    // Uma palavra raríssima que é outra muito usada com duas letras trocadas ("fro" fica; "waht" não)
    if (known && this.freq(low) !== 0) return "";
    const q = low.indexOf("'");
    if (q >= 0) {
      if (known) return "";
      const base = this.suggest(low.slice(0, q)), tail = low.slice(q);
      return base && !base.includes(" ") && /^'(?:s|ll|d|ve|re)$/.test(tail) ? this.sameCase(w, base + tail) : "";
    }
    const limit = known ? 0.6 : low.length <= 4 ? 1 : low.length <= 7 ? 1.7 : 2.2;
    const min = known ? 5000 : 15;
    let best = "", top = -Infinity;
    for (let n = Math.max(2, low.length - 2); n <= low.length + 2; n++) {
      for (const [c, f] of this.byLength[n] || []) {
        if (f < min) continue;
        const d = distance(low, c, limit);
        if (d > limit) continue;
        const score = Math.log(f) - 5 * d;
        if (score > top) {
          top = score;
          best = c;
        }
      }
    }
    if (!best && !known) best = this.split(low);
    // Palavra curta tem muitas vizinhas, e no começo da frase pode ser um nome: só com muita certeza
    if (best && !best.includes(" ")) {
      const d = distance(low, best);
      if (low.length <= 3 && d > 0.6) return "";
      if (low.length === 4 && top < 4) return "";
      if (isUpper(w[0]) && (d > 1 || top < (low.length >= 7 ? 3 : 5))) return "";
    }
    return best ? this.sameCase(w, best) : "";
  }

  sameCase(w, fixed) {
    return isUpper(w[0]) ? capital(fixed) : fixed;
  }
}

const VOWELS = "aeiouy";

/** A diferença entre duas palavras: trocar a ordem de duas letras ou dobrar uma letra pesa menos. */
export function distance(a, b, limit = 9) {
  const n = a.length, m = b.length;
  let p2 = [], p1 = [], row = [];
  for (let j = 0; j <= m; j++) p1[j] = j * 0.9 + (j ? 0.4 : 0);
  for (let i = 1; i <= n; i++) {
    row = [i * 0.9 + 0.4];
    let low = row[0];
    for (let j = 1; j <= m; j++) {
      const x = a[i - 1], y = b[j - 1];
      let v = p1[j - 1];
      if (x !== y) v += (VOWELS.includes(x) && VOWELS.includes(y) ? 0.7 : 1) + (i === 1 && j === 1 ? 0.6 : 0);
      const del = p1[j] + (i > 1 && x === a[i - 2] ? 0.4 : 0.9), ins = row[j - 1] + (j > 1 && y === b[j - 2] ? 0.4 : 0.9);
      v = Math.min(v, del, ins);
      if (i > 1 && j > 1 && x === b[j - 2] && a[i - 2] === y && x !== y) v = Math.min(v, p2[j - 2] + 0.6);
      row[j] = v;
      if (v < low) low = v;
    }
    // Uma troca de ordem ainda pode vir da linha anterior
    if (low - 0.4 > limit) return limit + 1;
    p2 = p1;
    p1 = row;
  }
  return p1[m];
}
