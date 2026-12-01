package com.vttcaseiro.model;

import com.google.gson.Gson;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DowntimeActivityTest {

    @Test
    void craftingFollowsTheSrd() {
        assertEquals(new DowntimeActivity.Craft(150, 750), DowntimeActivity.craftItem(1500, 1), "Plate Armor");
        assertEquals(new DowntimeActivity.Craft(5, 25), DowntimeActivity.craftItem(50, 1), "Heavy Crossbow");
        assertEquals(new DowntimeActivity.Craft(3, 25), DowntimeActivity.craftItem(50, 2), "com um ajudante");
        assertEquals(new DowntimeActivity.Craft(2, 7), DowntimeActivity.craftItem(15, 1), "dias pra cima, material pra baixo");
        assertEquals(1, DowntimeActivity.craftItem(Double.NaN, 0).days());
        assertEquals(new DowntimeActivity.Craft(1, 25), DowntimeActivity.healingPotion());
        assertEquals(new DowntimeActivity.Craft(1, 15), DowntimeActivity.scroll(0));
        assertEquals(new DowntimeActivity.Craft(120, 50000), DowntimeActivity.scroll(9));
        assertEquals(new DowntimeActivity.Craft(120, 50000), DowntimeActivity.scroll(99));
    }

    @Test
    void daysPassOnlyForTheOnesRunning() {
        DowntimeActivity a = new DowntimeActivity();
        a.setDays(5);
        DowntimeActivity paused = new DowntimeActivity();
        paused.paused = true;
        List<DowntimeActivity> all = List.of(a, paused);
        assertTrue(DowntimeActivity.pass(all, 3).isEmpty());
        assertTrue(DowntimeActivity.pass(all, -2).isEmpty());
        assertEquals(3, a.getDone());
        assertEquals(List.of(a), DowntimeActivity.pass(all, Integer.MAX_VALUE));
        assertEquals(5, a.getDone());
        assertTrue(DowntimeActivity.pass(all, 1).isEmpty(), "so avisa uma vez");
        assertEquals(0, paused.getDone());
    }

    @Test
    void paysOnceAndOnlyWhenItIsClearWhoPays() {
        Campaign c = new Campaign();
        Campaign.PlayerRecord p = new Campaign.PlayerRecord();
        p.player = "Ana";
        p.character = "Lyra";
        c.getPlayers().add(p);
        DowntimeActivity a = new DowntimeActivity();
        a.setCost(25);
        a.title = "Potion of Healing";
        assertFalse(a.pay(c, "hoje"), "sem personagem");
        a.character = "Beto";
        assertFalse(a.pay(c, "hoje"), "ninguem com esse nome");
        a.character = " lyra ";
        assertTrue(a.pay(c, "hoje"));
        assertFalse(a.pay(c, "hoje"), "nao cobra duas vezes");
        assertEquals(-25, p.totalGold());

        Campaign.PlayerRecord twin = new Campaign.PlayerRecord();
        twin.character = "Lyra";
        c.getPlayers().add(twin);
        a.paid = false;
        assertFalse(a.pay(c, "hoje"), "duas Lyras: o mestre decide");
    }

    @Test
    void secretsStayWithTheMasterAndBrokenFilesAreRepaired() {
        Campaign c = new Campaign();
        DowntimeActivity shown = new DowntimeActivity();
        shown.title = "Pesquisa na torre";
        shown.gmNotes = "SEGREDO";
        DowntimeActivity hidden = new DowntimeActivity();
        hidden.title = "SEGREDO";
        hidden.visible = false;
        c.getDowntime().addAll(List.of(shown, hidden));
        String json = new Gson().toJson(c.publicCopy());
        assertTrue(json.contains("Pesquisa na torre"));
        assertFalse(json.contains("SEGREDO"));
        assertEquals("SEGREDO", shown.gmNotes);

        Campaign bad = new Gson().fromJson("{\"downtime\":[null,{\"id\":null,\"kind\":\"x\",\"character\":null,\"days\":-4,"
                + "\"done\":99,\"cost\":-1}]}", Campaign.class).sanitize();
        assertEquals(1, bad.getDowntime().size());
        DowntimeActivity a = bad.getDowntime().get(0);
        assertEquals("Outra", a.kind);
        assertEquals("", a.character);
        assertEquals(1, a.getDays());
        assertEquals(1, a.getDone());
        assertEquals(0, a.getCost());
        assertTrue(new Gson().fromJson("{}", Campaign.class).getDowntime().isEmpty());
    }
}
