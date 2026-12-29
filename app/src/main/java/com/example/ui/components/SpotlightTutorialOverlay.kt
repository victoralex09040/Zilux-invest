package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.animateRectAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.BorderColor
import com.example.ui.theme.DarkSlateCard
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.SilverGray
import kotlin.math.abs
import kotlin.math.roundToInt

enum class TutorialTargetId {
    BALANCE_VAULT,
    DAILY_BONUS,
    DEPOSIT_WITHDRAW,
    YIELD_MARKET,
    NODE_SETTINGS,
    REWARD_MISSIONS,
    SUPPORT_STREAM,
    BOTTOM_NAV_BAR
}

data class TutorialStepSpec(
    val targetId: TutorialTargetId,
    val badge: String,
    val title: String,
    val description: String,
    val accentColor: Color,
    val cornerRadiusDp: Float = 16f
)

@Stable
class TutorialTargetRegistry {
    val targets = mutableStateMapOf<TutorialTargetId, Rect>()

    fun updateTarget(id: TutorialTargetId, bounds: Rect) {
        if (bounds.width <= 0f || bounds.height <= 0f) return
        val previous = targets[id]
        if (previous == null ||
            abs(previous.left - bounds.left) > 1.5f ||
            abs(previous.top - bounds.top) > 1.5f ||
            abs(previous.right - bounds.right) > 1.5f ||
            abs(previous.bottom - bounds.bottom) > 1.5f
        ) {
            targets[id] = bounds
        }
    }
}

val LocalTutorialTargetRegistry = compositionLocalOf<TutorialTargetRegistry?> { null }

fun Modifier.tutorialTarget(
    id: TutorialTargetId,
    registry: TutorialTargetRegistry?
): Modifier {
    if (registry == null) return this
    return this.onGloballyPositioned { coordinates ->
        if (coordinates.isAttached) {
            registry.updateTarget(id, coordinates.boundsInRoot())
        }
    }
}

object NewAccountTutorialSteps {
    val steps: List<TutorialStepSpec> = listOf(
        TutorialStepSpec(
            targetId = TutorialTargetId.BALANCE_VAULT,
            badge = "BALANCE OVERVIEW",
            title = "Your Live Balance",
            description = "See your available USD balance, today's Naira rate, and your total deposits, withdrawals, and investment profit in one place.",
            accentColor = EmeraldGreen,
            cornerRadiusDp = 18f
        ),
        TutorialStepSpec(
            targetId = TutorialTargetId.DAILY_BONUS,
            badge = "DAILY CHECK-IN",
            title = "Claim Your Daily Bonus",
            description = "Tap CLAIM once every 24 hours to collect your daily check-in reward straight into your balance.",
            accentColor = GoldAccent,
            cornerRadiusDp = 16f
        ),
        TutorialStepSpec(
            targetId = TutorialTargetId.DEPOSIT_WITHDRAW,
            badge = "MONEY IN & OUT",
            title = "Deposits & Withdrawals",
            description = "Use Deposit to add money by bank transfer or crypto, and tap Withdraw whenever you want to send earnings to your bank or wallet.",
            accentColor = ElectricBlue,
            cornerRadiusDp = 16f
        ),
        TutorialStepSpec(
            targetId = TutorialTargetId.YIELD_MARKET,
            badge = "HOW TO INVEST",
            title = "How to Buy Plans",
            description = "Tap Investment Plans (or the Plans tab below) to compare plan prices, daily profit rates, and duration days. Pick a plan your balance covers to start earning.",
            accentColor = EmeraldGreen,
            cornerRadiusDp = 16f
        ),
        TutorialStepSpec(
            targetId = TutorialTargetId.REWARD_MISSIONS,
            badge = "EARN EXTRAS",
            title = "Tasks & Gift Codes",
            description = "Complete simple tasks here for extra cash rewards, or scroll just below to Gift Codes to use daily promo codes.",
            accentColor = EmeraldGreen,
            cornerRadiusDp = 16f
        ),
        TutorialStepSpec(
            targetId = TutorialTargetId.NODE_SETTINGS,
            badge = "ACCOUNT SETUP",
            title = "Set PIN & Bank Details",
            description = "Before your first withdrawal, open Settings: go to Security to create your Withdrawal PIN, then open Bank & Name and enter your PIN to save your bank account.",
            accentColor = GoldAccent,
            cornerRadiusDp = 16f
        ),
        TutorialStepSpec(
            targetId = TutorialTargetId.SUPPORT_STREAM,
            badge = "HELP & SUPPORT",
            title = "24/7 Customer Support",
            description = "Need help with deposits, withdrawals, or plans? Tap Customer Support anytime to chat directly with our team or read the Help & FAQs.",
            accentColor = ElectricBlue,
            cornerRadiusDp = 16f
        ),
        TutorialStepSpec(
            targetId = TutorialTargetId.BOTTOM_NAV_BAR,
            badge = "QUICK NAVIGATION",
            title = "Move Around Easily",
            description = "Use the bottom bar to switch between Home, My Plans (claim daily profit), Plans (buy new plans), and History (view receipts or report an issue).",
            accentColor = EmeraldGreen,
            cornerRadiusDp = 36f
        )
    )
}

@Composable
fun SpotlightTutorialOverlay(
    stepIndex: Int,
    steps: List<TutorialStepSpec>,
    registry: TutorialTargetRegistry,
    onNextStep: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (steps.isEmpty()) return
    val safeStepIndex = stepIndex.coerceIn(0, steps.lastIndex)
    val currentStep = steps[safeStepIndex]
    val isLastStep = safeStepIndex == steps.lastIndex

    // Hardware back cannot bypass mandatory first-time walkthrough
    BackHandler(enabled = true) { }

    val density = LocalDensity.current
    val safeDrawingPadding = WindowInsets.safeDrawing.asPaddingValues()
    val safeTopPx = with(density) { safeDrawingPadding.calculateTopPadding().toPx() }
    val safeBottomPx = with(density) { safeDrawingPadding.calculateBottomPadding().toPx() }
    val cutoutPadPx = with(density) { 6.dp.toPx() }
    val cardGapPx = with(density) { 14.dp.toPx() }
    val cornerRadiusPx = with(density) { (currentStep.cornerRadiusDp + 4f).dp.toPx() }

    var overlayRootOffset by remember { mutableStateOf(Offset.Zero) }
    var tooltipHeightPx by remember { mutableIntStateOf(0) }

    val rawTargetRect = registry.targets[currentStep.targetId]
    val localTargetRect = remember(rawTargetRect, overlayRootOffset, cutoutPadPx) {
        rawTargetRect?.let { rect ->
            Rect(
                left = rect.left - overlayRootOffset.x - cutoutPadPx,
                top = rect.top - overlayRootOffset.y - cutoutPadPx,
                right = rect.right - overlayRootOffset.x + cutoutPadPx,
                bottom = rect.bottom - overlayRootOffset.y + cutoutPadPx
            )
        }
    }

    val animatedCutoutRect by animateRectAsState(
        targetValue = localTargetRect ?: Rect.Zero,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "spotlight_cutout_rect"
    )
    val hasValidCutout = localTargetRect != null && animatedCutoutRect.width > 4f && animatedCutoutRect.height > 4f

    val pulseTransition = rememberInfiniteTransition(label = "spotlight_pulse")
    val haloAlpha by pulseTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.65f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "spotlight_halo_alpha"
    )

    val overlayDesc = stringResource(id = R.string.tutorial_overlay_desc)
    val veilInteractionSource = remember { MutableInteractionSource() }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                if (coords.isAttached) {
                    overlayRootOffset = coords.positionInRoot()
                }
            }
            .testTag("spotlight_tutorial_overlay")
    ) {
        val viewportHeightPx = with(density) { maxHeight.toPx() }

        // Background tap-blocker veil (prevents accidental clicks outside the tutorial card)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = veilInteractionSource,
                    indication = null,
                    onClick = {}
                )
                .semantics { contentDescription = overlayDesc }
        )

        // Layer 1: Semi-transparent dark veil with a genuine transparent cutout over the active widget
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                }
        ) {
            drawRect(color = Color(0xBD040A08))

            if (hasValidCutout) {
                val clampedTopLeft = Offset(
                    x = animatedCutoutRect.left.coerceAtLeast(0f),
                    y = animatedCutoutRect.top.coerceAtLeast(0f)
                )
                val clampedRight = animatedCutoutRect.right.coerceAtMost(size.width)
                val clampedBottom = animatedCutoutRect.bottom.coerceAtMost(size.height)
                val w = (clampedRight - clampedTopLeft.x).coerceAtLeast(0f)
                val h = (clampedBottom - clampedTopLeft.y).coerceAtLeast(0f)
                if (w > 0f && h > 0f) {
                    drawRoundRect(
                        color = Color.Transparent,
                        topLeft = clampedTopLeft,
                        size = Size(w, h),
                        cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
                        blendMode = BlendMode.Clear
                    )
                }
            }
        }

        // Layer 2: Soft glowing emerald/gold spotlight ring around the punched cutout
        if (hasValidCutout) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val clampedTopLeft = Offset(
                    x = animatedCutoutRect.left.coerceAtLeast(0f),
                    y = animatedCutoutRect.top.coerceAtLeast(0f)
                )
                val clampedRight = animatedCutoutRect.right.coerceAtMost(size.width)
                val clampedBottom = animatedCutoutRect.bottom.coerceAtMost(size.height)
                val w = (clampedRight - clampedTopLeft.x).coerceAtLeast(0f)
                val h = (clampedBottom - clampedTopLeft.y).coerceAtLeast(0f)
                if (w > 0f && h > 0f) {
                    drawRoundRect(
                        color = currentStep.accentColor.copy(alpha = haloAlpha * 0.45f),
                        topLeft = clampedTopLeft,
                        size = Size(w, h),
                        cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
                        style = Stroke(width = 7.dp.toPx())
                    )
                    drawRoundRect(
                        color = currentStep.accentColor.copy(alpha = 0.95f),
                        topLeft = clampedTopLeft,
                        size = Size(w, h),
                        cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            }
        }

        // Layer 3: Smart-positioned floating explanation card with mandatory Next CTA
        val minTopPx = safeTopPx + with(density) { 8.dp.toPx() }
        val maxBottomPx = (viewportHeightPx - safeBottomPx - with(density) { 10.dp.toPx() })
            .coerceAtLeast(minTopPx + 120f)
        val measuredHeight = if (tooltipHeightPx > 0) tooltipHeightPx.toFloat() else with(density) { 210.dp.toPx() }
        val maxTooltipTopPx = (maxBottomPx - measuredHeight).coerceAtLeast(minTopPx)

        val desiredTopPx = if (!hasValidCutout) {
            ((viewportHeightPx - measuredHeight) / 2f).coerceIn(minTopPx, maxTooltipTopPx)
        } else {
            val spaceBelow = maxBottomPx - (animatedCutoutRect.bottom + cardGapPx)
            val spaceAbove = (animatedCutoutRect.top - cardGapPx) - minTopPx
            if (animatedCutoutRect.center.y < viewportHeightPx * 0.48f && spaceBelow >= measuredHeight * 0.85f) {
                (animatedCutoutRect.bottom + cardGapPx).coerceIn(minTopPx, maxTooltipTopPx)
            } else if (spaceAbove >= measuredHeight * 0.85f) {
                (animatedCutoutRect.top - cardGapPx - measuredHeight).coerceIn(minTopPx, maxTooltipTopPx)
            } else if (spaceBelow >= spaceAbove) {
                (animatedCutoutRect.bottom + cardGapPx).coerceIn(minTopPx, maxTooltipTopPx)
            } else {
                (animatedCutoutRect.top - cardGapPx - measuredHeight).coerceIn(minTopPx, maxTooltipTopPx)
            }
        }

        val animatedTooltipTopPx by animateIntAsState(
            targetValue = desiredTopPx.roundToInt(),
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "spotlight_tooltip_y"
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(0, animatedTooltipTopPx) }
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.TopCenter
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp)
                    .onSizeChanged { tooltipHeightPx = it.height }
                    .testTag("tutorial_tooltip_card"),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard.copy(alpha = 0.97f)),
                border = BorderStroke(1.2.dp, currentStep.accentColor.copy(alpha = 0.65f)),
                elevation = CardDefaults.cardElevation(defaultElevation = 12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Header: Step badge + X of N counter
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(currentStep.accentColor.copy(alpha = 0.14f))
                                .border(
                                    1.dp,
                                    currentStep.accentColor.copy(alpha = 0.45f),
                                    RoundedCornerShape(8.dp)
                                )
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.TouchApp,
                                contentDescription = null,
                                tint = currentStep.accentColor,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = currentStep.badge,
                                color = currentStep.accentColor,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.6.sp
                            )
                        }

                        Text(
                            text = "STEP ${safeStepIndex + 1} OF ${steps.size}",
                            color = SilverGray,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.testTag("tutorial_step_counter")
                        )
                    }

                    // Step progress bar segments
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        steps.forEachIndexed { idx, _ ->
                            val isActive = idx == safeStepIndex
                            val isDone = idx < safeStepIndex
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(
                                        when {
                                            isActive -> currentStep.accentColor
                                            isDone -> EmeraldGreen.copy(alpha = 0.55f)
                                            else -> BorderColor
                                        }
                                    )
                            )
                        }
                    }

                    AnimatedContent(
                        targetState = safeStepIndex,
                        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                        label = "tutorial_step_copy"
                    ) { idx ->
                        val step = steps[idx]
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = step.title,
                                color = Color.White,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = step.description,
                                color = SilverGray,
                                fontSize = 13.sp,
                                lineHeight = 19.sp
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onNextStep,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = currentStep.accentColor,
                                contentColor = DeepObsidian
                            ),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("tutorial_next_button")
                        ) {
                            Text(
                                text = stringResource(
                                    id = if (isLastStep) R.string.tutorial_finish_button else R.string.tutorial_next_button
                                ),
                                color = DeepObsidian,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.4.sp
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = if (isLastStep) Icons.Default.Check else Icons.AutoMirrored.Filled.ArrowForward,
                                contentDescription = null,
                                tint = DeepObsidian,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
