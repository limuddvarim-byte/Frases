// Leitor de imagens e corretor sem internet.
import { test, after } from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import { PNG } from "pngjs";
import * as ocr from "../main/ocr.js";
import { decode, minRect, regions, keepLines } from "../main/reader.js";
import * as wd from "../renderer/lib/worddiff.mjs";
import { Words, distance } from "../shared/words.mjs";

const words = new Words(fs.readFileSync(new URL("../shared/words.txt", import.meta.url), "utf8"));
const cases = JSON.parse(fs.readFileSync(new URL("fixtures/words.json", import.meta.url), "utf8"));

function image(name) {
  const p = PNG.sync.read(fs.readFileSync(new URL(`fixtures/${name}.png`, import.meta.url)));
  return { data: p.data, w: p.width, h: p.height };
}

after(() => ocr.shutdown());

test("texto lido de imagem: letras trocadas, maiúsculas do nada e letras soltas (as mesmas regras do Android)", () => {
  assert.ok(words.count.size > 250000, "vocabulário grande");
  for (const [from, to] of cases.clean) assert.equal(words.clean(from), to, from);
  // O que o usuário via
  assert.equal(words.clean("I don't x know What you want."), "I don't know what you want.");
  assert.equal(words.clean("lt's not what it looks like, | swear."), "It's not what it looks like, I swear.");
  // Nomes, siglas e gírias ficam
  for (const s of ["Plan B is ready, Will.", "She went to Uncle Carl's house.", "The F B I is here", "I'm gonna go to Paris with Susan"]) assert.equal(words.clean(s), s);
});

test("corretor de palavras: erros de digitação, aspas e espaços (as mesmas regras do Android)", () => {
  for (const [from, to] of cases.fix) assert.equal(words.fix(from).text, to, from);
  assert.deepEqual(words.fix("I recieve it.").fixes, [{ original: "recieve", fixed: "receive", kind: "spelling" }]);
  assert.ok(distance("freind", "friend") < distance("freind", "trend"));
});

test("legendas em cima de foto: o texto inteiro, sem letras inventadas", async () => {
  const lines = async (name) => (await ocr.readLines(image(name))).map((l) => l.text);
  assert.deepEqual(await lines("legenda-lisa"), ["I don't know what you're talking about.", "We need to get out of here now!"]);
  assert.deepEqual(await lines("legenda-fundo-colorido"), ["Is this all I'm gonna get?", "Illness is no excuse, Bill."]);
  assert.deepEqual(await lines("legenda-dialogo"), ["- Who is it?", "- It's me, I'll be right there."]);
  const [first] = await ocr.readLines(image("legenda-lisa"));
  assert.ok(first.box.y > 500 && first.box.w > 300 && first.confidence > 80);
  // Uma imagem sem texto não tem linhas
  assert.deepEqual(await ocr.readLines({ data: new Uint8Array(200 * 100 * 4).fill(120), w: 200, h: 100 }), []);
});

test("o que o leitor viu sem certeza, ou sem letra, não aparece", () => {
  const box = { x: 0, y: 0, w: 10, h: 10 };
  const l = (text, score, y) => ({ text, score, box: { ...box, y } });
  assert.deepEqual(
    keepLines([l("It's me.", 0.98, 50), l("Hello", 0.4, 0), l("—", 0.9, 10), l("O", 0.9, 20), l("Wait!", 0.95, 5)], words).map((x) => x.text),
    ["Wait!", "It's me."],
  );
});

test("contas do leitor: letras repetidas, retângulo inclinado e manchas", () => {
  // Passos: "a", "a" (a mesma), nada, "a", "b" → "aab"
  const classes = 97, a = 50, b = 51;
  const probs = new Float32Array(5 * classes);
  [a, a, 0, a, b].forEach((c, t) => (probs[t * classes + c] = 0.9));
  assert.equal(decode(probs, 5, classes).text, "aab");
  const c = Math.cos(0.2), s = Math.sin(0.2);
  const r = minRect([[-50, -5], [50, -5], [50, 5], [-50, 5]].map(([x, y]) => [x * c - y * s + 100, x * s + y * c + 60]));
  assert.ok(Math.abs(r.t - 0.2) < 1e-6 && Math.abs(r.w - 100) < 1e-6 && Math.abs(r.h - 10) < 1e-6 && Math.abs(r.cx - 100) < 1e-6);
  const map = new Float32Array(60 * 30);
  for (let y = 10; y < 16; y++) for (let x = 5; x < 45; x++) map[y * 60 + x] = 0.9;
  assert.equal(regions(map, 60, 30).length, 1);
});

test("corretor completo sem internet: palavras, espaços, pontuação e gramática, sem mexer nas gírias", async () => {
  const fixed = async (s) => (await ocr.fixText(s)).corrected;
  for (const [from, to] of [
    ["she dont like it", "She doesn't like it."],
    ["I recieve teh mesage", "I receive the message."],
    ["I didn't went there.", "I didn't go there."],
    ["I have 25 years old.", "I am 25 years old."],
    ["I am agree with you.", "I agree with you."],
    ["Your welcome!", "You're welcome!"],
    ["This is a apple.", "This is an apple."],
    ["What do you want to to do", "What do you want to do?"],
    ["He can plays guitar.", "He can play guitar."],
    ["Its a buisness trip", "It's a business trip."],
    ["hello ,my friend .how  are you", "Hello, my friend. How are you?"],
    ["you know him don't you", "You know him, don't you?"],
  ]) assert.equal(await fixed(from), to, from);
  for (const s of ["I'm gonna kick your ass.", "You gotta be kidding me!", "Whatcha doin'?", "Y'all ain't seen nothin' yet.", "Took you long enough.", "What's he want?",
    "How much does he want?", "I told you you should go.", "He got away with murder, and nobody called him out on it.", "The dog lost its bone.", "take off", "Wait... what?"]) assert.equal(await fixed(s), s);
  assert.deepEqual((await ocr.fixText("She go home.")).fixes, [{ original: "go", fixed: "goes", kind: "agreement" }]);
});

test("na revisão, um ponto, uma vírgula ou um espaço aparece junto da palavra", async () => {
  const src = "no i  go home.she stays";
  const r = await ocr.fixText(src);
  assert.equal(r.corrected, "No, I go home. She stays.");
  const all = wd.diff(src, r.corrected).map((c) => ({ ...wd.shown(c, src), kind: wd.kindOf(c, src, r.fixes) }));
  assert.ok(all.every((c) => /\p{L}/u.test(c.from) && /\p{L}/u.test(c.to)), JSON.stringify(all));
  assert.deepEqual(all.map((c) => c.kind), ["ortografia", "maiúscula", "pontuação"]);
  assert.deepEqual(all.at(-1), { from: "stays", to: "stays.", kind: "pontuação" });
});
