package com.rascunhodefrases.app;

import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ElevenLabs de mentira para os testes, com as mesmas vozes e respostas do teste do computador
 * (desktop/test/fake-eleven.mjs).
 */
final class FakeEleven implements ElevenLabs.Http {
    static final String KEY = "sk_teste_elevenlabs";
    /** Uma chave de verdade, mas criada sem a permissão Voices (as chaves do ElevenLabs vêm restritas). */
    static final String NO_VOICES_KEY = "sk_teste_sem_permissao_voices";

    static final class Call {
        final String method, path, query, body;

        Call(String method, String path, String query, String body) {
            this.method = method;
            this.path = path;
            this.query = query;
            this.body = body;
        }

        String param(String name) {
            return Uri.parse("https://x/?" + (query == null ? "" : query)).getQueryParameter(name);
        }
    }

    final List<Call> calls = new ArrayList<>();
    /** Espera antes de responder (para ver o progresso na tela). */
    volatile long delayMs = 0;

    static byte[] fakeMp3() {
        byte[] b = new byte[2048];
        b[0] = 'I';
        b[1] = 'D';
        b[2] = '3';
        return b;
    }

    private static ElevenLabs.Reply json(int status, String body) {
        return new ElevenLabs.Reply(status, body.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public synchronized ElevenLabs.Reply send(String method, String url, String key, String jsonBody) {
        Uri u = Uri.parse(url);
        calls.add(new Call(method, u.getPath(), u.getEncodedQuery(), jsonBody));
        if (delayMs > 0) {
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        try {
            if ("storage.googleapis.com".equals(u.getHost())) return new ElevenLabs.Reply(200, fakeMp3());
            if (NO_VOICES_KEY.equals(key) && u.getPath().contains("voices")) {
                return json(401, "{\"detail\":{\"status\":\"missing_permissions\",\"message\":\"The API key you used is missing the permission voices_read to execute this operation.\"}}");
            }
            if (!KEY.equals(key) && !NO_VOICES_KEY.equals(key)) return json(401, "{\"detail\":{\"status\":\"invalid_api_key\",\"message\":\"Invalid API key\"}}");
            String path = u.getPath();
            if ("/v2/voices".equals(path)) {
                JSONArray v = new JSONArray()
                        .put(new JSONObject().put("voice_id", "voz-sarah").put("name", "Sarah").put("category", "premade")
                                .put("labels", new JSONObject().put("accent", "american").put("gender", "female").put("age", "young").put("descriptive", "confident").put("use_case", "entertainment_tv"))
                                .put("preview_url", "https://storage.googleapis.com/eleven-public-prod/teste/sarah.mp3"))
                        .put(new JSONObject().put("voice_id", "voz-george").put("name", "George").put("category", "premade")
                                .put("labels", new JSONObject().put("accent", "british").put("gender", "male").put("age", "middle_aged").put("descriptive", "warm").put("use_case", "narrative_story"))
                                .put("preview_url", "https://storage.googleapis.com/eleven-public-prod/teste/george.mp3"));
                return json(200, new JSONObject().put("voices", v).put("has_more", false).put("next_page_token", JSONObject.NULL).toString());
            }
            if ("/v1/shared-voices".equals(path)) {
                String q = u.getQueryParameter("search");
                q = q == null ? "" : q.toLowerCase();
                JSONArray all = new JSONArray()
                        .put(new JSONObject().put("public_owner_id", "dono-1").put("voice_id", "lib-maya").put("name", "Maya - calm teacher").put("accent", "american").put("gender", "female").put("age", "young").put("descriptive", "calm").put("use_case", "informative_educational").put("language", "en").put("preview_url", "https://storage.googleapis.com/eleven-public-prod/teste/maya.mp3").put("free_users_allowed", true).put("is_added_by_user", false))
                        .put(new JSONObject().put("public_owner_id", "dono-2").put("voice_id", "lib-oliver").put("name", "Oliver").put("accent", "australian").put("gender", "male").put("age", "old").put("descriptive", "deep").put("use_case", "narrative_story").put("language", "en").put("preview_url", "https://storage.googleapis.com/eleven-public-prod/teste/oliver.mp3").put("free_users_allowed", false).put("is_added_by_user", false));
                JSONArray out = new JSONArray();
                for (int i = 0; i < all.length(); i++) {
                    JSONObject v = all.getJSONObject(i);
                    if (q.isEmpty() || v.getString("name").toLowerCase().contains(q) || v.getString("descriptive").contains(q)) out.put(v);
                }
                return json(200, new JSONObject().put("voices", out).put("has_more", false).toString());
            }
            Matcher add = Pattern.compile("^/v1/voices/add/([^/]+)/([^/]+)$").matcher(path);
            if (add.matches() && "POST".equals(method)) return json(200, new JSONObject().put("voice_id", add.group(2) + "-na-conta").toString());
            // Com o tempo de cada letra (função "Destacar a palavra falada"): o áudio em base64 e o alinhamento
            if (path.startsWith("/v1/text-to-speech/") && path.endsWith("/with-timestamps") && "POST".equals(method)) {
                String text = new JSONObject(jsonBody == null ? "{}" : jsonBody).optString("text");
                if (text.isEmpty()) return json(422, "{\"detail\":[{\"msg\":\"text is required\"}]}");
                JSONArray chars = new JSONArray(), st = new JSONArray(), en = new JSONArray();
                int n = text.length();
                double step = 1.4 / n;
                for (int i = 0; i < n; i++) {
                    chars.put(String.valueOf(text.charAt(i)));
                    st.put(Math.round(i * step * 1000) / 1000.0);
                    en.put(Math.round((i + 1) * step * 1000) / 1000.0);
                }
                JSONObject al = new JSONObject().put("characters", chars).put("character_start_times_seconds", st).put("character_end_times_seconds", en);
                String b64 = android.util.Base64.encodeToString(fakeMp3(), android.util.Base64.NO_WRAP);
                return json(200, new JSONObject().put("audio_base64", b64).put("alignment", al).put("normalized_alignment", al).toString());
            }
            if (path.startsWith("/v1/text-to-speech/") && "POST".equals(method)) {
                JSONObject body = new JSONObject(jsonBody == null ? "{}" : jsonBody);
                if (body.optString("text").isEmpty()) return json(422, "{\"detail\":[{\"msg\":\"text is required\"}]}");
                if (body.optString("text").toLowerCase().contains("quota")) {
                    return json(401, "{\"detail\":{\"status\":\"quota_exceeded\",\"message\":\"This request exceeds your quota.\"}}");
                }
                return new ElevenLabs.Reply(200, fakeMp3());
            }
            return json(404, "{\"detail\":{\"status\":\"not_found\",\"message\":\"Not found\"}}");
        } catch (org.json.JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    synchronized Call last() {
        return calls.get(calls.size() - 1);
    }

    synchronized int count(String pathPrefix) {
        int n = 0;
        for (Call c : calls) if (c.path.startsWith(pathPrefix)) n++;
        return n;
    }
}
