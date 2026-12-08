package com.vttcaseiro.app;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * Favoritos do compendio (magias, itens, monstros que voce sempre procura). Ficam nas preferencias deste
 * computador, valem pra todas as mesas; aparecem com estrela e no topo da busca.
 */
public final class CompendiumFavorites {
    static final String KEY = "compendio.favoritos";
    public static final int MAX = 300;

    private CompendiumFavorites() {
    }

    public static Set<String> load() {
        return parse(AppSettings.getString(KEY, ""));
    }

    public static boolean isFavorite(String id) {
        return id != null && load().contains(id);
    }

    /** Liga/desliga; devolve se ficou favorito. */
    public static boolean toggle(String id) {
        if (id == null || id.isBlank()) return false;
        Set<String> set = load();
        boolean now = !set.remove(id);
        if (now) set.add(id);
        AppSettings.setString(KEY, format(set));
        return now;
    }

    static Set<String> parse(String text) {
        Set<String> out = new LinkedHashSet<>();
        if (text == null) return out;
        for (String s : text.split("\n")) {
            String t = s.strip();
            if (!t.isEmpty() && out.size() < MAX) out.add(t);
        }
        return out;
    }

    static String format(Collection<String> ids) {
        List<String> list = new ArrayList<>();
        for (String id : ids) if (id != null && !id.isBlank() && !id.contains("\n")) list.add(id.strip());
        // passou do limite: os mais antigos saem
        if (list.size() > MAX) list = list.subList(list.size() - MAX, list.size());
        return String.join("\n", list);
    }

    /** Os favoritos primeiro (na ordem que vieram), depois o resto. */
    public static <T> List<T> favoritesFirst(List<T> items, Function<T, String> id, Set<String> favorites) {
        List<T> fav = new ArrayList<>();
        List<T> rest = new ArrayList<>();
        for (T t : items) (favorites.contains(id.apply(t)) ? fav : rest).add(t);
        fav.addAll(rest);
        return fav;
    }
}
