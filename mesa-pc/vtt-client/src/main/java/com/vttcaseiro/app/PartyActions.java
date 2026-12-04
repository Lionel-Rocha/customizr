package com.vttcaseiro.app;

import com.vttcaseiro.character.CharacterSheet;
import com.vttcaseiro.inventory.InventoryItem;
import com.vttcaseiro.mob.MobSheet;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.party.Party;
import javafx.collections.FXCollections;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Acoes do grupo: membros, inventario, moedas, XP, marco de nivel e descanso.
 * Separado do Main pra ele ficar menor; o resto da tela e acessado por {@code ui}.
 */
final class PartyActions {
    private final Main ui;

    PartyActions(Main ui) {
        this.ui = ui;
        super();
    }

    // ==================================================================
    // Acoes - party
    // ==================================================================

    void refreshPartyMemberList() {
        ui.partyMemberListView.getItems().setAll(ui.partyService.getParty().getCharacterIds());
    }

    void refreshPartyInventoryList() {
        ui.partyInventoryListView.getItems().setAll(ui.partyService.getParty().getSharedInventory().getItems());
        if (partyCoinsLabel != null) {
            partyCoinsLabel.setText("Moedas no baú: " + com.vttcaseiro.service.CoinSplit.describe(
                    ui.partyService.getParty().getSharedInventory().getMoney()));
        }
    }

    Label partyCoinsLabel;
    List<javafx.scene.Node> partyXpControls = List.of();

    /** Fichas dos membros do grupo (as abertas primeiro, que sao as vivas). */
    List<CharacterSheet> partySheetsForXp() {
        List<CharacterSheet> out = new ArrayList<>();
        for (String id : ui.partyService.getParty().getCharacterIds()) {
            Optional<CharacterSheet> s = ui.characterService.findOpen(id);
            if (s.isEmpty()) s = ui.characterService.findById(id);
            s.ifPresent(out::add);
        }
        if (out.isEmpty()) {
            // sem grupo montado: as fichas dos tokens de jogador no mapa
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (TokenModel t : ui.sceneService.getScene().getTokens()) {
                if (t.getOwnerId() == null || t.getOwnerId().isBlank()) continue;
                ui.table.linkedSheet(t).ifPresent(s -> {
                    if (seen.add(s.getId())) out.add(s);
                });
            }
        }
        return out;
    }

    /** Dividir o tesouro: moedas entre quem for marcado (a sobra no bau ou pra alguem) e cada item pra quem o mestre escolher. */
    void onSplitPartyCoins() {
        if (!ui.networkService.isGm()) {
            ui.showError("Só o mestre divide o tesouro do baú.");
            return;
        }
        List<CharacterSheet> members = new ArrayList<>();
        for (String id : ui.partyService.getParty().getCharacterIds()) {
            Optional<CharacterSheet> s = ui.characterService.findOpen(id);
            if (s.isEmpty()) s = ui.characterService.findById(id);
            s.ifPresent(members::add);
        }
        if (members.isEmpty()) {
            ui.showError("Ninguém no grupo ainda (Membros, acima).");
            return;
        }
        com.vttcaseiro.inventory.Inventory chest = ui.partyService.getParty().getSharedInventory();
        String keep = "(fica no baú)";
        List<String> names = new ArrayList<>();
        names.add(keep);
        for (CharacterSheet m : members) names.add(m.getName());
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
        d.initOwner(ui.stage);
        d.setTitle("Dividir o tesouro");
        d.setHeaderText("Moedas no baú: " + com.vttcaseiro.service.CoinSplit.describe(chest.getMoney()));
        VBox content = new VBox(8);
        content.getChildren().add(ui.sectionLabel("Quem entra na divisão das moedas"));
        List<CheckBox> who = new ArrayList<>();
        javafx.scene.layout.FlowPane whoRow = new javafx.scene.layout.FlowPane(10, 4);
        for (CharacterSheet m : members) {
            CheckBox c = new CheckBox(m.getName());
            c.setMnemonicParsing(false);
            c.setSelected(true);
            who.add(c);
            whoRow.getChildren().add(c);
        }
        ComboBox<String> rest = new ComboBox<>(FXCollections.observableArrayList(names));
        rest.setValue(keep);
        content.getChildren().addAll(whoRow, new HBox(6, new Label("A sobra que não divide vai pra:"), rest));
        List<com.vttcaseiro.inventory.InventoryItem> items = new ArrayList<>(chest.getItems());
        List<ComboBox<String>> itemTo = new ArrayList<>();
        if (!items.isEmpty()) {
            content.getChildren().add(ui.sectionLabel("Itens do baú (a pilha inteira vai pra quem você escolher)"));
            javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
            grid.setHgap(8);
            grid.setVgap(4);
            int row = 0;
            for (com.vttcaseiro.inventory.InventoryItem it : items) {
                ComboBox<String> to = new ComboBox<>(FXCollections.observableArrayList(names));
                to.setValue(keep);
                itemTo.add(to);
                Label l = new Label(it.getName() + " x" + it.getQuantity());
                l.setMnemonicParsing(false);
                grid.addRow(row++, l, to);
            }
            ScrollPane sp = new ScrollPane(grid);
            sp.setFitToWidth(true);
            sp.setPrefViewportHeight(Math.min(260, 30.0 * items.size()));
            content.getChildren().add(sp);
        }
        d.getDialogPane().setContent(content);
        d.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        if (d.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return;

        java.util.Set<CharacterSheet> touched = new java.util.LinkedHashSet<>();
        List<String> said = new ArrayList<>();
        List<CharacterSheet> sharing = new ArrayList<>();
        for (int i = 0; i < members.size(); i++) if (who.get(i).isSelected()) sharing.add(members.get(i));
        int restIndex = names.indexOf(rest.getValue()) - 1;
        CharacterSheet restTo = restIndex >= 0 ? members.get(restIndex) : null;
        if (!sharing.isEmpty()) {
            String r = com.vttcaseiro.service.CoinSplit.split(chest.getMoney(), sharing.stream().map(m -> m.getInventory().getMoney()).toList(),
                    restTo == null ? null : restTo.getInventory().getMoney(), restTo == null ? null : restTo.getName());
            if (!r.isEmpty()) {
                touched.addAll(sharing);
                if (restTo != null) touched.add(restTo);
                said.add("moedas entre " + sharing.size() + ": " + r);
            }
        }
        for (int i = 0; i < items.size(); i++) {
            int to = names.indexOf(itemTo.get(i).getValue()) - 1;
            if (to < 0) continue;
            com.vttcaseiro.inventory.InventoryItem it = items.get(i);
            CharacterSheet m = members.get(to);
            if (chest.transferItemTo(m.getInventory(), it.getName(), it.getQuantity())) {
                touched.add(m);
                said.add(it.getQuantity() + "x " + it.getName() + " pra " + m.getName());
            }
        }
        if (said.isEmpty()) {
            ui.showError("Nada foi dividido (sem moedas que deem pra cada um e nenhum item escolhido).");
            return;
        }
        for (CharacterSheet m : touched) ui.sheetEdited(m);
        refreshPartyInventoryList();
        String text = "Tesouro do baú dividido: " + String.join("; ", said) + ".";
        savePartyAndSync(text);
        ui.announce(text);
    }

    /** XP pro grupo: valor pra cada um ou dividido; avisa quem pode subir de nivel e anota na Campanha. */
    void onGiveXp() {
        List<CharacterSheet> sheets = partySheetsForXp();
        if (sheets.isEmpty()) {
            ui.showError("Ninguém pra receber XP: monte o grupo (Party > Membros) ou ponha os tokens dos jogadores no mapa.");
            return;
        }
        int monsterXp = 0;
        for (TokenModel t : ui.sceneService.getScene().getTokens()) {
            if (t.getMobSheetId() == null) continue;
            monsterXp += ui.mobService.findById(t.getMobSheetId()).map(MobSheet::getExperiencePoints).orElse(0);
        }
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
        d.initOwner(ui.stage);
        d.setTitle("Dar XP");
        d.setHeaderText(null);
        javafx.scene.control.Spinner<Integer> amount = new javafx.scene.control.Spinner<>(0, 1_000_000, Math.max(0, monsterXp), 50);
        amount.setEditable(true);
        amount.setPrefWidth(120);
        javafx.scene.control.ToggleGroup how = new javafx.scene.control.ToggleGroup();
        javafx.scene.control.RadioButton split = new javafx.scene.control.RadioButton("Dividir entre os escolhidos");
        javafx.scene.control.RadioButton each = new javafx.scene.control.RadioButton("Cada um recebe esse valor");
        split.setToggleGroup(how);
        each.setToggleGroup(how);
        split.setSelected(true);
        List<CheckBox> boxes = new ArrayList<>();
        javafx.scene.layout.FlowPane who = new javafx.scene.layout.FlowPane(10, 6);
        for (CharacterSheet s : sheets) {
            CheckBox cb = new CheckBox(s.getName() + " (" + s.getExperiencePoints() + " XP)");
            cb.setSelected(true);
            boxes.add(cb);
            who.getChildren().add(cb);
        }
        TextField reason = new TextField();
        reason.setPromptText("Motivo (ex.: Covil dos goblins)");
        CheckBox record = new CheckBox("Anotar também na Campanha > Jogadores (pelo nome do personagem)");
        record.setSelected(true);
        Label monsters = new Label(monsterXp > 0 ? "Começa com a XP dos monstros no mapa: " + monsterXp + "." : "");
        monsters.getStyleClass().add("label-muted");
        VBox content = new VBox(8, new HBox(8, new Label("XP"), amount), monsters, new HBox(12, split, each),
                new Label("Pra quem"), who, reason, record);
        content.setPrefWidth(480);
        d.getDialogPane().setContent(content);
        d.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        if (d.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return;
        List<CharacterSheet> chosen = new ArrayList<>();
        for (int i = 0; i < sheets.size(); i++) if (boxes.get(i).isSelected()) chosen.add(sheets.get(i));
        int value = amount.getValue() == null ? 0 : amount.getValue();
        giveXp(chosen, value, split.isSelected(), reason.getText(), record.isSelected());
    }

    /** Aplica a XP (fichas, chat e, se pedido, a Campanha). */
    void giveXp(List<CharacterSheet> chosen, int value, boolean split, String reason, boolean record) {
        List<com.vttcaseiro.service.XpService.Award> awards = com.vttcaseiro.service.XpService.award(chosen, value, split);
        if (awards.isEmpty()) return;
        for (CharacterSheet s : chosen) ui.sheetEdited(s);
        if (record && ui.campaign != null) {
            boolean any = false;
            for (com.vttcaseiro.service.XpService.Award a : awards) {
                for (com.vttcaseiro.model.Campaign.PlayerRecord p : ui.campaign.getPlayers()) {
                    if (p.character != null && p.character.strip().equalsIgnoreCase(a.name().strip())) {
                        p.xp.add(new com.vttcaseiro.model.Campaign.Entry(com.vttcaseiro.view.CampaignView.todayText(),
                                a.gained(), reason == null || reason.isBlank() ? "XP" : reason.strip()));
                        any = true;
                    }
                }
            }
            if (any) {
                ui.pushCampaign();
                if (ui.campaignView != null && ui.campaignView.isShowing()) ui.campaignView.reload(ui.campaign);
            }
        }
        ui.announce(com.vttcaseiro.service.XpService.summary(awards, reason));
    }

    /** Quem descansa: as fichas do mapa e do grupo, todas marcadas (vazio = cancelou). */
    Optional<List<CharacterSheet>> chooseRestSheets(boolean longRest) {
        java.util.LinkedHashMap<String, CharacterSheet> all = new java.util.LinkedHashMap<>();
        for (CharacterSheet s : ui.table.sheetsOnScene()) all.putIfAbsent(s.getId(), s);
        for (CharacterSheet s : ui.partySheets()) all.putIfAbsent(s.getId(), s);
        if (all.isEmpty()) {
            ui.showError("Ninguém pra descansar: ponha os tokens no mapa ou monte o grupo (Party > Membros).");
            return Optional.empty();
        }
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
        d.initOwner(ui.stage);
        d.setTitle(longRest ? "Descanso longo" : "Descanso curto");
        d.setHeaderText(longRest ? "Quem faz o descanso longo?" : "Quem faz o descanso curto?");
        List<CheckBox> boxes = new ArrayList<>();
        VBox list = new VBox(6);
        for (CharacterSheet s : all.values()) {
            String hp = s.getHpCurrent() == null || s.getHpMax() == null ? "" : "  (" + s.getHpCurrent() + "/" + s.getHpMax() + " PV, "
                    + s.hitDiceRemaining() + " dados de vida)";
            CheckBox cb = new CheckBox(s.getName() + hp);
            cb.setSelected(true);
            boxes.add(cb);
            list.getChildren().add(cb);
        }
        Label hint = new Label(longRest ? "PV, dados de vida, espaços de magia, recursos e -1 de exaustão. O chat mostra o que cada um recuperou."
                : "Gasta dados de vida enquanto faltar PV e recupera os recursos de descanso curto.");
        hint.getStyleClass().add("label-muted");
        hint.setWrapText(true);
        VBox content = new VBox(10, list, hint);
        content.setPrefWidth(420);
        d.getDialogPane().setContent(content);
        d.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        if (d.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return Optional.empty();
        List<CharacterSheet> chosen = new ArrayList<>();
        int i = 0;
        for (CharacterSheet s : all.values()) if (boxes.get(i++).isSelected()) chosen.add(s);
        return chosen.isEmpty() ? Optional.empty() : Optional.of(chosen);
    }

    /** Marco: o grupo sobe de nivel (sem XP). */
    void onMilestone() {
        List<CharacterSheet> sheets = partySheetsForXp();
        int next = sheets.stream().mapToInt(CharacterSheet::getLevel).max().orElse(0) + 1;
        javafx.scene.control.TextInputDialog d = new javafx.scene.control.TextInputDialog("");
        d.initOwner(ui.stage);
        d.setTitle("Subir por marco");
        d.setHeaderText(sheets.isEmpty() ? "O grupo sobe de nível." : "O grupo sobe pro nível " + Math.min(20, next) + ".");
        d.setContentText("Motivo (opcional):");
        d.showAndWait().ifPresent(r -> ui.announce("Marco! " + (sheets.isEmpty() ? "O grupo sobe de nível" : "O grupo sobe pro nível "
                + Math.min(20, next)) + (r.isBlank() ? "." : ": " + r.strip() + ".")
                + " Subam o nível nas fichas."));
    }

    void onRenameParty(String newName) {
        if (newName == null || newName.isBlank()) {
            ui.showError("O nome da party não pode ser vazio.");
            return;
        }
        ui.partyService.getParty().setName(newName.trim());
        savePartyAndSync("Party renomeada para: " + newName.trim());
    }

    /** Lista de todas as fichas da mesa (com o jogador de cada uma) pra marcar quem esta no grupo. */
    void onChoosePartyMembers() {
        if (!ui.masterOnly("escolhe quem está no grupo")) return;
        List<CharacterSheet> sheets = new ArrayList<>(ui.characterService.all());
        if (sheets.isEmpty()) {
            ui.showError("Esta mesa ainda não tem fichas. As dos jogadores aparecem aqui quando eles entram ou criam uma.");
            return;
        }
        sheets.sort(java.util.Comparator.comparing(s -> s.getName().toLowerCase()));
        List<String> members = ui.partyService.getParty().getCharacterIds();
        VBox list = new VBox(6);
        java.util.Map<CharacterSheet, CheckBox> boxes = new java.util.LinkedHashMap<>();
        for (CharacterSheet s : sheets) {
            CheckBox box = new CheckBox(s.getName() + (s.getPlayerName() == null || s.getPlayerName().isBlank() ? ""
                    : "  (" + s.getPlayerName() + ")"));
            box.setSelected(members.contains(s.getId()));
            boxes.put(s, box);
            list.getChildren().add(box);
        }
        ScrollPane scroll = new ScrollPane(list);
        scroll.setFitToWidth(true);
        scroll.setPrefSize(380, Math.min(360, 60 + 30 * sheets.size()));
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
        d.initOwner(ui.stage);
        d.setTitle("Grupo");
        d.setHeaderText("Quem está no grupo?");
        d.getDialogPane().setContent(scroll);
        d.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        if (d.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return;
        java.util.Set<String> chosen = new java.util.LinkedHashSet<>();
        boxes.forEach((s, box) -> { if (box.isSelected()) chosen.add(s.getId()); });
        setPartyMembers(chosen);
    }

    void setPartyMembers(java.util.Set<String> chosen) {
        // quem ja estava e nao apareceu na lista (a ficha nao esta neste computador) continua no grupo
        java.util.Set<String> here = new java.util.HashSet<>();
        for (CharacterSheet s : ui.characterService.all()) {
            here.add(s.getId());
            boolean in = ui.partyService.getParty().getCharacterIds().contains(s.getId());
            if (chosen.contains(s.getId()) && !in) {
                ui.partyService.addMember(s.getId());
                ui.networkService.sendCharacterSync(s); // os outros precisam da ficha pra ver o nome
            } else if (!chosen.contains(s.getId()) && in) {
                ui.partyService.removeMember(s.getId());
            }
        }
        refreshPartyMemberList();
        savePartyAndSync("Grupo atualizado: " + ui.partyService.getParty().getCharacterIds().size() + " no grupo.");
    }

    void onRemovePartyMember() {
        String selected = ui.partyMemberListView.getSelectionModel().getSelectedItem();
        if (selected == null) {
            ui.showError("Selecione um membro da lista primeiro.");
            return;
        }
        ui.partyService.removeMember(selected);
        refreshPartyMemberList();
        savePartyAndSync("Um membro saiu da party.");
    }

    void onAddPartyItem() {
        TextInputDialog nameDialog = new TextInputDialog();
        nameDialog.setTitle("Adicionar item ao inventário da party");
        nameDialog.setHeaderText(null);
        nameDialog.setContentText("Nome do item:");
        Optional<String> name = nameDialog.showAndWait();
        if (name.isEmpty() || name.get().isBlank()) {
            return;
        }
        TextInputDialog qtyDialog = new TextInputDialog("1");
        qtyDialog.setTitle("Quantidade");
        qtyDialog.setHeaderText(null);
        qtyDialog.setContentText("Quantidade de \"" + name.get() + "\":");
        Optional<String> qtyText = qtyDialog.showAndWait();
        if (qtyText.isEmpty()) {
            return;
        }
        int quantity;
        try {
            quantity = Integer.parseInt(qtyText.get().trim());
        } catch (NumberFormatException ex) {
            ui.showError("Quantidade inválida: " + qtyText.get());
            return;
        }
        try {
            ui.partyService.getParty().getSharedInventory().addItem(name.get().trim(), quantity, 0, 0);
            refreshPartyInventoryList();
            savePartyAndSync(quantity + "x " + name.get().trim() + " adicionado(s) ao loot da party.");
        } catch (IllegalArgumentException ex) {
            ui.showError(ex.getMessage());
        }
    }

    void onTransferPartyItemToLastOpenedCharacter() {
        InventoryItem selected = ui.partyInventoryListView.getSelectionModel().getSelectedItem();
        if (selected == null) {
            ui.showError("Selecione um item da lista primeiro.");
            return;
        }
        if (ui.lastOpenedCharacter == null) {
            ui.showError("Abra a ficha de quem vai receber o item primeiro.");
            return;
        }
        boolean moved = ui.partyService.getParty().getSharedInventory()
                .transferItemTo(ui.lastOpenedCharacter.getInventory(), selected.getName(), 1);
        if (!moved) {
            ui.showError("Não foi possível transferir (item sem quantidade suficiente?).");
            return;
        }
        refreshPartyInventoryList();
        try {
            ui.characterService.save(ui.lastOpenedCharacter);
            ui.networkService.sendCharacterSync(ui.lastOpenedCharacter);
        } catch (IOException ex) {
            ui.logEntries.add(LogEntry.error("Item transferido, mas não foi possível salvar a ficha: " + ex.getMessage()));
        }
        savePartyAndSync("1x " + selected.getName() + " transferido pra " + ui.lastOpenedCharacter.getName() + ".");
    }

    private void savePartyAndSync(String logMessage) {
        try {
            ui.savePartyFile();
        } catch (IOException ex) {
            ui.logEntries.add(LogEntry.error("Não foi possível salvar a party: " + ex.getMessage()));
        }
        ui.networkService.sendPartySync(ui.partyService.getParty());
        ui.logEntries.add(LogEntry.system(logMessage));
    }

}
