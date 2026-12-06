// Cliente da sincronização com o servidor no Cloudflare (pasta cloudflare/ do repositório).
// O mesmo protocolo do app Android: envia o que mudou aqui e recebe o que mudou nos outros aparelhos.
import crypto from "node:crypto";

/** Servidor do app no Cloudflare. Vem preenchido nos dois apps; dá para trocar nas configurações. */
export const DEFAULT_SYNC_URL = "https://rascunho-sync.limuddvarim.workers.dev";

const ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"; // sem 0/O, 1/I/L, para não confundir ao digitar
const BATCH = 200;

/** Código novo: 20 letras/números em grupos de 4 (≈ 98 bits, impossível de adivinhar). */
export function newCode() {
  const bytes = crypto.randomBytes(20);
  let s = "";
  for (let i = 0; i < 20; i++) {
    s += ALPHABET[bytes[i] % ALPHABET.length];
    if (i % 4 === 3 && i < 19) s += "-";
  }
  return s;
}

/** "abcd efgh..." → "ABCD-EFGH-..." (aceita colar com ou sem traços). */
export function formatCode(raw) {
  const c = String(raw || "").toUpperCase().replace(/[^A-Z0-9]/g, "");
  return c.replace(/(.{4})(?=.)/g, "$1-");
}

export function codeOk(raw) {
  const c = String(raw || "").toUpperCase().replace(/[^A-Z0-9]/g, "");
  return c.length >= 16 && c.length <= 64;
}

/** Aceita "rascunho-sync.x.workers.dev", com ou sem https:// e barra no fim. */
export function normalizeUrl(raw) {
  let u = String(raw || "").trim();
  if (!u) return "";
  if (!/^https?:\/\//i.test(u)) u = "https://" + u;
  try {
    const url = new URL(u);
    return `${url.protocol}//${url.host}`;
  } catch {
    return "";
  }
}

export class SyncError extends Error {
  constructor(message, { auth = false } = {}) {
    super(message);
    this.auth = auth;
  }
}

async function post(fetchFn, url, code, body, timeoutMs) {
  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), timeoutMs);
  let res;
  try {
    res = await fetchFn(`${url}/v1/sync`, {
      method: "POST",
      headers: { authorization: `Bearer ${code}`, "content-type": "application/json" },
      body: JSON.stringify(body),
      signal: ctrl.signal,
    });
  } catch {
    throw new SyncError("Sem conexão com o servidor de sincronização.");
  } finally {
    clearTimeout(timer);
  }
  if (res.status === 401) throw new SyncError("O servidor recusou o código de sincronização.", { auth: true });
  if (res.status === 404) throw new SyncError("Endereço do servidor errado (não é o servidor do Rascunho de Frases).", { auth: true });
  if (!res.ok) throw new SyncError(`O servidor respondeu com erro ${res.status}.`);
  let json;
  try {
    json = await res.json();
  } catch {
    throw new SyncError("O endereço não parece ser o servidor do Rascunho de Frases.", { auth: true });
  }
  if (!json || !Array.isArray(json.changes) || typeof json.seq !== "number") {
    throw new SyncError("O endereço não parece ser o servidor do Rascunho de Frases.", { auth: true });
  }
  return json;
}

/**
 * Uma rodada completa: envia tudo o que está marcado aqui e recebe tudo o que mudou lá.
 * @returns {{sent: number, received: number}}
 */
export async function syncOnce(store, fetchFn = fetch, { timeoutMs = 20000, now = () => Date.now() } = {}) {
  const cfg = store.sync;
  if (!cfg.url || !cfg.code) return { sent: 0, received: 0, skipped: true };
  let sent = 0, received = 0;
  for (let attempt = 0; attempt < 2; attempt++) {
    let since = cfg.lastSeq || 0;
    const pending = store.dirtyRecords();
    let reset = false;
    for (;;) {
      const changes = pending.splice(0, BATCH);
      const res = await post(fetchFn, cfg.url, cfg.code, { since, changes }, timeoutMs);
      if (res.seq < since) {
        // O servidor tem menos do que este computador já viu: espaço novo/apagado. Reenvia tudo.
        reset = true;
        break;
      }
      store.markClean(changes);
      sent += (res.stored || []).length;
      received += store.applyRemote(res.changes);
      since = res.seq;
      store.setSyncState({ lastSeq: since });
      if (!res.more && pending.length === 0) break;
    }
    if (!reset) {
      store.setSyncState({ lastSyncAt: now(), lastError: "" });
      return { sent, received };
    }
    store.setSyncState({ lastSeq: 0 });
    store.markAllDirty();
  }
  store.setSyncState({ lastSyncAt: now(), lastError: "" });
  return { sent, received };
}
