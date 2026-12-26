package com.vttcaseiro.app;

import com.vttcaseiro.character.CharacterSheet;
import com.vttcaseiro.mob.MobSheet;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.repository.MesaRepository;
import com.vttcaseiro.view.CharacterSheetView;
import javafx.collections.FXCollections;
import javafx.scene.control.Alert;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.stage.FileChooser;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Arquivos de fichas e monstros: cofre de personagens, renomear, duplicar, apagar, historico e imagens do 5etools.
 * Separado do Main pra ele ficar menor; o resto da tela e acessado por {@code ui}.
 */
final class SheetFiles {
    private final Main ui;

    SheetFiles(Main ui) {
        this.ui = ui;
        super();
    }

    // ---------------- cofre de personagens (fichas do jogador, fora das mesas)

    private final com.vttcaseiro.library.CharacterVault vault = com.vttcaseiro.library.CharacterVault.mine();

    /** Guarda a ficha no cofre deste computador (com retrato e imagens do modelo). */
    void saveToVault(CharacterSheet sheet) {
        try {
            boolean had = vault.contains(sheet.getId());
            vault.save(sheet, ui.imageAssetService::readBytes);
            ui.logEntries.add(LogEntry.system(sheet.getName() + (had ? " atualizada" : " guardada") + " no seu cofre. "
                    + "Em outra mesa: Fichas > Mais > Trazer do meu cofre."));
        } catch (IOException | RuntimeException ex) {
            ui.showError("Não deu pra guardar no cofre: " + ex.getMessage());
        }
    }

    /** A ficha que ja esta no cofre acompanha cada salvamento (o personagem evolui junto em todas as mesas). */
    void updateVaultCopy(CharacterSheet sheet) {
        try {
            if (vault.contains(sheet.getId())) vault.save(sheet, ui.imageAssetService::readBytes);
        } catch (IOException | RuntimeException ignored) {
            // cofre e um extra: falhar aqui nao atrapalha salvar na mesa
        }
    }

    /** Lista do cofre: trazer uma ficha pra esta mesa (online, como ficha sua) ou apagar do cofre. */
    void onBringFromVault() {
        List<com.vttcaseiro.library.CharacterVault.Entry> entries = vault.list();
        if (entries.isEmpty()) {
            Alert a = new Alert(Alert.AlertType.INFORMATION, "Seu cofre está vazio.\n\nAbra uma ficha e use Fichas > Mais > "
                    + "\"Guardar ficha aberta no meu cofre\" (ou botão direito na ficha > Guardar no meu cofre).");
            a.initOwner(ui.stage);
            a.setHeaderText(null);
            a.showAndWait();
            return;
        }
        ListView<com.vttcaseiro.library.CharacterVault.Entry> list = new ListView<>(
                javafx.collections.FXCollections.observableArrayList(entries));
        list.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(com.vttcaseiro.library.CharacterVault.Entry e, boolean empty) {
                super.updateItem(e, empty);
                setText(empty || e == null ? null : e.name() + "  ·  " + e.summary());
            }
        });
        list.setPrefSize(380, 260);
        list.getSelectionModel().selectFirst();
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
        d.initOwner(ui.stage);
        d.setTitle("Meu cofre de personagens");
        d.setHeaderText("Suas fichas guardadas neste computador. Trazer copia a ficha pra esta mesa.");
        javafx.scene.control.ButtonType bring = new javafx.scene.control.ButtonType("Trazer pra esta mesa",
                javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        javafx.scene.control.ButtonType remove = new javafx.scene.control.ButtonType("Apagar do cofre",
                javafx.scene.control.ButtonBar.ButtonData.LEFT);
        d.getDialogPane().getButtonTypes().addAll(bring, remove, javafx.scene.control.ButtonType.CANCEL);
        d.getDialogPane().setContent(list);
        Optional<javafx.scene.control.ButtonType> r = d.showAndWait();
        com.vttcaseiro.library.CharacterVault.Entry chosen = list.getSelectionModel().getSelectedItem();
        if (r.isEmpty() || chosen == null) return;
        if (r.get() == remove) {
            Alert c = new Alert(Alert.AlertType.CONFIRMATION, "Apagar \"" + chosen.name() + "\" do seu cofre? As mesas "
                    + "onde ela já está continuam com a ficha.");
            c.initOwner(ui.stage);
            c.setHeaderText(null);
            if (c.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return;
            try {
                vault.delete(chosen);
            } catch (IOException ex) {
                ui.showError("Não deu pra apagar: " + ex.getMessage());
            }
            return;
        }
        if (r.get() == bring) bringFromVault(chosen);
    }

    void bringFromVault(com.vttcaseiro.library.CharacterVault.Entry chosen) {
        try {
            java.util.Map<String, byte[]> images = new java.util.LinkedHashMap<>();
            CharacterSheet sheet = vault.load(chosen, images);
            for (var img : images.entrySet()) ui.imageAssetService.storeBytes(img.getValue(), img.getKey());
            if (ui.characterService.findById(sheet.getId()).isPresent()) {
                Alert c = new Alert(Alert.AlertType.CONFIRMATION, sheet.getName() + " já está nesta mesa. Trocar pela "
                        + "versão do cofre?");
                c.initOwner(ui.stage);
                c.setHeaderText(null);
                if (c.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return;
            }
            if (ui.networkService.isConnected() && !ui.networkService.isGm()) {
                sheet.setOwnerPlayerId(ui.networkService.getPlayerId()); // na mesa dos outros, a ficha e sua
                if (sheet.getPlayerName() == null || sheet.getPlayerName().isBlank()) sheet.setPlayerName(ui.networkService.getPlayerName());
            }
            ui.characterService.save(sheet);
            if (ui.networkService.isConnected()) ui.networkService.sendCharacterSync(sheet);
            ui.refreshCharacterList();
            CharacterSheetView open = ui.openSheetViews.get(sheet.getId());
            if (open != null) open.reload(sheet);
            else ui.openSheetView(sheet);
            ui.logEntries.add(LogEntry.system(sheet.getName() + " chegou do seu cofre."));
        } catch (IOException | RuntimeException ex) {
            ui.showError("Não deu pra trazer do cofre: " + ex.getMessage());
        }
    }

    void onExportCharacter() {
        if (ui.lastOpenedCharacter == null) {
            ui.showError("Abra uma ficha primeiro (clique duplo na lista).");
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Exportar ficha");
        chooser.setInitialFileName(com.vttcaseiro.library.MesaBackup.safeName(ui.lastOpenedCharacter.getName()) + ".json");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON", "*.json"));
        File file = chooser.showSaveDialog(ui.stage);
        if (file == null) return;
        try {
            java.nio.file.Files.writeString(file.toPath(),
                    com.vttcaseiro.library.LibraryStorage.characterToJson(ui.lastOpenedCharacter));
            ui.logEntries.add(LogEntry.system("Ficha exportada: " + file.getName()));
        } catch (IOException ex) {
            ui.showError("Não foi possível exportar: " + ex.getMessage());
        }
    }

    void onOpenCharacterFromMesa(String name) {
        try {
            // Se ja estiver carregada (ex.: ligada a um token), usa a MESMA
            // instancia -- duas copias da mesma ficha em memoria divergiriam.
            CharacterSheet loaded = ui.characterService.open(name);
            CharacterSheet sheet = ui.openSheetViews.containsKey(loaded.getId())
                    ? ui.openSheetViews.get(loaded.getId()).getSheet() : loaded;
            ui.openSheetView(sheet);
            ui.logEntries.add(LogEntry.system("Ficha aberta: " + sheet.getName()));
        } catch (IOException ex) {
            ui.showError("Não foi possível abrir: " + ex.getMessage());
        } catch (RuntimeException ex) {
            ui.showError("Esse arquivo não é uma ficha válida: " + ex.getMessage());
        }
    }

    void onSaveLastCharacter() {
        if (ui.lastOpenedCharacter == null) {
            ui.showError("Nenhuma ficha aberta nesta sessão ainda.");
            return;
        }
        try {
            ui.characterService.save(ui.lastOpenedCharacter);
            ui.refreshCharacterList();
            ui.logEntries.add(LogEntry.system("Ficha salva: " + ui.lastOpenedCharacter.getName()));
            // Se estiver numa mesa em rede, a ficha salva localmente tambem
            // precisa chegar pros outros conectados -- senao "salvar" so
            // valeria na propria maquina, e ninguem mais veria a mudanca.
            ui.networkService.sendCharacterSync(ui.lastOpenedCharacter);
        } catch (IOException ex) {
            ui.showError("Não foi possível salvar: " + ex.getMessage());
        }
    }

    // ---------------- apagar / renomear / duplicar (fichas, monstros, cenas)

    Optional<String> askNewName(String title, String current) {
        TextInputDialog d = new TextInputDialog(current);
        d.initOwner(ui.stage);
        d.setTitle(title);
        d.setHeaderText(null);
        d.setContentText("Nome:");
        return d.showAndWait().map(String::strip).filter(x -> !x.isEmpty());
    }

    /** "Nome 2", "Nome 3"... o primeiro que nao esta na lista (parenteses e acentos viram "_" no arquivo). */
    private static String freeName(String name, List<String> taken) {
        int n = 2;
        while (taken.contains(com.vttcaseiro.repository.MesaRepository.fileNameOf(name + " " + n))) n++;
        return name + " " + n;
    }

    boolean confirmDelete(String text) {
        Alert a = new Alert(Alert.AlertType.CONFIRMATION, text, javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        a.initOwner(ui.stage);
        a.setTitle("Apagar");
        a.setHeaderText(null);
        return a.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isPresent();
    }

    javafx.scene.control.ContextMenu characterMenu(String name) {
        javafx.scene.control.ContextMenu m = new javafx.scene.control.ContextMenu();
        javafx.scene.control.MenuItem open = new javafx.scene.control.MenuItem("Abrir");
        open.setOnAction(e -> onOpenCharacterFromMesa(name));
        javafx.scene.control.MenuItem ren = new javafx.scene.control.MenuItem("Renomear... (F2)");
        ren.setOnAction(e -> onRenameCharacter(name));
        javafx.scene.control.MenuItem dup = new javafx.scene.control.MenuItem("Duplicar...");
        dup.setOnAction(e -> onDuplicateCharacter(name));
        javafx.scene.control.MenuItem del = new javafx.scene.control.MenuItem("Apagar... (Delete)");
        del.setOnAction(e -> onDeleteCharacter(name));
        javafx.scene.control.MenuItem vaultItem = new javafx.scene.control.MenuItem("Guardar no meu cofre");
        vaultItem.setOnAction(e -> {
            try {
                CharacterSheet loaded = ui.characterService.open(name);
                saveToVault(ui.openSheetViews.containsKey(loaded.getId()) ? ui.openSheetViews.get(loaded.getId()).getSheet() : loaded);
            } catch (IOException | RuntimeException ex) {
                ui.showError("Não deu pra abrir a ficha: " + ex.getMessage());
            }
        });
        javafx.scene.control.MenuItem history = new javafx.scene.control.MenuItem("Versões anteriores...");
        history.setOnAction(e -> onSheetHistory(name));
        m.getItems().addAll(open, ren, dup, ui.characterFolders.moveMenu(name), vaultItem, history);
        if (ui.networkService.isGm() || !ui.networkService.isConnected()) {
            boolean hidden = false;
            try {
                CharacterSheetView v = openViewFor(name);
                hidden = (v != null ? v.getSheet() : ui.characterService.open(name)).isHiddenFromPlayers();
            } catch (IOException | RuntimeException ignored) {
                // ficha ilegivel: o item so aparece como "esconder"
            }
            boolean now = hidden;
            javafx.scene.control.MenuItem vis = new javafx.scene.control.MenuItem(
                    now ? "Mostrar aos jogadores" : "Esconder dos jogadores (só o mestre vê)");
            vis.setOnAction(e -> onSetCharacterHidden(name, !now));
            m.getItems().add(vis);
        }
        if (ui.networkService.isGm()) {
            javafx.scene.control.MenuItem link = new javafx.scene.control.MenuItem("Vincular a um jogador...");
            link.setOnAction(e -> onLinkSheetToPlayer(name));
            m.getItems().add(link);
        }
        m.getItems().addAll(new javafx.scene.control.SeparatorMenuItem(), del);
        return m;
    }

    /** Jogadores que o mestre pode escolher como dono: os conectados agora e os que esta mesa ja conheceu. */
    java.util.Map<String, String> knownPlayers() {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<>(); // rotulo -> playerId
        ui.networkService.getPlayerIdsByName().forEach((n, id) -> out.put(n + " (na mesa agora)", id));
        for (var p : ui.networkService.rememberedPlayers()) {
            if (p.id == null || out.containsValue(p.id)) continue;
            out.put((p.name == null || p.name.isBlank() ? p.id : p.name), p.id);
        }
        return out;
    }

    /** Mestre: a ficha passa a ser de um jogador (ele edita e controla os tokens dela), ou volta a ser so do mestre. */
    void onLinkSheetToPlayer(String name) {
        if (!ui.masterOnly("vincula fichas a jogadores")) return;
        java.util.Map<String, String> players = knownPlayers();
        String nobody = "Ninguém (só o mestre)";
        List<String> options = new ArrayList<>(players.keySet());
        options.add(nobody);
        try {
            CharacterSheetView v = openViewFor(name);
            CharacterSheet sheet = v != null ? v.getSheet() : ui.characterService.open(name);
            String current = players.entrySet().stream().filter(en -> en.getValue().equals(sheet.getOwnerPlayerId()))
                    .map(java.util.Map.Entry::getKey).findFirst().orElse(nobody);
            javafx.scene.control.ChoiceDialog<String> d = new javafx.scene.control.ChoiceDialog<>(current, options);
            d.initOwner(ui.stage);
            d.setTitle("Vincular ficha");
            d.setHeaderText(players.isEmpty()
                    ? "Nenhum jogador conhecido ainda: o jogador precisa entrar na mesa uma vez pra aparecer aqui."
                    : "De quem é \"" + sheet.getName() + "\"? O dono edita a ficha e mexe nos tokens dela.");
            d.setContentText("Jogador:");
            var chosen = d.showAndWait();
            if (chosen.isEmpty()) return;
            String id = chosen.get().equals(nobody) ? ui.networkService.getPlayerId() : players.get(chosen.get());
            sheet.setOwnerPlayerId(id);
            sheet.setPlayerName(chosen.get().equals(nobody) ? "" : chosen.get().replace(" (na mesa agora)", ""));
            ui.characterService.save(sheet);
            ui.networkService.sendCharacterSync(sheet);
            if (v != null) v.reload(sheet);
            ui.refreshCharacterList();
            ui.partyUi.refreshPartyMemberList();
            ui.logEntries.add(LogEntry.system(chosen.get().equals(nobody) ? "\"" + sheet.getName() + "\" agora é só do mestre."
                    : "\"" + sheet.getName() + "\" agora é de " + sheet.getPlayerName() + "."));
        } catch (IOException | RuntimeException ex) {
            ui.showError("Não deu pra vincular a ficha: " + ex.getMessage());
        }
    }

    private void onSetCharacterHidden(String name, boolean hidden) {
        try {
            CharacterSheetView v = openViewFor(name);
            CharacterSheet sheet = v != null ? v.getSheet() : ui.characterService.open(name);
            sheet.setHiddenFromPlayers(hidden);
            ui.characterService.save(sheet);
            ui.networkService.sendCharacterSync(sheet);
        } catch (IOException | RuntimeException ex) {
            ui.showError("Não deu pra mudar: " + ex.getMessage());
        }
    }

    /** A ficha aberta numa janela com esse nome de arquivo (ou null). */
    CharacterSheetView openViewFor(String fileName) {
        for (CharacterSheetView v : ui.openSheetViews.values()) {
            if (fileName.equals(com.vttcaseiro.repository.MesaRepository.fileNameOf(v.getSheet().getName()))) return v;
        }
        return null;
    }

    void onRenameCharacter(String name) {
        CharacterSheetView view = openViewFor(name);
        String current = view != null ? view.getSheet().getName() : ui.sheetLabel(name);
        askNewName("Renomear ficha", current).ifPresent(n -> {
            try {
                CharacterSheet sheet = ui.characterService.rename(name, n, view != null ? view.getSheet() : null);
                ui.characterFolders.renamed(name, com.vttcaseiro.repository.MesaRepository.fileNameOf(sheet.getName()));
                if (view != null) view.reload(sheet);
                ui.refreshCharacterList();
                ui.networkService.sendCharacterSync(sheet);
                ui.logEntries.add(LogEntry.system("Ficha renomeada: " + current + " → " + sheet.getName()));
            } catch (IllegalArgumentException | IOException ex) {
                ui.showError("Não deu pra renomear: " + ex.getMessage());
            }
        });
    }

    private void onDuplicateCharacter(String name) {
        askNewName("Duplicar ficha", freeName(ui.sheetLabel(name), ui.characterService.list())).ifPresent(n -> {
            try {
                CharacterSheet copy = ui.characterService.duplicate(name, n);
                if (ui.networkService.isConnected() && !ui.networkService.isGm()) {
                    copy.setOwnerPlayerId(ui.networkService.getPlayerId()); // na mesa dos outros, a copia e sua
                    copy.setPlayerName(ui.networkService.getPlayerName());
                    ui.characterService.save(copy);
                }
                ui.shareNewSheet(copy);
                ui.refreshCharacterList();
                ui.logEntries.add(LogEntry.system("Ficha duplicada: " + copy.getName()));
            } catch (IllegalArgumentException | IOException ex) {
                ui.showError("Não deu pra duplicar: " + ex.getMessage());
            }
        });
    }

    /** Versoes antigas da ficha: mostra o que mudaria e volta pra escolhida. */
    void onSheetHistory(String name) {
        CharacterSheet current;
        try {
            CharacterSheetView view = openViewFor(name);
            if (view != null) view.reload(null); // grava o que ainda nao foi salvo
            current = view != null ? view.getSheet() : ui.characterService.open(name);
        } catch (IOException | RuntimeException ex) {
            ui.showError("Não deu pra abrir a ficha: " + ex.getMessage());
            return;
        }
        if (!ui.table.canEditSheet(current)) {
            ui.showError("Só o dono da ficha e o mestre podem voltar pra uma versão anterior.");
            return;
        }
        com.vttcaseiro.view.SheetHistoryDialog.choose(ui.stage, current, ui.characterService).ifPresent(version -> {
            try {
                // outra pessoa pode ter mudado a ficha enquanto a janela estava aberta: vale a de agora
                CharacterSheet now = ui.characterService.findById(current.getId())
                        .orElseThrow(() -> new IOException("A ficha não está mais nesta mesa."));
                if (!ui.table.canEditSheet(now)) throw new IOException("Essa ficha não é mais sua.");
                CharacterSheet restored = ui.characterService.restore(now, version);
                showRestoredSheet(restored);
                ui.logEntries.add(LogEntry.system("Ficha de " + restored.getName() + " voltou pra versão de "
                        + com.vttcaseiro.view.SheetHistoryDialog.when(version) + ". A de antes também ficou guardada."));
            } catch (IOException | RuntimeException ex) {
                ui.showError("Não deu pra voltar pra essa versão: " + ex.getMessage());
            }
        });
    }

    /** A ficha trocou por uma do historico: atualiza janelas, lista, mesa online e tokens. */
    private void showRestoredSheet(CharacterSheet sheet) {
        CharacterSheetView view = ui.openSheetViews.get(sheet.getId());
        if (view != null) view.reload(sheet);
        var template = ui.templatesUi.templateViews.get(sheet.getId());
        if (template != null && sheet.usesTemplate()) template.reload(sheet.getTemplate(), sheet.getTemplateValues());
        if (ui.lastOpenedCharacter != null && sheet.getId().equals(ui.lastOpenedCharacter.getId())) ui.lastOpenedCharacter = sheet;
        ui.refreshCharacterList();
        ui.shareNewSheet(sheet);
        updateVaultCopy(sheet);
        ui.table.pushSheetToTokens(sheet);
    }

    void onRecoverDeletedSheet() {
        List<com.vttcaseiro.library.SheetHistory.Deleted> deleted = ui.characterService.deleted().stream()
                .filter(d -> ui.table.canEditSheet(d.sheet())).toList();
        com.vttcaseiro.view.SheetHistoryDialog.chooseDeleted(ui.stage, deleted).ifPresent(d -> {
            try {
                CharacterSheet sheet = ui.characterService.recover(d);
                ui.deletingSheets.done(sheet.getId());
                showRestoredSheet(sheet);
                ui.logEntries.add(LogEntry.system("Ficha recuperada: " + sheet.getName()));
            } catch (IOException | RuntimeException ex) {
                ui.showError("Não deu pra recuperar a ficha: " + ex.getMessage());
            }
        });
    }

    void onDeleteCharacter(String name) {
        String id = ui.characterService.idOf(name);
        boolean online = ui.networkService.isConnected();
        if (online) {
            CharacterSheet sheet = ui.characterService.findById(id).orElse(null);
            if (sheet != null && !ui.table.canEditSheet(sheet)) {
                ui.showError("Só o dono da ficha ou o mestre pode apagar.");
                return;
            }
        }
        if (!confirmDelete("Apagar a ficha \"" + ui.sheetLabel(name) + "\" desta mesa?\n\n" + (online ? "Ela some pra todos na mesa, na hora. " : "") + "Dá pra trazer de volta em "
                + "Fichas > Mais > \"Recuperar ficha apagada...\". Tokens dela continuam no mapa.")) return;
        try {
            ui.closeSheetWindows(id);
            ui.characterService.delete(name);
            ui.sheetDeletedHere(id);
            ui.characterFolders.deleted(name);
            if (ui.lastOpenedCharacter != null
                    && name.equals(com.vttcaseiro.repository.MesaRepository.fileNameOf(ui.lastOpenedCharacter.getName()))) {
                ui.lastOpenedCharacter = null;
            }
            ui.refreshCharacterList();
            ui.logEntries.add(LogEntry.system("Ficha apagada: " + name));
        } catch (IOException ex) {
            ui.showError("Não deu pra apagar: " + ex.getMessage());
        }
    }

    /** Endereco das imagens do 5etools (preferencia desta maquina, se o site mudar de lugar). */
    private static String fiveToolsImageBase() {
        return AppSettings.getString("5etools.imagens", com.vttcaseiro.importer.MonsterImages.DEFAULT_BASE);
    }

    /**
     * Baixa a imagem de um monstro do 5etools por link (so neste computador) e poe como retrato dele; os tokens dele
     * nesta cena trocam junto. Monstro sem o livro guardado (importado antes): pergunta o codigo do livro.
     */
    private void onMonsterImage(String fileName) {
        MobSheet mob;
        try {
            mob = ui.mobService.open(fileName);
        } catch (IOException | RuntimeException ex) {
            ui.showError("Não deu pra abrir o monstro: " + ex.getMessage());
            return;
        }
        TextField source = new TextField(mob.getSourceCode() == null ? "XMM" : mob.getSourceCode());
        source.setPrefColumnCount(8);
        TextField lookupName = new TextField(mob.getName());
        ComboBox<String> kind = new ComboBox<>(FXCollections.observableArrayList("Token (redondo, pro mapa)", "Ilustração inteira"));
        kind.getSelectionModel().select(0);
        Label hint = new Label("A imagem é baixada do 5etools só neste computador e vira o retrato do monstro. "
                + "Livro: o código do 5etools (XMM = Monster Manual 2024, MM = 2014...). O nome tem que ser o de lá, em inglês.");
        hint.setWrapText(true);
        hint.getStyleClass().add("label-muted");
        javafx.scene.layout.GridPane g = new javafx.scene.layout.GridPane();
        g.setHgap(8);
        g.setVgap(8);
        g.addRow(0, new Label("Nome no 5etools"), lookupName);
        g.addRow(1, new Label("Livro"), source);
        g.addRow(2, new Label("Tipo"), kind);
        g.add(hint, 0, 3, 2, 1);
        g.setPrefWidth(440);
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
        d.initOwner(ui.stage);
        d.setTitle("Imagem do 5etools: " + mob.getName());
        d.getDialogPane().setContent(g);
        javafx.scene.control.ButtonType get = new javafx.scene.control.ButtonType("Baixar", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        d.getDialogPane().getButtonTypes().addAll(get, javafx.scene.control.ButtonType.CANCEL);
        if (d.showAndWait().filter(b -> b == get).isEmpty()) return;
        String src = source.getText().strip(), nm = lookupName.getText().strip();
        if (src.isEmpty() || nm.isEmpty()) return;
        com.vttcaseiro.importer.MonsterImages.Kind k = kind.getSelectionModel().getSelectedIndex() == 1
                ? com.vttcaseiro.importer.MonsterImages.Kind.ART : com.vttcaseiro.importer.MonsterImages.Kind.TOKEN;
        String url = com.vttcaseiro.importer.MonsterImages.url(fiveToolsImageBase(), k, src, nm);
        ui.azgaarUi.inBackground("Baixando a imagem de " + nm, () -> com.vttcaseiro.importer.MonsterImages.downloadPng(url), png -> {
            applyMonsterImage(mob, png, src);
            ui.logEntries.add(LogEntry.system("Imagem do 5etools posta em " + mob.getName() + "."));
        });
    }

    /** Guarda o PNG como retrato do monstro (e o livro, pra proxima) e troca a imagem dos tokens dele na cena. */
    private void applyMonsterImage(MobSheet mob, byte[] png, String source) throws IOException {
        String asset = ui.mesaRepository.getImageAssetStore().store(png, "monstro.png");
        mob.setPortraitImageAssetId(asset);
        mob.setSourceCode(source);
        ui.mobService.save(mob);
        ui.refreshMobList();
        for (TokenModel t : ui.sceneService.getScene().getTokens()) {
            if (mob.getId() != null && mob.getId().equals(t.getMobSheetId())) {
                t.setImageAssetId(asset);
                ui.table.publishTokenUpdate(t);
            }
        }
    }

    /** Todos os monstros sem retrato que sabem de que livro vieram: baixa o token de cada um, um por vez. */
    private void onAllMonsterImages() {
        List<String> files = new ArrayList<>();
        int noSource = 0;
        for (String f : ui.mobService.list()) {
            try {
                MobSheet m = ui.mobService.open(f);
                if (m.getPortraitImageAssetId() != null) continue;
                if (m.getSourceCode() == null) noSource++;
                else files.add(f);
            } catch (IOException | RuntimeException ignored) {
                // ilegivel: pula
            }
        }
        if (files.isEmpty()) {
            ui.showError(noSource > 0 ? "Os monstros sem imagem não sabem de que livro vieram (foram importados antes). "
                    + "Use \"Imagem do 5etools (por link)...\" num por um, ou importe o bestiário de novo."
                    : "Todos os monstros já têm imagem.");
            return;
        }
        Alert ask = new Alert(Alert.AlertType.CONFIRMATION, "Baixar o token do 5etools pra " + files.size()
                + " monstro(s) sem imagem? As imagens ficam só neste computador. Pode levar alguns minutos.",
                javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        ask.initOwner(ui.stage);
        ask.setHeaderText(null);
        if (ask.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return;
        String base = fiveToolsImageBase();
        ui.azgaarUi.inBackground("Baixando " + files.size() + " imagens do 5etools", () -> {
            java.util.Map<String, byte[]> got = new java.util.LinkedHashMap<>();
            int failed = 0;
            for (String f : files) {
                try {
                    MobSheet m = ui.mobService.open(f);
                    got.put(f, com.vttcaseiro.importer.MonsterImages.downloadPng(com.vttcaseiro.importer.MonsterImages.url(
                            base, com.vttcaseiro.importer.MonsterImages.Kind.TOKEN, m.getSourceCode(), m.getName())));
                    Thread.sleep(150); // educado com o site
                } catch (IOException | RuntimeException ex) {
                    failed++;
                }
            }
            return new Object[]{got, failed};
        }, res -> {
            @SuppressWarnings("unchecked")
            java.util.Map<String, byte[]> got = (java.util.Map<String, byte[]>) res[0];
            for (var en : got.entrySet()) {
                MobSheet m = ui.mobService.open(en.getKey());
                applyMonsterImage(m, en.getValue(), m.getSourceCode());
            }
            ui.logEntries.add(LogEntry.system("Imagens do 5etools: " + got.size() + " baixada(s)"
                    + ((int) res[1] > 0 ? ", " + res[1] + " sem imagem lá" : "") + "."));
        });
    }

    javafx.scene.control.ContextMenu mobMenu(String name) {
        javafx.scene.control.ContextMenu m = new javafx.scene.control.ContextMenu();
        javafx.scene.control.MenuItem open = new javafx.scene.control.MenuItem("Abrir ficha");
        open.setOnAction(e -> ui.onOpenMobFromMesa(name));
        javafx.scene.control.MenuItem edit = new javafx.scene.control.MenuItem("Editar...");
        edit.setOnAction(e -> onEditMob(name));
        javafx.scene.control.MenuItem dup = new javafx.scene.control.MenuItem("Duplicar (clonar)...");
        dup.setOnAction(e -> onDuplicateMob(name));
        javafx.scene.control.MenuItem ren = new javafx.scene.control.MenuItem("Renomear... (F2)");
        ren.setOnAction(e -> onRenameMob(name));
        javafx.scene.control.MenuItem place = new javafx.scene.control.MenuItem("Colocar no mapa");
        place.setOnAction(e -> ui.onPlaceSelectedMob());
        javafx.scene.control.MenuItem del = new javafx.scene.control.MenuItem("Apagar... (Delete)");
        del.setOnAction(e -> onDeleteMob(name));
        javafx.scene.control.MenuItem img = new javafx.scene.control.MenuItem("Imagem do 5etools (por link)...");
        img.setOnAction(e -> onMonsterImage(name));
        javafx.scene.control.MenuItem allImg = new javafx.scene.control.MenuItem("Imagens do 5etools pra todos sem imagem...");
        allImg.setOnAction(e -> onAllMonsterImages());
        m.getItems().addAll(open, edit, dup, ren, ui.mobFolders.moveMenu(name), place, new javafx.scene.control.SeparatorMenuItem(), img, allImg,
                new javafx.scene.control.SeparatorMenuItem());
        boolean hidden = false;
        try {
            hidden = ui.mobService.open(name).isHiddenFromPlayers();
        } catch (IOException | RuntimeException ignored) {
            // arquivo ilegivel
        }
        boolean now = hidden;
        javafx.scene.control.MenuItem vis = new javafx.scene.control.MenuItem(
                now ? "Mostrar a ficha aos jogadores" : "Esconder a ficha dos jogadores (só o mestre vê)");
        vis.setOnAction(e -> {
            try {
                MobSheet mob = ui.mobService.open(name);
                mob.setHiddenFromPlayers(!now);
                ui.mobService.save(mob);
                ui.networkService.sendMobSync(mob);
            } catch (IOException | RuntimeException ex) {
                ui.showError("Não deu pra mudar: " + ex.getMessage());
            }
        });
        m.getItems().addAll(vis, new javafx.scene.control.SeparatorMenuItem(), del);
        return m;
    }

    void refreshMobCount() {
        if (ui.mobCountLabel != null) ui.mobCountLabel.setText(ui.mobService.list().size() + " monstro(s) nesta mesa.");
    }

    void onNewMob() {
        if (!ui.masterOnly("cria monstros")) return;
        Object model = ui.templatesUi.chooseModel(com.vttcaseiro.character.SheetTemplate.MOB, List.of(ui.templatesUi.MOB_EDITOR), "Novo monstro / PdM");
        if (model == null) return;
        if (model instanceof com.vttcaseiro.character.SheetTemplate t) {
            ui.templatesUi.createTemplateMob(t);
            return;
        }
        MobSheet mob = new MobSheet("Novo monstro");
        mob.setHiddenFromPlayers(ui.templatesUi.chosenHidden());
        if (!com.vttcaseiro.view.MobEditor.edit(ui.stage, mob, "Novo monstro / NPC")) return;
        if (ui.mobService.nameTaken(mob.getName())) {
            mob.setName(ui.mobService.freeCopyName(mob.getName()));
        }
        try {
            ui.mobService.save(mob);
            if (!mob.isHiddenFromPlayers()) ui.networkService.sendMobSync(mob);
            ui.refreshMobList();
            refreshMobCount();
            ui.mobListView.getSelectionModel().select(com.vttcaseiro.repository.MesaRepository.fileNameOf(mob.getName()));
            ui.logEntries.add(LogEntry.system("Monstro criado: " + mob.getName()));
            ui.openMobView(mob, null);
        } catch (IOException ex) {
            ui.showError("Não deu pra salvar: " + ex.getMessage());
        }
    }

    private void onEditMob(String name) {
        if (!ui.masterOnly("edita monstros")) return;
        try {
            MobSheet mob = ui.mobService.open(name);
            String before = mob.getName();
            if (!com.vttcaseiro.view.MobEditor.edit(ui.stage, mob, "Editar " + before)) return;
            String target = com.vttcaseiro.repository.MesaRepository.fileNameOf(mob.getName());
            if (!target.equalsIgnoreCase(name) && !mob.getName().equals(before) && ui.mobService.nameTaken(target)) {
                ui.mobService.open(name); // volta pra como estava gravado (a edicao nao foi aceita)
                ui.showError("Já existe um monstro chamado \"" + target + "\". Escolha outro nome.");
                return;
            }
            ui.mobService.save(mob);
            ui.refreshMobList();
            refreshMobCount();
            ui.logEntries.add(LogEntry.system("Monstro editado: " + mob.getName()));
        } catch (IOException | RuntimeException ex) {
            ui.showError("Não deu pra editar: " + ex.getMessage());
        }
    }

    private void onDuplicateMob(String name) {
        if (!ui.masterOnly("duplica monstros")) return;
        askNewName("Duplicar monstro", ui.mobService.freeCopyName(ui.mobLabel(name))).ifPresent(n -> {
            try {
                MobSheet copy = ui.mobService.duplicate(name, n);
                ui.refreshMobList();
                refreshMobCount();
                ui.mobListView.getSelectionModel().select(com.vttcaseiro.repository.MesaRepository.fileNameOf(copy.getName()));
                ui.logEntries.add(LogEntry.system("Monstro duplicado: " + copy.getName() + " (botão direito > Editar pra mudar)"));
            } catch (IllegalArgumentException | IOException ex) {
                ui.showError("Não deu pra duplicar: " + ex.getMessage());
            }
        });
    }

    void onRenameMob(String name) {
        if (!ui.masterOnly("renomeia monstros")) return;
        String current = ui.mobLabel(name);
        askNewName("Renomear monstro", current).ifPresent(n -> {
            try {
                MobSheet mob = ui.mobService.rename(name, n);
                ui.mobFolders.renamed(name, com.vttcaseiro.repository.MesaRepository.fileNameOf(mob.getName()));
                ui.refreshMobList();
                ui.logEntries.add(LogEntry.system("Monstro renomeado: " + current + " → " + mob.getName()));
            } catch (IllegalArgumentException | IOException ex) {
                ui.showError("Não deu pra renomear: " + ex.getMessage());
            }
        });
    }

    void onDeleteMob(String name) {
        if (!confirmDelete("Apagar o monstro \"" + ui.mobLabel(name) + "\" desta mesa?\n\nNão dá pra desfazer. Tokens dele que já "
                + "estão no mapa continuam.")) return;
        try {
            String mobId = null;
            try {
                mobId = ui.mobService.open(name).getId();
            } catch (IOException | RuntimeException ignored) {
                // arquivo estragado: apaga do mesmo jeito, so nao avisa a mesa
            }
            ui.mobService.delete(name);
            if (mobId != null && ui.networkService.isGm()) ui.networkService.sendMobRemoved(mobId);
            ui.mobFolders.deleted(name);
            ui.refreshMobList();
            refreshMobCount();
            ui.logEntries.add(LogEntry.system("Monstro apagado: " + name));
        } catch (IOException ex) {
            ui.showError("Não deu pra apagar: " + ex.getMessage());
        }
    }

    void onRenameScene(String name) {
        askNewName("Renomear cena", name).ifPresent(n -> {
            try {
                String oldSceneName = sceneNameOf(name);
                String target = ui.mesaService.renameMap(name, n);
                ui.sceneFolders.renameScene(name, target);
                if (ui.sceneNotes != null) ui.sceneNotes.rename(name, target); // as notas do mestre vao junto
                if (ui.sceneMusic != null) ui.sceneMusic.rename(name, target);
                String newSceneName = sceneNameOf(target);
                if (oldSceneName != null && newSceneName != null) { // as minhas marcas no mapa vao junto
                    ui.privateMarks().renameMap(ui.marksTable() + "|" + oldSceneName, ui.marksTable() + "|" + newSceneName);
                }
                if (name.equals(ui.currentMapName)) {
                    ui.currentMapName = target;
                    ui.sceneService.getScene().setName(n);
                    if (ui.currentSceneLabel != null) ui.currentSceneLabel.setText("Cena atual: " + target);
                }
                if (name.equals(ui.sceneToReturnTo)) ui.sceneToReturnTo = target;
                ui.saveSceneFolders();
                ui.logEntries.add(LogEntry.system("Cena renomeada: " + name + " → " + target));
            } catch (IllegalArgumentException | IOException ex) {
                ui.showError("Não deu pra renomear: " + ex.getMessage());
            }
        });
    }

    /** O nome guardado dentro da cena (pode ter acento; o da lista e o do arquivo). */
    private String sceneNameOf(String listName) {
        try {
            return ui.mesaService.loadMap(listName).getName();
        } catch (IOException | RuntimeException ex) {
            return null;
        }
    }

    void onDuplicateScene(String name) {
        askNewName("Duplicar cena", freeName(name, ui.mesaService.listMaps())).ifPresent(n -> {
            try {
                String target = ui.mesaService.duplicateMap(name, n);
                String folder = ui.sceneFolders.folderOf(name);
                if (!folder.isEmpty()) ui.sceneFolders.moveScene(target, folder);
                ui.saveSceneFolders();
                ui.logEntries.add(LogEntry.system("Cena duplicada: " + target));
            } catch (IllegalArgumentException | IOException ex) {
                ui.showError("Não deu pra duplicar: " + ex.getMessage());
            }
        });
    }

    void onDeleteScene(String name) {
        boolean current = name.equals(ui.currentMapName);
        if (!confirmDelete("Apagar a cena \"" + name + "\"?\n\nEla vai pra lixeira da mesa: dá pra restaurar por "
                + com.vttcaseiro.library.TableTrash.KEEP_DAYS + " dias (botão direito no espaço vazio da lista de cenas)."
                + (current ? "\nEla é a cena aberta agora: continua na tela até você trocar, "
                + "mas não fica mais salva." : ""))) return;
        try {
            if (ui.trash != null) {
                try {
                    ui.trash.putScene(name, ui.mesaService.loadMap(name));
                } catch (IOException | RuntimeException ex) {
                    if (!confirmDelete("Não deu pra guardar a cena na lixeira (" + ex.getMessage() + ").\n\n"
                            + "Apagar mesmo assim? (os backups automáticos da mesa ainda têm ela)")) return;
                }
            }
            ui.mesaService.deleteMap(name);
            ui.sceneFolders.moveScene(name, ""); // tira da pasta
            if (current) {
                ui.currentMapName = null;
                if (ui.currentSceneLabel != null) ui.currentSceneLabel.setText("Cena atual: (não salva)");
            }
            if (name.equals(ui.sceneToReturnTo)) {
                ui.sceneToReturnTo = null;
                ui.refreshReturnButton();
            }
            ui.saveSceneFolders();
            ui.logEntries.add(LogEntry.system("Cena apagada: " + name));
        } catch (IOException ex) {
            ui.showError("Não deu pra apagar: " + ex.getMessage());
        }
    }

}
