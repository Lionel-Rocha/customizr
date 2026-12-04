package com.vttcaseiro.fivetools;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** A montagem com uma pasta data de mentira, pequena (o teste com o zip de verdade e o FiveToolsRealZipTest). */
class FiveToolsPackTest {

    private static Map<String, String> fakeData() {
        Map<String, String> d = new HashMap<>();
        d.put("books.json", q("{'book':[{'id':'XPHB','source':'XPHB','name':'Player Handbook 2024','published':'2024-09-17'},"
                + "{'id':'MM','source':'MM','name':'Monster Manual','published':'2014-09-30'},"
                + "{'id':'UATest','source':'UATest','name':'Playtest'}]}"));
        d.put("adventures.json", q("{'adventure':[{'id':'LMoP','source':'LMoP','name':'Lost Mine'}]}"));
        d.put("spells/index.json", q("{'XPHB':'spells-xphb.json','PHB':'spells-phb.json'}"));
        d.put("spells/spells-xphb.json", q("{'spell':[{'name':'Fireball','source':'XPHB','level':3,'school':'V',"
                + "'time':[{'number':1,'unit':'action'}],'range':{'type':'point','distance':{'type':'feet','amount':150}},"
                + "'components':{'v':true},'duration':[{'type':'instant'}],'entries':['Boom.']}]}"));
        d.put("spells/spells-phb.json", q("{'spell':[{'name':'Fireball','source':'PHB','level':3,'school':'V','entries':['Old boom.']}]}"));
        d.put("feats.json", q("{'feat':[{'name':'Alert','source':'XPHB','entries':['Be alert.']}]}"));
        d.put("backgrounds.json", q("{'background':[{'name':'Sage','source':'XPHB','entries':['Read.']}]}"));
        d.put("races.json", q("{'race':[{'name':'Elf','source':'XPHB','entries':['Pointy.']}],'subrace':[]}"));
        d.put("items-base.json", q("{'baseitem':[{'name':'Dagger','source':'XPHB','type':'M','weight':1}]}"));
        d.put("items.json", q("{'item':[{'name':'Potion','source':'XPHB','rarity':'common','entries':['Drink.']},"
                + "{'name':'Big Potion','source':'XPHB','_copy':{'name':'Potion','source':'XPHB'},'rarity':'rare'}]}"));
        d.put("bestiary/index.json", q("{'MM':'bestiary-mm.json','XPHB':'bestiary-xphb.json','UATest':'bestiary-ua.json'}"));
        d.put("bestiary/bestiary-mm.json", q("{'monster':[{'name':'Wolf','source':'MM','hp':{'average':11},'cr':'1/4'}]}"));
        d.put("bestiary/bestiary-xphb.json", q("{'monster':[{'name':'Wolf Friend','source':'XPHB','_copy':{'name':'Wolf','source':'MM'}}]}"));
        d.put("bestiary/bestiary-ua.json", q("{'monster':[{'name':'Test Thing','source':'UATest','hp':{'average':1}}]}"));
        d.put("class/index.json", q("{'fighter':'class-fighter.json','evil':'../../segredo.json'}"));
        d.put("class/class-fighter.json", q("{'class':[{'name':'Fighter','source':'XPHB','hd':{'number':1,'faces':10},"
                + "'classFeatures':['Second Wind|Fighter|XPHB|1']}],'classFeature':[{'name':'Second Wind','source':'XPHB',"
                + "'className':'Fighter','classSource':'XPHB','level':1,'entries':['Heal.']}],'subclass':[],'subclassFeature':[]}"));
        return d;
    }

    private static String q(String s) {
        return s.replace('\'', '"');
    }

    @Test
    void onlyOfficialBooksAreOffered() throws IOException {
        List<FiveToolsPack.Book> books = FiveToolsPack.officialBooks(fakeData()::get);
        assertEquals(List.of("LMoP", "MM", "XPHB"), books.stream().map(FiveToolsPack.Book::code).sorted().toList());
        assertTrue(books.stream().anyMatch(b -> b.adventure() && b.code().equals("LMoP")));
    }

    @Test
    void buildsOnlyTheChosenBooksWithCopiesFromOtherBooks(@TempDir Path dir) throws IOException {
        Path target = dir.resolve("conteudo");
        FiveToolsPack.Summary s = FiveToolsPack.build(fakeData()::get, Set.of("xphb"), target, step -> { });
        assertEquals(1, s.spells(), "o Fireball de 2014 nao entra");
        assertEquals(1, s.monsters(), "o lobo copiado do MM entra completo, o do MM nao");
        assertEquals(1, s.classFiles());
        String bestiary = Files.readString(target.resolve(FiveToolsPack.BESTIARY_FILE));
        var wolf = JsonParser.parseString(bestiary).getAsJsonObject().getAsJsonArray("monster").get(0).getAsJsonObject();
        assertEquals("Wolf Friend", wolf.get("name").getAsString());
        assertEquals(11, wolf.getAsJsonObject("hp").get("average").getAsInt());
        String compendium = Files.readString(target.resolve("compendio.json"));
        assertTrue(compendium.contains("Big Potion") && compendium.contains("Dagger") && compendium.contains("Alert"));
        assertFalse(compendium.contains("Old boom"));
        assertFalse(Files.exists(dir.resolve("segredo.json")));
        assertEquals(Set.of("XPHB"), Set.copyOf(FiveToolsPack.lastChosen(target).stream().map(String::toUpperCase).toList()));
    }

    @Test
    void aFailedBuildKeepsTheOldContent(@TempDir Path dir) throws IOException {
        Path target = dir.resolve("conteudo");
        FiveToolsPack.build(fakeData()::get, Set.of("XPHB"), target, step -> { });
        String before = Files.readString(target.resolve("compendio.json"));
        Map<String, String> broken = fakeData();
        broken.put("feats.json", "{nao e json");
        assertThrows(RuntimeException.class, () -> FiveToolsPack.build(broken::get, Set.of("XPHB", "MM"), target, step -> { }));
        assertEquals(before, Files.readString(target.resolve("compendio.json")));
        FiveToolsPack.remove(target);
        assertFalse(Files.exists(target));
    }

    @Test
    void readsTheGitHubZipAndAFolder(@TempDir Path dir) throws IOException {
        Path zip = dir.resolve("5etools.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            for (var e : fakeData().entrySet()) {
                out.putNextEntry(new ZipEntry("5etools-src-main/data/" + e.getKey()));
                out.write(e.getValue().getBytes(StandardCharsets.UTF_8));
            }
            out.putNextEntry(new ZipEntry("5etools-src-main/README.md"));
        }
        try (ZipFile z = new ZipFile(zip.toFile())) {
            FiveToolsPack.Data data = FiveToolsSource.zipData(z);
            assertNotNull(data.read("books.json"));
            assertNull(data.read("README.md"));
            assertEquals(3, FiveToolsPack.officialBooks(data).size());
        }
        Path folder = Files.createDirectories(dir.resolve("5etools").resolve("data"));
        Files.writeString(folder.resolve("books.json"), fakeData().get("books.json"));
        Files.writeString(dir.resolve("fora.json"), "{}");
        FiveToolsPack.Data data = FiveToolsSource.folderData(dir.resolve("5etools"));
        assertNotNull(data);
        assertNotNull(data.read("books.json"));
        assertNull(data.read("../../fora.json"), "nao sai da pasta");
        assertNull(FiveToolsSource.folderData(dir));
    }

    @Test
    void downloadsOnlyFromGitHubOverHttps() throws Exception {
        assertTrue(FiveToolsSource.trusted(URI.create("https://codeload.github.com/x").toURL()));
        assertTrue(FiveToolsSource.trusted(URI.create("https://objects.githubusercontent.com/x").toURL()));
        assertFalse(FiveToolsSource.trusted(URI.create("http://github.com/x").toURL()));
        assertFalse(FiveToolsSource.trusted(URI.create("https://github.com.evil.example/x").toURL()));
    }
}
