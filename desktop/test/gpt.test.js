// ChatGPT pela API da OpenAI: pedidos econômicos ao gpt-6-luna, leitura das respostas, tradução
// embaixo de cada parte, meaning e consumo de tokens. Tudo com uma OpenAI de mentira (sem internet).
import { test } from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import crypto from "node:crypto";
import * as openai from "../main/openai.js";
import * as ai from "../main/ai.js";
import { Store } from "../main/store.js";
import { Secure } from "../main/secure.js";
import { RichText } from "../renderer/lib/richtext.mjs";
import { alignChunks, glossHtml, meaningHtml, notesHtml, fullTranslation, wholeTranslation, wholeLine, isRole, isDash, placePieces, pieceTexts, rankMark, usageSummary, fmtCount, fmtUsd } from "../renderer/lib/gloss.mjs";
import { FAKE_KEY, fakeOpenAiFetch, calls } from "./fake-openai.mjs";

const tmp = () => fs.mkdtempSync(path.join(os.tmpdir(), "rf-gpt-"));
const opts = (extra = {}) => ({ fetchImpl: fakeOpenAiFetch, ...extra });

/** Frase formatada no formato salvo (com negrito e sublinhado). */
function content(text, styles = []) {
  return JSON.stringify({ t: text, s: styles });
}

test("os pedidos usam sempre o gpt-6-luna, sem raciocínio extra, sem guardar e com limite de tokens", () => {
  for (const p of [ai.REVIEW, ai.TRANSLATE, ai.MEANING]) {
    const r = openai.buildRequest(p, "x", 123);
    assert.equal(r.model, "gpt-6-luna");
    assert.deepEqual(r.reasoning, { effort: "none" });
    assert.equal(r.store, false);
    assert.equal(r.max_output_tokens, 123);
    assert.equal(r.text.format.type, "json_schema");
    assert.equal(r.text.format.strict, true);
    assert.equal(r.instructions, p.instructions);
  }
});

test("os formatos de resposta seguem as regras do modo estrito da OpenAI", () => {
  const check = (s, where) => {
    if (s.type === "object") {
      assert.equal(s.additionalProperties, false, `${where}: additionalProperties`);
      assert.deepEqual([...s.required].sort(), Object.keys(s.properties).sort(), `${where}: todos obrigatórios`);
      for (const [k, v] of Object.entries(s.properties)) check(v, `${where}.${k}`);
    } else if (s.type === "array") check(s.items, `${where}[]`);
  };
  check(ai.SCHEMA, "revisão");
  check(ai.TRANSLATE_SCHEMA, "tradução");
  check(ai.MEANING_SCHEMA, "meaning");
});

test("as instruções são as mesmas do app Android", () => {
  // O teste do Android (GptTest) confere o mesmo resumo
  const hash = crypto.createHash("sha256").update([ai.SYSTEM_PROMPT, ai.TRANSLATE_PROMPT, ai.MEANING_PROMPT].join("\n---\n")).digest("hex").slice(0, 16);
  assert.equal(hash, GPT_PROMPTS_HASH);
});

test("respostas curtas: limites de tokens pequenos e várias frases por pedido", () => {
  assert.ok(ai.reviewLimit("I dont know") < 300);
  assert.ok(ai.meaningLimit(["take off"]) <= 300);
  // Blocos, frase natural e "como entender": o limite tem folga, mas continua perto do necessário
  assert.ok(ai.translateLimit(["I gotta take off now, see ya!"]) < 1000);
  assert.ok(ai.translateLimit(Array(8).fill("x".repeat(80))) <= 16000);
  assert.ok(ai.BATCH >= 5);
});

test("o texto enviado: frase numa linha, negrito e sublinhado marcados com **", () => {
  const c = content("I gotta take off now,\nsee ya!", [["b", 8, 16], ["u", 22, 28]]);
  assert.equal(ai.lineFor(c), "I gotta **take off** now, **see ya**!");
  assert.equal(ai.translateInput(["Hi", "  Go   away "]), "1. Hi\n2. Go away");
  const q = ai.meaningInput(c);
  assert.deepEqual(q.parts, ["take off", "see ya"]);
  assert.equal(q.input, "Sentence: I gotta **take off** now, **see ya**!\nExplain: **take off**; **see ya**");
  assert.equal(ai.meaningInput(content("nothing marked")), null);
});

test("revisão pelo ChatGPT: devolve a frase corrigida e as correções", async () => {
  const r = await ai.review(FAKE_KEY, "I dont know what your talking about.", opts());
  assert.equal(r.corrected, "I don't know what you're talking about.");
  assert.equal(r.fixes.length, 2);
  const last = calls.at(-1);
  assert.equal(last.path, "/v1/responses");
  assert.equal(last.body.input, "<phrase>I dont know what your talking about.</phrase>");
});

test("tradução: várias frases num pedido, cada parte com o inglês e o português", async () => {
  let used = null;
  const lines = [ai.lineFor(content("I gotta take off now, see ya!", [["b", 8, 16]])), "Hello there friend"];
  const got = await ai.translateLines(FAKE_KEY, lines, opts({ onUsage: (u) => (used = u) }));
  assert.equal(got.length, 2);
  // Os blocos pela estrutura, a frase natural no fim e o "como entender"
  assert.deepEqual(got[0].c, [
    { e: "I gotta", p: "Tenho que", x: 0 },
    { e: "take off", p: "ir embora", x: 1 },
    { e: "now,", p: "agora,", x: 0 },
    { e: "see ya!", p: "até mais!", x: 1 },
    { t: "Tenho que ir embora agora, até mais!" },
  ]);
  assert.deepEqual(got[0].n.map((n) => n.w), ["gotta", "take off"]);
  assert.equal(got[1].c[0].e, "Hello");
  assert.deepEqual(got[1].n, []);
  assert.ok(used.input > 0 && used.output > 0);
});

test("meaning: explicação em inglês de cada destaque", async () => {
  const m = await ai.meaning(FAKE_KEY, content("I gotta take off now", [["b", 8, 16]]), opts());
  assert.equal(m.length, 1);
  assert.equal(m[0].w, "take off");
  assert.match(m[0].d, /leave/);
  assert.ok(m[0].ex);
  await assert.rejects(ai.meaning(FAKE_KEY, content("plain"), opts()), /negrito ou sublinhado/);
});

test("respostas estranhas: partes vazias saem, linhas que faltam ficam sem tradução", () => {
  const got = ai.parseTranslation({ l: [{ i: 2, t: "Vá", c: [{ e: "**Go**", p: " Vá ", x: 1 }, { e: "", p: "", x: 0 }] }, { i: 9, t: "", c: [] }] }, ["Hi", "**Go**"]);
  assert.equal(got[0], null);
  assert.deepEqual(got[1], { c: [{ e: "Go", p: "Vá", x: 1 }, { t: "Vá" }], n: [] });
  // "Como entender" com lixo: só fica o que tem a parte e a explicação
  const n = ai.parseTranslation({ l: [{ i: 1, t: "Oi", c: [{ e: "Hi", p: "Oi", x: 0 }], n: [{ w: "**Hi**", d: " cumprimento " }, { w: "", d: "x" }, 5] }] }, ["Hi"]);
  assert.deepEqual(n[0].n, [{ w: "Hi", d: "cumprimento" }]);
});

test("blocos pela estrutura: ficam como vieram, com a frase natural no fim", () => {
  // A frase do usuário: cada bloco com o seu sentido, mesmo que juntos não formem a frase natural
  const blocks = [{ e: "They had literally", p: "Eles tinham literalmente", x: 0 }, { e: "beat the pants off me", p: "me dado uma surra daquelas", x: 1 }, { e: "before.", p: "antes.", x: 0 }];
  const t = "Eles literalmente já tinham me dado uma surra daquelas antes.";
  assert.deepEqual(ai.chunksForLine("They had literally beat the pants off me before.", t, blocks), [...blocks, { t }]);
  // Sem a tradução inteira: os blocos como vieram
  assert.deepEqual(ai.chunksForLine("Go away", "", [{ e: "Go away", p: "Vá embora", x: 1 }]), [{ e: "Go away", p: "Vá embora", x: 1 }]);
  // Sem blocos: a linha inteira num bloco só (sem as marcas **), com a frase natural
  assert.deepEqual(ai.chunksForLine("I **take off** now", "Eu vou embora agora", []), [{ e: "I take off now", p: "Eu vou embora agora", x: 0 }]);
  assert.equal(ai.chunksForLine("Go", "", []), null);
  // Uma frase natural que veio junto dos blocos não sobra no meio deles
  assert.deepEqual(ai.chunksForLine("Go", "Vá", [{ e: "Go", p: "Vá", x: 0 }, { t: "Outra" }]), [{ e: "Go", p: "Vá", x: 0 }, { t: "Vá" }]);
  // A limpeza mantém só a primeira frase natural; lixo sai
  assert.deepEqual(ai.cleanChunks([{ e: "Go", p: "Vá", x: 0 }, { t: "  Vá  embora " }, { t: "outra" }, { t: 5 }]), [{ e: "Go", p: "Vá", x: 0 }, { t: "Vá embora" }]);
  // O ao pé da letra de uma expressão fica guardado; vazio, não aparece
  assert.deepEqual(ai.cleanChunks([{ e: "Get a grip!", x: 1, l: " pegue  um aperto ", p: "Se controla!" }, { e: "Go", x: 0, l: "", p: "Vá" }]), [{ e: "Get a grip!", p: "Se controla!", x: 1, l: "pegue um aperto" }, { e: "Go", p: "Vá", x: 0 }]);
  assert.equal(ai.cleanChunks([{ t: "só a frase" }]), null);
  assert.equal(ai.cleanChunks("x"), null);
  assert.equal(ai.cleanMeaning([{ w: "", d: "x" }]), null);
  // As instruções: para um aluno iniciante, o que a pessoa quis dizer, as estruturas comparadas com o
  // português, o alinhamento inglês-português completo e a frase natural
  assert.match(ai.TRANSLATE_PROMPT, /Brazilian beginners/);
  assert.match(ai.TRANSLATE_PROMPT, /what the speaker really means here: the intention, not the words/);
  assert.match(ai.TRANSLATE_PROMPT, /the structures the learner needs to understand this line, compared with Portuguese/);
  assert.match(ai.TRANSLATE_PROMPT, /in the form "em inglês \.\.\.; em português \.\.\."/);
  assert.match(ai.TRANSLATE_PROMPT, /A sentence of more than three words is never one block/);
  // O português de cada bloco é copiado da frase natural: juntos, eles formam a frase natural
  assert.match(ai.TRANSLATE_PROMPT, /In "p" copy from "t" the words that say what this block says, exactly as they are written in "t"/);
  assert.match(ai.TRANSLATE_PROMPT, /joined by " … " \("I don't think" = "Acho … não" in "Acho que ele não vem\."\)/);
  assert.match(ai.TRANSLATE_PROMPT, /gets "p" "—" \("Does" = "—"\)/);
  assert.match(ai.TRANSLATE_PROMPT, /then "l" is its word-by-word translation/);
  assert.deepEqual(ai.TRANSLATE_SCHEMA.properties.l.items.required, ["i", "s", "n", "t", "c"]);
  // O ChatGPT escreve os campos nessa ordem: o que a pessoa quis dizer ("s", não é guardado), as
  // estruturas, a frase natural e por fim os blocos, que copiam dela o seu pedaço
  assert.deepEqual(Object.keys(ai.TRANSLATE_SCHEMA.properties.l.items.properties), ["i", "s", "n", "t", "c"]);
  // Em cada bloco, a expressão (x) e o ao pé da letra (l) antes do português
  assert.deepEqual(Object.keys(ai.TRANSLATE_SCHEMA.properties.l.items.properties.c.items.properties), ["e", "x", "l", "p"]);
  // Os exemplos das frases que o usuário mostrou
  assert.match(ai.TRANSLATE_PROMPT, /"It could" = "Isso pode"; "add up to" = "somar" \(x 1, l "adicionar para cima até"\)/);
  assert.match(ai.TRANSLATE_PROMPT, /"We're gonna" = "Vamos"; "get you cleaned up\." = "te limpar\." \(x 1/);
  assert.match(ai.TRANSLATE_PROMPT, /"all the fuckin' padlocks\?" = "tantos malditos cadeados\?"/);
  assert.match(ai.TRANSLATE_PROMPT, /"beat the pants off me" = "me dado uma surra" \(x 1, l "bater as calças de mim"\)/);
  assert.deepEqual(ai.TRANSLATE_SCHEMA.properties.l.items.properties.n.items.required, ["w", "d"]);
});

test("erros da OpenAI viram mensagens em português", () => {
  const e1 = openai.errorFrom(401, JSON.stringify({ error: { code: "invalid_api_key", message: "Incorrect API key" } }));
  assert.ok(e1.keyProblem);
  assert.match(e1.message, /não aceitou a chave/);
  const e2 = openai.errorFrom(429, JSON.stringify({ error: { code: "insufficient_quota", message: "You exceeded your current quota" } }));
  assert.match(e2.message, /sem créditos/);
  assert.ok(e2.keyProblem);
  const e3 = openai.errorFrom(404, JSON.stringify({ error: { code: "model_not_found", message: "The model gpt-6-luna does not exist" } }));
  assert.match(e3.message, /gpt-6-luna/);
  assert.match(openai.errorFrom(429, JSON.stringify({ error: { code: "rate_limit_exceeded", message: "Rate limit" } })).message, /Muitos pedidos/);
  assert.match(openai.errorFrom(503, "").message, /problemas/);
});

test("chave errada, sem internet e resposta cortada", async () => {
  await assert.rejects(ai.review("sk-errada", "hi", opts()), (e) => e.keyProblem && /não aceitou/.test(e.message));
  await assert.rejects(ai.review(FAKE_KEY, "hi", { fetchImpl: async () => { throw new Error("offline"); } }), /Sem conexão/);
  const cut = async () => new Response(JSON.stringify({ status: "incomplete", incomplete_details: { reason: "max_output_tokens" }, output: [], usage: { input_tokens: 10, output_tokens: 5 } }), { status: 200 });
  await assert.rejects(ai.translateLines(FAKE_KEY, ["a"], { fetchImpl: cut }), (e) => e.retry === true);
  assert.equal(await openai.checkKey(FAKE_KEY, fakeOpenAiFetch), true);
  await assert.rejects(openai.checkKey("sk-x", fakeOpenAiFetch), /não aceitou/);
});

test("se o modelo não aceitar 'sem raciocínio', tenta de novo com o mínimo", async () => {
  const efforts = [];
  const f = async (url, o) => {
    const b = JSON.parse(o.body);
    efforts.push(b.reasoning.effort);
    if (b.reasoning.effort === "none") {
      return new Response(JSON.stringify({ error: { message: "Unsupported value: 'reasoning.effort' does not support 'none'", param: "reasoning.effort" } }), { status: 400 });
    }
    return fakeOpenAiFetch(url, o);
  };
  const r = await ai.review(FAKE_KEY, "Fine.", { fetchImpl: f });
  assert.equal(r.corrected, "Fine.");
  assert.deepEqual(efforts, ["none", "low"]);
});

test("custo em dólares pelo preço do gpt-6-luna", () => {
  assert.equal(openai.costOf({ input: 1_000_000, cached: 0, output: 0 }), 0.1);
  assert.equal(openai.costOf({ input: 0, cached: 0, output: 1_000_000 }), 0.5);
  assert.ok(Math.abs(openai.costOf({ input: 1_000_000, cached: 1_000_000, output: 0 }) - 0.01) < 1e-12);
  assert.deepEqual(openai.usageOf({ usage: { input_tokens: 10, input_tokens_details: { cached_tokens: 4 }, output_tokens: 7 } }), { input: 10, cached: 4, output: 7 });
  assert.equal(openai.cleanKey(' "sk-abc​123 "\n'), "sk-abc123");
  assert.ok(openai.isOldKey("sk-ant-api03-x"));
});

test("tradução alinhada embaixo de cada parte, com a formatação do inglês", () => {
  const c = content("I gotta take off now,\nsee ya!", [["b", 8, 16]]);
  const chunks = [{ e: "I gotta", p: "Eu tenho que", x: 0 }, { e: "take off", p: "ir embora", x: 1 }, { e: "now,", p: "agora,", x: 0 }, { e: "see ya!", p: "até mais!", x: 1 }];
  const parts = alignChunks(RichText.decode(c).text, chunks);
  assert.deepEqual(parts.map((p) => [p.start, p.end]), [[0, 8], [8, 17], [17, 22], [22, 29]]);
  const html = glossHtml(c, chunks);
  assert.equal((html.match(/class="g /g) || []).length + (html.match(/class="g"/g) || []).length, 4);
  assert.match(html, /<span class="g gx" data-b="1"><span class="ge" data-s="8"><span style="font-weight:700">take off<\/span><\/span><span class="gp">ir embora<\/span><\/span>/);
  // Aspas trocadas pelo ChatGPT ainda batem
  assert.ok(alignChunks("Don’t do that", [{ e: "Don't", p: "Não", x: 0 }, { e: "do that", p: "faça isso", x: 0 }]));
  // Faltou um pedaço: a tradução vai inteira embaixo da frase (a natural, se houver)
  assert.equal(alignChunks("Don't do that", [{ e: "Don't", p: "Não", x: 0 }]), null);
  assert.match(glossHtml(content("Don't do that"), [{ e: "Don't", p: "Não", x: 0 }]), /gl-full">Não</);
  assert.match(glossHtml(content("Don't do that"), [{ e: "Don't", p: "Não", x: 0 }, { t: "Não faça isso" }]), /gl-full">Não faça isso</);
  assert.equal(fullTranslation(chunks), "Eu tenho que ir embora agora, até mais!");
  // A frase natural embaixo de todos os blocos, só quando diz algo diferente dos blocos juntos
  assert.match(glossHtml(c, [...chunks, { t: "Tenho que ir embora agora, até mais!" }]), /<span class="gl-whole">Tenho que <span class="wp" data-b="1">ir embora<\/span> <span class="wp" data-b="2">agora<\/span>, <span class="wp" data-b="3">até mais<\/span>!<\/span>$/);
  assert.doesNotMatch(glossHtml(c, [...chunks, { t: "Eu tenho que ir embora agora, até mais!" }]), /gl-whole/, "a mesma tradução não aparece duas vezes");
  // Um bloco só com a mesma tradução também não se repete
  assert.doesNotMatch(glossHtml(content("Hi"), [{ e: "Hi", p: "Oi", x: 0 }, { t: "Oi." }]), /gl-whole/);
  assert.equal(wholeLine([{ e: "Hi there", p: "Olá", x: 0 }, { t: "Oi, tudo bem?" }]), "Oi, tudo bem?");
  assert.equal(fullTranslation([...chunks, { t: "Tenho que ir, até!" }]), "Tenho que ir, até!");
});

test("traduções antigas palavra por palavra: a frase natural embaixo; o papel de uma palavra em cinza", () => {
  const car = [{ e: "She", p: "Ela", x: 0 }, { e: "has", p: "tem", x: 0 }, { e: "a", p: "um", x: 0 }, { e: "red", p: "vermelho", x: 0 }, { e: "car.", p: "carro.", x: 0 }, { t: "Ela tem um carro vermelho." }];
  const parts = alignChunks("She has a red car.", car);
  assert.equal(parts.length, 5, "a frase natural não fica embaixo de nenhuma palavra");
  assert.deepEqual(parts.map((p) => p.p), ["Ela", "tem", "um", "vermelho", "carro."]);
  assert.equal(wholeLine(car), "Ela tem um carro vermelho.");
  const html = glossHtml(content("She has a red car."), car);
  // O português muda a ordem: cada pedaço com a posição dele na frase natural
  assert.match(html, /<span class="ge" data-s="10"><span>red<\/span><\/span><span class="gp">vermelho<span class="gord">⑤<\/span><\/span>/);
  assert.match(html, /<span class="gp">carro\.<span class="gord">④<\/span><\/span>/);
  assert.match(html, /<span class="gl-whole"><span class="wp" data-b="0">Ela<\/span> .*<span class="wp" data-b="4">carro<\/span> <span class="wp" data-b="3">vermelho<\/span>\.<\/span>$/);
  // Sem tradução no português: o papel entre parênteses, em cinza e itálico
  const q = [{ e: "Does", p: "(pergunta)", x: 0 }, { e: "she", p: "ela", x: 0 }, { e: "know", p: "conhece", x: 0 }, { e: "you?", p: "você?", x: 0 }, { t: "Ela conhece você?" }];
  const qh = glossHtml(content("Does she know you?"), q);
  assert.match(qh, /<span class="gp gn">\(pergunta\)<\/span>/);
  assert.match(qh, /gl-whole"><span class="wp" data-b="1">Ela<\/span> <span class="wp" data-b="2">conhece<\/span> <span class="wp" data-b="3">você<\/span>\?</);
  assert.ok(isRole("(passado)") && isRole(" (pergunta)? "));
  assert.ok(!isRole("(eu) vou") && !isRole("vou") && !isRole("()"));
  assert.equal(wholeTranslation(q), "Ela conhece você?");
  assert.equal(wholeTranslation(car.slice(0, 5)), "");
});

test("cada bloco com o seu pedaço da frase natural: a posição quando a ordem muda, o traço e o ao pé da letra", () => {
  // "I don't think" vira dois pedaços ("Acho" e "não"); o "não" fica depois do "ele"
  const think = [w2("I don't think", "Acho … não"), w2("he's coming.", "ele … vem."), { t: "Acho que ele não vem." }];
  const pl = placePieces(think);
  assert.equal(pl.all, true);
  assert.equal(pl.reordered, true);
  assert.deepEqual(pl.blocks.map((b) => b.spans.map((x) => [pl.t.slice(x.a, x.b), x.rank])), [[["Acho", 1], ["não", 3]], [["ele", 2], ["vem", 4]]]);
  const th = glossHtml(content("I don't think he's coming."), think);
  assert.match(th, /<span class="gp">Acho<span class="gord">①<\/span> … não<span class="gord">③<\/span><\/span>/);
  assert.match(th, /<span class="gl-whole"><span class="wp" data-b="0">Acho<\/span> que <span class="wp" data-b="1">ele<\/span> <span class="wp" data-b="0">não<\/span> <span class="wp" data-b="1">vem<\/span>\.<\/span>$/);
  // A preposição que vai para a frente: "about" é o "do" do começo
  const about = [w2("I don't know", "Não sei"), w2("what", "que"), w2("you're talking", "você está falando."), w2("about.", "do"), { t: "Não sei do que você está falando." }];
  assert.deepEqual(placePieces(about).blocks.map((b) => b.spans[0].rank), [1, 3, 4, 2]);
  // Mesma ordem do inglês: sem números, e a frase natural não se repete
  const same = [w2("Does", "—"), w2("she know", "Ela sabe"), w2("your name?", "o seu nome?"), { t: "Ela sabe o seu nome?" }];
  const sp = placePieces(same);
  assert.equal(sp.reordered, false);
  assert.equal(sp.blocks[0].dash, true);
  const sh = glossHtml(content("Does she know your name?"), same);
  assert.match(sh, /<span class="ge" data-s="0"><span>Does<\/span><\/span><span class="gp gn gd">—<\/span>/);
  assert.doesNotMatch(sh, /gord|gl-whole/);
  // O hífen separa: o "them" de "see them" é o "-las" de "vê-las"
  assert.equal(placePieces([w2("I can see", "eu possa vê"), w2("them!", "-las!"), { t: "Mãos onde eu possa vê-las!" }]).all, true);
  // Um pedaço que não está na frase natural: sem números (não dá para dizer onde ele fica)
  const off = [w2("It could", "Pode ser"), w2("add up to", "somar", 1), { t: "Isso pode somar." }];
  assert.equal(placePieces(off).all, false);
  assert.doesNotMatch(glossHtml(content("It could add up to"), off), /gord/);
  // A palavra repetida vai para o lugar mais perto do bloco no inglês
  assert.deepEqual(placePieces([w2("a", "que"), w2("b", "que"), { t: "Acho que sim, mas que coisa." }]).blocks.map((b) => b.spans[0].rank), [1, 2]);
  // Sem frase natural (traduções antigas): nada a localizar
  assert.equal(placePieces([w2("Hi", "Oi")]), null);
  assert.equal(rankMark(1), "①");
  assert.equal(rankMark(20), "⑳");
  assert.equal(rankMark(21), "(21)");
  assert.deepEqual(pieceTexts("Acho … não"), ["Acho", "não"]);
  assert.deepEqual(pieceTexts("Espera..."), ["Espera"]);
  assert.ok(isDash("—") && isDash(" - ") && isDash(".") && isDash("") && !isDash("não"));
  // Ao pé da letra: só nas expressões, e só quando diz algo diferente do português
  const lit = [{ e: "Get a grip!", p: "Se controla!", x: 1, l: "pegue um aperto" }, { t: "Se controla!" }];
  assert.match(glossHtml(content("Get a grip!"), lit), /<span class="gp">Se controla!<\/span><span class="glit">ao pé da letra: pegue um aperto<\/span>/);
  assert.doesNotMatch(glossHtml(content("Get a grip!"), [{ ...lit[0], l: "Se controla" }, lit[1]]), /glit/);
  assert.doesNotMatch(glossHtml(content("Get a grip!"), [{ ...lit[0], x: 0 }, lit[1]]), /glit/);
});

test("como entender em HTML: a parte em negrito e a explicação, sem HTML solto", () => {
  const html = notesHtml([{ w: "had beat", d: "“had” + ação = algo que <já> tinha acontecido." }, { w: "Does", d: "só mostra a pergunta." }]);
  assert.equal(html, '<div class="nt-item"><b class="nt-w">had beat</b>: “had” + ação = algo que &lt;já&gt; tinha acontecido.</div><div class="nt-item"><b class="nt-w">Does</b>: só mostra a pergunta.</div>');
  assert.equal(notesHtml(null), "");
});

test("meaning em HTML com a expressão destacada e o exemplo", () => {
  const html = meaningHtml([{ w: "take off", d: "To <leave>.", ex: "I'll take off." }]);
  assert.match(html, /<b class="mn-w">take off<\/b>: To &lt;leave&gt;\./);
  assert.match(html, /Example: “I&#39;ll take off\.”|Example: “I'll take off\.”/);
});

test("consumo: tokens, dólares e quanto ainda dá para usar com o saldo", () => {
  const price = openai.PRICE;
  const none = usageSummary({}, price);
  assert.equal(none.left, null);
  const s = { gptUsage: { input: 30000, cached: 0, output: 20000, cost: 0.013, phrases: 100, phrasesCost: 0.012 }, gptBalance: 5, gptBalanceUsed: 1 };
  const u = usageSummary(s, price);
  assert.equal(u.left, 4);
  assert.equal(u.tokensLeft, Math.floor(4 / (0.013 / 50000)));
  assert.equal(u.phrasesLeft, Math.floor(4 / (0.012 / 100)));
  assert.equal(fmtCount(15384615), "15,4 milhões");
  assert.equal(fmtUsd(0), "US$ 0,00");
  assert.equal(fmtUsd(0.013), "US$ 0,013");
});

test("store: tradução e meaning na frase, sincronizados (null = sem)", () => {
  let t = 1000;
  const st = new Store(tmp(), { now: () => ++t });
  const p = st.add(content("Go"), "Go");
  st.markClean(st.dirtyRecords());
  st.setExtras(p.id, { tr: [{ e: "Go", p: "Vá", x: 0 }] });
  let rec = st.dirtyRecords().find((r) => r.id === p.id);
  assert.deepEqual(rec.data.tr, [{ e: "Go", p: "Vá", x: 0 }]);
  assert.equal(rec.data.mn, null);
  st.markClean([rec]);
  st.setExtras(p.id, { mn: [{ w: "Go", d: "To move.", ex: "Go home." }] });
  st.setExtras(p.id, { tr: null });
  rec = st.dirtyRecords().find((r) => r.id === p.id);
  assert.equal(rec.data.tr, null);
  assert.equal(rec.data.mn[0].w, "Go");
});

test("store: o que vem do outro aparelho traz a tradução; do app antigo, a daqui fica", () => {
  let t = 1000;
  const st = new Store(tmp(), { now: () => ++t });
  const p = st.add(content("Go"), "Go");
  st.setExtras(p.id, { tr: [{ e: "Go", p: "Vá", x: 0 }] });
  // App antigo (sem os campos tr e mn) marcou como aprendida
  st.applyRemote([{ id: p.id, kind: "phrase", modified: 99999, data: { content: p.content, plain: "Go", created: p.created, status: 1, statusAt: 99999 } }]);
  assert.equal(st.find(p.id).status, 1);
  assert.deepEqual(st.find(p.id).tr, [{ e: "Go", p: "Vá", x: 0 }]);
  // App novo tirou a tradução
  st.applyRemote([{ id: p.id, kind: "phrase", modified: 100000, data: { content: p.content, plain: "Go", created: p.created, status: 1, statusAt: 99999, tr: null, mn: [{ w: "Go", d: "To move.", ex: "" }] } }]);
  assert.equal(st.find(p.id).tr, undefined);
  assert.equal(st.find(p.id).mn[0].d, "To move.");
  // Lixo no lugar da tradução é ignorado
  st.applyRemote([{ id: "z", kind: "phrase", modified: 5, data: { content: "{}", plain: "z", created: 1, status: 0, statusAt: 0, tr: "lixo", mn: [{}] } }]);
  assert.equal(st.find("z").tr, undefined);
  assert.equal(st.find("z").mn, undefined);
});

test("store: consumo do ChatGPT e saldo informado", () => {
  let t = 1000;
  const st = new Store(tmp(), { now: () => ++t });
  st.addGptUsage({ input: 100, cached: 0, output: 50 }, 0.5);
  assert.equal(st.gptUsage.calls, 1);
  st.setGptBalance("5");
  st.addGptUsage({ input: 100, cached: 10, output: 50 }, 0.25);
  st.countTranslated(8, 0.25);
  const s = st.settings;
  assert.equal(s.gptBalance, 5);
  assert.equal(s.gptBalanceUsed, 0.25);
  assert.equal(s.gptUsage.input, 200);
  assert.equal(s.gptUsage.cached, 10);
  assert.equal(s.gptUsage.phrases, 8);
  // setSettings não mexe no consumo
  st.setSettings({ gptUsage: null, gptBalance: 999, translateEnabled: true });
  assert.equal(st.settings.gptBalance, 5);
  assert.equal(st.settings.gptUsage.calls, 2);
  assert.equal(st.settings.translateEnabled, true);
  st.resetGptUsage();
  assert.equal(st.gptUsage.calls, 0);
  assert.equal(st.settings.gptBalanceUsed, 0.25, "zerar a contagem não muda o saldo");
});

test("chave da OpenAI separada; a chave antiga da Anthropic sai ao salvar", () => {
  const dir = tmp();
  const s = new Secure(dir, null);
  s.setApiKey("sk-ant-velha");
  assert.equal(s.hasGptKey(), false);
  s.setGptKey("sk-nova");
  const again = new Secure(dir, null);
  assert.equal(again.gptKey(), "sk-nova");
  assert.equal(again.apiKey(), null);
});

/** Resumo das instruções (o mesmo no teste do Android). */
const GPT_PROMPTS_HASH = "84e6c68b02ce10a3";

// ---------- Identificador de expressões e Selecionador de contexto ----------

/** Resumo das instruções do "Entender significado" (o mesmo no teste do Android). */
const CONTEXT_PROMPTS_HASH = "09111796ef2dc581";

test("Entender significado: instruções iguais às do Android; em português traduz, em inglês só explica", () => {
  const hash = crypto
    .createHash("sha256")
    .update([ai.contextPrompt("pt"), ai.contextPrompt("en")].join("\n---\n"))
    .digest("hex")
    .slice(0, 16);
  assert.equal(hash, CONTEXT_PROMPTS_HASH);
  // O Identificador não pede nada ao ChatGPT: as instruções da tradução não mudam
  assert.equal(ai.notesPrompt, undefined);
  assert.equal(ai.translateLinesNotes, undefined);
  // Se a parte marcada for só um pedaço, primeiro a estrutura inteira
  for (const lang of ["pt", "en"]) {
    assert.match(ai.contextPrompt(lang), /If the marked part is only a piece of a bigger structure/);
    assert.match(ai.contextPrompt(lang), /first help the student see the whole structure it belongs to/);
    assert.match(ai.contextPrompt(lang), /Do not explain or translate the rest of the sentence/);
    assert.match(ai.contextPrompt(lang), /Think of a beginner: use very simple words/);
  }
  // Português: tradução e explicação em português. Inglês: sem tradução, tudo em inglês
  assert.match(ai.contextPrompt("pt"), /In "tr" write the Portuguese equivalent of the structure/);
  assert.match(ai.contextPrompt("pt"), /explain it in Brazilian Portuguese/);
  assert.doesNotMatch(ai.contextPrompt("en"), /"tr"/);
  assert.match(ai.contextPrompt("en"), /explain it in very simple English \(A2 level\)/);
  assert.match(ai.contextPrompt("en"), /Write everything in English and do not translate anything into Portuguese/);
  assert.equal(ai.explainLang("en"), "en");
  assert.equal(ai.explainLang("xx"), "pt");
  // Os formatos seguem o modo estrito; a estrutura vem antes da explicação
  const check = (s, where) => {
    assert.equal(s.additionalProperties, false, `${where}: additionalProperties`);
    assert.deepEqual([...s.required].sort(), Object.keys(s.properties).sort(), `${where}: todos obrigatórios`);
  };
  check(ai.contextSchema("pt"), "português");
  check(ai.contextSchema("en"), "inglês");
  assert.deepEqual(Object.keys(ai.contextSchema("pt").properties), ["s", "f", "tr", "d", "ex"]);
  assert.deepEqual(Object.keys(ai.contextSchema("en").properties), ["s", "f", "d", "ex"]);
  const r = openai.buildRequest(ai.contextAsk("en"), "x", ai.CONTEXT_LIMIT);
  assert.equal(r.model, "gpt-6-luna");
  assert.deepEqual(r.reasoning, { effort: "none" });
  assert.deepEqual(r.text.format.schema.required, ["s", "f", "d", "ex"]);
  assert.ok(ai.CONTEXT_LIMIT <= 600);
});

test("Selecionador de contexto: a parte selecionada vai sozinha e marcada entre [[ ]], e volta explicada", async () => {
  assert.deepEqual(ai.contextInput("I'd have gone there.", 2, 3), { input: "Marked: d\nSentence: I'[[d]] have gone there.", sel: "d" });
  assert.deepEqual(ai.contextInput("I gotta take off now", 7, 17), { input: "Marked: take off\nSentence: I gotta [[take off]] now", sel: "take off" });
  assert.equal(ai.contextInput("Hello  world", 5, 7), null, "só espaço não dá para explicar");
  // A palavra repetida: vale a que foi selecionada
  assert.equal(ai.contextInput("go and go", 7, 9).input, "Marked: go\nSentence: go and [[go]]");
  // Em português: a tradução e a explicação; a parte marcada já é a estrutura inteira
  const pt = await ai.understand(FAKE_KEY, "I gotta take off now, see ya!", 8, 16, "pt", opts());
  assert.equal(pt.s, "take off");
  assert.equal(pt.f, "", "a estrutura inteira só aparece se for maior que a parte marcada");
  assert.equal(pt.tr, "ir embora");
  assert.match(pt.d, /phrasal verb: aqui quer dizer ir embora/);
  assert.equal(pt.ex, "We took off right after lunch.");
  assert.equal(calls.at(-1).body.text.format.name, "context");
  assert.equal(calls.at(-1).body.input, "Marked: take off\nSentence: I gotta [[take off]] now, see ya!");
  assert.deepEqual(calls.at(-1).body.text.format.schema.required, ["s", "f", "tr", "d", "ex"]);
  // Só um pedaço ("take" de "take off"): a estrutura inteira vem junto
  const piece = await ai.understand(FAKE_KEY, "I gotta take off now, see ya!", 8, 12, "pt", opts());
  assert.equal(piece.f, "take off");
  assert.equal(piece.tr, "ir embora");
  assert.match(piece.d, /^“Take” faz parte de “take off”/);
  // Em inglês: sem tradução, tudo em inglês
  const en = await ai.understand(FAKE_KEY, "I gotta take off now, see ya!", 2, 6, "en", opts());
  assert.equal(en.s, "gott");
  assert.equal(en.f, "gotta");
  assert.equal(en.tr, "");
  assert.match(en.d, /the spoken form of “got to”/);
  assert.deepEqual(calls.at(-1).body.text.format.schema.required, ["s", "f", "d", "ex"]);
  await assert.rejects(ai.understand(FAKE_KEY, "Hi there", 2, 3, "pt", opts()), /Selecione uma palavra/);
});

test("store: explicações antigas do Identificador continuam sincronizadas; os dois recursos não ficam ligados juntos", () => {
  let t = 1000;
  const st = new Store(tmp(), { now: () => ++t });
  const p = st.add(content("Go"), "Go");
  st.markClean(st.dirtyRecords());
  st.setExtras(p.id, { tr: [{ e: "Go", p: "Vá", x: 1 }], nt: [{ w: "Go", d: "Ir." }] });
  let rec = st.dirtyRecords().find((r) => r.id === p.id);
  assert.deepEqual(rec.data.nt, [{ w: "Go", d: "Ir." }]);
  st.markClean([rec]);
  st.setExtras(p.id, { tr: null, nt: null });
  rec = st.dirtyRecords().find((r) => r.id === p.id);
  assert.equal(rec.data.nt, null);
  // Do outro aparelho: vêm as explicações; do app antigo (sem o campo), ficam as daqui
  st.applyRemote([{ id: p.id, kind: "phrase", modified: 99999, data: { content: p.content, plain: "Go", created: p.created, status: 0, statusAt: 0, tr: [{ e: "Go", p: "Vá", x: 1 }], nt: [{ w: "Go", d: "Ir embora." }] } }]);
  assert.equal(st.find(p.id).nt[0].d, "Ir embora.");
  st.applyRemote([{ id: p.id, kind: "phrase", modified: 100000, data: { content: p.content, plain: "Go", created: p.created, status: 0, statusAt: 0, tr: [{ e: "Go", p: "Vá", x: 1 }] } }]);
  assert.equal(st.find(p.id).nt[0].d, "Ir embora.");
  // Configurações: ligar um desliga o outro; o Identificador liga a tradução; idioma só pt ou en
  assert.equal(st.settings.exprEnabled, false);
  assert.equal("exprLang" in st.settings, false, "o Identificador não tem idioma");
  st.setSettings({ exprEnabled: true });
  assert.equal(st.settings.translateEnabled, true);
  st.setSettings({ ctxEnabled: true });
  assert.equal(st.settings.ctxEnabled, true);
  assert.equal(st.settings.exprEnabled, false);
  st.setSettings({ exprEnabled: true });
  assert.equal(st.settings.ctxEnabled, false);
  st.setSettings({ translateEnabled: false });
  assert.equal(st.settings.exprEnabled, false, "sem tradução, sem Identificador");
  st.setSettings({ exprLang: "en", ctxLang: "fr" });
  assert.equal(st.settings.exprLang, undefined);
  assert.equal(st.settings.ctxLang, "pt");
  st.setSettings({ ctxLang: "en" });
  assert.equal(st.settings.ctxLang, "en");
});

test("tradução em HTML: as expressões marcadas para o Identificador sublinhar pelo CSS", () => {
  assert.match(glossHtml(content("I gotta take off now"), [{ e: "I gotta", p: "Eu tenho que", x: 0 }, { e: "take off now", p: "ir embora agora", x: 1 }]), /<span class="g gx" data-b="1"><span class="ge" data-s="8">/);
  // Cada parte em inglês diz onde começa na frase (para a seleção)
  const html = glossHtml(content("I gotta take off now"), [{ e: "I gotta", p: "Eu tenho que", x: 0 }, { e: "take off now", p: "ir embora agora", x: 1 }]);
  assert.match(html, /<span class="ge" data-s="0"><span>I gotta<\/span><\/span>/);
  assert.match(html, /<span class="ge" data-s="8"><span>take off now<\/span><\/span>/);
});

// ---------- Gerador de exemplos de uso ----------

/** Resumo das instruções do gerador de exemplos (o mesmo no teste do Android). */
const EXAMPLES_PROMPT_HASH = "7bff660537df4e2d";

test("Gerador de exemplos: instruções em inglês iguais às do Android; pedido curto e limite justo", () => {
  const hash = crypto.createHash("sha256").update(ai.EXAMPLES_PROMPT).digest("hex").slice(0, 16);
  assert.equal(hash, EXAMPLES_PROMPT_HASH);
  // Definição errada, termo que não existe ou definição em português: nenhum exemplo
  assert.match(ai.EXAMPLES_PROMPT, /never write examples when there is a problem/);
  assert.match(ai.EXAMPLES_PROMPT, /wrong_definition/);
  assert.match(ai.EXAMPLES_PROMPT, /from short and easy to long and hard/);
  assert.match(ai.EXAMPLES_PROMPT, /wrap the term between \[\[ and \]\]/);
  assert.doesNotMatch(ai.EXAMPLES_PROMPT, /[áéíóúãõç]/i, "as instruções vão em inglês");
  assert.equal(ai.examplesInput("  back   away ", "", 5), "Term: back away\nDefinition: (none)\nExamples per meaning: 5");
  assert.equal(ai.examplesInput("pick", "to choose", 99), "Term: pick\nDefinition: to choose\nExamples per meaning: 20");
  assert.equal(ai.examplesInput("pick", "", 0), "Term: pick\nDefinition: (none)\nExamples per meaning: 5");
  assert.equal(ai.examplesLimit(5, true), 600);
  assert.equal(ai.examplesLimit(20, false), 7500);
  assert.deepEqual(ai.EXAMPLES_SCHEMA.required, ["ok", "why", "note", "senses"]);
});

test("Gerador de exemplos: com definição, sem definição (por significado) e só a quantidade pedida", async () => {
  calls.length = 0;
  let used = null;
  const one = await ai.examples(FAKE_KEY, "back away", "to move backwards because you are afraid", 3, opts({ onUsage: (u, name) => (used = name) }));
  assert.equal(one.ok, true);
  assert.equal(one.senses.length, 1);
  assert.equal(one.senses[0].ex.length, 3, "a resposta trouxe 4: o app mostra só os 3 pedidos");
  assert.equal(one.senses[0].ex[0], "The dog barked, so I [[backed away]].");
  assert.equal(used, "examples");
  const body = calls.at(-1).body;
  assert.equal(body.text.format.name, "examples");
  assert.equal(body.input, "Term: back away\nDefinition: to move backwards because you are afraid\nExamples per meaning: 3");
  assert.equal(body.max_output_tokens, 300 + 3 * 60);
  // Sem definição: um grupo para cada significado, cada um com a quantidade pedida
  const many = await ai.examples(FAKE_KEY, "pick", "", 2, opts());
  assert.deepEqual(many.senses.map((s) => s.d), ["To choose someone or something from a group.", "To take or remove something with your fingers.", "To harvest fruit or crops by hand."]);
  assert.ok(many.senses.every((s) => s.ex.length === 2));
  assert.equal(calls.at(-1).body.max_output_tokens, 300 + 6 * 2 * 60);
});

test("Gerador de exemplos: definição errada, em português ou termo que não existe não geram nada", async () => {
  const wrong = await ai.examples(FAKE_KEY, "pick", "to cook food in an oven", 3, opts());
  assert.equal(wrong.ok, false);
  assert.equal(wrong.why, "wrong_definition");
  assert.equal(wrong.senses, undefined);
  assert.match(wrong.error, /Essa definição não está certa para “pick”/);
  assert.match(wrong.note, /means to choose/);
  const pt = await ai.examples(FAKE_KEY, "back away", "se afastar de algo com medo", 3, opts());
  assert.equal(pt.why, "not_english");
  assert.match(pt.error, /Escreva em inglês/);
  const unknown = await ai.examples(FAKE_KEY, "blorfing", "", 3, opts());
  assert.equal(unknown.why, "unknown_term");
  assert.match(unknown.error, /“blorfing” não parece uma palavra/);
  // Antes de pedir: termo vazio ou grande demais
  const before = calls.length;
  await assert.rejects(ai.examples(FAKE_KEY, "   ", "", 3, opts()), /Escreva uma palavra/);
  await assert.rejects(ai.examples(FAKE_KEY, "x".repeat(81), "", 3, opts()), /até 80 letras/);
  await assert.rejects(ai.examples(FAKE_KEY, "pick", "y".repeat(301), 3, opts()), /até 300 letras/);
  assert.equal(calls.length, before, "nada foi enviado à OpenAI");
});

test("Gerador de exemplos: configurações (destaque, cor e quantidade) ficam dentro do permitido", () => {
  let t = 1000;
  const st = new Store(tmp(), { now: () => ++t });
  assert.equal(st.settings.examplesEnabled, false);
  assert.equal(st.settings.examplesMark, "u");
  assert.equal(st.settings.examplesColor, "blue");
  assert.equal(st.settings.examplesCount, 5);
  st.setSettings({ examplesEnabled: 1, examplesMark: "b", examplesColor: "green", examplesCount: 12 });
  assert.deepEqual([st.settings.examplesEnabled, st.settings.examplesMark, st.settings.examplesColor, st.settings.examplesCount], [true, "b", "green", 12]);
  st.setSettings({ examplesMark: "x", examplesColor: "pink", examplesCount: 500 });
  assert.deepEqual([st.settings.examplesMark, st.settings.examplesColor, st.settings.examplesCount], ["u", "blue", 20]);
  // Tradução automática: liga a tradução linha a linha junto; desligar a tradução desliga a automática
  assert.equal(st.settings.translateAuto, false);
  st.setSettings({ translateAuto: true });
  assert.deepEqual([st.settings.translateAuto, st.settings.translateEnabled], [true, true]);
  st.setSettings({ translateEnabled: false });
  assert.deepEqual([st.settings.translateAuto, st.settings.translateEnabled], [false, false]);
  // Cor da paleta: guardada como #rrggbb (uma cor pronta volta a ser a chave dela)
  st.setSettings({ examplesColor: "#0E7490" });
  assert.equal(st.settings.examplesColor, "#0e7490");
  st.setSettings({ examplesColor: "#15803D" });
  assert.equal(st.settings.examplesColor, "green");
  st.setSettings({ examplesColor: "#12345" });
  assert.equal(st.settings.examplesColor, "blue");
  st.setSettings({ examplesCount: -3 });
  assert.equal(st.settings.examplesCount, 5);
});

// O pedido de outra tradução tem as mesmas palavras no celular (GptTest.alternativeTranslationAsksForAnotherMeaning)
const ALT_INPUT_HASH = "9a9cff38bf401eeb";
test("Refazer numa frase traduzida: manda a tradução anterior e pede outra tradução possível", () => {
  const tr = [
    { e: "She saw", p: "Ela viu", x: false },
    { e: "her  duck.", p: "o pato\ndela.", x: false },
    { t: "Ela viu o pato dela." },
  ];
  const prev = ai.previousOf(tr);
  assert.deepEqual(prev, { t: "Ela viu o pato dela.", c: [{ e: "She saw", p: "Ela viu" }, { e: "her duck.", p: "o pato dela." }] });
  // Sem a frase natural guardada, vale o português dos blocos
  assert.deepEqual(ai.previousOf(tr.slice(0, 2)).t, "Ela viu o pato dela.");
  assert.equal(ai.previousOf(null), null);
  assert.equal(ai.previousOf([]), null);
  const input = ai.translateInput(["Hi", "She saw her duck."], [null, prev]);
  assert.ok(input.startsWith("1. Hi\n2. She saw her duck.\nLine 2 again: the learner asked for another translation"));
  assert.ok(input.includes('Previous: t: "Ela viu o pato dela." c: "She saw" = "Ela viu"; "her duck." = "o pato dela.". Give a different possible translation of line 2.'));
  assert.ok(input.endsWith("Do not repeat the previous translation. Follow all the rules."));
  assert.equal(input.split("\n").length, 3);
  // Sem tradução anterior, o pedido é o de sempre
  assert.equal(ai.translateInput(["Hi"], [null]), "1. Hi");
  assert.equal(crypto.createHash("sha256").update(input).digest("hex").slice(0, 16), ALT_INPUT_HASH);
});

// ---------- Tradução que veio faltando um pedaço ----------

/** OpenAI de mentira que devolve, a cada pedido de tradução, a próxima resposta da lista (e guarda o que foi pedido). */
function scripted(answers) {
  const asked = [];
  const fetchImpl = async (_url, init) => {
    const body = JSON.parse(init.body);
    asked.push(body.input);
    const next = answers[Math.min(asked.length - 1, answers.length - 1)];
    if (next instanceof Error) throw next;
    const text = JSON.stringify(next);
    return new Response(JSON.stringify({ status: "completed", output: [{ type: "message", content: [{ type: "output_text", text }] }], usage: { input_tokens: 100, output_tokens: 50 } }), { status: 200 });
  };
  return { fetchImpl, asked };
}

const DIE = "They're about to die. They should be scared.";
const dieBlocks = [w2("They're about to", "Eles estão prestes a"), w2("die.", "morrer."), w2("They should be", "Deveriam estar"), w2("scared.", "com medo.")];
function w2(e, p, x = 0) {
  return { e, p, x };
}

test("conferência da tradução: blocos que cobrem a frase toda, frase natural inteira e o 'não' nos blocos", () => {
  assert.equal(ai.sentenceCount(DIE), 2);
  assert.equal(ai.sentenceCount("Certo, o seguinte: você me ajuda."), 1);
  assert.equal(ai.sentenceCount('"I\'ll be back," he said. And left'), 2);
  assert.equal(ai.sentenceCount("Wait... what?"), 2);
  assert.equal(ai.negations("Não sei, nunca vi nada. Sem bilhete. Nãotem"), 4);
  assert.equal(ai.englishNegations("No, no. That's not how it works. Y'all ain’t seen nothin' yet. Nobody. Notebook, knot."), 6);
  const c = (blocks, t) => (t === undefined ? blocks : [...blocks, { t }]);
  // A resposta que o usuário viu: parou na primeira frase (blocos e frase natural)
  assert.deepEqual(ai.checkTranslation(DIE, c(dieBlocks.slice(0, 2), "Eles estão prestes a morrer.")), { grade: 0, why: "cut" });
  assert.deepEqual(ai.checkTranslation(DIE, c(dieBlocks, "Eles estão prestes a morrer. Deveriam estar com medo.")), { grade: 2, why: "" });
  // Só a frase natural parou no meio: os blocos servem
  assert.deepEqual(ai.checkTranslation(DIE, c(dieBlocks, "Eles estão prestes a morrer.")), { grade: 1, why: "cut" });
  // Só os blocos pararam no meio: a frase natural serve
  assert.deepEqual(ai.checkTranslation(DIE, c(dieBlocks.slice(0, 2), "Eles estão prestes a morrer. Deveriam estar com medo.")), { grade: 1, why: "cut" });
  // Frase natural mais curta, mas com as mesmas frases: está certa
  assert.equal(ai.checkTranslation("Took you long enough.", c([w2("Took you long enough.", "Até que enfim!")], "Até que enfim!")).grade, 2);
  assert.equal(ai.checkTranslation("Okay, here's the deal. You help me.", c([w2("Okay,", "Certo,"), w2("here's the deal.", "o seguinte:"), w2("You help me.", "você me ajuda.")], "Certo, o seguinte: você me ajuda.")).grade, 2);
  // Um bloco perdeu o "não": diria o contrário da frase
  const off = [w2("Back off!", "Cai fora!"), w2("This is", "Isso é"), w2("none of your business.", "da sua conta.", 1)];
  assert.deepEqual(ai.checkTranslation("Back off! This is none of your business.", c(off, "Cai fora! Isso não é da sua conta.")), { grade: 1, why: "negation" });
  // O português de um bloco que não está na frase natural: pede de novo
  assert.deepEqual(ai.checkTranslation(DIE, c([...dieBlocks.slice(0, 2), w2("They should be", "Eles deveriam estar"), dieBlocks[3]], "Eles estão prestes a morrer. Deveriam estar com medo.")), { grade: 1, why: "piece" });
  // O "não" só na frase natural de uma expressão que não tem "not" no inglês: está certa
  assert.equal(ai.checkTranslation("Nice try.", c([w2("Nice try.", "Boa tentativa.", 1)], "Boa tentativa, mas não.")).grade, 2);
  assert.equal(ai.checkTranslation("I can't wait.", c([w2("I can't wait.", "Mal posso esperar.", 1)], "Mal posso esperar.")).grade, 2);
  // Sem resposta, ou com as marcas de destaque na linha
  assert.deepEqual(ai.checkTranslation(DIE, null), { grade: 0, why: "cut" });
  assert.equal(ai.checkTranslation("I **can't stand** him.", c([w2("I can't stand", "Eu não suporto"), w2("him.", "ele.")], "Eu não suporto ele.")).grade, 2);
});

test("tradução que parou na primeira frase: pede de novo só essa linha, dizendo o que faltou", async () => {
  const ok = { i: 1, t: "Oi.", c: [w2("Hi.", "Oi.")], n: [] };
  const s = scripted([
    { l: [ok, { i: 2, t: "Eles estão prestes a morrer.", c: dieBlocks.slice(0, 2), n: [] }] },
    { l: [{ i: 1, t: "Eles estão prestes a morrer. Deveriam estar com medo.", c: dieBlocks, n: [{ w: "about to", d: "prestes a" }] }] },
  ]);
  const retried = [];
  let spent = 0;
  const got = await ai.translateLines(FAKE_KEY, ["Hi.", DIE], { fetchImpl: s.fetchImpl, onUsage: () => spent++, onRetry: (r) => retried.push(...r) });
  assert.equal(s.asked.length, 2);
  assert.equal(spent, 2);
  // O segundo pedido leva só a linha que faltou, com o aviso do que veio errado
  assert.match(s.asked[1], /^1\. They're about to die\. They should be scared\.\nLine 1 again: your last answer for line 1 was wrong because it stopped before the end of the line/);
  assert.doesNotMatch(s.asked[1], /Hi\./);
  assert.deepEqual(retried.map((r) => r.why), ["cut"]);
  assert.deepEqual(got[0].c, [w2("Hi.", "Oi."), { t: "Oi." }]);
  assert.deepEqual(got[1].c, [...dieBlocks, { t: "Eles estão prestes a morrer. Deveriam estar com medo." }]);
  assert.deepEqual(got[1].n, [{ w: "about to", d: "prestes a" }]);
});

test("tradução que continua cortada: fica sem tradução (meia tradução ensina errado)", async () => {
  const cut = { l: [{ i: 1, t: "Eles estão prestes a morrer.", c: dieBlocks.slice(0, 2), n: [] }] };
  const s = scripted([cut, cut, cut]);
  const got = await ai.translateLines(FAKE_KEY, [DIE], { fetchImpl: s.fetchImpl });
  assert.equal(s.asked.length, 1 + ai.TRANSLATE_RETRIES);
  assert.equal(got[0], null);
  // Na segunda tentativa a internet caiu: fica o melhor que já veio
  const half = { l: [{ i: 1, t: "Eles estão prestes a morrer.", c: dieBlocks, n: [] }] };
  const s2 = scripted([half, new Error("offline")]);
  const got2 = await ai.translateLines(FAKE_KEY, [DIE], { fetchImpl: s2.fetchImpl });
  assert.equal(s2.asked.length, 2);
  // Os blocos cobrem tudo, mas a frase natural parou no meio: ficam só os blocos
  assert.deepEqual(got2[0].c, dieBlocks);
  // No primeiro pedido, o erro vale
  await assert.rejects(ai.translateLines(FAKE_KEY, [DIE], { fetchImpl: scripted([new Error("offline")]).fetchImpl }), /Sem conexão/);
});

test("pedaço que não está na frase natural: pede de novo; se continuar, fica como veio", async () => {
  const t = "Eles estão prestes a morrer. Deveriam estar com medo.";
  const bad = { l: [{ i: 1, t, c: [...dieBlocks.slice(0, 2), w2("They should be", "Eles deveriam estar"), dieBlocks[3]], n: [] }] };
  const good = { l: [{ i: 1, t, c: dieBlocks, n: [] }] };
  const s = scripted([bad, good]);
  const got = await ai.translateLines(FAKE_KEY, [DIE], { fetchImpl: s.fetchImpl });
  assert.match(s.asked[1], /Line 1 again: your last answer for line 1 was wrong because a "p" was not copied from "t"/);
  assert.deepEqual(got[0].c, [...dieBlocks, { t }]);
  const s2 = scripted([bad, bad, bad]);
  const got2 = await ai.translateLines(FAKE_KEY, [DIE], { fetchImpl: s2.fetchImpl });
  assert.equal(s2.asked.length, 3);
  assert.deepEqual(got2[0].c, [...bad.l[0].c, { t }]);
});

test("bloco que perdeu o 'não': pede de novo; se continuar, ficam os blocos e a frase natural", async () => {
  const line = "Back off! This is none of your business.";
  const t = "Cai fora! Isso não é da sua conta.";
  const bad = { l: [{ i: 1, t, c: [w2("Back off!", "Cai fora!", 1), w2("This is", "Isso é"), w2("none of your business.", "da sua conta.", 1)], n: [] }] };
  const good = { l: [{ i: 1, t, c: [w2("Back off!", "Cai fora!", 1), w2("This is none of your business.", "Isso não é da sua conta.", 1)], n: [] }] };
  const s = scripted([bad, good]);
  const got = await ai.translateLines(FAKE_KEY, [line], { fetchImpl: s.fetchImpl });
  assert.match(s.asked[1], /Line 1 again: your last answer for line 1 was wrong because a block lost a negation/);
  assert.deepEqual(got[0].c, [...good.l[0].c, { t }]);
  const s2 = scripted([bad, bad, bad]);
  const got2 = await ai.translateLines(FAKE_KEY, [line], { fetchImpl: s2.fetchImpl });
  assert.equal(s2.asked.length, 3);
  assert.deepEqual(got2[0].c, [...bad.l[0].c, { t }]);
  // Refazer: o pedido de outra tradução continua junto do aviso
  const prev = { t: "Sai!", c: [{ e: line, p: "Sai!" }] };
  const s3 = scripted([bad, good]);
  await ai.translateLines(FAKE_KEY, [line], { fetchImpl: s3.fetchImpl }, [prev]);
  assert.match(s3.asked[1], /Line 1 again: the learner asked for another translation[\s\S]*\nLine 1 again: your last answer/);
});
