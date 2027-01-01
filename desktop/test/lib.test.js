// Regras do texto formatado, revisão, contadores e junção de linhas (as mesmas do app Android).
import { test } from "node:test";
import assert from "node:assert/strict";
import { nightColor, RichText, typedStyle, diffText, PLAIN } from "../renderer/lib/richtext.mjs";
import * as wd from "../renderer/lib/worddiff.mjs";
import { counters, allTime, activeList, whenLabel, dayGroups, dayLabel } from "../renderer/lib/stats.mjs";
import { join, joinPhotos, cleanSent } from "../renderer/lib/textjoin.mjs";

const BLUE = -14329898; // 0xFF2557D6 como int do Java

test("lê o formato salvo pelo Android (inclusive negrito+itálico juntos)", () => {
  const json = JSON.stringify({ t: "Hello world", s: [["bi", 0, 5], ["fg", 6, 11, BLUE], ["sz", 0, 5, 1.3], ["u", 6, 8]] });
  const rt = RichText.decode(json);
  assert.equal(rt.text, "Hello world");
  assert.deepEqual(rt.styleAt(0), { ...PLAIN, b: true, i: true, sz: 1.3 });
  assert.deepEqual(rt.styleAt(6), { ...PLAIN, fg: BLUE, u: true });
  assert.deepEqual(rt.styleAt(10), { ...PLAIN, fg: BLUE });
});

test("grava no formato que o Android entende e volta igual", () => {
  const rt = new RichText("I really mean it");
  rt.setAttr("b", 2, 8, true);
  rt.setAttr("fg", 2, 8, BLUE);
  rt.setAttr("bg", 9, 13, -6574);
  const o = JSON.parse(rt.encode());
  assert.equal(o.t, "I really mean it");
  assert.deepEqual(o.s, [["b", 2, 8], ["fg", 2, 8, BLUE], ["bg", 9, 13, -6574]]);
  assert.ok(RichText.decode(rt.encode()).equals(rt));
});

test("texto sem JSON (frase antiga ou estragada) vira texto simples", () => {
  assert.equal(RichText.decode("just text").text, "just text");
  assert.equal(RichText.decode(null).text, "");
});

test("digitar ao lado de uma palavra formatada sai no estilo padrão; no meio continua", () => {
  const rt = new RichText("I really mean");
  rt.setAttr("b", 2, 8, true);
  assert.equal(typedStyle(rt, 8, 0).b, false, "logo depois da palavra");
  assert.equal(typedStyle(rt, 2, 0).b, false, "logo antes da palavra");
  assert.equal(typedStyle(rt, 5, 0).b, true, "no meio da palavra");
  assert.equal(typedStyle(rt, 2, 3).b, true, "digitando por cima do negrito");
  assert.equal(typedStyle(rt, 8, 0, { b: true }).b, true, "negrito ligado sem seleção");
});

test("descobre o que o teclado mudou, mesmo com letras repetidas", () => {
  assert.deepEqual(diffText("aa", "aaa", 2), { start: 1, removed: 0, inserted: "a" });
  assert.deepEqual(diffText("hello", "help", -1), { start: 3, removed: 2, inserted: "p" });
});

test("cópia para o ChatGPT: negrito vira **palavra**, sem encostar em espaço", () => {
  const rt = new RichText("I really mean it\nbold line ");
  rt.setAttr("b", 2, 9, true);
  rt.setAttr("b", 17, 27, true);
  rt.setAttr("fg", 0, 1, BLUE);
  assert.equal(rt.toMarkdown(), "I **really** mean it\n**bold line** ");
  const w = new RichText("unbelievable");
  w.setAttr("b", 2, 8, true);
  assert.equal(w.toMarkdown(), "un**believ**able");
  const bi = new RichText("wow ok");
  bi.setAttr("b", 0, 3, true);
  bi.setAttr("i", 0, 3, true);
  bi.setAttr("x", 4, 6, true);
  assert.equal(bi.toMarkdown(), "***wow*** ~~ok~~");
  assert.equal(new RichText("plain").hasEmphasis(), false);
});

test("cópia com formatação: <strong> para Word, Google Docs e e-mail", () => {
  const rt = new RichText("a <b> c");
  rt.setAttr("b", 2, 5, true);
  rt.setAttr("fg", 6, 7, BLUE);
  const html = rt.toClipboardHTML();
  assert.match(html, /<strong>&lt;b&gt;<\/strong>/);
  assert.match(html, /<span style="color:rgb\(37, 87, 214\)">c<\/span>/);
});

test("tema Preto AMOLED: a cor escolhida clareia e o marca-texto escurece, só na tela (igual ao Android)", () => {
  const x = (c, hl) => (nightColor(parseInt(c, 16), hl) >>> 0).toString(16);
  assert.equal('ff2557d6 ffc2410c ff0f766e ff16181d ff1e3a8a ff9ca3af ff78350f'.split(" ").map((c) => x(c)).join(" "), 'ff7c9ae6 ffd78361 ff63a5a0 fff2f4f8 ff8e9cc4 ff9ca3af ffb48f7b');
  assert.equal('ffffe58f ffbbf7d0 ffbfdbfe ffe9d5ff'.split(" ").map((c) => x(c, true)).join(" "), 'ff59470a ff264a32 ff334965 ff544466');
  const rt = new RichText("a");
  rt.setAttr("fg", 0, 1, BLUE);
  assert.match(rt.toHTML(), /color:light-dark\(rgb\(37, 87, 214\), rgb\(/);
  assert.match(rt.toClipboardHTML(), /color:rgb\(37, 87, 214\)/);
  assert.match(rt.encode(), new RegExp(String(BLUE)));
});

test("revisão com IA: trocas por palavra e a formatação continua", () => {
  const original = "I dont know what your talking about.";
  const rt = new RichText(original);
  rt.setAttr("b", 2, 6, true); // "dont" em negrito
  const changes = wd.diff(original, "I don't know what you're talking about.");
  assert.equal(changes.length, 2);
  assert.equal(wd.kindOf(changes[0], original, [{ original: "dont", fixed: "don't", kind: "apostrophe" }]), "apóstrofo");
  const { rich, ranges } = wd.apply(rt, changes);
  assert.equal(rich.text, "I don't know what you're talking about.");
  assert.equal(rich.styleAt(2).b, true);
  assert.equal(rich.styleAt(6).b, true, "a palavra corrigida inteira fica em negrito");
  assert.equal(rich.styleAt(8).b, false);
  assert.deepEqual(ranges, [[2, 7], [18, 24]]);
});

test("contadores do dia: apagadas por engano saem do total, aprendidas contam", () => {
  const now = new Date(2026, 11, 5, 15, 0);
  const t = (h) => new Date(2026, 11, 5, h).getTime();
  const yesterday = new Date(2026, 11, 4, 20).getTime();
  const phrases = [
    { id: "a", created: t(9), status: 0, statusAt: 0 },
    { id: "b", created: t(10), status: 1, statusAt: t(11) },
    { id: "c", created: t(11), status: 2, statusAt: t(12) },
    { id: "d", created: yesterday, status: 1, statusAt: t(13) },
  ];
  const c = counters(phrases, 10, now);
  assert.equal(c.total, 2);
  assert.equal(c.learned, 2);
  assert.equal(c.rate, 100);
  assert.equal(c.chip, "Faltam 8");
  assert.equal(c.line, "2 aprendidas ÷ 2 no total = 100% · bom ritmo, continue");
  assert.deepEqual(activeList(phrases).map((p) => p.id), ["a"]);
});

test("zerar contagem de hoje e de todos os tempos (sem apagar frases)", () => {
  const now = new Date(2026, 11, 5, 15, 0);
  const t = (h) => new Date(2026, 11, 5, h).getTime();
  const old = new Date(2026, 10, 1).getTime();
  const phrases = [
    { id: "a", created: old, status: 1, statusAt: old },
    { id: "b", created: t(9), status: 1, statusAt: t(10) },
    { id: "c", created: t(12), status: 0, statusAt: 0 },
    { id: "d", created: t(14), status: 1, statusAt: t(14) },
  ];
  assert.deepEqual([counters(phrases, 10, now).total, counters(phrases, 10, now).learned], [3, 2]);
  assert.deepEqual(allTime(phrases), { total: 4, learned: 3, since: 0 });
  // Zerou hoje às 11h: só conta o que veio depois
  const day = counters(phrases, 10, now, { day: t(11) });
  assert.deepEqual([day.total, day.learned], [2, 1]);
  assert.deepEqual(allTime(phrases, { day: t(11) }), { total: 4, learned: 3, since: 0 });
  // Zerou todos os tempos às 13h: hoje também zera
  const all = counters(phrases, 10, now, { all: t(13) });
  assert.deepEqual([all.total, all.learned], [1, 1]);
  assert.deepEqual(allTime(phrases, { all: t(13) }), { total: 1, learned: 1, since: t(13) });
  // Um zerar de ontem não muda nada hoje
  assert.equal(counters(phrases, 10, now, { day: old }).total, 3);
});

test("datas em português", () => {
  const now = new Date(2026, 11, 5, 15, 0);
  assert.equal(whenLabel(new Date(2026, 11, 5, 9, 5).getTime(), now), "Hoje às 09:05");
  assert.equal(whenLabel(new Date(2026, 11, 4, 22, 0).getTime(), now), "Ontem às 22:00");
  assert.equal(whenLabel(new Date(2026, 2, 1, 8, 0).getTime(), now), "1 de março de 2026 às 08:00");
});

test("juntar linhas de legenda e texto enviado de outro programa", () => {
  assert.equal(join(["You have no idea what", "I've been through."], true), "You have no idea what I've been through.");
  assert.equal(join(["unbeliev-", "able"], true), "unbelievable");
  assert.equal(join(["one", " ", "two"], false), "one\ntwo");
  // Duas fotos: a segunda completa a frase da primeira
  assert.equal(joinPhotos([["I never thought", "I'd see you again,"], ["not after everything."]], true), "I never thought I'd see you again, not after everything.");
  assert.equal(joinPhotos([["one", "two"], ["three", "four"]], false), "one\ntwo three\nfour");
  assert.equal(joinPhotos([["I always knew..."], ["...you'd come back."]], true), "I always knew you'd come back.");
  assert.equal(joinPhotos([["I thought…"], ["Never mind."]], true), "I thought… Never mind.");
  assert.equal(joinPhotos([["unbeliev-"], ["able"]], true), "unbelievable");
  assert.equal(joinPhotos([["..."], ["…"]], true), "... …");
  assert.equal(joinPhotos([[], ["only this"]], true), "only this");
  assert.equal(cleanSent("  Hello there\r\nhow   are you  "), "Hello there how are you");
  assert.equal(cleanSent("x".repeat(5000)).length, 4000);
});

test("apagar frases de um dia: as frases da lista separadas por dia, do mais novo ao mais antigo", () => {
  const now = new Date(2026, 11, 14, 15, 0);
  const at = (d, h) => new Date(2026, 11, d, h).getTime();
  const phrases = [
    { id: "a", created: at(14, 9), status: 0 },
    { id: "b", created: at(14, 0), status: 0 },
    { id: "c", created: at(13, 23), status: 0 },
    { id: "d", created: at(11, 8), status: 0 },
    // Aprendidas e apagadas não estão na lista: não entram
    { id: "e", created: at(11, 9), status: 1 },
    { id: "f", created: at(10, 9), status: 2 },
    { id: "g", created: new Date(2025, 0, 3, 10).getTime(), status: 0 },
  ];
  const days = dayGroups(phrases, now);
  assert.deepEqual(days.map((d) => d.label), ["Hoje", "Ontem", "Sexta-feira, 11 de dezembro", "Sexta-feira, 3 de janeiro de 2025"]);
  assert.deepEqual(days.map((d) => d.ids), [["a", "b"], ["c"], ["d"], ["g"]]);
  assert.equal(days[0].start, new Date(2026, 11, 14).getTime());
  assert.deepEqual(dayGroups([], now), []);
  assert.equal(dayLabel(new Date(2026, 11, 13).getTime(), now), "Ontem");
  // Virada do mês
  assert.equal(dayLabel(new Date(2026, 10, 30).getTime(), new Date(2026, 11, 1, 8)), "Ontem");
});

// ---------- Gerador de exemplos de uso ----------
import { markSegments, plainExample, clampCount, exColor, exMark, exProblem, parseExamples, EX_COLORS, exampleForTranslation, exampleGlossHtml, EX_PALETTE, exColorValue, contrastOnWhite, exTooLight, hexColor } from "../renderer/lib/examples.mjs";

test("exemplos: a expressão entre [[ ]] vira um pedaço marcado; partes separadas também", () => {
  assert.deepEqual(markSegments("The dog barked, so I [[backed away]]."), [
    { t: "The dog barked, so I ", m: false },
    { t: "backed away", m: true },
    { t: ".", m: false },
  ]);
  assert.deepEqual(markSegments("Can you [[pick]] me [[up]]?"), [
    { t: "Can you ", m: false },
    { t: "pick", m: true },
    { t: " me ", m: false },
    { t: "up", m: true },
    { t: "?", m: false },
  ]);
  // Sem marcas: procura o termo; marcas soltas somem
  assert.deepEqual(markSegments("Please Keep on talking.", "keep on"), [
    { t: "Please ", m: false },
    { t: "Keep on", m: true },
    { t: " talking.", m: false },
  ]);
  assert.deepEqual(markSegments("He kept on [[working", "keep on"), [{ t: "He kept on working", m: false }]);
  assert.equal(plainExample("Can you [[pick]] me [[up]]?"), "Can you pick me up?");
});

test("exemplos: quantidade, cor e destaque válidos; resposta limpa e cortada", () => {
  assert.deepEqual([clampCount(0), clampCount(1), clampCount(7.4), clampCount(99), clampCount("x")], [5, 1, 7, 20, 5]);
  assert.equal(exColor("purple")[2], "#7c3aed");
  assert.equal(exColor("nada")[0], "blue");
  assert.equal(EX_COLORS[0][0], "blue", "a padrão é o azul do app");
  assert.deepEqual([exMark("b"), exMark("u"), exMark("")], ["b", "u", "u"]);
  const got = parseExamples({ ok: true, why: "none", note: "", senses: [
    { d: " To choose. ", p: " [pɪk] ", u: "  ", ex: ["A [[pick]].", "  ", "B [[pick]].", "C [[pick]]."] },
    { d: "Empty", ex: [] },
  ] }, 2, false);
  assert.deepEqual(got, { ok: true, senses: [{ c: "", d: "To choose.", p: "/pɪk/", u: "", ex: ["A [[pick]].", "B [[pick]]."] }] });
  // Com definição: só um significado
  assert.equal(parseExamples({ ok: true, senses: [{ d: "a", ex: ["x"] }, { d: "b", ex: ["y"] }] }, 3, true).senses.length, 1);
  assert.deepEqual(parseExamples({ ok: false, why: "wrong_definition", note: " It means X. " }, 3, true), { ok: false, why: "wrong_definition", note: "It means X." });
  assert.equal(parseExamples(null, 3, true).why, "unknown_term");
  assert.match(exProblem("wrong_definition", "pick"), /não está certa para “pick”/);
});

test("exemplos: tradução linha a linha de um exemplo, com a expressão destacada em cima", () => {
  assert.equal(exampleForTranslation("Can you [[pick]] me [[up]]?"), "Can you **pick** me **up**?");
  assert.equal(exampleForTranslation("Please keep on talking.", "keep on"), "Please **keep on** talking.");
  assert.equal(exampleForTranslation("No mark here."), "No mark here.");
  const c = [
    { e: "He", p: "Ele", x: 0 },
    { e: "backed away", p: "se afastou", x: 1 },
    { e: "from the snake.", p: "da cobra.", x: 0 },
    { t: "Ele se afastou da cobra." },
  ];
  const html = exampleGlossHtml("He [[backed away]] from the snake.", "back away", "b", c);
  assert.equal(
    html,
    '<span class="g" data-b="0"><span class="ge">He</span><span class="gp">Ele</span></span>' +
      '<span class="g gx" data-b="1"><span class="ge"><span class="ex-m b">backed away</span></span><span class="gp">se afastou</span></span>' +
      '<span class="g" data-b="2"><span class="ge">from the snake.</span><span class="gp">da cobra.</span></span>',
    "uma tradução só, embaixo dos blocos (a frase natural é igual: não se repete)",
  );
  // Blocos que não batem com o exemplo: o exemplo inteiro em cima e a tradução embaixo
  const off = exampleGlossHtml("He [[backed away]].", "back away", "u", [{ e: "Something else", p: "Outra coisa", x: 0 }]);
  assert.match(off, /^<span class="ge ex-whole-en">He <span class="ex-m u">backed away<\/span>\.<\/span><span class="gl-full">Outra coisa<\/span>$/);
  // A expressão destacada pode ser só uma parte do bloco
  const two = exampleGlossHtml("She has a [[red car]].", "", "u", [
    { e: "She has", p: "Ela tem", x: 0 },
    { e: "a red car.", p: "um carro vermelho.", x: 0 },
    { t: "Ela tem um carro vermelho." },
  ]);
  assert.match(two, /<span class="ge">a <span class="ex-m u">red car<\/span>\.<\/span><span class="gp">um carro vermelho\.<\/span>/);
  assert.doesNotMatch(two, /gl-whole/);
});

test("exemplos: cor da paleta (qualquer cor) e aviso de cor clara demais", () => {
  assert.equal(EX_PALETTE.length, 5);
  assert.ok(EX_PALETTE.every((row) => row.length === 12 && row.every((c) => hexColor(c) === c)));
  assert.deepEqual(exColor("#0E7490"), ["custom", "Personalizada · #0E7490", "#0e7490"]);
  assert.deepEqual(exColor("#2557D6"), EX_COLORS[0], "uma cor pronta pelo código continua com o nome");
  assert.equal(exColorValue("0e7490"), "#0e7490");
  assert.equal(exColorValue("purple"), "purple");
  assert.equal(exColorValue("#zzzzzz"), "blue");
  assert.equal(Math.round(contrastOnWhite("#ffffff")), 1);
  assert.equal(Math.round(contrastOnWhite("#000000")), 21);
  assert.equal(exTooLight("#fbbf24"), true);
  assert.equal(exTooLight("#2557d6"), false);
  assert.equal(EX_COLORS.some(([, , hex]) => exTooLight(hex)), false, "as cores prontas dão para ler");
});
