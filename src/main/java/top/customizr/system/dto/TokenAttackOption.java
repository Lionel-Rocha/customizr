package top.customizr.system.dto;

import top.customizr.system.model.MonsterAttacks;
import top.customizr.system.model.SheetAttack;

/**
 * Ataque que o token pode fazer. id: o id do ataque da ficha (personagem) ou "m:N" (acao N do monstro).
 * kind: ATTACK (d20 contra a CA) ou SAVE (o alvo faz salvaguarda contra saveDc).
 */
public record TokenAttackOption(String id, String name, String kind, Integer attackBonus, Integer saveDc,
                                String saveAbility, String damage, String damageType, String text) {

    public static TokenAttackOption from(SheetAttack a) {
        return new TokenAttackOption(a.getId().toString(), a.getName(), "ATTACK", a.getAttackBonus(), null, null,
                a.getDamage(), a.getDamageType(), extrasText(a, a.getNotes()));
    }

    /** Os danos extras vao no texto ("+ 2d6 cold"), pra quem escolhe o ataque ver. */
    private static String extrasText(SheetAttack a, String notes) {
        if (a.getExtraDamage().isEmpty()) return notes;
        String extras = "+ " + String.join(" + ", a.getExtraDamage().stream()
                .map(e -> e.getDice() + (e.getDamageType() == null ? "" : " " + e.getDamageType())).toList());
        return notes == null ? extras : extras + ". " + notes;
    }

    public static TokenAttackOption from(MonsterAttacks.Attack a) {
        String extras = a.extraDamage() == null || a.extraDamage().isEmpty() ? null : "+ " + String.join(" + ",
                a.extraDamage().stream().map(p -> p.dice() + (p.damageType() == null ? "" : " " + p.damageType())).toList());
        return new TokenAttackOption("m:" + a.index(), a.name(), a.kind().name(), a.attackBonus(), a.saveDc(),
                a.saveAbility(), a.damage(), a.damageType(), extras == null ? a.text() : extras + ". " + a.text());
    }
}
