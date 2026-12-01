package com.vttcaseiro.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;

/**
 * Um assunto que a mesa combinou de evitar. Anonimo: nao guarda quem escreveu nem quando, e a lista fica em ordem
 * alfabetica (a ordem de chegada nao entrega ninguem). Quem escreveu pode tirar com a chave que ficou so com ele.
 */
public class SafetyLimit {

    /** LINE: nao aparece no jogo. VEIL: pode existir, mas fora de cena. */
    public enum Kind { LINE, VEIL }

    public static final int MAX = 60;
    public static final int MAX_TEXT = 200;

    private Kind kind = Kind.LINE;
    private String text = "";
    /** SHA-256 da chave de quem escreveu (a chave nunca e guardada). */
    private String lock = "";

    public SafetyLimit() {
    }

    public Kind getKind() { return kind == null ? Kind.LINE : kind; }
    public String getText() { return text == null ? "" : text; }

    /** @return false se esta vazio, repetido ou a lista esta cheia */
    public static boolean add(List<SafetyLimit> list, Kind kind, String text, String key) {
        String clean = clean(text);
        if (clean.isEmpty() || !validKey(key) || list.size() >= MAX
                || list.stream().anyMatch(l -> l.getText().equalsIgnoreCase(clean))) return false;
        SafetyLimit l = new SafetyLimit();
        l.kind = kind == null ? Kind.LINE : kind;
        l.text = clean;
        l.lock = hash(key);
        list.add(l);
        sort(list);
        return true;
    }

    /** Quem escreveu tira o seu (so com a chave certa). */
    public static boolean removeMine(List<SafetyLimit> list, String key) {
        return validKey(key) && list.removeIf(l -> hash(key).equals(l.lock));
    }

    private static boolean validKey(String key) {
        return key != null && key.length() >= 16 && key.length() <= 100;
    }

    void hideLock() {
        lock = "";
    }

    static void sanitize(List<SafetyLimit> list) {
        list.removeIf(l -> l == null || clean(l.text).isEmpty());
        while (list.size() > MAX) list.remove(list.size() - 1);
        for (SafetyLimit l : list) {
            l.text = clean(l.text);
            l.kind = l.getKind();
            if (l.lock == null || l.lock.length() > 64) l.lock = "";
        }
        sort(list);
    }

    private static void sort(List<SafetyLimit> list) {
        list.sort(Comparator.comparing(SafetyLimit::getKind).thenComparing(l -> l.getText().toLowerCase(java.util.Locale.ROOT)));
    }

    private static String clean(String s) {
        String one = s == null ? "" : s.replaceAll("\\s+", " ").strip();
        return one.length() > MAX_TEXT ? one.substring(0, MAX_TEXT).strip() : one;
    }

    private static String hash(String key) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
