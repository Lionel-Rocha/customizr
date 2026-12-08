package com.vttcaseiro.app;

import com.vttcaseiro.relay.RelayInvite;
import javafx.geometry.Rectangle2D;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** Janela lembrada, teste de conexao, relatorio de erro e configuracoes levadas pra outro computador. */
class UtilitiesTest {

    // ---- janela ----

    @Test
    void windowStaysWhereItWasWhenTheMonitorStillExists() {
        List<Rectangle2D> screens = List.of(new Rectangle2D(0, 0, 1920, 1040), new Rectangle2D(1920, 0, 1280, 984));
        WindowMemory.Bounds saved = new WindowMemory.Bounds(2000, 50, 1000, 700, true);
        WindowMemory.Bounds at = WindowMemory.fit(saved, screens);
        assertEquals(saved, at);
        assertEquals(saved, WindowMemory.Bounds.decode(saved.encode()));
    }

    @Test
    void windowOnAMonitorThatIsGoneIsNotUsed() {
        List<Rectangle2D> screens = List.of(new Rectangle2D(0, 0, 1920, 1040));
        assertNull(WindowMemory.fit(new WindowMemory.Bounds(2500, 50, 1000, 700, false), screens));
        assertNull(WindowMemory.fit(null, screens));
        assertNull(WindowMemory.Bounds.decode("lixo"));
        assertNull(WindowMemory.Bounds.decode("1;2;50;50;false")); // pequena demais
    }

    @Test
    void windowBiggerThanTheMonitorShrinksToFit() {
        List<Rectangle2D> screens = List.of(new Rectangle2D(0, 0, 1366, 728));
        WindowMemory.Bounds at = WindowMemory.fit(new WindowMemory.Bounds(1000, 20, 1920, 1040, false), screens);
        assertEquals(new WindowMemory.Bounds(0, 0, 1366, 728, false), at);
    }

    // ---- conexao ----

    private static ConnectionCheck.Probe probe(boolean internet, boolean dns, boolean cloud, long ms) {
        return new ConnectionCheck.Probe() {
            @Override
            public long connectMs(String host, int port, int timeoutMs) throws IOException {
                boolean ok = host.equals("1.1.1.1") || host.equals("8.8.8.8") ? internet : cloud;
                if (!ok) throw new IOException("recusou");
                return ms;
            }

            @Override
            public void resolve(String host) throws IOException {
                if (!dns) throw new IOException("sem dns");
            }
        };
    }

    private static final Optional<RelayInvite.Address> CLOUD = Optional.of(new RelayInvite.Address("ponte.exemplo", 40095));

    @Test
    void allGoodSaysSo() {
        var items = ConnectionCheck.run(probe(true, true, true, 40), CLOUD,
                new ConnectionCheck.Status(true, false, "ponte ABC", null, 0, 60));
        assertEquals("Tudo certo com a conexão.", ConnectionCheck.summary(items));
        assertTrue(items.stream().noneMatch(i -> i.level() == ConnectionCheck.Level.FALHOU));
    }

    @Test
    void noInternetIsTheFirstProblemAndTheServerIsNotBlamed() {
        var items = ConnectionCheck.run(probe(false, false, false, 40), CLOUD, ConnectionCheck.Status.none());
        assertEquals("Problema: internet.", ConnectionCheck.summary(items));
        var server = items.stream().filter(i -> i.title().equals("Servidor online")).findFirst().orElseThrow();
        assertEquals(ConnectionCheck.Level.INFO, server.level());
    }

    @Test
    void serverDownAndSlowTableAreReported() {
        var items = ConnectionCheck.run(probe(true, true, false, 40), CLOUD,
                new ConnectionCheck.Status(true, false, null, null, 0, 900));
        assertEquals("Problema: servidor online.", ConnectionCheck.summary(items));
        assertTrue(ConnectionCheck.asText(items).contains("[aviso] Mesa"));
        var dnsBad = ConnectionCheck.run(probe(true, false, true, 40), Optional.empty(), ConnectionCheck.Status.none());
        assertEquals("Problema: nomes de site (dns).", ConnectionCheck.summary(dnsBad));
    }

    // ---- relatorio ----

    @Test
    void reportHasTheLastErrorWithoutSecretsOrHomeFolder(@TempDir Path logs) throws IOException {
        String home = System.getProperty("user.home");
        Files.writeString(logs.resolve("erro-2026-12-01_10-00-00.txt"), "Customizr\nOnde: velho\n", StandardCharsets.UTF_8);
        Files.writeString(logs.resolve("erro-2026-12-08_10-00-00.txt"), "Customizr\nOnde: conectar\n"
                + "java.io.IOException: falhou em " + home + "\\mesas\n\tat a.B.c(B.java:1)\n"
                + "----- o que aconteceu antes -----\nlinha que nao vai\n", StandardCharsets.UTF_8);
        String key = "a1b2c3d4e5f6a7b8c9d0a1b2c3d4e5f6a7b8c9d0";
        String text = ErrorReport.build(logs, List.of("conectou com chave=segredo123\n", "token " + key + "\n"), null);
        assertTrue(text.contains("Onde: conectar"));
        assertFalse(text.contains("Onde: velho"));
        assertFalse(text.contains("linha que nao vai"));
        assertFalse(text.contains(home), "a pasta do usuario tem o nome da pessoa");
        assertFalse(text.contains("segredo123"));
        assertFalse(text.contains(key));
        assertEquals("NomeDeClasseMuitoCompridoSemNumeroNenhum", ErrorReport.clean("NomeDeClasseMuitoCompridoSemNumeroNenhum"));
    }

    @Test
    void reportWithoutErrorsSaysSo(@TempDir Path logs) {
        assertTrue(ErrorReport.build(logs, List.of(), null).contains("Nenhum erro anotado."));
    }

    // ---- minhas configuracoes ----

    @Test
    void personalSettingsGoAndComeBackWithoutTouchingWhatExists(@TempDir Path tmp) throws IOException {
        Path from = tmp.resolve("pc1");
        Files.createDirectories(from.resolve("figurinhas"));
        Files.createDirectories(from.resolve("cofre/Ana-1"));
        Files.createDirectories(from.resolve("conteudo"));
        Files.writeString(from.resolve("figurinhas/a.png"), "A");
        Files.writeString(from.resolve("cofre/Ana-1/ficha.json"), "{\"nome\":\"Ana\"}");
        Files.writeString(from.resolve("conteudo/livro.json"), "nao vai");
        Files.writeString(from.resolve("player-id.txt"), "id-do-pc1");
        Files.writeString(from.resolve("player-key.txt"), "chave-do-pc1");
        Properties p = new Properties();
        p.setProperty("tema", "claro");
        p.setProperty("janela.mesa", "0;0;800;600;false");
        try (var out = Files.newOutputStream(from.resolve("prefs.properties"))) {
            p.store(out, null);
        }
        Path zip = tmp.resolve("minhas.zip");
        PersonalBackup.export(from, zip, false);
        assertFalse(PersonalBackup.hasIdentity(zip));

        Path to = tmp.resolve("pc2");
        Files.createDirectories(to.resolve("figurinhas"));
        Files.writeString(to.resolve("figurinhas/a.png"), "JA TINHA");
        Properties got = new Properties();
        PersonalBackup.Result r = PersonalBackup.importFrom(zip, to, true, got::putAll);
        assertEquals("claro", got.getProperty("tema"));
        assertNull(got.getProperty("janela.mesa"), "posicao da janela e deste computador");
        assertEquals("JA TINHA", Files.readString(to.resolve("figurinhas/a.png")));
        assertEquals("{\"nome\":\"Ana\"}", Files.readString(to.resolve("cofre/Ana-1/ficha.json")));
        assertFalse(Files.exists(to.resolve("conteudo")));
        assertFalse(Files.exists(to.resolve("player-id.txt")));
        assertEquals(1, r.files());
        assertEquals(1, r.skipped());
        assertFalse(r.identity());

        Path zipId = tmp.resolve("com-id.zip");
        PersonalBackup.export(from, zipId, true);
        assertTrue(PersonalBackup.hasIdentity(zipId));
        PersonalBackup.importFrom(zipId, to, false, x -> { });
        assertFalse(Files.exists(to.resolve("player-key.txt")), "so troca a identidade se a pessoa quiser");
        assertTrue(PersonalBackup.importFrom(zipId, to, true, x -> { }).identity());
        assertEquals("chave-do-pc1", Files.readString(to.resolve("player-key.txt")));
    }

    @Test
    void zipThatTriesToLeaveTheFolderOrIsNotOursIsRefused(@TempDir Path tmp) throws IOException {
        Path bad = tmp.resolve("ruim.zip");
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(bad))) {
            z.putNextEntry(new ZipEntry(PersonalBackup.MARKER));
            z.closeEntry();
            z.putNextEntry(new ZipEntry("figurinhas/../../fora.txt"));
            z.write("x".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            z.putNextEntry(new ZipEntry("outra/coisa.txt"));
            z.closeEntry();
        }
        Path home = tmp.resolve("home");
        Files.createDirectories(home);
        PersonalBackup.Result r = PersonalBackup.importFrom(bad, home, false, x -> { });
        assertEquals(0, r.files());
        assertFalse(Files.exists(tmp.resolve("fora.txt")));
        assertFalse(Files.exists(home.resolve("outra")));

        Path notOurs = tmp.resolve("outro.zip");
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(notOurs))) {
            z.putNextEntry(new ZipEntry("x.txt"));
            z.closeEntry();
        }
        assertThrows(IOException.class, () -> PersonalBackup.importFrom(notOurs, home, false, x -> { }));
    }
}
