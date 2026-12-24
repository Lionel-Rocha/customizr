package top.customizr.system.dto;

import java.util.List;

/** extraDamage opcional: danos a mais de outros tipos ("+ 2d6 frio"). */
public record AttackRequest(String name, int attackBonus, String damage, String damageType, String notes,
                            List<ExtraDamageInfo> extraDamage) {

    public AttackRequest(String name, int attackBonus, String damage, String damageType, String notes) {
        this(name, attackBonus, damage, damageType, notes, null);
    }
}
