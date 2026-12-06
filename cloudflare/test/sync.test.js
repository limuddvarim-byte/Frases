// Testa o servidor de verdade (workerd local, com o Durable Object e o banco SQLite).
import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { fileURLToPath } from "node:url";
import { Miniflare } from "miniflare";

let mf;
const CODE_A = "ABCD-EFGH-JKLM-NPQR-STUV";
const CODE_B = "WXYZ-2345-6789-ABCD-EFGH";

before(async () => {
  mf = new Miniflare({
    modules: true,
    scriptPath: fileURLToPath(new URL("../src/index.js", import.meta.url)),
    compatibilityDate: "2025-09-01",
    durableObjects: { SPACES: { className: "SyncSpace", useSQLite: true } },
  });
});

after(async () => {
  await mf?.dispose();
});

async function sync(code, since, changes = []) {
  const res = await mf.dispatchFetch("http://localhost/v1/sync", {
    method: "POST",
    headers: { authorization: `Bearer ${code}`, "content-type": "application/json" },
    body: JSON.stringify({ since, changes }),
  });
  const body = await res.json();
  return { status: res.status, body };
}

function phrase(id, modified, extra = {}) {
  return {
    id,
    kind: "phrase",
    modified,
    data: { content: JSON.stringify({ t: id, s: [] }), plain: id, created: modified, status: 0, statusAt: 0, ...extra },
  };
}

test("responde ao teste de conexão", async () => {
  const res = await mf.dispatchFetch("http://localhost/v1/ping");
  assert.equal(res.status, 200);
  const body = await res.json();
  assert.equal(body.app, "rascunho-sync");
});

test("recusa código curto ou ausente", async () => {
  assert.equal((await sync("", 0)).status, 401);
  assert.equal((await sync("abc", 0)).status, 401);
});

test("um aparelho envia, o outro recebe; a versão mais nova vence", async () => {
  const a1 = await sync(CODE_A, 0, [phrase("p1", 1000), phrase("p2", 1001)]);
  assert.equal(a1.status, 200);
  assert.deepEqual(a1.body.stored, ["p1", "p2"]);
  assert.equal(a1.body.seq, 2);
  assert.equal(a1.body.changes.length, 2);

  // Outro aparelho com o mesmo código (escrito em minúsculas e sem traços) recebe tudo
  const b1 = await sync(CODE_A.toLowerCase().replace(/-/g, ""), 0);
  assert.equal(b1.body.changes.length, 2);
  assert.equal(b1.body.changes[0].data.plain, "p1");

  // B marca p1 como aprendida (mais novo)
  const b2 = await sync(CODE_A, b1.body.seq, [phrase("p1", 2000, { status: 1, statusAt: 2000 })]);
  assert.deepEqual(b2.body.stored, ["p1"]);
  assert.equal(b2.body.seq, 3);

  // A manda uma versão velha de p1: não sobrescreve, e recebe a versão de B
  const a2 = await sync(CODE_A, a1.body.seq, [phrase("p1", 1500, { status: 2, statusAt: 1500 })]);
  assert.deepEqual(a2.body.stored, []);
  assert.equal(a2.body.changes.length, 1);
  assert.equal(a2.body.changes[0].data.status, 1);

  // Mesmo "modified": fica a que já estava, e quem mandou recebe a versão do servidor de volta
  const a3 = await sync(CODE_A, a2.body.seq, [phrase("p1", 2000, { status: 2 })]);
  assert.deepEqual(a3.body.stored, []);
  assert.equal(a3.body.changes.length, 1);
  assert.equal(a3.body.changes[0].data.status, 1);
  assert.equal(a3.body.seq, 3);
});

test("espaço apagado ou código novo: o seq volta para trás e o aparelho percebe", async () => {
  const r = await sync("EMPT-YSPA-CE00-1111-2222", 50);
  assert.equal(r.status, 200);
  assert.equal(r.body.seq, 0);
});

test("códigos diferentes não veem as frases um do outro", async () => {
  const b = await sync(CODE_B, 0);
  assert.equal(b.status, 200);
  assert.equal(b.body.changes.length, 0);
  assert.equal(b.body.seq, 0);
});

test("muitas frases vêm em partes", async () => {
  const code = "PAGE-TEST-0000-1111-2222";
  for (let batch = 0; batch < 3; batch++) {
    const changes = [];
    for (let i = 0; i < 400; i++) changes.push(phrase(`b${batch}-${i}`, 10000 + batch * 1000 + i));
    const r = await sync(code, 0, changes);
    assert.equal(r.status, 200);
  }
  const seen = new Set();
  let since = 0;
  let rounds = 0;
  for (;;) {
    const r = await sync(code, since);
    rounds++;
    for (const c of r.body.changes) seen.add(c.id);
    since = r.body.seq;
    if (!r.body.more) break;
  }
  assert.equal(seen.size, 1200);
  assert.equal(rounds, 3);
  assert.equal(since, 1200);
});

test("registro malformado é recusado sem gravar nada", async () => {
  const r = await sync(CODE_A, 0, [phrase("ok", 5000), { id: "x", kind: "phrase", modified: "nope", data: {} }]);
  assert.equal(r.status, 400);
  const after = await sync(CODE_A, 0);
  assert.ok(!after.body.changes.some((c) => c.id === "ok"));
});

test("configuração (meta diária) também sincroniza", async () => {
  const code = "GOAL-TEST-0000-1111-2222";
  await sync(code, 0, [{ id: "goal", kind: "setting", modified: 100, data: { value: 15 } }]);
  const r = await sync(code, 0);
  assert.equal(r.body.changes[0].kind, "setting");
  assert.equal(r.body.changes[0].data.value, 15);
});

// O cliente do app de computador conversando com este servidor de verdade
test("dois computadores sincronizam pelo servidor (cliente do app de computador)", async () => {
  const fs = await import("node:fs");
  const os = await import("node:os");
  const path = await import("node:path");
  const { Store } = await import("../../desktop/main/store.js");
  const { syncOnce, newCode } = await import("../../desktop/main/sync.js");
  const tmp = () => fs.mkdtempSync(path.join(os.tmpdir(), "rf-e2e-"));
  const fetchFn = (url, init) => mf.dispatchFetch(url, init);
  let clock = 1_700_000_000_000;
  const a = new Store(tmp(), { now: () => ++clock });
  const b = new Store(tmp(), { now: () => ++clock });
  const code = newCode();
  a.setSyncConfig("http://localhost", code);
  b.setSyncConfig("http://localhost", code);

  const p = a.add(JSON.stringify({ t: "I really mean it", s: [["b", 2, 8]] }), "I really mean it");
  a.setSettings({ dailyGoal: 12 });
  a.resetCounters("all");
  await syncOnce(a, fetchFn);
  await syncOnce(b, fetchFn);
  assert.equal(b.phrases.length, 1);
  assert.equal(b.phrases[0].content, p.content);
  assert.equal(b.settings.dailyGoal, 12);
  assert.equal(b.settings.allResetAt, a.settings.allResetAt);

  b.setStatus(p.id, 1);
  await syncOnce(b, fetchFn);
  const r = await syncOnce(a, fetchFn);
  assert.equal(r.received, 1);
  assert.equal(a.find(p.id).status, 1);
  assert.equal(a.dirtyRecords().length, 0);
  assert.equal(b.dirtyRecords().length, 0);
});
