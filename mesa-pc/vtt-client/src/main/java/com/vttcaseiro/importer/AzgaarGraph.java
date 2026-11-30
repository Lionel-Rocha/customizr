package com.vttcaseiro.importer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Arrays;

/**
 * Refaz as celulas do mapa a partir do .map, que guarda so os pontos da grade e os numeros de cada celula (o gerador
 * refaz o resto ao abrir). Primeiro a grade inteira; depois as celulas do mapa: sem o mar fundo e com pontos a mais
 * na costa, na mesma regra e ordem do gerador. Se a quantidade nao bater com a do arquivo (versao com outra regra),
 * devolve null e o mapa segue sem desenho proprio, como antes.
 */
final class AzgaarGraph {
    final Voronoi voronoi;
    final double[] x;
    final double[] y;
    final int[] height;
    /** Celula da grade de onde cada celula veio (pra temperatura e chuva). */
    final int[] grid;

    private AzgaarGraph(Voronoi voronoi, double[] x, double[] y, int[] height, int[] grid) {
        this.voronoi = voronoi;
        this.x = x;
        this.y = y;
        this.height = height;
        this.grid = grid;
    }

    int cells() {
        return height.length;
    }

    /**
     * @param general  secao 6: spacing, points, boundary, features
     * @param h        altura de cada celula da grade
     * @param f        corpo (mar, ilha, lago) de cada celula da grade
     * @param t        distancia da costa (1 = terra na beira, -1 = agua na beira...)
     * @param expected quantas celulas o arquivo diz que o mapa tem
     */
    static AzgaarGraph rebuild(JsonObject general, int[] h, int[] f, int[] t, int expected) {
        double[][] points = points(Json.arr(general, "points"));
        double[][] frame = points(Json.arr(general, "boundary"));
        Double spacing = Json.num(general, "spacing");
        int n = points == null ? 0 : points[0].length;
        if (n == 0 || frame == null || spacing == null || h.length != n || f.length != n || t.length != n || expected <= 0) {
            return null;
        }
        Voronoi grid = new Voronoi(concat(points[0], frame[0]), concat(points[1], frame[1]), n);
        JsonArray features = Json.arr(general, "features");
        boolean[] lake = new boolean[features.size()];
        for (int i = 0; i < lake.length; i++) {
            JsonElement el = features.get(i);
            lake[i] = el.isJsonObject() && "lake".equals(Json.str(el.getAsJsonObject(), "type"));
        }
        double[] px = points[0], py = points[1];
        double spacing2 = spacing * spacing;
        int cap = Math.max(16, expected + 16), count = 0;
        double[] nx = new double[cap], ny = new double[cap];
        int[] ng = new int[cap];
        for (int i = 0; i < n; i++) {
            int type = t[i];
            if (h[i] < 20 && type != -1 && type != -2) continue; // mar fundo nao entra
            boolean inLake = f[i] >= 0 && f[i] < lake.length && lake[f[i]];
            if (type == -2 && (i % 4 == 0 || inLake)) continue;
            int extra = 1 + (type == 1 || type == -1 ? grid.neighbors[i].length : 0);
            if (count + extra > nx.length) {
                int bigger = nx.length * 2 + extra;
                nx = Arrays.copyOf(nx, bigger);
                ny = Arrays.copyOf(ny, bigger);
                ng = Arrays.copyOf(ng, bigger);
            }
            nx[count] = px[i];
            ny[count] = py[i];
            ng[count++] = i;
            // na beira da agua, um ponto a mais no meio do caminho ate cada vizinho igual: a costa fica mais detalhada
            if ((type == 1 || type == -1) && !grid.border[i]) {
                for (int e : grid.neighbors[i]) {
                    if (i > e || t[e] != type) continue;
                    double dx = px[i] - px[e], dy = py[i] - py[e];
                    if (dx * dx + dy * dy < spacing2) continue;
                    nx[count] = Math.round((px[i] + px[e]) / 2 * 10) / 10.0;
                    ny[count] = Math.round((py[i] + py[e]) / 2 * 10) / 10.0;
                    ng[count++] = i;
                }
            }
        }
        if (count != expected) return null;
        double[] x = Arrays.copyOf(nx, count), y = Arrays.copyOf(ny, count);
        int[] height = new int[count];
        for (int i = 0; i < count; i++) height[i] = h[ng[i]];
        Voronoi pack = new Voronoi(concat(x, frame[0]), concat(y, frame[1]), count);
        return new AzgaarGraph(pack, x, y, height, Arrays.copyOf(ng, count));
    }

    /** Lista [[x, y], ...] em dois vetores; null se tiver algo que nao seja numero. */
    private static double[][] points(JsonArray arr) {
        double[] x = new double[arr.size()], y = new double[arr.size()];
        for (int i = 0; i < x.length; i++) {
            if (!arr.get(i).isJsonArray()) return null;
            JsonArray p = arr.get(i).getAsJsonArray();
            if (p.size() < 2 || !AzgaarJson.isNum(p.get(0)) || !AzgaarJson.isNum(p.get(1))) return null;
            x[i] = p.get(0).getAsDouble();
            y[i] = p.get(1).getAsDouble();
        }
        return new double[][]{x, y};
    }

    private static double[] concat(double[] a, double[] b) {
        double[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    /** Linha "1,2,3" do .map. Campo vazio ou estragado vira 0. */
    static int[] numbers(String line) {
        if (line == null || line.isEmpty()) return new int[0];
        String[] parts = line.split(",", -1);
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                out[i] = (int) Math.round(Double.parseDouble(parts[i].trim()));
            } catch (NumberFormatException ex) {
                out[i] = 0;
            }
        }
        return out;
    }
}
