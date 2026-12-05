package com.rascunhodefrases.app;

import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;

/** Tela do PIN: desbloquear o app, criar, confirmar ou trocar o PIN. */
public class LockActivity extends AppCompatActivity {
    public static final String EXTRA_MODE = "mode";
    public static final int MODE_UNLOCK = 0;
    public static final int MODE_SET = 1;
    public static final int MODE_VERIFY = 2;
    public static final int MODE_CHANGE = 3;

    private static final int PIN_LEN = 4;
    private static final int MAX_TRIES = 5;
    private static final long LOCKOUT_MS = 30_000;

    private int mode;
    /** Passo atual: 0 = digitar PIN atual/desbloquear, 1 = criar novo, 2 = confirmar novo. */
    private int step;
    private String firstPin;
    private final StringBuilder pin = new StringBuilder();
    private Prefs prefs;
    private TextView subtitle, error;
    private View dots;
    private final View[] dotViews = new View[PIN_LEN];
    private View keypad, btnBiometric, keyBio;
    private CountDownTimer lockoutTimer;
    private boolean bioShownOnce;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_lock);
        Ui.edgeToEdge(this, findViewById(R.id.root));
        prefs = Prefs.get(this);
        mode = getIntent().getIntExtra(EXTRA_MODE, MODE_UNLOCK);
        step = mode == MODE_SET ? 1 : 0;

        subtitle = findViewById(R.id.lockSubtitle);
        error = findViewById(R.id.lockError);
        dots = findViewById(R.id.dots);
        keypad = findViewById(R.id.keypad);
        btnBiometric = findViewById(R.id.btnBiometric);
        keyBio = findViewById(R.id.keyBio);
        dotViews[0] = findViewById(R.id.dot1);
        dotViews[1] = findViewById(R.id.dot2);
        dotViews[2] = findViewById(R.id.dot3);
        dotViews[3] = findViewById(R.id.dot4);

        int[] keys = {R.id.key0, R.id.key1, R.id.key2, R.id.key3, R.id.key4, R.id.key5, R.id.key6, R.id.key7, R.id.key8, R.id.key9};
        for (int i = 0; i < keys.length; i++) {
            String digit = String.valueOf(i);
            findViewById(keys[i]).setOnClickListener(v -> type(digit, v));
        }
        findViewById(R.id.keyDel).setOnClickListener(v -> {
            if (pin.length() > 0) {
                pin.setLength(pin.length() - 1);
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                updateDots();
            }
        });
        findViewById(R.id.keyDel).setOnLongClickListener(v -> {
            pin.setLength(0);
            updateDots();
            return true;
        });

        boolean bio = mode == MODE_UNLOCK && prefs.biometricEnabled() && biometricAvailable();
        keyBio.setVisibility(bio ? View.VISIBLE : View.INVISIBLE);
        btnBiometric.setVisibility(bio ? View.VISIBLE : View.GONE);
        keyBio.setOnClickListener(v -> showBiometric());
        btnBiometric.setOnClickListener(v -> showBiometric());

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (mode == MODE_UNLOCK) {
                    moveTaskToBack(true);
                } else {
                    setResult(RESULT_CANCELED);
                    finish();
                }
            }
        });

        updateTexts();
        updateDots();
        Ui.staggerIn(findViewById(R.id.lockIcon), findViewById(R.id.lockTitle), subtitle, dots, keypad);
    }

    @Override
    protected void onResume() {
        super.onResume();
        checkLockout();
        if (!bioShownOnce && btnBiometric.getVisibility() == View.VISIBLE && !lockedOut()) {
            bioShownOnce = true;
            btnBiometric.postDelayed(this::showBiometric, 350);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (lockoutTimer != null) lockoutTimer.cancel();
    }

    private boolean biometricAvailable() {
        return BiometricManager.from(this).canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG | BiometricManager.Authenticators.BIOMETRIC_WEAK)
                == BiometricManager.BIOMETRIC_SUCCESS;
    }

    private void showBiometric() {
        if (isFinishing() || lockedOut()) return;
        BiometricPrompt prompt = new BiometricPrompt(this, ContextCompat.getMainExecutor(this),
                new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                        success();
                    }

                    @Override
                    public void onAuthenticationError(int code, @NonNull CharSequence msg) {
                        // Cancelado ou indisponível: segue com o PIN.
                    }
                });
        BiometricPrompt.PromptInfo info = new BiometricPrompt.PromptInfo.Builder()
                .setTitle("Rascunho de Frases")
                .setSubtitle("Use sua digital ou rosto para entrar")
                .setNegativeButtonText("Usar PIN")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG | BiometricManager.Authenticators.BIOMETRIC_WEAK)
                .build();
        try {
            prompt.authenticate(info);
        } catch (Exception ignored) {
            // biometria indisponível agora
        }
    }

    private void updateTexts() {
        String s;
        if (step == 1) s = mode == MODE_CHANGE ? "Digite o novo PIN" : "Crie um PIN de 4 números";
        else if (step == 2) s = "Confirme o PIN";
        else if (mode == MODE_UNLOCK) s = "Digite seu PIN";
        else s = "Digite seu PIN atual";
        subtitle.setText(s);
    }

    private void updateDots() {
        for (int i = 0; i < PIN_LEN; i++) {
            boolean filled = i < pin.length();
            View d = dotViews[i];
            boolean was = Boolean.TRUE.equals(d.getTag());
            d.setBackgroundResource(filled ? R.drawable.bg_dot_filled : R.drawable.bg_dot_empty);
            d.setTag(filled);
            if (filled && !was) Ui.pop(d);
        }
        dots.setContentDescription(pin.length() + " de " + PIN_LEN + " dígitos digitados");
    }

    private void type(String digit, View key) {
        if (lockedOut() || pin.length() >= PIN_LEN) return;
        key.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        pin.append(digit);
        updateDots();
        if (pin.length() == PIN_LEN) dots.postDelayed(this::submit, 120);
    }

    private void submit() {
        String p = pin.toString();
        pin.setLength(0);
        if (step == 0) {
            if (prefs.checkPin(p)) {
                prefs.setFailedAttempts(0);
                error.setText("");
                if (mode == MODE_CHANGE) {
                    step = 1;
                    updateTexts();
                    updateDots();
                    Ui.staggerIn(subtitle);
                } else {
                    success();
                }
            } else {
                int n = prefs.failedAttempts() + 1;
                prefs.setFailedAttempts(n);
                if (n >= MAX_TRIES) {
                    prefs.setFailedAttempts(0);
                    prefs.setLockoutUntil(System.currentTimeMillis() + LOCKOUT_MS);
                    checkLockout();
                } else {
                    int left = MAX_TRIES - n;
                    error.setText("PIN errado. " + (left == 1 ? "Resta 1 tentativa." : "Restam " + left + " tentativas."));
                }
                wrong();
            }
        } else if (step == 1) {
            firstPin = p;
            step = 2;
            error.setText("");
            updateTexts();
            updateDots();
            Ui.staggerIn(subtitle);
        } else {
            if (p.equals(firstPin)) {
                prefs.setPin(p);
                success();
            } else {
                firstPin = null;
                step = 1;
                error.setText("Os PINs não são iguais. Tente de novo.");
                updateTexts();
                wrong();
            }
        }
    }

    private void wrong() {
        dots.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        Ui.shake(dots);
        updateDots();
    }

    private void success() {
        App.markUnlocked();
        setResult(RESULT_OK);
        finish();
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    private boolean lockedOut() {
        return prefs.lockoutUntil() > System.currentTimeMillis();
    }

    private void checkLockout() {
        long left = prefs.lockoutUntil() - System.currentTimeMillis();
        if (left <= 0) {
            keypad.setAlpha(1f);
            return;
        }
        keypad.setAlpha(0.4f);
        if (lockoutTimer != null) lockoutTimer.cancel();
        lockoutTimer = new CountDownTimer(left, 1000) {
            @Override
            public void onTick(long ms) {
                error.setText("Muitas tentativas. Espere " + (ms / 1000 + 1) + " s.");
            }

            @Override
            public void onFinish() {
                error.setText("");
                keypad.setAlpha(1f);
            }
        }.start();
    }
}
