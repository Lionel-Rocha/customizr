package com.vttcaseiro.service;

import com.vttcaseiro.model.MapObject;
import com.vttcaseiro.model.SceneModel;

import java.util.Locale;

/**
 * Cicatrizes do mapa: onde alguem caiu a 0 PV fica uma mancha de sangue; onde uma magia de fogo, raio ou acido
 * pegou, o chao fica chamuscado; frio deixa gelo. Ficam na cena (o mestre limpa quando quiser).
 */
public final class ScarRules {
    /** Mais que isso numa cena: a mais antiga sai. */
    public static final int MAX_PER_SCENE = 60;

    private ScarRules() {
    }

    /** Que marca o tipo de dano deixa no chao (null = nenhuma). */
    public static String kindForDamage(String damageType) {
        if (damageType == null) return null;
        return switch (damageType.strip().toLowerCase(Locale.ROOT)) {
            case "fire", "fogo", "lightning", "raio", "eletrico", "elétrico", "acid", "acido", "ácido" -> MapObject.SCAR_BURN;
            case "cold", "frio" -> MapObject.SCAR_FROST;
            default -> null;
        };
    }

    /** A marca, centrada em (cx, cy), do tamanho certo pra casa da cena. */
    public static MapObject make(String kind, double cx, double cy, double cell, int floor) {
        double c = Math.max(10, cell);
        double size = MapObject.SCAR_BLOOD.equals(kind) ? c * 1.1 : c * 2.2;
        MapObject o = new MapObject(null, cx - size / 2, cy - size / 2, size, size);
        o.setScar(kind);
        o.setName(MapObject.SCAR_BLOOD.equals(kind) ? "Cicatriz: sangue" : MapObject.SCAR_BURN.equals(kind)
                ? "Cicatriz: chão queimado" : "Cicatriz: gelo");
        o.setLocked(true);
        o.setFloor(floor);
        o.setRotation(Math.abs(o.getId().hashCode()) % 360);
        return o;
    }

    /**
     * Poe a marca na cena (embaixo dos outros objetos). Nao repete a mesma marca quase no mesmo lugar; passou do
     * limite, a mais antiga sai. Devolve se mudou alguma coisa.
     */
    public static boolean add(SceneModel scene, MapObject scar) {
        if (scene == null || scar == null || !scar.isScar()) return false;
        double cell = Math.max(10, scene.getGrid().getCellSize());
        double cx = scar.getX() + scar.getWidth() / 2, cy = scar.getY() + scar.getHeight() / 2;
        for (MapObject o : scene.getObjects()) {
            if (!scar.getScar().equals(o.getScar()) || o.getFloor() != scar.getFloor()) continue;
            double ox = o.getX() + o.getWidth() / 2, oy = o.getY() + o.getHeight() / 2;
            if (Math.hypot(ox - cx, oy - cy) < cell * 0.5) return false;
        }
        int scars = (int) scene.getObjects().stream().filter(MapObject::isScar).count();
        // as novas entram no comeco da lista: a mais antiga e a ultima
        for (int i = scene.getObjects().size() - 1; i >= 0 && scars >= MAX_PER_SCENE; i--) {
            if (scene.getObjects().get(i).isScar()) {
                scene.getObjects().remove(i);
                scars--;
            }
        }
        if (scene.getObjects().size() >= SceneModel.MAX_OBJECTS) return false;
        scene.getObjects().add(0, scar);
        return true;
    }

    /** Tira todas as marcas da cena; devolve quantas. */
    public static int clear(SceneModel scene) {
        if (scene == null) return 0;
        int before = scene.getObjects().size();
        scene.getObjects().removeIf(MapObject::isScar);
        return before - scene.getObjects().size();
    }
}
