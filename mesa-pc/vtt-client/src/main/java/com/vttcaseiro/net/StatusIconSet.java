package com.vttcaseiro.net;

import com.vttcaseiro.library.ImageAssetStore;

import java.util.LinkedHashMap;
import java.util.Map;

/** Lista de icones de condicao (nome -> id da imagem) que vem da rede: so nomes e ids no formato certo. */
public final class StatusIconSet {
    public static final int MAX = 200;

    private StatusIconSet() {
    }

    public static boolean validName(String name) {
        return name != null && name.matches("[A-Za-z0-9][A-Za-z0-9 _-]{0,39}");
    }

    public static Map<String, String> clean(Map<String, String> in) {
        Map<String, String> out = new LinkedHashMap<>();
        if (in == null) return out;
        for (Map.Entry<String, String> e : in.entrySet()) {
            if (out.size() >= MAX) break;
            if (validName(e.getKey()) && e.getValue() != null && ImageAssetStore.isValidAssetId(e.getValue())) {
                out.put(e.getKey(), e.getValue());
            }
        }
        return out;
    }
}
