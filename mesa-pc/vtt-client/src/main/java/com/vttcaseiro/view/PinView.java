package com.vttcaseiro.view;

import com.vttcaseiro.app.AppSettings;
import com.vttcaseiro.model.MapPin;

import java.util.HashSet;
import java.util.Set;

/**
 * Como os pins aparecem NESTA maquina (nao muda a cena de ninguem): tamanho dos pins e dos rotulos, nomes embaixo dos
 * pins e quais tipos aparecem. Os tamanhos ficam lembrados; o filtro volta pra "todos" quando o programa reabre (senao
 * alguem acha que os pins sumiram). Vale pro mapa do mestre e pra tela da TV.
 */
public final class PinView {
    public static final double MIN = 0.4;
    public static final double MAX = 2.5;

    private static double pinScale = clamp(AppSettings.getDouble("pins.tamanho", 1));
    private static double labelScale = clamp(AppSettings.getDouble("pins.rotulos", 1));
    private static boolean names = AppSettings.getBool("pins.nomes", true);
    private static final Set<String> hiddenKinds = new HashSet<>();

    private PinView() {
    }

    static double clamp(double v) {
        return Double.isFinite(v) ? Math.max(MIN, Math.min(MAX, v)) : 1;
    }

    public static double pinScale() { return pinScale; }
    public static double labelScale() { return labelScale; }
    public static boolean names() { return names; }

    public static void setPinScale(double v) {
        pinScale = clamp(v);
        AppSettings.setDouble("pins.tamanho", pinScale);
    }

    public static void setLabelScale(double v) {
        labelScale = clamp(v);
        AppSettings.setDouble("pins.rotulos", labelScale);
    }

    public static void setNames(boolean v) {
        names = v;
        AppSettings.setBool("pins.nomes", v);
    }

    /** Esse tipo de pin aparece? */
    public static boolean shows(String kind) {
        return !hiddenKinds.contains(kind);
    }

    public static void setShown(String kind, boolean shown) {
        if (shown) hiddenKinds.remove(kind);
        else hiddenKinds.add(kind);
    }

    /** So os tipos escolhidos (vazio = nenhum). */
    public static void showAll(boolean all) {
        hiddenKinds.clear();
        if (!all) hiddenKinds.addAll(Set.of(MapPin.KINDS));
    }

    /** Tem tipo escondido agora? (o botao fica aceso) */
    public static boolean filtering() {
        return !hiddenKinds.isEmpty();
    }
}
