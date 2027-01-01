// Pacote do Anki: Front com a formatação e o áudio, Back com a tradução, e mais nada.
import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import zlib from "node:zlib";
import { DatabaseSync } from "node:sqlite";
import { backHtml, cardOf, exampleCard, cleanDeck, deckId, installedDecks, frontHtml, stampCards, buildPackage, collectionJson, DECK, DECK_ID, MODEL_ID } from "../main/anki.js";

const TEXT = "I gotta take off <now>,\nsee ya!";
const at = (w) => [TEXT.indexOf(w), TEXT.indexOf(w) + w.length];
const CONTENT = JSON.stringify({ t: TEXT, s: [["b", ...at("take off")], ["u", ...at("off")], ["i", ...at("gotta")], ["x", ...at("ya")], ["bg", ...at("see"), 0xffffe58f | 0], ["fg", ...at("I"), 0xffc2410c | 0], ["sz", ...at("!"), 1.3]] });
// O mesmo HTML no celular (AnkiLogicTest.frontKeepsTheFormatting)
const HTML =
  '<span style="color: rgb(194, 65, 12)">I</span> <i>gotta</i> <b>take </b><b><u>off</u></b> &lt;now&gt;,<br>' +
  '<span style="color: rgb(22, 24, 29); background-color: rgb(255, 229, 143)">see</span> <s>ya</s><span style="font-size: 130%">!</span>';
const PHRASE = { id: "uid-1", content: CONTENT, plain: TEXT, tr: [{ e: "I gotta take off now,", p: "Tenho que ir", x: 0 }, { e: "see ya!", p: "até mais!", x: 0 }, { t: "Tenho que ir & até mais!" }] };

/** Os arquivos de um zip, lidos pelo diretório do fim. */
function unzip(buf) {
  const end = buf.lastIndexOf(Buffer.from([0x50, 0x4b, 5, 6]));
  const out = {};
  let p = buf.readUInt32LE(end + 16);
  for (let k = 0; k < buf.readUInt16LE(end + 10); k++) {
    const n = buf.readUInt16LE(p + 28), h = buf.readUInt32LE(p + 42);
    const name = buf.toString("utf8", p + 46, p + 46 + n);
    const start = h + 30 + buf.readUInt16LE(h + 26);
    const body = buf.subarray(start, start + buf.readUInt32LE(p + 20));
    out[name] = buf.readUInt16LE(p + 10) === 8 ? zlib.inflateRawSync(body) : body;
    assert.equal(zlib.crc32(out[name]), buf.readUInt32LE(p + 16));
    p += 46 + n;
  }
  return out;
}

test("card: a formatação da frase, o áudio no fim e só a tradução atrás", () => {
  assert.equal(frontHtml(CONTENT), HTML);
  assert.deepEqual(cardOf(PHRASE, "a.mp3"), { guid: "uid-1", front: `${HTML} [sound:a.mp3]`, back: "Tenho que ir &amp; até mais!" });
  assert.equal(cardOf(PHRASE).front, HTML);
});

// Os mesmos cards no celular (AnkiLogicTest.expressionsAreStrongOnBothSides)
test("card: as expressões da tradução ficam em negrito e sublinhadas nos dois lados", () => {
  const text = "You gotta turn it down, pal!";
  const tr = [{ e: "You gotta", p: "Você tem que", x: 0 }, { e: "turn it down,", p: "recusar", x: 1 }, { e: "pal!", p: "amigo", x: 0 }, { t: "Amigo, você tem que recusar & já!" }];
  const p = { id: "u", content: JSON.stringify({ t: text, s: [["i", 10, 14]] }), plain: text, tr };
  assert.deepEqual(cardOf(p, "a.mp3"), {
    guid: "u",
    front: "You gotta <b><i><u>turn</u></i></b><b><u> it down</u></b>, pal! [sound:a.mp3]",
    back: "Amigo, você tem que <b><u>recusar</u></b> &amp; já!",
  });
  // Tradução antiga, sem a frase natural
  assert.equal(backHtml(tr.slice(0, 3)), "Você tem que <b><u>recusar</u></b> amigo");
  // O português em pedaços separados: cada um destacado
  assert.equal(backHtml([{ e: "let down", p: "deixou … na mão", x: 1 }, { e: "me", p: "me", x: 0 }, { t: "Deixou-me na mão." }]), "<b><u>Deixou</u></b>-me <b><u>na mão</u></b>.");
});

// O mesmo card no celular (AnkiLogicTest.exampleCardHasTheDefinitionWithThePronunciation)
test("exemplo de uso: a expressão destacada e o áudio na frente; a pronúncia e a definição atrás", () => {
  const e = { term: "back away", ex: "He [[backed away]] from the <snake>.", c: "phrasal verb", p: "/ˌbæk əˈweɪ/", d: "To move backward & go." };
  const c = exampleCard(e, "u", "a.mp3");
  assert.deepEqual(c, {
    guid: "ex-46994b811c8011816ea5",
    front: "He <u>backed away</u> from the &lt;snake&gt;. [sound:a.mp3]",
    back: '<div><b>back away</b> <span style="color: rgb(120, 126, 138)">/ˌbæk əˈweɪ/</span> <i style="color: rgb(120, 126, 138)">phrasal verb</i></div><div style="margin-top: 10px">To move backward &amp; go.</div>',
  });
  assert.match(exampleCard(e, "b", "a.mp3").front, /^He <b>backed away<\/b> from/);
});

test("baralho: o nome limpo, um número para cada um e os que já existem no Anki", async () => {
  assert.equal(cleanDeck("  Inglês ::  Phrasal   verbs :: "), "Inglês::Phrasal verbs");
  assert.equal(cleanDeck(" :: "), DECK);
  assert.equal(deckId(DECK), DECK_ID);
  assert.equal(deckId("Inglês"), 1615028492535);
  assert.deepEqual(Object.values(collectionJson("Inglês").decks).map((d) => d.name).sort(), ["Default", "Inglês"]);
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "rf-baralhos-"));
  process.env.RF_ANKI_DIR = path.join(dir, "Anki2");
  assert.deepEqual(await installedDecks(dir), [], "sem o Anki");
  const prof = path.join(dir, "Anki2", "Perfil");
  fs.mkdirSync(prof, { recursive: true });
  const db = new DatabaseSync(path.join(prof, "collection.anki2"));
  db.exec("CREATE TABLE decks (id integer primary key, name text)");
  db.prepare("INSERT INTO decks VALUES (1, 'Default'), (2, ?)").run("Inglês\x1fVerbos");
  db.close();
  assert.deepEqual(await installedDecks(dir), ["Default", "Inglês::Verbos"]);
  assert.deepEqual(fs.readdirSync(dir), ["Anki2"], "a cópia sai");
  delete process.env.RF_ANKI_DIR;
});

test("enviar de novo: o card igual fica com a mesma hora; o que mudou fica mais novo", () => {
  const a = stampCards([{ guid: "x", front: "f", back: "b" }], {}, 100);
  assert.equal(a.cards[0].mod, 100);
  const b = stampCards([{ guid: "x", front: "f", back: "b" }], a.sent, 200);
  assert.equal(b.cards[0].mod, 100);
  assert.equal(stampCards([{ guid: "x", front: "f", back: "outra" }], b.sent, 200).cards[0].mod, 200);
  assert.equal(stampCards([{ guid: "x", front: "f", back: "outra" }], b.sent, 50).cards[0].mod, 101, "relógio atrasado");
});

test("pacote: um tipo de nota com Front e Back, sem tags, e os áudios", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "rf-anki-"));
  const mp3 = Buffer.from("ID3 de mentira");
  const { cards } = stampCards([cardOf(PHRASE, "a.mp3"), cardOf({ ...PHRASE, id: "uid-2" })], {}, 1700000000);
  const files = unzip(buildPackage(cards, new Map([["a.mp3", mp3]]), dir, 1700000000000));
  assert.deepEqual(Object.keys(files).sort(), ["0", "collection.anki2", "media"]);
  assert.deepEqual(JSON.parse(files.media), { 0: "a.mp3" });
  assert.deepEqual(files[0], mp3);
  assert.deepEqual(fs.readdirSync(dir), [], "o banco temporário sai");
  const file = path.join(dir, "c.anki2");
  fs.writeFileSync(file, files["collection.anki2"]);
  const db = new DatabaseSync(file);
  const notes = db.prepare("SELECT guid, mid, tags, flds, mod FROM notes ORDER BY id").all().map((n) => ({ ...n }));
  assert.deepEqual(notes[0], { guid: "uid-1", mid: MODEL_ID, tags: "", flds: `${HTML} [sound:a.mp3]\x1fTenho que ir &amp; até mais!`, mod: 1700000000 });
  assert.equal(notes.length, 2);
  assert.equal(db.prepare("SELECT count(*) n FROM cards WHERE did = ?").get(DECK_ID).n, 2);
  db.close();
  const m = collectionJson().models[MODEL_ID];
  assert.deepEqual(m.flds.map((f) => f.name), ["Front", "Back"]);
  assert.deepEqual(m.tmpls.map((t) => [t.qfmt, t.afmt]), [["{{Front}}", "{{Back}}"]]);
  if (process.env.ANKI_OUT) fs.writeFileSync(process.env.ANKI_OUT, buildPackage(cards, new Map([["a.mp3", mp3]]), dir));
});
