package com.vttcaseiro.app;

import com.vttcaseiro.library.ChatLogStore;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Busca no historico do chat: sem diferenca de maiuscula nem acento, mais recentes primeiro. */
public final class ChatSearch {
    private ChatSearch() {
    }

    /** Minusculo, sem acento e com espacos simples. */
    public static String normalize(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").strip();
    }

    /**
     * As linhas com {@code query} (ja normalizada) no texto ou no nome de quem escreveu, e desse autor se
     * {@code author} != null. No maximo {@code limit}, da mais nova pra mais velha. Busca vazia sem autor: nada.
     */
    public static List<ChatLogStore.Line> find(List<ChatLogStore.Line> lines, String query, String author, int limit) {
        List<ChatLogStore.Line> out = new ArrayList<>();
        String q = query == null ? "" : query;
        if (q.isEmpty() && author == null) return out;
        for (int i = lines.size() - 1; i >= 0 && out.size() < limit; i--) {
            ChatLogStore.Line l = lines.get(i);
            LogEntry e = l.entry();
            if (author != null && (e.author() == null || !e.author().equalsIgnoreCase(author))) continue;
            if (!q.isEmpty() && !normalize(e.text()).contains(q) && !normalize(e.author()).contains(q)) continue;
            out.add(l);
        }
        return out;
    }
}
