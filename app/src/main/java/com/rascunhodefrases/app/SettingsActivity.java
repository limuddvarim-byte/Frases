package com.rascunhodefrases.app;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.biometric.BiometricManager;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class SettingsActivity extends AppCompatActivity {
    public static final String EXTRA_OPEN_API_KEY = "open_api_key";

    private static final long[] LOCK_AFTER = {0, 60_000, 5 * 60_000, 15 * 60_000};
    private static final String[] LOCK_AFTER_NAMES = {"Imediatamente", "Depois de 1 minuto", "Depois de 5 minutos", "Depois de 15 minutos"};

    private Prefs prefs;
    private TextView goalValue, lockAfterValue, apiKeyValue, bioSub, versionText, updateSub;
    private MaterialSwitch switchLock, switchBio, switchAi, switchMerge, switchAnim;
    private View lockOptions;
    private MaterialButton btnUpdate;
    private LinearProgressIndicator updateProgress;
    private boolean binding;
    private UpdateChecker.Info pendingUpdate;

    private ActivityResultLauncher<Intent> setPin, verifyPin, changePin;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        Ui.edgeToEdge(this, findViewById(R.id.root));
        prefs = Prefs.get(this);

        goalValue = findViewById(R.id.goalValue);
        lockAfterValue = findViewById(R.id.lockAfterValue);
        apiKeyValue = findViewById(R.id.apiKeyValue);
        bioSub = findViewById(R.id.bioSub);
        versionText = findViewById(R.id.versionText);
        updateSub = findViewById(R.id.updateSub);
        switchLock = findViewById(R.id.switchLock);
        switchBio = findViewById(R.id.switchBio);
        switchAi = findViewById(R.id.switchAi);
        switchMerge = findViewById(R.id.switchMerge);
        switchAnim = findViewById(R.id.switchAnim);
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

        // IA
        rowToggles(R.id.rowAi, switchAi);
        switchAi.setOnCheckedChangeListener((b, on) -> {
            if (binding) return;
            prefs.setAiEnabled(on);
            if (on && !prefs.hasApiKey()) showApiKeyDialog();
        });
        findViewById(R.id.rowApiKey).setOnClickListener(v -> showApiKeyDialog());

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
    }

    @Override
    protected void onResume() {
        super.onResume();
        bind();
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
        apiKeyValue.setText(prefs.hasApiKey() ? "Configurada" : "Não configurada");
        apiKeyValue.setTextColor(Ui.color(this, prefs.hasApiKey() ? R.color.teal : R.color.orange));
        switchMerge.setChecked(prefs.mergeLines());
        switchAnim.setChecked(prefs.animations());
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
        View v = LayoutInflater.from(this).inflate(R.layout.dialog_api_key, null);
        TextInputLayout layout = v.findViewById(R.id.apiKeyLayout);
        TextInputEditText input = v.findViewById(R.id.apiKeyInput);
        boolean has = prefs.hasApiKey();
        if (has) layout.setPlaceholderText("Já configurada · cole outra para trocar");
        MaterialAlertDialogBuilder b = new MaterialAlertDialogBuilder(this)
                .setTitle("Chave da API de IA")
                .setView(v)
                .setPositiveButton("Salvar", null)
                .setNegativeButton("Cancelar", null);
        if (has) b.setNeutralButton("Remover", (d, w) -> {
            prefs.setApiKey(null);
            bind();
            Ui.pill(this, "Chave removida");
        });
        AlertDialog d = b.create();
        d.setOnShowListener(x -> {
            input.requestFocus();
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(btn -> {
                String key = input.getText() == null ? "" : input.getText().toString().trim();
                if (key.isEmpty()) {
                    layout.setError("Cole a chave aqui");
                    Ui.shake(layout);
                    return;
                }
                if (!key.startsWith("sk-") || key.length() < 20) {
                    layout.setError("Isso não parece uma chave. Ela começa com “sk-ant-”.");
                    Ui.shake(layout);
                    return;
                }
                if (!prefs.setApiKey(key)) {
                    layout.setError("Não deu para guardar a chave neste celular.");
                    return;
                }
                d.dismiss();
                bind();
                Ui.pill(this, "Chave salva", R.drawable.ic_check);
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

    // ---------- Tela dividida ----------

    private void openSplit() {
        if (isInMultiWindowMode() || Build.VERSION.SDK_INT >= 32) {
            pickAppForSplit();
        } else {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("Usar em tela dividida")
                    .setMessage("1. Abra os apps recentes (botão quadrado ou deslize de baixo para cima e segure).\n"
                            + "2. Toque no ícone do Rascunho de Frases no topo do cartão.\n"
                            + "3. Escolha “Tela dividida” e depois o outro app.")
                    .setPositiveButton("Entendi", null)
                    .show();
        }
    }

    private static final class AppEntry {
        final CharSequence label;
        final Drawable icon;
        final Intent launch;

        AppEntry(CharSequence label, Drawable icon, Intent launch) {
            this.label = label;
            this.icon = icon;
            this.launch = launch;
        }

        @NonNull
        @Override
        public String toString() {
            return label.toString();
        }
    }

    private void pickAppForSplit() {
        PackageManager pm = getPackageManager();
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> infos = pm.queryIntentActivities(q, 0);
        List<AppEntry> apps = new ArrayList<>();
        for (ResolveInfo ri : infos) {
            if (ri.activityInfo == null || getPackageName().equals(ri.activityInfo.packageName)) continue;
            Intent launch = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setClassName(ri.activityInfo.packageName, ri.activityInfo.name);
            apps.add(new AppEntry(ri.loadLabel(pm), ri.loadIcon(pm), launch));
        }
        Collections.sort(apps, (a, b) -> a.label.toString().compareToIgnoreCase(b.label.toString()));
        int iconSize = Ui.dp(this, 32);
        ArrayAdapter<AppEntry> adapter = new ArrayAdapter<AppEntry>(this, android.R.layout.simple_list_item_1, apps) {
            @NonNull
            @Override
            public View getView(int position, View convertView, @NonNull ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                AppEntry e = getItem(position);
                if (e != null) {
                    Drawable icon = e.icon.mutate();
                    icon.setBounds(0, 0, iconSize, iconSize);
                    tv.setCompoundDrawablesRelative(icon, null, null, null);
                    tv.setCompoundDrawablePadding(Ui.dp(SettingsActivity.this, 16));
                    tv.setTextSize(15);
                    tv.setTextColor(Ui.color(SettingsActivity.this, R.color.ink));
                }
                return tv;
            }
        };
        new MaterialAlertDialogBuilder(this)
                .setTitle("Abrir ao lado")
                .setAdapter(adapter, (d, which) -> {
                    Intent launch = new Intent(apps.get(which).launch);
                    launch.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT | Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
                    App.skipNextLock = true;
                    try {
                        startActivity(launch);
                        if (!isInMultiWindowMode()) {
                            Ui.pill(this, "Se não dividir, use os apps recentes → “Tela dividida”");
                        }
                    } catch (Exception e) {
                        App.skipNextLock = false;
                        Ui.pill(this, "Não deu para abrir esse app");
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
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
