package com.vttcaseiro.service;

import com.vttcaseiro.character.CharacterSheet;
import com.vttcaseiro.mob.MobSheet;
import com.vttcaseiro.model.OriginalForm;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Regras de invocar criaturas e mudar de forma, sem tela nem rede. */
public final class FormService {

    public static final int MAX_SUMMONS = 20;

    private FormService() {
    }

    // ------------------------------------------------------------------ transformacao

    /** Poe a forma no token (imagem, tamanho, visao). O PV continua o mesmo. @return como ele era */
    public static OriginalForm transform(TokenModel token, MobSheet form, String imageAssetId, boolean keepsMind, boolean dropTempHp) {
        OriginalForm o = new OriginalForm();
        o.imageAssetId = token.getImageAssetId();
        o.imagePath = token.getImagePath();
        o.imageData = token.getImageData();
        o.widthCells = token.getWidthCells();
        o.heightCells = token.getHeightCells();
        o.visionFeet = token.getVisionFeet();
        o.dropTempHp = dropTempHp;
        token.setForm(form.getId(), keepsMind);
        if (imageAssetId != null) {
            token.setImageAssetId(imageAssetId);
            token.setImagePath(null);
            token.setImageData(null);
        }
        double cells = TokenLink.cellsForSize(form.getSize());
        token.setWidthCells(cells);
        token.setHeightCells(cells);
        token.setVisionFeet(com.vttcaseiro.vision.Visibility.darkvisionFeet(form.getSenses()));
        return o;
    }

    /**
     * Volta a forma original. Sem {@code o} (token copiado, campanha trocada) usa o que der da ficha dele.
     */
    public static void revert(TokenModel token, OriginalForm o, CharacterSheet sheet, MobSheet own) {
        token.setForm(null, false);
        if (o != null) {
            token.setImageAssetId(o.imageAssetId);
            token.setImagePath(o.imagePath);
            token.setImageData(o.imageData);
            token.setWidthCells(o.widthCells);
            token.setHeightCells(o.heightCells);
            token.setVisionFeet(o.visionFeet);
            return;
        }
        TokenModel fresh = sheet != null ? TokenLink.tokenFromSheet(sheet) : own != null ? TokenLink.tokenFromMob(own, own.getName()) : null;
        if (fresh == null) return; // nao sabe como era: fica a imagem, mas sem a forma
        token.setImageAssetId(fresh.getImageAssetId());
        token.setImagePath(fresh.getImagePath());
        token.setImageData(fresh.getImageData());
        token.setWidthCells(fresh.getWidthCells());
        token.setHeightCells(fresh.getHeightCells());
        if (sheet == null) token.setVisionFeet(fresh.getVisionFeet());
    }

    // ------------------------------------------------------------------ invocacao

    /**
     * Cria as criaturas em volta de quem invocou, com o mesmo dono (quem joga com ele joga com elas).
     *
     * @param mapWidth  largura do mapa em pixels (0 = sem limite)
     * @param mapHeight altura do mapa em pixels (0 = sem limite)
     */
    public static List<TokenModel> summon(SceneModel scene, TokenModel summoner, MobSheet mob, int count,
                                          boolean concentration, boolean sameInitiative, double mapWidth, double mapHeight) {
        List<TokenModel> out = new ArrayList<>();
        int n = Math.max(1, Math.min(MAX_SUMMONS, count));
        Set<String> names = new HashSet<>();
        for (TokenModel t : scene.getTokens()) names.add(t.getName());
        List<TokenModel> placed = new ArrayList<>(scene.onFloor(scene.getTokens(), scene.floorOf(summoner)));
        for (int i = 0; i < n; i++) {
            TokenModel t = TokenLink.tokenFromMob(mob, freeName(mob.getName(), names));
            names.add(t.getName());
            t.setOwnerId(summoner.getOwnerId());
            t.setHiddenFromPlayers(summoner.isHiddenFromPlayers());
            t.setHpVisibleToAll(summoner.getOwnerId() != null || summoner.isHpVisibleToAll());
            t.setElevationFeet(summoner.getElevationFeet());
            t.setFloor(summoner.getFloor());
            t.setSummoner(summoner.getId(), concentration);
            if (sameInitiative) t.setInitiative(summoner.getInitiative());
            double[] at = freeSpot(scene, placed, summoner, t, mapWidth, mapHeight);
            t.setX(at[0]);
            t.setY(at[1]);
            placed.add(t);
            out.add(t);
        }
        return out;
    }

    private static String freeName(String base, Set<String> used) {
        if (!used.contains(base)) return base;
        int i = 2;
        while (used.contains(base + " " + i)) i++;
        return base + " " + i;
    }

    /** Procura em aneis cada vez maiores; sem lugar livre, fica em cima de quem invocou. */
    private static double[] freeSpot(SceneModel scene, List<TokenModel> placed, TokenModel summoner, TokenModel t,
                                     double mapWidth, double mapHeight) {
        double cell = Math.max(1, scene.getGrid().getCellSize());
        double w = t.getWidthCells() * cell, h = t.getHeightCells() * cell;
        double step = cell / (t.getWidthCells() < 1 ? 2 : 1);
        int from = (int) Math.ceil(Math.max(w, h) / step);
        int to = (int) Math.ceil(Math.max(summoner.getWidthCells(), summoner.getHeightCells()) * cell / step);
        for (int ring = 1; ring <= 14; ring++) {
            double[] best = null;
            double bestDistance = Double.MAX_VALUE;
            int lo = -from - ring + 1, hi = to + ring - 1;
            for (int dy = lo; dy <= hi; dy++) {
                for (int dx = lo; dx <= hi; dx++) {
                    if (dy != lo && dy != hi && dx != lo && dx != hi) continue; // so a borda do anel
                    double[] p = scene.getGrid().snapTopLeft(summoner.getX() + dx * step, summoner.getY() + dy * step, t.getWidthCells());
                    if (p[0] < 0 || p[1] < 0 || mapWidth > 0 && p[0] + w > mapWidth + 1 || mapHeight > 0 && p[1] + h > mapHeight + 1) continue;
                    if (placed.stream().anyMatch(o -> overlaps(o, p[0], p[1], w, h, cell))) continue;
                    double distance = Math.hypot(p[0] - summoner.getX(), p[1] - summoner.getY());
                    if (distance < bestDistance) {
                        best = p;
                        bestDistance = distance;
                    }
                }
            }
            if (best != null) return best;
        }
        return new double[]{summoner.getX(), summoner.getY()};
    }

    private static boolean overlaps(TokenModel o, double x, double y, double w, double h, double cell) {
        double slack = cell * 0.1;
        return x + slack < o.getX() + o.getWidthCells() * cell && o.getX() + slack < x + w
                && y + slack < o.getY() + o.getHeightCells() * cell && o.getY() + slack < y + h;
    }

    public static List<TokenModel> summonsOf(SceneModel scene, TokenModel summoner) {
        return scene.getTokens().stream().filter(t -> summoner.getId().equals(t.getSummonerId())).toList();
    }

    public static boolean concentrating(TokenModel t) {
        return t.getEffects().stream().anyMatch(e -> e != null && e.startsWith("Concentrando"));
    }
}
