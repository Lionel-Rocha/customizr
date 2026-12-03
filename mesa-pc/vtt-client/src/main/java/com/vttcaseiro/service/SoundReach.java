package com.vttcaseiro.service;

import com.vttcaseiro.model.MapSound;
import com.vttcaseiro.model.Wall;

import java.util.List;

/**
 * Quanto de um som do mapa cada pessoa ouve: cheio em cima dele, caindo ate sumir no fim do raio. Cada parede (ou
 * porta fechada) entre o som e quem ouve abafa; janela abafa menos; porta aberta nao abafa. Sem tela, pra testar.
 */
public final class SoundReach {
    /** Quanto passa por uma parede ou porta fechada. */
    public static final double THROUGH_WALL = 0.35;
    /** Quanto passa por uma janela. */
    public static final double THROUGH_WINDOW = 0.6;

    private SoundReach() {
    }

    /**
     * Volume de 0 a 1 (sem o volume do proprio som) pro melhor dos pontos de quem ouve (cada token da pessoa).
     *
     * @param pxPerFoot pixels do mapa por pe (casa / pes por casa)
     */
    public static double gain(MapSound s, List<double[]> listeners, List<Wall> walls, double pxPerFoot) {
        if (s == null || !s.isOn() || listeners == null || !(pxPerFoot > 0)) return 0;
        double best = 0;
        for (double[] p : listeners) best = Math.max(best, gain(s, p[0], p[1], walls, pxPerFoot));
        return best;
    }

    public static double gain(MapSound s, double lx, double ly, List<Wall> walls, double pxPerFoot) {
        if (s == null || !s.isOn() || !(pxPerFoot > 0)) return 0;
        double r = s.getRadiusFeet() * pxPerFoot;
        double d = Math.hypot(lx - s.getX(), ly - s.getY());
        if (!(r > 0) || d >= r) return 0;
        double g = 1 - d / r;
        if (s.isMuffled() && walls != null) {
            for (Wall w : walls) {
                if (w == null || !w.blocks()) continue;
                if (crosses(s.getX(), s.getY(), lx, ly, w.getX1(), w.getY1(), w.getX2(), w.getY2())) {
                    g *= w.isWindow() ? THROUGH_WINDOW : THROUGH_WALL;
                    if (g < 0.01) return 0;
                }
            }
        }
        return g;
    }

    /** Os segmentos AB e CD se cruzam (encostar na ponta nao conta)? */
    static boolean crosses(double ax, double ay, double bx, double by, double cx, double cy, double dx, double dy) {
        double d1 = cross(cx, cy, dx, dy, ax, ay);
        double d2 = cross(cx, cy, dx, dy, bx, by);
        double d3 = cross(ax, ay, bx, by, cx, cy);
        double d4 = cross(ax, ay, bx, by, dx, dy);
        return ((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0)) && ((d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0));
    }

    private static double cross(double ox, double oy, double ax, double ay, double bx, double by) {
        return (ax - ox) * (by - oy) - (ay - oy) * (bx - ox);
    }
}
