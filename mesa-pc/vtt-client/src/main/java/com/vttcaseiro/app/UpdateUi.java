package com.vttcaseiro.app;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Tooltip;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Aviso de versao nova: checa, mostra o que mudou e reinicia na versao baixada.
 * Separado do Main pra ele ficar menor; o resto da tela e acessado por {@code ui}.
 */
final class UpdateUi {
    private final Main ui;

    UpdateUi(Main ui) {
        this.ui = ui;
        super();
    }

    // ---------------- aviso de versao nova

    /** No maximo uma pergunta ao GitHub a cada 6 h (e so se a pessoa nao desligou o aviso). */
    static final long UPDATE_CHECK_EVERY_MS = 6L * 60 * 60 * 1000;

    void checkForUpdate(Button button) {
        Optional<String> myVersion = Updater.localVersion();
        Thread keep = new Thread(() -> {
            BookContent.keepCopy();
            if (myVersion.isPresent()) Updater.cleanUp(Updater.folder());
        }, "conteudo");
        keep.setDaemon(true);
        keep.start();
        if (!AppSettings.getBool("atualizacao.avisar", true)) return;
        String last = AppSettings.getString("atualizacao.ultima", "0");
        long lastMs;
        try {
            lastMs = Long.parseLong(last);
        } catch (NumberFormatException ex) {
            lastMs = 0;
        }
        String known = AppSettings.getString("atualizacao.nova", "");
        Optional<UpdateCheck.Version> mine = UpdateCheck.local();
        if (mine.isEmpty()) return; // rodando do codigo: nao ha versao pra comparar
        String release = AppSettings.getString("atualizacao.release", "");
        if (myVersion.isPresent() && release.matches("1\\.0\\.\\d{1,9}")) {
            // ja sabia de um instalador publicado: vale ele, e nao o ultimo commit
            if (Updater.build(release) > Updater.build(myVersion.get())) showReleaseButton(button, myVersion.get(), release);
        } else if (!known.isEmpty() && !known.startsWith(mine.get().commit())) {
            // ja sabia de uma nova (de uma pergunta recente): mostra sem perguntar de novo
            showUpdateButton(button, known);
        }
        if (System.currentTimeMillis() - lastMs < UPDATE_CHECK_EVERY_MS) return;
        Thread t = new Thread(() -> {
            // instalador publicado? so se nao houver nenhum vale o aviso de "tem mudanca nova no codigo"
            Optional<Updater.Answer> answer = myVersion.isPresent() ? Updater.ask() : Optional.empty();
            if (answer.isPresent() && answer.get().published()) {
                String version = answer.get().newest().orElseThrow().version();
                Platform.runLater(() -> {
                    AppSettings.setString("atualizacao.ultima", String.valueOf(System.currentTimeMillis()));
                    AppSettings.setString("atualizacao.nova", "");
                    AppSettings.setString("atualizacao.release", version);
                    if (Updater.newer(myVersion.get(), answer.get()).isPresent()) showReleaseButton(button, myVersion.get(), version);
                });
                return;
            }
            Optional<UpdateCheck.Version> newer = UpdateCheck.check();
            Platform.runLater(() -> {
                AppSettings.setString("atualizacao.ultima", String.valueOf(System.currentTimeMillis()));
                if (newer.isPresent()) {
                    String info = newer.get().commit() + "|" + newer.get().date() + "|" + newer.get().message();
                    AppSettings.setString("atualizacao.nova", info);
                    showUpdateButton(button, info);
                } else {
                    AppSettings.setString("atualizacao.nova", "");
                }
            });
        }, "aviso-versao");
        t.setDaemon(true);
        t.start();
    }

    /** Botao "Atualizar": ha um instalador publicado mais novo que este programa. */
    private void showReleaseButton(Button button, String mine, String version) {
        button.setText("Atualizar");
        button.setTooltip(new Tooltip("Saiu o Customizr " + version + " (o seu é o " + mine + "): baixa e instala por aqui"));
        button.setVisible(true);
        button.setManaged(true);
        button.setOnAction(e -> {
            button.setDisable(true);
            ui.azgaarUi.inBackground("Vendo a versão nova", () -> {
                try {
                    return Updater.ask().flatMap(a -> Updater.newer(mine, a));
                } finally {
                    Platform.runLater(() -> button.setDisable(false));
                }
            }, r -> {
                if (r.isEmpty()) ui.showError("Não deu pra ver a versão nova agora. Confira a internet e tente de novo.");
                else updateDialog(mine, r.get());
            });
        });
    }

    /** O que muda, o download com a porcentagem e, com tudo conferido, a troca do programa. */
    void updateDialog(String mine, Updater.Release release) {
        Optional<java.nio.file.Path> exe = Updater.runningExe();
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
        d.initOwner(ui.stage);
        d.setTitle("Atualizar o Customizr");
        d.setHeaderText("Customizr " + release.version() + " (o seu é o " + mine + ")");
        javafx.scene.control.TextArea notes = new javafx.scene.control.TextArea(
                release.notes().isBlank() ? "Sem notas nesta versão." : release.notes());
        notes.setEditable(false);
        notes.setWrapText(true);
        notes.setPrefRowCount(8);
        boolean online = ui.networkService.isConnected();
        boolean loose = exe.isPresent() && Updater.looseCopy();
        Optional<String> blocked = exe.isPresent() && !loose ? Updater.blockedBy(exe.get()) : Optional.empty();
        Label how = new Label("São " + Math.round(release.size() / 1048576.0) + " MB. Depois de baixar, o programa salva tudo, "
                + "fecha, guarda uma cópia do programa, instala e abre de novo. Suas mesas (fora da pasta do Customizr), fichas e preferências continuam."
                + (online ? "\n\nVocê está numa mesa online: atualizar agora desconecta você"
                + (ui.networkService.isGm() ? " (se a mesa está aberta neste computador, ela fecha pra todos)" : "")
                + ". Todos precisam ficar na mesma versão." : "")
                + (loose ? "\n\nEste Customizr é uma cópia montada numa pasta e não se atualiza sozinho. Monte de novo "
                + "(\"git pull\" e \"criar-launcher.cmd\") ou use o Customizr instalado." : "")
                + blocked.map(b -> "\n\nNÃO DÁ PRA ATUALIZAR AGORA. " + b).orElse("")
                + (exe.isEmpty() ? "\n\nEste programa não está rodando pelo Customizr.exe: use \"Ver no GitHub\"." : ""));
        how.setWrapText(true);
        how.setMinHeight(Region.USE_PREF_SIZE);
        javafx.scene.control.ProgressBar bar = new javafx.scene.control.ProgressBar(0);
        bar.setMaxWidth(Double.MAX_VALUE);
        Label status = new Label();
        status.setWrapText(true);
        status.setMinHeight(Region.USE_PREF_SIZE);
        for (javafx.scene.Node n : List.of(bar, status)) {
            n.setVisible(false);
            n.setManaged(false);
        }
        CheckBox warn = new CheckBox("Avisar quando houver versão nova");
        warn.setSelected(AppSettings.getBool("atualizacao.avisar", true));
        warn.setOnAction(ev -> AppSettings.setBool("atualizacao.avisar", warn.isSelected()));
        VBox box = new VBox(10, notes, how, bar, status, warn);
        box.setPrefWidth(500);
        d.getDialogPane().setContent(box);
        javafx.scene.control.ButtonType install = new javafx.scene.control.ButtonType("Baixar e instalar",
                javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        javafx.scene.control.ButtonType page = new javafx.scene.control.ButtonType("Ver no GitHub",
                javafx.scene.control.ButtonBar.ButtonData.LEFT);
        d.getDialogPane().getButtonTypes().addAll(page, install, javafx.scene.control.ButtonType.CANCEL);
        javafx.scene.Node installButton = d.getDialogPane().lookupButton(install);
        installButton.setDisable(exe.isEmpty() || loose || blocked.isPresent());
        java.util.concurrent.atomic.AtomicBoolean cancelled = new java.util.concurrent.atomic.AtomicBoolean();
        java.nio.file.Path[] ready = {null};
        installButton.addEventFilter(javafx.event.ActionEvent.ACTION, ev -> {
            if (ready[0] != null) return; // baixado e conferido: deixa a janela fechar
            ev.consume();
            installButton.setDisable(true);
            for (javafx.scene.Node n : List.of(bar, status)) {
                n.setVisible(true);
                n.setManaged(true);
            }
            d.getDialogPane().getScene().getWindow().sizeToScene();
            status.setText("Baixando...");
            java.util.concurrent.atomic.AtomicInteger shown = new java.util.concurrent.atomic.AtomicInteger(-1);
            Thread t = new Thread(() -> {
                try {
                    java.nio.file.Path file = Updater.download(release, Updater.folder(), p -> {
                        int percent = (int) (p * 100);
                        if (shown.getAndSet(percent) == percent) return; // so quando a porcentagem muda
                        Platform.runLater(() -> {
                            bar.setProgress(p);
                            status.setText("Baixando... " + percent + "%");
                        });
                    }, cancelled::get);
                    Platform.runLater(() -> {
                        if (cancelled.get()) return;
                        ready[0] = file;
                        status.setText("Baixado e conferido. Instalando...");
                        installButton.setDisable(false);
                        ((Button) installButton).fire();
                    });
                } catch (IOException | RuntimeException ex) {
                    Platform.runLater(() -> {
                        if (cancelled.get()) return;
                        bar.setProgress(0);
                        status.setText("Não deu pra baixar: " + ex.getMessage() + ". Nada foi mudado; dá pra tentar de novo.");
                        installButton.setDisable(false);
                        d.getDialogPane().getScene().getWindow().sizeToScene();
                    });
                }
            }, "atualizacao");
            t.setDaemon(true);
            t.start();
        });
        Optional<javafx.scene.control.ButtonType> result = d.showAndWait();
        cancelled.set(true);
        if (result.isPresent() && result.get() == page) {
            ui.getHostServices().showDocument(release.page());
        } else if (result.isPresent() && result.get() == install && ready[0] != null && exe.isPresent()) {
            restartInto(ready[0], release.version(), exe.get());
        }
    }

    /** Salva tudo (como ao fechar), deixa a instalacao esperando e fecha o programa. */
    private void restartInto(java.nio.file.Path installer, String version, java.nio.file.Path exe) {
        Optional<String> blocked = Updater.blockedBy(exe); // de novo: pode ter mudado durante o download
        if (blocked.isPresent()) {
            ui.showError(blocked.get());
            return;
        }
        try {
            javafx.stage.WindowEvent close = new javafx.stage.WindowEvent(ui.stage, javafx.stage.WindowEvent.WINDOW_CLOSE_REQUEST);
            if (ui.stage.getOnCloseRequest() != null) ui.stage.getOnCloseRequest().handle(close);
            if (close.isConsumed()) return;
            Updater.installAfterExit(installer, version, exe);
        } catch (IOException | RuntimeException ex) {
            ui.showError("Não deu pra começar a instalação: " + ex.getMessage()
                    + ".\nNada foi mudado. Dá pra baixar o instalador à mão no GitHub (Releases).");
            return;
        }
        // se alguma janela ou conexao segurar o programa aberto, fecha mesmo assim (ja esta tudo salvo)
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(5000);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            Runtime.getRuntime().halt(0);
        }, "fechar");
        t.setDaemon(true);
        t.start();
        Platform.exit();
    }

    private void showUpdateButton(Button button, String info) {
        String[] p = info.split("\\|", 3);
        String when = p.length > 1 ? p[1].replace('T', ' ').replaceAll(":\\d\\d([+-].*|Z)$", "") : "";
        String what = p.length > 2 ? p[2] : "";
        button.setTooltip(new Tooltip("Tem versão nova do Customizr (" + when + "): " + what));
        button.setVisible(true);
        button.setManaged(true);
        button.setOnAction(e -> {
            javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
            d.initOwner(ui.stage);
            d.setTitle("Versão nova do Customizr");
            d.setHeaderText("Saiu uma versão nova do programa (" + when + ").");
            Label last = new Label("Última mudança: " + what);
            last.setWrapText(true);
            Label how = new Label("Pra atualizar: instale o Customizr novo por cima (o instalador substitui a versão "
                    + "antiga e não mexe nas mesas). Quem monta o programa: \"git pull\" e depois \"criar-instalador.cmd\". "
                    + "Jogador: peça o instalador novo ao mestre.");
            how.setWrapText(true);
            how.getStyleClass().add("label-muted");
            CheckBox keep = new CheckBox("Avisar quando houver versão nova");
            keep.setSelected(AppSettings.getBool("atualizacao.avisar", true));
            keep.setOnAction(ev -> AppSettings.setBool("atualizacao.avisar", keep.isSelected()));
            VBox box = new VBox(10, last, how, keep);
            box.setPrefWidth(460);
            d.getDialogPane().setContent(box);
            javafx.scene.control.ButtonType history = new javafx.scene.control.ButtonType("Ver o que mudou",
                    javafx.scene.control.ButtonBar.ButtonData.LEFT);
            d.getDialogPane().getButtonTypes().addAll(history, javafx.scene.control.ButtonType.CLOSE);
            d.showAndWait().filter(b -> b == history).ifPresent(b -> ui.getHostServices().showDocument(UpdateCheck.HISTORY_PAGE));
        });
    }

}
