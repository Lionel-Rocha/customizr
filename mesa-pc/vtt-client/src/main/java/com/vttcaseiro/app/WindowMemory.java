package com.vttcaseiro.app;

import javafx.geometry.Rectangle2D;
import javafx.stage.Screen;
import javafx.stage.Stage;

import java.util.List;
import java.util.Locale;

/**
 * Lembra tamanho, posicao, monitor e "maximizada" de uma janela entre uma abertura e outra (nas preferencias deste
 * computador). Se o monitor onde ela estava nao existe mais (desligou o segundo monitor), abre centralizada no principal.
 */
public final class WindowMemory {

    /** Um pedaco minimo da barra de titulo precisa aparecer num monitor pra valer a posicao guardada. */
    static final double MIN_VISIBLE = 80;

    public record Bounds(double x, double y, double width, double height, boolean maximized) {

        String encode() {
            return String.format(Locale.ROOT, "%.0f;%.0f;%.0f;%.0f;%b", x, y, width, height, maximized);
        }

        static Bounds decode(String s) {
            if (s == null || s.isBlank()) return null;
            String[] p = s.split(";");
            if (p.length != 5) return null;
            try {
                Bounds b = new Bounds(Double.parseDouble(p[0]), Double.parseDouble(p[1]), Double.parseDouble(p[2]),
                        Double.parseDouble(p[3]), Boolean.parseBoolean(p[4]));
                return b.width() >= 200 && b.height() >= 150 ? b : null;
            } catch (NumberFormatException ex) {
                return null;
            }
        }
    }

    private WindowMemory() {
    }

    /**
     * Onde abrir: a posicao guardada, ajustada pra caber no monitor onde ela cai; null se nao tem nada guardado ou
     * se nenhum monitor de agora mostra a barra de titulo dela.
     */
    static Bounds fit(Bounds saved, List<Rectangle2D> screens) {
        if (saved == null || screens.isEmpty()) return null;
        Rectangle2D title = new Rectangle2D(saved.x(), saved.y(), Math.max(1, saved.width()), 30);
        Rectangle2D best = null;
        double bestArea = 0;
        for (Rectangle2D s : screens) {
            double w = Math.min(title.getMaxX(), s.getMaxX()) - Math.max(title.getMinX(), s.getMinX());
            double h = Math.min(title.getMaxY(), s.getMaxY()) - Math.max(title.getMinY(), s.getMinY());
            if (w >= MIN_VISIBLE && h > 0 && w * h > bestArea) {
                best = s;
                bestArea = w * h;
            }
        }
        if (best == null) return null;
        double w = Math.min(saved.width(), best.getWidth());
        double h = Math.min(saved.height(), best.getHeight());
        double x = Math.max(best.getMinX(), Math.min(saved.x(), best.getMaxX() - w));
        double y = Math.max(best.getMinY(), Math.min(saved.y(), best.getMaxY() - h));
        return new Bounds(x, y, w, h, saved.maximized());
    }

    /** Janelas do mesmo tipo abertas agora (pra segunda nao abrir exatamente em cima da primeira). */
    private static final java.util.Map<String, Integer> OPEN = new java.util.HashMap<>();

    /** Desce/anda um pouco cada janela do mesmo tipo que ja esta aberta; conta ate ela fechar. */
    public static void cascade(Stage stage, String key) {
        int n = OPEN.merge(key, 1, Integer::sum) - 1;
        stage.addEventHandler(javafx.stage.WindowEvent.WINDOW_HIDDEN, e -> OPEN.merge(key, -1, (a, b) -> Math.max(0, a + b)));
        if (n <= 0 || Double.isNaN(stage.getX()) || Double.isNaN(stage.getY())) return;
        double step = 28 * Math.min(n, 8);
        stage.setX(stage.getX() + step);
        stage.setY(stage.getY() + step);
    }

    /**
     * Aplica o que foi guardado em {@code key} (antes do {@code show()}) e passa a guardar quando a janela fecha.
     * Chamar uma vez por janela.
     */
    public static void remember(Stage stage, String key) {
        if (Boolean.getBoolean("vtt.teste")) return; // os testes nao mexem nas preferencias de verdade
        String pref = "janela." + key;
        Bounds at = fit(Bounds.decode(AppSettings.getString(pref, null)),
                Screen.getScreens().stream().map(Screen::getVisualBounds).toList());
        if (at != null) {
            stage.setX(at.x());
            stage.setY(at.y());
            stage.setWidth(at.width());
            stage.setHeight(at.height());
            if (at.maximized()) stage.setMaximized(true);
        }
        // guarda o tamanho "normal" (de antes de maximizar), pra desmaximizar no tamanho certo da proxima vez
        double[] normal = {stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight()};
        Runnable track = () -> {
            if (stage.isMaximized() || stage.isIconified() || stage.isFullScreen()) return;
            if (Double.isNaN(stage.getX()) || stage.getWidth() < 200) return;
            normal[0] = stage.getX();
            normal[1] = stage.getY();
            normal[2] = stage.getWidth();
            normal[3] = stage.getHeight();
        };
        stage.xProperty().addListener((o, a, b) -> track.run());
        stage.yProperty().addListener((o, a, b) -> track.run());
        stage.widthProperty().addListener((o, a, b) -> track.run());
        stage.heightProperty().addListener((o, a, b) -> track.run());
        stage.addEventHandler(javafx.stage.WindowEvent.WINDOW_HIDING, e -> {
            if (Double.isNaN(normal[0]) || normal[2] < 200) return;
            AppSettings.setString(pref, new Bounds(normal[0], normal[1], normal[2], normal[3], stage.isMaximized()).encode());
        });
    }
}
