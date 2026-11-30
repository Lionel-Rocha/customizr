package com.vttcaseiro.importer;

import com.vttcaseiro.model.Campaign;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * O clima de um lugar do mundo do Azgaar: bioma, altitude, temperatura media do ano e chuva (que vem do mapa, celula
 * por celula) e as estacoes de la, estimadas pela latitude (longe do equador o verao e o inverno ficam mais diferentes).
 */
public final class AzgaarClimate {
    private AzgaarClimate() {
    }

    /**
     * Dados de clima do mundo. temp (graus C, media do ano) e prec (1 = 100 mm por ano) por celula; biomeNames em
     * ingles, como no arquivo; exponent = expoente da altitude; latN/latS = latitude do topo e da base do mapa.
     */
    public record Data(int[] temp, int[] prec, String[] biomeNames, double exponent, double latN, double latS) {
    }

    /** O clima num ponto. water = o ponto cai no mar ou num lago. */
    public record Place(String biome, boolean water, int altitude, int temp, int rainMm, double latitude) {

        /** "Floresta temperada, 340 m de altitude. Média de 14 °C no ano, chuva moderada (~800 mm por ano)." */
        public String summary() {
            return (water ? "Água" : biome + ", " + altitude + " m de altitude") + ". Média de " + temp + " °C no ano, "
                    + rainLabel() + " (~" + String.format(Locale.ROOT, "%,d", rainMm).replace(',', '.') + " mm por ano). Latitude "
                    + Math.round(Math.abs(latitude)) + "° " + (latitude >= 0 ? "norte" : "sul") + ".";
        }

        public String rainLabel() {
            return rainMm < 250 ? "quase não chove" : rainMm < 600 ? "pouca chuva" : rainMm < 1300 ? "chuva moderada"
                    : rainMm < 2500 ? "muita chuva" : "chuva o ano todo";
        }

        /**
         * Minima, maxima e chance de chuva do dia numa fase do ano (1 = auge do verao, -1 = auge do inverno, 0 = meia
         * estacao). Perto do equador quase so a chuva muda; longe dele, a temperatura.
         */
        public int[] season(double phase) {
            double lat = Math.min(90, Math.abs(latitude));
            double swing = 1 + lat * 0.2;                       // equador: 1 grau; 50 graus de latitude: 11 graus
            double day = rainMm < 300 ? 8 : rainMm > 2000 ? 4 : 6; // deserto: dia quente e noite fria
            double mean = temp + phase * swing;
            double rain = 100 * (1 - Math.exp(-rainMm / 2200.0));
            if (lat < 25) rain *= 1 + 0.5 * phase;              // tropico: verao chuvoso, inverno seco
            return new int[]{(int) Math.round(mean - day), (int) Math.round(mean + day),
                    (int) Math.round(Math.max(1, Math.min(90, rain)))};
        }

        /** As mesmas estacoes do calendario (nome e comeco iguais) com a temperatura e a chuva daqui. */
        public List<Campaign.Season> seasons(List<Campaign.Season> calendar) {
            boolean known = calendar.stream().anyMatch(s -> phase(s.name) != null);
            double[] cycle = {1, 0, -1, 0};
            List<Campaign.Season> out = new ArrayList<>();
            for (int i = 0; i < calendar.size(); i++) {
                Campaign.Season s = calendar.get(i);
                Double named = phase(s.name);
                // calendario inventado (sem "verao"/"inverno"): quente na primeira e vai girando, se forem quatro
                double p = named != null ? named : !known && calendar.size() == 4 ? cycle[i] : 0;
                int[] v = season(p);
                out.add(new Campaign.Season(s.name, s.startDay, v[0], v[1], v[2]));
            }
            return out;
        }

        private static Double phase(String name) {
            String n = name == null ? "" : java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD)
                    .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).strip();
            if (n.startsWith("ver") || n.startsWith("summer")) return 1.0;
            if (n.startsWith("inv") || n.startsWith("winter")) return -1.0;
            if (n.startsWith("out") || n.startsWith("prim") || n.startsWith("autumn") || n.startsWith("spring")) return 0.0;
            return null;
        }
    }

    /** Clima no ponto (x, y) do mapa; null se o arquivo nao trouxe clima ou o ponto fica fora do mapa. */
    public static Place at(AzgaarMap.World world, AzgaarJson.Geometry g, double x, double y) {
        return at(world, g, x, y, false);
    }

    /** Clima de um povoado: o ponto de um porto pode cair na agua da beira, entao vale a terra mais perto. */
    public static Place ofBurg(AzgaarMap.World world, AzgaarJson.Geometry g, AzgaarMap.Burg b) {
        return at(world, g, b.x(), b.y(), true);
    }

    private static Place at(AzgaarMap.World world, AzgaarJson.Geometry g, double x, double y, boolean onLand) {
        if (g == null || g.climate() == null || world.height() <= 0 || x < 0 || y < 0 || x > world.width() || y > world.height()) {
            return null;
        }
        // a celula que contem o ponto e a do centro mais perto (celulas de Voronoi)
        int best = -1;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < g.cells(); i++) {
            if (onLand && g.height()[i] < 20) continue;
            double dx = g.cellX()[i] - x, dy = g.cellY()[i] - y, d = dx * dx + dy * dy;
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        if (best < 0) return null;
        Data c = g.climate();
        double lat = c.latN + (c.latS - c.latN) * (y / world.height());
        int h = g.height()[best], b = g.biome()[best];
        return new Place(biomeName(b >= 0 && b < c.biomeNames.length ? c.biomeNames[b] : null), h < 20,
                altitude(h, c.exponent), c.temp[best], Math.max(0, c.prec[best]) * 100, lat);
    }

    /** Altitude em metros de uma altura do Azgaar (0 a 100; abaixo de 20 e agua). */
    static int altitude(int h, double exponent) {
        return h < 20 ? 0 : (int) Math.round(Math.pow(h - 18, exponent > 0 ? exponent : 2));
    }

    private static final Map<String, String> BIOMES_PT = Map.ofEntries(
            Map.entry("marine", "Mar"), Map.entry("hot desert", "Deserto quente"), Map.entry("cold desert", "Deserto frio"),
            Map.entry("savanna", "Savana"), Map.entry("grassland", "Campos"),
            Map.entry("tropical seasonal forest", "Floresta tropical seca"),
            Map.entry("temperate deciduous forest", "Floresta temperada"),
            Map.entry("tropical rainforest", "Floresta tropical úmida"),
            Map.entry("temperate rainforest", "Floresta temperada úmida"), Map.entry("taiga", "Taiga"),
            Map.entry("tundra", "Tundra"), Map.entry("glacier", "Geleira"), Map.entry("wetland", "Pântano"));

    /** Nome do bioma em portugues (bioma criado pelo usuario fica como ele escreveu). */
    static String biomeName(String name) {
        if (name == null || name.isBlank()) return "Terra";
        String pt = BIOMES_PT.get(name.strip().toLowerCase(Locale.ROOT));
        return pt != null ? pt : name.strip();
    }

    /** Nomes dos biomas na ordem do gerador, pra arquivos que nao trazem a lista. */
    static final String[] DEFAULT_BIOMES = {"Marine", "Hot desert", "Cold desert", "Savanna", "Grassland",
            "Tropical seasonal forest", "Temperate deciduous forest", "Tropical rainforest", "Temperate rainforest",
            "Taiga", "Tundra", "Glacier", "Wetland"};
}
