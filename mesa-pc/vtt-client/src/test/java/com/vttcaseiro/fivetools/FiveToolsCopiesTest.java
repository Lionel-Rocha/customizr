package com.vttcaseiro.fivetools;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FiveToolsCopiesTest {

    private static JsonObject json(String s) {
        return JsonParser.parseString(s.replace('\'', '"')).getAsJsonObject();
    }

    @Test
    void aMonsterCopyGetsTheWholeStatBlockWithTheChanges() {
        JsonObject base = json("{'name':'Goblin','source':'MM','hp':{'average':7},'page':166,"
                + "'action':[{'name':'Scimitar','entries':['The goblin hits.']}],'trait':[{'name':'Nimble','entries':['x']}]}");
        JsonObject copy = json("{'name':'Goblin Boss','source':'MPMM','_copy':{'name':'Goblin','source':'MM','_mod':{"
                + "'*':{'mode':'replaceTxt','replace':'the goblin','with':'the boss','flags':'i'},"
                + "'action':{'mode':'appendArr','items':{'name':'Redirect','entries':['Swap.']}},"
                + "'trait':{'mode':'removeArr','names':'Nimble'}}}}");
        FiveToolsCopies.Resolved r = FiveToolsCopies.byNameAndSource(List.of(base, copy));
        assertTrue(r.missing().isEmpty());
        JsonObject boss = r.entries().get(1);
        assertEquals("Goblin Boss", boss.get("name").getAsString());
        assertEquals("MPMM", boss.get("source").getAsString());
        assertEquals(7, boss.getAsJsonObject("hp").get("average").getAsInt(), "o resto vem da base");
        assertFalse(boss.has("page"), "pagina e da original");
        assertFalse(boss.has("_copy"));
        assertEquals(2, boss.getAsJsonArray("action").size());
        assertEquals("the boss hits.", boss.getAsJsonArray("action").get(0).getAsJsonObject()
                .getAsJsonArray("entries").get(0).getAsString());
        assertEquals("Scimitar", boss.getAsJsonArray("action").get(0).getAsJsonObject().get("name").getAsString());
        assertTrue(boss.getAsJsonArray("trait").isEmpty());
    }

    @Test
    void aCopyOfACopyAndTheOnesWithoutBase() {
        JsonObject a = json("{'name':'A','source':'X','cr':'1'}");
        JsonObject b = json("{'name':'B','source':'X','_copy':{'name':'A','source':'X'}}");
        JsonObject c = json("{'name':'C','source':'Y','_copy':{'name':'B','source':'X'}}");
        JsonObject lost = json("{'name':'D','source':'Y','_copy':{'name':'Nobody','source':'X'}}");
        JsonObject loop1 = json("{'name':'E','source':'Y','_copy':{'name':'F','source':'Y'}}");
        JsonObject loop2 = json("{'name':'F','source':'Y','_copy':{'name':'E','source':'Y'}}");
        FiveToolsCopies.Resolved r = FiveToolsCopies.byNameAndSource(List.of(a, b, c, lost, loop1, loop2));
        assertEquals(3, r.entries().size());
        assertEquals("1", r.entries().get(2).get("cr").getAsString());
        assertEquals(3, r.missing().size(), "sem base e em circulo ficam de fora");
    }

    @Test
    void replacingTextKeepsDollarSignsAndIgnoresBadGroups() {
        JsonObject base = json("{'name':'A','source':'X','entries':['costs 5 gp']}");
        JsonObject copy = json("{'name':'B','source':'X','_copy':{'name':'A','source':'X','_mod':{"
                + "'entries':[{'mode':'replaceTxt','replace':'(\\\\d+) gp','with':'$1 sp ($ off)'},"
                + "{'mode':'replaceTxt','replace':'sp','with':'$9'}]}}}");
        JsonObject b = FiveToolsCopies.byNameAndSource(List.of(base, copy)).entries().get(1);
        assertEquals("costs 5 sp ($ off)", b.getAsJsonArray("entries").get(0).getAsString());
    }

    @Test
    void aSubclassCopiedIntoThe2024ClassStartsAtLevel3() {
        JsonObject payload = json("{'class':[{'name':'Fighter','source':'XPHB','edition':'one'}],"
                + "'subclass':["
                + "{'name':'Psi Warrior','shortName':'Psi Warrior','source':'TCE','className':'Fighter','classSource':'PHB',"
                + "'subclassFeatures':['Psi Warrior|Fighter||Psi Warrior|TCE|3']},"
                + "{'name':'Psi Warrior','shortName':'Psi Warrior','source':'TCE','className':'Fighter','classSource':'XPHB',"
                + "'_copy':{'name':'Psi Warrior','shortName':'Psi Warrior','source':'TCE','className':'Fighter','classSource':'PHB'}}],"
                + "'subclassFeature':[{'name':'Psi Warrior','source':'TCE','className':'Fighter','classSource':'PHB',"
                + "'subclassShortName':'Psi Warrior','subclassSource':'TCE','level':3,'entries':['psi']}]}");
        JsonObject out = FiveToolsCopies.classes(payload);
        assertEquals(2, out.getAsJsonArray("subclass").size());
        long for2024 = out.getAsJsonArray("subclassFeature").asList().stream()
                .filter(f -> "XPHB".equals(f.getAsJsonObject().get("classSource").getAsString())).count();
        assertEquals(1, for2024, "a habilidade vai junto pra subclasse na classe de 2024");
    }
}
