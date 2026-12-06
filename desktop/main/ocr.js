// Leitor de texto de imagens (OCR) no próprio computador, sem internet: Tesseract com o modelo de inglês.
import { createRequire } from "node:module";

const require = createRequire(import.meta.url);
let workerPromise = null;

async function worker() {
  if (!workerPromise) {
    const { createWorker, OEM } = require("tesseract.js");
    const eng = require("@tesseract.js-data/eng");
    workerPromise = createWorker("eng", OEM.LSTM_ONLY, {
      langPath: eng.langPath,
      gzip: eng.gzip,
      cacheMethod: "none",
    }).catch((e) => {
      workerPromise = null;
      throw e;
    });
  }
  return workerPromise;
}

/** Já deixa o leitor pronto (carregar o modelo leva um ou dois segundos). */
export function warmUp() {
  worker().catch(() => {});
}

/**
 * Lê as linhas de texto da imagem.
 * @param {Buffer} image PNG/JPEG/BMP/WebP
 * @returns {Promise<Array<{text: string, box: {x: number, y: number, w: number, h: number}, confidence: number}>>}
 */
export async function readLines(image) {
  const w = await worker();
  const { data } = await w.recognize(image, {}, { blocks: true, text: false });
  const lines = [];
  for (const block of data.blocks || []) {
    for (const para of block.paragraphs || []) {
      for (const line of para.lines || []) {
        const text = String(line.text || "").replace(/\s+/g, " ").trim();
        if (!text) continue;
        // Descarta "linhas" que são só sujeira da imagem (risquinhos, bordas)
        if (line.confidence < 35 && !/[A-Za-z]{2,}/.test(text)) continue;
        const b = line.bbox;
        lines.push({ text, box: { x: b.x0, y: b.y0, w: b.x1 - b.x0, h: b.y1 - b.y0 }, confidence: Math.round(line.confidence) });
      }
    }
  }
  lines.sort((a, b) => {
    const tol = Math.min(a.box.h, b.box.h) / 2;
    const ay = a.box.y + a.box.h / 2, by = b.box.y + b.box.h / 2;
    return Math.abs(ay - by) > tol ? ay - by : a.box.x - b.box.x;
  });
  return lines;
}

export async function shutdown() {
  if (!workerPromise) return;
  try {
    const w = await workerPromise;
    await w.terminate();
  } catch {
    // nada a fazer
  }
  workerPromise = null;
}
