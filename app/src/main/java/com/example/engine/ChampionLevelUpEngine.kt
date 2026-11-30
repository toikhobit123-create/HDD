package com.example.engine

import com.example.model.CardCatalog
import com.example.model.CardTemplate
import com.example.model.CardType
import com.example.model.Keyword
import com.example.model.Region
import com.example.model.UnitOnBoard
import kotlin.random.Random

internal object ChampionLevelUpEngine {

    fun upgradeChampionUnitToLv2(unit: UnitOnBoard): UnitOnBoard {
        if (!unit.template.isChampion || unit.isLeveledUp || unit.isSilenced) return unit
        return if (unit.template.id == "card_tryndamere") {
            val extraPow = maxOf(0, unit.power - unit.template.basePower)
            val extraHp = maxOf(0, unit.maxHealth - unit.template.baseHealth)
            unit.copy(
                isLeveledUp = true,
                power = 9 + extraPow,
                health = 9 + extraHp,
                maxHealth = 9 + extraHp,
                keywords = (unit.keywords - Keyword.EPHEMERAL) + setOf(
                    Keyword.OVERWHELM,
                    Keyword.TOUGH,
                    Keyword.FEARSOME
                ),
                isFrostbitten = false,
                frostbiteReduction = null,
                hasBarrier = false
            )
        } else {
            val extraKws = if (unit.template.id == "card_nasus") setOf(Keyword.SPELLSHIELD) else emptySet()
            unit.copy(
                isLeveledUp = true,
                power = unit.power + unit.template.levelUpPowerBonus,
                health = unit.health + unit.template.levelUpHealthBonus,
                maxHealth = unit.maxHealth + unit.template.levelUpHealthBonus,
                keywords = unit.keywords + extraKws,
                hasSpellShield = unit.hasSpellShield || extraKws.contains(Keyword.SPELLSHIELD)
            )
        }
    }

    fun registerLeveledUpChampionsAndSyncBoard(
        state: CombatState,
        championIds: Collection<String>,
        isPlayer: Boolean
    ): CombatState {
        if (championIds.isEmpty()) return state
        val idSet = championIds.toSet()
        return if (isPlayer) {
            state.copy(
                leveledUpPlayerChampionIds = state.leveledUpPlayerChampionIds + idSet,
                playerBoard = state.playerBoard.map { u ->
                    if (u.template.isChampion && u.template.id in idSet && !u.isLeveledUp && !u.isSilenced) {
                        upgradeChampionUnitToLv2(u)
                    } else u
                }
            )
        } else {
            state.copy(
                leveledUpEnemyChampionIds = state.leveledUpEnemyChampionIds + idSet,
                enemyBoard = state.enemyBoard.map { u ->
                    if (u.template.isChampion && u.template.id in idSet && !u.isLeveledUp && !u.isSilenced) {
                        upgradeChampionUnitToLv2(u)
                    } else u
                }
            )
        }
    }

    fun applyPlayerLevelUpRelicsAndPowers(
        state: CombatState,
        leveledIds: Collection<String>,
        logs: MutableList<String>
    ): CombatState {
        if (leveledIds.isEmpty()) return state
        var s = state
        if (s.equippedRelics.any { it.levelUpRally }) {
            s = RoundEngine.grantPlayerAttackToken(s, logs, "Crownguard Inheritance")
            logs.add("Crownguard Inheritance kích hoạt Tập Hợp!")
        }
        if (s.equippedRelics.any { it.id == "R0031" }) {
            s.enemyBoard.toList().forEach { e ->
                s = CombatResolutionEngine.stunEnemyUnit(s, e.instanceId, logs)
            }
            logs.add("Tempest Blade làm Choáng toàn bộ kẻ địch!")
        }
        if (s.equippedRelics.any { it.id == "R0113" }) {
            s = s.copy(playerSpellMana = 3)
        }
        if (s.equippedRelics.any { it.id == "R0105" }) {
            s = s.copy(playerMana = minOf(s.playerMaxMana, s.playerMana + 3))
        }
        if (s.equippedRelics.any { it.id == "R0130" } && s.playerBoard.size < 6) {
            val summonId = when {
                s.playerBoard.none { it.template.id == "card_lux" } -> "card_lux"
                s.playerBoard.none { it.template.id == "card_garen" } -> "card_garen"
                else -> null
            }
            if (summonId != null) {
                s = SpellResolver.summonPlayerUnit(
                    s,
                    RoundEngine.createHandInstance(CardCatalog.getCard(summonId)),
                    logs
                ).first
                logs.add("Protectors of Demacia triệu hồi ${CardCatalog.getCard(summonId).name}!")
            }
        }
        s = PowerResolver.onChampionLevelUp(s, logs)
        val hasShurimaLevelUp = leveledIds.any { CardCatalog.getCard(it).region == Region.SHURIMA }
        if (hasShurimaLevelUp) {
            val sunDiscs = s.playerBoard.filter { it.template.id == "card_buried_sun_disc" && it.countdownRemaining > 0 }
            sunDiscs.forEach { disc ->
                val rem = disc.countdownRemaining - 10
                if (rem <= 0) {
                    s = s.copy(playerBoard = s.playerBoard.filterNot { it.instanceId == disc.instanceId })
                    s = SpellResolver.completeCountdownLandmark(s, disc, logs)
                } else {
                    s = s.copy(playerBoard = s.playerBoard.map {
                        if (it.instanceId == disc.instanceId) it.copy(countdownRemaining = rem) else it
                    })
                }
            }
        }
        return s
    }

    fun checkChampionLevelUps(
        state: CombatState,
        logs: MutableList<String>,
        isRoundStart: Boolean = false
    ): CombatState {
        var s = state
        val newlyLeveledIds = mutableListOf<String>()
        val updatedBoard = s.playerBoard.map { u ->
            if (u.template.isChampion && !u.isLeveledUp && !u.isSilenced) {
                val shouldLevel = when (u.template.id) {
                    "card_jinx" -> s.playerHand.isEmpty() || s.playerSpellsPlayedThisRound >= 2
                    "card_lux" -> u.levelProgress >= 6
                    "card_yasuo" -> s.enemiesStunnedCount >= 3 || s.round >= 3
                    "card_ashe" -> s.enemiesFrostbittenCount >= 3 || s.round >= 3
                    "card_garen" -> u.levelProgress >= 2
                    "card_anivia" -> isRoundStart && s.isEnlightened
                    "card_tryndamere" -> false
                    "card_fiora" -> u.killCount >= 2
                    "card_viego" -> u.levelProgress >= 20
                    "card_tahm_kench" -> u.levelProgress >= 3
                    "card_renekton" -> u.levelProgress >= 2
                    "card_azir" -> s.round >= 4
                    "card_nasus" -> s.playerSlainCount >= 10
                    "card_galio" -> s.playerBoard.filter { it.template.type != CardType.LANDMARK }.sumOf { it.health } >= 25
                    else -> s.round >= 3
                }
                if (shouldLevel) {
                    logs.add("★ ${u.template.name} ĐÃ THĂNG CẤP! (+${u.template.levelUpPowerBonus}|+${u.template.levelUpHealthBonus})")
                    newlyLeveledIds.add(u.template.id)
                    val upgraded = upgradeChampionUnitToLv2(u)
                    if (u.template.id == "card_lux") {
                        upgraded.copy(levelProgress = maxOf(0, u.levelProgress - 6))
                    } else {
                        upgraded
                    }
                } else u
            } else u
        }
        s = s.copy(playerBoard = updatedBoard)
        if (newlyLeveledIds.isNotEmpty()) {
            s = registerLeveledUpChampionsAndSyncBoard(s, newlyLeveledIds, isPlayer = true)
            s = applyPlayerLevelUpRelicsAndPowers(s, newlyLeveledIds, logs)
        }
        for (champId in newlyLeveledIds) {
            when (champId) {
                "card_jinx" -> {
                    s = CombatResolutionEngine.dealDamageToEnemyNexus(s, 4, logs)
                    if (s.playerHand.size < 10) {
                        s = s.copy(
                            playerHand = s.playerHand + RoundEngine.createHandInstance(
                                CardCatalog.getCard("card_super_mega_rocket"),
                                isFleeting = true
                            )
                        )
                    }
                    logs.add("Jinx Thăng Cấp gây 4 sát thương Nhà Chính & tạo Tên Lửa Đạn Đạo Siêu Khủng Khiếp!")
                }
                "card_lux" -> {
                    if (s.playerHand.size < 10) {
                        s = s.copy(
                            playerHand = s.playerHand + RoundEngine.createLuxFinalSparkHandCard(s)
                        )
                    }
                    logs.add("Lux Thăng Cấp tạo Cầu Vồng Tối Thượng 0 tiêu hao!")
                }
                "card_tahm_kench" -> {
                    s.playerBoard.filter { it.template.id == "card_tahm_kench" && !it.isSilenced }.forEach { tahm ->
                        s = resolveTahmKenchObliterateAndRelease(s, tahm.instanceId, releaseAllies = true, logs = logs, isLevelUp = true)
                    }
                }
            }
        }
        var sparksCreatedFromProgress = 0
        val updatedLv2LuxBoard = s.playerBoard.map { u ->
            if (u.template.id == "card_lux" && u.isLeveledUp && !u.isSilenced && u.levelProgress >= 6) {
                var prog = u.levelProgress
                while (prog >= 6) {
                    prog -= 6
                    sparksCreatedFromProgress += 1
                }
                u.copy(levelProgress = prog)
            } else u
        }
        if (sparksCreatedFromProgress > 0) {
            s = s.copy(playerBoard = updatedLv2LuxBoard)
            repeat(sparksCreatedFromProgress) {
                if (s.playerHand.size < 10) {
                    s = s.copy(
                        playerHand = s.playerHand + RoundEngine.createLuxFinalSparkHandCard(s)
                    )
                }
            }
            logs.add("Lux (Lv2) tạo $sparksCreatedFromProgress lá Cầu Vồng Tối Thượng!")
        }
        return s
    }

    fun onPlayerSkillOrElementalPlayed(
        state: CombatState,
        logs: MutableList<String>,
        sourceName: String
    ): CombatState {
        var s = state.copy(playerElementalAndSkillsPlayed = state.playerElementalAndSkillsPlayed + 1)

        if (s.championId == "champ_anivia" && s.starLevel >= 3) {
            s = RoundEngine.gainPlayerManaGem(s, empty = true, logs, "Ân Huệ Mùa Đông II")
        }
        return s
    }

    fun levelUpSpecificChampion(
        state: CombatState,
        unitInstanceId: String,
        logs: MutableList<String>
    ): CombatState {
        val target = state.playerBoard.find { it.instanceId == unitInstanceId } ?: return state
        if (!target.template.isChampion || target.isLeveledUp || target.isSilenced) return state
        var s = state
        s = s.copy(playerBoard = s.playerBoard.map { u ->
            if (u.instanceId == unitInstanceId) upgradeChampionUnitToLv2(u) else u
        })
        s = registerLeveledUpChampionsAndSyncBoard(s, listOf(target.template.id), isPlayer = true)
        if (target.template.id == "card_tahm_kench") {
            s = resolveTahmKenchObliterateAndRelease(s, target.instanceId, releaseAllies = true, logs = logs, isLevelUp = true)
        } else if (target.template.id == "card_lux" && s.playerHand.size < 10) {
            s = s.copy(
                playerHand = s.playerHand + RoundEngine.createLuxFinalSparkHandCard(s)
            )
            logs.add("Lux Thăng Cấp tạo Cầu Vồng Tối Thượng 0 tiêu hao!")
        }
        logs.add("★ Ánh Hào Quang Tinh Tú thăng cấp ${target.template.name}!")
        s = applyPlayerLevelUpRelicsAndPowers(s, listOf(target.template.id), logs)
        s = RoundEngine.syncChampionSpellsInHand(s)
        return s
    }

    fun pickThreeFollowerTransformOptions(targetCost: Int, rng: Random = Random.Default): List<String> {
        val allFollowers = CardCatalog.cards.values.filter { it.type == CardType.UNIT }
        val exact = allFollowers.filter { it.cost == targetCost }.shuffled(rng)
        val chosen = exact.take(3).toMutableList()
        if (chosen.size < 3) {
            val fallback = allFollowers
                .filterNot { candidate -> chosen.any { it.id == candidate.id } }
                .sortedBy { kotlin.math.abs(it.cost - targetCost) }
            for (c in fallback) {
                if (chosen.size >= 3) break
                chosen.add(c)
            }
        }
        return chosen.map { it.id }
    }

    fun findRandomFollowerWithDelta(targetCost: Int, rng: Random = Random.Default): CardTemplate {
        val followers = CardCatalog.cards.values.filter { it.type == CardType.UNIT }
        val exact = followers.filter { it.cost == targetCost }
        if (exact.isNotEmpty()) return exact.random(rng)
        val minDiff = followers.minOfOrNull { kotlin.math.abs(it.cost - targetCost) } ?: 0
        return followers.filter { kotlin.math.abs(it.cost - targetCost) == minDiff }.random(rng)
    }

    fun applyPlayerBoardAuras(unit: UnitOnBoard, state: CombatState): UnitOnBoard =
        PowerResolver.applyPlayerBoardAuras(unit, state)

    fun transformPlayerUnitToTemplate(
        state: CombatState,
        unitInstanceId: String,
        newTemplate: CardTemplate,
        logs: MutableList<String>
    ): CombatState {
        var s = state
        val existing = s.playerBoard.find { it.instanceId == unitInstanceId } ?: return s
        val oldTmpl = existing.template
        val oldAuraBonus = PowerResolver.boardAuraStatBonus(existing, s)
        val deltaPow = newTemplate.basePower - oldTmpl.basePower
        val deltaHp = newTemplate.baseHealth - oldTmpl.baseHealth
        val basePow = maxOf(0, existing.power - oldAuraBonus + deltaPow)
        val baseMaxHp = maxOf(1, existing.maxHealth - oldAuraBonus + deltaHp)
        val baseHp = existing.health - oldAuraBonus + deltaHp
        val hadToughOnlyFromP0699 = PowerResolver.lostToughOnlyFromP0699(existing, newTemplate, s)
        val newKeywords = ((existing.keywords - oldTmpl.keywords) + newTemplate.keywords).let { kws ->
            if (hadToughOnlyFromP0699) kws - Keyword.TOUGH else kws
        }
        s = s.copy(
            playerBoard = s.playerBoard.map { u ->
                if (u.instanceId == unitInstanceId) {
                    val basePreAura = u.copy(
                        template = newTemplate,
                        power = basePow,
                        health = baseHp,
                        maxHealth = baseMaxHp,
                        keywords = newKeywords,
                        hasBarrier = u.hasBarrier || newTemplate.keywords.contains(Keyword.BARRIER),
                        hasSpellShield = u.hasSpellShield || newTemplate.keywords.contains(Keyword.SPELLSHIELD),
                        hasDeathless = u.hasDeathless || newTemplate.keywords.contains(Keyword.DEATHLESS),
                        isLeveledUp = false
                    )
                    val preAura = if (newTemplate.isChampion && s.leveledUpPlayerChampionIds.contains(newTemplate.id)) {
                        upgradeChampionUnitToLv2(basePreAura)
                    } else {
                        basePreAura
                    }
                    val withAuras = PowerResolver.applyPlayerBoardAuras(preAura, s)
                    val clampedMaxHp = maxOf(1, withAuras.maxHealth)
                    val clampedHp = maxOf(1, minOf(clampedMaxHp, withAuras.health))
                    withAuras.copy(
                        maxHealth = clampedMaxHp,
                        health = clampedHp
                    )
                } else u
            }
        )
        s = RoundEngine.refreshEvolveAndSeenKeywords(s, logs)
        return PowerResolver.onTransformToDarkin(s, newTemplate, unitInstanceId, logs)
    }

    fun resolveFollowerTransformChoice(state: CombatState, chosenCardId: String): CombatState {
        val pending = state.pendingTransformChoice ?: return state
        if (!pending.optionCardIds.contains(chosenCardId)) return state
        val newTemplate = CardCatalog.findCardOrNull(chosenCardId) ?: return state
        val logs = state.combatLog.toMutableList()
        var s = transformPlayerUnitToTemplate(state, pending.targetUnitInstanceId, newTemplate, logs)
        logs.add("Dòng Thời Gian Hội Tụ biến đổi thành ${newTemplate.name} (${newTemplate.basePower}|${newTemplate.baseHealth})!")
        s = s.copy(
            pendingTransformChoice = null,
            priorityHolder = PriorityHolder.ENEMY,
            consecutivePasses = 0,
            combatLog = logs.takeLast(16)
        )
        s = RoundEngine.syncChampionSpellsInHand(s)
        return CombatResolutionEngine.checkGameOver(s)
    }
}
