package com.vttcaseiro.service;

import com.vttcaseiro.model.MapObject;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Troca de cena com o grupo junto: os tokens dos personagens (ficha de jogador, a vista) que estavam na cena anterior
 * aparecem na entrada da cena nova, um do lado do outro, sem cair em cima de ninguem. Quem ja tem token la fica onde
 * esta. Tambem junta as imagens de uma cena (pra pre-baixar a proxima da fila).
 */
public final class PartyArrival {
    private PartyArrival() {
    }

    /** Token de personagem do grupo (nao monstro, nao escondido). */
    public static boolean isParty(TokenModel t) {
        return t != null && t.getCharacterSheetId() != null && !t.getCharacterSheetId().isBlank()
                && t.getMobSheetId() == null && !t.isHiddenFromPlayers();
    }

    /** Copias (id novo) dos tokens do grupo de {@code from} que faltam em {@code to}, ja na entrada. Nao mexe em nada. */
    public static List<TokenModel> arrivals(SceneModel from, SceneModel to) {
        List<TokenModel> out = new ArrayList<>();
        if (from == null || to == null || !to.hasEntry()) return out;
        Set<String> there = new HashSet<>();
        for (TokenModel t : to.getTokens()) if (t.getCharacterSheetId() != null) there.add(t.getCharacterSheetId());
        double cell = Math.max(10, to.getGrid().getCellSize());
        int floor = to.getEntryFloor();
        List<double[]> taken = new ArrayList<>();
        for (TokenModel t : to.getTokens()) {
            if (t.getFloor() != floor) continue;
            taken.add(new double[]{t.getX(), t.getY(), t.getWidthCells() * cell, t.getHeightCells() * cell});
        }
        for (TokenModel t : from.getTokens()) {
            if (!isParty(t) || !there.add(t.getCharacterSheetId())) continue;
            TokenModel c = com.vttcaseiro.net.NetCodec.deepCopy(t, TokenModel.class);
            c.assignNewId();
            c.setFloor(floor);
            c.setInitiative(null);
            double w = c.getWidthCells() * cell, h = c.getHeightCells() * cell;
            double[] spot = freeSpot(to, to.getEntryX() - w / 2, to.getEntryY() - h / 2, w, h, cell, taken);
            c.setX(spot[0]);
            c.setY(spot[1]);
            taken.add(new double[]{spot[0], spot[1], w, h});
            out.add(c);
        }
        return out;
    }

    /** Primeiro lugar livre em espiral a partir de (x, y), encaixado na grade. */
    static double[] freeSpot(SceneModel s, double x, double y, double w, double h, double cell, List<double[]> taken) {
        double cells = Math.max(w, h) / cell;
        for (int r = 0; r <= 12; r++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dx = -r; dx <= r; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != r) continue;
                    double[] p = s.getGrid().snapTopLeft(x + dx * cell, y + dy * cell, cells);
                    if (!overlaps(p[0], p[1], w, h, taken)) return p;
                }
            }
        }
        return s.getGrid().snapTopLeft(x, y, cells);
    }

    private static boolean overlaps(double x, double y, double w, double h, List<double[]> taken) {
        double m = 0.5; // encostar nao conta
        for (double[] r : taken) {
            if (x + m < r[0] + r[2] && r[0] + m < x + w && y + m < r[1] + r[3] && r[1] + m < y + h) return true;
        }
        return false;
    }

    /** Todas as imagens que a cena usa (fundo, andares, tokens, objetos). */
    public static List<String> imageIds(SceneModel s) {
        Set<String> ids = new LinkedHashSet<>();
        if (s == null) return new ArrayList<>();
        if (s.getBackgroundImageAssetId() != null) ids.add(s.getBackgroundImageAssetId());
        if (s.hasFloors()) for (SceneModel.Floor f : s.getFloors()) if (f.imageAssetId != null) ids.add(f.imageAssetId);
        for (TokenModel t : s.getTokens()) if (t.getImageAssetId() != null && !t.isHiddenFromPlayers()) ids.add(t.getImageAssetId());
        for (MapObject o : s.getObjects()) if (o.getAssetId() != null && !o.isHidden()) ids.add(o.getAssetId());
        return new ArrayList<>(ids);
    }
}
