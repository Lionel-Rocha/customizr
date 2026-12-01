package com.vttcaseiro.model;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * O que um personagem faz entre as aventuras (treinar, pesquisar, fabricar...): quantos dias leva, quantos ja foram,
 * quanto custa e o resultado. Fica na {@link Campaign}. O mestre decide o resultado; aqui nada e sorteado.
 */
public class DowntimeActivity {

    public static final String[] KINDS = {"Treino", "Pesquisa", "Fabricação", "Trabalho", "Descanso", "Outra"};
    public static final int MAX_DAYS = 3650;
    static final double MAX_COST = 10_000_000;

    /** Custo e tempo prontos das regras de fabricacao. */
    public record Craft(int days, double cost) {
    }

    /** Spell Scroll por nivel da magia (0 = cantrip), SRD 5.2.1. */
    private static final Craft[] SCROLLS = {new Craft(1, 15), new Craft(1, 25), new Craft(3, 100), new Craft(5, 150),
            new Craft(10, 1000), new Craft(25, 1500), new Craft(40, 10000), new Craft(50, 12500), new Craft(60, 15000),
            new Craft(120, 50000)};

    public String id = UUID.randomUUID().toString();
    public String character = "";
    public String kind = KINDS[0];
    public String title = "";
    private int days = 5;
    private int done;
    private double cost;
    /** O custo ja foi lancado no ouro do jogador. */
    public boolean paid;
    public boolean paused;
    public String description = "";
    public String result = "";
    public String gmNotes = "";
    public boolean visible = true;

    /** Item comum (SRD 5.2.1): material custa metade do preco (arredonda pra baixo), preco/10 dias divididos por quem ajuda. */
    public static Craft craftItem(double priceGp, int people) {
        double price = Double.isFinite(priceGp) ? Math.max(0, Math.min(MAX_COST, priceGp)) : 0;
        int base = (int) Math.max(1, Math.ceil(price / 10));
        return new Craft(Math.min(MAX_DAYS, (int) Math.ceil(base / (double) Math.max(1, people))), Math.floor(price / 2));
    }

    /** Potion of Healing (SRD 5.2.1). */
    public static Craft healingPotion() {
        return new Craft(1, 25);
    }

    public static Craft scroll(int spellLevel) {
        return SCROLLS[Math.max(0, Math.min(9, spellLevel))];
    }

    public int getDays() { return days; }

    public void setDays(int days) {
        this.days = Math.max(1, Math.min(MAX_DAYS, days));
        done = Math.min(done, this.days);
    }

    public int getDone() { return done; }
    public void setDone(int done) { this.done = Math.max(0, Math.min(days, done)); }
    public double getCost() { return cost; }
    public void setCost(double cost) { this.cost = Double.isFinite(cost) ? Math.max(0, Math.min(MAX_COST, cost)) : 0; }

    public boolean finished() { return done >= days; }

    public String progressText() {
        return done + "/" + days + (days == 1 ? " dia" : " dias") + (finished() ? " ✓" : paused ? " (parada)" : "");
    }

    /** Passa os dias em todas as que estao andando. @return as que terminaram agora */
    public static List<DowntimeActivity> pass(List<DowntimeActivity> all, int days) {
        List<DowntimeActivity> ended = new ArrayList<>();
        for (DowntimeActivity a : all) {
            if (a.paused || a.finished() || days <= 0) continue;
            a.setDone((int) Math.min(a.days, (long) a.done + days));
            if (a.finished()) ended.add(a);
        }
        return ended;
    }

    /** Lanca o custo no ouro do jogador (so no controle da Campanha, nao mexe na ficha). @return false se nao achou quem ou ja pagou */
    public boolean pay(Campaign campaign, String date) {
        if (paid || cost <= 0 || character.isBlank()) return false;
        String who = character.strip();
        List<Campaign.PlayerRecord> found = campaign.getPlayers().stream()
                .filter(p -> who.equalsIgnoreCase(p.character == null ? "" : p.character.strip())).toList();
        if (found.isEmpty()) {
            found = campaign.getPlayers().stream()
                    .filter(p -> who.equalsIgnoreCase(p.player == null ? "" : p.player.strip())).toList();
        }
        if (found.size() != 1) return false; // dois com o mesmo nome: o mestre lanca na mao
        found.get(0).gold.add(new Campaign.Entry(date, -cost, title.isBlank() ? kind : kind + ": " + title));
        paid = true;
        return true;
    }

    void sanitize() {
        if (id == null || id.isBlank() || id.length() > 80) id = UUID.randomUUID().toString();
        character = clip(character, 80);
        title = clip(title, 120);
        kind = kind == null || !List.of(KINDS).contains(kind) ? "Outra" : kind;
        setDays(days);
        setDone(done);
        setCost(cost);
        description = clip(description, Campaign.MAX_TEXT);
        result = clip(result, Campaign.MAX_TEXT);
        gmNotes = clip(gmNotes, Campaign.MAX_TEXT);
    }

    private static String clip(String s, int max) {
        return s == null ? "" : s.length() > max ? s.substring(0, max) : s;
    }
}
