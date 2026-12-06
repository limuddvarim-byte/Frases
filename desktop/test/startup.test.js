// "Iniciar com o Windows" (com um app de mentira: o teste não mexe no sistema de verdade).
import { test } from "node:test";
import assert from "node:assert/strict";
import { applyStartAtLogin, openedAtLogin, startupSupported, STARTUP_ARG } from "../main/startup.js";

function fakeApp(isPackaged = true) {
  const calls = [];
  return { isPackaged, calls, setLoginItemSettings: (o) => calls.push(o) };
}

test("no Windows: abre junto com o sistema, minimizado (com a marca de início)", () => {
  const app = fakeApp();
  assert.equal(applyStartAtLogin(app, true, { platform: "win32", execPath: "C:\\App\\rascunho-de-frases.exe" }), true);
  assert.deepEqual(app.calls, [{ openAtLogin: true, path: "C:\\App\\rascunho-de-frases.exe", args: [STARTUP_ARG] }]);
  applyStartAtLogin(app, false, { platform: "win32", execPath: "C:\\App\\rascunho-de-frases.exe" });
  assert.equal(app.calls[1].openAtLogin, false);
  assert.equal(openedAtLogin(["app.exe", STARTUP_ARG]), true);
  assert.equal(openedAtLogin(["app.exe"]), false);
});

test("no Mac funciona; no Linux e fora do app instalado não faz nada", () => {
  const mac = fakeApp();
  applyStartAtLogin(mac, true, { platform: "darwin" });
  assert.deepEqual(mac.calls, [{ openAtLogin: true }]);
  const linux = fakeApp();
  assert.equal(applyStartAtLogin(linux, true, { platform: "linux" }), false);
  assert.equal(linux.calls.length, 0);
  const dev = fakeApp(false);
  assert.equal(applyStartAtLogin(dev, true, { platform: "win32" }), false);
  assert.equal(dev.calls.length, 0);
  assert.equal(startupSupported("win32"), true);
  assert.equal(startupSupported("linux"), false);
});
