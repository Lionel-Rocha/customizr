package com.vttcaseiro.importer;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * O relevo do mapa: sombra dos morros (luz vindo do noroeste) e os simbolos de montanha, colina, floresta, deserto e
 * pantano. Os simbolos que o usuario pos no gerador (vem no .map) ficam onde ele pos; sem eles, saem do bioma e da
 * altura. Sao desenhos daqui, com tamanho quase fixo na imagem: de perto ha mais arvores, e nao arvores gigantes.
 */
final class AzgaarRelief {
    private AzgaarRelief() {
    }

    /** Escurece e clareia a terra conforme a inclinacao. strength: 1 = relevo, menos que isso = so uma sugestao. */
    static void shade(BufferedImage img, AzgaarJson.Geometry g, Path2D[] polys, AffineTransform map, double strength) {
        int w = Math.max(2, img.getWidth() / 2), h = Math.max(2, img.getHeight() / 2);
        BufferedImage small = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D gr = small.createGraphics();
        gr.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        AffineTransform t = AffineTransform.getScaleInstance(w / (double) img.getWidth(), h / (double) img.getHeight());
        t.concatenate(map);
        gr.setTransform(t);
        double area = 0;
        int land = 0;
        for (int i = 0; i < polys.length; i++) {
            if (polys[i] == null || g.height()[i] < 20) continue;
            gr.setColor(new Color(Math.min(100, g.height()[i])));
            gr.fill(polys[i]);
            area += area(g, i);
            land++;
        }
        gr.dispose();
        if (land == 0) return;
        int[] raw = ((DataBufferInt) small.getRaster().getDataBuffer()).getData();
        float[] height = new float[w * h];
        for (int i = 0; i < height.length; i++) height[i] = Math.max(20, raw[i] & 0xff);
        double cellPx = Math.max(1, Math.sqrt(area / land) * t.getScaleX()); // lado medio de uma celula, em pixels daqui
        int radius = (int) Math.max(1, Math.min(Math.min(w, h) / 4.0, Math.round(cellPx * 0.45)));
        float[] tmp = new float[height.length];
        for (int pass = 0; pass < 3; pass++) {
            blurRows(height, tmp, w, h, radius);
            blurCols(tmp, height, w, h, radius);
        }
        // quanto a altura muda numa celula; subir indo pro sudeste = encosta virada pra luz
        for (int y = 0; y < h; y++) {
            int row = y * w, up = Math.max(0, y - 1) * w, down = Math.min(h - 1, y + 1) * w;
            for (int x = 0; x < w; x++) {
                float dx = height[row + Math.min(w - 1, x + 1)] - height[row + Math.max(0, x - 1)];
                tmp[row + x] = (float) ((dx + height[down + x] - height[up + x]) * 0.5 * cellPx * 0.055 * strength);
            }
        }
        int[] out = ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
        int W = img.getWidth(), H = img.getHeight();
        for (int y = 0; y < H; y++) {
            double fy = Math.max(0, Math.min(h - 1.001, (y + 0.5) * h / H - 0.5));
            int y0 = (int) fy;
            for (int x = 0; x < W; x++) {
                if ((raw[Math.min(h - 1, y * h / H) * w + Math.min(w - 1, x * w / W)] & 0xff) < 20) continue; // agua
                double fx = Math.max(0, Math.min(w - 1.001, (x + 0.5) * w / W - 0.5));
                int x0 = (int) fx, at = y0 * w + x0;
                double kx = fx - x0, ky = fy - y0; // media dos 4 pontos em volta: sombra sem quadradinhos
                double light = (tmp[at] * (1 - kx) + tmp[at + 1] * kx) * (1 - ky)
                        + (tmp[at + w] * (1 - kx) + tmp[at + w + 1] * kx) * ky;
                if (light > 0) out[y * W + x] = blend(out[y * W + x], 255, Math.min(0.38, light));
                else out[y * W + x] = blend(out[y * W + x], 25, Math.min(0.5, -light));
            }
        }
    }

    private static int blend(int rgb, int target, double k) {
        int r = (rgb >> 16) & 0xff, g = (rgb >> 8) & 0xff, b = rgb & 0xff;
        r += (int) Math.round((target - r) * k);
        g += (int) Math.round((target - g) * k);
        b += (int) Math.round((target - b) * k);
        return r << 16 | g << 8 | b;
    }

    private static double area(AzgaarJson.Geometry g, int cell) {
        int[] v = g.cellVertices()[cell];
        double sum = 0;
        for (int i = 0; i < v.length; i++) {
            int a = v[i], b = v[(i + 1) % v.length];
            if (a < 0 || b < 0 || a >= g.vertexX().length || b >= g.vertexX().length) continue;
            sum += g.vertexX()[a] * g.vertexY()[b] - g.vertexX()[b] * g.vertexY()[a];
        }
        return Math.abs(sum) / 2;
    }

    /** Media movel nas linhas (a borda repete o ultimo valor); o tempo nao depende do raio. */
    private static void blurRows(float[] in, float[] out, int w, int h, int r) {
        double k = 1.0 / (2 * r + 1);
        for (int y = 0; y < h; y++) {
            int row = y * w;
            double sum = 0;
            for (int x = -r; x <= r; x++) sum += in[row + Math.max(0, Math.min(w - 1, x))];
            for (int x = 0; x < w; x++) {
                out[row + x] = (float) (sum * k);
                sum += in[row + Math.min(w - 1, x + r + 1)] - in[row + Math.max(0, x - r)];
            }
        }
    }

    private static void blurCols(float[] in, float[] out, int w, int h, int r) {
        double k = 1.0 / (2 * r + 1);
        for (int x = 0; x < w; x++) {
            double sum = 0;
            for (int y = -r; y <= r; y++) sum += in[Math.max(0, Math.min(h - 1, y)) * w + x];
            for (int y = 0; y < h; y++) {
                out[y * w + x] = (float) (sum * k);
                sum += in[Math.min(h - 1, y + r + 1) * w + x] - in[Math.max(0, y - r) * w + x];
            }
        }
    }

    /** Um simbolo a desenhar: tipo, centro da base (pixels da imagem) e tamanho. */
    record Symbol(String type, double x, double y, double size) {
    }

    /** Os simbolos do recorte, de cima pra baixo (os da frente por cima), sem cobrir os pontos dos povoados. */
    static List<Symbol> symbols(AzgaarMap.World world, AzgaarJson.Geometry g, double rx, double ry, double rw, double rh,
                                int outW, int outH) {
        double s = outW / rw, sy = outH / rh;
        // recorte (nao e o mapa todo): simbolos um pouco maiores na imagem
        boolean region = rw < world.width() * 0.6;
        double base = Math.max(12, Math.min(30, Math.max(outW, outH) / (region ? 85.0 : 130.0)));
        List<Symbol> out = new ArrayList<>();
        double[] sizes = g.icons().stream().mapToDouble(AzgaarJson.Icon::size).sorted().toArray();
        // de perto os do arquivo ficariam gigantes (ou longe demais um do outro)
        boolean zoomed = sizes.length > 0 && sizes[sizes.length / 2] * s > base * 4;
        for (AzgaarJson.Icon ic : g.icons()) {
            double size = Math.max(base * 0.6, Math.min(base * 1.6, ic.size() * s * 0.5));
            // (x, y) e o canto: o gerador centraliza o simbolo no lugar
            double x = (ic.x() + ic.size() / 2 - rx) * s, y = (ic.y() + ic.size() / 2 - ry) * sy + size * 0.4;
            if (x < -base || y < 0 || x > outW + base || y > outH + base * 2) continue;
            out.add(new Symbol(ic.type(), x, y, size));
        }
        if (g.icons().isEmpty() || zoomed) {
            if (zoomed) out.clear(); // os do arquivo sao poucos demais pra essa distancia: preenche pelo bioma e altura
            fill(g, rx, ry, rw, rh, s, sy, base, out);
        }
        List<double[]> dots = new ArrayList<>();
        for (AzgaarMap.Burg b : world.burgs()) {
            double x = (b.x() - rx) * s, y = (b.y() - ry) * sy;
            if (x > -50 && y > -50 && x < outW + 50 && y < outH + 50) dots.add(new double[]{x, y});
        }
        out.removeIf(o -> {
            for (double[] d : dots) {
                if (Math.abs(d[0] - o.x) < o.size * 0.5 + 5 && d[1] > o.y - o.size - 5 && d[1] < o.y + 5) return true;
            }
            return false;
        });
        out.sort(Comparator.comparingDouble(Symbol::y));
        return out;
    }

    /** Espalha simbolos numa malha solta presa ao mapa (o mesmo lugar sempre ganha o mesmo simbolo). */
    private static void fill(AzgaarJson.Geometry g, double rx, double ry, double rw, double rh, double s, double sy,
                             double base, List<Symbol> out) {
        Nearest nearest = new Nearest(g, rx - 60 / s, ry - 60 / sy, rw + 120 / s, rh + 120 / sy);
        double stepX = base * 0.95 / s, stepY = base * 0.72 / sy;
        long firstCol = (long) Math.floor(rx / stepX) - 1, lastCol = (long) Math.ceil((rx + rw) / stepX) + 1;
        long firstRow = (long) Math.floor(ry / stepY) - 1, lastRow = (long) Math.ceil((ry + rh) / stepY) + 2;
        for (long row = firstRow; row <= lastRow; row++) {
            for (long col = firstCol; col <= lastCol; col++) {
                double x = (col + (row & 1) * 0.5 + (hash(col, row, 1) - 0.5) * 0.7) * stepX;
                double y = (row + (hash(col, row, 2) - 0.5) * 0.7) * stepY;
                if (x < rx - base / s || x > rx + rw + base / s || y < ry || y > ry + rh + 2 * base / sy) continue;
                int c = nearest.find(x, y);
                if (c < 0 || g.height()[c] < 20 || shoreDistance(g, c, x, y) < base * 0.5 / s) continue;
                int h = g.height()[c];
                double chance = hash(col, row, 3), pick = hash(col, row, 4), vary = 0.85 + hash(col, row, 5) * 0.3;
                if (h >= 70) {
                    if (chance < 0.45) out.add(new Symbol(cold(g, c) ? "mountSnow" : "mount", (x - rx) * s, (y - ry) * sy, base * 1.35 * vary));
                } else if (h >= 50) {
                    if (chance < 0.4) out.add(new Symbol("hill", (x - rx) * s, (y - ry) * sy, base * vary));
                } else {
                    String type = forBiome(biomeName(g, c), chance, pick);
                    if (type != null) out.add(new Symbol(type, (x - rx) * s, (y - ry) * sy, base * 0.8 * vary));
                }
            }
        }
    }

    /** Distancia ate a agua vizinha desta celula (a divisa fica no meio do caminho entre os dois centros). */
    private static double shoreDistance(AzgaarJson.Geometry g, int c, double x, double y) {
        double min = Double.MAX_VALUE;
        if (c >= g.cellNeighbors().length) return min;
        double cx = g.cellX()[c], cy = g.cellY()[c];
        for (int j : g.cellNeighbors()[c]) {
            if (j < 0 || j >= g.cells() || g.height()[j] >= 20) continue;
            double wx = g.cellX()[j], wy = g.cellY()[j], gap = Math.hypot(wx - cx, wy - cy);
            if (gap <= 0) continue;
            double near = (x - cx) * (x - cx) + (y - cy) * (y - cy), far = (x - wx) * (x - wx) + (y - wy) * (y - wy);
            min = Math.min(min, (far - near) / (2 * gap));
        }
        return min;
    }

    private static boolean cold(AzgaarJson.Geometry g, int c) {
        return g.climate() != null ? g.climate().temp()[c] <= -2 : g.height()[c] >= 85;
    }

    private static String biomeName(AzgaarJson.Geometry g, int c) {
        String[] names = g.climate() != null ? g.climate().biomeNames() : AzgaarClimate.DEFAULT_BIOMES;
        int b = g.biome()[c];
        return b >= 0 && b < names.length && names[b] != null ? names[b].toLowerCase(Locale.ROOT) : "";
    }

    /** Que simbolo o bioma tem (null = nenhum ali). Bioma criado pelo usuario vai pelo nome ("Dark forest"). */
    static String forBiome(String biome, double chance, double pick) {
        if (biome.contains("wetland") || biome.contains("swamp") || biome.contains("marsh")) return chance < 0.4 ? "swamp" : null;
        if (biome.contains("taiga")) return chance < 0.65 ? "conifer" : null;
        if (biome.contains("rainforest") && biome.contains("tropical")) {
            return chance < 0.75 ? pick < 0.5 ? "palm" : "deciduous" : null;
        }
        if (biome.contains("tropical")) return chance < 0.5 ? pick < 0.6 ? "acacia" : "palm" : null;
        if (biome.contains("forest")) return chance < 0.65 ? pick < 0.85 ? "deciduous" : "conifer" : null;
        if (biome.contains("savanna")) return chance < 0.22 ? pick < 0.6 ? "grass" : "acacia" : null;
        if (biome.contains("grass") || biome.contains("steppe")) return chance < 0.2 ? "grass" : null;
        if (biome.contains("cold desert")) return chance < 0.14 ? pick < 0.8 ? "dune" : "deadTree" : null;
        if (biome.contains("desert")) return chance < 0.2 ? pick < 0.6 ? "dune" : "cactus" : null;
        if (biome.contains("tundra")) return chance < 0.1 ? "grass" : null;
        return null;
    }

    /** Numero de 0 a 1, sempre o mesmo pros mesmos valores. */
    private static double hash(long a, long b, long salt) {
        long z = a * 0x9E3779B97F4A7C15L ^ b * 0xC2B2AE3D27D4EB4FL ^ salt * 0x165667B19E3779F9L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z ^= z >>> 31;
        return (z >>> 11) / (double) (1L << 53);
    }

    /** Acha a celula do centro mais perto (a que contem o ponto), olhando so as caixinhas em volta. */
    static final class Nearest {
        private final AzgaarJson.Geometry g;
        private final double x0, y0, size;
        private final int cols, rows;
        private final int[] start;
        private final int[] items;

        Nearest(AzgaarJson.Geometry g, double x, double y, double w, double h) {
            this.g = g;
            int n = g.cells(), inside = 0;
            double margin = Math.max(w, h) * 0.25;
            x0 = x - margin;
            y0 = y - margin;
            double fullW = w + 2 * margin, fullH = h + 2 * margin;
            boolean[] in = new boolean[n];
            for (int i = 0; i < n; i++) {
                in[i] = g.cellX()[i] >= x0 && g.cellY()[i] >= y0 && g.cellX()[i] < x0 + fullW && g.cellY()[i] < y0 + fullH;
                if (in[i]) inside++;
            }
            size = Math.max(1e-6, Math.sqrt(fullW * fullH / Math.max(1, inside / 2.0)));
            cols = (int) Math.ceil(fullW / size) + 1;
            rows = (int) Math.ceil(fullH / size) + 1;
            start = new int[cols * rows + 1];
            for (int i = 0; i < n; i++) if (in[i]) start[bucket(i) + 1]++;
            for (int i = 0; i < cols * rows; i++) start[i + 1] += start[i];
            items = new int[inside];
            int[] at = Arrays.copyOf(start, cols * rows);
            for (int i = 0; i < n; i++) if (in[i]) items[at[bucket(i)]++] = i;
        }

        private int bucket(int i) {
            return (int) ((g.cellY()[i] - y0) / size) * cols + (int) ((g.cellX()[i] - x0) / size);
        }

        int find(double x, double y) {
            int cx = Math.max(0, Math.min(cols - 1, (int) ((x - x0) / size)));
            int cy = Math.max(0, Math.min(rows - 1, (int) ((y - y0) / size)));
            int best = -1;
            double bestD = Double.MAX_VALUE;
            int max = Math.max(cols, rows);
            for (int ring = 0; ring <= max; ring++) {
                // ja achou e o proximo anel fica todo mais longe que ele: acabou
                if (best >= 0 && (ring - 1) * size > 0 && (ring - 1) * size * ((ring - 1) * size) > bestD) break;
                for (int by = cy - ring; by <= cy + ring; by++) {
                    if (by < 0 || by >= rows) continue;
                    boolean edgeRow = by == cy - ring || by == cy + ring;
                    for (int bx = cx - ring; bx <= cx + ring; bx += edgeRow || ring == 0 ? 1 : 2 * ring) {
                        if (bx < 0 || bx >= cols) continue;
                        int b = by * cols + bx;
                        for (int k = start[b]; k < start[b + 1]; k++) {
                            int i = items[k];
                            double dx = g.cellX()[i] - x, dy = g.cellY()[i] - y, d = dx * dx + dy * dy;
                            if (d < bestD) {
                                bestD = d;
                                best = i;
                            }
                        }
                    }
                }
            }
            return best;
        }
    }

    // ---------------------------------------------------------------- os desenhos

    private static final Color INK = new Color(0x3a, 0x30, 0x28);
    private static final BasicStroke THIN = new BasicStroke(0.05f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    private static final BasicStroke THICK = new BasicStroke(0.08f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);

    /** Desenha um simbolo: em volta de (0, 0) = centro da base, com lado 1 e o topo em y = -1. */
    static void draw(Graphics2D gr, Symbol sym) {
        AffineTransform old = gr.getTransform();
        gr.translate(sym.x, sym.y);
        gr.scale(sym.size, sym.size);
        gr.setStroke(THIN);
        switch (sym.type) {
            case "mount" -> mountain(gr, false);
            case "mountSnow" -> mountain(gr, true);
            case "vulcan", "volcano" -> {
                fillDraw(gr, new Color(0x7c, 0x6a, 0x5c), -0.5, 0, -0.14, -0.8, 0.14, -0.8, 0.5, 0);
                gr.setColor(new Color(0xd9, 0x54, 0x2c));
                gr.fill(poly(-0.14, -0.8, 0, -0.62, 0.14, -0.8));
            }
            case "hill" -> {
                Path2D.Double p = new Path2D.Double();
                p.moveTo(-0.5, 0);
                p.curveTo(-0.3, -0.55, 0.15, -0.6, 0.5, 0);
                gr.setColor(new Color(120, 105, 75, 110));
                gr.fill(p);
                gr.setColor(INK);
                gr.draw(p);
            }
            case "conifer", "coniferSnow" -> {
                Color green = sym.type.equals("conifer") ? new Color(0x35, 0x58, 0x35) : new Color(0xc9, 0xd8, 0xd6);
                trunk(gr, 0.2);
                fillDraw(gr, green, -0.28, -0.15, 0, -0.62, 0.28, -0.15);
                fillDraw(gr, green, -0.2, -0.48, 0, -0.98, 0.2, -0.48);
            }
            case "deciduous" -> {
                trunk(gr, 0.4);
                crown(gr, new Color(0x4c, 0x7d, 0x3c), -0.3, -0.92, 0.6, 0.6);
            }
            case "acacia" -> {
                trunk(gr, 0.55);
                crown(gr, new Color(0x87, 0x92, 0x44), -0.42, -0.8, 0.84, 0.32);
            }
            case "palm" -> {
                gr.setStroke(THICK);
                gr.setColor(new Color(0x7a, 0x5a, 0x38));
                gr.draw(curve(0, 0, 0.12, -0.35, 0.02, -0.7));
                gr.setColor(new Color(0x3f, 0x84, 0x40));
                for (double[] e : new double[][]{{-0.4, -0.5}, {-0.32, -0.85}, {0.12, -1}, {0.42, -0.82}, {0.42, -0.48}}) {
                    gr.draw(curve(0.02, -0.7, e[0] * 0.6, e[1] - 0.12, e[0], e[1]));
                }
            }
            case "cactus" -> {
                gr.setStroke(new BasicStroke(0.14f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                gr.setColor(new Color(0x55, 0x86, 0x4a));
                gr.draw(open(0, 0, 0, -0.75));
                gr.draw(open(0, -0.3, -0.25, -0.3, -0.25, -0.55));
                gr.draw(open(0, -0.2, 0.25, -0.2, 0.25, -0.45));
            }
            case "dune" -> {
                gr.setStroke(THICK);
                gr.setColor(new Color(150, 115, 60, 190));
                gr.draw(curve(-0.45, 0, -0.1, -0.45, 0.2, -0.1));
                gr.draw(curve(0, -0.18, 0.25, -0.4, 0.5, -0.05));
            }
            case "grass" -> {
                gr.setStroke(THICK);
                gr.setColor(new Color(85, 110, 55, 200));
                gr.draw(open(-0.06, 0, -0.25, -0.35));
                gr.draw(open(0, 0, 0, -0.48));
                gr.draw(open(0.06, 0, 0.25, -0.35));
            }
            case "swamp" -> {
                gr.setStroke(THICK);
                gr.setColor(new Color(40, 95, 70, 210));
                gr.draw(open(-0.12, -0.1, -0.2, -0.5));
                gr.draw(open(0, -0.1, 0, -0.62));
                gr.draw(open(0.12, -0.1, 0.2, -0.5));
                gr.setColor(new Color(60, 120, 150, 210));
                gr.draw(open(-0.45, 0, 0.45, 0));
            }
            case "deadTree" -> {
                gr.setStroke(THICK);
                gr.setColor(new Color(0x6b, 0x58, 0x45));
                gr.draw(open(0, 0, 0, -0.8));
                gr.draw(open(0, -0.35, -0.28, -0.65));
                gr.draw(open(0, -0.45, 0.25, -0.8));
            }
            default -> { } // simbolo que nao conhecemos: nao desenha
        }
        gr.setTransform(old);
    }

    private static void mountain(Graphics2D gr, boolean snow) {
        gr.setColor(new Color(0xb5, 0xa7, 0x93));
        gr.fill(poly(-0.55, 0, -0.05, -0.95, 0.08, -0.45, -0.02, 0));
        gr.setColor(new Color(0x74, 0x66, 0x59));
        gr.fill(poly(-0.05, -0.95, 0.5, 0, -0.02, 0, 0.08, -0.45));
        if (snow) {
            gr.setColor(new Color(0xf5, 0xf8, 0xfa));
            gr.fill(poly(-0.05, -0.95, 0.15, -0.6, 0.04, -0.66, -0.05, -0.52, -0.13, -0.64, -0.24, -0.58));
        }
        gr.setColor(INK);
        gr.draw(open(-0.55, 0, -0.05, -0.95, 0.5, 0));
    }

    private static void trunk(Graphics2D gr, double height) {
        gr.setStroke(THICK);
        gr.setColor(new Color(0x5e, 0x45, 0x2e));
        gr.draw(open(0, 0, 0, -height));
        gr.setStroke(THIN);
    }

    private static void crown(Graphics2D gr, Color c, double x, double y, double w, double h) {
        Ellipse2D.Double e = new Ellipse2D.Double(x, y, w, h);
        gr.setColor(c);
        gr.fill(e);
        gr.setColor(new Color(255, 255, 220, 50));
        gr.fill(new Ellipse2D.Double(x + w * 0.12, y + h * 0.1, w * 0.45, h * 0.45));
        gr.setColor(c.darker());
        gr.draw(e);
    }

    private static void fillDraw(Graphics2D gr, Color c, double... xy) {
        Path2D p = poly(xy);
        gr.setColor(c);
        gr.fill(p);
        gr.setColor(c.darker());
        gr.draw(p);
    }

    private static Path2D poly(double... xy) {
        Path2D p = open(xy);
        p.closePath();
        return p;
    }

    private static Path2D open(double... xy) {
        Path2D.Double p = new Path2D.Double();
        p.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) p.lineTo(xy[i], xy[i + 1]);
        return p;
    }

    private static Path2D curve(double x, double y, double cx, double cy, double ex, double ey) {
        Path2D.Double p = new Path2D.Double();
        p.moveTo(x, y);
        p.quadTo(cx, cy, ex, ey);
        return p;
    }
}
