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
 */
final class BookContent {
    private BookContent() {
    }

    static Path folder() {
        return Path.of(System.getProperty("user.home"), ".vttcaseiro", "conteudo");
    }

    /** Le "/seed/..." do programa ou, se ele veio sem, da copia guardada. */
    static String read(String path) throws IOException {
        try (InputStream in = BookContent.class.getResourceAsStream(path)) {
            if (in != null) return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        return readCopy(folder(), path);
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
