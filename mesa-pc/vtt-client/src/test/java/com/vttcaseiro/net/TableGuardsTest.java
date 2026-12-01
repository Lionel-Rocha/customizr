package com.vttcaseiro.net;

import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.model.Handout;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/** Revisao de 30/11: quem nao entrou nao ouve a mesa, senha errada nao trava ninguem, nomes e imagens. */
class TableGuardsTest {

    private static final int WAIT_MS = 15_000;
    private final List<AutoCloseable> open = new ArrayList<>();

    @AfterEach
    void closeAll() throws Exception {
        for (AutoCloseable c : open) c.close();
    }

    private static void waitFor(Callable<Boolean> c, String what) throws Exception {
        long end = System.currentTimeMillis() + WAIT_MS;
        while (!c.call()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(10);
        }
    }

    /** Conexao crua: ve exatamente o que o servidor manda. */
    private class Raw implements AutoCloseable {
        final Socket socket;
        final Writer out;
        final List<NetMessage> got = new CopyOnWriteArrayList<>();

        Raw(GameServer server) throws IOException {
            socket = new Socket("127.0.0.1", server.getPort());
            open.add(this);
            out = new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8);
            Thread t = new Thread(() -> {
                try (BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {
                    for (String line; (line = in.readLine()) != null; ) got.add(NetCodec.decode(line));
                } catch (IOException closed) {
                    // fim
                }
            });
            t.setDaemon(true);
            t.start();
        }

        void send(NetMessage m) throws IOException {
            out.write(NetCodec.encode(m) + "\n");
            out.flush();
        }

        NetMessage first(String type) throws Exception {
            waitFor(() -> count(type) > 0, type);
            return got.stream().filter(m -> type.equals(m.type)).findFirst().orElseThrow();
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }

        long count(String type) {
            return got.stream().filter(m -> type.equals(m.type)).count();
        }

        boolean heard(String text) {
            return got.stream().anyMatch(m -> "chat".equals(m.type) && m.text != null && m.text.contains(text));
        }

        Raw hello(String name, String id, boolean gm, String table, String master) throws Exception {
            String challenge = first("challenge").challenge;
            NetMessage h = NetMessage.hello(name, id, gm);
            h.passwordProof = PasswordProof.prove(table, challenge);
            h.masterProof = PasswordProof.prove(master, challenge);
            h.playerSecret = "chave-de-teste-de-" + id;
            send(h);
            return this;
        }

        Raw join(String name, String id, boolean gm) throws Exception {
            hello(name, id, gm, "mesa", "mestre");
            first("presence");
            return this;
        }
    }

    private GameServer server(SceneModel scene, LibraryStorage lib) throws IOException {
        GameServer s = new GameServer(0, scene, lib == null ? null : lib.getImageAssetStore(), "mesa", "mestre");
        s.start();
        open.add(s::stop);
        return s;
    }

    @Test
    void whoHasNotEnteredHearsNothing() throws Exception {
        GameServer s = server(new SceneModel(), null);
        Raw silent = new Raw(s);
        silent.first("challenge");
        Raw gm = new Raw(s).join("Mestre", "gm", true);
        Raw ana = new Raw(s).join("Ana", "ana", false);
        gm.send(NetMessage.chat("Mestre", "segredo-da-mesa"));
        gm.send(NetMessage.wallsSync(new SceneModel()));
        waitFor(() -> ana.heard("segredo-da-mesa") && ana.count("walls_sync") > 0, "Ana ouve");
        // um ping depois de tudo: quando a resposta chega, o que fosse pra ele ja teria chegado
        silent.send(NetMessage.ping());
        silent.first("pong");
        assertEquals(List.of("challenge", "pong"), silent.got.stream().map(m -> m.type).toList());
    }

    @Test
    void aWrongPasswordNeverFreezesTheTable() throws Exception {
        GameServer s = server(new SceneModel(), null);
        Raw gm = new Raw(s).join("Mestre", "gm", true);
        Raw ana = new Raw(s).join("Ana", "ana", false);
        Raw wrong = new Raw(s).hello("X", "x", false, "errada", null);
        waitFor(() -> wrong.heard("Senha da mesa incorreta"), "recusa");
        // a punicao (1,5 s) esta correndo agora; outra tentativa local espera a vez, a mesa nao
        long asked = System.nanoTime();
        Raw next = new Raw(s).hello("Beto", "beto", false, "mesa", null);
        gm.send(NetMessage.chat("Mestre", "seguimos"));
        waitFor(() -> ana.heard("seguimos"), "a conversa continua");
        assertEquals(0, next.count("welcome"), "a conversa passou antes de acabar a espera da senha errada");
        next.first("welcome");
        assertTrue((System.nanoTime() - asked) / 1_000_000 > GameServer.LOCAL_WRONG_PASSWORD_DELAY_MS / 2, "a vez teve espera");
    }

    @Test
    void masterPasswordGuessesWaitTooAndAreReported() throws Exception {
        GameServer s = server(new SceneModel(), null);
        Raw one = new Raw(s).hello("A", "a", true, "mesa", "chute1");
        waitFor(() -> one.heard("Senha de mestre errada"), "aviso");
        assertNotEquals(Boolean.TRUE, one.first("welcome").isGm, "entrou como jogador");
        long start = System.nanoTime();
        new Raw(s).hello("B", "b", true, "mesa", "chute2").first("welcome");
        assertTrue((System.nanoTime() - start) / 1_000_000 > GameServer.LOCAL_WRONG_PASSWORD_DELAY_MS / 2,
                "o segundo chute espera a vez");
    }

    @Test
    void theBrowserCountsOnlyRealPasswordErrors() throws Exception {
        WebGateway web = new WebGateway(0, 1, null);
        var field = WebGateway.class.getDeclaredField("loginGuard");
        field.setAccessible(true);
        LoginGuard guard = (LoginGuard) field.get(web);
        for (int i = 0; i < 10; i++) {
            web.enrich(NetCodec.encode(NetMessage.chat("Ana", "apareceu Senha da mesa incorreta aqui")), new java.util.HashMap<>(), "ip1");
            web.countWrongPassword(NetMessage.chat("Ana", "Senha da mesa incorreta"), false, "ip1");
        }
        assertFalse(guard.isBlocked("ip1"), "frase no chat nao e senha errada");

        NetMessage asPlayer = NetMessage.welcome(new PlayerSession("p", "X", false));
        for (int i = 0; i < 10; i++) web.countWrongPassword(asPlayer, false, "ip2");
        assertFalse(guard.isBlocked("ip2"), "entrar como jogador e normal");
        for (int i = 0; i < LoginGuard.MAX_FAILURES; i++) web.countWrongPassword(asPlayer, true, "ip2");
        assertTrue(guard.isBlocked("ip2"), "chutes da senha de mestre contam");
        for (int i = 0; i < LoginGuard.MAX_FAILURES; i++) {
            web.countWrongPassword(NetMessage.chat("servidor", "Senha da mesa incorreta -- conexão encerrada."), false, "ip3");
        }
        assertTrue(guard.isBlocked("ip3"));
    }

    @Test
    void twoPeopleNeverShareANameAndNotesReachOnlyTheRightOne() throws Exception {
        GameServer s = server(new SceneModel(), null);
        Raw gm = new Raw(s).join("Mestre", "gm", true);
        Raw ana = new Raw(s).join("Ana", "ana", false);
        Raw other = new Raw(s).join("  ana ", "outra", false);
        assertEquals("Ana", ana.first("welcome").player);
        assertEquals("ana (2)", other.first("welcome").player);
        Raw back = new Raw(s).join("Ana", "ana", false);
        assertEquals("Ana", back.first("welcome").player, "a mesma pessoa voltando de uma queda mantem o nome");
        assertEquals("Jogador (servidor)", new Raw(s).join("servidor", "z", false).first("welcome").player);

        Handout h = new Handout();
        h.setTitle("so da Ana");
        h.setRecipients(List.of("Ana"));
        h.setRevealed(true);
        gm.send(NetMessage.handoutSync(h));
        gm.send(NetMessage.chat("Mestre", "depois"));
        waitFor(() -> other.heard("depois") && ana.heard("depois"), "fim");
        assertEquals(1, ana.count("handout_sync"));
        assertEquals(0, other.count("handout_sync"));
    }

    @Test
    void aPlayerCannotLinkATokenToAMonsterOrToSomeoneElsesSheet() throws Exception {
        GameServer s = server(new SceneModel(), null);
        Raw gm = new Raw(s).join("Mestre", "gm", true);
        Raw ana = new Raw(s).join("Ana", "ana", false);
        Raw beto = new Raw(s).join("Beto", "beto", false);
        var sheet = new com.vttcaseiro.character.CharacterSheet("Lyra");
        ana.send(NetMessage.characterSync(sheet));
        waitFor(() -> gm.count("character_sync") > 0, "ficha da Ana");

        TokenModel token = new TokenModel("Token", null);
        beto.send(NetMessage.addToken(token));
        waitFor(() -> gm.count("add_token") > 0, "token");
        TokenModel changed = NetCodec.deepCopy(token, TokenModel.class);
        changed.setName("Mudei");
        changed.setMobSheetId("monstro");
        changed.setCharacterSheetId(sheet.getId());
        beto.send(NetMessage.updateToken(changed));
        TokenModel seen = gm.first("update_token").token;
        assertEquals("Mudei", seen.getName(), "o resto da mudanca vale");
        assertNull(seen.getMobSheetId());
        assertNull(seen.getCharacterSheetId());
    }

    @Test
    void imagesGoOnlyWhenAskedAndOnlyOnce(@TempDir Path dir) throws Exception {
        LibraryStorage lib = new LibraryStorage(dir);
        SceneModel scene = new SceneModel();
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            var img = new java.awt.image.BufferedImage(4, 4, 1);
            img.setRGB(0, 0, 1000 * (i + 1));
            var bytes = new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(img, "png", bytes);
            ids.add(lib.getImageAssetStore().store(bytes.toByteArray(), "i.png"));
            TokenModel t = new TokenModel("t" + i, null);
            t.setImageAssetId(ids.get(i));
            scene.addToken(t);
        }
        GameServer s = server(scene, lib);
        Raw ana = new Raw(s).join("Ana", "ana", false);
        assertEquals(0, ana.count("image_data"), "quem ja tem as imagens (ou volta de uma queda) nao baixa de novo");
        for (String id : ids) ana.send(NetMessage.imageRequest(id));
        waitFor(() -> ana.count("image_data") == 3, "as tres imagens");
        ana.send(NetMessage.ping());
        ana.first("pong");
        assertEquals(3, ana.count("image_data"));

        // um programa de verdade pede sozinho o que falta
        LibraryStorage mine = new LibraryStorage(dir.resolve("jogador"));
        GameClient client = new GameClient((GameClient.Listener) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class[]{GameClient.Listener.class}, (p, m, a) -> null),
                mine.getImageAssetStore(), "beto");
        open.add(client::disconnect);
        client.connect("127.0.0.1", s.getPort(), "Beto", false, "mesa", null);
        waitFor(() -> ids.stream().allMatch(mine.getImageAssetStore()::exists), "imagens do Beto");
    }
}
