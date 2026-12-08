package com.vttcaseiro.view;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.WritableImage;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.util.Duration;

/**
 * Minimapa no canto do mapa: a cena inteira pequena, do jeito que esta tela ve (neblina e visao inclusas, entao o
 * jogador nao descobre nada a mais por aqui), com o retangulo do que esta na tela. Clicar ou arrastar leva a vista.
 * So aparece quando o mapa nao cabe inteiro na tela. A miniatura e refeita de tempos em tempos (e barato: e pequena);
 * o retangulo acompanha na hora.
 */
public class MiniMap extends StackPane {

    /** Lado maior da miniatura. */
    static final double SIDE = 190;
    /** De quantos em quantos quadros (de 250 ms) a miniatura e refeita. */
    static final int REDRAW_EVERY = 8;

    private final MapView map;
    private final Canvas canvas = new Canvas(SIDE, SIDE);
    private final Timeline ticker;
    private WritableImage shot;
    /** Onde o mapa (0,0)-(largura,altura) caiu dentro da miniatura. */
    private double ox, oy, scale = 1;
    private int ticks;
    private boolean enabled = true;
    private double lastW, lastH;

    public MiniMap(MapView map) {
        this.map = map;
        getStyleClass().add("mini-map");
        getChildren().add(canvas);
        setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
        setPickOnBounds(false);
        javafx.scene.control.Tooltip.install(this, new javafx.scene.control.Tooltip(
                "Minimapa: clique ou arraste pra levar a vista. Desliga em Configurações."));
        canvas.addEventHandler(MouseEvent.MOUSE_PRESSED, this::jump);
        canvas.addEventHandler(MouseEvent.MOUSE_DRAGGED, this::jump);
        ticker = new Timeline(new KeyFrame(Duration.millis(250), e -> tick()));
        ticker.setCycleCount(Timeline.INDEFINITE);
        ticker.play();
        setVisible(false);
        setManaged(false);
    }

    /** Liga/desliga (a opcao de Configuracoes). */
    public void setEnabled(boolean on) {
        enabled = on;
        if (!on) {
            setVisible(false);
            shot = null;
        } else {
            ticks = REDRAW_EVERY; // refaz ja
        }
    }

    /** Refaz a miniatura no proximo quadro (cena trocada, mapa novo). */
    public void invalidate() {
        ticks = REDRAW_EVERY;
    }

    void tick() {
        boolean show = enabled && needed();
        if (show != isVisible()) setVisible(show);
        if (!show) return;
        if (++ticks >= REDRAW_EVERY || shot == null || lastW != map.mapWidth() || lastH != map.mapHeight()) {
            ticks = 0;
            redrawShot();
        }
        paint();
    }

    /** O mapa passa da tela (com folga): ai o minimapa ajuda. */
    boolean needed() {
        double w = map.mapWidth();
        double h = map.mapHeight();
        if (w <= 0 || h <= 0 || map.getWidth() <= 0 || map.getScene() == null) return false;
        double z = map.getZoom();
        return w * z > map.getWidth() * 1.15 || h * z > map.getHeight() * 1.15;
    }

    private void redrawShot() {
        double w = map.mapWidth();
        double h = map.mapHeight();
        lastW = w;
        lastH = h;
        scale = Math.min(SIDE / w, SIDE / h);
        double cw = Math.max(20, Math.round(w * scale));
        double ch = Math.max(20, Math.round(h * scale));
        canvas.setWidth(cw);
        canvas.setHeight(ch);
        ox = 0;
        oy = 0;
        javafx.scene.Node content = map.contentNode();
        double z = map.getZoom();
        if (content == null || z <= 0) return;
        try {
            // o conteudo ja vem com o zoom e o deslocamento da tela: desfaz o zoom e recorta so o retangulo do mapa
            double f = scale / z;
            Point2D a = content.localToParent(0, 0);
            Point2D b = content.localToParent(w, h);
            SnapshotParameters p = new SnapshotParameters();
            p.setFill(Color.TRANSPARENT);
            p.setTransform(javafx.scene.transform.Transform.scale(f, f));
            // o viewport e no espaco ja escalado por f (o do pai do conteudo vezes f)
            p.setViewport(new Rectangle2D(Math.min(a.getX(), b.getX()) * f, Math.min(a.getY(), b.getY()) * f, cw, ch));
            shot = content.snapshot(p, null);
        } catch (RuntimeException | OutOfMemoryError ex) {
            shot = null; // sem miniatura (placa de video sem memoria...): fica so o retangulo
        }
    }

    private void paint() {
        GraphicsContext g = canvas.getGraphicsContext2D();
        double cw = canvas.getWidth();
        double ch = canvas.getHeight();
        g.clearRect(0, 0, cw, ch);
        g.setFill(Color.rgb(15, 12, 10, 0.85));
        g.fillRect(0, 0, cw, ch);
        if (shot != null) g.drawImage(shot, 0, 0, cw, ch);
        javafx.scene.Node content = map.contentNode();
        if (content == null) return;
        // o que esta na tela agora, em coordenadas do mapa
        Point2D tl = content.parentToLocal(0, 0);
        Point2D br = content.parentToLocal(map.getWidth(), map.getHeight());
        double x = ox + tl.getX() * scale;
        double y = oy + tl.getY() * scale;
        double rw = (br.getX() - tl.getX()) * scale;
        double rh = (br.getY() - tl.getY()) * scale;
        g.setStroke(Color.rgb(232, 162, 62));
        g.setLineWidth(2);
        g.strokeRect(x, y, rw, rh);
        g.setFill(Color.rgb(232, 162, 62, 0.12));
        g.fillRect(x, y, rw, rh);
        g.setStroke(Color.rgb(0, 0, 0, 0.6));
        g.setLineWidth(1);
        g.strokeRect(0.5, 0.5, cw - 1, ch - 1);
    }

    private void jump(MouseEvent e) {
        if (scale <= 0 || map.isCameraLocked()) return;
        double mx = Math.max(0, Math.min(map.mapWidth(), (e.getX() - ox) / scale));
        double my = Math.max(0, Math.min(map.mapHeight(), (e.getY() - oy) / scale));
        map.centerOn(mx, my, false);
        paint();
        e.consume();
    }

    WritableImage shotForTest() {
        return shot;
    }

    void jumpForTest(double x, double y) {
        double mx = Math.max(0, Math.min(map.mapWidth(), (x - ox) / scale));
        double my = Math.max(0, Math.min(map.mapHeight(), (y - oy) / scale));
        map.centerOn(mx, my, false);
    }

    /** Para o relogio (janela fechada). */
    public void stop() {
        ticker.stop();
    }
}
