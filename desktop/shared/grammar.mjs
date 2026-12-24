// Gramática de inglês sem internet, com o Harper (writewithharper.com, licença Apache-2.0). O mesmo arquivo
// roda no computador (Node) e no Android (numa página sem tela). As palavras erradas são com o words.mjs.

/** Só entram as regras que falam de erro; estilo, pontuação e jeito de escrever ficam de fora. */
const SKIP_KINDS = new Set(["Spelling", "Formatting", "Enhancement", "Style", "Redundancy", "Regionalism", "Readability", "Punctuation", "Capitalization"]);

/** Regras que erram ou implicam com a fala do dia a dia (medidas em milhares de falas de filme). */
const SKIP = new Set(
  ("Gonna Gotta Wanna DoinToDoing AvoidCurses CompoundNouns PossessiveYour FillerWords DisjointPrefixes ItsPossessive MissingTo FindOut " +
    "MassNouns SubjunctiveWasToWere GoodAt PronounContraction MergeWords SplitWords ExpandTimeShorthands ExpandBecause QuantifierNeedsOf " +
    "YeaToYeah HaveTakeALook WereWhere SimplePastToPastParticiple TheProperNounPossessive ThatThan Regionalisms TheyreToTheir " +
    "MissingDeterminer WillNonLemma ThisTypeOfThing IntroCueCommaBeforeThanks MissingPreposition MultipleSequentialPronouns SingleBe " +
    "PronounKnew OrthographicConsistency OkToOkay ThereIsAgreement IfWouldve CondenseAllThe NominalWants AvoidAndAlso QuantifierNumeralConflict").split(" "),
);
const KEEP = new Set(["CapitalizePersonalPronouns", "ItsContraction"]);

/** Verbos em que a concordância é conferida: em "you guys", o "guys" não é verbo. */
const VERBS = new Set(
  ("do does don't doesn't have has haven't hasn't was were wasn't weren't is are am isn't aren't go goes want wants like likes need needs " +
    "know knows think thinks say says see sees get gets make makes take takes come comes look looks work works live lives love loves hate " +
    "hates eat eats drink drinks sleep sleeps speak speaks understand understands feel feels give gives find finds tell tells ask asks " +
    "try tries play plays read reads write writes run runs start starts stop stops help helps believe believes remember remembers").split(" "),
);
/** Repetições que são sempre engano ("to to", "the the"); "had had", "that that" e "no no" podem estar certas. */
const TWICE = new Set("the to a an of and is are in on for with i he she we they my your his at from".split(" "));

/** Erros comuns de quem fala português, que o Harper não pega. */
const OWN = [
  [/\b(?:an? )?(information|advice|furniture|homework|equipment|knowledge|luggage|software)s\b/gi, (_, a) => a],
  [/\b(I|you|we|they) have (\d+|[a-z]+(?:teen|ty)(?:-[a-z]+)?) years old\b/gi, (_, a, n) => `${a} ${/^i$/i.test(a) ? "am" : "are"} ${n} years old`],
  [/\b(he|she) has (\d+|[a-z]+(?:teen|ty)(?:-[a-z]+)?) years old\b/gi, (_, a, n) => `${a} is ${n} years old`],
  [/^(\W*)your welcome(?=\W*$)/i, (m, a) => `${a}${/Y/.test(m) ? "You're" : "you're"} welcome`],
  [/\blook(ing|s|ed)? forward to (see|hear|meet|work|talk|go|do|get|visit|speak)\b/gi, (_, e, v) => `look${e || ""} forward to ${v}${v.toLowerCase() === "get" ? "t" : ""}ing`],
  [/\byour (going|coming|gonna|kidding|joking|lying|welcome to|not|right about|wrong about|talking about|so (?:cute|funny|smart|stupid|beautiful))\b/gi, (m, x) => `${m[0] === "Y" ? "You're" : "you're"} ${x}`],
  [/\b(can|could|will|would|should|must|might) (goes|does|has|plays|wants|likes|needs|knows|thinks|says|sees|gets|makes|takes|comes|works|speaks|understands|eats|helps)\b/gi, (_, a, v) => `${a} ${base(v)}`],
  [/\b[Ii]ts (a|an|the|not|been|okay|ok|over|too|just|really|gonna|going|time|my|your|his|her|our)\b(?! own)/g, (m, x) => `${m[0]}t's ${x}`],
];
const base = (v) => ({ goes: "go", does: "do", has: "have" })[v.toLowerCase()] || v.slice(0, -1);

const LABEL = { Agreement: "agreement", Repetition: "duplicate" };

/** As trocas de uma frase, sem uma em cima da outra: [{start, end, text, kind}]. */
function pick(text, groups) {
  const out = [];
  for (const [rule, lints] of Object.entries(groups)) {
    for (const lint of lints) {
      const span = lint.span(), kind = lint.lint_kind();
      if (!KEEP.has(rule) && (SKIP.has(rule) || SKIP_KINDS.has(kind))) continue;
      const first = lint.suggestions()[0];
      if (!first) continue;
      // O Harper conta letras, e o JavaScript conta pares: um emoji antes desloca
      const start = [...text].slice(0, span.start).join("").length, end = [...text].slice(0, span.end).join("").length;
      const was = text.slice(start, end), how = first.kind();
      let now = first.get_replacement_text();
      if (how === 1) now = "";
      else if (how === 2) now = was + now;
      if (now === was || (!now && !/Repeat/.test(rule))) continue;
      const a = was.trim().toLowerCase().replace(/’/g, "'"), b = now.trim().toLowerCase();
      if (a === b && rule !== "CapitalizePersonalPronouns") continue;
      if (kind === "Agreement" && rule !== "AnA" && a.split(" ").length === 1 && !VERBS.has(a)) continue;
      // "What'd he say?": o "'d" é o "did"
      if (kind === "Agreement" && /['’]d(?: \p{L}+)? $/iu.test(text.slice(0, start))) continue;
      if (/Repeat/.test(rule) && !TWICE.has(a.split(/\s+/)[0])) continue;
      // "there" não vira "their", "let" não vira "let's", "me and you" é o jeito de falar
      if (/^(?:there|let|turkey|find|how|too|unh|me and .*|will has)$/.test(a) || b === a.replace(/os$/, "oes")) continue;
      // "an SUV", "an' that": o som ou a gíria que o Harper não conhece
      if (rule === "AnA" && /^(?:['’]|\s+[A-Z]{2,})/.test(text.slice(end))) continue;
      out.push({ start, end, text: now, kind: LABEL[kind] || "grammar" });
    }
  }
  return out.sort((x, y) => x.start - y.start || y.end - x.end).filter((c, i, l) => !l.slice(0, i).some((p) => p.end > c.start));
}

/**
 * Corrige a gramática de um texto.
 * @param {(text: string) => Promise<object>} lint o organizedLints do Harper
 * @returns {Promise<{text: string, fixes: Array<{original: string, fixed: string, kind: string}>}>}
 */
export async function fixGrammar(lint, text) {
  let s = String(text ?? "");
  const fixes = [];
  for (const [re, to] of OWN) {
    s = s.replace(re, (...m) => {
      const now = to(...m);
      if (now !== m[0]) fixes.push({ original: m[0], fixed: now, kind: "grammar" });
      return now;
    });
  }
  // Uma correção pode mostrar outra ("He don't knows"): no máximo mais uma volta
  for (let round = 0; round < 2; round++) {
    const list = pick(s, await lint(s));
    if (!list.length) break;
    for (const c of list.reverse()) {
      fixes.push({ original: s.slice(c.start, c.end).trim(), fixed: c.text.trim(), kind: c.kind });
      s = s.slice(0, c.start) + c.text + s.slice(c.end);
    }
  }
  return { text: s, fixes };
}

/** Abre o Harper. `url` é a pasta dele. */
export async function openHarper(harper, binary) {
  const linter = new harper.LocalLinter({ binary, dialect: harper.Dialect.American });
  await linter.setup();
  return (text) => linter.organizedLints(text, { language: "plaintext" });
}
