package com.vttcaseiro.relay;

import com.vttcaseiro.app.RelaySettings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** A ponte aberta pra internet: chave dos mestres, limites, conexoes travadas e convite. */
class PublicRelayTest {

    private static final String KEY = "chave-so-de-teste-123456";
    private static final String SECRET = "segredoDeTeste0123456789";
    private final List<AutoCloseable> open = new ArrayList<>();

    @AfterEach
    void closeAll() throws Exception {
        for (AutoCloseable c : open.reversed()) c.close();
    }

    private static void waitFor(Callable<Boolean> c, String what) throws Exception {
        long end = System.currentTimeMillis() + 15_000;
        while (!c.call()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(10);
        }
    }

    private RelayServer relay(RelayServer.Options options) throws IOException {
        RelayServer r = new RelayServer(0, options);
        open.add(r);
        return r;
    }

    private RelayServer relay(String key) throws IOException {
        RelayServer r = relay(new RelayServer.Options(key, 0, null));
        r.start();
        return r;
    }

    private RelayHostLink link(int port, String code, String secret, String key, boolean tls, List<Socket> accepted,
                               List<String> status) {
        RelayHostLink l = new RelayHostLink("127.0.0.1", port, code, secret, key, tls,
                (s, ip) -> accepted.add(s), (s, ip) -> accepted.add(s), status::add);
        open.add(l::stop);
        return l;
    }

    private RelayHostLink link(RelayServer r, String code, String key, List<Socket> accepted) {
        return link(r.getPort(), code, SECRET, key, false, accepted, new CopyOnWriteArrayList<>());
    }

    private Socket raw(RelayServer r, String line) throws IOException {
        Socket s = new Socket("127.0.0.1", r.getPort());
        open.add(s);
        s.setSoTimeout(15_000);
        if (line != null) {
            s.getOutputStream().write((line + "\n").getBytes(StandardCharsets.US_ASCII));
            s.getOutputStream().flush();
        }
        return s;
    }

    private static String line(Socket s) throws IOException {
        return RelayServer.readLineUtf8(s.getInputStream(), 1024);
    }

    /** O outro lado fechou? (fim normal ou conexao cortada) */
    private static boolean ended(Socket s) {
        try {
            return s.getInputStream().read() < 0;
        } catch (java.net.SocketTimeoutException ex) {
            return false;
        } catch (IOException ex) {
            return true;
        }
    }

    // ---------------------------------------------------------------- chave

    @Test
    void onlyMastersWithTheKeyOpenATable() throws Exception {
        RelayServer r = relay(KEY);
        List<Socket> accepted = new CopyOnWriteArrayList<>();
        RelayHostLink.RefusedException none = assertThrows(RelayHostLink.RefusedException.class,
                () -> link(r, "AAA-111", "", accepted).start(true));
        assertTrue(none.getMessage().contains("pede a chave"), none.getMessage());
        RelayHostLink.RefusedException wrong = assertThrows(RelayHostLink.RefusedException.class,
                () -> link(r, "AAA-111", "outra-chave-qualquer-1234", accepted).start(true));
        assertTrue(wrong.getMessage().contains("errada"), wrong.getMessage());
        Socket old = raw(r, "CUSTOMIZR-HOST AAA-111 " + SECRET);
        assertTrue(line(old).startsWith("ERR "), "o jeito antigo nao fura a chave");
        assertEquals(0, r.mesaCount());

        assertTrue(link(r, "AAA-111", "  " + KEY + " ", accepted).start(true));
        waitFor(() -> r.mesaCount() == 1, "mesa aberta");
        // o jogador entra sem chave nenhuma
        RelayHostLink.Joined player = RelayHostLink.joinTable("127.0.0.1", r.getPort(), " aaa-111 ");
        open.add(player.socket());
        assertFalse(player.tls());
    }

    @Test
    void anOpenRelayLetsAMasterWithoutTheKeyPlayButNotStealACodeOrGuessTheKey() throws Exception {
        RelayServer r = relay(new RelayServer.Options(KEY, 0, null, true));
        r.start();
        List<Socket> accepted = new CopyOnWriteArrayList<>();
        // sem chave nenhuma: abre (a mesa fica online enquanto o mestre estiver nela)
        assertTrue(link(r, "AAA-111", "", accepted).start(true));
        waitFor(() -> r.mesaCount() == 1, "mesa aberta sem chave");
        RelayHostLink.Joined player = RelayHostLink.joinTable("127.0.0.1", r.getPort(), "AAA-111");
        open.add(player.socket());
        // chave errada continua errada (nao vira "sem chave")
        RelayHostLink.RefusedException wrong = assertThrows(RelayHostLink.RefusedException.class,
                () -> link(r, "BBB-222", "outra-chave-qualquer-1234", accepted).start(true));
        assertTrue(wrong.getMessage().contains("errada"), wrong.getMessage());
        // o codigo de outro mestre nao muda de dono
        RelayHostLink.RefusedException taken = assertThrows(RelayHostLink.RefusedException.class,
                () -> link(r.getPort(), "AAA-111", "outroSegredoQualquer12345", "", false, accepted,
                        new CopyOnWriteArrayList<>()).start(true));
        assertTrue(taken.getMessage().contains("em uso"), taken.getMessage());
        // com a chave tambem abre
        assertTrue(link(r, "CCC-333", KEY, accepted).start(true));
        waitFor(() -> r.mesaCount() == 2, "mesa com chave");
    }

    @Test
    void anOpenRelayHasRoomOnlyForSomeTablesWithoutTheKey() throws Exception {
        RelayServer r = relay(new RelayServer.Options(KEY, 0, null, true));
        r.start();
        List<Socket> accepted = new CopyOnWriteArrayList<>();
        for (int i = 0; i < RelayServer.MAX_OPEN_MESAS; i++) {
            assertTrue(link(r.getPort(), String.format("OPN-%03d", i), SECRET + i, "", false, accepted,
                    new CopyOnWriteArrayList<>()).start(true));
        }
        waitFor(() -> r.mesaCount() == RelayServer.MAX_OPEN_MESAS, "mesas abertas");
        IOException full = assertThrows(IOException.class, () -> link(r, "OPN-999", "", accepted).start(false));
        assertTrue(full.getMessage().contains("cheia"), full.getMessage());
        assertTrue(link(r, "KEY-001", KEY, accepted).start(true), "quem tem a chave ainda entra");
    }

    @Test
    void theOpenRelayIsOffUnlessAsked() {
        assertFalse(RelayServer.optionsFrom(Map.of("PONTE_CHAVE", KEY)).openHosting());
        assertTrue(RelayServer.optionsFrom(Map.of("PONTE_CHAVE", KEY, "PONTE_ABERTA", "sim")).openHosting());
    }

    @Test
    void theKeyNeverTravelsAndAnOldProofIsWorthless() throws Exception {
        RelayServer r = relay(KEY);
        Socket first = raw(r, "CUSTOMIZR-HOST2 AAA-111 " + SECRET + " PLAIN");
        String challenge = line(first).substring("CHALLENGE ".length());
        String proof = RelayKey.prove(KEY, challenge, "AAA-111", SECRET);
        assertFalse(proof.contains(KEY));
        Socket replay = raw(r, "CUSTOMIZR-HOST2 AAA-111 " + SECRET + " PLAIN");
        assertNotEquals(challenge, line(replay).substring("CHALLENGE ".length()));
        replay.getOutputStream().write(("PROOF " + proof + "\n").getBytes(StandardCharsets.US_ASCII));
        assertTrue(line(replay).contains("errada"));
        // e a prova de um codigo nao abre outro
        assertNotEquals(proof, RelayKey.prove(KEY, challenge, "BBB-222", SECRET));
        first.getOutputStream().write(("PROOF " + proof + "\n").getBytes(StandardCharsets.US_ASCII));
        assertEquals("OK", line(first));
    }

    @Test
    void theRelayTellsThePlayerThatTheTableIsEncrypted() throws Exception {
        RelayServer r = relay("");
        List<Socket> accepted = new CopyOnWriteArrayList<>();
        assertTrue(link(r.getPort(), "TLS-111", SECRET, "", true, accepted, new CopyOnWriteArrayList<>()).start(false));
        RelayHostLink.Joined player = RelayHostLink.joinTable("127.0.0.1", r.getPort(), "TLS-111");
        open.add(player.socket());
        assertTrue(player.tls());
        assertEquals("OK", line(raw(r, "CUSTOMIZR-JOIN TLS-111")), "programa antigo continua recebendo so OK");
    }

    @Test
    void aCodeStaysWithItsMasterWhileTheirInternetIsDown() throws Exception {
        RelayServer r = relay("");
        List<Socket> accepted = new CopyOnWriteArrayList<>();
        RelayHostLink mine = link(r, "AAA-111", "", accepted);
        mine.start();
        mine.stop();
        waitFor(() -> r.mesaCount() == 0, "saiu");
        RelayHostLink thief = link(r.getPort(), "AAA-111", "outroSegredo0123456789", "", false, accepted, new CopyOnWriteArrayList<>());
        assertTrue(assertThrows(RelayHostLink.RefusedException.class, thief::start).getMessage().contains("outro mestre"));
        assertTrue(link(r, "AAA-111", "", accepted).start(false), "o dono volta");
    }

    // ---------------------------------------------------------------- ligacao automatica

    @Test
    void keepsTryingUntilTheRelayIsUpAndComesBackAfterARestart() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort();
        }
        List<Socket> accepted = new CopyOnWriteArrayList<>();
        List<String> status = new CopyOnWriteArrayList<>();
        RelayHostLink l = link(port, "AAA-111", SECRET, KEY, false, accepted, status);
        assertThrows(IOException.class, () -> l.start(false), "pedido na mao: o erro aparece na hora");
        assertFalse(l.isRunning());
        assertFalse(l.start(true), "ainda nao entrou, mas segue tentando");
        assertTrue(l.isRunning());

        RelayServer first = new RelayServer(port, new RelayServer.Options(KEY, 0, null));
        first.start();
        waitFor(() -> first.mesaCount() == 1, "entrou quando a ponte ligou");
        first.close();
        RelayServer second = new RelayServer(port, new RelayServer.Options(KEY, 0, null));
        open.add(second);
        second.start();
        waitFor(() -> second.mesaCount() == 1, "voltou depois que a ponte reiniciou");
        l.stop();
        waitFor(() -> second.mesaCount() == 0, "fechou a mesa: sai da ponte");
    }

    // ---------------------------------------------------------------- conexoes travadas

    @Test
    void stuckConnectionsAreClosedAndWorkingOnesStay() throws Exception {
        RelayServer r = relay(new RelayServer.Options("", 0, null));
        r.useTimes(1500, 1500, 1500, 50);
        r.start();
        List<Socket> accepted = new CopyOnWriteArrayList<>();
        link(r, "AAA-111", "", accepted).start();

        // o PC do jogador desligou: o mestre continua mandando, mas do jogador nao vem mais nada
        Socket dead = RelayHostLink.join("127.0.0.1", r.getPort(), "AAA-111");
        open.add(dead);
        waitFor(() -> accepted.size() == 1, "jogador ligado");
        Socket toDead = accepted.get(0);
        Thread talker = new Thread(() -> {
            try {
                while (true) {
                    toDead.getOutputStream().write('x');
                    Thread.sleep(50);
                }
            } catch (IOException | InterruptedException closed) {
                // a ponte fechou
            }
        });
        talker.setDaemon(true);
        talker.start();

        // este conversa dos dois lados
        Socket alive = RelayHostLink.join("127.0.0.1", r.getPort(), "AAA-111");
        open.add(alive);
        waitFor(() -> accepted.size() == 2, "segundo jogador");
        Socket hostOfAlive = accepted.get(1);
        // este baixa um arquivo grande pelo navegador: so o mestre manda, e isso e normal
        Socket download = raw(r, null);
        download.getOutputStream().write("GET /x HTTP/1.1\r\nCookie: customizr_mesa=AAA-111\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
        waitFor(() -> accepted.size() == 3, "download");
        Socket hostOfDownload = accepted.get(2);

        long end = System.currentTimeMillis() + 4000;
        while (System.currentTimeMillis() < end) {
            alive.getOutputStream().write('a');
            hostOfAlive.getOutputStream().write('b');
            hostOfDownload.getOutputStream().write('c');
            assertEquals('a', hostOfAlive.getInputStream().read());
            assertEquals('b', alive.getInputStream().read());
            assertEquals('c', download.getInputStream().read());
            Thread.sleep(50);
        }
        talker.join(5000);
        assertFalse(talker.isAlive(), "a conexao do PC desligado foi fechada");
        assertEquals(2, r.tunnelCount(), "as outras duas continuam");
        waitFor(() -> r.tunnelCount() == 0, "paradas, elas tambem fecham");
    }

    @Test
    void sendingOneByteAtATimeDoesNotHoldAConnection() throws Exception {
        RelayServer r = relay(new RelayServer.Options("", 0, null));
        r.useTimes(60_000, 60_000, 800, 50);
        r.start();
        Socket slow = raw(r, null);
        assertThrows(IOException.class, () -> {
            for (int i = 0; i < 400; i++) {
                slow.getOutputStream().write('G');
                Thread.sleep(25);
            }
        });
        waitFor(() -> r.connectionCount() == 0, "liberou");
    }

    // ---------------------------------------------------------------- limites

    @Test
    void guessingDifferentCodesIsBlockedButWaitingForOneTableIsNot() throws Exception {
        RelayServer r = relay("");
        List<Socket> accepted = new CopyOnWriteArrayList<>();
        for (int i = 0; i < RelayLimits.MAX_WRONG_CODES * 2; i++) {
            assertTrue(line(raw(r, "CUSTOMIZR-JOIN2 AAA-111")).contains("não encontrada"), "esperando o mestre abrir");
        }
        link(r, "AAA-111", "", accepted).start();
        assertEquals("OK PLAIN", line(raw(r, "CUSTOMIZR-JOIN2 AAA-111")));
        for (int i = 0; i < RelayLimits.MAX_WRONG_CODES; i++) line(raw(r, "CUSTOMIZR-JOIN2 ZZZ-" + (100 + i)));
        assertTrue(line(raw(r, "CUSTOMIZR-JOIN2 AAA-111")).startsWith("BUSY muitas tentativas"));
        Socket web = raw(r, null);
        web.getOutputStream().write("GET / HTTP/1.1\r\nCookie: customizr_mesa=AAA-111\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
        assertTrue(line(web).contains("429"), "pelo navegador tambem");
    }

    @Test
    void limitsCountPerAddressAndExpire() throws Exception {
        AtomicLong now = new AtomicLong(1_000_000);
        RelayLimits l = new RelayLimits(now::get);
        for (int i = 0; i < RelayLimits.MAX_WAITING_PER_IP; i++) assertTrue(l.startWaiting("a"));
        assertFalse(l.startWaiting("a"));
        assertTrue(l.startWaiting("b"));
        l.stopWaiting("a");
        assertTrue(l.startWaiting("a"));
        for (int i = 0; i < RelayLimits.MAX_PLAYERS_PER_IP; i++) assertTrue(l.playerIn("a"));
        assertFalse(l.playerIn("a"));
        l.playerOut("a");
        assertTrue(l.playerIn("a"));

        for (int i = 0; i < RelayLimits.MAX_WRONG_KEYS; i++) l.wrongKey("a");
        assertTrue(l.isBlocked("a"));
        assertFalse(l.isBlocked("b"));
        now.addAndGet(RelayLimits.BLOCK_MS);
        assertFalse(l.isBlocked("a"));
        for (int i = 0; i < RelayLimits.MAX_WRONG_KEYS - 1; i++) l.wrongKey("c");
        now.addAndGet(RelayLimits.WINDOW_MS + 1);
        l.cleanUp();
        l.wrongKey("c");
        assertFalse(l.isBlocked("c"), "erros antigos nao contam");

        assertEquals("10.0.0.1", RelayLimits.addressOf(InetAddress.getByName("10.0.0.1")));
        assertEquals(RelayLimits.addressOf(InetAddress.getByName("2001:db8:1:2::1")),
                RelayLimits.addressOf(InetAddress.getByName("2001:db8:1:2:ffff::9")), "a mesma casa no IPv6");
        assertNotEquals(RelayLimits.addressOf(InetAddress.getByName("2001:db8:1:2::1")),
                RelayLimits.addressOf(InetAddress.getByName("2001:db8:1:3::1")));
    }

    @Test
    void theMonthlyLimitStopsTheTrafficAndSurvivesARestart(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("uso.properties");
        RelayServer r = relay(new RelayServer.Options("", 20_000, file));
        r.useTimes(60_000, 60_000, 60_000, 50);
        r.start();
        List<Socket> accepted = new CopyOnWriteArrayList<>();
        link(r, "AAA-111", "", accepted).start();
        Socket player = RelayHostLink.join("127.0.0.1", r.getPort(), "AAA-111");
        open.add(player);
        player.setSoTimeout(15_000);
        waitFor(() -> accepted.size() == 1, "ligado");
        accepted.get(0).getOutputStream().write(new byte[12_000]); // conta 24.000: entra e sai
        InputStream in = player.getInputStream();
        byte[] buf = new byte[4096];
        assertDoesNotThrow(() -> {
            try {
                while (in.read(buf) >= 0) { /* ate a ponte fechar */ }
            } catch (java.net.SocketException cut) {
                // cortada tambem vale
            }
        });
        assertTrue(r.bytesThisMonth() >= 24_000);
        assertTrue(assertThrows(IOException.class, () -> RelayHostLink.join("127.0.0.1", r.getPort(), "AAA-111"))
                .getMessage().contains("limite de dados"));
        r.close();

        RelayServer again = relay(new RelayServer.Options("", 20_000, file));
        again.start();
        assertTrue(again.bytesThisMonth() >= 24_000, "reiniciar nao zera");
        IOException full = assertThrows(IOException.class, () -> link(again, "BBB-222", "", accepted).start());
        assertFalse(full instanceof RelayHostLink.RefusedException, "passa quando o mes vira: continua tentando");
        assertTrue(full.getMessage().contains("limite de dados"), full.getMessage());
    }

    @Test
    void theCountRestartsWithTheMonthAndABrokenFileStopsTheRelay(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("sub/uso.properties");
        AtomicReference<YearMonth> month = new AtomicReference<>(YearMonth.of(2026, 11));
        RelayUsage u = new RelayUsage(1000, file, month::get);
        u.relayed(499);
        assertFalse(u.exceeded());
        u.relayed(1);
        assertTrue(u.exceeded());
        u.save();
        assertTrue(new RelayUsage(1000, file, month::get).exceeded());
        month.set(YearMonth.of(2026, 12));
        assertFalse(u.exceeded());
        assertEquals(0, new RelayUsage(1000, file, month::get).bytesThisMonth());
        RelayUsage free = new RelayUsage(0, null, month::get);
        free.relayed(Integer.MAX_VALUE);
        assertFalse(free.exceeded(), "0 = sem limite");
        Files.writeString(file, "estragado");
        assertThrows(IOException.class, () -> new RelayUsage(1000, file, month::get));
    }

    @Test
    void wrongSettingsNeverBecomeNoProtection() {
        assertEquals(400_000_000_000L, RelayServer.optionsFrom(Map.of("PONTE_LIMITE_GB", " 400 ")).monthlyLimitBytes());
        assertEquals(500_000_000L, RelayServer.optionsFrom(Map.of("PONTE_LIMITE_GB", "0,5")).monthlyLimitBytes());
        assertEquals(KEY, RelayServer.optionsFrom(Map.of("PONTE_CHAVE", KEY)).hostKey());
        for (String bad : List.of("quatrocentos", "-1", "NaN", "Infinity", "400GB")) {
            assertThrows(IllegalArgumentException.class, () -> RelayServer.optionsFrom(Map.of("PONTE_LIMITE_GB", bad)), bad);
        }
        assertThrows(IllegalArgumentException.class, () -> RelayServer.optionsFrom(Map.of("PONTE_CHAVE", "curta")));
        assertEquals(Path.of("/var/lib/x").resolve("uso-da-ponte.properties"),
                RelayServer.optionsFrom(Map.of("STATE_DIRECTORY", "/var/lib/x")).usageFile());
    }

    // ---------------------------------------------------------------- convite

    @Test
    void codesInvitesAndLinks() {
        RelayInvite.Address a = new RelayInvite.Address("ponte.com", 55070);
        assertEquals(new RelayInvite("K7P-Q2X", null), RelayInvite.parse("  k7p-q2x ").orElseThrow());
        assertEquals(new RelayInvite("K7P-Q2X", a), RelayInvite.parse("k7p-q2x@Ponte.com").orElseThrow());
        assertEquals(new RelayInvite("K7P-Q2X", a), RelayInvite.parse("http://ponte.com:55070/?mesa=k7p-q2x").orElseThrow());
        assertEquals(new RelayInvite.Address("ponte.com", 443),
                RelayInvite.parse("https://ponte.com/?x=1&mesa=K7P-Q2X").orElseThrow().address());
        assertEquals(new RelayInvite.Address("1.2.3.4", 60000), RelayInvite.parse("K7P-Q2X@1.2.3.4:60000").orElseThrow().address());
        for (String bad : new String[]{null, "", "abc", "K7P Q2X", "K7P-Q2X@", "K7P-Q2X@a b", "K7P-Q2X@x:0", "K7P-Q2X@x:99999",
                "K7P-Q2X@x:1:2", "http://ponte.com/", "K7P-Q2X\nCUSTOMIZR-HOST"}) {
            assertTrue(RelayInvite.parse(bad).isEmpty(), String.valueOf(bad));
        }
        RelayInvite i = new RelayInvite("K7P-Q2X", a);
        assertEquals("K7P-Q2X", i.text(a), "a ponte do programa: so o codigo");
        assertEquals("K7P-Q2X@ponte.com", i.text(null));
        assertEquals("K7P-Q2X@ponte.com:60000", new RelayInvite("K7P-Q2X", new RelayInvite.Address("ponte.com", 60000)).text(a));
        assertEquals(i, RelayInvite.parse(i.text(null)).orElseThrow());
    }

    @Test
    void whereToGoWhenJoining() {
        RelayInvite.Address known = new RelayInvite.Address("ponte.com", 55070);
        assertEquals(new RelaySettings.Target("ponte.com", "55070", "K7P-Q2X", null),
                RelaySettings.target("k7p-q2x", "10.0.0.5", "55055", known), "codigo: ponte conhecida, nao o endereco de antes");
        assertEquals(new RelaySettings.Target("outra.com", "60000", "K7P-Q2X", null),
                RelaySettings.target("K7P-Q2X@outra.com:60000", "", "", known), "o endereco do convite vale mais");
        assertEquals(new RelaySettings.Target("10.0.0.5", "55055", "", null),
                RelaySettings.target(" ", " 10.0.0.5 ", "55055", known), "sem codigo: direto");
        assertEquals(new RelaySettings.Target("velha.com", "55070", "K7P-Q2X", null),
                RelaySettings.target("K7P-Q2X", "velha.com", "55055", null), "sem ponte conhecida: o endereco digitado");
        assertNotNull(RelaySettings.target("K7P-Q2X", "", "55055", null).problem());
        assertNotNull(RelaySettings.target("", "", "55055", known).problem());
        assertNotNull(RelaySettings.target("errado!", "10.0.0.5", "55055", known).problem());
    }
}
