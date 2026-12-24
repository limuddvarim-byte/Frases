// Leitor de texto de imagens e corretor de inglês no próprio computador, sem internet (o trabalho é do worker.js).
import { Worker } from "node:worker_threads";

let worker = null;
let next = 1;
const waiting = new Map();

function start() {
  if (worker) return worker;
  const w = new Worker(new URL("./worker.js", import.meta.url));
  worker = w;
  w.unref();
  w.on("message", ({ id, ok, error }) => {
    const p = waiting.get(id);
    waiting.delete(id);
    if (error) p?.reject(new Error(error));
    else p?.resolve(ok);
    if (!waiting.size) w.unref();
  });
  const fail = (e) => {
    if (worker !== w) return;
    worker = null;
    for (const p of waiting.values()) p.reject(e instanceof Error ? e : new Error("O leitor parou."));
    waiting.clear();
  };
  w.on("error", fail);
  w.on("exit", fail);
  return w;
}

function ask(job, data) {
  return new Promise((resolve, reject) => {
    const w = start(), id = next++;
    waiting.set(id, { resolve, reject });
    w.ref();
    w.postMessage({ id, job, data });
  });
}

/** Já deixa tudo pronto (abrir os modelos leva um ou dois segundos). */
export function warmUp() {
  ask("warm").catch(() => {});
}

/**
 * Lê as linhas de texto da imagem, de cima para baixo.
 * @param {{data: Uint8Array, w: number, h: number}} image os pontos da imagem, em RGBA
 * @returns {Promise<Array<{text: string, box: {x: number, y: number, w: number, h: number}, confidence: number}>>}
 */
export const readLines = (image) => ask("read", image);

/**
 * Corrige um texto em inglês sem internet, no mesmo formato da revisão com o ChatGPT.
 * @returns {Promise<{corrected: string, fixes: Array<{original: string, fixed: string, kind: string}>}>}
 */
export const fixText = (text) => ask("fix", String(text));

export async function shutdown() {
  const w = worker;
  worker = null;
  waiting.clear();
  await w?.terminate();
}
