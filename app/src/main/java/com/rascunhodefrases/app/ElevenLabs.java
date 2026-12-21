package com.rascunhodefrases.app;

import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Áudio das frases com o ElevenLabs: lista as vozes da conta e da biblioteca, adiciona uma voz da
 * biblioteca à conta e gera o áudio (mp3) de cada frase. O mesmo jeito do app de computador
 * (desktop/main/tts.js): mesmo modelo, mesmo formato, mesmas mensagens.
 */
public final class ElevenLabs {
    public static final String API = "https://api.elevenlabs.io";
    /** Modelo com a melhor qualidade para frases curtas em inglês (1 crédito por letra). */
    public static final String MODEL = "eleven_multilingual_v2";
    public static final String FORMAT = "mp3_44100_128";
    private static final int TIMEOUT_MS = 30000;

    private ElevenLabs() {
    }

    /** Como o pedido chega ao ElevenLabs (nos testes, um ElevenLabs de mentira). */
    public interface Http {
        Reply send(String method, String url, String key, String jsonBody) throws IOException;
    }

    public static final class Reply {
        public final int status;
        public final byte[] body;

        public Reply(int status, byte[] body) {
            this.status = status;
            this.body = body == null ? new byte[0] : body;
        }

        String text() {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    public static final class Voice {
        public final String id, name, info, preview;
        /** Da biblioteca: quem publicou (para adicionar à conta) e se já está na conta. */
        public final String ownerId;
        public final boolean added;

        Voice(String id, String name, String info, String preview, String ownerId, boolean added) {
            this.id = id;
            this.name = name;
            this.info = info;
            this.preview = preview;
            this.ownerId = ownerId;
            this.added = added;
        }

        public boolean fromLibrary() {
            return ownerId != null;
        }
    }

    public static final class Page {
        public final List<Voice> voices;
        public final boolean more;

        Page(List<Voice> voices, boolean more) {
            this.voices = voices;
            this.more = more;
        }
    }

    public static final class TtsException extends Exception {
        /** Chave errada ou sem permissão: precisa mudar nas configurações. */
        public final boolean keyProblem;

        TtsException(String message, boolean keyProblem) {
            super(message);
            this.keyProblem = keyProblem;
        }
    }

    // Rótulos das vozes em português (os outros ficam como vêm)
    private static final Map<String, String> LABELS = new HashMap<>();

    static {
        String[][] l = {
                {"female", "feminina"}, {"male", "masculina"}, {"neutral", "neutra"},
                {"young", "jovem"}, {"middle_aged", "meia-idade"}, {"middle aged", "meia-idade"}, {"old", "madura"},
                {"american", "americano"}, {"british", "britânico"}, {"australian", "australiano"}, {"irish", "irlandês"},
                {"scottish", "escocês"}, {"canadian", "canadense"}, {"english-swedish", "inglês-sueco"}, {"indian", "indiano"},
                {"african", "africano"}, {"south african", "sul-africano"}, {"new zealand", "neozelandês"}, {"standard", "padrão"},
        };
        for (String[] p : l) LABELS.put(p[0], p[1]);
    }

    private static String label(String v) {
        String s = v == null ? "" : v.trim();
        if (s.isEmpty() || "null".equals(s)) return "";
        String low = s.toLowerCase(Locale.ROOT);
        String k = low.replace('-', ' ').replace('_', ' ');
        if (LABELS.containsKey(low)) return LABELS.get(low);
        if (LABELS.containsKey(k)) return LABELS.get(k);
        if (LABELS.containsKey(k.replace(' ', '_'))) return LABELS.get(k.replace(' ', '_'));
        return s.replace('_', ' ');
    }

    static String info(String... parts) {
        Set<String> seen = new LinkedHashSet<>();
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            String l = label(p);
            if (l.isEmpty() || !seen.add(l.toLowerCase(Locale.ROOT))) continue;
            if (sb.length() > 0) sb.append(" · ");
            sb.append(l);
        }
        return sb.toString();
    }

    /** Texto falado: a frase sem formatação, numa linha. */
    public static String spokenText(String text) {
        return AiPrompts.oneLine(text);
    }

    /** Nome do arquivo do áudio: muda se a voz ou o texto mudarem (igual ao do computador). */
    public static String audioKey(String voiceId, String text) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256")
                    .digest((voiceId + "|" + MODEL + "|" + spokenText(text)).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 16; i++) sb.append(String.format(Locale.ROOT, "%02x", h[i]));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString((voiceId + "|" + text).hashCode());
        }
    }

    /** Caracteres que o Windows e o Android não aceitam em nomes de arquivo. */
    private static final String BAD_NAME_CHARS = "\\/:*?\"<>|";
    static final int NAME_MAX = 80;

    /**
     * Nome do arquivo do áudio de uma frase: o próprio texto (sem os caracteres proibidos, até 80
     * letras) e 8 letras do código da voz e do texto, por exemplo "Break a leg - 1a2b3c4d.mp3".
     * Igual ao do computador (audioFileName em desktop/main/tts.js).
     */
    public static String audioFileName(String voiceId, String text) {
        String spoken = spokenText(text);
        StringBuilder sb = new StringBuilder(spoken.length());
        for (int i = 0; i < spoken.length(); i++) {
            char c = spoken.charAt(i);
            sb.append(c < 32 || c == 127 || BAD_NAME_CHARS.indexOf(c) >= 0 ? ' ' : c);
        }
        String t = AiPrompts.oneLine(sb.toString());
        if (t.length() > NAME_MAX) {
            t = t.substring(0, NAME_MAX);
            int sp = t.lastIndexOf(' ');
            if (sp >= NAME_MAX / 2) t = t.substring(0, sp);
            if (!t.isEmpty() && Character.isHighSurrogate(t.charAt(t.length() - 1))) t = t.substring(0, t.length() - 1);
        }
        int a = 0, b = t.length();
        while (a < b && (t.charAt(a) == '.' || t.charAt(a) == ' ')) a++;
        while (b > a && (t.charAt(b - 1) == '.' || t.charAt(b - 1) == ' ')) b--;
        t = t.substring(a, b);
        return (t.isEmpty() ? "frase" : t) + " - " + audioKey(voiceId, text).substring(0, 8) + ".mp3";
    }

    /** Um áudio feito pelo app ("... - 1a2b3c4d.mp3"); os outros arquivos da pasta nunca são mexidos. */
    public static boolean isAudioFile(String name) {
        int n = name == null ? 0 : name.length();
        if (n < 15 || !name.endsWith(".mp3") || !name.startsWith(" - ", n - 15)) return false;
        for (int i = n - 12; i < n - 4; i++) {
            char c = name.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) return false;
        }
        return true;
    }

    /**
     * A chave como foi colada, sem o que vem junto sem querer: espaços, quebras de linha,
     * caracteres invisíveis e aspas nas pontas.
     */
    public static String cleanKey(String raw) {
        if (raw == null) return "";
        StringBuilder k = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            boolean invisible = (c >= '\u200B' && c <= '\u200D') || c == '\u2060' || c == '\uFEFF';
            if (!AiPrompts.isSpace(c) && !invisible) k.append(c);
        }
        String quotes = "\"'“”‘’`";
        int a = 0, z = k.length();
        while (a < z && quotes.indexOf(k.charAt(a)) >= 0) a++;
        while (z > a && quotes.indexOf(k.charAt(z - 1)) >= 0) z--;
        return k.substring(a, z);
    }

    // Nomes das permissões das chaves do ElevenLabs, como aparecem no site
    private static final Map<String, String> PERMISSIONS = new HashMap<>();

    static {
        PERMISSIONS.put("voices_read", "Voices (leitura)");
        PERMISSIONS.put("voices_write", "Voices (escrita)");
        PERMISSIONS.put("text_to_speech", "Text to Speech");
        PERMISSIONS.put("models_read", "Models (leitura)");
        PERMISSIONS.put("user_read", "User (leitura)");
    }

    /** A chave existe, mas falta uma permissão: diz qual e onde ativar. */
    static String permissionMessage(String msg) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)permissions?\\W+([a-z]+(?:_[a-z]+)+)").matcher(msg == null ? "" : msg);
        String name = m.find() ? m.group(1).toLowerCase(Locale.ROOT) : "";
        String which = name.isEmpty() ? "uma permissão que o app precisa"
                : "a permissão " + (PERMISSIONS.containsKey(name) ? PERMISSIONS.get(name) : name);
        return "A chave do ElevenLabs foi reconhecida, mas não tem " + which + ". No site do ElevenLabs, em Developers → API Keys, "
                + "edite a chave e ative Text to Speech e Voices (leitura e escrita), ou crie uma chave sem restrição (“Restrict key” desligado).";
    }

    /** Mensagem em português a partir da resposta de erro do ElevenLabs. */
    static TtsException errorFrom(int status, String body) {
        Object detail = null;
        try {
            detail = new JSONObject(body).opt("detail");
        } catch (JSONException | NullPointerException e) {
            detail = null;
        }
        String code = "", msg = "";
        if (detail instanceof JSONObject) {
            JSONObject d = (JSONObject) detail;
            code = d.optString("status", d.optString("code", ""));
            msg = d.optString("message", "");
        } else if (detail instanceof JSONArray) {
            JSONObject first = ((JSONArray) detail).optJSONObject(0);
            msg = first == null ? "" : first.optString("msg", "");
        } else if (detail instanceof String) {
            msg = (String) detail;
        }
        String low = msg.toLowerCase(Locale.ROOT);
        if ("quota_exceeded".equals(code) || low.contains("quota") || low.matches("(?s).*credits? (remaining|left).*")) {
            return new TtsException("Os créditos do ElevenLabs acabaram. Eles voltam no começo do próximo ciclo do seu plano.", false);
        }
        if ("missing_permissions".equals(code) || low.matches("(?s).*(missing.{0,40}permission|permission.{0,40}(missing|required|denied|not allowed)).*")) {
            return new TtsException(permissionMessage(msg), true);
        }
        if ("invalid_api_key".equals(code) || (status == 401 && code.isEmpty())) {
            return new TtsException("O ElevenLabs recusou a chave" + (msg.isEmpty() ? "" : " (“" + msg + "”)") + ". Confira se ela foi copiada inteira, sem faltar letras.", true);
        }
        if ("voice_not_found".equals(code) || (status == 404 && low.contains("voice"))) {
            return new TtsException("Essa voz não está mais na sua conta do ElevenLabs. Escolha outra nas configurações.", false);
        }
        if (code.toLowerCase(Locale.ROOT).contains("free") || low.matches("(?s).*free (users|tier|plan).*")) {
            return new TtsException("Essa voz não funciona no plano grátis do ElevenLabs. Use uma das vozes padrão ou um plano pago.", false);
        }
        if (status == 429) return new TtsException("O ElevenLabs está ocupado ou recebeu pedidos demais. Tente de novo em instantes.", false);
        if (status >= 500) return new TtsException("O ElevenLabs está com problemas agora. Tente de novo mais tarde.", false);
        return new TtsException(msg.isEmpty() ? "O ElevenLabs respondeu com erro " + status + "." : "ElevenLabs: " + msg, status == 401);
    }

    private static Reply call(Http h, String key, String method, String pathAndQuery, String body) throws TtsException {
        if (key == null || key.trim().isEmpty()) throw new TtsException("Coloque a chave do ElevenLabs nas configurações.", true);
        Reply r;
        try {
            r = h.send(method, API + pathAndQuery, key.trim(), body);
        } catch (IOException e) {
            throw new TtsException("Sem conexão com o ElevenLabs.", false);
        }
        if (r.status < 200 || r.status >= 300) throw errorFrom(r.status, r.text());
        return r;
    }

    private static JSONObject json(Reply r) throws TtsException {
        try {
            return new JSONObject(r.text());
        } catch (JSONException e) {
            throw new TtsException("Resposta estranha do ElevenLabs. Tente de novo.", false);
        }
    }

    private static String str(JSONObject o, String k) {
        return o.isNull(k) ? "" : o.optString(k, "");
    }

    /** Vozes da conta (inclui as vozes padrão do ElevenLabs e as que você adicionou da biblioteca). */
    public static List<Voice> listVoices(Http h, String key) throws TtsException {
        List<Voice> out = new ArrayList<>();
        String token = "";
        for (int page = 0; page < 10; page++) {
            String q = "/v2/voices?page_size=100&include_total_count=false" + (token.isEmpty() ? "" : "&next_page_token=" + Uri.encode(token));
            JSONObject r = json(call(h, key, "GET", q, null));
            JSONArray arr = r.optJSONArray("voices");
            for (int i = 0; arr != null && i < arr.length(); i++) {
                JSONObject v = arr.optJSONObject(i);
                if (v == null || str(v, "voice_id").isEmpty()) continue;
                JSONObject l = v.optJSONObject("labels");
                if (l == null) l = new JSONObject();
                String desc = str(l, "descriptive").isEmpty() ? str(l, "description") : str(l, "descriptive");
                out.add(new Voice(str(v, "voice_id"), str(v, "name").isEmpty() ? "Sem nome" : str(v, "name"),
                        info(str(l, "gender"), str(l, "age"), str(l, "accent"), desc, str(l, "use_case")),
                        str(v, "preview_url"), null, true));
            }
            token = r.optBoolean("has_more", false) ? str(r, "next_page_token") : "";
            if (token.isEmpty()) break;
        }
        return out;
    }

    /** Busca na biblioteca de vozes do ElevenLabs (vozes da comunidade), só em inglês. */
    public static Page searchLibrary(Http h, String key, String query, int page) throws TtsException {
        StringBuilder q = new StringBuilder("/v1/shared-voices?page_size=30&language=en&page=").append(Math.max(0, page));
        String s = query == null ? "" : query.trim();
        if (!s.isEmpty()) q.append("&search=").append(Uri.encode(s));
        JSONObject r = json(call(h, key, "GET", q.toString(), null));
        List<Voice> out = new ArrayList<>();
        JSONArray arr = r.optJSONArray("voices");
        for (int i = 0; arr != null && i < arr.length(); i++) {
            JSONObject v = arr.optJSONObject(i);
            if (v == null || str(v, "voice_id").isEmpty() || str(v, "public_owner_id").isEmpty()) continue;
            out.add(new Voice(str(v, "voice_id"), str(v, "name").isEmpty() ? "Sem nome" : str(v, "name"),
                    info(str(v, "gender"), str(v, "age"), str(v, "accent"), str(v, "descriptive"), str(v, "use_case")),
                    str(v, "preview_url"), str(v, "public_owner_id"), v.optBoolean("is_added_by_user", false)));
        }
        return new Page(out, r.optBoolean("has_more", false));
    }

    /** Adiciona uma voz da biblioteca à conta; devolve o id dela para usar no áudio. */
    public static String addLibraryVoice(Http h, String key, String ownerId, String voiceId, String name) throws TtsException {
        String n = name == null || name.isEmpty() ? "Voz da biblioteca" : name;
        if (n.length() > 100) n = n.substring(0, 100);
        String body;
        try {
            body = new JSONObject().put("new_name", n).toString();
        } catch (JSONException e) {
            throw new TtsException("Nome de voz inválido.", false);
        }
        JSONObject r = json(call(h, key, "POST", "/v1/voices/add/" + Uri.encode(ownerId) + "/" + Uri.encode(voiceId), body));
        String id = str(r, "voice_id");
        return id.isEmpty() ? voiceId : id;
    }

    /** Gera o áudio (mp3) de um texto. */
    public static byte[] speak(Http h, String key, String voiceId, String text) throws TtsException {
        String t = spokenText(text);
        if (t.isEmpty()) throw new TtsException("A frase está vazia.", false);
        if (voiceId == null || voiceId.isEmpty()) throw new TtsException("Escolha uma voz nas configurações.", false);
        String body;
        try {
            body = new JSONObject().put("text", t).put("model_id", MODEL).toString();
        } catch (JSONException e) {
            throw new TtsException("A frase está vazia.", false);
        }
        Reply r = call(h, key, "POST", "/v1/text-to-speech/" + Uri.encode(voiceId) + "?output_format=" + FORMAT, body);
        if (r.body.length == 0) throw new TtsException("O ElevenLabs mandou um áudio vazio. Tente de novo.", false);
        return r.body;
    }

    /** Áudio com o tempo de cada letra (função de teste "Destacar a palavra falada"). */
    public static final class Timed {
        public final byte[] audio;
        /** {characters, character_start_times_seconds, character_end_times_seconds}, ou null. */
        public final JSONObject alignment;

        Timed(byte[] audio, JSONObject alignment) {
            this.audio = audio;
            this.alignment = alignment;
        }
    }

    /** Gera o áudio junto com o tempo de cada letra (o mesmo áudio, com o alinhamento do ElevenLabs). */
    public static Timed speakWithTimes(Http h, String key, String voiceId, String text) throws TtsException {
        String t = spokenText(text);
        if (t.isEmpty()) throw new TtsException("A frase está vazia.", false);
        if (voiceId == null || voiceId.isEmpty()) throw new TtsException("Escolha uma voz nas configurações.", false);
        String body;
        try {
            body = new JSONObject().put("text", t).put("model_id", MODEL).toString();
        } catch (JSONException e) {
            throw new TtsException("A frase está vazia.", false);
        }
        Reply r = call(h, key, "POST", "/v1/text-to-speech/" + Uri.encode(voiceId) + "/with-timestamps?output_format=" + FORMAT, body);
        JSONObject o = json(r);
        byte[] audio;
        try {
            audio = android.util.Base64.decode(o.optString("audio_base64", ""), android.util.Base64.DEFAULT);
        } catch (IllegalArgumentException e) {
            audio = new byte[0];
        }
        if (audio.length == 0) throw new TtsException("O ElevenLabs mandou um áudio vazio. Tente de novo.", false);
        JSONObject al = o.optJSONObject("alignment");
        if (al == null) al = o.optJSONObject("normalized_alignment");
        return new Timed(audio, al);
    }

    /** Prévia de uma voz (o mp3 de exemplo que o ElevenLabs guarda). Só endereços https conhecidos. */
    public static byte[] fetchPreview(Http h, String url) throws TtsException {
        Uri u = Uri.parse(url == null ? "" : url);
        String host = u.getHost() == null ? "" : u.getHost();
        boolean ok = false;
        for (String allowed : new String[]{"storage.googleapis.com", "elevenlabs.io"}) {
            if (host.equals(allowed) || host.endsWith("." + allowed)) ok = true;
        }
        if (!"https".equals(u.getScheme()) || !ok) throw new TtsException("Prévia indisponível.", false);
        Reply r;
        try {
            r = h.send("GET", url, null, null);
        } catch (IOException e) {
            throw new TtsException("Sem conexão para tocar a prévia.", false);
        }
        if (r.status < 200 || r.status >= 300 || r.body.length == 0 || r.body.length > 5 * 1024 * 1024) {
            throw new TtsException("Prévia indisponível.", false);
        }
        return r.body;
    }

    /** O transporte de verdade: HTTPS com HttpURLConnection. */
    public static final class HttpTransport implements Http {
        @Override
        public Reply send(String method, String url, String key, String jsonBody) throws IOException {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            try {
                c.setRequestMethod(method);
                c.setConnectTimeout(TIMEOUT_MS);
                c.setReadTimeout(TIMEOUT_MS);
                c.setUseCaches(false);
                if (key != null) c.setRequestProperty("xi-api-key", key);
                if (jsonBody != null) {
                    byte[] out = jsonBody.getBytes(StandardCharsets.UTF_8);
                    c.setDoOutput(true);
                    c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                    c.setFixedLengthStreamingMode(out.length);
                    try (OutputStream os = c.getOutputStream()) {
                        os.write(out);
                    }
                }
                int status = c.getResponseCode();
                InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
                return new Reply(status, read(in));
            } finally {
                c.disconnect();
            }
        }

        private static byte[] read(InputStream in) throws IOException {
            if (in == null) return new byte[0];
            try (InputStream is = in) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = is.read(buf)) > 0) {
                    bo.write(buf, 0, n);
                    if (bo.size() > 10 * 1024 * 1024) throw new IOException("Resposta grande demais");
                }
                return bo.toByteArray();
            }
        }
    }
}
