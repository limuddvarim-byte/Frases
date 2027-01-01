// Teste da tela do app de computador: abre o app de verdade (Electron), usa como uma pessoa usaria
// e tira fotos das telas. No Linux sem tela, rode com xvfb-run.
//   SHOTS=pasta  → onde salvar as fotos (padrão: test/shots)
//   SCALE=2      → fotos em alta resolução
//   APP_BIN=...  → testar o app empacotado em vez do código
import { createRequire } from "node:module";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import assert from "node:assert/strict";
import { fileURLToPath } from "node:url";
import { DatabaseSync } from "node:sqlite";
import { FAKE_KEY, NO_VOICES_KEY } from "./fake-eleven.mjs";
import { FAKE_KEY as GPT_KEY } from "./fake-openai.mjs";
import { audioFileName, isAudioFile } from "../main/tts.js";

const require = createRequire(import.meta.url);
let pw;
try {
  pw = require("playwright");
} catch {
  pw = require("playwright-core");
}
const electronPath = require("electron");

const ROOT = path.join(path.dirname(fileURLToPath(import.meta.url)), "..");
const SHOTS = process.env.SHOTS || path.join(ROOT, "test", "shots");
const SCALE = process.env.SCALE || "1";
fs.mkdirSync(SHOTS, { recursive: true });

const userData = fs.mkdtempSync(path.join(os.tmpdir(), "rf-ui-"));
// Pastas dos áudios: a padrão (no lugar da pasta Música) e a "escolhida" na janela de escolher pasta
// Um Anki de mentira, com dois baralhos
const ANKI_DIR = path.join(userData, "Anki2");
fs.mkdirSync(path.join(ANKI_DIR, "Perfil"), { recursive: true });
{
  const db = new DatabaseSync(path.join(ANKI_DIR, "Perfil", "collection.anki2"));
  db.exec("CREATE TABLE decks (id integer primary key, name text); INSERT INTO decks VALUES (1, 'Default'), (2, 'Inglês' || char(31) || 'Verbos')");
  db.close();
}
const AUDIO_DEFAULT = path.join(userData, "Música", "Rascunho de Frases");
const AUDIO_PICKED = path.join(userData, "Meus áudios");
// APP_BIN: testar o app já empacotado (ex.: dist/linux-unpacked/rascunho-de-frases)
const app = await pw._electron.launch({
  // Sem isto o Playwright força o tema claro
  colorScheme: null,
  executablePath: process.env.APP_BIN || electronPath,
  args: [...(process.env.APP_BIN ? [] : [ROOT]), "--no-sandbox", `--force-device-scale-factor=${SCALE}`],
  // RF_TEST_PLATFORM: a tela se comporta como no Windows (mostra "Iniciar com o Windows"); não mexe no sistema
  env: { ...process.env, RF_USER_DATA: userData, RF_NO_UPDATES: "1", RF_FAKE_GPT: "1", RF_TEST_PLATFORM: "win32", RF_FAKE_TTS: "1", RF_NO_EXTERNAL: "1", RF_ANKI_DIR: ANKI_DIR, RF_AUDIO_DEFAULT: AUDIO_DEFAULT, RF_PICK_FOLDER: AUDIO_PICKED },
});
const page = await app.firstWindow();
const errors = [];
page.on("pageerror", (e) => errors.push(e.message));
page.on("console", (m) => m.type() === "error" && errors.push(m.text()));

// RF_THEME=amoled: as mesmas fotos no tema Preto AMOLED
if (process.env.RF_THEME) await page.evaluate((theme) => window.rf.setSettings({ theme }), process.env.RF_THEME);

let n = 0;
async function shot(name) {
  await page.waitForTimeout(700);
  const file = path.join(SHOTS, `${String(++n).padStart(2, "0")}_${name}.png`);
  await page.screenshot({ path: file });
  console.log("  foto:", path.basename(file));
}

async function step(name, fn) {
  process.stdout.write(`- ${name}\n`);
  await fn();
}

const clipboardText = () => app.evaluate(({ clipboard }) => clipboard.readText());
const clipboardHtml = () =>
  app.evaluate(async ({ clipboard }) => {
    for (const it of await clipboard.read()) if (it.types.includes("text/html")) return await (await it.getType("text/html")).text();
    return "";
  });
const state = () => page.evaluate(() => window.rf.state());
/** Espera um arquivo aparecer. */
const waitFile = async (f) => {
  for (let k = 0; k < 80 && !fs.existsSync(f); k++) await new Promise((r) => setTimeout(r, 100));
  assert.ok(fs.existsSync(f), f);
};
const opened = () => app.evaluate(() => globalThis.__rfOpened || []);
const text = (sel) => page.locator(sel).first().innerText();

/** Seleciona um trecho do editor (como arrastar o mouse por cima). */
async function selectInEditor(word) {
  await page.evaluate((w) => {
    const box = document.querySelector(".textbox");
    const walker = document.createTreeWalker(box, NodeFilter.SHOW_TEXT);
    let acc = "";
    const nodes = [];
    for (let t = walker.nextNode(); t; t = walker.nextNode()) {
      nodes.push([t, acc.length]);
      acc += t.data;
    }
    const start = acc.indexOf(w), end = start + w.length;
    const at = (pos) => {
      for (let i = nodes.length - 1; i >= 0; i--) if (pos >= nodes[i][1]) return [nodes[i][0], pos - nodes[i][1]];
      return [box, 0];
    };
    box.focus();
    const [a, ao] = at(start), [b, bo] = at(end);
    getSelection().setBaseAndExtent(a, ao, b, bo);
  }, word);
  await page.waitForTimeout(50);
}

async function resize(width, height) {
  await app.evaluate(({ BrowserWindow }, [w, h]) => {
    const win = BrowserWindow.getAllWindows()[0];
    win.unmaximize();
    win.setSize(w, h);
  }, [width, height]);
  await page.waitForTimeout(400);
}

try {
  await page.waitForSelector(".app:not(.booting)");
  await resize(1240, 860);

  await step("tela inicial vazia", async () => {
    assert.equal(await text(".num .val"), "0");
    assert.match(await text(".empty"), /Nenhuma frase/);
    await shot("inicio");
  });

  await step("escrever, formatar só uma palavra e salvar (sem IA)", async () => {
    await page.click(".ai-row .switch");
    assert.equal((await state()).settings.aiEnabled, false);
    await page.click(".textbox");
    await page.keyboard.type("I really mean it");
    await selectInEditor("really");
    await page.click('.fmt[aria-label^="Negrito"]');
    await page.click('.fmt[aria-label="Cor do texto"]');
    await page.click('.pop .sw[aria-label="Azul"]');
    // Depois de formatar a seleção, o que se digita no fim volta ao estilo padrão
    await page.keyboard.press("End");
    await page.keyboard.type(" now");
    await shot("editor_formatado");
    await page.keyboard.press("Control+Enter");
    await page.waitForSelector(".card");
    const st = await state();
    assert.equal(st.phrases.length, 1);
    const c = JSON.parse(st.phrases[0].content);
    assert.equal(c.t, "I really mean it now");
    assert.deepEqual(c.s.find((s) => s[0] === "b"), ["b", 2, 8]);
    assert.ok(c.s.some((s) => s[0] === "fg" && s[1] === 2 && s[2] === 8));
    assert.equal(await text(".num .val"), "1");
    assert.equal((await page.locator(".card strong, .card span[style*='font-weight']").count()) > 0, true);
  });

  await step("clicar na frase copia com o negrito para o ChatGPT (**palavra**)", async () => {
    await page.click(".card .text");
    await page.waitForSelector('.pill:has-text("negrito como")');
    assert.equal(await clipboardText(), "I **really** mean it now");
    await shot("frase_copiada");
  });

  await step("botão direito: um só Copiar; com formatação (Word, Docs) pelas configurações", async () => {
    await page.click(".card .text", { button: "right" });
    await page.waitForSelector(".menu");
    await shot("menu_da_frase");
    // "really" está em negrito: aparece o Meaning (explicação em inglês pelo ChatGPT)
    assert.deepEqual(await page.locator(".menu > button").allInnerTexts(), ["Copiar", "Meaning (em inglês)", "Informações", "Frase aprendida", "Apagar…"]);
    // Pedidos para a IA: revisar, e o significado do negrito (a frase tem "really" em negrito)
    assert.deepEqual(await page.locator(".menu .menu-label").allInnerTexts(), ["Revisar gramática e pontuação", "Significado do negrito"]);
    assert.deepEqual(await page.locator(".menu .menu-group").first().locator("button").allInnerTexts(), ["ChatGPT", "Claude", "Gemini"]);
    await page.keyboard.press("Escape");
    await page.waitForSelector(".menu", { state: "detached" });
    await page.evaluate(() => window.rf.setSettings({ copyMode: "rich" }));
    await page.waitForTimeout(200);
    await page.click(".card .text");
    await page.waitForSelector('.pill:has-text("com a formatação")');
    assert.equal(await clipboardText(), "I really mean it now");
    assert.match(await clipboardHtml(), /<strong>really<\/strong>/);
    await page.evaluate(() => window.rf.setSettings({ copyMode: "chat" }));
    await page.waitForTimeout(200);
  });

  await step("pedir à IA o significado do negrito (prompt em inglês, abre o Claude)", async () => {
    // Segurar o clique na frase também abre o menu
    const box = await page.locator(".card .text").first().boundingBox();
    await page.mouse.move(box.x + 30, box.y + box.height / 2);
    await page.mouse.down();
    await page.waitForSelector(".menu", { timeout: 2000 });
    await page.mouse.up();
    await page.waitForTimeout(150);
    assert.equal(await page.locator('.pill:has-text("Frase copiada")').count() > 1, false, "segurar não copia");
    await page.click('.menu-group:has-text("Significado do negrito") button:has-text("Claude")');
    await page.waitForSelector('.pill:has-text("Abrindo o Claude")');
    const prompt = await clipboardText();
    assert.match(prompt, /^I am learning English\. In the sentence below, I marked in bold the expression I want to understand: "really"\./);
    assert.match(prompt, /Sentence: "I \*\*really\*\* mean it now"/);
    assert.match(prompt, /If it is wrong or incomplete/);
    assert.match(prompt, /Reply only in English\.$/);
    const url = new URL((await opened()).at(-1));
    assert.equal(url.origin + url.pathname, "https://claude.ai/new");
    assert.equal(url.searchParams.get("q"), prompt);
    // Revisar com o Gemini: abre o site e o pedido fica copiado para colar
    await page.click(".card .text", { button: "right" });
    await page.click('.menu-group:has-text("Revisar") button:has-text("Gemini")');
    await page.waitForSelector('.pill:has-text("cole o pedido")');
    assert.match(await clipboardText(), /^Please proofread this English sentence\./);
    assert.equal((await opened()).at(-1), "https://gemini.google.com/app");
  });

  await step("mais frases, e uma marcada como aprendida", async () => {
    for (const t of ["You gotta be kidding me.", "Where were you last night?", "It's not what it looks like."]) {
      await page.click(".textbox");
      await page.keyboard.type(t);
      await page.keyboard.press("Control+Enter");
      await page.waitForTimeout(250);
    }
    assert.equal(await page.locator(".card").count(), 4);
    await page.locator(".card .del").nth(1).click();
    await page.waitForSelector(".option.learned");
    await shot("apagar_frase");
    await page.click(".option.learned");
    await page.waitForTimeout(700);
    assert.equal(await page.locator(".card:not(.exiting)").count(), 3);
    const vals = await page.locator(".num .val").allInnerTexts();
    assert.deepEqual(vals, ["4", "1", "25%"]);
    await shot("lista_e_contadores");
  });

  await step("revisão com o ChatGPT (OpenAI de teste)", async () => {
    await page.click('.icon-btn[aria-label^="Configurações"]');
    await page.click('.s-row:has-text("Chave da API da OpenAI")');
    // Chave da Anthropic (de versões antigas): não serve mais
    await page.fill('.dialog input[type="password"]', "sk-ant-teste");
    await page.click('.dialog .btn:has-text("Salvar")');
    await page.waitForSelector('.dialog .s-note.warn:has-text("chave da Anthropic")');
    await page.fill('.dialog input[type="password"]', "sk-errada");
    await page.click('.dialog .btn:has-text("Salvar")');
    await page.waitForSelector('.dialog .s-note.warn:has-text("não aceitou a chave")');
    await page.fill('.dialog input[type="password"]', ` ${GPT_KEY}\n`);
    await page.click('.dialog .btn:has-text("Salvar")');
    await page.waitForSelector(".dialog", { state: "detached" });
    await page.keyboard.press("Escape");
    await page.waitForTimeout(400);
    await page.click(".ai-row .switch");
    await page.click(".textbox");
    await page.keyboard.type("I dont know what your talking about.");
    await page.click(".save-row .btn.primary");
    await page.waitForSelector(".change");
    assert.equal(await page.locator(".change").count(), 2);
    await shot("revisao_ia");
    await page.locator(".change").nth(1).click();
    assert.match(await text(".review .btn.primary"), /Aceitar 1 e salvar/);
    await page.locator(".change").nth(1).click();
    await page.click('.review .btn.primary:has-text("Aceitar e salvar")');
    await page.waitForTimeout(500);
    const st = await state();
    assert.ok(st.phrases.some((p) => p.plain === "I don't know what you're talking about."));
  });

  await step("contadores: clicar esconde, a barra mostra de novo e a escolha fica guardada", async () => {
    await page.click(".stats");
    await page.waitForSelector(".stats-bar", { state: "visible" });
    assert.equal(await page.locator(".stats").isVisible(), false);
    assert.equal((await state()).settings.statsHidden, true);
    await shot("contadores_escondidos");
    await page.reload();
    await page.waitForSelector(".stats-bar", { state: "visible" });
    assert.equal(await page.locator(".stats").isVisible(), false);
    await page.click(".stats-bar");
    await page.waitForSelector(".stats", { state: "visible" });
    assert.equal(await page.locator(".stats-bar").isVisible(), false);
    assert.equal((await state()).settings.statsHidden, false);
  });
  await step("configurações: contadores e zerar a contagem de hoje", async () => {
    await page.click('.icon-btn[aria-label^="Configurações"]');
    await page.waitForSelector(".drawer");
    assert.match(await text('.s-row:has-text("Hoje")'), /5 frases · 1 aprendida/);
    await shot("configuracoes");
    await page.click('.s-row:has-text("Hoje") .btn:has-text("Zerar")');
    await page.click('.dialog .btn:has-text("Zerar")');
    await page.waitForTimeout(400);
    assert.match(await text('.s-row:has-text("Hoje")'), /0 frases · 0 aprendidas/);
    assert.match(await text('.s-row:has-text("Todos os tempos")'), /5 frases · 1 aprendida/);
    // Iniciar com o Windows: liga e fica guardado (o teste não mexe no sistema de verdade)
    const startRow = page.locator('.s-row:has-text("Iniciar com o Windows")');
    assert.match(await startRow.innerText(), /Abre minimizado quando você liga o computador, com o atalho Ctrl\+Alt\+F/);
    await startRow.scrollIntoViewIfNeeded();
    await shot("configuracoes_iniciar_com_windows");
    await startRow.locator(".switch").click();
    await page.waitForSelector('.pill:has-text("Vai abrir junto com o Windows")');
    assert.equal((await page.evaluate(() => window.rf.state())).settings.startAtLogin, true);
    await page.locator('.s-section h3:text-is("Sincronização")').scrollIntoViewIfNeeded();
    // O servidor do app já vem preenchido; "Usar o padrão" só aparece depois de trocar
    const url = page.locator('.s-section input[type="url"]');
    assert.equal(await url.inputValue(), "https://rascunho-sync.limuddvarim.workers.dev");
    assert.equal(await page.locator('.link-btn:has-text("Usar o padrão")').isVisible(), false);
    await url.fill("https://outro.workers.dev");
    assert.equal(await page.locator('.link-btn:has-text("Usar o padrão")').isVisible(), true);
    await page.click('.link-btn:has-text("Usar o padrão")');
    assert.equal(await url.inputValue(), "https://rascunho-sync.limuddvarim.workers.dev");
    await shot("configuracoes_sincronizacao");
    await page.keyboard.press("Escape");
    await page.waitForTimeout(500);
    assert.deepEqual(await page.locator(".num .val").allInnerTexts(), ["0", "0", "0%"]);
    // A lista continua igual
    assert.equal(await page.locator(".card:not(.exiting)").count(), 4);
  });

  await step("áudio das frases com o ElevenLabs (de teste): chave, voz da biblioteca, baixar e ouvir", async () => {
    assert.equal(await page.locator(".tts-btn").isVisible(), false, "sem o áudio ligado, nada de alto-falante");
    await page.click('.icon-btn[aria-label^="Configurações"]');
    const row = page.locator('.s-row:has-text("Ouvir as frases")');
    await row.scrollIntoViewIfNeeded();
    await row.locator(".switch").click();
    // Sem chave: pede a chave e confere antes de salvar
    await page.waitForSelector('.dialog:has-text("Chave da API do ElevenLabs")');
    await page.fill('.dialog input[type="password"]', "chave-errada");
    await page.click('.dialog .btn:has-text("Salvar")');
    await page.waitForSelector('.dialog .s-note.warn:has-text("recusou a chave")');
    // Chave certa, mas sem a permissão Voices: diz o que ativar no ElevenLabs
    await page.fill('.dialog input[type="password"]', `  ${NO_VOICES_KEY}\n`);
    await page.click('.dialog .btn:has-text("Salvar")');
    await page.waitForSelector('.dialog .s-note.warn:has-text("não tem a permissão Voices (leitura)")');
    await shot("chave_sem_permissao");
    // Colada com espaços e um caractere invisível: funciona igual
    await page.fill('.dialog input[type="password"]', ` \u200B${FAKE_KEY} `);
    await page.click('.dialog .btn:has-text("Salvar")');
    // Depois, escolher a voz
    await page.waitForSelector(".voice-dialog .voice");
    assert.deepEqual(await page.locator(".voice .t b").allInnerTexts(), ["Sarah", "George"]);
    assert.match(await text('.voice:has-text("George")'), /masculina · meia-idade · britânico/);
    await page.locator('.voice:has-text("Sarah") .icon-btn').click();
    await page.waitForSelector('.voice:has-text("Sarah") .icon-btn.on');
    await shot("vozes_elevenlabs");
    await page.click('.voice-dialog .segment button:has-text("Biblioteca")');
    await page.waitForSelector('.voice:has-text("Oliver")');
    await page.fill('.voice-dialog input[type="search"]', "calm");
    await page.waitForFunction(() => document.querySelectorAll(".voice").length === 1);
    await shot("vozes_biblioteca");
    await page.click('.voice:has-text("Maya")');
    await page.waitForSelector(".voice-dialog", { state: "detached" });
    let st = await state();
    assert.equal(st.settings.ttsVoiceId, "lib-maya-na-conta");
    assert.equal(st.settings.ttsVoiceName, "Maya - calm teacher");
    assert.equal(st.settings.ttsEnabled, true);
    assert.equal(st.tts.hasKey, true);
    assert.match(await text('.s-row:has(b:text-is("Voz"))'), /Maya - calm teacher/);
    await row.scrollIntoViewIfNeeded();
    await shot("configuracoes_audio");
    await page.keyboard.press("Escape");
    // O alto-falante aparece depois da contagem de frases e baixa o áudio de todas
    await page.waitForSelector(".tts-btn:not([hidden])");
    await shot("alto_falante");
    await page.click(".tts-btn");
    await page.waitForSelector('.pill:has-text("Áudio pronto em 4 frases")', { timeout: 8000 });
    await page.waitForSelector(".tts-btn.done");
    // Botão direito → Escutar áudio
    await page.click(".card .text", { button: "right" });
    assert.deepEqual(await page.locator(".menu > button").allInnerTexts(), ["Copiar", "Escutar áudio", "Informações", "Frase aprendida", "Apagar…"]);
    await page.click('.menu button:has-text("Escutar áudio")');
    await page.waitForSelector(".card.speaking");
    await shot("escutando_audio");
    await page.waitForSelector(".card.speaking", { state: "detached", timeout: 5000 });
    // Cada frase virou um mp3 com o texto no nome, na pasta padrão
    const plains = (await state()).phrases.filter((p) => p.status === 0).map((p) => p.plain);
    const names = plains.map((t) => audioFileName("lib-maya-na-conta", t)).sort();
    assert.equal(names.length, 4);
    assert.deepEqual(fs.readdirSync(AUDIO_DEFAULT).sort(), names);
    assert.ok(names.every(isAudioFile));
    // Trocar a pasta nas configurações: os áudios vão junto
    await page.click('.icon-btn[aria-label^="Configurações"]');
    const folderRow = page.locator('.s-row:has(b:text-is("Pasta dos áudios"))');
    await folderRow.scrollIntoViewIfNeeded();
    assert.equal(await folderRow.locator(".t span.path").innerText(), AUDIO_DEFAULT);
    assert.equal(await folderRow.locator('button:has-text("Usar a padrão")').isVisible(), false);
    await folderRow.locator('button:has-text("Trocar")').click();
    await page.waitForSelector('.pill:has-text("4 áudios foram para lá")');
    assert.equal(await folderRow.locator(".t span.path").innerText(), AUDIO_PICKED);
    assert.deepEqual(fs.readdirSync(AUDIO_PICKED).sort(), names);
    assert.deepEqual(fs.readdirSync(AUDIO_DEFAULT), []);
    assert.equal((await state()).tts.folderDefault, false);
    await shot("pasta_dos_audios");
    await folderRow.locator('button:has-text("Abrir a pasta")').click();
    await page.waitForTimeout(200);
    assert.ok((await opened()).includes(AUDIO_PICKED), "abre a pasta no Explorador");
    // Na pasta nova, os áudios continuam valendo (nada para baixar de novo)
    await page.keyboard.press("Escape");
    await page.waitForSelector(".tts-btn.done");
    await page.click(".tts-btn");
    await page.waitForSelector('.pill:has-text("Todas as frases já tinham áudio")');
    // Voltar para a pasta padrão
    await page.click('.icon-btn[aria-label^="Configurações"]');
    await folderRow.scrollIntoViewIfNeeded();
    await folderRow.locator('button:has-text("Usar a padrão")').click();
    await page.waitForSelector('.pill:has-text("4 áudios foram para lá")');
    assert.deepEqual(fs.readdirSync(AUDIO_DEFAULT).sort(), names);
    assert.equal((await state()).settings.ttsAudioDir, "");
    await page.keyboard.press("Escape");
    // Desligado nas configurações, o alto-falante some
    await page.evaluate(() => window.rf.setSettings({ ttsEnabled: false }));
    await page.click('.icon-btn[aria-label^="Configurações"]');
    await page.keyboard.press("Escape");
    await page.waitForSelector(".tts-btn", { state: "hidden" });
    await page.evaluate(() => window.rf.setSettings({ ttsEnabled: true }));
  });

  await step("Treino: as frases com áudio, tocar todas com repetição, esconder as frases, palavra falada e trocar a voz", async () => {
    const trainBtn = page.locator('.icon-btn[aria-label^="Treino"]');
    // O fone fica logo depois da câmera
    const order = await page.evaluate(() => [...document.querySelector("header .actions").children].map((b) => (b.getAttribute("aria-label") || "").split(/[ :]/)[0]));
    assert.ok(order.indexOf("Treino") === order.findIndex((l) => /^Ler/.test(l)) + 1, `ordem dos botões: ${order}`);
    await trainBtn.click();
    await page.waitForSelector(".train-dialog .train-card");
    const plains = (await state()).phrases.filter((p) => p.status === 0).sort((a, b) => b.created - a.created).map((p) => p.plain);
    // As mesmas frases da lista, na mesma ordem (a mais nova em cima), sem tradução nem explicação
    assert.deepEqual(await page.locator(".train-card .tc-text").allInnerTexts(), plains);
    assert.equal(await page.locator(".train-dialog .tr, .train-dialog .ctx, .train-dialog .meaning").count(), 0);
    await shot("treino");
    // Repetir a 2ª frase 3 vezes
    await page.locator(".train-card").nth(1).locator(".tc-rep").click();
    await page.waitForSelector(".rep-grid");
    assert.equal(await page.locator(".rep-grid button").count(), 10);
    await shot("treino_repeticoes");
    await page.click('.rep-grid button:text-is("3×")');
    await page.waitForSelector(".rep-grid", { state: "detached" });
    const second = (await state()).phrases.find((p) => p.plain === plains[1]);
    assert.deepEqual((await state()).settings.trainRepeats, { [second.id]: 3 });
    assert.equal(await page.locator(".train-card").nth(1).locator(".tc-rep").innerText(), "3×");
    // O play do meio: começa na de cima, contorno azul, e a 2ª toca 3 vezes
    await page.click(".train-play");
    await page.waitForSelector(".train-card:nth-child(1).playing");
    await page.waitForSelector(".train-card:nth-child(2).playing", { timeout: 6000 });
    await page.waitForFunction(() => document.querySelector(".train-card:nth-child(2) .tc-rep")?.innerText === "2/3", null, { timeout: 6000 });
    await shot("treino_tocando");
    assert.equal(await page.locator(".train-card.playing").count(), 1);
    await page.click(".train-play");
    await page.waitForSelector(".train-card.playing", { state: "detached" });
    // Esconder as frases: só os áudios
    await page.click('.train-dialog .icon-btn[aria-label^="Esconder as frases"]');
    await page.waitForSelector(".train-card .tc-hidden");
    assert.deepEqual(await page.locator(".train-card .tc-text").allInnerTexts(), plains.map((_, i) => `Áudio ${i + 1}`));
    assert.equal((await state()).settings.trainHideText, true);
    // O ▶ de uma frase toca só ela
    await page.locator(".train-card").nth(2).locator(".tc-play").click();
    await page.waitForSelector(".train-card:nth-child(3).playing");
    await shot("treino_so_audios");
    await page.waitForSelector(".train-card.playing", { state: "detached", timeout: 5000 });
    await page.click('.train-dialog .icon-btn[aria-label^="Mostrar as frases"]');
    await page.waitForSelector(".train-card .tc-hidden", { state: "detached" });
    await page.keyboard.press("Escape");
    await page.waitForSelector(".train-dialog", { state: "detached" });
    // Função de teste nas configurações: destacar a palavra falada
    await page.click('.icon-btn[aria-label^="Configurações"]');
    const hl = page.locator('.s-row:has-text("Destacar a palavra falada")');
    await hl.scrollIntoViewIfNeeded();
    await hl.locator(".switch").click();
    await page.waitForFunction(async () => (await window.rf.state()).settings.wordHighlight === true);
    await shot("configuracoes_palavra_falada");
    await page.keyboard.press("Escape");
    await page.keyboard.press(process.platform === "darwin" ? "Meta+t" : "Control+t");
    await page.waitForSelector(".train-dialog .train-card");
    await page.locator(".train-card").nth(0).locator(".tc-play").click();
    await page.waitForSelector(".train-card:nth-child(1) .w.on");
    await shot("treino_palavra_falada");
    await page.waitForSelector(".train-card.playing", { state: "detached", timeout: 5000 });
    assert.equal(await page.locator(".w.on").count(), 0);
    // Trocar a voz aqui mesmo: os áudios das frases do treino são gerados de novo (com o tempo de cada palavra)
    assert.match(await page.locator(".train-voice").innerText(), /Maya/);
    await page.click(".train-voice");
    await page.waitForSelector(".voice-dialog .voice");
    await page.click('.voice:has-text("George")');
    await page.waitForSelector(".voice-dialog", { state: "detached" });
    await page.waitForSelector('.pill:has-text("Voz trocada: 4 áudios novos")', { timeout: 8000 });
    assert.match(await page.locator(".train-voice").innerText(), /George/);
    assert.equal(await page.locator(".train-card").count(), 4);
    const timings = fs.readdirSync(path.join(userData, "timings"));
    assert.equal(timings.length, 4, "o tempo das palavras ficou guardado");
    await page.locator(".train-card").nth(0).locator(".tc-play").click();
    await page.waitForSelector(".train-card:nth-child(1) .w.on");
    await page.click(".train-play");
    await page.waitForSelector(".train-card.playing", { state: "detached" });
    // Volta para a voz de antes (as próximas etapas contam com ela) e desliga o teste
    await page.click(".train-voice");
    await page.waitForSelector(".voice-dialog .voice");
    await page.click('.voice-dialog .segment button:has-text("Biblioteca")');
    await page.waitForSelector('.voice:has-text("Oliver")');
    await page.fill('.voice-dialog input[type="search"]', "calm");
    await page.waitForFunction(() => document.querySelectorAll(".voice").length === 1);
    await page.click('.voice:has-text("Maya")');
    await page.waitForSelector(".voice-dialog", { state: "detached" });
    // Os áudios com a Maya já existiam: nada para gerar
    await page.waitForSelector('.pill:has-text("as frases já tinham áudio com esta voz")', { timeout: 8000 });
    assert.match(await page.locator(".train-voice").innerText(), /Maya/);
    await page.keyboard.press("Escape");
    await page.waitForSelector(".train-dialog", { state: "detached" });
    await page.evaluate(() => window.rf.setSettings({ wordHighlight: false }));
  });

  await step("ChatGPT: traduzir as frases, meaning do negrito e consumo de tokens", async () => {
    assert.equal(await page.locator(".tr-btn").isVisible(), false, "sem a tradução ligada, nada de botão Traduzir");
    // Espera as configurações de antes terminarem de fechar (no GitHub a animação demora mais)
    await page.waitForSelector(".drawer", { state: "detached" });
    await page.click('.icon-btn[aria-label^="Configurações"]');
    await page.click('.s-row:has(b:text-is("Auxílio de aprendizado"))');
    const row = page.locator('.s-row:has(b:text-is("Tradução linha a linha"))');
    await row.scrollIntoViewIfNeeded();
    await row.locator(".switch").click();
    await page.waitForSelector('.pill:has-text("Tradução linha a linha ligada")');
    assert.equal((await state()).settings.translateEnabled, true);
    // Nível de inglês: começa no A1 (iniciante)
    const level = page.locator('.field:has(label:text-is("Nível de inglês"))');
    assert.equal(await level.locator('[aria-checked="true"]').innerText(), "A1");
    assert.match(await level.locator(".level-hint").innerText(), /cada palavra explicada/);
    await shot("configuracoes_chatgpt");
    await level.locator('button:text-is("B2")').click();
    await page.waitForFunction(() => document.querySelector(".level-hint").textContent.includes("phrasal verbs"));
    assert.equal((await state()).settings.level, "B2");
    await page.keyboard.press("Escape");
    await page.waitForSelector(".drawer-body.learn", { state: "hidden" });
    await page.keyboard.press("Escape");
    // O botão Traduzir fica entre a contagem de frases e o alto-falante
    await page.waitForSelector(".tr-btn:not([hidden])");
    const order = await page.evaluate(() => [...document.querySelector(".list-head").children].filter((e) => !e.hidden).map((e) => e.className.split(" ").find((c) => ["list-count", "tr-btn", "tts-btn"].includes(c))).filter(Boolean));
    assert.deepEqual(order, ["list-count", "tr-btn", "tts-btn"]);
    await page.click(".tr-btn");
    await page.waitForSelector('.pill:has-text("4 frases traduzidas")', { timeout: 8000 });
    await page.waitForSelector(".tr-btn.done");
    // Todas traduzidas: o botão pergunta se é para traduzir todas de novo (Cancelar não gasta nada)
    const before = (await state()).settings.gptUsage.calls;
    await page.click(".tr-btn");
    await page.waitForSelector('.dialog h3:text-is("Refazer a tradução linha a linha de todas?")');
    await page.click('.dialog .btn:has-text("Cancelar")');
    await page.waitForSelector(".dialog", { state: "detached" });
    assert.equal((await state()).settings.gptUsage.calls, before);
    const card = page.locator('.card:has-text("talking about")');
    // Blocos pela estrutura da frase, cada um com o seu sentido em português
    assert.deepEqual(await card.locator(".ge").allInnerTexts(), ["I don't know", "what", "you're talking about."]);
    assert.deepEqual(await card.locator(".gp").allInnerTexts(), ["Não sei", "do que", "você está falando."]);
    // O português dos blocos já é a frase natural, na mesma ordem: ela não se repete embaixo
    assert.equal(await card.locator(".gl-whole").count(), 0);
    // Mouse em cima de um bloco: ele fica destacado
    await card.locator(".g").nth(1).hover();
    assert.equal(await card.locator(".g.hl").count(), 1);
    assert.equal(await card.locator(".g").nth(1).evaluate((e) => e.classList.contains("hl")), true);
    // Como entender as partes difíceis: cinza-claro e itálico, embaixo da tradução
    const notes = card.locator(".notes");
    assert.equal(await notes.isVisible(), true);
    assert.equal(await notes.locator(".nt-title").innerText(), "COMO ENTENDER");
    assert.deepEqual(await notes.locator(".nt-w").allInnerTexts(), ["don't", "talking about"]);
    assert.match(await notes.locator(".nt-item").first().innerText(), /^don't: “do” \+ “not”; o “do” só ajuda a negar e não se traduz\.$/);
    assert.equal(await notes.evaluate((e) => getComputedStyle(e).fontStyle), "italic");
    if (!process.env.RF_THEME) assert.equal(await notes.evaluate((e) => getComputedStyle(e).color), "rgb(138, 144, 156)");
    const [whole, nbox] = await Promise.all([card.locator(".text").boundingBox(), notes.boundingBox()]);
    assert.ok(nbox.y >= whole.y + whole.height - 1, "como entender embaixo da tradução");
    // Cores: sem expressão, tudo no azul do app
    const colorOf = (loc) => loc.evaluate((el) => getComputedStyle(el).color);
    assert.equal(await card.locator(".gx").count(), 0);
    if (!process.env.RF_THEME) assert.equal(await colorOf(card.locator(".gp").first()), "rgb(37, 87, 214)", "no azul do app");
    // A tradução de cada parte fica logo abaixo do inglês, alinhada à esquerda com ele
    const [en, pt] = await Promise.all([card.locator(".g").nth(1).locator(".ge").boundingBox(), card.locator(".g").nth(1).locator(".gp").boundingBox()]);
    assert.ok(Math.abs(en.x - pt.x) < 1 && pt.y > en.y, "português embaixo do inglês");
    // Uma frase nova com uma expressão em negrito
    await page.click(".textbox");
    await page.keyboard.type("I gotta take off now, see ya!");
    await selectInEditor("take off");
    await page.keyboard.press("Control+b");
    await page.keyboard.press("Control+Enter");
    await page.waitForFunction(() => document.querySelectorAll(".card:not(.exiting)").length === 5, null, { timeout: 8000 });
    await page.waitForSelector(".tr-btn:not(.done)");
    await page.click(".tr-btn");
    await page.waitForSelector('.pill:has-text("Frase traduzida")', { timeout: 8000 });
    const fresh = page.locator('.card:has-text("take off")');
    assert.equal(await fresh.locator(".gx .gp").first().innerText(), "ir embora");
    // A expressão em laranja; o resto no azul do app
    if (!process.env.RF_THEME) assert.equal(await colorOf(fresh.locator(".gx .gp").first()), "rgb(194, 65, 12)", "expressão em laranja");
    if (!process.env.RF_THEME) assert.equal(await colorOf(fresh.locator(".g:not(.gx) .gp").first()), "rgb(37, 87, 214)");
    assert.deepEqual(await fresh.locator(".notes .nt-w").allInnerTexts(), ["gotta", "take off"]);
    // Botão direito → Meaning: explicação em inglês, em itálico, embaixo da frase
    await fresh.locator(".text").click({ button: "right" });
    const items = await page.locator(".menu > button").allInnerTexts();
    assert.ok(items.includes("Refazer a tradução linha a linha") && items.includes("Tirar a tradução linha a linha") && items.includes("Meaning (em inglês)"));
    await page.click('.menu button:has-text("Meaning (em inglês)")');
    await fresh.locator(".meaning:not([hidden])").waitFor();
    assert.match(await fresh.locator(".meaning").innerText(), /^take off: To leave a place, often quickly\..*Example: “It's late, so I'm going to take off\.”/s);
    assert.equal(await fresh.locator(".meaning").evaluate((e) => getComputedStyle(e).fontStyle), "italic");
    await fresh.scrollIntoViewIfNeeded();
    await shot("traducao_e_meaning");
    // Refazer numa frase já traduzida: o ChatGPT recebe a tradução anterior e manda outra tradução possível
    await fresh.locator(".text").click({ button: "right" });
    await page.click('.menu button:has-text("Refazer a tradução linha a linha")');
    await page.waitForSelector('.pill:has-text("Outra tradução linha a linha: o ChatGPT tentou outro sentido")', { timeout: 8000 });
    assert.equal(await fresh.locator(".gx .gp").first().innerText(), "dar o fora");
    // Consumo: tokens usados e quanto ainda dá para usar com o saldo informado
    await page.waitForSelector(".drawer", { state: "detached" });
    await page.click('.icon-btn[aria-label^="Configurações"]');
    const used = page.locator('.s-row:has(b:text-is("Tokens usados"))');
    await used.scrollIntoViewIfNeeded();
    assert.match(await used.innerText(), /de entrada · .* de saída\) · US\$ 0,0\d+ gastos · 6 frases traduzidas/);
    await page.fill('input[aria-label="Saldo da conta em dólares"]', "5");
    await page.click('.s-section:has-text("Consumo do ChatGPT") .btn:has-text("Salvar")');
    await page.waitForSelector('.pill:has-text("Saldo de US$ 5,00 salvo")');
    assert.match(await text('.s-row:has(b:text-is("Dá para usar"))'), /US\$ 5,00 de US\$ 5,00 · ≈ .* tokens · ≈ .* frases traduzidas/);
    await shot("consumo_chatgpt");
    await page.keyboard.press("Escape");
    const st = await state();
    assert.ok(st.settings.gptUsage.calls >= 4, "revisões, traduções e meaning contados");
    assert.equal(st.phrases.find((p) => p.plain.startsWith("I gotta")).mn[0].w, "take off");
    // Tirar o meaning
    await fresh.locator(".text").click({ button: "right" });
    await page.click('.menu button:has-text("Tirar o meaning")');
    await fresh.locator(".meaning").waitFor({ state: "hidden" });
    // Mais duas frases: "Does" não tem tradução e entra no "como entender"; uma frase fácil não tem
    // nada a explicar
    for (const phrase of ["She has a red car.", "Does she know you?"]) {
      await page.click(".textbox");
      await page.keyboard.type(phrase);
      await page.keyboard.press("Control+Enter");
      await page.locator(`.card:has-text("${phrase}")`).waitFor();
    }
    await page.waitForSelector(".tr-btn:not(.done)");
    await page.click(".tr-btn");
    await page.waitForSelector('.pill:has-text("2 frases traduzidas")', { timeout: 8000 });
    // Traduzida, cada parte fica num bloco: a frase é achada pelo inglês de uma parte
    const byWord = (word) => page.locator(".card").filter({ has: page.locator(".ge", { hasText: new RegExp(`^${word}$`) }) });
    const car = byWord("a red car.");
    await car.locator(".gp").first().waitFor();
    assert.deepEqual(await car.locator(".gp").allInnerTexts(), ["Ela tem", "um carro vermelho."]);
    assert.equal(await car.locator(".gl-whole").count(), 0, "os blocos juntos já são a frase natural: não se repete");
    assert.equal(await car.locator(".notes").isVisible(), false, "frase fácil: nada a explicar");
    const q = byWord("Does she know");
    assert.deepEqual(await q.locator(".gp").allInnerTexts(), ["Ela conhece", "você?"]);
    assert.equal(await q.locator(".gl-whole").count(), 0);
    assert.deepEqual(await q.locator(".notes .nt-w").allInnerTexts(), ["Does"]);
    await q.scrollIntoViewIfNeeded();
    await shot("traducao_por_partes");
    // Tradução desligada: some o botão e a tradução embaixo das frases
    await page.evaluate(() => window.rf.setSettings({ translateEnabled: false }));
    await page.waitForSelector(".drawer", { state: "detached" });
    await page.click('.icon-btn[aria-label^="Configurações"]');
    await page.keyboard.press("Escape");
    await page.waitForSelector(".tr-btn", { state: "hidden" });
    assert.equal(await page.locator(".card .g").count(), 0);
  });

  await step("Identificador de expressões e Selecionador de contexto", async () => {
    // Ligar o Identificador também liga a tradução linha a linha
    await page.waitForSelector(".drawer", { state: "detached" });
    await page.click('.icon-btn[aria-label^="Configurações"]');
    await page.click('.s-row:has(b:text-is("Auxílio de aprendizado"))');
    const exprRow = page.locator('.s-row:has(b:text-is("Identificador de expressões"))');
    await exprRow.scrollIntoViewIfNeeded();
    await exprRow.locator(".switch").click();
    await page.waitForSelector('.pill:has-text("Identificador de expressões ligado")');
    let st = await state();
    assert.equal(st.settings.exprEnabled, true);
    assert.equal(st.settings.translateEnabled, true);
    assert.equal(await page.locator('.s-row:has(b:text-is("Tradução linha a linha")) input').isChecked(), true);
    assert.equal(await page.locator('.field:has(label:text-is("Explicações do Identificador em"))').count(), 0, "o Identificador não tem idioma");
    await page.keyboard.press("Escape");
    await page.waitForSelector(".drawer-body.learn", { state: "hidden" });
    await page.keyboard.press("Escape");
    await page.waitForSelector(".drawer", { state: "detached" });
    // As expressões (as partes em laranja) ficam sublinhadas em cima e embaixo; o resto não. Nada
    // vai para o ChatGPT
    const fresh = page.locator('.card:has-text("take off")');
    await fresh.locator(".text.expr").waitFor();
    const deco = (loc) => loc.evaluate((e) => getComputedStyle(e).textDecorationLine);
    for (const loc of [fresh.locator(".gx .ge").first(), fresh.locator(".gx .gp").first(), fresh.locator(".gx .ge").last(), fresh.locator(".gx .gp").last()]) {
      assert.equal(await deco(loc), "underline");
    }
    assert.deepEqual(await fresh.locator(".gx .ge").allInnerTexts(), ["take off", "see ya!"]);
    assert.equal(await deco(fresh.locator(".g:not(.gx) .ge").first()), "none");
    assert.equal(await deco(fresh.locator(".g:not(.gx) .gp").first()), "none");
    assert.equal((await state()).settings.gptUsage.calls, st.settings.gptUsage.calls, "o Identificador não gasta tokens");
    await fresh.scrollIntoViewIfNeeded();
    await shot("identificador_de_expressoes");

    // Selecionador de contexto: ligar desliga o Identificador
    await page.waitForSelector(".drawer", { state: "detached" });
    await page.click('.icon-btn[aria-label^="Configurações"]');
    await page.click('.s-row:has(b:text-is("Auxílio de aprendizado"))');
    const ctxRow = page.locator('.s-row:has(b:text-is("Selecionador de contexto"))');
    await ctxRow.scrollIntoViewIfNeeded();
    await ctxRow.locator(".switch").click();
    await page.waitForSelector('.pill:has-text("o Identificador de expressões foi desligado")');
    assert.equal(await exprRow.locator("input").isChecked(), false);
    st = await state();
    assert.equal(st.settings.ctxEnabled, true);
    assert.equal(st.settings.exprEnabled, false);
    await shot("configuracoes_identificador_e_selecionador");
    await page.keyboard.press("Escape");
    await page.waitForSelector(".drawer-body.learn", { state: "hidden" });
    await page.keyboard.press("Escape");
    await page.waitForSelector(".drawer", { state: "detached" });
    // Sem o Identificador, nada sublinhado
    await fresh.locator(".text.expr").waitFor({ state: "detached" });
    assert.equal(await deco(fresh.locator(".gx .gp").first()), "none");
    assert.equal(await page.evaluate(() => document.body.classList.contains("ctx-on")), true);

    // Arrastar o mouse sobre "take off": aparece "Entender significado"
    const en = await fresh.locator(".gx .ge").first().boundingBox();
    await page.mouse.move(en.x + 1, en.y + en.height / 2);
    await page.mouse.down();
    await page.mouse.move(en.x + en.width / 2, en.y + en.height / 2, { steps: 4 });
    await page.mouse.move(en.x + en.width - 1, en.y + en.height / 2, { steps: 4 });
    await page.mouse.up();
    assert.equal((await page.evaluate(() => getSelection().toString())).trim(), "take off");
    await page.waitForSelector(".ctx-btn");
    assert.equal(await page.locator('.pill:has-text("Copiada")').count(), 0, "selecionar não copia a frase");
    assert.deepEqual(await page.locator(".ctx-btn").allInnerTexts(), ["Entender significado", "Explicação com gramática"]);
    await shot("selecao_com_gramatica");
    await page.locator(".ctx-btn").first().click();
    const pop = page.locator(".dialog.ctx-dialog");
    await pop.locator(".ctx-d").waitFor({ timeout: 8000 });
    assert.equal(await pop.locator(".ctx-sel").innerText(), "“take off”");
    // Em português: a tradução e a explicação; a parte marcada já é a estrutura inteira
    assert.equal(await pop.locator(".ctx-tr").innerText(), "Tradução: ir embora");
    assert.equal(await pop.locator(".ctx-f").count(), 0);
    assert.deepEqual(await pop.locator(".ctx-body > *").evaluateAll((els) => els.map((e) => e.className)), ["ctx-tr", "ctx-d", "ctx-ex"]);
    assert.doesNotMatch(await pop.locator(".ctx-body").innerText(), /null|undefined/);
    assert.match(await pop.locator(".ctx-d").innerText(), /^“Take off” é um phrasal verb: aqui quer dizer ir embora/);
    assert.equal(await pop.locator(".ctx-tr").evaluate((e) => getComputedStyle(e).fontStyle), "italic");
    assert.equal(await pop.locator(".ctx-ex").innerText(), "Example: “We took off right after lunch.”");
    assert.equal(await pop.locator(".ctx-d").evaluate((e) => getComputedStyle(e).fontStyle), "italic");
    if (!process.env.RF_THEME) assert.equal(await pop.locator(".ctx-d").evaluate((e) => getComputedStyle(e).color), "rgb(138, 144, 156)");
    const box = await pop.boundingBox();
    assert.ok(Math.abs(box.width - box.height) < 2, "pop-up quadrado");
    await shot("entender_significado");
    await pop.locator('.btn:has-text("Fechar")').click();
    await page.waitForSelector(".dialog", { state: "detached" });

    // Explicação com gramática, no mesmo menu
    await fresh.locator(".ge").nth(1).evaluate((ge) => getSelection().selectAllChildren(ge));
    await fresh.locator(".ge").nth(1).click({ button: "right" });
    await page.click('.menu button:has-text("Explicação com gramática")');
    await pop.locator(".ctx-g").waitFor({ timeout: 8000 });
    assert.equal(await pop.locator("h3").innerText(), "Explicação com gramática");
    assert.equal(await pop.locator(".ctx-g").innerText(), "Grammar: phrasal verb");
    assert.equal(await pop.locator(".ctx-u").innerText(), "How it is built: verb + particle");
    await shot("explicacao_com_gramatica");
    await pop.locator('.btn:has-text("Fechar")').click();
    await page.waitForSelector(".dialog", { state: "detached" });
    await page.evaluate(() => getSelection().removeAllRanges());

    // Em inglês, e só um pedaço da palavra: botão direito na seleção → Entender significado
    await page.waitForSelector(".drawer", { state: "detached" });
    await page.click('.icon-btn[aria-label^="Configurações"]');
    await page.click('.s-row:has(b:text-is("Auxílio de aprendizado"))');
    const ctxLang = page.locator('.field:has(label:text-is("Explicações do Selecionador em"))');
    await ctxLang.scrollIntoViewIfNeeded();
    await ctxLang.locator('button:text-is("Inglês")').click();
    await page.waitForFunction(() => document.querySelector('.field button[aria-checked="true"]') !== null);
    assert.equal((await state()).settings.ctxLang, "en");
    await page.keyboard.press("Escape");
    await page.waitForSelector(".drawer-body.learn", { state: "hidden" });
    await page.keyboard.press("Escape");
    await page.waitForSelector(".drawer", { state: "detached" });
    await fresh.locator(".ge").nth(0).evaluate((ge) => {
      const t = document.createTreeWalker(ge, NodeFilter.SHOW_TEXT).nextNode(); // "I gotta"
      const r = document.createRange();
      r.setStart(t, 2);
      r.setEnd(t, 6); // "gott"
      getSelection().removeAllRanges();
      getSelection().addRange(r);
    });
    await fresh.locator(".ge").nth(0).click({ button: "right" });
    const first = await page.locator(".menu > button").first().innerText();
    assert.equal(first, "Entender significado");
    await page.locator(".menu > button").first().click();
    await pop.locator(".ctx-d").waitFor({ timeout: 8000 });
    assert.equal(await pop.locator(".ctx-sel").innerText(), "“gott”");
    // Só um pedaço: a estrutura inteira vem primeiro. Em inglês, sem tradução e tudo em inglês
    assert.equal(await pop.locator(".ctx-f").innerText(), "Complete structure: “gotta”");
    assert.equal(await pop.locator(".ctx-tr").count(), 0);
    assert.deepEqual(await pop.locator(".ctx-body > *").evaluateAll((els) => els.map((e) => e.className)), ["ctx-f", "ctx-d", "ctx-ex"]);
    assert.doesNotMatch(await pop.locator(".ctx-body").innerText(), /null|undefined/);
    assert.match(await pop.locator(".ctx-d").innerText(), /^“Gott” is the start of “gotta”, the spoken form of “got to”/);
    assert.equal(await pop.locator(".ctx-ex").innerText(), "Example: “I gotta go now.”");
    await shot("entender_significado_em_ingles");
    await page.keyboard.press("Escape");
    await page.waitForSelector(".dialog", { state: "detached" });

    // Desligar: o texto volta a ser só para clicar e copiar
    await page.evaluate(() => getSelection().removeAllRanges());
    await page.click('.icon-btn[aria-label^="Configurações"]');
    await page.click('.s-row:has(b:text-is("Auxílio de aprendizado"))');
    await ctxRow.scrollIntoViewIfNeeded();
    await ctxRow.locator(".switch").click();
    await page.waitForSelector('.pill:has-text("Selecionador de contexto desligado")');
    await page.keyboard.press("Escape");
    await page.waitForSelector(".drawer-body.learn", { state: "hidden" });
    await page.keyboard.press("Escape");
    await page.waitForSelector(".drawer", { state: "detached" });
    assert.equal(await page.evaluate(() => document.body.classList.contains("ctx-on")), false);
    await page.evaluate(() => window.rf.setSettings({ translateEnabled: false }));
  });

  await step("Anki: gera os áudios que faltam e abre o pacote com as frases traduzidas", async () => {
    const before = await state();
    const active = before.phrases.filter((p) => p.status === 0);
    const ready = active.filter((p) => p.tr);
    assert.ok(ready.length > 1);
    const btn = page.locator(".anki-btn");
    assert.ok(await btn.locator("img").evaluate((e) => e.complete && e.naturalWidth > 0), "o ícone do Anki carregou");
    // Um áudio apagado da pasta: é gerado de novo antes do envio
    const gone = path.join(AUDIO_DEFAULT, audioFileName(before.settings.ttsVoiceId, ready[0].plain));
    fs.rmSync(gone, { force: true });
    await btn.click();
    const dlg = page.locator(".dialog");
    assert.match(await dlg.innerText(), /vão virar cards[\s\S]*gerado/);
    // O baralho: os que já existem no Anki, para escolher, ou um nome novo
    await dlg.locator('.deck-item:has-text("Inglês › Verbos")').waitFor();
    assert.equal(await dlg.locator(".deck-name").inputValue(), "Rascunho de Frases");
    await dlg.locator('.deck-item:has-text("Inglês › Verbos")').click();
    assert.equal(await dlg.locator(".deck-name").inputValue(), "Inglês::Verbos");
    await shot("enviar_ao_anki");
    await dlg.locator('button:text-is("Enviar")').click();
    await page.waitForSelector(`.pill:has-text("${ready.length} cards no Anki, em “Inglês::Verbos”")`, { timeout: 8000 });
    assert.ok(fs.existsSync(gone));
    const file = (await opened()).filter((f) => f.endsWith(".apkg")).at(-1);
    const bytes = fs.readFileSync(file);
    assert.equal(bytes.toString("latin1", 0, 2), "PK");
    assert.equal(Object.keys((await state()).settings.ankiSent).length, ready.length);
    if (process.env.ANKI_OUT) fs.copyFileSync(file, process.env.ANKI_OUT);
    assert.deepEqual((await state()).settings.ankiDecks, ["Inglês::Verbos"]);
    // Uma frase só, pelo menu: o baralho de antes já vem escolhido
    await page.locator(".card").first().click({ button: "right" });
    await page.click('.menu button:has-text("Enviar ao Anki")');
    assert.equal(await dlg.locator(".deck-name").inputValue(), "Inglês::Verbos");
    await dlg.locator(".deck-name").press("Enter");
    await page.waitForSelector('.pill:has-text("1 card no Anki")');
  });

  await step("Gerador de exemplos de uso: configurações, botão ao lado da contagem e só os exemplos", async () => {
    const btn = page.locator(".list-head .ex-btn");
    assert.equal(await btn.isVisible(), false, "desligado: sem botão");
    const openSettingsAt = async (row) => {
      await page.waitForSelector(".drawer", { state: "detached" });
      await page.click('.icon-btn[aria-label^="Configurações"]');
      await page.click('.s-row:has(b:text-is("Auxílio de aprendizado"))');
      await row.scrollIntoViewIfNeeded();
    };
    const closeSettings = async () => {
      await page.keyboard.press("Escape");
    await page.waitForSelector(".drawer-body.learn", { state: "hidden" });
    await page.keyboard.press("Escape");
      await page.waitForSelector(".drawer", { state: "detached" });
    };
    const exRow = page.locator('.s-row:has(b:text-is("Gerador de exemplos de uso"))');
    const markField = page.locator('.field:has(label:text-is("Destaque da expressão nos exemplos"))');
    const colorField = page.locator('.field:has(label:text-is("Cor dos exemplos"))');
    await openSettingsAt(exRow);
    assert.equal(await markField.evaluate((e) => e.classList.contains("disabled")), true);
    await exRow.locator(".switch").click();
    await page.waitForSelector('.pill:has-text("Gerador de exemplos de uso ligado")');
    assert.equal((await state()).settings.examplesEnabled, true);
    assert.equal(await markField.evaluate((e) => e.classList.contains("disabled")), false);
    // Negrito e verde: a prévia muda junto
    await markField.locator('button:text-is("Negrito")').click();
    await colorField.locator('.ex-swatch[aria-label="Verde"]').click();
    let st = await state();
    assert.equal(st.settings.examplesMark, "b");
    assert.equal(st.settings.examplesColor, "green");
    assert.equal(await colorField.locator(".ex-preview .ex-m.b").innerText(), "pick");
    assert.equal(await colorField.locator(".ex-swatch-name").innerText(), "Verde");
    await colorField.scrollIntoViewIfNeeded();
    await shot("configuracoes_gerador_de_exemplos");
    await closeSettings();

    // O botão fica entre a contagem (e os ícones) e a busca
    await btn.waitFor();
    assert.equal(await btn.innerText(), "", "só o ícone: o nome aparece ao passar o mouse");
    assert.equal(await btn.getAttribute("title"), "Gerador de exemplos de uso");
    const order = await page.locator(".list-head > *").evaluateAll((els) => els.filter((e) => !e.hidden).map((e) => e.className || e.tagName));
    const at = (c) => order.findIndex((x) => String(x).includes(c));
    assert.ok(at("list-count") < at("ex-btn") && at("ex-btn") + 1 === at("anki-btn") && at("anki-btn") < at("search-wrap"), order.join(", "));
    await btn.click();
    const dlg = page.locator(".ex-dialog");
    await dlg.waitFor();
    const term = dlg.locator('input[aria-label="Palavra, expressão ou phrasal verb"]');
    const def = dlg.locator("textarea");
    assert.equal(await dlg.locator(".ex-num").innerText(), "5");
    assert.equal(await dlg.locator(".ex-hint").innerText(), "exemplos para cada significado");
    await term.fill("back away");
    await def.fill("to move backwards away from something because you are afraid");
    assert.equal(await dlg.locator(".ex-hint").innerText(), "exemplos com essa definição");
    await shot("gerador_de_exemplos");
    await dlg.locator(".ex-go").click();
    await dlg.locator(".ex-item").first().waitFor();
    // Só os exemplos: numerados, em itálico, na cor escolhida, com a expressão em negrito
    assert.equal(await dlg.locator(".ex-form").isVisible(), false);
    assert.equal(await dlg.locator(".ex-sense").count(), 0, "com definição não há título de significado");
    const items = await dlg.locator(".ex-item").evaluateAll((els) => els.map((e) => e.textContent));
    assert.equal(items.length, 5);
    assert.equal(items[0], "1 - The dog barked, so I backed away.");
    assert.match(items[4], /^5 - As the flames spread/);
    const look = await dlg.locator(".ex-t").first().evaluate((e) => [getComputedStyle(e).fontStyle, getComputedStyle(e).color]);
    if (!process.env.RF_THEME) assert.deepEqual(look, ["italic", "rgb(21, 128, 61)"]);
    const mark = dlg.locator(".ex-m").first();
    assert.equal(await mark.innerText(), "backed away");
    assert.equal(await mark.evaluate((e) => getComputedStyle(e).fontWeight), "700");
    await shot("exemplos_com_definicao");
    // Clicar copia o exemplo, sem as marcas
    await dlg.locator(".ex-item").nth(1).click();
    await page.waitForSelector('.pill:has-text("Exemplo copiado")');
    assert.equal(await clipboardText(), "He backed away from the snake.");
    // O ícone de tradução: a tradução linha a linha embaixo do exemplo, sem copiar
    await app.evaluate(({ clipboard }) => clipboard.writeText("nada"));
    const used = (await state()).settings.gptUsage.calls;
    const ex1 = dlg.locator(".ex-item").first();
    const tr1 = ex1.locator(".ex-tr");
    assert.equal(await tr1.getAttribute("aria-label"), "Tradução linha a linha");
    await tr1.click();
    await ex1.locator(".ex-gloss:not([hidden]) .g").first().waitFor();
    assert.equal(await clipboardText(), "nada", "o ícone não copia o exemplo");
    assert.equal(await ex1.locator(".ex-t").isVisible(), false, "o exemplo fica nos blocos, com a tradução embaixo");
    const blocks = await ex1.locator(".ex-gloss .g").evaluateAll((gs) => gs.map((g) => [g.querySelector(".ge").textContent, g.querySelector(".gp").textContent, g.classList.contains("gx")]));
    assert.deepEqual(blocks, [
      ["The dog barked,", "O cachorro latiu,", false],
      ["so I", "então eu", false],
      ["backed away.", "me afastei.", true],
    ]);
    assert.equal(await ex1.locator(".gl-whole").count(), 0, "uma tradução só: sem repetir a frase inteira");
    assert.equal(await ex1.locator(".ex-gloss .gx .ex-m.b").innerText(), "backed away", "a expressão continua destacada");
    if (!process.env.RF_THEME) assert.equal(await ex1.locator(".ex-gloss .ge").first().evaluate((e) => [getComputedStyle(e).fontStyle, getComputedStyle(e).color].join()), "italic,rgb(21, 128, 61)");
    assert.match(await ex1.locator(".ex-notes").innerText(), /COMO ENTENDER\s+backed away: “back” \(para trás\)/i);
    // Cada bloco em cima do seu português: o português começa na mesma coluna do inglês
    const cols = await ex1.locator(".ex-gloss .g").evaluateAll((gs) => gs.map((g) => Math.round(g.querySelector(".ge").getBoundingClientRect().left - g.querySelector(".gp").getBoundingClientRect().left)));
    assert.deepEqual(cols, [0, 0, 0]);
    assert.equal(await tr1.getAttribute("aria-pressed"), "true");
    assert.equal((await state()).settings.gptUsage.calls, used + 2, "a tradução e a conferência");
    await dlg.locator(".ex-item").nth(1).locator(".ex-tr").click();
    await dlg.locator(".ex-item").nth(1).locator(".ex-gloss:not([hidden])").waitFor();
    await shot("exemplo_traduzido");
    // O ▶ gera o áudio e toca; o Anki leva o exemplo com o áudio, mesmo sem ter tocado
    const play1 = ex1.locator(".ex-play");
    const mp3 = async (t) => path.join(AUDIO_DEFAULT, audioFileName((await state()).settings.ttsVoiceId, t));
    await play1.click();
    await waitFile(await mp3("The dog barked, so I backed away."));
    await play1.click();
    const ex3 = dlg.locator(".ex-item").nth(2);
    const own = await mp3("When the stranger shouted, Mia backed away slowly.");
    assert.equal(fs.existsSync(own), false);
    await ex3.locator(".ex-anki").click();
    const deckDlg = page.locator(".dialog:has(.deck-pick)");
    await deckDlg.locator('.deck-item:has-text("Inglês › Verbos")').waitFor();
    await shot("enviar_exemplo_ao_anki");
    await deckDlg.locator(".deck-name").fill("Exemplos");
    await deckDlg.locator('button:text-is("Enviar")').click();
    await page.waitForSelector('.pill:has-text("1 card no Anki, em “Exemplos”")');
    assert.ok(fs.existsSync(own), "o áudio foi gerado");
    const pack = (await opened()).filter((f) => f.endsWith(".apkg")).at(-1);
    if (process.env.ANKI_OUT) fs.copyFileSync(pack, process.env.ANKI_OUT.replace(".apkg", "-exemplo.apkg"));
    assert.equal(await clipboardText(), "nada", "nem o play nem o Anki copiam");
    // Tocar de novo esconde; a terceira vez mostra de novo sem chamar a API
    await tr1.click();
    assert.equal(await ex1.locator(".ex-gloss").isVisible(), false);
    assert.equal(await ex1.locator(".ex-t").isVisible(), true);
    await tr1.click();
    assert.equal(await ex1.locator(".ex-gloss").isVisible(), true);
    assert.equal((await state()).settings.gptUsage.calls, used + 4, "a tradução fica guardada");
    await page.keyboard.press("Escape");
    await page.waitForSelector(".ex-dialog", { state: "detached" });

    // Sublinhado e azul do app (o padrão)
    await openSettingsAt(markField);
    await markField.locator('button:text-is("Sublinhado")').click();
    // A paleta: qualquer cor
    const more = colorField.locator(".ex-more");
    assert.equal(await colorField.locator(".ex-palette").isVisible(), false);
    await more.click();
    await colorField.locator(".ex-palette .ex-grid").waitFor();
    assert.equal(await colorField.locator(".ex-tile").count(), 60);
    await colorField.locator('.ex-tile[aria-label="#0E7490"]').click();
    assert.equal((await state()).settings.examplesColor, "#0e7490");
    assert.equal(await colorField.locator(".ex-swatch-name").innerText(), "Personalizada · #0E7490");
    assert.equal(await colorField.locator(".ex-tile.sel").getAttribute("aria-label"), "#0E7490");
    assert.equal(await more.evaluate((e) => e.classList.contains("sel")), true);
    if (!process.env.RF_THEME) assert.equal(await colorField.locator(".ex-preview .ex-t").evaluate((e) => getComputedStyle(e).color), "rgb(14, 116, 144)");
    assert.equal(await colorField.locator(".ex-light").isVisible(), false);
    await colorField.scrollIntoViewIfNeeded();
    await shot("paleta_de_cores_dos_exemplos");
    // "Outra cor": o seletor de cores do sistema; uma cor clara avisa que pode ficar difícil de ler
    await colorField.locator('.ex-other input[type="color"]').evaluate((e) => {
      e.value = "#fbbf24";
      e.dispatchEvent(new Event("change", { bubbles: true }));
    });
    await colorField.locator(".ex-light:not([hidden])").waitFor();
    assert.equal((await state()).settings.examplesColor, "#fbbf24");
    await colorField.locator('.ex-swatch[aria-label="Azul"]').click();
    assert.equal(await colorField.locator(".ex-light").isVisible(), false);
    await closeSettings();
    await btn.click();
    await dlg.waitFor();
    // Sem definição: os exemplos vêm separados por significado
    await term.fill("pick");
    await dlg.locator('.ex-step[aria-label="Menos exemplos"]').click();
    await dlg.locator('.ex-step[aria-label="Menos exemplos"]').click();
    assert.equal(await dlg.locator(".ex-num").innerText(), "3");
    await dlg.locator(".ex-go").click();
    await dlg.locator(".ex-sense").first().waitFor();
    assert.deepEqual(await dlg.locator(".ex-sense-d").allInnerTexts(), [
      "To choose someone or something from a group.",
      "To take or remove something with your fingers.",
      "To harvest fruit or crops by hand.",
    ]);
    assert.match(await dlg.locator(".ex-sense").first().innerText(), /^MEANING 1\s*verb\s*\/pɪk\/\n[\s\S]*How to use it: How people use “pick”\.$/i);
    assert.deepEqual(await dlg.locator(".ex-ol").evaluateAll((ols) => ols.map((o) => o.children.length)), [3, 3, 3]);
    assert.equal(await dlg.locator(".ex-ol").nth(1).locator(".ex-item").first().textContent(), "1 - He picked a flower.");
    const u = dlg.locator(".ex-m").first();
    assert.equal(await u.evaluate((e) => getComputedStyle(e).textDecorationLine), "underline");
    if (!process.env.RF_THEME) assert.equal(await dlg.locator(".ex-t").first().evaluate((e) => getComputedStyle(e).color), "rgb(37, 87, 214)");
    assert.equal(await dlg.locator(".ex-term").innerText(), "pick");
    await shot("exemplos_por_significado");

    // Definição errada: nenhum exemplo, para não aprender errado
    await dlg.locator(".ex-back").click();
    await dlg.locator(".ex-form").waitFor();
    assert.equal(await term.inputValue(), "pick");
    await def.fill("to cook food in an oven");
    await dlg.locator(".ex-go").click();
    await dlg.locator(".ex-err:not([hidden])").waitFor();
    assert.equal(await dlg.locator(".ex-err-msg").innerText(), "Essa definição não está certa para “pick”. Os exemplos não foram gerados, para você não aprender errado.");
    assert.equal(await dlg.locator(".ex-err-note").innerText(), "“Pick” means to choose or select, not to cook food in an oven.");
    assert.equal(await dlg.locator(".ex-results").isVisible(), false);
    await shot("exemplos_definicao_errada");
    await page.keyboard.press("Escape");
    await page.waitForSelector(".ex-dialog", { state: "detached" });
    st = await state();
    assert.equal(st.settings.examplesCount, 3, "a última quantidade fica guardada");

    // Desligado: o botão some
    await openSettingsAt(exRow);
    await exRow.locator(".switch").click();
    await page.waitForSelector('.pill:has-text("Gerador de exemplos de uso desligado")');
    await closeSettings();
    assert.equal(await btn.isVisible(), false);
  });

  await step("ler texto de uma imagem (OCR, sem internet)", async () => {
    const subtitle = (rows) => page.evaluate((rows) => {
      const c = document.createElement("canvas");
      c.width = 1280;
      c.height = 720;
      const g = c.getContext("2d");
      const grad = g.createLinearGradient(0, 0, 1280, 720);
      grad.addColorStop(0, "#27324a");
      grad.addColorStop(1, "#0d1017");
      g.fillStyle = grad;
      g.fillRect(0, 0, 1280, 720);
      g.font = "bold 46px Arial";
      g.textAlign = "center";
      g.lineWidth = 6;
      g.strokeStyle = "#000";
      g.fillStyle = "#fff";
      for (const [t, y] of rows) {
        g.strokeText(t, 640, y);
        g.fillText(t, 640, y);
      }
      g.font = "28px Arial";
      g.fillStyle = "#c9d1e0";
      if (rows.length > 1) g.fillText("CHAPTER ONE", 640, 120);
      return c.toDataURL("image/png");
    }, rows);
    const copy = (png) => app.evaluate(async ({ clipboard, ClipboardItem }, url) => {
      const blob = new Blob([Buffer.from(url.split(",")[1], "base64")], { type: "image/png" });
      await clipboard.write([new ClipboardItem({ "image/png": blob })]);
    }, png);
    await copy(await subtitle([["You have no idea what", 590], ["I've been through.", 650]]));
    await page.keyboard.press("Control+o");
    await page.waitForSelector(".ocr");
    await shot("leitor_vazio");
    await page.click('.drop-zone .btn:has-text("Colar imagem")');
    await page.waitForSelector(".box", { timeout: 60000 });
    await page.waitForTimeout(600);
    const preview = await text(".preview");
    assert.match(preview, /no idea what I've been through/i);
    await shot("leitor_linhas");
    // A segunda imagem completa a frase; trocar a ordem e tirar também funcionam
    await copy(await subtitle([["and I will never forget it.", 620]]));
    await page.click('.photo-bar .btn:has-text("2ª imagem")');
    await page.waitForTimeout(400);
    await shot("leitor_segunda_vazia");
    await page.click('.drop-zone .btn:has-text("Colar imagem")');
    await page.waitForFunction(() => /through\. and I will never forget it/i.test(document.querySelector(".preview").textContent), null, { timeout: 60000 });
    await page.waitForTimeout(600);
    await shot("leitor_duas_imagens");
    assert.match(await text(".sel-row"), /^Imagem 2: /);
    await page.click('.photo-bar [aria-label="Trocar a ordem das imagens"]');
    assert.match(await text(".preview"), /forget it\..* You have no idea/i);
    await page.click('.photo-bar .btn:has-text("Imagem 2")');
    await page.waitForTimeout(300);
    assert.ok((await page.locator(".box").count()) >= 2, "mostra a outra imagem");
    await page.click('.photo-bar .btn:has-text("Imagem 1")');
    await page.click('.photo-bar [aria-label="Tirar esta imagem"]');
    await page.waitForTimeout(300);
    assert.doesNotMatch(await text(".preview"), /forget/);
    await page.click('.ocr-side .btn:has-text("Usar texto")');
    await page.waitForTimeout(500);
    assert.match(await text(".textbox"), /You have no idea what I've been through/);
    await shot("texto_no_editor");
  });

  await step("correção sem internet: palavras e gramática, sem o ChatGPT", async () => {
    // Um menu só escolhe o corretor
    await page.click('.icon-btn[aria-label^="Configurações"]');
    const menu = page.locator('select[aria-label="Corretor"]');
    await menu.scrollIntoViewIfNeeded();
    assert.deepEqual(await menu.locator("option").allInnerTexts(), ["Sem internet", "IA (ChatGPT)", "Desligado"]);
    await menu.selectOption("off");
    await page.waitForTimeout(200);
    assert.equal((await state()).settings.aiEnabled, false);
    await menu.selectOption("ai");
    await page.waitForTimeout(200);
    assert.deepEqual([(await state()).settings.aiEnabled, (await state()).settings.offlineFix], [true, false]);
    await menu.selectOption("offline");
    await page.waitForTimeout(200);
    assert.deepEqual([(await state()).settings.aiEnabled, (await state()).settings.offlineFix], [true, true]);
    const [mb, tb] = await Promise.all([menu.boundingBox(), page.locator(`.s-row:has(select[aria-label="Corretor"]) b`).boundingBox()]);
    assert.ok(mb.x > tb.x + tb.width && mb.width < 200, "o menu fica à direita do nome");
    await shot("configuracoes_corretor");
    await page.keyboard.press("Escape");
    await page.waitForSelector(".drawer", { state: "detached" });
    await page.click(".textbox");
    await page.keyboard.press("Control+a");
    await page.keyboard.press("Delete");
    await page.keyboard.type("she dont recieve teh big mesage ,right");
    await page.click(".save-row .btn.primary");
    await page.waitForSelector(".review .change");
    assert.match(await text(".review h3"), /Correção sem internet/);
    await page.waitForTimeout(400);
    await shot("correcao_sem_internet");
    await page.click('.review .btn.primary:has-text("Aceitar e salvar")');
    await page.waitForTimeout(500);
    const st = await state();
    assert.ok(st.phrases.some((p) => p.plain === "She doesn't receive the big message, right."));
    await page.evaluate(() => window.rf.setSettings({ offlineFix: false }));
  });

  await step("bloqueio com PIN", async () => {
    await page.click('.icon-btn[aria-label^="Configurações"]');
    await page.click('.s-row:has-text("Bloquear o app") .switch');
    await page.waitForSelector(".dialog .keypad");
    await page.keyboard.type("1234");
    await page.waitForTimeout(300);
    await page.keyboard.type("1234");
    await page.waitForTimeout(500);
    assert.equal((await state()).lock.enabled, true);
    await page.keyboard.press("Escape");
    await page.waitForTimeout(400);
    await page.keyboard.press("Control+l");
    await page.waitForSelector(".lock");
    await page.keyboard.type("0000");
    await page.waitForTimeout(500);
    assert.match(await text(".lock .sub"), /PIN incorreto/);
    await shot("bloqueio");
    await page.keyboard.type("1234");
    await page.waitForSelector(".lock", { state: "detached" });
  });

  await step("janela estreita (lado a lado com outro programa)", async () => {
    await resize(560, 860);
    await shot("janela_estreita");
    await resize(1240, 860);
  });

  await step("apagar as frases de um dia e de todos os dias (configurações)", async () => {
    const active = async () => (await state()).phrases.filter((p) => p.status === 0);
    const before = await state();
    const n = before.phrases.filter((p) => p.status === 0).length;
    const learnedIds = before.phrases.filter((p) => p.status === 1).map((p) => p.id);
    assert.ok(n >= 2 && learnedIds.length >= 1);
    await page.waitForSelector(".drawer", { state: "detached" });
    await page.click('.icon-btn[aria-label^="Configurações"]');
    const sec = page.locator('.s-section:has(h3:text-is("Apagar frases"))');
    await sec.scrollIntoViewIfNeeded();
    const allRow = sec.locator('.s-row:has(b:text-is("Frases de todos os dias"))');
    const dayRow = sec.locator('.s-row:has(b:text-is("Frases de um dia"))');
    assert.equal(await allRow.locator(".t span").innerText(), `${n} frases na lista`);
    assert.equal(await dayRow.locator(".t span").innerText(), "Escolha o dia · 1 dia com frases na lista");
    await shot("configuracoes_apagar_frases");
    // Apagar todas: Cancelar não apaga nada
    await allRow.locator('.btn:has-text("Apagar todas")').click();
    await page.waitForSelector(`.dialog h3:text-is("Apagar todas as ${n} frases da lista?")`);
    assert.match(await text(".dialog p"), /saem da lista e do total\. As frases já marcadas como aprendidas continuam contando\./);
    await page.click('.dialog .btn:has-text("Cancelar")');
    await page.waitForSelector(".dialog", { state: "detached" });
    assert.equal((await active()).length, n);
    // As frases de um dia: a lista dos dias com quantas frases cada um tem
    await dayRow.locator('.btn:has-text("Escolher dia")').click();
    await page.waitForSelector('.dialog h3:text-is("Apagar as frases de um dia")');
    assert.deepEqual(await page.locator(".dialog .day-opt").allInnerTexts(), [`Hoje\n${n} frases`]);
    await shot("apagar_frases_de_um_dia");
    await page.click(".dialog .day-opt");
    await page.waitForSelector(`.dialog h3:text-is("Apagar as ${n} frases de hoje?")`);
    await page.click('.dialog .btn:has-text("Apagar")');
    await page.waitForSelector(`.pill:has-text("${n} frases de hoje apagadas")`);
    // Saíram da lista; as aprendidas continuam aprendidas
    const after = await state();
    assert.equal(after.phrases.filter((p) => p.status === 0).length, 0);
    assert.deepEqual(after.phrases.filter((p) => p.status === 1).map((p) => p.id), learnedIds);
    assert.equal(await allRow.locator(".t span").innerText(), "Nenhuma frase na lista");
    assert.equal(await dayRow.locator(".t span").innerText(), "Nenhuma frase na lista");
    assert.equal(await allRow.locator(".btn").isDisabled(), true);
    assert.equal(await dayRow.locator(".btn").isDisabled(), true);
    await page.keyboard.press("Escape");
    await page.waitForSelector(".drawer", { state: "detached" });
    await page.waitForFunction(() => document.querySelectorAll(".card:not(.exiting)").length === 0, null, { timeout: 8000 });
    assert.equal(await page.locator(".empty").isVisible(), true);
  });

  await step("tradução linha a linha automática: toda frase nova já é traduzida ao salvar", async () => {
    await page.click('.icon-btn[aria-label^="Configurações"]');
    await page.click('.s-row:has(b:text-is("Auxílio de aprendizado"))');
    const autoRow = page.locator('.s-row:has(b:text-is("Tradução linha a linha automática"))');
    await autoRow.scrollIntoViewIfNeeded();
    assert.equal(await autoRow.locator("input").isChecked(), false);
    await autoRow.locator(".switch").click();
    await page.waitForSelector('.pill:has-text("Tradução automática ligada")');
    let st = await state();
    assert.equal(st.settings.translateAuto, true);
    assert.equal(st.settings.translateEnabled, true, "liga a tradução linha a linha junto");
    assert.equal(await page.locator('.s-row:has(b:text-is("Tradução linha a linha")) input').isChecked(), true);
    await shot("traducao_automatica_configuracao");
    await page.keyboard.press("Escape");
    await page.waitForSelector(".drawer-body.learn", { state: "hidden" });
    await page.keyboard.press("Escape");
    await page.waitForSelector(".drawer", { state: "detached" });
    // Salvar a frase já pede a tradução: os blocos aparecem sem clicar no botão de tradução
    await page.click(".textbox");
    await page.keyboard.press("Control+A");
    await page.keyboard.press("Delete");
    await page.keyboard.type("She has a red car.");
    await page.keyboard.press("Control+Enter");
    const car = page.locator(".card").filter({ has: page.locator(".ge", { hasText: /^a red car\.$/ }) });
    await car.locator(".gp").first().waitFor({ timeout: 8000 });
    assert.deepEqual(await car.locator(".gp").allInnerTexts(), ["Ela tem", "um carro vermelho."]);
    assert.equal(await car.evaluate((e) => e.classList.contains("loading-audio")), false);
    st = await state();
    assert.ok(st.phrases.find((p) => p.plain === "She has a red car." && p.status === 0)?.tr, "a tradução ficou guardada");
    // Duas frases seguidas: as duas são traduzidas, uma depois da outra
    for (const phrase of ["Does she know you?", "I don't know what you're talking about."]) {
      await page.click(".textbox");
      await page.keyboard.press("Control+A");
      await page.keyboard.press("Delete");
    await page.keyboard.press("Control+A");
    await page.keyboard.press("Delete");
      await page.keyboard.type(phrase);
      await page.keyboard.press("Control+Enter");
      await page.locator(`.card:has-text("${phrase.split(" ")[0]}")`).first().waitFor();
    }
    const q = page.locator(".card").filter({ has: page.locator(".ge", { hasText: /^Does she know$/ }) });
    await q.locator(".gp").first().waitFor({ timeout: 8000 });
    const tk = page.locator(".card").filter({ has: page.locator(".ge", { hasText: /^I don't know$/ }) });
    await tk.locator(".gp").first().waitFor({ timeout: 8000 });
    await shot("traducao_automatica");
    // Desligar a tradução linha a linha desliga a automática junto; frase nova sem a automática não vai ao ChatGPT
    await page.evaluate(() => window.rf.setSettings({ translateEnabled: false }));
    assert.equal((await state()).settings.translateAuto, false);
    await page.evaluate(() => window.rf.setSettings({ translateEnabled: true }));
    const before = (await state()).settings.gptUsage.calls;
    await page.evaluate(() => window.rf.setSettings({ aiEnabled: false }));
    await page.click(".textbox");
    await page.keyboard.press("Control+A");
    await page.keyboard.press("Delete");
    await page.keyboard.type("We should hang out sometime.");
    await page.keyboard.press("Control+Enter");
    await page.locator('.card:has-text("We should hang out sometime.")').waitFor();
    await page.waitForTimeout(600);
    st = await state();
    assert.equal(st.phrases.find((p) => p.plain === "We should hang out sometime.")?.tr ?? null, null);
    assert.equal(st.settings.gptUsage.calls, before, "sem a automática, nada vai para o ChatGPT");
  });
  await step("Definição em inglês: a frase nova vem com o How to understand, sem português", async () => {
    await page.waitForSelector(".drawer", { state: "detached" });
    await page.click('.icon-btn[aria-label^="Configurações"]');
    const entry = page.locator('.s-row:has(b:text-is("Auxílio de aprendizado"))');
    await entry.scrollIntoViewIfNeeded();
    await shot("configuracoes_auxilio_de_aprendizado");
    await entry.click();
    assert.equal(await page.locator(".drawer-head h2").innerText(), "Auxílio de aprendizado");
    const defRow = page.locator('.s-row:has(b:text-is("Definição em inglês"))');
    await page.locator('.s-row:has(b:text-is("Tradução linha a linha automática")) .switch').click();
    await page.waitForSelector('.pill:has-text("Tradução automática ligada")');
    await defRow.locator(".switch").click();
    await page.waitForSelector('.pill:has-text("a tradução automática foi desligada")');
    let st = await state();
    assert.deepEqual([st.settings.defineEnabled, st.settings.translateAuto, st.settings.translateEnabled], [true, false, true]);
    await shot("auxilio_de_aprendizado");
    await page.locator('.drawer-head .icon-btn[aria-label="Voltar"]').click();
    assert.equal(await page.locator(".drawer-head h2").innerText(), "Configurações");
    assert.match(await entry.innerText(), /definição em inglês/);
    await page.keyboard.press("Escape");
    await page.waitForSelector(".drawer", { state: "detached" });
    await page.click(".textbox");
    await page.keyboard.press("Control+A");
    await page.keyboard.press("Delete");
    await page.keyboard.type("Hold on tight.");
    await page.keyboard.press("Control+Enter");
    const card = page.locator('.card:has-text("Hold on tight.")');
    await card.locator(".nt-title").waitFor({ timeout: 8000 });
    assert.equal(await card.locator(".nt-title").evaluate((e) => e.textContent), "How to understand");
    assert.match(await card.locator(".notes").innerText(), /In other words.*Easier: Hold on tight\./s);
    assert.equal(await card.locator(".gp").count(), 0, "sem tradução");
    st = await state();
    assert.equal(st.phrases.find((p) => p.plain === "Hold on tight.").tr ?? null, null);
    await shot("definicao_em_ingles");
    await card.click({ button: "right" });
    assert.deepEqual((await page.locator(".menu button").allInnerTexts()).filter((t) => /definição/.test(t)), ["Refazer a definição em inglês", "Tirar a definição em inglês"]);
    await page.click('.menu button:has-text("Tirar a definição em inglês")');
    await page.waitForSelector('.pill:has-text("Definição em inglês tirada")');
    await card.locator(".notes").waitFor({ state: "hidden" });
  });
  await step("Explicar estrutura em partes (Inglês): sem tradução, com o que cada parte é", async () => {
    await page.click('.icon-btn[aria-label^="Configurações"]');
    await page.locator('.s-row:has(b:text-is("Auxílio de aprendizado"))').click();
    const row = page.locator('.s-row:has(b:text-is("Explicar estrutura em partes (Inglês)"))');
    await row.scrollIntoViewIfNeeded();
    await row.locator(".switch").click();
    await page.waitForSelector('.pill:has-text("a definição em inglês foi desligada")');
    let st = await state();
    assert.deepEqual([st.settings.partsEnabled, st.settings.defineEnabled, st.settings.translateAuto], [true, false, false]);
    await shot("estrutura_em_partes_ligada");
    await page.locator('.drawer-head .icon-btn[aria-label="Voltar"]').click();
    await page.keyboard.press("Escape");
    await page.waitForSelector(".drawer", { state: "detached" });
    await page.click(".textbox");
    await page.keyboard.press("Control+A");
    await page.keyboard.press("Delete");
    await page.keyboard.type("We take off soon.");
    await page.keyboard.press("Control+Enter");
    const card = page.locator('.card:has-text("We take off soon.")');
    await card.locator(".nt-title").waitFor({ timeout: 8000 });
    assert.equal(await card.locator(".nt-title").evaluate((e) => e.textContent), "Structure in parts");
    assert.match(await card.locator(".notes").innerText(), /We \(word\): About We\.\s+take off \(phrasal verb\): About take off\./);
    assert.equal(await card.locator(".gp").count(), 0, "sem tradução");
    await shot("estrutura_em_partes");
    await card.click({ button: "right" });
    assert.deepEqual((await page.locator(".menu button").allInnerTexts()).filter((t) => /estrutura|definição/.test(t)), ["Refazer a estrutura em partes (inglês)", "Tirar a estrutura em partes (inglês)"]);
    await page.click('.menu button:has-text("Tirar a estrutura em partes")');
    await page.waitForSelector('.pill:has-text("Estrutura em partes tirada")');
    await card.locator(".notes").waitFor({ state: "hidden" });
  });

  await step("tema: Claro, Preto AMOLED e Automático", async () => {
    await page.waitForSelector(".drawer", { state: "detached" });
    await page.click('.icon-btn[aria-label^="Configurações"]');
    const sel = page.locator('select[aria-label="Tema"]');
    await sel.scrollIntoViewIfNeeded();
    assert.deepEqual(await sel.locator("option").allInnerTexts(), ["Claro", "Preto AMOLED", "Automático"]);
    const bg = () => page.evaluate(() => getComputedStyle(document.body).backgroundColor);
    await sel.selectOption("amoled");
    await page.waitForFunction(() => getComputedStyle(document.body).backgroundColor === "rgb(0, 0, 0)");
    assert.equal(await app.evaluate(({ nativeTheme }) => nativeTheme.themeSource), "dark");
    await shot("tema_preto_amoled");
    await sel.selectOption("auto");
    await page.waitForFunction(() => document.querySelector('select[aria-label="Tema"]').closest(".s-row").innerText.includes("Segue o sistema"));
    assert.equal(await app.evaluate(({ nativeTheme }) => nativeTheme.themeSource), "system");
    await sel.selectOption("light");
    await page.waitForFunction(() => getComputedStyle(document.body).backgroundColor === "rgb(255, 255, 255)");
    assert.equal(await bg(), "rgb(255, 255, 255)");
    await page.keyboard.press("Escape");
  });

  assert.deepEqual(errors, [], "erros no console");
  console.log("\nTudo certo na tela do app de computador.");
} catch (e) {
  await page.screenshot({ path: path.join(SHOTS, "erro.png") }).catch(() => {});
  console.error(e);
  if (errors.length) console.error("Erros no console:", errors);
  process.exitCode = 1;
} finally {
  await app.close();
  fs.rmSync(userData, { recursive: true, force: true });
}
