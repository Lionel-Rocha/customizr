package com.vttcaseiro.importer;

import com.vttcaseiro.model.Campaign;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** Celulas refeitas do .map, relevo com simbolos e o clima de cada lugar. */
class AzgaarReliefTest {

    @Test
    void everyVoronoiVertexIsNearestToItsOwnCells() {
        int n = 400;
        Random r = new Random(7);
        double[] x = new double[n + 44], y = new double[n + 44];
        for (int i = 0; i < n; i++) {
            x[i] = (i % 20) * 10 + 1 + r.nextInt(800) / 100.0;
            y[i] = (i / 20) * 10 + 1 + r.nextInt(800) / 100.0;
        }
        int k = n;
        for (int i = 0; i <= 10; i++) { // moldura reta, como a do gerador (pontos alinhados)
            for (double[] p : new double[][]{{i * 20, -10}, {i * 20, 210}, {-10, i * 20}, {210, i * 20}}) {
                x[k] = p[0];
                y[k++] = p[1];
            }
        }
        Voronoi v = new Voronoi(x, y, n);
        for (int i = 0; i < n; i++) {
            assertTrue(v.cells[i].length >= 3, "celula fechada");
            for (int vert : v.cells[i]) {
                double own = Math.hypot(v.vertexX[vert] - x[i], v.vertexY[vert] - y[i]);
                for (int j = 0; j < n; j++) {
                    assertTrue(Math.hypot(v.vertexX[vert] - x[j], v.vertexY[vert] - y[j]) >= own - 1e-6,
                            "nenhum outro ponto esta mais perto do vertice");
                }
            }
            for (int nb : v.neighbors[i]) {
                boolean back = false;
                for (int b : v.neighbors[nb]) back |= b == i;
                assertTrue(back, "vizinhos dos dois lados");
                assertNotNull(AzgaarRender.sharedEdge(v.cells[i], v.cells[nb]), "vizinhos dividem um lado");
            }
        }
        boolean corner = v.border[0], middle = v.border[210];
        assertTrue(corner && !middle, "so a beira encosta na moldura");
    }

    /** .map inteiro de mentira: grade de 30 x 20 (10 px), ilha no meio, oeste do reino 1 e leste do reino 2. */
    private static String mapFile(int packDelta) {
        int cols = 30, rows = 20, n = cols * rows;
        Random r = new Random(3);
        double[] px = new double[n], py = new double[n];
        int[] h = new int[n], t = new int[n], temp = new int[n], prec = new int[n];
        StringBuilder points = new StringBuilder();
        for (int i = 0; i < n; i++) {
            px[i] = (i % cols) * 10 + 1 + r.nextInt(800) / 100.0;
            py[i] = (i / cols) * 10 + 1 + r.nextInt(800) / 100.0;
            points.append(i == 0 ? "" : ",").append(String.format(Locale.ROOT, "[%.2f,%.2f]", px[i], py[i]));
            double d = Math.hypot((px[i] - 150) / 150, (py[i] - 100) / 100);
            h[i] = (int) Math.max(5, Math.round(90 - 110 * d));
            temp[i] = 25 - (int) (py[i] / 10);
            prec[i] = i % cols < cols / 2 ? 2 : 20;
        }
        StringBuilder frame = new StringBuilder();
        List<double[]> fr = new ArrayList<>();
        for (int i = 0; i <= 15; i++) {
            fr.add(new double[]{i * 20, -10});
            fr.add(new double[]{i * 20, 210});
        }
        for (int i = 0; i <= 10; i++) {
            fr.add(new double[]{-10, i * 20});
            fr.add(new double[]{310, i * 20});
        }
        double[] ax = java.util.Arrays.copyOf(px, n + fr.size()), ay = java.util.Arrays.copyOf(py, n + fr.size());
        for (int i = 0; i < fr.size(); i++) {
            ax[n + i] = fr.get(i)[0];
            ay[n + i] = fr.get(i)[1];
            frame.append(i == 0 ? "" : ",").append(String.format(Locale.ROOT, "[%.0f,%.0f]", ax[n + i], ay[n + i]));
        }
        Voronoi v = new Voronoi(ax, ay, n);
        for (int i = 0; i < n; i++) for (int j : v.neighbors[i]) if ((h[i] >= 20) != (h[j] >= 20)) t[i] = h[i] >= 20 ? 1 : -1;
        for (int i = 0; i < n; i++) if (t[i] == 0 && h[i] < 20) for (int j : v.neighbors[i]) if (t[j] == -1) t[i] = -2;
        // quantas celulas o mapa tem: a mesma conta do gerador
        int pack = packDelta;
        for (int i = 0; i < n; i++) {
            if (h[i] < 20 && t[i] != -1 && t[i] != -2 || t[i] == -2 && i % 4 == 0) continue;
            pack++;
            if (Math.abs(t[i]) == 1 && !v.border[i]) {
                for (int j : v.neighbors[i]) {
                    if (i < j && t[i] == t[j] && Math.pow(px[i] - px[j], 2) + Math.pow(py[i] - py[j], 2) >= 100) pack++;
                }
            }
        }
        String[] d = new String[50];
        java.util.Arrays.fill(d, "");
        d[0] = "1.158.0|File can be loaded in azgaar.github.io|2026-11-28|1|300|200|1";
        d[1] = "{\"geography\":{\"coordinates\":{\"latN\":60,\"latS\":0}},\"units\":{\"height\":{\"exponent\":2}},\"lore\":{\"name\":\"Ilha\"}}";
        d[3] = "[{\"name\":\"Marine\",\"color\":\"#466eab\"},{\"name\":\"Taiga\",\"color\":\"#4b6b32\"}]";
        d[6] = "{\"spacing\":10,\"boundary\":[" + frame + "],\"points\":[" + points + "],\"features\":[0,{\"type\":\"ocean\"},{\"type\":\"island\"}]}";
        d[7] = join(h);
        d[8] = join(prec);
        int[] f = new int[n];
        for (int i = 0; i < n; i++) f[i] = h[i] >= 20 ? 2 : 1;
        d[9] = join(f);
        d[10] = join(t);
        d[11] = join(temp);
        d[13] = "[]";
        d[14] = "[{\"i\":0,\"name\":\"Neutrals\"},{\"i\":1,\"name\":\"Oeste\",\"color\":\"#c96b5b\",\"pole\":[100,100]}]";
        d[15] = "[0,{\"i\":1,\"name\":\"Porto\",\"x\":150,\"y\":100,\"state\":1,\"population\":3}]";
        int[] ones = new int[Math.max(1, pack)];
        java.util.Arrays.fill(ones, 1);
        d[16] = join(ones);
        d[25] = join(ones);
        d[32] = "[]";
        d[37] = "[]";
        d[49] = "[{\"type\":\"mount\",\"x\":140,\"y\":90,\"s\":20},{\"icon\":\"relief-conifer-1\",\"x\":100,\"y\":100,\"s\":8},{\"x\":1}]";
        return String.join("\r\n", d);
    }

    private static String join(int[] a) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < a.length; i++) sb.append(i == 0 ? "" : ",").append(a[i]);
        return sb.toString();
    }

    @Test
    void theMapFileIsDrawnHereWithClimateAndItsOwnSymbols() throws Exception {
        AzgaarJson.Result r = AzgaarMap.readFull(mapFile(0).getBytes(StandardCharsets.UTF_8));
        AzgaarJson.Geometry g = r.geometry();
        assertNotNull(g, "refez as celulas");
        assertEquals(2, g.icons().size(), "o simbolo sem dados fica de fora");
        assertEquals("conifer", g.icons().get(1).type(), "nome do formato antigo (relief-conifer-1)");
        AzgaarClimate.Place p = AzgaarClimate.at(r.world(), g, 150, 100);
        assertEquals("Taiga", p.biome());
        assertEquals(30, p.latitude(), 0.01);
        assertTrue(p.temp() >= 13 && p.temp() <= 17, p.summary());
        assertTrue(p.altitude() > 3000, "meio da ilha e alto: " + p.summary());
        assertEquals(200, AzgaarClimate.at(r.world(), g, 100, 100).rainMm());
        assertEquals(2000, AzgaarClimate.at(r.world(), g, 220, 100).rainMm());
        assertTrue(AzgaarClimate.at(r.world(), g, 3, 3).water());
        assertNull(AzgaarClimate.at(r.world(), g, -5, 3), "fora do mapa");
        for (AzgaarRender.Style s : AzgaarRender.Style.available(g)) {
            BufferedImage img = AzgaarRender.image(r.world(), g, 0, 0, 300, 200, 900, 600, s);
            assertNotEquals(img.getRGB(450, 250), img.getRGB(5, 5), s + ": terra e mar diferentes");
        }
    }

    @Test
    void aMapThatDoesNotMatchKeepsWorkingWithoutItsOwnDrawing() throws Exception {
        AzgaarJson.Result r = AzgaarMap.readFull(mapFile(1).getBytes(StandardCharsets.UTF_8));
        assertNull(r.geometry(), "a quantidade de celulas nao bate: nao inventa");
        assertEquals("Porto", r.world().burgs().get(0).name());
        assertNull(AzgaarClimate.at(r.world(), null, 1, 1));
    }

    @Test
    void jsonBringsClimateFromTheGridAndOldJsonHasNone() throws Exception {
        String full = AzgaarJsonTest.fakeFull();
        AzgaarJson.Result without = AzgaarJson.read(new StringReader(full));
        assertNull(without.geometry().climate());
        assertEquals(3, AzgaarRender.Style.available(without.geometry()).size(), "sem clima: sem os mapas de clima");
        // pede temperatura num mundo sem clima: cai no relevo em vez de dar erro
        assertNotNull(AzgaarRender.image(without.world(), without.geometry(), 0, 0, 800, 400, 400, 200, AzgaarRender.Style.TEMPERATURA));

        String with = full.replace("\"grid\":{\"cells\":[1,2,3]}",
                        "\"mapCoordinates\":{\"latN\":40,\"latS\":-40},\"grid\":{\"spacing\":4,\"cells\":[{\"i\":0,\"v\":[1,2],\"temp\":-7,\"prec\":3},{\"temp\":21,\"prec\":12}]}")
                .replace("\"h\":", "\"g\":1,\"h\":");
        AzgaarJson.Result r = AzgaarJson.read(new StringReader(with));
        AzgaarClimate.Place p = AzgaarClimate.ofBurg(r.world(), r.geometry(), r.world().burgs().get(0));
        assertEquals(21, p.temp());
        assertEquals(1200, p.rainMm());
        assertEquals(5, AzgaarRender.Style.available(r.geometry()).size());
    }

    @Test
    void symbolsStayOnLandAndAreAlwaysTheSame() throws Exception {
        AzgaarJson.Result r = AzgaarJson.read(new StringReader(AzgaarJsonTest.fakeFull()));
        List<AzgaarRelief.Symbol> a = AzgaarRelief.symbols(r.world(), r.geometry(), 0, 0, 800, 400, 1600, 800);
        assertEquals(a, AzgaarRelief.symbols(r.world(), r.geometry(), 0, 0, 800, 400, 1600, 800));
        assertTrue(a.stream().anyMatch(s -> s.type().startsWith("mount")), "montanha no alto");
        assertTrue(a.stream().anyMatch(s -> !s.type().startsWith("mount") && !s.type().equals("hill")), "e plantas no bioma");
        AzgaarRelief.Nearest near = new AzgaarRelief.Nearest(r.geometry(), 0, 0, 800, 400);
        for (AzgaarRelief.Symbol s : a) {
            int c = near.find(s.x() / 2, s.y() / 2);
            assertTrue(r.geometry().height()[c] >= 20, "simbolo na terra");
        }
    }

    @Test
    void seasonsFollowLatitudeAndKeepTheCalendarNames() {
        List<Campaign.Season> cal = new Campaign.Calendar().seasons;
        AzgaarClimate.Place north = new AzgaarClimate.Place("Taiga", false, 100, 5, 800, 60);
        List<Campaign.Season> n = north.seasons(cal);
        assertEquals("Verão", n.get(0).name);
        assertEquals(1, n.get(0).startDay);
        assertTrue(n.get(0).tempMax > n.get(2).tempMax + 20, "longe do equador o verão é bem mais quente que o inverno");
        assertEquals(n.get(1).tempMax, n.get(3).tempMax, "outono e primavera (que não é \"verão\") no meio");
        List<Campaign.Season> eq = new AzgaarClimate.Place("Floresta", false, 10, 27, 3000, 2).seasons(cal);
        assertTrue(eq.get(0).tempMax - eq.get(2).tempMax <= 4, "no equador quase não muda");
        assertTrue(eq.get(0).rainChance > eq.get(2).rainChance, "lá o verão é a época de chuva");
        List<Campaign.Season> own = north.seasons(List.of(new Campaign.Season("Fogo", 1, 0, 0, 0), new Campaign.Season("Folhas", 91, 0, 0, 0),
                new Campaign.Season("Gelo", 181, 0, 0, 0), new Campaign.Season("Flores", 271, 0, 0, 0)));
        assertTrue(own.get(0).tempMax > own.get(2).tempMax, "nomes inventados: a primeira é a quente");
    }

    @Test
    void todaysWeatherBecomesAMapEffect() {
        assertEquals("chuva", new Campaign.Calendar.DayWeather("chuva forte", 1, 2, "").mapEffect());
        assertEquals("neve", new Campaign.Calendar.DayWeather("nevasca", 1, 2, "").mapEffect());
        assertEquals("neblina", new Campaign.Calendar.DayWeather("neblina pela manhã", 1, 2, "").mapEffect());
        assertEquals("", new Campaign.Calendar.DayWeather("céu limpo", 1, 2, "").mapEffect());
    }
}
