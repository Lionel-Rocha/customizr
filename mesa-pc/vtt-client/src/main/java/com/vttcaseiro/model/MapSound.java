package com.vttcaseiro.model;

import java.util.UUID;

/**
 * Som preso num ponto do mapa (fogueira, cachoeira, taverna, forja): toca em loop pra quem estiver perto. O volume cai
 * com a distancia ate o token de cada pessoa e some no fim do raio; parede no meio abafa. So o mestre poe e mexe; o
 * jogador so ouve (o icone e do mestre).
 */
public class MapSound implements OnFloor {
    /** Andar da cena (0 = base). */
    private int floor;

    @Override public int getFloor() { return floor; }
    @Override public void setFloor(int floor) { this.floor = Math.max(0, floor); }

    public static final int MAX_FEET = 500;

    private String id = UUID.randomUUID().toString();
    private String name = "Som";
    private double x;
    private double y;
    private int radiusFeet = 30;
    /** Som da biblioteca da mesa (o mesmo id das musicas e dos sons das zonas). */
    private String soundId;
    private String soundName = "";
    /** Volume deste som (0 a 1), por cima do volume de "ambiente" de cada pessoa. */
    private double volume = 0.8;
    private boolean on = true;
    /** Parede no meio abafa o som (desligado: atravessa tudo, como um sino ou um trovao). */
    private boolean muffled = true;

    public MapSound() {
    }

    public MapSound(String name, double x, double y, int radiusFeet) {
        setName(name);
        setPosition(x, y);
        setRadiusFeet(radiusFeet);
    }

    /** Copia com id novo, deslocada, no andar dado. */
    public MapSound copyAt(double dx, double dy, int toFloor) {
        MapSound s = new MapSound(getName(), x + dx, y + dy, radiusFeet);
        s.soundId = soundId;
        s.soundName = soundName;
        s.volume = volume;
        s.on = on;
        s.muffled = muffled;
        s.setFloor(toFloor);
        return s;
    }

    public String getId() { return id; }
    public String getName() { return name == null ? "Som" : name; }
    public void setName(String name) {
        String n = name == null ? "" : name.strip();
        this.name = n.isEmpty() ? "Som" : n.length() > 60 ? n.substring(0, 60) : n;
    }
    public double getX() { return x; }
    public double getY() { return y; }
    public void setPosition(double x, double y) {
        this.x = Double.isFinite(x) ? x : 0;
        this.y = Double.isFinite(y) ? y : 0;
    }
    public int getRadiusFeet() { return radiusFeet; }
    public void setRadiusFeet(int feet) { this.radiusFeet = Math.max(5, Math.min(MAX_FEET, feet)); }
    public String getSoundId() { return soundId; }
    public String getSoundName() { return soundName == null ? "" : soundName; }
    public void setSound(String id, String name) {
        this.soundId = id == null || id.isBlank() || id.length() > 128 ? null : id;
        String n = name == null ? "" : name.strip();
        this.soundName = n.length() > 80 ? n.substring(0, 80) : n;
    }
    public double getVolume() { return volume; }
    public void setVolume(double v) { this.volume = Double.isFinite(v) ? Math.max(0, Math.min(1, v)) : 0.8; }
    public boolean isOn() { return on; }
    public void setOn(boolean on) { this.on = on; }
    public boolean isMuffled() { return muffled; }
    public void setMuffled(boolean muffled) { this.muffled = muffled; }

    /** Limpa o que veio pela rede. */
    public void sanitize() {
        if (id == null || id.isBlank() || id.length() > 64) id = UUID.randomUUID().toString();
        setName(name);
        setPosition(x, y);
        setRadiusFeet(radiusFeet);
        setSound(soundId, soundName);
        setVolume(volume);
    }
}
