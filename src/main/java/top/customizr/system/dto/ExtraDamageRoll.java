package top.customizr.system.dto;

import top.customizr.system.model.RollResult;

/** Rolagem de um dano extra do ataque, com o tipo dele. */
public record ExtraDamageRoll(String damageType, RollResult roll) {}
