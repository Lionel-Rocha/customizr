package com.vttcaseiro.service;

import com.vttcaseiro.character.Ability;
import com.vttcaseiro.character.CombatRules;
import com.vttcaseiro.character.RollKind;
import com.vttcaseiro.character.RollMode;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WeaponRangeTest {

    @Test
    void alcancePeloTextoOuPeloNome() {
        WeaponRange.Range bow = WeaponRange.of("Longbow", "");
        assertEquals(150, bow.normal());
        assertEquals(600, bow.longRange());
        assertEquals(80, WeaponRange.of("Arco curto +1", "").normal());
        assertEquals(30, WeaponRange.of("Besta de mão", "").normal(), "besta de mao antes de besta leve/pesada");
        assertEquals(10, WeaponRange.of("Lança de montaria", "").reach(), "lanca de montaria nao e a lanca arremessavel");
        assertTrue(WeaponRange.of("Lança", "").thrown());
        assertEquals(10, WeaponRange.of("Glaive", "").reach());
        assertEquals(5, WeaponRange.of("Espada longa", "").reach());
        assertNull(WeaponRange.of("Fire Bolt", ""), "magia sem alcance escrito: nao julga");
        assertNull(WeaponRange.of("Bowl", ""), "palavra que so comeca com bow nao e arco");

        // texto do monstro e da ficha importada
        WeaponRange.Range mob = WeaponRange.of("Shortbow", "Ranged Weapon Attack: +4 to hit, range 80/320 ft., one target.");
        assertEquals(80, mob.normal());
        assertEquals(10, WeaponRange.of("Bite", "Melee Weapon Attack: +6 to hit, reach 10 ft., one target.").reach());
        WeaponRange.Range both = WeaponRange.of("Javelin", "Melee or Ranged Weapon Attack: +4 to hit, reach 5 ft. or range 30/120 ft.");
        assertEquals(30, both.normal());
        assertEquals(5, both.reach());
        assertEquals(80, WeaponRange.of("Arco", "alcance 24/96 m").normal(), "metros viram pes");
        assertEquals(60, WeaponRange.of("Raio", "alcance 18 m").normal(), "alcance grande sem barra: distancia");
        assertEquals(10, WeaponRange.of("Tentaculo", "alcance 3 m").reach(), "alcance pequeno: corpo a corpo");
        assertEquals(20, WeaponRange.of("x", "Foundry: alcance 20/60 ft").normal());
    }

    @Test
    void desvantagemEAvisos() {
        WeaponRange.Range bow = WeaponRange.of("Longbow", "");
        assertEquals(WeaponRange.Verdict.OK, WeaponRange.judge(bow, 150));
        WeaponRange.Verdict far = WeaponRange.judge(bow, 200);
        assertTrue(far.disadvantage());
        assertFalse(far.outOfRange());
        assertTrue(WeaponRange.judge(bow, 605).outOfRange());

        WeaponRange.Range sword = WeaponRange.of("Longsword", "");
        assertEquals(WeaponRange.Verdict.OK, WeaponRange.judge(sword, 5));
        assertTrue(WeaponRange.judge(sword, 10).outOfRange());
        assertFalse(WeaponRange.judge(sword, 10).disadvantage());

        WeaponRange.Range dagger = WeaponRange.of("Dagger", "");
        assertEquals(WeaponRange.Verdict.OK, WeaponRange.judge(dagger, 5), "adaga encostado: corpo a corpo");
        assertEquals(WeaponRange.Verdict.OK, WeaponRange.judge(dagger, 20));
        assertTrue(WeaponRange.judge(dagger, 40).disadvantage());
    }

    private static TokenModel token(String id, double x, double y, double cells) {
        TokenModel t = new TokenModel();
        t.setX(x);
        t.setY(y);
        t.setWidthCells(cells);
        t.setHeightCells(cells);
        return t;
    }

    @Test
    void distanciaEntreTokensNaGrade() {
        SceneModel s = new SceneModel();
        double c = s.getGrid().getCellSize();
        TokenModel a = token("a", 0, 0, 1);
        assertEquals(5, WeaponRange.distance(s, a, token("b", c, 0, 1)), 0.01, "encostado = 5 pes");
        assertEquals(5, WeaponRange.distance(s, a, token("b", c, c, 1)), 0.01, "diagonal encostado = 5 pes");
        assertEquals(30, WeaponRange.distance(s, a, token("b", 6 * c, 0, 1)), 0.01);
        TokenModel big = token("g", 2 * c, 0, 2); // grande (2x2) com a beirada a 1 casa de distancia
        assertEquals(10, WeaponRange.distance(s, a, big), 0.01, "conta ate a casa mais perto do grande");

        WeaponRange.Verdict v = WeaponRange.against(s, a, List.of(token("b", 40 * c, 0, 1)), WeaponRange.of("Shortbow", ""));
        assertTrue(v.disadvantage(), "200 pes com arco curto (80/320)");
        assertEquals(WeaponRange.Verdict.OK, WeaponRange.against(s, a, List.of(), WeaponRange.of("Shortbow", "")));
    }

    @Test
    void desvantagemDoAlcanceEntraNaContaDaVantagem() {
        var dis = CombatRules.rollAdjustment(List.of(), 0, RollKind.ATTACK, (Ability) null, RollMode.NORMAL, List.of(),
                CombatRules::rollDice, List.of("Alcance: longe"));
        assertEquals(RollMode.DISADVANTAGE, dis.mode());
        assertTrue(dis.notesText().contains("Alcance"));
        var both = CombatRules.rollAdjustment(List.of(), 0, RollKind.ATTACK, (Ability) null, RollMode.ADVANTAGE, List.of(),
                CombatRules::rollDice, List.of("Alcance: longe"));
        assertEquals(RollMode.NORMAL, both.mode(), "vantagem + desvantagem = normal");
    }
}
