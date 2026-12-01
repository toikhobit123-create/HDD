package com.example.engine

import com.example.model.CardCatalog
import com.example.model.CardType
import com.example.model.HandCardInstance
import com.example.model.Keyword
import com.example.model.UnitOnBoard
import com.example.model.effectiveStats
import kotlin.random.Random

internal fun cleanCombatUnitReferences(
    state: CombatState,
    unitId: String,
    removeFromBlocksEvenIfCommitted: Boolean = false
): CombatState {
    val cleanAttackers = state.attackingUnitIds.filterNot { it == unitId }
    val cleanChallenges = state.challengedPairings.filter { (k, v) -> k != unitId && v != unitId }
    return if (!state.blockCommitted || removeFromBlocksEvenIfCommitted) {
        val cleanPairings = state.blockPairings.filter { (k, v) -> k != unitId && v != unitId }
        val cleanLocked = state.lockedBlockAttackerIds - unitId
        state.copy(
            attackingUnitIds = cleanAttackers,
            challengedPairings = cleanChallenges,
            blockPairings = cleanPairings,
            lockedBlockAttackerIds = cleanLocked
        )
    } else {
        val cleanPairings = state.blockPairings.filter { (k, v) -> k != unitId && v != unitId }
        state.copy(
            attackingUnitIds = cleanAttackers,
            challengedPairings = cleanChallenges,
            blockPairings = cleanPairings
        )
    }
}

internal fun releaseCapturedUnits(
    state: CombatState,
    captor: UnitOnBoard,
    logs: MutableList<String>
): CombatState {
    if (captor.capturedUnits.isEmpty()) return state
    var s = state
    for (cap in captor.capturedUnits) {
        val restored = cap.copy(
            isStunned = false,
            isFrostbitten = false,
            frostbiteReduction = null,
            hasBarrier = cap.keywords.contains(Keyword.BARRIER)
        )
        if (restored.ownerIsPlayer) {
            if (s.playerBoard.size < 6) {
                s = s.copy(playerBoard = s.playerBoard + restored)
                logs.add("${restored.template.name} được giải thoát trở lại Hàng Chờ!")
            }
        } else {
            if (s.enemyBoard.size < 6) {
                s = s.copy(enemyBoard = s.enemyBoard + restored)
                logs.add("${restored.template.name} của địch được giải thoát trở lại Hàng Chờ!")
            }
        }
    }
    return s
}

internal fun removeUnit(
    state: CombatState,
    unitId: String,
    isEnemy: Boolean,
    logs: MutableList<String>,
    rng: Random = Random.Default,
    countsAsSlay: Boolean = true
): CombatState {
    var s = state
    val activeRng = CombatEngine.resolveRng(s, rng)
    val board = if (isEnemy) s.enemyBoard else s.playerBoard
    val idx = board.indexOfFirst { it.instanceId == unitId }
    if (idx < 0) return s
    val target = board[idx]

    if (!target.isSilenced && target.attachedItems.any { it.cannotTakeDamageOrDie }) {
        logs.add("Phước Lành Zhonya: ${target.template.name} không thể bị tiêu diệt!")
        return s
    }

    val lastBreathRally = !target.isSilenced && target.attachedItems.any { it.onLastBreathRally }

    // Tryndamere Lv1: Xuống <= 0 HP -> Lập tức lên Lv2 (9|9, Áp Đảo, Kiên Cường, Đáng Sợ) thay vì hy sinh!
    if (!isEnemy && target.template.id == "card_tryndamere" && !target.isLeveledUp && !target.isSilenced) {
        val leveledTrynd = ChampionLevelUpEngine.upgradeChampionUnitToLv2(target)
        s = s.copy(playerBoard = s.playerBoard.map { if (it.instanceId == unitId) leveledTrynd else it })
        s = ChampionLevelUpEngine.registerLeveledUpChampionsAndSyncBoard(s, listOf("card_tryndamere"), isPlayer = true)
        s = ChampionLevelUpEngine.applyPlayerLevelUpRelicsAndPowers(s, listOf("card_tryndamere"), logs)
        logs.add("★ Tryndamere xuống 0 Máu — Lập tức Thăng Cấp (${leveledTrynd.power}|${leveledTrynd.health}: Áp Đảo, Kiên Cường, Đáng Sợ)!")
        s = RoundEngine.syncChampionSpellsInHand(s)
        return cleanCombatUnitReferences(s, unitId)
    }

    // Deathless revival: counts as death & revive (new instanceId, Hallowed/Last Breath/Graveyard triggered, Stunned, 1 HP)
    if (target.hasDeathless) {
        val withoutOld = board.filterNot { it.instanceId == unitId }
        val hallowedDelta = if (!target.isSilenced && target.keywords.contains(Keyword.HALLOWED)) 1 else 0
        s = if (isEnemy) {
            s.copy(
                enemyBoard = withoutOld,
                enemyGraveyard = s.enemyGraveyard + target.template,
                enemyHallowedDeadCount = s.enemyHallowedDeadCount + hallowedDelta,
                playerSlainCount = s.playerSlainCount + if (countsAsSlay) 1 else 0,
                playerBoard = if (countsAsSlay) {
                    s.playerBoard.map { u ->
                        if (u.template.id == "card_nasus" && !u.isSilenced) {
                            u.copy(power = u.power + 1, health = u.health + 1, maxHealth = u.maxHealth + 1)
                        } else u
                    }
                } else s.playerBoard
            )
        } else {
            s.copy(
                playerBoard = withoutOld,
                playerGraveyard = s.playerGraveyard + target.template,
                playerHallowedDeadCount = s.playerHallowedDeadCount + hallowedDelta
            )
        }
        if (target.equippedGear != null) {
            s = returnEquipmentToHand(s, target.equippedGear, toPlayer = !isEnemy, logs = logs)
        }
        if (lastBreathRally) {
            s = if (!isEnemy) RoundEngine.grantPlayerAttackToken(s, logs, "Trăn Trối Tập Hợp") else s.copy(enemyHasAttackToken = true)
            logs.add("Trăn Trối Tập Hợp: Nhận Biểu Tượng Tấn Công!")
        }
        s = releaseCapturedUnits(s, target, logs)

        val (unequippedTarget, _) = detachEquipmentFromUnit(target)
        val revivedKeywords = (unequippedTarget.keywords - Keyword.DEATHLESS) + Keyword.STUN
        val revived = unequippedTarget.copy(
            instanceId = if (isEnemy) "eu_${CombatEngine.generateId()}" else "u_${CombatEngine.generateId()}",
            health = 1,
            hasDeathless = false,
            hasBarrier = revivedKeywords.contains(Keyword.BARRIER),
            hasSpellShield = revivedKeywords.contains(Keyword.SPELLSHIELD),
            isStunned = true,
            isFrostbitten = false,
            frostbiteReduction = null,
            isSilenced = false,
            gloomStacks = 0,
            fatedUsedThisRound = false,
            keywords = revivedKeywords,
            equippedGear = null,
            equippedGearName = null,
            capturedUnits = emptyList()
        )
        val currentBoardAfterRelease = (if (isEnemy) s.enemyBoard else s.playerBoard).toMutableList()
        val insertIdx = minOf(idx, currentBoardAfterRelease.size)
        currentBoardAfterRelease.add(insertIdx, revived)
        s = if (isEnemy) s.copy(enemyBoard = currentBoardAfterRelease) else s.copy(playerBoard = currentBoardAfterRelease)
        logs.add("${target.template.name} hồi sinh nhờ Bất Tử (1 Máu, Choáng)!")
        s = recordUnitDeathSideEffects(
            state = s,
            deadUnit = target,
            isEnemy = isEnemy,
            logs = logs,
            excludedViegoIds = setOf(target.instanceId, revived.instanceId),
            rng = activeRng
        )
        return cleanCombatUnitReferences(s, unitId)
    }

    // Anivia Last Breath: Transform into Eggnivia (0|2), storing diedAtLevel (1 or 2)
    if (!isEnemy && target.template.id == "card_anivia" && !target.isSilenced) {
        if (target.equippedGear != null) {
            s = returnEquipmentToHand(s, target.equippedGear, toPlayer = true, logs = logs)
        }
        val eggTmpl = CardCatalog.getCard("card_eggnivia")
        val diedLvl = if (target.isLeveledUp) 2 else 1
        val egg = UnitOnBoard(
            instanceId = target.instanceId,
            template = eggTmpl,
            ownerIsPlayer = true,
            power = eggTmpl.basePower,
            health = eggTmpl.baseHealth,
            maxHealth = eggTmpl.baseHealth,
            keywords = eggTmpl.keywords,
            attachedItems = target.attachedItems,
            equippedGear = null,
            equippedGearName = null,
            diedAtLevel = diedLvl
        )
        logs.add("Trăng Trối Anivia (Lv$diedLvl): Biến đổi thành Trứng Anivia (0|2)!")
        s = s.copy(playerBoard = s.playerBoard.map { if (it.instanceId == unitId) egg else it })
        if (lastBreathRally) {
            s = RoundEngine.grantPlayerAttackToken(s, logs, "Trăn Trối Tập Hợp")
            logs.add("Trăn Trối Tập Hợp: Nhận Biểu Tượng Tấn Công!")
        }
        s = releaseCapturedUnits(s, target, logs)
        s = RoundEngine.syncChampionSpellsInHand(s)
        return cleanCombatUnitReferences(s, unitId)
    }

    val updated = board.filterNot { it.instanceId == unitId }
    val hallowedDelta = if (!target.isSilenced && target.keywords.contains(Keyword.HALLOWED)) 1 else 0
    s = if (isEnemy) {
        s.copy(
            enemyBoard = updated,
            enemyGraveyard = s.enemyGraveyard + target.template,
            enemyHallowedDeadCount = s.enemyHallowedDeadCount + hallowedDelta,
            playerSlainCount = s.playerSlainCount + if (countsAsSlay) 1 else 0,
            playerBoard = if (countsAsSlay) {
                s.playerBoard.map { u ->
                    if (u.template.id == "card_nasus" && !u.isSilenced) {
                        u.copy(power = u.power + 1, health = u.health + 1, maxHealth = u.maxHealth + 1)
                    } else u
                }
            } else s.playerBoard
        )
    } else {
        s.copy(
            playerBoard = updated,
            playerGraveyard = s.playerGraveyard + target.template,
            playerHallowedDeadCount = s.playerHallowedDeadCount + hallowedDelta
        )
    }
    if (target.equippedGear != null) {
        s = returnEquipmentToHand(s, target.equippedGear, toPlayer = !isEnemy, logs = logs)
    }
    s = releaseCapturedUnits(s, target, logs)
    logs.add("${target.template.name} đã bị hạ gục.")

    // Thùng Thuốc Độc (Caustic Cask) Last Breath -> gây 1 sát thương lên cả 2 Nhà Chính
    if (!target.isSilenced && target.template.id == "card_caustic_cask") {
        s = dealDamageToEnemyNexus(s, 1, logs)
        s = dealDamageToPlayerNexus(s, 1, logs)
        logs.add("Thùng Thuốc Độc phát nổ gây 1 sát thương lên cả 2 Nhà Chính!")
    }

    // Lợn Rừng Sát Thủ Last Breath -> Nhận 1 ngọc năng lượng rỗng
    if (!target.isSilenced && target.template.id == "card_ruthless_boar" && !isEnemy) {
        s = RoundEngine.gainPlayerManaGem(s, empty = true, logs, "Trăng Trối: ${target.template.name}")
    }

    // Pipeline 4.2: Linh Hồn Lạc Lối Last Breath -> Tạo 1 Song Kiếm Ác Quỷ lên tay
    if (!target.isSilenced && target.template.id == "card_lost_soul") {
        val revenantTmpl = CardCatalog.getCard("card_twinblade_revenant")
        if (!isEnemy && s.playerHand.size < 10) {
            s = s.copy(playerHand = s.playerHand + RoundEngine.createHandInstance(revenantTmpl, isCreated = true))
            logs.add("Trăn Trối Linh Hồn Lạc Lối: Tạo Song Kiếm Ác Quỷ lên tay!")
        } else if (isEnemy) {
            s = RoundEngine.addEnemyCreatedCardToHand(s, revenantTmpl, logs)
        }
    }

    if (!target.isSilenced && target.template.id == "card_mageseeker_conservator" && !isEnemy && s.playerHand.size < 10) {
        val spellPool = CardCatalog.cards.values.filter {
            it.type == CardType.SPELL &&
                it.cost >= 6 &&
                it.region != com.example.model.Region.DEMACIA &&
                it.spellSpeed != com.example.model.SpellSpeed.SKILL &&
                it.isCollectibleReward
        }.ifEmpty {
            CardCatalog.cards.values.filter {
                it.type == CardType.SPELL &&
                    it.cost >= 6 &&
                    it.region != com.example.model.Region.DEMACIA &&
                    it.spellSpeed != com.example.model.SpellSpeed.SKILL
            }
        }
        val randomSpell = spellPool.randomOrNull(activeRng)
        if (randomSpell != null) {
            s = s.copy(playerHand = s.playerHand + RoundEngine.createHandInstance(randomSpell, isCreated = true))
            logs.add("Trăn Trối ${target.template.name}: Tạo trên tay ${randomSpell.name}!")
        }
    }

    if (lastBreathRally) {
        s = if (!isEnemy) RoundEngine.grantPlayerAttackToken(s, logs, "Trăn Trối Tập Hợp") else s.copy(enemyHasAttackToken = true)
        logs.add("Trăn Trối Tập Hợp: Nhận Biểu Tượng Tấn Công!")
    }

    // Ghi nhận đồng minh hy sinh trong vòng (Speaker, Hoàng Đế Thống Trị, Viego)
    s = recordUnitDeathSideEffects(s, target, isEnemy = isEnemy, logs = logs, rng = activeRng)

    // Relic & Epic Power on Ally Death
    if (!isEnemy) {
        s = PowerResolver.onAllyDeath(s, target, logs, activeRng)
        if (s.equippedRelics.any { it.id == "R0166" }) {
            s = dealDamageToEnemyNexus(s, 1, logs)
        }
    }
    // Relic: Voidborne Carapace (When any unit dies -> grant equipped champion its sharable keywords)
    if (s.equippedRelics.any { it.id == "R0049" }) {
        val sharable = target.keywords.filter { it.isSharablePositive }.toSet()
        if (sharable.isNotEmpty()) {
            s = s.copy(playerBoard = s.playerBoard.map { u ->
                if (u.template.isChampion) u.copy(keywords = u.keywords + sharable) else u
            })
        }
    }

    s = RoundEngine.syncChampionSpellsInHand(s)
    return CombatEngine.advanceRngStep(cleanCombatUnitReferences(s, unitId), rng)
}

internal fun recallUnit(
    state: CombatState,
    unitId: String,
    isEnemy: Boolean,
    isSpell: Boolean = true,
    fromAllyEffect: Boolean = false,
    logs: MutableList<String> = mutableListOf()
): CombatState {
    var s = state
    val board = if (isEnemy) s.enemyBoard else s.playerBoard
    val target = board.find { it.instanceId == unitId } ?: return s

    if (isSpell && !fromAllyEffect && target.hasSpellShield) {
        val updated = board.map {
            if (it.instanceId == unitId) it.copy(hasSpellShield = false, keywords = it.keywords - Keyword.SPELLSHIELD) else it
        }
        logs.add("Khiên Phép của ${target.template.name} đã hóa giải bài phép!")
        return if (isEnemy) s.copy(enemyBoard = updated) else s.copy(playerBoard = updated)
    }

    val origTemplate = target.ambushOriginalTemplate ?: target.template
    val updated = (if (isEnemy) s.enemyBoard else s.playerBoard).filterNot { it.instanceId == unitId }
    s = if (isEnemy) {
        val nextHand = if (s.enemyHand.size < 10) s.enemyHand + origTemplate else s.enemyHand
        s.copy(
            enemyBoard = updated,
            enemyHand = nextHand
        )
    } else {
        val items = target.attachedItems
        val effStats = origTemplate.effectiveStats(items)
        val itemKws = items.flatMap { it.allGrantedKeywords }.toSet()
        val hasLurk = origTemplate.keywords.contains(Keyword.LURK) || itemKws.contains(Keyword.LURK)
        val lurkPow = if (hasLurk) s.playerLurkBonus else 0
        val recalledCard = HandCardInstance(
            instanceId = "hc_${CombatEngine.generateId()}",
            template = origTemplate,
            attachedItems = items,
            effectiveCost = effStats.effectiveCost,
            bonusPower = effStats.bonusPower + lurkPow,
            bonusHealth = effStats.bonusHealth,
            extraKeywords = itemKws,
            isFleeting = origTemplate.keywords.contains(Keyword.FLEETING),
            isCreated = false
        )
        val nextHand = if (s.playerHand.size < 10) s.playerHand + recalledCard else s.playerHand
        if (s.playerHand.size >= 10) {
            logs.add("Đầy tay! ${origTemplate.name} bị Hủy Diệt khi Triệu Hồi về tay.")
        }
        s.copy(
            playerBoard = updated,
            playerHand = nextHand
        )
    }
    if (target.equippedGear != null) {
        s = returnEquipmentToHand(s, target.equippedGear, toPlayer = !isEnemy, logs = logs)
    }
    s = releaseCapturedUnits(s, target, logs)
    logs.add("${origTemplate.name} bị Triệu Hồi về tay.")
    s = RoundEngine.syncChampionSpellsInHand(s)
    return cleanCombatUnitReferences(s, unitId)
}

internal fun obliterateUnit(
    state: CombatState,
    unitId: String,
    isEnemy: Boolean,
    isSpell: Boolean = true,
    fromAllyEffect: Boolean = false,
    logs: MutableList<String> = mutableListOf()
): CombatState {
    var s = state
    val board = if (isEnemy) s.enemyBoard else s.playerBoard
    val target = board.find { it.instanceId == unitId } ?: return s

    if (isSpell && !fromAllyEffect && target.hasSpellShield) {
        val updated = board.map {
            if (it.instanceId == unitId) it.copy(hasSpellShield = false, keywords = it.keywords - Keyword.SPELLSHIELD) else it
        }
        logs.add("Khiên Phép của ${target.template.name} đã hóa giải bài phép!")
        return if (isEnemy) s.copy(enemyBoard = updated) else s.copy(playerBoard = updated)
    }

    val updated = (if (isEnemy) s.enemyBoard else s.playerBoard).filterNot { it.instanceId == unitId }
    s = if (isEnemy) {
        s.copy(enemyBoard = updated)
    } else {
        s.copy(playerBoard = updated)
    }
    if (target.equippedGear != null) {
        s = returnEquipmentToHand(s, target.equippedGear, toPlayer = !isEnemy, logs = logs)
    }
    s = releaseCapturedUnits(s, target, logs)
    logs.add("${target.template.name} bị Hủy Diệt!")
    s = RoundEngine.syncChampionSpellsInHand(s)
    return cleanCombatUnitReferences(s, unitId)
}

internal fun captureUnit(
    state: CombatState,
    captorId: String,
    captorIsPlayer: Boolean,
    targetId: String,
    targetIsEnemy: Boolean,
    isSpell: Boolean = true,
    fromAllyEffect: Boolean = false,
    logs: MutableList<String> = mutableListOf()
): CombatState {
    var s = state
    val captorBoard = if (captorIsPlayer) s.playerBoard else s.enemyBoard
    val captor = captorBoard.find { it.instanceId == captorId } ?: return s
    val targetBoard = if (targetIsEnemy) s.enemyBoard else s.playerBoard
    val target = targetBoard.find { it.instanceId == targetId } ?: return s
    if (captorId == targetId) return s

    if (isSpell && !fromAllyEffect && target.hasSpellShield) {
        val updated = targetBoard.map {
            if (it.instanceId == targetId) it.copy(hasSpellShield = false, keywords = it.keywords - Keyword.SPELLSHIELD) else it
        }
        logs.add("Khiên Phép của ${target.template.name} đã hóa giải bài phép!")
        return if (targetIsEnemy) s.copy(enemyBoard = updated) else s.copy(playerBoard = updated)
    }

    val (unequippedTarget, gear) = detachEquipmentFromUnit(target)
    val storedCopy = unequippedTarget.copy(
        isStunned = false,
        isFrostbitten = false,
        frostbiteReduction = null,
        hasBarrier = unequippedTarget.keywords.contains(Keyword.BARRIER),
        equippedGear = null,
        equippedGearName = null,
        capturedUnits = emptyList()
    )
    val trigger6StarTahm = captorIsPlayer &&
        s.championId == "champ_tahm_kench" &&
        s.starLevel >= 6 &&
        targetIsEnemy &&
        captor.template.id == "card_tahm_kench" &&
        captor.isLeveledUp &&
        !captor.isSilenced

    val positiveKws = if (trigger6StarTahm) {
        buildSet {
            addAll(storedCopy.keywords.filter { it.isSharablePositive })
            if (storedCopy.hasBarrier) add(Keyword.BARRIER)
            if (storedCopy.hasSpellShield) add(Keyword.SPELLSHIELD)
            if (storedCopy.hasDeathless) add(Keyword.DEATHLESS)
        }
    } else emptySet()
    val tempPow = if (trigger6StarTahm) maxOf(0, storedCopy.effectivePower) else 0
    val tempHp = if (trigger6StarTahm) maxOf(0, storedCopy.health) else 0
    val grantedImpact = if (trigger6StarTahm && positiveKws.contains(Keyword.IMPACT)) {
        maxOf(1, storedCopy.impactStacks)
    } else 0
    val grantedSpirit = if (trigger6StarTahm && positiveKws.contains(Keyword.SPIRIT)) {
        maxOf(1, storedCopy.spiritStacks)
    } else 0

    val updatedCaptorBoard = (if (captorIsPlayer) s.playerBoard else s.enemyBoard).map {
        if (it.instanceId == captorId) {
            it.copy(
                power = it.power + tempPow,
                health = it.health + tempHp,
                maxHealth = it.maxHealth + tempHp,
                keywords = it.keywords + positiveKws,
                impactStacks = it.impactStacks + grantedImpact,
                spiritStacks = it.spiritStacks + grantedSpirit,
                hasBarrier = it.hasBarrier || positiveKws.contains(Keyword.BARRIER),
                hasSpellShield = it.hasSpellShield || positiveKws.contains(Keyword.SPELLSHIELD),
                hasDeathless = it.hasDeathless || positiveKws.contains(Keyword.DEATHLESS),
                levelProgress = it.levelProgress + 1,
                capturedUnits = it.capturedUnits + storedCopy
            )
        } else it
    }
    s = if (captorIsPlayer) {
        s.copy(
            playerBoard = updatedCaptorBoard,
            roundTempPowerBuffs = if (tempPow > 0) {
                s.roundTempPowerBuffs + (captorId to ((s.roundTempPowerBuffs[captorId] ?: 0) + tempPow))
            } else s.roundTempPowerBuffs,
            roundTempHealthBuffs = if (tempHp > 0) {
                s.roundTempHealthBuffs + (captorId to ((s.roundTempHealthBuffs[captorId] ?: 0) + tempHp))
            } else s.roundTempHealthBuffs
        )
    } else {
        s.copy(enemyBoard = updatedCaptorBoard)
    }

    val updatedTargetBoard = (if (targetIsEnemy) s.enemyBoard else s.playerBoard).filterNot { it.instanceId == targetId }
    s = if (targetIsEnemy) s.copy(enemyBoard = updatedTargetBoard) else s.copy(playerBoard = updatedTargetBoard)
    if (gear != null) {
        s = returnEquipmentToHand(s, gear, toPlayer = !targetIsEnemy, logs = logs)
    }
    s = releaseCapturedUnits(s, target, logs)
    logs.add("${captor.template.name} đã Giam Cầm ${target.template.name}!")
    if (trigger6StarTahm) {
        if (positiveKws.isNotEmpty()) {
            s = RoundEngine.refreshEvolveAndSeenKeywords(s, logs)
        }
        val kwText = if (positiveKws.isNotEmpty()) {
            " và nhận vĩnh viễn từ khóa (${positiveKws.joinToString(", ") { it.displayName }})"
        } else ""
        logs.add("Yến Tiệc Vua Sông (6★): ${captor.template.name} nhận +$tempPow|+$tempHp trong vòng này$kwText!")
    }
    if (captorIsPlayer && s.championId == "champ_tahm_kench" && s.starLevel >= 2 && s.playerHand.size < 10) {
        val baseCopy = RoundEngine.createHandInstance(storedCopy.template, isFleeting = false, isCreated = true)
        val discountedCopy = baseCopy.copy(effectiveCost = maxOf(0, baseCopy.effectiveCost - 1))
        s = s.copy(playerHand = s.playerHand + discountedCopy)
        logs.add("Giao Kèo Dài Hạn (2★): Tạo trên tay 1 bản sao ${storedCopy.template.name} giảm 1 tiêu hao!")
    }
    s = RoundEngine.syncChampionSpellsInHand(s)
    return cleanCombatUnitReferences(s, targetId)
}

internal fun silenceUnit(
    state: CombatState,
    unitId: String,
    isEnemy: Boolean,
    isSpell: Boolean = true,
    fromAllyEffect: Boolean = false,
    logs: MutableList<String> = mutableListOf()
): CombatState {
    var s = state
    val board = if (isEnemy) s.enemyBoard else s.playerBoard
    val target = board.find { it.instanceId == unitId } ?: return s

    if (isSpell && !fromAllyEffect && target.hasSpellShield) {
        val updated = board.map {
            if (it.instanceId == unitId) it.copy(hasSpellShield = false, keywords = it.keywords - Keyword.SPELLSHIELD) else it
        }
        logs.add("Khiên Phép của ${target.template.name} đã hóa giải Câm Lặng!")
        return if (isEnemy) s.copy(enemyBoard = updated) else s.copy(playerBoard = updated)
    }

    val origTemplate = target.ambushOriginalTemplate ?: target.template
    val basePow = origTemplate.basePower
    val baseMaxHp = origTemplate.baseHealth
    val keptHp = maxOf(1, minOf(target.health, baseMaxHp))
    val silenced = target.copy(
        template = origTemplate,
        power = basePow,
        health = keptHp,
        maxHealth = baseMaxHp,
        keywords = setOf(Keyword.SILENCE),
        impactStacks = 0,
        spiritStacks = 0,
        gloomStacks = 0,
        hasBarrier = false,
        hasSpellShield = false,
        isStunned = false,
        isFrostbitten = false,
        frostbiteReduction = null,
        isSilenced = true,
        isShackled = false,
        hasDeathless = false,
        hasEnlightenedBonusApplied = false,
        hasDeepBonusApplied = false,
        hasEvolveBonusApplied = false,
        supportPowerBonus = 0,
        supportHealthBonus = 0,
        supportKeyword = null,
        equippedGear = null,
        equippedGearName = null,
        equippedGearForgeBonus = 0,
        isAttachBond = false,
        isHiddenAmbush = false,
        disguisedAs = null,
        ambushOriginalTemplate = null,
        capturedUnits = emptyList(),
        killCount = 0
    )
    val updatedBoard = board.map { if (it.instanceId == unitId) silenced else it }
    s = if (isEnemy) {
        s.copy(enemyBoard = updatedBoard)
    } else {
        s.copy(
            playerBoard = updatedBoard,
            roundSupportPowerBuffs = s.roundSupportPowerBuffs - unitId,
            roundSupportHealthBuffs = s.roundSupportHealthBuffs - unitId,
            roundSupportKeywords = s.roundSupportKeywords - unitId
        )
    }
    s = releaseCapturedUnits(s, target, logs)
    logs.add("${target.template.name} bị Câm Lặng!")
    return s
}

internal fun applySpirit(
    state: CombatState,
    unitId: String,
    isEnemy: Boolean,
    stacks: Int = 1,
    logs: MutableList<String> = mutableListOf()
): CombatState {
    if (stacks <= 0) return state
    val board = if (isEnemy) state.enemyBoard else state.playerBoard
    val target = board.find { it.instanceId == unitId } ?: return state
    val updated = board.map { u ->
        if (u.instanceId == unitId) {
            u.copy(
                power = u.power + stacks,
                health = u.health + stacks,
                maxHealth = u.maxHealth + stacks,
                spiritStacks = u.spiritStacks + stacks,
                keywords = u.keywords + Keyword.SPIRIT
            )
        } else u
    }
    logs.add("${target.template.name} nhận Tinh Linh +$stacks|+$stacks.")
    val updatedState = if (isEnemy) state.copy(enemyBoard = updated) else state.copy(playerBoard = updated)
    return if (!isEnemy) RoundEngine.refreshEvolveAndSeenKeywords(updatedState, logs) else updatedState
}

internal fun applyGloom(
    state: CombatState,
    unitId: String,
    isEnemy: Boolean,
    stacks: Int = 1,
    isSpell: Boolean = false,
    fromAllyEffect: Boolean = false,
    logs: MutableList<String> = mutableListOf()
): CombatState {
    if (stacks <= 0) return state
    val board = if (isEnemy) state.enemyBoard else state.playerBoard
    val target = board.find { it.instanceId == unitId } ?: return state

    if (isSpell && !fromAllyEffect && target.hasSpellShield) {
        val updated = board.map {
            if (it.instanceId == unitId) it.copy(hasSpellShield = false, keywords = it.keywords - Keyword.SPELLSHIELD) else it
        }
        logs.add("Khiên Phép của ${target.template.name} đã hóa giải U Ám!")
        return if (isEnemy) state.copy(enemyBoard = updated) else state.copy(playerBoard = updated)
    }

    val newHp = target.health - stacks
    val newMaxHp = maxOf(0, target.maxHealth - stacks)
    val updated = board.map { u ->
        if (u.instanceId == unitId) {
            u.copy(
                health = newHp,
                maxHealth = newMaxHp,
                gloomStacks = u.gloomStacks + stacks,
                keywords = u.keywords + Keyword.GLOOM
            )
        } else u
    }
    var s = if (isEnemy) state.copy(enemyBoard = updated) else state.copy(playerBoard = updated)
    logs.add("${target.template.name} chịu U Ám -$stacks|-$stacks.")
    if (newHp <= 0) {
        s = removeUnit(s, unitId, isEnemy = isEnemy, logs = logs)
    }
    return s
}

internal fun frostbiteUnit(
    state: CombatState,
    unitId: String,
    isEnemy: Boolean,
    isSpell: Boolean = true,
    fromAllyEffect: Boolean = false,
    logs: MutableList<String> = mutableListOf()
): CombatState {
    val board = if (isEnemy) state.enemyBoard else state.playerBoard
    val target = board.find { it.instanceId == unitId } ?: return state

    if (isSpell && !fromAllyEffect && target.hasSpellShield) {
        val updated = board.map {
            if (it.instanceId == unitId) it.copy(hasSpellShield = false, keywords = it.keywords - Keyword.SPELLSHIELD) else it
        }
        logs.add("Khiên Phép của ${target.template.name} đã hóa giải Đóng Băng!")
        return if (isEnemy) state.copy(enemyBoard = updated) else state.copy(playerBoard = updated)
    }

    val wasFrostbitten = target.isFrostbitten
    val dropAmount = target.effectivePower
    val nextReduction = (target.frostbiteReduction ?: 0) + dropAmount
    val updated = board.map {
        if (it.instanceId == unitId) {
            it.copy(isFrostbitten = true, frostbiteReduction = nextReduction)
        } else it
    }
    logs.add("Đã Đóng Băng ${target.template.name}.")
    return if (isEnemy) {
        state.copy(
            enemyBoard = updated,
            enemiesFrostbittenCount = state.enemiesFrostbittenCount + (if (!wasFrostbitten) 1 else 0)
        )
    } else {
        state.copy(playerBoard = updated)
    }
}

internal fun stunUnit(
    state: CombatState,
    unitId: String,
    isEnemy: Boolean,
    isSpell: Boolean = false,
    fromAllyEffect: Boolean = false,
    logs: MutableList<String> = mutableListOf()
): CombatState {
    var s = state
    val board = if (isEnemy) s.enemyBoard else s.playerBoard
    val target = board.find { it.instanceId == unitId } ?: return s

    if (isSpell && !fromAllyEffect && target.hasSpellShield) {
        val updated = board.map {
            if (it.instanceId == unitId) it.copy(hasSpellShield = false, keywords = it.keywords - Keyword.SPELLSHIELD) else it
        }
        logs.add("Khiên Phép của ${target.template.name} đã hóa giải bài phép!")
        return if (isEnemy) s.copy(enemyBoard = updated) else s.copy(playerBoard = updated)
    }

    val updatedBoard = board.map {
        if (it.instanceId == unitId) it.copy(isStunned = true, keywords = it.keywords + Keyword.STUN) else it
    }
    s = if (isEnemy) {
        s.copy(
            enemyBoard = updatedBoard,
            enemiesStunnedCount = s.enemiesStunnedCount + 1
        )
    } else {
        s.copy(playerBoard = updatedBoard)
    }
    s = cleanCombatUnitReferences(s, unitId)
    logs.add("Đã làm Choáng ${target.template.name}.")

    if (isEnemy) {
        val yasuos = s.playerBoard.filter { it.template.id == "card_yasuo" && !it.isSilenced }
        yasuos.forEach { yasuo ->
            val baseDmg = if (yasuo.isLeveledUp) yasuo.effectivePower else 2
            val dmg = calculateFinalDamage(baseDmg, yasuo.template, s, sourceIsPlayer = true)
            s = damageUnit(s, unitId, isEnemy = true, damage = dmg, logs = logs)
            logs.add("Yasuo chém ${target.template.name} đang Choáng gây $dmg sát thương!")
        }
        if (s.championId == "champ_yasuo" && s.starLevel >= 6) {
            val star6Dmg = calculateFinalDamage(5, null, s, sourceIsPlayer = true)
            s = damageUnit(s, unitId, isEnemy = true, damage = star6Dmg, logs = logs)
        }
        s = s.copy(playerBoard = s.playerBoard.map {
            if (it.template.id == "card_fae_blader" && !it.isSilenced) it.copy(power = it.power + 2) else it
        })
    }
    return s
}

internal fun stunEnemyUnit(state: CombatState, unitId: String, logs: MutableList<String>): CombatState =
    stunUnit(state, unitId, isEnemy = true, isSpell = false, fromAllyEffect = false, logs = logs)

internal fun recordUnitDeathSideEffects(
    state: CombatState,
    deadUnit: UnitOnBoard,
    isEnemy: Boolean,
    logs: MutableList<String>,
    excludedViegoIds: Set<String> = emptySet(),
    rng: Random = Random.Default
): CombatState {
    var s = state
    val activeRng = CombatEngine.resolveRng(s, rng)
    s = if (isEnemy) {
        s.copy(
            enemyAllyDiedThisRound = true,
            enemyUnitsDiedThisRound = s.enemyUnitsDiedThisRound + deadUnit.template,
            tempPossessedReturns = s.tempPossessedReturns - deadUnit.instanceId
        )
    } else {
        val followers = if (!deadUnit.template.isChampion && deadUnit.template.type != CardType.LANDMARK) {
            s.playerFollowersDiedThisRound + deadUnit
        } else {
            s.playerFollowersDiedThisRound
        }
        val allyDiedDelta = if (deadUnit.template.type != CardType.LANDMARK) 1 else 0
        s.copy(
            playerAllyDiedThisRound = true,
            playerAlliesDiedCountThisRound = s.playerAlliesDiedCountThisRound + allyDiedDelta,
            playerFollowersDiedThisRound = followers,
            tempPossessedReturns = s.tempPossessedReturns - deadUnit.instanceId
        )
    }

    if (!deadUnit.isSilenced) {
        when (deadUnit.template.id) {
            // Quý Tộc (Last Breath): Triệu hồi 1 Nhện (1/1)
            "card_hapless_aristocrat" -> {
                val spiderTmpl = CardCatalog.getCard("card_spiderling")
                if (isEnemy && s.enemyBoard.size < 6) {
                    s = summonEnemyUnitFromPool(s, spiderTmpl, spendMana = 0, logs = logs, rng = activeRng)
                } else if (!isEnemy && s.playerBoard.size < 6) {
                    s = summonPlayerUnit(s, RoundEngine.createHandInstance(spiderTmpl), logs, rng = activeRng).first
                }
            }
            // Lão Ngư Vô Lo -> triệu hồi 1 Hiểm Họa Biển Sâu (4|4) Cảm Tử
            "card_old_timer" -> {
                val horror = CardCatalog.getCard("card_abyssal_horror")
                if (isEnemy && s.enemyBoard.size < 6) {
                    s = summonEnemyUnitFromPool(s, horror, spendMana = 0, logs = logs, rng = activeRng)
                } else if (!isEnemy && s.playerBoard.size < 6) {
                    s = summonPlayerUnit(s, RoundEngine.createHandInstance(horror), logs, rng = activeRng).first
                }
            }
            // Cá Mập Chiến Xa -> tăng bộ đếm hồi sinh khi đồng minh Cảm Tử tấn công
            "card_shark_chariot" -> {
                s = if (isEnemy) {
                    s.copy(enemyDeadSharkChariots = s.enemyDeadSharkChariots + 1)
                } else {
                    s.copy(playerDeadSharkChariots = s.playerDeadSharkChariots + 1)
                }
            }
            // Ma Phiền Toái -> tráo 2 bản sao vào bộ bài đối thủ
            "card_pesky_specter" -> {
                val pesky = CardCatalog.getCard("card_pesky_specter")
                if (isEnemy) {
                    val nextPile = (s.playerDrawPile + List(2) { RoundEngine.createHandInstance(pesky, isCreated = true) }).shuffled(activeRng)
                    s = s.copy(playerDrawPile = nextPile)
                    logs.add("Ma Phiền Toái tráo 2 bản sao vào bộ bài của bạn!")
                } else {
                    val nextEnemyPile = (s.enemyDrawPile + List(2) { pesky }).shuffled(activeRng)
                    s = s.copy(enemyDrawPile = nextEnemyPile)
                    logs.add("Ma Phiền Toái tráo 2 bản sao vào bộ bài địch!")
                }
            }
        }
    }

    val powerKey = RoundEngine.canonicalEnemyPowerKey(s.encounterNode.enemyPowerTitle)
    if (isEnemy && powerKey == "CREEPING_WEB" && deadUnit.template.id in spiderCardIds) {
        s = dealDamageToPlayerNexus(s, 1, logs)
        logs.add("Lưới Nhện Rình Rập gây 1 sát thương lên Nhà Chính của bạn!")
    }
    if (powerKey == "CURSE_OF_TORMENT") {
        s = if (isEnemy) {
            s.copy(enemyBoard = s.enemyBoard.map {
                if (it.template.type != CardType.LANDMARK) {
                    it.copy(power = it.power + 1, health = it.health + 1, maxHealth = it.maxHealth + 1)
                } else it
            })
        } else {
            s.copy(playerBoard = s.playerBoard.map {
                if (it.template.type != CardType.LANDMARK) {
                    it.copy(power = it.power + 1, health = it.health + 1, maxHealth = it.maxHealth + 1)
                } else it
            })
        }
        logs.add("Lời Nguyền Thống Khổ ban +1|+1 cho các đơn vị còn lại!")
    }

    // Viego theo dõi đồng minh hy sinh (20+ Sức Mạnh -> Thăng Cấp Lv2; lần đầu mỗi vòng triệu hồi Màn Sương Xâm Chiếm)
    val deadPower = maxOf(0, deadUnit.effectivePower)
    if (isEnemy) {
        val hasActiveViego = s.enemyBoard.any {
            it.template.id == "card_viego" &&
                !it.isSilenced &&
                it.instanceId != deadUnit.instanceId &&
                it.instanceId !in excludedViegoIds
        }
        if (hasActiveViego) {
            val shouldSummonMist = !s.enemyOtherAllyDiedForViegoThisRound && s.enemyBoard.size < 6
            var enemyViegoJustLeveled = false
            val updatedEnemy = s.enemyBoard.map { u ->
                if (u.template.id == "card_viego" && !u.isSilenced && u.instanceId !in excludedViegoIds) {
                    val nextProg = u.levelProgress + deadPower
                    if (!u.isLeveledUp && nextProg >= 20) {
                        enemyViegoJustLeveled = true
                        logs.add("★ Viego ĐÃ THĂNG CẤP Lv2! (+${u.template.levelUpPowerBonus}|+${u.template.levelUpHealthBonus})")
                        ChampionLevelUpEngine.upgradeChampionUnitToLv2(u).copy(levelProgress = nextProg)
                    } else {
                        u.copy(levelProgress = nextProg)
                    }
                } else u
            }
            s = s.copy(
                enemyBoard = updatedEnemy,
                enemyOtherAllyDiedForViegoThisRound = s.enemyOtherAllyDiedForViegoThisRound || shouldSummonMist
            )
            if (enemyViegoJustLeveled) {
                s = ChampionLevelUpEngine.registerLeveledUpChampionsAndSyncBoard(s, listOf("card_viego"), isPlayer = false)
            }
            if (shouldSummonMist) {
                s = summonEnemyUnitFromPool(s, CardCatalog.getCard("card_encroaching_mist"), spendMana = 0, logs = logs, rng = activeRng)
            }
        }
    } else {
        val hasActiveViego = s.playerBoard.any {
            it.template.id == "card_viego" &&
                !it.isSilenced &&
                it.instanceId != deadUnit.instanceId &&
                it.instanceId !in excludedViegoIds
        }
        if (hasActiveViego) {
            val shouldSummonMist = !s.playerOtherAllyDiedForViegoThisRound && s.playerBoard.size < 6
            var playerViegoJustLeveled = false
            val updatedPlayer = s.playerBoard.map { u ->
                if (u.template.id == "card_viego" && !u.isSilenced && u.instanceId !in excludedViegoIds) {
                    val nextProg = u.levelProgress + deadPower
                    if (!u.isLeveledUp && nextProg >= 20) {
                        playerViegoJustLeveled = true
                        logs.add("★ Viego của bạn ĐÃ THĂNG CẤP Lv2! (+${u.template.levelUpPowerBonus}|+${u.template.levelUpHealthBonus})")
                        ChampionLevelUpEngine.upgradeChampionUnitToLv2(u).copy(levelProgress = nextProg)
                    } else {
                        u.copy(levelProgress = nextProg)
                    }
                } else u
            }
            s = s.copy(
                playerBoard = updatedPlayer,
                playerOtherAllyDiedForViegoThisRound = s.playerOtherAllyDiedForViegoThisRound || shouldSummonMist
            )
            if (playerViegoJustLeveled) {
                s = ChampionLevelUpEngine.registerLeveledUpChampionsAndSyncBoard(s, listOf("card_viego"), isPlayer = true)
                s = ChampionLevelUpEngine.applyPlayerLevelUpRelicsAndPowers(s, listOf("card_viego"), logs)
            }
            if (shouldSummonMist) {
                s = summonPlayerUnit(s, RoundEngine.createHandInstance(CardCatalog.getCard("card_encroaching_mist")), logs, rng = activeRng).first
            }
        }
    }
    return CombatEngine.advanceRngStep(s, rng)
}

internal fun healAllyUnit(
    state: CombatState,
    unitId: String,
    amount: Int,
    logs: MutableList<String>
): CombatState {
    if (amount <= 0) return state
    val target = state.playerBoard.find { it.instanceId == unitId && it.template.type != CardType.LANDMARK }
        ?: return state
    val newHp = minOf(target.maxHealth, target.health + amount)
    val healed = maxOf(0, newHp - target.health)
    if (healed <= 0) return state

    val s = state.copy(
        playerBoard = state.playerBoard.map { u ->
            if (u.instanceId == unitId) u.copy(health = newHp) else u
        }
    )
    logs.add("Hồi $healed Máu cho ${target.template.name}.")
    return s
}

internal fun resolveTahmKenchObliterateAndRelease(
    state: CombatState,
    unitId: String,
    releaseAllies: Boolean,
    logs: MutableList<String>,
    isLevelUp: Boolean = false
): CombatState {
    val tahm = state.playerBoard.find { it.instanceId == unitId } ?: return state
    if (tahm.capturedUnits.isEmpty()) return state
    val (allies, enemies) = tahm.capturedUnits.partition { it.ownerIsPlayer }
    if (enemies.isEmpty() && (!releaseAllies || allies.isEmpty())) return state

    var s = state
    val remaining = if (releaseAllies) emptyList() else allies
    s = s.copy(playerBoard = s.playerBoard.map { u ->
        if (u.instanceId == unitId) u.copy(capturedUnits = remaining) else u
    })
    if (enemies.isNotEmpty()) {
        logs.add("Tahm Kench Hủy Diệt ${enemies.size} kẻ địch đang bị Bắt Giữ!")
    }
    val releasedAlliesList = mutableListOf<UnitOnBoard>()
    if (releaseAllies && allies.isNotEmpty()) {
        for (cap in allies) {
            if (s.playerBoard.size < 6) {
                val restored = cap.copy(
                    isStunned = false,
                    isFrostbitten = false,
                    frostbiteReduction = null,
                    hasBarrier = cap.keywords.contains(Keyword.BARRIER)
                )
                s = s.copy(playerBoard = s.playerBoard + restored)
                releasedAlliesList.add(restored)
                logs.add("Tahm Kench thả ${restored.template.name} trở lại Hàng Chờ!")
            }
        }
    }
    s = s.copy(
        lastTahmFeastEvent = TahmFeastEventRecord(
            eventId = "feast_${CombatEngine.generateId()}",
            tahmInstanceId = unitId,
            isLevelUp = isLevelUp,
            obliteratedEnemies = enemies,
            releasedAllies = releasedAlliesList
        )
    )
    return s
}
