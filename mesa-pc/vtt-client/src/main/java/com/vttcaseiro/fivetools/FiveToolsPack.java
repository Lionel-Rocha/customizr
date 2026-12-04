package com.vttcaseiro.fivetools;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.vttcaseiro.compendium.BackgroundImporter;
import com.vttcaseiro.compendium.Compendium;
import com.vttcaseiro.compendium.CompendiumEntry;
import com.vttcaseiro.compendium.FeatImporter;
import com.vttcaseiro.compendium.ItemImporter;
import com.vttcaseiro.compendium.SpeciesImporter;
import com.vttcaseiro.compendium.SpellImporter;
import com.vttcaseiro.content.ClassImporter;
import com.vttcaseiro.library.AtomicFiles;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Monta o conteudo do programa (o mesmo formato do que vem dentro da versao completa: {@code compendio.json},
 * bestiario e {@code classes/}) a partir da pasta {@code data} do 5etools, so com os livros escolhidos.
 * <p>
 * "Oficial" = os livros e aventuras da lista do proprio 5etools ({@code books.json} e {@code adventures.json}: Wizards
 * e parceiros do D&D Beyond), sem Unearthed Arcana nem World of Warcraft (ver {@link ClassImporter#excludedSource}).
 * Homebrew e o que nao esta nessas listas ficam de fora. Tudo fica so neste computador.
 */
public final class FiveToolsPack {

    /** Os livros de 2024 (o mesmo que a versao completa ja traz): marcados de inicio. */
    public static final Set<String> BOOKS_2024 = Set.of("XPHB", "XDMG", "XMM");
    /** Nome do bestiario na pasta montada (o programa le "/seed/bestiary-xmm.json" e cai nele). */
    public static final String BESTIARY_FILE = "bestiario.json";
    /** O que foi escolhido e quando (pra marcar de novo na proxima vez). */
    public static final String INFO_FILE = "fontes.json";

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    /** Um arquivo da pasta {@code data} do 5etools pelo caminho relativo ("spells/index.json"); null = nao tem. */
    public interface Data {
        String read(String path) throws IOException;
    }

    /** Livro ou aventura oficial. */
    public record Book(String code, String name, String published, boolean adventure) {
        public String label() {
            String year = published != null && published.length() >= 4 ? " (" + published.substring(0, 4) + ")" : "";
            return name + year + " — " + code;
        }
    }

    /** Quanto entrou de cada tipo. */
    public record Summary(int spells, int feats, int species, int backgrounds, int items, int monsters, int classFiles,
                          int subclasses, int copiesWithoutBase) {
        public String text() {
            return spells + " magias, " + feats + " feats, " + species + " espécies, " + backgrounds + " antecedentes, "
                    + items + " itens, " + monsters + " monstros e " + classFiles + " arquivos de classe (" + subclasses
                    + " subclasses)" + (copiesWithoutBase > 0 ? "; " + copiesWithoutBase + " cópias sem a original ficaram de fora" : "");
        }
    }

    private FiveToolsPack() {}

    /** Os livros oficiais que a pasta tem, em ordem de nome. */
    public static List<Book> officialBooks(Data data) throws IOException {
        List<Book> out = new ArrayList<>();
        addBooks(out, data.read("books.json"), "book", false);
        addBooks(out, data.read("adventures.json"), "adventure", true);
        if (out.isEmpty()) throw new IOException("a pasta não tem books.json: não parece ser a pasta data do 5etools");
        out.sort(Comparator.comparing((Book b) -> b.name().toLowerCase(Locale.ROOT)));
        return out;
    }

    private static void addBooks(List<Book> out, String json, String field, boolean adventure) {
        if (json == null) return;
        Set<String> seen = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (Book b : out) seen.add(b.code());
        for (JsonObject o : FiveToolsCopies.list(JsonParser.parseString(json).getAsJsonObject(), field)) {
            String code = FiveToolsCopies.text(o, "source");
            if (code == null) code = FiveToolsCopies.text(o, "id");
            String name = FiveToolsCopies.text(o, "name");
            if (code == null || name == null || ClassImporter.excludedSource(code) || !seen.add(code)) continue;
            out.add(new Book(code, name, FiveToolsCopies.text(o, "published"), adventure));
        }
    }

    /**
     * Monta tudo numa pasta nova e troca pela {@code target} so no fim (se algo der errado, a anterior fica).
     * {@code chosen} = codigos dos livros (maiuscula ou nao).
     */
    public static Summary build(Data data, Set<String> chosen, Path target, Consumer<String> step) throws IOException {
        Set<String> books = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        books.addAll(chosen);
        if (books.isEmpty()) throw new IOException("nenhum livro escolhido");
        int[] noBase = {0};

        step.accept("Magias...");
        List<JsonObject> spellRows = new ArrayList<>();
        for (String file : indexFiles(data, "spells/index.json")) {
            String json = data.read("spells/" + file);
            if (json != null) spellRows.addAll(rows(json, "spell"));
        }
        List<CompendiumEntry> spells = SpellImporter.importSpells(payload("spell", chosenOnly(resolved(spellRows, noBase), books)));

        step.accept("Feats...");
        List<CompendiumEntry> feats = FeatImporter.importFeats(payload("feat", chosenOnly(resolved(rows(data.read("feats.json"), "feat"), noBase), books)));
        Compendium linked = new Compendium(new ArrayList<>(spells));
        linked.merge(feats);

        step.accept("Antecedentes e espécies...");
        List<CompendiumEntry> backgrounds = BackgroundImporter.importBackgrounds(
                payload("background", chosenOnly(resolved(rows(data.read("backgrounds.json"), "background"), noBase), books)), linked);
        String races = data.read("races.json");
        JsonObject speciesPayload = payload("race", chosenOnly(resolved(rows(races, "race"), noBase), books));
        speciesPayload.add("subrace", FiveToolsCopies.array(chosenOnly(resolved(rows(races, "subrace"), noBase), books)));
        List<CompendiumEntry> species = SpeciesImporter.importSpecies(speciesPayload, linked);

        step.accept("Itens...");
        List<JsonObject> base = rows(data.read("items-base.json"), "baseitem");
        List<JsonObject> items = rows(data.read("items.json"), "item");
        JsonObject itemPayload = payload("baseitem", chosenOnly(base, books));
        List<JsonObject> pool = new ArrayList<>(base);
        pool.addAll(items);
        Set<JsonObject> baseRows = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        baseRows.addAll(base);
        List<JsonObject> resolvedItems = resolved(pool, noBase).stream().filter(i -> !baseRows.contains(i)).toList();
        itemPayload.add("item", FiveToolsCopies.array(chosenOnly(new ArrayList<>(resolvedItems), books)));
        List<CompendiumEntry> itemEntries = ItemImporter.importItems(itemPayload);

        Compendium all = new Compendium();
        all.merge(spells);
        all.merge(feats);
        all.merge(backgrounds);
        all.merge(species);
        all.merge(itemEntries);

        step.accept("Monstros...");
        List<JsonObject> monsters = new ArrayList<>();
        for (String file : indexFiles(data, "bestiary/index.json")) {
            String json = data.read("bestiary/" + file);
            if (json != null) monsters.addAll(rows(json, "monster"));
        }
        List<JsonObject> chosenMonsters = chosenOnly(resolved(monsters, noBase), books);

        step.accept("Classes...");
        Path fresh = target.resolveSibling(target.getFileName() + ".novo");
        deleteTree(fresh);
        Files.createDirectories(fresh.resolve("classes"));
        Map<String, String> classIndex = new LinkedHashMap<>();
        int subclasses = 0;
        String index = data.read("class/index.json");
        if (index != null) {
            for (var e : JsonParser.parseString(index).getAsJsonObject().entrySet()) {
                String file = e.getValue().getAsString();
                if (!file.matches("class-[a-z0-9-]+\\.json")) continue;
                String json = data.read("class/" + file);
                if (json == null) continue;
                JsonObject full = FiveToolsCopies.classes(ClassImporter.officialOnly(JsonParser.parseString(json).getAsJsonObject()));
                JsonObject kept = new JsonObject();
                kept.add("class", FiveToolsCopies.array(chosenOnly(FiveToolsCopies.list(full, "class"), books)));
                List<JsonObject> subs = chosenOnly(FiveToolsCopies.list(full, "subclass"), books);
                kept.add("subclass", FiveToolsCopies.array(subs));
                kept.add("classFeature", full.get("classFeature"));
                kept.add("subclassFeature", full.get("subclassFeature"));
                if (kept.getAsJsonArray("class").isEmpty() && subs.isEmpty()) continue;
                // subclasse de livro escolhido numa classe de livro nao escolhido: a classe vai junto (sem ela nao entra)
                if (kept.getAsJsonArray("class").isEmpty()) kept.add("class", full.get("class"));
                AtomicFiles.writeString(fresh.resolve("classes").resolve(file), GSON.toJson(kept));
                classIndex.put(e.getKey(), file);
                subclasses += subs.size();
            }
        }

        step.accept("Gravando...");
        AtomicFiles.writeString(fresh.resolve("classes").resolve("index.json"), GSON.toJson(classIndex));
        AtomicFiles.writeString(fresh.resolve("compendio.json"), GSON.toJson(all.getEntries()));
        JsonObject bestiary = new JsonObject();
        bestiary.add("monster", FiveToolsCopies.array(chosenMonsters));
        AtomicFiles.writeString(fresh.resolve(BESTIARY_FILE), GSON.toJson(bestiary));
        JsonObject info = new JsonObject();
        info.add("livros", GSON.toJsonTree(new ArrayList<>(books)));
        info.addProperty("montado", java.time.LocalDate.now().toString());
        AtomicFiles.writeString(fresh.resolve(INFO_FILE), GSON.toJson(info));
        swap(fresh, target);
        return new Summary(spells.size(), feats.size(), species.size(), backgrounds.size(), itemEntries.size(),
                chosenMonsters.size(), classIndex.size(), subclasses, noBase[0]);
    }

    /** Os livros escolhidos da ultima montagem (vazio = nunca montou). */
    public static Set<String> lastChosen(Path target) {
        Set<String> out = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        try {
            Path f = target.resolve(INFO_FILE);
            if (!Files.isRegularFile(f)) return out;
            JsonElement books = JsonParser.parseString(Files.readString(f)).getAsJsonObject().get("livros");
            if (books != null && books.isJsonArray()) books.getAsJsonArray().forEach(b -> out.add(b.getAsString()));
        } catch (IOException | RuntimeException ex) {
            // sem lista: marca os de 2024
        }
        return out;
    }

    /** Apaga a pasta montada (o programa volta a usar o conteudo que veio com ele). */
    public static void remove(Path target) throws IOException {
        deleteTree(target);
    }

    // ------------------------------------------------------------------ ajudantes

    private static List<String> indexFiles(Data data, String indexPath) throws IOException {
        String index = data.read(indexPath);
        List<String> out = new ArrayList<>();
        if (index == null) return out;
        for (var e : JsonParser.parseString(index).getAsJsonObject().entrySet()) {
            String file = e.getValue().getAsString();
            if (file.matches("[A-Za-z0-9_.-]+\\.json") && !file.contains("..") && !out.contains(file)) out.add(file);
        }
        return out;
    }

    private static List<JsonObject> rows(String json, String field) {
        if (json == null) return new ArrayList<>();
        return FiveToolsCopies.list(JsonParser.parseString(json).getAsJsonObject(), field);
    }

    private static List<JsonObject> resolved(List<JsonObject> rows, int[] noBase) {
        FiveToolsCopies.Resolved r = FiveToolsCopies.byNameAndSource(rows);
        noBase[0] += r.missing().size();
        return r.entries();
    }

    static List<JsonObject> chosenOnly(List<JsonObject> rows, Set<String> books) {
        List<JsonObject> out = new ArrayList<>();
        for (JsonObject o : rows) {
            String source = FiveToolsCopies.text(o, "source");
            if (source != null && books.contains(source) && !ClassImporter.excludedSource(source)) out.add(o);
        }
        return out;
    }

    private static JsonObject payload(String field, List<JsonObject> rows) {
        JsonObject o = new JsonObject();
        o.add(field, FiveToolsCopies.array(rows));
        return o;
    }

    /** Troca a pasta montada pela nova; se der errado no meio, a antiga volta. */
    private static void swap(Path fresh, Path target) throws IOException {
        Path old = target.resolveSibling(target.getFileName() + ".antigo");
        deleteTree(old);
        if (Files.exists(target)) Files.move(target, old);
        try {
            Files.move(fresh, target);
        } catch (IOException ex) {
            if (Files.exists(old) && !Files.exists(target)) Files.move(old, target);
            throw ex;
        }
        deleteTree(old);
    }

    static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
        }
    }
}
