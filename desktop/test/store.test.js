// Dados no computador e o cliente da sincronização (com um servidor de mentira, em memória).
import { test } from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { Store, LEARNED } from "../main/store.js";
import { syncOnce, newCode, formatCode, codeOk, normalizeUrl, DEFAULT_SYNC_URL } from "../main/sync.js";
import { Secure } from "../main/secure.js";

function tmp() {
  return fs.mkdtempSync(path.join(os.tmpdir(), "rf-store-"));
}

/** Servidor em memória com as mesmas regras do Worker (a mais nova vence, seq crescente). */
function fakeServer() {
  const records = new Map();
  let seq = 0;
  const calls = [];
  const fetchFn = async (url, opts) => {
    const body = JSON.parse(opts.body);
    calls.push({ url, auth: opts.headers.authorization, body });
    const stored = [], rejected = [];
    for (const c of body.changes) {
      const old = records.get(c.id);
      if (old && old.modified >= c.modified) rejected.push(c.id);
      else {
        records.set(c.id, { ...c, seq: ++seq });
        stored.push(c.id);
      }
    }
    const changes = [...records.values()].filter((r) => r.seq > body.since).sort((a, b) => a.seq - b.seq);
    for (const id of rejected) if (!changes.some((r) => r.id === id)) changes.push(records.get(id));
    return new Response(JSON.stringify({ seq, more: false, stored, changes: changes.map(({ seq: _s, ...r }) => r) }), { status: 200 });
  };
  return { fetchFn, records, calls, reset: () => (records.clear(), (seq = 0)) };
}

test("guarda frases e configurações num arquivo e lê de volta", () => {
  const dir = tmp();
  const s = new Store(dir);
  const p = s.add('{"t":"Hi","s":[]}', "Hi");
  s.setStatus(p.id, LEARNED);
  s.setSettings({ dailyGoal: 500, animations: false, copyMode: "rich", dayResetAt: 123, goalDirty: false });
  s.flush();
  const again = new Store(dir);
  assert.equal(again.phrases.length, 1);
  assert.equal(again.phrases[0].status, LEARNED);
  assert.equal(again.settings.dailyGoal, 100, "meta limitada a 100");
  assert.equal(again.settings.animations, false);
  assert.equal(again.settings.copyMode, "rich");
  assert.equal(again.settings.dayResetAt, 0, "zerar só pelo botão");
  assert.equal(again.settings.goalDirty, true);
});

test("arquivo estragado: usa a cópia de segurança", () => {
  const dir = tmp();
  const s = new Store(dir);
  s.add('{"t":"A","s":[]}', "A");
  s.flush();
  s.add('{"t":"B","s":[]}', "B");
  s.flush();
  fs.writeFileSync(path.join(dir, "frases.json"), "{estragado");
  assert.equal(new Store(dir).phrases.length, 1);
});

test("zerar contadores marca para sincronizar e não apaga frases", () => {
  let now = 1_000_000;
  const s = new Store(tmp(), { now: () => now });
  s.add("{}", "x");
  s.resetCounters("day");
  assert.equal(s.settings.dayResetAt, 1_000_000);
  now += 5;
  s.resetCounters("all");
  assert.equal(s.settings.allResetAt, 1_000_005);
  assert.equal(s.phrases.length, 1);
  const recs = s.dirtyRecords().filter((r) => r.kind === "setting").map((r) => [r.id, r.data.value]);
  assert.deepEqual(recs, [["dayReset", 1_000_000], ["allReset", 1_000_005]]);
});

test("apagar várias frases de uma vez: só as da lista; marca para sincronizar", () => {
  let now = 2_000_000;
  const s = new Store(tmp(), { now: () => now });
  const a = s.add("{}", "a");
  const b = s.add("{}", "b");
  const c = s.add("{}", "c");
  s.setStatus(c.id, LEARNED);
  s.markClean(s.dirtyRecords());
  now += 10;
  const out = s.deleteMany([a.id, c.id, "nao-existe"]);
  assert.deepEqual(out.map((p) => p.id), [a.id], "a aprendida fica como está");
  assert.equal(s.find(a.id).status, 2);
  assert.equal(s.find(a.id).statusAt, 2_000_010);
  assert.equal(s.find(b.id).status, 0);
  assert.equal(s.find(c.id).status, LEARNED);
  const recs = s.dirtyRecords().filter((r) => r.kind === "phrase");
  assert.deepEqual(recs.map((r) => [r.id, r.data.status]), [[a.id, 2]]);
  // De novo: nada a apagar
  assert.deepEqual(s.deleteMany([a.id]), []);
});

test("sincroniza dois computadores pelo servidor, sem repetir nada", async () => {
  const srv = fakeServer();
  let clock = 1000;
  const a = new Store(tmp(), { now: () => ++clock });
  const b = new Store(tmp(), { now: () => ++clock });
  const code = newCode();
  a.setSyncConfig("https://x.workers.dev", code);
  b.setSyncConfig("https://x.workers.dev", code);

  const p1 = a.add('{"t":"one","s":[]}', "one");
  a.add('{"t":"two","s":[]}', "two");
  a.setSettings({ dailyGoal: 7 });
  a.resetCounters("day");
  let r = await syncOnce(a, srv.fetchFn);
  assert.equal(r.sent, 4);
  assert.equal(a.dirtyRecords().length, 0);
  assert.equal(srv.calls[0].auth, `Bearer ${code}`);
  assert.equal(srv.calls[0].url, "https://x.workers.dev/v1/sync");

  r = await syncOnce(b, srv.fetchFn);
  assert.equal(b.phrases.length, 2);
  assert.equal(b.settings.dailyGoal, 7);
  assert.equal(b.settings.dayResetAt, a.settings.dayResetAt);

  // B marca como aprendida; A recebe
  b.setStatus(p1.id, LEARNED);
  await syncOnce(b, srv.fetchFn);
  await syncOnce(a, srv.fetchFn);
  assert.equal(a.find(p1.id).status, LEARNED);
  // Rodada sem mudanças não manda nada
  const before = srv.calls.length;
  await syncOnce(a, srv.fetchFn);
  assert.deepEqual(srv.calls[before].body.changes, []);
});

test("mudança mais velha perde para a do servidor (a mais nova vence)", async () => {
  const srv = fakeServer();
  let clock = 5000;
  const a = new Store(tmp(), { now: () => clock });
  a.setSyncConfig("https://x.workers.dev", newCode());
  const p = a.add('{"t":"x","s":[]}', "x");
  srv.records.set(p.id, { id: p.id, kind: "phrase", modified: 9999, seq: 1, data: { content: '{"t":"x","s":[]}', plain: "x", created: 5000, status: 2, statusAt: 9999 } });
  await syncOnce(a, srv.fetchFn);
  assert.equal(a.find(p.id).status, 2);
  assert.equal(a.find(p.id).dirty, false);
});

test("servidor apagado ou novo: manda tudo de novo", async () => {
  const srv = fakeServer();
  const a = new Store(tmp());
  a.setSyncConfig("https://x.workers.dev", newCode());
  a.add("{}", "1");
  a.add("{}", "2");
  await syncOnce(a, srv.fetchFn);
  assert.equal(srv.records.size, 2);
  srv.reset();
  // Outro aparelho começa a usar o servidor novo (seq 1, menor do que o que este computador já viu)
  await srv.fetchFn("https://x.workers.dev/v1/sync", {
    headers: {},
    body: JSON.stringify({ since: 0, changes: [{ id: "other", kind: "phrase", modified: 1, data: { content: "{}", plain: "o", created: 1, status: 0, statusAt: 0 } }] }),
  });
  await syncOnce(a, srv.fetchFn);
  assert.equal(srv.records.size, 3, "as duas frases daqui voltaram para o servidor");
  assert.ok(a.find("other"));
});

test("erros do servidor viram mensagens claras", async () => {
  const a = new Store(tmp());
  a.setSyncConfig("https://x.workers.dev", newCode());
  a.add("{}", "x");
  await assert.rejects(syncOnce(a, async () => new Response("no", { status: 401 })), { message: /recusou o código/, auth: true });
  await assert.rejects(syncOnce(a, async () => new Response("<html>", { status: 200 })), { message: /não parece ser o servidor/ });
  await assert.rejects(syncOnce(a, async () => { throw new TypeError("offline"); }), { message: /Sem conexão/ });
  assert.ok(a.dirtyRecords().length > 0, "nada se perde: fica para a próxima");
});

test("o servidor do app já vem como padrão e dá para trocar", () => {
  assert.equal(DEFAULT_SYNC_URL, "https://rascunho-sync.limuddvarim.workers.dev");
  const dir = tmp();
  const s = new Store(dir);
  assert.equal(s.sync.url, DEFAULT_SYNC_URL);
  assert.equal(s.sync.code, "", "desligada até ter um código");
  s.setSyncConfig("", "ABCD-EFGH-JKMN-PQRS");
  assert.equal(s.sync.url, DEFAULT_SYNC_URL, "vazio = padrão");
  s.setSyncConfig("https://outro.workers.dev", "ABCD-EFGH-JKMN-PQRS");
  s.flush();
  assert.equal(new Store(dir).sync.url, "https://outro.workers.dev");
  // Arquivo de uma versão anterior, com o endereço vazio
  const data = JSON.parse(fs.readFileSync(path.join(dir, "frases.json"), "utf8"));
  data.sync.url = "";
  fs.writeFileSync(path.join(dir, "frases.json"), JSON.stringify(data));
  assert.equal(new Store(dir).sync.url, DEFAULT_SYNC_URL);
});

test("código e endereço", () => {
  const c = newCode();
  assert.match(c, /^[A-HJ-NP-Z2-9]{4}(-[A-HJ-NP-Z2-9]{4}){4}$/);
  assert.equal(formatCode("abcd efgh-jkmn pqrs"), "ABCD-EFGH-JKMN-PQRS");
  assert.equal(codeOk("abcd"), false);
  assert.equal(codeOk(c), true);
  assert.equal(normalizeUrl("rascunho-sync.eu.workers.dev/"), "https://rascunho-sync.eu.workers.dev");
  assert.equal(normalizeUrl(""), "");
});

test("PIN: confere, e trava um tempo depois de 5 erros", () => {
  let now = 0;
  const vault = { isEncryptionAvailable: () => false };
  const s = new Secure(tmp(), vault, { now: () => now });
  s.setPin("1234");
  assert.equal(s.checkPin("1234").ok, true);
  for (let i = 0; i < 4; i++) assert.equal(s.checkPin("0000").waitMs, 0);
  assert.equal(s.checkPin("0000").waitMs, 30000);
  assert.equal(s.checkPin("1234").ok, false, "travado");
  now += 30001;
  assert.equal(s.checkPin("1234").ok, true);
  s.setApiKey("sk-ant-x");
  assert.equal(new Secure(s.dir, vault).apiKey(), "sk-ant-x");
});

test("treino: esconder as frases, repetições de 2 a 10 por frase e o destaque da palavra ficam guardados", () => {
  const dir = tmp();
  const s = new Store(dir);
  assert.equal(s.settings.trainHideText, false);
  assert.deepEqual(s.settings.trainRepeats, {});
  assert.equal(s.settings.wordHighlight, false);
  s.setSettings({ trainHideText: 1, wordHighlight: "sim", trainRepeats: { a: 3, b: 1, c: 99, d: "4", "": 5, e: 2.6 } });
  s.flush();
  const again = new Store(dir);
  assert.equal(again.settings.trainHideText, true);
  assert.equal(again.settings.wordHighlight, true);
  // 1 vez é o normal (não guarda); acima de 10 vira 10
  assert.deepEqual(again.settings.trainRepeats, { a: 3, c: 10, d: 4, e: 3 });
  fs.rmSync(dir, { recursive: true, force: true });
});
