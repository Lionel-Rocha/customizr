package com.vttcaseiro.model;

import java.util.Locale;
import java.util.Set;

/**
 * Efeito visual de magia no mapa (so enfeite, ninguem guarda): explosao numa area, raio de quem conjurou ate o alvo, ou
 * brilho de cura/encantamento num token. A cor vem do tipo de dano.
 */
public class MapEffect {
    public static final String BURST = "burst";
    public static final String BOLT = "bolt";
    public static final String GLOW = "glow";
    private static final Set<String> KINDS = Set.of(BURST, BOLT, GLOW);

    public String kind = BURST;
    public double x;
    public double y;
    /** De onde sai o raio (so BOLT). */
    public double fromX;
    public double fromY;
    /** Raio da explosao ou do brilho, em pixels do mapa. */
    public double radius = 70;
    /** Tipo de dano em ingles ("fire", "cold"...), "healing" ou null (cor neutra). */
    public String damageType;
    public int floor;

    public MapEffect() {
    }

    public static MapEffect burst(double x, double y, double radius, String damageType) {
        MapEffect e = new MapEffect();
        e.kind = BURST;
        e.x = x;
        e.y = y;
        e.radius = radius;
        e.damageType = damageType;
        return e;
    }

    public static MapEffect bolt(double fromX, double fromY, double x, double y, double radius, String damageType) {
        MapEffect e = burst(x, y, radius, damageType);
        e.kind = BOLT;
        e.fromX = fromX;
        e.fromY = fromY;
        return e;
    }

    public static MapEffect glow(double x, double y, double radius, String damageType) {
        MapEffect e = burst(x, y, radius, damageType);
        e.kind = GLOW;
        return e;
    }

    /** Veio da rede: so tipos conhecidos, numeros de verdade e tamanhos razoaveis. */
    public boolean valid() {
        return kind != null && KINDS.contains(kind) && Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(fromX)
                && Double.isFinite(fromY) && Double.isFinite(radius) && radius > 0 && radius <= 5000
                && (damageType == null || damageType.length() <= 20) && floor >= 0 && floor < 1000;
    }

    /** Cor (hex) do efeito pelo tipo de dano. */
    public static String colorOf(String damageType) {
        if (damageType == null) return "#E8A23E";
        return switch (damageType.toLowerCase(Locale.ROOT)) {
            case "fire" -> "#FF7A1A";
            case "cold" -> "#7FD8FF";
            case "lightning" -> "#FFF06A";
            case "thunder" -> "#B0C4FF";
            case "acid" -> "#8EE000";
            case "poison" -> "#4CAF50";
            case "necrotic" -> "#8E5BC9";
            case "radiant" -> "#FFE9A8";
            case "force" -> "#D46BFF";
            case "psychic" -> "#FF6BD6";
            case "healing" -> "#5CE07A";
            default -> "#E8A23E";
        };
    }
}
