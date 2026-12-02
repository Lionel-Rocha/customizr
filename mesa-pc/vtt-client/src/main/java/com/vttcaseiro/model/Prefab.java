package com.vttcaseiro.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Conjunto pronto (acampamento, taverna, ponte): objetos, paredes, portas e luzes guardados juntos, com a posicao contada
 * a partir do canto de cima da area escolhida. Da pra carimbar em qualquer cena da mesa.
 */
public class Prefab {
    public static final int MAX_PARTS = 500;

    private String name = "";
    private double width;
    private double height;
    private List<MapObject> objects = new ArrayList<>();
    private List<Wall> walls = new ArrayList<>();
    private List<MapLight> lights = new ArrayList<>();

    public String getName() { return name == null ? "" : name; }
    public void setName(String name) { this.name = name == null ? "" : name.strip(); }
    public double getWidth() { return width; }
    public double getHeight() { return height; }
    public void setSize(double w, double h) {
        width = Math.max(0, w);
        height = Math.max(0, h);
    }
    public List<MapObject> getObjects() { return objects == null ? objects = new ArrayList<>() : objects; }
    public List<Wall> getWalls() { return walls == null ? walls = new ArrayList<>() : walls; }
    public List<MapLight> getLights() { return lights == null ? lights = new ArrayList<>() : lights; }

    public int parts() {
        return getObjects().size() + getWalls().size() + getLights().size();
    }

    /** O que esta dentro do retangulo, neste andar (objeto e luz pelo centro, parede pelas duas pontas). */
    public static Prefab capture(SceneModel scene, int floor, double x, double y, double w, double h) {
        double x0 = Math.min(x, x + w), y0 = Math.min(y, y + h), x1 = Math.max(x, x + w), y1 = Math.max(y, y + h);
        Prefab p = new Prefab();
        p.setSize(x1 - x0, y1 - y0);
        java.util.function.BiPredicate<Double, Double> in = (px, py) -> px >= x0 && px <= x1 && py >= y0 && py <= y1;
        for (MapObject o : scene.onFloor(scene.getObjects(), floor)) {
            if (in.test(o.getX() + o.getWidth() / 2, o.getY() + o.getHeight() / 2)) p.getObjects().add(o.copyAt(-x0, -y0, 0));
        }
        for (Wall wl : scene.onFloor(scene.getWalls(), floor)) {
            if (in.test(wl.getX1(), wl.getY1()) && in.test(wl.getX2(), wl.getY2())) p.getWalls().add(wl.copyAt(-x0, -y0, 0));
        }
        for (MapLight l : scene.onFloor(scene.getLights(), floor)) {
            if (in.test(l.getX(), l.getY())) p.getLights().add(l.copyAt(-x0, -y0, 0));
        }
        return p;
    }

    /** Pecas novas (ids novos) com o canto de cima em (x, y), no andar dado. */
    public Prefab placedAt(double x, double y, int floor) {
        Prefab p = new Prefab();
        p.setName(getName());
        p.setSize(width, height);
        for (MapObject o : getObjects()) p.getObjects().add(o.copyAt(x, y, floor));
        for (Wall wl : getWalls()) p.getWalls().add(wl.copyAt(x, y, floor));
        for (MapLight l : getLights()) p.getLights().add(l.copyAt(x, y, floor));
        return p;
    }
}
