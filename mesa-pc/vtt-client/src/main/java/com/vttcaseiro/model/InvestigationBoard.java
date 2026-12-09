package com.vttcaseiro.model;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Quadro de investigacao dos jogadores: pistas (cartoes com texto, cor e, se quiser, uma pagina do Diario) pregadas
 * num mural e ligadas por fios. E do grupo: qualquer jogador (e o mestre) mexe; espectador so olha. Cada mudanca
 * viaja como uma {@link Op} pequena, entao duas pessoas mexendo ao mesmo tempo nao apagam o trabalho uma da outra.
 */
public class InvestigationBoard {
    public static final int MAX_CARDS = 150;
    public static final int MAX_LINKS = 300;
    public static final int MAX_TEXT = 600;
    public static final int MAX_LABEL = 60;
    public static final double LIMIT = 20000;
    /** Cores dos cartoes (papel amarelo, rosa, azul, verde, branco). */
    public static final List<String> COLORS = List.of("#f6e7a6", "#f4c2c2", "#bcd8f2", "#c8e6b8", "#f2efe8");

    public static class Card {
        public String id = UUID.randomUUID().toString();
        public double x;
        public double y;
        public String text = "";
        public String color = COLORS.get(0);
        /** Pagina do Diario pregada aqui (abre com clique duplo); null = so o texto. */
        public String handoutId;
        public String author;
    }

    public static class Link {
        public String id = UUID.randomUUID().toString();
        public String from;
        public String to;
        public String label = "";
        public String author;
    }

    /** Uma mudanca: "card" (cria/edita/move), "card_remove", "link" (cria/edita), "link_remove". */
    public static class Op {
        public String type;
        public Card card;
        public Link link;
        public String id;

        public static Op card(Card c) {
            Op o = new Op();
            o.type = "card";
            o.card = c;
            return o;
        }

        public static Op removeCard(String id) {
            Op o = new Op();
            o.type = "card_remove";
            o.id = id;
            return o;
        }

        public static Op link(Link l) {
            Op o = new Op();
            o.type = "link";
            o.link = l;
            return o;
        }

        public static Op removeLink(String id) {
            Op o = new Op();
            o.type = "link_remove";
            o.id = id;
            return o;
        }
    }

    private List<Card> cards = new ArrayList<>();
    private List<Link> links = new ArrayList<>();

    public List<Card> getCards() {
        if (cards == null) cards = new ArrayList<>();
        return cards;
    }

    public List<Link> getLinks() {
        if (links == null) links = new ArrayList<>();
        return links;
    }

    public Card findCard(String id) {
        if (id == null) return null;
        for (Card c : getCards()) if (id.equals(c.id)) return c;
        return null;
    }

    public Link findLink(String id) {
        if (id == null) return null;
        for (Link l : getLinks()) if (id.equals(l.id)) return l;
        return null;
    }

    private static boolean validId(String id) {
        return id != null && !id.isBlank() && id.length() <= 64;
    }

    private static String cut(String s, int max) {
        if (s == null) return "";
        String t = s.strip();
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static double clamp(double v) {
        return Double.isFinite(v) ? Math.max(-LIMIT, Math.min(LIMIT, v)) : 0;
    }

    /**
     * Aplica a mudanca (com limites). {@code author}: quem mandou (fica no cartao/fio novo). Devolve true se mudou
     * alguma coisa; a op fica limpa (pronta pra repassar).
     */
    public boolean apply(Op op, String author) {
        if (op == null || op.type == null) return false;
        switch (op.type) {
            case "card" -> {
                Card in = op.card;
                if (in == null || !validId(in.id)) return false;
                in.text = cut(in.text, MAX_TEXT);
                in.color = COLORS.contains(in.color) ? in.color : COLORS.get(0);
                in.x = clamp(in.x);
                in.y = clamp(in.y);
                in.handoutId = validId(in.handoutId) ? in.handoutId : null;
                Card old = findCard(in.id);
                if (old == null) {
                    if (getCards().size() >= MAX_CARDS) return false;
                    in.author = cut(author == null ? in.author : author, 40);
                    getCards().add(in);
                } else {
                    in.author = old.author;
                    old.x = in.x;
                    old.y = in.y;
                    old.text = in.text;
                    old.color = in.color;
                    old.handoutId = in.handoutId;
                }
                return true;
            }
            case "card_remove" -> {
                Card c = findCard(op.id);
                if (c == null) return false;
                getCards().remove(c);
                getLinks().removeIf(l -> c.id.equals(l.from) || c.id.equals(l.to));
                return true;
            }
            case "link" -> {
                Link in = op.link;
                if (in == null || !validId(in.id) || findCard(in.from) == null || findCard(in.to) == null
                        || in.from.equals(in.to)) return false;
                in.label = cut(in.label, MAX_LABEL);
                Link old = findLink(in.id);
                if (old == null) {
                    for (Link l : getLinks()) {
                        boolean same = (l.from.equals(in.from) && l.to.equals(in.to)) || (l.from.equals(in.to) && l.to.equals(in.from));
                        if (same) return false; // ja ligados
                    }
                    if (getLinks().size() >= MAX_LINKS) return false;
                    in.author = cut(author == null ? in.author : author, 40);
                    getLinks().add(in);
                } else {
                    in.author = old.author;
                    old.label = in.label;
                }
                return true;
            }
            case "link_remove" -> {
                Link l = findLink(op.id);
                return l != null && getLinks().remove(l);
            }
            default -> {
                return false;
            }
        }
    }

    /** Limpa um quadro inteiro que veio de fora (arquivo ou rede). */
    public InvestigationBoard sanitize() {
        InvestigationBoard clean = new InvestigationBoard();
        for (Card c : getCards()) if (c != null) clean.apply(Op.card(c), c.author);
        for (Link l : getLinks()) if (l != null) clean.apply(Op.link(l), l.author);
        return clean;
    }
}
