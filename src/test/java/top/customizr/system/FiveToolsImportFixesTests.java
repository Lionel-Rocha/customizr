package top.customizr.system;

import jakarta.transaction.Transactional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import top.customizr.system.model.DndClass;
import top.customizr.system.model.DurationUnit;
import top.customizr.system.model.FeatureType;
import top.customizr.system.model.Rarity;
import top.customizr.system.model.Source;
import top.customizr.system.model.Spell;
import top.customizr.system.model.SpellLevel;
import top.customizr.system.model.Subclass;
import top.customizr.system.repository.DndClassRepository;
import top.customizr.system.repository.ItemRepository;
import top.customizr.system.repository.SourceRepository;
import top.customizr.system.repository.SpellRepository;
import top.customizr.system.service.ClassService;
import top.customizr.system.service.FiveToolsSyncService;
import top.customizr.system.service.ItemService;
import top.customizr.system.service.SpellImportService;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Os erros achados no envio do catalogo (01/12): copias, textos traduzidos, opcionais e codigo com minuscula. */
@SpringBootTest
@Transactional
class FiveToolsImportFixesTests {

    @Autowired private ClassService classService;
    @Autowired private ItemService itemService;
    @Autowired private SpellImportService spellImportService;
    @Autowired private FiveToolsSyncService fiveTools;
    @Autowired private DndClassRepository classes;
    @Autowired private ItemRepository items;
    @Autowired private SourceRepository sources;
    @Autowired private SpellRepository spells;
    @Autowired private ObjectMapper json;

    private String tag;
    private Source book;

    @BeforeEach
    void setUp() {
        tag = UUID.randomUUID().toString().substring(0, 6);
        book = sources.save(new Source("Livro " + tag, "Bk" + tag));   // codigo com minuscula, como FRHoF
    }

    // ------------------------------------------------------------------ classes

    @Test
    void copiedSubclassGetsTheFeaturesOfTheOriginalFromLevelThree() throws Exception {
        classService.importClasses(classFile());

        Subclass copy = subclass("New", "Moon");
        assertEquals(Map.of("Moon Path", 3, "Moon Blade", 3, "Moon Cloak", 6), levels(copy),
                "habilidades da original, a citada dentro do texto tambem, e nada antes do nivel 3");
        assertTrue(copy.getFeatures().stream().allMatch(g -> g.getFeature().getDescription() != null));
        assertFalse(copy.getMetadata().toString().contains("_copy"));

        Subclass original = subclass("Old", "Moon");
        assertEquals(Map.of("Moon Path", 1, "Moon Blade", 2, "Moon Cloak", 6), levels(original), "a original nao muda");
    }

    @Test
    void copiedFeatureKeepsItsTextAndReplacesTheOldOne() throws Exception {
        classService.importClasses(classFile());

        Subclass copy = subclass("New", "Sun");
        assertEquals(Map.of("Sun Ray", 3), levels(copy));
        assertTrue(copy.getFeatures().getFirst().getFeature().getDescription().contains("A ray of light."));
    }

    @Test
    void copiedClassGetsTheClassFeaturesButNotTheOptionalOnes() throws Exception {
        classService.importClasses(classFile());

        DndClass copy = classes.findByClassNameAndSourceCode("Hero" + tag, "Skin").orElseThrow();
        assertEquals(10, copy.getHitDie());
        assertEquals(List.of("Courage"), copy.getFeatures().stream().map(g -> g.getFeature().getName()).toList());
    }

    @Test
    void copiedClassWithItsOwnListGetsOnlyTheFeaturesInThatList() throws Exception {
        classService.importClasses(json.readTree("""
                {
                  "class": [
                    {"name": "Guard%1$s", "source": "New", "edition": "one", "hd": {"number": 1, "faces": 10}, "subclassUnlockLevel": 3,
                     "classFeatures": ["Shield|Guard%1$s|New|1", "Oath|Guard%1$s|New|2"]},
                    {"name": "Dark Guard%1$s", "source": "Skin", "_copy": {"name": "Guard%1$s", "source": "New"},
                     "classFeatures": ["Shield|Guard%1$s|New|1", "Dark Oath|Dark Guard%1$s|Skin|2"]}
                  ],
                  "classFeature": [
                    {"name": "Shield", "source": "New", "className": "Guard%1$s", "classSource": "New", "level": 1,
                     "entries": [{"type": "refClassFeature", "classFeature": "Shield Wall|Guard%1$s|New|1"}]},
                    {"name": "Shield Wall", "source": "New", "className": "Guard%1$s", "classSource": "New", "level": 1, "entries": ["A wall."]},
                    {"name": "Oath", "source": "New", "className": "Guard%1$s", "classSource": "New", "level": 2, "entries": ["An oath."]},
                    {"name": "Dark Oath", "source": "Skin", "className": "Dark Guard%1$s", "classSource": "Skin", "level": 2, "entries": ["A dark oath."]}
                  ]
                }
                """.formatted(tag)));

        var names = classes.findByClassNameAndSourceCode("Dark Guard" + tag, "Skin").orElseThrow().getFeatures().stream()
                .map(g -> g.getFeature().getName()).sorted().toList();
        assertEquals(List.of("Dark Oath", "Shield", "Shield Wall"), names, "a Oath foi trocada; a citada no texto vem junto");
    }

    @Test
    void copiedFeatureCanReplaceAPartOfItsText() throws Exception {
        var file = (tools.jackson.databind.node.ObjectNode) classFile();
        ((tools.jackson.databind.node.ArrayNode) file.path("subclassFeature")).add(json.readTree("""
                {"name": "Moon Blade", "source": "Old", "className": "Hero%1$s", "classSource": "New", "subclassShortName": "Moon",
                 "subclassSource": "Old", "level": 3,
                 "_copy": {"name": "Moon Blade", "source": "Old", "className": "Hero%1$s", "classSource": "Old",
                           "subclassShortName": "Moon", "subclassSource": "Old", "level": 2,
                           "_mod": {"entries": {"mode": "replaceArr", "replace": {"index": 0}, "items": ["A silver blade."]}}}}
                """.formatted(tag)));

        classService.importClasses(file);

        String text = subclass("New", "Moon").getFeatures().stream().map(g -> g.getFeature())
                .filter(f -> f.getName().equals("Moon Blade")).findFirst().orElseThrow().getDescription();
        assertEquals("[\"A silver blade.\"]", text);
        assertEquals(3, levels(subclass("New", "Moon")).size(), "sem repetir a original");
    }

    @Test
    void optionalClassFeaturesAreAChoice() throws Exception {
        classService.importClasses(classFile());

        var optional = classes.findByClassNameAndSourceCode("Hero" + tag, "New").orElseThrow().getFeatures().stream()
                .filter(g -> g.getFeature().getName().equals("Optional Courage")).findFirst().orElseThrow();
        assertEquals(FeatureType.OPTIONAL_SWAP, optional.getFeature().getType());
        assertNotNull(optional.getChoiceGroup(), "aparece como escolha ao subir de nivel");
    }

    @Test
    void copyWithoutItsBaseIsLeftOutAndReimportDoesNotDuplicate() throws Exception {
        var first = classService.importClasses(classFile());
        assertTrue(first.skipped().stream().anyMatch(s -> s.name().equals("Lost Path")), first.skipped().toString());
        assertEquals(2, classes.findByClassNameAndSourceCode("Hero" + tag, "New").orElseThrow().getSubclasses().size());

        var again = classService.importClasses(classFile());
        assertEquals(0, again.subclassesAdded());
        assertEquals(0, again.subclassFeaturesAdded());
        assertEquals(0, again.subclassSpellLinksAdded());
    }

    @Test
    void reimportKeepsSubclassesThatAreNotInTheFile() throws Exception {
        classService.importClasses(classFile());
        var smaller = (tools.jackson.databind.node.ObjectNode) classFile();
        var list = (tools.jackson.databind.node.ArrayNode) smaller.path("subclass");
        for (int i = list.size() - 1; i >= 0; i--) if (list.get(i).path("shortName").asText().equals("Sun")) list.remove(i);

        classService.importClasses(smaller);

        var metadata = classes.findByClassNameAndSourceCode("Hero" + tag, "New").orElseThrow().getMetadata();
        assertEquals(2, ((List<?>) metadata.get("subclass")).size(), "um arquivo so com parte das subclasses nao apaga o resto");
    }

    @Test
    @SuppressWarnings("unchecked")
    void reimportKeepsTheSavedTextsAndReplacesOnlyUnfinishedCopies() throws Exception {
        classService.importClasses(classFile());
        Subclass moon = subclass("Old", "Moon");
        Map<String, Object> saved = new java.util.HashMap<>(moon.getMetadata());
        Map<String, Object> cleaned = new java.util.HashMap<>((Map<String, Object>) saved.get("subclass"));
        cleaned.put("note", "texto corrigido");
        saved.put("subclass", cleaned);
        moon.updateFromImport(moon.getName(), moon.getSourceCode(), moon.getSource(), saved);
        Subclass copy = subclass("New", "Moon");
        copy.updateFromImport(copy.getName(), copy.getSourceCode(), copy.getSource(),
                Map.of("subclass", Map.of("name", "Path of the Moon", "_copy", Map.of("name", "x")), "subclassFeature", List.of()));

        classService.importClasses(classFile());

        assertTrue(subclass("Old", "Moon").getMetadata().toString().contains("texto corrigido"));
        assertFalse(subclass("New", "Moon").getMetadata().toString().contains("_copy"), "copia incompleta e completada");
        assertEquals(3, ((List<?>) subclass("New", "Moon").getMetadata().get("subclassFeature")).size());
    }

    @Test
    void subclassSpellWithoutABookComesFromThePhb() throws Exception {
        Source phb = sources.getSourceByCode("PHB").orElseGet(() -> sources.save(new Source("PHB", "PHB")));
        spellImportService.importSpells(json.readTree("{\"spell\":[" + spell("Glow" + tag, "PHB", "It glows.") + "]}"));
        assertNotNull(phb);

        classService.importClasses(json.readTree(classFile().toString().replace("glow" + tag + "#c", "glow" + tag + "|")));
        assertEquals(1, subclass("Old", "Moon").getSpells().size(), "\"glow|\" tambem");
        classService.importClasses(classFile());

        for (String source : List.of("Old", "New")) {
            var links = subclass(source, "Moon").getSpells();
            assertEquals(1, links.size(), "\"glow#c\" e o glow do PHB, na original e na copia");
            assertEquals("Glow" + tag, links.getFirst().getSpell().getName());
        }
    }

    // ------------------------------------------------------------------ itens

    @Test
    @Transactional(Transactional.TxType.NOT_SUPPORTED) // o importador de itens usa transacao propria
    void copiedItemKeepsTheRarityOfItsBaseAndWithoutABaseItIsSkipped() throws Exception {
        String code = book.getCode();
        var result = itemService.updateFromDump(json.readTree("""
                {"item": [
                  {"name": "Copy %1$s", "source": "%2$s", "_copy": {"name": "Base %1$s", "source": "%2$s", "_mod": {"type": "remove"}}},
                  {"name": "Copy of copy %1$s", "source": "%2$s", "rarity": "legendary", "_copy": {"name": "Copy %1$s", "source": "%2$s"}},
                  {"name": "Base %1$s", "source": "%2$s", "type": "WD", "rarity": "rare", "wondrous": true},
                  {"name": "Lost %1$s", "source": "%2$s", "_copy": {"name": "Nothing", "source": "%2$s"}},
                  {"name": "Loop %1$s", "source": "%2$s", "_copy": {"name": "Loop %1$s", "source": "%2$s"}}
                ]}""".formatted(tag, code)));

        assertEquals(3, result.created().size(), result.skipped().toString());
        assertEquals(2, result.skipped().size(), "sem base (ou copia dela mesma) nao da pra saber a raridade");
        assertEquals(Rarity.RARE, items.findByNameAndSource_Id("Copy " + tag, book.getId()).orElseThrow().getRarity());
        assertEquals(Rarity.LEGENDARY, items.findByNameAndSource_Id("Copy of copy " + tag, book.getId()).orElseThrow().getRarity());
    }

    @Test
    @Transactional(Transactional.TxType.NOT_SUPPORTED) // o importador de itens usa transacao propria
    void syncFindsTheBookEvenWhenItsCodeHasLowercase() {
        String code = book.getCode();
        Map<String, JsonNode> files = Map.of(
                "books.json", json.readTree("{\"book\":[{\"name\":\"Livro " + tag + "\",\"source\":\"" + code + "\",\"author\":\"Wizards RPG Team\"}]}"),
                "adventures.json", json.readTree("{}"), "items-base.json", json.readTree("{}"),
                "items.json", json.readTree("{\"item\":[{\"name\":\"Ring " + tag + "\",\"source\":\"" + code + "\",\"rarity\":\"rare\",\"wondrous\":true}]}"));

        fiveTools.syncWith(files::get, false);

        assertEquals(1, sources.findAll().stream().filter(s -> s.getCode().equalsIgnoreCase(code)).count(), "nao cria o livro de novo");
        assertTrue(items.findByNameAndSource_Id("Ring " + tag, book.getId()).isPresent());
    }

    // ------------------------------------------------------------------ magias

    @Test
    void translatedOrCorrectedSpellStaysAsItIs() throws Exception {
        JsonNode file = json.readTree("{\"spell\":[" + spell("Bolt" + tag, book.getCode(), "English text.") + "]}");
        spellImportService.importSpells(file);
        Spell saved = find("Bolt" + tag);
        saved.update(saved.getName(), saved.getSchool(), SpellLevel.FIFTH, saved.getCastingTime(), saved.getRangeFt(),
                saved.getComponents().stream().collect(java.util.stream.Collectors.toSet()), saved.getDuration(), book, "Texto em português.");
        spells.save(saved);

        var result = spellImportService.importSpells(file);

        assertEquals(1, result.skipped().size(), "avisa que deixou como estava");
        assertEquals("Texto em português.", find("Bolt" + tag).getDescription());
        assertEquals(SpellLevel.FIFTH, find("Bolt" + tag).getLevel());
    }

    @Test
    void spellNobodyChangedIsStillUpdated() throws Exception {
        spellImportService.importSpells(json.readTree("{\"spell\":[" + spell("Bolt" + tag, book.getCode(), "Old text.") + "]}"));
        var result = spellImportService.importSpells(json.readTree("{\"spell\":[" + spell("Bolt" + tag, book.getCode(), "New text.") + "]}"));

        assertEquals(1, result.updated().size());
        assertEquals("New text.", find("Bolt" + tag).getDescription());
    }

    @Test
    void sameSpellWithTheSrdNameOrOtherCaseIsNotDuplicated() throws Exception {
        spellImportService.importSpells(json.readTree("{\"spell\":[" + spell("Tiny Tent " + tag, book.getCode(), "A tent.") + ","
                + spell("Ring Of " + tag, book.getCode(), "A ring.") + "]}"));
        long before = spells.count();
        var wizardName = (tools.jackson.databind.node.ObjectNode) json.readTree(spell("Someone's Tiny Tent " + tag, book.getCode(), "A tent."));
        wizardName.put("srd52", "Tiny Tent " + tag);
        var file = json.createObjectNode();
        file.putArray("spell").add(wizardName).add(json.readTree(spell("Ring of " + tag, book.getCode(), "A ring.")));

        var result = spellImportService.importSpells(file);

        assertEquals(0, result.created().size());
        assertEquals(before, spells.count());
        assertNotNull(find("Tiny Tent " + tag), "o nome do catalogo fica");
    }

    @Test
    void specialDurationUsesAValueThatTheDatabaseAccepts() throws Exception {
        var special = (tools.jackson.databind.node.ObjectNode) json.readTree(spell("Odd " + tag, book.getCode(), "Odd."));
        special.putArray("duration").addObject().put("type", "special");
        special.putObject("range").put("type", "special");
        var file = json.createObjectNode();
        file.putArray("spell").add(special);

        spellImportService.importSpells(file);

        Spell odd = find("Odd " + tag);
        assertEquals(DurationUnit.INSTANTANEOUS, odd.getDuration().getUnit());
        assertEquals("Duration: Special. Range: Special.\n\nOdd.", odd.getDescription());
    }

    @Test
    void classListsFindTheClassAndIncludeTheSupplements() throws Exception {
        classes.save(new DndClass("Seer" + tag, 6, 3, book));   // a classe guarda o codigo como veio, com minuscula
        spellImportService.importSpells(json.readTree("{\"spell\":[" + spell("Ray" + tag, book.getCode(), "A ray.") + ","
                + spell("Orb" + tag, book.getCode(), "An orb.") + "]}"));
        String code = book.getCode();

        int links = spellImportService.importClassLists(json.readTree("""
                {"%1$s": {"ray%2$s": {"class": {"%3$s": {"Seer%2$s": true}}},
                          "orb%2$s": {"classVariant": {"%3$s": {"Seer%2$s": {"definedInSources": ["X"]}}}}}}
                """.formatted(code.toLowerCase(), tag, code)));

        assertEquals(2, links, "a lista normal e a que os suplementos somam");
    }

    // ------------------------------------------------------------------ apoio

    private Spell find(String name) {
        return spells.findByNameAndSource_Id(name, book.getId()).orElseThrow();
    }

    private Subclass subclass(String classSource, String shortName) {
        return classes.findByClassNameAndSourceCode("Hero" + tag, classSource).orElseThrow().getSubclasses().stream()
                .filter(s -> s.getShortName().equals(shortName)).findFirst().orElseThrow();
    }

    private static Map<String, Integer> levels(Subclass subclass) {
        Map<String, Integer> out = new java.util.HashMap<>();
        subclass.getFeatures().forEach(g -> assertEquals(null, out.put(g.getFeature().getName(), g.getLevel()), "habilidade repetida"));
        return out;
    }

    private static String spell(String name, String source, String text) {
        return """
                {"name": "%s", "source": "%s", "school": "V", "level": 1, "time": [{"number": 1, "unit": "action"}],
                 "range": {"type": "point", "distance": {"type": "feet", "amount": 60}}, "components": {"v": true},
                 "duration": [{"type": "instant"}], "entries": ["%s"]}""".formatted(name, source, text);
    }

    /** Classe antiga (Old), a de 2024 (New) com subclasses copiadas, e uma classe copiada inteira (Skin). */
    private JsonNode classFile() {
        return json.readTree("""
                {
                  "class": [
                    {"name": "Hero%1$s", "source": "Old", "edition": "classic", "hd": {"number": 1, "faces": 10}, "subclassUnlockLevel": 1},
                    {"name": "Hero%1$s", "source": "New", "edition": "one", "hd": {"number": 1, "faces": 10}, "subclassUnlockLevel": 3},
                    {"name": "Hero%1$s", "source": "Skin", "_copy": {"name": "Hero%1$s", "source": "New"}}
                  ],
                  "classFeature": [
                    {"name": "Courage", "source": "New", "className": "Hero%1$s", "classSource": "New", "level": 1, "entries": ["Be brave."]},
                    {"name": "Optional Courage", "source": "Extra", "className": "Hero%1$s", "classSource": "New", "level": 2,
                     "isClassFeatureVariant": true, "entries": ["Be braver."]}
                  ],
                  "subclass": [
                    {"name": "Path of the Moon", "shortName": "Moon", "source": "Old", "className": "Hero%1$s", "classSource": "Old",
                     "subclassFeatures": ["Moon Path|Hero%1$s|Old|Moon|Old|1", "Moon Cloak|Hero%1$s|Old|Moon|Old|6"],
                     "additionalSpells": [{"prepared": {"3": ["glow%1$s#c"]}}]},
                    {"name": "Path of the Moon", "shortName": "Moon", "source": "Old", "className": "Hero%1$s", "classSource": "New",
                     "_copy": {"name": "Path of the Moon", "shortName": "Moon", "source": "Old", "className": "Hero%1$s", "classSource": "Old"}},
                    {"name": "Path of the Sun", "shortName": "Sun", "source": "Old", "className": "Hero%1$s", "classSource": "Old",
                     "subclassFeatures": ["Sun Ray|Hero%1$s|Old|Sun|Old|1"]},
                    {"name": "Path of the Sun", "shortName": "Sun", "source": "Old", "className": "Hero%1$s", "classSource": "New",
                     "_copy": {"name": "Path of the Sun", "shortName": "Sun", "source": "Old", "className": "Hero%1$s", "classSource": "Old"},
                     "subclassFeatures": ["Sun Ray|Hero%1$s|New|Sun|Old|3"]},
                    {"name": "Lost Path", "shortName": "Lost", "source": "Old", "className": "Hero%1$s", "classSource": "New",
                     "_copy": {"name": "Nothing", "shortName": "Nothing", "source": "Old", "className": "Hero%1$s", "classSource": "Old"}}
                  ],
                  "subclassFeature": [
                    {"name": "Moon Path", "source": "Old", "className": "Hero%1$s", "classSource": "Old", "subclassShortName": "Moon",
                     "subclassSource": "Old", "level": 1,
                     "entries": ["Intro.", {"type": "refSubclassFeature", "subclassFeature": "Moon Blade|Hero%1$s|Old|Moon|Old|2"}]},
                    {"name": "Moon Blade", "source": "Old", "className": "Hero%1$s", "classSource": "Old", "subclassShortName": "Moon",
                     "subclassSource": "Old", "level": 2, "entries": ["A blade."]},
                    {"name": "Moon Cloak", "source": "Old", "className": "Hero%1$s", "classSource": "Old", "subclassShortName": "Moon",
                     "subclassSource": "Old", "level": 6, "entries": ["A cloak."]},
                    {"name": "Sun Ray", "source": "Old", "className": "Hero%1$s", "classSource": "Old", "subclassShortName": "Sun",
                     "subclassSource": "Old", "level": 1, "entries": ["A ray of light."]},
                    {"name": "Sun Ray", "source": "Old", "className": "Hero%1$s", "classSource": "New", "subclassShortName": "Sun",
                     "subclassSource": "Old", "level": 3,
                     "_copy": {"name": "Sun Ray", "source": "Old", "className": "Hero%1$s", "classSource": "Old",
                               "subclassShortName": "Sun", "subclassSource": "Old", "level": 1}}
                  ]
                }
                """.formatted(tag));
    }
}
