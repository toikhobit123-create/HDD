package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.engine.CombatEngine
import com.example.engine.CombatPhase
import com.example.engine.CombatState
import com.example.engine.PriorityHolder
import com.example.engine.SpellStackEntry
import com.example.model.CardCatalog
import com.example.model.CardEffectType
import com.example.model.CardTemplate
import com.example.model.CardType
import com.example.model.EffectScope
import com.example.model.HandCardInstance
import com.example.model.Keyword
import com.example.model.SpellSpeed
import com.example.model.TargetSide
import com.example.model.TargetType
import com.example.model.UnitOnBoard
import com.example.ui.components.ArenaBoardNexusOverlay
import com.example.ui.components.BattleBoard
import com.example.ui.components.BattleBoardDropHighlight
import com.example.ui.components.CenterlineScrollButton
import com.example.ui.components.FilmGrainOverlay
import com.example.ui.components.FreljordBattlefieldBackground
import com.example.ui.components.HandCardView
import com.example.ui.components.ManaConversionVisual
import com.example.ui.components.PlayerHandOverlay
import com.example.ui.components.RightManaActionDial
import com.example.ui.components.SpellSkillEffectOverlay
import com.example.ui.components.SpellSkillVfxEvent
import com.example.ui.components.TahmFeastReleaseOverlay
import com.example.ui.components.TahmFeastVfxEvent
import com.example.ui.components.StackedDeckPile
import com.example.ui.components.UnitToken
import com.example.ui.components.fantasyHeadingStyle
import com.example.ui.components.tabularStatStyle
import com.example.ui.theme.ArcaneCyan
import com.example.ui.theme.CrimsonNexus
import com.example.ui.theme.DarkButtonInk
import com.example.ui.theme.HextechGold
import com.example.ui.theme.HextechGoldBright
import com.example.ui.theme.LegendaryAmber
import com.example.ui.theme.MutedSilver
import com.example.ui.theme.ParchmentWhite
import kotlin.math.abs

@Composable
fun CombatScreen(
    combat: CombatState,
    revivesRemaining: Int,
    onPlayCard: (String) -> Unit,
    onPlayTargetedCard: (String, String?) -> Unit = { cardId, _ -> onPlayCard(cardId) },
    onChooseFollowerTransform: (String) -> Unit = {},
    onChooseHandCardToShuffle: (String) -> Unit = {},
    onEnterAttack: () -> Unit,
    onCancelAttack: () -> Unit,
    onToggleAttacker: (String) -> Unit,
    onSelectChallengerAttacker: (String?) -> Unit = {},
    onChallengeEnemyUnit: (String, String) -> Unit = { _, _ -> },
    onClearChallenge: (String) -> Unit = {},
    onDragBenchUnitToAttack: (String) -> Unit = {},
    onRemoveAttacker: (String) -> Unit = {},
    onCommitAttack: () -> Unit,
    onSelectEnemyAttackerForBlock: (String?) -> Unit,
    onAssignBlocker: (String, String) -> Unit,
    onRemoveBlocker: (String) -> Unit,
    onCommitBlock: () -> Unit,
    onResolveStack: () -> Unit,
    onPassTurn: () -> Unit,
    onVictoryContinue: () -> Unit,
    onUseRevive: () -> Unit,
    onAcceptDefeat: () -> Unit,
    onAbandonRun: () -> Unit,
    modifier: Modifier = Modifier
) {
    var inspectedHandCard by remember { mutableStateOf<HandCardInstance?>(null) }
    var inspectHandDetailOnly by remember { mutableStateOf(false) }
    var isHandExpanded by remember { mutableStateOf(false) }
    var inspectedUnit by remember { mutableStateOf<UnitOnBoard?>(null) }
    var showLogDialog by remember { mutableStateOf(false) }
    var showPowerInfo by remember { mutableStateOf(false) }
    var showGraveyardDialog by remember { mutableStateOf(false) }
    var showMatchInfoDialog by remember { mutableStateOf(false) }
    var showEmotePicker by remember { mutableStateOf(false) }
    var activeEmote by remember { mutableStateOf<CombatEmoteOption?>(null) }
    var showForfeitConfirm by remember { mutableStateOf(false) }
    var showManaDetailDialog by remember { mutableStateOf(false) }

    var pendingTargetCard by remember { mutableStateOf<HandCardInstance?>(null) }
    var pendingFirstUnitId by remember { mutableStateOf<String?>(null) }
    var dispatchedPlayInstanceId by remember(combat) { mutableStateOf<String?>(null) }

    var activeDrag by remember { mutableStateOf<ActiveDragState?>(null) }
    var dragWarningText by remember { mutableStateOf<String?>(null) }
    var activeLevelUpBanner by remember { mutableStateOf<UnitOnBoard?>(null) }
    var activeTahmLevelUpSummary by remember { mutableStateOf<TahmFeastSummary?>(null) }
    val activeTahmFeastVfx = remember { mutableStateListOf<TahmFeastVfxEvent>() }
    var lastHandledTahmFeastId by remember { mutableStateOf<String?>(null) }
    val knownChampionLevels = remember { mutableStateMapOf<String, Boolean>() }
    val shownLevelUpTemplates = remember { mutableStateMapOf<String, Boolean>() }
    var champTrackingInitialized by remember { mutableStateOf(false) }

    LaunchedEffect(activeEmote) {
        if (activeEmote != null) {
            kotlinx.coroutines.delay(1800)
            activeEmote = null
        }
    }
    LaunchedEffect(dragWarningText) {
        if (dragWarningText != null) {
            kotlinx.coroutines.delay(1400)
            dragWarningText = null
        }
    }
    LaunchedEffect(activeLevelUpBanner) {
        if (activeLevelUpBanner != null) {
            val stayMs = if (activeLevelUpBanner?.template?.id == "card_tahm_kench" &&
                activeTahmLevelUpSummary != null &&
                (activeTahmLevelUpSummary!!.obliteratedEnemies.isNotEmpty() || activeTahmLevelUpSummary!!.releasedAllies.isNotEmpty())
            ) 2900L else 2100L
            kotlinx.coroutines.delay(stayMs)
            activeLevelUpBanner = null
            activeTahmLevelUpSummary = null
        }
    }
    LaunchedEffect(combat.playerHand, combat.priorityHolder, combat.phase) {
        val current = inspectedHandCard
        if (current != null && combat.playerHand.none { it.instanceId == current.instanceId }) {
            inspectedHandCard = null
        }
        val currentTarget = pendingTargetCard
        if (currentTarget != null &&
            (combat.priorityHolder != PriorityHolder.PLAYER ||
                combat.phase == CombatPhase.GAME_OVER ||
                combat.playerHand.none { it.instanceId == currentTarget.instanceId })
        ) {
            pendingTargetCard = null
            pendingFirstUnitId = null
        }
        if (combat.phase == CombatPhase.GAME_OVER || combat.playerHand.isEmpty()) {
            isHandExpanded = false
        }
    }
    LaunchedEffect(combat.playerBoard, combat.enemyBoard, combat.lastTahmFeastEvent) {
        val current = inspectedUnit
        if (current != null &&
            combat.playerBoard.none { it.instanceId == current.instanceId } &&
            combat.enemyBoard.none { it.instanceId == current.instanceId }
        ) {
            inspectedUnit = null
        }

        val allChamps = (combat.playerBoard + combat.enemyBoard).filter { it.template.isChampion }
        if (!champTrackingInitialized) {
            allChamps.forEach {
                knownChampionLevels[it.instanceId] = it.isLeveledUp
                if (it.isLeveledUp) {
                    shownLevelUpTemplates["${it.ownerIsPlayer}_${it.template.id}"] = true
                }
            }
            lastHandledTahmFeastId = combat.lastTahmFeastEvent?.eventId
            champTrackingInitialized = true
        } else {
            val newlyLeveled = allChamps.firstOrNull { u ->
                val champKey = "${u.ownerIsPlayer}_${u.template.id}"
                u.isLeveledUp &&
                    knownChampionLevels[u.instanceId] != true &&
                    shownLevelUpTemplates[champKey] != true
            }
            val feast = combat.lastTahmFeastEvent
            var tahmSummaryForBanner: TahmFeastSummary? = null
            if (feast != null && feast.eventId != lastHandledTahmFeastId) {
                lastHandledTahmFeastId = feast.eventId
                if (feast.obliteratedEnemies.isNotEmpty() || feast.releasedAllies.isNotEmpty()) {
                    if (feast.isLevelUp) {
                        tahmSummaryForBanner = TahmFeastSummary(
                            obliteratedEnemies = feast.obliteratedEnemies,
                            releasedAllies = feast.releasedAllies
                        )
                    }
                    activeTahmFeastVfx.add(
                        TahmFeastVfxEvent(
                            id = feast.eventId,
                            tahmInstanceId = feast.tahmInstanceId,
                            isLevelUp = feast.isLevelUp,
                            obliteratedEnemies = feast.obliteratedEnemies,
                            releasedAllies = feast.releasedAllies
                        )
                    )
                    while (activeTahmFeastVfx.size > 3) {
                        activeTahmFeastVfx.removeAt(0)
                    }
                }
            }

            if (newlyLeveled != null) {
                shownLevelUpTemplates["${newlyLeveled.ownerIsPlayer}_${newlyLeveled.template.id}"] = true
                activeTahmLevelUpSummary = tahmSummaryForBanner
                activeLevelUpBanner = newlyLeveled
            } else if (tahmSummaryForBanner != null && activeLevelUpBanner?.template?.id == "card_tahm_kench") {
                activeTahmLevelUpSummary = tahmSummaryForBanner
            }
            allChamps.forEach { knownChampionLevels[it.instanceId] = it.isLeveledUp }
        }
    }

    // Track Nexus HP deltas for hit reaction
    var prevPlayerHp by remember { mutableIntStateOf(combat.playerNexusHp) }
    var playerNexusDelta by remember { mutableIntStateOf(0) }
    LaunchedEffect(combat.playerNexusHp) {
        if (combat.playerNexusHp < prevPlayerHp) {
            playerNexusDelta = prevPlayerHp - combat.playerNexusHp
            prevPlayerHp = combat.playerNexusHp
            kotlinx.coroutines.delay(650)
            playerNexusDelta = 0
        } else {
            prevPlayerHp = combat.playerNexusHp
        }
    }

    var prevEnemyHp by remember { mutableIntStateOf(combat.enemyNexusHp) }
    var enemyNexusDelta by remember { mutableIntStateOf(0) }
    LaunchedEffect(combat.enemyNexusHp) {
        if (combat.enemyNexusHp < prevEnemyHp) {
            enemyNexusDelta = prevEnemyHp - combat.enemyNexusHp
            prevEnemyHp = combat.enemyNexusHp
            kotlinx.coroutines.delay(650)
            enemyNexusDelta = 0
        } else {
            prevEnemyHp = combat.enemyNexusHp
        }
    }

    // Track Mana spending, round-start refill, and round-end Spell Mana conversion animations purely from CombatState truth
    var prevManaRound by remember { mutableIntStateOf(combat.round) }
    var prevPlayerMana by remember { mutableIntStateOf(combat.playerMana) }
    var prevPlayerSpellMana by remember { mutableIntStateOf(combat.playerSpellMana) }
    var spentRegularIndices by remember { mutableStateOf(IntRange.EMPTY) }
    var spentSpellIndices by remember { mutableStateOf(IntRange.EMPTY) }
    val spendPulseProgress = remember { Animatable(0f) }
    val refillProgress = remember { Animatable(1f) }
    var conversionVisual by remember { mutableStateOf<ManaConversionVisual?>(null) }
    var spendAnimSeq by remember { mutableIntStateOf(0) }
    var roundAnimSeq by remember { mutableIntStateOf(0) }

    LaunchedEffect(combat.round, combat.playerMana, combat.playerMaxMana, combat.playerSpellMana) {
        when {
            combat.round > prevManaRound -> {
                val unusedRegular = prevPlayerMana.coerceAtLeast(0)
                val gainedSpell = (combat.playerSpellMana - prevPlayerSpellMana).coerceAtLeast(0)
                val discarded = (unusedRegular - gainedSpell).coerceAtLeast(0)
                spentRegularIndices = IntRange.EMPTY
                spentSpellIndices = IntRange.EMPTY
                spendPulseProgress.snapTo(0f)
                conversionVisual = if (unusedRegular > 0 || gainedSpell > 0) {
                    ManaConversionVisual(
                        convertedToSpell = gainedSpell,
                        discardedExcess = discarded,
                        previousRegularRemaining = unusedRegular
                    )
                } else null
                roundAnimSeq++
                refillProgress.snapTo(0.08f)
                refillProgress.animateTo(1f, tween(durationMillis = 360))
            }
            combat.round == prevManaRound && (combat.playerMana < prevPlayerMana || combat.playerSpellMana < prevPlayerSpellMana) -> {
                spentRegularIndices = if (combat.playerMana < prevPlayerMana) {
                    combat.playerMana until prevPlayerMana
                } else IntRange.EMPTY
                spentSpellIndices = if (combat.playerSpellMana < prevPlayerSpellMana) {
                    combat.playerSpellMana until prevPlayerSpellMana
                } else IntRange.EMPTY
                spendAnimSeq++
            }
            combat.round == prevManaRound && combat.playerMana > prevPlayerMana -> {
                refillProgress.snapTo(0.45f)
                refillProgress.animateTo(1f, tween(durationMillis = 240))
            }
        }
        prevManaRound = combat.round
        prevPlayerMana = combat.playerMana
        prevPlayerSpellMana = combat.playerSpellMana
    }

    LaunchedEffect(spendAnimSeq) {
        if (spendAnimSeq > 0) {
            spendPulseProgress.snapTo(1f)
            spendPulseProgress.animateTo(0f, tween(durationMillis = 320))
            spentRegularIndices = IntRange.EMPTY
            spentSpellIndices = IntRange.EMPTY
        }
    }

    LaunchedEffect(roundAnimSeq) {
        if (roundAnimSeq > 0 && conversionVisual != null) {
            kotlinx.coroutines.delay(950)
            conversionVisual = null
        }
    }

    // Drop target bounds in root coordinates
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    var battleBoardBounds by remember { mutableStateOf(Rect.Zero) }
    var playerBenchBounds by remember { mutableStateOf(Rect.Zero) }
    var sharedBattlefieldBounds by remember { mutableStateOf(Rect.Zero) }
    val enemyAttackerBounds = remember { mutableStateMapOf<String, Rect>() }
    val enemyUnitBounds = remember { mutableStateMapOf<String, Rect>() }
    val playerUnitBounds = remember { mutableStateMapOf<String, Rect>() }
    var enemyNexusBounds by remember { mutableStateOf(Rect.Zero) }
    var playerNexusBounds by remember { mutableStateOf(Rect.Zero) }

    val density = LocalDensity.current
    val boardDropPadPx = with(density) { 56.dp.toPx() }
    val benchDropPadPx = with(density) { 48.dp.toPx() }
    val targetHitPadPx = with(density) { 30.dp.toPx() }
    val cancelDragThresholdPx = with(density) { 44.dp.toPx() }
    val upwardPlayThresholdPx = with(density) { 52.dp.toPx() }
    val magneticLanePadPx = with(density) { 56.dp.toPx() }

    // Spell & Skill VFX event queue + snapshots
    val activeSpellVfx = remember { mutableStateListOf<SpellSkillVfxEvent>() }
    var vfxSeq by remember { mutableIntStateOf(0) }
    var lastPlayerTargetHint by remember { mutableStateOf<Pair<String, String?>?>(null) }
    var vfxTrackingInitialized by remember { mutableStateOf(false) }
    var prevSpellStackSnapshot by remember { mutableStateOf<List<SpellStackEntry>>(emptyList()) }
    var prevPlayerGraveyardSize by remember { mutableIntStateOf(0) }
    var prevEnemyGraveyardSize by remember { mutableIntStateOf(0) }
    var prevPlayerBoardIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var prevEnemyBoardIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    fun resolveSingleTargetNorm(rawId: String): Offset? {
        if (rootSize.width <= 0 || rootSize.height <= 0) return null
        val rect = when (rawId) {
            "ENEMY_NEXUS", "NEXUS" -> enemyNexusBounds.takeIf { it != Rect.Zero }
            "PLAYER_NEXUS" -> playerNexusBounds.takeIf { it != Rect.Zero }
            else -> enemyUnitBounds[rawId] ?: playerUnitBounds[rawId]
        } ?: return null
        val localCenter = rect.center - rootOrigin
        return Offset(
            x = (localCenter.x / rootSize.width.toFloat()).coerceIn(0.05f, 0.95f),
            y = (localCenter.y / rootSize.height.toFloat()).coerceIn(0.05f, 0.95f)
        )
    }

    fun resolveTargetNorms(card: CardTemplate, targetUnitId: String?): Pair<Offset?, List<Offset>> {
        val effectiveId = targetUnitId ?: when {
            CombatEngine.isBurstDirectNexusDamageSpell(card) ||
                card.targeting.scope == EffectScope.ENEMY_NEXUS ||
                card.targeting.scope == EffectScope.ALL_ENEMIES -> "ENEMY_NEXUS"
            else -> null
        }
        if (effectiveId == null || rootSize.width <= 0 || rootSize.height <= 0) return null to emptyList()
        val parts = effectiveId.split("|").map { it.trim() }.filter { it.isNotBlank() }
        val offsets = parts.mapNotNull { part -> resolveSingleTargetNorm(part) }
        return when {
            offsets.isEmpty() -> null to emptyList()
            card.effectType == CardEffectType.ACQUIRED_TASTE_CAPTURE && offsets.size == 1 -> {
                val tahmNorm = combat.playerBoard
                    .filter { it.template.id == "card_tahm_kench" }
                    .sortedWith(compareByDescending<UnitOnBoard> { it.isLeveledUp }.thenByDescending { it.health })
                    .firstOrNull()
                    ?.let { resolveSingleTargetNorm(it.instanceId) }
                offsets.first() to listOfNotNull(tahmNorm)
            }
            card.effectType == CardEffectType.SINGLE_COMBAT_STRIKE && offsets.size >= 2 ->
                offsets.last() to listOf(offsets.first())
            else -> offsets.first() to offsets.drop(1)
        }
    }

    LaunchedEffect(
        combat.spellStack,
        combat.playerGraveyard.size,
        combat.enemyGraveyard.size,
        combat.playerBoard,
        combat.enemyBoard
    ) {
        val currentPlayerIds = combat.playerBoard.map { it.instanceId }.toSet()
        val currentEnemyIds = combat.enemyBoard.map { it.instanceId }.toSet()

        if (!vfxTrackingInitialized) {
            prevSpellStackSnapshot = combat.spellStack
            prevPlayerGraveyardSize = combat.playerGraveyard.size
            prevEnemyGraveyardSize = combat.enemyGraveyard.size
            prevPlayerBoardIds = currentPlayerIds
            prevEnemyBoardIds = currentEnemyIds
            vfxTrackingInitialized = true
            return@LaunchedEffect
        }

        val currentStackIds = combat.spellStack.map { it.id }.toSet()
        val resolvedFromStack = prevSpellStackSnapshot
            .filterNot { it.id in currentStackIds }
            .reversed()

        val handledPlayerIds = mutableMapOf<String, Int>()
        val handledEnemyIds = mutableMapOf<String, Int>()
        val newEvents = mutableListOf<SpellSkillVfxEvent>()

        resolvedFromStack.forEach { entry ->
            val targetMap = if (entry.sourceIsPlayer) handledPlayerIds else handledEnemyIds
            targetMap[entry.card.id] = (targetMap[entry.card.id] ?: 0) + 1
            vfxSeq++
            val (primaryNorm, extraNorms) = resolveTargetNorms(entry.card, entry.targetUnitId)
            newEvents += SpellSkillVfxEvent(
                id = "vfx_${vfxSeq}_${entry.card.id}",
                card = entry.card,
                sourceIsPlayer = entry.sourceIsPlayer,
                targetCenterNorm = primaryNorm,
                extraTargetNorms = extraNorms,
                isSkill = entry.card.spellSpeed == SpellSpeed.SKILL
            )
        }

        val safePlayerStart = prevPlayerGraveyardSize.coerceAtMost(combat.playerGraveyard.size)
        if (combat.playerGraveyard.size > safePlayerStart) {
            combat.playerGraveyard.subList(safePlayerStart, combat.playerGraveyard.size).forEach { card ->
                if (card.type == CardType.SPELL || card.type == CardType.CURSE) {
                    val remainingSkip = handledPlayerIds[card.id] ?: 0
                    if (remainingSkip > 0) {
                        handledPlayerIds[card.id] = remainingSkip - 1
                    } else {
                        val hintTarget = lastPlayerTargetHint?.takeIf { it.first == card.id }?.second
                        if (lastPlayerTargetHint?.first == card.id) {
                            lastPlayerTargetHint = null
                        }
                        vfxSeq++
                        val (primaryNorm, extraNorms) = resolveTargetNorms(card, hintTarget)
                        newEvents += SpellSkillVfxEvent(
                            id = "vfx_${vfxSeq}_${card.id}",
                            card = card,
                            sourceIsPlayer = true,
                            targetCenterNorm = primaryNorm,
                            extraTargetNorms = extraNorms,
                            isSkill = card.spellSpeed == SpellSpeed.SKILL
                        )
                    }
                }
            }
        }

        val safeEnemyStart = prevEnemyGraveyardSize.coerceAtMost(combat.enemyGraveyard.size)
        if (combat.enemyGraveyard.size > safeEnemyStart) {
            combat.enemyGraveyard.subList(safeEnemyStart, combat.enemyGraveyard.size).forEach { card ->
                if (card.type == CardType.SPELL || card.type == CardType.CURSE) {
                    val remainingSkip = handledEnemyIds[card.id] ?: 0
                    if (remainingSkip > 0) {
                        handledEnemyIds[card.id] = remainingSkip - 1
                    } else {
                        vfxSeq++
                        newEvents += SpellSkillVfxEvent(
                            id = "vfx_${vfxSeq}_${card.id}",
                            card = card,
                            sourceIsPlayer = false,
                            targetCenterNorm = null,
                            isSkill = card.spellSpeed == SpellSpeed.SKILL
                        )
                    }
                }
            }
        }

        val onSummonSkillCardIds = setOf(
            "card_crystal_stormbird",
            "card_flame_eyed_caprine",
            "card_rhasa",
            "card_rumul",
            "card_icevale_archer"
        )
        combat.playerBoard
            .filter { it.instanceId !in prevPlayerBoardIds && it.template.id in onSummonSkillCardIds }
            .forEach { u ->
                vfxSeq++
                newEvents += SpellSkillVfxEvent(
                    id = "vfx_${vfxSeq}_${u.template.id}",
                    card = u.template,
                    sourceIsPlayer = true,
                    targetCenterNorm = resolveSingleTargetNorm(u.instanceId),
                    isSkill = true
                )
            }
        combat.enemyBoard
            .filter { it.instanceId !in prevEnemyBoardIds && it.template.id in onSummonSkillCardIds }
            .forEach { u ->
                vfxSeq++
                newEvents += SpellSkillVfxEvent(
                    id = "vfx_${vfxSeq}_${u.template.id}",
                    card = u.template,
                    sourceIsPlayer = false,
                    targetCenterNorm = resolveSingleTargetNorm(u.instanceId),
                    isSkill = true
                )
            }

        if (newEvents.isNotEmpty()) {
            activeSpellVfx.addAll(newEvents)
            while (activeSpellVfx.size > 3) {
                activeSpellVfx.removeAt(0)
            }
        }

        prevSpellStackSnapshot = combat.spellStack
        prevPlayerGraveyardSize = combat.playerGraveyard.size
        prevEnemyGraveyardSize = combat.enemyGraveyard.size
        prevPlayerBoardIds = currentPlayerIds
        prevEnemyBoardIds = currentEnemyIds
    }

    LaunchedEffect(combat.attackingUnitIds) {
        val activeSet = combat.attackingUnitIds.toSet()
        enemyAttackerBounds.keys.retainAll(activeSet)
    }

    BackHandler {
        when {
            activeDrag != null -> activeDrag = null
            pendingTargetCard != null -> {
                pendingTargetCard = null
                pendingFirstUnitId = null
            }
            combat.selectedAttackerForChallenger != null -> onSelectChallengerAttacker(null)
            showForfeitConfirm -> showForfeitConfirm = false
            showManaDetailDialog -> showManaDetailDialog = false
            showEmotePicker -> showEmotePicker = false
            showGraveyardDialog -> showGraveyardDialog = false
            showMatchInfoDialog -> showMatchInfoDialog = false
            inspectedHandCard != null -> inspectedHandCard = null
            isHandExpanded -> isHandExpanded = false
            inspectedUnit != null -> inspectedUnit = null
            showPowerInfo -> showPowerInfo = false
            else -> showForfeitConfirm = true
        }
    }

    val latestCombat by rememberUpdatedState(combat)

    val dispatchTargetedCard: (HandCardInstance, String?) -> Unit = { card, targetId ->
        val c = latestCombat
        if (dispatchedPlayInstanceId != card.instanceId && c.canPlayCard(card)) {
            dispatchedPlayInstanceId = card.instanceId
            lastPlayerTargetHint = card.template.id to targetId
            onPlayTargetedCard(card.instanceId, targetId)
        }
    }

    val triggerCardPlayOrTargeting: (HandCardInstance, Offset?) -> Unit = { card, pointer ->
        val c = latestCombat
        val enemyTargets = c.enemyBoard.filter { it.template.type != CardType.LANDMARK }
        val allyTargets = c.playerBoard.filter { it.template.type != CardType.LANDMARK }
        val hitEnemyId = pointer?.let { ptr ->
            enemyUnitBounds.entries.firstOrNull { (id, rect) ->
                enemyTargets.any { it.instanceId == id } && rect.inflate(targetHitPadPx).contains(ptr)
            }?.key
        }
        val hitAllyId = pointer?.let { ptr ->
            playerUnitBounds.entries.firstOrNull { (id, rect) ->
                allyTargets.any { it.instanceId == id } && rect.inflate(targetHitPadPx).contains(ptr)
            }?.key
        }
        val hitEnemyNexus = pointer != null && enemyNexusBounds.inflate(targetHitPadPx).contains(pointer)
        val hitPlayerNexus = pointer != null && playerNexusBounds.inflate(targetHitPadPx).contains(pointer)

        val spec = card.template.targeting
        val (validEnemyIds, validAllyIds) = CombatEngine.getValidSpellTargetIds(c, card.template)
        val validHitEnemyId = hitEnemyId?.takeIf { it in validEnemyIds }
        val validHitAllyId = hitAllyId?.takeIf { it in validAllyIds }

        when {
            CombatEngine.isBurstDirectNexusDamageSpell(card.template) -> {
                // Bài phép Siêu Tốc gây sát thương lên Nhà Chính: thi triển ngay lập tức không cần chọn mục tiêu
                dispatchTargetedCard(card, "ENEMY_NEXUS")
            }
            !spec.requiresManualTarget -> {
                dispatchTargetedCard(card, null)
            }
            spec.targetType == TargetType.UNIT_OR_NEXUS -> {
                when {
                    hitEnemyNexus && (spec.targetSide == TargetSide.ENEMY || spec.targetSide == TargetSide.ANY) ->
                        dispatchTargetedCard(card, "ENEMY_NEXUS")
                    hitPlayerNexus && (spec.targetSide == TargetSide.ALLY || spec.targetSide == TargetSide.ANY) ->
                        dispatchTargetedCard(card, "PLAYER_NEXUS")
                    validHitEnemyId != null -> dispatchTargetedCard(card, validHitEnemyId)
                    validHitAllyId != null -> dispatchTargetedCard(card, validHitAllyId)
                    else -> {
                        pendingTargetCard = card
                        pendingFirstUnitId = null
                    }
                }
            }
            spec.targetType == TargetType.UNIT_PAIR -> {
                when {
                    validAllyIds.isEmpty() || validEnemyIds.isEmpty() -> {
                        dragWarningText = when (card.template.effectType) {
                            CardEffectType.SACRIFICE_DAMAGE -> "Cần ít nhất 1 đồng minh và 1 kẻ địch!"
                            else -> "Cần ít nhất 1 đồng minh và 1 kẻ địch để Đấu Tay Đôi!"
                        }
                    }
                    validHitAllyId != null -> {
                        pendingTargetCard = card
                        pendingFirstUnitId = validHitAllyId
                    }
                    else -> {
                        pendingTargetCard = card
                        pendingFirstUnitId = null
                    }
                }
            }
            spec.targetType == TargetType.UNIT && spec.targetSide == TargetSide.ALLY && spec.targetCount >= 2 -> {
                when {
                    validAllyIds.size < 2 -> {
                        dragWarningText = "Cần ít nhất 2 đồng minh trên bàn!"
                    }
                    validHitAllyId != null -> {
                        pendingTargetCard = card
                        pendingFirstUnitId = validHitAllyId
                    }
                    else -> {
                        pendingTargetCard = card
                        pendingFirstUnitId = null
                    }
                }
            }
            spec.targetType == TargetType.UNIT && spec.targetSide == TargetSide.ALLY -> {
                when {
                    validHitAllyId != null -> dispatchTargetedCard(card, validHitAllyId)
                    validAllyIds.isEmpty() -> {
                        if (spec.allowFewerTargets) {
                            dispatchTargetedCard(card, null)
                        } else {
                            dragWarningText = if (card.template.type == CardType.EQUIPMENT || card.template.requiresAllySacrificeOnPlay) {
                                "Cần có đồng minh trên bàn!"
                            } else {
                                "Không có đồng minh hợp lệ để chọn mục tiêu!"
                            }
                        }
                    }
                    else -> {
                        pendingTargetCard = card
                        pendingFirstUnitId = null
                    }
                }
            }
            spec.targetType == TargetType.UNIT && spec.targetSide == TargetSide.ENEMY && spec.targetCount >= 2 -> {
                when {
                    validEnemyIds.isEmpty() -> {
                        if (spec.allowFewerTargets) {
                            dispatchTargetedCard(card, null)
                        } else {
                            dragWarningText = "Không có kẻ địch hợp lệ để chọn mục tiêu!"
                        }
                    }
                    validEnemyIds.size == 1 -> {
                        if (validHitEnemyId != null) {
                            dispatchTargetedCard(card, validHitEnemyId)
                        } else {
                            pendingTargetCard = card
                            pendingFirstUnitId = null
                        }
                    }
                    validHitEnemyId != null -> {
                        pendingTargetCard = card
                        pendingFirstUnitId = validHitEnemyId
                    }
                    else -> {
                        pendingTargetCard = card
                        pendingFirstUnitId = null
                    }
                }
            }
            spec.targetType == TargetType.UNIT && spec.targetSide == TargetSide.ENEMY -> {
                when {
                    validEnemyIds.isEmpty() -> {
                        if (spec.allowFewerTargets) {
                            dispatchTargetedCard(card, null)
                        } else {
                            dragWarningText = "Không có kẻ địch hợp lệ để chọn mục tiêu!"
                        }
                    }
                    validHitEnemyId != null -> dispatchTargetedCard(card, validHitEnemyId)
                    else -> {
                        pendingTargetCard = card
                        pendingFirstUnitId = null
                    }
                }
            }
            spec.targetType == TargetType.UNIT && spec.targetSide == TargetSide.ANY -> {
                when {
                    validHitEnemyId != null -> dispatchTargetedCard(card, validHitEnemyId)
                    validHitAllyId != null -> dispatchTargetedCard(card, validHitAllyId)
                    validEnemyIds.isEmpty() && validAllyIds.isEmpty() -> {
                        if (spec.allowFewerTargets) {
                            dispatchTargetedCard(card, null)
                        } else {
                            dragWarningText = "Không có mục tiêu hợp lệ để chọn!"
                        }
                    }
                    else -> {
                        pendingTargetCard = card
                        pendingFirstUnitId = null
                    }
                }
            }
            else -> dispatchTargetedCard(card, null)
        }
    }

    val handleHandCardDrop: (HandCardInstance, Offset) -> Unit = { card, pointer ->
        if (pointer.x < -5000f || pointer.y < -5000f) {
            activeDrag = null
        } else {
            val c = latestCombat
            val startPtr = (activeDrag as? ActiveDragState.HandCardDrag)?.startPointerInRoot ?: pointer
            val dragDx = pointer.x - startPtr.x
            val dragDyUp = startPtr.y - pointer.y
            val dragDistSq = dragDx * dragDx + dragDyUp * dragDyUp
            val handZoneTopY = if (rootSize.height > 0) {
                rootOrigin.y + rootSize.height * 0.85f
            } else {
                Float.MAX_VALUE
            }
            val inBottomHandDock = pointer.y >= handZoneTopY
            val handFanBandTopY = if (rootSize.height > 0) {
                rootOrigin.y + rootSize.height * 0.55f
            } else {
                Float.MAX_VALUE
            }
            val onTargetRect = enemyUnitBounds.values.any { it.inflate(targetHitPadPx).contains(pointer) } ||
                playerUnitBounds.values.any { it.inflate(targetHitPadPx).contains(pointer) } ||
                enemyNexusBounds.inflate(targetHitPadPx).contains(pointer)
            val minCancelDistPx = with(density) { 16.dp.toPx() }
            val isTinyAccidentalDrag = dragDistSq < minCancelDistPx * minCancelDistPx && !onTargetRect
            val droppedBackInHand = isTinyAccidentalDrag ||
                (inBottomHandDock && dragDyUp < with(density) { 36.dp.toPx() }) ||
                (pointer.y >= handFanBandTopY && dragDyUp < with(density) { 24.dp.toPx() } && !onTargetRect)

            if (droppedBackInHand) {
                activeDrag = null
            } else {
                val isUnitLike = card.template.type == CardType.UNIT ||
                    card.template.type == CardType.CHAMPION ||
                    card.template.type == CardType.LANDMARK
                val isInCombat = c.phase == CombatPhase.COMBAT_DECLARE_ATTACK_PHASE ||
                    c.phase == CombatPhase.COMBAT_DECLARE_BLOCK_PHASE
                val hPad = with(density) { 28.dp.toPx() }
                val expandedArenaRect = if (battleBoardBounds != Rect.Zero && rootSize.height > 0) {
                    Rect(
                        left = maxOf(rootOrigin.x, battleBoardBounds.left - hPad),
                        top = rootOrigin.y + rootSize.height * 0.08f,
                        right = minOf(rootOrigin.x + rootSize.width.toFloat(), battleBoardBounds.right + hPad),
                        bottom = handZoneTopY
                    )
                } else {
                    sharedBattlefieldBounds.inflate(boardDropPadPx)
                }
                val playerBenchDropRect = if (playerBenchBounds != Rect.Zero) {
                    val raw = playerBenchBounds.inflate(benchDropPadPx)
                    raw.copy(bottom = minOf(raw.bottom, handZoneTopY))
                } else {
                    Rect.Zero
                }
                val draggedUpwardInPlayArea = dragDyUp >= upwardPlayThresholdPx &&
                    !inBottomHandDock &&
                    (rootSize.width <= 0 || pointer.x in (rootOrigin.x + rootSize.width * 0.06f)..(rootOrigin.x + rootSize.width * 0.94f))
                val validZone = expandedArenaRect.contains(pointer) ||
                    playerBenchDropRect.contains(pointer) ||
                    sharedBattlefieldBounds.inflate(boardDropPadPx).contains(pointer) ||
                    onTargetRect ||
                    draggedUpwardInPlayArea

                if (!c.canPlayCard(card)) {
                    val preview = c.previewManaPayment(card)
                    dragWarningText = preview.blockReason ?: "Không thể ra lá ${card.template.name}"
                } else if (validZone) {
                    triggerCardPlayOrTargeting(card, pointer)
                    inspectedHandCard = null
                    isHandExpanded = false
                } else {
                    dragWarningText = if (isUnitLike) "Kéo lên bàn đấu để triệu hồi"
                    else "Kéo vào sân băng hoặc mục tiêu để dùng phép"
                }
                activeDrag = null
            }
        }
    }

    val blockRejectionMessage: (UnitOnBoard, UnitOnBoard) -> String = { blocker, attacker ->
        when {
            attacker.keywords.contains(Keyword.FEARSOME) && blocker.effectivePower < 3 ->
                "Địch có Đáng Sợ — cần quân thủ có ít nhất 3 Công!"
            attacker.keywords.contains(Keyword.ELUSIVE) &&
                !blocker.keywords.contains(Keyword.ELUSIVE) &&
                !blocker.keywords.contains(Keyword.SHARPSIGHT) ->
                "Địch có Lẩn Tránh — cần quân có Lẩn Tránh hoặc Tinh Mắt!"
            attacker.keywords.contains(Keyword.BRASH) && blocker.health < 3 ->
                "Địch có Hung Hãn — cần quân thủ có ít nhất 3 Máu!"
            else -> "${blocker.template.name} không thể chặn ${attacker.template.name}"
        }
    }

    val findClosestHitAttackerId: (CombatState, Offset, Boolean) -> String? = { c, pointer, allowColumnFallback ->
        val activeIds = c.attackingUnitIds.toSet()
        val directHit = enemyAttackerBounds.entries
            .filter { (id, rect) -> activeIds.contains(id) && rect.inflate(targetHitPadPx).contains(pointer) }
            .minByOrNull { (_, rect) ->
                val dx = pointer.x - rect.center.x
                val dy = pointer.y - rect.center.y
                dx * dx + dy * dy
            }?.key
        directHit ?: if (allowColumnFallback) {
            enemyAttackerBounds.entries
                .filter { (id, rect) -> activeIds.contains(id) && abs(pointer.x - rect.center.x) <= magneticLanePadPx }
                .minByOrNull { (_, rect) -> abs(pointer.x - rect.center.x) }
                ?.key
        } else {
            null
        }
    }

    val handleBenchUnitDrop: (UnitOnBoard, Offset) -> Unit = { unit, pointer ->
        if (pointer.x < -5000f || pointer.y < -5000f) {
            activeDrag = null
        } else {
            val c = latestCombat
            val benchTopThreshold = if (playerBenchBounds != Rect.Zero) {
                playerBenchBounds.top + (playerBenchBounds.height * 0.45f)
            } else {
                sharedBattlefieldBounds.bottom + benchDropPadPx
            }
            val expandedFieldRect = if (battleBoardBounds != Rect.Zero) {
                Rect(
                    left = battleBoardBounds.left - boardDropPadPx,
                    top = rootOrigin.y,
                    right = battleBoardBounds.right + boardDropPadPx,
                    bottom = benchTopThreshold
                )
            } else {
                sharedBattlefieldBounds.inflate(benchDropPadPx)
            }
            val inField = expandedFieldRect.contains(pointer) ||
                sharedBattlefieldBounds.inflate(benchDropPadPx).contains(pointer)
            if (c.priorityHolder != PriorityHolder.PLAYER) {
                dragWarningText = "Hãy chờ tới lượt của bạn"
            } else if (c.phase == CombatPhase.COMBAT_DECLARE_BLOCK_PHASE && !c.playerInitiatedCombat) {
                if (c.blockCommitted) {
                    dragWarningText = "Đã chốt đội hình chặn"
                } else if (!unit.canBlock) {
                    dragWarningText = "${unit.template.name} không thể chặn"
                } else {
                    val directHitId = findClosestHitAttackerId(c, pointer, inField)
                    val targetAttackerId = directHitId ?: if (inField) {
                        c.selectedEnemyAttackerForBlock
                            ?: c.attackingUnitIds.firstOrNull { atkId ->
                                val atk = c.enemyBoard.find { it.instanceId == atkId }
                                !c.lockedBlockAttackerIds.contains(atkId) &&
                                    !c.blockPairings.containsKey(atkId) &&
                                    atk != null &&
                                    unit.canBlockAttacker(atk)
                            }
                    } else null
                    val targetEnemy = targetAttackerId?.let { id -> c.enemyBoard.find { it.instanceId == id } }
                    when {
                        targetEnemy == null -> if (inField) {
                            dragWarningText = "Kéo vào làn quân địch tấn công để chặn"
                        }
                        c.lockedBlockAttackerIds.contains(targetEnemy.instanceId) -> {
                            dragWarningText = "Kẻ địch này đã khóa chặn (Thách Đấu)"
                        }
                        !unit.canBlockAttacker(targetEnemy) -> {
                            dragWarningText = blockRejectionMessage(unit, targetEnemy)
                        }
                        else -> {
                            onAssignBlocker(targetEnemy.instanceId, unit.instanceId)
                        }
                    }
                }
            } else if (((c.phase == CombatPhase.MAIN_ACTION_PHASE && c.playerHasAttackToken && c.spellStack.isEmpty()) ||
                    (c.phase == CombatPhase.COMBAT_DECLARE_ATTACK_PHASE && c.playerHasAttackToken && c.playerInitiatedCombat && c.spellStack.isEmpty()))
            ) {
                if (!unit.canAttack) {
                    dragWarningText = "${unit.template.name} không thể tấn công"
                } else if (inField) {
                    onDragBenchUnitToAttack(unit.instanceId)
                } else {
                    dragWarningText = "Kéo lên sân đấu để tấn công"
                }
            } else {
                dragWarningText = if (!c.playerHasAttackToken) "Chờ Thẻ Tấn Công của bạn" else "Không thể di chuyển bài quân lúc này"
            }
            activeDrag = null
        }
    }

    val handleCombatUnitDrop: (UnitOnBoard, Offset) -> Unit = { unit, pointer ->
        if (pointer.x < -5000f || pointer.y < -5000f) {
            activeDrag = null
        } else {
            val c = latestCombat
            val backToBench = playerBenchBounds.inflate(benchDropPadPx).contains(pointer) ||
                (sharedBattlefieldBounds != Rect.Zero && pointer.y >= sharedBattlefieldBounds.bottom - with(density) { 12.dp.toPx() })
            if (c.priorityHolder == PriorityHolder.PLAYER) {
                when (c.phase) {
                    CombatPhase.COMBAT_DECLARE_ATTACK_PHASE -> {
                        if (backToBench && c.playerHasAttackToken && c.spellStack.isEmpty()) {
                            onRemoveAttacker(unit.instanceId)
                        }
                    }
                    CombatPhase.COMBAT_DECLARE_BLOCK_PHASE -> {
                        if (!c.playerInitiatedCombat && !c.blockCommitted) {
                            if (backToBench) {
                                val attackerId = c.blockPairings.entries.firstOrNull { it.value == unit.instanceId }?.key
                                if (attackerId != null) onRemoveBlocker(attackerId)
                            } else {
                                val directHitId = findClosestHitAttackerId(c, pointer, true)
                                val targetEnemy = directHitId?.let { id -> c.enemyBoard.find { it.instanceId == id } }
                                if (targetEnemy != null) {
                                    when {
                                        c.lockedBlockAttackerIds.contains(targetEnemy.instanceId) -> {
                                            dragWarningText = "Kẻ địch này đã khóa chặn (Thách Đấu)"
                                        }
                                        !unit.canBlockAttacker(targetEnemy) -> {
                                            dragWarningText = blockRejectionMessage(unit, targetEnemy)
                                        }
                                        else -> {
                                            onAssignBlocker(targetEnemy.instanceId, unit.instanceId)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    else -> {}
                }
            }
            activeDrag = null
        }
    }

    val safeInsets = WindowInsets.safeDrawing.asPaddingValues()
    val layoutDirection = LocalLayoutDirection.current
    val safeStart = safeInsets.calculateLeftPadding(layoutDirection)
    val safeEnd = safeInsets.calculateRightPadding(layoutDirection)
    val safeTop = safeInsets.calculateTopPadding()
    val safeBottom = safeInsets.calculateBottomPadding()

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned {
                rootOrigin = it.positionInRoot()
                rootSize = it.size
            }
            .clipToBounds()
    ) {
        val vw = { percent: Float -> maxWidth * (percent / 100f) }
        val vh = { percent: Float -> maxHeight * (percent / 100f) }

        val descFontSize = (maxHeight.value * 0.022f).coerceIn(10f, 13.5f).sp
        val statFontSize = (maxHeight.value * 0.028f).coerceIn(12f, 17f).sp

        // Authentic LoR mobile board proportions:
        // - Bench: ~22%H (3:4 portrait, width/height = 0.76), anchored neatly along bottom/top stone rims
        // - Combat (attack/block): expands ~2.1x horizontally (16:10 landscape, width/height = 1.58)
        val boardTopInset = maxOf(safeTop * 0.20f, vh(2.8f))
        val boardBottomInset = maxOf(safeBottom * 0.20f, vh(2.6f))
        val estBoardHeight = (maxHeight - boardTopInset - boardBottomInset).coerceAtLeast(180.dp)
        val maxBenchTileHeight = (estBoardHeight * 0.245f).coerceAtLeast(54.dp)
        val unitTileHeight = minOf(vh(22.0f), maxBenchTileHeight).coerceAtLeast(54.dp)
        val unitTileWidth = minOf(vw(11.5f), unitTileHeight * 0.76f).coerceAtLeast(48.dp)
        val maxCombatTileHeight = ((estBoardHeight * 0.51f - 10.dp) / 2f).coerceAtLeast(54.dp)
        val combatTileHeight = minOf(vh(18.5f), maxCombatTileHeight).coerceAtLeast(54.dp)
        val combatTileWidth = combatTileHeight * 1.58f
        val unitGap = vw(1.05f)

        // Exact img_board_arena_bg (1076x614 ContentScale.Crop) geometry for right-side Mana/Action Dial
        val bgImgW = 1076f
        val bgImgH = 614f
        val bgScaleDp = maxOf(maxWidth.value / bgImgW, maxHeight.value / bgImgH)
        val bgDrawnW = (bgImgW * bgScaleDp).dp
        val bgOffsetX = (maxWidth - bgDrawnW) / 2f
        val actionDiameter = (98f * bgScaleDp).dp.coerceIn(48.dp, 80.dp)
        val dialHeight = (244f * bgScaleDp).dp.coerceIn(136.dp, 202.dp)
        val dialWidth = (dialHeight * 0.94f).coerceIn(148.dp, 184.dp)
        val minOrbCenterX = maxOf(maxWidth * 0.72f, actionDiameter / 2f + safeStart + 120.dp)
        val maxOrbCenterX = (maxWidth - safeEnd - actionDiameter / 2f - 6.dp).coerceAtLeast(minOrbCenterX)
        val rawOrbCenterX = bgOffsetX + (927f * bgScaleDp).dp
        val orbCenterX = rawOrbCenterX.coerceIn(minOf(minOrbCenterX, maxOrbCenterX), maxOrbCenterX)
        val dialEndPadding = (maxWidth - (orbCenterX + actionDiameter / 2f + 6.dp)).coerceAtLeast(safeEnd + 2.dp)
        val boardEndPadding = maxOf(
            safeEnd + vw(16.5f),
            maxWidth - (orbCenterX - actionDiameter * 0.65f)
        )

        // Floating drag preview card sizing (matches expanded hand card size)
        val handCardHeight = vh(39f).coerceIn(142.dp, 196.dp)
        val handCardWidth = handCardHeight * 0.6875f

        val championName = remember(combat.championId) {
            CardCatalog.getChampion(combat.championId).name
        }

        val activePendingCard = pendingTargetCard
        val activePendingSpec = activePendingCard?.template?.targeting
        val activePendingValidTargets = remember(activePendingCard, combat.enemyBoard, combat.playerBoard) {
            if (activePendingCard != null) {
                CombatEngine.getValidSpellTargetIds(combat, activePendingCard.template)
            } else {
                emptySet<String>() to emptySet()
            }
        }
        val highlightedTargetEnemyIds by remember(activePendingCard, activePendingSpec, activePendingValidTargets, pendingFirstUnitId) {
            derivedStateOf {
                when {
                    activePendingCard == null || activePendingSpec == null -> emptySet()
                    activePendingSpec.targetType == TargetType.UNIT_PAIR ->
                        if (pendingFirstUnitId != null) activePendingValidTargets.first else emptySet()
                    else -> activePendingValidTargets.first
                }
            }
        }
        val highlightedTargetAllyIds by remember(activePendingCard, activePendingSpec, activePendingValidTargets, pendingFirstUnitId) {
            derivedStateOf {
                when {
                    activePendingCard == null || activePendingSpec == null -> emptySet()
                    activePendingSpec.targetType == TargetType.UNIT_PAIR ->
                        if (pendingFirstUnitId == null) activePendingValidTargets.second else emptySet()
                    activePendingSpec.targetType == TargetType.UNIT &&
                        activePendingSpec.targetSide == TargetSide.ALLY &&
                        activePendingSpec.targetCount >= 2 &&
                        pendingFirstUnitId != null ->
                        activePendingValidTargets.second - pendingFirstUnitId!!
                    else -> activePendingValidTargets.second
                }
            }
        }

        val onEnemyUnitClick: (UnitOnBoard) -> Unit = { unit ->
            inspectedHandCard = null
            if (activePendingCard != null && highlightedTargetEnemyIds.contains(unit.instanceId)) {
                val spec = activePendingCard.template.targeting
                when {
                    spec.targetType == TargetType.UNIT_PAIR -> {
                        val allyId = pendingFirstUnitId
                        if (allyId != null) {
                            dispatchTargetedCard(activePendingCard, "$allyId|${unit.instanceId}")
                            pendingTargetCard = null
                            pendingFirstUnitId = null
                        }
                    }
                    spec.targetCount >= 2 -> {
                        val enemyCount = highlightedTargetEnemyIds.size
                        val firstId = pendingFirstUnitId
                        when {
                            firstId == null && enemyCount <= 1 -> {
                                dispatchTargetedCard(activePendingCard, unit.instanceId)
                                pendingTargetCard = null
                                pendingFirstUnitId = null
                            }
                            firstId == null -> {
                                pendingFirstUnitId = unit.instanceId
                            }
                            firstId == unit.instanceId -> {
                                // Bấm lại mục tiêu #1 để bỏ chọn và chọn lại
                                pendingFirstUnitId = null
                            }
                            else -> {
                                dispatchTargetedCard(activePendingCard, "$firstId|${unit.instanceId}")
                                pendingTargetCard = null
                                pendingFirstUnitId = null
                            }
                        }
                    }
                    else -> {
                        dispatchTargetedCard(activePendingCard, unit.instanceId)
                        pendingTargetCard = null
                        pendingFirstUnitId = null
                    }
                }
            } else if (combat.priorityHolder == PriorityHolder.PLAYER &&
                combat.phase == CombatPhase.COMBAT_DECLARE_ATTACK_PHASE &&
                combat.selectedAttackerForChallenger != null
            ) {
                val activeChallengerId = combat.selectedAttackerForChallenger
                val activeChallengerUnit = combat.playerBoard.find { it.instanceId == activeChallengerId }
                val canPullTarget = activeChallengerUnit != null &&
                    (activeChallengerUnit.keywords.contains(Keyword.CHALLENGER) ||
                        unit.keywords.contains(Keyword.VULNERABLE) ||
                        unit.keywords.contains(Keyword.AGITATED))
                if (unit.template.type != CardType.LANDMARK && !unit.isStunned && !unit.isShackled && canPullTarget) {
                    onChallengeEnemyUnit(activeChallengerId, unit.instanceId)
                } else {
                    dragWarningText = "Không thể Thách Đấu mục tiêu này"
                }
            } else if (combat.priorityHolder == PriorityHolder.PLAYER &&
                combat.phase == CombatPhase.COMBAT_DECLARE_ATTACK_PHASE &&
                combat.challengedPairings.containsValue(unit.instanceId)
            ) {
                val pairedAtk = combat.challengedPairings.entries.firstOrNull { it.value == unit.instanceId }?.key
                if (pairedAtk != null) onClearChallenge(pairedAtk)
            } else if (combat.priorityHolder == PriorityHolder.PLAYER &&
                combat.phase == CombatPhase.COMBAT_DECLARE_BLOCK_PHASE &&
                !combat.playerInitiatedCombat &&
                !combat.blockCommitted &&
                combat.attackingUnitIds.contains(unit.instanceId)
            ) {
                if (combat.lockedBlockAttackerIds.contains(unit.instanceId)) {
                    dragWarningText = "Đơn vị bị Thách Đấu bắt buộc phải chặn"
                } else if (combat.blockPairings.containsKey(unit.instanceId)) {
                    onRemoveBlocker(unit.instanceId)
                } else {
                    onSelectEnemyAttackerForBlock(unit.instanceId)
                }
            } else {
                inspectedUnit = unit
            }
        }

        val onPlayerUnitClick: (UnitOnBoard) -> Unit = { unit ->
            inspectedHandCard = null
            if (activePendingCard != null && highlightedTargetAllyIds.contains(unit.instanceId)) {
                val spec = activePendingCard.template.targeting
                when {
                    spec.targetType == TargetType.UNIT_PAIR -> {
                        pendingFirstUnitId = unit.instanceId
                    }
                    spec.targetType == TargetType.UNIT && spec.targetSide == TargetSide.ALLY && spec.targetCount >= 2 -> {
                        val firstId = pendingFirstUnitId
                        when {
                            firstId == null -> pendingFirstUnitId = unit.instanceId
                            firstId == unit.instanceId -> pendingFirstUnitId = null
                            else -> {
                                dispatchTargetedCard(activePendingCard, "$firstId|${unit.instanceId}")
                                pendingTargetCard = null
                                pendingFirstUnitId = null
                            }
                        }
                    }
                    else -> {
                        dispatchTargetedCard(activePendingCard, unit.instanceId)
                        pendingTargetCard = null
                        pendingFirstUnitId = null
                    }
                }
            } else if (combat.priorityHolder == PriorityHolder.PLAYER) {
                when (combat.phase) {
                    CombatPhase.COMBAT_DECLARE_ATTACK_PHASE -> {
                        if (combat.playerHasAttackToken && combat.playerInitiatedCombat && combat.spellStack.isEmpty()) {
                            val isAttacking = combat.attackingUnitIds.contains(unit.instanceId)
                            val hasVulnerableTarget = combat.enemyBoard.any {
                                (it.keywords.contains(Keyword.VULNERABLE) || it.keywords.contains(Keyword.AGITATED)) &&
                                    it.template.type != CardType.LANDMARK &&
                                    !it.isStunned &&
                                    !it.isShackled
                            }
                            val canChallenge = (unit.keywords.contains(Keyword.CHALLENGER) &&
                                combat.enemyBoard.any { it.template.type != CardType.LANDMARK && !it.isStunned && !it.isShackled }) ||
                                hasVulnerableTarget
                            when {
                                isAttacking && combat.challengedPairings.containsKey(unit.instanceId) ->
                                    onClearChallenge(unit.instanceId)
                                isAttacking && canChallenge && combat.selectedAttackerForChallenger != unit.instanceId ->
                                    onSelectChallengerAttacker(unit.instanceId)
                                else -> onToggleAttacker(unit.instanceId)
                            }
                        } else {
                            inspectedUnit = unit
                        }
                    }
                    CombatPhase.COMBAT_DECLARE_BLOCK_PHASE -> {
                        if (!combat.playerInitiatedCombat && !combat.blockCommitted) {
                            val targetEnemy = combat.selectedEnemyAttackerForBlock
                                ?: combat.attackingUnitIds.firstOrNull { atkId ->
                                    val atk = combat.enemyBoard.find { it.instanceId == atkId }
                                    !combat.lockedBlockAttackerIds.contains(atkId) &&
                                        !combat.blockPairings.containsKey(atkId) &&
                                        atk != null &&
                                        unit.canBlockAttacker(atk)
                                }
                            if (targetEnemy != null && !combat.lockedBlockAttackerIds.contains(targetEnemy)) {
                                onAssignBlocker(targetEnemy, unit.instanceId)
                            } else {
                                inspectedUnit = unit
                            }
                        } else {
                            inspectedUnit = unit
                        }
                    }
                    else -> inspectedUnit = unit
                }
            } else {
                inspectedUnit = unit
            }
        }

        val currentDrag = activeDrag
        val activePreviewCard = (currentDrag as? ActiveDragState.HandCardDrag)?.card
            ?: activePendingCard
            ?: inspectedHandCard
        val activeManaPreview = remember(activePreviewCard, combat.playerMana, combat.playerSpellMana, combat.playerBoard) {
            activePreviewCard?.let { combat.previewManaPayment(it) }
        }
        val playerBenchHighlight = remember(currentDrag, combat) {
            when (currentDrag) {
                is ActiveDragState.HandCardDrag -> {
                    val c = currentDrag.card
                    val isUnit = c.template.type == CardType.UNIT || c.template.type == CardType.CHAMPION || c.template.type == CardType.LANDMARK
                    if (isUnit) {
                        if (combat.canPlayCard(c)) BattleBoardDropHighlight.VALID else BattleBoardDropHighlight.INVALID
                    } else BattleBoardDropHighlight.NONE
                }
                is ActiveDragState.CombatUnitDrag -> BattleBoardDropHighlight.VALID
                else -> BattleBoardDropHighlight.NONE
            }
        }
        val battlefieldHighlight = remember(currentDrag, combat) {
            when (currentDrag) {
                is ActiveDragState.HandCardDrag -> {
                    val c = currentDrag.card
                    if (combat.canPlayCard(c)) BattleBoardDropHighlight.VALID else BattleBoardDropHighlight.INVALID
                }
                is ActiveDragState.BenchUnitDrag -> {
                    val canMoveToField = combat.priorityHolder == PriorityHolder.PLAYER && when (combat.phase) {
                        CombatPhase.MAIN_ACTION_PHASE ->
                            combat.playerHasAttackToken && combat.spellStack.isEmpty() && currentDrag.unit.canAttack
                        CombatPhase.COMBAT_DECLARE_ATTACK_PHASE ->
                            combat.playerHasAttackToken && combat.playerInitiatedCombat && combat.spellStack.isEmpty() && currentDrag.unit.canAttack
                        CombatPhase.COMBAT_DECLARE_BLOCK_PHASE ->
                            !combat.playerInitiatedCombat && !combat.blockCommitted && currentDrag.unit.canBlock
                        else -> false
                    }
                    if (canMoveToField) BattleBoardDropHighlight.VALID else BattleBoardDropHighlight.INVALID
                }
                else -> BattleBoardDropHighlight.NONE
            }
        }

        // LAYER 1: Full-Bleed Freljord Frosted Ice & Carved Stone Battlefield + Glowing Metallic-Gold Centerline
        FreljordBattlefieldBackground(modifier = Modifier.fillMaxSize())

        // LAYER 2: Central Seamless BattleBoard (AI Bench on top rim, Ice Combat Arena centered on centerline, Player Bench on bottom rim)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = safeStart + vw(16.5f),
                    end = boardEndPadding,
                    top = boardTopInset,
                    bottom = boardBottomInset
                )
                .onGloballyPositioned { battleBoardBounds = it.boundsInRoot() }
        ) {
            BattleBoard(
                combat = combat,
                modifier = Modifier.fillMaxSize(),
                playerBenchHighlight = playerBenchHighlight,
                battlefieldHighlight = battlefieldHighlight,
                draggingBenchUnitId = (currentDrag as? ActiveDragState.BenchUnitDrag)?.unit?.instanceId,
                draggingCombatUnitId = (currentDrag as? ActiveDragState.CombatUnitDrag)?.unit?.instanceId,
                isDraggingBenchBlocker = currentDrag is ActiveDragState.BenchUnitDrag &&
                    combat.phase == CombatPhase.COMBAT_DECLARE_BLOCK_PHASE &&
                    !combat.playerInitiatedCombat,
                draggedBenchUnit = (currentDrag as? ActiveDragState.BenchUnitDrag)?.unit,
                draggedCombatUnit = (currentDrag as? ActiveDragState.CombatUnitDrag)?.unit,
                tileWidthOverride = unitTileWidth,
                tileHeightOverride = unitTileHeight,
                combatTileWidthOverride = combatTileWidth,
                combatTileHeightOverride = combatTileHeight,
                unitGapOverride = unitGap,
                statFontSizeOverride = statFontSize,
                descFontSizeOverride = descFontSize,
                highlightedTargetEnemyIds = highlightedTargetEnemyIds,
                highlightedTargetAllyIds = highlightedTargetAllyIds,
                preselectedTargetIds = remember(activePendingCard, pendingFirstUnitId) {
                    pendingFirstUnitId?.takeIf { activePendingCard != null }?.let { setOf(it) } ?: emptySet()
                },
                onPlayerBenchBoundsChanged = { playerBenchBounds = it },
                onSharedBattlefieldBoundsChanged = { sharedBattlefieldBounds = it },
                onEnemyAttackerBoundsChanged = { id, rect -> enemyAttackerBounds[id] = rect },
                onEnemyBenchUnitBoundsChanged = { id, rect -> enemyUnitBounds[id] = rect },
                onPlayerUnitBoundsChanged = { id, rect -> playerUnitBounds[id] = rect },
                onPlayerUnitClick = onPlayerUnitClick,
                onEnemyUnitClick = onEnemyUnitClick,
                onUnitLongClick = { inspectedUnit = it },
                onBenchUnitDragStart = { unit, ptr ->
                    inspectedHandCard = null
                    activeDrag = ActiveDragState.BenchUnitDrag(unit, ptr)
                },
                onBenchUnitDrag = { unit, ptr -> activeDrag = ActiveDragState.BenchUnitDrag(unit, ptr) },
                onBenchUnitDragEnd = { unit, ptr -> handleBenchUnitDrop(unit, ptr) },
                onCombatUnitDragStart = { unit, ptr -> activeDrag = ActiveDragState.CombatUnitDrag(unit, ptr) },
                onCombatUnitDrag = { unit, ptr -> activeDrag = ActiveDragState.CombatUnitDrag(unit, ptr) },
                onCombatUnitDragEnd = { unit, ptr -> handleCombatUnitDrop(unit, ptr) },
                onResolveStack = onResolveStack
            )
        }

        // LAYER 3: Top-Left Opponent Nameplate + Hand Count + Match Info + Enemy Fanned Hand & Deck
        EnemyTopLeftHudBar(
            combat = combat,
            safeStart = safeStart,
            safeTop = safeTop,
            maxEnemyNameWidth = vw(12f),
            fannedCardWidth = vh(4.4f).coerceIn(16.dp, 24.dp),
            fannedCardHeight = vh(6.2f).coerceIn(22.dp, 32.dp),
            enemyDeckWidth = vh(4.2f).coerceIn(16.dp, 24.dp),
            enemyDeckHeight = vh(5.8f).coerceIn(22.dp, 30.dp),
            descFontSize = descFontSize,
            onShowPowerInfo = { showPowerInfo = true },
            onShowMatchInfo = { showMatchInfoDialog = true }
        )

        // LAYER 4: Top-Right Compact PoC Status Pill (⚡ Power, Foe Mana, Round, Forfeit)
        EnemyTopRightStatusPill(
            combat = combat,
            safeEnd = safeEnd,
            safeTop = safeTop,
            maxPowerTitleWidth = vw(14f),
            descFontSize = descFontSize,
            onShowPowerInfo = { showPowerInfo = true },
            onRequestForfeit = { showForfeitConfirm = true }
        )

        // LAYER 5: Built-in Arena Nexuses (Top-Left Red Enemy Nexus & Bottom-Left Blue Player Nexus) + Centerline Scroll Log Button
        ArenaBoardNexusOverlay(
            enemyHp = combat.enemyNexusHp,
            enemyMaxHp = combat.enemyMaxHp,
            enemyHitDelta = enemyNexusDelta,
            playerHp = combat.playerNexusHp,
            playerMaxHp = combat.playerMaxHp,
            playerHitDelta = playerNexusDelta,
            onEnemyNexusBoundsChanged = { enemyNexusBounds = it },
            onPlayerNexusBoundsChanged = { playerNexusBounds = it },
            onEnemyNexusClick = {
                val pending = pendingTargetCard
                if (pending != null &&
                    pending.template.targeting.targetType == TargetType.UNIT_OR_NEXUS &&
                    (pending.template.targeting.targetSide == TargetSide.ENEMY ||
                        pending.template.targeting.targetSide == TargetSide.ANY)
                ) {
                    dispatchTargetedCard(pending, "ENEMY_NEXUS")
                    pendingTargetCard = null
                    pendingFirstUnitId = null
                } else {
                    showPowerInfo = true
                }
            },
            onPlayerNexusClick = {
                val pending = pendingTargetCard
                if (pending != null &&
                    pending.template.targeting.targetType == TargetType.UNIT_OR_NEXUS &&
                    (pending.template.targeting.targetSide == TargetSide.ALLY ||
                        pending.template.targeting.targetSide == TargetSide.ANY)
                ) {
                    dispatchTargetedCard(pending, "PLAYER_NEXUS")
                    pendingTargetCard = null
                    pendingFirstUnitId = null
                } else {
                    showMatchInfoDialog = true
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .zIndex(21f)
        )

        // Square Carved-Gold Scroll Log Button directly on left end of golden centerline
        CenterlineScrollButton(
            size = vh(10.5f).coerceIn(38.dp, 48.dp),
            onClick = { showLogDialog = true },
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = safeStart + vw(1.2f))
                .zIndex(22f)
        )

        // LAYER 6: Bottom-Left Player Nameplate + PoC Powers + Emote + Stacked Deck Pile + Graveyard
        PlayerBottomLeftHudBar(
            combat = combat,
            championName = championName,
            activeEmote = activeEmote,
            safeStart = safeStart,
            safeBottom = safeBottom,
            playerDeckWidth = vh(7.2f).coerceIn(26.dp, 38.dp),
            playerDeckHeight = vh(10.0f).coerceIn(36.dp, 52.dp),
            descFontSize = descFontSize,
            onShowMatchInfo = { showMatchInfoDialog = true },
            onToggleEmotePicker = { showEmotePicker = !showEmotePicker },
            onShowGraveyard = { showGraveyardDialog = true }
        )

        // LAYER 7: Right-Edge Iconic Circular Pass/Action & Mechanical Mana Dial (aligned over img_board_arena_bg orb)
        RightManaActionDial(
            combat = combat,
            dialWidth = dialWidth,
            dialHeight = dialHeight,
            actionDiameter = actionDiameter,
            descFontSize = descFontSize,
            statFontSize = statFontSize,
            onEnterAttack = onEnterAttack,
            onCancelAttack = onCancelAttack,
            onCommitAttack = onCommitAttack,
            onCommitBlock = onCommitBlock,
            onPassTurn = onPassTurn,
            manaPreview = activeManaPreview,
            spentRegularIndices = spentRegularIndices,
            spentSpellIndices = spentSpellIndices,
            spendAnimProgress = spendPulseProgress.value,
            refillProgress = refillProgress.value,
            conversionVisual = conversionVisual,
            onManaPlaqueClick = { showManaDetailDialog = true },
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = dialEndPadding)
                .zIndex(38f)
        )

        // LAYER 7B: Center-Screen Turn & Combat Phase Banner (Tới lượt bạn / Tới lượt đối thủ / Tấn công / Phòng thủ)
        CenterTurnPhaseBannerOverlay(combat = combat)

        // LAYER 8: Two-State Player Hand Overlay (Collapsed BottomEnd stack <-> Expanded BottomCenter fan)
        val isPlayerTurnForHand = combat.priorityHolder == PriorityHolder.PLAYER && combat.phase != CombatPhase.GAME_OVER
        PlayerHandOverlay(
            cards = combat.playerHand,
            cardKey = { it.instanceId },
            isExpanded = isHandExpanded,
            onExpandedChange = { expanded ->
                isHandExpanded = expanded
                if (!expanded) {
                    inspectedHandCard = null
                }
            },
            canDragCards = isPlayerTurnForHand,
            draggingCardKey = (currentDrag as? ActiveDragState.HandCardDrag)?.card?.instanceId,
            rightCollapsedMargin = maxOf(16.dp, dialWidth * 0.18f),
            bottomCollapsedMargin = 6.dp,
            onCardDragStart = { card, ptr ->
                inspectedHandCard = null
                activeDrag = ActiveDragState.HandCardDrag(card, ptr, ptr)
            },
            onCardDrag = { card, ptr ->
                val startPtr = (activeDrag as? ActiveDragState.HandCardDrag)?.startPointerInRoot ?: ptr
                activeDrag = ActiveDragState.HandCardDrag(card, ptr, startPtr)
            },
            onCardDragEnd = { card, ptr -> handleHandCardDrop(card, ptr) },
            modifier = Modifier
                .fillMaxSize()
                .padding(start = safeStart, end = safeEnd, bottom = safeBottom)
                .zIndex(if (isHandExpanded) 42f else 25f)
        ) { handCard, expanded, isDragging, cardW, cardH ->
            HandCardView(
                handCard = handCard,
                effectiveCost = combat.effectivePlayCost(handCard),
                playable = combat.canPlayCard(handCard),
                isFocused = expanded && inspectedHandCard?.instanceId == handCard.instanceId,
                cardWidth = cardW,
                cardHeight = cardH,
                descFontSize = descFontSize,
                statFontSize = statFontSize,
                fanAngle = 0f,
                fanLiftY = 0.dp,
                isDragging = isDragging,
                enablePressElevation = expanded,
                showDetails = expanded || isDragging || handCard.instanceId == combat.playerHand.lastOrNull()?.instanceId,
                isFleeting = combat.effectiveIsFleeting(handCard),
                isLeveledUp = handCard.template.isChampion && combat.leveledUpPlayerChampionIds.contains(handCard.template.id),
                spellSpeedOverride = combat.effectiveSpellSpeed(handCard.template),
                testTag = "hand_card_${handCard.template.id}",
                onClick = {
                    if (!expanded) {
                        inspectedUnit = null
                        isHandExpanded = true
                    } else {
                        inspectedUnit = null
                        inspectHandDetailOnly = combat.priorityHolder != PriorityHolder.PLAYER
                        inspectedHandCard = if (inspectedHandCard?.instanceId == handCard.instanceId) null else handCard
                    }
                },
                onLongClick = {
                    if (!expanded) {
                        inspectedUnit = null
                        isHandExpanded = true
                    } else {
                        inspectedUnit = null
                        inspectHandDetailOnly = true
                        inspectedHandCard = handCard
                    }
                }
            )
        }

        // Targeting Prompt, Drag Mana Preview, Warning Toast & Floating Drag Preview Overlays
        TargetingAndDragOverlays(
            combat = combat,
            activePendingCard = activePendingCard,
            pendingFirstUnitId = pendingFirstUnitId,
            currentDrag = currentDrag,
            inspectedHandCard = inspectedHandCard,
            dragWarningText = dragWarningText,
            rootOrigin = rootOrigin,
            safeTop = safeTop,
            promptTopOffset = vh(8.5f),
            previewTopWhenPrompt = vh(15.5f),
            previewTopDefault = vh(8.5f),
            warningBottomOffset = vh(24f),
            handCardWidth = handCardWidth,
            handCardHeight = handCardHeight,
            unitTileWidth = unitTileWidth,
            unitTileHeight = unitTileHeight,
            combatTileWidth = combatTileWidth,
            combatTileHeight = combatTileHeight,
            dragExpandThresholdY = maxHeight - boardBottomInset - unitTileHeight * 1.15f,
            descFontSize = descFontSize,
            statFontSize = statFontSize,
            onConfirmSingleTarget = { card, firstId ->
                dispatchTargetedCard(card, firstId)
                pendingTargetCard = null
                pendingFirstUnitId = null
            },
            onTargetEnemyNexus = { card ->
                dispatchTargetedCard(card, "ENEMY_NEXUS")
                pendingTargetCard = null
                pendingFirstUnitId = null
            },
            onTargetPlayerNexus = { card ->
                dispatchTargetedCard(card, "PLAYER_NEXUS")
                pendingTargetCard = null
                pendingFirstUnitId = null
            },
            onCancelPendingTarget = {
                pendingTargetCard = null
                pendingFirstUnitId = null
            },
            onCancelChallenger = { onSelectChallengerAttacker(null) }
        )

        // Tactile 6.5% Film Grain Overlay across the battlefield & cards
        FilmGrainOverlay(
            alpha = 0.065f,
            modifier = Modifier
                .fillMaxSize()
                .zIndex(50f)
        )

        // Hand Card Inspect / Quick-Play Overlay
        inspectedHandCard?.let { card ->
            val inspectPreview = combat.previewManaPayment(card)
            HandCardInspectOverlay(
                card = card,
                canPlay = inspectPreview.canPlay,
                effectiveCost = inspectPreview.cardCost,
                detailOnly = inspectHandDetailOnly,
                minWidth = vw(28f),
                maxWidth = vw(42f),
                buttonHeight = maxOf(48.dp, vh(7f)),
                offsetY = -vh(5f),
                padH = vw(1.2f),
                padV = vh(1f),
                descFontSize = descFontSize,
                manaPreview = inspectPreview,
                isFleeting = combat.effectiveIsFleeting(card),
                isLeveledUp = card.template.isChampion && combat.leveledUpPlayerChampionIds.contains(card.template.id),
                spellSpeedOverride = combat.effectiveSpellSpeed(card.template),
                onPlay = {
                    triggerCardPlayOrTargeting(card, null)
                    inspectedHandCard = null
                    isHandExpanded = false
                },
                onDismiss = { inspectedHandCard = null }
            )
        }

        // Board Unit Inspect Side Popup
        inspectedUnit?.let { unit ->
            UnitInspectOverlay(
                unit = unit,
                sidePadding = vw(16f),
                minWidth = vw(26f),
                maxWidth = vw(36f),
                padH = vw(1.2f),
                padV = vh(0.8f),
                descFontSize = descFontSize,
                onDismiss = { inspectedUnit = null }
            )
        }

        // Emote Picker Overlay
        if (showEmotePicker) {
            EmotePickerOverlay(
                safeStartPadding = safeStart + vw(3f),
                bottomPadding = safeBottom + vh(11f),
                descFontSize = descFontSize,
                onSelectEmote = { emote ->
                    activeEmote = emote
                    showEmotePicker = false
                },
                onDismiss = { showEmotePicker = false }
            )
        }

        // Spell & Skill Cast / Impact VFX Overlay (non-touch-blocking)
        SpellSkillEffectOverlay(
            events = activeSpellVfx,
            topBannerOffset = safeTop + vh(8.5f),
            onFinished = { finishedId ->
                activeSpellVfx.removeAll { it.id == finishedId }
            },
            modifier = Modifier
                .fillMaxSize()
                .zIndex(74f)
        )

        // Tahm Kench Lv2 Obliterate Enemies & Release Allies Board VFX Overlay
        TahmFeastReleaseOverlay(
            events = activeTahmFeastVfx,
            resolveUnitNorm = { unitId -> resolveSingleTargetNorm(unitId) },
            onFinished = { finishedId ->
                activeTahmFeastVfx.removeAll { it.id == finishedId }
            },
            modifier = Modifier
                .fillMaxSize()
                .zIndex(75f)
        )

        // Champion Level-Up (Lv2) Showcase Overlay Animation
        activeLevelUpBanner?.let { leveledChamp ->
            ChampionLevelUpBannerOverlay(
                unit = leveledChamp,
                tahmFeastSummary = if (leveledChamp.template.id == "card_tahm_kench") activeTahmLevelUpSummary else null,
                onDismiss = {
                    activeLevelUpBanner = null
                    activeTahmLevelUpSummary = null
                }
            )
        }
    }

    if (showPowerInfo) {
        EnemyPowerDialog(combat = combat, onDismiss = { showPowerInfo = false })
    }
    if (showLogDialog) {
        CombatLogDialog(combat = combat, onDismiss = { showLogDialog = false })
    }
    if (showGraveyardDialog) {
        GraveyardDialog(combat = combat, onDismiss = { showGraveyardDialog = false })
    }
    if (showMatchInfoDialog) {
        MatchInfoDialog(combat = combat, onDismiss = { showMatchInfoDialog = false })
    }
    if (showManaDetailDialog) {
        ManaDetailDialog(combat = combat, onDismiss = { showManaDetailDialog = false })
    }
    if (showForfeitConfirm) {
        ForfeitConfirmDialog(
            onConfirmForfeit = {
                showForfeitConfirm = false
                onAbandonRun()
            },
            onDismiss = { showForfeitConfirm = false }
        )
    }
    combat.pendingTransformChoice?.let { choice ->
        FollowerTransformChoiceDialog(
            optionCardIds = choice.optionCardIds,
            onChoose = onChooseFollowerTransform
        )
    }
    combat.pendingHandShuffleChoice?.let { choice ->
        val candidates = combat.playerHand.filter { it.instanceId in choice.candidateInstanceIds }
        if (candidates.isNotEmpty()) {
            HandShuffleChoiceDialog(
                title = choice.sourceSpellName,
                handCards = candidates,
                onChoose = onChooseHandCardToShuffle
            )
        }
    }
    CombatGameOverDialog(
        combat = combat,
        revivesRemaining = revivesRemaining,
        onVictoryContinue = onVictoryContinue,
        onUseRevive = onUseRevive,
        onAcceptDefeat = onAcceptDefeat
    )
}
