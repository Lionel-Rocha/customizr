package com.vttcaseiro.net;

import com.vttcaseiro.inventory.Currency;
import com.vttcaseiro.inventory.Inventory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Duas pessoas mexendo no bau do grupo quase juntas: nenhuma perde o que fez. */
class PartyChestMergeTest {

    private static Inventory chest() {
        Inventory i = new Inventory();
        i.addItem("Corda", 1, 10, 100);
        i.addItem("Flecha", 20, 0.05, 5);
        i.getMoney().add(Currency.GOLD, 50);
        return i;
    }

    @Test
    void aPocaoDaAnaEOOuroDaBiaFicamOsDois() {
        Inventory base = chest();
        Inventory ana = chest();
        ana.addItem("Poção de Cura", 1, 0.5, 5000);
        Inventory bia = chest();
        bia.getMoney().subtract(Currency.GOLD, 10);
        // a Ana chegou primeiro: o servidor ja tem a pocao; a Bia manda o bau dela (sem a pocao)
        Inventory now = PartyChestMerge.merge(base, bia, ana);
        assertTrue(now.findByName("Poção de Cura").isPresent(), "a pocao da Ana continua");
        assertEquals(40, now.getMoney().get(Currency.GOLD), "o ouro que a Bia tirou saiu");
    }

    @Test
    void quantidadesSomamADiferencaDeCadaUm() {
        Inventory base = chest();
        Inventory ana = chest();
        ana.removeItem("Flecha", 5); // gastou 5
        Inventory bia = chest();
        bia.removeItem("Flecha", 3); // gastou 3
        bia.removeItem("Corda", 1); // pegou a corda
        Inventory now = PartyChestMerge.merge(base, bia, ana);
        assertEquals(12, now.findByName("Flecha").orElseThrow().getQuantity());
        assertTrue(now.findByName("Corda").isEmpty(), "a corda saiu");
    }

    @Test
    void semOBauDeAntesFicaComoEra() {
        Inventory mine = chest();
        assertEquals(mine, PartyChestMerge.merge(null, mine, chest()), "programa antigo: o bau dele inteiro");
    }
}
