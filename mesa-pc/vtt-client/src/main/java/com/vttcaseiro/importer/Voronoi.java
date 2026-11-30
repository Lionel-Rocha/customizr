package com.vttcaseiro.importer;

import java.util.Arrays;

/**
 * Celulas de Voronoi de um monte de pontos (pela triangulacao de Delaunay, ponto a ponto). Os primeiros "n" pontos
 * viram celulas; os outros sao so a moldura em volta, que fecha as celulas da borda. cells[i] = vertices da celula em
 * ordem, neighbors[i] = celulas vizinhas (so entre as n), border[i] = encosta na moldura.
 */
final class Voronoi {
    final int[][] cells;
    final int[][] neighbors;
    final boolean[] border;
    final double[] vertexX;
    final double[] vertexY;

    // triangulo t: cantos tri[3t..3t+2] em ordem; adj[3t+k] = triangulo do outro lado do lado oposto ao canto k (-1 = nenhum)
    private int[] tri;
    private int[] adj;
    private int triCount;
    private final double[] px;
    private final double[] py;

    /** xs/ys: os n pontos das celulas e depois os da moldura. */
    Voronoi(double[] xs, double[] ys, int n) {
        int total = xs.length;
        px = Arrays.copyOf(xs, total + 3);
        py = Arrays.copyOf(ys, total + 3);
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (int i = 0; i < total; i++) {
            if (!Double.isFinite(xs[i]) || !Double.isFinite(ys[i])) throw new IllegalArgumentException("ponto invalido");
            minX = Math.min(minX, xs[i]);
            maxX = Math.max(maxX, xs[i]);
            minY = Math.min(minY, ys[i]);
            maxY = Math.max(maxY, ys[i]);
        }
        double span = Math.max(1, Math.max(maxX - minX, maxY - minY)) * 30;
        double mx = (minX + maxX) / 2, my = (minY + maxY) / 2;
        px[total] = mx - span;
        py[total] = my - span;
        px[total + 1] = mx + span;
        py[total + 1] = my - span;
        px[total + 2] = mx;
        py[total + 2] = my + span;
        tri = new int[6 * total + 64];
        adj = new int[6 * total + 64];
        tri[0] = total;
        tri[1] = total + 1;
        tri[2] = total + 2;
        Arrays.fill(adj, 0, 3, -1);
        triCount = 1;
        insertAll(total);

        // circuncentros = vertices das celulas
        vertexX = new double[triCount];
        vertexY = new double[triCount];
        int[] anyTri = new int[total + 3];
        Arrays.fill(anyTri, -1);
        for (int t = 0; t < triCount; t++) {
            circumcenter(t);
            for (int k = 0; k < 3; k++) anyTri[tri[3 * t + k]] = t;
        }
        cells = new int[n][];
        neighbors = new int[n][];
        border = new boolean[n];
        int[] vs = new int[64];
        int[] cs = new int[64];
        for (int i = 0; i < n; i++) {
            int start = anyTri[i];
            int nv = 0, nc = 0;
            int t = start;
            while (t >= 0) { // gira em volta do ponto
                int k = corner(t, i);
                if (nv == vs.length) {
                    vs = Arrays.copyOf(vs, nv * 2);
                    cs = Arrays.copyOf(cs, nv * 2);
                }
                vs[nv++] = t;
                int next = tri[3 * t + (k + 2) % 3];
                if (next < n) cs[nc++] = next;
                else border[i] = true;
                t = adj[3 * t + (k + 1) % 3];
                if (t == start) break;
            }
            cells[i] = Arrays.copyOf(vs, nv);
            neighbors[i] = Arrays.copyOf(cs, nc);
        }
        tri = null;
        adj = null;
    }

    private int corner(int t, int p) {
        return tri[3 * t] == p ? 0 : tri[3 * t + 1] == p ? 1 : 2;
    }

    /** Positivo se a, b, p giram no sentido dos triangulos guardados. */
    private double side(int a, int b, int p) {
        return (px[b] - px[a]) * (py[p] - py[a]) - (py[b] - py[a]) * (px[p] - px[a]);
    }

    private boolean inCircle(int t, int p) {
        double x = px[p], y = py[p];
        double ax = px[tri[3 * t]] - x, ay = py[tri[3 * t]] - y;
        double bx = px[tri[3 * t + 1]] - x, by = py[tri[3 * t + 1]] - y;
        double cx = px[tri[3 * t + 2]] - x, cy = py[tri[3 * t + 2]] - y;
        double a2 = ax * ax + ay * ay, b2 = bx * bx + by * by, c2 = cx * cx + cy * cy;
        return ax * (by * c2 - b2 * cy) - ay * (bx * c2 - b2 * cx) + a2 * (bx * cy - by * cx) > 0;
    }

    private void insertAll(int total) {
        boolean[] bad = new boolean[2 * total + 16];
        int[] cavity = new int[256];
        int[] edgeA = new int[256], edgeB = new int[256], edgeOut = new int[256];
        int[] triFrom = new int[total + 3]; // canto inicial -> triangulo novo
        int last = 0;
        for (int p = 0; p < total; p++) {
            int t = locate(last, p);
            // ponto repetido: nao entra (fica sem celula)
            boolean repeated = false;
            for (int k = 0; k < 3; k++) {
                int q = tri[3 * t + k];
                if (px[q] == px[p] && py[q] == py[p]) repeated = true;
            }
            if (repeated) continue;
            // buraco: todos os triangulos (ligados) cujo circulo contem o ponto
            int nCav = 0, nEdge = 0;
            cavity[nCav++] = t;
            bad[t] = true;
            for (int i = 0; i < nCav; i++) {
                int c = cavity[i];
                for (int k = 0; k < 3; k++) {
                    int o = adj[3 * c + k];
                    if (o >= 0 && bad[o]) continue;
                    if (o >= 0 && inCircle(o, p)) {
                        if (nCav == cavity.length) cavity = Arrays.copyOf(cavity, nCav * 2);
                        bad[o] = true;
                        cavity[nCav++] = o;
                        continue;
                    }
                    if (nEdge == edgeA.length) {
                        edgeA = Arrays.copyOf(edgeA, nEdge * 2);
                        edgeB = Arrays.copyOf(edgeB, nEdge * 2);
                        edgeOut = Arrays.copyOf(edgeOut, nEdge * 2);
                    }
                    edgeA[nEdge] = tri[3 * c + (k + 1) % 3];
                    edgeB[nEdge] = tri[3 * c + (k + 2) % 3];
                    edgeOut[nEdge++] = o;
                }
            }
            // um triangulo da borda pode ter entrado no buraco depois: a borda de verdade sao os lados com fora "bom"
            int m = 0;
            for (int i = 0; i < nEdge; i++) {
                if (edgeOut[i] >= 0 && bad[edgeOut[i]]) continue;
                edgeA[m] = edgeA[i];
                edgeB[m] = edgeB[i];
                edgeOut[m++] = edgeOut[i];
            }
            nEdge = m;
            // novos triangulos (a, b, p): reaproveita os lugares do buraco e cria os que faltam
            for (int i = 0; i < nEdge; i++) {
                int nt = i < nCav ? cavity[i] : triCount++;
                if (3 * nt + 3 > tri.length) {
                    tri = Arrays.copyOf(tri, tri.length * 2);
                    adj = Arrays.copyOf(adj, adj.length * 2);
                }
                if (nt >= bad.length) bad = Arrays.copyOf(bad, bad.length * 2);
                bad[nt] = false;
                tri[3 * nt] = edgeA[i];
                tri[3 * nt + 1] = edgeB[i];
                tri[3 * nt + 2] = p;
                adj[3 * nt + 2] = edgeOut[i];
                triFrom[edgeA[i]] = nt;
            }
            for (int i = 0; i < nEdge; i++) {
                int nt = triFrom[edgeA[i]];
                int after = triFrom[edgeB[i]]; // o vizinho que comeca em b
                adj[3 * nt] = after;           // lado b-p (oposto ao canto a)
                adj[3 * after + 1] = nt;       // lado p-b do vizinho (oposto ao canto seguinte dele)
                int out = edgeOut[i];
                if (out >= 0) {
                    for (int k = 0; k < 3; k++) {
                        int a = tri[3 * out + (k + 1) % 3], b = tri[3 * out + (k + 2) % 3];
                        if (a == edgeB[i] && b == edgeA[i]) adj[3 * out + k] = nt;
                    }
                }
                last = nt;
            }
        }
    }

    /** Anda de triangulo em triangulo ate o que contem o ponto. */
    private int locate(int from, int p) {
        int t = from;
        for (int steps = 0; steps < triCount + 16; steps++) {
            int go = -1;
            for (int j = 0; j < 3; j++) {
                int k = (j + steps) % 3; // muda a ordem pra nao ficar rodando em circulo
                if (side(tri[3 * t + (k + 1) % 3], tri[3 * t + (k + 2) % 3], p) < 0) {
                    go = adj[3 * t + k];
                    if (go >= 0) break;
                }
            }
            if (go < 0) return t;
            t = go;
        }
        return t;
    }

    private void circumcenter(int t) {
        int a = tri[3 * t], b = tri[3 * t + 1], c = tri[3 * t + 2];
        double ax = px[a], ay = py[a], bx = px[b] - ax, by = py[b] - ay, cx = px[c] - ax, cy = py[c] - ay;
        double d = 2 * (bx * cy - by * cx);
        if (d == 0) {
            vertexX[t] = ax + (bx + cx) / 3;
            vertexY[t] = ay + (by + cy) / 3;
            return;
        }
        double b2 = bx * bx + by * by, c2 = cx * cx + cy * cy;
        vertexX[t] = ax + (cy * b2 - by * c2) / d;
        vertexY[t] = ay + (bx * c2 - cx * b2) / d;
    }
}
