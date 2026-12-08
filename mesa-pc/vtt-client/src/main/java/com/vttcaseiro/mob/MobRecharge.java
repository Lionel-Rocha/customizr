package com.vttcaseiro.mob;

import com.vttcaseiro.character.CharacterTrait;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Habilidades de monstro com Recharge ("Fire Breath {@recharge 5}", "Fire Breath (Recharge 5-6)"): de que numero
 * pra cima o d6 devolve a habilidade no comeco da vez do monstro.
 */
public final class MobRecharge {
    private static final Pattern TAG = Pattern.compile("\\{@recharge\\s*(\\d)?\\s*}", Pattern.CASE_INSENSITIVE);
    private static final Pattern TEXT = Pattern.compile(
            "\\((?:Recharge|Recarrega(?:\\s+com)?)\\s*(\\d)(?:\\s*[-–—]\\s*6)?\\)", Pattern.CASE_INSENSITIVE);

    private MobRecharge() {
    }

    /** Uma habilidade com recarga: nome limpo ("Fire Breath") e o menor numero do d6 que devolve (5 = 5-6). */
    public record Ability(String name, int from) {
        public String label() {
            return name + " (Recharge " + (from >= 6 ? "6" : from + "-6") + ")";
        }
    }

    /** 0 = nao tem recarga. */
    public static int threshold(String actionName) {
        if (actionName == null) return 0;
        Matcher m = TAG.matcher(actionName);
        if (m.find()) return m.group(1) == null ? 6 : clamp(Integer.parseInt(m.group(1)));
        m = TEXT.matcher(actionName);
        if (m.find()) return clamp(Integer.parseInt(m.group(1)));
        return 0;
    }

    /** "Fire Breath {@recharge 5}" -> "Fire Breath". */
    public static String cleanName(String actionName) {
        if (actionName == null) return "";
        return TEXT.matcher(TAG.matcher(actionName).replaceAll("")).replaceAll("").strip();
    }

    /** As habilidades com recarga do monstro (acoes, tracos e lendarias). */
    public static List<Ability> of(MobSheet mob) {
        List<Ability> out = new ArrayList<>();
        if (mob == null) return out;
        List<CharacterTrait> all = new ArrayList<>();
        all.addAll(mob.getActions());
        all.addAll(mob.getTraits());
        all.addAll(mob.getLegendaryActions());
        for (CharacterTrait t : all) {
            int from = threshold(t.getName());
            if (from == 0) continue;
            String name = cleanName(t.getName());
            if (out.stream().noneMatch(a -> a.name().equals(name))) out.add(new Ability(name, from));
        }
        return out;
    }

    private static int clamp(int n) {
        return Math.max(2, Math.min(6, n));
    }
}
