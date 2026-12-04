package com.vttcaseiro.fivetools;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipFile;

/**
 * Janela "Baixar do 5etools": baixa (ou usa uma pasta ja baixada), a pessoa escolhe os livros oficiais e o programa
 * monta o conteudo na pasta dela. So existe na versao completa: o instalador publico nem compila este pacote.
 * <p>
 * Chamada pelo {@code Main} por nome ({@link #show}), pra versao publica funcionar sem ele.
 */
public final class FiveToolsDialog {

    private final Stage stage = new Stage();
    private final Path target;
    private final Runnable onBuilt;
    private final VBox body = new VBox(10);
    private final AtomicBoolean cancel = new AtomicBoolean();

    private FiveToolsDialog(Stage owner, Path target, Runnable onBuilt) {
        this.target = target;
        this.onBuilt = onBuilt;
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle("Baixar do 5etools");
        body.setPadding(new Insets(16));
        body.setPrefWidth(560);
        Scene scene = new Scene(body, 560, 560);
        if (owner != null && owner.getScene() != null) scene.getStylesheets().addAll(owner.getScene().getStylesheets());
        stage.setScene(scene);
        stage.setOnCloseRequest(e -> cancel.set(true));
    }

    /** Abre a janela. {@code target} = pasta onde o conteudo montado fica; {@code onBuilt} roda depois de montar. */
    public static void show(Stage owner, Path target, Runnable onBuilt) {
        FiveToolsDialog d = new FiveToolsDialog(owner, target, onBuilt);
        d.start();
        d.stage.show();
    }

    private void start() {
        body.getChildren().clear();
        Label intro = wrap("Baixa os dados do 5etools (o espelho do código no GitHub, uns 50 MB) e monta o conteúdo "
                + "pronto só com os livros oficiais que você escolher: magias, feats, espécies, antecedentes, itens, "
                + "monstros e classes. Fica só neste computador; depois é só usar \"Carregar conteúdo pronto\".");
        Button download = new Button("Baixar do 5etools agora");
        download.getStyleClass().add("button-primary");
        download.setOnAction(e -> downloadAndPick());
        body.getChildren().addAll(intro, download);
        Path zip = FiveToolsSource.savedZip();
        if (Files.isRegularFile(zip)) {
            Button reuse = new Button("Usar o que já foi baixado (" + when(zip) + ")");
            reuse.setOnAction(e -> openZip(zip));
            body.getChildren().add(reuse);
        }
        Button folder = new Button("Usar uma pasta do 5etools que já tenho...");
        folder.setOnAction(e -> pickFolder());
        body.getChildren().add(folder);
        if (Files.isDirectory(target)) {
            Set<String> last = FiveToolsPack.lastChosen(target);
            Label now = wrap("Montado agora: " + (last.isEmpty() ? "?" : String.join(", ", last)) + ".");
            now.getStyleClass().add("label-muted");
            Button back = new Button("Voltar ao conteúdo que veio com o programa");
            back.getStyleClass().add("button-flat");
            back.setOnAction(e -> {
                try {
                    FiveToolsPack.remove(target);
                    start();
                    status("Pronto: o programa voltou a usar o conteúdo que veio com ele.");
                } catch (IOException ex) {
                    status("Não deu pra apagar a pasta montada: " + ex.getMessage());
                }
            });
            body.getChildren().addAll(now, back);
        }
        Label note = wrap("Só entram livros e aventuras oficiais da lista do 5etools (Wizards e parceiros do D&D Beyond), "
                + "sem Unearthed Arcana nem World of Warcraft. Nada do que você já tem na mesa é trocado: o que "
                + "já existe fica como está.");
        note.getStyleClass().add("label-muted");
        body.getChildren().add(note);
    }

    private void downloadAndPick() {
        body.getChildren().clear();
        Label what = new Label("Baixando do GitHub...");
        ProgressBar bar = new ProgressBar(ProgressBar.INDETERMINATE_PROGRESS);
        bar.setMaxWidth(Double.MAX_VALUE);
        Button stop = new Button("Cancelar");
        stop.setOnAction(e -> cancel.set(true));
        body.getChildren().addAll(what, bar, stop);
        cancel.set(false);
        Path zip = FiveToolsSource.savedZip();
        background(() -> {
            FiveToolsSource.download(zip, bytes -> Platform.runLater(() ->
                    what.setText(String.format(Locale.ROOT, "Baixando do GitHub... %.1f MB", bytes / 1048576.0))), cancel::get);
            Platform.runLater(() -> openZip(zip));
        }, "Não deu pra baixar");
    }

    private void openZip(Path zip) {
        body.getChildren().setAll(new Label("Lendo a lista de livros..."));
        background(() -> {
            ZipFile file = new ZipFile(zip.toFile());
            FiveToolsPack.Data data = FiveToolsSource.zipData(file);
            List<FiveToolsPack.Book> books = FiveToolsPack.officialBooks(data);
            Platform.runLater(() -> pickBooks(data, books, file));
        }, "O arquivo baixado não abriu (apague e baixe de novo)");
    }

    private void pickFolder() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Pasta do 5etools (a pasta data, ou a de cima dela)");
        File dir = chooser.showDialog(stage);
        if (dir == null) return;
        FiveToolsPack.Data data = FiveToolsSource.folderData(dir.toPath());
        if (data == null) {
            status("Essa pasta não tem o books.json do 5etools. Escolha a pasta data (ou a de cima dela).");
            return;
        }
        background(() -> {
            List<FiveToolsPack.Book> books = FiveToolsPack.officialBooks(data);
            Platform.runLater(() -> pickBooks(data, books, null));
        }, "Não deu pra ler a pasta");
    }

    private void pickBooks(FiveToolsPack.Data data, List<FiveToolsPack.Book> books, AutoCloseable toClose) {
        body.getChildren().clear();
        Set<String> marked = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        marked.addAll(FiveToolsPack.lastChosen(target));
        if (marked.isEmpty()) marked.addAll(FiveToolsPack.BOOKS_2024);
        ListView<CheckBox> list = new ListView<>();
        for (FiveToolsPack.Book b : books) {
            CheckBox box = new CheckBox(b.label() + (b.adventure() ? " (aventura)" : ""));
            box.setUserData(b.code());
            box.setSelected(marked.contains(b.code()));
            list.getItems().add(box);
        }
        VBox.setVgrow(list, Priority.ALWAYS);
        TextField filter = new TextField();
        filter.setPromptText("Procurar livro...");
        List<CheckBox> allBoxes = List.copyOf(list.getItems());
        filter.textProperty().addListener((o, a, text) -> list.getItems().setAll(allBoxes.stream()
                .filter(c -> c.getText().toLowerCase(Locale.ROOT).contains(text.toLowerCase(Locale.ROOT))).toList()));
        Button all = new Button("Marcar todos");
        all.setOnAction(e -> allBoxes.forEach(c -> c.setSelected(true)));
        Button only2024 = new Button("Só os de 2024");
        only2024.setOnAction(e -> allBoxes.forEach(c -> c.setSelected(FiveToolsPack.BOOKS_2024.contains((String) c.getUserData()))));
        Button none = new Button("Desmarcar");
        none.setOnAction(e -> allBoxes.forEach(c -> c.setSelected(false)));
        Button build = new Button("Montar o conteúdo");
        build.getStyleClass().add("button-primary");
        build.setOnAction(e -> {
            Set<String> chosen = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            allBoxes.stream().filter(CheckBox::isSelected).forEach(c -> chosen.add((String) c.getUserData()));
            if (chosen.isEmpty()) {
                status("Marque pelo menos um livro.");
                return;
            }
            build(data, chosen, toClose);
        });
        Label hint = wrap(books.size() + " livros e aventuras oficiais. Muitos livros = muitos monstros e magias na mesa "
                + "(cada livro repete o que mudou de uma edição pra outra).");
        hint.getStyleClass().add("label-muted");
        body.getChildren().addAll(new Label("Quais livros?"), filter, list, new HBox(6, all, only2024, none), hint, build);
        stage.setOnHidden(e -> closeQuietly(toClose));
    }

    private void build(FiveToolsPack.Data data, Set<String> chosen, AutoCloseable toClose) {
        body.getChildren().clear();
        Label what = new Label("Montando...");
        ProgressBar bar = new ProgressBar(ProgressBar.INDETERMINATE_PROGRESS);
        bar.setMaxWidth(Double.MAX_VALUE);
        body.getChildren().addAll(what, bar);
        background(() -> {
            FiveToolsPack.Summary s = FiveToolsPack.build(data, chosen, target, step -> Platform.runLater(() -> what.setText(step)));
            closeQuietly(toClose);
            Platform.runLater(() -> {
                body.getChildren().clear();
                Button close = new Button("Fechar");
                close.getStyleClass().add("button-primary");
                close.setOnAction(e -> stage.close());
                body.getChildren().addAll(wrap("Pronto! Entrou: " + s.text() + "."),
                        wrap("O conteúdo pronto agora vem destes livros. Ele já foi carregado nesta mesa; nas outras, "
                                + "use \"Carregar conteúdo pronto\"."), close);
                onBuilt.run();
            });
        }, "Não deu pra montar o conteúdo (o que já existia ficou como estava)");
    }

    private interface Work {
        void run() throws Exception;
    }

    private void background(Work work, String failure) {
        Thread t = new Thread(() -> {
            try {
                work.run();
            } catch (Exception | OutOfMemoryError ex) {
                String why = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
                Platform.runLater(() -> {
                    start();
                    status(failure + ": " + why);
                });
            }
        }, "5etools");
        t.setDaemon(true);
        t.start();
    }

    private void status(String text) {
        Label l = wrap(text);
        l.setStyle("-fx-font-weight: bold;");
        body.getChildren().add(0, l);
    }

    private static Label wrap(String text) {
        Label l = new Label(text);
        l.setWrapText(true);
        l.setMaxWidth(Double.MAX_VALUE);
        return l;
    }

    private static String when(Path file) {
        try {
            return Files.getLastModifiedTime(file).toInstant().atZone(java.time.ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
        } catch (IOException ex) {
            return "antes";
        }
    }

    private static void closeQuietly(AutoCloseable c) {
        if (c == null) return;
        try {
            c.close();
        } catch (Exception ignored) {
            // ja fechado
        }
    }
}
