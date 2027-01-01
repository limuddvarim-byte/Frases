package com.rascunhodefrases.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import org.json.JSONException;
import org.json.JSONObject;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Configurações do app. O PIN e a chave da API ficam num arquivo separado que não vai para backups. */
public final class Prefs {
    private static Prefs instance;

    private final SharedPreferences s;
    private final SharedPreferences secure;

    public static synchronized Prefs get(Context c) {
        if (instance == null) instance = new Prefs(c.getApplicationContext());
        return instance;
    }

    private Prefs(Context c) {
        this(c, "settings", "secure");
    }

    private Prefs(Context c, String settingsName, String secureName) {
        s = c.getSharedPreferences(settingsName, Context.MODE_PRIVATE);
        secure = c.getSharedPreferences(secureName, Context.MODE_PRIVATE);
    }

    /** Para os testes: configurações separadas, como se fosse outro aparelho. */
    static Prefs forTest(Context c, String name) {
        return new Prefs(c.getApplicationContext(), name + "_settings", name + "_secure");
    }

    // Meta diária (sincronizada com os outros aparelhos)
    public int dailyGoal() {
        return s.getInt("daily_goal", 10);
    }

    public void setDailyGoal(int v) {
        int goal = cleanGoal(v);
        if (goal == dailyGoal()) return;
        SharedPreferences.Editor e = s.edit().putInt("daily_goal", goal);
        touch(e, GOAL);
        e.apply();
    }

    private static int cleanGoal(double v) {
        if (Double.isNaN(v) || v == 0) v = 10;
        return (int) Math.max(1, Math.min(100, Math.round(v)));
    }

    // ---------- Zerar contadores (sincronizado) ----------
    // Nada é apagado: guarda a hora do "zerar" e os contadores só contam o que veio depois.

    /** Hora do último "zerar hoje" (0 = nunca). */
    public long dayResetAt() {
        return s.getLong("day_reset_at", 0);
    }

    /** Hora do último "zerar todos os tempos" (0 = nunca). Também zera o dia. */
    public long allResetAt() {
        return s.getLong("all_reset_at", 0);
    }

    /** Início da contagem de hoje: meia-noite ou o último "zerar", o que for mais tarde. */
    public long todayFrom(long midnight) {
        return Math.max(midnight, Math.max(dayResetAt(), allResetAt()));
    }

    public void resetCounters(boolean allTime) {
        String id = allTime ? ALL_RESET : DAY_RESET;
        String key = allTime ? "all_reset_at" : "day_reset_at";
        long v = Math.max(System.currentTimeMillis(), s.getLong(key, 0) + 1);
        SharedPreferences.Editor e = s.edit().putLong(key, v);
        touch(e, id);
        e.apply();
    }

    // ---------- Configurações sincronizadas ----------

    static final String GOAL = "goal", DAY_RESET = "dayReset", ALL_RESET = "allReset";
    private static final String[] SYNCED = {GOAL, DAY_RESET, ALL_RESET};

    private long syncedModified(String id) {
        return s.getLong("sync_" + id + "_modified", 0);
    }

    /** Marca a mudança para ir ao servidor. A hora sempre cresce, mesmo se o relógio voltar. */
    private void touch(SharedPreferences.Editor e, String id) {
        long m = Math.max(System.currentTimeMillis(), syncedModified(id) + 1);
        e.putLong("sync_" + id + "_modified", m).putBoolean("sync_" + id + "_dirty", true);
    }

    private long syncedValue(String id) {
        switch (id) {
            case GOAL:
                return dailyGoal();
            case DAY_RESET:
                return dayResetAt();
            default:
                return allResetAt();
        }
    }

    /** Configurações que mudaram aqui e ainda não foram para o servidor. */
    public List<JSONObject> dirtySettingRecords() {
        List<JSONObject> out = new ArrayList<>();
        for (String id : SYNCED) {
            if (!s.getBoolean("sync_" + id + "_dirty", false)) continue;
            try {
                out.add(new JSONObject()
                        .put("id", id)
                        .put("kind", "setting")
                        .put("modified", syncedModified(id))
                        .put("data", new JSONObject().put("value", syncedValue(id))));
            } catch (JSONException ignored) {
                // Não acontece: só números
            }
        }
        return out;
    }

    public void markSettingClean(String id, long modified) {
        if (syncedModified(id) == modified) s.edit().putBoolean("sync_" + id + "_dirty", false).apply();
    }

    public void markAllSettingsDirty() {
        SharedPreferences.Editor e = s.edit();
        for (String id : SYNCED) if (syncedModified(id) > 0) e.putBoolean("sync_" + id + "_dirty", true);
        e.apply();
    }

    /** Aplica uma configuração vinda de outro aparelho; a mais nova vence. Devolve true se mudou algo. */
    public boolean applyRemoteSetting(String id, long modified, JSONObject data) {
        boolean known = false;
        for (String k : SYNCED) known |= k.equals(id);
        if (!known || data == null || syncedModified(id) > modified) return false;
        SharedPreferences.Editor e = s.edit();
        boolean changed;
        if (GOAL.equals(id)) {
            int v = cleanGoal(data.optDouble("value", 10));
            changed = v != dailyGoal();
            e.putInt("daily_goal", v);
        } else {
            String key = DAY_RESET.equals(id) ? "day_reset_at" : "all_reset_at";
            long v = Math.max(0, Math.round(data.optDouble("value", 0)));
            changed = v != s.getLong(key, 0);
            e.putLong(key, v);
        }
        e.putLong("sync_" + id + "_modified", modified).putBoolean("sync_" + id + "_dirty", false).apply();
        return changed;
    }

    // ---------- Sincronização: servidor e código ----------
    // O código fica no arquivo "secure", que não vai para backups. O andamento (seq) também:
    // assim um backup restaurado em outro celular sempre começa a sincronização do zero.

    /** Endereço do servidor: o padrão do app, a não ser que a pessoa tenha colocado outro. */
    public String syncUrl() {
        String url = s.getString("sync_url", "");
        return url.isEmpty() ? SyncClient.DEFAULT_URL : url;
    }

    public String syncCode() {
        return secure.getString("sync_code", "");
    }

    public boolean syncOn() {
        return !syncUrl().isEmpty() && !syncCode().isEmpty();
    }

    /**
     * Guarda o servidor e o código. Endereço vazio = servidor padrão; código vazio = desligada.
     * Devolve true se mudou (aí tudo precisa ir de novo).
     */
    public boolean setSyncConfig(String url, String code) {
        url = url == null || url.isEmpty() ? SyncClient.DEFAULT_URL : url;
        code = code == null ? "" : code;
        boolean changed = !url.equals(syncUrl()) || !code.equals(syncCode());
        // O padrão não fica gravado: se um dia ele mudar numa versão nova, o app acompanha
        if (url.equals(SyncClient.DEFAULT_URL)) s.edit().remove("sync_url").apply();
        else s.edit().putString("sync_url", url).apply();
        SharedPreferences.Editor e = secure.edit().putString("sync_code", code);
        if (changed) e.putLong("sync_last_seq", 0).putLong("sync_last_at", 0).remove("sync_error");
        e.apply();
        return changed;
    }

    public long syncLastSeq() {
        return secure.getLong("sync_last_seq", 0);
    }

    public void setSyncLastSeq(long seq) {
        secure.edit().putLong("sync_last_seq", seq).apply();
    }

    public long syncLastAt() {
        return secure.getLong("sync_last_at", 0);
    }

    public String syncError() {
        return secure.getString("sync_error", "");
    }

    /** Fim de uma rodada: hora (se deu certo) e a mensagem de erro (vazia se deu certo). */
    public void setSyncResult(long at, String error) {
        SharedPreferences.Editor e = secure.edit();
        if (error == null || error.isEmpty()) e.putLong("sync_last_at", at).remove("sync_error");
        else e.putString("sync_error", error);
        e.apply();
    }

    // IA
    public boolean aiEnabled() {
        return s.getBoolean("ai_enabled", true);
    }

    public void setAiEnabled(boolean v) {
        s.edit().putBoolean("ai_enabled", v).apply();
    }

    /** Corrige no próprio celular: quando a pessoa escolheu, ou sem a chave da OpenAI. */
    public boolean fixOffline() {
        return s.getBoolean("offline_fix", false) || !hasGptKey();
    }

    public void setOfflineFix(boolean v) {
        s.edit().putBoolean("offline_fix", v).apply();
    }

    // ChatGPT (API da OpenAI): chave (criptografada, fora dos backups), tradução e consumo de tokens

    /** Chave da API da OpenAI. A chave da Anthropic das versões antigas ("api_key") não vale mais. */
    public String gptKey() {
        String enc = secure.getString("openai_key", null);
        return enc == null ? null : SecretStore.decrypt(enc);
    }

    public boolean hasGptKey() {
        String k = gptKey();
        return k != null && !k.trim().isEmpty();
    }

    /** Chave vazia apaga a chave e desliga a tradução. Também apaga a chave antiga da Anthropic. */
    public boolean setGptKey(String key) {
        if (key == null || key.trim().isEmpty()) {
            secure.edit().remove("openai_key").remove("api_key").apply();
            s.edit().putBoolean("translate_enabled", false).putBoolean("define_enabled", false).putBoolean("parts_enabled", false).apply();
            return true;
        }
        String enc = SecretStore.encrypt(key.trim());
        if (enc == null) return false;
        secure.edit().putString("openai_key", enc).remove("api_key").apply();
        return true;
    }

    /** Botão "Traduzir" na lista (só com a chave). */
    public boolean translateEnabled() {
        return s.getBoolean("translate_enabled", false);
    }

    public void setTranslateEnabled(boolean v) {
        boolean on = v && hasGptKey();
        android.content.SharedPreferences.Editor e = s.edit().putBoolean("translate_enabled", on);
        // Sem tradução, sem o Identificador de expressões e sem a tradução automática
        if (!on) e.putBoolean("expr_enabled", false).putBoolean("translate_auto", false);
        e.apply();
    }

    /** Tradução linha a linha automática: toda frase nova já vai para o ChatGPT ao salvar. */
    public boolean translateAuto() {
        return s.getBoolean("translate_auto", false) && translateOn();
    }

    /** Ligar a automática liga a tradução linha a linha (o botão e as traduções embaixo das frases). */
    public void setTranslateAuto(boolean v) {
        boolean on = v && hasGptKey();
        android.content.SharedPreferences.Editor e = s.edit().putBoolean("translate_auto", on);
        if (on) e.putBoolean("translate_enabled", true).putBoolean("define_enabled", false).putBoolean("parts_enabled", false);
        e.apply();
    }

    /** Definição em inglês: as frases novas vêm com o "How to understand", no lugar da tradução em português. */
    public boolean defineOn() {
        return s.getBoolean("define_enabled", false) && hasGptKey();
    }

    /** Ligar a definição desliga a tradução automática para o português. */
    public void setDefineEnabled(boolean v) {
        boolean on = v && hasGptKey();
        android.content.SharedPreferences.Editor e = s.edit().putBoolean("define_enabled", on);
        if (on) e.putBoolean("translate_auto", false).putBoolean("parts_enabled", false);
        e.apply();
    }

    /** Explicar estrutura em partes: as frases novas vêm com cada termo, expressão e colocação explicados em inglês. */
    public boolean partsOn() {
        return s.getBoolean("parts_enabled", false) && hasGptKey();
    }

    /** Só um jeito de explicar as frases novas de cada vez. */
    public void setPartsEnabled(boolean v) {
        boolean on = v && hasGptKey();
        android.content.SharedPreferences.Editor e = s.edit().putBoolean("parts_enabled", on);
        if (on) e.putBoolean("translate_auto", false).putBoolean("define_enabled", false);
        e.apply();
    }

    /** O jeito de explicar que está ligado para as frases sem nada: GptJobs.PARTS, DEF ou TR. */
    public int explainKind() {
        return partsOn() ? GptJobs.PARTS : defineOn() ? GptJobs.DEF : GptJobs.TR;
    }

    /** As frases novas vão sozinhas para o ChatGPT: com a tradução, a definição em inglês ou a estrutura em partes. */
    public boolean explainNew() {
        return translateAuto() || explainKind() != GptJobs.TR;
    }

    /** As frases novas que ainda esperam a tradução automática: número da frase → respostas erradas. */
    java.util.LinkedHashMap<Long, Integer> autoQueue() {
        java.util.LinkedHashMap<Long, Integer> q = new java.util.LinkedHashMap<>();
        for (String x : s.getString("auto_queue", "").split(",")) {
            String[] p = x.split(":");
            try {
                if (p.length == 2) q.put(Long.parseLong(p[0]), Integer.parseInt(p[1]));
            } catch (NumberFormatException ignored) {
                // estragado: fica sem esta
            }
        }
        return q;
    }

    void setAutoQueue(java.util.Map<Long, Integer> q) {
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<Long, Integer> e : q.entrySet()) sb.append(sb.length() > 0 ? "," : "").append(e.getKey()).append(':').append(e.getValue());
        s.edit().putString("auto_queue", sb.toString()).apply();
    }

    /** Último envio ao Anki: uid da frase → [resumo do card, hora]. */
    org.json.JSONObject ankiSent() {
        try {
            return new org.json.JSONObject(s.getString("anki_sent", "{}"));
        } catch (org.json.JSONException e) {
            return new org.json.JSONObject();
        }
    }

    /** Baralhos do Anki já usados aqui: o primeiro é o do último envio. */
    java.util.List<String> ankiDecks() {
        java.util.List<String> out = new java.util.ArrayList<>();
        try {
            org.json.JSONArray a = new org.json.JSONArray(s.getString("anki_decks", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (org.json.JSONException e) {
            // nenhum
        }
        return out;
    }

    void useAnkiDeck(String name) {
        java.util.List<String> l = ankiDecks();
        l.remove(name);
        l.add(0, name);
        s.edit().putString("anki_decks", new org.json.JSONArray(l.subList(0, Math.min(12, l.size()))).toString()).apply();
    }

    void setAnkiSent(org.json.JSONObject o) {
        s.edit().putString("anki_sent", o.toString()).apply();
    }

    public boolean translateOn() {
        return translateEnabled() && hasGptKey();
    }

    // Identificador de expressões e Selecionador de contexto: só um dos dois fica ligado.

    /** Identificador de expressões: sublinha as expressões da tradução linha a linha (inglês e português). */
    public boolean exprOn() {
        return s.getBoolean("expr_enabled", false) && translateOn();
    }

    /** Ligar o Identificador desliga o Selecionador e liga a tradução linha a linha. */
    public void setExprEnabled(boolean v) {
        boolean on = v && hasGptKey();
        android.content.SharedPreferences.Editor e = s.edit().putBoolean("expr_enabled", on);
        if (on) e.putBoolean("ctx_enabled", false).putBoolean("translate_enabled", true);
        e.apply();
    }

    /** Selecionador de contexto: selecionar parte da frase e "Entender significado". */
    public boolean ctxOn() {
        return s.getBoolean("ctx_enabled", false) && hasGptKey();
    }

    /** Ligar o Selecionador desliga o Identificador. */
    public void setCtxEnabled(boolean v) {
        boolean on = v && hasGptKey();
        android.content.SharedPreferences.Editor e = s.edit().putBoolean("ctx_enabled", on);
        if (on) e.putBoolean("expr_enabled", false);
        e.apply();
    }

    /** Idioma do "Entender significado": "pt" (tradução e explicação) ou "en" (só a explicação, em inglês). */
    public String ctxLang() {
        return Gpt.explainLang(s.getString("ctx_lang", "pt"));
    }

    public void setCtxLang(String lang) {
        s.edit().putString("ctx_lang", Gpt.explainLang(lang)).apply();
    }

    /** Nível de inglês (A1 a C2): as traduções e as explicações do ChatGPT seguem o nível. */
    public String level() {
        return Gpt.cleanLevel(s.getString("level", "A1"));
    }

    public void setLevel(String level) {
        s.edit().putString("level", Gpt.cleanLevel(level)).apply();
    }

    // Gerador de exemplos de uso (botão ao lado de "Frases"): destaque e cor dos exemplos e a última quantidade

    public boolean examplesOn() {
        return s.getBoolean("examples_enabled", false) && hasGptKey();
    }

    public void setExamplesEnabled(boolean v) {
        s.edit().putBoolean("examples_enabled", v && hasGptKey()).apply();
    }

    /** "u" (sublinhado) ou "b" (negrito). */
    public String examplesMark() {
        return Examples.mark(s.getString("examples_mark", "u"));
    }

    public void setExamplesMark(String v) {
        s.edit().putString("examples_mark", Examples.mark(v)).apply();
    }

    /** Chave da cor dos exemplos (Examples.COLORS); a padrão é o azul do app. */
    public String examplesColor() {
        return Examples.colorValue(s.getString("examples_color", "blue"));
    }

    public void setExamplesColor(String v) {
        s.edit().putString("examples_color", Examples.colorValue(v)).apply();
    }

    public int examplesCount() {
        return Examples.clampCount(s.getInt("examples_count", Examples.DEFAULT));
    }

    public void setExamplesCount(int n) {
        s.edit().putInt("examples_count", Examples.clampCount(n)).apply();
    }

    /** Consumo do ChatGPT neste celular: tokens, dólares (preço do gpt-6-luna) e frases traduzidas. */
    public static final class GptUsage {
        public final long input, cached, output, calls, phrases, since;
        public final double cost, phrasesCost;

        GptUsage(long input, long cached, long output, double cost, long calls, long phrases, double phrasesCost, long since) {
            this.input = input;
            this.cached = cached;
            this.output = output;
            this.cost = cost;
            this.calls = calls;
            this.phrases = phrases;
            this.phrasesCost = phrasesCost;
            this.since = since;
        }

        public long tokens() {
            return input + output;
        }
    }

    private double dbl(String k) {
        return Double.longBitsToDouble(s.getLong(k, Double.doubleToLongBits(0)));
    }

    public GptUsage gptUsage() {
        return new GptUsage(s.getLong("gpt_in", 0), s.getLong("gpt_cached", 0), s.getLong("gpt_out", 0), dbl("gpt_cost"),
                s.getLong("gpt_calls", 0), s.getLong("gpt_phrases", 0), dbl("gpt_phrases_cost"), s.getLong("gpt_since", 0));
    }

    /** Soma os tokens de um pedido (e desconta do saldo informado). */
    public synchronized void addGptUsage(OpenAi.Usage u, long now) {
        double cost = u.cost();
        SharedPreferences.Editor e = s.edit()
                .putLong("gpt_in", s.getLong("gpt_in", 0) + u.input)
                .putLong("gpt_cached", s.getLong("gpt_cached", 0) + u.cached)
                .putLong("gpt_out", s.getLong("gpt_out", 0) + u.output)
                .putLong("gpt_cost", Double.doubleToLongBits(dbl("gpt_cost") + cost))
                .putLong("gpt_calls", s.getLong("gpt_calls", 0) + 1);
        if (s.getLong("gpt_since", 0) == 0) e.putLong("gpt_since", now);
        if (gptBalance() > 0) e.putLong("gpt_balance_used", Double.doubleToLongBits(dbl("gpt_balance_used") + cost));
        e.apply();
    }

    /** Frases traduzidas e quanto custaram (para estimar quantas mais o saldo traduz). */
    public synchronized void countTranslated(int phrases, double cost) {
        s.edit().putLong("gpt_phrases", s.getLong("gpt_phrases", 0) + phrases)
                .putLong("gpt_phrases_cost", Double.doubleToLongBits(dbl("gpt_phrases_cost") + cost)).apply();
    }

    /** Zera a contagem de tokens (o saldo informado continua valendo). */
    public synchronized void resetGptUsage(long now) {
        s.edit().remove("gpt_in").remove("gpt_cached").remove("gpt_out").remove("gpt_cost").remove("gpt_calls")
                .remove("gpt_phrases").remove("gpt_phrases_cost").putLong("gpt_since", now).apply();
    }

    /** Saldo da conta da OpenAI em dólares, como aparece no site (0 = não informado). */
    public double gptBalance() {
        return dbl("gpt_balance");
    }

    /** Quanto foi gasto desde que o saldo foi informado. */
    public double gptBalanceUsed() {
        return dbl("gpt_balance_used");
    }

    public synchronized void setGptBalance(double dollars) {
        double v = Math.round(Math.max(0, Math.min(100000, dollars)) * 100) / 100.0;
        s.edit().putLong("gpt_balance", Double.doubleToLongBits(v)).putLong("gpt_balance_used", Double.doubleToLongBits(0)).apply();
    }

    // Áudio das frases (ElevenLabs): ligado, voz escolhida e a chave (criptografada, fora dos backups)
    public boolean ttsEnabled() {
        return s.getBoolean("tts_enabled", false);
    }

    /** Só liga com uma voz escolhida. */
    public void setTtsEnabled(boolean v) {
        s.edit().putBoolean("tts_enabled", v && !ttsVoiceId().isEmpty()).apply();
    }

    public String ttsVoiceId() {
        return s.getString("tts_voice_id", "");
    }

    public String ttsVoiceName() {
        return s.getString("tts_voice_name", "");
    }

    /** Voz vazia = nenhuma: desliga o áudio. */
    public void setTtsVoice(String id, String name) {
        String v = id == null ? "" : id;
        SharedPreferences.Editor e = s.edit().putString("tts_voice_id", v).putString("tts_voice_name", v.isEmpty() || name == null ? "" : name);
        if (v.isEmpty()) e.putBoolean("tts_enabled", false);
        e.apply();
    }

    public String elevenKey() {
        String enc = secure.getString("eleven_key", null);
        return enc == null ? null : SecretStore.decrypt(enc);
    }

    public boolean hasElevenKey() {
        String k = elevenKey();
        return k != null && !k.trim().isEmpty();
    }

    /** Chave vazia apaga a chave e desliga o áudio. */
    public boolean setElevenKey(String key) {
        if (key == null || key.trim().isEmpty()) {
            secure.edit().remove("eleven_key").apply();
            s.edit().putBoolean("tts_enabled", false).apply();
            return true;
        }
        String enc = SecretStore.encrypt(key.trim());
        if (enc == null) return false;
        secure.edit().putString("eleven_key", enc).apply();
        return true;
    }

    /** Ligado nas configurações, com chave e voz: mostra o alto-falante e o "Escutar áudio". */
    public boolean ttsOn() {
        return ttsEnabled() && !ttsVoiceId().isEmpty() && hasElevenKey();
    }

    /** Os contadores e a meta do dia escondidos (fica só a barra que mostra de novo). */
    public boolean statsHidden() {
        return s.getBoolean("stats_hidden", false);
    }

    public void setStatsHidden(boolean v) {
        s.edit().putBoolean("stats_hidden", v).apply();
    }

    // Aba de treino: esconder as frases (só os áudios), repetições de cada frase e a função de teste
    public boolean trainHideText() {
        return s.getBoolean("train_hide_text", false);
    }

    public void setTrainHideText(boolean v) {
        s.edit().putBoolean("train_hide_text", v).apply();
    }

    /** Quantas vezes tocar cada frase no treino ({id da frase: 2 a 10}; as outras tocam 1 vez). */
    public java.util.Map<String, Integer> trainRepeats() {
        return Training.repeatsFromJson(s.getString("train_repeats", "{}"));
    }

    public void setTrainRepeats(java.util.Map<String, Integer> repeats) {
        s.edit().putString("train_repeats", Training.repeatsToJson(repeats)).apply();
    }

    /** Função de teste: no treino, marcar a palavra que o áudio está falando. */
    public boolean wordHighlight() {
        return s.getBoolean("word_highlight", false);
    }

    public void setWordHighlight(boolean v) {
        s.edit().putBoolean("word_highlight", v).apply();
    }

    /** Pasta do celular escolhida para os áudios (endereço do seletor de pastas); vazio = dentro do app. */
    public String audioFolder() {
        return s.getString("audio_folder", "");
    }

    /** Nome da pasta para mostrar, por exemplo "Music/Rascunho de Frases". */
    public String audioFolderLabel() {
        return s.getString("audio_folder_label", "");
    }

    public void setAudioFolder(String uri, String label) {
        String u = uri == null ? "" : uri;
        s.edit().putString("audio_folder", u).putString("audio_folder_label", u.isEmpty() || label == null ? "" : label)
                .putBoolean("audio_folder_asked", true).apply();
    }

    /** Já perguntou onde guardar os áudios (uma vez só, no primeiro download)? */
    public boolean audioFolderAsked() {
        return s.getBoolean("audio_folder_asked", false);
    }

    public void setAudioFolderAsked() {
        s.edit().putBoolean("audio_folder_asked", true).apply();
    }

    /** Para os testes: perguntar de novo. */
    void forgetAudioFolderAsked() {
        s.edit().putBoolean("audio_folder_asked", false).apply();
    }

    // Câmera
    public boolean mergeLines() {
        return s.getBoolean("merge_lines", true);
    }

    public void setMergeLines(boolean v) {
        s.edit().putBoolean("merge_lines", v).apply();
    }

    // Tela dividida: app aberto ao lado pelo atalho (pacote/atividade), ou null para escolher na hora
    public String splitApp() {
        return s.getString("split_app", null);
    }

    public void setSplitApp(String component) {
        if (component == null) s.edit().remove("split_app").apply();
        else s.edit().putString("split_app", component).apply();
    }

    // Aparência
    /** Tema: "light", "amoled" (preto puro) ou "auto" (segue o sistema). */
    public String theme() {
        return s.getString("theme", Night.LIGHT);
    }

    public void setTheme(String v) {
        s.edit().putString("theme", v).apply();
        Night.apply(v);
    }

    public boolean animations() {
        return s.getBoolean("animations", true);
    }

    public void setAnimations(boolean v) {
        s.edit().putBoolean("animations", v).apply();
    }

    // Atualizações
    public long lastUpdateCheck() {
        return s.getLong("last_update_check", 0);
    }

    public void setLastUpdateCheck(long t) {
        s.edit().putLong("last_update_check", t).apply();
    }

    // Rascunho do editor (fica salvo se o app for fechado)
    public String draft() {
        return s.getString("draft", null);
    }

    public void setDraft(String json) {
        if (json == null) s.edit().remove("draft").apply();
        else s.edit().putString("draft", json).apply();
    }

    // Bloqueio
    public boolean lockEnabled() {
        return secure.getBoolean("lock_enabled", false) && hasPin();
    }

    public void setLockEnabled(boolean v) {
        secure.edit().putBoolean("lock_enabled", v).apply();
    }

    public boolean biometricEnabled() {
        return secure.getBoolean("biometric_enabled", false);
    }

    public void setBiometricEnabled(boolean v) {
        secure.edit().putBoolean("biometric_enabled", v).apply();
    }

    /** Tempo fora do app até pedir o PIN de novo (0 = sempre). */
    public long lockAfterMs() {
        return secure.getLong("lock_after_ms", 0);
    }

    public void setLockAfterMs(long v) {
        secure.edit().putLong("lock_after_ms", v).apply();
    }

    public boolean hasPin() {
        return secure.getString("pin_hash", null) != null;
    }

    public void setPin(String pin) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        secure.edit()
                .putString("pin_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                .putString("pin_hash", Base64.encodeToString(hash(pin, salt), Base64.NO_WRAP))
                .apply();
    }

    public void clearPin() {
        secure.edit().remove("pin_salt").remove("pin_hash").putBoolean("lock_enabled", false)
                .putBoolean("biometric_enabled", false).apply();
    }

    public boolean checkPin(String pin) {
        String saltS = secure.getString("pin_salt", null);
        String hashS = secure.getString("pin_hash", null);
        if (saltS == null || hashS == null) return false;
        byte[] expected = Base64.decode(hashS, Base64.NO_WRAP);
        byte[] got = hash(pin, Base64.decode(saltS, Base64.NO_WRAP));
        return MessageDigest.isEqual(expected, got);
    }

    /** Tentativas erradas seguidas e até quando o teclado fica bloqueado. */
    public int failedAttempts() {
        return secure.getInt("pin_failed", 0);
    }

    public void setFailedAttempts(int n) {
        secure.edit().putInt("pin_failed", n).apply();
    }

    public long lockoutUntil() {
        return secure.getLong("pin_lockout_until", 0);
    }

    public void setLockoutUntil(long t) {
        secure.edit().putLong("pin_lockout_until", t).apply();
    }

    private static byte[] hash(String pin, byte[] salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(pin.toCharArray(), salt, 60000, 256);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
