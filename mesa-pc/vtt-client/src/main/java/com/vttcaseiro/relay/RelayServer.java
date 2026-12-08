package com.vttcaseiro.relay;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ponte do Customizr: roda num computador com uma porta aberta pra internet (um VPS barato,
 * por exemplo) e liga jogadores a mesa do mestre sem ninguem precisar abrir porta no roteador.
 * O mestre continua rodando a mesa no PC dele (os dados ficam la); a ponte so repassa os bytes.
 *
 * <p>Protocolo (uma linha de texto, depois bytes crus):</p>
 * <ul>
 *   <li>{@code CUSTOMIZR-HOST2 <codigo> <segredo> TLS|PLAIN}: o programa do mestre pede pra abrir a mesa. A ponte
 *       responde {@code CHALLENGE <desafio>}, o mestre manda {@code PROOF <prova>} (ver {@link RelayKey}; "-" se a
 *       ponte nao tem chave) e, com {@code OK}, deixa essa conexao aberta. (O antigo {@code CUSTOMIZR-HOST <codigo>
 *       <segredo>} so funciona em ponte sem chave.) A ponte manda {@code OPEN <id> GAME|WEB <ip>} quando chega alguem
 *       e {@code PING} de tempos em tempos.</li>
 *   <li>{@code CUSTOMIZR-ACCEPT <codigo> <id> <segredo>}: o mestre abre uma conexao nova pra
 *       cada jogador; a ponte responde {@code OK} e liga as duas pontas.</li>
 *   <li>{@code CUSTOMIZR-JOIN2 <codigo>}: o programa do jogador pede a mesa; recebe {@code OK TLS} ou
 *       {@code OK PLAIN} (a mesa usa criptografia de ponta a ponta?) e dai fala o protocolo do jogo normalmente.
 *       (O antigo {@code CUSTOMIZR-JOIN} recebe so {@code OK}.)</li>
 *   <li>Recusas: {@code ERR motivo} (tentar de novo igual nao adianta) ou {@code BUSY motivo} (passageiro).</li>
 *   <li>Navegador: {@code http://ponte:porta/?mesa=CODIGO} vira um cookie e cada pedido HTTP/WebSocket
 *       e repassado pro mestre.</li>
 * </ul>
 * So usa o Java padrao (sem JavaFX), entao roda em qualquer servidor com Java 21+:
 * {@code java -cp customizr.jar com.vttcaseiro.relay.RelayServer 55070}.
 */
public final class RelayServer implements Closeable {

    public static final int DEFAULT_PORT = 55070;
    static final int MAX_MESAS = 300;
    /** Ponte aberta: quantas mesas sem a chave dos mestres cabem ao mesmo tempo (o resto fica pra quem tem a chave). */
    static final int MAX_OPEN_MESAS = 40;
    static final int MAX_PENDING_PER_MESA = 64;
    static final int MAX_TUNNELS_PER_MESA = 200;
    static final int HANDSHAKE_TIMEOUT_MS = 10_000;
    static final int PAIR_TIMEOUT_MS = 15_000;
    static final int PING_MS = 25_000;
    /** Tempo total pra dizer o que quer (mandar um byte de cada vez nao segura a conexao). */
    static final long MAX_WAIT_MS = 20_000;
    static final int MAX_CONNECTIONS = 2000;
    /** O programa e o navegador mandam um sinal a cada 10 s, e a mesa responde: calado dos dois lados so se travou. */
    static final long LIVE_IDLE_MS = 90_000;
    /** Pedido comum do navegador (pagina, imagem, som): pode baixar por muito tempo, mas nao ficar parado. */
    static final long WEB_IDLE_MS = 180_000;
    static final long WATCH_MS = 5_000;
    /** O codigo continua do mesmo mestre por esse tempo depois que ele sai (a internet dele pode ter caido). */
    static final long RESERVED_MS = 24 * 60 * 60_000L;
    static final int MAX_RESERVED = 5000;
    private static final String MONTH_LIMIT = "a ponte chegou ao limite de dados deste mês";
    private static final String BLOCKED = "muitas tentativas erradas. Espere 5 minutos";

    /**
     * Como a ponte funciona.
     *
     * @param hostKey           chave dos mestres (vazia = qualquer um abre mesa: so pra teste ou rede fechada)
     * @param monthlyLimitBytes limite de dados por mes (entrada + saida; 0 = sem limite)
     * @param usageFile         onde guarda o uso do mes (null = so na memoria)
     * @param openHosting       com chave: quem nao tem a chave tambem abre mesa ao vivo (enquanto o mestre estiver
     *                          nela; ate {@link #MAX_OPEN_MESAS}); a chave fica pro que precisa dela (servidor 24h)
     */
    public record Options(String hostKey, long monthlyLimitBytes, java.nio.file.Path usageFile, boolean openHosting) {
        public Options(String hostKey, long monthlyLimitBytes, java.nio.file.Path usageFile) {
            this(hostKey, monthlyLimitBytes, usageFile, false);
        }

        public Options {
            hostKey = hostKey == null ? "" : hostKey.strip();
            if (!hostKey.isEmpty() && hostKey.length() < RelayKey.MIN_LENGTH) {
                throw new IllegalArgumentException("A chave da ponte precisa ter pelo menos " + RelayKey.MIN_LENGTH + " letras.");
            }
        }
    }

    private static final Pattern CODE = Pattern.compile("[A-Z0-9-]{4,16}");
    private static final Pattern SECRET = Pattern.compile("[A-Za-z0-9]{16,64}");

    private final ServerSocket server;
    private final Map<String, Mesa> mesas = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private volatile boolean running = true;
    private final Options options;
    private final RelayUsage usage;
    private final RelayLimits limits = new RelayLimits(System::currentTimeMillis);

    /** Pedido a mais na mesma porta (servidor 24h: "CUSTOMIZR-NUVEM ..."). */
    interface Extra {
        void handle(Socket s, InputStream in, String ip, String firstLine) throws IOException;
    }

    private volatile Extra extra;

    void setExtra(Extra extra) {
        this.extra = extra;
    }
    /** Quem conectou e ainda nao disse o que quer: desde quando (nanoTime) e de onde. */
    private final Map<Socket, Waiting> waiting = new ConcurrentHashMap<>();
    private final java.util.Set<Tunnel> tunnels = ConcurrentHashMap.newKeySet();
    private final AtomicInteger connections = new AtomicInteger();
    /** Codigo -> de quem e, mesmo com a mesa fechada (o que nao e usado ha mais tempo sai primeiro). */
    private final Map<String, Owner> owners = new java.util.LinkedHashMap<>(16, 0.75f, true);
    private volatile long liveIdleMs = LIVE_IDLE_MS;
    private volatile long webIdleMs = WEB_IDLE_MS;
    private volatile long maxWaitMs = MAX_WAIT_MS;
    private volatile long watchMs = WATCH_MS;

    private record Waiting(String ip, long since) {
    }

    private record Owner(String secret, long lastSeen) {
    }

    /** Uma ligacao jogador-mestre e a ultima vez que chegou algo de cada lado. */
    private static final class Tunnel {
        final Socket player;
        final Socket host;
        /** Conversa ao vivo: os DOIS lados tem que dar sinal (senao um PC desligado ficaria recebendo pra sempre). */
        final boolean live;
        volatile long fromPlayer = System.nanoTime();
        volatile long fromHost = fromPlayer;

        Tunnel(Socket player, Socket host, boolean live) {
            this.player = player;
            this.host = host;
            this.live = live;
        }

        boolean stuck(long now, long liveIdle, long webIdle) {
            long player = (now - fromPlayer) / 1_000_000, host = (now - fromHost) / 1_000_000;
            return live ? Math.max(player, host) > liveIdle : Math.min(player, host) > webIdle;
        }

        void close() {
            closeQuietly(player);
            closeQuietly(host);
        }
    }

    private static final class Mesa {
        final String code;
        final String secret;
        final boolean tls;
        /** Abriu sem a chave (ponte aberta). */
        boolean open;
        final Socket control;
        final OutputStream controlOut;
        final Map<String, Pending> pending = new ConcurrentHashMap<>();
        final AtomicInteger tunnels = new AtomicInteger();

        Mesa(String code, String secret, boolean tls, Socket control) throws IOException {
            this.tls = tls;
            this.code = code;
            this.secret = secret;
            this.control = control;
            this.controlOut = control.getOutputStream();
        }

        synchronized boolean sendLine(String line) {
            try {
                controlOut.write((line + "\n").getBytes(StandardCharsets.US_ASCII));
                controlOut.flush();
                return true;
            } catch (IOException ex) {
                return false;
            }
        }
    }

    private record Pending(CompletableFuture<Socket> host) {
    }

    /** Ponte aberta, sem limite de dados (testes e rede fechada). */
    public RelayServer(int port) throws IOException {
        this(port, new Options("", 0, null));
    }

    public RelayServer(int port, Options options) throws IOException {
        this.options = options;
        this.usage = new RelayUsage(options.monthlyLimitBytes(), options.usageFile(),
                () -> java.time.YearMonth.now(java.time.ZoneOffset.UTC));
        server = new ServerSocket();
        server.setReuseAddress(true);
        server.bind(new InetSocketAddress(port));
    }

    public int getPort() {
        return server.getLocalPort();
    }

    public int mesaCount() {
        return mesas.size();
    }

    /** Pros testes nao esperarem minutos. Chame antes de start(). */
    void useTimes(long liveIdle, long webIdle, long maxWait, long watch) {
        liveIdleMs = liveIdle;
        webIdleMs = webIdle;
        maxWaitMs = maxWait;
        watchMs = watch;
    }

    int tunnelCount() {
        return tunnels.size();
    }

    int connectionCount() {
        return connections.get();
    }

    long bytesThisMonth() {
        return usage.bytesThisMonth();
    }

    public void start() {
        Thread.ofPlatform().daemon().name("ponte-accept").start(this::acceptLoop);
        Thread.ofPlatform().daemon().name("ponte-ping").start(() -> {
            while (running) {
                try {
                    Thread.sleep(PING_MS);
                } catch (InterruptedException ex) {
                    return;
                }
                for (Mesa m : mesas.values()) {
                    // cada um na sua: um mestre que parou de ler nao atrasa o sinal dos outros
                    Thread.ofVirtual().start(() -> {
                        if (!m.sendLine("PING")) dropMesa(m);
                    });
                }
            }
        });
        Thread.ofPlatform().daemon().name("ponte-vigia").start(this::watchLoop);
    }

    /** Fecha o que travou e, no limite do mes, tudo que gasta dados. */
    private void watchLoop() {
        long lastSave = System.nanoTime();
        while (running) {
            try {
                Thread.sleep(watchMs);
            } catch (InterruptedException ex) {
                return;
            }
            try {
                long now = System.nanoTime();
                boolean over = usage.exceeded();
                for (Tunnel t : tunnels) {
                    if (over || t.stuck(now, liveIdleMs, webIdleMs)) t.close();
                }
                waiting.forEach((socket, w) -> {
                    if ((now - w.since()) / 1_000_000 > maxWaitMs) closeQuietly(socket);
                });
                if ((now - lastSave) / 1_000_000 >= 30_000) {
                    usage.save();
                    limits.cleanUp();
                    lastSave = now;
                }
            } catch (RuntimeException ex) {
                System.err.println("Vigia da ponte: " + ex); // um erro aqui nao pode desligar a vigia
            }
        }
    }

    private void acceptLoop() {
        while (running) {
            Socket s;
            try {
                s = server.accept();
            } catch (IOException ex) {
                if (!running) return;
                try {
                    Thread.sleep(200); // ex.: sem arquivos livres no sistema; insistir sem parar so gastaria o processador
                } catch (InterruptedException stop) {
                    return;
                }
                continue;
            }
            String ip = RelayLimits.addressOf(s.getInetAddress());
            if (connections.get() >= MAX_CONNECTIONS || !limits.startWaiting(ip)) {
                closeQuietly(s);
                continue;
            }
            connections.incrementAndGet();
            waiting.put(s, new Waiting(ip, System.nanoTime()));
            Thread.ofVirtual().start(() -> {
                try {
                    handle(s, ip);
                } finally {
                    doneWaiting(s);
                    connections.decrementAndGet();
                }
            });
        }
    }

    /** Ja disse o que quer (ou saiu). */
    private void doneWaiting(Socket s) {
        Waiting w = waiting.remove(s);
        if (w != null) limits.stopWaiting(w.ip());
    }

    @Override
    public void close() {
        running = false;
        closeQuietly(server);
        for (Mesa m : mesas.values()) closeQuietly(m.control);
        mesas.clear();
        for (Tunnel t : tunnels) t.close();
        for (Socket s : waiting.keySet()) closeQuietly(s);
        usage.save();
    }

    // ------------------------------------------------------------------ conexoes

    private void handle(Socket s, String ip) {
        try {
            s.setSoTimeout(HANDSHAKE_TIMEOUT_MS);
            s.setTcpNoDelay(true);
            s.setKeepAlive(true);
            InputStream in = s.getInputStream();
            String first = readLine(in, 2048);
            if (first == null) {
                closeQuietly(s);
                return;
            }
            String[] parts = first.split(" ");
            if (first.startsWith("CUSTOMIZR-HOST2 ")) {
                boolean ok = parts.length == 4 && (parts[3].equals("TLS") || parts[3].equals("PLAIN"));
                host(s, in, ip, ok ? parts[1] : "", ok ? parts[2] : "", ok && parts[3].equals("TLS"), true);
            } else if (first.startsWith("CUSTOMIZR-HOST ")) {
                boolean ok = parts.length == 3;
                host(s, in, ip, ok ? parts[1] : "", ok ? parts[2] : "", false, false);
            } else if (first.startsWith("CUSTOMIZR-ACCEPT ")) {
                accept(s, parts);
            } else if (first.startsWith("CUSTOMIZR-JOIN2 ") || first.startsWith("CUSTOMIZR-JOIN ")) {
                join(s, ip, parts);
            } else if (first.startsWith("CUSTOMIZR-NUVEM ") && extra != null) {
                doneWaiting(s);
                extra.handle(s, in, ip, first);
            } else if (first.matches("^(GET|POST|HEAD|PUT|OPTIONS) \\S+ HTTP/1\\.[01]$")) {
                web(s, in, ip, first);
            } else {
                closeQuietly(s);
            }
        } catch (IOException | RuntimeException ex) {
            closeQuietly(s);
        }
    }

    private static void refuse(Socket s, String answer) throws IOException {
        reply(s, answer);
        closeQuietly(s);
    }

    private void host(Socket s, InputStream in, String ip, String code, String secret, boolean tls, boolean proves)
            throws IOException {
        if (!CODE.matcher(code).matches() || !SECRET.matcher(secret).matches()) {
            refuse(s, "ERR pedido inválido");
            return;
        }
        if (limits.isBlocked(ip)) {
            refuse(s, "BUSY " + BLOCKED);
            return;
        }
        boolean open = false;
        if (proves) {
            String challenge = RelayKey.newChallenge();
            reply(s, "CHALLENGE " + challenge);
            String answer = readLine(in, 256);
            if (answer == null || !answer.startsWith("PROOF ")) {
                closeQuietly(s);
                return;
            }
            if (!options.hostKey().isEmpty() && !RelayKey.same(answer.substring(6),
                    RelayKey.prove(options.hostKey(), challenge, code, secret))) {
                if (answer.equals("PROOF -") && options.openHosting()) {
                    open = true; // ponte aberta: sem chave tambem abre, enquanto o mestre estiver la
                } else {
                    if (!answer.equals("PROOF -")) limits.wrongKey(ip); // sem chave nenhuma nao e chute
                    refuse(s, answer.equals("PROOF -") ? "ERR esta ponte pede a chave dos mestres" : "ERR a chave da ponte está errada");
                    return;
                }
            }
        } else if (!options.hostKey().isEmpty()) {
            refuse(s, "ERR esta ponte pede a chave dos mestres. Atualize o Customizr");
            return;
        }
        if (usage.exceeded()) {
            refuse(s, "BUSY " + MONTH_LIMIT);
            return;
        }
        Mesa m = new Mesa(code, secret, tls, s);
        m.open = open;
        String refusal;
        synchronized (owners) { // conferir e registrar de uma vez: dois pedidos juntos nao pegam o mesmo codigo
            refusal = register(m);
        }
        if (refusal != null) {
            refuse(s, refusal);
            return;
        }
        doneWaiting(s);
        s.setSoTimeout(PING_MS * 3);
        try {
            m.sendLine("OK");
            // Linhas do mestre (PONG) so mantem a conexao viva; quando ela cai, a mesa sai da ponte.
            while (running && readLine(in, 256) != null) {
                // nada
            }
        } catch (SocketTimeoutException ex) {
            // mestre sumiu
        } finally {
            dropMesa(m);
            synchronized (owners) {
                if (owners.containsKey(code)) owners.put(code, new Owner(secret, System.currentTimeMillis()));
            }
        }
    }

    /** Poe a mesa na ponte; devolve o motivo se nao der. Chamar com a trava de owners. */
    private String register(Mesa m) {
        long now = System.currentTimeMillis();
        Mesa old = mesas.get(m.code);
        Owner owner = owners.get(m.code);
        boolean taken = old != null ? !RelayKey.same(old.secret, m.secret)
                : owner != null && now - owner.lastSeen() < RESERVED_MS && !RelayKey.same(owner.secret(), m.secret);
        if (taken) return "ERR esse código de mesa já está em uso por outro mestre";
        if (old == null && mesas.size() >= MAX_MESAS) return "BUSY a ponte está cheia";
        if (m.open && (old == null || !old.open) && mesas.values().stream().filter(x -> x.open).count() >= MAX_OPEN_MESAS) {
            return "BUSY a ponte está cheia";
        }
        if (old != null) dropMesa(old); // o mesmo mestre reconectando
        mesas.put(m.code, m);
        owners.put(m.code, new Owner(m.secret, now));
        if (owners.size() > MAX_RESERVED) {
            var it = owners.entrySet().iterator();
            while (it.hasNext()) {
                if (!mesas.containsKey(it.next().getKey())) {
                    it.remove();
                    break;
                }
            }
        }
        return null;
    }

    private void dropMesa(Mesa m) {
        mesas.remove(m.code, m);
        closeQuietly(m.control);
        for (Pending p : m.pending.values()) p.host().completeExceptionally(new IOException("mesa fechou"));
        m.pending.clear();
    }

    private void accept(Socket s, String[] parts) throws IOException {
        Mesa m = parts.length == 4 ? mesas.get(parts[1]) : null;
        if (m == null || !RelayKey.same(m.secret, parts[3])) {
            closeQuietly(s);
            return;
        }
        Pending p = m.pending.remove(parts[2]);
        if (p == null) {
            closeQuietly(s);
            return;
        }
        s.setSoTimeout(0);
        doneWaiting(s);
        if (!p.host().complete(s)) closeQuietly(s);
    }

    /** Pede ao mestre uma conexao pra este jogador e espera ela chegar. */
    private Socket openTunnel(Mesa m, String kind, Socket player) throws IOException {
        if (usage.exceeded()) throw new IOException(MONTH_LIMIT);
        if (m.pending.size() >= MAX_PENDING_PER_MESA || m.tunnels.get() >= MAX_TUNNELS_PER_MESA) {
            throw new IOException("mesa cheia");
        }
        String id = Long.toHexString(random.nextLong() & Long.MAX_VALUE);
        Pending p = new Pending(new CompletableFuture<>());
        m.pending.put(id, p);
        String ip = player.getInetAddress() == null ? "?" : player.getInetAddress().getHostAddress();
        if (!m.sendLine("OPEN " + id + " " + kind + " " + ip)) {
            m.pending.remove(id);
            dropMesa(m);
            throw new IOException("o mestre desconectou");
        }
        try {
            return p.host().get(PAIR_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (Exception ex) {
            m.pending.remove(id);
            // o mestre pode ter atendido neste exato momento: essa conexao nao pode ficar esquecida aberta
            if (!p.host().completeExceptionally(new IOException("tarde demais")) && !p.host().isCompletedExceptionally()) {
                closeQuietly(p.host().getNow(null));
            }
            throw new IOException("o mestre não respondeu");
        }
    }

    private void join(Socket s, String ip, String[] parts) throws IOException {
        if (limits.isBlocked(ip)) {
            refuse(s, "BUSY " + BLOCKED);
            return;
        }
        String code = parts.length == 2 ? parts[1].trim().toUpperCase(java.util.Locale.ROOT) : "";
        Mesa m = mesas.get(code);
        if (m == null) {
            limits.wrongCode(ip, code);
            refuse(s, "ERR mesa não encontrada nesta ponte (o mestre abriu a mesa? o código está certo?)");
            return;
        }
        doneWaiting(s);
        if (!limits.playerIn(ip)) {
            refuse(s, "BUSY muitas conexões desse endereço ao mesmo tempo");
            return;
        }
        try {
            Socket hostSide;
            try {
                hostSide = openTunnel(m, "GAME", s);
            } catch (IOException ex) {
                refuse(s, "BUSY " + ex.getMessage());
                return;
            }
            pipe(m, s, hostSide, true, () -> {
                reply(hostSide, "OK");
                reply(s, parts[0].equals("CUSTOMIZR-JOIN2") ? m.tls ? "OK TLS" : "OK PLAIN" : "OK");
            });
        } finally {
            limits.playerOut(ip);
        }
    }

    // ------------------------------------------------------------------ navegador

    private static final Pattern QUERY_MESA = Pattern.compile("[?&]mesa=([A-Za-z0-9-]{4,16})");
    private static final Pattern COOKIE_MESA = Pattern.compile("(?i)customizr_mesa=([A-Z0-9-]{4,16})");

    private void web(Socket s, InputStream in, String ip, String requestLine) throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        head.write((requestLine + "\r\n").getBytes(StandardCharsets.ISO_8859_1));
        String cookieMesa = null;
        boolean live = false;
        while (true) {
            String line = readLine(in, 8192);
            if (line == null) {
                closeQuietly(s);
                return;
            }
            head.write((line + "\r\n").getBytes(StandardCharsets.ISO_8859_1));
            if (head.size() > 32 * 1024) {
                closeQuietly(s);
                return;
            }
            if (line.isEmpty()) break;
            if (line.regionMatches(true, 0, "Upgrade:", 0, 8)) live = line.toLowerCase(java.util.Locale.ROOT).contains("websocket");
            if (line.regionMatches(true, 0, "Cookie:", 0, 7)) {
                Matcher c = COOKIE_MESA.matcher(line);
                if (c.find()) cookieMesa = c.group(1).toUpperCase();
            }
        }
        String target = requestLine.split(" ")[1];
        Matcher q = QUERY_MESA.matcher(target);
        if (q.find()) {
            // /?mesa=CODIGO: guarda num cookie e manda pra pagina da mesa (os pedidos seguintes levam o cookie)
            String code = q.group(1).toUpperCase();
            raw(s, "HTTP/1.1 302 Found\r\nSet-Cookie: customizr_mesa=" + code + "; Path=/; SameSite=Lax\r\n"
                    + "Location: /\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
            closeQuietly(s);
            return;
        }
        if (cookieMesa != null && limits.isBlocked(ip)) {
            raw(s, "HTTP/1.1 429 Too Many Requests\r\nRetry-After: 300\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
            closeQuietly(s);
            return;
        }
        Mesa m = cookieMesa == null ? null : mesas.get(cookieMesa);
        if (m == null && cookieMesa != null) limits.wrongCode(ip, cookieMesa);
        if (m == null) {
            String msg = cookieMesa == null ? "" : "<p style='color:#E98D87'>Mesa " + cookieMesa
                    + " não está aberta agora nesta ponte.</p>";
            String html = "<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width'>"
                    + "<title>Customizr - ponte</title><body style='background:#1B1411;color:#F6E9D3;font:16px Segoe UI,"
                    + "sans-serif;display:grid;place-items:center;height:90vh'><form style='background:#241B16;padding:24px;"
                    + "border-radius:12px;border:1px solid #45342A'><h2 style='color:#FFCF7F;font-family:Georgia'>Customizr</h2>"
                    + msg + "<p>Código da mesa (o mestre te passa):</p><input name=mesa autofocus required "
                    + "style='font-size:20px;text-transform:uppercase;padding:6px'> <button>Entrar</button></form>";
            byte[] body = html.getBytes(StandardCharsets.UTF_8);
            raw(s, "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + body.length
                    + "\r\nConnection: close\r\n\r\n");
            s.getOutputStream().write(body);
            s.getOutputStream().flush();
            closeQuietly(s);
            return;
        }
        doneWaiting(s);
        boolean in60 = limits.playerIn(ip);
        try {
            Socket hostSide;
            try {
                if (!in60) throw new IOException("muitas conexões");
                hostSide = openTunnel(m, "WEB", s);
            } catch (IOException ex) {
                raw(s, "HTTP/1.1 503 Service Unavailable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
                closeQuietly(s);
                return;
            }
            pipe(m, s, hostSide, live, () -> {
                reply(hostSide, "OK");
                hostSide.getOutputStream().write(head.toByteArray());
                hostSide.getOutputStream().flush();
            });
        } finally {
            if (in60) limits.playerOut(ip);
        }
    }

    // ------------------------------------------------------------------ util

    private interface Greeting {
        void send() throws IOException;
    }

    /** Liga as duas pontas ate uma fechar (ou a vigia ver que travou). {@code greeting} = o que vai antes. */
    private void pipe(Mesa m, Socket player, Socket host, boolean live, Greeting greeting) {
        Tunnel t = new Tunnel(player, host, live);
        tunnels.add(t); // antes da primeira escrita: se ela travar, a vigia tambem ve
        m.tunnels.incrementAndGet();
        try {
            player.setSoTimeout(0);
            greeting.send();
            if (!running) return;
            Thread up = Thread.ofVirtual().start(() -> copy(t, true));
            copy(t, false);
            up.join(2000);
        } catch (IOException | InterruptedException ex) {
            // fecha abaixo
        } finally {
            t.close();
            tunnels.remove(t);
            m.tunnels.decrementAndGet();
        }
    }

    private void copy(Tunnel t, boolean fromPlayer) {
        byte[] buf = new byte[16 * 1024];
        try {
            InputStream in = (fromPlayer ? t.player : t.host).getInputStream();
            OutputStream out = (fromPlayer ? t.host : t.player).getOutputStream();
            int n;
            while ((n = in.read(buf)) >= 0) {
                if (fromPlayer) t.fromPlayer = System.nanoTime();
                else t.fromHost = System.nanoTime();
                usage.relayed(n);
                out.write(buf, 0, n);
                out.flush();
            }
        } catch (IOException ignored) {
            // uma ponta caiu
        } finally {
            t.close();
        }
    }

    /** Le uma linha (ate \n) byte a byte, sem ler nada alem dela. null = fim da conexao. */
    static String readLine(InputStream in, int max) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') break;
            if (b.size() >= max) throw new IOException("linha grande demais");
            b.write(c);
        }
        if (c < 0 && b.size() == 0) return null;
        String line = b.toString(StandardCharsets.ISO_8859_1);
        return line.endsWith("\r") ? line.substring(0, line.length() - 1) : line;
    }

    /** Igual readLine, decodificando UTF-8 (respostas da ponte, com acentos). */
    static String readLineUtf8(InputStream in, int max) throws IOException {
        String raw = readLine(in, max);
        return raw == null ? null : new String(raw.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8);
    }

    static void reply(Socket s, String line) throws IOException {
        raw(s, line + "\n");
    }

    private static void raw(Socket s, String text) throws IOException {
        OutputStream out = s.getOutputStream();
        out.write(text.getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    public static void closeQuietly(Closeable c) {
        try {
            if (c != null) c.close();
        } catch (IOException ignored) {
            // nada
        }
    }

    /** Configuracao pelas variaveis do servidor: a chave nao aparece na lista de programas nem no registro. */
    static Options optionsFrom(Map<String, String> env) {
        String limit = env.getOrDefault("PONTE_LIMITE_GB", "").strip();
        double gb;
        try {
            gb = limit.isEmpty() ? 0 : Double.parseDouble(limit.replace(',', '.'));
        } catch (NumberFormatException ex) {
            gb = -1;
        }
        // numero errado nao pode virar "sem limite" sem ninguem perceber
        if (!Double.isFinite(gb) || gb < 0) throw new IllegalArgumentException("PONTE_LIMITE_GB inválido: " + limit);
        String dir = env.getOrDefault("STATE_DIRECTORY", "").split(":")[0];
        String open = env.getOrDefault("PONTE_ABERTA", "").strip().toLowerCase(java.util.Locale.ROOT);
        return new Options(env.get("PONTE_CHAVE"), (long) (gb * 1_000_000_000L),
                java.nio.file.Path.of(dir.isEmpty() ? "." : dir).resolve("uso-da-ponte.properties"),
                open.equals("1") || open.equals("sim") || open.equals("true"));
    }

    private static String gb(long bytes) {
        return String.format(java.util.Locale.ROOT, "%.1f GB", bytes / 1e9);
    }

    public static void main(String[] args) throws Exception {
        int port = DEFAULT_PORT;
        if (args.length > 0) port = Integer.parseInt(args[0]);
        Options options;
        RelayServer relay;
        try {
            options = optionsFrom(System.getenv());
            relay = new RelayServer(port, options);
        } catch (IllegalArgumentException | IOException ex) {
            System.err.println("A ponte não ligou: " + ex.getMessage());
            System.exit(2);
            return;
        }
        relay.start();
        System.out.println("Ponte do Customizr escutando na porta " + relay.getPort() + ".");
        System.out.println(options.hostKey().isEmpty()
                ? "ATENÇÃO: sem chave (PONTE_CHAVE). Qualquer pessoa que achar este endereço pode abrir mesas e gastar seus dados."
                : "Só abre mesa quem tem a chave dos mestres.");
        System.out.println(options.monthlyLimitBytes() == 0 ? "Sem limite de dados por mês (PONTE_LIMITE_GB)."
                : "Limite de dados por mês: " + gb(options.monthlyLimitBytes()) + " (já usados: " + gb(relay.bytesThisMonth()) + ").");
        Runtime.getRuntime().addShutdownHook(new Thread(relay::close));
        int lastMesas = -1;
        for (int minute = 0; ; minute++) {
            int now = relay.mesaCount();
            if (now != lastMesas || minute % 60 == 0) { // so quando muda e de hora em hora: nao enche o registro
                System.out.println("mesas abertas: " + now + ", jogadores ligados: " + relay.tunnelCount()
                        + ", dados no mês: " + gb(relay.bytesThisMonth()));
                lastMesas = now;
            }
            Thread.sleep(60_000);
        }
    }
}
