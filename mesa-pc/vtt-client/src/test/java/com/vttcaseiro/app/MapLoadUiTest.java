package com.vttcaseiro.app;

import com.vttcaseiro.model.MapLight;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.model.Wall;
import com.vttcaseiro.view.MapView;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Mapa pesado (muitos tokens, paredes e luzes, visao ligada pro jogador): cada redesenho tem que caber num quadro com
 * folga e a memoria nao pode crescer a cada vez (vazamento). Imprime os numeros pra comparar depois.
 */
class MapLoadUiTest {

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

    private static void onFx(Runnable r) throws Exception {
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

    private static MapView.TokenActions player() {
        return (MapView.TokenActions) Proxy.newProxyInstance(MapView.class.getClassLoader(),
                new Class<?>[]{MapView.TokenActions.class}, (p, m, a) -> {
                    if (m.getName().equals("isGm")) return false;
                    if (m.getName().equals("canControl")) return a[0] instanceof TokenModel t && "p".equals(t.getOwnerId());
                    Class<?> t = m.getReturnType();
                    if (t == boolean.class) return false;
                    if (t == int.class) return 0;
                    if (t == double.class) return 0.0;
                    if (t == long.class) return 0L;
                    return null;
                });
    }

    private static long usedAfterGc() throws InterruptedException {
        Runtime rt = Runtime.getRuntime();
        for (int i = 0; i < 3; i++) {
            System.gc();
            Thread.sleep(60);
        }
        return rt.totalMemory() - rt.freeMemory();
    }

    private static double median(long[] nanos) {
        long[] c = nanos.clone();
        Arrays.sort(c);
        return c[c.length / 2] / 1e6;
    }

    @Test
    void heavyMapRedrawsFastAndDoesNotLeak() throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        Random rnd = new Random(7);
        SceneModel scene = new SceneModel();
        scene.getGrid().setCellSize(70);
        scene.getGrid().setFeetPerCell(5);
        scene.setVisionEnabled(true);
        scene.setDark(true);
        for (int i = 0; i < 300; i++) { // salas e corredores: 300 paredes soltas
            double x = rnd.nextInt(60) * 70, y = rnd.nextInt(60) * 70;
            boolean horizontal = rnd.nextBoolean();
            scene.getWalls().add(new Wall(x, y, horizontal ? x + 70 * (1 + rnd.nextInt(4)) : x,
                    horizontal ? y : y + 70 * (1 + rnd.nextInt(4)), i % 15 == 0));
        }
        for (int i = 0; i < 20; i++) scene.getLights().add(new MapLight("Tocha " + i, rnd.nextInt(4200), rnd.nextInt(4200), 20, 20));
        TokenModel[] mine = new TokenModel[4];
        for (int i = 0; i < 120; i++) {
            TokenModel t = new TokenModel("T" + i, null);
            t.setX(rnd.nextInt(60) * 70);
            t.setY(rnd.nextInt(60) * 70);
            if (i < 4) {
                t.setOwnerId("p");
                t.setLightFeet(20);
                mine[i] = t;
            }
            scene.addToken(t);
        }
        int rounds = 60;
        long[] vision = new long[rounds], tokens = new long[rounds], walls = new long[rounds];
        long[] heap = new long[2];
        AtomicReference<MapView> ref = new AtomicReference<>();
        onFx(() -> {
            MapView view = new MapView(scene);
            Stage stage = new Stage();
            stage.setScene(new Scene(view, 1280, 800));
            view.setTokenActions(player());
            view.rebuildTokens();
            view.redrawWalls();
            view.updateVision();
            ref.set(view);
        });
        MapView view = ref.get();
        for (int i = 0; i < rounds; i++) {
            final int n = i;
            if (i == 20) heap[0] = usedAfterGc();
            onFx(() -> {
                TokenModel t = mine[n % 4];
                t.setX((t.getX() + 70) % 4200);
                long a = System.nanoTime();
                view.updateVision();
                long b = System.nanoTime();
                view.rebuildTokens();
                long c = System.nanoTime();
                view.redrawWalls();
                long d = System.nanoTime();
                vision[n] = b - a;
                tokens[n] = c - b;
                walls[n] = d - c;
            });
        }
        heap[1] = usedAfterGc();
        double growMb = (heap[1] - heap[0]) / 1048576.0;
        System.out.printf("[carga] visao %.1f ms | tokens %.1f ms | paredes %.1f ms | memoria +%.1f MB em %d rodadas (usada %.0f MB)%n",
                median(vision), median(tokens), median(walls), growMb, rounds - 20, heap[1] / 1048576.0);
        assertTrue(median(vision) + median(tokens) + median(walls) < 250, "redesenho lento demais");
        assertTrue(growMb < 40, "memoria crescendo a cada redesenho: +" + growMb + " MB");
    }
}
