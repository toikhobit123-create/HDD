package com.example.engine

import com.example.model.CardCatalog
import com.example.model.CardEffectType
import com.example.model.CardTemplate
import com.example.model.CardType
import com.example.model.HandCardInstance
import com.example.model.ItemTemplate
import com.example.model.Keyword
import com.example.model.SpellSpeed
import com.example.model.UnitOnBoard
import kotlin.random.Random

internal object SpellResolver {

    fun canPlayCard(state: CombatState, card: HandCardInstance): Boolean =
        com.example.engine.canPlayCard(state, card)

    fun canPlayCard(
        state: CombatState,
        card: CardTemplate,
        isPlayer: Boolean,
        effectiveCost: Int = card.cost
    ): Boolean = com.example.engine.canPlayCard(state, card, isPlayer, effectiveCost)

    fun isBurstDirectNexusDamageSpell(card: CardTemplate): Boolean =
        com.example.engine.isBurstDirectNexusDamageSpell(card)

    fun requiresPlayerTarget(card: CardTemplate): Boolean =
        com.example.engine.requiresPlayerTarget(card)

    fun requiredPlayerTargetCount(card: CardTemplate): Int =
        com.example.engine.requiredPlayerTargetCount(card)

    fun getValidSpellTargetIds(state: CombatState, card: CardTemplate): Pair<Set<String>, Set<String>> =
        com.example.engine.getValidSpellTargetIds(state, card)

    fun isAllyOnlySpell(state: CombatState, card: CardTemplate): Boolean =
        com.example.engine.isAllyOnlySpell(state, card)

    fun calculateFinalDamage(
        baseDamage: Int,
        card: CardTemplate? = null,
        state: CombatState,
        sourceIsPlayer: Boolean = true,
        extraBonus: Int = 0
    ): Int = com.example.engine.calculateFinalDamage(baseDamage, card, state, sourceIsPlayer, extraBonus)

    fun playCardFromHand(
        state: CombatState,
        handCardId: String,
        targetUnitId: String? = null,
        rng: Random = Random.Default
    ): CombatState {
        val card = state.playerHand.find { it.instanceId == handCardId } ?: return state
        if (!state.canPlayCard(card)) return state
        val activeRng = CombatEngine.resolveRng(state, rng)

        val cost = maxOf(0, state.effectivePlayCost(card))
        val isSpellLike = card.template.type == CardType.SPELL || card.template.type == CardType.CURSE
        val wasNightfall = state.playerCardsPlayedThisRound > 0
        val payWithHealth = PowerResolver.shouldPayFirstCardWithHealth(state)

        val maxRegularMana = maxOf(state.playerMaxMana, state.playerMana).coerceIn(1, 10)
        var newMana = state.playerMana.coerceIn(0, maxRegularMana)
        var newSpellMana = state.playerSpellMana.coerceIn(0, 3)
        var nextPlayerNexusHp = state.playerNexusHp

        if (payWithHealth) {
            nextPlayerNexusHp = maxOf(0, nextPlayerNexusHp - cost)
        } else if (isSpellLike) {
            val spellUsed = minOf(newSpellMana, cost)
            newSpellMana = (newSpellMana - spellUsed).coerceIn(0, 3)
            newMana = (newMana - (cost - spellUsed)).coerceIn(0, maxRegularMana)
        } else {
            newMana = (newMana - cost).coerceIn(0, maxRegularMana)
        }

        val logs = state.combatLog.toMutableList()
        if (payWithHealth && cost > 0) {
            logs.add("Lời Nguyền Toàn Tri: Trả $cost Máu Nhà Chính thay Năng Lượng và sao chép ${card.template.name}!")
        }
        val itemManaRefill = card.attachedItems.sumOf { it.refillManaOnPlay }
        if (itemManaRefill > 0) {
            val refillCap = state.playerMaxMana.coerceIn(1, 10)
            newMana = minOf(refillCap, newMana + itemManaRefill).coerceIn(0, refillCap)
            logs.add("${card.template.name} hồi +$itemManaRefill Năng Lượng.")
        }

        val resolvedSpeed = state.effectiveSpellSpeed(card.template)
        val isInCombat = state.phase == CombatPhase.COMBAT_DECLARE_ATTACK_PHASE ||
            state.phase == CombatPhase.COMBAT_DECLARE_BLOCK_PHASE
        val usedFastInCombat = isSpellLike &&
            resolvedSpeed == SpellSpeed.FAST &&
            isInCombat

        var s = state.copy(
            playerNexusHp = nextPlayerNexusHp,
            playerMana = newMana,
            playerSpellMana = newSpellMana,
            playerHand = state.playerHand.filterNot { it.instanceId == handCardId },
            playerCardsPlayedThisRound = state.playerCardsPlayedThisRound + 1,
            playerSpellsAndSkillsThisRound = state.playerSpellsAndSkillsThisRound + if (card.template.type == CardType.SPELL) 1 else 0,
            playedCardIdsThisGame = state.playedCardIdsThisGame + card.template.id,
            playedRegionsThisGame = state.playedRegionsThisGame + card.template.region,
            playerFastSpellUsedInCombat = state.playerFastSpellUsedInCombat || usedFastInCombat,
            combatLog = logs
        )

        val manaHealCount = card.attachedItems.count { it.onPlayHealNexusEqualToCurrentMana }
        if (manaHealCount > 0 && s.playerMana > 0) {
            val healAmt = s.playerMana * manaHealCount
            val healedHp = minOf(s.playerMaxHp, s.playerNexusHp + healAmt)
            val actualHeal = healedHp - s.playerNexusHp
            s = s.copy(playerNexusHp = healedHp)
            if (actualHeal > 0) {
                logs.add("${card.template.name} (Suối Nguồn Sinh Lực): Hồi +$actualHeal Máu Nhà Chính!")
            }
        }

        s = PowerResolver.onCreatedCardPlayed(s, card, logs)

        if (card.isCreated) {
            var augmentTriggered = false
            s = s.copy(playerBoard = s.playerBoard.map { u ->
                if (!u.isSilenced && u.keywords.contains(Keyword.AUGMENT)) {
                    augmentTriggered = true
                    u.copy(power = u.power + 1)
                } else u
            })
            if (augmentTriggered) {
                logs.add("Nâng Cấp kích hoạt (+1|+0) từ lá bài được tạo ${card.template.name}!")
            }
        }

        if (s.championId == "champ_jinx" && s.starLevel >= 1) {
            s = CombatResolutionEngine.dealDamageToEnemyNexus(s, 1, logs)
            if (s.starLevel >= 3 && s.enemyBoard.isNotEmpty()) {
                val target = s.enemyBoard.random(activeRng)
                s = CombatResolutionEngine.damageUnit(s, target.instanceId, isEnemy = true, damage = 1, logs = logs, rng = activeRng)
            }
            logs.add("Sức Mạnh Sao Jinx gây 1 sát thương!")
        }

        if (card.attachedItems.any { it.onPlayDrawOne } ||
            card.template.id == "card_zaunite_urchin" ||
            card.template.id == "card_shadow_assassin"
        ) {
            s = RoundEngine.drawPlayerCard(s, activeRng)
        }

        val emptyManaGemCount = card.attachedItems.count { it.onPlayGainEmptyManaGem }
        if (emptyManaGemCount > 0) {
            repeat(emptyManaGemCount) {
                s = RoundEngine.gainPlayerManaGem(s, empty = true, logs = logs, sourceLabel = "Ngọc Mana")
            }
        }

        if (s.mutators.any { it.id == "mut_glorious_assembly" } && isSpellLike) {
            s = s.copy(playerBoard = s.playerBoard.map { it.copy(power = it.power + 1) })
        }

        val explosiveBuffTargets = s.playerBoard.filter { u ->
            !u.isSilenced && u.attachedItems.any { it.onCardPlayedTempBuff }
        }
        if (explosiveBuffTargets.isNotEmpty()) {
            val nextTempPow = s.roundTempPowerBuffs.toMutableMap()
            val nextTempHp = s.roundTempHealthBuffs.toMutableMap()
            val bonusMap = explosiveBuffTargets.associate { u ->
                val stacks = u.attachedItems.count { it.onCardPlayedTempBuff }
                nextTempPow[u.instanceId] = (nextTempPow[u.instanceId] ?: 0) + stacks
                nextTempHp[u.instanceId] = (nextTempHp[u.instanceId] ?: 0) + stacks
                u.instanceId to stacks
            }
            s = s.copy(
                playerBoard = s.playerBoard.map { u ->
                    val gain = bonusMap[u.instanceId] ?: 0
                    if (gain > 0) {
                        RoundEngine.applyPluckyPoroEmpowerment(
                            u.copy(power = u.power + gain, health = u.health + gain, maxHealth = u.maxHealth + gain)
                        )
                    } else u
                },
                roundTempPowerBuffs = nextTempPow,
                roundTempHealthBuffs = nextTempHp
            )
            logs.add("Thuốc Nổ Khai Quật ban +1|+1 trong vòng này!")
        }

        var nextPriority = PriorityHolder.PLAYER
        var nextPhase = s.phase
        var nextLastCaster = s.lastStackCaster

        when (card.template.type) {
            CardType.UNIT, CardType.CHAMPION, CardType.LANDMARK -> {
                if (card.template.requiresAllySacrificeOnPlay) {
                    val sacrificeTarget = targetUnitId?.let { id ->
                        s.playerBoard.find { it.instanceId == id && it.template.type != CardType.LANDMARK }
                    } ?: s.playerBoard
                        .filter { it.template.type != CardType.LANDMARK }
                        .minByOrNull { it.power + it.health }
                    if (sacrificeTarget != null) {
                        s = CombatResolutionEngine.removeUnit(s, sacrificeTarget.instanceId, isEnemy = false, logs = logs, rng = activeRng)
                        logs.add("Hy sinh ${sacrificeTarget.template.name} để triệu hồi ${card.template.name}!")
                    }
                }
                val (summonedState, playedUnitId) = summonPlayerUnit(
                    s,
                    card,
                    logs,
                    targetUnitId = targetUnitId,
                    rng = activeRng,
                    playedCostOverride = cost
                )
                s = summonedState

                s = PowerResolver.onAfterUnitSummonedFromHand(s, card, playedUnitId, wasNightfall, logs)

                if (s.equippedRelics.any { it.id == "R0122" } && card.template.type != CardType.LANDMARK) {
                    val lastUnit = s.playerBoard.lastOrNull()
                    if (lastUnit != null && lastUnit.health >= 2) {
                        s = s.copy(playerBoard = s.playerBoard.map { u ->
                            if (u.instanceId == lastUnit.instanceId) {
                                u.copy(
                                    keywords = u.keywords + Keyword.OVERWHELM + Keyword.IMPACT,
                                    impactStacks = u.impactStacks + 1
                                )
                            } else u
                        })
                        s = CombatResolutionEngine.damageUnit(
                            s,
                            lastUnit.instanceId,
                            isEnemy = false,
                            damage = 1,
                            isSpell = false,
                            fromAllyEffect = true,
                            logs = logs,
                            rng = activeRng
                        )
                    }
                }
                if (card.template.isChampion) {
                    if (s.equippedRelics.any { it.refillSpellManaOnPlay }) {
                        s = s.copy(playerSpellMana = 3)
                        logs.add("Hồi đầy Năng Lượng Phép!")
                    }
                    if (s.equippedRelics.any { it.id == "R0126" } && card.template.cost >= 6) {
                        s = CombatResolutionEngine.dealDamageToEnemyNexus(s, 2, logs)
                        s.enemyBoard.toList().forEach { e ->
                            s = CombatResolutionEngine.damageUnit(s, e.instanceId, isEnemy = true, damage = 2, isSpell = false, logs = logs, rng = activeRng)
                        }
                        logs.add("Great Talons gây 2 sát thương lên toàn bộ địch!")
                    }
                    if (s.equippedRelics.any { it.id == "R0143" }) {
                        if (card.template.id == "card_anivia") {
                            s.enemyBoard.toList().forEach { e ->
                                s = CombatResolutionEngine.frostbiteUnit(s, e.instanceId, isEnemy = true, isSpell = false, fromAllyEffect = false, logs = logs)
                            }
                            logs.add("Frost Breath Đóng Băng TẤT CẢ kẻ địch!")
                        } else {
                            s.enemyBoard.maxByOrNull { it.effectivePower }?.let { strong ->
                                s = CombatResolutionEngine.frostbiteUnit(s, strong.instanceId, isEnemy = true, isSpell = false, fromAllyEffect = false, logs = logs)
                                logs.add("Frost Breath Đóng Băng ${strong.template.name}!")
                            }
                        }
                    }
                    if (s.equippedRelics.any { it.id == "R0090" }) {
                        val justSummonedId = s.playerBoard.lastOrNull { it.template.id == card.template.id }?.instanceId
                        s.enemyBoard.toList().forEach { e ->
                            s = CombatResolutionEngine.damageUnit(s, e.instanceId, isEnemy = true, damage = 3, isSpell = false, logs = logs, rng = activeRng)
                        }
                        s.playerBoard.toList().forEach { a ->
                            if (a.instanceId != justSummonedId) {
                                s = CombatResolutionEngine.damageUnit(s, a.instanceId, isEnemy = false, damage = 3, isSpell = false, fromAllyEffect = true, logs = logs, rng = activeRng)
                            }
                        }
                        logs.add("Wicked Harvest gây 3 sát thương lên mọi đơn vị khác!")
                    }
                    if (s.equippedRelics.any { it.id == "R0060" }) {
                        val justSummonedId = s.playerBoard.lastOrNull { it.template.id == card.template.id }?.instanceId
                        s.playerBoard.toList().forEach { a ->
                            if (a.instanceId != justSummonedId) {
                                s = CombatResolutionEngine.damageUnit(s, a.instanceId, isEnemy = false, damage = 3, isSpell = false, fromAllyEffect = true, logs = logs, rng = activeRng)
                            }
                        }
                    }
                    if (s.equippedRelics.any { it.id == "R0095" }) {
                        s = s.copy(enemyBoard = s.enemyBoard.map { e ->
                            e.copy(gloomStacks = e.gloomStacks + 1, power = maxOf(0, e.power - 1), health = e.health - 1, maxHealth = maxOf(1, e.maxHealth - 1))
                        }.filter { it.health > 0 })
                        logs.add("Utmost Despair yểm U Ám lên quân địch!")
                    }
                    if (s.equippedRelics.any { it.id == "R0038" }) {
                        val champOnBoard = s.playerBoard.lastOrNull { it.template.id == card.template.id }
                        if (champOnBoard != null && champOnBoard.strikePower > 0) {
                            s = CombatResolutionEngine.dealDamageToEnemyNexus(s, champOnBoard.strikePower, logs)
                            s = CombatResolutionEngine.onUnitStrike(s, champOnBoard.instanceId, isPlayerStriker = true, hitNexus = true, logs = logs)
                            logs.add("The Curator's Gatebreaker: ${champOnBoard.template.name} đánh Nhà Chính địch gây ${champOnBoard.strikePower} sát thương!")
                        }
                    }
                }
                if (card.template.effectType == CardEffectType.FROSTBITE_TARGET) {
                    val chosen = targetUnitId?.let { id -> s.enemyBoard.find { it.instanceId == id } }
                        ?: s.enemyBoard.maxByOrNull { it.effectivePower }
                    if (chosen != null) {
                        s = CombatResolutionEngine.frostbiteUnit(s, chosen.instanceId, isEnemy = true, isSpell = false, fromAllyEffect = false, logs = logs)
                    }
                }
                if (card.template.id == "card_brightsteel_protector" || card.template.id == "card_lux_brightsteel_protector") {
                    val isLuxVariant = card.template.id == "card_lux_brightsteel_protector"
                    val top = targetUnitId?.let { id ->
                        s.playerBoard.find { it.instanceId == id && (!isLuxVariant || it.instanceId != playedUnitId) }
                    } ?: s.playerBoard
                        .filter { !isLuxVariant || it.instanceId != playedUnitId }
                        .maxByOrNull { it.effectivePower }
                    top?.let { ally ->
                        s = triggerFatedOnTarget(s, ally.instanceId, sourceIsPlayer = true, logs = logs)
                        s = s.copy(playerBoard = s.playerBoard.map {
                            if (it.instanceId == ally.instanceId) it.copy(hasBarrier = true) else it
                        })
                        s = RoundEngine.refreshEvolveAndSeenKeywords(s, logs)
                    }
                }
                when (card.template.id) {
                    "card_crusty_codger" -> if (playedUnitId != null) {
                        logs.add("Bọ Cạp Quyền Anh (Xuất Trận): Tự gây 2 sát thương lên bản thân!")
                        s = CombatResolutionEngine.damageUnit(
                            s, playedUnitId, isEnemy = false, damage = 2,
                            isSpell = false, fromAllyEffect = true, logs = logs, rng = activeRng
                        )
                    }
                    "card_boxtopus" -> if (playedUnitId != null) {
                        logs.add("Bạch Tuộc Đấm Bốc (Xuất Trận): Tự gây 3 sát thương lên bản thân!")
                        s = CombatResolutionEngine.damageUnit(
                            s, playedUnitId, isEnemy = false, damage = 3,
                            isSpell = false, fromAllyEffect = true, logs = logs, rng = activeRng
                        )
                    }
                    "card_razorscale_hunter" -> {
                        val enemyTarget = targetUnitId?.let { id ->
                            s.enemyBoard.find { it.instanceId == id && it.template.type != CardType.LANDMARK }
                        } ?: s.enemyBoard.filter { it.template.type != CardType.LANDMARK }.maxByOrNull { it.effectivePower }
                        if (enemyTarget != null) {
                            s = s.copy(enemyBoard = s.enemyBoard.map { e ->
                                if (e.instanceId == enemyTarget.instanceId) e.copy(keywords = e.keywords + Keyword.AGITATED) else e
                            })
                            logs.add("Thợ Săn Vảy Sắt ban Kích Động cho ${enemyTarget.template.name}!")
                        }
                    }
                    "card_citrus_courier" -> if (s.playerPlunderActive) {
                        s.playerBoard.filter { it.template.type != CardType.LANDMARK }.map { it.instanceId }.forEach { allyId ->
                            s = healAllyUnit(s, allyId, 3, logs)
                        }
                        val beforeHp = s.playerNexusHp
                        val nextHp = minOf(s.playerMaxHp, beforeHp + 3)
                        s = s.copy(playerNexusHp = nextHp)
                        logs.add("Người Giao Cam (Cướp Bóc): Hồi 3 Máu cho đồng minh & Nhà Chính, sau đó Tập Hợp!")
                        s = RoundEngine.grantPlayerAttackToken(s, logs, card.template.name)
                    }
                }
                val (postPowerState, triggeredTimelineTransform) = PowerResolver.onPostUnitPlayPowerEffects(
                    state = s,
                    card = card,
                    playedUnitId = playedUnitId,
                    payWithHealth = payWithHealth,
                    logs = logs,
                    rng = activeRng
                )
                s = postPowerState

                val dragonBoonCount = card.attachedItems.sumOf { it.onPlayDragonBoons }
                if (dragonBoonCount > 0 && playedUnitId != null && s.playerBoard.any { it.instanceId == playedUnitId }) {
                    s = applyRandomDragonBoonsToUnit(s, playedUnitId, dragonBoonCount, logs, activeRng)
                }

                val dragonEggCount = card.attachedItems.count { it.onPlaySummonRandomDragon }
                if (dragonEggCount > 0) {
                    val dragonPool = CardCatalog.cards.values.filter {
                        it.type == CardType.UNIT && it.isDragon && it.cost <= card.template.cost
                    }
                    if (dragonPool.isNotEmpty()) {
                        repeat(dragonEggCount) {
                            if (s.playerBoard.size < 6) {
                                val chosenDragon = dragonPool.random(activeRng)
                                s = summonPlayerUnit(
                                    s,
                                    RoundEngine.createHandInstance(chosenDragon, isCreated = true),
                                    logs,
                                    rng = activeRng
                                ).first
                                logs.add("Trứng Rồng triệu hồi ${chosenDragon.name}!")
                            }
                        }
                    }
                }

                val reckonersCount = card.attachedItems.count { it.onPlayStrikeStrongestEnemyMutual }
                if (reckonersCount > 0 && playedUnitId != null) {
                    repeat(reckonersCount) {
                        val selfUnit = s.playerBoard.find { it.instanceId == playedUnitId && it.template.type != CardType.LANDMARK }
                        val strongestEnemy = s.enemyBoard
                            .filter { it.template.type != CardType.LANDMARK }
                            .maxWithOrNull(compareBy<UnitOnBoard> { it.effectivePower }.thenBy { it.health })
                        if (selfUnit != null && strongestEnemy != null) {
                            val selfDmg = selfUnit.strikePower
                            val enemyDmg = strongestEnemy.strikePower
                            s = CombatResolutionEngine.performNonCombatStrike(
                                state = s,
                                strikerId = selfUnit.instanceId,
                                strikerIsPlayer = true,
                                targetId = strongestEnemy.instanceId,
                                targetIsEnemy = true,
                                overrideDamage = selfDmg,
                                strikerSnapshot = selfUnit,
                                deferStrikeHook = true,
                                logs = logs,
                                rng = activeRng
                            )
                            s = CombatResolutionEngine.performNonCombatStrike(
                                state = s,
                                strikerId = strongestEnemy.instanceId,
                                strikerIsPlayer = false,
                                targetId = selfUnit.instanceId,
                                targetIsEnemy = false,
                                overrideDamage = enemyDmg,
                                strikerSnapshot = strongestEnemy,
                                deferStrikeHook = true,
                                logs = logs,
                                rng = activeRng
                            )
                            if (selfDmg > 0) {
                                s = CombatResolutionEngine.onUnitStrike(s, selfUnit.instanceId, isPlayerStriker = true, hitNexus = false, logs = logs)
                            }
                            if (enemyDmg > 0) {
                                s = CombatResolutionEngine.onUnitStrike(s, strongestEnemy.instanceId, isPlayerStriker = false, hitNexus = false, logs = logs)
                            }
                            logs.add("Dấu Ấn Kẻ Trừng Phạt: ${selfUnit.template.name} và ${strongestEnemy.template.name} tấn công lẫn nhau!")
                        }
                    }
                }

                val exactCopyCount = card.attachedItems.count { it.onPlayExactCopy }
                repeat(exactCopyCount) {
                    if (s.playerBoard.size < 6) {
                        s = summonPlayerUnit(
                            s,
                            card,
                            logs,
                            forceEphemeral = false,
                            rng = activeRng,
                            playedCostOverride = cost
                        ).first
                        logs.add("True Reflection triệu hồi 1 bản sao hoàn chỉnh của ${card.template.name}!")
                    }
                }

                val ephemeralCopyCount = card.attachedItems.count { it.onPlayEphemeralCopy }
                repeat(ephemeralCopyCount) {
                    if (s.playerBoard.size < 6) {
                        s = summonPlayerUnit(
                            s,
                            card,
                            logs,
                            forceEphemeral = true,
                            rng = activeRng,
                            playedCostOverride = cost
                        ).first
                        logs.add("Vật Tổ Bóng Đêm triệu hồi 1 bản sao Tạm Bợ của ${card.template.name}!")
                    }
                }

                if (playedUnitId != null &&
                    card.attachedItems.any { it.onPlayFreeAttack } &&
                    s.phase == CombatPhase.MAIN_ACTION_PHASE &&
                    s.playerBoard.any { it.instanceId == playedUnitId && it.canAttack }
                ) {
                    s = CombatResolutionEngine.startFreeAttack(
                        s,
                        listOf(playedUnitId),
                        playerIsAttacking = true,
                        logs = logs,
                        rng = activeRng
                    )
                    nextPhase = s.phase
                    nextPriority = s.priorityHolder
                } else {
                    nextPriority = if (triggeredTimelineTransform || card.attachedItems.any { it.playAtBurstSpeed }) {
                        PriorityHolder.PLAYER
                    } else {
                        PriorityHolder.ENEMY
                    }
                }
            }
            CardType.EQUIPMENT -> {
                val host = targetUnitId?.let { id -> s.playerBoard.find { it.instanceId == id } }
                    ?: s.playerBoard.maxByOrNull { it.effectivePower }
                if (host != null) {
                    val (_, previousGear) = detachEquipmentFromUnit(host)
                    if (previousGear != null) {
                        s = returnEquipmentToHand(s, previousGear, toPlayer = true, logs = logs)
                    }
                    s = triggerFatedOnTarget(s, host.instanceId, sourceIsPlayer = true, logs = logs)
                    val extraGearBuff = PowerResolver.computeEquipmentP0914Bonus(
                        state = s,
                        host = host,
                        hadPreviousGear = previousGear != null
                    )
                    s = s.copy(playerBoard = s.playerBoard.map { unit ->
                        if (unit.instanceId == host.instanceId) {
                            val (baseUnit, _) = detachEquipmentFromUnit(unit)
                            baseUnit.copy(
                                power = baseUnit.power + card.template.basePower + extraGearBuff,
                                health = baseUnit.health + card.template.baseHealth + extraGearBuff,
                                maxHealth = baseUnit.maxHealth + card.template.baseHealth + extraGearBuff,
                                keywords = baseUnit.keywords + card.template.keywords,
                                impactStacks = baseUnit.impactStacks + card.template.impactStacks,
                                hasBarrier = baseUnit.hasBarrier || card.template.keywords.contains(Keyword.BARRIER),
                                hasSpellShield = baseUnit.hasSpellShield || card.template.keywords.contains(Keyword.SPELLSHIELD),
                                hasDeathless = baseUnit.hasDeathless || card.template.keywords.contains(Keyword.DEATHLESS),
                                equippedGear = card.template,
                                equippedGearName = card.template.name,
                                equippedGearForgeBonus = 0,
                                isAttachBond = false
                            )
                        } else unit
                    })
                    s = RoundEngine.refreshEvolveAndSeenKeywords(s, logs)
                    logs.add("Trang bị ${card.template.name} cho ${host.template.name}!")
                    s = PowerResolver.onEquipmentPlayed(s, card, host.instanceId, logs)
                }
                nextPriority = PriorityHolder.ENEMY
            }
            CardType.SPELL, CardType.CURSE -> {
                if (card.template.effectType == CardEffectType.PURGE_SHACKLES_CURSE) {
                    val shackledTargetId = card.linkedShackledUnitId
                        ?: s.playerBoard.firstOrNull { it.isShackled }?.instanceId
                    if (shackledTargetId != null) {
                        s = s.copy(playerBoard = s.playerBoard.map {
                            if (it.instanceId == shackledTargetId) it.copy(isShackled = false, keywords = it.keywords - Keyword.SHACKLED) else it
                        })
                    }
                }
                val actualSpellManaPaid = if (card.template.type == CardType.SPELL && !payWithHealth) cost else 0
                s = s.copy(
                    playerSpellsManaSpent = s.playerSpellsManaSpent + cost,
                    playerSpellsPlayedThisRound = s.playerSpellsPlayedThisRound + 1
                )

                if (s.championId == "champ_lux" && card.template.type == CardType.SPELL) {
                    var refilledFirst = s.firstSpellRefilledThisRound
                    var totalManaSpent = s.totalSpellManaSpent
                    var counter2Star = s.spellCounter2Star
                    val createdAegises = mutableListOf<HandCardInstance>()

                    if (s.starLevel >= 3 && !refilledFirst && actualSpellManaPaid > 0) {
                        refilledFirst = true
                        val restoredMana = minOf(maxRegularMana, s.playerMana + actualSpellManaPaid)
                        val gained = restoredMana - s.playerMana
                        s = s.copy(playerMana = restoredMana)
                        logs.add("Ánh Sáng Dẫn Lối II (Lux 3★): Hồi lại $gained Năng Lượng thường!")
                    }
                    if (actualSpellManaPaid > 0) {
                        totalManaSpent += actualSpellManaPaid
                        if (s.starLevel >= 2) {
                            counter2Star += actualSpellManaPaid
                            while (counter2Star >= 6) {
                                counter2Star -= 6
                                createdAegises.add(RoundEngine.createZeroCostGoldenAegisHandCard())
                            }
                        }
                    }
                    s = s.copy(
                        firstSpellRefilledThisRound = refilledFirst,
                        totalSpellManaSpent = totalManaSpent,
                        spellCounter2Star = counter2Star
                    )
                    createdAegises.forEach { aegis ->
                        if (s.playerHand.size < 10) {
                            s = s.copy(playerHand = s.playerHand + aegis)
                            logs.add("Cố Gắng Hết Mình (Lux 2★): Tạo 1 lá ${aegis.template.name} (0 tiêu hao) lên tay!")
                        }
                    }
                    if (s.starLevel >= 4) {
                        s = CombatResolutionEngine.dealDamageToEnemyNexus(s, 1, logs)
                        logs.add("Hỏa Thuật (Lux 4★): Gây 1 sát thương trực tiếp lên Nhà Chính địch!")
                    }
                }

                s = PowerResolver.onSpellPlayed(s, card, cost, logs)

                if (card.template.keywords.contains(Keyword.ELEMENTAL)) {
                    s = ChampionLevelUpEngine.onPlayerSkillOrElementalPlayed(s, logs, card.template.name)
                }

                if (card.template.type == CardType.SPELL && cost > 0 &&
                    s.playerBoard.any { it.template.id == "card_lux" && !it.isSilenced }
                ) {
                    s = s.copy(playerBoard = s.playerBoard.map { u ->
                        if (u.template.id == "card_lux" && !u.isSilenced) {
                            u.copy(levelProgress = u.levelProgress + cost)
                        } else u
                    })
                }
                if (card.template.type == CardType.SPELL && (card.template.cost >= 6 || cost >= 6)) {
                    var buffedMageseeker = false
                    val updatedMageseekers = s.playerBoard.map { u ->
                        if (!u.isSilenced && !u.hasMageseekerBuffApplied) {
                            when (u.template.id) {
                                "card_mageseeker_persuader" -> {
                                    buffedMageseeker = true
                                    logs.add("Tầm Pháp Thuyết Giả nhận +1|+1 và Thách Đấu!")
                                    u.copy(
                                        power = u.power + 1,
                                        health = u.health + 1,
                                        maxHealth = u.maxHealth + 1,
                                        keywords = u.keywords + Keyword.CHALLENGER,
                                        hasMageseekerBuffApplied = true
                                    )
                                }
                                "card_mageseeker_investigator" -> {
                                    buffedMageseeker = true
                                    logs.add("Tầm Pháp Tưởng Khách nhận +2|+2!")
                                    u.copy(
                                        power = u.power + 2,
                                        health = u.health + 2,
                                        maxHealth = u.maxHealth + 2,
                                        hasMageseekerBuffApplied = true
                                    )
                                }
                                else -> u
                            }
                        } else u
                    }
                    s = s.copy(
                        playerCast6PlusCostSpell = true,
                        playerBoard = updatedMageseekers
                    )
                    if (buffedMageseeker) {
                        s = RoundEngine.refreshEvolveAndSeenKeywords(s, logs)
                    }
                }

                val shareTargetId = PowerResolver.resolveSingleTargetSpellShareId(s, card, targetUnitId)
                val spellCastCount = if (payWithHealth) 2 else 1

                if (resolvedSpeed == SpellSpeed.BURST || resolvedSpeed == SpellSpeed.FOCUS) {
                    repeat(spellCastCount) {
                        s = resolveSingleSpellEffect(
                            state = s,
                            card = card.template,
                            sourceIsPlayer = true,
                            bonusDmg = 0,
                            logs = logs,
                            targetUnitId = targetUnitId,
                            rng = activeRng
                        )
                        if (shareTargetId != null) {
                            s = resolveSingleSpellEffect(
                                state = s,
                                card = card.template,
                                sourceIsPlayer = true,
                                bonusDmg = 0,
                                logs = logs,
                                targetUnitId = shareTargetId,
                                rng = activeRng
                            )
                        }
                        s = applySpellResolutionItems(
                            state = s,
                            sourceIsPlayer = true,
                            attachedItems = card.attachedItems,
                            logs = logs,
                            rng = activeRng
                        )
                    }
                    if (s.phase == CombatPhase.COMBAT_DECLARE_BLOCK_PHASE && nextPhase != CombatPhase.COMBAT_DECLARE_BLOCK_PHASE) {
                        nextPhase = s.phase
                        nextPriority = s.priorityHolder
                    } else {
                        nextPriority = PriorityHolder.PLAYER
                    }
                } else {
                    val fatedTargetId = when (card.template.effectType) {
                        CardEffectType.SINGLE_COMBAT_STRIKE,
                        CardEffectType.BAYOU_BRUNCH_CAPTURE -> targetUnitId?.split("|")?.firstOrNull()
                        else -> targetUnitId
                    }
                    if (fatedTargetId != null) {
                        s = triggerFatedOnTarget(s, fatedTargetId, sourceIsPlayer = true, logs = logs)
                    }
                    val stackCard = if (resolvedSpeed != card.template.spellSpeed) {
                        card.template.copy(spellSpeed = resolvedSpeed)
                    } else {
                        card.template
                    }
                    val entries = mutableListOf<SpellStackEntry>()
                    repeat(spellCastCount) {
                        entries.add(
                            SpellStackEntry(
                                id = "st_${CombatEngine.generateId()}",
                                sourceIsPlayer = true,
                                card = stackCard,
                                targetUnitId = targetUnitId,
                                damageBonus = 0,
                                attachedItems = card.attachedItems
                            )
                        )
                        if (shareTargetId != null) {
                            entries.add(
                                SpellStackEntry(
                                    id = "st_${CombatEngine.generateId()}",
                                    sourceIsPlayer = true,
                                    card = stackCard,
                                    targetUnitId = shareTargetId,
                                    damageBonus = 0
                                )
                            )
                        }
                    }
                    s = s.copy(spellStack = s.spellStack + entries)
                    nextLastCaster = PriorityHolder.PLAYER
                    if (nextPhase == CombatPhase.MAIN_ACTION_PHASE) {
                        nextPhase = CombatPhase.SPELL_STACK_PHASE
                    }
                    nextPriority = PriorityHolder.ENEMY
                    logs.add("Đặt ${card.template.name} (${resolvedSpeed.displayName}) lên hàng chờ phép.")
                }
            }
        }

        val castDuringBlock = isSpellLike && s.phase == CombatPhase.COMBAT_DECLARE_BLOCK_PHASE
        s = ChampionLevelUpEngine.checkChampionLevelUps(s, logs)
        s = RoundEngine.syncChampionSpellsInHand(s)
        s = s.copy(
            phase = nextPhase,
            priorityHolder = nextPriority,
            consecutivePasses = 0,
            lastStackCaster = nextLastCaster,
            playerCastSpellInBlock = s.playerCastSpellInBlock || castDuringBlock,
            combatLog = logs.takeLast(16)
        )
        return CombatResolutionEngine.checkGameOver(CombatEngine.advanceRngStep(s, rng))
    }

    fun summonPlayerUnit(
        state: CombatState,
        card: HandCardInstance,
        logs: MutableList<String>,
        forceEphemeral: Boolean = false,
        targetUnitId: String? = null,
        suppressSkill: Boolean = false,
        rng: Random = Random.Default,
        playedCostOverride: Int? = null
    ): Pair<CombatState, String?> =
        com.example.engine.summonPlayerUnit(state, card, logs, forceEphemeral, targetUnitId, suppressSkill, rng, playedCostOverride)

    private fun applyRandomDragonBoonsToUnit(
        state: CombatState,
        unitId: String,
        count: Int,
        logs: MutableList<String>,
        rng: Random
    ): CombatState {
        var s = state
        val boonTypes = listOf("INFERNAL", "OCEAN", "MOUNTAIN", "CLOUD", "SHADOW", "HEXTECH")
        val pickedBoons = boonTypes.shuffled(rng).take(minOf(count, boonTypes.size))
        pickedBoons.forEach { boon ->
            val current = s.playerBoard.find { it.instanceId == unitId } ?: return s
            when (boon) {
                "INFERNAL" -> {
                    s = s.copy(playerBoard = s.playerBoard.map { u ->
                        if (u.instanceId == unitId) {
                            RoundEngine.applyPluckyPoroEmpowerment(
                                u.copy(
                                    power = u.power + 1,
                                    health = u.health + 1,
                                    maxHealth = u.maxHealth + 1,
                                    keywords = u.keywords + Keyword.IMPACT,
                                    impactStacks = u.impactStacks + 2
                                )
                            )
                        } else u
                    })
                    logs.add("Phúc Lành Lửa: ${current.template.name} nhận +1|+1 và Khí Lực 2!")
                }
                "OCEAN" -> {
                    val nextNexus = minOf(s.playerMaxHp, s.playerNexusHp + 2)
                    s = s.copy(
                        playerNexusHp = nextNexus,
                        playerBoard = s.playerBoard.map { u ->
                            if (u.instanceId == unitId) {
                                RoundEngine.applyPluckyPoroEmpowerment(
                                    u.copy(power = u.power + 1, health = u.health + 1, maxHealth = u.maxHealth + 1)
                                )
                            } else u
                        }
                    )
                    logs.add("Phúc Lành Biển: ${current.template.name} nhận +1|+1 và hồi 2 Máu Nhà Chính!")
                }
                "MOUNTAIN" -> {
                    s = s.copy(playerBoard = s.playerBoard.map { u ->
                        if (u.instanceId == unitId) {
                            RoundEngine.applyPluckyPoroEmpowerment(
                                u.copy(
                                    power = u.power + 1,
                                    health = u.health + 1,
                                    maxHealth = u.maxHealth + 1,
                                    keywords = u.keywords + Keyword.TOUGH
                                )
                            )
                        } else u
                    })
                    logs.add("Phúc Lành Núi: ${current.template.name} nhận +1|+1 và Kiên Cường!")
                }
                "CLOUD" -> {
                    s = s.copy(playerBoard = s.playerBoard.map { u ->
                        if (u.instanceId == unitId) {
                            RoundEngine.applyPluckyPoroEmpowerment(
                                u.copy(
                                    power = u.power + 1,
                                    health = u.health + 1,
                                    maxHealth = u.maxHealth + 1,
                                    keywords = u.keywords + Keyword.CHALLENGER
                                )
                            )
                        } else u
                    })
                    logs.add("Phúc Lành Mây: ${current.template.name} nhận +1|+1 và Thách Đấu!")
                }
                "SHADOW" -> {
                    s = s.copy(playerBoard = s.playerBoard.map { u ->
                        if (u.instanceId == unitId) {
                            RoundEngine.applyPluckyPoroEmpowerment(
                                u.copy(
                                    power = u.power + 1,
                                    health = u.health + 1,
                                    maxHealth = u.maxHealth + 1,
                                    keywords = u.keywords + Keyword.FEARSOME
                                )
                            )
                        } else u
                    })
                    logs.add("Phúc Lành Bóng Tối: ${current.template.name} nhận +1|+1 và Đáng Sợ!")
                }
                "HEXTECH" -> {
                    s = s.copy(playerBoard = s.playerBoard.map { u ->
                        if (u.instanceId == unitId) {
                            RoundEngine.applyPluckyPoroEmpowerment(
                                u.copy(
                                    power = u.power + 1,
                                    health = u.health + 1,
                                    maxHealth = u.maxHealth + 1,
                                    keywords = u.keywords + Keyword.DEATHLESS,
                                    hasDeathless = true
                                )
                            )
                        } else u
                    })
                    logs.add("Phúc Lành Hextech: ${current.template.name} nhận +1|+1 và Bất Tử!")
                }
            }
        }
        return RoundEngine.refreshEvolveAndSeenKeywords(s, logs)
    }

    fun summonEnemyUnitFromPool(
        state: CombatState,
        chosen: CardTemplate,
        spendMana: Int,
        logs: MutableList<String>,
        forceEphemeral: Boolean = false,
        sacrificeTargetId: String? = null,
        suppressSkill: Boolean = false,
        removeFromHand: Boolean = false,
        rng: Random = Random.Default
    ): CombatState =
        com.example.engine.summonEnemyUnitFromPool(state, chosen, spendMana, logs, forceEphemeral, sacrificeTargetId, suppressSkill, removeFromHand, rng)

    fun applyEncroachingMistSummonBuff(
        state: CombatState,
        forPlayer: Boolean,
        logs: MutableList<String>
    ): CombatState = com.example.engine.applyEncroachingMistSummonBuff(state, forPlayer, logs)

    fun removeFirstTemplate(hand: List<CardTemplate>, cardId: String): List<CardTemplate> =
        com.example.engine.removeFirstTemplate(hand, cardId)

    fun resolveSpellStack(state: CombatState, rng: Random = Random.Default): CombatState {
        if (state.spellStack.isEmpty()) return state
        var s = state
        val activeRng = CombatEngine.resolveRng(s, rng)
        val logs = s.combatLog.toMutableList()
        for (entry in state.spellStack.reversed()) {
            s = resolveSingleSpellEffect(
                state = s,
                card = entry.card,
                sourceIsPlayer = entry.sourceIsPlayer,
                bonusDmg = entry.damageBonus,
                logs = logs,
                targetUnitId = entry.targetUnitId,
                rng = activeRng
            )
            s = applySpellResolutionItems(
                state = s,
                sourceIsPlayer = entry.sourceIsPlayer,
                attachedItems = entry.attachedItems,
                logs = logs,
                rng = activeRng
            )
        }
        val returnPhase = if (s.phase == CombatPhase.SPELL_STACK_PHASE) {
            CombatPhase.MAIN_ACTION_PHASE
        } else {
            s.phase
        }
        val nextPriority = when (returnPhase) {
            CombatPhase.COMBAT_DECLARE_ATTACK_PHASE -> PriorityHolder.PLAYER
            CombatPhase.COMBAT_DECLARE_BLOCK_PHASE ->
                if (s.playerInitiatedCombat) PriorityHolder.ENEMY else PriorityHolder.PLAYER
            else -> s.lastStackCaster?.opponent() ?: s.priorityHolder
        }
        s = s.copy(
            spellStack = emptyList(),
            phase = returnPhase,
            priorityHolder = nextPriority,
            consecutivePasses = 0,
            lastStackCaster = null,
            combatLog = logs.takeLast(16)
        )
        s = ChampionLevelUpEngine.checkChampionLevelUps(s, logs)
        s = RoundEngine.syncChampionSpellsInHand(s)
        s = CombatResolutionEngine.checkGameOver(s)
        val resolved = if (s.phase == CombatPhase.COMBAT_DECLARE_BLOCK_PHASE && s.blockCommitted && s.playerWon == null) {
            if (s.playerInitiatedCombat) {
                CombatResolutionEngine.finishPlayerAttackCombat(s, activeRng)
            } else {
                CombatResolutionEngine.finishEnemyAttackCombat(s, activeRng)
            }
        } else {
            s
        }
        return CombatEngine.advanceRngStep(resolved, rng)
    }

    fun resolveSingleSpellEffect(
        state: CombatState,
        card: CardTemplate,
        sourceIsPlayer: Boolean,
        bonusDmg: Int = 0,
        logs: MutableList<String>,
        targetUnitId: String? = null,
        rng: Random = Random.Default
    ): CombatState =
        com.example.engine.resolveSingleSpellEffect(state, card, sourceIsPlayer, bonusDmg, logs, targetUnitId, rng)

    private fun applySpellResolutionItems(
        state: CombatState,
        sourceIsPlayer: Boolean,
        attachedItems: List<ItemTemplate>,
        logs: MutableList<String>,
        rng: Random
    ): CombatState {
        if (!sourceIsPlayer || attachedItems.isEmpty()) return state
        var s = state
        val hextechCount = attachedItems.count { it.onPlayGrantStrongestAllyRandomCommonItem }
        repeat(hextechCount) {
            s = grantRandomCommonItemToStrongestAlly(s, logs, rng)
        }
        return s
    }

    fun queueSkillToStack(
        state: CombatState,
        skillCard: CardTemplate,
        sourceIsPlayer: Boolean,
        targetUnitId: String? = null,
        bonusDmg: Int = 0,
        logs: MutableList<String> = mutableListOf()
    ): CombatState =
        com.example.engine.queueSkillToStack(state, skillCard, sourceIsPlayer, targetUnitId, bonusDmg, logs)

    fun completeCountdownLandmark(
        state: CombatState,
        landmark: UnitOnBoard,
        logs: MutableList<String>,
        rng: Random = Random.Default
    ): CombatState = com.example.engine.completeCountdownLandmark(state, landmark, logs, rng)

    fun detachEquipmentFromUnit(unit: UnitOnBoard): Pair<UnitOnBoard, CardTemplate?> =
        com.example.engine.detachEquipmentFromUnit(unit)

    fun returnEquipmentToHand(
        state: CombatState,
        gear: CardTemplate?,
        toPlayer: Boolean,
        logs: MutableList<String>
    ): CombatState = com.example.engine.returnEquipmentToHand(state, gear, toPlayer, logs)

    fun triggerFatedOnTarget(
        state: CombatState,
        targetUnitId: String,
        sourceIsPlayer: Boolean,
        logs: MutableList<String>
    ): CombatState = com.example.engine.triggerFatedOnTarget(state, targetUnitId, sourceIsPlayer, logs)

    fun resolveHandShuffleChoice(
        state: CombatState,
        chosenHandInstanceId: String,
        rng: Random = Random.Default
    ): CombatState = com.example.engine.resolveHandShuffleChoice(state, chosenHandInstanceId, rng)
}
