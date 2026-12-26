package com.vttcaseiro.app;

import com.vttcaseiro.character.CharacterSheet;
import com.vttcaseiro.character.CharacterTrait;
import com.vttcaseiro.dice.DiceException;
import com.vttcaseiro.dice.DiceRoller;
import com.vttcaseiro.dice.RollResult;
import com.vttcaseiro.inventory.InventoryItem;
import com.vttcaseiro.mob.MobSheet;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.net.ImageCodec;
import com.vttcaseiro.party.Party;
import com.vttcaseiro.repository.MesaRepository;
import com.vttcaseiro.service.CharacterService;
import com.vttcaseiro.service.ChatCommands;
import com.vttcaseiro.service.EncounterService;
import com.vttcaseiro.service.TableService;
import com.vttcaseiro.compendium.Compendium;
import com.vttcaseiro.compendium.CompendiumEntry;
import com.vttcaseiro.compendium.CompendiumEntryType;
import com.vttcaseiro.compendium.CompendiumReference;
import com.vttcaseiro.service.ClassImportService;
import com.vttcaseiro.service.CompendiumImportService;
import com.vttcaseiro.service.CompendiumService;
import com.vttcaseiro.service.ImageAssetService;
import com.vttcaseiro.service.MesaService;
import com.vttcaseiro.service.MobImportService;
import com.vttcaseiro.service.MobService;
import com.vttcaseiro.service.NetworkService;
import com.vttcaseiro.service.PartyService;
import com.vttcaseiro.service.SceneService;
import com.vttcaseiro.view.CharacterSheetView;
import com.vttcaseiro.view.ImageGalleryView;
import com.vttcaseiro.view.MobSheetView;
import com.vttcaseiro.view.ChatListCell;
import com.vttcaseiro.view.MapView;
import com.vttcaseiro.view.MesaSelectorView;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.Tooltip;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Janela principal. Depois da reestruturacao de backend: Main NAO mexe
 * mais direto em SceneModel, GameClient/GameServer ou LibraryStorage --
 * isso tudo mora em com.vttcaseiro.service (MesaService, SceneService,
 * CharacterService, NetworkService). Main so monta a tela e liga os
 * eventos da UI aos metodos dos servicos, e os servicos avisam a tela
 * quando algo muda (SceneService.SceneChangeListener) em vez da tela
 * ficar lembrando de atualizar tudo manualmente depois de cada acao --
 * esse era o maior "raso" que a revisao anterior apontou: tudo (UI, rede,
 * arquivo, regra de negocio) misturado numa classe so.
 * <p>
 * IMPORTANTE: este arquivo (e os outros 8 que usam javafx.*) agora
 * COMPILA de verdade com o javac real, contra uma biblioteca de stubs
 * do JavaFX escrita a mao (nao e o JavaFX de verdade -- ver HANDOFF.md,
 * secao "Verificacao dos arquivos com JavaFX"). Isso pega erro de tipo,
 * metodo inexistente, parametro errado etc., mas NAO prova que a tela
 * renderiza certo, que o layout fica bonito, ou que um clique realmente
 * dispara o que deveria -- isso continua sem rodar neste ambiente (sem
 * JavaFX real, sem tela). A parte de rede (sockets, heartbeat, validacao
 * de dono/mestre) foi testada via simulacao equivalente em Java puro --
 * ver HANDOFF.md pra saber exatamente o que rodou e o que so foi revisado.
 */
public class Main extends Application {
    final UpdateUi updateUi = new UpdateUi(this);
    final SheetTemplates templatesUi = new SheetTemplates(this);
    final JournalAndNotes journalUi = new JournalAndNotes(this);
    final InvestigationBoardUi boardUi = new InvestigationBoardUi(this);
    final GmReminders reminders = new GmReminders(this);
    final ListFolders characterFolders = new ListFolders(this, "pastas-fichas.json", this::refreshCharacterList);
    final ListFolders mobFolders = new ListFolders(this, "pastas-monstros.json", this::refreshMobList);
    final AzgaarWorlds azgaarUi = new AzgaarWorlds(this);
    final SoundTools soundUi = new SoundTools(this);
    final QuickNpc quickNpc = new QuickNpc(this);
    final SheetFiles sheetFiles = new SheetFiles(this);
    final PartyActions partyUi = new PartyActions(this);
    final InitiativePanel initiative = new InitiativePanel(this);
    final NetworkActions network = new NetworkActions(this);
    final GmTools gmTools = new GmTools(this);

    Stage stage;
    MesaRepository mesaRepository;
    /** Roda quando a proxima conexao der certo (NetworkActions); usado pra guardar a mesa online na lista. */
    Runnable afterConnect;
    MesaService mesaService;
    CharacterService characterService;
    MobService mobService;
    /** Opcao: monstro novo no mapa com os PV rolados pelos dados de vida. */
    static final String MOB_ROLLED_HP = "monstros.pvRolado";
    private MobImportService mobImportService;
    PartyService partyService;
    ImageAssetService imageAssetService;
    private CompendiumService compendiumService;
    private CompendiumImportService compendiumImportService;
    SceneService sceneService;
    private ClassImportService classImportService;
    /** Regras da mesa (token, ficha ligada, combate) -- ver TableService. */
    TableService table;
    /** Desfazer (Ctrl+Z) das acoes no mapa feitas nesta maquina. */
    private final com.vttcaseiro.service.UndoService undo = new com.vttcaseiro.service.UndoService();
    /** true enquanto um desfazer esta sendo aplicado (nao grava ele mesmo). */
    private boolean undoing;
    final NetworkService networkService = new NetworkService();

    MapView mapView;
    private BorderPane root;
    final ObservableList<LogEntry> logEntries = FXCollections.observableArrayList();
    private ListView<LogEntry> chatListView;
    private javafx.collections.transformation.FilteredList<LogEntry> chatFiltered;
    private ComboBox<String> chatFilterBox;
    private ChatFilter chatFilter = ChatFilter.ALL;
    /** Imagens do chat ja abertas (id do asset -> imagem). */
    /** Imagens do chat ja abertas: so as 8 ultimas (cada uma pode ter ate 2048x2048, uns 16 MB). */
    private final java.util.Map<String, javafx.scene.image.Image> chatImages = new java.util.LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(java.util.Map.Entry<String, javafx.scene.image.Image> eldest) {
            return size() > 8;
        }
    };
    private Label netStatusLabel;
    private TextField gridSizeField;
    private ComboBox<String> gridTypeCombo;
    private TextField feetPerCellField;
    /** Atualiza os campos de tamanho do mapa (cena trocada, grade mudou). */
    private Runnable mapSizeRefresh = () -> { };
    private ListView<String> characterListView;
    ListView<String> mobListView;
    ListView<String> partyMemberListView;
    ListView<InventoryItem> partyInventoryListView;
    ListView<TokenModel> initiativeListView;
    /** Quem esta no turno agora (null = nenhuma rodada em andamento). E o
     * TokenModel em si, NAO um indice -- um indice ficaria invalido toda
     * vez que a lista reordena (ex.: editar a iniciativa de QUALQUER
     * token chama refreshInitiativeList, que reordena tudo; um indice
     * fixo passaria a apontar pro token errado depois disso). */
    Label roundLabel;
    /** Ferramenta de neblina ativa: null, true (revelar) ou false (cobrir). */
    private Boolean fogToolMode;
    /** Mestre: confirmar cada pedido de dano/cura/salvaguarda/efeito dos jogadores. */
    private boolean approveRequests;

    /** "Ana: 12 de dano de fogo em Goblin, Orc (Raio de Fogo)". */
    private String describeRequest(com.vttcaseiro.model.GmRequest r, String player) {
        List<String> names = new java.util.ArrayList<>();
        for (String id : r.getTokenIds()) sceneService.getScene().findToken(id).ifPresent(t -> names.add(t.getName()));
        String what = switch (String.valueOf(r.getKind())) {
            case "damage" -> r.getAmount() + " de dano" + (r.getDamageType() == null ? ""
                    : " de " + com.vttcaseiro.character.DamageTypes.namePt(r.getDamageType()));
            case "heal" -> "curar " + r.getAmount();
            case "save" -> "salvaguarda CD " + r.getDc() + " (" + r.getAmount() + " de dano)";
            case "effect" -> "efeito " + r.getLabel() + " por " + r.getAmount() + " rodada(s)";
            default -> r.getKind();
        };
        return player + ": " + what + " em " + String.join(", ", names)
                + (r.getLabel() != null && !"effect".equals(r.getKind()) ? " (" + r.getLabel() + ")" : "");
    }
    com.vttcaseiro.library.MacroStore macroStore;
    com.vttcaseiro.library.HandoutStore handoutStore;
    /** Lixeira da mesa (cenas e anotacoes apagadas). */
    com.vttcaseiro.library.TableTrash trash;
    /** Notas do mestre nos tokens (so neste computador). */
    com.vttcaseiro.library.TokenNotes tokenNotes;
    com.vttcaseiro.library.HpHistory hpHistory;
    com.vttcaseiro.library.SceneNotes sceneNotes;
    com.vttcaseiro.library.SceneMusic sceneMusic;
    /** Recarrega a caixa de notas da cena (mesa nova ou cena nova). */
    private Runnable sceneNotesReload;
    com.vttcaseiro.library.JsonListStore<com.vttcaseiro.model.RandomTable> tableStore;
    com.vttcaseiro.library.JsonListStore<com.vttcaseiro.model.CardDeck> deckStore;
    private com.vttcaseiro.library.JsonListStore<String> sceneQueueStore;
    com.vttcaseiro.library.AudioAssetStore audioStore;
    com.vttcaseiro.library.JsonListStore<com.vttcaseiro.model.SoundEntry> soundIndex;
    /** Anotacoes so minhas (ficam nesta maquina) e as do grupo (o mestre guarda pra mandar de novo na proxima sessao). */
    com.vttcaseiro.library.JsonListStore<com.vttcaseiro.model.Handout> myNotesStore;
    com.vttcaseiro.library.JsonListStore<com.vttcaseiro.model.Handout> groupNotesStore;
    final java.util.Map<String, com.vttcaseiro.model.Handout> groupNotes = new java.util.LinkedHashMap<>();
    final ObservableList<com.vttcaseiro.model.Handout> playerNoteItems = FXCollections.observableArrayList();
    ListView<com.vttcaseiro.model.Handout> playerNotesList;
    VBox playerNoteViewer;
    final SoundPlayer soundPlayer = new SoundPlayer();
    private com.vttcaseiro.view.DiceAnimator diceAnimator;
    /** Nome do arquivo da cena aberta (pra "próxima cena" da fila). */
    String currentMapName;
    /** Area do mapa atual (o cartao do pin e o "Voltar" ficam por cima dela). */
    private StackPane mapStack;
    /** Rolagem de ataque -> como rolar o dano dela (botao "Rolar dano" no cartao do chat). */
    private interface DamageRoller {
        void roll(String label, String expression, boolean hidden);
    }

    private record FollowUp(String damageLabel, String expression, DamageRoller roller) {
    }

    private final java.util.Map<String, FollowUp> followUps = java.util.Collections.synchronizedMap(
            new java.util.LinkedHashMap<>(16, 0.75f, true) {
                @Override protected boolean removeEldestEntry(java.util.Map.Entry<String, FollowUp> e) {
                    return size() > 200;
                }
            });

    private void registerFollowUp(String rollLabel, String damageLabel, String expression, DamageRoller roller) {
        if (rollLabel == null || expression == null || expression.isBlank()) return;
        followUps.put(rollLabel, new FollowUp(damageLabel, expression, roller));
    }

    /** O ataque registrado desta rolagem do chat, se for minha. */
    private FollowUp followUpOf(LogEntry e) {
        if (e == null || e.type() != LogEntry.Type.ROLL || e.text() == null) return null;
        if (e.author() != null && !e.author().equals(networkService.getPlayerName())) return null;
        synchronized (followUps) {
            for (var entry : followUps.entrySet()) {
                if (e.text().startsWith(entry.getKey() + ":")) return entry.getValue();
            }
        }
        return null;
    }

    /** Modo "editar objetos" ligado (sobrevive a troca de cena). */
    private boolean objectEditMode;
    private javafx.scene.Node pinCard;
    /** Cenas por onde o mestre passou clicando em pins (pro botao "Voltar"). */
    private final java.util.Deque<String> sceneTrail = new java.util.ArrayDeque<>();
    Label currentSceneLabel;
    /** Ferramentas do mapa na ordem dos atalhos 1..9; e o "desliga tudo" (Esc/0). */
    private List<ToggleButton> toolHotkeys = List.of();
    private Runnable toolsOff = () -> { };
    /** Mestre: o diario inteiro (arquivo). Jogador: so o que o mestre revelou. */
    final ObservableList<com.vttcaseiro.model.Handout> journalItems = FXCollections.observableArrayList();
    final java.util.Map<String, com.vttcaseiro.model.Handout> receivedHandouts = new java.util.LinkedHashMap<>();
    ListView<com.vttcaseiro.model.Handout> journalList;
    VBox journalViewer;
    List<javafx.scene.Node> gmOnlyJournalControls = List.of();
    javafx.scene.layout.FlowPane macroRow;
    /** Lista de cenas em arvore (pastas do mestre). */
    private javafx.scene.control.TreeView<SceneEntry> mapListView;
    /** Uma linha da arvore: pasta (path = caminho dela) ou cena (path = pasta onde esta). */
    record SceneEntry(String name, String path, boolean folder) {
        @Override public String toString() { return name; }
    }
    com.vttcaseiro.library.SceneFolders sceneFolders;
    /** "Mostrar rapidinho": a cena pra onde o botao Voltar leva. */
    String sceneToReturnTo;
    private Button returnSceneButton;
    private Label classCountLabel;
    private Label compendiumCountLabel;
    Label mobCountLabel;
    private ListView<CompendiumEntry> compendiumSearchListView;
    private TextField compendiumSearchText;
    private ComboBox<String> compendiumTypeFilter;
    private ComboBox<String> compendiumLevelFilter;
    private ComboBox<String> compendiumSchoolFilter;
    private ComboBox<String> compendiumClassFilter;
    CharacterSheet lastOpenedCharacter;
    /** Salvamento automatico da cena: 2 s depois da ultima mudanca. */
    private final javafx.animation.PauseTransition sceneAutosave =
            new javafx.animation.PauseTransition(javafx.util.Duration.seconds(2));
    /** A cena que tem mudanca pendente (guardada aqui pra, ao trocar de cena,
     * gravar a ANTIGA antes -- nao a nova). */
    private SceneModel pendingSceneSave;
    /** Backup automatico da mesa (zip em backups/) a cada tanto tempo, numa thread so dele. */
    javafx.animation.Timeline autoBackupTimer;
    final java.util.concurrent.ExecutorService backupExecutor = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "backup-automatico");
        t.setDaemon(true);
        return t;
    });
    Label backupStatus;
    static final int[] BACKUP_MINUTES = {0, 5, 10, 15, 30, 60};
    private Label sceneSaveStatus;
    /** Layout: barra lateral de navegacao | painel aberto | mapa | chat. */
    private final StackPane mapHolder = new StackPane();
    private SplitPane mainSplit;
    private VBox sidePanel;
    private Label sidePanelTitle;
    private final StackPane sidePanelBody = new StackPane();
    private final java.util.Map<String, javafx.scene.Node> panelContents = new java.util.LinkedHashMap<>();
    private final java.util.Map<String, ToggleButton> railButtons = new java.util.LinkedHashMap<>();
    private String openPanelName;
    private double sidePanelDivider = 0.72;
    private VBox chatColumn;
    /** Janelas de ficha abertas agora, por id da ficha -- abrir de novo so
     * traz a janela pra frente, e mudancas de fora (dano no token, ficha
     * vinda da rede) atualizam a janela certa. */
    final java.util.Map<String, CharacterSheetView> openSheetViews = new java.util.HashMap<>();

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        // erro que ninguem tratou: ja foi gravado no registro (ErrorLog); aqui so avisa, no maximo 1 vez a cada 20 s
        long[] lastAlert = {0};
        ErrorLog.setOnUnexpected(error -> Platform.runLater(() -> {
            long now = System.currentTimeMillis();
            if (now - lastAlert[0] < 20_000) return;
            lastAlert[0] = now;
            Alert a = new Alert(Alert.AlertType.ERROR);
            if (stage.isShowing()) a.initOwner(stage);
            a.setTitle("Algo deu errado");
            a.setHeaderText("Aconteceu um erro inesperado. A mesa continua aberta.");
            a.setContentText(String.valueOf(error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage())
                    + "\n\nOs detalhes ficaram anotados no registro. Se repetir, mande o arquivo \"erro-...\" mais novo "
                    + "pra quem cuida do programa.");
            javafx.scene.control.ButtonType copy = new javafx.scene.control.ButtonType("Copiar relatório");
            javafx.scene.control.ButtonType open = new javafx.scene.control.ButtonType("Abrir pasta de registros");
            a.getButtonTypes().setAll(copy, open, javafx.scene.control.ButtonType.CLOSE);
            a.showAndWait().ifPresent(b -> {
                if (b == copy) copyErrorReport();
                else if (b == open) openLogsFolder();
            });
        }));
        Theme.install(); // caixas de dialogo e menus no tema escuro tambem
        I18n.install(); // ingles/espanhol: troca os textos de toda janela que abrir (portugues = nao faz nada)
        NewWindow.Start direct = NewWindow.parse(getParameters() == null ? null : getParameters().getRaw());
        if (direct != null) {
            openDirect(direct);
            return;
        }
        MesaSelectorView selector = new MesaSelectorView(stage, this::onMesaChosen, this::onJoinOnline);
        selector.setOnNewWindow(this::openInNewWindow);
        NewWindow.markSelectorOpen();
        selector.show();
    }

    /**
     * "Sair da mesa": grava tudo e fecha so esta mesa (como fechar a janela). Se nao tiver uma tela de escolher mesa
     * aberta em outra janela, abre uma, entao o programa nao some.
     */
    private void leaveMesa() {
        javafx.stage.WindowEvent ev = new javafx.stage.WindowEvent(stage, javafx.stage.WindowEvent.WINDOW_CLOSE_REQUEST);
        javafx.event.Event.fireEvent(stage, ev);
        if (ev.isConsumed()) return; // desistiu (alguma pergunta antes de fechar)
        if (!NewWindow.selectorOpen()) {
            try {
                NewWindow.openSelector();
            } catch (IOException | RuntimeException ex) {
                ErrorLog.problem("abrir a tela inicial ao sair da mesa", ex);
            }
        }
        stage.close();
        Platform.exit();
    }

    /** Quantas outras pessoas estao conectadas na mesa que este computador hospeda (0 se nao hospeda). */
    int othersOnMyServer() {
        if (!networkService.isHosting()) return 0;
        String me = networkService.getPlayerId();
        int n = 0;
        for (com.vttcaseiro.net.NetMessage.PlayerInfo p : networkService.getPlayers()) {
            if (p != null && (me == null || !me.equals(p.playerId))) n++;
        }
        return n;
    }

    /** Fechar hospedando derruba a mesa de todos: pergunta antes. true = pode fechar. */
    boolean confirmCloseWhileHosting() {
        int others = othersOnMyServer();
        if (others <= 0) return true;
        Alert ask = new Alert(Alert.AlertType.CONFIRMATION, (others == 1 ? "Tem 1 pessoa conectada" : "Tem " + others
                + " pessoas conectadas") + " na mesa que este computador está hospedando. Fechar agora desconecta "
                + "todo mundo.\n\nFechar mesmo assim?");
        ask.setHeaderText("Você está hospedando a mesa");
        ask.initOwner(stage);
        javafx.scene.control.ButtonType close = new javafx.scene.control.ButtonType("Fechar e desconectar todos", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        javafx.scene.control.ButtonType stay = new javafx.scene.control.ButtonType("Continuar na mesa", javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE);
        ask.getButtonTypes().setAll(close, stay);
        return ask.showAndWait().filter(b -> b == close).isPresent();
    }

    /** "Abrir em nova janela": a mesa abre num Customizr novo e esta tela continua aqui. */
    void openInNewWindow(java.nio.file.Path folder, MesaSelectorView.JoinRequest req) {
        try {
            NewWindow.open(folder, req);
        } catch (IOException | RuntimeException ex) {
            showError("Não deu pra abrir outra janela do Customizr: " + ex.getMessage());
        }
    }

    /** Janela aberta por outra (NewWindow): vai direto pra mesa pedida, sem a tela de escolher. */
    private void openDirect(NewWindow.Start direct) {
        MesaSelectorView.JoinRequest req = direct.join() ? NewWindow.readJoin(System.in) : null;
        boolean opened = false;
        try {
            MesaRepository mesa = new com.vttcaseiro.library.LibraryStorage(direct.mesa());
            opened = req != null ? onJoinOnline(mesa, req) : onMesaChosen(mesa);
        } catch (IOException | RuntimeException ex) {
            showError("Não deu pra abrir a mesa " + direct.mesa() + ": " + ex.getMessage());
        }
        if (!opened) Platform.exit(); // ja avisou (mesa aberta em outra janela, pasta com problema)
    }

    /** Entrar na mesa de outra pessoa direto da tela inicial: abre a pasta local dessa mesa e conecta. */
    private boolean onJoinOnline(MesaRepository mesa, MesaSelectorView.JoinRequest req) {
        if (!openMesa(mesa)) return false;
        // da proxima vez e so clicar nela na tela inicial; so guarda se conectar (endereco/senha errada nao vira cartao)
        java.nio.file.Path root = mesa.getRoot();
        afterConnect = () -> com.vttcaseiro.view.SavedJoins.save(root, req);
        networkService.connectThroughRelay(req.relayCode());
        networkService.setJoinAsSpectator(req.spectator());
        network.onConnect(req.playerName(), req.host(), req.port(), req.tablePassword(), req.asGm(), req.masterPassword(), req.tls());
        return true;
    }

    /** A mesa deste mestre esta no servidor online e esta pasta e o espelho dela (grava aqui o que vem de la). */
    boolean cloudOwn;
    private Label cloudInfo;
    private Button cloudCopyInvite;

    /** Mesa que acabou de nascer no servidor (vazia): vai pra la a cena que estava aberta aqui e as fichas da mesa. */
    void fillNewCloudMesa(String sceneName) {
        if (!networkService.isConnected() || !networkService.isGm()) return;
        if (sceneName != null && mesaService.listMaps().contains(sceneName)) openMapFromMesa(sceneName, false);
        shareDeletedSheets();
        String me = networkService.getPlayerId();
        List<String> party = partyService.getParty().getCharacterIds();
        for (CharacterSheet s : characterService.all()) {
            boolean fromPlayer = s.getOwnerPlayerId() != null && !s.getOwnerPlayerId().equals(me);
            if (fromPlayer || party.contains(s.getId())) networkService.sendCharacterSync(s);
        }
        networkService.sendPartySync(partyService.getParty());
    }

    /** O mestre abriu a mesa dele: ela vai pro servidor online e ele entra nela (online direto, sem configurar nada). */
    private boolean onMesaChosen(MesaRepository mesa) {
        if (!openMesa(mesa)) return false;
        Platform.runLater(this::openForPlayersAlone);
        return true;
    }

    /**
     * Abrir a mesa ja deixa ela online pela ponte do programa (sem chave, sem configurar nada). Desliga em Rede >
     * "Senhas, criptografia e ponte" > "Entrar na ponte sozinho ao abrir a mesa". Nao vale pra copia de mesa de outro
     * mestre (.online) nem nos testes automaticos.
     */
    private void openForPlayersAlone() {
        if (Boolean.getBoolean("vtt.semAbrirSozinho") || hostTableButton == null || mesaRepository == null) return;
        if (inOnlineFolder() || networkService.isConnected() || networkService.getHostPort() > 0) return;
        if (!RelaySettings.automatic() || RelaySettings.forCloud().isEmpty() || cloudInfo == null) return;
        network.openOwnInCloud(RelaySettings.forCloud().get(), cloudInfo, cloudCopyInvite);
    }

    /** Abre a mesa nesta janela; false se ela ja esta aberta em outra (nao abre: as duas gravariam uma por cima da outra). */
    private boolean openMesa(MesaRepository mesa) {
        java.nio.file.Path lockFolder = mesa.getRoot();
        if (!MesaLock.acquire(lockFolder)) {
            Alert a = new Alert(Alert.AlertType.WARNING, "A mesa \"" + lockFolder.getFileName() + "\" já está aberta em outra "
                    + "janela do Customizr. Use aquela janela (ou feche ela antes).");
            if (stage.isShowing()) a.initOwner(stage);
            a.setHeaderText(null);
            a.setTitle("Mesa já aberta");
            a.showAndWait();
            return false;
        }
        stage.addEventHandler(javafx.stage.WindowEvent.WINDOW_HIDDEN, e -> MesaLock.release(lockFolder));
        Theme.install();
        if (Updater.insideProgram(mesa.getRoot())) Platform.runLater(() -> showError("ATENÇÃO: esta mesa está dentro da pasta "
                + "do Customizr (" + mesa.getRoot() + "). Atualizar ou desinstalar o programa APAGA essa pasta inteira, com a mesa "
                + "junto.\n\nFeche o Customizr, copie a pasta da mesa pra outro lugar (Documentos, por exemplo) e abra a cópia. "
                + "Só depois de conferir que está tudo certo, tire a antiga daqui."));
        this.mesaRepository = mesa;
        // quem e quem nesta mesa (chave de cada jogador): fica na pasta da mesa
        networkService.setPlayerKeysFile(mesa.getRoot().resolve("jogadores-chaves.json"));
        networkService.setImageShortcuts(() -> new com.vttcaseiro.library.ImageShortcuts(mesa.getRoot()).list());
        this.mesaService = new MesaService(mesa);
        this.characterService = new CharacterService(mesa);
        this.mobService = new MobService(mesa);
        this.mobImportService = new MobImportService(mesa, mobService);
        this.partyService = new PartyService(mesa);
        this.imageAssetService = new ImageAssetService(mesa);
        this.compendiumService = new CompendiumService(mesa);
        this.compendiumImportService = new CompendiumImportService(compendiumService);
        this.sceneService = new SceneService(new SceneModel());
        this.classImportService = new ClassImportService(mesa);
        this.campaign = com.vttcaseiro.model.Campaign.load(mesa.getRoot());
        com.vttcaseiro.view.ConditionsPickerView.setOnImported(() -> {
            shareStatusIcons(); // importou com a mesa aberta: os jogadores recebem na hora
            mapView.rebuildTokens();
        });
        wireCampaign(); // a campanha vai pra mesa assim que o mestre hospedar, mesmo sem abrir a janela
        syncOfficialClasses();
        this.table = new TableService(sceneService, characterService, tablePort);
        table.setScarsEnabled(() -> AppSettings.getBool(SCARS_PREF, true));
        this.table.setMobLookup(id -> mobService.findById(id).orElse(null));
        this.macroStore = new com.vttcaseiro.library.MacroStore(mesa.getRoot());
        this.handoutStore = new com.vttcaseiro.library.HandoutStore(mesa.getRoot());
        this.trash = new com.vttcaseiro.library.TableTrash(mesa.getRoot());
        this.tokenNotes = new com.vttcaseiro.library.TokenNotes(mesa.getRoot());
        this.hpHistory = new com.vttcaseiro.library.HpHistory(mesa.getRoot());
        this.sceneNotes = new com.vttcaseiro.library.SceneNotes(mesa.getRoot());
        this.sceneMusic = new com.vttcaseiro.library.SceneMusic(mesa.getRoot());
        if (sceneNotesReload != null) sceneNotesReload.run();
        this.table.setHpListener((t, change, after, max, round) -> {
            if (networkService.isGm() && hpHistory != null) hpHistory.add(t.getId(), change, after, max, round);
        });
        reminders.useMesa(mesa.getRoot());
        com.vttcaseiro.view.TokenNode.setGmNotes(id -> networkService.isGm() && tokenNotes != null ? tokenNotes.get(id) : null);
        templatesUi.templateStore = new com.vttcaseiro.library.TemplateStore(mesa.getRoot());
        this.tableStore = new com.vttcaseiro.library.JsonListStore<>(mesa.getRoot(), "tabelas.json",
                new com.google.gson.reflect.TypeToken<List<com.vttcaseiro.model.RandomTable>>() { }.getType());
        if (!tableStore.exists()) tableStore.save(new java.util.ArrayList<>(com.vttcaseiro.model.RandomTable.samples()));
        this.deckStore = new com.vttcaseiro.library.JsonListStore<>(mesa.getRoot(), "baralhos.json",
                new com.google.gson.reflect.TypeToken<List<com.vttcaseiro.model.CardDeck>>() { }.getType());
        this.shopStore = new com.vttcaseiro.library.JsonListStore<>(mesa.getRoot(), "lojas.json",
                new com.google.gson.reflect.TypeToken<List<com.vttcaseiro.model.Shop>>() { }.getType());
        this.shopsWorking = null;
        try {
            this.audioStore = new com.vttcaseiro.library.AudioAssetStore(mesa.getRoot());
        } catch (IOException ex) {
            this.audioStore = null;
        }
        this.soundIndex = new com.vttcaseiro.library.JsonListStore<>(mesa.getRoot(), "sons.json",
                new com.google.gson.reflect.TypeToken<List<com.vttcaseiro.model.SoundEntry>>() { }.getType());
        this.myNotesStore = new com.vttcaseiro.library.JsonListStore<>(mesa.getRoot(), "minhas-notas.json",
                new com.google.gson.reflect.TypeToken<List<com.vttcaseiro.model.Handout>>() { }.getType());
        this.groupNotesStore = new com.vttcaseiro.library.JsonListStore<>(mesa.getRoot(), "notas-do-grupo.json",
                new com.google.gson.reflect.TypeToken<List<com.vttcaseiro.model.Handout>>() { }.getType());
        boardUi.load();
        networkService.statusProperty().addListener((o, a, b) -> Platform.runLater(() -> {
            boardUi.onConnectionChanged();
            lastPrefetched = null;
            prefetchNextScene();
        }));
        this.sceneQueueStore = new com.vttcaseiro.library.JsonListStore<>(mesa.getRoot(), "fila-cenas.json",
                new com.google.gson.reflect.TypeToken<List<String>>() { }.getType());
        buildMainScene();
        // copia de como a mesa estava antes desta sessao (os testes automaticos desligam: eles apagam a pasta logo em
        // seguida, e o backup ainda escrevendo nela fazia o teste falhar de vez em quando)
        if (!Boolean.getBoolean("vtt.semBackupDeAbertura")) network.runBackup("abertura", false);
        network.restartAutoBackupTimer();
        return true;
    }

    private void buildMainScene() {
        sceneAutosave.setOnFinished(e -> flushSceneAutosave());
        mapView = new MapView(sceneService.getScene(), imageAssetService);
        wireSceneServiceListener();
        wireTokenMoveListener();
        wireCharacterDropHandler();

        root = new BorderPane();
        root.setTop(buildTopBar());
        root.setCenter(buildMainSplit());

        Scene scene = new Scene(root, 1366, 860);
        scene.getStylesheets().add(getClass().getResource("/style.css").toExternalForm());
        // Ctrl+Z desfaz a ultima acao no mapa (campos de texto continuam
        // com o proprio Ctrl+Z, que eles consomem antes deste atalho).
        scene.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, this::onMapKey);
        scene.addEventFilter(javafx.scene.input.KeyEvent.KEY_RELEASED, e -> panKeys.remove(e.getCode()));
        stage.focusedProperty().addListener((o, was, now) -> { if (!now) panKeys.clear(); });
        scene.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, this::onSidebarKey);
        // busca unica e desfazer: atalhos que valem na janela toda (trocaveis em Atalhos do teclado)
        scene.addEventHandler(javafx.scene.input.KeyEvent.KEY_PRESSED, this::onGlobalKey);
        scene.getAccelerators().put(new javafx.scene.input.KeyCodeCombination(javafx.scene.input.KeyCode.F,
                javafx.scene.input.KeyCombination.SHORTCUT_DOWN), () -> {
            if (mapFindAnchor != null && mapFindAnchor.getScene() != null) showMapFind(mapFindAnchor);
        });
        stage.setTitle("Customizr - " + mesaService.getName());
        com.vttcaseiro.view.Icons.applyTo(stage);
        stage.setScene(scene);
        if (stage.getProperties().putIfAbsent("janela.lembrada", Boolean.TRUE) == null) {
            WindowMemory.remember(stage, "mesa");
            desktopAlert = new DesktopAlert(stage);
        }
        stage.show();

        stage.setOnCloseRequest(e -> {
            if (!confirmCloseWhileHosting()) {
                e.consume(); // desistiu: a mesa continua aberta pra todo mundo
                return;
            }
            // Fechar o programa grava tudo que estava pendente: a cena e as
            // fichas abertas (fechar a janela da ficha dispara o save dela).
            flushSceneAutosave();
            if (campaignSave.getStatus() == javafx.animation.Animation.Status.RUNNING) {
                campaignSave.stop();
                pushCampaign(); // mexeu na Campanha e fechou antes de gravar
            }
            if (autoBackupTimer != null) autoBackupTimer.stop();
            for (CharacterSheetView view : new ArrayList<>(openSheetViews.values())) {
                view.close();
            }
            networkService.disconnect();
            routerPort.closeLater();
        });

        // Historico da sessao anterior volta pro chat; dai em diante toda
        // mensagem nova e guardada no chat-log.jsonl da mesa.
        com.vttcaseiro.library.ChatLogStore chatLog = new com.vttcaseiro.library.ChatLogStore(mesaRepository.getRoot());
        List<LogEntry> history = chatLog.loadLast(300);
        if (!history.isEmpty()) {
            logEntries.addAll(history);
            logEntries.add(LogEntry.system("--- fim do histórico (sessões anteriores) ---"));
        }
        chatLogStore = chatLog;
        logEntries.addListener((ListChangeListener<LogEntry>) change -> {
            while (change.next()) {
                // trocar uma linha (mensagem editada) nao e mensagem nova: o historico e atualizado a parte
                if (change.wasAdded() && !change.wasReplaced()) change.getAddedSubList().forEach(chatLog::append);
            }
        });
        sessionStartIndex = logEntries.size(); // o resumo da sessao comeca aqui (o historico de antes fica fora)
        logEntries.add(LogEntry.system("Mesa \"" + mesaService.getName()
                + "\" aberta. Crie uma cena ou uma ficha para começar."));
        for (String broken : com.vttcaseiro.library.BrokenFiles.takeNotices()) {
            logEntries.add(LogEntry.error("O arquivo \"" + broken + "\" desta mesa não abriu (pode estar danificado), então essa "
                    + "parte começou vazia. O conteúdo antigo não será perdido: antes de gravar por cima, o programa guarda "
                    + "uma cópia \".danificado\" na pasta da mesa. Os backups automáticos também podem ter uma versão boa."));
        }
        if (compendiumService.getCompendium().getEntries().isEmpty() && history.isEmpty()) {
            // so na primeira vez que a mesa abre (depois disso o historico do chat ja tem a dica)
            logEntries.add(LogEntry.system("Dica: compêndio vazio. Fichas > Abrir compêndio > \"Carregar conteúdo "
                    + (BookContent.srdOnly() ? "do SRD 5.2.1" : "2024 pronto") + "\"."));
        }
    }

    /** Ponte entre SceneService (o "backend" da cena) e a tela: toda vez
     * que o servico avisa que algo mudou, a tela reage aqui -- em um
     * lugar so, em vez de cada metodo de acao (onNewScene, onAddToken...)
     * ter que lembrar de chamar mapView.rebuildTokens() manualmente. */
    private void wireSceneServiceListener() {
        sceneService.addListener(new SceneService.SceneChangeListener() {
            @Override
            public void onSceneReplaced(SceneModel newScene) {
                lastHp.clear();
                newScene.getTokens().forEach(Main.this::rememberHp);
                flushSceneAutosave(); // grava a cena que esta saindo, se tinha mudanca
                undo.clear();         // desfazer de outra cena nao faz sentido
                undoOrder.clear();
                if (mapView != null) mapView.release(); // libera a memoria de video do mapa que sai
                Platform.runLater(Main.this::refreshSceneStrip);
                mapView = new MapView(newScene, imageAssetService);
                mapView.setViewFloor(sceneService.getViewFloor());
                wireTokenMoveListener();
                wireCharacterDropHandler();
                mapHolder.getChildren().setAll(buildMapArea());
                refreshFloors();
                if (gridSizeField != null) {
                    gridSizeField.setText(String.valueOf((int) newScene.getGrid().getCellSize()));
                }
                if (gridTypeCombo != null) {
                    var oldHandler = gridTypeCombo.getOnAction();
                    gridTypeCombo.setOnAction(null); // so atualiza o que aparece, nao reenvia a cena
                    gridTypeCombo.setValue(newScene.getGrid().isHex() ? "Hexagonal"
                            : newScene.getGrid().isGridless() ? "Sem grade" : "Quadrada");
                    gridTypeCombo.setOnAction(oldHandler);
                }
                if (feetPerCellField != null) {
                    feetPerCellField.setText(formatFeet(newScene.getGrid().getFeetPerCell()));
                }
                initiative.refreshInitiativeList();
            }

            @Override
            public void onTokenAdded(TokenModel token) {
                rememberHp(token);
                refreshFloors();
                mapView.rebuildTokens();
                initiative.refreshInitiativeList();
                scheduleSceneAutosave();
                scheduleAuras();
            }

            @Override
            public void onTokenMoved(TokenModel token) {
                mapView.rebuildTokens();
                scheduleSceneAutosave();
                scheduleAuras();
                if (table != null) table.revealFogByVision();   // so faz algo no mestre, com a opcao ligada
            }

            @Override
            public void onTokenRemoved(TokenModel token) {
                if (token != null) lastHp.remove(token.getId());
                refreshFloors();
                mapView.rebuildTokens();
                initiative.refreshInitiativeList();
                scheduleSceneAutosave();
                scheduleAuras();
            }

            @Override
            public void onGridChanged() {
                mapView.redrawGrid();
                mapView.rebuildTokens();
                scheduleSceneAutosave();
                mapSizeRefresh.run();
            }

            @Override
            public void onTokenUpdated(TokenModel token) {
                scarIfDown(token);
                refreshFloors();
                mapView.rebuildTokens();
                initiative.refreshInitiativeList();
                scheduleSceneAutosave();
                watchForms(token);
            }

            @Override
            public void onEncounterChanged() {
                mapView.rebuildTokens();
                followTurn();
                initiative.refreshInitiativeList();
                scheduleSceneAutosave();
            }

            @Override
            public void onFogChanged() {
                mapView.redrawFog();
                scheduleSceneAutosave();
            }

            @Override
            public void onDrawingsChanged() {
                mapView.redrawDrawings();
                scheduleSceneAutosave();
            }

            @Override
            public void onWallsChanged() {
                mapView.redrawWalls();
                scheduleSceneAutosave();
                if (table != null) table.revealFogByVision();   // porta aberta mostra o outro lado
            }

            @Override
            public void onPinsChanged() {
                mapView.redrawPins();
                scheduleSceneAutosave();
            }

            @Override
            public void onObjectsChanged() {
                mapView.redrawObjects();
                scheduleSceneAutosave();
            }
        });
    }

    private void wireCharacterDropHandler() {
        mapView.setCharacterDropHandler((dropped, x, y) -> {
            if (dropped.startsWith(DRAG_MOB)) {
                placeMob(dropped.substring(DRAG_MOB.length()), x, y);
                return;
            }
            String characterId = dropped;
            if (dropped.startsWith(DRAG_SHEET)) {
                try {
                    String name = dropped.substring(DRAG_SHEET.length());
                    CharacterSheet loaded = characterService.open(name);
                    CharacterSheetView view = openSheetViews.get(loaded.getId());
                    characterId = loaded.getId();
                    if (view != null) characterService.keepOpen(view.getSheet()); // a mesma instancia da janela aberta
                } catch (IOException | RuntimeException ex) {
                    showError("Não foi possível ler a ficha: " + ex.getMessage());
                    return;
                }
            }
            Optional<CharacterSheet> maybeSheet = characterService.findOpen(characterId);
            if (maybeSheet.isEmpty()) {
                showError("Essa ficha não está aberta nesta sessão. Abra ela "
                        + "na aba Fichas (clique duplo na lista) antes de arrastar.");
                return;
            }
            CharacterSheet sheet = maybeSheet.get();
            if (!table.canEditSheet(sheet)) {
                showError("Essa ficha é de outro jogador.");
                return;
            }
            TokenModel token = com.vttcaseiro.service.TokenLink.tokenFromSheet(sheet);
            token.setX(x);
            token.setY(y);
            token.setFloor(sceneService.getViewFloor());
            if (sheet.getPortraitImageAssetId() == null && sheet.getPortraitImagePath() != null) {
                // Retrato antigo (so caminho de arquivo): entra no asset store
                // uma vez e passa a viajar por id, nao embutido em cada mensagem.
                Optional<String> assetId = importIntoAssetStoreOrWarn(new File(sheet.getPortraitImagePath()));
                if (assetId.isPresent()) {
                    sheet.setPortraitImageAssetId(assetId.get());
                    token.setImageAssetId(assetId.get());
                } else {
                    token.setImageData(encodeImageOrWarn(sheet.getPortraitImagePath()));
                }
            }
            if (networkService.isConnected()) {
                networkService.sendAddToken(token);
            } else {
                sceneService.addToken(token);
                logEntries.add(LogEntry.system("Token criado a partir da ficha: " + sheet.getName()));
            }
        });
    }

    /** So avisa a rede quando o jogador termina de arrastar o proprio
     * token -- o modelo e a tela ja foram atualizados direto pelo
     * TokenNode (arrasto responsivo nao pode esperar ida-e-volta de
     * rede), entao nao faz sentido tambem notificar o SceneChangeListener
     * aqui (isso so re-desenharia a camada de tokens a toa). */
    private void wireTokenMoveListener() {
        mapView.setTokenMoveListener(token -> {
            networkService.sendMoveToken(token.getId(), token.getX(), token.getY());
            scheduleSceneAutosave();
        });
        mapView.setTokenMovedFromListener((token, old) -> {
            if (!undoing && !networkService.isConnected()) {
                for (com.vttcaseiro.model.MapZone z : com.vttcaseiro.service.ZoneRules.entered(sceneService.getScene(), token, old[0], old[1])) {
                    if (z.isOnce()) z.setTriggered(true);
                    onZoneEntered(z, token, null, null);
                }
            }
            if (!undoing && !networkService.isConnected()) { // em rede quem leva junto e a mesa do mestre
                for (com.vttcaseiro.service.FollowRules.Moved f : com.vttcaseiro.service.FollowRules.drag(sceneService.getScene(),
                        token, token.getX() - old[0], token.getY() - old[1])) {
                    sceneService.moveToken(f.token().getId(), f.token().getX(), f.token().getY());
                }
            }
            if (undoing) return;
            TokenModel before = com.vttcaseiro.service.UndoService.copy(token);
            before.setX(old[0]);
            before.setY(old[1]);
            undo.record("Mover " + token.getName(), before, token);
        });
        mapView.setTokenActions(tokenActions);
        mapView.setFogTool(fogToolMode, table::editFog);
        mapView.setSpeedProvider(this::speedFeetOf);
        mapView.setFogCellsHandler(table::editFogCells);
    }

    /** Deslocamento do token em pes (ficha: "9 m" / "30 ft"; monstro: deslocamento a pe). 0 = nao sabe. */
    private int speedFeetOf(TokenModel token) {
        try {
            if (token.getFormId() != null) {
                return mobService.findById(token.getFormId()).map(MobSheet::getSpeedWalk).orElse(0);
            }
            if (token.getCharacterSheetId() != null) {
                Optional<CharacterSheet> sheet = characterService.findById(token.getCharacterSheetId());
                if (sheet.isPresent()) return speedTextToFeet(sheet.get().getSpeed());
            }
            if (token.getMobSheetId() != null) {
                Optional<com.vttcaseiro.mob.MobSheet> mob = mobService.findById(token.getMobSheetId());
                if (mob.isPresent()) return mob.get().getSpeedWalk();
            }
        } catch (RuntimeException ignored) {
            // sem ficha legivel: regua sem limite
        }
        return 0;
    }

    static int speedTextToFeet(String speed) {
        if (speed == null) return 0;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+(?:[.,]\\d+)?)").matcher(speed);
        if (!m.find()) return 0;
        double n = Double.parseDouble(m.group(1).replace(',', '.'));
        String low = speed.toLowerCase();
        boolean feet = low.contains("ft") || low.contains("pe") || low.contains("pé") || (!low.contains("m") && n > 20);
        return (int) Math.round(feet ? n : n / 1.5 * 5);
    }

    /** Roda uma acao num token guardando o antes/depois pro desfazer. */
    private void recorded(String label, TokenModel token, Runnable action) {
        TokenModel before = undoing ? null : com.vttcaseiro.service.UndoService.copy(token);
        action.run();
        if (!undoing) {
            undo.record(label, before, token);
            pushUndo(new UndoAction(label, null)); // marcador: "a vez e do token"
        }
    }

    /** Linhas do chat "Dano aplicado: ..." que ainda dao pra desfazer (pela linha, nao pelo texto). */
    private final java.util.Map<LogEntry, Runnable> hpUndos = new java.util.IdentityHashMap<>();

    /**
     * Depois de aplicar dano/cura nos alvos: uma linha no chat (so nesta tela) com o antes e depois de cada token e o
     * botao "Desfazer" (tambem no Ctrl+Z).
     */
    private void registerHpUndo(java.util.Map<TokenModel, Integer[]> before, String what) {
        List<String> parts = new ArrayList<>();
        java.util.Map<TokenModel, Integer[]> changed = new java.util.LinkedHashMap<>();
        before.forEach((t, hp) -> {
            if (java.util.Objects.equals(hp[0], t.getCurrentHp()) && java.util.Objects.equals(hp[2], t.getTempHp())) return;
            changed.put(t, hp);
            parts.add(t.getName() + " " + (hp[0] == null ? "?" : hp[0]) + " → " + (t.getCurrentHp() == null ? "?" : t.getCurrentHp()));
        });
        if (changed.isEmpty()) return;
        LogEntry line = LogEntry.system(what + " aplicado: " + String.join(", ", parts) + " PV.");
        Runnable[] undoRef = new Runnable[1];
        undoRef[0] = () -> {
            if (hpUndos.remove(line) == null) return; // ja desfeito
            undoOrder.removeIf(u -> u.undo() == undoRef[0]);
            changed.forEach((t, hp) -> sceneService.getScene().findToken(t.getId())
                    .ifPresent(live -> table.setHp(live, hp[0], hp[1], hp[2])));
            logEntries.add(LogEntry.system(what + " desfeito: " + String.join(", ", changed.keySet().stream()
                    .map(TokenModel::getName).toList()) + " voltou aos PV de antes."));
            if (chatListView != null) chatListView.refresh();
        };
        hpUndos.put(line, undoRef[0]);
        pushUndo(new UndoAction(what + " nos alvos", undoRef[0]));
        logEntries.add(line);
    }

    /** Desfazer de cena (parede, desenho): o que fazer pra voltar. undo == null = entrada de token. */
    record UndoAction(String label, Runnable undo) {
    }

    /** Ordem de TUDO que da pra desfazer (tokens e cena), a mais recente em cima. */
    private final java.util.ArrayDeque<UndoAction> undoOrder = new java.util.ArrayDeque<>();

    void pushUndo(UndoAction action) {
        if (undoing) return;
        undoOrder.push(action);
        while (undoOrder.size() > 200) undoOrder.removeLast();
    }

    /** Ctrl+Z: desfaz a ultima acao no mapa feita nesta maquina (token, parede ou desenho). */
    private void onUndo() {
        UndoAction top = undoOrder.poll();
        if (top != null && top.undo() != null) {
            undoing = true;
            try {
                top.undo().run();
                logEntries.add(LogEntry.system("Desfeito: " + top.label() + "."));
            } finally {
                undoing = false;
            }
            return;
        }
        onUndoToken();
    }

    private void onUndoToken() {
        Optional<com.vttcaseiro.service.UndoService.Entry> maybe = undo.pop();
        if (maybe.isEmpty()) {
            logEntries.add(LogEntry.system("Nada pra desfazer."));
            return;
        }
        var entry = maybe.get();
        undoing = true;
        try {
            Optional<TokenModel> current = sceneService.getScene().findToken(entry.tokenId());
            if (entry.before() == null) {
                current.ifPresent(table::removeToken);                 // foi adicionado -> tira
            } else if (current.isEmpty()) {
                addTokenToScene(com.vttcaseiro.service.UndoService.copy(entry.before())); // foi removido -> volta
            } else {
                TokenModel token = current.get();
                TokenModel before = entry.before();
                if (token.getX() != before.getX() || token.getY() != before.getY()) {
                    double dx = before.getX() - token.getX(), dy = before.getY() - token.getY();
                    token.setX(before.getX());
                    token.setY(before.getY());
                    sceneService.moveToken(token.getId(), before.getX(), before.getY());
                    networkService.sendMoveToken(token.getId(), before.getX(), before.getY());
                    if (!networkService.isConnected()) { // quem segue volta junto (em rede a mesa do mestre leva)
                        for (com.vttcaseiro.service.FollowRules.Moved f : com.vttcaseiro.service.FollowRules.drag(
                                sceneService.getScene(), token, dx, dy)) {
                            sceneService.moveToken(f.token().getId(), f.token().getX(), f.token().getY());
                        }
                    }
                }
                if (table.linkedSheet(token).isPresent()) {
                    // Ficha ligada: volta PV/condicoes/efeitos PELA FICHA (senao a
                    // ficha empurraria o valor novo de volta pro token).
                    table.setHp(token, before.getCurrentHp(), before.getMaxHp(), before.getTempHp());
                    table.setConditions(token, before.getConditions());
                    table.setEffects(token, before.getEffects());
                    if (!java.util.Objects.equals(token.getInitiative(), before.getInitiative())) {
                        token.setInitiative(before.getInitiative());
                        table.publishTokenUpdate(token);
                    }
                } else {
                    token.copyStateFrom(before);
                    table.publishTokenUpdate(token);
                }
            }
            logEntries.add(LogEntry.system("Desfeito: " + entry.label() + "."));
        } finally {
            undoing = false;
        }
    }

    // ==================================================================
    // Salvamento automatico da cena
    // ==================================================================

    /** Qualquer mudanca na cena (token, PV, condicao, grade...) agenda um
     * save. So quem manda na cena grava (mestre, ou offline) -- o jogador
     * recebe a cena do servidor e nao precisa de copia propria. */
    private void scheduleSceneAutosave() {
        if (!networkService.isGm()) return;
        pendingSceneSave = sceneService.getScene();
        if (sceneSaveStatus != null) sceneSaveStatus.setText("Cena: alterações não salvas...");
        sceneAutosave.playFromStart();
    }

    /** false = tinha mudanca e nao deu pra gravar (ela continua esperando a proxima tentativa). */
    boolean flushSceneAutosave() {
        sceneAutosave.stop();
        SceneModel scene = pendingSceneSave;
        pendingSceneSave = null;
        if (scene == null || !savesHere()) return true;
        String name = scene.getName();
        boolean unnamed = name == null || name.isBlank() || name.equals("Novo mapa");
        if (unnamed && scene.getTokens().isEmpty() && scene.getBackgroundImageAssetId() == null
                && scene.getBackgroundImageData() == null) {
            return true; // tabuleiro vazio que ninguem usou -- nada pra guardar
        }
        // sem nome: um nome livre (senao um tabuleiro novo gravava por cima da "Cena sem nome" de outro dia)
        String target = unnamed ? mesaService.freeMapName("Cena sem nome") : name;
        try {
            mesaService.saveMap(scene, target);
            if (unnamed) refreshMapList();
            if (sceneSaveStatus != null) {
                sceneSaveStatus.setText("Cena \"" + target + "\" salva automaticamente as "
                        + java.time.LocalTime.now().withNano(0));
            }
            return true;
        } catch (IOException | RuntimeException ex) {
            pendingSceneSave = scene; // tenta de novo na proxima mudanca, ao trocar de cena ou ao fechar
            logEntries.add(LogEntry.error("Salvamento automático da cena falhou: " + ex.getMessage()));
            return false;
        }
    }

    // ==================================================================
    // Token <-> ficha <-> rede (regras no TableService; aqui so a ponte)
    // ==================================================================

    /** O que o TableService precisa da tela/rede. */
    final TableService.Port tablePort = new TableService.Port() {
        @Override public boolean isConnected() { return networkService.isConnected(); }
        @Override public boolean isGm() { return networkService.isGm(); }
        @Override public boolean isSpectator() { return networkService.isSpectator(); }
        @Override public String myPlayerId() { return networkService.getPlayerId(); }
        @Override public void sendUpdateToken(TokenModel token) { networkService.sendUpdateToken(token); }
        @Override public void sendRemoveToken(String tokenId) { networkService.sendRemoveToken(tokenId); }
        @Override public void sendCharacterSync(CharacterSheet sheet) { networkService.sendCharacterSync(sheet); }
        @Override public void sendEncounter(com.vttcaseiro.model.Encounter e) { networkService.sendEncounter(e); }
        @Override public void sendFog(com.vttcaseiro.model.Fog fog) { networkService.sendFog(fog); }
        @Override public void announce(String text) { Main.this.announce(text); }
        @Override public void sendDrawingAdd(com.vttcaseiro.model.Drawing d) { networkService.sendDrawingAdd(d); }
        @Override public void sendWalls(SceneModel s) { networkService.sendWalls(s); }
        @Override public void sendZones(SceneModel s) { networkService.sendZonesSync(s.getZones()); }
        @Override public void sendPins(SceneModel s) { networkService.sendPins(s); }
        @Override public void sendObjects(SceneModel s) { networkService.sendObjects(s); }
        @Override public void sendDoorToggle(String id) { networkService.sendDoorToggle(id); }
        @Override public void sendDrawingRemove(String id) { networkService.sendDrawingRemove(id); }
        @Override public void sendDrawingClear(String ownerId) { networkService.sendDrawingClear(ownerId); }
        @Override
        public void requestGm(com.vttcaseiro.model.GmRequest request) {
            networkService.sendGmRequest(request);
            if ("reaction".equals(request.getKind())) return; // aparece no chat quando o mestre aplica
            logEntries.add(LogEntry.system("Pedido enviado ao mestre: " + request.getKind()
                    + (request.getAmount() > 0 ? " " + request.getAmount() : "")
                    + " em " + request.getTokenIds().size() + " alvo(s)."));
        }

        @Override
        public void announceGm(String text) {
            // Fica so na tela do mestre (offline: na tela de quem usa).
            logEntries.add(LogEntry.whisper(networkService.getPlayerName(), "mestre", text));
        }
        @Override public void error(String text) { showError(text); }

        @Override
        public void sheetChangedOutside(CharacterSheet sheet) {
            CharacterSheetView view = openSheetViews.get(sheet.getId());
            if (view != null) view.reload(sheet);
            gmScreenSoon();
        }
    };

    /** Menu do token no mapa -> TableService. */
    final MapView.TokenActions tokenActions = new MapView.TokenActions() {
        @Override
        public void viewAs(TokenModel token) {
            Main.this.viewAs(java.util.Set.of(token.getId()), token.getName());
        }

        @Override
        public void editGmNote(TokenModel token) {
            Main.this.editTokenGmNote(token);
        }

        @Override
        public void showHpHistory(TokenModel token) {
            Main.this.showHpHistory(token);
        }

        @Override
        public void openSheet(TokenModel token) {
            if (token.getCharacterSheetId() == null && token.getMobSheetId() != null) {
                // Ficha de monstro: o mestre, ou quem controla o token (um companheiro, uma invocacao)
                if (!networkService.isGm() && !table.canControl(token)) return;
                mobService.findById(token.getMobSheetId()).ifPresentOrElse(
                        mob -> openMobView(mob, token),
                        () -> showError("A ficha deste monstro não esta nesta mesa."));
                return;
            }
            characterService.findById(token.getCharacterSheetId()).ifPresentOrElse(
                    Main.this::openSheetView,
                    () -> showError("A ficha ligada a este token não esta nesta mesa (ainda não sincronizou?)."));
        }

        @Override public void moveToFloor(TokenModel token, int floor) { Main.this.moveToFloor(token, floor); }
        @Override public void chooseLeader(TokenModel token) { showFollowDialog(token); }
        @Override public void follow(TokenModel token, String leaderId) {
            TokenModel leader = leaderId == null ? null : sceneService.findToken(leaderId).orElse(null);
            String before = com.vttcaseiro.service.FollowRules.leaderOf(sceneService.getScene(), token).map(TokenModel::getName).orElse(null);
            table.setFollowing(token, leader);
            if (java.util.Objects.equals(token.getFollowingId(), leader == null ? null : leader.getId())) {
                logEntries.add(LogEntry.system(leader != null ? token.getName() + " agora segue " + leader.getName() + "."
                        : token.getName() + " parou de seguir" + (before == null ? "." : " " + before + ".")));
            }
        }
        @Override public void summon(TokenModel token) { showSummonDialog(token); }
        @Override public int summons(TokenModel token) {
            return com.vttcaseiro.service.FormService.summonsOf(sceneService.getScene(), token).size();
        }
        @Override public void dismissSummons(TokenModel token) { Main.this.dismissSummons(token); }
        @Override public void transform(TokenModel token) { showTransformDialog(token); }
        @Override public void revertForm(TokenModel token) { Main.this.revertForm(token); }

        @Override
        public void openForm(TokenModel token) {
            mobService.findById(token.getFormId() == null ? "" : token.getFormId()).ifPresentOrElse(
                    mob -> openMobView(mob, token),
                    () -> showError("A ficha dessa forma não está nesta mesa (o mestre pode mostrar o monstro aos jogadores)."));
        }

        @Override public void damage(TokenModel token, int amount) {
            recorded("Dano em " + token.getName(), token, () -> table.damage(token, amount));
        }
        @Override public void fall(TokenModel token, int feet) {
            recorded("Queda de " + token.getName(), token, () -> table.fall(token, feet));
        }
        @Override public void heal(TokenModel token, int amount) {
            recorded("Cura em " + token.getName(), token, () -> table.heal(token, amount));
        }
        @Override public void setHp(TokenModel t, Integer cur, Integer max, Integer temp) {
            recorded("PV de " + t.getName(), t, () -> table.setHp(t, cur, max, temp));
        }
        @Override public void setConditions(TokenModel token, List<String> c) {
            recorded("Condições de " + token.getName(), token, () -> table.setConditions(token, c));
        }
        @Override public void setMarkers(TokenModel token, List<String> markers) {
            recorded("Marcadores de " + token.getName(), token, () -> table.editToken(token, t -> t.setMarkers(markers)));
        }
        @Override public void editAuras(TokenModel token) {
            showAurasDialog(token);
        }
        @Override public void editBars(TokenModel token) {
            showBarsDialog(token);
        }

        @Override public void setEffects(TokenModel token, List<String> e) {
            recorded("Efeitos de " + token.getName(), token, () -> table.setEffects(token, e));
        }
        @Override public void rollInitiative(TokenModel token) {
            recorded("Iniciativa de " + token.getName(), token, () -> table.rollInitiative(token, true));
        }
        @Override public void remove(TokenModel token) {
            if (!undoing) undo.record("Remover " + token.getName(), token, null);
            table.removeToken(token);
        }
        @Override public boolean canControl(TokenModel token) { return table.canControl(token); }
        @Override public boolean canSeeHp(TokenModel token) { return table.canSeeHp(token); }
        @Override public boolean isGm() { return networkService.isGm(); }

        @Override
        public void addTimedEffect(TokenModel token, String name, int rounds) {
            table.addTimedEffect(token, name, rounds);
        }

        @Override
        public void setHidden(TokenModel token, boolean hidden) {
            recorded((hidden ? "Esconder " : "Revelar ") + token.getName(), token, () -> table.setHidden(token, hidden));
        }

        @Override
        public void setSize(TokenModel token, double width, double height) {
            recorded("Tamanho de " + token.getName(), token, () -> table.setSize(token, width, height));
        }

        @Override
        public void rotate(TokenModel token, double degrees, boolean reset) {
            recorded("Girar " + token.getName(), token, () -> {
                if (reset) table.resetRotation(token);
                else table.rotateToken(token, degrees);
            });
        }

        @Override
        public void editToken(TokenModel token, String label, java.util.function.Consumer<TokenModel> change) {
            recorded(label, token, () -> table.editToken(token, change));
        }

        @Override
        public void changeImage(TokenModel token) {
            ChoiceDialog<String> from = new ChoiceDialog<>("Arquivo do computador", "Arquivo do computador", "Galeria da mesa");
            from.setTitle("Imagem de " + token.getName());
            from.setHeaderText(token.getCharacterSheetId() != null ? "Também troca o retrato da ficha." : null);
            from.setContentText("De onde vem a imagem?");
            Optional<String> choice = from.showAndWait();
            if (choice.isEmpty()) return;
            if (choice.get().startsWith("Galeria")) {
                new com.vttcaseiro.view.ImageGalleryView(imageAssetService, assetId -> recorded("Imagem de " + token.getName(),
                        token, () -> table.setTokenImage(token, assetId, null))).show();
                return;
            }
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Escolher imagem de " + token.getName());
            chooser.getExtensionFilters().add(com.vttcaseiro.view.ImageFiles.filter());
            File file = com.vttcaseiro.view.ImagePicker.open(chooser, stage);
            if (file == null) return;
            importIntoAssetStoreOrWarn(file).ifPresent(assetId -> recorded("Imagem de " + token.getName(), token,
                    () -> table.setTokenImage(token, assetId, file.getAbsolutePath())));
        }

        @Override
        public void setVision(TokenModel token, int visionFeet, int lightFeet) {
            recorded("Visão de " + token.getName(), token, () -> table.setTokenVision(token, visionFeet, lightFeet));
        }

        @Override
        public void notice(String text) {
            logEntries.add(LogEntry.system(text));
        }

        @Override
        public void giveControl(TokenModel token) {
            java.util.Map<String, String> players = networkService.getPlayerIdsByName();
            if (!networkService.isConnected()) {
                showError("Dar controle só funciona numa mesa em rede.");
                return;
            }
            String nobody = "(ninguém -- só o mestre)", everyone = "(todos os jogadores)";
            List<String> names = new ArrayList<>(players.keySet());
            names.add(0, everyone);
            names.add(0, nobody);
            String now = token.isForEveryone() ? everyone : token.getOwnerId() == null ? nobody
                    : players.entrySet().stream().filter(e -> e.getValue().equals(token.getOwnerId())).map(java.util.Map.Entry::getKey)
                    .findFirst().orElse(players.isEmpty() ? everyone : names.get(2));
            ChoiceDialog<String> dialog = new ChoiceDialog<>(now, names);
            dialog.setTitle("Dar controle de " + token.getName());
            dialog.setHeaderText(players.isEmpty() ? "Só aparecem os jogadores conectados agora." : null);
            dialog.setContentText("Quem controla este token (e a ficha ligada)?\n\"Todos\": qualquer jogador move, mas"
                    + " ninguém enxerga pelos olhos dele, e só o mestre tira do mapa.");
            dialog.showAndWait().ifPresent(name -> {
                if (everyone.equals(name)) table.giveControl(token, TokenModel.EVERYONE, null);
                else table.giveControl(token, players.get(name), players.containsKey(name) ? name : null);
            });
        }
    };

    /** Guarda o que esta no retangulo (neste andar) como conjunto pronto. */
    private void savePrefabFrom(double x, double y, double w, double h) {
        mapView.setWallTool(null);
        com.vttcaseiro.model.Prefab p = com.vttcaseiro.model.Prefab.capture(sceneService.getScene(), sceneService.getViewFloor(), x, y, w, h);
        if (p.parts() == 0) {
            showError("Nada dentro da área: o conjunto guarda objetos, paredes, portas e luzes (tokens não).");
            return;
        }
        TextInputDialog ask = new TextInputDialog("");
        ask.initOwner(stage);
        ask.setTitle("Guardar conjunto");
        ask.setHeaderText(p.getObjects().size() + " objeto(s), " + p.getWalls().size() + " parede(s)/porta(s), "
                + p.getLights().size() + " luz(es).");
        ask.setContentText("Nome do conjunto:");
        ask.showAndWait().ifPresent(name -> {
            try {
                String saved = new com.vttcaseiro.library.PrefabStore(mesaRepository.getRoot()).save(name, p);
                logEntries.add(LogEntry.system("Conjunto guardado: " + saved + ". Mapa > Paredes > Conjuntos > Carimbar."));
            } catch (IOException | IllegalArgumentException ex) {
                showError("Não deu pra guardar o conjunto: " + ex.getMessage());
            }
        });
    }

    /** Cada clique no mapa carimba o conjunto ali (canto de cima na casa clicada), ate o Esc. */
    private void startStamping(String name) {
        if (!masterOnly("coloca conjuntos")) return;
        java.util.Optional<com.vttcaseiro.model.Prefab> p = new com.vttcaseiro.library.PrefabStore(mesaRepository.getRoot()).load(name);
        if (p.isEmpty()) {
            showError("Não deu pra abrir o conjunto " + name + ".");
            return;
        }
        toolsOff.run();
        mapView.setStampHandler((x, y) -> {
            com.vttcaseiro.model.Prefab placed = p.get().placedAt(x, y, sceneService.getViewFloor());
            if (!table.addPrefab(placed)) return;
            pushUndo(new UndoAction("Conjunto " + name, () -> {
                placed.getWalls().forEach(table::removeWall);
                placed.getLights().forEach(table::removeLight);
                placed.getObjects().forEach(table::removeObject);
            }));
            scheduleSceneAutosave();
        }, p.get().getWidth(), p.get().getHeight());
        mapView.setWallTool(MapView.TOOL_STAMP);
        logEntries.add(LogEntry.system("Clique no mapa pra carimbar \"" + name + "\" (pode repetir). Esc para."));
    }

    /** Efeito visual de magia: em rede vai pra todos pelo servidor (e volta pra mim); sem rede, so aqui. */
    void showMapEffect(com.vttcaseiro.model.MapEffect e) {
        e.floor = sceneService.getViewFloor();
        if (networkService.isConnected()) networkService.sendMapEffect(e);
        else if (AppSettings.getBool("efeitosMagia", true) && !lightMode()) mapView.playEffect(e);
    }

    /** Letra do chat: tamanho (0 = o do tema) e cor ("" = a do tema). */
    static final String CHAT_SIZE = "chat.fonte";
    static final String CHAT_COLOR = "chat.cor";

    static int chatFontSize() {
        try {
            return Integer.parseInt(AppSettings.getString(CHAT_SIZE, "0").strip());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    /** Linha das Configuracoes: tamanho e cor da letra do chat, com previa na hora. */
    private javafx.scene.Node buildChatLookSettings() {
        int now = chatFontSize();
        javafx.scene.control.Spinner<Integer> size = new javafx.scene.control.Spinner<>(9, 32, now > 0 ? now : 13);
        size.setPrefWidth(80);
        javafx.scene.control.ColorPicker color = new javafx.scene.control.ColorPicker();
        String saved = AppSettings.getString(CHAT_COLOR, "");
        boolean[] themeColor = {saved.isBlank()};
        try {
            color.setValue(themeColor[0] ? javafx.scene.paint.Color.web("#F6E9D3") : javafx.scene.paint.Color.web(saved));
        } catch (IllegalArgumentException ex) {
            themeColor[0] = true;
        }
        Label sample = new Label("Exemplo: Lyra rola Perception: 17");
        sample.getStyleClass().add("chat-entry-text");
        Runnable apply = () -> {
            int s = size.getValue() == null ? 13 : size.getValue();
            javafx.scene.paint.Color c = color.getValue();
            String hex = themeColor[0] || c == null ? "" : String.format("#%02X%02X%02X",
                    (int) Math.round(c.getRed() * 255), (int) Math.round(c.getGreen() * 255), (int) Math.round(c.getBlue() * 255));
            AppSettings.setString(CHAT_SIZE, String.valueOf(s));
            AppSettings.setString(CHAT_COLOR, hex);
            com.vttcaseiro.view.ChatListCell.setTextLook(s, hex);
            sample.setStyle("-fx-font-size: " + s + "px;" + (hex.isEmpty() ? "" : "-fx-text-fill: " + hex + ";"));
            if (chatListView != null) chatListView.refresh();
        };
        size.valueProperty().addListener((o, a, b) -> apply.run());
        color.setOnAction(e -> {
            themeColor[0] = false;
            apply.run();
        });
        Button reset = new Button("Padrão do tema");
        reset.setOnAction(e -> {
            themeColor[0] = true;
            size.getValueFactory().setValue(13);
            AppSettings.setString(CHAT_SIZE, "0");
            AppSettings.setString(CHAT_COLOR, "");
            com.vttcaseiro.view.ChatListCell.setTextLook(0, null);
            sample.setStyle("");
            if (chatListView != null) chatListView.refresh();
        });
        if (now > 0 || !themeColor[0]) {
            sample.setStyle((now > 0 ? "-fx-font-size: " + now + "px;" : "") + (themeColor[0] ? "" : "-fx-text-fill: " + saved + ";"));
        }
        HBox row = new HBox(8, new Label("Letra do chat"), size, new Label("Cor"), color, reset);
        row.setAlignment(Pos.CENTER_LEFT);
        javafx.scene.control.ColorPicker nameColor = new javafx.scene.control.ColorPicker();
        String myColor = com.vttcaseiro.net.NetMessage.validColor(AppSettings.getString("chat.corNome", ""));
        nameColor.setValue(myColor == null ? javafx.scene.paint.Color.web("#FFCF7F") : javafx.scene.paint.Color.web(myColor));
        nameColor.setOnAction(e -> {
            javafx.scene.paint.Color c = nameColor.getValue();
            if (c == null) return;
            String hex = String.format("#%02X%02X%02X", (int) Math.round(c.getRed() * 255),
                    (int) Math.round(c.getGreen() * 255), (int) Math.round(c.getBlue() * 255));
            AppSettings.setString("chat.corNome", hex);
            networkService.setMyNameColor(hex);
            if (chatListView != null) chatListView.refresh();
        });
        Button noNameColor = new Button("Sem cor");
        noNameColor.setOnAction(e -> {
            AppSettings.setString("chat.corNome", "");
            networkService.setMyNameColor(null);
            if (chatListView != null) chatListView.refresh();
        });
        HBox nameRow = new HBox(8, new Label("Cor do seu nome (todos veem)"), nameColor, noNameColor);
        nameRow.setAlignment(Pos.CENTER_LEFT);
        CheckBox speech = new CheckBox("Destacar falas no chat (entre aspas ou depois de travessão: — Parem!)");
        speech.setSelected(AppSettings.getBool("chat.falas", true));
        speech.setOnAction(e -> {
            AppSettings.setBool("chat.falas", speech.isSelected());
            com.vttcaseiro.view.ChatListCell.setSpeechHighlight(speech.isSelected());
            if (chatListView != null) chatListView.refresh();
        });
        return new VBox(4, row, sample, nameRow, speech);
    }

    /** Modo leve (PC mais fraco): desliga de uma vez o que mais pesa (clima, dados 3D, efeitos, luz que tremula...). */
    static final String LIGHT_MODE = "modoLeve";

    static boolean lightMode() {
        return AppSettings.getBool(LIGHT_MODE, false);
    }

    /** Aplica o modo leve (e volta as opcoes de cada coisa quando desliga). */
    private void applyLightMode() {
        boolean on = lightMode();
        if (mapView != null) {
            mapView.setLightMode(on);
            mapView.setSlideTokens(AppSettings.getBool("tokens.deslizam", true) && !on);
        }
        if (tvView != null) tvView.setLightMode(on);
        if (miniMap != null) miniMap.setEnabled(AppSettings.getBool("minimapa", true) && !on);
    }

    /** Explosao/raio/brilho no token {@code target} (raio sai de {@code from}, se houver). */
    private void spellEffectOn(TokenModel target, String kind, TokenModel from, String damageType) {
        SceneModel s = sceneService.getScene();
        double cell = Math.max(10, s.getGrid().getCellSize());
        double[] c = com.vttcaseiro.service.ZoneRules.center(s, target, target.getX(), target.getY());
        double r = cell * Math.max(target.getWidthCells(), target.getHeightCells()) * 0.75;
        String type = damageType == null || damageType.isBlank() ? null : damageType;
        if (com.vttcaseiro.model.MapEffect.BOLT.equals(kind) && from != null) {
            double[] o = com.vttcaseiro.service.ZoneRules.center(s, from, from.getX(), from.getY());
            showMapEffect(com.vttcaseiro.model.MapEffect.bolt(o[0], o[1], c[0], c[1], r, type));
        } else if (com.vttcaseiro.model.MapEffect.GLOW.equals(kind)) {
            showMapEffect(com.vttcaseiro.model.MapEffect.glow(c[0], c[1], r, type));
        } else {
            showMapEffect(com.vttcaseiro.model.MapEffect.burst(c[0], c[1], r, type));
        }
    }

    /** Explosao onde a area de magia foi solta (cone e linha: no meio do caminho). */
    private void areaEffect(String shape, double sizePx, String damageType) {
        double[] p = mapView.lastArmedPoint();
        if (p == null) return;
        double[] o = mapView.lastArmedOrigin();
        String type = damageType == null || damageType.isBlank() ? null : damageType;
        if (("Cone".equals(shape) || "Linha".equals(shape)) && o != null) {
            double dx = p[0] - o[0], dy = p[1] - o[1], len = Math.hypot(dx, dy);
            double ux = len < 1 ? 1 : dx / len, uy = len < 1 ? 0 : dy / len;
            double half = sizePx / 2;
            showMapEffect(com.vttcaseiro.model.MapEffect.bolt(o[0], o[1], o[0] + ux * sizePx, o[1] + uy * sizePx,
                    "Cone".equals(shape) ? half : Math.max(20, half / 3), type));
        } else {
            showMapEffect(com.vttcaseiro.model.MapEffect.burst(p[0], p[1], "Cubo".equals(shape) ? sizePx * 0.7 : sizePx, type));
        }
    }

    private String lastTurnId;

    /** Turno novo: com "Levar a tela ate quem esta na vez" ligado, a vista vai ate o token (se eu o vejo). */
    private void followTurn() {
        com.vttcaseiro.model.Encounter fight = sceneService.getScene().getEncounter();
        String now = fight != null && fight.isActive() ? fight.getCurrentTokenId() : null;
        if (java.util.Objects.equals(now, lastTurnId)) return;
        lastTurnId = now;
        if (now == null || !com.vttcaseiro.app.AppSettings.getBool("seguirVez", false)) return;
        sceneService.findToken(now).ifPresent(t -> {
            SceneModel s = sceneService.getScene();
            if (s.floorOf(t) != mapView.getViewFloor()) return;
            double cell = Math.max(10, s.getGrid().getCellSize());
            mapView.centerOn(t.getX() + cell * t.getWidthCells() / 2.0, t.getY() + cell * t.getHeightCells() / 2.0, true);
        });
    }

    /** Escolher quem {@code token} segue: os outros tokens da cena que eu vejo, no mesmo andar. */
    private void showFollowDialog(TokenModel token) {
        SceneModel scene = sceneService.getScene();
        boolean gm = !networkService.isConnected() || networkService.isGm();
        java.util.Map<String, TokenModel> byLabel = new java.util.LinkedHashMap<>();
        for (TokenModel t : scene.getTokens()) {
            if (t == token || (!gm && t.isHiddenFromPlayers()) || scene.floorOf(t) != scene.floorOf(token)) continue;
            if (com.vttcaseiro.service.FollowRules.wouldLoop(scene, token, t.getId())) continue;
            String label = t.getName() == null || t.getName().isBlank() ? "Token" : t.getName().strip();
            String unique = label;
            for (int n = 2; byLabel.containsKey(unique); n++) unique = label + " (" + n + ")";
            byLabel.put(unique, t);
        }
        if (byLabel.isEmpty()) {
            showError("Não há outro token neste andar pra " + token.getName() + " seguir.");
            return;
        }
        List<String> names = new ArrayList<>(byLabel.keySet());
        ChoiceDialog<String> dialog = new ChoiceDialog<>(names.get(0), names);
        dialog.setTitle("Seguir: " + token.getName());
        dialog.setHeaderText(null);
        dialog.setContentText(token.getName() + " anda junto com:");
        dialog.showAndWait().ifPresent(name -> tokenActions.follow(token, byLabel.get(name).getId()));
    }

    /** Ficha de monstro com rolagens. {@code token} (pode ser null, aberta
     * pela lista) da o nome e as condicoes que mudam as rolagens. */
    void openMobView(MobSheet mob, TokenModel token) {
        if (networkService.isConnected() && !networkService.isGm() && mob.isHiddenFromPlayers()
                && (token == null || !table.canControl(token))) {
            masterOnly("abre a ficha desse monstro");
            return;
        }
        if (mob.usesTemplate()) {
            templatesUi.openTemplateMob(mob, token);
            return;
        }
        String name = token != null && token.getName() != null ? token.getName() : mob.getName();
        new MobSheetView(mob, name, mobActionsFor(mob, token), trait -> onMobTraitClicked(mob, trait)).show();
    }

    /** Rolagens da ficha de monstro (acerto contra os alvos, critico, dano), pela janela ou pela barra do token. */
    private MobSheetView.Actions mobActionsFor(MobSheet mob, TokenModel token) {
        String name = token != null && token.getName() != null ? token.getName() : mob.getName();
        String mobKey = "mob:" + (token != null ? token.getId() : mob.getId());
        return new MobSheetView.Actions() {
            @Override
            public void rollD20(String label, int modifier, com.vttcaseiro.character.RollKind kind,
                                com.vttcaseiro.character.Ability ability, com.vttcaseiro.character.RollMode chosen,
                                boolean hidden) {
                var adj = com.vttcaseiro.character.CombatRules.rollAdjustment(
                        token == null ? List.of() : token.getConditions(), 0, kind, ability, chosen,
                        token == null ? List.of() : token.getEffects(), com.vttcaseiro.character.CombatRules::rollDice);
                rollD20WithAdjustment(label, modifier, adj, hidden,
                        kind == com.vttcaseiro.character.RollKind.ATTACK ? resolveAgainstTargets(mobKey, name) : null);
            }

            @Override
            public void followUp(String attackLabel, String damageLabel, String expression) {
                registerFollowUp(attackLabel, damageLabel, expression, this::roll);
            }

            @Override
            public void attack(String attackLabel, int bonus, String damageLabel, String damageExpression,
                               com.vttcaseiro.character.RollMode chosen, boolean hidden) {
                int cut = attackLabel.indexOf("Ataque: ");
                String traitName = cut < 0 ? "" : attackLabel.substring(cut + 8);
                List<String> rangeDis = rangeCheck(token, traitName, mobTraitText(mob, traitName), name);
                var adj = com.vttcaseiro.character.CombatRules.rollAdjustment(
                        token == null ? List.of() : token.getConditions(), 0, com.vttcaseiro.character.RollKind.ATTACK,
                        null, chosen, token == null ? List.of() : token.getEffects(), com.vttcaseiro.character.CombatRules::rollDice,
                        rangeDis);
                java.util.function.Consumer<RollResult> againstTargets = resolveAgainstTargets(mobKey, name);
                rollD20WithAdjustment(attackLabel, bonus, adj, hidden, r -> {
                    if (againstTargets != null) againstTargets.accept(r);
                    if (r.isCriticalFail()) {
                        announce(name + ": falha crítica -- sem dano.");
                        return;
                    }
                    if (damageExpression == null) return;
                    if (r.isCriticalHit()) {
                        roll(damageLabel.replace("Dano:", "Dano CRÍTICO:"), DiceRoller.doubleDice(damageExpression), hidden);
                    } else {
                        roll(damageLabel, damageExpression, hidden);
                    }
                });
            }

            @Override
            public void attack(com.vttcaseiro.character.Attack attack, com.vttcaseiro.character.RollMode chosen, boolean hidden) {
                List<String> effects = token == null ? List.of() : token.getEffects();
                var bonus = attack.attackBonus();
                if (bonus.isEmpty()) {
                    // CD de salvaguarda (sem acerto): so o dano
                    com.vttcaseiro.service.CombatFlow.rollAttackDamage(table, roller, mobKey, name, attack, false, hidden, effects);
                    return;
                }
                List<String> rangeDis = rangeCheck(token, attack.getName(), attack.getNotes() + " " + attack.getAttackBonusOrDc(), name);
                var adj = com.vttcaseiro.character.CombatRules.rollAdjustment(
                        token == null ? List.of() : token.getConditions(), 0, com.vttcaseiro.character.RollKind.ATTACK,
                        null, chosen, effects, com.vttcaseiro.character.CombatRules::rollDice, rangeDis);
                java.util.function.Consumer<RollResult> againstTargets = resolveAgainstTargets(mobKey, name);
                rollD20WithAdjustment(name + " - Ataque: " + attack.getName(), bonus.getAsInt(), adj, hidden, r -> {
                    if (againstTargets != null) againstTargets.accept(r);
                    if (r.isCriticalFail()) {
                        announce(name + ": falha crítica com " + attack.getName() + " -- sem dano.");
                        return;
                    }
                    // critico: os dados de todos os danos em dobro; cada tipo cai com a resistencia dele
                    com.vttcaseiro.service.CombatFlow.rollAttackDamage(table, roller, mobKey, name, attack,
                            r.isCriticalHit(), hidden, effects);
                });
            }

            @Override
            public void damage(com.vttcaseiro.character.Attack attack, boolean critical, boolean hidden) {
                com.vttcaseiro.service.CombatFlow.rollAttackDamage(table, roller, mobKey, name, attack, critical, hidden,
                        token == null ? List.of() : token.getEffects());
            }

            @Override
            public void rollInitiative() {
                if (token != null) tokenActions.rollInitiative(token);
                else rollD20(name + " - Iniciativa", MobSheet.abilityModifier(mob.getDexterity()),
                        com.vttcaseiro.character.RollKind.INITIATIVE, com.vttcaseiro.character.Ability.DEXTERITY,
                        com.vttcaseiro.character.RollMode.NORMAL, true);
            }

            @Override
            public String hpText() {
                if (token == null || token.getCurrentHp() == null) return null;
                return token.getCurrentHp() + (token.getMaxHp() == null ? "" : " / " + token.getMaxHp())
                        + (token.getTempHp() == null ? "" : " (+" + token.getTempHp() + ")");
            }

            @Override
            public void changeImage() {
                if (token != null) tokenActions.changeImage(token);
                else showError("Abra a ficha pelo token no mapa pra trocar a imagem dele.");
            }

            @Override
            public void roll(String label, String expression, boolean hidden) {
                rollFromSource(mobKey, label, withDamageBonus(label, expression,
                        token == null ? List.of() : token.getEffects()), hidden);
            }

            @Override
            public void chat(String text) {
                announce(text);
            }
        };
    }

    /** d20 com vantagem/desvantagem/exaustao ja decididas pelas regras. */
    private void rollD20WithAdjustment(String baseLabel, int modifier, com.vttcaseiro.character.RollAdjustment adj,
                                       boolean hidden) {
        rollD20WithAdjustment(baseLabel, modifier, adj, hidden, null);
    }

    /** Rolagens que esperam o resultado (ataque contra alvos, dano nos acertados).
     * Pela rede quem rola e o servidor: guarda o "depois" ate a rolagem voltar. */
    private final java.util.Map<String, java.util.ArrayDeque<java.util.function.Consumer<RollResult>>> pendingRolls =
            new java.util.HashMap<>();

    private void expectRoll(String label, java.util.function.Consumer<RollResult> after) {
        if (after != null) pendingRolls.computeIfAbsent(label, k -> new java.util.ArrayDeque<>()).add(after);
    }

    private void rollD20WithAdjustment(String baseLabel, int modifier, com.vttcaseiro.character.RollAdjustment adj,
                                       boolean hidden, java.util.function.Consumer<RollResult> after) {
        int finalMod = modifier + adj.modifierDelta();
        String modeText = adj.mode() == com.vttcaseiro.character.RollMode.NORMAL ? "" : " (" + adj.mode().labelPt() + ")";
        String title = baseLabel + modeText + adj.notesText() + (adj.autoFail() ? " -- FALHA AUTOMÁTICA" : "");
        String mode = switch (adj.mode()) {
            case ADVANTAGE -> "advantage";
            case DISADVANTAGE -> "disadvantage";
            case NORMAL -> "normal";
        };
        if (rollsOverNetwork()) {
            expectRoll(title, after);
            sendModeRoll(title, d20Expression(finalMod), mode, finalMod, hidden);
            return;
        }
        RollResult result = switch (adj.mode()) {
            case ADVANTAGE -> DiceRoller.rollWithAdvantage(finalMod);
            case DISADVANTAGE -> DiceRoller.rollWithDisadvantage(finalMod);
            case NORMAL -> rollOrZero(d20Expression(finalMod));
        };
        addLocalRoll(title, result, hidden);
        if (after != null) after.accept(result);
    }

    /** Mensagem pro chat de todo mundo (ou so local, offline). */
    void announce(String text) {
        if (networkService.isConnected()) {
            networkService.sendChat(text);
        } else {
            logEntries.add(LogEntry.chat(networkService.getPlayerName(), com.vttcaseiro.dice.InlineRolls.expand(text)));
        }
    }

    private static RollResult rollOrZero(String expression) {
        try {
            return DiceRoller.roll(expression);
        } catch (DiceException ex) {
            return new RollResult(0, expression + " inválido");
        }
    }

    /** Abre a janela da ficha (ou traz pra frente se ja estiver aberta). */
    void openSheetView(CharacterSheet sheet) {
        lastOpenedCharacter = sheet;
        if (sheet.usesTemplate()) {
            templatesUi.openTemplateCharacter(sheet);
            return;
        }
        CharacterSheetView existing = openSheetViews.get(sheet.getId());
        if (existing != null) {
            if (existing.getSheet() != sheet) existing.reload(sheet);
            existing.toFront();
            return;
        }
        CharacterSheetView view = new CharacterSheetView(sheet, sheetActions, imageAssetService);
        view.setOnClosed(() -> openSheetViews.remove(sheet.getId()));
        openSheetViews.put(sheet.getId(), view);
        view.show();
    }

    // ==================================================================
    // Construcao da tela
    // ==================================================================

    private HBox buildTopBar() {
        HBox bar = new HBox(10);
        bar.getStyleClass().add("top-bar");
        bar.setAlignment(Pos.CENTER_LEFT);

        Label brand = new Label("Customizr", com.vttcaseiro.view.Icons.logo(24));
        brand.setGraphicTextGap(8);
        brand.getStyleClass().add("top-bar-brand");
        Label sep = new Label("/");
        sep.getStyleClass().add("top-bar-sep");
        Label title = new Label(mesaService.getName());
        title.getStyleClass().add("top-bar-title");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        sceneStrip.getStyleClass().add("scene-strip");
        sceneStrip.setAlignment(Pos.CENTER_LEFT);
        playersStrip.getStyleClass().add("players-strip");
        playersStrip.setAlignment(Pos.CENTER);
        refreshSceneStrip();
        refreshPlayersStrip();
        networkService.getOnlinePlayers().addListener((javafx.collections.ListChangeListener<String>) c ->
                Platform.runLater(this::refreshPlayersStrip));
        networkService.statusProperty().addListener((o, a, b) -> Platform.runLater(() -> {
            refreshSceneStrip();
            refreshPlayersStrip();
        }));

        Button hint = new Button("Atalhos (F1)");
        hint.getStyleClass().add("button-flat");
        hint.setStyle("-fx-font-size: 12px;");
        hint.setOnAction(e -> showShortcuts());
        hint.setTooltip(new Tooltip("Alt+clique = ping, Ctrl+Z desfaz, Shift+arrastar = selecionar varios..."));

        netStatusLabel = new Label();
        netStatusLabel.textProperty().bind(networkService.statusProperty());
        netStatusLabel.getStyleClass().add("status-pill");
        Runnable paintStatus = () -> {
            String st = networkService.statusProperty().get();
            boolean online = st != null && !st.startsWith("Offline");
            netStatusLabel.getStyleClass().remove("status-pill-online");
            if (online) netStatusLabel.getStyleClass().add("status-pill-online");
        };
        networkService.statusProperty().addListener((o, a, b) -> Platform.runLater(paintStatus));
        paintStatus.run();

        connectionButton = new Button("Conectar", com.vttcaseiro.view.Icons.icon("network", 14));
        connectionButton.getStyleClass().add("button-flat");
        connectionButton.setOnAction(e -> onConnectionButton());
        networkService.statusProperty().addListener((o, a, b) -> Platform.runLater(this::refreshConnectionButton));
        refreshConnectionButton();
        // janela estreita: quem encolhe e o texto do status (a dica mostra inteiro), nunca este botao nem a engrenagem
        connectionButton.setMinWidth(Region.USE_PREF_SIZE);
        netStatusLabel.setMinWidth(70);
        netStatusLabel.setMaxWidth(190);

        netStatusLabel.setCursor(javafx.scene.Cursor.HAND);
        Tooltip statusTip = new Tooltip();
        statusTip.textProperty().bind(networkService.statusProperty().concat(". Clique: hospedar, senhas e quem está conectado"));
        netStatusLabel.setTooltip(statusTip);
        netStatusLabel.setOnMouseClicked(e -> openPanel("Rede"));
        hint.setText("?");
        hint.setTooltip(new Tooltip("Atalhos (F1)"));
        returnSceneButton = new Button();
        returnSceneButton.getStyleClass().add("button-primary");
        returnSceneButton.setTooltip(new Tooltip("Volta todo mundo pra cena de antes do \"Mostrar rapidinho\""));
        returnSceneButton.setOnAction(e -> {
            String back = sceneToReturnTo;
            sceneToReturnTo = null;
            refreshReturnButton();
            if (back != null) onOpenMapFromMesa(back);
        });
        refreshReturnButton();
        Button gear = new Button("⚙");
        gear.getStyleClass().add("button-flat");
        gear.setStyle("-fx-font-size: 15px;");
        gear.setMinWidth(Region.USE_PREF_SIZE);
        gear.setTooltip(new Tooltip("Configurações: tema, backup e cópias automáticas"));
        gear.setOnAction(e -> showMesaSettings());
        Button campaignButton = new Button("Campanha", com.vttcaseiro.view.Icons.icon("journal", 14));
        campaignButton.getStyleClass().add("button-flat");
        campaignButton.setTooltip(new Tooltip("Gerenciador de campanha: jogadores (XP, ouro), calendário e clima, PdMs, "
                + "aventuras, sessões e anotações. O que você marcar como visível os jogadores veem."));
        campaignButton.setOnAction(e -> openCampaign());
        Button boardButton = new Button("Pistas", com.vttcaseiro.view.Icons.icon("pin", 14));
        boardButton.getStyleClass().add("button-flat");
        boardButton.setTooltip(new Tooltip("Quadro de investigação do grupo: pistas pregadas num mural e ligadas por fios. "
                + "Todos os jogadores mexem; o mestre vê."));
        boardButton.setOnAction(e -> boardUi.show());
        Button pauseButton = new Button("Pausa");
        pauseButton.setId("pauseButton");
        pauseButton.getStyleClass().add("button-flat");
        pauseButton.setTooltip(new Tooltip("Pedir uma pausa sem mostrar quem pediu, e os limites da mesa."));
        javafx.scene.control.MenuItem askPause = new javafx.scene.control.MenuItem("Pedir pausa (sem mostrar quem)");
        askPause.setOnAction(e -> requestPause());
        javafx.scene.control.MenuItem limitsItem = new javafx.scene.control.MenuItem("Limites da mesa...");
        limitsItem.setOnAction(e -> openLimits());
        javafx.scene.control.MenuItem callAllItem = new javafx.scene.control.MenuItem("Chamar todos (som e aviso na tela de cada um)");
        callAllItem.setOnAction(e -> networkService.sendCallAll());
        javafx.scene.control.MenuItem chatLockItem = new javafx.scene.control.MenuItem();
        chatLockItem.setOnAction(e -> networkService.sendChatLock(!networkService.isChatLocked()));
        javafx.scene.control.ContextMenu pauseMenu = new javafx.scene.control.ContextMenu(askPause, limitsItem,
                new javafx.scene.control.SeparatorMenuItem(), callAllItem, chatLockItem);
        pauseMenu.setOnShowing(e -> {
            boolean gmHere = networkService.isGm() && networkService.isConnected();
            callAllItem.setVisible(gmHere);
            chatLockItem.setVisible(gmHere);
            pauseMenu.getItems().get(2).setVisible(gmHere);
            chatLockItem.setText(networkService.isChatLocked() ? "Liberar o chat dos jogadores"
                    : "Silenciar o chat dos jogadores (rolagens e sussurros continuam)");
        });
        pauseButton.setOnAction(e -> pauseMenu.show(pauseButton, javafx.geometry.Side.BOTTOM, 0, 4));
        networkService.statusProperty().addListener((o, a, b) -> Platform.runLater(() -> {
            if (!networkService.isConnected()) { // ao voltar, o servidor diz como esta
                showTablePause(false);
                applyChatLock(false);
                showStory(null);
            }
            if (safetyView != null) safetyView.refresh();
        }));
        Button tvButton = new Button("TV", com.vttcaseiro.view.Icons.icon("image", 14));
        tvButton.getStyleClass().add("button-flat");
        tvButton.setTooltip(new Tooltip("Tela da mesa pra TV ou segundo monitor (jogo presencial): mostra o mapa como os "
                + "jogadores veem e segue a sua câmera. Clique duplo nela = tela cheia."));
        tvButton.setOnAction(e -> openTvWindow());
        Runnable tvByRole = () -> {
            boolean show = networkService.isGm();
            tvButton.setVisible(show);
            tvButton.setManaged(show);
        };
        networkService.statusProperty().addListener((o, a, b) -> Platform.runLater(tvByRole));
        tvByRole.run();
        // aviso de versao nova (aparece so quando o GitHub tem um programa mais novo que este)
        Button updateButton = new Button("Versão nova", com.vttcaseiro.view.Icons.icon("download", 14));
        updateButton.getStyleClass().add("button-primary");
        updateButton.setVisible(false);
        updateButton.setManaged(false);
        updateUi.checkForUpdate(updateButton);
        Button searchButton = new Button("Procurar", com.vttcaseiro.view.Icons.icon("search", 14));
        searchButton.getStyleClass().add("button-flat");
        searchButton.setTooltip(new Tooltip("Procura em tudo: fichas, monstros, cenas, lugares do mapa, Diário, Campanha e "
                + "compêndio (Ctrl+K)"));
        searchButton.setOnAction(e -> showGlobalSearch());
        Button myTokenButton = new Button("◎");
        myTokenButton.getStyleClass().add("button-flat");
        myTokenButton.setMinWidth(Region.USE_PREF_SIZE);
        myTokenButton.setTooltip(new Tooltip("Ir até o meu token (tecla " + Keybindings.label(Keybindings.comboFor("mytoken"))
                + " com o mapa em foco). Clicar de novo vai pro próximo, se tiver mais de um."));
        myTokenButton.setOnAction(e -> goToMyToken());
        Button leaveButton = new Button("Sair da mesa");
        leaveButton.setId("leaveMesaButton");
        leaveButton.getStyleClass().add("button-flat");
        leaveButton.setMinWidth(Region.USE_PREF_SIZE);
        leaveButton.setTooltip(new Tooltip("Grava tudo, sai desta mesa (desconecta, se estiver online) e volta pra tela de "
                + "escolher mesa, sem fechar o programa."));
        leaveButton.setOnAction(e -> leaveMesa());
        bar.getChildren().addAll(brand, sep, title, sceneStrip, spacer, updateButton, searchButton, myTokenButton, returnSceneButton, tvButton, pauseButton,
                playersStrip, hint, campaignButton, boardButton, gear, connectionButton, netStatusLabel, leaveButton);
        return bar;
    }

    // ==================================================================
    // Pins: pontos de informacao e atalhos pra outras cenas
    // ==================================================================

    // ==================================================================
    // Objetos soltos no mapa
    // ==================================================================

    private void onAddObjectFromFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Imagem do objeto");
        chooser.getExtensionFilters().add(com.vttcaseiro.view.ImageFiles.filter());
        List<File> files = com.vttcaseiro.view.ImagePicker.openMultiple(chooser, stage);
        if (files == null) return;
        for (File f : files) {
            Optional<String> asset = importIntoAssetStoreOrWarn(f);
            asset.ifPresent(this::addObjectFromAsset);
        }
    }

    /**
     * Imagem no efeito de area: cobre a area desenhada (circulo, cone, linha, cubo) com uma imagem, girada na direcao
     * do cone/linha. Vira um objeto do mapa (sincroniza, anima GIF, apaga/move pelo modo Editar objetos).
     */
    private void onEffectImage() {
        Optional<double[]> box = mapView.effectPlacement();
        if (box.isEmpty()) {
            showError("Desenhe a área primeiro: ligue \"Área\", escolha a forma e arraste no mapa.");
            return;
        }
        if (!networkService.isGm()) {
            showError("Só o mestre põe imagem nos efeitos (ela vira um objeto do mapa).");
            return;
        }
        String shape = mapView.lastTemplateShape();
        ChoiceDialog<String> from = new ChoiceDialog<>("Arquivo do computador", "Arquivo do computador", "Galeria da mesa");
        from.setTitle("Imagem no efeito (" + shape + ")");
        from.setHeaderText("JPG, JPEG, PNG ou GIF (animado continua animado).");
        from.setContentText("De onde vem a imagem?");
        Optional<String> choice = from.showAndWait();
        if (choice.isEmpty()) return;
        java.util.function.Consumer<String> place = assetId -> {
            double[] b = box.get();
            com.vttcaseiro.model.MapObject o = new com.vttcaseiro.model.MapObject(assetId, b[0], b[1], b[2], b[3]);
            o.setRotation(b[4]);
            o.setName("Efeito: " + shape);
            o.setFloor(sceneService.getViewFloor());
            if (table.addObject(o)) {
                pushUndo(new UndoAction("Efeito", () -> table.removeObject(o)));
                mapView.clearTemplate();
            }
        };
        if (choice.get().startsWith("Galeria")) {
            new com.vttcaseiro.view.ImageGalleryView(imageAssetService, place::accept).show();
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Imagem do efeito");
        chooser.getExtensionFilters().add(com.vttcaseiro.view.ImageFiles.filter());
        File file = com.vttcaseiro.view.ImagePicker.open(chooser, stage);
        if (file != null) importIntoAssetStoreOrWarn(file).ifPresent(place);
    }

    /**
     * Dialogo da luz fixa: nome e fonte (presets do Livro do Jogador 2024) ou luz plena + penumbra na mao.
     * Devolve false se cancelou.
     */
    private boolean lightDialog(com.vttcaseiro.model.MapLight light, boolean isNew) {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle(isNew ? "Nova luz no mapa" : "Luz: " + light.getName());
        dialog.setHeaderText("Luz plena e penumbra em pés (regras do 5.5e).");
        TextField name = new TextField(light.getName());
        javafx.scene.control.Spinner<Integer> bright = new javafx.scene.control.Spinner<>(0, 1000, light.getBrightFeet(), 5);
        javafx.scene.control.Spinner<Integer> dim = new javafx.scene.control.Spinner<>(0, 1000, light.getDimFeet(), 5);
        bright.setEditable(true);
        dim.setEditable(true);
        ComboBox<String> preset = new ComboBox<>();
        Object[][] presets = {{"Vela", 5, 5}, {"Tocha", 20, 20}, {"Lâmpada", 15, 30}, {"Lanterna coberta", 30, 30},
                {"Fogueira", 20, 20}, {"Braseiro", 10, 10}, {"Lustre / candelabro", 20, 20}, {"Chama Contínua", 20, 20},
                {"Luz do Dia (magia)", 60, 60}, {"Vitral / claraboia", 30, 30}};
        preset.getItems().add("(escolher)");
        for (Object[] o : presets) preset.getItems().add(o[0] + " (" + o[1] + "/" + o[2] + ")");
        preset.setValue("(escolher)");
        preset.setOnAction(e -> {
            int i = preset.getSelectionModel().getSelectedIndex() - 1;
            if (i < 0) return;
            name.setText((String) presets[i][0]);
            bright.getValueFactory().setValue((Integer) presets[i][1]);
            dim.getValueFactory().setValue((Integer) presets[i][2]);
        });
        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        grid.addRow(0, new Label("Fonte"), preset);
        grid.addRow(1, new Label("Nome"), name);
        grid.addRow(2, new Label("Luz plena (pés)"), bright);
        grid.addRow(3, new Label("Penumbra além dela (pés)"), dim);
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        if (dialog.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return false;
        bright.increment(0);
        dim.increment(0);
        light.setName(name.getText());
        light.setBrightFeet(bright.getValue());
        light.setDimFeet(dim.getValue());
        return true;
    }

    /** Poe um objeto com essa imagem no centro da tela (lado maior = 2 casas) e liga o modo de edicao. */
    /** Outra imagem num objeto ou efeito: o lugar, o tamanho e o giro continuam. */
    void onChangeObjectImage(com.vttcaseiro.model.MapObject o) {
        chooseImage("Nova imagem" + (o.getName().isBlank() ? "" : " de " + o.getName()), id -> {
            String old = o.getAssetId();
            setObjectImage(o.getId(), id);
            pushUndo(new UndoAction("Trocar a imagem", () -> setObjectImage(o.getId(), old)));
        });
    }

    private void setObjectImage(String objectId, String assetId) {
        // pelo id: a lista pode ter sido trocada (pela rede) enquanto a pessoa escolhia
        sceneService.getScene().findObject(objectId).ifPresent(live -> {
            live.setAssetId(assetId);
            table.updateObject(live);
        });
    }

    private void addObjectFromAsset(String assetId) {
        double cell = Math.max(10, sceneService.getScene().getGrid().getCellSize());
        double w = 2 * cell, h = 2 * cell;
        try {
            com.vttcaseiro.view.SafeImage.Loaded l = com.vttcaseiro.view.SafeImage.read(imageAssetService.readBytes(assetId), 2048, 2048L * 2048L);
            javafx.scene.image.Image img = l == null ? null : l.image();
            if (img != null && img.getWidth() > 0 && img.getHeight() > 0) {
                double f = 2 * cell / Math.max(img.getWidth(), img.getHeight());
                w = img.getWidth() * f;
                h = img.getHeight() * f;
            }
        } catch (IOException ignored) {
            // fica 2x2 casas
        }
        javafx.geometry.Point2D p = mapView.suggestTokenPosition(0);
        com.vttcaseiro.model.MapObject o = new com.vttcaseiro.model.MapObject(assetId, p.getX(), p.getY(), w, h);
        o.setFloor(sceneService.getViewFloor());
        if (table.addObject(o)) {
            pushUndo(new UndoAction("Objeto", () -> table.removeObject(o)));
            if (!objectEditMode) {
                objectEditMode = true;
                mapView.setObjectEditing(true);
                logEntries.add(LogEntry.system("Modo \"Editar objetos\" ligado: arraste o objeto, Ctrl+roda muda o "
                        + "tamanho, Shift+roda gira. Desligue em Objetos > Editar objetos quando terminar."));
            }
        }
    }

    // ---------------- conectar e desconectar

    /** Botao sempre a vista, no alto: conectar, cancelar ou desconectar. */
    private Button connectionButton;
    private Button hostTableButton;
    private Button joinTableButton;

    void refreshConnectionButton() {
        if (connectionButton == null) return;
        boolean online = networkService.isConnected() && !network.connecting;
        boolean trying = network.connecting || networkService.isReconnecting();
        boolean hosting = networkService.getHostPort() > 0;
        connectionButton.setText(trying ? "Cancelar" : !online ? "Conectar" : hosting ? "Fechar mesa" : "Desconectar");
        connectionButton.setTooltip(new Tooltip(trying ? "Para de tentar conectar"
                : !online ? "Entrar numa mesa online ou abrir a sua pros jogadores"
                : hosting ? "Fecha a mesa online: todos saem. O que está nela continua salvo aqui." : "Sai desta mesa online"));
    }

    private void onConnectionButton() {
        if (network.connecting || networkService.isReconnecting()) {
            network.connecting = false;
            network.connectAttempt++; // o resultado da tentativa cancelada nao interessa mais
            networkService.disconnect();
            backHome();
            reconnectBanner.setVisible(false);
            logEntries.add(LogEntry.system("Parei de tentar conectar."));
        } else if (networkService.isConnected()) {
            boolean hosting = networkService.getHostPort() > 0;
            long others = networkService.getPlayers().stream().filter(p -> !networkService.getPlayerId().equals(p.playerId)).count();
            if (hosting && others > 0) {
                Alert ask = new Alert(Alert.AlertType.CONFIRMATION, others == 1 ? "Tem 1 pessoa na mesa. Fechar mesmo assim?"
                        : "Tem " + others + " pessoas na mesa. Fechar mesmo assim?");
                ask.initOwner(stage);
                ask.setHeaderText(null);
                if (ask.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return;
            }
            leaveTable();
            logEntries.add(LogEntry.system(hosting ? "Mesa online fechada." : "Você saiu da mesa online."));
        } else {
            javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu();
            javafx.scene.control.MenuItem join = new javafx.scene.control.MenuItem("Entrar numa mesa online...");
            join.setOnAction(e -> joinTableButton.fire());
            javafx.scene.control.MenuItem host = new javafx.scene.control.MenuItem("Abrir esta mesa pros jogadores");
            host.setOnAction(e -> hostTableButton.fire());
            javafx.scene.control.MenuItem options = new javafx.scene.control.MenuItem("Senhas e outras opções...");
            options.setOnAction(e -> openPanel("Rede"));
            menu.getItems().addAll(join, host, new javafx.scene.control.SeparatorMenuItem(), options);
            menu.show(connectionButton, javafx.geometry.Side.BOTTOM, 0, 4);
        }
        refreshConnectionButton();
    }

    // ---------------- na mesa de outra pessoa

    /** Estou na mesa de outra pessoa (conectado ou tentando voltar): campanha, grupo e cena na tela sao dela. */
    boolean visiting;
    /** A campanha que esta na tela ja e a que veio da mesa. */
    private boolean campaignFromTable;
    /** O que estava aberto aqui antes de entrar, pra devolver na saida. */
    private SceneModel homeScene;
    private String homeMapName;
    private String homeGroupMapName;
    /** Quem recebe as mensagens da conexao de agora. */
    AppGameListener tableListener;

    /** A minha mesa, guardada enquanto estou na de outra pessoa usando a copia dela (null = nao troquei de pasta). */
    private MesaRepository homeRepository;
    private MesaService homeMesaService;
    private CharacterService homeCharacterService;
    private MobService homeMobService;
    private MobImportService homeMobImportService;
    private PartyService homePartyService;

    /**
     * Jogador entrando na mesa de outra pessoa com a propria mesa aberta: fichas, monstros, cenas e grupo passam a ser
     * os da copia local daquela mesa (a mesma pasta de "Entrar numa mesa online"). Antes eles iam pra pasta da minha
     * mesa: a lista mostrava as minhas coisas misturadas com as dela, e as dela ficavam gravadas na minha.
     */
    private void useTableCopy() {
        if (homeRepository != null || networkService.isGm() || inOnlineFolder()) return;
        String where = networkService.connectedPlace();
        java.nio.file.Path base = mesaRepository.getRoot().toAbsolutePath().getParent();
        if (where == null || base == null) return;
        java.nio.file.Path copyFolder = MesaSelectorView.onlineFolder(base, where);
        if (!MesaLock.acquire(copyFolder)) {
            // a mesma mesa de la ja esta aberta em outra janela: o servidor veria o mesmo jogador duas vezes
            networkService.disconnect();
            showError("Você já está nessa mesa em outra janela do Customizr. Use aquela janela.");
            return;
        }
        try {
            MesaRepository copy = new com.vttcaseiro.library.LibraryStorage(copyFolder);
            for (CharacterSheetView view : new ArrayList<>(openSheetViews.values())) view.close(); // grava as minhas
            homeRepository = mesaRepository;
            homeMesaService = mesaService;
            homeCharacterService = characterService;
            homeMobService = mobService;
            homeMobImportService = mobImportService;
            homePartyService = partyService;
            switchStorage(copy, new MesaService(copy), new CharacterService(copy), new MobService(copy), new PartyService(copy));
        } catch (IOException ex) {
            MesaLock.release(copyFolder);
            logEntries.add(LogEntry.error("Não deu pra separar a mesa de lá da sua (as listas podem misturar): " + ex.getMessage()));
        }
    }

    /** Saiu da mesa de outra pessoa: as listas voltam a ser as da minha mesa. */
    private void leaveTableCopy() {
        if (homeRepository == null) return;
        for (CharacterSheetView view : new ArrayList<>(openSheetViews.values())) view.close(); // grava na copia de la
        MesaRepository home = homeRepository;
        MesaLock.release(mesaRepository.getRoot());
        homeRepository = null;
        mobImportService = homeMobImportService;
        switchStorage(home, homeMesaService, homeCharacterService, homeMobService, homePartyService);
    }

    private void switchStorage(MesaRepository repo, MesaService maps, CharacterService sheets, MobService mobs, PartyService party) {
        mesaRepository = repo;
        mesaService = maps;
        characterService = sheets;
        mobService = mobs;
        if (homeRepository != null) mobImportService = new MobImportService(repo, mobs);
        partyService = party;
        table.setCharacters(sheets);
        refreshCharacterList();
        refreshMobList();
        if (mobCountLabel != null) mobCountLabel.setText(mobService.list().size() + " monstro(s) nesta mesa.");
        refreshMapList();
        partyUi.refreshPartyMemberList();
        partyUi.refreshPartyInventoryList();
    }

    /** Da pra gravar cena, grupo e campanha nesta pasta? (na mesa de outra pessoa, so se a pasta for a copia dela) */
    boolean savesHere() {
        return !visiting || inOnlineFolder();
    }

    /** Entrou na mesa de outra pessoa: guarda o que e meu antes de chegar o que e dela. */
    private void arriveAtTable() {
        if (visiting) return; // so reconectou
        if (campaignSave.getStatus() == javafx.animation.Animation.Status.RUNNING) {
            campaignSave.stop();
            saveCampaignFile();
        }
        flushSceneAutosave();
        if (campaignView != null && campaignView.isShowing()) campaignView.getStage().close();
        homeScene = sceneService.getScene();
        homeMapName = currentMapName;
        homeGroupMapName = groupMapName;
        visiting = true;
        campaignFromTable = false;
        refreshProgress();
        if (!inOnlineFolder()) {
            groupNotes.clear(); // as minhas continuam no arquivo; aqui ficam so as da mesa
            journalUi.refreshPlayerNotes();
        }
        useTableCopy();
    }

    /** Saiu da mesa de outra pessoa: volta o que estava aberto aqui. */
    void backHome() {
        if (tableListener != null && tableListener.guest) tableListener.left = true; // o que ainda chegar dela nao vale
        tableListener = null;
        if (!visiting) return;
        flushSceneAutosave(); // (so grava se a pasta for a copia da mesa online)
        pendingSceneSave = null;
        campaignSave.stop();
        if (campaignView != null && campaignView.isShowing()) campaignView.getStage().close();
        visiting = false;
        campaignFromTable = false;
        SceneModel mine = homeScene;
        homeScene = null;
        tableSceneNames = null;
        leaveTableCopy(); // antes de tudo: as listas e a pasta voltam a ser as da minha mesa
        refreshProgress(); // volta a ter (ou perde) os botoes
        if (inOnlineFolder()) return;
        campaign = com.vttcaseiro.model.Campaign.load(mesaRepository.getRoot());
        refreshProgress();
        partyService.reload();
        groupNotes.clear();
        for (com.vttcaseiro.model.Handout h : groupNotesStore.load()) groupNotes.put(h.getId(), h);
        receivedHandouts.clear();
        journalUi.refreshPlayerNotes();
        journalUi.refreshJournal();
        partyUi.refreshPartyMemberList();
        partyUi.refreshPartyInventoryList();
        refreshPartyName.run();
        currentMapName = homeMapName;
        groupMapName = homeGroupMapName;
        sideViewing = false;
        if (mapView.hasPerspective()) endViewAs();
        if (mine != null) sceneService.replaceScene(mine);
        scheduleSceneAutosave(); // o que mudei enquanto a conexao abria
        if (currentSceneLabel != null) currentSceneLabel.setText("Cena atual: "
                + (currentMapName != null ? currentMapName : sceneService.getScene().getName()));
        refreshSceneStrip();
        logEntries.add(LogEntry.system("Sua mesa voltou como estava antes de entrar na outra."));
    }

    /** Grava o grupo, se ele for desta pasta. */
    void savePartyFile() throws IOException {
        if (savesHere()) partyService.save();
    }

    void saveCampaignFile() {
        if (!savesHere()) return;
        try {
            campaign.save(mesaRepository.getRoot());
        } catch (IOException ex) {
            showError("Não deu pra salvar a campanha: " + ex.getMessage());
        }
    }

    /** Sai da mesa (ou fecha a que esta hospedada), salvando o que faltava. */
    private void leaveTable() {
        flushSceneAutosave();
        networkService.disconnect();
        backHome();
        routerPort.closeLater();
        com.vttcaseiro.view.StatusIcons.setTable(null, null);
        mapView.rebuildTokens();
    }

    /** Porta aberta no roteador (so quando o mestre marca a opcao). */
    private final com.vttcaseiro.net.PortMapper routerPort = new com.vttcaseiro.net.PortMapper();

    private void openRouterPort(Label info) {
        int port = networkService.getHostPort();
        info.setText("Falando com o roteador...");
        initiative.showNode(info, true);
        Thread t = new Thread(() -> {
            String text;
            try {
                text = routerPort.open(port).message();
            } catch (IOException ex) {
                ErrorLog.problem("Roteador: " + ex.getMessage());
                text = "Não deu pra abrir a porta " + port + ": " + ex.getMessage() + ".";
            } catch (RuntimeException ex) {
                ErrorLog.problem("Abrir a porta no roteador", ex);
                text = "Não deu pra abrir a porta " + port + " no roteador. Os detalhes ficaram no registro de erros.";
            }
            String message = text;
            boolean stillOpen = networkService.getHostPort() == port;
            if (!stillOpen) routerPort.close(); // fechou a mesa enquanto o roteador respondia
            Platform.runLater(() -> {
                info.setText(message);
                initiative.showNode(info, stillOpen);
                if (stillOpen) logEntries.add(LogEntry.system(message));
            });
        }, "roteador-abre");
        t.setDaemon(true);
        t.start();
    }

    /** O que e deste jogador (ou desta mesa, se eu hospedo) e os outros ainda nao tem. Chamar depois que tudo chegou. */
    private void shareOnJoin(java.util.Set<String> alreadyThere) {
        if (networkService.isSpectator()) return;
        String me = networkService.getPlayerId();
        if (networkService.getHostPort() > 0) {
            shareDeletedSheets(); // antes de tudo: copia velha de jogador nao traz de volta o que ja foi apagado
            // o servidor acabou de abrir e esta vazio: as fichas dos jogadores e as do grupo vao pra ele
            List<String> party = partyService.getParty().getCharacterIds();
            for (CharacterSheet s : characterService.all()) {
                boolean fromPlayer = s.getOwnerPlayerId() != null && !s.getOwnerPlayerId().equals(me);
                if (fromPlayer || party.contains(s.getId())) networkService.sendCharacterSync(s);
            }
            networkService.sendPartySync(partyService.getParty());
            shareStatusIcons();
            return;
        }
        if (inOnlineFolder()) pendingDeletes(java.util.Set::clear).forEach(networkService::sendCharacterDeleted);
        if (!networkService.isGm() && inOnlineFolder()) {
            // fichas que criei nesta mesa enquanto estava fora do ar
            for (CharacterSheet s : characterService.all()) {
                if (me.equals(s.getOwnerPlayerId()) && !alreadyThere.contains(s.getId())) networkService.sendCharacterSync(s);
            }
        }
    }

    /** Esta pasta e a copia de uma mesa online? (entrar a partir de uma campanha minha nao pode mandar as fichas dela) */
    private boolean inOnlineFolder() {
        if (cloudOwn) return true;
        java.nio.file.Path parent = mesaRepository.getRoot().toAbsolutePath().getParent();
        return parent != null && parent.getFileName() != null
                && MesaSelectorView.ONLINE_DIR.equals(parent.getFileName().toString());
    }

    /** Imagens das condicoes deste computador, pra mesa inteira ver iguais (so quem hospeda). */
    private void shareStatusIcons() {
        if (networkService.getHostPort() <= 0) return;
        java.util.Map<String, String> icons = com.vttcaseiro.view.StatusIcons.publish(mesaRepository.getImageAssetStore());
        com.vttcaseiro.view.StatusIcons.setTable(icons, mesaRepository.getImageAssetStore());
        networkService.sendStatusIcons(icons);
    }

    /** Ficha nova (criada, importada ou duplicada): na mesa online, vai na hora pro mestre. */
    void shareNewSheet(CharacterSheet sheet) {
        if (networkService.isConnected() && !networkService.isSpectator()) networkService.sendCharacterRestored(sheet);
    }

    /** Fecha as janelas desta ficha (a dela e a do modelo de PDF), se estiverem abertas. */
    void closeSheetWindows(String id) {
        if (id == null) return;
        CharacterSheetView view = openSheetViews.remove(id);
        if (view != null) view.close();
        var template = templatesUi.templateViews.remove(id);
        if (template != null) template.getStage().close();
    }

    /** Apaguei a ficha aqui: some pra mesa toda agora; com a mesa online fechada, assim que eu entrar nela. */
    /** Fichas que apaguei e o servidor ainda nao confirmou (copia atrasada de outro PC nao traz de volta). */
    final com.vttcaseiro.service.DeletingSheets deletingSheets = new com.vttcaseiro.service.DeletingSheets();

    void sheetDeletedHere(String id) {
        if (id == null) return;
        if (networkService.isConnected()) {
            if (!networkService.isSpectator()) {
                deletingSheets.mark(id);
                networkService.sendCharacterDeleted(id);
            }
        } else if (inOnlineFolder()) {
            pendingDeletes(ids -> ids.add(id));
        }
    }

    /** Fichas apagadas nesta copia da mesa online enquanto eu estava fora dela. */
    private java.util.Set<String> pendingDeletes(java.util.function.Consumer<java.util.Set<String>> change) {
        java.nio.file.Path file = mesaRepository.getRoot().resolve("fichas-apagadas-fora.txt");
        java.util.Set<String> ids = new java.util.LinkedHashSet<>();
        try {
            if (java.nio.file.Files.isRegularFile(file)) {
                for (String line : java.nio.file.Files.readAllLines(file)) if (!line.isBlank()) ids.add(line.strip());
            }
            java.util.Set<String> before = new java.util.LinkedHashSet<>(ids);
            change.accept(ids);
            if (ids.isEmpty()) java.nio.file.Files.deleteIfExists(file);
            else if (!ids.equals(before)) com.vttcaseiro.library.AtomicFiles.writeString(file, String.join("\n", ids));
            return before;
        } catch (IOException ex) {
            logEntries.add(LogEntry.error("Não deu pra guardar a lista de fichas apagadas: " + ex.getMessage()));
            return ids;
        }
    }

    /** As apagadas desta mesa (as que estao no historico e nao foram trazidas de volta) valem pra quem entrar. */
    private void shareDeletedSheets() {
        for (var d : characterService.deleted()) {
            if (d.sheet() != null && d.sheet().getId() != null) networkService.sendCharacterDeleted(d.sheet().getId());
        }
    }

    /** Monstros sao do mestre. Na mesa online, jogador so abre os que o mestre mostrou (ou do token que controla). */
    boolean masterOnly(String what) {
        if (networkService.isGm()) return true;
        showError("Só o mestre " + what + ".");
        return false;
    }

    /** Muda a grade ou o tamanho do mapa: o que esta nele acompanha, e ninguem perde o zoom nem a posicao. */
    void changeGrid(Runnable change) {
        double w = mapView.mapWidth(), h = mapView.mapHeight();
        SavedView view = savedView(w, h); // antes da mudanca: com o tamanho novo a conta sairia errada
        change.run();
        SceneModel scene = sceneService.getScene();
        if (w != mapView.mapWidth() || h != mapView.mapHeight()) {
            com.vttcaseiro.service.SceneScaler.scale(scene, w, h, mapView.mapWidth(), mapView.mapHeight());
        }
        showSameScene(scene, view);
        scheduleSceneAutosave();
        if (networkService.isConnected() && networkService.isGm()) networkService.sendSceneUpdate(scene);
    }

    /** Onde a tela estava, em fracao do mapa (vale se o tamanho mudar), e o zoom. */
    private record SavedView(double fx, double fy, double zoom) {
    }

    /** Vista que ainda vai ser devolvida (o mapa novo nao tem tamanho na tela). */
    private SavedView pendingView;
    private MapView pendingMap;

    private SavedView savedView(double w, double h) {
        // duas mudancas seguidas: a de antes da primeira (o mapa do meio nem chegou a aparecer)
        if (pendingView != null && pendingMap == mapView) return pendingView;
        double[] center = mapView.viewTarget();
        return new SavedView(w > 0 ? center[0] / w : 0.5, h > 0 ? center[1] / h : 0.5, mapView.getZoom());
    }

    /** Mostra de novo a mesma cena (mudou a imagem ou o tamanho) no mesmo pedaco do mapa e com o mesmo zoom. */
    private void showSameScene(SceneModel scene, double oldW, double oldH) {
        showSameScene(scene, savedView(oldW, oldH));
    }

    private void showSameScene(SceneModel scene, SavedView view) {
        boolean locked = mapView.isCameraLocked();
        keepViewOnce = true;
        sceneService.replaceScene(scene);
        MapView shown = mapView;
        pendingView = view;
        pendingMap = shown;
        // o mapa novo so tem tamanho depois de entrar na tela; volta na hora, sem deslizar
        whenSized(shown, () -> {
            if (mapView != shown) return;
            pendingView = null;
            pendingMap = null;
            shown.setCameraLocked(false);
            shown.applyView(view.fx() * shown.mapWidth(), view.fy() * shown.mapHeight(), view.zoom(), false);
            shown.setCameraLocked(locked);
        });
    }

    /** O proximo mapa montado nao se ajusta sozinho na tela (a vista de antes vai ser devolvida). */
    private boolean keepViewOnce;

    /** Escolhe uma imagem (arquivo, link ou galeria da mesa) e entrega o id dela. */
    private void chooseImage(String title, java.util.function.Consumer<String> chosen) {
        ChoiceDialog<String> from = new ChoiceDialog<>("Arquivo do computador", "Arquivo do computador", "Galeria da mesa");
        from.initOwner(stage);
        from.setTitle(title);
        from.setHeaderText(null);
        from.setContentText("De onde vem a imagem?");
        Optional<String> choice = from.showAndWait();
        if (choice.isEmpty()) return;
        if (choice.get().startsWith("Galeria")) {
            new ImageGalleryView(imageAssetService, chosen::accept).show();
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.getExtensionFilters().add(com.vttcaseiro.view.ImageFiles.filter());
        File file = com.vttcaseiro.view.ImagePicker.open(chooser, stage);
        if (file != null) importIntoAssetStoreOrWarn(file).ifPresent(chosen);
    }

    /** Troca a imagem do mapa desta cena; tokens, paredes, pins e o resto continuam no mesmo lugar do desenho. */
    void onChangeMapImage() {
        if (!masterOnly("troca a imagem do mapa")) return;
        SceneModel target = sceneService.getScene();
        chooseImage("Nova imagem do mapa", id -> {
            if (sceneService.getScene() != target) {
                showError("A cena mudou enquanto você escolhia. Abra a cena de novo e troque a imagem dela.");
                return;
            }
            changeMapImage(id);
        });
    }

    void changeMapImage(String assetId) {
        SceneModel scene = sceneService.getScene();
        String old = scene.getBackgroundImageAssetId();
        double w = mapView.mapWidth(), h = mapView.mapHeight();
        SavedView view = savedView(w, h);
        scene.setBackgroundImageAssetId(assetId);
        scene.setBackgroundImageData(null);
        scene.setBackgroundImagePath(null);
        showSameScene(scene, view); // le a imagem nova pra saber o tamanho dela
        double newW = mapView.mapWidth(), newH = mapView.mapHeight();
        if (w != newW || h != newH) {
            com.vttcaseiro.service.SceneScaler.scale(scene, w, h, newW, newH);
            showSameScene(scene, view);
        }
        scheduleSceneAutosave();
        if (networkService.isConnected() && networkService.isGm()) networkService.sendSceneUpdate(scene);
        logEntries.add(LogEntry.system("Imagem do mapa trocada (Ctrl+Z desfaz)."));
        if (old != null) pushUndo(new UndoAction("Trocar a imagem do mapa", () -> {
            if (sceneService.getScene() == scene) changeMapImage(old);
        }));
    }

    // ---------------- busca unica (Ctrl+K)

    /** Tudo que da pra achar agora: o que este computador tem e o que esta pessoa pode ver. */
    private List<GlobalSearch.Item> searchItems() {
        boolean gm = networkService.isGm() || !networkService.isConnected();
        List<GlobalSearch.Item> items = new ArrayList<>();
        for (com.vttcaseiro.model.MapPin p : sceneService.getScene().getPins()) {
            if (gm || !p.isHidden()) items.add(new GlobalSearch.Item(GlobalSearch.Kind.PIN, p.getTitle(),
                    p.isHidden() ? "oculto" : null, p));
        }
        if (gm) {
            String here = currentMapName != null ? currentMapName : null;
            for (String m : mesaService.listMaps()) {
                items.add(new GlobalSearch.Item(GlobalSearch.Kind.CENA, m, m.equals(here) ? "aberta agora" : null, m));
            }
        }
        int[] budget = {400}; // leituras de arquivo por busca (o resto aparece com o nome do arquivo)
        for (String c : characterService.list()) {
            items.add(new GlobalSearch.Item(GlobalSearch.Kind.FICHA, displayName("F:", c, budget), null, c));
        }
        for (String m : mobService.list()) {
            items.add(new GlobalSearch.Item(GlobalSearch.Kind.MONSTRO, displayName("M:", m, budget), null, m));
        }
        try {
            for (com.vttcaseiro.model.Handout h : handoutStore.load()) {
                items.add(new GlobalSearch.Item(GlobalSearch.Kind.DIARIO, h.getTitle(), null, h));
            }
        } catch (RuntimeException ignored) {
            // diario ilegivel: segue sem ele
        }
        if (campaign != null) {
            for (com.vttcaseiro.model.Campaign.Npc n : campaign.getNpcs()) {
                items.add(new GlobalSearch.Item(GlobalSearch.Kind.PDM, n.name, blankToNull(n.role), n));
            }
            for (com.vttcaseiro.model.Campaign.Faction f : campaign.getFactions()) {
                items.add(new GlobalSearch.Item(GlobalSearch.Kind.FACCAO, f.name, null, f));
            }
            for (com.vttcaseiro.model.Campaign.Adventure a : campaign.getAdventures()) {
                items.add(new GlobalSearch.Item(GlobalSearch.Kind.MISSAO, a.name, blankToNull(a.state), a));
            }
        }
        for (com.vttcaseiro.compendium.CompendiumEntry e : compendiumService.getCompendium().getEntries()) {
            items.add(new GlobalSearch.Item(GlobalSearch.Kind.COMPENDIO, e.getName(), compendiumTypeLabel(e.getType()), e));
        }
        return items;
    }

    private static String compendiumTypeLabel(com.vttcaseiro.compendium.CompendiumEntryType t) {
        if (t == null) return null;
        return switch (t) {
            case CLASS -> "classe";
            case SUBCLASS -> "subclasse";
            case BACKGROUND -> "antecedente";
            case SPECIES -> "espécie";
            case FEAT -> "talento";
            case ITEM -> "item";
            case SPELL -> "magia";
        };
    }

    /** Nome de verdade das fichas cujo arquivo perdeu acento/virgula ("Drag_o" -> "Dragão"), por arquivo. */
    private final java.util.Map<String, String> searchNames = new java.util.HashMap<>();

    /** O nome do arquivo ja e o nome, a nao ser que tenha "_" (letra trocada): ai le a ficha uma vez e guarda. */
    private String displayName(String prefix, String file, int[] budget) {
        if (!file.contains("_")) return file;
        String cached = searchNames.get(prefix + file);
        if (cached != null) return cached;
        if (budget[0]-- <= 0) return file;
        try {
            String n = prefix.equals("F:") ? mesaRepository.loadCharacter(file).getName() : mesaRepository.loadMob(file).getName();
            String name = n == null || n.isBlank() ? file : n;
            searchNames.put(prefix + file, name);
            return name;
        } catch (IOException | RuntimeException ex) {
            searchNames.put(prefix + file, file);
            return file;
        }
    }

    /** Nome de verdade da ficha guardada nesse arquivo (o arquivo perde acento e virgula). */
    String sheetLabel(String file) {
        return displayName("F:", file, new int[]{1});
    }

    String mobLabel(String file) {
        return displayName("M:", file, new int[]{1});
    }

    /** Janelinha no alto da mesa: digita, escolhe com as setas e Enter (ou clique) e abre a coisa. */
    private void showGlobalSearch() {
        if (stage == null || stage.getScene() == null) return;
        List<GlobalSearch.Item> all = searchItems();
        javafx.stage.Popup popup = new javafx.stage.Popup();
        popup.setAutoHide(true);
        TextField query = new TextField();
        query.setPromptText("Procurar ficha, monstro, cena, lugar, Diário, Campanha, magia, item...");
        javafx.collections.ObservableList<GlobalSearch.Item> shown = FXCollections.observableArrayList();
        ListView<GlobalSearch.Item> list = new ListView<>(shown);
        list.setPrefSize(560, 360);
        list.setPlaceholder(emptyHint("Digite pra procurar em " + all.size() + " coisas desta mesa."));
        list.setCellFactory(lv -> new ListCell<>() {
            @Override protected void updateItem(GlobalSearch.Item it, boolean empty) {
                super.updateItem(it, empty);
                if (empty || it == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                Label name = new Label(it.title());
                name.setStyle("-fx-font-weight: bold;");
                Label kind = new Label(it.kind().label + (it.detail() == null ? "" : " · " + it.detail()));
                kind.getStyleClass().add("label-muted");
                Region grow = new Region();
                HBox.setHgrow(grow, Priority.ALWAYS);
                HBox row = new HBox(8, name, grow, kind);
                row.setAlignment(Pos.CENTER_LEFT);
                setText(null);
                setGraphic(row);
            }
        });
        query.textProperty().addListener((o, a, q) -> {
            list.getSelectionModel().clearSelection();
            shown.setAll(GlobalSearch.filter(all, q, 80));
            list.setPlaceholder(emptyHint(GlobalSearch.fold(q).isEmpty() ? "Digite pra procurar em " + all.size() + " coisas desta mesa."
                    : "Nada com esse nome."));
            if (!shown.isEmpty()) list.getSelectionModel().select(0);
        });
        Runnable go = () -> {
            GlobalSearch.Item it = list.getSelectionModel().getSelectedItem();
            if (it == null && !shown.isEmpty()) it = shown.get(0);
            if (it == null) return;
            popup.hide();
            openSearchItem(it);
        };
        query.setOnAction(e -> go.run());
        query.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
            int i = list.getSelectionModel().getSelectedIndex();
            if (e.getCode() == javafx.scene.input.KeyCode.DOWN && !shown.isEmpty()) {
                list.getSelectionModel().select(Math.min(shown.size() - 1, i + 1));
                list.scrollTo(list.getSelectionModel().getSelectedIndex());
                e.consume();
            } else if (e.getCode() == javafx.scene.input.KeyCode.UP && !shown.isEmpty()) {
                list.getSelectionModel().select(Math.max(0, i - 1));
                list.scrollTo(list.getSelectionModel().getSelectedIndex());
                e.consume();
            } else if (e.getCode() == javafx.scene.input.KeyCode.ESCAPE) {
                popup.hide();
            }
        });
        list.setOnMouseClicked(e -> {
            if (list.getSelectionModel().getSelectedItem() != null) go.run();
        });
        Label tip = new Label("↑ ↓ escolhe · Enter abre · Esc fecha");
        tip.getStyleClass().add("label-muted");
        VBox box = new VBox(8, query, list, tip);
        box.setPadding(new Insets(10));
        box.setStyle("-fx-background-color: -c-surface; -fx-background-radius: 10; -fx-border-color: -c-border;"
                + " -fx-border-radius: 10; -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.55), 18, 0.2, 0, 6);");
        popup.getContent().add(box);
        double x = stage.getX() + (stage.getWidth() - 580) / 2;
        double y = stage.getY() + 70;
        popup.show(stage, x, y);
        Platform.runLater(query::requestFocus);
    }

    /** Abre o que foi achado, do mesmo jeito que a lista dele abriria. */
    private void openSearchItem(GlobalSearch.Item it) {
        try {
            switch (it.kind()) {
                case PIN -> {
                    com.vttcaseiro.model.MapPin p = (com.vttcaseiro.model.MapPin) it.payload();
                    revealPinKind(p.getKind());
                    mapView.centerOn(p.getX(), p.getY(), true);
                    javafx.animation.PauseTransition wait = new javafx.animation.PauseTransition(javafx.util.Duration.millis(400));
                    wait.setOnFinished(ev -> mapView.showPing(p.getX(), p.getY(), null));
                    wait.play();
                }
                case CENA -> {
                    String name = (String) it.payload();
                    if (!name.equals(currentMapName)) openMapFromMesa(name, false);
                }
                case FICHA -> openSheetView(characterService.open((String) it.payload()));
                case MONSTRO -> openMobView(mobService.open((String) it.payload()), null);
                case DIARIO -> {
                    com.vttcaseiro.model.Handout h = (com.vttcaseiro.model.Handout) it.payload();
                    if (journalList != null) {
                        journalList.getItems().stream().filter(x -> java.util.Objects.equals(x.getId(), h.getId())).findFirst()
                                .ifPresent(x -> journalList.getSelectionModel().select(x));
                    }
                    journalUi.openHandoutWindow(h);
                }
                case PDM -> openCampaignTab("PdMs");
                case FACCAO -> openCampaignTab("Facções");
                case MISSAO -> openCampaignTab("Missões");
                case COMPENDIO -> showCompendiumEntry((com.vttcaseiro.compendium.CompendiumEntry) it.payload());
            }
        } catch (IOException | RuntimeException ex) {
            showError("Não deu pra abrir \"" + it.title() + "\": " + ex.getMessage());
        }
    }

    private void openCampaignTab(String tab) {
        openCampaign();
        if (campaignView != null) campaignView.showTab(tab);
    }

    /**
     * Nomes que viram link no chat: magias do compendio da mesa, as condicoes (ingles e portugues), os PdMs da
     * campanha (jogador so recebe os visiveis) e, pro mestre ou sozinho, os monstros da mesa.
     */
    private List<String> chatLinkNamesCache = List.of();
    private String chatLinkNamesFor = "";
    private List<String> chatLinkMobs = List.of();
    private long chatLinkMobsAt;

    private boolean mobLinksAllowed() {
        return !networkService.isConnected() || networkService.isGm();
    }

    private List<String> chatLinkNames() {
        if (!AppSettings.getBool("chat.links", true)) return List.of();
        List<CompendiumEntry> entries = compendiumService == null ? List.of() : compendiumService.getCompendium().getEntries();
        long now = System.currentTimeMillis();
        if (mobService != null && now - chatLinkMobsAt > 10_000) { // le a pasta no maximo a cada 10 s
            chatLinkMobsAt = now;
            chatLinkMobs = mobLinksAllowed() ? List.copyOf(mobService.list()) : List.of();
        }
        List<String> npcNames = new ArrayList<>();
        for (com.vttcaseiro.model.Campaign.Npc n : campaign.getNpcs()) {
            if (n.name != null && !n.name.isBlank()) npcNames.add(n.name.strip());
        }
        String key = entries.size() + "|" + npcNames.hashCode() + "|" + chatLinkMobs.hashCode();
        if (key.equals(chatLinkNamesFor)) return chatLinkNamesCache;
        List<String> names = new ArrayList<>(npcNames);
        names.addAll(chatLinkMobs);
        for (com.vttcaseiro.model.Condition c : com.vttcaseiro.model.Condition.values()) {
            names.add(c.englishName());
            names.add(c.label());
        }
        for (CompendiumEntry e : entries) {
            if (e.getType() == CompendiumEntryType.SPELL && e.getName() != null) names.add(e.getName());
        }
        chatLinkNamesCache = List.copyOf(new java.util.LinkedHashSet<>(names));
        chatLinkNamesFor = key;
        return chatLinkNamesCache;
    }

    /** Clicou num nome no chat: condicao mostra a regra; magia abre o texto do compendio. */
    private void openChatLink(String name) {
        for (com.vttcaseiro.model.Condition c : com.vttcaseiro.model.Condition.values()) {
            if (c.englishName().equalsIgnoreCase(name) || c.label().equalsIgnoreCase(name)) {
                Alert a = new Alert(Alert.AlertType.INFORMATION);
                a.initOwner(stage);
                a.setTitle(c.title());
                a.setHeaderText(c.title());
                Label body = new Label(c.rules());
                body.setWrapText(true);
                body.setMaxWidth(420);
                a.getDialogPane().setContent(body);
                a.show();
                return;
            }
        }
        for (com.vttcaseiro.model.Campaign.Npc n : campaign.getNpcs()) {
            if (n.name != null && n.name.strip().equalsIgnoreCase(name)) {
                showNpcCard(n);
                return;
            }
        }
        if (mobService != null && mobLinksAllowed()) {
            for (String mobName : mobService.list()) {
                if (mobName.equalsIgnoreCase(name)) {
                    try {
                        openMobView(mobService.open(mobName), null);
                    } catch (IOException ex) {
                        showError("Não deu pra abrir o monstro: " + ex.getMessage());
                    }
                    return;
                }
            }
        }
        if (compendiumService == null) return;
        compendiumService.getCompendium().getEntries().stream()
                .filter(e -> e.getType() == CompendiumEntryType.SPELL && name.equalsIgnoreCase(e.getName()))
                .findFirst().ifPresent(this::showCompendiumEntry);
    }

    /** Ficha curta de um PdM da campanha (anotacao do mestre so aparece pro mestre). */
    private void showNpcCard(com.vttcaseiro.model.Campaign.Npc n) {
        StringBuilder sb = new StringBuilder();
        String head = String.join(" · ", java.util.stream.Stream.of(n.role, n.attitude, n.place, n.faction)
                .filter(s -> s != null && !s.isBlank()).toList());
        if (!head.isEmpty()) sb.append(head).append("\n\n");
        if (n.description != null && !n.description.isBlank()) sb.append(n.description.strip()).append("\n\n");
        if (n.relations != null && !n.relations.isBlank()) sb.append("Relações: ").append(n.relations.strip()).append("\n\n");
        boolean gmSees = !networkService.isConnected() || networkService.isGm();
        if (gmSees && n.gmNotes != null && !n.gmNotes.isBlank()) sb.append("Só o mestre: ").append(n.gmNotes.strip());
        Alert a = new Alert(Alert.AlertType.INFORMATION);
        a.initOwner(stage);
        a.setTitle(n.name);
        a.setHeaderText(n.name);
        Label body = new Label(sb.length() == 0 ? "Sem anotações ainda." : sb.toString().strip());
        body.setWrapText(true);
        body.setMaxWidth(440);
        a.getDialogPane().setContent(body);
        a.show();
    }

    /** Texto de uma entrada do compendio, pra ler (magia, item, talento...). */
    private void showCompendiumEntry(com.vttcaseiro.compendium.CompendiumEntry e) {
        Stage w = new Stage();
        w.initOwner(stage);
        w.setTitle(e.getName());
        Label title = new Label(e.getName());
        title.getStyleClass().add("label-title");
        title.setWrapText(true);
        String type = compendiumTypeLabel(e.getType());
        Label sub = new Label((type == null ? "" : type) + (e.getSource() == null || e.getSource().isBlank() ? "" : " · " + e.getSource()));
        sub.getStyleClass().add("label-muted");
        javafx.scene.control.TextArea body = new javafx.scene.control.TextArea(e.getFullText() == null || e.getFullText().isBlank()
                ? e.getShortDescription() : e.getFullText());
        body.setEditable(false);
        body.setWrapText(true);
        VBox.setVgrow(body, Priority.ALWAYS);
        VBox root = new VBox(8, title, sub, body);
        root.setPadding(new Insets(14));
        Scene sc = new Scene(root, 520, 480);
        w.setScene(sc);
        Theme.apply(sc);
        w.show();
    }

    /** Botao "Procurar no mapa" (a janelinha abre ao lado dele). */
    private javafx.scene.Node mapFindAnchor;

    /**
     * Procurar no mapa: lista os pins e rotulos da cena (o jogador so os que ve) filtrando pelo nome, sem ligar pra
     * acento nem maiuscula; escolher leva a tela ate o lugar e marca com um ping (so na sua tela).
     */
    private Button pinViewBtn;

    /** Tem tipo de pin escondido: o botao fica aceso (pra ninguem achar que os pins sumiram). */
    private void refreshPinViewButton() {
        if (pinViewBtn == null) return;
        pinViewBtn.getStyleClass().remove("tool-button-active");
        if (com.vttcaseiro.view.PinView.filtering()) pinViewBtn.getStyleClass().add("tool-button-active");
    }

    private void redrawAllPins() {
        mapView.redrawPins();
        if (tvView != null) tvView.redrawPins();
        refreshPinViewButton();
    }

    /** Se esse tipo de pin esta escondido pelo filtro, mostra de novo (criou um, ou procurou um lugar assim). */
    private void revealPinKind(String kind) {
        if (com.vttcaseiro.view.PinView.shows(kind)) return;
        com.vttcaseiro.view.PinView.setShown(kind, true);
        redrawAllPins();
    }

    /** Janelinha "Pins": tamanho dos pins e dos rotulos, nomes e quais tipos aparecem (so nesta tela e na TV). */
    private void showPinView(javafx.scene.Node anchor) {
        boolean gm = networkService.isGm() || !networkService.isConnected();
        java.util.Map<String, Integer> count = new java.util.HashMap<>();
        for (com.vttcaseiro.model.MapPin p : sceneService.getScene().getPins()) {
            if (gm || !p.isHidden()) count.merge(p.getKind(), 1, Integer::sum);
        }
        Runnable scaled = () -> {
            mapView.updatePinScale();
            if (tvView != null) tvView.updatePinScale();
        };
        javafx.scene.layout.GridPane sizes = new javafx.scene.layout.GridPane();
        sizes.setHgap(8);
        sizes.setVgap(6);
        sizes.addRow(0, new Label("Pins"), percentSlider(com.vttcaseiro.view.PinView.pinScale(), v -> {
            com.vttcaseiro.view.PinView.setPinScale(v);
            scaled.run();
        }));
        sizes.addRow(1, new Label("Rótulos"), percentSlider(com.vttcaseiro.view.PinView.labelScale(), v -> {
            com.vttcaseiro.view.PinView.setLabelScale(v);
            scaled.run();
        }));
        CheckBox names = new CheckBox("Mostrar o nome embaixo dos pins");
        names.setSelected(com.vttcaseiro.view.PinView.names());
        names.setOnAction(e -> {
            com.vttcaseiro.view.PinView.setNames(names.isSelected());
            redrawAllPins();
        });

        VBox kinds = new VBox(4);
        java.util.Map<String, CheckBox> checks = new java.util.LinkedHashMap<>();
        for (String k : com.vttcaseiro.model.MapPin.KINDS) {
            int n = count.getOrDefault(k, 0);
            if (n == 0 && com.vttcaseiro.view.PinView.shows(k)) continue; // so os tipos que esta cena tem
            CheckBox cb = new CheckBox(("rotulo".equals(k) ? "Rótulo" : kindLabel(k)) + " (" + n + ")");
            cb.setGraphic(pinSwatch(k));
            cb.setSelected(com.vttcaseiro.view.PinView.shows(k));
            cb.setOnAction(e -> {
                com.vttcaseiro.view.PinView.setShown(k, cb.isSelected());
                redrawAllPins();
            });
            checks.put(k, cb);
            kinds.getChildren().add(cb);
        }
        if (checks.isEmpty()) kinds.getChildren().add(emptyHint("Esta cena não tem pins."));
        Button all = new Button("Todos");
        all.setOnAction(e -> {
            com.vttcaseiro.view.PinView.showAll(true);
            checks.values().forEach(c -> c.setSelected(true));
            redrawAllPins();
        });
        Button none = new Button("Nenhum");
        none.setOnAction(e -> {
            com.vttcaseiro.view.PinView.showAll(false);
            checks.values().forEach(c -> c.setSelected(false));
            redrawAllPins();
        });
        Label hint = new Label("Só muda a sua tela (e a TV). O filtro volta pra \"Todos\" ao reabrir o programa.");
        hint.getStyleClass().add("label-muted");
        hint.setWrapText(true);
        hint.setMaxWidth(260);
        VBox box = new VBox(8, sectionLabel("Tamanho"), sizes, names, sectionLabel("Quais aparecem"), kinds,
                new HBox(6, all, none), hint);
        if (networkService.isGm()) {
            Button lockAll = new Button("Travar todos");
            lockAll.setTooltip(new Tooltip("Nenhum pin desta cena arrasta nem é apagado sem querer"));
            lockAll.setOnAction(e -> table.lockPins(sceneService.getScene().getPins(), true));
            Button unlockAll = new Button("Destravar todos");
            unlockAll.setOnAction(e -> table.lockPins(sceneService.getScene().getPins(), false));
            box.getChildren().addAll(sectionLabel("Mover os pins desta cena"), new HBox(6, lockAll, unlockAll));
        }
        box.setPadding(new Insets(10));
        box.setStyle("-fx-background-color: -c-surface; -fx-background-radius: 8; -fx-border-color: -c-border;"
                + " -fx-border-radius: 8; -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.5), 14, 0.2, 0, 4);");
        javafx.stage.Popup popup = new javafx.stage.Popup();
        popup.setAutoHide(true);
        popup.getContent().add(box);
        javafx.geometry.Bounds b = anchor.localToScreen(anchor.getBoundsInLocal());
        popup.show(anchor, b.getMaxX() + 6, Math.max(stage.getY() + 60, b.getMinY() - 260));
    }

    /** Barra de 40% a 250% com o valor ao lado (clique duplo volta pra 100%). */
    private static javafx.scene.Node percentSlider(double value, java.util.function.DoubleConsumer onChange) {
        javafx.scene.control.Slider s = new javafx.scene.control.Slider(com.vttcaseiro.view.PinView.MIN * 100,
                com.vttcaseiro.view.PinView.MAX * 100, value * 100);
        s.setPrefWidth(160);
        Label l = new Label(Math.round(value * 100) + "%");
        l.setMinWidth(44);
        s.valueProperty().addListener((o, a, v) -> {
            l.setText(Math.round(v.doubleValue()) + "%");
            onChange.accept(v.doubleValue() / 100);
        });
        s.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) s.setValue(100);
        });
        s.setTooltip(new Tooltip("Clique duplo volta pra 100%"));
        HBox row = new HBox(8, s, l);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private void showMapFind(javafx.scene.Node anchor) {
        boolean gm = networkService.isGm() || !networkService.isConnected();
        List<com.vttcaseiro.model.MapPin> all = new ArrayList<>();
        for (com.vttcaseiro.model.MapPin p : sceneService.getScene().getPins()) if (gm || !p.isHidden()) all.add(p);
        all.sort(java.util.Comparator.comparing(p -> foldText(p.getTitle())));
        javafx.stage.Popup popup = new javafx.stage.Popup();
        popup.setAutoHide(true);
        TextField query = new TextField();
        query.setPromptText(all.isEmpty() ? "Esta cena não tem pins nem rótulos" : "Nome do lugar (" + all.size() + " nesta cena)");
        javafx.collections.transformation.FilteredList<com.vttcaseiro.model.MapPin> shown =
                new javafx.collections.transformation.FilteredList<>(FXCollections.observableArrayList(all));
        ListView<com.vttcaseiro.model.MapPin> list = new ListView<>(shown);
        list.setPrefSize(320, 300);
        list.setPlaceholder(emptyHint(all.isEmpty() ? "Nada pra procurar aqui." : "Nenhum lugar com esse nome."));
        list.setCellFactory(lv -> new ListCell<>() {
            @Override protected void updateItem(com.vttcaseiro.model.MapPin p, boolean empty) {
                super.updateItem(p, empty);
                if (empty || p == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                setText(p.getTitle() + (p.isHidden() ? "  (oculto)" : ""));
                setGraphic(pinSwatch(p.getKind()));
            }
        });
        query.textProperty().addListener((o, a, q) -> {
            String t = foldText(q);
            list.getSelectionModel().clearSelection(); // (filtrar com item escolhido estoura o indice no JavaFX)
            shown.setPredicate(p -> t.isEmpty() || foldText(p.getTitle()).contains(t));
            if (!shown.isEmpty()) list.getSelectionModel().select(0);
        });
        Runnable go = () -> {
            com.vttcaseiro.model.MapPin p = list.getSelectionModel().getSelectedItem();
            if (p == null && !shown.isEmpty()) p = shown.get(0);
            if (p == null) return;
            popup.hide();
            revealPinKind(p.getKind());
            mapView.centerOn(p.getX(), p.getY(), true);
            com.vttcaseiro.model.MapPin target = p;
            javafx.animation.PauseTransition wait = new javafx.animation.PauseTransition(javafx.util.Duration.millis(400));
            wait.setOnFinished(ev -> mapView.showPing(target.getX(), target.getY(), null));
            wait.play();
        };
        query.setOnAction(e -> go.run());
        query.setOnKeyPressed(e -> {
            if (e.getCode() == javafx.scene.input.KeyCode.DOWN) {
                list.requestFocus();
                if (list.getSelectionModel().isEmpty() && !shown.isEmpty()) list.getSelectionModel().select(0);
                e.consume();
            } else if (e.getCode() == javafx.scene.input.KeyCode.ESCAPE) {
                popup.hide();
            }
        });
        list.setOnMouseClicked(e -> {
            if (e.getClickCount() >= 1 && list.getSelectionModel().getSelectedItem() != null) go.run();
        });
        list.setOnKeyPressed(e -> {
            if (e.getCode() == javafx.scene.input.KeyCode.ENTER) go.run();
            else if (e.getCode() == javafx.scene.input.KeyCode.ESCAPE) popup.hide();
        });
        VBox box = new VBox(6, query, list);
        box.setPadding(new Insets(8));
        box.getStyleClass().add("map-find");
        box.setStyle("-fx-background-color: -c-surface; -fx-background-radius: 8; -fx-border-color: -c-border;"
                + " -fx-border-radius: 8; -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.5), 14, 0.2, 0, 4);");
        popup.getContent().add(box);
        javafx.geometry.Bounds b = anchor.localToScreen(anchor.getBoundsInLocal());
        popup.show(anchor, b.getMaxX() + 6, b.getMinY());
        Platform.runLater(query::requestFocus);
    }

    /** Texto pra comparar: sem acento, minusculo ("Árvore" e "arvore" batem). */
    static String foldText(String s) {
        if (s == null) return "";
        return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(java.util.Locale.ROOT).strip();
    }

    /** Atualiza a lista "Conectados agora" (montada na aba Rede). */
    private Runnable refreshOnlinePlayers = () -> { };
    private Runnable refreshPartyName = () -> { };

    /** Mestre tira um jogador da mesa. */
    /** Mestre faz alguem co-mestre, jogador ou espectador (o servidor guarda pras proximas vezes). */
    void onSetRole(com.vttcaseiro.net.NetMessage.PlayerInfo player, String role, String label) {
        if (player == null || !networkService.isGm() || networkService.isCoGm()) return;
        if ("mestre".equals(role)) {
            Alert ask = new Alert(Alert.AlertType.CONFIRMATION, player.name + " vai poder fazer tudo que o mestre faz: ver o "
                    + "mapa inteiro, os monstros escondidos e as fichas de todos, mexer em qualquer token e na cena. Continuar?");
            ask.initOwner(stage);
            ask.setHeaderText("Fazer " + player.name + " co-mestre?");
            if (ask.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return;
        }
        networkService.sendSetRole(player.playerId, role);
        logEntries.add(LogEntry.system(player.name + " → " + label.toLowerCase() + "."));
    }

    /** O mestre mudou o meu papel: a tela passa a mostrar o que o papel novo ve. */
    void onMyRoleChanged() {
        if (mapView.hasPerspective()) endViewAs();
        refreshModeChip();
        mapView.rebuildTokens();
        refreshOnlinePlayers.run();
        refreshPlayersStrip();
        String now = networkService.isGm() ? "co-mestre: você vê e mexe em tudo, igual ao mestre"
                : networkService.isSpectator() ? "espectador: você só assiste e conversa no chat"
                : "jogador";
        logEntries.add(LogEntry.system("O mestre mudou o seu papel. Agora você é " + now + "."));
    }

    void onKick(com.vttcaseiro.net.NetMessage.PlayerInfo player) {
        if (player == null || player.gm || !networkService.isGm()) return;
        Alert ask = new Alert(Alert.AlertType.CONFIRMATION, "Tirar " + player.name + " da mesa?");
        ask.initOwner(stage);
        ask.setHeaderText(null);
        if (ask.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isPresent()) {
            networkService.sendKick(player.playerId);
        }
    }

    /** Devolve as fichas e os tokens de um jogador que trocou de computador (ele entrou com outra identificacao). */
    private void onRecognizePlayer() {
        java.util.Set<String> online = new java.util.HashSet<>();
        java.util.Map<String, String> now = new java.util.LinkedHashMap<>();
        for (var p : networkService.getPlayers()) {
            online.add(p.playerId);
            if (!p.gm && !p.spectator) now.put(p.name + (now.containsKey(p.name) ? " (" + (now.size() + 1) + ")" : ""), p.playerId);
        }
        // quem tem ficha aqui e nao esta conectado agora
        java.util.Map<String, String> before = new java.util.LinkedHashMap<>();
        for (CharacterSheet s : characterService.all()) {
            String id = s.getOwnerPlayerId();
            if (id == null || online.contains(id) || before.containsValue(id)) continue;
            String who = s.getPlayerName() == null || s.getPlayerName().isBlank() ? "Jogador" : s.getPlayerName();
            before.put(who + ", de " + s.getName(), id);
        }
        if (now.isEmpty() || before.isEmpty()) {
            showError(now.isEmpty() ? "O jogador precisa estar conectado." : "Nenhuma ficha aqui é de alguém que esteja fora da mesa.");
            return;
        }
        ComboBox<String> who = new ComboBox<>(FXCollections.observableArrayList(now.keySet()));
        ComboBox<String> was = new ComboBox<>(FXCollections.observableArrayList(before.keySet()));
        who.getSelectionModel().select(0);
        was.getSelectionModel().select(0);
        javafx.scene.layout.GridPane g = new javafx.scene.layout.GridPane();
        g.setHgap(8);
        g.setVgap(8);
        g.addRow(0, new Label("Quem entrou agora"), who);
        g.addRow(1, new Label("É a mesma pessoa de antes"), was);
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
        d.initOwner(stage);
        d.setTitle("Reconhecer jogador");
        d.setHeaderText("Todas as fichas e tokens de antes passam pra quem entrou agora.");
        d.getDialogPane().setContent(g);
        d.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        if (d.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return;
        int n = moveOwnership(before.get(was.getValue()), now.get(who.getValue()));
        announce(who.getValue() + " recebeu de volta " + (n == 1 ? "1 ficha ou token." : n + " fichas e tokens."));
    }

    /** Fichas e tokens (da cena aberta e das salvas) de um dono passam pra outro. Devolve quantos. */
    int moveOwnership(String from, String to) {
        if (from == null || to == null || from.equals(to) || !networkService.isGm()) return 0;
        int n = 0;
        for (CharacterSheet s : characterService.all()) {
            if (!from.equals(s.getOwnerPlayerId())) continue;
            s.setOwnerPlayerId(to);
            try {
                characterService.save(s);
                networkService.sendCharacterSync(s);
                CharacterSheetView view = openSheetViews.get(s.getId());
                if (view != null) view.reload(s);
                n++;
            } catch (IOException ex) {
                logEntries.add(LogEntry.error("Não deu pra passar a ficha " + s.getName() + ": " + ex.getMessage()));
            }
        }
        for (TokenModel t : new ArrayList<>(sceneService.getScene().getTokens())) {
            if (!from.equals(t.getOwnerId())) continue;
            t.setOwnerId(to);
            table.publishTokenUpdate(t);
            n++;
        }
        for (String name : mesaService.listMaps()) {
            if (name.equals(currentMapName)) continue;
            try {
                SceneModel scene = mesaService.loadMap(name);
                int before = n;
                for (TokenModel t : scene.getTokens()) {
                    if (!from.equals(t.getOwnerId())) continue;
                    t.setOwnerId(to);
                    n++;
                }
                if (n > before) mesaService.saveMap(scene, name);
            } catch (IOException | RuntimeException ex) {
                logEntries.add(LogEntry.error("Cena " + name + ": " + ex.getMessage()));
            }
        }
        refreshCharacterList();
        return n;
    }

    private void onCreatePin(double x, double y) {
        com.vttcaseiro.model.MapPin pin = new com.vttcaseiro.model.MapPin(x, y, "", "cidade");
        if (preparing()) pin.setHidden(true);
        if (!editPinDialog(pin, true)) return;
        revealPinKind(pin.getKind());
        pin.setFloor(sceneService.getViewFloor());
        if (table.addPin(pin)) {
            pushUndo(new UndoAction("Pin", () -> table.removePin(pin)));
            showPinCard(pin);
        }
    }

    private static String kindLabel(String kind) {
        return switch (kind) {
            case "cidade" -> "Cidade";
            case "capital" -> "Capital";
            case "vila" -> "Vila / aldeia";
            case "loja" -> "Loja";
            case "taverna" -> "Taverna / estalagem";
            case "templo" -> "Templo";
            case "masmorra" -> "Masmorra / covil";
            case "perigo" -> "Perigo";
            case "tesouro" -> "Tesouro";
            case "rotulo" -> "Rótulo (só o texto no mapa)";
            default -> "Informação";
        };
    }

    /** Dialogo de criar/editar pin. Devolve true se confirmou (o pin ja vem alterado). */
    private boolean editPinDialog(com.vttcaseiro.model.MapPin pin, boolean isNew) {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.initOwner(stage);
        dialog.setTitle(isNew ? "Novo pin" : "Editar pin");
        dialog.setHeaderText(isNew ? "Um ponto no mapa: clique nele pra ver as informações ou abrir outro mapa."
                : null);
        dialog.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK,
                javafx.scene.control.ButtonType.CANCEL);
        // tema: o Theme poe na janela (folha no proprio DialogPane venceria o tema escolhido)

        TextField title = new TextField(pin.getTitle());
        title.setPromptText("Ex.: Alta Torre, Forja do Anão, Covil do Dragão");
        ComboBox<String> kind = new ComboBox<>(FXCollections.observableArrayList(com.vttcaseiro.model.MapPin.KINDS));
        kind.setValue(pin.getKind());
        kind.setCellFactory(lv -> new ListCell<>() {
            @Override protected void updateItem(String k, boolean empty) {
                super.updateItem(k, empty);
                setText(empty || k == null ? null : kindLabel(k));
                setGraphic(empty || k == null ? null : pinSwatch(k));
            }
        });
        kind.setButtonCell(kind.getCellFactory().call(null));
        javafx.scene.control.TextArea text = new javafx.scene.control.TextArea(pin.getText());
        text.setPromptText("O que os jogadores (ou você) precisam saber: quem manda ali, o que vende, ganchos...");
        text.setWrapText(true);
        text.setPrefRowCount(6);
        CheckBox hidden = new CheckBox("Oculto: só o mestre vê (os jogadores nem recebem)");
        hidden.setSelected(pin.isHidden());

        ComboBox<String> link = new ComboBox<>();
        String none = "(nenhum: só informação)";
        link.getItems().add(none);
        String current = currentMapName != null ? currentMapName : sceneService.getScene().getName();
        for (String m : mesaService.listMaps()) if (!m.equals(current)) link.getItems().add(m);
        link.setValue(pin.getLinkedScene() != null && link.getItems().contains(pin.getLinkedScene())
                ? pin.getLinkedScene() : none);
        link.setMaxWidth(Double.MAX_VALUE);
        Button newScene = new Button("Nova cena com imagem...", com.vttcaseiro.view.Icons.icon("add", 13));
        newScene.setTooltip(new Tooltip("Escolha a imagem do mapa deste lugar (ex.: cidade exportada do Watabou em PNG)."
                + " Vira uma cena nova, já ligada a este pin."));
        newScene.setOnAction(e -> {
            String suggested = title.getText().isBlank() ? "Novo lugar" : title.getText().strip();
            String created = createSceneFromImage(suggested);
            if (created != null) {
                if (!link.getItems().contains(created)) link.getItems().add(created);
                link.setValue(created);
            }
        });
        Button generate = new Button("Gerar no Watabou", com.vttcaseiro.view.Icons.icon("open", 13));
        generate.setTooltip(new Tooltip("Abre o gerador (cidade, vila ou masmorra) no navegador com este nome. "
                + "La: Export > PNG; depois \"Nova cena com imagem...\" aqui."));
        Runnable refreshGen = () -> generate.setDisable(com.vttcaseiro.importer.GeneratorLinks
                .forPlace(title.getText(), kind.getValue(), 0) == null || title.getText().isBlank());
        title.textProperty().addListener((o, a, b) -> refreshGen.run());
        kind.valueProperty().addListener((o, a, b) -> refreshGen.run());
        refreshGen.run();
        generate.setOnAction(e -> {
            String url = pin.getGeneratorUrl() != null && title.getText().strip().equals(pin.getTitle())
                    ? pin.getGeneratorUrl()
                    : com.vttcaseiro.importer.GeneratorLinks.forPlace(title.getText(), kind.getValue(), 0);
            if (url != null) getHostServices().showDocument(url);
        });

        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        grid.setPadding(new Insets(10, 4, 4, 4));
        grid.addRow(0, new Label("Nome"), title);
        // rotulo: so o texto no mapa; escolhe o tamanho da letra (em pixels do mapa) e o estilo
        javafx.scene.control.Spinner<Integer> labelSize = new javafx.scene.control.Spinner<>(6, 400, (int) Math.round(pin.getLabelSize()), 2);
        labelSize.setEditable(true);
        labelSize.setPrefWidth(90);
        labelSize.setTooltip(new Tooltip("Altura da letra no mapa (cresce com o zoom, como se estivesse desenhada)."));
        ComboBox<String> labelStyle = new ComboBox<>(FXCollections.observableArrayList("Título (reino, região)", "Lugar (cidade, rio)"));
        labelStyle.getSelectionModel().select(com.vttcaseiro.model.MapPin.STYLE_TITLE.equals(pin.getLabelStyle()) ? 0 : 1);
        HBox labelOpts = new HBox(6, new Label("Letra"), labelSize, labelStyle);
        labelOpts.setAlignment(Pos.CENTER_LEFT);
        Runnable showLabelOpts = () -> {
            boolean on = com.vttcaseiro.model.MapPin.LABEL.equals(kind.getValue());
            labelOpts.setVisible(on);
            labelOpts.setManaged(on);
        };
        // pin comum: tamanho dele em relacao aos outros (ex.: capital maior que vila)
        double[] pinSizes = {0.7, 1, 1.5, 2.2};
        ComboBox<String> pinSize = new ComboBox<>(FXCollections.observableArrayList("Pequeno", "Normal", "Grande", "Enorme"));
        int nearest = 1;
        for (int i = 0; i < pinSizes.length; i++) {
            if (Math.abs(pinSizes[i] - pin.getScale()) < Math.abs(pinSizes[nearest] - pin.getScale())) nearest = i;
        }
        pinSize.getSelectionModel().select(nearest);
        HBox sizeOpts = new HBox(6, new Label("Tamanho"), pinSize);
        sizeOpts.setAlignment(Pos.CENTER_LEFT);
        sizeOpts.visibleProperty().bind(labelOpts.visibleProperty().not());
        sizeOpts.managedProperty().bind(labelOpts.visibleProperty().not());
        kind.valueProperty().addListener((o, a, b) -> showLabelOpts.run());
        showLabelOpts.run();
        HBox kindRow = new HBox(10, kind, labelOpts, sizeOpts);
        kindRow.setAlignment(Pos.CENTER_LEFT);
        grid.addRow(1, new Label("Tipo"), kindRow);
        grid.addRow(2, new Label("Texto"), text);
        grid.add(hidden, 1, 3);
        grid.addRow(4, new Label("Abre o mapa"), link);
        // pin de loja: liga a uma loja da mesa (clicar no pin abre a loja)
        java.util.Map<String, String> shopIds = new java.util.LinkedHashMap<>();
        String noShop = "(nenhuma)";
        shopIds.put(noShop, null);
        for (com.vttcaseiro.model.Shop s : workingShops()) shopIds.putIfAbsent(s.getName(), s.getId());
        ComboBox<String> shopPick = new ComboBox<>(FXCollections.observableArrayList(shopIds.keySet()));
        shopPick.setValue(shopIds.entrySet().stream().filter(en -> java.util.Objects.equals(en.getValue(), pin.getShopId()))
                .map(java.util.Map.Entry::getKey).findFirst().orElse(noShop));
        shopPick.setTooltip(new Tooltip("Clicar no pin abre esta loja (pros jogadores, só se ela estiver aberta)."));
        Label shopLabel = new Label("Loja");
        Runnable showShopPick = () -> {
            boolean on = "loja".equals(kind.getValue()) || pin.getShopId() != null;
            shopPick.setVisible(on);
            shopPick.setManaged(on);
            shopLabel.setVisible(on);
            shopLabel.setManaged(on);
        };
        kind.valueProperty().addListener((o, a, b) -> showShopPick.run());
        showShopPick.run();
        grid.addRow(7, shopLabel, shopPick);
        // anotacao do diario: o cartao do pin ganha um botao que abre ela (jogador so ve se ela foi revelada pra ele)
        ComboBox<String> notePick = new ComboBox<>();
        String noNote = "(nenhuma)";
        notePick.getItems().add(noNote);
        java.util.Set<String> noteTitles = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (com.vttcaseiro.model.Handout h : journalUi.linkPool()) if (!h.getTitle().isBlank()) noteTitles.add(h.getTitle());
        notePick.getItems().addAll(noteTitles);
        notePick.setEditable(true);
        notePick.setValue(pin.getLinkedNote() != null ? pin.getLinkedNote() : noNote);
        notePick.setMaxWidth(Double.MAX_VALUE);
        notePick.setTooltip(new Tooltip("O cartão do pin ganha um botão que abre esta anotação do Diário. "
                + "Os jogadores só veem o botão se ela tiver sido revelada pra eles. "
                + "No texto do pin, um nome entre [[ ]] também vira link."));
        grid.addRow(8, new Label("Anotação"), notePick);
        HBox linkButtons = new HBox(6, newScene, generate);
        grid.add(linkButtons, 1, 5);
        Label linkHint = new Label("Ligado a uma cena, o pin vira uma porta: o mestre clica e a mesa toda vai pra la "
                + "(com \"Voltar\" pra este mapa).");
        linkHint.getStyleClass().add("label-muted");
        linkHint.setWrapText(true);
        linkHint.setMaxWidth(420);
        grid.add(linkHint, 1, 6);
        javafx.scene.layout.ColumnConstraints c1 = new javafx.scene.layout.ColumnConstraints();
        javafx.scene.layout.ColumnConstraints c2 = new javafx.scene.layout.ColumnConstraints();
        c2.setHgrow(Priority.ALWAYS);
        c2.setPrefWidth(420);
        grid.getColumnConstraints().addAll(c1, c2);
        dialog.getDialogPane().setContent(grid);
        Platform.runLater(title::requestFocus);

        Optional<javafx.scene.control.ButtonType> r = dialog.showAndWait();
        if (r.isEmpty() || r.get() != javafx.scene.control.ButtonType.OK) return false;
        String t = title.getText().strip();
        pin.setTitle(t.isEmpty() ? kindLabel(kind.getValue()) : t);
        pin.setKind(kind.getValue());
        pin.setScale(pinSizes[Math.max(0, pinSize.getSelectionModel().getSelectedIndex())]);
        if (pin.isLabel()) {
            pin.setLabelSize(labelSize.getValue());
            pin.setLabelStyle(labelStyle.getSelectionModel().getSelectedIndex() == 0
                    ? com.vttcaseiro.model.MapPin.STYLE_TITLE : com.vttcaseiro.model.MapPin.STYLE_PLACE);
        }
        pin.setText(text.getText());
        pin.setHidden(hidden.isSelected());
        pin.setLinkedScene(none.equals(link.getValue()) ? null : link.getValue());
        String noteValue = notePick.getEditor().getText() == null ? notePick.getValue() : notePick.getEditor().getText();
        pin.setLinkedNote(noteValue == null || noteValue.isBlank() || noNote.equals(noteValue.strip()) ? null : noteValue.strip());
        pin.setShopId(shopPick.isVisible() ? shopIds.get(shopPick.getValue()) : null);
        if (pin.getGeneratorUrl() == null) {
            pin.setGeneratorUrl(com.vttcaseiro.importer.GeneratorLinks.forPlace(pin.getTitle(), pin.getKind(), 0));
        }
        return true;
    }

    private javafx.scene.Node pinSwatch(String kind) {
        javafx.scene.shape.Circle c = new javafx.scene.shape.Circle(8,
                javafx.scene.paint.Color.web(com.vttcaseiro.view.Icons.pinColor(kind)));
        javafx.scene.shape.SVGPath g = com.vttcaseiro.view.Icons.pinPath(kind);
        g.setFill(javafx.scene.paint.Color.WHITE);
        g.setScaleX(0.45);
        g.setScaleY(0.45);
        return new StackPane(c, g);
    }

    /** Nota do mestre no token: so neste computador, aparece ao passar o mouse (jogador nunca recebe). */
    /** Mestre: as mudancas de PV do token (do mais novo pro mais velho). */
    void showHpHistory(TokenModel token) {
        if (hpHistory == null || !networkService.isGm()) return;
        List<com.vttcaseiro.library.HpHistory.Entry> list = new ArrayList<>(hpHistory.of(token.getId()));
        java.util.Collections.reverse(list);
        javafx.scene.control.ListView<String> view = new javafx.scene.control.ListView<>();
        java.time.format.DateTimeFormatter hour = java.time.format.DateTimeFormatter.ofPattern("dd/MM HH:mm");
        int dealt = 0;
        int healed = 0;
        for (com.vttcaseiro.library.HpHistory.Entry e : list) {
            if (e.change() < 0) dealt -= e.change();
            else healed += e.change();
            String when = java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(e.time()),
                    java.time.ZoneId.systemDefault()).format(hour);
            view.getItems().add(when + (e.round() > 0 ? "  ·  rodada " + e.round() : "") + "  ·  "
                    + (e.change() < 0 ? e.change() + " (dano)" : "+" + e.change() + " (cura)")
                    + "  ·  ficou com " + e.after() + (e.max() == null ? "" : " / " + e.max()));
        }
        view.setPlaceholder(new Label("Nenhuma mudança de PV anotada ainda."));
        view.setPrefSize(460, 300);
        Label total = new Label("Dano recebido: " + dealt + "   ·   Cura recebida: " + healed
                + "\nSó o mestre vê. Conta o dano e a cura dados pelo mapa, pelo chat e pelo combate (não o que é mexido "
                + "direto na janela da ficha).");
        total.setWrapText(true);
        total.getStyleClass().add("label-muted");
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.initOwner(stage);
        dialog.setTitle("Histórico de PV: " + token.getName());
        javafx.scene.control.ButtonType clear = new javafx.scene.control.ButtonType("Limpar",
                javafx.scene.control.ButtonBar.ButtonData.LEFT);
        dialog.getDialogPane().getButtonTypes().addAll(clear, javafx.scene.control.ButtonType.CLOSE);
        dialog.getDialogPane().setContent(new VBox(8, view, total));
        dialog.showAndWait().filter(b -> b == clear).ifPresent(b -> hpHistory.clear(token.getId()));
    }

    void editTokenGmNote(TokenModel token) {
        if (tokenNotes == null || !networkService.isGm()) return;
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.initOwner(stage);
        dialog.setTitle("Nota do mestre: " + token.getName());
        javafx.scene.control.TextArea text = new javafx.scene.control.TextArea(
                java.util.Objects.requireNonNullElse(tokenNotes.get(token.getId()), ""));
        text.setPromptText("Ex.: tem a chave da cripta; foge quando cair pra metade dos PV; mente sobre o irmão.");
        text.setWrapText(true);
        text.setPrefRowCount(6);
        text.setPrefColumnCount(36);
        text.textProperty().addListener((o, a, b) -> {
            if (b != null && b.length() > com.vttcaseiro.library.TokenNotes.MAX_LENGTH) {
                text.setText(b.substring(0, com.vttcaseiro.library.TokenNotes.MAX_LENGTH));
            }
        });
        text.getStyleClass().add(I18n.SKIP);
        Label hint = new Label("Só você vê: fica neste computador e aparece quando passa o mouse no token. "
                + "Os jogadores nunca recebem. Apague o texto pra tirar a nota.");
        hint.getStyleClass().add("label-muted");
        hint.setWrapText(true);
        hint.setMaxWidth(420);
        dialog.getDialogPane().setContent(new VBox(8, text, hint));
        dialog.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        Platform.runLater(text::requestFocus);
        dialog.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).ifPresent(b -> {
            tokenNotes.set(token.getId(), text.getText());
            mapView.rebuildTokens();
        });
    }

    /** Cria (e salva) uma cena nova a partir de uma imagem, SEM trocar a cena atual. Devolve o nome. */
    private String createSceneFromImage(String suggestedName) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Imagem do mapa deste lugar");
        chooser.getExtensionFilters().add(com.vttcaseiro.view.ImageFiles.filter());
        File file = com.vttcaseiro.view.ImagePicker.open(chooser, stage);
        if (file == null) return null;
        Optional<String> name = askSceneName(suggestedName);
        if (name.isEmpty()) return null;
        if (mesaService.existingMap(name.get()) != null) {
            showError("Já existe uma cena chamada \"" + mesaService.existingMap(name.get()) + "\".");
            return null;
        }
        try {
            com.vttcaseiro.importer.MapImageFit.Fitted img = com.vttcaseiro.importer.MapImageFit.fit(
                    java.nio.file.Files.readAllBytes(file.toPath()), file.getName());
            SceneModel scene = new SceneModel();
            gridDefaults().applyTo(scene.getGrid());
            scene.setBackgroundImageAssetId(mesaRepository.getImageAssetStore().store(img.bytes(), "mapa" + img.extension()));
            String created = mesaService.createMap(scene, name.get());
            refreshMapList();
            logEntries.add(LogEntry.system("Cena criada (sem abrir): " + name.get()));
            return created;
        } catch (IOException | RuntimeException ex) {
            showError("Não foi possível criar a cena: " + ex.getMessage());
            return null;
        }
    }

    /** Cartao de informacao do pin, por cima do mapa (canto direito). */
    private void showPinCard(com.vttcaseiro.model.MapPin pin) {
        if (mapStack == null) return;
        if (pinCard != null) mapStack.getChildren().remove(pinCard);
        boolean gm = networkService.isGm();

        javafx.scene.Node swatch = pinSwatch(pin.getKind());
        Label title = new Label(pin.getTitle());
        title.getStyleClass().add("pin-card-title");
        title.setWrapText(true);
        Label kind = new Label(kindLabel(pin.getKind()) + (pin.isHidden() ? "  -  oculto (só você vê)" : ""));
        kind.getStyleClass().add("label-muted");
        Button close = new Button("\u2715");
        close.getStyleClass().add("button-flat");
        close.setOnAction(e -> { mapStack.getChildren().remove(pinCard); pinCard = null; });
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        HBox header = new HBox(10, swatch, new VBox(1, title, kind), grow, close);
        header.setAlignment(Pos.CENTER_LEFT);

        VBox card = new VBox(10, header);
        card.getStyleClass().add("pin-card");
        if (!pin.getText().isBlank()) {
            javafx.scene.Node body = journalUi.renderRaw(pin.getText(), 0, 300, journalUi::openHandoutWindow);
            body.getStyleClass().add("pin-card-text");
            ScrollPane sp = new ScrollPane(body);
            sp.setFitToWidth(true);
            sp.setMaxHeight(260);
            sp.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
            card.getChildren().add(sp);
        } else if (gm) {
            Label empty = new Label("Sem texto ainda. \"Editar\" pra escrever o que tem aqui.");
            empty.getStyleClass().add("label-muted");
            card.getChildren().add(empty);
        }
        javafx.scene.layout.FlowPane actions = new javafx.scene.layout.FlowPane(6, 6);
        if (pin.getShopId() != null) {
            Button shop = new Button("Abrir a loja", com.vttcaseiro.view.Icons.icon("open", 14));
            shop.getStyleClass().add("button-primary");
            shop.setOnAction(e -> openShop(pin.getShopId(), pin.getTitle()));
            actions.getChildren().add(shop);
        }
        if (pin.getLinkedNote() != null) {
            com.vttcaseiro.model.Handout note = com.vttcaseiro.model.JournalLinks.find(pin.getLinkedNote(), journalUi.linkPool());
            if (note != null) {
                Button open = new Button("Abrir anotação", com.vttcaseiro.view.Icons.icon("sheet", 14));
                open.setTooltip(new Tooltip(note.getTitle()));
                open.setOnAction(e -> journalUi.openHandoutWindow(note));
                actions.getChildren().add(open);
            } else if (gm) {
                Label missing = new Label("A anotação \"" + pin.getLinkedNote() + "\" não existe mais no Diário.");
                missing.getStyleClass().add("label-muted");
                missing.setWrapText(true);
                card.getChildren().add(missing);
            }
        }
        if (pin.getLinkedScene() != null) {
            if (gm) {
                Button go = new Button("Abrir mapa: " + pin.getLinkedScene(), com.vttcaseiro.view.Icons.icon("map", 14));
                go.getStyleClass().add("button-primary");
                go.setOnAction(e -> openPinScene(pin));
                actions.getChildren().add(go);
            } else {
                Button ask = new Button("Pedir pra ir: " + pin.getLinkedScene());
                ask.getStyleClass().add("button-primary");
                ask.setOnAction(e -> onChatInput("/w mestre Quero ir para \"" + pin.getTitle() + "\" ("
                        + pin.getLinkedScene() + ")"));
                actions.getChildren().add(ask);
            }
        }
        if (gm) {
            Button ed = new Button("Editar", com.vttcaseiro.view.Icons.icon("sheet", 13));
            ed.setOnAction(e -> {
                if (editPinDialog(pin, false)) {
                    table.updatePin(pin);
                    showPinCard(pin);
                }
            });
            actions.getChildren().add(ed);
            Button lock = new Button(pin.isLocked() ? "Destravar" : "Travar");
            lock.setTooltip(new Tooltip("Travado, o pin não arrasta nem é apagado sem querer"));
            lock.setOnAction(e -> {
                table.lockPins(List.of(pin), !pin.isLocked());
                showPinCard(pin);
            });
            actions.getChildren().add(lock);
            Button del = new Button("Apagar", com.vttcaseiro.view.Icons.icon("trash", 13));
            del.setDisable(pin.isLocked());
            del.setTooltip(new Tooltip("Apaga este pin (dá pra desfazer com Ctrl+Z). Pra mover, arraste o pin no mapa."));
            del.setOnAction(e -> {
                mapStack.getChildren().remove(pinCard);
                pinCard = null;
                table.removePin(pin);
                if (sceneService.getScene().findPin(pin.getId()).isEmpty()) {
                    pushUndo(new UndoAction("Apagar pin", () -> table.addPin(pin)));
                }
            });
            actions.getChildren().add(del);
            if (pin.isHidden()) {
                Button reveal = new Button("Mostrar aos jogadores");
                reveal.setOnAction(e -> { pin.setHidden(false); table.updatePin(pin); showPinCard(pin); });
                actions.getChildren().add(reveal);
            }
            AzgaarWorlds.WorldSpot spot = azgaarUi.worldSpot(pin);
            if (spot != null) {
                Button climate = new Button("Clima", com.vttcaseiro.view.Icons.icon("cloud", 13));
                climate.setTooltip(new Tooltip("Bioma, altitude, temperatura, chuva e o tempo de hoje neste lugar"));
                climate.setOnAction(e -> azgaarUi.showPinClimate(pin, spot));
                actions.getChildren().add(climate);
            }
            String url = pin.getGeneratorUrl();
            if (url != null && pin.getLinkedScene() == null) {
                Button gen = new Button("Gerar mapa no Watabou", com.vttcaseiro.view.Icons.icon("open", 13));
                gen.setTooltip(new Tooltip("Abre o gerador no navegador com este lugar. Exporte em PNG e use "
                        + "Editar > \"Nova cena com imagem...\" pra ligar o mapa a este pin."));
                gen.setOnAction(e -> getHostServices().showDocument(url));
                actions.getChildren().add(gen);
            }
        }
        if (!actions.getChildren().isEmpty()) card.getChildren().add(actions);
        card.setMaxSize(340, Region.USE_PREF_SIZE);
        card.setPrefWidth(340);
        pinCard = card;
        mapStack.getChildren().add(card);
        StackPane.setAlignment(card, Pos.TOP_RIGHT);
        StackPane.setMargin(card, new Insets(70, 16, 16, 16));
    }

    /** Mestre entra no mapa ligado ao pin (a mesa toda vai junto). */
    private void openPinScene(com.vttcaseiro.model.MapPin pin) {
        String target = pin.getLinkedScene();
        if (target == null) return;
        if (!mesaService.listMaps().contains(target)) {
            showError("A cena \"" + target + "\" não existe mais nesta mesa. Edite o pin e escolha outra.");
            return;
        }
        String here = currentMapName != null ? currentMapName : sceneService.getScene().getName();
        flushSceneAutosave();
        if (here != null && mesaService.listMaps().contains(here)) sceneTrail.push(here);
        onOpenMapFromMesa(target);
    }

    /** Cartao "Comece aqui" no meio do mapa enquanto a cena esta vazia (sem imagem, tokens nem paredes). */
    private javafx.scene.Node buildEmptyMapHint() {
        Label title = new Label("Comece aqui");
        title.getStyleClass().add("map-empty-title");
        Label text = new Label();
        text.getStyleClass().add("map-empty-text");
        text.setWrapText(true);
        text.setMaxWidth(380);
        text.setStyle("-fx-text-alignment: center;");
        Button newScene = new Button("Nova cena...", com.vttcaseiro.view.Icons.icon("add", 14));
        newScene.getStyleClass().add("button-primary");
        newScene.setOnAction(e -> showNewSceneChooser());
        HBox buttons = new HBox(8, newScene);
        buttons.setAlignment(Pos.CENTER);
        VBox card = new VBox(10, com.vttcaseiro.view.Icons.logo(56), title, text, buttons);
        card.setAlignment(Pos.CENTER);
        card.getStyleClass().add("map-empty-hint");
        card.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        Runnable refresh = () -> {
            SceneModel sc = sceneService.getScene();
            boolean empty = sc.getBackgroundImageAssetId() == null && sc.getBackgroundImagePath() == null
                    && sc.getBackgroundImageData() == null && sc.getTokens().isEmpty() && sc.getWalls().isEmpty()
                    && sc.getDrawings().isEmpty();
            boolean gm = networkService.isGm();
            text.setText(gm
                    ? "Crie a cena com uma imagem do seu computador, com um gerador (masmorra aqui no programa, Azgaar ou "
                    + "Watabou) ou importando um mapa pronto. Depois é só arrastar fichas e monstros pra cá."
                    : "Esperando o mestre abrir um mapa. Enquanto isso, abra sua ficha na aba Fichas.");
            buttons.setVisible(gm);
            buttons.setManaged(gm);
            // cena escondida: o jogador ve o aviso "o mestre esta preparando" do proprio mapa, nao este cartao
            card.setVisible(empty && !(sc.isHiddenFromPlayers() && !gm));
        };
        sceneService.addListener(new SceneService.SceneChangeListener() {
            @Override public void onSceneReplaced(SceneModel s) { Platform.runLater(refresh); }
            @Override public void onTokenAdded(TokenModel t) { Platform.runLater(refresh); }
            @Override public void onTokenRemoved(TokenModel t) { Platform.runLater(refresh); }
            @Override public void onWallsChanged() { Platform.runLater(refresh); }
            @Override public void onDrawingsChanged() { Platform.runLater(refresh); }
        });
        networkService.statusProperty().addListener((o, a, b) -> Platform.runLater(refresh));
        refresh.run();
        return card;
    }

    private SplitPane buildMainSplit() {
        mapHolder.getChildren().setAll(buildMapArea());
        buildSidePanel();
        mainSplit = new SplitPane();
        mainSplit.getStyleClass().add("main-split");
        mainSplit.getItems().addAll(mapHolder, sidePanel);
        SplitPane.setResizableWithParent(sidePanel, false);
        SplitPane.setResizableWithParent(collapsedSidebar, false);
        mainSplit.setDividerPositions(sidePanelDivider);
        openPanel("Chat");
        return mainSplit;
    }

    /**
     * Barra da direita: UMA so, com abas agrupadas (Mesa, Combate, Personagens, Mundo, Som, Rede). Cada aba mostra
     * uma secao por vez; as com mais de uma (Personagens: Fichas e Grupo; Mundo: Cenas e Diario) tem um seletor
     * pequeno em cima. Recolhe numa faixa fina de icones e o mapa fica com quase a tela toda.
     */
    private void buildSidePanel() {
        String[] names = {"Mapa", "Fichas", "Party", "Combate", "Diário", "Som", "Rede"};
        Tab[] tabs = {buildMapTab(), buildCharacterTab(), buildPartyTab(), buildInitiativeTab(), journalUi.buildJournalTab(),
                soundUi.buildSoundTab(), buildNetworkTab()};
        for (int i = 0; i < tabs.length; i++) {
            javafx.scene.Node content = tabs[i].getContent();
            tabs[i].setContent(null);
            compactHints(content);
            groupIntoCards(content, tabs[i].getText());
            content.setVisible(false);
            panelContents.put(names[i], content);
            sidePanelBody.getChildren().add(content);
        }
        chatColumn = buildChatPanel();
        chatColumn.setMinWidth(260); // a fileira de dados pedia 421 px e empurrava a barra pra fora da tela
        chatColumn.setVisible(false);
        panelContents.put("Chat", chatColumn);
        sidePanelBody.getChildren().add(chatColumn);

        sidePanelTitle = new Label();
        sidePanelTitle.getStyleClass().add("side-panel-title");
        sectionSwitch.getStyleClass().add("section-switch");
        sectionSwitch.setAlignment(Pos.CENTER_LEFT);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        // o nome da aba ja esta na propria aba: aqui so o seletor de secoes (quando a aba tem mais de uma)
        sidePanelTitle.setVisible(false);
        sidePanelTitle.setManaged(false);
        HBox titleRow = new HBox(8, sidePanelTitle, sectionSwitch);
        titleRow.setAlignment(Pos.CENTER);
        titleRow.getStyleClass().add("side-panel-header");
        sectionRow = titleRow;
        HBox.setHgrow(sectionSwitch, Priority.ALWAYS);
        sectionSwitch.setMaxWidth(Double.MAX_VALUE);

        HBox tabsBar = new HBox(2);
        tabsBar.getStyleClass().add("sidebar-tabs");
        tabsBar.setAlignment(Pos.CENTER_LEFT);
        VBox collapsedIcons = new VBox(4);
        collapsedIcons.getStyleClass().add("sidebar-tabs-collapsed");
        collapsedIcons.setAlignment(Pos.TOP_CENTER);
        int n = 0;
        for (var g : SIDEBAR_GROUPS.entrySet()) {
            String group = g.getKey();
            n++;
            String tip = SIDEBAR_LABELS.get(group) + " (Alt+" + n + "): " + SIDEBAR_TIPS.get(group);
            ToggleButton b = new ToggleButton(SIDEBAR_LABELS.get(group), tabFace(group, 18, false));
            b.setContentDisplay(javafx.scene.control.ContentDisplay.TOP);
            b.getStyleClass().add("sidebar-tab");
            b.setTooltip(new Tooltip(tip));
            b.setOnAction(e -> togglePanel(group));
            b.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(b, Priority.ALWAYS);
            railButtons.put(group, b);
            tabsBar.getChildren().add(b);
            Button c = new Button(null, tabFace(group, 18, true));
            c.getStyleClass().addAll("button-flat", "sidebar-tab");
            c.setTooltip(new Tooltip(tip));
            c.setOnAction(e -> openPanel(lastSection.getOrDefault(group, SIDEBAR_GROUPS.get(group)[0])));
            collapsedIcons.getChildren().add(c);
        }
        Button collapse = new Button("»");
        collapse.getStyleClass().addAll("button-flat", "sidebar-collapse");
        collapse.setTooltip(new Tooltip("Recolher a barra (o mapa fica maior)"));
        collapse.setOnAction(e -> closePanel());
        tabsBar.getChildren().add(collapse);
        // avisos nas abas: mensagem nova no chat, combate rolando
        logEntries.addListener((javafx.collections.ListChangeListener<LogEntry>) ch -> {
            boolean seeingChat = mainSplit != null && mainSplit.getItems().contains(sidePanel) && "Chat".equals(openPanelName);
            if (seeingChat) return;
            while (ch.next()) if (ch.wasAdded()) unreadChat += ch.getAddedSize();
            Platform.runLater(this::refreshTabBadges);
        });
        Button expand = new Button("«");
        expand.getStyleClass().addAll("button-flat", "sidebar-collapse");
        expand.setTooltip(new Tooltip("Abrir a barra"));
        expand.setOnAction(e -> openPanel(openPanelName != null ? openPanelName : "Chat"));
        collapsedIcons.getChildren().add(0, expand);

        VBox.setVgrow(sidePanelBody, Priority.ALWAYS);
        sidePanelBody.setMinWidth(0);
        sidePanel = new VBox(tabsBar, titleRow, sidePanelBody);
        sidePanel.getStyleClass().add("side-panel");
        sidePanel.setMinWidth(300);
        sidePanel.setPrefWidth(380);
        collapsedSidebar = collapsedIcons;
        collapsedSidebar.setMinWidth(46);
        collapsedSidebar.setMaxWidth(46);
        // ja com os cartoes montados: esconde o que e so do mestre, e de novo quando mudar o papel (conectou/hospedou)
        initiative.refreshInitiativeList();
        networkService.statusProperty().addListener((o, a, b) -> Platform.runLater(initiative::refreshInitiativeList));
    }

    /** Nome curto que aparece embaixo do icone da aba. */
    static final java.util.Map<String, String> SIDEBAR_LABELS = java.util.Map.of("Mesa", "Mesa", "Combate", "Combate",
            "Personagens", "Fichas", "Mundo", "Mundo", "Som", "Som", "Rede", "Rede");

    private HBox sectionRow;
    private int unreadChat;
    /** Avisos de cada aba (aberta e recolhida). */
    private final java.util.Map<String, List<Label>> tabBadges = new java.util.HashMap<>();

    /** Icone da aba com o aviso (numero ou bolinha) no canto. */
    private javafx.scene.Node tabFace(String group, double size, boolean collapsed) {
        Label badge = new Label();
        badge.getStyleClass().add("tab-badge");
        badge.setVisible(false);
        badge.setMouseTransparent(true);
        tabBadges.computeIfAbsent(group, k -> new ArrayList<>()).add(badge);
        StackPane face = new StackPane(com.vttcaseiro.view.Icons.icon(SIDEBAR_ICONS.get(group), size), badge);
        StackPane.setAlignment(badge, Pos.TOP_RIGHT);
        StackPane.setMargin(badge, new Insets(-6, collapsed ? -8 : -12, 0, 0));
        face.setMinSize(size + 6, size + 2);
        return face;
    }

    /** Numero de mensagens novas na Mesa; bolinha no Combate quando ha combate rolando. */
    void refreshTabBadges() {
        boolean seeingChat = mainSplit != null && mainSplit.getItems().contains(sidePanel) && "Chat".equals(openPanelName);
        if (seeingChat) unreadChat = 0;
        for (Label l : tabBadges.getOrDefault("Mesa", List.of())) {
            l.setText(unreadChat > 99 ? "99+" : String.valueOf(unreadChat));
            l.setVisible(unreadChat > 0);
        }
        boolean combat = sceneService != null && sceneService.getScene().getEncounter().isActive();
        for (Label l : tabBadges.getOrDefault("Combate", List.of())) {
            l.setText("");
            l.getStyleClass().remove("tab-badge-dot");
            l.getStyleClass().add("tab-badge-dot");
            l.setVisible(combat);
        }
    }

    /** Alt+1..6: abre a aba (Alt+ a aba que ja esta aberta recolhe a barra). */
    private void onSidebarKey(javafx.scene.input.KeyEvent e) {
        if (!e.isAltDown() || e.isControlDown()) return;
        int i = switch (e.getCode()) {
            case DIGIT1, NUMPAD1 -> 0; case DIGIT2, NUMPAD2 -> 1; case DIGIT3, NUMPAD3 -> 2;
            case DIGIT4, NUMPAD4 -> 3; case DIGIT5, NUMPAD5 -> 4; case DIGIT6, NUMPAD6 -> 5;
            default -> -1;
        };
        if (i < 0 || i >= SIDEBAR_GROUPS.size()) return;
        togglePanel(new ArrayList<>(SIDEBAR_GROUPS.keySet()).get(i));
        e.consume();
    }

    /** Abas da barra da direita e as secoes de cada uma (a primeira abre por padrao). */
    static final java.util.Map<String, String[]> SIDEBAR_GROUPS = new java.util.LinkedHashMap<>();
    static final java.util.Map<String, String> SIDEBAR_ICONS = new java.util.HashMap<>();
    static final java.util.Map<String, String> SIDEBAR_TIPS = new java.util.HashMap<>();

    static {
        SIDEBAR_GROUPS.put("Mesa", new String[]{"Chat"});
        SIDEBAR_GROUPS.put("Combate", new String[]{"Combate"});
        SIDEBAR_GROUPS.put("Personagens", new String[]{"Fichas", "Party"});
        SIDEBAR_GROUPS.put("Mundo", new String[]{"Mapa", "Diário"});
        SIDEBAR_GROUPS.put("Som", new String[]{"Som"});
        SIDEBAR_GROUPS.put("Rede", new String[]{"Rede"});
        SIDEBAR_ICONS.put("Mesa", "send");
        SIDEBAR_ICONS.put("Combate", "combat");
        SIDEBAR_ICONS.put("Personagens", "party");
        SIDEBAR_ICONS.put("Mundo", "map");
        SIDEBAR_ICONS.put("Som", "sound");
        SIDEBAR_ICONS.put("Rede", "network");
        SIDEBAR_TIPS.put("Mesa", "chat e rolagens");
        SIDEBAR_TIPS.put("Combate", "iniciativa, testes em grupo e descanso");
        SIDEBAR_TIPS.put("Personagens", "fichas, monstros, compêndio e o grupo");
        SIDEBAR_TIPS.put("Mundo", "cenas, grade e o diário");
        SIDEBAR_TIPS.put("Som", "música e sons ambiente");
        SIDEBAR_TIPS.put("Rede", "hospedar ou entrar numa mesa");
    }

    /** Nome que aparece pra cada secao. */
    static String sectionTitle(String section) {
        return switch (section) {
            case "Party" -> "Grupo";
            case "Mapa" -> "Cenas";
            default -> section;
        };
    }

    static String groupOf(String section) {
        for (var g : SIDEBAR_GROUPS.entrySet()) {
            for (String s : g.getValue()) if (s.equals(section)) return g.getKey();
        }
        return null;
    }

    private VBox collapsedSidebar;
    private final HBox sectionSwitch = new HBox(2);
    private final java.util.Map<String, String> lastSection = new java.util.HashMap<>();

    private void togglePanel(String group) {
        String current = openPanelName == null ? null : groupOf(openPanelName);
        if (group.equals(current) && mainSplit.getItems().contains(sidePanel)) closePanel();
        else openPanel(lastSection.getOrDefault(group, SIDEBAR_GROUPS.get(group)[0]));
    }

    /** Mostra a secao (abre a barra se estava recolhida). */
    void openPanel(String name) {
        if (!panelContents.containsKey(name)) return;
        String group = groupOf(name);
        openPanelName = name;
        if (group != null) lastSection.put(group, name);
        panelContents.forEach((k, v) -> v.setVisible(k.equals(name)));
        sidePanelTitle.setText(group == null ? sectionTitle(name) : group);
        // secoes da mesma aba: seletor pequeno
        sectionSwitch.getChildren().clear();
        String[] sections = group == null ? new String[0] : SIDEBAR_GROUPS.get(group);
        sectionSwitch.setVisible(sections.length > 1);
        sectionSwitch.setManaged(sections.length > 1);
        if (sectionRow != null) {
            sectionRow.setVisible(sections.length > 1);
            sectionRow.setManaged(sections.length > 1);
        }
        if (sections.length > 1) {
            javafx.scene.control.ToggleGroup tg = new javafx.scene.control.ToggleGroup();
            for (String sec : sections) {
                ToggleButton t = new ToggleButton(sectionTitle(sec));
                t.getStyleClass().add("section-switch-button");
                t.setMaxWidth(Double.MAX_VALUE);
                HBox.setHgrow(t, Priority.ALWAYS);
                t.setToggleGroup(tg);
                t.setSelected(sec.equals(name));
                t.setOnAction(e -> openPanel(sec));
                sectionSwitch.getChildren().add(t);
            }
        }
        if (!mainSplit.getItems().contains(sidePanel)) {
            mainSplit.getItems().remove(collapsedSidebar);
            mainSplit.getItems().add(sidePanel);
            mainSplit.setDividerPositions(sidePanelDivider);
        }
        refreshRail();
    }

    /** Recolhe a barra numa faixa de icones (o mapa fica com quase a tela toda). */
    private void closePanel() {
        if (mainSplit.getItems().contains(sidePanel)) {
            double[] pos = mainSplit.getDividerPositions();
            if (pos.length > 0) sidePanelDivider = pos[0];
            mainSplit.getItems().remove(sidePanel);
            mainSplit.getItems().add(collapsedSidebar);
            Platform.runLater(() -> {
                double w = mainSplit.getWidth();
                if (w > 0) mainSplit.setDividerPositions(1 - 48 / w);
            });
        }
        refreshRail();
    }

    private void refreshRail() {
        refreshTabBadges();
        boolean open = mainSplit != null && mainSplit.getItems().contains(sidePanel);
        String group = openPanelName == null ? null : groupOf(openPanelName);
        railButtons.forEach((k, b) -> b.setSelected(open && k.equals(group)));
    }

    /** Altura de uma linha das listas dos paineis (pra calcular quanto a lista ocupa). */
    static final double LIST_ROW = 30;

    /**
     * Lista vazia ou curta encolhe (vazia: so a frase); com mais itens cresce ate a altura que tinha (depois rola).
     */
    static void fitListHeight(ListView<?> lv) {
        double max = lv.getPrefHeight() > 0 ? lv.getPrefHeight() : 200;
        if (lv.getPlaceholder() instanceof Label ph) {
            ph.setWrapText(true);
            ph.setPadding(new Insets(0, 8, 0, 8));
        }
        lv.prefHeightProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(() -> {
            int n = lv.getItems().size();
            return n == 0 ? 68.0 : Math.min(max, n * LIST_ROW + 8);
        }, lv.getItems()));
        lv.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
    }

    /** Mesmo pra arvore de cenas: conta as linhas abertas. */
    static void fitTreeHeight(javafx.scene.control.TreeView<?> tv) {
        double max = tv.getPrefHeight() > 0 ? tv.getPrefHeight() : 220;
        javafx.beans.value.ChangeListener<Object> resize = (o, a, b) -> {
            int n = Math.max(0, tv.getExpandedItemCount() - (tv.isShowRoot() ? 0 : 1));
            tv.setPrefHeight(n == 0 ? 40 : Math.min(max, n * LIST_ROW + 8));
        };
        tv.expandedItemCountProperty().addListener(resize);
        tv.rootProperty().addListener(resize);
        resize.changed(null, null, null);
        tv.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
    }

    /**
     * Cada secao do painel (um titulo laranja e o que vem ate o proximo) vira um cartao com fundo proprio, no lugar
     * das linhas divisorias. O titulo igual ao do painel (ex.: "Combate" dentro de Combate) some.
     */
    static void groupIntoCards(javafx.scene.Node content, String panelName) {
        VBox box = content instanceof ScrollPane sp && sp.getContent() instanceof VBox v ? v
                : content instanceof VBox v2 ? v2 : null;
        if (box == null) return;
        List<javafx.scene.Node> kids = new ArrayList<>(box.getChildren());
        List<VBox> cards = new ArrayList<>();
        VBox current = null;
        for (javafx.scene.Node n : kids) {
            if (n.getStyleClass().contains("section-divider")) continue;
            boolean title = (n instanceof Label l && l.getStyleClass().contains("label-section"))
                    || n.getStyleClass().contains("label-section-row") || n.getStyleClass().contains("panel-section");
            if (title || current == null) {
                current = new VBox(8);
                current.getStyleClass().add("panel-card");
                cards.add(current);
            }
            if (title && n instanceof Label tl && tl.getText().equalsIgnoreCase(panelName) && current.getChildren().isEmpty()) {
                continue; // repete o nome do painel
            }
            current.getChildren().add(n);
        }
        cards.removeIf(c -> c.getChildren().isEmpty());
        box.getChildren().setAll(cards);
        box.setSpacing(10);
    }

    /**
     * Explicacoes longas viram um "ⓘ Como funciona" discreto que abre/fecha o texto: o painel fica limpo e a ajuda
     * continua a um clique. Rotulos de estado (que mudam sozinhos) ficam como estao.
     */
    static void compactHints(javafx.scene.Node node) {
        if (node instanceof ScrollPane sp && sp.getContent() != null) {
            compactHints(sp.getContent());
            return;
        }
        if (node instanceof ListView<?> lv) {
            fitListHeight(lv);
            return;
        }
        if (node instanceof javafx.scene.control.TreeView<?> tv) {
            fitTreeHeight(tv);
            return;
        }
        if (!(node instanceof javafx.scene.layout.Pane pane)) return;
        List<javafx.scene.Node> kids = new ArrayList<>(pane.getChildren());
        for (javafx.scene.Node kid : kids) {
            if (kid instanceof Label l && l.getStyleClass().contains("label-muted") && !l.getStyleClass().contains("live-status")
                    && l.isWrapText() && l.getText() != null && l.getText().length() > 70 && pane instanceof VBox) {
                Label toggle = new Label("ⓘ  Como funciona");
                toggle.getStyleClass().add("hint-toggle");
                toggle.setCursor(javafx.scene.Cursor.HAND);
                l.setVisible(false);
                l.setManaged(false);
                toggle.setOnMouseClicked(e -> {
                    boolean show = !l.isVisible();
                    l.setVisible(show);
                    l.setManaged(show);
                    toggle.setText(show ? "ⓘ  Esconder ajuda" : "ⓘ  Como funciona");
                });
                pane.getChildren().add(pane.getChildren().indexOf(l), toggle);
            } else if (kid instanceof Label l && l.getStyleClass().contains("label-muted")) {
                l.setWrapText(true); // curto: quebra a linha em vez de cortar com "..."
            } else if (kid instanceof Button btn && btn.getMaxWidth() == Double.MAX_VALUE) {
                btn.setWrapText(true); // botao da largura do painel: texto longo quebra em vez de "..."
            } else if (kid instanceof CheckBox cb) {
                cb.setWrapText(true);
                cb.setMaxWidth(Double.MAX_VALUE);
            } else {
                compactHints(kid);
            }
        }
    }

    private StackPane buildMapArea() {
        mapView.setPingHandler(p -> networkService.sendMapPing(p.getX(), p.getY()));
        mapView.setSlideTokens(AppSettings.getBool("tokens.deslizam", true) && !lightMode());
        mapView.setLightMode(lightMode());
        mapView.setCursorHandler((cx, cy) -> {
            if (networkService.isConnected() && AppSettings.getBool("cursor.share", true)) networkService.sendMapCursor(cx, cy);
        });
        // nome falso dos tokens: o que o mestre manda pro chat sai com o nome que os jogadores conhecem
        networkService.setOutgoingMask(text -> com.vttcaseiro.service.PublicNames.mask(text, sceneService.getScene().getTokens()));
        com.vttcaseiro.view.TokenNode.setNamesOnHover(AppSettings.getBool("tokens.nomeNoMouse", false));
        // regua compartilhada: quem mede mostra a linha e a distancia pros outros (mesma opcao do mouse)
        mapView.setMeasureHandler((path, text, done) -> {
            if (networkService.isConnected() && AppSettings.getBool("cursor.share", true)) networkService.sendMapMeasure(path, text, done);
        });
        soundUi.startMapSounds();
        mapView.setWallHandler(new MapView.WallHandler() {
            @Override
            public void prefabArea(double x, double y, double w, double h) {
                savePrefabFrom(x, y, w, h);
            }

            @Override
            public void addZone(double x, double y, double w, double h) {
                com.vttcaseiro.model.MapZone z = new com.vttcaseiro.model.MapZone(x, y, w, h, com.vttcaseiro.model.MapZone.TRAP);
                if (!editZoneDialog(z, true)) return;
                z.setFloor(sceneService.getViewFloor());
                table.addZone(z);
                pushUndo(new UndoAction("Zona", () -> table.removeZone(z)));
                scheduleSceneAutosave();
            }

            @Override
            public void editZone(com.vttcaseiro.model.MapZone z) {
                if (editZoneDialog(z, false)) {
                    table.zoneChanged();
                    scheduleSceneAutosave();
                }
            }

            @Override
            public void removeZone(com.vttcaseiro.model.MapZone z) {
                table.removeZone(z);
                pushUndo(new UndoAction("Apagar zona", () -> table.addZone(z)));
                scheduleSceneAutosave();
            }

            @Override
            public void add(com.vttcaseiro.model.Wall w) {
                w.setFloor(sceneService.getViewFloor());
                table.addWall(w);
                if (sceneService.getScene().findWall(w.getId()).isPresent()) {
                    pushUndo(new UndoAction(w.isDoor() ? "Porta" : "Parede", () -> table.removeWall(w)));
                }
            }

            @Override
            public void remove(com.vttcaseiro.model.Wall w) {
                table.removeWall(w);
                if (sceneService.getScene().findWall(w.getId()).isEmpty()) {
                    pushUndo(new UndoAction("Apagar parede", () -> table.addWall(w)));
                }
            }
            @Override
            public void toggleDoor(com.vttcaseiro.model.Wall w) {
                if (!networkService.isGm() && !mapView.isVisibleToMe(w.midX(), w.midY())) {
                    showError("Você não enxerga essa porta.");
                    return;
                }
                table.toggleDoor(w);
            }

            @Override
            public void editWall(com.vttcaseiro.model.Wall w, String label,
                                 java.util.function.Consumer<com.vttcaseiro.model.Wall> change) {
                table.editWall(w, change);
            }

            @Override
            public void placeLight(double x, double y) {
                com.vttcaseiro.model.MapLight light = new com.vttcaseiro.model.MapLight("Tocha", x, y, 20, 20);
                if (!lightDialog(light, true)) return;
                light.setFloor(sceneService.getViewFloor());
                if (table.addLight(light)) pushUndo(new UndoAction("Luz", () -> table.removeLight(light)));
            }

            @Override
            public void editLight(com.vttcaseiro.model.MapLight light, String label,
                                  java.util.function.Consumer<com.vttcaseiro.model.MapLight> change) {
                table.editLight(light, change);
            }

            @Override
            public void editLightDialog(com.vttcaseiro.model.MapLight light) {
                com.vttcaseiro.model.MapLight copy = new com.vttcaseiro.model.MapLight(light.getName(), light.getX(), light.getY(),
                        light.getBrightFeet(), light.getDimFeet());
                if (!lightDialog(copy, false)) return;
                table.editLight(light, l -> {
                    l.setName(copy.getName());
                    l.setBrightFeet(copy.getBrightFeet());
                    l.setDimFeet(copy.getDimFeet());
                });
            }

            @Override
            public void removeLight(com.vttcaseiro.model.MapLight light) {
                table.removeLight(light);
                pushUndo(new UndoAction("Tirar luz", () -> table.addLight(light)));
            }

            @Override
            public void placeSound(double x, double y) {
                com.vttcaseiro.model.MapSound snd = new com.vttcaseiro.model.MapSound("Som", x, y, 30);
                if (!soundUi.soundDialog(snd, true)) return;
                snd.setFloor(sceneService.getViewFloor());
                if (table.addSound(snd)) pushUndo(new UndoAction("Som no mapa", () -> table.removeSound(snd)));
            }

            @Override
            public void editSound(com.vttcaseiro.model.MapSound snd, String label,
                                  java.util.function.Consumer<com.vttcaseiro.model.MapSound> change) {
                table.editSound(snd, change);
            }

            @Override
            public void editSoundDialog(com.vttcaseiro.model.MapSound snd) {
                com.vttcaseiro.model.MapSound copy = snd.copyAt(0, 0, snd.getFloor());
                if (!soundUi.soundDialog(copy, false)) return;
                table.editSound(snd, x -> {
                    x.setName(copy.getName());
                    x.setSound(copy.getSoundId(), copy.getSoundName());
                    x.setRadiusFeet(copy.getRadiusFeet());
                    x.setVolume(copy.getVolume());
                    x.setMuffled(copy.isMuffled());
                });
            }

            @Override
            public void removeSound(com.vttcaseiro.model.MapSound snd) {
                table.removeSound(snd);
                pushUndo(new UndoAction("Tirar som", () -> table.addSound(snd)));
            }

            @Override
            public void gridArea(double x, double y, double w, double h) {
                onGridArea(x, y, w, h);
            }
        });
        StackPane stack = new StackPane(mapView);
        VBox toolbar = buildFloatingToolbar();
        toolbar.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        toolbar.setPickOnBounds(false);
        stack.getChildren().add(toolbar);
        StackPane.setAlignment(toolbar, Pos.TOP_LEFT);
        StackPane.setMargin(toolbar, new Insets(10));
        // aviso discreto do modo do mestre (Preparar / Construir), no alto do mapa
        modeChip.getStyleClass().add("mode-chip");
        modeChip.setMouseTransparent(true);
        stack.getChildren().add(modeChip);
        StackPane.setAlignment(modeChip, Pos.BOTTOM_CENTER);
        StackPane.setMargin(modeChip, new Insets(0, 0, 14, 0));
        refreshModeChip();
        // fila de turnos: cartoes no alto do mapa, so durante o combate
        initiative.turnQueue.getStyleClass().add("turn-queue");
        initiative.turnQueue.setAlignment(Pos.CENTER);
        initiative.turnQueue.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        initiative.turnQueue.setPickOnBounds(false);
        stack.getChildren().add(initiative.turnQueue);
        // canto de cima a direita: longe da faixa de ferramentas e da caixa de subferramentas
        StackPane.setAlignment(initiative.turnQueue, Pos.TOP_RIGHT);
        StackPane.setMargin(initiative.turnQueue, new Insets(10, 10, 0, 110));
        initiative.refreshTurnQueue();
        diceAnimator = new com.vttcaseiro.view.DiceAnimator();
        stack.getChildren().add(diceAnimator);
        StackPane.setAlignment(diceAnimator, Pos.BOTTOM_CENTER);
        StackPane.setMargin(diceAnimator, new Insets(0, 0, 40, 0));
        diceAnimator.setMaxHeight(110);
        diceTable.setMouseTransparent(true); // dados rolando pelo mapa inteiro (nao pegam clique)
        diceTable.setPickOnBounds(false);
        diceTable.setViewOrder(-5); // por cima dos cartoes e paineis do mapa; abaixo dos avisos (historia, pausa, reconexao)
        stack.getChildren().add(diceTable);
        actionBar.getStyleClass().add("action-bar");
        actionBar.setAlignment(Pos.CENTER);
        actionBar.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        actionBar.setVisible(false);
        actionBar.setManaged(false);
        stack.getChildren().add(actionBar);
        StackPane.setAlignment(actionBar, Pos.BOTTOM_CENTER);
        StackPane.setMargin(actionBar, new Insets(0, 120, 52, 120));
        mapView.setSelectionListener(this::refreshActionBar);
        floorBar.getStyleClass().setAll("floor-bar");
        floorBar.setId("floorBar");
        floorBar.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        stack.getChildren().add(floorBar);
        StackPane.setAlignment(floorBar, Pos.CENTER_RIGHT);
        StackPane.setMargin(floorBar, new Insets(0, 14, 120, 0));
        refreshFloors();
        // relogios e desafios: canto de baixo a direita, longe das ferramentas, dos turnos e da barra de acoes
        miniMap = new com.vttcaseiro.view.MiniMap(mapView);
        miniMap.setEnabled(AppSettings.getBool("minimapa", true) && !lightMode());
        stack.getChildren().add(miniMap);
        StackPane.setAlignment(miniMap, Pos.BOTTOM_LEFT);
        // ao lado da barra de ferramentas da esquerda (antes ficava por cima dela)
        StackPane.setMargin(miniMap, new Insets(0, 0, 14, 14));
        toolbar.widthProperty().addListener((o, a, w) ->
                StackPane.setMargin(miniMap, new Insets(0, 0, 14, w.doubleValue() + 10 + 10)));
        stack.getChildren().add(progressPanel);
        StackPane.setAlignment(progressPanel, Pos.BOTTOM_RIGHT);
        StackPane.setMargin(progressPanel, new Insets(0, 14, 80, 0)); // acima da barra de acoes
        refreshProgress();
        stack.getChildren().add(storyView);
        // na frente do que for posto no mapa depois: cena, pausa e, por ultimo, o aviso de conexao
        storyView.setViewOrder(-10);
        pauseBanner.setViewOrder(-20);
        reconnectBanner.setViewOrder(-30);
        pauseResume.setId("pauseResume");
        pauseResume.getStyleClass().add("button-primary");
        pauseResume.setOnAction(e -> endPause());
        pauseBanner.getChildren().setAll(pauseText(), pauseResume);
        pauseBanner.setId("pauseBanner");
        pauseBanner.getStyleClass().add("pause-banner");
        pauseBanner.setAlignment(Pos.CENTER);
        pauseBanner.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        pauseBanner.setVisible(false);
        stack.getChildren().add(pauseBanner);
        StackPane.setAlignment(pauseBanner, Pos.CENTER);
        reconnectBanner.getStyleClass().add("reconnect-banner");
        reconnectBanner.setMouseTransparent(true);
        reconnectBanner.setVisible(false);
        stack.getChildren().add(reconnectBanner);
        StackPane.setAlignment(reconnectBanner, Pos.CENTER);
        perspectiveBar.getStyleClass().add("perspective-bar");
        perspectiveBar.setAlignment(Pos.CENTER);
        perspectiveBar.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        perspectiveBar.setVisible(false);
        perspectiveBar.setManaged(false);
        stack.getChildren().add(perspectiveBar);
        StackPane.setAlignment(perspectiveBar, Pos.TOP_CENTER);
        StackPane.setMargin(perspectiveBar, new Insets(10, 0, 0, 0));
        turnBanner.getStyleClass().addAll("camera-banner", "turn-banner");
        turnBanner.setStyle("-fx-font-size: 16px; -fx-font-weight: bold;");
        turnBanner.setMouseTransparent(true);
        turnBanner.setVisible(false);
        turnBanner.setViewOrder(-15);
        stack.getChildren().add(turnBanner);
        StackPane.setAlignment(turnBanner, Pos.TOP_CENTER);
        StackPane.setMargin(turnBanner, new Insets(96, 0, 0, 0));
        mapView.setPullHandler(p -> {
            if (!networkService.isGm() || !networkService.isConnected()) return false;
            networkService.sendMapPull(p.getX(), p.getY());
            mapView.centerOn(p.getX(), p.getY(), true);
            logEntries.add(LogEntry.system("Você chamou a atenção de todos pra esse ponto do mapa."));
            return true;
        });
        mapView.setViewListener(this::syncTvView); // so a TV ligada neste computador; os outros nunca
        javafx.scene.Node hint = buildEmptyMapHint();
        stack.getChildren().add(hint);
        StackPane.setAlignment(hint, Pos.CENTER);
        mapStack = stack;
        pinCard = null;
        mapView.setObjectHandler(new MapView.ObjectHandler() {
            @Override public void changed(com.vttcaseiro.model.MapObject o) { table.updateObject(o); }
            @Override public void remove(com.vttcaseiro.model.MapObject o) {
                table.removeObject(o);
                if (sceneService.getScene().findObject(o.getId()).isEmpty()) {
                    pushUndo(new UndoAction("Apagar objeto", () -> table.addObject(o)));
                }
            }
            @Override public void reorder(com.vttcaseiro.model.MapObject o, boolean toFront) { table.reorderObject(o, toFront); }
            @Override public void changeImage(com.vttcaseiro.model.MapObject o) { onChangeObjectImage(o); }
            @Override public void duplicate(com.vttcaseiro.model.MapObject o) {
                double c = sceneService.getScene().getGrid().getCellSize();
                com.vttcaseiro.model.MapObject copy = o.duplicate(c / 2, c / 2);
                copy.setFloor(sceneService.getViewFloor());
                if (table.addObject(copy)) pushUndo(new UndoAction("Duplicar objeto", () -> table.removeObject(copy)));
            }
        });
        mapView.setObjectEditing(objectEditMode && networkService.isGm());
        mapView.setMarkHandler(new MapView.MarkHandler() {
            @Override public List<com.vttcaseiro.library.PrivateMarks.Mark> marks() { return privateMarks().get(marksKey()); }
            @Override public void create(double x, double y) { editPrivateMark(new com.vttcaseiro.library.PrivateMarks.Mark(x, y, ""), true); }
            @Override public void open(com.vttcaseiro.library.PrivateMarks.Mark mark) { editPrivateMark(mark, false); }
            @Override public void moved(com.vttcaseiro.library.PrivateMarks.Mark mark, double x, double y) {
                mark.setPosition(x, y);
                privateMarks().put(marksKey(), mark);
                mapView.redrawMarks();
            }
        });
        mapView.setPinHandler(new MapView.PinHandler() {
            @Override public void create(double x, double y) { onCreatePin(x, y); }
            @Override public void open(com.vttcaseiro.model.MapPin pin) { showPinCard(pin); }
            @Override public void moved(com.vttcaseiro.model.MapPin pin, double x, double y) { table.movePin(pin, x, y); }
            @Override public void edit(com.vttcaseiro.model.MapPin pin) { if (editPinDialog(pin, false)) table.updatePin(pin); }
            @Override public void lock(com.vttcaseiro.model.MapPin pin, boolean locked) { table.lockPins(List.of(pin), locked); }
            @Override public void remove(com.vttcaseiro.model.MapPin pin) {
                table.removePin(pin);
                if (sceneService.getScene().findPin(pin.getId()).isEmpty()) {
                    pushUndo(new UndoAction("Apagar pin", () -> table.addPin(pin)));
                }
            }
        });
        if (networkService.isGm() && sceneService.getScene().isHiddenFromPlayers()) {
            // cena escondida (preparando): faixa pro mestre lembrar e liberar num clique
            Label hiddenNote = new Label("Cena escondida dos jogadores (eles veem só um aviso)",
                    com.vttcaseiro.view.Icons.icon("hidden", 14));
            Button show = new Button("Mostrar aos jogadores");
            show.getStyleClass().add("button-primary");
            show.setOnAction(e -> setSceneHidden(false));
            HBox curtainBar = new HBox(10, hiddenNote, show);
            curtainBar.setAlignment(Pos.CENTER);
            curtainBar.getStyleClass().add("curtain-bar");
            curtainBar.setStyle("-fx-background-color: -c-surface; -fx-border-color: -c-accent; -fx-border-radius: 8;"
                    + " -fx-background-radius: 8; -fx-padding: 6 12 6 12;");
            curtainBar.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
            curtainBar.setPickOnBounds(false);
            stack.getChildren().add(curtainBar);
            StackPane.setAlignment(curtainBar, Pos.TOP_CENTER);
            StackPane.setMargin(curtainBar, new Insets(10, 0, 0, 0));
        }
        if (!sceneTrail.isEmpty() && networkService.isGm()) {
            Button back = new Button("Voltar para " + sceneTrail.peek(), com.vttcaseiro.view.Icons.icon("back", 14));
            back.getStyleClass().addAll("button-primary", "map-back-button");
            back.setOnAction(e -> {
                String prev = sceneTrail.pop();
                onOpenMapFromMesa(prev);
            });
            back.setTooltip(new Tooltip("Volta pro mapa de onde você veio pelo pin"));
            stack.getChildren().add(back);
            StackPane.setAlignment(back, Pos.BOTTOM_LEFT);
            StackPane.setMargin(back, new Insets(0, 0, 18, 18));
        }
        boolean keepView = keepViewOnce;
        keepViewOnce = false;
        MapView built = mapView;
        double zoomBefore = built.getZoom();
        javafx.animation.PauseTransition fitLater = new javafx.animation.PauseTransition(javafx.util.Duration.millis(200));
        fitLater.setOnFinished(ev -> {
            // mapa maior que a tela (mapa-mundo): comeca mostrando ele inteiro
            if (keepView) return; // a mesma cena de antes: fica onde estava
            whenSized(built, () -> fitNewMap(built, zoomBefore));
        });
        fitLater.play();
        return stack;
    }

    /** Agora, se o mapa ja tem tamanho na tela; senao, uma vez, assim que tiver. */
    static void whenSized(MapView map, Runnable action) {
        if (map.getWidth() > 0 && map.getHeight() > 0) {
            action.run();
            return;
        }
        javafx.beans.value.ChangeListener<Number> sized = new javafx.beans.value.ChangeListener<>() {
            @Override
            public void changed(javafx.beans.value.ObservableValue<? extends Number> o, Number a, Number b) {
                if (map.getWidth() <= 0 || map.getHeight() <= 0) return;
                map.widthProperty().removeListener(this);
                map.heightProperty().removeListener(this);
                Platform.runLater(action); // depois de a tela acabar de se arrumar
            }
        };
        map.widthProperty().addListener(sized);
        map.heightProperty().addListener(sized);
    }

    /** So no mapa que pediu, e se ninguem mexeu no zoom (num PC lento isto roda bem depois de o mapa abrir). */
    void fitNewMap(MapView built, double zoomBefore) {
        if (mapView != built || built.getZoom() != zoomBefore) return;
        if (built.backgroundImage() != null
                && (built.mapWidth() > built.getWidth() * 1.3 || built.mapHeight() > built.getHeight() * 1.3)) {
            built.fitToView();
        }
    }

    private VBox buildFloatingToolbar() {
        javafx.scene.layout.FlowPane box = new javafx.scene.layout.FlowPane(6, 6);
        box.setAlignment(Pos.CENTER_LEFT);
        Button addTokenBtn = new Button("+ Token");
        addTokenBtn.getStyleClass().add("tool-button");
        addTokenBtn.setOnAction(e -> onAddToken());
        Button addTokenFromGalleryBtn = new Button("Galeria");
        addTokenFromGalleryBtn.getStyleClass().add("tool-button");
        addTokenFromGalleryBtn.setOnAction(e -> onAddTokenFromGallery());
        Button npcBtn = new Button("NPC");
        npcBtn.getStyleClass().add("tool-button");
        npcBtn.setOnAction(e -> quickNpc.onQuickNpc());
        npcBtn.setTooltip(new Tooltip("NPC rápido: nome, retrato, CA, PV e um ataque -- vira ficha de monstro e token"));
        Button undoBtn = new Button("Desfazer");
        undoBtn.getStyleClass().add("tool-button");
        undoBtn.setOnAction(e -> onUndo());
        Button centerBtn = new Button("Centralizar");
        centerBtn.getStyleClass().add("tool-button");
        centerBtn.setOnAction(e -> mapView.resetView());
        ToggleButton measureBtn = new ToggleButton("Medir");
        measureBtn.getStyleClass().add("tool-button");

        ComboBox<String> templateShapeCombo = new ComboBox<>(
                FXCollections.observableArrayList("Circulo", "Cone", "Linha", "Cubo"));
        templateShapeCombo.setValue("Circulo");
        ToggleButton templateBtn = new ToggleButton("Área");
        templateBtn.getStyleClass().add("tool-button");
        Button clearTemplateBtn = new Button("Limpar");
        clearTemplateBtn.getStyleClass().add("tool-button");

        // Medir e Area sao exclusivos -- os dois usam o mesmo
        // clique-e-arraste com o botao esquerdo no mapa vazio, ligar os
        // dois ao mesmo tempo so confundiria qual ferramenta responde.
        measureBtn.setOnAction(e -> {
            if (measureBtn.isSelected()) {
                templateBtn.setSelected(false);
            }
            mapView.setMeasuring(measureBtn.isSelected());
            mapView.setTemplating(templateBtn.isSelected(), templateShapeCombo.getValue());
        });
        templateBtn.setOnAction(e -> {
            if (templateBtn.isSelected()) {
                measureBtn.setSelected(false);
            }
            mapView.setMeasuring(measureBtn.isSelected());
            mapView.setTemplating(templateBtn.isSelected(), templateShapeCombo.getValue());
        });
        templateShapeCombo.setOnAction(e -> mapView.setTemplateShapeType(templateShapeCombo.getValue()));
        clearTemplateBtn.setOnAction(e -> mapView.clearTemplate());
        Button effectImageBtn = new Button("Imagem");
        effectImageBtn.getStyleClass().add("tool-button");
        effectImageBtn.setOnAction(e -> onEffectImage());

        // --- Neblina de guerra (mestre) ---
        Label fogLabel = new Label("NEBLINA");
        fogLabel.getStyleClass().add("tool-group-label");
        ToggleButton fogRevealBtn = new ToggleButton("Revelar");
        fogRevealBtn.getStyleClass().add("tool-button");
        ToggleButton fogCoverBtn = new ToggleButton("Cobrir");
        fogCoverBtn.getStyleClass().add("tool-button");
        Button fogAllBtn = new Button("Revelar tudo");
        fogAllBtn.getStyleClass().add("tool-button");
        Button fogNoneBtn = new Button("Cobrir tudo");
        fogNoneBtn.getStyleClass().add("tool-button");
        CheckBox fogOn = new CheckBox("Ligada");
        fogOn.setSelected(sceneService.getScene().fogAt(sceneService.getViewFloor()).isEnabled());
        scenesFogButtons = () -> fogOn.setSelected(sceneService.getScene().fogAt(sceneService.getViewFloor()).isEnabled());
        Runnable applyTools = () -> {
            fogToolMode = fogRevealBtn.isSelected() ? Boolean.TRUE : fogCoverBtn.isSelected() ? Boolean.FALSE : null;
            mapView.setFogTool(fogToolMode, table::editFog);
            mapView.setMeasuring(measureBtn.isSelected());
            mapView.setTemplating(templateBtn.isSelected(), templateShapeCombo.getValue());
        };
        // As ferramentas de arrastar no mapa vazio sao exclusivas.
        fogRevealBtn.setOnAction(e -> {
            if (fogRevealBtn.isSelected()) { fogCoverBtn.setSelected(false); measureBtn.setSelected(false); templateBtn.setSelected(false); }
            applyTools.run();
        });
        fogCoverBtn.setOnAction(e -> {
            if (fogCoverBtn.isSelected()) { fogRevealBtn.setSelected(false); measureBtn.setSelected(false); templateBtn.setSelected(false); }
            applyTools.run();
        });
        measureBtn.addEventHandler(javafx.event.ActionEvent.ACTION, e -> {
            if (measureBtn.isSelected()) { fogRevealBtn.setSelected(false); fogCoverBtn.setSelected(false); applyTools.run(); }
        });
        templateBtn.addEventHandler(javafx.event.ActionEvent.ACTION, e -> {
            if (templateBtn.isSelected()) { fogRevealBtn.setSelected(false); fogCoverBtn.setSelected(false); applyTools.run(); }
        });
        fogAllBtn.setOnAction(e -> {
            if (sceneService.getScene().getGrid().isHex()) table.editFogCells(mapView.allHexCells(), true);
            else table.revealAllFog(mapView.gridCols(), mapView.gridRows());
        });
        fogNoneBtn.setOnAction(e -> table.coverAllFog());
        fogOn.setOnAction(e -> table.setFogEnabled(fogOn.isSelected()));
        sceneService.addListener(new SceneService.SceneChangeListener() {
            @Override public void onFogChanged() {
                fogOn.setSelected(sceneService.getScene().fogAt(sceneService.getViewFloor()).isEnabled());
            }
            @Override public void onSceneReplaced(SceneModel s) { fogOn.setSelected(s.fogAt(sceneService.getViewFloor()).isEnabled()); }
        });
        HBox fogBox = toolGroup(fogLabel, fogOn, fogRevealBtn, fogCoverBtn, fogAllBtn, fogNoneBtn);
        // Jogador nao mexe na neblina: os controles somem pra quem nao e mestre.
        Runnable gmOnly = () -> {
            boolean gm = networkService.isGm(); // (a categoria "Neblina" some pra jogador)
        };
        networkService.statusProperty().addListener((o, a, b) -> Platform.runLater(gmOnly));
        gmOnly.run();

        // --- Desenho livre / texto / borracha (todos veem; cada um apaga os seus, o mestre apaga tudo) ---
        Label drawLabel = new Label("DESENHO");
        drawLabel.getStyleClass().add("tool-group-label");
        ToggleButton penBtn = new ToggleButton("Lápis");
        penBtn.getStyleClass().add("tool-button");
        ToggleButton textBtn = new ToggleButton("Texto");
        textBtn.getStyleClass().add("tool-button");
        ToggleButton eraserBtn = new ToggleButton("Borracha");
        eraserBtn.getStyleClass().add("tool-button");
        ToggleButton rectBtn = new ToggleButton("Retângulo");
        rectBtn.getStyleClass().add("tool-button");
        ToggleButton circleBtn = new ToggleButton("Círculo");
        circleBtn.getStyleClass().add("tool-button");
        ToggleButton arrowBtn = new ToggleButton("Seta");
        arrowBtn.getStyleClass().add("tool-button");
        javafx.scene.control.ColorPicker colorPicker = new javafx.scene.control.ColorPicker(
                javafx.scene.paint.Color.web("#E2483F"));
        colorPicker.getStyleClass().addAll("button", "tool-color");
        colorPicker.setTooltip(new Tooltip("Cor do lápis e do texto"));
        Button clearDrawBtn = new Button("Limpar");
        clearDrawBtn.getStyleClass().add("tool-button");
        tip(penBtn, "Arraste no mapa para desenhar");
        tip(textBtn, "Clique no mapa para escrever um texto");
        tip(eraserBtn, "Clique num desenho para apagar (os seus; o mestre apaga qualquer um)");
        tip(rectBtn, "Arraste de um canto ao outro pra marcar uma área");
        tip(circleBtn, "Arraste do centro até a borda");
        tip(arrowBtn, "Arraste de onde pra onde (mostrar um caminho, uma direção)");
        tip(clearDrawBtn, "Apaga os seus desenhos (o mestre apaga todos)");
        MapView.DrawHandler drawHandler = new MapView.DrawHandler() {
            @Override
            public void add(com.vttcaseiro.model.Drawing d) {
                d.setFloor(sceneService.getViewFloor());
                table.addDrawing(d);
                if (sceneService.getScene().findDrawing(d.getId()).isPresent()) {
                    pushUndo(new UndoAction("Desenho", () -> table.removeDrawing(d)));
                }
            }

            @Override
            public void remove(com.vttcaseiro.model.Drawing d) {
                table.removeDrawing(d);
                if (sceneService.getScene().findDrawing(d.getId()).isEmpty()) {
                    pushUndo(new UndoAction("Apagar desenho", () -> table.addDrawing(d)));
                }
            }
        };
        Runnable applyDraw = () -> mapView.setDrawTool(penBtn.isSelected() ? MapView.TOOL_PEN
                : textBtn.isSelected() ? MapView.TOOL_TEXT : eraserBtn.isSelected() ? MapView.TOOL_ERASER
                : rectBtn.isSelected() ? MapView.TOOL_RECT : circleBtn.isSelected() ? MapView.TOOL_CIRCLE
                : arrowBtn.isSelected() ? MapView.TOOL_ARROW : null,
                drawHandler);
        List<ToggleButton> drawToggles = List.of(penBtn, textBtn, eraserBtn, rectBtn, circleBtn, arrowBtn);
        for (ToggleButton t : drawToggles) {
            t.setOnAction(e -> {
                if (t.isSelected()) {
                    for (ToggleButton o : drawToggles) if (o != t) o.setSelected(false);
                    measureBtn.setSelected(false);
                    templateBtn.setSelected(false);
                    fogRevealBtn.setSelected(false);
                    fogCoverBtn.setSelected(false);
                    applyTools.run();
                }
                applyDraw.run();
            });
        }
        for (ToggleButton other : List.of(measureBtn, templateBtn, fogRevealBtn, fogCoverBtn)) {
            other.addEventHandler(javafx.event.ActionEvent.ACTION, e -> {
                if (other.isSelected()) {
                    drawToggles.forEach(t -> t.setSelected(false));
                    applyDraw.run();
                }
            });
        }
        colorPicker.setOnAction(e -> {
            javafx.scene.paint.Color c = colorPicker.getValue();
            mapView.setDrawColor(String.format("#%02X%02X%02X", (int) Math.round(c.getRed() * 255),
                    (int) Math.round(c.getGreen() * 255), (int) Math.round(c.getBlue() * 255)));
        });
        clearDrawBtn.setOnAction(e -> {
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION, networkService.isGm()
                    ? "Apagar TODOS os desenhos desta cena?" : "Apagar os seus desenhos desta cena?");
            confirm.setHeaderText(null);
            confirm.initOwner(stage);
            confirm.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).ifPresent(b -> {
                String me = networkService.getPlayerId();
                List<com.vttcaseiro.model.Drawing> gone = new java.util.ArrayList<>();
                for (com.vttcaseiro.model.Drawing d : sceneService.getScene().getDrawings()) {
                    if (networkService.isGm() || java.util.Objects.equals(d.getOwnerId(), me)) gone.add(d);
                }
                if (table.clearDrawings() > 0) {
                    pushUndo(new UndoAction("Limpar desenhos", () -> gone.forEach(table::addDrawing)));
                }
            });
        });

        // --- Paredes, portas e visao dinamica (mestre) ---
        Label wallLabel = new Label("PAREDES");
        wallLabel.getStyleClass().add("tool-group-label");
        ToggleButton wallBtn = new ToggleButton("Parede");
        wallBtn.getStyleClass().add("tool-button");
        ToggleButton doorBtn = new ToggleButton("Porta");
        doorBtn.getStyleClass().add("tool-button");
        ToggleButton wallEraseBtn = new ToggleButton("Apagar");
        wallEraseBtn.getStyleClass().add("tool-button");
        ToggleButton windowBtn = new ToggleButton("Janela");
        windowBtn.getStyleClass().add("tool-button");
        ToggleButton veilBtn = new ToggleButton("Cortina");
        veilBtn.getStyleClass().add("tool-button");
        ToggleButton lightBtn = new ToggleButton("Luz");
        lightBtn.getStyleClass().add("tool-button");
        ToggleButton zoneBtn = new ToggleButton("Zona");
        zoneBtn.getStyleClass().add("tool-button");
        ToggleButton soundBtn = new ToggleButton("Som");
        soundBtn.getStyleClass().add("tool-button");
        tip(soundBtn, "Clique no mapa pra pôr um som preso ali (fogueira, cachoeira, taverna): cada um ouve mais alto "
                + "perto, some no fim do raio, parede abafa. Botão direito nele: ligar/desligar, editar, tirar.");
        CheckBox visionOn = new CheckBox("Visão");
        CheckBox darkOn = new CheckBox("Escuro");
        CheckBox dimOn = new CheckBox("Penumbra");
        CheckBox fogVisionOn = new CheckBox("Neblina pela visão");
        CheckBox previewOn = new CheckBox("Prévia");
        tip(wallBtn, "Arraste para desenhar uma parede (gruda nas pontas e na grade). Bloqueia visão e movimento.");
        tip(doorBtn, "Arraste para desenhar uma porta. Qualquer um clica nela para abrir/fechar.");
        tip(wallEraseBtn, "Clique perto de uma parede/porta para apagar");
        tip(windowBtn, "Arraste para desenhar uma janela, grade ou rio: deixa ver, não deixa passar.");
        tip(veilBtn, "Arraste para desenhar uma cortina, névoa ou fumaça: tapa a vista, mas deixa passar.");
        tip(zoneBtn, "Arraste um retângulo: armadilha, portal pra outra cena, área de dano, terreno difícil ou aviso. "
                + "Com a ferramenta ligada, clique numa zona pra editar (botão direito: apagar).");
        tip(lightBtn, "Clique no mapa pra pôr uma luz fixa (tocha na parede, fogueira, lustre). Botão direito nela: "
                + "acender/apagar, editar, tirar. Botão direito numa porta: trancar ou tornar secreta.");
        tip(visionOn, "Visão dinâmica: cada jogador vê só o que os tokens dele enxergam");
        tip(darkOn, "Cena escura: só enxerga até a visão no escuro / luz do token (botão direito > Visão e luz)");
        tip(previewOn, "Mostra pra você a escuridão que os jogadores veem");
        tip(dimOn, "Cena em penumbra (crepúsculo, luar): todos veem, mais escuro; visão no escuro enxerga como luz plena");
        tip(fogVisionOn, "A neblina se abre sozinha onde os tokens dos jogadores enxergam (e fica aberta)");
        Runnable syncVisionBoxes = () -> {
            visionOn.setSelected(sceneService.getScene().isVisionEnabled());
            darkOn.setSelected(sceneService.getScene().isDark());
            dimOn.setSelected(sceneService.getScene().isDim());
            fogVisionOn.setSelected(sceneService.getScene().isFogByVision());
        };
        syncVisionBoxes.run();
        Runnable applyVision = () -> table.setVisionSettings(visionOn.isSelected(), darkOn.isSelected(),
                dimOn.isSelected(), fogVisionOn.isSelected());
        visionOn.setOnAction(e -> applyVision.run());
        darkOn.setOnAction(e -> {
            if (darkOn.isSelected()) dimOn.setSelected(false);
            applyVision.run();
        });
        dimOn.setOnAction(e -> {
            if (dimOn.isSelected()) darkOn.setSelected(false);
            applyVision.run();
        });
        fogVisionOn.setOnAction(e -> applyVision.run());
        previewOn.setOnAction(e -> mapView.setGmPreview(previewOn.isSelected()));
        sceneService.addListener(new SceneService.SceneChangeListener() {
            @Override public void onWallsChanged() { syncVisionBoxes.run(); }
        });
        ToggleButton markBtn = new ToggleButton("Minha marca", com.vttcaseiro.view.Icons.icon("pin", 14));
        markBtn.getStyleClass().add("tool-button");
        tip(markBtn, "Clique no mapa pra deixar uma marca só sua (ex.: \"baú que não abrimos\"). Fica neste computador, "
                + "ninguém mais vê. Clique na marca pra editar ou tirar; arraste pra mover.");
        ToggleButton pinBtn = new ToggleButton("Colocar pin", com.vttcaseiro.view.Icons.icon("pin", 14));
        pinBtn.getStyleClass().add("tool-button");
        tip(pinBtn, "Clique no mapa pra criar um pin (cidade, loja, perigo...). Pin pode abrir outra cena.");
        Runnable applyWall = () -> {
            mapView.setWallTool(wallBtn.isSelected() ? MapView.TOOL_WALL
                    : doorBtn.isSelected() ? MapView.TOOL_DOOR : windowBtn.isSelected() ? MapView.TOOL_WINDOW
                    : veilBtn.isSelected() ? MapView.TOOL_VEIL
                    : lightBtn.isSelected() ? MapView.TOOL_LIGHT : soundBtn.isSelected() ? MapView.TOOL_SOUND
                    : wallEraseBtn.isSelected() ? MapView.TOOL_WALL_ERASE
                    : zoneBtn.isSelected() ? MapView.TOOL_ZONE : null);
            mapView.setPinTool(pinBtn.isSelected());
            mapView.setMarkTool(markBtn.isSelected());
        };
        // Todas as ferramentas de arrastar no mapa vazio sao exclusivas entre si.
        List<ToggleButton> allTools = List.of(measureBtn, templateBtn, fogRevealBtn, fogCoverBtn,
                penBtn, textBtn, eraserBtn, rectBtn, circleBtn, arrowBtn, wallBtn, doorBtn, windowBtn, veilBtn, lightBtn, soundBtn, wallEraseBtn, zoneBtn, pinBtn, markBtn);
        for (ToggleButton t : allTools) {
            t.addEventHandler(javafx.event.ActionEvent.ACTION, e -> {
                if (t.isSelected()) for (ToggleButton o : allTools) if (o != t) o.setSelected(false);
                applyTools.run();
                applyDraw.run();
                applyWall.run();
            });
        }
        // desenhar fica a vista; as opcoes de visao/luz da cena num menu "Visão"
        javafx.scene.control.MenuButton visionMenu = new javafx.scene.control.MenuButton("Visão",
                com.vttcaseiro.view.Icons.icon("target", 14));
        visionMenu.getStyleClass().add("tool-button");
        visionMenu.setTooltip(new Tooltip("Visão dinâmica, escuro/penumbra, neblina pela visão e prévia do jogador"));
        for (CheckBox cb : List.of(visionOn, darkOn, dimOn, fogVisionOn, previewOn)) {
            javafx.scene.control.CustomMenuItem item = new javafx.scene.control.CustomMenuItem(cb, false);
            cb.getStyleClass().add("menu-check");
            visionMenu.getItems().add(item);
        }
        javafx.scene.control.MenuButton prefabMenu = new javafx.scene.control.MenuButton("Conjuntos");
        prefabMenu.getStyleClass().add("tool-button");
        prefabMenu.setTooltip(new Tooltip("Conjuntos prontos (acampamento, taverna, ponte): guarde objetos, paredes, portas e "
                + "luzes de uma área e carimbe em qualquer cena desta mesa. Esc para de carimbar."));
        prefabMenu.setOnShowing(e -> {
            prefabMenu.getItems().clear();
            javafx.scene.control.MenuItem saveArea = new javafx.scene.control.MenuItem("Guardar uma área (arraste um retângulo)");
            saveArea.setOnAction(a -> {
                if (!masterOnly("guarda conjuntos")) return;
                toolsOff.run();
                mapView.setWallTool(MapView.TOOL_PREFAB);
                logEntries.add(LogEntry.system("Arraste um retângulo em volta do que vai no conjunto (Esc cancela)."));
            });
            prefabMenu.getItems().add(saveArea);
            List<String> names = new com.vttcaseiro.library.PrefabStore(mesaRepository.getRoot()).names();
            if (!names.isEmpty()) {
                prefabMenu.getItems().add(new javafx.scene.control.SeparatorMenuItem());
                javafx.scene.control.Menu del = new javafx.scene.control.Menu("Apagar");
                for (String n : names) {
                    javafx.scene.control.MenuItem place = new javafx.scene.control.MenuItem("Carimbar: " + n);
                    place.setMnemonicParsing(false);
                    place.setOnAction(a -> startStamping(n));
                    prefabMenu.getItems().add(place);
                    javafx.scene.control.MenuItem gone = new javafx.scene.control.MenuItem(n);
                    gone.setMnemonicParsing(false);
                    gone.setOnAction(a -> {
                        try {
                            new com.vttcaseiro.library.PrefabStore(mesaRepository.getRoot()).delete(n);
                            logEntries.add(LogEntry.system("Conjunto apagado: " + n + "."));
                        } catch (IOException ex) {
                            showError("Não deu pra apagar: " + ex.getMessage());
                        }
                    });
                    del.getItems().add(gone);
                }
                prefabMenu.getItems().addAll(new javafx.scene.control.SeparatorMenuItem(), del);
            }
        });
        HBox wallBox = toolGroup(wallLabel, wallBtn, doorBtn, windowBtn, veilBtn, lightBtn, soundBtn, zoneBtn, wallEraseBtn, visionMenu, prefabMenu);
        toolHotkeys = List.of(measureBtn, templateBtn, penBtn, textBtn, eraserBtn, fogRevealBtn, fogCoverBtn, wallBtn, doorBtn);
        toolsOff = () -> {
            allTools.forEach(t -> t.setSelected(false));
            applyTools.run();
            applyDraw.run();
            applyWall.run();
        };
        Runnable wallGmOnly = () -> {
            boolean gm = networkService.isGm(); // (a categoria "Paredes" some pra jogador)
            if (!gm) {
                for (ToggleButton t : List.of(wallBtn, doorBtn, windowBtn, veilBtn, lightBtn, wallEraseBtn, zoneBtn)) t.setSelected(false);
                applyWall.run();
            }
        };
        networkService.statusProperty().addListener((o, a, b) -> Platform.runLater(() -> {
            wallGmOnly.run();
            mapView.redrawWalls();
        }));
        wallGmOnly.run();

        tip(addTokenBtn, "Novo token com imagem do computador");
        tip(addTokenFromGalleryBtn, "Novo token com imagem da galeria da mesa");
        tip(undoBtn, "Desfaz a última mudança num token (Ctrl+Z)");
        tip(centerBtn, "Volta o zoom e centraliza o mapa");
        tip(measureBtn, "Arraste no mapa para medir distância");
        tip(templateBtn, "Arraste no mapa para marcar uma área de efeito");
        tip(clearTemplateBtn, "Apaga a área marcada");
        tip(effectImageBtn, "Põe uma imagem (JPG, PNG ou GIF animado) cobrindo a área marcada -- vira um objeto do mapa "
                + "que todos veem. Cone e linha: use imagem apontando pra direita.");
        tip(fogRevealBtn, "Arraste no mapa para revelar uma área aos jogadores");
        tip(fogCoverBtn, "Arraste no mapa para esconder uma área");
        tip(fogAllBtn, "Revela o mapa inteiro");
        tip(fogNoneBtn, "Cobre o mapa inteiro");
        templateShapeCombo.setTooltip(new Tooltip("Formato da área de efeito"));

        Label targetsLabel = new Label("ALVOS: nenhum");
        targetsLabel.getStyleClass().add("tool-group-label");
        Button clearTargetsBtn = new Button("Limpar");
        clearTargetsBtn.getStyleClass().add("tool-button");
        clearTargetsBtn.setOnAction(e -> mapView.clearTargets());
        tip(clearTargetsBtn, "Tira a mira de todos os tokens");
        targetsLabel.setTooltip(new Tooltip("Ctrl+clique num token (ou botão direito > Mirar) marca o alvo."
                + " Ataques comparam com a CA dele e o dano cai em quem foi acertado."));
        mapView.setTargetListener(() -> {
            List<TokenModel> t = mapView.getTargets();
            targetsLabel.setText(t.isEmpty() ? "ALVOS: nenhum" : "ALVOS: " + String.join(", ",
                    t.stream().map(TokenModel::getName).toList()));
        });

        // --- Pins (mestre) ---
        Label pinHint = new Label("Clique no mapa: novo pin  \u2022  clique num pin: ver  \u2022  arraste: mover"
                + "  \u2022  botão direito: editar");
        pinHint.getStyleClass().add("tool-group-label");
        HBox pinBox = toolGroup(pinBtn, infoIcon(pinHint.getText()));

        // Linha de cima: categorias. So a categoria aberta mostra os botoes dela (embaixo),
        // assim o mapa fica livre e cada coisa tem um lugar facil de achar.
        HBox tokenBox = toolGroup(addTokenBtn, addTokenFromGalleryBtn, npcBtn);
        HBox measureBox = toolGroup(measureBtn, templateShapeCombo, templateBtn, clearTemplateBtn, effectImageBtn, markBtn);
        HBox drawBox = toolGroup(penBtn, rectBtn, circleBtn, arrowBtn, textBtn, eraserBtn, colorPicker, clearDrawBtn);
        drawLabel.setVisible(false);
        drawLabel.setManaged(false);
        fogLabel.setVisible(false);
        fogLabel.setManaged(false);
        wallLabel.setVisible(false);
        wallLabel.setManaged(false);
        Button objFromFile = new Button("Do computador...", com.vttcaseiro.view.Icons.icon("upload", 14));
        objFromFile.getStyleClass().add("tool-button");
        objFromFile.setOnAction(e -> onAddObjectFromFile());
        Button objFromGallery = new Button("Da galeria...");
        objFromGallery.getStyleClass().add("tool-button");
        objFromGallery.setOnAction(e -> new ImageGalleryView(imageAssetService, this::addObjectFromAsset).show());
        ToggleButton objEdit = new ToggleButton("Editar objetos");
        objEdit.getStyleClass().add("tool-button");
        objEdit.setSelected(objectEditMode);
        objEdit.setOnAction(e -> {
            objectEditMode = objEdit.isSelected();
            mapView.setObjectEditing(objectEditMode);
        });
        tip(objFromFile, "Uma imagem (PNG com fundo transparente fica melhor): mesa, arvore, bau, carroca...");
        tip(objEdit, "Ligado: arraste pra mover, Ctrl+roda muda o tamanho, Shift+roda gira, botão direito: mais opções."
                + " Desligado: os objetos viram cenário (cliques passam pro mapa).");
        Label objHint = new Label("Ctrl+roda: tamanho  \u2022  Shift+roda: girar  \u2022  Alt: solta fora da grade");
        objHint.getStyleClass().add("tool-group-label");
        HBox objectBox = toolGroup(objFromFile, objFromGallery, objEdit, infoIcon(objHint.getText()));
        String[][] cats = {{"Tokens", "party"}, {"Medir", "ruler"}, {"Desenho", "brush"}, {"Pins", "pin"},
                {"Objetos", "objects"}, {"Neblina", "cloud"}, {"Paredes", "wall"}};
        HBox[] panels = {tokenBox, measureBox, drawBox, pinBox, objectBox, fogBox, wallBox};
        StackPane panelHolder = new StackPane();
        panelHolder.setAlignment(Pos.CENTER_LEFT);
        for (HBox p : panels) {
            p.setVisible(false);
            p.setManaged(false);
            panelHolder.getChildren().add(p);
        }
        panelHolder.setVisible(false);
        panelHolder.setManaged(false);
        javafx.scene.control.ToggleGroup catGroup = new javafx.scene.control.ToggleGroup();
        ToggleButton[] catButtons = new ToggleButton[cats.length];
        java.util.function.IntConsumer showCat = i -> {
            for (int k = 0; k < panels.length; k++) {
                boolean on = k == i;
                panels[k].setVisible(on);
                panels[k].setManaged(on);
            }
            panelHolder.setVisible(i >= 0);
            panelHolder.setManaged(i >= 0);
            toolFlyTitle.setText(i >= 0 ? cats[i][0] : "");
            toolFlyHeader.setVisible(i >= 0);
            toolFlyHeader.setManaged(i >= 0);
        };
        for (int i = 0; i < cats.length; i++) {
            int idx = i;
            ToggleButton cb = new ToggleButton(cats[i][0], com.vttcaseiro.view.Icons.icon(cats[i][1], 14));
            cb.getStyleClass().addAll("tool-button", "tool-category");
            cb.setToggleGroup(catGroup);
            cb.setOnAction(e -> {
                // trocar/fechar categoria desliga a ferramenta que estava ligada (nada fica ativo escondido)
                toolsOff.run();
                showCat.accept(cb.isSelected() ? idx : -1);
            });
            catButtons[i] = cb;
        }
        tip(catButtons[0], "Criar tokens: imagem do computador, da galeria ou NPC rápido");
        refreshToolKeyTips = () -> {
            java.util.function.Function<String, String> k = a -> Keybindings.label(Keybindings.comboFor(a));
            tip(catButtons[1], "Régua e áreas de efeito (teclas " + k.apply("tool.1") + " e " + k.apply("tool.2") + ")");
            tip(catButtons[2], "Lápis, texto e borracha, todos podem (teclas " + k.apply("tool.3") + ", " + k.apply("tool.4")
                    + " e " + k.apply("tool.5") + ")");
            tip(catButtons[5], "Neblina de guerra, mestre (teclas " + k.apply("tool.6") + " e " + k.apply("tool.7") + ")");
            tip(catButtons[6], "Paredes, portas e visão, mestre (teclas " + k.apply("tool.8") + " e " + k.apply("tool.9")
                    + "). Esc desliga a ferramenta");
        };
        tip(catButtons[3], "Pins: pontos de informação que podem abrir outro mapa");
        tip(catButtons[4], "Objetos soltos no mapa: móveis, árvores, baús (mestre)");
        refreshToolKeyTips.run();
        // Atalho de teclado (1-9) liga uma ferramenta: abre a categoria dela tambem.
        java.util.Map<ToggleButton, Integer> catOf = new java.util.HashMap<>();
        for (ToggleButton t : List.of(measureBtn, templateBtn, markBtn)) catOf.put(t, 1);
        for (ToggleButton t : List.of(penBtn, textBtn, eraserBtn, rectBtn, circleBtn, arrowBtn)) catOf.put(t, 2);
        catOf.put(pinBtn, 3);
        for (ToggleButton t : List.of(fogRevealBtn, fogCoverBtn)) catOf.put(t, 5);
        for (ToggleButton t : List.of(wallBtn, doorBtn, windowBtn, veilBtn, lightBtn, wallEraseBtn)) catOf.put(t, 6);
        catOf.forEach((t, c) -> t.selectedProperty().addListener((o, was, now) -> {
            if (now && !catButtons[c].isSelected()) {
                catButtons[c].setSelected(true);
                showCat.accept(c);
            }
        }));
        Runnable catGmOnly = () -> {
            boolean gm = networkService.isGm();
            for (int c : new int[]{3, 4, 5, 6}) {
                catButtons[c].setVisible(gm);
                catButtons[c].setManaged(gm);
                if (!gm && catButtons[c].isSelected()) {
                    catButtons[c].setSelected(false);
                    showCat.accept(-1);
                }
            }
            if (!gm) { pinBtn.setSelected(false); applyWall.run(); }
            // espectador: so olha e mede (Tokens e Desenho mudariam a mesa e o servidor recusaria)
            boolean watching = networkService.isSpectator();
            for (int c : new int[]{0, 2}) {
                catButtons[c].setVisible(!watching);
                catButtons[c].setManaged(!watching);
                if (watching && catButtons[c].isSelected()) {
                    catButtons[c].setSelected(false);
                    showCat.accept(-1);
                }
            }
            undoBtn.setVisible(!watching);
            undoBtn.setManaged(!watching);
            if (watching) toolsOff.run();
        };
        networkService.statusProperty().addListener((o, a, b) -> Platform.runLater(catGmOnly));
        catGmOnly.run();

        undoBtn.setGraphic(com.vttcaseiro.view.Icons.icon("undo", 14));
        centerBtn.setGraphic(com.vttcaseiro.view.Icons.icon("center", 14));
        centerBtn.setText("Ver tudo");
        centerBtn.setOnAction(e -> mapView.fitToView());
        tip(centerBtn, "Mostra o mapa inteiro na tela");
        targetsLabel.setGraphic(com.vttcaseiro.view.Icons.icon("target", 13));
        VBox catRow = new VBox(4, catButtons);
        catRow.getStyleClass().addAll("tool-group", "tool-column");
        HBox targetsGroup = toolGroup(targetsLabel, clearTargetsBtn);
        // alvos so aparecem quando tem alvo marcado (menos coisa na tela)
        Runnable showTargets = () -> {
            boolean any = targetsLabel.getText() != null && !targetsLabel.getText().endsWith("nenhum")
                    && !targetsLabel.getText().endsWith(I18n.tr("nenhum"));
            targetsGroup.setVisible(any);
            targetsGroup.setManaged(any);
        };
        targetsLabel.textProperty().addListener((o, a, b) -> showTargets.run());
        showTargets.run();
        // faixa vertical na borda do mapa: so icones; o nome (e a tecla) fica na dica
        Button findBtn = new Button("Procurar no mapa", com.vttcaseiro.view.Icons.icon("search", 14));
        findBtn.getStyleClass().add("tool-button");
        findBtn.setOnAction(e -> showMapFind(findBtn));
        tip(findBtn, "Acha um pin ou rótulo desta cena pelo nome e leva a tela até ele (Ctrl+F)");
        mapFindAnchor = findBtn;
        pinViewBtn = new Button("Pins", com.vttcaseiro.view.Icons.icon("tune", 14));
        pinViewBtn.getStyleClass().add("tool-button");
        pinViewBtn.setOnAction(e -> showPinView(pinViewBtn));
        tip(pinViewBtn, "Tamanho dos pins e quais tipos aparecem (só na sua tela)");
        refreshPinViewButton();
        Button photoBtn = new Button("Salvar imagem do mapa", com.vttcaseiro.view.Icons.icon("image", 14));
        photoBtn.getStyleClass().add("tool-button");
        photoBtn.setOnAction(e -> saveMapImage());
        tip(photoBtn, "Salva o pedaço do mapa que está na sua tela como imagem PNG, do jeito que você vê (pra mandar no grupo)");
        VBox editGroup = new VBox(4, undoBtn, centerBtn, findBtn, pinViewBtn, photoBtn);
        editGroup.getStyleClass().addAll("tool-group", "tool-column");
        java.util.List<javafx.scene.control.Labeled> iconOnly = new java.util.ArrayList<>(List.of(catButtons));
        iconOnly.add(undoBtn);
        iconOnly.add(centerBtn);
        iconOnly.add(findBtn);
        iconOnly.add(pinViewBtn);
        iconOnly.add(photoBtn);
        for (javafx.scene.control.Labeled l : iconOnly) {
            if (l.getTooltip() == null) l.setTooltip(new Tooltip(l.getText()));
            else if (!l.getTooltip().getText().startsWith(l.getText())) {
                l.getTooltip().setText(l.getText() + ": " + l.getTooltip().getText());
            }
            l.setContentDisplay(javafx.scene.control.ContentDisplay.GRAPHIC_ONLY);
        }
        // modos do mestre: o jeito de trabalhar (e nao "camadas"): jogar, preparar, construir
        javafx.scene.control.ToggleGroup modes = new javafx.scene.control.ToggleGroup();
        ToggleButton play = modeButton("dice", "Jogar: mexer tokens, rolar, conduzir a cena", modes);
        ToggleButton prepare = modeButton("objects", "Preparar: o que você colocar (tokens, pins) nasce escondido "
                + "dos jogadores; objetos ficam editáveis", modes);
        ToggleButton build = modeButton("wall", "Construir: paredes, portas, luzes e neblina", modes);
        play.setOnAction(e -> {
            play.setSelected(true);
            gmMode = "jogar";
            objectEditMode = false;
            mapView.setObjectEditing(false);
            toolsOff.run();
            for (ToggleButton c : catButtons) c.setSelected(false);
            showCat.accept(-1);
            refreshModeChip();
        });
        prepare.setOnAction(e -> {
            prepare.setSelected(true);
            gmMode = "preparar";
            objectEditMode = true;
            mapView.setObjectEditing(true);
            refreshModeChip();
        });
        build.setOnAction(e -> {
            build.setSelected(true);
            gmMode = "construir";
            objectEditMode = false;
            mapView.setObjectEditing(false);
            toolsOff.run();
            catButtons[6].setSelected(true);
            showCat.accept(6);
            refreshModeChip();
        });
        (switch (gmMode) {
            case "preparar" -> prepare;
            case "construir" -> build;
            default -> play;
        }).setSelected(true);
        Label modeTitle = new Label("Modo");
        modeTitle.getStyleClass().add("tool-column-title");
        VBox modeGroup = new VBox(4, modeTitle, play, prepare, build);
        modeGroup.setFillWidth(true);
        modeGroup.getStyleClass().addAll("tool-group", "tool-column", "mode-group");
        Runnable modesGmOnly = () -> {
            boolean gm = networkService.isGm();
            modeGroup.setVisible(gm);
            modeGroup.setManaged(gm);
            if (!gm) gmMode = "jogar";
            refreshModeChip();
        };
        networkService.statusProperty().addListener((o, a, b) -> Platform.runLater(modesGmOnly));
        modesGmOnly.run();
        VBox column = new VBox(8, catRow, editGroup, modeGroup);
        column.setFillWidth(true); // os tres grupos com a mesma largura, icones no meio
        for (VBox g : List.of(catRow, editGroup, modeGroup)) {
            g.setMaxWidth(Double.MAX_VALUE);
            g.setAlignment(Pos.TOP_CENTER);
        }
        for (javafx.scene.Node b : catRow.getChildren()) if (b instanceof Region r) r.setMaxWidth(Double.MAX_VALUE);
        for (javafx.scene.Node b : editGroup.getChildren()) if (b instanceof Region r) r.setMaxWidth(Double.MAX_VALUE);
        Button flyClose = new Button("✕");
        flyClose.getStyleClass().addAll("button-flat", "tool-fly-close");
        flyClose.setTooltip(new Tooltip("Fechar (Esc)"));
        flyClose.setOnAction(e -> {
            toolsOff.run();
            for (ToggleButton c : catButtons) c.setSelected(false);
            showCat.accept(-1);
        });
        toolFlyTitle.getStyleClass().add("tool-fly-title");
        Region flyGrow = new Region();
        HBox.setHgrow(flyGrow, Priority.ALWAYS);
        toolFlyHeader.getChildren().setAll(toolFlyTitle, flyGrow, flyClose);
        toolFlyHeader.setAlignment(Pos.CENTER_LEFT);
        toolFlyHeader.setVisible(false);
        toolFlyHeader.setManaged(false);
        VBox fly = new VBox(4, toolFlyHeader, panelHolder);
        fly.getStyleClass().add("tool-fly");
        fly.visibleProperty().bind(panelHolder.visibleProperty());
        fly.managedProperty().bind(panelHolder.managedProperty());
        VBox side = new VBox(6, fly, targetsGroup);
        side.setFillWidth(false);
        side.setPickOnBounds(false);
        // o fundo escuro envolve so a coluna de icones; a caixa de subferramentas tem o dela (nao vira um bloco
        // cobrindo o mapa quando abre)
        column.getStyleClass().add("map-toolbar");
        HBox row = new HBox(8, column, side);
        row.setPickOnBounds(false);
        row.setFillHeight(false);
        row.setAlignment(Pos.TOP_LEFT);
        VBox toolbar = new VBox(6, row);
        toolbar.setFillWidth(false);
        // os "gmOnly" antigos escondiam fogBox/wallBox direto; agora so a categoria aparece/some
        return toolbar;
    }

    /** Modo do mestre: "jogar", "preparar" ou "construir" (fica entre trocas de cena). */
    private String gmMode = "jogar";
    private final Label modeChip = new Label();

    private final Label toolFlyTitle = new Label();
    private final HBox toolFlyHeader = new HBox(6);

    private ToggleButton modeButton(String icon, String tip, javafx.scene.control.ToggleGroup group) {
        String name = tip.substring(0, tip.indexOf(':'));
        ToggleButton b = new ToggleButton(name, com.vttcaseiro.view.Icons.icon(icon, 16));
        b.setContentDisplay(javafx.scene.control.ContentDisplay.TOP);
        b.setMaxWidth(Double.MAX_VALUE);
        b.getStyleClass().addAll("tool-button", "mode-button");
        b.setToggleGroup(group);
        b.setTooltip(new Tooltip(tip));
        return b;
    }

    /** No modo Preparar, o que o mestre coloca nasce escondido dos jogadores. */
    boolean preparing() {
        return "preparar".equals(gmMode) && networkService.isGm();
    }

    private void refreshModeChip() {
        String text = !networkService.isGm() ? "" : switch (gmMode) {
            case "preparar" -> "Preparando: o que você colocar nasce escondido";
            case "construir" -> "Construindo: paredes, portas, luz e neblina";
            default -> "";
        };
        modeChip.setText(text);
        modeChip.setVisible(!text.isEmpty());
    }

    /** "ⓘ" pequeno com a dica no passar do mouse (no lugar de uma frase comprida na barra). */
    private static Label infoIcon(String text) {
        Label l = new Label("ⓘ");
        l.getStyleClass().add("tool-info");
        Tooltip t = new Tooltip(text);
        t.setShowDelay(javafx.util.Duration.millis(150));
        Tooltip.install(l, t);
        return l;
    }

    private static HBox toolGroup(javafx.scene.Node... nodes) {
        HBox group = new HBox(nodes);
        group.getStyleClass().add("tool-group");
        for (javafx.scene.Node n : nodes) {
            if (n instanceof javafx.scene.control.Control c) c.setMinWidth(Region.USE_PREF_SIZE);
        }
        return group;
    }

    private static void tip(javafx.scene.control.Control c, String text) {
        c.setTooltip(new Tooltip(text));
    }


    /**
     * Botoes em duas colunas da mesma largura (o painel fica alinhado em vez de uma fileira torta que quebra onde
     * da). Botao escondido (managed=false) nao deixa buraco.
     */
    static javafx.scene.layout.TilePane buttonGrid(Button... buttons) {
        return buttonGrid(2, buttons);
    }

    static javafx.scene.layout.TilePane buttonGrid(int cols, Button... buttons) {
        javafx.scene.layout.TilePane grid = new javafx.scene.layout.TilePane(6, 6);
        grid.setPrefColumns(cols);
        grid.getStyleClass().add("button-grid");
        grid.prefTileWidthProperty().bind(javafx.beans.binding.Bindings.max(60,
                grid.widthProperty().subtract(6 * cols - 2).divide(cols).subtract(0.5)));
        grid.setTileAlignment(Pos.CENTER_LEFT);
        for (Button b : buttons) {
            b.setMaxWidth(Double.MAX_VALUE);
            b.setMinWidth(0);
            b.setTextOverrun(javafx.scene.control.OverrunStyle.ELLIPSIS);
            if (b.getTooltip() == null && b.getText() != null) b.setTooltip(new Tooltip(b.getText()));
        }
        grid.getChildren().addAll(buttons);
        return grid;
    }

    /** Botao so com icone pro cabecalho de uma secao (o nome vai na dica). */
    static Button iconButton(String icon, String tip, Runnable action) {
        Button b = new Button(null, com.vttcaseiro.view.Icons.icon(icon, 14));
        b.getStyleClass().add("panel-icon-button");
        b.setTooltip(new Tooltip(tip));
        b.setMinWidth(Region.USE_PREF_SIZE);
        b.setOnAction(e -> action.run());
        return b;
    }

    /** Deixa um botao que ja existe so com o icone (o texto vira a dica e continua no botao pra quem procura). */
    static <B extends javafx.scene.control.ButtonBase> B iconize(B b) {
        String text = b.getText();
        if (b.getTooltip() == null) b.setTooltip(new Tooltip(text));
        else if (text != null && !b.getTooltip().getText().startsWith(text))
            b.getTooltip().setText(text + ": " + b.getTooltip().getText());
        b.setContentDisplay(javafx.scene.control.ContentDisplay.GRAPHIC_ONLY);
        b.getStyleClass().remove("button-primary");
        b.getStyleClass().add("panel-icon-button");
        b.setMinWidth(Region.USE_PREF_SIZE);
        return b;
    }

    /** Titulo da secao com icones a direita (abre um cartao novo como um titulo normal). */
    javafx.scene.Node sectionHeader(String title, javafx.scene.Node... right) {
        Label l = sectionLabel(title);
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        HBox row = new HBox(4, l, grow);
        row.getChildren().addAll(right);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("label-section-row");
        return row;
    }

    /** Lista vazia: texto amigavel no meio em vez de uma caixa escura muda. */
    static Label emptyHint(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("empty-hint");
        l.setWrapText(true);
        l.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
        return l;
    }

    ScrollPane wrapInScroll(VBox content) {
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        return scroll;
    }

    private Region divider() {
        Region region = new Region();
        region.getStyleClass().add("section-divider");
        VBox.setMargin(region, new Insets(4, 0, 4, 0));
        return region;
    }

    private Tab buildMapTab() {
        VBox box = new VBox(8);
        box.setPadding(new Insets(12));
        VBox scenesBox = box;

        sceneFolders = com.vttcaseiro.library.SceneFolders.load(mesaRepository.getRoot());
        mapListView = new javafx.scene.control.TreeView<>();
        mapListView.setShowRoot(false);
        mapListView.setPrefHeight(200);
        mapListView.setCellFactory(tv -> new SceneTreeCell());
        refreshMapList();
        mapListView.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2 && e.getButton() == javafx.scene.input.MouseButton.PRIMARY) {
                SceneEntry sel = selectedSceneEntry();
                if (sel != null && !sel.folder() && visiting && !networkService.isGm()
                        && !mesaService.listMaps().contains(sel.name())) {
                    logEntries.add(LogEntry.system("\"" + sel.name() + "\" é uma cena do mestre: você entra nela quando ele abrir"
                            + " pra mesa (ou levar você até lá)."));
                } else if (sel != null && !sel.folder()) onOpenMapFromMesa(sel.name());
            }
        });
        mapListView.setOnContextMenuRequested(e -> {
            javafx.scene.control.ContextMenu menu = sceneTreeMenu(selectedSceneEntry());
            menu.show(mapListView, e.getScreenX(), e.getScreenY());
            e.consume();
        });
        Button newFolderButton = new Button("Nova pasta", com.vttcaseiro.view.Icons.icon("open", 14));
        newFolderButton.setTooltip(new Tooltip("Pasta pra organizar as cenas (ex.: Cidade > Taverna). Arraste as cenas pra dentro."));
        newFolderButton.setOnAction(e -> {
            SceneEntry sel = selectedSceneEntry();
            onNewSceneFolder(sel == null ? "" : sel.folder() ? sel.path() : sel.path());
        });
        Label treeHint = new Label("Duplo clique abre pra todos. Botão direito: abrir escondida, mostrar rapidinho e voltar, "
                + "renomear, duplicar, mover, apagar.");
        treeHint.getStyleClass().add("label-muted");
        treeHint.setWrapText(true);

        Button newSceneButton = new Button("Nova cena...", com.vttcaseiro.view.Icons.icon("add", 14));
        newSceneButton.getStyleClass().add("button-primary");
        newSceneButton.setTooltip(new Tooltip("Nova cena: com uma imagem, com um gerador (masmorra, Azgaar, Watabou) ou importando um mapa"));
        newSceneButton.setOnAction(e -> showNewSceneChooser());
        Button saveSceneButton = new Button("Salvar cena atual na mesa");
        saveSceneButton.setOnAction(e -> onSaveCurrentScene());
        sceneSaveStatus = new Label("A cena é salva sozinha 2 s depois de cada mudança (mestre/offline).");
        sceneSaveStatus.getStyleClass().add("live-status");
        sceneSaveStatus.getStyleClass().add("label-muted");
        sceneSaveStatus.setWrapText(true);
        Button regionButton = new Button("Região de um mundo (Azgaar)...", com.vttcaseiro.view.Icons.icon("map", 14));
        regionButton.setTooltip(new Tooltip("Abre a região em volta de uma cidade de um mundo do Azgaar como cena nova, "
                + "ampliada e com os pins de lá (o mundo vem de Nova cena > Importar > \"Mundo do Azgaar\")."));
        regionButton.setOnAction(e -> azgaarUi.onAzgaarRegion());
        Button worldEditButton = new Button("Editar mundo (Azgaar)...", com.vttcaseiro.view.Icons.icon("edit", 14));
        worldEditButton.setTooltip(new Tooltip("Troca nomes e cores dos reinos e nomes/população das cidades de um mundo "
                + "do Azgaar: o mapa é redesenhado e os pins, rótulos e facções acompanham."));
        worldEditButton.setOnAction(e -> azgaarUi.onEditWorld());
        Button configButton = new Button("Configurar cena...", com.vttcaseiro.view.Icons.icon("tune", 14));
        configButton.setTooltip(new Tooltip("Grade (quadrada, hexagonal, sem grade), tamanho da casa, pés por casa e tamanho do mapa"));
        configButton.setOnAction(e -> showSceneConfig());
        saveSceneButton.setGraphic(com.vttcaseiro.view.Icons.icon("save", 14));
        // cabecalho enxuto: o titulo e os icones (o nome de cada um fica na dica)
        for (Button b : List.of(newSceneButton, newFolderButton, saveSceneButton, configButton)) {
            if (b.getTooltip() == null) b.setTooltip(new Tooltip(b.getText()));
            else b.getTooltip().setText(b.getText() + ": " + b.getTooltip().getText());
            b.setContentDisplay(javafx.scene.control.ContentDisplay.GRAPHIC_ONLY);
            b.getStyleClass().add("panel-icon-button");
            b.setMinWidth(Region.USE_PREF_SIZE);
        }
        // mundos do Azgaar (abrir regiao, editar) num menu so: o cabecalho cabia o titulo cortado
        javafx.scene.control.MenuItem regionItem = new javafx.scene.control.MenuItem(regionButton.getText(),
                com.vttcaseiro.view.Icons.icon("map", 14));
        regionItem.setOnAction(e -> azgaarUi.onAzgaarRegion());
        javafx.scene.control.MenuItem worldEditItem = new javafx.scene.control.MenuItem(worldEditButton.getText(),
                com.vttcaseiro.view.Icons.icon("edit", 14));
        worldEditItem.setOnAction(e -> azgaarUi.onEditWorld());
        javafx.scene.control.MenuItem climateItem = new javafx.scene.control.MenuItem("Clima de um lugar (Azgaar)...",
                com.vttcaseiro.view.Icons.icon("cloud", 14));
        climateItem.setOnAction(e -> azgaarUi.onWorldClimate());
        javafx.scene.control.MenuItem createItem = new javafx.scene.control.MenuItem("Criar mundo no gerador do Azgaar...",
                com.vttcaseiro.view.Icons.icon("add", 14));
        createItem.setOnAction(e -> azgaarUi.openAzgaarGenerator());
        javafx.scene.control.MenuButton worldMenu = new javafx.scene.control.MenuButton(null,
                com.vttcaseiro.view.Icons.icon("map", 14), createItem, regionItem, worldEditItem, climateItem);
        worldMenu.getStyleClass().add("panel-icon-button");
        worldMenu.setTooltip(new Tooltip("Mundos do Azgaar: abrir a região em volta de uma cidade, ou editar nomes, cores e "
                + "populações (o mapa é redesenhado)."));
        worldMenu.setMinWidth(Region.USE_PREF_SIZE);
        Label scenesTitle = sectionLabel("Cenas");
        scenesTitle.setMinWidth(Region.USE_PREF_SIZE);
        Region headerGrow = new Region();
        HBox.setHgrow(headerGrow, Priority.ALWAYS);
        HBox scenesHeader = new HBox(4, scenesTitle, headerGrow, newSceneButton, worldMenu, newFolderButton,
                saveSceneButton, configButton);
        scenesHeader.setAlignment(Pos.CENTER_LEFT);
        scenesHeader.getStyleClass().add("label-section-row");
        // lista vazia: diz o que fazer (a arvore nao tem "placeholder" proprio como a ListView)
        Label noScenes = emptyHint("Nenhuma cena ainda.\nCrie com + ou importe um mapa.");
        noScenes.setMouseTransparent(true);
        Runnable showNoScenes = () -> noScenes.setVisible(mapListView.getRoot() == null || mapListView.getRoot().getChildren().isEmpty());
        mapListView.rootProperty().addListener((o, a, b) -> showNoScenes.run());
        showNoScenes.run();
        StackPane sceneList = new StackPane(mapListView, noScenes);
        sceneList.setMinHeight(120);
        box.getChildren().addAll(scenesHeader, sceneList, treeHint, sceneSaveStatus);
        box.getChildren().add(buildSceneQueue());
        box.getChildren().add(buildSceneNotes());

        // grade, pes e tamanho: janela "Configurar cena" (montada uma vez; os campos continuam vivos)
        VBox config = new VBox(8);
        config.setPadding(new Insets(14));
        sceneConfigBox = config;
        box = config;
        Button swapMap = new Button("Trocar a imagem do mapa...", com.vttcaseiro.view.Icons.icon("image", 14));
        swapMap.setTooltip(new Tooltip("Tokens, paredes, pins e o resto continuam no mesmo lugar do desenho"));
        swapMap.setOnAction(e -> onChangeMapImage());
        Button floorsButton = new Button("Andares...");
        floorsButton.setTooltip(new Tooltip("Vários andares na mesma cena, cada um com a sua imagem, paredes, luzes e neblina"));
        floorsButton.setOnAction(e -> showFloorsDialog());
        Button clearScars = new Button("Limpar as cicatrizes desta cena");
        clearScars.setTooltip(new Tooltip("Tira as manchas de sangue, o chão queimado e o gelo que as lutas deixaram aqui"));
        clearScars.setOnAction(e -> {
            int n = table.clearScars();
            logEntries.add(LogEntry.system(n == 0 ? "Nenhuma cicatriz nesta cena." : n == 1 ? "1 cicatriz tirada da cena."
                    : n + " cicatrizes tiradas da cena."));
        });
        Button entryButton = new Button("Marcar a entrada do grupo (meio da tela)");
        entryButton.setTooltip(new Tooltip("Quando você abrir esta cena, os personagens da cena anterior aparecem aqui, um do "
                + "lado do outro (quem já tem token nela fica onde está)"));
        entryButton.setOnAction(e -> {
            double[] c = mapView.viewCenter();
            sceneService.getScene().setEntry(c[0], c[1], sceneService.getViewFloor());
            mapView.redrawObjects();
            scheduleSceneAutosave();
            logEntries.add(LogEntry.system("Entrada do grupo marcada no meio da tela (o círculo azul, só você vê)."));
        });
        Button noEntry = new Button("Tirar a entrada");
        noEntry.setOnAction(e -> {
            sceneService.getScene().clearEntry();
            mapView.redrawObjects();
            scheduleSceneAutosave();
        });
        CheckBox prefetchBox = new CheckBox("Pré-baixar nos jogadores as imagens da próxima cena da fila");
        prefetchBox.setTooltip(new Tooltip("Enquanto vocês jogam, as imagens descem aos poucos; na troca, a cena abre na hora. "
                + "Elas ficam guardadas no computador de cada um (o programa não mostra antes da hora)"));
        prefetchBox.setWrapText(true);
        prefetchBox.setSelected(AppSettings.getBool(PREFETCH_PREF, true));
        prefetchBox.setOnAction(e -> {
            AppSettings.setBool(PREFETCH_PREF, prefetchBox.isSelected());
            prefetchNextScene();
        });
        box.getChildren().addAll(swapMap, floorsButton, clearScars, new HBox(6, entryButton, noEntry), prefetchBox);
        box.getChildren().add(sectionLabel("Grade da cena atual"));
        ComboBox<String> gridType = new ComboBox<>(FXCollections.observableArrayList(
                "Quadrada", "Hexagonal", "Sem grade"));
        gridTypeCombo = gridType;
        com.vttcaseiro.model.GridSettings currentGrid = sceneService.getScene().getGrid();
        gridType.setValue(currentGrid.isHex() ? "Hexagonal" : currentGrid.isGridless() ? "Sem grade" : "Quadrada");
        gridType.setTooltip(new Tooltip("Hexagonal: tokens encaixam no hexágono e a régua conta passos de hexágono. "
                + "Sem grade: tokens ficam onde você soltar e a régua mede em linha reta."));
        gridType.setOnAction(e -> {
            String t = switch (gridType.getValue()) {
                case "Hexagonal" -> com.vttcaseiro.model.GridSettings.HEX;
                case "Sem grade" -> com.vttcaseiro.model.GridSettings.NONE;
                default -> com.vttcaseiro.model.GridSettings.SQUARE;
            };
            if (!masterOnly("muda a grade")) return;
            changeGrid(() -> sceneService.setGridType(t));
            logEntries.add(LogEntry.system("Grade: " + gridType.getValue() + "."));
        });
        box.getChildren().add(gridType);
        gridSizeField = new TextField(String.valueOf((int) sceneService.getScene().getGrid().getCellSize()));
        Button applyGridButton = new Button("Aplicar");
        applyGridButton.setOnAction(e -> onApplyGridSize(gridSizeField.getText()));
        HBox gridRow = new HBox(6, gridSizeField, applyGridButton);
        box.getChildren().add(gridRow);
        Button alignGrid = new Button("Alinhar com o desenho do mapa...");
        alignGrid.setTooltip(new Tooltip("Arraste um retângulo por cima de algumas casas desenhadas na imagem: a grade da "
                + "mesa fica do tamanho delas e começa no mesmo lugar"));
        alignGrid.setOnAction(e -> startGridAlign());
        box.getChildren().add(alignGrid);

        box.getChildren().add(sectionLabel("Pés por célula (pra régua de medição)"));
        feetPerCellField = new TextField(formatFeet(sceneService.getScene().getGrid().getFeetPerCell()));
        Button applyFeetButton = new Button("Aplicar");
        applyFeetButton.setOnAction(e -> onApplyFeetPerCell(feetPerCellField.getText()));
        box.getChildren().add(new HBox(6, feetPerCellField, applyFeetButton));

        box.getChildren().add(sectionLabel("Tamanho do mapa (em casas)"));
        box.getChildren().add(buildMapSizeControls());

        box.getChildren().add(sectionLabel("Cenas novas"));
        box.getChildren().add(buildGridDefaultControls());

        return new Tab("Mapa", wrapInScroll(scenesBox));
    }

    /**
     * Tamanho do mapa escolhido pelo mestre: largura x altura em casas (a imagem estica pra caber), ou automatico
     * (o tamanho da imagem). Mostra o tamanho em pes e metros.
     */
    private VBox sceneConfigBox;
    private Stage sceneConfigStage;

    /** Janela "Configurar cena": grade, tamanho da casa, pes por casa e tamanho do mapa da cena aberta. */
    void showSceneConfig() {
        if (sceneConfigStage == null) {
            sceneConfigStage = new Stage();
            sceneConfigStage.initOwner(stage);
            sceneConfigStage.setTitle("Configurar cena");
            sceneConfigBox.getStyleClass().add("side-panel"); // fundo do tema (nao branco)
            ScrollPane sp = new ScrollPane(sceneConfigBox);
            sp.setFitToWidth(true);
            sp.setFitToHeight(true);
            sp.getStyleClass().add("side-panel");
            Scene sc = new Scene(sp, 420, 460);
            sceneConfigStage.setScene(sc);
        }
        if (mapSizeRefresh != null) mapSizeRefresh.run();
        sceneConfigStage.setTitle("Configurar cena: " + (currentMapName != null ? currentMapName : "cena atual"));
        sceneConfigStage.show();
        sceneConfigStage.toFront();
    }

    private com.vttcaseiro.library.GridDefaults gridDefaults() {
        return new com.vttcaseiro.library.GridDefaults(mesaRepository.getRoot());
    }

    /** "Usar esta grade nas cenas novas" / "Esquecer": a grade da cena aberta vira o padrao desta mesa. */
    private javafx.scene.Node buildGridDefaultControls() {
        Label now = new Label();
        now.getStyleClass().add("label-muted");
        now.setWrapText(true);
        Runnable show = () -> now.setText(gridDefaults().load()
                .map(g -> "Cenas novas desta mesa: " + com.vttcaseiro.library.GridDefaults.describe(g) + ".")
                .orElse("Cenas novas usam a grade do programa (quadrada, casa de 70 px, 5 pés)."));
        Button use = new Button("Usar esta grade nas cenas novas");
        use.setTooltip(new Tooltip("Tipo de grade, tamanho da casa, pés por casa e se a grade aparece. Vale pras cenas criadas "
                + "de uma imagem; mapas do Dungeondraft, Watabou e Azgaar continuam com a grade deles."));
        use.setOnAction(e -> {
            if (!masterOnly("muda a grade das cenas novas")) return;
            try {
                gridDefaults().save(sceneService.getScene().getGrid());
                logEntries.add(LogEntry.system("Grade das cenas novas: "
                        + com.vttcaseiro.library.GridDefaults.describe(sceneService.getScene().getGrid()) + "."));
            } catch (IOException ex) {
                showError("Não deu pra guardar a grade: " + ex.getMessage());
            }
            show.run();
        });
        Button forget = new Button("Voltar à grade do programa");
        forget.setOnAction(e -> {
            if (!masterOnly("muda a grade das cenas novas")) return;
            try {
                gridDefaults().clear();
            } catch (IOException ex) {
                showError("Não deu pra apagar a grade guardada: " + ex.getMessage());
            }
            show.run();
        });
        show.run();
        return new VBox(6, now, new HBox(6, use, forget));
    }

    private javafx.scene.Node buildMapSizeControls() {
        com.vttcaseiro.model.GridSettings g = sceneService.getScene().getGrid();
        javafx.scene.control.Spinner<Integer> width = new javafx.scene.control.Spinner<>(1, com.vttcaseiro.model.GridSettings.MAX_MAP_CELLS, 30);
        javafx.scene.control.Spinner<Integer> height = new javafx.scene.control.Spinner<>(1, com.vttcaseiro.model.GridSettings.MAX_MAP_CELLS, 20);
        width.setEditable(true);
        height.setEditable(true);
        width.setPrefWidth(80);
        height.setPrefWidth(80);
        CheckBox auto = new CheckBox("Automático (tamanho da imagem)");
        Label info = new Label();
        info.getStyleClass().add("label-muted");
        info.setWrapText(true);
        Runnable fromScene = () -> {
            com.vttcaseiro.model.GridSettings now = sceneService.getScene().getGrid();
            double cell = Math.max(10, now.getCellSize());
            int w = now.hasCustomMapSize() ? now.getMapWidthCells() : (int) Math.round(mapView.mapWidth() / cell);
            int h = now.hasCustomMapSize() ? now.getMapHeightCells() : (int) Math.round(mapView.mapHeight() / cell);
            width.getValueFactory().setValue(Math.max(1, w));
            height.getValueFactory().setValue(Math.max(1, h));
            auto.setSelected(!now.hasCustomMapSize());
            width.setDisable(auto.isSelected());
            height.setDisable(auto.isSelected());
            double fpc = now.getFeetPerCell() <= 0 ? 5 : now.getFeetPerCell();
            info.setText(w + " × " + h + " casas = " + com.vttcaseiro.view.Distances.feetAndMeters(w * fpc) + " × "
                    + com.vttcaseiro.view.Distances.feetAndMeters(h * fpc));
        };
        auto.setOnAction(e -> {
            width.setDisable(auto.isSelected());
            height.setDisable(auto.isSelected());
        });
        Button keepRatio = new Button("Altura pela proporção da imagem");
        keepRatio.setOnAction(e -> {
            javafx.scene.image.Image bg = mapView.backgroundImage();
            if (bg == null || bg.getWidth() <= 0) {
                showError("Esta cena não tem imagem de mapa.");
                return;
            }
            width.increment(0);
            height.getValueFactory().setValue(Math.max(1, (int) Math.round(width.getValue() * bg.getHeight() / bg.getWidth())));
        });
        Button apply = new Button("Aplicar");
        apply.getStyleClass().add("button-primary");
        apply.setOnAction(e -> {
            if (!networkService.isGm()) {
                showError("Só o mestre muda o tamanho do mapa.");
                return;
            }
            width.increment(0);
            height.increment(0);
            int newW = auto.isSelected() ? 0 : width.getValue(), newH = auto.isSelected() ? 0 : height.getValue();
            changeGrid(() -> sceneService.setMapSizeCells(newW, newH));
            fromScene.run();
            logEntries.add(LogEntry.system(auto.isSelected() ? "Mapa no tamanho da imagem."
                    : "Mapa ajustado para " + width.getValue() + " × " + height.getValue() + " casas."));
        });
        mapSizeRefresh = fromScene;
        javafx.application.Platform.runLater(fromScene);
        return new VBox(6, auto, new HBox(6, new Label("Largura"), width, new Label("Altura"), height), keepRatio, apply, info);
    }

    private Tab buildCharacterTab() {
        VBox box = new VBox(8);
        box.setPadding(new Insets(12));

        characterListView = new ListView<>();
        characterListView.setPlaceholder(emptyHint("Nenhuma ficha ainda.\nCrie com + ou importe um PDF/JSON."));
        characterListView.setPrefHeight(170);
        characterListView.setCellFactory(lv -> new ListCell<>() {
            @Override protected void updateItem(String file, boolean empty) {
                super.updateItem(file, empty);
                setText(empty || file == null ? null : sheetLabel(file));
            }
        });
        refreshCharacterList();
        characterListView.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) {
                String name = characterListView.getSelectionModel().getSelectedItem();
                if (name != null) sheetFiles.onOpenCharacterFromMesa(name);
            }
        });
        characterListView.setOnContextMenuRequested(e -> {
            String name = characterListView.getSelectionModel().getSelectedItem();
            if (name == null) return;
            sheetFiles.characterMenu(name).show(characterListView, e.getScreenX(), e.getScreenY());
            e.consume();
        });
        characterListView.setOnKeyPressed(e -> {
            String name = characterListView.getSelectionModel().getSelectedItem();
            if (name == null) return;
            if (e.getCode() == javafx.scene.input.KeyCode.DELETE) sheetFiles.onDeleteCharacter(name);
            else if (e.getCode() == javafx.scene.input.KeyCode.F2) sheetFiles.onRenameCharacter(name);
            else if (e.getCode() == javafx.scene.input.KeyCode.ENTER) sheetFiles.onOpenCharacterFromMesa(name);
        });
        characterListView.setTooltip(new Tooltip("Clique duplo abre. Arraste pro mapa pra virar token. Botão direito: renomear, duplicar, apagar."));
        dragFromList(characterListView, DRAG_SHEET);

        Button newCharButton = new Button("Nova ficha...", com.vttcaseiro.view.Icons.icon("add", 14));
        newCharButton.getStyleClass().add("button-primary");
        newCharButton.setOnAction(e -> onNewCharacter());
        Button guidedButton = new Button("Criar personagem passo a passo...", com.vttcaseiro.view.Icons.icon("spark", 14));
        guidedButton.setTooltip(new Tooltip("D&D 5e: escolha classe, origem, atributos, equipamento e magias, e a ficha sai pronta."));
        guidedButton.setOnAction(e -> onGuidedCharacter());
        Button importCharButton = new Button("Importar ficha (PDF ou JSON)...", com.vttcaseiro.view.Icons.icon("upload", 14));
        importCharButton.setTooltip(new Tooltip("PDF preenchível (ficha oficial de 5e, D&D Beyond \"Exportar PDF\")"
                + " ou JSON (Customizr, Foundry VTT dnd5e, D&D Beyond)."));
        importCharButton.setOnAction(e -> onImportCharacter());
        Button exportCharButton = new Button("Exportar ficha aberta (JSON)...", com.vttcaseiro.view.Icons.icon("download", 14));
        exportCharButton.setOnAction(e -> sheetFiles.onExportCharacter());
        Button saveCharButton = new Button("Salvar ficha aberta (ex.: após trocar retrato)");
        saveCharButton.setOnAction(e -> sheetFiles.onSaveLastCharacter());
        importCharButton.setText("Importar...");
        javafx.scene.control.MenuButton moreChar = new javafx.scene.control.MenuButton("Mais");
        javafx.scene.control.MenuItem exportItem = new javafx.scene.control.MenuItem("Exportar ficha aberta (JSON)...");
        exportItem.setOnAction(e -> sheetFiles.onExportCharacter());
        javafx.scene.control.MenuItem saveItem = new javafx.scene.control.MenuItem("Salvar ficha aberta agora");
        saveItem.setOnAction(e -> sheetFiles.onSaveLastCharacter());
        javafx.scene.control.MenuItem templatesItem = new javafx.scene.control.MenuItem("Modelos de ficha (PDF editável)...");
        templatesItem.setOnAction(e -> templatesUi.showTemplateManager());
        javafx.scene.control.MenuItem deletedItem = new javafx.scene.control.MenuItem("Recuperar ficha apagada...");
        deletedItem.setOnAction(e -> sheetFiles.onRecoverDeletedSheet());
        javafx.scene.control.MenuItem toVaultItem = new javafx.scene.control.MenuItem("Guardar ficha aberta no meu cofre");
        toVaultItem.setOnAction(e -> {
            if (lastOpenedCharacter == null) showError("Abra uma ficha primeiro (clique duplo na lista).");
            else sheetFiles.saveToVault(lastOpenedCharacter);
        });
        javafx.scene.control.MenuItem fromVaultItem = new javafx.scene.control.MenuItem("Trazer do meu cofre...");
        fromVaultItem.setOnAction(e -> sheetFiles.onBringFromVault());
        moreChar.getItems().addAll(exportItem, saveItem, templatesItem, deletedItem, new javafx.scene.control.SeparatorMenuItem(),
                toVaultItem, fromVaultItem);
        moreChar.setGraphic(com.vttcaseiro.view.Icons.icon("more", 14));
        moreChar.setTooltip(new Tooltip("Exportar, salvar agora, modelos de ficha"));
        importCharButton.setText("Importar ficha (PDF ou JSON)...");
        box.getChildren().addAll(sectionHeader("Fichas desta mesa", iconize(newCharButton), iconize(guidedButton), iconize(importCharButton),
                iconize(moreChar)), characterFolders.bar(), characterFilterField, characterListView);

        // Tudo que e de preparar a campanha (importar, conteudo pronto, buscar no compendio) fica numa janela propria.
        VBox compendium = new VBox(8);
        compendium.setPadding(new Insets(12));
        boolean srdOnly = BookContent.srdOnly();
        compendium.getChildren().add(sectionLabel(srdOnly ? "Conteúdo pronto (SRD 5.2.1)" : "Conteúdo pronto (D&D 2024)"));
        Button seedButton = new Button("Carregar conteúdo " + (srdOnly ? "do SRD 5.2.1"
                : BookContent.hasDownloaded() ? "pronto dos livros escolhidos" : "2024 pronto")
                + " (magias, talentos, espécies, antecedentes, itens + monstros)");
        seedButton.getStyleClass().add("button-primary");
        seedButton.setWrapText(true);
        seedButton.setOnAction(e -> onLoadSeedContent());
        Button creditsButton = new Button("Créditos e licença do SRD");
        creditsButton.getStyleClass().add("button-flat");
        creditsButton.setOnAction(e -> showCredits());
        compendium.getChildren().addAll(seedButton, creditsButton);
        java.lang.reflect.Method fiveTools = fiveToolsDialog();
        if (fiveTools != null) { // so na versao completa: a publica vem sem o pacote
            Button fiveToolsButton = new Button("Baixar do 5etools (escolher os livros oficiais)...");
            fiveToolsButton.setWrapText(true);
            fiveToolsButton.setOnAction(e -> {
                try {
                    fiveTools.invoke(null, stage, BookContent.downloaded(), (Runnable) () -> {
                        seedButton.setText("Carregar conteúdo pronto dos livros escolhidos"
                                + " (magias, talentos, espécies, antecedentes, itens + monstros)");
                        onLoadSeedContent();
                    });
                } catch (ReflectiveOperationException ex) {
                    showError("Não deu pra abrir o download do 5etools: " + ex.getMessage());
                }
            });
            compendium.getChildren().add(fiveToolsButton);
        }
        compendium.getChildren().add(divider());

        compendium.getChildren().add(sectionLabel("Importar do 5etools"));
        Button importClassesButton = new Button("Importar classes (class-*.json)...");
        importClassesButton.setOnAction(e -> onImportClasses());
        classCountLabel = new Label(classImportService.getClasses().size() + " classe(s) importada(s) nesta mesa.");
        classCountLabel.getStyleClass().add("label-muted");
        compendium.getChildren().addAll(importClassesButton, classCountLabel);

        HBox compendiumImportRow1 = new HBox(6,
                compendiumImportButton("Magias...", compendiumImportService::importSpells),
                compendiumImportButton("Feats...", compendiumImportService::importFeats));
        HBox compendiumImportRow2 = new HBox(6,
                compendiumImportButton("Antecedentes...", compendiumImportService::importBackgrounds),
                compendiumImportButton("Espécies...", compendiumImportService::importSpecies));
        HBox compendiumImportRow3 = new HBox(6,
                compendiumImportButton("Itens...", compendiumImportService::importItems));
        compendiumCountLabel = new Label(compendiumCountText());
        compendiumCountLabel.getStyleClass().add("live-status");
        compendiumCountLabel.getStyleClass().add("label-muted");
        Label importOrderHint = new Label("Ordem recomendada pra antecedente/espécie linkarem com o feat/magia "
                + "que concedem: Magias e Feats primeiro, Antecedentes/Espécies depois. Fora dessa ordem não "
                + "da erro nenhum, só fica sem o link.");
        importOrderHint.getStyleClass().add("label-muted");
        importOrderHint.setWrapText(true);
        Button importMonstersButton = new Button("Monstros (bestiary-*.json)...");
        importMonstersButton.setOnAction(e -> onImportMonsters());
        compendium.getChildren().addAll(compendiumImportRow1, compendiumImportRow2, compendiumImportRow3,
                new HBox(6, importMonstersButton), compendiumCountLabel, importOrderHint);

        mobCountLabel = new Label(mobService.list().size() + " monstro(s) nesta mesa.");
        mobCountLabel.getStyleClass().add("live-status");
        mobCountLabel.getStyleClass().add("label-muted");

        mobListView = new ListView<>();
        mobListView.setPrefHeight(160);
        mobListView.setCellFactory(lv -> new ListCell<>() {
            @Override protected void updateItem(String file, boolean empty) {
                super.updateItem(file, empty);
                setText(empty || file == null ? null : mobLabel(file));
            }
        });
        mobListView.setPlaceholder(emptyHint("Nenhum monstro ainda.\nCrie com + ou importe no Compêndio."));
        refreshMobList();
        mobListView.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) {
                String name = mobListView.getSelectionModel().getSelectedItem();
                if (name != null) onOpenMobFromMesa(name);
            }
        });
        mobListView.setOnContextMenuRequested(e -> {
            String name = mobListView.getSelectionModel().getSelectedItem();
            if (name == null) return;
            sheetFiles.mobMenu(name).show(mobListView, e.getScreenX(), e.getScreenY());
            e.consume();
        });
        mobListView.setOnKeyPressed(e -> {
            String name = mobListView.getSelectionModel().getSelectedItem();
            if (name == null) return;
            if (e.getCode() == javafx.scene.input.KeyCode.DELETE) sheetFiles.onDeleteMob(name);
            else if (e.getCode() == javafx.scene.input.KeyCode.F2) sheetFiles.onRenameMob(name);
            else if (e.getCode() == javafx.scene.input.KeyCode.ENTER) onOpenMobFromMesa(name);
        });
        mobListView.setTooltip(new Tooltip("Clique duplo abre. Arraste pro mapa pra colocar (mestre). Botão direito: editar, duplicar, renomear, apagar."));
        dragFromList(mobListView, DRAG_MOB);
        Button newMobButton = new Button("Novo monstro / NPC...", com.vttcaseiro.view.Icons.icon("add", 14));
        newMobButton.setTooltip(new Tooltip("Cria um monstro ou NPC do zero (CA, PV, atributos, ataques...)."));
        newMobButton.setOnAction(e -> sheetFiles.onNewMob());
        Button mobToMapButton = new Button("Colocar o escolhido no mapa", com.vttcaseiro.view.Icons.icon("target", 14));
        mobToMapButton.setOnAction(e -> onPlaceSelectedMob());
        box.getChildren().addAll(sectionHeader("Monstros e PdMs", iconize(newMobButton), iconize(mobToMapButton)),
                mobCountLabel);
        Label mobHint = new Label("Clique duplo num monstro da lista pra abrir a ficha dele; botão direito pra "
                + "editar, duplicar (ex.: \"Goblin chefe\"), renomear ou apagar. O token do monstro "
                + "nasce com PV médio (ou rolado, em Configurações) e bônus de iniciativa; o PV fica escondido dos jogadores.");
        mobHint.getStyleClass().add("label-muted");
        mobHint.setWrapText(true);
        box.getChildren().addAll(mobFolders.bar(), mobFilterField, mobListView, mobHint, divider());

        compendium.getChildren().add(sectionLabel("Buscar e anexar na ficha aberta"));
        TextField compendiumSearchField = new TextField();
        compendiumSearchField.setPromptText("Buscar por nome (ex.: \"Fireball\", \"Aasimar\")...");
        compendiumSearchListView = new ListView<>();
        compendiumSearchListView.setPrefHeight(140);
        compendiumSearchListView.setCellFactory(lv -> {
            ListCell<CompendiumEntry> cell = new ListCell<>() {
                @Override
                protected void updateItem(CompendiumEntry entry, boolean empty) {
                    super.updateItem(entry, empty);
                    setText(empty || entry == null ? null
                            : (CompendiumFavorites.isFavorite(entry.getId()) ? "\u2605 " : "") + entry.getName() + " (" + entry.getType() + ")");
                }
            };
            javafx.scene.control.MenuItem fav = new javafx.scene.control.MenuItem();
            fav.setOnAction(e -> {
                if (cell.getItem() == null) return;
                CompendiumFavorites.toggle(cell.getItem().getId());
                compendiumSearchListView.refresh();
            });
            javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu(fav);
            menu.setOnShowing(e -> fav.setText(cell.getItem() != null && CompendiumFavorites.isFavorite(cell.getItem().getId())
                    ? "Tirar dos favoritos" : "Favoritar (\u2605)"));
            cell.setOnContextMenuRequested(e -> {
                if (cell.getItem() == null) e.consume();
            });
            cell.setContextMenu(menu);
            return cell;
        });
        compendiumSearchListView.setTooltip(new Tooltip("Botão direito: favoritar. Favoritos têm \u2605 e aparecem primeiro."));
        compendiumSearchField.setOnAction(e -> onCompendiumSearch(compendiumSearchField.getText()));
        Button searchButton = new Button("Buscar");
        searchButton.setOnAction(e -> onCompendiumSearch(compendiumSearchField.getText()));
        Button favoritesButton = new Button("\u2605 Favoritos");
        favoritesButton.setTooltip(new Tooltip("Mostra só os seus favoritos (valem pra todas as mesas deste computador)."));
        favoritesButton.setOnAction(e -> onCompendiumFavorites());
        Button attachButton = new Button("Anexar na ficha aberta");
        attachButton.getStyleClass().add("button-primary");
        attachButton.setOnAction(e -> onAttachSelectedCompendiumEntry());
        HBox.setHgrow(compendiumSearchField, Priority.ALWAYS);
        compendiumSearchText = compendiumSearchField;
        compendium.getChildren().addAll(new HBox(6, compendiumSearchField, searchButton, favoritesButton), buildCompendiumFilters(),
                compendiumSearchListView, attachButton);

        Label compendiumSummary = new Label();
        compendiumSummary.getStyleClass().addAll("label-muted", "live-status");
        compendiumSummary.textProperty().bind(compendiumCountLabel.textProperty());
        Button openCompendium = new Button("Abrir compêndio...", com.vttcaseiro.view.Icons.icon("journal", 14));
        openCompendium.setTooltip(new Tooltip("Conteúdo pronto, importar do 5etools e buscar algo pra anexar na ficha."));
        openCompendium.setOnAction(e -> showCompendiumWindow(compendium));
        box.getChildren().addAll(sectionHeader("Compêndio", iconize(openCompendium)), compendiumSummary, divider());
        Button shopsButton = new Button("Lojas (comprar e vender)", com.vttcaseiro.view.Icons.icon("loja", 14));
        shopsButton.setMaxWidth(Double.MAX_VALUE);
        shopsButton.setTooltip(new Tooltip("Mestre: cria lojas e itens com preço e estoque e abre pros jogadores. Jogador: "
                + "compra e vende com a sua ficha (o dinheiro e o item mudam sozinhos)."));
        shopsButton.setOnAction(e -> openShops());
        box.getChildren().addAll(sectionLabel("Lojas"), shopsButton);

        Label hint = new Label("Dica: arraste o retrato (ou a silhueta) da janela "
                + "da ficha para cima do mapa -- isso cria um token vinculado a "
                + "ela, com o nome e o PV que a ficha tiver.");
        hint.getStyleClass().add("label-muted");
        hint.setWrapText(true);
        box.getChildren().add(hint);

        return new Tab("Fichas", wrapInScroll(box));
    }

    private Stage mesaSettingsWindow;
    /** Aviso do Windows com o programa minimizado (sussurro, nome no chat, sua vez). */
    DesktopAlert desktopAlert;
    /** Ultimo turno avisado ("token#rodada"), pra nao avisar duas vezes o mesmo. */
    private String lastTurnAlert;

    // ---------------- auras

    private boolean aurasPending;

    /** Recalcula as auras uma vez depois da leva de movimentos (nao a cada evento). */
    private void scheduleAuras() {
        if (aurasPending || table == null) return;
        aurasPending = true;
        Platform.runLater(() -> {
            aurasPending = false;
            table.recomputeAuras();
        });
    }

    /** Ate 4 barras alem da de PV: nome, valor, maximo, cor e quem ve. */
    private void showBarsDialog(TokenModel token) {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
        d.initOwner(stage);
        d.setTitle("Barras de " + token.getName());
        d.setHeaderText("Até " + com.vttcaseiro.model.TokenBar.MAX_PER_TOKEN
                + " barras além da de PV (ki, fúria, munição, espaços de magia...). Ficam abaixo da barra de PV.");
        d.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        ListView<com.vttcaseiro.model.TokenBar> list = new ListView<>();
        for (com.vttcaseiro.model.TokenBar b : token.getBars()) list.getItems().add(b.copy());
        list.setPrefHeight(110);
        list.setPlaceholder(emptyHint("Nenhuma barra extra."));
        TextField name = new TextField();
        name.setPromptText("ex.: Ki, Fúria, Flechas");
        javafx.scene.control.Spinner<Integer> value = new javafx.scene.control.Spinner<>(0, com.vttcaseiro.model.TokenBar.MAX_VALUE, 5);
        javafx.scene.control.Spinner<Integer> max = new javafx.scene.control.Spinner<>(1, com.vttcaseiro.model.TokenBar.MAX_VALUE, 5);
        for (javafx.scene.control.Spinner<Integer> sp : List.of(value, max)) {
            sp.setEditable(true);
            sp.setPrefWidth(90);
        }
        javafx.scene.control.ColorPicker color = new javafx.scene.control.ColorPicker(javafx.scene.paint.Color.web("#5B8DEF"));
        javafx.scene.control.CheckBox shared = new javafx.scene.control.CheckBox("todos veem");
        shared.setSelected(true);
        Runnable fromSelected = () -> {
            com.vttcaseiro.model.TokenBar b = list.getSelectionModel().getSelectedItem();
            if (b == null) return;
            name.setText(b.getName());
            max.getValueFactory().setValue(b.getMax());
            value.getValueFactory().setValue(b.getValue());
            color.setValue(javafx.scene.paint.Color.web(b.getColor()));
            shared.setSelected(b.isShared());
        };
        list.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> fromSelected.run());
        java.util.function.Supplier<com.vttcaseiro.model.TokenBar> fromFields = () -> {
            javafx.scene.paint.Color c = color.getValue();
            String hex = String.format("#%02X%02X%02X", (int) Math.round(c.getRed() * 255),
                    (int) Math.round(c.getGreen() * 255), (int) Math.round(c.getBlue() * 255));
            return new com.vttcaseiro.model.TokenBar(name.getText(), value.getValue(), max.getValue(), hex, shared.isSelected());
        };
        Button add = new Button("Adicionar", com.vttcaseiro.view.Icons.icon("add", 14));
        add.setOnAction(e -> {
            if (list.getItems().size() >= com.vttcaseiro.model.TokenBar.MAX_PER_TOKEN) {
                showError("Máximo de " + com.vttcaseiro.model.TokenBar.MAX_PER_TOKEN + " barras extras por token.");
                return;
            }
            list.getItems().add(fromFields.get());
        });
        Button update = new Button("Atualizar a selecionada");
        update.setOnAction(e -> {
            int i = list.getSelectionModel().getSelectedIndex();
            if (i >= 0) list.getItems().set(i, fromFields.get());
        });
        Button remove = new Button("Tirar a selecionada");
        remove.setOnAction(e -> list.getItems().remove(list.getSelectionModel().getSelectedItem()));
        javafx.scene.layout.GridPane g = new javafx.scene.layout.GridPane();
        g.setHgap(8);
        g.setVgap(6);
        g.addRow(0, new Label("Nome"), name);
        g.addRow(1, new Label("Valor / máximo"), new HBox(6, value, new Label("/"), max));
        g.addRow(2, new Label("Cor"), new HBox(8, color, shared));
        javafx.scene.layout.GridPane.setHgrow(name, Priority.ALWAYS);
        Label how = new Label("Sem \"todos veem\", só o mestre e quem controla o token enxergam a barra.");
        how.setWrapText(true);
        how.getStyleClass().add("label-muted");
        VBox box = new VBox(8, list, new HBox(8, update, remove), g, add, how);
        box.setPrefWidth(480);
        d.getDialogPane().setContent(box);
        if (d.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return;
        List<com.vttcaseiro.model.TokenBar> chosen = new ArrayList<>(list.getItems());
        recorded("Barras de " + token.getName(), token, () -> table.editToken(token, t -> t.setBars(chosen)));
    }

    private void showAurasDialog(TokenModel token) {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
        d.initOwner(stage);
        d.setTitle("Auras de " + token.getName());
        d.setHeaderText("Efeito que vale pra quem estiver perto. Quem entra no raio ganha, quem sai perde.");
        d.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        ListView<com.vttcaseiro.model.Aura> list = new ListView<>();
        for (com.vttcaseiro.model.Aura a : token.getAuras()) {
            list.getItems().add(new com.vttcaseiro.model.Aura(a.getEffect(), a.getRadiusFeet(), a.getTarget(), a.isIncludeSelf()));
        }
        list.setPrefHeight(120);
        list.setPlaceholder(emptyHint("Nenhuma aura."));
        TextField effect = new TextField();
        effect.setPromptText("ex.: Aura de Proteção [salv+3]  ou  Bênção");
        javafx.scene.control.Spinner<Integer> radius = new javafx.scene.control.Spinner<>(0, com.vttcaseiro.model.Aura.MAX_RADIUS_FEET, 10, 5);
        radius.setEditable(true);
        radius.setPrefWidth(90);
        ComboBox<String> target = new ComboBox<>();
        target.getItems().addAll("aliados", "inimigos", "todos");
        target.setValue("aliados");
        javafx.scene.control.CheckBox self = new javafx.scene.control.CheckBox("vale pra ele também");
        self.setSelected(true);
        Button add = new Button("Adicionar", com.vttcaseiro.view.Icons.icon("add", 14));
        add.setOnAction(e -> {
            if (effect.getText().isBlank()) return;
            list.getItems().add(new com.vttcaseiro.model.Aura(effect.getText(), radius.getValue(), target.getValue(), self.isSelected()));
            effect.clear();
        });
        Button remove = new Button("Tirar a selecionada");
        remove.setOnAction(e -> list.getItems().remove(list.getSelectionModel().getSelectedItem()));
        javafx.scene.layout.GridPane g = new javafx.scene.layout.GridPane();
        g.setHgap(8);
        g.setVgap(6);
        g.addRow(0, new Label("Efeito"), effect);
        g.addRow(1, new Label("Raio (pés)"), radius);
        g.addRow(2, new Label("Vale pra"), new HBox(8, target, self));
        javafx.scene.layout.GridPane.setHgrow(effect, Priority.ALWAYS);
        Label how = new Label("Aliados = mesmo lado (jogadores com jogadores, monstros com monstros). O efeito usa o "
                + "mesmo formato dos efeitos: [ca+1], [salv+3], [ataque+1d4], [vant:salv]...");
        how.setWrapText(true);
        how.getStyleClass().add("label-muted");
        VBox box = new VBox(8, list, remove, g, add, how);
        box.setPrefWidth(480);
        d.getDialogPane().setContent(box);
        if (d.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return;
        table.setAuras(token, new ArrayList<>(list.getItems()));
        logEntries.add(LogEntry.system(list.getItems().isEmpty() ? "Auras de " + token.getName() + " desligadas."
                : token.getName() + " agora tem " + list.getItems().size() + " aura(s)."));
    }

    // ---------------- gerenciador de campanha

    com.vttcaseiro.model.Campaign campaign = new com.vttcaseiro.model.Campaign();
    com.vttcaseiro.view.CampaignView campaignView;
    private final javafx.animation.PauseTransition campaignSave = new javafx.animation.PauseTransition(javafx.util.Duration.millis(700));
    private boolean campaignWired;

    /** Mestre (ou offline): edita. Jogador conectado: ve a parte publica que o mestre mandou. */
    boolean editsCampaign() {
        return networkService.isGm() && (!visiting || campaignFromTable);
    }

    private void openCampaign() {
        wireCampaign();
        if (campaignView != null && campaignView.isShowing()) {
            campaignView.show();
            return;
        }
        campaignView = new com.vttcaseiro.view.CampaignView(stage, campaign, editsCampaign(), c -> {
            campaignSave.playFromStart();
            refreshProgress();
        })
                .withOnlinePlayers(() -> new ArrayList<>(networkService.getOnlinePlayers()));
        campaignView.withPlanActions(new PlanActions()).withProgressActions(new ProgressActions());
        if (editsCampaign()) campaignView.withStoryActions(new StoryActions()).withGmActions(new CampaignActions());
        campaignView.show();
    }

    // ---------------- andares da cena

    private final VBox floorBar = new VBox(4);
    private String floorBarKey;

    /** Andares que esta tela pode mostrar, e qual mostra agora. Jogador: so onde estao os tokens dele. */
    void refreshFloors() {
        if (mapView == null || table == null) return;
        SceneModel s = sceneService.getScene();
        if (mapView.getSceneModel() != s) return; // no meio da troca de cena
        boolean gm = networkService.isGm();
        java.util.SortedSet<Integer> allowed = new java.util.TreeSet<>();
        if (gm) for (SceneModel.Floor f : s.getFloors()) allowed.add(f.id);
        if (allowed.isEmpty()) {
            allowed = com.vttcaseiro.service.FloorRules.floorsOf(s, table::canControl,
                    com.vttcaseiro.service.FloorRules::playerToken);
        }
        int now = sceneService.getViewFloor();
        if (!allowed.contains(now)) now = allowed.first(); // ele mudou de andar: a tela vai junto
        sceneService.setViewFloor(now);
        boolean moved = mapView.getViewFloor() != now;
        mapView.setViewFloor(now);
        if (moved) scenesFogButtons.run();
        if (tvView != null) tvView.setViewFloor(tvFloor());
        StringBuilder key = new StringBuilder(now + "|" + gm);
        for (SceneModel.Floor f : s.getFloors()) if (allowed.contains(f.id)) key.append('|').append(f.id).append(f.name);
        if (key.toString().equals(floorBarKey)) return;
        floorBarKey = key.toString();
        floorBar.getChildren().clear();
        boolean show = s.hasFloors() && allowed.size() > 1;
        floorBar.setVisible(show);
        floorBar.setManaged(show);
        if (!show) return;
        List<SceneModel.Floor> floors = s.getFloors();
        java.util.Collections.reverse(floors); // o de cima em cima
        for (SceneModel.Floor f : floors) {
            if (!allowed.contains(f.id)) continue;
            Button b = new Button(floorName(f));
            b.setMnemonicParsing(false);
            b.setMaxWidth(150);
            b.getStyleClass().add("floor-button");
            if (f.id == now) b.getStyleClass().add("floor-button-on");
            b.setOnAction(e -> showFloor(f.id));
            floorBar.getChildren().add(b);
        }
        if (gm) {
            Button edit = new Button("Andares...");
            edit.setId("floorEdit");
            edit.getStyleClass().addAll("button-flat", "floor-button");
            edit.setOnAction(e -> showFloorsDialog());
            floorBar.getChildren().add(edit);
        }
    }

    /** O botao "neblina ligada" mostra a do andar na tela. */
    private Runnable scenesFogButtons = () -> { };

    private static String floorName(SceneModel.Floor f) {
        return f.name.isBlank() ? "Andar " + f.id : f.name;
    }

    void showFloor(int floor) {
        sceneService.setViewFloor(floor);
        refreshFloors();
    }

    /** A TV acompanha o mestre so nos andares onde tem jogador; senao fica com o grupo. */
    private int tvFloor() {
        SceneModel s = sceneService.getScene();
        java.util.function.Predicate<TokenModel> player = com.vttcaseiro.service.FloorRules::playerToken;
        java.util.SortedSet<Integer> floors = com.vttcaseiro.service.FloorRules.floorsOf(s, player, player);
        int mine = sceneService.getViewFloor();
        return floors.contains(mine) ? mine : com.vttcaseiro.service.FloorRules.groupFloor(s, player);
    }

    void moveToFloor(TokenModel token, int floor) {
        if (!networkService.isGm()) return;
        SceneModel s = sceneService.getScene();
        List<TokenModel> group = new ArrayList<>(mapView.getSelectedTokens());
        if (!group.contains(token)) group = new ArrayList<>(List.of(token));
        for (TokenModel t : group) {
            if (s.floorOf(t) == s.knownFloor(floor)) continue;
            recorded("Andar de " + t.getName(), t, () -> table.editToken(t, x -> x.setFloor(s.knownFloor(floor))));
        }
        logEntries.add(LogEntry.system((group.size() == 1 ? token.getName() + " foi" : group.size() + " tokens foram") + " pra \""
                + s.findFloor(floor).map(Main::floorName).orElse("base") + "\"."));
    }

    /** Mudou a lista ou as imagens dos andares: mostra, grava e manda. */
    private void floorsChanged() {
        SceneModel s = sceneService.getScene();
        floorBarKey = null;
        showSameScene(s, mapView.mapWidth(), mapView.mapHeight());
        scheduleSceneAutosave();
        if (networkService.isConnected() && networkService.isGm()) networkService.sendSceneUpdate(s);
    }

    void showFloorsDialog() {
        if (!masterOnly("mexe nos andares")) return;
        SceneModel s = sceneService.getScene();
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
        d.initOwner(stage);
        d.setTitle("Andares: " + s.getName());
        d.setHeaderText(null);
        d.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CLOSE);
        VBox rows = new VBox(8);
        boolean[] dirty = new boolean[1]; // nomes: manda uma vez so, ao fechar
        Runnable[] fill = new Runnable[1];
        Runnable apply = () -> {
            dirty[0] = false;
            floorsChanged();
            fill[0].run();
        };
        Button addTop = new Button("Andar em cima", com.vttcaseiro.view.Icons.icon("add", 14));
        addTop.setId("floorAddTop");
        Button addBottom = new Button("Andar embaixo", com.vttcaseiro.view.Icons.icon("add", 14));
        addTop.setOnAction(e -> { if (s.addFloor("Andar novo", true) != null) apply.run(); });
        addBottom.setOnAction(e -> { if (s.addFloor("Subsolo", false) != null) apply.run(); });
        fill[0] = () -> {
            rows.getChildren().clear();
            List<SceneModel.Floor> floors = s.getFloors();
            java.util.Collections.reverse(floors);
            for (SceneModel.Floor f : floors) {
                TextField name = new TextField(f.name);
                name.getStyleClass().add("floor-name");
                name.setPrefWidth(160);
                name.textProperty().addListener((o, a, b) -> {
                    f.name = b.length() > 60 ? b.substring(0, 60) : b;
                    dirty[0] = true;
                });
                Button image = new Button(f.id == 0 ? "Usa a imagem da cena" : f.imageAssetId == null ? "Escolher imagem..." : "Trocar imagem...");
                image.setDisable(f.id == 0);
                image.setOnAction(e -> chooseImage("Imagem de " + floorName(f), id -> {
                    if (sceneService.getScene() != s) return;
                    f.imageAssetId = id;
                    apply.run();
                }));
                Button noImage = new Button("Tirar");
                noImage.getStyleClass().add("button-flat");
                noImage.setDisable(f.imageAssetId == null || f.id == 0);
                noImage.setOnAction(e -> {
                    f.imageAssetId = null;
                    apply.run();
                });
                Button up = new Button("↑");
                up.setTooltip(new Tooltip("Mais pra cima"));
                up.setOnAction(e -> { if (s.moveFloor(f.id, true)) apply.run(); });
                Button down = new Button("↓");
                down.setTooltip(new Tooltip("Mais pra baixo"));
                down.setOnAction(e -> { if (s.moveFloor(f.id, false)) apply.run(); });
                Button del = new Button(null, com.vttcaseiro.view.Icons.icon("trash", 13));
                del.setDisable(f.id == 0);
                del.setTooltip(new Tooltip(f.id == 0 ? "A base não dá pra apagar" : "Apagar este andar"));
                del.setOnAction(e -> {
                    Alert a = new Alert(Alert.AlertType.CONFIRMATION, "Apagar \"" + floorName(f) + "\" com as paredes, luzes, objetos, "
                            + "pins, zonas, desenhos e a neblina dele? Os tokens vão pra base. Não dá pra desfazer.");
                    a.initOwner(d.getDialogPane().getScene().getWindow());
                    a.setHeaderText(null);
                    if (a.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return;
                    if (s.removeFloor(f.id)) apply.run();
                });
                HBox row = new HBox(6, name, image, noImage, up, down, del);
                row.setAlignment(Pos.CENTER_LEFT);
                for (javafx.scene.Node n : row.getChildren()) if (n instanceof Button b) b.setMinWidth(Region.USE_PREF_SIZE);
                rows.getChildren().add(row);
            }
            if (floors.isEmpty()) rows.getChildren().add(new Label("Esta cena tem um andar só."));
            addTop.setDisable(floors.size() >= SceneModel.MAX_FLOORS);
            addBottom.setDisable(addTop.isDisabled());
            if (d.getDialogPane().getScene() != null && d.getDialogPane().getScene().getWindow() != null) {
                d.getDialogPane().getScene().getWindow().sizeToScene();
            }
        };
        fill[0].run();
        Label hint = new Label("Todos têm o mesmo tamanho e a mesma grade. O que você puser no mapa fica no andar que está na "
                + "tela. Cada jogador vê o andar do token dele. Pra escada: crie uma zona de portal e escolha o andar.\n"
                + "Os nomes e as imagens vão pro computador de todos, mas só aparecem pra quem está no andar.");
        hint.getStyleClass().add("label-muted");
        hint.setWrapText(true);
        hint.setMinHeight(Region.USE_PREF_SIZE);
        VBox box = new VBox(10, rows, new HBox(8, addTop, addBottom), hint);
        box.setPrefWidth(620);
        d.getDialogPane().setContent(box);
        d.showAndWait();
        if (dirty[0] && sceneService.getScene() == s) floorsChanged();
    }

    // ---------------- invocacoes e transformacoes

    /** Quem estava se concentrando com invocacoes em jogo (pra avisar quando parar). */
    private final java.util.Set<String> concentratingSummoners = new java.util.HashSet<>();

    /** Monstro da mesa pelo nome; null (com aviso) se nao deu pra abrir. */
    private MobSheet mobNamed(String name) {
        try {
            return mobService.open(name);
        } catch (IOException | RuntimeException ex) {
            showError("Não deu pra abrir " + name + ": " + ex.getMessage());
            return null;
        }
    }

    /** Imagem do monstro guardada na mesa (a embutida vira imagem da mesa); null = sem imagem. */
    private String mobImage(MobSheet mob) {
        if (mob.getPortraitImageAssetId() != null || mob.getImageData() == null) return mob.getPortraitImageAssetId();
        try {
            return imageAssetService.importBase64(mob.getImageData());
        } catch (IOException ex) {
            return null;
        }
    }

    private void tell(TokenModel token, String text) {
        if (token.isHiddenFromPlayers()) logEntries.add(LogEntry.system(text + " (escondido: só você vê)"));
        else announce(text);
    }

    void showSummonDialog(TokenModel summoner) {
        if (!masterOnly("invoca criaturas")) return;
        javafx.scene.control.Spinner<Integer> count = new javafx.scene.control.Spinner<>(1, com.vttcaseiro.service.FormService.MAX_SUMMONS, 1);
        count.setPrefWidth(80);
        ComboBox<String> initiative = new ComboBox<>();
        initiative.getItems().addAll("A mesma de quem invocou", "Rolar", "Sem iniciativa");
        initiative.setValue(initiative.getItems().get(0));
        CheckBox concentration = new CheckBox("Depende da concentração de " + summoner.getName() + " (avisa quando parar)");
        concentration.setSelected(com.vttcaseiro.service.FormService.concentrating(summoner));
        HBox row = new HBox(8, new Label("Quantas"), count, new Label("Iniciativa"), initiative);
        row.setAlignment(Pos.CENTER_LEFT);
        Label hint = new Label("Quem controla " + summoner.getName() + " também controla as criaturas.");
        hint.getStyleClass().add("label-muted");
        new com.vttcaseiro.view.MonsterDialog(stage, "Invocar: " + summoner.getName(), "Invocar", mobService.list(), n -> { },
                new VBox(8, row, concentration, hint)).showAndWait().map(this::mobNamed).ifPresent(mob ->
                summon(summoner, mob, count.getValue(), concentration.isSelected(), initiative.getSelectionModel().getSelectedIndex()));
    }

    /** {@code initiative}: 0 a mesma, 1 rolar, 2 nenhuma. */
    void summon(TokenModel summoner, MobSheet mob, int count, boolean concentration, int initiative) {
        if (!networkService.isGm() || sceneService.getScene().findToken(summoner.getId()).isEmpty()) return;
        List<TokenModel> made = com.vttcaseiro.service.FormService.summon(sceneService.getScene(), summoner, mob, count,
                concentration, initiative == 0, mapView.mapWidth(), mapView.mapHeight());
        String image = mobImage(mob);
        List<String> rolled = new ArrayList<>();
        for (TokenModel t : made) {
            if (image != null) {
                t.setImageAssetId(image);
                t.setImageData(null);
            }
            if (initiative == 1) {
                t.setInitiative(1 + java.util.concurrent.ThreadLocalRandom.current().nextInt(20) + t.getInitiativeBonus());
                rolled.add(String.valueOf(t.getInitiative()));
            }
            addTokenToScene(t);
        }
        if (concentration && com.vttcaseiro.service.FormService.concentrating(summoner)) concentratingSummoners.add(summoner.getId());
        tell(summoner, summoner.getName() + " invocou " + (made.size() == 1 ? mob.getName() : made.size() + "x " + mob.getName()) + "."
                + (rolled.isEmpty() ? "" : " Iniciativa: " + String.join(", ", rolled) + "."));
    }

    void dismissSummons(TokenModel summoner) {
        if (!networkService.isGm()) return;
        concentratingSummoners.remove(summoner.getId());
        List<TokenModel> gone = com.vttcaseiro.service.FormService.summonsOf(sceneService.getScene(), summoner);
        for (TokenModel t : gone) tokenActions.remove(t); // cada uma volta com Ctrl+Z
        if (!gone.isEmpty()) tell(summoner, "As invocações de " + summoner.getName() + " foram embora.");
    }

    void showTransformDialog(TokenModel token) {
        if (!masterOnly("transforma tokens")) return;
        if (!editsCampaign()) {
            showError("A campanha desta mesa ainda não chegou. Tente de novo daqui a pouco.");
            return;
        }
        Optional<CharacterSheet> sheet = table.linkedSheet(token);
        ComboBox<String> how = new ComboBox<>();
        how.getItems().addAll("Polymorph", "Wild Shape", "Outra");
        how.setValue(sheet.isPresent() ? "Wild Shape" : "Outra");
        javafx.scene.control.Spinner<Integer> temp = new javafx.scene.control.Spinner<>(0, 9999, 0);
        temp.setEditable(true);
        temp.setPrefWidth(100);
        CheckBox mind = new CheckBox("Mantém INT, SAB e CAR dele");
        CheckBox drop = new CheckBox("Os PV temporários somem ao voltar");
        CheckBox chat = new CheckBox("Avisar no chat");
        chat.setSelected(sheet.isPresent() && !token.isHiddenFromPlayers()); // um PdM disfarcado nao se entrega sozinho
        MobSheet[] picked = new MobSheet[1];
        Runnable preset = () -> {
            boolean wild = how.getValue().equals("Wild Shape");
            mind.setSelected(wild);
            drop.setSelected(how.getValue().equals("Polymorph"));
            temp.getValueFactory().setValue(how.getValue().equals("Polymorph") && picked[0] != null ? picked[0].getHitPointsAverage()
                    : wild ? sheet.map(CharacterSheet::getLevel).orElse(0) : 0);
        };
        how.valueProperty().addListener((o, a, b) -> preset.run());
        preset.run();
        HBox row = new HBox(8, new Label("Como"), how, new Label("PV temporários"), temp);
        row.setAlignment(Pos.CENTER_LEFT);
        Label hint = new Label("O PV continua o mesmo. Imagem, tamanho, visão no escuro, CA, resistências e salvaguardas passam a "
                + "ser da forma. No Wild Shape, confira os PV temporários (nível de Druid) e as proficiências dele.");
        hint.getStyleClass().add("label-muted");
        hint.setWrapText(true);
        new com.vttcaseiro.view.MonsterDialog(stage, "Transformar: " + token.getName(), "Transformar", mobService.list(), n -> {
            picked[0] = mobNamed(n);
            preset.run();
        }, new VBox(8, row, mind, drop, chat, hint)).showAndWait().map(this::mobNamed).ifPresent(mob ->
                transform(token, mob, temp.getValue() == null ? 0 : temp.getValue(), mind.isSelected(), drop.isSelected(), chat.isSelected()));
    }

    void transform(TokenModel token, MobSheet mob, int tempHp, boolean keepsMind, boolean dropTemp, boolean chat) {
        if (!editsCampaign() || token.getFormId() != null || sceneService.getScene().findToken(token.getId()).isEmpty()) return;
        int had = token.getTempHp() == null ? 0 : token.getTempHp();
        boolean gains = tempHp > had; // PV temporario nao soma: fica o maior
        String image = mobImage(mob);
        // os PV temporarios antes da forma (senao pareceria que ja acabaram)
        if (gains) table.setHp(token, token.getCurrentHp(), token.getMaxHp(), tempHp);
        table.editToken(token, t -> campaign.getOriginalForms().put(t.getId(),
                com.vttcaseiro.service.FormService.transform(t, mob, image, keepsMind, dropTemp && gains)));
        saveForms();
        String text = token.getName() + " se transformou em " + mob.getName() + ".";
        if (chat) tell(token, text);
        else logEntries.add(LogEntry.system(text + " (só você vê)"));
    }

    void revertForm(TokenModel token) {
        if (!editsCampaign() || token.getFormId() == null) return;
        com.vttcaseiro.model.OriginalForm o = campaign.getOriginalForms().remove(token.getId());
        MobSheet own = token.getMobSheetId() == null ? null : mobService.findById(token.getMobSheetId()).orElse(null);
        table.editToken(token, t -> com.vttcaseiro.service.FormService.revert(t, o, table.linkedSheet(t).orElse(null), own));
        if (o != null && o.dropTempHp) table.setHp(token, token.getCurrentHp(), token.getMaxHp(), null);
        table.linkedSheet(token).ifPresent(table::pushSheetToTokens); // o retrato pode ter mudado no meio
        saveForms();
        logEntries.add(LogEntry.system(token.getName() + " voltou à forma original (só você vê este aviso)."));
    }

    private void saveForms() {
        campaignSave.stop(); // o pushCampaign ja leva o que estava esperando
        pushCampaign();
    }

    /** So o mestre ve: PV temporarios da forma acabaram, ou quem invocou parou de se concentrar. Nada muda sozinho. */
    private void watchForms(TokenModel token) {
        if (!editsCampaign()) return;
        com.vttcaseiro.model.OriginalForm o = token.getFormId() == null ? null : campaign.getOriginalForms().get(token.getId());
        if (o != null && o.dropTempHp && !o.warned && token.getTempHp() == null) {
            o.warned = true;
            logEntries.add(LogEntry.system("Acabaram os PV temporários da forma de " + token.getName()
                    + ". Se a magia termina, use o botão direito > Voltar à forma original."));
        }
        boolean linked = com.vttcaseiro.service.FormService.summonsOf(sceneService.getScene(), token).stream()
                .anyMatch(TokenModel::isSummonConcentration);
        if (!linked) return;
        if (com.vttcaseiro.service.FormService.concentrating(token)) {
            concentratingSummoners.add(token.getId());
        } else if (concentratingSummoners.remove(token.getId())) {
            logEntries.add(LogEntry.system(token.getName() + " parou de se concentrar. Se as criaturas somem, use o botão "
                    + "direito > Dispensar invocações."));
        }
    }

    // ---------------- cenas de historia

    private final com.vttcaseiro.view.StoryView storyView =
            new com.vttcaseiro.view.StoryView(this::storyImage, () -> networkService.isGm(), this::endStory);
    private com.vttcaseiro.view.StoryView tvStory;
    /** A cena que esta no ar pra mesa (continua aqui mesmo se eu esconder so pra mim). */
    private com.vttcaseiro.model.StoryScene storyNow;
    /** Musica da cena, e a que tocava antes (volta quando a cena acaba). */
    private com.vttcaseiro.model.AudioCommand storyMusic;
    private com.vttcaseiro.model.AudioCommand musicBeforeStory;
    private com.vttcaseiro.model.AudioCommand musicNow;

    private javafx.scene.image.Image storyImage(String assetId) {
        if (imageAssetService == null) return null;
        try {
            var l = com.vttcaseiro.view.SafeImage.read(imageAssetService.readBytes(assetId), 4096, 4096L * 4096L);
            return l == null ? null : l.image();
        } catch (IOException | RuntimeException ex) {
            return null; // ainda chegando pela rede
        }
    }

    /** O mestre mostra pra todos, com a musica da cena. */
    void startStory(com.vttcaseiro.model.StoryScene s) {
        if (!networkService.isGm()) return;
        com.vttcaseiro.model.StoryScene shown = s.forPlayers();
        if (networkService.isConnected()) networkService.sendStory(shown); // volta do servidor pra todos, inclusive pra mim
        else showStory(shown);
        if (s.musicId == null) return;
        if (storyMusic == null || musicNow != storyMusic) musicBeforeStory = musicNow; // de uma cena pra outra guarda a de antes
        soundUi.playlist.clear(); // senao a lista trocaria a musica no meio da cena
        storyMusic = com.vttcaseiro.model.AudioCommand.play(com.vttcaseiro.model.AudioCommand.MUSIC, s.musicId, s.musicName);
        gmAudio(storyMusic);
    }

    void endStory() {
        if (!networkService.isGm()) return;
        if (networkService.isConnected()) networkService.sendStory(null);
        else showStory(null);
        if (storyMusic != null && musicNow == storyMusic) { // se o mestre trocou a musica no meio, fica a dele
            gmAudio(musicBeforeStory != null ? musicBeforeStory
                    : com.vttcaseiro.model.AudioCommand.stop(com.vttcaseiro.model.AudioCommand.MUSIC));
        }
        storyMusic = null;
        musicBeforeStory = null;
    }

    void showStory(com.vttcaseiro.model.StoryScene s) {
        storyNow = s;
        storyView.show(s);
        if (tvStory != null) tvStory.show(s);
    }

    private class StoryActions implements com.vttcaseiro.view.CampaignView.StoryActions {
        @Override
        public void chooseImage(String title, java.util.function.Consumer<String> chosen) {
            Main.this.chooseImage(title, chosen);
        }

        @Override public javafx.scene.image.Image image(String assetId) { return storyImage(assetId); }
        @Override public List<com.vttcaseiro.model.SoundEntry> sounds() { return soundIndex == null ? List.of() : soundIndex.load(); }
        @Override public void show(com.vttcaseiro.model.StoryScene s) { startStory(s); }
        @Override public void end() { endStory(); }
    }

    // ---------------- pausa e limites da mesa

    private final VBox pauseBanner = new VBox(12);
    private final Button pauseResume = new Button("Continuar o jogo");
    private Label tvPause;
    private boolean tablePaused;
    /** O relogio do turno foi parado pela pausa (volta junto com ela). */
    private boolean pauseStoppedTimer;
    private com.vttcaseiro.view.SafetyView safetyView;

    private static Label pauseText() {
        Label l = new Label("Pausa. Vamos parar um pouco. Ninguém precisa explicar o motivo.");
        l.getStyleClass().add("pause-text");
        l.setWrapText(true);
        l.setMaxWidth(420);
        l.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
        return l;
    }

    void requestPause() {
        if (networkService.isConnected()) networkService.sendTablePause(true);
        else showTablePause(true);
    }

    void endPause() {
        if (!networkService.isGm()) return;
        if (networkService.isConnected()) networkService.sendTablePause(false);
        else showTablePause(false);
    }

    void showTablePause(boolean on) {
        boolean gm = networkService.isGm();
        pauseResume.setVisible(gm);
        pauseResume.setManaged(gm);
        pauseBanner.setVisible(on);
        if (tvPause != null) tvPause.setVisible(on);
        if (on == tablePaused) return;
        tablePaused = on;
        // quem manda no relogio do turno: o programa que hospeda (ou o unico, fora da rede)
        if (table == null || !gm || networkService.isConnected() && networkService.getHostPort() <= 0) return;
        var enc = sceneService.getScene().getEncounter();
        if (on && enc.isActive() && enc.getTurnSeconds() > 0 && !enc.isTimerPaused()) {
            pauseStoppedTimer = true;
            table.setTurnTimerPaused(true);
        } else if (!on && pauseStoppedTimer) {
            pauseStoppedTimer = false;
            table.setTurnTimerPaused(false);
        }
    }

    void openLimits() {
        if (safetyView == null) safetyView = new com.vttcaseiro.view.SafetyView(stage, new LimitActions());
        safetyView.show();
    }

    /** So o programa que hospeda (ou fora da rede) guarda os limites. */
    private boolean keepsLimits() {
        return editsCampaign() && (!networkService.isConnected() || networkService.getHostPort() > 0);
    }

    void applyLimit(com.vttcaseiro.net.NetMessage.LimitRequest r) {
        if (!keepsLimits()) return;
        var limits = campaign.getLimits();
        boolean changed = r.remove ? com.vttcaseiro.model.SafetyLimit.removeMine(limits, r.key)
                : com.vttcaseiro.model.SafetyLimit.add(limits, "VEIL".equals(r.kind) ? com.vttcaseiro.model.SafetyLimit.Kind.VEIL
                        : com.vttcaseiro.model.SafetyLimit.Kind.LINE, r.text, r.key);
        if (changed) limitsChanged();
    }

    private void limitsChanged() {
        campaignSave.stop(); // o pushCampaign ja leva o que estava esperando
        pushCampaign();
        logEntries.add(LogEntry.system("Os limites da mesa mudaram (botão Pausa > Limites da mesa)."));
        if (safetyView != null) safetyView.refresh();
    }

    private class LimitActions implements com.vttcaseiro.view.SafetyView.Actions {
        @Override public List<com.vttcaseiro.model.SafetyLimit> limits() {
            return visiting && !campaignFromTable ? List.of() : List.copyOf(campaign.getLimits());
        }
        @Override public boolean canWrite() { return keepsLimits() || networkService.isConnected() && campaignFromTable; }
        @Override public boolean canRemoveAny() { return keepsLimits(); }

        @Override
        public void add(com.vttcaseiro.model.SafetyLimit.Kind kind, String text, String key) {
            var r = new com.vttcaseiro.net.NetMessage.LimitRequest();
            r.kind = kind.name();
            r.text = text;
            r.key = key;
            send(r);
        }

        @Override
        public void removeMine(String key) {
            var r = new com.vttcaseiro.net.NetMessage.LimitRequest();
            r.remove = true;
            r.key = key;
            send(r);
        }

        private void send(com.vttcaseiro.net.NetMessage.LimitRequest r) {
            if (keepsLimits()) applyLimit(r);
            else networkService.sendLimit(r);
        }

        @Override
        public void removeAny(com.vttcaseiro.model.SafetyLimit limit) {
            if (keepsLimits() && campaign.getLimits().removeIf(l -> l.getText().equals(limit.getText()))) limitsChanged();
        }

        @Override public String loadMine() { return AppSettings.getString("limits.mine", "[]"); }
        @Override public void saveMine(String json) { AppSettings.setString("limits.mine", json); }
    }

    // ---------------- relogios e desafios sobre o mapa

    private final com.vttcaseiro.view.ProgressPanel progressPanel =
            new com.vttcaseiro.view.ProgressPanel(new ProgressActions(), () -> editsCampaign());
    private com.vttcaseiro.view.ProgressPanel tvProgress;

    /** O que vale agora no mapa: na mesa de outra pessoa, so o que veio dela (nunca a minha campanha). */
    void refreshProgress() {
        var list = campaign == null || visiting && !campaignFromTable
                ? List.<com.vttcaseiro.model.ProgressTracker>of() : campaign.getProgress();
        progressPanel.update(list);
        // a TV e dos jogadores: so a copia publica (sem os escondidos nem a CD escondida)
        if (tvProgress != null) tvProgress.update(list.isEmpty() ? list : campaign.publicCopy().getProgress());
    }

    private class ProgressActions implements com.vttcaseiro.view.ProgressPanel.Actions {
        @Override
        public void advance(com.vttcaseiro.model.ProgressTracker tracker, int amount) {
            var t = current(tracker);
            if (t != null && t.advance(amount)) changed(t, null);
        }

        @Override
        public void result(com.vttcaseiro.model.ProgressTracker tracker, String who, boolean success, String note) {
            var t = current(tracker);
            if (t != null && t.addResult(who, success, note)) {
                changed(t, (who.isBlank() ? "Alguém" : who.strip()) + ": " + (success ? "sucesso" : "falha") + " em \"" + t.getName() + "\" (" + t.progressText() + ")");
            }
        }

        @Override
        public void undo(com.vttcaseiro.model.ProgressTracker tracker) {
            var t = current(tracker);
            if (t != null && t.undoResult()) changed(t, null);
        }

        /** O mesmo item na campanha de agora (ela pode ter sido trocada com o menu aberto); null se nao da pra mexer. */
        private com.vttcaseiro.model.ProgressTracker current(com.vttcaseiro.model.ProgressTracker t) {
            return !editsCampaign() ? null
                    : campaign.getProgress().stream().filter(x -> x.id.equals(t.id)).findFirst().orElse(null);
        }

        @Override
        public List<String> names() {
            return campaign.getPlayers().stream().map(p -> p.character.isBlank() ? p.player : p.character)
                    .filter(n -> !n.isBlank()).distinct().toList();
        }

        private void changed(com.vttcaseiro.model.ProgressTracker t, String text) {
            boolean ended = t.state() != com.vttcaseiro.model.ProgressTracker.State.RUNNING;
            for (String line : new String[]{text, ended ? t.getName() + ": " + t.stateText().toLowerCase() + "!" : null}) {
                if (line == null) continue;
                if (t.visible) announce(line);
                else logEntries.add(LogEntry.system(line + " (escondido: só você vê)"));
            }
            campaignSave.stop(); // o pushCampaign ja leva o que estava esperando
            pushCampaign();
            refreshProgress();
            if (campaignView != null && campaignView.isShowing()) campaignView.refreshProgress();
        }
    }

    private class PlanActions implements com.vttcaseiro.view.NextSessionPane.Actions {
        @Override
        public String playerId() {
            return networkService.getPlayerId();
        }

        @Override
        public String playerName() {
            return networkService.getPlayerName();
        }

        @Override
        public boolean canAnswer() {
            return networkService.isConnected() && !networkService.isGm() && !networkService.isSpectator();
        }

        @Override
        public void answer(String planId, String optionId, String answer) {
            var a = new com.vttcaseiro.net.NetMessage.SessionAnswer();
            a.planId = planId;
            a.optionId = optionId;
            a.answer = answer;
            networkService.sendSessionAnswer(a);
        }

        @Override
        public void announce(String text) {
            Main.this.announce(text);
        }

        @Override
        public void copy(String text) {
            javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
            cc.putString(text);
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(cc);
        }

        @Override
        public void saveCalendar(String text) {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Salvar no calendário");
            chooser.setInitialFileName("proxima-sessao.ics");
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Calendário", "*.ics"));
            File file = chooser.showSaveDialog(campaignView != null && campaignView.isShowing() ? campaignView.getStage() : stage);
            if (file == null) return;
            try {
                com.vttcaseiro.library.AtomicFiles.writeString(file.toPath(), text);
                logEntries.add(LogEntry.system("Arquivo do calendário salvo: " + file.getName() + ". Abra pra adicionar ao seu calendário."));
            } catch (IOException ex) {
                showError("Não deu pra salvar o calendário: " + ex.getMessage());
            }
        }

        @Override
        public String campaignName() {
            // na mesa de outra pessoa, o nome da minha mesa nao e o da campanha
            return visiting || campaignFromTable || mesaRepository == null ? "nossa campanha" : mesaRepository.getName();
        }
    }

    /** Resposta de um jogador: so o programa que hospeda a mesa grava (os outros mestres recebem a campanha pronta). */
    void applySessionAnswer(com.vttcaseiro.net.NetMessage.SessionAnswer a) {
        if (networkService.getHostPort() <= 0 || !editsCampaign()) return;
        var plan = campaign.getNextSession();
        if (!plan.answer(a.planId, a.optionId, a.playerId, a.player, a.answer)) return;
        pushCampaign();
        if (campaignView != null && campaignView.isShowing()) campaignView.refreshNextSession();
    }

    private String planNotice = "";

    /** Avisa uma vez (por pergunta) que falta responder sobre a proxima sessao. */
    void remindNextSession(com.vttcaseiro.model.Campaign c) {
        var plan = c.getNextSession();
        String key = plan.getId() + plan.openOptions().stream().map(o -> o.id).toList();
        if (plan.isEmpty() || key.equals(planNotice) || !new PlanActions().canAnswer()
                || !plan.waitingFor(networkService.getPlayerId())) return;
        planNotice = key;
        logEntries.add(LogEntry.system("O mestre quer saber se você pode na próxima sessão. Responda em Campanha > Próxima sessão."));
    }

    /** Uma vez: gravar/mandar depois de parar de digitar, e mandar a campanha quando o mestre entra na rede. */
    private void wireCampaign() {
        if (campaignWired) return;
        campaignWired = true;
        campaignSave.setOnFinished(e -> pushCampaign());
        networkService.statusProperty().addListener((o, a, b) -> Platform.runLater(() -> {
            // so quem hospeda: outro mestre que entra nao pode trocar a campanha e as lojas do dono da mesa
            if (networkService.isConnected() && networkService.getHostPort() > 0) {
                networkService.sendCampaign(campaign);
                if (shopStore != null) networkService.sendShops(workingShops());
            }
        }));
    }

    /** Parcelas, itens nao identificados e encontros prontos: o que a Campanha pede pro resto do programa. */
    private class CampaignActions implements com.vttcaseiro.view.CampaignView.GmActions {
        private static final String GROUP = "Inventário do grupo";

        /** A ficha (a aberta na janela, se estiver) pelo nome da lista. */
        private CharacterSheet sheetNamed(String name) throws IOException {
            CharacterSheetView v = sheetFiles.openViewFor(name);
            return v != null ? v.getSheet() : characterService.open(name);
        }

        private void saveSheet(CharacterSheet sheet) {
            try {
                characterService.save(sheet);
                networkService.sendCharacterSync(sheet);
                CharacterSheetView v = openSheetViews.get(sheet.getId());
                if (v != null) v.reload(sheet);
            } catch (IOException ex) {
                showError("Não deu pra salvar a ficha " + sheet.getName() + ": " + ex.getMessage());
            }
        }

        private void saveParty() {
            try {
                savePartyFile();
                networkService.sendPartySync(partyService.getParty());
                partyUi.refreshPartyInventoryList();
            } catch (IOException ex) {
                showError("Não deu pra salvar o grupo: " + ex.getMessage());
            }
        }

        @Override
        public void deliver(com.vttcaseiro.model.Campaign.Parcel parcel) {
            List<String> names = characterService.list();
            javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
            d.initOwner(campaignView.getStage());
            d.setTitle("Entregar tesouro");
            d.setHeaderText(parcel.name.isBlank() ? null : parcel.name);
            javafx.scene.control.ButtonType ok = new javafx.scene.control.ButtonType("Entregar",
                    javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
            d.getDialogPane().getButtonTypes().addAll(ok, javafx.scene.control.ButtonType.CANCEL);
            ComboBox<String> itemsTo = new ComboBox<>();
            itemsTo.getItems().add(GROUP);
            itemsTo.getItems().addAll(names);
            itemsTo.setValue(GROUP);
            javafx.util.Callback<ListView<String>, ListCell<String>> sheetCells = lv -> new ListCell<>() {
                @Override protected void updateItem(String f, boolean empty) {
                    super.updateItem(f, empty);
                    setText(empty || f == null ? null : GROUP.equals(f) ? f : sheetLabel(f));
                }
            };
            itemsTo.setCellFactory(sheetCells);
            itemsTo.setButtonCell(sheetCells.call(null));
            VBox coinBoxes = new VBox(4);
            List<javafx.scene.control.CheckBox> coinChecks = new ArrayList<>();
            for (String n : names) {
                javafx.scene.control.CheckBox c = new javafx.scene.control.CheckBox(sheetLabel(n));
                c.setUserData(n);
                coinChecks.add(c);
                coinBoxes.getChildren().add(c);
            }
            Label coinHint = new Label("Nenhum marcado: as moedas vão junto com os itens.");
            coinHint.getStyleClass().add("label-muted");
            long players = campaign.getPlayers().stream().filter(p -> p.visible).count();
            javafx.scene.control.CheckBox xp = new javafx.scene.control.CheckBox(parcel.xp <= 0 ? "Sem XP nesta parcela"
                    : "Dividir " + parcel.xp + " XP entre os " + players + " jogadores da Campanha");
            xp.setSelected(parcel.xp > 0 && players > 0);
            xp.setDisable(parcel.xp <= 0 || players == 0);
            VBox box = new VBox(8, new Label("Itens vão para"), itemsTo, new Label("Dividir as moedas entre"),
                    coinBoxes, coinHint, xp);
            box.setPrefWidth(420);
            d.getDialogPane().setContent(new ScrollPane(box));
            if (d.showAndWait().filter(b -> b == ok).isEmpty()) return;
            try {
                java.util.Map<String, CharacterSheet> touched = new java.util.LinkedHashMap<>();
                java.util.function.Function<String, com.vttcaseiro.service.TreasureService.Target> target = n -> {
                    if (GROUP.equals(n)) return new com.vttcaseiro.service.TreasureService.Target("o grupo",
                            partyService.getParty().getSharedInventory());
                    try {
                        CharacterSheet sh = touched.computeIfAbsent(n, k -> {
                            try {
                                return sheetNamed(k);
                            } catch (IOException ex) {
                                throw new java.io.UncheckedIOException(ex);
                            }
                        });
                        return new com.vttcaseiro.service.TreasureService.Target(sh.getName(), sh.getInventory());
                    } catch (java.io.UncheckedIOException ex) {
                        throw ex;
                    }
                };
                var to = target.apply(itemsTo.getValue());
                List<com.vttcaseiro.service.TreasureService.Target> coins = new ArrayList<>();
                for (javafx.scene.control.CheckBox c : coinChecks) if (c.isSelected()) coins.add(target.apply((String) c.getUserData()));
                String summary = com.vttcaseiro.service.TreasureService.deliver(campaign, parcel, to, coins,
                        xp.isSelected(), com.vttcaseiro.view.CampaignView.todayText());
                touched.values().forEach(this::saveSheet);
                if (GROUP.equals(itemsTo.getValue()) || coins.stream().anyMatch(t -> t.label().equals("o grupo"))) saveParty();
                pushCampaign();
                campaignView.reload(campaign);
                announce(summary);
            } catch (RuntimeException ex) {
                showError("Não deu pra entregar: " + ex.getMessage());
            }
        }

        @Override
        public void identify(com.vttcaseiro.model.Campaign.Secret secret) {
            int changed = 0;
            List<com.vttcaseiro.inventory.Inventory> group = List.of(partyService.getParty().getSharedInventory());
            if (com.vttcaseiro.service.TreasureService.holds(group.get(0), secret.id)) {
                changed += com.vttcaseiro.service.TreasureService.identify(campaign, secret.id, group);
                saveParty();
            }
            for (String n : characterService.list()) {
                try {
                    CharacterSheet sh = sheetNamed(n);
                    if (!com.vttcaseiro.service.TreasureService.holds(sh.getInventory(), secret.id)) continue;
                    changed += com.vttcaseiro.service.TreasureService.identify(campaign, secret.id, List.of(sh.getInventory()));
                    saveSheet(sh);
                } catch (IOException | RuntimeException ex) {
                    // ficha ilegivel: pula
                }
            }
            secret.identified = true;
            pushCampaign();
            announce("Item identificado: \"" + secret.publicName + "\" é " + secret.trueName + "."
                    + (changed == 0 ? " (ninguém está com ele agora)" : ""));
        }

        @Override
        public void weatherToMap(com.vttcaseiro.model.Campaign.Calendar.DayWeather weather) {
            setSceneWeather(weather.mapEffect());
        }

        @Override
        public void announce(String text) {
            Main.this.announce(text);
        }

        @Override
        public void pickClimate() {
            azgaarUi.onWorldClimate();
        }

        @Override
        public void timeAdvanced(long from, long to) {
            var cal = campaign.getCalendar();
            var due = cal.due(from, to);
            if (!due.isEmpty()) {
                StringBuilder sb = new StringBuilder();
                for (var ev : due) {
                    ev.done = true;
                    String line = cal.dateTextOf(ev.day) + " " + String.format("%02d:%02d", ev.minute / 60, ev.minute % 60)
                            + " — " + ev.title;
                    sb.append(line).append(ev.notes.isBlank() ? "" : "\n   " + ev.notes).append('\n');
                    if (ev.visible) announce("Calendário: " + line);
                    else logEntries.add(LogEntry.system("Evento (só você vê): " + line));
                }
                pushCampaign();
                Alert a = new Alert(Alert.AlertType.INFORMATION, sb.toString().trim());
                a.initOwner(campaignView != null && campaignView.isShowing() ? campaignView.getStage() : stage);
                a.setTitle("Eventos do calendário");
                a.setHeaderText(due.size() == 1 ? "Chegou um evento marcado" : "Chegaram " + due.size() + " eventos marcados");
                a.show();
            }
            if (cal.lightFollowsClock && table != null) {
                SceneModel sc = sceneService.getScene();
                String period = cal.lightPeriod();
                boolean dark = period.equals("noite");
                boolean dim = period.equals("penumbra");
                if (sc.isDark() != dark || sc.isDim() != dim) {
                    table.setVisionSettings(sc.isVisionEnabled(), dark, dim, sc.isFogByVision());
                    logEntries.add(LogEntry.system("Luz da cena: " + (dark ? "noite (escuro)" : dim ? "penumbra" : "dia (claro)")
                            + ", " + cal.timeText() + "."));
                }
            }
        }

        @Override
        public com.vttcaseiro.model.Campaign.PreparedEncounter captureSelection() {
            List<TokenModel> sel = mapView.getSelectedTokens();
            if (sel.isEmpty()) {
                showError("Selecione os tokens do encontro no mapa primeiro (Shift+clique ou arraste uma caixa).");
                return null;
            }
            double minX = sel.stream().mapToDouble(TokenModel::getX).min().orElse(0);
            double minY = sel.stream().mapToDouble(TokenModel::getY).min().orElse(0);
            var enc = new com.vttcaseiro.model.Campaign.PreparedEncounter();
            enc.name = sel.size() == 1 ? sel.get(0).getName() : sel.get(0).getName() + " e outros";
            com.google.gson.Gson gson = new com.google.gson.Gson();
            for (TokenModel t : sel) {
                TokenModel copy = gson.fromJson(gson.toJson(t), TokenModel.class);
                copy.setX(t.getX() - minX); // posicao relativa ao canto do grupo
                copy.setY(t.getY() - minY);
                copy.setInitiative(null);
                enc.tokens.add(copy);
            }
            logEntries.add(LogEntry.system("Encontro pronto salvo: " + sel.size() + " token(s)."));
            return enc;
        }

        @Override
        public void deploy(com.vttcaseiro.model.Campaign.PreparedEncounter enc, boolean hidden, boolean rollInitiative) {
            javafx.geometry.Point2D anchor = mapView.suggestTokenPosition(0);
            com.google.gson.Gson gson = new com.google.gson.Gson();
            int n = 0;
            for (TokenModel saved : enc.tokens) {
                TokenModel t = gson.fromJson(gson.toJson(saved), TokenModel.class);
                t.assignNewId();
                t.setX(anchor.getX() + saved.getX());
                t.setY(anchor.getY() + saved.getY());
                t.setHiddenFromPlayers(hidden || saved.isHiddenFromPlayers());
                t.setInitiative(null);
                boolean online = networkService.isConnected();
                // online, a iniciativa vai junto na mensagem de adicionar; offline, rola depois que o token existe
                if (rollInitiative && online) table.rollInitiative(t, true);
                addTokenToScene(t);
                if (rollInitiative && !online) table.rollInitiative(t, true);
                n++;
            }
            logEntries.add(LogEntry.system("Encontro \"" + enc.name + "\" no mapa: " + n + " token(s)"
                    + (rollInitiative ? ", iniciativa rolada" : "") + "."));
        }
    }

    void pushCampaign() {
        if (!editsCampaign()) return;
        saveCampaignFile();
        if (networkService.isConnected()) networkService.sendCampaign(campaign);
    }

    private void showMesaSettings() {
        if (mesaSettingsWindow == null) {
            VBox settings = new VBox(8);
            settings.setPadding(new Insets(12));
            ComboBox<String> themePicker = Theme.picker();
            Label themeHint = new Label("Muda as cores do programa todo na hora (fica salvo neste computador).");
            themeHint.getStyleClass().add("label-muted");
            themeHint.setWrapText(true);
            settings.getChildren().addAll(sectionLabel("Aparência"), themePicker, themeHint);
            javafx.scene.control.ComboBox<String> scaleBox = new javafx.scene.control.ComboBox<>();
            double uiScaleNow;
            try {
                uiScaleNow = Double.parseDouble(AppSettings.getString("ui.scale", "1"));
            } catch (RuntimeException ex) {
                uiScaleNow = 1;
            }
            for (double sc : UI_SCALES) {
                scaleBox.getItems().add(Math.round(sc * 100) + "%" + (sc == 1.0 ? " (normal)" : ""));
                if (Math.abs(sc - uiScaleNow) < 0.01) scaleBox.getSelectionModel().select(scaleBox.getItems().size() - 1);
            }
            Label scaleHint = new Label("Letra e botões maiores ou menores. Vale na próxima vez que o programa abrir.");
            scaleHint.getStyleClass().add("label-muted");
            scaleHint.setWrapText(true);
            scaleBox.setOnAction(e -> {
                int i = scaleBox.getSelectionModel().getSelectedIndex();
                if (i < 0) return;
                AppSettings.setString("ui.scale", String.valueOf(UI_SCALES[i]));
                scaleHint.setText("Guardado: " + scaleBox.getValue() + ". Feche e abra o programa pra ver.");
            });
            HBox scaleRow = new HBox(8, new Label("Tamanho da interface"), scaleBox);
            scaleRow.setAlignment(Pos.CENTER_LEFT);
            settings.getChildren().addAll(scaleRow, scaleHint);
            ComboBox<String> langBox = new ComboBox<>();
            java.util.List<String> langCodes = new java.util.ArrayList<>(I18n.LANGUAGES.keySet());
            for (String code : langCodes) langBox.getItems().add(I18n.LANGUAGES.get(code));
            langBox.getStyleClass().add(I18n.SKIP); // o nome de cada lingua fica na propria lingua
            langBox.getSelectionModel().select(Math.max(0, langCodes.indexOf(I18n.chosen())));
            Label langHint = new Label("Idioma do programa. Vale na próxima vez que o programa abrir. Nomes de magias, "
                    + "talentos e habilidades continuam em inglês.");
            langHint.getStyleClass().add("label-muted");
            langHint.setWrapText(true);
            langBox.setOnAction(e -> {
                int i = langBox.getSelectionModel().getSelectedIndex();
                if (i < 0) return;
                AppSettings.setString(I18n.PREF, langCodes.get(i));
                langHint.setText("Guardado: " + langBox.getValue() + ". Feche e abra o programa pra ver.");
            });
            HBox langRow = new HBox(8, new Label("Idioma"), langBox);
            langRow.setAlignment(Pos.CENTER_LEFT);
            settings.getChildren().addAll(langRow, langHint);
            CheckBox miniBox = new CheckBox("Minimapa no canto do mapa (aparece quando o mapa não cabe na tela)");
            miniBox.setSelected(AppSettings.getBool("minimapa", true));
            miniBox.setOnAction(e -> {
                AppSettings.setBool("minimapa", miniBox.isSelected());
                if (miniMap != null) miniMap.setEnabled(miniBox.isSelected() && !lightMode());
            });
            settings.getChildren().add(miniBox);
            CheckBox spellFx = new CheckBox("Efeitos visuais de magia no mapa (explosão, raio, brilho)");
            spellFx.setSelected(AppSettings.getBool("efeitosMagia", true));
            spellFx.setOnAction(e -> AppSettings.setBool("efeitosMagia", spellFx.isSelected()));
            settings.getChildren().add(spellFx);
            CheckBox shareCursor = new CheckBox("Mostrar o meu mouse e a minha régua no mapa pros outros");
            shareCursor.setSelected(AppSettings.getBool("cursor.share", true));
            shareCursor.setOnAction(e -> {
                AppSettings.setBool("cursor.share", shareCursor.isSelected());
                if (!shareCursor.isSelected() && networkService.isConnected()) networkService.sendMapCursor(null, null);
            });
            CheckBox showCursors = new CheckBox("Ver o mouse e a régua dos outros no mapa (com o nome)");
            showCursors.setSelected(AppSettings.getBool("cursor.show", true));
            showCursors.setOnAction(e -> {
                AppSettings.setBool("cursor.show", showCursors.isSelected());
                if (!showCursors.isSelected()) mapView.clearCursors();
            });
            CheckBox namesHover = new CheckBox("Nome dos tokens só ao passar o mouse (ou com o token selecionado)");
            namesHover.setSelected(AppSettings.getBool("tokens.nomeNoMouse", false));
            namesHover.setOnAction(e -> {
                AppSettings.setBool("tokens.nomeNoMouse", namesHover.isSelected());
                com.vttcaseiro.view.TokenNode.setNamesOnHover(namesHover.isSelected());
                mapView.rebuildTokens();
            });
            settings.getChildren().add(namesHover);
            CheckBox slide = new CheckBox("Tokens deslizam ao andar (em vez de pular de casa)");
            slide.setSelected(AppSettings.getBool("tokens.deslizam", true));
            slide.setOnAction(e -> {
                AppSettings.setBool("tokens.deslizam", slide.isSelected());
                mapView.setSlideTokens(slide.isSelected() && !lightMode());
            });
            settings.getChildren().addAll(shareCursor, showCursors, slide);
            CheckBox light = new CheckBox("Modo leve (PC mais fraco): desliga clima animado, dados 3D, efeitos de magia, "
                    + "luz tremulando, tokens deslizando e minimapa");
            light.setWrapText(true);
            light.setSelected(lightMode());
            light.setOnAction(e -> {
                AppSettings.setBool(LIGHT_MODE, light.isSelected());
                applyLightMode();
            });
            settings.getChildren().add(light);
            settings.getChildren().add(buildChatLookSettings());
            CheckBox winAlerts = new CheckBox("Aviso do Windows com o programa minimizado (sussurro, alguém chamando "
                    + "pelo nome, a sua vez no combate)");
            winAlerts.setWrapText(true);
            winAlerts.setSelected(AppSettings.getBool(DesktopAlert.PREF, true));
            winAlerts.setOnAction(e -> AppSettings.setBool(DesktopAlert.PREF, winAlerts.isSelected()));
            settings.getChildren().add(winAlerts);
            CheckBox turnHere = new CheckBox("Aviso da sua vez com o programa aberto (som curto e faixa no mapa)");
            turnHere.setWrapText(true);
            turnHere.setSelected(AppSettings.getBool(TURN_ALERT_PREF, true));
            turnHere.setOnAction(e -> AppSettings.setBool(TURN_ALERT_PREF, turnHere.isSelected()));
            settings.getChildren().add(turnHere);
            CheckBox scarsBox = new CheckBox("Cicatrizes no mapa: sangue onde alguém caiu, chão queimado ou gelo onde "
                    + "a magia pegou (mestre; limpa em Configurar cena)");
            scarsBox.setWrapText(true);
            scarsBox.setSelected(AppSettings.getBool(SCARS_PREF, true));
            scarsBox.setOnAction(e -> AppSettings.setBool(SCARS_PREF, scarsBox.isSelected()));
            settings.getChildren().add(scarsBox);
            Button keysButton = new Button("Atalhos do teclado...", com.vttcaseiro.view.Icons.icon("tune", 14));
            keysButton.setOnAction(e -> showKeybindings());
            settings.getChildren().addAll(sectionLabel("Teclado"), keysButton);
        // --- Backup da mesa inteira ---
            Button exportButton = new Button("Exportar mesa inteira (backup)...");
            exportButton.setTooltip(new Tooltip("Um .zip com fichas, cenas, monstros, imagens, sons, diário e tabelas."
                    + " Importe na tela de escolher mesa (\"Importar backup...\")."));
            exportButton.setOnAction(e -> network.onExportMesa());
            Label backupHint = new Label("Pra guardar a campanha ou levar pra outro computador.");
            backupHint.getStyleClass().add("label-muted");
            javafx.scene.control.CheckBox flavor = new javafx.scene.control.CheckBox(
                    "Nomes sortidos pros monstros (\"Goblin Feroz\" em vez de \"Goblin 2\")");
            flavor.setSelected(AppSettings.getBool("monstros.nomesSortidos", true));
            flavor.selectedProperty().addListener((o, a, b) -> AppSettings.setBool("monstros.nomesSortidos", b));
            javafx.scene.control.CheckBox rolledHp = new javafx.scene.control.CheckBox(
                    "PV rolado pros monstros (cada um nasce com os dados de vida rolados, em vez da média)");
            rolledHp.setSelected(AppSettings.getBool(MOB_ROLLED_HP, false));
            rolledHp.selectedProperty().addListener((o, a, b) -> AppSettings.setBool(MOB_ROLLED_HP, b));
            settings.getChildren().addAll(sectionLabel("Monstros"), flavor, rolledHp);
            settings.getChildren().addAll(sectionLabel("Backup da mesa"), exportButton, backupHint);
            Button exportModule = new Button("Exportar módulo...", com.vttcaseiro.view.Icons.icon("download", 14));
            exportModule.setOnAction(e -> templatesUi.onExportModule());
            Button importModule = new Button("Importar módulo...", com.vttcaseiro.view.Icons.icon("upload", 14));
            importModule.setOnAction(e -> templatesUi.onImportModule());
            Label moduleHint = new Label("Módulo: só as partes que você escolher (cenas, monstros, fichas de PdM, diário, "
                    + "PdMs/aventuras/tesouro/encontros da Campanha), com as imagens. Entra na mesa aberta sem apagar nada.");
            moduleHint.setWrapText(true);
            moduleHint.getStyleClass().add("label-muted");
            settings.getChildren().addAll(sectionLabel("Módulos (levar conteúdo pra outra mesa)"),
                    new HBox(6, exportModule, importModule), moduleHint);

            ComboBox<String> backupEvery = new ComboBox<>();
            for (int m : BACKUP_MINUTES) backupEvery.getItems().add(m == 0 ? "Desligado" : "A cada " + m + " min");
            int current = network.autoBackupMinutes();
            for (int i = 0; i < BACKUP_MINUTES.length; i++) if (BACKUP_MINUTES[i] == current) backupEvery.getSelectionModel().select(i);
            backupEvery.setTooltip(new Tooltip("Cópia automática da mesa (só quando algo mudou). Ficam as "
                    + com.vttcaseiro.library.AutoBackup.KEEP + " mais novas e a última de cada dia dos últimos "
                    + com.vttcaseiro.library.AutoBackup.KEEP_DAYS + " dias, na pasta backups da mesa."));
            backupEvery.setOnAction(e -> {
                int i = backupEvery.getSelectionModel().getSelectedIndex();
                if (i < 0) return;
                AppSettings.setDouble("autoBackupMinutes", BACKUP_MINUTES[i]);
                network.restartAutoBackupTimer();
            });
            Button backupNow = new Button("Fazer backup agora");
            backupNow.setOnAction(e -> network.runBackup("manual", true));
            Button restoreButton = new Button("Restaurar backup...");
            restoreButton.setTooltip(new Tooltip("Volta a mesa como estava num backup. Cria uma mesa NOVA com a cópia;"
                    + " a atual não é apagada."));
            restoreButton.setOnAction(e -> network.onRestoreBackup());
            backupStatus = new Label(network.lastBackupText());
            backupStatus.getStyleClass().add("live-status");
            backupStatus.getStyleClass().add("label-muted");
            backupStatus.setWrapText(true);
            Label mirrorLabel = new Label();
            mirrorLabel.setWrapText(true);
            mirrorLabel.getStyleClass().add("label-muted");
            Runnable showMirror = () -> {
                String dir = AppSettings.getString("backupMirrorDir", "");
                mirrorLabel.setText(dir.isBlank() ? "Cópia em outra pasta: desligada." : "Cópia também em: " + dir);
            };
            showMirror.run();
            Button mirrorButton = new Button("Copiar também pra outra pasta...");
            mirrorButton.setTooltip(new Tooltip("Cada backup vai também pra uma pasta sua (ex.: a do Google Drive ou um pen drive),"
                    + " com as imagens e sons. Se o computador der problema, a mesa está lá: tela de mesas > Importar backup."));
            mirrorButton.setOnAction(e -> {
                javafx.stage.DirectoryChooser chooser = new javafx.stage.DirectoryChooser();
                chooser.setTitle("Pasta pra cópia dos backups");
                java.io.File f = chooser.showDialog(mesaSettingsWindow);
                if (f == null) return;
                AppSettings.setString("backupMirrorDir", f.getAbsolutePath());
                showMirror.run();
                network.runBackup("manual", true);
            });
            Button mirrorOff = new Button("Parar a cópia");
            mirrorOff.setOnAction(e -> {
                AppSettings.setString("backupMirrorDir", "");
                showMirror.run();
            });
            settings.getChildren().addAll(sectionLabel("Backups automáticos"), backupEvery,
                    new javafx.scene.layout.FlowPane(6, 6, backupNow, restoreButton), backupStatus,
                    new javafx.scene.layout.FlowPane(6, 6, mirrorButton, mirrorOff), mirrorLabel);

            // registros: pra mandar quando algo der errado (o exe nao tem console)
            Button logsButton = new Button("Abrir pasta de registros", com.vttcaseiro.view.Icons.icon("open", 14));
            logsButton.setOnAction(e -> openLogsFolder());
            Button srdCredits = new Button("Créditos e licença do SRD");
            srdCredits.setOnAction(e -> showCredits());
            Label logsHint = new Label("Se algo der errado, o programa anota aqui o que aconteceu. Mande o arquivo "
                    + "erro-... (ou sessao-...) mais novo pra quem cuida do programa. " + ErrorLog.versionText() + ".");
            logsHint.getStyleClass().add("label-muted");
            logsHint.setWrapText(true);
            Button reportButton = new Button("Copiar relatório de erro", com.vttcaseiro.view.Icons.icon("copy", 14));
            reportButton.setTooltip(new Tooltip("Junta a versão, o último erro e o que aconteceu antes num texto pronto "
                    + "pra colar no WhatsApp. Não leva senhas nem chaves."));
            reportButton.setOnAction(e -> copyErrorReport());
            Button netCheck = new Button("Testar minha conexão", com.vttcaseiro.view.Icons.icon("network", 14));
            netCheck.setOnAction(e -> showConnectionCheck(mesaSettingsWindow));
            settings.getChildren().addAll(sectionLabel("Registros de erro"),
                    new javafx.scene.layout.FlowPane(6, 6, reportButton, logsButton, netCheck), logsHint);
            Button personalOut = new Button("Levar pra outro computador...", com.vttcaseiro.view.Icons.icon("download", 14));
            personalOut.setOnAction(e -> onExportPersonal(mesaSettingsWindow));
            Button personalIn = new Button("Trazer de outro computador...", com.vttcaseiro.view.Icons.icon("upload", 14));
            personalIn.setOnAction(e -> onImportPersonal(mesaSettingsWindow));
            Label personalHint = new Label("Tema, atalhos, volume, idioma, cofre de personagens, ícones de condição, "
                    + "figurinhas e GIFs num .zip só. As mesas têm o backup delas.");
            personalHint.getStyleClass().add("label-muted");
            personalHint.setWrapText(true);
            settings.getChildren().addAll(sectionLabel("Minhas configurações"),
                    new javafx.scene.layout.FlowPane(6, 6, personalOut, personalIn), personalHint,
                    sectionLabel("Créditos"), srdCredits);

            compactHints(settings);
            groupIntoCards(settings, "");
            ScrollPane scroll = new ScrollPane(settings);
            scroll.setFitToWidth(true);
            scroll.getStyleClass().add("side-panel");
            TextField findOption = new TextField();
            findOption.setPromptText("Procurar opção (ex.: backup, chat, tema)");
            Label nothing = new Label("Nenhuma opção com essas palavras.");
            nothing.getStyleClass().add("label-muted");
            nothing.setVisible(false);
            nothing.setManaged(false);
            java.util.Map<javafx.scene.Node, String> cardText = new java.util.LinkedHashMap<>();
            findOption.textProperty().addListener((o, a, q) -> {
                if (cardText.isEmpty()) {
                    for (javafx.scene.Node card : settings.getChildren()) cardText.put(card, SettingsSearch.textOf(card));
                }
                boolean any = false;
                for (var en : cardText.entrySet()) {
                    boolean show = SettingsSearch.matches(en.getValue(), q);
                    en.getKey().setVisible(show);
                    en.getKey().setManaged(show);
                    any |= show;
                }
                nothing.setVisible(!any);
                nothing.setManaged(!any);
                scroll.setVvalue(0);
            });
            VBox top = new VBox(6, findOption, nothing);
            top.setPadding(new Insets(10, 12, 4, 12));
            javafx.scene.layout.BorderPane settingsRoot = new javafx.scene.layout.BorderPane(scroll);
            settingsRoot.setTop(top);
            settingsRoot.getStyleClass().add("side-panel");
            mesaSettingsWindow = new Stage();
            mesaSettingsWindow.initOwner(stage);
            mesaSettingsWindow.setTitle("Mesa: " + mesaService.getName());
            Scene sc = new Scene(settingsRoot, 420, 600);
            sc.getStylesheets().add(getClass().getResource("/style.css").toExternalForm());
            mesaSettingsWindow.setScene(sc);
            com.vttcaseiro.view.Icons.applyTo(mesaSettingsWindow);
        }
        if (backupStatus != null) backupStatus.setText(network.lastBackupText());
        mesaSettingsWindow.show();
        mesaSettingsWindow.toFront();
    }

    private Stage compendiumWindow;

    /** Janela do compendio (criada uma vez; os contadores dentro dela continuam atualizando). */
    private void showCompendiumWindow(VBox content) {
        if (compendiumWindow == null) {
            compactHints(content);
            groupIntoCards(content, "");
            ScrollPane scroll = new ScrollPane(content);
            scroll.setFitToWidth(true);
            scroll.getStyleClass().add("side-panel");
            compendiumWindow = new Stage();
            compendiumWindow.initOwner(stage);
            compendiumWindow.setTitle("Compêndio da mesa");
            Scene sc = new Scene(scroll, 460, 640);
            sc.getStylesheets().add(getClass().getResource("/style.css").toExternalForm());
            compendiumWindow.setScene(sc);
            com.vttcaseiro.view.Icons.applyTo(compendiumWindow);
        }
        compendiumWindow.show();
        compendiumWindow.toFront();
    }

    private Tab buildNetworkTab() {
        VBox box = new VBox(8);
        box.setPadding(new Insets(12));

        box.getChildren().add(sectionLabel("Seu nome"));
        TextField nameField = new TextField(networkService.getPlayerName());
        networkNameField = nameField;
        Button renameButton = new Button("Trocar");
        renameButton.setTooltip(new Tooltip("Troca o seu nome na mesa agora, sem sair (a lista e o chat atualizam pra todos)."));
        Runnable renameNow = () -> {
            String n = nameField.getText() == null ? "" : nameField.getText().strip();
            if (n.isEmpty() || n.equals(networkService.getPlayerName())) return;
            networkService.rename(n);
        };
        renameButton.setOnAction(e -> renameNow.run());
        nameField.setOnAction(e -> renameNow.run());
        Runnable renameByState = () -> {
            boolean on = networkService.isConnected();
            renameButton.setVisible(on);
            renameButton.setManaged(on);
        };
        networkService.statusProperty().addListener((o, a, b) -> Platform.runLater(renameByState));
        renameByState.run();
        HBox.setHgrow(nameField, Priority.ALWAYS);
        HBox nameLine = new HBox(6, nameField, renameButton);
        nameLine.setAlignment(Pos.CENTER_LEFT);
        box.getChildren().addAll(nameLine, divider());

        box.getChildren().add(sectionLabel("Hospedar"));
        TextField hostPortField = new TextField("55055");
        PasswordField hostTablePasswordField = new PasswordField();
        hostTablePasswordField.setPromptText("Senha da mesa (opcional)");
        PasswordField hostMasterPasswordField = new PasswordField();
        hostMasterPasswordField.setPromptText("Senha de mestre (opcional)");
        Button hostButton = new Button("Hospedar aqui");
        hostButton.getStyleClass().add("button-primary");
        hostTableButton = hostButton;
        CheckBox hostTls = new CheckBox("Criptografar (TLS)");
        hostTls.setTooltip(new Tooltip("Conexão criptografada (jogo e navegador). Pra jogar pela internet sem Tailscale. "
                + "Todos precisam marcar TLS ao conectar e conferir o código da mesa."));
        hostPortField.setPrefColumnCount(6);
        hostButton.setMinWidth(Region.USE_PREF_SIZE);
        HBox hostRow = new HBox(6, hostPortField, hostButton);
        hostRow.setAlignment(Pos.CENTER_LEFT);
        // Jogar pelo navegador: aparece quando esta hospedando (porta do jogo + 1).
        Label tlsCode = new Label();
        tlsCode.setWrapText(true);
        tlsCode.setStyle("-fx-text-fill: #8FE0AE; -fx-font-weight: bold;");
        Label webTitle = sectionLabel("Jogadores pelo navegador");
        Label webLinks = new Label();
        webLinks.setWrapText(true);
        webLinks.setStyle("-fx-text-fill: -c-accent-text; -fx-font-weight: bold;");
        Label webHint = new Label("Quem não tem o programa abre este endereço no navegador (PC ou celular, na mesma "
                + "rede, ou pela Tailscale/ZeroTier). Usa a mesma senha da mesa.");
        webHint.getStyleClass().add("label-muted");
        webHint.setWrapText(true);
        Button copyWeb = new Button("Copiar link");
        VBox webBox = new VBox(4, webTitle, webLinks, copyWeb, webHint);
        Runnable refreshWeb = () -> {
            String fp = networkService.getHostFingerprint();
            tlsCode.setVisible(fp != null);
            tlsCode.setManaged(fp != null);
            if (fp != null) {
                tlsCode.setText("Código da mesa (TLS): " + com.vttcaseiro.net.TlsSupport.shortCode(fp)
                        + "\nPasse esse código pros jogadores conferirem na primeira conexão. No navegador, o aviso"
                        + " de \"certificado não confiável\" é esperado (certificado próprio): avançar.");
            }
            int webPort = networkService.getWebPort();
            webBox.setVisible(webPort > 0);
            webBox.setManaged(webPort > 0);
            if (webPort > 0) {
                List<String> links = new java.util.ArrayList<>();
                String scheme = networkService.isTls() ? "https://" : "http://";
                for (String ip : network.localIpv4Addresses()) links.add(scheme + ip + ":" + webPort);
                if (links.isEmpty()) links.add(scheme + "localhost:" + webPort);
                webLinks.setText(String.join("\n", links));
            }
        };
        copyWeb.setOnAction(e -> {
            String first = webLinks.getText().split("\n")[0];
            javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
            cc.putString(first);
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(cc);
            logEntries.add(LogEntry.system("Link copiado: " + first));
        });
        networkService.statusProperty().addListener((o, a, b) -> Platform.runLater(refreshWeb));
        refreshWeb.run();
        // --- Ponte: jogar pela internet sem abrir porta ---
        TextField relayField = new TextField(RelaySettings.forHosting().map(Object::toString).orElse(""));
        relayField.setPromptText("endereço da ponte, ex.: meuservidor.com");
        PasswordField relayKeyField = new PasswordField();
        relayKeyField.setText(RelaySettings.key());
        relayKeyField.setPromptText("Chave da ponte (só pro servidor 24h; pra jogar não precisa)");
        relayKeyField.setTooltip(new Tooltip("Quem cuida da ponte passa essa chave só pra quem vai mestrar. Os jogadores não "
                + "precisam dela. Fica guardada só neste computador."));
        CheckBox relayAuto = new CheckBox("Pôr a mesa no servidor online sozinho ao abrir");
        relayAuto.setSelected(RelaySettings.automatic());
        HBox.setHgrow(relayField, Priority.ALWAYS);
        Button relayButton = new Button("Abrir mesa na ponte", com.vttcaseiro.view.Icons.icon("network", 14));
        relayButton.setMinWidth(Region.USE_PREF_SIZE);
        relayButton.setTooltip(new Tooltip("Hospede a mesa primeiro. A ponte é um programa do Customizr rodando num "
                + "servidor com porta aberta (ver README: \"Ponte\"); assim ninguém precisa abrir porta no roteador."));
        Label relayInfo = new Label();
        relayInfo.setWrapText(true);
        relayInfo.setStyle("-fx-text-fill: #8FE0AE;");
        relayInfo.setVisible(false);
        relayInfo.setManaged(false);
        Button copyInvite = new Button("Copiar convite", com.vttcaseiro.view.Icons.icon("network", 14));
        copyInvite.setTooltip(new Tooltip("Cole pros jogadores: é tudo que eles precisam (fora a senha da mesa, se tiver)."));
        copyInvite.setOnAction(e -> {
            if (network.relayInvite == null) return;
            javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
            cc.putString(network.relayInvite);
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(cc);
            logEntries.add(LogEntry.system("Convite copiado: " + network.relayInvite));
        });
        initiative.showNode(copyInvite, false);
        cloudInfo = relayInfo;
        cloudCopyInvite = copyInvite;
        Runnable saveRelay = () -> RelaySettings.save(relayField.getText(), relayKeyField.getText(), relayAuto.isSelected());
        relayAuto.setOnAction(e -> saveRelay.run());
        relayButton.setOnAction(e -> {
            saveRelay.run();
            network.onOpenRelay(relayField.getText(), relayKeyField.getText(), false, relayInfo, copyInvite);
        });
        networkService.statusProperty().addListener((o, a, b) -> Platform.runLater(() -> {
            if (networkService.getHostPort() > 0 || cloudOwn && networkService.isConnected()) return;
            network.relayInvite = null; // a mesa fechou: o convite nao vale agora
            initiative.showNode(relayInfo, false);
            initiative.showNode(copyInvite, false);
        }));
        HBox relayRow = new HBox(6, relayField, relayButton);
        relayRow.setAlignment(Pos.CENTER_LEFT);
        Label relayHint = new Label("Ponte (opcional): pra jogar pela internet sem abrir porta no roteador nem Tailscale.");
        relayHint.getStyleClass().add("label-muted");
        relayHint.setWrapText(true);
        CheckBox routerBox = new CheckBox("Abrir a porta no roteador (jogar pela internet)");
        routerBox.setSelected(AppSettings.getBool("rede.roteador", false));
        routerBox.setTooltip(new Tooltip("Pede ao seu roteador (por UPnP) pra deixar os jogadores entrarem pela internet, sem "
                + "Radmin nem outra VPN. Enquanto a mesa estiver aberta, qualquer pessoa na internet pode tentar entrar: "
                + "use uma senha. A porta fecha junto com a mesa."));
        Label routerInfo = new Label();
        routerInfo.setWrapText(true);
        routerInfo.setStyle("-fx-text-fill: #8FE0AE;");
        initiative.showNode(routerInfo, false);
        routerBox.setOnAction(e -> {
            AppSettings.setBool("rede.roteador", routerBox.isSelected());
            if (!routerBox.isSelected()) {
                routerPort.closeLater();
                initiative.showNode(routerInfo, false);
            } else if (networkService.getHostPort() > 0) {
                openRouterPort(routerInfo);
            }
        });
        Label firewallHint = new Label("Ninguém consegue entrar nem na mesma rede? Confira no Windows: Segurança do Windows > "
                + "Firewall > Permitir um aplicativo > Customizr.");
        firewallHint.getStyleClass().add("label-muted");
        firewallHint.setWrapText(true);
        VBox hostMore = new VBox(8, hostTls, hostTablePasswordField, hostMasterPasswordField, relayHint, relayRow,
                relayKeyField, relayAuto);
        hostMore.setVisible(false);
        hostMore.setManaged(false);
        Label hostMoreToggle = new Label("▸  Senhas, criptografia e ponte");
        hostMoreToggle.getStyleClass().add("hint-toggle");
        hostMoreToggle.setCursor(javafx.scene.Cursor.HAND);
        hostMoreToggle.setOnMouseClicked(e -> {
            boolean show = !hostMore.isVisible();
            hostMore.setVisible(show);
            hostMore.setManaged(show);
            hostMoreToggle.setText((show ? "▾" : "▸") + "  Senhas, criptografia e ponte");
        });
        javafx.scene.Node playit = network.buildPlayitSection();
        Button cloudButton = new Button("Pôr esta mesa no servidor online", com.vttcaseiro.view.Icons.icon("network", 14));
        cloudButton.setTooltip(new Tooltip("A mesa roda no servidor online do programa e você entra nela como mestre. Os "
                + "jogadores entram só com o código (convite logo abaixo). Não precisa de chave nem de abrir porta."));
        cloudButton.setOnAction(e -> {
            if (networkService.isConnected() || networkService.getHostPort() > 0) {
                showError("A mesa já está aberta pros jogadores. Pra pôr no servidor online, desconecte antes.");
                return;
            }
            java.util.Optional<com.vttcaseiro.relay.RelayInvite.Address> where = RelaySettings.forCloud();
            if (where.isEmpty()) {
                showError("Este programa não tem servidor online configurado.");
                return;
            }
            network.openOwnInCloud(where.get(), relayInfo, copyInvite);
        });
        box.getChildren().addAll(cloudButton, hostRow, routerBox, routerInfo, firewallHint, hostMoreToggle, hostMore, relayInfo, copyInvite, playit, tlsCode, webBox, divider());
        // mesma pessoa no navegador: sem isto ele cria outra identidade e as fichas daqui nao aparecem la
        Button meOnWeb = new Button("Abrir no navegador como eu", com.vttcaseiro.view.Icons.icon("network", 14));
        meOnWeb.setTooltip(new Tooltip("Abre esta mesa no navegador com a mesma identidade deste programa: as suas fichas e tokens "
                + "aparecem lá."));
        meOnWeb.setOnAction(e -> {
            String link = network.personalWebLink();
            if (link != null) getHostServices().showDocument(link);
        });
        Button meLink = new Button("Copiar meu link (celular)");
        meLink.setTooltip(new Tooltip("O mesmo link, pra abrir no seu celular. Ele entra como VOCÊ: não passe pra ninguém."));
        meLink.setOnAction(e -> {
            String link = network.personalWebLink();
            if (link == null) return;
            javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
            cc.putString(link);
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(cc);
            logEntries.add(LogEntry.system("Seu link foi copiado. Ele entra como você: não passe pra ninguém."));
        });
        Label meHint = new Label("Entrar no site por aqui faz ele reconhecer você: as mesmas fichas e tokens. Só precisa uma vez "
                + "em cada navegador.");
        meHint.getStyleClass().add("label-muted");
        meHint.setWrapText(true);
        VBox meBox = new VBox(4, sectionLabel("Eu no navegador"), new javafx.scene.layout.FlowPane(6, 4, meOnWeb, meLink), meHint);
        Runnable refreshMe = () -> {
            boolean show = networkService.isConnected() && networkService.webAddress(List.of()) != null;
            meBox.setVisible(show);
            meBox.setManaged(show);
        };
        refreshMe.run();
        networkService.statusProperty().addListener((o, a, b) -> Platform.runLater(refreshMe));
        box.getChildren().add(meBox);

        box.getChildren().add(sectionLabel("Conectar"));
        Button joinButton = new Button("Entrar numa mesa online...", com.vttcaseiro.view.Icons.icon("network", 14));
        joinButton.setTooltip(new Tooltip("Código (ou endereço) e senha que o mestre passou."));
        joinButton.setOnAction(e -> MesaSelectorView.askJoin(stage).ifPresent(req -> {
            nameField.setText(req.playerName());
            networkService.connectThroughRelay(req.relayCode());
            networkService.setJoinAsSpectator(req.spectator());
            network.onConnect(req.playerName(), req.host(), req.port(), req.tablePassword(), req.asGm(), req.masterPassword(), req.tls());
        }));
        Button checkButton = new Button("Testar minha conexão", com.vttcaseiro.view.Icons.icon("tune", 14));
        checkButton.setTooltip(new Tooltip("Confere a internet, o servidor online e a mesa, e diz o que está errado."));
        checkButton.setOnAction(e -> showConnectionCheck(stage));
        box.getChildren().addAll(joinButton, checkButton);
        joinTableButton = joinButton;

        hostButton.setOnAction(e -> {
            if (routerBox.isSelected() && hostTablePasswordField.getText().isBlank() && !networkService.isConnected()) {
                Alert ask = new Alert(Alert.AlertType.CONFIRMATION, "A mesa vai ficar aberta pra internet sem senha: qualquer "
                        + "pessoa que achar o endereço entra. Abrir assim mesmo?\n\nA senha fica em \"Senhas, criptografia e ponte\".");
                ask.initOwner(stage);
                ask.setHeaderText(null);
                if (ask.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return;
            }
            network.onHost(nameField.getText(), hostPortField.getText(),
                    hostTablePasswordField.getText(), hostMasterPasswordField.getText(), hostTls.isSelected());
            if (routerBox.isSelected() && networkService.getHostPort() > 0) openRouterPort(routerInfo);
            if (networkService.getHostPort() > 0 && networkService.getRelayCode() == null) {
                saveRelay.run();
                if (relayAuto.isSelected() && RelaySettings.forHosting().isPresent()) {
                    network.onOpenRelay(RelaySettings.forHosting().get().toString(), relayKeyField.getText(), true, relayInfo, copyInvite);
                }
            }
        });

        box.getChildren().add(divider());
        box.getChildren().add(sectionLabel("Conectados agora"));
        ListView<com.vttcaseiro.net.NetMessage.PlayerInfo> onlineListView = new ListView<>();
        onlineListView.setPrefHeight(120);
        onlineListView.setPlaceholder(emptyHint("Ninguém conectado."));
        onlineListView.setCellFactory(lv -> new ListCell<>() {
            @Override protected void updateItem(com.vttcaseiro.net.NetMessage.PlayerInfo p, boolean empty) {
                super.updateItem(p, empty);
                setText(empty || p == null ? null : p.name + (p.coGm ? " (co-mestre)" : p.gm ? " (mestre)"
                        : p.spectator ? " (espectador)" : ""));
            }
        });
        Button kickButton = new Button("Tirar da mesa");
        kickButton.setTooltip(new Tooltip("Desconecta o jogador escolhido. O programa dele não volta sozinho; se você usa "
                + "senha e não quer que ele volte, troque a senha."));
        kickButton.setOnAction(e -> onKick(onlineListView.getSelectionModel().getSelectedItem()));
        Button recognizeButton = new Button("Reconhecer jogador...");
        recognizeButton.setTooltip(new Tooltip("Alguém trocou de computador e entrou como uma pessoa nova? Devolve a ele as "
                + "fichas e os tokens que eram dele. Ninguém precisa disso pra entrar."));
        recognizeButton.setOnAction(e -> onRecognizePlayer());
        javafx.scene.control.MenuButton roleButton = new javafx.scene.control.MenuButton("Papel");
        roleButton.setTooltip(new Tooltip("Muda o papel de quem está escolhido, na hora e pras próximas vezes que entrar: "
                + "co-mestre (faz tudo que o mestre faz, menos mudar o papel dos outros), jogador ou espectador (só assiste)."));
        for (String[] r : new String[][]{{"mestre", "Co-mestre"}, {"jogador", "Jogador"}, {"espectador", "Espectador"}}) {
            javafx.scene.control.MenuItem it = new javafx.scene.control.MenuItem(r[1]);
            it.setOnAction(e -> onSetRole(onlineListView.getSelectionModel().getSelectedItem(), r[0], r[1]));
            roleButton.getItems().add(it);
        }
        Runnable kickState = () -> {
            var p = onlineListView.getSelectionModel().getSelectedItem();
            boolean master = p != null && p.gm && !p.coGm;
            kickButton.setDisable(p == null || master);
            boolean mine = p != null && java.util.Objects.equals(p.playerId, networkService.getPlayerId());
            roleButton.setDisable(p == null || master || mine || networkService.isCoGm());
        };
        onlineListView.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> kickState.run());
        HBox playerRow = new HBox(6, kickButton, roleButton, recognizeButton);
        refreshOnlinePlayers = () -> {
            var chosen = onlineListView.getSelectionModel().getSelectedItem();
            onlineListView.getItems().setAll(networkService.isConnected() ? networkService.getPlayers() : List.of());
            if (chosen != null) {
                onlineListView.getItems().stream().filter(p -> java.util.Objects.equals(p.playerId, chosen.playerId))
                        .findFirst().ifPresent(p -> onlineListView.getSelectionModel().select(p));
            }
            initiative.showNode(playerRow, networkService.isConnected() && networkService.isGm());
            kickState.run();
        };
        networkService.statusProperty().addListener((o, a, b) -> Platform.runLater(() -> refreshOnlinePlayers.run()));
        refreshOnlinePlayers.run();
        box.getChildren().addAll(onlineListView, playerRow);

        return new Tab("Rede", wrapInScroll(box));
    }

    /** Tela da Party da mesa (uma so por mesa, ver PartyService) --
     * membros (resolvidos pro nome so se a ficha estiver aberta nesta
     * sessao, mesma limitacao que o drag-and-drop de token pra ficha ja
     * tem) e o inventario compartilhado, com "adicionar/remover membro"
     * e "transferir item pra ficha aberta" ligados ao que ja existia
     * pronto em Party/Inventory, so sem tela ainda. */
    /** Resumo de um membro do grupo, do jeito do sistema da ficha. */
    static String partySummary(CharacterSheet s) {
        com.vttcaseiro.character.GameSystem gs = com.vttcaseiro.character.GameSystem.of(s);
        String hp = "PV " + (s.getHpCurrent() == null ? "?" : s.getHpCurrent()) + "/" + (s.getHpMax() == null ? "?" : s.getHpMax());
        StringBuilder b = new StringBuilder(s.getName()).append("  •  ").append(hp);
        if (gs.isCustom()) {
            b.append("  •  Defesa ").append(s.getArmorClass() == null ? "?" : s.getArmorClass());
            for (String r : gs.resources()) {
                s.findResource(r).ifPresent(x -> b.append("  •  ").append(r).append(' ').append(x.getCurrent()).append('/').append(x.getMax()));
            }
            b.append("  (").append(gs.name()).append(')');
        } else {
            b.append("  •  CA ").append(s.totalArmorClass()).append("  •  Percepção passiva ").append(s.passivePerception());
        }
        return b.toString();
    }

    private Tab buildPartyTab() {
        VBox box = new VBox(8);
        box.setPadding(new Insets(12));

        box.getChildren().add(sectionLabel("Nome do grupo"));
        TextField partyNameField = new TextField(partyService.getParty().getName());
        partyNameField.setOnAction(e -> partyUi.onRenameParty(partyNameField.getText()));
        Button renamePartyButton = new Button("Salvar o nome", com.vttcaseiro.view.Icons.icon("save", 14));
        renamePartyButton.setOnAction(e -> partyUi.onRenameParty(partyNameField.getText()));
        HBox.setHgrow(partyNameField, Priority.ALWAYS);
        HBox nameRow = new HBox(6, partyNameField, iconize(renamePartyButton));
        nameRow.setAlignment(Pos.CENTER_LEFT);
        box.getChildren().add(nameRow);

        partyMemberListView = new ListView<>();
        partyMemberListView.setPlaceholder(emptyHint("Ninguém no grupo ainda.\nO mestre escolhe com o + aqui."));
        partyMemberListView.setPrefHeight(120);
        partyMemberListView.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(String characterId, boolean empty) {
                super.updateItem(characterId, empty);
                if (empty || characterId == null) {
                    setText(null);
                    return;
                }
                Optional<CharacterSheet> open = characterService.findOpen(characterId);
                if (open.isEmpty()) open = characterService.findById(characterId);
                setText(open.map(Main::partySummary)
                        .orElse("(ficha que ainda não chegou ou que você não pode ver)"));
            }
        });
        partyUi.refreshPartyMemberList();
        Button addMemberButton = new Button("Escolher quem está no grupo...", com.vttcaseiro.view.Icons.icon("add", 14));
        Button removeMemberButton = new Button("Tirar do grupo o escolhido", com.vttcaseiro.view.Icons.icon("trash", 14));
        removeMemberButton.setOnAction(e -> partyUi.onRemovePartyMember());
        addMemberButton.setOnAction(e -> partyUi.onChoosePartyMembers());
        refreshPartyName = () -> {
            if (!partyNameField.isFocused()) partyNameField.setText(partyService.getParty().getName());
        };
        box.getChildren().addAll(sectionHeader("Membros", iconize(addMemberButton), iconize(removeMemberButton)),
                partyMemberListView);

        partyInventoryListView = new ListView<>();
        partyInventoryListView.setPlaceholder(emptyHint("Nada no baú do grupo."));
        partyInventoryListView.setPrefHeight(140);
        partyInventoryListView.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(InventoryItem item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.getName() + " x" + item.getQuantity());
            }
        });
        partyUi.refreshPartyInventoryList();
        Button addItemButton = new Button("Adicionar item...", com.vttcaseiro.view.Icons.icon("add", 14));
        addItemButton.setOnAction(e -> partyUi.onAddPartyItem());
        Button transferItemButton = new Button("Passar 1 do escolhido pra ficha aberta", com.vttcaseiro.view.Icons.icon("send", 14));
        transferItemButton.setOnAction(e -> partyUi.onTransferPartyItemToLastOpenedCharacter());
        Button splitCoinsButton = new Button("Dividir o tesouro...", com.vttcaseiro.view.Icons.icon("party", 14));
        splitCoinsButton.setTooltip(new Tooltip("Moedas do baú divididas entre quem você marcar (a sobra fica no baú ou vai pra "
                + "alguém) e cada item do baú pra quem você escolher, tudo de uma vez."));
        splitCoinsButton.setOnAction(e -> partyUi.onSplitPartyCoins());
        partyUi.partyCoinsLabel = new Label();
        partyUi.partyCoinsLabel.getStyleClass().add("label-muted");
        partyUi.partyCoinsLabel.setWrapText(true);
        box.getChildren().addAll(sectionHeader("Baú do grupo", iconize(addItemButton), iconize(transferItemButton),
                iconize(splitCoinsButton)), partyInventoryListView, partyUi.partyCoinsLabel);
        Button xpButton = new Button("Dar XP...", com.vttcaseiro.view.Icons.icon("spark", 14));
        xpButton.setOnAction(e -> partyUi.onGiveXp());
        Button milestoneButton = new Button("Subir por marco", com.vttcaseiro.view.Icons.icon("next", 14));
        milestoneButton.setTooltip(new Tooltip("Avisa a todos que o grupo sobe de nível (pra quem joga sem XP)."));
        milestoneButton.setOnAction(e -> partyUi.onMilestone());
        Label xpHint = new Label("XP: pra cada membro ou dividido, com aviso de quem já pode subir de nível. "
                + "Marco: avisa que o grupo sobe de nível.");
        xpHint.getStyleClass().add("label-muted");
        xpHint.setWrapText(true);
        HBox xpRow = new HBox(8, xpButton, milestoneButton);
        partyUi.partyXpControls = List.of(xpRow, splitCoinsButton);
        partyUi.refreshPartyInventoryList();

        VBox alliesBox = new VBox(4);
        Label alliesHint = new Label("O mestre marca no menu do token (botão direito): \"Aliado do grupo\".");
        alliesHint.getStyleClass().add("label-muted");
        alliesHint.setWrapText(true);
        Runnable refreshAllies = () -> {
            alliesBox.getChildren().clear();
            boolean gm = !networkService.isConnected() || networkService.isGm();
            for (TokenModel t : sceneService.getScene().getTokens()) {
                if (!t.isAlly() || !gm && t.isHiddenFromPlayers()) continue;
                alliesBox.getChildren().add(allyRow(t, gm));
            }
            if (alliesBox.getChildren().isEmpty()) alliesBox.getChildren().add(alliesHint);
        };
        javafx.animation.PauseTransition alliesLater = new javafx.animation.PauseTransition(javafx.util.Duration.millis(250));
        alliesLater.setOnFinished(e -> refreshAllies.run());
        Runnable alliesSoon = () -> Platform.runLater(alliesLater::playFromStart);
        sceneService.addListener(new SceneService.SceneChangeListener() {
            @Override public void onTokenAdded(TokenModel t) { alliesSoon.run(); }
            @Override public void onTokenRemoved(TokenModel t) { alliesSoon.run(); }
            @Override public void onTokenUpdated(TokenModel t) { alliesSoon.run(); }
            @Override public void onSceneReplaced(SceneModel s) { alliesSoon.run(); }
        });
        networkService.statusProperty().addListener((o, a, b) -> alliesSoon.run());
        refreshAllies.run();
        box.getChildren().addAll(sectionLabel("Aliados (PdMs com o grupo)"), alliesBox);

        Label hint = new Label("Membros: o mestre escolhe com + quais fichas da mesa (as dele e as dos jogadores) estão no "
                + "grupo, e todos veem. Baú: o loot de todo mundo; a seta passa 1 unidade do item escolhido pra última "
                + "ficha aberta.");
        hint.getStyleClass().add("label-muted");
        hint.setWrapText(true);
        box.getChildren().add(hint);
        Label xpTitle = sectionLabel("Experiência (mestre)");
        box.getChildren().addAll(xpTitle, xpRow, xpHint);
        Runnable xpByRole = () -> {
            boolean gm = networkService.isGm();
            for (javafx.scene.Node n : List.of(xpRow, xpHint, splitCoinsButton)) initiative.showNode(n, gm);
            // quem esta no grupo (e o nome dele) e o mestre que decide; o bau e de todos
            for (Button b : List.of(addMemberButton, removeMemberButton, renamePartyButton)) {
                b.setDisable(!gm);
                b.setTooltip(new Tooltip(gm ? b.getText() : b.getText() + " (só o mestre)"));
            }
            partyNameField.setEditable(gm);
            // (a referencia, e nao "o de cima": os cartoes do painel mudam as coisas de lugar)
            initiative.showNode(xpTitle, gm);
        };
        networkService.statusProperty().addListener((o, a, b) -> Platform.runLater(xpByRole));
        xpByRole.run();

        return new Tab("Party", wrapInScroll(box));
    }

    /** Rastreador de iniciativa (ordem de combate). A ordem e sempre
     * recalculada a partir dos tokens da cena atual -- maior iniciativa
     * primeiro, quem ainda nao rolou vai pro fim da fila (ver
     * TokenModel.initiative). So existe localmente nesta janela por
     * enquanto: nao viaja pela rede, cada jogador tem a sua propria (ver
     * HANDOFF.md). */
    private Tab buildInitiativeTab() {
        VBox box = new VBox(8);
        box.setPadding(new Insets(12));

        roundLabel = new Label("Sem combate");
        roundLabel.getStyleClass().add("live-status");
        roundLabel.getStyleClass().add("combat-status");
        Button pullButton = iconButton("download", "Puxar das fichas: usa a iniciativa que cada jogador rolou na própria "
                + "ficha (+ o modificador do rastreador)", () -> {
            int n = table.pullInitiativesFromSheets();
            if (n > 0) initiative.refreshInitiativeList();
        });
        Button editButton = iconButton("edit", "Editar a linha escolhida: iniciativa, modificador e cor (ou duplo clique)",
                initiative::onEditInitiative);
        Region statusGrow = new Region();
        HBox.setHgrow(statusGrow, Priority.ALWAYS);
        initiative.turnClockPanel = new Label();
        initiative.turnClockPanel.getStyleClass().add("turn-clock");
        initiative.showNode(initiative.turnClockPanel, false);
        Button timerButton = iconButton("timer", "Relógio do turno: quanto tempo cada um tem pra jogar (só avisa, não pula a vez)",
                () -> { });
        timerButton.setOnAction(e -> initiative.turnTimerMenu().show(timerButton, javafx.geometry.Side.BOTTOM, 0, 0));
        initiative.turnTimerButton = timerButton;
        HBox status = new HBox(4, roundLabel, initiative.turnClockPanel, statusGrow, timerButton, pullButton, editButton);
        status.setAlignment(Pos.CENTER_LEFT);
        box.getChildren().add(status);
        initiativeListView = new ListView<>();
        initiativeListView.setPlaceholder(emptyHint("Ninguém na iniciativa ainda.\nColoque tokens no mapa e role."));
        initiativeListView.setPrefHeight(150);
        initiativeListView.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(TokenModel token, boolean empty) {
                super.updateItem(token, empty);
                getStyleClass().remove("initiative-current");
                setStyle("");
                setContextMenu(null);
                if (empty || token == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                setText(null);
                setGraphic(initiative.initiativeRow(token));
                String color = initiative.trackerColorHex(token.getTrackerColor());
                setStyle("-fx-border-color: transparent transparent transparent " + color + "; -fx-border-width: 0 0 0 4;"
                        + (token.getTrackerColor() == null ? "" : " -fx-background-color: " + color + "33;"));
                setContextMenu(initiative.initiativeMenu(token));
                boolean current = table.currentTurnToken().map(t -> t == token).orElse(false);
                if (current) getStyleClass().add("initiative-current");
            }
        });
        initiativeListView.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) {
                initiative.onEditInitiative();
            }
        });
        box.getChildren().add(initiativeListView);

        // sem combate: rolar e comecar / comecar com as atuais; em combate: proximo turno / encerrar
        Button rollAllButton = new Button("Rolar e começar", com.vttcaseiro.view.Icons.icon("dice", 14));
        rollAllButton.setTooltip(new Tooltip("Rola a iniciativa de todos os tokens do mapa e começa o combate"));
        initiative.startCombatButton = rollAllButton;
        rollAllButton.setOnAction(e -> table.rollInitiativeForAllAndStart());
        Button startButton = new Button("Começar já");
        startButton.setTooltip(new Tooltip("Começa com as iniciativas que já estão na lista (sem rolar de novo)"));
        startButton.setOnAction(e -> table.startEncounter());
        Button nextTurnButton = new Button("Próximo turno", com.vttcaseiro.view.Icons.icon("next", 14));
        initiative.nextTurnPanelButton = nextTurnButton;
        nextTurnButton.setOnAction(e -> table.nextTurn());
        Button endButton = new Button("Encerrar");
        endButton.setTooltip(new Tooltip("Encerrar combate"));
        endButton.setOnAction(e -> table.endEncounter());
        Button prevTurnButton = new Button("Voltar a vez", com.vttcaseiro.view.Icons.icon("back", 14));
        prevTurnButton.setTooltip(new Tooltip("Passou sem querer? Volta pra vez anterior (efeitos que já acabaram não voltam)."));
        prevTurnButton.setOnAction(e -> table.previousTurn());
        initiative.combatIdleButtons = List.of(rollAllButton, startButton);
        initiative.combatActiveButtons = List.of(nextTurnButton, endButton, prevTurnButton);
        box.getChildren().add(buttonGrid(rollAllButton, startButton, nextTurnButton, endButton, prevTurnButton));
        initiative.combatToolButtons = List.of(pullButton, editButton, initiative.turnTimerButton);
        CheckBox followTurnBox = new CheckBox("Levar a tela até quem está na vez");
        followTurnBox.setSelected(com.vttcaseiro.app.AppSettings.getBool("seguirVez", false));
        followTurnBox.setTooltip(new Tooltip("No começo de cada turno a tela vai até o token da vez (só nesta tela). "
                + "O token da vez sempre ganha um anel dourado."));
        followTurnBox.setOnAction(e -> com.vttcaseiro.app.AppSettings.setBool("seguirVez", followTurnBox.isSelected()));
        box.getChildren().add(followTurnBox);

        box.getChildren().add(sectionLabel("Mestre: grupo inteiro"));
        Button groupSaveButton = new Button("Salvaguarda...");
        groupSaveButton.setTooltip(new Tooltip("Todos rolam contra uma CD; da pra aplicar o dano (cheio em quem"
                + " falha, metade em quem passa) -- ex.: Fireball."));
        groupSaveButton.setOnAction(e -> journalUi.onGroupSave());
        groupSaveButton.setGraphic(com.vttcaseiro.view.Icons.icon("spark", 14));
        Button shortRestButton = new Button("Descanso curto");
        shortRestButton.setTooltip(new Tooltip("Quem você escolher gasta dados de vida até ficar quase cheio e recupera "
                + "o que volta no descanso curto."));
        shortRestButton.setOnAction(e -> partyUi.chooseRestSheets(false).ifPresent(table::groupShortRest));
        Button longRestButton = new Button("Descanso longo");
        longRestButton.setTooltip(new Tooltip("Quem você escolher recupera PV, dados de vida, espaços de magia e recursos; "
                + "o chat mostra o que cada um recuperou."));
        longRestButton.setOnAction(e -> partyUi.chooseRestSheets(true).ifPresent(table::groupLongRest));
        Button calcButton = new Button("Dificuldade...", com.vttcaseiro.view.Icons.icon("perigo", 14));
        calcButton.setTooltip(new Tooltip("Calculadora de encontro: dificuldade (2024) dos monstros do mapa (ou dos "
                + "selecionados) pro nível do grupo."));
        calcButton.setOnAction(e -> gmTools.onEncounterCalculator());
        groupSaveButton.setTooltip(new Tooltip("Salvaguarda em grupo: " + groupSaveButton.getTooltip().getText()));
        Button gmScreenButton = new Button("Escudo do mestre", com.vttcaseiro.view.Icons.icon("party", 14));
        gmScreenButton.setTooltip(new Tooltip("O grupo todo de uma vez: PV, CA, Percepção/Intuição/Investigação passivas, "
                + "CD de magia, idiomas e condições"));
        gmScreenButton.setOnAction(e -> showGmScreen());
        Button remindersButton = new Button("Lembretes...", com.vttcaseiro.view.Icons.icon("timer", 14));
        remindersButton.setTooltip(new Tooltip("Lembretes só seus: \"na rodada 3 chegam reforços\" ou \"daqui a 40 min, pausa\"."));
        remindersButton.setOnAction(e -> reminders.show());
        box.getChildren().add(buttonGrid(groupSaveButton, shortRestButton, longRestButton, calcButton, gmScreenButton, remindersButton));
        initiative.gmCombatCard = groupSaveButton;
        CheckBox groupBox = new CheckBox("Agrupar monstros iguais");
        groupBox.setTooltip(new Tooltip("Monstros da mesma ficha (4 Goblins) rolam uma iniciativa só, aparecem numa linha "
                + "e jogam no mesmo turno. Vale na próxima \"Rolar e começar\"."));
        groupBox.setSelected(sceneService.getScene().getEncounter().isGroupMonsters());
        groupBox.setOnAction(e -> {
            table.setGroupMonsters(groupBox.isSelected());
            initiative.refreshInitiativeList();
        });
        initiative.groupMonstersBox = groupBox;
        box.getChildren().add(groupBox);
        CheckBox approve = new CheckBox("Aprovar pedidos dos jogadores");
        approve.setTooltip(new Tooltip("Pedidos de dano, cura e efeitos. Desligado: o pedido de um jogador (ex.: dano no goblin que ele acertou) e aplicado"
                + " direto. Ligado: aparece uma pergunta pra você aprovar ou recusar."));
        approve.setSelected(approveRequests);
        approve.setOnAction(e -> approveRequests = approve.isSelected());
        box.getChildren().add(approve);

        initiative.refreshInitiativeList();

        Label hint = new Label("Ícones ao lado da rodada: puxar a iniciativa das fichas e editar a linha escolhida. "
                + "Bolinha da linha: clique troca a cor (cinza, verde, amarelo, vermelho). Botão direito: "
                + "modificador, puxar da ficha, rolar. A ordem segue a iniciativa dos tokens (editar reordena na hora). Rodada e turno "
                + "sincronizam pra todos; só o mestre avança. Efeitos com duração (botão direito no token > "
                + "\"Efeito com duração...\") somem sozinhos quando a rodada vira.");
        hint.getStyleClass().add("label-muted");
        hint.setWrapText(true);
        box.getChildren().add(hint);

        return new Tab("Combate", wrapInScroll(box));
    }

    private VBox buildChatPanel() {
        VBox box = new VBox(6);
        box.setPadding(new Insets(10));
        box.getStyleClass().add("chat-panel");

        Label label = sectionLabel("Chat");

        chatFiltered = new javafx.collections.transformation.FilteredList<>(logEntries, e -> true);
        ListView<LogEntry> chatList = new ListView<>(chatFiltered);
        chatListView = chatList;
        com.vttcaseiro.view.ChatListCell.setLinks(new com.vttcaseiro.view.ChatLinks(this::chatLinkNames, this::openChatLink));
        com.vttcaseiro.view.ChatListCell.setTextLook(chatFontSize(), AppSettings.getString(CHAT_COLOR, ""));
        com.vttcaseiro.view.ChatListCell.setSpeechHighlight(AppSettings.getBool("chat.falas", true));
        networkService.setMyNameColor(AppSettings.getString("chat.corNome", ""));
        com.vttcaseiro.view.ChatListCell.setNameColors(networkService::nameColorFor);
        chatList.setCellFactory(lv -> new ChatListCell(new ChatListCell.ChatActions() {
            @Override
            public javafx.scene.image.Image chatImage(String assetId) {
                return chatImageOf(assetId);
            }

            @Override
            public javafx.scene.image.Image portraitFor(String author) {
                return portraitOf(author);
            }

            @Override
            public java.util.Map<String, java.util.Set<String>> reactionsOf(LogEntry entry) {
                var r = entry.chatId() == null ? null : chatReactions.get(entry.chatId());
                return r == null ? java.util.Map.of() : r;
            }

            @Override
            public boolean canReact(LogEntry entry) {
                return entry.chatId() != null && networkService.isConnected();
            }

            @Override
            public List<javafx.scene.control.MenuItem> messageMenu(LogEntry entry) {
                return chatMessageMenu(entry);
            }

            @Override
            public boolean unreadStartsAt(LogEntry entry) {
                return entry != null && entry == unreadFirst;
            }

            @Override
            public void jumpTo(String chatId) {
                jumpToChat(chatId);
            }

            @Override
            public boolean reactedByMe(LogEntry entry, String emoji) {
                var who = reactionsOf(entry).get(emoji);
                return who != null && who.contains(networkService.getPlayerName());
            }

            @Override
            public void react(LogEntry entry, String emoji) {
                if (canReact(entry)) networkService.sendChatReaction(entry.chatId(), emoji);
            }

            @Override
            public void saveSticker(String assetId) {
                keepChatImage(assetId, stickers(), "figurinhas");
            }

            @Override
            public void saveGif(String assetId) {
                keepChatImage(assetId, gifs(), "GIFs");
            }

            @Override
            public boolean isGif(String assetId) {
                try {
                    return imageAssetService.exists(assetId)
                            && com.vttcaseiro.library.StickerStore.isGif(imageAssetService.readBytes(assetId));
                } catch (IOException ex) {
                    return false;
                }
            }

            @Override
            public void openImage(String assetId) {
                openChatImage(assetId);
            }

            @Override
            public void saveImage(String assetId) {
                saveChatImage(assetId);
            }

            @Override
            public void applyToSelectedToken(int total, double multiplier, boolean heal) {
                TokenModel target = mapView.getSelectedToken();
                if (target == null) {
                    showError("Clique num token no mapa pra seleciona-lo e tente de novo.");
                    return;
                }
                if (!table.canControl(target)) {
                    showError("Você não controla " + target.getName() + ".");
                    return;
                }
                int amount = (int) Math.floor(total * multiplier);
                if (heal) tokenActions.heal(target, amount); else tokenActions.damage(target, amount);
            }

            @Override
            public String followUpButton(LogEntry entry) {
                return followUpOf(entry) == null ? null : entry.isCriticalHit() ? "Rolar dano crítico" : "Rolar dano";
            }

            @Override
            public void followUp(LogEntry entry) {
                FollowUp f = followUpOf(entry);
                if (f == null) return;
                boolean crit = entry.isCriticalHit();
                f.roller().roll(crit ? f.damageLabel().replaceFirst("Dano", "Dano CRÍTICO") + (f.damageLabel().contains("Dano") ? "" : " CRÍTICO") : f.damageLabel(),
                        crit ? com.vttcaseiro.dice.DiceRoller.doubleDice(f.expression()) : f.expression(), entry.isPrivate());
            }

            @Override
            public void applyToTargets(int total, double multiplier, boolean heal, String rollText) {
                List<TokenModel> targets = mapView.getTargets();
                if (targets.isEmpty()) {
                    showError("Nenhum alvo marcado. Ctrl+clique nos tokens (ou botão direito > Mirar).");
                    return;
                }
                int amount = (int) Math.floor(total * multiplier);
                // PV de antes de quem eu mexo aqui (os outros viram pedido pro mestre): da pra desfazer
                java.util.Map<TokenModel, Integer[]> before = new java.util.LinkedHashMap<>();
                for (TokenModel t : targets) {
                    if (networkService.isGm() || table.canControl(t)) {
                        before.put(t, new Integer[]{t.getCurrentHp(), t.getMaxHp(), t.getTempHp()});
                    }
                }
                if (heal) table.healTargets(targets, amount, null);
                else table.damageTargets(targets, amount, damageTypeIn(rollText), null);
                registerHpUndo(before, heal ? "Cura" : "Dano");
                for (TokenModel t : targets) { // o efeito de magia tambem pro dano rolado a mao
                    spellEffectOn(t, heal ? com.vttcaseiro.model.MapEffect.GLOW : com.vttcaseiro.model.MapEffect.BURST, null,
                            heal ? "healing" : damageTypeIn(rollText));
                }
            }

            @Override
            public Runnable undoFor(LogEntry entry) {
                return hpUndos.get(entry);
            }

            @Override
            public com.vttcaseiro.view.ChatListCell.PollView pollFor(LogEntry entry) {
                PollState p = pollByEntry.get(entry);
                return p == null ? null : new com.vttcaseiro.view.ChatListCell.PollView(p.question, p.options, p.counts, p.myVote);
            }

            @Override
            public void vote(LogEntry entry, int option) {
                PollState p = pollByEntry.get(entry);
                if (p == null) return;
                if (networkService.isConnected()) {
                    networkService.sendPollVote(p.id, option);
                } else {
                    if (p.myVote != null && p.myVote < p.counts.size()) p.counts.set(p.myVote, p.counts.get(p.myVote) - 1);
                    p.myVote = option;
                    p.counts.set(option, p.counts.get(option) + 1);
                    if (chatListView != null) chatListView.refresh();
                }
            }
        }));
        VBox.setVgrow(chatList, Priority.ALWAYS);
        chatList.setPlaceholder(emptyHint("Nada no chat ainda. Role um dado!"));
        logEntries.addListener((ListChangeListener<LogEntry>) c -> {
            boolean added = false;
            while (c.next()) {
                if (c.wasAdded() && !c.wasReplaced()) {
                    added = true;
                    noteUnread(c.getAddedSubList());
                }
            }
            if (added && !chatFiltered.isEmpty()) {
                chatList.scrollTo(chatFiltered.size() - 1);
            }
        });
        if (stage != null) {
            stage.focusedProperty().addListener((o, was, now) -> onChatWindowFocus(now));
        }

        TextField chatInput = new TextField();
        chatInput.getStyleClass().add("chat-input");
        chatInput.setPromptText("Mensagem ou /r 2d6+3   (/ajuda)");
        chatInput.setTooltip(new Tooltip("/r 2d6+3  rola\n/gr 1d20  rolagem escondida (so voce e o mestre)\n"
                + "/w Nome mensagem  sussurro\n/ajuda  todos os comandos\n↑ / ↓  volta o que você já mandou"));
        Button sendButton = new Button("Enviar");
        sendButton.getStyleClass().add("button-primary");
        sendButton.setMinWidth(Region.USE_PREF_SIZE);
        Runnable send = () -> {
            String typed = chatInput.getText();
            if (typed == null || typed.isBlank()) return;
            if (replyingTo != null && networkService.isConnected()) networkService.setNextReply(replyingTo.chatId());
            chatHistory.add(typed);
            onChatInput(typed);
            networkService.setNextReply(null);
            clearReply();
            if (unreadFirst != null) { // respondeu: ja leu
                unreadFirst = null;
                refreshUnreadBanner();
                chatList.refresh();
            }
            chatInput.clear();
        };
        chatInputField = chatInput;
        chatInput.setOnAction(e -> send.run());
        sendButton.setOnAction(e -> send.run());
        Button imageButton = new Button("", com.vttcaseiro.view.Icons.icon("image", 16));
        imageButton.setMinWidth(Region.USE_PREF_SIZE);
        imageButton.setTooltip(new Tooltip("Mandar uma imagem no chat (JPG, JPEG, PNG ou GIF, até 4 MB). O texto da caixa"
                + " vai junto como legenda. Também dá pra arrastar o arquivo pro chat.\nBotão direito: atalhos de imagem"
                + " (::nome:: no chat manda a imagem guardada)."));
        imageButton.setOnContextMenuRequested(e -> {
            imageShortcutMenu().show(imageButton, e.getScreenX(), e.getScreenY());
            e.consume();
        });
        imageButton.setOnAction(e -> {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Imagem para o chat");
            chooser.getExtensionFilters().add(com.vttcaseiro.view.ImageFiles.filter());
            File file = com.vttcaseiro.view.ImagePicker.open(chooser, stage);
            if (file == null) return;
            if (sendChatImage(file.toPath(), chatInput.getText())) chatInput.clear();
        });
        chatList.setOnDragOver(e -> {
            if (e.getDragboard().hasFiles() && e.getDragboard().getFiles().stream()
                    .anyMatch(f -> com.vttcaseiro.view.ImageFiles.accepts(f.getName()))) {
                e.acceptTransferModes(javafx.scene.input.TransferMode.COPY);
            }
            e.consume();
        });
        chatList.setOnDragDropped(e -> {
            boolean ok = false;
            if (e.getDragboard().hasFiles()) {
                for (File f : e.getDragboard().getFiles()) {
                    if (com.vttcaseiro.view.ImageFiles.accepts(f.getName())) ok |= sendChatImage(f.toPath(), "");
                }
            }
            e.setDropCompleted(ok);
            e.consume();
        });
        Button stickerButton = new Button("☺");
        stickerButton.getStyleClass().add("sticker-button");
        stickerButton.setMinWidth(Region.USE_PREF_SIZE);
        stickerButton.setTooltip(new Tooltip("Figurinhas e GIFs guardados (valem em todas as mesas deste computador).\n"
                + "Pra guardar: botão direito numa imagem do chat. Ctrl+V no chat cola imagem, GIF ou link de imagem."));
        stickerButton.setOnAction(e -> showStickerPicker(stickerButton));
        chatInput.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
            if (e.isShortcutDown() && e.getCode() == javafx.scene.input.KeyCode.V && pasteImageInChat(chatInput.getText())) {
                chatInput.clear();
                e.consume();
            }
        });
        installCommandCompletion(chatInput);
        HBox inputRow = new HBox(6, chatInput, stickerButton, imageButton, sendButton);
        HBox.setHgrow(chatInput, Priority.ALWAYS);
        // "fulano esta digitando": avisa os outros (no maximo a cada 3 s) e para quando apaga ou manda
        long[] typingSentAt = {0};
        chatInput.textProperty().addListener((o, a, b) -> {
            if (!networkService.isConnected()) return;
            long now = System.currentTimeMillis();
            boolean writing = b != null && !b.isBlank();
            if (writing && now - typingSentAt[0] > 3000) {
                typingSentAt[0] = now;
                networkService.sendTyping(true);
            } else if (!writing && typingSentAt[0] != 0) {
                typingSentAt[0] = 0;
                networkService.sendTyping(false);
            }
        });
        typingLabel.getStyleClass().addAll("label-muted", I18n.SKIP);
        typingLabel.setStyle("-fx-font-style: italic; -fx-font-size: 11px;");
        typingLabel.setVisible(false);
        typingLabel.setManaged(false);
        chatInput.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == javafx.scene.input.KeyCode.ESCAPE && replyingTo != null) {
                clearReply();
                e.consume();
            } else if (e.isShortcutDown() && e.getCode() == javafx.scene.input.KeyCode.F) {
                showChatSearch();
                e.consume();
            } else if (e.getCode() == javafx.scene.input.KeyCode.UP || e.getCode() == javafx.scene.input.KeyCode.DOWN) {
                // seta pra cima: volta o que voce ja mandou (rolagens, comandos); pra baixo: avanca ate o rascunho
                String t = e.getCode() == javafx.scene.input.KeyCode.UP ? chatHistory.up(chatInput.getText()) : chatHistory.down();
                if (t != null) {
                    chatInput.setText(t);
                    chatInput.positionCaret(t.length());
                }
                e.consume();
            }
        });
        chatInput.addEventHandler(javafx.scene.input.KeyEvent.KEY_TYPED, e -> chatHistory.reset());
        // barras em cima e embaixo da lista: fixadas, mensagens novas e "respondendo a"
        chatPinBar = new VBox(3);
        chatPinBar.getStyleClass().add("chat-pin-bar");
        chatUnreadBar = new HBox(6);
        chatUnreadBar.getStyleClass().add("chat-banner");
        chatUnreadBar.setAlignment(Pos.CENTER_LEFT);
        chatReplyBar = new HBox(6);
        chatReplyBar.getStyleClass().add("chat-banner");
        chatReplyBar.setAlignment(Pos.CENTER_LEFT);
        refreshPinBar();
        refreshUnreadBanner();
        clearReply();

        // Todos os dados de D&D: clique rola 1, botao direito escolhe quantos.
        javafx.scene.layout.FlowPane diceRow = new javafx.scene.layout.FlowPane(3, 4);
        diceRow.setAlignment(Pos.CENTER_LEFT);
        for (int sides : new int[]{4, 6, 8, 10, 12, 20, 100}) {
            Button b = quickRollButton("d" + sides, "1d" + sides);
            b.setMinWidth(Region.USE_PREF_SIZE);
            diceRow.getChildren().add(b);
        }
        Button advButton = new Button("Vantagem");
        advButton.getStyleClass().add("chip");
        advButton.setOnAction(e -> onRollAdvantage());
        Button disButton = new Button("Desvantagem");
        disButton.getStyleClass().add("chip");
        disButton.setOnAction(e -> onRollDisadvantage());
        // um seletor so: com que nome falo e quem ve as minhas rolagens
        chatModeButton = new javafx.scene.control.MenuButton();
        chatModeButton.getStyleClass().addAll("chip", "chat-mode");
        chatModeButton.setTooltip(new Tooltip("Falar como (você, seu personagem ou um PdM) e quem vê as suas rolagens "
                + "(vale pra todas: chat, ficha, ataques)"));
        chatModeButton.setOnShowing(e -> fillChatModeMenu());
        fillChatModeMenu();
        refreshChatModeButton();
        // FlowPane quebra linha quando o painel do chat e estreito, em vez de
        // espremer os botoes ate virarem "...".
        javafx.scene.layout.FlowPane quickRow = new javafx.scene.layout.FlowPane(6, 4,
                advButton, disButton, chatModeButton);
        quickRow.setAlignment(Pos.CENTER_LEFT);
        for (javafx.scene.Node n : quickRow.getChildren()) {
            if (n instanceof javafx.scene.control.Control c) c.setMinWidth(Region.USE_PREF_SIZE);
        }

        macroRow = new javafx.scene.layout.FlowPane(5, 4);
        macroRow.setAlignment(Pos.CENTER_LEFT);
        journalUi.refreshMacroRow();

        // macros na mesma linha de Vantagem/Desvantagem: uma linha a menos embaixo do chat
        quickRow.getChildren().add(macroRow);
        Button summaryButton = new Button("Resumo", com.vttcaseiro.view.Icons.icon("journal", 13));
        summaryButton.setTooltip(new Tooltip("Resumo da sessão: junta o que aconteceu no chat desde que a mesa abriu "
                + "(cenas, combates, críticos, dano, quem caiu, tesouro) num texto pra copiar ou guardar em Campanha > Sessões."));
        summaryButton.setOnAction(e -> showSessionSummary());
        quickRow.getChildren().add(summaryButton);
        Button statsButton = new Button("Dados", com.vttcaseiro.view.Icons.icon("dice", 13));
        statsButton.setTooltip(new Tooltip("Estatísticas do d20: rolagens, média, 20 e 1 naturais de cada um (sessão e histórico)"));
        statsButton.setOnAction(e -> showDiceStats());
        quickRow.getChildren().add(statsButton);
        Button searchButton = new Button("Buscar", com.vttcaseiro.view.Icons.icon("search", 13));
        searchButton.setTooltip(new Tooltip("Procura uma palavra ou uma pessoa em todo o histórico do chat desta mesa (Ctrl+F no chat)"));
        searchButton.setOnAction(e -> showChatSearch());
        quickRow.getChildren().add(searchButton);
        chatFilterBox = new ComboBox<>();
        for (ChatFilter f : ChatFilter.values()) chatFilterBox.getItems().add(f.label());
        chatFilterBox.getSelectionModel().select(0);
        chatFilterBox.getStyleClass().add("chat-filter");
        chatFilterBox.setTooltip(new Tooltip("O que aparece no chat. Só muda a sua tela: nada é apagado."));
        chatFilterBox.setOnAction(e -> {
            int i = Math.max(0, chatFilterBox.getSelectionModel().getSelectedIndex());
            chatFilter = ChatFilter.values()[i];
            ChatFilter f = chatFilter;
            chatFiltered.setPredicate(f::shows);
            if (!chatFiltered.isEmpty()) chatList.scrollTo(chatFiltered.size() - 1);
        });
        Label filterLabel = new Label("Mostrar:");
        filterLabel.getStyleClass().add("label-muted");
        HBox filterRow = new HBox(6, filterLabel, chatFilterBox);
        filterRow.setAlignment(Pos.CENTER_RIGHT);
        box.getChildren().addAll(chatPinBar, chatUnreadBar, filterRow, chatList, diceRow, quickRow, chatReplyBar, typingLabel, inputRow); // o titulo "Mesa" da barra ja diz o que e
        return box;
    }

    /** Guarda a imagem na mesa e manda no chat (offline: so aparece aqui). */
    private boolean sendChatImage(Path file, String caption) {
        if (!com.vttcaseiro.view.ImageFiles.accepts(file.getFileName().toString())) {
            showError("Formato não aceito. Use JPG, JPEG, PNG ou GIF.");
            return false;
        }
        String assetId;
        try {
            assetId = imageAssetService.importFile(file);
        } catch (IOException ex) {
            showError("Não deu pra mandar a imagem: " + ex.getMessage());
            return false;
        }
        sendChatAsset(assetId, caption);
        return true;
    }

    /** Minimapa no canto do mapa. */
    com.vttcaseiro.view.MiniMap miniMap;

    /** Reacoes de cada mensagem do chat (id -> emoji -> quem). */
    private final java.util.Map<String, java.util.Map<String, java.util.Set<String>>> chatReactions = new java.util.HashMap<>();

    /** Alguem reagiu: poe ou tira o nome dele naquele emoji. */
    void applyChatReaction(String chatId, String player, String emoji) {
        if (chatId == null || player == null || emoji == null) return;
        if (chatReactions.size() > 3000) chatReactions.clear(); // o chat da tela tambem nao guarda tanto
        var byEmoji = chatReactions.computeIfAbsent(chatId, k -> new java.util.LinkedHashMap<>());
        var who = byEmoji.computeIfAbsent(emoji, k -> new java.util.LinkedHashSet<>());
        if (!who.remove(player)) who.add(player);
        if (who.isEmpty()) byEmoji.remove(emoji);
        if (chatListView != null) chatListView.refresh();
    }

    // ---------------- chat: responder, editar, apagar, fixar, mensagens novas e busca

    private com.vttcaseiro.library.ChatLogStore chatLogStore;
    private TextField chatInputField;

    /** Quem esta escrevendo no chat agora (nome -> ate quando mostrar, se nao chegar mais nada). */
    private final java.util.Map<String, Long> typingNow = new java.util.LinkedHashMap<>();
    static final long TYPING_SHOWN_MS = 6000;
    private final Label typingLabel = new Label();
    private javafx.animation.Timeline typingTick;

    /** "Ana está digitando..." / "Ana e Bia estão digitando..." embaixo do chat. */
    private void refreshTyping() {
        long now = System.currentTimeMillis();
        typingNow.values().removeIf(until -> until < now);
        java.util.List<String> names = new java.util.ArrayList<>(typingNow.keySet());
        typingLabel.setText(typingText(names));
        boolean show = !names.isEmpty();
        typingLabel.setVisible(show);
        typingLabel.setManaged(show);
        if (show && typingTick == null) {
            typingTick = new javafx.animation.Timeline(new javafx.animation.KeyFrame(javafx.util.Duration.seconds(1), e -> refreshTyping()));
            typingTick.setCycleCount(javafx.animation.Animation.INDEFINITE);
            typingTick.play();
        } else if (!show && typingTick != null) {
            typingTick.stop();
            typingTick = null;
        }
    }

    static String typingText(java.util.List<String> names) {
        if (names.isEmpty()) return "";
        if (names.size() == 1) return names.get(0) + " " + I18n.tr("está digitando...");
        if (names.size() == 2) return names.get(0) + " " + I18n.tr("e") + " " + names.get(1) + " " + I18n.tr("estão digitando...");
        return names.size() + " " + I18n.tr("pessoas estão digitando...");
    }
    private final InputHistory chatHistory = new InputHistory();
    /** Mensagem que a proxima que eu mandar vai responder (null = nenhuma). */
    private LogEntry replyingTo;
    /** Primeira mensagem que chegou enquanto eu estava fora da janela (a linha "mensagens novas"). */
    private LogEntry unreadFirst;
    private boolean watchingUnread;
    private List<com.vttcaseiro.net.NetMessage.ChatPin> chatPins = new ArrayList<>();
    private VBox chatPinBar;
    private HBox chatUnreadBar;
    private HBox chatReplyBar;

    /** A linha com o que o servidor disse dela (id, resposta, se fui eu). */
    static LogEntry withChatMeta(LogEntry entry, String id, com.vttcaseiro.net.NetMessage meta) {
        if (meta == null || id == null || !id.equals(meta.chatId)) return entry.withChatId(id);
        return entry.withMeta(id, meta.replyId, meta.replyAuthor, meta.replyText, Boolean.TRUE.equals(meta.own));
    }

    /** A mensagem e minha (pra editar e apagar)? Online: o servidor marcou. Sozinho: escrita aqui com o meu nome. */
    boolean isMyChat(LogEntry e) {
        if (e == null || e.type() != LogEntry.Type.CHAT) return false;
        if (e.chatId() != null) return e.own();
        return !networkService.isConnected() && e.author() != null && isMe(e.author());
    }

    List<javafx.scene.control.MenuItem> chatMessageMenu(LogEntry e) {
        List<javafx.scene.control.MenuItem> items = new ArrayList<>();
        if (e == null || e.type() == LogEntry.Type.SYSTEM) return items;
        boolean online = networkService.isConnected() && e.chatId() != null;
        if (online) items.add(menuItem("Responder", () -> startReply(e)));
        if (e.text() != null && !e.text().isBlank()) {
            items.add(menuItem("Copiar texto", () -> {
                javafx.scene.input.ClipboardContent c = new javafx.scene.input.ClipboardContent();
                c.putString(e.text());
                javafx.scene.input.Clipboard.getSystemClipboard().setContent(c);
            }));
        }
        boolean mine = isMyChat(e);
        if (mine && !e.sticker() && (e.text() != null && !e.text().isBlank() || !e.hasImage())) {
            items.add(menuItem("Editar minha mensagem", () -> editChatMessage(e)));
        }
        if (mine || (online && networkService.isGm())) {
            items.add(menuItem(mine ? "Apagar minha mensagem" : "Apagar mensagem (mestre)", () -> deleteChatMessage(e)));
        }
        if (online && networkService.isGm() && !e.isPrivate()) {
            boolean pinned = chatPins.stream().anyMatch(p -> p.chatId().equals(e.chatId()));
            items.add(menuItem(pinned ? "Tirar do topo do chat" : "Fixar no topo do chat",
                    () -> networkService.sendChatPin(e.chatId(), !pinned)));
        }
        return items;
    }

    private static javafx.scene.control.MenuItem menuItem(String text, Runnable action) {
        javafx.scene.control.MenuItem item = new javafx.scene.control.MenuItem(text);
        item.setOnAction(ev -> action.run());
        return item;
    }

    void startReply(LogEntry e) {
        replyingTo = e;
        if (chatReplyBar == null) return;
        String who = e.author() != null ? e.author() : "mensagem";
        String text = e.text() == null || e.text().isBlank() ? (e.hasImage() ? "(imagem)" : "") : e.text().strip();
        if (text.length() > 90) text = text.substring(0, 89) + "\u2026";
        Label label = new Label("Respondendo a ");
        Label quote = new Label(who + ": " + text);
        quote.getStyleClass().add(I18n.SKIP);
        quote.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(quote, Priority.ALWAYS);
        Button cancel = new Button("\u2715");
        cancel.getStyleClass().add("button-flat");
        cancel.setTooltip(new Tooltip("Não responder (Esc)"));
        cancel.setOnAction(ev -> clearReply());
        chatReplyBar.getChildren().setAll(label, quote, cancel);
        chatReplyBar.setVisible(true);
        chatReplyBar.setManaged(true);
        if (chatInputField != null) chatInputField.requestFocus();
    }

    void clearReply() {
        replyingTo = null;
        if (chatReplyBar == null) return;
        chatReplyBar.getChildren().clear();
        chatReplyBar.setVisible(false);
        chatReplyBar.setManaged(false);
    }

    void editChatMessage(LogEntry e) {
        javafx.scene.control.TextInputDialog d = new javafx.scene.control.TextInputDialog(e.text() == null ? "" : e.text());
        d.setTitle("Editar mensagem");
        d.setHeaderText(e.chatId() != null ? "Todo mundo que recebeu vê a mensagem nova, marcada como editada." : null);
        d.initOwner(stage);
        d.getEditor().setPrefColumnCount(40);
        d.showAndWait().map(String::strip).filter(t -> !t.isEmpty() && !t.equals(e.text())).ifPresent(t -> {
            if (e.chatId() != null) {
                if (networkService.isConnected()) networkService.sendChatEdit(e.chatId(), t);
                else showError("Conecte de novo na mesa pra editar.");
            } else {
                replaceChatEntry(e, e.withEditedText(t));
            }
        });
    }

    void deleteChatMessage(LogEntry e) {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION, e.chatId() != null
                ? "Apagar esta mensagem pra todo mundo que recebeu?" : "Apagar esta mensagem do seu chat?");
        confirm.setHeaderText(null);
        confirm.initOwner(stage);
        confirm.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).ifPresent(b -> {
            if (e.chatId() != null) {
                if (networkService.isConnected()) networkService.sendChatDelete(e.chatId());
                else showError("Conecte de novo na mesa pra apagar.");
            } else {
                replaceChatEntry(e, null);
            }
        });
    }

    /** Troca (ou tira) uma linha do chat na tela e no historico. */
    private void replaceChatEntry(LogEntry old, LogEntry replacement) {
        int i = -1;
        for (int k = logEntries.size() - 1; k >= 0; k--) {
            if (logEntries.get(k) == old) {
                i = k;
                break;
            }
        }
        if (i >= 0) {
            if (replacement == null) logEntries.remove(i);
            else logEntries.set(i, replacement);
        }
        if (unreadFirst == old) unreadFirst = replacement;
        if (replyingTo == old) clearReply();
        if (chatLogStore != null) chatLogStore.replace(old, replacement);
    }

    void applyChatEdit(String chatId, String text) {
        if (chatId == null || text == null) return;
        for (LogEntry e : new ArrayList<>(logEntries)) {
            if (chatId.equals(e.chatId())) replaceChatEntry(e, e.withEditedText(text));
        }
    }

    void applyChatDelete(String chatId) {
        if (chatId == null) return;
        boolean found = false;
        for (LogEntry e : new ArrayList<>(logEntries)) {
            if (chatId.equals(e.chatId())) {
                replaceChatEntry(e, null);
                found = true;
            }
        }
        if (!found && chatLogStore != null) chatLogStore.replace(new LogEntry(LogEntry.Type.CHAT, null, "", null, null, null,
                null, chatId, false), null);
        chatReactions.remove(chatId);
    }

    /** Indice na lista do chat (com o filtro) da linha {@code sourceIndex} do log; tira o filtro se ela estiver escondida. */
    int chatViewIndex(int sourceIndex) {
        if (sourceIndex < 0 || sourceIndex >= logEntries.size() || chatFiltered == null) return sourceIndex;
        if (chatFilterBox != null && !chatFilter.shows(logEntries.get(sourceIndex))) chatFilterBox.getSelectionModel().select(0);
        int v = chatFiltered.getViewIndex(sourceIndex);
        return v < 0 ? 0 : v;
    }

    /** Digitando "/" no chat aparece a lista dos comandos; Tab completa o primeiro, clique escolhe. */
    private void installCommandCompletion(TextField input) {
        javafx.stage.Popup popup = new javafx.stage.Popup();
        popup.setAutoHide(true);
        VBox list = new VBox(2);
        list.getStyleClass().add("command-popup");
        list.setPadding(new Insets(6));
        list.setStyle("-fx-background-color: -c-surface; -fx-border-color: -c-border; -fx-background-radius: 6; -fx-border-radius: 6;");
        popup.getContent().add(list);
        java.util.List<com.vttcaseiro.service.ChatCommands.Suggestion> shown = new java.util.ArrayList<>();
        java.util.function.Consumer<com.vttcaseiro.service.ChatCommands.Suggestion> pick = sg -> {
            input.setText(sg.command());
            input.positionCaret(sg.command().length());
            popup.hide();
            input.requestFocus();
        };
        Runnable refresh = () -> {
            shown.clear();
            shown.addAll(com.vttcaseiro.service.ChatCommands.complete(input.getText()));
            if (shown.isEmpty() || !input.isFocused() || input.getScene() == null) {
                popup.hide();
                return;
            }
            list.getChildren().clear();
            for (int i = 0; i < shown.size(); i++) {
                com.vttcaseiro.service.ChatCommands.Suggestion sg = shown.get(i);
                Label cmd = new Label(sg.command().trim());
                cmd.setStyle("-fx-font-weight: bold;");
                Label hint = new Label(sg.hint());
                hint.getStyleClass().add("label-muted");
                HBox row = new HBox(8, cmd, hint);
                row.setAlignment(Pos.CENTER_LEFT);
                row.setPadding(new Insets(2, 6, 2, 6));
                row.setCursor(javafx.scene.Cursor.HAND);
                if (i == 0) row.setStyle("-fx-background-color: -c-raised; -fx-background-radius: 4;");
                row.setOnMouseClicked(ev -> pick.accept(sg));
                list.getChildren().add(row);
            }
            if (list.getChildren().size() < shown.size() + 1) {
                Label tip = new Label("Tab completa o primeiro");
                tip.getStyleClass().add("label-muted");
                tip.setStyle("-fx-font-size: 10px;");
                list.getChildren().add(tip);
            }
            javafx.geometry.Bounds b = input.localToScreen(input.getBoundsInLocal());
            if (b == null) return;
            if (!popup.isShowing()) popup.show(input, b.getMinX(), b.getMinY());
            list.applyCss();
            list.layout();
            popup.setX(b.getMinX());
            popup.setY(b.getMinY() - list.prefHeight(-1) - 4);
        };
        input.textProperty().addListener((o, a, b) -> refresh.run());
        input.focusedProperty().addListener((o, a, now) -> {
            if (!now) popup.hide();
        });
        input.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
            if (!popup.isShowing() || shown.isEmpty()) return;
            if (e.getCode() == javafx.scene.input.KeyCode.TAB) {
                pick.accept(shown.get(0));
                e.consume();
            } else if (e.getCode() == javafx.scene.input.KeyCode.ESCAPE) {
                popup.hide();
                e.consume();
            }
        });
    }

    void jumpToChat(String chatId) {
        if (chatId == null || chatListView == null) return;
        for (int i = logEntries.size() - 1; i >= 0; i--) {
            if (chatId.equals(logEntries.get(i).chatId())) {
                int v = chatViewIndex(i);
                chatListView.scrollTo(v);
                chatListView.getSelectionModel().select(v);
                return;
            }
        }
        showError("Essa mensagem não está mais no chat da tela. Use Buscar pra achar no histórico.");
    }

    void refreshPinBar() {
        if (chatPinBar == null) return;
        chatPinBar.getChildren().clear();
        for (com.vttcaseiro.net.NetMessage.ChatPin p : chatPins) {
            Label icon = new Label("\uD83D\uDCCC");
            icon.getStyleClass().add("chat-reaction");
            Label text = new Label((p.author() == null ? "" : p.author() + ": ") + p.text());
            text.getStyleClass().addAll("chat-pin-text", I18n.SKIP);
            text.setWrapText(true);
            text.setMaxWidth(Double.MAX_VALUE);
            text.setTooltip(new Tooltip("Mensagem fixada pelo mestre. Clique pra ir até ela no chat."));
            text.setOnMouseClicked(ev -> jumpToChat(p.chatId()));
            HBox.setHgrow(text, Priority.ALWAYS);
            HBox row = new HBox(6, icon, text);
            row.setAlignment(Pos.TOP_LEFT);
            if (networkService.isGm()) {
                Button off = new Button("\u2715");
                off.getStyleClass().add("button-flat");
                off.setTooltip(new Tooltip("Tirar do topo"));
                off.setOnAction(ev -> networkService.sendChatPin(p.chatId(), false));
                row.getChildren().add(off);
            }
            chatPinBar.getChildren().add(row);
        }
        boolean any = !chatPins.isEmpty();
        chatPinBar.setVisible(any);
        chatPinBar.setManaged(any);
    }

    /** Saiu da janela: a proxima mensagem que chegar marca onde comecam as novas. Voltou: mostra o aviso. */
    void onChatWindowFocus(boolean focused) {
        if (!focused) {
            watchingUnread = true;
            if (unreadFirst != null) {
                unreadFirst = null;
                if (chatListView != null) chatListView.refresh();
            }
        } else {
            watchingUnread = false;
        }
        refreshUnreadBanner();
    }

    private void noteUnread(List<? extends LogEntry> added) {
        if (!watchingUnread || unreadFirst != null) return;
        for (LogEntry e : added) {
            if (e.type() == LogEntry.Type.SYSTEM || e.own()) continue;
            unreadFirst = e;
            break;
        }
    }

    void refreshUnreadBanner() {
        if (chatUnreadBar == null) return;
        int count = 0;
        if (unreadFirst != null) {
            int start = -1;
            for (int i = logEntries.size() - 1; i >= 0; i--) {
                if (logEntries.get(i) == unreadFirst) {
                    start = i;
                    break;
                }
            }
            if (start < 0) unreadFirst = null;
            else for (int i = start; i < logEntries.size(); i++) if (logEntries.get(i).type() != LogEntry.Type.SYSTEM) count++;
        }
        boolean show = unreadFirst != null && !watchingUnread && count > 0;
        chatUnreadBar.getChildren().clear();
        if (show) {
            Label text = new Label(count == 1 ? "1 mensagem nova enquanto você estava fora" : count + " mensagens novas enquanto você estava fora");
            text.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(text, Priority.ALWAYS);
            Button go = new Button("Ir até elas");
            go.setOnAction(ev -> {
                int i = logEntries.indexOf(unreadFirst);
                for (int k = logEntries.size() - 1; k >= 0; k--) if (logEntries.get(k) == unreadFirst) i = k;
                if (i >= 0 && chatListView != null) chatListView.scrollTo(Math.max(0, chatViewIndex(i) - 1));
                chatUnreadBar.setVisible(false);
                chatUnreadBar.setManaged(false);
            });
            Button close = new Button("\u2715");
            close.getStyleClass().add("button-flat");
            close.setTooltip(new Tooltip("Já li"));
            close.setOnAction(ev -> {
                unreadFirst = null;
                refreshUnreadBanner();
                if (chatListView != null) chatListView.refresh();
            });
            chatUnreadBar.getChildren().addAll(text, go, close);
        }
        chatUnreadBar.setVisible(show);
        chatUnreadBar.setManaged(show);
        if (chatListView != null) chatListView.refresh();
    }

    /** Janela de busca no historico do chat desta mesa. */
    void showChatSearch() {
        List<com.vttcaseiro.library.ChatLogStore.Line> lines = chatLogStore == null ? List.of()
                : chatLogStore.loadLastLines(100_000);
        Stage window = new Stage();
        window.initOwner(stage);
        window.setTitle("Buscar no chat");
        TextField query = new TextField();
        query.setPromptText("Palavra, frase ou nome");
        javafx.scene.control.ComboBox<String> who = new javafx.scene.control.ComboBox<>();
        java.util.TreeSet<String> authors = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (var l : lines) if (l.entry().author() != null) authors.add(l.entry().author());
        who.getItems().add("Todos");
        who.getItems().addAll(authors);
        who.getSelectionModel().selectFirst();
        who.getStyleClass().add(I18n.SKIP);
        ListView<com.vttcaseiro.library.ChatLogStore.Line> results = new ListView<>();
        java.time.format.DateTimeFormatter fmt = java.time.format.DateTimeFormatter.ofPattern("dd/MM HH:mm");
        results.setCellFactory(lv -> new javafx.scene.control.ListCell<>() {
            @Override
            protected void updateItem(com.vttcaseiro.library.ChatLogStore.Line l, boolean empty) {
                super.updateItem(l, empty);
                if (empty || l == null) {
                    setText(null);
                    return;
                }
                String when = java.time.Instant.ofEpochMilli(l.time()).atZone(java.time.ZoneId.systemDefault()).format(fmt);
                String text = l.entry().text() == null ? "" : l.entry().text().replaceAll("\\s+", " ");
                if (text.isBlank() && l.entry().hasImage()) text = "(imagem)";
                if (text.length() > 160) text = text.substring(0, 159) + "\u2026";
                setText(when + "   " + (l.entry().author() == null ? "" : l.entry().author() + ": ") + text);
                setWrapText(true);
                setPrefWidth(0);
            }
        });
        results.getStyleClass().add(I18n.SKIP);
        Label count = new Label();
        count.getStyleClass().add("label-muted");
        Runnable run = () -> {
            String q = ChatSearch.normalize(query.getText());
            String author = who.getSelectionModel().getSelectedIndex() <= 0 ? null : who.getValue();
            List<com.vttcaseiro.library.ChatLogStore.Line> found = ChatSearch.find(lines, q, author, 500);
            results.getItems().setAll(found);
            count.setText(q.isEmpty() && author == null ? "Digite pra procurar (" + lines.size() + " mensagens guardadas nesta mesa)."
                    : found.isEmpty() ? "Nada encontrado." : found.size() >= 500 ? "Mostrando as 500 mais recentes."
                    : found.size() + (found.size() == 1 ? " mensagem." : " mensagens."));
        };
        query.textProperty().addListener((o, a, b) -> run.run());
        who.valueProperty().addListener((o, a, b) -> run.run());
        javafx.scene.control.TextArea detail = new javafx.scene.control.TextArea();
        detail.setEditable(false);
        detail.setWrapText(true);
        detail.setPrefRowCount(4);
        detail.getStyleClass().add(I18n.SKIP);
        Runnable open = () -> {
            var l = results.getSelectionModel().getSelectedItem();
            if (l == null) return;
            detail.setText((l.entry().author() == null ? "" : l.entry().author() + ":\n") + (l.entry().text() == null ? "" : l.entry().text()));
            int at = -1;
            for (int i = logEntries.size() - 1; i >= 0 && at < 0; i--) {
                LogEntry e = logEntries.get(i);
                if (l.entry().chatId() != null ? l.entry().chatId().equals(e.chatId()) : l.entry().equals(e)) at = i;
            }
            if (at >= 0 && chatListView != null) {
                int v = chatViewIndex(at);
                chatListView.scrollTo(Math.max(0, v - 1));
                chatListView.getSelectionModel().select(v);
            }
        };
        results.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> open.run());
        HBox top = new HBox(6, query, who);
        HBox.setHgrow(query, Priority.ALWAYS);
        VBox.setVgrow(results, Priority.ALWAYS);
        Label hint = new Label("Clique num resultado: se ele ainda estiver no chat da tela, o chat vai até ele.");
        hint.getStyleClass().add("label-muted");
        hint.setWrapText(true);
        Button saved = new Button("Abrir as conversas salvas (um arquivo por dia)");
        saved.setOnAction(e -> {
            if (chatLogStore == null) return;
            try {
                java.nio.file.Files.createDirectories(chatLogStore.textDir());
                java.awt.Desktop.getDesktop().open(chatLogStore.textDir().toFile());
            } catch (IOException | RuntimeException ex) {
                showError("Não deu pra abrir a pasta: " + chatLogStore.textDir());
            }
        });
        VBox root = new VBox(8, top, count, results, detail, hint, saved);
        root.setPadding(new Insets(12));
        Scene scene = new Scene(root, 560, 520);
        scene.getStylesheets().add(getClass().getResource("/style.css").toExternalForm());
        scene.setOnKeyPressed(ev -> {
            if (ev.getCode() == javafx.scene.input.KeyCode.ESCAPE) window.close();
        });
        window.setScene(scene);
        run.run();
        window.show();
        query.requestFocus();
    }

    private com.vttcaseiro.library.StickerStore stickers;
    private com.vttcaseiro.library.StickerStore gifs;

    /** Pasta das figurinhas deste computador (fora da mesa: valem em todas). */
    private com.vttcaseiro.library.PrivateMarks privateMarks;

    com.vttcaseiro.library.PrivateMarks privateMarks() {
        if (privateMarks == null) privateMarks = new com.vttcaseiro.library.PrivateMarks(stickerHome().resolve("minhas-marcas.json"));
        return privateMarks;
    }

    /** De que mapa sao as marcas: mesa (a minha pasta, ou o endereco da mesa de outra pessoa) + nome da cena. */
    String marksKey() {
        // o nome guardado na propria cena (troca junto com ela, antes de o mapa redesenhar)
        return marksTable() + "|" + sceneService.getScene().getName();
    }

    String marksTable() {
        return visiting && networkService.isConnected()
                ? "online:" + networkService.connectedHost() + ":" + networkService.connectedPort()
                : "mesa:" + (mesaRepository == null ? "" : mesaRepository.getRoot().toAbsolutePath().normalize());
    }

    /** Marca particular: escrever o texto (nova) ou editar/tirar. */
    void editPrivateMark(com.vttcaseiro.library.PrivateMarks.Mark mark, boolean fresh) {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.initOwner(stage);
        dialog.setTitle(fresh ? "Minha marca" : "Editar minha marca");
        TextField text = new TextField(mark.getText());
        text.setPromptText("Ex.: baú que não abrimos; porta trancada; o velho mentiu aqui");
        text.getStyleClass().add(I18n.SKIP);
        text.setPrefColumnCount(30);
        Label hint = new Label("Só você vê: fica neste computador, não vai pros outros.");
        hint.getStyleClass().add("label-muted");
        javafx.scene.control.ButtonType remove = new javafx.scene.control.ButtonType("Tirar a marca",
                javafx.scene.control.ButtonBar.ButtonData.LEFT);
        dialog.getDialogPane().setContent(new VBox(8, text, hint));
        dialog.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        if (!fresh) dialog.getDialogPane().getButtonTypes().add(remove);
        Platform.runLater(text::requestFocus);
        dialog.showAndWait().ifPresent(b -> {
            if (b == remove) {
                privateMarks().remove(marksKey(), mark.getId());
            } else if (b == javafx.scene.control.ButtonType.OK) {
                mark.setText(text.getText());
                privateMarks().put(marksKey(), mark);
            }
            mapView.redrawMarks();
        });
    }

    static java.nio.file.Path stickerHome() {
        return java.nio.file.Path.of(System.getProperty("user.home"), ".vttcaseiro");
    }

    com.vttcaseiro.library.StickerStore stickers() {
        if (stickers == null) stickers = new com.vttcaseiro.library.StickerStore(stickerHome().resolve("figurinhas"), true);
        return stickers;
    }

    com.vttcaseiro.library.StickerStore gifs() {
        if (gifs == null) gifs = new com.vttcaseiro.library.StickerStore(stickerHome().resolve("gifs"), false);
        return gifs;
    }

    /** Guarda a imagem do chat numa das minhas colecoes. */
    private void keepChatImage(String assetId, com.vttcaseiro.library.StickerStore store, String where) {
        try {
            store.add(imageAssetService.readBytes(assetId));
            logEntries.add(LogEntry.system("Guardada nos seus " + where + ". Fica no botão ☺ do chat."));
        } catch (IOException ex) {
            showError("Não deu pra guardar: " + ex.getMessage());
        }
    }

    /** Manda uma figurinha guardada (vai pro banco de imagens da mesa e sai sem legenda, maior). */
    void sendSticker(java.nio.file.Path file) {
        String assetId;
        try {
            assetId = imageAssetService.importFile(file);
        } catch (IOException ex) {
            showError("Não deu pra mandar a figurinha: " + ex.getMessage());
            return;
        }
        stickers().touch(file);
        if (networkService.isConnected()) networkService.sendChatSticker(assetId, null);
        else logEntries.add(LogEntry.sticker(networkService.getPlayerName(), assetId, null));
    }

    /** Janelinha do botao ☺: figurinhas e GIFs guardados; clique manda. */
    private void showStickerPicker(javafx.scene.Node anchor) {
        javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu();
        javafx.scene.control.TabPane tabs = new javafx.scene.control.TabPane();
        tabs.setTabClosingPolicy(javafx.scene.control.TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.setPrefSize(360, 300);
        tabs.getTabs().add(new javafx.scene.control.Tab("Figurinhas", stickerGrid(menu, stickers(), true)));
        tabs.getTabs().add(new javafx.scene.control.Tab("GIFs", stickerGrid(menu, gifs(), false)));
        javafx.scene.control.CustomMenuItem item = new javafx.scene.control.CustomMenuItem(tabs, false);
        item.getStyleClass().add("sticker-picker");
        menu.getItems().add(item);
        menu.show(anchor, javafx.geometry.Side.TOP, 0, -4);
    }

    private javafx.scene.Node stickerGrid(javafx.scene.control.ContextMenu menu, com.vttcaseiro.library.StickerStore store,
                                          boolean sticker) {
        javafx.scene.layout.FlowPane grid = new javafx.scene.layout.FlowPane(6, 6);
        grid.setPadding(new Insets(6));
        Runnable[] fill = new Runnable[1];
        fill[0] = () -> {
            grid.getChildren().clear();
            Button add = new Button("+");
            add.getStyleClass().add("sticker-add");
            add.setPrefSize(72, 72);
            add.setTooltip(new Tooltip(sticker ? "Guardar uma figurinha (arquivo ou link)" : "Guardar um GIF (arquivo ou link)"));
            add.setOnAction(e -> {
                menu.hide();
                FileChooser chooser = new FileChooser();
                chooser.setTitle(sticker ? "Nova figurinha" : "Novo GIF");
                chooser.getExtensionFilters().add(com.vttcaseiro.view.ImageFiles.filter());
                File file = com.vttcaseiro.view.ImagePicker.open(chooser, stage);
                if (file == null) return;
                try {
                    store.add(java.nio.file.Files.readAllBytes(file.toPath()));
                    logEntries.add(LogEntry.system(sticker ? "Figurinha guardada (botão ☺)." : "GIF guardado (botão ☺)."));
                } catch (IOException ex) {
                    showError("Não deu pra guardar: " + ex.getMessage());
                }
            });
            grid.getChildren().add(add);
            for (java.nio.file.Path p : store.list()) {
                javafx.scene.image.Image img = new javafx.scene.image.Image(p.toUri().toString(), 144, 144, true, true, true);
                javafx.scene.image.ImageView view = new javafx.scene.image.ImageView(img);
                view.setFitWidth(72);
                view.setFitHeight(72);
                view.setPreserveRatio(true);
                StackPane cell = new StackPane(view);
                cell.setPrefSize(72, 72);
                cell.getStyleClass().add("sticker-cell");
                cell.setCursor(javafx.scene.Cursor.HAND);
                cell.setOnMouseClicked(e -> {
                    if (e.getButton() != javafx.scene.input.MouseButton.PRIMARY) return;
                    menu.hide();
                    if (sticker) {
                        sendSticker(p);
                    } else {
                        store.touch(p);
                        sendChatImage(p, "");
                    }
                });
                javafx.scene.control.ContextMenu del = new javafx.scene.control.ContextMenu();
                javafx.scene.control.MenuItem remove = new javafx.scene.control.MenuItem("Tirar da coleção");
                remove.setOnAction(e -> {
                    try {
                        store.remove(p);
                        fill[0].run();
                    } catch (IOException ex) {
                        showError("Não deu pra tirar: " + ex.getMessage());
                    }
                });
                del.getItems().add(remove);
                cell.setOnContextMenuRequested(e -> {
                    del.show(cell, e.getScreenX(), e.getScreenY());
                    e.consume();
                });
                grid.getChildren().add(cell);
            }
            if (store.list().isEmpty()) {
                Label hint = new Label(sticker ? "Nenhuma figurinha ainda. Use + ou o botão direito numa imagem do chat."
                        : "Nenhum GIF ainda. Use + (arquivo ou link do Tenor/Giphy) ou o botão direito num GIF do chat.");
                hint.setWrapText(true);
                hint.setMaxWidth(320);
                hint.getStyleClass().add("label-muted");
                grid.getChildren().add(hint);
            }
        };
        fill[0].run();
        javafx.scene.control.ScrollPane scroll = new javafx.scene.control.ScrollPane(grid);
        scroll.setFitToWidth(true);
        return scroll;
    }

    /**
     * Ctrl+V no chat: arquivo de imagem, imagem copiada ou link de imagem/GIF vira imagem no chat (o texto da caixa
     * vai de legenda). Devolve false quando nao tem imagem nenhuma (a colagem normal de texto segue).
     */
    boolean pasteImageInChat(String caption) {
        javafx.scene.input.Clipboard cb = javafx.scene.input.Clipboard.getSystemClipboard();
        if (cb.hasFiles()) {
            boolean any = false;
            for (File f : cb.getFiles()) {
                if (com.vttcaseiro.view.ImageFiles.accepts(f.getName())) any |= sendChatImage(f.toPath(), any ? "" : caption);
            }
            if (any) return true;
        }
        String text = cb.hasString() ? cb.getString().trim() : "";
        if (com.vttcaseiro.view.ImagePicker.looksLikeImageLink(text)) {
            Thread t = new Thread(() -> {
                try {
                    File f = com.vttcaseiro.view.ImagePicker.download(text, com.vttcaseiro.view.ImagePicker.defaultFolder());
                    Platform.runLater(() -> sendChatImage(f.toPath(), caption));
                } catch (IOException ex) {
                    Platform.runLater(() -> showError("Não deu pra trazer a imagem do link: " + ex.getMessage()));
                }
            }, "colar-imagem");
            t.setDaemon(true);
            t.start();
            return true;
        }
        if (cb.hasImage() && text.isEmpty()) {
            byte[] png = com.vttcaseiro.view.ImageFiles.toPng(cb.getImage());
            if (png == null) return false;
            try {
                String assetId = imageAssetService.storeBytes(png, "colada.png");
                sendChatAsset(assetId, caption);
                return true;
            } catch (IOException ex) {
                showError("Não deu pra mandar a imagem colada: " + ex.getMessage());
                return true;
            }
        }
        return false;
    }

    /** Manda no chat uma imagem que ja esta no banco de imagens da mesa. */
    private void sendChatAsset(String assetId, String caption) {
        String text = caption == null ? "" : caption.trim();
        if (networkService.isConnected()) {
            networkService.sendChatImage(assetId, text, null);
        } else {
            logEntries.add(LogEntry.image(networkService.getPlayerName(), text, assetId, null));
        }
    }

    private com.vttcaseiro.library.ImageShortcuts imageShortcuts() {
        return new com.vttcaseiro.library.ImageShortcuts(mesaRepository.getRoot());
    }

    /** Botao direito na imagem do chat: os atalhos pra mandar direto, e a janela pra cuidar deles. */
    private javafx.scene.control.ContextMenu imageShortcutMenu() {
        javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu();
        for (com.vttcaseiro.library.ImageShortcuts.Shortcut s : imageShortcuts().list()) {
            javafx.scene.control.MenuItem item = new javafx.scene.control.MenuItem("::" + s.name() + "::");
            item.setMnemonicParsing(false);
            item.setOnAction(e -> sendChatAsset(s.assetId(), ""));
            menu.getItems().add(item);
            if (menu.getItems().size() >= 25) break;
        }
        if (!menu.getItems().isEmpty()) menu.getItems().add(new javafx.scene.control.SeparatorMenuItem());
        javafx.scene.control.MenuItem manage = new javafx.scene.control.MenuItem("Atalhos de imagem...");
        manage.setOnAction(e -> showImageShortcuts());
        menu.getItems().add(manage);
        return menu;
    }

    /** Janela dos atalhos: ::nome:: no chat manda a imagem. */
    private void showImageShortcuts() {
        com.vttcaseiro.library.ImageShortcuts store = imageShortcuts();
        javafx.scene.control.Dialog<Void> d = new javafx.scene.control.Dialog<>();
        d.initOwner(stage);
        d.setTitle("Atalhos de imagem");
        d.setHeaderText("Escreva ::nome:: no chat pra mandar a imagem. O resto da mensagem vai junto, como legenda.\n"
                + "Os atalhos ficam nesta mesa, neste computador (cada um tem os seus).");
        ListView<com.vttcaseiro.library.ImageShortcuts.Shortcut> list = new ListView<>();
        list.setPrefSize(360, 300);
        list.setPlaceholder(emptyHint("Nenhum atalho ainda.\nUse Adicionar e escolha uma imagem."));
        list.setCellFactory(lv -> new ListCell<>() {
            @Override protected void updateItem(com.vttcaseiro.library.ImageShortcuts.Shortcut s, boolean empty) {
                super.updateItem(s, empty);
                setMnemonicParsing(false);
                if (empty || s == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                setText("::" + s.name() + "::");
                javafx.scene.image.Image img = chatImageOf(s.assetId());
                if (img == null) {
                    setGraphic(null);
                    return;
                }
                javafx.scene.image.ImageView view = new javafx.scene.image.ImageView(img);
                view.setFitWidth(40);
                view.setFitHeight(40);
                view.setPreserveRatio(true);
                setGraphic(view);
            }
        });
        Runnable reload = () -> list.getItems().setAll(store.list());
        reload.run();
        Button add = new Button("Adicionar...", com.vttcaseiro.view.Icons.icon("add", 14));
        add.setOnAction(e -> {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Imagem do atalho");
            chooser.getExtensionFilters().add(com.vttcaseiro.view.ImageFiles.filter());
            File file = com.vttcaseiro.view.ImagePicker.open(chooser, stage);
            if (file == null) return;
            String suggested = com.vttcaseiro.library.ImageShortcuts.normalize(file.getName().replaceFirst("\\.[^.]+$", ""));
            TextInputDialog ask = new TextInputDialog(suggested == null ? "" : suggested);
            ask.initOwner(stage);
            ask.setTitle("Nome do atalho");
            ask.setHeaderText(null);
            ask.setContentText("Nome (vira ::nome::):");
            ask.showAndWait().ifPresent(name -> {
                try {
                    String assetId = imageAssetService.importFile(file.toPath());
                    boolean replaced = store.find(name).isPresent();
                    String saved = store.put(name, assetId);
                    logEntries.add(LogEntry.system((replaced ? "Atalho trocado: ::" : "Atalho criado: ::") + saved + "::"));
                    reload.run();
                } catch (IOException | IllegalArgumentException ex) {
                    showError("Não deu pra criar o atalho: " + ex.getMessage());
                }
            });
        });
        Button send = new Button("Mandar no chat");
        send.setOnAction(e -> {
            var s = list.getSelectionModel().getSelectedItem();
            if (s != null) sendChatAsset(s.assetId(), "");
        });
        Button remove = new Button("Apagar");
        remove.setOnAction(e -> {
            var s = list.getSelectionModel().getSelectedItem();
            if (s == null) return;
            try {
                store.remove(s.name());
                reload.run();
            } catch (IOException ex) {
                showError("Não deu pra apagar o atalho: " + ex.getMessage());
            }
        });
        send.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        remove.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        d.getDialogPane().setContent(new VBox(8, list, new HBox(6, add, send, remove)));
        d.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CLOSE);
        d.show();
    }

    /** Retratos do chat por autor (refeito a cada 15 s: fichas novas, retrato trocado). */
    private final java.util.Map<String, java.util.Optional<javafx.scene.image.Image>> portraitCache = new java.util.HashMap<>();
    private long portraitCacheAt;
    private java.util.Map<String, CharacterSheet> sheetsByName = java.util.Map.of();
    private java.util.Map<String, CharacterSheet> sheetsByOwner = java.util.Map.of();

    /** Retrato de quem escreveu: o personagem com esse nome ("Lyra" ou "Lyra (Ana)") ou a ficha do jogador. */
    private javafx.scene.image.Image portraitOf(String author) {
        if (author == null || characterService == null || !AppSettings.getBool("chat.retratos", true)) return null;
        long now = System.currentTimeMillis();
        if (now - portraitCacheAt > 15000) {
            portraitCacheAt = now;
            portraitCache.clear();
            java.util.Map<String, CharacterSheet> byName = new java.util.HashMap<>();
            java.util.Map<String, CharacterSheet> byOwner = new java.util.HashMap<>();
            for (CharacterSheet s : characterService.all()) {
                if (s.getName() != null) byName.putIfAbsent(s.getName().strip().toLowerCase(java.util.Locale.ROOT), s);
                if (s.getOwnerPlayerId() != null) byOwner.putIfAbsent(s.getOwnerPlayerId(), s);
            }
            sheetsByName = byName;
            sheetsByOwner = byOwner;
        }
        java.util.Optional<javafx.scene.image.Image> hit = portraitCache.get(author);
        if (hit != null) return hit.orElse(null);
        CharacterSheet sheet = null;
        String name = author.strip();
        String player = null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(.+?)\\s*\\((.+)\\)$").matcher(name);
        if (m.matches()) {
            name = m.group(1).strip();
            player = m.group(2).strip();
        }
        sheet = sheetsByName.get(name.toLowerCase(java.util.Locale.ROOT));
        if (sheet == null) {
            String who = player != null ? player : name;
            for (var p : networkService.getPlayers()) {
                if (p.name != null && p.name.equalsIgnoreCase(who) && p.playerId != null) {
                    sheet = sheetsByOwner.get(p.playerId);
                    break;
                }
            }
        }
        javafx.scene.image.Image img = null;
        if (sheet != null) {
            if (sheet.getPortraitImageAssetId() != null) img = chatImageOf(sheet.getPortraitImageAssetId());
            if (img == null && sheet.getPortraitImagePath() != null) {
                java.io.File f = new java.io.File(sheet.getPortraitImagePath());
                if (f.isFile()) img = new javafx.scene.image.Image(f.toURI().toString(), 64, 64, true, true, false);
            }
        }
        // imagem que ainda nao chegou pela rede: tenta de novo na proxima volta do cache
        if (img != null || sheet == null) portraitCache.put(author, java.util.Optional.ofNullable(img));
        return img;
    }

    private javafx.scene.image.Image chatImageOf(String assetId) {
        javafx.scene.image.Image cached = chatImages.get(assetId);
        if (cached != null) return cached;
        if (assetId == null || !imageAssetService.exists(assetId)) return null;
        try {
            com.vttcaseiro.view.SafeImage.Loaded l = com.vttcaseiro.view.SafeImage.read(
                    imageAssetService.readBytes(assetId), 2048, 2048L * 2048L);
            if (l == null) return null;
            javafx.scene.image.Image img = l.image();
            chatImages.put(assetId, img);
            return img;
        } catch (IOException ex) {
            return null;
        }
    }

    /** Janela com a imagem do chat em tamanho cheio (cabe na tela; maior que ela, rola). */
    private void openChatImage(String assetId) {
        javafx.scene.image.Image img = chatImageOf(assetId);
        if (img == null) return;
        javafx.scene.image.ImageView view = new javafx.scene.image.ImageView(img);
        view.setPreserveRatio(true);
        javafx.geometry.Rectangle2D screen = javafx.stage.Screen.getPrimary().getVisualBounds();
        double maxW = screen.getWidth() * 0.85;
        double maxH = screen.getHeight() * 0.85;
        double scale = Math.min(1, Math.min(maxW / Math.max(1, img.getWidth()), maxH / Math.max(1, img.getHeight())));
        view.setFitWidth(img.getWidth() * scale);
        view.setFitHeight(img.getHeight() * scale);
        javafx.scene.control.ScrollPane pane = new javafx.scene.control.ScrollPane(new StackPane(view));
        pane.setFitToWidth(true);
        pane.setFitToHeight(true);
        Stage win = new Stage();
        win.initOwner(stage);
        win.setTitle("Imagem do chat");
        win.setScene(new Scene(pane, img.getWidth() * scale + 4, img.getHeight() * scale + 4));
        win.getScene().setOnKeyPressed(k -> {
            if (k.getCode() == javafx.scene.input.KeyCode.ESCAPE) win.close();
        });
        win.show();
    }

    private void saveChatImage(String assetId) {
        if (assetId == null || !imageAssetService.exists(assetId)) return;
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Salvar imagem");
        String ext = assetId.substring(assetId.lastIndexOf('.'));
        chooser.setInitialFileName("imagem-chat" + ext);
        File file = chooser.showSaveDialog(stage);
        if (file == null) return;
        try {
            java.nio.file.Files.write(file.toPath(), imageAssetService.readBytes(assetId));
        } catch (IOException ex) {
            showError("Não deu pra salvar: " + ex.getMessage());
        }
    }

    private Button quickRollButton(String label, String expression) {
        Button b = new Button(label);
        b.getStyleClass().addAll("chip", "chip-dice");
        b.setOnAction(e -> onRollDice(expression));
        String die = expression.substring(expression.indexOf('d'));
        javafx.scene.control.ContextMenu many = new javafx.scene.control.ContextMenu();
        for (int n = 2; n <= 10; n++) {
            javafx.scene.control.MenuItem item = new javafx.scene.control.MenuItem("Rolar " + n + die);
            String expr = n + die;
            item.setOnAction(e -> onRollDice(expr));
            many.getItems().add(item);
        }
        b.setContextMenu(many);
        b.setTooltip(new Tooltip("Clique: rola 1" + die + "\nBotão direito: rolar vários"));
        return b;
    }

    /** "" (ou so espaco) vira null -- pros campos de senha opcionais da
     * aba Rede: campo vazio = sem senha nenhuma, igual sempre foi. */
    static String blankToNull(String text) {
        return (text == null || text.isBlank()) ? null : text;
    }

    Label sectionLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("label-section");
        return label;
    }

    // ==================================================================
    // Acoes - cenas (mapas) da mesa
    // ==================================================================

    private void onNewScene() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Escolher imagem da nova cena");
        chooser.getExtensionFilters().add(com.vttcaseiro.view.ImageFiles.filter());
        File file = com.vttcaseiro.view.ImagePicker.open(chooser, null);
        if (file == null) {
            return;
        }

        TextInputDialog nameDialog = new TextInputDialog(file.getName().replaceAll("\\.[a-zA-Z0-9]+$", ""));
        nameDialog.setTitle("Nome da cena");
        nameDialog.setHeaderText(null);
        nameDialog.setContentText("Nome:");
        Optional<String> name = nameDialog.showAndWait();
        if (name.isEmpty()) {
            return;
        }

        SceneModel newScene = new SceneModel();
        gridDefaults().applyTo(newScene.getGrid());
        newScene.setBackgroundImagePath(file.getAbsolutePath());
        Optional<String> bgAsset = importIntoAssetStoreOrWarn(file);
        if (bgAsset.isPresent()) {
            newScene.setBackgroundImageAssetId(bgAsset.get());
        } else {
            newScene.setBackgroundImageData(encodeImageOrWarn(file.getAbsolutePath()));
        }
        try {
            String savedAs = mesaService.createMap(newScene, name.get());
            sceneService.replaceScene(newScene);
            networkService.sendSceneOpen(newScene, savedAs);
            currentMapName = savedAs;
            groupMapName = savedAs;
            sideViewing = false;
            if (currentSceneLabel != null) currentSceneLabel.setText("Cena atual: " + savedAs);
            refreshMapList();
            logEntries.add(LogEntry.system("Cena criada: " + newScene.getName()));
        } catch (IllegalArgumentException | IOException ex) {
            showError("Não foi possível salvar a cena: " + ex.getMessage());
        }
    }

    /**
     * "Nova cena": tres caminhos lado a lado -- uma imagem do computador, um gerador (a masmorra daqui, o Azgaar, o
     * Watabou) ou importar um mapa pronto de outro programa.
     */
    void showNewSceneChooser() {
        javafx.scene.control.Dialog<Void> dialog = new javafx.scene.control.Dialog<>();
        dialog.initOwner(stage);
        dialog.setTitle("Nova cena");
        dialog.setHeaderText("Como você quer criar a cena?");
        dialog.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CANCEL);
        Runnable close = () -> {
            dialog.setResult(null);
            dialog.close();
        };
        java.util.function.BiFunction<String, Runnable, Button> option = (text, action) -> {
            Button b = new Button(text);
            b.setMaxWidth(Double.MAX_VALUE);
            b.setWrapText(true);
            b.setAlignment(Pos.CENTER_LEFT);
            b.setOnAction(e -> {
                close.run();
                Platform.runLater(() -> {
                    try {
                        action.run();
                    } catch (RuntimeException ex) {
                        showError("Não foi possível criar a cena: " + ex.getMessage());
                    }
                });
            });
            return b;
        };
        java.util.function.Function<IoAction, Runnable> io = a -> () -> {
            try {
                a.run();
            } catch (IOException ex) {
                showError("Não foi possível importar o mapa: " + ex.getMessage());
            }
        };

        Button image = option.apply("Escolher imagem do computador...", this::onNewScene);
        image.getStyleClass().add("button-primary");
        VBox imageCol = newSceneColumn("image", "Por uma imagem",
                "Qualquer mapa em imagem (PNG, JPG, WebP...). A grade você ajusta depois em Configurar cena.", image);

        Button donjon = option.apply("Masmorra aqui no programa (estilo donjon, 5.5e)...", io.apply(this::generateDungeon));
        donjon.getStyleClass().add("button-primary");
        Button city = option.apply("Cidade ou vila aqui no programa (estilo Watabou)...", io.apply(this::generateCity));
        city.getStyleClass().add("button-primary");
        boolean azgaarHere = com.vttcaseiro.importer.AzgaarGenerator.offline();
        VBox genCol = newSceneColumn("map", "Geradores",
                "Masmorra e cidade saem prontas, aqui mesmo. O Azgaar " + (azgaarHere ? "vem com o programa (funciona sem "
                        + "internet)" : "abre o site") + ": ao salvar o mundo, o programa oferece importar. Os do Watabou abrem "
                        + "o site dele: lá você exporta e depois usa \"Importar\".",
                donjon, city,
                option.apply("Mundo no Azgaar" + (azgaarHere ? " (sem internet)" : " (abre o site)") + "...",
                        io.apply(azgaarUi::openAzgaarGenerator)),
                option.apply("Cidade no site do Watabou", () -> getHostServices().showDocument(watabouUrl("city-generator"))),
                option.apply("Vila no site do Watabou", () -> getHostServices().showDocument(watabouUrl("village-generator"))),
                option.apply("Masmorra no site do Watabou (One Page Dungeon)",
                        () -> getHostServices().showDocument(watabouUrl("one-page-dungeon"))));

        VBox importCol = newSceneColumn("upload", "Importar",
                "Mapa feito em outro programa ou exportado de um gerador.",
                option.apply("Mundo do Azgaar (.map ou JSON \"Full\"): reinos, cidades e pins", io.apply(azgaarUi::importAzgaarMap)),
                option.apply("Masmorra do One Page Dungeon (.json): paredes e portas", io.apply(this::importWatabouDungeon)),
                option.apply("Dungeondraft / Universal VTT (.dd2vtt, .uvtt): paredes, portas e luzes", io.apply(this::importUniversalVtt)),
                option.apply("Cidade, vila ou caverna do Watabou (imagem)", io.apply(() -> importGeneratorImage(false))),
                option.apply("Mundo do Azgaar só como imagem (+ JSON opcional)", io.apply(() -> importGeneratorImage(true))));

        HBox cols = new HBox(14, imageCol, genCol, importCol);
        for (VBox c : List.of(imageCol, genCol, importCol)) {
            HBox.setHgrow(c, Priority.ALWAYS);
            c.setPrefWidth(250);
        }
        cols.setPrefWidth(800);
        dialog.getDialogPane().setContent(cols);
        dialog.showAndWait();
    }

    @FunctionalInterface
    private interface IoAction {
        void run() throws IOException;
    }

    private static VBox newSceneColumn(String icon, String title, String text, Button... options) {
        Label t = new Label(title, com.vttcaseiro.view.Icons.icon(icon, 18));
        t.getStyleClass().add("label-title");
        t.setStyle("-fx-font-size: 16px;");
        Label d = new Label(text);
        d.getStyleClass().add("label-muted");
        d.setWrapText(true);
        d.setMinHeight(Region.USE_PREF_SIZE);
        VBox col = new VBox(8, t, d);
        col.getChildren().addAll(options);
        col.setPadding(new Insets(10));
        col.getStyleClass().add("new-scene-column");
        col.setStyle("-fx-border-color: -fx-box-border; -fx-border-radius: 8; -fx-background-radius: 8;");
        return col;
    }

    /** Gerador do Watabou com uma semente sorteada (cada clique, um lugar novo). */
    private static String watabouUrl(String generator) {
        return "https://watabou.github.io/" + generator + "/?seed=" + (1 + new java.util.Random().nextInt(999_999_999));
    }

    /** Mapa do Dungeondraft (ou outro editor) no formato Universal VTT: imagem + grade + paredes + portas + luzes. */
    private void importUniversalVtt() throws IOException {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Mapa Universal VTT (Dungeondraft)");
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("Universal VTT", "*.dd2vtt", "*.uvtt", "*.df2vtt", "*.json"),
                new FileChooser.ExtensionFilter("Todos", "*.*"));
        File file = chooser.showOpenDialog(stage);
        if (file == null) return;
        if (file.length() > 200L * 1024 * 1024) throw new IOException("Arquivo grande demais (mais de 200 MB).");
        com.vttcaseiro.importer.UniversalVtt.Result m =
                com.vttcaseiro.importer.UniversalVtt.parse(java.nio.file.Files.readString(file.toPath()));
        String base = file.getName().replaceFirst("\\.[^.]+$", "");
        Optional<String> name = askSceneName(base);
        if (name.isEmpty()) return;
        SceneModel scene = new SceneModel();
        scene.setBackgroundImageAssetId(mesaRepository.getImageAssetStore().store(m.image(), "mapa" + m.extension()));
        scene.getGrid().setCellSize(m.cellPx());
        scene.getGrid().setFeetPerCell(5);
        scene.getGrid().setVisible(false); // o Dungeondraft ja desenha a grade (ou nao) na imagem
        scene.setWalls(new java.util.ArrayList<>(m.walls()));
        scene.setLights(new java.util.ArrayList<>(m.lights()));
        scene.setVisionEnabled(!m.walls().isEmpty());
        createImportedScene(scene, name.get(), null, null);
        logEntries.add(LogEntry.system("Mapa Universal VTT importado: " + m.widthCells() + " × " + m.heightCells()
                + " casas, " + (m.walls().size() - m.doors()) + " paredes, " + m.doors() + " portas, "
                + m.lights().size() + " luzes." + (m.walls().isEmpty() ? "" : " Visão ligada.")));
    }

    /** Gerador de cidade/vila proprio (estilo Watabou): pergunta as opcoes e cria a cena com os lugares como pins. */
    private void generateCity() throws IOException {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.initOwner(stage);
        dialog.setTitle("Gerar cidade");
        dialog.setHeaderText("Cidade ou vila com bairros, ruas, muralha e portões.\n"
                + "Praça, templo, castelo, portões, tavernas e lojas viram pins (clique pra ler); o resumo vai pro Diário.");
        TextField nameField = new TextField();
        nameField.setPromptText("vazio = nome sorteado");
        ComboBox<String> size = new ComboBox<>(FXCollections.observableArrayList("Vila", "Cidade pequena", "Cidade", "Cidade grande"));
        size.setValue("Cidade");
        CheckBox walls = new CheckBox("Muralha");
        CheckBox castle = new CheckBox("Castelo");
        CheckBox temple = new CheckBox("Templo");
        CheckBox river = new CheckBox("Rio");
        temple.setSelected(true);
        Runnable bySize = () -> {
            boolean village = "Vila".equals(size.getValue());
            walls.setSelected(!village);
            castle.setSelected(!village && !"Cidade pequena".equals(size.getValue()));
            walls.setDisable(village);
        };
        size.setOnAction(e -> bySize.run());
        bySize.run();
        TextField seedField = new TextField(String.valueOf(new java.util.Random().nextInt(1_000_000)));
        seedField.setPrefColumnCount(8);
        Button reroll = new Button("Sortear");
        reroll.setOnAction(e -> seedField.setText(String.valueOf(new java.util.Random().nextInt(1_000_000))));
        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        grid.addRow(0, new Label("Nome"), nameField);
        grid.addRow(1, new Label("Tamanho"), size);
        grid.add(new HBox(12, walls, castle, temple, river), 1, 2);
        grid.addRow(3, new Label("Semente"), new HBox(6, seedField, reroll));
        Label info = new Label("Mesma semente e mesmas opções = mesma cidade.");
        info.getStyleClass().add("label-muted");
        grid.add(info, 0, 4, 2, 1);
        dialog.getDialogPane().setContent(grid);
        javafx.scene.control.ButtonType go = new javafx.scene.control.ButtonType("Gerar", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(go, javafx.scene.control.ButtonType.CANCEL);
        if (dialog.showAndWait().filter(b -> b == go).isEmpty()) return;
        long seed;
        try {
            seed = Long.parseLong(seedField.getText().strip());
        } catch (NumberFormatException ex) {
            seed = seedField.getText().strip().hashCode();
        }
        var r = com.vttcaseiro.importer.CityGenerator.generate(new com.vttcaseiro.importer.CityGenerator.Options(seed,
                nameField.getText(), size.getItems().indexOf(size.getValue()), walls.isSelected(), castle.isSelected(),
                temple.isSelected(), river.isSelected()));
        Optional<String> name = askSceneName(r.title());
        if (name.isEmpty()) return;
        SceneModel scene = new SceneModel();
        scene.setBackgroundImageAssetId(mesaRepository.getImageAssetStore().store(r.png(), "cidade.png"));
        scene.getGrid().setVisible(false); // mapa de cidade: sem grade de combate
        scene.setPins(new java.util.ArrayList<>(r.pins()));
        createImportedScene(scene, name.get(), r.title(), r.journalText());
        logEntries.add(LogEntry.system("Cidade gerada: " + r.title() + ", cerca de " + r.population() + " habitantes, "
                + r.buildings() + " construções, " + r.pins().size() + " lugares marcados. O resumo foi pro Diário."));
    }

    /** Gerador de masmorra proprio (estilo donjon, regras 2024): pergunta as opcoes e cria a cena pronta. */
    private void generateDungeon() throws IOException {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.initOwner(stage);
        dialog.setTitle("Gerar masmorra");
        dialog.setHeaderText("Masmorra pronta pra jogar: salas, corredores, portas e o conteúdo de cada sala.\n"
                + "Os encontros usam o orçamento de XP do DMG 2024 e os monstros desta mesa.");
        TextField nameField = new TextField();
        nameField.setPromptText("vazio = nome sorteado");
        ComboBox<String> size = new ComboBox<>(FXCollections.observableArrayList("Pequena", "Média", "Grande", "Enorme"));
        size.setValue("Média");
        ComboBox<String> roomSize = new ComboBox<>(FXCollections.observableArrayList("Pequenas", "Médias", "Grandes"));
        roomSize.setValue("Médias");
        javafx.scene.control.Spinner<Integer> level = new javafx.scene.control.Spinner<>(1, 20, Math.max(1, Math.min(20, (int) AppSettings.getDouble("masmorra.nivel", 3))));
        level.setEditable(true);
        javafx.scene.control.Spinner<Integer> party = new javafx.scene.control.Spinner<>(1, 10, Math.max(1, Math.min(10, (int) AppSettings.getDouble("masmorra.grupo", 4))));
        party.setEditable(true);
        ComboBox<String> difficulty = new ComboBox<>(FXCollections.observableArrayList("Low", "Moderate", "High"));
        difficulty.setValue(AppSettings.getString("masmorra.dificuldade", "Moderate"));
        CheckBox traps = new CheckBox("Armadilhas");
        traps.setSelected(true);
        // monstros da mesa (nome, CR, tipo) -- le os arquivos uma vez so
        List<com.vttcaseiro.importer.DungeonGenerator.Monster> monsters = new ArrayList<>();
        java.util.TreeSet<String> types = new java.util.TreeSet<>();
        for (String n : mobService.list()) {
            try {
                com.vttcaseiro.mob.MobSheet m = mesaRepository.loadMob(n);
                String type = m.getCreatureType() == null ? "" : m.getCreatureType().strip();
                String mainType = type.replaceAll("\\s*\\(.*", "").strip();
                monsters.add(new com.vttcaseiro.importer.DungeonGenerator.Monster(m.getName(), m.getChallengeRating(), mainType));
                if (!mainType.isEmpty()) types.add(mainType);
            } catch (IOException | RuntimeException ex) {
                // ficha de monstro com problema: fica de fora do sorteio
            }
        }
        ComboBox<String> type = new ComboBox<>();
        type.getItems().add("Qualquer");
        type.getItems().addAll(types);
        type.setValue("Qualquer");
        TextField seedField = new TextField(String.valueOf(new java.util.Random().nextInt(1_000_000)));
        seedField.setPrefColumnCount(8);
        Button reroll = new Button("Sortear");
        reroll.setOnAction(e -> seedField.setText(String.valueOf(new java.util.Random().nextInt(1_000_000))));
        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        grid.addRow(0, new Label("Nome"), nameField);
        grid.addRow(1, new Label("Tamanho"), size);
        grid.addRow(2, new Label("Salas"), roomSize);
        grid.addRow(3, new Label("Nível do grupo"), level);
        grid.addRow(4, new Label("Personagens"), party);
        grid.addRow(5, new Label("Dificuldade"), difficulty);
        grid.addRow(6, new Label("Tipo de criatura"), type);
        grid.add(traps, 1, 7);
        grid.addRow(8, new Label("Semente"), new HBox(6, seedField, reroll));
        Label info = new Label(monsters.isEmpty()
                ? "Esta mesa não tem monstros: as salas dizem o orçamento de XP, mas sem nomes. Carregue o bestiário antes, se quiser."
                : monsters.size() + " monstro(s) da mesa entram no sorteio. Mesma semente = mesma masmorra.");
        info.setWrapText(true);
        info.getStyleClass().add("label-muted");
        grid.add(info, 0, 9, 2, 1);
        grid.setPrefWidth(440);
        dialog.getDialogPane().setContent(grid);
        javafx.scene.control.ButtonType go = new javafx.scene.control.ButtonType("Gerar", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(go, javafx.scene.control.ButtonType.CANCEL);
        if (dialog.showAndWait().filter(b -> b == go).isEmpty()) return;
        long seed;
        try {
            seed = Long.parseLong(seedField.getText().strip());
        } catch (NumberFormatException ex) {
            seed = seedField.getText().strip().hashCode();
        }
        AppSettings.setDouble("masmorra.nivel", level.getValue());
        AppSettings.setDouble("masmorra.grupo", party.getValue());
        AppSettings.setString("masmorra.dificuldade", difficulty.getValue());
        int[] p = com.vttcaseiro.importer.DungeonGenerator.preset(size.getValue(), roomSize.getValue());
        var options = new com.vttcaseiro.importer.DungeonGenerator.Options(seed, p[0], p[1], p[2], p[3], p[4],
                level.getValue(), party.getValue(), difficulty.getValue(), traps.isSelected(),
                "Qualquer".equals(type.getValue()) ? null : type.getValue(), nameField.getText());
        var generated = com.vttcaseiro.importer.DungeonGenerator.generate(options, monsters);
        com.vttcaseiro.importer.WatabouDungeon.Result d = com.vttcaseiro.importer.WatabouDungeon.parse(generated.json());
        Optional<String> name = askSceneName(d.title());
        if (name.isEmpty()) return;
        SceneModel scene = new SceneModel();
        scene.setBackgroundImageAssetId(mesaRepository.getImageAssetStore().store(d.png(), "masmorra.png"));
        scene.getGrid().setCellSize(d.cellPx());
        scene.getGrid().setFeetPerCell(5);
        scene.getGrid().setVisible(false); // a grade ja esta desenhada na imagem
        scene.setWalls(new java.util.ArrayList<>(d.walls()));
        scene.setPins(new java.util.ArrayList<>(d.pins()));
        scene.setVisionEnabled(true);
        createImportedScene(scene, name.get(), d.title(), d.journalText().isBlank() ? null : d.journalText());
        logEntries.add(LogEntry.system("Masmorra gerada: " + generated.rooms() + " salas, " + generated.encounters()
                + " encontros, " + generated.traps() + " armadilhas, " + d.doors() + " portas. Visão ligada; o que tem em "
                + "cada sala foi pro Diário e virou pin oculto (só você vê; clique pra ler)."));
    }

    private void importWatabouDungeon() throws IOException {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("JSON da masmorra (One Page Dungeon)");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON", "*.json"));
        File file = chooser.showOpenDialog(stage);
        if (file == null) return;
        com.vttcaseiro.importer.WatabouDungeon.Result d =
                com.vttcaseiro.importer.WatabouDungeon.parse(java.nio.file.Files.readString(file.toPath()));
        Optional<String> name = askSceneName(d.title());
        if (name.isEmpty()) return;
        SceneModel scene = new SceneModel();
        scene.setBackgroundImageAssetId(mesaRepository.getImageAssetStore().store(d.png(), "masmorra.png"));
        scene.getGrid().setCellSize(d.cellPx());
        scene.getGrid().setFeetPerCell(5);
        scene.getGrid().setVisible(false); // a grade ja esta desenhada na imagem
        scene.setWalls(new java.util.ArrayList<>(d.walls()));
        scene.setPins(new java.util.ArrayList<>(d.pins()));
        scene.setVisionEnabled(true);
        String journal = d.journalText().isBlank() ? null : d.journalText();
        createImportedScene(scene, name.get(), journal == null ? null : d.title(), journal);
        logEntries.add(LogEntry.system("Masmorra importada: " + d.rooms() + " salas, " + d.doors() + " portas, "
                + d.walls().size() + " paredes. Visão ligada; as notas foram pro Diário e viraram pins ocultos (clique pra ler)."));
    }

    private void importGeneratorImage(boolean azgaar) throws IOException {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(azgaar ? "Imagem do mundo (Azgaar)" : "Imagem do mapa (Watabou)");
        chooser.getExtensionFilters().add(com.vttcaseiro.view.ImageFiles.filter());
        File file = com.vttcaseiro.view.ImagePicker.open(chooser, stage);
        if (file == null) return;
        com.vttcaseiro.importer.MapImageFit.Fitted img = com.vttcaseiro.importer.MapImageFit.fit(
                java.nio.file.Files.readAllBytes(file.toPath()), file.getName());
        com.vttcaseiro.importer.AzgaarWorld.Result world = null;
        boolean labels = false;
        if (azgaar) {
            Alert ask = new Alert(Alert.AlertType.CONFIRMATION, "Tem o JSON do mesmo mundo (Export > JSON > Full)? "
                    + "Com ele, os reinos e as maiores cidades vão pro Diário, e as cidades podem virar pins clicáveis no mapa "
                    + "(cada pin abre o gerador de cidade do Watabou e pode ligar o mapa da cidade).",
                    new javafx.scene.control.ButtonType("Só o Diário"), new javafx.scene.control.ButtonType("Cidades como pins"),
                    javafx.scene.control.ButtonType.NO);
            ask.initOwner(stage);
            ask.setHeaderText("Cidades do Azgaar (opcional)");
            Optional<javafx.scene.control.ButtonType> b = ask.showAndWait();
            if (b.isPresent() && b.get() != javafx.scene.control.ButtonType.NO) {
                labels = b.get().getText().startsWith("Cidades");
                FileChooser jc = new FileChooser();
                jc.setTitle("JSON do mundo (Azgaar, Full)");
                jc.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON", "*.json"));
                File jf = jc.showOpenDialog(stage);
                if (jf != null) world = com.vttcaseiro.importer.AzgaarWorld.parse(java.nio.file.Files.readString(jf.toPath()));
            }
        }
        String suggested = world != null ? world.mapName() : file.getName().replaceAll("\\.[a-zA-Z0-9]+$", "");
        Optional<String> name = askSceneName(suggested);
        if (name.isEmpty()) return;
        SceneModel scene = new SceneModel();
        scene.setBackgroundImageAssetId(mesaRepository.getImageAssetStore().store(img.bytes(), "mapa" + img.extension()));
        if (azgaar) {
            scene.getGrid().setVisible(false);
            scene.getGrid().setFeetPerCell(5280); // 1 celula ~ 1 milha: a regua vira distancia de viagem
        } else {
            gridDefaults().applyTo(scene.getGrid());
        }
        if (world != null && labels) {
            scene.setPins(world.pins(img.width(), img.height(), 60));
        }
        createImportedScene(scene, name.get(), world == null ? null : world.mapName(), world == null ? null : world.journalText());
        if (img.changed()) {
            logEntries.add(LogEntry.system("Imagem reduzida pra caber na mesa (" + img.width() + "x" + img.height() + ")."));
        }
    }

    Optional<String> askSceneName(String suggested) {
        TextInputDialog nameDialog = new TextInputDialog(suggested);
        nameDialog.initOwner(stage);
        nameDialog.setTitle("Nome da cena");
        nameDialog.setHeaderText(null);
        nameDialog.setContentText("Nome:");
        return nameDialog.showAndWait().map(String::strip).filter(s -> !s.isEmpty());
    }

    void createImportedScene(SceneModel scene, String name, String journalTitle, String journalText)
            throws IOException {
        String file = mesaService.createMap(scene, name);
        sceneService.replaceScene(scene);
        networkService.sendSceneOpen(scene, file);
        currentMapName = file;
        groupMapName = file;
        sideViewing = false;
        refreshMapList();
        logEntries.add(LogEntry.system("Cena criada: " + scene.getName()));
        if (journalText != null && !journalText.isBlank()) {
            List<com.vttcaseiro.model.Handout> all = handoutStore.load();
            all.add(new com.vttcaseiro.model.Handout(journalTitle == null ? name : journalTitle, journalText));
            handoutStore.save(all);
            journalUi.refreshJournal();
        }
    }

    /** Toca a musica e o ambiente guardados pra cena (sem recomecar o que ja esta tocando). */
    private void playSceneMusic(String scene) {
        if (sceneMusic == null || soundIndex == null || scene == null) return;
        com.vttcaseiro.library.SceneMusic.Pick p = sceneMusic.get(scene);
        if (p.isEmpty()) return;
        List<com.vttcaseiro.model.SoundEntry> all = soundIndex.load();
        String[][] wanted = {{com.vttcaseiro.model.AudioCommand.MUSIC, p.music()}, {com.vttcaseiro.model.AudioCommand.AMBIENT, p.ambient()}};
        for (String[] w : wanted) {
            if (w[1] == null) continue;
            all.stream().filter(x -> w[1].equals(x.getId())).findFirst().ifPresent(se -> {
                if (se.getName().equals(soundPlayer.nowPlaying(w[0]))) return; // ja esta tocando
                gmAudio(com.vttcaseiro.model.AudioCommand.play(w[0], se.getId(), se.getName()));
            });
        }
    }

    /** Notas do mestre da cena aberta (so neste computador; trocam junto com a cena). */
    private javafx.scene.Node buildSceneNotes() {
        javafx.scene.control.TextArea area = new javafx.scene.control.TextArea();
        area.setWrapText(true);
        area.setPrefRowCount(5);
        area.setPromptText("O que acontece aqui, segredos, falas dos PdMs... Só você vê.");
        area.getStyleClass().add(I18n.SKIP);
        String[] shownFor = {null};
        // as notas de qual mesa estao na caixa: trocando de mesa, o que foi digitado vai pra mesa antiga, nao pra nova
        com.vttcaseiro.library.SceneNotes[] shownNotes = {null};
        boolean[] loading = {false};
        boolean[] dirty = {false};
        Runnable flush = () -> {
            if (dirty[0] && shownNotes[0] != null && shownFor[0] != null) shownNotes[0].set(shownFor[0], area.getText());
            dirty[0] = false;
        };
        javafx.animation.PauseTransition autosave = new javafx.animation.PauseTransition(javafx.util.Duration.millis(800));
        autosave.setOnFinished(e -> flush.run());
        area.textProperty().addListener((o, a, b) -> {
            if (loading[0]) return;
            dirty[0] = true;
            autosave.playFromStart(); // grava sozinho logo depois de parar de digitar
        });
        area.focusedProperty().addListener((o, a, focused) -> {
            if (!focused) flush.run();
        });
        Label hint = new Label("Fica só neste computador (nunca vai pros jogadores) e troca junto com a cena aberta.");
        hint.getStyleClass().add("label-muted");
        hint.setWrapText(true);
        // som da cena: comeca sozinho quando o mestre abre a cena
        ComboBox<com.vttcaseiro.model.SoundEntry> musicPick = new ComboBox<>();
        ComboBox<com.vttcaseiro.model.SoundEntry> ambientPick = new ComboBox<>();
        boolean[] filling = {false};
        com.vttcaseiro.model.SoundEntry none = new com.vttcaseiro.model.SoundEntry(null, "(não muda)");
        Runnable fillPicks = () -> {
            filling[0] = true;
            List<com.vttcaseiro.model.SoundEntry> all = new ArrayList<>();
            all.add(none);
            if (soundIndex != null) all.addAll(soundIndex.load());
            com.vttcaseiro.library.SceneMusic.Pick p = sceneMusic == null ? new com.vttcaseiro.library.SceneMusic.Pick(null, null)
                    : sceneMusic.get(currentMapName);
            for (ComboBox<com.vttcaseiro.model.SoundEntry> c : List.of(musicPick, ambientPick)) {
                c.getItems().setAll(all);
                String want = c == musicPick ? p.music() : p.ambient();
                c.setValue(all.stream().filter(x -> want != null && want.equals(x.getId())).findFirst().orElse(none));
            }
            filling[0] = false;
        };
        for (ComboBox<com.vttcaseiro.model.SoundEntry> c : List.of(musicPick, ambientPick)) {
            c.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(c, Priority.ALWAYS);
            c.setOnShowing(e -> fillPicks.run());
            c.setOnAction(e -> {
                if (filling[0] || sceneMusic == null || currentMapName == null) return;
                com.vttcaseiro.model.SoundEntry m = musicPick.getValue();
                com.vttcaseiro.model.SoundEntry a = ambientPick.getValue();
                sceneMusic.set(currentMapName, new com.vttcaseiro.library.SceneMusic.Pick(
                        m == null ? null : m.getId(), a == null ? null : a.getId()));
            });
        }
        Label musicLabel = new Label("Música");
        Label ambientLabel = new Label("Ambiente");
        musicLabel.setMinWidth(64);
        ambientLabel.setMinWidth(64);
        Label musicHint = new Label("Começam sozinhas, pra todos, quando você abre esta cena (sons da aba Som).");
        musicHint.getStyleClass().add("label-muted");
        musicHint.setWrapText(true);
        VBox box = new VBox(6, sectionLabel("Notas do mestre desta cena"), area, hint, sectionLabel("Som desta cena"),
                new HBox(6, musicLabel, musicPick), new HBox(6, ambientLabel, ambientPick), musicHint);
        sceneNotesReload = () -> {
            flush.run();
            boolean gm = networkService.isGm() && !visiting;
            box.setVisible(gm);
            box.setManaged(gm);
            String key = currentMapName;
            boolean changed = key == null ? shownFor[0] != null : !key.equals(shownFor[0]);
            shownFor[0] = key;
            shownNotes[0] = sceneNotes;
            loading[0] = true;
            area.setText(sceneNotes == null || key == null ? "" : sceneNotes.get(key));
            loading[0] = false;
            dirty[0] = false;
            fillPicks.run();
            if (changed && gm) playSceneMusic(key);
            if (changed && gm && !area.getText().isBlank()) {
                String first = area.getText().strip();
                if (first.length() > 160) first = first.substring(0, 160) + "...";
                logEntries.add(LogEntry.system("Notas desta cena (só você vê): " + first));
            }
        };
        currentSceneLabel.textProperty().addListener((o, a, b) -> sceneNotesReload.run());
        networkService.statusProperty().addListener((o, a, b) -> Platform.runLater(sceneNotesReload));
        sceneNotesReload.run();
        return box;
    }

    /** Fila de cenas preparadas: a ordem da sessao, com "próxima cena" num clique. */
    private javafx.scene.Node buildSceneQueue() {
        currentSceneLabel = new Label();
        currentSceneLabel.getStyleClass().add("label-muted");
        ListView<String> queue = new ListView<>();
        queue.setPrefHeight(120);
        queue.setPlaceholder(emptyHint("Fila vazia: selecione uma cena acima e \"Por na fila\"."));
        Runnable reload = () -> {
            queue.getItems().setAll(sceneQueueStore.load());
            prefetchNextScene();
            refreshSceneStrip();
            currentSceneLabel.setText("Cena atual: " + (currentMapName != null ? currentMapName
                    : sceneService.getScene().getName()));
        };
        reload.run();
        Button enqueue = new Button("Por na fila");
        enqueue.setOnAction(e -> {
            SceneEntry entry = selectedSceneEntry();
            if (entry == null || entry.folder()) return;
            String sel = entry.name();
            List<String> q = sceneQueueStore.load();
            q.add(sel);
            sceneQueueStore.save(q);
            reload.run();
        });
        Button up = new Button("Subir");
        Button down = new Button("Descer");
        for (Button b : List.of(up, down)) {
            b.setOnAction(e -> {
                int i = queue.getSelectionModel().getSelectedIndex();
                int j = i + (b == up ? -1 : 1);
                List<String> q = sceneQueueStore.load();
                if (i < 0 || j < 0 || j >= q.size()) return;
                java.util.Collections.swap(q, i, j);
                sceneQueueStore.save(q);
                reload.run();
                queue.getSelectionModel().select(j);
            });
        }
        Button removeQ = new Button("Tirar");
        removeQ.setOnAction(e -> {
            int i = queue.getSelectionModel().getSelectedIndex();
            List<String> q = sceneQueueStore.load();
            if (i < 0 || i >= q.size()) return;
            q.remove(i);
            sceneQueueStore.save(q);
            reload.run();
        });
        Button open = new Button("Abrir pra todos");
        open.setOnAction(e -> {
            String sel = queue.getSelectionModel().getSelectedItem();
            if (sel != null) onOpenMapFromMesa(sel);
            reload.run();
        });
        queue.setOnMouseClicked(e -> {
            String sel = queue.getSelectionModel().getSelectedItem();
            if (e.getClickCount() == 2 && sel != null) {
                onOpenMapFromMesa(sel);
                reload.run();
            }
        });
        Button next = new Button("Próxima cena  \u25B6");
        next.setTooltip(new Tooltip("Abre pra todos a cena seguinte da fila (a atual é salva antes)."));
        next.setOnAction(e -> {
            List<String> q = sceneQueueStore.load();
            java.util.Optional<String> nextScene = com.vttcaseiro.service.SceneQueue.next(q, currentMapName);
            if (nextScene.isEmpty()) {
                logEntries.add(LogEntry.system(q.isEmpty() ? "A fila de cenas está vazia." : "Fim da fila de cenas."));
                return;
            }
            onOpenMapFromMesa(nextScene.get());
            reload.run();
            queue.getSelectionModel().select(nextScene.get());
        });
        // fila compacta: icones (o nome fica na dica); "proxima" tambem esta na barra de cima
        Object[][] icons = {{next, "next"}, {open, "send"}, {enqueue, "add"}, {up, "upload"}, {down, "download"},
                {removeQ, "trash"}};
        for (Object[] it : icons) {
            Button b = (Button) it[0];
            String text = b.getText().replace("▶", "").strip();
            if (b.getTooltip() == null) b.setTooltip(new Tooltip(text));
            else b.getTooltip().setText(text + ": " + b.getTooltip().getText());
            b.setGraphic(com.vttcaseiro.view.Icons.icon((String) it[1], 14));
            b.setContentDisplay(javafx.scene.control.ContentDisplay.GRAPHIC_ONLY);
            b.getStyleClass().add("panel-icon-button");
        }
        VBox box = new VBox(6, sectionLabel("Fila de cenas da sessão"), queue, new HBox(4, next, open, enqueue, up, down, removeQ));
        return box;
    }

    // ---------------- alinhar a grade com o desenho do mapa

    /** Liga a ferramenta: o proximo retangulo arrastado no mapa mede a grade desenhada na imagem. */
    void startGridAlign() {
        if (!masterOnly("alinha a grade")) return;
        if (sceneService.getScene().getGrid().isHex() || sceneService.getScene().getGrid().isGridless()) {
            showError("Alinhar com o desenho só na grade quadrada.");
            return;
        }
        if (sceneService.getScene().getBackgroundImageAssetId() == null || sceneService.getViewFloor() != 0) {
            showError("Precisa de uma imagem de mapa (no andar de baixo) pra alinhar a grade com ela.");
            return;
        }
        mapView.setWallTool(MapView.TOOL_GRID_ALIGN);
        logEntries.add(LogEntry.system("Alinhar a grade: arraste um retângulo por cima de algumas casas desenhadas no mapa "
                + "(quanto mais casas, mais certo), de canto a canto das linhas."));
        stage.toFront();
    }

    /** Retangulo arrastado: pergunta quantas casas ele cobre, mede, corta a borda da imagem e acerta o tamanho da casa. */
    private void onGridArea(double x, double y, double w, double h) {
        mapView.setWallTool(null);
        SceneModel scene = sceneService.getScene();
        String asset = scene.getBackgroundImageAssetId();
        if (asset == null || !networkService.isGm() && networkService.isConnected()) return;
        double cell = scene.getGrid().getCellSize();
        javafx.scene.control.Spinner<Integer> across = new javafx.scene.control.Spinner<>(1, 200,
                com.vttcaseiro.service.GridAlign.guessCells(w, cell));
        javafx.scene.control.Spinner<Integer> down = new javafx.scene.control.Spinner<>(1, 200,
                com.vttcaseiro.service.GridAlign.guessCells(h, cell));
        across.setEditable(true);
        down.setEditable(true);
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle("Alinhar a grade");
        dialog.setHeaderText("Quantas casas do desenho o retângulo cobre?");
        Label hint = new Label("A grade da mesa passa a ter o tamanho das casas do desenho. Se a grade do desenho não "
                + "começa no canto da imagem, corto a sobra da borda de cima e da esquerda (Ctrl+Z desfaz). "
                + "Paredes e tokens que já estão no mapa não andam junto.");
        hint.setWrapText(true);
        hint.setMaxWidth(360);
        hint.getStyleClass().add("label-muted");
        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        grid.addRow(0, new Label("Casas de largura"), across);
        grid.addRow(1, new Label("Casas de altura"), down);
        grid.add(hint, 0, 2, 2, 1);
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        if (dialog.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return;
        across.increment(0);
        down.increment(0);
        try {
            byte[] bytes = imageAssetService.readBytes(asset);
            java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(bytes));
            if (img == null) throw new IOException("não consegui abrir a imagem do mapa");
            double imagePerMap = img.getWidth() / Math.max(1, mapView.mapWidth());
            com.vttcaseiro.service.GridAlign.Result r = com.vttcaseiro.service.GridAlign.compute(x, y, w, h,
                    across.getValue(), down.getValue(), imagePerMap);
            String newAsset = asset;
            double newCell = r.cellPx();
            boolean gif = asset.toLowerCase().endsWith(".gif");
            if (r.needsCrop() && !gif) {
                com.vttcaseiro.importer.MapImageFit.Fitted cut = com.vttcaseiro.importer.MapImageFit.crop(bytes, asset,
                        r.cropLeft(), r.cropTop());
                newCell *= cut.width() / (double) (img.getWidth() - r.cropLeft()); // se precisou reduzir pra caber
                newAsset = mesaRepository.getImageAssetStore().store(cut.bytes(), "mapa" + cut.extension());
            }
            applyGridAlign(scene, newAsset, newCell, 0, 0);
            String oldAsset = asset;
            double oldCell = cell;
            int oldW = scene.getGrid().getMapWidthCells(), oldH = scene.getGrid().getMapHeightCells();
            pushUndo(new UndoAction("Alinhar a grade", () -> {
                if (sceneService.getScene() == scene) applyGridAlign(scene, oldAsset, oldCell, oldW, oldH);
            }));
            logEntries.add(LogEntry.system("Grade alinhada: casa de " + Math.round(newCell) + " px"
                    + (r.needsCrop() && !gif ? ", borda cortada (" + r.cropLeft() + " px à esquerda, " + r.cropTop() + " em cima)" : "")
                    + (r.needsCrop() && gif ? ". GIF não dá pra cortar: a grade pode ficar um pouco deslocada" : "") + "."));
        } catch (IOException | IllegalArgumentException ex) {
            showError("Não deu pra alinhar a grade: " + ex.getMessage());
        }
    }

    private void applyGridAlign(SceneModel scene, String asset, double cell, int mapW, int mapH) {
        SavedView view = savedView(mapView.mapWidth(), mapView.mapHeight());
        scene.setBackgroundImageAssetId(asset);
        scene.setBackgroundImageData(null);
        scene.setBackgroundImagePath(null);
        scene.getGrid().setMapSizeCells(mapW, mapH);
        scene.getGrid().setCellSize(cell);
        showSameScene(scene, view);
        if (gridSizeField != null) gridSizeField.setText(String.valueOf(Math.round(cell)));
        scheduleSceneAutosave();
        if (networkService.isConnected() && networkService.isGm()) networkService.sendSceneUpdate(scene);
    }

    // ---------------- estatisticas dos dados

    /** Tabela por pessoa (desta sessao e de todo o historico do chat da mesa), com botao de mandar pro chat. */
    void showDiceStats() {
        List<LogEntry> session = new ArrayList<>(logEntries.subList(Math.min(sessionStartIndex, logEntries.size()), logEntries.size()));
        List<LogEntry> history;
        try {
            history = new com.vttcaseiro.library.ChatLogStore(mesaRepository.getRoot()).loadLast(200_000);
        } catch (RuntimeException ex) {
            history = new ArrayList<>(logEntries);
        }
        List<DiceStats.Line> now = DiceStats.of(session);
        List<DiceStats.Line> all = DiceStats.of(history);
        javafx.scene.control.TabPane tabs = new javafx.scene.control.TabPane(
                new javafx.scene.control.Tab("Esta sessão", statsTable(now)),
                new javafx.scene.control.Tab("Todo o histórico", statsTable(all)));
        tabs.setTabClosingPolicy(javafx.scene.control.TabPane.TabClosingPolicy.UNAVAILABLE);
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
        d.initOwner(stage);
        d.setTitle("Estatísticas dos dados");
        d.setHeaderText("Só o d20 (ataques, testes, salvaguardas). Rolagem escondida fica de fora.");
        javafx.scene.control.ButtonType toChat = new javafx.scene.control.ButtonType("Mandar a da sessão pro chat",
                javafx.scene.control.ButtonBar.ButtonData.LEFT);
        d.getDialogPane().getButtonTypes().addAll(toChat, javafx.scene.control.ButtonType.CLOSE);
        d.getDialogPane().setContent(tabs);
        d.getDialogPane().setPrefSize(560, 360);
        d.showAndWait().filter(b -> b == toChat).ifPresent(b -> announce(DiceStats.summary(now, "Dados da sessão")));
    }

    private javafx.scene.Node statsTable(List<DiceStats.Line> lines) {
        javafx.scene.layout.GridPane g = new javafx.scene.layout.GridPane();
        g.setHgap(16);
        g.setVgap(6);
        g.setPadding(new Insets(10));
        String[] head = {"Quem", "Rolagens", "Média", "20 naturais", "1 naturais"};
        for (int c = 0; c < head.length; c++) {
            Label h = new Label(head[c]);
            h.getStyleClass().add("label-section");
            g.add(h, c, 0);
        }
        int row = 1;
        for (DiceStats.Line l : lines) {
            g.addRow(row++, new Label(l.who()), new Label(String.valueOf(l.rolls())),
                    new Label(String.format(java.util.Locale.ROOT, "%.1f", l.average()).replace('.', ',')),
                    new Label(String.valueOf(l.crits())), new Label(String.valueOf(l.fumbles())));
        }
        if (lines.isEmpty()) g.add(emptyHint("Nenhum d20 rolado ainda."), 0, 1, 5, 1);
        return new ScrollPane(g);
    }

    // ---------------- resumo da sessao

    private int sessionStartIndex;

    /** Junta o chat desta sessao num resumo e mostra pra copiar ou guardar em Campanha > Sessoes. */
    void showSessionSummary() {
        List<LogEntry> entries = new ArrayList<>(logEntries.subList(Math.min(sessionStartIndex, logEntries.size()), logEntries.size()));
        String text = SessionSummary.build(entries, java.time.LocalDate.now(),
                networkService.isGm() || !networkService.isConnected());
        javafx.scene.control.TextArea area = new javafx.scene.control.TextArea(text);
        area.setWrapText(true);
        area.setPrefSize(560, 420);
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
        d.initOwner(stage);
        d.setTitle("Resumo da sessão");
        d.setHeaderText("Feito a partir do chat desde que a mesa abriu. Dá pra editar antes de copiar ou guardar.");
        javafx.scene.control.ButtonType copy = new javafx.scene.control.ButtonType("Copiar", javafx.scene.control.ButtonBar.ButtonData.LEFT);
        javafx.scene.control.ButtonType keep = new javafx.scene.control.ButtonType("Guardar em Campanha > Sessões",
                javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        d.getDialogPane().getButtonTypes().add(copy);
        if (editsCampaign()) d.getDialogPane().getButtonTypes().add(keep);
        d.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CLOSE);
        Button copyBtn = (Button) d.getDialogPane().lookupButton(copy);
        copyBtn.addEventFilter(javafx.event.ActionEvent.ACTION, e -> {
            e.consume(); // nao fecha
            javafx.scene.input.ClipboardContent c = new javafx.scene.input.ClipboardContent();
            c.putString(area.getText());
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(c);
            copyBtn.setText("Copiado!");
        });
        d.getDialogPane().setContent(area);
        d.showAndWait().filter(b -> b == keep).ifPresent(b -> {
            com.vttcaseiro.model.Campaign.SessionLog s = new com.vttcaseiro.model.Campaign.SessionLog();
            s.number = campaign.nextSessionNumber();
            s.date = java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            s.summary = area.getText();
            campaign.getSessions().add(s);
            pushCampaign();
            if (campaignView != null && campaignView.isShowing()) campaignView.reload(campaign);
            logEntries.add(LogEntry.system("Resumo guardado como Sessão " + s.number + " em Campanha > Sessões."));
        });
    }

    void gmAudio(com.vttcaseiro.model.AudioCommand cmd) {
        if (com.vttcaseiro.model.AudioCommand.MUSIC.equals(cmd.getChannel())) musicNow = cmd.isStop() || !cmd.loops() ? null : cmd;
        soundUi.playAudio(cmd);
        networkService.sendAudio(cmd);
    }

    /** Aba Som > Dados: estilo, cor, tamanho, onde aparecem, os dos outros e um botao de testar. */
    javafx.scene.Node buildDiceOptions() {
        ComboBox<String> style = new ComboBox<>(FXCollections.observableArrayList("3D", "Chapado"));
        style.setValue("plano".equals(AppSettings.getString("dice.style", "3d")) ? "Chapado" : "3D");
        if (!com.vttcaseiro.view.DiceAnimator.supports3d()) {
            style.setValue("Chapado");
            style.setDisable(true);
            style.setTooltip(new Tooltip("Este computador não desenha 3D: os dados ficam chapados."));
        }
        style.setOnAction(e -> AppSettings.setString("dice.style", "Chapado".equals(style.getValue()) ? "plano" : "3d"));
        ComboBox<String> color = new ComboBox<>();
        String saved = AppSettings.getString("dice.color", "#7A1F1F");
        for (String[] c : DICE_COLORS) {
            color.getItems().add(c[0]);
            if (c[1].equalsIgnoreCase(saved)) color.setValue(c[0]);
        }
        if (color.getValue() == null) color.setValue(DICE_COLORS[0][0]);
        color.setOnAction(e -> {
            for (String[] c : DICE_COLORS) if (c[0].equals(color.getValue())) AppSettings.setString("dice.color", c[1]);
        });
        ComboBox<String> size = new ComboBox<>(FXCollections.observableArrayList("Pequeno", "Médio", "Grande"));
        size.setValue(switch (AppSettings.getString("dice.size", "m")) { case "p" -> "Pequeno"; case "g" -> "Grande"; default -> "Médio"; });
        size.setOnAction(e -> AppSettings.setString("dice.size", switch (size.getValue()) { case "Pequeno" -> "p"; case "Grande" -> "g"; default -> "m"; }));
        ComboBox<String> where = new ComboBox<>(FXCollections.observableArrayList("Rolando pelo mapa", "Embaixo", "No meio"));
        where.setValue(switch (AppSettings.getString("dice.position", "mapa")) {
            case "centro" -> "No meio";
            case "baixo" -> "Embaixo";
            default -> "Rolando pelo mapa";
        });
        where.setOnAction(e -> AppSettings.setString("dice.position", switch (where.getValue()) {
            case "No meio" -> "centro";
            case "Embaixo" -> "baixo";
            default -> "mapa";
        }));
        CheckBox others = new CheckBox("Mostrar também as rolagens dos outros");
        others.setSelected(AppSettings.getBool("dice.others", true));
        others.setOnAction(e -> AppSettings.setBool("dice.others", others.isSelected()));
        Button test = new Button("Testar");
        test.setTooltip(new Tooltip("Rola de mentira (só a animação, nada vai pro chat)"));
        test.setOnAction(e -> {
            int d20 = 1 + java.util.concurrent.ThreadLocalRandom.current().nextInt(20);
            int d6 = 1 + java.util.concurrent.ThreadLocalRandom.current().nextInt(6);
            int d8 = 1 + java.util.concurrent.ThreadLocalRandom.current().nextInt(8);
            boolean was = AppSettings.getBool("dice.animated", true);
            AppSettings.setBool("dice.animated", true);
            animateDice("1d20[" + d20 + "] + 1d6[" + d6 + "] + 1d8[" + d8 + "]", networkService.getPlayerName());
            AppSettings.setBool("dice.animated", was);
        });
        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(8);
        grid.setVgap(6);
        grid.addRow(0, new Label("Estilo"), style);
        grid.addRow(1, new Label("Cor"), color);
        grid.addRow(2, new Label("Tamanho"), size);
        grid.addRow(3, new Label("Onde aparecem"), where);
        Label hint = new Label("\"Rolando pelo mapa\": os dados são jogados pela borda, atravessam o mapa, batem e param. Com a "
                + "ficha na frente, aparecem em fila por cima dela. \"Cor do jogador\": cada um com a sua cor.");
        hint.getStyleClass().add("label-muted");
        hint.setWrapText(true);
        return new VBox(6, grid, others, test, hint);
    }

    /** Esconde/mostra a cena atual dos jogadores (mestre preparando). Manda pra mesa e grava. */
    private void setSceneHidden(boolean hidden) {
        SceneModel scene = sceneService.getScene();
        if (scene.isHiddenFromPlayers() == hidden) return;
        scene.setHiddenFromPlayers(hidden);
        if (networkService.isConnected()) networkService.sendSceneSwitch(scene);
        if (currentMapName != null && savesHere()) {
            try {
                mesaService.saveMap(scene, currentMapName);
            } catch (IOException | IllegalArgumentException ex) {
                showError("Não deu pra salvar a cena: " + ex.getMessage());
            }
        }
        mapHolder.getChildren().setAll(buildMapArea()); // faixa "escondida" aparece/some
        refreshSceneStrip(); // sem aviso no chat: a faixa da cena ja mostra se esta escondida
        shareSceneList(); // a cena some (ou volta) na lista dos jogadores
    }

    /** Abre a cena so pro mestre preparar: os jogadores ficam com o aviso "o mestre esta preparando". */
    private void onOpenMapHidden(String name) {
        openMapFromMesa(name, true);
    }

    /** Abre a cena pra todos (tira a cortina, se a cena estava escondida). */
    private void onOpenMapFromMesa(String name) {
        openMapFromMesa(name, false);
    }

    private void openMapFromMesa(String name, boolean hidden) {
        try {
            // ANTES de ler: se for a propria cena aberta, o que mudou nos ultimos segundos ainda nao esta no disco
            if (!flushSceneAutosave()) {
                showError("A cena aberta não pôde ser salva agora, então não troquei de cena (pra não perder o que mudou). "
                        + "Tente de novo em alguns segundos.");
                return;
            }
            SceneModel loaded = mesaService.loadMap(name);
            if (loaded.isHiddenFromPlayers() != hidden) {
                loaded.setHiddenFromPlayers(hidden);
                mesaService.saveMap(loaded, name);
            }
            if (imageAssetService.migrateInlineImages(loaded)) {
                // Cena salva no formato antigo (imagens em base64 dentro do
                // .json): converte pra assets e regrava, menor e mais rapida.
                mesaService.saveMap(loaded, name);
                logEntries.add(LogEntry.system("Cena \"" + name + "\" convertida pro formato novo de imagens (arquivo menor)."));
            }
            if (mapView.hasPerspective()) endViewAs();
            List<TokenModel> arrived = hidden ? List.of()
                    : com.vttcaseiro.service.PartyArrival.arrivals(sceneService.getScene(), loaded);
            if (!arrived.isEmpty()) {
                loaded.getTokens().addAll(arrived);
                mesaService.saveMap(loaded, name);
            }
            sceneService.replaceScene(loaded);
            networkService.sendSceneOpen(loaded, name);
            if (!arrived.isEmpty()) {
                logEntries.add(LogEntry.system("O grupo chegou na entrada: "
                        + String.join(", ", arrived.stream().map(TokenModel::getName).toList()) + "."));
            }
            currentMapName = name;
            groupMapName = name;
            sideViewing = false;
            if (currentSceneLabel != null) currentSceneLabel.setText("Cena atual: " + name);
            logEntries.add(LogEntry.system("Cena aberta: " + name));
            prefetchNextScene();
        } catch (IOException ex) {
            showError("Não foi possível abrir: " + ex.getMessage());
        } catch (RuntimeException ex) {
            showError("Esse arquivo não é uma cena válida: " + ex.getMessage());
        }
    }

    private void onSaveCurrentScene() {
        SceneModel scene = sceneService.getScene();
        String currentName = scene.getName();
        String nameToUse = currentName;
        if (currentName == null || currentName.isBlank() || currentName.equals("Novo mapa")) {
            TextInputDialog dialog = new TextInputDialog("Cena 1");
            dialog.setTitle("Salvar cena");
            dialog.setHeaderText(null);
            dialog.setContentText("Nome da cena:");
            Optional<String> name = dialog.showAndWait();
            if (name.isEmpty()) {
                return;
            }
            nameToUse = name.get();
        }
        try {
            boolean asNew = !nameToUse.equals(currentName);
            if (!asNew && !savesHere() && mesaService.existingMap(nameToUse) != null) {
                showError("Esta cena é da mesa de outra pessoa, e você já tem uma cena chamada \"" + nameToUse
                        + "\" aqui. Não salvei, pra não apagar a sua.");
                return;
            }
            if (asNew) mesaService.createMap(scene, nameToUse);
            else mesaService.saveMap(scene, nameToUse);
            refreshMapList();
            logEntries.add(LogEntry.system("Cena salva: " + scene.getName()));
        } catch (IllegalArgumentException | IOException ex) {
            showError("Não foi possível salvar: " + ex.getMessage());
        }
    }

    private void onApplyGridSize(String text) {
        try {
            double size = Double.parseDouble(text.trim());
            if (!masterOnly("muda a grade")) return;
            changeGrid(() -> sceneService.setGridCellSize(size));
            logEntries.add(LogEntry.system("Grade ajustada para " + (int) size + "px por célula."));
        } catch (NumberFormatException ex) {
            showError("Digite um número válido para o tamanho da célula.");
        } catch (IllegalArgumentException ex) {
            showError(ex.getMessage());
        }
    }

    private void onApplyFeetPerCell(String text) {
        try {
            double feet = Double.parseDouble(text.trim());
            if (!masterOnly("muda a grade")) return;
            changeGrid(() -> sceneService.setGridFeetPerCell(feet));
            logEntries.add(LogEntry.system("Régua ajustada: cada célula agora vale " + formatFeet(feet) + " pés."));
        } catch (NumberFormatException ex) {
            showError("Digite um número válido para pés por célula.");
        } catch (IllegalArgumentException ex) {
            showError(ex.getMessage());
        }
    }

    /** Evita "5.0 pes" feio na tela quando o valor e um numero inteiro
     * (o caso quase sempre -- 5 pes/celula e o padrao do D&D 5e). */
    private static String formatFeet(double feet) {
        return feet == Math.floor(feet) ? String.valueOf((long) feet) : String.valueOf(feet);
    }

    private SceneEntry selectedSceneEntry() {
        var item = mapListView == null ? null : mapListView.getSelectionModel().getSelectedItem();
        return item == null ? null : item.getValue();
    }

    /** Arvore: pastas primeiro (alfabetica), depois as cenas; lembra quais pastas estavam abertas. */
    void refreshMapList() {
        java.util.Set<String> open = new java.util.HashSet<>();
        if (mapListView.getRoot() != null) collectExpanded(mapListView.getRoot(), open);
        boolean firstTime = mapListView.getRoot() == null;
        javafx.scene.control.TreeItem<SceneEntry> root = new javafx.scene.control.TreeItem<>(new SceneEntry("", "", true));
        fillSceneFolder(root, "", scenesInList(), open, firstTime);
        mapListView.setRoot(root);
        shareSceneList();
    }

    /** Cenas que o mestre mandou pra lista dos jogadores (null = ainda nao chegou, ou nao estou na mesa de ninguem). */
    List<String> tableSceneNames;
    private List<String> lastSharedScenes;

    /** Na mesa de outra pessoa a lista mostra as cenas do mestre (abertas ou nao, menos as escondidas); na minha, as minhas. */
    private List<String> scenesInList() {
        if (visiting && !networkService.isGm() && tableSceneNames != null) return tableSceneNames;
        return mesaService.listMaps();
    }

    /** Mestre online: manda pros jogadores os nomes das cenas que eles podem ver (so quando a lista muda). */
    void shareSceneList() {
        if (!networkService.isConnected() || !networkService.isGm() || visiting || mesaService == null) return;
        List<String> names = mesaService.mapsPlayersSee();
        if (names.equals(lastSharedScenes)) return;
        lastSharedScenes = names;
        networkService.sendSceneList(names);
    }

    private static void collectExpanded(javafx.scene.control.TreeItem<SceneEntry> item, java.util.Set<String> out) {
        for (var c : item.getChildren()) {
            if (c.getValue().folder() && c.isExpanded()) out.add(c.getValue().path());
            collectExpanded(c, out);
        }
    }

    private void fillSceneFolder(javafx.scene.control.TreeItem<SceneEntry> parent, String path, List<String> scenes,
                                 java.util.Set<String> open, boolean expandAll) {
        for (String sub : sceneFolders.subfolders(path)) {
            var item = new javafx.scene.control.TreeItem<>(new SceneEntry(
                    com.vttcaseiro.library.SceneFolders.nameOf(sub), sub, true), com.vttcaseiro.view.Icons.icon("open", 14));
            item.setExpanded(expandAll || open.contains(sub));
            fillSceneFolder(item, sub, scenes, open, expandAll);
            parent.getChildren().add(item);
        }
        for (String scene : scenes) {
            if (sceneFolders.folderOf(scene).equals(path)) {
                parent.getChildren().add(new javafx.scene.control.TreeItem<>(new SceneEntry(scene, path, false),
                        com.vttcaseiro.view.Icons.icon("map", 14)));
            }
        }
    }

    void saveSceneFolders() {
        try {
            sceneFolders.save(mesaRepository.getRoot());
        } catch (IOException ex) {
            showError("Não deu pra salvar as pastas: " + ex.getMessage());
        }
        refreshMapList();
    }

    private void onNewSceneFolder(String parent) {
        TextInputDialog d = new TextInputDialog("Nova pasta");
        d.initOwner(stage);
        d.setTitle("Nova pasta");
        d.setHeaderText(parent.isEmpty() ? null : "Dentro de: " + parent.replace("/", " > "));
        d.setContentText("Nome:");
        d.showAndWait().ifPresent(name -> {
            try {
                sceneFolders.addFolder(parent, name);
                saveSceneFolders();
            } catch (IllegalArgumentException ex) {
                showError(ex.getMessage());
            }
        });
    }

    /** Menu do botao direito na arvore de cenas. */
    private javafx.scene.control.ContextMenu sceneTreeMenu(SceneEntry entry) {
        javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu();
        java.util.function.BiConsumer<String, Runnable> add = (text, action) -> {
            javafx.scene.control.MenuItem mi = new javafx.scene.control.MenuItem(text);
            mi.setOnAction(e -> action.run());
            menu.getItems().add(mi);
        };
        if (entry == null) {
            add.accept("Nova pasta", () -> onNewSceneFolder(""));
            add.accept("Lixeira da mesa...", journalUi::showTrash);
            return menu;
        }
        if (!entry.folder()) {
            add.accept("Abrir pra todos", () -> onOpenMapFromMesa(entry.name()));
            add.accept("Abrir escondida (preparar)", () -> onOpenMapHidden(entry.name()));
            if (entry.name().equals(currentMapName)) {
                boolean hiddenNow = sceneService.getScene().isHiddenFromPlayers();
                add.accept(hiddenNow ? "Mostrar aos jogadores" : "Esconder dos jogadores", () -> setSceneHidden(!hiddenNow));
            }
            add.accept("Mostrar rapidinho e voltar", () -> onPeekScene(entry.name()));
            add.accept("Renomear...", () -> sheetFiles.onRenameScene(entry.name()));
            add.accept("Duplicar...", () -> sheetFiles.onDuplicateScene(entry.name()));
            add.accept("Apagar...", () -> sheetFiles.onDeleteScene(entry.name()));
            javafx.scene.control.Menu move = new javafx.scene.control.Menu("Mover para");
            List<String> targets = new ArrayList<>();
            targets.add("");
            targets.addAll(sceneFolders.folders());
            targets.sort(String.CASE_INSENSITIVE_ORDER);
            for (String t : targets) {
                if (t.equals(entry.path())) continue;
                javafx.scene.control.MenuItem mi = new javafx.scene.control.MenuItem(t.isEmpty() ? "(fora das pastas)" : t.replace("/", " > "));
                mi.setOnAction(e -> {
                    sceneFolders.moveScene(entry.name(), t);
                    saveSceneFolders();
                });
                move.getItems().add(mi);
            }
            menu.getItems().add(move);
            return menu;
        }
        add.accept("Nova pasta aqui dentro", () -> onNewSceneFolder(entry.path()));
        add.accept("Renomear pasta...", () -> {
            TextInputDialog d = new TextInputDialog(entry.name());
            d.initOwner(stage);
            d.setTitle("Renomear pasta");
            d.setHeaderText(null);
            d.setContentText("Nome:");
            d.showAndWait().ifPresent(n -> {
                try {
                    sceneFolders.renameFolder(entry.path(), n);
                    saveSceneFolders();
                } catch (IllegalArgumentException ex) {
                    showError(ex.getMessage());
                }
            });
        });
        add.accept("Apagar pasta (as cenas ficam)", () -> {
            sceneFolders.removeFolder(entry.path());
            saveSceneFolders();
        });
        return menu;
    }

    /**
     * Mostra a cena pra todo mundo por um instante (ex.: o mapa da cidade pra dizer onde fica a taverna) e deixa um
     * botao "Voltar" na barra de cima pra retornar a cena de antes.
     */
    private void onPeekScene(String name) {
        String back = currentMapName;
        if (name.equals(back)) return;
        onOpenMapFromMesa(name);
        if (name.equals(currentMapName) && back != null) {
            sceneToReturnTo = back;
            refreshReturnButton();
        }
    }

    void refreshReturnButton() {
        if (returnSceneButton == null) return;
        boolean show = sceneToReturnTo != null && networkService.isGm();
        returnSceneButton.setVisible(show);
        returnSceneButton.setManaged(show);
        if (show) returnSceneButton.setText("↩  Voltar para " + sceneToReturnTo);
    }

    /** Linha da arvore: arrastar uma cena e soltar numa pasta (ou no vazio) muda a pasta dela. */
    private final class SceneTreeCell extends javafx.scene.control.TreeCell<SceneEntry> {
        SceneTreeCell() {
            setOnDragDetected(e -> {
                if (getItem() == null || getItem().folder()) return;
                javafx.scene.input.Dragboard db = startDragAndDrop(javafx.scene.input.TransferMode.MOVE);
                javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
                cc.putString("cena:" + getItem().name());
                db.setContent(cc);
                e.consume();
            });
            setOnDragOver(e -> {
                if (e.getDragboard().hasString() && e.getDragboard().getString().startsWith("cena:")) {
                    e.acceptTransferModes(javafx.scene.input.TransferMode.MOVE);
                }
                e.consume();
            });
            setOnDragDropped(e -> {
                String data = e.getDragboard().getString();
                if (data == null || !data.startsWith("cena:")) return;
                String scene = data.substring(5);
                String target = getItem() == null ? "" : getItem().folder() ? getItem().path() : getItem().path();
                sceneFolders.moveScene(scene, target);
                e.setDropCompleted(true);
                e.consume();
                Platform.runLater(Main.this::saveSceneFolders);
            });
        }

        @Override
        protected void updateItem(SceneEntry item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setText(null);
                setGraphic(null);
                getStyleClass().remove("scene-folder");
                return;
            }
            setText(item.name());
            setGraphic(getTreeItem() == null ? null : getTreeItem().getGraphic());
            if (item.folder()) {
                if (!getStyleClass().contains("scene-folder")) getStyleClass().add("scene-folder");
            } else {
                getStyleClass().remove("scene-folder");
            }
        }
    }

    private void onAddToken() {
        TextInputDialog nameDialog = new TextInputDialog("Token");
        nameDialog.setTitle("Novo token");
        nameDialog.setHeaderText(null);
        nameDialog.setContentText("Nome do token:");
        Optional<String> name = nameDialog.showAndWait();
        if (name.isEmpty() || name.get().isBlank()) {
            return;
        }

        FileChooser chooser = new FileChooser();
        chooser.setTitle("Escolher imagem do token (cancelar usa uma silhueta padrão)");
        chooser.getExtensionFilters().add(com.vttcaseiro.view.ImageFiles.filter());
        File file = com.vttcaseiro.view.ImagePicker.open(chooser, null);
        String imagePath = file != null ? file.getAbsolutePath() : null;

        TokenModel token = new TokenModel(name.get().trim(), imagePath);
        placeAtViewCenter(token);
        importIntoAssetStoreOrWarn(file).ifPresentOrElse(token::setImageAssetId,
                () -> token.setImageData(encodeImageOrWarn(imagePath)));
        addTokenToScene(token);
    }

    /** Mesmo dialogo de nome do onAddToken, mas a imagem vem da galeria
     * (ver ImageGalleryView) em vez de reabrir o FileChooser -- reusa um
     * asset ja guardado nesta mesa sem precisar escolher o arquivo de
     * novo. */
    private void onAddTokenFromGallery() {
        TextInputDialog nameDialog = new TextInputDialog("Token");
        nameDialog.setTitle("Novo token (da galeria)");
        nameDialog.setHeaderText(null);
        nameDialog.setContentText("Nome do token:");
        Optional<String> name = nameDialog.showAndWait();
        if (name.isEmpty() || name.get().isBlank()) {
            return;
        }
        new ImageGalleryView(imageAssetService, assetId -> {
            TokenModel token = new TokenModel(name.get().trim(), null);
            placeAtViewCenter(token);
            token.setImageAssetId(assetId);
            addTokenToScene(token);
        }).show();
    }

    /** Centro da area visivel do mapa, pulando casas ja ocupadas. */
    void placeAtViewCenter(TokenModel token) {
        for (int i = 0; i < 60; i++) {
            javafx.geometry.Point2D p = mapView.suggestTokenPosition(i);
            boolean occupied = sceneService.getScene().getTokens().stream()
                    .anyMatch(t -> Math.abs(t.getX() - p.getX()) < 1 && Math.abs(t.getY() - p.getY()) < 1);
            if (!occupied || i == 59) {
                token.setX(p.getX());
                token.setY(p.getY());
                return;
            }
        }
    }

    // ---------------- enquetes no chat

    /** Uma enquete: o servidor conta os votos; offline conta aqui. */
    private static final class PollState {
        String id;
        String author;
        String question;
        List<String> options;
        List<Integer> counts;
        Integer myVote;
        LogEntry entry;
    }

    private final java.util.Map<String, PollState> pollsById = new java.util.HashMap<>();
    private final java.util.Map<LogEntry, PollState> pollByEntry = new java.util.IdentityHashMap<>();

    /** /votar Pergunta? | A | B: cria a enquete (online o servidor guarda e conta). */
    void startPoll(String rest) {
        List<String> parts = com.vttcaseiro.service.ChatCommands.pollParts(rest);
        if (parts == null) {
            logEntries.add(LogEntry.error("Use: /votar Pergunta? | Opção 1 | Opção 2   (de 2 a 10 opções)"));
            return;
        }
        String id = java.util.UUID.randomUUID().toString();
        List<String> options = parts.subList(1, parts.size());
        if (networkService.isConnected()) {
            networkService.sendPoll(id, parts.get(0), new ArrayList<>(options));
        } else {
            List<Integer> zero = new ArrayList<>();
            for (int i = 0; i < options.size(); i++) zero.add(0);
            upsertPoll(id, networkService.getPlayerName(), parts.get(0), options, zero, null);
        }
    }

    /** Enquete nova vira uma linha no chat; voto novo so atualiza a linha. */
    void upsertPoll(String id, String author, String question, List<String> options, List<Integer> counts, Integer myVote) {
        PollState p = pollsById.get(id);
        if (p == null) {
            p = new PollState();
            p.id = id;
            p.entry = LogEntry.chat(author == null ? "?" : author, "enquete");
            pollsById.put(id, p);
            pollByEntry.put(p.entry, p);
            p.author = author;
            p.question = question == null ? "" : question;
            p.options = new ArrayList<>(options);
            p.counts = new ArrayList<>(counts);
            p.myVote = myVote;
            logEntries.add(p.entry);
            return;
        }
        p.counts = new ArrayList<>(counts);
        p.myVote = myVote;
        if (chatListView != null) chatListView.refresh();
    }

    // ---------------- lojas

    private com.vttcaseiro.library.JsonListStore<com.vttcaseiro.model.Shop> shopStore;
    private List<com.vttcaseiro.model.Shop> shopsWorking;
    private List<com.vttcaseiro.model.Shop> receivedShops = new ArrayList<>();
    private com.vttcaseiro.view.ShopWindow shopWindow;

    /** Mestre (ou sozinho): edita e vende direto; jogador online: so as lojas abertas, e o pedido vai pro mestre. */
    private boolean runsShops() {
        return networkService.isGm();
    }

    private List<com.vttcaseiro.model.Shop> workingShops() {
        if (shopsWorking == null) shopsWorking = new ArrayList<>(shopStore.load());
        return shopsWorking;
    }

    /** Pin de loja: abre a janela das lojas ja nela. Jogador so ve loja aberta pelo mestre. */
    void openShop(String shopId, String placeName) {
        boolean known = runsShops() ? workingShops().stream().anyMatch(s -> s.getId().equals(shopId))
                : receivedShops.stream().anyMatch(s -> s.getId().equals(shopId));
        if (!known) {
            logEntries.add(LogEntry.system(runsShops() ? "A loja ligada a \"" + placeName + "\" foi apagada. Edite o pin pra escolher outra."
                    : "A loja de \"" + placeName + "\" está fechada agora."));
            return;
        }
        openShops();
        shopWindow.refresh();
        shopWindow.select(shopId);
    }

    void openShops() {
        if (shopWindow == null || !shopWindow.isShowing()) {
            shopWindow = new com.vttcaseiro.view.ShopWindow(stage, new com.vttcaseiro.view.ShopWindow.Actions() {
                @Override
                public List<com.vttcaseiro.model.Shop> shops() {
                    return runsShops() ? new ArrayList<>(workingShops()) : new ArrayList<>(receivedShops);
                }

                @Override
                public boolean isGm() {
                    return runsShops();
                }

                @Override
                public List<CharacterSheet> sheets() {
                    return shopSheets();
                }

                @Override
                public void shopsChanged(List<com.vttcaseiro.model.Shop> shops) {
                    shopsWorking = new ArrayList<>(shops);
                    shopStore.save(shopsWorking);
                    if (networkService.isConnected() && networkService.isGm()) networkService.sendShops(shopsWorking);
                }

                @Override
                public void buy(com.vttcaseiro.model.Shop shop, com.vttcaseiro.model.Shop.Item item, int qty, CharacterSheet sheet) {
                    shopTrade(shop.getId(), item.getName(), qty, sheet, false, networkService.getPlayerName());
                }

                @Override
                public void sell(com.vttcaseiro.model.Shop shop, com.vttcaseiro.inventory.InventoryItem item, int qty, CharacterSheet sheet) {
                    shopTrade(shop.getId(), item.getName(), qty, sheet, true, networkService.getPlayerName());
                }

                @Override
                public java.util.Map<String, java.util.Set<String>> shopPlaces() {
                    return runsShops() ? shopPlacesNow() : java.util.Map.of();
                }
            });
        }
        shopWindow.show();
    }

    /** Em que mapa fica cada loja (seguindo os pins); a cena aberta conta com os pins de agora, mesmo sem salvar. */
    private java.util.Map<String, java.util.Set<String>> shopPlacesNow() {
        java.util.Map<String, List<com.vttcaseiro.model.MapPin>> pins = new java.util.LinkedHashMap<>();
        for (String name : mesaService.listMaps()) {
            try {
                pins.put(name, mesaService.loadMap(name).getPins());
            } catch (IOException | RuntimeException ignored) {
                // mapa que nao abre so fica fora do filtro
            }
        }
        if (currentMapName != null) {
            String same = mesaService.existingMap(currentMapName);
            pins.put(same != null ? same : currentMapName, new ArrayList<>(sceneService.getScene().getPins()));
        }
        return com.vttcaseiro.service.ShopPlaces.reachable(pins);
    }

    /** Fichas que aparecem na loja: as minhas (jogador) ou as do grupo no mapa e da party (mestre/sozinho). */
    private List<CharacterSheet> shopSheets() {
        java.util.LinkedHashMap<String, CharacterSheet> out = new java.util.LinkedHashMap<>();
        if (runsShops()) {
            for (CharacterSheet s : partySheets()) out.put(s.getId(), s);
            if (lastOpenedCharacter != null) out.putIfAbsent(lastOpenedCharacter.getId(), lastOpenedCharacter);
        } else {
            for (String name : characterService.list()) {
                try {
                    CharacterSheet s = characterService.open(name);
                    if (networkService.getPlayerId().equals(s.getOwnerPlayerId())) {
                        CharacterSheetView v = openSheetViews.get(s.getId());
                        out.put(s.getId(), v != null ? v.getSheet() : s);
                    }
                } catch (IOException | RuntimeException ignored) {
                    // ficha estragada: fica de fora
                }
            }
        }
        return new ArrayList<>(out.values());
    }

    /** Compra/venda: quem roda a loja aplica na hora; jogador online manda o pedido pro mestre. */
    private void shopTrade(String shopId, String item, int qty, CharacterSheet sheet, boolean sell, String who) {
        if (!runsShops()) {
            com.vttcaseiro.net.NetMessage.ShopRequest r = new com.vttcaseiro.net.NetMessage.ShopRequest();
            r.shopId = shopId;
            r.item = item;
            r.quantity = qty;
            r.sheetId = sheet.getId();
            r.sell = sell;
            networkService.sendShopRequest(r);
            logEntries.add(LogEntry.system("Pedido enviado pro mestre: " + (sell ? "vender " : "comprar ") + qty + "x " + item + "."));
            return;
        }
        com.vttcaseiro.model.Shop shop = workingShops().stream().filter(s -> s.getId().equals(shopId)).findFirst().orElse(null);
        if (shop == null) {
            showError("Essa loja não existe mais.");
            return;
        }
        long before = sheet.getInventory().getMoney().totalInCopper();
        String err = sell ? com.vttcaseiro.service.ShopService.sell(shop, item, qty, sheet)
                : com.vttcaseiro.service.ShopService.buy(shop, item, qty, sheet);
        if (err != null) {
            if (who != null && !who.equals(networkService.getPlayerName()) && networkService.isConnected()) {
                onChatInput("/w \"" + who + "\" " + err);
            } else {
                showError(err);
            }
            return;
        }
        long diff = Math.abs(sheet.getInventory().getMoney().totalInCopper() - before);
        saveTradedSheet(sheet);
        shopStore.save(workingShops());
        if (networkService.isConnected()) networkService.sendShops(workingShops());
        announce(sheet.getName() + (sell ? " vendeu " : " comprou ") + qty + "x " + item + " em " + shop.getName() + " por "
                + com.vttcaseiro.service.ShopService.coins(diff) + ".");
        if (shopWindow != null && shopWindow.isShowing()) shopWindow.refresh();
    }

    private void saveTradedSheet(CharacterSheet sheet) {
        try {
            characterService.save(sheet);
            networkService.sendCharacterSync(sheet);
            CharacterSheetView v = openSheetViews.get(sheet.getId());
            if (v != null && v.getSheet() != sheet) v.reload(sheet);
            else if (v != null) v.reload(sheet);
        } catch (IOException ex) {
            showError("Não deu pra salvar a ficha " + sheet.getName() + ": " + ex.getMessage());
        }
    }

    /** Mestre recebe o pedido de um jogador e aplica (dinheiro e item na ficha dele). */
    private void handleShopRequest(com.vttcaseiro.net.NetMessage.ShopRequest r) {
        if (!networkService.isGm() || r.sheetId == null) return;
        CharacterSheet sheet = characterService.findOpen(r.sheetId).or(() -> characterService.findById(r.sheetId)).orElse(null);
        if (sheet == null) {
            onChatInput("/w \"" + r.player + "\" A loja não achou a sua ficha (ela está nesta mesa?).");
            return;
        }
        CharacterSheetView v = openSheetViews.get(sheet.getId());
        if (v != null) sheet = v.getSheet();
        shopTrade(r.shopId, r.item, Math.max(1, Math.min(999, r.quantity)), sheet, r.sell, r.player);
    }

    // ---------------- escudo do mestre

    /** Fichas do grupo: as ligadas a tokens na cena e as da party. */
    List<CharacterSheet> partySheets() {
        java.util.LinkedHashMap<String, CharacterSheet> out = new java.util.LinkedHashMap<>();
        java.util.List<String> ids = new ArrayList<>();
        for (TokenModel t : sceneService.getScene().getTokens()) if (t.getCharacterSheetId() != null) ids.add(t.getCharacterSheetId());
        ids.addAll(partyService.getParty().getCharacterIds());
        for (String id : ids) {
            if (id == null || out.containsKey(id)) continue;
            CharacterSheetView v = openSheetViews.get(id);
            CharacterSheet s = v != null ? v.getSheet() : characterService.findOpen(id).or(() -> characterService.findById(id)).orElse(null);
            if (s != null) out.put(id, s);
        }
        return new ArrayList<>(out.values());
    }

    private Stage gmScreenStage;

    /** Uma linha da lista de aliados: nome, barra de vida, PV e condicoes. */
    private javafx.scene.Node allyRow(TokenModel t, boolean gm) {
        String name = t.getName() == null || t.getName().isBlank() ? "?" : t.getName();
        if (gm && t.hasPublicName()) name += " (jogadores veem: " + t.getPublicName() + ")";
        if (gm && t.isHiddenFromPlayers()) name += " (escondido)";
        Label who = new Label(name);
        who.setStyle("-fx-font-weight: bold;");
        who.getStyleClass().add(I18n.SKIP);
        who.setMinWidth(120);
        who.setMaxWidth(200);
        HBox row = new HBox(8, who);
        row.setAlignment(Pos.CENTER_LEFT);
        Integer hp = t.getCurrentHp();
        Integer max = t.getMaxHp();
        if (hp != null && max != null && max > 0) {
            javafx.scene.control.ProgressBar bar = new javafx.scene.control.ProgressBar(Math.max(0, Math.min(1, hp / (double) max)));
            bar.setPrefWidth(110);
            double f = hp / (double) max;
            bar.setStyle("-fx-accent: " + (f > 0.5 ? "#3FBE6E" : f > 0.25 ? "#E0A93B" : "#D9544C") + ";");
            String temp = t.getTempHp() != null && t.getTempHp() > 0 ? " (+" + t.getTempHp() + ")" : "";
            row.getChildren().addAll(bar, new Label(hp + "/" + max + temp));
        } else {
            Label none = new Label("sem PV no token");
            none.getStyleClass().add("label-muted");
            row.getChildren().add(none);
        }
        if (!t.getConditions().isEmpty()) {
            Label conds = new Label(String.join(", ", t.getConditions().stream().map(this::conditionName).toList()));
            conds.getStyleClass().add("label-muted");
            conds.setWrapText(true);
            row.getChildren().add(conds);
        }
        row.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2 && mapView != null) mapView.centerOnToken(t);
        });
        Tooltip.install(row, new Tooltip("Clique duplo: vai até ele no mapa."));
        return row;
    }

    /** O grupo todo numa tabela: PV, CA, passivas, CD de magia, idiomas e condicoes. */
    void showGmScreen() {
        showGmScreen(false);
    }

    /** Escudo aberto: atualiza sozinho quando PV, condicoes ou fichas mudam (sem roubar a frente da janela). */
    private final javafx.animation.PauseTransition gmScreenLater = new javafx.animation.PauseTransition(javafx.util.Duration.millis(400));
    private boolean gmScreenWatching;

    private void gmScreenSoon() {
        if (gmScreenStage != null && gmScreenStage.isShowing()) Platform.runLater(gmScreenLater::playFromStart);
    }

    private void showGmScreen(boolean refreshOnly) {
        if (refreshOnly && (gmScreenStage == null || !gmScreenStage.isShowing())) return;
        if (!gmScreenWatching) {
            gmScreenWatching = true;
            gmScreenLater.setOnFinished(e -> showGmScreen(true));
            sceneService.addListener(new SceneService.SceneChangeListener() {
                @Override public void onTokenAdded(TokenModel t) { gmScreenSoon(); }
                @Override public void onTokenRemoved(TokenModel t) { gmScreenSoon(); }
                @Override public void onTokenUpdated(TokenModel t) { gmScreenSoon(); }
                @Override public void onSceneReplaced(SceneModel s) { gmScreenSoon(); }
            });
        }
        javafx.scene.layout.GridPane g = new javafx.scene.layout.GridPane();
        g.setHgap(14);
        g.setVgap(6);
        g.setPadding(new Insets(12));
        String[] head = {"Personagem", "PV", "CA", "Percepção", "Intuição", "Investigação", "CD magia", "Idiomas", "Condições"};
        for (int c = 0; c < head.length; c++) {
            Label h = new Label(head[c]);
            h.getStyleClass().add("label-section");
            g.add(h, c, 0);
        }
        List<CharacterSheet> sheets = partySheets();
        int row = 1;
        for (CharacterSheet s : sheets) {
            TokenModel tk = sceneService.getScene().getTokens().stream().filter(t -> s.getId().equals(t.getCharacterSheetId())).findFirst().orElse(null);
            String hp = (s.getHpCurrent() == null ? "?" : s.getHpCurrent()) + "/" + (s.getHpMax() == null ? "?" : s.getHpMax())
                    + (s.getHpTemp() > 0 ? " (+" + s.getHpTemp() + ")" : "");
            String conds = tk == null ? "" : String.join(", ", tk.getConditions().stream().map(this::conditionName).toList());
            String[] cells = {s.getName() + (s.getPlayerName() == null || s.getPlayerName().isBlank() ? "" : " (" + s.getPlayerName() + ")"),
                    hp, String.valueOf(s.totalArmorClass()), String.valueOf(s.passivePerception()),
                    String.valueOf(10 + s.skillBonus(com.vttcaseiro.character.Skill.INSIGHT)),
                    String.valueOf(10 + s.skillBonus(com.vttcaseiro.character.Skill.INVESTIGATION)),
                    s.getSpellcastingAbility() == null ? "-" : String.valueOf(s.spellSaveDc()),
                    String.join(", ", s.getLanguages()), conds};
            for (int c = 0; c < cells.length; c++) {
                Label l = new Label(cells[c]);
                l.setWrapText(c >= 7);
                if (c >= 7) l.setMaxWidth(220);
                if (c == 0) l.setStyle("-fx-font-weight: bold;");
                g.add(l, c, row);
            }
            row++;
        }
        if (sheets.isEmpty()) g.add(new Label("Nenhum personagem: ponha os tokens das fichas no mapa ou na party."), 0, 1, 9, 1);
        Button refresh = new Button("Atualizar", com.vttcaseiro.view.Icons.icon("undo", 14));
        refresh.setOnAction(e -> showGmScreen());
        Label tip = new Label("Grupo = fichas com token nesta cena + as da party. Passivas = 10 + perícia. Atualiza sozinho.");
        tip.getStyleClass().add("label-muted");
        HBox bottom = new HBox(10, refresh, tip);
        bottom.setAlignment(Pos.CENTER_LEFT);
        bottom.setPadding(new Insets(0, 12, 12, 12));
        VBox root = new VBox(new ScrollPane(g), bottom);
        if (gmScreenStage == null) {
            gmScreenStage = new Stage();
            gmScreenStage.initOwner(stage);
            gmScreenStage.setTitle("Escudo do mestre");
            com.vttcaseiro.view.Icons.applyTo(gmScreenStage);
        }
        if (refreshOnly && gmScreenStage.getScene() != null) {
            gmScreenStage.getScene().setRoot(root);
            return;
        }
        gmScreenStage.setScene(new Scene(root, 1000, Math.min(700, 140 + 34 * Math.max(1, sheets.size()))));
        gmScreenStage.show();
        gmScreenStage.toFront();
    }

    private String conditionName(String key) {
        try {
            return com.vttcaseiro.model.Condition.valueOf(key).label();
        } catch (RuntimeException ex) {
            return key;
        }
    }

    // ---------------- copiar e colar tokens (Ctrl+C / Ctrl+V)

    private final List<TokenModel> tokenClipboard = new ArrayList<>();

    /** Copia os tokens escolhidos que eu controlo (o mestre copia qualquer um). */
    void copyTokens() {
        List<TokenModel> mine = mapView.getSelectedTokens().stream().filter(table::canControl).toList();
        if (mine.isEmpty()) {
            logEntries.add(LogEntry.system("Escolha um token (ou vários, com Shift) pra copiar."));
            return;
        }
        tokenClipboard.clear();
        for (TokenModel t : mine) tokenClipboard.add(com.vttcaseiro.service.UndoService.copy(t));
        logEntries.add(LogEntry.system(mine.size() == 1 ? mine.get(0).getName() + " copiado. Ctrl+V cola."
                : mine.size() + " tokens copiados. Ctrl+V cola."));
    }

    /**
     * Cola os tokens copiados uma casa ao lado (cada Ctrl+V cria mais), com numero no nome ("Goblin 2", "Goblin 3").
     * So o mestre cola (jogador criaria token a vontade); offline sempre.
     */
    void pasteTokens() {
        if (tokenClipboard.isEmpty()) return;
        if (networkService.isConnected() && !networkService.isGm()) {
            showError("Só o mestre cola tokens.");
            return;
        }
        double cell = Math.max(10, sceneService.getScene().getGrid().getCellSize());
        List<TokenModel> pasted = new ArrayList<>();
        for (TokenModel src : tokenClipboard) {
            TokenModel t = com.vttcaseiro.service.UndoService.copy(src);
            t.regenerateId();
            t.setName(nextCopyName(src.getName()));
            t.setX(src.getX() + cell * src.getWidthCells());
            t.setInitiative(null);
            src.setX(t.getX()); // o proximo Ctrl+V vai mais uma casa pro lado
            addTokenToScene(t);
            pasted.add(t);
        }
        logEntries.add(LogEntry.system(pasted.size() == 1 ? "Colado: " + pasted.get(0).getName() + "."
                : pasted.size() + " tokens colados."));
    }

    /** "Goblin" -> "Goblin 2"; "Goblin 2" -> o proximo numero livre na cena. */
    String nextCopyName(String name) {
        String base = name == null ? "Token" : name.replaceAll("\\s+\\d+$", "").strip();
        java.util.Set<String> used = new java.util.HashSet<>();
        for (TokenModel t : sceneService.getScene().getTokens()) if (t.getName() != null) used.add(t.getName().strip());
        int n = 2;
        while (used.contains(base + " " + n)) n++;
        return base + " " + n;
    }

    void addTokenToScene(TokenModel token) {
        if (preparing() && !undoing) token.setHiddenFromPlayers(true);
        if (!undoing) token.setFloor(sceneService.getViewFloor());
        if (!undoing) undo.record("Adicionar " + token.getName(), null, token);
        if (networkService.isConnected()) {
            networkService.sendAddToken(token);
        } else {
            sceneService.addToken(token);
            logEntries.add(LogEntry.system("Token adicionado: " + token.getName()));
        }
    }

    /** Guarda o arquivo escolhido no ImageAssetStore da mesa (dedup por
     * hash -- ver ImageAssetService) pra ele aparecer na ImageGalleryView
     * da proxima vez, sem precisar escolher o arquivo de novo. Devolve
     * Optional vazio (sem travar a acao que chamou) se o arquivo for nulo
     * (usuario cancelou o FileChooser) ou a importacao falhar por
     * qualquer motivo (imagem grande demais, erro de leitura etc.) -- o
     * token/ficha continua funcionando do jeito antigo (imagePath/
     * imageData), so sem entrar na galeria. */
    private Optional<String> importIntoAssetStoreOrWarn(File file) {
        if (file == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(imageAssetService.importFile(file.toPath()));
        } catch (IOException ex) {
            logEntries.add(LogEntry.error("Imagem não entrou na galeria (mas continua valendo pra esta ficha/token): "
                    + ex.getMessage()));
            return Optional.empty();
        }
    }

    // ==================================================================
    // Acoes - fichas da mesa
    // ==================================================================

    private void onNewCharacter() {
        TextInputDialog nameDialog = new TextInputDialog("Personagem");
        nameDialog.setTitle("Nova ficha");
        nameDialog.setHeaderText(null);
        nameDialog.setContentText("Nome do personagem:");
        Optional<String> name = nameDialog.showAndWait();
        if (name.isEmpty()) {
            return;
        }
        // Modelo da ficha: D&D 5e, Tormenta20, Ordem Paranormal ou um modelo de PDF editavel da mesa.
        List<com.vttcaseiro.character.GameSystem> systems = com.vttcaseiro.character.GameSystem.all();
        Object model = templatesUi.chooseModel(com.vttcaseiro.character.SheetTemplate.CHARACTER, new ArrayList<>(systems), "Nova ficha");
        if (model == null) return;
        if (model instanceof com.vttcaseiro.character.SheetTemplate t) {
            templatesUi.createTemplateCharacter(name.get(), t);
            return;
        }
        Optional<com.vttcaseiro.character.GameSystem> system = Optional.of((com.vttcaseiro.character.GameSystem) model);
        try {
            CharacterSheet sheet = characterService.create(name.get());
            system.get().initialize(sheet);
            sheet.setPlayerName(networkService.getPlayerName());
            sheet.setOwnerPlayerId(networkService.getPlayerId());
            sheet.setHiddenFromPlayers(templatesUi.chosenHidden());
            characterService.save(sheet);
            refreshCharacterList();
            shareNewSheet(sheet);
            openSheetView(sheet);
            logEntries.add(LogEntry.system("Ficha criada: " + sheet.getName()));
        } catch (IllegalArgumentException | IOException ex) {
            showError("Não foi possível criar a ficha: " + ex.getMessage());
        }
    }

    /** Criador guiado (D&D 5e). A mesa nao muda ate a ficha ser criada. */
    void onGuidedCharacter() {
        if (networkService.isConnected() && networkService.isSpectator()) {
            showError("Quem está só assistindo não cria fichas.");
            return;
        }
        Compendium compendium = builderCompendium();
        List<com.vttcaseiro.content.DndClass> classes = classImportService.getClasses();
        if (classes.isEmpty() || compendium.byType(com.vttcaseiro.compendium.CompendiumEntryType.SPECIES).isEmpty()
                || compendium.byType(com.vttcaseiro.compendium.CompendiumEntryType.BACKGROUND).isEmpty()) {
            showError("Faltam classes, espécies ou antecedentes pra criar o personagem. Carregue o conteúdo pronto no Compêndio.");
            return;
        }
        new com.vttcaseiro.view.CharacterBuilderView(stage, classes, compendium, sheet -> {
            sheet.setPlayerName(networkService.getPlayerName());
            sheet.setOwnerPlayerId(networkService.getPlayerId());
            characterService.save(sheet); // nome repetido: avisa no criador, sem perder as escolhas
            refreshCharacterList();
            shareNewSheet(sheet);
            openSheetView(sheet);
            logEntries.add(LogEntry.system("Personagem criado: " + sheet.getName() + ". Veja na ficha \""
                    + com.vttcaseiro.service.CharacterBuilder.PENDING_NOTE + "\"."));
        }).show();
    }

    /** O compendio da mesa; o que faltar dele vem do conteudo do programa, so pro criador (nada e gravado na mesa). */
    private Compendium builderCompendium() {
        Compendium all = new Compendium(new ArrayList<>(compendiumService.getCompendium().getEntries()));
        for (var type : List.of(com.vttcaseiro.compendium.CompendiumEntryType.SPECIES,
                com.vttcaseiro.compendium.CompendiumEntryType.BACKGROUND, com.vttcaseiro.compendium.CompendiumEntryType.SPELL,
                com.vttcaseiro.compendium.CompendiumEntryType.ITEM)) {
            if (!all.byType(type).isEmpty()) continue;
            try {
                List<com.vttcaseiro.compendium.CompendiumEntry> ready = new com.google.gson.Gson().fromJson(
                        readResource("/seed/compendio.json"),
                        new com.google.gson.reflect.TypeToken<List<com.vttcaseiro.compendium.CompendiumEntry>>() { }.getType());
                if (ready != null) all.merge(ready);
            } catch (IOException | RuntimeException ex) {
                logEntries.add(LogEntry.error("Conteudo pronto nao abriu: " + ex.getMessage()));
            }
            break;
        }
        return all;
    }

    /** Importa uma ficha de PDF/JSON, mostra o resumo e salva como ficha nova deste jogador. */
    private void onImportCharacter() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Importar ficha");
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("Ficha (PDF ou JSON)", "*.pdf", "*.json"),
                new FileChooser.ExtensionFilter("Todos os arquivos", "*.*"));
        File file = chooser.showOpenDialog(stage);
        if (file == null) return;
        com.vttcaseiro.importer.SheetImport.Result result;
        try {
            result = com.vttcaseiro.importer.SheetImport.fromFile(file.toPath());
        } catch (IOException | RuntimeException ex) {
            showError("Não foi possível importar a ficha: " + ex.getMessage());
            return;
        }
        CharacterSheet sheet = result.sheet();
        String base = sheet.getName();
        int n = 2;
        while (characterService.list().contains(sheet.getName())) sheet.setName(base + " (" + n++ + ")");
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION, "", javafx.scene.control.ButtonType.OK,
                javafx.scene.control.ButtonType.CANCEL);
        confirm.initOwner(stage);
        confirm.setTitle("Importar ficha");
        confirm.setHeaderText("Lido de: " + result.format());
        StringBuilder body = new StringBuilder(result.summary());
        if (!result.notes().isEmpty()) {
            body.append("\n\nConfira:");
            for (String note : result.notes()) body.append("\n- ").append(note);
        }
        confirm.setContentText(body.toString());
        confirm.getDialogPane().setMinWidth(520);
        if (confirm.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return;
        try {
            if (sheet.getPlayerName() == null || sheet.getPlayerName().isBlank()) sheet.setPlayerName(networkService.getPlayerName());
            sheet.setOwnerPlayerId(networkService.getPlayerId());
            characterService.save(sheet);
            refreshCharacterList();
            shareNewSheet(sheet);
            openSheetView(sheet);
            logEntries.add(LogEntry.system("Ficha importada (" + result.format() + "): " + sheet.getName()));
        } catch (IOException ex) {
            showError("Não foi possível salvar a ficha importada: " + ex.getMessage());
        }
    }

    private final TextField characterFilterField = listFilterField("Filtrar fichas", this::refreshCharacterList);
    private final TextField mobFilterField = listFilterField("Filtrar monstros e NPCs", this::refreshMobList);

    /** Caixinha que filtra uma lista enquanto digita (pelo nome de verdade, sem ligar pra acento). */
    private static TextField listFilterField(String prompt, Runnable refresh) {
        TextField f = new TextField();
        f.setPromptText(prompt);
        f.getStyleClass().add("list-filter");
        f.textProperty().addListener((o, a, b) -> refresh.run());
        f.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == javafx.scene.input.KeyCode.ESCAPE && !f.getText().isEmpty()) {
                f.clear();
                e.consume();
            }
        });
        return f;
    }

    private List<String> filtered(List<String> files, TextField field, java.util.function.Function<String, String> label) {
        String q = field.getText();
        if (q == null || q.isBlank()) return files;
        List<String> out = new ArrayList<>();
        for (String file : files) {
            if (SettingsSearch.matches(file + " " + label.apply(file), q)) out.add(file);
        }
        return out;
    }

    void refreshCharacterList() {
        searchNames.keySet().removeIf(k -> k.startsWith("F:")); // renomeou/salvou: le os nomes de novo
        characterListView.getItems().setAll(filtered(characterFolders.filter(characterService.list()), characterFilterField, this::sheetLabel));
    }

    void refreshMobList() {
        searchNames.keySet().removeIf(k -> k.startsWith("M:"));
        mobListView.getItems().setAll(filtered(mobFolders.filter(mobService.list()), mobFilterField, this::mobLabel));
    }

    void onOpenMobFromMesa(String name) {
        try {
            MobSheet mob = mobService.open(name);
            openMobView(mob, null);
            logEntries.add(LogEntry.system("Ficha de monstro aberta: " + mob.getName()));
        } catch (IOException ex) {
            showError("Não foi possível abrir: " + ex.getMessage());
        } catch (RuntimeException ex) {
            showError("Esse arquivo não é uma ficha de monstro válida: " + ex.getMessage());
        }
    }

    /** Mesmo padrao de onTraitClicked, mas pra ficha de monstro. */
    private void onMobTraitClicked(MobSheet mob, CharacterTrait trait) {
        String text = mob.getName() + " usa " + trait.toChatText();
        if (networkService.isConnected()) {
            networkService.sendChat(text);
        } else {
            logEntries.add(LogEntry.chat(networkService.getPlayerName(), text));
        }
    }

    // ==================================================================
    // Acoes - iniciativa
    // ==================================================================

    /** Ordem = iniciativa atual dos tokens (EncounterService.order); quem esta
     * na vez vem do Encounter da cena (sincronizado pela rede). */
    // ---------------- barra de cima: fila de cenas e jogadores

    private final HBox sceneStrip = new HBox(4);
    private final HBox playersStrip = new HBox(-6);
    /** Quantas cenas da fila aparecem na barra (depois da atual). */
    static final int SCENE_STRIP_MAX = 4;

    /**
     * A fila de cenas da sessao na barra de cima (so o mestre): a atual (com o olho: os jogadores veem ou nao) e as
     * proximas da fila. Clicar abre pra todos; botao direito: abrir escondida, tirar da fila. "▶" passa pra proxima.
     */
    void refreshSceneStrip() {
        sceneStrip.getChildren().clear();
        boolean gm = networkService.isGm();
        sceneStrip.setVisible(gm);
        sceneStrip.setManaged(gm);
        if (!gm || sceneService == null || sceneQueueStore == null) return;
        boolean hidden = sceneService.getScene().isHiddenFromPlayers();
        String currentName = currentMapName != null ? currentMapName
                : (sceneService.getScene().getName() == null || sceneService.getScene().getName().isBlank()
                ? "Cena sem nome" : sceneService.getScene().getName());
        if (sideViewing && networkService.isConnected()) {
            // olhando a cena de um jogador separado: deixa claro e da o caminho de volta
            List<String> there = new ArrayList<>();
            networkService.getPlayerScenes().forEach((p, k) -> { if (k.equals(currentMapName)) there.add(p); });
            Label side = new Label("Cena separada: " + currentName + (there.isEmpty() ? "" : " (" + String.join(", ", there) + ")"),
                    com.vttcaseiro.view.Icons.icon("party", 13));
            side.getStyleClass().addAll("scene-chip", "scene-chip-current", "scene-chip-side");
            side.setTooltip(new Tooltip("Você está vendo a cena de quem foi separado do grupo. O grupo continua na outra cena."));
            Button back = new Button("Voltar pro grupo");
            back.getStyleClass().add("button-flat");
            back.setOnAction(e -> {
                flushSceneAutosave();
                networkService.sendGmView(null);
            });
            sceneStrip.getChildren().addAll(side, back);
            return;
        }
        Label current = new Label(currentName, com.vttcaseiro.view.Icons.icon(hidden ? "hidden" : "eye", 13));
        current.getStyleClass().addAll("scene-chip", "scene-chip-current");
        if (hidden) current.getStyleClass().add("scene-chip-hidden");
        current.setTooltip(new Tooltip(hidden ? "Cena atual, escondida dos jogadores (eles veem o aviso)"
                : "Cena atual: é a que os jogadores estão vendo"));
        current.setOnMouseClicked(e -> {
            javafx.scene.control.ContextMenu m = new javafx.scene.control.ContextMenu();
            javafx.scene.control.MenuItem toggle = new javafx.scene.control.MenuItem(hidden ? "Mostrar aos jogadores" : "Esconder dos jogadores");
            toggle.setOnAction(a -> setSceneHidden(!hidden));
            javafx.scene.control.MenuItem config = new javafx.scene.control.MenuItem("Configurar cena (grade, tamanho)...");
            config.setOnAction(a -> showSceneConfig());
            javafx.scene.control.MenuItem swap = new javafx.scene.control.MenuItem("Trocar a imagem do mapa...");
            swap.setOnAction(a -> onChangeMapImage());
            javafx.scene.control.MenuItem floorsItem = new javafx.scene.control.MenuItem("Andares...");
            floorsItem.setOnAction(a -> showFloorsDialog());
            javafx.scene.control.MenuItem list = new javafx.scene.control.MenuItem("Ver em Mundo > Cenas");
            list.setOnAction(a -> openPanel("Mapa"));
            m.getItems().addAll(toggle, config, swap, floorsItem, weatherMenu(), list);
            m.show(current, javafx.geometry.Side.BOTTOM, 0, 4);
        });
        sceneStrip.getChildren().add(current);
        List<String> queue = sceneQueueStore.load();
        int at = currentMapName == null ? -1 : queue.indexOf(currentMapName);
        List<String> upcoming = new ArrayList<>();
        for (int i = at + 1; i < queue.size() && upcoming.size() < SCENE_STRIP_MAX; i++) upcoming.add(queue.get(i));
        for (String name : upcoming) {
            Label chip = new Label(name);
            chip.getStyleClass().add("scene-chip");
            chip.setTooltip(new Tooltip("Próxima na fila. Clique: abrir pra todos. Botão direito: mais opções."));
            chip.setOnMouseClicked(e -> {
                if (e.getButton() == javafx.scene.input.MouseButton.SECONDARY) {
                    javafx.scene.control.ContextMenu m = new javafx.scene.control.ContextMenu();
                    javafx.scene.control.MenuItem open = new javafx.scene.control.MenuItem("Abrir pra todos");
                    open.setOnAction(a -> { onOpenMapFromMesa(name); refreshSceneStrip(); });
                    javafx.scene.control.MenuItem prep = new javafx.scene.control.MenuItem("Abrir escondida (preparar)");
                    prep.setOnAction(a -> { onOpenMapHidden(name); refreshSceneStrip(); });
                    javafx.scene.control.MenuItem drop = new javafx.scene.control.MenuItem("Tirar da fila");
                    drop.setOnAction(a -> {
                        List<String> q = sceneQueueStore.load();
                        q.remove(name);
                        sceneQueueStore.save(q);
                        refreshSceneStrip();
                    });
                    m.getItems().addAll(open, prep, drop);
                    m.show(chip, e.getScreenX(), e.getScreenY());
                } else {
                    onOpenMapFromMesa(name);
                    refreshSceneStrip();
                }
            });
            sceneStrip.getChildren().add(chip);
        }
        int rest = queue.size() - (at + 1) - upcoming.size();
        if (rest > 0) {
            Label more = new Label("+" + rest);
            more.getStyleClass().add("scene-more");
            sceneStrip.getChildren().add(more);
        }
        if (!upcoming.isEmpty()) {
            Button next = new Button(null, com.vttcaseiro.view.Icons.icon("next", 13));
            next.getStyleClass().addAll("button-flat", "scene-next");
            next.setTooltip(new Tooltip("Próxima cena: abre pra todos a seguinte da fila"));
            next.setOnAction(e -> {
                java.util.Optional<String> n = com.vttcaseiro.service.SceneQueue.next(sceneQueueStore.load(), currentMapName);
                n.ifPresent(this::onOpenMapFromMesa);
                refreshSceneStrip();
            });
            sceneStrip.getChildren().add(next);
        }
        Button add = new Button(null, com.vttcaseiro.view.Icons.icon("add", 13));
        add.getStyleClass().addAll("button-flat", "scene-next");
        add.setTooltip(new Tooltip(queue.isEmpty() ? "Montar a fila de cenas da sessão (Mundo > Cenas)"
                : "Pôr mais cenas na fila (Mundo > Cenas)"));
        add.setOnAction(e -> openPanel("Mapa"));
        sceneStrip.getChildren().add(add);
    }

    /** Bolinhas dos conectados, cada um com a sua cor (a mesma sempre pro mesmo nome). */
    void refreshPlayersStrip() {
        playersStrip.getChildren().clear();
        List<String> online = new ArrayList<>(networkService.getOnlinePlayers());
        boolean show = networkService.isConnected() && !online.isEmpty();
        playersStrip.setVisible(show);
        playersStrip.setManaged(show);
        if (!show) return;
        for (String who : online) {
            boolean gm = who.endsWith("(mestre)");
            String name = who.replaceAll("\\s*\\(mestre\\)$", "").trim();
            StackPane dot = new StackPane();
            dot.getStyleClass().add("player-dot");
            dot.setStyle("-fx-background-color: " + playerColor(name) + ";");
            Label initial = new Label(name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase());
            initial.getStyleClass().add("player-dot-initial");
            dot.getChildren().add(initial);
            if (gm) dot.getStyleClass().add("player-dot-gm");
            String away = gm ? null : networkService.getPlayerScenes().get(name);
            if (away != null) dot.getStyleClass().add("player-dot-away");
            String afk = networkService.getAwayPlayers().get(name);
            if (afk != null) dot.getStyleClass().add("player-dot-afk");
            boolean me = name.equals(networkService.getPlayerName());
            String tip = away == null ? who : who + " -- separado, em: " + away;
            if (afk != null) tip += " -- ausente" + (afk.isBlank() ? "" : ": " + afk);
            if (me) tip += afk != null ? "\nClique: voltei." : "\nClique: marcar que saí um pouco (ou /ausente recado no chat).";
            Tooltip.install(dot, new Tooltip(tip));
            if (me) {
                dot.setCursor(javafx.scene.Cursor.HAND);
                dot.setOnMouseClicked(e -> {
                    if (afk != null) {
                        setAway(false, null);
                        return;
                    }
                    TextInputDialog ask = new TextInputDialog("");
                    ask.setTitle("Ausente");
                    ask.setHeaderText(null);
                    ask.setContentText("Recado (opcional, ex.: volto em 10 min):");
                    ask.showAndWait().ifPresent(n -> setAway(true, n));
                });
            } else if (!gm && networkService.isGm()) {
                dot.setCursor(javafx.scene.Cursor.HAND);
                dot.setOnMouseClicked(e -> splitMenu(name, away).show(dot, javafx.geometry.Side.BOTTOM, 0, 4));
            }
            playersStrip.getChildren().add(dot);
        }
    }

    // ---------------- camera guiada pelo mestre

    /** Submenu "Clima no mapa": chuva, tempestade, neve, neblina, cinzas (pra todos). */
    javafx.scene.control.Menu weatherMenu() {
        javafx.scene.control.Menu menu = new javafx.scene.control.Menu("Clima no mapa");
        String[][] opts = {{"", "Nenhum"}, {"chuva", "Chuva"}, {"tempestade", "Tempestade (com raios)"}, {"neve", "Neve"},
                {"neblina", "Neblina"}, {"cinzas", "Cinzas e brasas"}};
        javafx.scene.control.ToggleGroup group = new javafx.scene.control.ToggleGroup();
        String now = sceneService.getScene().getWeather();
        for (String[] o : opts) {
            javafx.scene.control.RadioMenuItem it = new javafx.scene.control.RadioMenuItem(o[1]);
            it.setToggleGroup(group);
            it.setSelected(o[0].equals(now));
            it.setOnAction(e -> setSceneWeather(o[0]));
            menu.getItems().add(it);
        }
        return menu;
    }

    /** Muda o clima da cena aberta: aqui, na TV e pra todos (vai com a cena). */
    void setSceneWeather(String kind) {
        sceneService.getScene().setWeather(kind);
        mapView.setWeather(sceneService.getScene().getWeather());
        if (tvView != null) tvView.setWeather(sceneService.getScene().getWeather());
        if (networkService.isGm() && networkService.isConnected()) networkService.sendSceneUpdate(sceneService.getScene()); // ninguem perde a vista
        scheduleSceneAutosave();
        logEntries.add(LogEntry.system(kind.isEmpty() ? "Clima do mapa desligado." : "Clima no mapa: " + kind + "."));
    }

    // ---------------- tela da mesa pra TV (jogo presencial)

    private Stage tvStage;
    private MapView tvView;
    private final javafx.animation.PauseTransition tvRefresh = new javafx.animation.PauseTransition(javafx.util.Duration.millis(60));
    private boolean tvListening;

    /**
     * Segunda janela com o mapa como os jogadores veem (visao do grupo, escuro, neblina, sem o oculto), seguindo a
     * camera do mestre. Arraste pra TV/segundo monitor; clique duplo (ou F11) liga a tela cheia.
     */
    void openTvWindow() {
        if (tvStage != null) {
            tvStage.toFront();
            return;
        }
        tvStage = new Stage();
        tvStage.setTitle("Customizr - Tela da mesa");
        com.vttcaseiro.view.Icons.applyTo(tvStage);
        StackPane root = new StackPane();
        root.setStyle("-fx-background-color: #000000;");
        Scene sc = new Scene(root, 1280, 720);
        sc.getStylesheets().add(getClass().getResource("/style.css").toExternalForm());
        tvStage.setScene(sc);
        buildTvView(root);
        sc.setOnKeyPressed(k -> {
            if (k.getCode() == javafx.scene.input.KeyCode.F11) tvStage.setFullScreen(!tvStage.isFullScreen());
        });
        root.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) tvStage.setFullScreen(!tvStage.isFullScreen());
        });
        tvStage.setFullScreenExitHint("Esc sai da tela cheia");
        tvStage.setOnHidden(e -> {
            if (tvView != null) tvView.release();
            tvView = null;
            tvProgress = null;
            tvPause = null;
            tvStory = null;
            tvStage = null;
        });
        if (!tvListening) {
            tvListening = true;
            tvRefresh.setOnFinished(e -> refreshTv());
            sceneService.addListener(new SceneService.SceneChangeListener() {
                @Override public void onTokenAdded(TokenModel t) { tvRefresh.playFromStart(); }
                @Override public void onTokenMoved(TokenModel t) { tvRefresh.playFromStart(); }
                @Override public void onTokenRemoved(TokenModel t) { tvRefresh.playFromStart(); }
                @Override public void onTokenUpdated(TokenModel t) { tvRefresh.playFromStart(); }
                @Override public void onFogChanged() { tvRefresh.playFromStart(); }
                @Override public void onWallsChanged() { tvRefresh.playFromStart(); }
                @Override public void onDrawingsChanged() { tvRefresh.playFromStart(); }
                @Override public void onPinsChanged() { tvRefresh.playFromStart(); }
                @Override public void onObjectsChanged() { tvRefresh.playFromStart(); }
                @Override public void onGridChanged() { tvRefresh.playFromStart(); }
                @Override public void onSceneReplaced(SceneModel s) {
                    Platform.runLater(() -> { if (tvStage != null) buildTvView((StackPane) tvStage.getScene().getRoot()); });
                }
            });
        }
        tvStage.show();
        Platform.runLater(this::syncTvView);
        logEntries.add(LogEntry.system("Tela da mesa aberta: arraste a janela pra TV e dê clique duplo pra tela cheia. "
                + "Ela mostra o que os jogadores veem e segue a sua câmera."));
    }

    private void buildTvView(StackPane root) {
        if (tvView != null) tvView.release();
        tvView = new MapView(sceneService.getScene(), imageAssetService);
        tvView.setPlayerScreen(true);
        tvView.setLightMode(lightMode());
        tvView.setViewFloor(tvFloor());
        tvView.setCameraLocked(true); // quem manda na camera e o mestre
        if (tvProgress == null) tvProgress = new com.vttcaseiro.view.ProgressPanel(null, () -> false);
        if (tvPause == null) {
            tvPause = pauseText();
            tvPause.getStyleClass().add("pause-banner");
            tvPause.setVisible(tablePaused);
        }
        if (tvStory == null) {
            tvStory = new com.vttcaseiro.view.StoryView(this::storyImage, () -> false, null);
            tvStory.show(storyNow);
        }
        root.getChildren().setAll(tvView, tvProgress, tvStory, tvPause);
        StackPane.setAlignment(tvProgress, Pos.BOTTOM_RIGHT);
        StackPane.setMargin(tvProgress, new Insets(0, 24, 24, 0));
        refreshProgress();
        Platform.runLater(this::syncTvView);
    }

    private void refreshTv() {
        if (tvView == null) return;
        tvView.rebuildTokens();
        tvView.redrawWalls();
        tvView.redrawDrawings();
        tvView.redrawPins();
        tvView.redrawObjects();
        tvView.redrawZones();
        tvView.redrawFog();
        tvView.updateVision();
    }

    /** A TV mostra o mesmo pedaco do mapa que o mestre esta olhando. */
    private void syncTvView() {
        if (tvView == null || mapView == null) return;
        double[] c = mapView.viewCenter();
        tvView.applyView(c[0], c[1], mapView.getZoom());
    }

    // ---------------- barra de acoes do token escolhido

    private final HBox actionBar = new HBox(6);
    private String actionBarKey;
    /** Mais que isso na barra vai pro menu "Mais". */
    static final int ACTION_BAR_MAX = 8;

    /** Um token so escolhido, que eu controlo: os ataques e magias da ficha dele a um clique. */
    void refreshActionBar() {
        if (table == null || characterService == null || mobService == null) return; // mesa ainda carregando
        List<TokenModel> sel = mapView.getSelectedTokens();
        TokenModel t = sel.size() == 1 ? sel.get(0) : null;
        CharacterSheet sheet = null;
        MobSheet mob = null;
        if (t != null && table.canControl(t)) {
            if (t.getFormId() != null) { // na forma, os ataques sao os dela (so aparece se a ficha dela esta aqui)
                mob = mobService.findById(t.getFormId()).orElse(null);
            } else if (t.getCharacterSheetId() != null) {
                sheet = characterService.findOpen(t.getCharacterSheetId())
                        .or(() -> characterService.findById(t.getCharacterSheetId())).orElse(null);
            } else if (t.getMobSheetId() != null && networkService.isGm()) {
                mob = mobService.findById(t.getMobSheetId()).orElse(null);
            }
        }
        List<Object[]> items = new ArrayList<>(); // {icone, texto, dica, acao(MouseEvent)}
        if (sheet != null && !sheet.usesTemplate()) {
            CharacterSheet s = sheet;
            for (com.vttcaseiro.character.Attack a : s.getAttacks()) {
                if (a.attackBonus().isEmpty() && a.damageExpression().isEmpty()) continue;
                String bonus = a.attackBonus().isPresent() ? " " + signed(a.attackBonus().getAsInt()) : "";
                items.add(new Object[]{"combat", a.getName() + bonus,
                        a.getName() + (a.damageSummary().isBlank() ? "" : ": " + a.damageSummary())
                                + " -- acerto e dano juntos (alvos marcados: compara com a CA)",
                        (java.util.function.Consumer<javafx.scene.input.MouseEvent>) e ->
                                sheetActions.attack(s, a, modeFrom(e), false)});
            }
            List<com.vttcaseiro.character.PreparedSpell> spells = new ArrayList<>(s.getSpells());
            spells.sort(java.util.Comparator.comparingInt(com.vttcaseiro.character.PreparedSpell::getLevel));
            for (com.vttcaseiro.character.PreparedSpell sp : spells) {
                if (sp.getDice().isBlank() && !sp.isSpellAttack() && sp.getSaveAbility().isBlank()) continue;
                items.add(new Object[]{"spark", sp.getName() + (sp.getLevel() > 0 ? " (" + sp.getLevel() + ")" : ""),
                        sp.getName() + (sp.getLevel() > 0 ? " -- gasta um espaço de nível " + sp.getLevel() + " ou maior" : " -- truque"),
                        (java.util.function.Consumer<javafx.scene.input.MouseEvent>) e -> {
                            if (com.vttcaseiro.view.CharacterSheetView.castSpell(s, sp, sheetActions, stage, false)) sheetEdited(s);
                        }});
            }
        } else if (mob != null && !mob.usesTemplate()) {
            MobSheetView.Actions acts = mobActionsFor(mob, t);
            String name = t.getName() != null ? t.getName() : mob.getName();
            for (com.vttcaseiro.character.Attack a : mob.getAttacks()) {
                if (a.attackBonus().isEmpty() && a.damageParts().isEmpty()) continue;
                items.add(new Object[]{"combat", a.getName() + (a.attackBonus().isPresent() ? " " + signed(a.attackBonus().getAsInt()) : ""),
                        a.getName() + (a.damageSummary().isBlank() ? "" : ": " + a.damageSummary())
                                + " -- acerto e dano juntos, rolagem escondida, como na ficha",
                        (java.util.function.Consumer<javafx.scene.input.MouseEvent>) e -> acts.attack(a, modeFrom(e), true)});
            }
            for (com.vttcaseiro.character.CharacterTrait tr : mob.getActions()) {
                String desc = tr.getDescription() == null ? "" : tr.getDescription();
                var bonus = com.vttcaseiro.mob.MobAttack.attackBonus(desc);
                // a acao em texto vira ataque montado: todos os danos ("mais 2d6 fogo"), cada um com o tipo dele
                var built = com.vttcaseiro.mob.MobAttack.toAttack(tr.getName(), desc).orElse(null);
                if (built == null || (bonus.isEmpty() && built.damageParts().isEmpty())) continue;
                items.add(new Object[]{"combat", tr.getName() + (bonus.isPresent() ? " " + signed(bonus.getAsInt()) : ""),
                        tr.getName() + (built.damageSummary().isBlank() ? "" : ": " + built.damageSummary())
                                + " -- rolagem escondida, como na ficha",
                        (java.util.function.Consumer<javafx.scene.input.MouseEvent>) e -> acts.attack(built, modeFrom(e), true)});
            }
        }
        boolean show = t != null && (sheet != null || mob != null);
        StringBuilder key = new StringBuilder(show ? t.getId() : "");
        for (Object[] it : items) key.append('|').append(it[1]);
        if (java.util.Objects.equals(key.toString(), actionBarKey)) return;
        actionBarKey = key.toString();
        actionBar.getChildren().clear();
        actionBar.setVisible(show);
        actionBar.setManaged(show);
        if (!show) return;
        Label who = new Label(t.getName());
        who.getStyleClass().add("action-bar-name");
        actionBar.getChildren().add(who);
        javafx.scene.control.MenuButton more = new javafx.scene.control.MenuButton("Mais");
        more.getStyleClass().add("action-bar-button");
        for (int i = 0; i < items.size(); i++) {
            Object[] it = items.get(i);
            @SuppressWarnings("unchecked")
            java.util.function.Consumer<javafx.scene.input.MouseEvent> act = (java.util.function.Consumer<javafx.scene.input.MouseEvent>) it[3];
            if (i < ACTION_BAR_MAX) {
                Button b = new Button((String) it[1], com.vttcaseiro.view.Icons.icon((String) it[0], 13));
                b.getStyleClass().add("action-bar-button");
                b.setTooltip(new Tooltip(it[2] + "\nShift+clique: vantagem · Ctrl+clique: desvantagem"));
                b.setOnMouseClicked(e -> {
                    if (e.getButton() == javafx.scene.input.MouseButton.PRIMARY) act.accept(e);
                });
                actionBar.getChildren().add(b);
            } else {
                javafx.scene.control.MenuItem mi = new javafx.scene.control.MenuItem((String) it[1]);
                mi.setOnAction(e -> act.accept(null));
                more.getItems().add(mi);
            }
        }
        if (!more.getItems().isEmpty()) actionBar.getChildren().add(more);
        if (items.isEmpty()) {
            Label none = new Label("Sem ataques na ficha");
            none.getStyleClass().add("label-muted");
            actionBar.getChildren().add(none);
        }
        Button init = new Button(null, com.vttcaseiro.view.Icons.icon("dice", 13));
        init.getStyleClass().addAll("action-bar-button", "action-bar-icon");
        init.setTooltip(new Tooltip("Rolar iniciativa"));
        init.setOnAction(e -> tokenActions.rollInitiative(t));
        Button open = new Button(null, com.vttcaseiro.view.Icons.icon("sheet", 13));
        open.getStyleClass().addAll("action-bar-button", "action-bar-icon");
        open.setTooltip(new Tooltip("Abrir a ficha"));
        open.setOnAction(e -> tokenActions.openSheet(t));
        actionBar.getChildren().addAll(init, open);
    }

    private static com.vttcaseiro.character.RollMode modeFrom(javafx.scene.input.MouseEvent e) {
        if (e == null) return com.vttcaseiro.character.RollMode.NORMAL;
        if (e.isShiftDown()) return com.vttcaseiro.character.RollMode.ADVANTAGE;
        if (e.isControlDown()) return com.vttcaseiro.character.RollMode.DISADVANTAGE;
        return com.vttcaseiro.character.RollMode.NORMAL;
    }

    private static String signed(int n) {
        return n >= 0 ? "+" + n : String.valueOf(n);
    }

    /** A ficha mudou fora da janela dela (magia pela barra): salva, sincroniza e atualiza a janela aberta. */
    void sheetEdited(CharacterSheet sheet) {
        sheetActions.sheetChanged(sheet);
        try {
            sheetActions.save(sheet);
        } catch (Exception ex) {
            logEntries.add(LogEntry.error("Não deu pra salvar a ficha: " + ex.getMessage()));
        }
        CharacterSheetView view = openSheetViews.get(sheet.getId());
        if (view != null) view.reload(sheet);
    }

    /** Area da magia: a que veio na ficha, ou a do compendio com o mesmo nome (fichas antigas). */
    com.vttcaseiro.service.SpellArea spellAreaOf(com.vttcaseiro.character.PreparedSpell spell) {
        com.vttcaseiro.service.SpellArea a = com.vttcaseiro.service.SpellArea.of(spell);
        if (a != null || compendiumService == null || spell.getName() == null || spell.getName().isBlank()) return a;
        try {
            for (com.vttcaseiro.compendium.CompendiumEntry e : compendiumService.search(spell.getName())) {
                if (!spell.getName().equalsIgnoreCase(e.getName())) continue;
                a = com.vttcaseiro.service.SpellArea.parse(e.getSpellRange());
                if (a == null) a = com.vttcaseiro.service.SpellArea.parse(e.getFullText());
                if (a != null) return a;
            }
        } catch (RuntimeException ignored) {
            // compendio vazio ou estragado: sem area
        }
        return null;
    }

    /** Mestre esta olhando uma cena separada (de um jogador sozinho), nao a do grupo. */
    private boolean sideViewing;
    /** Nome da cena do grupo (pra saber de onde um portal sai mesmo olhando uma cena separada). */
    private String groupMapName;

    /** Estou olhando a cena onde a zona disparou? (null = a do grupo) */
    private boolean viewingScene(String sceneKey) {
        return sceneKey == null ? !sideViewing : sideViewing && sceneKey.equals(currentMapName);
    }

    /**
     * Um token entrou numa zona (o servidor avisa; offline, o proprio programa). Armadilha: aviso com o botao de
     * rolar a salvaguarda. Portal: leva o jogador dono do token pra cena de destino, com o token. Aviso: o texto pro
     * mestre (e pro jogador, se marcado).
     */
    void onZoneEntered(com.vttcaseiro.model.MapZone zone, TokenModel token, String sceneKey, String owner) {
        if (!networkService.isGm()) return;
        boolean here = viewingScene(sceneKey);
        com.vttcaseiro.model.MapZone local = here ? sceneService.getScene().findZone(zone.getId()).orElse(null) : null;
        if (local != null && zone.isOnce()) {
            local.setTriggered(true);
            mapView.redrawZones();
            scheduleSceneAutosave();
        }
        TokenModel live = here ? sceneService.getScene().findToken(token.getId()).orElse(token) : token;
        String where = sceneKey == null ? "" : " (cena separada \"" + sceneKey + "\")";
        String who = live.getName() + (owner == null ? "" : " (" + owner + ")");
        if (zone.isTellPlayer() && owner != null && !zone.getText().isBlank()) {
            onChatInput("/w \"" + owner + "\" " + zone.getText());
        }
        switch (zone.getKind()) {
            case com.vttcaseiro.model.MapZone.PORTAL -> {
                String target = zone.getTargetScene();
                Integer floor = zone.getTargetFloor();
                if (floor != null && !here) {
                    logEntries.add(LogEntry.system(who + " entrou na escada \"" + zone.label() + "\"" + where
                            + ". Abra essa cena pra trocar o andar dele."));
                } else if (floor != null && sceneService.getScene().hasFloors()) {
                    if (networkService.isConnected() && networkService.getHostPort() <= 0) return; // quem hospeda leva (senao iriam dois pedidos)
                    table.editToken(live, t -> t.setFloor(sceneService.getScene().knownFloor(floor)));
                    tell(live, live.getName() + " foi pra \"" + sceneService.getScene().findFloor(floor).map(Main::floorName).orElse("base") + "\".");
                } else if (target == null) {
                    logEntries.add(LogEntry.system(who + " entrou no portal \"" + zone.label() + "\", que não leva a lugar nenhum (edite a zona)."));
                } else if (!networkService.isConnected()) {
                    logEntries.add(LogEntry.system(who + " entrou no portal pra \"" + target + "\". (Jogando sozinho: abra a cena quando quiser.)"));
                } else if (owner == null) {
                    logEntries.add(LogEntry.system(live.getName() + " entrou no portal pra \"" + target + "\" (token sem jogador: fica onde está)."));
                } else {
                    String from = sceneKey != null ? sceneKey : groupMapName;
                    sendPlayerThroughPortal(owner, target, live, from);
                }
            }
            case com.vttcaseiro.model.MapZone.NOTE -> logEntries.add(LogEntry.system("Aviso \"" + zone.label() + "\"" + where
                    + ": " + who + " entrou. " + zone.getText()));
            case com.vttcaseiro.model.MapZone.SOUND -> {
                com.vttcaseiro.model.AudioCommand cmd = zoneSound(zone);
                if (cmd != null) {
                    if (com.vttcaseiro.model.AudioCommand.MUSIC.equals(cmd.getChannel())) soundUi.playlist.clear(); // a zona manda na musica agora
                    gmAudio(cmd);
                }
                logEntries.add(LogEntry.system("Som \"" + zone.label() + "\"" + where + ": " + who + " entrou"
                        + (cmd == null ? "." : cmd.isStop() ? " (parou o som)." : " (" + zone.getSoundName() + ").")
                        + (zone.getText().isBlank() ? "" : " " + zone.getText())));
            }
            default -> {
                // armadilha
                String detail = "Salvaguarda de " + zone.getAbility() + " CD " + zone.getDc()
                        + (zone.getDamage().isBlank() ? "" : ", " + zone.getDamage()
                        + (zone.getDamageType().isBlank() ? "" : " de " + zone.getDamageType())
                        + (zone.isHalfOnSave() ? " (metade se passar)" : ""));
                logEntries.add(LogEntry.system("Armadilha \"" + zone.label() + "\"" + where + ": " + who + " entrou. " + detail));
                Alert a = new Alert(Alert.AlertType.WARNING);
                a.initOwner(stage);
                a.setTitle("Armadilha");
                a.setHeaderText(who + " entrou em \"" + zone.label() + "\"" + where);
                a.setContentText(detail + (zone.getText().isBlank() ? "" : "\n\n" + zone.getText())
                        + (here ? "" : "\n\nAbra essa cena pra rolar a salvaguarda pelo programa."));
                javafx.scene.control.ButtonType roll = new javafx.scene.control.ButtonType("Rolar salvaguarda",
                        javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
                javafx.scene.control.ButtonType ok = new javafx.scene.control.ButtonType("Só avisar",
                        javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE);
                if (here) a.getButtonTypes().setAll(roll, ok);
                else a.getButtonTypes().setAll(ok);
                a.setOnHidden(e -> {
                    if (a.getResult() == roll) table.trapSave(zone, live);
                });
                a.show(); // nao trava a mesa
            }
        }
    }

    /** O que a zona de som toca (null = nada: efeito sem som escolhido). */
    static com.vttcaseiro.model.AudioCommand zoneSound(com.vttcaseiro.model.MapZone zone) {
        String ch = zone.getSoundChannel();
        if (zone.getSoundId() == null) {
            return com.vttcaseiro.model.AudioCommand.SFX.equals(ch) ? null : com.vttcaseiro.model.AudioCommand.stop(ch);
        }
        return com.vttcaseiro.model.AudioCommand.play(ch, zone.getSoundId(), zone.getSoundName());
    }

    /** Portal: o jogador vai pra cena de destino e o token dele vai junto (aparece perto do portal de volta). */
    private void sendPlayerThroughPortal(String owner, String target, TokenModel token, String fromScene) {
        try {
            SceneModel scene = !sideViewing && target.equals(currentMapName) ? sceneService.getScene() : mesaService.loadMap(target);
            imageAssetService.migrateInlineImages(scene);
            TokenModel moving = com.vttcaseiro.service.UndoService.copy(token);
            double[] at = com.vttcaseiro.service.ZoneRules.arrivalPoint(scene, fromScene, moving);
            if (at != null) {
                moving.setX(at[0]);
                moving.setY(at[1]);
            }
            networkService.sendSplitScene(owner, target, scene, moving);
            logEntries.add(LogEntry.system(owner + " passou pelo portal pra \"" + target + "\"."));
        } catch (IOException | RuntimeException ex) {
            showError("O portal leva pra \"" + target + "\", mas não deu pra abrir essa cena: " + ex.getMessage());
        }
    }

    /** Janela de criar/editar uma zona. Devolve true se confirmou (a zona ja vem alterada). */
    boolean editZoneDialog(com.vttcaseiro.model.MapZone z, boolean creating) {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
        d.initOwner(stage);
        d.setTitle(creating ? "Nova zona" : "Editar zona");
        d.setHeaderText(null);
        String[] labels = {"Armadilha", "Portal / escada (outra cena ou andar)", "Área de dano (começo do turno)",
                "Terreno difícil", "Aviso", "Som (efeito, música ou ambiente)"};
        javafx.scene.control.ComboBox<String> kind = new javafx.scene.control.ComboBox<>(
                javafx.collections.FXCollections.observableArrayList(labels));
        int k = java.util.Arrays.asList(com.vttcaseiro.model.MapZone.KINDS).indexOf(z.getKind());
        kind.getSelectionModel().select(Math.max(0, k));
        TextField name = new TextField(z.getName());
        name.setPromptText("Ex.: Fosso com estacas");
        javafx.scene.control.ComboBox<String> ability = new javafx.scene.control.ComboBox<>(
                javafx.collections.FXCollections.observableArrayList("FOR", "DES", "CON", "INT", "SAB", "CAR"));
        ability.getSelectionModel().select(z.getAbility());
        javafx.scene.control.Spinner<Integer> dc = new javafx.scene.control.Spinner<>(1, 40, z.getDc());
        dc.setEditable(true);
        dc.setPrefWidth(80);
        TextField damage = new TextField(z.getDamage());
        damage.setPromptText("2d6");
        damage.setPrefWidth(90);
        TextField damageType = new TextField(z.getDamageType());
        damageType.setPromptText("perfurante");
        CheckBox half = new CheckBox("Metade do dano se passar");
        half.setSelected(z.isHalfOnSave());
        javafx.scene.control.ComboBox<String> target = new javafx.scene.control.ComboBox<>(
                javafx.collections.FXCollections.observableArrayList(mesaService.listMaps()));
        target.setEditable(false);
        if (z.getTargetScene() != null) target.getSelectionModel().select(z.getTargetScene());
        javafx.scene.control.TextArea text = new javafx.scene.control.TextArea(z.getText());
        text.setPrefRowCount(3);
        text.setWrapText(true);
        text.setPromptText("O que acontece (só o mestre vê, a não ser que marque abaixo)");
        CheckBox tell = new CheckBox("Mandar esse texto pro jogador que entrar");
        tell.setSelected(z.isTellPlayer());
        CheckBox once = new CheckBox("Dispara uma vez só (depois fica desarmada)");
        once.setSelected(z.isOnce());
        CheckBox rearm = new CheckBox("Armar de novo");
        rearm.setVisible(z.isTriggered());
        rearm.setManaged(z.isTriggered());
        CheckBox visible = new CheckBox("Jogadores veem a zona no mapa");
        visible.setSelected(z.isVisibleToPlayers());
        List<com.vttcaseiro.model.SoundEntry> sounds = new ArrayList<>();
        try {
            if (soundIndex != null) sounds.addAll(soundIndex.load());
        } catch (RuntimeException ignored) {
            // biblioteca de sons estragada: so da pra parar
        }
        javafx.scene.control.ComboBox<String> sound = new javafx.scene.control.ComboBox<>();
        sound.getItems().add("(parar o que está tocando)");
        int soundSel = 0;
        for (int i = 0; i < sounds.size(); i++) {
            sound.getItems().add(sounds.get(i).getName());
            if (sounds.get(i).getId().equals(z.getSoundId())) soundSel = i + 1;
        }
        if (z.getSoundId() != null && soundSel == 0) {
            sound.getItems().add(z.getSoundName().isBlank() ? "(som que saiu da biblioteca)" : z.getSoundName());
            soundSel = sound.getItems().size() - 1;
        }
        sound.getSelectionModel().select(soundSel);
        String[] channels = {com.vttcaseiro.model.AudioCommand.SFX, com.vttcaseiro.model.AudioCommand.MUSIC,
                com.vttcaseiro.model.AudioCommand.AMBIENT};
        javafx.scene.control.ComboBox<String> channel = new javafx.scene.control.ComboBox<>(javafx.collections.FXCollections
                .observableArrayList("Efeito (toca uma vez)", "Trocar a música", "Trocar o ambiente (em loop)"));
        channel.getSelectionModel().select(Math.max(0, java.util.Arrays.asList(channels).indexOf(z.getSoundChannel())));
        CheckBox playersOnly = new CheckBox("Só com token de jogador (monstro andando não dispara)");
        playersOnly.setSelected(z.isPlayersOnly());
        Label soundHint = new Label(sounds.isEmpty() ? "Traga sons na aba Som pra escolher aqui." : "Toca pra todos, como na aba Som.");
        soundHint.getStyleClass().add("label-muted");

        javafx.scene.layout.GridPane g = new javafx.scene.layout.GridPane();
        g.setHgap(8);
        g.setVgap(8);
        g.setPadding(new Insets(10));
        int row = 0;
        g.addRow(row++, new Label("Tipo"), kind);
        g.addRow(row++, new Label("Nome"), name);
        HBox save = new HBox(6, ability, new Label("CD"), dc);
        save.setAlignment(Pos.CENTER_LEFT);
        Label saveL = new Label("Salvaguarda");
        g.addRow(row++, saveL, save);
        HBox dmg = new HBox(6, damage, damageType);
        Label dmgL = new Label("Dano");
        g.addRow(row++, dmgL, dmg);
        g.add(half, 1, row++);
        Label targetL = new Label("Leva pra");
        g.addRow(row++, targetL, target);
        SceneModel floorScene = sceneService.getScene();
        List<SceneModel.Floor> floorList = floorScene.getFloors();
        ComboBox<String> floorTo = new ComboBox<>();
        floorTo.getItems().add("Não muda de andar");
        for (SceneModel.Floor f : floorList) floorTo.getItems().add(floorName(f));
        floorTo.getSelectionModel().select(0);
        for (int i = 0; i < floorList.size(); i++) {
            if (Integer.valueOf(floorList.get(i).id).equals(z.getTargetFloor())) floorTo.getSelectionModel().select(i + 1);
        }
        floorTo.setTooltip(new Tooltip("Escada dentro desta cena: o token continua no mesmo lugar, no outro andar (vale no lugar da outra cena)."));
        Label floorToL = new Label("Andar");
        g.addRow(row++, floorToL, floorTo);
        Label soundL = new Label("Som");
        g.addRow(row++, soundL, sound);
        Label channelL = new Label("Como");
        g.addRow(row++, channelL, channel);
        g.add(soundHint, 1, row++);
        g.addRow(row++, new Label("Texto"), text);
        g.add(tell, 1, row++);
        g.add(once, 1, row++);
        g.add(rearm, 1, row++);
        g.add(visible, 1, row++);
        g.add(playersOnly, 1, row++);
        Runnable byKind = () -> {
            String kk = com.vttcaseiro.model.MapZone.KINDS[Math.max(0, kind.getSelectionModel().getSelectedIndex())];
            boolean trap = kk.equals(com.vttcaseiro.model.MapZone.TRAP);
            boolean portal = kk.equals(com.vttcaseiro.model.MapZone.PORTAL);
            boolean dmgZone = kk.equals(com.vttcaseiro.model.MapZone.DAMAGE);
            boolean terrain = kk.equals(com.vttcaseiro.model.MapZone.TERRAIN);
            for (javafx.scene.Node n : List.of(saveL, save, half)) { n.setVisible(trap); n.setManaged(trap); }
            for (javafx.scene.Node n : List.of(dmgL, dmg)) { n.setVisible(trap || dmgZone); n.setManaged(trap || dmgZone); }
            for (javafx.scene.Node n : List.of(targetL, target)) { n.setVisible(portal); n.setManaged(portal); }
            for (javafx.scene.Node n : List.of(floorToL, floorTo)) {
                n.setVisible(portal && !floorList.isEmpty());
                n.setManaged(portal && !floorList.isEmpty());
            }
            boolean soundZone = kk.equals(com.vttcaseiro.model.MapZone.SOUND);
            for (javafx.scene.Node n : List.of(soundL, sound, channelL, channel, soundHint)) {
                n.setVisible(soundZone);
                n.setManaged(soundZone);
            }
            playersOnly.setVisible(!terrain && !dmgZone);
            playersOnly.setManaged(!terrain && !dmgZone);
            once.setVisible(!terrain && !dmgZone);
            once.setManaged(!terrain && !dmgZone);
            if (creating) {
                visible.setSelected(terrain);
                once.setSelected(trap);
                playersOnly.setSelected(soundZone);
            }
            d.getDialogPane().getScene().getWindow().sizeToScene();
        };
        kind.setOnAction(e -> byKind.run());
        d.getDialogPane().setContent(g);
        d.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        d.setOnShown(e -> byKind.run());
        if (d.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return false;
        z.setKind(com.vttcaseiro.model.MapZone.KINDS[Math.max(0, kind.getSelectionModel().getSelectedIndex())]);
        z.setName(name.getText());
        z.setAbility(ability.getValue());
        z.setDc(dc.getValue());
        z.setDamage(damage.getText());
        z.setDamageType(damageType.getText());
        z.setHalfOnSave(half.isSelected());
        z.setTargetScene(target.getValue());
        int floorPick = floorTo.getSelectionModel().getSelectedIndex() - 1;
        if (!floorList.isEmpty()) z.setTargetFloor(floorPick < 0 ? null : floorList.get(floorPick).id);
        z.setText(text.getText());
        z.setTellPlayer(tell.isSelected());
        z.setOnce(once.isSelected());
        if (rearm.isSelected()) z.setTriggered(false);
        z.setVisibleToPlayers(visible.isSelected());
        z.setPlayersOnly(playersOnly.isSelected());
        z.setSoundChannel(channels[Math.max(0, channel.getSelectionModel().getSelectedIndex())]);
        int si = sound.getSelectionModel().getSelectedIndex();
        if (si <= 0) {
            z.setSoundId(null);
            z.setSoundName("");
        } else if (si <= sounds.size()) {
            z.setSoundId(sounds.get(si - 1).getId());
            z.setSoundName(sounds.get(si - 1).getName());
        } // senao: o som antigo que saiu da biblioteca fica como estava
        return true;
    }

    /** Menu da bolinha de um jogador (mestre): levar pra outra cena, trazer de volta, ver a cena dele. */
    javafx.scene.control.ContextMenu splitMenu(String player, String away) {
        javafx.scene.control.ContextMenu m = new javafx.scene.control.ContextMenu();
        javafx.scene.control.Menu send = new javafx.scene.control.Menu("Levar " + player + " pra cena...");
        List<String> maps;
        try {
            maps = mesaService.listMaps();
        } catch (RuntimeException ex) {
            maps = List.of();
        }
        for (String map : maps) {
            if (map.equals(away)) continue;
            javafx.scene.control.MenuItem it = new javafx.scene.control.MenuItem(map);
            it.setOnAction(e -> sendPlayerToScene(player, map));
            send.getItems().add(it);
        }
        if (send.getItems().isEmpty()) send.setDisable(true);
        m.getItems().add(send);
        javafx.scene.control.MenuItem asHim = new javafx.scene.control.MenuItem("Ver o mapa como " + player);
        asHim.setDisable(away != null && !away.equals(currentMapName));
        asHim.setOnAction(e -> viewAsPlayer(player));
        m.getItems().add(asHim);
        if (away != null) {
            javafx.scene.control.MenuItem back = new javafx.scene.control.MenuItem("Trazer " + player + " de volta pro grupo");
            back.setOnAction(e -> networkService.sendSplitScene(player, null, null));
            javafx.scene.control.MenuItem look = new javafx.scene.control.MenuItem("Ver a cena de " + player + " (" + away + ")");
            look.setOnAction(e -> {
                flushSceneAutosave();
                networkService.sendGmView(away);
            });
            m.getItems().addAll(back, look);
        }
        return m;
    }

    // ---------------- ver como um jogador

    private final HBox perspectiveBar = new HBox(8);
    /** "Conexao caiu. Reconectando..." no meio do mapa. */
    private final Label reconnectBanner = new Label();

    /** Mestre ve o mapa (visao, escuro, neblina, ocultos) como o jogador ve, pelos tokens dele. */
    void viewAsPlayer(String player) {
        String id = networkService.getPlayerIdsByName().get(player);
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (TokenModel t : sceneService.getScene().getTokens()) {
            if (id != null && id.equals(t.getOwnerId())) ids.add(t.getId());
            else if (id != null && t.getCharacterSheetId() != null && characterService.findById(t.getCharacterSheetId())
                    .map(s -> id.equals(s.getOwnerPlayerId())).orElse(false)) ids.add(t.getId());
        }
        if (ids.isEmpty()) {
            showError(player + " não tem token nesta cena.");
            return;
        }
        viewAs(ids, player);
    }

    /** Ver como estes tokens (ex.: "Ver como" no menu do token). */
    void viewAs(java.util.Set<String> tokenIds, String label) {
        SceneModel sc = sceneService.getScene();
        java.util.SortedSet<Integer> floors = com.vttcaseiro.service.FloorRules.floorsOf(sc, t -> tokenIds.contains(t.getId()), t -> false);
        if (!floors.contains(sceneService.getViewFloor())) showFloor(floors.first());
        mapView.setPerspective(tokenIds);
        perspectiveBar.getChildren().clear();
        Label l = new Label("Vendo como " + label + (sceneService.getScene().isVisionEnabled() ? ""
                : " (cena sem visão dinâmica: só some o que está oculto)"), com.vttcaseiro.view.Icons.icon("eye", 13));
        l.getStyleClass().add("perspective-label");
        Button back = new Button("Voltar à visão do mestre");
        back.getStyleClass().add("button-primary");
        back.setOnAction(e -> endViewAs());
        perspectiveBar.getChildren().addAll(l, back);
        perspectiveBar.setVisible(true);
        perspectiveBar.setManaged(true);
    }

    void endViewAs() {
        mapView.setPerspective(null);
        perspectiveBar.setVisible(false);
        perspectiveBar.setManaged(false);
    }

    /** Grupo dividido: o jogador vai sozinho pra cena {@code map} (a cena aberta segue com o resto do grupo). */
    void sendPlayerToScene(String player, String map) {
        try {
            flushSceneAutosave();
            SceneModel scene = map.equals(currentMapName) ? sceneService.getScene() : mesaService.loadMap(map);
            imageAssetService.migrateInlineImages(scene);
            networkService.sendSplitScene(player, map, scene);
            logEntries.add(LogEntry.system(player + " foi pra cena \"" + map + "\" (o resto do grupo continua aqui)."));
        } catch (IOException | RuntimeException ex) {
            showError("Não deu pra abrir a cena \"" + map + "\": " + ex.getMessage());
        }
    }

    static final String[] PLAYER_COLORS = {"#7F77DD", "#1D9E75", "#D85A30", "#D4537E", "#378ADD", "#639922", "#BA7517",
            "#E24B4A", "#5DCAA5", "#AFA9EC"};

    static String playerColor(String name) {
        return PLAYER_COLORS[Math.floorMod(name == null ? 0 : name.toLowerCase().hashCode(), PLAYER_COLORS.length)];
    }

    /** Assinatura dos 5 metodos de import do CompendiumImportService --
     * java.util.function.Function nao serve porque todos eles declaram
     * "throws IOException" (e um JsonSyntaxException em runtime se o
     * arquivo nao for um JSON valido, igual onImportClasses trata). */
    private interface CompendiumPathImporter {
        Compendium.MergeResult importFrom(Path jsonFile) throws IOException;
    }

    /** Fabrica um botao "Importar X (5e.tools)...": abre o FileChooser,
     * roda o importador dado e atualiza o contador + o log. Mesmo
     * tratamento de erro de onImportClasses, so que generico pros 5
     * importadores novos (ver CompendiumImportService). */
    private Button compendiumImportButton(String label, CompendiumPathImporter importer) {
        Button button = new Button(label);
        button.setOnAction(e -> {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Escolher arquivo do 5e.tools para \"" + label + "\"");
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON", "*.json"));
            File file = chooser.showOpenDialog(null);
            if (file == null) {
                return;
            }
            try {
                Compendium.MergeResult result = importer.importFrom(file.toPath());
                compendiumCountLabel.setText(compendiumCountText());
                logEntries.add(LogEntry.system(label + ": " + result.added().size()
                        + " nova(s), " + result.skipped().size() + " pulada(s) (já existiam)."));
            } catch (IOException ex) {
                showError("Não foi possível importar: " + ex.getMessage());
            } catch (RuntimeException ex) {
                showError("O arquivo não parece ser um JSON válido do 5e.tools para isto: " + ex.getMessage());
            }
        });
        return button;
    }

    private String compendiumCountText() {
        Compendium compendium = compendiumService.getCompendium();
        return compendium.getEntries().size() + " entrada(s) no compêndio desta mesa.";
    }

    private static final String FILTER_ALL = "Todos";
    private static final String[] COMPENDIUM_TYPES = {"Classe", "Subclasse", "Antecedente", "Espécie", "Talento", "Item", "Magia"};

    /** Linha de filtros da busca: tipo, nivel e escola da magia, classe. Mudar um filtro refaz a busca. */
    private HBox buildCompendiumFilters() {
        compendiumTypeFilter = new ComboBox<>();
        compendiumTypeFilter.getItems().add(FILTER_ALL);
        compendiumTypeFilter.getItems().addAll(COMPENDIUM_TYPES);
        compendiumLevelFilter = new ComboBox<>();
        compendiumLevelFilter.getItems().addAll(FILTER_ALL, "Truque", "1", "2", "3", "4", "5", "6", "7", "8", "9");
        compendiumSchoolFilter = new ComboBox<>();
        compendiumSchoolFilter.getItems().add(FILTER_ALL);
        compendiumSchoolFilter.setOnShowing(e -> {
            String keep = compendiumSchoolFilter.getValue();
            List<String> schools = compendiumService.getCompendium().getEntries().stream()
                    .map(CompendiumEntry::getSpellSchool).filter(s -> s != null && !s.isBlank())
                    .distinct().sorted(String.CASE_INSENSITIVE_ORDER).toList();
            compendiumSchoolFilter.getItems().setAll(FILTER_ALL);
            compendiumSchoolFilter.getItems().addAll(schools);
            compendiumSchoolFilter.setValue(keep);
        });
        compendiumClassFilter = new ComboBox<>();
        compendiumClassFilter.getItems().add(FILTER_ALL);
        try {
            compendiumClassFilter.getItems().addAll(com.vttcaseiro.service.CharacterBuilder.spellcastingClasses());
        } catch (RuntimeException ex) {
            ErrorLog.problem("Ler a lista de magias por classe", ex);
        }
        compendiumClassFilter.setTooltip(new Tooltip("Magias da lista da classe (SRD). Magias de outros livros podem não aparecer."));
        HBox row = new HBox(6);
        row.setAlignment(Pos.CENTER_LEFT);
        for (ComboBox<String> box : List.of(compendiumTypeFilter, compendiumLevelFilter, compendiumSchoolFilter, compendiumClassFilter)) {
            box.setValue(FILTER_ALL);
            box.setMaxWidth(130);
            box.valueProperty().addListener((o, a, b) -> onCompendiumSearch(compendiumSearchText.getText()));
        }
        Button clear = new Button("Limpar filtros");
        clear.setOnAction(e -> {
            for (ComboBox<String> box : List.of(compendiumTypeFilter, compendiumLevelFilter, compendiumSchoolFilter, compendiumClassFilter)) {
                box.setValue(FILTER_ALL);
            }
        });
        row.getChildren().addAll(new Label("Tipo"), compendiumTypeFilter, new Label("Nível"), compendiumLevelFilter,
                new Label("Escola"), compendiumSchoolFilter, new Label("Classe"), compendiumClassFilter, clear);
        return row;
    }

    private com.vttcaseiro.compendium.CompendiumFilter compendiumFilter() {
        if (compendiumTypeFilter == null) return com.vttcaseiro.compendium.CompendiumFilter.NONE;
        CompendiumEntryType type = null;
        int t = java.util.Arrays.asList(COMPENDIUM_TYPES).indexOf(compendiumTypeFilter.getValue());
        if (t >= 0) type = CompendiumEntryType.values()[t];
        String lv = compendiumLevelFilter.getValue();
        Integer level = lv == null || FILTER_ALL.equals(lv) ? null : "Truque".equals(lv) ? 0 : Integer.valueOf(lv);
        String school = FILTER_ALL.equals(compendiumSchoolFilter.getValue()) ? null : compendiumSchoolFilter.getValue();
        String cls = FILTER_ALL.equals(compendiumClassFilter.getValue()) ? null : compendiumClassFilter.getValue();
        return new com.vttcaseiro.compendium.CompendiumFilter(type, level, school, cls);
    }

    private void onCompendiumSearch(String text) {
        compendiumSearchListView.setPlaceholder(null);
        com.vttcaseiro.compendium.CompendiumFilter filter = compendiumFilter();
        List<CompendiumEntry> found = filter.apply(compendiumService.search(text == null ? "" : text),
                com.vttcaseiro.service.CharacterBuilder::classHasSpell);
        if (!filter.isEmpty()) {
            found = found.stream().sorted(java.util.Comparator
                    .comparing((CompendiumEntry en) -> en.getSpellLevel() == null ? 0 : en.getSpellLevel())
                    .thenComparing(CompendiumEntry::getName, String.CASE_INSENSITIVE_ORDER)).toList();
        }
        compendiumSearchListView.getItems().setAll(CompendiumFavorites.favoritesFirst(
                found, CompendiumEntry::getId, CompendiumFavorites.load()));
        if (found.isEmpty()) compendiumSearchListView.setPlaceholder(emptyHint("Nada com esses filtros."));
    }

    private void onCompendiumFavorites() {
        java.util.Set<String> fav = CompendiumFavorites.load();
        List<CompendiumEntry> list = compendiumService.getCompendium().getEntries().stream()
                .filter(en -> fav.contains(en.getId()))
                .sorted(java.util.Comparator.comparing(CompendiumEntry::getName, String.CASE_INSENSITIVE_ORDER))
                .toList();
        compendiumSearchListView.getItems().setAll(list);
        if (list.isEmpty()) {
            compendiumSearchListView.setPlaceholder(emptyHint("Nenhum favorito nesta mesa ainda.\nBotão direito num resultado da busca: Favoritar."));
        }
    }

    private void onAttachSelectedCompendiumEntry() {
        if (lastOpenedCharacter == null) {
            showError("Abra ou crie uma ficha primeiro -- o anexo vai pra última ficha aberta nesta sessão.");
            return;
        }
        CompendiumEntry selected = compendiumSearchListView.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showError("Selecione uma entrada na lista de busca primeiro.");
            return;
        }
        compendiumService.attachToSheet(lastOpenedCharacter, selected);
        try {
            characterService.save(lastOpenedCharacter);
            CharacterSheetView open = openSheetViews.get(lastOpenedCharacter.getId());
            if (open != null) open.reload(lastOpenedCharacter); // a janela aberta ja mostra o anexo
            logEntries.add(LogEntry.system(selected.getName() + " anexado em " + lastOpenedCharacter.getName() + "."));
        } catch (IOException ex) {
            showError("Anexado na ficha em memória, mas não foi possível salvar no arquivo: " + ex.getMessage());
        }
    }

    /** Credito e licenca do SRD 5.2.1 (da pra selecionar e copiar). */
    private void showCredits() {
        javafx.scene.control.TextArea text = new javafx.scene.control.TextArea(BookContent.credits());
        text.setEditable(false);
        text.setWrapText(true);
        text.setPrefSize(560, 320);
        Alert a = new Alert(Alert.AlertType.INFORMATION);
        a.initOwner(stage);
        a.setTitle("Créditos e licença");
        a.setHeaderText("System Reference Document 5.2.1");
        a.getDialogPane().setContent(text);
        a.showAndWait();
    }

    /** Conteudo que vem dentro do programa (resources/seed ou, na versao publica, resources/srd):
     * um clique e a mesa tem magias, talentos, especies, antecedentes, itens
     * e o bestiario -- sem precisar baixar nada do 5e.tools. */
    private void onLoadSeedContent() {
        try {
            String compendiumJson = readResource("/seed/compendio.json");
            String bestiaryJson = readResource("/seed/bestiary-xmm.json");
            Compendium.MergeResult entries = compendiumService.importCompendiumJson(compendiumJson);
            var mobs = mobImportService.importFromJson(bestiaryJson);
            var classes = classImportService.importOfficial(this::seedClassFile);
            if (classes.changedSomething()) {
                logEntries.add(LogEntry.system("Classes: " + classes.classes() + " classe(s) e "
                        + classes.subclasses() + " subclasse(s) novas."));
            }
            compendiumCountLabel.setText(compendiumCountText());
            mobCountLabel.setText(mobService.list().size() + " monstro(s) nesta mesa.");
            refreshMobList();
            logEntries.add(LogEntry.system((BookContent.srdOnly() ? "Conteúdo do SRD 5.2.1 carregado: " : "Conteúdo 2024 carregado: ") + entries.added().size()
                    + " entrada(s) de compêndio e " + mobs.imported().size() + " monstro(s) novos ("
                    + (entries.skipped().size() + mobs.skipped().size()) + " já existiam"
                    + (compendiumService.lastRefreshedCount() > 0
                        ? "; " + compendiumService.lastRefreshedCount() + " com texto corrigido" : "")
                    + ")."));
        } catch (IOException | RuntimeException ex) {
            showError("Não foi possível carregar o conteúdo pronto: " + ex.getMessage());
        }
    }

    /**
     * A janela "Baixar do 5etools" ({@code com.vttcaseiro.fivetools}), achada pelo nome: o instalador publico e
     * montado sem esse pacote (ver o perfil "publico" no pom.xml). Null = esta versao nao tem.
     */
    static java.lang.reflect.Method fiveToolsDialog() {
        try {
            return Class.forName("com.vttcaseiro.fivetools.FiveToolsDialog")
                    .getMethod("show", Stage.class, java.nio.file.Path.class, Runnable.class);
        } catch (ReflectiveOperationException | LinkageError ex) {
            return null;
        }
    }

    /** Arquivo de classe guardado no programa (/seed/classes/), ou null se o programa veio sem ele. */
    private String seedClassFile(String name) {
        try {
            return readResource("/seed/classes/" + name);
        } catch (IOException ex) {
            return null;
        }
    }

    /**
     * Ao abrir a mesa: poe as classes e subclasses oficiais que faltam (Wizards e parceiros do D&D Beyond). Rapido e
     * sem duplicar; so avisa no chat quando entrou algo novo. Programa sem os arquivos (/seed/classes/) nao faz nada.
     */
    private void syncOfficialClasses() {
        try {
            var result = classImportService.importOfficial(this::seedClassFile);
            if (result.changedSomething()) {
                logEntries.add(LogEntry.system("Classes nesta mesa: +" + result.classes()
                        + " classe(s) e +" + result.subclasses() + " subclasse(s)."));
            }
        } catch (IOException | RuntimeException ex) {
            logEntries.add(LogEntry.system("Não deu pra carregar as classes oficiais: " + ex.getMessage()));
        }
    }

    private String readResource(String path) throws IOException {
        return BookContent.read(path);
    }

    /** Token de monstro a partir da ficha de monstro selecionada: PV medio,
     * iniciativa pelo mod. de DES, tamanho em celulas pelo tamanho, PV
     * escondido dos jogadores. Repetidos ganham numero ("Goblin 2"). */
    /** Texto do arrasto de uma linha da lista de fichas / de monstros ate o mapa. */
    static final String DRAG_SHEET = "customizr-ficha:";
    static final String DRAG_MOB = "customizr-monstro:";

    /** Arrastar uma linha da lista pro mapa (a ficha/monstro vira token onde soltar). */
    private void dragFromList(ListView<String> list, String prefix) {
        list.setOnDragDetected(e -> {
            String name = list.getSelectionModel().getSelectedItem();
            if (name == null || name.isBlank()) return;
            javafx.scene.input.Dragboard db = list.startDragAndDrop(javafx.scene.input.TransferMode.COPY);
            javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
            cc.putString(prefix + name);
            db.setContent(cc);
            e.consume();
        });
    }

    void onPlaceSelectedMob() {
        if (!masterOnly("coloca monstros no mapa")) return;
        String name = mobListView.getSelectionModel().getSelectedItem();
        if (name == null) {
            showError("Selecione um monstro na lista primeiro.");
            return;
        }
        placeMob(name, null, null);
    }

    /** Poe o monstro da lista no mapa: em (x, y) ou, sem lugar, no meio da vista. */
    void placeMob(String name, Double x, Double y) {
        if (!masterOnly("coloca monstros no mapa")) return;
        try {
            MobSheet mob = mobService.open(name);
            long same = sceneService.getScene().getTokens().stream()
                    .filter(t -> t.getName() != null && t.getName().startsWith(mob.getName())).count();
            String displayName;
            if (same == 0) {
                displayName = mob.getName();
            } else if (AppSettings.getBool("monstros.nomesSortidos", true)) {
                displayName = com.vttcaseiro.service.FlavorNames.pick(mob.getName(),
                        sceneService.getScene().getTokens().stream().map(TokenModel::getName).toList(), new java.util.Random());
            } else {
                displayName = mob.getName() + " " + (same + 1);
            }
            TokenModel token = com.vttcaseiro.service.TokenLink.tokenFromMob(mob, displayName);
            if (AppSettings.getBool(MOB_ROLLED_HP, false)) {
                int hp = com.vttcaseiro.service.TokenLink.rollHitPoints(mob, new java.util.Random());
                token.setMaxHp(hp);
                token.setCurrentHp(hp);
            }
            if (token.getImageAssetId() == null && token.getImageData() != null) {
                try {
                    token.setImageAssetId(imageAssetService.importBase64(token.getImageData()));
                    token.setImageData(null);
                } catch (IOException ex) {
                    // fica embutida mesmo -- funciona, so e mais pesado na rede
                }
            }
            if (x != null && y != null) {
                token.setX(x);
                token.setY(y);
                token.setFloor(sceneService.getViewFloor());
            } else {
                placeAtViewCenter(token);
            }
            addTokenToScene(token);
        } catch (IOException | RuntimeException ex) {
            showError("Não foi possível colocar o monstro: " + ex.getMessage());
        }
    }

    private void onImportMonsters() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Escolher arquivo bestiary-*.json do 5e.tools");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON", "*.json"));
        File file = chooser.showOpenDialog(null);
        if (file == null) {
            return;
        }
        try {
            var result = mobImportService.importFromFile(file.toPath());
            mobCountLabel.setText(mobService.list().size() + " monstro(s) nesta mesa.");
            refreshMobList();
            logEntries.add(LogEntry.system(result.imported().size() + " monstro(s) importado(s), "
                    + result.skipped().size() + " pulado(s) (nome já existia nesta mesa)."));
        } catch (IOException ex) {
            showError("Não foi possível importar: " + ex.getMessage());
        } catch (RuntimeException ex) {
            showError("O arquivo não parece ser um bestiary-*.json válido do 5e.tools: " + ex.getMessage());
        }
    }

    private void onImportClasses() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Escolher arquivo class-*.json do 5etools");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON", "*.json"));
        File file = chooser.showOpenDialog(null);
        if (file == null) {
            return;
        }
        try {
            var result = classImportService.importFromFile(file.toPath());
            classCountLabel.setText(classImportService.getClasses().size() + " classe(s) importada(s) nesta mesa.");
            logEntries.add(LogEntry.system(result.imported().size() + " classe(s) importada(s), "
                    + result.skipped().size() + " pulada(s). Veja os detalhes no arquivo se algo parecer errado."));
            for (var skipped : result.skipped()) {
                logEntries.add(LogEntry.system("Pulada: " + skipped.className() + " (" + skipped.sourceCode()
                        + ") -- " + skipped.reason()));
            }
        } catch (IOException ex) {
            showError("Não foi possível importar: " + ex.getMessage());
        } catch (IllegalArgumentException ex) {
            showError("Esse arquivo não parece ser um class-*.json do 5etools: " + ex.getMessage());
        } catch (RuntimeException ex) {
            showError("O arquivo não é um JSON válido: " + ex.getMessage());
        }
    }

    /** O que as janelas de ficha (CharacterSheetView) pedem pro resto do
     * programa: rolar no chat (com rotulo e vantagem/desvantagem), mandar
     * texto, e gravar a ficha (autosave da propria tela). */
    /** Rolagem com rotulo: pela rede (o servidor rola) ou local. */
    void rollLabeled(String label, String expression, boolean hidden) {
        rollLabeled(label, expression, hidden, null);
    }

    void rollLabeled(String label, String expression, boolean hidden,
                             java.util.function.Consumer<RollResult> after) {
        if (rollsOverNetwork()) {
            expectRoll(label, after);
            sendModeRoll(label, expression, "normal", 0, hidden);
            return;
        }
        try {
            RollResult result = DiceRoller.roll(expression);
            addLocalRoll(label, result, hidden);
            if (after != null) after.accept(result);
        } catch (DiceException ex) {
            logEntries.add(LogEntry.error(ex.getMessage()));
        }
    }

    // ---------------- Alvos: ataque contra a CA e dano nos acertados ----------------

    /** Ataque rolado: se ha alvos marcados, compara com a CA de cada um. */
    /**
     * Alcance da arma contra os alvos marcados: alem do normal devolve a desvantagem (a nota vai junto na rolagem);
     * fora do alcance avisa quem rolou (a rolagem sai mesmo assim: a distancia pode estar errada no mapa).
     */
    private List<String> rangeCheck(TokenModel attacker, String attackName, String text, String who) {
        if (attacker == null || mapView == null) return List.of();
        List<TokenModel> targets = mapView.getTargets();
        if (targets.isEmpty()) return List.of();
        var v = com.vttcaseiro.service.WeaponRange.against(sceneService.getScene(), attacker, targets,
                com.vttcaseiro.service.WeaponRange.of(attackName, text));
        if (v.outOfRange()) logEntries.add(LogEntry.system("⚠ " + who + " - " + attackName + ": " + v.note() + "."));
        return v.disadvantage() ? List.of("Alcance: " + v.note()) : List.of();
    }

    /** O token da ficha nesta cena (o escolhido, se for dela; senao o do andar que estou vendo). */
    private TokenModel sheetToken(CharacterSheet sheet) {
        if (sheet == null || sheet.getId() == null) return null;
        TokenModel sel = mapView == null ? null : mapView.getSelectedToken();
        if (sel != null && sheet.getId().equals(sel.getCharacterSheetId())) return sel;
        TokenModel any = null;
        for (TokenModel t : sceneService.getScene().getTokens()) {
            if (!sheet.getId().equals(t.getCharacterSheetId())) continue;
            if (t.getFloor() == sceneService.getViewFloor()) return t;
            if (any == null) any = t;
        }
        return any;
    }

    /** O texto da acao do monstro com esse nome (onde vem "reach 5 ft." / "range 80/320 ft."). */
    private static String mobTraitText(MobSheet mob, String traitName) {
        if (mob == null || traitName == null) return "";
        for (List<com.vttcaseiro.character.CharacterTrait> list : List.of(mob.getActions(), mob.getTraits(), mob.getLegendaryActions())) {
            if (list == null) continue;
            for (var t : list) if (traitName.equals(t.getName())) return t.getDescription() == null ? "" : t.getDescription();
        }
        return "";
    }

    private java.util.function.Consumer<RollResult> resolveAgainstTargets(String sourceKey, String attacker) {
        List<TokenModel> targets = mapView.getTargets();
        if (targets.isEmpty()) return null;
        return r -> table.resolveAttack(sourceKey, attacker, r.total(), r.naturalD20(), targets);
    }

    /** Rolagem local ou pela rede, com o "depois" (ver CombatFlow). */
    private final com.vttcaseiro.service.CombatFlow.Roller roller = this::rollLabeled;

    private static String withDamageBonus(String label, String expression, List<String> effects) {
        return com.vttcaseiro.service.CombatFlow.withDamageBonus(label, expression, effects);
    }

    private static String damageTypeIn(String label) {
        return com.vttcaseiro.service.CombatFlow.damageTypeIn(label);
    }

    private void rollFromSource(String sourceKey, String label, String expression, boolean hidden) {
        com.vttcaseiro.service.CombatFlow.rollFromSource(table, roller, sourceKey, label, expression, hidden);
    }

    /** Dados rolando por cima do mapa (pode desligar na aba Som). */
    private void animateDice(String detail) {
        animateDice(detail, networkService.getPlayerName());
    }

    /** Cores que da pra escolher pros dados (nome -> hex); "Cor do jogador" usa a cor de quem rolou. */
    static final String[][] DICE_COLORS = {{"Vermelho", "#7A1F1F"}, {"Azul", "#1F3F7A"}, {"Verde", "#1F5A35"},
            {"Roxo", "#4E2A7A"}, {"Preto", "#1E1E22"}, {"Branco", "#E8E4DA"}, {"Dourado", "#B8862B"}, {"Cor do jogador", "jogador"}};

    /** Como os dados aparecem nesta maquina (aba Som > Dados). */
    com.vttcaseiro.view.DiceAnimator.Look diceLook(String player) {
        String color = AppSettings.getString("dice.color", "#7A1F1F");
        if ("jogador".equals(color)) color = playerColor(player == null ? "" : player);
        double size = switch (AppSettings.getString("dice.size", "m")) {
            case "p" -> 60;
            case "g" -> 110;
            default -> 80;
        };
        return new com.vttcaseiro.view.DiceAnimator.Look(!"plano".equals(AppSettings.getString("dice.style", "3d")), color, size);
    }

    /** A mesa onde os dados rolam (o mapa inteiro). */
    private final javafx.scene.layout.Pane diceTable = new javafx.scene.layout.Pane();
    private javafx.stage.Popup dicePopup;
    private com.vttcaseiro.view.DiceAnimator popupDice;

    /** Dados rolando: na janela onde a rolagem foi feita (ficha aberta por cima, por exemplo) ou no mapa. */
    private void animateDice(String detail, String player) {
        if (diceAnimator == null || !AppSettings.getBool("dice.animated", true) || lightMode()) return;
        boolean mine = player == null || player.equals(networkService.getPlayerName());
        if (!mine && !AppSettings.getBool("dice.others", true)) return;
        List<com.vttcaseiro.view.DiceAnimator.Die> dice = com.vttcaseiro.view.DiceAnimator.parse(detail);
        if (dice.isEmpty()) return;
        com.vttcaseiro.view.DiceAnimator.Look look = diceLook(player);
        javafx.stage.Window focused = javafx.stage.Window.getWindows().stream().filter(javafx.stage.Window::isFocused)
                .findFirst().orElse(null);
        if (focused != null && focused != stage && focused.isShowing() && focused instanceof Stage) {
            if (dicePopup == null) {
                popupDice = new com.vttcaseiro.view.DiceAnimator();
                dicePopup = new javafx.stage.Popup();
                dicePopup.getContent().add(popupDice);
                popupDice.setOnFinished(() -> dicePopup.hide());
            }
            popupDice.setLook(look);
            popupDice.show(dice, false, false);
            double w = dice.size() * (look.size() + 10);
            boolean center = "centro".equals(AppSettings.getString("dice.position", "mapa"));
            dicePopup.show(focused, focused.getX() + (focused.getWidth() - w) / 2,
                    focused.getY() + (center ? (focused.getHeight() - look.size()) / 2 : focused.getHeight() - look.size() - 70));
            return;
        }
        diceAnimator.setLook(look);
        String where = AppSettings.getString("dice.position", "mapa");
        if ("mapa".equals(where) && diceTable.getWidth() > look.size() * 3) { // jogados na mesa: rolam pelo mapa
            diceAnimator.rollAcross(diceTable, dice);
            return;
        }
        StackPane.setAlignment(diceAnimator, "centro".equals(where) ? Pos.CENTER : Pos.BOTTOM_CENTER);
        diceAnimator.setMaxHeight(look.size() + 40);
        diceAnimator.show(dice, false, false);
    }

    private void addLocalRoll(String label, RollResult result, boolean hidden) {
        if (networkService.isConnected() && "eu".equals(rollMode)) {
            label = (label == null || label.isBlank() ? "" : label + " ") + "(só você)";
        }
        hidden = hidden || !"publica".equals(rollMode);
        animateDice(result.detail());
        String text = (label == null || label.isBlank() ? "" : label + ": ") + result.detail();
        logEntries.add(hidden
                ? LogEntry.hiddenRoll(networkService.getPlayerName(), text, result.total(), result.naturalD20())
                : LogEntry.roll(networkService.getPlayerName(), text, result.total(), result.naturalD20()));
    }

    private final CharacterSheetView.Actions sheetActions = new CharacterSheetView.Actions() {
        @Override
        public void rollD20(CharacterSheet sheet, String label, int modifier, com.vttcaseiro.character.RollKind kind,
                            com.vttcaseiro.character.Ability ability, com.vttcaseiro.character.RollMode chosen,
                            boolean hidden) {
            if (kind == com.vttcaseiro.character.RollKind.ATTACK && label.startsWith("Ataque: ")) {
                String attackName = label.substring(8);
                sheet.getAttacks().stream().filter(a -> a.getName().equals(attackName)).findFirst()
                        .ifPresent(a -> a.damageExpression().ifPresent(expr -> registerFollowUp(sheet.getName() + " - " + label,
                                "Dano: " + a.getName() + " (" + a.damageSummary() + ")", expr,
                                (l, x, h) -> com.vttcaseiro.service.CombatFlow.rollAttackDamage(table, roller,
                                        "sheet:" + sheet.getId(), sheet.getName(), a, false, h, sheet.getEffects()))));
            }
            List<String> rangeDis = List.of();
            if (kind == com.vttcaseiro.character.RollKind.ATTACK && label.startsWith("Ataque: ")) {
                String attackName = label.substring(8);
                rangeDis = sheet.getAttacks().stream().filter(a -> a.getName().equals(attackName)).findFirst()
                        .map(a -> rangeCheck(sheetToken(sheet), a.getName(), a.getNotes() + " " + a.getAttackBonusOrDc(), sheet.getName()))
                        .orElse(List.of());
            }
            rollD20WithAdjustment(sheet.getName() + " - " + label, modifier,
                    sheet.rollAdjustment(kind, ability, chosen, rangeDis), hidden,
                    kind == com.vttcaseiro.character.RollKind.ATTACK
                            ? resolveAgainstTargets("sheet:" + sheet.getId(), sheet.getName()) : null);
        }

        @Override
        public void rollD20Then(CharacterSheet sheet, String label, int modifier, com.vttcaseiro.character.RollKind kind,
                                com.vttcaseiro.character.Ability ability, com.vttcaseiro.character.RollMode chosen,
                                boolean hidden, java.util.function.IntConsumer onNatural) {
            rollD20WithAdjustment(sheet.getName() + " - " + label, modifier, sheet.rollAdjustment(kind, ability, chosen),
                    hidden, r -> {
                        if (onNatural != null && r.naturalD20() != null) onNatural.accept(r.naturalD20());
                    });
        }

        @Override
        public void attack(CharacterSheet sheet, com.vttcaseiro.character.Attack attack,
                           com.vttcaseiro.character.RollMode chosen, boolean hidden) {
            String key = "sheet:" + sheet.getId();
            var bonus = attack.attackBonus();
            if (bonus.isEmpty()) {
                // CD de salvaguarda (sem acerto): so o dano
                com.vttcaseiro.service.CombatFlow.rollAttackDamage(table, roller, key, sheet.getName(), attack, false, hidden,
                        sheet.getEffects());
                return;
            }
            java.util.function.Consumer<RollResult> againstTargets = resolveAgainstTargets("sheet:" + sheet.getId(), sheet.getName());
            List<String> rangeDis = rangeCheck(sheetToken(sheet), attack.getName(),
                    attack.getNotes() + " " + attack.getAttackBonusOrDc(), sheet.getName());
            rollD20WithAdjustment(sheet.getName() + " - Ataque: " + attack.getName(), bonus.getAsInt(),
                    sheet.rollAdjustment(com.vttcaseiro.character.RollKind.ATTACK, null, chosen, rangeDis), hidden, r -> {
                        if (againstTargets != null) againstTargets.accept(r);
                        if (r.isCriticalFail()) {
                            announce(sheet.getName() + ": falha crítica com " + attack.getName() + " -- sem dano.");
                            return;
                        }
                        // critico: todos os dados do dano em dobro (o modificador nao), os extras tambem
                        com.vttcaseiro.service.CombatFlow.rollAttackDamage(table, roller, key, sheet.getName(), attack,
                                r.isCriticalHit(), hidden, sheet.getEffects());
                    });
        }

        @Override
        public void rollInitiative(CharacterSheet sheet, com.vttcaseiro.character.RollMode chosen, boolean hidden) {
            List<TokenModel> mine = sceneService.getScene().getTokens().stream()
                    .filter(t -> sheet.getId().equals(t.getCharacterSheetId())).toList();
            if (!mine.isEmpty()) {
                // com o token no mapa a iniciativa entra na ordem de combate (com os dados extras da ficha
                // e a vantagem/desvantagem escolhida)
                for (TokenModel t : mine) {
                    recorded("Iniciativa de " + t.getName(), t, () -> table.rollInitiative(t, true, chosen));
                }
                return;
            }
            // sem token: rola aqui e guarda na ficha; o rastreador puxa quando o token entrar
            table.rollSheetInitiative(sheet, chosen, hidden);
            initiative.refreshInitiativeList();
        }

        @Override
        public void roll(CharacterSheet sheet, String label, String expression, boolean hidden) {
            if (label.endsWith(" (ataque)")) {
                // ficha de Tormenta20 / Ordem: o dano do mesmo ataque vira o botao do cartao
                String attackName = label.substring(0, label.length() - " (ataque)".length());
                sheet.getAttacks().stream().filter(a -> a.getName().equals(attackName)).findFirst()
                        .ifPresent(a -> a.damageExpression().ifPresent(expr -> registerFollowUp(sheet.getName() + " - " + label,
                                a.getName() + " (dano)", expr, (l, x, h) -> this.roll(sheet, l, x, h))));
            }
            rollFromSource("sheet:" + sheet.getId(), sheet.getName() + " - " + label,
                    withDamageBonus(label, expression, sheet.getEffects()), hidden);
        }

        @Override
        public void spellCast(CharacterSheet sheet, com.vttcaseiro.character.PreparedSpell spell, int slotLevel) {
            String notice = com.vttcaseiro.service.CombatFlow.applySpellEffect(table, sceneService.getScene().getTokens(),
                    mapView.getTargets(), sheet, spell);
            if (notice != null) logEntries.add(LogEntry.system(notice));
            if (notice != null) for (TokenModel t : mapView.getTargets()) spellEffectOn(t, com.vttcaseiro.model.MapEffect.GLOW, null, null);
        }

        @Override
        public void castSpellEffect(CharacterSheet sheet, com.vttcaseiro.character.PreparedSpell spell, int slotLevel,
                                    String dice, boolean hidden) {
            com.vttcaseiro.service.SpellArea area = spellAreaOf(spell);
            if (area != null && mapView != null && sceneService.getScene().getGrid().getCellSize() > 1) {
                // magia de area: a forma fica presa no cursor; o clique marca quem esta dentro e ai rola
                double px = area.feet() / Math.max(0.1, sceneService.getScene().getGrid().getFeetPerCell())
                        * sceneService.getScene().getGrid().getCellSize();
                double[] origin = sceneService.getScene().getTokens().stream()
                        .filter(t -> sheet.getId().equals(t.getCharacterSheetId())).findFirst()
                        .map(t -> com.vttcaseiro.service.ZoneRules.center(sceneService.getScene(), t, t.getX(), t.getY()))
                        .orElse(null);
                logEntries.add(LogEntry.system(spell.getName() + ": posicione a área (" + area.label() + ") no mapa e clique. "
                        + "Esc ou botão direito: sem área (usa os alvos marcados)."));
                mapView.armArea(area.shape(), px, origin, inside -> {
                    mapView.setTargets(inside);
                    areaEffect(area.shape(), px, spell.isHealing() ? "healing" : spell.getDamageType());
                    logEntries.add(LogEntry.system(spell.getName() + ": " + (inside.isEmpty() ? "ninguém dentro da área."
                            : inside.size() + " dentro da área (" + String.join(", ", inside.stream().map(TokenModel::getName).toList()) + ").")));
                    com.vttcaseiro.service.CombatFlow.castDice(table, roller, inside, sheet, spell, slotLevel, dice, hidden);
                }, () -> com.vttcaseiro.service.CombatFlow.castDice(table, roller, mapView.getTargets(), sheet, spell,
                        slotLevel, dice, hidden));
                return;
            }
            TokenModel caster = sceneService.getScene().getTokens().stream()
                    .filter(t -> sheet.getId().equals(t.getCharacterSheetId())).findFirst().orElse(null);
            for (TokenModel t : mapView.getTargets()) {
                if (spell.isHealing()) spellEffectOn(t, com.vttcaseiro.model.MapEffect.GLOW, null, "healing");
                else spellEffectOn(t, caster != null && caster != t ? com.vttcaseiro.model.MapEffect.BOLT
                        : com.vttcaseiro.model.MapEffect.BURST, caster, spell.getDamageType());
            }
            com.vttcaseiro.service.CombatFlow.castDice(table, roller, mapView.getTargets(), sheet, spell, slotLevel,
                    dice, hidden);
        }

        @Override
        public void chat(CharacterSheet sheet, String text) {
            announce(text);
        }

        @Override
        public void compendium(CharacterSheet sheet, com.vttcaseiro.compendium.CompendiumReference reference) {
            onCompendiumAttachmentClicked(sheet, reference);
        }

        @Override
        public void save(CharacterSheet sheet) throws Exception {
            if (!table.canEditSheet(sheet)) {
                throw new IllegalStateException("ficha de outro jogador -- só o dono e o mestre salvam alterações");
            }
            if (sheet.getOwnerPlayerId() == null && networkService.isConnected() && !networkService.isGm()) {
                sheet.setOwnerPlayerId(networkService.getPlayerId()); // ficha antiga: o jogador assume
            }
            characterService.save(sheet);
            lastOpenedCharacter = sheet;
            refreshCharacterList();
            networkService.sendCharacterSync(sheet);
            sheetFiles.updateVaultCopy(sheet);
            table.pushSheetToTokens(sheet);
        }

        @Override
        public void sheetChanged(CharacterSheet sheet) {
            table.pushSheetToTokens(sheet);
        }

        @Override
        public Compendium compendium() {
            return compendiumService.getCompendium();
        }

        @Override
        public List<com.vttcaseiro.content.DndClass> classes() {
            return classImportService.getClasses();
        }
    };

    private static String d20Expression(int modifier) {
        return modifier == 0 ? "1d20" : "1d20" + (modifier > 0 ? "+" + modifier : String.valueOf(modifier));
    }

    private void onTraitClicked(CharacterSheet sheet, CharacterTrait trait) {
        String text = sheet.getName() + " usa " + trait.toChatText();
        if (networkService.isConnected()) {
            networkService.sendChat(text);
        } else {
            logEntries.add(LogEntry.chat(networkService.getPlayerName(), text));
        }
    }

    /** Mesmo padrao de onTraitClicked, mas pra um anexo do compendio
     * (CompendiumReference) -- o texto vem sempre resolvido de novo contra
     * o compendio atual da mesa (ver CompendiumService.chatTextFor), nunca
     * de um texto congelado guardado na ficha. */
    private void onCompendiumAttachmentClicked(CharacterSheet sheet, com.vttcaseiro.compendium.CompendiumReference ref) {
        String text = sheet.getName() + ": " + compendiumService.chatTextFor(ref);
        if (networkService.isConnected()) {
            networkService.sendChat(text);
        } else {
            logEntries.add(LogEntry.chat(networkService.getPlayerName(), text));
        }
    }

    /** Recebe as mensagens que chegam da rede (atraves do NetworkService --
     * Main nunca toca em com.vttcaseiro.net diretamente). Roda numa
     * thread de rede, NAO na thread do JavaFX -- por isso cada metodo
     * embrulha a mudanca real em Platform.runLater. */
    class AppGameListener implements NetworkService.GameListener {
        /** Entrei na mesa de outra pessoa (false = esta e a minha, hospedada aqui). */
        private final boolean guest;
        /** Ja sai dela: mensagem que ainda estava na fila da tela nao vale mais. */
        private volatile boolean left;

        AppGameListener(boolean guest) {
            this.guest = guest;
        }

        private void onTable(Runnable change) {
            Platform.runLater(() -> {
                if (!left) change.run();
            });
        }

        @Override
        public void onSceneSync(SceneModel scene) {
            onTable(() -> {
                if (mapView.hasPerspective()) endViewAs();
                sceneService.replaceScene(scene);
                logEntries.add(LogEntry.system("Mapa sincronizado com o servidor."));
            });
        }

        @Override
        public void onSceneUpdated(SceneModel scene) {
            onTable(() -> {
                if (mapView.hasPerspective()) endViewAs();
                showSameScene(scene, mapView.mapWidth(), mapView.mapHeight());
                logEntries.add(LogEntry.system("O mestre mudou o tamanho, a grade ou a imagem do mapa."));
            });
        }

        /** Fichas que a mesa mandou nesta entrada (as minhas que faltarem eu mando no fim). */
        private final java.util.Set<String> received = new java.util.HashSet<>();
        private boolean justJoined;

        @Override
        public void onWelcome() {
            onTable(() -> {
                if (guest) arriveAtTable();
                received.clear();
                deletingSheets.clear();
                justJoined = true;
                com.vttcaseiro.view.StatusIcons.setTable(null, null);
                String role = networkService.isGm() ? "mestre" : networkService.isSpectator() ? "espectador" : "jogador";
                boolean changed = lastRole != null && !lastRole.equals(role);
                lastRole = role;
                if (changed) onMyRoleChanged();
            });
        }

        /** Papel da ultima entrada (pra notar quando o mestre muda). */
        private String lastRole;

        @Override
        public void onStatusIcons(java.util.Map<String, String> icons) {
            onTable(() -> {
                com.vttcaseiro.view.StatusIcons.setTable(icons, mesaRepository.getImageAssetStore());
                mapView.rebuildTokens();
            });
        }

        @Override
        public void onSceneView(String sceneKey, boolean side) {
            onTable(() -> {
                flushSceneAutosave();
                if (sceneKey != null) currentMapName = sceneKey;
                sideViewing = side;
                if (!side) groupMapName = sceneKey;
                if (currentSceneLabel != null && currentMapName != null) currentSceneLabel.setText("Cena atual: " + currentMapName);
                refreshSceneStrip();
            });
        }

        @Override
        public void onSideSceneClosed(String sceneKey, SceneModel scene) {
            if (sceneKey == null || scene == null) return;
            onTable(() -> {
                if (!savesHere()) return; // quem grava e o dono da mesa
                try {
                    mesaService.saveMap(scene, sceneKey);
                    logEntries.add(LogEntry.system("Cena separada \"" + sceneKey + "\" ficou vazia e foi salva."));
                } catch (IOException | RuntimeException ex) {
                    logEntries.add(LogEntry.error("Não deu pra salvar a cena \"" + sceneKey + "\": " + ex.getMessage()));
                }
            });
        }

        @Override
        public void onMapPull(String player, double x, double y) {
            onTable(() -> {
                mapView.centerOn(x, y, true);
                mapView.showPing(x, y, player);
                logEntries.add(LogEntry.system((player == null ? "O mestre" : player) + " chamou sua atenção pra um ponto do mapa."));
            });
        }

        @Override
        public void onPoll(String id, String author, String question, List<String> options, List<Integer> counts,
                           Integer myVote) {
            onTable(() -> upsertPoll(id, author, question, options, counts, myVote));
        }

        @Override
        public void onSceneList(List<String> names) {
            onTable(() -> {
                tableSceneNames = new ArrayList<>(names);
                refreshMapList();
            });
        }

        @Override
        public void onShops(List<com.vttcaseiro.model.Shop> shops) {
            onTable(() -> {
                receivedShops = new ArrayList<>(shops);
                if (shopWindow != null && shopWindow.isShowing()) shopWindow.refresh();
            });
        }

        @Override
        public void onStory(com.vttcaseiro.model.StoryScene story) {
            onTable(() -> showStory(story));
        }

        @Override
        public void onTablePause(boolean on) {
            onTable(() -> showTablePause(on));
        }

        @Override
        public void onChatLock(boolean on) {
            onTable(() -> applyChatLock(on));
        }

        @Override
        public void onRenamed(String name) {
            onTable(() -> {
                if (networkNameField != null) networkNameField.setText(name);
                refreshAfterRename();
            });
        }

        @Override
        public void onCallAll(String who) {
            onTable(() -> callAllReceived(who));
        }

        @Override
        public void onLimit(com.vttcaseiro.net.NetMessage.LimitRequest request) {
            onTable(() -> applyLimit(request));
        }

        @Override
        public void onSessionAnswer(com.vttcaseiro.net.NetMessage.SessionAnswer answer) {
            onTable(() -> applySessionAnswer(answer));
        }

        @Override
        public void onShopRequest(com.vttcaseiro.net.NetMessage.ShopRequest r) {
            onTable(() -> handleShopRequest(r));
        }

        @Override
        public void onZonesSync(List<com.vttcaseiro.model.MapZone> zones) {
            onTable(() -> {
                sceneService.getScene().setZones(zones);
                mapView.redrawZones();
            });
        }

        @Override
        public void onZoneEvent(com.vttcaseiro.model.MapZone zone, TokenModel token, String sceneKey, String ownerName) {
            onTable(() -> onZoneEntered(zone, token, sceneKey, ownerName));
        }

        @Override
        public void onPlayersChanged() {
            onTable(() -> {
                if (justJoined) { // a lista de jogadores chega por ultimo: a mesa ja mandou tudo que tinha
                    justJoined = false;
                    shareOnJoin(received);
                }
                lastSharedScenes = null; // alguem entrou: a lista das cenas vai de novo (o servidor tambem guarda)
                shareSceneList();
                refreshConnectionButton();
                refreshOnlinePlayers.run();
                refreshPlayersStrip(); // quem esta ausente pode ter mudado sem a lista de nomes mudar
                refreshPlayersStrip();
                refreshSceneStrip();
            });
        }

        @Override
        public void onTokenMoved(String tokenId, double x, double y) {
            onTable(() -> sceneService.moveToken(tokenId, x, y));
        }

        @Override
        public void onTokenAdded(TokenModel token) {
            onTable(() -> {
                sceneService.addToken(token);
                logEntries.add(LogEntry.system("Token adicionado: " + token.getName()));
            });
        }

        @Override
        public void onTokenRemoved(String tokenId) {
            onTable(() -> sceneService.removeToken(tokenId));
        }

        @Override
        public void onRollResult(String player, String detail, int total) {
            onTable(() -> logEntries.add(LogEntry.roll(player, detail, total, null)));
        }

        @Override
        public void onRollResultLabeled(String player, String label, String detail, int total, Integer naturalD20) {
            onRollResultFull(player, label, detail, total, naturalD20, false);
        }

        @Override
        public void onRollResultFull(String player, String label, String detail, int total,
                                     Integer naturalD20, boolean hidden) {
            String text = label == null || label.isBlank() ? detail : label + ": " + detail;
            onTable(() -> {
                animateDice(detail, player);
                logEntries.add(hidden
                        ? LogEntry.hiddenRoll(player, text, total, naturalD20)
                        : LogEntry.roll(player, text, total, naturalD20));
                if (label != null && player != null && player.equals(networkService.getPlayerName())) {
                    java.util.ArrayDeque<java.util.function.Consumer<RollResult>> queue = pendingRolls.get(label);
                    if (queue != null && !queue.isEmpty()) {
                        java.util.function.Consumer<RollResult> after = queue.poll();
                        if (queue.isEmpty()) pendingRolls.remove(label);
                        after.accept(new RollResult(total, detail, naturalD20));
                    }
                }
            });
        }

        @Override
        public void onEncounterSync(com.vttcaseiro.model.Encounter encounter) {
            if (encounter == null) return;
            onTable(() -> table.applyRemoteEncounter(encounter));
        }

        @Override
        public void onFogSync(com.vttcaseiro.model.Fog fog) {
            if (fog == null) return;
            onTable(() -> table.applyRemoteFog(fog));
        }

        @Override
        public void onAudio(com.vttcaseiro.model.AudioCommand command) {
            onTable(() -> soundUi.playAudio(command));
        }

        @Override
        public void onMapLights(List<com.vttcaseiro.model.MapLight> lights) {
            onTable(() -> table.applyRemoteLights(lights));
        }

        @Override
        public void onSceneLight(Boolean dim, Boolean fogByVision) {
            onTable(() -> {
                if (dim != null) sceneService.getScene().setDim(dim);
                if (fogByVision != null) sceneService.getScene().setFogByVision(fogByVision);
            });
        }

        @Override
        public void onWallsSync(List<com.vttcaseiro.model.Wall> walls, Boolean visionOn, Boolean dark) {
            onTable(() -> table.applyRemoteWalls(walls, visionOn, dark));
        }

        @Override
        public void onPinsSync(List<com.vttcaseiro.model.MapPin> pins) {
            onTable(() -> table.applyRemotePins(pins));
        }

        @Override
        public void onObjectsSync(List<com.vttcaseiro.model.MapObject> objects) {
            onTable(() -> table.applyRemoteObjects(objects));
        }

        @Override
        public void onChatImage(String player, String assetId, String caption, String whisperTo) {
            String id = networkService.lastChatId();
            com.vttcaseiro.net.NetMessage meta = networkService.lastChat();
            boolean sticker = networkService.lastChatSticker();
            onTable(() -> logEntries.add(withChatMeta((sticker ? LogEntry.sticker(player, assetId, whisperTo)
                    : LogEntry.image(player, caption, assetId, whisperTo)), id, meta)));
            if (whisperTo != null && !whisperTo.isBlank() && !isMe(player)) {
                Platform.runLater(() -> alertIfAway("Sussurro de " + player, sticker ? "Mandou uma figurinha." : "Mandou uma imagem."));
            }
        }

        @Override
        public void onChatEdited(String chatId, String text) {
            onTable(() -> applyChatEdit(chatId, text));
        }

        @Override
        public void onChatDeleted(String chatId) {
            onTable(() -> applyChatDelete(chatId));
        }

        @Override
        public void onChatPins(List<com.vttcaseiro.net.NetMessage.ChatPin> pins) {
            onTable(() -> {
                chatPins = new ArrayList<>(pins);
                refreshPinBar();
            });
        }

        @Override
        public void onChatReaction(String chatId, String player, String emoji) {
            onTable(() -> applyChatReaction(chatId, player, emoji));
        }

        @Override
        public void onImageStored(String assetId) {
            onTable(() -> {
                storyView.imageArrived(assetId);
                if (tvStory != null) tvStory.imageArrived(assetId);
                if (chatListView != null && logEntries.stream().anyMatch(e -> assetId.equals(e.imageAssetId()))) {
                    chatImages.remove(assetId);
                    chatListView.refresh();
                }
                SceneModel sc = sceneService.getScene();
                if (sc.getObjects().stream().anyMatch(o -> assetId.equals(o.getAssetId()))) mapView.redrawObjects();
                // a imagem do mapa e as dos tokens chegam DEPOIS da cena (quem entra na mesa recebe a cena primeiro):
                // sem redesenhar aqui, o jogador ficava com o mapa vazio
                if (assetId.equals(sc.getBackgroundImageAssetId())
                        || sc.getFloors().stream().anyMatch(f -> assetId.equals(f.imageAssetId))) {
                    mapView.backgroundArrived(assetId);
                }
                if (com.vttcaseiro.view.StatusIcons.arrived(assetId)
                        || sc.getTokens().stream().anyMatch(t -> assetId.equals(t.getImageAssetId()))) mapView.rebuildTokens();
            });
        }

        @Override
        public void onDrawingAdded(com.vttcaseiro.model.Drawing drawing) {
            onTable(() -> table.applyRemoteDrawingAdd(drawing));
        }

        @Override
        public void onDrawingRemoved(String id) {
            onTable(() -> table.applyRemoteDrawingRemove(id));
        }

        @Override
        public void onDrawingsCleared(String ownerId) {
            onTable(() -> table.applyRemoteDrawingClear(ownerId));
        }

        @Override
        public void onHandoutSync(com.vttcaseiro.model.Handout handout) {
            onTable(() -> {
                boolean isNew = !receivedHandouts.containsKey(handout.getId());
                receivedHandouts.put(handout.getId(), handout);
                journalUi.refreshJournal();
                boolean mine = !handout.getRecipients().isEmpty();
                logEntries.add(LogEntry.system((isNew ? (mine ? "O mestre te mandou: " : "Nova anotação no diário: ")
                        : "Anotação atualizada no diário: ") + handout.getTitle() + " (aba Diário)"));
            });
        }

        @Override
        public void onGroupNote(com.vttcaseiro.model.Handout note) {
            onTable(() -> journalUi.onGroupNoteReceived(note));
        }

        @Override
        public void onBoardState(com.vttcaseiro.model.InvestigationBoard board) {
            onTable(() -> boardUi.onRemoteState(board));
        }

        @Override
        public void onBoardOp(com.vttcaseiro.model.InvestigationBoard.Op op) {
            onTable(() -> boardUi.onRemoteOp(op));
        }

        @Override
        public void onGroupNoteRemoved(String id) {
            onTable(() -> {
                if (groupNotes.remove(id) == null) return;
                if (networkService.isGm() && savesHere() && groupNotesStore != null) groupNotesStore.save(new ArrayList<>(groupNotes.values()));
                journalUi.refreshPlayerNotes();
            });
        }

        @Override
        public void onHandoutShow(com.vttcaseiro.model.Handout handout) {
            onTable(() -> {
                if (networkService.isGm()) return;
                if (journalList != null) {
                    journalItems.stream().filter(x -> x.getId().equals(handout.getId())).findFirst()
                            .ifPresent(x -> journalList.getSelectionModel().select(x));
                }
                journalUi.openHandoutWindow(handout);
            });
        }

        @Override
        public void onCampaignSync(com.vttcaseiro.model.Campaign c) {
            onTable(() -> {
                if (networkService.isGm() && !networkService.isConnected()) return;
                campaignSave.stop(); // edicao minha em cima da versao antiga nao pode voltar por cima da nova
                campaignFromTable = true;
                campaign = c;
                if (campaignView != null && campaignView.isShowing()) campaignView.reload(c);
                remindNextSession(c);
                refreshProgress();
                if (safetyView != null) safetyView.refresh();
            });
        }

        @Override
        public void onCharacterRemoved(String id) {
            onTable(() -> {
                if (networkService.isGm()) return; // o mestre nunca perde ficha por isso
                try {
                    CharacterSheetView view = openSheetViews.remove(id);
                    if (view != null) view.close();
                    if (characterService.removeById(id) != null) refreshCharacterList();
                } catch (IOException ex) {
                    logEntries.add(LogEntry.error("Não deu pra tirar a ficha escondida: " + ex.getMessage()));
                }
            });
        }

        @Override
        public void onCharacterDeleted(String id, String by) {
            onTable(() -> {
                deletingSheets.done(id);
                received.add(id); // nao mandar de novo a copia daqui no fim da entrada
                // entrei numa mesa a partir de uma campanha minha: a lista de apagadas DELA nao mexe nas minhas fichas
                if (by == null && networkService.getHostPort() <= 0 && !inOnlineFolder()) return;
                try {
                    String name = characterService.findById(id).map(CharacterSheet::getName).orElse(null);
                    if (name == null) return;
                    closeSheetWindows(id);
                    String file = characterService.deleteById(id);
                    if (file != null) characterFolders.deleted(file);
                    if (lastOpenedCharacter != null && id.equals(lastOpenedCharacter.getId())) lastOpenedCharacter = null;
                    refreshCharacterList();
                    partyUi.refreshPartyMemberList();
                    gmScreenSoon();
                    logEntries.add(LogEntry.system(by == null ? "A ficha " + name + " tinha sido apagada da mesa."
                            : by + " apagou a ficha " + name + " da mesa."));
                } catch (IOException ex) {
                    logEntries.add(LogEntry.error("Não deu pra tirar a ficha apagada: " + ex.getMessage()));
                }
            });
        }

        @Override
        public void onMobRemoved(String id) {
            onTable(() -> {
                if (networkService.isGm()) return;
                try {
                    if (mobService.removeById(id) != null) {
                        refreshMobList();
                        sheetFiles.refreshMobCount();
                    }
                } catch (IOException ex) {
                    logEntries.add(LogEntry.error("Não deu pra tirar o monstro escondido: " + ex.getMessage()));
                }
            });
        }

        @Override
        public void onHandoutRemoved(String id) {
            onTable(() -> {
                receivedHandouts.remove(id);
                journalUi.refreshJournal();
            });
        }

        @Override
        public void onGmRequest(String player, com.vttcaseiro.model.GmRequest request) {
            onTable(() -> {
                if (!approveRequests || "reaction".equals(request.getKind())) {
                    table.handleGmRequest(request, player);
                    return;
                }
                Alert ask = new Alert(Alert.AlertType.CONFIRMATION, describeRequest(request, player),
                        javafx.scene.control.ButtonType.YES, javafx.scene.control.ButtonType.NO);
                ask.setTitle("Pedido de " + player);
                ask.setHeaderText("Aplicar?");
                ask.initOwner(stage);
                if (ask.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.YES).isPresent()) {
                    table.handleGmRequest(request, player);
                } else {
                    announce("O mestre recusou o pedido de " + player + ".");
                }
            });
        }

        @Override
        public void onMapPing(String player, double x, double y) {
            onTable(() -> mapView.showPing(x, y, player));
        }

        @Override
        public void onMapCursor(String player, Double x, Double y) {
            if (AppSettings.getBool("cursor.show", true)) Platform.runLater(() -> mapView.showCursor(player, x, y));
        }

        @Override
        public void onMapMeasure(String player, java.util.List<Double> path, String text, boolean done) {
            if (AppSettings.getBool("cursor.show", true)) Platform.runLater(() -> mapView.showRemoteMeasure(player, path, text, done));
        }

        @Override
        public void onTyping(String player, boolean on) {
            Platform.runLater(() -> {
                if (on) typingNow.put(player, System.currentTimeMillis() + TYPING_SHOWN_MS);
                else typingNow.remove(player);
                refreshTyping();
            });
        }

        @Override
        public void onMapSounds(List<com.vttcaseiro.model.MapSound> sounds) {
            onTable(() -> table.applyRemoteSounds(sounds));
        }

        @Override
        public void onMapEffect(com.vttcaseiro.model.MapEffect effect) {
            if (AppSettings.getBool("efeitosMagia", true) && !lightMode()) onTable(() -> mapView.playEffect(effect));
        }

        @Override
        public void onWhisper(String player, String to, String text) {
            String id = networkService.lastChatId();
            com.vttcaseiro.net.NetMessage meta = networkService.lastChat();
            onTable(() -> logEntries.add(withChatMeta(LogEntry.whisper(player, to, text), id, meta)));
            if (!isMe(player)) Platform.runLater(() -> alertIfAway("Sussurro de " + player, text));
        }

        @Override
        public void onTokenUpdated(TokenModel token) {
            if (token == null) return;
            onTable(() -> sceneService.updateToken(token));
        }

        @Override
        public void onChat(String player, String text) {
            String id = networkService.lastChatId();
            com.vttcaseiro.net.NetMessage meta = networkService.lastChat();
            onTable(() -> {
                if ("servidor".equals(player)) {
                    logEntries.add(LogEntry.system(text));
                } else {
                    logEntries.add(withChatMeta(LogEntry.chat(player, text), id, meta));
                    if (!isMe(player) && mentionsMe(text)) alertIfAway(player + " chamou você", text);
                }
            });
        }

        @Override
        public void onCharacterSync(CharacterSheet character) {
            if (character == null) return;
            onTable(() -> {
                // copia que saiu de outro PC antes do meu apagar chegar no servidor: o apagar ja vem atras
                if (deletingSheets.ignoresSync(character.getId())) return;
                received.add(character.getId());
                gmScreenSoon();
                try {
                    // Guarda a ficha recebida na biblioteca da mesa (igual
                    // salvar localmente) e no cache de "fichas abertas" do
                    // service -- assim ela ja aparece na lista da mesa pra
                    // todo mundo, nao so na tela de quem a criou.
                    // storeFromNetwork (e nao save): troca a copia em memoria pela
                    // da rede e nunca recusa por nome -- e a ficha de outro jogador.
                    characterService.storeFromNetwork(character);
                    CharacterSheetView view = openSheetViews.get(character.getId());
                    if (view != null) view.reload(character);
                    var tview = templatesUi.templateViews.get(character.getId());
                    if (tview != null && character.usesTemplate()) {
                        tview.reload(character.getTemplate(), character.getTemplateValues());
                    }
                    refreshCharacterList();
                    partyUi.refreshPartyMemberList(); // pode ser alguem do grupo que ainda nao tinha nome
                    if (networkService.isGm()) table.pushSheetToTokens(character);
                    logEntries.add(LogEntry.system("Ficha sincronizada: " + character.getName()));
                } catch (IOException ex) {
                    logEntries.add(LogEntry.error("Não foi possível guardar ficha recebida: " + ex.getMessage()));
                }
            });
        }

        @Override
        public void onMobSync(MobSheet mob) {
            if (mob == null) return;
            onTable(() -> {
                try {
                    mobService.save(mob);
                    mobCountLabel.setText(mobService.list().size() + " monstro(s) nesta mesa.");
                    refreshMobList();
                    logEntries.add(LogEntry.system("Monstro sincronizado: " + mob.getName()));
                } catch (IOException ex) {
                    logEntries.add(LogEntry.error("Não foi possível guardar monstro recebido: " + ex.getMessage()));
                }
            });
        }

        @Override
        public void onPartySync(Party party) {
            if (party == null) return;
            onTable(() -> {
                partyService.replaceParty(party);
                partyUi.refreshPartyMemberList();
                partyUi.refreshPartyInventoryList();
                refreshPartyName.run();
                if (networkService.getHostPort() > 0) {
                    try {
                        partyService.save(); // um jogador mexeu no bau: fica gravado na mesa do mestre
                    } catch (IOException ex) {
                        logEntries.add(LogEntry.error("Não foi possível salvar o grupo: " + ex.getMessage()));
                    }
                }
            });
        }

        @Override
        public void onDisconnected(String reason) {
            // NetworkService ja zerou o client/server e atualizou o status
            // (netStatusLabel esta vinculado a ele, nao precisa mexer aqui) --
            // so falta avisar no chat.
            Platform.runLater(() -> {
                deletingSheets.clear();
                reconnectBanner.setVisible(false);
                routerPort.closeLater();
                if (tableListener == this) backHome();
                com.vttcaseiro.view.StatusIcons.setTable(null, null);
                refreshConnectionButton();
                refreshOnlinePlayers.run();
                logEntries.add(LogEntry.error("Desconectado: " + reason));
            });
        }

        @Override
        public void onReconnecting(int attempt, int max) {
            Platform.runLater(() -> {
                reconnectBanner.setText("Conexão caiu. Reconectando... (tentativa " + attempt + " de " + max + ")");
                reconnectBanner.setVisible(true);
                refreshConnectionButton();
                if (attempt == 1) logEntries.add(LogEntry.system("A conexão caiu. Tentando voltar sozinho..."));
            });
        }

        @Override
        public void onReconnected() {
            Platform.runLater(() -> {
                reconnectBanner.setVisible(false);
                logEntries.add(LogEntry.system("Reconectado! A mesa voltou."));
            });
        }
    }

    // ==================================================================
    // Acoes - dados / chat
    // ==================================================================

    /** Executa o que o ChatCommands entendeu do texto digitado. */
    void onChatInput(String raw) {
        ChatCommands.Command cmd = ChatCommands.parse(raw);
        switch (cmd.type()) {
            case EMPTY -> { }
            case HELP -> logEntries.add(LogEntry.system(cmd.text()));
            case ERROR -> logEntries.add(LogEntry.error(cmd.text()));
            case ROLL -> onRollDice(cmd.text());
            case HIDDEN_ROLL -> rollLabeled(null, cmd.text(), true);
            case WHISPER -> {
                if (networkService.isConnected()) {
                    networkService.sendWhisper(cmd.target(), cmd.text());
                } else {
                    logEntries.add(LogEntry.whisper(networkService.getPlayerName(), cmd.target(),
                            com.vttcaseiro.dice.InlineRolls.expand(cmd.text())));
                }
            }
            case TEXT -> {
                var shortcut = com.vttcaseiro.library.ImageShortcuts.match(cmd.text(), imageShortcuts().list());
                if (shortcut.isPresent()) sendChatAsset(shortcut.get().shortcut().assetId(), shortcut.get().rest());
                else say(cmd.text());
            }
            case EMOTE -> say(cmd.text());
            case TABLE -> gmTools.rollRandomTable(cmd.text(), gmOnlyMode());
            case LANGUAGE -> {
                if (networkService.isConnected()) networkService.sendChatLanguage(cmd.text(), cmd.target());
                else logEntries.add(LogEntry.chat(networkService.getPlayerName(), "[" + cmd.target() + "] " + cmd.text()));
            }
            case POLL -> startPoll(cmd.text());
            case AWAY -> setAway("on".equals(cmd.target()), cmd.text());
            case DRAW -> drawLots(cmd.text());
            case RENAME -> {
                networkService.rename(cmd.text());
                if (!networkService.isConnected()) {
                    if (networkNameField != null) networkNameField.setText(networkService.getPlayerName());
                    logEntries.add(LogEntry.system("Seu nome agora é " + networkService.getPlayerName() + "."));
                }
            }
            case COIN -> rollLabeled("Moeda (1 = cara, 2 = coroa)", "1d2", false);
            case CALC -> {
                try {
                    com.vttcaseiro.dice.Calc.Result r = com.vttcaseiro.dice.Calc.eval(cmd.text());
                    announce("Conta: " + r.detail() + " = " + r.total());
                } catch (com.vttcaseiro.dice.DiceException ex) {
                    logEntries.add(LogEntry.error(ex.getMessage()));
                }
            }
        }
    }

    /** /sortear: um nome da lista; sem lista, um dos jogadores conectados (fora os mestres e quem so assiste). */
    private void drawLots(String rest) {
        List<String> options = ChatCommands.drawOptions(rest);
        if (options.isEmpty()) {
            for (var p : networkService.getPlayers()) {
                if (p.name != null && !p.gm && !p.coGm && !p.spectator && !options.contains(p.name)) options.add(p.name);
            }
        }
        if (options.size() < 2) {
            logEntries.add(LogEntry.error(options.isEmpty() ? "Ninguém pra sortear. Use: /sortear Ana, Beto, Caio"
                    : "Só tem uma opção (" + options.get(0) + "). Use: /sortear Ana, Beto, Caio"));
            return;
        }
        String picked = options.get(new java.security.SecureRandom().nextInt(options.size()));
        announce("Sorteio entre " + String.join(", ", options) + ": " + picked + "!");
    }

    /** /ausente e /voltei (ou clicar na propria bolinha): so faz sentido numa mesa em rede. */
    private void setAway(boolean on, String note) {
        if (!networkService.isConnected()) {
            logEntries.add(LogEntry.system("Ausente só aparece pros outros numa mesa em rede."));
            return;
        }
        networkService.sendAway(on, note);
    }

    // ---------------- Atalhos de teclado ----------------

    /** Teclas de andar pelo mapa que estao apertadas agora -> "pan.up", "pan.left"... */
    private final java.util.Map<javafx.scene.input.KeyCode, String> panKeys = new java.util.EnumMap<>(javafx.scene.input.KeyCode.class);
    private static final double PAN_PIXELS_PER_SECOND = 900;

    /** Enquanto houver tecla apertada, a vista DESTE computador anda (na diagonal tambem); os outros nao veem nada. */
    private final javafx.animation.AnimationTimer panTimer = new javafx.animation.AnimationTimer() {
        private long last;

        @Override
        public void start() {
            last = 0;
            super.start();
        }

        @Override
        public void handle(long now) {
            if (panKeys.isEmpty() || mapView == null) {
                stop();
                panning = false;
                return;
            }
            double step = last == 0 ? PAN_PIXELS_PER_SECOND / 60 : Math.min(0.1, (now - last) / 1e9) * PAN_PIXELS_PER_SECOND;
            last = now;
            int dx = (panKeys.containsValue("pan.right") ? 1 : 0) - (panKeys.containsValue("pan.left") ? 1 : 0);
            int dy = (panKeys.containsValue("pan.down") ? 1 : 0) - (panKeys.containsValue("pan.up") ? 1 : 0);
            if (dx == 0 && dy == 0) return;
            double n = Math.hypot(dx, dy);
            mapView.panBy(dx * step / n, dy * step / n);
        }
    };
    private boolean panning;

    private void holdPan(javafx.scene.input.KeyCode key, String direction) {
        panKeys.put(key, direction);
        if (panning) return;
        panning = true;
        panTimer.start();
    }

    /** As setas andam dentro destes (lista de fichas, abas...), nao no mapa. */
    private static boolean arrowsBelongTo(javafx.scene.Node focus) {
        return focus instanceof javafx.scene.control.ListView || focus instanceof javafx.scene.control.TableView
                || focus instanceof javafx.scene.control.TreeView || focus instanceof javafx.scene.control.TabPane
                || focus instanceof javafx.scene.control.Slider || focus instanceof javafx.scene.control.RadioButton;
    }

    private void onMapKey(javafx.scene.input.KeyEvent e) {
        if (stage.getScene() == null || mapView == null) return;
        javafx.scene.Node focus = stage.getScene().getFocusOwner();
        if (focus instanceof javafx.scene.control.TextInputControl || focus instanceof javafx.scene.control.ComboBoxBase) return;
        if (e.isShortcutDown() && !e.isAltDown() && e.getCode() == javafx.scene.input.KeyCode.C) {
            copyTokens();
            e.consume();
            return;
        }
        if (e.isShortcutDown() && !e.isAltDown() && e.getCode() == javafx.scene.input.KeyCode.V) {
            pasteTokens();
            e.consume();
            return;
        }
        Keybindings.Combo pressed = comboOf(e);
        String exact = Keybindings.actionFor(pressed, false);
        if (exact != null && Keybindings.isGlobal(exact)) exact = null;
        if (exact == null) {
            if (e.isControlDown() || e.isAltDown() || e.isMetaDown()) return;
            if (e.isShiftDown() && com.vttcaseiro.library.SoundBoard.slotForKey(e.getCode()) >= 0 && networkService.isGm()) {
                soundUi.playBoardSlot(com.vttcaseiro.library.SoundBoard.slotForKey(e.getCode())); // mesa de efeitos
                e.consume();
                return;
            }
        }
        List<TokenModel> sel = mapView.getSelectedTokens();
        boolean handled = true;
        String action = exact != null ? exact : Keybindings.actionFor(pressed, true);
        if (action != null && Keybindings.isGlobal(action)) action = null;
        if (action != null && e.getCode() != javafx.scene.input.KeyCode.ESCAPE) {
            switch (action) {
                case "target" -> { // a selecao inteira vira o alvo (no lugar dos de antes); de novo, tira
                    if (!sel.isEmpty() && mapView.getTargets().size() == sel.size() && sel.stream().allMatch(mapView::isTargeted)) {
                        mapView.clearTargets();
                    } else {
                        mapView.setTargets(sel);
                    }
                }
                case "rotate" -> {
                    double deg = e.isShiftDown() ? -45 : 45;
                    for (TokenModel t : sel) if (table.canControl(t)) tokenActions.rotate(t, deg, false);
                }
                case "hide" -> {
                    if (networkService.isGm() && !sel.isEmpty()) {
                        boolean allHidden = sel.stream().allMatch(TokenModel::isHiddenFromPlayers);
                        sel.forEach(t -> tokenActions.setHidden(t, !allHidden));
                    }
                }
                case "tools.off" -> {
                    toolsOff.run();
                    mapView.clearSelection();
                }
                case "help" -> showShortcuts();
                case "mytoken" -> goToMyToken();
                case "pan.up", "pan.down", "pan.left", "pan.right" -> {
                    holdPan(e.getCode(), action);
                }
                default -> {
                    int n = Integer.parseInt(action.substring("tool.".length()));
                    if (n <= toolHotkeys.size()) {
                        // abre a categoria da ferramenta sozinho; neblina e paredes (6-9) so pro mestre
                        if (n <= 5 || networkService.isGm()) toolHotkeys.get(n - 1).fire();
                    }
                }
            }
            e.consume();
            return;
        }
        if (e.getCode() == javafx.scene.input.KeyCode.SPACE && mapView.addRulerWaypoint()) {
            e.consume(); // Espaco medindo/arrastando: parada na regua
            return;
        }
        switch (e.getCode()) {
            case DELETE, BACK_SPACE -> {
                List<TokenModel> mine = sel.stream().filter(table::canControl).toList();
                if (mine.isEmpty()) break;
                boolean ok = mine.size() == 1;
                if (!ok) {
                    Alert confirm = new Alert(Alert.AlertType.CONFIRMATION, "Remover " + mine.size() + " tokens do mapa?");
                    confirm.setHeaderText(null);
                    confirm.initOwner(stage);
                    ok = confirm.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isPresent();
                }
                if (ok) {
                    mine.forEach(tokenActions::remove);
                    mapView.clearSelection();
                }
            }
            case ESCAPE -> {
                toolsOff.run();
                mapView.clearSelection();
            }
            case UP, DOWN, LEFT, RIGHT -> {
                int dx = e.getCode() == javafx.scene.input.KeyCode.LEFT ? -1 : e.getCode() == javafx.scene.input.KeyCode.RIGHT ? 1 : 0;
                int dy = e.getCode() == javafx.scene.input.KeyCode.UP ? -1 : e.getCode() == javafx.scene.input.KeyCode.DOWN ? 1 : 0;
                if (!sel.isEmpty()) {
                    mapView.nudgeSelection(dx, dy);
                } else if (arrowsBelongTo(focus)) {
                    handled = false; // lista, arvore...: a seta e dela
                } else {
                    holdPan(e.getCode(), dy < 0 ? "pan.up" : dy > 0 ? "pan.down" : dx < 0 ? "pan.left" : "pan.right");
                }
            }
            case ADD, PLUS, EQUALS -> mapView.zoomBy(1.15);
            case SUBTRACT, MINUS -> mapView.zoomBy(1 / 1.15);
            default -> handled = false;
        }
        if (handled) e.consume();
    }

    static Keybindings.Combo comboOf(javafx.scene.input.KeyEvent e) {
        return new Keybindings.Combo(e.getCode(), e.isShortcutDown(), e.isShiftDown(), e.isAltDown());
    }

    /** Atalhos "em qualquer lugar" (busca unica, desfazer). Sem Ctrl/Alt, nao valem escrevendo num campo. */
    private void onGlobalKey(javafx.scene.input.KeyEvent e) {
        if (e.isConsumed() || Keybindings.modifierOnly(e.getCode())) return;
        Keybindings.Combo pressed = comboOf(e);
        String action = Keybindings.actionFor(pressed, false);
        if (action == null || !Keybindings.isGlobal(action)) return;
        javafx.scene.Node focus = stage.getScene() == null ? null : stage.getScene().getFocusOwner();
        if (!pressed.ctrl() && !pressed.alt() && (focus instanceof javafx.scene.control.TextInputControl
                || focus instanceof javafx.scene.control.ComboBoxBase)) return;
        switch (action) {
            case "search" -> showGlobalSearch();
            case "undo" -> onUndo();
            default -> {
                return;
            }
        }
        e.consume();
    }

    /** Foto do mapa como esta na tela (zoom, neblina, tokens), gravada num PNG que a pessoa escolhe. */
    void saveMapImage() {
        if (mapView == null || mapView.getWidth() < 2 || mapView.getHeight() < 2) return;
        javafx.scene.SnapshotParameters params = new javafx.scene.SnapshotParameters();
        javafx.scene.image.WritableImage shot = mapView.snapshot(params, null);
        byte[] png = com.vttcaseiro.view.ImageFiles.toPng(shot);
        if (png == null) {
            showError("Não deu pra tirar a imagem do mapa (a janela está grande demais?).");
            return;
        }
        javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
        fc.setTitle("Salvar imagem do mapa");
        String scene = sceneService.getScene() == null || sceneService.getScene().getName() == null ? "mapa"
                : sceneService.getScene().getName();
        String stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm"));
        fc.setInitialFileName(com.vttcaseiro.library.MesaBackup.safeName(scene + " " + stamp) + ".png");
        java.nio.file.Path pictures = java.nio.file.Path.of(System.getProperty("user.home"), "Pictures");
        if (java.nio.file.Files.isDirectory(pictures)) fc.setInitialDirectory(pictures.toFile());
        fc.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("Imagem PNG", "*.png"));
        File f = fc.showSaveDialog(stage);
        if (f == null) return;
        if (!f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".png")) f = new File(f.getPath() + ".png");
        try {
            java.nio.file.Files.write(f.toPath(), png);
            logEntries.add(LogEntry.system("Imagem do mapa salva em " + f.getPath()));
        } catch (IOException ex) {
            showError("Não foi possível salvar a imagem: " + ex.getMessage());
        }
    }

    static final String SCARS_PREF = "mapa.cicatrizes";
    static final String PREFETCH_PREF = "cena.preBaixar";
    private String lastPrefetched;

    /** Mestre conectado: avisa os jogadores das imagens da proxima cena da fila (eles pedem aos poucos o que falta). */
    void prefetchNextScene() {
        if (!networkService.isConnected() || !networkService.isGm() || sceneQueueStore == null
                || !AppSettings.getBool(PREFETCH_PREF, true)) return;
        java.util.Optional<String> next = com.vttcaseiro.service.SceneQueue.next(sceneQueueStore.load(), currentMapName);
        if (next.isEmpty() || next.get().equals(lastPrefetched)) return;
        String name = next.get();
        lastPrefetched = name;
        Thread t = new Thread(() -> {
            try {
                SceneModel s = mesaService.loadMap(name);
                if (s.isHiddenFromPlayers()) return; // cena escondida: nada vai antes da hora
                networkService.sendImagePrefetch(com.vttcaseiro.service.PartyArrival.imageIds(s));
            } catch (IOException | RuntimeException ex) {
                ErrorLog.problem("pré-baixar a próxima cena", ex);
            }
        }, "pre-baixa-proxima-cena");
        t.setDaemon(true);
        t.start();
    }
    /** PV que cada token tinha da ultima vez (pra saber quando caiu a 0). */
    private final java.util.Map<String, Integer> lastHp = new java.util.HashMap<>();

    private void rememberHp(TokenModel t) {
        if (t != null && t.getId() != null && t.getCurrentHp() != null) lastHp.put(t.getId(), t.getCurrentHp());
    }

    /** Caiu de PV acima de 0 pra 0 (ou menos): fica uma mancha de sangue embaixo dele (so o mestre poe). */
    private void scarIfDown(TokenModel t) {
        if (t == null || t.getId() == null) return;
        Integer now = t.getCurrentHp();
        Integer before = now == null ? lastHp.remove(t.getId()) : lastHp.put(t.getId(), now);
        if (before == null || now == null || before <= 0 || now > 0) return;
        if (sceneService.getScene().findToken(t.getId()).isEmpty()) return;
        double[] c = com.vttcaseiro.service.ZoneRules.center(sceneService.getScene(), t, t.getX(), t.getY());
        table.addScar(com.vttcaseiro.model.MapObject.SCAR_BLOOD, c[0], c[1], t.getFloor());
    }

    private String lastMyTokenId;

    /** Leva a tela ate o meu token; de novo, ate o proximo (quem tem varios: familiar, montaria...). */
    void goToMyToken() {
        if (mapView == null || sceneService.getScene() == null) return;
        List<TokenModel> mine = com.vttcaseiro.service.MyTokens.mine(sceneService.getScene().getTokens(),
                table::canControl, sceneService.getViewFloor());
        TokenModel t = com.vttcaseiro.service.MyTokens.next(mine, lastMyTokenId);
        if (t == null) {
            logEntries.add(LogEntry.system("Nenhum token seu neste andar da cena."));
            return;
        }
        lastMyTokenId = t.getId();
        mapView.centerOnToken(t);
        mapView.selectTokens(java.util.List.of(t));
    }

    private void showShortcuts() {
        Alert help = new Alert(Alert.AlertType.INFORMATION);
        help.initOwner(stage);
        help.setTitle("Atalhos do mapa");
        help.setHeaderText("Atalhos (com o foco fora dos campos de texto)");
        StringBuilder keys = new StringBuilder();
        for (var a : Keybindings.ACTIONS.entrySet()) {
            keys.append(Keybindings.label(Keybindings.comboFor(a.getKey()))).append("  ").append(a.getValue()).append('\n');
        }
        help.setContentText(keys + "Esc  desliga a ferramenta e limpa a seleção\n\n"
                + "Shift+arrastar no mapa vazio: seleciona vários tokens\n"
                + "Shift+clique: poe/tira um token da seleção\n"
                + "Setas: anda a seleção uma casa (sem nada escolhido, andam pelo mapa)   Delete: remove\n"
                + "+ e -: aproximam e afastam o mapa. Andar pelo mapa muda só a sua tela.\n"
                + "Ctrl+clique: mira   Alt+clique: ping   Shift+Alt+clique: olhem aqui (mestre)   Ctrl+Z: desfaz");
        javafx.scene.control.ButtonType change = new javafx.scene.control.ButtonType("Mudar atalhos...",
                javafx.scene.control.ButtonBar.ButtonData.LEFT);
        help.getButtonTypes().setAll(change, javafx.scene.control.ButtonType.OK);
        help.showAndWait().filter(b -> b == change).ifPresent(b -> showKeybindings());
    }

    private Runnable refreshToolKeyTips = () -> { };

    /** Janela de trocar as teclas: clica no botao da acao e aperta a tecla nova. */
    void showKeybindings() {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
        d.initOwner(stage);
        d.setTitle("Atalhos do teclado");
        d.setHeaderText("Clique num atalho e aperte a tecla nova (pode usar Ctrl, Shift e Alt junto).\n"
                + "Esc cancela. Delete deixa a ação sem tecla. Setas, Espaço e Enter são fixos.");
        javafx.scene.layout.GridPane g = new javafx.scene.layout.GridPane();
        g.setHgap(12);
        g.setVgap(6);
        g.setPadding(new Insets(10));
        java.util.Map<String, Button> buttons = new java.util.LinkedHashMap<>();
        Runnable paint = () -> buttons.forEach((a, b) -> b.setText(Keybindings.label(Keybindings.comboFor(a))));
        int row = 0;
        Boolean lastGlobal = null;
        java.util.List<java.util.Map.Entry<String, String>> ordered = new java.util.ArrayList<>(Keybindings.ACTIONS.entrySet());
        ordered.sort(java.util.Comparator.comparing(en -> Keybindings.isGlobal(en.getKey())));
        for (var a : ordered) {
            boolean global = Keybindings.isGlobal(a.getKey());
            if (lastGlobal == null || lastGlobal != global) {
                Label section = sectionLabel(global ? "Em qualquer lugar da janela" : "No mapa (com o mapa em foco)");
                g.add(section, 0, row++, 2, 1);
                lastGlobal = global;
            }
            Button key = new Button();
            key.setMinWidth(90);
            key.setFocusTraversable(false);
            key.setOnAction(e -> {
                key.setText("aperte...");
                key.requestFocus();
                key.setOnKeyPressed(k -> {
                    k.consume();
                    if (Keybindings.modifierOnly(k.getCode())) {
                        key.setText(comboOf(k).label().replaceAll("[^+]*$", "") + "...");
                        return; // segurando Ctrl/Shift/Alt: espera a tecla
                    }
                    key.setOnKeyPressed(null);
                    if (k.getCode() == javafx.scene.input.KeyCode.ESCAPE) {
                        paint.run();
                        return;
                    }
                    if (k.getCode() == javafx.scene.input.KeyCode.DELETE || k.getCode() == javafx.scene.input.KeyCode.BACK_SPACE) {
                        Keybindings.set(a.getKey(), (Keybindings.Combo) null);
                        paint.run();
                        return;
                    }
                    Keybindings.Combo combo = comboOf(k);
                    String why = Keybindings.whyNot(combo);
                    if (why != null) {
                        showError(why);
                        paint.run();
                        return;
                    }
                    String lost = Keybindings.set(a.getKey(), combo);
                    if (lost != null) logEntries.add(LogEntry.system("O atalho " + combo.label()
                            + " saiu de \"" + Keybindings.ACTIONS.get(lost) + "\" (ficou sem tecla)."));
                    paint.run();
                });
            });
            buttons.put(a.getKey(), key);
            g.addRow(row++, new Label(a.getValue()), key);
        }
        paint.run();
        javafx.scene.control.ButtonType reset = new javafx.scene.control.ButtonType("Voltar ao padrão",
                javafx.scene.control.ButtonBar.ButtonData.LEFT);
        d.getDialogPane().getButtonTypes().addAll(reset, javafx.scene.control.ButtonType.CLOSE);
        Button resetBtn = (Button) d.getDialogPane().lookupButton(reset);
        resetBtn.addEventFilter(javafx.event.ActionEvent.ACTION, e -> {
            e.consume(); // nao fecha
            Keybindings.resetAll();
            paint.run();
        });
        d.getDialogPane().setContent(g);
        d.showAndWait();
        refreshToolKeyTips.run();
    }

    private void onRollDice(String expression) {
        rollLabeled(null, expression, false);
    }

    private void onRollAdvantage() {
        if (rollsOverNetwork()) {
            sendModeRoll("Vantagem", "1d20", "advantage", 0, false);
            return;
        }
        addLocalRoll("Vantagem", DiceRoller.rollWithAdvantage(0), false);
    }

    private void onRollDisadvantage() {
        if (rollsOverNetwork()) {
            sendModeRoll("Desvantagem", "1d20", "disadvantage", 0, false);
            return;
        }
        addLocalRoll("Desvantagem", DiceRoller.rollWithDisadvantage(0), false);
    }

    // ---------------- modo de rolagem e "falar como" (seletor do chat)

    /** "publica", "mestre" (so voce e o mestre), "eu" (so voce: rola aqui), "cegas" (so o mestre ve). */
    private String rollMode = "publica";
    /** Nome com que as mensagens digitadas saem (null = o seu). */
    private String speakAs;
    private javafx.scene.control.MenuButton chatModeButton;

    /** Rola pela rede? (offline ou "so eu": rola aqui mesmo) */
    private boolean rollsOverNetwork() {
        return networkService.isConnected() && !"eu".equals(rollMode);
    }

    private void sendModeRoll(String label, String expression, String advMode, int modifier, boolean hidden) {
        networkService.sendRoll(label, expression, advMode, modifier, hidden || "mestre".equals(rollMode),
                "cegas".equals(rollMode));
    }

    /** Rolagem que so o mestre (e quem rolou) deve ver, pelo modo escolhido. */
    private boolean gmOnlyMode() {
        return "mestre".equals(rollMode) || "cegas".equals(rollMode) || "eu".equals(rollMode);
    }

    static String rollModeLabel(String mode) {
        return switch (mode) {
            case "mestre" -> "só pro mestre";
            case "eu" -> "só eu";
            case "cegas" -> "às cegas";
            default -> "pública";
        };
    }

    /** Texto do botao: "Lyra · pública". */
    private void refreshChatModeButton() {
        if (chatModeButton == null) return;
        String who = speakAs == null ? "Você" : speakAs;
        chatModeButton.setText(who + " · " + rollModeLabel(rollMode));
        chatModeButton.getStyleClass().remove("chat-mode-secret");
        if (!"publica".equals(rollMode)) chatModeButton.getStyleClass().add("chat-mode-secret");
    }

    /** Monta o menu na hora de abrir (os personagens e PdMs mudam durante o jogo). */
    private void fillChatModeMenu() {
        chatModeButton.getItems().clear();
        javafx.scene.control.ToggleGroup who = new javafx.scene.control.ToggleGroup();
        javafx.scene.control.MenuItem whoTitle = new javafx.scene.control.MenuItem("Falar como");
        whoTitle.setDisable(true);
        chatModeButton.getItems().add(whoTitle);
        List<String> names = new ArrayList<>();
        names.add(null);
        boolean gm = networkService.isGm();
        for (String n : characterService.list()) {
            try {
                CharacterSheet s = characterService.open(n);
                if (gm || java.util.Objects.equals(s.getOwnerPlayerId(), networkService.getPlayerId())) names.add(s.getName());
            } catch (IOException | RuntimeException ignored) {
                // ficha ilegivel
            }
        }
        if (gm) {
            for (TokenModel t : sceneService.getScene().getTokens()) {
                if (t.getMobSheetId() != null && !names.contains(t.getName())) names.add(t.getName());
            }
        }
        for (String n : names) {
            javafx.scene.control.RadioMenuItem it = new javafx.scene.control.RadioMenuItem(
                    n == null ? "Você (" + networkService.getPlayerName() + ")" : n);
            it.setToggleGroup(who);
            it.setSelected(java.util.Objects.equals(n, speakAs));
            it.setOnAction(e -> {
                speakAs = n;
                refreshChatModeButton();
            });
            chatModeButton.getItems().add(it);
        }
        chatModeButton.getItems().add(new javafx.scene.control.SeparatorMenuItem());
        javafx.scene.control.MenuItem rollTitle = new javafx.scene.control.MenuItem("Rolagens");
        rollTitle.setDisable(true);
        chatModeButton.getItems().add(rollTitle);
        javafx.scene.control.ToggleGroup modes = new javafx.scene.control.ToggleGroup();
        String[][] opts = {{"publica", "Pública (todos veem)"}, {"mestre", "Só pro mestre (você e o mestre)"},
                {"eu", "Só eu (rola aqui, ninguém mais vê)"}, {"cegas", "Às cegas (só o mestre vê o resultado)"}};
        for (String[] o : opts) {
            javafx.scene.control.RadioMenuItem it = new javafx.scene.control.RadioMenuItem(o[1]);
            it.setToggleGroup(modes);
            it.setSelected(o[0].equals(rollMode));
            it.setOnAction(e -> {
                rollMode = o[0];
                refreshChatModeButton();
            });
            chatModeButton.getItems().add(it);
        }
    }

    /** Mensagem digitada no chat: sai com o nome escolhido em "falar como". */
    private void say(String text) {
        if (speakAs == null) {
            announce(text);
            return;
        }
        if (networkService.isConnected()) {
            networkService.sendChatAs(speakAs, text);
        } else {
            logEntries.add(LogEntry.chat(speakAs, com.vttcaseiro.dice.InlineRolls.expand(text)));
        }
    }

    /** Codifica um arquivo de imagem pra viajar pela rede dentro da
     * propria mensagem (ver ImageCodec). Se nao der (arquivo grande
     * demais, sem permissao de leitura, etc.), avisa no chat e devolve
     * null -- quem chamou continua criando o token/cena mesmo assim, so
     * sem a imagem chegando pros outros jogadores (localmente continua
     * funcionando normal, pelo caminho do arquivo). */
    private String encodeImageOrWarn(String imagePath) {
        if (imagePath == null) {
            return null;
        }
        try {
            return ImageCodec.encodeFile(Path.of(imagePath));
        } catch (IOException ex) {
            logEntries.add(LogEntry.system(
                    "Aviso: " + ex.getMessage() + " A imagem só vai aparecer nesta maquina."));
            return null;
        }
    }

    void showError(String message) {
        ErrorLog.problem(message); // o que apareceu na tela tambem fica no registro
        Alert alert = new Alert(Alert.AlertType.ERROR, message);
        alert.setHeaderText(null);
        alert.showAndWait();
    }

    /** Tamanhos da interface oferecidos nas configuracoes (1 = o do Windows). */
    static final double[] UI_SCALES = {0.9, 1.0, 1.1, 1.25, 1.5, 1.75};

    /**
     * Tamanho da letra e da interface escolhido nas configuracoes: multiplica a escala do Windows (precisa ser antes
     * do JavaFX abrir, por isso vale na proxima vez que o programa abrir).
     */
    static void applyUiScale() {
        double chosen;
        try {
            chosen = Double.parseDouble(AppSettings.getString("ui.scale", "1"));
        } catch (RuntimeException ex) {
            chosen = 1;
        }
        if (Math.abs(chosen - 1) < 0.01 || System.getProperty("glass.win.uiScale") != null) return;
        double system = 1;
        try {
            system = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice()
                    .getDefaultConfiguration().getDefaultTransform().getScaleX();
        } catch (Throwable ignored) {
            // sem tela pra perguntar: usa 1
        }
        String v = String.valueOf(Math.round(system * chosen * 100) / 100.0);
        System.setProperty("glass.win.uiScale", v);
        System.setProperty("glass.gtk.uiScale", v);
    }

    /** Fui eu que mandei? (nome desta conexao) */
    boolean isMe(String player) {
        String me = networkService.getPlayerName();
        return player != null && me != null && player.trim().equalsIgnoreCase(me.trim());
    }

    /** O texto chama por mim: "@Nome" ou o nome como palavra solta. */
    boolean mentionsMe(String text) {
        String me = networkService.getPlayerName();
        if (text == null || me == null || me.isBlank()) return false;
        return java.util.regex.Pattern.compile("(?iu)(^|[^\\p{L}\\p{N}])@?" + java.util.regex.Pattern.quote(me.trim())
                + "($|[^\\p{L}\\p{N}])").matcher(text).find();
    }

    private TextField networkNameField;

    /** Nome novo: o que mostra "voce" (lista, fichas sem jogador, chat) volta a bater. */
    private void refreshAfterRename() {
        if (chatListView != null) chatListView.refresh();
        if (mapView != null) mapView.rebuildTokens();
    }

    /** Chat silenciado pelo mestre: o campo do jogador avisa (o servidor e quem barra). */
    void applyChatLock(boolean on) {
        if (chatInputField == null) return;
        boolean player = on && !networkService.isGm();
        chatInputField.setPromptText(player ? "O mestre silenciou o chat (rolagens e /w continuam)"
                : "Mensagem ou /r 2d6+3   (/ajuda)");
    }

    /** O mestre chamou todos: aviso no chat, som e aviso do Windows (se o programa estiver por tras). */
    void callAllReceived(String who) {
        String name = who == null || who.isBlank() ? "O mestre" : who;
        logEntries.add(LogEntry.system("📣 " + name + " está chamando todo mundo!"));
        try {
            java.awt.Toolkit.getDefaultToolkit().beep();
        } catch (RuntimeException | Error ex) {
            // sem som, tudo bem
        }
        if (desktopAlert != null) desktopAlert.notify("Chamando todos", name + " está chamando todo mundo na mesa!");
        if (stage != null && stage.isIconified()) stage.setIconified(false);
    }

    void alertIfAway(String title, String text) {
        if (desktopAlert != null) desktopAlert.notify(title, text);
    }

    static final String TURN_ALERT_PREF = "aviso.vezAberto";
    private final Label turnBanner = new Label();
    private javafx.animation.PauseTransition turnBannerHide;

    /** Faixa "Sua vez" no alto do mapa + um som curto, com o programa aberto (a opcao desliga). */
    void showMyTurnHere(String tokenName) {
        if (!AppSettings.getBool(TURN_ALERT_PREF, true)) return;
        try {
            java.awt.Toolkit.getDefaultToolkit().beep();
        } catch (RuntimeException | Error ex) {
            // sem som, tudo bem
        }
        turnBanner.setText("⚔  Sua vez: " + tokenName);
        turnBanner.setVisible(true);
        if (turnBannerHide == null) {
            turnBannerHide = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(5));
            turnBannerHide.setOnFinished(e -> turnBanner.setVisible(false));
        }
        turnBannerHide.playFromStart();
    }

    /** Chamado quando a iniciativa muda: avisa quando chega a vez de um token meu. */
    void checkMyTurnAlert() {
        if (desktopAlert == null || !networkService.isConnected()) return;
        var enc = sceneService.getScene().getEncounter();
        java.util.Optional<TokenModel> t = table.currentTurnToken();
        String key = t.map(tok -> tok.getId() + "#" + enc.getRound()).orElse(null);
        if (java.util.Objects.equals(key, lastTurnAlert)) return;
        lastTurnAlert = key;
        if (networkService.isGm() || networkService.isSpectator()) return; // o mestre ja controla a fila
        t.filter(tok -> !com.vttcaseiro.service.MyTokens.mine(List.of(tok), table::canControl, tok.getFloor()).isEmpty())
                .ifPresent(tok -> {
                    String name = tok.getName() == null ? "" : tok.getName();
                    desktopAlert.notify("Sua vez!", "É a vez de " + name + " no combate.");
                    showMyTurnHere(name);
                });
    }

    /** Junta o relatorio de erro e copia (pra colar no WhatsApp). */
    void copyErrorReport() {
        String text = ErrorReport.build(ErrorLog.folder(), ErrorLog.recentLines(ErrorReport.RECENT), null);
        javafx.scene.input.ClipboardContent c = new javafx.scene.input.ClipboardContent();
        c.putString(text);
        javafx.scene.input.Clipboard.getSystemClipboard().setContent(c);
        Alert done = new Alert(Alert.AlertType.INFORMATION, "Relatório copiado. Cole (Ctrl+V) numa conversa com quem cuida "
                + "do programa. Ele não leva senhas, chaves nem o nome da sua pasta de usuário.");
        if (stage != null && stage.isShowing()) done.initOwner(stage);
        done.setHeaderText(null);
        done.setTitle("Relatório de erro");
        done.showAndWait();
    }

    /** "Testar minha conexão": roda os testes fora da tela e mostra o resultado. */
    void showConnectionCheck(javafx.stage.Window owner) {
        Stage win = new Stage();
        if (owner != null) win.initOwner(owner);
        win.setTitle("Testar minha conexão");
        Label head = new Label("Testando... (até uns 15 segundos)");
        head.getStyleClass().add("section-title");
        head.setWrapText(true);
        VBox list = new VBox(8);
        Button again = new Button("Testar de novo");
        Button copy = new Button("Copiar resultado");
        copy.setDisable(true);
        String[] lastText = {""};
        Runnable[] run = new Runnable[1];
        run[0] = () -> {
            head.setText("Testando... (até uns 15 segundos)");
            list.getChildren().clear();
            again.setDisable(true);
            copy.setDisable(true);
            networkService.pingNow();
            Thread th = new Thread(() -> {
                try {
                    Thread.sleep(1500); // da tempo do ping de agora voltar
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
                ConnectionCheck.Status st = new ConnectionCheck.Status(networkService.isConnected(), networkService.isHosting(),
                        networkService.connectedPlace(), networkService.connectedHost(), networkService.connectedPort(),
                        networkService.roundTripMs());
                java.util.List<ConnectionCheck.Item> items = ConnectionCheck.run(ConnectionCheck.NETWORK, RelaySettings.forCloud(), st);
                Platform.runLater(() -> {
                    head.setText(ConnectionCheck.summary(items));
                    for (ConnectionCheck.Item i : items) {
                        String mark = switch (i.level()) {
                            case OK -> "✔";
                            case AVISO -> "⚠";
                            case FALHOU -> "✖";
                            case INFO -> "•";
                        };
                        Label title = new Label(mark + "  " + i.title());
                        title.setStyle("-fx-font-weight: bold;" + switch (i.level()) {
                            case OK -> "-fx-text-fill: #4caf50;";
                            case AVISO -> "-fx-text-fill: #e0a030;";
                            case FALHOU -> "-fx-text-fill: #e05050;";
                            case INFO -> "";
                        });
                        Label detail = new Label(i.detail());
                        detail.setWrapText(true);
                        detail.getStyleClass().add("label-muted");
                        list.getChildren().add(new VBox(2, title, detail));
                    }
                    lastText[0] = ConnectionCheck.asText(items);
                    again.setDisable(false);
                    copy.setDisable(false);
                });
            }, "teste-de-conexao");
            th.setDaemon(true);
            th.start();
        };
        again.setOnAction(e -> run[0].run());
        copy.setOnAction(e -> {
            javafx.scene.input.ClipboardContent c = new javafx.scene.input.ClipboardContent();
            c.putString("Teste de conexão do Customizr\n" + lastText[0]);
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(c);
            copy.setText("Copiado!");
        });
        VBox box = new VBox(12, head, list, new HBox(8, again, copy));
        box.setPadding(new Insets(14));
        ScrollPane sp = new ScrollPane(box);
        sp.setFitToWidth(true);
        Scene sc = new Scene(sp, 460, 440);
        sc.getStylesheets().add(getClass().getResource("/style.css").toExternalForm());
        win.setScene(sc);
        com.vttcaseiro.view.Icons.applyTo(win);
        win.show();
        run[0].run();
    }

    /** Exporta configuracoes, cofre, icones de condicao, figurinhas e GIFs num .zip. */
    void onExportPersonal(javafx.stage.Window owner) {
        Alert ask = new Alert(Alert.AlertType.CONFIRMATION);
        if (owner != null) ask.initOwner(owner);
        ask.setTitle("Levar minhas coisas pra outro computador");
        ask.setHeaderText("Vai junto: tema, atalhos, volume e outras configurações, o cofre de personagens, os ícones de "
                + "condição, as figurinhas e os GIFs. As mesas não vão (use o backup da mesa).");
        CheckBox identity = new CheckBox("Levar também a minha identidade (o outro computador entra nas mesas como sendo "
                + "você; use só se este computador vai deixar de ser usado)");
        identity.setWrapText(true);
        identity.setMaxWidth(420);
        ask.getDialogPane().setContent(identity);
        if (ask.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return;
        javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
        fc.setTitle("Salvar minhas configurações");
        fc.setInitialFileName("customizr-minhas-configuracoes.zip");
        fc.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("Arquivo .zip", "*.zip"));
        java.io.File f = fc.showSaveDialog(owner);
        if (f == null) return;
        try {
            int n = PersonalBackup.export(stickerHome(), f.toPath(), identity.isSelected());
            Alert ok = new Alert(Alert.AlertType.INFORMATION, "Pronto: " + n + " arquivos em " + f.getName()
                    + ". No outro computador: Configurações > Minhas configurações > Trazer de outro computador."
                    + (identity.isSelected() ? "\n\nEsse arquivo leva a sua identidade: não mande pra ninguém." : ""));
            if (owner != null) ok.initOwner(owner);
            ok.setHeaderText(null);
            ok.showAndWait();
        } catch (IOException | RuntimeException ex) {
            showError("Não deu pra salvar: " + ex.getMessage());
        }
    }

    /** Traz o .zip de outro computador. */
    void onImportPersonal(javafx.stage.Window owner) {
        javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
        fc.setTitle("Trazer configurações de outro computador");
        fc.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("Arquivo .zip", "*.zip"));
        java.io.File f = fc.showOpenDialog(owner);
        if (f == null) return;
        try {
            boolean hasId = PersonalBackup.hasIdentity(f.toPath());
            boolean takeId = false;
            if (hasId) {
                Alert ask = new Alert(Alert.AlertType.CONFIRMATION, "Esse arquivo traz a identidade do outro computador. "
                        + "Trocar a deste pela de lá? Assim as mesas reconhecem você como lá (mestre continua mestre). "
                        + "A identidade de agora deste computador se perde.");
                if (owner != null) ask.initOwner(owner);
                ask.setHeaderText(null);
                javafx.scene.control.ButtonType yes = new javafx.scene.control.ButtonType("Trocar a identidade");
                javafx.scene.control.ButtonType no = new javafx.scene.control.ButtonType("Manter a deste computador");
                ask.getButtonTypes().setAll(yes, no, javafx.scene.control.ButtonType.CANCEL);
                java.util.Optional<javafx.scene.control.ButtonType> b = ask.showAndWait();
                if (b.isEmpty() || b.get() == javafx.scene.control.ButtonType.CANCEL) return;
                takeId = b.get() == yes;
            }
            PersonalBackup.Result r = PersonalBackup.importFrom(f.toPath(), stickerHome(), takeId, AppSettings::putAll);
            stickers = null; // relê as figurinhas e GIFs
            gifs = null;
            Alert ok = new Alert(Alert.AlertType.INFORMATION, "Trazido: " + r.prefs() + " configurações e " + r.files()
                    + " arquivos" + (r.skipped() > 0 ? " (" + r.skipped() + " já existiam aqui e ficaram como estavam)" : "")
                    + (r.identity() ? ", e a identidade" : "") + ".\n\nFeche e abra o programa pra tudo valer (tema, atalhos, idioma).");
            if (owner != null) ok.initOwner(owner);
            ok.setHeaderText(null);
            ok.showAndWait();
        } catch (IOException | RuntimeException ex) {
            showError("Não deu pra trazer: " + ex.getMessage());
        }
    }

    /** Abre a pasta dos registros no Explorer. */
    private void openLogsFolder() {
        try {
            java.nio.file.Files.createDirectories(ErrorLog.folder());
            getHostServices().showDocument(ErrorLog.folder().toUri().toString());
        } catch (IOException | RuntimeException ex) {
            showError("A pasta dos registros fica em: " + ErrorLog.folder());
        }
    }

    public static void main(String[] args) {
        ErrorLog.install(); // registro em arquivo e "pega erro inesperado" antes de tudo
        // O JavaFX reserva so 512 MB de memoria de video por padrao; mapa grande + tokens + troca de cena passavam
        // disso e a tela congelava ("Texture ... is null"). E so um teto: a placa usa o que tiver.
        if (System.getProperty("prism.maxvram") == null) System.setProperty("prism.maxvram", "2G");
        applyUiScale();
        launch(args);
    }
}
