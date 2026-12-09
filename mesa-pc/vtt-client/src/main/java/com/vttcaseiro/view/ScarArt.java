package com.vttcaseiro.view;

import com.vttcaseiro.model.MapObject;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Ellipse;
import javafx.scene.shape.Line;
import javafx.scene.shape.Rectangle;

import java.util.Random;

/**
 * Desenho das cicatrizes do mapa (sem imagem): mancha de sangue, chao chamuscado e gelo. O formato sai do id da
 * marca, entao e o mesmo em todas as telas e toda vez que a cena abre.
 */
public final class ScarArt {
    private ScarArt() {
    }

    public static Node node(String kind, double w, double h, long seed) {
        Random r = new Random(seed);
        Group g = new Group();
        Rectangle box = new Rectangle(w, h, Color.TRANSPARENT); // o tamanho do objeto (clique e contorno)
        g.getChildren().add(box);
        double cx = w / 2, cy = h / 2, rad = Math.min(w, h) / 2;
        if (MapObject.SCAR_BLOOD.equals(kind)) {
            Color dark = Color.web("#4a0606"), mid = Color.web("#6e0d0d");
            Ellipse main = new Ellipse(cx, cy, rad * (0.45 + r.nextDouble() * 0.15), rad * (0.32 + r.nextDouble() * 0.12));
            main.setRotate(r.nextDouble() * 180);
            main.setFill(mid.deriveColor(0, 1, 1, 0.62));
            g.getChildren().add(main);
            Ellipse core = new Ellipse(cx, cy, main.getRadiusX() * 0.6, main.getRadiusY() * 0.6);
            core.setRotate(main.getRotate());
            core.setFill(dark.deriveColor(0, 1, 1, 0.55));
            g.getChildren().add(core);
            int drops = 5 + r.nextInt(6);
            for (int i = 0; i < drops; i++) {
                double a = r.nextDouble() * Math.PI * 2, d = rad * (0.45 + r.nextDouble() * 0.5);
                double s = rad * (0.04 + r.nextDouble() * 0.09);
                Circle c = new Circle(cx + Math.cos(a) * d, cy + Math.sin(a) * d, s, mid.deriveColor(0, 1, 1, 0.55));
                g.getChildren().add(c);
            }
        } else if (MapObject.SCAR_BURN.equals(kind)) {
            Circle soot = new Circle(cx, cy, rad, new RadialGradient(0, 0, cx, cy, rad, false, CycleMethod.NO_CYCLE,
                    new Stop(0, Color.rgb(15, 10, 8, 0.62)), new Stop(0.55, Color.rgb(30, 20, 14, 0.42)),
                    new Stop(1, Color.rgb(40, 28, 18, 0))));
            g.getChildren().add(soot);
            int blots = 6 + r.nextInt(5);
            for (int i = 0; i < blots; i++) {
                double a = r.nextDouble() * Math.PI * 2, d = rad * r.nextDouble() * 0.7;
                Ellipse e = new Ellipse(cx + Math.cos(a) * d, cy + Math.sin(a) * d, rad * (0.08 + r.nextDouble() * 0.18),
                        rad * (0.05 + r.nextDouble() * 0.12));
                e.setRotate(r.nextDouble() * 180);
                e.setFill(Color.rgb(10, 8, 6, 0.35));
                g.getChildren().add(e);
            }
            int embers = 3 + r.nextInt(4);
            for (int i = 0; i < embers; i++) {
                double a = r.nextDouble() * Math.PI * 2, d = rad * r.nextDouble() * 0.5;
                g.getChildren().add(new Circle(cx + Math.cos(a) * d, cy + Math.sin(a) * d, Math.max(1, rad * 0.03),
                        Color.rgb(200, 90, 30, 0.35)));
            }
        } else {
            Circle ice = new Circle(cx, cy, rad, new RadialGradient(0, 0, cx, cy, rad, false, CycleMethod.NO_CYCLE,
                    new Stop(0, Color.rgb(225, 240, 255, 0.5)), new Stop(0.6, Color.rgb(170, 210, 240, 0.3)),
                    new Stop(1, Color.rgb(170, 210, 240, 0))));
            g.getChildren().add(ice);
            int spikes = 7 + r.nextInt(5);
            for (int i = 0; i < spikes; i++) {
                double a = r.nextDouble() * Math.PI * 2, d1 = rad * r.nextDouble() * 0.3, d2 = rad * (0.5 + r.nextDouble() * 0.4);
                Line l = new Line(cx + Math.cos(a) * d1, cy + Math.sin(a) * d1, cx + Math.cos(a) * d2, cy + Math.sin(a) * d2);
                l.setStroke(Color.rgb(240, 250, 255, 0.45));
                l.setStrokeWidth(Math.max(1, rad * 0.025));
                g.getChildren().add(l);
            }
        }
        g.setMouseTransparent(false);
        return g;
    }
}
