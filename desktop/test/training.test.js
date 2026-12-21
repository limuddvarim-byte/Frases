// Aba de treino: repetições, ordem de tocar e a palavra falada (os mesmos números do teste do Android).
import { test } from "node:test";
import assert from "node:assert/strict";
import * as t from "../renderer/lib/training.mjs";

test("repetições: de 1 a 10, guardadas só quando passam de 1", () => {
  assert.equal(t.clampRepeat(0), 1);
  assert.equal(t.clampRepeat(11), 10);
  assert.equal(t.clampRepeat("3"), 3);
  assert.equal(t.clampRepeat("x"), 1);
  assert.deepEqual(t.cleanRepeats({ a: 3, b: 1, c: 40, "": 2, d: "x" }), { a: 3, c: 10 });
  assert.deepEqual(t.cleanRepeats([1, 2]), {});
  assert.deepEqual(t.withRepeat({ a: 3 }, "b", 5), { a: 3, b: 5 });
  assert.deepEqual(t.withRepeat({ a: 3, b: 5 }, "b", 1), { a: 3 });
  // Só ficam as das frases que ainda existem
  assert.deepEqual(t.withRepeat({ velha: 4, a: 3 }, "b", 2, new Set(["a", "b"])), { a: 3, b: 2 });
});

test("tocar todas: de cima para baixo, cada frase quantas vezes foi pedida", () => {
  const counts = [1, 3, 2];
  const seq = [];
  for (let at = { i: 0, round: 1 }; at; at = t.nextStep(at.i, at.round, counts)) seq.push(`${at.i}.${at.round}`);
  assert.deepEqual(seq, ["0.1", "1.1", "1.2", "1.3", "2.1", "2.2"]);
  // Só uma frase: repete só ela
  assert.deepEqual(t.nextStep(1, 1, counts, true), { i: 1, round: 2 });
  assert.equal(t.nextStep(1, 3, counts, true), null);
  // Diminuir as repetições no meio já vale
  assert.deepEqual(t.nextStep(1, 2, [1, 1, 2]), { i: 2, round: 1 });
  assert.equal(t.nextStep(0, 1, [1]), null);
});

test("palavras da frase: trechos sem espaço, com quebras de linha e tabulação", () => {
  assert.deepEqual(t.wordSpans("  I gotta\ttake off\nnow "), [[2, 3], [4, 9], [10, 14], [15, 18], [19, 22]]);
  assert.deepEqual(t.wordSpans("   "), []);
});

test("tempo estimado de cada palavra: proporcional às letras, com pausa na pontuação", () => {
  assert.deepEqual(t.estimateTimes("We are gonna get you cleaned up.", 2000), [[80, 234], [234, 436], [436, 735], [735, 937], [937, 1139], [1139, 1533], [1533, 1687]]);
  assert.deepEqual(t.estimateTimes("Hi, Bob! It’s me.", 1500), [[60, 231], [364, 588], [802, 1026], [1026, 1197]]);
  // Aspas sozinhas não fazem pausa
  assert.deepEqual(t.estimateTimes('He said " go', 1000), [[40, 249], [249, 588], [588, 731], [731, 940]]);
  assert.deepEqual(t.estimateTimes("Hi", 0), []);
  assert.deepEqual(t.estimateTimes("", 1000), []);
});

test("tempo de verdade: o alinhamento letra por letra do ElevenLabs vira tempo por palavra", () => {
  const al = {
    characters: [..."Hi, you!"],
    character_start_times_seconds: [0, 0.1, 0.2, 0.3, 0.35, 0.45, 0.55, 0.6],
    character_end_times_seconds: [0.1, 0.2, 0.3, 0.35, 0.45, 0.55, 0.6, 0.7],
  };
  assert.deepEqual(t.timesFromAlignment("Hi, you!", al), [[0, 300], [350, 700]]);
  // Não bate com as palavras da frase, ou veio estragado: não usa
  assert.equal(t.timesFromAlignment("Hi there you", al), null);
  assert.equal(t.timesFromAlignment("Hi, you!", { ...al, characters: al.characters.slice(1) }), null);
  assert.equal(t.timesFromAlignment("Hi", null), null);
  assert.deepEqual(t.cleanTimes([[0, 300], [350, 700]]), [[0, 300], [350, 700]]);
  assert.equal(t.cleanTimes([[300, 100]]), null);
  assert.equal(t.cleanTimes("x"), null);
});

test("a palavra falada em cada momento", () => {
  const w = [[100, 300], [400, 700]];
  assert.equal(t.wordAt(w, 50), -1);
  assert.equal(t.wordAt(w, 100), 0);
  assert.equal(t.wordAt(w, 350), 0, "entre duas palavras, fica a anterior");
  assert.equal(t.wordAt(w, 900), 1);
  assert.equal(t.wordAt([], 100), -1);
});
