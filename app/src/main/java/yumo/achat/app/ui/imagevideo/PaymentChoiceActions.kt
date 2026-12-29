package yumo.achat.app.ui.imagevideo

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import yumo.achat.app.R
import yumo.achat.core.payment.PaymentOptions

private val PaymentSlant = GenericShape { size, _ ->
    moveTo(size.height * .27f, 0f)
    lineTo(size.width, 0f)
    lineTo(size.width, size.height)
    lineTo(0f, size.height)
    close()
}
private val PaymentGradient = Brush.horizontalGradient(listOf(Color(0xFF00DCEE), Color(0xFF258AEF), Color(0xFF6334D9), Color(0xFFFF008B)))
private val PaymentSecondary = Color(0xFF233D78)

/** All entitlement numbers come from the same server quote used by order creation. */
@Composable
internal fun PaymentChoiceActions(
    options: PaymentOptions?, productId: String?, enabled: Boolean,
    onPrimary: () -> Unit, onOfficial: () -> Unit,
    primaryLabel: String? = null, allowThirdParty: Boolean = true,
) {
    val quote = options?.takeIf { it.validAt(System.currentTimeMillis()) }
    val reward = quote?.products?.singleOrNull { it.productId == productId }
    val dual = allowThirdParty && quote?.thirdPartyAvailable == true && reward != null
    var officialSelected by remember(productId, dual) { mutableStateOf(false) }
    val primaryInteraction = remember { MutableInteractionSource() }
    val officialInteraction = remember { MutableInteractionSource() }
    val officialPressed by officialInteraction.collectIsPressedAsState()
    val officialHovered by officialInteraction.collectIsHoveredAsState()
    val officialFocused by officialInteraction.collectIsFocusedAsState()
    val primaryPressed by primaryInteraction.collectIsPressedAsState()
    val primaryHovered by primaryInteraction.collectIsHoveredAsState()
    val primaryFocused by primaryInteraction.collectIsFocusedAsState()
    val officialActive = dual && !primaryPressed && !primaryHovered && !primaryFocused &&
        (officialSelected || officialPressed || officialHovered || officialFocused)
    val showBonus = dual && quote!!.bonusBps > 0 && primaryLabel == null
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        primaryLabel?.let { hint ->
            if (hint == stringResource(R.string.top_up_check_payment_status)) {
                TextButton(onClick = onPrimary, enabled = enabled, modifier = Modifier.testTag("payment-status-hint")) {
                    Text(hint)
                }
            } else Text(hint, modifier = Modifier.testTag("payment-status-hint"),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (reward != null) Text(
            stringResource(if (dual) R.string.payment_third_party_rewards else R.string.payment_official_rewards,
                if (dual) reward.thirdPartyTotal else reward.officialTotal),
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (dual) Text(stringResource(R.string.payment_official_rewards, reward!!.officialTotal),
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.fillMaxWidth().padding(top = if (showBonus) 13.dp else 0.dp)) {
            SlantedPaymentAction(stringResource(R.string.top_up_continue), enabled, !officialActive,
                primaryInteraction, Modifier.testTag("payment-primary")) {
                officialSelected = false
                onPrimary()
            }
            if (showBonus) GoldPaymentBonus(
                java.math.BigDecimal.valueOf(quote!!.bonusBps, 2).stripTrailingZeros().toPlainString(),
                Modifier.align(Alignment.TopEnd).offset(x = (-16).dp, y = (-13).dp).alpha(if (enabled) 1f else .55f),
            )
        }
        if (dual) SlantedPaymentAction(stringResource(R.string.payment_continue_iap), enabled, officialActive,
            officialInteraction, Modifier.testTag("payment-official")) {
            officialSelected = true
            onOfficial()
        }
    }
}

@Composable
private fun SlantedPaymentAction(label: String, enabled: Boolean, highlighted: Boolean,
    interaction: MutableInteractionSource, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp).alpha(if (enabled) 1f else .55f)
        .clip(PaymentSlant)
        .background(if (highlighted) PaymentGradient else Brush.horizontalGradient(listOf(PaymentSecondary, PaymentSecondary)))
        .hoverable(interaction, enabled)
        .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
        .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f, fill = false), textAlign = TextAlign.Center,
            color = if (highlighted) Color.White else Color(0xFFADB0BB),
            fontFamily = FontFamily.Monospace, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.5.sp, style = if (highlighted) LocalTextStyle.current.copy(shadow = Shadow(Color(0xAAFFFFFF), blurRadius = 8f)) else LocalTextStyle.current)
        if (highlighted) {
            Spacer(Modifier.width(10.dp))
            Canvas(Modifier.testTag("payment-highlight-arrow").size(16.dp)) {
                val stroke = 2.dp.toPx()
                drawLine(Color.White, Offset(size.width * .12f, size.height * .5f),
                    Offset(size.width * .87f, size.height * .5f), stroke, StrokeCap.Round)
                drawLine(Color.White, Offset(size.width * .52f, size.height * .15f),
                    Offset(size.width * .87f, size.height * .5f), stroke, StrokeCap.Round)
                drawLine(Color.White, Offset(size.width * .87f, size.height * .5f),
                    Offset(size.width * .52f, size.height * .85f), stroke, StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun GoldPaymentBonus(percent: String, modifier: Modifier = Modifier) {
    Box(modifier) {
        Canvas(Modifier.size(13.dp).offset(x = (-9).dp, y = (-5).dp)) {
            val p = Path().apply {
                moveTo(size.width / 2, 0f); lineTo(size.width * .64f, size.height * .36f)
                lineTo(size.width, size.height / 2); lineTo(size.width * .64f, size.height * .64f)
                lineTo(size.width / 2, size.height); lineTo(size.width * .36f, size.height * .64f)
                lineTo(0f, size.height / 2); lineTo(size.width * .36f, size.height * .36f); close()
            }
            drawPath(p, Color(0xFFFFE49C))
        }
        Text(stringResource(R.string.payment_bonus_badge, percent), color = Color(0xFF593200),
            fontSize = 11.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.testTag("payment-bonus-badge")
                .shadow(9.dp, RoundedCornerShape(50), ambientColor = Color(0xFFFFCB55), spotColor = Color(0xFFFFB835))
                .background(Brush.horizontalGradient(listOf(Color(0xFFFFD968), Color(0xFFFFAB45))), RoundedCornerShape(50))
                .border(1.dp, Color(0xFFFFE59B), RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 4.dp))
    }
}
