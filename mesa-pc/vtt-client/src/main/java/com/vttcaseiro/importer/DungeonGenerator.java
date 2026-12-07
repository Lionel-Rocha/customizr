package com.vttcaseiro.importer;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.Set;

/**
 * Gerador de masmorra proprio (no estilo do donjon), com o conteudo pensado pras regras de 2024 (5.5e): salas e
 * corredores numa grade de 5 pes, portas (comuns, trancadas, secretas, grades), entrada e escada pra baixo, e em cada
 * sala o que tem nela: encontro montado com o orcamento de XP do DMG 2024 (Low / Moderate / High por personagem) e os
 * monstros DA MESA, armadilhas com CD e dano pelo nivel, e tesouro.
 * <p>
 * A saida e um JSON no mesmo formato do One Page Dungeon (rects, doors, notes...), entao o resto (desenho, paredes e
 * portas da visao, pins ocultos com as notas, Diario) e o mesmo caminho do {@link WatabouDungeon}. Mesma semente e
 * mesmas opcoes = mesma masmorra.
 */
public final class DungeonGenerator {

    /** Opcoes do gerador. Dificuldade: "Low", "Moderate" ou "High" (nomes do DMG 2024). */
    public record Options(long seed, int width, int height, int roomTarget, int minRoom, int maxRoom,
                          int partyLevel, int partySize, String difficulty, boolean traps, String creatureType,
                          String title) {
    }

    /** Monstro disponivel na mesa (nome, CR e tipo de criatura). */
    public record Monster(String name, double cr, String type) {
    }

    /** Masmorra gerada: o JSON (formato One Page Dungeon) e quantas salas saiu. */
    public record Generated(String json, int rooms, int encounters, int traps) {
    }

    private record Room(int x, int y, int w, int h) {
        double cx() { return x + w / 2.0; }
        double cy() { return y + h / 2.0; }
    }

    private record Door(int x, int y, int dx, int dy, int type) {
    }

    // tipos de porta do formato do One Page Dungeon
    private static final int DOOR = 1, OPENING = 2, STAIRS_DOWN = 3, BARS = 4, DOUBLE = 5, SECRET = 6, STAIRS_UP = 8;

    private static final int ROCK = 0, CORRIDOR = -1;

    private DungeonGenerator() {
    }

    // ------------------------------------------------------------------ regras 2024

    /** Orcamento de XP por personagem (DMG 2024), por nivel 1-20: Low, Moderate, High. */
    private static final int[][] XP_BUDGET = {
            {50, 75, 100}, {100, 150, 200}, {150, 225, 400}, {250, 375, 500}, {500, 750, 1100},
            {600, 1000, 1400}, {750, 1300, 1700}, {1000, 1700, 2100}, {1300, 2000, 2600}, {1600, 2300, 3100},
            {1900, 2900, 4100}, {2200, 3700, 4700}, {2600, 4200, 5400}, {2900, 4900, 6200}, {3300, 5400, 7800},
            {3800, 6100, 9800}, {4500, 7200, 11700}, {5000, 8700, 14200}, {5500, 10700, 17200}, {6400, 13200, 22000}};

    /** XP por CR. */
    public static int xpFor(double cr) {
        if (cr <= 0) return 10;
        if (cr <= 0.125) return 25;
        if (cr <= 0.25) return 50;
        if (cr <= 0.5) return 100;
        int[] byCr = {200, 450, 700, 1100, 1800, 2300, 2900, 3900, 5000, 5900, 7200, 8400, 10000, 11500, 13000, 15000,
                18000, 20000, 22000, 25000, 33000, 41000, 50000, 62000, 75000, 90000, 105000, 120000, 135000, 155000};
        int i = (int) Math.round(cr) - 1;
        return byCr[Math.max(0, Math.min(byCr.length - 1, i))];
    }

    /** Orcamento do grupo inteiro pra um encontro. */
    public static int budget(int level, int partySize, String difficulty) {
        int lv = Math.max(1, Math.min(20, level));
        return XP_BUDGET[lv - 1][difficultyIndex(difficulty)] * Math.max(1, partySize);
    }

    private static int difficultyIndex(String d) {
        if (d == null) return 1;
        return switch (d.toLowerCase(Locale.ROOT)) {
            case "low" -> 0;
            case "high" -> 2;
            default -> 1;
        };
    }

    private static final String[] DIFFICULTIES = {"Low", "Moderate", "High"};

    public static String formatCr(double cr) {
        if (cr > 0 && cr < 1) {
            if (Math.abs(cr - 0.125) < 1e-6) return "1/8";
            if (Math.abs(cr - 0.25) < 1e-6) return "1/4";
            if (Math.abs(cr - 0.5) < 1e-6) return "1/2";
        }
        return cr == Math.floor(cr) ? String.valueOf((int) cr) : String.valueOf(cr);
    }

    // ------------------------------------------------------------------ geracao

    public static Generated generate(Options o, List<Monster> monsters) {
        Random rnd = new Random(o.seed());
        int W = Math.max(16, Math.min(120, o.width())), H = Math.max(16, Math.min(120, o.height()));
        int minR = Math.max(2, Math.min(o.minRoom(), o.maxRoom())), maxR = Math.max(minR, o.maxRoom());
        int[][] grid = new int[W][H];
        List<Room> rooms = placeRooms(rnd, W, H, Math.max(2, o.roomTarget()), minR, maxR, grid);

        // ligacoes: arvore (todas as salas alcancaveis) + algumas voltas, pra nao ser tudo beco sem saida
        List<int[]> links = new ArrayList<>(minimumTree(rooms));
        for (int i = 0; i < rooms.size(); i++) {
            if (rnd.nextDouble() < 0.22) {
                int j = nearestOther(rooms, i, links);
                if (j >= 0) links.add(new int[]{i, j});
            }
        }
        Set<Long> doorCells = new HashSet<>();
        List<Door> doors = new ArrayList<>();
        int[] adjacency = new int[rooms.size()]; // grau de cada sala (pra escolher a sala mais funda)
        List<List<Integer>> graph = new ArrayList<>();
        for (int i = 0; i < rooms.size(); i++) graph.add(new ArrayList<>());
        for (int[] l : links) {
            if (connect(rnd, grid, W, H, rooms, l[0], l[1], doorCells, doors)) {
                graph.get(l[0]).add(l[1]);
                graph.get(l[1]).add(l[0]);
                adjacency[l[0]]++;
                adjacency[l[1]]++;
            }
        }

        // sala (ou grupo) que ficou sem caminho: tenta ligar a qualquer sala do resto; sem jeito, sai da masmorra
        boolean[] removed = new boolean[rooms.size()];
        while (true) {
            int[] comp = components(graph);
            int main = comp[0];
            int lost = -1;
            for (int i = 0; i < rooms.size(); i++) if (!removed[i] && comp[i] != main) { lost = comp[i]; break; }
            if (lost < 0) break;
            boolean linked = false;
            for (int i = 0; i < rooms.size() && !linked; i++) {
                if (removed[i] || comp[i] != lost) continue;
                Integer[] near = new Integer[rooms.size()];
                for (int k = 0; k < near.length; k++) near[k] = k;
                final int fi = i;
                Arrays.sort(near, (p, q) -> Double.compare(dist2(rooms.get(fi), rooms.get(p)), dist2(rooms.get(fi), rooms.get(q))));
                for (int j : near) {
                    if (removed[j] || comp[j] != main) continue;
                    if (connect(rnd, grid, W, H, rooms, i, j, doorCells, doors)) {
                        graph.get(i).add(j);
                        graph.get(j).add(i);
                        linked = true;
                        break;
                    }
                }
            }
            if (!linked) {
                for (int i = 0; i < rooms.size(); i++) {
                    if (comp[i] != lost) continue;
                    removed[i] = true;
                    Room r = rooms.get(i);
                    for (int cx = r.x(); cx < r.x() + r.w(); cx++) for (int cy = r.y(); cy < r.y() + r.h(); cy++) grid[cx][cy] = ROCK;
                    graph.get(i).clear();
                }
                // corredores e portas que so serviam ao grupo tirado: some o que nao encosta mais em nada ligado
                pruneOrphans(grid, W, H, doorCells, doors, rooms, removed, graph);
            }
        }

        // entrada (escada pra cima) na sala mais perto da borda de baixo; escada pra baixo na sala mais longe dela
        int entry = 0;
        while (removed[entry]) entry++;
        for (int i = entry + 1; i < rooms.size(); i++) {
            if (removed[i]) continue;
            if (rooms.get(i).y() + rooms.get(i).h() > rooms.get(entry).y() + rooms.get(entry).h()) entry = i;
        }
        addStairs(rnd, grid, W, H, rooms, entry, STAIRS_UP, doorCells, doors);
        int[] dist = distances(graph, entry);
        int deepest = entry;
        for (int i = 0; i < rooms.size(); i++) if (!removed[i] && dist[i] > dist[deepest]) deepest = i;
        boolean stairsDown = deepest != entry && addStairs(rnd, grid, W, H, rooms, deepest, STAIRS_DOWN, doorCells, doors);

        // ---- JSON no formato do One Page Dungeon
        JsonObject out = new JsonObject();
        String title = o.title() == null || o.title().isBlank() ? randomTitle(rnd) : o.title().strip();
        out.addProperty("title", title);
        JsonArray rects = new JsonArray();
        for (int i = 0; i < rooms.size(); i++) {
            if (!removed[i]) rects.add(rect(rooms.get(i).x(), rooms.get(i).y(), rooms.get(i).w(), rooms.get(i).h()));
        }
        for (int x = 0; x < W; x++) {
            for (int y = 0; y < H; y++) {
                if (grid[x][y] == CORRIDOR && !doorCells.contains(key(x, y))) rects.add(rect(x, y, 1, 1));
            }
        }
        out.add("rects", rects);
        JsonArray doorArr = new JsonArray();
        for (Door d : doors) {
            JsonObject j = new JsonObject();
            j.addProperty("x", d.x());
            j.addProperty("y", d.y());
            JsonObject dir = new JsonObject();
            dir.addProperty("x", d.dx());
            dir.addProperty("y", d.dy());
            j.add("dir", dir);
            j.addProperty("type", d.type());
            doorArr.add(j);
        }
        out.add("doors", doorArr);

        JsonArray columns = new JsonArray();
        JsonArray water = new JsonArray();
        for (int ri = 0; ri < rooms.size(); ri++) {
            if (removed[ri]) continue;
            Room r = rooms.get(ri);
            if (r.w() >= 6 && r.h() >= 6 && rnd.nextDouble() < 0.35) {
                for (int cx = r.x() + 2; cx <= r.x() + r.w() - 2; cx += 2) {
                    columns.add(point(cx, r.y() + 2));
                    columns.add(point(cx, r.y() + r.h() - 2));
                }
            } else if (rnd.nextDouble() < 0.12) {
                int px = r.x() + rnd.nextInt(r.w()), py = r.y() + rnd.nextInt(r.h());
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        int wx = px + dx, wy = py + dy;
                        if (wx >= r.x() && wx < r.x() + r.w() && wy >= r.y() && wy < r.y() + r.h() && rnd.nextDouble() < 0.7) {
                            water.add(point(wx, wy));
                        }
                    }
                }
            }
        }
        out.add("columns", columns);
        out.add("water", water);

        // ---- conteudo das salas (numeradas a partir da entrada, na ordem de distancia)
        List<Integer> kept = new ArrayList<>();
        for (int i = 0; i < rooms.size(); i++) if (!removed[i]) kept.add(i);
        Integer[] order = kept.toArray(new Integer[0]);
        int[] d2 = dist;
        Arrays.sort(order, (a, b) -> d2[a] != d2[b] ? Integer.compare(d2[a], d2[b])
                : Double.compare(rooms.get(a).cy() * 1000 + rooms.get(a).cx(), rooms.get(b).cy() * 1000 + rooms.get(b).cx()));
        List<Monster> pool = filterType(monsters, o.creatureType());
        JsonArray notes = new JsonArray();
        int encounters = 0, traps = 0;
        for (int n = 0; n < order.length; n++) {
            int i = order[n];
            Room r = rooms.get(i);
            StringBuilder t = new StringBuilder();
            t.append(describeRoom(rnd, r));
            if (i == entry) t.append(" Entrada: uma escada sobe pra superfície.");
            if (stairsDown && i == deepest) t.append(" Uma escada desce pra um nível mais fundo.");
            int roll = rnd.nextInt(100);
            if (i == entry) roll = Math.min(roll, 34) ; // a entrada nao comeca com luta
            if (i == deepest) roll = 70; // a sala mais funda tem o chefe e o tesouro dele
            if (roll >= 40 && roll < 80) {
                t.append("\n").append(encounter(rnd, o, pool, i == deepest));
                encounters++;
                if (roll >= 70) t.append("\n").append(treasure(rnd, o.partyLevel(), true));
            } else if (roll >= 80 && roll < 90 && o.traps()) {
                t.append("\n").append(trap(rnd, o.partyLevel()));
                traps++;
            } else if (roll >= 90) {
                t.append("\n").append(treasure(rnd, o.partyLevel(), rnd.nextBoolean()));
                if (o.traps() && rnd.nextDouble() < 0.4) {
                    t.append("\nO tesouro está protegido: ").append(trap(rnd, o.partyLevel()));
                    traps++;
                }
            }
            JsonObject note = new JsonObject();
            note.addProperty("ref", String.valueOf(n + 1));
            note.addProperty("text", t.toString());
            note.add("pos", point(r.cx(), r.cy()));
            notes.add(note);
        }
        out.add("notes", notes);
        out.addProperty("story", title + ". Masmorra pra " + o.partySize() + (o.partySize() == 1 ? " personagem" : " personagens") + " de nível " + o.partyLevel()
                + ", encontros " + DIFFICULTIES[difficultyIndex(o.difficulty())] + " (orçamento de "
                + budget(o.partyLevel(), o.partySize(), o.difficulty()) + " XP por encontro, DMG 2024). "
                + order.length + " salas. Semente " + o.seed() + " (a mesma semente gera a mesma masmorra).");
        return new Generated(out.toString(), order.length, encounters, traps);
    }

    private static List<Room> placeRooms(Random rnd, int W, int H, int target, int minR, int maxR, int[][] grid) {
        List<Room> rooms = new ArrayList<>();
        for (int attempt = 0; attempt < target * 60 && rooms.size() < target; attempt++) {
            int w = minR + rnd.nextInt(maxR - minR + 1), h = minR + rnd.nextInt(maxR - minR + 1);
            if (w + 4 > W || h + 4 > H) continue;
            int x = 2 + rnd.nextInt(W - w - 3), y = 2 + rnd.nextInt(H - h - 3);
            boolean free = true;
            for (Room o : rooms) {
                // pelo menos 3 casas entre salas: o corredor passa no meio sem encostar em nenhuma
                if (x < o.x() + o.w() + 3 && o.x() < x + w + 3 && y < o.y() + o.h() + 3 && o.y() < y + h + 3) {
                    free = false;
                    break;
                }
            }
            if (!free) continue;
            Room r = new Room(x, y, w, h);
            rooms.add(r);
            for (int cx = x; cx < x + w; cx++) for (int cy = y; cy < y + h; cy++) grid[cx][cy] = rooms.size();
        }
        if (rooms.isEmpty()) { // mapa pequeno demais pras salas pedidas: uma sala no meio
            Room r = new Room(W / 2 - 2, H / 2 - 2, 4, 4);
            rooms.add(r);
            for (int cx = r.x(); cx < r.x() + r.w(); cx++) for (int cy = r.y(); cy < r.y() + r.h(); cy++) grid[cx][cy] = 1;
        }
        return rooms;
    }

    private static List<int[]> minimumTree(List<Room> rooms) {
        List<int[]> edges = new ArrayList<>();
        int n = rooms.size();
        boolean[] in = new boolean[n];
        double[] best = new double[n];
        int[] from = new int[n];
        Arrays.fill(best, Double.MAX_VALUE);
        best[0] = 0;
        for (int k = 0; k < n; k++) {
            int u = -1;
            for (int i = 0; i < n; i++) if (!in[i] && (u < 0 || best[i] < best[u])) u = i;
            in[u] = true;
            if (k > 0) edges.add(new int[]{from[u], u});
            for (int v = 0; v < n; v++) {
                if (in[v]) continue;
                double d = Math.hypot(rooms.get(u).cx() - rooms.get(v).cx(), rooms.get(u).cy() - rooms.get(v).cy());
                if (d < best[v]) {
                    best[v] = d;
                    from[v] = u;
                }
            }
        }
        return edges;
    }

    private static int nearestOther(List<Room> rooms, int i, List<int[]> links) {
        int best = -1;
        double bd = Double.MAX_VALUE;
        for (int j = 0; j < rooms.size(); j++) {
            if (j == i) continue;
            boolean linked = false;
            for (int[] l : links) if (l[0] == i && l[1] == j || l[0] == j && l[1] == i) linked = true;
            if (linked) continue;
            double d = Math.hypot(rooms.get(i).cx() - rooms.get(j).cx(), rooms.get(i).cy() - rooms.get(j).cy());
            if (d < bd) {
                bd = d;
                best = j;
            }
        }
        return best;
    }

    /** A melhor saida (ou null). */
    private static int[] exitToward(Random rnd, int[][] grid, int W, int H, Room r, double tx, double ty,
                                    int self, Set<Long> doorCells) {
        List<int[]> c = exits(rnd, grid, W, H, r, tx, ty, self, doorCells, 1);
        return c.isEmpty() ? null : c.get(0);
    }

    /** Casas livres encostadas nas paredes da sala (ate perSide por lado), o lado que olha pro alvo primeiro, com a
     * direcao da porta (apontando pra dentro da sala). */
    private static List<int[]> exits(Random rnd, int[][] grid, int W, int H, Room r, double tx, double ty,
                                     int self, Set<Long> doorCells, int perSide) {
        List<int[]> sides = new ArrayList<>();
        double dx = tx - r.cx(), dy = ty - r.cy();
        // lados em ordem de preferencia: o que mais aponta pro alvo primeiro
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        Arrays.sort(dirs, (a, b) -> Double.compare(-(b[0] * dx + b[1] * dy), -(a[0] * dx + a[1] * dy)));
        for (int[] d : dirs) {
            List<int[]> cells = new ArrayList<>();
            if (d[0] != 0) {
                int x = d[0] > 0 ? r.x() + r.w() : r.x() - 1;
                for (int y = r.y(); y < r.y() + r.h(); y++) cells.add(new int[]{x, y, -d[0], 0});
            } else {
                int y = d[1] > 0 ? r.y() + r.h() : r.y() - 1;
                for (int x = r.x(); x < r.x() + r.w(); x++) cells.add(new int[]{x, y, 0, -d[1]});
            }
            // a casa da parede mais alinhada com o alvo, com um pouco de sorte
            cells.sort((a, b) -> Double.compare(Math.abs(a[0] - tx) + Math.abs(a[1] - ty),
                    Math.abs(b[0] - tx) + Math.abs(b[1] - ty)));
            if (cells.size() > 2 && rnd.nextBoolean()) java.util.Collections.swap(cells, 0, 1);
            int taken = 0;
            for (int[] c : cells) {
                if (taken >= perSide) break;
                if (c[0] < 1 || c[1] < 1 || c[0] >= W - 1 || c[1] >= H - 1) continue;
                if (doorCells.contains(key(c[0], c[1]))) { // ja tem porta ali: reaproveita
                    sides.add(c);
                    taken++;
                    continue;
                }
                if (grid[c[0]][c[1]] != ROCK) continue;
                if (touchesRoomOtherThan(grid, W, H, c[0], c[1], self)) continue;
                if (nextToDoor(doorCells, c[0], c[1])) continue;
                sides.add(c);
                taken++;
            }
            if (perSide == 1 && !sides.isEmpty()) break;
        }
        return sides;
    }

    private static boolean nextToDoor(Set<Long> doorCells, int x, int y) {
        return doorCells.contains(key(x + 1, y)) || doorCells.contains(key(x - 1, y))
                || doorCells.contains(key(x, y + 1)) || doorCells.contains(key(x, y - 1));
    }

    private static boolean nextToCorridor(int[][] grid, int W, int H, int x, int y, int fromX, int fromY) {
        int[][] n = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : n) {
            int nx = x + d[0], ny = y + d[1];
            if (nx == fromX && ny == fromY || nx < 0 || ny < 0 || nx >= W || ny >= H) continue;
            if (grid[nx][ny] == CORRIDOR) return true;
        }
        return false;
    }

    private static boolean nextToOtherDoor(Set<Long> doorCells, int x, int y, int[] s, int[] g) {
        int[][] n = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : n) {
            int nx = x + d[0], ny = y + d[1];
            if (nx == s[0] && ny == s[1] || nx == g[0] && ny == g[1]) continue;
            if (doorCells.contains(key(nx, ny))) return true;
        }
        return false;
    }

    private static boolean touchesRoomOtherThan(int[][] grid, int W, int H, int x, int y, int self) {
        int[][] n = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : n) {
            int nx = x + d[0], ny = y + d[1];
            if (nx < 0 || ny < 0 || nx >= W || ny >= H) continue;
            if (grid[nx][ny] > 0 && grid[nx][ny] != self) return true;
        }
        return false;
    }

    private static boolean touchesAnyRoom(int[][] grid, int W, int H, int x, int y) {
        return touchesRoomOtherThan(grid, W, H, x, y, Integer.MIN_VALUE);
    }

    /** Corredor da sala a ate a sala b (caminho mais curto, preferindo reto e reaproveitando corredor). */
    private static boolean connect(Random rnd, int[][] grid, int W, int H, List<Room> rooms, int a, int b,
                                   Set<Long> doorCells, List<Door> doors) {
        Room ra = rooms.get(a), rb = rooms.get(b);
        // a melhor saida de cada lado primeiro; nao deu, tenta outras (ate 2 por parede)
        List<int[]> from = exits(rnd, grid, W, H, ra, rb.cx(), rb.cy(), a + 1, doorCells, 2);
        List<int[]> to = exits(rnd, grid, W, H, rb, ra.cx(), ra.cy(), b + 1, doorCells, 2);
        int tries = 0;
        for (int[] s : from) {
            for (int[] g : to) {
                if (++tries > 12) return false;
                List<int[]> path = route(grid, W, H, s, g, doorCells);
                if (path == null) continue;
                for (int[] c : path) if (grid[c[0]][c[1]] == ROCK) grid[c[0]][c[1]] = CORRIDOR;
                addDoor(rnd, s, doorCells, doors, ra);
                addDoor(rnd, g, doorCells, doors, rb);
                return true;
            }
        }
        return false;
    }

    private static void addDoor(Random rnd, int[] c, Set<Long> doorCells, List<Door> doors, Room r) {
        if (!doorCells.add(key(c[0], c[1]))) return; // ja era porta
        int roll = rnd.nextInt(100);
        int type = roll < 50 ? DOOR : roll < 72 ? OPENING : roll < 80 ? SECRET : roll < 87 ? BARS
                : (r.w() >= 6 || r.h() >= 6) ? DOUBLE : DOOR;
        doors.add(new Door(c[0], c[1], c[2], c[3], type));
    }

    /** Dijkstra com custo de curva: estado = casa + direcao de chegada. */
    private static List<int[]> route(int[][] grid, int W, int H, int[] s, int[] g, Set<Long> doorCells) {
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        int states = W * H * 4;
        double[] cost = new double[states];
        int[] prev = new int[states];
        Arrays.fill(cost, Double.MAX_VALUE);
        Arrays.fill(prev, -1);
        PriorityQueue<double[]> q = new PriorityQueue<>((p, r) -> Double.compare(p[0], r[0]));
        // sai da porta pra fora da sala (a direcao da porta aponta pra dentro)
        int firstDir = dirIndex(-s[2], -s[3]);
        int start = (s[0] * H + s[1]) * 4 + firstDir;
        cost[start] = 0;
        q.add(new double[]{0, start});
        int goalState = -1;
        while (!q.isEmpty()) {
            double[] top = q.poll();
            int st = (int) top[1];
            if (top[0] > cost[st]) continue;
            int cell = st / 4, dir = st % 4, x = cell / H, y = cell % H;
            if (x == g[0] && y == g[1]) {
                goalState = st;
                break;
            }
            for (int nd = 0; nd < 4; nd++) {
                if (cell == s[0] * H + s[1] && nd != firstDir) continue; // da porta, so pra fora
                int nx = x + dirs[nd][0], ny = y + dirs[nd][1];
                if (nx < 1 || ny < 1 || nx >= W - 1 || ny >= H - 1) continue;
                boolean isGoal = nx == g[0] && ny == g[1];
                double step;
                if (isGoal) {
                    if (nd != dirIndex(g[2], g[3])) continue; // entra na porta de frente
                    step = 1;
                } else if (doorCells.contains(key(nx, ny)) || grid[nx][ny] > 0) {
                    continue;
                } else if (grid[nx][ny] == CORRIDOR) {
                    step = 0.6; // reaproveitar corredor
                } else if (touchesAnyRoom(grid, W, H, nx, ny)) {
                    continue; // corredor nao encosta em sala (so pela porta)
                } else if (nextToOtherDoor(doorCells, nx, ny, s, g)) {
                    continue; // nem de lado numa porta de outro corredor
                } else {
                    step = 1;
                    // colado num corredor que ja existe vira faixa dupla: melhor andar por ele ou longe dele
                    if (nextToCorridor(grid, W, H, nx, ny, x, y)) step += 3;
                }
                if (nd != dir) step += 0.8;
                int ns = (nx * H + ny) * 4 + nd;
                double c = top[0] + step;
                if (c < cost[ns]) {
                    cost[ns] = c;
                    prev[ns] = st;
                    q.add(new double[]{c, ns});
                }
            }
        }
        if (goalState < 0) return null;
        List<int[]> path = new ArrayList<>();
        for (int st = goalState; st >= 0; st = prev[st]) {
            int cell = st / 4;
            path.add(new int[]{cell / H, cell % H});
        }
        return path;
    }

    private static int dirIndex(int dx, int dy) {
        if (dx > 0) return 0;
        if (dx < 0) return 1;
        if (dy > 0) return 2;
        return 3;
    }

    /** Escada saindo de uma parede da sala (um degrau pra fora, sem corredor). */
    private static boolean addStairs(Random rnd, int[][] grid, int W, int H, List<Room> rooms, int i, int type,
                                     Set<Long> doorCells, List<Door> doors) {
        Room r = rooms.get(i);
        double[][] targets = {{r.cx(), H + 10}, {r.cx(), -10}, {-10, r.cy()}, {W + 10, r.cy()}};
        for (double[] t : targets) {
            int[] c = exitToward(rnd, grid, W, H, r, t[0], t[1], i + 1, doorCells);
            if (c == null || doorCells.contains(key(c[0], c[1]))) continue;
            // a escada fica isolada: nada de corredor encostando nela
            boolean clear = true;
            int[][] n = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            for (int[] d : n) {
                int nx = c[0] + d[0], ny = c[1] + d[1];
                if (nx >= 0 && ny >= 0 && nx < W && ny < H && grid[nx][ny] == CORRIDOR) clear = false;
            }
            if (!clear) continue;
            doorCells.add(key(c[0], c[1]));
            grid[c[0]][c[1]] = CORRIDOR;
            doors.add(new Door(c[0], c[1], c[2], c[3], type));
            return true;
        }
        return false;
    }

    private static double dist2(Room a, Room b) {
        double dx = a.cx() - b.cx(), dy = a.cy() - b.cy();
        return dx * dx + dy * dy;
    }

    /** Componente de cada sala (a da sala 0 e a principal). */
    private static int[] components(List<List<Integer>> graph) {
        int[] comp = new int[graph.size()];
        Arrays.fill(comp, -1);
        int next = 0;
        for (int s = 0; s < graph.size(); s++) {
            if (comp[s] >= 0) continue;
            ArrayDeque<Integer> q = new ArrayDeque<>(List.of(s));
            comp[s] = next;
            while (!q.isEmpty()) {
                int u = q.poll();
                for (int v : graph.get(u)) if (comp[v] < 0) { comp[v] = next; q.add(v); }
            }
            next++;
        }
        return comp;
    }

    /** Depois de tirar salas: apaga corredores e portas que nao chegam em nenhuma sala que ficou. */
    private static void pruneOrphans(int[][] grid, int W, int H, Set<Long> doorCells, List<Door> doors, List<Room> rooms,
                                     boolean[] removed, List<List<Integer>> graph) {
        // portas encostadas em sala tirada (ou em nada) somem
        doors.removeIf(d -> {
            int rx = d.x() + d.dx(), ry = d.y() + d.dy();
            boolean ok = rx >= 0 && ry >= 0 && rx < W && ry < H && grid[rx][ry] > 0;
            if (!ok) {
                doorCells.remove(key(d.x(), d.y()));
                grid[d.x()][d.y()] = ROCK;
            }
            return !ok;
        });
        // corredor que nao alcanca nenhuma porta que ficou some (flood a partir das portas)
        boolean[][] keep = new boolean[W][H];
        ArrayDeque<int[]> q = new ArrayDeque<>();
        for (Door d : doors) {
            keep[d.x()][d.y()] = true;
            q.add(new int[]{d.x(), d.y()});
        }
        int[][] n = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!q.isEmpty()) {
            int[] c = q.poll();
            for (int[] d : n) {
                int nx = c[0] + d[0], ny = c[1] + d[1];
                if (nx < 0 || ny < 0 || nx >= W || ny >= H || keep[nx][ny] || grid[nx][ny] != CORRIDOR) continue;
                keep[nx][ny] = true;
                q.add(new int[]{nx, ny});
            }
        }
        for (int x = 0; x < W; x++) for (int y = 0; y < H; y++) if (grid[x][y] == CORRIDOR && !keep[x][y]) grid[x][y] = ROCK;
    }

    private static int[] distances(List<List<Integer>> graph, int from) {
        int[] d = new int[graph.size()];
        Arrays.fill(d, Integer.MAX_VALUE / 2);
        d[from] = 0;
        ArrayDeque<Integer> q = new ArrayDeque<>(List.of(from));
        while (!q.isEmpty()) {
            int u = q.poll();
            for (int v : graph.get(u)) {
                if (d[v] > d[u] + 1) {
                    d[v] = d[u] + 1;
                    q.add(v);
                }
            }
        }
        for (int i = 0; i < d.length; i++) if (d[i] >= Integer.MAX_VALUE / 2) d[i] = -1; // sem ligacao (raro)
        return d;
    }

    // ------------------------------------------------------------------ conteudo

    private static List<Monster> filterType(List<Monster> all, String type) {
        if (all == null) return List.of();
        if (type == null || type.isBlank()) return all;
        String t = type.toLowerCase(Locale.ROOT);
        List<Monster> out = new ArrayList<>();
        for (Monster m : all) if (m.type() != null && m.type().toLowerCase(Locale.ROOT).contains(t)) out.add(m);
        return out.isEmpty() ? all : out;
    }

    /** Encontro dentro do orcamento: um lider e, se sobrar XP, um bando (do mesmo tipo, de preferencia). */
    static String encounter(Random rnd, Options o, List<Monster> pool, boolean boss) {
        int idx = difficultyIndex(o.difficulty());
        if (!boss && idx > 0 && rnd.nextDouble() < 0.35) idx--; // nem toda sala e no limite
        if (boss) idx = 2;
        int budget = XP_BUDGET[Math.max(1, Math.min(20, o.partyLevel())) - 1][idx] * Math.max(1, o.partySize());
        String label = DIFFICULTIES[idx];
        if (pool.isEmpty()) {
            return "Encontro " + label + " (" + (boss ? "chefe, " : "") + "até " + budget + " XP): sem monstros na mesa. "
                    + "Carregue o bestiário (Fichas > compêndio) e gere de novo, ou escolha à mão.";
        }
        List<Monster> leaders = new ArrayList<>();
        for (Monster m : pool) {
            int xp = xpFor(m.cr());
            if (xp <= budget && xp >= budget / (boss ? 2.5 : 5.0)) leaders.add(m);
        }
        if (leaders.isEmpty()) {
            for (Monster m : pool) if (xpFor(m.cr()) <= budget) leaders.add(m);
        }
        if (leaders.isEmpty()) {
            return "Encontro " + label + " (até " + budget + " XP): nenhum monstro da mesa cabe nesse orçamento.";
        }
        Monster leader = leaders.get(rnd.nextInt(leaders.size()));
        if (boss) { // o chefe e o mais forte que cabe
            for (Monster m : leaders) if (xpFor(m.cr()) > xpFor(leader.cr())) leader = m;
        }
        int spent = xpFor(leader.cr());
        List<String> lines = new ArrayList<>();
        lines.add("1 × " + leader.name() + " (CR " + formatCr(leader.cr()) + ")");
        int left = budget - spent;
        List<Monster> minions = new ArrayList<>();
        for (Monster m : pool) {
            int xp = xpFor(m.cr());
            if (m != leader && xp <= left && xp * 8 >= spent / 4 && sameKind(m, leader)) minions.add(m);
        }
        if (minions.isEmpty()) {
            for (Monster m : pool) if (m != leader && xpFor(m.cr()) <= left && xpFor(m.cr()) * 8 >= spent / 4) minions.add(m);
        }
        if (!minions.isEmpty() && (boss || rnd.nextDouble() < 0.8)) {
            Monster mn = minions.get(rnd.nextInt(minions.size()));
            int count = Math.min(boss ? 8 : 6, left / xpFor(mn.cr()));
            if (count > 0) {
                // o chefe enche o orcamento; os outros ficam entre a metade e o maximo
                count = boss ? count : Math.max(1, (count + 1) / 2 + rnd.nextInt(count / 2 + 1));
                count = Math.min(count, left / xpFor(mn.cr()));
                lines.add(count + " × " + mn.name() + " (CR " + formatCr(mn.cr()) + ")");
                spent += count * xpFor(mn.cr());
            }
        } else if (left >= spent && rnd.nextBoolean()) { // dois do mesmo
            int count = Math.min(4, budget / xpFor(leader.cr()));
            if (count > 1) {
                lines.set(0, count + " × " + leader.name() + " (CR " + formatCr(leader.cr()) + ")");
                spent = count * xpFor(leader.cr());
            }
        }
        return "Encontro " + label + (boss ? " (chefe da masmorra)" : "") + ": " + String.join(", ", lines)
                + ". Total " + spent + " XP de " + budget + ". " + pick(rnd, BEHAVIOR);
    }

    private static boolean sameKind(Monster a, Monster b) {
        return a.type() != null && b.type() != null && a.type().equalsIgnoreCase(b.type());
    }

    /** Armadilha com CD e dano pelo nivel (faixas 1-4, 5-10, 11-16, 17-20). */
    static String trap(Random rnd, int level) {
        int tier = level <= 4 ? 0 : level <= 10 ? 1 : level <= 16 ? 2 : 3;
        int dc = new int[]{12, 14, 16, 18}[tier] + rnd.nextInt(2);
        String dmg = new String[]{"2d10", "4d10", "10d10", "18d10"}[tier];
        String[][] traps = {
                {"Hidden Pit", "um buraco coberto no piso", "Dexterity", "Bludgeoning", "cai no fundo"},
                {"Spiked Pit", "um fosso com estacas, tampado por lajes falsas", "Dexterity", "Piercing", "cai nas estacas"},
                {"Poisoned Darts", "furinhos nas paredes que disparam dardos quando alguém pisa numa placa", "Dexterity", "Poison", "é atingido"},
                {"Poisoned Needle", "uma agulha escondida na fechadura de uma porta ou baú", "Constitution", "Poison", "se fura"},
                {"Collapsing Roof", "um teto escorado que desaba quando um fio é puxado", "Dexterity", "Bludgeoning", "fica embaixo"},
                {"Fire-Casting Statue", "uma estátua que cospe fogo em quem passa na frente dela", "Dexterity", "Fire", "é queimado"},
                {"Rolling Stone", "uma pedra enorme que rola pelo corredor quando a placa é pisada", "Strength", "Bludgeoning", "é atropelado"},
                {"Falling Net", "uma rede com pesos presa no teto", "Dexterity", "", "fica preso (Restrained; CD " + dc + " pra escapar)"}};
        String[] t = pick(rnd, traps);
        String damage = t[3].isEmpty() ? "" : " e sofre " + dmg + " de dano " + t[3] + " (metade se passar)";
        return "Armadilha: " + t[0] + ", " + t[1] + ". Wisdom (Perception) CD " + dc + " pra notar; Intelligence "
                + "(Investigation) ou Dexterity (Sleight of Hand) com Thieves' Tools CD " + dc + " pra desarmar. Quem cair nela faz "
                + t[2] + " saving throw CD " + dc + ": se falhar, " + t[4] + damage + ".";
    }

    /** Tesouro rolado pelo nivel: moedas, gemas/obras de arte e, as vezes, um item magico (raridade pelo nivel). */
    static String treasure(Random rnd, int level, boolean hoard) {
        int tier = level <= 4 ? 0 : level <= 10 ? 1 : level <= 16 ? 2 : 3;
        int[] coinMult = {10, 100, 1000, 10000};
        int dice = hoard ? 4 : 2;
        int coins = 0;
        for (int i = 0; i < dice; i++) coins += 1 + rnd.nextInt(6);
        coins *= hoard ? coinMult[tier] : coinMult[tier] / 5;
        List<String> parts = new ArrayList<>();
        parts.add(coins + " PO em moedas");
        if (hoard || rnd.nextDouble() < 0.3) {
            int[] gemValue = {10, 50, 250, 1000};
            int[] artValue = {25, 250, 750, 2500};
            int count = 1 + rnd.nextInt(hoard ? 5 : 2);
            if (rnd.nextBoolean()) parts.add(count == 1 ? "1 gema de " + gemValue[tier] + " PO (" + pick(rnd, GEMS) + ")"
                    : count + " gemas de " + gemValue[tier] + " PO cada (" + pick(rnd, GEMS) + ")");
            else parts.add(count == 1 ? "1 obra de arte de " + artValue[tier] + " PO (" + pick(rnd, ART) + ")"
                    : count + " obras de arte de " + artValue[tier] + " PO cada (" + pick(rnd, ART) + ")");
        }
        if (hoard && rnd.nextDouble() < 0.6 || !hoard && rnd.nextDouble() < 0.15) {
            String[][] rarity = {{"Common", "Uncommon"}, {"Uncommon", "Rare"}, {"Rare", "Very Rare"}, {"Very Rare", "Legendary"}};
            String r = rarity[tier][rnd.nextDouble() < 0.7 ? 0 : 1];
            parts.add("1 item mágico " + r + " (role na tabela de itens do DMG ou escolha um)");
        }
        return (hoard ? "Tesouro: " : "Tesouro pequeno: ") + String.join(", ", parts) + ". " + pick(rnd, HIDING);
    }

    private static String describeRoom(Random rnd, Room r) {
        int area = r.w() * r.h();
        String size = area <= 12 ? "Sala pequena" : area <= 30 ? "Sala" : area <= 56 ? "Salão" : "Grande salão";
        String feet = (r.w() * 5) + " × " + (r.h() * 5) + " pés";
        return size + " (" + feet + "). " + pick(rnd, ROOM_FEEL) + " " + pick(rnd, ROOM_THING);
    }

    private static String randomTitle(Random rnd) {
        return pick(rnd, PLACES) + " " + pick(rnd, OWNERS);
    }

    private static <T> T pick(Random rnd, T[] arr) {
        return arr[rnd.nextInt(arr.length)];
    }

    private static JsonObject rect(int x, int y, int w, int h) {
        JsonObject r = new JsonObject();
        r.addProperty("x", x);
        r.addProperty("y", y);
        r.addProperty("w", w);
        r.addProperty("h", h);
        return r;
    }

    private static JsonObject point(double x, double y) {
        JsonObject p = new JsonObject();
        p.addProperty("x", x);
        p.addProperty("y", y);
        return p;
    }

    private static long key(int x, int y) {
        return ((long) x << 32) ^ (y & 0xffffffffL);
    }

    // ------------------------------------------------------------------ tabelas (texto proprio)

    private static final String[] PLACES = {"A Cripta", "As Catacumbas", "O Covil", "As Ruínas", "A Fortaleza Subterrânea",
            "O Templo Perdido", "As Minas", "O Santuário Afundado", "A Prisão", "Os Túneis", "O Mausoléu", "A Torre Invertida"};
    private static final String[] OWNERS = {"do Rei Esquecido", "da Serpente Negra", "de Vel'Thar", "dos Sussurros",
            "da Chama Fria", "do Bispo Caído", "das Mil Escadas", "do Olho Fechado", "da Rainha Pálida", "de Karn Dul",
            "dos Ossos Cantantes", "da Lua Partida"};
    private static final String[] ROOM_FEEL = {"Úmida, com musgo nas paredes e goteiras constantes.",
            "O ar é seco e cheira a poeira velha.", "Faz frio aqui; a respiração vira fumaça.",
            "Teias grossas cobrem os cantos.", "O piso é irregular, com lajes soltas.",
            "Marcas de fuligem sobem pelas paredes.", "Um silêncio pesado; até os passos parecem abafados.",
            "Cheiro forte de mofo e de algo podre.", "Raízes atravessam o teto rachado.",
            "As paredes têm entalhes gastos de uma língua antiga.", "Uma corrente de ar sopra de uma fresta.",
            "Pingos ecoam de algum lugar longe."};
    private static final String[] ROOM_THING = {"Há um altar rachado no fundo.", "Uma estátua sem cabeça vigia a porta.",
            "Restos de uma fogueira antiga no meio do chão.", "Ossos espalhados, roídos.", "Um poço seco, fundo e escuro.",
            "Tapeçarias podres pendem das paredes.", "Prateleiras quebradas com jarros vazios.",
            "Correntes enferrujadas presas na parede.", "Um baú vazio e arrombado.", "Mesas viradas e cadeiras quebradas.",
            "Um mosaico no piso, meio apagado.", "Barris velhos empilhados num canto.", "Nada além de pedra e poeira.",
            "Uma porta falsa pintada na parede.", "Rabiscos recentes a carvão numa parede."};
    private static final String[] BEHAVIOR = {"Estão dormindo ou distraídos.", "Estão de guarda e atentos.",
            "Estão brigando entre si.", "Comem os restos de alguma coisa.", "Montaram uma emboscada perto da porta.",
            "Guardam algo que pertence a outra pessoa.", "Querem conversar antes de lutar.", "Estão feridos de uma luta anterior."};
    private static final String[] GEMS = {"ágata", "quartzo", "jaspe", "ônix", "pérola", "granada", "jade", "topázio",
            "ametista", "safira"};
    private static final String[] ART = {"cálice de prata", "estatueta de marfim", "anel com brasão", "pente de ouro",
            "tapeçaria fina", "máscara cerimonial", "broche com pedras", "caixinha de música"};
    private static final String[] HIDING = {"Está à vista.", "Está num baú trancado.", "Está escondido sob uma laje solta.",
            "Está dentro de um jarro quebrado.", "Está com os monstros.", "Está num compartimento secreto na parede."};

    /** Tamanhos prontos (largura/altura em casas, salas, menor e maior sala). */
    public static int[] preset(String size, String roomSize) {
        int[] base = switch (size == null ? "" : size) {
            case "Pequena" -> new int[]{30, 30, 6};
            case "Grande" -> new int[]{62, 62, 16};
            case "Enorme" -> new int[]{84, 84, 28};
            default -> new int[]{44, 44, 10};
        };
        int[] rooms = switch (roomSize == null ? "" : roomSize) {
            case "Pequenas" -> new int[]{3, 5};
            case "Grandes" -> new int[]{5, 10};
            default -> new int[]{3, 7};
        };
        return new int[]{base[0], base[1], base[2], rooms[0], rooms[1]};
    }
}
