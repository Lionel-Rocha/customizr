package com.vttcaseiro.view;

import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.ParallelTransition;
import javafx.animation.RotateTransition;
import javafx.animation.ScaleTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.geometry.Point3D;
import javafx.geometry.Pos;
import javafx.scene.AmbientLight;
import javafx.scene.Group;
import javafx.scene.PerspectiveCamera;
import javafx.scene.PointLight;
import javafx.scene.SceneAntialiasing;
import javafx.scene.SubScene;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.paint.PhongMaterial;
import javafx.scene.shape.CullFace;
import javafx.scene.shape.MeshView;
import javafx.scene.shape.Polygon;
import javafx.scene.shape.TriangleMesh;
import javafx.scene.transform.Rotate;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dados animados por cima do mapa (ou da janela onde a rolagem foi feita): cada dado rola e para no valor que saiu de
 * verdade. Em 3D (d4, d6, d8, d10, d12 e d20 com o formato de cada um, sombreados) ou chapado, na cor e no tamanho
 * escolhidos. Puramente visual: o resultado ja veio do rolador/servidor.
 */
public class DiceAnimator extends HBox {

    /** Um dado: lados e o valor que saiu; {@code kept=false} = descartado (vantagem/desvantagem). */
    public record Die(int sides, int value, boolean kept) {
    }

    /** Aparencia: 3D ou chapado, cor do dado (hex) e tamanho de cada dado em pixels. */
    public record Look(boolean threeD, String color, double size) {
        public static final Look DEFAULT = new Look(true, "#7A1F1F", 80);
    }

    private static final Pattern GROUP = Pattern.compile("(\\d*)d(\\d{1,6})(?:k[hl]\\d+)?\\s*\\[([^\\]]*)\\]");
    private static final int MAX_DICE = 8;

    private Look look = Look.DEFAULT;
    private FadeTransition fade;
    private Runnable onFinished;

    public DiceAnimator() {
        setSpacing(10);
        setAlignment(Pos.CENTER);
        setMouseTransparent(true);
        setPickOnBounds(false);
    }

    public void setLook(Look look) {
        this.look = look == null ? Look.DEFAULT : look;
    }

    public Look getLook() {
        return look;
    }

    /** Chamado quando os dados somem (a janela flutuante usa pra se fechar). */
    public void setOnFinished(Runnable r) {
        this.onFinished = r;
    }

    /** O computador consegue desenhar 3D? Senao, os dados ficam chapados. */
    public static boolean supports3d() {
        return javafx.application.Platform.isSupported(javafx.application.ConditionalFeature.SCENE3D);
    }

    /** "1d20 [14, 9 descartado] + 2" / "3d6[2,5,3] + 1" / "4d6kh3[5,4,3 (fora: 1)]" -> dados. */
    public static List<Die> parse(String detail) {
        List<Die> out = new ArrayList<>();
        if (detail == null) return out;
        Matcher m = GROUP.matcher(detail);
        while (m.find() && out.size() < MAX_DICE) {
            int sides = Integer.parseInt(m.group(2));
            String inside = m.group(3);
            String dropped = "";
            int fora = inside.indexOf("(fora:");
            if (fora >= 0) {
                dropped = inside.substring(fora + 6).replace(")", "");
                inside = inside.substring(0, fora);
            }
            addDice(out, sides, inside, true);
            if (!dropped.isBlank()) addDice(out, sides, dropped, false); // os que ficaram fora (kh/kl)
        }
        return out;
    }

    private static void addDice(List<Die> out, int sides, String list, boolean keptList) {
        for (String part : list.split(",")) {
            if (out.size() >= MAX_DICE) return;
            String p = part.trim();
            Matcher num = Pattern.compile("^(\\d{1,6})(?!\\d)").matcher(p);
            if (!num.find()) continue;
            out.add(new Die(sides, Integer.parseInt(num.group(1)), keptList && !p.contains("descart")));
        }
    }

    /** Mostra os dados rolando e somem sozinhos depois de uns 3 s. */
    public void show(List<Die> dice, boolean critical, boolean fumble) {
        if (fade != null) fade.stop(); // a rolagem anterior nao apaga esta no meio
        getChildren().clear();
        if (dice.isEmpty()) return;
        setOpacity(1);
        boolean threeD = look.threeD() && supports3d();
        ParallelTransition all = new ParallelTransition();
        for (int i = 0; i < dice.size(); i++) {
            Die d = dice.get(i);
            StackPane die = threeD ? die3d(d, all, i) : dieFlat(d, all, i);
            getChildren().add(die);
        }
        fade = new FadeTransition(Duration.millis(600), this);
        fade.setDelay(Duration.millis(2600));
        fade.setFromValue(1);
        fade.setToValue(0);
        fade.setOnFinished(e -> {
            getChildren().clear();
            if (onFinished != null) onFinished.run();
        });
        all.play();
        fade.play();
    }

    // ---------------- chapado (o de antes)

    private static Polygon shapeFor(int sides, double r) {
        int corners = switch (sides) {
            case 4 -> 3;
            case 6, 8 -> 4;
            case 10, 12 -> 5;
            case 20 -> 6;
            default -> 8;
        };
        double rot = sides == 8 ? 0 : -Math.PI / 2 + (corners == 4 ? Math.PI / 4 : 0);
        Polygon p = new Polygon();
        for (int i = 0; i < corners; i++) {
            double a = rot + i * 2 * Math.PI / corners;
            p.getPoints().addAll(r * Math.cos(a), r * Math.sin(a));
        }
        return p;
    }

    /** Um dado montado: o no, o numero e o que gira (3D: rx/ry/rz; chapado: o poligono). */
    private record Built(StackPane node, Label number, Rotate rx, Rotate ry, Rotate rz, javafx.scene.Node flatBody) {
    }

    private Built build(Die d, boolean threeD) {
        return threeD ? build3d(d) : buildFlat(d);
    }

    private StackPane dieFlat(Die d, ParallelTransition all, int i) {
        Built b = buildFlat(d);
        RotateTransition spin = new RotateTransition(Duration.millis(900), b.flatBody());
        spin.setByAngle(540 + 180 * ThreadLocalRandom.current().nextInt(3));
        all.getChildren().add(withLanding(b.node(), b.number(), d, i, spin));
        return b.node();
    }

    private Built buildFlat(Die d) {
        double s = look.size();
        Polygon body = shapeFor(d.sides(), s * 0.42);
        boolean nat20 = isNat(d, 20), nat1 = isNat(d, 1);
        Color base = Color.web(look.color());
        body.setFill(!d.kept() ? Color.web("#45342A") : nat20 ? Color.web("#1F5135") : nat1 ? Color.web("#5A1F1C") : base);
        body.setStroke(Color.web(!d.kept() ? "#7D6A58" : nat20 ? "#3FBE6E" : nat1 ? "#D9544C" : "#FFCF7F"));
        body.setStrokeWidth(2.5);
        Label number = numberLabel(d, base);
        Label kind = new Label("d" + d.sides());
        kind.setStyle("-fx-font-size: 9px; -fx-text-fill: #CBB8A0;");
        kind.setTranslateY(s * 0.32);
        StackPane die = new StackPane(body, number, kind);
        die.setPrefSize(s, s);
        die.setMaxSize(s, s);
        return new Built(die, number, null, null, null, body);
    }

    // ---------------- 3D

    private StackPane die3d(Die d, ParallelTransition all, int i) {
        Built b = build3d(d);
        Rotate rx = b.rx(), ry = b.ry(), rz = b.rz();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        // gira rapido e vai freando ate parar numa posicao qualquer (o numero aparece por cima)
        Timeline tumble = new Timeline(
                new KeyFrame(Duration.ZERO, new KeyValue(rx.angleProperty(), r.nextInt(360)),
                        new KeyValue(ry.angleProperty(), r.nextInt(360)), new KeyValue(rz.angleProperty(), r.nextInt(360))),
                new KeyFrame(Duration.millis(950),
                        new KeyValue(rx.angleProperty(), 720 + r.nextInt(360), Interpolator.SPLINE(0.1, 0.7, 0.3, 1)),
                        new KeyValue(ry.angleProperty(), 540 + r.nextInt(360), Interpolator.SPLINE(0.1, 0.7, 0.3, 1)),
                        new KeyValue(rz.angleProperty(), 360 + r.nextInt(360), Interpolator.SPLINE(0.1, 0.7, 0.3, 1))));
        all.getChildren().add(withLanding(b.node(), b.number(), d, i, tumble));
        return b.node();
    }

    private Built build3d(Die d) {
        double s = look.size();
        boolean nat20 = isNat(d, 20), nat1 = isNat(d, 1);
        Color base = !d.kept() ? Color.web("#4A3B30") : Color.web(look.color());
        MeshView body = new MeshView(meshFor(d.sides()));
        PhongMaterial mat = new PhongMaterial(base);
        mat.setSpecularColor(Color.web("#FFFFFF", 0.9));
        mat.setSpecularPower(28);
        body.setMaterial(mat);
        body.setCullFace(CullFace.NONE);
        double scale = s * 0.46;
        body.setScaleX(scale);
        body.setScaleY(scale);
        body.setScaleZ(scale);
        Rotate rx = new Rotate(0, Rotate.X_AXIS);
        Rotate ry = new Rotate(0, Rotate.Y_AXIS);
        Rotate rz = new Rotate(0, Rotate.Z_AXIS);
        body.getTransforms().addAll(rx, ry, rz);
        Group g = new Group(body, new AmbientLight(Color.web("#9C9C9C")));
        PointLight light = new PointLight(Color.WHITE);
        light.setTranslateX(-s);
        light.setTranslateY(-s);
        light.setTranslateZ(-s * 2);
        g.getChildren().add(light);
        SubScene view = new SubScene(g, s, s, true, SceneAntialiasing.BALANCED);
        PerspectiveCamera cam = new PerspectiveCamera(true);
        cam.setTranslateZ(-s * 1.6);
        cam.setFieldOfView(40);
        cam.setNearClip(0.1);
        cam.setFarClip(s * 10);
        view.setCamera(cam);
        view.setFill(Color.TRANSPARENT);
        view.setEffect(new javafx.scene.effect.DropShadow(6, Color.web("#FFE2A8", 0.9))); // contorno claro: aparece em mapa escuro
        Label number = numberLabel(d, base);
        if (nat20 || nat1) number.setStyle(number.getStyle() + "-fx-effect: dropshadow(gaussian, "
                + (nat20 ? "#3FBE6E" : "#D9544C") + ", 14, 0.6, 0, 0);");
        StackPane die = new StackPane(view, number);
        die.setPrefSize(s, s);
        die.setMaxSize(s, s);
        return new Built(die, number, rx, ry, rz, null);
    }

    // ---------------- rolando pelo mapa

    private javafx.animation.AnimationTimer rolling;
    private final List<javafx.scene.Node> onTable = new ArrayList<>();

    /** Um dado andando na mesa: posicao e velocidade em pixels (e por segundo). */
    static final class Body {
        double x, y, vx, vy;
        boolean settled;
    }

    /**
     * Joga os dados pela area {@code table} (o mapa inteiro): entram pela borda de baixo, atravessam girando, batem nas
     * beiradas e um no outro, vao freando, param e mostram o numero; depois somem. Simulacao simples, so pra parecer
     * que foram jogados na mesa.
     */
    public void rollAcross(javafx.scene.layout.Pane table, List<Die> dice) {
        if (table == null || dice.isEmpty()) return;
        clearTable(table);
        boolean threeD = look.threeD() && supports3d();
        double s = look.size();
        double w = Math.max(table.getWidth(), s * 3), h = Math.max(table.getHeight(), s * 3);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        List<Built> built = new ArrayList<>();
        List<Body> bodies = new ArrayList<>();
        int n = dice.size();
        double side = r.nextBoolean() ? 1 : -1; // vem do canto de baixo, da esquerda ou da direita
        for (int i = 0; i < n; i++) {
            Built b = build(dice.get(i), threeD);
            b.node().setManaged(false);
            b.node().resize(s, s);
            b.number().setOpacity(0.5);
            Body body = new Body();
            body.x = side > 0 ? w * 0.08 + i * s * 0.35 : w * 0.92 - s - i * s * 0.35;
            body.y = h - s - 4 - (i % 3) * s * 0.3;
            body.vx = side * (w * (0.55 + r.nextDouble() * 0.45)) * (0.9 + r.nextDouble() * 0.3);
            body.vy = -(h * (0.9 + r.nextDouble() * 0.5));
            b.node().relocate(body.x, body.y);
            table.getChildren().add(b.node());
            onTable.add(b.node());
            built.add(b);
            bodies.add(body);
        }
        long[] start = {-1};
        long[] lastShuffle = {0};
        long[] prev = {0};
        rolling = new javafx.animation.AnimationTimer() {
            @Override public void handle(long now) {
                if (start[0] < 0) {
                    start[0] = now;
                    prev[0] = now;
                    return;
                }
                double dt = Math.min(0.05, (now - prev[0]) / 1e9);
                prev[0] = now;
                double t = (now - start[0]) / 1e9;
                boolean shuffle = now - lastShuffle[0] > 90_000_000L;
                if (shuffle) lastShuffle[0] = now;
                boolean allStopped = step(bodies, w, h, s, dt, t);
                for (int i = 0; i < built.size(); i++) {
                    Built b = built.get(i);
                    Body body = bodies.get(i);
                    b.node().relocate(body.x, body.y);
                    double speed = Math.hypot(body.vx, body.vy);
                    if (b.rx() != null) {
                        b.rx().setAngle(b.rx().getAngle() + body.vy * dt * 0.7);
                        b.ry().setAngle(b.ry().getAngle() - body.vx * dt * 0.7);
                        b.rz().setAngle(b.rz().getAngle() + speed * dt * 0.15);
                    } else if (b.flatBody() != null) {
                        b.flatBody().setRotate(b.flatBody().getRotate() + speed * dt * 0.8);
                    }
                    if (!body.settled && shuffle) {
                        b.number().setText(String.valueOf(1 + ThreadLocalRandom.current().nextInt(Math.max(2, dice.get(i).sides()))));
                    }
                }
                if (allStopped) {
                    stop();
                    land(table, dice, built);
                }
            }
        };
        rolling.start();
    }

    /**
     * Um passo da simulacao: anda, freia, quica nas beiradas e afasta dado encostado em dado.
     * @return true quando todos pararam (ou passou do tempo)
     */
    static boolean step(List<Body> bodies, double w, double h, double s, double dt, double t) {
        double friction = Math.exp(-2.6 * dt);
        boolean all = true;
        for (Body b : bodies) {
            b.x += b.vx * dt;
            b.y += b.vy * dt;
            b.vx *= friction;
            b.vy *= friction;
            if (b.x < 0) { b.x = 0; b.vx = Math.abs(b.vx) * 0.7; }
            if (b.x > w - s) { b.x = w - s; b.vx = -Math.abs(b.vx) * 0.7; }
            if (b.y < 0) { b.y = 0; b.vy = Math.abs(b.vy) * 0.7; }
            if (b.y > h - s) { b.y = h - s; b.vy = -Math.abs(b.vy) * 0.7; }
        }
        for (int i = 0; i < bodies.size(); i++) {
            for (int j = i + 1; j < bodies.size(); j++) {
                Body a = bodies.get(i), c = bodies.get(j);
                double dx = c.x - a.x, dy = c.y - a.y, dist = Math.hypot(dx, dy), min = s * 0.95;
                if (dist >= min) continue;
                if (dist < 0.01) { dx = 1; dy = 0; dist = 1; }
                double push = (min - dist) / 2, nx = dx / dist, ny = dy / dist;
                a.x -= nx * push;
                a.y -= ny * push;
                c.x += nx * push;
                c.y += ny * push;
                double va = a.vx * nx + a.vy * ny, vc = c.vx * nx + c.vy * ny; // troca a velocidade na direcao do choque
                a.vx += (vc - va) * nx * 0.9;
                a.vy += (vc - va) * ny * 0.9;
                c.vx += (va - vc) * nx * 0.9;
                c.vy += (va - vc) * ny * 0.9;
            }
        }
        for (Body b : bodies) {
            if (Math.hypot(b.vx, b.vy) < 30 || t > 2.2) {
                b.settled = true;
            } else {
                all = false;
            }
        }
        if (t > 2.2) return true;
        return all;
    }

    /** Pararam: numero de verdade, 20/1 natural "pulam", e depois de um tempo somem. */
    private void land(javafx.scene.layout.Pane table, List<Die> dice, List<Built> built) {
        ParallelTransition pops = new ParallelTransition();
        for (int i = 0; i < built.size(); i++) {
            Built b = built.get(i);
            Die d = dice.get(i);
            b.number().setText(String.valueOf(d.value()));
            b.number().setOpacity(1);
            if (isNat(d, 20) || isNat(d, 1)) {
                ScaleTransition pop = new ScaleTransition(Duration.millis(220), b.node());
                pop.setToX(1.3);
                pop.setToY(1.3);
                pop.setAutoReverse(true);
                pop.setCycleCount(2);
                pops.getChildren().add(pop);
            }
        }
        pops.play();
        List<javafx.scene.Node> nodes = new ArrayList<>();
        for (Built b : built) nodes.add(b.node());
        ParallelTransition out = new ParallelTransition();
        for (javafx.scene.Node node : nodes) {
            FadeTransition f = new FadeTransition(Duration.millis(600), node);
            f.setToValue(0);
            out.getChildren().add(f);
        }
        out.setDelay(Duration.millis(2200));
        out.setOnFinished(e -> {
            table.getChildren().removeAll(nodes);
            onTable.removeAll(nodes);
            if (onFinished != null) onFinished.run();
        });
        out.play();
    }

    private void clearTable(javafx.scene.layout.Pane table) {
        if (rolling != null) rolling.stop();
        table.getChildren().removeAll(onTable);
        onTable.clear();
    }

    /** Quantos dados estao na mesa agora (pra teste). */
    public int diceOnTable() {
        return onTable.size();
    }

    /** Cai quicando, embaralha o numero e para no valor; 20/1 natural "pulam". */
    private javafx.animation.Animation withLanding(StackPane die, Label number, Die d, int i, javafx.animation.Animation spin) {
        TranslateTransition drop = new TranslateTransition(Duration.millis(900), die);
        drop.setFromY(-look.size() * 0.8 - i * 8);
        drop.setToY(0);
        drop.setInterpolator(Interpolator.SPLINE(0.2, 0.8, 0.4, 1.0));
        Timeline shuffle = new Timeline();
        number.setOpacity(0.55);
        for (int k = 0; k < 9; k++) {
            shuffle.getKeyFrames().add(new KeyFrame(Duration.millis(k * 95),
                    e -> number.setText(String.valueOf(1 + ThreadLocalRandom.current().nextInt(Math.max(2, d.sides()))))));
        }
        shuffle.getKeyFrames().add(new KeyFrame(Duration.millis(950), e -> {
            number.setText(String.valueOf(d.value()));
            number.setOpacity(1);
        }));
        ParallelTransition one = new ParallelTransition(spin, drop, shuffle);
        if (isNat(d, 20) || isNat(d, 1)) {
            ScaleTransition pop = new ScaleTransition(Duration.millis(220), die);
            pop.setDelay(Duration.millis(950));
            pop.setToX(1.25);
            pop.setToY(1.25);
            pop.setAutoReverse(true);
            pop.setCycleCount(2);
            one.getChildren().add(pop);
        }
        one.setDelay(Duration.millis(i * 70));
        return one;
    }

    private Label numberLabel(Die d, Color base) {
        Label number = new Label("?");
        String text = !d.kept() ? "#B09A82" : isNat(d, 20) ? "#7CF0A8" : isNat(d, 1) ? "#FF8A80" : textColorOn(base);
        number.setStyle("-fx-font-size: " + Math.round(look.size() * 0.28) + "px; -fx-font-weight: bold; -fx-text-fill: " + text
                + "; -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.85), 4, 0.5, 0, 1);");
        number.setMouseTransparent(true);
        return number;
    }

    /** Numero claro em dado escuro e escuro em dado claro. */
    public static String textColorOn(Color c) {
        double lum = 0.2126 * c.getRed() + 0.7152 * c.getGreen() + 0.0722 * c.getBlue();
        return lum > 0.6 ? "#1B1411" : "#FFF3DC";
    }

    private static boolean isNat(Die d, int v) {
        return d.sides() == 20 && d.value() == v && d.kept();
    }

    // ---------------- formatos dos dados

    private static final double PHI = (1 + Math.sqrt(5)) / 2;

    /** Malha do dado: d4 tetraedro, d6 cubo, d8 octaedro, d10 bipiramide, d12 dodecaedro, d20 icosaedro. */
    public static TriangleMesh meshFor(int sides) {
        return switch (sides) {
            case 4 -> hull(new double[][]{{1, 1, 1}, {1, -1, -1}, {-1, 1, -1}, {-1, -1, 1}});
            case 6 -> hull(cube());
            case 8 -> hull(octa());
            case 10, 100 -> bipyramid(5, 1.15);
            case 12 -> hull(dodeca());
            default -> hull(icosa());
        };
    }

    private static double[][] cube() {
        List<double[]> v = new ArrayList<>();
        for (int x = -1; x <= 1; x += 2) for (int y = -1; y <= 1; y += 2) for (int z = -1; z <= 1; z += 2) v.add(new double[]{x, y, z});
        return v.toArray(new double[0][]);
    }

    private static double[][] octa() {
        return new double[][]{{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
    }

    private static double[][] icosa() {
        List<double[]> v = new ArrayList<>();
        for (int a = -1; a <= 1; a += 2) {
            for (int b = -1; b <= 1; b += 2) {
                v.add(new double[]{0, a, b * PHI});
                v.add(new double[]{a, b * PHI, 0});
                v.add(new double[]{b * PHI, 0, a});
            }
        }
        return v.toArray(new double[0][]);
    }

    private static double[][] dodeca() {
        List<double[]> v = new ArrayList<>(List.of(cube()));
        double ip = 1 / PHI;
        for (int a = -1; a <= 1; a += 2) {
            for (int b = -1; b <= 1; b += 2) {
                v.add(new double[]{0, a * ip, b * PHI});
                v.add(new double[]{a * ip, b * PHI, 0});
                v.add(new double[]{b * PHI, 0, a * ip});
            }
        }
        return v.toArray(new double[0][]);
    }

    /**
     * Faces de um solido convexo a partir so dos vertices: todo plano por tres vertices com o resto do lado de dentro e
     * uma face; os vertices desse plano vao em volta do centro. Serve pra qualquer dado sem escrever as faces a mao.
     */
    static TriangleMesh hull(double[][] verts) {
        double max = 0;
        for (double[] v : verts) max = Math.max(max, Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]));
        int n = verts.length;
        Point3D[] p = new Point3D[n];
        for (int i = 0; i < n; i++) p[i] = new Point3D(verts[i][0], verts[i][1], verts[i][2]);
        List<Point3D> normals = new ArrayList<>();
        List<int[]> faces = new ArrayList<>();
        for (int a = 0; a < n; a++) {
            for (int b = a + 1; b < n; b++) {
                for (int c = b + 1; c < n; c++) {
                    Point3D nn = p[b].subtract(p[a]).crossProduct(p[c].subtract(p[a]));
                    if (nn.magnitude() < 1e-9) continue;
                    nn = nn.normalize();
                    double d = nn.dotProduct(p[a]);
                    if (d < 0) {
                        nn = nn.multiply(-1);
                        d = -d;
                    }
                    final Point3D nf = nn;
                    final double df = d;
                    boolean outside = false;
                    for (Point3D q : p) {
                        if (nf.dotProduct(q) > df + 1e-6) {
                            outside = true;
                            break;
                        }
                    }
                    if (outside || normals.stream().anyMatch(m -> m.distance(nf) < 1e-6)) continue;
                    normals.add(nf);
                    List<Integer> on = new ArrayList<>();
                    for (int i = 0; i < n; i++) if (Math.abs(nf.dotProduct(p[i]) - df) < 1e-6) on.add(i);
                    Point3D cen = Point3D.ZERO;
                    for (int i : on) cen = cen.add(p[i]);
                    final Point3D cc = cen.multiply(1.0 / on.size());
                    final Point3D u = p[on.get(0)].subtract(cc).normalize();
                    final Point3D w = nf.crossProduct(u);
                    on.sort(java.util.Comparator.comparingDouble(i -> {
                        Point3D q = p[i].subtract(cc);
                        return Math.atan2(q.dotProduct(w), q.dotProduct(u));
                    }));
                    faces.add(on.stream().mapToInt(Integer::intValue).toArray());
                }
            }
        }
        return mesh(verts, faces, max);
    }

    /** d10 simplificado: duas piramides de base {@code n}-gonal. */
    static TriangleMesh bipyramid(int n, double h) {
        double[][] v = new double[n + 2][];
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n;
            v[i] = new double[]{Math.cos(a), 0, Math.sin(a)};
        }
        v[n] = new double[]{0, h, 0};
        v[n + 1] = new double[]{0, -h, 0};
        List<int[]> faces = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            faces.add(new int[]{i, (i + 1) % n, n});
            faces.add(new int[]{(i + 1) % n, i, n + 1});
        }
        return mesh(v, faces, Math.max(1, h));
    }

    /** Monta a malha; cada face (poligono) vira um leque de triangulos com o mesmo grupo de suavizacao (faces retas). */
    private static TriangleMesh mesh(double[][] verts, List<int[]> faces, double radius) {
        TriangleMesh m = new TriangleMesh();
        for (double[] v : verts) m.getPoints().addAll((float) (v[0] / radius), (float) (v[1] / radius), (float) (v[2] / radius));
        m.getTexCoords().addAll(0, 0);
        int group = 0;
        for (int[] f : faces) {
            for (int k = 1; k + 1 < f.length; k++) {
                m.getFaces().addAll(f[0], 0, f[k], 0, f[k + 1], 0);
                m.getFaceSmoothingGroups().addAll(1 << (group % 31));
            }
            group++;
        }
        return m;
    }

    /** Quantas faces (poligonos) o dado tem: 4, 6, 8, 10, 12 ou 20. Pra teste. */
    static int faceCount(int sides) {
        TriangleMesh m = meshFor(sides);
        java.util.Set<Integer> groups = new java.util.HashSet<>();
        for (int i = 0; i < m.getFaceSmoothingGroups().size(); i++) groups.add(m.getFaceSmoothingGroups().get(i));
        return groups.size();
    }
}
