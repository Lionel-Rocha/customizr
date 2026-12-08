package com.vttcaseiro.importer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Azgaar embutido: servidorzinho so deste PC que entrega a copia que vem com o programa. */
class AzgaarOfflineTest {
    @AfterEach
    void off() {
        AzgaarOffline.stop();
        System.clearProperty("vtt.azgaar");
    }

    @Test
    void servesTheBundledCopyWithTheRightTypesAndNothingOutsideIt(@TempDir Path dir) throws Exception {
        Path site = Files.createDirectories(dir.resolve("azgaar"));
        Files.writeString(site.resolve("index.html"), "<html>fmg</html>");
        Files.createDirectories(site.resolve("modules"));
        Files.writeString(site.resolve("modules").resolve("main-ABC.js"), "export const x = 1;");
        Files.writeString(dir.resolve("segredo.txt"), "nao pode sair");
        System.setProperty("vtt.azgaar", site.toString());

        String url = AzgaarOffline.url().orElseThrow();
        assertTrue(url.startsWith("http://127.0.0.1:"), url);
        assertEquals(url, AzgaarOffline.url().orElseThrow(), "liga uma vez so");
        Got index = get(url);
        assertEquals(200, index.code());
        assertEquals("<html>fmg</html>", index.body());
        assertTrue(index.type().startsWith("text/html"));
        Got js = get(url + "modules/main-ABC.js");
        assertEquals(200, js.code());
        assertTrue(js.type().startsWith("text/javascript"), "modulo precisa desse tipo");
        assertEquals(404, get(url + "nao-existe.js").code());

        Path base = site.toAbsolutePath().normalize();
        assertNull(AzgaarOffline.resolve(base, new URI("http://x/../segredo.txt")));
        assertNull(AzgaarOffline.resolve(base, new URI("http://x/modules/../../segredo.txt")));
        assertEquals(base.resolve("index.html"), AzgaarOffline.resolve(base, new URI("http://x/")));
        assertEquals(base.resolve("modules/main-ABC.js"), AzgaarOffline.resolve(base, new URI("http://x/Fantasy-Map-Generator/modules/main-ABC.js")));
        // caractere que o Windows nao aceita em nome de arquivo: 404, sem derrubar nada
        if (System.getProperty("os.name", "").startsWith("Windows")) assertNull(AzgaarOffline.resolve(base, new URI("http://x/a:b%3F.js")));
        assertEquals(404, get(url + "a:b*.js").code());
        assertEquals(200, get(url).code(), "continua respondendo");
        assertTrue(url.endsWith("/Fantasy-Map-Generator/"), url);
    }

    private record Got(int code, String type, String body) {
    }

    private static Got get(String url) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) URI.create(url).toURL().openConnection();
        int code = c.getResponseCode();
        String body = code == 200 ? new String(c.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8) : "";
        String type = c.getContentType() == null ? "" : c.getContentType();
        c.disconnect();
        return new Got(code, type, body);
    }

    @Test
    void withoutTheCopyItUsesTheOfficialSite(@TempDir Path dir) {
        System.setProperty("vtt.azgaar", dir.resolve("nao-tem").toString());
        assertTrue(AzgaarOffline.url().isEmpty());
        assertEquals(AzgaarGenerator.URL, AzgaarGenerator.url());
    }
}
