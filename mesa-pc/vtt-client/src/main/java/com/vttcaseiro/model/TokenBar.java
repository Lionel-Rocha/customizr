package com.vttcaseiro.model;

/**
 * Barra extra no token, alem da de PV (ki, furia, municao, espacos de magia, carga...). Cada token tem ate
 * {@link #MAX_PER_TOKEN}. Desenhada logo abaixo da barra de PV, na cor escolhida.
 */
public class TokenBar {
    public static final int MAX_PER_TOKEN = 4;
    public static final int MAX_VALUE = 9999;

    private String name = "";
    private int value;
    private int max = 10;
    private String color = "#5B8DEF";
    /** true = todos veem; false = so o mestre e quem controla o token. */
    private boolean shared = true;

    public TokenBar() {
    }

    public TokenBar(String name, int value, int max, String color, boolean shared) {
        setName(name);
        setMax(max);
        setValue(value);
        setColor(color);
        this.shared = shared;
    }

    public TokenBar copy() {
        return new TokenBar(getName(), getValue(), getMax(), getColor(), shared);
    }

    public String getName() { return name == null ? "" : name; }
    public void setName(String name) {
        String n = name == null ? "" : name.trim();
        this.name = n.length() > 40 ? n.substring(0, 40) : n;
    }

    public int getMax() { return Math.max(1, Math.min(MAX_VALUE, max)); }
    public void setMax(int max) { this.max = Math.max(1, Math.min(MAX_VALUE, max)); }

    public int getValue() { return Math.max(0, Math.min(getMax(), value)); }
    public void setValue(int value) { this.value = Math.max(0, Math.min(MAX_VALUE, value)); }

    /** Cor em #RRGGBB; qualquer outra coisa vira o azul padrao (nada de texto livre indo pro estilo). */
    public String getColor() { return color != null && color.matches("#[0-9a-fA-F]{6}") ? color : "#5B8DEF"; }
    public void setColor(String color) { this.color = color != null && color.matches("#[0-9a-fA-F]{6}") ? color : "#5B8DEF"; }

    public boolean isShared() { return shared; }
    public void setShared(boolean shared) { this.shared = shared; }

    @Override
    public String toString() {
        return getName() + "  " + getValue() + "/" + getMax() + (shared ? "" : "  (só mestre e dono)");
    }
}
