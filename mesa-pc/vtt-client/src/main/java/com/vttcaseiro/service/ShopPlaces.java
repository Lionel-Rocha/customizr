package com.vttcaseiro.service;

import com.vttcaseiro.model.MapPin;
import com.vttcaseiro.repository.MesaRepository;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Em que lugar fica cada loja: segue os pins de mapa em mapa (pais -> pin da cidade -> mapa da cidade -> pin da loja),
 * entao a loja de uma cidade aparece tambem no pais que tem o pin dessa cidade.
 */
public final class ShopPlaces {

    private ShopPlaces() {
    }

    /**
     * @param pinsByMap os pins de cada mapa (nome do mapa como na lista de cenas)
     * @return pra cada mapa que alcanca alguma loja, os ids das lojas (em ordem alfabetica de mapa)
     */
    public static Map<String, Set<String>> reachable(Map<String, List<MapPin>> pinsByMap) {
        Map<String, String> byKey = new HashMap<>();
        for (String name : pinsByMap.keySet()) byKey.putIfAbsent(key(name), name);
        Map<String, Set<String>> out = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (String start : pinsByMap.keySet()) {
            Set<String> shops = new LinkedHashSet<>();
            Set<String> seen = new java.util.HashSet<>();
            Deque<String> todo = new ArrayDeque<>();
            todo.add(start);
            seen.add(key(start));
            while (!todo.isEmpty()) {
                List<MapPin> pins = pinsByMap.get(todo.poll());
                if (pins == null) continue;
                for (MapPin p : pins) {
                    if (p.getShopId() != null) shops.add(p.getShopId());
                    String link = p.getLinkedScene();
                    if (link == null) continue;
                    String target = byKey.get(key(link));
                    if (target != null && seen.add(key(target))) todo.add(target);
                }
            }
            if (!shops.isEmpty()) out.put(start, shops);
        }
        return new LinkedHashMap<>(out);
    }

    private static String key(String name) {
        return MesaRepository.fileNameOf(name == null ? "" : name.strip()).toLowerCase(java.util.Locale.ROOT);
    }
}
