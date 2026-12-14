// OpenAI de mentira para os testes automáticos (o app usa quando RF_FAKE_GPT está definido).
// Responde como a Responses API de verdade: conferir a chave, revisar, traduzir e explicar.

export const FAKE_KEY = "sk-teste-openai";

/** Pedidos recebidos (para os testes conferirem). */
export const calls = [];

// Traduções prontas das frases usadas nos testes da tela: os blocos pela estrutura da frase, a
// frase natural em "t" e o "como entender" das partes difíceis em "n" (o resto vira uma tradução
// genérica, palavra por palavra)
const w = (e, p, x = 0) => ({ e, p, x });
const GLOSS = {
  "i don't know what you're talking about.": {
    t: "Não sei do que você está falando.",
    c: [w("I don't know", "Eu não sei"), w("what", "do que"), w("you're talking about.", "você está falando.")],
    n: [
      { w: "don't", d: "“do” + “not”; o “do” só ajuda a negar e não se traduz." },
      { w: "talking about", d: "“talk about” é falar sobre algo; o “about” vira o “do” de “do que”." },
    ],
  },
  "i gotta **take off** now, see ya!": {
    t: "Tenho que ir embora agora, até mais!",
    c: [w("I gotta", "Eu tenho que"), w("take off", "ir embora", 1), w("now,", "agora,"), w("see ya!", "até mais!", 1)],
    n: [
      { w: "gotta", d: "jeito falado de “got to”: ter que." },
      { w: "take off", d: "“take” (pegar) + “off” (para fora); juntas, falando de uma pessoa, querem dizer ir embora." },
    ],
  },
  "she has a red car.": {
    t: "Ela tem um carro vermelho.",
    c: [w("She has", "Ela tem"), w("a red car.", "um carro vermelho.")],
    n: [],
  },
  "does she know you?": {
    t: "Ela conhece você?",
    c: [w("Does she know", "Ela conhece"), w("you?", "você?")],
    n: [{ w: "Does", d: "só mostra que a frase é uma pergunta; não tem tradução." }],
  },
};

function gloss(line) {
  const known = GLOSS[line.toLowerCase()];
  if (known) return known;
  const c = line.replace(/\*\*/g, "").split(/\s+/).filter(Boolean).map((e) => w(e, e.toLowerCase()));
  return { t: c.map((k) => k.p).join(" "), c, n: [] };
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
      const { t, c, n } = gloss(m[2]);
      return { i: Number(m[1]), t, c, n };
    });
    out = { l };
  } else if (name === "context") {
    // Entender significado: a parte entre [[ e ]]; em português vem a tradução, em inglês não
    const pt = /explain it in Brazilian Portuguese/.test(String(body.instructions || ""));
    const sel = /^Marked: (.*)$/m.exec(input)?.[1] || "";
    const low = sel.toLowerCase();
    // "take" e "gott" são só um pedaço: a resposta traz a estrutura inteira
    const f = low === "take" ? "take off" : low === "gott" ? "gotta" : sel;
    out = f.toLowerCase() === "take off"
      ? {
          s: sel,
          f,
          tr: "ir embora",
          d: pt
            ? `${low === "take" ? "“Take” faz parte de “take off”, um" : "“Take off” é um"} phrasal verb: aqui quer dizer ir embora. Quando vir “take off” falando de uma pessoa, pense em sair de um lugar.`
            : `${low === "take" ? "“Take” is part of “take off”, a" : "“Take off” is a"} phrasal verb: here it means to leave. When you see “take off” about a person, think of leaving a place.`,
          ex: "We took off right after lunch.",
        }
      : f === "gotta"
        ? {
            s: sel,
            f,
            tr: "tenho que",
            d: pt
              ? "“Gott” é o começo de “gotta”, o jeito falado de “got to”: quer dizer “ter que”. Quando vir “gotta” antes de um verbo, pense em obrigação."
              : "“Gott” is the start of “gotta”, the spoken form of “got to”: it means “have to”. When you see “gotta” before a verb, think of something you must do.",
            ex: "I gotta go now.",
          }
        : { s: sel, f, tr: `tradução de “${sel}”`, d: pt ? `Explicação em português de “${sel}” nesta frase.` : `“${sel}” explained in simple English.`, ex: `An example with “${sel}”.` };
    // O formato em inglês não tem tradução
    if (!pt) delete out.tr;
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
