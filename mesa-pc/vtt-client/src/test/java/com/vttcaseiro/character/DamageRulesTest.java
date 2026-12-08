package com.vttcaseiro.character;

import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.service.TokenLink;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Dano e cura nas regras de 2024: morte instantanea caido e PV atual vazio contando como cheio. */
class DamageRulesTest {
    private static CharacterSheet sheet(Integer current, int max) {
        CharacterSheet s = new CharacterSheet("Teste");
        s.setHpMax(max);
        s.setHpCurrent(current);
        return s;
    }

    @Test
    void damageAtZeroThatReachesMaxKills() {
        var s = sheet(0, 20);
        assertTrue(s.takeDamage(20).instantDeath(), "caido + dano >= PV maximo = morre");
        var t = sheet(0, 20);
        var o = t.takeDamage(19);
        assertFalse(o.instantDeath());
        assertTrue(o.damagedWhileDown());
        assertEquals(1, t.getDeathSaveFailures());
    }

    @Test
    void massiveDamageFromStandingStillWorks() {
        assertTrue(sheet(10, 20).takeDamage(30).instantDeath());
        assertFalse(sheet(10, 20).takeDamage(29).instantDeath());
    }

    @Test
    void emptyCurrentHpIsFullForHealToo() {
        var s = sheet(null, 30);
        assertEquals(30, s.hpNow());
        assertEquals(30, s.heal(5), "cheio continua cheio, nao vira 5");
        var d = sheet(null, 30);
        assertEquals(25, d.takeDamage(5).hpAfter());
    }

    @Test
    void tokenWithOnlyMaxHpTakesDamage() {
        TokenModel t = new TokenModel("Goblin", null);
        t.setMaxHp(7);
        TokenLink.damageUnlinkedToken(t, 3);
        assertEquals(4, t.getCurrentHp());
    }
}
