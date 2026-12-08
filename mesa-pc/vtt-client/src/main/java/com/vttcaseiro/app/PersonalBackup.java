package com.vttcaseiro.app;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * "Levar minhas coisas pra outro computador": um .zip com as configuracoes (tema, atalhos, volume...), o cofre de
 * personagens, os icones de condicao, as figurinhas e os GIFs. As mesas NAO vao (elas tem o proprio backup). A
 * identidade (o id e a chave que provam que voce e voce nas mesas) so vai se a pessoa marcar.
 */
public final class PersonalBackup {

    static final String MARKER = "customizr-pessoal.txt";
    static final String PREFS_ENTRY = "preferencias.properties";
    /** Pastas dentro de ~/.vttcaseiro que vao junto. */
    static final List<String> FOLDERS = List.of("cofre", "condicoes", "figurinhas", "gifs", "modelos");
    static final List<String> IDENTITY = List.of("player-id.txt", "player-key.txt");
    /** Preferencias que so valem neste computador (posicao de janela, pasta de copia dos backups). */
    static final Set<String> MACHINE_PREFIXES = Set.of("janela.", "backupMirrorDir");
    static final long MAX_ENTRY = 200L * 1024 * 1024;

    public record Result(int prefs, int files, int skipped, boolean identity) {
    }

    private PersonalBackup() {
    }

    static boolean machineOnly(String key) {
        for (String p : MACHINE_PREFIXES) if (key.startsWith(p)) return true;
        return false;
    }

    /** Grava o .zip em {@code target} a partir da pasta {@code home} (~/.vttcaseiro). Devolve quantos arquivos foram. */
    public static int export(Path home, Path target, boolean withIdentity) throws IOException {
        int count = 0;
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(tmp))) {
            put(zip, MARKER, ("Customizr - configurações pessoais\n" + ErrorLog.versionText() + "\n")
                    .getBytes(StandardCharsets.UTF_8));
            Properties prefs = new Properties();
            Path prefsFile = home.resolve("prefs.properties");
            if (Files.isRegularFile(prefsFile)) {
                try (InputStream in = Files.newInputStream(prefsFile)) {
                    prefs.load(in);
                }
            }
            Properties keep = new Properties();
            for (String k : prefs.stringPropertyNames()) if (!machineOnly(k)) keep.setProperty(k, prefs.getProperty(k));
            java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
            keep.store(buf, "Customizr - preferências");
            put(zip, PREFS_ENTRY, buf.toByteArray());
            count++;
            for (String folder : FOLDERS) {
                Path dir = home.resolve(folder);
                if (!Files.isDirectory(dir)) continue;
                try (Stream<Path> files = Files.walk(dir)) {
                    for (Path f : files.filter(Files::isRegularFile).sorted().toList()) {
                        String rel = home.relativize(f).toString().replace('\\', '/');
                        zip.putNextEntry(new ZipEntry(rel));
                        Files.copy(f, zip);
                        zip.closeEntry();
                        count++;
                    }
                }
            }
            if (withIdentity) {
                for (String name : IDENTITY) {
                    Path f = home.resolve(name);
                    if (Files.isRegularFile(f)) {
                        put(zip, name, Files.readAllBytes(f));
                        count++;
                    }
                }
            }
        } catch (IOException | RuntimeException ex) {
            Files.deleteIfExists(tmp);
            throw ex;
        }
        Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return count;
    }

    private static void put(ZipOutputStream zip, String name, byte[] data) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(data);
        zip.closeEntry();
    }

    /** O .zip traz a identidade (pra perguntar antes de trocar)? Tambem confere se e mesmo um arquivo destes. */
    public static boolean hasIdentity(Path zipFile) throws IOException {
        boolean marker = false;
        boolean identity = false;
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(zipFile))) {
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                if (e.getName().equals(MARKER)) marker = true;
                if (IDENTITY.contains(e.getName())) identity = true;
            }
        }
        if (!marker) throw new IOException("Esse arquivo não é um de configurações do Customizr.");
        return identity;
    }

    /**
     * Traz as coisas do .zip pra {@code home}. Preferencias do arquivo valem por cima das daqui; arquivos que ja
     * existem aqui (um personagem do cofre, uma figurinha) ficam como estao. A identidade so se {@code takeIdentity}.
     * As preferencias novas vao pra {@code applyPrefs} (o programa grava do jeito dele).
     */
    public static Result importFrom(Path zipFile, Path home, boolean takeIdentity,
                                    java.util.function.Consumer<Properties> applyPrefs) throws IOException {
        hasIdentity(zipFile); // confere o marcador antes de mexer em qualquer coisa
        int prefs = 0;
        int files = 0;
        int skipped = 0;
        boolean identity = false;
        Path base = home.toAbsolutePath().normalize();
        List<String[]> identityFiles = new ArrayList<>();
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(zipFile))) {
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                if (e.isDirectory()) continue;
                String name = e.getName().replace('\\', '/');
                if (name.equals(PREFS_ENTRY)) {
                    Properties p = new Properties();
                    p.load(new java.io.ByteArrayInputStream(readLimited(zip)));
                    Properties keep = new Properties();
                    for (String k : p.stringPropertyNames()) if (!machineOnly(k)) keep.setProperty(k, p.getProperty(k));
                    applyPrefs.accept(keep);
                    prefs = keep.size();
                    continue;
                }
                if (IDENTITY.contains(name)) {
                    if (takeIdentity) {
                        identityFiles.add(new String[] {name, new String(readLimited(zip), StandardCharsets.UTF_8)});
                    }
                    continue;
                }
                String top = name.contains("/") ? name.substring(0, name.indexOf('/')) : "";
                if (!FOLDERS.contains(top)) continue; // so as pastas conhecidas
                Path out = base.resolve(name).normalize();
                if (!out.startsWith(base.resolve(top)) || out.equals(base.resolve(top))) continue; // "../" nao sai da pasta
                if (Files.exists(out)) {
                    skipped++;
                    continue;
                }
                Files.createDirectories(out.getParent());
                try (OutputStream os = Files.newOutputStream(out, java.nio.file.StandardOpenOption.CREATE_NEW)) {
                    os.write(readLimited(zip));
                }
                files++;
            }
        }
        for (String[] f : identityFiles) {
            String value = f[1].strip();
            if (value.isEmpty() || value.length() > 200) continue;
            com.vttcaseiro.library.AtomicFiles.writeString(base.resolve(f[0]), value);
            identity = true;
        }
        return new Result(prefs, files, skipped, identity);
    }

    private static byte[] readLimited(ZipInputStream zip) throws IOException {
        byte[] data = zip.readNBytes((int) Math.min(Integer.MAX_VALUE - 8, MAX_ENTRY + 1));
        if (data.length > MAX_ENTRY) throw new IOException("Arquivo grande demais dentro do .zip.");
        return data;
    }
}
