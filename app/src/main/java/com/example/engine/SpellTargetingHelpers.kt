package com.example.engine

import com.example.model.CardEffectType
import com.example.model.CardTemplate
import com.example.model.CardType
import com.example.model.EffectScope
import com.example.model.HandCardInstance
import com.example.model.Keyword
import com.example.model.SpellSpeed
import com.example.model.TargetSide
import com.example.model.TargetType

internal fun canPlayCard(state: CombatState, card: HandCardInstance): Boolean =
    canPlayCard(
        state = state,
        card = card.template,
        isPlayer = true,
        effectiveCost = state.effectivePlayCost(card),
        hasBurstSpeedItem = card.attachedItems.any { it.playAtBurstSpeed }
    )

internal fun canPlayCard(
    state: CombatState,
    card: CardTemplate,
    isPlayer: Boolean,
    effectiveCost: Int = card.cost,
    hasBurstSpeedItem: Boolean = false
): Boolean {
    val expectedPriority = if (isPlayer) PriorityHolder.PLAYER else PriorityHolder.ENEMY
    if (state.priorityHolder != expectedPriority) return false
    if (isPlayer && (state.pendingTransformChoice != null || state.pendingHandShuffleChoice != null)) return false
    if (state.phase == CombatPhase.GAME_OVER || state.phase == CombatPhase.COMBAT_RESOLUTION_PHASE) return false

    val type = card.type
    val speed = if (hasBurstSpeedItem) {
        SpellSpeed.BURST
    } else if (isPlayer) {
        state.effectiveSpellSpeed(card)
    } else {
        card.spellSpeed
    }

    val clampedCost = maxOf(0, effectiveCost)
    val isSpellLike = type == CardType.SPELL || type == CardType.CURSE
    val payWithHealth = isPlayer && PowerResolver.shouldPayFirstCardWithHealth(state)
    if (payWithHealth) {
        if (clampedCost > 0 && state.playerNexusHp <= clampedCost) return false
    } else {
        val available = if (isPlayer) {
            val regular = state.playerMana.coerceIn(0, 10)
            val spell = state.playerSpellMana.coerceIn(0, 3)
            if (isSpellLike) regular + spell else regular
        } else {
            val regular = state.enemyMana.coerceIn(0, 10)
            val spell = state.enemySpellMana.coerceIn(0, 3)
            if (isSpellLike) regular + spell else regular
        }
        if (available < clampedCost) return false
    }

    val board = if (isPlayer) state.playerBoard else state.enemyBoard
    val oppBoard = if (isPlayer) state.enemyBoard else state.playerBoard
    if ((type == CardType.UNIT || type == CardType.CHAMPION || type == CardType.LANDMARK) &&
        board.size >= 6
    ) return false
    if (card.requiresAllySacrificeOnPlay && board.none { it.template.type != CardType.LANDMARK }) {
        return false
    }
    if (card.effectType == CardEffectType.SACRIFICE_DAMAGE &&
        (board.none { it.template.type != CardType.LANDMARK } || oppBoard.none { it.template.type != CardType.LANDMARK })
    ) {
        return false
    }
    if (card.effectType == CardEffectType.ACQUIRED_TASTE_CAPTURE &&
        (board.none { it.template.id == "card_tahm_kench" } || oppBoard.none { it.template.type != CardType.LANDMARK })
    ) {
        return false
    }
    if (card.effectType == CardEffectType.BAYOU_BRUNCH_CAPTURE &&
        board.count { it.template.type != CardType.LANDMARK } < 2
    ) {
        return false
    }
    if (card.effectType == CardEffectType.CALL_TO_ARMS_EFFECT && isPlayer && state.playerHand.size <= 1) {
        return false
    }
    if (card.effectType == CardEffectType.POSSESS_UNIT &&
        (oppBoard.none { it.template.type != CardType.LANDMARK } || board.size >= 6)
    ) {
        return false
    }
    if ((card.effectType == CardEffectType.RIPOSTE_BUFF ||
            card.effectType == CardEffectType.SUMMON_EPHEMERAL_COPY_1_1 ||
            card.effectType == CardEffectType.VIEGO_DESPAIR) &&
        board.none { it.template.type != CardType.LANDMARK }
    ) {
        return false
    }

    if (type == CardType.EQUIPMENT && board.isEmpty()) return false

    val fastUsedInCombat = if (isPlayer) state.playerFastSpellUsedInCombat else state.enemyFastSpellUsedInCombat
    return when (state.phase) {
        CombatPhase.MAIN_ACTION_PHASE -> when (speed) {
            SpellSpeed.BURST -> true
            SpellSpeed.FAST -> true
            SpellSpeed.FOCUS, SpellSpeed.SLOW, SpellSpeed.NONE, SpellSpeed.SKILL -> state.spellStack.isEmpty()
        }
        CombatPhase.SPELL_STACK_PHASE -> {
            speed == SpellSpeed.BURST || speed == SpellSpeed.FAST
        }
        CombatPhase.COMBAT_DECLARE_ATTACK_PHASE,
        CombatPhase.COMBAT_DECLARE_BLOCK_PHASE -> when (speed) {
            SpellSpeed.BURST -> true
            SpellSpeed.FAST -> !fastUsedInCombat
            else -> false
        }
        CombatPhase.COMBAT_RESOLUTION_PHASE,
        CombatPhase.GAME_OVER -> false
    }
}

internal fun isBurstDirectNexusDamageSpell(card: CardTemplate): Boolean =
    card.type == CardType.SPELL &&
        card.spellSpeed == SpellSpeed.BURST &&
        card.targeting.targetType == TargetType.NEXUS &&
        card.targeting.scope == EffectScope.ENEMY_NEXUS

internal fun requiresPlayerTarget(card: CardTemplate): Boolean {
    if (card.type != CardType.SPELL && card.type != CardType.CURSE) return false
    if (isBurstDirectNexusDamageSpell(card)) return false
    return card.targeting.requiresManualTarget
}

internal fun requiredPlayerTargetCount(card: CardTemplate): Int =
    if (requiresPlayerTarget(card)) card.targeting.targetCount else 0

internal fun getValidSpellTargetIds(state: CombatState, card: CardTemplate): Pair<Set<String>, Set<String>> {
    val spec = card.targeting
    if (!spec.requiresManualTarget) return emptySet<String>() to emptySet()
    val enemyIds = state.enemyBoard
        .filter { it.template.type != CardType.LANDMARK }
        .map { it.instanceId }
        .toSet()
    val allyIds = state.playerBoard
        .filter {
            it.template.type != CardType.LANDMARK &&
                (!spec.requireCanAttack || it.canAttack)
        }
        .map { it.instanceId }
        .toSet()
    return when (spec.targetSide) {
        TargetSide.ENEMY -> enemyIds to emptySet()
        TargetSide.ALLY -> emptySet<String>() to allyIds
        TargetSide.ANY, TargetSide.ALLY_AND_ENEMY -> enemyIds to allyIds
        TargetSide.NONE -> emptySet<String>() to emptySet()
    }
}

internal fun isAllyOnlySpell(state: CombatState, card: CardTemplate): Boolean {
    val (enemies, allies) = getValidSpellTargetIds(state, card)
    return (enemies.isEmpty() && allies.isNotEmpty()) ||
        card.targeting.targetSide == TargetSide.ALLY ||
        card.effectType == CardEffectType.FREE_ATTACK ||
        card.effectType == CardEffectType.BUFF_ALLY_STATS
}

internal fun calculateFinalDamage(
    baseDamage: Int,
    card: CardTemplate? = null,
    state: CombatState,
    sourceIsPlayer: Boolean = true,
    extraBonus: Int = 0
): Int {
    if (baseDamage <= 0) return 0
    val relicBonus = if (sourceIsPlayer) {
        val baseRelic = state.equippedRelics.sumOf { it.spellSkillDamageBonus }
        val elementalRelic = if (card?.keywords?.contains(Keyword.ELEMENTAL) == true) {
            state.equippedRelics.sumOf { it.elementalSpellSkillDamageBonus }
        } else 0
        val whisperBonus = if (card?.spellSpeed == SpellSpeed.SKILL && state.equippedRelics.any { it.id == "R0137" }) {
            state.enemyBoard.count { it.isStunned }
        } else 0
        baseRelic + elementalRelic + whisperBonus
    } else 0
    val powerBonus = if (sourceIsPlayer) state.activePowers.sumOf { it.spellSkillDamageBonus } else 0
    val luxBonus = if (sourceIsPlayer) state.bonusSpellDamage else 0
    val mult = if (sourceIsPlayer && state.championId == "champ_jinx" && state.starLevel >= 6) 2 else 1
    val deadlyMult = if (!sourceIsPlayer && state.mutators.any { it.id == "mut_deadly" }) 2 else 1
    return maxOf(0, (baseDamage + relicBonus + powerBonus + luxBonus + extraBonus) * mult * deadlyMult)
}
