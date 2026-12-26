package com.vttcaseiro.service;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Fichas que eu apaguei e o servidor ainda nao confirmou. Se outro PC mandou uma copia dela bem na hora (o dono
 * editando, um token mexendo nos PV), o servidor espalha essa copia antes do apagar: sem isto a ficha voltava pra
 * lista com "Ficha sincronizada" e so sumia de novo quando o apagar chegava.
 */
public final class DeletingSheets {
    private final Set<String> ids = ConcurrentHashMap.newKeySet();

    /** Apaguei agora: copias que chegarem antes da confirmacao ficam de fora. */
    public void mark(String id) {
        if (id != null) ids.add(id);
    }

    /** O servidor confirmou o apagar (ou eu recuperei a ficha): volta ao normal. */
    public void done(String id) {
        if (id != null) ids.remove(id);
    }

    public boolean ignoresSync(String id) {
        return id != null && ids.contains(id);
    }

    /** Saiu ou entrou de novo na mesa: o servidor manda a lista de apagadas outra vez. */
    public void clear() {
        ids.clear();
    }
}
