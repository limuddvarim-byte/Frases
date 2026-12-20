package com.rascunhodefrases.app;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Build;
import android.os.PersistableBundle;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.biometric.BiometricManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class SettingsActivity extends AppCompatActivity implements SyncManager.Listener {
    public static final String EXTRA_OPEN_API_KEY = "open_api_key";
    public static final String EXTRA_OPEN_ELEVEN_KEY = "open_eleven_key";

    private static final long[] LOCK_AFTER = {0, 60_000, 5 * 60_000, 15 * 60_000};
    private static final String[] LOCK_AFTER_NAMES = {"Imediatamente", "Depois de 1 minuto", "Depois de 5 minutos", "Depois de 15 minutos"};

    private static final Locale PT_BR = new Locale("pt", "BR");

    private Prefs prefs;
    private PhraseDb db;
    private SyncManager sync;
    private TextView countTodaySub, countAllSub, syncSub, syncCodeSub;
    private View syncOptions, syncNowIcon;
    private ObjectAnimator spin;
    /** A rodada foi pedida aqui (botão): mostra o resultado num aviso. */
    private boolean manualSync;
    private TextView exMarkValue, exColorValue, exPreview;
    private View exColorDot;
    private TextView goalValue, lockAfterValue, apiKeyValue, ctxLangValue, gptUsedSub, gptBalanceValue, gptLeftSub, bioSub, versionText, updateSub, elevenKeyValue, voiceValue, audioFolderValue;
    private MaterialSwitch switchLock, switchBio, switchAi, switchTranslate, switchTranslateAuto, switchExpr, switchCtx, switchExamples, switchMerge, switchAnim, switchTts;
    private PhraseAudio audio;
    /** Ligando o áudio: a chave e a voz ainda estão sendo pedidas, o botão fica ligado enquanto isso. */
    private boolean ttsSetup;
    private View lockOptions;
    private MaterialButton btnUpdate;
    private LinearProgressIndicator updateProgress;
    private boolean binding;
    private UpdateChecker.Info pendingUpdate;

    private ActivityResultLauncher<Intent> setPin, verifyPin, changePin;
    private ActivityResultLauncher<android.net.Uri> pickAudioFolder;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        Ui.edgeToEdge(this, findViewById(R.id.root));
        prefs = Prefs.get(this);
        db = PhraseDb.get(this);
        sync = SyncManager.get(this);
        audio = PhraseAudio.get(this);

        goalValue = findViewById(R.id.goalValue);
        countTodaySub = findViewById(R.id.countTodaySub);
        countAllSub = findViewById(R.id.countAllSub);
        syncSub = findViewById(R.id.syncSub);
        syncCodeSub = findViewById(R.id.syncCodeSub);
        syncOptions = findViewById(R.id.syncOptions);
        syncNowIcon = findViewById(R.id.syncNowIcon);
        lockAfterValue = findViewById(R.id.lockAfterValue);
        apiKeyValue = findViewById(R.id.apiKeyValue);
        gptUsedSub = findViewById(R.id.gptUsedSub);
        gptBalanceValue = findViewById(R.id.gptBalanceValue);
        gptLeftSub = findViewById(R.id.gptLeftSub);
        switchTranslate = findViewById(R.id.switchTranslate);
        switchTranslateAuto = findViewById(R.id.switchTranslateAuto);
        switchExpr = findViewById(R.id.switchExpr);
        switchCtx = findViewById(R.id.switchCtx);
        ctxLangValue = findViewById(R.id.ctxLangValue);
        switchExamples = findViewById(R.id.switchExamples);
        exMarkValue = findViewById(R.id.exMarkValue);
        exColorValue = findViewById(R.id.exColorValue);
        exColorDot = findViewById(R.id.exColorDot);
        exPreview = findViewById(R.id.exPreview);
        bioSub = findViewById(R.id.bioSub);
        versionText = findViewById(R.id.versionText);
        updateSub = findViewById(R.id.updateSub);
        switchLock = findViewById(R.id.switchLock);
        switchBio = findViewById(R.id.switchBio);
        switchAi = findViewById(R.id.switchAi);
        switchMerge = findViewById(R.id.switchMerge);
        switchAnim = findViewById(R.id.switchAnim);
        switchTts = findViewById(R.id.switchTts);
        elevenKeyValue = findViewById(R.id.elevenKeyValue);
        voiceValue = findViewById(R.id.voiceValue);
        audioFolderValue = findViewById(R.id.audioFolderValue);
        lockOptions = findViewById(R.id.lockOptions);
        btnUpdate = findViewById(R.id.btnUpdate);
        updateProgress = findViewById(R.id.updateProgress);

        // Cantos arredondados também no efeito de toque das linhas
        ViewGroup content = findViewById(R.id.content);
        for (int i = 0; i < content.getChildCount(); i++) content.getChildAt(i).setClipToOutline(true);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());

        // Meta
        findViewById(R.id.btnGoalMinus).setOnClickListener(v -> changeGoal(-1));
        findViewById(R.id.btnGoalPlus).setOnClickListener(v -> changeGoal(+1));
        findViewById(R.id.btnGoalMinus).setOnLongClickListener(v -> {
            changeGoal(-5);
            return true;
        });
        findViewById(R.id.btnGoalPlus).setOnLongClickListener(v -> {
            changeGoal(+5);
            return true;
        });

        // Contadores
        findViewById(R.id.btnResetToday).setOnClickListener(v -> confirmReset(false));
        findViewById(R.id.btnResetAll).setOnClickListener(v -> confirmReset(true));

        // Apagar frases: as de um dia escolhido ou todas
        findViewById(R.id.btnDeleteDay).setOnClickListener(v -> pickDayToDelete());
        findViewById(R.id.btnDeleteAll).setOnClickListener(v -> confirmDeleteAll());

        // Sincronização
        findViewById(R.id.rowSync).setOnClickListener(v -> showSyncDialog());
        findViewById(R.id.rowSyncNow).setOnClickListener(v -> {
            if (sync.isRunning()) return;
            manualSync = true;
            sync.request(0);
        });
        findViewById(R.id.rowSyncCopy).setOnClickListener(v -> copySyncCode());

        // Bloqueio
        setPin = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), r -> {
            if (r.getResultCode() == RESULT_OK) {
                prefs.setLockEnabled(true);
                App.markUnlocked();
                if (biometricAvailable()) prefs.setBiometricEnabled(true);
                Ui.pill(this, "Bloqueio ativado", R.drawable.ic_lock);
            }
            bind();
        });
        verifyPin = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), r -> {
            if (r.getResultCode() == RESULT_OK) {
                prefs.clearPin();
                Ui.pill(this, "Bloqueio desativado");
            }
            bind();
        });
        changePin = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), r -> {
            if (r.getResultCode() == RESULT_OK) Ui.pill(this, "PIN alterado", R.drawable.ic_check);
        });
        rowToggles(R.id.rowLock, switchLock);
        switchLock.setOnCheckedChangeListener((b, on) -> {
            if (binding) return;
            Intent i = new Intent(this, LockActivity.class);
            i.putExtra(LockActivity.EXTRA_MODE, on ? LockActivity.MODE_SET : LockActivity.MODE_VERIFY);
            (on ? setPin : verifyPin).launch(i);
        });
        findViewById(R.id.rowChangePin).setOnClickListener(v -> changePin.launch(
                new Intent(this, LockActivity.class).putExtra(LockActivity.EXTRA_MODE, LockActivity.MODE_CHANGE)));
        rowToggles(R.id.rowBio, switchBio);
        switchBio.setOnCheckedChangeListener((b, on) -> {
            if (binding) return;
            prefs.setBiometricEnabled(on);
        });
        findViewById(R.id.rowLockAfter).setOnClickListener(v -> chooseLockAfter());

        // ChatGPT (API da OpenAI): revisão, tradução e meaning
        rowToggles(R.id.rowAi, switchAi);
        switchAi.setOnCheckedChangeListener((b, on) -> {
            if (binding) return;
            prefs.setAiEnabled(on);
            if (on && !prefs.hasGptKey()) showApiKeyDialog();
        });
        rowToggles(R.id.rowTranslate, switchTranslate);
        switchTranslate.setOnCheckedChangeListener((b, on) -> {
            if (binding) return;
            // Ligar sem chave pede a chave primeiro; se a pessoa desistir, o botão volta
            if (on && !prefs.hasGptKey()) {
                showApiKeyDialog(this::translateOnAfterKey);
                return;
            }
            prefs.setTranslateEnabled(on);
            Ui.pill(this, on ? "Tradução linha a linha ligada · o botão fica ao lado da contagem" : "Tradução linha a linha desligada", R.drawable.ic_translate);
            bind();
        });
        rowToggles(R.id.rowTranslateAuto, switchTranslateAuto);
        switchTranslateAuto.setOnCheckedChangeListener((b, on) -> {
            if (binding) return;
            if (on && !prefs.hasGptKey()) {
                showApiKeyDialog(() -> setTranslateAuto(true));
                return;
            }
            setTranslateAuto(on);
        });
        // Identificador de expressões e Selecionador de contexto: ligar um desliga o outro
        rowToggles(R.id.rowExpr, switchExpr);
        switchExpr.setOnCheckedChangeListener((b, on) -> {
            if (binding) return;
            if (on && !prefs.hasGptKey()) {
                showApiKeyDialog(() -> setExpr(true));
                return;
            }
            setExpr(on);
        });
        rowToggles(R.id.rowCtx, switchCtx);
        switchCtx.setOnCheckedChangeListener((b, on) -> {
            if (binding) return;
            if (on && !prefs.hasGptKey()) {
                showApiKeyDialog(() -> setCtx(true));
                return;
            }
            setCtx(on);
        });
        findViewById(R.id.rowCtxLang).setOnClickListener(v -> chooseCtxLang());
        // Gerador de exemplos de uso: o botão ao lado de "Frases", o destaque e a cor dos exemplos
        rowToggles(R.id.rowExamples, switchExamples);
        switchExamples.setOnCheckedChangeListener((b, on) -> {
            if (binding) return;
            if (on && !prefs.hasGptKey()) {
                showApiKeyDialog(() -> setExamples(true));
                return;
            }
            setExamples(on);
        });
        findViewById(R.id.rowExMark).setOnClickListener(v -> chooseExMark());
        findViewById(R.id.rowExColor).setOnClickListener(v -> chooseExColor());
        findViewById(R.id.rowApiKey).setOnClickListener(v -> showApiKeyDialog());
        ((TextView) findViewById(R.id.gptUsageNote)).setText("Conta os tokens usados neste celular. Preço do " + OpenAi.MODEL + ": "
                + Gloss.price(OpenAi.PRICE_INPUT) + " por milhão de tokens de entrada e " + Gloss.price(OpenAi.PRICE_OUTPUT)
                + " por milhão de saída. A OpenAI não informa o saldo pela API: copie o valor de “Credit balance” no site e salve aqui; o app desconta o que gastar daqui em diante.");
        findViewById(R.id.btnResetGpt).setOnClickListener(v -> confirmResetGpt());
        findViewById(R.id.rowGptBalance).setOnClickListener(v -> showBalanceDialog());
        findViewById(R.id.rowGptLeft).setOnClickListener(v -> showBalanceDialog());

        // Áudio das frases (ElevenLabs)
        rowToggles(R.id.rowTts, switchTts);
        switchTts.setOnCheckedChangeListener((b, on) -> {
            if (binding) return;
            if (!on) {
                prefs.setTtsEnabled(false);
                audio.stop();
                audio.cancelBatch();
                bind();
                return;
            }
            // Ligar pede o que faltar: primeiro a chave, depois a voz
            ttsSetup = true;
            if (!prefs.hasElevenKey()) showElevenKeyDialog(prefs.ttsVoiceId().isEmpty());
            else if (prefs.ttsVoiceId().isEmpty()) showVoicePicker(true);
            else finishTtsSetup(true);
        });
        findViewById(R.id.rowElevenKey).setOnClickListener(v -> showElevenKeyDialog(false));
        findViewById(R.id.rowVoice).setOnClickListener(v -> {
            if (prefs.hasElevenKey()) showVoicePicker(false);
            else showElevenKeyDialog(true);
        });
        pickAudioFolder = registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(),
                uri -> AudioFolder.use(this, uri, this::bindTts));
        findViewById(R.id.rowAudioFolder).setOnClickListener(v -> showAudioFolderOptions());

        // Câmera e aparência
        rowToggles(R.id.rowMerge, switchMerge);
        switchMerge.setOnCheckedChangeListener((b, on) -> {
            if (!binding) prefs.setMergeLines(on);
        });
        rowToggles(R.id.rowAnim, switchAnim);
        switchAnim.setOnCheckedChangeListener((b, on) -> {
            if (!binding) prefs.setAnimations(on);
        });

        // Tela dividida
        findViewById(R.id.btnSplit).setOnClickListener(v -> openSplit());
        findViewById(R.id.rowSplitApp).setOnClickListener(v -> SplitScreen.chooseDefault(this, this::updateSplitApp));
        updateSplitApp();

        // Atualizações
        versionText.setText("Versão " + BuildConfig.VERSION_NAME);
        btnUpdate.setOnClickListener(v -> {
            if (pendingUpdate != null) downloadUpdate(pendingUpdate);
            else checkUpdate();
        });

        bind();
        if (savedInstanceState == null && getIntent().getBooleanExtra(EXTRA_OPEN_API_KEY, false)) {
            findViewById(R.id.root).post(this::showApiKeyDialog);
        }
        if (savedInstanceState == null && getIntent().getBooleanExtra(EXTRA_OPEN_ELEVEN_KEY, false)) {
            findViewById(R.id.root).post(() -> showElevenKeyDialog(false));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        sync.addListener(this);
        audio.refresh(this::bindTts);
        bind();
        if (sync.isRunning()) onSyncStart();
    }

    @Override
    protected void onPause() {
        super.onPause();
        sync.removeListener(this);
        stopSpin();
        audio.stop();
    }

    private void rowToggles(int rowId, MaterialSwitch sw) {
        findViewById(rowId).setOnClickListener(v -> {
            if (sw.isEnabled()) sw.toggle();
        });
    }

    private void bind() {
        binding = true;
        goalValue.setText(String.valueOf(prefs.dailyGoal()));
        boolean lock = prefs.lockEnabled();
        switchLock.setChecked(lock);
        lockOptions.setVisibility(lock ? View.VISIBLE : View.GONE);
        boolean bioOk = biometricAvailable();
        switchBio.setEnabled(bioOk);
        switchBio.setChecked(bioOk && prefs.biometricEnabled());
        bioSub.setText(bioOk ? "Digital ou reconhecimento facial" : "Cadastre uma digital ou rosto no Android para usar");
        long after = prefs.lockAfterMs();
        int idx = 0;
        for (int i = 0; i < LOCK_AFTER.length; i++) if (LOCK_AFTER[i] == after) idx = i;
        lockAfterValue.setText(idx == 0 ? "Imediatamente" : LOCK_AFTER_NAMES[idx].replace("Depois de ", ""));
        switchAi.setChecked(prefs.aiEnabled());
        apiKeyValue.setText(prefs.hasGptKey() ? "Configurada" : "Não configurada");
        apiKeyValue.setTextColor(Ui.color(this, prefs.hasGptKey() ? R.color.teal : R.color.orange));
        switchTranslate.setChecked(prefs.translateOn());
        switchTranslateAuto.setChecked(prefs.translateAuto());
        switchExpr.setChecked(prefs.exprOn());
        switchCtx.setChecked(prefs.ctxOn());
        ctxLangValue.setText(langName(prefs.ctxLang()));
        findViewById(R.id.rowCtxLang).setAlpha(prefs.ctxOn() ? 1f : 0.5f);
        bindExamples();
        bindGptUsage();
        bindTts();
        switchMerge.setChecked(prefs.mergeLines());
        switchAnim.setChecked(prefs.animations());
        bindCounters(false);
        bindDelete();
        bindSync();
        binding = false;
    }

    private boolean biometricAvailable() {
        return BiometricManager.from(this).canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG | BiometricManager.Authenticators.BIOMETRIC_WEAK)
                == BiometricManager.BIOMETRIC_SUCCESS;
    }

    private void changeGoal(int delta) {
        int v = Math.max(1, Math.min(100, prefs.dailyGoal() + delta));
        if (v == prefs.dailyGoal()) {
            Ui.shake(goalValue);
            return;
        }
        prefs.setDailyGoal(v);
        goalValue.setText(String.valueOf(v));
        Ui.pop(goalValue);
        sync.request(2000);
    }

    // ---------- Contadores ----------

    private static String countLine(int total, int learned) {
        return total + (total == 1 ? " frase" : " frases") + " · " + learned + (learned == 1 ? " aprendida" : " aprendidas");
    }

    private void bindCounters(boolean animate) {
        long[] d = PhraseDb.today();
        long from = prefs.todayFrom(d[0]);
        String today = countLine(db.countTotal(from, d[1]), db.countLearned(from, d[1]));
        if (from > d[0]) today += " · desde " + new SimpleDateFormat("HH:mm", PT_BR).format(new Date(from));
        long all = prefs.allResetAt();
        String allTime = countLine(db.countAllTotal(all), db.countAllLearned(all));
        if (all > 0) allTime += " · desde " + new SimpleDateFormat("d 'de' MMM 'de' yyyy", PT_BR).format(new Date(all));
        boolean changedToday = !today.contentEquals(countTodaySub.getText());
        boolean changedAll = !allTime.contentEquals(countAllSub.getText());
        countTodaySub.setText(today);
        countAllSub.setText(allTime);
        if (animate && Ui.animationsOn(this)) {
            if (changedToday) Ui.pop(countTodaySub);
            if (changedAll) Ui.pop(countAllSub);
        }
    }

    private void confirmReset(boolean allTime) {
        String also = prefs.syncOn() ? " Com a sincronização ligada, zera no computador também." : "";
        new MaterialAlertDialogBuilder(this)
                .setTitle(allTime ? "Zerar todos os tempos?" : "Zerar a contagem de hoje?")
                .setMessage((allTime
                        ? "Os números de todos os tempos e os de hoje voltam para 0."
                        : "Os números de hoje (total, aprendidas e a meta do dia) voltam para 0.")
                        + " Nenhuma frase é apagada: elas continuam na lista." + also)
                .setPositiveButton("Zerar", (dlg, w) -> {
                    prefs.resetCounters(allTime);
                    sync.request(500);
                    bindCounters(true);
                    Ui.pill(this, allTime ? "Contagem de todos os tempos zerada" : "Contagem de hoje zerada", R.drawable.ic_check);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    // ---------- Apagar frases ----------

    private static String phrasesWord(int n) {
        return n + (n == 1 ? " frase" : " frases");
    }

    private void bindDelete() {
        List<Days.Group> days = Days.groups(db.active(), System.currentTimeMillis());
        int n = 0;
        for (Days.Group d : days) n += d.ids.size();
        ((TextView) findViewById(R.id.deleteDaySub)).setText(n == 0 ? "Nenhuma frase na lista"
                : "Escolha o dia · " + (days.size() == 1 ? "1 dia" : days.size() + " dias") + " com frases na lista");
        ((TextView) findViewById(R.id.deleteAllSub)).setText(n == 0 ? "Nenhuma frase na lista" : phrasesWord(n) + " na lista");
        findViewById(R.id.btnDeleteDay).setEnabled(n > 0);
        findViewById(R.id.btnDeleteAll).setEnabled(n > 0);
    }

    /** "Apagar as frases de um dia": a lista dos dias com frases, cada um com quantas tem. */
    private void pickDayToDelete() {
        List<Days.Group> days = Days.groups(db.active(), System.currentTimeMillis());
        if (days.isEmpty()) {
            bindDelete();
            return;
        }
        String[] items = new String[days.size()];
        for (int i = 0; i < items.length; i++) items[i] = days.get(i).label + " · " + phrasesWord(days.get(i).ids.size());
        new MaterialAlertDialogBuilder(this)
                .setTitle("Apagar as frases de um dia")
                .setItems(items, (dlg, which) -> {
                    Days.Group day = days.get(which);
                    // "de hoje", "de ontem", "de sexta-feira, 11 de dezembro"
                    String of = "de " + Character.toLowerCase(day.label.charAt(0)) + day.label.substring(1);
                    int n = day.ids.size();
                    confirmDelete(day.ids, n == 1 ? "Apagar a frase " + of + "?" : "Apagar as " + n + " frases " + of + "?",
                            n == 1 ? "A frase" : "Elas", k -> phrasesWord(k) + " " + of + (k == 1 ? " apagada" : " apagadas"));
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void confirmDeleteAll() {
        List<Long> ids = new ArrayList<>();
        for (Phrase p : db.active()) ids.add(p.id);
        if (ids.isEmpty()) {
            bindDelete();
            return;
        }
        int n = ids.size();
        confirmDelete(ids, n == 1 ? "Apagar a frase da lista?" : "Apagar todas as " + n + " frases da lista?", n == 1 ? "A frase" : "Todas",
                k -> k == 1 ? "1 frase apagada" : k + " frases apagadas");
    }

    private void confirmDelete(List<Long> ids, String title, String what, java.util.function.IntFunction<String> done) {
        String also = prefs.syncOn() ? " Com a sincronização ligada, somem no computador também." : "";
        new MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setMessage(what + (ids.size() == 1 ? " sai" : " saem") + " da lista e do total. As frases já marcadas como aprendidas continuam contando." + also)
                .setPositiveButton("Apagar", (dlg, w) -> {
                    int k = db.deleteMany(ids, System.currentTimeMillis());
                    if (k > 0) sync.request(500);
                    bindCounters(true);
                    bindDelete();
                    Ui.pill(this, k > 0 ? done.apply(k) : "Nenhuma frase para apagar", R.drawable.ic_trash);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    // ---------- Sincronização ----------

    private static String maskCode(String code) {
        int dash = code.indexOf('-');
        if (dash < 0) return code.length() <= 4 ? code : code.substring(0, 4) + "••••";
        return code.substring(0, dash) + code.substring(dash).replaceAll("[A-Z0-9]", "•");
    }

    private static String when(long t) {
        long now = System.currentTimeMillis();
        if (now - t < 60_000) return "agora há pouco";
        String hm = new SimpleDateFormat("HH:mm", PT_BR).format(new Date(t));
        if (PhraseDb.isToday(t)) return "hoje às " + hm;
        return new SimpleDateFormat("dd/MM", PT_BR).format(new Date(t)) + " às " + hm;
    }

    private void bindSync() {
        boolean on = prefs.syncOn();
        syncOptions.setVisibility(on ? View.VISIBLE : View.GONE);
        syncCodeSub.setText(on ? maskCode(prefs.syncCode()) : "");
        String err = prefs.syncError();
        int color = R.color.muted;
        String text;
        if (!on) {
            text = "Desligada · toque para configurar";
        } else if (sync.isRunning()) {
            text = "Sincronizando…";
            color = R.color.blue;
        } else if (!err.isEmpty()) {
            text = err;
            color = R.color.orange;
        } else if (prefs.syncLastAt() > 0) {
            text = "Ligada · sincronizou " + when(prefs.syncLastAt());
            color = R.color.teal;
        } else {
            text = "Ligada · ainda não sincronizou";
        }
        syncSub.setText(text);
        syncSub.setTextColor(Ui.color(this, color));
    }

    @Override
    public void onSyncStart() {
        bindSync();
        if (!Ui.animationsOn(this) || spin != null) return;
        spin = ObjectAnimator.ofFloat(syncNowIcon, View.ROTATION, 0f, 360f);
        spin.setDuration(900);
        spin.setInterpolator(new LinearInterpolator());
        spin.setRepeatCount(ValueAnimator.INFINITE);
        spin.start();
    }

    private void stopSpin() {
        if (spin == null) return;
        spin.cancel();
        spin = null;
        syncNowIcon.animate().rotation(0f).setDuration(200).start();
    }

    @Override
    public void onSyncDone(SyncClient.Result r, String error) {
        if (isFinishing()) return;
        stopSpin();
        goalValue.setText(String.valueOf(prefs.dailyGoal()));
        bindSync();
        bindCounters(true);
        bindDelete();
        if (error != null) {
            if (manualSync) Ui.pill(this, error);
            Ui.shake(syncSub);
        } else if (manualSync && r != null) {
            Ui.pill(this, r.phrases > 0
                    ? "Sincronizado · " + r.phrases + (r.phrases == 1 ? " frase atualizada" : " frases atualizadas")
                    : "Sincronizado", R.drawable.ic_check);
            Ui.pop(syncSub);
        }
        manualSync = false;
    }

    private void copySyncCode() {
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        ClipData clip = ClipData.newPlainText("Código de sincronização", prefs.syncCode());
        // Android 13+: não mostra o código na prévia da área de transferência
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
        clip.getDescription().setExtras(extras);
        cm.setPrimaryClip(clip);
        Ui.pill(this, "Código copiado · cole no app do computador", R.drawable.ic_copy);
    }

    private static void clearErrorOnType(TextInputEditText input, TextInputLayout layout) {
        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int c, int a) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int b, int c) {
                layout.setError(null);
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
    }

    private void showSyncDialog() {
        View v = LayoutInflater.from(this).inflate(R.layout.dialog_sync, null);
        TextInputLayout urlLayout = v.findViewById(R.id.syncUrlLayout);
        TextInputEditText urlInput = v.findViewById(R.id.syncUrlInput);
        TextInputLayout codeLayout = v.findViewById(R.id.syncCodeLayout);
        TextInputEditText codeInput = v.findViewById(R.id.syncCodeInput);
        // Só o código fica em letra de máquina; o rótulo do campo continua na letra do app
        codeLayout.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(this, R.font.inter));
        String defaultHost = SyncClient.DEFAULT_URL.replaceFirst("^https://", "");
        urlInput.setText(prefs.syncUrl().replaceFirst("^https://", ""));
        urlLayout.setPlaceholderText(defaultHost);
        // "Usar o padrão" aparece só quando o endereço foi trocado
        Runnable updateUrlHelp = () -> {
            String now = urlInput.getText() == null ? "" : urlInput.getText().toString().trim();
            boolean custom = !now.isEmpty() && !SyncClient.DEFAULT_URL.equals(SyncClient.normalizeUrl(now));
            urlLayout.setEndIconVisible(custom);
        };
        urlLayout.setEndIconOnClickListener(b -> {
            urlInput.setText(defaultHost);
            urlInput.setSelection(urlInput.length());
            Ui.pop(urlLayout);
        });
        urlInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int c, int a) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateUrlHelp.run();
            }
        });
        updateUrlHelp.run();
        codeInput.setText(prefs.syncCode());
        clearErrorOnType(urlInput, urlLayout);
        clearErrorOnType(codeInput, codeLayout);
        v.findViewById(R.id.btnNewCode).setOnClickListener(b -> {
            codeInput.setText(SyncClient.newCode());
            Ui.pop(codeLayout);
        });
        v.findViewById(R.id.btnPasteCode).setOnClickListener(b -> {
            ClipboardManager cm = getSystemService(ClipboardManager.class);
            ClipData clip = cm.getPrimaryClip();
            CharSequence t = clip != null && clip.getItemCount() > 0 ? clip.getItemAt(0).coerceToText(this) : null;
            if (t == null || !SyncClient.codeOk(t.toString().trim())) {
                codeLayout.setError("Não há um código copiado. Copie o código no app do computador.");
                Ui.shake(codeLayout);
                return;
            }
            codeInput.setText(SyncClient.formatCode(t.toString().trim()));
            Ui.pop(codeLayout);
        });
        MaterialAlertDialogBuilder b = new MaterialAlertDialogBuilder(this)
                .setTitle("Sincronizar com o computador")
                .setView(v)
                .setPositiveButton("Salvar e sincronizar", null)
                .setNegativeButton("Cancelar", null);
        if (prefs.syncOn()) b.setNeutralButton("Desligar", (d, w) -> {
            sync.disable();
            bind();
            Ui.pill(this, "Sincronização desligada · as frases continuam aqui");
        });
        AlertDialog d = b.create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(btn -> {
            String rawUrl = urlInput.getText() == null ? "" : urlInput.getText().toString().trim();
            // Vazio = servidor padrão do app
            String url = rawUrl.isEmpty() ? SyncClient.DEFAULT_URL : SyncClient.normalizeUrl(rawUrl);
            String code = codeInput.getText() == null ? "" : codeInput.getText().toString();
            if (url.isEmpty()) {
                urlLayout.setError("Coloque o endereço do servidor (termina em .workers.dev)");
                Ui.shake(urlLayout);
                return;
            }
            if (!SyncClient.codeOk(code)) {
                codeLayout.setError("O código tem pelo menos 16 letras e números. Toque em “Gerar código novo” ou cole o do computador.");
                Ui.shake(codeLayout);
                return;
            }
            d.dismiss();
            manualSync = true;
            sync.configure(url, SyncClient.formatCode(code));
            bind();
        }));
        d.show();
    }

    private void chooseLockAfter() {
        long after = prefs.lockAfterMs();
        int idx = 0;
        for (int i = 0; i < LOCK_AFTER.length; i++) if (LOCK_AFTER[i] == after) idx = i;
        new MaterialAlertDialogBuilder(this)
                .setTitle("Bloquear depois de")
                .setSingleChoiceItems(LOCK_AFTER_NAMES, idx, (d, which) -> {
                    prefs.setLockAfterMs(LOCK_AFTER[which]);
                    d.dismiss();
                    bind();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void showApiKeyDialog() {
        showApiKeyDialog(null);
    }

    private void translateOnAfterKey() {
        prefs.setTranslateEnabled(true);
        Ui.pill(this, "Tradução linha a linha ligada · o botão fica ao lado da contagem", R.drawable.ic_translate);
    }

    private static final String[] LANGS = {"pt", "en"};
    private static final String[] LANG_NAMES = {"Português (Brasil)", "Inglês"};

    private static String langName(String lang) {
        return "en".equals(lang) ? LANG_NAMES[1] : LANG_NAMES[0];
    }

    private void setExpr(boolean on) {
        boolean hadCtx = prefs.ctxOn();
        prefs.setExprEnabled(on);
        Ui.pill(this, !on ? "Identificador de expressões desligado"
                : hadCtx ? "Identificador de expressões ligado · o Selecionador de contexto foi desligado"
                : "Identificador de expressões ligado · as expressões ficam sublinhadas na frase e na tradução", R.drawable.ic_book);
        bind();
    }

    private void setCtx(boolean on) {
        boolean hadExpr = prefs.exprOn();
        prefs.setCtxEnabled(on);
        Ui.pill(this, !on ? "Selecionador de contexto desligado"
                : hadExpr ? "Selecionador de contexto ligado · o Identificador de expressões foi desligado"
                : "Selecionador de contexto ligado · segure parte de uma frase", R.drawable.ic_highlighter);
        bind();
    }

    private void setTranslateAuto(boolean on) {
        prefs.setTranslateAuto(on);
        Ui.pill(this, prefs.translateAuto() ? "Tradução automática ligada · toda frase nova já vem com a tradução linha a linha" : "Tradução automática desligada", R.drawable.ic_translate);
        bind();
    }

    private void setExamples(boolean on) {
        prefs.setExamplesEnabled(on);
        Ui.pill(this, prefs.examplesOn() ? "Gerador de exemplos de uso ligado · o botão fica ao lado de “Frases”" : "Gerador de exemplos de uso desligado", R.drawable.ic_examples);
        bind();
    }

    /** As linhas do gerador de exemplos e a prévia: "1 - I always pick the window seat." */
    private void bindExamples() {
        boolean on = prefs.examplesOn();
        switchExamples.setChecked(on);
        String mark = prefs.examplesMark();
        String[] c = Examples.color(prefs.examplesColor());
        int color = Examples.colorInt(prefs.examplesColor());
        exMarkValue.setText("b".equals(mark) ? "Negrito" : "Sublinhado");
        exColorValue.setText(c[1]);
        exColorDot.setBackgroundTintList(android.content.res.ColorStateList.valueOf(color));
        exPreview.setText(Examples.styled(1, "I always [[pick]] the window seat.", "pick", mark, color, Ui.color(this, R.color.muted)));
        float a = on ? 1f : 0.5f;
        findViewById(R.id.rowExMark).setAlpha(a);
        findViewById(R.id.rowExColor).setAlpha(a);
        exPreview.setAlpha(a);
    }

    private static final String[] EX_MARKS = {"u", "b"};
    private static final String[] EX_MARK_NAMES = {"Sublinhado", "Negrito"};

    private void chooseExMark() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Destaque da expressão nos exemplos")
                .setSingleChoiceItems(EX_MARK_NAMES, "b".equals(prefs.examplesMark()) ? 1 : 0, (d, which) -> {
                    prefs.setExamplesMark(EX_MARKS[which]);
                    d.dismiss();
                    bind();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    /**
     * Cor dos exemplos: as cores prontas, a paleta (60 cores) e o código de qualquer cor. A prévia muda
     * junto; uma cor clara demais avisa que pode ficar difícil de ler.
     */
    private void chooseExColor() {
        String[] chosen = {prefs.examplesColor()};
        String mark = prefs.examplesMark();
        int muted = Ui.color(this, R.color.muted);
        int pad = Ui.dp(this, 22);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, Ui.dp(this, 2), pad, Ui.dp(this, 4));

        TextView preview = new TextView(this);
        preview.setTextSize(16);
        preview.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(this, R.font.inter));
        preview.setTag("exPalettePreview");
        box.addView(preview);
        TextView name = new TextView(this);
        name.setTextSize(13);
        name.setTextColor(muted);
        name.setPadding(0, Ui.dp(this, 2), 0, 0);
        name.setTag("exPaletteName");
        box.addView(name);

        box.addView(paletteLabel("Cores prontas"));
        LinearLayout presets = new LinearLayout(this);
        presets.setOrientation(LinearLayout.HORIZONTAL);
        box.addView(presets);
        List<View> presetViews = new ArrayList<>();
        for (String[] c : Examples.COLORS) {
            View dot = new View(this);
            dot.setContentDescription(c[1]);
            dot.setTag("preset");
            int size = Ui.dp(this, 30);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.setMarginEnd(Ui.dp(this, 7));
            presets.addView(dot, lp);
            presetViews.add(dot);
        }

        box.addView(paletteLabel("Paleta"));
        android.widget.GridLayout grid = new android.widget.GridLayout(this);
        grid.setColumnCount(12);
        grid.setTag("exPaletteGrid");
        box.addView(grid, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        List<View> tiles = new ArrayList<>();
        for (String[] row : Examples.PALETTE) {
            for (String hex : row) {
                View tile = new View(this);
                tile.setContentDescription(hex.toUpperCase(java.util.Locale.ROOT));
                tile.setTag("tile");
                android.widget.GridLayout.LayoutParams gp = new android.widget.GridLayout.LayoutParams(
                        android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED),
                        android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f));
                gp.width = 0;
                gp.height = Ui.dp(this, 26);
                int m = Ui.dp(this, 1.5f);
                gp.setMargins(m, m, m, m);
                grid.addView(tile, gp);
                tiles.add(tile);
            }
        }

        box.addView(paletteLabel("Código da cor"));
        LinearLayout hexRow = new LinearLayout(this);
        hexRow.setOrientation(LinearLayout.HORIZONTAL);
        hexRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        View hexDot = new View(this);
        int hd = Ui.dp(this, 22);
        LinearLayout.LayoutParams hdl = new LinearLayout.LayoutParams(hd, hd);
        hdl.setMarginEnd(Ui.dp(this, 10));
        hexRow.addView(hexDot, hdl);
        TextView hash = new TextView(this);
        hash.setText("#");
        hash.setTextSize(16);
        hash.setTextColor(muted);
        hexRow.addView(hash);
        android.widget.EditText hexInput = new android.widget.EditText(this);
        hexInput.setSingleLine(true);
        hexInput.setTextSize(16);
        hexInput.setHint("0E7490");
        hexInput.setContentDescription("Código da cor");
        hexInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        hexInput.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(6), new android.text.InputFilter.AllCaps()});
        hexInput.setTag("exPaletteHex");
        hexRow.addView(hexInput, new LinearLayout.LayoutParams(Ui.dp(this, 120), LinearLayout.LayoutParams.WRAP_CONTENT));
        box.addView(hexRow);
        TextView warn = new TextView(this);
        warn.setText("Cor clara: pode ficar difícil de ler no fundo branco.");
        warn.setTextColor(0xFFB45309);
        warn.setTextSize(12.5f);
        warn.setTag("exPaletteWarn");
        box.addView(warn);

        boolean[] typing = {false};
        Runnable[] render = new Runnable[1];
        render[0] = () -> {
            String[] c = Examples.color(chosen[0]);
            int color = Examples.colorInt(chosen[0]);
            preview.setText(Examples.styled(1, "I always [[pick]] the window seat.", "pick", mark, color, muted));
            name.setText(c[1]);
            for (int i = 0; i < presetViews.size(); i++) {
                String[] p = Examples.COLORS[i];
                presetViews.get(i).setBackground(swatch(android.graphics.Color.parseColor(p[2]), true, p[0].equals(c[0])));
            }
            int k = 0;
            for (String[] row : Examples.PALETTE) {
                for (String hex : row) tiles.get(k++).setBackground(swatch(android.graphics.Color.parseColor(hex), false, hex.equalsIgnoreCase(c[2])));
            }
            hexDot.setBackground(swatch(color, true, false));
            if (!typing[0]) hexInput.setText(c[2].substring(1).toUpperCase(java.util.Locale.ROOT));
            warn.setVisibility(Examples.tooLight(color) ? View.VISIBLE : View.GONE);
        };
        for (int i = 0; i < presetViews.size(); i++) {
            String key = Examples.COLORS[i][0];
            presetViews.get(i).setOnClickListener(v -> {
                chosen[0] = key;
                render[0].run();
            });
        }
        int t = 0;
        for (String[] row : Examples.PALETTE) {
            for (String hex : row) {
                tiles.get(t++).setOnClickListener(v -> {
                    chosen[0] = Examples.colorValue(hex);
                    render[0].run();
                });
            }
        }
        hexInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int c, int a) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int b, int c) {
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
                if (typing[0]) return;
                String hex = Examples.hex(s.toString());
                if (hex.isEmpty() || Examples.colorValue(hex).equals(chosen[0])) return;
                chosen[0] = Examples.colorValue(hex);
                typing[0] = true;
                render[0].run();
                typing[0] = false;
            }
        });
        render[0].run();

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(box);
        new MaterialAlertDialogBuilder(this)
                .setTitle("Cor dos exemplos")
                .setView(scroll)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Usar esta cor", (d, w) -> {
                    prefs.setExamplesColor(chosen[0]);
                    bind();
                })
                .show();
    }

    private TextView paletteLabel(String text) {
        TextView l = new TextView(this);
        l.setText(text);
        l.setTextSize(12.5f);
        l.setTextColor(Ui.color(this, R.color.muted));
        l.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(this, R.font.inter_semibold));
        l.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 6));
        return l;
    }

    /** Uma cor da paleta: a escolhida ganha um anel da mesma cor, com um espaço branco (como no computador). */
    private android.graphics.drawable.Drawable swatch(int color, boolean oval, boolean sel) {
        android.graphics.drawable.GradientDrawable fill = new android.graphics.drawable.GradientDrawable();
        fill.setShape(oval ? android.graphics.drawable.GradientDrawable.OVAL : android.graphics.drawable.GradientDrawable.RECTANGLE);
        if (!oval) fill.setCornerRadius(Ui.dp(this, sel ? 3 : 6));
        fill.setColor(color);
        if (!sel) return fill;
        android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable();
        ring.setShape(oval ? android.graphics.drawable.GradientDrawable.OVAL : android.graphics.drawable.GradientDrawable.RECTANGLE);
        if (!oval) ring.setCornerRadius(Ui.dp(this, 7));
        ring.setColor(android.graphics.Color.TRANSPARENT);
        ring.setStroke(Ui.dp(this, 2), color);
        android.graphics.drawable.LayerDrawable l = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{ring, fill});
        int in = Ui.dp(this, 4);
        l.setLayerInset(1, in, in, in, in);
        return l;
    }

    /** Idioma do "Entender significado": em português, a tradução e a explicação; em inglês, só a explicação. */
    private void chooseCtxLang() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Explicações do Selecionador em")
                .setSingleChoiceItems(LANG_NAMES, "en".equals(prefs.ctxLang()) ? 1 : 0, (d, which) -> {
                    prefs.setCtxLang(LANGS[which]);
                    d.dismiss();
                    bind();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private static final java.util.concurrent.ExecutorService GPT_IO = java.util.concurrent.Executors.newSingleThreadExecutor();

    /** A chave da OpenAI. Com afterSave, liga o que pediu a chave quando ela é salva. */
    private void showApiKeyDialog(Runnable afterSave) {
        View v = LayoutInflater.from(this).inflate(R.layout.dialog_api_key, null);
        TextInputLayout layout = v.findViewById(R.id.apiKeyLayout);
        TextInputEditText input = v.findViewById(R.id.apiKeyInput);
        boolean has = prefs.hasGptKey();
        if (has) layout.setPlaceholderText("Já configurada · cole outra para trocar");
        v.findViewById(R.id.apiKeyLink).setOnClickListener(x -> openSite("https://platform.openai.com/api-keys", "platform.openai.com"));
        boolean[] saved = {false};
        MaterialAlertDialogBuilder b = new MaterialAlertDialogBuilder(this)
                .setTitle("Chave da API da OpenAI")
                .setView(v)
                // Margens pequenas: com o teclado aberto sobra pouca altura, e ela vai para a caixa da chave
                .setBackgroundInsetTop(Ui.dp(this, 12))
                .setBackgroundInsetBottom(Ui.dp(this, 12))
                .setPositiveButton("Salvar", null)
                .setNegativeButton("Cancelar", null);
        if (has) b.setNeutralButton("Remover", (d, w) -> {
            prefs.setGptKey(null);
            Ui.pill(this, "Chave removida · tradução linha a linha desligada");
        });
        AlertDialog d = b.create();
        d.setOnDismissListener(x -> {
            if (afterSave != null && saved[0]) afterSave.run();
            bind();
        });
        d.setOnShowListener(x -> {
            input.requestFocus();
            android.widget.Button ok = d.getButton(AlertDialog.BUTTON_POSITIVE);
            input.setOnEditorActionListener((tv, action, ev) -> {
                if (action != android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return false;
                if (ok.isEnabled()) ok.performClick();
                return true;
            });
            ok.setOnClickListener(btn -> {
                String key = OpenAi.cleanKey(input.getText() == null ? "" : input.getText().toString());
                if (key.isEmpty()) {
                    layout.setError("Cole a chave aqui");
                    Ui.shake(layout);
                    return;
                }
                if (OpenAi.isOldKey(key)) {
                    layout.setError("Essa é uma chave da Anthropic (sk-ant-…). Agora a IA do app é o ChatGPT: crie uma chave em platform.openai.com.");
                    Ui.shake(layout);
                    return;
                }
                // O resto (tamanho, se vale) a OpenAI confere abaixo
                if (!key.startsWith("sk-")) {
                    layout.setError("Isso não parece uma chave da OpenAI. Ela começa com “sk-”.");
                    Ui.shake(layout);
                    return;
                }
                // Confere a chave na OpenAI (sem gastar tokens) antes de guardar
                ok.setEnabled(false);
                ok.setText("Conferindo…");
                layout.setError(null);
                GPT_IO.execute(() -> {
                    String error = null;
                    try {
                        OpenAi.checkKey(OpenAi.http, key);
                    } catch (OpenAi.AiException e) {
                        error = e.getMessage();
                    } catch (RuntimeException e) {
                        error = "Não deu para conferir a chave agora (" + e.getClass().getSimpleName() + ").";
                    }
                    String err = error;
                    runOnUiThread(() -> {
                        if (isFinishing() || !d.isShowing()) return;
                        ok.setEnabled(true);
                        ok.setText("Salvar");
                        if (err != null) {
                            layout.setError(err);
                            Ui.shake(layout);
                            // Fecha o teclado para a mensagem aparecer inteira
                            android.view.inputmethod.InputMethodManager imm = getSystemService(android.view.inputmethod.InputMethodManager.class);
                            if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
                            return;
                        }
                        if (!prefs.setGptKey(key)) {
                            layout.setError("Não deu para guardar a chave neste celular.");
                            return;
                        }
                        saved[0] = true;
                        d.dismiss();
                        if (afterSave == null) Ui.pill(this, "Chave salva", R.drawable.ic_check);
                    });
                });
            });
        });
        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int c, int a) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int b, int c) {
                layout.setError(null);
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        if (d.getWindow() != null) {
            d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        d.show();
    }

    private void openSite(String url, String name) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)));
        } catch (android.content.ActivityNotFoundException ignored) {
            Ui.pill(this, "Abra " + name + " no navegador");
        }
    }

    // ---------- Consumo do ChatGPT ----------

    private void bindGptUsage() {
        Gloss.Summary sum = Gloss.summary(prefs.gptUsage(), prefs.gptBalance(), prefs.gptBalanceUsed());
        Prefs.GptUsage u = sum.u;
        if (u.tokens() == 0) {
            gptUsedSub.setText("Nenhum ainda");
        } else {
            StringBuilder t = new StringBuilder(Gloss.count(u.tokens()))
                    .append(" (").append(Gloss.count(u.input)).append(" de entrada · ")
                    .append(Gloss.count(u.output)).append(" de saída) · ").append(Gloss.usd(u.cost)).append(" gastos");
            if (u.phrases > 0) t.append(" · ").append(Gloss.count(u.phrases)).append(u.phrases == 1 ? " frase traduzida" : " frases traduzidas");
            if (u.since > 0) t.append(" · desde ").append(new SimpleDateFormat("dd/MM/yyyy", PT_BR).format(new Date(u.since)));
            gptUsedSub.setText(t);
        }
        gptBalanceValue.setText(sum.balance > 0 ? Gloss.usd(sum.balance) : "Não informado");
        gptBalanceValue.setTextColor(Ui.color(this, sum.balance > 0 ? R.color.ink2 : R.color.muted));
        if (sum.left < 0) {
            gptLeftSub.setText("Informe o saldo da sua conta da OpenAI para ver quanto ainda dá para usar");
            gptLeftSub.setTextColor(Ui.color(this, R.color.muted));
        } else {
            gptLeftSub.setText(Gloss.usd(sum.left) + " de " + Gloss.usd(sum.balance) + " · ≈ " + Gloss.count(sum.tokensLeft)
                    + " tokens · ≈ " + Gloss.count(sum.phrasesLeft) + " frases traduzidas");
            gptLeftSub.setTextColor(Ui.color(this, sum.left < 0.05 ? R.color.orange : R.color.ink2));
        }
    }

    private void confirmResetGpt() {
        if (prefs.gptUsage().tokens() == 0) {
            Ui.pill(this, "Nenhum token usado ainda");
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("Zerar a contagem de tokens?")
                .setMessage("A contagem de tokens e de dólares gastos volta a zero. O saldo que você informou continua valendo.")
                .setPositiveButton("Zerar", (dlg, w) -> {
                    prefs.resetGptUsage(System.currentTimeMillis());
                    bindGptUsage();
                    Ui.pop(gptUsedSub);
                    Ui.pill(this, "Contagem de tokens zerada", R.drawable.ic_check);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void showBalanceDialog() {
        View v = LayoutInflater.from(this).inflate(R.layout.dialog_gpt_balance, null);
        TextInputLayout layout = v.findViewById(R.id.balanceLayout);
        TextInputEditText input = v.findViewById(R.id.balanceInput);
        double now = prefs.gptBalance();
        if (now > 0) {
            String cur = Gloss.money(now);
            input.setText(cur);
            input.setSelection(cur.length());
        }
        v.findViewById(R.id.balanceLink).setOnClickListener(x ->
                openSite("https://platform.openai.com/settings/organization/billing/overview", "platform.openai.com"));
        MaterialAlertDialogBuilder b = new MaterialAlertDialogBuilder(this)
                .setTitle("Saldo da conta da OpenAI")
                .setView(v)
                .setBackgroundInsetTop(Ui.dp(this, 12))
                .setBackgroundInsetBottom(Ui.dp(this, 12))
                .setPositiveButton("Salvar", null)
                .setNegativeButton("Cancelar", null);
        if (now > 0) b.setNeutralButton("Apagar", (d, w) -> {
            prefs.setGptBalance(0);
            bindGptUsage();
            Ui.pill(this, "Saldo apagado");
        });
        AlertDialog d = b.create();
        d.setOnShowListener(x -> {
            input.requestFocus();
            android.widget.Button ok = d.getButton(AlertDialog.BUTTON_POSITIVE);
            input.setOnEditorActionListener((tv, action, ev) -> {
                if (action != android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return false;
                ok.performClick();
                return true;
            });
            ok.setOnClickListener(btn -> {
                double val = Gloss.parseUsd(input.getText() == null ? "" : input.getText().toString());
                if (val < 0) {
                    layout.setError("Digite o valor em dólares, por exemplo 5,00");
                    Ui.shake(layout);
                    return;
                }
                prefs.setGptBalance(val);
                d.dismiss();
                bindGptUsage();
                Ui.pill(this, val > 0 ? "Saldo de " + Gloss.usd(prefs.gptBalance()) + " salvo" : "Saldo apagado", R.drawable.ic_check);
            });
        });
        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int c, int a) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int bf, int c) {
                layout.setError(null);
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        if (d.getWindow() != null) {
            d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        d.show();
    }

    // ---------- Áudio das frases (ElevenLabs) ----------

    private void bindTts() {
        switchTts.setChecked(prefs.ttsOn() || ttsSetup);
        boolean key = prefs.hasElevenKey();
        elevenKeyValue.setText(key ? "Configurada" : "Não configurada");
        elevenKeyValue.setTextColor(Ui.color(this, key ? R.color.teal : R.color.muted));
        String voice = prefs.ttsVoiceName();
        voiceValue.setText(prefs.ttsVoiceId().isEmpty() ? "Nenhuma" : voice.isEmpty() ? "Escolhida" : voice);
        voiceValue.setTextColor(Ui.color(this, prefs.ttsVoiceId().isEmpty() ? R.color.muted : R.color.ink2));
        boolean lost = !audio.inApp() && !audio.folderOk();
        audioFolderValue.setText(lost ? audio.folderLabel() + " · sem acesso" : audio.folderLabel());
        audioFolderValue.setTextColor(Ui.color(this, lost ? R.color.orange : audio.inApp() ? R.color.muted : R.color.ink2));
    }

    /** Pasta dos áudios: escolher uma pasta do celular, abrir a pasta ou voltar para dentro do app. */
    private void showAudioFolderOptions() {
        boolean inApp = audio.inApp();
        java.util.List<String> items = new java.util.ArrayList<>();
        items.add(inApp ? "Escolher uma pasta do celular" : "Escolher outra pasta");
        if (!inApp) {
            items.add("Abrir a pasta");
            items.add("Guardar dentro do app");
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(inApp ? "Pasta dos áudios: dentro do app" : "Pasta dos áudios: " + audio.folderLabel())
                .setItems(items.toArray(new String[0]), (d, which) -> {
                    if (which == 0) pickFolder();
                    else if (which == 1) AudioFolder.open(this);
                    else AudioFolder.useInApp(this, this::bindTts);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void pickFolder() {
        try {
            pickAudioFolder.launch(AudioFolder.startAt());
        } catch (android.content.ActivityNotFoundException e) {
            Ui.pill(this, "Este celular não tem o seletor de pastas", R.drawable.ic_folder);
        }
    }

    /** Fim do "ligar o áudio": liga se tem chave e voz; se a pessoa desistiu no meio, o botão volta. */
    private void finishTtsSetup(boolean ok) {
        if (!ttsSetup) return;
        ttsSetup = false;
        if (ok) prefs.setTtsEnabled(true);
        bind();
        if (ok && prefs.ttsOn()) Ui.pill(this, "Áudio ligado · o alto-falante aparece ao lado das frases", R.drawable.ic_speaker);
    }

    /** Pede a chave e confere no ElevenLabs; {@code thenVoice}: em seguida, escolher a voz. */
    private void showElevenKeyDialog(boolean thenVoice) {
        View v = LayoutInflater.from(this).inflate(R.layout.dialog_eleven_key, null);
        TextInputLayout layout = v.findViewById(R.id.elevenKeyLayout);
        TextInputEditText input = v.findViewById(R.id.elevenKeyInput);
        boolean has = prefs.hasElevenKey();
        if (has) layout.setPlaceholderText("Já configurada · cole outra para trocar");
        v.findViewById(R.id.elevenKeyLink).setOnClickListener(x -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://elevenlabs.io/app/developers/api-keys")));
            } catch (android.content.ActivityNotFoundException ignored) {
                Ui.pill(this, "Abra elevenlabs.io no navegador");
            }
        });
        boolean[] saved = {false};
        MaterialAlertDialogBuilder b = new MaterialAlertDialogBuilder(this)
                .setTitle("Chave da API do ElevenLabs")
                .setView(v)
                // Margens pequenas: com o teclado aberto sobra pouca altura, e ela vai para a caixa da chave
                .setBackgroundInsetTop(Ui.dp(this, 12))
                .setBackgroundInsetBottom(Ui.dp(this, 12))
                .setPositiveButton("Salvar", null)
                .setNegativeButton("Cancelar", null);
        if (has) b.setNeutralButton("Remover", (d, w) -> {
            prefs.setElevenKey(null);
            audio.cancelBatch();
            Ui.pill(this, "Chave removida · áudio desligado");
        });
        AlertDialog d = b.create();
        d.setOnDismissListener(x -> {
            if (!saved[0]) finishTtsSetup(false);
            bind();
        });
        d.setOnShowListener(x -> {
            input.requestFocus();
            android.widget.Button ok = d.getButton(AlertDialog.BUTTON_POSITIVE);
            input.setOnEditorActionListener((tv, action, ev) -> {
                if (action != android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return false;
                if (ok.isEnabled()) ok.performClick();
                return true;
            });
            ok.setOnClickListener(btn -> {
                String key = ElevenLabs.cleanKey(input.getText() == null ? "" : input.getText().toString());
                if (key.isEmpty()) {
                    layout.setError("Cole a chave aqui");
                    Ui.shake(layout);
                    return;
                }
                if (key.length() < 16) {
                    layout.setError("A chave parece incompleta. Copie a chave inteira no site do ElevenLabs.");
                    Ui.shake(layout);
                    return;
                }
                // Confere a chave no ElevenLabs antes de guardar
                ok.setEnabled(false);
                ok.setText("Conferindo…");
                layout.setError(null);
                audio.checkKey(key, (voices, error, keyProblem) -> {
                    if (isFinishing() || !d.isShowing()) return;
                    ok.setEnabled(true);
                    ok.setText("Salvar");
                    if (error != null) {
                        layout.setError(error);
                        Ui.shake(layout);
                        // Fecha o teclado para a mensagem aparecer inteira
                        android.view.inputmethod.InputMethodManager imm = getSystemService(android.view.inputmethod.InputMethodManager.class);
                        if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
                        return;
                    }
                    if (!prefs.setElevenKey(key)) {
                        layout.setError("Não deu para guardar a chave neste celular.");
                        return;
                    }
                    saved[0] = true;
                    d.dismiss();
                    if (thenVoice) {
                        showVoicePicker(ttsSetup);
                    } else {
                        Ui.pill(this, "Chave salva", R.drawable.ic_check);
                        finishTtsSetup(true);
                    }
                });
            });
        });
        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int c, int a) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int bf, int c) {
                layout.setError(null);
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        if (d.getWindow() != null) {
            d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        d.show();
    }

    /** Escolher a voz: as da conta do ElevenLabs ou as da biblioteca (em inglês), com prévia. */
    private void showVoicePicker(boolean enabling) {
        BottomSheetDialog sheet = new BottomSheetDialog(this);
        View v = LayoutInflater.from(this).inflate(R.layout.sheet_voice_picker, null);
        sheet.setContentView(v);
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        sheet.getBehavior().setSkipCollapsed(true);
        MaterialButtonToggleGroup tabs = v.findViewById(R.id.voiceTabs);
        View searchLayout = v.findViewById(R.id.voiceSearchLayout);
        TextInputEditText search = v.findViewById(R.id.voiceSearch);
        TextView msg = v.findViewById(R.id.voiceMsg);
        RecyclerView list = v.findViewById(R.id.voiceList);
        list.setLayoutManager(new LinearLayoutManager(this));
        boolean[] picked = {false};
        VoiceAdapter adapter = new VoiceAdapter();
        list.setAdapter(adapter);

        Runnable[] load = new Runnable[1];
        int[] page = {0};
        int[] request = {0};
        load[0] = () -> {
            boolean lib = tabs.getCheckedButtonId() == R.id.tabLibrary;
            int my = ++request[0];
            if (page[0] == 0) {
                adapter.set(new ArrayList<>(), false);
                list.setVisibility(View.GONE);
                msg.setVisibility(View.VISIBLE);
                msg.setText(lib ? "Buscando na biblioteca…" : "Carregando as suas vozes…");
                msg.setTextColor(Ui.color(this, R.color.muted));
            }
            PhraseAudio.Done<ElevenLabs.Page> show = (p, error, keyProblem) -> {
                if (my != request[0] || !sheet.isShowing()) return;
                if (error != null) {
                    list.setVisibility(adapter.getItemCount() > 0 ? View.VISIBLE : View.GONE);
                    msg.setVisibility(View.VISIBLE);
                    msg.setText(error);
                    msg.setTextColor(Ui.color(this, R.color.orange));
                    return;
                }
                List<ElevenLabs.Voice> all = new ArrayList<>(page[0] == 0 ? new ArrayList<>() : adapter.voices);
                all.addAll(p.voices);
                adapter.set(all, p.more);
                boolean empty = all.isEmpty();
                msg.setVisibility(empty ? View.VISIBLE : View.GONE);
                msg.setTextColor(Ui.color(this, R.color.muted));
                msg.setText(lib ? "Nenhuma voz encontrada. Tente outra palavra, em inglês." : "Nenhuma voz na sua conta. Veja a Biblioteca.");
                list.setVisibility(empty ? View.GONE : View.VISIBLE);
            };
            if (lib) {
                String q = search.getText() == null ? "" : search.getText().toString().trim();
                audio.library(q, page[0], show);
            } else {
                audio.voices((voices, error, keyProblem) -> show.done(voices == null ? null : new ElevenLabs.Page(voices, false), error, keyProblem));
            }
        };
        adapter.onMore = () -> {
            page[0]++;
            load[0].run();
        };
        adapter.onPreview = voice -> {
            String tag = "preview:" + voice.id;
            if (audio.isPlaying(tag) || tag.equals(adapter.loadingPreview)) {
                adapter.loadingPreview = null;
                audio.stop();
                adapter.notifyDataSetChanged();
                return;
            }
            audio.preview(voice, new PhraseAudio.PlayListener() {
                @Override
                public void onLoading() {
                    adapter.loadingPreview = tag;
                    adapter.notifyDataSetChanged();
                }

                @Override
                public void onStart() {
                    adapter.loadingPreview = null;
                    adapter.playing = tag;
                    adapter.notifyDataSetChanged();
                }

                @Override
                public void onStop() {
                    if (tag.equals(adapter.playing)) adapter.playing = null;
                    adapter.notifyDataSetChanged();
                }

                @Override
                public void onError(String error) {
                    adapter.loadingPreview = null;
                    adapter.playing = null;
                    adapter.notifyDataSetChanged();
                    Ui.pill(SettingsActivity.this, error, R.drawable.ic_speaker);
                }
            });
        };
        adapter.onPick = voice -> {
            if (adapter.picking) return;
            adapter.picking = true;
            audio.stop();
            msg.setVisibility(View.VISIBLE);
            msg.setTextColor(Ui.color(this, R.color.blue));
            msg.setText(voice.fromLibrary() && !voice.added ? "Adicionando " + voice.name + " à sua conta…" : "Escolhendo " + voice.name + "…");
            audio.pick(voice, (id, error, keyProblem) -> {
                adapter.picking = false;
                if (error != null) {
                    if (!sheet.isShowing()) return;
                    msg.setTextColor(Ui.color(this, R.color.orange));
                    msg.setText(error);
                    return;
                }
                picked[0] = true;
                sheet.dismiss();
                if (enabling) finishTtsSetup(true);
                else Ui.pill(this, "Voz escolhida: " + voice.name, R.drawable.ic_check);
                bind();
            });
        };
        tabs.addOnButtonCheckedListener((g, id, checked) -> {
            if (!checked) return;
            boolean lib = id == R.id.tabLibrary;
            searchLayout.setVisibility(lib ? View.VISIBLE : View.GONE);
            audio.stop();
            page[0] = 0;
            load[0].run();
        });
        search.setOnEditorActionListener((tv, action, ev) -> {
            page[0] = 0;
            load[0].run();
            android.view.inputmethod.InputMethodManager imm = getSystemService(android.view.inputmethod.InputMethodManager.class);
            if (imm != null) imm.hideSoftInputFromWindow(search.getWindowToken(), 0);
            return true;
        });
        sheet.setOnDismissListener(x -> {
            request[0]++;
            audio.stop();
            if (!picked[0] && enabling) finishTtsSetup(false);
            bind();
        });
        sheet.show();
        load[0].run();
    }

    /** Lista de vozes: ▶ prévia, nome e descrição; o ✓ marca a voz escolhida. */
    private final class VoiceAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        final List<ElevenLabs.Voice> voices = new ArrayList<>();
        boolean more, picking;
        String playing, loadingPreview;
        Runnable onMore;
        java.util.function.Consumer<ElevenLabs.Voice> onPreview, onPick;

        void set(List<ElevenLabs.Voice> v, boolean more) {
            voices.clear();
            voices.addAll(v);
            this.more = more;
            notifyDataSetChanged();
        }

        @Override
        public int getItemCount() {
            return voices.size() + (more ? 1 : 0);
        }

        @Override
        public int getItemViewType(int pos) {
            return pos < voices.size() ? 0 : 1;
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            if (type == 1) {
                MaterialButton more = new MaterialButton(parent.getContext(), null, com.google.android.material.R.attr.borderlessButtonStyle);
                more.setText("Mostrar mais");
                more.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                return new RecyclerView.ViewHolder(more) {
                };
            }
            return new RecyclerView.ViewHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_voice, parent, false)) {
            };
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder h, int pos) {
            if (pos >= voices.size()) {
                h.itemView.setOnClickListener(x -> {
                    more = false;
                    notifyDataSetChanged();
                    onMore.run();
                });
                return;
            }
            ElevenLabs.Voice voice = voices.get(pos);
            View row = h.itemView;
            ((TextView) row.findViewById(R.id.voiceName)).setText(voice.name);
            TextView info = row.findViewById(R.id.voiceInfo);
            info.setText(voice.info);
            info.setVisibility(voice.info.isEmpty() ? View.GONE : View.VISIBLE);
            String tag = "preview:" + voice.id;
            boolean isPlaying = tag.equals(playing);
            boolean loading = tag.equals(loadingPreview);
            ImageButton play = row.findViewById(R.id.voicePlay);
            boolean canPreview = voice.preview != null && !voice.preview.isEmpty();
            play.setVisibility(canPreview ? View.VISIBLE : View.INVISIBLE);
            play.setImageResource(isPlaying || loading ? R.drawable.ic_stop : R.drawable.ic_play);
            play.setAlpha(loading ? 0.5f : 1f);
            play.setContentDescription((isPlaying ? "Parar a prévia de " : "Ouvir a prévia de ") + voice.name);
            play.setOnClickListener(x -> onPreview.accept(voice));
            View pick = row.findViewById(R.id.voicePick);
            pick.setContentDescription("Escolher a voz " + voice.name + (voice.info.isEmpty() ? "" : ", " + voice.info));
            pick.setOnClickListener(x -> onPick.accept(voice));
            ImageView check = row.findViewById(R.id.voiceCheck);
            boolean chosen = voice.id.equals(prefs.ttsVoiceId());
            check.setVisibility(chosen ? View.VISIBLE : View.INVISIBLE);
        }
    }

    // ---------- Tela dividida ----------

    private void openSplit() {
        if (SplitScreen.canLaunchAdjacent(this)) SplitScreen.open(this);
        else SplitScreen.showHowTo(this);
    }

    private void updateSplitApp() {
        CharSequence name = SplitScreen.defaultLabel(this);
        TextView v = findViewById(R.id.splitAppValue);
        v.setText(name == null ? "Nenhum" : name);
        v.setTextColor(Ui.color(this, name == null ? R.color.muted : R.color.blue));
    }

    // ---------- Atualizações ----------

    private void checkUpdate() {
        btnUpdate.setEnabled(false);
        btnUpdate.setText("Verificando…");
        updateProgress.setIndeterminate(true);
        updateProgress.setVisibility(View.VISIBLE);
        UpdateChecker.check((newer, error) -> {
            if (isFinishing()) return;
            btnUpdate.setEnabled(true);
            updateProgress.setVisibility(View.GONE);
            Prefs.get(this).setLastUpdateCheck(System.currentTimeMillis());
            if (error != null) {
                btnUpdate.setText("Verificar atualizações");
                Ui.pill(this, error);
            } else if (newer == null) {
                btnUpdate.setText("Verificar atualizações");
                updateSub.setText("Você já tem a versão mais nova");
                Ui.pill(this, "Você já tem a versão mais nova", R.drawable.ic_check);
            } else {
                pendingUpdate = newer;
                btnUpdate.setText("Baixar e instalar " + newer.versionName);
                btnUpdate.setIconResource(R.drawable.ic_download);
                updateSub.setText("Versão " + newer.versionName + " disponível. Instala por cima, sem perder suas frases.");
                Ui.pop(btnUpdate);
            }
        });
    }

    private void downloadUpdate(UpdateChecker.Info info) {
        btnUpdate.setEnabled(false);
        btnUpdate.setText("Baixando…");
        updateProgress.setIndeterminate(true);
        updateProgress.setVisibility(View.VISIBLE);
        UpdateChecker.download(this, info, new UpdateChecker.DownloadListener() {
            @Override
            public void onProgress(int percent) {
                if (updateProgress.isIndeterminate()) updateProgress.setIndeterminate(false);
                updateProgress.setProgressCompat(percent, true);
                btnUpdate.setText("Baixando… " + percent + "%");
            }

            @Override
            public void onDone(java.io.File apk, String error) {
                if (isFinishing()) return;
                btnUpdate.setEnabled(true);
                updateProgress.setVisibility(View.GONE);
                btnUpdate.setText("Baixar e instalar " + info.versionName);
                if (apk != null) UpdateChecker.install(SettingsActivity.this, apk);
                else Ui.pill(SettingsActivity.this, error);
            }
        });
    }
}
