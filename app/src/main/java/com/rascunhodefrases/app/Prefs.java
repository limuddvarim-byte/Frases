package com.rascunhodefrases.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.security.MessageDigest;
import java.security.SecureRandom;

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
        s = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
        secure = c.getSharedPreferences("secure", Context.MODE_PRIVATE);
    }

    // Meta diária
    public int dailyGoal() {
        return s.getInt("daily_goal", 10);
    }

    public void setDailyGoal(int v) {
        s.edit().putInt("daily_goal", Math.max(1, Math.min(100, v))).apply();
    }

    // IA
    public boolean aiEnabled() {
        return s.getBoolean("ai_enabled", true);
    }

    public void setAiEnabled(boolean v) {
        s.edit().putBoolean("ai_enabled", v).apply();
    }

    public String apiKey() {
        String enc = secure.getString("api_key", null);
        return enc == null ? null : SecretStore.decrypt(enc);
    }

    public boolean hasApiKey() {
        String k = apiKey();
        return k != null && !k.trim().isEmpty();
    }

    public boolean setApiKey(String key) {
        if (key == null || key.trim().isEmpty()) {
            secure.edit().remove("api_key").apply();
            return true;
        }
        String enc = SecretStore.encrypt(key.trim());
        if (enc == null) return false;
        secure.edit().putString("api_key", enc).apply();
        return true;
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
