// ElevenLabs de mentira para os testes automáticos (o app usa quando RF_FAKE_TTS está definido).
// Responde como a API de verdade: vozes da conta, biblioteca, adicionar voz e gerar áudio.

export const FAKE_KEY = "sk_teste_elevenlabs";
/** Uma chave de verdade, mas criada sem a permissão Voices (as chaves do ElevenLabs vêm restritas). */
export const NO_VOICES_KEY = "sk_teste_sem_permissao_voices";

/** Um áudio WAV curtinho (um "bip"), que o navegador consegue tocar. */
export function beep(ms = 250, hz = 660) {
  const rate = 8000;
  const n = Math.round((rate * ms) / 1000);
  const buf = Buffer.alloc(44 + n * 2);
  buf.write("RIFF", 0);
  buf.writeUInt32LE(36 + n * 2, 4);
  buf.write("WAVE", 8);
  buf.write("fmt ", 12);
  buf.writeUInt32LE(16, 16);
  buf.writeUInt16LE(1, 20);
  buf.writeUInt16LE(1, 22);
  buf.writeUInt32LE(rate, 24);
  buf.writeUInt32LE(rate * 2, 28);
  buf.writeUInt16LE(2, 32);
  buf.writeUInt16LE(16, 34);
  buf.write("data", 36);
  buf.writeUInt32LE(n * 2, 40);
  for (let i = 0; i < n; i++) buf.writeInt16LE(Math.round(Math.sin((2 * Math.PI * hz * i) / rate) * 6000), 44 + i * 2);
  return buf;
}

const VOICES = [
  { voice_id: "voz-sarah", name: "Sarah", category: "premade", labels: { accent: "american", gender: "female", age: "young", descriptive: "confident", use_case: "entertainment_tv" }, preview_url: "https://storage.googleapis.com/eleven-public-prod/teste/sarah.mp3" },
  { voice_id: "voz-george", name: "George", category: "premade", labels: { accent: "british", gender: "male", age: "middle_aged", descriptive: "warm", use_case: "narrative_story" }, preview_url: "https://storage.googleapis.com/eleven-public-prod/teste/george.mp3" },
];

const LIBRARY = [
  { public_owner_id: "dono-1", voice_id: "lib-maya", name: "Maya - calm teacher", accent: "american", gender: "female", age: "young", descriptive: "calm", use_case: "informative_educational", language: "en", preview_url: "https://storage.googleapis.com/eleven-public-prod/teste/maya.mp3", free_users_allowed: true, is_added_by_user: false },
  { public_owner_id: "dono-2", voice_id: "lib-oliver", name: "Oliver", accent: "australian", gender: "male", age: "old", descriptive: "deep", use_case: "narrative_story", language: "en", preview_url: "https://storage.googleapis.com/eleven-public-prod/teste/oliver.mp3", free_users_allowed: false, is_added_by_user: false },
];

/** Pedidos recebidos (para os testes conferirem). */
export const calls = [];

function json(status, body) {
  return new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json" } });
}

export async function fakeElevenFetch(url, init = {}) {
  const u = new URL(url);
  const key = init.headers?.["xi-api-key"];
  calls.push({ method: init.method || "GET", path: u.pathname, query: Object.fromEntries(u.searchParams), body: init.body ? JSON.parse(init.body) : null });
  await new Promise((r) => setTimeout(r, 60));
  if (u.hostname === "storage.googleapis.com") return new Response(beep(1500, 520), { status: 200, headers: { "content-type": "audio/wav" } });
  if (key === NO_VOICES_KEY && /voices/.test(u.pathname)) {
    return json(401, { detail: { status: "missing_permissions", message: "The API key you used is missing the permission voices_read to execute this operation." } });
  }
  if (key !== FAKE_KEY && key !== NO_VOICES_KEY) return json(401, { detail: { status: "invalid_api_key", message: "Invalid API key" } });
  if (u.pathname === "/v2/voices") return json(200, { voices: VOICES, has_more: false, total_count: VOICES.length, next_page_token: null });
  if (u.pathname === "/v1/shared-voices") {
    const q = (u.searchParams.get("search") || "").toLowerCase();
    const voices = LIBRARY.filter((v) => !q || v.name.toLowerCase().includes(q) || v.descriptive.includes(q));
    return json(200, { voices, has_more: false, last_sort_id: null });
  }
  const add = /^\/v1\/voices\/add\/([^/]+)\/([^/]+)$/.exec(u.pathname);
  if (add && init.method === "POST") return json(200, { voice_id: `${decodeURIComponent(add[2])}-na-conta` });
  // Com o tempo de cada letra (função "Destacar a palavra falada"): o áudio em base64 e o alinhamento
  const timed = /^\/v1\/text-to-speech\/([^/]+)\/with-timestamps$/.exec(u.pathname);
  if (timed && init.method === "POST") {
    const body = JSON.parse(init.body || "{}");
    if (!body.text) return json(422, { detail: [{ msg: "text is required" }] });
    const chars = [...body.text];
    const step = 1.4 / chars.length;
    const st = chars.map((_, i) => Math.round(i * step * 1000) / 1000);
    const en = chars.map((_, i) => Math.round((i + 1) * step * 1000) / 1000);
    const alignment = { characters: chars, character_start_times_seconds: st, character_end_times_seconds: en };
    return json(200, { audio_base64: beep(1500).toString("base64"), alignment, normalized_alignment: alignment });
  }
  const speak = /^\/v1\/text-to-speech\/([^/]+)$/.exec(u.pathname);
  if (speak && init.method === "POST") {
    const body = JSON.parse(init.body || "{}");
    if (!body.text) return json(422, { detail: [{ msg: "text is required" }] });
    if (/quota/i.test(body.text)) return json(401, { detail: { status: "quota_exceeded", message: "This request exceeds your quota." } });
    return new Response(beep(1500), { status: 200, headers: { "content-type": "audio/mpeg" } });
  }
  return json(404, { detail: { status: "not_found", message: "Not found" } });
}
