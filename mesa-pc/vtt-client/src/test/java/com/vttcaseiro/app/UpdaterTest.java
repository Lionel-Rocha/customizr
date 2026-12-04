package com.vttcaseiro.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** Atualizador: so aceita instalador do repositorio certo, conferido, e guarda o conteudo de quem montou em casa. */
class UpdaterTest {

    private static final byte[] FILE = "instalador de mentira".getBytes(StandardCharsets.UTF_8);

    private static String sha(byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }

    private static String release(String tag, String file, String url, String digest, String flags) {
        return "{" + flags + ",\"tag_name\":\"" + tag + "\",\"body\":\"- novidade\",\"assets\":[{\"name\":\"" + file
                + "\",\"size\":" + FILE.length + ",\"browser_download_url\":\"" + url + "\",\"digest\":" + digest + "}]}";
    }

    private static String good(int build) throws Exception {
        String v = "1.0." + build;
        return release("mesa-v" + v, "Customizr-" + v + ".msi",
                "https://github.com/Lionel-Rocha/customizr/releases/download/mesa-v" + v + "/Customizr-" + v + ".msi",
                "\"sha256:" + sha(FILE) + "\"", "\"draft\":false,\"prerelease\":false");
    }

    @Test
    void picksTheHighestNumberNotTheFirstOfTheList() throws Exception {
        Updater.Answer a = Updater.parse("[" + good(99) + "," + good(101) + "," + good(100) + "]").orElseThrow();
        assertTrue(a.published());
        assertEquals("1.0.101", a.newest().orElseThrow().version());
        assertTrue(Updater.newer("1.0.100", a).isPresent());
        assertTrue(Updater.newer("1.0.101", a).isEmpty(), "ja esta nela");
        assertTrue(Updater.newer("1.0.150", a).isEmpty(), "montado em casa, mais novo que o publicado");
    }

    @Test
    void ignoresAnythingOutOfThePattern() throws Exception {
        String ok = "\"draft\":false,\"prerelease\":false", digest = "\"sha256:" + sha(FILE) + "\"";
        String url = "https://github.com/Lionel-Rocha/customizr/releases/download/mesa-v1.0.5/Customizr-1.0.5.msi";
        String[] bad = {
                release("v2.0", "Customizr-1.0.5.msi", url, digest, ok),
                release("mesa-v1.0.5", "Customizr-1.0.5.msi", "https://exemplo.com/Customizr-1.0.5.msi", digest, ok),
                release("mesa-v1.0.5", "Customizr-1.0.5.msi", url.replace("Lionel-Rocha", "outra"), digest, ok),
                release("mesa-v1.0.5", "Customizr-1.0.5.msi", url, "null", ok),
                release("mesa-v1.0.5", "virus.exe", url, digest, ok),
                release("mesa-v1.0.5", "Customizr-1.0.5.msi", url, digest, "\"draft\":true,\"prerelease\":false"),
                release("mesa-v1.0.5", "Customizr-1.0.5.msi", url, digest, "\"draft\":false,\"prerelease\":true"),
                "{}", "1"};
        for (String b : bad) assertFalse(Updater.parse("[" + b + "]").orElseThrow().published(), b);
        assertTrue(Updater.parse("{\"message\":\"API rate limit exceeded\"}").isEmpty());
        assertTrue(Updater.parse("lixo{").isEmpty());
    }

    @Test
    void followsRedirectsOnlyToGitHub() throws Exception {
        assertTrue(Updater.trusted(URI.create("https://github.com/x").toURL()));
        assertTrue(Updater.trusted(URI.create("https://release-assets.githubusercontent.com/x").toURL()));
        assertFalse(Updater.trusted(URI.create("http://github.com/x").toURL()));
        assertFalse(Updater.trusted(URI.create("https://github.com.exemplo.com/x").toURL()));
        assertFalse(Updater.trusted(URI.create("https://meugithubusercontent.com/x").toURL()));
    }

    @Test
    void onlyKeepsTheFileWhenSizeAndHashMatch(@TempDir Path dir) throws Exception {
        Updater.Release r = new Updater.Release("1.0.5", "", FILE.length, sha(FILE), "", "");
        double[] last = {0};
        Path f = Updater.save(new ByteArrayInputStream(FILE), r, dir, p -> last[0] = p, () -> false);
        assertArrayEquals(FILE, Files.readAllBytes(f));
        assertEquals(1, last[0], 1e-9);
        Updater.cleanUp(dir);
        assertFalse(Files.exists(f), "a faxina apaga o instalador usado");

        byte[] changed = FILE.clone();
        changed[0]++;
        byte[] longer = java.util.Arrays.copyOf(FILE, FILE.length + 1), shorter = java.util.Arrays.copyOf(FILE, FILE.length - 1);
        for (byte[] b : new byte[][]{changed, longer, shorter}) {
            assertThrows(IOException.class, () -> Updater.save(new ByteArrayInputStream(b), r, dir, p -> { }, () -> false));
        }
        assertThrows(IOException.class, () -> Updater.save(new ByteArrayInputStream(FILE), r, dir, p -> { }, () -> true), "cancelado");
        try (var left = Files.list(dir)) {
            assertEquals(0, left.count(), "nao sobra arquivo pela metade");
        }
    }

    @Test
    void readsTheVersionNumberNextToTheProgram(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("versao.txt");
        Files.writeString(f, "a".repeat(40) + " 2026-11-26T14:14:18-03:00 1.0.72\r\n");
        assertEquals("1.0.72", Updater.parseLocalVersion(f).orElseThrow());
        assertTrue(UpdateCheck.parseLocal(f).isPresent(), "o aviso antigo le o mesmo arquivo");
        Files.writeString(f, "a".repeat(40) + " 2026-11-26T14:14:18-03:00\r\n");
        assertTrue(Updater.parseLocalVersion(f).isEmpty(), "programa montado antes do atualizador");
        assertFalse(Updater.parseLoose(f), "instalado, em qualquer pasta");
        Files.writeString(f, "a".repeat(40) + " 2026-11-26T14:14:18-03:00 1.0.72 pasta\r\n");
        assertTrue(Updater.parseLoose(f), "montado pelo criar-launcher: nao mexe na instalada");
        assertEquals("1.0.72", Updater.parseLocalVersion(f).orElseThrow());
        assertTrue(Updater.script("1.0.9").contains("Customizr-1.0.9.msi\" /passive /norestart INSTALLDIR=\"%CZ_PASTA%\""),
                "atualiza na pasta onde ele ja esta");
        assertTrue(Updater.script("1.0.9").chars().allMatch(c -> c < 128), "o .cmd nao pode ter acento");
    }

    @Test
    void neverUpdatesOverSomethingThatIsNotTheProgram(@TempDir Path dir) throws Exception {
        Path exe = dir.resolve("Customizr.exe");
        Files.createDirectories(dir.resolve("runtime/bin"));
        Files.createDirectories(dir.resolve("app/lib"));
        for (String f : List.of("Customizr.exe", "Customizr.ico", "app/.package", "app/.jpackage.xml", "app/Customizr.cfg",
                "app/customizr.jar", "app/versao.txt", "app/CREDITOS-SRD.txt", "app/lib/gson.jar")) {
            Files.writeString(dir.resolve(f), "x");
        }
        assertEquals(List.of(), Updater.strangers(exe), "instalacao normal");
        assertTrue(Updater.blockedBy(exe).isEmpty());

        // o instalador apagaria a pasta inteira, com a mesa dentro
        Files.createDirectories(dir.resolve("Minha campanha"));
        Files.createDirectories(dir.resolve("app/Mesa 2"));
        Files.writeString(dir.resolve("app/campanha.json"), "{}");
        assertEquals(java.util.Set.of("Minha campanha", "app\\Mesa 2", "app\\campanha.json"),
                java.util.Set.copyOf(Updater.strangers(exe)));
        String why = Updater.blockedBy(exe).orElseThrow();
        assertTrue(why.contains("Minha campanha") && why.contains("APAGA"), why);
        assertTrue(Updater.blockedBy(dir.resolve("nao existe/Customizr.exe")).orElseThrow().contains("nada foi mudado"),
                "sem conseguir conferir, nao atualiza");

        assertTrue(Updater.inside(dir.resolve("Minha campanha"), dir));
        assertTrue(Updater.inside(dir.resolve("app/../app/Mesa 2"), dir));
        assertTrue(Updater.inside(dir, dir), "a propria pasta do programa");
        assertFalse(Updater.inside(dir.resolveSibling(dir.getFileName() + " 2"), dir), "nome parecido nao e dentro");
        assertFalse(Updater.inside(null, dir));
        assertFalse(Updater.insideProgram(dir), "rodando do codigo, nao tem programa instalado");
    }

    @Test
    void keepsACopyBeforeTheInstallerRemovesTheOldOne() {
        String s = Updater.script("1.0.9");
        int copy = s.indexOf("robocopy.exe\" \"%CZ_PASTA%\" \"%CZ_COPIA%\""), swap = s.indexOf("call :troca");
        int back = s.indexOf("robocopy.exe\" \"%CZ_COPIA%\" \"%CZ_PASTA%\"");
        assertTrue(copy > 0 && copy < swap && swap < back, s);
        assertTrue(s.indexOf("if errorlevel 8 goto semcopia") < swap, "sem copia, nem comeca");
        assertEquals(3, s.split("call :troca", -1).length, "duas tentativas");
        assertTrue(s.contains("REINSTALLMODE=amus"));
        assertTrue(s.contains("if \"%RC%\"==\"0\" if exist \"%CZ_PROGRAMA%\" rmdir /s /q \"%CZ_COPIA%\""),
                "a copia so sai quando deu tudo certo");
    }

    @Test
    void keepsTheBooksOfAHomeBuildAndAnEmptyProgramDoesNotEraseThem(@TempDir Path dir) throws Exception {
        Path jar = dir.resolve("com.jar"), empty = dir.resolve("sem.jar"), folder = dir.resolve("conteudo");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (String n : new String[]{"seed/compendio.json", "seed/classes/class-x.json", "seed/../../fora.json", "style.css"}) {
                out.putNextEntry(new JarEntry(n));
                out.write("ação".getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(empty))) {
            out.putNextEntry(new JarEntry("style.css"));
            out.closeEntry();
        }
        assertEquals(2, BookContent.copyFromJar(jar, folder));
        assertFalse(Files.exists(dir.resolve("fora.json")), "nao escreve fora da pasta");
        assertEquals(0, BookContent.copyFromJar(empty, folder));
        assertEquals("ação", BookContent.readCopy(folder, "/seed/classes/class-x.json"));
        assertThrows(IOException.class, () -> BookContent.readCopy(folder, "/seed/nada.json"));
        assertThrows(IOException.class, () -> BookContent.readCopy(folder, "/seed/../com.jar"));
    }

    @Test
    void contentBuiltFromTheFiveToolsComesFirst(@TempDir Path dir) throws IOException {
        Path folder = dir.resolve("conteudo-5etools");
        Files.createDirectories(folder.resolve("classes"));
        assertNull(BookContent.readDownloaded(folder, "/seed/compendio.json"), "sem pasta montada");
        Files.writeString(folder.resolve("compendio.json"), "[]");
        Files.writeString(folder.resolve("bestiario.json"), "{\"monster\":[]}");
        Files.writeString(folder.resolve("classes").resolve("index.json"), "{}");
        Files.writeString(dir.resolve("fora.json"), "x");
        assertEquals("[]", BookContent.readDownloaded(folder, "/seed/compendio.json"));
        assertEquals("{\"monster\":[]}", BookContent.readDownloaded(folder, "/seed/bestiary-xmm.json"), "o bestiario tem outro nome");
        assertEquals("{}", BookContent.readDownloaded(folder, "/seed/classes/index.json"));
        assertNull(BookContent.readDownloaded(folder, "/seed/classes/class-x.json"), "o que nao tem vem do programa");
        assertNull(BookContent.readDownloaded(folder, "/seed/../fora.json"));
        assertNull(BookContent.readDownloaded(folder, "/srd/compendio.json"));
    }

    @Test
    void theDownloadButtonOnlyExistsWhenThePackageIsThere() {
        assertNotNull(Main.fiveToolsDialog(), "a versao completa (e os testes) tem o pacote; a publica e montada sem");
    }
}
