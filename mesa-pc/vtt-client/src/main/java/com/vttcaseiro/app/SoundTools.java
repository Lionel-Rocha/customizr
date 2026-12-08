package com.vttcaseiro.app;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Tooltip;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.Tab;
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

/**
 * Som da mesa: tocar audio, sons presos no mapa, lista de musicas e a aba Som.
 * Separado do Main pra ele ficar menor; o resto da tela e acessado por {@code ui}.
 */
final class SoundTools {
    private final Main ui;

    SoundTools(Main ui) {
        this.ui = ui;
        super();
    }

    // ---------------- Som da mesa ----------------

    /** Toca/para conforme a ordem: arquivo local (quem hospeda) ou o link de quem hospeda. */
    void playAudio(com.vttcaseiro.model.AudioCommand cmd) {
        if (cmd.isStop()) {
            ui.soundPlayer.apply(cmd, null);
            return;
        }
        resolveAudioUri(cmd.getAssetId(), cmd.getName(), uri -> { if (uri != null) ui.soundPlayer.apply(cmd, uri); });
    }

    /**
     * Endereco do arquivo de um som desta mesa: o local, ou baixa uma vez de quem hospeda (fica de cache) e entrega
     * depois, na thread da tela. null (com aviso no registro) = nao tem.
     */
    private void resolveAudioUri(String assetId, String name, java.util.function.Consumer<String> then) {
        String uri = null;
        try {
            if (ui.audioStore != null && ui.audioStore.exists(assetId)) {
                uri = ui.audioStore.path(assetId).toUri().toString();
            } else if (ui.networkService.remoteAudioBase() != null && ui.audioStore != null
                    && com.vttcaseiro.library.AudioAssetStore.isValidId(assetId)) {
                java.nio.file.Path target = ui.audioStore.path(assetId);
                Thread t = new Thread(() -> {
                    try {
                        ui.networkService.downloadAudio(assetId, target);
                        Platform.runLater(() -> then.accept(target.toUri().toString()));
                    } catch (IOException ex) {
                        Platform.runLater(() -> {
                            ui.logEntries.add(LogEntry.system("Som \"" + name
                                    + "\" não baixou de quem hospeda (porta do jogo + 1 liberada?): " + ex.getMessage()));
                            then.accept(null);
                        });
                    }
                }, "baixar-som");
                t.setDaemon(true);
                t.start();
                return;
            }
        } catch (IOException ignored) {
            uri = null;
        }
        if (uri == null) ui.logEntries.add(LogEntry.system("Som \"" + name + "\" não disponível nesta maquina."));
        then.accept(uri);
    }

    // ---------------- sons presos no mapa (fogueira, cachoeira...)

    private final MapSoundMixer mapSounds = new MapSoundMixer(this::resolveAudioUri);
    private javafx.animation.Timeline mapSoundTimer;

    /** De 4 em 4 vezes por segundo: o volume de cada som do mapa segue o token (ou a tela) desta pessoa. */
    void startMapSounds() {
        if (mapSoundTimer != null) return;
        mapSoundTimer = new javafx.animation.Timeline(new javafx.animation.KeyFrame(javafx.util.Duration.millis(250), e -> {
            try {
                if (ui.mapView == null || ui.audioStore == null) {
                    mapSounds.stopAll();
                    return;
                }
                List<com.vttcaseiro.model.MapSound> here = ui.mapView.soundsHere();
                if (here.isEmpty()) {
                    mapSounds.update(here, s -> 0, 0);
                    return;
                }
                List<double[]> ears = ui.mapView.listenerPoints();
                List<com.vttcaseiro.model.Wall> walls = ui.mapView.wallsHere();
                double ppf = ui.mapView.pxPerFoot();
                double master = ui.soundPlayer.isMuted() ? 0 : ui.soundPlayer.volume(com.vttcaseiro.model.AudioCommand.AMBIENT);
                mapSounds.update(here, s -> com.vttcaseiro.service.SoundReach.gain(s, ears, walls, ppf), master);
            } catch (RuntimeException ex) {
                ErrorLog.problem("Sons do mapa", ex);
            }
        }));
        mapSoundTimer.setCycleCount(javafx.animation.Animation.INDEFINITE);
        mapSoundTimer.play();
    }

    /** Novo (ou editar) som no mapa: nome, som da biblioteca, raio, volume e se a parede abafa. */
    boolean soundDialog(com.vttcaseiro.model.MapSound snd, boolean isNew) {
        List<com.vttcaseiro.model.SoundEntry> sounds = new ArrayList<>();
        try {
            if (ui.soundIndex != null) sounds.addAll(ui.soundIndex.load());
        } catch (RuntimeException ignored) {
            // biblioteca estragada: fica sem lista
        }
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle(isNew ? "Novo som no mapa" : "Som: " + snd.getName());
        dialog.setHeaderText("Toca em loop pra quem chegar perto: cheio em cima, sumindo no fim do raio.");
        TextField name = new TextField(isNew ? "" : snd.getName());
        name.setPromptText("ex.: Fogueira, Cachoeira, Forja");
        ComboBox<String> sound = new ComboBox<>();
        int sel = -1;
        for (int i = 0; i < sounds.size(); i++) {
            sound.getItems().add(sounds.get(i).getName());
            if (sounds.get(i).getId().equals(snd.getSoundId())) sel = i;
        }
        if (snd.getSoundId() != null && sel < 0) {
            sound.getItems().add(snd.getSoundName().isBlank() ? "(som que saiu da biblioteca)" : snd.getSoundName());
            sel = sound.getItems().size() - 1;
        }
        if (sel >= 0) sound.getSelectionModel().select(sel);
        sound.setPromptText(sounds.isEmpty() ? "(a biblioteca de sons está vazia)" : "(escolher)");
        sound.setOnAction(e -> {
            int i = sound.getSelectionModel().getSelectedIndex();
            if (i >= 0 && i < sounds.size() && name.getText().isBlank()) name.setText(sounds.get(i).getName());
        });
        javafx.scene.control.Spinner<Integer> radius = new javafx.scene.control.Spinner<>(5,
                com.vttcaseiro.model.MapSound.MAX_FEET, snd.getRadiusFeet(), 5);
        radius.setEditable(true);
        javafx.scene.control.Slider volume = new javafx.scene.control.Slider(0, 100, snd.getVolume() * 100);
        volume.setShowTickLabels(true);
        volume.setMajorTickUnit(25);
        CheckBox muffled = new CheckBox("Parede no meio abafa (desligue pra sino, trovão)");
        muffled.setSelected(snd.isMuffled());
        Label hint = new Label("Os sons vêm da biblioteca (aba Som, \"Adicionar\"). Cada um ouve pela distância do próprio "
                + "token; o mestre, pelo token selecionado ou pelo meio da tela. O volume de \"Ambiente\" de cada um vale aqui.");
        hint.setWrapText(true);
        hint.setMaxWidth(380);
        hint.getStyleClass().add("label-muted");
        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        grid.addRow(0, new Label("Som"), sound);
        grid.addRow(1, new Label("Nome"), name);
        grid.addRow(2, new Label("Raio (pés)"), radius);
        grid.addRow(3, new Label("Volume"), volume);
        grid.add(muffled, 0, 4, 2, 1);
        grid.add(hint, 0, 5, 2, 1);
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        if (dialog.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return false;
        int i = sound.getSelectionModel().getSelectedIndex();
        if (i >= 0 && i < sounds.size()) snd.setSound(sounds.get(i).getId(), sounds.get(i).getName());
        if (snd.getSoundId() == null) {
            ui.showError("Escolha um som da biblioteca (aba Som > Adicionar).");
            return false;
        }
        radius.increment(0);
        snd.setName(name.getText().isBlank() ? snd.getSoundName() : name.getText());
        snd.setRadiusFeet(radius.getValue());
        snd.setVolume(volume.getValue() / 100);
        snd.setMuffled(muffled.isSelected());
        return true;
    }

    // ---------------- lista de musicas (uma atras da outra)

    final List<com.vttcaseiro.model.SoundEntry> playlist = new ArrayList<>();
    private int playlistIndex;
    private boolean playlistWired;

    private HBox playlistRow(Button play, CheckBox shuffle) {
        play.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(play, Priority.ALWAYS);
        shuffle.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(8, play, shuffle);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    /** Comeca a lista: toca a primeira; quando cada uma acaba (no programa do mestre), manda a proxima pra todos. */
    void startPlaylist(List<com.vttcaseiro.model.SoundEntry> tracks, boolean shuffle) {
        if (tracks.isEmpty()) {
            ui.showError("Nenhum som na biblioteca ainda.");
            return;
        }
        if (!playlistWired) {
            playlistWired = true;
            ui.soundPlayer.setOnTrackEnd(ch -> Platform.runLater(() -> {
                if (com.vttcaseiro.model.AudioCommand.MUSIC.equals(ch) && !playlist.isEmpty()) playNextInPlaylist();
            }));
        }
        playlist.clear();
        playlist.addAll(tracks);
        if (shuffle) java.util.Collections.shuffle(playlist);
        playlistIndex = -1;
        playNextInPlaylist();
        ui.logEntries.add(LogEntry.system("Lista de músicas: " + playlist.size() + " faixa(s)" + (shuffle ? ", em ordem aleatória" : "") + "."));
    }

    private void playNextInPlaylist() {
        if (playlist.isEmpty()) return;
        playlistIndex = (playlistIndex + 1) % playlist.size(); // acabou a lista: volta pra primeira
        com.vttcaseiro.model.SoundEntry se = playlist.get(playlistIndex);
        ui.gmAudio(com.vttcaseiro.model.AudioCommand.playOnce(com.vttcaseiro.model.AudioCommand.MUSIC, se.getId(), se.getName()));
    }

    // ---------------- Mesa de efeitos (Shift+1 a Shift+9) ----------------

    private final List<Button> boardButtons = new ArrayList<>();

    /** Toca o efeito da posicao (0 a 8) pra todos. false = vazia ou nao e o mestre. */
    boolean playBoardSlot(int slot) {
        if (!ui.networkService.isGm() || ui.mesaRepository == null || ui.soundIndex == null) return false;
        if (slot < 0 || slot >= com.vttcaseiro.library.SoundBoard.SLOTS) return false;
        String id = com.vttcaseiro.library.SoundBoard.load(ui.mesaRepository.getRoot()).get(slot);
        if (id == null) return false;
        com.vttcaseiro.model.SoundEntry se = ui.soundIndex.load().stream().filter(x -> id.equals(x.getId())).findFirst().orElse(null);
        if (se == null) return false;
        ui.gmAudio(com.vttcaseiro.model.AudioCommand.play(com.vttcaseiro.model.AudioCommand.SFX, se.getId(), se.getName()));
        return true;
    }

    private void refreshBoard() {
        if (ui.mesaRepository == null || ui.soundIndex == null) return;
        List<String> slots = com.vttcaseiro.library.SoundBoard.load(ui.mesaRepository.getRoot());
        List<com.vttcaseiro.model.SoundEntry> all = ui.soundIndex.load();
        for (int i = 0; i < boardButtons.size(); i++) {
            String id = slots.get(i);
            String name = id == null ? null : all.stream().filter(x -> id.equals(x.getId()))
                    .map(com.vttcaseiro.model.SoundEntry::getName).findFirst().orElse(null);
            Button b = boardButtons.get(i);
            b.setText((i + 1) + "  " + (name == null ? "(vazio)" : name));
            b.setDisable(false);
            b.setOpacity(name == null ? 0.6 : 1);
        }
    }

    private void setBoardSlot(int slot, String soundId) {
        List<String> slots = com.vttcaseiro.library.SoundBoard.load(ui.mesaRepository.getRoot());
        slots.set(slot, soundId);
        try {
            com.vttcaseiro.library.SoundBoard.save(ui.mesaRepository.getRoot(), slots);
        } catch (IOException ex) {
            ui.showError("Não deu pra salvar a mesa de efeitos: " + ex.getMessage());
        }
        refreshBoard();
    }

    private VBox buildSoundBoard(ListView<com.vttcaseiro.model.SoundEntry> library) {
        boardButtons.clear();
        for (int i = 0; i < com.vttcaseiro.library.SoundBoard.SLOTS; i++) {
            int slot = i;
            Button b = new Button();
            b.setMaxWidth(Double.MAX_VALUE);
            b.setTextOverrun(javafx.scene.control.OverrunStyle.ELLIPSIS);
            b.setTooltip(new Tooltip("Clique ou Shift+" + (i + 1) + " no mapa: toca pra todos, uma vez. "
                    + "Botão direito: pôr o som escolhido na lista aqui, ou esvaziar."));
            b.setOnAction(e -> {
                if (!playBoardSlot(slot)) {
                    com.vttcaseiro.model.SoundEntry se = library.getSelectionModel().getSelectedItem();
                    if (se != null) setBoardSlot(slot, se.getId());
                    else ui.showError("Escolha um som na lista acima e clique aqui (ou botão direito > Pôr o escolhido aqui).");
                }
            });
            javafx.scene.control.MenuItem put = new javafx.scene.control.MenuItem("Pôr o escolhido da lista aqui");
            put.setOnAction(e -> {
                com.vttcaseiro.model.SoundEntry se = library.getSelectionModel().getSelectedItem();
                if (se == null) ui.showError("Escolha um som na lista acima primeiro.");
                else setBoardSlot(slot, se.getId());
            });
            javafx.scene.control.MenuItem clear = new javafx.scene.control.MenuItem("Esvaziar");
            clear.setOnAction(e -> setBoardSlot(slot, null));
            b.setContextMenu(new javafx.scene.control.ContextMenu(put, clear));
            boardButtons.add(b);
        }
        refreshBoard();
        Label hint = new Label("Efeitos na hora (porta, grito, trovão): clique ou Shift+1 a Shift+9 com o mapa em foco. "
                + "Botão vazio: clique com um som escolhido na lista pra guardá-lo ali.");
        hint.getStyleClass().add("label-muted");
        hint.setWrapText(true);
        return new VBox(6, ui.sectionLabel("Mesa de efeitos"), ui.buttonGrid(3, boardButtons.toArray(Button[]::new)), hint);
    }

    Tab buildSoundTab() {
        VBox box = new VBox(8);
        box.setPadding(new Insets(12));
        // --- mestre: biblioteca e controles ---
        ListView<com.vttcaseiro.model.SoundEntry> library = new ListView<>();
        library.setPrefHeight(170);
        library.setPlaceholder(ui.emptyHint("Nenhum som ainda.\nUse + pra trazer mp3, ogg ou wav."));
        Runnable reload = () -> library.getItems().setAll(ui.soundIndex.load());
        reload.run();
        Button add = new Button("Adicionar sons...", com.vttcaseiro.view.Icons.icon("add", 14));
        add.setOnAction(e -> {
            javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
            chooser.setTitle("Escolher músicas/sons");
            chooser.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter(
                    "Áudio", "*.mp3", "*.ogg", "*.wav", "*.m4a", "*.aac", "*.webm"));
            List<java.io.File> files = chooser.showOpenMultipleDialog(ui.stage);
            if (files == null || ui.audioStore == null) return;
            List<com.vttcaseiro.model.SoundEntry> all = ui.soundIndex.load();
            for (java.io.File f : files) {
                try {
                    String id = ui.audioStore.importFile(f.toPath());
                    all.removeIf(x -> id.equals(x.getId()));
                    all.add(new com.vttcaseiro.model.SoundEntry(id, f.getName().replaceAll("\\.[^.]+$", "")));
                } catch (IOException ex) {
                    ui.showError(f.getName() + ": " + ex.getMessage());
                }
            }
            ui.soundIndex.save(all);
            reload.run();
            refreshBoard();
        });
        library.getSelectionModel().setSelectionMode(javafx.scene.control.SelectionMode.MULTIPLE);
        Button playlistButton = new Button("Tocar em sequência", com.vttcaseiro.view.Icons.icon("next", 14));
        playlistButton.setTooltip(new Tooltip("Toca as músicas escolhidas (Ctrl+clique pra escolher várias; nenhuma ou "
                + "uma = a lista toda) uma atrás da outra, como música, pra todos. Parar música encerra a lista."));
        CheckBox shuffleBox = new CheckBox("Aleatório");
        playlistButton.setOnAction(e -> {
            List<com.vttcaseiro.model.SoundEntry> chosen = new ArrayList<>(library.getSelectionModel().getSelectedItems());
            if (chosen.size() < 2) chosen = new ArrayList<>(library.getItems());
            startPlaylist(chosen, shuffleBox.isSelected());
        });
        Button music = new Button("Música", com.vttcaseiro.view.Icons.icon("sound", 14));
        music.setTooltip(new Tooltip("Toca o escolhido como música (em loop, pra todos)"));
        Button ambient = new Button("Ambiente");
        ambient.setTooltip(new Tooltip("Toca o escolhido como som ambiente (em loop, junto com a música)"));
        Button sfx = new Button("Efeito");
        sfx.setTooltip(new Tooltip("Toca o escolhido uma vez (porta, trovão, grito)"));
        for (Button b : List.of(music, ambient, sfx)) {
            b.setOnAction(e -> {
                com.vttcaseiro.model.SoundEntry se = library.getSelectionModel().getSelectedItem();
                if (se == null) return;
                String ch = b == music ? com.vttcaseiro.model.AudioCommand.MUSIC
                        : b == ambient ? com.vttcaseiro.model.AudioCommand.AMBIENT : com.vttcaseiro.model.AudioCommand.SFX;
                ui.gmAudio(com.vttcaseiro.model.AudioCommand.play(ch, se.getId(), se.getName()));
            });
        }
        Button stopMusic = new Button("Parar música");
        stopMusic.setOnAction(e -> {
            playlist.clear(); // parar a musica encerra a lista
            ui.gmAudio(com.vttcaseiro.model.AudioCommand.stop(com.vttcaseiro.model.AudioCommand.MUSIC));
        });
        Button stopAmbient = new Button("Parar ambiente");
        stopAmbient.setOnAction(e -> ui.gmAudio(com.vttcaseiro.model.AudioCommand.stop(com.vttcaseiro.model.AudioCommand.AMBIENT)));
        Button remove = new Button("Tirar o escolhido da lista", com.vttcaseiro.view.Icons.icon("trash", 14));
        remove.setOnAction(e -> {
            com.vttcaseiro.model.SoundEntry se = library.getSelectionModel().getSelectedItem();
            if (se == null) return;
            List<com.vttcaseiro.model.SoundEntry> all = ui.soundIndex.load();
            all.removeIf(x -> se.getId().equals(x.getId()));
            ui.soundIndex.save(all);
            reload.run();
            refreshBoard();
        });
        Label hint = new Label("Música e ambiente ficam em loop e tocam pra todos (quem entra depois também ouve). "
                + "Quem joga pelo programa ou pelo navegador baixa o som do seu computador.");
        hint.getStyleClass().add("label-muted");
        hint.setWrapText(true);
        Label playAs = new Label("Tocar o escolhido como");
        playAs.getStyleClass().add("label-muted");
        VBox gmBox = new VBox(8, ui.sectionHeader("Sons da mesa", ui.iconize(add), ui.iconize(remove)), library, playAs,
                ui.buttonGrid(3, music, ambient, sfx), ui.buttonGrid(stopMusic, stopAmbient), playlistRow(playlistButton, shuffleBox), hint,
                buildSoundBoard(library));
        gmBox.getStyleClass().add("panel-section");
        Runnable gmOnly = () -> {
            boolean gm = ui.networkService.isGm();
            gmBox.setVisible(gm);
            gmBox.setManaged(gm);
        };
        ui.networkService.statusProperty().addListener((o, a, b) -> Platform.runLater(gmOnly));
        gmOnly.run();
        // --- todos: tocando agora, volume, dados animados ---
        Label playing = new Label();
        playing.setWrapText(true);
        playing.setStyle("-fx-text-fill: -c-accent-text;");
        Runnable refreshPlaying = () -> {
            String m = ui.soundPlayer.nowPlaying(com.vttcaseiro.model.AudioCommand.MUSIC);
            String a = ui.soundPlayer.nowPlaying(com.vttcaseiro.model.AudioCommand.AMBIENT);
            playing.setText("Música: " + (m == null ? "--" : m) + "\nAmbiente: " + (a == null ? "--" : a));
        };
        ui.soundPlayer.setOnChange(() -> Platform.runLater(refreshPlaying));
        refreshPlaying.run();
        VBox volumes = new VBox(4);
        for (String[] ch : new String[][]{{com.vttcaseiro.model.AudioCommand.MUSIC, "Música"},
                {com.vttcaseiro.model.AudioCommand.AMBIENT, "Ambiente"}, {com.vttcaseiro.model.AudioCommand.SFX, "Efeitos"}}) {
            javafx.scene.control.Slider slider = new javafx.scene.control.Slider(0, 1, ui.soundPlayer.volume(ch[0]));
            slider.setPrefWidth(200);
            slider.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(slider, Priority.ALWAYS);
            slider.valueProperty().addListener((o, a, v) -> ui.soundPlayer.setVolume(ch[0], v.doubleValue()));
            Label l = new Label(ch[1]);
            l.setMinWidth(70);
            volumes.getChildren().add(new HBox(8, l, slider));
        }
        CheckBox mute = new CheckBox("Silenciar tudo");
        mute.setOnAction(e -> ui.soundPlayer.setMuted(mute.isSelected()));
        CheckBox dice = new CheckBox("Dados animados");
        dice.setSelected(AppSettings.getBool("dice.animated", true));
        dice.setOnAction(e -> AppSettings.setBool("dice.animated", dice.isSelected()));
        box.getChildren().addAll(gmBox, ui.sectionLabel("Tocando agora"), playing, ui.sectionLabel("Volume (só nesta máquina)"),
                volumes, mute, ui.sectionLabel("Dados (só nesta máquina)"), dice, ui.buildDiceOptions());
        return new Tab("Som", ui.wrapInScroll(box));
    }

}
