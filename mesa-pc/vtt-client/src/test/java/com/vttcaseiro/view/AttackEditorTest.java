package com.vttcaseiro.view;

import com.vttcaseiro.character.Ability;
import com.vttcaseiro.character.Attack;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** O que a janela de ataque grava (a mesma pra personagem e monstro), sem abrir tela. */
class AttackEditorTest {
    private static final AttackEditor.Stats MOB = new AttackEditor.Stats() {
        @Override public int abilityModifier(Ability a) { return a == Ability.STRENGTH ? 4 : 1; }
        @Override public int proficiencyBonus() { return 3; }
    };

    @Test
    void gravaDanoComAtributoEDanosExtras() {
        Attack a = new Attack();
        AttackEditor.apply(a, " Machado ", " +7 ", "1d12+2 cortante", "FOR", true,
                List.of(new String[]{"2d6", "gelo"}, new String[]{"  ", "fogo"}, new String[]{"1d4", ""}), " pesado ", MOB);
        assertEquals("Machado", a.getName());
        assertEquals("+7", a.getAttackBonusOrDc());
        assertEquals("1d12+4 cortante", a.getDamageAndType(), "troca o modificador pelo da FOR");
        assertEquals(2, a.getExtraDamage().size(), "extra sem dado sai");
        assertEquals("1d12+4 cortante + 2d6 gelo + 1d4", a.damageSummary());
        assertEquals("pesado", a.getNotes());
    }

    @Test
    void semAtributoODanoFicaComoEscrito() {
        Attack a = new Attack();
        AttackEditor.apply(a, "Sopro", "CD 14", "4d6 frio", "(digitar o bônus)", true, List.of(), "", MOB);
        assertEquals("4d6 frio", a.getDamageAndType());
        assertEquals("1d8+4 fogo", AttackEditor.withDamageModifier("1d8+2 fogo", 4));
    }

    @Test
    void marcandoOAtributoOBonusSaiComAProficienciaEOExtra() {
        Attack a = new Attack();
        // espada +1 com FOR: 4 (FOR) + 3 (prof.) + 1 (extra) pra acertar; 4 + 1 no dano
        AttackEditor.apply(a, "Espada longa +1", "", "1d8 cortante", "FOR", true, false, null, 1, true, 1,
                List.of(), "", MOB);
        assertEquals("+8", a.getAttackBonusOrDc());
        assertEquals("1d8+5 cortante", a.getDamageAndType());
        assertEquals(Ability.STRENGTH, a.getAbility());

        // o ND subiu (prof. +4) e a FOR virou +5: o ataque acompanha
        a.recompute(x -> x == Ability.STRENGTH ? 5 : 1, 4);
        assertEquals("+10", a.getAttackBonusOrDc());
        assertEquals("1d8+6 cortante", a.getDamageAndType());
    }

    @Test
    void efeitoComCdUsaOitoMaisAtributoMaisProficiencia() {
        Attack a = new Attack();
        // sopro: CD 8 + CON (1) + prof. (3) + extra 2, salvaguarda de DES, sem atributo no dano
        AttackEditor.apply(a, "Sopro de fogo", "", "6d6 fogo", "CON", false, true, "DES", 2, false, 0,
                List.of(), "", MOB);
        assertEquals("CD 14 DES", a.getAttackBonusOrDc());
        assertEquals("6d6 fogo", a.getDamageAndType());
        assertTrue(a.attackBonus().isEmpty(), "CD não rola d20 pra acertar");

        // magia com SAB pra acertar, sem proficiência marcada
        Attack m = new Attack();
        AttackEditor.apply(m, "Raio", "", "2d8 radiante", "SAB", false, false, null, 0, false, 0, List.of(), "", MOB);
        assertEquals("+1", m.getAttackBonusOrDc());
    }

    @Test
    void ataqueAntigoSemAtributoFicaComoEstava() {
        Attack old = com.vttcaseiro.net.NetCodec.fromJson(
                "{\"name\":\"Garra\",\"attackBonusOrDc\":\"+5\",\"damageAndType\":\"1d6+3 cortante\",\"notes\":\"\"}",
                Attack.class);
        assertNull(old.getAbility());
        assertTrue(old.isProficient());
        assertTrue(old.isAbilityOnDamage());
        assertFalse(old.recompute(x -> 9, 9));
        assertEquals("+5", old.getAttackBonusOrDc());
        assertEquals("1d6+3 cortante", old.getDamageAndType());

        Attack a = new Attack();
        AttackEditor.apply(a, "Arco", "", "1d8 perfurante", "DES", true, false, null, 0, true, 0, List.of(), "", MOB);
        Attack back = com.vttcaseiro.net.NetCodec.fromJson(com.vttcaseiro.net.NetCodec.toJson(a), Attack.class);
        assertEquals(Ability.DEXTERITY, back.getAbility(), "o atributo viaja e fica salvo");
    }
}
