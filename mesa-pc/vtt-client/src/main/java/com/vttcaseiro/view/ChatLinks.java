package com.vttcaseiro.view;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Nomes de magia e de condicao no texto do chat viram link (clicar abre a descricao). A lista de nomes vem de fora
 * (compendio da mesa + condicoes) e o padrao so e refeito quando ela muda.
 */
public final class ChatLinks {
    /** Pedaco do texto: link (name != null, o nome como esta na lista) ou texto comum. */
    public record Piece(String text, String name) {
        public boolean isLink() {
            return name != null;
        }
    }

    /** Nomes curtos demais ("Aid", "Light") pegariam palavras comuns: ficam de fora. */
    static final int MIN_LENGTH = 5;

    private final Supplier<Collection<String>> names;
    private final Consumer<String> open;
    private Pattern pattern;
    private java.util.Map<String, String> canonical = java.util.Map.of();
    private int builtFor = -1;

    public ChatLinks(Supplier<Collection<String>> names, Consumer<String> open) {
        this.names = names;
        this.open = open;
    }

    public void open(String name) {
        if (open != null) open.accept(name);
    }

    /** Separa o texto em pedacos comuns e links (nome inteiro, sem ligar pra maiuscula). */
    public synchronized List<Piece> split(String text) {
        List<Piece> out = new ArrayList<>();
        if (text == null || text.isEmpty()) return out;
        rebuildIfNeeded();
        if (pattern == null) {
            out.add(new Piece(text, null));
            return out;
        }
        Matcher m = pattern.matcher(text);
        int at = 0;
        while (m.find()) {
            if (m.start() > at) out.add(new Piece(text.substring(at, m.start()), null));
            String found = m.group();
            out.add(new Piece(found, canonical.getOrDefault(found.toLowerCase(Locale.ROOT), found)));
            at = m.end();
        }
        if (at < text.length()) out.add(new Piece(text.substring(at), null));
        return out;
    }

    public boolean hasLink(String text) {
        return split(text).stream().anyMatch(Piece::isLink);
    }

    private void rebuildIfNeeded() {
        Collection<String> all = names == null ? List.of() : names.get();
        int key = all.hashCode();
        if (key == builtFor) return;
        builtFor = key;
        java.util.Map<String, String> canon = new java.util.HashMap<>();
        for (String n : all) {
            if (n == null) continue;
            String s = n.strip();
            if (s.length() >= MIN_LENGTH) canon.putIfAbsent(s.toLowerCase(Locale.ROOT), s);
        }
        canonical = canon;
        if (canon.isEmpty()) {
            pattern = null;
            return;
        }
        // os mais longos primeiro: "Greater Invisibility" ganha de "Invisibility"
        List<String> sorted = new ArrayList<>(canon.values());
        sorted.sort(Comparator.comparingInt(String::length).reversed());
        StringBuilder re = new StringBuilder("(?<![\\p{L}\\p{N}])(?:");
        for (int i = 0; i < sorted.size(); i++) {
            if (i > 0) re.append('|');
            re.append(Pattern.quote(sorted.get(i)));
        }
        re.append(")(?![\\p{L}\\p{N}])");
        pattern = Pattern.compile(re.toString(), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }
}
