package com.vttcaseiro.service;

import com.vttcaseiro.model.MapObject;

/**
 * Objetos que ficam por cima dos tokens e reagem a quem esta embaixo: telhado (esconde o interior; some pra quem
 * tem um token la dentro) e copa (arvore, ponte, toldo: fica transparente quando alguem passa embaixo).
 */
public final class CoverRules {
    private CoverRules() {
    }

    /** O ponto (centro do token) esta embaixo do objeto, contando o giro dele? */
    public static boolean contains(MapObject o, double px, double py) {
        double cx = o.getX() + o.getWidth() / 2;
        double cy = o.getY() + o.getHeight() / 2;
        double a = Math.toRadians(-o.getRotation());
        double dx = px - cx;
        double dy = py - cy;
        double lx = dx * Math.cos(a) - dy * Math.sin(a);
        double ly = dx * Math.sin(a) + dy * Math.cos(a);
        return Math.abs(lx) <= o.getWidth() / 2 && Math.abs(ly) <= o.getHeight() / 2;
    }

    /**
     * Opacidade do objeto pra quem olha. {@code gmView}: mestre vendo como mestre (telhado meio transparente pra ele
     * trabalhar). {@code anyUnder}: algum token visivel embaixo; {@code mineUnder}: um token "meu" (que eu controlo
     * ou pelos olhos de quem eu vejo) embaixo.
     */
    public static double opacity(String cover, boolean gmView, boolean anyUnder, boolean mineUnder) {
        if (MapObject.COVER_ROOF.equals(cover)) {
            if (gmView) return anyUnder ? 0.15 : 0.5;
            return mineUnder ? 0 : 1;
        }
        if (MapObject.COVER_CANOPY.equals(cover)) return anyUnder ? 0.3 : 1;
        return 1;
    }
}
