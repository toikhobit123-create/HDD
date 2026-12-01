package com.example.engine

import com.example.model.CardCatalog
import com.example.model.CardEffectType
import com.example.model.CardTemplate
import com.example.model.CardType
import com.example.model.Keyword
import com.example.model.KeywordCategory
import com.example.model.Region
import com.example.model.UnitOnBoard
import kotlin.random.Random

internal fun resolveSingleSpellEffect(
    state: CombatState,
    card: CardTemplate,
    sourceIsPlayer: Boolean,
    bonusDmg: Int = 0,
    logs: MutableList<String>,
    targetUnitId: String? = null,
    rng: Random = Random.Default
): CombatState {
    var s = state
    val activeRng = CombatEngine.resolveRng(s, rng)
    val dmg = calculateFinalDamage(card.effectValue, card, s, sourceIsPlayer, bonusDmg)

    when (card.effectType) {
        CardEffectType.DEAL_DAMAGE_ANY -> {
            if (targetUnitId == "ENEMY_NEXUS" || (sourceIsPlayer && targetUnitId == "NEXUS")) {
                s = CombatResolutionEngine.dealDamageToEnemyNexus(s, dmg, logs)
                logs.add("${card.name} gây $dmg sát thương lên Nhà Chính địch.")
            } else if (targetUnitId == "PLAYER_NEXUS" || (!sourceIsPlayer && targetUnitId == "NEXUS")) {
                s = CombatResolutionEngine.dealDamageToPlayerNexus(s, dmg, logs)
                logs.add("${card.name} của địch gây $dmg sát thương lên Nhà Chính của bạn.")
            } else if (targetUnitId != null) {
                val onEnemy = s.enemyBoard.any { it.instanceId == targetUnitId }
                val onPlayer = s.playerBoard.any { it.instanceId == targetUnitId }
                if (onEnemy) {
                    if (!sourceIsPlayer) {
                        s = triggerFatedOnTarget(s, targetUnitId, sourceIsPlayer = false, logs = logs)
                    }
                    s = CombatResolutionEngine.damageUnit(s, targetUnitId, isEnemy = true, damage = dmg, isSpell = true, fromAllyEffect = !sourceIsPlayer, logs = logs, rng = activeRng)
                    logs.add("${card.name} gây $dmg sát thương.")
                } else if (onPlayer) {
                    if (sourceIsPlayer) {
                        s = triggerFatedOnTarget(s, targetUnitId, sourceIsPlayer = true, logs = logs)
                    }
                    s = CombatResolutionEngine.damageUnit(s, targetUnitId, isEnemy = false, damage = dmg, isSpell = true, fromAllyEffect = sourceIsPlayer, logs = logs, rng = activeRng)
                    logs.add("${card.name} gây $dmg sát thương.")
                } else {
                    logs.add("${card.name} bị mất mục tiêu nên vô hiệu!")
                }
            } else if (sourceIsPlayer && isBurstDirectNexusDamageSpell(card)) {
                s = CombatResolutionEngine.dealDamageToEnemyNexus(s, dmg, logs)
                logs.add("${card.name} gây $dmg sát thương lên Nhà Chính địch.")
            } else if (sourceIsPlayer) {
                val target = s.enemyBoard.minByOrNull { it.health }
                if (target != null) {
                    s = CombatResolutionEngine.damageUnit(s, target.instanceId, isEnemy = true, damage = dmg, isSpell = true, fromAllyEffect = false, logs = logs, rng = activeRng)
                } else {
                    s = CombatResolutionEngine.dealDamageToEnemyNexus(s, dmg, logs)
                }
                logs.add("${card.name} gây $dmg sát thương.")
            } else {
                val target = s.playerBoard.minByOrNull { it.health }
                if (target != null) {
                    s = CombatResolutionEngine.damageUnit(s, target.instanceId, isEnemy = false, damage = dmg, isSpell = true, fromAllyEffect = false, logs = logs, rng = activeRng)
                } else {
                    s = CombatResolutionEngine.dealDamageToPlayerNexus(s, dmg, logs)
                }
                logs.add("${card.name} của địch gây $dmg sát thương.")
            }
        }
        CardEffectType.DEAL_DAMAGE_NEXUS -> {
            if (sourceIsPlayer) {
                s = CombatResolutionEngine.dealDamageToEnemyNexus(s, dmg, logs)
                logs.add("${card.name} gây $dmg sát thương lên Nhà Chính địch.")
            } else {
                s = CombatResolutionEngine.dealDamageToPlayerNexus(s, dmg, logs)
                logs.add("${card.name} của địch gây $dmg sát thương lên Nhà Chính của bạn.")
            }
        }
        CardEffectType.DEAL_DAMAGE_UNIT_AND_NEXUS -> {
            if (sourceIsPlayer) {
                s = CombatResolutionEngine.dealDamageToEnemyNexus(s, dmg, logs)
                s.enemyBoard.toList().forEach { enemy ->
                    s = CombatResolutionEngine.damageUnit(s, enemy.instanceId, isEnemy = true, damage = maxOf(2, dmg / 2), isSpell = true, fromAllyEffect = false, logs = logs, rng = activeRng)
                }
                logs.add("${card.name} bắn $dmg lên Nhà Chính & toàn bộ quân địch!")
            } else {
                s = CombatResolutionEngine.dealDamageToPlayerNexus(s, dmg, logs)
                s.playerBoard.toList().forEach { ally ->
                    s = CombatResolutionEngine.damageUnit(s, ally.instanceId, isEnemy = false, damage = maxOf(2, dmg / 2), isSpell = true, fromAllyEffect = false, logs = logs, rng = activeRng)
                }
                logs.add("${card.name} của địch bắn $dmg lên Nhà Chính & quân của bạn!")
            }
        }
        CardEffectType.STUN_TARGET -> {
            val targetIsEnemy = sourceIsPlayer
            val targetBoard = if (targetIsEnemy) s.enemyBoard else s.playerBoard
            val target = if (targetUnitId != null) {
                targetBoard.find { it.instanceId == targetUnitId }
            } else {
                targetBoard.maxByOrNull { it.effectivePower }
            }
            val resolvedTarget = if (targetUnitId != null && target == null) {
                logs.add("${card.name} bị mất mục tiêu nên vô hiệu!")
                false
            } else if (target != null) {
                s = CombatResolutionEngine.stunUnit(s, target.instanceId, isEnemy = targetIsEnemy, isSpell = true, fromAllyEffect = false, logs = logs)
                true
            } else {
                false
            }
            if (card.id == "card_concussive_palm" && (targetUnitId == null || resolvedTarget)) {
                val tailTmpl = CardCatalog.getCard("card_tail_of_the_dragon")
                if (sourceIsPlayer && s.playerBoard.size < 6) {
                    s = summonPlayerUnit(s, RoundEngine.createHandInstance(tailTmpl), logs, rng = activeRng).first
                } else if (!sourceIsPlayer && s.enemyBoard.size < 6) {
                    s = summonEnemyUnitFromPool(s, tailTmpl, spendMana = 0, logs = logs, rng = activeRng)
                }
            }
        }
        CardEffectType.FROSTBITE_TARGET -> {
            val targetIsEnemy = sourceIsPlayer
            val targetBoard = if (targetIsEnemy) s.enemyBoard else s.playerBoard
            val target = if (targetUnitId != null) {
                targetBoard.find { it.instanceId == targetUnitId }
            } else {
                targetBoard.filter { !it.isFrostbitten }.maxByOrNull { it.effectivePower }
                    ?: targetBoard.maxByOrNull { it.effectivePower }
            }
            if (targetUnitId != null && target == null) {
                logs.add("${card.name} bị mất mục tiêu nên vô hiệu!")
            } else if (target != null) {
                s = CombatResolutionEngine.frostbiteUnit(s, target.instanceId, isEnemy = targetIsEnemy, isSpell = true, fromAllyEffect = false, logs = logs)
            }
        }
        CardEffectType.RECALL_OR_STUN -> {
            val targetIsEnemy = sourceIsPlayer
            val targetBoard = if (targetIsEnemy) s.enemyBoard else s.playerBoard
            val target = if (targetUnitId != null) {
                targetBoard.find { it.instanceId == targetUnitId }
            } else {
                targetBoard.maxByOrNull { it.effectivePower }
            }
            if (targetUnitId != null && target == null) {
                logs.add("${card.name} bị mất mục tiêu nên vô hiệu!")
            } else if (target != null) {
                s = CombatResolutionEngine.recallUnit(s, target.instanceId, isEnemy = targetIsEnemy, isSpell = true, fromAllyEffect = false, logs = logs)
            }
        }
        CardEffectType.GIVE_BARRIER_AND_DRAW -> {
            val allyBoard = if (sourceIsPlayer) s.playerBoard else s.enemyBoard
            val chosenAlly = if (targetUnitId != null) {
                allyBoard.find { it.instanceId == targetUnitId }
            } else {
                allyBoard.maxByOrNull { it.effectivePower }
            }
            if (chosenAlly != null) {
                if (targetUnitId != null) {
                    s = triggerFatedOnTarget(s, chosenAlly.instanceId, sourceIsPlayer = sourceIsPlayer, logs = logs)
                }
                s = if (sourceIsPlayer) {
                    s.copy(playerBoard = s.playerBoard.map {
                        if (it.instanceId == chosenAlly.instanceId) it.copy(hasBarrier = true) else it
                    })
                } else {
                    s.copy(enemyBoard = s.enemyBoard.map {
                        if (it.instanceId == chosenAlly.instanceId) it.copy(hasBarrier = true) else it
                    })
                }
                if (sourceIsPlayer) {
                    s = RoundEngine.refreshEvolveAndSeenKeywords(s, logs)
                }
            }
            s = if (sourceIsPlayer) {
                logs.add("${card.name} ban Lá Chắn và rút 1 lá.")
                RoundEngine.drawPlayerCard(s, activeRng)
            } else {
                logs.add("${card.name} của địch ban Lá Chắn và rút 1 lá.")
                RoundEngine.drawEnemyCard(s, activeRng)
            }
        }
        CardEffectType.RALLY_AND_SHIELD -> {
            val allyBoard = if (sourceIsPlayer) s.playerBoard else s.enemyBoard
            val top = if (targetUnitId != null) {
                allyBoard.find { it.instanceId == targetUnitId }
            } else {
                allyBoard.maxByOrNull { it.effectivePower }
            }
            if (sourceIsPlayer) {
                top?.let { chosen ->
                    if (targetUnitId != null) {
                        s = triggerFatedOnTarget(s, chosen.instanceId, sourceIsPlayer = true, logs = logs)
                    }
                    s = s.copy(playerBoard = s.playerBoard.map {
                        if (it.instanceId == chosen.instanceId) it.copy(hasBarrier = true) else it
                    })
                    s = RoundEngine.refreshEvolveAndSeenKeywords(s, logs)
                }
                s = RoundEngine.grantPlayerAttackToken(s, logs, card.name)
                logs.add("${card.name} kích hoạt Sẵn Sàng Tấn Công (Rally)!")
            } else {
                top?.let { chosen ->
                    if (targetUnitId != null) {
                        s = triggerFatedOnTarget(s, chosen.instanceId, sourceIsPlayer = false, logs = logs)
                    }
                    s = s.copy(enemyBoard = s.enemyBoard.map {
                        if (it.instanceId == chosen.instanceId) it.copy(hasBarrier = true) else it
                    })
                }
                s = s.copy(enemyHasAttackToken = true)
                logs.add("${card.name} của địch kích hoạt Tập Hợp!")
            }
        }
        CardEffectType.SINGLE_COMBAT_STRIKE -> {
            val parts = targetUnitId?.split("|")
            val ally = when {
                parts != null && parts.size == 2 -> {
                    if (sourceIsPlayer) s.playerBoard.find { it.instanceId == parts[0] }
                    else s.enemyBoard.find { it.instanceId == parts[0] }
                }
                sourceIsPlayer -> s.playerBoard.maxByOrNull { it.strikePower }
                else -> s.enemyBoard.maxByOrNull { it.strikePower }
            }
            val enemy = when {
                parts != null && parts.size == 2 -> {
                    if (sourceIsPlayer) s.enemyBoard.find { it.instanceId == parts[1] }
                    else s.playerBoard.find { it.instanceId == parts[1] }
                }
                targetUnitId != null -> {
                    if (sourceIsPlayer) s.enemyBoard.find { it.instanceId == targetUnitId }
                    else s.playerBoard.find { it.instanceId == targetUnitId }
                }
                sourceIsPlayer -> s.enemyBoard.minByOrNull { it.health }
                else -> s.playerBoard.minByOrNull { it.health }
            }
            if (ally != null && enemy != null) {
                if (enemy.hasSpellShield) {
                    s = if (sourceIsPlayer) {
                        s.copy(enemyBoard = s.enemyBoard.map {
                            if (it.instanceId == enemy.instanceId) it.copy(hasSpellShield = false, keywords = it.keywords - Keyword.SPELLSHIELD) else it
                        })
                    } else {
                        s.copy(playerBoard = s.playerBoard.map {
                            if (it.instanceId == enemy.instanceId) it.copy(hasSpellShield = false, keywords = it.keywords - Keyword.SPELLSHIELD) else it
                        })
                    }
                    logs.add("Khiên Phép của ${enemy.template.name} đã hóa giải Đấu Tay Đôi!")
                } else {
                    val allyStrikeDmg = ally.strikePower
                    val enemyStrikeDmg = enemy.strikePower
                    s = CombatResolutionEngine.performNonCombatStrike(
                        state = s,
                        strikerId = ally.instanceId,
                        strikerIsPlayer = sourceIsPlayer,
                        targetId = enemy.instanceId,
                        targetIsEnemy = sourceIsPlayer,
                        overrideDamage = allyStrikeDmg,
                        strikerSnapshot = ally,
                        deferStrikeHook = true,
                        logs = logs,
                        rng = activeRng
                    )
                    s = CombatResolutionEngine.performNonCombatStrike(
                        state = s,
                        strikerId = enemy.instanceId,
                        strikerIsPlayer = !sourceIsPlayer,
                        targetId = ally.instanceId,
                        targetIsEnemy = !sourceIsPlayer,
                        overrideDamage = enemyStrikeDmg,
                        strikerSnapshot = enemy,
                        deferStrikeHook = true,
                        logs = logs,
                        rng = activeRng
                    )
                    if (allyStrikeDmg > 0) {
                        s = CombatResolutionEngine.onUnitStrike(s, ally.instanceId, isPlayerStriker = sourceIsPlayer, hitNexus = false, logs = logs)
                    }
                    if (enemyStrikeDmg > 0) {
                        s = CombatResolutionEngine.onUnitStrike(s, enemy.instanceId, isPlayerStriker = !sourceIsPlayer, hitNexus = false, logs = logs)
                    }
                    logs.add("Đấu Tay Đôi: ${ally.template.name} & ${enemy.template.name} giao đấu!")
                }
            } else if (targetUnitId != null) {
                logs.add("${card.name} bị mất mục tiêu nên vô hiệu!")
            }
        }
        CardEffectType.PREDICT_DRAW -> {
            if (sourceIsPlayer) {
                s = RoundEngine.drawPlayerCard(s, activeRng)
                logs.add("Thủ Thuật Thời Gian Tiên Đoán và rút 1 lá.")
            } else {
                s = RoundEngine.drawEnemyCard(s, activeRng)
                logs.add("Thủ Thuật Thời Gian của địch rút 1 lá.")
            }
        }
        CardEffectType.PLANT_CHIMES -> {
            if (sourceIsPlayer) {
                val updatedPile = s.playerDrawPile.toMutableList()
                repeat(minOf(card.effectValue, updatedPile.size)) {
                    val idx = activeRng.nextInt(updatedPile.size)
                    updatedPile[idx] = updatedPile[idx].copy(hasChimeBoon = true)
                }
                s = s.copy(playerDrawPile = updatedPile)
                if (s.playerBoard.isNotEmpty()) {
                    val top = s.playerBoard.first()
                    s = s.copy(playerBoard = s.playerBoard.map {
                        if (it.instanceId == top.instanceId) it.copy(power = it.power + 1, health = it.health + 1, maxHealth = it.maxHealth + 1) else it
                    })
                }
                logs.add("Gieo ${card.effectValue} Chuông vào bộ bài!")
            }
        }
        CardEffectType.PLANT_PUFFCAPS -> {
            if (sourceIsPlayer) {
                s = s.copy(enemyDeckTrapsCount = s.enemyDeckTrapsCount + card.effectValue)
                logs.add("Gieo ${card.effectValue} Bẫy Nấm Độc vào bộ bài địch!")
            } else {
                val updatedPile = s.playerDrawPile.toMutableList()
                repeat(minOf(card.effectValue, updatedPile.size)) {
                    val idx = activeRng.nextInt(updatedPile.size)
                    updatedPile[idx] = updatedPile[idx].copy(hasPuffcapTrap = updatedPile[idx].hasPuffcapTrap + 1)
                }
                s = s.copy(playerDrawPile = updatedPile)
                logs.add("Địch gieo ${card.effectValue} Nấm Độc vào bộ bài bạn!")
            }
        }
        CardEffectType.FROSTBITE_TWO -> {
            val targetIsEnemy = sourceIsPlayer
            val targetBoard = if (targetIsEnemy) s.enemyBoard else s.playerBoard
            val requestedIds = targetUnitId
                ?.split("|")
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                ?.distinct()
                .orEmpty()
            if (targetBoard.isNotEmpty()) {
                val targets = if (requestedIds.isNotEmpty()) {
                    requestedIds.mapNotNull { id -> targetBoard.find { it.instanceId == id } }.take(2)
                } else {
                    targetBoard
                        .sortedWith(compareBy<UnitOnBoard> { it.isFrostbitten }.thenByDescending { it.effectivePower })
                        .take(2)
                }
                if (requestedIds.isNotEmpty() && targets.isEmpty()) {
                    logs.add("${card.name} bị mất mục tiêu nên phần Đóng Băng vô hiệu!")
                } else {
                    targets.forEach { t ->
                        s = CombatResolutionEngine.frostbiteUnit(s, t.instanceId, isEnemy = targetIsEnemy, isSpell = true, fromAllyEffect = false, logs = logs)
                    }
                }
            }
            s = if (sourceIsPlayer) RoundEngine.drawPlayerCard(s, activeRng) else RoundEngine.drawEnemyCard(s, activeRng)
        }
        CardEffectType.ANIVIA_CHAMPION_SPELL -> {
            val targetIsEnemy = sourceIsPlayer
            val targetBoard = if (targetIsEnemy) s.enemyBoard else s.playerBoard
            val requestedIds = targetUnitId
                ?.split("|")
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                ?.distinct()
                .orEmpty()
            if (targetBoard.isNotEmpty()) {
                val targets = if (requestedIds.isNotEmpty()) {
                    requestedIds.mapNotNull { id -> targetBoard.find { it.instanceId == id } }.take(2)
                } else {
                    targetBoard
                        .sortedWith(compareBy<UnitOnBoard> { it.isFrostbitten }.thenByDescending { it.effectivePower })
                        .take(2)
                }
                if (requestedIds.isNotEmpty() && targets.isEmpty()) {
                    logs.add("${card.name} bị mất mục tiêu nên phần Đóng Băng vô hiệu!")
                } else {
                    targets.forEach { t ->
                        s = CombatResolutionEngine.frostbiteUnit(s, t.instanceId, isEnemy = targetIsEnemy, isSpell = true, fromAllyEffect = false, logs = logs)
                    }
                }
            }
            if (sourceIsPlayer) {
                val aniviaCopy = RoundEngine.createHandInstance(CardCatalog.getCard("card_anivia"), isFleeting = false, isCreated = true)
                val pile = s.playerDrawPile.toMutableList()
                val insertIdx = if (pile.isEmpty()) 0 else activeRng.nextInt(pile.size + 1)
                pile.add(insertIdx, aniviaCopy)
                s = s.copy(playerDrawPile = pile)
                logs.add("Anivia: Cuồng Phong tráo 1 Anivia vào bộ bài!")
            }
        }
        CardEffectType.GLACIAL_STORM_SKILL -> {
            if (sourceIsPlayer) {
                s.enemyBoard.toList().forEach { enemy ->
                    s = CombatResolutionEngine.damageUnit(s, enemy.instanceId, isEnemy = true, damage = dmg, isSpell = true, fromAllyEffect = false, logs = logs, rng = activeRng)
                }
                s = CombatResolutionEngine.dealDamageToEnemyNexus(s, dmg, logs)
                logs.add("${card.name} gây $dmg sát thương lên toàn bộ kẻ địch & Nhà Chính địch!")
            } else {
                s.playerBoard.toList().forEach { ally ->
                    s = CombatResolutionEngine.damageUnit(s, ally.instanceId, isEnemy = false, damage = dmg, isSpell = true, fromAllyEffect = false, logs = logs, rng = activeRng)
                }
                s = CombatResolutionEngine.dealDamageToPlayerNexus(s, dmg, logs)
                logs.add("${card.name} của địch gây $dmg sát thương lên quân bạn & Nhà Chính!")
            }
        }
        CardEffectType.WINGS_OF_CRYOPHOENIX -> {
            val isExempt: (UnitOnBoard) -> Boolean = { u ->
                u.template.isChampion || u.template.id == "card_wild_mystics"
            }
            if (sourceIsPlayer) {
                s.enemyBoard.toList().filterNot(isExempt).forEach { enemy ->
                    s = CombatResolutionEngine.damageUnit(s, enemy.instanceId, isEnemy = true, damage = dmg, isSpell = true, fromAllyEffect = false, logs = logs, rng = activeRng)
                }
                s.playerBoard.toList().filterNot(isExempt).forEach { ally ->
                    s = CombatResolutionEngine.damageUnit(s, ally.instanceId, isEnemy = false, damage = dmg, isSpell = true, fromAllyEffect = true, logs = logs, rng = activeRng)
                }
                logs.add("Đôi Cánh Phượng Hoàng Băng gây $dmg sát thương lên tất cả bài quân (trừ Anh Hùng & Thầy Tu Hoang Dã).")
            } else {
                s.playerBoard.toList().filterNot(isExempt).forEach { ally ->
                    s = CombatResolutionEngine.damageUnit(s, ally.instanceId, isEnemy = false, damage = dmg, isSpell = true, fromAllyEffect = false, logs = logs, rng = activeRng)
                }
                s.enemyBoard.toList().filterNot(isExempt).forEach { enemy ->
                    s = CombatResolutionEngine.damageUnit(s, enemy.instanceId, isEnemy = true, damage = dmg, isSpell = true, fromAllyEffect = true, logs = logs, rng = activeRng)
                }
            }
        }
        CardEffectType.SUMMON_TWO_GIANTS -> {
            val count = maxOf(1, card.effectValue)
            if (sourceIsPlayer) {
                repeat(count) {
                    if (s.playerBoard.size < 6) {
                        val giant = CardCatalog.giantFollowersPool.random(activeRng)
                        s = summonPlayerUnit(s, RoundEngine.createHandInstance(giant), logs, rng = activeRng).first
                    }
                }
                logs.add("Khổng Lồ Chạm Trán triệu hồi các tùy tùng Khổng Lồ Freljord!")
            } else {
                repeat(count) {
                    if (s.enemyBoard.size < 6) {
                        val giant = CardCatalog.giantFollowersPool.random(activeRng)
                        s = summonEnemyUnitFromPool(s, giant, spendMana = 0, logs = logs, rng = activeRng)
                    }
                }
            }
        }
        CardEffectType.DRAIN -> {
            if (targetUnitId == "ENEMY_NEXUS" || (sourceIsPlayer && targetUnitId == "NEXUS")) {
                s = CombatResolutionEngine.dealDamageToEnemyNexus(s, dmg, logs)
                s = CombatResolutionEngine.applyLifesteal(s, forPlayer = sourceIsPlayer, dmg = dmg)
                logs.add("${card.name} Hút Cạn $dmg sát thương từ Nhà Chính địch.")
            } else if (targetUnitId == "PLAYER_NEXUS" || (!sourceIsPlayer && targetUnitId == "NEXUS")) {
                s = CombatResolutionEngine.dealDamageToPlayerNexus(s, dmg, logs)
                s = CombatResolutionEngine.applyLifesteal(s, forPlayer = sourceIsPlayer, dmg = dmg)
                logs.add("${card.name} của địch Hút Cạn $dmg sát thương từ Nhà Chính của bạn.")
            } else if (targetUnitId != null) {
                val onEnemy = s.enemyBoard.any { it.instanceId == targetUnitId }
                val onPlayer = s.playerBoard.any { it.instanceId == targetUnitId }
                if (onEnemy || onPlayer) {
                    val targetIsEnemy = onEnemy
                    if (targetIsEnemy && !sourceIsPlayer) {
                        s = triggerFatedOnTarget(s, targetUnitId, sourceIsPlayer = false, logs = logs)
                    } else if (!targetIsEnemy && sourceIsPlayer) {
                        s = triggerFatedOnTarget(s, targetUnitId, sourceIsPlayer = true, logs = logs)
                    }
                    val fromAlly = (targetIsEnemy && !sourceIsPlayer) || (!targetIsEnemy && sourceIsPlayer)
                    val (afterHit, actualDealt) = CombatResolutionEngine.damageUnitWithResult(
                        state = s,
                        unitId = targetUnitId,
                        isEnemy = targetIsEnemy,
                        damage = dmg,
                        isSpell = true,
                        fromAllyEffect = fromAlly,
                        logs = logs,
                        rng = activeRng
                    )
                    s = CombatResolutionEngine.applyLifesteal(afterHit, forPlayer = sourceIsPlayer, dmg = actualDealt)
                    logs.add("${card.name} Hút Cạn gây $actualDealt sát thương thực tế.")
                } else {
                    logs.add("${card.name} bị mất mục tiêu nên vô hiệu!")
                }
            } else {
                val target = if (sourceIsPlayer) s.enemyBoard.minByOrNull { it.health } else s.playerBoard.minByOrNull { it.health }
                if (target != null) {
                    val (afterHit, actualDealt) = CombatResolutionEngine.damageUnitWithResult(
                        state = s,
                        unitId = target.instanceId,
                        isEnemy = sourceIsPlayer,
                        damage = dmg,
                        isSpell = true,
                        fromAllyEffect = false,
                        logs = logs,
                        rng = activeRng
                    )
                    s = CombatResolutionEngine.applyLifesteal(afterHit, forPlayer = sourceIsPlayer, dmg = actualDealt)
                } else {
                    if (sourceIsPlayer) s = CombatResolutionEngine.dealDamageToEnemyNexus(s, dmg, logs)
                    else s = CombatResolutionEngine.dealDamageToPlayerNexus(s, dmg, logs)
                    s = CombatResolutionEngine.applyLifesteal(s, forPlayer = sourceIsPlayer, dmg = dmg)
                }
                logs.add("${card.name} kích hoạt Hút Cạn.")
            }
        }
        CardEffectType.RALLY -> {
            if (sourceIsPlayer) {
                s = RoundEngine.grantPlayerAttackToken(s, logs, card.name)
            } else {
                s = s.copy(enemyHasAttackToken = true)
            }
            logs.add("${card.name} kích hoạt Tập Hợp!")
        }
        CardEffectType.BREAKOUT_EFFECT -> {
            val boost = maxOf(1, card.effectValue)
            if (sourceIsPlayer) {
                val nextPow = s.roundTempPowerBuffs.toMutableMap()
                val nextKws = s.roundTempKeywords.toMutableMap()
                s = s.copy(
                    playerBoard = s.playerBoard.map { u ->
                        if (u.template.type != CardType.LANDMARK) {
                            nextPow[u.instanceId] = (nextPow[u.instanceId] ?: 0) + boost
                            if (!u.keywords.contains(Keyword.OVERWHELM)) {
                                nextKws[u.instanceId] = (nextKws[u.instanceId] ?: emptySet()) + Keyword.OVERWHELM
                            }
                            u.copy(
                                power = u.power + boost,
                                keywords = u.keywords + Keyword.OVERWHELM
                            )
                        } else u
                    },
                    roundTempPowerBuffs = nextPow,
                    roundTempKeywords = nextKws
                )
                s = RoundEngine.refreshEvolveAndSeenKeywords(s, logs)
                logs.add("${card.name}: Toàn bộ đồng minh nhận +$boost|+0 và Áp Đảo trong vòng này!")
            } else {
                val nextPow = s.roundTempPowerBuffs.toMutableMap()
                val nextKws = s.roundTempKeywords.toMutableMap()
                s = s.copy(
                    enemyBoard = s.enemyBoard.map { u ->
                        if (u.template.type != CardType.LANDMARK) {
                            nextPow[u.instanceId] = (nextPow[u.instanceId] ?: 0) + boost
                            if (!u.keywords.contains(Keyword.OVERWHELM)) {
                                nextKws[u.instanceId] = (nextKws[u.instanceId] ?: emptySet()) + Keyword.OVERWHELM
                            }
                            u.copy(
                                power = u.power + boost,
                                keywords = u.keywords + Keyword.OVERWHELM
                            )
                        } else u
                    },
                    roundTempPowerBuffs = nextPow,
                    roundTempKeywords = nextKws
                )
                s.enemyBoard.filter { it.template.type != CardType.LANDMARK }.map { it.instanceId }.forEach { id ->
                    s = grantEnemyRoyalStrengthIfEligible(s, id, logs)
                }
            }
        }
        CardEffectType.ASTRAL_DIFFUSION_EFFECT -> {
            val boost = maxOf(1, card.effectValue)
            if (sourceIsPlayer) {
                s = s.copy(playerBoard = s.playerBoard.map { u ->
                    if (u.template.type != CardType.LANDMARK) {
                        val kw = Keyword.sharablePool.filterNot { it in u.keywords }.randomOrNull(activeRng)
                            ?: Keyword.sharablePool.random(activeRng)
                        u.copy(
                            power = u.power + boost,
                            health = u.health + boost,
                            maxHealth = u.maxHealth + boost,
                            keywords = u.keywords + kw
                        )
                    } else u
                })
                s = RoundEngine.refreshEvolveAndSeenKeywords(s, logs)
                logs.add("${card.name}: Toàn bộ đồng minh nhận +$boost|+$boost và 1 từ khóa ngẫu nhiên!")
            } else {
                s = s.copy(enemyBoard = s.enemyBoard.map { u ->
                    if (u.template.type != CardType.LANDMARK) {
                        val kw = Keyword.sharablePool.random(activeRng)
                        u.copy(
                            power = u.power + boost,
                            health = u.health + boost,
                            maxHealth = u.maxHealth + boost,
                            keywords = u.keywords + kw
                        )
                    } else u
                })
                s.enemyBoard.filter { it.template.type != CardType.LANDMARK }.map { it.instanceId }.forEach { id ->
                    s = grantEnemyRoyalStrengthIfEligible(s, id, logs)
                }
            }
        }
        CardEffectType.STANCE_SWAP_EFFECT -> {
            val boost = maxOf(1, card.effectValue)
            val allyBoard = if (sourceIsPlayer) s.playerBoard else s.enemyBoard
            val chosen = targetUnitId?.let { id -> allyBoard.find { it.instanceId == id } }
                ?: allyBoard.filter { it.template.type != CardType.LANDMARK }.maxByOrNull { it.effectivePower }
            if (chosen != null) {
                if (targetUnitId != null) {
                    s = triggerFatedOnTarget(s, chosen.instanceId, sourceIsPlayer = sourceIsPlayer, logs = logs)
                }
                s = if (sourceIsPlayer) {
                    s.copy(playerBoard = s.playerBoard.map { u ->
                        if (u.instanceId == chosen.instanceId) {
                            u.copy(
                                power = u.power + boost,
                                health = u.health + boost,
                                maxHealth = u.maxHealth + boost,
                                keywords = u.keywords + Keyword.OVERWHELM
                            )
                        } else u
                    })
                } else {
                    s.copy(enemyBoard = s.enemyBoard.map { u ->
                        if (u.instanceId == chosen.instanceId) {
                            u.copy(
                                power = u.power + boost,
                                health = u.health + boost,
                                maxHealth = u.maxHealth + boost,
                                keywords = u.keywords + Keyword.OVERWHELM
                            )
                        } else u
                    })
                }
                if (sourceIsPlayer) {
                    s = RoundEngine.refreshEvolveAndSeenKeywords(s, logs)
                } else {
                    s = grantEnemyRoyalStrengthIfEligible(s, chosen.instanceId, logs)
                }
                logs.add("${card.name} ban +$boost|+$boost và Áp Đảo cho ${chosen.template.name}!")
            }
        }
        CardEffectType.BUFF_ALLIES_STATS -> {
            val boost = maxOf(0, card.effectValue)
            val targetBoard = if (sourceIsPlayer) s.playerBoard else s.enemyBoard
            val updatedBoard = targetBoard.map { u ->
                if (u.template.type != CardType.LANDMARK) {
                    val kw = Keyword.sharablePool.filterNot { it in u.keywords }.randomOrNull(activeRng)
                    u.copy(
                        power = u.power + boost,
                        health = u.health + boost,
                        maxHealth = u.maxHealth + boost,
                        keywords = if (kw != null) u.keywords + kw else u.keywords
                    )
                } else u
            }
            s = if (sourceIsPlayer) s.copy(playerBoard = updatedBoard) else s.copy(enemyBoard = updatedBoard)
            if (!sourceIsPlayer && boost > 0) {
                s.enemyBoard.filter { it.template.type != CardType.LANDMARK }.map { it.instanceId }.forEach { id ->
                    s = grantEnemyRoyalStrengthIfEligible(s, id, logs)
                }
            }
        }
        CardEffectType.FREE_ATTACK -> {
            val ownBoard = if (sourceIsPlayer) s.playerBoard else s.enemyBoard
            val chosen = targetUnitId?.let { id -> ownBoard.find { it.instanceId == id && it.canAttack } }
                ?: ownBoard.filter { it.canAttack }.maxByOrNull { it.effectivePower }
            if (chosen != null) {
                s = CombatResolutionEngine.startFreeAttack(s, listOf(chosen.instanceId), playerIsAttacking = sourceIsPlayer, logs = logs, rng = activeRng)
            } else {
                logs.add("${card.name} không có quân hợp lệ để Tấn Công Tự Do!")
            }
        }
        CardEffectType.PURGE_SUPPRESSION_CURSE, CardEffectType.PURGE_SHACKLES_CURSE, CardEffectType.PURGE_TERROR_CURSE -> {
            logs.add("Đã hóa giải Lời Nguyền ${card.name} khỏi tay.")
        }
        CardEffectType.SACRIFICE_DAMAGE -> {
            val parts = targetUnitId?.split("|")
            val allyId = parts?.getOrNull(0)
            val enemyId = parts?.getOrNull(1)
            val allyBoard = if (sourceIsPlayer) s.playerBoard else s.enemyBoard
            val allyToSacrifice = allyId?.let { id -> allyBoard.find { it.instanceId == id && it.template.type != CardType.LANDMARK } }
                ?: allyBoard.filter { it.template.type != CardType.LANDMARK }.minByOrNull { it.power + it.health }
            if (allyToSacrifice == null) {
                logs.add("${card.name} không có đồng minh để hy sinh nên vô hiệu!")
            } else {
                s = CombatResolutionEngine.removeUnit(s, allyToSacrifice.instanceId, isEnemy = !sourceIsPlayer, logs = logs, rng = activeRng)
                logs.add("${card.name} hy sinh ${allyToSacrifice.template.name}!")
                val oppBoard = if (sourceIsPlayer) s.enemyBoard else s.playerBoard
                val targetEnemy = enemyId?.let { id -> oppBoard.find { it.instanceId == id } }
                    ?: oppBoard.filter { it.template.type != CardType.LANDMARK }.maxByOrNull { it.effectivePower }
                if (targetEnemy != null) {
                    s = CombatResolutionEngine.damageUnit(
                        state = s,
                        unitId = targetEnemy.instanceId,
                        isEnemy = sourceIsPlayer,
                        damage = dmg,
                        isSpell = true,
                        fromAllyEffect = false,
                        logs = logs,
                        rng = activeRng
                    )
                    logs.add("${card.name} gây $dmg sát thương lên ${targetEnemy.template.name}!")
                } else {
                    logs.add("${card.name} bị mất mục tiêu kẻ địch nên không gây sát thương!")
                }
            }
        }
        CardEffectType.POSSESS_UNIT -> {
            val oppBoard = if (sourceIsPlayer) s.enemyBoard else s.playerBoard
            val ownBoard = if (sourceIsPlayer) s.playerBoard else s.enemyBoard
            val target = targetUnitId?.let { id -> oppBoard.find { it.instanceId == id } }
                ?: oppBoard.filter { it.template.type != CardType.LANDMARK }.maxByOrNull { it.effectivePower }
            when {
                target == null -> logs.add("${card.name} bị mất mục tiêu nên vô hiệu!")
                target.hasSpellShield -> {
                    s = if (sourceIsPlayer) {
                        s.copy(enemyBoard = s.enemyBoard.map {
                            if (it.instanceId == target.instanceId) it.copy(hasSpellShield = false, keywords = it.keywords - Keyword.SPELLSHIELD) else it
                        })
                    } else {
                        s.copy(playerBoard = s.playerBoard.map {
                            if (it.instanceId == target.instanceId) it.copy(hasSpellShield = false, keywords = it.keywords - Keyword.SPELLSHIELD) else it
                        })
                    }
                    logs.add("Khiên Phép của ${target.template.name} đã hóa giải ${card.name}!")
                }
                ownBoard.size >= 6 -> logs.add("Hàng chờ đã đầy, không thể Chiếm Hữu ${target.template.name}!")
                else -> {
                    val origOwner = s.tempPossessedReturns[target.instanceId] ?: !sourceIsPlayer
                    val updatedReturns = if (origOwner == sourceIsPlayer) {
                        s.tempPossessedReturns - target.instanceId
                    } else {
                        s.tempPossessedReturns + (target.instanceId to origOwner)
                    }
                    val stolen = target.copy(ownerIsPlayer = sourceIsPlayer)
                    s = if (sourceIsPlayer) {
                        s.copy(
                            enemyBoard = s.enemyBoard.filterNot { it.instanceId == target.instanceId },
                            playerBoard = s.playerBoard + stolen,
                            tempPossessedReturns = updatedReturns
                        )
                    } else {
                        s.copy(
                            playerBoard = s.playerBoard.filterNot { it.instanceId == target.instanceId },
                            enemyBoard = s.enemyBoard + stolen,
                            tempPossessedReturns = updatedReturns
                        )
                    }
                    s = CombatResolutionEngine.cleanCombatUnitReferences(s, target.instanceId, removeFromBlocksEvenIfCommitted = true)
                    logs.add("${card.name} chiếm quyền điều khiển ${target.template.name} trong vòng này!")
                }
            }
        }
        CardEffectType.ELIXIR_OF_IRON -> {
            val allyBoard = if (sourceIsPlayer) s.playerBoard else s.enemyBoard
            val chosen = targetUnitId?.let { id -> allyBoard.find { it.instanceId == id } }
                ?: allyBoard.filter { it.template.type != CardType.LANDMARK }.maxByOrNull { it.effectivePower }
            if (chosen != null) {
                val hpGain = maxOf(1, card.effectValue)
                if (targetUnitId != null) {
                    s = triggerFatedOnTarget(s, chosen.instanceId, sourceIsPlayer = sourceIsPlayer, logs = logs)
                }
                val nextHp = s.roundTempHealthBuffs + (chosen.instanceId to ((s.roundTempHealthBuffs[chosen.instanceId] ?: 0) + hpGain))
                s = if (sourceIsPlayer) {
                    s.copy(
                        playerBoard = s.playerBoard.map { u ->
                            if (u.instanceId == chosen.instanceId) {
                                RoundEngine.applyPluckyPoroEmpowerment(
                                    u.copy(health = u.health + hpGain, maxHealth = u.maxHealth + hpGain)
                                )
                            } else u
                        },
                        roundTempHealthBuffs = nextHp
                    )
                } else {
                    s.copy(
                        enemyBoard = s.enemyBoard.map { u ->
                            if (u.instanceId == chosen.instanceId) {
                                RoundEngine.applyPluckyPoroEmpowerment(
                                    u.copy(health = u.health + hpGain, maxHealth = u.maxHealth + hpGain)
                                )
                            } else u
                        },
                        roundTempHealthBuffs = nextHp
                    )
                }
                if (!sourceIsPlayer) {
                    s = grantEnemyRoyalStrengthIfEligible(s, chosen.instanceId, logs)
                }
                logs.add("${card.name}: Trao +0|+$hpGain cho ${chosen.template.name} trong vòng này!")
            } else if (targetUnitId != null) {
                logs.add("${card.name} bị mất mục tiêu phần buff trên sân!")
            }
            if (sourceIsPlayer) {
                s = RoundEngine.grantStatsToDeckUnits(s, count = 1, powerGain = 1, healthGain = 1, logs = logs, sourceLabel = card.name)
                s = RoundEngine.refreshEvolveAndSeenKeywords(s, logs)
            }
        }
        CardEffectType.PHONG_HAN -> {
            val targetIsEnemy = sourceIsPlayer
            val targetBoard = if (targetIsEnemy) s.enemyBoard else s.playerBoard
            val target = targetUnitId?.let { id -> targetBoard.find { it.instanceId == id } }
                ?: targetBoard.filter { !it.isFrostbitten }.maxByOrNull { it.effectivePower }
                ?: targetBoard.maxByOrNull { it.effectivePower }
            if (targetUnitId != null && target == null) {
                logs.add("${card.name} bị mất mục tiêu nên phần Đóng Băng & Kích Động vô hiệu!")
            } else if (target != null) {
                val blockedBySpellShield = target.hasSpellShield
                s = CombatResolutionEngine.frostbiteUnit(s, target.instanceId, isEnemy = targetIsEnemy, isSpell = true, fromAllyEffect = false, logs = logs)
                if (!blockedBySpellShield) {
                    val existingTempKws = s.roundTempKeywords[target.instanceId] ?: emptySet()
                    val addTemp = if (target.keywords.contains(Keyword.AGITATED)) emptySet() else setOf(Keyword.AGITATED)
                    val updatedBoard = (if (targetIsEnemy) s.enemyBoard else s.playerBoard).map { u ->
                        if (u.instanceId == target.instanceId) u.copy(keywords = u.keywords + Keyword.AGITATED) else u
                    }
                    s = if (targetIsEnemy) {
                        s.copy(
                            enemyBoard = updatedBoard,
                            roundTempKeywords = s.roundTempKeywords + (target.instanceId to (existingTempKws + addTemp))
                        )
                    } else {
                        s.copy(
                            playerBoard = updatedBoard,
                            roundTempKeywords = s.roundTempKeywords + (target.instanceId to (existingTempKws + addTemp))
                        )
                    }
                    logs.add("${card.name}: Đóng Băng và Kích Động ${target.template.name} trong vòng này!")
                }
            }
            val poroTmpl = CardCatalog.getCard("card_lonely_poro")
            if (sourceIsPlayer && s.playerBoard.size < 6) {
                s = summonPlayerUnit(s, RoundEngine.createHandInstance(poroTmpl, isCreated = true), logs, rng = activeRng).first
            } else if (!sourceIsPlayer && s.enemyBoard.size < 6) {
                s = summonEnemyUnitFromPool(s, poroTmpl, spendMana = 0, logs = logs, rng = activeRng)
            }
        }
        CardEffectType.TRYNDAMERE_CHAMPION_SPELL,
        CardEffectType.BATTLE_FURY -> {
            val targetBoard = if (sourceIsPlayer) s.playerBoard else s.enemyBoard
            val target = targetUnitId?.let { id -> targetBoard.find { it.instanceId == id && it.template.type != CardType.LANDMARK } }
                ?: targetBoard.filter { it.template.type != CardType.LANDMARK }.maxByOrNull { it.effectivePower }
            if (target != null) {
                if (targetUnitId != null) {
                    s = triggerFatedOnTarget(s, target.instanceId, sourceIsPlayer = sourceIsPlayer, logs = logs)
                }
                val updated = targetBoard.map { u ->
                    if (u.instanceId == target.instanceId) {
                        RoundEngine.applyPluckyPoroEmpowerment(
                            u.copy(power = u.power + 8, health = u.health + 4, maxHealth = u.maxHealth + 4)
                        )
                    } else u
                }
                s = if (sourceIsPlayer) s.copy(playerBoard = updated) else s.copy(enemyBoard = updated)
                if (!sourceIsPlayer) {
                    s = grantEnemyRoyalStrengthIfEligible(s, target.instanceId, logs)
                }
                logs.add("${card.name} ban +8|+4 cho ${target.template.name}!")
            }
            if (sourceIsPlayer) {
                val tryndCopy = RoundEngine.createHandInstance(CardCatalog.getCard("card_tryndamere"), isFleeting = false, isCreated = true)
                val pile = s.playerDrawPile.toMutableList().apply {
                    add(if (isEmpty()) 0 else activeRng.nextInt(size + 1), tryndCopy)
                }
                s = s.copy(playerDrawPile = pile)
                logs.add("${card.name} tạo 1 lá Tryndamere trong bộ bài!")
            }
        }
        CardEffectType.CALL_TO_ARMS_EFFECT,
        CardEffectType.CALL_TO_ARMS -> {
            if (sourceIsPlayer && s.playerHand.isNotEmpty()) {
                s = s.copy(
                    pendingHandShuffleChoice = PendingHandShuffleChoice(
                        sourceSpellName = card.name,
                        candidateInstanceIds = s.playerHand.map { it.instanceId }
                    )
                )
            }
        }
        CardEffectType.RIPOSTE_BUFF -> {
            val boost = maxOf(1, card.effectValue)
            val allyBoard = if (sourceIsPlayer) s.playerBoard else s.enemyBoard
            val chosen = targetUnitId?.let { id -> allyBoard.find { it.instanceId == id && it.template.type != CardType.LANDMARK } }
                ?: allyBoard.filter { it.template.type != CardType.LANDMARK }.maxByOrNull { it.effectivePower }
            if (targetUnitId != null && chosen == null) {
                logs.add("${card.name} bị mất mục tiêu nên vô hiệu!")
            } else if (chosen != null) {
                if (targetUnitId != null) {
                    s = triggerFatedOnTarget(s, chosen.instanceId, sourceIsPlayer = sourceIsPlayer, logs = logs)
                }
                val nextPow = s.roundTempPowerBuffs + (chosen.instanceId to ((s.roundTempPowerBuffs[chosen.instanceId] ?: 0) + boost))
                val nextKws = if (!chosen.keywords.contains(Keyword.BARRIER)) {
                    s.roundTempKeywords + (chosen.instanceId to ((s.roundTempKeywords[chosen.instanceId] ?: emptySet()) + Keyword.BARRIER))
                } else s.roundTempKeywords
                val curBoard = if (sourceIsPlayer) s.playerBoard else s.enemyBoard
                val updatedBoard = curBoard.map { u ->
                    if (u.instanceId == chosen.instanceId) {
                        RoundEngine.applyPluckyPoroEmpowerment(
                            u.copy(
                                power = u.power + boost,
                                hasBarrier = true,
                                keywords = u.keywords + Keyword.BARRIER
                            )
                        )
                    } else u
                }
                s = if (sourceIsPlayer) {
                    s.copy(playerBoard = updatedBoard, roundTempPowerBuffs = nextPow, roundTempKeywords = nextKws)
                } else {
                    s.copy(enemyBoard = updatedBoard, roundTempPowerBuffs = nextPow, roundTempKeywords = nextKws)
                }
                if (sourceIsPlayer) {
                    s = RoundEngine.refreshEvolveAndSeenKeywords(s, logs)
                } else {
                    s = grantEnemyRoyalStrengthIfEligible(s, chosen.instanceId, logs)
                }
                logs.add("${card.name} ban Lá Chắn và +$boost|+0 cho ${chosen.template.name} trong vòng này!")
            }
        }
        CardEffectType.RANGERS_RESOLVE_BUFF -> {
            val allyBoard = if (sourceIsPlayer) s.playerBoard else s.enemyBoard
            val nextKws = s.roundTempKeywords.toMutableMap()
            val updatedBoard = allyBoard.map { u ->
                if (u.template.type != CardType.LANDMARK) {
                    if (!u.keywords.contains(Keyword.TOUGH)) {
                        nextKws[u.instanceId] = (nextKws[u.instanceId] ?: emptySet()) + Keyword.TOUGH
                    }
                    u.copy(keywords = u.keywords + Keyword.TOUGH)
                } else u
            }
            s = if (sourceIsPlayer) {
                s.copy(playerBoard = updatedBoard, roundTempKeywords = nextKws)
            } else {
                s.copy(enemyBoard = updatedBoard, roundTempKeywords = nextKws)
            }
            if (sourceIsPlayer) {
                s = RoundEngine.refreshEvolveAndSeenKeywords(s, logs)
            }
            logs.add("${card.name} ban Kiên Cường cho toàn bộ đồng minh trong vòng này!")
        }
        CardEffectType.SUMMON_SPIDERS -> {
            val count = maxOf(1, card.effectValue)
            val spiderTmpl = CardCatalog.getCard("card_spiderling")
            repeat(count) {
                if (sourceIsPlayer && s.playerBoard.size < 6) {
                    s = summonPlayerUnit(s, RoundEngine.createHandInstance(spiderTmpl, isCreated = true), logs, rng = activeRng).first
                } else if (!sourceIsPlayer && s.enemyBoard.size < 6) {
                    s = summonEnemyUnitFromPool(s, spiderTmpl, spendMana = 0, logs = logs, rng = activeRng)
                }
            }
            logs.add("${card.name} triệu hồi $count Nhện (1|1)!")
        }
        CardEffectType.SUMMON_EPHEMERAL_COPY_1_1 -> {
            val allyBoard = if (sourceIsPlayer) s.playerBoard else s.enemyBoard
            val target = targetUnitId?.let { id -> allyBoard.find { it.instanceId == id && it.template.type != CardType.LANDMARK } }
                ?: allyBoard.filter { it.template.type != CardType.LANDMARK }.maxByOrNull { it.effectivePower }
            if (targetUnitId != null && target == null) {
                logs.add("${card.name} bị mất mục tiêu nên vô hiệu!")
            } else if (target != null) {
                if (allyBoard.size >= 6) {
                    logs.add("Hàng chờ đã đầy, không thể tạo bản sao Cảm Tử của ${target.template.name}!")
                } else {
                    s = summonEphemeralCopy11(s, target.instanceId, forPlayer = sourceIsPlayer, logs = logs, rng = activeRng)
                }
            }
        }
        CardEffectType.SKITTERING_RECLUSE_SKILL -> {
            if (sourceIsPlayer) {
                s.enemyBoard.toList().forEach { enemy ->
                    s = CombatResolutionEngine.damageUnit(s, enemy.instanceId, isEnemy = true, damage = dmg, isSpell = true, fromAllyEffect = false, logs = logs, rng = activeRng)
                }
                s = CombatResolutionEngine.dealDamageToEnemyNexus(s, dmg, logs)
                logs.add("${card.name} gây $dmg sát thương lên toàn bộ kẻ địch & Nhà Chính địch!")
            } else {
                s.playerBoard.toList().forEach { ally ->
                    s = CombatResolutionEngine.damageUnit(s, ally.instanceId, isEnemy = false, damage = dmg, isSpell = true, fromAllyEffect = false, logs = logs, rng = activeRng)
                }
                s = CombatResolutionEngine.dealDamageToPlayerNexus(s, dmg, logs)
                logs.add("${card.name} của địch gây $dmg sát thương lên quân bạn & Nhà Chính!")
            }
        }
        CardEffectType.VIEGO_DESPAIR -> {
            val allyBoard = if (sourceIsPlayer) s.playerBoard else s.enemyBoard
            val target = targetUnitId?.let { id -> allyBoard.find { it.instanceId == id && it.template.type != CardType.LANDMARK } }
                ?: allyBoard.filter { it.template.type != CardType.LANDMARK }.maxByOrNull { it.strikePower }
            if (targetUnitId != null && target == null) {
                logs.add("${card.name} bị mất mục tiêu nên vô hiệu!")
            } else if (target != null) {
                val strikeDmg = target.strikePower
                if (sourceIsPlayer) {
                    s = CombatResolutionEngine.dealDamageToEnemyNexus(s, strikeDmg, logs)
                    logs.add("${card.name} gây $strikeDmg sát thương lên Nhà Chính địch và tiêu diệt ${target.template.name}!")
                } else {
                    s = CombatResolutionEngine.dealDamageToPlayerNexus(s, strikeDmg, logs)
                    logs.add("${card.name} của địch gây $strikeDmg sát thương lên Nhà Chính của bạn và tiêu diệt ${target.template.name}!")
                }
                s = CombatResolutionEngine.removeUnit(s, target.instanceId, isEnemy = !sourceIsPlayer, logs = logs, rng = activeRng)
            }
        }
        CardEffectType.ACQUIRED_TASTE_CAPTURE -> {
            val parts = targetUnitId?.split("|")
            val allyBoard = if (sourceIsPlayer) s.playerBoard else s.enemyBoard
            val enemyBoard = if (sourceIsPlayer) s.enemyBoard else s.playerBoard
            val ally = when {
                parts != null && parts.size == 2 -> allyBoard.find { it.instanceId == parts[0] && it.template.type != CardType.LANDMARK }
                else -> allyBoard
                    .filter { it.template.id == "card_tahm_kench" }
                    .sortedWith(compareByDescending<UnitOnBoard> { it.isLeveledUp }.thenByDescending { it.health })
                    .firstOrNull()
            }
            val enemy = when {
                parts != null && parts.size == 2 -> enemyBoard.find { it.instanceId == parts[1] && it.template.type != CardType.LANDMARK }
                targetUnitId != null -> enemyBoard.find { it.instanceId == targetUnitId && it.template.type != CardType.LANDMARK }
                else -> enemyBoard.filter { it.template.type != CardType.LANDMARK }.minByOrNull { it.effectivePower }
            }
            if (ally != null && enemy != null) {
                if (enemy.hasSpellShield) {
                    s = if (sourceIsPlayer) {
                        s.copy(enemyBoard = s.enemyBoard.map {
                            if (it.instanceId == enemy.instanceId) it.copy(hasSpellShield = false, keywords = it.keywords - Keyword.SPELLSHIELD) else it
                        })
                    } else {
                        s.copy(playerBoard = s.playerBoard.map {
                            if (it.instanceId == enemy.instanceId) it.copy(hasSpellShield = false, keywords = it.keywords - Keyword.SPELLSHIELD) else it
                        })
                    }
                    logs.add("Khiên Phép của ${enemy.template.name} đã hóa giải ${card.name}!")
                } else {
                    s = performNonCombatStrike(
                        state = s,
                        strikerId = enemy.instanceId,
                        strikerIsPlayer = !sourceIsPlayer,
                        targetId = ally.instanceId,
                        targetIsEnemy = !sourceIsPlayer,
                        logs = logs,
                        rng = activeRng
                    )
                    val allyStillAlive = (if (sourceIsPlayer) s.playerBoard else s.enemyBoard).any { it.instanceId == ally.instanceId }
                    val enemyStillAlive = (if (sourceIsPlayer) s.enemyBoard else s.playerBoard).any { it.instanceId == enemy.instanceId }
                    if (allyStillAlive && enemyStillAlive) {
                        s = captureUnit(
                            state = s,
                            captorId = ally.instanceId,
                            captorIsPlayer = sourceIsPlayer,
                            targetId = enemy.instanceId,
                            targetIsEnemy = sourceIsPlayer,
                            isSpell = false,
                            fromAllyEffect = false,
                            logs = logs
                        )
                    } else {
                        logs.add("${card.name}: Không thể Bắt Giữ vì đơn vị đã rời bàn đấu.")
                    }
                }
            } else {
                logs.add("${card.name} bị mất mục tiêu nên vô hiệu!")
            }
        }
        CardEffectType.BAYOU_BRUNCH_CAPTURE -> {
            val parts = targetUnitId?.split("|")
            val allyBoard = if (sourceIsPlayer) s.playerBoard else s.enemyBoard
            val captor = parts?.getOrNull(0)?.let { id ->
                allyBoard.find { it.instanceId == id && it.template.type != CardType.LANDMARK }
            } ?: allyBoard.filter { it.template.type != CardType.LANDMARK }.maxByOrNull { it.health }
            val victim = parts?.getOrNull(1)?.let { id ->
                allyBoard.find { it.instanceId == id && it.instanceId != captor?.instanceId && it.template.type != CardType.LANDMARK }
            } ?: allyBoard.filter { it.instanceId != captor?.instanceId && it.template.type != CardType.LANDMARK }.minByOrNull { it.health }
            if (captor != null && victim != null) {
                val spellPowGain = maxOf(0, victim.effectivePower)
                val spellHpGain = maxOf(0, victim.health)
                s = captureUnit(
                    state = s,
                    captorId = captor.instanceId,
                    captorIsPlayer = sourceIsPlayer,
                    targetId = victim.instanceId,
                    targetIsEnemy = !sourceIsPlayer,
                    isSpell = true,
                    fromAllyEffect = true,
                    logs = logs
                )
                val capturedSuccess = (if (sourceIsPlayer) s.playerBoard else s.enemyBoard).none { it.instanceId == victim.instanceId }
                if (capturedSuccess) {
                    s = if (sourceIsPlayer) {
                        s.copy(playerBoard = s.playerBoard.map { u ->
                            if (u.instanceId == captor.instanceId) {
                                u.copy(
                                    power = u.power + spellPowGain,
                                    health = u.health + spellHpGain,
                                    maxHealth = u.maxHealth + spellHpGain
                                )
                            } else u
                        })
                    } else {
                        s.copy(enemyBoard = s.enemyBoard.map { u ->
                            if (u.instanceId == captor.instanceId) {
                                u.copy(
                                    power = u.power + spellPowGain,
                                    health = u.health + spellHpGain,
                                    maxHealth = u.maxHealth + spellHpGain
                                )
                            } else u
                        })
                    }
                    logs.add("${card.name}: ${captor.template.name} Bắt Giữ ${victim.template.name} và nhận +$spellPowGain|+$spellHpGain!")
                }
            } else {
                logs.add("${card.name} không đủ 2 đồng minh hợp lệ nên vô hiệu!")
            }
            if (sourceIsPlayer && card.id == "card_tahm_kench_bayou_brunch") {
                val tahmCopy = RoundEngine.createHandInstance(CardCatalog.getCard("card_tahm_kench"), isFleeting = false, isCreated = true)
                val pile = s.playerDrawPile.toMutableList().apply {
                    add(if (isEmpty()) 0 else activeRng.nextInt(size + 1), tahmCopy)
                }
                s = s.copy(playerDrawPile = pile)
                logs.add("${card.name} tạo 1 lá Tahm Kench trong bộ bài!")
            }
        }
        CardEffectType.HEAL_ALLY_OR_NEXUS -> {
            val healAmt = maxOf(1, card.effectValue)
            if (targetUnitId == "PLAYER_NEXUS" || (sourceIsPlayer && targetUnitId == "NEXUS")) {
                s = s.copy(playerNexusHp = minOf(s.playerMaxHp, s.playerNexusHp + healAmt))
                logs.add("${card.name} hồi $healAmt Máu cho Nhà Chính!")
            } else if (targetUnitId == "ENEMY_NEXUS" || (!sourceIsPlayer && targetUnitId == "NEXUS")) {
                s = s.copy(enemyNexusHp = minOf(s.enemyMaxHp, s.enemyNexusHp + healAmt))
                logs.add("${card.name} của địch hồi $healAmt Máu cho Nhà Chính địch!")
            } else if (sourceIsPlayer) {
                val chosen = targetUnitId?.let { id ->
                    s.playerBoard.find { it.instanceId == id && it.template.type != CardType.LANDMARK }
                }
                if (targetUnitId != null && chosen == null) {
                    logs.add("${card.name} bị mất mục tiêu nên vô hiệu!")
                } else if (chosen != null) {
                    s = triggerFatedOnTarget(s, chosen.instanceId, sourceIsPlayer = true, logs = logs)
                    s = healAllyUnit(s, chosen.instanceId, healAmt, logs)
                } else {
                    val injured = s.playerBoard
                        .filter { it.template.type != CardType.LANDMARK && it.health < it.maxHealth }
                        .maxByOrNull { it.maxHealth - it.health }
                    if (injured != null) {
                        s = healAllyUnit(s, injured.instanceId, healAmt, logs)
                    } else {
                        s = s.copy(playerNexusHp = minOf(s.playerMaxHp, s.playerNexusHp + healAmt))
                        logs.add("${card.name} hồi $healAmt Máu cho Nhà Chính!")
                    }
                }
            } else {
                val chosen = targetUnitId?.let { id ->
                    s.enemyBoard.find { it.instanceId == id && it.template.type != CardType.LANDMARK }
                } ?: s.enemyBoard.filter { it.template.type != CardType.LANDMARK && it.health < it.maxHealth }
                    .maxByOrNull { it.maxHealth - it.health }
                if (chosen != null) {
                    val nextHp = minOf(chosen.maxHealth, chosen.health + healAmt)
                    s = s.copy(enemyBoard = s.enemyBoard.map { u ->
                        if (u.instanceId == chosen.instanceId) u.copy(health = nextHp) else u
                    })
                    logs.add("${card.name} của địch hồi Máu cho ${chosen.template.name}.")
                } else {
                    s = s.copy(enemyNexusHp = minOf(s.enemyMaxHp, s.enemyNexusHp + healAmt))
                    logs.add("${card.name} của địch hồi $healAmt Máu cho Nhà Chính địch!")
                }
            }
            if (card.id == "card_health_potion") {
                if (sourceIsPlayer) {
                    val strongest = s.playerBoard
                        .filter { it.template.type != CardType.LANDMARK }
                        .maxWithOrNull(compareBy<UnitOnBoard> { it.effectivePower }.thenBy { it.health })
                    if (strongest != null) {
                        s = s.copy(playerBoard = s.playerBoard.map { u ->
                            if (u.instanceId == strongest.instanceId) {
                                u.copy(
                                    power = u.power + 2,
                                    health = u.health + 2,
                                    maxHealth = u.maxHealth + 2
                                )
                            } else u
                        })
                        logs.add("${card.name} ban vĩnh viễn +2|+2 cho ${strongest.template.name}!")
                    }
                } else {
                    val strongest = s.enemyBoard
                        .filter { it.template.type != CardType.LANDMARK }
                        .maxWithOrNull(compareBy<UnitOnBoard> { it.effectivePower }.thenBy { it.health })
                    if (strongest != null) {
                        s = s.copy(enemyBoard = s.enemyBoard.map { u ->
                            if (u.instanceId == strongest.instanceId) {
                                u.copy(
                                    power = u.power + 2,
                                    health = u.health + 2,
                                    maxHealth = u.maxHealth + 2
                                )
                            } else u
                        })
                    }
                }
            }
        }
        CardEffectType.FINAL_SPARK_DAMAGE -> {
            if (targetUnitId == "ENEMY_NEXUS" || (sourceIsPlayer && targetUnitId == "NEXUS")) {
                s = CombatResolutionEngine.dealDamageToEnemyNexus(s, dmg, logs)
                logs.add("${card.name} gây $dmg sát thương lên Nhà Chính địch.")
            } else if (targetUnitId == "PLAYER_NEXUS" || (!sourceIsPlayer && targetUnitId == "NEXUS")) {
                s = CombatResolutionEngine.dealDamageToPlayerNexus(s, dmg, logs)
                logs.add("${card.name} của địch gây $dmg sát thương lên Nhà Chính của bạn.")
            } else {
                val oppBoard = if (sourceIsPlayer) s.enemyBoard else s.playerBoard
                val target = if (targetUnitId != null) {
                    oppBoard.find { it.instanceId == targetUnitId && it.template.type != CardType.LANDMARK }
                } else {
                    oppBoard.filter { it.template.type != CardType.LANDMARK }.minByOrNull { it.health }
                }
                if (target != null) {
                    if (!sourceIsPlayer) {
                        s = triggerFatedOnTarget(s, target.instanceId, sourceIsPlayer = false, logs = logs)
                    }
                    val hpBefore = target.health
                    val wasSpellShield = target.hasSpellShield
                    val isZhonya = !target.isSilenced && target.attachedItems.any { it.cannotTakeDamageOrDie }
                    val isTough = target.keywords.contains(Keyword.TOUGH)
                    s = CombatResolutionEngine.damageUnitWithResult(
                        state = s,
                        unitId = target.instanceId,
                        isEnemy = sourceIsPlayer,
                        damage = dmg,
                        isSpell = true,
                        fromAllyEffect = false,
                        logs = logs,
                        rng = activeRng
                    ).first
                    if (!wasSpellShield && !isZhonya) {
                        val excess = maxOf(0, dmg - hpBefore - (if (isTough) 1 else 0))
                        if (excess > 0) {
                            s = if (sourceIsPlayer) {
                                CombatResolutionEngine.dealDamageToEnemyNexus(s, excess, logs)
                            } else {
                                CombatResolutionEngine.dealDamageToPlayerNexus(s, excess, logs)
                            }
                            logs.add("${card.name} Áp Đảo gây thêm $excess sát thương lên Nhà Chính!")
                        }
                    }
                } else {
                    if (sourceIsPlayer) {
                        s = CombatResolutionEngine.dealDamageToEnemyNexus(s, dmg, logs)
                        logs.add("${card.name} gây $dmg sát thương lên Nhà Chính địch.")
                    } else {
                        s = CombatResolutionEngine.dealDamageToPlayerNexus(s, dmg, logs)
                        logs.add("${card.name} của địch gây $dmg sát thương lên Nhà Chính của bạn.")
                    }
                }
            }
        }
        CardEffectType.LUX_CHAMPION_SPELL -> {
            val allyBoard = if (sourceIsPlayer) s.playerBoard else s.enemyBoard
            val chosenAlly = if (targetUnitId != null) {
                allyBoard.find { it.instanceId == targetUnitId && it.template.type != CardType.LANDMARK }
            } else {
                allyBoard.filter { it.template.type != CardType.LANDMARK }.maxByOrNull { it.effectivePower }
            }
            if (chosenAlly != null) {
                if (targetUnitId != null) {
                    s = triggerFatedOnTarget(s, chosenAlly.instanceId, sourceIsPlayer = sourceIsPlayer, logs = logs)
                }
                s = if (sourceIsPlayer) {
                    s.copy(playerBoard = s.playerBoard.map {
                        if (it.instanceId == chosenAlly.instanceId) it.copy(hasBarrier = true) else it
                    })
                } else {
                    s.copy(enemyBoard = s.enemyBoard.map {
                        if (it.instanceId == chosenAlly.instanceId) it.copy(hasBarrier = true) else it
                    })
                }
                if (sourceIsPlayer) {
                    s = RoundEngine.refreshEvolveAndSeenKeywords(s, logs)
                }
                logs.add("${card.name} trao Lá Chắn cho ${chosenAlly.template.name} trong vòng này!")
            } else {
                logs.add("${card.name} bị mất mục tiêu nên không thể trao Lá Chắn.")
            }
            if (sourceIsPlayer) {
                val luxCopy = RoundEngine.createHandInstance(CardCatalog.getCard("card_lux"), isFleeting = false, isCreated = true)
                val pile = s.playerDrawPile.toMutableList().apply {
                    add(if (isEmpty()) 0 else activeRng.nextInt(size + 1), luxCopy)
                }
                s = s.copy(playerDrawPile = pile)
                logs.add("${card.name} tạo 1 lá Lux trong bộ bài!")
            }
        }
        CardEffectType.FOR_DEMACIA_BUFF -> {
            val boost = maxOf(1, card.effectValue)
            if (sourceIsPlayer) {
                val nextPow = s.roundTempPowerBuffs.toMutableMap()
                val nextHp = s.roundTempHealthBuffs.toMutableMap()
                s = s.copy(
                    playerBoard = s.playerBoard.map { u ->
                        if (u.template.type != CardType.LANDMARK) {
                            nextPow[u.instanceId] = (nextPow[u.instanceId] ?: 0) + boost
                            nextHp[u.instanceId] = (nextHp[u.instanceId] ?: 0) + boost
                            u.copy(
                                power = u.power + boost,
                                health = u.health + boost,
                                maxHealth = u.maxHealth + boost
                            )
                        } else u
                    },
                    roundTempPowerBuffs = nextPow,
                    roundTempHealthBuffs = nextHp
                )
                logs.add("${card.name}: Tất cả đồng minh nhận +$boost|+$boost trong vòng này!")
            } else {
                val nextPow = s.roundTempPowerBuffs.toMutableMap()
                val nextHp = s.roundTempHealthBuffs.toMutableMap()
                s = s.copy(
                    enemyBoard = s.enemyBoard.map { u ->
                        if (u.template.type != CardType.LANDMARK) {
                            nextPow[u.instanceId] = (nextPow[u.instanceId] ?: 0) + boost
                            nextHp[u.instanceId] = (nextHp[u.instanceId] ?: 0) + boost
                            u.copy(
                                power = u.power + boost,
                                health = u.health + boost,
                                maxHealth = u.maxHealth + boost
                            )
                        } else u
                    },
                    roundTempPowerBuffs = nextPow,
                    roundTempHealthBuffs = nextHp
                )
                s.enemyBoard.filter { it.template.type != CardType.LANDMARK }.map { it.instanceId }.forEach { id ->
                    s = grantEnemyRoyalStrengthIfEligible(s, id, logs)
                }
            }
        }
        CardEffectType.SUMMON_DAUNTLESS_VANGUARD -> {
            val vanguardTmpl = CardCatalog.getCard("card_dauntless_vanguard")
            if (sourceIsPlayer && s.playerBoard.size < 6) {
                s = summonPlayerUnit(s, RoundEngine.createHandInstance(vanguardTmpl, isCreated = true), logs, rng = activeRng).first
                logs.add("${card.name} triệu hồi Tiên Phong Bất Khuất!")
            } else if (!sourceIsPlayer && s.enemyBoard.size < 6) {
                s = summonEnemyUnitFromPool(s, vanguardTmpl, spendMana = 0, logs = logs, rng = activeRng)
            }
        }
        CardEffectType.REMEMBRANCE_SUMMON -> {
            val demaciaPool = CardCatalog.remembranceFollowerIds
                .mapNotNull { CardCatalog.findCardOrNull(it) }
                .ifEmpty {
                    CardCatalog.cards.values.filter {
                        it.type == CardType.UNIT && !it.isChampion && it.region == Region.DEMACIA && it.cost == 5
                    }
                }
            val chosenFollower = demaciaPool.randomOrNull(activeRng)
            if (chosenFollower != null) {
                if (sourceIsPlayer && s.playerBoard.size < 6) {
                    s = summonPlayerUnit(s, RoundEngine.createHandInstance(chosenFollower, isCreated = true), logs, rng = activeRng).first
                    logs.add("${card.name} triệu hồi ${chosenFollower.name}!")
                } else if (!sourceIsPlayer && s.enemyBoard.size < 6) {
                    s = summonEnemyUnitFromPool(s, chosenFollower, spendMana = 0, logs = logs, rng = activeRng)
                }
            }
        }
        CardEffectType.BUFF_ALLY_STATS -> {
            val allyBoard = if (sourceIsPlayer) s.playerBoard else s.enemyBoard
            val chosen = if (targetUnitId != null) {
                allyBoard.find { it.instanceId == targetUnitId && it.template.type != CardType.LANDMARK }
            } else {
                allyBoard
                    .filter { it.template.type != CardType.LANDMARK }
                    .maxWithOrNull(compareBy<UnitOnBoard> { it.effectivePower }.thenBy { it.health })
            }
            if (targetUnitId != null && chosen == null) {
                logs.add("${card.name} bị mất mục tiêu nên vô hiệu!")
            } else if (chosen != null) {
                if (targetUnitId != null) {
                    s = triggerFatedOnTarget(s, chosen.instanceId, sourceIsPlayer = sourceIsPlayer, logs = logs)
                }
                val boostPow = maxOf(0, card.effectValue)
                val addKws = card.keywords.filter { it.category == KeywordCategory.COMBAT_POSITIVE || it == Keyword.EPHEMERAL }.toSet()
                val isTempThisRound = card.id in CardCatalog.reforgeFragmentIds.values
                val nextPowMap = s.roundTempPowerBuffs.toMutableMap()
                val nextKwMap = s.roundTempKeywords.toMutableMap()
                if (isTempThisRound) {
                    if (boostPow > 0) {
                        nextPowMap[chosen.instanceId] = (nextPowMap[chosen.instanceId] ?: 0) + boostPow
                    }
                    if (addKws.isNotEmpty()) {
                        nextKwMap[chosen.instanceId] = (nextKwMap[chosen.instanceId] ?: emptySet()) + addKws
                    }
                }
                val curBoard = if (sourceIsPlayer) s.playerBoard else s.enemyBoard
                val updatedBoard = curBoard.map { u ->
                    if (u.instanceId == chosen.instanceId) {
                        val raw = u.copy(
                            power = u.power + boostPow,
                            keywords = u.keywords + addKws,
                            impactStacks = u.impactStacks + card.impactStacks,
                            hasBarrier = u.hasBarrier || addKws.contains(Keyword.BARRIER),
                            hasSpellShield = u.hasSpellShield || addKws.contains(Keyword.SPELLSHIELD),
                            hasDeathless = u.hasDeathless || addKws.contains(Keyword.DEATHLESS)
                        )
                        if (sourceIsPlayer) RoundEngine.applyPluckyPoroEmpowerment(raw) else raw
                    } else u
                }
                s = if (sourceIsPlayer) {
                    s.copy(playerBoard = updatedBoard, roundTempPowerBuffs = nextPowMap, roundTempKeywords = nextKwMap)
                } else {
                    s.copy(enemyBoard = updatedBoard, roundTempPowerBuffs = nextPowMap, roundTempKeywords = nextKwMap)
                }
                logs.add("${card.name} cường hóa ${chosen.template.name}!")
                if (sourceIsPlayer) {
                    s = RoundEngine.refreshEvolveAndSeenKeywords(s, logs)
                } else {
                    s = grantEnemyRoyalStrengthIfEligible(s, chosen.instanceId, logs)
                }
            }
        }
        CardEffectType.FORGE_STRONGEST -> {
            val allyBoard = if (sourceIsPlayer) s.playerBoard else s.enemyBoard
            val chosen = if (targetUnitId != null) {
                allyBoard.find { it.instanceId == targetUnitId && it.template.type != CardType.LANDMARK }
            } else {
                allyBoard
                    .filter { it.template.type != CardType.LANDMARK }
                    .maxWithOrNull(compareBy<UnitOnBoard> { it.effectivePower }.thenBy { it.health })
            }
            if (targetUnitId != null && chosen == null) {
                logs.add("${card.name} bị mất mục tiêu nên vô hiệu!")
            } else if (chosen != null) {
                if (targetUnitId != null) {
                    s = triggerFatedOnTarget(s, chosen.instanceId, sourceIsPlayer = sourceIsPlayer, logs = logs)
                }
                s = forgeUnit(s, chosen.instanceId, isPlayer = sourceIsPlayer, logs = logs)
            }
        }
        CardEffectType.TOSS_CARDS -> {
            s = RoundEngine.tossCards(s, count = maxOf(1, card.effectValue), isPlayer = sourceIsPlayer, logs = logs)
        }
        CardEffectType.IMPROVISE_ALLY -> {
            val allyBoard = if (sourceIsPlayer) s.playerBoard else s.enemyBoard
            val chosen = if (targetUnitId != null) {
                allyBoard.find { it.instanceId == targetUnitId && it.template.type != CardType.LANDMARK }
            } else {
                allyBoard
                    .filter { it.template.type != CardType.LANDMARK }
                    .maxWithOrNull(compareBy<UnitOnBoard> { it.effectivePower }.thenBy { it.health })
            }
            if (targetUnitId != null && chosen == null) {
                logs.add("${card.name} bị mất mục tiêu nên vô hiệu!")
            } else if (chosen != null) {
                if (targetUnitId != null) {
                    s = triggerFatedOnTarget(s, chosen.instanceId, sourceIsPlayer = sourceIsPlayer, logs = logs)
                }
                s = improviseUnit(s, chosen.instanceId, isPlayer = sourceIsPlayer, logs = logs, rng = activeRng)
            }
        }
        CardEffectType.REFORGE_ACTION -> {
            s = triggerReforge(s, isPlayer = sourceIsPlayer, logs = logs, rng = activeRng)
        }
        else -> {}
    }
    s = RoundEngine.refreshPluckyPoroEmpowerment(s)
    s = if (sourceIsPlayer) {
        s.copy(playerGraveyard = s.playerGraveyard + card)
    } else {
        s.copy(enemyGraveyard = s.enemyGraveyard + card)
    }
    return CombatEngine.advanceRngStep(s, rng)
}
