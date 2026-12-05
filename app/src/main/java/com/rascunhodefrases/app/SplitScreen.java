package com.rascunhodefrases.app;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Abre outro app ao lado (tela dividida), com um app padrão opcional. */
public final class SplitScreen {
    private SplitScreen() {
    }

    public interface Picked {
        void onPicked(@Nullable ComponentName app);
    }

    static final class AppEntry {
        final CharSequence label;
        final Drawable icon;
        final ComponentName component;

        AppEntry(CharSequence label, Drawable icon, ComponentName component) {
            this.label = label;
            this.icon = icon;
            this.component = component;
        }

        @NonNull
        @Override
        public String toString() {
            return label.toString();
        }
    }

    /** O sistema só divide a tela a partir do Android 12L, ou quando o app já está dividido. */
    static boolean canLaunchAdjacent(Activity a) {
        return a.isInMultiWindowMode() || Build.VERSION.SDK_INT >= 32;
    }

    /** App padrão salvo, se ainda estiver instalado. */
    @Nullable
    static ComponentName defaultApp(Context c) {
        String v = Prefs.get(c).splitApp();
        if (v == null) return null;
        ComponentName cn = ComponentName.unflattenFromString(v);
        if (cn == null) return null;
        try {
            c.getPackageManager().getActivityInfo(cn, 0);
            return cn;
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    /** Nome do app padrão, ou null se não houver. */
    @Nullable
    static CharSequence defaultLabel(Context c) {
        ComponentName cn = defaultApp(c);
        if (cn == null) return null;
        try {
            ActivityInfo ai = c.getPackageManager().getActivityInfo(cn, 0);
            return ai.loadLabel(c.getPackageManager());
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    /** Atalho da tela inicial: abre o app padrão ao lado, ou pergunta qual abrir. */
    public static void open(Activity a) {
        if (!canLaunchAdjacent(a)) {
            showHowTo(a);
            return;
        }
        ComponentName def = defaultApp(a);
        if (def != null) {
            launch(a, def);
            return;
        }
        pick(a, "Abrir ao lado", false, cn -> {
            if (cn != null) launch(a, cn);
        });
    }

    /** Configurações: escolhe (ou tira) o app padrão. */
    public static void chooseDefault(Activity a, Runnable after) {
        pick(a, "App padrão da tela dividida", true, cn -> {
            Prefs.get(a).setSplitApp(cn == null ? null : cn.flattenToString());
            if (after != null) after.run();
            Ui.pill(a, cn == null ? "Sem app padrão: o app vai perguntar" : "App padrão salvo");
        });
    }

    static void launch(Activity a, ComponentName cn) {
        Intent launch = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(cn);
        launch.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT | Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
        App.skipNextLock = true;
        try {
            a.startActivity(launch);
            if (!a.isInMultiWindowMode()) {
                Ui.pill(a, "Se não dividir, use os apps recentes → “Tela dividida”");
            }
        } catch (Exception e) {
            App.skipNextLock = false;
            Ui.pill(a, "Não deu para abrir esse app");
        }
    }

    static void showHowTo(Activity a) {
        new MaterialAlertDialogBuilder(a)
                .setTitle("Usar em tela dividida")
                .setMessage("1. Abra os apps recentes (botão quadrado ou deslize de baixo para cima e segure).\n"
                        + "2. Toque no ícone do Rascunho de Frases no topo do cartão.\n"
                        + "3. Escolha “Tela dividida” e depois o outro app.")
                .setPositiveButton("Entendi", null)
                .show();
    }

    static List<AppEntry> installedApps(Context c) {
        PackageManager pm = c.getPackageManager();
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> infos = pm.queryIntentActivities(q, 0);
        List<AppEntry> apps = new ArrayList<>();
        for (ResolveInfo ri : infos) {
            if (ri.activityInfo == null || c.getPackageName().equals(ri.activityInfo.packageName)) continue;
            apps.add(new AppEntry(ri.loadLabel(pm), ri.loadIcon(pm),
                    new ComponentName(ri.activityInfo.packageName, ri.activityInfo.name)));
        }
        Collections.sort(apps, (x, y) -> x.label.toString().compareToIgnoreCase(y.label.toString()));
        return apps;
    }

    private static void pick(Activity a, String title, boolean withNone, Picked picked) {
        List<AppEntry> apps = installedApps(a);
        if (withNone) {
            apps.add(0, new AppEntry("Nenhum (perguntar toda vez)", null, null));
        }
        if (apps.isEmpty()) {
            Ui.pill(a, "Nenhum app encontrado");
            return;
        }
        ComponentName current = defaultApp(a);
        int iconSize = Ui.dp(a, 32);
        ArrayAdapter<AppEntry> adapter = new ArrayAdapter<AppEntry>(a, android.R.layout.simple_list_item_1, apps) {
            @NonNull
            @Override
            public View getView(int position, View convertView, @NonNull ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                AppEntry e = getItem(position);
                if (e != null) {
                    Drawable icon = e.icon != null ? e.icon.mutate() : null;
                    if (icon == null) {
                        icon = androidx.core.content.ContextCompat.getDrawable(a, R.drawable.ic_split);
                        if (icon != null) {
                            icon = icon.mutate();
                            icon.setTint(Ui.color(a, R.color.muted));
                        }
                    }
                    if (icon != null) icon.setBounds(0, 0, iconSize, iconSize);
                    tv.setCompoundDrawablesRelative(icon, null, null, null);
                    tv.setCompoundDrawablePadding(Ui.dp(a, 16));
                    tv.setTextSize(15);
                    boolean sel = withNone && (e.component == null ? current == null : e.component.equals(current));
                    tv.setTextColor(Ui.color(a, sel ? R.color.blue : R.color.ink));
                    tv.setTypeface(null, sel ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
                }
                return tv;
            }
        };
        new MaterialAlertDialogBuilder(a)
                .setTitle(title)
                .setAdapter(adapter, (d, which) -> picked.onPicked(apps.get(which).component))
                .setNegativeButton("Cancelar", null)
                .show();
    }
}
