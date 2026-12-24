// ChatGPT pela API da OpenAI (Responses API): corrige erros de digitação, traduz as frases para o
// português (cada parte abaixo do inglês) e explica em inglês o que está em negrito ou sublinhado.
// Sempre o modelo gpt-6-luna, com respostas em JSON. A tradução e as explicações pedem raciocínio (o
// ChatGPT interpreta a frase antes de responder); a revisão e os exemplos, não. O app Android faz igual (OpenAi.java), com os mesmos textos.
export const API = "https://api.openai.com/v1";
export const MODEL = "gpt-6-luna";
/** Preço do gpt-6-luna em dólares por 1 milhão de tokens. */
export const PRICE = { input: 0.1, cached: 0.01, output: 0.5 };
const TIMEOUT_MS = 120000;
/** Espaço para o raciocínio: ele conta no limite de tokens da resposta (só se paga o que for usado). */
export const REASONING_ROOM = 6000;

export class AiError extends Error {
  constructor(message, { keyProblem = false, status = 0, retry = false, temporary = false, cause } = {}) {
    super(message, cause ? { cause } : undefined);
    this.keyProblem = keyProblem;
    this.status = status;
    /** Vale tentar de novo com menos frases por pedido (a resposta não coube). */
    this.retry = retry;
    /** Passa sozinho: internet, excesso de pedidos ou problema na OpenAI. */
    this.temporary = temporary;
  }
}

/** A chave como foi colada, sem espaços, quebras de linha, caracteres invisíveis e aspas nas pontas. */
export function cleanKey(raw) {
  return String(raw ?? "")
    .replace(/[\s ​-‍⁠﻿]+/g, "")
    .replace(/^["'“”‘’`]+|["'“”‘’`]+$/g, "");
}

/** Chave da Anthropic guardada por uma versão antiga do app: não serve para o ChatGPT. */
export function isOldKey(key) {
  return /^sk-ant-/.test(String(key || ""));
}

/** Tokens gastos por uma resposta: entrada (dos quais em cache) e saída. */
export function usageOf(resp) {
  const u = resp?.usage || {};
  const n = (v) => Math.max(0, Math.round(Number(v) || 0));
  const input = n(u.input_tokens);
  return { input, cached: Math.min(input, n(u.input_tokens_details?.cached_tokens)), output: n(u.output_tokens) };
}

/** Quanto custou, em dólares. */
export function costOf(u) {
  const input = u?.input || 0, cached = Math.min(input, u?.cached || 0), output = u?.output || 0;
  return ((input - cached) * PRICE.input + cached * PRICE.cached + output * PRICE.output) / 1e6;
}

/** Mensagem em português a partir da resposta de erro da OpenAI. */
export function errorFrom(status, body) {
  let e = {};
  try {
    e = JSON.parse(body)?.error || {};
  } catch {
    e = {};
  }
  const code = String(e.code || e.type || "");
  const msg = String(e.message || "");
  if (code === "insufficient_quota" || /quota|billing|credit/i.test(msg) && status === 429) {
    return new AiError("A conta da OpenAI está sem créditos. Adicione créditos em platform.openai.com (Billing).", { keyProblem: true, status });
  }
  if (status === 401 || code === "invalid_api_key") {
    return new AiError("A OpenAI não aceitou a chave. Confira se ela foi copiada inteira (começa com sk-).", { keyProblem: true, status });
  }
  if (code === "model_not_found" || (status === 404 && /model/i.test(msg))) {
    return new AiError(`Essa chave não tem acesso ao modelo ${MODEL}. Confira o projeto da chave em platform.openai.com (Limits → Model usage).`, { keyProblem: true, status });
  }
  if (code === "unsupported_country_region_territory") {
    return new AiError("A OpenAI não atende a região de onde o pedido saiu.", { status });
  }
  if (status === 403) {
    return new AiError("Essa chave da OpenAI não tem permissão para usar o modelo. Use uma chave com permissão “All” ou com acesso a Responses.", { keyProblem: true, status });
  }
  if (status === 429) return new AiError("Muitos pedidos à OpenAI em pouco tempo. Espere um pouco e tente de novo.", { status, temporary: true });
  if (status >= 500) return new AiError("A OpenAI está com problemas agora. Tente de novo em instantes.", { status, temporary: true });
  const short = msg.length > 160 ? msg.slice(0, 160) + "…" : msg;
  return new AiError(short ? `A OpenAI recusou o pedido (${short}).` : `A OpenAI respondeu com erro ${status}.`, { status });
}

async function call(fetchImpl, key, method, path, body = null) {
  if (!key) throw new AiError("Coloque a chave da API da OpenAI nas configurações.", { keyProblem: true });
  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), TIMEOUT_MS);
  let res;
  try {
    res = await fetchImpl(API + path, {
      method,
      headers: { Authorization: `Bearer ${key}`, "Content-Type": "application/json" },
      body: body ? JSON.stringify(body) : undefined,
      signal: ctrl.signal,
    });
  } catch {
    throw new AiError("Sem conexão com a OpenAI. Confira a internet e tente de novo.", { temporary: true });
  } finally {
    clearTimeout(timer);
  }
  const text = await res.text().catch(() => "");
  if (!res.ok) throw errorFrom(res.status, text);
  try {
    return JSON.parse(text);
  } catch {
    throw new AiError("Resposta estranha da OpenAI. Tente de novo.");
  }
}

/** Confere a chave (e o acesso ao modelo) sem gastar tokens. */
export async function checkKey(key, fetchImpl = fetch) {
  await call(fetchImpl, key, "GET", `/models/${MODEL}`);
  return true;
}

/** O corpo do pedido: instruções, o texto, o formato JSON da resposta e o limite de tokens. */
export function buildRequest(p, input, maxTokens, effort = p.effort || "none") {
  return {
    model: MODEL,
    instructions: p.instructions,
    input,
    reasoning: { effort },
    text: { format: { type: "json_schema", name: p.name, strict: true, schema: p.schema } },
    max_output_tokens: maxTokens + (effort === "none" ? 0 : REASONING_ROOM),
    store: false,
  };
}

/** O texto da resposta (ou o motivo de não ter vindo). */
export function outputText(resp) {
  let text = "", refusal = "";
  for (const item of resp?.output || []) {
    if (item?.type !== "message") continue;
    for (const c of item.content || []) {
      if (c?.type === "output_text") text += c.text || "";
      else if (c?.type === "refusal") refusal += c.refusal || "";
    }
  }
  if (resp?.status === "incomplete") {
    const why = resp.incomplete_details?.reason || "";
    if (why === "max_output_tokens") throw new AiError("A resposta não coube no limite. Tente de novo.", { retry: true });
    if (why === "content_filter") throw new AiError("A OpenAI não quis responder sobre esta frase.");
  }
  if (!text && refusal) throw new AiError("A OpenAI não quis responder sobre esta frase.");
  if (!text) throw new AiError("A OpenAI não mandou resposta. Tente de novo.");
  return text;
}

/**
 * Um pedido ao ChatGPT. Devolve a resposta já lida do JSON e os tokens gastos.
 * @param {{name: string, instructions: string, schema: object, effort?: string}} p o pedido (instruções, formato da resposta e raciocínio)
 */
export async function ask(key, p, input, maxTokens, { fetchImpl = fetch, onUsage = null } = {}) {
  let resp;
  try {
    resp = await call(fetchImpl, key, "POST", "/responses", buildRequest(p, input, maxTokens));
  } catch (e) {
    // Modelo que não aceita esse tanto de raciocínio: tenta uma vez com o mínimo que ele aceitar
    if (e instanceof AiError && e.status === 400 && /reasoning|effort/i.test(e.message)) {
      resp = await call(fetchImpl, key, "POST", "/responses", buildRequest(p, input, maxTokens, "low"));
    } else throw e;
  }
  const usage = usageOf(resp);
  onUsage?.(usage, p.name);
  const text = outputText(resp);
  try {
    return { data: JSON.parse(text), usage };
  } catch {
    throw new AiError("A resposta da OpenAI veio num formato inesperado. Tente de novo.", { retry: true });
  }
}
