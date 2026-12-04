package com.vttcaseiro.fivetools;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * De onde vem a pasta {@code data} do 5etools: o zip do espelho no GitHub (baixado uma vez e guardado, pra escolher
 * outros livros sem baixar de novo) ou uma pasta que a pessoa ja tem.
 */
public final class FiveToolsSource {

    /** O espelho do codigo do 5etools no GitHub (o mesmo que o Compendium5e usa); o segundo e o mesmo zip, direto. */
    static final List<String> URLS = List.of(
            "https://github.com/5etools-mirror-3/5etools-src/archive/refs/heads/main.zip",
            "https://codeload.github.com/5etools-mirror-3/5etools-src/zip/refs/heads/main");
    /** Mais que isso nao e o zip do 5etools (hoje ele tem bem menos). */
    static final long MAX_BYTES = 2L * 1024 * 1024 * 1024;
    /** Um arquivo de dados de mais de 200 MB nao e do 5etools. */
    static final long MAX_ENTRY = 200L * 1024 * 1024;

    private FiveToolsSource() {}

    /** Onde o zip fica guardado. */
    public static Path savedZip() {
        return Path.of(System.getProperty("user.home"), ".vttcaseiro", "5etools", "5etools-src.zip");
    }

    /** Baixa o zip pra {@code target} (troca so no fim). {@code progress} recebe os bytes ja baixados. */
    public static void download(Path target, LongConsumer progress, BooleanSupplier cancelled) throws IOException {
        Files.createDirectories(target.getParent());
        Path part = target.resolveSibling(target.getFileName() + ".parte");
        IOException last = null;
        for (String url : URLS) {
            try (InputStream in = open(url)) {
                save(in, part, progress, cancelled);
                try (ZipFile zip = new ZipFile(part.toFile())) {
                    if (zipData(zip).read("books.json") == null) throw new IOException("o zip não tem a pasta data do 5etools");
                } catch (java.util.zip.ZipException ex) {
                    throw new IOException("o download não é um zip (a rede pode ter devolvido outra página)");
                }
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (IOException ex) {
                Files.deleteIfExists(part);
                if (cancelled.getAsBoolean()) throw new IOException("cancelado");
                last = ex;
            }
        }
        throw last != null ? last : new IOException("não deu pra baixar");
    }

    static void save(InputStream in, Path part, LongConsumer progress, BooleanSupplier cancelled) throws IOException {
        long total = 0;
        try (OutputStream out = Files.newOutputStream(part)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (cancelled.getAsBoolean()) throw new IOException("cancelado");
                total += n;
                if (total > MAX_BYTES) throw new IOException("o arquivo veio grande demais");
                out.write(buf, 0, n);
                progress.accept(total);
            }
        }
    }

    /** Abre o endereco seguindo os desvios so pros servidores do GitHub, sempre com https. */
    private static InputStream open(String address) throws IOException {
        URL url = URI.create(address).toURL();
        for (int hop = 0; hop < 5; hop++) {
            if (!trusted(url)) throw new IOException("o download foi desviado pra um endereço desconhecido");
            HttpURLConnection con = (HttpURLConnection) url.openConnection();
            con.setInstanceFollowRedirects(false);
            con.setConnectTimeout(15_000);
            con.setReadTimeout(60_000);
            con.setRequestProperty("User-Agent", "Customizr");
            int code = con.getResponseCode();
            if (code == 200) return con.getInputStream();
            String next = con.getHeaderField("Location");
            con.disconnect();
            if (code < 300 || code >= 400 || next == null) throw new IOException("o GitHub respondeu " + code);
            try {
                url = url.toURI().resolve(next).toURL();
            } catch (java.net.URISyntaxException | IllegalArgumentException ex) {
                throw new IOException("endereço de download estranho");
            }
        }
        throw new IOException("desvios demais no download");
    }

    static boolean trusted(URL url) {
        String host = url.getHost().toLowerCase(java.util.Locale.ROOT);
        return "https".equals(url.getProtocol())
                && (host.equals("github.com") || host.equals("codeload.github.com") || host.endsWith(".githubusercontent.com"));
    }

    /** Os arquivos de {@code <pasta>/data/} de dentro do zip (o zip do GitHub tem uma pasta com o nome do projeto). */
    public static FiveToolsPack.Data zipData(ZipFile zip) {
        Map<String, ZipEntry> files = new HashMap<>();
        Pattern inData = Pattern.compile("^[^/]+/data/(.+\\.json)$");
        var entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry e = entries.nextElement();
            Matcher m = inData.matcher(e.getName());
            if (!e.isDirectory() && m.matches() && !m.group(1).contains("..")) files.putIfAbsent(m.group(1), e);
        }
        return path -> {
            ZipEntry e = files.get(path);
            if (e == null) return null;
            if (e.getSize() > MAX_ENTRY) throw new IOException("arquivo grande demais no zip: " + path);
            try (InputStream in = zip.getInputStream(e)) {
                byte[] bytes = in.readNBytes((int) MAX_ENTRY + 1);
                if (bytes.length > MAX_ENTRY) throw new IOException("arquivo grande demais no zip: " + path);
                return new String(bytes, StandardCharsets.UTF_8);
            }
        };
    }

    /** Uma pasta ja baixada: a {@code data} mesmo ou a de cima dela. Null = nao e do 5etools. */
    public static FiveToolsPack.Data folderData(Path folder) {
        Path data = Files.isRegularFile(folder.resolve("books.json")) ? folder
                : Files.isRegularFile(folder.resolve("data").resolve("books.json")) ? folder.resolve("data") : null;
        if (data == null) return null;
        Path root = data.toAbsolutePath().normalize();
        return path -> {
            Path f = root.resolve(path).normalize();
            if (!f.startsWith(root) || !Files.isRegularFile(f)) return null;
            if (Files.size(f) > MAX_ENTRY) throw new IOException("arquivo grande demais: " + path);
            return Files.readString(f, StandardCharsets.UTF_8);
        };
    }
}
