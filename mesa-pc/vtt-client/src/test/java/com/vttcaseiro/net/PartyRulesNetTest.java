package com.vttcaseiro.net;

import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.party.Party;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Grupo: o bau e de todos, quem esta no grupo o mestre decide. */
class PartyRulesNetTest {

    static class Rec extends GameServerSecurityTest.Recorder {
        final List<Party> parties = new CopyOnWriteArrayList<>();
        @Override public void onPartySync(Party p) { parties.add(p); }
    }

    private static void waitFor(BooleanSupplier c, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    @Test
    void playersChangeTheChestButNotWhoIsInTheGroup() throws Exception {
        GameServer server = new GameServer(0, new SceneModel(), null, "senha", "mestre");
        server.start();
        Rec gm = new Rec(), ana = new Rec();
        GameClient gmC = new GameClient(gm, null, "gm"), anaC = new GameClient(ana, null, "ana");
        try {
            gmC.connect("localhost", server.getPort(), "Mestre", true, "senha", "mestre");
            anaC.connect("localhost", server.getPort(), "Ana", false, "senha", null);
            waitFor(() -> gm.scene != null && ana.scene != null, "conectados");

            Party party = new Party("Os Corvos");
            party.addMember("ficha-elora");
            party.addMember("ficha-borin");
            gmC.sendPartySync(party);
            waitFor(() -> ana.parties.size() == 1, "grupo do mestre chega");

            // a Ana guarda uma corda no bau, mas tambem tenta tirar o Borin e renomear o grupo
            Party edited = NetCodec.deepCopy(ana.parties.get(0), Party.class);
            edited.getSharedInventory().addItem("Corda (15 m)", 1, 5, 100);
            edited.removeMember("ficha-borin");
            edited.setName("Grupo da Ana");
            anaC.sendPartySync(edited);
            waitFor(() -> gm.parties.size() >= 1 && ana.parties.size() >= 2, "volta pra todos");

            Party seen = gm.parties.get(gm.parties.size() - 1);
            assertTrue(seen.getSharedInventory().findByName("Corda (15 m)").isPresent(), "o bau mudou");
            assertEquals(List.of("ficha-elora", "ficha-borin"), seen.getCharacterIds(), "o Borin continua no grupo");
            assertEquals("Os Corvos", seen.getName(), "o nome e do mestre");
            Party back = ana.parties.get(ana.parties.size() - 1);
            assertEquals(2, back.getCharacterIds().size(), "a Ana recebe de volta como ficou de verdade");

            // o mestre muda quem esta no grupo normalmente
            Party gmEdit = NetCodec.deepCopy(seen, Party.class);
            gmEdit.removeMember("ficha-borin");
            gmC.sendPartySync(gmEdit);
            waitFor(() -> ana.parties.get(ana.parties.size() - 1).getCharacterIds().size() == 1, "mestre tira o Borin");
        } finally {
            gmC.disconnect();
            anaC.disconnect();
            server.stop();
        }
    }

    @Test
    void doisJogadoresMexendoNoBauJuntosNaoPerdemNada() throws Exception {
        GameServer server = new GameServer(0, new SceneModel(), null, "senha", "mestre");
        server.start();
        Rec gm = new Rec(), ana = new Rec(), bia = new Rec();
        GameClient gmC = new GameClient(gm, null, "gm"), anaC = new GameClient(ana, null, "ana"), biaC = new GameClient(bia, null, "bia");
        try {
            gmC.connect("localhost", server.getPort(), "Mestre", true, "senha", "mestre");
            anaC.connect("localhost", server.getPort(), "Ana", false, "senha", null);
            biaC.connect("localhost", server.getPort(), "Bia", false, "senha", null);
            waitFor(() -> gm.scene != null && ana.scene != null && bia.scene != null, "conectados");
            Party party = new Party("Os Corvos");
            party.getSharedInventory().getMoney().add(com.vttcaseiro.inventory.Currency.GOLD, 50);
            gmC.sendPartySync(party);
            waitFor(() -> ana.parties.size() == 1 && bia.parties.size() == 1, "grupo chega");

            // as duas editam o MESMO bau de antes, sem ver a mudanca da outra
            Party anaEdit = NetCodec.deepCopy(ana.parties.get(0), Party.class);
            anaEdit.getSharedInventory().addItem("Poção de Cura", 1, 0.5, 5000);
            Party biaEdit = NetCodec.deepCopy(bia.parties.get(0), Party.class);
            biaEdit.getSharedInventory().getMoney().subtract(com.vttcaseiro.inventory.Currency.GOLD, 10);
            anaC.sendPartySync(anaEdit);
            // o pior caso: o bau da Ana chega na Bia antes de ela mandar o dela (a tela dela ainda mostrava o antigo)
            waitFor(() -> bia.parties.size() >= 2, "o bau da Ana chega na Bia");
            biaC.sendPartySync(biaEdit);
            waitFor(() -> gm.parties.size() >= 3, "as duas mudancas chegam");
            Party seen = gm.parties.get(gm.parties.size() - 1);
            assertTrue(seen.getSharedInventory().findByName("Poção de Cura").isPresent(), "a pocao da Ana ficou");
            assertEquals(40, seen.getSharedInventory().getMoney().get(com.vttcaseiro.inventory.Currency.GOLD), "o ouro da Bia saiu");

            // a Ana mexe duas vezes seguidas antes da resposta voltar: nada conta em dobro
            waitFor(() -> ana.parties.get(ana.parties.size() - 1).getSharedInventory().getMoney()
                    .get(com.vttcaseiro.inventory.Currency.GOLD) == 40, "a Ana ve o ouro da Bia");
            Party now = NetCodec.deepCopy(ana.parties.get(ana.parties.size() - 1), Party.class);
            int before = gm.parties.size();
            now.getSharedInventory().getMoney().subtract(com.vttcaseiro.inventory.Currency.GOLD, 5);
            anaC.sendPartySync(now);
            now.getSharedInventory().getMoney().subtract(com.vttcaseiro.inventory.Currency.GOLD, 5);
            anaC.sendPartySync(now);
            waitFor(() -> gm.parties.size() >= before + 2, "os dois envios chegam");
            assertEquals(30, gm.parties.get(gm.parties.size() - 1).getSharedInventory().getMoney()
                    .get(com.vttcaseiro.inventory.Currency.GOLD), "5 + 5 saíram, não 15");
        } finally {
            gmC.disconnect();
            anaC.disconnect();
            biaC.disconnect();
            server.stop();
        }
    }
}
