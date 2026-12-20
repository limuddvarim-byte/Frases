package com.rascunhodefrases.app;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * As frases da lista separadas por dia, para "Apagar as frases de um dia" nas configurações. As
 * mesmas regras do app de computador (stats.mjs: dayGroups e dayLabel).
 */
final class Days {
    private static final String[] WEEK = {"Domingo", "Segunda-feira", "Terça-feira", "Quarta-feira", "Quinta-feira", "Sexta-feira", "Sábado"};
    private static final String[] MONTHS = {"janeiro", "fevereiro", "março", "abril", "maio", "junho", "julho", "agosto", "setembro", "outubro",
            "novembro", "dezembro"};

    private Days() {
    }

    /** Um dia com frases na lista: o começo do dia, o nome ("Hoje", "Ontem"...) e as frases. */
    static final class Group {
        final long start;
        final String label;
        final List<Long> ids = new ArrayList<>();

        Group(long start, String label) {
            this.start = start;
            this.label = label;
        }
    }

    /** Meia-noite do dia de t, no horário do aparelho. */
    static long startOf(long t) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(t);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    /** "Hoje", "Ontem" ou "Sexta-feira, 11 de dezembro" (com o ano, se não for o deste ano). */
    static String label(long start, long now) {
        long today = startOf(now);
        Calendar y = Calendar.getInstance();
        y.setTimeInMillis(today);
        y.add(Calendar.DAY_OF_MONTH, -1);
        if (startOf(start) == today) return "Hoje";
        if (start >= y.getTimeInMillis() && start < today) return "Ontem";
        Calendar d = Calendar.getInstance();
        d.setTimeInMillis(start);
        Calendar n = Calendar.getInstance();
        n.setTimeInMillis(now);
        String s = WEEK[d.get(Calendar.DAY_OF_WEEK) - 1] + ", " + d.get(Calendar.DAY_OF_MONTH) + " de " + MONTHS[d.get(Calendar.MONTH)];
        return d.get(Calendar.YEAR) != n.get(Calendar.YEAR) ? s + " de " + d.get(Calendar.YEAR) : s;
    }

    /** As frases da lista (ativas) por dia, do dia mais novo para o mais antigo. */
    static List<Group> groups(List<Phrase> phrases, long now) {
        Map<Long, Group> days = new LinkedHashMap<>();
        for (Phrase p : phrases) {
            if (p.status != Phrase.ACTIVE) continue;
            long start = startOf(p.createdAt);
            Group g = days.get(start);
            if (g == null) days.put(start, g = new Group(start, label(start, now)));
            g.ids.add(p.id);
        }
        List<Group> out = new ArrayList<>(days.values());
        out.sort((a, b) -> Long.compare(b.start, a.start));
        return out;
    }
}
