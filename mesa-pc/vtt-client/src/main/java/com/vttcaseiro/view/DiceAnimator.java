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

    private static final Pattern GROUP = Pattern.compile("(\\d*)d(\\d+)(?:k[hl]\\d+)?\\s*\\[([^\\]]*)\\]");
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
            Matcher num = Pattern.compile("^(\\d+)").matcher(p);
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

    private StackPane dieFlat(Die d, ParallelTransition all, int i) {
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
        RotateTransition spin = new RotateTransition(Duration.millis(900), body);
        spin.setByAngle(540 + 180 * ThreadLocalRandom.current().nextInt(3));
        all.getChildren().add(withLanding(die, number, d, i, spin));
        return die;
    }

    // ---------------- 3D

    private StackPane die3d(Die d, ParallelTransition all, int i) {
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
        ThreadLocalRandom r = ThreadLocalRandom.current();
        // gira rapido e vai freando ate parar numa posicao qualquer (o numero aparece por cima)
        Timeline tumble = new Timeline(
                new KeyFrame(Duration.ZERO, new KeyValue(rx.angleProperty(), r.nextInt(360)),
                        new KeyValue(ry.angleProperty(), r.nextInt(360)), new KeyValue(rz.angleProperty(), r.nextInt(360))),
                new KeyFrame(Duration.millis(950),
                        new KeyValue(rx.angleProperty(), 720 + r.nextInt(360), Interpolator.SPLINE(0.1, 0.7, 0.3, 1)),
                        new KeyValue(ry.angleProperty(), 540 + r.nextInt(360), Interpolator.SPLINE(0.1, 0.7, 0.3, 1)),
                        new KeyValue(rz.angleProperty(), 360 + r.nextInt(360), Interpolator.SPLINE(0.1, 0.7, 0.3, 1))));
        all.getChildren().add(withLanding(die, number, d, i, tumble));
        return die;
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
