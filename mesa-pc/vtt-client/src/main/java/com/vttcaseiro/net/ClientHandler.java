package com.vttcaseiro.net;

import com.vttcaseiro.app.Log;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Uma conexao de jogador do lado do servidor: uma thread LE (e entrega pro
 * GameServer) e outra thread ESCREVE, a partir de uma fila propria.
 * <p>
 * Por que a fila: antes, send() escrevia direto no socket -- e o servidor
 * chama send()/broadcast de dentro do seu lock. Um jogador com internet
 * ruim (socket cheio) fazia a escrita esperar, e o servidor inteiro ficava
 * parado esperando ELE. Agora send() so poe na fila e volta na hora; quem
 * espera a rede e a thread de escrita desse jogador, sozinha. Se a fila
 * passar de {@link #MAX_QUEUED} mensagens (jogador travado de vez), a
 * conexao dele e encerrada em vez de acumular memoria pra sempre.
 */
class ClientHandler implements Runnable {
    private static final Log log = Log.of(ClientHandler.class);

    /** Mensagens pendentes por jogador antes de considera-lo travado. */
    static final int MAX_QUEUED = 5000;
    /** Sem receber NADA de um jogador por esse tempo, a conexao dele e encerrada. */
    static final int DEAD_AFTER_MS = 90_000;
    private static final String POISON = "\u0000fim";

    private final Socket socket;
    private final GameServer server;
    private final Writer out;
    private final LinkedBlockingQueue<String> outbox = new LinkedBlockingQueue<>();
    private final Thread writerThread;
    private volatile PlayerSession session;
    /** Desafio desta conexao (ver PasswordProof). */
    private final String challenge = PasswordProof.newChallenge();
    private volatile boolean closed;

    /** IP real de quem veio pela ponte (o socket mostra o IP da ponte). null = o do socket. */
    private volatile String remoteOverride;

    ClientHandler(Socket socket, GameServer server, String remoteOverride) throws IOException {
        this(socket, server);
        this.remoteOverride = remoteOverride;
    }

    /** Entrada ja aberta (o servidor espiou o comeco pra saber se era o navegador). null = a do socket. */
    private java.io.InputStream input;

    ClientHandler(Socket socket, GameServer server, java.io.InputStream input) throws IOException {
        this(socket, server);
        this.input = input;
    }

    ClientHandler(Socket socket, GameServer server) throws IOException {
        this.socket = socket;
        this.server = server;
        socket.setTcpNoDelay(true);
        // conexao morta (o PC do jogador desligou, a internet caiu): some da lista em vez de ficar pra sempre.
        // O programa manda um sinal a cada poucos segundos; a ponte do navegador (conexao local) nao entra nisso.
        if (socket.getInetAddress() != null && !socket.getInetAddress().isLoopbackAddress()) socket.setSoTimeout(DEAD_AFTER_MS);
        this.out = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
        this.writerThread = new Thread(this::writeLoop, "client-writer-" + socket.getRemoteSocketAddress());
        this.writerThread.setDaemon(true);
        this.writerThread.start();
    }

    void setSession(PlayerSession session) {
        this.session = session;
    }

    PlayerSession getSession() {
        return session;
    }

    String getChallenge() {
        return challenge;
    }

    /** IP de quem conectou (pro limite de tentativas de senha). */
    String remoteAddress() {
        if (remoteOverride != null) return "ponte:" + remoteOverride; // nunca conta como conexao local
        return socket.getInetAddress() == null ? "?" : socket.getInetAddress().getHostAddress();
    }

    String getPlayerName() {
        return session != null ? session.playerName() : "desconhecido";
    }

    boolean isGm() {
        return session != null && session.gm();
    }

    /** So assistindo: o servidor recusa tudo que muda a mesa. */
    boolean isSpectator() {
        return session != null && session.spectator();
    }

    /** Tokens que ESTE cliente tem na tela agora (o servidor manda so os que ele ve). */
    final java.util.Set<String> knownTokens = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** Grupo dividido: cena separada em que este cliente esta (null = a do grupo). Pro mestre: a que ele olha. */
    volatile String sideScene;
    /** Saiu um pouco (/ausente) e o recado. */
    volatile boolean away;
    volatile String awayNote;
    /** Cor do nome no chat ("#RRGGBB" ou null). */
    volatile String nameColor;
    /** Ultima troca de nome (nao vira spam de "agora se chama"). */
    volatile long lastRenameAt;
    /** Ultima vez que este mestre chamou todos (pra nao virar sirene). */
    volatile long lastCallAllAt;
    /** Bytes de imagem que este cliente ja mandou (jogador tem cota: nao enche o disco do mestre). */
    long uploadedImageBytes;
    /** Entrou com a senha de mestre (o co-mestre e mestre sem ela: nao muda papel de ninguem). */
    volatile boolean masterProved;
    /** Errou a senha da mesa ou a de mestre nesta conexao. */
    volatile boolean wrongPassword;
    /** Ultima posicao do mouse aceita (o servidor descarta as que chegam rapido demais). So na trava da mesa. */
    long lastCursorAt;
    long lastMeasureAt;
    long lastTypingAt;

    boolean ownsToken(String tokenOwnerId) {
        return session != null && session.owns(tokenOwnerId);
    }

    /** Pode mover e mexer no token: dono, mestre, ou o token e de todos (espectador nao). */
    boolean mayHandle(String tokenOwnerId) {
        return ownsToken(tokenOwnerId)
                || (session != null && !session.spectator() && com.vttcaseiro.model.TokenModel.EVERYONE.equals(tokenOwnerId));
    }

    /** Codifica e poe na fila (nao bloqueia). */
    void send(NetMessage message) {
        sendEncoded(NetCodec.encode(message));
    }

    /** Linha JSON ja pronta -- o broadcast codifica UMA vez pra todos. */
    void sendEncoded(String line) {
        if (closed) return;
        if (outbox.size() >= MAX_QUEUED) {
            log.warn(getPlayerName() + " nao esta recebendo as mensagens (fila cheia) -- desconectando.");
            abort();
            return;
        }
        outbox.offer(line);
    }

    /** Marca, na fila, o lugar de uma imagem (uma linha de JSON nunca comeca com isto). */
    private static final String IMAGE = "\u0001imagem:";
    /** Imagens que ja estao na fila deste jogador. */
    private final java.util.Set<String> queuedImages = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /**
     * Poe uma imagem na fila. So o id espera: os bytes sao lidos na hora de mandar (muitas imagens esperando uma
     * internet lenta enchiam a memoria do mestre, e ler o disco aqui parava a mesa). Pedida de novo antes de sair: vai
     * uma vez so.
     */
    void sendImage(String assetId) {
        if (assetId != null && !closed && queuedImages.add(assetId)) sendEncoded(IMAGE + assetId);
    }

    private void writeLine(String line) throws IOException {
        String text = line;
        if (line.startsWith(IMAGE)) {
            String assetId = line.substring(IMAGE.length());
            text = server.imageLine(assetId);
            queuedImages.remove(assetId);
            if (text == null) return;
        }
        out.write(text);
        out.write('\n');
    }

    /** Quantas mensagens esperam pra sair (pros testes). */
    int queuedCount() {
        return outbox.size();
    }

    private void writeLoop() {
        try {
            while (true) {
                String line = outbox.poll(1, TimeUnit.SECONDS);
                if (line == null) {
                    if (socket.isClosed()) break;
                    continue;
                }
                if (line == POISON) break;
                writeLine(line);
                // Junta o que mais estiver na fila antes de mandar pela rede.
                String next;
                while ((next = outbox.poll()) != null && next != POISON) {
                    writeLine(next);
                }
                out.flush();
                if (next == POISON) break;
            }
        } catch (IOException ex) {
            // socket caiu -- a thread de leitura percebe e limpa a conexao
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } finally {
            closeSocket();
        }
    }

    @Override
    public void run() {
        try (InputStreamReader reader = new InputStreamReader(input != null ? input : socket.getInputStream(),
                StandardCharsets.UTF_8)) {
            BoundedLineReader in = new BoundedLineReader(reader);
            send(NetMessage.challenge(challenge)); // primeira coisa: o desafio da senha
            String line;
            while ((line = in.readLine()) != null) {
                try {
                    NetMessage msg = NetCodec.decode(line);
                    if (msg == null || msg.type == null) {
                        continue;
                    }
                    LocalPaths.strip(msg);
                    if ("ping".equals(msg.type)) {
                        send(NetMessage.pong());
                        continue;
                    }
                    server.handleIncoming(msg, this);
                } catch (RuntimeException ex) {
                    // uma linha invalida (JSON quebrado) nao derruba a conexao inteira
                    log.warn("Mensagem invalida de " + getPlayerName() + ": " + ex.getMessage());
                }
            }
        } catch (BoundedLineReader.LineTooLongException ex) {
            log.warn(getPlayerName() + ": " + ex.getMessage());
        } catch (IOException ex) {
            // conexao caiu -- comportamento normal quando o jogador fecha o programa
        } finally {
            server.removeClient(this);
            close();
        }
    }

    /** Fecha com educacao: a thread de escrita manda o que ja estava na fila
     * (ex.: "senha incorreta") e so entao fecha o socket. */
    void close() {
        if (closed) return;
        closed = true;
        outbox.offer(POISON);
    }

    /** Fecha na hora, descartando a fila (jogador travado). */
    void abort() {
        closed = true;
        outbox.clear();
        outbox.offer(POISON);
        closeSocket();
    }

    private void closeSocket() {
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }
}
