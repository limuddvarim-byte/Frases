package com.rascunhodefrases.app;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.UnderlineSpan;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Converte texto formatado (negrito, itálico, sublinhado, riscado, cores, marca-texto, tamanho)
 * para JSON e de volta. Formato: {"t": "texto", "s": [["b", início, fim], ["fg", início, fim, cor], ...]}
 */
public final class SpanCodec {
    private SpanCodec() {
    }

    public static String encode(CharSequence cs) {
        JSONObject o = new JSONObject();
        JSONArray arr = new JSONArray();
        try {
            o.put("t", cs.toString());
            if (cs instanceof Spanned) {
                Spanned sp = (Spanned) cs;
                for (Object s : sp.getSpans(0, sp.length(), Object.class)) {
                    int a = sp.getSpanStart(s);
                    int b = sp.getSpanEnd(s);
                    if (a < 0 || b <= a) continue;
                    if ((sp.getSpanFlags(s) & Spanned.SPAN_COMPOSING) != 0) continue;
                    JSONArray e = toJson(s, a, b);
                    if (e != null) arr.put(e);
                }
            }
            o.put("s", arr);
        } catch (JSONException ignored) {
            // não acontece com valores finitos
        }
        return o.toString();
    }

    private static JSONArray toJson(Object s, int a, int b) throws JSONException {
        Class<?> c = s.getClass();
        JSONArray e = new JSONArray();
        if (c == StyleSpan.class) {
            int st = ((StyleSpan) s).getStyle();
            if (st == Typeface.BOLD) e.put("b");
            else if (st == Typeface.ITALIC) e.put("i");
            else if (st == Typeface.BOLD_ITALIC) e.put("bi");
            else return null;
            e.put(a).put(b);
        } else if (c == UnderlineSpan.class) {
            e.put("u").put(a).put(b);
        } else if (c == StrikethroughSpan.class) {
            e.put("x").put(a).put(b);
        } else if (c == ForegroundColorSpan.class || c == Night.Ink.class) {
            e.put("fg").put(a).put(b).put(((ForegroundColorSpan) s).getForegroundColor());
        } else if (c == BackgroundColorSpan.class || c == Night.Mark.class) {
            e.put("bg").put(a).put(b).put(((BackgroundColorSpan) s).getBackgroundColor());
        } else if (c == RelativeSizeSpan.class) {
            e.put("sz").put(a).put(b).put((double) ((RelativeSizeSpan) s).getSizeChange());
        } else {
            return null;
        }
        return e;
    }

    public static SpannableStringBuilder decode(String json) {
        if (json == null) return new SpannableStringBuilder("");
        try {
            JSONObject o = new JSONObject(json);
            SpannableStringBuilder sb = new SpannableStringBuilder(o.optString("t", ""));
            JSONArray arr = o.optJSONArray("s");
            if (arr == null) return sb;
            int len = sb.length();
            for (int i = 0; i < arr.length(); i++) {
                JSONArray e = arr.optJSONArray(i);
                if (e == null || e.length() < 3) continue;
                int a = Math.max(0, Math.min(len, e.optInt(1)));
                int b = Math.max(0, Math.min(len, e.optInt(2)));
                if (b <= a) continue;
                Object span = fromJson(e);
                if (span != null) sb.setSpan(span, a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            return sb;
        } catch (JSONException ex) {
            return new SpannableStringBuilder(json);
        }
    }

    private static Object fromJson(JSONArray e) {
        switch (e.optString(0)) {
            case "b":
                return new StyleSpan(Typeface.BOLD);
            case "i":
                return new StyleSpan(Typeface.ITALIC);
            case "bi":
                return new StyleSpan(Typeface.BOLD_ITALIC);
            case "u":
                return new UnderlineSpan();
            case "x":
                return new StrikethroughSpan();
            case "fg":
                return new Night.Ink(e.optInt(3));
            case "bg":
                return new Night.Mark(e.optInt(3));
            case "sz":
                return new RelativeSizeSpan((float) e.optDouble(3, 1.0));
            default:
                return null;
        }
    }

    public static String plain(String json) {
        return decode(json).toString();
    }

    /** Tira espaços do começo e do fim mantendo a formatação. */
    public static SpannableStringBuilder trim(SpannableStringBuilder sb) {
        int end = sb.length();
        while (end > 0 && Character.isWhitespace(sb.charAt(end - 1))) end--;
        if (end < sb.length()) sb.delete(end, sb.length());
        int start = 0;
        while (start < sb.length() && Character.isWhitespace(sb.charAt(start))) start++;
        if (start > 0) sb.delete(0, start);
        return sb;
    }
}
