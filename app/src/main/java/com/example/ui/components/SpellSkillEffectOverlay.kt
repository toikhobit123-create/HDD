package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.CardEffectType
import com.example.model.CardTemplate
import com.example.model.Keyword
import com.example.model.SpellSpeed
import com.example.model.UnitOnBoard
import com.example.ui.theme.ArcaneCyan
import com.example.ui.theme.BgDeep
import com.example.ui.theme.CrimsonNexus
import com.example.ui.theme.EmeraldHeal
import com.example.ui.theme.EpicViolet
import com.example.ui.theme.HextechGold
import com.example.ui.theme.HextechGoldBright
import com.example.ui.theme.InterFontFamily
import com.example.ui.theme.LegendaryAmber
import com.example.ui.theme.ParchmentWhite
import com.example.ui.theme.PlusJakartaSansFamily
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Immutable
data class SpellSkillVfxEvent(
    val id: String,
    val card: CardTemplate,
    val sourceIsPlayer: Boolean,
    val targetCenterNorm: Offset? = null,
    val extraTargetNorms: List<Offset> = emptyList(),
    val isSkill: Boolean = card.spellSpeed == SpellSpeed.SKILL
)

private enum class SpellVisualStyle {
    BLIZZARD_AOE,
    FROST_TARGET,
    ARCANE_PROJECTILE,
    TEMPEST_LIGHTNING,
    SHIELD_GOLDEN_BUFF,
    ABYSSAL_CAPTURE,
    SEISMIC_COSMIC
}

private fun visualStyleFor(card: CardTemplate): SpellVisualStyle = when {
    card.id == "skill_glacial_storm" ||
        card.id == "card_wings_of_cryophoenix" ||
        card.id == "card_crystal_stormbird" ||
        card.effectType == CardEffectType.GLACIAL_STORM_SKILL ||
        card.effectType == CardEffectType.WINGS_OF_CRYOPHOENIX -> SpellVisualStyle.BLIZZARD_AOE

    card.id == "card_icevale_archer" ||
        card.effectType == CardEffectType.FROSTBITE_TARGET ||
        card.effectType == CardEffectType.FROSTBITE_TWO ||
        card.effectType == CardEffectType.ANIVIA_CHAMPION_SPELL -> SpellVisualStyle.FROST_TARGET

    card.id == "card_flame_eyed_caprine" ||
        card.effectType == CardEffectType.DEAL_DAMAGE_ANY ||
        card.effectType == CardEffectType.FINAL_SPARK_DAMAGE ||
        card.effectType == CardEffectType.DEAL_DAMAGE_NEXUS ||
        card.effectType == CardEffectType.DEAL_DAMAGE_UNIT_AND_NEXUS -> SpellVisualStyle.ARCANE_PROJECTILE

    card.effectType == CardEffectType.STUN_TARGET ||
        card.effectType == CardEffectType.RECALL_OR_STUN -> SpellVisualStyle.TEMPEST_LIGHTNING

    card.effectType == CardEffectType.ACQUIRED_TASTE_CAPTURE ||
        card.effectType == CardEffectType.BAYOU_BRUNCH_CAPTURE -> SpellVisualStyle.ABYSSAL_CAPTURE

    card.effectType == CardEffectType.GIVE_BARRIER_AND_DRAW ||
        card.effectType == CardEffectType.LUX_CHAMPION_SPELL ||
        card.effectType == CardEffectType.FOR_DEMACIA_BUFF ||
        card.effectType == CardEffectType.RALLY_AND_SHIELD ||
        card.effectType == CardEffectType.RALLY ||
        card.effectType == CardEffectType.FREE_ATTACK ||
        card.effectType == CardEffectType.SINGLE_COMBAT_STRIKE ||
        card.effectType == CardEffectType.PLANT_CHIMES -> SpellVisualStyle.SHIELD_GOLDEN_BUFF

    else -> SpellVisualStyle.SEISMIC_COSMIC
}

private fun accentColorFor(card: CardTemplate, style: SpellVisualStyle, sourceIsPlayer: Boolean): Color = when (style) {
    SpellVisualStyle.BLIZZARD_AOE,
    SpellVisualStyle.FROST_TARGET -> ArcaneCyan
    SpellVisualStyle.ARCANE_PROJECTILE -> when {
        card.id == "card_final_spark" -> HextechGoldBright
        card.id == "card_super_mega_rocket" || card.id == "card_flame_eyed_caprine" -> LegendaryAmber
        !sourceIsPlayer -> CrimsonNexus
        else -> Color(0xFF38BDF8)
    }
    SpellVisualStyle.TEMPEST_LIGHTNING -> Color(0xFF5EEAD4)
    SpellVisualStyle.SHIELD_GOLDEN_BUFF -> HextechGoldBright
    SpellVisualStyle.ABYSSAL_CAPTURE -> Color(0xFF14B8A6)
    SpellVisualStyle.SEISMIC_COSMIC -> if (card.effectType == CardEffectType.DRAIN) EmeraldHeal else EpicViolet
}

@Composable
fun SpellSkillEffectOverlay(
    events: List<SpellSkillVfxEvent>,
    topBannerOffset: Dp,
    onFinished: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (events.isEmpty()) return

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("spell_skill_vfx_overlay")
    ) {
        events.forEachIndexed { index, event ->
            key(event.id) {
                SpellSkillVfxLayer(
                    event = event,
                    topBannerOffset = topBannerOffset + (index * 46).dp,
                    onFinished = onFinished
                )
            }
        }
    }
}

private fun computeFadeAlpha(p: Float): Float = when {
    p < 0.14f -> (0.15f + (p / 0.14f) * 0.85f).coerceIn(0f, 1f)
    p > 0.72f -> ((1f - p) / 0.28f).coerceIn(0f, 1f)
    else -> 1f
}

@Composable
private fun SpellSkillVfxLayer(
    event: SpellSkillVfxEvent,
    topBannerOffset: Dp,
    onFinished: (String) -> Unit
) {
    val progress = remember(event.id) { Animatable(0f) }
    val bannerScale = remember(event.id) { Animatable(0.76f) }

    LaunchedEffect(event.id) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 900, easing = FastOutSlowInEasing)
        )
        onFinished(event.id)
    }
    LaunchedEffect(event.id) {
        bannerScale.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium
            )
        )
    }

    val style = remember(event.card.id, event.card.effectType) { visualStyleFor(event.card) }
    val accent = remember(event.card.id, style, event.sourceIsPlayer) {
        accentColorFor(event.card, style, event.sourceIsPlayer)
    }
    val isFullBoardBlizzard = remember(event.card.id) {
        event.card.id == "card_wings_of_cryophoenix" || event.card.id == "card_crystal_stormbird"
    }
    val isClash = event.card.effectType == CardEffectType.SINGLE_COMBAT_STRIKE

    Box(modifier = Modifier.fillMaxSize()) {
        // 1. Full-board elemental / arcane Canvas animation (drawWithCache avoids per-frame allocations)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val diamondPath = Path()
                    val w = size.width
                    val h = size.height
                    val defaultTarget = if (event.sourceIsPlayer) {
                        Offset(w * 0.52f, h * 0.28f)
                    } else {
                        Offset(w * 0.52f, h * 0.72f)
                    }
                    val minX = w * 0.12f
                    val maxX = w * 0.88f
                    val minY = h * 0.12f
                    val maxY = h * 0.88f
                    val targetPt = event.targetCenterNorm?.let { norm ->
                        Offset(
                            x = (norm.x * w).coerceIn(minX, maxX),
                            y = (norm.y * h).coerceIn(minY, maxY)
                        )
                    } ?: defaultTarget
                    val allTargets = ArrayList<Offset>(1 + event.extraTargetNorms.size).apply {
                        add(targetPt)
                        event.extraTargetNorms.forEach { norm ->
                            add(
                                Offset(
                                    x = (norm.x * w).coerceIn(minX, maxX),
                                    y = (norm.y * h).coerceIn(minY, maxY)
                                )
                            )
                        }
                    }
                    val originPt = if (event.card.spellSpeed == SpellSpeed.FAST ||
                        event.card.spellSpeed == SpellSpeed.SLOW ||
                        event.isSkill
                    ) {
                        Offset(w * 0.18f, h * 0.50f)
                    } else {
                        Offset(
                            x = w * 0.50f,
                            y = if (event.sourceIsPlayer) h * 0.86f else h * 0.14f
                        )
                    }

                    onDrawBehind {
                        if (size.width <= 1f || size.height <= 1f) return@onDrawBehind
                        val p = progress.value
                        val fadeAlpha = computeFadeAlpha(p)

                        when (style) {
                            SpellVisualStyle.BLIZZARD_AOE -> drawBlizzardAoeVfx(
                                p = p,
                                alpha = fadeAlpha,
                                accent = accent,
                                targetEnemyHalf = event.sourceIsPlayer,
                                fullBoard = isFullBoardBlizzard,
                                reusablePath = diamondPath
                            )
                            SpellVisualStyle.FROST_TARGET -> {
                                for (idx in allTargets.indices) {
                                    drawFrostTargetVfx(
                                        p = p,
                                        alpha = fadeAlpha,
                                        target = allTargets[idx],
                                        accent = accent,
                                        reusablePath = diamondPath
                                    )
                                }
                            }
                            SpellVisualStyle.ARCANE_PROJECTILE -> {
                                for (idx in allTargets.indices) {
                                    drawArcaneProjectileVfx(
                                        p = p,
                                        alpha = fadeAlpha,
                                        origin = originPt,
                                        target = allTargets[idx],
                                        accent = accent
                                    )
                                }
                            }
                            SpellVisualStyle.TEMPEST_LIGHTNING -> {
                                for (idx in allTargets.indices) {
                                    drawTempestVfx(
                                        p = p,
                                        alpha = fadeAlpha,
                                        target = allTargets[idx],
                                        accent = accent
                                    )
                                }
                            }
                            SpellVisualStyle.SHIELD_GOLDEN_BUFF -> {
                                for (idx in allTargets.indices) {
                                    drawGoldenShieldVfx(
                                        p = p,
                                        alpha = fadeAlpha,
                                        target = allTargets[idx],
                                        accent = accent,
                                        isClash = isClash
                                    )
                                }
                            }
                            SpellVisualStyle.ABYSSAL_CAPTURE -> {
                                val victimPt = targetPt
                                val captorPt = allTargets.getOrNull(1)
                                drawAbyssalCaptureVfx(
                                    p = p,
                                    alpha = fadeAlpha,
                                    victim = victimPt,
                                    captor = captorPt,
                                    accent = accent
                                )
                            }
                            SpellVisualStyle.SEISMIC_COSMIC -> {
                                for (idx in allTargets.indices) {
                                    drawSeismicCosmicVfx(
                                        p = p,
                                        alpha = fadeAlpha,
                                        target = allTargets[idx],
                                        accent = accent
                                    )
                                }
                            }
                        }
                    }
                }
        )

        // 2. Non-touch-blocking Spell/Skill Cast Banner Crest near upper center
        val badgeText = if (event.isSkill || event.card.spellSpeed == SpellSpeed.SKILL) {
            "KỸ NĂNG"
        } else {
            event.card.spellSpeed.displayName.uppercase()
        }
        val portraitRes = cardPortraitRes(event.card.id)
        val ownerBorder = if (event.sourceIsPlayer) accent else CrimsonNexus

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = topBannerOffset)
                .testTag("spell_skill_vfx_${event.card.id}")
                .graphicsLayer {
                    scaleX = bannerScale.value
                    scaleY = bannerScale.value
                    alpha = computeFadeAlpha(progress.value)
                }
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xEB0B1526))
                .border(1.8.dp, ownerBorder, RoundedCornerShape(24.dp))
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF172742))
                    .border(1.3.dp, HextechGoldBright, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (portraitRes != null) {
                    val isFullFrame = isFullFrameCardArt(event.card.id)
                    Image(
                        painter = painterResource(id = portraitRes),
                        contentDescription = null,
                        contentScale = if (isFullFrame) ContentScale.Fit else ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (isFullFrame) Modifier.padding(2.dp) else Modifier)
                    )
                } else {
                    val iconVector = when (style) {
                        SpellVisualStyle.BLIZZARD_AOE, SpellVisualStyle.FROST_TARGET -> Icons.Default.AcUnit
                        SpellVisualStyle.SHIELD_GOLDEN_BUFF -> Icons.Default.Shield
                        SpellVisualStyle.ARCANE_PROJECTILE, SpellVisualStyle.TEMPEST_LIGHTNING -> Icons.Default.Bolt
                        SpellVisualStyle.ABYSSAL_CAPTURE, SpellVisualStyle.SEISMIC_COSMIC -> Icons.Default.AutoAwesome
                    }
                    Icon(
                        imageVector = iconVector,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = event.card.name,
                    style = fantasyHeadingStyle(12.5.sp, ParchmentWhite),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = badgeText,
                        fontFamily = InterFontFamily,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = accent
                    )
                    if (event.card.keywords.contains(Keyword.ELEMENTAL)) {
                        Text(
                            text = "• NGUYÊN TỐ",
                            fontFamily = InterFontFamily,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = HextechGoldBright
                        )
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawBlizzardAoeVfx(
    p: Float,
    alpha: Float,
    accent: Color,
    targetEnemyHalf: Boolean,
    fullBoard: Boolean,
    reusablePath: Path
) {
    val zoneCenterY = when {
        fullBoard -> size.height * 0.50f
        targetEnemyHalf -> size.height * 0.29f
        else -> size.height * 0.71f
    }
    val zoneCenter = Offset(size.width * 0.50f, zoneCenterY)
    val sweepRadius = size.maxDimension * (0.20f + 0.56f * p)

    // Frosty icy aura wash over target arena
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.28f * alpha),
                accent.copy(alpha = 0.34f * alpha),
                Color.Transparent
            ),
            center = zoneCenter,
            radius = sweepRadius
        ),
        radius = sweepRadius,
        center = zoneCenter
    )

    // Sweeping blizzard wind arcs across the lane
    for (i in 0 until 4) {
        val yOffset = zoneCenterY + (i - 1.5f) * (size.height * 0.085f)
        val sweepStartX = -size.width * 0.15f + size.width * 0.95f * p
        val sweepEndX = sweepStartX + size.width * 0.38f
        drawLine(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    accent.copy(alpha = 0.68f * alpha),
                    Color.White.copy(alpha = 0.85f * alpha),
                    Color.Transparent
                ),
                startX = sweepStartX,
                endX = sweepEndX
            ),
            start = Offset(sweepStartX, yOffset + 12.dp.toPx()),
            end = Offset(sweepEndX, yOffset - 12.dp.toPx()),
            strokeWidth = (4.5f - i * 0.6f).dp.toPx(),
            cap = StrokeCap.Round
        )
    }

    // Concentric crystal frost shockwaves
    val ring1R = size.minDimension * (0.14f + 0.62f * p)
    val ring2R = size.minDimension * (0.06f + 0.44f * p)
    drawCircle(
        color = accent.copy(alpha = 0.72f * alpha),
        radius = ring1R,
        center = zoneCenter,
        style = Stroke(width = 4.dp.toPx())
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.75f * alpha),
        radius = ring2R,
        center = zoneCenter,
        style = Stroke(width = 2.2.dp.toPx())
    )

    // 16 bursting ice crystal shards
    val shardCount = 16
    for (i in 0 until shardCount) {
        val angle = (i * (360f / shardCount) + p * 42f) * (PI.toFloat() / 180f)
        val dist = size.minDimension * (0.09f + (0.38f + (i % 3) * 0.10f) * p)
        val cx = zoneCenter.x + cos(angle) * dist
        val cy = zoneCenter.y + sin(angle) * dist * 0.65f
        val shardLen = (9f + (i % 3) * 4f).dp.toPx() * (1f - p * 0.35f)
        drawIceDiamond(
            path = reusablePath,
            center = Offset(cx, cy),
            angleRad = angle,
            length = shardLen,
            color = if (i % 2 == 0) Color.White.copy(alpha = 0.90f * alpha) else accent.copy(alpha = 0.85f * alpha)
        )
    }
}

private fun DrawScope.drawFrostTargetVfx(
    p: Float,
    alpha: Float,
    target: Offset,
    accent: Color,
    reusablePath: Path
) {
    val ringR = size.minDimension * (0.05f + 0.22f * p)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color.White.copy(alpha = 0.42f * alpha), accent.copy(alpha = 0.25f * alpha), Color.Transparent),
            center = target,
            radius = ringR * 1.4f
        ),
        radius = ringR * 1.4f,
        center = target
    )
    drawCircle(
        color = accent.copy(alpha = 0.85f * alpha),
        radius = ringR,
        center = target,
        style = Stroke(width = 3.5.dp.toPx())
    )
    for (i in 0 until 8) {
        val angle = (i * 45f - p * 35f) * (PI.toFloat() / 180f)
        val dist = size.minDimension * (0.18f * (1f - p * 0.65f))
        val pos = Offset(target.x + cos(angle) * dist, target.y + sin(angle) * dist)
        drawIceDiamond(
            path = reusablePath,
            center = pos,
            angleRad = angle,
            length = 11.dp.toPx(),
            color = if (i % 2 == 0) Color.White.copy(alpha = 0.92f * alpha) else accent.copy(alpha = 0.88f * alpha)
        )
    }
}

private fun DrawScope.drawArcaneProjectileVfx(
    p: Float,
    alpha: Float,
    origin: Offset,
    target: Offset,
    accent: Color
) {
    val travelP = (p / 0.45f).coerceIn(0f, 1f)
    val impactP = ((p - 0.32f) / 0.68f).coerceIn(0f, 1f)

    // Comet / beam path from origin to target
    val head = Offset(
        x = origin.x + (target.x - origin.x) * travelP,
        y = origin.y + (target.y - origin.y) * travelP
    )
    val tailP = (travelP - 0.35f).coerceIn(0f, 1f)
    val tail = Offset(
        x = origin.x + (target.x - origin.x) * tailP,
        y = origin.y + (target.y - origin.y) * tailP
    )
    val beamAlpha = (1f - impactP * 0.85f) * alpha
    if (beamAlpha > 0.02f) {
        drawLine(
            brush = Brush.linearGradient(
                colors = listOf(Color.Transparent, accent.copy(alpha = 0.85f * beamAlpha), Color.White.copy(alpha = beamAlpha)),
                start = tail,
                end = head
            ),
            start = tail,
            end = head,
            strokeWidth = 7.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawCircle(
            color = Color.White.copy(alpha = beamAlpha),
            radius = 8.dp.toPx(),
            center = head
        )
    }

    // Impact shockwave & spark burst
    if (impactP > 0f) {
        val burstR = size.minDimension * (0.04f + 0.26f * impactP)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = 0.55f * alpha), accent.copy(alpha = 0.35f * alpha), Color.Transparent),
                center = target,
                radius = burstR * 1.35f
            ),
            radius = burstR * 1.35f,
            center = target
        )
        drawCircle(
            color = accent.copy(alpha = 0.85f * (1f - impactP * 0.5f) * alpha),
            radius = burstR,
            center = target,
            style = Stroke(width = 4.dp.toPx())
        )
        for (i in 0 until 10) {
            val angle = (i * 36f) * (PI.toFloat() / 180f)
            val innerR = burstR * 0.35f
            val outerR = burstR * 1.15f
            drawLine(
                color = if (i % 2 == 0) HextechGoldBright.copy(alpha = alpha) else accent.copy(alpha = alpha),
                start = Offset(target.x + cos(angle) * innerR, target.y + sin(angle) * innerR),
                end = Offset(target.x + cos(angle) * outerR, target.y + sin(angle) * outerR),
                strokeWidth = 2.6.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

private fun DrawScope.drawTempestVfx(
    p: Float,
    alpha: Float,
    target: Offset,
    accent: Color
) {
    val radius = size.minDimension * (0.07f + 0.22f * p)
    for (i in 0 until 3) {
        val startAngle = p * 260f + i * 120f
        drawArc(
            color = if (i == 0) HextechGoldBright.copy(alpha = alpha) else accent.copy(alpha = 0.88f * alpha),
            startAngle = startAngle,
            sweepAngle = 82f,
            useCenter = false,
            topLeft = Offset(target.x - radius, target.y - radius),
            size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f),
            style = Stroke(width = (4.5f - i).dp.toPx(), cap = StrokeCap.Round)
        )
    }
    drawCircle(
        color = Color.White.copy(alpha = 0.5f * alpha * (1f - p * 0.4f)),
        radius = radius * 0.62f,
        center = target,
        style = Stroke(width = 2.dp.toPx())
    )
}

private fun DrawScope.drawGoldenShieldVfx(
    p: Float,
    alpha: Float,
    target: Offset,
    accent: Color,
    isClash: Boolean
) {
    val radius = size.minDimension * (0.06f + 0.20f * p)
    if (isClash) {
        val slashLen = size.minDimension * (0.14f + 0.10f * p)
        drawLine(
            color = HextechGoldBright.copy(alpha = alpha),
            start = Offset(target.x - slashLen, target.y - slashLen * 0.7f),
            end = Offset(target.x + slashLen, target.y + slashLen * 0.7f),
            strokeWidth = 4.5.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawLine(
            color = Color.White.copy(alpha = alpha),
            start = Offset(target.x + slashLen, target.y - slashLen * 0.7f),
            end = Offset(target.x - slashLen, target.y + slashLen * 0.7f),
            strokeWidth = 4.5.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(HextechGold.copy(alpha = 0.35f * alpha), Color.Transparent),
            center = target,
            radius = radius * 1.4f
        ),
        radius = radius * 1.4f,
        center = target
    )
    drawCircle(
        color = accent.copy(alpha = 0.90f * alpha),
        radius = radius,
        center = target,
        style = Stroke(width = 4.dp.toPx())
    )
    drawCircle(
        color = ArcaneCyan.copy(alpha = 0.65f * alpha),
        radius = radius * 0.72f,
        center = target,
        style = Stroke(width = 2.dp.toPx())
    )
}

private fun DrawScope.drawSeismicCosmicVfx(
    p: Float,
    alpha: Float,
    target: Offset,
    accent: Color
) {
    val r1 = size.minDimension * (0.08f + 0.34f * p)
    val r2 = size.minDimension * (0.04f + 0.22f * p)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(accent.copy(alpha = 0.36f * alpha), Color.Transparent),
            center = target,
            radius = r1
        ),
        radius = r1,
        center = target
    )
    drawCircle(
        color = accent.copy(alpha = 0.82f * alpha),
        radius = r1,
        center = target,
        style = Stroke(width = 3.6.dp.toPx())
    )
    drawCircle(
        color = HextechGoldBright.copy(alpha = 0.75f * alpha),
        radius = r2,
        center = target,
        style = Stroke(width = 2.2.dp.toPx())
    )
}

private fun DrawScope.drawIceDiamond(
    path: Path,
    center: Offset,
    angleRad: Float,
    length: Float,
    color: Color
) {
    val cosA = cos(angleRad)
    val sinA = sin(angleRad)
    val perpX = -sinA
    val perpY = cosA
    val halfW = length * 0.34f
    path.reset()
    path.moveTo(center.x + cosA * length, center.y + sinA * length)
    path.lineTo(center.x + perpX * halfW, center.y + perpY * halfW)
    path.lineTo(center.x - cosA * length * 0.65f, center.y - sinA * length * 0.65f)
    path.lineTo(center.x - perpX * halfW, center.y - perpY * halfW)
    path.close()
    drawPath(path = path, color = color)
}

private fun DrawScope.drawAbyssalCaptureVfx(
    p: Float,
    alpha: Float,
    victim: Offset,
    captor: Offset?,
    accent: Color
) {
    val biteRadius = size.minDimension * (0.14f * (1f - p * 0.65f)).coerceAtLeast(0.03f)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFF0F766E).copy(alpha = 0.55f * alpha), Color.Transparent),
            center = victim,
            radius = biteRadius * 1.4f
        ),
        radius = biteRadius * 1.4f,
        center = victim
    )
    drawCircle(
        color = accent.copy(alpha = 0.85f * alpha),
        radius = biteRadius,
        center = victim,
        style = Stroke(width = 3.2.dp.toPx())
    )
    if (captor != null) {
        val travel = ((p - 0.15f) / 0.7f).coerceIn(0f, 1f)
        val ctrl = Offset((victim.x + captor.x) * 0.5f, minOf(victim.y, captor.y) - size.height * 0.08f)
        val inv = 1f - travel
        val orb = Offset(
            x = inv * inv * victim.x + 2f * inv * travel * ctrl.x + travel * travel * captor.x,
            y = inv * inv * victim.y + 2f * inv * travel * ctrl.y + travel * travel * captor.y
        )
        drawLine(
            brush = Brush.linearGradient(
                colors = listOf(accent.copy(alpha = 0.2f * alpha), HextechGoldBright.copy(alpha = 0.85f * alpha)),
                start = victim,
                end = orb
            ),
            start = victim,
            end = orb,
            strokeWidth = 3.5.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawCircle(
            color = HextechGoldBright.copy(alpha = 0.92f * alpha),
            radius = 8.dp.toPx(),
            center = orb
        )
        drawCircle(
            color = accent.copy(alpha = 0.75f * alpha),
            radius = size.minDimension * (0.04f + 0.09f * travel),
            center = captor,
            style = Stroke(width = 2.4.dp.toPx())
        )
    }
}

@Immutable
data class TahmFeastVfxEvent(
    val id: String,
    val tahmInstanceId: String,
    val isLevelUp: Boolean,
    val obliteratedEnemies: List<UnitOnBoard>,
    val releasedAllies: List<UnitOnBoard>
)

@Composable
fun TahmFeastReleaseOverlay(
    events: List<TahmFeastVfxEvent>,
    resolveUnitNorm: (String) -> Offset?,
    onFinished: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (events.isEmpty()) return

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("tahm_feast_vfx_overlay")
    ) {
        events.forEach { event ->
            key(event.id) {
                TahmFeastReleaseLayer(
                    event = event,
                    resolveUnitNorm = resolveUnitNorm,
                    onFinished = onFinished
                )
            }
        }
    }
}

@Composable
private fun TahmFeastReleaseLayer(
    event: TahmFeastVfxEvent,
    resolveUnitNorm: (String) -> Offset?,
    onFinished: (String) -> Unit
) {
    val progress = remember(event.id) { Animatable(0f) }

    LaunchedEffect(event.id) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 1500, easing = FastOutSlowInEasing)
        )
        onFinished(event.id)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val heightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val p = progress.value
        val fadeAlpha = when {
            p < 0.14f -> (p / 0.14f).coerceIn(0f, 1f)
            p > 0.78f -> ((1f - p) / 0.22f).coerceIn(0f, 1f)
            else -> 1f
        }
        val tahmNorm = resolveUnitNorm(event.tahmInstanceId) ?: Offset(0.45f, 0.72f)
        val tahmPt = Offset(tahmNorm.x * widthPx, tahmNorm.y * heightPx)
        val allyPoints = event.releasedAllies.mapIndexed { idx, ally ->
            val norm = resolveUnitNorm(ally.instanceId) ?: Offset(
                (0.28f + idx * 0.18f).coerceIn(0.15f, 0.85f),
                0.76f
            )
            ally to Offset(norm.x * widthPx, norm.y * heightPx)
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            val teal = Color(0xFF14B8A6)
            val mint = Color(0xFF34D399)
            val vortexRadius = size.minDimension * (0.07f + 0.16f * p)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(teal.copy(alpha = 0.42f * fadeAlpha), Color.Transparent),
                    center = tahmPt,
                    radius = vortexRadius * 1.35f
                ),
                radius = vortexRadius * 1.35f,
                center = tahmPt
            )
            drawCircle(
                color = HextechGoldBright.copy(alpha = 0.90f * fadeAlpha),
                radius = vortexRadius,
                center = tahmPt,
                style = Stroke(width = 3.2.dp.toPx())
            )
            drawCircle(
                color = teal.copy(alpha = 0.78f * fadeAlpha),
                radius = vortexRadius * 0.68f,
                center = tahmPt,
                style = Stroke(width = 2.dp.toPx())
            )

            // Obliterated enemies: crimson shatter rays bursting from Tahm Kench
            if (event.obliteratedEnemies.isNotEmpty()) {
                val shardCount = (event.obliteratedEnemies.size * 6).coerceIn(6, 18)
                val burstDist = size.minDimension * (0.04f + 0.18f * p)
                for (i in 0 until shardCount) {
                    val angle = (2.0 * PI * i / shardCount) + (p * 1.4)
                    val inner = Offset(
                        tahmPt.x + cos(angle).toFloat() * (burstDist * 0.45f),
                        tahmPt.y + sin(angle).toFloat() * (burstDist * 0.45f)
                    )
                    val outer = Offset(
                        tahmPt.x + cos(angle).toFloat() * burstDist,
                        tahmPt.y + sin(angle).toFloat() * burstDist
                    )
                    drawLine(
                        color = CrimsonNexus.copy(alpha = 0.92f * fadeAlpha),
                        start = inner,
                        end = outer,
                        strokeWidth = 3.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawCircle(
                        color = HextechGoldBright.copy(alpha = 0.8f * fadeAlpha),
                        radius = 2.6.dp.toPx(),
                        center = outer
                    )
                }
            }

            // Released allies: emerald rescue arcs flying from Tahm Kench to each released ally + arrival halo
            val arcT = (p / 0.65f).coerceIn(0f, 1f)
            allyPoints.forEach { (_, allyPt) ->
                val ctrl = Offset(
                    x = (tahmPt.x + allyPt.x) * 0.5f,
                    y = minOf(tahmPt.y, allyPt.y) - size.height * 0.09f
                )
                val inv = 1f - arcT
                val head = Offset(
                    x = inv * inv * tahmPt.x + 2f * inv * arcT * ctrl.x + arcT * arcT * allyPt.x,
                    y = inv * inv * tahmPt.y + 2f * inv * arcT * ctrl.y + arcT * arcT * allyPt.y
                )
                drawLine(
                    brush = Brush.linearGradient(
                        colors = listOf(teal.copy(alpha = 0.25f * fadeAlpha), mint.copy(alpha = 0.95f * fadeAlpha)),
                        start = tahmPt,
                        end = head
                    ),
                    start = tahmPt,
                    end = head,
                    strokeWidth = 4.dp.toPx(),
                    cap = StrokeCap.Round
                )
                drawCircle(
                    color = mint.copy(alpha = 0.95f * fadeAlpha),
                    radius = 7.dp.toPx(),
                    center = head
                )
                if (arcT > 0.55f) {
                    val haloP = ((arcT - 0.55f) / 0.45f).coerceIn(0f, 1f)
                    val haloR = size.minDimension * (0.04f + 0.08f * haloP)
                    drawCircle(
                        color = mint.copy(alpha = 0.9f * fadeAlpha),
                        radius = haloR,
                        center = allyPt,
                        style = Stroke(width = 3.dp.toPx())
                    )
                }
            }
        }

        // Floating Obliterate badge above Tahm Kench
        if (event.obliteratedEnemies.isNotEmpty()) {
            val namesPreview = event.obliteratedEnemies.joinToString(", ") { it.template.name }
            Surface(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (tahmPt.x - 110f).roundToInt().coerceIn(8, (widthPx - 220f).roundToInt().coerceAtLeast(8)),
                            y = (tahmPt.y - 96f - p * 26f).roundToInt().coerceAtLeast(12)
                        )
                    }
                    .widthIn(max = 220.dp)
                    .graphicsLayer { alpha = fadeAlpha }
                    .testTag("tahm_obliterate_vfx_badge"),
                shape = RoundedCornerShape(12.dp),
                color = BgDeep.copy(alpha = 0.94f),
                border = BorderStroke(1.5.dp, CrimsonNexus)
            ) {
                Text(
                    text = "HỦY DIỆT ×${event.obliteratedEnemies.size}: $namesPreview",
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 10.5.sp,
                    color = Color(0xFFFCA5A5),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        // Floating Release badges above each freed ally
        allyPoints.forEach { (ally, allyPt) ->
            Surface(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (allyPt.x - 80f).roundToInt().coerceIn(8, (widthPx - 160f).roundToInt().coerceAtLeast(8)),
                            y = (allyPt.y - 76f - p * 22f).roundToInt().coerceAtLeast(12)
                        )
                    }
                    .graphicsLayer { alpha = fadeAlpha }
                    .testTag("tahm_release_vfx_${ally.instanceId}"),
                shape = RoundedCornerShape(12.dp),
                color = BgDeep.copy(alpha = 0.94f),
                border = BorderStroke(1.5.dp, Color(0xFF34D399))
            ) {
                Text(
                    text = "ĐƯỢC THẢ • ${ally.template.name}",
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 10.sp,
                    color = Color(0xFF6EE7B7),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}
