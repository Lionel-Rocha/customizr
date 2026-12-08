package com.vttcaseiro.app;

import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.repository.MesaRepository;
import javafx.application.Platform;
import javafx.stage.Stage;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Mede o que o jogador sente: abrir uma mesa e trocar pra um mapa enorme (tempo e memoria). Imprime os numeros pra
 * comparar depois; os limites sao folgados, so pegam uma piora grande.
 */
class StartupLoadUiTest {

    private static boolean fxReady;

    @BeforeAll
    static void startFx() {
        if (Boolean.getBoolean("vtt.skipUi") || java.awt.GraphicsEnvironment.isHeadless()) return;
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            fxReady = started.await(10, TimeUnit.SECONDS);
        } catch (IllegalStateException alreadyStarted) {
            fxReady = true;
        } catch (Throwable ex) {
            fxReady = false;
        }
        if (fxReady) Platform.setImplicitExit(false);
    }

    private interface FxWork {
        void run() throws Exception;
    }

    private static void onFx(FxWork r) throws Exception {
        AtomicReference<Throwable> err = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                r.run();
            } catch (Throwable t) {
                err.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(120, TimeUnit.SECONDS), "FX travou");
        if (err.get() != null) throw new AssertionError(err.get());
    }

    private static long usedAfterGc() throws InterruptedException {
        Runtime rt = Runtime.getRuntime();
        for (int i = 0; i < 3; i++) {
            System.gc();
            Thread.sleep(80);
        }
        return rt.totalMemory() - rt.freeMemory();
    }

    /** Imagem grande com desenho (nao lisa), como um mapa de verdade exportado. */
    private static byte[] bigMap(int w, int h) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = img.createGraphics();
        java.util.Random rnd = new java.util.Random(3);
        for (int i = 0; i < 4000; i++) {
            g.setColor(new java.awt.Color(rnd.nextInt(0xFFFFFF)));
            g.fillRect(rnd.nextInt(w), rnd.nextInt(h), 20 + rnd.nextInt(300), 20 + rnd.nextInt(300));
        }
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    @Test
    void openingATableAndAHugeMap() throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        // pasta propria em vez de @TempDir: no Windows do GitHub um arquivo da mesa as vezes ainda esta aberto quando o
        // teste acaba, e o JUnit falhava o teste so por nao conseguir apagar a pasta
        Path dir = Files.createTempDirectory("abertura");
        Path mesa = Files.createDirectories(dir.resolve("Campanha"));
        byte[] png = bigMap(7000, 7000);
        long before = usedAfterGc();
        AtomicReference<Main> ref = new AtomicReference<>();
        AtomicReference<Stage> window = new AtomicReference<>();
        long[] t = new long[4];
        try {
            onFx(() -> {
                t[0] = System.nanoTime();
                Main main = new Main();
                Stage stage = new Stage();
                window.set(stage);
                Field st = Main.class.getDeclaredField("stage");
                st.setAccessible(true);
                st.set(main, stage);
                Method open = Main.class.getDeclaredMethod("onMesaChosen", MesaRepository.class);
                open.setAccessible(true);
                open.invoke(main, new LibraryStorage(mesa));
                stage.setWidth(1280);
                stage.setHeight(800);
                stage.show();
                stage.getScene().getRoot().applyCss();
                stage.getScene().getRoot().layout();
                t[1] = System.nanoTime();
                ref.set(main);
            });
            onFx(() -> { }); // o quadro seguinte (o que ficou pra depois do show)
            t[2] = System.nanoTime();
            long open = usedAfterGc();
            Main main = ref.get();
            String[] asset = new String[1];
            onFx(() -> {
                asset[0] = main.mesaRepository.getImageAssetStore().store(png, "mapa.png");
                long a = System.nanoTime();
                main.changeMapImage(asset[0]);
                t[3] = System.nanoTime() - a;
            });
            onFx(() -> { });
            long withMap = usedAfterGc();
            // a segunda mesa no mesmo programa: o que sobra e o nosso trabalho (sem o Java aquecendo)
            Path mesa2 = Files.createDirectories(dir.resolve("Outra"));
            long[] t2 = new long[2];
            AtomicReference<Stage> window2 = new AtomicReference<>();
            onFx(() -> {
                t2[0] = System.nanoTime();
                Main second = new Main();
                Stage stage = new Stage();
                window2.set(stage);
                Field st = Main.class.getDeclaredField("stage");
                st.setAccessible(true);
                st.set(second, stage);
                Method open2 = Main.class.getDeclaredMethod("onMesaChosen", MesaRepository.class);
                open2.setAccessible(true);
                open2.invoke(second, new LibraryStorage(mesa2));
                stage.setWidth(1280);
                stage.setHeight(800);
                stage.show();
                stage.getScene().getRoot().applyCss();
                stage.getScene().getRoot().layout();
                t2[1] = System.nanoTime();
            });
            onFx(() -> window2.get().close());
            long[] sync = new long[1];
            onFx(() -> {
                Method m = Main.class.getDeclaredMethod("syncOfficialClasses");
                m.setAccessible(true);
                long a = System.nanoTime();
                m.invoke(ref.get());
                sync[0] = System.nanoTime() - a;
            });
            System.out.printf("[abertura] conferir as classes oficiais (de novo, nada muda) leva %.0f ms%n", sync[0] / 1e6);
            System.out.printf("[abertura] segunda mesa (Java ja aquecido) em %.0f ms%n", (t2[1] - t2[0]) / 1e6);
            System.out.printf("[abertura] mesa aberta em %.0f ms (+%.0f ms ate o quadro seguinte) | memoria +%.0f MB%n",
                    (t[1] - t[0]) / 1e6, (t[2] - t[1]) / 1e6, (open - before) / 1048576.0);
            System.out.printf("[mapa grande] 7000x7000 (%.1f MB em PNG) trocado em %.0f ms | memoria +%.0f MB%n",
                    png.length / 1048576.0, t[3] / 1e6, (withMap - open) / 1048576.0);
            assertTrue((t[1] - t[0]) / 1e6 < 15000, "abrir a mesa ficou lento demais");
            assertTrue(t[3] / 1e6 < 15000, "trocar pro mapa grande ficou lento demais");
        } finally {
            onFx(() -> { if (window.get() != null) window.get().close(); });
            try (var walk = Files.walk(dir)) {
                for (Path p : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    try {
                        Files.deleteIfExists(p);
                    } catch (java.io.IOException ignored) {
                        // ainda aberto: o sistema limpa a pasta temporaria depois
                    }
                }
            } catch (java.io.IOException ignored) {
                // idem
            }
        }
    }
}
