package com.vttcaseiro.importer;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Gerador de masmorra proprio: forma (tudo ligado, corredor so encosta em sala pela porta) e conteudo 2024. */
class DungeonGeneratorTest {
    private static final List<DungeonGenerator.Monster> MONSTERS = List.of(
            new DungeonGenerator.Monster("Goblin Warrior", 0.25, "Fey"),
            new DungeonGenerator.Monster("Goblin Boss", 1, "Fey"),
            new DungeonGenerator.Monster("Skeleton", 0.25, "Undead"),
            new DungeonGenerator.Monster("Zombie", 0.25, "Undead"),
            new DungeonGenerator.Monster("Ghoul", 1, "Undead"),
            new DungeonGenerator.Monster("Wight", 3, "Undead"),
            new DungeonGenerator.Monster("Ogre", 2, "Giant"),
            new DungeonGenerator.Monster("Young Red Dragon", 10, "Dragon"));

    private static DungeonGenerator.Options options(long seed, String size, int level, String type) {
        int[] p = DungeonGenerator.preset(size, "Médias");
        return new DungeonGenerator.Options(seed, p[0], p[1], p[2], p[3], p[4], level, 4, "Moderate", true, type, null);
    }

    @Test
    void sameSeedSameDungeonOtherSeedOther() {
        String a = DungeonGenerator.generate(options(42, "Média", 3, null), MONSTERS).json();
        String b = DungeonGenerator.generate(options(42, "Média", 3, null), MONSTERS).json();
        String c = DungeonGenerator.generate(options(43, "Média", 3, null), MONSTERS).json();
        assertEquals(a, b);
        assertNotEquals(a, c);
    }

    @Test
    void everyRoomIsReachableAndCorridorsOnlyTouchRoomsAtDoors() throws Exception {
        for (String size : List.of("Pequena", "Média", "Grande", "Enorme")) {
            for (long seed = 1; seed <= 15; seed++) {
                DungeonGenerator.Generated g = DungeonGenerator.generate(options(seed, size, 5, null), MONSTERS);
                JsonObject o = JsonParser.parseString(g.json()).getAsJsonObject();
                Set<Long> rooms = new HashSet<>(), corridors = new HashSet<>(), doors = new HashSet<>();
                for (JsonElement e : o.getAsJsonArray("rects")) {
                    JsonObject r = e.getAsJsonObject();
                    int x = r.get("x").getAsInt(), y = r.get("y").getAsInt(), w = r.get("w").getAsInt(), h = r.get("h").getAsInt();
                    for (int i = x; i < x + w; i++) for (int j = y; j < y + h; j++) (w == 1 && h == 1 ? corridors : rooms).add(key(i, j));
                }
                for (JsonElement e : o.getAsJsonArray("doors")) {
                    doors.add(key(e.getAsJsonObject().get("x").getAsInt(), e.getAsJsonObject().get("y").getAsInt()));
                }
                for (long c : corridors) {
                    assertFalse(touches(rooms, c), size + "/" + seed + ": corredor encostado em sala fora da porta");
                }
                Set<Long> floor = new HashSet<>(rooms);
                floor.addAll(corridors);
                floor.addAll(doors);
                assertEquals(floor.size(), reachable(floor, floor.iterator().next()).size(),
                        size + "/" + seed + ": tem pedaço da masmorra sem caminho");
                assertTrue(g.rooms() >= 3, size + "/" + seed + ": salas demais pra pouco espaço? " + g.rooms());
                // e o caminho do One Page Dungeon desenha e monta paredes
                WatabouDungeon.Result d = WatabouDungeon.parse(g.json());
                assertTrue(d.png().length > 1000);
                assertFalse(d.walls().isEmpty());
                assertEquals(g.rooms(), d.pins().size(), "uma nota (pin oculto) por sala");
            }
        }
    }

    @Test
    void encountersStayInsideThe2024Budget() {
        Pattern total = Pattern.compile("Total (\\d+) XP de (\\d+)");
        int seen = 0;
        for (long seed = 1; seed <= 30; seed++) {
            String json = DungeonGenerator.generate(options(seed, "Grande", 3, null), MONSTERS).json();
            Matcher m = total.matcher(json);
            while (m.find()) {
                seen++;
                assertTrue(Integer.parseInt(m.group(1)) <= Integer.parseInt(m.group(2)), m.group());
            }
            assertFalse(json.contains("Young Red Dragon"), "dragão CR 10 não cabe pra nível 3");
        }
        assertTrue(seen > 20, "quase nenhum encontro: " + seen);
        assertEquals(225 * 4, DungeonGenerator.budget(3, 4, "Moderate"));
        assertEquals(22000 * 5, DungeonGenerator.budget(20, 5, "High"));
        assertEquals(50, DungeonGenerator.xpFor(0.25));
        assertEquals(5900, DungeonGenerator.xpFor(10));
    }

    @Test
    void creatureTypeFilterKeepsTheTheme() {
        String json = DungeonGenerator.generate(options(7, "Grande", 4, "Undead"), MONSTERS).json();
        assertTrue(json.contains("Skeleton") || json.contains("Zombie") || json.contains("Ghoul") || json.contains("Wight"));
        assertFalse(json.contains("Goblin"));
        assertFalse(json.contains("Ogre"));
    }

    @Test
    void withoutMonstersItStillSaysTheBudget() {
        String json = DungeonGenerator.generate(options(3, "Média", 2, null), List.of()).json();
        assertTrue(json.contains("sem monstros na mesa"));
    }

    private static boolean touches(Set<Long> set, long c) {
        int x = (int) (c >> 32), y = (int) c;
        return set.contains(key(x + 1, y)) || set.contains(key(x - 1, y)) || set.contains(key(x, y + 1)) || set.contains(key(x, y - 1));
    }

    private static Set<Long> reachable(Set<Long> floor, long from) {
        Set<Long> seen = new HashSet<>(List.of(from));
        ArrayDeque<Long> q = new ArrayDeque<>(List.of(from));
        while (!q.isEmpty()) {
            long c = q.poll();
            int x = (int) (c >> 32), y = (int) c;
            for (long n : new long[]{key(x + 1, y), key(x - 1, y), key(x, y + 1), key(x, y - 1)}) {
                if (floor.contains(n) && seen.add(n)) q.add(n);
            }
        }
        return seen;
    }

    private static long key(int x, int y) {
        return ((long) x << 32) ^ (y & 0xffffffffL);
    }
}
