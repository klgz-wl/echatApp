package yumo.achat.app.ui.live

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import yumo.achat.app.R
import yumo.achat.app.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiveRechargeSheet(products: List<LiveRechargeProductUi>, selectedId: String?, loading: Boolean,
    busy: Boolean, error: String?, status: String?, onSelect: (String) -> Unit, onBuy: () -> Unit,
    onClose: () -> Unit, onRetry: () -> Unit, selectionLocked: Boolean = false, checkStatus: Boolean = false,
    checkoutVisible: Boolean = false) {
    val shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
    val cyan = Color(0xFF00F2FE)
    var expanded by rememberSaveable { mutableStateOf(false) }
    // The modal has its own window and would cover an in-Activity checkout WebView.
    // Keep composition state and ownership while temporarily removing that window.
    if (checkoutVisible) return
    // Keep a restored or locked selection visible even when the list is collapsed.
    val visible = if (expanded || products.size <= 3) products else {
        val selected = products.firstOrNull { it.id == selectedId }
        if (selected != null && selected !in products.take(3)) products.take(2) + selected else products.take(3)
    }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = shape, containerColor = Color(0xF20B0B18), scrimColor = Color.Black.copy(alpha = .6f), dragHandle = null) {
        Column(Modifier.fillMaxWidth().border(1.dp, cyan.copy(alpha = .3f), shape)
            .padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 15.dp, bottom = 16.dp)
                .size(48.dp, 4.dp).background(Brush.horizontalGradient(listOf(cyan.copy(alpha = .4f), Color(0x99B026FF), cyan.copy(alpha = .4f))), CircleShape))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.live_recharge_title), color = Color.White, fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold, lineHeight = 32.sp)
                    Text(stringResource(R.string.live_recharge_body), Modifier.padding(top = 4.dp),
                        color = Color(0xFF94A3B8), fontSize = 12.sp, lineHeight = 16.sp)
                }
                IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                    Box(Modifier.size(28.dp).background(Color(0xFF1B233A), CircleShape)
                        .border(1.dp, Color.White.copy(alpha = .1f), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_live_room_close), stringResource(R.string.live_close), Modifier.size(14.dp), tint = Color(0xFF94A3B8))
                    }
                }
            }
            if (loading || busy) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp).size(24.dp), color = cyan)
            error?.let {
                Text(it, color = Color.White, fontSize = 12.sp)
                TextButton(onClick = onRetry, enabled = !busy) { Text(stringResource(R.string.live_retry), color = cyan) }
            }
            status?.let { Text(it, Modifier.padding(top = 8.dp), color = cyan, fontSize = 12.sp) }
            if (!loading && error == null && products.isEmpty()) Text(stringResource(R.string.live_products_empty), color = AchatMuted)
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 300.dp),
                contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(visible, key = { it.id }) { product ->
                    val selected = product.id == selectedId
                    val cardShape = RoundedCornerShape(16.dp)
                    Surface(onClick = { onSelect(product.id) }, enabled = !busy && !loading && !selectionLocked,
                        shape = cardShape, color = Color.Transparent,
                        modifier = Modifier.fillMaxWidth().semantics { this.selected = selected; role = Role.RadioButton }
                            .background(if (selected) Brush.horizontalGradient(listOf(Color(0xFF0D2238), Color(0xFF10273D), Color(0xFF0D1E33)))
                                else Brush.horizontalGradient(listOf(Color(0xE6121829), Color(0xE6121829))), cardShape)
                            .border(1.dp, if (selected) cyan else Color(0x99334155), cardShape)) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(horizontal = 15.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(painterResource(R.drawable.ic_me_diamond), null, Modifier.size(14.dp), tint = Color.Unspecified)
                            Text(product.credits.toString(), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            if (selected) Box(Modifier.size(16.dp).background(Color(0xFF22D3EE), CircleShape), contentAlignment = Alignment.Center) {
                                Icon(painterResource(R.drawable.ic_live_recharge_check), null, Modifier.size(10.dp), tint = Color.Black)
                            }
                            Spacer(Modifier.weight(1f))
                            if (product.bonus > 0) Text(stringResource(R.string.live_bonus, product.bonus),
                                Modifier.clip(CircleShape).background(Color(0xCC022C22)).border(1.dp, Color(0x8034D399), CircleShape)
                                    .padding(horizontal = 8.dp, vertical = 3.dp), color = LiveRoomMint, fontSize = 10.sp)
                            Text(product.priceText, color = if (selected) Color(0xFF67E8F9) else Color.White,
                                fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if (products.size > 3) TextButton(onClick = { expanded = !expanded }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text(stringResource(if (expanded) R.string.live_fewer_packages else R.string.live_more_packages), color = Color(0xFF94A3B8), fontSize = 12.sp)
                Spacer(Modifier.width(6.dp))
                Icon(painterResource(R.drawable.ic_live_recharge_expand), null, Modifier.size(14.dp).rotate(if (expanded) 180f else 0f), tint = Color(0xFF94A3B8))
            }
            Button(onClick = onBuy, enabled = !busy && (checkStatus || (!loading && error == null && products.any { it.id == selectedId })),
                shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, Color(0x66F9A8D4)),
                modifier = Modifier.fillMaxWidth().height(52.dp)
                    .shadow(10.dp, RoundedCornerShape(16.dp), ambientColor = LiveRoomPink.copy(alpha = .5f), spotColor = LiveRoomPurple.copy(alpha = .5f))
                    .background(Brush.horizontalGradient(listOf(Color(0xFFAB28D6), Color(0xFFE024C3), Color(0xFF7928CA))), RoundedCornerShape(16.dp)),
                colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, disabledContainerColor = Color.Black.copy(alpha = .5f))) {
                Text(stringResource(if (checkStatus) R.string.top_up_check_payment_status else R.string.live_buy), color = Color.White,
                    fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                if (!checkStatus) { Spacer(Modifier.width(8.dp)); Icon(painterResource(R.drawable.ic_live_recharge_arrow), null, Modifier.size(16.dp), tint = Color.White) }
            }
        }
    }
}
