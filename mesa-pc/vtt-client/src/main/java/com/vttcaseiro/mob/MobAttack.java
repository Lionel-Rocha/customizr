package com.vttcaseiro.mob;

import java.util.Optional;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Le o texto de uma acao de monstro (ja renderizado, ex.: "Ataque corpo a
 * corpo: +4, reach 5 ft. Acerto: 5 (1d6 + 2) Slashing damage") e tira o
 * que da pra rolar: bonus de ataque, dano principal e CD de salvaguarda.
 * Funciona com o texto 2014 ("+4 to hit") e 2024 ("Attack Roll: +4").
 */
public final class MobAttack {

    private static final Pattern BONUS = Pattern.compile(
            "(?:Ataque[^:]*:|Attack Roll:|Attack:)\\s*([+-]\\d+)|([+-]\\d+)\\s*to hit"
                    // monstro importado antes do renderer conhecer {@atkr}: "m +4, reach..."
                    + "|^\\s*(?:m|r|m,r)\\s+([+-]\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern DAMAGE = Pattern.compile("\\((\\d+d\\d+(?:\\s*[+-]\\s*\\d+)?)\\)");
    private static final Pattern SAVE_DC = Pattern.compile("(?:CD|DC)\\s*(\\d+)");

    private MobAttack() {
    }

    public static OptionalInt attackBonus(String text) {
        if (text == null) return OptionalInt.empty();
        Matcher m = BONUS.matcher(text);
        if (!m.find()) return OptionalInt.empty();
        String v = m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3);
        return OptionalInt.of(Integer.parseInt(v));
    }

    /** Primeiro dano entre parenteses, pronto pro DiceRoller ("1d6+2"). */
    public static Optional<String> damage(String text) {
        if (text == null) return Optional.empty();
        Matcher m = DAMAGE.matcher(text);
        return m.find() ? Optional.of(m.group(1).replaceAll("\\s+", "")) : Optional.empty();
    }

    /** Tipo do primeiro dano: "(1d6 + 2) Slashing damage" -> "slashing". */
    public static String damageType(String text) {
        if (text == null) return null;
        Matcher m = DAMAGE.matcher(text);
        if (!m.find()) return null;
        return com.vttcaseiro.character.DamageTypes.find(
                text.substring(m.end(), Math.min(text.length(), m.end() + 30)));
    }

    /**
     * A acao em texto vira um ataque montado (o mesmo da ficha de personagem): acerto ou CD, o primeiro dano e os
     * outros ligados por "plus"/"mais"/"and" ("Hit: 15 (2d10 + 4) Piercing damage plus 7 (2d6) Fire damage"), cada
     * um com o seu tipo. A alternativa com "or"/"ou" (arma versatil com duas maos) fica de fora. Vazio = nada pra rolar.
     * As notas levam o texto inteiro (alcance, pra conferir a distancia).
     */
    public static Optional<com.vttcaseiro.character.Attack> toAttack(String name, String text) {
        if (text == null) return Optional.empty();
        OptionalInt bonus = attackBonus(text);
        OptionalInt dc = bonus.isPresent() ? OptionalInt.empty() : saveDc(text);
        java.util.List<String[]> parts = new java.util.ArrayList<>();
        Matcher m = DAMAGE.matcher(text);
        int lastEnd = -1;
        while (m.find()) {
            if (lastEnd >= 0) {
                String between = " " + text.substring(lastEnd, m.start()).toLowerCase(java.util.Locale.ROOT) + " ";
                boolean joined = between.contains(" plus ") || between.contains(" mais ") || between.contains(" and ")
                        || between.contains(" e ");
                boolean alternative = between.contains(" or ") || between.contains(" ou ") || between.contains(".");
                if (!joined || alternative) break;
            }
            String type = com.vttcaseiro.character.DamageTypes.find(text.substring(m.end(), Math.min(text.length(), m.end() + 30)));
            parts.add(new String[]{m.group(1).replaceAll("\\s+", ""),
                    type == null ? "" : com.vttcaseiro.character.DamageTypes.namePt(type)});
            lastEnd = m.end();
        }
        if (bonus.isEmpty() && parts.isEmpty()) return Optional.empty();
        String bonusText = bonus.isPresent() ? (bonus.getAsInt() >= 0 ? "+" : "") + bonus.getAsInt()
                : dc.isPresent() ? "CD " + dc.getAsInt() : "";
        String main = parts.isEmpty() ? "" : (parts.get(0)[0] + " " + parts.get(0)[1]).strip();
        com.vttcaseiro.character.Attack a = new com.vttcaseiro.character.Attack(name == null ? "" : name, bonusText, main, text);
        java.util.List<com.vttcaseiro.character.Attack.ExtraDamage> extras = new java.util.ArrayList<>();
        for (int i = 1; i < parts.size(); i++) extras.add(new com.vttcaseiro.character.Attack.ExtraDamage(parts.get(i)[0], parts.get(i)[1]));
        a.setExtraDamage(extras);
        return Optional.of(a);
    }

    public static OptionalInt saveDc(String text) {
        if (text == null) return OptionalInt.empty();
        Matcher m = SAVE_DC.matcher(text);
        return m.find() ? OptionalInt.of(Integer.parseInt(m.group(1))) : OptionalInt.empty();
    }
}
