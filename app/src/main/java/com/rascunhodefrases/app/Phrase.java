package com.rascunhodefrases.app;

/** Uma frase salva. O conteúdo guarda o texto e a formatação (ver SpanCodec). */
public final class Phrase {
    public static final int ACTIVE = 0;
    public static final int LEARNED = 1;
    public static final int DELETED = 2;

    public long id;
    public String content;
    public String plain;
    public long createdAt;
    public int status;
    public long statusAt;
    /** Id que vale em todos os aparelhos (sincronização). */
    public String uid;
    /** Hora da última mudança: na sincronização, a mais nova vence. */
    public long modified;
    /** Tradução de cada parte da frase (JSON do ChatGPT, ver Gpt.Chunk), ou null. */
    public String tr;
    /** Meaning: explicação em inglês do negrito/sublinhado (JSON, ver Gpt.Meaning), ou null. */
    public String mn;
    /** "Como entender" as partes difíceis, que vem com a tradução linha a linha (JSON, ver Gpt.Note), ou null. */
    public String nt;
}
