package com.vttcaseiro.model;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Mapa de relacoes da {@link Campaign}: quem (personagens, PdMs e faccoes) se liga a quem, e onde cada um fica no
 * desenho. Cada ligacao comeca escondida; pros jogadores so vai a visivel com as duas pontas visiveis.
 */
public class RelationMap {

    public enum Kind { PLAYER, NPC, FACTION }

    public enum Tone { GOOD, NEUTRAL, BAD }

    /** Tamanho do desenho (as posicoes ficam dentro dele). */
    public static final double WIDTH = 1100;
    public static final double HEIGHT = 700;
    static final int MAX_LINKS = 1000;

    /** Alguem no mapa. Vem dos jogadores, PdMs e faccoes da campanha (nada e copiado). */
    public record Person(String id, String name, Kind kind) {
    }

    public static class Link {
        public String id = UUID.randomUUID().toString();
        public String from;
        public String to;
        public String label = "";
        public Tone tone = Tone.NEUTRAL;
        public boolean visible;
    }

    public static class Spot {
        public double x;
        public double y;

        public Spot() {
        }

        public Spot(double x, double y) {
            this.x = x;
            this.y = y;
        }
    }

    private List<Link> links = new ArrayList<>();
    private Map<String, Spot> spots = new HashMap<>();

    public List<Link> getLinks() { return links == null ? links = new ArrayList<>() : links; }

    private Map<String, Spot> spots() { return spots == null ? spots = new HashMap<>() : spots; }

    /** Todos que podem aparecer, pelo id. */
    public static Map<String, Person> people(Campaign c) {
        Map<String, Person> out = new LinkedHashMap<>();
        for (Campaign.PlayerRecord p : c.getPlayers()) {
            add(out, p.id, p.character == null || p.character.isBlank() ? p.player : p.character, Kind.PLAYER);
        }
        for (Campaign.Faction f : c.getFactions()) add(out, f.id, f.name, Kind.FACTION);
        for (Campaign.Npc n : c.getNpcs()) add(out, n.id, n.name, Kind.NPC);
        return out;
    }

    private static void add(Map<String, Person> out, String id, String name, Kind kind) {
        if (id != null) out.putIfAbsent(id, new Person(id, name == null || name.isBlank() ? "(sem nome)" : name, kind));
    }

    /** PdM ligado a faccao escrita nele (so quando a faccao existe com esse nome). */
    public static List<Link> memberships(Campaign c) {
        List<Link> out = new ArrayList<>();
        for (Campaign.Npc n : c.getNpcs()) {
            if (n.id == null || n.faction == null || n.faction.isBlank()) continue;
            for (Campaign.Faction f : c.getFactions()) {
                if (f.id == null || f.name == null || !f.name.strip().equalsIgnoreCase(n.faction.strip())) continue;
                Link l = new Link();
                l.from = n.id;
                l.to = f.id;
                l.label = "faz parte";
                out.add(l);
                break;
            }
        }
        return out;
    }

    /** @return null se nao da pra ligar (a mesma pessoa, ninguem ou mapa cheio) */
    public Link connect(String from, String to, String label, Tone tone) {
        if (from == null || to == null || from.equals(to) || getLinks().size() >= MAX_LINKS) return null;
        Link l = new Link();
        l.from = from;
        l.to = to;
        l.label = clip(label).strip();
        l.tone = tone == null ? Tone.NEUTRAL : tone;
        getLinks().add(l);
        return l;
    }

    public void place(String id, double x, double y) {
        if (id != null) spots().put(id, new Spot(inside(x, WIDTH), inside(y, HEIGHT)));
    }

    /** Onde cada um fica: o lugar escolhido, ou em volta do centro (faccoes no meio). */
    public Map<String, Spot> layout(Map<String, Person> people) {
        Map<String, Spot> out = new HashMap<>();
        List<Person> inner = people.values().stream().filter(p -> p.kind() == Kind.FACTION).toList();
        List<Person> outer = people.values().stream().filter(p -> p.kind() != Kind.FACTION).toList();
        ring(out, inner, WIDTH * 0.2, HEIGHT * 0.17);
        ring(out, outer, WIDTH * 0.41, HEIGHT * 0.41);
        for (String id : people.keySet()) if (spots().get(id) != null) out.put(id, spots().get(id));
        return out;
    }

    private static void ring(Map<String, Spot> out, List<Person> list, double rx, double ry) {
        for (int i = 0; i < list.size(); i++) {
            double a = 2 * Math.PI * i / list.size() - Math.PI / 2;
            out.put(list.get(i).id(), new Spot(WIDTH / 2 + rx * Math.cos(a), HEIGHT / 2 + ry * Math.sin(a)));
        }
    }

    /** So o que liga quem os jogadores conhecem ({@code ids}) e que o mestre mostrou. */
    void hideSecrets(Set<String> ids) {
        getLinks().removeIf(l -> !l.visible || !ids.contains(l.from) || !ids.contains(l.to));
        spots().keySet().retainAll(ids);
    }

    /** Conserta o que veio estranho e tira o que aponta pra quem foi apagado. */
    void sanitize(Set<String> ids) {
        getLinks().removeIf(l -> l == null || l.from == null || l.from.equals(l.to) || !ids.contains(l.from) || !ids.contains(l.to));
        while (links.size() > MAX_LINKS) links.remove(links.size() - 1);
        for (Link l : links) {
            if (l.id == null || l.id.isBlank() || l.id.length() > 80) l.id = UUID.randomUUID().toString();
            l.label = clip(l.label);
            if (l.tone == null) l.tone = Tone.NEUTRAL;
        }
        spots().keySet().retainAll(ids);
        spots().values().removeIf(java.util.Objects::isNull);
        for (Spot s : spots().values()) {
            s.x = inside(s.x, WIDTH);
            s.y = inside(s.y, HEIGHT);
        }
    }

    private static double inside(double v, double max) {
        return Double.isFinite(v) ? Math.max(0, Math.min(max, v)) : max / 2;
    }

    private static String clip(String s) {
        return s == null ? "" : s.length() > 80 ? s.substring(0, 80) : s;
    }
}
