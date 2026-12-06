// Procura uma versão nova do app de computador nas releases do GitHub (tags "desktop-v1.0.N").
export const REPO = "limuddvarim-byte/Frases";

export function newer(a, b) {
  const pa = String(a).split(".").map((n) => parseInt(n, 10) || 0);
  const pb = String(b).split(".").map((n) => parseInt(n, 10) || 0);
  for (let i = 0; i < Math.max(pa.length, pb.length); i++) {
    if ((pa[i] || 0) !== (pb[i] || 0)) return (pa[i] || 0) > (pb[i] || 0);
  }
  return false;
}

/** Arquivo certo para este sistema. */
export function pickAsset(assets, platform, arch) {
  const want = platform === "win32" ? [/\.exe$/i] : platform === "darwin" ? [/\.dmg$/i] : [/\.AppImage$/i, /\.deb$/i];
  for (const re of want) {
    const list = assets.filter((a) => re.test(a.name));
    const best = list.find((a) => a.name.includes(arch)) || list[0];
    if (best) return best;
  }
  return null;
}

export async function check(current, { fetchFn = fetch, platform = process.platform, arch = process.arch } = {}) {
  const res = await fetchFn(`https://api.github.com/repos/${REPO}/releases?per_page=30`, {
    headers: { accept: "application/vnd.github+json", "user-agent": "RascunhoDeFrases-Desktop" },
  });
  if (!res.ok) throw new Error(`GitHub respondeu ${res.status}`);
  const list = await res.json();
  let best = null;
  for (const r of list) {
    if (r.draft || r.prerelease) continue;
    const m = /^desktop-v(\d+(?:\.\d+)*)$/.exec(r.tag_name || "");
    if (!m) continue;
    if (!best || newer(m[1], best.version)) best = { version: m[1], release: r };
  }
  if (!best || !newer(best.version, current)) return { available: false, current };
  const asset = pickAsset(best.release.assets || [], platform, arch);
  return {
    available: true,
    current,
    version: best.version,
    url: asset ? asset.browser_download_url : best.release.html_url,
    page: best.release.html_url,
  };
}
