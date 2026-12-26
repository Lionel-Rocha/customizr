package com.vttcaseiro.net;

import com.vttcaseiro.app.Log;
import com.vttcaseiro.character.CharacterSheet;
import com.vttcaseiro.dice.DiceException;
import com.vttcaseiro.dice.DiceRoller;
import com.vttcaseiro.dice.RollResult;
import com.vttcaseiro.library.ImageAssetStore;
import com.vttcaseiro.mob.MobSheet;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.party.Party;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

/**
 * O servidor caseiro: roda na maquina de quem hospeda (normalmente o
 * mestre), guarda o {@link SceneModel} que vale pra todo mundo, aceita
 * conexao de cada jogador numa thread por cliente ({@link ClientHandler})
 * e retransmite ("broadcast") toda mudanca pra todo mundo conectado.
 * <p>
 * Cada conexao vira uma {@link PlayerSession} assim que o "hello" chega.
 * Mover/remover um token e validado com {@code ClientHandler.ownsToken}
 * (que delega pra {@code PlayerSession.owns}): o mestre controla
 * qualquer token, um jogador comum so o que e dele. Toda vez que alguem
 * entra ou sai, todo mundo recebe a lista atualizada de quem esta
 * conectado agora ({@code presence}).
 * <p>
 * Testado de verdade via loopback (ver NetSmokeTest.java e o relato no
 * HANDOFF.md) -- diferente da parte de tela (JavaFX), isso aqui rodou e
 * funcionou antes de chegar em voces.
 */
public class GameServer {
    private static final Log log = Log.of(GameServer.class);

    private final int port;
    /** Nao e mais final: o mestre pode trocar de cena no meio da sessao
     * (caso "scene_sync" recebido de um cliente em handleIncoming), e
     * todo mundo ja conectado precisa ficar sabendo -- nao so quem entra
     * depois. */
    private SceneModel scene;
    /**
     * Grupo dividido: {@link #scene} e a cena da mensagem que esta sendo tratada agora (ver {@link #enter}); a do
     * grupo fica em {@code groupScene} e as separadas (um jogador sozinho no porao) em {@code sideScenes}, pelo nome.
     */
    private SceneModel groupScene;
    private String groupKey;
    private final Map<String, SceneModel> sideScenes = new java.util.LinkedHashMap<>();
    private String ctxKey;
    /** Enquetes abertas: id -> pergunta, opcoes, quem criou e o voto de cada jogador (pelo id). */
    private static final class PollState {
        String author;
        String question;
        List<String> options;
        final Map<String, Integer> votes = new java.util.LinkedHashMap<>();
    }

    private final Map<String, PollState> polls = new java.util.LinkedHashMap<>();
    /** Icones de condicao da mesa (quem entra depois recebe). */
    private volatile Map<String, String> statusIcons = Map.of();

    private NetMessage statusIconsMessage() {
        NetMessage m = new NetMessage();
        m.type = "status_icons";
        m.statusIcons = statusIcons;
        return m;
    }

    /** Lojas abertas pelo mestre (quem entra depois recebe). */
    private volatile List<com.vttcaseiro.model.Shop> sharedShops = List.of();
    /** Nomes das cenas que os jogadores veem na lista (o mestre manda sem as escondidas). */
    private volatile List<String> sharedSceneNames = null;

    private NetMessage pollFor(String id, PollState p, ClientHandler c) {
        List<Integer> counts = new java.util.ArrayList<>();
        for (int i = 0; i < p.options.size(); i++) counts.add(0);
        p.votes.values().forEach(v -> { if (v >= 0 && v < counts.size()) counts.set(v, counts.get(v) + 1); });
        Integer mine = c.getSession() == null ? null : p.votes.get(c.getSession().playerId());
        return NetMessage.poll(id, p.author, p.question, p.options, counts, mine);
    }

    private void broadcastPoll(String id, PollState p) {
        for (ClientHandler c : clients) if (c.getSession() != null) c.send(pollFor(id, p, c));
    }

    /** Este cliente conhece o idioma? (mestre sempre; jogador pelas fichas dele) */
    private boolean knowsLanguage(ClientHandler c, String language) {
        if (c.isGm() || c.getSession() == null) return true;
        String me = c.getSession().playerId();
        for (CharacterSheet s : sharedCharacters.values()) {
            String owner = characterOwners.get(s.getId());
            if (owner == null) owner = s.getOwnerPlayerId();
            if (me.equals(owner) && com.vttcaseiro.service.LanguageScramble.knows(s.getLanguages(), language)) return true;
        }
        return false;
    }

    /** Cena de historia na tela de todos (null = nenhuma). */
    private com.vttcaseiro.model.StoryScene story;
    /** Alguem pediu pausa (nao guarda quem). */
    private boolean paused;
    /** O mestre silenciou o chat dos jogadores (rolagens e sussurros continuam). */
    private volatile boolean chatLocked;
    static final long CALL_ALL_EVERY_MS = 10_000;
    private final List<ClientHandler> clients = new CopyOnWriteArrayList<>();
    /** Musica e ambiente tocando agora (quem entra depois ouve o mesmo). */
    private final java.util.Map<String, com.vttcaseiro.model.AudioCommand> playingAudio = new java.util.LinkedHashMap<>();
    /** Entradas do diario que o mestre revelou (quem entra depois recebe). */
    private final java.util.Map<String, com.vttcaseiro.model.Handout> sharedHandouts = new java.util.LinkedHashMap<>();
    /** Anotacoes que os jogadores compartilharam com o grupo (quem entra depois recebe). */
    private final java.util.Map<String, com.vttcaseiro.model.Handout> groupNotes = new java.util.LinkedHashMap<>();
    /** Notas do diario apagadas: quem estava editando e salva depois nao traz a nota de volta. */
    private final java.util.Set<String> removedGroupNoteIds = new java.util.LinkedHashSet<>();
    private static final int MAX_REMOVED_NOTE_IDS = 1000;
    /** Quadro de investigacao dos jogadores (todo mundo mexe, menos espectador). */
    private com.vttcaseiro.model.InvestigationBoard board = new com.vttcaseiro.model.InvestigationBoard();
    static final int MAX_GROUP_NOTES = 500;
    private final Object lock = new Object();

    /** Ultima versao conhecida de cada ficha de personagem/monstro e da
     * Party desta mesa, guardada aqui pra quem ENTRAR DEPOIS receber o
     * estado atual -- sem isso, um jogador que conecta tarde nunca veria
     * as fichas/monstros que ja estavam sincronizados antes dele chegar.
     * Chave e o id da propria ficha/monstro (CharacterSheet.getId()/
     * MobSheet.getId()), nao o nome -- dois personagens podem ter o
     * mesmo nome, nunca o mesmo id. */
    private final Map<String, CharacterSheet> sharedCharacters = new ConcurrentHashMap<>();
    /** Campanha completa (so o mestre manda); jogador recebe a publicCopy(). */
    private volatile com.vttcaseiro.model.Campaign sharedCampaign;
    private final Map<String, MobSheet> sharedMobs = new ConcurrentHashMap<>();
    /** id da ficha -> playerId de quem a sincronizou primeiro. */
    private final Map<String, String> characterOwners = new ConcurrentHashMap<>();
    /** Fichas apagadas da mesa: copia velha de quem estava fora nao as traz de volta. So {@link #characterOwners} continua. */
    private final java.util.LinkedHashSet<String> deletedSheetIds = new java.util.LinkedHashSet<>();
    /** A ultima versao das apagadas, pra recuperar (menos as que este servidor nunca viu). */
    private final Map<String, CharacterSheet> deletedSheets = new java.util.LinkedHashMap<>();
    private static final int MAX_DELETED_SHEETS = 500;
    /** Limite de tentativas de senha por IP (ver LoginGuard). */
    private final LoginGuard loginGuard = new LoginGuard();
    /** O mesmo, so pros chutes da senha de mestre. */
    private final LoginGuard masterGuard = new LoginGuard();
    /**
     * Teto por IP, acima do limite por jogador: atras de um proxy (servidor 24h no Railway) todo mundo chega com o
     * mesmo IP, e um jogador errando a senha nao pode bloquear o grupo. Quem troca de identidade pra chutar senha
     * para aqui.
     */
    static final int MAX_FAILURES_PER_IP = 30;
    private final LoginGuard loginGuardIp = new LoginGuard(System::currentTimeMillis, MAX_FAILURES_PER_IP);
    private final LoginGuard masterGuardIp = new LoginGuard(System::currentTimeMillis, MAX_FAILURES_PER_IP);
    private volatile Party sharedParty;

    /** Asset store da mesa de quem hospeda -- null quando o servidor e
     * aberto sem uma mesa de verdade por tras (ver o main() no fim do
     * arquivo, usado so pra teste manual via socket). Com ele presente,
     * o servidor guarda toda imagem que passa por ele e consegue
     * reenviar pra quem entra depois, sem depender de quem mandou a
     * imagem originalmente ainda estar conectado. */
    private final ImageAssetStore imageAssetStore;

    /** Senha pra ENTRAR na mesa -- null/vazio = mesa sem senha (qualquer
     * um entra, igual sempre foi). */
    private final String tablePassword;
    /** Senha SEPARADA pra ser aceito como MESTRE -- null/vazio = qualquer
     * um que peça isGm=true e aceito como mestre (comportamento antigo,
     * sem checagem nenhuma). Com uma senha configurada, quem mandar
     * isGm=true sem ela certa ainda entra na mesa, so que como jogador
     * comum (ver handleIncoming, caso "hello") -- nunca kickado so por
     * errar essa senha, kickado so por errar a de entrar na mesa. */
    private final String masterPassword;

    private ServerSocket serverSocket;
    private Thread acceptThread;
    private volatile boolean running = false;

    public GameServer(int port, SceneModel scene) {
        this(port, scene, null, null, null);
    }

    public GameServer(int port, SceneModel scene, ImageAssetStore imageAssetStore) {
        this(port, scene, imageAssetStore, null, null);
    }

    public GameServer(int port, SceneModel scene, ImageAssetStore imageAssetStore,
            String tablePassword, String masterPassword) {
        this.port = port;
        // Copia propria: quem hospeda continua mexendo na SceneModel da
        // tela (thread do JavaFX); se o servidor usasse o MESMO objeto, todo
        // add_token entraria duas vezes na lista do mestre (uma pelo
        // servidor, outra quando o broadcast volta) e as duas threads
        // mexeriam na mesma ArrayList ao mesmo tempo.
        this.scene = scene == null ? new SceneModel() : NetCodec.deepCopy(scene, SceneModel.class);
        this.groupScene = this.scene;
        this.imageAssetStore = imageAssetStore;
        this.tablePassword = tablePassword;
        this.masterPassword = masterPassword;
    }

    /** null/vazio sempre "bate" com qualquer coisa -- e assim que uma
     * mesa sem senha continua aceitando todo mundo, e uma tentativa de
     * mestre sem senha de mestre configurada continua sendo aceita como
     * mestre (comportamento antigo preservado quando a senha nao e
     * usada). */
    private static boolean passwordMatches(String expected, String given) {
        if (expected == null || expected.isBlank()) {
            return true;
        }
        return expected.equals(given);
    }

    /** Abre a porta e comeca a aceitar conexoes numa thread separada
     * (nao bloqueia quem chamou). */
    /** TLS: chame antes de start(). null = sem criptografia (como sempre foi). */
    private javax.net.ssl.SSLContext tls;

    public void useTls(javax.net.ssl.SSLContext context) {
        this.tls = context;
    }

    public boolean isTls() {
        return tls != null;
    }

    public void start() throws IOException {
        serverSocket = tls == null ? new ServerSocket(port) : tls.getServerSocketFactory().createServerSocket(port);
        running = true;
        acceptThread = new Thread(this::acceptLoop, "game-server-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    public int getPort() {
        return serverSocket != null ? serverSocket.getLocalPort() : port;
    }

    /** Quem esta conectado agora, com sessao ja identificada (quem ainda
     * nao mandou "hello" nao entra na lista). */
    public List<PlayerSession> getConnectedSessions() {
        return clients.stream()
                .map(ClientHandler::getSession)
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

    /** Quem atende o navegador que chega NESTA porta (com o que ja foi lido do pedido). */
    public interface HttpHandler {
        void accept(Socket socket, java.io.InputStream input);
    }

    private volatile HttpHandler httpHandler;

    /** Uma porta so: programa e navegador entram pela mesma (o servidor olha o comeco da conversa). */
    public void setHttpHandler(HttpHandler handler) {
        this.httpHandler = handler;
    }

    /** Programa antigo nao fala primeiro: depois desse tempo calado, e o programa (o navegador sempre fala). */
    static final int SNIFF_MS = 1500;

    private void acceptLoop() {
        while (running) {
            try {
                Socket socket = serverSocket.accept();
                if (httpHandler == null) {
                    startClient(socket, null);
                    continue;
                }
                // fora desta thread: quem conecta e fica calado nao pode segurar a entrada dos outros
                Thread t = new Thread(() -> sniff(socket), "entrada-" + socket.getRemoteSocketAddress());
                t.setDaemon(true);
                t.start();
            } catch (IOException ex) {
                if (running) {
                    log.error("Erro aceitando conexão", ex);
                }
                // se running==false, e o stop() fechando o socket de proposito -- nao e erro
            }
        }
    }

    private void startClient(Socket socket, java.io.InputStream input) throws IOException {
        ClientHandler handler = new ClientHandler(socket, this, input);
        clients.add(handler);
        if (!running) { // fechou a mesa enquanto este entrava
            clients.remove(handler);
            handler.abort();
            return;
        }
        Thread t = new Thread(handler, "client-" + socket.getRemoteSocketAddress());
        t.setDaemon(true);
        t.start();
    }

    /** Pedido de navegador comeca com letra maiuscula (GET...); o programa comeca com "{". */
    private void sniff(Socket socket) {
        try {
            if (socket instanceof javax.net.ssl.SSLSocket ssl) {
                socket.setSoTimeout(10_000);
                ssl.startHandshake();
            }
            java.io.PushbackInputStream in = new java.io.PushbackInputStream(socket.getInputStream(), 1);
            socket.setSoTimeout(SNIFF_MS);
            int first = '{';
            try {
                first = in.read();
                if (first < 0) {
                    socket.close();
                    return;
                }
                in.unread(first);
            } catch (java.net.SocketTimeoutException quiet) {
                // calado: programa antigo esperando o servidor falar
            }
            socket.setSoTimeout(0);
            HttpHandler http = httpHandler;
            if (first >= 'A' && first <= 'Z' && http != null && running) http.accept(socket, in);
            else startClient(socket, in);
        } catch (IOException ex) {
            com.vttcaseiro.relay.RelayServer.closeQuietly(socket);
        }
    }

    /**
     * Jogador que chegou pela ponte (ver relay.RelayHostLink): a conexao ja esta ligada a ele.
     * Com TLS, o aperto de mao acontece aqui (de ponta a ponta: a ponte nao ve o conteudo).
     */
    public void acceptTunneled(Socket raw, String realIp) {
        if (!running) {
            com.vttcaseiro.relay.RelayServer.closeQuietly(raw);
            return;
        }
        try {
            Socket socket = raw;
            if (tls != null) {
                javax.net.ssl.SSLSocket ssl = (javax.net.ssl.SSLSocket) tls.getSocketFactory()
                        .createSocket(raw, raw.getInetAddress().getHostAddress(), raw.getPort(), true);
                ssl.setUseClientMode(false);
                socket = ssl;
            }
            ClientHandler handler = new ClientHandler(socket, this, realIp == null ? "?" : realIp);
            clients.add(handler);
            Thread t = new Thread(handler, "client-ponte-" + realIp);
            t.setDaemon(true);
            t.start();
        } catch (IOException ex) {
            com.vttcaseiro.relay.RelayServer.closeQuietly(raw);
        }
    }

    void removeClient(ClientHandler handler) {
        if (!clients.remove(handler)) return; // ja tinha saido (tirado pelo mestre)
        if (handler.getSession() != null) {
            synchronized (lock) {
                pruneSides(); // jogador que estava sozinho numa cena saiu: a cena volta pro mestre gravar
            }
            broadcastPresence();
        }
    }

    /** Passa a tratar a cena {@code key} (null = a do grupo). */
    private void enter(String key) {
        SceneModel side = key == null ? null : sideScenes.get(key);
        ctxKey = side == null ? null : key;
        scene = side == null ? groupScene : side;
    }

    /** O cliente esta na cena que esta sendo tratada agora? */
    private boolean inScene(ClientHandler c) {
        return java.util.Objects.equals(c.sideScene, ctxKey);
    }

    /** Cena separada sem ninguem: sai do servidor e vai pros mestres gravarem no disco. */
    private void pruneSides() {
        for (String key : new java.util.ArrayList<>(sideScenes.keySet())) {
            boolean used = clients.stream().anyMatch(c -> key.equals(c.sideScene));
            if (used) continue;
            SceneModel s = sideScenes.remove(key);
            NetMessage m = NetMessage.sideSceneClosed(key, s);
            for (ClientHandler c : clients) if (c.isGm()) c.send(m);
        }
        enter(null);
    }

    /** Lista de cenas separadas agora: nome da cena -> quem esta nela (pro teste e pro mestre). */
    public Map<String, List<String>> splitState() {
        synchronized (lock) {
            Map<String, List<String>> out = new java.util.LinkedHashMap<>();
            for (String key : sideScenes.keySet()) {
                List<String> who = new java.util.ArrayList<>();
                for (ClientHandler c : clients) {
                    if (key.equals(c.sideScene) && c.getSession() != null) who.add(c.getSession().playerName());
                }
                out.put(key, who);
            }
            return out;
        }
    }

    /** Chamado pelo ClientHandler quando chega uma mensagem desse cliente
     * (exceto "ping", que o proprio ClientHandler responde sem passar por
     * aqui). */
    /** Chaves dos jogadores (quem e quem); ver PlayerKeys. Sem arquivo: so na memoria. */
    private PlayerKeys playerKeys = new PlayerKeys(null);

    public void setPlayerKeysFile(java.nio.file.Path file) {
        playerKeys = new PlayerKeys(file);
        rolesFile = file == null ? null : file.resolveSibling("papeis.properties");
        loadRoles();
        pinsFile = file == null ? null : file.resolveSibling("chat-fixadas.json");
        loadPins();
    }

    /** Papel que o mestre deu a cada jogador (por id): "mestre" (co-mestre), "jogador" ou "espectador". */
    private final java.util.Map<String, String> roles = new java.util.concurrent.ConcurrentHashMap<>();
    private java.nio.file.Path rolesFile;

    static final java.util.Set<String> ROLES = java.util.Set.of("mestre", "jogador", "espectador");

    private void loadRoles() {
        roles.clear();
        if (rolesFile == null || !java.nio.file.Files.isRegularFile(rolesFile)) return;
        java.util.Properties p = new java.util.Properties();
        try (java.io.Reader r = java.nio.file.Files.newBufferedReader(rolesFile, java.nio.charset.StandardCharsets.UTF_8)) {
            p.load(r);
        } catch (java.io.IOException | IllegalArgumentException e) {
            log.warn("Nao li os papeis dos jogadores: " + e.getMessage());
            return;
        }
        for (String id : p.stringPropertyNames()) {
            String role = p.getProperty(id);
            if (ROLES.contains(role) && roles.size() < 500) roles.put(id, role);
        }
    }

    private void saveRoles() {
        if (rolesFile == null) return;
        java.util.Properties p = new java.util.Properties();
        p.putAll(roles);
        try (java.io.Writer w = java.nio.file.Files.newBufferedWriter(rolesFile, java.nio.charset.StandardCharsets.UTF_8)) {
            p.store(w, "Papel de cada jogador nesta mesa (o mestre muda em Rede > Conectados agora)");
        } catch (java.io.IOException e) {
            log.warn("Nao gravei os papeis dos jogadores: " + e.getMessage());
        }
    }

    /** Papel guardado pra este jogador (null = o que ele pediu ao entrar). */
    public String roleOf(String playerId) {
        return playerId == null ? null : roles.get(playerId);
    }

    /** Mestre (com a senha de mestre) muda o papel de quem esta na mesa, na hora e pras proximas vezes. */
    private void setRole(NetMessage msg, ClientHandler from) {
        if (!from.masterProved) {
            from.send(NetMessage.chat("servidor", "Só o mestre (com a senha de mestre) muda o papel de alguém."));
            return;
        }
        String role = msg.text;
        if (msg.playerId == null || !ROLES.contains(role)) return;
        if (msg.playerId.equals(from.getSession().playerId())) {
            from.send(NetMessage.chat("servidor", "Você não muda o seu próprio papel."));
            return;
        }
        List<ClientHandler> targets = new java.util.ArrayList<>();
        for (ClientHandler c : clients) {
            if (c.getSession() != null && msg.playerId.equals(c.getSession().playerId())) targets.add(c);
        }
        for (ClientHandler c : targets) {
            if (c.masterProved) {
                from.send(NetMessage.chat("servidor", c.getSession().playerName() + " entrou com a senha de mestre: "
                        + "continua mestre."));
                return;
            }
        }
        if ("jogador".equals(role)) roles.remove(msg.playerId);
        else roles.put(msg.playerId, role);
        saveRoles();
        if (targets.isEmpty()) {
            from.send(NetMessage.chat("servidor", "Guardado: quando essa pessoa entrar, já entra como " + roleName(role) + "."));
            return;
        }
        String name = targets.get(0).getSession().playerName();
        for (ClientHandler c : targets) {
            PlayerSession old = c.getSession();
            PlayerSession now = new PlayerSession(old.playerId(), old.playerName(), "mestre".equals(role),
                    "espectador".equals(role));
            c.setSession(now);
            c.sideScene = null;
            c.knownTokens.clear();
            c.send(NetMessage.welcome(now));
            sendTableState(c, now);
        }
        broadcast(NetMessage.chat("servidor", name + " agora é " + roleName(role) + "."));
        broadcastPresence();
    }

    /** Tudo o que ja foi sincronizado na mesa, do jeito que este papel ve (ao entrar e ao mudar de papel). */
    private void sendTableState(ClientHandler from, PlayerSession session) {
        from.send(NetMessage.sceneSync(sceneFor(from)));
        if (!session.gm()) from.send(NetMessage.cameraUnlock());
        from.send(NetMessage.tablePause(paused));
        from.send(NetMessage.chatLock(chatLocked));
        from.send(NetMessage.story(story));
        // Quem acabou de entrar precisa receber o estado atual de
        // tudo que ja foi sincronizado antes dele chegar -- senao
        // so veria fichas/monstros/party sincronizados DEPOIS da
        // entrada dele.
        sharedCharacters.values().stream().filter(sheet -> canSeeCharacter(from, sheet))
                .forEach(sheet -> from.send(NetMessage.characterSync(sheet)));
        deletedSheetIds.forEach(id -> from.send(NetMessage.characterDeleted(id, null)));
        sharedMobs.values().stream().filter(mob -> from.isGm() || !mob.isHiddenFromPlayers())
                .forEach(mob -> from.send(NetMessage.mobSync(mob)));
        sharedHandouts.values().stream().filter(h -> from.isGm() || h.isFor(session.playerName()))
                .forEach(h -> from.send(NetMessage.handoutSync(h)));
        groupNotes.values().forEach(h -> from.send(NetMessage.groupNote(h)));
        if (!board.getCards().isEmpty()) from.send(NetMessage.boardState(board));
        NetMessage prefetch = lastPrefetch;
        if (prefetch != null && !from.isGm()) from.send(prefetch);
        com.vttcaseiro.model.Campaign camp = sharedCampaign;
        if (camp != null) from.send(NetMessage.campaignSync(from.isGm() ? camp : camp.publicCopy()));
        playingAudio.values().forEach(a -> from.send(NetMessage.audio(a)));
        if (!sharedShops.isEmpty()) from.send(NetMessage.shopsSync(sharedShops));
        if (sharedSceneNames != null && !from.isGm()) from.send(NetMessage.sceneList(sharedSceneNames));
        polls.forEach((id, p) -> from.send(pollFor(id, p, from)));
        if (sharedParty != null) {
            from.send(NetMessage.partySync(sharedParty));
        }
        if (!statusIcons.isEmpty()) from.send(statusIconsMessage());
        if (!chatPins.isEmpty()) from.send(NetMessage.chatPins(chatPins));
    }

    static String roleName(String role) {
        return switch (role) {
            case "mestre" -> "co-mestre";
            case "espectador" -> "espectador";
            default -> "jogador";
        };
    }

    public PlayerKeys playerKeys() {
        return playerKeys;
    }

    /** O que um espectador pode mandar: conversar, apontar no mapa e pedir imagem que ainda nao chegou. */
    static final java.util.Set<String> SPECTATOR_MAY = java.util.Set.of("hello", "chat", "chat_react", "chat_edit", "chat_delete", "map_ping", "map_cursor",
            "image_request", "away", "typing", "map_measure", "name_color", "rename");

    /** Prefixo deste servidor nos ids do chat (outro servidor, outros ids) e o contador. */
    private final String chatPrefix = Long.toString(new java.security.SecureRandom().nextLong() >>> 24, 36);
    private final java.util.concurrent.atomic.AtomicLong chatCount = new java.util.concurrent.atomic.AtomicLong();

    /** O que o servidor lembra de cada mensagem recente: de quem e, quem recebeu (null = todos) e se da pra editar. */
    record ChatRecord(String authorId, String author, String text, java.util.Set<ClientHandler> audience, boolean editable) {
        ChatRecord withText(String t) {
            return new ChatRecord(authorId, author, t, audience, editable);
        }
    }

    static final int MAX_RECENT_CHATS = 1000;
    static final int MAX_PINS = 5;
    static final int MAX_CHAT_TEXT = 4000;
    /** Tamanho do pedaco da mensagem respondida que vai junto. */
    static final int REPLY_SNIPPET = 140;

    private final java.util.Map<String, ChatRecord> recentChats = java.util.Collections.synchronizedMap(
            new java.util.LinkedHashMap<>(256, 0.75f, false) {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<String, ChatRecord> e) {
                    return size() > MAX_RECENT_CHATS;
                }
            });
    private final java.util.List<NetMessage.ChatPin> chatPins = new java.util.concurrent.CopyOnWriteArrayList<>();
    private java.nio.file.Path pinsFile;

    private void loadPins() {
        chatPins.clear();
        if (pinsFile == null || !java.nio.file.Files.isRegularFile(pinsFile)) return;
        try {
            NetMessage.ChatPin[] read = NetCodec.fromJson(java.nio.file.Files.readString(pinsFile), NetMessage.ChatPin[].class);
            if (read == null) return;
            for (NetMessage.ChatPin p : read) {
                if (p != null && p.chatId() != null && chatPins.size() < MAX_PINS) chatPins.add(p);
            }
        } catch (java.io.IOException | RuntimeException e) {
            log.warn("Nao li as mensagens fixadas: " + e.getMessage());
        }
    }

    private void savePins() {
        if (pinsFile == null) return;
        try {
            com.vttcaseiro.library.AtomicFiles.writeString(pinsFile, NetCodec.toJson(chatPins));
        } catch (java.io.IOException e) {
            log.warn("Nao gravei as mensagens fixadas: " + e.getMessage());
        }
    }

    /** Pedaco curto do texto (pra resposta). */
    static String snippet(String text) {
        String t = text == null ? "" : text.strip().replaceAll("\\s+", " ");
        if (t.isEmpty()) return "(imagem)";
        return t.length() > REPLY_SNIPPET ? t.substring(0, REPLY_SNIPPET - 1) + "\u2026" : t;
    }

    /** Resposta so vale pra mensagem que quem responde recebeu; quem escreveu e o texto vem do servidor (nada forjado). */
    private void resolveReply(NetMessage msg, ClientHandler from) {
        ChatRecord rec = msg.replyId == null ? null : recentChats.get(msg.replyId);
        if (rec == null || (rec.audience() != null && !rec.audience().contains(from))) {
            msg.replyId = null;
            msg.replyAuthor = null;
            msg.replyText = null;
            return;
        }
        msg.replyAuthor = rec.author();
        msg.replyText = snippet(rec.text());
    }

    /** Manda a mensagem do chat pra quem deve (null = todos); a copia de quem mandou vai marcada como dela. */
    private void deliverChat(NetMessage msg, ClientHandler from, java.util.Collection<ClientHandler> audience) {
        String line = NetCodec.encode(msg);
        msg.own = Boolean.TRUE;
        String mine = NetCodec.encode(msg);
        msg.own = null;
        for (ClientHandler c : clients) {
            if (c.getSession() == null || (audience != null && !audience.contains(c))) continue;
            c.sendEncoded(c == from ? mine : line);
        }
    }

    private void sendToAudience(NetMessage msg, java.util.Collection<ClientHandler> audience) {
        String line = NetCodec.encode(msg);
        for (ClientHandler c : clients) {
            if (c.getSession() != null && (audience == null || audience.contains(c))) c.sendEncoded(line);
        }
    }

    private static String playerIdOf(ClientHandler c) {
        return c.getSession() == null ? null : c.getSession().playerId();
    }

    private void editChat(NetMessage msg, ClientHandler from) {
        ChatRecord rec = msg.chatId == null ? null : recentChats.get(msg.chatId);
        if (rec == null || !rec.editable() || rec.authorId() == null || !rec.authorId().equals(playerIdOf(from))) {
            from.send(NetMessage.chat("servidor", "Essa mensagem não dá pra editar (é de outra pessoa, tem rolagem ou já é antiga)."));
            return;
        }
        String t = msg.text == null ? "" : msg.text.strip();
        if (t.isEmpty()) return;
        if (t.length() > MAX_CHAT_TEXT) t = t.substring(0, MAX_CHAT_TEXT);
        recentChats.put(msg.chatId, rec.withText(t));
        sendToAudience(NetMessage.chatEdit(msg.chatId, t), rec.audience());
        boolean changed = false;
        for (int i = 0; i < chatPins.size(); i++) {
            NetMessage.ChatPin p = chatPins.get(i);
            if (p.chatId().equals(msg.chatId)) {
                chatPins.set(i, new NetMessage.ChatPin(p.chatId(), p.author(), snippetLong(t)));
                changed = true;
            }
        }
        if (changed) {
            savePins();
            broadcast(NetMessage.chatPins(chatPins));
        }
    }

    private void deleteChat(NetMessage msg, ClientHandler from) {
        if (msg.chatId == null || !msg.chatId.matches("[a-z0-9]{1,20}-\\d{1,12}")) return;
        ChatRecord rec = recentChats.get(msg.chatId);
        boolean mine = rec != null && rec.authorId() != null && rec.authorId().equals(playerIdOf(from));
        if (!mine && !from.isGm()) {
            from.send(NetMessage.chat("servidor", "Só quem escreveu (ou o mestre) apaga a mensagem."));
            return;
        }
        recentChats.remove(msg.chatId);
        sendToAudience(NetMessage.chatDelete(msg.chatId), rec == null ? null : rec.audience());
        if (chatPins.removeIf(p -> p.chatId().equals(msg.chatId))) {
            savePins();
            broadcast(NetMessage.chatPins(chatPins));
        }
    }

    private void pinChat(NetMessage msg, ClientHandler from) {
        if (!from.isGm()) {
            from.send(NetMessage.chat("servidor", "Só o mestre fixa mensagens."));
            return;
        }
        if (msg.chatId == null) return;
        if (Boolean.TRUE.equals(msg.locked)) {
            ChatRecord rec = recentChats.get(msg.chatId);
            if (rec == null || rec.audience() != null) {
                from.send(NetMessage.chat("servidor", rec == null ? "Essa mensagem já é antiga demais pra fixar."
                        : "Sussurro não dá pra fixar (todo mundo veria)."));
                return;
            }
            if (chatPins.stream().anyMatch(p -> p.chatId().equals(msg.chatId))) return;
            while (chatPins.size() >= MAX_PINS) chatPins.remove(0);
            chatPins.add(new NetMessage.ChatPin(msg.chatId, rec.author(), snippetLong(rec.text())));
        } else if (!chatPins.removeIf(p -> p.chatId().equals(msg.chatId))) {
            return;
        }
        savePins();
        broadcast(NetMessage.chatPins(chatPins));
    }

    /** Texto da fixada: ate 400 letras. */
    static String snippetLong(String text) {
        String t = text == null ? "" : text.strip();
        if (t.isEmpty()) return "(imagem)";
        return t.length() > 400 ? t.substring(0, 399) + "\u2026" : t;
    }

    String nextChatId() {
        return chatPrefix + "-" + chatCount.incrementAndGet();
    }

    /** Quanto de imagem um jogador manda por conexao (o mestre nao tem limite). */
    static final long MAX_PLAYER_IMAGE_BYTES = 200L * 1024 * 1024;

    void handleIncoming(NetMessage msg, ClientHandler from) {
        if (from.getSession() != null || !"hello".equals(msg.type) || !isLocal(from.remoteAddress())) {
            handleInOrder(msg, from);
            return;
        }
        // Navegador e playit.gg chegam como 127.0.0.1, fora do limite por IP. Uma entrada local por vez, com espera
        // depois de senha errada (da mesa ou de mestre): abrir muitas conexoes juntas nao acelera os chutes. A espera
        // fica fora da trava da mesa: quem ja esta jogando nao sente nada.
        synchronized (localLoginTurn) {
            handleInOrder(msg, from);
            if (from.wrongPassword) sleepQuietly(LOCAL_WRONG_PASSWORD_DELAY_MS);
        }
    }

    private final Object localLoginTurn = new Object();

    private static boolean isLocal(String ip) {
        return ip.startsWith("127.") || ip.equals("0:0:0:0:0:0:0:1") || ip.equals("::1");
    }

    /** Imagens no maximo num aviso de "proxima cena". */
    static final int PREFETCH_MAX = 120;
    /** O ultimo aviso de "proxima cena" (quem entra depois tambem recebe). */
    private volatile NetMessage lastPrefetch;

    /** Mensagens que nao mudam nada que precisa ser gravado (o servidor 24h nao grava a mesa a toa). */
    private static final Set<String> NOT_SAVED = Set.of("hello", "map_cursor", "map_measure", "map_ping", "away", "typing", "image_request",
            "image_prefetch", "map_fx", "roll", "chat", "gm_request", "audio", "camera_lock", "poll", "poll_vote", "name_color", "call_all", "rename",
            "chat_lock");
    private final java.util.concurrent.atomic.AtomicLong changes = new java.util.concurrent.atomic.AtomicLong();

    /** Conta as mudancas na mesa: quem guarda o estado (servidor 24h) grava quando o numero muda. */
    public long changes() {
        return changes.get();
    }

    /** O que a mesa guarda pra voltar igual depois de reiniciar (servidor 24h). */
    public static final class Saved {
        SceneModel scene;
        String groupKey;
        Map<String, CharacterSheet> characters;
        Map<String, String> owners;
        List<String> deletedSheetIds;
        Map<String, CharacterSheet> deletedSheets;
        com.vttcaseiro.model.Campaign campaign;
        Map<String, MobSheet> mobs;
        Party party;
        Map<String, com.vttcaseiro.model.Handout> handouts;
        Map<String, com.vttcaseiro.model.Handout> notes;
        List<String> removedNotes;
        com.vttcaseiro.model.InvestigationBoard board;
        List<com.vttcaseiro.model.Shop> shops;
        Map<String, String> statusIcons;
        List<String> sceneNames;
    }

    /** Estado da mesa agora, em JSON (cena do grupo, fichas, monstros, diario, notas, lojas...). */
    public String snapshot() {
        synchronized (lock) {
            Saved s = new Saved();
            s.scene = groupScene;
            s.groupKey = groupKey;
            s.characters = new java.util.LinkedHashMap<>(sharedCharacters);
            s.owners = new java.util.LinkedHashMap<>(characterOwners);
            s.deletedSheetIds = new java.util.ArrayList<>(deletedSheetIds);
            s.deletedSheets = new java.util.LinkedHashMap<>(deletedSheets);
            s.campaign = sharedCampaign;
            s.mobs = new java.util.LinkedHashMap<>(sharedMobs);
            s.party = sharedParty;
            s.handouts = new java.util.LinkedHashMap<>(sharedHandouts);
            s.notes = new java.util.LinkedHashMap<>(groupNotes);
            s.removedNotes = new java.util.ArrayList<>(removedGroupNoteIds);
            s.board = board;
            s.shops = sharedShops;
            s.statusIcons = statusIcons;
            s.sceneNames = sharedSceneNames;
            return NetCodec.toJson(s);
        }
    }

    /** Diario da mesa vindo de fora (servidor 24h: o do mestre, quando ele leva a mesa pra nuvem). */
    public void setCampaign(com.vttcaseiro.model.Campaign campaign) {
        synchronized (lock) {
            sharedCampaign = campaign;
            changes.incrementAndGet();
        }
    }

    /** Volta o estado gravado por {@link #snapshot()} (antes de abrir a porta). */
    public void restore(String json) {
        Saved s = NetCodec.fromJson(json, Saved.class);
        if (s == null) return;
        synchronized (lock) {
            if (s.scene != null) {
                groupScene = s.scene;
                scene = s.scene;
            }
            groupKey = s.groupKey;
            sideScenes.clear();
            if (s.characters != null) s.characters.forEach((k, v) -> { if (k != null && v != null) sharedCharacters.put(k, v); });
            if (s.owners != null) s.owners.forEach((k, v) -> { if (k != null && v != null) characterOwners.put(k, v); });
            if (s.deletedSheetIds != null) s.deletedSheetIds.stream().filter(java.util.Objects::nonNull).forEach(deletedSheetIds::add);
            if (s.deletedSheets != null) s.deletedSheets.forEach((k, v) -> { if (k != null && v != null) deletedSheets.put(k, v); });
            sharedCampaign = s.campaign;
            if (s.mobs != null) s.mobs.forEach((k, v) -> { if (k != null && v != null) sharedMobs.put(k, v); });
            sharedParty = s.party;
            if (s.handouts != null) s.handouts.forEach((k, v) -> { if (k != null && v != null) sharedHandouts.put(k, v); });
            if (s.notes != null) s.notes.forEach((k, v) -> { if (k != null && v != null) groupNotes.put(k, v); });
            if (s.removedNotes != null) s.removedNotes.stream().filter(Objects::nonNull).forEach(removedGroupNoteIds::add);
            if (s.board != null) board = s.board.sanitize();
            sharedShops = s.shops == null ? List.of() : s.shops.stream().filter(Objects::nonNull).toList();
            statusIcons = s.statusIcons == null ? Map.of() : s.statusIcons.entrySet().stream()
                    .filter(e -> e.getKey() != null && e.getValue() != null)
                    .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
            sharedSceneNames = s.sceneNames;
        }
    }

    private void handleInOrder(NetMessage msg, ClientHandler from) {
        synchronized (lock) {
            // Antes do "hello" aceito (senha conferida), a conexao nao pode
            // fazer NADA -- senao bastava pular o hello pra mexer em token,
            // ficha ou cena de uma mesa com senha.
            if (!clients.contains(from)) return; // tirado da mesa: o que ainda chegar dele nao vale
            if (from.getSession() == null && !"hello".equals(msg.type)) {
                log.warn("Mensagem \"" + msg.type + "\" antes do hello -- ignorada.");
                return;
            }
            // O nome de quem fala/rola e SEMPRE o da sessao, nunca o que o
            // cliente escreveu no campo "player" (senao qualquer um rola
            // "como" outra pessoa).
            if (from.getSession() != null && ("chat".equals(msg.type) || "roll".equals(msg.type)
                    || "map_ping".equals(msg.type) || "gm_request".equals(msg.type))) {
                msg.player = from.getSession().playerName();
            }
            // numero que nao e numero (NaN/infinito) nao entra: estragaria a cena de todos
            if (msg.x != null && !Double.isFinite(msg.x)) msg.x = null;
            if (msg.y != null && !Double.isFinite(msg.y)) msg.y = null;
            if (msg.token != null && (!Double.isFinite(msg.token.getX()) || !Double.isFinite(msg.token.getY()))) {
                log.warn("Token com posição inválida de " + from.getPlayerName() + " -- ignorado.");
                return;
            }
            if (from.isSpectator() && !SPECTATOR_MAY.contains(msg.type)) {
                if (!"image_data".equals(msg.type)) from.send(NetMessage.chat("servidor", "Você está assistindo (espectador): não dá pra mexer na mesa."));
                return;
            }
            if (from.sideScene != null && !sideScenes.containsKey(from.sideScene)) from.sideScene = null;
            if (!NOT_SAVED.contains(msg.type)) changes.incrementAndGet();
            enter(from.sideScene);
            try {
            switch (msg.type) {
                case "away" -> setAway(from, Boolean.TRUE.equals(msg.away), msg.text);
                case "rename" -> rename(from, msg.text);
                case "name_color" -> {
                    String c = NetMessage.validColor(msg.text);
                    if (java.util.Objects.equals(c, from.nameColor)) break;
                    from.nameColor = c;
                    broadcastPresence();
                }
                case "chat_lock" -> {
                    if (!from.isGm()) {
                        from.send(NetMessage.chat("servidor", "Só o mestre silencia o chat."));
                        break;
                    }
                    boolean on = Boolean.TRUE.equals(msg.locked);
                    if (on == chatLocked) break;
                    chatLocked = on;
                    broadcast(NetMessage.chatLock(on));
                    broadcast(NetMessage.chat("servidor", on
                            ? "O mestre silenciou o chat dos jogadores por enquanto (rolagens e sussurros continuam)."
                            : "O chat está liberado de novo."));
                }
                case "call_all" -> {
                    if (!from.isGm() || from.getSession() == null) break;
                    long now = System.currentTimeMillis();
                    if (now - from.lastCallAllAt < CALL_ALL_EVERY_MS) break;
                    from.lastCallAllAt = now;
                    broadcast(NetMessage.callAll(from.getSession().playerName()));
                }
                case "map_fx" -> {
                    if (msg.effect != null && msg.effect.valid()) {
                        msg.player = from.getSession() == null ? null : from.getSession().playerName();
                        broadcast(msg);
                    }
                }
                case "move_token" -> {
                    Optional<TokenModel> token = findToken(msg.tokenId);
                    if (token.isEmpty()) {
                        log.warn("move_token para um id que não existe: " + msg.tokenId);
                    } else if (!from.mayHandle(token.get().getOwnerId()) && !ownsLinkedSheet(from, token.get())) {
                        // Dono do token OU da ficha ligada move (igual o update_token).
                        from.send(NetMessage.chat("servidor", "Você não controla esse token."));
                        // Devolve a posicao certa: senao o token fica fora do lugar so na tela de quem tentou.
                        from.send(NetMessage.moveToken(token.get().getId(), token.get().getX(), token.get().getY()));
                    } else if (msg.x == null || msg.y == null) {
                        log.warn("move_token sem posição");
                    } else {
                        double oldX = token.get().getX();
                        double oldY = token.get().getY();
                        token.get().setX(msg.x);
                        token.get().setY(msg.y);
                        routeTokenChange(msg, token.get().getId());
                        zoneEvents(token.get(), oldX, oldY);
                        // quem segue este token anda junto
                        for (com.vttcaseiro.service.FollowRules.Moved f : com.vttcaseiro.service.FollowRules.drag(scene, token.get(),
                                msg.x - oldX, msg.y - oldY)) {
                            routeTokenChange(NetMessage.moveToken(f.token().getId(), f.token().getX(), f.token().getY()), f.token().getId());
                            zoneEvents(f.token(), f.oldX(), f.oldY());
                        }
                    }
                }
                case "add_token" -> {
                    if (msg.token != null) {
                        if (!from.isGm()) {
                            if (msg.token.getMobSheetId() != null) {
                                from.send(NetMessage.chat("servidor", "Só o mestre coloca monstros no mapa."));
                                break;
                            }
                            String sheetId = msg.token.getCharacterSheetId();
                            if (sheetId != null && sharedCharacters.containsKey(sheetId)
                                    && !java.util.Objects.equals(characterOwners.get(sheetId), from.getSession().playerId())) {
                                from.send(NetMessage.chat("servidor", "Essa ficha é de outro jogador."));
                                break;
                            }
                            if (findToken(msg.token.getId()).isPresent()) break; // trocaria um token que ja existe
                            // token de jogador e sempre dele (nao cria token "de" outra pessoa)
                            msg.token.setOwnerId(from.getSession() != null ? from.getSession().playerId() : null);
                            msg.token.setHiddenFromPlayers(false);
                            msg.token.setForm(null, false);
                            msg.token.setSummoner(null, false);
                            java.util.SortedSet<Integer> floors = floorsOf(from);
                            if (!floors.contains(scene.floorOf(msg.token))) msg.token.setFloor(floors.first());
                        }
                        if (msg.token.getImageAssetId() != null
                                && !com.vttcaseiro.library.ImageAssetStore.isValidAssetId(msg.token.getImageAssetId())) {
                            msg.token.setImageAssetId(null);
                        }
                        scene.addToken(msg.token);
                        routeTokenChange(msg, msg.token.getId());
                    }
                }
                case "update_token" -> {
                    // PV, condicoes, efeitos, iniciativa, nome, tamanho --
                    // tudo do token MENOS posicao (essa vai por move_token)
                    // e dono (so quem ja controla pode mudar, e nunca pra
                    // tirar o controle do mestre).
                    Optional<TokenModel> token = msg.token == null ? Optional.empty() : findToken(msg.token.getId());
                    if (token.isEmpty()) {
                        log.warn("update_token para um id que não existe");
                    } else if (!from.mayHandle(token.get().getOwnerId()) && !ownsLinkedSheet(from, token.get())) {
                        from.send(NetMessage.chat("servidor", "Você não controla esse token."));
                    } else {
                        boolean wasHidden = token.get().isHiddenFromPlayers();
                        if (!from.isGm()) { // andar, forma e invocacao: so o mestre
                            msg.token.setFloor(token.get().getFloor());
                            msg.token.setForm(token.get().getFormId(), token.get().isFormKeepsMind());
                            msg.token.setSummoner(token.get().getSummonerId(), token.get().isSummonConcentration());
                            msg.token.setAlly(token.get().isAlly()); // aliado do grupo: so o mestre marca
                            if (token.get().hasPublicName()) { // ele so conhece o nome falso: o verdadeiro fica
                                msg.token.setName(token.get().getName());
                                msg.token.setPublicName(token.get().getPublicName());
                            } else {
                                msg.token.setPublicName(null); // nome falso, so o mestre poe
                            }
                            // seguir um token escondido mostraria pra onde ele anda
                            String lead = msg.token.getFollowingId();
                            if (lead != null && !lead.equals(token.get().getFollowingId())
                                    && findToken(lead).map(TokenModel::isHiddenFromPlayers).orElse(true)) {
                                msg.token.setFollowingId(token.get().getFollowingId());
                            }
                        }
                        if (msg.token.getFollowingId() != null
                                && com.vttcaseiro.service.FollowRules.wouldLoop(scene, token.get(), msg.token.getFollowingId())) {
                            msg.token.setFollowingId(null);
                        }
                        String oldMob = token.get().getMobSheetId(), oldSheet = token.get().getCharacterSheetId();
                        token.get().copyStateFrom(msg.token);
                        if (from.isGm()) {
                            token.get().setOwnerId(msg.token.getOwnerId()); // "Dar controle a..."
                        } else {
                            token.get().setHiddenFromPlayers(wasHidden); // so o mestre esconde/revela
                            token.get().setMobSheetId(oldMob); // ...e liga a um monstro
                            String sheet = token.get().getCharacterSheetId();
                            if (sheet != null && sharedCharacters.containsKey(sheet) && !sheet.equals(oldSheet)
                                    && !from.getSession().playerId().equals(characterOwners.get(sheet))) {
                                token.get().setCharacterSheetId(oldSheet); // a ficha e de outro jogador
                            }
                        }
                        msg.token = token.get();
                        // Oculto/revelado, dono novo, luz nova... quem ve o que pode mudar.
                        routeTokenChange(msg, token.get().getId());
                    }
                }
                case "remove_token" -> {
                    Optional<TokenModel> token = findToken(msg.tokenId);
                    if (token.isPresent() && from.ownsToken(token.get().getOwnerId())) {
                        scene.removeToken(token.get());
                        broadcast(msg);
                        for (ClientHandler c : clients) c.knownTokens.remove(msg.tokenId);
                        resyncAll(); // sem esse token, o dono dele pode deixar de ver outros
                    } else if (token.isPresent()) {
                        from.send(NetMessage.chat("servidor", "Você não controla esse token."));
                    }
                }
                case "roll" -> {
                    try {
                        RollResult result;
                        int mod = msg.modifier == null ? 0 : msg.modifier;
                        if ("advantage".equals(msg.rollMode)) {
                            result = DiceRoller.rollWithAdvantage(mod);
                        } else if ("disadvantage".equals(msg.rollMode)) {
                            result = DiceRoller.rollWithDisadvantage(mod);
                        } else {
                            result = DiceRoller.roll(msg.expression);
                        }
                        NetMessage out = NetMessage.rollResult(msg.player, result.detail(), result.total());
                        out.label = msg.label;
                        out.naturalD20 = result.naturalD20();
                        if (Boolean.TRUE.equals(msg.blind)) {
                            // As cegas: so os mestres veem o resultado; quem rolou fica sabendo que rolou.
                            out.hidden = true;
                            for (ClientHandler c : clients) if (c.isGm()) c.send(out);
                            if (!from.isGm()) {
                                from.send(NetMessage.chat("servidor", "Você rolou às cegas" + (msg.label == null ? "" : " ("
                                        + msg.label + ")") + ": só o mestre vê o resultado."));
                            }
                        } else if (Boolean.TRUE.equals(msg.hidden)) {
                            // Rolagem escondida: quem rolou + mestres.
                            out.hidden = true;
                            sendToGmsAnd(out, from);
                        } else {
                            broadcast(out);
                        }
                    } catch (DiceException ex) {
                        broadcast(NetMessage.chat("servidor",
                                msg.player + " tentou rolar \"" + msg.expression + "\": " + ex.getMessage()));
                    }
                }
                case "map_ping" -> {
                    if (!from.isGm()) msg.pull = null; // so o mestre puxa a tela dos outros
                    broadcastExcept(msg, from);
                }
                case "typing" -> {
                    // "fulano esta digitando": no maximo um "comecei" por segundo e meio de cada um
                    boolean on = Boolean.TRUE.equals(msg.typing);
                    long now = System.currentTimeMillis();
                    if (on && now - from.lastTypingAt < 1500) break;
                    from.lastTypingAt = on ? now : 0;
                    NetMessage out = NetMessage.typing(on);
                    out.player = from.getSession().playerName();
                    broadcastExcept(out, from);
                }
                case "map_measure" -> {
                    // regua ao vivo: mesmo limite do mouse; a ultima (soltou ou apagou) sempre passa
                    long now = System.currentTimeMillis();
                    boolean last = Boolean.TRUE.equals(msg.done) || msg.path == null || msg.path.isEmpty();
                    if (!last && now - from.lastMeasureAt < CURSOR_EVERY_MS) break;
                    from.lastMeasureAt = now;
                    java.util.List<Double> pts = msg.path == null ? java.util.List.of() : msg.path;
                    if (pts.size() > NetMessage.MEASURE_MAX_POINTS * 2 || pts.size() % 2 != 0
                            || pts.stream().anyMatch(d -> d == null || !Double.isFinite(d))) break;
                    String text = msg.text == null ? "" : msg.text.length() > 80 ? msg.text.substring(0, 80) : msg.text;
                    NetMessage out = NetMessage.mapMeasure(new java.util.ArrayList<>(pts), text, Boolean.TRUE.equals(msg.done));
                    out.player = from.getSession().playerName();
                    broadcastExcept(out, from);
                }
                case "map_cursor" -> {
                    // mouse ao vivo: no maximo ~16 por segundo de cada um (o resto e descartado, nao enfileira)
                    long now = System.currentTimeMillis();
                    boolean gone = msg.x == null || msg.y == null;
                    if (!gone && now - from.lastCursorAt < CURSOR_EVERY_MS) break;
                    from.lastCursorAt = now;
                    NetMessage out = NetMessage.mapCursor(gone ? null : msg.x, gone ? null : msg.y);
                    out.player = from.getSession().playerName();
                    broadcastExcept(out, from);
                }
                case "camera_lock" -> { } // so versoes antigas mandam: a vista de cada um e so dele
                case "audio" -> {
                    if (!from.isGm() || msg.audio == null) break;
                    com.vttcaseiro.model.AudioCommand c = msg.audio;
                    if (c.loops()) {
                        if (c.isStop()) playingAudio.remove(c.getChannel());
                        else playingAudio.put(c.getChannel(), c);
                    }
                    broadcastExcept(msg, from);
                }
                case "objects_sync" -> {
                    if (!from.isGm()) {
                        from.send(NetMessage.chat("servidor", "Só o mestre mexe nos objetos do mapa."));
                        break;
                    }
                    scene.setObjects(msg.objects);
                    for (ClientHandler c : clients) {
                        if (c != from && c.getSession() != null && inScene(c) && !curtain(c)) c.send(NetMessage.objectsSync(scene.visibleObjects(c.isGm())));
                    }
                }
                case "pins_sync" -> {
                    if (!from.isGm()) {
                        from.send(NetMessage.chat("servidor", "Só o mestre mexe nos pins."));
                        break;
                    }
                    scene.setPins(msg.pins);
                    for (ClientHandler c : clients) {
                        if (c != from && c.getSession() != null && inScene(c) && !curtain(c)) c.send(NetMessage.pinsSync(scene.visiblePins(c.isGm())));
                    }
                }
                case "zones_sync" -> {
                    if (!from.isGm()) {
                        from.send(NetMessage.chat("servidor", "Só o mestre mexe nas zonas."));
                        break;
                    }
                    scene.setZones(msg.zones);
                    for (ClientHandler c : clients) {
                        if (c != from && c.getSession() != null && inScene(c) && !curtain(c)) c.send(NetMessage.zonesSync(scene.visibleZones(c.isGm())));
                    }
                }
                case "walls_sync" -> {
                    if (!from.isGm()) {
                        from.send(NetMessage.chat("servidor", "Só o mestre mexe nas paredes."));
                        break;
                    }
                    scene.setWalls(msg.walls);
                    if (msg.visionOn != null) scene.setVisionEnabled(msg.visionOn);
                    if (msg.sceneDark != null) scene.setDark(msg.sceneDark);
                    if (msg.sceneDim != null) scene.setDim(msg.sceneDim);
                    if (msg.fogByVision != null) scene.setFogByVision(msg.fogByVision);
                    if (msg.lights != null) scene.setLights(msg.lights);
                    if (msg.sounds != null) scene.setSounds(msg.sounds);
                    broadcastExcept(msg, from);
                    resyncAll();
                }
                case "door_toggle" -> {
                    // Qualquer um abre porta; o servidor alterna e manda o estado pra todos.
                    // Trancada e secreta: so o mestre (o jogador nem sabe que a secreta e porta).
                    scene.findWall(msg.text).filter(com.vttcaseiro.model.Wall::isDoor).ifPresent(w -> {
                        if (w.gmOnly() && !from.isGm()) {
                            from.send(NetMessage.chat("servidor", w.isLocked() ? "A porta está trancada." : "Não há porta aí."));
                            return;
                        }
                        w.setOpen(!w.isOpen());
                        broadcast(NetMessage.wallsSync(scene));
                        resyncAll();
                    });
                }
                case "drawing_add" -> {
                    if (msg.drawing == null) break;
                    // mesmo id de um desenho de outra pessoa = trocaria o desenho dela (so o mestre pode)
                    Optional<com.vttcaseiro.model.Drawing> existing = scene.findDrawing(msg.drawing.getId());
                    if (existing.isPresent() && !from.isGm()
                            && !java.util.Objects.equals(existing.get().getOwnerId(), from.getSession().playerId())) {
                        break;
                    }
                    // O dono e quem mandou (o cliente nao escolhe), e o tamanho tem limite.
                    msg.drawing.setOwnerId(from.getSession().playerId());
                    msg.drawing.setPoints(msg.drawing.getPoints());
                    msg.drawing.setText(msg.drawing.getText());
                    if (scene.addDrawing(msg.drawing)) {
                        broadcastExcept(msg, from);
                    } else {
                        from.send(NetMessage.chat("servidor", "A cena já tem desenhos demais."));
                    }
                }
                case "drawing_remove" -> {
                    Optional<com.vttcaseiro.model.Drawing> d = scene.findDrawing(msg.text);
                    if (d.isPresent() && (from.isGm()
                            || java.util.Objects.equals(d.get().getOwnerId(), from.getSession().playerId()))) {
                        scene.removeDrawing(msg.text);
                        broadcastExcept(msg, from);
                    }
                }
                case "drawing_clear" -> {
                    // Mestre pode apagar tudo; jogador so os proprios desenhos.
                    String owner = from.isGm() ? msg.text : from.getSession().playerId();
                    if (scene.clearDrawings(owner) > 0 || owner == null) {
                        broadcastExcept(NetMessage.drawingClear(owner), from);
                    }
                }
                case "handout_sync" -> {
                    if (!from.isGm() || msg.handout == null || msg.handout.getId() == null) break;
                    if (msg.handout.isRevealed()) {
                        sharedHandouts.put(msg.handout.getId(), msg.handout);
                        // so pra quem esta na lista (vazia = todos); quem saiu da lista perde a anotacao
                        NetMessage gone = NetMessage.handoutRemove(msg.handout.getId());
                        for (ClientHandler c : clients) {
                            if (c == from || c.getSession() == null) continue;
                            c.send(c.isGm() || msg.handout.isFor(c.getSession().playerName()) ? msg : gone);
                        }
                    } else if (sharedHandouts.remove(msg.handout.getId()) != null) {
                        broadcastExcept(NetMessage.handoutRemove(msg.handout.getId()), from);
                    }
                }
                case "group_note" -> {
                    com.vttcaseiro.model.Handout h = msg.handout;
                    if (h == null || h.getId() == null || h.getId().length() > 64) break;
                    if (removedGroupNoteIds.contains(h.getId())) {
                        // apagada enquanto alguem editava: nao volta; o programa de quem mandou tira tambem
                        from.send(NetMessage.groupNoteRemove(h.getId()));
                        from.send(NetMessage.chat("servidor", "Essa nota do diário foi apagada enquanto você editava."));
                        break;
                    }
                    com.vttcaseiro.model.Handout old = groupNotes.get(h.getId());
                    String name = from.getSession().playerName();
                    // so quem escreveu muda (o mestre pode mexer em qualquer uma, ex.: corrigir ou repassar a dele)
                    if (old != null && !from.isGm() && !name.equals(old.getAuthor())) break;
                    if (old == null && groupNotes.size() >= MAX_GROUP_NOTES) {
                        from.send(NetMessage.chat("servidor", "O diário do grupo está cheio."));
                        break;
                    }
                    h.setAuthor(old != null && from.isGm() && old.getAuthor() != null ? old.getAuthor()
                            : (from.isGm() && h.getAuthor() != null && !h.getAuthor().isBlank() ? h.getAuthor() : name));
                    h.setTitle(h.getTitle().length() > 120 ? h.getTitle().substring(0, 120) : h.getTitle());
                    h.setText(h.getText());
                    h.setImageAssetId(null);
                    h.setRecipients(java.util.List.of());
                    h.setRevealed(true);
                    groupNotes.put(h.getId(), h);
                    NetMessage out = NetMessage.groupNote(h);
                    for (ClientHandler c : clients) if (c.getSession() != null) c.send(out); // inclusive quem mandou (volta carimbada)
                }
                case "board_op" -> {
                    if (msg.boardOp == null) break;
                    if (board.apply(msg.boardOp, from.getSession().playerName())) {
                        String out = NetCodec.encode(NetMessage.boardOp(msg.boardOp)); // codifica uma vez so
                        for (ClientHandler c : clients) if (c.getSession() != null) c.sendEncoded(out); // inclusive quem mandou
                    }
                }
                case "board_state" -> {
                    // o mestre que hospeda devolve o quadro guardado na mesa dele
                    if (!from.isGm() || msg.board == null) break;
                    board = msg.board.sanitize();
                    String out = NetCodec.encode(NetMessage.boardState(board));
                    for (ClientHandler c : clients) if (c.getSession() != null && c != from) c.sendEncoded(out);
                }
                case "group_note_remove" -> {
                    com.vttcaseiro.model.Handout old = msg.text == null ? null : groupNotes.get(msg.text);
                    if (old == null || !(from.isGm() || from.getSession().playerName().equals(old.getAuthor()))) break;
                    groupNotes.remove(msg.text);
                    removedGroupNoteIds.add(msg.text);
                    if (removedGroupNoteIds.size() > MAX_REMOVED_NOTE_IDS) {
                        removedGroupNoteIds.remove(removedGroupNoteIds.iterator().next());
                    }
                    broadcastExcept(msg, from);
                }
                case "handout_remove" -> {
                    if (from.isGm() && msg.text != null && sharedHandouts.remove(msg.text) != null) {
                        broadcastExcept(msg, from);
                    }
                }
                case "gm_request" -> {
                    // Vai pra UM mestre so (o primeiro conectado): se fosse pra
                    // todos, dois mestres aplicariam o mesmo dano duas vezes.
                    Optional<ClientHandler> gm = clients.stream()
                            .filter(c -> c != from && c.getSession() != null && c.isGm()).findFirst();
                    if (msg.gmRequest == null) {
                        // nada
                    } else if ("reaction".equals(msg.gmRequest.getKind()) && !ownReaction(from, msg.gmRequest)) {
                        from.send(NetMessage.chat("servidor", "Você só muda a reação dos seus tokens."));
                    } else if (gm.isPresent()) {
                        gm.get().send(msg);
                    } else {
                        from.send(NetMessage.chat("servidor",
                                "Nenhum mestre conectado pra aplicar no token de outro jogador."));
                    }
                }
                case "fog_sync" -> {
                    if (msg.fog != null && from.isGm()) {
                        scene.setFog(msg.fog);
                        broadcastExcept(msg, from);
                    } else if (!from.isGm()) {
                        from.send(NetMessage.chat("servidor", "Só o mestre mexe na neblina."));
                    }
                }
                case "encounter_sync" -> {
                    if (msg.encounter != null && from.isGm()) {
                        scene.setEncounter(msg.encounter);
                        broadcastExcept(msg, from);
                    } else if (!from.isGm()) {
                        from.send(NetMessage.chat("servidor", "Só o mestre controla os turnos."));
                    }
                }
                case "chat" -> {
                    if (chatLocked && !from.isGm() && (msg.whisperTo == null || msg.whisperTo.isBlank())) {
                        from.send(NetMessage.chat("servidor", "O mestre silenciou o chat agora. Rolagens e sussurros (/w) continuam."));
                        break;
                    }
                    // imagem no chat: so um id de asset valido (nada de caminho de arquivo)
                    if (msg.assetId != null && !com.vttcaseiro.library.ImageAssetStore.isValidAssetId(msg.assetId)) {
                        msg.assetId = null;
                    }
                    msg.assetBase64 = null;
                    if (msg.text == null) msg.text = "";
                    msg.chatId = nextChatId();
                    if (msg.assetId == null || !Boolean.TRUE.equals(msg.sticker)) msg.sticker = null;
                    else msg.text = ""; // figurinha nao tem legenda
                    if (msg.assetId == null && imageShortcuts != null && msg.text.contains("::")) {
                        var hit = com.vttcaseiro.library.ImageShortcuts.match(msg.text, imageShortcuts.get());
                        if (hit.isPresent()) { // atalho do mestre (quem mandou nao tinha um com esse nome)
                            msg.assetId = hit.get().shortcut().assetId();
                            msg.text = hit.get().rest();
                        }
                    }
                    if (from.away && (!msg.text.isBlank() || msg.assetId != null)) setAway(from, false, null); // falou: voltou
                    // "falar como": mestre fala como qualquer PdM; jogador so como personagem dele, e todo mundo ve
                    // quem esta falando ("Lyra (Ana)"). Nome que nao e dele: sai com o nome da conta.
                    if (from.isSpectator()) {
                        msg.player = from.getSession().playerName() + " (espectador)";
                        msg.speakAs = null;
                    }
                    if (msg.speakAs != null && !msg.speakAs.isBlank()) {
                        String as = msg.speakAs.strip();
                        if (as.length() > 40) as = as.substring(0, 40);
                        if (from.isGm()) msg.player = as;
                        else if (ownsCharacterNamed(from, as)) msg.player = as + " (" + from.getSession().playerName() + ")";
                    }
                    msg.speakAs = null;
                    // [[1d20+5]] no texto: quem rola e o servidor (e ninguem forja o resultado).
                    String typed = msg.text;
                    msg.text = com.vttcaseiro.dice.InlineRolls.expand(msg.text);
                    if (msg.text.length() > MAX_CHAT_TEXT) msg.text = msg.text.substring(0, MAX_CHAT_TEXT);
                    boolean editable = typed.equals(msg.text) && msg.sticker == null;
                    resolveReply(msg, from);
                    msg.own = null;
                    if (msg.language != null && !msg.language.isBlank() && (msg.whisperTo == null || msg.whisperTo.isBlank())) {
                        // idioma do jogo: quem conhece le; os outros recebem embaralhado (o texto certo nem sai)
                        String lang = msg.language.strip();
                        if (lang.length() > 30) lang = lang.substring(0, 30);
                        String original = msg.text;
                        for (ClientHandler c : clients) {
                            if (c.getSession() == null) continue;
                            boolean reads = c == from || knowsLanguage(c, lang);
                            NetMessage copy = NetMessage.chat(msg.player, "[" + lang + "] "
                                    + (reads ? original : com.vttcaseiro.service.LanguageScramble.scramble(original, lang)));
                            copy.language = lang;
                            copy.chatId = msg.chatId;
                            copy.replyId = msg.replyId;
                            copy.replyAuthor = msg.replyAuthor;
                            copy.replyText = msg.replyText;
                            if (c == from) copy.own = Boolean.TRUE;
                            c.send(copy);
                        }
                        // idioma: quem responde ve so o idioma (o texto certo nao vaza pela resposta)
                        recentChats.put(msg.chatId, new ChatRecord(playerIdOf(from), msg.player, "[" + lang + "]", null, false));
                    } else if (msg.whisperTo == null || msg.whisperTo.isBlank()) {
                        deliverChat(msg, from, null);
                        recentChats.put(msg.chatId, new ChatRecord(playerIdOf(from), msg.player, msg.text, null, editable));
                    } else {
                        java.util.Set<ClientHandler> got = deliverWhisper(msg, from);
                        if (got != null) {
                            recentChats.put(msg.chatId, new ChatRecord(playerIdOf(from), msg.player, msg.text, got, editable));
                        }
                    }
                }
                case "character_sync" -> {
                    if (msg.character != null && msg.character.getId() != null) {
                        String sheetId = msg.character.getId();
                        String playerId = from.getSession().playerId();
                        String declared = msg.character.getOwnerPlayerId();
                        String known = characterOwners.get(sheetId);
                        // Dono = o que ja se sabe; senao o gravado na ficha; senao
                        // quem sincronizou primeiro. So o dono e o mestre alteram.
                        String owner = known != null ? known : (declared != null ? declared : playerId);
                        if (!owner.equals(playerId) && !from.isGm()) {
                            from.send(NetMessage.chat("servidor",
                                    "A ficha \"" + msg.character.getName() + "\" pertence a outro jogador."));
                            break;
                        }
                        if (deletedSheetIds.contains(sheetId)) {
                            if (!Boolean.TRUE.equals(msg.sheetRestored)) {
                                from.send(NetMessage.characterDeleted(sheetId, null)); // copia velha: avisa que ja foi apagada
                                break;
                            }
                            deletedSheetIds.remove(sheetId);
                            deletedSheets.remove(sheetId);
                        }
                        msg.sheetRestored = null;
                        // O mestre pode passar a ficha pra outro jogador (ownerPlayerId novo).
                        characterOwners.put(sheetId, from.isGm() && declared != null ? declared : owner);
                        sharedCharacters.put(sheetId, msg.character);
                        // Nao devolve pra quem mandou: a janela dele ja tem
                        // essa versao (e pode ter mais edicoes por cima).
                        String line = NetCodec.encode(msg);
                        String gone = NetCodec.encode(NetMessage.characterRemove(sheetId));
                        for (ClientHandler c : clients) {
                            if (c == from || c.getSession() == null) continue;
                            // escondida agora: quem nao pode ver apaga a copia que ja tinha (some da lista dele)
                            c.sendEncoded(canSeeCharacter(c, msg.character) ? line : gone);
                        }
                        resyncAll(); // dono novo da ficha = olhos novos na visao dinamica
                    }
                }
                case "character_remove" -> {
                    if (msg.text == null || msg.text.length() > 100) break;
                    String sheetId = msg.text;
                    CharacterSheet sheet = sharedCharacters.get(sheetId);
                    if (!from.isGm() && (sheet == null || !ownsSheet(from, sheet))) {
                        if (sheet != null) from.send(NetMessage.chat("servidor", "Só o dono da ficha ou o mestre pode apagar."));
                        break;
                    }
                    if (sheet == null && deletedSheetIds.contains(sheetId)) break;
                    sharedCharacters.remove(sheetId);
                    deletedSheetIds.add(sheetId);
                    if (sheet != null) deletedSheets.put(sheetId, sheet);
                    while (deletedSheetIds.size() > MAX_DELETED_SHEETS) {
                        String oldest = deletedSheetIds.iterator().next();
                        deletedSheetIds.remove(oldest);
                        deletedSheets.remove(oldest);
                    }
                    // todo mundo, junto: mestre, jogadores, navegador e quem apagou
                    String line = NetCodec.encode(NetMessage.characterDeleted(sheetId, from.getSession().playerName()));
                    for (ClientHandler c : clients) if (c.getSession() != null) c.sendEncoded(line);
                    if (sharedParty != null && sharedParty.getCharacterIds().remove(sheetId)) broadcast(NetMessage.partySync(sharedParty));
                }
                case "character_restore" -> {
                    CharacterSheet sheet = msg.text == null ? null : deletedSheets.get(msg.text);
                    if (sheet == null) {
                        from.send(NetMessage.chat("servidor", "Essa ficha não está mais guardada aqui. O mestre ou o dono ainda pode "
                                + "recuperar pelo programa (Fichas > Mais)."));
                        break;
                    }
                    if (!from.isGm() && !ownsSheet(from, sheet)) {
                        from.send(NetMessage.chat("servidor", "Só o dono da ficha ou o mestre pode recuperar."));
                        break;
                    }
                    deletedSheetIds.remove(msg.text);
                    deletedSheets.remove(msg.text);
                    sharedCharacters.put(msg.text, sheet);
                    String line = NetCodec.encode(NetMessage.characterSync(sheet));
                    for (ClientHandler c : clients) if (c.getSession() != null && canSeeCharacter(c, sheet)) c.sendEncoded(line);
                }
                case "mob_remove" -> {
                    // o mestre apagou o monstro: some daqui (quem entrar depois nao recebe) e dos jogadores
                    if (from.isGm() && msg.text != null && sharedMobs.remove(msg.text) != null) {
                        broadcastExcept(msg, from);
                    }
                }
                case "mob_sync" -> {
                    if (!from.isGm()) {
                        // monstro e do mestre: o programa dele grava o que chega no disco
                        from.send(NetMessage.chat("servidor", "Só o mestre mexe nos monstros."));
                        break;
                    }
                    if (msg.mob != null && msg.mob.getId() != null) {
                        sharedMobs.put(msg.mob.getId(), msg.mob);
                        String line = NetCodec.encode(msg);
                        String gone = NetCodec.encode(NetMessage.mobRemove(msg.mob.getId()));
                        for (ClientHandler c : clients) {
                            if (c.getSession() == null) continue;
                            c.sendEncoded(c.isGm() || !msg.mob.isHiddenFromPlayers() ? line : gone);
                        }
                    }
                }
                case "campaign_sync" -> {
                    if (!from.isGm()) {
                        from.send(NetMessage.chat("servidor", "Só o mestre mexe na campanha."));
                        break;
                    }
                    if (msg.campaign != null) {
                        sharedCampaign = msg.campaign.sanitize();
                        String full = NetCodec.encode(NetMessage.campaignSync(sharedCampaign));
                        String pub = NetCodec.encode(NetMessage.campaignSync(sharedCampaign.publicCopy()));
                        for (ClientHandler c : clients) {
                            if (c != from && c.getSession() != null) c.sendEncoded(c.isGm() ? full : pub);
                        }
                    }
                }
                case "party_sync" -> {
                    if (msg.party == null) break;
                    if (msg.partyBase != null && sharedParty != null) {
                        // dois mexendo no bau quase juntos: aplica so a diferenca de quem mandou em cima do de agora
                        msg.party.setSharedInventory(PartyChestMerge.merge(msg.partyBase,
                                msg.party.getSharedInventory(), sharedParty.getSharedInventory()));
                    }
                    msg.partyBase = null;
                    if (!from.isGm()) {
                        // jogador mexe no bau e nas moedas do grupo; quem esta no grupo (e o nome) so o mestre muda
                        com.vttcaseiro.party.Party merged = sharedParty != null
                                ? NetCodec.deepCopy(sharedParty, com.vttcaseiro.party.Party.class)
                                : new com.vttcaseiro.party.Party(msg.party.getName());
                        if (sharedParty == null) merged.getCharacterIds().clear();
                        merged.setSharedInventory(msg.party.getSharedInventory());
                        msg.party = merged;
                    }
                    msg.party.setChestRev((sharedParty == null ? 0 : sharedParty.getChestRev()) + 1);
                    sharedParty = msg.party;
                    broadcast(msg); // inclusive pra quem mandou: volta como ficou de verdade
                }
                case "image_data" -> {
                    // Guarda localmente (dedup automatico -- ver
                    // ImageAssetStore) e repassa pra todo mundo, pra quem
                    // ja esta conectado tambem receber a imagem nova.
                    long size = msg.assetBase64 == null ? 0 : msg.assetBase64.length() * 3L / 4;
                    if (!from.isGm() && from.uploadedImageBytes + size > MAX_PLAYER_IMAGE_BYTES) {
                        from.send(NetMessage.chat("servidor", "Limite de imagens enviadas nesta sessão atingido."));
                        break;
                    }
                    from.uploadedImageBytes += size;
                    // ja tinha: nao manda de novo pra todo mundo (quem nao tem pede a sua quando ela aparece)
                    boolean had = imageAssetStore != null && com.vttcaseiro.library.ImageAssetStore.isValidAssetId(msg.assetId)
                            && imageAssetStore.exists(msg.assetId);
                    if (had) break;
                    ImageAssetRelay.storeIncoming(imageAssetStore, msg);
                    broadcast(msg);
                }
                case "image_prefetch" -> {
                    // so o mestre avisa; vai pros outros, que pedem (com "image_request") so o que nao tem
                    if (!from.isGm() || msg.assetIds == null) break;
                    java.util.List<String> ids = msg.assetIds.stream()
                            .filter(com.vttcaseiro.library.ImageAssetStore::isValidAssetId).distinct().limit(PREFETCH_MAX).toList();
                    if (ids.isEmpty()) break;
                    NetMessage out = NetMessage.imagePrefetch(ids);
                    lastPrefetch = out;
                    String line = NetCodec.encode(out);
                    for (ClientHandler c : clients) if (c != from && c.getSession() != null) c.sendEncoded(line);
                }
                case "image_request" -> {
                    if (imageAssetStore != null && imageAssetStore.exists(msg.assetId)) {
                        from.sendImage(msg.assetId);
                    } else {
                        // O servidor nao tem essa imagem guardada ainda --
                        // repassa o pedido pra todo mundo, na esperanca de
                        // que quem criou o token/ficha originalmente ainda
                        // esteja conectado e responda com "image_data"
                        // (que ai sim o servidor guarda e distribui).
                        broadcast(msg);
                    }
                }
                case "scene_sync" -> {
                    // Recebido de um CLIENTE (nao mandado por este servidor
                    // pra alguem) so pode significar uma coisa: o mestre
                    // trocou de mapa/cena e esta avisando todo mundo. So o
                    // mestre pode fazer isso -- um jogador comum trocando a
                    // cena de todo mundo seria bagunca.
                    if (msg.scene == null || !from.isGm()) break;
                    if (Boolean.TRUE.equals(msg.sideView) && from.sideScene != null) {
                        // mestre mexeu na cena separada que esta olhando (grade, tamanho...): so quem esta nela recebe
                        msg.scene.setHiddenFromPlayers(false);
                        sideScenes.put(from.sideScene, msg.scene);
                        enter(from.sideScene);
                        for (ClientHandler c : clients) {
                            if (c == from || c.getSession() == null || !inScene(c)) continue;
                            NetMessage side = NetMessage.sceneSwitch(sceneFor(c));
                            side.keepView = msg.keepView;
                            c.send(side);
                        }
                        break;
                    }
                    SceneModel next = msg.scene;
                    boolean merged = false;
                    if (msg.sceneKey != null && sideScenes.containsKey(msg.sceneKey)) {
                        // abriu pro grupo a cena onde alguem ja estava sozinho: o grupo vai pra la (com o que mudou nela)
                        next = sideScenes.remove(msg.sceneKey);
                        merged = true;
                        for (ClientHandler c : clients) if (msg.sceneKey.equals(c.sideScene)) c.sideScene = null;
                    }
                    if (merged) next.setHiddenFromPlayers(msg.scene.isHiddenFromPlayers());
                    from.sideScene = null;
                    groupScene = next;
                    groupKey = msg.sceneKey;
                    enter(null);
                    for (ClientHandler c : clients) {
                        if (c.getSession() == null || c.sideScene != null) continue;
                        if (c == from && !merged && Boolean.TRUE.equals(msg.keepView)) continue;
                        NetMessage m = NetMessage.sceneSwitch(sceneFor(c));
                        m.keepView = merged ? null : msg.keepView;
                        if (c.isGm()) {
                            m.sceneKey = groupKey;
                            m.sideView = false;
                        }
                        c.send(m);
                    }
                    pruneSides();
                    if (merged) broadcastPresence();
                }
                case "hello" -> {
                    if (from.getSession() != null) {
                        break; // hello repetido na mesma conexao: ignora
                    }
                    int version = msg.protocolVersion == null ? 1 : msg.protocolVersion;
                    if (version < NetMessage.MIN_PROTOCOL_VERSION) {
                        from.send(NetMessage.chat("servidor", "Seu programa esta desatualizado (protocolo " + version
                                + ", a mesa usa " + NetMessage.PROTOCOL_VERSION + "). Atualize o VTT e conecte de novo."));
                        from.close();
                        break;
                    }
                    String ip = from.remoteAddress();
                    // Conexao local (a ponte do navegador, ou o proprio host) nao entra no
                    // limite por IP: a ponte faz o limite pelo IP REAL de cada navegador.
                    boolean local = isLocal(ip);
                    // limite por jogador (IP + id) e um teto maior por IP
                    String who = ip + "|" + (msg.playerId == null ? "" : msg.playerId);
                    if (!local && (loginGuard.isBlocked(who) || loginGuardIp.isBlocked(ip)
                            || (Boolean.TRUE.equals(msg.isGm) && (masterGuard.isBlocked(who) || masterGuardIp.isBlocked(ip))))) {
                        from.send(NetMessage.chat("servidor", "Muitas tentativas de senha erradas. Espere alguns "
                                + "minutos e tente de novo."));
                        from.close();
                        break;
                    }
                    if (!PasswordProof.matches(tablePassword, from.getChallenge(), msg.passwordProof)) {
                        if (!local) {
                            loginGuard.failed(who);
                            loginGuardIp.failed(ip);
                        }
                        from.wrongPassword = true;
                        from.send(NetMessage.chat("servidor", "Senha da mesa incorreta -- conexão encerrada."));
                        from.close();
                        break;
                    }
                    boolean claimsGm = Boolean.TRUE.equals(msg.isGm);
                    boolean gmAccepted = claimsGm && PasswordProof.matches(masterPassword, from.getChallenge(), msg.masterProof);
                    loginGuard.succeeded(who);
                    // contada a parte: entrar como jogador no meio nao zera os chutes da senha de mestre
                    if (gmAccepted) masterGuard.succeeded(who);
                    if (claimsGm && !gmAccepted) {
                        if (!local) {
                            masterGuard.failed(who);
                            masterGuardIp.failed(ip);
                        }
                        from.wrongPassword = true;
                        log.warn(msg.player + " tentou entrar como mestre com senha de mestre incorreta -- "
                                + "entrou como jogador comum.");
                    }
                    // o id e publico: so entra com ele quem tem a chave que entrou com ele da primeira vez
                    // Chave diferente: entra na hora, mas como outra pessoa (sem as fichas e os tokens de quem tem a chave)
                    String playerId = msg.playerId == null || msg.playerId.isBlank()
                            ? "novo-" + java.util.UUID.randomUUID() : msg.playerId;
                    boolean newIdentity = playerKeys.check(playerId, msg.playerSecret, msg.player, gmAccepted)
                            == PlayerKeys.Result.MISMATCH;
                    if (newIdentity) {
                        playerId = PlayerKeys.alternativeId(playerId, msg.playerSecret);
                        playerKeys.check(playerId, msg.playerSecret, msg.player, false);
                    }
                    // espectador: pediu pra so assistir (mestre que provou a senha continua mestre)
                    boolean spectator = !gmAccepted && Boolean.TRUE.equals(msg.spectator);
                    from.masterProved = gmAccepted;
                    String given = newIdentity ? null : roles.get(playerId);
                    boolean gmHere = gmAccepted || "mestre".equals(given);
                    if (!gmAccepted && given != null) spectator = "espectador".equals(given);
                    String asked = cleanName(msg.player);
                    String shown = freeName(asked, playerId);
                    PlayerSession session = new PlayerSession(playerId, shown, gmHere, spectator);
                    from.setSession(session);
                    from.send(NetMessage.welcome(session));
                    sendTableState(from, session);
                    // (as imagens nao vao aqui: cada programa pede so as que ainda nao tem, e o navegador baixa por /asset/)
                    broadcast(NetMessage.chat("servidor", session.playerName() + " entrou na mesa"
                            + (session.gm() ? " como mestre." : session.spectator() ? " pra assistir (espectador)." : ".")));
                    if (!shown.equals(asked)) {
                        from.send(NetMessage.chat("servidor", "Já tem alguém com o nome \"" + asked
                                + "\" na mesa: você entrou como \"" + shown + "\"."));
                    }
                    if (claimsGm && !gmAccepted) {
                        from.send(NetMessage.chat("servidor", "Senha de mestre errada: você entrou como jogador."));
                    }
                    if (newIdentity && !spectator) {
                        from.send(NetMessage.chat("servidor", "Você entrou com uma identificação nova neste computador. "
                                + "Se já tinha ficha ou token aqui, o mestre pode te dar o controle deles."));
                        for (ClientHandler c : clients) {
                            if (c.isGm()) c.send(NetMessage.chat("servidor", session.playerName() + " entrou de outro "
                                    + "computador, com uma identificação nova. Se for a mesma pessoa de antes: Rede > "
                                    + "\"Reconhecer jogador\" devolve as fichas e os tokens dela."));
                        }
                    }
                    broadcastPresence();
                }
                case "status_icons" -> {
                    if (!from.isGm()) break;
                    statusIcons = StatusIconSet.clean(msg.statusIcons);
                    broadcastExcept(statusIconsMessage(), from);
                }
                case "set_role" -> setRole(msg, from);
                case "chat_edit" -> editChat(msg, from);
                case "chat_delete" -> deleteChat(msg, from);
                case "chat_pin" -> pinChat(msg, from);
                case "chat_react" -> {
                    if (msg.chatId == null || !msg.chatId.matches("[a-z0-9]{1,20}-\\d{1,12}")
                            || !NetMessage.REACTIONS.contains(msg.text)) break;
                    NetMessage out = NetMessage.chatReact(msg.chatId, msg.text);
                    out.player = from.getSession().playerName();
                    broadcast(out);
                }
                case "kick" -> {
                    if (!from.isGm()) {
                        from.send(NetMessage.chat("servidor", "Só o mestre tira alguém da mesa."));
                        break;
                    }
                    boolean found = false;
                    for (ClientHandler c : clients) {
                        if (c == from || c.masterProved || c.getSession() == null || msg.playerId == null
                                || !msg.playerId.equals(c.getSession().playerId())) continue;
                        found = true;
                        String name = c.getSession().playerName();
                        c.send(NetMessage.kicked("O mestre tirou você da mesa."));
                        c.close();
                        removeClient(c); // sai da lista na hora, sem esperar a conexao dele fechar
                        broadcast(NetMessage.chat("servidor", name + " foi tirado da mesa pelo mestre."));
                    }
                    if (!found) from.send(NetMessage.chat("servidor", "Esse jogador não está conectado."));
                }
                case "split_scene" -> splitScene(msg, from);
                case "poll" -> {
                    if (msg.text == null || msg.pollOptions == null || msg.pollOptions.size() < 2 || polls.size() > 200) break;
                    PollState p = new PollState();
                    p.author = from.getSession().playerName();
                    p.question = msg.label == null ? "" : msg.label.length() > 200 ? msg.label.substring(0, 200) : msg.label;
                    p.options = new java.util.ArrayList<>();
                    for (String o : msg.pollOptions.subList(0, Math.min(10, msg.pollOptions.size()))) {
                        p.options.add(o == null ? "" : o.length() > 80 ? o.substring(0, 80) : o);
                    }
                    polls.put(msg.text, p);
                    broadcastPoll(msg.text, p);
                }
                case "poll_vote" -> {
                    PollState p = msg.text == null ? null : polls.get(msg.text);
                    if (p == null || msg.pollVote == null || msg.pollVote < 0 || msg.pollVote >= p.options.size()) break;
                    p.votes.put(from.getSession().playerId(), msg.pollVote); // um voto por pessoa (da pra trocar)
                    broadcastPoll(msg.text, p);
                }
                case "scene_list" -> {
                    if (!from.isGm()) break;
                    List<String> names = new java.util.ArrayList<>();
                    if (msg.sceneNames != null) {
                        for (String n : msg.sceneNames) if (n != null && !n.isBlank() && names.size() < 2000) names.add(n);
                    }
                    sharedSceneNames = List.copyOf(names);
                    NetMessage out = NetMessage.sceneList(sharedSceneNames);
                    for (ClientHandler c : clients) if (c != from && c.getSession() != null && !c.isGm()) c.send(out);
                }
                case "shops_sync" -> {
                    if (!from.isGm()) break;
                    List<com.vttcaseiro.model.Shop> open = new java.util.ArrayList<>();
                    if (msg.shops != null) for (com.vttcaseiro.model.Shop s : msg.shops) if (s != null && s.isOpen()) open.add(s);
                    sharedShops = open;
                    NetMessage out = NetMessage.shopsSync(open);
                    for (ClientHandler c : clients) if (c != from && c.getSession() != null) c.send(out);
                }
                case "shop_request" -> {
                    if (msg.shopRequest == null) break;
                    // so com a propria ficha (senao um jogador gastaria o ouro de outro)
                    if (!from.isGm() && (msg.shopRequest.sheetId == null || from.getSession().playerId() == null
                            || !from.getSession().playerId().equals(characterOwners.get(msg.shopRequest.sheetId)))) {
                        from.send(NetMessage.chat("servidor", "A loja só aceita pedido com a sua própria ficha."));
                        break;
                    }
                    msg.shopRequest.player = from.getSession().playerName();
                    boolean any = false;
                    for (ClientHandler c : clients) {
                        if (c.isGm() && c != from) {
                            c.send(msg);
                            any = true;
                        }
                    }
                    if (!any && !from.isGm()) from.send(NetMessage.chat("servidor", "Nenhum mestre conectado pra atender a loja."));
                }
                case "story" -> {
                    if (!from.isGm()) break;
                    story = msg.story == null ? null : msg.story.forPlayers(); // sem anotacoes, mesmo que venham
                    broadcast(NetMessage.story(story));
                }
                case "table_pause" -> {
                    // qualquer um pede; so o mestre volta. Vai uma mensagem nova, sem nada de quem pediu.
                    boolean on = Boolean.TRUE.equals(msg.locked);
                    if (on == paused || !on && !from.isGm()) break;
                    paused = on;
                    broadcast(NetMessage.tablePause(on));
                }
                case "limit" -> {
                    if (msg.limit == null) break;
                    // anonimo: uma mensagem nova so com o pedido (nada da conexao nem dos outros campos)
                    NetMessage.LimitRequest clean = new NetMessage.LimitRequest();
                    clean.remove = msg.limit.remove;
                    clean.kind = msg.limit.kind;
                    clean.text = msg.limit.text;
                    clean.key = msg.limit.key;
                    boolean any = false;
                    for (ClientHandler c : clients) {
                        if (c.getSession() != null && c.isGm()) {
                            c.send(NetMessage.limit(clean)); // so o que hospeda grava (ver Main)
                            any = true;
                        }
                    }
                    if (!any) from.send(NetMessage.chat("servidor", "Nenhum mestre conectado pra guardar os limites."));
                }
                case "session_answer" -> {
                    if (msg.sessionAnswer == null || from.isGm() || from.getSession().playerId() == null) break;
                    // quem responde e sempre quem esta conectado, nao o que veio escrito
                    msg.sessionAnswer.playerId = from.getSession().playerId();
                    msg.sessionAnswer.player = from.getSession().playerName();
                    boolean any = false;
                    for (ClientHandler c : clients) {
                        if (c.getSession() != null && c.isGm()) {
                            c.send(msg); // so o que hospeda grava (ver Main)
                            any = true;
                        }
                    }
                    if (!any) from.send(NetMessage.chat("servidor", "Nenhum mestre conectado pra guardar a resposta."));
                }
                case "gm_view" -> {
                    if (!from.isGm()) break;
                    String key = msg.sceneKey != null && sideScenes.containsKey(msg.sceneKey) ? msg.sceneKey : null;
                    from.sideScene = key;
                    enter(key);
                    NetMessage m = NetMessage.sceneSwitch(sceneFor(from));
                    m.sceneKey = key == null ? groupKey : key;
                    m.sideView = key != null;
                    from.send(m);
                    pruneSides();
                    broadcastPresence();
                }
                default -> log.warn("Tipo de mensagem desconhecido: " + msg.type);
            }
            } finally {
                enter(null);
            }
        }
    }

    /** A linha "image_data" desta imagem (null = nao deu pra ler). So e montada na hora de ir pra rede. */
    String imageLine(String assetId) {
        try {
            return NetCodec.encode(ImageAssetRelay.encode(imageAssetStore, assetId));
        } catch (IOException | RuntimeException ex) {
            log.warn("Não foi possível enviar a imagem " + assetId + ": " + ex.getMessage());
            return null;
        }
    }

    /** Atalhos de imagem do mestre: ::nome:: no chat de qualquer um (navegador tambem) vira a imagem. */
    private volatile java.util.function.Supplier<List<com.vttcaseiro.library.ImageShortcuts.Shortcut>> imageShortcuts;

    public void setImageShortcuts(java.util.function.Supplier<List<com.vttcaseiro.library.ImageShortcuts.Shortcut>> source) {
        this.imageShortcuts = source;
    }

    static final long RENAME_EVERY_MS = 3000;

    /** Troca o nome de quem esta conectado (o id continua: tokens e fichas seguem dele). */
    private void rename(ClientHandler from, String wanted) {
        PlayerSession old = from.getSession();
        if (old == null || wanted == null) return;
        String asked = cleanName(wanted);
        String shown = freeName(asked, old.playerId());
        if (shown.equals(old.playerName())) return;
        long now = System.currentTimeMillis();
        if (now - from.lastRenameAt < RENAME_EVERY_MS) {
            from.send(NetMessage.chat("servidor", "Espere um pouquinho pra trocar de nome de novo."));
            return;
        }
        from.lastRenameAt = now;
        PlayerSession renamed = new PlayerSession(old.playerId(), shown, old.gm(), old.spectator());
        from.setSession(renamed);
        NetMessage answer = new NetMessage();
        answer.type = "rename";
        answer.player = shown;
        from.send(answer);
        broadcast(NetMessage.chat("servidor", old.playerName() + " agora se chama " + shown + "."));
        if (!shown.equals(asked)) {
            from.send(NetMessage.chat("servidor", "Já tem alguém com o nome \"" + asked + "\" na mesa: ficou \"" + shown + "\"."));
        }
        broadcastPresence();
    }

    /** Marca quem saiu um pouco (ou voltou), avisa no chat e atualiza a lista de quem esta na mesa. */
    private void setAway(ClientHandler from, boolean on, String note) {
        if (from.getSession() == null) return;
        String n = on && note != null ? note.strip().replaceAll("\s+", " ") : "";
        if (n.length() > 120) n = n.substring(0, 120);
        if (from.away == on && java.util.Objects.equals(from.away ? from.awayNote : null, on ? n : null)) return;
        from.away = on;
        from.awayNote = on ? n : null;
        String who = from.getSession().playerName();
        broadcast(NetMessage.chat("servidor", on ? who + " está ausente" + (n.isEmpty() ? "." : ": " + n) : who + " voltou."));
        broadcastPresence();
    }

    private void broadcastPresence() {
        List<String> names = getConnectedSessions().stream()
                .map(PlayerSession::displayName)
                .collect(Collectors.toList());
        NetMessage presence = NetMessage.presence(names);
        presence.players = new java.util.ArrayList<>();
        NetMessage forGm = NetMessage.presence(names);
        forGm.players = new java.util.ArrayList<>();
        for (ClientHandler c : clients) {
            PlayerSession s = c.getSession();
            if (s == null) continue;
            NetMessage.PlayerInfo pub = NetMessage.PlayerInfo.of(s);
            pub.coGm = s.gm() && !c.masterProved;
            pub.away = c.away;
            pub.awayNote = c.away ? c.awayNote : null;
            pub.nameColor = c.nameColor;
            presence.players.add(pub);
            NetMessage.PlayerInfo info = NetMessage.PlayerInfo.of(s);
            info.coGm = pub.coGm;
            info.away = pub.away;
            info.awayNote = pub.awayNote;
            info.nameColor = pub.nameColor;
            info.sceneKey = c.sideScene;
            forGm.players.add(info);
        }
        String pub = NetCodec.encode(presence);
        String gm = NetCodec.encode(forGm);
        for (ClientHandler c : clients) if (c.getSession() != null) c.sendEncoded(c.isGm() ? gm : pub);
    }

    private Optional<TokenModel> findToken(String id) {
        if (id == null) return Optional.empty();
        return scene.getTokens().stream().filter(t -> id.equals(t.getId())).findFirst();
    }

    /** Token entrou em zonas da cena atual: cada mestre conectado fica sabendo (esteja olhando qual cena for). */
    private void zoneEvents(TokenModel token, double oldX, double oldY) {
        List<com.vttcaseiro.model.MapZone> hit = com.vttcaseiro.service.ZoneRules.entered(scene, token, oldX, oldY);
        if (hit.isEmpty()) return;
        String owner = null;
        for (ClientHandler c : clients) {
            if (c.getSession() != null && !c.isGm() && controls(c, token)) owner = c.getSession().playerName();
        }
        for (com.vttcaseiro.model.MapZone z : hit) {
            if (z.isOnce()) z.setTriggered(true);
            NetMessage ev = NetMessage.zoneEvent(z, token, ctxKey, owner);
            for (ClientHandler c : clients) if (c.isGm()) c.send(ev);
        }
    }

    /** Mestre leva um jogador pra outra cena (ou de volta pro grupo). */
    private void splitScene(NetMessage msg, ClientHandler from) {
        if (!from.isGm()) {
            from.send(NetMessage.chat("servidor", "Só o mestre separa o grupo."));
            return;
        }
        ClientHandler target = null;
        for (ClientHandler c : clients) {
            if (c.getSession() != null && !c.isGm() && java.util.Objects.equals(c.getSession().playerId(), msg.playerId)) target = c;
        }
        if (target == null) {
            from.send(NetMessage.chat("servidor", "Esse jogador não está conectado."));
            return;
        }
        String key = msg.sceneKey;
        if (key != null && key.equals(groupKey)) key = null; // "levar pra cena do grupo" = voltar pro grupo
        if (key != null && !sideScenes.containsKey(key)) {
            if (msg.scene == null) {
                from.send(NetMessage.chat("servidor", "Cena não encontrada."));
                return;
            }
            msg.scene.setHiddenFromPlayers(false);
            sideScenes.put(key, msg.scene);
        }
        TokenModel carried = msg.token;
        if (carried != null) {
            // portal: o token sai da cena onde estava...
            enter(target.sideScene);
            findToken(carried.getId()).ifPresent(t -> {
                scene.removeToken(t);
                NetMessage gone = NetMessage.removeToken(t.getId());
                for (ClientHandler c : clients) {
                    if (c.getSession() != null && inScene(c) && (c.isGm() || c.knownTokens.remove(t.getId()))) c.send(gone);
                }
            });
        }
        target.sideScene = key;
        enter(key);
        if (carried != null && findToken(carried.getId()).isEmpty()) {
            // ...e chega na de destino (quem ja estava la ve chegar)
            scene.addToken(carried);
            NetMessage arrived = NetMessage.addToken(carried);
            for (ClientHandler c : clients) {
                if (c == target || c.getSession() == null || !inScene(c)) continue;
                if (c.isGm()) c.send(arrived);
                else resync(c);
            }
        }
        target.send(NetMessage.sceneSwitch(sceneFor(target)));
        target.send(NetMessage.cameraUnlock());
        target.send(NetMessage.chat("servidor", key == null ? "Você voltou pra cena do grupo."
                : "O mestre levou você pra outra cena (o resto do grupo não vê o que acontece aqui)."));
        pruneSides();
        broadcastPresence();
    }

    /** "mestre"/"gm"/"dm" = todos os mestres conectados. */
    static boolean meansGm(String name) {
        String n = name.trim().toLowerCase(java.util.Locale.ROOT);
        return n.equals("mestre") || n.equals("gm") || n.equals("dm");
    }

    /** Sussurro: so quem mandou e o(s) destinatario(s) recebem. Ninguem com
     * esse nome = avisa so quem mandou (nada vaza pra mesa). */
    /** Entrega o sussurro; devolve quem recebeu (com quem mandou), ou null se ninguem. */
    private java.util.Set<ClientHandler> deliverWhisper(NetMessage msg, ClientHandler from) {
        String target = msg.whisperTo.trim();
        List<ClientHandler> targets = clients.stream()
                .filter(c -> c != from && c.getSession() != null)
                .filter(c -> meansGm(target) ? c.isGm() : c.getSession().playerName().equalsIgnoreCase(target))
                .collect(Collectors.toList());
        if (targets.isEmpty()) {
            from.send(NetMessage.chat("servidor", "Ninguém conectado chamado \"" + target
                    + "\" -- o sussurro não foi entregue."));
            return null;
        }
        java.util.Set<ClientHandler> audience = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        audience.add(from);
        audience.addAll(targets);
        deliverChat(msg, from, audience);
        return audience;
    }

    /** Pros mestres conectados + {@code also} (quem originou), sem repetir. */
    private void sendToGmsAnd(NetMessage msg, ClientHandler also) {
        for (ClientHandler c : clients) {
            if (c == also || c.isGm()) c.send(msg);
        }
    }

    /** Um jogador comum pode mexer no PV/condicoes do token da PROPRIA
     * ficha mesmo que o token tenha sido colocado no mapa pelo mestre. */
    private boolean ownsLinkedSheet(ClientHandler from, TokenModel token) {
        String sheetId = token.getCharacterSheetId();
        if (from.isSpectator()) return false;
        return sheetId != null && from.getSession() != null
                && from.getSession().playerId() != null
                && from.getSession().playerId().equals(characterOwners.get(sheetId));
    }

    /** Mensagem sobre um token: escondido = so mestres recebem. */
    private void broadcastToken(NetMessage msg, boolean hidden) {
        if (!hidden) {
            broadcast(msg);
            return;
        }
        String line = NetCodec.encode(msg);
        for (ClientHandler c : clients) {
            if (c.isGm() && inScene(c)) c.sendEncoded(line);
        }
    }

    /** A cena como ESSE cliente pode ver: jogador nao recebe token escondido. */
    /** A cena como ESTE cliente pode ver: sem tokens ocultos nem os que ele nao enxerga. */
    private SceneModel sceneFor(ClientHandler c) {
        java.util.Set<String> visible = visibleIds(c);
        c.knownTokens.clear();
        c.knownTokens.addAll(visible);
        if (curtain(c)) {
            // mestre preparando: o jogador so fica sabendo que tem uma cena escondida (nem o nome vai)
            SceneModel blank = new SceneModel();
            blank.setName("");
            blank.setHiddenFromPlayers(true);
            return blank;
        }
        boolean hiddenPins = scene.getPins().stream().anyMatch(com.vttcaseiro.model.MapPin::isHidden)
                || scene.getObjects().stream().anyMatch(com.vttcaseiro.model.MapObject::isHidden)
                || scene.getZones().stream().anyMatch(z -> !z.isVisibleToPlayers());
        boolean publicNames = scene.getTokens().stream().anyMatch(TokenModel::hasPublicName);
        if (c.isGm() || (visible.size() == scene.getTokens().size() && !hiddenPins && !publicNames)) return scene;
        SceneModel copy = NetCodec.deepCopy(scene, SceneModel.class);
        copy.getTokens().removeIf(t -> !visible.contains(t.getId()));
        copy.getTokens().forEach(GameServer::maskName);
        copy.getPins().removeIf(com.vttcaseiro.model.MapPin::isHidden); // pin secreto nem sai do servidor
        copy.getObjects().removeIf(com.vttcaseiro.model.MapObject::isHidden);
        copy.getZones().removeIf(z -> !z.isVisibleToPlayers()); // armadilha secreta nem sai do servidor
        return copy;
    }

    /** A reacao e de um token so, desta cena, que este jogador controla? */
    private boolean ownReaction(ClientHandler c, com.vttcaseiro.model.GmRequest request) {
        return request.getTokenIds().size() == 1 && scene.findToken(request.getTokenIds().get(0))
                .map(t -> !t.isHiddenFromPlayers() && controls(c, t)).orElse(false);
    }

    /** Andares dos tokens dele; quem nao tem token (ou so assiste) acompanha a maior parte do grupo. */
    private java.util.SortedSet<Integer> floorsOf(ClientHandler c) {
        java.util.Set<String> gmIds = new java.util.HashSet<>();
        for (ClientHandler o : clients) if (o.getSession() != null && o.isGm()) gmIds.add(o.getSession().playerId());
        return com.vttcaseiro.service.FloorRules.floorsOf(scene, t -> !c.isSpectator() && controls(c, t),
                t -> com.vttcaseiro.service.FloorRules.playerToken(t) && (t.getOwnerId() == null || !gmIds.contains(t.getOwnerId())));
    }

    private boolean controls(ClientHandler c, TokenModel t) {
        return c.ownsToken(t.getOwnerId()) || ownsLinkedSheet(c, t);
    }

    /**
     * Ids dos tokens que este cliente pode RECEBER agora: mestre ve tudo;
     * jogador nunca ve o oculto; com visao dinamica, so o que os tokens dele
     * enxergam (paredes, escuro, luz -- ver VisionCheck). Assim quem fucar
     * nos dados do programa nao acha o monstro atras da parede.
     */
    private java.util.Set<String> visibleIds(ClientHandler c) {
        java.util.Set<String> out = new java.util.HashSet<>();
        if (curtain(c)) return out; // cena escondida: nenhum token sai pro jogador
        for (TokenModel t : scene.getTokens()) {
            if (c.isGm() || !t.isHiddenFromPlayers()) out.add(t.getId());
        }
        // condicao Invisivel: os outros jogadores nem recebem o token (o dono e o mestre continuam vendo)
        if (!c.isGm()) out.removeIf(id -> scene.findToken(id)
                .map(t -> t.hasCondition(com.vttcaseiro.model.Condition.INVISIBLE) && !controls(c, t)).orElse(false));
        if (!c.isGm() && scene.hasFloors()) { // so os andares que ele acompanha
            java.util.SortedSet<Integer> floors = floorsOf(c);
            out.removeIf(id -> scene.findToken(id).map(t -> !floors.contains(scene.floorOf(t))).orElse(true));
        }
        if (c.isGm() || !scene.isVisionEnabled()) return out;
        java.util.Set<String> gmIds = new java.util.HashSet<>();
        if (c.isSpectator()) for (ClientHandler o : clients) if (o.isGm()) gmIds.add(o.getSession().playerId());
        List<TokenModel> mine = new java.util.ArrayList<>();
        for (TokenModel t : scene.getTokens()) {
            if (!out.contains(t.getId())) continue;
            // espectador: os olhos sao os tokens dos jogadores (com dono ou ligados a ficha de alguem)
            boolean eyes = c.isSpectator() ? (t.getOwnerId() != null && !t.isForEveryone() && !gmIds.contains(t.getOwnerId()))
                    || (t.getCharacterSheetId() != null && characterOwners.containsKey(t.getCharacterSheetId())) : controls(c, t);
            if (eyes) mine.add(t);
        }
        com.vttcaseiro.vision.VisionCheck eyes = com.vttcaseiro.vision.VisionCheck.of(scene, mine);
        out.removeIf(id -> scene.findToken(id).map(t -> !mine.contains(t) && !eyes.canSee(t)).orElse(true));
        return out;
    }

    /** Manda pro jogador so a diferenca: o que apareceu (add) e o que sumiu (remove). */
    private void resync(ClientHandler c) {
        if (c.getSession() == null || c.isGm()) return;
        java.util.Set<String> now = visibleIds(c);
        for (String id : new java.util.ArrayList<>(c.knownTokens)) {
            if (!now.contains(id)) c.send(NetMessage.removeToken(id));
        }
        for (String id : now) {
            if (!c.knownTokens.contains(id)) findToken(id).ifPresent(t -> c.send(NetMessage.addToken(forPlayers(t))));
        }
        c.knownTokens.clear();
        c.knownTokens.addAll(now);
    }

    /** Espera depois de senha errada vinda de conexao local (tunel do playit.gg, ponte do navegador). */
    static final long LOCAL_WRONG_PASSWORD_DELAY_MS = 1500;

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private void resyncAll() {
        for (ClientHandler c : clients) if (inScene(c)) resync(c);
    }

    /**
     * Um token mudou (moveu, entrou, mudou luz/dono/oculto): o mestre recebe a
     * mensagem; cada jogador recebe so se ja via e continua vendo (se passou a
     * ver, o resync manda o token inteiro; se deixou, manda remove).
     */
    private void routeTokenChange(NetMessage msg, String tokenId) {
        String encoded = NetCodec.encode(msg);
        String forPlayers = encoded;
        if (msg.token != null && msg.token.hasPublicName()) {
            // o jogador recebe o token com o nome falso (o verdadeiro nem sai do servidor)
            NetMessage copy = NetCodec.deepCopy(msg, NetMessage.class);
            maskName(copy.token);
            forPlayers = NetCodec.encode(copy);
        }
        for (ClientHandler c : clients) {
            if (c.getSession() == null || !inScene(c)) continue;
            if (c.isGm()) {
                c.sendEncoded(encoded);
                continue;
            }
            boolean before = c.knownTokens.contains(tokenId);
            resync(c);
            if (before && c.knownTokens.contains(tokenId)) c.sendEncoded(forPlayers);
        }
    }

    /** Token como o jogador ve: com o nome pros jogadores no lugar do verdadeiro. */
    static TokenModel forPlayers(TokenModel t) {
        if (t == null || !t.hasPublicName()) return t;
        TokenModel copy = NetCodec.deepCopy(t, TokenModel.class);
        maskName(copy);
        return copy;
    }

    private static void maskName(TokenModel t) {
        if (t == null || !t.hasPublicName()) return;
        t.setName(t.getPublicName());
        t.setPublicName(null);
    }

    private void broadcastExcept(NetMessage msg, ClientHandler except) {
        String line = NetCodec.encode(msg);
        boolean sceneMsg = SCENE_TYPES.contains(msg.type);
        for (ClientHandler client : clients) {
            if (client != except && client.getSession() != null && !(sceneMsg && (curtain(client) || !inScene(client)))) client.sendEncoded(line);
        }
    }

    /** Codifica UMA vez e enfileira pra todos (nao espera a rede de ninguem
     * -- ver ClientHandler). */
    private void broadcast(NetMessage msg) {
        String line = NetCodec.encode(msg);
        boolean sceneMsg = SCENE_TYPES.contains(msg.type);
        for (ClientHandler client : clients) {
            if (client.getSession() != null && !(sceneMsg && (curtain(client) || !inScene(client)))) client.sendEncoded(line);
        }
    }

    /** Mensagens que mostram o que tem na cena (nao vao pro jogador enquanto ela esta escondida). */
    private static final java.util.Set<String> SCENE_TYPES = java.util.Set.of("move_token", "add_token", "update_token",
            "remove_token", "objects_sync", "pins_sync", "walls_sync", "door_toggle", "drawing_add", "drawing_remove",
            "drawing_clear", "fog_sync", "encounter_sync", "map_ping", "map_fx", "map_cursor", "map_measure");

    /** Intervalo minimo entre duas posicoes do mouse de uma pessoa. */
    static final long CURSOR_EVERY_MS = 60;

    /** Este cliente esta atras da cortina (cena escondida e ele nao e o mestre)? */
    private boolean curtain(ClientHandler c) {
        return scene != null && scene.isHiddenFromPlayers() && !c.isGm();
    }

    static final int MAX_NAME = 60;

    /** Nome sem quebra de linha nem caractere invisivel, com tamanho maximo; "servidor" e so dos avisos da mesa. */
    static String cleanName(String name) {
        String n = name == null ? "" : name.replaceAll("[\\p{Cntrl}\\p{Cf}]", " ").replaceAll("\\s+", " ").strip();
        if (n.length() > MAX_NAME) n = n.substring(0, MAX_NAME).strip();
        if (n.isEmpty()) return "Jogador";
        return n.equalsIgnoreCase("servidor") ? "Jogador (" + n + ")" : n;
    }

    /** "Ana", ou "Ana (2)" se OUTRA pessoa na mesa ja usa esse nome (a propria, voltando de uma queda, mantem o dela). */
    private String freeName(String wanted, String playerId) {
        String name = wanted;
        for (int n = 2; nameInUse(name, playerId); n++) name = wanted + " (" + n + ")";
        return name;
    }

    private boolean nameInUse(String name, String playerId) {
        for (ClientHandler c : clients) {
            PlayerSession s = c.getSession();
            if (s != null && s.playerName().equalsIgnoreCase(name) && !playerId.equals(s.playerId())) return true;
        }
        return false;
    }

    /** O jogador tem uma ficha com esse nome? (pra falar como ela no chat) */
    private boolean ownsCharacterNamed(ClientHandler c, String name) {
        if (c.getSession() == null) return false;
        String me = c.getSession().playerId();
        for (CharacterSheet s : sharedCharacters.values()) {
            if (s.getName() == null || !s.getName().strip().equalsIgnoreCase(name)) continue;
            String owner = characterOwners.get(s.getId());
            if (owner == null) owner = s.getOwnerPlayerId();
            if (me.equals(owner)) return true;
        }
        return false;
    }

    private boolean ownsSheet(ClientHandler c, CharacterSheet sheet) {
        String owner = characterOwners.get(sheet.getId());
        if (owner == null) owner = sheet.getOwnerPlayerId();
        return owner != null && c.getSession() != null && owner.equals(c.getSession().playerId());
    }

    /** Ficha escondida: so o mestre e o dono recebem. */
    private boolean canSeeCharacter(ClientHandler c, CharacterSheet sheet) {
        if (c.isGm() || !sheet.isHiddenFromPlayers()) return true;
        return ownsSheet(c, sheet);
    }

    public void stop() {
        running = false;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (IOException ignored) {
        }
        for (ClientHandler client : clients) {
            client.abort();
        }
        clients.clear();
    }

    public static void main(String[] args) throws Exception {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 55055;
        GameServer server = new GameServer(port, new SceneModel());
        server.start();
        System.out.println("Servidor rodando na porta " + server.getPort() + ". Ctrl+C para parar.");
        Thread.currentThread().join();
    }
}
