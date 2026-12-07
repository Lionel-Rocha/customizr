package com.vttcaseiro.app;

import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.repository.MesaRepository;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.Tooltip;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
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
 * Mundos do Azgaar: importar (.map e JSON), editar, clima, regioes e redesenhar as cenas salvas.
 * Separado do Main pra ele ficar menor; o resto da tela e acessado por {@code ui}.
 */
final class AzgaarWorlds {
    private final Main ui;

    AzgaarWorlds(Main ui) {
        this.ui = ui;
        super();
    }

    // ---------------- mundo salvo do Azgaar (.map)

    private com.vttcaseiro.library.JsonListStore<com.vttcaseiro.model.SavedWorld> worldStore() {
        return new com.vttcaseiro.library.JsonListStore<>(ui.mesaRepository.getRoot(), "mundos.json",
                new com.google.gson.reflect.TypeToken<List<com.vttcaseiro.model.SavedWorld>>() { }.getType());
    }

    /**
     * Mundo salvo do Azgaar: o .map traz os reinos, os povoados, os marcadores, as culturas e as religioes; a imagem
     * vem do PNG exportado do mesmo mundo. Reinos viram faccoes, povoados e marcadores viram pins, o resto vai pro
     * Diario. O mundo fica guardado na mesa pra abrir regioes dele depois.
     */
    void importAzgaarMap() throws IOException {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Mundo do Azgaar (.map do Save, ou JSON do Export > JSON > Full)");
        chooser.getExtensionFilters().addAll(new FileChooser.ExtensionFilter("Mundo do Azgaar (.map ou .json)", "*.map", "*.json", "*.gz"),
                new FileChooser.ExtensionFilter("Todos", "*.*"));
        File file = chooser.showOpenDialog(ui.stage);
        if (file != null) importAzgaarFile(file);
    }

    /** Fica de olho nos downloads enquanto o gerador do Azgaar esta em uso (null = parado). */
    private javafx.animation.Timeline generatorWatch;

    /** Abre o gerador do Azgaar numa janela propria e oferece importar o mundo quando ele for salvo. */
    void openAzgaarGenerator() {
        if (!com.vttcaseiro.importer.AzgaarGenerator.openWindow()) {
            ui.getHostServices().showDocument(com.vttcaseiro.importer.AzgaarGenerator.url());
        }
        ui.logEntries.add(LogEntry.system("Gerador do Azgaar aberto. Quando o mundo estiver pronto, salve no computador "
                + "(Save > machine, ou Export > JSON > Full): o programa acha o arquivo nos Downloads e oferece importar."));
        if (generatorWatch != null) generatorWatch.stop();
        long start = System.currentTimeMillis();
        MesaRepository mesa = ui.mesaRepository;
        java.util.concurrent.atomic.AtomicBoolean busy = new java.util.concurrent.atomic.AtomicBoolean();
        com.vttcaseiro.importer.AzgaarGenerator.Watch[] watch = {null};
        generatorWatch = new javafx.animation.Timeline();
        javafx.animation.Timeline mine = generatorWatch;
        mine.getKeyFrames().add(new javafx.animation.KeyFrame(javafx.util.Duration.seconds(2), e -> {
            // trocou de mesa ou passou tempo demais: para de olhar
            if (ui.mesaRepository != mesa || System.currentTimeMillis() - start > 4 * 3600_000L) {
                mine.stop();
                return;
            }
            if (!busy.compareAndSet(false, true)) return; // ainda olhando, ou perguntando
            Thread t = new Thread(() -> {
                List<java.nio.file.Path> found = List.of();
                try {
                    if (watch[0] == null) {
                        watch[0] = new com.vttcaseiro.importer.AzgaarGenerator.Watch(
                                com.vttcaseiro.importer.AzgaarGenerator.downloads(), start - 2000);
                    }
                    found = watch[0].poll();
                } finally {
                    if (found.isEmpty()) busy.set(false);
                }
                if (found.isEmpty()) return;
                java.nio.file.Path file = found.get(found.size() - 1);
                Platform.runLater(() -> {
                    try {
                        if (ui.mesaRepository == mesa) offerGeneratedWorld(file);
                    } finally {
                        busy.set(false);
                    }
                });
            }, "azgaar-downloads");
            t.setDaemon(true);
            t.start();
        }));
        mine.setCycleCount(javafx.animation.Timeline.INDEFINITE);
        mine.play();
    }

    private void offerGeneratedWorld(java.nio.file.Path file) {
        javafx.scene.control.ButtonType yes = new javafx.scene.control.ButtonType("Importar", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        javafx.scene.control.ButtonType no = new javafx.scene.control.ButtonType("Agora não", javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert a = new Alert(Alert.AlertType.CONFIRMATION, "Chegou um mundo do Azgaar nos seus Downloads:\n"
                + file.getFileName() + "\n\nImportar agora? Se disser que não, dá pra importar depois em Nova cena > Importar.", yes, no);
        a.initOwner(ui.stage);
        a.setTitle("Mundo do Azgaar");
        a.setHeaderText("Importar o mundo que você salvou?");
        ui.stage.toFront();
        if (a.showAndWait().filter(b -> b == yes).isEmpty()) return;
        try {
            importAzgaarFile(file.toFile());
        } catch (IOException | RuntimeException ex) {
            ui.showError("Não foi possível importar o mapa: " + ex.getMessage());
        }
    }

    private void importAzgaarFile(File file) throws IOException {
        if (file.length() > 400L * 1024 * 1024) throw new IOException("Arquivo grande demais (mais de 400 MB).");
        boolean json;
        boolean gz;
        try (java.io.InputStream in = new java.io.BufferedInputStream(java.nio.file.Files.newInputStream(file.toPath()))) {
            in.mark(4);
            gz = in.read() == 0x1f && in.read() == 0x8b; // compactado (.gz): olha o que tem dentro
            in.reset();
            java.io.InputStream body = gz ? new java.util.zip.GZIPInputStream(in) : in;
            byte[] head = body.readNBytes(64);
            String h = new String(head, java.nio.charset.StandardCharsets.UTF_8).stripLeading();
            json = h.startsWith("{") || h.startsWith("﻿{");
        }
        boolean isJson = json;
        boolean isGz = gz;
        inBackground("Lendo o mundo do Azgaar", () -> isJson
                ? com.vttcaseiro.importer.AzgaarJson.read(new java.io.InputStreamReader(isGz
                        ? new java.util.zip.GZIPInputStream(new java.io.BufferedInputStream(java.nio.file.Files.newInputStream(file.toPath())))
                        : new java.io.BufferedInputStream(java.nio.file.Files.newInputStream(file.toPath())), java.nio.charset.StandardCharsets.UTF_8))
                : com.vttcaseiro.importer.AzgaarMap.readFull(java.nio.file.Files.readAllBytes(file.toPath())),
                r -> continueAzgaarImport(file, isJson, isGz, r));
    }

    /** Segunda parte da importacao (o mundo ja lido): o que trazer, de onde vem a imagem, e cria a cena. */
    private void continueAzgaarImport(File file, boolean isJson, boolean isGz, com.vttcaseiro.importer.AzgaarJson.Result r) throws IOException {
        com.vttcaseiro.importer.AzgaarMap.World world = r.world();
        boolean canDraw = r.geometry() != null;
        CheckBox factions = new CheckBox("Reinos viram facções na Campanha (" + world.states().size() + ")");
        factions.setSelected(!world.states().isEmpty());
        CheckBox burgs = new CheckBox("Cidades viram pins no mapa (as " + Math.min(60, world.burgs().size()) + " maiores)");
        burgs.setSelected(true);
        CheckBox markers = new CheckBox("Marcadores viram pins escondidos (" + world.markers().size() + ")");
        markers.setSelected(!world.markers().isEmpty());
        CheckBox journal = new CheckBox("Reinos, culturas, religiões e maiores cidades no Diário");
        journal.setSelected(true);
        TextField sceneName = new TextField(world.mapName());
        // o ano do mundo vai pro calendario da Campanha (so marcado de saida se o calendario ainda esta no ano 1)
        CheckBox useYear = new CheckBox("Calendário da Campanha no ano do mundo: " + world.year()
                + (world.era() == null || world.era().isBlank() ? "" : " " + world.era()));
        useYear.setTooltip(new Tooltip("Muda só o ano (e a era) do calendário da Campanha; o dia, o mês e a hora continuam."));
        boolean hasYear = world.year() > 0 && ui.editsCampaign();
        useYear.setSelected(hasYear && ui.campaign.getCalendar().date()[0] == 1);
        useYear.setVisible(hasYear);
        useYear.setManaged(hasYear);
        javafx.scene.control.ToggleGroup imgGroup = new javafx.scene.control.ToggleGroup();
        javafx.scene.control.RadioButton drawHere = new javafx.scene.control.RadioButton("Desenhar o mapa aqui:");
        ComboBox<com.vttcaseiro.importer.AzgaarRender.Style> styleBox = new ComboBox<>(FXCollections.observableArrayList(
                com.vttcaseiro.importer.AzgaarRender.Style.available(r.geometry())));
        styleBox.getSelectionModel().select(0);
        HBox drawRow = new HBox(8, drawHere, styleBox);
        drawRow.setAlignment(Pos.CENTER_LEFT);
        // clima da capital (ou da maior cidade) nas estacoes: so vem marcado se ninguem mexeu nas estacoes ainda
        com.vttcaseiro.importer.AzgaarMap.Burg climateBurg = world.burgs().stream()
                .max(java.util.Comparator.comparing(com.vttcaseiro.importer.AzgaarMap.Burg::capital)
                        .thenComparingDouble(com.vttcaseiro.importer.AzgaarMap.Burg::population)).orElse(null);
        com.vttcaseiro.importer.AzgaarClimate.Place climate = climateBurg == null ? null
                : com.vttcaseiro.importer.AzgaarClimate.ofBurg(world, r.geometry(), climateBurg);
        boolean hasClimate = climate != null && ui.editsCampaign();
        CheckBox useClimate = new CheckBox(hasClimate ? "Estações do calendário com o clima de " + climateBurg.name()
                + " (média de " + climate.temp() + " °C)" : "");
        useClimate.setTooltip(new Tooltip("Troca a temperatura e a chance de chuva de cada estação da Campanha (os nomes e as "
                + "datas continuam). Depois dá pra escolher outro lugar: Campanha > Calendário ou o botão Clima de um pin."));
        useClimate.setSelected(hasClimate && defaultSeasons());
        useClimate.setVisible(hasClimate);
        useClimate.setManaged(hasClimate);
        javafx.scene.control.RadioButton usePng = new javafx.scene.control.RadioButton("Usar o PNG exportado do mesmo mundo");
        for (javafx.scene.control.RadioButton rb : List.of(drawHere, usePng)) rb.setToggleGroup(imgGroup);
        (canDraw ? drawHere : usePng).setSelected(true);
        drawHere.setDisable(!canDraw);
        styleBox.disableProperty().bind(drawHere.selectedProperty().not());
        CheckBox namesAsLabels = new CheckBox("Nomes de reinos e cidades como rótulos da mesa (arrastar, renomear, esconder)");
        namesAsLabels.setTooltip(new Tooltip("O desenho sai sem os nomes; cada nome vira um rótulo que você move, edita ou "
                + "esconde dos jogadores. Clicar no nome de uma cidade abre o cartão dela."));
        namesAsLabels.disableProperty().bind(usePng.selectedProperty());
        Label imgHint = new Label(canDraw ? "O desenho vem dos dados do arquivo: nítido até numa região de perto."
                : "Não deu pra montar o desenho deste arquivo: escolha o PNG exportado do mesmo mundo (Export > PNG), "
                + "ou use o JSON \"Full\" (Export > JSON > Full).");
        imgHint.getStyleClass().add("label-muted");
        imgHint.setWrapText(true);
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
        d.initOwner(ui.stage);
        d.setTitle("Mundo do Azgaar");
        d.setHeaderText(world.mapName() + ": " + world.states().size() + " reinos, " + world.burgs().size() + " povoados, "
                + world.markers().size() + " marcadores");
        burgs.disableProperty().bind(namesAsLabels.selectedProperty().and(usePng.selectedProperty().not()));
        VBox content = new VBox(8, new Label("Nome da cena"), sceneName, new Label("Imagem"), drawRow, usePng,
                imgHint, namesAsLabels, new Label("O que trazer"), factions, burgs, markers, journal, useYear, useClimate);
        content.setPrefWidth(480);
        d.getDialogPane().setContent(content);
        d.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        if (d.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return;
        String name = sceneName.getText().strip().isEmpty() ? world.mapName() : sceneName.getText().strip();
        if (ui.mesaService.existingMap(name) != null) throw new IOException("Já existe uma cena chamada \"" + ui.mesaService.existingMap(name) + "\".");

        File png = null;
        if (usePng.isSelected()) {
            FileChooser ic = new FileChooser();
            ic.setTitle("Imagem do mesmo mundo (no Azgaar: Export > PNG)");
            ic.getExtensionFilters().add(com.vttcaseiro.view.ImageFiles.filter());
            png = com.vttcaseiro.view.ImagePicker.open(ic, ui.stage);
            if (png == null) return;
        }
        File pngFile = png;
        com.vttcaseiro.importer.AzgaarRender.Style style = styleBox.getValue();
        boolean setClimate = useClimate.isVisible() && useClimate.isSelected();
        boolean bringFactions = factions.isSelected(), bringBurgs = burgs.isSelected(), bringMarkers = markers.isSelected(),
                bringJournal = journal.isSelected();
        boolean labels = pngFile == null && canDraw && namesAsLabels.isSelected();
        boolean setYear = useYear.isVisible() && useYear.isSelected();
        int[] renderSize = com.vttcaseiro.importer.AzgaarRender.outSize(world.width(), world.height(), 4096);
        inBackground(pngFile == null ? "Desenhando o mapa" : "Preparando a imagem", () -> {
            byte[] bytes;
            String fileName;
            if (pngFile != null) {
                bytes = java.nio.file.Files.readAllBytes(pngFile.toPath());
                fileName = pngFile.getName();
            } else {
                bytes = com.vttcaseiro.importer.AzgaarRender.png(world, r.geometry(), 0, 0, world.width(), world.height(),
                        renderSize[0], renderSize[1], style, !labels);
                fileName = "mundo.png";
            }
            com.vttcaseiro.importer.MapImageFit.Fitted img = com.vttcaseiro.importer.MapImageFit.fit(bytes, fileName);
            // guarda o mundo pra abrir regioes depois (o JSON compactado: ele e grande)
            java.nio.file.Path dir = ui.mesaRepository.getRoot().resolve("mundos");
            java.nio.file.Files.createDirectories(dir);
            String base = com.vttcaseiro.library.MesaBackup.safeName(name) + "-" + System.currentTimeMillis();
            String stored = isJson ? base + ".json.gz" : base + ".map";
            if (isJson && isGz) {
                java.nio.file.Files.copy(file.toPath(), dir.resolve(stored)); // ja vem compactado
            } else if (isJson) {
                try (java.io.InputStream in = java.nio.file.Files.newInputStream(file.toPath());
                     java.io.OutputStream out = new java.util.zip.GZIPOutputStream(java.nio.file.Files.newOutputStream(dir.resolve(stored)))) {
                    in.transferTo(out);
                }
            } else {
                java.nio.file.Files.copy(file.toPath(), dir.resolve(stored));
            }
            return new Object[]{img, "mundos/" + stored};
        }, res -> {
            com.vttcaseiro.importer.MapImageFit.Fitted img = (com.vttcaseiro.importer.MapImageFit.Fitted) res[0];
            String storedFile = (String) res[1];
            SceneModel scene = new SceneModel();
            String assetId = ui.mesaRepository.getImageAssetStore().store(img.bytes(), "mundo" + img.extension());
            scene.setBackgroundImageAssetId(assetId);
            scene.getGrid().setVisible(false);
            double mapPxPerImagePx = world.width() > 0 ? world.width() / (double) img.width() : 1;
            scene.getGrid().setFeetPerCell(Math.max(1, Math.round(scene.getGrid().getCellSize() * mapPxPerImagePx * world.feetPerPixel())));
            List<com.vttcaseiro.model.MapPin> pins = new ArrayList<>();
            if (labels) {
                pins.addAll(com.vttcaseiro.importer.AzgaarEditor.labelPins(world, r.geometry(), 0, 0, world.width(), world.height(),
                        renderSize[0], renderSize[1], img.width()));
            }
            if ((bringBurgs && !labels) || bringMarkers) {
                pins.addAll(world.pins(img.width(), img.height(), bringBurgs && !labels ? 60 : 0, bringMarkers));
            }
            scene.setPins(pins);
            ui.createImportedScene(scene, name, bringJournal ? world.mapName() : null, bringJournal ? world.journalText() : null);

            boolean yearSet = false;
            if (setYear && ui.editsCampaign()) {
                ui.campaign.getCalendar().setYear(world.year());
                if (world.era() != null && !world.era().isBlank()) ui.campaign.getCalendar().era = world.era().strip();
                yearSet = true;
            }
            if (setClimate) useClimate(climateBurg.name(), climate);
            int addedFactions = 0;
            if (bringFactions && ui.editsCampaign()) {
                java.util.Set<String> have = new java.util.HashSet<>();
                for (com.vttcaseiro.model.Campaign.Faction f : ui.campaign.getFactions()) have.add(f.name);
                for (com.vttcaseiro.model.Campaign.Faction f : world.factions()) {
                    if (have.add(f.name)) {
                        ui.campaign.getFactions().add(f);
                        addedFactions++;
                    }
                }
            }
            if (addedFactions > 0 || yearSet) {
                ui.pushCampaign();
                if (ui.campaignView != null && ui.campaignView.isShowing()) ui.campaignView.reload(ui.campaign);
            }
            var store = worldStore();
            List<com.vttcaseiro.model.SavedWorld> worlds = store.load();
            com.vttcaseiro.model.SavedWorld saved = new com.vttcaseiro.model.SavedWorld(name, storedFile, assetId, name);
            saved.setStyle(pngFile != null ? com.vttcaseiro.model.SavedWorld.STYLE_PNG : style.name());
            saveWorldNames(saved, r.names());
            saved.setLabelsAsPins(labels);
            worlds.add(saved);
            store.save(worlds);
            ui.logEntries.add(LogEntry.system("Mundo do Azgaar importado: " + world.states().size() + " reinos"
                    + (addedFactions > 0 ? " (" + addedFactions + " facções novas na Campanha)" : "") + ", "
                    + (yearSet ? "calendário no ano " + world.year() + ", " : "")
                    + world.burgs().size() + " povoados, " + world.markers().size() + " marcadores. "
                    + "Pra jogar de perto: Mundo > Cenas > \"Região de um mundo\"."
                    + (img.changed() ? " Imagem reduzida pra caber na mesa (" + img.width() + "x" + img.height() + ")." : "")));
        });
    }

    /** Trabalho pesado (ler/desenhar o mundo) fora da tela; o resto continua na tela quando acabar. */
    <T> void inBackground(String what, java.util.concurrent.Callable<T> work, IoConsumer<T> done) {
        ui.logEntries.add(LogEntry.system(what + "..."));
        ui.stage.getScene().setCursor(javafx.scene.Cursor.WAIT);
        Thread t = new Thread(() -> {
            try {
                T value = work.call();
                Platform.runLater(() -> {
                    ui.stage.getScene().setCursor(javafx.scene.Cursor.DEFAULT);
                    try {
                        done.accept(value);
                    } catch (IOException | RuntimeException ex) {
                        ui.showError("Não deu pra terminar: " + ex.getMessage());
                    }
                });
            } catch (Exception | OutOfMemoryError ex) {
                Platform.runLater(() -> {
                    ui.stage.getScene().setCursor(javafx.scene.Cursor.DEFAULT);
                    ui.showError(what + " falhou: " + (ex instanceof OutOfMemoryError ? "memória insuficiente (arquivo grande demais)"
                            : ex.getMessage()));
                });
            }
        }, "azgaar");
        t.setDaemon(true);
        t.start();
    }

    @FunctionalInterface
    interface IoConsumer<T> {
        void accept(T value) throws IOException;
    }

    /** Guarda as bases de nomes do mundo ao lado dele (pra sugerir nome de NPC sem ler o mundo inteiro). */
    private void saveWorldNames(com.vttcaseiro.model.SavedWorld sw, com.vttcaseiro.importer.AzgaarNames.Book book) {
        if (book == null || book.usableCultures().isEmpty() || sw.getMapFile() == null) return;
        try {
            String file = sw.getMapFile().replaceAll("\\.json\\.gz$|\\.map$", "") + ".nomes.json";
            java.nio.file.Path p = ui.mesaRepository.getRoot().resolve(file);
            java.nio.file.Files.createDirectories(p.getParent());
            com.vttcaseiro.library.AtomicFiles.writeString(p, new com.google.gson.Gson().toJson(book));
            sw.setNamesFile(file);
        } catch (IOException ex) {
            // sem os nomes: o resto do mundo funciona igual
        }
    }

    /** Bases de nomes guardadas de um mundo (null se nao tem). */
    private com.vttcaseiro.importer.AzgaarNames.Book loadWorldNames(com.vttcaseiro.model.SavedWorld sw) {
        if (sw.getNamesFile() == null) return null;
        try {
            return new com.google.gson.Gson().fromJson(java.nio.file.Files.readString(
                    ui.mesaRepository.getRoot().resolve(sw.getNamesFile()), java.nio.charset.StandardCharsets.UTF_8),
                    com.vttcaseiro.importer.AzgaarNames.Book.class);
        } catch (IOException | RuntimeException ex) {
            return null;
        }
    }

    /** Uma cultura de um mundo, na lista do NPC rapido. */
    private record CultureChoice(com.vttcaseiro.importer.AzgaarNames.Book book, int culture, String label) {
        @Override public String toString() { return label; }
    }

    /**
     * Linha "Nome no estilo de" do NPC rapido: as culturas dos mundos do Azgaar desta mesa e um botao que sugere um
     * nome no estilo dela. Mundo importado antes disso (JSON sem as bases guardadas): le uma vez, em segundo plano.
     */
    javafx.scene.Node cultureNameRow(TextField name) {
        ComboBox<CultureChoice> cultures = new ComboBox<>();
        cultures.setPromptText("cultura de um mundo do Azgaar");
        cultures.setMaxWidth(Double.MAX_VALUE);
        Button suggest = new Button("Sugerir nome", com.vttcaseiro.view.Icons.icon("spark", 13));
        suggest.disableProperty().bind(cultures.valueProperty().isNull());
        java.util.Random rnd = new java.util.Random();
        suggest.setOnAction(e -> {
            CultureChoice c = cultures.getValue();
            if (c == null) return;
            String n = c.book().suggest(c.culture(), rnd);
            if (n != null) name.setText(n);
            AppSettings.setString("npc.cultura", c.label());
        });
        Runnable fill = () -> {
            List<CultureChoice> items = new ArrayList<>();
            List<com.vttcaseiro.model.SavedWorld> worlds = worldStore().load();
            for (com.vttcaseiro.model.SavedWorld sw : worlds) {
                com.vttcaseiro.importer.AzgaarNames.Book book = loadWorldNames(sw);
                if (book == null) continue;
                for (var cu : book.usableCultures()) {
                    String base = book.bases().get(cu.base()).name();
                    items.add(new CultureChoice(book, cu.id(), cu.name() + (worlds.size() > 1 ? " (" + sw.getName() + ")" : "")
                            + (base == null || base.isBlank() ? "" : " · " + base)));
                }
            }
            cultures.getItems().setAll(items);
            String last = AppSettings.getString("npc.cultura", "");
            items.stream().filter(i -> i.label().equals(last)).findFirst().ifPresent(cultures::setValue);
        };
        fill.run();
        // mundos do JSON importados antes desta versao: le as bases uma vez e guarda
        for (com.vttcaseiro.model.SavedWorld sw : worldStore().load()) {
            if (sw.getNamesFile() != null || sw.getMapFile() == null || !sw.getMapFile().endsWith(".json.gz")) continue;
            inBackground("Lendo as culturas do mundo " + sw.getName(), () -> readSavedWorldRaw(sw).names(), book -> {
                saveWorldNames(sw, book);
                if (sw.getNamesFile() != null) {
                    saveWorld(sw);
                    fill.run();
                }
            });
        }
        HBox row = new HBox(6, cultures, suggest);
        HBox.setHgrow(cultures, Priority.ALWAYS);
        row.setAlignment(Pos.CENTER_LEFT);
        boolean any = !cultures.getItems().isEmpty() || worldStore().load().stream()
                .anyMatch(sw -> sw.getMapFile() != null && sw.getMapFile().endsWith(".json.gz"));
        row.setVisible(any);
        row.setManaged(any);
        return row;
    }

    /** Le o mundo guardado com as edicoes do mestre aplicadas. */
    private com.vttcaseiro.importer.AzgaarJson.Result readSavedWorld(com.vttcaseiro.model.SavedWorld sw) throws IOException {
        return com.vttcaseiro.importer.AzgaarEditor.apply(readSavedWorldRaw(sw), sw.getEdits());
    }

    /** O ultimo mundo lido (e grande: a memoria pode soltar quando precisar). O arquivo guardado nunca muda. */
    private java.lang.ref.SoftReference<com.vttcaseiro.importer.AzgaarJson.Result> lastWorld = new java.lang.ref.SoftReference<>(null);
    private java.nio.file.Path lastWorldFile;

    /** Le o mundo guardado como veio do Azgaar (o JSON compactado ou o .map), com o desenho se der. */
    private synchronized com.vttcaseiro.importer.AzgaarJson.Result readSavedWorldRaw(com.vttcaseiro.model.SavedWorld sw) throws IOException {
        java.nio.file.Path p = ui.mesaRepository.getRoot().resolve(sw.getMapFile()).toAbsolutePath();
        com.vttcaseiro.importer.AzgaarJson.Result cached = lastWorld.get();
        if (cached != null && p.equals(lastWorldFile)) return cached;
        com.vttcaseiro.importer.AzgaarJson.Result r = parseWorld(sw, p);
        lastWorldFile = p;
        lastWorld = new java.lang.ref.SoftReference<>(r);
        return r;
    }

    private static com.vttcaseiro.importer.AzgaarJson.Result parseWorld(com.vttcaseiro.model.SavedWorld sw, java.nio.file.Path p) throws IOException {
        if (sw.getMapFile().endsWith(".json.gz")) {
            try (java.io.Reader in = new java.io.InputStreamReader(new java.util.zip.GZIPInputStream(
                    new java.io.BufferedInputStream(java.nio.file.Files.newInputStream(p))), java.nio.charset.StandardCharsets.UTF_8)) {
                return com.vttcaseiro.importer.AzgaarJson.read(in);
            }
        }
        return com.vttcaseiro.importer.AzgaarMap.readFull(java.nio.file.Files.readAllBytes(p));
    }

    /** Abre a regiao em volta de um povoado de um mundo guardado como cena nova (com os pins de la e a regua certa). */
    void onAzgaarRegion() {
        com.vttcaseiro.model.SavedWorld world = pickSavedWorld("Região de um mundo");
        if (world == null) return;
        inBackground("Lendo o mundo " + world.getName(), () -> readSavedWorld(world), r -> regionDialog(world, r));
    }

    /** Escolhe um mundo guardado (o ultimo, se so tem um). null = nenhum ou cancelou. */
    private com.vttcaseiro.model.SavedWorld pickSavedWorld(String title) {
        List<com.vttcaseiro.model.SavedWorld> worlds = worldStore().load();
        if (worlds.isEmpty()) {
            ui.showError("Nenhum mundo do Azgaar nesta mesa ainda. Importe um: Nova cena > Importar > \"Mundo do Azgaar\".");
            return null;
        }
        com.vttcaseiro.model.SavedWorld sw = worlds.get(worlds.size() - 1);
        if (worlds.size() > 1) {
            javafx.scene.control.ChoiceDialog<com.vttcaseiro.model.SavedWorld> pick =
                    new javafx.scene.control.ChoiceDialog<>(sw, worlds);
            pick.initOwner(ui.stage);
            pick.setTitle(title);
            pick.setHeaderText(null);
            pick.setContentText("Mundo:");
            Optional<com.vttcaseiro.model.SavedWorld> chosen = pick.showAndWait();
            if (chosen.isEmpty()) return null;
            sw = chosen.get();
        }
        return sw;
    }

    /** Grava o mundo (achado pelo arquivo) com as mudancas. */
    private void saveWorld(com.vttcaseiro.model.SavedWorld sw) {
        var store = worldStore();
        List<com.vttcaseiro.model.SavedWorld> worlds = store.load();
        for (int i = 0; i < worlds.size(); i++) {
            if (java.util.Objects.equals(worlds.get(i).getMapFile(), sw.getMapFile())) {
                worlds.set(i, sw);
                store.save(worlds);
                return;
            }
        }
        worlds.add(sw);
        store.save(worlds);
    }

    // ---------------- editor do mundo do Azgaar

    void onEditWorld() {
        com.vttcaseiro.model.SavedWorld world = pickSavedWorld("Editar mundo");
        if (world == null) return;
        inBackground("Lendo o mundo " + world.getName(), () -> readSavedWorldRaw(world), raw -> worldEditorDialog(world, raw));
    }

    /** Janela do editor: reinos (nome, nome completo, cor) e cidades (nome, populacao). Salvar redesenha e atualiza. */
    private void worldEditorDialog(com.vttcaseiro.model.SavedWorld sw, com.vttcaseiro.importer.AzgaarJson.Result raw) {
        com.google.gson.Gson gson = new com.google.gson.Gson();
        com.vttcaseiro.model.WorldEdits edits = gson.fromJson(gson.toJson(sw.getEdits()), com.vttcaseiro.model.WorldEdits.class);
        com.vttcaseiro.importer.AzgaarMap.World w = raw.world();
        boolean canColor = raw.geometry() != null;
        boolean[] loading = {false};

        // ---- reinos
        ListView<com.vttcaseiro.importer.AzgaarMap.State> stateList = new ListView<>(FXCollections.observableArrayList(w.states()));
        stateList.setPrefWidth(240);
        stateList.setCellFactory(lv -> new ListCell<>() {
            @Override protected void updateItem(com.vttcaseiro.importer.AzgaarMap.State st, boolean empty) {
                super.updateItem(st, empty);
                if (empty || st == null) { setText(null); return; }
                var se = edits.states().get(st.id());
                setText((se != null && se.name != null ? se.name : st.name()) + (se != null ? "  •" : ""));
            }
        });
        TextField sName = new TextField();
        TextField sFull = new TextField();
        javafx.scene.control.ColorPicker sColor = new javafx.scene.control.ColorPicker();
        sColor.setDisable(!canColor);
        Label sOrig = new Label();
        sOrig.getStyleClass().add("label-muted");
        sOrig.setWrapText(true);
        Runnable saveState = () -> {
            var st = stateList.getSelectionModel().getSelectedItem();
            if (st == null || loading[0]) return;
            var se = new com.vttcaseiro.model.WorldEdits.StateEdit();
            String n = sName.getText().strip(), f = sFull.getText().strip();
            se.name = n.isEmpty() || n.equals(st.name()) ? null : n;
            String origFull = st.fullName() == null ? "" : st.fullName();
            se.fullName = f.equals(origFull) ? null : f;
            String origColor = canColor && st.id() < raw.geometry().stateColors().length ? raw.geometry().stateColors()[st.id()] : null;
            String hex = String.format("#%02x%02x%02x", (int) Math.round(sColor.getValue().getRed() * 255),
                    (int) Math.round(sColor.getValue().getGreen() * 255), (int) Math.round(sColor.getValue().getBlue() * 255));
            se.color = !canColor || hex.equalsIgnoreCase(origColor == null ? "" : origColor) ? null : hex;
            if (se.name == null && se.fullName == null && se.color == null) edits.states().remove(st.id());
            else edits.states().put(st.id(), se);
            stateList.refresh();
        };
        stateList.getSelectionModel().selectedItemProperty().addListener((o, a, st) -> {
            if (st == null) return;
            loading[0] = true;
            var se = edits.states().get(st.id());
            sName.setText(se != null && se.name != null ? se.name : st.name());
            sFull.setText(se != null && se.fullName != null ? se.fullName : st.fullName() == null ? "" : st.fullName());
            String c = se != null && se.color != null ? se.color
                    : canColor && st.id() < raw.geometry().stateColors().length ? raw.geometry().stateColors()[st.id()] : null;
            try {
                sColor.setValue(c == null ? javafx.scene.paint.Color.GRAY : javafx.scene.paint.Color.web(c));
            } catch (IllegalArgumentException ex) {
                sColor.setValue(javafx.scene.paint.Color.GRAY);
            }
            sOrig.setText("No Azgaar: " + st.title() + (st.form() == null || st.form().isBlank() ? "" : " (" + st.form() + ")"));
            loading[0] = false;
        });
        sName.textProperty().addListener((o, a, b) -> saveState.run());
        sFull.textProperty().addListener((o, a, b) -> saveState.run());
        sColor.valueProperty().addListener((o, a, b) -> saveState.run());
        javafx.scene.layout.GridPane sForm = new javafx.scene.layout.GridPane();
        sForm.setHgap(8);
        sForm.setVgap(8);
        sForm.addRow(0, new Label("Nome"), sName);
        Label fullLabel = new Label("Nome completo");
        fullLabel.setMinWidth(Region.USE_PREF_SIZE);
        sForm.addRow(1, fullLabel, sFull);
        sForm.addRow(2, new Label("Cor"), sColor);
        sForm.add(sOrig, 1, 3);
        if (!canColor) {
            Label noColor = new Label("Cor: só em mundo importado do JSON \"Full\" (o desenho é feito aqui).");
            noColor.getStyleClass().add("label-muted");
            noColor.setWrapText(true);
            sForm.add(noColor, 1, 4);
        }
        HBox.setHgrow(sForm, Priority.ALWAYS);
        HBox statesPane = new HBox(12, stateList, sForm);
        statesPane.setPadding(new Insets(10));

        // ---- cidades
        List<com.vttcaseiro.importer.AzgaarMap.Burg> allBurgs = new ArrayList<>(w.burgs());
        allBurgs.sort(java.util.Comparator.comparing(com.vttcaseiro.importer.AzgaarMap.Burg::capital)
                .thenComparingDouble(com.vttcaseiro.importer.AzgaarMap.Burg::population).reversed());
        javafx.collections.transformation.FilteredList<com.vttcaseiro.importer.AzgaarMap.Burg> shown =
                new javafx.collections.transformation.FilteredList<>(FXCollections.observableArrayList(allBurgs));
        TextField search = new TextField();
        search.setPromptText("Procurar cidade...");
        ListView<com.vttcaseiro.importer.AzgaarMap.Burg> burgList = new ListView<>(shown);
        burgList.setPrefWidth(240);
        burgList.setCellFactory(lv -> new ListCell<>() {
            @Override protected void updateItem(com.vttcaseiro.importer.AzgaarMap.Burg b, boolean empty) {
                super.updateItem(b, empty);
                if (empty || b == null) { setText(null); return; }
                var be = edits.burgs().get(b.id());
                setText((be != null && be.name != null ? be.name : b.name()) + (b.capital() ? " (capital)" : "") + (be != null ? "  •" : ""));
            }
        });
        search.textProperty().addListener((o, a, q) -> {
            String t = q == null ? "" : q.strip().toLowerCase(java.util.Locale.ROOT);
            shown.setPredicate(b -> {
                if (t.isEmpty()) return true;
                var be = edits.burgs().get(b.id());
                String n = be != null && be.name != null ? be.name : b.name();
                return n.toLowerCase(java.util.Locale.ROOT).contains(t) || b.name().toLowerCase(java.util.Locale.ROOT).contains(t);
            });
        });
        TextField bName = new TextField();
        TextField bPop = new TextField();
        bPop.setPromptText("habitantes");
        Label bOrig = new Label();
        bOrig.getStyleClass().add("label-muted");
        bOrig.setWrapText(true);
        Runnable saveBurg = () -> {
            var b = burgList.getSelectionModel().getSelectedItem();
            if (b == null || loading[0]) return;
            var be = new com.vttcaseiro.model.WorldEdits.BurgEdit();
            String n = bName.getText().strip();
            be.name = n.isEmpty() || n.equals(b.name()) ? null : n;
            try {
                double pop = Double.parseDouble(bPop.getText().strip().replace(".", "").replace(",", "."));
                be.population = Math.round(pop) == Math.round(b.population()) ? null : Math.max(0, pop);
            } catch (NumberFormatException ex) {
                be.population = null;
            }
            if (be.name == null && be.population == null) edits.burgs().remove(b.id());
            else edits.burgs().put(b.id(), be);
            burgList.refresh();
        };
        burgList.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> {
            if (b == null) return;
            loading[0] = true;
            var be = edits.burgs().get(b.id());
            bName.setText(be != null && be.name != null ? be.name : b.name());
            bPop.setText(String.valueOf(Math.round(be != null && be.population != null ? be.population : b.population())));
            String st = w.stateName(b.state());
            bOrig.setText("No Azgaar: " + b.name() + (st != null ? ", " + st : "") + " (~" + Math.round(b.population()) + " hab.)");
            loading[0] = false;
        });
        bName.textProperty().addListener((o, a, b) -> saveBurg.run());
        bPop.textProperty().addListener((o, a, b) -> saveBurg.run());
        javafx.scene.layout.GridPane bForm = new javafx.scene.layout.GridPane();
        bForm.setHgap(8);
        bForm.setVgap(8);
        bForm.addRow(0, new Label("Nome"), bName);
        bForm.addRow(1, new Label("População"), bPop);
        bForm.add(bOrig, 1, 2);
        HBox.setHgrow(bForm, Priority.ALWAYS);
        VBox burgLeft = new VBox(6, search, burgList);
        VBox.setVgrow(burgList, Priority.ALWAYS);
        HBox burgsPane = new HBox(12, burgLeft, bForm);
        burgsPane.setPadding(new Insets(10));

        javafx.scene.control.TabPane tabs = new javafx.scene.control.TabPane(
                new javafx.scene.control.Tab("Reinos (" + w.states().size() + ")", statesPane),
                new javafx.scene.control.Tab("Cidades (" + w.burgs().size() + ")", burgsPane));
        tabs.setTabClosingPolicy(javafx.scene.control.TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.setPrefSize(640, 420);
        if (!w.states().isEmpty()) stateList.getSelectionModel().select(0);
        if (!allBurgs.isEmpty()) burgList.getSelectionModel().select(0);

        String redraw = sw.isDrawn() && raw.geometry() != null
                ? "Ao salvar, " + (sw.getRegions().isEmpty() ? "o mapa é redesenhado"
                : "o mapa e " + (sw.getRegions().size() == 1 ? "a região aberta dele são redesenhados" : "as " + sw.getRegions().size() + " regiões abertas dele são redesenhados"))
                + "; pins, rótulos e facções com o nome antigo passam pro novo."
                : "Ao salvar, pins, rótulos e facções com o nome antigo passam pro novo. A imagem deste mundo veio de um PNG"
                + " (ou foi importada antes desta versão): ela não é redesenhada.";
        Label hint = new Label(redraw);
        hint.getStyleClass().add("label-muted");
        hint.setWrapText(true);
        Button resetAll = new Button("Voltar tudo ao original do Azgaar");
        resetAll.setOnAction(e -> {
            edits.states().clear();
            edits.burgs().clear();
            var st = stateList.getSelectionModel().getSelectedItem();
            var b = burgList.getSelectionModel().getSelectedItem();
            stateList.getSelectionModel().clearSelection();
            burgList.getSelectionModel().clearSelection();
            if (st != null) stateList.getSelectionModel().select(st);
            if (b != null) burgList.getSelectionModel().select(b);
            stateList.refresh();
            burgList.refresh();
        });
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
        d.initOwner(ui.stage);
        d.setTitle("Editar mundo: " + sw.getName());
        d.setHeaderText("Mudanças ficam guardadas na mesa; o arquivo do Azgaar continua igual.");
        VBox content = new VBox(8, tabs, hint, resetAll);
        ComboBox<com.vttcaseiro.importer.AzgaarRender.Style> drawStyle = new ComboBox<>(FXCollections.observableArrayList(
                com.vttcaseiro.importer.AzgaarRender.Style.available(raw.geometry())));
        drawStyle.setValue(com.vttcaseiro.importer.AzgaarRender.Style.of(sw.getStyle()));
        if (sw.isDrawn() && raw.geometry() != null) {
            HBox styleRow = new HBox(8, new Label("Desenho do mapa"), drawStyle);
            styleRow.setAlignment(Pos.CENTER_LEFT);
            styleRow.setPadding(new Insets(0, 0, 0, 10));
            content.getChildren().add(0, styleRow);
        }
        d.getDialogPane().setContent(content);
        d.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        ((Button) d.getDialogPane().lookupButton(javafx.scene.control.ButtonType.OK)).setText("Salvar");
        if (d.showAndWait().filter(bt -> bt == javafx.scene.control.ButtonType.OK).isEmpty()) return;
        if (sw.isDrawn() && raw.geometry() != null) sw.setStyle(drawStyle.getValue().name());
        applyWorldEdits(sw, raw, edits);
    }

    // ---------------- clima dos mundos do Azgaar

    /** As estacoes ainda sao as que vem prontas? (entao da pra trocar sem perder nada que alguem escreveu) */
    private boolean defaultSeasons() {
        com.google.gson.Gson gson = new com.google.gson.Gson();
        return gson.toJson(ui.campaign.getCalendar().seasons)
                .equals(gson.toJson(new com.vttcaseiro.model.Campaign.Calendar().seasons));
    }

    /** Estacoes do calendario com a temperatura e a chuva de um lugar (da pra desfazer). */
    private void useClimate(String placeName, com.vttcaseiro.importer.AzgaarClimate.Place place) {
        if (!ui.editsCampaign()) return;
        var cal = ui.campaign.getCalendar();
        List<com.vttcaseiro.model.Campaign.Season> before = new ArrayList<>(cal.seasons);
        String beforePlace = cal.climatePlace;
        setSeasons(place.seasons(before), placeName);
        ui.logEntries.add(LogEntry.system("Calendário com o clima de " + placeName + ". Hoje: " + cal.weather()));
        ui.pushUndo(new Main.UndoAction("Clima do calendário", () -> setSeasons(before, beforePlace)));
    }

    private void setSeasons(List<com.vttcaseiro.model.Campaign.Season> seasons, String placeName) {
        var cal = ui.campaign.getCalendar();
        cal.seasons.clear();
        cal.seasons.addAll(seasons);
        cal.climatePlace = placeName == null ? "" : placeName;
        ui.pushCampaign();
        if (ui.campaignView != null && ui.campaignView.isShowing()) ui.campaignView.reload(ui.campaign);
    }

    /** Onde um pin da cena aberta fica num mundo guardado: o mundo e o ponto (em pixels do mapa do Azgaar). */
    record WorldSpot(com.vttcaseiro.model.SavedWorld world, double fx, double fy,
                             com.vttcaseiro.model.SavedWorld.Region region) {
    }

    /** O pin esta na cena de um mundo do Azgaar (ou numa regiao dele)? null se nao. */
    WorldSpot worldSpot(com.vttcaseiro.model.MapPin pin) {
        if (ui.currentMapName == null || ui.mesaRepository == null || ui.mapView.mapWidth() <= 0 || ui.mapView.mapHeight() <= 0) return null;
        double fx = pin.getX() / ui.mapView.mapWidth(), fy = pin.getY() / ui.mapView.mapHeight();
        for (com.vttcaseiro.model.SavedWorld sw : worldStore().load()) {
            if (sw.getMapFile() == null) continue;
            if (ui.currentMapName.equals(sw.getSceneName())) return new WorldSpot(sw, fx, fy, null);
            for (var reg : sw.getRegions()) {
                if (ui.currentMapName.equals(reg.sceneName)) return new WorldSpot(sw, fx, fy, reg);
            }
        }
        return null;
    }

    /** Clima do lugar de um pin. */
    void showPinClimate(com.vttcaseiro.model.MapPin pin, WorldSpot spot) {
        inBackground("Vendo o clima de " + pin.getTitle(), () -> readSavedWorld(spot.world()), r -> {
            var w = r.world();
            com.vttcaseiro.importer.AzgaarClimate.Place place = null;
            String ref = pin.getRef();
            if (ref != null && ref.startsWith(com.vttcaseiro.importer.AzgaarMap.REF_BURG)) {
                for (var b : w.burgs()) {
                    if (ref.equals(com.vttcaseiro.importer.AzgaarMap.REF_BURG + b.id())) {
                        place = com.vttcaseiro.importer.AzgaarClimate.ofBurg(w, r.geometry(), b);
                    }
                }
            }
            if (place == null) {
                var reg = spot.region();
                place = com.vttcaseiro.importer.AzgaarClimate.at(w, r.geometry(),
                        reg == null ? spot.fx() * w.width() : reg.x + spot.fx() * reg.w,
                        reg == null ? spot.fy() * w.height() : reg.y + spot.fy() * reg.h);
            }
            climateDialog(spot.world(), r, pin.getTitle(), place);
        });
    }

    /** Escolhe um mundo e mostra o clima dos lugares dele. */
    void onWorldClimate() {
        com.vttcaseiro.model.SavedWorld world = pickSavedWorld("Clima de um lugar");
        if (world == null) return;
        inBackground("Lendo o mundo " + world.getName(), () -> readSavedWorld(world), r -> climateDialog(world, r, null, null));
    }

    /** O clima de um lugar: como e, cada estacao la e o tempo de hoje; usar no calendario, no mapa ou contar pra mesa. */
    private void climateDialog(com.vttcaseiro.model.SavedWorld sw, com.vttcaseiro.importer.AzgaarJson.Result r,
                               String firstName, com.vttcaseiro.importer.AzgaarClimate.Place first) {
        if (r.geometry() == null || r.geometry().climate() == null) {
            ui.showError("O arquivo deste mundo não trouxe o clima. Use o .map (Save) ou o JSON \"Full\" do Azgaar.");
            return;
        }
        var w = r.world();
        record Choice(String name, com.vttcaseiro.importer.AzgaarClimate.Place fixed, com.vttcaseiro.importer.AzgaarMap.Burg burg) {
            @Override public String toString() { return name; }
        }
        ComboBox<Choice> places = new ComboBox<>();
        if (first != null) places.getItems().add(new Choice(firstName, first, null));
        List<com.vttcaseiro.importer.AzgaarMap.Burg> burgs = new ArrayList<>(w.burgs());
        burgs.sort(java.util.Comparator.comparing(com.vttcaseiro.importer.AzgaarMap.Burg::capital)
                .thenComparingDouble(com.vttcaseiro.importer.AzgaarMap.Burg::population).reversed());
        for (var b : burgs) places.getItems().add(new Choice(b.name(), null, b));
        for (var m : w.markers()) {
            var p = com.vttcaseiro.importer.AzgaarClimate.at(w, r.geometry(), m.x(), m.y());
            if (p != null) places.getItems().add(new Choice(com.vttcaseiro.importer.AzgaarMap.markerTitle(m) + " (marcador)", p, null));
        }
        if (places.getItems().isEmpty()) {
            ui.showError("Este mundo não tem cidades nem marcadores.");
            return;
        }
        places.setMaxWidth(Double.MAX_VALUE);
        Label summary = new Label();
        summary.setWrapText(true);
        Label seasons = new Label();
        Label today = new Label();
        today.setWrapText(true);
        var cal = ui.campaign.getCalendar();
        com.vttcaseiro.importer.AzgaarClimate.Place[] now = {null};
        com.vttcaseiro.model.Campaign.Calendar.DayWeather[] weather = {null};
        Runnable refresh = () -> {
            Choice c = places.getValue();
            if (c == null) return;
            now[0] = c.burg() != null ? com.vttcaseiro.importer.AzgaarClimate.ofBurg(w, r.geometry(), c.burg()) : c.fixed();
            if (now[0] == null) return;
            summary.setText(now[0].summary());
            List<com.vttcaseiro.model.Campaign.Season> there = now[0].seasons(cal.seasons);
            StringBuilder sb = new StringBuilder();
            for (var s : there) {
                sb.append(sb.isEmpty() ? "" : "\n").append(s.name).append(": ").append(s.tempMin).append(" a ")
                        .append(s.tempMax).append(" °C, ").append(s.rainChance).append("% de chance de chuva no dia");
            }
            seasons.setText(sb.toString());
            int idx = cal.seasons.indexOf(cal.season());
            weather[0] = cal.weatherIn(idx >= 0 ? there.get(idx) : null);
            today.setText("Hoje (" + cal.dateText() + "): " + weather[0].text() + ".");
        };
        places.valueProperty().addListener((o, a, b) -> refresh.run());
        places.getSelectionModel().select(0);
        Button toCalendar = new Button("Usar no calendário");
        toCalendar.getStyleClass().add("button-primary");
        toCalendar.setTooltip(new Tooltip("As estações da Campanha ficam com a temperatura e a chuva daqui (dá pra desfazer com Ctrl+Z)."));
        toCalendar.setDisable(!ui.editsCampaign());
        Button toMap = new Button("Pôr o tempo de hoje no mapa");
        toMap.setTooltip(new Tooltip("Chuva, neve, tempestade ou neblina no mapa aberto, pra todos (céu limpo desliga)."));
        Button tell = new Button("Contar pra mesa");
        toCalendar.setOnAction(e -> {
            useClimate(places.getValue().name(), now[0]);
            refresh.run();
        });
        toMap.setOnAction(e -> ui.setSceneWeather(weather[0].mapEffect()));
        tell.setOnAction(e -> ui.announce("Tempo em " + places.getValue().name() + ": " + weather[0].text() + "."));
        javafx.scene.layout.FlowPane buttons = new javafx.scene.layout.FlowPane(6, 6, toCalendar, toMap, tell);
        Label note = new Label("Bioma, altitude, temperatura média e chuva vêm do Azgaar. As estações são estimadas pela latitude.");
        note.getStyleClass().add("label-muted");
        note.setWrapText(true);
        Label seasonsTitle = new Label("Estações de lá");
        seasonsTitle.setStyle("-fx-font-weight: bold;");
        VBox content = new VBox(10, places, summary, seasonsTitle, seasons, today, buttons, note);
        content.setPrefWidth(460);
        for (Label l : List.of(summary, today, note)) l.setMinHeight(Region.USE_PREF_SIZE);
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
        d.initOwner(ui.campaignView != null && ui.campaignView.isShowing() ? ui.campaignView.getStage() : ui.stage);
        d.setTitle("Clima: " + sw.getName());
        d.getDialogPane().setContent(content);
        d.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CLOSE);
        d.showAndWait();
    }

    /** Uma cena do mundo redesenhada (a imagem nova) ou so com os pins atualizados (img null). */
    private record WorldRedraw(String sceneName, com.vttcaseiro.importer.MapImageFit.Fitted img, boolean main) {
    }

    /** Salva as edicoes, redesenha o mundo e as regioes (se foram desenhados aqui) e passa os nomes novos pra mesa. */
    private void applyWorldEdits(com.vttcaseiro.model.SavedWorld sw, com.vttcaseiro.importer.AzgaarJson.Result raw,
                                 com.vttcaseiro.model.WorldEdits edits) {
        var before = com.vttcaseiro.importer.AzgaarEditor.apply(raw, sw.getEdits());
        var after = com.vttcaseiro.importer.AzgaarEditor.apply(raw, edits);
        sw.setEdits(edits);
        saveWorld(sw);
        boolean redraw = sw.isDrawn() && after.geometry() != null;
        inBackground(redraw ? "Redesenhando o mundo " + sw.getName() : "Atualizando o mundo " + sw.getName(), () -> {
            List<WorldRedraw> out = new ArrayList<>();
            var aw = after.world();
            if (redraw) {
                int[] rs = com.vttcaseiro.importer.AzgaarRender.outSize(aw.width(), aw.height(), 4096);
                byte[] png = com.vttcaseiro.importer.AzgaarRender.png(aw, after.geometry(), 0, 0, aw.width(), aw.height(), rs[0], rs[1],
                        com.vttcaseiro.importer.AzgaarRender.Style.of(sw.getStyle()), !sw.isLabelsAsPins());
                out.add(new WorldRedraw(sw.getSceneName(), com.vttcaseiro.importer.MapImageFit.fit(png, "mundo.png"), true));
                for (var reg : sw.getRegions()) {
                    int[] size = com.vttcaseiro.importer.AzgaarRender.outSize(reg.w, reg.h, com.vttcaseiro.importer.AzgaarRegion.OUT_SIDE);
                    byte[] rp = com.vttcaseiro.importer.AzgaarRender.png(aw, after.geometry(), reg.x, reg.y, reg.w, reg.h, size[0], size[1],
                            com.vttcaseiro.importer.AzgaarRender.Style.of(reg.style), !reg.labelsAsPins);
                    out.add(new WorldRedraw(reg.sceneName, com.vttcaseiro.importer.MapImageFit.fit(rp, "regiao.png"), false));
                }
            } else {
                out.add(new WorldRedraw(sw.getSceneName(), null, true));
            }
            return out;
        }, list -> {
            int pins = 0, scenes = 0;
            for (WorldRedraw wr : list) {
                int[] changed = {0};
                boolean ok = updateSavedScene(wr.sceneName(), scene -> {
                    if (wr.img() != null) {
                        String asset = ui.mesaRepository.getImageAssetStore().store(wr.img().bytes(), (wr.main() ? "mundo" : "regiao") + wr.img().extension());
                        scene.setBackgroundImageAssetId(asset);
                        if (wr.main()) sw.setImageAssetId(asset);
                    }
                    changed[0] = com.vttcaseiro.importer.AzgaarEditor.renamePins(scene.getPins(), before.world(), after.world());
                });
                if (ok) {
                    scenes++;
                    pins += changed[0];
                }
            }
            if (redraw) saveWorld(sw);
            int factionsChanged = 0;
            if (ui.editsCampaign()) {
                factionsChanged = com.vttcaseiro.importer.AzgaarEditor.renameFactions(ui.campaign.getFactions(), before.world(), after.world());
                if (factionsChanged > 0) {
                    ui.pushCampaign();
                    if (ui.campaignView != null && ui.campaignView.isShowing()) ui.campaignView.reload(ui.campaign);
                }
            }
            ui.logEntries.add(LogEntry.system("Mundo " + sw.getName() + " atualizado: " + scenes + (scenes == 1 ? " cena" : " cenas")
                    + (redraw ? " redesenhada" + (scenes == 1 ? "" : "s") : "") + ", " + pins + " pins/rótulos renomeados"
                    + (factionsChanged > 0 ? ", " + factionsChanged + " facções" : "") + "."));
        });
    }

    /**
     * Mexe numa cena guardada pelo nome: se for a aberta agora, muda ao vivo (e manda pra todos); senao abre o
     * arquivo, muda e grava. false = a cena nao existe mais (apagada ou renomeada).
     */
    private boolean updateSavedScene(String name, IoConsumer<SceneModel> change) throws IOException {
        if (name == null || !ui.mesaService.listMaps().contains(name)) return false;
        if (name.equals(ui.currentMapName)) {
            SceneModel scene = ui.sceneService.getScene();
            change.accept(scene);
            if (ui.savesHere()) ui.mesaService.saveMap(scene, name);
            ui.sceneService.replaceScene(scene);
            ui.networkService.sendSceneOpen(scene, name);
            return true;
        }
        SceneModel scene = ui.mesaService.loadMap(name);
        change.accept(scene);
        ui.mesaService.saveMap(scene, name);
        return true;
    }

    private void regionDialog(com.vttcaseiro.model.SavedWorld sw, com.vttcaseiro.importer.AzgaarJson.Result r) {
        com.vttcaseiro.importer.AzgaarMap.World w = r.world();
        ComboBox<String> placeBox = new ComboBox<>();
        placeBox.setEditable(true);
        placeBox.setPrefWidth(280);
        List<com.vttcaseiro.importer.AzgaarMap.Burg> list = new ArrayList<>(w.burgs());
        list.sort(java.util.Comparator.comparing(com.vttcaseiro.importer.AzgaarMap.Burg::capital)
                .thenComparingDouble(com.vttcaseiro.importer.AzgaarMap.Burg::population).reversed());
        for (var b : list) placeBox.getItems().add(b.name());
        for (var m : w.markers()) {
            String t = com.vttcaseiro.importer.AzgaarMap.markerTitle(m) + " (marcador)";
            if (!placeBox.getItems().contains(t)) placeBox.getItems().add(t);
        }
        if (!placeBox.getItems().isEmpty()) placeBox.getSelectionModel().select(0);
        javafx.scene.control.Spinner<Integer> radius = new javafx.scene.control.Spinner<>(1, 5000, 25, 5);
        radius.setEditable(true);
        Label unit = new Label("de raio (" + w.distanceUnit() + ")");
        ComboBox<com.vttcaseiro.importer.AzgaarRender.Style> styleBox = new ComboBox<>(FXCollections.observableArrayList(
                com.vttcaseiro.importer.AzgaarRender.Style.available(r.geometry())));
        styleBox.getSelectionModel().select(0);
        boolean canDraw = r.geometry() != null;
        CheckBox regionLabels = new CheckBox("Nomes como rótulos da mesa");
        regionLabels.setSelected(sw.isLabelsAsPins());
        regionLabels.setTooltip(new Tooltip("O desenho sai sem nomes; cada nome vira um rótulo que dá pra mover, editar ou esconder."));
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
        d.initOwner(ui.stage);
        d.setTitle("Região de " + sw.getName());
        d.setHeaderText(canDraw ? "A região em volta de um lugar vira cena nova, desenhada de perto, com os pins de lá."
                : "A região em volta de um lugar vira cena nova, recortada da imagem do mundo, com os pins de lá.");
        javafx.scene.layout.GridPane g = new javafx.scene.layout.GridPane();
        g.setHgap(8);
        g.setVgap(8);
        g.addRow(0, new Label("Em volta de"), placeBox);
        g.addRow(1, new Label("Tamanho"), new HBox(6, radius, unit));
        if (canDraw) {
            g.addRow(2, new Label("Desenho"), styleBox);
            g.add(regionLabels, 1, 3);
        }
        d.getDialogPane().setContent(g);
        d.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        if (d.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return;
        String place = placeBox.getEditor().getText() == null ? "" : placeBox.getEditor().getText().strip();
        double cx = 0, cy = 0;
        boolean found = false;
        for (var b : w.burgs()) if (b.name().equals(place)) { cx = b.x(); cy = b.y(); found = true; break; }
        if (!found) {
            for (var m : w.markers()) {
                if ((com.vttcaseiro.importer.AzgaarMap.markerTitle(m) + " (marcador)").equals(place)) { cx = m.x(); cy = m.y(); found = true; break; }
            }
        }
        if (!found) {
            ui.showError("Não achei \"" + place + "\" nesse mundo. Escolha um lugar da lista.");
            return;
        }
        Optional<String> name = ui.askSceneName(place.replace(" (marcador)", "") + " (região)");
        if (name.isEmpty()) return;
        double perPixel = w.distanceScale() > 0 ? w.distanceScale() : 3;
        double[] rect = com.vttcaseiro.importer.AzgaarRegion.square(cx, cy, radius.getValue() / perPixel, w.width(), w.height());
        com.vttcaseiro.importer.AzgaarRender.Style style = styleBox.getValue();
        int r2 = radius.getValue();
        boolean labels = canDraw && regionLabels.isSelected();
        int[] size = com.vttcaseiro.importer.AzgaarRender.outSize(rect[2], rect[3], com.vttcaseiro.importer.AzgaarRegion.OUT_SIDE);
        inBackground(canDraw ? "Desenhando a região" : "Recortando a região", () -> {
            byte[] png;
            if (canDraw) {
                png = com.vttcaseiro.importer.AzgaarRender.png(w, r.geometry(), rect[0], rect[1], rect[2], rect[3], size[0], size[1], style, !labels);
            } else {
                png = com.vttcaseiro.importer.AzgaarRegion.crop(ui.imageAssetService.readBytes(sw.getImageAssetId()),
                        w.width(), w.height(), rect).png();
            }
            return com.vttcaseiro.importer.MapImageFit.fit(png, "regiao.png");
        }, img -> {
            SceneModel scene = new SceneModel();
            scene.setBackgroundImageAssetId(ui.mesaRepository.getImageAssetStore().store(img.bytes(), "regiao" + img.extension()));
            scene.getGrid().setVisible(false);
            double mapPxPerImagePx = rect[2] / img.width();
            scene.getGrid().setFeetPerCell(Math.max(1, Math.round(scene.getGrid().getCellSize() * mapPxPerImagePx * w.feetPerPixel())));
            List<com.vttcaseiro.model.MapPin> pins = new ArrayList<>();
            if (labels) {
                pins.addAll(com.vttcaseiro.importer.AzgaarEditor.labelPins(w, r.geometry(), rect[0], rect[1], rect[2], rect[3],
                        size[0], size[1], img.width()));
            }
            pins.addAll(w.pinsIn(rect[0], rect[1], rect[2], rect[3], img.width(), img.height(), labels ? 0 : 80, true));
            scene.setPins(pins);
            ui.createImportedScene(scene, name.get(), null, null);
            if (canDraw) {
                com.vttcaseiro.model.SavedWorld.Region reg = new com.vttcaseiro.model.SavedWorld.Region();
                reg.sceneName = name.get();
                reg.x = rect[0];
                reg.y = rect[1];
                reg.w = rect[2];
                reg.h = rect[3];
                reg.style = style.name();
                reg.labelsAsPins = labels;
                sw.getRegions().add(reg);
                saveWorld(sw);
            }
            ui.logEntries.add(LogEntry.system("Região de " + sw.getName() + " aberta: " + (2 * r2) + " " + w.distanceUnit()
                    + " de lado, " + scene.getPins().size() + " pins."));
        });
    }

}
