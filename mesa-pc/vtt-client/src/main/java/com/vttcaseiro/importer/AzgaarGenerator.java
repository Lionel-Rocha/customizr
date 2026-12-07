package com.vttcaseiro.importer;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;

/**
 * O gerador do Azgaar numa janela propria (sem barra de endereco), e quem avisa quando um mundo salvo nele chega na
 * pasta de downloads. O gerador continua sendo o site oficial: nada dele fica dentro do programa.
 */
public final class AzgaarGenerator {
    public static final String URL = "https://azgaar.github.io/Fantasy-Map-Generator/";

    private AzgaarGenerator() {
    }

    /** Endereco pra abrir: o Azgaar que vem dentro do programa (sem internet) ou, sem ele, o site oficial. */
    public static String url() {
        return AzgaarOffline.url().orElse(URL);
    }

    /** O gerador abre da copia que vem com o programa (funciona sem internet)? */
    public static boolean offline() {
        return AzgaarOffline.folder().isPresent();
    }

    /** Abre numa janela so dele (Edge ou Chrome em modo aplicativo). false = nao achou: abra no navegador comum. */
    public static boolean openWindow() {
        String url = url();
        for (String base : new String[]{System.getenv("ProgramFiles(x86)"), System.getenv("ProgramFiles"), System.getenv("LOCALAPPDATA")}) {
            if (base == null || base.isBlank()) continue;
            for (String exe : new String[]{"Microsoft/Edge/Application/msedge.exe", "Google/Chrome/Application/chrome.exe"}) {
                Path p = Path.of(base).resolve(exe);
                if (!Files.isRegularFile(p)) continue;
                try {
                    new ProcessBuilder(p.toString(), "--app=" + url, "--window-size=1400,900")
                            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
                    return true;
                } catch (IOException ex) {
                    // tenta o proximo
                }
            }
        }
        return false;
    }

    /** Pasta de downloads (a pessoa pode ter mudado de lugar: o Windows guarda qual e). */
    public static Path downloads() {
        Path standard = Path.of(System.getProperty("user.home"), "Downloads");
        if (!System.getProperty("os.name", "").startsWith("Windows")) return standard;
        try {
            Process p = new ProcessBuilder("reg", "query",
                    "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\User Shell Folders",
                    "/v", "{374DE290-123F-4565-9164-39C4925E467B}").redirectErrorStream(true).start();
            p.getOutputStream().close();
            // saida pequena: cabe toda no cano, da pra esperar antes de ler
            if (!p.waitFor(5, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return standard;
            }
            Path found = parseFolder(new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8), System.getenv());
            return found != null && Files.isDirectory(found) ? found : standard;
        } catch (IOException | RuntimeException ex) {
            return standard;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return standard;
        }
    }

    /** "...  REG_EXPAND_SZ    %USERPROFILE%\Downloads" -> a pasta (null se nao achar). */
    static Path parseFolder(String output, Map<String, String> env) {
        for (String line : output.split("\\R")) {
            int i = line.indexOf("_SZ");
            if (i < 0) continue;
            String value = line.substring(i + 3).strip();
            for (Map.Entry<String, String> e : env.entrySet()) {
                value = value.replaceAll("(?i)%" + java.util.regex.Pattern.quote(e.getKey()) + "%",
                        java.util.regex.Matcher.quoteReplacement(e.getValue()));
            }
            return value.isEmpty() || value.contains("%") ? null : Path.of(value);
        }
        return null;
    }

    /** Procura mundos do Azgaar que chegaram numa pasta depois de um momento. */
    public static final class Watch {
        private final Path dir;
        private final long since;
        private final Set<String> known = new HashSet<>();
        /** Tamanho visto da ultima vez: so vale quando para de crescer (terminou de baixar). */
        private final Map<String, Long> sizes = new HashMap<>();

        public Watch(Path dir, long sinceMillis) {
            this.dir = dir;
            this.since = sinceMillis;
        }

        /** Os que ficaram prontos desde a ultima olhada (cada um aparece uma vez; salvar de novo conta como novo). */
        public synchronized List<Path> poll() {
            List<Path> out = new ArrayList<>();
            try (Stream<Path> files = Files.list(dir)) {
                for (Path p : (Iterable<Path>) files::iterator) {
                    String name = p.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (!name.endsWith(".map") && !name.endsWith(".json") && !name.endsWith(".gz")) continue;
                    BasicFileAttributes a;
                    try {
                        a = Files.readAttributes(p, BasicFileAttributes.class);
                    } catch (IOException ex) {
                        continue; // sumiu ou ainda esta preso
                    }
                    if (!a.isRegularFile() || a.size() == 0 || a.lastModifiedTime().toMillis() < since) continue;
                    String key = name + "|" + a.size() + "|" + a.lastModifiedTime().toMillis();
                    if (known.contains(key)) continue;
                    Long before = sizes.put(name, a.size());
                    if (before == null || before != a.size()) continue;
                    try {
                        boolean azgaar = isAzgaar(p);
                        known.add(key);
                        if (azgaar) out.add(p);
                    } catch (IOException ex) {
                        // o navegador ainda esta com o arquivo: olha de novo depois
                    }
                }
            } catch (IOException | java.io.UncheckedIOException | java.util.ConcurrentModificationException ex) {
                // pasta indisponivel agora
            }
            return out;
        }
    }

    /** O comeco do arquivo e de um mundo do Azgaar (.map, ou JSON que da pra importar)? */
    static boolean isAzgaar(Path p) throws IOException {
        try (InputStream in = new BufferedInputStream(Files.newInputStream(p))) {
            in.mark(4);
            boolean gz = in.read() == 0x1f && in.read() == 0x8b;
            in.reset();
            String head = new String((gz ? new GZIPInputStream(in) : in).readNBytes(400), StandardCharsets.UTF_8)
                    .replace("﻿", "").stripLeading().toLowerCase(Locale.ROOT);
            return head.contains("azgaar") && (head.startsWith("{") || head.matches("(?s)[0-9][0-9.]*\\|.*"));
        }
    }
}
