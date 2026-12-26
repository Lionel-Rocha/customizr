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
    /**
     * Calculo automatico: o atributo do ataque (nome do {@link Ability}) ou null = bonus digitado a mao. Com atributo,
     * o bonus (ou a CD) e o modificador do dano sao refeitos quando o atributo ou a proficiencia mudam.
     */
    private String ability;
    private boolean proficient = true;
    /** true = efeito com CD (8 + atributo + proficiencia + extra) em vez de bonus pra acertar. */
    private boolean saveDc;
    /** Salvaguarda que o alvo faz quando e CD ("DES", "CON"...). */
    private String saveAbility;
    /** Bonus a mais pra acertar ou na CD (arma +1, foco arcano, bencao...). */
    private int extraBonus;
    private boolean abilityOnDamage = true;
    /** Modificador fixo a mais no dano (arma +1, Furia...). */
    private int extraDamageBonus;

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

    public Ability getAbility() {
        if (ability == null || ability.isBlank()) return null;
        try {
            return Ability.valueOf(ability);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
    public void setAbility(Ability a) { this.ability = a == null ? null : a.name(); }
    public boolean isProficient() { return proficient; }
    public void setProficient(boolean proficient) { this.proficient = proficient; }
    public boolean isSaveDc() { return saveDc; }
    public void setSaveDc(boolean saveDc) { this.saveDc = saveDc; }
    public String getSaveAbility() { return saveAbility == null || saveAbility.isBlank() ? null : saveAbility.strip(); }
    public void setSaveAbility(String saveAbility) { this.saveAbility = saveAbility; }
    public int getExtraBonus() { return Math.max(-20, Math.min(20, extraBonus)); }
    public void setExtraBonus(int extraBonus) { this.extraBonus = extraBonus; }
    public boolean isAbilityOnDamage() { return abilityOnDamage; }
    public void setAbilityOnDamage(boolean abilityOnDamage) { this.abilityOnDamage = abilityOnDamage; }
    public int getExtraDamageBonus() { return Math.max(-20, Math.min(20, extraDamageBonus)); }
    public void setExtraDamageBonus(int extraDamageBonus) { this.extraDamageBonus = extraDamageBonus; }

    /** O bonus ("+7") ou a CD ("CD 15 DES") que sai do atributo, da proficiencia e do extra. */
    public static String autoBonusText(int abilityModifier, int proficiency, boolean proficient, boolean saveDc,
                                       String saveAbility, int extraBonus) {
        int prof = saveDc || proficient ? proficiency : 0; // CD de efeito sempre conta a proficiencia
        if (saveDc) {
            String save = saveAbility == null || saveAbility.isBlank() ? "" : " " + saveAbility.strip();
            return "CD " + (8 + abilityModifier + prof + extraBonus) + save;
        }
        int v = abilityModifier + prof + extraBonus;
        return v >= 0 ? "+" + v : String.valueOf(v);
    }

    /**
     * Refaz o bonus/CD e o modificador do dano com o atributo e a proficiencia de agora. Nao faz nada (false) se o
     * ataque nao tem atributo escolhido (bonus digitado).
     */
    public boolean recompute(java.util.function.ToIntFunction<Ability> abilityModifier, int proficiency) {
        Ability a = getAbility();
        if (a == null) return false;
        int mod = abilityModifier.applyAsInt(a);
        setAttackBonusOrDc(autoBonusText(mod, proficiency, proficient, saveDc, getSaveAbility(), getExtraBonus()));
        int dmg = (abilityOnDamage ? mod : 0) + getExtraDamageBonus();
        if (damageAndType != null && !damageAndType.isBlank()) setDamageAndType(withDamageModifier(damageAndType, dmg));
        return true;
    }

    /**
     * Troca o modificador fixo do dano: "1d8+2 cortante" com +4 vira "1d8+4 cortante"; "2d6 fogo" vira "2d6+4 fogo".
     * Os dados e o tipo ficam como estao; texto sem dados volta igual.
     */
    public static String withDamageModifier(String damage, int modifier) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^((?:\\d*d\\d+)(?:\\s*\\+\\s*\\d*d\\d+)*)(\\s*[+-]\\s*\\d+)?(.*)$")
                .matcher(damage == null ? "" : damage.trim());
        if (!m.matches()) return damage;
        String mod = modifier == 0 ? "" : (modifier > 0 ? "+" + modifier : String.valueOf(modifier));
        return m.group(1).replaceAll("\\s+", "") + mod + m.group(3);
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
