package com.vttcaseiro.service;

import com.vttcaseiro.model.TokenModel;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * "Ir ate o meu token": quais tokens da cena sao "meus" (ligados a ficha ou com dono, que eu controlo, nao os "de
 * todos") e qual vem depois do ultimo que a tela foi buscar (apertar de novo passa pro proximo).
 */
public final class MyTokens {
    private MyTokens() {
    }

    public static List<TokenModel> mine(List<TokenModel> tokens, Predicate<TokenModel> controls, int floor) {
        List<TokenModel> out = new ArrayList<>();
        if (tokens == null) return out;
        for (TokenModel t : tokens) {
            if (t == null || t.getFloor() != floor || t.isForEveryone()) continue;
            if (t.getCharacterSheetId() == null && t.getOwnerId() == null) continue;
            if (controls != null && !controls.test(t)) continue;
            out.add(t);
        }
        return out;
    }

    /** O proximo depois de {@code lastId} (dando a volta); o primeiro se nao tiver ultimo; null se nao tiver nenhum. */
    public static TokenModel next(List<TokenModel> mine, String lastId) {
        if (mine == null || mine.isEmpty()) return null;
        if (lastId != null) {
            for (int i = 0; i < mine.size(); i++) {
                if (lastId.equals(mine.get(i).getId())) return mine.get((i + 1) % mine.size());
            }
        }
        return mine.get(0);
    }
}
