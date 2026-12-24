package com.vttcaseiro.character;

import com.vttcaseiro.net.NetCodec;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Arma com dano de mais de um tipo: "3d8+3 cortante + 2d6 gelo". */
class AttackExtraDamageTest {
    @Test
    void partesDoDano() {
        Attack a = new Attack("Lâmina do inverno", "+7", "3d8+3 cortante", "");
        a.getExtraDamage().add(new Attack.ExtraDamage("2d6", "gelo"));
        a.getExtraDamage().add(new Attack.ExtraDamage("", "fogo")); // sem dado: nao rola
        a.getExtraDamage().add(new Attack.ExtraDamage(" 1d4 + 1 ", "fogo"));
        List<Attack.DamagePart> parts = a.damageParts();
        assertEquals(3, parts.size());
        assertEquals("3d8+3", parts.get(0).expression());
        assertEquals("2d6", parts.get(1).expression());
        assertEquals("1d4+1", parts.get(2).expression());
        assertEquals("cold", DamageTypes.find(parts.get(1).text()));
        assertEquals("slashing", DamageTypes.find(parts.get(0).text()));
        assertEquals("3d8+3 cortante + 2d6 gelo + fogo + 1d4 + 1 fogo", a.damageSummary());
    }

    @Test
    void fichaAntigaSemDanoExtra() {
        Attack a = NetCodec.fromJson("{\"name\":\"Espada\",\"attackBonusOrDc\":\"+5\",\"damageAndType\":\"1d8+3 cortante\"}", Attack.class);
        assertTrue(a.getExtraDamage().isEmpty());
        assertEquals(1, a.damageParts().size());
        assertEquals("1d8+3 cortante", a.damageSummary());
        Attack nulo = NetCodec.fromJson("{\"name\":\"X\",\"extraDamage\":null}", Attack.class);
        assertTrue(nulo.getExtraDamage().isEmpty());
        assertTrue(nulo.damageParts().isEmpty());
    }

    @Test
    void soDanoExtraSemDanoDaArma() {
        Attack a = new Attack("Toque", "+5", "", "");
        a.getExtraDamage().add(new Attack.ExtraDamage("2d6", "necrótico"));
        assertEquals(1, a.damageParts().size());
        assertEquals("necrotic", DamageTypes.find(a.damageParts().get(0).text()));
    }
}
