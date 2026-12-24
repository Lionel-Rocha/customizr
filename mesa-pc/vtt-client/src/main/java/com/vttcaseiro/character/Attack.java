package com.vttcaseiro.character;

/**
 * Uma linha de ataque na ficha ("Espada longa", "+5 pra acertar",
 * "1d8+3 cortante"). De proposito tudo e texto livre em vez de campos
 * numericos separados (bonus de ataque, dado de dano, tipo de dano) --
 * isso casa com o que a ficha oficial de 2024 mostra (uma linha de texto
 * por ataque) e evita ter que modelar toda combinacao possivel de arma,
 * magia e bonus condicional antes de ter uma tela pra editar isso.
 */
public class Attack {
    private String name = "";
    private String attackBonusOrDc = "";
    private String damageAndType = "";
    private String notes = "";
    /** Dano a mais de outro tipo na mesma arma ("+ 2d6 gelo"): cada um rola e cai no alvo com o tipo dele. */
    private java.util.List<ExtraDamage> extraDamage = new java.util.ArrayList<>();

    /** Um dano extra: dados ("2d6", "1d4+1") e o tipo ("gelo", "fogo"). */
    public static class ExtraDamage {
        private String dice = "";
        private String type = "";

        public ExtraDamage() {
        }

        public ExtraDamage(String dice, String type) {
            this.dice = dice == null ? "" : dice;
            this.type = type == null ? "" : type;
        }

        public String getDice() { return dice == null ? "" : dice; }
        public void setDice(String dice) { this.dice = dice; }
        public String getType() { return type == null ? "" : type; }
        public void setType(String type) { this.type = type; }

        /** "2d6 gelo". */
        public String text() {
            return (getDice().strip() + " " + getType().strip()).strip();
        }
    }

    /** Uma parte do dano pronta pra rolar: a expressao e o texto que vai no rotulo (ali o tipo e lido). */
    public record DamagePart(String expression, String text) {
    }

    public Attack() {
    }

    public Attack(String name, String attackBonusOrDc, String damageAndType, String notes) {
        this.name = name;
        this.attackBonusOrDc = attackBonusOrDc;
        this.damageAndType = damageAndType;
        this.notes = notes;
    }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getAttackBonusOrDc() { return attackBonusOrDc; }
    public void setAttackBonusOrDc(String attackBonusOrDc) { this.attackBonusOrDc = attackBonusOrDc; }

    public String getDamageAndType() { return damageAndType; }
    public void setDamageAndType(String damageAndType) { this.damageAndType = damageAndType; }

    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }

    public java.util.List<ExtraDamage> getExtraDamage() {
        if (extraDamage == null) extraDamage = new java.util.ArrayList<>();
        return extraDamage;
    }

    public void setExtraDamage(java.util.List<ExtraDamage> list) {
        extraDamage = list == null ? new java.util.ArrayList<>() : new java.util.ArrayList<>(list);
    }

    private static final java.util.regex.Pattern BONUS_PATTERN =
            java.util.regex.Pattern.compile("^\\s*([+-]\\s*\\d+)\\s*$");
    private static final java.util.regex.Pattern DICE_EXPR_PATTERN =
            java.util.regex.Pattern.compile("\\d*d\\d+(\\s*[+-]\\s*(\\d*d\\d+|\\d+))*");

    /**
     * O bonus de ataque, se o campo for um numero tipo "+5" ou "-1" (o
     * caso comum). Vazio se o campo for uma CD ("CD 13") ou texto livre --
     * ai a ficha nao oferece rolar o d20, so o dano.
     */
    public java.util.OptionalInt attackBonus() {
        if (attackBonusOrDc == null) return java.util.OptionalInt.empty();
        java.util.regex.Matcher m = BONUS_PATTERN.matcher(attackBonusOrDc);
        if (!m.matches()) return java.util.OptionalInt.empty();
        return java.util.OptionalInt.of(Integer.parseInt(m.group(1).replaceAll("\\s+", "")));
    }

    /**
     * A primeira expressao de dados dentro do texto de dano ("1d8+3
     * cortante" vira "1d8+3"), pronta pro DiceRoller. Vazio se nao tiver
     * nenhum dado no texto.
     */
    public java.util.Optional<String> damageExpression() {
        if (damageAndType == null) return java.util.Optional.empty();
        java.util.regex.Matcher m = DICE_EXPR_PATTERN.matcher(damageAndType);
        return m.find() ? java.util.Optional.of(m.group().replaceAll("\\s+", "")) : java.util.Optional.empty();
    }

    /** Os danos extras que tem dados de verdade ("2d6", "1d4+1"); os vazios ou so com texto ficam de fora. */
    public java.util.List<ExtraDamage> rollableExtras() {
        java.util.List<ExtraDamage> out = new java.util.ArrayList<>();
        for (ExtraDamage x : getExtraDamage()) {
            if (x != null && DICE_EXPR_PATTERN.matcher(x.getDice().strip()).matches()) out.add(x);
        }
        return out;
    }

    /** O dano da arma e cada dano extra, nesta ordem. Vazio = nada pra rolar. */
    public java.util.List<DamagePart> damageParts() {
        java.util.List<DamagePart> parts = new java.util.ArrayList<>();
        damageExpression().ifPresent(e -> parts.add(new DamagePart(e, getDamageAndType().strip())));
        for (ExtraDamage x : rollableExtras()) parts.add(new DamagePart(x.getDice().replaceAll("\\s+", ""), x.text()));
        return parts;
    }

    /** "3d8+3 cortante + 2d6 gelo": o dano inteiro como texto (tabela, chat, PDF). */
    public String damageSummary() {
        StringBuilder sb = new StringBuilder(getDamageAndType() == null ? "" : getDamageAndType().strip());
        for (ExtraDamage x : getExtraDamage()) {
            if (x == null || x.text().isEmpty()) continue;
            sb.append(sb.length() == 0 ? "" : " + ").append(x.text());
        }
        return sb.toString();
    }
}
