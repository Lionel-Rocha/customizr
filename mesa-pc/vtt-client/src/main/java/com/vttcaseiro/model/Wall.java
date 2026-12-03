package com.vttcaseiro.model;

import java.util.UUID;

/**
 * Uma parede (segmento) no mapa. Parede bloqueia visao e movimento; porta bloqueia so quando fechada (qualquer um
 * abre a porta que ve); porta trancada so o mestre abre; porta secreta o jogador nem ve (e uma parede pra ele) ate o
 * mestre revelar; janela (grade, rio) deixa ver, mas nao deixa passar; cortina (nevoa, fumaca) tapa a vista, mas
 * deixa passar.
 */
public class Wall implements OnFloor {
    /** Andar da cena (0 = base). */
    private int floor;

    @Override public int getFloor() { return floor; }
    @Override public void setFloor(int floor) { this.floor = Math.max(0, floor); }

    private String id = UUID.randomUUID().toString();
    private double x1;
    private double y1;
    private double x2;
    private double y2;
    private boolean door;
    private boolean open;
    /** Deixa ver atraves, mas nao passar (vidro, grade, seteira). */
    private boolean window;
    /** Tapa a vista, mas deixa passar (cortina, nevoa, fumaca, mato alto). */
    private boolean veil;
    /** Porta trancada: so o mestre abre. */
    private boolean locked;
    /** Porta secreta: pro jogador e parede ate o mestre revelar (ou abrir). */
    private boolean secret;

    public Wall() {
    }

    public Wall(double x1, double y1, double x2, double y2, boolean door) {
        this.x1 = x1;
        this.y1 = y1;
        this.x2 = x2;
        this.y2 = y2;
        this.door = door;
    }

    /** A mesma parede (mesmo id, porta aberta, trancada...) com as pontas esticadas junto com o mapa. */
    public Wall scaled(double sx, double sy) {
        Wall w = new Wall(x1 * sx, y1 * sy, x2 * sx, y2 * sy, door);
        w.id = id;
        w.open = open;
        w.window = window;
        w.veil = veil;
        w.locked = locked;
        w.secret = secret;
        w.floor = floor;
        return w;
    }

    /** Copia com id novo, deslocada, no andar dado (conjuntos prontos). Porta volta fechada. */
    public Wall copyAt(double dx, double dy, int toFloor) {
        Wall w = new Wall(x1 + dx, y1 + dy, x2 + dx, y2 + dy, door);
        w.window = window;
        w.veil = veil;
        w.locked = locked;
        w.secret = secret;
        w.setFloor(toFloor);
        return w;
    }

    public String getId() { return id; }
    public double getX1() { return x1; }
    public double getY1() { return y1; }
    public double getX2() { return x2; }
    public double getY2() { return y2; }
    public boolean isDoor() { return door; }
    public boolean isOpen() { return open; }
    public void setOpen(boolean open) { this.open = open; }
    public boolean isWindow() { return window && !door; }
    public boolean isVeil() { return veil && !door && !window; }
    public boolean isLocked() { return locked && door; }
    public void setLocked(boolean locked) { this.locked = locked; }
    public boolean isSecret() { return secret && door; }
    public void setSecret(boolean secret) { this.secret = secret; }

    /** Tipo: parede, porta ou janela (trancada/secreta so valem pra porta). */
    public void setKind(boolean door, boolean window) {
        setKind(door, window, false);
    }

    /** Tipo: parede, porta, janela (ve, nao passa) ou cortina (passa, nao ve). */
    public void setKind(boolean door, boolean window, boolean veil) {
        this.door = door;
        this.window = window && !door;
        this.veil = veil && !door && !this.window;
        if (!door) {
            open = false;
            locked = false;
            secret = false;
        }
    }

    /** Porta que so o mestre abre agora (trancada ou secreta fechada). */
    public boolean gmOnly() {
        return door && (locked || (secret && !open));
    }

    /** Bloqueia a passagem agora? (parede, janela, porta fechada; cortina deixa passar) */
    public boolean blocks() {
        return !isVeil() && (!door || !open);
    }

    /** Bloqueia a visao agora? (janela deixa ver; cortina tapa) */
    public boolean blocksSight() {
        return !isWindow() && (isVeil() || blocks());
    }

    public double length() {
        return Math.hypot(x2 - x1, y2 - y1);
    }

    public double midX() { return (x1 + x2) / 2; }
    public double midY() { return (y1 + y2) / 2; }

    /** Distancia do ponto ao segmento (pra apagar/abrir clicando perto). */
    public double distanceTo(double px, double py) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double len = dx * dx + dy * dy;
        double t = len == 0 ? 0 : Math.max(0, Math.min(1, ((px - x1) * dx + (py - y1) * dy) / len));
        return Math.hypot(px - (x1 + t * dx), py - (y1 + t * dy));
    }
}
