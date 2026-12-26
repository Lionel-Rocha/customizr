package com.vttcaseiro.view;

import com.vttcaseiro.character.Ability;
import com.vttcaseiro.character.Attack;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
}
