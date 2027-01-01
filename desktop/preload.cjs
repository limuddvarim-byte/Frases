// Ponte segura entre a janela e o resto do app: a janela só consegue chamar estas funções.
const { contextBridge, ipcRenderer } = require("electron");

const call = (ch) => (...args) => ipcRenderer.invoke(ch, ...args);

contextBridge.exposeInMainWorld("rf", {
  state: call("state"),
  addPhrase: call("phrase:add"),
  setStatus: call("phrase:status"),
  deletePhrases: call("phrases:delete"),
  setSettings: call("settings:set"),
  setDraft: call("draft:set"),
  resetCounters: call("counters:reset"),
  hasApiKey: call("ai:hasKey"),
  setApiKey: call("ai:setKey"),
  review: call("ai:review"),
  gptTranslate: call("gpt:translate"),
  gptCancel: call("gpt:cancel"),
  gptMeaning: call("gpt:meaning"),
  gptUnderstand: call("gpt:understand"),
  gptClear: call("gpt:clear"),
  gptExamples: call("gpt:examples"),
  gptTranslateLine: call("gpt:translateLine"),
  gptBalance: call("gpt:balance"),
  gptResetUsage: call("gpt:resetUsage"),
  setPin: call("pin:set"),
  checkPin: call("pin:check"),
  disablePin: call("pin:disable"),
  ocrRead: call("ocr:read"),
  ocrOpen: call("ocr:open"),
  clipboardImage: call("clipboard:image"),
  copy: call("clipboard:write"),
  newSyncCode: call("sync:newCode"),
  configureSync: call("sync:config"),
  syncNow: call("sync:now"),
  checkUpdate: call("update:check"),
  openExternal: call("open:external"),
  focusWindow: call("window:focus"),
  snapWindow: call("window:snap"),
  lockNow: call("lock:now"),
  ttsSetKey: call("tts:setKey"),
  ttsVoices: call("tts:voices"),
  ttsLibrary: call("tts:library"),
  ttsPick: call("tts:pick"),
  ttsPreview: call("tts:preview"),
  ttsCached: call("tts:cached"),
  ttsAudio: call("tts:audio"),
  ttsAll: call("tts:all"),
  ttsCancel: call("tts:cancel"),
  ankiSend: call("anki:send"),
  ankiExample: call("anki:example"),
  ankiDecks: call("anki:decks"),
  ttsChooseFolder: call("tts:chooseFolder"),
  ttsDefaultFolder: call("tts:defaultFolder"),
  ttsOpenFolder: call("tts:openFolder"),
  on(channel, fn) {
    const allowed = ["data", "sync", "send-text", "lock", "update", "tts", "gpt"];
    if (!allowed.includes(channel)) return () => {};
    const h = (_e, payload) => fn(payload);
    ipcRenderer.on(channel, h);
    return () => ipcRenderer.removeListener(channel, h);
  },
});
