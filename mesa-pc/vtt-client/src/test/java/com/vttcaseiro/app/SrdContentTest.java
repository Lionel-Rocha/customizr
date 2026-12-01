package com.vttcaseiro.app;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import com.vttcaseiro.character.PreparedSpell;
import com.vttcaseiro.compendium.CompendiumEntry;
import com.vttcaseiro.compendium.CompendiumEntryType;
import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.mob.MobImporter;
import com.vttcaseiro.mob.MobSheet;
import com.vttcaseiro.service.ClassImportService;
import com.vttcaseiro.service.CompendiumToSheet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * O conteudo do instalador publico: so o SRD 5.2.1, com o credito que a licenca pede. O texto foi comparado frase por
 * frase com o documento oficial quando o pacote foi montado; aqui ficam as travas pra nada de fora entrar depois.
 */
class SrdContentTest {

    /** Exatamente como o documento oficial pede (secao "Legal Information"). */
    private static final String STATEMENT = "This work includes material from the System Reference Document 5.2.1 "
            + "(\"SRD 5.2.1\") by Wizards of the Coast LLC, available at https://www.dndbeyond.com/srd. The SRD 5.2.1 is "
            + "licensed under the Creative Commons Attribution 4.0 International License, available at "
            + "https://creativecommons.org/licenses/by/4.0/legalcode.";

    private static final List<String> CLASSES = List.of("barbarian", "bard", "cleric", "druid", "fighter", "monk",
            "paladin", "ranger", "rogue", "sorcerer", "warlock", "wizard");

    private static String srd(String path) throws Exception {
        String text = BookContent.readSrd(path);
        assertNotNull(text, path);
        return text;
    }

    private static List<CompendiumEntry> compendium() throws Exception {
        return new Gson().fromJson(srd("/seed/compendio.json"), new TypeToken<List<CompendiumEntry>>() { }.getType());
    }

    @Test
    void theRequiredCreditIsThereWordForWord() {
        String credits = BookContent.credits();
        assertTrue(credits.startsWith(STATEMENT), credits);
        assertTrue(credits.contains("Mudanças feitas"), "a licenca pede pra dizer o que mudou");
        assertEquals(1, credits.split("Wizards", -1).length - 1, "nenhuma outra mencao a editora");
    }

    @Test
    void everythingIsMarkedAsSrdAndNothingFromTheBooksSlipsIn() throws Exception {
        StringBuilder all = new StringBuilder(srd("/seed/compendio.json")).append(srd("/seed/bestiary-xmm.json"));
        for (String c : CLASSES) all.append(srd("/seed/classes/class-" + c + ".json"));
        try (var in = getClass().getResourceAsStream("/srd/criacao.json")) { // criador de personagem
            all.append(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
        }
        Matcher source = Pattern.compile("\"(?:source|classSource|subclassSource)\":\"([^\"]*)\"").matcher(all);
        int count = 0;
        while (source.find()) {
            assertEquals("SRD52", source.group(1));
            count++;
        }
        assertTrue(count > 1000);
        // codigos e titulos dos livros, "DM" (o SRD usa "GM") e nomes proprios que o SRD troca ou nao tem
        Matcher forbidden = Pattern.compile("\\b(XPHB|XDMG|XMM|PHB|DMG|DMs?|Player's Handbook|Dungeon Master|Monster Manual|"
                + "chapter \\d+|Mordenkainen|Bigby|Tasha|Melf|Leomund|Otiluke|Evard|Tenser|Drawmij|Nystul|Rary|Heward|Quaal|"
                + "Kwalish|Daern|Nolzur|Bilarro|Ehlonna|Lolth|Vecna|Beholder|Mind Flayer|Illithid|Githyanki|Githzerai|"
                + "Yuan-ti|Displacer Beast|Lady of Pain|Dispater|Demogorgon|Orcus|Asmodeus|Greyhawk|Eberron)\\b").matcher(all);
        assertFalse(forbidden.find(), () -> "nao e do SRD: " + forbidden.group());
        for (String field : List.of("\"page\"", "soundClip", "hasFluff", "hasToken", "\"environment\"", "referenceSources", "otherSources")) {
            assertFalse(all.indexOf(field) >= 0, "dado que so existe nos livros ou no 5etools: " + field);
        }
    }

    @Test
    void theCompendiumWorksAndFollowsTheDocument() throws Exception {
        List<CompendiumEntry> all = compendium();
        assertEquals(339, all.stream().filter(e -> e.getType() == CompendiumEntryType.SPELL).count());
        assertEquals(17, all.stream().filter(e -> e.getType() == CompendiumEntryType.FEAT).count());
        assertEquals(9, all.stream().filter(e -> e.getType() == CompendiumEntryType.SPECIES).count());
        assertEquals(4, all.stream().filter(e -> e.getType() == CompendiumEntryType.BACKGROUND).count());
        assertEquals(all.size(), all.stream().map(CompendiumEntry::getId).distinct().count(), "nenhum id repetido");
        for (CompendiumEntry e : all) {
            assertFalse(e.getFullText().contains("{@") || e.getFullText().contains("{#"), e.getName() + " tem marcador cru");
            assertFalse(e.getFullText().matches("(?s).*\\b(class|type|source)=.*"), e.getName() + " tem filtro cru");
            for (String related : e.getRelatedEntryIds()) {
                assertTrue(all.stream().anyMatch(x -> x.getId().equals(related)), e.getName() + " aponta pra " + related);
            }
        }
        PreparedSpell fireball = CompendiumToSheet.spellFromEntry(named(all, "Fireball"));
        assertEquals("8d6", fireball.getDice());
        assertEquals("10d6", fireball.diceForSlot(5));
        assertEquals("Conjuration", named(all, "Flaming Sphere").getSpellSchool(), "no SRD e Conjuration");
        assertEquals("Instantaneous", named(all, "Commune with Nature").getSpellDuration());
        assertTrue(named(all, "Telekinesis").getFullText().endsWith("such as manipulating a simple tool."));
        assertTrue(named(all, "Criminal").getFullText().contains("Sleight of Hand and Stealth"));
        assertTrue(named(all, "Arcane Hand").getFullText().length() > 300, "o nome que o SRD usa");
        assertEquals("rare", named(all, "Amulet of Health").getItemRarity());
        assertNull(named(all, "Amulet of Health").getItemWeightLb(), "o SRD nao diz o peso dos itens magicos");
        assertTrue(named(all, "Belt of Giant Strength").getFullText().contains("29 Legendary"), "a tabela veio inteira");
    }

    private static CompendiumEntry named(List<CompendiumEntry> all, String name) {
        return all.stream().filter(e -> name.equals(e.getName())).findFirst().orElseThrow(() -> new AssertionError(name));
    }

    @Test
    void monstersAndClassesLoad(@TempDir Path dir) throws Exception {
        JsonObject json = JsonParser.parseString(srd("/seed/bestiary-xmm.json")).getAsJsonObject();
        List<MobSheet> mobs = MobImporter.importMonsters(json, List.of()).imported();
        assertEquals(330, mobs.size());
        MobSheet bat = mobs.stream().filter(m -> m.getName().equals("Bat")).findFirst().orElseThrow();
        assertEquals(12, bat.getArmorClass());
        assertTrue(bat.getActions().get(0).getDescription().contains("+4"), bat.getActions().get(0).getDescription());

        ClassImportService classes = new ClassImportService(new LibraryStorage(dir));
        var result = classes.importOfficial(name -> {
            try {
                return BookContent.readSrd("/seed/classes/" + name);
            } catch (java.io.IOException ex) {
                return null;
            }
        });
        assertEquals(12, result.classes());
        assertEquals(12, result.subclasses(), "uma subclasse por classe");
        classes.getClasses().forEach(c -> {
            assertEquals(3, c.getSubclassUnlockLevel(), c.getClassName());
            assertFalse(c.getSavingThrows().isEmpty(), c.getClassName());
        });
        assertFalse(classes.importOfficial(name -> null).changedSomething());
    }

    @Test
    void onlyTheExpectedFilesCanBeRead() throws Exception {
        assertNull(BookContent.readSrd("/seed/nada.json"));
        assertNull(BookContent.readSrd("/seed/../style.css"));
        assertNull(BookContent.readSrd("/style.css"));
    }
}
