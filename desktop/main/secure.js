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

  // ---------- Chave da API ----------

  apiKey() {
    if (!this.d.apiKey) return null;
    try {
      if (this.d.apiKeyEnc && this.vault?.isEncryptionAvailable()) {
        return this.vault.decryptString(Buffer.from(this.d.apiKey, "base64"));
      }
      if (!this.d.apiKeyEnc) return Buffer.from(this.d.apiKey, "base64").toString("utf8");
    } catch {
      // chave ilegível (outro usuário/computador): pede de novo
    }
    return null;
  }

  hasApiKey() {
    const k = this.apiKey();
    return !!(k && k.trim());
  }

  setApiKey(key) {
    key = String(key || "").trim();
    if (!key) {
      delete this.d.apiKey;
      delete this.d.apiKeyEnc;
    } else if (this.vault?.isEncryptionAvailable()) {
      this.d.apiKey = this.vault.encryptString(key).toString("base64");
      this.d.apiKeyEnc = true;
    } else {
      this.d.apiKey = Buffer.from(key, "utf8").toString("base64");
      this.d.apiKeyEnc = false;
    }
    this.save();
  }
}
