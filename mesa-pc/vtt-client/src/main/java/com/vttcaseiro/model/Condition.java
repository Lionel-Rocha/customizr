package com.vttcaseiro.model;

/**
 * As condicoes (status effects) do D&D 5e que o VTT sabe marcar num token
 * (ver TokenModel.conditions e view.TokenNode -- os selinhos coloridos em
 * cima do token). Nao e um texto livre de proposito: cada uma tem uma
 * abreviacao de 2 letras fixa (pro selinho no token, que precisa ser
 * pequeno) e uma cor, igual Roll20/Foundry fazem. O nome do enum (ex.:
 * "POISONED") e o que fica salvo em TokenModel.conditions -- o texto em
 * portugues (label()) pode mudar sem quebrar saves antigos.
 * <p>
 * Exaustao nao tem nivel aqui (so "tem ou nao tem") -- o 5e 2024 tem 6
 * niveis com efeitos acumulativos, mas isso e complexo o bastante pra
 * merecer sua propria tela depois (ver HANDOFF.md).
 */
public enum Condition {
    BLINDED("Cego", "CG", "#5B6B7A"),
    CHARMED("Enfeitiçado", "EF", "#C77DD4"),
    DEAFENED("Surdo", "SD", "#8C8C8C"),
    EXHAUSTION("Exausto", "EX", "#7A5230"),
    FRIGHTENED("Assustado", "AS", "#6E4FA8"),
    GRAPPLED("Agarrado", "AG", "#B5651D"),
    INCAPACITATED("Incapacitado", "IN", "#9A4F4F"),
    INVISIBLE("Invisível", "IV", "#4F8FA8"),
    PARALYZED("Paralisado", "PR", "#D9544C"),
    PETRIFIED("Petrificado", "PT", "#707070"),
    POISONED("Envenenado", "PO", "#4E9A4E"),
    PRONE("Caído", "CD", "#C9802A"),
    RESTRAINED("Restringido", "RS", "#A85C32"),
    STUNNED("Atordoado", "AT", "#E0963C"),
    UNCONSCIOUS("Inconsciente", "UC", "#2E2E2E");

    private final String label;
    private final String abbreviation;
    private final String colorHex;

    Condition(String label, String abbreviation, String colorHex) {
        this.label = label;
        this.abbreviation = abbreviation;
        this.colorHex = colorHex;
    }

    public String label() { return label; }
    public String abbreviation() { return abbreviation; }
    public String colorHex() { return colorHex; }

    /** Nome original do jogo, em ingles ("Poisoned"). */
    public String englishName() {
        return name().charAt(0) + name().substring(1).toLowerCase(java.util.Locale.ROOT);
    }

    /** "Poisoned (Envenenado)". */
    public String title() {
        return englishName() + " (" + label + ")";
    }

    /** O que a condicao faz, resumido com palavras nossas (regras 2024 / SRD 5.2.1). */
    public String rules() {
        return switch (this) {
            case BLINDED -> "Não enxerga: falha em testes que dependem da visão. Ataques contra ele têm vantagem; "
                    + "os ataques dele têm desvantagem.";
            case CHARMED -> "Não pode atacar quem o enfeitiçou nem mirá-lo com efeitos nocivos. Quem enfeitiçou tem "
                    + "vantagem nos testes de interação social com ele.";
            case DEAFENED -> "Não ouve: falha em testes que dependem da audição.";
            case EXHAUSTION -> "Cada nível: -2 em todo teste de d20 e -1,5 m de deslocamento. No nível 6, morre. "
                    + "Um descanso longo tira 1 nível.";
            case FRIGHTENED -> "Desvantagem em testes de atributo e ataques enquanto vê a fonte do medo. Não pode "
                    + "chegar mais perto dela por vontade própria.";
            case GRAPPLED -> "Deslocamento 0. Desvantagem nos ataques contra quem não for quem o agarra. Quem agarra "
                    + "pode arrastá-lo (gasta deslocamento extra).";
            case INCAPACITATED -> "Não faz ações, ações bônus nem reações, não fala e perde a concentração. "
                    + "Rola a iniciativa com desvantagem.";
            case INVISIBLE -> "Vantagem na iniciativa. Não é afetado por efeitos que precisam vê-lo. Ataques contra "
                    + "ele têm desvantagem; os dele têm vantagem (a não ser que o outro o veja de algum jeito).";
            case PARALYZED -> "Incapacitado e com deslocamento 0. Falha nas salvaguardas de FOR e DES. Ataques contra "
                    + "ele têm vantagem, e acerto de quem está a até 1,5 m é crítico.";
            case PETRIFIED -> "Vira pedra (ou outra matéria): incapacitado, deslocamento 0, falha nas salvaguardas de "
                    + "FOR e DES, ataques contra ele têm vantagem. Resistência a todo dano e imune a veneno.";
            case POISONED -> "Desvantagem em jogadas de ataque e testes de atributo.";
            case PRONE -> "Só rasteja ou se levanta (gasta metade do deslocamento). Desvantagem nos ataques. Ataque "
                    + "contra ele a até 1,5 m tem vantagem; de mais longe, desvantagem.";
            case RESTRAINED -> "Deslocamento 0. Ataques contra ele têm vantagem; os dele têm desvantagem. "
                    + "Desvantagem nas salvaguardas de DES.";
            case STUNNED -> "Incapacitado. Falha nas salvaguardas de FOR e DES. Ataques contra ele têm vantagem.";
            case UNCONSCIOUS -> "Incapacitado e caído (Prone), larga o que segura, deslocamento 0, não percebe nada em "
                    + "volta. Falha nas salvaguardas de FOR e DES; ataques contra ele têm vantagem, e acerto de quem "
                    + "está a até 1,5 m é crítico.";
        };
    }

    /** Texto do balaozinho: titulo e regra. */
    public String tooltip() {
        return title() + "\n" + rules();
    }
}
