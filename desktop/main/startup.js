// "Iniciar com o Windows": o app abre sozinho (minimizado) quando a pessoa entra no computador.
// No Mac também funciona ("abrir ao iniciar sessão"). O Electron não tem isso no Linux.

/** Marca que o Windows passa ao abrir o app no início: assim ele abre minimizado. */
export const STARTUP_ARG = "--ao-iniciar";

export function startupSupported(platform = process.platform) {
  return platform === "win32" || platform === "darwin";
}

/**
 * Liga ou desliga a abertura junto com o sistema. Só mexe no sistema com o app instalado
 * (não em testes nem rodando pelo código). Devolve true se aplicou.
 */
export function applyStartAtLogin(app, on, { platform = process.platform, execPath = process.execPath } = {}) {
  if (!startupSupported(platform) || !app.isPackaged) return false;
  const opts = { openAtLogin: !!on };
  if (platform === "win32") Object.assign(opts, { path: execPath, args: [STARTUP_ARG] });
  app.setLoginItemSettings(opts);
  return true;
}

/** O app foi aberto pelo Windows ao entrar no computador? */
export function openedAtLogin(argv = process.argv) {
  return argv.includes(STARTUP_ARG);
}
