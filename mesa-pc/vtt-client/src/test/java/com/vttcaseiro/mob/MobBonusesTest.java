package com.vttcaseiro.mob;

import com.vttcaseiro.character.Ability;
import com.vttcaseiro.character.Skill;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Pericias e salvaguardas de monstro/NPC feito pelo mestre. */
class MobBonusesTest {

    @Test
    void untrainedSkillsUseTheAbilityAndTrainedOnesTheirBonus() {
        MobSheet mob = new MobSheet("Espiã");
        mob.setDexterity(16);
        mob.setWisdom(8);
        assertNull(MobBonuses.trained(mob, Skill.STEALTH));
        assertEquals(3, MobBonuses.bonus(mob, Skill.STEALTH));
        assertEquals(-1, MobBonuses.bonus(mob, Skill.PERCEPTION));

        mob.getSkillBonuses().put("Sleight of Hand", 7); // grafia de outra origem
        assertEquals(7, MobBonuses.trained(mob, Skill.SLEIGHT_OF_HAND));
        MobBonuses.set(mob, Skill.SLEIGHT_OF_HAND, 5);
        assertEquals(java.util.Map.of("sleight of hand", 5), mob.getSkillBonuses(), "troca, sem repetir a chave");
        MobBonuses.set(mob, Skill.SLEIGHT_OF_HAND, null);
        assertTrue(mob.getSkillBonuses().isEmpty());

        MobBonuses.set(mob, Ability.DEXTERITY, 5);
        assertEquals(5, mob.saveBonus(Ability.DEXTERITY), "mesma chave que a ficha le");
        MobBonuses.set(mob, Ability.DEXTERITY, null);
        assertEquals(3, mob.saveBonus(Ability.DEXTERITY));
    }

    @Test
    void proficiencyFollowsTheChallengeRating() {
        double[] cr = {0, 0.25, 1, 4, 5, 8, 9, 13, 17, 21, 25, 29, 30};
        int[] pb = {2, 2, 2, 2, 3, 3, 4, 5, 6, 7, 8, 9, 9};
        for (int i = 0; i < cr.length; i++) assertEquals(pb[i], MobBonuses.proficiency(cr[i]), "ND " + cr[i]);
    }
}
