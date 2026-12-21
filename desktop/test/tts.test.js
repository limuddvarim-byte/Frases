// Pedidos para a IA (revisar e significado do negrito) e áudio das frases com o ElevenLabs.
import { test } from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { RichText } from "../renderer/lib/richtext.mjs";
import { reviewPrompt, meaningPrompt, boldParts, withBoldMarks, AI_TARGETS } from "../renderer/lib/prompts.mjs";
import * as tts from "../main/tts.js";
import { Secure } from "../main/secure.js";
import { Store } from "../main/store.js";
import { fakeElevenFetch, calls, FAKE_KEY, NO_VOICES_KEY } from "./fake-eleven.mjs";

const tmp = () => fs.mkdtempSync(path.join(os.tmpdir(), "rf-tts-"));

function rich(text, bold) {
  const rt = new RichText(text);
  for (const word of bold) {
    const a = text.indexOf(word);
    rt.setAttr("b", a, a + word.length, true);
  }
  return rt;
}

// A mesma frase de exemplo e os mesmos textos esperados estão no teste do Android (AiPromptsTest.java)
const SAMPLE = rich("I really look forward to seeing you\nnext week", ["look forward"]);

test("pedido de revisão: em inglês, pede resposta em inglês, frase numa linha", () => {
  assert.equal(
    reviewPrompt(SAMPLE),
    [
      "Please proofread this English sentence. Correct any grammar, spelling and punctuation mistakes, if there are any, keeping my original meaning and wording as much as possible.",
      "",
      'Sentence: "I really look forward to seeing you next week"',
      "",
      "Reply only in English, in this format:",
      "Corrected sentence: (the corrected sentence, or the same sentence if it is already correct)",
      'Changes: (each change with a short explanation of why it was needed, or "No mistakes found.")',
    ].join("\n"),
  );
});

test("pedido do significado: a expressão em negrito, e corrigir se estiver errada ou incompleta", () => {
  assert.deepEqual(boldParts(SAMPLE), ["look forward"]);
  assert.equal(withBoldMarks(SAMPLE), "I really **look forward** to seeing you next week");
  assert.equal(
    meaningPrompt(SAMPLE),
    [
      'I am learning English. In the sentence below, I marked in bold the expression I want to understand: "look forward".',
      "",
      'Sentence: "I really **look forward** to seeing you next week"',
      "",
      "Please:",
      "1. Check whether the bold expression is correct and complete as used in this sentence. If it is wrong or incomplete (for example, a missing word or particle, or the wrong preposition), correct it and show the full expression and the corrected sentence.",
      "2. Explain what it means in this context, in simple English.",
      "3. Give 2 more example sentences using it with the same meaning.",
      "",
      "Reply only in English.",
    ].join("\n"),
  );
});

test("pedido do significado com duas expressões em negrito", () => {
  const rt = rich("He gave up smoking and took up running", ["gave up", "took up"]);
  const p = meaningPrompt(rt);
  assert.match(p, /the expressions I want to understand: "gave up" and "took up"\./);
  assert.match(p, /Sentence: "He \*\*gave up\*\* smoking and \*\*took up\*\* running"/);
  assert.match(p, /Check whether each bold expression is correct/);
  assert.match(p, /Explain what each one means/);
  assert.deepEqual(boldParts(rich("a b c", [])), []);
});

test("ChatGPT e Claude recebem o pedido no endereço; o Gemini abre para colar", () => {
  const prompt = reviewPrompt(SAMPLE);
  const [gpt, claude, gemini] = AI_TARGETS;
  assert.equal(new URL(gpt.url(prompt)).searchParams.get("q"), prompt);
  assert.equal(new URL(gpt.url(prompt)).hostname, "chatgpt.com");
  assert.equal(new URL(claude.url(prompt)).searchParams.get("q"), prompt);
  assert.equal(new URL(claude.url(prompt)).pathname, "/new");
  assert.equal(gemini.url(prompt), "https://gemini.google.com/app");
  assert.equal(gemini.prefills, false);
});

test("ElevenLabs: lista as vozes da conta com rótulos em português", async () => {
  const voices = await tts.listVoices(FAKE_KEY, fakeElevenFetch);
  assert.deepEqual(voices.map((v) => v.id), ["voz-sarah", "voz-george"]);
  assert.equal(voices[0].info, "feminina · jovem · americano · confident · entertainment tv");
  assert.equal(voices[1].info, "masculina · meia-idade · britânico · warm · narrative story");
  const last = calls.at(-1);
  assert.equal(last.path, "/v2/voices");
  assert.equal(last.query.page_size, "100");
});

test("ElevenLabs: chave errada vira mensagem em português que pede outra chave", async () => {
  await assert.rejects(tts.listVoices("chave-errada", fakeElevenFetch), (e) => e.keyProblem && /recusou a chave/.test(e.message));
  await assert.rejects(tts.listVoices("", fakeElevenFetch), (e) => e.keyProblem);
});

test("ElevenLabs: biblioteca em inglês, adicionar voz e gerar o áudio", async () => {
  const r = await tts.searchLibrary(FAKE_KEY, "calm", 0, fakeElevenFetch);
  assert.equal(r.voices.length, 1);
  assert.deepEqual({ ...r.voices[0], preview: "" }, { id: "lib-maya", ownerId: "dono-1", name: "Maya - calm teacher", info: "feminina · jovem · americano · calm · informative educational", preview: "", added: false, freeOk: true });
  assert.equal(calls.at(-1).query.language, "en");
  assert.equal(calls.at(-1).query.search, "calm");

  const id = await tts.addLibraryVoice(FAKE_KEY, "dono-1", "lib-maya", "Maya", fakeElevenFetch);
  assert.equal(id, "lib-maya-na-conta");
  assert.deepEqual(calls.at(-1).body, { new_name: "Maya" });

  const audio = await tts.speak(FAKE_KEY, id, "  Hello,\n  world  ", fakeElevenFetch);
  assert.ok(audio.length > 100);
  const call = calls.at(-1);
  assert.equal(call.path, "/v1/text-to-speech/lib-maya-na-conta");
  assert.equal(call.query.output_format, "mp3_44100_128");
  assert.deepEqual(call.body, { text: "Hello, world", model_id: "eleven_multilingual_v2" });
});

test("ElevenLabs: chave sem a permissão Voices diz qual permissão falta e onde ativar", async () => {
  await assert.rejects(tts.listVoices(NO_VOICES_KEY, fakeElevenFetch), (e) =>
    e.keyProblem
    && /foi reconhecida, mas não tem a permissão Voices \(leitura\)/.test(e.message)
    && /Developers → API Keys/.test(e.message)
    && !/recusou/.test(e.message));
  // Mesmo sem o código, pela mensagem
  assert.match(tts.errorFrom(403, JSON.stringify({ detail: { message: "Missing permission text_to_speech for this API key" } })).message, /não tem a permissão Text to Speech/);
  // Chave recusada mostra o que o ElevenLabs disse
  assert.match(tts.errorFrom(401, JSON.stringify({ detail: { status: "invalid_api_key", message: "Invalid API key" } })).message, /recusou a chave \(“Invalid API key”\)/);
});

test("chave colada com espaços, quebra de linha, caracteres invisíveis ou aspas", () => {
  assert.equal(tts.cleanKey("  sk_abc123\n"), "sk_abc123");
  assert.equal(tts.cleanKey("\u200Bsk_abc\u200D123\uFEFF"), "sk_abc123");
  assert.equal(tts.cleanKey("“sk_abc 123”"), "sk_abc123");
  assert.equal(tts.cleanKey("'sk_abc123'"), "sk_abc123");
  assert.equal(tts.cleanKey(null), "");
});

test("ElevenLabs: erros comuns em português", () => {
  const msg = (status, body) => tts.errorFrom(status, JSON.stringify(body)).message;
  assert.match(msg(401, { detail: { status: "quota_exceeded", message: "This request exceeds your quota." } }), /créditos do ElevenLabs acabaram/);
  assert.match(msg(401, { detail: { status: "missing_permissions", message: "missing text_to_speech" } }), /não tem uma permissão que o app precisa/);
  assert.match(msg(400, { detail: { status: "voice_not_found", message: "A voice with the voice_id x was not found." } }), /Escolha outra/);
  assert.match(msg(402, { detail: { status: "free_users_not_allowed", message: "Free users cannot use library voices via the API" } }), /plano grátis/);
  assert.match(msg(429, { detail: { status: "too_many_concurrent_requests", message: "busy" } }), /Tente de novo/);
  assert.match(msg(422, { detail: [{ msg: "field required" }] }), /ElevenLabs: field required/);
  assert.match(tts.errorFrom(500, "<html>").message, /problemas agora/);
});

// Os mesmos exemplos estão no teste do celular (AiAudioTest.audioFileNameLikeOnTheComputer)
export const NAME_SAMPLES = [
  ["Break a leg", "Break a leg - 1aaf21b3.mp3"],
  ["  What's up?\n", "What's up - 048e863d.mp3"],
  ['a/b: c*d? "e" <f>|g\\h', "a b c d e f g h - 99ad4634.mp3"],
  ["...Hidden.  ", "Hidden - e74a6a7e.mp3"],
  ["", "frase - ae52d1a5.mp3"],
  ["This is a very long phrase that goes well beyond the eighty character limit for names", "This is a very long phrase that goes well beyond the eighty character limit for - 82134c6c.mp3"],
];

test("nome do arquivo do áudio: o texto da frase, sem os caracteres proibidos (igual ao do celular)", () => {
  for (const [text, name] of NAME_SAMPLES) assert.equal(tts.audioFileName("voz-sarah", text), name, JSON.stringify(text));
  assert.notEqual(tts.audioFileName("voz-george", "Break a leg"), tts.audioFileName("voz-sarah", "Break a leg"), "outra voz, outro arquivo");
  assert.equal(tts.audioFileName("voz-sarah", "Break   a\tleg"), "Break a leg - 1aaf21b3.mp3", "espaços extras não mudam o áudio");
  // Corta antes de um emoji partido ao meio
  const cut = tts.audioFileName("v", "a".repeat(79) + "😀b");
  assert.equal(cut.split(" - ")[0], "a".repeat(79));
  assert.ok(tts.isAudioFile("Break a leg - 1aaf21b3.mp3"));
  assert.ok(!tts.isAudioFile("minha música.mp3"));
});

test("áudios na pasta escolhida: um mp3 por frase, com o texto no nome; nada é apagado", () => {
  const dir = path.join(tmp(), "Rascunho de Frases");
  const cache = new tts.AudioCache(dir);
  assert.equal(cache.has("v1", "Hello"), false);
  cache.write("v1", "Hello  world", Buffer.from("abc"));
  assert.ok(fs.existsSync(path.join(dir, tts.audioFileName("v1", "Hello world"))));
  assert.match(fs.readdirSync(dir).join(","), /^Hello world - [0-9a-f]{8}\.mp3$/);
  assert.equal(cache.has("v1", "Hello world"), true, "espaços extras não mudam o áudio");
  assert.equal(cache.has("v2", "Hello world"), false, "outra voz, outro áudio");
  assert.equal(cache.read("v1", "Hello world").toString(), "abc");
  assert.equal(cache.prune, undefined, "a pasta é sua: o app não apaga áudios");
});

test("áudios guardados do jeito antigo vão para a pasta escolhida", () => {
  const base = tmp();
  const legacy = path.join(base, "audio");
  fs.mkdirSync(legacy);
  fs.writeFileSync(path.join(legacy, `${tts.audioKey("v1", "Old one")}.mp3`), "old");
  const cache = new tts.AudioCache(path.join(base, "Música"), legacy);
  assert.equal(cache.has("v1", "Old one"), true);
  assert.equal(fs.readFileSync(path.join(base, "Música", tts.audioFileName("v1", "Old one")), "utf8"), "old");
  assert.deepEqual(fs.readdirSync(legacy), []);
});

test("trocar a pasta leva os áudios do app e deixa os outros arquivos", () => {
  const base = tmp();
  const a = new tts.AudioCache(path.join(base, "a"));
  a.write("v1", "One", Buffer.from("1"));
  a.write("v1", "Two", Buffer.from("2"));
  fs.writeFileSync(path.join(base, "a", "minha música.mp3"), "x");
  fs.mkdirSync(path.join(base, "b"));
  fs.writeFileSync(path.join(base, "b", tts.audioFileName("v1", "Two")), "já estava");
  assert.equal(a.moveTo(path.join(base, "b")), 1);
  const b = new tts.AudioCache(path.join(base, "b"));
  assert.equal(b.read("v1", "One").toString(), "1");
  assert.equal(b.read("v1", "Two").toString(), "já estava", "o que já estava lá fica como está");
  assert.deepEqual(fs.readdirSync(path.join(base, "a")).sort(), [tts.audioFileName("v1", "Two"), "minha música.mp3"].sort());
  assert.equal(b.moveTo(path.join(base, "b")), 0);
});

test("pasta que não dá para gravar: mensagem que manda escolher outra", () => {
  const base = tmp();
  fs.writeFileSync(path.join(base, "arquivo"), "não é pasta");
  const cache = new tts.AudioCache(path.join(base, "arquivo", "dentro"));
  assert.throws(() => cache.write("v1", "Hi", Buffer.from("x")), (e) => e.folderProblem && /Escolha outra pasta em Configurações → Áudio das frases/.test(e.message));
  assert.throws(() => cache.ensureDir(), (e) => e.folderProblem);
});

test("prévia da voz: só endereços conhecidos", async () => {
  const ok = await tts.fetchPreview("https://storage.googleapis.com/eleven-public-prod/teste/sarah.mp3", fakeElevenFetch);
  assert.ok(ok.length > 100);
  await assert.rejects(tts.fetchPreview("https://exemplo.com/x.mp3", fakeElevenFetch));
  await assert.rejects(tts.fetchPreview("http://storage.googleapis.com/x.mp3", fakeElevenFetch));
});

test("chave do ElevenLabs guardada separada da chave da Anthropic", () => {
  const dir = tmp();
  const s = new Secure(dir, null);
  s.setApiKey("sk-ant-1");
  s.setElevenKey("sk_el_2");
  const again = new Secure(dir, null);
  assert.equal(again.apiKey(), "sk-ant-1");
  assert.equal(again.elevenKey(), "sk_el_2");
  again.setElevenKey("");
  assert.equal(new Secure(dir, null).hasElevenKey(), false);
  assert.equal(new Secure(dir, null).apiKey(), "sk-ant-1");
});

test("áudio só liga com uma voz escolhida; a voz não muda por setSettings", () => {
  const store = new Store(tmp());
  store.setSettings({ ttsEnabled: true, ttsVoiceId: "x" });
  assert.equal(store.settings.ttsEnabled, false);
  assert.equal(store.settings.ttsVoiceId, "");
  store.setVoice("voz-sarah", "Sarah");
  store.setSettings({ ttsEnabled: true });
  assert.equal(store.settings.ttsEnabled, true);
  assert.equal(store.settings.ttsVoiceName, "Sarah");
  store.setVoice("", "");
  assert.equal(store.settings.ttsEnabled, false);
  store.setSettings({ ttsAudioDir: "/tmp/outra" });
  assert.equal(store.settings.ttsAudioDir, "", "a pasta só muda pelo botão Trocar");
  store.setAudioDir("/tmp/minha");
  assert.equal(store.settings.ttsAudioDir, "/tmp/minha");
});

test("ElevenLabs com o tempo de cada letra: áudio em base64 e tempos das palavras guardados", async () => {
  const { timesFromAlignment } = await import("../renderer/lib/training.mjs");
  const r = await tts.speakWithTimes(FAKE_KEY, "voz-1", "  We are\n gonna  ", fakeElevenFetch);
  const call = calls.at(-1);
  assert.equal(call.path, "/v1/text-to-speech/voz-1/with-timestamps");
  assert.deepEqual(call.body, { text: "We are gonna", model_id: "eleven_multilingual_v2" });
  assert.ok(r.bytes.length > 100);
  const times = timesFromAlignment(tts.spokenText("  We are\n gonna  "), r.alignment);
  assert.equal(times.length, 3);
  assert.ok(times.every(([a, b], i) => a < b && (i === 0 || a >= times[i - 1][1])));

  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "rf-times-"));
  const wt = new tts.WordTimes(dir);
  assert.equal(wt.read("voz-1", "We are gonna"), null);
  wt.write("voz-1", "We are gonna", times);
  // O mesmo texto com outros espaços é o mesmo áudio; outra voz não
  assert.deepEqual(wt.read("voz-1", " We  are gonna "), times);
  assert.equal(wt.read("voz-2", "We are gonna"), null);
  assert.equal(path.basename(wt.file("voz-1", "We are gonna")), `${tts.audioKey("voz-1", "We are gonna")}.json`);
  fs.rmSync(dir, { recursive: true, force: true });
});
