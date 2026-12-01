package com.example.engine

import com.example.model.CardCatalog
import com.example.model.CardTemplate
import com.example.model.CardType
import com.example.model.HandCardInstance
import com.example.model.ItemTemplate
import com.example.model.Keyword
import com.example.model.Region
import com.example.model.UnitOnBoard
import kotlin.random.Random

internal val spiderCardIds = setOf(
    "card_spiderling",
    "card_frenzied_skitterer",
    "card_arachnoid_horror",
    "card_skittering_recluse"
)

internal fun grantEnemyRoyalStrengthIfEligible(
    state: CombatState,
    unitId: String,
    logs: MutableList<String>
): CombatState {
    if (RoundEngine.canonicalEnemyPowerKey(state.encounterNode.enemyPowerTitle) != "ROYAL_STRENGTH") return state
    val target = state.enemyBoard.find { it.instanceId == unitId && it.template.type != CardType.LANDMARK } ?: return state
    logs.add("Sức Mạnh Hoàng Gia ban thêm +1|+1 cho ${target.template.name}!")
    return state.copy(enemyBoard = state.enemyBoard.map {
        if (it.instanceId == unitId) it.copy(power = it.power + 1, health = it.health + 1, maxHealth = it.maxHealth + 1) else it
    })
}

internal fun unitResolvedSubtypes(unit: UnitOnBoard): Set<String> = buildSet {
    unit.template.resolvedSubtype?.let { add(it) }
    unit.attachedItems.mapNotNull { it.grantedSubtype }.forEach { add(it) }
}

internal fun plantEnemyFlashbombsTop8(
    state: CombatState,
    count: Int,
    rng: Random
): CombatState {
    if (count <= 0) return state
    val slots = state.enemyTopDeckFlashbombs.toMutableList()
    while (slots.size < 8) slots.add(0)
    repeat(count) {
        val idx = rng.nextInt(8)
        slots[idx] = slots[idx] + 1
    }
    return state.copy(enemyTopDeckFlashbombs = slots)
}

internal fun spawnPlayerTentacle(
    state: CombatState,
    amount: Int,
    logs: MutableList<String>,
    rng: Random = Random.Default
): CombatState {
    if (amount <= 0) return state
    var s = state
    val existingTentacle = s.playerBoard
        .filter { it.template.id == "card_tentacle" && !it.isSilenced }
        .maxByOrNull { it.power + it.health }
    if (existingTentacle != null) {
        s = s.copy(playerBoard = s.playerBoard.map { u ->
            if (u.instanceId == existingTentacle.instanceId) {
                u.copy(
                    power = u.power + amount,
                    health = u.health + amount,
                    maxHealth = u.maxHealth + amount
                )
            } else u
        })
        logs.add("Sinh Sản $amount: ${existingTentacle.template.name} nhận +$amount|+$amount!")
        return s
    }
    if (s.playerBoard.size < 6) {
        val tentacleTmpl = CardCatalog.getCard("card_tentacle")
        val extraStats = maxOf(0, amount - 1)
        val tentacleCard = RoundEngine.createHandInstance(tentacleTmpl, isCreated = true).copy(
            bonusPower = extraStats,
            bonusHealth = extraStats
        )
        s = summonPlayerUnit(s, tentacleCard, logs, rng = rng).first
        logs.add("Sinh Sản $amount: Triệu hồi Xúc Tu ($amount|$amount)!")
    }
    return s
}

internal fun summonPlayerUnit(
    state: CombatState,
    card: HandCardInstance,
    logs: MutableList<String>,
    forceEphemeral: Boolean = false,
    targetUnitId: String? = null,
    suppressSkill: Boolean = false,
    rng: Random = Random.Default,
    playedCostOverride: Int? = null
): Pair<CombatState, String?> {
    if (state.playerBoard.size >= 6) return state to null

    var s = state
    val activeRng = CombatEngine.resolveRng(s, rng)
    val tmpl = card.template
    val itemKeywords = card.extraKeywords
    var keywords = tmpl.keywords + itemKeywords
    if (forceEphemeral) keywords = keywords + Keyword.EPHEMERAL

    s.equippedRelics.forEach { relic ->
        if (relic.alliesGrantedKeywords.isNotEmpty()) {
            keywords = keywords + relic.alliesGrantedKeywords
        }
    }
    if (s.equippedRelics.any { it.id == "R0114" }) {
        keywords = keywords + Keyword.SPELLSHIELD
    }
    if (s.equippedRelics.any { it.id == "R0079" } && tmpl.cost <= 1) {
        keywords = keywords + Keyword.OVERWHELM + Keyword.QUICK_ATTACK + Keyword.FURY
    }
    val strengthOfStoneCount = s.equippedRelics.count { it.id == "R0091" }
    if (strengthOfStoneCount > 0) {
        keywords = keywords + Keyword.FORMIDABLE
    }

    if (card.attachedItems.any { it.grantRandomKeywordOnSummon }) {
        keywords = keywords + Keyword.sharablePool.random(activeRng)
    }

    val hasPoroFluft = card.attachedItems.any { it.setStatsToOneOne }
    val hasTitanicGrowth = card.attachedItems.any { it.setBaseStatsToEightOnSummon }
    val startingBasePower = when {
        hasPoroFluft -> 1
        hasTitanicGrowth -> maxOf(8, tmpl.basePower)
        else -> tmpl.basePower
    }
    val startingBaseHealth = when {
        hasPoroFluft -> 1
        hasTitanicGrowth -> maxOf(8, tmpl.baseHealth)
        else -> tmpl.baseHealth
    }
    if (hasPoroFluft) {
        logs.add("Bầy Poro: Biến chỉ số cơ bản của ${tmpl.name} thành 1|1!")
    } else if (hasTitanicGrowth) {
        logs.add("Khổng Lồ Hóa: Nâng chỉ số cơ bản của ${tmpl.name} lên $startingBasePower|$startingBaseHealth!")
    }

    var power = startingBasePower + card.bonusPower
    var health = startingBaseHealth + card.bonusHealth + strengthOfStoneCount
    card.attachedItems.forEach { item ->
        if (item.doubleBuffChanceOnSummon && item.bonusPower > 0 && activeRng.nextBoolean()) {
            power += item.bonusPower
            logs.add("${item.name} nhân đôi bùa lợi (+${item.bonusPower}|+0) cho ${tmpl.name}!")
        }
    }
    if (tmpl.id == "card_encroaching_mist") {
        power += s.playerMistStatBonus
        health += s.playerMistStatBonus
    } else if (tmpl.id == "card_viego") {
        power += s.playerViegoStatBonus
        health += s.playerViegoStatBonus
    }
    if (tmpl.isChampion) {
        power += s.equippedRelics.sumOf { it.bonusPower }
        health += s.equippedRelics.sumOf { it.bonusHealth }
        s.equippedRelics.flatMap { it.allGrantedKeywords }.forEach { keywords = keywords + it }
        val starGemCount = s.equippedRelics.count { it.id == "R0043" }
        power += starGemCount
        health += starGemCount
    } else if (tmpl.isDragon && s.equippedRelics.any { it.id == "R0080" }) {
        power += 1; health += 1
    }
    if (s.championId == "champ_garen" && s.starLevel >= 2) {
        power += 1; health += 1
    }
    if (s.championId == "champ_garen" && s.starLevel >= 4) {
        keywords = keywords + Keyword.TOUGH
    }
    if (s.championId == "champ_jinx" && s.starLevel >= 4) {
        health += 1; keywords = keywords + Keyword.IMPACT
    }
    if (s.championId == "champ_yasuo" && s.starLevel >= 4) {
        power += 1; health += 1
    }
    if (s.championId == "champ_yasuo" && s.starLevel >= 2 && keywords.contains(Keyword.QUICK_ATTACK)) {
        power += 1
    }

    if (keywords.contains(Keyword.DAYBREAK) && s.playerCardsPlayedThisRound == 1) {
        power += 1; health += 1
        keywords = keywords + Keyword.CHALLENGER
        logs.add("Hừng Đông kích hoạt trên ${tmpl.name} (+1|+1 & Thách Đấu)!")
    }

    var mageseekerApplied = false
    if (s.playerCast6PlusCostSpell) {
        when (tmpl.id) {
            "card_mageseeker_persuader" -> {
                power += 1
                health += 1
                keywords = keywords + Keyword.CHALLENGER
                mageseekerApplied = true
                logs.add("Tầm Pháp Thuyết Giả nhận +1|+1 và Thách Đấu!")
            }
            "card_mageseeker_investigator" -> {
                power += 2
                health += 2
                mageseekerApplied = true
                logs.add("Tầm Pháp Tưởng Khách nhận +2|+2!")
            }
        }
    }

    if (tmpl.id == "card_tham_minh_ho_ve" &&
        (s.playerAlliesDiedCountThisRound > 0 || s.playerAllyDiedThisRound)
    ) {
        keywords = keywords + Keyword.LIFESTEAL + Keyword.TOUGH
        logs.add("Thậm Minh Hộ Vệ nhận Hút Máu và Kiên Cường!")
    }

    val stygianNightfallBuff = if (tmpl.id == "card_stygian_onlooker" && s.playerCardsPlayedThisRound > 1) 2 else 0
    if (stygianNightfallBuff > 0) {
        power += stygianNightfallBuff
        logs.add("Chạng Vạng: Điểu Styx nhận +2|+0 trong vòng này!")
    }

    val relicSpiritCount = if (tmpl.isChampion) s.equippedRelics.sumOf { it.spiritStacks } else 0
    val spiritCount = tmpl.spiritStacks + card.attachedItems.sumOf { it.spiritStacks } + relicSpiritCount
    power += spiritCount
    health += spiritCount

    val relicImpactCount = s.equippedRelics.sumOf { it.alliesImpactStacks } +
        (if (tmpl.isChampion) s.equippedRelics.sumOf { it.impactStacks } else 0)
    val impactCount = tmpl.impactStacks + card.attachedItems.sumOf { it.impactStacks } + relicImpactCount +
        (if (s.championId == "champ_jinx" && s.starLevel >= 4) 1 else 0)

    if (keywords.contains(Keyword.LURK)) {
        power += s.playerLurkBonus
    }

    var deepApplied = false
    if (keywords.contains(Keyword.DEEP) && s.playerDrawPile.size <= 15) {
        power += 3
        health += 3
        deepApplied = true
        logs.add("Thẩm Sâu kích hoạt trên ${tmpl.name} (+3|+3)!")
    }

    val newSeenKeywords = s.playerUniqueKeywordsSeen + keywords.filter { it.isSharablePositive }
    var evolveApplied = false
    if (keywords.contains(Keyword.EVOLVE) && newSeenKeywords.size >= 6) {
        power += 2; health += 2
        evolveApplied = true
    }

    val isAllyUnit = tmpl.type != CardType.LANDMARK
    if (isAllyUnit && keywords.contains(Keyword.EPHEMERAL)) {
        val shepherdCount = s.playerBoard.count { it.template.id == "card_soul_shepherd" && !it.isSilenced }
        if (shepherdCount > 0) {
            power += shepherdCount
            health += shepherdCount
            logs.add("Kẻ Dẫn Dắt Linh Hồn ban +$shepherdCount|+$shepherdCount cho ${tmpl.name}!")
        }
    }
    val summonMod = PowerResolver.applySummonStatModifiers(
        state = s,
        card = card,
        isAllyUnit = isAllyUnit,
        initialPower = power,
        initialHealth = health,
        initialKeywords = keywords,
        rng = activeRng
    )
    power = summonMod.power
    health = summonMod.health
    keywords = summonMod.keywords
    val isMatchLeveledChamp = tmpl.isChampion && s.leveledUpPlayerChampionIds.contains(tmpl.id)
    if (isMatchLeveledChamp) {
        power += tmpl.levelUpPowerBonus
        health += tmpl.levelUpHealthBonus
        when (tmpl.id) {
            "card_tryndamere" -> keywords = keywords + setOf(Keyword.OVERWHELM, Keyword.TOUGH, Keyword.FEARSOME)
            "card_nasus" -> keywords = keywords + Keyword.SPELLSHIELD
        }
    }
    val grandPlazaBonusPow = summonMod.grandPlazaBonusPow
    val grandPlazaBonusHp = summonMod.grandPlazaBonusHp
    val grandPlazaAddedKws = summonMod.grandPlazaAddedKeywords

    val unitId = "u_${CombatEngine.generateId()}"
    val rawUnit = UnitOnBoard(
        instanceId = unitId,
        template = tmpl,
        ownerIsPlayer = true,
        power = power,
        health = health,
        maxHealth = health,
        keywords = keywords,
        impactStacks = impactCount,
        spiritStacks = spiritCount,
        hasBarrier = keywords.contains(Keyword.BARRIER) || card.attachedItems.any { it.onSummonBarrier },
        hasSpellShield = keywords.contains(Keyword.SPELLSHIELD),
        hasDeathless = keywords.contains(Keyword.DEATHLESS),
        isLeveledUp = isMatchLeveledChamp,
        levelProgress = if (isMatchLeveledChamp && tmpl.id == "card_viego") 20 else 0,
        attachedItems = card.attachedItems,
        countdownRemaining = tmpl.countdownRounds,
        hasEnlightenedBonusApplied = false,
        hasDeepBonusApplied = deepApplied,
        hasEvolveBonusApplied = evolveApplied,
        hasMageseekerBuffApplied = mageseekerApplied
    )
    val unit = RoundEngine.applyPluckyPoroEmpowerment(PowerResolver.applyPlayerBoardAuras(rawUnit, s))

    if (unit.keywords.contains(Keyword.ATTUNE)) {
        s = s.copy(playerSpellMana = minOf(3, s.playerSpellMana + 1))
    }

    val updatedBoard = PowerResolver.shareKeywordsOnSummon(s, unit)

    val totalTempPow = grandPlazaBonusPow + stygianNightfallBuff
    val updatedTempPow = if (totalTempPow > 0) {
        s.roundTempPowerBuffs + (unitId to ((s.roundTempPowerBuffs[unitId] ?: 0) + totalTempPow))
    } else s.roundTempPowerBuffs
    val updatedTempHp = if (grandPlazaBonusHp > 0) {
        s.roundTempHealthBuffs + (unitId to ((s.roundTempHealthBuffs[unitId] ?: 0) + grandPlazaBonusHp))
    } else s.roundTempHealthBuffs
    val updatedTempKws = if (grandPlazaAddedKws.isNotEmpty()) {
        s.roundTempKeywords + (unitId to ((s.roundTempKeywords[unitId] ?: emptySet()) + grandPlazaAddedKws))
    } else s.roundTempKeywords

    s = s.copy(
        playerBoard = updatedBoard + unit,
        playerUniqueKeywordsSeen = newSeenKeywords,
        roundTempPowerBuffs = updatedTempPow,
        roundTempHealthBuffs = updatedTempHp,
        roundTempKeywords = updatedTempKws
    )

    if (isAllyUnit) {
        val vanguardIds = s.playerBoard
            .filter { it.instanceId != unitId && it.template.id == "card_vanguard_defender" && !it.isSilenced }
            .map { it.instanceId }
        if (vanguardIds.isNotEmpty()) {
            s = s.copy(playerBoard = s.playerBoard.map { u ->
                if (u.instanceId in vanguardIds) {
                    RoundEngine.applyPluckyPoroEmpowerment(
                        u.copy(power = u.power + 1, health = u.health + 1, maxHealth = u.maxHealth + 1)
                    )
                } else u
            })
            logs.add("Binh Tiên Phong nhận +1|+1 khi đồng minh được triệu hồi!")
        }
    }

    s = PowerResolver.onPostAllySummonEffects(s, unitId, unit, isAllyUnit, logs)
    s = RoundEngine.refreshEvolveAndSeenKeywords(s, logs)

    val blackCleaverCount = card.attachedItems.count { it.doubleStatsOnSummon }
    if (blackCleaverCount > 0) {
        repeat(blackCleaverCount) {
            s.playerBoard.find { it.instanceId == unitId }?.let { liveUnit ->
                val addPow = maxOf(0, liveUnit.power)
                val addHp = maxOf(0, liveUnit.health)
                s = s.copy(
                    playerBoard = s.playerBoard.map { u ->
                        if (u.instanceId == unitId) {
                            RoundEngine.applyPluckyPoroEmpowerment(
                                u.copy(
                                    power = u.power + addPow,
                                    health = u.health + addHp,
                                    maxHealth = u.maxHealth + addHp
                                )
                            )
                        } else u
                    }
                )
                logs.add("Black Cleaver: Nhân đôi Sức Mạnh và Máu của ${liveUnit.template.name} thành ${liveUnit.power + addPow}|${liveUnit.health + addHp}!")
            }
        }
    }

    if (isAllyUnit && s.championId == "champ_tryndamere" && s.starLevel >= 6) {
        s.playerBoard.find { it.instanceId == unitId }?.let { liveUnit ->
            val addPow = maxOf(0, liveUnit.power)
            val addHp = maxOf(0, liveUnit.health)
            s = s.copy(
                playerBoard = s.playerBoard.map { u ->
                    if (u.instanceId == unitId) {
                        RoundEngine.applyPluckyPoroEmpowerment(
                            u.copy(
                                power = u.power + addPow,
                                health = u.health + addHp,
                                maxHealth = u.maxHealth + addHp
                            )
                        )
                    } else u
                },
                roundTempPowerBuffs = s.roundTempPowerBuffs + (unitId to ((s.roundTempPowerBuffs[unitId] ?: 0) + addPow)),
                roundTempHealthBuffs = s.roundTempHealthBuffs + (unitId to ((s.roundTempHealthBuffs[unitId] ?: 0) + addHp))
            )
            logs.add("Hiệp Ước Huyết Thống (Tryndamere 6★): Gấp đôi chỉ số ${liveUnit.template.name} trong vòng này!")
        }
    }
    val finalUnit = s.playerBoard.find { it.instanceId == unitId } ?: unit
    logs.add("Triệu hồi ${tmpl.name} (${finalUnit.power}|${finalUnit.health}).")

    when (tmpl.id) {
        "card_wild_mystics" -> {
            if (s.playerHand.size < 10) {
                val arrow = RoundEngine.createHandInstance(CardCatalog.getCard("card_frozen_arrow"), isCreated = true)
                s = s.copy(playerHand = s.playerHand + arrow)
                logs.add("Thầy Tu Hoang Dã tạo 1 lá Tên Đóng Băng lên tay!")
            }
        }
        "card_flame_eyed_caprine" -> {
            val capDmg = calculateFinalDamage(1, tmpl, s, sourceIsPlayer = true)
            s = CombatResolutionEngine.dealDamageToEnemyNexus(s, capDmg, logs)
            s.enemyBoard.toList().forEach { enemy ->
                s = CombatResolutionEngine.damageUnit(s, enemy.instanceId, isEnemy = true, damage = capDmg, isSpell = true, fromAllyEffect = false, logs = logs, rng = activeRng)
            }
            logs.add("Hỏa Nhân gây $capDmg sát thương lên Nhà Chính địch và toàn bộ quân địch!")
        }
        "card_crystal_stormbird" -> {
            s = ChampionLevelUpEngine.onPlayerSkillOrElementalPlayed(s, logs, tmpl.name)
            val stormDmg = calculateFinalDamage(2, tmpl, s, sourceIsPlayer = true)
            s.enemyBoard.toList().forEach { enemy ->
                s = CombatResolutionEngine.damageUnit(s, enemy.instanceId, isEnemy = true, damage = stormDmg, isSpell = true, fromAllyEffect = false, logs = logs, rng = activeRng)
            }
            s.playerBoard.toList().forEach { ally ->
                if (ally.instanceId != unit.instanceId) {
                    s = CombatResolutionEngine.damageUnit(s, ally.instanceId, isEnemy = false, damage = stormDmg, isSpell = true, fromAllyEffect = true, logs = logs, rng = activeRng)
                }
            }
            logs.add("Kỹ Năng Chim Bão gây $stormDmg sát thương lên TẤT CẢ bài quân khác!")
        }
        "card_rhasa" -> {
            val victims = s.enemyBoard
                .filter { it.template.type != CardType.LANDMARK }
                .sortedWith(compareBy<UnitOnBoard> { it.effectivePower }.thenBy { it.health })
                .take(2)
            victims.forEach { v ->
                s = CombatResolutionEngine.removeUnit(s, v.instanceId, isEnemy = true, logs = logs, rng = activeRng)
            }
            if (victims.isNotEmpty()) {
                logs.add("Rhasa Phân Ly tiêu diệt ${victims.size} kẻ địch có Công thấp nhất!")
            }
        }
        "card_rumul" -> {
            val targetAlly = s.playerBoard
                .filter { it.template.type != CardType.LANDMARK }
                .maxByOrNull { it.health }
            if (targetAlly != null) {
                s = s.copy(playerBoard = s.playerBoard.map { u ->
                    if (u.instanceId == targetAlly.instanceId) {
                        u.copy(health = u.health + 4, maxHealth = u.maxHealth + 4)
                    } else u
                })
                logs.add("Rumul ban +0|+4 cho ${targetAlly.template.name}!")
            }
        }
        "card_galio" -> {
            s = s.copy(playerBoard = s.playerBoard.map { u ->
                if (u.template.type != CardType.LANDMARK) {
                    u.copy(health = u.health + 3, maxHealth = u.maxHealth + 3)
                } else u
            })
            logs.add("Galio ban +0|+3 cho toàn bộ đồng minh!")
        }
        "card_windfarer_hatchling" -> {
            val nextPow = s.roundTempPowerBuffs.toMutableMap()
            val nextHp = s.roundTempHealthBuffs.toMutableMap()
            s = s.copy(playerBoard = s.playerBoard.map { u ->
                if (u.instanceId != unitId && u.template.type != CardType.LANDMARK) {
                    nextPow[u.instanceId] = (nextPow[u.instanceId] ?: 0) + 2
                    nextHp[u.instanceId] = (nextHp[u.instanceId] ?: 0) + 2
                    u.copy(power = u.power + 2, health = u.health + 2, maxHealth = u.maxHealth + 2)
                } else u
            }, roundTempPowerBuffs = nextPow, roundTempHealthBuffs = nextHp)
            logs.add("Rồng Gió Non ban +2|+2 cho đồng minh trong vòng này!")
        }
        "card_laurent_bladekeeper" -> {
            val targetAlly = targetUnitId?.let { id ->
                s.playerBoard.find { it.instanceId == id && it.instanceId != unit.instanceId }
            } ?: s.playerBoard
                .filter { it.instanceId != unit.instanceId && it.template.type != CardType.LANDMARK }
                .maxByOrNull { it.effectivePower }
            if (targetAlly != null) {
                s = s.copy(playerBoard = s.playerBoard.map { u ->
                    if (u.instanceId == targetAlly.instanceId) {
                        u.copy(power = u.power + 2, health = u.health + 2, maxHealth = u.maxHealth + 2)
                    } else u
                })
                logs.add("Người Giữ Gươm Laurent ban +2|+2 cho ${targetAlly.template.name}!")
            }
        }
        "card_tiana_crownguard" -> {
            s = s.copy(playerBoard = s.playerBoard.map { u ->
                u.copy(keywords = u.keywords + Keyword.TOUGH)
            })
            logs.add("Tiana ban Kiên Cường cho toàn bộ đồng minh!")
        }
        "card_fading_icon" -> {
            if (s.playerBoard.size < 6) {
                s = summonPlayerUnit(s, RoundEngine.createHandInstance(CardCatalog.getCard("card_spiderling")), logs, rng = activeRng).first
            }
        }
        "card_camavoran_soldier", "card_invasive_hydravine" -> {
            if (s.playerBoard.size < 6) {
                s = summonPlayerUnit(s, RoundEngine.createHandInstance(CardCatalog.getCard("card_encroaching_mist")), logs, rng = activeRng).first
            }
        }
        "card_encroaching_mist" -> {
            s = applyEncroachingMistSummonBuff(s, forPlayer = true, logs = logs)
        }
        "card_frenzied_skitterer" -> {
            val hasSpiderAllies = s.playerBoard.any { it.instanceId != unitId && it.template.id in spiderCardIds }
            if (hasSpiderAllies) {
                s = s.copy(playerBoard = s.playerBoard.map { u ->
                    if (u.instanceId != unitId && u.template.id in spiderCardIds) {
                        u.copy(power = u.power + 1)
                    } else u
                })
            }
            if (s.enemyBoard.any { it.template.type != CardType.LANDMARK && it.power > 0 }) {
                val nextPow = s.roundTempPowerBuffs.toMutableMap()
                s = s.copy(
                    enemyBoard = s.enemyBoard.map { opp ->
                        if (opp.template.type != CardType.LANDMARK && opp.power > 0) {
                            val drop = minOf(1, opp.power)
                            nextPow[opp.instanceId] = (nextPow[opp.instanceId] ?: 0) - drop
                            opp.copy(power = opp.power - drop)
                        } else opp
                    },
                    roundTempPowerBuffs = nextPow
                )
            }
            logs.add("Nhện Điên Cuồng ban +1|+0 cho các Nhện đồng minh khác và giảm -1|-0 kẻ địch trong vòng này!")
        }
        "card_skittering_recluse" -> {
            if (!suppressSkill) {
                s = queueSkillToStack(
                    state = s,
                    skillCard = CardCatalog.getCard("skill_skittering_recluse"),
                    sourceIsPlayer = true,
                    logs = logs
                )
            }
        }
        "card_evershade_stalker" -> {
            if (s.playerCardsPlayedThisRound > 1 && s.playerBoard.size < 6) {
                s = summonPlayerUnit(
                    state = s,
                    card = RoundEngine.createHandInstance(CardCatalog.getCard("card_skittering_recluse")),
                    logs = logs,
                    forceEphemeral = true,
                    suppressSkill = true,
                    rng = activeRng
                ).first
                logs.add("Chạng Vạng: Bóng Đêm Bao Trùm triệu hồi 1 Quái Thú Chết Chóc Cảm Tử!")
            }
        }
        "card_avarosan_hearthguard" -> {
            s = RoundEngine.grantStatsToDeckUnits(s, count = null, powerGain = 1, healthGain = 1, logs = logs, sourceLabel = tmpl.name)
        }
        "card_glacial_saurian" -> {
            s = RoundEngine.grantStatsToDeckUnits(s, count = 3, powerGain = 1, healthGain = 1, logs = logs, sourceLabel = tmpl.name)
            val mySubtype = tmpl.resolvedSubtype
            val (afterDraw, drawnCard) = RoundEngine.drawSpecificUnitFromDeck(
                state = s,
                logs = logs,
                predicate = { candidate ->
                    val sub = candidate.template.resolvedSubtype
                    (candidate.template.type == CardType.UNIT || candidate.template.type == CardType.CHAMPION) &&
                        sub != null && sub != mySubtype
                },
                rng = activeRng
            )
            s = afterDraw
            if (drawnCard != null) {
                logs.add("${tmpl.name}: Rút 1 bài quân khác nhóm bài phụ (${drawnCard.template.name})!")
            }
        }
        "card_tahm_kench" -> {
            if (s.playerHand.size < 10) {
                val taste = RoundEngine.createHandInstance(CardCatalog.getCard("card_acquired_taste"), isFleeting = true, isCreated = true)
                s = s.copy(playerHand = s.playerHand + taste)
                logs.add("Tahm Kench (Triệu Hồi): Tạo 1 lá Khẩu Vị Lạ Kỳ Phù Du trên tay!")
            }
        }
        "card_vanguard_sergeant" -> {
            if (s.playerHand.size < 10) {
                val forDemacia = RoundEngine.createHandInstance(CardCatalog.getCard("card_for_demacia"), isCreated = true)
                s = s.copy(playerHand = s.playerHand + forDemacia)
                logs.add("Trung Sĩ Tiên Phong (Triệu Hồi): Tạo trên tay 1 lá Vì Demacia!.")
            }
        }
        "card_linh_moi_tot_bung" -> {
            var gaveBarrier = false
            s = s.copy(playerBoard = s.playerBoard.map { u ->
                if (u.template.type != CardType.LANDMARK && u.equippedGear != null) {
                    gaveBarrier = true
                    u.copy(hasBarrier = true)
                } else u
            })
            if (gaveBarrier) {
                s = RoundEngine.refreshEvolveAndSeenKeywords(s, logs)
                logs.add("Lính Mới Tốt Bụng trao Lá Chắn cho đồng minh Đã Trang Bị trong vòng này!")
            }
        }
        "card_tam_phap_ky_di" -> {
            val allyIds = s.playerBoard
                .filter { it.instanceId != unitId && it.template.type != CardType.LANDMARK }
                .map { it.instanceId }
            allyIds.forEach { allyId ->
                s = applySpirit(s, allyId, isEnemy = false, stacks = 1, logs = logs)
            }
        }
    }

    s = grantFleetfeatherChallengerOnSummon(s, newlySummonedId = unit.instanceId, forPlayer = true)

    if (tmpl.isChampion && s.equippedRelics.any { it.strikeWeakestOnSummon }) {
        s.enemyBoard.minByOrNull { it.health }?.let { weakest ->
            s = CombatResolutionEngine.performNonCombatStrike(
                state = s,
                strikerId = unit.instanceId,
                strikerIsPlayer = true,
                targetId = weakest.instanceId,
                targetIsEnemy = true,
                logs = logs,
                rng = activeRng
            )
            logs.add("Cổ Vật Ra Đòn: ${tmpl.name} đánh ${weakest.template.name}!")
        }
    }
    if (tmpl.isChampion && s.equippedRelics.any { it.id == "R0016" }) {
        s.enemyBoard.toList().forEach { e ->
            s = CombatResolutionEngine.damageUnit(s, e.instanceId, isEnemy = true, damage = 1, isSpell = false, logs = logs, rng = activeRng)
        }
        logs.add("Ravenous Hydra gây 1 sát thương lên toàn bộ quân địch!")
    }
    if (tmpl.isChampion && s.equippedRelics.any { it.id == "R0018" }) {
        s.enemyBoard.maxByOrNull { it.effectivePower }?.let { strong ->
            s = CombatResolutionEngine.stunEnemyUnit(s, strong.instanceId, logs)
        }
    }
    if (tmpl.isChampion && s.equippedRelics.any { it.id == "R0039" }) {
        s = s.copy(enemyBoard = s.enemyBoard.map { it.copy(keywords = it.keywords + Keyword.VULNERABLE) })
        logs.add("True Ice Flail ban Dễ Tổn Thương cho quân địch!")
    }
    if (tmpl.isChampion && s.equippedRelics.any { it.id == "R0160" }) {
        s = CombatResolutionEngine.dealDamageToEnemyNexus(s, 1, logs)
        s.enemyBoard.toList().forEach { e ->
            s = CombatResolutionEngine.damageUnit(s, e.instanceId, isEnemy = true, damage = 1, isSpell = false, logs = logs, rng = activeRng)
        }
        logs.add("Whirling Blade gây 1 sát thương lên toàn bộ địch!")
    }
    if (tmpl.isChampion && s.equippedRelics.any { it.id == "R0185" }) {
        s.enemyBoard.minByOrNull { it.health }?.let { weakest ->
            s = s.copy(enemyBoard = s.enemyBoard.map {
                if (it.instanceId == weakest.instanceId) it.copy(health = 1, maxHealth = 1) else it
            })
            logs.add("Mark of the Kindred giảm máu ${weakest.template.name} xuống 1!")
        }
    }

    if (!forceEphemeral && card.attachedItems.any { it.onSummonEphemeralCopy }) {
        if (s.playerBoard.size < 6) {
            s = summonPlayerUnit(s, card, logs, forceEphemeral = true, rng = activeRng, playedCostOverride = playedCostOverride).first
        }
    }

    val spatulaCount = card.attachedItems.count { it.goldenSpatulaTribeBuff }
    if (spatulaCount > 0 && isAllyUnit) {
        val liveSelf = s.playerBoard.find { it.instanceId == unitId }
        val mySubtypes = liveSelf?.let(::unitResolvedSubtypes).orEmpty()
        if (mySubtypes.isNotEmpty()) {
            val buffAmt = 2 * spatulaCount
            var buffedAny = false
            s = s.copy(playerBoard = s.playerBoard.map { ally ->
                if (ally.instanceId != unitId &&
                    ally.template.type != CardType.LANDMARK &&
                    unitResolvedSubtypes(ally).intersect(mySubtypes).isNotEmpty()
                ) {
                    buffedAny = true
                    RoundEngine.applyPluckyPoroEmpowerment(
                        ally.copy(
                            power = ally.power + buffAmt,
                            health = ally.health + buffAmt,
                            maxHealth = ally.maxHealth + buffAmt
                        )
                    )
                } else ally
            })
            if (buffedAny) {
                logs.add("Xẻng Vàng (${tmpl.name}): Ban +$buffAmt|+$buffAmt cho các đồng minh cùng nhóm bài phụ!")
            }
        }
    }

    val flashbombsToPlant = card.attachedItems.sumOf { it.plantFlashbombsTop8OnSummon }
    if (flashbombsToPlant > 0) {
        s = plantEnemyFlashbombsTop8(s, flashbombsToPlant, activeRng)
        logs.add("Túi Bom Mù (${tmpl.name}): Gài $flashbombsToPlant Bẫy Bom Mù vào 8 lá trên cùng của đối thủ!")
    }

    val spawnItemCount = card.attachedItems.count { it.spawnCostOnSummon }
    if (spawnItemCount > 0) {
        val spawnAmt = maxOf(0, playedCostOverride ?: card.effectiveCost) * spawnItemCount
        if (spawnAmt > 0) {
            s = spawnPlayerTentacle(s, spawnAmt, logs, activeRng)
        }
    }

    val frostbiteItemCount = card.attachedItems.count { it.onSummonFrostbiteStrongest }
    repeat(frostbiteItemCount) {
        val enemyCandidates = s.enemyBoard.filter { it.template.type != CardType.LANDMARK }
        val strongestEnemy = enemyCandidates
            .filter { !it.isFrostbitten }
            .maxWithOrNull(compareBy<UnitOnBoard> { it.effectivePower }.thenBy { it.health })
            ?: enemyCandidates.maxWithOrNull(compareBy<UnitOnBoard> { it.effectivePower }.thenBy { it.health })
        if (strongestEnemy != null) {
            s = CombatResolutionEngine.frostbiteUnit(
                state = s,
                unitId = strongestEnemy.instanceId,
                isEnemy = true,
                isSpell = false,
                fromAllyEffect = false,
                logs = logs
            )
            logs.add("Frost Spikes (${tmpl.name}): Đóng Băng kẻ địch mạnh nhất (${strongestEnemy.template.name})!")
        }
    }

    val drawItemCount = card.attachedItems.count { it.onSummonDrawOne }
    if (drawItemCount > 0) {
        repeat(drawItemCount) {
            s = RoundEngine.drawPlayerCard(s, activeRng)
        }
        logs.add("Philosopher's Stone (${tmpl.name}): Rút $drawItemCount lá bài!")
    }

    val goldenPanCount = card.attachedItems.count { it.onSummonRandomOneCostPoro }
    if (goldenPanCount > 0) {
        val poroPool = listOf("card_tough_poro", "card_sumpworks_mapper", "card_lonely_poro", "card_nimble_poro")
        repeat(goldenPanCount) {
            if (s.playerBoard.size < 6) {
                val chosenPoro = CardCatalog.getCard(poroPool.random(activeRng))
                s = summonPlayerUnit(
                    s,
                    RoundEngine.createHandInstance(chosenPoro, isCreated = true),
                    logs,
                    rng = activeRng
                ).first
                logs.add("Golden Pan (${tmpl.name}): Triệu hồi ${chosenPoro.name}!")
            }
        }
    }

    val manaDepositCount = card.attachedItems.count { it.refillCostManaOnSummon }
    if (manaDepositCount > 0) {
        val playedCost = maxOf(0, playedCostOverride ?: s.effectivePlayCost(card))
        val refillAmount = playedCost * manaDepositCount
        if (refillAmount > 0) {
            val manaCap = maxOf(s.playerMaxMana, s.playerMana).coerceIn(1, 10)
            s = s.copy(playerMana = minOf(manaCap, s.playerMana + refillAmount))
            logs.add("Mana Deposit (${tmpl.name}): Hồi lại $refillAmount Năng Lượng!")
        }
    }

    val icebornCount = card.attachedItems.count { it.onSummonCaptureStrongest }
    if (icebornCount > 0) {
        repeat(icebornCount) {
            if (s.playerBoard.any { it.instanceId == unitId }) {
                val strongestEnemy = s.enemyBoard
                    .filter { it.template.type != CardType.LANDMARK }
                    .maxWithOrNull(compareBy<UnitOnBoard> { it.effectivePower }.thenBy { it.health })
                if (strongestEnemy != null) {
                    s = captureUnit(
                        state = s,
                        captorId = unitId,
                        captorIsPlayer = true,
                        targetId = strongestEnemy.instanceId,
                        targetIsEnemy = true,
                        isSpell = false,
                        fromAllyEffect = false,
                        logs = logs
                    )
                }
            }
        }
    }

    return RoundEngine.syncChampionSpellsInHand(CombatEngine.advanceRngStep(s, rng)) to unitId
}

internal fun grantRandomCommonItemToStrongestAlly(
    state: CombatState,
    logs: MutableList<String>,
    rng: Random = Random.Default
): CombatState {
    val activeRng = CombatEngine.resolveRng(state, rng)
    val strongestAlly = state.playerBoard
        .filter { it.template.type != CardType.LANDMARK && it.health > 0 }
        .maxWithOrNull(compareBy<UnitOnBoard> { it.effectivePower }.thenBy { it.health }.thenBy { it.template.cost })
        ?: return state
    val commonPool = CardCatalog.commonMapItems
    if (commonPool.isEmpty()) return state
    val chosenItem = commonPool.random(activeRng)
    val updated = grantItemToUnitOnBoard(state, strongestAlly.instanceId, chosenItem, logs)
    return CombatEngine.advanceRngStep(updated, rng)
}

internal fun grantItemToUnitOnBoard(
    state: CombatState,
    unitId: String,
    item: ItemTemplate,
    logs: MutableList<String>
): CombatState {
    val target = state.playerBoard.find { it.instanceId == unitId && it.template.type != CardType.LANDMARK }
        ?: return state
    var s = state
    val addedPower = item.bonusPower + item.spiritStacks
    val addedHealth = item.bonusHealth + item.spiritStacks
    val addedKeywords = item.allGrantedKeywords
    s = s.copy(
        playerBoard = s.playerBoard.map { u ->
            if (u.instanceId == unitId) {
                val nextPower = maxOf(0, u.power + addedPower)
                val nextHealth = maxOf(1, u.health + addedHealth)
                val nextMaxHealth = maxOf(1, u.maxHealth + addedHealth)
                RoundEngine.applyPluckyPoroEmpowerment(
                    u.copy(
                        power = nextPower,
                        health = nextHealth,
                        maxHealth = nextMaxHealth,
                        keywords = u.keywords + addedKeywords,
                        impactStacks = u.impactStacks + item.impactStacks,
                        spiritStacks = u.spiritStacks + item.spiritStacks,
                        hasBarrier = u.hasBarrier || addedKeywords.contains(Keyword.BARRIER),
                        hasSpellShield = u.hasSpellShield || addedKeywords.contains(Keyword.SPELLSHIELD),
                        hasDeathless = u.hasDeathless || addedKeywords.contains(Keyword.DEATHLESS),
                        attachedItems = u.attachedItems + item
                    )
                )
            } else u
        }
    )
    if (addedKeywords.contains(Keyword.ATTUNE)) {
        s = s.copy(playerSpellMana = minOf(3, s.playerSpellMana + 1))
    }
    s = RoundEngine.refreshEvolveAndSeenKeywords(s, logs)
    logs.add("Máy Chế Tạo Hextech I: Ban ${item.name} cho ${target.template.name}!")
    return s
}

internal fun summonEnemyUnitFromPool(
    state: CombatState,
    chosen: CardTemplate,
    spendMana: Int,
    logs: MutableList<String>,
    forceEphemeral: Boolean = false,
    sacrificeTargetId: String? = null,
    suppressSkill: Boolean = false,
    removeFromHand: Boolean = false,
    rng: Random = Random.Default
): CombatState {
    var s = state
    val activeRng = CombatEngine.resolveRng(s, rng)
    if (chosen.requiresAllySacrificeOnPlay) {
        val victim = sacrificeTargetId?.let { id ->
            s.enemyBoard.find { it.instanceId == id && it.template.type != CardType.LANDMARK }
        } ?: s.enemyBoard
            .filter { it.template.type != CardType.LANDMARK && !it.template.isChampion }
            .minByOrNull { it.effectivePower + it.health }
            ?: s.enemyBoard
                .filter { it.template.type != CardType.LANDMARK }
                .minByOrNull { it.effectivePower + it.health }
        if (victim != null) {
            s = CombatResolutionEngine.removeUnit(s, victim.instanceId, isEnemy = true, logs = logs, rng = activeRng)
            logs.add("Địch hy sinh ${victim.template.name} để triệu hồi ${chosen.name}!")
        }
    }
    if (s.enemyBoard.size >= 6) return s

    val isDeadlyActive = s.mutators.any { it.id == "mut_deadly" }
    var bonusPow = if (chosen.keywords.contains(Keyword.LURK)) s.enemyLurkBonus else 0
    var bonusHp = 0
    val extraKw = mutableSetOf<Keyword>()
    if (forceEphemeral) extraKw.add(Keyword.EPHEMERAL)
    if (!isDeadlyActive && s.adventure.starRating >= 3.0f) {
        bonusPow += 1; bonusHp += 1
    }
    if (chosen.id == "card_encroaching_mist") {
        bonusPow += s.enemyMistStatBonus
        bonusHp += s.enemyMistStatBonus
    } else if (chosen.id == "card_viego") {
        bonusPow += s.enemyViegoStatBonus
        bonusHp += s.enemyViegoStatBonus
    }
    when (RoundEngine.canonicalEnemyPowerKey(s.encounterNode.enemyPowerTitle)) {
        "VOLATILE_MUNITIONS" -> extraKw.add(Keyword.IMPACT)
        "UNSEEN_PATH" -> if (chosen.keywords.contains(Keyword.ELUSIVE)) bonusPow += 1
        "GLORIOUS_EVOLUTION" -> {
            bonusPow += 1; bonusHp += 1
            val availableKw = Keyword.sharablePool.filterNot { it in chosen.keywords }
            extraKw.add((availableKw.ifEmpty { Keyword.sharablePool }).random(activeRng))
        }
        "BLAZING_DAWN" -> {
            bonusPow += 1; bonusHp += 1
        }
    }

    val isMatchLeveledChamp = chosen.isChampion && s.leveledUpEnemyChampionIds.contains(chosen.id)
    if (isMatchLeveledChamp) {
        when (chosen.id) {
            "card_tryndamere" -> extraKw.addAll(listOf(Keyword.OVERWHELM, Keyword.TOUGH, Keyword.FEARSOME))
            "card_nasus" -> extraKw.add(Keyword.SPELLSHIELD)
        }
    }

    var finalPow = chosen.basePower + bonusPow
    var finalHp = chosen.baseHealth + bonusHp
    if (isDeadlyActive && chosen.type != CardType.LANDMARK) {
        val deadlyPow = (finalPow + 1) / 2
        val deadlyHp = (finalHp + 1) / 2
        finalPow += deadlyPow
        finalHp += deadlyHp
    }
    if (isMatchLeveledChamp) {
        finalPow += chosen.levelUpPowerBonus
        finalHp += chosen.levelUpHealthBonus
    }

    if (chosen.id == "card_tham_minh_ho_ve" &&
        (s.enemyAllyDiedThisRound || s.enemyUnitsDiedThisRound.isNotEmpty())
    ) {
        extraKw.add(Keyword.LIFESTEAL)
        extraKw.add(Keyword.TOUGH)
        logs.add("Thậm Minh Hộ Vệ của địch nhận Hút Máu và Kiên Cường!")
    }

    val combinedKeywords = chosen.keywords + extraKw
    val stygianNightfallBuff = if (chosen.id == "card_stygian_onlooker" && s.enemyCardsPlayedThisRound > 1) 2 else 0
    if (stygianNightfallBuff > 0) {
        finalPow += stygianNightfallBuff
        logs.add("Chạng Vạng: Điểu Styx của địch nhận +2|+0 trong vòng này!")
    }
    val shepherdCount = if (chosen.type != CardType.LANDMARK && combinedKeywords.contains(Keyword.EPHEMERAL)) {
        s.enemyBoard.count { it.template.id == "card_soul_shepherd" && !it.isSilenced }
    } else 0
    if (shepherdCount > 0) {
        finalPow += shepherdCount
        finalHp += shepherdCount
        logs.add("Kẻ Dẫn Dắt Linh Hồn của địch ban +$shepherdCount|+$shepherdCount cho ${chosen.name}!")
    }

    val unitId = "eu_${CombatEngine.generateId()}"
    val enemyUnit = UnitOnBoard(
        instanceId = unitId,
        template = chosen,
        ownerIsPlayer = false,
        power = finalPow,
        health = finalHp,
        maxHealth = finalHp,
        keywords = combinedKeywords,
        impactStacks = chosen.impactStacks + (if (extraKw.contains(Keyword.IMPACT)) 1 else 0),
        hasBarrier = combinedKeywords.contains(Keyword.BARRIER),
        hasSpellShield = combinedKeywords.contains(Keyword.SPELLSHIELD),
        hasDeathless = combinedKeywords.contains(Keyword.DEATHLESS),
        isLeveledUp = isMatchLeveledChamp,
        levelProgress = if (isMatchLeveledChamp && chosen.id == "card_viego") 20 else 0
    )
    logs.add("Địch triệu hồi ${chosen.name} (${enemyUnit.power}|${enemyUnit.health}).")
    val nextTempPow = if (stygianNightfallBuff > 0) {
        s.roundTempPowerBuffs + (unitId to ((s.roundTempPowerBuffs[unitId] ?: 0) + stygianNightfallBuff))
    } else s.roundTempPowerBuffs
    s = s.copy(
        enemyMana = maxOf(0, s.enemyMana - spendMana),
        enemyHand = if (removeFromHand) removeFirstTemplate(s.enemyHand, chosen.id) else s.enemyHand,
        enemyBoard = s.enemyBoard + enemyUnit,
        roundTempPowerBuffs = nextTempPow
    )

    if (shepherdCount > 0) {
        repeat(shepherdCount) {
            s = grantEnemyRoyalStrengthIfEligible(s, unitId, logs)
        }
    }

    if (chosen.type != CardType.LANDMARK) {
        val vanguardIds = s.enemyBoard
            .filter { it.instanceId != unitId && it.template.id == "card_vanguard_defender" && !it.isSilenced }
            .map { it.instanceId }
        if (vanguardIds.isNotEmpty()) {
            s = s.copy(enemyBoard = s.enemyBoard.map { u ->
                if (u.instanceId in vanguardIds) {
                    u.copy(power = u.power + 1, health = u.health + 1, maxHealth = u.maxHealth + 1)
                } else u
            })
            logs.add("Binh Tiên Phong của địch nhận +1|+1 khi đồng minh được triệu hồi!")
            vanguardIds.forEach { defId ->
                s = grantEnemyRoyalStrengthIfEligible(s, defId, logs)
            }
        }
    }

    s = grantFleetfeatherChallengerOnSummon(s, newlySummonedId = enemyUnit.instanceId, forPlayer = false)

    when (chosen.id) {
        "card_laurent_bladekeeper" -> {
            val ally = s.enemyBoard
                .filter { it.instanceId != enemyUnit.instanceId && it.template.type != CardType.LANDMARK }
                .maxByOrNull { it.effectivePower }
            if (ally != null) {
                s = s.copy(enemyBoard = s.enemyBoard.map { u ->
                    if (u.instanceId == ally.instanceId) {
                        u.copy(power = u.power + 2, health = u.health + 2, maxHealth = u.maxHealth + 2)
                    } else u
                })
                logs.add("Người Giữ Gươm Laurent ban +2|+2 cho ${ally.template.name}!")
                s = grantEnemyRoyalStrengthIfEligible(s, ally.instanceId, logs)
            }
        }
        "card_tiana_crownguard" -> {
            s = s.copy(enemyBoard = s.enemyBoard.map { u ->
                u.copy(keywords = u.keywords + Keyword.TOUGH)
            })
            logs.add("Tiana ban Kiên Cường cho cả đội địch!")
        }
        "card_fading_icon" -> {
            if (s.enemyBoard.size < 6) {
                s = summonEnemyUnitFromPool(s, CardCatalog.getCard("card_spiderling"), spendMana = 0, logs = logs, rng = activeRng)
            }
        }
        "card_camavoran_soldier", "card_invasive_hydravine" -> {
            if (s.enemyBoard.size < 6) {
                s = summonEnemyUnitFromPool(s, CardCatalog.getCard("card_encroaching_mist"), spendMana = 0, logs = logs, rng = activeRng)
            }
        }
        "card_encroaching_mist" -> {
            s = applyEncroachingMistSummonBuff(s, forPlayer = false, logs = logs)
        }
        "card_frenzied_skitterer" -> {
            val spiderAllyIds = s.enemyBoard
                .filter { it.instanceId != enemyUnit.instanceId && it.template.id in spiderCardIds }
                .map { it.instanceId }
            if (spiderAllyIds.isNotEmpty()) {
                s = s.copy(enemyBoard = s.enemyBoard.map { u ->
                    if (u.instanceId in spiderAllyIds) u.copy(power = u.power + 1) else u
                })
                spiderAllyIds.forEach { spId ->
                    s = grantEnemyRoyalStrengthIfEligible(s, spId, logs)
                }
            }
            if (s.playerBoard.any { it.template.type != CardType.LANDMARK && it.power > 0 }) {
                val nextPow = s.roundTempPowerBuffs.toMutableMap()
                s = s.copy(
                    playerBoard = s.playerBoard.map { opp ->
                        if (opp.template.type != CardType.LANDMARK && opp.power > 0) {
                            val drop = minOf(1, opp.power)
                            nextPow[opp.instanceId] = (nextPow[opp.instanceId] ?: 0) - drop
                            opp.copy(power = opp.power - drop)
                        } else opp
                    },
                    roundTempPowerBuffs = nextPow
                )
            }
            logs.add("Nhện Điên Cuồng của địch ban +1|+0 cho Nhện đồng minh và giảm -1|-0 quân bạn trong vòng này!")
        }
        "card_skittering_recluse" -> {
            if (!suppressSkill) {
                s = queueSkillToStack(
                    state = s,
                    skillCard = CardCatalog.getCard("skill_skittering_recluse"),
                    sourceIsPlayer = false,
                    logs = logs
                )
            }
        }
        "card_evershade_stalker" -> {
            if (s.enemyCardsPlayedThisRound > 1 && s.enemyBoard.size < 6) {
                s = summonEnemyUnitFromPool(
                    state = s,
                    chosen = CardCatalog.getCard("card_skittering_recluse"),
                    spendMana = 0,
                    logs = logs,
                    forceEphemeral = true,
                    suppressSkill = true,
                    rng = activeRng
                )
                logs.add("Chạng Vạng: Bóng Đêm Bao Trùm triệu hồi 1 Quái Thú Chết Chóc Cảm Tử!")
            }
        }
        "card_linh_moi_tot_bung" -> {
            var gaveBarrier = false
            s = s.copy(enemyBoard = s.enemyBoard.map { u ->
                if (u.template.type != CardType.LANDMARK && u.equippedGear != null) {
                    gaveBarrier = true
                    u.copy(hasBarrier = true)
                } else u
            })
            if (gaveBarrier) {
                logs.add("Lính Mới Tốt Bụng của địch trao Lá Chắn cho quân Đã Trang Bị!")
            }
        }
        "card_tam_phap_ky_di" -> {
            val allyIds = s.enemyBoard
                .filter { it.instanceId != enemyUnit.instanceId && it.template.type != CardType.LANDMARK }
                .map { it.instanceId }
            allyIds.forEach { allyId ->
                s = applySpirit(s, allyId, isEnemy = true, stacks = 1, logs = logs)
            }
        }
    }

    if (s.championId == "champ_tryndamere" &&
        s.starLevel >= 4 &&
        chosen.type != CardType.LANDMARK &&
        !s.enemySummonedThisRound &&
        s.enemyBoard.any { it.instanceId == enemyUnit.instanceId }
    ) {
        s = s.copy(enemySummonedThisRound = true)
        s = CombatResolutionEngine.frostbiteUnit(s, enemyUnit.instanceId, isEnemy = true, isSpell = false, fromAllyEffect = false, logs = logs)
        logs.add("Địa Hình Hiểm Trở (Tryndamere 4★): Đóng Băng ${chosen.name}!")
    }
    return CombatEngine.advanceRngStep(s, rng)
}

internal fun summonEphemeralCopy11(
    state: CombatState,
    targetUnitId: String,
    forPlayer: Boolean,
    logs: MutableList<String>,
    rng: Random = Random.Default
): CombatState {
    var s = state
    val activeRng = CombatEngine.resolveRng(s, rng)
    val board = if (forPlayer) s.playerBoard else s.enemyBoard
    if (board.size >= 6) return s
    val target = board.find { it.instanceId == targetUnitId && it.template.type != CardType.LANDMARK } ?: return s
    val tmpl = target.template
    val copyKeywords = tmpl.keywords + Keyword.EPHEMERAL

    var pow = 1
    var hp = 1
    val shepherdCount = board.count { it.template.id == "card_soul_shepherd" && !it.isSilenced }
    if (shepherdCount > 0) {
        pow += shepherdCount
        hp += shepherdCount
    }

    val copyId = if (forPlayer) "u_${CombatEngine.generateId()}" else "eu_${CombatEngine.generateId()}"
    val rawUnit = UnitOnBoard(
        instanceId = copyId,
        template = tmpl,
        ownerIsPlayer = forPlayer,
        power = pow,
        health = hp,
        maxHealth = hp,
        keywords = copyKeywords,
        impactStacks = tmpl.impactStacks,
        spiritStacks = tmpl.spiritStacks,
        hasBarrier = copyKeywords.contains(Keyword.BARRIER),
        hasSpellShield = copyKeywords.contains(Keyword.SPELLSHIELD),
        hasDeathless = copyKeywords.contains(Keyword.DEATHLESS),
        isLeveledUp = target.isLeveledUp,
        levelProgress = if (target.isLeveledUp && tmpl.id == "card_viego") 20 else 0
    )

    s = if (forPlayer) {
        val unit = RoundEngine.applyPluckyPoroEmpowerment(PowerResolver.applyPlayerBoardAuras(rawUnit, s))
        val updatedBoard = PowerResolver.shareKeywordsOnSummon(s, unit)
        val newSeen = s.playerUniqueKeywordsSeen + unit.keywords.filter { it.isSharablePositive }
        s.copy(playerBoard = updatedBoard + unit, playerUniqueKeywordsSeen = newSeen)
    } else {
        s.copy(enemyBoard = s.enemyBoard + rawUnit)
    }
    logs.add("Triệu hồi bản sao Cảm Tử 1|1 của ${tmpl.name} (${pow}|${hp})!")

    if (!forPlayer && shepherdCount > 0) {
        repeat(shepherdCount) {
            s = grantEnemyRoyalStrengthIfEligible(s, copyId, logs)
        }
    }

    val liveBoard = if (forPlayer) s.playerBoard else s.enemyBoard
    val vanguardIds = liveBoard
        .filter { it.instanceId != copyId && it.template.id == "card_vanguard_defender" && !it.isSilenced }
        .map { it.instanceId }
    if (vanguardIds.isNotEmpty()) {
        val updatedVanguardBoard = liveBoard.map { u ->
            if (u.instanceId in vanguardIds) u.copy(power = u.power + 1, health = u.health + 1, maxHealth = u.maxHealth + 1) else u
        }
        s = if (forPlayer) s.copy(playerBoard = updatedVanguardBoard) else s.copy(enemyBoard = updatedVanguardBoard)
        if (!forPlayer) {
            vanguardIds.forEach { defId -> s = grantEnemyRoyalStrengthIfEligible(s, defId, logs) }
        }
    }

    s = grantFleetfeatherChallengerOnSummon(s, newlySummonedId = copyId, forPlayer = forPlayer)

    when (tmpl.id) {
        "card_laurent_bladekeeper" -> {
            val curBoard = if (forPlayer) s.playerBoard else s.enemyBoard
            val ally = curBoard
                .filter { it.instanceId != copyId && it.template.type != CardType.LANDMARK }
                .maxByOrNull { it.effectivePower }
            if (ally != null) {
                val nextBoard = curBoard.map { u ->
                    if (u.instanceId == ally.instanceId) u.copy(power = u.power + 2, health = u.health + 2, maxHealth = u.maxHealth + 2) else u
                }
                s = if (forPlayer) s.copy(playerBoard = nextBoard) else s.copy(enemyBoard = nextBoard)
                logs.add("Người Giữ Gươm Laurent ban +2|+2 cho ${ally.template.name}!")
                if (!forPlayer) s = grantEnemyRoyalStrengthIfEligible(s, ally.instanceId, logs)
            }
        }
        "card_tiana_crownguard" -> {
            val curBoard = if (forPlayer) s.playerBoard else s.enemyBoard
            val nextBoard = curBoard.map { u -> u.copy(keywords = u.keywords + Keyword.TOUGH) }
            s = if (forPlayer) s.copy(playerBoard = nextBoard) else s.copy(enemyBoard = nextBoard)
        }
        "card_fading_icon" -> {
            val spiderTmpl = CardCatalog.getCard("card_spiderling")
            if (forPlayer && s.playerBoard.size < 6) {
                s = summonPlayerUnit(s, RoundEngine.createHandInstance(spiderTmpl), logs, rng = activeRng).first
            } else if (!forPlayer && s.enemyBoard.size < 6) {
                s = summonEnemyUnitFromPool(s, spiderTmpl, spendMana = 0, logs = logs, rng = activeRng)
            }
        }
        "card_camavoran_soldier", "card_invasive_hydravine" -> {
            val mistTmpl = CardCatalog.getCard("card_encroaching_mist")
            if (forPlayer && s.playerBoard.size < 6) {
                s = summonPlayerUnit(s, RoundEngine.createHandInstance(mistTmpl), logs, rng = activeRng).first
            } else if (!forPlayer && s.enemyBoard.size < 6) {
                s = summonEnemyUnitFromPool(s, mistTmpl, spendMana = 0, logs = logs, rng = activeRng)
            }
        }
        "card_encroaching_mist" -> {
            s = applyEncroachingMistSummonBuff(s, forPlayer = forPlayer, logs = logs)
        }
        "card_frenzied_skitterer" -> {
            val curBoard = if (forPlayer) s.playerBoard else s.enemyBoard
            val spiderIds = curBoard.filter { it.instanceId != copyId && it.template.id in spiderCardIds }.map { it.instanceId }
            if (spiderIds.isNotEmpty()) {
                val nextBoard = curBoard.map { u -> if (u.instanceId in spiderIds) u.copy(power = u.power + 1) else u }
                s = if (forPlayer) s.copy(playerBoard = nextBoard) else s.copy(enemyBoard = nextBoard)
                if (!forPlayer) spiderIds.forEach { spId -> s = grantEnemyRoyalStrengthIfEligible(s, spId, logs) }
            }
            val oppBoard = if (forPlayer) s.enemyBoard else s.playerBoard
            if (oppBoard.any { it.template.type != CardType.LANDMARK && it.power > 0 }) {
                val nextPow = s.roundTempPowerBuffs.toMutableMap()
                val nextOpp = oppBoard.map { opp ->
                    if (opp.template.type != CardType.LANDMARK && opp.power > 0) {
                        val drop = minOf(1, opp.power)
                        nextPow[opp.instanceId] = (nextPow[opp.instanceId] ?: 0) - drop
                        opp.copy(power = opp.power - drop)
                    } else opp
                }
                s = if (forPlayer) s.copy(enemyBoard = nextOpp, roundTempPowerBuffs = nextPow) else s.copy(playerBoard = nextOpp, roundTempPowerBuffs = nextPow)
            }
        }
        "card_skittering_recluse" -> {
            s = queueSkillToStack(
                state = s,
                skillCard = CardCatalog.getCard("skill_skittering_recluse"),
                sourceIsPlayer = forPlayer,
                logs = logs
            )
        }
    }

    if (forPlayer) {
        s = PowerResolver.onPostAllySummonEffects(s, copyId, rawUnit, isAllyUnit = true, logs = logs)
        s = RoundEngine.refreshEvolveAndSeenKeywords(s, logs)
    }
    return CombatEngine.advanceRngStep(s, rng)
}

internal fun grantFleetfeatherChallengerOnSummon(
    state: CombatState,
    newlySummonedId: String,
    forPlayer: Boolean
): CombatState {
    val board = if (forPlayer) state.playerBoard else state.enemyBoard
    var changed = false
    val updated = board.map { u ->
        if (u.instanceId != newlySummonedId &&
            u.template.id == "card_fleetfeather_tracker" &&
            !u.isSilenced &&
            !u.keywords.contains(Keyword.CHALLENGER)
        ) {
            changed = true
            u.copy(keywords = u.keywords + Keyword.CHALLENGER)
        } else u
    }
    if (!changed) return state
    return if (forPlayer) state.copy(playerBoard = updated) else state.copy(enemyBoard = updated)
}

internal fun applyEncroachingMistSummonBuff(
    state: CombatState,
    forPlayer: Boolean,
    logs: MutableList<String>
): CombatState {
    return if (forPlayer) {
        val nextMistBonus = state.playerMistStatBonus + 1
        val nextViegoBonus = state.playerViegoStatBonus + 1
        val updated = state.playerBoard.map { u ->
            if (u.template.id == "card_encroaching_mist" || u.template.id == "card_viego") {
                u.copy(power = u.power + 1, health = u.health + 1, maxHealth = u.maxHealth + 1)
            } else u
        }
        logs.add("Màn Sương Xâm Chiếm ban +1|+1 cho Viego và mọi Màn Sương Xâm Chiếm ở mọi nơi!")
        state.copy(
            playerMistStatBonus = nextMistBonus,
            playerViegoStatBonus = nextViegoBonus,
            playerBoard = updated
        )
    } else {
        val nextMistBonus = state.enemyMistStatBonus + 1
        val nextViegoBonus = state.enemyViegoStatBonus + 1
        val updated = state.enemyBoard.map { u ->
            if (u.template.id == "card_encroaching_mist" || u.template.id == "card_viego") {
                u.copy(power = u.power + 1, health = u.health + 1, maxHealth = u.maxHealth + 1)
            } else u
        }
        logs.add("Màn Sương Xâm Chiếm ban +1|+1 cho Viego và mọi Màn Sương Xâm Chiếm của địch ở mọi nơi!")
        state.copy(
            enemyMistStatBonus = nextMistBonus,
            enemyViegoStatBonus = nextViegoBonus,
            enemyBoard = updated
        )
    }
}

internal fun removeFirstTemplate(hand: List<CardTemplate>, cardId: String): List<CardTemplate> {
    val idx = hand.indexOfFirst { it.id == cardId }
    if (idx < 0) return hand
    return hand.toMutableList().apply { removeAt(idx) }
}

internal fun queueSkillToStack(
    state: CombatState,
    skillCard: CardTemplate,
    sourceIsPlayer: Boolean,
    targetUnitId: String? = null,
    bonusDmg: Int = 0,
    logs: MutableList<String> = mutableListOf()
): CombatState {
    val entry = SpellStackEntry(
        id = "st_${CombatEngine.generateId()}",
        sourceIsPlayer = sourceIsPlayer,
        card = skillCard,
        targetUnitId = targetUnitId,
        damageBonus = bonusDmg
    )
    var s = state
    if (sourceIsPlayer) {
        s = ChampionLevelUpEngine.onPlayerSkillOrElementalPlayed(s, logs, skillCard.name)
    }
    val nextPhase = if (s.phase == CombatPhase.MAIN_ACTION_PHASE) CombatPhase.SPELL_STACK_PHASE else s.phase
    val nextPriority = if (sourceIsPlayer) PriorityHolder.ENEMY else PriorityHolder.PLAYER
    logs.add("Kỹ Năng ${skillCard.name} vào hàng chờ phản hồi.")
    return s.copy(
        spellStack = s.spellStack + entry,
        phase = nextPhase,
        lastStackCaster = if (sourceIsPlayer) PriorityHolder.PLAYER else PriorityHolder.ENEMY,
        consecutivePasses = 0,
        priorityHolder = nextPriority,
        playerSpellsAndSkillsThisRound = if (sourceIsPlayer) s.playerSpellsAndSkillsThisRound + 1 else s.playerSpellsAndSkillsThisRound,
        combatLog = logs.takeLast(16)
    )
}

internal fun completeCountdownLandmark(
    state: CombatState,
    landmark: UnitOnBoard,
    logs: MutableList<String>,
    rng: Random = Random.Default
): CombatState {
    var s = state
    val activeRng = CombatEngine.resolveRng(s, rng)
    when (landmark.template.id) {
        "card_buried_sun_disc" -> {
            val leveledShurimaIds = mutableListOf<String>()
            s = s.copy(playerBoard = s.playerBoard.map { u ->
                if (u.template.isChampion && u.template.region == Region.SHURIMA && !u.isSilenced) {
                    if (!u.isLeveledUp) {
                        leveledShurimaIds.add(u.template.id)
                        ChampionLevelUpEngine.upgradeChampionUnitToLv2(u)
                    } else {
                        u.copy(power = u.power + 1, health = u.health + 1, maxHealth = u.maxHealth + 1)
                    }
                } else u
            })
            if (leveledShurimaIds.isNotEmpty()) {
                s = ChampionLevelUpEngine.registerLeveledUpChampionsAndSyncBoard(s, leveledShurimaIds, isPlayer = true)
                s = ChampionLevelUpEngine.applyPlayerLevelUpRelicsAndPowers(s, leveledShurimaIds, logs)
            }
            logs.add("Đĩa Mặt Trời Chôn Vùi khôi phục! Thăng Cấp các Tướng Shurima!")
        }
        "card_hibernating_rockbear" -> {
            if (s.playerBoard.size < 6) {
                s = summonPlayerUnit(s, RoundEngine.createHandInstance(CardCatalog.getCard("card_grumpy_rockbear")), logs, rng = activeRng).first
            }
            logs.add("Gấu Đá Ngủ Đông thức giấc thành Gấu Đá Khổng Lồ (5|4)!")
        }
        "card_ancient_preparations" -> {
            s = RoundEngine.drawPlayerCard(s, activeRng)
            logs.add("Chuẩn Bị Cổ Xưa hoàn tất Đếm Ngược: Rút 1 lá!")
        }
        else -> {
            s = s.copy(playerSpellMana = minOf(3, s.playerSpellMana + 2))
            repeat(2) { s = RoundEngine.drawPlayerCard(s, activeRng) }
            logs.add("${landmark.template.name} hoàn tất Đếm Ngược: Rút 2 lá & +2 Năng Lượng Phép!")
        }
    }
    return CombatEngine.advanceRngStep(s, rng)
}

internal fun detachEquipmentFromUnit(unit: UnitOnBoard): Pair<UnitOnBoard, CardTemplate?> {
    val gear = unit.equippedGear ?: return unit to null
    val retainKeywords = buildSet {
        addAll(unit.template.keywords)
        unit.attachedItems.flatMap { it.allGrantedKeywords }.forEach { add(it) }
        unit.supportKeyword?.let { add(it) }
        if (unit.isSilenced) add(Keyword.SILENCE)
    }
    val strippedKeywords = (unit.keywords - gear.keywords) + (unit.keywords.intersect(retainKeywords))
    val forgeBonus = unit.equippedGearForgeBonus
    val cleanMaxHp = maxOf(1, unit.maxHealth - (gear.baseHealth + forgeBonus))
    val detached = unit.copy(
        power = maxOf(0, unit.power - (gear.basePower + forgeBonus)),
        maxHealth = cleanMaxHp,
        health = minOf(cleanMaxHp, maxOf(1, unit.health)),
        keywords = strippedKeywords,
        impactStacks = maxOf(0, unit.impactStacks - gear.impactStacks),
        equippedGear = null,
        equippedGearName = null,
        equippedGearForgeBonus = 0,
        isAttachBond = false
    )
    return detached to gear
}

internal fun returnEquipmentToHand(
    state: CombatState,
    gear: CardTemplate?,
    toPlayer: Boolean,
    logs: MutableList<String>
): CombatState {
    if (gear == null) return state
    return if (toPlayer) {
        if (state.playerHand.size >= 10) state
        else {
            logs.add("Trang bị ${gear.name} trở về tay.")
            state.copy(playerHand = state.playerHand + RoundEngine.createHandInstance(gear, isFleeting = false, isCreated = false))
        }
    } else {
        if (state.enemyHand.size >= 10) state
        else {
            logs.add("Trang bị ${gear.name} của địch trở về tay.")
            state.copy(enemyHand = state.enemyHand + gear)
        }
    }
}

internal fun triggerFatedOnTarget(
    state: CombatState,
    targetUnitId: String,
    sourceIsPlayer: Boolean,
    logs: MutableList<String>
): CombatState {
    val board = if (sourceIsPlayer) state.playerBoard else state.enemyBoard
    var triggered = false
    val updated = board.map { u ->
        if (u.instanceId == targetUnitId && !u.isSilenced && u.keywords.contains(Keyword.FATED) && !u.fatedUsedThisRound) {
            triggered = true
            logs.add("${u.template.name} kích hoạt Định Mệnh (+1|+1)!")
            u.copy(
                power = u.power + 1,
                health = u.health + 1,
                maxHealth = u.maxHealth + 1,
                fatedUsedThisRound = true
            )
        } else u
    }
    if (!triggered) return state
    return if (sourceIsPlayer) state.copy(playerBoard = updated) else state.copy(enemyBoard = updated)
}

internal fun resolveHandShuffleChoice(
    state: CombatState,
    chosenHandInstanceId: String,
    rng: Random = Random.Default
): CombatState {
    val pending = state.pendingHandShuffleChoice ?: return state
    val chosenCard = state.playerHand.find { it.instanceId == chosenHandInstanceId } ?: return state
    val activeRng = CombatEngine.resolveRng(state, rng)
    val logs = state.combatLog.toMutableList()

    val remainingHand = state.playerHand.filterNot { it.instanceId == chosenHandInstanceId }
    val cardToShuffle = if (chosenCard.transformedFromCard != null) {
        chosenCard.transformedFromCard.copy(
            instanceId = chosenCard.instanceId,
            isFleeting = chosenCard.isFleeting
        )
    } else {
        chosenCard
    }
    val updatedPile = state.playerDrawPile.toMutableList()
    val insertIdx = if (updatedPile.isEmpty()) 0 else activeRng.nextInt(updatedPile.size + 1)
    updatedPile.add(insertIdx, cardToShuffle)
    logs.add("${pending.sourceSpellName}: Thổi Bay — tráo ${cardToShuffle.template.name} từ tay vào bộ bài.")

    var s = state.copy(
        playerHand = remainingHand,
        playerDrawPile = updatedPile,
        pendingHandShuffleChoice = null
    )

    val unitIndices = updatedPile.mapIndexedNotNull { idx, c ->
        if (c.template.type == CardType.UNIT || c.template.type == CardType.CHAMPION) idx else null
    }

    if (unitIndices.isNotEmpty()) {
        val chosenPileIdx = unitIndices[activeRng.nextInt(unitIndices.size)]
        val drawnUnitCard = updatedPile.removeAt(chosenPileIdx)
        s = s.copy(playerDrawPile = updatedPile)
        if (s.playerBoard.size < 6) {
            val (summonedState, _) = summonPlayerUnit(s, drawnUnitCard, logs, rng = activeRng)
            s = summonedState
            logs.add("${pending.sourceSpellName}: Rút ngẫu nhiên bài quân ${drawnUnitCard.template.name} từ bộ bài triệu hồi lên sân!")
        } else {
            logs.add("${pending.sourceSpellName}: Hàng chờ đã đầy (6/6), ${drawnUnitCard.template.name} bị thiêu rụi!")
        }
    } else {
        logs.add("${pending.sourceSpellName}: Bộ bài không có bài quân nào để rút lên sân!")
    }

    if (s.championId == "champ_tryndamere" && s.starLevel >= 6 && !s.playerHasAttackToken) {
        s = RoundEngine.grantPlayerAttackToken(s, logs, "Hiệp Ước Huyết Thống")
        logs.add("Hiệp Ước Huyết Thống (Tryndamere 6★): Nhận lượt tiến công!")
    }

    s = ChampionLevelUpEngine.checkChampionLevelUps(s, logs)
    s = RoundEngine.syncChampionSpellsInHand(s)
    return CombatResolutionEngine.checkGameOver(CombatEngine.advanceRngStep(s.copy(combatLog = logs.takeLast(16)), rng))
}

internal fun equipGearTemplateOnUnit(
    state: CombatState,
    unitId: String,
    gearTemplate: CardTemplate,
    isPlayer: Boolean,
    isAttachBond: Boolean = false,
    extraStatBonus: Int = 0,
    logs: MutableList<String>
): CombatState {
    var s = state
    val board = if (isPlayer) s.playerBoard else s.enemyBoard
    val host = board.find { it.instanceId == unitId && it.template.type != CardType.LANDMARK } ?: return s
    val (_, previousGear) = detachEquipmentFromUnit(host)
    if (previousGear != null) {
        s = returnEquipmentToHand(s, previousGear, toPlayer = isPlayer, logs = logs)
    }
    val curBoard = if (isPlayer) s.playerBoard else s.enemyBoard
    val updatedBoard = curBoard.map { u ->
        if (u.instanceId == unitId) {
            val (baseUnit, _) = detachEquipmentFromUnit(u)
            val powGain = gearTemplate.basePower + extraStatBonus
            val hpGain = gearTemplate.baseHealth + extraStatBonus
            val raw = baseUnit.copy(
                power = maxOf(0, baseUnit.power + powGain),
                health = maxOf(1, baseUnit.health + hpGain),
                maxHealth = maxOf(1, baseUnit.maxHealth + hpGain),
                keywords = baseUnit.keywords + gearTemplate.keywords,
                impactStacks = baseUnit.impactStacks + gearTemplate.impactStacks,
                hasBarrier = baseUnit.hasBarrier || gearTemplate.keywords.contains(Keyword.BARRIER),
                hasSpellShield = baseUnit.hasSpellShield || gearTemplate.keywords.contains(Keyword.SPELLSHIELD),
                hasDeathless = baseUnit.hasDeathless || gearTemplate.keywords.contains(Keyword.DEATHLESS),
                equippedGear = gearTemplate,
                equippedGearName = gearTemplate.name,
                equippedGearForgeBonus = 0,
                isAttachBond = isAttachBond
            )
            if (isPlayer) RoundEngine.applyPluckyPoroEmpowerment(raw) else raw
        } else u
    }
    s = if (isPlayer) s.copy(playerBoard = updatedBoard) else s.copy(enemyBoard = updatedBoard)
    if (isPlayer) {
        s = RoundEngine.refreshEvolveAndSeenKeywords(s, logs)
    }
    return s
}

internal fun forgeUnit(
    state: CombatState,
    unitId: String,
    isPlayer: Boolean,
    logs: MutableList<String>
): CombatState {
    val board = if (isPlayer) state.playerBoard else state.enemyBoard
    val target = board.find { it.instanceId == unitId && it.template.type != CardType.LANDMARK } ?: return state
    return if (target.equippedGear != null) {
        val updatedBoard = board.map { u ->
            if (u.instanceId == unitId) {
                val raw = u.copy(
                    power = u.power + 1,
                    health = u.health + 1,
                    maxHealth = u.maxHealth + 1,
                    equippedGearForgeBonus = u.equippedGearForgeBonus + 1
                )
                if (isPlayer) RoundEngine.applyPluckyPoroEmpowerment(raw) else raw
            } else u
        }
        logs.add("Tôi Luyện: ${target.template.name} (cùng ${target.equippedGear.name}) nhận +1|+1!")
        if (isPlayer) state.copy(playerBoard = updatedBoard) else state.copy(enemyBoard = updatedBoard)
    } else {
        val instrument = CardCatalog.getCard("card_forged_instrument")
        val next = equipGearTemplateOnUnit(
            state = state,
            unitId = unitId,
            gearTemplate = instrument,
            isPlayer = isPlayer,
            isAttachBond = false,
            logs = logs
        )
        logs.add("Tôi Luyện: Trang bị ${instrument.name} (+1|+1) cho ${target.template.name}!")
        next
    }
}

internal fun improviseUnit(
    state: CombatState,
    unitId: String,
    isPlayer: Boolean,
    logs: MutableList<String>,
    rng: Random = Random.Default
): CombatState {
    val board = if (isPlayer) state.playerBoard else state.enemyBoard
    val target = board.find { it.instanceId == unitId && it.template.type != CardType.LANDMARK } ?: return state
    val activeRng = CombatEngine.resolveRng(state, rng)
    val weaponId = CardCatalog.improvisedWeaponIds.random(activeRng)
    val weapon = CardCatalog.getCard(weaponId)
    val next = equipGearTemplateOnUnit(
        state = state,
        unitId = unitId,
        gearTemplate = weapon,
        isPlayer = isPlayer,
        isAttachBond = false,
        logs = logs
    )
    logs.add("Tự Chế: Trang bị ${weapon.name} cho ${target.template.name}!")
    return CombatEngine.advanceRngStep(next, rng)
}

internal fun triggerReforge(
    state: CombatState,
    isPlayer: Boolean,
    logs: MutableList<String>,
    rng: Random = Random.Default
): CombatState {
    val activeRng = CombatEngine.resolveRng(state, rng)
    val currentFrags = if (isPlayer) state.playerReforgeFragments else state.enemyReforgeFragments
    val missing = listOf(1, 2, 3).filter { it !in currentFrags }.ifEmpty { listOf(1, 2, 3) }
    val pickedId = missing.random(activeRng)
    val nextFrags = currentFrags + pickedId
    var s = state

    if (nextFrags.size >= 3) {
        val bladeTmpl = CardCatalog.getCard("card_blade_of_the_exile")
        s = if (isPlayer) {
            val nextHand = if (s.playerHand.size < 10) {
                s.playerHand + RoundEngine.createHandInstance(bladeTmpl, isCreated = true)
            } else s.playerHand
            s.copy(playerReforgeFragments = emptySet(), playerHand = nextHand)
        } else {
            val nextHand = if (s.enemyHand.size < 10) s.enemyHand + bladeTmpl else s.enemyHand
            s.copy(enemyReforgeFragments = emptySet(), enemyHand = nextHand)
        }
        logs.add("Rèn Lại hoàn tất 3 mảnh — Tạo ${bladeTmpl.name} trên tay!")
    } else {
        val fragCardId = CardCatalog.reforgeFragmentIds.getValue(pickedId)
        val fragTmpl = CardCatalog.getCard(fragCardId)
        s = if (isPlayer) {
            val nextHand = if (s.playerHand.size < 10) {
                s.playerHand + RoundEngine.createHandInstance(fragTmpl, isCreated = true)
            } else s.playerHand
            s.copy(playerReforgeFragments = nextFrags, playerHand = nextHand)
        } else {
            val nextHand = if (s.enemyHand.size < 10) s.enemyHand + fragTmpl else s.enemyHand
            s.copy(enemyReforgeFragments = nextFrags, enemyHand = nextHand)
        }
        logs.add("Rèn Lại: Nhận ${fragTmpl.name} (${nextFrags.size}/3 mảnh)!")
    }
    return CombatEngine.advanceRngStep(s, rng)
}

internal fun attachCardToUnit(
    state: CombatState,
    attachTemplate: CardTemplate,
    hostId: String,
    hostIsPlayer: Boolean,
    logs: MutableList<String>
): CombatState {
    var s = triggerFatedOnTarget(state, hostId, sourceIsPlayer = hostIsPlayer, logs = logs)
    s = equipGearTemplateOnUnit(
        state = s,
        unitId = hostId,
        gearTemplate = attachTemplate,
        isPlayer = hostIsPlayer,
        isAttachBond = true,
        logs = logs
    )
    val hostName = (if (hostIsPlayer) s.playerBoard else s.enemyBoard).find { it.instanceId == hostId }?.template?.name ?: ""
    if (hostName.isNotEmpty()) {
        logs.add("Quấn Quýt: Gắn ${attachTemplate.name} lên $hostName!")
    }
    return s
}

internal fun summonAmbushUnit(
    state: CombatState,
    card: HandCardInstance,
    isPlayer: Boolean,
    logs: MutableList<String>,
    rng: Random = Random.Default
): Pair<CombatState, String?> {
    val board = if (isPlayer) state.playerBoard else state.enemyBoard
    if (board.size >= 6) return state to null
    val bushTemplate = card.template.copy(
        name = "Bụi Cỏ (Tập Kích)",
        basePower = 2,
        baseHealth = 2,
        keywords = emptySet(),
        impactStacks = 0,
        spiritStacks = 0,
        description = "Đơn vị Tập Kích đang ẩn mình (2|2)."
    )
    val unitId = if (isPlayer) "u_${CombatEngine.generateId()}" else "eu_${CombatEngine.generateId()}"
    val hiddenUnit = UnitOnBoard(
        instanceId = unitId,
        template = bushTemplate,
        ownerIsPlayer = isPlayer,
        power = 2,
        health = 2,
        maxHealth = 2,
        keywords = emptySet(),
        attachedItems = card.attachedItems,
        isHiddenAmbush = true,
        ambushOriginalTemplate = card.template
    )
    val next = if (isPlayer) {
        state.copy(playerBoard = state.playerBoard + hiddenUnit)
    } else {
        state.copy(enemyBoard = state.enemyBoard + hiddenUnit)
    }
    logs.add("Tập Kích: Triệu hồi đơn vị ẩn mình (2|2)!")
    return CombatEngine.advanceRngStep(next, rng) to unitId
}

internal fun revealAmbushUnit(
    state: CombatState,
    unitId: String,
    isPlayer: Boolean,
    logs: MutableList<String>
): CombatState {
    val board = if (isPlayer) state.playerBoard else state.enemyBoard
    val target = board.find { it.instanceId == unitId } ?: return state
    val orig = target.ambushOriginalTemplate ?: return state
    if (!target.isHiddenAmbush) return state

    val itemKws = target.attachedItems.flatMap { it.allGrantedKeywords }.toSet()
    val itemPow = target.attachedItems.sumOf { it.bonusPower + it.spiritStacks }
    val itemHp = target.attachedItems.sumOf { it.bonusHealth + it.spiritStacks }
    val dmgTaken = maxOf(0, target.maxHealth - target.health)
    val newMaxHp = maxOf(1, target.maxHealth + (orig.baseHealth - 2) + itemHp)
    val newHp = maxOf(1, newMaxHp - dmgTaken)
    val revealedKws = target.keywords + orig.keywords + itemKws
    val lurkBonus = if (isPlayer && revealedKws.contains(Keyword.LURK)) state.playerLurkBonus else if (!isPlayer && revealedKws.contains(Keyword.LURK)) state.enemyLurkBonus else 0
    val revealed = target.copy(
        template = orig,
        power = maxOf(0, target.power + (orig.basePower - 2) + itemPow + lurkBonus),
        health = newHp,
        maxHealth = newMaxHp,
        keywords = revealedKws,
        impactStacks = target.impactStacks + orig.impactStacks + target.attachedItems.sumOf { it.impactStacks },
        spiritStacks = target.spiritStacks + orig.spiritStacks + target.attachedItems.sumOf { it.spiritStacks },
        hasBarrier = target.hasBarrier || revealedKws.contains(Keyword.BARRIER),
        hasSpellShield = target.hasSpellShield || revealedKws.contains(Keyword.SPELLSHIELD),
        hasDeathless = target.hasDeathless || revealedKws.contains(Keyword.DEATHLESS),
        isHiddenAmbush = false,
        ambushOriginalTemplate = null
    )
    val updatedBoard = board.map { if (it.instanceId == unitId) revealed else it }
    var s = if (isPlayer) state.copy(playerBoard = updatedBoard) else state.copy(enemyBoard = updatedBoard)
    if (isPlayer) {
        s = RoundEngine.refreshEvolveAndSeenKeywords(s, logs)
        s = RoundEngine.refreshPluckyPoroEmpowerment(s)
    }
    logs.add("Lật Mở Tập Kích: ${orig.name} (${revealed.power}|${revealed.health}) xuất hiện!")
    return s
}

internal fun applyDisguise(
    state: CombatState,
    unitId: String,
    disguiseTemplate: CardTemplate,
    isPlayer: Boolean,
    logs: MutableList<String>
): CombatState {
    val board = if (isPlayer) state.playerBoard else state.enemyBoard
    val target = board.find { it.instanceId == unitId } ?: return state
    val updatedBoard = board.map {
        if (it.instanceId == unitId) it.copy(disguisedAs = disguiseTemplate) else it
    }
    logs.add("Ngụy Trang: ${target.template.name} cải trang thành ${disguiseTemplate.name}!")
    return if (isPlayer) state.copy(playerBoard = updatedBoard) else state.copy(enemyBoard = updatedBoard)
}
