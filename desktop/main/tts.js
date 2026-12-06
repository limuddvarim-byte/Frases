// Áudio das frases com o ElevenLabs: lista as vozes da conta e da biblioteca, adiciona uma voz da
// biblioteca à conta e gera o áudio (mp3) de cada frase. Os áudios ficam guardados numa pasta do
// computador: cada frase gasta créditos do ElevenLabs só na primeira vez (com a mesma voz e o mesmo texto).
import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";

export const API = "https://api.elevenlabs.io";
/** Modelo com a melhor qualidade para frases curtas em inglês (1 crédito por letra). */
export const MODEL = "eleven_multilingual_v2";
export const FORMAT = "mp3_44100_128";
const TIMEOUT_MS = 30000;

export class TtsError extends Error {
  constructor(message, { keyProblem = false, status = 0 } = {}) {
    super(message);
    this.keyProblem = keyProblem;
    this.status = status;
  }
}

// Rótulos das vozes em português (os outros ficam como vêm)
const LABELS = {
  female: "feminina", male: "masculina", neutral: "neutra",
  young: "jovem", middle_aged: "meia-idade", "middle aged": "meia-idade", old: "madura",
  american: "americano", british: "britânico", australian: "australiano", irish: "irlandês",
  scottish: "escocês", canadian: "canadense", "english-swedish": "inglês-sueco", indian: "indiano",
  african: "africano", "south african": "sul-africano", "new zealand": "neozelandês", standard: "padrão",
};

function label(v) {
  const s = String(v || "").trim();
  if (!s) return "";
  const k = s.toLowerCase().replace(/-/g, " ").replace(/_/g, " ");
  return LABELS[s.toLowerCase()] || LABELS[k] || LABELS[k.replace(/ /g, "_")] || s.replace(/_/g, " ");
}

function info(parts) {
  const seen = new Set();
  return parts
    .map(label)
    .filter((p) => p && !seen.has(p.toLowerCase()) && seen.add(p.toLowerCase()))
    .join(" · ");
}

/** Texto falado: a frase sem formatação, numa linha. */
export function spokenText(text) {
  return String(text || "").replace(/\s+/g, " ").trim();
}

/** Nome do arquivo do áudio: muda se a voz ou o texto mudarem. */
export function audioKey(voiceId, text) {
  return crypto.createHash("sha256").update(`${voiceId}|${MODEL}|${spokenText(text)}`).digest("hex").slice(0, 32);
}

/** Mensagem em português a partir da resposta de erro do ElevenLabs. */
/** A chave como foi colada, sem espaços, quebras de linha, caracteres invisíveis e aspas nas pontas. */
export function cleanKey(raw) {
  return String(raw ?? "")
    .replace(/[\s\u00A0\u200B-\u200D\u2060\uFEFF]+/g, "")
    .replace(/^["'“”‘’`]+|["'“”‘’`]+$/g, "");
}

// Nomes das permissões das chaves do ElevenLabs, como aparecem no site
const PERMISSIONS = {
  voices_read: "Voices (leitura)",
  voices_write: "Voices (escrita)",
  text_to_speech: "Text to Speech",
  models_read: "Models (leitura)",
  user_read: "User (leitura)",
};

/** A chave existe, mas falta uma permissão: diz qual e onde ativar. */
export function permissionMessage(msg) {
  const name = (/permissions?\W+([a-z]+(?:_[a-z]+)+)/i.exec(String(msg || ""))?.[1] || "").toLowerCase();
  const which = name ? `a permissão ${PERMISSIONS[name] || name}` : "uma permissão que o app precisa";
  return `A chave do ElevenLabs foi reconhecida, mas não tem ${which}. No site do ElevenLabs, em Developers → API Keys, `
    + "edite a chave e ative Text to Speech e Voices (leitura e escrita), ou crie uma chave sem restrição (“Restrict key” desligado).";
}

export function errorFrom(status, body) {
  let detail = null;
  try {
    detail = JSON.parse(body)?.detail ?? null;
  } catch {
    detail = null;
  }
  const code = typeof detail === "object" && detail && !Array.isArray(detail) ? String(detail.status || detail.code || "") : "";
  const msg = typeof detail === "string" ? detail
    : Array.isArray(detail) ? String(detail[0]?.msg || "")
      : String(detail?.message || "");
  if (code === "quota_exceeded" || /quota|credits? (remaining|left)/i.test(msg)) {
    return new TtsError("Os créditos do ElevenLabs acabaram. Eles voltam no começo do próximo ciclo do seu plano.", { status });
  }
  if (code === "missing_permissions" || /missing[\s\S]{0,40}permission|permission[\s\S]{0,40}(missing|required|denied|not allowed)/i.test(msg)) {
    return new TtsError(permissionMessage(msg), { keyProblem: true, status });
  }
  if (code === "invalid_api_key" || (status === 401 && !code)) {
    return new TtsError(`O ElevenLabs recusou a chave${msg ? ` (“${msg}”)` : ""}. Confira se ela foi copiada inteira, sem faltar letras.`, { keyProblem: true, status });
  }
  if (code === "voice_not_found" || (status === 404 && /voice/i.test(msg))) {
    return new TtsError("Essa voz não está mais na sua conta do ElevenLabs. Escolha outra nas configurações.", { status });
  }
  if (/free/i.test(code) || /free (users|tier|plan)/i.test(msg)) {
    return new TtsError("Essa voz não funciona no plano grátis do ElevenLabs. Use uma das vozes padrão ou um plano pago.", { status });
  }
  if (status === 429) return new TtsError("O ElevenLabs está ocupado ou recebeu pedidos demais. Tente de novo em instantes.", { status });
  if (status >= 500) return new TtsError("O ElevenLabs está com problemas agora. Tente de novo mais tarde.", { status });
  return new TtsError(msg ? `ElevenLabs: ${msg}` : `O ElevenLabs respondeu com erro ${status}.`, { status, keyProblem: status === 401 });
}

async function call(fetchImpl, key, method, pathAndQuery, { body = null, binary = false } = {}) {
  if (!key) throw new TtsError("Coloque a chave do ElevenLabs nas configurações.", { keyProblem: true });
  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), TIMEOUT_MS);
  let res;
  try {
    res = await fetchImpl(API + pathAndQuery, {
      method,
      headers: {
        "xi-api-key": key,
        Accept: binary ? "audio/mpeg" : "application/json",
        ...(body ? { "Content-Type": "application/json" } : {}),
      },
      body: body ? JSON.stringify(body) : undefined,
      signal: ctrl.signal,
    });
  } catch {
    throw new TtsError("Sem conexão com o ElevenLabs.");
  } finally {
    clearTimeout(timer);
  }
  if (!res.ok) throw errorFrom(res.status, await res.text().catch(() => ""));
  if (binary) return Buffer.from(await res.arrayBuffer());
  try {
    return await res.json();
  } catch {
    throw new TtsError("Resposta estranha do ElevenLabs. Tente de novo.");
  }
}

/** Vozes da conta (inclui as vozes padrão do ElevenLabs e as que você adicionou da biblioteca). */
export async function listVoices(key, fetchImpl = fetch) {
  const out = [];
  let token = "";
  for (let page = 0; page < 10; page++) {
    const q = new URLSearchParams({ page_size: "100", include_total_count: "false" });
    if (token) q.set("next_page_token", token);
    const r = await call(fetchImpl, key, "GET", `/v2/voices?${q}`);
    for (const v of Array.isArray(r?.voices) ? r.voices : []) {
      if (!v?.voice_id) continue;
      const l = v.labels || {};
      out.push({
        id: String(v.voice_id),
        name: String(v.name || "Sem nome"),
        info: info([l.gender, l.age, l.accent, l.descriptive || l.description, l.use_case]),
        preview: typeof v.preview_url === "string" ? v.preview_url : "",
        category: String(v.category || ""),
      });
    }
    token = r?.has_more && r?.next_page_token ? String(r.next_page_token) : "";
    if (!token) break;
  }
  return out;
}

/** Busca na biblioteca de vozes do ElevenLabs (vozes da comunidade), só em inglês. */
export async function searchLibrary(key, query = "", page = 0, fetchImpl = fetch) {
  const q = new URLSearchParams({ page_size: "30", language: "en", page: String(Math.max(0, page | 0)) });
  if (String(query).trim()) q.set("search", String(query).trim());
  const r = await call(fetchImpl, key, "GET", `/v1/shared-voices?${q}`);
  const voices = (Array.isArray(r?.voices) ? r.voices : [])
    .filter((v) => v?.voice_id && v?.public_owner_id)
    .map((v) => ({
      id: String(v.voice_id),
      ownerId: String(v.public_owner_id),
      name: String(v.name || "Sem nome"),
      info: info([v.gender, v.age, v.accent, v.descriptive, v.use_case]),
      preview: typeof v.preview_url === "string" ? v.preview_url : "",
      added: !!v.is_added_by_user,
      freeOk: v.free_users_allowed !== false,
    }));
  return { voices, more: !!r?.has_more };
}

/** Adiciona uma voz da biblioteca à conta; devolve o id dela para usar no áudio. */
export async function addLibraryVoice(key, ownerId, voiceId, name, fetchImpl = fetch) {
  const r = await call(fetchImpl, key, "POST", `/v1/voices/add/${encodeURIComponent(ownerId)}/${encodeURIComponent(voiceId)}`, {
    body: { new_name: String(name || "Voz da biblioteca").slice(0, 100) },
  });
  return String(r?.voice_id || voiceId);
}

/** Gera o áudio (mp3) de um texto. */
export async function speak(key, voiceId, text, fetchImpl = fetch) {
  const t = spokenText(text);
  if (!t) throw new TtsError("A frase está vazia.");
  if (!voiceId) throw new TtsError("Escolha uma voz nas configurações.");
  const q = new URLSearchParams({ output_format: FORMAT });
  return call(fetchImpl, key, "POST", `/v1/text-to-speech/${encodeURIComponent(voiceId)}?${q}`, {
    body: { text: t, model_id: MODEL },
    binary: true,
  });
}

/** Prévia de uma voz (o mp3 de exemplo que o ElevenLabs guarda). Só endereços https conhecidos. */
export async function fetchPreview(url, fetchImpl = fetch) {
  let u;
  try {
    u = new URL(url);
  } catch {
    throw new TtsError("Prévia indisponível.");
  }
  const hosts = ["storage.googleapis.com", "elevenlabs.io", "api.elevenlabs.io", "eleven-public-cdn.elevenlabs.io"];
  if (u.protocol !== "https:" || !hosts.some((h) => u.hostname === h || u.hostname.endsWith("." + h))) throw new TtsError("Prévia indisponível.");
  let res;
  try {
    res = await fetchImpl(u.toString());
  } catch {
    throw new TtsError("Sem conexão para tocar a prévia.");
  }
  if (!res.ok) throw new TtsError("Prévia indisponível.");
  const buf = Buffer.from(await res.arrayBuffer());
  if (buf.length > 5 * 1024 * 1024) throw new TtsError("Prévia indisponível.");
  return buf;
}

/** Pasta com os áudios já gerados. */
export class AudioCache {
  constructor(dir) {
    this.dir = path.join(dir, "audio");
  }

  file(voiceId, text) {
    return path.join(this.dir, `${audioKey(voiceId, text)}.mp3`);
  }

  has(voiceId, text) {
    try {
      return fs.statSync(this.file(voiceId, text)).size > 0;
    } catch {
      return false;
    }
  }

  read(voiceId, text) {
    try {
      return fs.readFileSync(this.file(voiceId, text));
    } catch {
      return null;
    }
  }

  write(voiceId, text, buf) {
    fs.mkdirSync(this.dir, { recursive: true });
    const f = this.file(voiceId, text);
    fs.writeFileSync(f + ".tmp", buf);
    fs.renameSync(f + ".tmp", f);
  }

  /** Apaga os áudios que não servem mais (frases que saíram da lista, voz trocada). */
  prune(keep) {
    const names = new Set([...keep].map((k) => `${k}.mp3`));
    let n = 0;
    try {
      for (const f of fs.readdirSync(this.dir)) {
        if (!f.endsWith(".mp3") || names.has(f)) continue;
        fs.rmSync(path.join(this.dir, f), { force: true });
        n++;
      }
    } catch {
      // pasta ainda não existe
    }
    return n;
  }
}
