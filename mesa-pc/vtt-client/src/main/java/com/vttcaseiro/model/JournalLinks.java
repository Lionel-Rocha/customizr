package com.vttcaseiro.model;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Links entre anotacoes do diario: {@code [[Nome da pagina]]} (ou {@code [[Nome|texto mostrado]]}) aponta pra
 * anotacao com esse titulo, sem diferenca de maiuscula nem acento. Tambem acha quem cita uma pagina, o resumo
 * curto (pra previa ao passar o mouse) e o filtro por texto e #etiqueta.
 */
public final class JournalLinks {
    private JournalLinks() {
    }

    private static final Pattern LINK = Pattern.compile("\\[\\[([^\\[\\]\\n|]{1,120})(?:\\|([^\\[\\]\\n]{1,120}))?\\]\\]");

    /** Um pedaco do texto: normal ({@code target} null) ou link ({@code text} e o que aparece). */
    public record Part(String text, String target) {
        public boolean isLink() {
            return target != null;
        }
    }

    /** O texto em pedacos, na ordem. */
    public static List<Part> split(String text) {
        List<Part> parts = new ArrayList<>();
        if (text == null || text.isEmpty()) return parts;
        Matcher m = LINK.matcher(text);
        int last = 0;
        while (m.find()) {
            String target = m.group(1).strip();
            if (target.isEmpty()) continue;
            if (m.start() > last) parts.add(new Part(text.substring(last, m.start()), null));
            String shown = m.group(2) == null || m.group(2).isBlank() ? target : m.group(2).strip();
            parts.add(new Part(shown, target));
            last = m.end();
        }
        if (last < text.length()) parts.add(new Part(text.substring(last), null));
        return parts;
    }

    /** Os titulos citados no texto (sem repetir, na ordem). */
    public static Set<String> targets(String text) {
        Set<String> out = new LinkedHashSet<>();
        for (Part p : split(text)) if (p.isLink()) out.add(p.target());
        return out;
    }

    /** Minusculo, sem acento e com espacos simples (pra comparar titulos e procurar). */
    public static String key(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").strip();
    }

    /** A anotacao com esse titulo (null = nenhuma que eu possa ver). */
    public static Handout find(String target, Collection<Handout> pool) {
        String k = key(target);
        if (k.isEmpty() || pool == null) return null;
        for (Handout h : pool) if (h != null && key(h.getTitle()).equals(k)) return h;
        return null;
    }

    /** As outras anotacoes que tem um link pra esta. */
    public static List<Handout> citedBy(Handout page, Collection<Handout> pool) {
        List<Handout> out = new ArrayList<>();
        if (page == null || pool == null) return out;
        String k = key(page.getTitle());
        if (k.isEmpty()) return out;
        for (Handout h : pool) {
            if (h == null || h == page || h.getId().equals(page.getId())) continue;
            for (String t : targets(h.getText())) {
                if (key(t).equals(k)) {
                    out.add(h);
                    break;
                }
            }
        }
        return out;
    }

    /** O comeco do texto, sem os colchetes dos links, numa linha so. */
    public static String preview(Handout h, int max) {
        if (h == null) return "";
        StringBuilder sb = new StringBuilder();
        for (Part p : split(h.getText())) sb.append(p.text());
        String t = sb.toString().replaceAll("\\s+", " ").strip();
        return t.length() > max ? t.substring(0, Math.max(0, max - 1)).strip() + "…" : t;
    }

    /**
     * A anotacao passa no filtro? Cada palavra tem que aparecer no titulo ou no texto; palavra com # tem que ser
     * uma etiqueta dela (o comeco basta: "#pd" acha "pdm"). Filtro vazio: passa tudo.
     */
    public static boolean matches(Handout h, String filter) {
        if (h == null) return false;
        String f = key(filter);
        if (f.isEmpty()) return true;
        String body = key(h.getTitle()) + " " + key(h.getText());
        for (String word : f.split(" ")) {
            if (word.startsWith("#")) {
                String tag = word.substring(1);
                if (tag.isEmpty()) continue;
                boolean has = false;
                for (String t : h.getTags()) if (key(t).startsWith(tag)) has = true;
                if (!has) return false;
            } else if (!body.contains(word)) {
                return false;
            }
        }
        return true;
    }

    /** Todas as etiquetas usadas (sem repetir, em ordem alfabetica). */
    public static List<String> allTags(Collection<Handout> pool) {
        java.util.TreeMap<String, String> byKey = new java.util.TreeMap<>();
        if (pool != null) for (Handout h : pool) if (h != null) for (String t : h.getTags()) byKey.putIfAbsent(key(t), t);
        return new ArrayList<>(byKey.values());
    }
}
