package com.vttcaseiro.service;

import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Alcance da arma no ataque (5e): alem do alcance normal o ataque a distancia sai com desvantagem; alem do alcance
 * maximo nao da. Corpo a corpo fora do alcance (5 pes, ou 10 com Reach) so avisa. O alcance vem do texto do ataque
 * ("range 80/320 ft", "alcance 24/96 m", "reach 10 ft") ou, sem isso, da tabela das armas do SRD pelo nome.
 */
public final class WeaponRange {
    private WeaponRange() {
    }

    /**
     * Em pes. {@code normal == 0}: so corpo a corpo. {@code thrown}: corpo a corpo que tambem pode ser arremessada
     * (adaga, azagaia): dentro do alcance de corpo a corpo vale o normal.
     */
    public record Range(double reach, double normal, double longRange, boolean thrown) {
        public boolean ranged() {
            return normal > 0;
        }
    }

    /** O que o alcance faz com este ataque. {@code note} null = nada a dizer. */
    public record Verdict(boolean disadvantage, boolean outOfRange, String note) {
        static final Verdict OK = new Verdict(false, false, null);
    }

    private record Known(List<String> names, Range range) {
    }

    private static Range melee(double reach) {
        return new Range(reach, 0, 0, false);
    }

    private static Range shot(double normal, double longRange) {
        return new Range(0, normal, longRange, false);
    }

    private static Range thrown(double normal, double longRange) {
        return new Range(5, normal, longRange, true);
    }

    /** Do mais especifico pro mais geral ("besta de mao" antes de "besta"; "lanca de montaria" antes de "lanca"). */
    private static final List<Known> TABLE = List.of(
            new Known(List.of("hand crossbow", "besta de mao"), shot(30, 120)),
            new Known(List.of("heavy crossbow", "besta pesada"), shot(100, 400)),
            new Known(List.of("light crossbow", "besta leve"), shot(80, 320)),
            new Known(List.of("longbow", "arco longo"), shot(150, 600)),
            new Known(List.of("shortbow", "arco curto"), shot(80, 320)),
            new Known(List.of("sling", "funda"), shot(30, 120)),
            new Known(List.of("blowgun", "zarabatana"), shot(25, 100)),
            new Known(List.of("musket", "mosquete"), shot(40, 120)),
            new Known(List.of("pistol", "pistola"), shot(30, 90)),
            new Known(List.of("dart", "dardo"), shot(20, 60)),
            new Known(List.of("net", "rede"), new Range(0, 5, 15, false)),
            new Known(List.of("lance", "lanca de montaria"), melee(10)),
            new Known(List.of("javelin", "azagaia"), thrown(30, 120)),
            new Known(List.of("light hammer", "martelo leve"), thrown(20, 60)),
            new Known(List.of("handaxe", "machadinha"), thrown(20, 60)),
            new Known(List.of("dagger", "adaga"), thrown(20, 60)),
            new Known(List.of("trident", "tridente"), thrown(20, 60)),
            new Known(List.of("spear", "lanca"), thrown(20, 60)),
            new Known(List.of("glaive", "halberd", "alabarda", "pike", "pique", "whip", "chicote"), melee(10)),
            new Known(List.of("battleaxe", "machado de batalha", "club", "clava", "porrete", "flail", "mangual",
                    "greataxe", "machado grande", "greatclub", "greatsword", "espada grande", "montante", "longsword",
                    "espada longa", "mace", "maca", "maul", "malho", "morningstar", "maca estrela", "maca-estrela",
                    "quarterstaff", "bordao", "cajado", "rapier", "rapieira", "scimitar", "cimitarra", "shortsword",
                    "espada curta", "sickle", "foice", "war pick", "picareta de guerra", "warhammer", "martelo de guerra",
                    "unarmed", "desarmado"), melee(5)));

    private static final Pattern MARKS = Pattern.compile("\\p{M}");
    private static final String UNIT = "\\s*(ft\\.?|feet|foot|pes|pe|m\\b|metros?)?";
    private static final Pattern PAIR = Pattern.compile("(range|alcance|distancia)?\\s*:?\\s*(\\d+(?:[.,]\\d+)?)\\s*/\\s*(\\d+(?:[.,]\\d+)?)" + UNIT);
    private static final Pattern REACH = Pattern.compile("(reach|alcance)\\s*:?\\s*(\\d+(?:[.,]\\d+)?)" + UNIT);
    private static final Pattern SINGLE_RANGE = Pattern.compile("(range|distancia)\\s*:?\\s*(\\d+(?:[.,]\\d+)?)" + UNIT);

    private static String norm(String s) {
        return s == null ? "" : MARKS.matcher(Normalizer.normalize(s, Normalizer.Form.NFD)).replaceAll("").toLowerCase(Locale.ROOT);
    }

    /** Numero do texto em pes (metros viram pes: 1,5 m = 5 pes). */
    private static double feet(String number, String unit) {
        double v = Double.parseDouble(number.replace(',', '.'));
        boolean meters = unit != null && unit.startsWith("m");
        return meters ? Math.round(v / 0.3) : v;
    }

    /** O alcance do ataque, ou null se nao der pra saber (magia sem alcance escrito, ataque de nome livre). */
    public static Range of(String name, String text) {
        String t = norm(text);
        Range fromTable = byName(norm(name));
        Matcher m = PAIR.matcher(t);
        while (m.find()) {
            // "1/2" de outra coisa nao conta: precisa da palavra "alcance/range" ou de uma unidade
            if (m.group(1) == null && m.group(4) == null) continue;
            double n = feet(m.group(2), m.group(4)), l = feet(m.group(3), m.group(4));
            if (n <= 0 || l < n) continue;
            Matcher r = REACH.matcher(t);
            double reach = 0;
            while (r.find()) {
                if (r.end() > m.start() && r.start() < m.end()) continue; // e o proprio "alcance 24/96"
                reach = feet(r.group(2), r.group(3));
            }
            boolean thrown = t.contains("thrown") || t.contains("arremess") || fromTable != null && fromTable.thrown();
            return new Range(thrown ? Math.max(5, reach) : reach, n, l, thrown);
        }
        Matcher r = REACH.matcher(t);
        while (r.find()) {
            if (t.startsWith("/", r.end())) continue;
            double v = feet(r.group(2), r.group(3));
            if (v <= 0) continue;
            // "alcance 18 m" de magia e distancia; "reach 10 ft" / "alcance 3 m" e corpo a corpo
            if (r.group(1).equals("alcance") && v > 15) return shot(v, v);
            return melee(v);
        }
        Matcher s = SINGLE_RANGE.matcher(t);
        while (s.find()) {
            double v = feet(s.group(2), s.group(3));
            if (v > 0) return shot(v, v);
        }
        return fromTable;
    }

    private static Range byName(String n) {
        if (n.isBlank()) return null;
        String text = " " + n.replace('-', ' ') + " ";
        for (Known k : TABLE) {
            for (String w : k.names()) {
                int i = text.indexOf(w.replace('-', ' '));
                while (i >= 0) {
                    int e = i + w.length();
                    boolean start = i == 0 || !Character.isLetter(text.charAt(i - 1));
                    boolean end = e >= text.length() || !Character.isLetter(text.charAt(e))
                            || text.charAt(e) == 's' && (e + 1 >= text.length() || !Character.isLetter(text.charAt(e + 1)));
                    if (start && end) return k.range();
                    i = text.indexOf(w, i + 1);
                }
            }
        }
        return null;
    }

    /** O que o alcance faz a {@code distance} pes. */
    public static Verdict judge(Range r, double distance) {
        if (r == null || !Double.isFinite(distance)) return Verdict.OK;
        String d = fmt(distance);
        if (!r.ranged()) {
            if (distance <= r.reach() + 0.01) return Verdict.OK;
            return new Verdict(false, true, "alvo a " + d + ", fora do alcance corpo a corpo (" + fmt(r.reach()) + ")");
        }
        if (r.thrown() && distance <= r.reach() + 0.01) return Verdict.OK;
        if (distance <= r.normal() + 0.01) return Verdict.OK;
        if (distance <= r.longRange() + 0.01) {
            return new Verdict(true, false, "alvo a " + d + ", além do alcance normal (" + fmt(r.normal()) + "): desvantagem");
        }
        return new Verdict(false, true, "alvo a " + d + ", além do alcance máximo (" + fmt(r.longRange()) + ")");
    }

    private static String fmt(double feet) {
        return com.vttcaseiro.view.Distances.feetAndMeters(feet);
    }

    /** Distancia em pes entre dois tokens do jeito da mesa: de casa a casa mais proxima (encostado = 5 pes), com altura. */
    public static double distance(SceneModel scene, TokenModel a, TokenModel b) {
        var g = scene.getGrid();
        double cell = g.getCellSize();
        double[] ca = center(a, cell), cb = center(b, cell);
        double[] pa = nearestCell(a, cell, cb), pb = nearestCell(b, cell, pa);
        pa = nearestCell(a, cell, pb);
        double fpc = g.getFeetPerCell() > 0 ? g.getFeetPerCell() : 5;
        double horizontal = g.cellsBetween(pa[0], pa[1], pb[0], pb[1]) * fpc;
        if (ca[0] == cb[0] && ca[1] == cb[1]) horizontal = 0;
        return com.vttcaseiro.vision.Perception.distanceFeet(horizontal, a, b);
    }

    private static double[] center(TokenModel t, double cell) {
        return new double[]{t.getX() + t.getWidthCells() * cell / 2, t.getY() + t.getHeightCells() * cell / 2};
    }

    /** Centro da casa do token mais perto do ponto (token grande ocupa varias casas). */
    private static double[] nearestCell(TokenModel t, double cell, double[] p) {
        double half = cell / 2;
        double minX = t.getX() + half, maxX = t.getX() + Math.max(half, t.getWidthCells() * cell - half);
        double minY = t.getY() + half, maxY = t.getY() + Math.max(half, t.getHeightCells() * cell - half);
        return new double[]{Math.max(minX, Math.min(maxX, p[0])), Math.max(minY, Math.min(maxY, p[1]))};
    }

    /**
     * O ataque de {@code attacker} contra os alvos: usa o mais longe (um so veredito por rolagem). Sem atacante, sem
     * alvo ou sem alcance conhecido: nada.
     */
    public static Verdict against(SceneModel scene, TokenModel attacker, List<TokenModel> targets, Range r) {
        if (scene == null || attacker == null || targets == null || targets.isEmpty() || r == null) return Verdict.OK;
        double far = -1;
        for (TokenModel t : targets) {
            if (t == null || t == attacker || t.getId() != null && t.getId().equals(attacker.getId())) continue;
            if (t.getFloor() != attacker.getFloor()) continue;
            far = Math.max(far, distance(scene, attacker, t));
        }
        return far < 0 ? Verdict.OK : judge(r, far);
    }
}
