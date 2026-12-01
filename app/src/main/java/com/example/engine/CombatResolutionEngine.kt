package com.example.engine

import com.example.model.CardCatalog
import com.example.model.CardType
import com.example.model.Keyword
import com.example.model.UnitOnBoard
import kotlin.random.Random

internal object CombatResolutionEngine {

    fun getConstellationTargets(
        state: CombatState,
        polarity: CombatEngine.ConstellationEffectPolarity,
        restrictToIds: Set<String>? = null
    ): List<UnitOnBoard> {
        val pool = when (polarity) {
            CombatEngine.ConstellationEffectPolarity.DEBUFF -> state.enemyBoard
            CombatEngine.ConstellationEffectPolarity.BUFF -> state.playerBoard
        }
        return pool.filter { unit ->
            unit.template.type != CardType.LANDMARK &&
                (restrictToIds == null || restrictToIds.contains(unit.instanceId))
        }
    }

    fun applyEnemyAttackConstellationPowers(
        state: CombatState,
        enemyAttackerIds: List<String>,
        logs: MutableList<String>
    ): CombatState {
        var s = state

        // Anivia 6★: Khi kẻ địch tấn công, Đóng Băng kẻ địch mạnh nhất (chỉ tác động lên phe địch)
        if (s.championId == "champ_anivia" && s.starLevel >= 6) {
            val attackerSet = enemyAttackerIds.toSet()
            val attackingEnemies = getConstellationTargets(s, CombatEngine.ConstellationEffectPolarity.DEBUFF, attackerSet)
            val enemyCandidates = attackingEnemies.ifEmpty {
                getConstellationTargets(s, CombatEngine.ConstellationEffectPolarity.DEBUFF)
            }
            val strongestEnemy = enemyCandidates
                .filter { !it.isFrostbitten }
                .maxWithOrNull(compareBy<UnitOnBoard> { it.effectivePower }.thenBy { it.health })
                ?: enemyCandidates.maxWithOrNull(compareBy<UnitOnBoard> { it.effectivePower }.thenBy { it.health })

            if (strongestEnemy != null) {
                s = frostbiteUnit(
                    state = s,
                    unitId = strongestEnemy.instanceId,
                    isEnemy = true,
                    isSpell = false,
                    fromAllyEffect = false,
                    logs = logs
                )
                logs.add("Tường Băng (Anivia 6★): Đóng Băng kẻ địch mạnh nhất (${strongestEnemy.template.name})!")
            }
        }

        return s
    }

    // --- ATTACK & BLOCK DECLARATION ---

    fun enterAttackDeclaration(state: CombatState): CombatState {
        if (state.priorityHolder != PriorityHolder.PLAYER ||
            state.phase != CombatPhase.MAIN_ACTION_PHASE ||
            !state.playerHasAttackToken ||
            state.spellStack.isNotEmpty() ||
            state.attackingUnitIds.isNotEmpty() ||
            state.playerBoard.none { it.canAttack }
        ) return state
        return state.copy(
            phase = CombatPhase.COMBAT_DECLARE_ATTACK_PHASE,
            playerInitiatedCombat = true,
            blockCommitted = false,
            playerCastSpellInBlock = false,
            enemyCastBurstInBlock = false,
            playerFastSpellUsedInCombat = false,
            enemyFastSpellUsedInCombat = false,
            attackingUnitIds = emptyList(),
            blockPairings = emptyMap(),
            confirmedBlockedAttackerIds = emptySet(),
            challengedPairings = emptyMap(),
            lockedBlockAttackerIds = emptySet(),
            selectedAttackerForChallenger = null
        )
    }

    fun cancelAttackDeclaration(state: CombatState): CombatState {
        if (state.priorityHolder != PriorityHolder.PLAYER ||
            state.phase != CombatPhase.COMBAT_DECLARE_ATTACK_PHASE ||
            state.spellStack.isNotEmpty()
        ) return state
        return state.copy(
            phase = CombatPhase.MAIN_ACTION_PHASE,
            attackingUnitIds = emptyList(),
            blockPairings = emptyMap(),
            confirmedBlockedAttackerIds = emptySet(),
            challengedPairings = emptyMap(),
            lockedBlockAttackerIds = emptySet(),
            selectedAttackerForChallenger = null,
            playerFastSpellUsedInCombat = false,
            enemyFastSpellUsedInCombat = false
        )
    }

    fun toggleUnitAttack(state: CombatState, unitId: String): CombatState {
        if (state.priorityHolder != PriorityHolder.PLAYER ||
            state.phase != CombatPhase.COMBAT_DECLARE_ATTACK_PHASE ||
            !state.playerHasAttackToken ||
            !state.playerInitiatedCombat ||
            state.spellStack.isNotEmpty()
        ) return state
        val unit = state.playerBoard.find { it.instanceId == unitId } ?: return state
        if (!unit.canAttack) return state

        val current = state.attackingUnitIds.toMutableList()
        val updatedChallenges = state.challengedPairings.toMutableMap()
        var nextSelected = state.selectedAttackerForChallenger
        if (current.contains(unitId)) {
            current.remove(unitId)
            updatedChallenges.remove(unitId)
            if (nextSelected == unitId) nextSelected = null
        } else {
            current.add(unitId)
        }
        return state.copy(
            attackingUnitIds = current,
            challengedPairings = updatedChallenges,
            selectedAttackerForChallenger = nextSelected
        )
    }

    fun selectChallengerAttacker(state: CombatState, attackerId: String?): CombatState {
        if (state.priorityHolder != PriorityHolder.PLAYER ||
            state.phase != CombatPhase.COMBAT_DECLARE_ATTACK_PHASE ||
            !state.playerHasAttackToken ||
            !state.playerInitiatedCombat ||
            state.spellStack.isNotEmpty()
        ) return state
        if (attackerId == null) return state.copy(selectedAttackerForChallenger = null)
        val unit = state.playerBoard.find { it.instanceId == attackerId } ?: return state
        val hasVulnerableTarget = state.enemyBoard.any {
            (it.keywords.contains(Keyword.VULNERABLE) || it.keywords.contains(Keyword.AGITATED)) && it.canBeChallenged
        }
        if ((!unit.keywords.contains(Keyword.CHALLENGER) && !hasVulnerableTarget) ||
            !state.attackingUnitIds.contains(attackerId)
        ) return state
        val toggled = if (state.selectedAttackerForChallenger == attackerId) null else attackerId
        return state.copy(selectedAttackerForChallenger = toggled)
    }

    fun assignChallengerTarget(state: CombatState, attackerId: String, enemyId: String): CombatState {
        if (state.priorityHolder != PriorityHolder.PLAYER ||
            state.phase != CombatPhase.COMBAT_DECLARE_ATTACK_PHASE ||
            !state.playerHasAttackToken ||
            !state.playerInitiatedCombat ||
            state.spellStack.isNotEmpty()
        ) return state
        val atk = state.playerBoard.find { it.instanceId == attackerId } ?: return state
        val enemy = state.enemyBoard.find { it.instanceId == enemyId } ?: return state
        if (!state.attackingUnitIds.contains(attackerId)) return state
        if (!atk.keywords.contains(Keyword.CHALLENGER) &&
            !enemy.keywords.contains(Keyword.VULNERABLE) &&
            !enemy.keywords.contains(Keyword.AGITATED)
        ) return state
        if (!enemy.canBeChallenged) return state

        val updated = state.challengedPairings.toMutableMap()
        updated.entries.find { it.value == enemyId }?.let { updated.remove(it.key) }
        updated[attackerId] = enemyId
        return state.copy(
            challengedPairings = updated,
            selectedAttackerForChallenger = null
        )
    }

    fun clearChallengerTarget(state: CombatState, attackerId: String): CombatState {
        if (state.priorityHolder != PriorityHolder.PLAYER ||
            state.phase != CombatPhase.COMBAT_DECLARE_ATTACK_PHASE
        ) return state
        val updated = state.challengedPairings.toMutableMap()
        updated.remove(attackerId)
        return state.copy(challengedPairings = updated)
    }

    fun commitPlayerAttack(state: CombatState, rng: Random = Random.Default): CombatState {
        if (state.priorityHolder != PriorityHolder.PLAYER ||
            state.phase != CombatPhase.COMBAT_DECLARE_ATTACK_PHASE ||
            !state.playerHasAttackToken ||
            !state.playerInitiatedCombat ||
            state.attackingUnitIds.isEmpty()
        ) return state

        var s = state
        val activeRng = CombatEngine.resolveRng(s, rng)
        val logs = s.combatLog.toMutableList()
        val attackers = s.attackingUnitIds.mapNotNull { id -> s.playerBoard.find { it.instanceId == id } }

        // Check Scout Rally
        val allScout = attackers.all { it.keywords.contains(Keyword.SCOUT) }
        val scoutRally = allScout && !s.scoutUsedThisRound

        // Reveal Disguise on attacking units
        if (attackers.any { it.disguisedAs != null }) {
            val atkSet = s.attackingUnitIds.toSet()
            s = s.copy(playerBoard = s.playerBoard.map { u ->
                if (u.instanceId in atkSet && u.disguisedAs != null) u.copy(disguisedAs = null) else u
            })
        }

        // 1. Lurk: check top of deck when a Lurker attacks (once per round)
        s = triggerPlayerLurkIfEligible(s, attackers, logs)

        // 2. Hallowed: grant +X|+0 this round to the leftmost attacking ally
        s = applyHallowedAttackBuff(s, s.attackingUnitIds, playerIsAttacking = true, logs = logs)

        // 3. Support: each attacker with Support buffs the ally immediately to its right (left-to-right)
        s = applyAttackSupportBuffs(s, s.attackingUnitIds, playerIsAttacking = true, logs = logs)

        // Guinsoo's Rageblade, Whirling Blade, Twin Drakehounds, Shock & Awe & Ashe Attack triggers
        attackers.forEach { atk ->
            if (atk.template.isChampion && s.equippedRelics.any { it.attackGainPlusOnePlusOne }) {
                s = s.copy(playerBoard = s.playerBoard.map {
                    if (it.instanceId == atk.instanceId) it.copy(power = it.power + 1, health = it.health + 1, maxHealth = it.maxHealth + 1) else it
                })
            }
            if (atk.template.isChampion && s.equippedRelics.any { it.id == "R0160" }) {
                s = dealDamageToEnemyNexus(s, 1, logs)
                s.enemyBoard.toList().forEach { e ->
                    s = damageUnit(s, e.instanceId, isEnemy = true, damage = 1, isSpell = false, logs = logs, rng = activeRng)
                }
            }
            if (atk.template.isChampion && s.equippedRelics.any { it.id == "R0120" }) {
                s = dealDamageToEnemyNexus(s, 2, logs)
            }
            if (atk.template.cost <= 1 && s.equippedRelics.any { it.id == "R0100" }) {
                s = dealDamageToEnemyNexus(s, 1, logs)
            }
            if (atk.template.id == "card_ashe" && !atk.isSilenced) {
                val target = s.enemyBoard.filter { !it.isFrostbitten }.maxByOrNull { it.effectivePower }
                    ?: s.enemyBoard.maxByOrNull { it.effectivePower }
                if (target != null) {
                    s = frostbiteUnit(s, target.instanceId, isEnemy = true, isSpell = false, fromAllyEffect = false, logs = logs)
                }
            }
            if (atk.template.id == "card_yadulsk_snowdog" && !atk.isSilenced) {
                s = RoundEngine.grantStatsToDeckUnits(
                    state = s,
                    count = 2,
                    powerGain = 1,
                    healthGain = 1,
                    logs = logs,
                    sourceLabel = atk.template.name
                )
            }
            if (atk.template.id == "card_tahm_kench" && atk.isLeveledUp && !atk.isSilenced) {
                s = resolveTahmKenchObliterateAndRelease(s, atk.instanceId, releaseAllies = true, logs = logs)
            }
            if (!atk.isSilenced) {
                val attackPuffcaps = atk.attachedItems.sumOf { it.onAttackPlantPuffcaps }
                if (attackPuffcaps > 0) {
                    s = s.copy(enemyDeckTrapsCount = s.enemyDeckTrapsCount + attackPuffcaps)
                    logs.add("Chuyển Phát Đặc Biệt (${atk.template.name}): Gài $attackPuffcaps Nấm Độc vào bộ bài đối thủ!")
                }
            }
        }
        if (attackers.isNotEmpty() && s.championId == "champ_tryndamere" && s.starLevel >= 2) {
            val allyIndices = s.playerDrawPile.mapIndexedNotNull { idx, c ->
                if (c.template.type == CardType.UNIT || c.template.type == CardType.CHAMPION) idx else null
            }
            if (allyIndices.isNotEmpty()) {
                val chosenIdx = allyIndices.random(activeRng)
                val chosen = s.playerDrawPile[chosenIdx]
                val newPile = s.playerDrawPile.toMutableList().apply {
                    this[chosenIdx] = chosen.copy(bonusPower = chosen.bonusPower + 1, bonusHealth = chosen.bonusHealth + 1)
                }
                s = s.copy(playerDrawPile = newPile)
                logs.add("Say Máu (Tryndamere 2★): Ban +1|+1 cho ${chosen.template.name} trong bộ bài!")
            }
        }
        if (attackers.isNotEmpty() && s.championId == "champ_lux" && s.starLevel >= 6) {
            if (s.playerHand.size < 10) {
                s = s.copy(playerHand = s.playerHand + RoundEngine.createLuxFinalSparkHandCard(s))
                logs.add("Tinh Vân Vĩnh Hằng (Lux 6★): Tạo 1 lá Cầu Vồng Tối Thượng (0 tiêu hao) lên tay!")
            }
        }

        // Resolve any queued Fast spells before transitioning to defender's block phase
        if (s.spellStack.isNotEmpty()) {
            s = SpellResolver.resolveSpellStack(s, activeRng)
            if (s.playerWon != null) return CombatEngine.advanceRngStep(s, rng)
        }

        // Pipeline 3.1: Đẩy Kỹ năng Nguyên Tố của Anivia lên Skill Stack khi tấn công
        val attackSkills = mutableListOf<SpellStackEntry>()
        attackers.forEach { atk ->
            val liveAtk = s.playerBoard.find { it.instanceId == atk.instanceId }
            if (liveAtk != null && liveAtk.template.id == "card_anivia" && !liveAtk.isSilenced && !liveAtk.isStunned) {
                val baseStormDmg = if (liveAtk.isLeveledUp) 2 else 1
                val skillCard = CardCatalog.getCard("skill_glacial_storm").copy(effectValue = baseStormDmg)
                s = ChampionLevelUpEngine.onPlayerSkillOrElementalPlayed(s, logs, skillCard.name)
                attackSkills.add(
                    SpellStackEntry(
                        id = "st_${CombatEngine.generateId()}",
                        sourceIsPlayer = true,
                        card = skillCard,
                        targetUnitId = null,
                        damageBonus = 0
                    )
                )
                logs.add("Kỹ năng ${skillCard.name} của Anivia (Lv${if (liveAtk.isLeveledUp) 2 else 1}) vào hàng chờ!")
            }
        }

        // Azir / Cythria / Sand Soldier attack triggers
        var extraAttackerIds = emptyList<String>()
        if (s.playerBoard.any { it.template.id == "card_azir" && !it.isSilenced } && s.playerBoard.size < 6) {
            val (afterSoldierState, soldierId) = SpellResolver.summonPlayerUnit(
                s,
                RoundEngine.createHandInstance(CardCatalog.getCard("card_sand_soldier")),
                logs,
                rng = activeRng
            )
            s = afterSoldierState
            if (soldierId != null) {
                extraAttackerIds = extraAttackerIds + soldierId
            }
        }
        val sandSoldierAtkCount = attackers.count { it.template.id == "card_sand_soldier" && !it.isSilenced } + extraAttackerIds.size
        if (sandSoldierAtkCount > 0) {
            s = dealDamageToEnemyNexus(s, sandSoldierAtkCount, logs)
            logs.add("Lính Cát gây $sandSoldierAtkCount sát thương lên Nhà Chính địch!")
        }
        if (attackers.any { it.template.id == "card_cythria_the_bold" && !it.isSilenced }) {
            val cythriaId = attackers.first { it.template.id == "card_cythria_the_bold" }.instanceId
            val nextPow = s.roundTempPowerBuffs.toMutableMap()
            val nextHp = s.roundTempHealthBuffs.toMutableMap()
            val nextKws = s.roundTempKeywords.toMutableMap()
            s = s.copy(
                playerBoard = s.playerBoard.map { u ->
                    if (u.instanceId != cythriaId && u.template.type != CardType.LANDMARK) {
                        nextPow[u.instanceId] = (nextPow[u.instanceId] ?: 0) + 1
                        nextHp[u.instanceId] = (nextHp[u.instanceId] ?: 0) + 1
                        if (!u.keywords.contains(Keyword.FEARSOME)) {
                            nextKws[u.instanceId] = (nextKws[u.instanceId] ?: emptySet()) + Keyword.FEARSOME
                        }
                        u.copy(power = u.power + 1, health = u.health + 1, maxHealth = u.maxHealth + 1, keywords = u.keywords + Keyword.FEARSOME)
                    } else u
                },
                roundTempPowerBuffs = nextPow,
                roundTempHealthBuffs = nextHp,
                roundTempKeywords = nextKws
            )
            logs.add("Cithria Hùng Mạnh ban +1|+1 và Đáng Sợ cho đồng minh!")
        }

        if (s.playerDeadSharkChariots > 0 &&
            attackers.any { !it.isSilenced && it.keywords.contains(Keyword.EPHEMERAL) } &&
            s.playerBoard.size < 6
        ) {
            val reviveCount = minOf(s.playerDeadSharkChariots, 6 - s.playerBoard.size)
            val sharkTmpl = CardCatalog.getCard("card_shark_chariot")
            var revived = 0
            repeat(reviveCount) {
                val (afterShark, sharkId) = SpellResolver.summonPlayerUnit(
                    s,
                    RoundEngine.createHandInstance(sharkTmpl, isCreated = true),
                    logs,
                    rng = activeRng
                )
                s = afterShark
                if (sharkId != null) {
                    extraAttackerIds = extraAttackerIds + sharkId
                    revived++
                }
            }
            if (revived > 0) {
                s = s.copy(playerDeadSharkChariots = maxOf(0, s.playerDeadSharkChariots - revived))
                logs.add("Cá Mập Chiến Xa ($revived) hồi sinh từ nghĩa địa tham gia tấn công!")
            }
        }

        val survivingAttackerIds = (s.attackingUnitIds + extraAttackerIds).distinct().filter { id ->
            s.playerBoard.any { it.instanceId == id && !it.isStunned }
        }.take(6)
        val lockedBlocks = s.challengedPairings.filter { (atkId, enemyId) ->
            survivingAttackerIds.contains(atkId) &&
                s.enemyBoard.any { it.instanceId == enemyId && it.canBeChallenged }
        }

        logs.add("Tuyên bố tấn công với ${survivingAttackerIds.size} quân! Địch đang chọn quân chặn...")
        return CombatEngine.advanceRngStep(
            s.copy(
                playerHasAttackToken = false,
                scoutUsedThisRound = s.scoutUsedThisRound || allScout,
                pendingScoutRally = scoutRally,
                playerInitiatedCombat = true,
                blockCommitted = false,
                playerCastSpellInBlock = false,
                enemyCastBurstInBlock = false,
                phase = CombatPhase.COMBAT_DECLARE_BLOCK_PHASE,
                priorityHolder = PriorityHolder.ENEMY,
                consecutivePasses = 0,
                lastStackCaster = if (attackSkills.isNotEmpty()) PriorityHolder.PLAYER else s.lastStackCaster,
                spellStack = s.spellStack + attackSkills,
                attackingUnitIds = survivingAttackerIds,
                blockPairings = lockedBlocks,
                confirmedBlockedAttackerIds = emptySet(),
                challengedPairings = emptyMap(),
                lockedBlockAttackerIds = lockedBlocks.keys.toSet(),
                selectedAttackerForChallenger = null,
                selectedEnemyAttackerForBlock = null,
                combatLog = logs.takeLast(16)
            ),
            rng
        )
    }

    fun assignPlayerBlocker(state: CombatState, attackerId: String, blockerId: String): CombatState {
        if (state.phase != CombatPhase.COMBAT_DECLARE_BLOCK_PHASE ||
            state.priorityHolder != PriorityHolder.PLAYER ||
            state.playerInitiatedCombat ||
            state.blockCommitted ||
            state.lockedBlockAttackerIds.contains(attackerId)
        ) return state
        val attacker = state.enemyBoard.find { it.instanceId == attackerId } ?: return state
        val blocker = state.playerBoard.find { it.instanceId == blockerId } ?: return state
        if (!blocker.canBlockAttacker(attacker)) return state

        val updated = state.blockPairings.toMutableMap()
        val prevKey = updated.entries.find { it.value == blockerId }?.key
        if (prevKey != null) {
            if (state.lockedBlockAttackerIds.contains(prevKey)) return state
            updated.remove(prevKey)
        }
        updated[attackerId] = blockerId
        return state.copy(blockPairings = updated, selectedEnemyAttackerForBlock = null)
    }

    fun removePlayerBlocker(state: CombatState, attackerId: String): CombatState {
        if (state.phase != CombatPhase.COMBAT_DECLARE_BLOCK_PHASE ||
            state.priorityHolder != PriorityHolder.PLAYER ||
            state.playerInitiatedCombat ||
            state.blockCommitted ||
            state.lockedBlockAttackerIds.contains(attackerId)
        ) return state
        val updated = state.blockPairings.toMutableMap()
        updated.remove(attackerId)
        return state.copy(blockPairings = updated)
    }

    fun commitPlayerBlock(state: CombatState, rng: Random = Random.Default): CombatState {
        if (state.phase != CombatPhase.COMBAT_DECLARE_BLOCK_PHASE || state.priorityHolder != PriorityHolder.PLAYER) return state
        if (state.playerInitiatedCombat) {
            if (state.spellStack.isNotEmpty()) {
                return SpellResolver.resolveSpellStack(state, rng)
            }
            return finishPlayerAttackCombat(state, rng)
        }
        if (!state.blockCommitted && state.spellStack.isEmpty()) {
            val logs = state.combatLog.toMutableList()
            logs.add("Đã chốt đội hình chặn — Địch có thể phản hồi phép.")
            return state.copy(
                blockCommitted = true,
                confirmedBlockedAttackerIds = state.blockPairings.keys.toSet(),
                priorityHolder = PriorityHolder.ENEMY,
                consecutivePasses = 0,
                selectedEnemyAttackerForBlock = null,
                combatLog = logs.takeLast(16)
            )
        }
        return finishEnemyAttackCombat(state, rng)
    }

    fun finishPlayerAttackCombat(state: CombatState, rng: Random = Random.Default): CombatState {
        val activeRng = CombatEngine.resolveRng(state, rng)
        var s = state.copy(blockCommitted = false)
        if (s.spellStack.isNotEmpty()) {
            s = SpellResolver.resolveSpellStack(s, activeRng)
            if (s.playerWon != null) return CombatEngine.advanceRngStep(s, rng)
        }
        val logs = s.combatLog.toMutableList()
        s = resolveCombatResolution(s, playerIsAttacking = true, logs = logs, rng = activeRng)
        val scoutRally = s.pendingScoutRally
        val postCombatPriority = if (scoutRally) PriorityHolder.PLAYER else PriorityHolder.ENEMY
        if (scoutRally) {
            s = RoundEngine.grantPlayerAttackToken(s, logs, "Trinh Sát")
        }
        return checkGameOver(
            CombatEngine.advanceRngStep(
                s.copy(
                    pendingScoutRally = false,
                    isFreeAttack = false,
                    blockCommitted = false,
                    playerCastSpellInBlock = false,
                    enemyCastBurstInBlock = false,
                    playerFastSpellUsedInCombat = false,
                    enemyFastSpellUsedInCombat = false,
                    phase = if (s.playerWon != null) CombatPhase.GAME_OVER else CombatPhase.MAIN_ACTION_PHASE,
                    priorityHolder = postCombatPriority,
                    consecutivePasses = 0,
                    lastStackCaster = null,
                    attackingUnitIds = emptyList(),
                    blockPairings = emptyMap(),
                    confirmedBlockedAttackerIds = emptySet(),
                    challengedPairings = emptyMap(),
                    lockedBlockAttackerIds = emptySet(),
                    selectedAttackerForChallenger = null,
                    selectedEnemyAttackerForBlock = null,
                    combatLog = logs.takeLast(16)
                ),
                rng
            )
        )
    }

    fun finishEnemyAttackCombat(state: CombatState, rng: Random = Random.Default): CombatState {
        val activeRng = CombatEngine.resolveRng(state, rng)
        var s = state.copy(blockCommitted = false)
        if (s.spellStack.isNotEmpty()) {
            s = SpellResolver.resolveSpellStack(s, activeRng)
            if (s.playerWon != null) return CombatEngine.advanceRngStep(s, rng)
        }
        val logs = s.combatLog.toMutableList()
        s = resolveCombatResolution(s, playerIsAttacking = false, logs = logs, rng = activeRng)
        val nextEnemyToken = if (s.isFreeAttack) s.enemyHasAttackToken else false
        return checkGameOver(
            CombatEngine.advanceRngStep(
                s.copy(
                    enemyHasAttackToken = nextEnemyToken,
                    isFreeAttack = false,
                    blockCommitted = false,
                    playerCastSpellInBlock = false,
                    enemyCastBurstInBlock = false,
                    playerFastSpellUsedInCombat = false,
                    enemyFastSpellUsedInCombat = false,
                    phase = if (s.playerWon != null) CombatPhase.GAME_OVER else CombatPhase.MAIN_ACTION_PHASE,
                    priorityHolder = PriorityHolder.PLAYER,
                    consecutivePasses = 0,
                    lastStackCaster = null,
                    attackingUnitIds = emptyList(),
                    blockPairings = emptyMap(),
                    confirmedBlockedAttackerIds = emptySet(),
                    challengedPairings = emptyMap(),
                    lockedBlockAttackerIds = emptySet(),
                    selectedAttackerForChallenger = null,
                    selectedEnemyAttackerForBlock = null,
                    combatLog = logs.takeLast(16)
                ),
                rng
            )
        )
    }

    fun resolveCombatResolution(
        state: CombatState,
        playerIsAttacking: Boolean,
        logs: MutableList<String>,
        rng: Random = Random.Default
    ): CombatState {
        var s = state
        val activeRng = CombatEngine.resolveRng(s, rng)
        val attackers = s.attackingUnitIds.toList()

        // Compute strike power dynamically against current state so earlier left-to-right pair results take effect immediately
        fun strikePowerOf(currState: CombatState, unit: UnitOnBoard, isPlayersUnit: Boolean): Int {
            val aura = if (isPlayersUnit && !unit.isFrostbitten && !unit.keywords.contains(Keyword.FORMIDABLE) &&
                currState.championId == "champ_ashe" && currState.starLevel >= 2
            ) {
                currState.enemyBoard.count { it.isFrostbitten }
            } else 0
            return unit.strikePower + aura
        }

        fun applyOverwhelmOrStandardStrike(
            currState: CombatState,
            attacker: UnitOnBoard,
            defender: UnitOnBoard,
            strikeDmg: Int
        ): Pair<CombatState, Boolean> {
            var st = currState
            if (strikeDmg <= 0) return st to false

            val defHadBarrier = defender.hasBarrier
            val defHasTough = defender.keywords.contains(Keyword.TOUGH)
            val defHasAgitated = defender.keywords.contains(Keyword.AGITATED)
            val hasOverwhelm = attacker.keywords.contains(Keyword.OVERWHELM)

            var nexusOverflow = 0
            val damageAssignedToBlocker = if (hasOverwhelm) {
                // Barrier absorbs damage before Tough/Agitated apply
                val toughOffset = if (!defHadBarrier && defHasTough) 1 else 0
                val agitatedOffset = if (!defHadBarrier && defHasAgitated) 1 else 0
                val lethalNeeded = maxOf(1, defender.health + toughOffset - agitatedOffset)
                nexusOverflow = maxOf(0, strikeDmg - lethalNeeded)
                minOf(strikeDmg, lethalNeeded)
            } else {
                strikeDmg
            }

            val (afterHit, actualDealtToBlocker) = damageUnitWithResult(
                state = st,
                unitId = defender.instanceId,
                isEnemy = playerIsAttacking,
                damage = damageAssignedToBlocker,
                isSpell = false,
                fromAllyEffect = false,
                logs = logs,
                rng = activeRng
            )
            st = afterHit

            if (nexusOverflow > 0) {
                st = if (playerIsAttacking) {
                    dealDamageToEnemyNexus(st, nexusOverflow, logs)
                } else {
                    dealDamageToPlayerNexus(st, nexusOverflow, logs)
                }
            }

            val totalDealt = actualDealtToBlocker + nexusOverflow
            if (attacker.keywords.contains(Keyword.LIFESTEAL) && totalDealt > 0) {
                st = applyLifesteal(st, forPlayer = playerIsAttacking, dmg = totalDealt)
            }

            val defStillOnBoard = (if (playerIsAttacking) st.enemyBoard else st.playerBoard)
                .any { it.instanceId == defender.instanceId }
            if (!defStillOnBoard) {
                st = applyKillBonuses(st, attacker.instanceId, isPlayerKiller = playerIsAttacking, logs = logs)
            }

            if (attacker.impactStacks > 0) {
                st = if (playerIsAttacking) {
                    dealDamageToEnemyNexus(st, attacker.impactStacks, logs)
                } else {
                    dealDamageToPlayerNexus(st, attacker.impactStacks, logs)
                }
                logs.add("${attacker.template.name} Khí Lực gây ${attacker.impactStacks} sát thương Nhà Chính!")
            }

            return st to (nexusOverflow > 0)
        }

        for (atkId in attackers) {
            val atk = (if (playerIsAttacking) s.playerBoard else s.enemyBoard).find { it.instanceId == atkId } ?: continue
            if (atk.isStunned) continue
            val blkId = s.blockPairings[atkId]
            val blk = blkId?.let { id -> (if (playerIsAttacking) s.enemyBoard else s.playerBoard).find { it.instanceId == id } }
            val activeBlk = blk?.takeIf { !it.isStunned }
            val wasBlocked = s.confirmedBlockedAttackerIds.contains(atkId) || blkId != null

            val initialAtkDmg = strikePowerOf(s, atk, playerIsAttacking)
            var attackerStruck = false
            var blockerStruck = false

            if (!wasBlocked && activeBlk == null) {
                // Unblocked strike directly to Nexus
                if (initialAtkDmg > 0) {
                    attackerStruck = true
                    val strikes = if (atk.keywords.contains(Keyword.DOUBLE_ATTACK)) 2 else 1
                    var totalNexusDmg = 0
                    repeat(strikes) {
                        val liveAtk = (if (playerIsAttacking) s.playerBoard else s.enemyBoard).find { it.instanceId == atkId }
                            ?: return@repeat
                        val dmg = strikePowerOf(s, liveAtk, playerIsAttacking)
                        if (dmg > 0) {
                            totalNexusDmg += dmg
                            if (playerIsAttacking) {
                                s = dealDamageToEnemyNexus(s, dmg, logs)
                            } else {
                                s = dealDamageToPlayerNexus(s, dmg, logs)
                            }
                            if (liveAtk.keywords.contains(Keyword.LIFESTEAL)) {
                                s = applyLifesteal(s, forPlayer = playerIsAttacking, dmg = dmg)
                            }
                            if (liveAtk.impactStacks > 0) {
                                s = if (playerIsAttacking) {
                                    dealDamageToEnemyNexus(s, liveAtk.impactStacks, logs)
                                } else {
                                    dealDamageToPlayerNexus(s, liveAtk.impactStacks, logs)
                                }
                                logs.add("${liveAtk.template.name} Khí Lực gây ${liveAtk.impactStacks} sát thương Nhà Chính!")
                            }
                            s = onUnitStrike(s, atkId, isPlayerStriker = playerIsAttacking, hitNexus = true, logs = logs)
                        }
                    }
                    logs.add("${atk.template.name} đánh thẳng Nhà Chính gây $totalNexusDmg sát thương!")
                }
            } else if (activeBlk == null) {
                // Phantom / Ghost block: blocker died, recalled, obliterated, captured, or stunned after block confirmation
                if (atk.keywords.contains(Keyword.OVERWHELM)) {
                    if (initialAtkDmg > 0) {
                        attackerStruck = true
                        val strikes = if (atk.keywords.contains(Keyword.DOUBLE_ATTACK)) 2 else 1
                        var totalNexusDmg = 0
                        repeat(strikes) {
                            val liveAtk = (if (playerIsAttacking) s.playerBoard else s.enemyBoard).find { it.instanceId == atkId }
                                ?: return@repeat
                            val dmg = strikePowerOf(s, liveAtk, playerIsAttacking)
                            if (dmg > 0) {
                                totalNexusDmg += dmg
                                if (playerIsAttacking) {
                                    s = dealDamageToEnemyNexus(s, dmg, logs)
                                } else {
                                    s = dealDamageToPlayerNexus(s, dmg, logs)
                                }
                                if (liveAtk.keywords.contains(Keyword.LIFESTEAL)) {
                                    s = applyLifesteal(s, forPlayer = playerIsAttacking, dmg = dmg)
                                }
                                if (liveAtk.impactStacks > 0) {
                                    s = if (playerIsAttacking) {
                                        dealDamageToEnemyNexus(s, liveAtk.impactStacks, logs)
                                    } else {
                                        dealDamageToPlayerNexus(s, liveAtk.impactStacks, logs)
                                    }
                                    logs.add("${liveAtk.template.name} Khí Lực gây ${liveAtk.impactStacks} sát thương Nhà Chính!")
                                }
                                s = onUnitStrike(s, atkId, isPlayerStriker = playerIsAttacking, hitNexus = true, logs = logs)
                            }
                        }
                        logs.add("${atk.template.name} (Áp Đảo) xuyên thẳng Nhà Chính gây $totalNexusDmg sát thương!")
                    }
                } else {
                    logs.add("${atk.template.name} đã bị chặn trước đó nên không đánh Nhà Chính.")
                }
            } else {
                // Combat between Attacker and active Blocker
                val hasFirstStrike = atk.keywords.contains(Keyword.QUICK_ATTACK) || atk.keywords.contains(Keyword.DOUBLE_ATTACK)
                val strikesCount = if (atk.keywords.contains(Keyword.DOUBLE_ATTACK)) 2 else 1

                if (hasFirstStrike) {
                    if (initialAtkDmg > 0) {
                        attackerStruck = true
                        val (afterFirst, hitNexus1) = applyOverwhelmOrStandardStrike(s, atk, activeBlk, initialAtkDmg)
                        s = afterFirst
                        s = onUnitStrike(s, atk.instanceId, isPlayerStriker = playerIsAttacking, hitNexus = hitNexus1, logs = logs)
                    }

                    val survivingBlk = (if (playerIsAttacking) s.enemyBoard else s.playerBoard)
                        .find { it.instanceId == activeBlk.instanceId && !it.isStunned }
                    val survivingAtkAfter1 = (if (playerIsAttacking) s.playerBoard else s.enemyBoard)
                        .find { it.instanceId == atk.instanceId && !it.isStunned }

                    if (survivingBlk != null) {
                        // Capture blocker's simultaneous strike power BEFORE Strike 2 hits
                        val blkDmg = strikePowerOf(s, survivingBlk, !playerIsAttacking)
                        var strike2Executed = false
                        var hitNexus2 = false

                        if (strikesCount == 2 && survivingAtkAfter1 != null) {
                            val secondAtkDmg = strikePowerOf(s, survivingAtkAfter1, playerIsAttacking)
                            if (secondAtkDmg > 0) {
                                attackerStruck = true
                                strike2Executed = true
                                val (afterStrike2, h2) = applyOverwhelmOrStandardStrike(s, survivingAtkAfter1, survivingBlk, secondAtkDmg)
                                s = afterStrike2
                                hitNexus2 = h2
                            }
                        }

                        if (blkDmg > 0 && survivingAtkAfter1 != null) {
                            blockerStruck = true
                            val (afterBlkHit, actualBlkDealt) = damageUnitWithResult(
                                state = s,
                                unitId = survivingAtkAfter1.instanceId,
                                isEnemy = !playerIsAttacking,
                                damage = blkDmg,
                                isSpell = false,
                                fromAllyEffect = false,
                                logs = logs,
                                rng = activeRng
                            )
                            s = afterBlkHit
                            if (survivingBlk.keywords.contains(Keyword.LIFESTEAL) && actualBlkDealt > 0) {
                                s = applyLifesteal(s, forPlayer = !playerIsAttacking, dmg = actualBlkDealt)
                            }
                            val atkAfterReturn = (if (playerIsAttacking) s.playerBoard else s.enemyBoard)
                                .find { it.instanceId == survivingAtkAfter1.instanceId }
                            if (atkAfterReturn == null) {
                                s = applyKillBonuses(s, survivingBlk.instanceId, isPlayerKiller = !playerIsAttacking, logs = logs)
                            }
                        }

                        if (strike2Executed && survivingAtkAfter1 != null) {
                            s = onUnitStrike(s, survivingAtkAfter1.instanceId, isPlayerStriker = playerIsAttacking, hitNexus = hitNexus2, logs = logs)
                        }
                        if (blockerStruck) {
                            s = onUnitStrike(s, survivingBlk.instanceId, isPlayerStriker = !playerIsAttacking, hitNexus = false, logs = logs)
                        }
                    } else if (strikesCount == 2 && survivingAtkAfter1 != null) {
                        // Blocker died on Strike 1 -> Strike 2 only hits Nexus if Attacker has Overwhelm
                        val secondAtkDmg = strikePowerOf(s, survivingAtkAfter1, playerIsAttacking)
                        if (secondAtkDmg > 0 && survivingAtkAfter1.keywords.contains(Keyword.OVERWHELM)) {
                            if (playerIsAttacking) {
                                s = dealDamageToEnemyNexus(s, secondAtkDmg, logs)
                            } else {
                                s = dealDamageToPlayerNexus(s, secondAtkDmg, logs)
                            }
                            if (survivingAtkAfter1.keywords.contains(Keyword.LIFESTEAL)) {
                                s = applyLifesteal(s, forPlayer = playerIsAttacking, dmg = secondAtkDmg)
                            }
                            if (survivingAtkAfter1.impactStacks > 0) {
                                s = if (playerIsAttacking) {
                                    dealDamageToEnemyNexus(s, survivingAtkAfter1.impactStacks, logs)
                                } else {
                                    dealDamageToPlayerNexus(s, survivingAtkAfter1.impactStacks, logs)
                                }
                            }
                            s = onUnitStrike(s, survivingAtkAfter1.instanceId, isPlayerStriker = playerIsAttacking, hitNexus = true, logs = logs)
                        }
                    }
                } else {
                    // Simultaneous normal combat: snapshot both strike powers first
                    val atkDmg = initialAtkDmg
                    val blkDmg = strikePowerOf(s, activeBlk, !playerIsAttacking)
                    var atkHitNexus = false

                    if (atkDmg > 0) {
                        attackerStruck = true
                        val (afterAtk, h) = applyOverwhelmOrStandardStrike(s, atk, activeBlk, atkDmg)
                        s = afterAtk
                        atkHitNexus = h
                    }
                    if (blkDmg > 0) {
                        blockerStruck = true
                        val (afterBlkHit, actualBlkDealt) = damageUnitWithResult(
                            state = s,
                            unitId = atk.instanceId,
                            isEnemy = !playerIsAttacking,
                            damage = blkDmg,
                            isSpell = false,
                            fromAllyEffect = false,
                            logs = logs,
                            rng = activeRng
                        )
                        s = afterBlkHit
                        if (activeBlk.keywords.contains(Keyword.LIFESTEAL) && actualBlkDealt > 0) {
                            s = applyLifesteal(s, forPlayer = !playerIsAttacking, dmg = actualBlkDealt)
                        }
                        val atkSurvived = (if (playerIsAttacking) s.playerBoard else s.enemyBoard)
                            .find { it.instanceId == atk.instanceId }
                        if (atkSurvived == null) {
                            s = applyKillBonuses(s, activeBlk.instanceId, isPlayerKiller = !playerIsAttacking, logs = logs)
                        }
                    }
                    if (attackerStruck) {
                        s = onUnitStrike(s, atk.instanceId, isPlayerStriker = playerIsAttacking, hitNexus = atkHitNexus, logs = logs)
                    }
                    if (blockerStruck) {
                        s = onUnitStrike(s, activeBlk.instanceId, isPlayerStriker = !playerIsAttacking, hitNexus = false, logs = logs)
                    }
                }
            }

            // Sức Mạnh Địch: Phân Thân Bóng Tối (Zed Trùm Phụ)
            if (!playerIsAttacking && RoundEngine.canonicalEnemyPowerKey(s.encounterNode.enemyPowerTitle) == "LIVING_SHADOW") {
                val survivingAtk = s.enemyBoard.find { it.instanceId == atkId }
                if (survivingAtk != null && !survivingAtk.keywords.contains(Keyword.EPHEMERAL)) {
                    s = s.copy(enemyBoard = s.enemyBoard.map { u ->
                        if (u.instanceId == atkId) {
                            u.copy(power = u.power + 1, health = u.health + 1, maxHealth = u.maxHealth + 1)
                        } else u
                    })
                    logs.add("Phân Thân Bóng Tối cường hóa ${survivingAtk.template.name} (+1|+1)!")
                }
            }

            // Ephemeral attacker or blocker dies ONLY after actually striking
            val postAtkBoard = if (playerIsAttacking) s.playerBoard else s.enemyBoard
            val postAtk = postAtkBoard.find { it.instanceId == atkId }
            if (attackerStruck && postAtk != null && !postAtk.isStunned && postAtk.keywords.contains(Keyword.EPHEMERAL)) {
                s = removeUnit(s, postAtk.instanceId, isEnemy = !playerIsAttacking, logs = logs, rng = activeRng, countsAsSlay = false)
            }
            if (activeBlk != null) {
                val postBlkBoard = if (playerIsAttacking) s.enemyBoard else s.playerBoard
                val postBlk = postBlkBoard.find { it.instanceId == activeBlk.instanceId }
                if (blockerStruck && postBlk != null && !postBlk.isStunned && postBlk.keywords.contains(Keyword.EPHEMERAL)) {
                    s = removeUnit(s, postBlk.instanceId, isEnemy = playerIsAttacking, logs = logs, rng = activeRng, countsAsSlay = false)
                }
            }
            if (s.phase == CombatPhase.GAME_OVER) break
        }

        // Garen 1★/3★ strike scaling
        if (s.championId == "champ_garen" && s.starLevel >= 1 && playerIsAttacking) {
            val bonus = if (s.starLevel >= 3) 2 else 1
            s = s.copy(playerBoard = s.playerBoard.map { u ->
                if (attackers.contains(u.instanceId)) {
                    u.copy(power = u.power + bonus, health = u.health + bonus, maxHealth = u.maxHealth + bonus)
                } else u
            })
            if (s.starLevel >= 3 && attackers.isNotEmpty() && s.playerHand.size < 10) {
                s = s.copy(playerHand = s.playerHand + RoundEngine.createHandInstance(CardCatalog.getCard("card_single_combat"), isFleeting = true))
                logs.add("Garen 3★ tạo Đấu Tay Đôi Chóng Tàn!")
            }
        }

        return checkGameOver(s)
    }

    fun performNonCombatStrike(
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
    ): CombatState = com.example.engine.performNonCombatStrike(
        state, strikerId, strikerIsPlayer, targetId, targetIsEnemy,
        overrideDamage, strikerSnapshot, deferStrikeHook, logs, rng
    )

    fun applyLifesteal(state: CombatState, forPlayer: Boolean, dmg: Int): CombatState =
        com.example.engine.applyLifesteal(state, forPlayer, dmg)

    fun damageUnit(
        state: CombatState,
        unitId: String,
        isEnemy: Boolean,
        damage: Int,
        isSpell: Boolean = false,
        fromAllyEffect: Boolean = false,
        logs: MutableList<String>,
        rng: Random = Random.Default
    ): CombatState = com.example.engine.damageUnit(state, unitId, isEnemy, damage, isSpell, fromAllyEffect, logs, rng)

    fun damageUnitWithResult(
        state: CombatState,
        unitId: String,
        isEnemy: Boolean,
        damage: Int,
        isSpell: Boolean = false,
        fromAllyEffect: Boolean = false,
        logs: MutableList<String>,
        rng: Random = Random.Default
    ): Pair<CombatState, Int> =
        com.example.engine.damageUnitWithResult(state, unitId, isEnemy, damage, isSpell, fromAllyEffect, logs, rng)

    fun cleanCombatUnitReferences(
        state: CombatState,
        unitId: String,
        removeFromBlocksEvenIfCommitted: Boolean = false
    ): CombatState = com.example.engine.cleanCombatUnitReferences(state, unitId, removeFromBlocksEvenIfCommitted)

    fun releaseCapturedUnits(
        state: CombatState,
        captor: UnitOnBoard,
        logs: MutableList<String>
    ): CombatState = com.example.engine.releaseCapturedUnits(state, captor, logs)

    fun removeUnit(
        state: CombatState,
        unitId: String,
        isEnemy: Boolean,
        logs: MutableList<String>,
        rng: Random = Random.Default,
        countsAsSlay: Boolean = true
    ): CombatState = com.example.engine.removeUnit(state, unitId, isEnemy, logs, rng, countsAsSlay)

    fun recallUnit(
        state: CombatState,
        unitId: String,
        isEnemy: Boolean,
        isSpell: Boolean = true,
        fromAllyEffect: Boolean = false,
        logs: MutableList<String> = mutableListOf()
    ): CombatState = com.example.engine.recallUnit(state, unitId, isEnemy, isSpell, fromAllyEffect, logs)

    fun obliterateUnit(
        state: CombatState,
        unitId: String,
        isEnemy: Boolean,
        isSpell: Boolean = true,
        fromAllyEffect: Boolean = false,
        logs: MutableList<String> = mutableListOf()
    ): CombatState = com.example.engine.obliterateUnit(state, unitId, isEnemy, isSpell, fromAllyEffect, logs)

    fun captureUnit(
        state: CombatState,
        captorId: String,
        captorIsPlayer: Boolean,
        targetId: String,
        targetIsEnemy: Boolean,
        isSpell: Boolean = true,
        fromAllyEffect: Boolean = false,
        logs: MutableList<String> = mutableListOf()
    ): CombatState = com.example.engine.captureUnit(
        state, captorId, captorIsPlayer, targetId, targetIsEnemy, isSpell, fromAllyEffect, logs
    )

    fun silenceUnit(
        state: CombatState,
        unitId: String,
        isEnemy: Boolean,
        isSpell: Boolean = true,
        fromAllyEffect: Boolean = false,
        logs: MutableList<String> = mutableListOf()
    ): CombatState = com.example.engine.silenceUnit(state, unitId, isEnemy, isSpell, fromAllyEffect, logs)

    fun applySpirit(
        state: CombatState,
        unitId: String,
        isEnemy: Boolean,
        stacks: Int = 1,
        logs: MutableList<String> = mutableListOf()
    ): CombatState = com.example.engine.applySpirit(state, unitId, isEnemy, stacks, logs)

    fun applyGloom(
        state: CombatState,
        unitId: String,
        isEnemy: Boolean,
        stacks: Int = 1,
        isSpell: Boolean = false,
        fromAllyEffect: Boolean = false,
        logs: MutableList<String> = mutableListOf()
    ): CombatState = com.example.engine.applyGloom(state, unitId, isEnemy, stacks, isSpell, fromAllyEffect, logs)

    fun frostbiteUnit(
        state: CombatState,
        unitId: String,
        isEnemy: Boolean,
        isSpell: Boolean = true,
        fromAllyEffect: Boolean = false,
        logs: MutableList<String> = mutableListOf()
    ): CombatState = com.example.engine.frostbiteUnit(state, unitId, isEnemy, isSpell, fromAllyEffect, logs)

    fun stunUnit(
        state: CombatState,
        unitId: String,
        isEnemy: Boolean,
        isSpell: Boolean = false,
        fromAllyEffect: Boolean = false,
        logs: MutableList<String> = mutableListOf()
    ): CombatState = com.example.engine.stunUnit(state, unitId, isEnemy, isSpell, fromAllyEffect, logs)

    fun stunEnemyUnit(state: CombatState, unitId: String, logs: MutableList<String>): CombatState =
        com.example.engine.stunEnemyUnit(state, unitId, logs)

    fun dealDamageToEnemyNexus(state: CombatState, dmg: Int, logs: MutableList<String>): CombatState =
        com.example.engine.dealDamageToEnemyNexus(state, dmg, logs)

    fun dealDamageToPlayerNexus(state: CombatState, dmg: Int, logs: MutableList<String>): CombatState =
        com.example.engine.dealDamageToPlayerNexus(state, dmg, logs)

    fun recordUnitDeathSideEffects(
        state: CombatState,
        deadUnit: UnitOnBoard,
        isEnemy: Boolean,
        logs: MutableList<String>,
        excludedViegoIds: Set<String> = emptySet(),
        rng: Random = Random.Default
    ): CombatState = com.example.engine.recordUnitDeathSideEffects(state, deadUnit, isEnemy, logs, excludedViegoIds, rng)

    fun grantEnemyChallengerShowdownBuff(
        state: CombatState,
        attackerId: String,
        logs: MutableList<String>
    ): CombatState {
        if (RoundEngine.canonicalEnemyPowerKey(state.encounterNode.enemyPowerTitle) != "FIORA_SHOWDOWN") return state
        val atk = state.enemyBoard.find { it.instanceId == attackerId } ?: return state
        val addedTough = if (atk.keywords.contains(Keyword.TOUGH)) emptySet() else setOf(Keyword.TOUGH)
        val newTempPow = state.roundTempPowerBuffs + (attackerId to ((state.roundTempPowerBuffs[attackerId] ?: 0) + 2))
        val newTempHp = state.roundTempHealthBuffs + (attackerId to ((state.roundTempHealthBuffs[attackerId] ?: 0) + 2))
        val existingTempKw = state.roundTempKeywords[attackerId] ?: emptySet()
        val newTempKw = state.roundTempKeywords + (attackerId to (existingTempKw + addedTough))
        logs.add("Thời Khắc Đối Đầu: ${atk.template.name} nhận +2|+2 và Kiên Cường trong vòng này!")
        return state.copy(
            enemyBoard = state.enemyBoard.map { u ->
                if (u.instanceId == attackerId) {
                    u.copy(
                        power = u.power + 2,
                        health = u.health + 2,
                        maxHealth = u.maxHealth + 2,
                        keywords = u.keywords + Keyword.TOUGH
                    )
                } else u
            },
            roundTempPowerBuffs = newTempPow,
            roundTempHealthBuffs = newTempHp,
            roundTempKeywords = newTempKw
        )
    }

    private fun triggerPlayerLurkIfEligible(
        state: CombatState,
        attackers: List<UnitOnBoard>,
        logs: MutableList<String>
    ): CombatState {
        if (state.playerLurkTriggeredThisRound) return state
        if (attackers.none { !it.isSilenced && it.keywords.contains(Keyword.LURK) }) return state
        val topCard = state.playerDrawPile.firstOrNull() ?: return state
        val topIsLurker = topCard.template.keywords.contains(Keyword.LURK) || topCard.extraKeywords.contains(Keyword.LURK)
        if (!topIsLurker) return state

        logs.add("Ẩn Nấp kích hoạt! Toàn bộ quân Ẩn Nấp nhận +1|+0.")
        return state.copy(
            playerLurkTriggeredThisRound = true,
            playerLurkBonus = state.playerLurkBonus + 1,
            playerBoard = state.playerBoard.map { u ->
                if (!u.isSilenced && u.keywords.contains(Keyword.LURK)) u.copy(power = u.power + 1) else u
            },
            playerHand = state.playerHand.map { hc ->
                if (hc.template.keywords.contains(Keyword.LURK) || hc.extraKeywords.contains(Keyword.LURK)) {
                    hc.copy(bonusPower = hc.bonusPower + 1)
                } else hc
            },
            playerDrawPile = state.playerDrawPile.map { hc ->
                if (hc.template.keywords.contains(Keyword.LURK) || hc.extraKeywords.contains(Keyword.LURK)) {
                    hc.copy(bonusPower = hc.bonusPower + 1)
                } else hc
            }
        )
    }

    internal fun applyHallowedAttackBuff(
        state: CombatState,
        orderedAttackerIds: List<String>,
        playerIsAttacking: Boolean,
        logs: MutableList<String>
    ): CombatState {
        val hallowedCount = if (playerIsAttacking) state.playerHallowedDeadCount else state.enemyHallowedDeadCount
        if (hallowedCount <= 0 || orderedAttackerIds.isEmpty()) return state
        val board = if (playerIsAttacking) state.playerBoard else state.enemyBoard
        val firstAttacker = orderedAttackerIds.firstNotNullOfOrNull { id ->
            board.find { it.instanceId == id && it.template.type != CardType.LANDMARK }
        } ?: return state
        val nextTempPow = state.roundTempPowerBuffs +
            (firstAttacker.instanceId to ((state.roundTempPowerBuffs[firstAttacker.instanceId] ?: 0) + hallowedCount))
        val updatedBoard = board.map { u ->
            if (u.instanceId == firstAttacker.instanceId) {
                val buffed = u.copy(power = u.power + hallowedCount)
                if (playerIsAttacking) RoundEngine.applyPluckyPoroEmpowerment(buffed) else buffed
            } else u
        }
        logs.add("Ước Nguyện: ${firstAttacker.template.name} nhận +$hallowedCount|+0 trong vòng này!")
        return if (playerIsAttacking) {
            state.copy(playerBoard = updatedBoard, roundTempPowerBuffs = nextTempPow)
        } else {
            state.copy(enemyBoard = updatedBoard, roundTempPowerBuffs = nextTempPow)
        }
    }

    fun applyAttackSupportBuffs(
        state: CombatState,
        orderedAttackerIds: List<String>,
        playerIsAttacking: Boolean,
        logs: MutableList<String>
    ): CombatState {
        if (orderedAttackerIds.size < 2) return state
        var s = state
        val roundPow = s.roundSupportPowerBuffs.toMutableMap()
        val roundHp = s.roundSupportHealthBuffs.toMutableMap()
        val roundKw = s.roundSupportKeywords.toMutableMap()

        for (i in 0 until orderedAttackerIds.size - 1) {
            val board = if (playerIsAttacking) s.playerBoard else s.enemyBoard
            val supporter = board.find { it.instanceId == orderedAttackerIds[i] } ?: continue
            if (supporter.isSilenced || !supporter.keywords.contains(Keyword.SUPPORT)) continue
            val rightId = orderedAttackerIds[i + 1]
            val supported = board.find { it.instanceId == rightId } ?: continue

            val hasShadeleaf = playerIsAttacking && supporter.template.isChampion && s.equippedRelics.any { it.id == "R0041" }
            val hasCorruptedStar = playerIsAttacking && supporter.template.isChampion && s.equippedRelics.any { it.id == "R0045" }

            val grantPow = supporter.supportPowerBonus
            val grantHp = supporter.supportHealthBonus
            val grantKw = supporter.supportKeyword ?: if (hasShadeleaf) Keyword.ELUSIVE else null
            if (grantPow != 0 || grantHp != 0 || grantKw != null) {
                val updatedBoard = board.map { u ->
                    if (u.instanceId == rightId) {
                        val hadKwAlready = grantKw != null && u.keywords.contains(grantKw)
                        if (grantKw != null && !hadKwAlready) {
                            roundKw[rightId] = (roundKw[rightId] ?: emptySet()) + grantKw
                        }
                        if (grantPow != 0) roundPow[rightId] = (roundPow[rightId] ?: 0) + grantPow
                        if (grantHp != 0) roundHp[rightId] = (roundHp[rightId] ?: 0) + grantHp
                        u.copy(
                            power = u.power + grantPow,
                            health = u.health + grantHp,
                            maxHealth = u.maxHealth + grantHp,
                            keywords = if (grantKw != null) u.keywords + grantKw else u.keywords,
                            hasBarrier = u.hasBarrier || grantKw == Keyword.BARRIER,
                            hasSpellShield = u.hasSpellShield || grantKw == Keyword.SPELLSHIELD,
                            hasDeathless = u.hasDeathless || grantKw == Keyword.DEATHLESS
                        )
                    } else u
                }
                s = if (playerIsAttacking) s.copy(playerBoard = updatedBoard) else s.copy(enemyBoard = updatedBoard)
                logs.add("${supporter.template.name} Hỗ Trợ ${supported.template.name} (+$grantPow|+$grantHp${grantKw?.let { ", ${it.displayName}" } ?: ""})!")
                if (!playerIsAttacking && (grantPow > 0 || grantHp > 0)) {
                    s = grantEnemyRoyalStrengthIfEligible(s, rightId, logs)
                }
            }

            if (hasCorruptedStar) {
                val liveSup = s.playerBoard.find { it.instanceId == supporter.instanceId }
                val liveTarget = s.playerBoard.find { it.instanceId == rightId }
                if (liveSup != null && liveTarget != null) {
                    val absorbedKws = liveTarget.keywords.filter { it.isSharablePositive }.toSet()
                    s = s.copy(playerBoard = s.playerBoard.map { u ->
                        if (u.instanceId == liveSup.instanceId) {
                            u.copy(
                                power = u.power + liveTarget.effectivePower,
                                health = u.health + liveTarget.health,
                                maxHealth = u.maxHealth + liveTarget.maxHealth,
                                keywords = u.keywords + absorbedKws
                            )
                        } else u
                    })
                    s = removeUnit(s, liveTarget.instanceId, isEnemy = false, logs = logs)
                    logs.add("Corrupted Star Fragment hấp thụ ${liveTarget.template.name}!")
                }
            }
        }
        s = s.copy(
            roundSupportPowerBuffs = roundPow,
            roundSupportHealthBuffs = roundHp,
            roundSupportKeywords = roundKw
        )
        if (playerIsAttacking) {
            s = RoundEngine.refreshEvolveAndSeenKeywords(s, logs)
        }
        return RoundEngine.refreshPluckyPoroEmpowerment(s)
    }

    fun onUnitStrike(
        state: CombatState,
        strikerId: String,
        isPlayerStriker: Boolean,
        hitNexus: Boolean,
        logs: MutableList<String>
    ): CombatState {
        var s = state
        val board = if (isPlayerStriker) s.playerBoard else s.enemyBoard
        val striker = board.find { it.instanceId == strikerId }
        val updatedBoard = board.map { u ->
            if (u.instanceId == strikerId) {
                val shouldProgress = u.template.id != "card_lux" &&
                    u.template.id != "card_viego" &&
                    u.template.id != "card_tahm_kench"
                u.copy(
                    levelProgress = if (shouldProgress) u.levelProgress + 1 else u.levelProgress,
                    disguisedAs = null
                )
            } else u
        }
        val isReputation = isPlayerStriker && (striker?.effectivePower ?: 0) >= 5
        s = if (isPlayerStriker) {
            s.copy(
                playerBoard = updatedBoard,
                playerTotalStrikes = s.playerTotalStrikes + 1,
                playerReputationStrikes = s.playerReputationStrikes + if (isReputation) 1 else 0,
                playerNexusStrikesCount = s.playerNexusStrikesCount + if (hitNexus) 1 else 0
            )
        } else {
            s.copy(
                enemyBoard = updatedBoard,
                enemyTotalStrikes = s.enemyTotalStrikes + 1,
                enemyNexusStrikesCount = s.enemyNexusStrikesCount + if (hitNexus) 1 else 0
            )
        }
        if (isPlayerStriker) {
            s = ChampionLevelUpEngine.checkChampionLevelUps(s, logs)
        }
        return s
    }

    fun startFreeAttack(
        state: CombatState,
        attackerIds: List<String>,
        playerIsAttacking: Boolean,
        logs: MutableList<String> = mutableListOf(),
        rng: Random = Random.Default
    ): CombatState {
        var s = state
        val activeRng = CombatEngine.resolveRng(s, rng)
        val sourceBoard = if (playerIsAttacking) s.playerBoard else s.enemyBoard
        val validAttackers = attackerIds.mapNotNull { id -> sourceBoard.find { it.instanceId == id && it.canAttack } }
        if (validAttackers.isEmpty()) return s
        val validIds = validAttackers.map { it.instanceId }

        if (validAttackers.any { it.disguisedAs != null }) {
            val idSet = validIds.toSet()
            s = if (playerIsAttacking) {
                s.copy(playerBoard = s.playerBoard.map { if (it.instanceId in idSet) it.copy(disguisedAs = null) else it })
            } else {
                s.copy(enemyBoard = s.enemyBoard.map { if (it.instanceId in idSet) it.copy(disguisedAs = null) else it })
            }
        }

        if (playerIsAttacking) {
            s = triggerPlayerLurkIfEligible(s, validAttackers, logs)
        } else {
            val hasEnemyLurk = validAttackers.any { !it.isSilenced && it.keywords.contains(Keyword.LURK) }
            val topEnemyCard = s.enemyDrawPile.firstOrNull() ?: s.enemyDrawPool.firstOrNull()
            if (!s.enemyLurkTriggeredThisRound && hasEnemyLurk && topEnemyCard?.keywords?.contains(Keyword.LURK) == true) {
                s = s.copy(
                    enemyLurkTriggeredThisRound = true,
                    enemyLurkBonus = s.enemyLurkBonus + 1,
                    enemyBoard = s.enemyBoard.map {
                        if (!it.isSilenced && it.keywords.contains(Keyword.LURK)) it.copy(power = it.power + 1) else it
                    }
                )
                logs.add("Ẩn Nấp của địch kích hoạt! Quân Ẩn Nấp nhận +1|+0.")
            }
        }

        s = applyHallowedAttackBuff(s, validIds, playerIsAttacking = playerIsAttacking, logs = logs)
        s = applyAttackSupportBuffs(s, validIds, playerIsAttacking = playerIsAttacking, logs = logs)

        validAttackers.forEach { atk ->
            if (playerIsAttacking && atk.template.isChampion && s.equippedRelics.any { it.attackGainPlusOnePlusOne }) {
                s = s.copy(playerBoard = s.playerBoard.map {
                    if (it.instanceId == atk.instanceId) it.copy(power = it.power + 1, health = it.health + 1, maxHealth = it.maxHealth + 1) else it
                })
            }
            if (playerIsAttacking && atk.template.isChampion && s.equippedRelics.any { it.id == "R0160" }) {
                s = dealDamageToEnemyNexus(s, 1, logs)
                s.enemyBoard.toList().forEach { e ->
                    s = damageUnit(s, e.instanceId, isEnemy = true, damage = 1, isSpell = false, logs = logs, rng = activeRng)
                }
            }
            if (playerIsAttacking && atk.template.isChampion && s.equippedRelics.any { it.id == "R0120" }) {
                s = dealDamageToEnemyNexus(s, 2, logs)
            }
            if (playerIsAttacking && atk.template.id == "card_ashe" && !atk.isSilenced) {
                val target = s.enemyBoard.filter { !it.isFrostbitten }.maxByOrNull { it.effectivePower }
                    ?: s.enemyBoard.maxByOrNull { it.effectivePower }
                if (target != null) {
                    s = frostbiteUnit(s, target.instanceId, isEnemy = true, isSpell = false, fromAllyEffect = false, logs = logs)
                }
            }
            if (playerIsAttacking && atk.template.id == "card_yadulsk_snowdog" && !atk.isSilenced) {
                s = RoundEngine.grantStatsToDeckUnits(
                    state = s,
                    count = 2,
                    powerGain = 1,
                    healthGain = 1,
                    logs = logs,
                    sourceLabel = atk.template.name
                )
            }
            if (playerIsAttacking && atk.template.id == "card_tahm_kench" && atk.isLeveledUp && !atk.isSilenced) {
                s = resolveTahmKenchObliterateAndRelease(s, atk.instanceId, releaseAllies = true, logs = logs)
            }
            if (playerIsAttacking && !atk.isSilenced) {
                val attackPuffcaps = atk.attachedItems.sumOf { it.onAttackPlantPuffcaps }
                if (attackPuffcaps > 0) {
                    s = s.copy(enemyDeckTrapsCount = s.enemyDeckTrapsCount + attackPuffcaps)
                    logs.add("Chuyển Phát Đặc Biệt (${atk.template.name}): Gài $attackPuffcaps Nấm Độc vào bộ bài đối thủ!")
                }
            }
        }
        if (playerIsAttacking && validAttackers.isNotEmpty() && s.championId == "champ_tryndamere" && s.starLevel >= 2) {
            val allyIndices = s.playerDrawPile.mapIndexedNotNull { idx, c ->
                if (c.template.type == CardType.UNIT || c.template.type == CardType.CHAMPION) idx else null
            }
            if (allyIndices.isNotEmpty()) {
                val chosenIdx = allyIndices.random(activeRng)
                val chosen = s.playerDrawPile[chosenIdx]
                val newPile = s.playerDrawPile.toMutableList().apply {
                    this[chosenIdx] = chosen.copy(bonusPower = chosen.bonusPower + 1, bonusHealth = chosen.bonusHealth + 1)
                }
                s = s.copy(playerDrawPile = newPile)
                logs.add("Say Máu (Tryndamere 2★): Ban +1|+1 cho ${chosen.template.name} trong bộ bài!")
            }
        }
        if (playerIsAttacking && validAttackers.isNotEmpty() && s.championId == "champ_lux" && s.starLevel >= 6) {
            if (s.playerHand.size < 10) {
                s = s.copy(playerHand = s.playerHand + RoundEngine.createLuxFinalSparkHandCard(s))
                logs.add("Tinh Vân Vĩnh Hằng (Lux 6★): Tạo 1 lá Cầu Vồng Tối Thượng (0 tiêu hao) lên tay!")
            }
        }

        if (!playerIsAttacking) {
            s = applyEnemyAttackConstellationPowers(s, validIds, logs)
        }

        val attackSkills = mutableListOf<SpellStackEntry>()
        if (playerIsAttacking) {
            validAttackers.forEach { atk ->
                val liveAtk = s.playerBoard.find { it.instanceId == atk.instanceId }
                if (liveAtk != null && liveAtk.template.id == "card_anivia" && !liveAtk.isSilenced && !liveAtk.isStunned) {
                    val baseStormDmg = if (liveAtk.isLeveledUp) 2 else 1
                    val skillCard = CardCatalog.getCard("skill_glacial_storm").copy(effectValue = baseStormDmg)
                    s = ChampionLevelUpEngine.onPlayerSkillOrElementalPlayed(s, logs, skillCard.name)
                    attackSkills.add(
                        SpellStackEntry(
                            id = "st_${CombatEngine.generateId()}",
                            sourceIsPlayer = true,
                            card = skillCard,
                            targetUnitId = null,
                            damageBonus = 0
                        )
                    )
                    logs.add("Kỹ năng ${skillCard.name} của Anivia vào hàng chờ!")
                }
            }
        }

        val sandSoldierAtkCount = validAttackers.count { it.template.id == "card_sand_soldier" && !it.isSilenced }
        if (playerIsAttacking && sandSoldierAtkCount > 0) {
            s = dealDamageToEnemyNexus(s, sandSoldierAtkCount, logs)
        }

        var extraFreeAttackerIds = emptyList<String>()
        val hasEphemeralFreeAttacker = validAttackers.any { !it.isSilenced && it.keywords.contains(Keyword.EPHEMERAL) }
        if (playerIsAttacking && hasEphemeralFreeAttacker && s.playerDeadSharkChariots > 0 && s.playerBoard.size < 6) {
            val reviveCount = minOf(s.playerDeadSharkChariots, 6 - s.playerBoard.size)
            val sharkTmpl = CardCatalog.getCard("card_shark_chariot")
            var revived = 0
            repeat(reviveCount) {
                val (afterShark, sharkId) = SpellResolver.summonPlayerUnit(
                    s,
                    RoundEngine.createHandInstance(sharkTmpl, isCreated = true),
                    logs,
                    rng = activeRng
                )
                s = afterShark
                if (sharkId != null) {
                    extraFreeAttackerIds = extraFreeAttackerIds + sharkId
                    revived++
                }
            }
            if (revived > 0) {
                s = s.copy(playerDeadSharkChariots = maxOf(0, s.playerDeadSharkChariots - revived))
                logs.add("Cá Mập Chiến Xa ($revived) hồi sinh tham gia Tấn Công Tự Do!")
            }
        } else if (!playerIsAttacking && hasEphemeralFreeAttacker && s.enemyDeadSharkChariots > 0 && s.enemyBoard.size < 6) {
            val reviveCount = minOf(s.enemyDeadSharkChariots, 6 - s.enemyBoard.size)
            val sharkTmpl = CardCatalog.getCard("card_shark_chariot")
            var revived = 0
            repeat(reviveCount) {
                val beforeIds = s.enemyBoard.map { it.instanceId }.toSet()
                s = SpellResolver.summonEnemyUnitFromPool(s, sharkTmpl, spendMana = 0, logs = logs, rng = activeRng)
                val addedId = s.enemyBoard.firstOrNull { it.instanceId !in beforeIds }?.instanceId
                if (addedId != null) {
                    extraFreeAttackerIds = extraFreeAttackerIds + addedId
                    revived++
                }
            }
            if (revived > 0) {
                s = s.copy(enemyDeadSharkChariots = maxOf(0, s.enemyDeadSharkChariots - revived))
                logs.add("Cá Mập Chiến Xa ($revived) của địch hồi sinh tham gia Tấn Công Tự Do!")
            }
        }

        val currentBoard = if (playerIsAttacking) s.playerBoard else s.enemyBoard
        val survivingIds = (validIds + extraFreeAttackerIds).distinct().filter { id ->
            currentBoard.any { it.instanceId == id && !it.isStunned }
        }.take(6)
        if (survivingIds.isEmpty()) return s

        logs.add("Tấn Công Tự Do với ${survivingIds.size} quân!")
        return CombatEngine.advanceRngStep(
            s.copy(
                isFreeAttack = true,
                playerInitiatedCombat = playerIsAttacking,
                blockCommitted = false,
                playerCastSpellInBlock = false,
                enemyCastBurstInBlock = false,
                playerFastSpellUsedInCombat = false,
                enemyFastSpellUsedInCombat = false,
                phase = CombatPhase.COMBAT_DECLARE_BLOCK_PHASE,
                priorityHolder = if (playerIsAttacking) PriorityHolder.ENEMY else PriorityHolder.PLAYER,
                consecutivePasses = 0,
                lastStackCaster = if (attackSkills.isNotEmpty()) PriorityHolder.PLAYER else s.lastStackCaster,
                spellStack = s.spellStack + attackSkills,
                attackingUnitIds = survivingIds,
                blockPairings = emptyMap(),
                confirmedBlockedAttackerIds = emptySet(),
                challengedPairings = emptyMap(),
                lockedBlockAttackerIds = emptySet(),
                selectedAttackerForChallenger = null,
                selectedEnemyAttackerForBlock = null,
                combatLog = logs.takeLast(16)
            ),
            rng
        )
    }

    fun checkGameOver(state: CombatState): CombatState =
        com.example.engine.checkGameOver(state)
}
