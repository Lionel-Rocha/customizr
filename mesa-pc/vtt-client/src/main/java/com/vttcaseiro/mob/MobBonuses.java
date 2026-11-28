package com.vttcaseiro.mob;

import com.vttcaseiro.character.Ability;
import com.vttcaseiro.character.Skill;
import com.vttcaseiro.service.CompendiumToSheet;

import java.util.Locale;
import java.util.Map;

/**
 * Pericias e salvaguardas de monstro/NPC. A ficha guarda so o que ele TREINOU (bonus ja pronto, com as chaves do
 * 5e.tools: "perception", "sleight of hand", "dex"); no resto vale o modificador do atributo, como no livro.
 */
public final class MobBonuses {

    private MobBonuses() {
    }

    /** Bonus de proficiencia pelo ND: +2 ate ND 4, +3 ate 8, +4 ate 12... */
    public static int proficiency(double cr) {
        return 2 + Math.max(0, ((int) Math.ceil(cr) - 1) / 4);
    }

    /** Chave da pericia como o 5e.tools grava ("sleight of hand"). */
    public static String key(Skill skill) {
        return skill.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    /** Chave da salvaguarda ("str", "dex"...). */
    public static String key(Ability ability) {
        return ability.name().substring(0, 3).toLowerCase(Locale.ROOT);
    }

    /** Bonus gravado na ficha, ou null se ele nao treinou essa pericia (aceita qualquer grafia da chave). */
    public static Integer trained(MobSheet mob, Skill skill) {
        for (Map.Entry<String, Integer> e : mob.getSkillBonuses().entrySet()) {
            if (e.getValue() != null && CompendiumToSheet.skillFromToolsName(e.getKey()) == skill) return e.getValue();
        }
        return null;
    }

    /** Bonus pra rolar: o treinado, senao o modificador do atributo. */
    public static int bonus(MobSheet mob, Skill skill) {
        Integer t = trained(mob, skill);
        return t != null ? t : MobSheet.abilityModifier(score(mob, skill.getAbility()));
    }

    /** Treina (ou, com null, destreina) a pericia, sem deixar chave repetida. */
    public static void set(MobSheet mob, Skill skill, Integer bonus) {
        mob.getSkillBonuses().keySet().removeIf(k -> CompendiumToSheet.skillFromToolsName(k) == skill);
        if (bonus != null) mob.getSkillBonuses().put(key(skill), bonus);
    }

    public static void set(MobSheet mob, Ability ability, Integer bonus) {
        if (bonus == null) mob.getSavingThrowBonuses().remove(key(ability));
        else mob.getSavingThrowBonuses().put(key(ability), bonus);
    }

    public static int score(MobSheet mob, Ability ability) {
        return switch (ability) {
            case STRENGTH -> mob.getStrength();
            case DEXTERITY -> mob.getDexterity();
            case CONSTITUTION -> mob.getConstitution();
            case INTELLIGENCE -> mob.getIntelligence();
            case WISDOM -> mob.getWisdom();
            case CHARISMA -> mob.getCharisma();
        };
    }
}
