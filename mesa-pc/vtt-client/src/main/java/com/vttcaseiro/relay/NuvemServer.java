package com.vttcaseiro.relay;

import com.vttcaseiro.library.AtomicFiles;
import com.vttcaseiro.library.ImageAssetStore;
import com.vttcaseiro.net.GameServer;
import com.vttcaseiro.net.NetCodec;
import com.vttcaseiro.net.WebGateway;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Servidor 24h do Customizr: a ponte de sempre e, dentro dela, as mesas que moram aqui (nao no PC do mestre). Cada
 * mesa e um {@link GameServer} ligado a ponte pelo proprio codigo, entao o programa e o navegador entram igualzinho a
 * uma mesa pela ponte. O estado (cena, fichas, monstros, diario, notas, lojas) e as imagens ficam na pasta de dados e
 * voltam quando o servidor reinicia.
 *
 * <p>Criar mesa: {@code CUSTOMIZR-NUVEM CRIAR} na mesma porta; responde {@code CHALLENGE <desafio>}, o programa manda
 * {@code PROOF <prova com a chave dos mestres>} e uma linha JSON {@code {"name","tablePassword","masterPassword"}};
 * a resposta e {@code OK <codigo>}.</p>
 *
 * <p>Sem tela e so com o Java padrao: {@code java -cp customizr.jar com.vttcaseiro.relay.NuvemServer}. Variaveis:
 * {@code PORT} (padrao 55070), {@code NUVEM_DADOS} (padrao ./nuvem), {@code PONTE_CHAVE} (obrigatoria, 16+ letras)
 * e {@code PONTE_LIMITE_GB} (opcional).</p>
 */
public final class NuvemServer implements Closeable {
    static final int MAX_MESAS = 100;
    /** Mesas abertas sem a chave (o mestre so abriu a mesa dele no programa). */
    static final int MAX_OPEN_MESAS = 40;
    private static final Pattern OWNER = Pattern.compile("[A-Za-z0-9]{16,64}");
    static final long SAVE_EVERY_MS = 10_000;
    private static final Pattern CODE = Pattern.compile("[A-Z0-9-]{4,16}");

    /** O que fica em mesa.json (as senhas ficam so aqui no servidor). */
    static final class Info {
        String name;
        String code;
        String secret;
        String tablePassword;
        String masterPassword;
        long created;
        /** De quem e: no pedido, o segredo do mestre; no mesa.json, so o resumo (SHA-256) dele. */
        String owner;
        /** Aberta sem a chave (conta no limite de {@link #MAX_OPEN_MESAS}). */
        boolean open;
        /** So no pedido de criar: o diario do mestre (nao vai pro mesa.json). */
        com.vttcaseiro.model.Campaign campaign;
    }

    /** Uma mesa rodando. */
    final class Mesa {
        final Info info;
        final Path folder;
        final GameServer game;
        final WebGateway web;
        final RelayHostLink link;
        long savedAt = -1;

        Mesa(Info info, Path folder) throws IOException {
            this.info = info;
            this.folder = folder;
            ImageAssetStore images = new ImageAssetStore(folder);
            game = new GameServer(0, null, images, blankToNull(info.tablePassword), blankToNull(info.masterPassword));
            game.setPlayerKeysFile(folder.resolve("jogadores.json"));
            Path state = folder.resolve("estado.json");
            if (Files.isRegularFile(state)) {
                try {
                    game.restore(Files.readString(state, StandardCharsets.UTF_8));
                } catch (RuntimeException ex) {
                    log("mesa " + info.code + ": estado.json estragado, começa vazia (" + ex.getMessage() + ")");
                }
            }
            savedAt = game.changes();
            game.start();
            WebGateway w = new WebGateway(0, game.getPort(), images);
            try {
                game.setHttpHandler(w::acceptShared);
                w.start();
            } catch (IOException ex) {
                w = null; // sem a porta extra o navegador ainda entra pela do jogo
            }
            web = w;
            WebGateway wf = web;
            link = new RelayHostLink("127.0.0.1", relay.getPort(), info.code, info.secret, key, false,
                    game::acceptTunneled, wf == null ? null : wf::acceptTunneled, msg -> log("mesa " + info.code + ": " + msg));
            link.start(true);
        }

        void save(boolean force) {
            long now = game.changes();
            if (!force && now == savedAt) return;
            try {
                AtomicFiles.writeString(folder.resolve("estado.json"), game.snapshot());
                savedAt = now;
            } catch (IOException | RuntimeException ex) {
                log("mesa " + info.code + ": não gravou (" + ex.getMessage() + ")");
            }
        }

        void stop() {
            save(true);
            link.stop();
            if (web != null) web.stop();
            game.stop();
        }
    }

    private final RelayServer relay;
    private final String key;
    private final boolean openHosting;
    private final Path data;
    private final Map<String, Mesa> mesas = new ConcurrentHashMap<>();
    private final Map<String, Integer> wrongTries = new ConcurrentHashMap<>();
    private volatile boolean running = true;
    private Thread saver;

    public NuvemServer(int port, Path data, RelayServer.Options options) throws IOException {
        if (options.hostKey().isEmpty()) {
            throw new IllegalArgumentException("o servidor 24h precisa da chave dos mestres (PONTE_CHAVE, " + RelayKey.MIN_LENGTH
                    + "+ letras): sem ela qualquer um criaria mesas");
        }
        this.key = options.hostKey();
        this.openHosting = options.openHosting();
        this.data = data.toAbsolutePath().normalize();
        Files.createDirectories(this.data.resolve("mesas"));
        relay = new RelayServer(port, options);
        relay.setExtra(this::extra);
    }

    public int getPort() {
        return relay.getPort();
    }

    /** Liga a ponte, abre as mesas gravadas e comeca a gravar sozinho. */
    public void start() {
        relay.start();
        try (Stream<Path> dirs = Files.list(data.resolve("mesas"))) {
            for (Path dir : dirs.filter(Files::isDirectory).toList()) {
                try {
                    Info info = NetCodec.fromJson(Files.readString(dir.resolve("mesa.json"), StandardCharsets.UTF_8), Info.class);
                    if (info == null || info.code == null || !CODE.matcher(info.code).matches()) continue;
                    mesas.put(info.code, new Mesa(info, dir));
                    log("mesa aberta: " + info.code + " (" + info.name + ")");
                } catch (IOException | RuntimeException ex) {
                    log("não abriu a mesa em " + dir.getFileName() + ": " + ex.getMessage());
                }
            }
        } catch (IOException ex) {
            log("não leu a pasta de mesas: " + ex.getMessage());
        }
        saver = new Thread(() -> {
            while (running) {
                try {
                    Thread.sleep(SAVE_EVERY_MS);
                } catch (InterruptedException ex) {
                    return;
                }
                for (Mesa m : mesas.values()) m.save(false);
            }
        }, "nuvem-grava");
        saver.setDaemon(true);
        saver.start();
    }

    public List<String> codes() {
        return new ArrayList<>(mesas.keySet());
    }

    /** Grava tudo agora (testes e desligar). */
    public void saveAll() {
        for (Mesa m : mesas.values()) m.save(true);
    }

    GameServer game(String code) {
        Mesa m = mesas.get(code);
        return m == null ? null : m.game;
    }

    // ------------------------------------------------------------------ criar mesa

    private void extra(Socket s, InputStream in, String ip, String first) throws IOException {
        if ("CUSTOMIZR-NUVEM ABRIR".equals(first)) {
            openOwn(s, in, ip);
            return;
        }
        if (!"CUSTOMIZR-NUVEM CRIAR".equals(first)) {
            RelayServer.closeQuietly(s);
            return;
        }
        if (wrongTries.getOrDefault(ip, 0) >= 5) {
            refuse(s, "BUSY muitas tentativas erradas. Espere e tente de novo mais tarde");
            return;
        }
        String challenge = RelayKey.newChallenge();
        RelayServer.reply(s, "CHALLENGE " + challenge);
        String proof = RelayServer.readLine(in, 256);
        if (proof == null || !proof.startsWith("PROOF ")
                || !RelayKey.same(proof.substring(6), RelayKey.prove(key, challenge, "NUVEM", "CRIAR"))) {
            wrongTries.merge(ip, 1, Integer::sum);
            refuse(s, "ERR a chave dos mestres está errada");
            return;
        }
        wrongTries.remove(ip);
        String json = RelayServer.readLineUtf8(in, 8 * 1024 * 1024); // o diario vem junto
        Info asked;
        try {
            asked = json == null ? null : NetCodec.fromJson(json, Info.class);
        } catch (RuntimeException ex) {
            asked = null;
        }
        if (asked == null) {
            refuse(s, "ERR pedido inválido");
            return;
        }
        try {
            Mesa m = create(asked.name, asked.tablePassword, asked.masterPassword);
            if (asked.campaign != null) {
                m.game.setCampaign(asked.campaign);
                m.save(true);
            }
            RelayServer.reply(s, "OK " + m.info.code);
        } catch (IOException | IllegalStateException ex) {
            RelayServer.reply(s, "ERR " + ex.getMessage());
        }
        RelayServer.closeQuietly(s);
    }

    /**
     * O mestre abriu a mesa dele no programa: devolve a mesa dele aqui (a mesma de antes, pelo codigo e o segredo de
     * dono) ou cria uma. Sem a chave so com o servidor aberto ({@code PONTE_ABERTA}), ate {@link #MAX_OPEN_MESAS}.
     */
    private void openOwn(Socket s, InputStream in, String ip) throws IOException {
        if (wrongTries.getOrDefault(ip, 0) >= 5) {
            refuse(s, "BUSY muitas tentativas erradas. Espere e tente de novo mais tarde");
            return;
        }
        String challenge = RelayKey.newChallenge();
        RelayServer.reply(s, "CHALLENGE " + challenge);
        String proof = RelayServer.readLine(in, 256);
        if (proof == null || !proof.startsWith("PROOF ")) {
            RelayServer.closeQuietly(s);
            return;
        }
        boolean keyed = RelayKey.same(proof.substring(6), RelayKey.prove(key, challenge, "NUVEM", "ABRIR"));
        if (!keyed && !(openHosting && proof.equals("PROOF -"))) {
            if (!proof.equals("PROOF -")) wrongTries.merge(ip, 1, Integer::sum);
            refuse(s, proof.equals("PROOF -") ? "ERR este servidor pede a chave dos mestres" : "ERR a chave dos mestres está errada");
            return;
        }
        if (keyed) wrongTries.remove(ip);
        String json = RelayServer.readLineUtf8(in, 8 * 1024 * 1024);
        Info asked;
        try {
            asked = json == null ? null : NetCodec.fromJson(json, Info.class);
        } catch (RuntimeException ex) {
            asked = null;
        }
        if (asked == null || asked.owner == null || !OWNER.matcher(asked.owner).matches()) {
            refuse(s, "ERR pedido inválido");
            return;
        }
        String owner = sha256(asked.owner);
        try {
            Mesa m;
            synchronized (this) {
                Mesa old = asked.code == null ? null : mesas.get(asked.code);
                if (old != null && old.info.owner != null && RelayKey.same(old.info.owner, owner)) {
                    m = old; // a mesma de antes: continua de onde parou
                } else {
                    if (!keyed && mesas.values().stream().filter(x -> x.info.open).count() >= MAX_OPEN_MESAS) {
                        refuse(s, "BUSY o servidor está cheio agora. Tente mais tarde");
                        return;
                    }
                    m = create(asked.name, asked.tablePassword, asked.masterPassword, owner, !keyed);
                    if (asked.campaign != null) {
                        m.game.setCampaign(asked.campaign);
                        m.save(true);
                    }
                }
            }
            RelayServer.reply(s, "OK " + m.info.code + (m.info.code.equals(asked.code) ? "" : " NOVA"));
        } catch (IOException | IllegalStateException ex) {
            RelayServer.reply(s, "ERR " + ex.getMessage());
        }
        RelayServer.closeQuietly(s);
    }

    static String sha256(String text) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static void refuse(Socket s, String line) throws IOException {
        RelayServer.reply(s, line);
        RelayServer.closeQuietly(s);
    }

    /** Cria e abre uma mesa nova (codigo sorteado). */
    synchronized Mesa create(String name, String tablePassword, String masterPassword) throws IOException {
        return create(name, tablePassword, masterPassword, null, false);
    }

    synchronized Mesa create(String name, String tablePassword, String masterPassword, String ownerHash, boolean open)
            throws IOException {
        if (mesas.size() >= MAX_MESAS) throw new IllegalStateException("o servidor já tem " + MAX_MESAS + " mesas");
        if (masterPassword == null || masterPassword.isBlank()) {
            throw new IllegalStateException("a mesa na nuvem precisa de senha de mestre (senão qualquer um entra como mestre)");
        }
        Info info = new Info();
        info.name = name == null || name.isBlank() ? "Mesa" : name.strip();
        if (info.name.length() > 80) info.name = info.name.substring(0, 80);
        info.tablePassword = blankToNull(tablePassword);
        info.masterPassword = masterPassword;
        info.secret = RelayHostLink.newSecret();
        info.created = System.currentTimeMillis();
        info.owner = ownerHash;
        info.open = open;
        do {
            info.code = RelayHostLink.newCode();
        } while (mesas.containsKey(info.code) || Files.exists(data.resolve("mesas").resolve(info.code)));
        Path folder = data.resolve("mesas").resolve(info.code);
        Files.createDirectories(folder);
        AtomicFiles.writeString(folder.resolve("mesa.json"), NetCodec.toJson(info));
        Mesa m = new Mesa(info, folder);
        mesas.put(info.code, m);
        log("mesa criada: " + info.code + " (" + info.name + ")");
        return m;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private static void log(String msg) {
        System.out.println(msg);
    }

    @Override
    public void close() {
        running = false;
        if (saver != null) saver.interrupt();
        for (Mesa m : mesas.values()) m.stop();
        relay.close();
    }

    // ------------------------------------------------------------------ cliente (programa do mestre)

    /** Pede ao servidor 24h uma mesa nova; devolve o codigo dela. */
    public static String requestMesa(String host, int port, String key, String name, String tablePassword,
                                     String masterPassword) throws IOException {
        return requestMesa(host, port, key, name, tablePassword, masterPassword, null);
    }

    /** Igual, levando o diario do mestre (sem ele, o mestre que entrar depois nao conseguiria mandar o dele). */
    public static String requestMesa(String host, int port, String key, String name, String tablePassword,
                                     String masterPassword, com.vttcaseiro.model.Campaign campaign) throws IOException {
        try (Socket s = new Socket()) {
            s.connect(new java.net.InetSocketAddress(host, port), 8000);
            s.setSoTimeout(15_000);
            var out = s.getOutputStream();
            out.write("CUSTOMIZR-NUVEM CRIAR\n".getBytes(StandardCharsets.UTF_8));
            out.flush();
            String first = RelayServer.readLineUtf8(s.getInputStream(), 512);
            if (first == null) throw new IOException("o servidor fechou a conexão (ele é um servidor 24h do Customizr?)");
            if (!first.startsWith("CHALLENGE ")) throw new IOException(answer(first));
            Info i = new Info();
            i.name = name;
            i.tablePassword = tablePassword;
            i.masterPassword = masterPassword;
            i.campaign = campaign;
            String proof = RelayKey.prove(key == null ? "" : key.strip(), first.substring(10), "NUVEM", "CRIAR");
            out.write(("PROOF " + proof + "\n" + NetCodec.toJson(i) + "\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
            String done = RelayServer.readLineUtf8(s.getInputStream(), 512);
            if (done == null) throw new IOException("o servidor fechou a conexão sem responder");
            if (!done.startsWith("OK ")) throw new IOException(answer(done));
            return done.substring(3).strip();
        }
    }

    /** O que {@link #openMesa} devolve: o codigo e se a mesa acabou de ser criada (vazia). */
    public record Opened(String code, boolean created) {
    }

    /**
     * A mesa deste mestre no servidor: a mesma de antes ({@code code} + {@code owner}) ou uma nova. {@code key} vazia =
     * sem chave (servidor aberto).
     */
    public static Opened openMesa(String host, int port, String key, String code, String owner, String name,
                                  String tablePassword, String masterPassword, com.vttcaseiro.model.Campaign campaign)
            throws IOException {
        try (Socket s = new Socket()) {
            s.connect(new java.net.InetSocketAddress(host, port), 8000);
            s.setSoTimeout(20_000);
            var out = s.getOutputStream();
            out.write("CUSTOMIZR-NUVEM ABRIR\n".getBytes(StandardCharsets.UTF_8));
            out.flush();
            String first = RelayServer.readLineUtf8(s.getInputStream(), 512);
            if (first == null) throw new IOException("o servidor fechou a conexão (ele é um servidor do Customizr atualizado?)");
            if (!first.startsWith("CHALLENGE ")) throw new IOException(answer(first));
            Info i = new Info();
            i.code = code;
            i.owner = owner;
            i.name = name;
            i.tablePassword = tablePassword;
            i.masterPassword = masterPassword;
            i.campaign = campaign;
            String k = key == null ? "" : key.strip();
            String proof = k.isEmpty() ? "-" : RelayKey.prove(k, first.substring(10), "NUVEM", "ABRIR");
            out.write(("PROOF " + proof + "\n" + NetCodec.toJson(i) + "\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
            String done = RelayServer.readLineUtf8(s.getInputStream(), 512);
            if (done == null) throw new IOException("o servidor fechou a conexão sem responder");
            if (!done.startsWith("OK ")) throw new IOException(answer(done));
            String[] parts = done.substring(3).strip().split(" ");
            return new Opened(parts[0], parts.length > 1 && parts[1].equals("NOVA"));
        }
    }

    private static String answer(String line) {
        if (line.startsWith("ERR ") || line.startsWith("BUSY ")) return line.substring(line.indexOf(' ') + 1);
        return "resposta inesperada do servidor";
    }

    // ------------------------------------------------------------------ rodar no servidor

    public static void main(String[] args) throws Exception {
        Map<String, String> env = System.getenv();
        int port = RelayServer.DEFAULT_PORT;
        String p = env.getOrDefault("PORT", "").strip();
        if (!p.isEmpty()) port = Integer.parseInt(p);
        if (args.length > 0) port = Integer.parseInt(args[0]);
        Path data = Path.of(env.getOrDefault("NUVEM_DADOS", "nuvem"));
        NuvemServer server;
        try {
            RelayServer.Options base = RelayServer.optionsFrom(env);
            // ponte aberta por padrao: o mestre abre a mesa e ela ja fica online, sem chave (PONTE_ABERTA=0 desliga)
            String open = env.getOrDefault("PONTE_ABERTA", "").strip().toLowerCase(java.util.Locale.ROOT);
            server = new NuvemServer(port, data, new RelayServer.Options(base.hostKey(), base.monthlyLimitBytes(),
                    data.resolve("uso-da-ponte.properties"), !java.util.List.of("0", "nao", "não", "false").contains(open)));
        } catch (IllegalArgumentException | IOException ex) {
            System.err.println("O servidor 24h não ligou: " + ex.getMessage());
            System.exit(2);
            return;
        }
        server.start();
        log("Servidor 24h do Customizr na porta " + server.getPort() + ", dados em " + data.toAbsolutePath()
                + ", mesas: " + server.codes().size() + ".");
        Runtime.getRuntime().addShutdownHook(new Thread(server::close));
        while (true) Thread.sleep(60_000);
    }
}
