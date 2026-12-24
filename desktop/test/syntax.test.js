// Um erro de digitação num arquivo da tela deixa o app abrindo em branco: confere todos antes.
import { test } from "node:test";
import { execFileSync } from "node:child_process";
import fs from "node:fs";
import path from "node:path";

const ROOT = path.join(import.meta.dirname, "..");

function files(dir) {
  return fs.readdirSync(path.join(ROOT, dir), { withFileTypes: true }).flatMap((e) => {
    const rel = path.join(dir, e.name);
    if (e.isDirectory()) return files(rel);
    return /\.(js|mjs|cjs)$/.test(e.name) ? [rel] : [];
  });
}

test("todos os arquivos do app são JavaScript válido (a janela não abre em branco)", () => {
  const all = [...files("main"), ...files("renderer"), ...files("shared"), "preload.cjs"];
  for (const f of all) execFileSync(process.execPath, ["--check", path.join(ROOT, f)], { stdio: "pipe" });
});
