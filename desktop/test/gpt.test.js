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
import { alignChunks, glossHtml, meaningHtml, notesHtml, fullTranslation, wholeTranslation, wholeLine, isRole, usageSummary, fmtCount, fmtUsd } from "../renderer/lib/gloss.mjs";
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
  // Muitas partes por frase: o limite tem folga, mas continua perto do necessário
  assert.ok(ai.translateLimit(["I gotta take off now, see ya!"]) < 400);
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
  assert.deepEqual(got[0][2], { e: "take off", p: "ir embora", x: 1 });
  assert.ok(got[0].every((k) => k.t === undefined), "sem a frase natural no fim");
  assert.equal(got[1][0].e, "Hello");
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
  assert.deepEqual(got[1], [{ e: "Go", p: "Vá", x: 1 }]);
});

test("tradução natural: os pedaços juntos têm de formar a tradução inteira, senão vai a frase inteira", () => {
  // O caso que saiu estranho: "me dar" + "para mim" (os pedaços não formam a frase em português)
  const bad = [{ e: "Can you", p: "Você pode", x: 0 }, { e: "give it", p: "me dar", x: 0 }, { e: "all", p: "tudo", x: 0 }, { e: "to me?", p: "para mim?", x: 0 }];
  assert.deepEqual(ai.chunksForLine("Can you give it all to me?", "Você pode me dar tudo?", bad), [{ e: "Can you give it all to me?", p: "Você pode me dar tudo?", x: 0 }]);
  // Pedaços certos (pontuação e maiúsculas não contam): ficam como vieram
  const good = [{ e: "Can you", p: "Você pode", x: 0 }, { e: "give it all to me?", p: "me dar tudo?", x: 0 }];
  assert.deepEqual(ai.chunksForLine("Can you give it all to me?", "você pode me dar tudo", good), good);
  // Sem a tradução inteira (resposta antiga): os pedaços como vieram
  assert.deepEqual(ai.chunksForLine("Can you give it all to me?", "", good), good);
  // Expressão marcada com ** sai sem as marcas na parte única
  assert.deepEqual(ai.chunksForLine("I **take off** now", "Eu vou embora agora", [{ e: "x", p: "y", x: 0 }]), [{ e: "I take off now", p: "Eu vou embora agora", x: 0 }]);
  assert.deepEqual(ai.chunksForLine("I **take off** now", "Eu vou embora agora", []), [{ e: "I take off now", p: "Eu vou embora agora", x: 0 }]);
  assert.equal(ai.chunksForLine("Go", "", []), null);
  // Traduções das versões 1.0.14 e 1.0.15 guardam a frase natural no fim: a limpeza a mantém (só a primeira); lixo sai
  assert.deepEqual(ai.cleanChunks([{ e: "Go", p: "Vá", x: 0 }, { t: "  Vá  embora " }, { t: "outra" }, { t: 5 }]), [{ e: "Go", p: "Vá", x: 0 }, { t: "Vá embora" }]);
  assert.equal(ai.cleanChunks([{ t: "só a frase" }]), null);
  // Uma resposta nova com esse formato não deixa a frase natural sobrar nos pedaços
  assert.deepEqual(ai.chunksForLine("Go", "Vá", [{ e: "Go", p: "Vá", x: 0 }, { t: "Vá" }]), [{ e: "Go", p: "Vá", x: 0 }]);
  // As instruções pedem a frase inteira primeiro e mostram exemplos
  assert.match(ai.TRANSLATE_PROMPT, /first write in "t" the translation of the whole line/);
  assert.match(ai.TRANSLATE_PROMPT, /Never translate word by word/);
  assert.match(ai.TRANSLATE_PROMPT, /Prefer fewer, bigger chunks to any piece that sounds wrong/);
  assert.deepEqual(ai.TRANSLATE_SCHEMA.properties.l.items.required, ["i", "t", "c"]);
  assert.equal(ai.cleanChunks("x"), null);
  assert.equal(ai.cleanMeaning([{ w: "", d: "x" }]), null);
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
  assert.match(html, /<span class="g gx"><span class="ge" data-s="8"><span style="font-weight:700">take off<\/span><\/span><span class="gp">ir embora<\/span><\/span>/);
  // Aspas trocadas pelo ChatGPT ainda batem
  assert.ok(alignChunks("Don’t do that", [{ e: "Don't", p: "Não", x: 0 }, { e: "do that", p: "faça isso", x: 0 }]));
  // Faltou um pedaço: a tradução vai inteira embaixo da frase (a natural, se houver)
  assert.equal(alignChunks("Don't do that", [{ e: "Don't", p: "Não", x: 0 }]), null);
  assert.match(glossHtml(content("Don't do that"), [{ e: "Don't", p: "Não", x: 0 }]), /gl-full">Não</);
  assert.match(glossHtml(content("Don't do that"), [{ e: "Don't", p: "Não", x: 0 }, { t: "Não faça isso" }]), /gl-full">Não faça isso</);
  assert.equal(fullTranslation(chunks), "Eu tenho que ir embora agora, até mais!");
  // Palavra por palavra lendo igual à frase natural: nada a mais embaixo
  assert.doesNotMatch(glossHtml(c, [...chunks, { t: "Eu tenho que ir embora agora, até mais!" }]), /gl-whole/);
  assert.equal(fullTranslation([...chunks, { t: "Tenho que ir, até!" }]), "Tenho que ir, até!");
});

test("pedaços que não formam a frase natural: ela vai inteira embaixo; o papel de uma palavra em cinza", () => {
  const car = [{ e: "She", p: "Ela", x: 0 }, { e: "has", p: "tem", x: 0 }, { e: "a", p: "um", x: 0 }, { e: "red", p: "vermelho", x: 0 }, { e: "car.", p: "carro.", x: 0 }, { t: "Ela tem um carro vermelho." }];
  const parts = alignChunks("She has a red car.", car);
  assert.equal(parts.length, 5, "a frase natural não fica embaixo de nenhuma palavra");
  assert.deepEqual(parts.map((p) => p.p), ["Ela", "tem", "um", "vermelho", "carro."]);
  assert.equal(wholeLine(car), "Ela tem um carro vermelho.");
  const html = glossHtml(content("She has a red car."), car);
  assert.match(html, /<span class="ge" data-s="10"><span>red<\/span><\/span><span class="gp">vermelho<\/span>/);
  assert.match(html, /<span class="gl-whole">Ela tem um carro vermelho\.<\/span>$/);
  // Sem tradução no português: o papel entre parênteses, em cinza e itálico
  const q = [{ e: "Does", p: "(pergunta)", x: 0 }, { e: "she", p: "ela", x: 0 }, { e: "know", p: "conhece", x: 0 }, { e: "you?", p: "você?", x: 0 }, { t: "Ela conhece você?" }];
  const qh = glossHtml(content("Does she know you?"), q);
  assert.match(qh, /<span class="gp gn">\(pergunta\)<\/span>/);
  assert.match(qh, /gl-whole">Ela conhece você\?</);
  assert.ok(isRole("(passado)") && isRole(" (pergunta)? "));
  assert.ok(!isRole("(eu) vou") && !isRole("vou") && !isRole("()"));
  assert.equal(wholeTranslation(q), "Ela conhece você?");
  assert.equal(wholeTranslation(car.slice(0, 5)), "");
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
const GPT_PROMPTS_HASH = "c0d5ece4b7e40e41";

// ---------- Identificador de expressões e Selecionador de contexto ----------

/** Resumo das instruções novas (o mesmo no teste do Android). */
const EXPLAIN_PROMPTS_HASH = "ce1c111bdf8bf593";

test("explicações: instruções iguais às do Android, e a tradução continua com as mesmas instruções", () => {
  const hash = crypto
    .createHash("sha256")
    .update([ai.notesPrompt("pt"), ai.notesPrompt("en"), ai.contextPrompt("pt"), ai.contextPrompt("en")].join("\n---\n"))
    .digest("hex")
    .slice(0, 16);
  assert.equal(hash, EXPLAIN_PROMPTS_HASH);
  // O pedido com o Identificador começa com as instruções da tradução, sem mudar nada
  for (const lang of ["pt", "en"]) assert.ok(ai.notesPrompt(lang).startsWith(ai.TRANSLATE_PROMPT + "\n"));
  assert.match(ai.notesPrompt("pt"), /deeper explanation in Brazilian Portuguese/);
  assert.match(ai.notesPrompt("en"), /deeper explanation in simple English/);
  // Entender significado: só a parte marcada, bem simples, pensando no estudante
  assert.match(ai.contextPrompt("pt"), /Explain only the marked part, in Brazilian Portuguese/);
  assert.match(ai.contextPrompt("en"), /Explain only the marked part, in very simple English \(A2 level\)/);
  assert.match(ai.contextPrompt("pt"), /Do not explain or translate the rest of the sentence/);
  assert.match(ai.contextPrompt("pt"), /Think of a beginner: use very simple words/);
  assert.equal(ai.explainLang("en"), "en");
  assert.equal(ai.explainLang("xx"), "pt");
  // Os formatos seguem o modo estrito; a tradução vem antes das explicações
  const check = (s, where) => {
    if (s.type === "object") {
      assert.equal(s.additionalProperties, false, `${where}: additionalProperties`);
      assert.deepEqual([...s.required].sort(), Object.keys(s.properties).sort(), `${where}: todos obrigatórios`);
      for (const [k, v] of Object.entries(s.properties)) check(v, `${where}.${k}`);
    } else if (s.type === "array") check(s.items, `${where}[]`);
  };
  check(ai.TRANSLATE_NOTES_SCHEMA, "tradução com explicações");
  check(ai.CONTEXT_SCHEMA, "entender significado");
  assert.deepEqual(Object.keys(ai.TRANSLATE_NOTES_SCHEMA.properties.l.items.properties), ["i", "t", "c", "n"]);
  const r = openai.buildRequest(ai.contextAsk("pt"), "x", ai.CONTEXT_LIMIT);
  assert.equal(r.model, "gpt-6-luna");
  assert.deepEqual(r.reasoning, { effort: "none" });
  assert.ok(ai.CONTEXT_LIMIT <= 600);
  assert.ok(ai.translateNotesLimit(["I gotta take off now, see ya!"]) < 700);
});

test("Identificador de expressões: a tradução vem com as explicações, em português ou em inglês", async () => {
  const lines = ["I gotta **take off** now, see ya!", "Hello there"];
  const pt = await ai.translateLinesNotes(FAKE_KEY, lines, "pt", opts());
  assert.equal(pt[0].c[2].p, "ir embora");
  assert.deepEqual(pt[0].n.map((n) => n.w), ["take off", "see ya"]);
  assert.match(pt[0].n[0].d, /^Ir embora de um lugar/);
  assert.deepEqual(pt[1].n, [], "sem expressão, sem explicação");
  const last = calls.at(-1).body;
  assert.equal(last.text.format.name, "gloss_notes");
  assert.equal(last.model, "gpt-6-luna");
  const en = await ai.translateLinesNotes(FAKE_KEY, lines.slice(0, 1), "en", opts());
  assert.match(en[0].n[0].d, /^To leave a place/);
  // Respostas estranhas: explicações vazias saem, a tradução fica
  const got = ai.parseTranslationNotes({ l: [{ i: 1, t: "Vá", c: [{ e: "Go", p: "Vá", x: 0 }], n: [{ w: "", d: "x" }, { w: "**Go**", d: "Ir." }] }] }, ["Go"]);
  assert.deepEqual(got[0], { c: [{ e: "Go", p: "Vá", x: 0 }], n: [{ w: "Go", d: "Ir." }] });
  assert.deepEqual(ai.parseTranslationNotes({ l: [{ i: 1, t: "Vá", c: [{ e: "Go", p: "Vá", x: 0 }], n: "lixo" }] }, ["Go"])[0].n, []);
  assert.equal(ai.cleanNotes("lixo"), null);
  assert.deepEqual(ai.cleanNotes([]), []);
});

test("Selecionador de contexto: a parte selecionada vai sozinha e marcada entre [[ ]], e volta explicada", async () => {
  assert.deepEqual(ai.contextInput("I'd have gone there.", 2, 3), { input: "Marked: d\nSentence: I'[[d]] have gone there.", sel: "d" });
  assert.deepEqual(ai.contextInput("I gotta take off now", 7, 17), { input: "Marked: take off\nSentence: I gotta [[take off]] now", sel: "take off" });
  assert.equal(ai.contextInput("Hello  world", 5, 7), null, "só espaço não dá para explicar");
  // A palavra repetida: vale a que foi selecionada
  assert.equal(ai.contextInput("go and go", 7, 9).input, "Marked: go\nSentence: go and [[go]]");
  const pt = await ai.understand(FAKE_KEY, "I gotta take off now, see ya!", 8, 16, "pt", opts());
  assert.equal(pt.s, "take off");
  assert.match(pt.d, /phrasal verb: aqui quer dizer ir embora/);
  assert.equal(pt.ex, "We took off right after lunch.");
  assert.equal(calls.at(-1).body.text.format.name, "context");
  assert.equal(calls.at(-1).body.input, "Marked: take off\nSentence: I gotta [[take off]] now, see ya!");
  const en = await ai.understand(FAKE_KEY, "I gotta take off now, see ya!", 8, 16, "en", opts());
  assert.match(en.d, /here it means to leave/);
  await assert.rejects(ai.understand(FAKE_KEY, "Hi there", 2, 3, "pt", opts()), /Selecione uma palavra/);
});

test("store: explicações do Identificador sincronizadas; os dois recursos não ficam ligados juntos", () => {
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
  assert.equal(st.settings.exprLang, "pt");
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
  assert.equal(st.settings.exprLang, "en");
  assert.equal(st.settings.ctxLang, "pt");
});

test("explicações em HTML: cinza e itálico pelo CSS, sem HTML vindo da resposta", () => {
  assert.equal(notesHtml([{ w: "take off", d: "Ir <b>embora</b>." }]), '<div class="nt-item"><b class="nt-w">take off</b>: Ir &lt;b&gt;embora&lt;/b&gt;.</div>');
  // Cada parte em inglês diz onde começa na frase (para a seleção)
  const html = glossHtml(content("I gotta take off now"), [{ e: "I gotta", p: "Eu tenho que", x: 0 }, { e: "take off now", p: "ir embora agora", x: 1 }]);
  assert.match(html, /<span class="ge" data-s="0"><span>I gotta<\/span><\/span>/);
  assert.match(html, /<span class="ge" data-s="8"><span>take off now<\/span><\/span>/);
});
