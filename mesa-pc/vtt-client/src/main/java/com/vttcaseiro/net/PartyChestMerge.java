package com.vttcaseiro.net;

import com.vttcaseiro.inventory.Currency;
import com.vttcaseiro.inventory.Inventory;
import com.vttcaseiro.inventory.InventoryItem;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Bau do grupo mexido por duas pessoas quase juntas: cada programa manda o bau inteiro, e o ultimo apagava a
 * mudanca do outro (a Ana poe uma pocao, a Bia tira ouro, a pocao sumia). Com o bau "de antes" (o ultimo que aquele
 * programa recebeu), o servidor aplica so o que ESSA pessoa mudou em cima do bau de agora: quantidades e moedas
 * somam a diferenca; o resto do item (peso, valor, tipo) fica com quem mudou.
 */
final class PartyChestMerge {

    private PartyChestMerge() {
    }

    static Inventory merge(Inventory base, Inventory mine, Inventory current) {
        if (base == null || current == null) return mine;
        if (mine == null) return current;
        Map<String, InventoryItem> b = byName(base), m = byName(mine), c = byName(current);
        List<String> order = new ArrayList<>(c.keySet());
        for (String k : m.keySet()) if (!order.contains(k)) order.add(k);
        Inventory out = new Inventory();
        for (String k : order) {
            InventoryItem bi = b.get(k), mi = m.get(k), ci = c.get(k);
            InventoryItem result;
            if (same(mi, bi)) {
                result = ci; // nao mexi nesse: fica o de agora
            } else if (same(ci, bi)) {
                result = mi; // so eu mexi
            } else {
                // os dois mexeram: a quantidade soma a minha diferenca; o resto fica o meu (se ainda existe)
                int qty = qty(ci) + qty(mi) - qty(bi);
                InventoryItem shape = mi != null ? mi : ci;
                result = shape == null ? null : NetCodec.deepCopy(shape, InventoryItem.class);
                if (result != null) result.setQuantity(qty);
                if (result != null && qty <= 0) result = null;
            }
            if (result != null) out.getItems().add(NetCodec.deepCopy(result, InventoryItem.class));
        }
        for (Currency cur : Currency.values()) {
            int v = current.getMoney().get(cur) + mine.getMoney().get(cur) - base.getMoney().get(cur);
            if (v > 0) out.getMoney().add(cur, v);
        }
        return out;
    }

    private static Map<String, InventoryItem> byName(Inventory inv) {
        Map<String, InventoryItem> out = new LinkedHashMap<>();
        for (InventoryItem i : inv.getItems()) {
            if (i == null || i.getName() == null) continue;
            out.putIfAbsent(i.getName().toLowerCase(Locale.ROOT), i);
        }
        return out;
    }

    private static int qty(InventoryItem i) {
        return i == null ? 0 : i.getQuantity();
    }

    private static boolean same(InventoryItem a, InventoryItem b) {
        if (a == null || b == null) return a == b;
        return Objects.equals(NetCodec.toJson(a), NetCodec.toJson(b));
    }
}
