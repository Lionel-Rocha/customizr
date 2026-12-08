package com.vttcaseiro.importer;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * O gerador do Azgaar (Fantasy Map Generator, licenca MIT) que vem dentro do instalador, na pasta "azgaar" ao lado do
 * programa. O navegador nao roda o site direto do disco (modulos do JavaScript), entao um servidorzinho so deste PC
 * (127.0.0.1, ninguem de fora alcanca) entrega os arquivos. Sem a pasta, o programa usa o site oficial como antes.
 */
public final class AzgaarOffline {
    /** Porta fixa (o navegador guarda as opcoes e o ultimo mapa do Azgaar por endereco); ocupada, usa outra. */
    static final int PORT = 55077;
    /** Caminho em que o site foi montado (igual ao do GitHub). */
    static final String PREFIX = "/Fantasy-Map-Generator/";
    private static ServerSocket server;
    private static String url;

    private static final Map<String, String> TYPES = Map.ofEntries(
            Map.entry("html", "text/html; charset=utf-8"), Map.entry("js", "text/javascript; charset=utf-8"),
            Map.entry("mjs", "text/javascript; charset=utf-8"), Map.entry("css", "text/css; charset=utf-8"),
            Map.entry("json", "application/json"), Map.entry("webmanifest", "application/manifest+json"),
            Map.entry("svg", "image/svg+xml"), Map.entry("png", "image/png"), Map.entry("jpg", "image/jpeg"),
            Map.entry("jpeg", "image/jpeg"), Map.entry("webp", "image/webp"), Map.entry("gif", "image/gif"),
            Map.entry("ico", "image/x-icon"), Map.entry("woff", "font/woff"), Map.entry("woff2", "font/woff2"),
            Map.entry("ttf", "font/ttf"), Map.entry("txt", "text/plain; charset=utf-8"), Map.entry("map", "application/json"),
            Map.entry("wasm", "application/wasm"), Map.entry("mp3", "audio/mpeg"), Map.entry("xml", "application/xml"));

    private AzgaarOffline() {
    }

    /** Pasta do Azgaar embutido (com index.html), se este programa tiver uma. */
    public static Optional<Path> folder() {
        String forced = System.getProperty("vtt.azgaar");
        if (forced != null && !forced.isBlank()) return valid(Path.of(forced));
        try {
            Path jar = Path.of(AzgaarOffline.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            Path dir = Files.isDirectory(jar) ? jar : jar.getParent(); // instalado: app\customizr.jar -> app\azgaar
            return dir == null ? Optional.empty() : valid(dir.resolve("azgaar"));
        } catch (RuntimeException | java.net.URISyntaxException ex) {
            return Optional.empty();
        }
    }

    private static Optional<Path> valid(Path dir) {
        return Files.isRegularFile(dir.resolve("index.html")) ? Optional.of(dir) : Optional.empty();
    }

    /** Endereco do Azgaar embutido (liga o servidor na primeira vez); vazio = este programa nao tem a copia. */
    public static synchronized Optional<String> url() {
        if (url != null) return Optional.of(url);
        Optional<Path> dir = folder();
        if (dir.isEmpty()) return Optional.empty();
        try {
            server = start(dir.get(), PORT);
        } catch (IOException busy) {
            try {
                server = start(dir.get(), 0);
            } catch (IOException ex) {
                return Optional.empty();
            }
        }
        url = "http://127.0.0.1:" + server.getLocalPort() + PREFIX;
        return Optional.of(url);
    }

    /** Servidor bem simples (socket comum, uma thread por conexao): so GET/HEAD de arquivos da pasta. */
    static ServerSocket start(Path root, int port) throws IOException {
        ServerSocket s = new ServerSocket(port, 64, InetAddress.getLoopbackAddress());
        Path base = root.toAbsolutePath().normalize();
        Thread accept = new Thread(() -> {
            while (!s.isClosed()) {
                try {
                    Socket c = s.accept();
                    Thread t = new Thread(() -> handle(base, c), "azgaar-local");
                    t.setDaemon(true);
                    t.start();
                } catch (IOException ex) {
                    // fechou
                }
            }
        }, "azgaar-local-porta");
        accept.setDaemon(true);
        accept.start();
        return s;
    }

    private static void handle(Path base, Socket c) {
        try (c; InputStream in = new BufferedInputStream(c.getInputStream()); OutputStream out = new BufferedOutputStream(c.getOutputStream())) {
            c.setSoTimeout(15_000);
            // varios pedidos na mesma conexao (keep-alive): o navegador pede centenas de arquivos
            while (true) {
                String line = readLine(in);
                if (line == null || line.isEmpty()) return;
                boolean close = false;
                String header;
                int headers = 0;
                while ((header = readLine(in)) != null && !header.isEmpty()) {
                    if (++headers > 100) return; // pedido sem fim: corta
                    if (header.toLowerCase(Locale.ROOT).startsWith("connection:") && header.toLowerCase(Locale.ROOT).contains("close")) close = true;
                }
                String[] parts = line.split(" ");
                if (parts.length < 2) return;
                String method = parts[0];
                if (!"GET".equals(method) && !"HEAD".equals(method)) {
                    reply(out, 405, "text/plain", null, true);
                    return;
                }
                Path file;
                try {
                    file = resolve(base, new URI(parts[1]));
                } catch (java.net.URISyntaxException | RuntimeException ex) {
                    file = null; // endereco estranho (ex.: caractere que o Windows nao aceita em nome de arquivo): 404
                }
                if (file == null || !Files.isRegularFile(file)) {
                    reply(out, 404, "text/plain", null, close);
                } else {
                    String name = file.getFileName().toString();
                    int dot = name.lastIndexOf('.');
                    String ext = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
                    reply(out, 200, TYPES.getOrDefault(ext, "application/octet-stream"), "HEAD".equals(method) ? null : file, close);
                    if ("HEAD".equals(method)) out.flush();
                }
                if (close) return;
            }
        } catch (IOException ex) {
            // navegador fechou a conexao
        }
    }

    private static void reply(OutputStream out, int code, String type, Path body, boolean close) throws IOException {
        long size = body == null ? 0 : Files.size(body);
        String status = code == 200 ? "OK" : code == 404 ? "Not Found" : "Method Not Allowed";
        String head = "HTTP/1.1 " + code + " " + status + "\r\nContent-Type: " + type + "\r\nContent-Length: " + size
                + "\r\nCache-Control: no-cache\r\nConnection: " + (close ? "close" : "keep-alive") + "\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.US_ASCII));
        if (body != null) Files.copy(body, out);
        out.flush();
    }

    /** Uma linha do pedido (ate \r\n); null se a conexao acabou. */
    private static String readLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        int b;
        while ((b = in.read()) >= 0) {
            if (b == '\n') return sb.toString();
            if (b != '\r') sb.append((char) b);
            if (sb.length() > 8192) throw new IOException("linha grande demais");
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    /** Caminho do pedido dentro da pasta (null se tentar sair dela). "/" vira index.html. */
    static Path resolve(Path base, URI uri) {
        String p = uri.getPath() == null ? "/" : uri.getPath();
        // o site foi montado pra morar em /Fantasy-Map-Generator/ (como no GitHub): os arquivos pedem esse caminho
        if (p.startsWith(PREFIX)) p = p.substring(PREFIX.length() - 1);
        if (p.endsWith("/")) p += "index.html";
        try {
            Path f = base.resolve(p.substring(1)).normalize();
            return f.startsWith(base) ? f : null;
        } catch (java.nio.file.InvalidPathException ex) {
            return null; // caractere que o Windows nao aceita em nome de arquivo
        }
    }

    /** Desliga o servidor (testes). */
    static synchronized void stop() {
        if (server != null) {
            try {
                server.close();
            } catch (IOException ignored) {
                // ja fechado
            }
        }
        server = null;
        url = null;
    }
}
