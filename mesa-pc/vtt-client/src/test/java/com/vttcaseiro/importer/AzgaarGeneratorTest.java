package com.vttcaseiro.importer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** O mundo salvo no gerador e achado na pasta de downloads, sem confundir com os outros arquivos. */
class AzgaarGeneratorTest {

    @Test
    void findsOnlyNewFinishedWorlds(@TempDir Path dir) throws Exception {
        long now = System.currentTimeMillis();
        Path old = Files.writeString(dir.resolve("velho.map"), "1.158.0|File can be loaded in azgaar.github.io|x");
        Files.setLastModifiedTime(old, FileTime.fromMillis(now - 600_000));
        AzgaarGenerator.Watch w = new AzgaarGenerator.Watch(dir, now - 5_000);
        Files.writeString(dir.resolve("compras.json"), "{\"lista\":[1,2]}");
        Files.writeString(dir.resolve("foto.png"), "azgaar");
        Path map = Files.writeString(dir.resolve("Zadeep.map"), "1.158.0|File can be loaded in azgaar");
        assertEquals(List.of(), w.poll(), "acabou de aparecer: pode estar baixando");
        Files.writeString(map, "1.158.0|File can be loaded in azgaar.github.io|2026-11-28|1|100|100|1");
        assertEquals(List.of(), w.poll(), "ainda crescendo");
        assertEquals(List.of(map), w.poll(), "parou de crescer: pronto");
        assertEquals(List.of(), w.poll(), "avisa uma vez só");

        Path json = Files.writeString(dir.resolve("Zadeep Full.json"),
                "{\"info\":{\"version\":\"1.158.0\",\"description\":\"Azgaar's Fantasy Map Generator output\"}}");
        w.poll();
        assertEquals(List.of(json), w.poll());
        assertEquals(List.of(), new AzgaarGenerator.Watch(dir.resolve("nao-existe"), 0).poll());
    }

    @Test
    void readsTheDownloadsFolderFromWindows() {
        String out = "\r\nHKEY_CURRENT_USER\\Software\\x\r\n    {374DE290}    REG_EXPAND_SZ    %USERPROFILE%\\Meus Downloads\r\n\r\n";
        assertEquals(Path.of("C:\\Users\\Ana Lu\\Meus Downloads"),
                AzgaarGenerator.parseFolder(out, Map.of("UserProfile", "C:\\Users\\Ana Lu")));
        assertNull(AzgaarGenerator.parseFolder(out, Map.of()), "variavel desconhecida");
        assertNull(AzgaarGenerator.parseFolder("ERROR", Map.of()));
    }
}
