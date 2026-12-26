package com.vttcaseiro.net;

import com.vttcaseiro.app.Log;
import com.vttcaseiro.character.CharacterSheet;
import com.vttcaseiro.library.ImageAssetStore;
import com.vttcaseiro.mob.MobSheet;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.party.Party;

import java.io.IOException;
import java.io.InputStreamReader;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.Timer;
import java.util.TimerTask;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * O lado do jogador: conecta no GameServer, manda as acoes (mover token,
 * rolar dado, chat...) e recebe as atualizacoes de todo mundo via
 * {@link Listener}. Tem um id proprio ({@link #getPlayerId()}) que o
 * servidor usa pra saber quem e dono de qual token -- ESTAVEL entre uma
 * conexao e outra quando passado no construtor (ver com.vttcaseiro.app.
 * AppSettings.getOrCreatePlayerId()), pra reconectar nao fazer perder o
 * controle dos proprios tokens; so e gerado aleatorio aqui dentro se
 * nada for passado. Tem tambem um heartbeat (ping a cada 10s, timeout
 * de 30s sem resposta)
 * pra detectar quando a conexao caiu de verdade -- sem isso, um cabo de
 * rede arrancado no meio do jogo so aparece como "silencio", nunca como
 * um aviso de verdade na tela.
 * <p>
 * IMPORTANTE pra quem for ligar isso na tela (Main.java): os callbacks do
 * Listener rodam numa thread de rede, NAO na thread do JavaFX. Qualquer
 * coisa que mexer em componente de tela dentro de um callback precisa
 * estar dentro de {@code javafx.application.Platform.runLater(() -> ...)}.
 */
public class GameClient {
    private static final Log log = Log.of(GameClient.class);
    private static final long HEARTBEAT_INTERVAL_MS = 10_000;
    private static final long HEARTBEAT_TIMEOUT_MS = 30_000;

    public interface Listener {
        void onSceneSync(SceneModel scene);

        /** So pro mestre: qual cena (nome) chegou e se e uma cena separada do grupo. */
        default void onSceneView(String sceneKey, boolean side) {
        }

        /** So pro mestre: cena separada que ficou vazia, pra gravar. */
        default void onSideSceneClosed(String sceneKey, SceneModel scene) {
        }

        /** Enquete nova ou com votos novos. */
        default void onPoll(String id, String author, String question, java.util.List<String> options,
                            java.util.List<Integer> counts, Integer myVote) {
        }

        /** Lojas abertas pelo mestre. */
        default void onShops(java.util.List<com.vttcaseiro.model.Shop> shops) {
        }

        /** Cenas do mestre que os jogadores podem ver na lista (abertas ou fechadas, menos as escondidas). */
        default void onSceneList(java.util.List<String> names) {
        }

        /** Cena de historia pra mostrar (null = esconder). */
        default void onStory(com.vttcaseiro.model.StoryScene story) {
        }

        /** A mesa foi pausada (ou voltou). */
        default void onTablePause(boolean on) {
        }

        /** A mesa aceitou meu nome novo (pode vir "Ana (2)"). */
        default void onRenamed(String name) {
        }

        /** O mestre silenciou (ou liberou) o chat dos jogadores. */
        default void onChatLock(boolean on) {
        }

        /** O mestre chamou todo mundo. */
        default void onCallAll(String who) {
        }

        /** So pro mestre: limite anonimo pra guardar ou tirar. */
        default void onLimit(NetMessage.LimitRequest request) {
        }

        /** So pro mestre: um jogador quer comprar/vender. */
        default void onSessionAnswer(NetMessage.SessionAnswer answer) {
        }

        default void onShopRequest(NetMessage.ShopRequest request) {
        }

        /** Efeito visual de magia de alguem da mesa (inclusive meu, que volta do servidor). */
        default void onMapEffect(com.vttcaseiro.model.MapEffect effect) {
        }

        /** O mestre puxou a tela pra este ponto. */
        default void onMapPull(String player, double x, double y) {
            onMapPing(player, x, y);
        }

        /** Zonas da cena mudaram. */
        default void onZonesSync(java.util.List<com.vttcaseiro.model.MapZone> zones) {
        }

        /** So pro mestre: um token entrou numa zona. */
        default void onZoneEvent(com.vttcaseiro.model.MapZone zone, TokenModel token, String sceneKey, String ownerName) {
        }

        void onTokenMoved(String tokenId, double x, double y);

        void onTokenAdded(TokenModel token);

        void onTokenRemoved(String tokenId);

        void onRollResult(String player, String detail, int total);

        /** Versao com rotulo e d20 natural (critico). O padrao cai na
         * versao antiga, pra quem nao precisar disso. */
        default void onRollResultLabeled(String player, String label, String detail, int total, Integer naturalD20) {
            onRollResult(player, detail, total);
        }

        /** Rolagem completa, com o aviso de escondida (so voce + mestres). */
        default void onRollResultFull(String player, String label, String detail, int total,
                                      Integer naturalD20, boolean hidden) {
            onRollResultLabeled(player, label, detail, total, naturalD20);
        }

        /** Sussurro (so voce e o destinatario veem). */
        default void onWhisper(String player, String to, String text) {
            onChat(player, "(sussurro para " + to + ") " + text);
        }

        /** O mestre mudou a neblina de guerra. */
        default void onMapPing(String player, double x, double y) {
        }

        default void onGmRequest(String player, com.vttcaseiro.model.GmRequest request) {
        }

        default void onDrawingAdded(com.vttcaseiro.model.Drawing drawing) {
        }

        default void onAudio(com.vttcaseiro.model.AudioCommand command) {
        }

        default void onPinsSync(java.util.List<com.vttcaseiro.model.MapPin> pins) {
        }

        default void onObjectsSync(java.util.List<com.vttcaseiro.model.MapObject> objects) {
        }

        /** Uma imagem que faltava chegou (o mapa redesenha o que usava ela). */
        default void onImageStored(String assetId) {
        }

        /** Penumbra e neblina pela visao (chega logo antes do onWallsSync). */
        default void onSceneLight(Boolean dim, Boolean fogByVision) {
        }

        /** Luzes fixas do mapa (chegam logo antes do onWallsSync). */
        default void onMapSounds(java.util.List<com.vttcaseiro.model.MapSound> sounds) {
        }

        /** Mouse de outra pessoa no mapa; x/y null = saiu do mapa. */
        default void onMapCursor(String player, Double x, Double y) {
        }

        /** Alguem comecou (ou parou) de escrever no chat. */
        default void onTyping(String player, boolean on) {
        }

        /** A regua de outra pessoa (path vazio = apagou). */
        default void onMapMeasure(String player, java.util.List<Double> path, String text, boolean done) {
        }

        default void onMapLights(java.util.List<com.vttcaseiro.model.MapLight> lights) {
        }

        default void onWallsSync(java.util.List<com.vttcaseiro.model.Wall> walls, Boolean visionOn, Boolean dark) {
        }

        default void onDrawingRemoved(String id) {
        }

        default void onDrawingsCleared(String ownerId) {
        }

        default void onHandoutSync(com.vttcaseiro.model.Handout handout) {
        }

        default void onHandoutRemoved(String id) {
        }

        /** Anotacao de jogador compartilhada com o grupo (nova ou mudada). */
        default void onGroupNote(com.vttcaseiro.model.Handout note) {
        }

        default void onGroupNoteRemoved(String id) {
        }

        /** Quadro de investigacao: inteiro (ao entrar) ou uma mudanca. */
        default void onBoardState(com.vttcaseiro.model.InvestigationBoard board) {
        }

        default void onBoardOp(com.vttcaseiro.model.InvestigationBoard.Op op) {
        }

        /** O mestre mandou abrir esta anotacao na tela. */
        default void onHandoutShow(com.vttcaseiro.model.Handout handout) {
        }

        default void onFogSync(com.vttcaseiro.model.Fog fog) {
        }

        /** O mestre mudou rodada/turno/efeitos com duracao. */
        default void onEncounterSync(com.vttcaseiro.model.Encounter encounter) {
        }

        /** Lista de quem esta conectado, com id e papel. */
        default void onPlayers(java.util.List<NetMessage.PlayerInfo> players) {
        }

        /** PV/condicoes/efeitos/iniciativa de um token mudaram. */
        default void onTokenUpdated(TokenModel token) {
        }

        void onChat(String player, String text);

        /** Imagem no chat (whisperTo != null = sussurro). Os bytes chegam por image_data (onImageStored). */
        default void onChatImage(String player, String assetId, String caption, String whisperTo) {
        }

        /** Alguem reagiu (ou tirou a reacao) numa mensagem do chat. */
        default void onChatReaction(String chatId, String player, String emoji) {
        }

        /** Uma mensagem do chat mudou de texto (quem escreveu editou). */
        default void onChatEdited(String chatId, String text) {
        }

        /** Uma mensagem do chat foi apagada. */
        default void onChatDeleted(String chatId) {
        }

        /** As mensagens fixadas no topo do chat mudaram. */
        default void onChatPins(java.util.List<NetMessage.ChatPin> pins) {
        }

        /** Ficha de personagem (de qualquer jogador) chegou/mudou --
         * inclui o inventario individual dela, porque Inventory vive
         * dentro de CharacterSheet. */
        void onCharacterSync(CharacterSheet character);

        /** Ficha de monstro (criada por qualquer um, geralmente o mestre)
         * chegou/mudou -- inclui o loot dela. */
        void onMobSync(MobSheet mob);

        /** Gerenciador de campanha chegou/mudou (jogador recebe so a parte publica). */
        default void onCampaignSync(com.vttcaseiro.model.Campaign campaign) {
        }

        /** Ficha escondida pelo mestre depois de ja ter chegado: apagar a copia local. */
        default void onCharacterRemoved(String id) {
        }

        /** A ficha foi apagada da mesa pra todos ({@code by} = quem apagou; null = ja estava apagada quando entrei). */
        default void onCharacterDeleted(String characterId, String by) {
        }

        /** Monstro escondido pelo mestre depois de ja ter chegado. */
        default void onMobRemoved(String id) {
        }

        /** A Party da mesa chegou/mudou -- inclui o inventario
         * COMPARTILHADO do grupo. */
        void onPartySync(Party party);

        /** Chamado no maximo uma vez por conexao: quando o socket cai, o
         * servidor fecha a ligacao, ou o heartbeat nao recebe pong a
         * tempo. Depois disso o GameClient esta morto -- pra reconectar,
         * crie um GameClient novo. */
        void onDisconnected(String reason);

        /** Icones de condicao da mesa: nome do icone -> imagem (id). */
        default void onStatusIcons(java.util.Map<String, String> icons) {
        }

        /** Entrou: o servidor aceitou (antes de chegar a cena e as fichas). */
        default void onWelcome() {
        }

        /** A MESMA cena mudou de tamanho ou de grade: quem mostra o mapa mantem o zoom e a posicao. */
        default void onSceneUpdated(SceneModel scene) {
            onSceneSync(scene);
        }

        /** Chamado toda vez que algum jogador entra ou sai da mesa --
         * onlinePlayers e a lista inteira de quem esta conectado agora
         * (ja formatada, com "(mestre)" no nome de quem for), nao so a
         * novidade. */
        void onPresenceUpdate(java.util.List<String> onlinePlayers);
    }

    private final Listener listener;
    /** Id estavel deste jogador. Antes era SEMPRE um UUID novo gerado
     * aqui mesmo, o que quebrava a "retomada de sessao": TokenModel.
     * ownerId guarda esse id, e PlayerSession.owns() compara por ele --
     * entao reconectar com um id diferente fazia o jogador perder o
     * controle dos proprios tokens, mesmo sendo a mesma pessoa na mesma
     * maquina. Agora quem cria o GameClient pode passar um id estavel
     * (ver com.vttcaseiro.app.AppSettings.getOrCreatePlayerId(),
     * guardado em disco e reaproveitado entre uma conexao e outra); sem
     * passar nenhum (construtores de 1 argumento, usados por quem so
     * quer testar o socket em si), continua gerando um UUID novo. */
    /** O servidor pode dar outro id ao entrar (ver "welcome"). */
    private volatile String playerId;
    private final AtomicBoolean disconnectReported = new AtomicBoolean(false);
    /** Asset store da mesa DESTE jogador -- null se nao tiver mesa por
     * tras (mesmo motivo de GameServer.imageAssetStore ser null em
     * teste manual via socket). */
    private final ImageAssetStore imageAssetStore;
    /** Ids de asset ja mandados nesta conexao -- evita reenviar a MESMA
     * imagem de novo a cada vez que a ficha/token que a usa e
     * sincronizada de novo (por exemplo, toda vez que a ficha e salva).
     * So existe durante a vida desta conexao -- reconectar limpa isso,
     * o que e aceitavel: o pior caso e mandar de novo algo que o outro
     * lado ja tem, nunca deixar de mandar algo que falta. */
    private final Set<String> pushedAssetIds = ConcurrentHashMap.newKeySet();
    private volatile PlayerSession mySession;
    /** Abre quando o servidor aceitou (chegou a cena) ou quando a conexao acabou antes disso. */
    private final java.util.concurrent.CountDownLatch joinDone = new java.util.concurrent.CountDownLatch(1);
    private volatile boolean joined;
    private volatile boolean challenged;
    private volatile String refusal;
    private volatile String endReason;
    private volatile String kickedReason;
    /** Fila de saida: quem manda (a tela) nao espera a rede. */
    private final java.util.concurrent.LinkedBlockingQueue<String> outbox = new java.util.concurrent.LinkedBlockingQueue<>();
    private static final String END = "\u0000fim";
    private Thread writerThread;
    private String tablePassword;
    private String masterPassword;
    private Socket socket;
    private java.io.Writer out;
    private Thread listenThread;
    private Timer heartbeatTimer;
    private volatile boolean running = false;
    private volatile String pendingName;
    private volatile boolean pendingGm;
    private volatile long lastPongTime;
    /** Quando saiu o ultimo ping (pra medir a demora ida e volta) e quanto ela deu (-1 = ainda nao medida). */
    private volatile long pingSentAt;
    private volatile long lastRoundTripMs = -1;

    /** Manda um ping agora; a resposta atualiza {@link #lastRoundTripMs()}. */
    public void sendPing() {
        pingSentAt = System.currentTimeMillis();
        send(NetMessage.ping());
    }

    /** Demora ida e volta do ultimo ping respondido, em ms (-1 = ainda nao deu pra medir). */
    public long lastRoundTripMs() {
        return lastRoundTripMs;
    }

    public GameClient(Listener listener) {
        this(listener, null, null);
    }

    public GameClient(Listener listener, ImageAssetStore imageAssetStore) {
        this(listener, imageAssetStore, null);
    }

    /** playerId null = gera um UUID novo (comportamento antigo, usado por
     * quem so quer testar o socket). Pra retomada de sessao funcionar,
     * passe um id estavel -- ver o javadoc do campo acima. */
    public GameClient(Listener listener, ImageAssetStore imageAssetStore, String playerId) {
        this.listener = listener;
        this.imageAssetStore = imageAssetStore;
        this.playerId = playerId != null && !playerId.isBlank() ? playerId : UUID.randomUUID().toString();
    }

    public String getPlayerId() {
        return playerId;
    }

    /** Chave secreta desta instalacao (vai no hello; sem ela o id fica sem protecao). */
    private volatile String playerSecret;

    public void setPlayerSecret(String secret) {
        this.playerSecret = secret;
    }

    /** Entrar so pra assistir (vale pra proxima conexao). */
    private volatile boolean spectator;

    public void setSpectator(boolean spectator) {
        this.spectator = spectator;
    }

    /** Null ate connect() ser chamado. */
    public PlayerSession getSession() {
        return mySession;
    }

    private boolean tlsEnabled;
    private TlsSupport.TrustPrompt tlsPrompt;

    /** Conectar com criptografia (chame antes de connect). prompt null = aceita codigo novo sem perguntar. */
    public void useTls(TlsSupport.TrustPrompt prompt) {
        this.tlsEnabled = true;
        this.tlsInUse = true;
        this.tlsPrompt = prompt;
    }

    /** Quem confirma o codigo da mesa, se ela usar TLS (pela ponte, o proprio programa descobre que usa). */
    public void setTlsPrompt(TlsSupport.TrustPrompt prompt) {
        this.tlsPrompt = prompt;
    }

    private volatile boolean tlsInUse;

    /** Esta conexao ficou criptografada? */
    public boolean isTls() {
        return tlsInUse;
    }

    /** Codigo da mesa na ponte (null = conexao direta). host/port viram o endereco da ponte. */
    private String relayCode;

    public void useRelay(String code) {
        this.relayCode = code == null || code.isBlank() ? null : code.trim().toUpperCase();
    }

    public void connect(String host, int port, String playerName, boolean isGm) throws IOException {
        connect(host, port, playerName, isGm, null, null);
    }

    /** Igual {@link #connect(String, int, String, boolean)}, mas
     * mandando as senhas de mesa/mestre no "hello" (ver GameServer.
     * handleIncoming, caso "hello") -- null/vazio funciona exatamente
     * como antes (mesa sem senha, pedido de mestre sem senha). */
    public void connect(String host, int port, String playerName, boolean isGm,
            String tablePassword, String masterPassword) throws IOException {
        this.mySession = new PlayerSession(playerId, playerName, isGm && !spectator, spectator);
        this.tablePassword = tablePassword;
        this.masterPassword = masterPassword;
        if (relayCode != null) {
            // Pela ponte: a conexao vem ja ligada ao mestre; o TLS (se tiver) e de ponta a ponta.
            com.vttcaseiro.relay.RelayHostLink.Joined joinedRelay =
                    com.vttcaseiro.relay.RelayHostLink.joinTable(host, port, relayCode);
            Socket raw = joinedRelay.socket();
            // A ponte avisa que a mesa usa TLS (ninguem precisa marcar). Ela so liga, nunca desliga: quem marcou continua
            // exigindo, e o codigo da mesa e conferido com o mestre como sempre.
            tlsInUse = tlsEnabled || joinedRelay.tls();
            if (tlsInUse) {
                javax.net.ssl.SSLSocket s;
                try {
                    s = (javax.net.ssl.SSLSocket) TlsSupport.trustAllClient().getSocketFactory()
                            .createSocket(raw, host, port, true);
                    s.setSoTimeout(CONNECT_TIMEOUT_MS);
                    TlsSupport.verify(s, "ponte:" + relayCode, tlsPrompt);
                    s.setSoTimeout(0);
                } catch (IOException | RuntimeException ex) {
                    raw.close();
                    throw ex;
                }
                socket = s;
            } else {
                socket = raw;
            }
        } else if (tlsEnabled) {
            Socket raw = openSocket(host, port);
            javax.net.ssl.SSLSocket s = (javax.net.ssl.SSLSocket) TlsSupport.trustAllClient().getSocketFactory()
                    .createSocket(raw, host, port, true);
            s.setSoTimeout(CONNECT_TIMEOUT_MS); // o aperto de mao TLS tambem nao pode travar pra sempre
            TlsSupport.verify(s, host + ":" + port, tlsPrompt); // confere o codigo ANTES de mandar a senha
            s.setSoTimeout(0);
            socket = s;
        } else {
            socket = openSocket(host, port);
        }
        socket.setTcpNoDelay(true);
        socket.setKeepAlive(true);
        out = new java.io.BufferedWriter(new java.io.OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
        running = true;
        lastPongTime = System.currentTimeMillis();
        send(NetMessage.ping()); // fala primeiro: numa porta so, o servidor sabe na hora que nao e um navegador
        writerThread = new Thread(this::writeLoop, "game-client-write");
        writerThread.setDaemon(true);
        writerThread.start();
        listenThread = new Thread(() -> listenLoop(playerName, isGm), "game-client-listen");
        listenThread.setDaemon(true);
        listenThread.start();
        startHeartbeat();
    }

    private void writeLoop() {
        try {
            while (true) {
                String line = outbox.take();
                if (line == END) {
                    out.flush();
                    return;
                }
                out.write(line);
                out.write('\n');
                if (outbox.isEmpty()) out.flush();
            }
        } catch (IOException ex) {
            if (running) fail("Conexão perdida: " + ex.getMessage());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    /** O servidor recusou de proposito (senha, versao, muitas tentativas): tentar de novo igual nao adianta. */
    public static final class RefusedException extends IOException {
        public RefusedException(String message) {
            super(message);
        }
    }

    /** Quanto espera o servidor aceitar depois de conectar. */
    public static final int JOIN_TIMEOUT_MS = 15_000;

    /**
     * Espera o servidor aceitar de verdade (conectar na porta nao quer dizer que entrou). Quem recusou ou nao e uma
     * mesa vira um erro com o motivo.
     */
    public void awaitJoined(long timeoutMs) throws IOException {
        boolean done;
        try {
            done = joinDone.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("a entrada foi interrompida");
        }
        if (joined) return;
        if (refusal != null) throw new RefusedException(refusal);
        if (!challenged) {
            throw new IOException("o endereço respondeu, mas não é uma mesa do Customizr. Confira a porta (a do mestre, "
                    + "normalmente 55055) e se os dois usam a mesma opção de criptografia (TLS) e a mesma versão do programa");
        }
        throw new IOException(done && endReason != null ? "a mesa fechou a conexão antes de você entrar (" + endReason + ")"
                : "a mesa não respondeu a tempo. A conexão pode estar lenta ou o programa do mestre travado");
    }

    /** Motivo, se o mestre tirou este jogador da mesa (null = nao foi isso). */
    public String getKickedReason() {
        return kickedReason;
    }

    /** Quanto espera o outro lado atender antes de desistir (IP errado, firewall, porta fechada). */
    public static final int CONNECT_TIMEOUT_MS = 8000;

    private static Socket openSocket(String host, int port) throws IOException {
        Socket s = new Socket();
        try {
            s.connect(new java.net.InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
        } catch (java.net.SocketTimeoutException ex) {
            s.close();
            throw new IOException("ninguém respondeu em " + host + ":" + port + " em " + CONNECT_TIMEOUT_MS / 1000
                    + " s. Confira o endereço e a porta, se o mestre já clicou em \"Hospedar aqui\" e se o firewall"
                    + " do Windows dele liberou o Customizr (ou use a ponte).");
        } catch (java.net.ConnectException ex) {
            s.close();
            throw new IOException("a conexão foi recusada em " + host + ":" + port + ". O mestre está hospedando "
                    + "nessa porta? (painel Rede > \"Hospedar aqui\")");
        } catch (java.net.UnknownHostException ex) {
            s.close();
            throw new IOException("endereço não encontrado: " + host);
        } catch (IOException | RuntimeException ex) {
            s.close();
            throw ex;
        }
        return s;
    }

    private void startHeartbeat() {
        heartbeatTimer = new Timer("game-client-heartbeat", true);
        heartbeatTimer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                if (!running) {
                    return;
                }
                if (System.currentTimeMillis() - lastPongTime > HEARTBEAT_TIMEOUT_MS) {
                    fail("Sem resposta do servidor por " + (HEARTBEAT_TIMEOUT_MS / 1000) + " segundos.");
                    return;
                }
                sendPing();
            }
        }, HEARTBEAT_INTERVAL_MS, HEARTBEAT_INTERVAL_MS);
    }

    private void listenLoop(String playerName, boolean isGm) {
        // O hello so sai quando chega o desafio do servidor (ver dispatch,
        // caso "challenge") -- a senha vai como prova HMAC, nunca em texto.
        this.pendingName = playerName;
        this.pendingGm = isGm;
        // Qualquer byte que chega prova que a conexao esta viva. So o "pong" nao serve: numa internet lenta ele fica
        // na fila atras das imagens do mapa, e o programa achava que a conexao tinha caido no meio do download.
        java.io.InputStream alive;
        try {
            alive = new java.io.FilterInputStream(socket.getInputStream()) {
                @Override
                public int read() throws IOException {
                    int b = super.read();
                    lastPongTime = System.currentTimeMillis();
                    return b;
                }

                @Override
                public int read(byte[] buf, int off, int len) throws IOException {
                    int n = super.read(buf, off, len);
                    lastPongTime = System.currentTimeMillis();
                    return n;
                }
            };
        } catch (IOException ex) {
            if (running) fail("Conexão perdida: " + ex.getMessage());
            return;
        }
        try (InputStreamReader reader = new InputStreamReader(alive, StandardCharsets.UTF_8)) {
            BoundedLineReader in = new BoundedLineReader(reader);
            String line;
            while (running && (line = in.readLine()) != null) {
                try {
                    dispatch(NetCodec.decode(line));
                } catch (RuntimeException ex) {
                    // Antes, UMA linha invalida (ou um erro no listener) matava
                    // esta thread em silencio: a conexao parecia viva, mas nada
                    // mais chegava. Agora so essa mensagem e descartada.
                    log.warn("Mensagem inválida do servidor ignorada: " + ex.getMessage());
                }
            }
            if (running) {
                fail("O servidor fechou a conexão.");
            }
        } catch (IOException ex) {
            if (running) {
                fail("Conexão perdida: " + ex.getMessage());
            }
        }
    }

    /** Marca a conexao como morta e avisa o Listener exatamente uma vez,
     * mesmo que o heartbeat e a thread de leitura detectem o problema
     * quase ao mesmo tempo (AtomicBoolean em vez de um "if" simples --
     * duas threads diferentes podem chegar aqui juntas). */
    private void fail(String reason) {
        running = false;
        if (heartbeatTimer != null) {
            heartbeatTimer.cancel();
        }
        outbox.offer(END);
        closeSocketQuietly();
        endReason = kickedReason != null ? kickedReason : reason;
        joinDone.countDown();
        if (disconnectReported.compareAndSet(false, true)) {
            log.warn("Cliente desconectado: " + reason);
            listener.onDisconnected(endReason);
        }
    }

    private void closeSocketQuietly() {
        try {
            if (socket != null) socket.close();
        } catch (IOException ignored) {
        }
    }

    private void dispatch(NetMessage msg) {
        if (msg == null || msg.type == null) return;
        LocalPaths.strip(msg);
        switch (msg.type) {
            case "scene_sync" -> {
                if (msg.sceneKey != null || msg.sideView != null) {
                    currentSceneKey = msg.sceneKey;
                    sideViewKey = Boolean.TRUE.equals(msg.sideView) ? msg.sceneKey : null;
                    listener.onSceneView(msg.sceneKey, Boolean.TRUE.equals(msg.sideView));
                }
                if (Boolean.TRUE.equals(msg.keepView)) listener.onSceneUpdated(msg.scene);
                else listener.onSceneSync(msg.scene);
                joined = true;
                joinDone.countDown();
                if (msg.scene != null) {
                    requestImageIfMissing(msg.scene.getBackgroundImageAssetId());
                    for (SceneModel.Floor f : msg.scene.getFloors()) requestImageIfMissing(f.imageAssetId);
                    for (TokenModel token : msg.scene.getTokens()) {
                        requestImageIfMissing(token.getImageAssetId());
                    }
                    for (com.vttcaseiro.model.MapObject o : msg.scene.getObjects()) {
                        requestImageIfMissing(o.getAssetId());
                    }
                }
            }
            case "status_icons" -> {
                java.util.Map<String, String> icons = StatusIconSet.clean(msg.statusIcons);
                listener.onStatusIcons(icons);
                icons.values().forEach(this::requestImageIfMissing);
            }
            case "side_scene_closed" -> listener.onSideSceneClosed(msg.sceneKey, msg.scene);
            case "poll" -> {
                if (msg.text != null && msg.pollOptions != null) listener.onPoll(msg.text, msg.player, msg.label,
                        msg.pollOptions, msg.pollCounts == null ? java.util.List.of() : msg.pollCounts, msg.pollVote);
            }
            case "shops_sync" -> listener.onShops(msg.shops == null ? java.util.List.of() : msg.shops);
            case "scene_list" -> listener.onSceneList(msg.sceneNames == null ? java.util.List.of() : msg.sceneNames);
            case "story" -> {
                if (msg.story != null) {
                    msg.story.sanitize();
                    msg.story.images().forEach(this::requestImageIfMissing);
                }
                listener.onStory(msg.story);
            }
            case "table_pause" -> listener.onTablePause(Boolean.TRUE.equals(msg.locked));
            case "chat_lock" -> listener.onChatLock(Boolean.TRUE.equals(msg.locked));
            case "rename" -> {
                if (msg.player != null && mySession != null) {
                    mySession = new PlayerSession(mySession.playerId(), msg.player, mySession.gm(), mySession.spectator());
                    listener.onRenamed(msg.player);
                }
            }
            case "call_all" -> listener.onCallAll(msg.player);
            case "limit" -> { if (msg.limit != null) listener.onLimit(msg.limit); }
            case "session_answer" -> { if (msg.sessionAnswer != null) listener.onSessionAnswer(msg.sessionAnswer); }
            case "shop_request" -> { if (msg.shopRequest != null) listener.onShopRequest(msg.shopRequest); }
            case "camera_lock" -> { } // versoes antigas travavam a camera; agora cada um mexe so na sua
            case "zones_sync" -> listener.onZonesSync(msg.zones != null ? msg.zones : java.util.List.of());
            case "zone_event" -> {
                if (msg.zones != null && !msg.zones.isEmpty() && msg.token != null)
                    listener.onZoneEvent(msg.zones.get(0), msg.token, msg.sceneKey, msg.player);
            }
            case "move_token" -> listener.onTokenMoved(msg.tokenId, msg.x, msg.y);
            case "add_token" -> {
                listener.onTokenAdded(msg.token);
                if (msg.token != null) {
                    requestImageIfMissing(msg.token.getImageAssetId());
                }
            }
            case "remove_token" -> listener.onTokenRemoved(msg.tokenId);
            case "roll_result" -> listener.onRollResultFull(msg.player, msg.label, msg.detail,
                    msg.total == null ? 0 : msg.total, msg.naturalD20, Boolean.TRUE.equals(msg.hidden));
            case "update_token" -> {
                listener.onTokenUpdated(msg.token);
                if (msg.token != null) requestImageIfMissing(msg.token.getImageAssetId());
            }
            case "welcome" -> {
                if (msg.playerId != null) playerId = msg.playerId;
                mySession = new PlayerSession(playerId, msg.player != null ? msg.player : mySession.playerName(), Boolean.TRUE.equals(msg.isGm),
                        Boolean.TRUE.equals(msg.spectator));
                listener.onWelcome();
            }
            case "kicked" -> kickedReason = msg.text == null ? "O mestre tirou você da mesa." : msg.text;
            case "chat_react" -> listener.onChatReaction(msg.chatId, msg.player, msg.text);
            case "chat_edit" -> listener.onChatEdited(msg.chatId, msg.text);
            case "chat_delete" -> listener.onChatDeleted(msg.chatId);
            case "chat_pins" -> listener.onChatPins(msg.chatPins == null ? java.util.List.of() : msg.chatPins);
            case "chat" -> {
                lastChatId = msg.chatId;
                lastChat = msg;
                lastChatSticker = Boolean.TRUE.equals(msg.sticker);
                if (!joined && "servidor".equals(msg.player) && msg.text != null) refusal = msg.text;
                if (msg.assetId != null) {
                    requestImageIfMissing(msg.assetId);
                    listener.onChatImage(msg.player, msg.assetId, msg.text, msg.whisperTo);
                } else if (msg.whisperTo != null && !msg.whisperTo.isBlank()) {
                    listener.onWhisper(msg.player, msg.whisperTo, msg.text);
                } else {
                    listener.onChat(msg.player, msg.text);
                }
            }
            case "character_sync" -> {
                listener.onCharacterSync(msg.character);
                if (msg.character != null) {
                    requestImageIfMissing(msg.character.getPortraitImageAssetId());
                    requestTemplatePages(msg.character.getTemplate());
                }
            }
            case "mob_sync" -> {
                listener.onMobSync(msg.mob);
                if (msg.mob != null) {
                    requestImageIfMissing(msg.mob.getPortraitImageAssetId());
                    requestTemplatePages(msg.mob.getTemplate());
                }
            }
            case "party_sync" -> {
                if (msg.party != null) rememberChest(msg.party.getChestRev(), msg.party.getSharedInventory());
                listener.onPartySync(msg.party);
            }
            case "image_data" -> {
                if (msg.assetId != null) pushedAssetIds.add(msg.assetId); // veio da mesa: nao precisa mandar de volta
                if (ImageAssetRelay.storeIncoming(imageAssetStore, msg)) listener.onImageStored(msg.assetId);
            }
            case "image_request" -> respondToImageRequest(msg.assetId);
            case "image_prefetch" -> {
                if (msg.assetIds != null) prefetch(msg.assetIds);
            }
            case "presence" -> {
                listener.onPresenceUpdate(msg.onlinePlayers != null ? msg.onlinePlayers : java.util.List.of());
                listener.onPlayers(msg.players != null ? msg.players : java.util.List.of());
            }
            case "encounter_sync" -> listener.onEncounterSync(msg.encounter);
            case "fog_sync" -> listener.onFogSync(msg.fog);
            case "audio" -> {
                if (msg.audio != null) listener.onAudio(msg.audio);
            }
            case "walls_sync" -> {
                listener.onSceneLight(msg.sceneDim, msg.fogByVision);
                listener.onMapLights(msg.lights);
                listener.onMapSounds(msg.sounds);
                listener.onWallsSync(msg.walls, msg.visionOn, msg.sceneDark);
            }
            case "pins_sync" -> listener.onPinsSync(msg.pins);
            case "objects_sync" -> {
                listener.onObjectsSync(msg.objects);
                if (msg.objects != null) for (com.vttcaseiro.model.MapObject o : msg.objects) requestImageIfMissing(o.getAssetId());
            }
            case "drawing_add" -> {
                if (msg.drawing != null) listener.onDrawingAdded(msg.drawing);
            }
            case "drawing_remove" -> listener.onDrawingRemoved(msg.text);
            case "drawing_clear" -> listener.onDrawingsCleared(msg.text);
            case "handout_sync" -> {
                if (msg.handout != null) {
                    requestImageIfMissing(msg.handout.getImageAssetId());
                    listener.onHandoutSync(msg.handout);
                    if (Boolean.TRUE.equals(msg.pull)) listener.onHandoutShow(msg.handout);
                }
            }
            case "handout_remove" -> listener.onHandoutRemoved(msg.text);
            case "group_note" -> {
                if (msg.handout != null) listener.onGroupNote(msg.handout);
            }
            case "group_note_remove" -> listener.onGroupNoteRemoved(msg.text);
            case "board_state" -> {
                if (msg.board != null) listener.onBoardState(msg.board.sanitize());
            }
            case "board_op" -> {
                if (msg.boardOp != null) listener.onBoardOp(msg.boardOp);
            }
            case "campaign_sync" -> {
                if (msg.campaign != null) listener.onCampaignSync(msg.campaign.sanitize());
            }
            case "character_remove" -> {
                if (msg.text == null) return;
                if (Boolean.TRUE.equals(msg.sheetDeleted)) listener.onCharacterDeleted(msg.text, msg.player);
                else listener.onCharacterRemoved(msg.text);
            }
            case "mob_remove" -> {
                if (msg.text != null) listener.onMobRemoved(msg.text);
            }
            case "gm_request" -> {
                if (msg.gmRequest != null) listener.onGmRequest(msg.player, msg.gmRequest);
            }
            case "map_ping" -> {
                if (msg.x != null && msg.y != null) {
                    if (Boolean.TRUE.equals(msg.pull)) listener.onMapPull(msg.player, msg.x, msg.y);
                    else listener.onMapPing(msg.player, msg.x, msg.y);
                }
            }
            case "map_cursor" -> { if (msg.player != null) listener.onMapCursor(msg.player, msg.x, msg.y); }
            case "typing" -> { if (msg.player != null) listener.onTyping(msg.player, Boolean.TRUE.equals(msg.typing)); }
            case "map_measure" -> {
                if (msg.player != null) listener.onMapMeasure(msg.player, msg.path == null ? java.util.List.of() : msg.path,
                        msg.text, Boolean.TRUE.equals(msg.done));
            }
            case "map_fx" -> { if (msg.effect != null && msg.effect.valid()) listener.onMapEffect(msg.effect); }
            case "pong" -> {
                lastPongTime = System.currentTimeMillis();
                if (pingSentAt > 0) lastRoundTripMs = lastPongTime - pingSentAt;
                pingSentAt = 0;
            }
            case "challenge" -> {
                challenged = true;
                NetMessage hello = NetMessage.hello(pendingName, playerId, pendingGm, tablePassword, masterPassword, msg.challenge);
                hello.playerSecret = playerSecret;
                if (spectator) {
                    hello.spectator = true;
                    hello.isGm = false;
                }
                send(hello);
            }
            default -> log.warn("Cliente recebeu tipo desconhecido: " + msg.type);
        }
    }

    /** Codifica agora (a tela pode mudar o objeto depois) e poe na fila: nao espera a rede. */
    void send(NetMessage message) {
        if ("chat".equals(message.type)) {
            String reply = nextReplyId;
            nextReplyId = null;
            if (reply != null && message.replyId == null) message.replyId = reply;
        }
        if (running) outbox.offer(NetCodec.encode(message));
    }

    /** A proxima mensagem do chat que eu mandar responde esta (null = nenhuma). */
    private volatile String nextReplyId;

    public void setNextReply(String chatId) {
        nextReplyId = chatId;
    }

    public void sendChatEdit(String chatId, String text) {
        send(NetMessage.chatEdit(chatId, text));
    }

    public void sendChatDelete(String chatId) {
        send(NetMessage.chatDelete(chatId));
    }

    public void sendChatPin(String chatId, boolean pin) {
        send(NetMessage.chatPin(chatId, pin));
    }

    public void sendMoveToken(String tokenId, double x, double y) {
        send(NetMessage.moveToken(tokenId, x, y));
    }

    /** Copia do token sem a imagem em base64 quando ela ja existe como asset
     * (a imagem vai uma vez so, por image_data -- nao em toda mensagem). */
    private TokenModel withoutInlineImage(TokenModel token) {
        if (token == null || token.getImageData() == null || token.getImageAssetId() == null
                || imageAssetStore == null || !imageAssetStore.exists(token.getImageAssetId())) {
            return token;
        }
        TokenModel copy = NetCodec.deepCopy(token, TokenModel.class);
        copy.setImageData(null);
        return copy;
    }

    private SceneModel withoutInlineImages(SceneModel scene) {
        if (scene == null || imageAssetStore == null) return scene;
        boolean bgInline = scene.getBackgroundImageData() != null && scene.getBackgroundImageAssetId() != null
                && imageAssetStore.exists(scene.getBackgroundImageAssetId());
        boolean tokenInline = scene.getTokens().stream().anyMatch(t -> withoutInlineImage(t) != t);
        if (!bgInline && !tokenInline) return scene;
        SceneModel copy = NetCodec.deepCopy(scene, SceneModel.class);
        if (bgInline) copy.setBackgroundImageData(null);
        for (TokenModel t : copy.getTokens()) {
            if (t.getImageAssetId() != null && imageAssetStore.exists(t.getImageAssetId())) t.setImageData(null);
        }
        return copy;
    }

    public void sendAddToken(TokenModel token) {
        send(NetMessage.addToken(withoutInlineImage(token)));
        if (token != null) {
            pushImageAssetIfNew(token.getImageAssetId());
        }
    }

    public void sendUpdateToken(TokenModel token) {
        if (token != null) pushImageAssetIfNew(token.getImageAssetId()); // imagem trocada: os outros precisam dela
        send(NetMessage.updateToken(withoutInlineImage(token)));
    }

    /** Rolagem com rotulo: mode = null/"normal", "advantage" ou "disadvantage"
     * (nos dois ultimos a expressao e ignorada e vale 1d20 + modifier). */
    public void sendLabeledRoll(String player, String label, String expression, String mode, int modifier) {
        NetMessage m = NetMessage.roll(player, expression);
        m.label = label;
        if (mode != null && !"normal".equals(mode)) {
            m.rollMode = mode;
            m.modifier = modifier;
        }
        send(m);
    }

    public void sendAudio(com.vttcaseiro.model.AudioCommand c) {
        send(NetMessage.audio(c));
    }

    public void sendWalls(SceneModel s) {
        send(NetMessage.wallsSync(s));
    }

    public void sendObjects(SceneModel s) {
        for (com.vttcaseiro.model.MapObject o : s.getObjects()) pushImageAssetIfNew(o.getAssetId());
        send(NetMessage.objectsSync(s.getObjects()));
    }

    public void sendPins(SceneModel s) {
        send(NetMessage.pinsSync(s.getPins()));
    }

    public void sendDoorToggle(String wallId) {
        send(NetMessage.doorToggle(wallId));
    }

    public void sendDrawingAdd(com.vttcaseiro.model.Drawing d) {
        send(NetMessage.drawingAdd(d));
    }

    public void sendDrawingRemove(String id) {
        send(NetMessage.drawingRemove(id));
    }

    public void sendDrawingClear(String ownerId) {
        send(NetMessage.drawingClear(ownerId));
    }

    public void sendHandout(com.vttcaseiro.model.Handout h) {
        pushImageAssetIfNew(h.getImageAssetId());
        send(NetMessage.handoutSync(h));
    }

    public void sendGroupNote(com.vttcaseiro.model.Handout h) {
        send(NetMessage.groupNote(h));
    }

    public void sendGroupNoteRemove(String id) {
        send(NetMessage.groupNoteRemove(id));
    }

    public void sendBoardOp(com.vttcaseiro.model.InvestigationBoard.Op op) {
        send(NetMessage.boardOp(op));
    }

    public void sendBoardState(com.vttcaseiro.model.InvestigationBoard board) {
        send(NetMessage.boardState(board));
    }

    public void sendHandoutShow(com.vttcaseiro.model.Handout h) {
        pushImageAssetIfNew(h.getImageAssetId());
        send(NetMessage.handoutShow(h));
    }

    public void sendHandoutRemove(String id) {
        send(NetMessage.handoutRemove(id));
    }

    public void sendGmRequest(com.vttcaseiro.model.GmRequest request) {
        send(NetMessage.gmRequest(request));
    }

    public void sendMapEffect(com.vttcaseiro.model.MapEffect e) {
        send(NetMessage.mapEffect(e));
    }

    public void sendAway(boolean on, String note) {
        send(NetMessage.away(on, note));
    }

    public void sendMapCursor(Double x, Double y) {
        send(NetMessage.mapCursor(x, y));
    }

    public void sendTyping(boolean on) {
        send(NetMessage.typing(on));
    }

    public void sendMapMeasure(java.util.List<Double> path, String text, boolean done) {
        send(NetMessage.mapMeasure(path, text, done));
    }

    public void sendMapPing(double x, double y) {
        send(NetMessage.mapPing(x, y));
    }

    public void sendFog(com.vttcaseiro.model.Fog fog) {
        send(NetMessage.fogSync(fog));
    }

    public void sendEncounter(com.vttcaseiro.model.Encounter encounter) {
        send(NetMessage.encounterSync(encounter));
    }

    public void sendWhisper(String player, String to, String text) {
        NetMessage m = NetMessage.chat(player, text);
        m.whisperTo = to;
        send(m);
    }

    /** Igual sendLabeledRoll, com a opcao de rolar escondido. */
    public void sendRoll(String player, String label, String expression, String mode, int modifier, boolean hidden,
                         boolean blind) {
        NetMessage m = NetMessage.roll(player, expression);
        m.label = label;
        if (mode != null && !"normal".equals(mode)) {
            m.rollMode = mode;
            m.modifier = modifier;
        }
        if (hidden || blind) m.hidden = true;
        if (blind) m.blind = true;
        send(m);
    }

    public void sendRoll(String player, String label, String expression, String mode, int modifier, boolean hidden) {
        NetMessage m = NetMessage.roll(player, expression);
        m.label = label;
        if (mode != null && !"normal".equals(mode)) {
            m.rollMode = mode;
            m.modifier = modifier;
        }
        if (hidden) m.hidden = true;
        send(m);
    }

    public void sendRemoveToken(String tokenId) {
        send(NetMessage.removeToken(tokenId));
    }

    public void sendRoll(String player, String expression) {
        send(NetMessage.roll(player, expression));
    }

    public void sendRollAdvantage(String player, int modifier) {
        send(NetMessage.rollAdvantage(player, modifier));
    }

    public void sendRollDisadvantage(String player, int modifier) {
        send(NetMessage.rollDisadvantage(player, modifier));
    }

    public void sendChat(String player, String text) {
        send(NetMessage.chat(player, text));
    }

    /** Chat falando como um personagem/PdM (o servidor so aceita se puder). */
    public void sendChatAs(String player, String speakAs, String text) {
        NetMessage m = NetMessage.chat(player, text);
        m.speakAs = speakAs;
        send(m);
    }

    /** Manda os bytes (se ainda nao foram nesta conexao) e depois a mensagem com o id. */
    public void sendChatImage(String player, String assetId, String caption, String whisperTo) {
        pushImageAssetIfNew(assetId);
        send(NetMessage.chatImage(player, caption, assetId, whisperTo));
    }

    public void sendChatSticker(String player, String assetId, String whisperTo) {
        pushImageAssetIfNew(assetId);
        send(NetMessage.chatSticker(player, assetId, whisperTo));
    }

    public void sendChatReaction(String chatId, String emoji) {
        send(NetMessage.chatReact(chatId, emoji));
    }

    /**
     * Id e "e figurinha?" da mensagem do chat que esta sendo entregue agora. Vale dentro do onChat/onWhisper/
     * onChatImage (sao chamados nesta mesma thread, logo depois de gravar isto).
     */
    private volatile String lastChatId;
    private volatile boolean lastChatSticker;
    /** A mensagem inteira (resposta, "e minha"), mesma regra do lastChatId. */
    private volatile NetMessage lastChat;

    public NetMessage lastChat() {
        return lastChat;
    }

    public String lastChatId() {
        return lastChatId;
    }

    public boolean lastChatSticker() {
        return lastChatSticker;
    }

    public void sendCharacterSync(CharacterSheet character) {
        send(NetMessage.characterSync(character));
        if (character != null) {
            pushImageAssetIfNew(character.getPortraitImageAssetId());
            pushTemplatePages(character.getTemplate());
        }
    }

    /** Ficha criada, importada ou recuperada por aqui: vale mesmo que ela ja tenha sido apagada da mesa. */
    public void sendCharacterRestored(CharacterSheet character) {
        NetMessage m = NetMessage.characterSync(character);
        m.sheetRestored = true;
        send(m);
        pushImageAssetIfNew(character.getPortraitImageAssetId());
        pushTemplatePages(character.getTemplate());
    }

    /** Apaga a ficha pra mesa inteira (o servidor so aceita do dono ou do mestre). */
    public void sendCharacterDeleted(String id) {
        send(NetMessage.characterDeleted(id, null));
    }

    private void pushTemplatePages(com.vttcaseiro.character.SheetTemplate t) {
        if (t == null) return;
        for (com.vttcaseiro.character.SheetTemplate.Page p : t.getPages()) pushImageAssetIfNew(p.assetId);
    }

    /** Ficha de modelo de PDF: as paginas sao imagens da mesa; pede as que ainda nao tem. */
    private void requestTemplatePages(com.vttcaseiro.character.SheetTemplate t) {
        if (t == null) return;
        for (com.vttcaseiro.character.SheetTemplate.Page p : t.getPages()) requestImageIfMissing(p.assetId);
    }

    public void sendCampaign(com.vttcaseiro.model.Campaign c) {
        send(NetMessage.campaignSync(c));
    }

    public void sendMobSync(MobSheet mob) {
        send(NetMessage.mobSync(mob));
        if (mob != null) {
            pushImageAssetIfNew(mob.getPortraitImageAssetId());
            pushTemplatePages(mob.getTemplate());
        }
    }

    /** O ultimo bau do grupo que chegou do servidor (ou o que eu mandei depois dele): pra quando a versao nao vem. */
    private volatile com.vttcaseiro.inventory.Inventory partyChestBase;
    /**
     * Cada versao do bau que chegou (ou a que eu mandei partindo dela). A mudanca vai com o bau da versao de onde ela
     * partiu, nao com o ultimo que chegou: o grupo novo pode chegar antes da tela trocar, e ai a mudanca do outro sumia.
     */
    private final java.util.LinkedHashMap<Long, com.vttcaseiro.inventory.Inventory> chestByRev = new java.util.LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(java.util.Map.Entry<Long, com.vttcaseiro.inventory.Inventory> e) {
            return size() > 50;
        }
    };

    private void rememberChest(long rev, com.vttcaseiro.inventory.Inventory chest) {
        com.vttcaseiro.inventory.Inventory copy = NetCodec.deepCopy(chest, com.vttcaseiro.inventory.Inventory.class);
        partyChestBase = copy;
        if (rev > 0) synchronized (chestByRev) { chestByRev.put(rev, copy); }
    }

    public void sendMobRemoved(String mobId) {
        send(NetMessage.mobRemove(mobId));
    }

    public void sendPartySync(Party party) {
        NetMessage m = NetMessage.partySync(party);
        if (party != null) {
            // o bau de antes vai junto: o servidor soma so o que eu mudei (outro jogador pode ter mexido agora)
            long rev = party.getChestRev();
            com.vttcaseiro.inventory.Inventory sent = NetCodec.deepCopy(party.getSharedInventory(), com.vttcaseiro.inventory.Inventory.class);
            synchronized (chestByRev) {
                com.vttcaseiro.inventory.Inventory from = rev > 0 ? chestByRev.get(rev) : null;
                m.partyBase = from != null ? from : partyChestBase;
                // mandar de novo partindo da mesma versao (antes da resposta) soma so o que mudou desde este envio
                if (rev > 0) chestByRev.put(rev, sent);
            }
            partyChestBase = sent;
        }
        send(m);
    }

    /** So deve ser chamado por quem e mestre -- o servidor confere de
     * novo do lado dele (ver GameServer.handleIncoming, caso
     * "scene_sync"), entao mandar isso sem ser mestre simplesmente nao
     * tem efeito nenhum, nao precisa checar aqui tambem. */
    /** Nome (arquivo) da cena aberta e, se o mestre esta olhando uma cena separada, o nome dela. */
    private volatile String currentSceneKey;
    private volatile String sideViewKey;

    public String getSideViewKey() {
        return sideViewKey;
    }

    /** Mestre abre uma cena pro grupo (sai da cena separada que estava olhando). */
    public void sendSceneOpen(SceneModel scene, String sceneKey) {
        currentSceneKey = sceneKey;
        sideViewKey = null;
        sendSceneSwitch(scene);
    }

    /** Mestre leva um jogador pra uma cena (null = volta pro grupo). */
    /** Fala num idioma do jogo (quem nao conhece recebe embaralhado). */
    public void sendChatLanguage(String player, String text, String language) {
        NetMessage m = NetMessage.chat(player, text);
        m.language = language;
        send(m);
    }

    public void sendPoll(String id, String question, java.util.List<String> options) {
        send(NetMessage.poll(id, null, question, options, null, null));
    }

    public void sendPollVote(String id, int option) {
        send(NetMessage.pollVote(id, option));
    }

    public void sendShops(java.util.List<com.vttcaseiro.model.Shop> shops) {
        send(NetMessage.shopsSync(shops));
    }

    public void sendSceneList(java.util.List<String> names) {
        send(NetMessage.sceneList(names));
    }

    public void sendStory(com.vttcaseiro.model.StoryScene s) {
        if (s != null) s.images().forEach(this::pushImageAssetIfNew);
        send(NetMessage.story(s));
    }

    public void sendNameColor(String color) {
        send(NetMessage.nameColor(color));
    }

    public void sendChatLock(boolean on) {
        send(NetMessage.chatLock(on));
    }

    public void sendCallAll() {
        send(NetMessage.callAll(null));
    }

    public void sendRename(String name) {
        send(NetMessage.rename(name));
    }

    public void sendTablePause(boolean on) {
        send(NetMessage.tablePause(on));
    }

    public void sendLimit(NetMessage.LimitRequest r) {
        send(NetMessage.limit(r));
    }

    public void sendSessionAnswer(NetMessage.SessionAnswer a) {
        send(NetMessage.sessionAnswer(a));
    }

    public void sendShopRequest(NetMessage.ShopRequest r) {
        send(NetMessage.shopRequest(r));
    }

    public void sendMapPull(double x, double y) {
        send(NetMessage.mapPull(x, y));
    }

    public void sendZonesSync(java.util.List<com.vttcaseiro.model.MapZone> zones) {
        send(NetMessage.zonesSync(zones));
    }

    public void sendSplitScene(String playerId, String sceneKey, SceneModel scene) {
        sendSplitScene(playerId, sceneKey, scene, null);
    }

    /** Com {@code token}: o token vai junto (sai da cena onde estava e aparece na nova). */
    public void sendSplitScene(String playerId, String sceneKey, SceneModel scene, TokenModel token) {
        NetMessage split = NetMessage.splitScene(playerId, sceneKey, scene == null ? null : withoutInlineImages(scene));
        split.token = token;
        send(split);
        if (scene != null) {
            pushImageAssetIfNew(scene.getBackgroundImageAssetId());
            for (SceneModel.Floor f : scene.getFloors()) pushImageAssetIfNew(f.imageAssetId);
            for (TokenModel t : scene.getTokens()) pushImageAssetIfNew(t.getImageAssetId());
            for (com.vttcaseiro.model.MapObject o : scene.getObjects()) pushImageAssetIfNew(o.getAssetId());
        }
    }

    /** Mestre passa a olhar a cena separada {@code sceneKey} (null = a do grupo). */
    public void sendGmView(String sceneKey) {
        send(NetMessage.gmView(sceneKey));
    }

    /** Mestre manda os icones de condicao dele (as imagens vao junto) pra todos verem iguais. */
    public void sendStatusIcons(java.util.Map<String, String> icons) {
        java.util.Map<String, String> clean = StatusIconSet.clean(icons);
        clean.values().forEach(this::pushImageAssetIfNew);
        NetMessage m = new NetMessage();
        m.type = "status_icons";
        m.statusIcons = clean;
        send(m);
    }

    /** Mestre tira um jogador da mesa. */
    public void sendKick(String targetPlayerId) {
        send(NetMessage.kick(targetPlayerId));
    }

    /** Mestre muda o papel de alguem: "mestre" (co-mestre), "jogador" ou "espectador". */
    public void sendSetRole(String targetPlayerId, String role) {
        send(NetMessage.setRole(targetPlayerId, role));
    }

    /** A mesma cena com a grade ou o tamanho mudado (ninguem perde o zoom nem a posicao). */
    public void sendSceneUpdate(SceneModel scene) {
        sendScene(scene, true);
    }

    public void sendSceneSwitch(SceneModel scene) {
        sendScene(scene, false);
    }

    private void sendScene(SceneModel scene, boolean keepView) {
        NetMessage sw = NetMessage.sceneSwitch(withoutInlineImages(scene));
        sw.sceneKey = currentSceneKey;
        sw.sideView = sideViewKey != null ? Boolean.TRUE : null;
        if (keepView) sw.keepView = true;
        send(sw);
        if (scene != null) {
            pushImageAssetIfNew(scene.getBackgroundImageAssetId());
            for (SceneModel.Floor f : scene.getFloors()) pushImageAssetIfNew(f.imageAssetId);
            for (TokenModel token : scene.getTokens()) {
                pushImageAssetIfNew(token.getImageAssetId());
            }
            for (com.vttcaseiro.model.MapObject o : scene.getObjects()) {
                pushImageAssetIfNew(o.getAssetId());
            }
        }
    }

    /** Manda os bytes de um asset de imagem pra quem esta do outro lado,
     * SE: (1) existe mesmo (assetId nao e null), (2) este jogador tem
     * uma mesa com asset store de verdade, (3) o asset esta guardado
     * localmente, e (4) ainda nao foi mandado nesta mesma conexao. Isso
     * e o que faz uma imagem nova (de um token, ficha, monstro ou mapa)
     * realmente chegar nos outros jogadores -- sem isso, so o ID
     * trafegaria, e o outro lado nunca teria os bytes de verdade. */
    public void pushImageAssetIfNew(String assetId) {
        if (assetId == null || imageAssetStore == null) {
            return;
        }
        if (!pushedAssetIds.add(assetId)) {
            return; // ja mandado nesta conexao
        }
        if (!imageAssetStore.exists(assetId)) {
            return; // nada pra mandar (pode ser um id que chegou da rede, nao criado aqui)
        }
        try {
            send(ImageAssetRelay.encode(imageAssetStore, assetId));
        } catch (IOException ex) {
            log.warn("Não foi possível mandar o asset " + assetId + ": " + ex.getMessage());
        }
    }

    /** Pede pela rede um asset que acabou de chegar referenciado (num
     * token/ficha/monstro/cena) mas que eu ainda nao tenho guardado --
     * o servidor responde direto se tiver, ou repassa o pedido pra quem
     * tiver (ver GameServer, caso "image_request"). */
    private void requestImageIfMissing(String assetId) {
        if (assetId == null || imageAssetStore == null || imageAssetStore.exists(assetId)) {
            return;
        }
        send(NetMessage.imageRequest(assetId));
    }

    /** Pedidos de "proxima cena" esperando (um a cada {@link #PREFETCH_GAP_MS}, pra nao entupir a rede no meio do jogo). */
    private final java.util.Deque<String> prefetchQueue = new java.util.concurrent.ConcurrentLinkedDeque<>();
    private volatile java.util.concurrent.ScheduledExecutorService prefetchTimer;
    static final long PREFETCH_GAP_MS = 1500;

    /** O mestre avisou as imagens da proxima cena: pede aos poucos as que eu ainda nao tenho. */
    void prefetch(java.util.List<String> ids) {
        if (imageAssetStore == null) return;
        prefetchQueue.clear(); // vale so a ultima "proxima cena"
        for (String id : ids) if (id != null && !imageAssetStore.exists(id)) prefetchQueue.add(id);
        if (prefetchQueue.isEmpty() || prefetchTimer != null) return;
        synchronized (prefetchQueue) {
            if (prefetchTimer != null) return;
            java.util.concurrent.ScheduledExecutorService t = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                Thread th = new Thread(r, "pre-baixa-cena");
                th.setDaemon(true);
                return th;
            });
            prefetchTimer = t;
            t.scheduleWithFixedDelay(() -> {
                String id = prefetchQueue.poll();
                if (id == null || !running) {
                    synchronized (prefetchQueue) {
                        if (prefetchQueue.isEmpty() || !running) {
                            prefetchTimer = null;
                            t.shutdown();
                        }
                    }
                    return;
                }
                requestImageIfMissing(id);
            }, 0, PREFETCH_GAP_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
        }
    }

    /** Mestre: avisa os outros das imagens da proxima cena (o servidor repassa). */
    public void sendImagePrefetch(java.util.List<String> ids) {
        if (ids == null || ids.isEmpty()) return;
        send(NetMessage.imagePrefetch(ids));
    }

    /** Alguem pediu um asset que talvez so EU tenha (ver GameServer,
     * caso "image_request" repassado quando o servidor nao tem o asset
     * guardado) -- responde so se eu realmente tiver. */
    private void respondToImageRequest(String assetId) {
        if (assetId == null || imageAssetStore == null || !imageAssetStore.exists(assetId)) {
            return;
        }
        try {
            send(ImageAssetRelay.encode(imageAssetStore, assetId));
        } catch (IOException ex) {
            log.warn("Não foi possível responder ao pedido do asset " + assetId + ": " + ex.getMessage());
        }
    }

    /** Desconexao pedida pelo proprio jogador (ex.: fechou o programa) --
     * nao dispara onDisconnected, porque isso e normal, nao uma falha. */
    public void disconnect() {
        running = false;
        if (heartbeatTimer != null) {
            heartbeatTimer.cancel();
        }
        outbox.offer(END); // o que ja estava na fila (a ultima ficha salva...) ainda sai, se a rede deixar
        Thread w = writerThread;
        if (w != null && w != Thread.currentThread()) {
            try {
                w.join(400); // se a rede estiver lenta demais, fecha mesmo assim
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
        endReason = "desconectado";
        joinDone.countDown();
        closeSocketQuietly();
    }
}
