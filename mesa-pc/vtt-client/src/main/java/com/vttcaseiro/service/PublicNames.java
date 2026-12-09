package com.vttcaseiro.service;

import com.vttcaseiro.model.TokenModel;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Nome falso do token pros jogadores ("Figura encapuzada" em vez de "Lich"): troca o nome real nos textos que saem
 * pro chat (anuncios do mestre, rotulos de rolagem). O servidor troca o nome nos dados do token (ver GameServer).
 */
public final class PublicNames {
    private PublicNames() {
    }

    /** "Orc 3" -> "Orc" (o nome da ficha do monstro tambem aparece nos textos). */
    static String baseName(String name) {
        return name == null ? "" : name.replaceAll("\\s*#?\\d+$", "").strip();
    }

    /**
     * Troca no texto os nomes reais dos tokens com nome pros jogadores. O nome sem o numero ("Orc") so e trocado se
     * nenhum token visivel com o mesmo nome base estiver sem nome falso (senao esconderia o outro Orc a toa).
     */
    public static String mask(String text, Collection<TokenModel> tokens) {
        if (text == null || text.isEmpty() || tokens == null) return text;
        Map<String, String> swap = new LinkedHashMap<>();
        Map<String, Boolean> baseAllMasked = new LinkedHashMap<>();
        Map<String, String> basePublic = new LinkedHashMap<>();
        for (TokenModel t : tokens) {
            String real = t.getName() == null ? "" : t.getName().strip();
            if (real.isEmpty()) continue;
            String base = baseName(real).toLowerCase(Locale.ROOT);
            boolean masked = t.hasPublicName();
            baseAllMasked.merge(base, masked, Boolean::logicalAnd);
            if (!masked) continue;
            swap.putIfAbsent(real.toLowerCase(Locale.ROOT), t.getPublicName());
            basePublic.putIfAbsent(base, t.getPublicName());
        }
        for (Map.Entry<String, String> b : basePublic.entrySet()) {
            if (Boolean.TRUE.equals(baseAllMasked.get(b.getKey())) && !b.getKey().isEmpty()) swap.putIfAbsent(b.getKey(), b.getValue());
        }
        if (swap.isEmpty()) return text;
        List<String> keys = new ArrayList<>(swap.keySet());
        keys.sort(Comparator.comparingInt(String::length).reversed());
        StringBuilder re = new StringBuilder("(?<![\\p{L}\\p{N}])(?:");
        for (int i = 0; i < keys.size(); i++) {
            if (i > 0) re.append('|');
            re.append(Pattern.quote(keys.get(i)));
        }
        re.append(")(?![\\p{L}\\p{N}])");
        Matcher m = Pattern.compile(re.toString(), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) m.appendReplacement(out, Matcher.quoteReplacement(swap.get(m.group().toLowerCase(Locale.ROOT))));
        m.appendTail(out);
        return out.toString();
    }
}
