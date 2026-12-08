package com.vttcaseiro.app;

import com.vttcaseiro.view.MesaSelectorView;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Rede da mesa: playit/ponte, convite, backups automaticos, exportar a mesa, hospedar e entrar numa mesa online.
 * Separado do Main pra ele ficar menor; o resto da tela e acessado por {@code ui}.
 */
final class NetworkActions {
    private final Main ui;

    NetworkActions(Main ui) {
        this.ui = ui;
        super();
    }

    // ==================================================================
    // Acoes - rede
    // ==================================================================

    /** IPs desta maquina na rede (IPv4, sem loopback) pra montar o link do navegador. */
    static List<String> localIpv4Addresses() {
        List<String> out = new java.util.ArrayList<>();
        try {
            for (java.net.NetworkInterface ni : java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (java.net.InetAddress addr : java.util.Collections.list(ni.getInetAddresses())) {
                    if (addr instanceof java.net.Inet4Address && !addr.isLoopbackAddress()) out.add(addr.getHostAddress());
                }
            }
        } catch (java.net.SocketException ignored) {
            // sem lista de interfaces: cai no localhost
        }
        return out;
    }

    public static final String PLAYIT_DOWNLOAD = "https://playit.gg/download";

    /**
     * Passo a passo do playit.gg: um tunel que roda no PC do mestre e da um endereco publico pra mesa, sem abrir
     * porta no roteador e sem servidor de ponte. O mestre cola aqui o endereco que o playit mostrou; o programa testa
     * e mostra o que passar pros jogadores.
     */
    javafx.scene.Node buildPlayitSection() {
        Label steps = new Label("""
                1. Baixe e abra o playit.gg (programa grátis; crie a conta quando ele pedir).
                2. No site do playit: "Add Tunnel" > tipo "TCP" > porta local 55055 (a de "Hospedar aqui").
                3. Clique em "Hospedar aqui" (de preferência com senha da mesa).
                4. Cole abaixo o endereço que o playit mostrou pro túnel (ex.: algo.ply.gg:12345).
                O playit precisa ficar aberto enquanto vocês jogam.""");
        steps.setWrapText(true);
        Button download = new Button("Baixar o playit.gg", com.vttcaseiro.view.Icons.icon("download", 14));
        download.setOnAction(e -> ui.getHostServices().showDocument(PLAYIT_DOWNLOAD));
        TextField address = new TextField(AppSettings.getString("playit.endereco", ""));
        address.setPromptText("endereço do túnel, ex.: algo.ply.gg:12345");
        HBox.setHgrow(address, Priority.ALWAYS);
        Button test = new Button("Testar e mostrar pros jogadores");
        test.setMinWidth(Region.USE_PREF_SIZE);
        Label result = new Label();
        result.setWrapText(true);
        result.setVisible(false);
        result.setManaged(false);
        Button copy = new Button("Copiar endereço");
        copy.setVisible(false);
        copy.setManaged(false);
        test.setOnAction(e -> {
            String[] hp = com.vttcaseiro.view.MesaSelectorView.splitHostPort(address.getText());
            if (hp == null) {
                ui.showError("Cole o endereço completo que o playit mostrou, com a porta no fim (ex.: algo.ply.gg:12345).");
                return;
            }
            if (!ui.networkService.isConnected() || !ui.networkService.isGm()) {
                ui.showError("Clique em \"Hospedar aqui\" primeiro: o túnel do playit leva os jogadores até a mesa hospedada.");
                return;
            }
            AppSettings.setString("playit.endereco", hp[0] + ":" + hp[1]);
            test.setDisable(true);
            result.setText("Testando o túnel...");
            result.setStyle("");
            result.setVisible(true);
            result.setManaged(true);
            Thread t = new Thread(() -> {
                String problem = testTunnel(hp[0], Integer.parseInt(hp[1]));
                Platform.runLater(() -> {
                    test.setDisable(false);
                    String forPlayers = "Jogadores: \"Entrar numa mesa online\" > endereço " + hp[0] + ", porta " + hp[1]
                            + (ui.networkService.isTls() ? " (e marcar \"Mesa criptografada\")" : "") + " e a senha da mesa.";
                    if (problem == null) {
                        result.setText("Túnel funcionando! " + forPlayers);
                        result.setStyle("-fx-text-fill: #8FE0AE;");
                        ui.logEntries.add(LogEntry.system("playit.gg: túnel funcionando em " + hp[0] + ":" + hp[1] + "."));
                    } else {
                        result.setText(problem + "\n(Se o playit já mostra o túnel como ativo, pode tentar mesmo assim. "
                                + forPlayers + ")");
                        result.setStyle("-fx-text-fill: -c-danger;");
                    }
                    copy.setVisible(true);
                    copy.setManaged(true);
                });
            }, "testar-playit");
            t.setDaemon(true);
            t.start();
        });
        copy.setOnAction(e -> {
            String[] hp = com.vttcaseiro.view.MesaSelectorView.splitHostPort(address.getText());
            if (hp == null) return;
            javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
            cc.putString(hp[0] + ":" + hp[1]);
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(cc);
            ui.logEntries.add(LogEntry.system("Endereço copiado: " + hp[0] + ":" + hp[1] + " (o jogador pode colar tudo no campo Endereço)."));
        });
        HBox row = new HBox(6, address, test);
        row.setAlignment(Pos.CENTER_LEFT);
        Label safety = new Label("Pelo túnel, qualquer pessoa com o endereço chega na tela de senha: use senha da mesa.");
        safety.getStyleClass().add("label-muted");
        safety.setWrapText(true);
        VBox body = new VBox(8, steps, download, row, result, copy, safety);
        body.setVisible(false);
        body.setManaged(false);
        Label toggle = new Label("▸  Jogar pela internet com playit.gg (sem abrir porta)");
        toggle.getStyleClass().add("hint-toggle");
        toggle.setCursor(javafx.scene.Cursor.HAND);
        toggle.setOnMouseClicked(e -> {
            boolean show = !body.isVisible();
            body.setVisible(show);
            body.setManaged(show);
            toggle.setText((show ? "▾" : "▸") + "  Jogar pela internet com playit.gg (sem abrir porta)");
        });
        return new VBox(8, toggle, body);
    }

    /**
     * Abre uma conexao pelo endereco publico do tunel e confere se quem atende e a mesa (o servidor manda o desafio
     * de senha logo que alguem conecta). Devolve null se deu certo, ou o problema explicado.
     */
    static String testTunnel(String host, int port) {
        try (java.net.Socket s = new java.net.Socket()) {
            s.connect(new java.net.InetSocketAddress(host, port), 8000);
            s.setSoTimeout(6000);
            java.io.InputStream in = s.getInputStream();
            byte[] buf = new byte[256];
            int n = in.read(buf);
            if (n <= 0) return "O túnel conectou, mas a mesa não respondeu. O playit está apontando pra porta 55055?";
            String first = new String(buf, 0, n, java.nio.charset.StandardCharsets.UTF_8);
            if (first.contains("\"type\"")) return null; // mensagem do servidor da mesa
            return "Alguém respondeu nesse endereço, mas não parece a mesa (com TLS ligado isso é normal).";
        } catch (java.net.UnknownHostException ex) {
            return "Endereço não encontrado: " + host + ". Confira se copiou certo do playit.";
        } catch (java.net.SocketTimeoutException ex) {
            return "O túnel não respondeu a tempo. O playit está aberto e com o túnel ativo?";
        } catch (java.io.IOException ex) {
            return "Não deu pra conectar pelo túnel (" + ex.getMessage() + "). O playit está aberto e o túnel aponta "
                    + "pra porta 55055?";
        }
    }

    /** O que copiar pros jogadores enquanto a mesa esta na ponte (null = nao esta). */
    String relayInvite;
    /** Cada pedido de abrir na ponte ganha um numero: a resposta de um pedido antigo nao mexe na tela. */
    private int relayRequest;

    /**
     * Abre a mesa hospedada aqui numa ponte (codigo fixo por mesa, guardado em ponte.properties), sem travar a tela.
     * {@code automatic}: foi o programa que pediu ao abrir a mesa, entao um erro vira aviso no chat (nao uma janela) e
     * uma falha passageira continua tentando.
     */
    void onOpenRelay(String address, String key, boolean automatic, Label info, Button copyInvite) {
        if (ui.networkService.getHostPort() <= 0) {
            ui.showError("Hospede a mesa primeiro (botão \"Hospedar aqui\").");
            return;
        }
        Optional<com.vttcaseiro.relay.RelayInvite.Address> parsed = com.vttcaseiro.relay.RelayInvite.Address.parse(address);
        if (parsed.isEmpty()) {
            ui.showError("Digite o endereço da ponte (ex.: meuservidor.com ou meuservidor.com:55070).");
            return;
        }
        com.vttcaseiro.relay.RelayInvite.Address where = parsed.get();
        String code, secret;
        try {
            java.util.Properties p = new java.util.Properties();
            java.nio.file.Path file = ui.mesaRepository.getRoot().resolve("ponte.properties");
            if (java.nio.file.Files.exists(file)) {
                try (var r = java.nio.file.Files.newBufferedReader(file)) { p.load(r); }
            }
            if (p.getProperty("codigo") == null || p.getProperty("segredo") == null) {
                p.setProperty("codigo", com.vttcaseiro.relay.RelayHostLink.newCode());
                p.setProperty("segredo", com.vttcaseiro.relay.RelayHostLink.newSecret());
                java.io.StringWriter text = new java.io.StringWriter();
                p.store(text, "Customizr - código desta mesa na ponte");
                com.vttcaseiro.library.AtomicFiles.writeString(file, text.toString());
            }
            code = p.getProperty("codigo");
            secret = p.getProperty("segredo");
        } catch (IOException | IllegalArgumentException ex) {
            ui.showError("Não deu pra ler ou gravar o código desta mesa (ponte.properties): " + ex.getMessage());
            return;
        }
        int request = ++relayRequest;
        relayInvite = null;
        ui.initiative.showNode(copyInvite, false);
        info.setText("Entrando na ponte " + where + "...");
        ui.initiative.showNode(info, true);
        Thread t = new Thread(() -> {
            boolean ready = false;
            Exception problem = null;
            try {
                ready = ui.networkService.openRelay(where.host(), where.port(), code, secret, key, automatic,
                        msg -> Platform.runLater(() -> {
                            if (ui.networkService.getHostPort() > 0) ui.logEntries.add(LogEntry.system(msg));
                            // entrou depois de tentar, caiu ou voltou: o convite continua o mesmo
                            if (request == relayRequest && ui.networkService.getRelayCode() != null) {
                                info.setText(msg + "\n" + inviteText(new com.vttcaseiro.relay.RelayInvite(code, where)));
                            }
                        }));
            } catch (IOException | RuntimeException ex) {
                problem = ex;
            }
            boolean open = ready;
            Exception failed = problem;
            Platform.runLater(() -> {
                if (request != relayRequest || ui.networkService.getHostPort() <= 0) return;
                if (failed != null) {
                    ui.initiative.showNode(info, false);
                    ErrorLog.problem("Ponte " + where + ": " + failed.getMessage());
                    String text = relayErrorText(where.host(), where.port(), failed);
                    if (automatic) {
                        ui.logEntries.add(LogEntry.error(text + "\nA mesa continua aberta; só não está na ponte."));
                    } else {
                        ui.showError(text);
                    }
                    return;
                }
                com.vttcaseiro.relay.RelayInvite invite = new com.vttcaseiro.relay.RelayInvite(code, where);
                relayInvite = invite.text(RelaySettings.builtIn().orElse(null));
                info.setText((open ? "Mesa na ponte!" : "Tentando entrar na ponte...") + "\n" + inviteText(invite));
                ui.initiative.showNode(copyInvite, true);
            });
        }, "ponte-abre");
        t.setDaemon(true);
        t.start();
    }

    private static String inviteText(com.vttcaseiro.relay.RelayInvite invite) {
        return "Convite pros jogadores: " + invite.text(RelaySettings.builtIn().orElse(null))
                + "\nPelo navegador: http://" + invite.address().host() + ":" + invite.address().port() + "/?mesa=" + invite.code();
    }

    /** Erro da ponte explicado (o "Connection refused" sozinho nao dizia o que fazer). */
    static String relayErrorText(String host, int port, Exception ex) {
        String where = host + ":" + port;
        if (ex instanceof com.vttcaseiro.relay.RelayHostLink.RefusedException && ex.getMessage().contains("chave")) {
            return "A ponte " + where + " não aceitou: " + ex.getMessage() + ".\n\nConfira a \"Chave da ponte\" em "
                    + "\"Senhas, criptografia e ponte\". Quem cuida da ponte passa essa chave pros mestres.";
        }
        boolean local = host.equalsIgnoreCase("localhost") || host.startsWith("127.") || host.equals("::1");
        if (ex instanceof java.net.ConnectException) {
            return "Não tem ponte rodando em " + where + " (a conexão foi recusada).\n\n"
                    + "A ponte é um programa separado (pasta Customizr-Ponte) que precisa estar ligado num servidor "
                    + "com porta aberta pra internet — um VPS, por exemplo. Veja o LEIA-ME.md dessa pasta."
                    + (local ? "\n\nVocê digitou este próprio computador: aí a ponte teria que estar rodando aqui "
                    + "(rodar-ponte.cmd), e mesmo assim os jogadores de fora não alcançam sem porta aberta." : "")
                    + "\n\nSem servidor? Dá pra jogar sem ponte: \"Hospedar aqui\" e passar seu IP e porta "
                    + "(precisa liberar a porta 55055 no roteador) ou usar Tailscale/ZeroTier.";
        }
        if (ex instanceof java.net.SocketTimeoutException || ex instanceof java.net.NoRouteToHostException) {
            return "A ponte em " + where + " não respondeu. Confira o endereço e se a porta " + port
                    + " está liberada no firewall do servidor.";
        }
        if (ex instanceof java.net.UnknownHostException) {
            return "Endereço da ponte não encontrado: " + host + ". Confira se digitou certo.";
        }
        return "Não foi possível abrir na ponte (" + where + "): " + ex.getMessage();
    }

    static int autoBackupMinutes() {
        return (int) Math.round(AppSettings.getDouble("autoBackupMinutes", 10));
    }

    /**
     * "Levar esta mesa pra nuvem (24h)": cria a mesa no servidor 24h (a ponte com mesas dentro), copia esta mesa pra
     * pasta da mesa online (a biblioteca do mestre vai junto: cenas, monstros, fichas) e abre ela numa janela nova, ja
     * entrando como mestre. Esta pasta continua aqui como uma copia sem nuvem.
     */
    /**
     * O mestre abriu a mesa dele: ela vai pro servidor online do programa (a mesma mesa de antes, pelo codigo guardado em
     * nuvem.properties, ou uma nova) e ele entra nela como mestre, desta pasta. Os jogadores entram so com o codigo,
     * pelo programa ou pelo navegador. Sem chave (servidor aberto); se tiver a chave dos mestres, vai com ela.
     */
    void openOwnInCloud(com.vttcaseiro.relay.RelayInvite.Address server, Label info, Button copyInvite) {
        java.util.Optional<com.vttcaseiro.relay.RelayInvite.Address> where = java.util.Optional.ofNullable(server);
        if (where.isEmpty() || ui.mesaRepository == null) return;
        java.nio.file.Path root = ui.mesaRepository.getRoot().toAbsolutePath();
        java.nio.file.Path file = root.resolve("nuvem.properties");
        java.util.Properties p = new java.util.Properties();
        try {
            if (java.nio.file.Files.exists(file)) {
                try (var r = java.nio.file.Files.newBufferedReader(file)) { p.load(r); }
            }
            if (p.getProperty("dono") == null || p.getProperty("senhaMestre") == null) {
                p.setProperty("dono", com.vttcaseiro.relay.RelayHostLink.newSecret());
                p.setProperty("senhaMestre", com.vttcaseiro.relay.RelayHostLink.newSecret());
                saveCloudFile(file, p);
            }
        } catch (IOException | IllegalArgumentException ex) {
            ui.logEntries.add(LogEntry.system("Não deu pra ler ou gravar nuvem.properties: " + ex.getMessage()));
            return;
        }
        String oldCode = p.getProperty("codigo");
        String owner = p.getProperty("dono");
        String masterPassword = p.getProperty("senhaMestre");
        String key = RelaySettings.key();
        String mesaName = root.getFileName().toString();
        String player = ui.networkService.getPlayerName() == null || ui.networkService.getPlayerName().isBlank()
                ? "Mestre" : ui.networkService.getPlayerName();
        String sceneHere = ui.currentMapName;
        ui.flushSceneAutosave();
        ui.saveCampaignFile();
        info.setText("Pondo a mesa no servidor online (" + where.get() + ")...");
        ui.initiative.showNode(info, true);
        Thread t = new Thread(() -> {
            try {
                com.vttcaseiro.relay.NuvemServer.Opened o = com.vttcaseiro.relay.NuvemServer.openMesa(where.get().host(),
                        where.get().port(), key, oldCode, owner, mesaName, null, masterPassword,
                        com.vttcaseiro.model.Campaign.load(root));
                if (!o.code().equals(oldCode)) {
                    p.setProperty("codigo", o.code());
                    saveCloudFile(file, p);
                }
                com.vttcaseiro.relay.RelayInvite invite = new com.vttcaseiro.relay.RelayInvite(o.code(), where.get());
                javafx.application.Platform.runLater(() -> {
                    if (ui.mesaRepository == null || !ui.mesaRepository.getRoot().toAbsolutePath().equals(root)) return;
                    if (ui.networkService.isConnected() || ui.networkService.getHostPort() > 0) return; // ja fez outra coisa
                    ui.cloudOwn = true;
                    ui.afterConnect = () -> {
                        relayInvite = invite.text(RelaySettings.builtIn().orElse(null));
                        info.setText("Mesa online no servidor!\n" + inviteText(invite));
                        ui.initiative.showNode(info, true);
                        ui.initiative.showNode(copyInvite, true);
                        ui.logEntries.add(LogEntry.system("Mesa online no servidor. Convite pros jogadores: " + relayInvite));
                        if (o.created()) { // acabou de nascer, vazia: vai pra la o que estava aberto aqui
                            javafx.animation.PauseTransition later = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(1.5));
                            later.setOnFinished(e -> ui.fillNewCloudMesa(sceneHere));
                            later.play();
                        }
                    };
                    ui.networkService.connectThroughRelay(o.code());
                    ui.networkService.setJoinAsSpectator(false);
                    onConnect(player, where.get().host(), String.valueOf(where.get().port()), "", true, masterPassword, false);
                });
            } catch (IOException | RuntimeException ex) {
                javafx.application.Platform.runLater(() -> {
                    info.setText("Não deu pra pôr a mesa no servidor online (" + ex.getMessage() + "). Ela continua aqui, "
                            + "só neste PC.");
                    ui.initiative.showNode(info, true);
                });
            }
        }, "mesa-no-servidor");
        t.setDaemon(true);
        t.start();
    }

    private static void saveCloudFile(java.nio.file.Path file, java.util.Properties p) throws IOException {
        java.io.StringWriter text = new java.io.StringWriter();
        p.store(text, "Customizr - esta mesa no servidor online (nao passe pra ninguem: e o que faz voce ser o mestre dela)");
        com.vttcaseiro.library.AtomicFiles.writeString(file, text.toString());
    }

    void onSendToCloud() {
        java.util.Optional<com.vttcaseiro.relay.RelayInvite.Address> where = RelaySettings.forHosting();
        String key = RelaySettings.key();
        if (where.isEmpty() || key.isBlank()) {
            ui.showError("Falta o endereço e a chave do servidor 24h. Painel Rede > \"Senhas, criptografia e ponte\": "
                    + "o endereço vai em \"endereço da ponte\" e a chave em \"Chave da ponte\" (quem cuida do servidor passa).");
            return;
        }
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
        d.initOwner(ui.stage);
        d.setTitle("Levar a mesa pra nuvem");
        String mesaName = ui.mesaRepository.getRoot().getFileName().toString();
        d.setHeaderText("\"" + mesaName + "\" vai morar no servidor 24h (" + where.get() + ").\n"
                + "Os jogadores entram quando quiserem, mesmo com este PC desligado.");
        javafx.scene.control.PasswordField table = new javafx.scene.control.PasswordField();
        table.setPromptText("senha da mesa (opcional, pros jogadores)");
        javafx.scene.control.PasswordField master = new javafx.scene.control.PasswordField();
        master.setPromptText("senha de mestre (obrigatória)");
        javafx.scene.control.Label info = new javafx.scene.control.Label("A senha de mestre é só sua: com ela você entra como "
                + "mestre de qualquer computador. Ela fica guardada no servidor, não neste PC.");
        info.setWrapText(true);
        info.getStyleClass().add("label-muted");
        javafx.scene.layout.VBox box = new javafx.scene.layout.VBox(8, table, master, info);
        box.setPrefWidth(420);
        d.getDialogPane().setContent(box);
        javafx.scene.control.ButtonType go = new javafx.scene.control.ButtonType("Levar pra nuvem",
                javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        d.getDialogPane().getButtonTypes().addAll(go, javafx.scene.control.ButtonType.CANCEL);
        javafx.scene.Node goButton = d.getDialogPane().lookupButton(go);
        goButton.disableProperty().bind(master.textProperty().isEmpty());
        if (d.showAndWait().filter(b -> b == go).isEmpty()) return;
        String tablePassword = ui.blankToNull(table.getText());
        String masterPassword = master.getText();
        ui.flushSceneAutosave();
        ui.saveCampaignFile();
        String player = ui.networkService.getPlayerName() == null || ui.networkService.getPlayerName().isBlank()
                ? "Mestre" : ui.networkService.getPlayerName();
        java.nio.file.Path from = ui.mesaRepository.getRoot().toAbsolutePath();
        java.nio.file.Path base = from.getParent();
        ui.logEntries.add(LogEntry.system("Levando a mesa pra nuvem (" + where.get() + ")..."));
        Thread t = new Thread(() -> {
            try {
                String code = com.vttcaseiro.relay.NuvemServer.requestMesa(where.get().host(), where.get().port(), key,
                        mesaName, tablePassword, masterPassword, com.vttcaseiro.model.Campaign.load(from));
                java.nio.file.Path copy = base.resolve(MesaSelectorView.ONLINE_DIR)
                        .resolve(com.vttcaseiro.library.MesaBackup.safeName("Nuvem - " + mesaName + " - " + code));
                copyMesa(from, copy);
                MesaSelectorView.JoinRequest asGm = new MesaSelectorView.JoinRequest(player, where.get().host(),
                        String.valueOf(where.get().port()), code, tablePassword, false, true, masterPassword, false);
                com.vttcaseiro.view.SavedJoins.save(copy, asGm);
                com.vttcaseiro.view.SavedJoins.rename(copy, mesaName + " (nuvem 24h)");
                String invite = new com.vttcaseiro.relay.RelayInvite(code, where.get()).text(null);
                javafx.application.Platform.runLater(() -> {
                    ui.logEntries.add(LogEntry.system("Mesa na nuvem: código " + code + ". Convite pros jogadores: " + invite));
                    javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
                    cc.putString(invite);
                    javafx.scene.input.Clipboard.getSystemClipboard().setContent(cc);
                    javafx.scene.control.Alert a = new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.INFORMATION,
                            "Código da mesa: " + code + "\nConvite pros jogadores (já copiado): " + invite
                                    + (tablePassword == null ? "" : "\n(mais a senha da mesa)")
                                    + "\n\nAgora abre uma janela com a mesa da nuvem, já como mestre: mostre uma cena pros "
                                    + "jogadores e pronto. Da próxima vez, é só clicar em \"" + mesaName + " (nuvem 24h)\" na "
                                    + "tela inicial (pede a senha de mestre).\n\nEsta janela continua com a cópia daqui, "
                                    + "sem nuvem.");
                    a.initOwner(ui.stage);
                    a.setHeaderText("A mesa já está online 24h");
                    a.showAndWait();
                    try {
                        NewWindow.open(copy, asGm);
                    } catch (java.io.IOException | RuntimeException ex) {
                        ui.showError("A mesa está na nuvem, mas não deu pra abrir a janela: " + ex.getMessage()
                                + ". Abra pela tela inicial, em \"Mesas online\".");
                    }
                });
            } catch (java.io.IOException | RuntimeException ex) {
                ErrorLog.problem("levar a mesa pra nuvem", ex);
                javafx.application.Platform.runLater(() -> ui.showError("Não deu pra levar a mesa pra nuvem: " + ex.getMessage()));
            }
        }, "levar-pra-nuvem");
        t.setDaemon(true);
        t.start();
    }

    /** Copia a pasta da mesa (menos a trava, o codigo da ponte, a entrada salva e os backups). */
    static void copyMesa(java.nio.file.Path from, java.nio.file.Path to) throws java.io.IOException {
        java.util.Set<String> skipRoot = java.util.Set.of(".aberta.trava", "ponte.properties", "nuvem.properties", "entrada.json",
                com.vttcaseiro.library.AutoBackup.DIR);
        java.nio.file.Files.createDirectories(to);
        try (java.util.stream.Stream<java.nio.file.Path> walk = java.nio.file.Files.walk(from)) {
            for (java.nio.file.Path p : (Iterable<java.nio.file.Path>) walk::iterator) {
                java.nio.file.Path rel = from.relativize(p);
                if (rel.getNameCount() == 0) continue;
                if (skipRoot.contains(rel.getName(0).toString())) continue;
                java.nio.file.Path out = to.resolve(rel.toString());
                if (java.nio.file.Files.isDirectory(p)) java.nio.file.Files.createDirectories(out);
                else java.nio.file.Files.copy(p, out, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    void restartAutoBackupTimer() {
        if (ui.autoBackupTimer != null) ui.autoBackupTimer.stop();
        int minutes = autoBackupMinutes();
        if (minutes <= 0) {
            ui.autoBackupTimer = null;
            if (ui.backupStatus != null) ui.backupStatus.setText("Backup automático desligado. " + lastBackupText());
            return;
        }
        ui.autoBackupTimer = new javafx.animation.Timeline(new javafx.animation.KeyFrame(
                javafx.util.Duration.minutes(minutes), e -> runBackup("auto", false)));
        ui.autoBackupTimer.setCycleCount(javafx.animation.Animation.INDEFINITE);
        ui.autoBackupTimer.play();
    }

    String lastBackupText() {
        List<com.vttcaseiro.library.AutoBackup.Entry> all = com.vttcaseiro.library.AutoBackup.list(ui.mesaRepository.getRoot());
        if (all.isEmpty()) return "Nenhum backup ainda.";
        return "Último backup: " + describeBackup(all.get(0)) + " (" + all.size() + " guardados).";
    }

    private static String describeBackup(com.vttcaseiro.library.AutoBackup.Entry e) {
        String kind = switch (e.kind()) {
            case "abertura" -> "ao abrir a mesa";
            case "manual" -> "feito na mão";
            case "antes" -> "antes de restaurar";
            default -> "automático";
        };
        return e.when().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM HH:mm")) + ", " + kind
                + ", " + Math.max(1, e.sizeBytes() / 1024) + " KB";
    }

    /** Grava o que esta pendente e faz o zip numa thread separada (o jogo nao trava). */
    void runBackup(String kind, boolean force) {
        ui.flushSceneAutosave();
        Path root = ui.mesaRepository.getRoot();
        ui.backupExecutor.submit(() -> {
            try {
                Optional<com.vttcaseiro.library.AutoBackup.Entry> made = com.vttcaseiro.library.AutoBackup.create(root, kind, force);
                String mirrorDir = AppSettings.getString("backupMirrorDir", "");
                if (made.isPresent() && !mirrorDir.isBlank()) {
                    try {
                        com.vttcaseiro.library.AutoBackup.mirror(made.get(), root, Path.of(mirrorDir), ui.mesaService.getName());
                    } catch (IOException | RuntimeException ex) {
                        Platform.runLater(() -> ui.logEntries.add(LogEntry.error("Backup feito, mas a cópia pra " + mirrorDir
                                + " falhou: " + ex.getMessage())));
                    }
                }
                Platform.runLater(() -> {
                    if (ui.backupStatus != null) ui.backupStatus.setText(lastBackupText());
                    if (force) ui.logEntries.add(LogEntry.system(made.map(m -> "Backup feito: " + describeBackup(m))
                            .orElse("Nada pra copiar ainda.")));
                });
            } catch (IOException | RuntimeException ex) {
                Platform.runLater(() -> ui.logEntries.add(LogEntry.error("Backup automático falhou: " + ex.getMessage())));
            }
        });
    }

    /** Lista os backups; o escolhido vira uma mesa nova (a atual fica como esta). */
    void onRestoreBackup() {
        Path root = ui.mesaRepository.getRoot();
        List<com.vttcaseiro.library.AutoBackup.Entry> all = com.vttcaseiro.library.AutoBackup.list(root);
        if (all.isEmpty()) {
            ui.showError("Esta mesa ainda não tem backups. Use \"Fazer backup agora\" ou espere o automático.");
            return;
        }
        ListView<com.vttcaseiro.library.AutoBackup.Entry> list = new ListView<>(FXCollections.observableArrayList(all));
        list.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(com.vttcaseiro.library.AutoBackup.Entry e, boolean empty) {
                super.updateItem(e, empty);
                setText(empty || e == null ? null : describeBackup(e));
            }
        });
        list.getSelectionModel().selectFirst();
        list.setPrefSize(380, 300);
        String stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("dd-MM HH'h'mm"));
        TextField name = new TextField(ui.mesaService.getName() + " (restaurada " + stamp + ")");
        Label hint = new Label("A cópia vira uma mesa nova com esse nome (a atual não muda). Imagens e sons vêm da mesa atual.");
        hint.setWrapText(true);
        hint.getStyleClass().add("label-muted");
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.initOwner(ui.stage);
        dialog.setTitle("Restaurar backup");
        dialog.setHeaderText("Escolha de quando");
        dialog.getDialogPane().setContent(new VBox(8, list, new Label("Nome da mesa restaurada"), name, hint));
        javafx.scene.control.ButtonType restore = new javafx.scene.control.ButtonType("Restaurar",
                javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        javafx.scene.control.ButtonType folder = new javafx.scene.control.ButtonType("Abrir pasta",
                javafx.scene.control.ButtonBar.ButtonData.LEFT);
        dialog.getDialogPane().getButtonTypes().addAll(restore, folder, javafx.scene.control.ButtonType.CANCEL);
        Optional<javafx.scene.control.ButtonType> answer = dialog.showAndWait();
        if (answer.isEmpty()) return;
        if (answer.get() == folder) {
            try {
                java.awt.Desktop.getDesktop().open(com.vttcaseiro.library.AutoBackup.dir(root).toFile());
            } catch (IOException | RuntimeException ex) {
                ui.showError("Não deu pra abrir a pasta: " + com.vttcaseiro.library.AutoBackup.dir(root));
            }
            return;
        }
        if (answer.get() != restore || list.getSelectionModel().getSelectedItem() == null) return;
        try {
            Path made = com.vttcaseiro.library.AutoBackup.restoreAsNewMesa(list.getSelectionModel().getSelectedItem().file(),
                    root, root.getParent(), name.getText());
            Alert done = new Alert(Alert.AlertType.INFORMATION, "Pronto: a mesa \"" + made.getFileName()
                    + "\" foi criada com a cópia.\n\nPra usar, feche e abra o Customizr e escolha ela na lista de mesas.");
            done.setHeaderText("Backup restaurado");
            done.initOwner(ui.stage);
            done.showAndWait();
        } catch (IOException ex) {
            ui.showError("Não deu pra restaurar: " + ex.getMessage());
        }
    }

    /** Exporta a mesa inteira num .zip (salva a cena aberta antes). */
    void onExportMesa() {
        ui.flushSceneAutosave();
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle("Salvar backup da mesa");
        chooser.setInitialFileName(com.vttcaseiro.library.MesaBackup.safeName(ui.mesaService.getName()) + "-"
                + java.time.LocalDate.now() + ".zip");
        chooser.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("Backup (.zip)", "*.zip"));
        java.io.File f = chooser.showSaveDialog(ui.stage);
        if (f == null) return;
        try {
            int n = com.vttcaseiro.library.MesaBackup.export(ui.mesaRepository.getRoot(), f.toPath());
            ui.logEntries.add(LogEntry.system("Backup salvo: " + f.getName() + " (" + n + " arquivos)."));
        } catch (IOException ex) {
            ui.showError("Não foi possível exportar: " + ex.getMessage());
        }
    }

    /** Pergunta se confia no codigo da mesa (primeira vez) ou avisa que MUDOU. */
    private boolean confirmTableCode(String hostPort, String fingerprint, String previous) {
        Alert ask = new Alert(previous == null ? Alert.AlertType.CONFIRMATION : Alert.AlertType.WARNING,
                "", javafx.scene.control.ButtonType.YES, javafx.scene.control.ButtonType.NO);
        ask.initOwner(ui.stage);
        ask.setTitle("Código da mesa");
        ask.setHeaderText(previous == null ? "Primeira vez nesta mesa (" + hostPort + ")"
                : "ATENÇÃO: o código desta mesa MUDOU desde a última vez");
        ask.setContentText((previous == null
                ? "Confira com o mestre: o código dele tem que ser\n\n    "
                : "Se o mestre não gerou um certificado novo, pode ser alguém no meio do caminho.\n\nCódigo novo:\n\n    ")
                + com.vttcaseiro.net.TlsSupport.shortCode(fingerprint) + "\n\nConfiar e conectar?");
        return ask.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.YES).isPresent();
    }

    void onHost(String name, String portText, String tablePassword, String masterPassword) {
        onHost(name, portText, tablePassword, masterPassword, false);
    }

    void onHost(String name, String portText, String tablePassword, String masterPassword, boolean tls) {
        int port;
        try {
            port = Integer.parseInt(portText.trim());
        } catch (NumberFormatException ex) {
            ui.showError("Porta inválida: " + portText);
            return;
        }
        String resolvedName = name.isBlank() ? "Mestre" : name.trim();
        Main.AppGameListener listener = ui.new AppGameListener(false);
        try {
            ui.imageAssetService.migrateInlineImages(ui.sceneService.getScene());
            ui.networkService.host(port, ui.sceneService.getScene(), resolvedName,
                    ui.mesaRepository.getImageAssetStore(), ui.blankToNull(tablePassword),
                    ui.blankToNull(masterPassword), tls, listener);
            ui.tableListener = listener;
            ui.logEntries.add(LogEntry.system("Servidor aberto." + (tls ? " Criptografado (TLS), código da mesa: "
                    + com.vttcaseiro.net.TlsSupport.shortCode(ui.networkService.getHostFingerprint()) : "")));
        } catch (IllegalStateException | IOException ex) {
            ui.showError("Não foi possível abrir o servidor: " + ex.getMessage());
        }
    }

    void onConnect(String name, String host, String portText, String tablePassword,
            boolean asGm, String masterPassword) {
        onConnect(name, host, portText, tablePassword, asGm, masterPassword, false);
    }

    void onConnect(String name, String host, String portText, String tablePassword,
            boolean asGm, String masterPassword, boolean tls) {
        Runnable after = ui.afterConnect; // o que fazer se ESTA tentativa conectar (guardar a mesa na lista)
        ui.afterConnect = null;
        int port;
        try {
            port = Integer.parseInt(portText.trim());
        } catch (NumberFormatException ex) {
            ui.showError("Porta inválida: " + portText);
            return;
        }
        String resolvedName = name.isBlank() ? "Jogador" : name.trim();
        if (connecting) {
            ui.showError("Já estou tentando conectar; espere um pouco.");
            return;
        }
        connecting = true;
        int attempt = ++connectAttempt;
        Main.AppGameListener listener = ui.new AppGameListener(true);
        ui.tableListener = listener;
        ui.refreshConnectionButton();
        ui.logEntries.add(LogEntry.system("Conectando em " + host.trim() + ":" + port + "..."));
        // Fora da thread da tela: endereco errado, firewall ou espera da ponte nao congelam mais o programa.
        Thread t = new Thread(() -> {
            Exception error = null;
            try {
                ui.networkService.connect(host.trim(), port, resolvedName,
                        ui.mesaRepository.getImageAssetStore(), asGm, ui.blankToNull(tablePassword),
                        asGm ? ui.blankToNull(masterPassword) : null, tls, this::confirmTableCodeFromAnyThread,
                        listener);
            } catch (IOException | RuntimeException ex) {
                error = ex;
                if (attempt == connectAttempt) ErrorLog.problem("Não conectou em " + host.trim() + ":" + port, ex);
            }
            String failure = error == null ? null : error instanceof IOException || error instanceof IllegalStateException
                    ? error.getMessage() : "erro inesperado: " + error;
            boolean failed = error != null;
            Platform.runLater(() -> {
                if (attempt != connectAttempt) return; // cancelada
                connecting = false;
                ui.refreshConnectionButton();
                if (failed) {
                    if (!ui.networkService.isConnected() && ui.tableListener == listener) ui.backHome();
                    ui.showError("Não foi possível conectar: " + failure);
                    return;
                }
                ui.logEntries.add(LogEntry.system("Conectado ao servidor."));
                if (after != null) after.run();
                if (ui.networkService.getConnectedRelayCode() != null) { // da proxima vez, so o codigo basta
                    com.vttcaseiro.relay.RelayInvite.Address.parse(host.trim() + ":" + port)
                            .ifPresent(RelaySettings::rememberJoined);
                }
                if (ui.networkService.isSpectator()) {
                    ui.logEntries.add(LogEntry.system("Você entrou como espectador: vê o que os jogadores veem e conversa "
                            + "no chat, mas não mexe em tokens, fichas nem no mapa."));
                }
            });
        }, "conectar-mesa");
        t.setDaemon(true);
        t.start();
    }

    volatile boolean connecting;
    volatile int connectAttempt;

    /** A pergunta do codigo da mesa (TLS) e uma janela: roda na thread da tela e a conexao espera a resposta. */
    private boolean confirmTableCodeFromAnyThread(String hostPort, String fingerprint, String previous) {
        if (Platform.isFxApplicationThread()) return confirmTableCode(hostPort, fingerprint, previous);
        java.util.concurrent.FutureTask<Boolean> ask = new java.util.concurrent.FutureTask<>(
                () -> confirmTableCode(hostPort, fingerprint, previous));
        Platform.runLater(ask);
        try {
            return ask.get();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        } catch (java.util.concurrent.ExecutionException ex) {
            return false;
        }
    }

}
