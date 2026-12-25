package yumo.achat.app.ui.imagevideo

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import yumo.achat.app.R
import yumo.achat.core.payment.PaymentOptions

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
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (reward != null) Text(
            stringResource(if (dual) R.string.payment_third_party_rewards else R.string.payment_official_rewards,
                if (dual) reward.thirdPartyTotal else reward.officialTotal),
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (dual) Text(stringResource(R.string.payment_official_rewards, reward!!.officialTotal),
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = onPrimary, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(primaryLabel ?: if (dual && quote!!.bonusBps > 0)
                stringResource(R.string.payment_continue_bonus, java.math.BigDecimal.valueOf(quote.bonusBps, 2).stripTrailingZeros().toPlainString())
                else stringResource(R.string.top_up_continue))
        }
        if (dual) OutlinedButton(onClick = onOfficial, enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.payment_continue_iap))
        }
    }
}
