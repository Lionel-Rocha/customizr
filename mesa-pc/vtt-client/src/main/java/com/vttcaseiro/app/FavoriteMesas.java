package com.vttcaseiro.app;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Mesas fixadas no topo da tela de escolher mesa (preferencia deste computador: o caminho de cada mesa, um por
 * linha). Renomear leva o fixo junto; apagar tira.
 */
public final class FavoriteMesas {
    static final String PREF = "mesas.favoritas";

    private FavoriteMesas() {
    }

    private static String key(Path base, String name) {
        return base.resolve(name).toAbsolutePath().normalize().toString();
    }

    static Set<String> all() {
        Set<String> out = new LinkedHashSet<>();
        for (String line : AppSettings.getString(PREF, "").split("\n")) {
            if (!line.isBlank()) out.add(line.trim());
        }
        return out;
    }

    private static void save(Set<String> keys) {
        AppSettings.setString(PREF, String.join("\n", keys));
    }

    public static boolean isFavorite(Path base, String name) {
        return all().contains(key(base, name));
    }

    /** Fixa ou solta; devolve se ficou fixada. */
    public static boolean toggle(Path base, String name) {
        Set<String> keys = all();
        String k = key(base, name);
        boolean now = !keys.remove(k);
        if (now) keys.add(k);
        save(keys);
        return now;
    }

    public static void renamed(Path base, String from, String to) {
        Set<String> keys = all();
        if (keys.remove(key(base, from))) {
            keys.add(key(base, to));
            save(keys);
        }
    }

    public static void removed(Path base, String name) {
        Set<String> keys = all();
        if (keys.remove(key(base, name))) save(keys);
    }

    /** As fixadas primeiro (cada grupo na ordem que veio). */
    public static List<String> order(Path base, List<String> names) {
        Set<String> keys = all();
        List<String> fav = new ArrayList<>();
        List<String> rest = new ArrayList<>();
        for (String n : names) (keys.contains(key(base, n)) ? fav : rest).add(n);
        fav.addAll(rest);
        return fav;
    }
}
