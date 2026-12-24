package com.rascunhodefrases.app;

import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

/**
 * O leitor de texto em si (PP-OCR, do PaddleOCR, pelo ONNX Runtime): acha onde há texto na imagem e lê cada
 * linha, no próprio celular. É o mesmo do app de computador (desktop/main/reader.js), com os mesmos modelos.
 */
public final class Reader implements AutoCloseable {
    private static final int DET_SIDE = 1280;
    private static final int REC_HEIGHT = 48;
    private static final int MAX_LINES = 60;
    /** Folga nas pontas da linha (em alturas), para não perder o ponto final nem o travessão. */
    private static final double WIDER = 0.8;
    private static final String CHARS = "0123456789:;<=>?@ABCDEFGHIJKLMNOPQRSTUVWXYZ[\\]^_`abcdefghijklmnopqrstuvwxyz{|}~!\"#$%&'()*+,-./  ";
    /** Abaixo desta certeza, a linha é sujeira da imagem. */
    private static final double MIN_SCORE = 0.6;

    public static final class Line {
        public final String text;
        public final double score;
        public final int left, top, right, bottom;

        Line(String text, double score, int left, int top, int right, int bottom) {
            this.text = text;
            this.score = score;
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
        }
    }

    /** Um retângulo que pode estar inclinado: centro, ângulo, largura e altura. */
    static final class Box {
        double cx, cy, t, w, h;
    }

    private final OrtEnvironment env;
    private final OrtSession det, rec;

    public Reader(byte[] detModel, byte[] recModel) throws OrtException {
        env = OrtEnvironment.getEnvironment();
        try (OrtSession.SessionOptions o = new OrtSession.SessionOptions()) {
            o.setIntraOpNumThreads(Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 1)));
            det = env.createSession(detModel, o);
            rec = env.createSession(recModel, o);
        }
    }

    @Override
    public void close() throws OrtException {
        det.close();
        rec.close();
    }

    /** Um pedaço da imagem no formato dos modelos: B, G e R separados. Quando diminui, faz a média dos pontos. */
    private static float[] sample(int[] img, int iw, int ih, int w, int h, double x0, double y0, double ux, double uy, double vx, double vy, double[] mean, double[] std) {
        float[] out = new float[3 * w * h];
        int nx = (int) Math.min(4, Math.max(1, Math.round(Math.hypot(ux, uy))));
        int ny = (int) Math.min(4, Math.max(1, Math.round(Math.hypot(vx, vy))));
        int n = nx * ny, area = w * h;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double r = 0, g = 0, b = 0;
                for (int j = 0; j < ny; j++) {
                    for (int i = 0; i < nx; i++) {
                        double a = x + (i + 0.5) / nx, c = y + (j + 0.5) / ny;
                        double px = Math.min(iw - 1, Math.max(0, x0 + a * ux + c * vx - 0.5));
                        double py = Math.min(ih - 1, Math.max(0, y0 + a * uy + c * vy - 0.5));
                        int ix = Math.min(iw - 2, (int) px), iy = Math.min(ih - 2, (int) py);
                        double fx = px - ix, fy = py - iy;
                        int p = iy * iw + ix;
                        int c00 = img[p], c10 = img[p + 1], c01 = img[p + iw], c11 = img[p + iw + 1];
                        double w00 = (1 - fx) * (1 - fy), w10 = fx * (1 - fy), w01 = (1 - fx) * fy, w11 = fx * fy;
                        r += (c00 >> 16 & 255) * w00 + (c10 >> 16 & 255) * w10 + (c01 >> 16 & 255) * w01 + (c11 >> 16 & 255) * w11;
                        g += (c00 >> 8 & 255) * w00 + (c10 >> 8 & 255) * w10 + (c01 >> 8 & 255) * w01 + (c11 >> 8 & 255) * w11;
                        b += (c00 & 255) * w00 + (c10 & 255) * w10 + (c01 & 255) * w01 + (c11 & 255) * w11;
                    }
                }
                int k = y * w + x;
                out[k] = (float) ((b / n / 255 - mean[0]) / std[0]);
                out[k + area] = (float) ((g / n / 255 - mean[1]) / std[1]);
                out[k + 2 * area] = (float) ((r / n / 255 - mean[2]) / std[2]);
            }
        }
        return out;
    }

    private static long cross(int[] o, int[] a, int[] b) {
        return (long) (a[0] - o[0]) * (b[1] - o[1]) - (long) (a[1] - o[1]) * (b[0] - o[0]);
    }

    private static List<int[]> half(List<int[]> p) {
        List<int[]> s = new ArrayList<>();
        for (int[] q : p) {
            while (s.size() > 1 && cross(s.get(s.size() - 2), s.get(s.size() - 1), q) <= 0) s.remove(s.size() - 1);
            s.add(q);
        }
        s.remove(s.size() - 1);
        return s;
    }

    /** O retângulo (que pode estar inclinado) de menor área em volta dos pontos. */
    static Box minRect(List<int[]> points) {
        List<int[]> p = new ArrayList<>(points);
        Collections.sort(p, (a, b) -> a[0] != b[0] ? Integer.compare(a[0], b[0]) : Integer.compare(a[1], b[1]));
        List<int[]> hull = half(p);
        Collections.reverse(p);
        hull.addAll(half(p));
        Box best = null;
        double least = 0;
        for (int i = 0; i < hull.size(); i++) {
            int[] a = hull.get(i), b = hull.get((i + 1) % hull.size());
            double t = Math.atan2(b[1] - a[1], b[0] - a[0]);
            // Entre -45 e 45 graus: a largura é sempre o lado mais deitado
            while (t > Math.PI / 4) t -= Math.PI / 2;
            while (t <= -Math.PI / 4) t += Math.PI / 2;
            double c = Math.cos(t), s = Math.sin(t);
            double u0 = Double.MAX_VALUE, u1 = -Double.MAX_VALUE, v0 = Double.MAX_VALUE, v1 = -Double.MAX_VALUE;
            for (int[] q : hull) {
                double u = q[0] * c + q[1] * s, v = q[1] * c - q[0] * s;
                u0 = Math.min(u0, u);
                u1 = Math.max(u1, u);
                v0 = Math.min(v0, v);
                v1 = Math.max(v1, v);
            }
            double area = (u1 - u0) * (v1 - v0);
            if (best == null || area < least - 1e-6) {
                double u = (u0 + u1) / 2, v = (v0 + v1) / 2;
                least = area;
                best = new Box();
                best.cx = u * c - v * s;
                best.cy = u * s + v * c;
                best.t = t;
                best.w = u1 - u0;
                best.h = v1 - v0;
            }
        }
        return best;
    }

    /** As manchas do mapa de texto: cada linha de texto é uma. */
    static List<Box> regions(float[] map, int w, int h) {
        final float on = 0.3f;
        final double sure = 0.55, grow = 1.6;
        boolean[] seen = new boolean[w * h];
        int[] stack = new int[w * h];
        List<Box> out = new ArrayList<>();
        for (int start = 0; start < w * h; start++) {
            if (seen[start] || map[start] <= on) continue;
            double sum = 0;
            int count = 0, n = 0;
            List<int[]> edge = new ArrayList<>();
            seen[start] = true;
            stack[n++] = start;
            while (n > 0) {
                int k = stack[--n], x = k % w, y = k / w;
                sum += map[k];
                count++;
                boolean border = false;
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = x + dx, ny = y + dy;
                        if (nx < 0 || ny < 0 || nx >= w || ny >= h || map[ny * w + nx] <= on) border = true;
                        else if (!seen[ny * w + nx]) {
                            seen[ny * w + nx] = true;
                            stack[n++] = ny * w + nx;
                        }
                    }
                }
                if (border) {
                    edge.add(new int[]{x, y});
                    edge.add(new int[]{x + 1, y});
                    edge.add(new int[]{x, y + 1});
                    edge.add(new int[]{x + 1, y + 1});
                }
            }
            if (count < 12 || sum / count < sure) continue;
            Box r = minRect(edge);
            if (r == null || Math.min(r.w, r.h) < 3) continue;
            // O modelo marca só o miolo da linha: aumenta para pegar as letras inteiras
            double d = (r.w * r.h * grow) / (2 * (r.w + r.h));
            r.w += 2 * d + r.h * WIDER;
            r.h += 2 * d;
            out.add(r);
        }
        return out;
    }

    private static float[] run(OrtEnvironment env, OrtSession s, float[] in, int h, int w, long[] shape) throws OrtException {
        try (OnnxTensor t = OnnxTensor.createTensor(env, FloatBuffer.wrap(in), new long[]{1, 3, h, w});
             OrtSession.Result r = s.run(Collections.singletonMap(s.getInputNames().iterator().next(), t))) {
            OnnxTensor o = (OnnxTensor) r.get(0);
            long[] dims = o.getInfo().getShape();
            System.arraycopy(dims, 0, shape, 0, Math.min(dims.length, shape.length));
            FloatBuffer b = o.getFloatBuffer();
            float[] out = new float[b.remaining()];
            b.get(out);
            return out;
        }
    }

    /** Lê a imagem (pontos ARGB): as linhas que valem mostrar, de cima para baixo e com o texto limpo. */
    public List<Line> read(int[] img, int iw, int ih, Words words) throws OrtException {
        List<Line> lines = new ArrayList<>();
        if (iw < 8 || ih < 8) return lines;
        double k = Math.min(1, DET_SIDE / (double) Math.max(iw, ih));
        int dw = (int) Math.max(32, Math.round(iw * k / 32) * 32), dh = (int) Math.max(32, Math.round(ih * k / 32) * 32);
        double sx = iw / (double) dw, sy = ih / (double) dh, s = (sx + sy) / 2;
        long[] shape = new long[4];
        float[] map = run(env, det, sample(img, iw, ih, dw, dh, 0, 0, sx, 0, 0, sy,
                new double[]{0.485, 0.456, 0.406}, new double[]{0.229, 0.224, 0.225}), dh, dw, shape);
        List<Box> found = regions(map, dw, dh);
        Collections.sort(found, (a, b) -> Double.compare(b.w * b.h, a.w * a.h));
        double[] half = {0.5, 0.5, 0.5};
        for (Box r : found.subList(0, Math.min(MAX_LINES, found.size()))) {
            double w = r.w * s, h = r.h * s, cx = r.cx * sx, cy = r.cy * sy, c = Math.cos(r.t), n = Math.sin(r.t);
            int rw = (int) Math.min(3200, Math.max(16, Math.round(w * REC_HEIGHT / h)));
            float[] crop = sample(img, iw, ih, rw, REC_HEIGHT, cx - (w * c - h * n) / 2, cy - (w * n + h * c) / 2,
                    w * c / rw, w * n / rw, -h * n / REC_HEIGHT, h * c / REC_HEIGHT, half, half);
            float[] probs = run(env, rec, crop, REC_HEIGHT, rw, shape);
            double[] score = new double[1];
            String text = keep(decode(probs, (int) shape[1], (int) shape[2], score), score[0], words);
            if (text.isEmpty()) continue;
            double bw = Math.abs(w * c) + Math.abs(h * n), bh = Math.abs(w * n) + Math.abs(h * c);
            int x = (int) Math.round(Math.max(0, cx - bw / 2)), y = (int) Math.round(Math.max(0, cy - bh / 2));
            lines.add(new Line(text, score[0], x, y, (int) Math.min(iw, Math.round(x + bw)), (int) Math.min(ih, Math.round(y + bh))));
        }
        sort(lines);
        return lines;
    }

    /** De cima para baixo; na mesma altura, da esquerda para a direita. */
    private static void sort(List<Line> lines) {
        // Inserção: "a mesma altura" não é uma ordem perfeita, e o Collections.sort pode reclamar disso
        for (int i = 1; i < lines.size(); i++) {
            Line l = lines.get(i);
            int j = i;
            while (j > 0 && after(lines.get(j - 1), l)) {
                lines.set(j, lines.get(j - 1));
                j--;
            }
            lines.set(j, l);
        }
    }

    private static boolean after(Line a, Line b) {
        double tol = Math.min(a.bottom - a.top, b.bottom - b.top) / 2.0;
        double d = (a.top + a.bottom) / 2.0 - (b.top + b.bottom) / 2.0;
        return Math.abs(d) > tol ? d > 0 : a.left > b.left;
    }

    /** O texto limpo da linha, ou "" quando ela é só uma mancha da imagem. */
    static String keep(String text, double score, Words words) {
        String raw = text.replaceAll("\\s+", " ").trim();
        String letters = raw.replaceAll("[^\\p{L}\\p{N}]", "");
        if (score < MIN_SCORE || letters.isEmpty()) return "";
        // Uma letra ou um número sozinho na imagem quase sempre é desenho
        if (letters.length() < 2 && !raw.matches("[-\"']*(?:I|A)[.!?\"']+")) return "";
        return words.clean(raw);
    }

    /** As letras lidas: a mais provável de cada passo, sem as repetidas nem os vazios. */
    static String decode(float[] probs, int steps, int classes, double[] score) {
        StringBuilder text = new StringBuilder();
        int last = 0, n = 0;
        double sum = 0;
        for (int t = 0; t < steps; t++) {
            int best = 0;
            float p = Float.NEGATIVE_INFINITY;
            for (int c = 0; c < classes; c++) {
                if (probs[t * classes + c] > p) {
                    p = probs[t * classes + c];
                    best = c;
                }
            }
            if (best > 0 && best != last) {
                if (best <= CHARS.length()) text.append(CHARS.charAt(best - 1));
                sum += p;
                n++;
            }
            last = best;
        }
        score[0] = n > 0 ? sum / n : 0;
        return text.toString();
    }
}
