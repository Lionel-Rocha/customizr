package com.vttcaseiro.app;

import javafx.application.Platform;
import javafx.stage.Stage;

import java.util.regex.Pattern;

/**
 * Aviso do Windows com o programa minimizado (ou atras de outra janela): sussurro, alguem chamando pelo nome, a sua
 * vez no combate. Mostra uma notificacao do Windows e poe "(3)" no titulo da janela (aparece na barra de tarefas);
 * volta ao normal quando a pessoa volta pro programa. Desliga nas configuracoes.
 */
public final class DesktopAlert {

    public static final String PREF = "avisos.windows";
    /** Uma notificacao a cada tanto, no maximo (um monte de sussurro seguido vira um aviso so). */
    static final long MIN_GAP_MS = 6000;
    private static final Pattern COUNT = Pattern.compile("^\\(\\d+\\) ");

    private final Stage stage;
    private int unread;
    private long lastToast;
    /** Icone na bandeja do Windows: so existe enquanto tem aviso nao visto (criado na hora, tirado ao voltar).
     * So mexido na thread do AWT. */
    private java.awt.TrayIcon tray;
    /** Ja tentou criar a bandeja alguma vez (sem isso, nem acorda o AWT). */
    private volatile boolean trayUsed;

    public DesktopAlert(Stage stage) {
        this.stage = stage;
        stage.focusedProperty().addListener((o, was, now) -> {
            if (now) clear();
        });
        stage.addEventHandler(javafx.stage.WindowEvent.WINDOW_HIDDEN, e -> removeTray());
    }

    /** O programa esta escondido (minimizado ou sem foco)? So ai vale avisar. */
    public boolean away() {
        return stage.isShowing() && (stage.isIconified() || !stage.isFocused());
    }

    /** Avisa, se a pessoa nao estiver olhando pro programa e nao desligou os avisos. Chamar na thread do JavaFX. */
    public void notify(String title, String text) {
        if (!AppSettings.getBool(PREF, true) || !away()) return;
        unread++;
        String base = COUNT.matcher(stage.getTitle() == null ? "" : stage.getTitle()).replaceFirst("");
        stage.setTitle("(" + unread + ") " + base);
        long now = System.currentTimeMillis();
        if (now - lastToast < MIN_GAP_MS) return;
        lastToast = now;
        String shortText = text.length() > 180 ? text.substring(0, 177) + "..." : text;
        toast(title, shortText);
    }

    /** Voltou pro programa: tira o numero do titulo e o icone da bandeja. */
    public void clear() {
        if (unread > 0) {
            unread = 0;
            stage.setTitle(COUNT.matcher(stage.getTitle() == null ? "" : stage.getTitle()).replaceFirst(""));
        }
        removeTray();
    }

    int unreadForTest() {
        return unread;
    }

    private void toast(String title, String text) {
        if (Boolean.getBoolean("vtt.teste") || java.awt.GraphicsEnvironment.isHeadless()) return;
        trayUsed = true;
        java.awt.EventQueue.invokeLater(() -> {
            try {
                if (!java.awt.SystemTray.isSupported()) return;
                if (tray == null) {
                    java.awt.Image img = java.awt.Toolkit.getDefaultToolkit().getImage(
                            DesktopAlert.class.getResource("/icons/customizr-32.png"));
                    tray = new java.awt.TrayIcon(img, "Customizr");
                    tray.setImageAutoSize(true);
                    java.awt.event.ActionListener back = e -> Platform.runLater(this::bringBack);
                    tray.addActionListener(back);
                    java.awt.SystemTray.getSystemTray().add(tray);
                }
                tray.displayMessage(title, text, java.awt.TrayIcon.MessageType.INFO);
            } catch (Throwable ex) {
                // sem bandeja (Windows sem notificacoes, etc.): fica so o numero no titulo
                ErrorLog.problem("Aviso do Windows: " + ex);
            }
        });
    }

    private void bringBack() {
        stage.setIconified(false);
        stage.toFront();
        stage.requestFocus();
    }

    private void removeTray() {
        if (!trayUsed) return;
        java.awt.EventQueue.invokeLater(() -> {
            if (tray == null) return;
            try {
                java.awt.SystemTray.getSystemTray().remove(tray);
            } catch (Throwable ignored) {
                // ja saiu
            }
            tray = null;
        });
    }
}
