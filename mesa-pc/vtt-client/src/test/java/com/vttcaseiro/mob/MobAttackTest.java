package com.vttcaseiro.mob;

import com.vttcaseiro.character.Attack;
import com.vttcaseiro.character.DamageTypes;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Acao em texto de monstro vira ataque montado com todos os danos (antes so o primeiro rolava). */
class MobAttackTest {
    @Test
    void segundoDanoComPlusEntraComOTipoDele() {
        Attack a = MobAttack.toAttack("Rend", "Melee Attack Roll: +14, reach 10 ft. Hit: 17 (2d8 + 8) Slashing damage "
                + "plus 4 (1d8) Fire damage.").orElseThrow();
        assertEquals("+14", a.getAttackBonusOrDc());
        assertEquals(2, a.damageParts().size());
        assertEquals("2d8+8", a.damageParts().get(0).expression());
        assertEquals("slashing", DamageTypes.find(a.damageParts().get(0).text()));
        assertEquals("1d8", a.damageParts().get(1).expression());
        assertEquals("fire", DamageTypes.find(a.damageParts().get(1).text()));
        assertTrue(a.getNotes().contains("reach 10 ft"), "o texto vai junto pra conferir o alcance");
    }

    @Test
    void armaVersatilNaoSomaODanoDeDuasMaos() {
        Attack a = MobAttack.toAttack("Longsword", "Melee Weapon Attack: +5 to hit, reach 5 ft. Hit: 7 (1d8 + 3) slashing "
                + "damage, or 8 (1d10 + 3) slashing damage if used with two hands.").orElseThrow();
        assertEquals(1, a.damageParts().size());
        assertEquals("1d8+3", a.damageParts().get(0).expression());
    }

    @Test
    void emPortuguesECd() {
        Attack a = MobAttack.toAttack("Mordida", "Ataque corpo a corpo: +6, alcance 1,5 m. Acerto: 9 (1d10 + 4) de dano "
                + "perfurante mais 3 (1d6) de dano de veneno.").orElseThrow();
        assertEquals(2, a.damageParts().size());
        assertEquals("poison", DamageTypes.find(a.damageParts().get(1).text()));
        Attack breath = MobAttack.toAttack("Sopro", "Salvaguarda de Destreza CD 15: 22 (4d10) de dano de fogo, ou metade "
                + "se passar.").orElseThrow();
        assertEquals("CD 15", breath.getAttackBonusOrDc());
        assertTrue(breath.attackBonus().isEmpty());
        assertEquals(1, breath.damageParts().size());
        assertTrue(MobAttack.toAttack("Fuga", "Pode Desengajar como ação bônus.").isEmpty());
    }
}
