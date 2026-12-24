// O trabalho pesado sem internet, numa linha separada para a janela não travar: ler texto de imagem
// (reader.js), limpar o que foi lido e corrigir palavras (words.mjs) e gramática (Harper, grammar.mjs).
import { parentPort } from "node:worker_threads";
import { createRequire } from "node:module";
import fs from "node:fs";
import os from "node:os";
import { Words } from "../shared/words.mjs";
import { fixGrammar, openHarper } from "../shared/grammar.mjs";
import { read, keepLines } from "./reader.js";

const file = (p) => new URL(`../shared/${p}`, import.meta.url);

/** Abre uma vez só; se falhar, a próxima tenta de novo. */
const once = (open) => {
  let p = null;
  return () => (p ??= Promise.resolve().then(open).catch((e) => ((p = null), Promise.reject(e))));
};

const words = once(() => new Words(fs.readFileSync(file("words.txt"), "utf8")));

const reader = once(async () => {
  const require = createRequire(import.meta.url);
  const ort = require("onnxruntime-web/wasm");
  ort.env.wasm.numThreads = Math.max(1, Math.min(4, os.availableParallelism() - 1));
  ort.env.logLevel = "error";
  const open = (name) => ort.InferenceSession.create(fs.readFileSync(file(`ocr/${name}`)), { executionProviders: ["wasm"] });
  return { ort, det: await open("det.onnx"), rec: await open("rec.onnx") };
});

const grammar = once(async () => {
  const harper = await import("../shared/harper/index.js");
  const { binary } = await import("../shared/harper/binary.js");
  return openHarper(harper, binary);
});

const jobs = {
  async read(img) {
    const [m, w] = await Promise.all([reader(), words()]);
    return keepLines(await read(m, img), w);
  },
  async fix(text) {
    const w = await words();
    // Primeiro as palavras, depois a gramática: o Harper entende melhor a frase sem erros de digitação
    const clean = w.fix(text);
    let done = { text: clean.text, fixes: [] };
    try {
      done = await fixGrammar(await grammar(), clean.text);
    } catch {
      // Sem a gramática, ficam as palavras
    }
    return { corrected: done.text, fixes: [...clean.fixes, ...done.fixes] };
  },
  async warm() {
    await Promise.all([reader(), words(), grammar()]);
  },
};

parentPort.on("message", async ({ id, job, data }) => {
  try {
    parentPort.postMessage({ id, ok: await jobs[job](data) });
  } catch (e) {
    parentPort.postMessage({ id, error: String(e?.message || e) });
  }
});
