package com.vttcaseiro.service;

import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;

import java.util.Map;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;

/** Que andares da cena cada pessoa acompanha (a mesma conta no servidor, no programa e no navegador). */
public final class FloorRules {

    private FloorRules() {
    }

    /** Token de jogador que os outros podem ver. */
    public static boolean playerToken(TokenModel t) {
        return !t.isHiddenFromPlayers() && (t.getOwnerId() != null || t.getCharacterSheetId() != null);
    }

    /** Os andares dos meus tokens; sem token, o andar onde esta a maior parte do grupo. Nunca vazio. */
    public static SortedSet<Integer> floorsOf(SceneModel scene, Predicate<TokenModel> mine, Predicate<TokenModel> player) {
        SortedSet<Integer> out = new TreeSet<>();
        if (scene.hasFloors()) {
            for (TokenModel t : scene.getTokens()) {
                if (!t.isHiddenFromPlayers() && mine.test(t)) out.add(scene.floorOf(t));
            }
        }
        if (out.isEmpty()) out.add(groupFloor(scene, player));
        return out;
    }

    /** Onde esta a maior parte dos tokens dos jogadores (empate: o menor numero; ninguem: a base). */
    public static int groupFloor(SceneModel scene, Predicate<TokenModel> player) {
        if (!scene.hasFloors()) return 0;
        Map<Integer, Integer> count = new TreeMap<>();
        for (TokenModel t : scene.getTokens()) {
            if (!t.isHiddenFromPlayers() && player.test(t)) count.merge(scene.floorOf(t), 1, Integer::sum);
        }
        int best = 0, most = 0;
        for (Map.Entry<Integer, Integer> e : count.entrySet()) {
            if (e.getValue() > most) {
                most = e.getValue();
                best = e.getKey();
            }
        }
        return best;
    }
}
