// O leitor de texto em si (PP-OCR, do PaddleOCR, pelo ONNX Runtime em WebAssembly): acha onde há texto na
// imagem e lê cada linha. Feito para texto em cima de foto, como legenda de filme. Tudo no computador.

/** Lado maior da imagem na procura do texto. */
const DET_SIDE = 1280;
/** Altura de cada linha na leitura. */
const REC_HEIGHT = 48;
const MAX_LINES = 60;
/** Folga nas pontas da linha (em alturas), para não perder o ponto final nem o travessão. */
const WIDER = 0.8;
/** As letras do modelo de inglês, na ordem dele (a posição 0 é "nada"). */
const CHARS = "0123456789:;<=>?@ABCDEFGHIJKLMNOPQRSTUVWXYZ[\\]^_`abcdefghijklmnopqrstuvwxyz{|}~!\"#$%&'()*+,-./  ";
/** Abaixo desta certeza, a linha é sujeira da imagem. */
const MIN_SCORE = 0.6;

/**
 * Um pedaço da imagem (canto x0,y0 e os vetores de um passo em cada direção) em w x h pontos, no formato dos
 * modelos: B, G e R separados. Quando diminui, faz a média dos pontos, para não perder os traços finos.
 */
function sample(img, w, h, x0, y0, ux, uy, vx, vy, mean, std) {
  const { data, w: iw, h: ih } = img;
  const out = new Float32Array(3 * w * h);
  const nx = Math.min(4, Math.max(1, Math.round(Math.hypot(ux, uy))));
  const ny = Math.min(4, Math.max(1, Math.round(Math.hypot(vx, vy))));
  const n = nx * ny, area = w * h;
  for (let y = 0; y < h; y++) {
    for (let x = 0; x < w; x++) {
      let r = 0, g = 0, b = 0;
      for (let j = 0; j < ny; j++) {
        for (let i = 0; i < nx; i++) {
          const a = x + (i + 0.5) / nx, c = y + (j + 0.5) / ny;
          const px = Math.min(iw - 1, Math.max(0, x0 + a * ux + c * vx - 0.5));
          const py = Math.min(ih - 1, Math.max(0, y0 + a * uy + c * vy - 0.5));
          const ix = Math.min(iw - 2, px | 0), iy = Math.min(ih - 2, py | 0);
          const fx = px - ix, fy = py - iy;
          const p = (iy * iw + ix) * 4, q = p + iw * 4;
          const w00 = (1 - fx) * (1 - fy), w10 = fx * (1 - fy), w01 = (1 - fx) * fy, w11 = fx * fy;
          r += data[p] * w00 + data[p + 4] * w10 + data[q] * w01 + data[q + 4] * w11;
          g += data[p + 1] * w00 + data[p + 5] * w10 + data[q + 1] * w01 + data[q + 5] * w11;
          b += data[p + 2] * w00 + data[p + 6] * w10 + data[q + 2] * w01 + data[q + 6] * w11;
        }
      }
      const k = y * w + x;
      out[k] = (b / n / 255 - mean[0]) / std[0];
      out[k + area] = (g / n / 255 - mean[1]) / std[1];
      out[k + 2 * area] = (r / n / 255 - mean[2]) / std[2];
    }
  }
  return out;
}

/** O retângulo (que pode estar inclinado) de menor área em volta dos pontos: centro, ângulo, largura e altura. */
export function minRect(points) {
  const p = points.slice().sort((a, b) => a[0] - b[0] || a[1] - b[1]);
  const cross = (o, a, b) => (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0]);
  const half = (list) => {
    const s = [];
    for (const q of list) {
      while (s.length > 1 && cross(s.at(-2), s.at(-1), q) <= 0) s.pop();
      s.push(q);
    }
    s.pop();
    return s;
  };
  const hull = p.length < 3 ? p : [...half(p), ...half(p.reverse())];
  let best = null;
  for (let i = 0; i < hull.length; i++) {
    const a = hull[i], b = hull[(i + 1) % hull.length];
    let t = Math.atan2(b[1] - a[1], b[0] - a[0]);
    // Entre -45 e 45 graus: a largura é sempre o lado mais deitado
    while (t > Math.PI / 4) t -= Math.PI / 2;
    while (t <= -Math.PI / 4) t += Math.PI / 2;
    const c = Math.cos(t), s = Math.sin(t);
    let u0 = Infinity, u1 = -Infinity, v0 = Infinity, v1 = -Infinity;
    for (const [x, y] of hull) {
      const u = x * c + y * s, v = y * c - x * s;
      u0 = Math.min(u0, u); u1 = Math.max(u1, u); v0 = Math.min(v0, v); v1 = Math.max(v1, v);
    }
    const area = (u1 - u0) * (v1 - v0);
    if (!best || area < best.area - 1e-6) {
      const u = (u0 + u1) / 2, v = (v0 + v1) / 2;
      best = { area, cx: u * c - v * s, cy: u * s + v * c, t, w: u1 - u0, h: v1 - v0 };
    }
  }
  return best;
}

/** As manchas do mapa de texto (cada linha de texto é uma), com a certeza média de cada uma. */
export function regions(map, w, h, { on = 0.3, sure = 0.55, grow = 1.6 } = {}) {
  const seen = new Uint8Array(w * h);
  const out = [];
  const stack = [];
  for (let start = 0; start < map.length; start++) {
    if (seen[start] || map[start] <= on) continue;
    let sum = 0, count = 0;
    const edge = [];
    seen[start] = 1;
    stack.push(start);
    while (stack.length) {
      const k = stack.pop();
      const x = k % w, y = (k / w) | 0;
      sum += map[k];
      count++;
      let border = false;
      for (let dy = -1; dy <= 1; dy++) {
        for (let dx = -1; dx <= 1; dx++) {
          const nx = x + dx, ny = y + dy;
          if (nx < 0 || ny < 0 || nx >= w || ny >= h || map[ny * w + nx] <= on) border = true;
          else if (!seen[ny * w + nx]) {
            seen[ny * w + nx] = 1;
            stack.push(ny * w + nx);
          }
        }
      }
      if (border) edge.push([x, y], [x + 1, y], [x, y + 1], [x + 1, y + 1]);
    }
    if (count < 12 || sum / count < sure) continue;
    const r = minRect(edge);
    if (Math.min(r.w, r.h) < 3) continue;
    // O modelo marca só o miolo da linha: aumenta para pegar as letras inteiras
    const d = (r.w * r.h * grow) / (2 * (r.w + r.h));
    out.push({ ...r, w: r.w + 2 * d + r.h * WIDER, h: r.h + 2 * d, score: sum / count });
  }
  return out;
}

/** As letras lidas: a mais provável de cada passo, sem as repetidas nem os vazios. */
export function decode(probs, steps, classes) {
  let text = "", last = 0, sum = 0, n = 0;
  for (let t = 0; t < steps; t++) {
    let best = 0, p = -Infinity;
    for (let c = 0; c < classes; c++) {
      if (probs[t * classes + c] > p) {
        p = probs[t * classes + c];
        best = c;
      }
    }
    if (best && best !== last) {
      text += CHARS[best - 1] ?? "";
      sum += p;
      n++;
    }
    last = best;
  }
  return { text, score: n ? sum / n : 0 };
}

/**
 * @param {{ort: any, det: any, rec: any}} m os modelos já abertos
 * @param {{data: Uint8Array, w: number, h: number}} img a imagem em RGBA
 */
export async function read({ ort, det, rec }, img) {
  if (img.w < 8 || img.h < 8) return [];
  const k = Math.min(1, DET_SIDE / Math.max(img.w, img.h));
  const dw = Math.max(32, Math.round((img.w * k) / 32) * 32), dh = Math.max(32, Math.round((img.h * k) / 32) * 32);
  const sx = img.w / dw, sy = img.h / dh;
  const input = sample(img, dw, dh, 0, 0, sx, 0, 0, sy, [0.485, 0.456, 0.406], [0.229, 0.224, 0.225]);
  const found = await det.run({ [det.inputNames[0]]: new ort.Tensor("float32", input, [1, 3, dh, dw]) });
  const map = found[det.outputNames[0]].data;
  const lines = [];
  for (const r of regions(map, dw, dh).sort((a, b) => b.w * b.h - a.w * a.h).slice(0, MAX_LINES)) {
    // De volta ao tamanho da imagem (as escalas dos dois lados são quase iguais)
    const s = (sx + sy) / 2;
    const w = r.w * s, h = r.h * s, cx = r.cx * sx, cy = r.cy * sy;
    const c = Math.cos(r.t), n = Math.sin(r.t);
    const rw = Math.min(3200, Math.max(16, Math.round((w * REC_HEIGHT) / h)));
    const x0 = cx - (w * c - h * n) / 2, y0 = cy - (w * n + h * c) / 2;
    const crop = sample(img, rw, REC_HEIGHT, x0, y0, (w * c) / rw, (w * n) / rw, (-h * n) / REC_HEIGHT, (h * c) / REC_HEIGHT, [0.5, 0.5, 0.5], [0.5, 0.5, 0.5]);
    const got = (await rec.run({ [rec.inputNames[0]]: new ort.Tensor("float32", crop, [1, 3, REC_HEIGHT, rw]) }))[rec.outputNames[0]];
    const line = decode(got.data, got.dims[1], got.dims[2]);
    const bw = Math.abs(w * c) + Math.abs(h * n), bh = Math.abs(w * n) + Math.abs(h * c);
    const x = Math.max(0, cx - bw / 2), y = Math.max(0, cy - bh / 2);
    lines.push({ ...line, box: { x: Math.round(x), y: Math.round(y), w: Math.round(Math.min(img.w - x, bw)), h: Math.round(Math.min(img.h - y, bh)) } });
  }
  return lines;
}

/**
 * O que vale mostrar: sem as manchas que o modelo leu sem certeza ou que não têm letra, com o texto limpo e
 * de cima para baixo.
 */
export function keepLines(lines, words) {
  const out = [];
  for (const l of lines) {
    const raw = l.text.replace(/\s+/g, " ").trim();
    if (l.score < MIN_SCORE || !/[\p{L}\p{N}]/u.test(raw)) continue;
    // Uma letra ou um número sozinho na imagem quase sempre é desenho
    if (raw.replace(/[^\p{L}\p{N}]/gu, "").length < 2 && !/^[-"']*(?:I|A)[.!?"']+$/.test(raw)) continue;
    const text = words.clean(raw);
    if (text) out.push({ text, box: l.box, confidence: Math.round(l.score * 100) });
  }
  return out.sort((a, b) => {
    const tol = Math.min(a.box.h, b.box.h) / 2;
    const ay = a.box.y + a.box.h / 2, by = b.box.y + b.box.h / 2;
    return Math.abs(ay - by) > tol ? ay - by : a.box.x - b.box.x;
  });
}
