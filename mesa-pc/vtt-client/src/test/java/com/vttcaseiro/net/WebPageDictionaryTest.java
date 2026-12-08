package com.vttcaseiro.net;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Dicionario da pagina do navegador: o do programa + o so da pagina (que vence). */
class WebPageDictionaryTest {

    private static Map<String, String> read(String json) {
        return new Gson().fromJson(json, new TypeToken<Map<String, String>>() { }.getType());
    }

    private static Map<String, String> resource(String path) throws Exception {
        try (InputStream in = WebPageDictionaryTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path);
            return new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8),
                    new TypeToken<Map<String, String>>() { }.getType());
        }
    }

    @Test
    void mergesProgramAndPageDictionaries() throws Exception {
        for (String lang : new String[] {"en", "es"}) {
            Map<String, String> merged = read(new String(WebGateway.pageDictionary(lang), StandardCharsets.UTF_8));
            Map<String, String> program = resource("/i18n/" + lang + ".json");
            Map<String, String> page = resource("/web/i18n-" + lang + ".json");
            assertFalse(page.isEmpty(), lang);
            for (var e : page.entrySet()) assertEquals(e.getValue(), merged.get(e.getKey()), lang + ": " + e.getKey());
            for (var e : program.entrySet()) {
                if (!page.containsKey(e.getKey())) assertEquals(e.getValue(), merged.get(e.getKey()), lang + ": " + e.getKey());
            }
            assertEquals(lang.equals("en") ? "Search the chat (text or name)" : "Buscar en el chat (texto o nombre)",
                    merged.get("Buscar no chat (texto ou nome)"));
        }
    }

    @Test
    void pageDictionariesHaveTheSameKeysAndKeepPlaceholders() throws Exception {
        Map<String, String> en = resource("/web/i18n-en.json");
        Map<String, String> es = resource("/web/i18n-es.json");
        assertEquals(en.keySet(), es.keySet());
        for (Map<String, String> d : java.util.List.of(en, es)) {
            for (var e : d.entrySet()) {
                assertFalse(e.getValue().isBlank(), e.getKey());
                assertEquals(e.getKey().startsWith(" "), e.getValue().startsWith(" "), "espaco no comeco: " + e.getKey());
                assertEquals(e.getKey().endsWith(" "), e.getValue().endsWith(" "), "espaco no fim: " + e.getKey());
                assertEquals(e.getKey().contains("[[") , e.getValue().contains("[["), e.getKey());
            }
        }
    }

    @Test
    void servedOverHttp() throws Exception {
        WebGateway gw = new WebGateway(0, 1, null);
        gw.start();
        try (java.net.Socket s = new java.net.Socket("localhost", gw.getPort())) {
            s.getOutputStream().write("GET /i18n/es.json HTTP/1.1\r\nHost: x\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
            String all = new String(s.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(all.startsWith("HTTP/1.1 200"), all.lines().findFirst().orElse(""));
            assertTrue(all.contains("application/json"));
            assertEquals("Idioma", read(all.substring(all.indexOf("\r\n\r\n") + 4)).get("Idioma"));
        } finally {
            gw.stop();
        }
    }
}
