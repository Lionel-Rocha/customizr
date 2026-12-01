package com.vttcaseiro.model;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Progresso que a mesa acompanha: um relogio (circulo em partes: "o ritual termina em 6") ou um desafio em grupo
 * (tantos sucessos antes de tantas falhas: fuga, negociacao, perseguicao). Fica na {@link Campaign}.
 */
public class ProgressTracker {

    public enum Kind { CLOCK, CHALLENGE }

    public enum State { RUNNING, DONE, WON, LOST }

    public static final int MIN_PARTS = 2;
    public static final int MAX_PARTS = 12;
    public static final int MAX_LIMIT = 20;
    static final int MAX_RESULTS = 2 * MAX_LIMIT;
    static final int MAX_NAME = 80;

    /** Uma tentativa no desafio: quem, se conseguiu e como ("escalou o muro"). */
    public static class Result {
        public String who = "";
        public boolean success;
        public String note = "";

        public Result() {
        }

        public Result(String who, boolean success, String note) {
            this.who = who;
            this.success = success;
            this.note = note;
        }
    }

    public String id = UUID.randomUUID().toString();
    private String name = "";
    private Kind kind = Kind.CLOCK;
    /** Ameaca (vermelho) em vez de objetivo. */
    public boolean danger;
    private int parts = 6;
    private int filled;
    private int goal = 3;
    private int failLimit = 3;
    /** CD sugerida; 0 = sem CD. */
    private int dc;
    public boolean dcVisible;
    private List<Result> results = new ArrayList<>();
    private String description = "";
    private String gmNotes = "";
    /** So aparece pros jogadores quando o mestre libera. */
    public boolean visible;
    /** Aparece tambem por cima do mapa. */
    public boolean onMap = true;

    public ProgressTracker() {
    }

    public ProgressTracker(Kind kind, String name) {
        this.kind = kind;
        setName(name);
    }

    public Kind getKind() { return kind; }
    public String getName() { return name; }
    public void setName(String name) { this.name = clip(name, MAX_NAME); }
    public String getDescription() { return description; }
    public void setDescription(String d) { this.description = clip(d, Campaign.MAX_TEXT); }
    public String getGmNotes() { return gmNotes; }
    public void setGmNotes(String n) { this.gmNotes = clip(n, Campaign.MAX_TEXT); }
    public int getDc() { return dc; }
    public void setDc(int dc) { this.dc = range(dc, 0, 40); }

    // ------------------------------------------------------------------ relogio

    public int getParts() { return parts; }

    public void setParts(int parts) {
        this.parts = range(parts, MIN_PARTS, MAX_PARTS);
        filled = Math.min(filled, this.parts);
    }

    public int getFilled() { return filled; }

    /** Avanca (ou volta, com numero negativo). @return mudou? */
    public boolean advance(int amount) {
        if (kind != Kind.CLOCK) return false;
        int before = filled;
        filled = range(filled + range(amount, -MAX_PARTS, MAX_PARTS), 0, parts);
        return filled != before;
    }

    // ------------------------------------------------------------------ desafio

    public int getGoal() { return goal; }
    public void setGoal(int goal) { this.goal = range(goal, 1, MAX_LIMIT); }
    public int getFailLimit() { return failLimit; }
    public void setFailLimit(int limit) { this.failLimit = range(limit, 1, MAX_LIMIT); }

    public List<Result> getResults() { return List.copyOf(results); }

    public int successes() { return (int) results.stream().filter(r -> r.success).count(); }

    public int failures() { return results.size() - successes(); }

    /** @return false se o desafio ja acabou */
    public boolean addResult(String who, boolean success, String note) {
        if (kind != Kind.CHALLENGE || state() != State.RUNNING || results.size() >= MAX_RESULTS) return false;
        results.add(new Result(clip(who, MAX_NAME).strip(), success, clip(note, 200).strip()));
        return true;
    }

    /** Tira a ultima tentativa. */
    public boolean undoResult() {
        if (results.isEmpty()) return false;
        results.remove(results.size() - 1);
        return true;
    }

    // ------------------------------------------------------------------ os dois

    public State state() {
        if (kind == Kind.CLOCK) return filled >= parts ? State.DONE : State.RUNNING;
        int ok = 0, bad = 0;
        for (Result r : results) { // vale o limite que chegou primeiro (o mestre pode ter mudado os numeros depois)
            if (r.success && ++ok >= goal) return State.WON;
            if (!r.success && ++bad >= failLimit) return State.LOST;
        }
        return State.RUNNING;
    }

    public void reset() {
        filled = 0;
        results.clear();
    }

    /** "3 de 6", "2 de 3 sucessos, 1 de 3 falhas". */
    public String progressText() {
        return kind == Kind.CLOCK ? filled + " de " + parts
                : successes() + " de " + goal + " sucessos, " + failures() + " de " + failLimit + " falhas";
    }

    public String stateText() {
        return switch (state()) {
            case RUNNING -> "";
            case DONE -> "Completo";
            case WON -> "O grupo conseguiu";
            case LOST -> "O grupo falhou";
        };
    }

    /** Tira o que so o mestre pode ver (a copia que vai pros jogadores). */
    void hideSecrets() {
        gmNotes = "";
        if (!dcVisible) dc = 0;
    }

    /** Conserta o que veio estranho do arquivo ou da rede. */
    void sanitize() {
        if (id == null || id.isBlank() || id.length() > 80) id = UUID.randomUUID().toString();
        if (kind == null) kind = Kind.CLOCK;
        setName(name);
        setDescription(description);
        setGmNotes(gmNotes);
        parts = range(parts, MIN_PARTS, MAX_PARTS);
        filled = range(filled, 0, parts);
        setGoal(goal);
        setFailLimit(failLimit);
        setDc(dc);
        results = results == null ? new ArrayList<>() : new ArrayList<>(results);
        results.removeIf(java.util.Objects::isNull);
        while (results.size() > MAX_RESULTS) results.remove(results.size() - 1);
        for (Result r : results) {
            r.who = clip(r.who, MAX_NAME);
            r.note = clip(r.note, 200);
        }
    }

    private static int range(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private static String clip(String s, int max) {
        return s == null ? "" : s.length() > max ? s.substring(0, max) : s;
    }
}
