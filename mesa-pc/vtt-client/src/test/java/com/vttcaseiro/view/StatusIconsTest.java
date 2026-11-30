package com.vttcaseiro.view;

import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.model.Condition;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.net.StatusIconSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** Pacote de imagens de condicoes importado pela pessoa (o programa nao traz nenhuma). */
class StatusIconsTest {

    private static byte[] png() throws IOException {
        var out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(8, 8, 2), "png", out);
        return out.toByteArray();
    }

    @Test
    void importsOnlySimplePngsFromAFolderOrAZip(@TempDir Path dir) throws Exception {
        Path pack = Files.createDirectories(dir.resolve("pacote/Harmful"));
        Files.write(pack.resolve("Blind.png"), png());
        Files.write(pack.resolve("On-Fire.png"), png());
        Files.writeString(pack.resolve("Falso.png"), "nao sou um png de verdade");
        Files.writeString(pack.resolve("leia.txt"), "x");
        Path target = dir.resolve("condicoes");
        assertEquals(2, StatusIcons.importFrom(dir.resolve("pacote"), target));
        assertEquals(Set.of("Blind", "On-Fire"), StatusIcons.read(target).keySet());

        Path zip = dir.resolve("p.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            for (String n : new String[]{"pasta/Flying.png", "../../fora.png", "..\\fora2.png", "a/<ruim>.png"}) {
                out.putNextEntry(new ZipEntry(n));
                out.write(png());
                out.closeEntry();
            }
            out.putNextEntry(new ZipEntry("grande.png"));
            out.write(png());
            out.write(new byte[(int) StatusIcons.MAX_FILE]);
            out.closeEntry();
        }
        Path target2 = dir.resolve("zip");
        assertEquals(3, StatusIcons.importFrom(zip, target2));
        assertEquals(Set.of("Flying", "fora", "fora2"), StatusIcons.read(target2).keySet());
        assertFalse(Files.exists(dir.resolve("fora.png")), "nada sai da pasta");
        assertEquals(0, StatusIcons.importFrom(Files.createDirectories(dir.resolve("vazia")), dir.resolve("x")));
    }

    @Test
    void everyOfficialConditionHasItsIconName() {
        assertEquals("Blind", StatusIcons.nameFor(Condition.BLINDED));
        assertEquals("Poisoned", StatusIcons.nameFor(Condition.POISONED));
        assertEquals("Voando", StatusIcons.label("Flying"));
        assertEquals("Mirror Image", StatusIcons.label("MirrorImage"), "magia fica em inglês");
    }

    @Test
    void theListFromTheNetworkOnlyKeepsSafeNamesAndIds(@TempDir Path dir) throws Exception {
        String id = new LibraryStorage(dir).getImageAssetStore().store(png(), "x.png");
        Map<String, String> in = new HashMap<>();
        in.put("Blind", id);
        in.put("../x", id);
        in.put("Flying", "..\\..\\segredo.png");
        in.put("Nada", null);
        assertEquals(Map.of("Blind", id), StatusIconSet.clean(in));
        assertEquals(Map.of(), StatusIconSet.clean(null));
        for (int i = 0; i < 500; i++) in.put("N" + i, id);
        assertEquals(StatusIconSet.MAX, StatusIconSet.clean(in).size());

        TokenModel t = new TokenModel("Lyra", null);
        t.setMarkers(List.of("Flying", "Flying", "<b>", "On-Fire"));
        TokenModel other = new TokenModel("Lyra", null);
        other.copyStateFrom(t);
        assertEquals(List.of("Flying", "On-Fire"), other.getMarkers());
        assertEquals("x", new String("x".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8));
    }
}
