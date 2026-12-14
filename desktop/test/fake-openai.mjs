// OpenAI de mentira para os testes automáticos (o app usa quando RF_FAKE_GPT está definido).
// Responde como a Responses API de verdade: conferir a chave, revisar, traduzir e explicar.

export const FAKE_KEY = "sk-teste-openai";

/** Pedidos recebidos (para os testes conferirem). */
export const calls = [];

// Traduções prontas das frases usadas nos testes da tela, em grupos pequenos de palavras, com a
// frase natural em "t" (o resto vira uma tradução genérica)
const w = (e, p, x = 0) => ({ e, p, x });
const GLOSS = {
  "i don't know what you're talking about.": {
    t: "Eu não sei do que você está falando.",
    c: [w("I", "Eu"), w("don't know", "não sei"), w("what you're talking about.", "do que você está falando.", 1)],
  },
  "i gotta **take off** now, see ya!": {
    t: "Eu tenho que ir embora agora, até mais!",
    c: [w("I", "Eu"), w("gotta", "tenho que"), w("take off", "ir embora", 1), w("now,", "agora,"), w("see ya!", "até mais!", 1)],
  },
  "she has a red car.": {
    t: "Ela tem um carro vermelho.",
    c: [w("She", "Ela"), w("has", "tem"), w("a red car.", "um carro vermelho.")],
  },
  // Uma resposta fora das regras (uma palavra por parte): os pedaços não formam a frase natural
  "does she know you?": {
    t: "Ela conhece você?",
    c: [w("Does", "(pergunta)"), w("she", "ela"), w("know", "conhece"), w("you?", "você?")],
  },
};

function gloss(line) {
  const known = GLOSS[line.toLowerCase()];
  if (known) return known;
  const c = line.replace(/\*\*/g, "").split(/\s+/).filter(Boolean).map((e) => w(e, e.toLowerCase()));
  return { t: c.map((k) => k.p).join(" "), c };
}

function respond(body) {
  const name = body?.text?.format?.name;
  const input = String(body?.input || "");
  let out;
  if (name === "proofread") {
    const phrase = /<phrase>([\s\S]*)<\/phrase>/.exec(input)?.[1] ?? input;
    out = phrase === "I dont know what your talking about."
      ? {
          corrected: "I don't know what you're talking about.",
          changes: [
            { original: "dont", fixed: "don't", kind: "apostrophe" },
            { original: "your", fixed: "you're", kind: "spelling" },
          ],
        }
      : { corrected: phrase, changes: [] };
  } else if (name === "gloss") {
    const l = input.split("\n").map((line) => /^(\d+)\. (.*)$/.exec(line)).filter(Boolean).map((m) => {
      const { t, c } = gloss(m[2]);
      return { i: Number(m[1]), t, c };
    });
    out = { l };
  } else if (name === "gloss_notes") {
    // Identificador de expressões: explica as partes que são expressões, no idioma pedido
    const pt = /deeper explanation in Brazilian Portuguese/.test(String(body.instructions || ""));
    const l = input.split("\n").map((line) => /^(\d+)\. (.*)$/.exec(line)).filter(Boolean).map((m) => {
      const { t, c } = gloss(m[2]);
      const n = c.filter((k) => k.x).map((k) => {
        const w = k.e.replace(/[.,!?]+$/, "");
        if (w.toLowerCase() === "take off") {
          return { w, d: pt ? "Ir embora de um lugar, geralmente rápido. É informal e muito comum na fala." : "To leave a place, often quickly. It is informal and very common in speech." };
        }
        return { w, d: pt ? `Explicação em português de "${w}".` : `"${w}" explained in simple English.` };
      });
      return { i: Number(m[1]), t, c, n };
    });
    out = { l };
  } else if (name === "context") {
    // Entender significado: a parte entre [[ e ]], no idioma pedido
    const pt = /marked part, in Brazilian Portuguese/.test(String(body.instructions || ""));
    const sel = /^Marked: (.*)$/m.exec(input)?.[1] || "";
    out = sel.toLowerCase() === "take off"
      ? {
          s: sel,
          d: pt
            ? "“Take off” é um phrasal verb: aqui quer dizer ir embora. Quando vir “take off” falando de uma pessoa, pense em sair de um lugar."
            : "“Take off” is a phrasal verb: here it means to leave. When you see “take off” about a person, think of leaving a place.",
          ex: "We took off right after lunch.",
        }
      : { s: sel, d: pt ? `Explicação em português de “${sel}” nesta frase.` : `“${sel}” explained in simple English.`, ex: `An example with “${sel}”.` };
  } else if (name === "meaning") {
    const parts = [...(/Explain: (.*)$/m.exec(input)?.[1] || "").matchAll(/\*\*(.+?)\*\*/g)].map((m) => m[1]);
    out = {
      m: parts.map((w) => w.toLowerCase() === "take off"
        ? { w, d: "To leave a place, often quickly. Here the speaker means they have to go now.", ex: "It's late, so I'm going to take off." }
        : { w, d: `"${w}" explained in simple English for this sentence.`, ex: `An example with "${w}".` }),
    };
  } else return null;
  const text = JSON.stringify(out);
  return {
    id: "resp_teste",
    object: "response",
    status: "completed",
    model: body.model,
    output: [{ type: "message", role: "assistant", content: [{ type: "output_text", text }] }],
    usage: {
      input_tokens: 60 + Math.ceil((String(body.instructions || "").length + input.length) / 4),
      input_tokens_details: { cached_tokens: 0 },
      output_tokens: Math.ceil(text.length / 4),
      output_tokens_details: { reasoning_tokens: 0 },
    },
  };
}

const json = (status, o) => new Response(JSON.stringify(o), { status, headers: { "content-type": "application/json" } });

export async function fakeOpenAiFetch(url, opts = {}) {
  const u = new URL(url);
  const body = opts.body ? JSON.parse(opts.body) : null;
  calls.push({ method: opts.method || "GET", path: u.pathname, body });
  const key = String(opts.headers?.Authorization || "").replace(/^Bearer /, "");
  if (key !== FAKE_KEY) return json(401, { error: { message: "Incorrect API key provided.", type: "invalid_request_error", code: "invalid_api_key" } });
  if (u.pathname === "/v1/models/gpt-6-luna" && (opts.method || "GET") === "GET") {
    return json(200, { id: "gpt-6-luna", object: "model", owned_by: "openai" });
  }
  if (u.pathname === "/v1/responses" && opts.method === "POST") {
    const r = respond(body);
    if (r) return json(200, r);
  }
  return json(404, { error: { message: "Not found", type: "invalid_request_error" } });
}
