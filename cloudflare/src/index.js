// Servidor de sincronização do Rascunho de Frases.
//
// Cada "código de sincronização" é um espaço separado (um Durable Object com banco SQLite próprio).
// Quem tem o código lê e grava as frases desse espaço; sem o código não dá para achar nem ler nada.
//
// Protocolo (o mesmo no app Android e no app de computador):
//   POST /v1/sync   Authorization: Bearer <código>
//     { "since": <número>, "changes": [ { "id", "kind", "modified", "data" } ] }
//   resposta:
//     { "seq": <número>, "more": <bool>, "changes": [ { "id", "kind", "modified", "seq", "data" } ] }
//   Cada registro guarda a versão mais nova (maior "modified"). "seq" cresce a cada gravação; o app
//   guarda o último "seq" que recebeu e na próxima vez só pede o que mudou depois dele.
import { DurableObject } from "cloudflare:workers";

const PROTOCOL = 1;
const MAX_CHANGES = 500;
const PAGE = 500;
const MAX_BODY = 2 * 1024 * 1024;
const MAX_RECORDS = 100000;
const MAX_DATA = 64 * 1024;
const KINDS = new Set(["phrase", "setting"]);

/** Tira espaços e traços e passa para maiúsculas: "abcd-efgh" e "ABCDEFGH" são o mesmo código. */
function normalizeCode(raw) {
  return String(raw || "").toUpperCase().replace(/[^A-Z0-9]/g, "");
}

async function sha256Hex(text) {
  const buf = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

function json(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
      "access-control-allow-origin": "*",
    },
  });
}

function error(status, code, message) {
  return json({ error: code, message }, status);
}

/** Confere um registro vindo do app; devolve null se estiver malformado. */
function cleanChange(c) {
  if (!c || typeof c !== "object") return null;
  const id = typeof c.id === "string" ? c.id.trim() : "";
  if (!id || id.length > 100) return null;
  const kind = typeof c.kind === "string" ? c.kind : "";
  if (!KINDS.has(kind)) return null;
  const modified = Number(c.modified);
  if (!Number.isFinite(modified) || modified <= 0) return null;
  if (c.data === null || typeof c.data !== "object" || Array.isArray(c.data)) return null;
  const data = JSON.stringify(c.data);
  if (data.length > MAX_DATA) return null;
  return { id, kind, modified: Math.floor(modified), data };
}

export class SyncSpace extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.sql.exec(
      "CREATE TABLE IF NOT EXISTS records (" +
        "id TEXT PRIMARY KEY, kind TEXT NOT NULL, modified INTEGER NOT NULL, " +
        "seq INTEGER NOT NULL, data TEXT NOT NULL)",
    );
    this.sql.exec("CREATE INDEX IF NOT EXISTS idx_records_seq ON records(seq)");
  }

  /** Grava as mudanças que forem mais novas e devolve o que mudou depois de `since`. */
  sync(since, changes) {
    const stored = [];
    const rejected = [];
    this.ctx.storage.transactionSync(() => {
      let seq = this.sql.exec("SELECT COALESCE(MAX(seq), 0) AS s FROM records").one().s;
      let count = null;
      for (const c of changes) {
        const old = this.sql.exec("SELECT modified FROM records WHERE id = ?", c.id).toArray()[0];
        // Fica a versão mais nova; empate mantém a que já estava (assim todos chegam ao mesmo resultado)
        if (old && old.modified >= c.modified) {
          rejected.push(c.id);
          continue;
        }
        if (!old) {
          if (count === null) count = this.sql.exec("SELECT COUNT(*) AS n FROM records").one().n;
          if (count >= MAX_RECORDS) continue;
          count++;
        }
        seq++;
        this.sql.exec(
          "INSERT INTO records (id, kind, modified, seq, data) VALUES (?, ?, ?, ?, ?) " +
            "ON CONFLICT(id) DO UPDATE SET kind = excluded.kind, modified = excluded.modified, " +
            "seq = excluded.seq, data = excluded.data",
          c.id, c.kind, c.modified, seq, c.data,
        );
        stored.push(c.id);
      }
    });
    const rows = this.sql
      .exec("SELECT id, kind, modified, seq, data FROM records WHERE seq > ? ORDER BY seq LIMIT ?", since, PAGE + 1)
      .toArray();
    const more = rows.length > PAGE;
    if (more) rows.length = PAGE;
    // Quem mandou uma versão mais velha (relógio do aparelho atrasado, por exemplo) recebe a versão
    // atual de volta, mesmo que já tenha visto ela antes: assim os aparelhos nunca ficam diferentes.
    const sent = new Set(rows.map((r) => r.id));
    for (const id of rejected) {
      if (sent.has(id)) continue;
      const r = this.sql.exec("SELECT id, kind, modified, seq, data FROM records WHERE id = ?", id).toArray()[0];
      if (r) {
        rows.push(r);
        sent.add(id);
      }
    }
    const latest = this.sql.exec("SELECT COALESCE(MAX(seq), 0) AS s FROM records").one().s;
    return {
      // Se o servidor tiver menos do que o aparelho já viu (espaço novo ou apagado), o "seq" volta
      // a ser menor que o "since" e o aparelho reenvia tudo.
      seq: more ? rows[PAGE - 1].seq : latest,
      more,
      stored,
      changes: rows.map((r) => ({ id: r.id, kind: r.kind, modified: r.modified, seq: r.seq, data: JSON.parse(r.data) })),
    };
  }

  stats() {
    const r = this.sql.exec("SELECT COUNT(*) AS n, COALESCE(MAX(seq), 0) AS s FROM records").one();
    return { records: r.n, seq: r.s };
  }
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "OPTIONS") {
      return new Response(null, {
        headers: {
          "access-control-allow-origin": "*",
          "access-control-allow-methods": "GET, POST, OPTIONS",
          "access-control-allow-headers": "authorization, content-type",
          "access-control-max-age": "86400",
        },
      });
    }
    if (url.pathname === "/" || url.pathname === "/v1/ping") {
      return json({ ok: true, app: "rascunho-sync", protocol: PROTOCOL });
    }
    if (url.pathname !== "/v1/sync") return error(404, "not_found", "Endereço não encontrado");
    if (request.method !== "POST") return error(405, "method", "Use POST");

    const auth = request.headers.get("authorization") || "";
    const code = normalizeCode(auth.replace(/^Bearer\s+/i, ""));
    if (code.length < 16 || code.length > 64) {
      return error(401, "bad_code", "Código de sincronização inválido");
    }

    const length = Number(request.headers.get("content-length") || 0);
    if (length > MAX_BODY) return error(413, "too_big", "Envio grande demais");
    let body;
    try {
      const text = await request.text();
      if (text.length > MAX_BODY) return error(413, "too_big", "Envio grande demais");
      body = JSON.parse(text || "{}");
    } catch {
      return error(400, "bad_json", "JSON inválido");
    }
    const since = Math.max(0, Math.floor(Number(body.since) || 0));
    const raw = Array.isArray(body.changes) ? body.changes : [];
    if (raw.length > MAX_CHANGES) return error(413, "too_many", `No máximo ${MAX_CHANGES} mudanças por vez`);
    const changes = [];
    for (const c of raw) {
      const ok = cleanChange(c);
      if (!ok) return error(400, "bad_change", "Registro malformado");
      changes.push(ok);
    }

    // O nome do espaço é o hash do código: o código em si não fica guardado em lugar nenhum
    const space = env.SPACES.get(env.SPACES.idFromName(await sha256Hex("rascunho:" + code)));
    const result = await space.sync(since, changes);
    return json({ protocol: PROTOCOL, ...result });
  },
};
