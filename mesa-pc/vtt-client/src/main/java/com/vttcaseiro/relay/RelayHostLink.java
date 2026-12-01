package com.vttcaseiro.relay;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Lado do MESTRE: mantem a mesa registrada na ponte e, a cada jogador que chega
 * ({@code OPEN}), abre uma conexao nova com a ponte e entrega ela pro servidor do jogo
 * (ou pro servidor do navegador), como se o jogador tivesse conectado direto.
 * Se a ligacao cair, tenta de novo sozinho.
 */
public final class RelayHostLink {

    private static final String ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

    private final String relayHost;
    private final int relayPort;
    private final String code;
    private final String secret;
    private final BiConsumer<Socket, String> gameAcceptor;
    private final BiConsumer<Socket, String> webAcceptor;
    private final Consumer<String> status;
    /** Chave dos mestres desta ponte (vazia = ponte sem chave). */
    private final String key;
    /** A mesa usa criptografia de ponta a ponta? (a ponte avisa o programa do jogador) */
    private final boolean tls;
    private volatile boolean running;
    private volatile Socket control;
    private volatile Thread thread;

    /** A ponte recusou e tentar de novo igual nao adianta (chave errada, codigo de outro mestre...). */
    public static final class RefusedException extends IOException {
        public RefusedException(String message) {
            super(message);
        }
    }

    /**
     * @param gameAcceptor recebe (conexao ja ligada ao jogador, IP real dele) pro servidor do jogo
     * @param webAcceptor  idem pro navegador (null = sem jogadores pelo navegador)
     * @param status       mensagens pra tela ("Conectado a ponte", "Reconectando...")
     */
    public RelayHostLink(String relayHost, int relayPort, String code, String secret,
                         BiConsumer<Socket, String> gameAcceptor, BiConsumer<Socket, String> webAcceptor,
                         Consumer<String> status) {
        this(relayHost, relayPort, code, secret, "", false, gameAcceptor, webAcceptor, status);
    }

    public RelayHostLink(String relayHost, int relayPort, String code, String secret, String key, boolean tls,
                         BiConsumer<Socket, String> gameAcceptor, BiConsumer<Socket, String> webAcceptor,
                         Consumer<String> status) {
        this.key = key == null ? "" : key.strip();
        this.tls = tls;
        this.relayHost = relayHost;
        this.relayPort = relayPort;
        this.code = code;
        this.secret = secret;
        this.gameAcceptor = gameAcceptor;
        this.webAcceptor = webAcceptor;
        this.status = status == null ? s -> { } : status;
    }

    /** Codigo curto pra passar aos jogadores, ex. "K7P-Q2X" (sem letras que confundem). */
    public static String newCode() {
        SecureRandom r = new SecureRandom();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            if (i == 3) b.append('-');
            b.append(ALPHABET.charAt(r.nextInt(ALPHABET.length())));
        }
        return b.toString();
    }

    public static String newSecret() {
        SecureRandom r = new SecureRandom();
        String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 32; i++) b.append(chars.charAt(r.nextInt(chars.length())));
        return b.toString();
    }

    public String getCode() {
        return code;
    }

    public boolean isRunning() {
        return running;
    }

    /**
     * Registra a mesa (espera a resposta da ponte) e segue escutando em segundo plano.
     * @throws IOException se nao conseguiu falar com a ponte ou ela recusou (ex.: codigo de outro mestre)
     */
    public void start() throws IOException {
        start(false);
    }

    /**
     * Igual, e com {@code keepTrying} uma falha passageira (sem internet agora, ponte reiniciando) nao desiste: segue
     * tentando em segundo plano.
     * @return true se a mesa ja esta na ponte
     */
    public boolean start(boolean keepTrying) throws IOException {
        running = true;
        Socket first = null;
        try {
            first = register();
        } catch (RefusedException ex) {
            running = false;
            throw ex;
        } catch (IOException ex) {
            if (!keepTrying || !running) {
                running = false;
                throw ex;
            }
            status.accept("Ainda não deu pra entrar na ponte (" + reason(ex) + "). Vou continuar tentando.");
        }
        Socket s = first;
        synchronized (this) { // stop() ao mesmo tempo: ou ele ve a thread, ou ela nem comeca
            if (!running) throw new IOException("a mesa foi fechada");
            thread = Thread.ofPlatform().daemon().name("ponte-mestre").unstarted(() -> loop(s));
            thread.start();
        }
        return first != null;
    }

    public synchronized void stop() {
        running = false;
        RelayServer.closeQuietly(control);
        if (thread != null) thread.interrupt();
    }

    private static String reason(IOException ex) {
        return ex.getMessage() == null ? "sem resposta" : ex.getMessage();
    }

    private Socket register() throws IOException {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(relayHost, relayPort), 8000);
            s.setSoTimeout(RelayServer.HANDSHAKE_TIMEOUT_MS);
            s.setKeepAlive(true);
            write(s, "CUSTOMIZR-HOST2 " + code + " " + secret + (tls ? " TLS" : " PLAIN"));
            String answer = RelayServer.readLineUtf8(s.getInputStream(), 512);
            if (answer != null && answer.startsWith("CHALLENGE ")) {
                write(s, "PROOF " + (key.isEmpty() ? "-" : RelayKey.prove(key, answer.substring(10), code, secret)));
                answer = RelayServer.readLineUtf8(s.getInputStream(), 512);
            } else if (answer == null) {
                throw new IOException("a ponte fechou a conexão (ela pode ser de uma versão antiga)");
            }
            if (!"OK".equals(answer)) throw refusal(answer);
            s.setSoTimeout(RelayServer.PING_MS * 3);
            synchronized (this) {
                if (!running) throw new IOException("a mesa foi fechada");
                control = s;
            }
        } catch (IOException | RuntimeException ex) {
            RelayServer.closeQuietly(s);
            throw ex;
        }
        status.accept("Mesa aberta na ponte " + relayHost + ":" + relayPort + " (código " + code + ").");
        return s;
    }

    private static IOException refusal(String answer) {
        if (answer == null) return new IOException("a ponte não respondeu");
        if (answer.startsWith("ERR ")) return new RefusedException(answer.substring(4));
        if (answer.startsWith("BUSY ")) return new IOException(answer.substring(5));
        return new IOException("resposta estranha da ponte");
    }

    /** {@code s} null = ainda nao conseguiu entrar. */
    private void loop(Socket s) {
        while (running) {
            if (s != null) {
                try {
                    listen(s);
                } catch (IOException ex) {
                    // caiu: tenta de novo abaixo
                }
                RelayServer.closeQuietly(s);
                if (!running) return;
                status.accept("Ligação com a ponte caiu; tentando de novo...");
            }
            s = null;
            long backoff = 2000;
            while (running && s == null) {
                try {
                    Thread.sleep(backoff);
                    s = register();
                } catch (RefusedException ex) {
                    if (running) status.accept("A ponte recusou: " + ex.getMessage());
                    running = false;
                    return;
                } catch (IOException ex) {
                    backoff = Math.min(30_000, backoff * 2);
                } catch (InterruptedException ex) {
                    return;
                }
            }
        }
    }

    private void listen(Socket s) throws IOException {
        InputStream in = s.getInputStream();
        String line;
        while (running && (line = RelayServer.readLine(in, 512)) != null) {
            if (line.equals("PING")) {
                write(s, "PONG");
            } else if (line.startsWith("OPEN ")) {
                String[] p = line.split(" ");
                if (p.length >= 3) {
                    String id = p[1], kind = p[2], ip = p.length > 3 ? p[3] : "?";
                    Thread.ofVirtual().start(() -> openTunnel(id, kind, ip));
                }
            }
        }
    }

    private void openTunnel(String id, String kind, String ip) {
        BiConsumer<Socket, String> target = "WEB".equals(kind) ? webAcceptor : gameAcceptor;
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(relayHost, relayPort), 8000);
            s.setSoTimeout(RelayServer.HANDSHAKE_TIMEOUT_MS);
            if (target == null) {
                // sem servidor do navegador aqui: responde na hora (em vez da ponte esperar 15 s)
                write(s, "CUSTOMIZR-ACCEPT " + code + " " + id + " " + secret);
                String ok = RelayServer.readLine(s.getInputStream(), 64);
                if ("OK".equals(ok)) {
                    s.getOutputStream().write(("HTTP/1.1 503 Service Unavailable\r\nContent-Type: text/plain; charset=utf-8\r\n"
                            + "Connection: close\r\n\r\nO mestre está sem a parte do navegador ligada.").getBytes(StandardCharsets.UTF_8));
                    s.getOutputStream().flush();
                }
                RelayServer.closeQuietly(s);
                return;
            }
            write(s, "CUSTOMIZR-ACCEPT " + code + " " + id + " " + secret);
            String ok = RelayServer.readLine(s.getInputStream(), 64); // byte a byte: nada do jogo e lido aqui
            if (!"OK".equals(ok)) {
                RelayServer.closeQuietly(s);
                return;
            }
            s.setSoTimeout(0);
            s.setTcpNoDelay(true);
            target.accept(s, ip);
        } catch (IOException | RuntimeException ex) {
            RelayServer.closeQuietly(s);
        }
    }

    private static void write(Socket s, String line) throws IOException {
        OutputStream out = s.getOutputStream();
        out.write((line + "\n").getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }

    // ------------------------------------------------------------------ lado do jogador

    /** Conexao ja ligada ao mestre, e se a mesa dele usa criptografia (TLS). */
    public record Joined(Socket socket, boolean tls) {
    }

    /** Igual {@link #joinTable}, so a conexao. */
    public static Socket join(String relayHost, int relayPort, String code) throws IOException {
        return joinTable(relayHost, relayPort, code).socket();
    }

    /**
     * Lado do JOGADOR: conecta na ponte e pede a mesa pelo codigo. Devolve a conexao ja ligada
     * ao mestre (dai o jogo segue normal, inclusive o TLS de ponta a ponta).
     */
    public static Joined joinTable(String relayHost, int relayPort, String code) throws IOException {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(relayHost, relayPort), 8000);
            s.setSoTimeout(RelayServer.PAIR_TIMEOUT_MS + 5000);
            write(s, "CUSTOMIZR-JOIN2 " + code.trim().toUpperCase(java.util.Locale.ROOT));
            String answer = RelayServer.readLineUtf8(s.getInputStream(), 512);
            if (answer == null) throw new IOException("a ponte fechou a conexão (ela pode ser de uma versão antiga)");
            if (!answer.equals("OK TLS") && !answer.equals("OK PLAIN")) {
                // aqui ate o "nao encontrada" e passageiro: o mestre pode estar voltando de uma queda
                throw new IOException(refusal(answer).getMessage());
            }
            s.setSoTimeout(0);
            return new Joined(s, answer.equals("OK TLS"));
        } catch (java.net.SocketTimeoutException ex) {
            RelayServer.closeQuietly(s);
            throw new IOException("a ponte não respondeu a tempo em " + relayHost + ":" + relayPort);
        } catch (java.net.ConnectException ex) {
            RelayServer.closeQuietly(s);
            throw new IOException("não tem ponte ligada em " + relayHost + ":" + relayPort);
        } catch (java.net.UnknownHostException ex) {
            RelayServer.closeQuietly(s);
            throw new IOException("endereço da ponte não encontrado: " + relayHost);
        } catch (IOException | RuntimeException ex) {
            RelayServer.closeQuietly(s);
            throw ex;
        }
    }
}
