package com.vttcaseiro.view;

import com.vttcaseiro.model.MapPin;
import com.vttcaseiro.model.Shop;
import com.vttcaseiro.net.NetCodec;
import com.vttcaseiro.service.ShopPlaces;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Lista de lojas: filtro por lugar (seguindo os pins de mapa em mapa) e por etiqueta. */
class ShopFiltersTest {

    private static MapPin cityPin(String scene) {
        MapPin p = new MapPin(10, 10, scene, "cidade");
        p.setLinkedScene(scene);
        return p;
    }

    private static MapPin shopPin(Shop s) {
        MapPin p = new MapPin(5, 5, s.getName(), "loja");
        p.setShopId(s.getId());
        return p;
    }

    @Test
    void aLojaDaCidadeApareceNoPaisQueTemOPinDaCidade() {
        Shop ferreiro = new Shop("Ferreiro");
        Shop porto = new Shop("Loja do porto");
        Shop solta = new Shop("Mercador viajante");
        Map<String, List<MapPin>> pins = new LinkedHashMap<>();
        pins.put("Reino de Alta Torre", List.of(cityPin("Cidade de Pedra"), cityPin("Vila do Porto")));
        pins.put("Cidade de Pedra", List.of(shopPin(ferreiro), cityPin("Reino de Alta Torre"))); // volta pro pais: sem laco
        pins.put("Vila do Porto", List.of(shopPin(porto)));
        pins.put("Masmorra", List.of());

        Map<String, Set<String>> places = ShopPlaces.reachable(pins);

        assertEquals(Set.of(ferreiro.getId(), porto.getId()), places.get("Reino de Alta Torre"));
        assertTrue(places.get("Cidade de Pedra").contains(ferreiro.getId()));
        assertEquals(Set.of(porto.getId()), places.get("Vila do Porto"));
        assertFalse(places.containsKey("Masmorra"), "mapa sem loja nenhuma nao entra no seletor");

        List<Shop> all = List.of(ferreiro, porto, solta);
        assertEquals(List.of(ferreiro, porto), ShopWindow.filter(all, places, "Reino de Alta Torre", null));
        assertEquals(List.of(porto), ShopWindow.filter(all, places, "Vila do Porto", ShopWindow.ALL_TAGS));
        assertEquals(List.of(solta), ShopWindow.filter(all, places, ShopWindow.NO_PLACE, null));
        assertEquals(all, ShopWindow.filter(all, places, null, null));
    }

    @Test
    void oPinQueAbreOMapaComOutroJeitoDeEscreverTambemConta() {
        Shop s = new Shop("Templo");
        Map<String, List<MapPin>> pins = new LinkedHashMap<>();
        pins.put("Pais", List.of(cityPin("praça central")));
        pins.put("Pra_a central", List.of(shopPin(s)));
        assertEquals(Set.of(s.getId()), ShopPlaces.reachable(pins).get("Pais"));
    }

    @Test
    void etiquetasFiltramEViajamComALoja() {
        Shop ferreiro = new Shop("Ferreiro");
        ferreiro.setTags(List.of(" #ferreiro", "Porto", "porto", "", "armas"));
        Shop magica = new Shop("Torre arcana");
        magica.setTags(List.of("mágica"));
        assertEquals(List.of("ferreiro", "Porto", "armas"), ferreiro.getTags());
        assertTrue(ferreiro.hasTag("PORTO"));

        List<Shop> all = List.of(ferreiro, magica);
        assertEquals(List.of(ferreiro), ShopWindow.filter(all, Map.of(), null, "porto"));
        assertEquals(List.of(magica), ShopWindow.filter(all, Map.of(), null, "Mágica"));

        Shop back = NetCodec.fromJson(NetCodec.toJson(ferreiro), Shop.class);
        assertEquals(ferreiro.getTags(), back.getTags());

        Shop many = new Shop("x");
        many.setTags(java.util.stream.IntStream.range(0, 30).mapToObj(i -> "t" + i).toList());
        assertEquals(Shop.MAX_TAGS, many.getTags().size());
    }

    @Test
    @SuppressWarnings("unchecked")
    void aJanelaMostraOsSeletoresEFiltra() throws Exception {
        assumeTrue(!Boolean.getBoolean("vtt.skipUi") && !java.awt.GraphicsEnvironment.isHeadless());
        try {
            java.util.concurrent.CountDownLatch started = new java.util.concurrent.CountDownLatch(1);
            javafx.application.Platform.startup(started::countDown);
            started.await(10, java.util.concurrent.TimeUnit.SECONDS);
        } catch (IllegalStateException already) {
            // ja rodando
        }
        javafx.application.Platform.setImplicitExit(false);
        Shop ferreiro = new Shop("Ferreiro");
        ferreiro.setTags(List.of("armas", "porto"));
        Shop porto = new Shop("Loja do porto");
        porto.setTags(List.of("porto"));
        Shop solta = new Shop("Mercador viajante");
        List<Shop> shops = new java.util.ArrayList<>(List.of(ferreiro, porto, solta));
        Map<String, List<MapPin>> pins = new LinkedHashMap<>();
        pins.put("Reino de Alta Torre", List.of(cityPin("Cidade de Pedra"), cityPin("Vila do Porto")));
        pins.put("Cidade de Pedra", List.of(shopPin(ferreiro)));
        pins.put("Vila do Porto", List.of(shopPin(porto)));
        java.util.concurrent.atomic.AtomicReference<Throwable> err = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        javafx.application.Platform.runLater(() -> {
            try {
                ShopWindow w = new ShopWindow(null, new ShopWindow.Actions() {
                    @Override public List<Shop> shops() { return new java.util.ArrayList<>(shops); }
                    @Override public boolean isGm() { return true; }
                    @Override public List<com.vttcaseiro.character.CharacterSheet> sheets() { return List.of(); }
                    @Override public void shopsChanged(List<Shop> s) { }
                    @Override public void buy(Shop s, Shop.Item i, int q, com.vttcaseiro.character.CharacterSheet c) { }
                    @Override public void sell(Shop s, com.vttcaseiro.inventory.InventoryItem i, int q, com.vttcaseiro.character.CharacterSheet c) { }
                    @Override public Map<String, Set<String>> shopPlaces() { return ShopPlaces.reachable(pins); }
                });
                w.show();
                javafx.stage.Stage st = (javafx.stage.Stage) javafx.stage.Window.getWindows().stream()
                        .filter(x -> x instanceof javafx.stage.Stage s2 && "Lojas".equals(s2.getTitle())).findFirst().orElseThrow();
                javafx.scene.Parent root = st.getScene().getRoot();
                var place = (javafx.scene.control.ComboBox<String>) root.lookup("#shopPlaceFilter");
                var tag = (javafx.scene.control.ComboBox<String>) root.lookup("#shopTagFilter");
                var list = (javafx.scene.control.ListView<Shop>) root.lookupAll(".list-view").stream()
                        .filter(n -> n instanceof javafx.scene.control.ListView<?> lv && "boxed-list".equals(
                                lv.getStyleClass().stream().filter("boxed-list"::equals).findFirst().orElse(null))
                                && lv.getParent() != null && lv.getParent().lookup("#shopPlaceFilter") != null)
                        .findFirst().orElseThrow();
                assertTrue(place.isVisible());
                assertEquals(List.of(ShopWindow.ALL_PLACES, "Cidade de Pedra  (1 loja)", "Reino de Alta Torre  (2 lojas)",
                        "Vila do Porto  (1 loja)", ShopWindow.NO_PLACE), place.getItems());
                assertEquals(List.of(ShopWindow.ALL_TAGS, "armas", "porto"), tag.getItems());
                assertEquals(3, list.getItems().size());
                place.setValue("Reino de Alta Torre  (2 lojas)");
                assertEquals(List.of(ferreiro, porto), list.getItems());
                tag.setValue("armas");
                assertEquals(List.of(ferreiro), list.getItems());
                tag.setValue(ShopWindow.ALL_TAGS);
                place.setValue("Reino de Alta Torre  (2 lojas)");
                st.getScene().getRoot().applyCss();
                st.getScene().getRoot().layout();
                String out = System.getenv("SHOP_SHOT");
                if (out != null) {
                    javafx.scene.image.WritableImage img = st.getScene().getRoot().snapshot(null, null);
                    java.awt.image.BufferedImage bi = new java.awt.image.BufferedImage((int) img.getWidth(), (int) img.getHeight(),
                            java.awt.image.BufferedImage.TYPE_INT_ARGB);
                    for (int y = 0; y < bi.getHeight(); y++)
                        for (int x = 0; x < bi.getWidth(); x++) bi.setRGB(x, y, img.getPixelReader().getArgb(x, y));
                    javax.imageio.ImageIO.write(bi, "png", new java.io.File(out));
                }
                assertTrue(w.select(solta.getId()), "abrir pelo pin acha a loja mesmo com filtro");
                assertEquals(3, list.getItems().size());
                st.close();
            } catch (Throwable t) {
                err.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(20, java.util.concurrent.TimeUnit.SECONDS));
        if (err.get() != null) throw new AssertionError(err.get());
    }
}
