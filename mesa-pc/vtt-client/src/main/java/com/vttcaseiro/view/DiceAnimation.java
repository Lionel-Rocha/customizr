package com.vttcaseiro.view;

import javafx.animation.FadeTransition;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.RotateTransition;
import javafx.animation.SequentialTransition;
import javafx.animation.Timeline;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Polygon;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.Shape;
import javafx.util.Duration;

import java.util.Random;

/**
 * Dado rolando no canto do mapa a cada rolagem do chat: gira trocando de numero e para no resultado (20 natural dourado,
 * 1 natural vermelho). So enfeite: o resultado de verdade continua o do chat.
 */
public final class DiceAnimation {
    private static final Random RANDOM = new Random();
    /** Quantos estao na tela agora (o proximo aparece do lado). */
    private static int showing;

    private DiceAnimation() {
    }

    /** Numero que aparece no fim: o d20 natural, se houver; senao o total. */
    public static int faceOf(Integer naturalD20, int total) {
        return naturalD20 != null ? naturalD20 : total;
    }

    /** Cor do numero: 20 natural dourado, 1 natural vermelho, o resto claro. */
    public static String colorOf(Integer naturalD20) {
        if (naturalD20 == null) return "#F5EBDD";
        return naturalD20 == 20 ? "#F2C14E" : naturalD20 == 1 ? "#E2483F" : "#F5EBDD";
    }

    public static void show(StackPane host, String who, Integer naturalD20, int total) {
        if (host == null || showing >= 4) return;
        boolean d20 = naturalD20 != null;
        Shape die = d20 ? d20Shape(34) : rounded(48);
        die.setFill(Color.web("#3A2A20"));
        die.setStroke(Color.web("#E8A23E"));
        die.setStrokeWidth(2);
        Label face = new Label("?");
        face.setStyle("-fx-font-size: 20px; -fx-font-weight: bold; -fx-text-fill: #F5EBDD;");
        StackPane dieBox = new StackPane(die, face);
        dieBox.setPrefSize(72, 72);
        dieBox.setMaxSize(72, 72);
        Label caption = new Label((who == null || who.isBlank() ? "" : who + ": ") + total);
        caption.setStyle("-fx-background-color: rgba(0,0,0,0.65); -fx-text-fill: white; -fx-padding: 1 6 1 6;"
                + " -fx-background-radius: 4; -fx-font-size: 12px;");
        caption.setOpacity(0);
        VBox box = new VBox(2, dieBox, caption);
        box.setAlignment(Pos.CENTER);
        box.setMouseTransparent(true);
        box.setManaged(false);
        box.getStyleClass().add("dice-animation");
        int slot = showing++;
        Runnable place = () -> {
            box.autosize();
            box.setLayoutX(host.getWidth() - 110 - slot * 90);
            box.setLayoutY(host.getHeight() - 140);
        };
        Pane layer = new Pane(box);
        layer.setPickOnBounds(false);
        layer.setMouseTransparent(true);
        host.getChildren().add(layer);
        place.run();

        int sides = d20 ? 20 : 6;
        Timeline tumble = new Timeline(new KeyFrame(Duration.millis(55),
                e -> face.setText(String.valueOf(1 + RANDOM.nextInt(d20 ? sides : Math.max(6, Math.abs(total) + 6))))));
        tumble.setCycleCount(12);
        RotateTransition spin = new RotateTransition(Duration.millis(660), dieBox);
        spin.setByAngle(360 + RANDOM.nextInt(180));
        tumble.setOnFinished(e -> {
            face.setText(String.valueOf(faceOf(naturalD20, total)));
            face.setStyle("-fx-font-size: 22px; -fx-font-weight: bold; -fx-text-fill: " + colorOf(naturalD20) + ";");
            dieBox.setRotate(0);
            caption.setOpacity(1);
        });
        FadeTransition out = new FadeTransition(Duration.millis(500), box);
        out.setToValue(0);
        SequentialTransition after = new SequentialTransition(new PauseTransition(Duration.millis(1500)), out);
        after.setOnFinished(e -> {
            host.getChildren().remove(layer);
            showing = Math.max(0, showing - 1);
        });
        spin.play();
        tumble.play();
        Timeline wait = new Timeline(new KeyFrame(Duration.millis(680), e -> after.play()));
        wait.play();
    }

    private static Shape d20Shape(double r) {
        double[] pts = new double[12];
        for (int i = 0; i < 6; i++) {
            double a = Math.toRadians(60 * i - 90);
            pts[i * 2] = r * Math.cos(a);
            pts[i * 2 + 1] = r * Math.sin(a);
        }
        return new Polygon(pts);
    }

    private static Shape rounded(double size) {
        Rectangle r = new Rectangle(size, size);
        r.setArcWidth(12);
        r.setArcHeight(12);
        return r;
    }
}
