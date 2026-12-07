package com.vttcaseiro.importer;

import com.vttcaseiro.model.MapPin;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.Set;

/**
 * Gerador de cidades e vilas proprio (codigo nosso; a ideia de bairros em celulas, muralha, portoes e ruas e a mesma
 * dos geradores de cidade conhecidos). Passos:
 * <ol>
 * <li>pontos em espiral: os de dentro viram bairros, os de fora, campos e matas;</li>
 * <li>celulas de Voronoi (cada uma convexa, o que deixa recortar facil);</li>
 * <li>muralha na borda dos bairros, com torres e portoes; ruas principais da praca ate cada portao;</li>
 * <li>cada bairro recortado em lotes (as casas); praca do mercado, templo, castelo, parque, rio com pontes;</li>
 * <li>desenho em PNG e os lugares (portoes, praca, templo, tavernas, lojas) como pins.</li>
 * </ol>
 * Mesma semente e mesmas opcoes = mesma cidade.
 */
public final class CityGenerator {

    /** Opcoes. size: 0 vila, 1 cidade pequena, 2 cidade, 3 cidade grande. */
    public record Options(long seed, String name, int size, boolean walls, boolean castle, boolean temple, boolean river) {
    }

    /** Resultado: a imagem, o tamanho dela, os pins (em pixels da imagem) e o texto pro Diario. */
    public record Result(String title, byte[] png, int width, int height, List<MapPin> pins, String journalText,
                         int buildings, int population) {
    }

    private enum Ward { PLAZA, HOUSES, TEMPLE, CASTLE, PARK, SUBURB, FARM, WOODS }

    private static final class Cell {
        final double[] site;
        List<double[]> poly;
        boolean inner;
        Ward ward;
        final List<List<double[]>> lots = new ArrayList<>();

        Cell(double[] site) {
            this.site = site;
        }
    }

    private CityGenerator() {
    }

    // ------------------------------------------------------------------ geracao

    public static Result generate(Options o) throws IOException {
        Random rnd = new Random(o.seed());
        int size = Math.max(0, Math.min(3, o.size()));
        int inner = new int[]{9, 20, 36, 60}[size];
        int total = inner * 3 + 12;
        double c = 5.64; // celula de dentro ~ 100 unidades de area
        List<Cell> cells = new ArrayList<>();
        double golden = Math.PI * (3 - Math.sqrt(5));
        double rInner = c * Math.sqrt(inner);
        for (int i = 0; i < total; i++) {
            double r = i < inner ? c * Math.sqrt(i + 0.5) : rInner + 1.7 * c * (Math.sqrt(i + 0.5) - Math.sqrt(inner));
            double a = i * golden + rnd.nextDouble() * 0.3;
            double j = i == 0 ? 0 : c * 0.35;
            cells.add(new Cell(new double[]{r * Math.cos(a) + (rnd.nextDouble() - 0.5) * j,
                    r * Math.sin(a) + (rnd.nextDouble() - 0.5) * j}));
        }
        double rOuter = rInner + 1.7 * c * (Math.sqrt(total) - Math.sqrt(inner));
        double half = rOuter * 0.78;
        List<double[]> box = List.of(new double[]{-half, -half}, new double[]{half, -half},
                new double[]{half, half}, new double[]{-half, half});
        for (int i = 0; i < cells.size(); i++) {
            Cell ci = cells.get(i);
            Integer[] near = new Integer[cells.size()];
            for (int k = 0; k < near.length; k++) near[k] = k;
            Arrays.sort(near, (a, b) -> Double.compare(d2(ci.site, cells.get(a).site), d2(ci.site, cells.get(b).site)));
            List<double[]> poly = new ArrayList<>(box);
            for (int k = 1; k < Math.min(near.length, 40) && !poly.isEmpty(); k++) {
                double[] sj = cells.get(near[k]).site;
                double nx = sj[0] - ci.site[0], ny = sj[1] - ci.site[1];
                double mx = (sj[0] + ci.site[0]) / 2, my = (sj[1] + ci.site[1]) / 2;
                poly = clip(poly, nx, ny, nx * mx + ny * my); // lado do proprio ponto
            }
            ci.poly = poly;
            ci.inner = i < inner;
        }
        cells.removeIf(cl -> cl.poly.size() < 3);

        // vertices compartilhados (o mesmo canto das celulas vizinhas vira um so)
        Snap snap = new Snap();
        Map<Long, Integer> innerEdgeCount = new HashMap<>();
        Map<Long, List<Cell>> edgeCells = new HashMap<>();
        for (Cell cl : cells) {
            for (int k = 0; k < cl.poly.size(); k++) {
                int a = snap.id(cl.poly.get(k)), b = snap.id(cl.poly.get((k + 1) % cl.poly.size()));
                if (a == b) continue;
                long e = edge(a, b);
                edgeCells.computeIfAbsent(e, x -> new ArrayList<>()).add(cl);
                if (cl.inner) innerEdgeCount.merge(e, 1, Integer::sum);
            }
        }
        // borda da cidade: aresta de bairro que encosta em celula de fora
        Set<Long> boundary = new HashSet<>();
        for (Map.Entry<Long, Integer> e : innerEdgeCount.entrySet()) {
            if (e.getValue() == 1 && edgeCells.get(e.getKey()).size() == 2) boundary.add(e.getKey());
        }
        List<Integer> wallLoop = loop(boundary);

        // bairros especiais
        Cell plaza = cells.get(0);
        plaza.ward = Ward.PLAZA;
        List<Cell> innerCells = new ArrayList<>();
        for (Cell cl : cells) if (cl.inner && cl != plaza) innerCells.add(cl);
        Set<Cell> touchingWall = new HashSet<>();
        for (long e : boundary) for (Cell cl : edgeCells.get(e)) touchingWall.add(cl);
        Cell castle = null;
        if (o.castle() && innerCells.size() > 4) {
            List<Cell> options = new ArrayList<>();
            for (Cell cl : innerCells) if (touchingWall.contains(cl) && !neighbors(cl, plaza, snap)) options.add(cl);
            if (!options.isEmpty()) {
                castle = options.get(rnd.nextInt(options.size()));
                castle.ward = Ward.CASTLE;
            }
        }
        Cell temple = null;
        if (o.temple()) {
            List<Cell> options = new ArrayList<>();
            for (Cell cl : innerCells) if (cl.ward == null && neighbors(cl, plaza, snap)) options.add(cl);
            if (!options.isEmpty()) {
                temple = options.get(rnd.nextInt(options.size()));
                temple.ward = Ward.TEMPLE;
            }
        }
        if (innerCells.size() > 18) {
            List<Cell> options = new ArrayList<>();
            for (Cell cl : innerCells) if (cl.ward == null) options.add(cl);
            options.get(rnd.nextInt(options.size())).ward = Ward.PARK;
        }
        for (Cell cl : innerCells) if (cl.ward == null) cl.ward = Ward.HOUSES;
        boolean walled = o.walls() && wallLoop.size() >= 4 && size > 0;
        for (Cell cl : cells) {
            if (cl.inner) continue;
            boolean nearCity = touchingWall.contains(cl);
            double r = Math.hypot(cl.site[0], cl.site[1]);
            if (nearCity && rnd.nextDouble() < (walled ? 0.45 : 0.65)) cl.ward = Ward.SUBURB;
            else cl.ward = r > rOuter * 0.7 && rnd.nextDouble() < 0.45 ? Ward.WOODS : rnd.nextDouble() < 0.8 ? Ward.FARM : Ward.WOODS;
        }

        // portoes e ruas principais
        int gateCount = walled || size > 0 ? new int[]{2, 3, 4, 5}[size] : 2;
        List<Integer> gates = pickGates(rnd, wallLoop, snap, gateCount);
        Set<Long> castleEdges = new HashSet<>();
        if (castle != null) castleEdges.addAll(edgesOf(castle, snap));
        Set<Long> plazaEdges = new HashSet<>(edgesOf(plaza, snap));
        Set<Integer> plazaVerts = new HashSet<>();
        for (double[] p : plaza.poly) plazaVerts.add(snap.id(p));
        Set<Long> mainRoads = new HashSet<>();
        List<List<double[]>> outsideRoads = new ArrayList<>();
        for (int g : gates) {
            List<Integer> path = shortest(edgeCells.keySet(), snap, g, plazaVerts, castleEdges, boundary);
            if (path == null) continue;
            for (int k = 0; k + 1 < path.size(); k++) mainRoads.add(edge(path.get(k), path.get(k + 1)));
            outsideRoads.add(roadOut(rnd, snap.p(g), half));
        }
        mainRoads.removeAll(plazaEdges); // a borda da praca ja e aberta

        // rio (opcional): atravessa o mapa sem passar pela praca
        List<double[]> river = o.river() ? river(rnd, half, c) : List.of();
        double riverHalf = c * 0.55;

        // lotes (casas)
        int buildings = 0, inside = 0, outside = 0;
        for (Cell cl : cells) {
            Ward w = cl.ward;
            if (w == Ward.FARM || w == Ward.WOODS || w == Ward.PARK || w == Ward.PLAZA) continue;
            List<double[]> base = inset(cl.poly, snap, mainRoads, c);
            if (base.size() < 3) continue;
            if (w == Ward.TEMPLE) {
                List<double[]> t = shrink(base, 0.55);
                cl.lots.add(t);
            } else if (w == Ward.CASTLE) {
                cl.lots.add(shrink(base, 0.45)); // a torre de menagem
            } else {
                double minArea = w == Ward.SUBURB ? 9 : 5.5;
                List<List<double[]>> lots = new ArrayList<>();
                split(base, minArea, rnd, lots, 0);
                for (List<double[]> lot : lots) {
                    if (rnd.nextDouble() < (w == Ward.SUBURB ? 0.45 : 0.06)) continue; // quintal / patio
                    double[] ce = centroid(lot);
                    if (!river.isEmpty() && distToPolyline(ce, river) < riverHalf + 1.2) continue;
                    List<double[]> b = shrink(lot, w == Ward.SUBURB ? 0.8 : 0.9);
                    if (area(b) < 1.2) continue;
                    cl.lots.add(b);
                }
            }
            buildings += cl.lots.size();
            if (cl.inner) inside += cl.lots.size();
            else outside += cl.lots.size();
        }
        int population = inside * (size == 0 ? 5 : 7) + outside * 4;

        // ---- desenho
        int px = new int[]{2200, 2600, 3000, 3400}[size];
        double scale = px / (2 * half);
        BufferedImage img = new BufferedImage(px, px, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(new Color(0xE9DFC6));
            g.fillRect(0, 0, px, px);
            java.util.function.Function<double[], double[]> T = p -> new double[]{(p[0] + half) * scale, (p[1] + half) * scale};
            Color ink = new Color(0x3A3128);

            // campos e matas
            for (Cell cl : cells) {
                if (cl.ward == Ward.FARM) drawFarm(g, rnd, cl.poly, T, scale);
                else if (cl.ward == Ward.WOODS) drawTrees(g, rnd, shrink(cl.poly, 0.9), T, scale, 0.55);
            }
            // rio
            if (!river.isEmpty()) {
                g.setColor(new Color(0x8DB4C9));
                g.setStroke(new BasicStroke((float) (riverHalf * 2 * scale), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(polyline(river, T));
                g.setColor(new Color(0x6E98B0));
                g.setStroke(new BasicStroke((float) Math.max(1.5, scale * 0.15)));
                g.draw(polyline(offsetLine(river, riverHalf), T));
                g.draw(polyline(offsetLine(river, -riverHalf), T));
            }
            // estradas de fora e ruas principais
            Color road = new Color(0xD8C8A4);
            g.setStroke(new BasicStroke((float) (c * 0.32 * scale), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(road);
            for (List<double[]> r : outsideRoads) g.draw(polyline(r, T));
            // praca
            g.setColor(new Color(0xDCCDAA));
            g.fill(polygon(plaza.poly, T));
            // parque
            for (Cell cl : cells) {
                if (cl.ward != Ward.PARK) continue;
                g.setColor(new Color(0xB9C49A));
                g.fill(polygon(shrink(cl.poly, 0.85), T));
                drawTrees(g, rnd, shrink(cl.poly, 0.75), T, scale, 0.35);
            }
            // casas
            Color house = new Color(0xA8977C), houseSub = new Color(0xB5A68C);
            g.setStroke(new BasicStroke((float) Math.max(1, scale * 0.12)));
            for (Cell cl : cells) {
                for (List<double[]> lot : cl.lots) {
                    Path2D s = polygon(lot, T);
                    g.setColor(cl.ward == Ward.TEMPLE ? new Color(0x8C7B6A) : cl.ward == Ward.CASTLE ? new Color(0x7D6F60)
                            : cl.ward == Ward.SUBURB ? houseSub : house);
                    g.fill(s);
                    g.setColor(ink);
                    g.draw(s);
                }
            }
            // templo: uma cruz de corredores no telhado
            if (temple != null && !temple.lots.isEmpty()) {
                double[] ce = T.apply(centroid(temple.lots.get(0)));
                g.setColor(ink);
                g.setStroke(new BasicStroke((float) Math.max(2, scale * 0.25)));
                double r = scale * c * 0.18;
                g.drawLine((int) (ce[0] - r), (int) ce[1], (int) (ce[0] + r), (int) ce[1]);
                g.drawLine((int) ce[0], (int) (ce[1] - r), (int) ce[0], (int) (ce[1] + r));
            }
            // praca: fonte e barracas
            double[] pc = T.apply(centroid(plaza.poly));
            double fr = scale * c * 0.12;
            g.setColor(new Color(0x8DB4C9));
            g.fill(new Ellipse2D.Double(pc[0] - fr, pc[1] - fr, fr * 2, fr * 2));
            g.setColor(ink);
            g.setStroke(new BasicStroke((float) Math.max(1, scale * 0.12)));
            g.draw(new Ellipse2D.Double(pc[0] - fr, pc[1] - fr, fr * 2, fr * 2));
            for (int k = 0; k < 6 + size * 2; k++) {
                double[] p = randomInside(rnd, shrink(plaza.poly, 0.7));
                if (p == null || Math.hypot(p[0] - centroid(plaza.poly)[0], p[1] - centroid(plaza.poly)[1]) < c * 0.25) continue;
                double[] q = T.apply(p);
                double w = scale * c * 0.07;
                g.setColor(new Color(0xC27C5A));
                g.fillRect((int) (q[0] - w), (int) (q[1] - w * 0.7), (int) (2 * w), (int) (1.4 * w));
                g.setColor(ink);
                g.drawRect((int) (q[0] - w), (int) (q[1] - w * 0.7), (int) (2 * w), (int) (1.4 * w));
            }
            // pontes: onde estrada ou rua principal cruza o rio
            if (!river.isEmpty()) {
                List<double[][]> segs = new ArrayList<>();
                for (long e : mainRoads) segs.add(new double[][]{snap.p((int) (e >> 32)), snap.p((int) e)});
                for (List<double[]> r : outsideRoads) for (int k = 0; k + 1 < r.size(); k++) segs.add(new double[][]{r.get(k), r.get(k + 1)});
                List<double[]> bridges = new ArrayList<>();
                for (double[][] s : segs) {
                    for (int k = 0; k + 1 < river.size(); k++) {
                        double[] x = intersect(s[0], s[1], river.get(k), river.get(k + 1));
                        if (x == null) continue;
                        boolean near = false; // duas ruas cruzando no mesmo ponto: uma ponte so
                        for (double[] b : bridges) if (Math.hypot(b[0] - x[0], b[1] - x[1]) < c * 1.5) near = true;
                        if (near) continue;
                        bridges.add(x);
                        drawBridge(g, x, s[0], s[1], riverHalf, c, T, scale, ink);
                    }
                }
            }
            // castelo: muralha propria com torres
            if (castle != null) {
                List<double[]> cw = shrink(inset(castle.poly, snap, Set.of(), c), 0.97);
                g.setColor(ink);
                g.setStroke(new BasicStroke((float) (c * 0.16 * scale), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(polygon(cw, T));
                for (double[] v : cw) tower(g, T.apply(v), scale * c * 0.13, ink);
            }
            // muralha da cidade, torres e portoes
            if (walled) {
                List<double[]> wall = new ArrayList<>();
                for (int v : wallLoop) wall.add(snap.p(v));
                g.setColor(ink);
                g.setStroke(new BasicStroke((float) (c * 0.2 * scale), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(polygon(wall, T));
                Set<Integer> gateSet = new HashSet<>(gates);
                for (int v : wallLoop) {
                    double[] p = T.apply(snap.p(v));
                    if (gateSet.contains(v)) gate(g, p, scale * c * 0.22, ink);
                    else tower(g, p, scale * c * 0.16, ink);
                }
            }
            // nome
            String title = o.name() == null || o.name().isBlank() ? randomName(rnd) : o.name().strip();
            Font font = new Font(Font.SERIF, Font.BOLD | Font.ITALIC, (int) (px * 0.035));
            g.setFont(font);
            FontMetrics fm = g.getFontMetrics();
            int tw = fm.stringWidth(title);
            g.setColor(new Color(0xE9DFC6));
            g.fillRoundRect(px / 2 - tw / 2 - 30, (int) (px * 0.02), tw + 60, fm.getHeight() + 16, 20, 20);
            g.setColor(ink);
            g.drawString(title, px / 2 - tw / 2, (int) (px * 0.02) + fm.getAscent() + 8);

            // ---- pins e Diario
            List<MapPin> pins = new ArrayList<>();
            StringBuilder j = new StringBuilder();
            String kind = size == 0 ? "Vila" : size == 3 ? "Cidade grande" : size == 1 ? "Cidade pequena" : "Cidade";
            j.append(title).append(" (").append(kind.toLowerCase()).append("): cerca de ").append(population)
                    .append(" habitantes, ").append(buildings).append(" construções.");
            if (walled) j.append(" Cercada por muralha, com ").append(gates.size()).append(" portões.");
            if (!river.isEmpty()) j.append(" Um rio corta a cidade.");
            j.append("\n\n");
            double[] pcu = centroid(plaza.poly);
            String market = size == 0 ? "Largo da vila" : "Praça do Mercado";
            pins.add(pin(T.apply(pcu), market, "info", "Feira, fofocas e anúncios. " + pick(rnd, MARKET_HOOKS)));
            j.append(market).append(": ").append(pick(rnd, MARKET_HOOKS)).append("\n");
            if (temple != null) {
                String t = "Templo " + pick(rnd, TEMPLES);
                pins.add(pin(T.apply(centroid(temple.poly)), t, "templo", pick(rnd, TEMPLE_HOOKS)));
                j.append(t).append("\n");
            }
            if (castle != null) {
                String t = size >= 2 ? "Castelo do senhor da cidade" : "Fortim da guarda";
                pins.add(pin(T.apply(centroid(castle.poly)), t, "info", pick(rnd, CASTLE_HOOKS)));
                j.append(t).append("\n");
            }
            for (int gi = 0; gi < gates.size() && walled; gi++) {
                double[] gp = snap.p(gates.get(gi));
                String t = "Portão " + direction(gp);
                pins.add(pin(T.apply(gp), t, "info", "Guardas cobram pedágio de quem entra com carroça."));
            }
            // tavernas e lojas: em casas perto das ruas principais
            List<double[]> spots = new ArrayList<>();
            for (Cell cl : cells) {
                if (cl.ward != Ward.HOUSES && cl.ward != Ward.SUBURB) continue;
                for (List<double[]> lot : cl.lots) spots.add(centroid(lot));
            }
            java.util.Collections.shuffle(spots, rnd);
            int taverns = 1 + size, shops = 2 + size;
            List<double[]> used = new ArrayList<>();
            int ti = 0, si = 0;
            for (double[] s : spots) {
                boolean far = true;
                for (double[] u : used) if (Math.hypot(u[0] - s[0], u[1] - s[1]) < c * 1.5) far = false;
                if (!far) continue;
                if (ti < taverns) {
                    String t = tavernName(rnd);
                    pins.add(pin(T.apply(s), t, "taverna", pick(rnd, TAVERN_HOOKS)));
                    j.append("Taverna ").append(t).append(": ").append(pick(rnd, TAVERN_HOOKS)).append("\n");
                    ti++;
                } else if (si < shops) {
                    String t = SHOPS[si % SHOPS.length];
                    pins.add(pin(T.apply(s), t, "loja", "Dono: " + pick(rnd, OWNERS) + "."));
                    j.append(t).append(" (").append(pick(rnd, OWNERS)).append(")\n");
                    si++;
                } else break;
                used.add(s);
            }
            j.append("\nSemente ").append(o.seed()).append(" (a mesma semente gera a mesma cidade).");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            g.dispose();
            ImageIO.write(img, "png", out);
            return new Result(title, out.toByteArray(), px, px, pins, j.toString(), buildings, population);
        } finally {
            g.dispose();
        }
    }

    // ------------------------------------------------------------------ geometria

    /** Corta o poligono (convexo) pelo semiplano a*x + b*y &lt;= c. */
    static List<double[]> clip(List<double[]> poly, double a, double b, double c) {
        List<double[]> out = new ArrayList<>();
        int n = poly.size();
        for (int i = 0; i < n; i++) {
            double[] p = poly.get(i), q = poly.get((i + 1) % n);
            double fp = a * p[0] + b * p[1] - c, fq = a * q[0] + b * q[1] - c;
            if (fp <= 0) out.add(p);
            if ((fp < 0 && fq > 0) || (fp > 0 && fq < 0)) {
                double t = fp / (fp - fq);
                out.add(new double[]{p[0] + (q[0] - p[0]) * t, p[1] + (q[1] - p[1]) * t});
            }
        }
        return out;
    }

    static double area(List<double[]> p) {
        double s = 0;
        for (int i = 0; i < p.size(); i++) {
            double[] a = p.get(i), b = p.get((i + 1) % p.size());
            s += a[0] * b[1] - b[0] * a[1];
        }
        return Math.abs(s) / 2;
    }

    static double[] centroid(List<double[]> p) {
        double x = 0, y = 0;
        for (double[] v : p) {
            x += v[0];
            y += v[1];
        }
        return new double[]{x / p.size(), y / p.size()};
    }

    /** Encolhe em volta do centro (fator 0-1). */
    static List<double[]> shrink(List<double[]> p, double f) {
        double[] c = centroid(p);
        List<double[]> out = new ArrayList<>();
        for (double[] v : p) out.add(new double[]{c[0] + (v[0] - c[0]) * f, c[1] + (v[1] - c[1]) * f});
        return out;
    }

    /** Recua cada lado pra dentro: rua comum estreita, rua principal mais larga. */
    private static List<double[]> inset(List<double[]> poly, Snap snap, Set<Long> mainRoads, double c) {
        double[] ce = centroid(poly);
        List<double[]> out = new ArrayList<>(poly);
        for (int k = 0; k < poly.size(); k++) {
            double[] p = poly.get(k), q = poly.get((k + 1) % poly.size());
            double dx = q[0] - p[0], dy = q[1] - p[1], len = Math.hypot(dx, dy);
            if (len < 1e-9) continue;
            double nx = -dy / len, ny = dx / len; // normal; vira pra dentro (lado do centro)
            if (nx * (ce[0] - p[0]) + ny * (ce[1] - p[1]) < 0) {
                nx = -nx;
                ny = -ny;
            }
            boolean main = mainRoads.contains(edge(snap.id(p), snap.id(q)));
            double d = c * (main ? 0.22 : 0.09);
            // manter n.(x - p) >= d  ==  (-n).x <= -(n.p + d)
            out = clip(out, -nx, -ny, -(nx * p[0] + ny * p[1] + d));
            if (out.size() < 3) return out;
        }
        return out;
    }

    /** Recorta em lotes: corta perpendicular ao lado mais comprido, ate o lote ficar do tamanho de uma casa. */
    private static void split(List<double[]> poly, double minArea, Random rnd, List<List<double[]>> out, int depth) {
        double a = area(poly);
        if (poly.size() < 3 || a < 0.5) return;
        if (a < minArea * (0.7 + rnd.nextDouble() * 0.8) || depth > 12) {
            out.add(poly);
            return;
        }
        int longest = 0;
        double best = -1;
        for (int k = 0; k < poly.size(); k++) {
            double[] p = poly.get(k), q = poly.get((k + 1) % poly.size());
            double l = Math.hypot(q[0] - p[0], q[1] - p[1]);
            if (l > best) {
                best = l;
                longest = k;
            }
        }
        double[] p = poly.get(longest), q = poly.get((longest + 1) % poly.size());
        double t = 0.4 + rnd.nextDouble() * 0.2;
        double mx = p[0] + (q[0] - p[0]) * t, my = p[1] + (q[1] - p[1]) * t;
        double dx = q[0] - p[0], dy = q[1] - p[1];
        // linha de corte perpendicular ao lado, passando por (mx, my): dx*x + dy*y = dx*mx + dy*my
        double cc = dx * mx + dy * my;
        split(clip(poly, dx, dy, cc), minArea, rnd, out, depth + 1);
        split(clip(poly, -dx, -dy, -cc), minArea, rnd, out, depth + 1);
    }

    private static double[] randomInside(Random rnd, List<double[]> poly) {
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (double[] v : poly) {
            minX = Math.min(minX, v[0]); maxX = Math.max(maxX, v[0]);
            minY = Math.min(minY, v[1]); maxY = Math.max(maxY, v[1]);
        }
        for (int t = 0; t < 30; t++) {
            double[] p = {minX + rnd.nextDouble() * (maxX - minX), minY + rnd.nextDouble() * (maxY - minY)};
            if (inside(poly, p)) return p;
        }
        return null;
    }

    static boolean inside(List<double[]> poly, double[] p) {
        boolean in = false;
        for (int i = 0, j = poly.size() - 1; i < poly.size(); j = i++) {
            double[] a = poly.get(i), b = poly.get(j);
            if ((a[1] > p[1]) != (b[1] > p[1]) && p[0] < (b[0] - a[0]) * (p[1] - a[1]) / (b[1] - a[1]) + a[0]) in = !in;
        }
        return in;
    }

    private static double d2(double[] a, double[] b) {
        double dx = a[0] - b[0], dy = a[1] - b[1];
        return dx * dx + dy * dy;
    }

    private static long edge(int a, int b) {
        return a < b ? ((long) a << 32) | (b & 0xffffffffL) : ((long) b << 32) | (a & 0xffffffffL);
    }

    /** Vertices quase iguais (mesmo canto calculado por duas celulas) viram um so. */
    private static final class Snap {
        private final Map<Long, List<Integer>> grid = new HashMap<>();
        private final List<double[]> pts = new ArrayList<>();

        int id(double[] p) {
            long gx = Math.round(p[0] * 4), gy = Math.round(p[1] * 4);
            for (long dx = -1; dx <= 1; dx++) {
                for (long dy = -1; dy <= 1; dy++) {
                    List<Integer> l = grid.get(((gx + dx) << 32) ^ ((gy + dy) & 0xffffffffL));
                    if (l == null) continue;
                    for (int i : l) if (d2(pts.get(i), p) < 0.01) return i;
                }
            }
            pts.add(p);
            grid.computeIfAbsent((gx << 32) ^ (gy & 0xffffffffL), k -> new ArrayList<>()).add(pts.size() - 1);
            return pts.size() - 1;
        }

        double[] p(int id) {
            return pts.get(id);
        }
    }

    private static Set<Long> edgesOf(Cell cl, Snap snap) {
        Set<Long> out = new HashSet<>();
        for (int k = 0; k < cl.poly.size(); k++) {
            int a = snap.id(cl.poly.get(k)), b = snap.id(cl.poly.get((k + 1) % cl.poly.size()));
            if (a != b) out.add(edge(a, b));
        }
        return out;
    }

    private static boolean neighbors(Cell a, Cell b, Snap snap) {
        Set<Long> ea = edgesOf(a, snap);
        for (long e : edgesOf(b, snap)) if (ea.contains(e)) return true;
        return false;
    }

    /** As arestas da borda em ordem (um contorno fechado); vazio se nao fechar. */
    private static List<Integer> loop(Set<Long> boundary) {
        Map<Integer, List<Integer>> adj = new HashMap<>();
        for (long e : boundary) {
            int a = (int) (e >> 32), b = (int) e;
            adj.computeIfAbsent(a, k -> new ArrayList<>()).add(b);
            adj.computeIfAbsent(b, k -> new ArrayList<>()).add(a);
        }
        if (adj.isEmpty()) return List.of();
        for (List<Integer> l : adj.values()) if (l.size() != 2) return List.of(); // contorno estranho: sem muralha
        List<Integer> out = new ArrayList<>();
        int start = adj.keySet().iterator().next(), prev = -1, cur = start;
        do {
            out.add(cur);
            List<Integer> n = adj.get(cur);
            int next = n.get(0) != prev ? n.get(0) : n.get(1);
            prev = cur;
            cur = next;
        } while (cur != start && out.size() <= boundary.size());
        return out.size() == boundary.size() ? out : List.of();
    }

    private static List<Integer> pickGates(Random rnd, List<Integer> loop, Snap snap, int count) {
        List<Integer> gates = new ArrayList<>();
        if (loop.isEmpty()) return gates;
        gates.add(loop.get(rnd.nextInt(loop.size())));
        while (gates.size() < Math.min(count, loop.size() / 2)) {
            int best = -1;
            double bestGap = -1;
            for (int v : loop) {
                double ang = Math.atan2(snap.p(v)[1], snap.p(v)[0]), gap = Math.PI * 2;
                for (int gt : gates) {
                    double d = Math.abs(ang - Math.atan2(snap.p(gt)[1], snap.p(gt)[0]));
                    gap = Math.min(gap, Math.min(d, Math.PI * 2 - d));
                }
                if (gap > bestGap) {
                    bestGap = gap;
                    best = v;
                }
            }
            gates.add(best);
        }
        return gates;
    }

    /** Caminho pelas bordas das celulas, do portao ate a praca (evitando o castelo e andar colado na muralha). */
    private static List<Integer> shortest(Set<Long> edges, Snap snap, int from, Set<Integer> targets, Set<Long> avoid,
                                          Set<Long> wall) {
        Map<Integer, List<int[]>> adj = new HashMap<>();
        for (long e : edges) {
            if (avoid.contains(e)) continue;
            int a = (int) (e >> 32), b = (int) e;
            int w = wall.contains(e) ? 6 : 1;
            adj.computeIfAbsent(a, k -> new ArrayList<>()).add(new int[]{b, w});
            adj.computeIfAbsent(b, k -> new ArrayList<>()).add(new int[]{a, w});
        }
        Map<Integer, Double> dist = new HashMap<>();
        Map<Integer, Integer> prev = new HashMap<>();
        PriorityQueue<double[]> q = new PriorityQueue<>((x, y) -> Double.compare(x[0], y[0]));
        dist.put(from, 0.0);
        q.add(new double[]{0, from});
        while (!q.isEmpty()) {
            double[] top = q.poll();
            int u = (int) top[1];
            if (top[0] > dist.getOrDefault(u, Double.MAX_VALUE)) continue;
            if (targets.contains(u)) {
                List<Integer> path = new ArrayList<>();
                for (Integer v = u; v != null; v = prev.get(v)) path.add(v);
                return path;
            }
            for (int[] n : adj.getOrDefault(u, List.of())) {
                double[] a = snap.p(u), b = snap.p(n[0]);
                double d = top[0] + Math.hypot(a[0] - b[0], a[1] - b[1]) * n[1];
                if (d < dist.getOrDefault(n[0], Double.MAX_VALUE)) {
                    dist.put(n[0], d);
                    prev.put(n[0], u);
                    q.add(new double[]{d, n[0]});
                }
            }
        }
        return null;
    }

    /** Estrada do portao ate a beira do mapa, com umas curvas. */
    private static List<double[]> roadOut(Random rnd, double[] gate, double half) {
        List<double[]> r = new ArrayList<>();
        double ang = Math.atan2(gate[1], gate[0]);
        double[] p = gate.clone();
        r.add(p.clone());
        for (int k = 0; k < 60; k++) {
            ang += (rnd.nextDouble() - 0.5) * 0.25;
            p = new double[]{p[0] + Math.cos(ang) * 3, p[1] + Math.sin(ang) * 3};
            r.add(p.clone());
            if (Math.abs(p[0]) > half * 1.05 || Math.abs(p[1]) > half * 1.05) break;
        }
        return r;
    }

    private static List<double[]> river(Random rnd, double half, double c) {
        boolean horizontal = rnd.nextBoolean();
        double off = (rnd.nextBoolean() ? 1 : -1) * c * (1.0 + rnd.nextDouble() * 1.2);
        List<double[]> r = new ArrayList<>();
        double phase = rnd.nextDouble() * Math.PI * 2, amp = c * (0.6 + rnd.nextDouble()), freq = 1.5 + rnd.nextDouble();
        for (double t = -half * 1.1; t <= half * 1.1; t += c * 0.4) {
            double w = off + amp * Math.sin(t / half * freq + phase);
            r.add(horizontal ? new double[]{t, w} : new double[]{w, t});
        }
        return r;
    }

    private static List<double[]> offsetLine(List<double[]> line, double d) {
        List<double[]> out = new ArrayList<>();
        for (int k = 0; k < line.size(); k++) {
            double[] a = line.get(Math.max(0, k - 1)), b = line.get(Math.min(line.size() - 1, k + 1));
            double dx = b[0] - a[0], dy = b[1] - a[1], l = Math.hypot(dx, dy);
            out.add(new double[]{line.get(k)[0] - dy / l * d, line.get(k)[1] + dx / l * d});
        }
        return out;
    }

    static double distToPolyline(double[] p, List<double[]> line) {
        double best = Double.MAX_VALUE;
        for (int k = 0; k + 1 < line.size(); k++) {
            double[] a = line.get(k), b = line.get(k + 1);
            double dx = b[0] - a[0], dy = b[1] - a[1];
            double t = Math.max(0, Math.min(1, ((p[0] - a[0]) * dx + (p[1] - a[1]) * dy) / (dx * dx + dy * dy)));
            best = Math.min(best, Math.hypot(p[0] - a[0] - t * dx, p[1] - a[1] - t * dy));
        }
        return best;
    }

    private static double[] intersect(double[] p1, double[] p2, double[] p3, double[] p4) {
        double d = (p2[0] - p1[0]) * (p4[1] - p3[1]) - (p2[1] - p1[1]) * (p4[0] - p3[0]);
        if (Math.abs(d) < 1e-12) return null;
        double t = ((p3[0] - p1[0]) * (p4[1] - p3[1]) - (p3[1] - p1[1]) * (p4[0] - p3[0])) / d;
        double u = ((p3[0] - p1[0]) * (p2[1] - p1[1]) - (p3[1] - p1[1]) * (p2[0] - p1[0])) / d;
        if (t < 0 || t > 1 || u < 0 || u > 1) return null;
        return new double[]{p1[0] + t * (p2[0] - p1[0]), p1[1] + t * (p2[1] - p1[1])};
    }

    // ------------------------------------------------------------------ desenho

    private static Path2D polygon(List<double[]> p, java.util.function.Function<double[], double[]> T) {
        Path2D s = new Path2D.Double();
        for (int i = 0; i < p.size(); i++) {
            double[] q = T.apply(p.get(i));
            if (i == 0) s.moveTo(q[0], q[1]);
            else s.lineTo(q[0], q[1]);
        }
        s.closePath();
        return s;
    }

    private static Path2D polyline(List<double[]> p, java.util.function.Function<double[], double[]> T) {
        Path2D s = new Path2D.Double();
        for (int i = 0; i < p.size(); i++) {
            double[] q = T.apply(p.get(i));
            if (i == 0) s.moveTo(q[0], q[1]);
            else s.lineTo(q[0], q[1]);
        }
        return s;
    }

    private static void drawFarm(Graphics2D g, Random rnd, List<double[]> poly, java.util.function.Function<double[], double[]> T,
                                 double scale) {
        List<double[]> base = shrink(poly, 0.94);
        double ang = rnd.nextDouble() * Math.PI;
        double nx = Math.cos(ang), ny = Math.sin(ang);
        double min = Double.MAX_VALUE, max = -Double.MAX_VALUE;
        for (double[] v : base) {
            double d = v[0] * nx + v[1] * ny;
            min = Math.min(min, d);
            max = Math.max(max, d);
        }
        int strips = 2 + rnd.nextInt(4);
        Color[] colors = {new Color(0xD3CF9E), new Color(0xC6CB94), new Color(0xDCCB92), new Color(0xBFC59A)};
        for (int s = 0; s < strips; s++) {
            double a = min + (max - min) * s / strips, b = min + (max - min) * (s + 1) / strips;
            List<double[]> strip = clip(clip(base, nx, ny, b), -nx, -ny, -a);
            if (strip.size() < 3) continue;
            strip = shrink(strip, 0.96);
            g.setColor(colors[rnd.nextInt(colors.length)]);
            g.fill(polygon(strip, T));
            g.setColor(new Color(0xA9A27A));
            g.setStroke(new BasicStroke((float) Math.max(1, scale * 0.08)));
            g.draw(polygon(strip, T));
        }
    }

    private static void drawTrees(Graphics2D g, Random rnd, List<double[]> poly, java.util.function.Function<double[], double[]> T,
                                  double scale, double density) {
        int n = (int) (area(poly) * density * 0.25);
        for (int k = 0; k < n; k++) {
            double[] p = randomInside(rnd, poly);
            if (p == null) continue;
            double[] q = T.apply(p);
            double r = scale * (0.55 + rnd.nextDouble() * 0.45);
            g.setColor(new Color(0x93A579));
            g.fill(new Ellipse2D.Double(q[0] - r, q[1] - r, 2 * r, 2 * r));
            g.setColor(new Color(0x6F7F58));
            g.setStroke(new BasicStroke((float) Math.max(1, scale * 0.08)));
            g.draw(new Ellipse2D.Double(q[0] - r, q[1] - r, 2 * r, 2 * r));
        }
    }

    private static void tower(Graphics2D g, double[] p, double r, Color ink) {
        g.setColor(ink);
        g.fill(new Ellipse2D.Double(p[0] - r, p[1] - r, 2 * r, 2 * r));
    }

    private static void gate(Graphics2D g, double[] p, double r, Color ink) {
        g.setColor(ink);
        g.fillRect((int) (p[0] - r), (int) (p[1] - r), (int) (2 * r), (int) (2 * r));
        g.setColor(new Color(0xD8C8A4));
        g.fillRect((int) (p[0] - r * 0.45), (int) (p[1] - r * 0.45), (int) (r * 0.9), (int) (r * 0.9));
    }

    private static void drawBridge(Graphics2D g, double[] x, double[] a, double[] b, double riverHalf, double c,
                                   java.util.function.Function<double[], double[]> T, double scale, Color ink) {
        double dx = b[0] - a[0], dy = b[1] - a[1], l = Math.hypot(dx, dy);
        if (l < 1e-9) return;
        dx /= l;
        dy /= l;
        double len = riverHalf * 1.5, w = c * 0.2;
        List<double[]> r = List.of(new double[]{x[0] - dx * len - dy * w, x[1] - dy * len + dx * w},
                new double[]{x[0] + dx * len - dy * w, x[1] + dy * len + dx * w},
                new double[]{x[0] + dx * len + dy * w, x[1] + dy * len - dx * w},
                new double[]{x[0] - dx * len + dy * w, x[1] - dy * len - dx * w});
        g.setColor(new Color(0xBFA982));
        g.fill(polygon(r, T));
        g.setColor(ink);
        g.setStroke(new BasicStroke((float) Math.max(1, scale * 0.1)));
        g.draw(polygon(r, T));
    }

    private static MapPin pin(double[] p, String title, String kind, String text) {
        MapPin pin = new MapPin(p[0], p[1], title, kind);
        pin.setText(text);
        return pin;
    }

    private static String direction(double[] p) {
        double a = Math.toDegrees(Math.atan2(-p[1], p[0])); // y da tela cresce pra baixo
        if (a < 0) a += 360;
        String[] dirs = {"Leste", "Nordeste", "Norte", "Noroeste", "Oeste", "Sudoeste", "Sul", "Sudeste"};
        return "do " + dirs[(int) Math.round(a / 45) % 8];
    }

    // ------------------------------------------------------------------ nomes e ganchos (texto proprio)

    private static <T> T pick(Random rnd, T[] a) {
        return a[rnd.nextInt(a.length)];
    }

    private static final String[] NAME_A = {"Pedra", "Porto", "Monte", "Vale", "Ponte", "Forte", "Torre", "Campo",
            "Fonte", "Rocha", "Bosque", "Serra"};
    private static final String[] NAME_B = {"Negra", "Clara", "Verde", "de Prata", "Real", "do Corvo", "das Brumas",
            "Velha", "Funda", "do Sol", "Alta", "dos Ventos", "do Rei", "Dourada"};
    private static final String[] SYL1 = {"Val", "Kor", "Mar", "Thal", "Bel", "Dur", "Ess", "Gal", "Hol", "Ar", "Ost", "Rav"};
    private static final String[] SYL2 = {"dren", "mora", "heim", "vale", "ford", "ness", "wick", "dor", "gard", "mar", "ton", "ia"};

    static String randomName(Random rnd) {
        if (rnd.nextBoolean()) return pick(rnd, NAME_A) + " " + pick(rnd, NAME_B);
        return pick(rnd, SYL1) + pick(rnd, SYL2);
    }

    private static final String[] TAVERN_A = {"Javali", "Corvo", "Dragão", "Barril", "Cálice", "Lobo", "Grifo", "Caneco",
            "Pônei", "Machado"};
    private static final String[] TAVERN_B = {"Dourado", "Bêbado", "Risonho", "de Ferro", "Cansado", "Manco", "Furioso",
            "Sonolento", "de Prata", "Torto"};

    private static String tavernName(Random rnd) {
        return "O " + pick(rnd, TAVERN_A) + " " + pick(rnd, TAVERN_B);
    }

    private static final String[] SHOPS = {"Ferreiro", "Mercado geral", "Alquimista", "Armeiro", "Arqueiro e flecheiro",
            "Curandeira", "Alfaiate", "Joalheiro"};
    private static final String[] OWNERS = {"Bram, mal-humorado e honesto", "Ilsa, que cobra caro mas entrega",
            "Tomas, curioso demais sobre aventureiros", "Mirela, que aceita trocas", "o velho Oskar, quase surdo",
            "Nadja, que sabe de todos os boatos", "os irmãos Fenn, sempre brigando", "Garrick, ex-soldado"};
    private static final String[] TAVERN_HOOKS = {"O dono procura alguém pra limpar o porão (tem algo lá embaixo).",
            "Um bardo canta sobre um tesouro perdido nas colinas.", "Mercenários recrutam para uma escolta.",
            "Mesa de apostas com dados viciados.", "Uma viajante encapuzada paga bebida pra quem ouvir a história dela.",
            "Briga toda noite; a guarda já desistiu."};
    private static final String[] MARKET_HOOKS = {"Um mercador vende um mapa que diz levar a uma masmorra.",
            "Pregoeiro anuncia recompensa por um bandido.", "Um batedor de carteiras age na multidão.",
            "Feira de animais: alguém tenta vender um filhote estranho.", "Um profeta grita que o fim está próximo."};
    private static final String[] TEMPLES = {"da Aurora", "do Deus da Forja", "da Colheita", "da Lua Prateada",
            "do Guardião das Estradas", "da Senhora das Tempestades"};
    private static final String[] TEMPLE_HOOKS = {"Os sacerdotes curam por uma doação.", "Uma relíquia sumiu do altar.",
            "A sacerdotisa pede ajuda com espíritos nas catacumbas.", "Abrigam refugiados de uma vila atacada."};
    private static final String[] CASTLE_HOOKS = {"O senhor da cidade contrata aventureiros discretos.",
            "Rumores de um prisioneiro importante na torre.", "A guarda está desfalcada depois de uma emboscada.",
            "Um banquete acontece esta semana; convites valem ouro."};
}
