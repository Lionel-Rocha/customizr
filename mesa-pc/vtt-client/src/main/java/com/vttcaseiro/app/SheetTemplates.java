package com.vttcaseiro.app;

import com.vttcaseiro.character.CharacterSheet;
import com.vttcaseiro.mob.MobSheet;
import com.vttcaseiro.model.TokenModel;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Modelos de ficha em PDF editavel e exportar/importar modulos.
 * Separado do Main pra ele ficar menor; o resto da tela e acessado por {@code ui}.
 */
final class SheetTemplates {
    private final Main ui;

    SheetTemplates(Main ui) {
        this.ui = ui;
        super();
    }

    /** Engrenagem do topo: backup e copias automaticas da mesa (saiu da aba Rede). */
    // ---------------- modelos de ficha (PDF editavel)

    com.vttcaseiro.library.TemplateStore templateStore;
    static final String MOB_EDITOR = "D&D 5e (editor de monstro)";
    private static final String IMPORT_TEMPLATE = "Importar modelo de PDF editável...";
    final java.util.Map<String, com.vttcaseiro.view.TemplateSheetView> templateViews = new java.util.HashMap<>();

    /**
     * Escolher o modelo de uma ficha nova: as opcoes prontas ({@code builtIns}), os modelos de PDF da mesa daquele
     * tipo e "Importar modelo de PDF...". Devolve a opcao escolhida (um SheetTemplate se for de PDF) ou null.
     */
    private boolean chosenHidden;

    /** O que o mestre marcou na ultima escolha de modelo: a ficha nova ja nasce escondida dos jogadores. */
    boolean chosenHidden() {
        return chosenHidden;
    }

    Object chooseModel(String kind, List<Object> builtIns, String title) {
        List<Object> options = new ArrayList<>(builtIns);
        options.addAll(templateStore.list(kind));
        options.add(IMPORT_TEMPLATE);
        String lastKey = "ultimoModelo." + kind;
        String last = AppSettings.getString(lastKey, "");
        Object initial = options.stream().filter(o -> o.toString().equals(last)).findFirst().orElse(options.get(0));
        javafx.scene.control.ChoiceDialog<Object> d = new javafx.scene.control.ChoiceDialog<>(initial, options);
        d.initOwner(ui.stage);
        d.setTitle(title);
        d.setHeaderText("Qual modelo de ficha?\nModelo de PDF: a ficha fica igual ao PDF (a ficha oficial do sistema, "
                + "por exemplo), com os campos editáveis.");
        d.setContentText("Modelo:");
        // Quem manda na mesa escolhe se a ficha nova ja nasce escondida (PdM, monstro surpresa) ou visivel.
        String hiddenKey = "novaFichaEscondida." + kind;
        CheckBox hide = new CheckBox("Esconder dos jogadores (só o mestre vê)");
        hide.setSelected(AppSettings.getBool(hiddenKey, com.vttcaseiro.character.SheetTemplate.MOB.equals(kind)));
        hide.setTooltip(new javafx.scene.control.Tooltip("Dá pra mudar depois: botão direito na ficha, Mostrar/Esconder."));
        boolean gm = ui.networkService.isGm();
        if (gm) d.getDialogPane().setContent(new VBox(10, d.getDialogPane().getContent(), hide));
        Optional<Object> choice = d.showAndWait();
        if (choice.isEmpty()) return null;
        chosenHidden = gm ? hide.isSelected() : com.vttcaseiro.character.SheetTemplate.MOB.equals(kind);
        if (gm) AppSettings.setBool(hiddenKey, hide.isSelected());
        if (IMPORT_TEMPLATE.equals(choice.get())) {
            return importTemplate(kind).orElse(null);
        }
        AppSettings.setString(lastKey, choice.get().toString());
        return choice.get();
    }

    /** Escolhe um PDF editavel e transforma em modelo da mesa. */
    private Optional<com.vttcaseiro.character.SheetTemplate> importTemplate(String kind) {
        FileChooser fc = new FileChooser();
        fc.setTitle("PDF editável da ficha");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("PDF", "*.pdf", "*.PDF"));
        File file = fc.showOpenDialog(ui.stage);
        if (file == null) return Optional.empty();
        try {
            if (file.length() > 60L * 1024 * 1024) throw new IOException("PDF grande demais (mais de 60 MB).");
            byte[] pdf = java.nio.file.Files.readAllBytes(file.toPath());
            String suggested = file.getName().replaceFirst("(?i)\\.pdf$", "");
            Optional<String> name = ui.sheetFiles.askNewName("Nome do modelo", suggested);
            if (name.isEmpty()) return Optional.empty();
            var t = com.vttcaseiro.importer.PdfTemplateReader.read(pdf, name.get(), kind, ui.mesaRepository.getImageAssetStore());
            if (!editTemplateRoles(t)) return Optional.empty();
            templateStore.save(t, pdf);
            ui.logEntries.add(LogEntry.system("Modelo de ficha importado: " + t.getName() + " (" + t.getFields().size()
                    + " campos, " + t.getPages().size() + " página(s))."));
            return Optional.of(t);
        } catch (IOException | RuntimeException ex) {
            ui.showError("Não deu pra usar esse PDF como modelo: " + ex.getMessage());
            return Optional.empty();
        }
    }

    /** Quais campos do PDF sao o nome, os PV, a CA... (o programa adivinha; o mestre confere). */
    private boolean editTemplateRoles(com.vttcaseiro.character.SheetTemplate t) {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
        d.initOwner(ui.stage);
        d.setTitle("Campos do modelo " + t.getName());
        d.setHeaderText("Quais campos do PDF o programa usa no mapa (token, rastreador)? Já tentei adivinhar; confira.");
        d.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        List<String> names = new ArrayList<>();
        names.add("(nenhum)");
        java.util.LinkedHashSet<String> unique = new java.util.LinkedHashSet<>();
        for (var f : t.getFields()) if ("texto".equals(f.type)) unique.add(f.name);
        names.addAll(unique);
        String[][] roles = {{com.vttcaseiro.character.SheetTemplate.ROLE_NAME, "Nome"},
                {com.vttcaseiro.character.SheetTemplate.ROLE_HP, "PV atuais"},
                {com.vttcaseiro.character.SheetTemplate.ROLE_HP_MAX, "PV máximos"},
                {com.vttcaseiro.character.SheetTemplate.ROLE_AC, "CA / Defesa"},
                {com.vttcaseiro.character.SheetTemplate.ROLE_INIT, "Iniciativa"},
                {com.vttcaseiro.character.SheetTemplate.ROLE_SPEED, "Deslocamento"}};
        javafx.scene.layout.GridPane g = new javafx.scene.layout.GridPane();
        g.setHgap(8);
        g.setVgap(6);
        java.util.Map<String, ComboBox<String>> boxes = new java.util.LinkedHashMap<>();
        int r = 0;
        for (String[] role : roles) {
            ComboBox<String> c = new ComboBox<>(FXCollections.observableArrayList(names));
            String cur = t.getRoles().get(role[0]);
            c.setValue(cur == null ? "(nenhum)" : cur);
            c.setPrefWidth(320);
            boxes.put(role[0], c);
            g.addRow(r++, new Label(role[1]), c);
        }
        ComboBox<String> kind = new ComboBox<>(FXCollections.observableArrayList("Ficha de personagem", "Ficha de monstro / PdM"));
        kind.setValue(com.vttcaseiro.character.SheetTemplate.MOB.equals(t.getKind()) ? "Ficha de monstro / PdM" : "Ficha de personagem");
        g.addRow(r, new Label("Tipo"), kind);
        d.getDialogPane().setContent(g);
        if (d.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return false;
        t.getRoles().clear();
        boxes.forEach((role, c) -> {
            if (c.getValue() != null && !c.getValue().equals("(nenhum)")) t.getRoles().put(role, c.getValue());
        });
        t.setKind(kind.getValue().startsWith("Ficha de monstro") ? com.vttcaseiro.character.SheetTemplate.MOB
                : com.vttcaseiro.character.SheetTemplate.CHARACTER);
        return true;
    }

    void showTemplateManager() {
        Stage w = new Stage();
        w.initOwner(ui.stage);
        w.setTitle("Modelos de ficha (PDF editável)");
        ListView<com.vttcaseiro.character.SheetTemplate> list = new ListView<>();
        Runnable reload = () -> list.getItems().setAll(templateStore.list());
        reload.run();
        list.setPlaceholder(ui.emptyHint("Nenhum modelo. Importe o PDF editável da ficha do seu sistema."));
        list.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(com.vttcaseiro.character.SheetTemplate t, boolean empty) {
                super.updateItem(t, empty);
                setText(empty || t == null ? null : t.getName() + "  •  "
                        + (com.vttcaseiro.character.SheetTemplate.MOB.equals(t.getKind()) ? "monstro/PdM" : "personagem")
                        + "  •  " + t.getFields().size() + " campos" + (templateStore.pdf(t.getId()) == null ? "  •  sem o PDF" : ""));
            }
        });
        Button importChar = new Button("Importar PDF (personagem)...", com.vttcaseiro.view.Icons.icon("upload", 14));
        importChar.setOnAction(e -> { importTemplate(com.vttcaseiro.character.SheetTemplate.CHARACTER); reload.run(); });
        Button importMob = new Button("Importar PDF (monstro/PdM)...", com.vttcaseiro.view.Icons.icon("upload", 14));
        importMob.setOnAction(e -> { importTemplate(com.vttcaseiro.character.SheetTemplate.MOB); reload.run(); });
        Button roles = new Button("Campos do mapa...");
        roles.setOnAction(e -> {
            var t = list.getSelectionModel().getSelectedItem();
            if (t == null) return;
            if (editTemplateRoles(t)) {
                try {
                    templateStore.save(t, null);
                } catch (IOException ex) {
                    ui.showError("Não deu pra salvar: " + ex.getMessage());
                }
                reload.run();
            }
        });
        Button rename = new Button("Renomear...");
        rename.setOnAction(e -> {
            var t = list.getSelectionModel().getSelectedItem();
            if (t == null) return;
            ui.sheetFiles.askNewName("Renomear modelo", t.getName()).ifPresent(n -> {
                t.setName(n);
                try {
                    templateStore.save(t, null);
                } catch (IOException ex) {
                    ui.showError("Não deu pra salvar: " + ex.getMessage());
                }
                reload.run();
            });
        });
        Button del = new Button("Apagar", com.vttcaseiro.view.Icons.icon("trash", 14));
        del.setOnAction(e -> {
            var t = list.getSelectionModel().getSelectedItem();
            if (t == null) return;
            if (!ui.sheetFiles.confirmDelete("Apagar o modelo \"" + t.getName() + "\"?\n\nAs fichas já feitas com ele continuam funcionando "
                    + "(o modelo vai junto dentro de cada ficha); só não dá mais pra criar fichas novas nem exportar o PDF.")) return;
            try {
                templateStore.delete(t.getId());
            } catch (IOException ex) {
                ui.showError("Não deu pra apagar: " + ex.getMessage());
            }
            reload.run();
        });
        Label hint = new Label("Use o PDF \"preenchível\" da ficha (o que dá pra digitar dentro no leitor de PDF). Cada página "
                + "vira a imagem de fundo da ficha e cada campo vira um espaço de digitar no mesmo lugar. Os jogadores "
                + "veem a ficha igual, mesmo sem ter o PDF.");
        hint.setWrapText(true);
        hint.getStyleClass().add("label-muted");
        javafx.scene.layout.FlowPane buttons = new javafx.scene.layout.FlowPane(6, 6, importChar, importMob, roles, rename, del);
        VBox box = new VBox(8, list, buttons, hint);
        VBox.setVgrow(list, Priority.ALWAYS);
        box.setPadding(new Insets(12));
        Scene sc = new Scene(box, 620, 420);
        w.setScene(sc);
        w.show();
    }

    void createTemplateCharacter(String name, com.vttcaseiro.character.SheetTemplate t) {
        try {
            CharacterSheet sheet = ui.characterService.create(name);
            sheet.setTemplate(t);
            sheet.setTemplateValues(t.defaults());
            String nameField = t.getRoles().get(com.vttcaseiro.character.SheetTemplate.ROLE_NAME);
            if (nameField != null) sheet.getTemplateValues().put(nameField, name);
            sheet.setPlayerName(ui.networkService.getPlayerName());
            sheet.setOwnerPlayerId(ui.networkService.getPlayerId());
            sheet.setHiddenFromPlayers(chosenHidden);
            com.vttcaseiro.service.TemplateSync.toCharacter(sheet);
            ui.characterService.save(sheet);
            ui.refreshCharacterList();
            ui.shareNewSheet(sheet);
            ui.openSheetView(sheet);
            ui.logEntries.add(LogEntry.system("Ficha criada com o modelo " + t.getName() + ": " + sheet.getName()));
        } catch (IllegalArgumentException | IOException ex) {
            ui.showError("Não foi possível criar a ficha: " + ex.getMessage());
        }
    }

    void createTemplateMob(com.vttcaseiro.character.SheetTemplate t) {
        Optional<String> name = ui.sheetFiles.askNewName("Novo monstro / PdM (" + t.getName() + ")", "Novo monstro");
        if (name.isEmpty()) return;
        MobSheet mob = new MobSheet(name.get());
        mob.setTemplate(t);
        mob.setTemplateValues(t.defaults());
        String nameField = t.getRoles().get(com.vttcaseiro.character.SheetTemplate.ROLE_NAME);
        if (nameField != null) mob.getTemplateValues().put(nameField, name.get());
        com.vttcaseiro.service.TemplateSync.toMob(mob);
        mob.setHiddenFromPlayers(chosenHidden);
        if (ui.mobService.nameTaken(mob.getName())) {
            mob.setName(ui.mobService.freeCopyName(mob.getName()));
        }
        try {
            ui.mobService.save(mob);
            if (!mob.isHiddenFromPlayers()) ui.networkService.sendMobSync(mob);
            ui.refreshMobList();
            ui.sheetFiles.refreshMobCount();
            ui.openMobView(mob, null);
            ui.logEntries.add(LogEntry.system("Monstro criado com o modelo " + t.getName() + ": " + mob.getName()));
        } catch (IOException ex) {
            ui.showError("Não deu pra salvar: " + ex.getMessage());
        }
    }

    /** "Exportar PDF preenchido" (so se esta maquina tem o PDF do modelo). */
    private Runnable exportFilledPdf(com.vttcaseiro.character.SheetTemplate t, java.util.Map<String, String> values, String fileName) {
        byte[] pdf = templateStore.pdf(t.getId());
        if (pdf == null) return null;
        return () -> {
            FileChooser fc = new FileChooser();
            fc.setTitle("Salvar PDF preenchido");
            fc.setInitialFileName(com.vttcaseiro.library.MesaBackup.safeName(fileName) + ".pdf");
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("PDF", "*.pdf"));
            File out = fc.showSaveDialog(ui.stage);
            if (out == null) return;
            try {
                List<String> skipped = new ArrayList<>();
                java.nio.file.Files.write(out.toPath(), com.vttcaseiro.importer.PdfTemplateReader.fill(pdf, values, skipped));
                ui.logEntries.add(LogEntry.system("PDF salvo: " + out.getName()
                        + (skipped.isEmpty() ? "" : " (" + skipped.size() + " campo(s) ficaram em branco: o PDF não aceita essas letras)")));
            } catch (IOException | RuntimeException ex) {
                ui.showError("Não deu pra salvar o PDF: " + ex.getMessage());
            }
        };
    }

    void openTemplateCharacter(CharacterSheet sheet) {
        var existing = templateViews.get(sheet.getId());
        if (existing != null && existing.getStage().isShowing()) {
            com.vttcaseiro.service.TemplateSync.fromCharacter(sheet);
            existing.reload(sheet.getTemplate(), sheet.getTemplateValues());
            existing.show();
            return;
        }
        com.vttcaseiro.service.TemplateSync.fromCharacter(sheet);
        boolean canEdit = ui.networkService.isGm()
                || java.util.Objects.equals(sheet.getOwnerPlayerId(), ui.networkService.getPlayerId());
        javafx.animation.PauseTransition save = new javafx.animation.PauseTransition(javafx.util.Duration.millis(700));
        save.setOnFinished(e -> {
            com.vttcaseiro.service.TemplateSync.toCharacter(sheet);
            try {
                ui.characterService.save(sheet);
                ui.networkService.sendCharacterSync(sheet);
                ui.refreshCharacterList();
                if (ui.table != null) ui.table.pushSheetToTokens(sheet);
            } catch (IOException ex) {
                ui.showError("Não deu pra salvar a ficha: " + ex.getMessage());
            }
        });
        var view = new com.vttcaseiro.view.TemplateSheetView(ui.stage, sheet.getName() + " — " + sheet.getTemplate().getName(),
                sheet.getTemplate(), sheet.getTemplateValues(), ui.imageAssetService, canEdit,
                new com.vttcaseiro.view.TemplateSheetView.Actions() {
                    @Override public void changed() { save.playFromStart(); }
                    @Override public void roll(String label, int modifier) {
                        ui.rollLabeled(sheet.getName() + " - " + label, "1d20" + (modifier >= 0 ? "+" : "") + modifier, false);
                    }
                    @Override public Runnable exportPdf() {
                        return exportFilledPdf(sheet.getTemplate(), sheet.getTemplateValues(), sheet.getName());
                    }
                });
        view.setOnClosed(() -> {
            if (save.getStatus() == javafx.animation.Animation.Status.RUNNING) {
                save.stop();
                save.getOnFinished().handle(null);
            }
            templateViews.remove(sheet.getId());
        });
        templateViews.put(sheet.getId(), view);
        view.show();
    }

    void openTemplateMob(MobSheet mob, TokenModel token) {
        String key = "mob:" + mob.getId();
        var existing = templateViews.get(key);
        if (existing != null && existing.getStage().isShowing()) {
            existing.show();
            return;
        }
        boolean canEdit = ui.networkService.isGm();
        javafx.animation.PauseTransition save = new javafx.animation.PauseTransition(javafx.util.Duration.millis(700));
        save.setOnFinished(e -> {
            com.vttcaseiro.service.TemplateSync.toMob(mob);
            try {
                ui.mobService.save(mob); // (se o nome mudou, o proprio servico troca o arquivo, sem mexer no de outro monstro)
                ui.networkService.sendMobSync(mob);
                ui.refreshMobList();
            } catch (IOException ex) {
                ui.showError("Não deu pra salvar o monstro: " + ex.getMessage());
            }
        });
        String who = token != null && token.getName() != null ? token.getName() : mob.getName();
        var view = new com.vttcaseiro.view.TemplateSheetView(ui.stage, who + " — " + mob.getTemplate().getName(),
                mob.getTemplate(), mob.getTemplateValues(), ui.imageAssetService, canEdit,
                new com.vttcaseiro.view.TemplateSheetView.Actions() {
                    @Override public void changed() { save.playFromStart(); }
                    @Override public void roll(String label, int modifier) {
                        ui.rollLabeled(who + " - " + label, "1d20" + (modifier >= 0 ? "+" : "") + modifier, true);
                    }
                    @Override public Runnable exportPdf() {
                        return exportFilledPdf(mob.getTemplate(), mob.getTemplateValues(), who);
                    }
                });
        view.setOnClosed(() -> {
            if (save.getStatus() == javafx.animation.Animation.Status.RUNNING) {
                save.stop();
                save.getOnFinished().handle(null);
            }
            templateViews.remove(key);
        });
        templateViews.put(key, view);
        view.show();
    }

    // ---------------- modulos

    void onExportModule() {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
        d.initOwner(ui.stage);
        d.setTitle("Exportar módulo");
        d.setHeaderText("Marque o que vai no módulo.");
        javafx.scene.control.ButtonType ok = new javafx.scene.control.ButtonType("Exportar...",
                javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        d.getDialogPane().getButtonTypes().addAll(ok, javafx.scene.control.ButtonType.CANCEL);
        TextField name = new TextField(ui.mesaService.getName());
        name.setPromptText("nome do módulo");
        List<javafx.scene.control.CheckBox> scenes = checks(ui.mesaService.listMaps());
        List<javafx.scene.control.CheckBox> mobs = checks(ui.mobService.list());
        mobs.forEach(c -> c.setText(ui.mobLabel((String) c.getUserData())));
        List<javafx.scene.control.CheckBox> chars = checks(ui.characterService.list());
        chars.forEach(c -> c.setText(ui.sheetLabel((String) c.getUserData())));
        javafx.scene.control.CheckBox handouts = new javafx.scene.control.CheckBox("Diário (todos os textos e imagens)");
        javafx.scene.control.CheckBox camp = new javafx.scene.control.CheckBox(
                "Campanha: PdMs, aventuras, tesouro e encontros prontos (sem jogadores, sessões e anotações)");
        VBox box = new VBox(8, new Label("Nome"), name,
                group("Cenas", scenes), group("Monstros", mobs), group("Fichas (PdMs)", chars), handouts, camp);
        box.setPadding(new Insets(4));
        ScrollPane sp = new ScrollPane(box);
        sp.setFitToWidth(true);
        sp.setPrefSize(520, 520);
        d.getDialogPane().setContent(sp);
        if (d.showAndWait().filter(b -> b == ok).isEmpty()) return;
        FileChooser fc = new FileChooser();
        fc.setTitle("Salvar módulo");
        fc.setInitialFileName(com.vttcaseiro.library.MesaBackup.safeName(name.getText().isBlank() ? "modulo" : name.getText())
                + com.vttcaseiro.library.ModuleService.EXTENSION);
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Módulo do Customizr",
                "*" + com.vttcaseiro.library.ModuleService.EXTENSION));
        File file = fc.showSaveDialog(ui.stage);
        if (file == null) return;
        try {
            var sel = new com.vttcaseiro.library.ModuleService.Selection(selected(scenes), selected(mobs), selected(chars),
                    handouts.isSelected(), camp.isSelected());
            var r = com.vttcaseiro.library.ModuleService.export(ui.mesaRepository, ui.handoutStore, ui.campaign, sel,
                    name.getText().trim(), file.toPath());
            ui.logEntries.add(LogEntry.system("Módulo exportado (" + file.getName() + "): " + r.text() + "."));
        } catch (IOException | RuntimeException ex) {
            ui.showError("Não deu pra exportar o módulo: " + ex.getMessage());
        }
    }

    void onImportModule() {
        FileChooser fc = new FileChooser();
        fc.setTitle("Importar módulo");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Módulo do Customizr",
                "*" + com.vttcaseiro.library.ModuleService.EXTENSION, "*.zip"));
        File file = fc.showOpenDialog(ui.stage);
        if (file == null) return;
        try {
            var r = com.vttcaseiro.library.ModuleService.importInto(ui.mesaRepository, ui.handoutStore, ui.campaign, file.toPath());
            ui.pushCampaign();
            ui.refreshMapList();
            ui.refreshMobList();
            ui.sheetFiles.refreshMobCount();
            ui.refreshCharacterList();
            ui.journalUi.refreshJournal();
            if (ui.campaignView != null && ui.campaignView.isShowing()) ui.campaignView.reload(ui.campaign);
            ui.logEntries.add(LogEntry.system("Módulo importado: " + r.text() + "."));
        } catch (IOException | RuntimeException ex) {
            ui.showError("Não deu pra importar o módulo: " + ex.getMessage());
        }
    }

    private static List<javafx.scene.control.CheckBox> checks(List<String> names) {
        List<javafx.scene.control.CheckBox> out = new ArrayList<>();
        for (String n : names) {
            javafx.scene.control.CheckBox c = new javafx.scene.control.CheckBox(n);
            c.setUserData(n); // o arquivo (o texto pode virar o nome com acento)
            out.add(c);
        }
        return out;
    }

    private static List<String> selected(List<javafx.scene.control.CheckBox> boxes) {
        return boxes.stream().filter(javafx.scene.control.CheckBox::isSelected)
                .map(c -> c.getUserData() instanceof String f ? f : c.getText()).toList();
    }

    /** Titulo + "marcar tudo" + as caixas. */
    private static javafx.scene.Node group(String title, List<javafx.scene.control.CheckBox> boxes) {
        javafx.scene.control.CheckBox all = new javafx.scene.control.CheckBox(title + " (" + boxes.size() + ") — marcar tudo");
        all.setStyle("-fx-font-weight: bold;");
        all.setDisable(boxes.isEmpty());
        all.selectedProperty().addListener((o, a, b) -> boxes.forEach(c -> c.setSelected(b)));
        VBox items = new VBox(3);
        items.setPadding(new Insets(0, 0, 0, 22));
        items.getChildren().addAll(boxes);
        return new VBox(4, all, items);
    }

}
