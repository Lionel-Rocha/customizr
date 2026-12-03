package com.vttcaseiro.service;

import com.vttcaseiro.model.Drawing;
import com.vttcaseiro.model.Fog;
import com.vttcaseiro.model.GridSettings;
import com.vttcaseiro.model.MapLight;
import com.vttcaseiro.model.MapObject;
import com.vttcaseiro.model.MapPin;
import com.vttcaseiro.model.MapZone;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.model.Wall;

import java.util.ArrayList;
import java.util.List;

/**
 * O mapa mudou de tamanho (a imagem esticou): leva junto tudo que esta nele, cada coisa no mesmo lugar do desenho.
 * Sem isto, tokens e paredes ficavam nas coordenadas antigas; o token podia acabar fora do mapa, e o jogador sem ver
 * nada. Tokens nao mudam de tamanho (seguem a casa); o resto estica com a imagem.
 */
public final class SceneScaler {
    private SceneScaler() {
    }

    /** De um mapa de oldW x oldH pra um de newW x newH (em pixels). Medida sem sentido: nao mexe em nada. */
    public static void scale(SceneModel scene, double oldW, double oldH, double newW, double newH) {
        if (!(oldW > 0) || !(oldH > 0) || !(newW > 0) || !(newH > 0)
                || !Double.isFinite(oldW + oldH + newW + newH)) return;
        double sx = newW / oldW, sy = newH / oldH;
        if (Math.abs(sx - 1) < 1e-9 && Math.abs(sy - 1) < 1e-9) return;
        GridSettings grid = scene.getGrid();
        double cell = Math.max(10, grid.getCellSize());
        for (TokenModel t : scene.getTokens()) {
            // pelo centro (o token nao muda de tamanho), sem sair do mapa
            double w = cell * t.getWidthCells(), h = cell * t.getHeightCells();
            t.setX(keep((t.getX() + w / 2) * sx - w / 2, newW - w));
            t.setY(keep((t.getY() + h / 2) * sy - h / 2, newH - h));
        }
        List<Wall> walls = new ArrayList<>();
        for (Wall w : scene.getWalls()) walls.add(w.scaled(sx, sy));
        scene.setWalls(walls);
        for (MapLight l : scene.getLights()) l.setPosition(l.getX() * sx, l.getY() * sy);
        for (com.vttcaseiro.model.MapSound m : scene.getSounds()) m.setPosition(m.getX() * sx, m.getY() * sy);
        for (MapPin p : scene.getPins()) p.setPosition(p.getX() * sx, p.getY() * sy);
        for (MapObject o : scene.getObjects()) {
            o.setPosition(o.getX() * sx, o.getY() * sy);
            o.setSize(o.getWidth() * sx, o.getHeight() * sy);
        }
        for (MapZone z : scene.getZones()) z.setBounds(z.getX() * sx, z.getY() * sy, z.getWidth() * sx, z.getHeight() * sy);
        for (Drawing d : scene.getDrawings()) {
            List<Double> pts = new ArrayList<>(d.getPoints());
            for (int i = 0; i + 1 < pts.size(); i += 2) {
                pts.set(i, pts.get(i) * sx);
                pts.set(i + 1, pts.get(i + 1) * sy);
            }
            d.setPoints(pts);
        }
        scaleFog(scene, scene.getFog(), cell, newW, newH, sx, sy);
        for (SceneModel.Floor f : scene.getFloors()) {
            if (f.id != 0) scaleFog(scene, scene.fogAt(f.id), cell, newW, newH, sx, sy);
        }
    }

    private static double keep(double v, double max) {
        return Math.max(0, Math.min(Math.max(0, max), v));
    }

    /** Cada casa nova fica revelada se o lugar dela no desenho ja estava. */
    private static void scaleFog(SceneModel scene, Fog fog, double cell, double newW, double newH, double sx, double sy) {
        if (fog == null || fog.revealedCount() == 0 || scene.getGrid().isHex()) return; // hexagono: fica como esta
        int cols = (int) Math.min(2000, Math.ceil(newW / cell)), rows = (int) Math.min(2000, Math.ceil(newH / cell));
        List<int[]> open = new ArrayList<>();
        for (int c = 0; c < cols; c++) {
            for (int r = 0; r < rows; r++) {
                if (fog.isRevealed((int) Math.floor((c + 0.5) / sx), (int) Math.floor((r + 0.5) / sy))) open.add(new int[]{c, r});
            }
        }
        fog.coverAll();
        fog.setCells(open, true);
    }
}
