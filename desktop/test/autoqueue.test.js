// Tradução automática: a frase nova só sai da fila traduzida.
import { test } from "node:test";
import assert from "node:assert/strict";
import { AutoQueue, WAITS, MAX_TRIES } from "../main/autoqueue.js";

/** Uma fila com as respostas combinadas; os "depois" ficam guardados para o teste soltar. */
function setup(answers, saved = []) {
  const s = { saved, done: new Set(), timers: [], reports: [], runs: [], ready: true };
  s.open = () =>
    new AutoQueue(
      {
        load: () => s.saved,
        save: (l) => (s.saved = l),
        ready: () => s.ready,
        needs: (id) => !s.done.has(id),
        run: async (ids) => {
          s.runs.push(ids);
          const a = answers.shift() || {};
          for (const id of a.ok === undefined ? ids : a.ok) s.done.add(id);
          return a;
        },
        report: (ids, r) => r && s.reports.push(r),
      },
      (fn, ms) => s.timers.push({ fn, ms }),
      () => {},
    );
  s.next = () => s.timers.shift().fn();
  return s;
}
const settle = () => new Promise((r) => setImmediate(r));

test("sem internet: a frase espera na fila e é traduzida quando a internet volta", async () => {
  const off = { ok: [], error: "Sem conexão", temporary: true };
  const s = setup([off, off, off, off, off, off, {}]);
  s.open().add("a");
  await settle();
  assert.deepEqual(s.saved, [["a", 0]]);
  const waits = [];
  while (s.timers.length) {
    waits.push(s.timers[0].ms);
    await s.next();
  }
  assert.deepEqual(waits, [...WAITS, WAITS.at(-1), WAITS.at(-1)]);
  assert.ok(s.done.has("a"));
  assert.deepEqual(s.saved, []);
  assert.deepEqual(s.reports.map((r) => r.waiting && r.first), [true, false, false, false, false, false, false], "avisa só uma vez");
});

test("o app fechou no meio da tradução: ao abrir de novo, a frase é traduzida", async () => {
  const s = setup([], [["a", 0], ["b", 1]]);
  s.done.add("b"); // já veio traduzida do celular
  await s.open().kick();
  assert.deepEqual(s.runs, [["a"]]);
  assert.deepEqual(s.saved, []);
});

test("resposta errada: tenta de novo algumas vezes, e depois avisa", async () => {
  const s = setup(Array.from({ length: 9 }, () => ({ ok: [] })));
  s.open().add("a");
  await settle();
  while (s.timers.length) await s.next();
  assert.equal(s.runs.length, MAX_TRIES);
  assert.equal(s.reports.at(-1).failed, 1);
  assert.deepEqual(s.saved, []);
});

test("problema na chave: guarda a frase, sem insistir, até a chave ser trocada", async () => {
  const s = setup([{ ok: [], error: "sem créditos", keyProblem: true }, {}]);
  const q = s.open();
  q.add("a");
  await settle();
  assert.equal(s.timers.length, 0);
  assert.deepEqual(s.saved, [["a", 0]]);
  await q.kick();
  assert.ok(s.done.has("a"));
});

test("frase salva durante a tradução de outra: vai logo em seguida; se uma falha, só ela volta", async () => {
  const s = setup([{ ok: ["a"] }, {}, {}]);
  const q = s.open();
  q.add("a");
  q.add("b");
  await settle();
  assert.deepEqual(s.runs, [["a"], ["b"]]);
  const t = setup([{ ok: ["a"] }], [["a", 0], ["b", 0]]);
  await t.open().kick();
  assert.deepEqual(t.saved, [["b", 1]]);
  assert.equal(t.timers.length, 1);
});
