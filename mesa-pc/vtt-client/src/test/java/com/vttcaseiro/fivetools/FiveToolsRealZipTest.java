package com.vttcaseiro.fivetools;

import com.google.gson.JsonParser;
import com.vttcaseiro.content.ClassImporter;
import com.vttcaseiro.content.DndClass;
import com.vttcaseiro.mob.MobImporter;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Com o zip de verdade do 5etools (so roda com {@code -Dvtt.5etools.zip=caminho}; o GitHub nao baixa nada): monta os
 * livros de 2024 e todos os oficiais, e confere que os importadores do programa leem o resultado.
 */
class FiveToolsRealZipTest {

    @Test
    void buildsFromTheRealZip(@TempDir Path dir) throws Exception {
        String zipPath = System.getProperty("vtt.5etools.zip");
        Assumptions.assumeTrue(zipPath != null && Files.isRegularFile(Path.of(zipPath)), "sem o zip do 5etools");
        try (ZipFile zip = new ZipFile(zipPath)) {
            FiveToolsPack.Data data = FiveToolsSource.zipData(zip);
            List<FiveToolsPack.Book> books = FiveToolsPack.officialBooks(data);
            System.out.println("[5etools] " + books.size() + " livros e aventuras oficiais");
            assertTrue(books.stream().anyMatch(b -> b.code().equals("XPHB")));
            assertTrue(books.stream().noneMatch(b -> b.code().startsWith("UA")));

            long t = System.nanoTime();
            Path only2024 = dir.resolve("2024");
            FiveToolsPack.Summary s = FiveToolsPack.build(data, FiveToolsPack.BOOKS_2024, only2024, step -> { });
            System.out.printf("[5etools] 2024: %s (%.1f s)%n", s.text(), (System.nanoTime() - t) / 1e9);
            assertTrue(s.spells() > 300 && s.monsters() > 400 && s.classFiles() >= 12, s.text());
            checkReadable(only2024, s);

            t = System.nanoTime();
            Set<String> all = new TreeSet<>();
            books.forEach(b -> all.add(b.code()));
            Path everything = dir.resolve("todos");
            FiveToolsPack.Summary e = FiveToolsPack.build(data, all, everything, step -> { });
            System.out.printf("[5etools] todos: %s (%.1f s)%n", e.text(), (System.nanoTime() - t) / 1e9);
            System.out.printf("[5etools] tamanho: compendio %.1f MB, bestiario %.1f MB%n",
                    Files.size(everything.resolve("compendio.json")) / 1048576.0,
                    Files.size(everything.resolve(FiveToolsPack.BESTIARY_FILE)) / 1048576.0);
            assertTrue(e.monsters() > s.monsters() && e.spells() > s.spells());
            checkReadable(everything, e);
        }
    }

    private static void checkReadable(Path folder, FiveToolsPack.Summary s) throws Exception {
        var root = JsonParser.parseString(Files.readString(folder.resolve(FiveToolsPack.BESTIARY_FILE))).getAsJsonObject();
        MobImporter.ImportResult mobs = MobImporter.importMonsters(root, List.of());
        assertEquals(s.monsters(), mobs.imported().size() + mobs.skipped().size());
        long empty = mobs.imported().stream().filter(m -> m.getHitPointsAverage() <= 0).count();
        System.out.println("[5etools]   monstros sem PV: " + empty + " de " + mobs.imported().size());
        assertTrue(empty * 50 < mobs.imported().size(), "copias montadas: quase todo monstro tem PV");
        List<DndClass> classes = new ArrayList<>();
        var index = JsonParser.parseString(Files.readString(folder.resolve("classes/index.json"))).getAsJsonObject();
        int noFeatures = 0;
        int subclasses = 0;
        for (var en : index.entrySet()) {
            var payload = JsonParser.parseString(Files.readString(folder.resolve("classes").resolve(en.getValue().getAsString())))
                    .getAsJsonObject();
            ClassImporter.importClasses(ClassImporter.officialOnly(payload), classes);
        }
        for (DndClass c : classes) {
            for (var sc : c.getSubclasses()) {
                subclasses++;
                if (sc.getFeatures().isEmpty()) noFeatures++;
            }
        }
        System.out.println("[5etools]   " + classes.size() + " classes, " + subclasses + " subclasses, " + noFeatures + " sem habilidade");
        assertTrue(noFeatures * 20 < subclasses, "subclasse copiada leva as habilidades");
    }
}
