package com.vttcaseiro.model;

import java.util.UUID;

/**
 * Luz fixa no mapa (tocha na parede, fogueira, vitral, lustre): luz plena ate um raio e penumbra alem dele, como as
 * fontes do Livro do Jogador 2024. Liga e apaga. So o mestre poe e mexe; o jogador ve so a luz.
 */
public class MapLight implements OnFloor {
    /** Andar da cena (0 = base). */
    private int floor;

    @Override public int getFloor() { return floor; }
    @Override public void setFloor(int floor) { this.floor = Math.max(0, floor); }

    public static final int MAX_FEET = 1000;

    private String id = UUID.randomUUID().toString();
    private String name = "Luz";
    private double x;
    private double y;
    private int brightFeet = 20;
    private int dimFeet = 20;
    private boolean on = true;

    public MapLight() {
    }

    public MapLight(String name, double x, double y, int brightFeet, int dimFeet) {
        setName(name);
        setPosition(x, y);
        setBrightFeet(brightFeet);
        setDimFeet(dimFeet);
    }

    /** Copia com id novo, deslocada, no andar dado (conjuntos prontos). */
    public MapLight copyAt(double dx, double dy, int toFloor) {
        MapLight l = new MapLight(getName(), x + dx, y + dy, brightFeet, dimFeet);
        l.on = on;
        l.flicker = flicker;
        l.setFloor(toFloor);
        return l;
    }

    public String getId() { return id; }
    public String getName() { return name == null ? "Luz" : name; }
    public void setName(String name) {
        String n = name == null ? "" : name.strip();
        this.name = n.isEmpty() ? "Luz" : n.length() > 60 ? n.substring(0, 60) : n;
    }
    public double getX() { return x; }
    public double getY() { return y; }
    public void setPosition(double x, double y) {
        this.x = Double.isFinite(x) ? x : 0;
        this.y = Double.isFinite(y) ? y : 0;
    }
    public int getBrightFeet() { return brightFeet; }
    public void setBrightFeet(int feet) { this.brightFeet = Math.max(0, Math.min(MAX_FEET, feet)); }
    public int getDimFeet() { return dimFeet; }
    public void setDimFeet(int feet) { this.dimFeet = Math.max(0, Math.min(MAX_FEET, feet)); }
    public boolean isOn() { return on; }
    public void setOn(boolean on) { this.on = on; }

    /** Tremula (tocha, fogueira, vela): so o brilho na tela oscila; o alcance da luz nao muda. */
    private boolean flicker;

    public boolean isFlicker() { return flicker; }
    public void setFlicker(boolean flicker) { this.flicker = flicker; }

    /** Alcance total (plena + penumbra). */
    public int reachFeet() { return brightFeet + dimFeet; }

    /** Limpa o que veio pela rede. */
    public void sanitize() {
        if (id == null || id.isBlank() || id.length() > 64) id = UUID.randomUUID().toString();
        setName(name);
        setPosition(x, y);
        setBrightFeet(brightFeet);
        setDimFeet(dimFeet);
    }
}
