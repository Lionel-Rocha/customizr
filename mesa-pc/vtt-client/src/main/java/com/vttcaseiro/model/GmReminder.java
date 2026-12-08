package com.vttcaseiro.model;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Lembrete do mestre: "na rodada 3 chegam os reforcos" ou "daqui a 40 min, pausa pro lanche". So o mestre ve; avisa
 * uma vez e fica marcado como feito.
 */
public class GmReminder {
    public static final int MAX_TEXT = 300;

    private String id = UUID.randomUUID().toString();
    private String text = "";
    /** Rodada do combate em que avisa (null = lembrete de tempo). */
    private Integer round;
    /** Hora (milissegundos) em que avisa (null = lembrete de rodada). */
    private Long dueAt;
    private boolean done;

    public GmReminder() {
    }

    public static GmReminder atRound(String text, int round) {
        GmReminder r = new GmReminder();
        r.setText(text);
        r.round = Math.max(1, round);
        return r;
    }

    public static GmReminder inMinutes(String text, int minutes, long now) {
        GmReminder r = new GmReminder();
        r.setText(text);
        r.dueAt = now + Math.max(1, minutes) * 60_000L;
        return r;
    }

    public String getId() { return id; }
    public String getText() { return text == null ? "" : text; }
    public void setText(String text) {
        String t = text == null ? "" : text.strip();
        this.text = t.length() > MAX_TEXT ? t.substring(0, MAX_TEXT) : t;
    }
    public Integer getRound() { return round; }
    public Long getDueAt() { return dueAt; }
    public boolean isDone() { return done; }
    public void setDone(boolean done) { this.done = done; }

    public boolean isByRound() {
        return round != null;
    }

    /**
     * Os que vencem agora (e ainda nao avisaram): de rodada, so com combate rolando e na rodada certa ou depois; de
     * tempo, quando passou da hora.
     */
    public static List<GmReminder> due(List<GmReminder> all, boolean combatActive, int round, long now) {
        List<GmReminder> out = new ArrayList<>();
        if (all == null) return out;
        for (GmReminder r : all) {
            if (r == null || r.done) continue;
            if (r.round != null ? combatActive && round >= r.round : r.dueAt != null && now >= r.dueAt) out.add(r);
        }
        return out;
    }
}
