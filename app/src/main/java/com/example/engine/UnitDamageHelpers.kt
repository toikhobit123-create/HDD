package com.example.engine

import com.example.model.Keyword
import com.example.model.UnitOnBoard
import kotlin.random.Random

internal fun performNonCombatStrike(
    state: CombatState,
    strikerId: String,
    strikerIsPlayer: Boolean,
    targetId: String,
    targetIsEnemy: Boolean,
    overrideDamage: Int? = null,
    strikerSnapshot: UnitOnBoard? = null,
    deferStrikeHook: Boolean = false,
    logs: MutableList<String>,
    rng: Random = Random.Default
): CombatState {
    val activeRng = CombatEngine.resolveRng(state, rng)
    val strikerBoard = if (strikerIsPlayer) state.playerBoard else state.enemyBoard
    val striker = strikerBoard.find { it.instanceId == strikerId } ?: strikerSnapshot ?: return state
    val dmg = overrideDamage ?: striker.strikePower
    if (dmg <= 0) return state

    val (afterHit, actualDealt) = damageUnitWithResult(
        state = state,
        unitId = targetId,
        isEnemy = targetIsEnemy,
        damage = dmg,
        isSpell = false,
        fromAllyEffect = false,
        logs = logs,
        rng = activeRng
    )
    var s = afterHit
    if (striker.keywords.contains(Keyword.LIFESTEAL) && actualDealt > 0) {
        s = applyLifesteal(s, forPlayer = strikerIsPlayer, dmg = actualDealt)
    }
    val targetSurvived = (if (targetIsEnemy) s.enemyBoard else s.playerBoard).any { it.instanceId == targetId }
    if (!targetSurvived) {
        s = applyKillBonuses(s, strikerId, isPlayerKiller = strikerIsPlayer, logs = logs)
    }
    if (!deferStrikeHook) {
        s = CombatResolutionEngine.onUnitStrike(s, strikerId, isPlayerStriker = strikerIsPlayer, hitNexus = false, logs = logs)
    }
    return s
}

internal fun applyKillBonuses(
    state: CombatState,
    killerId: String,
    isPlayerKiller: Boolean,
    logs: MutableList<String>
): CombatState {
    val board = if (isPlayerKiller) state.playerBoard else state.enemyBoard
    var fioraKillsReached = 0
    var fioraJustLeveled = false
    var fioraInstantWin = false
    val updated = board.map { u ->
        if (u.instanceId != killerId || u.isSilenced) {
            u
        } else {
            var nextUnit = u
            if (nextUnit.keywords.contains(Keyword.FURY)) {
                if (nextUnit.template.id == "card_rong_dat") {
                    logs.add("${nextUnit.template.name} kích hoạt Cuồng Nộ (+0|+2)!")
                    nextUnit = nextUnit.copy(
                        health = nextUnit.health + 2,
                        maxHealth = nextUnit.maxHealth + 2
                    )
                } else {
                    logs.add("${nextUnit.template.name} kích hoạt Cuồng Nộ (+1|+1)!")
                    nextUnit = nextUnit.copy(
                        power = nextUnit.power + 1,
                        health = nextUnit.health + 1,
                        maxHealth = nextUnit.maxHealth + 1
                    )
                }
            }
            if (nextUnit.template.id == "card_fiora") {
                val nextKills = nextUnit.killCount + 1
                fioraKillsReached = nextKills
                nextUnit = nextUnit.copy(killCount = nextKills)
                logs.add("Fiora hạ gục kẻ địch ($nextKills/4)!")
                if (!nextUnit.isLeveledUp && nextKills >= 2) {
                    fioraJustLeveled = true
                    nextUnit = ChampionLevelUpEngine.upgradeChampionUnitToLv2(nextUnit)
                    logs.add("★ Fiora ĐÃ THĂNG CẤP! (+${nextUnit.template.levelUpPowerBonus}|+${nextUnit.template.levelUpHealthBonus})")
                }
                if (nextKills >= 4) {
                    fioraInstantWin = true
                }
            }
            nextUnit
        }
    }
    var s = if (isPlayerKiller) state.copy(playerBoard = updated) else state.copy(enemyBoard = updated)
    if (fioraJustLeveled) {
        s = ChampionLevelUpEngine.registerLeveledUpChampionsAndSyncBoard(s, listOf("card_fiora"), isPlayer = isPlayerKiller)
        if (isPlayerKiller) {
            s = ChampionLevelUpEngine.applyPlayerLevelUpRelicsAndPowers(s, listOf("card_fiora"), logs)
        }
    }
    val killer = (if (isPlayerKiller) s.playerBoard else s.enemyBoard).find { it.instanceId == killerId }
    if (killer != null && !killer.isSilenced && killer.template.id == "card_camavoran_dragon") {
        s = if (isPlayerKiller) {
            dealDamageToEnemyNexus(s, 1, logs)
        } else {
            dealDamageToPlayerNexus(s, 1, logs)
        }
        s = applyLifesteal(s, forPlayer = isPlayerKiller, dmg = 1)
        logs.add("${killer.template.name} tiêu diệt kẻ địch, hút 1 Máu từ Nhà Chính đối phương!")
    }
    if (fioraInstantWin && fioraKillsReached >= 4) {
        s = if (isPlayerKiller) {
            logs.add("★ Fiora đạt 4/4 hạ gục — lập tức trừ hết máu Nhà Chính địch!")
            s.copy(enemyNexusHp = 0)
        } else {
            logs.add("★ Fiora đạt 4/4 hạ gục — lập tức trừ hết máu Nhà Chính của bạn!")
            s.copy(playerNexusHp = 0)
        }
        s = checkGameOver(s)
    }
    return s
}

internal fun applyLifesteal(state: CombatState, forPlayer: Boolean, dmg: Int): CombatState {
    if (dmg <= 0) return state
    return if (forPlayer) {
        state.copy(playerNexusHp = minOf(state.playerMaxHp, state.playerNexusHp + dmg))
    } else {
        state.copy(enemyNexusHp = minOf(state.enemyMaxHp, state.enemyNexusHp + dmg))
    }
}

internal fun damageUnit(
    state: CombatState,
    unitId: String,
    isEnemy: Boolean,
    damage: Int,
    isSpell: Boolean = false,
    fromAllyEffect: Boolean = false,
    logs: MutableList<String>,
    rng: Random = Random.Default
): CombatState = damageUnitWithResult(state, unitId, isEnemy, damage, isSpell, fromAllyEffect, logs, rng).first

internal fun damageUnitWithResult(
    state: CombatState,
    unitId: String,
    isEnemy: Boolean,
    damage: Int,
    isSpell: Boolean = false,
    fromAllyEffect: Boolean = false,
    logs: MutableList<String>,
    rng: Random = Random.Default
): Pair<CombatState, Int> {
    if (damage <= 0) return state to 0
    val activeRng = CombatEngine.resolveRng(state, rng)
    val board = if (isEnemy) state.enemyBoard else state.playerBoard
    val target = board.find { it.instanceId == unitId } ?: return state to 0

    if (!isEnemy && target.template.id == "card_guardian_follower" && !target.isSilenced && fromAllyEffect) {
        logs.add("${target.template.name} miễn nhiễm sát thương từ bài phép/Kỹ Năng đồng minh.")
        return state to 0
    }

    if (isSpell && !fromAllyEffect && target.hasSpellShield) {
        val updated = board.map {
            if (it.instanceId == unitId) it.copy(hasSpellShield = false, keywords = it.keywords - Keyword.SPELLSHIELD) else it
        }
        logs.add("Khiên Phép của ${target.template.name} đã hóa giải bài phép!")
        val next = if (isEnemy) state.copy(enemyBoard = updated) else state.copy(playerBoard = updated)
        return next to 0
    }

    if (!target.isSilenced && target.attachedItems.any { it.cannotTakeDamageOrDie }) {
        logs.add("Phước Lành Zhonya: ${target.template.name} không thể nhận sát thương!")
        return state to 0
    }

    if (target.hasBarrier) {
        val updated = board.map {
            if (it.instanceId == unitId) {
                it.copy(hasBarrier = false)
            } else it
        }
        logs.add("Lá Chắn của ${target.template.name} đã đỡ sát thương!")
        val next = if (isEnemy) state.copy(enemyBoard = updated) else state.copy(playerBoard = updated)
        return next to 0
    }

    val agitatedBonus = if (target.keywords.contains(Keyword.AGITATED)) 1 else 0
    val rawDamage = damage + agitatedBonus
    val afterTough = if (target.keywords.contains(Keyword.TOUGH)) maxOf(0, rawDamage - 1) else rawDamage
    val crystallizeMult = if (isEnemy && target.effectivePower == 0 && state.championId == "champ_anivia" && state.starLevel >= 6) 2 else 1
    val actualDmg = afterTough * crystallizeMult
    if (actualDmg <= 0) return state to 0
    val newHp = target.health - actualDmg

    if (newHp <= 0) {
        return removeUnit(state, unitId, isEnemy, logs, activeRng) to actualDmg
    } else {
        var newPow = target.power
        var updatedMaxHp = target.maxHealth
        var finalHp = newHp

        if (isEnemy) {
            newPow = PowerResolver.onEnemyDamagedPowerReduction(state, newPow, actualDmg)
            if (actualDmg > 0 && RoundEngine.canonicalEnemyPowerKey(state.encounterNode.enemyPowerTitle) == "DEMACIA_FORTITUDE") {
                newPow += 1
                finalHp += 1
                updatedMaxHp += 1
                logs.add("Lá Chắn Thép Demacia: ${target.template.name} sống sót và nhận +1|+1!")
            }
        }
        if (!isEnemy && actualDmg > 0 && state.championId == "champ_anivia" && state.starLevel >= 4) {
            newPow += 1
            finalHp += 1
            updatedMaxHp += 1
            logs.add("Bền Bỉ (4★): ${target.template.name} sống sót qua sát thương và nhận +1|+1!")
        }
        if (!isEnemy && actualDmg > 0 && state.championId == "champ_tahm_kench" && state.starLevel >= 1) {
            val starBuff = if (state.starLevel >= 3) 2 else 1
            newPow += starBuff
            finalHp += starBuff
            updatedMaxHp += starBuff
            val powerName = if (state.starLevel >= 3) "Dã Tâm Trừng Phạt II (3★)" else "Dã Tâm Trừng Phạt (1★)"
            logs.add("$powerName: ${target.template.name} sống sót qua sát thương và nhận +$starBuff|+$starBuff!")
        }
        var extraGrantedKws = target.keywords
        if (!isEnemy && actualDmg > 0 && target.template.isChampion) {
            val buckleCount = state.equippedRelics.count { it.id == "R0019" }
            if (buckleCount > 0) {
                val buff = 2 * buckleCount
                newPow += buff
                finalHp += buff
                updatedMaxHp += buff
                logs.add("The Berserker's Buckle: ${target.template.name} nhận +$buff|+$buff!")
            }
            val plateCount = state.equippedRelics.count { it.id == "R0159" }
            if (plateCount > 0) {
                val buff = 3 * plateCount
                newPow += buff
                finalHp += buff
                updatedMaxHp += buff
                extraGrantedKws = extraGrantedKws + Keyword.sharablePool.random(activeRng)
                logs.add("Sentinel's Plate: ${target.template.name} nhận +$buff|+$buff và từ khóa mới!")
            }
        }

        val updated = board.map {
            if (it.instanceId == unitId) {
                it.copy(
                    health = finalHp,
                    maxHealth = updatedMaxHp,
                    power = newPow,
                    keywords = extraGrantedKws,
                    disguisedAs = if (actualDmg > 0) null else it.disguisedAs
                )
            } else it
        }
        var s = if (isEnemy) state.copy(enemyBoard = updated) else state.copy(playerBoard = updated)

        if (actualDmg > 0 && target.template.id == "card_mortal_prophet" && !target.isSilenced) {
            if (!isEnemy) {
                s = dealDamageToEnemyNexus(s, 1, logs)
                logs.add("Tiên Tri Chết Chóc sống sót: Gây 1 sát thương lên Nhà Chính địch!")
            } else {
                s = dealDamageToPlayerNexus(s, 1, logs)
            }
        }
        return CombatEngine.advanceRngStep(s, rng) to actualDmg
    }
}

internal fun dealDamageToEnemyNexus(state: CombatState, dmg: Int, logs: MutableList<String>): CombatState {
    if (dmg <= 0) return state
    var s = state.copy(
        enemyNexusHp = maxOf(0, state.enemyNexusHp - dmg),
        playerPlunderActive = true
    )
    s = PowerResolver.onEnemyNexusDamaged(s)
    return checkGameOver(s)
}

internal fun dealDamageToPlayerNexus(state: CombatState, dmg: Int, logs: MutableList<String>): CombatState {
    if (dmg <= 0) return state
    val hasNexusTough = state.equippedRelics.any { it.nexusTough } || PowerResolver.hasNexusToughPower(state)
    val effectiveDmg = if (hasNexusTough) maxOf(0, dmg - 1) else dmg
    if (effectiveDmg <= 0) return state
    val s = state.copy(playerNexusHp = maxOf(0, state.playerNexusHp - effectiveDmg))
    return checkGameOver(s)
}

internal fun checkGameOver(state: CombatState): CombatState {
    return when {
        state.enemyNexusHp <= 0 -> state.copy(phase = CombatPhase.GAME_OVER, playerWon = true)
        state.playerNexusHp <= 0 -> state.copy(phase = CombatPhase.GAME_OVER, playerWon = false)
        else -> state
    }
}
