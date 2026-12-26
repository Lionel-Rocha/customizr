package com.vttcaseiro.app;

import com.vttcaseiro.mob.MobAttack;
import com.vttcaseiro.mob.MobSheet;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.service.TokenLink;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** NPC rapido vira uma ficha de monstro que o resto do VTT entende (ataque, dano, tipo, CA). */
class QuickNpcTest {

    @Test
    void npcRapidoComAtaqueQueOMapaEntende() {
        MobSheet npc = QuickNpc.buildQuickNpc("Taverneiro Bram", "12", "11", "14", "Porrete", "3", "1d6+1 contundente",
                "Deve dinheiro ao Barao", "abc.png");
        assertEquals("Taverneiro Bram", npc.getName());
        assertEquals(12, npc.getArmorClass());
        assertEquals(11, npc.getHitPointsAverage());
        String action = npc.getActions().get(0).getDescription();
        assertEquals(3, MobAttack.attackBonus(action).orElseThrow(), action);
        assertEquals("1d6+1", MobAttack.damage(action).orElseThrow());
        assertEquals("bludgeoning", MobAttack.damageType(action));
        assertEquals("Notas", npc.getTraits().get(0).getName());
        TokenModel token = TokenLink.tokenFromMob(npc, npc.getName());
        assertEquals(11, token.getMaxHp());
        assertEquals(2, token.getInitiativeBonus(), "DES 14");
        assertEquals("abc.png", token.getImageAssetId());

        MobSheet blank = QuickNpc.buildQuickNpc("", "x", "", "", "", "", "", "", null);
        assertEquals("NPC", blank.getName());
        assertEquals(10, blank.getArmorClass());
        assertTrue(blank.getActions().isEmpty());
    }

    @Test
    void ataqueDoNpcRapidoSaiDoAtributoEDoNd() {
        // FOR 16 (+3), ND 2 (proficiencia +2), arma +1: +6 pra acertar e 1d8+4 no dano
        com.vttcaseiro.character.Attack a = QuickNpc.autoAttack("Maça", "1d8 contundente", 16, 12, 2,
                com.vttcaseiro.character.Ability.STRENGTH, 1);
        assertEquals("+6", a.getAttackBonusOrDc());
        assertEquals("1d8+4 contundente", a.getDamageAndType());
        assertEquals(com.vttcaseiro.character.Ability.STRENGTH, a.getAbility(), "fica guardado pro criador acompanhar");
        // arco com DES 14 (+2), ND 1/4 (proficiencia +2)
        com.vttcaseiro.character.Attack bow = QuickNpc.autoAttack("Arco curto", "1d6 perfurante", 10, 14, 0.25,
                com.vttcaseiro.character.Ability.DEXTERITY, 0);
        assertEquals("+4", bow.getAttackBonusOrDc());
        assertEquals("1d6+2 perfurante", bow.getDamageAndType());
    }
}
