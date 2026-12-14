package com.vttcaseiro.net;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.vttcaseiro.character.CharacterSheet;
import com.vttcaseiro.model.SceneModel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Ficha inteira no navegador, e ficha apagada some pra todo mundo junto. */
class WebSheetTest {

    static class Rec extends Priority3NetTest.Rec {
        final List<String> deleted = new CopyOnWriteArrayList<>();

        @Override public void onCharacterDeleted(String id, String by) { deleted.add(id); }
    }

    private static void waitFor(BooleanSupplier c, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 6000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    private static JsonObject set(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    private static CharacterSheet elora() {
        CharacterSheet s = new CharacterSheet("Elora");
        s.setOwnerPlayerId("web-ana");
        s.setLevel(3);
        return s;
    }

    @Test
    void editaSoOsCamposPermitidosEDentroDosLimites() {
        CharacterSheet s = elora();
        s.setSubclass("Hexblade");
        s.setSubclassSource("XGE");
        CharacterSheet out = WebSheetEdit.apply(s, set("{\"strength\":99,\"level\":5,\"backstory\":\"Era uma vez\",\"exhaustionLevel\":9,"
                + "\"conditions\":[\"PRONE\",\"NAO_EXISTE\"],\"skillProficiencies\":[\"STEALTH\"],\"skillExpertise\":[\"STEALTH\",\"ARCANA\"],"
                + "\"inventory\":{\"items\":[{\"name\":\"Corda\",\"quantity\":2}],\"money\":{\"amounts\":{\"GOLD\":12}}}}"));
        assertEquals(s.getId(), out.getId());
        assertEquals(30, out.getStrength());
        assertEquals(5, out.getLevel());
        assertEquals(6, out.getExhaustionLevel());
        assertEquals("Era uma vez", out.getBackstory());
        assertEquals(List.of("PRONE"), out.getConditions());
        assertEquals(1, out.getSkillExpertise().size(), "especialista so no que ja e proficiente");
        assertEquals("Corda", out.getInventory().getItems().get(0).getName());
        assertEquals("XGE", out.getSubclassSource());
        assertEquals(10, s.getStrength(), "a original nao muda");
        assertNull(WebSheetEdit.apply(s, set("{\"subclass\":\"Fiend\"}")).getSubclassSource(), "outro nome solta o livro");

        for (String bad : List.of("{\"ownerPlayerId\":\"web-beto\"}", "{\"id\":\"x\"}", "{\"hiddenFromPlayers\":false}", "{\"template\":{}}",
                "{\"name\":\"  \"}", "{\"level\":\"abc\"}", "{\"traits\":[null]}", "{\"traits\":{}}", "{\"spellcastingAbility\":\"SORTE\"}",
                "{\"inventory\":{\"money\":{\"amounts\":{\"GOLD\":-5}}}}", "{\"spellSlots\":{\"max\":[1]}}",
                "{\"skillProficiencies\":[\"NADA\"]}", "{\"backstory\":\"" + "a".repeat(WebSheetEdit.MAX_TEXT + 1) + "\"}")) {
            assertThrows(IllegalArgumentException.class, () -> WebSheetEdit.apply(s, set(bad)), bad.substring(0, Math.min(60, bad.length())));
        }
    }

    @Test
    void fichaDoNavegadorEApagarPraTodos() throws Exception {
        GameServer server = new GameServer(0, new SceneModel(), null, null, "mestre");
        server.start();
        WebGateway gateway = new WebGateway(0, server.getPort(), null);
        gateway.start();
        Rec gm = new Rec();
        Rec beto = new Rec();
        GameClient gmC = new GameClient(gm, null, "gm");
        GameClient betoC = new GameClient(beto, null, "beto");
        try (WebGatewayTest.WsClient ana = new WebGatewayTest.WsClient(gateway.getPort());
             WebGatewayTest.WsClient outra = new WebGatewayTest.WsClient(gateway.getPort())) {
            gmC.connect("localhost", server.getPort(), "Mestre", true, null, "mestre");
            betoC.connect("localhost", server.getPort(), "Beto", false);
            ana.send("{\"type\":\"hello\",\"player\":\"Ana\",\"playerId\":\"web-ana\",\"isGm\":false,\"protocolVersion\":3}");
            outra.send("{\"type\":\"hello\",\"player\":\"Outra\",\"playerId\":\"web-outra\",\"isGm\":false,\"protocolVersion\":3}");
            waitFor(() -> gm.scene != null && beto.scene != null && ana.got.stream().anyMatch(s -> s.contains("\"scene_sync\""))
                    && outra.got.stream().anyMatch(s -> s.contains("\"scene_sync\"")), "entraram");
            CharacterSheet sheet = elora();
            sheet.setHpMax(20);
            sheet.setHpCurrent(5);
            sheet.setConstitution(14);
            String id = sheet.getId();
            gmC.sendCharacterSync(sheet);
            waitFor(() -> ana.got.stream().anyMatch(s -> s.contains(id) && s.contains("\"hitDice\"")), "ficha com os detalhes");

            // a dona muda; quem nao e dono, nao
            ana.send("{\"type\":\"web_sheet_edit\",\"sheetId\":\"" + id + "\",\"set\":{\"species\":\"Elf\"}}");
            waitFor(() -> gm.sheets.stream().anyMatch(s -> "Elf".equals(s.getSpecies())), "mudou no mestre");
            outra.send("{\"type\":\"web_sheet_edit\",\"sheetId\":\"" + id + "\",\"set\":{\"species\":\"Orc\"}}");
            outra.send("{\"type\":\"web_sheet_action\",\"sheetId\":\"" + id + "\",\"action\":\"delete\"}");
            ana.send("{\"type\":\"web_sheet_edit\",\"sheetId\":\"" + id + "\",\"set\":{\"ownerPlayerId\":\"web-outra\"}}");
            waitFor(() -> ana.got.stream().anyMatch(s -> s.contains("não muda pelo navegador")), "recusa o campo");

            ana.send("{\"type\":\"web_sheet_action\",\"sheetId\":\"" + id + "\",\"action\":\"longRest\"}");
            waitFor(() -> gm.sheets.stream().anyMatch(s -> Integer.valueOf(20).equals(s.getHpCurrent())), "descanso longo curou");
            ana.send("{\"type\":\"web_sheet_edit\",\"sheetId\":\"" + id + "\",\"set\":{\"hpCurrent\":0}}");
            waitFor(() -> gm.sheets.stream().anyMatch(s -> Integer.valueOf(0).equals(s.getHpCurrent())), "caiu a 0");
            ana.send("{\"type\":\"web_sheet_action\",\"sheetId\":\"" + id + "\",\"action\":\"deathSave\"}");
            waitFor(() -> gm.sheets.stream().anyMatch(s -> s.getDeathSaveFailures() + s.getDeathSaveSuccesses() > 0
                    || Integer.valueOf(1).equals(s.getHpCurrent())), "teste contra a morte anotado");
            assertTrue(gm.sheets.stream().noneMatch(s -> "Orc".equals(s.getSpecies())));
            assertTrue(gm.deleted.isEmpty(), "quem nao e dono nao apaga");

            ana.send("{\"type\":\"web_sheet_action\",\"sheetId\":\"" + id + "\",\"action\":\"delete\"}");
            waitFor(() -> gm.deleted.contains(id) && ana.got.stream().anyMatch(s -> s.contains("\"character_remove\"") && s.contains(id)),
                    "sumiu no mestre e na dona");
            // uma copia velha que chega depois nao traz a ficha de volta
            int before = beto.deleted.size();
            gmC.sendCharacterSync(sheet);
            waitFor(() -> gm.deleted.size() > 1, "mestre avisado de novo");
            assertEquals(before, beto.deleted.size());

            int sheets = gm.sheets.size();
            ana.send("{\"type\":\"web_sheet_action\",\"sheetId\":\"" + id + "\",\"action\":\"restore\"}");
            waitFor(() -> gm.sheets.size() > sheets, "recuperada pra todos");
            assertEquals("Elf", gm.sheets.get(gm.sheets.size() - 1).getSpecies(), "volta como estava");
        } finally {
            gmC.disconnect();
            betoC.disconnect();
            gateway.stop();
            server.stop();
        }
    }
}
