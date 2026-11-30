package yumo.achat.app.ui.live

import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import yumo.achat.app.R
import yumo.achat.app.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiveQuoteSheet(quote: LiveQuoteUi?, loading: Boolean, busy: Boolean, error: String?,
    onStart: () -> Unit, onClose: () -> Unit, onRetry: () -> Unit) {
    val shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
    val cyan = Color(0xFF00F2FE)
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = shape, containerColor = Color(0xF20B0B18), scrimColor = Color.Black.copy(alpha = .6f),
        dragHandle = null) {
        Column(Modifier.fillMaxWidth().border(1.dp, cyan.copy(alpha = .3f), shape)
            .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)
            .padding(bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.padding(top = 15.dp, bottom = 8.dp).size(width = 48.dp, height = 4.dp)
                .shadow(5.dp, CircleShape, ambientColor = cyan, spotColor = cyan)
                .background(Brush.horizontalGradient(listOf(cyan.copy(alpha = .4f), Color(0x99B026FF), cyan.copy(alpha = .4f))), CircleShape))
            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.live_quote_title), Modifier.align(Alignment.Center).padding(horizontal = 40.dp),
                    color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp, textAlign = TextAlign.Center)
                IconButton(onClick = onClose, modifier = Modifier.align(Alignment.CenterEnd).size(48.dp)) {
                    Box(Modifier.size(32.dp).background(Color.White.copy(alpha = .1f), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_live_room_close), stringResource(R.string.live_close), Modifier.size(16.dp), tint = Color(0xFFCBD5E1))
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            if (loading || busy) {
                CircularProgressIndicator(Modifier.size(28.dp), color = cyan)
                Spacer(Modifier.height(12.dp))
            }
            error?.let {
                Text(it, color = Color.White, textAlign = TextAlign.Center)
                TextButton(onClick = onRetry, enabled = !busy) { Text(stringResource(R.string.live_retry), color = cyan) }
            }
            quote?.let { value ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(56.dp).background(Brush.linearGradient(listOf(Color(0xFF22D3EE), Color(0xFFD946EF))), CircleShape).padding(2.dp)) {
                        AsyncImage(value.avatarUrl, null, Modifier.fillMaxSize().clip(CircleShape).background(Color(0xFF1E293B)), contentScale = ContentScale.Crop)
                    }
                    Column(Modifier.weight(1f).padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(value.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (value.rating != null && value.ratingCount != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(painterResource(R.drawable.ic_live_quote_star), null, Modifier.size(14.dp), tint = Color.Unspecified)
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.live_rating, value.rating, value.ratingCount), color = Color(0xFF94A3B8), fontSize = 12.sp)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
                val enabled = !loading && !busy && error == null
                Button(onClick = onStart, enabled = enabled, shape = CircleShape,
                    modifier = Modifier.fillMaxWidth().height(56.dp)
                        .shadow(10.dp, CircleShape, ambientColor = LiveRoomPink.copy(alpha = .5f), spotColor = LiveRoomPurple.copy(alpha = .5f))
                        .background(Brush.horizontalGradient(listOf(Color(0xFFAB28D6), Color(0xFFE024C3), Color(0xFF7928CA))), CircleShape),
                    border = BorderStroke(1.dp, Color(0x66F9A8D4)), contentPadding = PaddingValues(horizontal = 12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, disabledContainerColor = Color.Black.copy(alpha = .5f))) {
                    val price = stringResource(R.string.live_quote_start, value.minutePrice).split("◆", limit = 2)
                    Text(buildAnnotatedString {
                        append(price.first())
                        if (price.size == 2) { appendInlineContent("diamond", "◆"); append(price.last()) }
                    }, inlineContent = mapOf("diamond" to InlineTextContent(Placeholder(14.sp, 14.sp, PlaceholderVerticalAlign.TextCenter)) {
                        Icon(painterResource(R.drawable.ic_me_diamond), null, Modifier.fillMaxSize(), tint = Color.Unspecified)
                    }), color = Color.White,
                        fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(stringResource(R.string.live_initial, value.initialMinutes, value.total),
                    Modifier.padding(top = 8.dp, bottom = 14.dp), color = Color(0xFF94A3B8), fontSize = 12.sp, textAlign = TextAlign.Center)
                Row(Modifier.clip(CircleShape).background(Color(0xFF1B1731))
                    .border(1.dp, Color(0x40A855F7), CircleShape).padding(horizontal = 17.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(painterResource(R.drawable.ic_live_quote_record), null, Modifier.size(16.dp), tint = Color.Unspecified)
                    Text(stringResource(R.string.live_quote_recording), color = Color(0xFFE2E8F0), fontSize = 13.sp)
                }
                Spacer(Modifier.height(16.dp))
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xB3121024))
                    .border(1.dp, Color(0x402DD4BF), RoundedCornerShape(16.dp)).padding(15.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(painterResource(R.drawable.ic_live_quote_bolt), null, Modifier.size(14.dp), tint = Color.Unspecified)
                        Text(stringResource(if (value.activities.isEmpty()) R.string.live_quote_billing else R.string.live_quote_activities),
                            color = Color(0xFF5EEAD4), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    if (value.activities.isNotEmpty()) {
                        var expanded by rememberSaveable(value.name) { mutableStateOf(false) }
                        Text((if (expanded) value.activities else value.activities.take(4)).joinToString(", "), color = Color(0xFFCBD5E1), fontSize = 12.sp, lineHeight = 19.5.sp)
                        if (value.activities.size > 4) TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp)) {
                            Text(stringResource(if (expanded) R.string.live_quote_less else R.string.live_quote_more), color = Color(0xFF2DD4BF), fontSize = 12.sp)
                        }
                    }
                    Text(stringResource(R.string.live_quote_explanation), color = Color(0xFFCBD5E1), fontSize = 12.sp, lineHeight = 19.5.sp)
                }
                Text(stringResource(R.string.live_quote_privacy), Modifier.padding(top = 16.dp, start = 4.dp, end = 4.dp),
                    color = Color(0xCC94A3B8), fontSize = 11.sp, lineHeight = 16.sp, textAlign = TextAlign.Center)
            }
        }
    }
}
