// PIN do bloqueio e chave da API. Ficam num arquivo separado das frases e não são sincronizados.
// O PIN é guardado só como hash (PBKDF2, igual ao Android); a chave da API é criptografada pelo
// sistema (Windows DPAPI, Keychain do macOS, ou o chaveiro do Linux) quando ele permite.
import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";

export class Secure {
  /** @param {{isEncryptionAvailable(): boolean, encryptString(s: string): Buffer, decryptString(b: Buffer): string}} [vault] */
  constructor(dir, vault = null, { now = () => Date.now() } = {}) {
    this.file = path.join(dir, "seguro.json");
    this.dir = dir;
    this.vault = vault;
    this.now = now;
    this.d = {};
    try {
      this.d = JSON.parse(fs.readFileSync(this.file, "utf8")) || {};
    } catch {
      this.d = {};
    }
  }

  save() {
    fs.mkdirSync(this.dir, { recursive: true });
    const tmp = this.file + ".tmp";
    fs.writeFileSync(tmp, JSON.stringify(this.d), { mode: 0o600 });
    fs.renameSync(tmp, this.file);
  }

  // ---------- PIN ----------

  hasPin() {
    return !!this.d.pinHash;
  }

  lockEnabled() {
    return !!this.d.lockEnabled && this.hasPin();
  }

  setLockEnabled(v) {
    this.d.lockEnabled = !!v;
    this.save();
  }

  static hash(pin, salt) {
    return crypto.pbkdf2Sync(String(pin), salt, 60000, 32, "sha256");
  }

  setPin(pin) {
    const salt = crypto.randomBytes(16);
    this.d.pinSalt = salt.toString("base64");
    this.d.pinHash = Secure.hash(pin, salt).toString("base64");
    this.d.failed = 0;
    this.d.lockoutUntil = 0;
    this.save();
  }

  clearPin() {
    delete this.d.pinSalt;
    delete this.d.pinHash;
    this.d.lockEnabled = false;
    this.save();
  }

  /** Confere o PIN; depois de 5 erros seguidos espera 30 s (dobra a cada nova série de erros). */
  checkPin(pin) {
    const left = (this.d.lockoutUntil || 0) - this.now();
    if (left > 0) return { ok: false, waitMs: left };
    if (!this.hasPin()) return { ok: false, waitMs: 0 };
    const got = Secure.hash(pin, Buffer.from(this.d.pinSalt, "base64"));
    const ok = crypto.timingSafeEqual(got, Buffer.from(this.d.pinHash, "base64"));
    if (ok) {
      this.d.failed = 0;
      this.d.lockoutUntil = 0;
      this.save();
      return { ok: true, waitMs: 0 };
    }
    this.d.failed = (this.d.failed || 0) + 1;
    let waitMs = 0;
    if (this.d.failed % 5 === 0) {
      waitMs = 30000 * 2 ** Math.min(5, this.d.failed / 5 - 1);
      this.d.lockoutUntil = this.now() + waitMs;
    }
    this.save();
    return { ok: false, waitMs, attempts: this.d.failed };
  }

  // ---------- Chaves (ChatGPT/OpenAI e ElevenLabs) ----------

  secret(name) {
    if (!this.d[name]) return null;
    try {
      if (this.d[`${name}Enc`] && this.vault?.isEncryptionAvailable()) {
        return this.vault.decryptString(Buffer.from(this.d[name], "base64"));
      }
      if (!this.d[`${name}Enc`]) return Buffer.from(this.d[name], "base64").toString("utf8");
    } catch {
      // chave ilegível (outro usuário/computador): pede de novo
    }
    return null;
  }

  setSecret(name, value) {
    value = String(value || "").trim();
    if (!value) {
      delete this.d[name];
      delete this.d[`${name}Enc`];
    } else if (this.vault?.isEncryptionAvailable()) {
      this.d[name] = this.vault.encryptString(value).toString("base64");
      this.d[`${name}Enc`] = true;
    } else {
      this.d[name] = Buffer.from(value, "utf8").toString("base64");
      this.d[`${name}Enc`] = false;
    }
    this.save();
  }

  /** Chave da Anthropic, das versões antigas (a revisão agora usa o ChatGPT). */
  apiKey() {
    return this.secret("apiKey");
  }

  hasApiKey() {
    const k = this.apiKey();
    return !!(k && k.trim());
  }

  setApiKey(key) {
    this.setSecret("apiKey", key);
  }

  /** Chave da API da OpenAI (ChatGPT: revisão, tradução e meaning). */
  gptKey() {
    return this.secret("openaiKey");
  }

  hasGptKey() {
    const k = this.gptKey();
    return !!(k && k.trim());
  }

  setGptKey(key) {
    // A chave antiga da Anthropic não serve mais: sai junto
    delete this.d.apiKey;
    delete this.d.apiKeyEnc;
    this.setSecret("openaiKey", key);
  }

  /** Chave da API do ElevenLabs (áudio das frases). */
  elevenKey() {
    return this.secret("elevenKey");
  }

  hasElevenKey() {
    const k = this.elevenKey();
    return !!(k && k.trim());
  }

  setElevenKey(key) {
    this.setSecret("elevenKey", key);
  }
}
