package com.vttcaseiro.app;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * O conteudo dos livros (/seed): vem dentro do programa so quando ele foi montado em casa. O instalador publicado na
 * internet nao traz nada disso; por isso o programa montado em casa guarda uma copia na pasta da pessoa, e o
 * atualizado continua achando. Nada daqui sai do computador.
 * <p>
 * O instalador publico traz so o SRD ({@code /srd}, CC BY 4.0: ver CREDITOS.txt), conferido com o documento oficial.
 * Ele so e usado quando nao ha nem o conteudo do programa nem a copia guardada.
 */
final class BookContent {
    private BookContent() {
    }

    static Path folder() {
        return Path.of(System.getProperty("user.home"), ".vttcaseiro", "conteudo");
    }

    /** O conteudo montado pelo "Baixar do 5etools" (so na versao completa): quando existe, vem antes de tudo. */
    static Path downloaded() {
        return Path.of(System.getProperty("user.home"), ".vttcaseiro", "conteudo-5etools");
    }

    /** A pessoa montou o conteudo pelo 5etools? */
    static boolean hasDownloaded() {
        return Files.isRegularFile(downloaded().resolve("compendio.json"));
    }

    /** Le "/seed/..." do conteudo montado pelo 5etools, do programa ou, se ele veio sem, da copia guardada. */
    static String read(String path) throws IOException {
        String mine = readDownloaded(downloaded(), path);
        if (mine != null) return mine;
        try (InputStream in = BookContent.class.getResourceAsStream(path)) {
            if (in != null) return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        try {
            return readCopy(folder(), path);
        } catch (IOException noCopy) {
            String srd = readSrd(path);
            if (srd != null) return srd;
            throw noCopy;
        }
    }

    /** So o SRD neste computador? (sem conteudo no programa e sem copia guardada) */
    static boolean srdOnly() {
        return !hasDownloaded() && BookContent.class.getResource("/seed/compendio.json") == null
                && !Files.isRegularFile(folder().resolve("compendio.json"));
    }

    /** O mesmo arquivo na versao do SRD (null = nao tem). */
    static String readSrd(String path) throws IOException {
        String srd = path.equals("/seed/bestiary-xmm.json") ? "/srd/bestiario.json"
                : path.startsWith("/seed/") ? "/srd/" + path.substring("/seed/".length()) : null;
        if (srd == null || srd.contains("..")) return null;
        try (InputStream in = BookContent.class.getResourceAsStream(srd)) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** Credito e licenca do SRD (a licenca exige que ele acompanhe o programa). */
    static String credits() {
        try (InputStream in = BookContent.class.getResourceAsStream("/srd/CREDITOS.txt")) {
            if (in != null) return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            // cai no aviso abaixo
        }
        return "Créditos: https://www.dndbeyond.com/srd";
    }

    /** O arquivo no conteudo montado (o bestiario la tem outro nome); null = nao tem. */
    static String readDownloaded(Path folder, String path) throws IOException {
        if (!path.startsWith("/seed/") || !Files.isRegularFile(folder.resolve("compendio.json"))) return null;
        String rel = path.substring("/seed/".length());
        if (rel.equals("bestiary-xmm.json")) rel = "bestiario.json";
        Path file = folder.resolve(rel).normalize();
        if (!file.startsWith(folder) || !Files.isRegularFile(file)) return null;
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    static String readCopy(Path folder, String path) throws IOException {
        Path file = path.startsWith("/seed/") ? folder.resolve(path.substring("/seed/".length())).normalize() : null;
        if (file == null || !file.startsWith(folder) || !Files.isRegularFile(file)) {
            throw new IOException("Recurso não encontrado no programa: " + path);
        }
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    /** Guarda a copia (chamar fora da tela). So no programa montado e quando ele traz o conteudo; uma vez por versao. */
    static void keepCopy() {
        UpdateCheck.Version v = UpdateCheck.local().orElse(null);
        if (v == null || v.commit().equals(AppSettings.getString("conteudo.copia", ""))) return;
        try {
            Path jar = Path.of(BookContent.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (Files.isRegularFile(jar) && copyFromJar(jar, folder()) > 0) AppSettings.setString("conteudo.copia", v.commit());
        } catch (Exception ex) {
            java.util.logging.Logger.getLogger(BookContent.class.getName())
                    .log(java.util.logging.Level.WARNING, "Nao deu pra guardar a copia do conteudo", ex);
        }
    }

    /** Copia tudo de seed/ do jar pra pasta. Devolve quantos arquivos (0 = programa sem conteudo: nao mexe na copia). */
    static int copyFromJar(Path jar, Path folder) throws IOException {
        int count = 0;
        try (JarFile jf = new JarFile(jar.toFile())) {
            Enumeration<JarEntry> entries = jf.entries();
            while (entries.hasMoreElements()) {
                JarEntry e = entries.nextElement();
                if (e.isDirectory() || !e.getName().startsWith("seed/")) continue;
                Path target = folder.resolve(e.getName().substring("seed/".length())).normalize();
                if (!target.startsWith(folder)) continue;
                Files.createDirectories(target.getParent());
                try (InputStream in = jf.getInputStream(e)) {
                    com.vttcaseiro.library.AtomicFiles.writeString(target, new String(in.readAllBytes(), StandardCharsets.UTF_8));
                }
                count++;
            }
        }
        return count;
    }
}
