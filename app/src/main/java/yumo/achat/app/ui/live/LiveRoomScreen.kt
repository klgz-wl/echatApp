package yumo.achat.app.ui.live

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import coil.compose.SubcomposeAsyncImage
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import coil.compose.AsyncImage
import yumo.achat.app.R
import yumo.achat.app.ui.theme.*

@Composable
internal fun LiveRoomScreen(state: LiveRoomUi, onClose: () -> Unit, onMute: () -> Unit,
    onReport: () -> Unit, onTip: () -> Unit, onPrivate: () -> Unit, onActions: () -> Unit,
    onSend: (String) -> Unit, onRetry: () -> Unit, media: @Composable () -> Unit) {
    var draft by rememberSaveable { mutableStateOf("") }
    var handledCommentSerial by rememberSaveable { mutableLongStateOf(state.commentSentSerial) }
    LaunchedEffect(state.commentSentSerial) {
        if (state.commentSentSerial > handledCommentSerial) {
            handledCommentSerial = state.commentSentSerial
            if (draft.trim() == state.lastSentComment) draft = ""
        }
    }
    val scroll = rememberLazyListState()
    LaunchedEffect(state.messages.lastOrNull()?.id) {
        if (state.messages.isNotEmpty()) scroll.animateScrollToItem(state.messages.lastIndex)
    }
    Box(Modifier.fillMaxSize().background(AchatDeepNavy)) {
        media()
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Transparent, .24f to Color.Transparent, .52f to Color.Transparent,
            .84f to Color(0xD9080814), 1f to Color(0xF5060610))))
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
            .padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.weight(1f).testTag("live-room-host")
                    .shadow(6.dp, CircleShape, ambientColor = LiveRoomCyan.copy(alpha = .18f), spotColor = LiveRoomCyan.copy(alpha = .18f))
                    .clip(CircleShape).background(LiveRoomGlass)
                    .border(1.dp, LiveRoomCyan.copy(alpha = .38f), CircleShape)
                    .padding(start = 7.dp, end = 14.dp, top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(40.dp).background(Brush.linearGradient(listOf(LiveRoomCyan, LiveRoomPink)), CircleShape).padding(1.5.dp)) {
                        AsyncImage(state.avatarUrl, null, Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
                    }
                    Column(Modifier.weight(1f, fill = false)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(state.name, Modifier.weight(1f, fill = false), color = Color.White,
                                fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (state.ready) Text(stringResource(R.string.live_menu),
                                Modifier.clip(CircleShape).background(LiveRoomMint.copy(alpha = .2f))
                                    .border(1.dp, LiveRoomMint.copy(alpha = .5f), CircleShape).padding(horizontal = 7.dp, vertical = 3.dp),
                                color = LiveRoomMint, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                        if (state.privateRoom) Text("${stringResource(R.string.live_private_badge)} · ${liveElapsedText(state.elapsedSeconds)}",
                            color = LiveRoomCyan, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        else state.audience?.let {
                            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(Modifier.size(6.dp).background(LiveRoomCyan, CircleShape))
                                Text(stringResource(R.string.live_audience, it), color = Color(0xFFCBD5E1), fontSize = 11.sp)
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RoomIcon(R.drawable.ic_live_room_report, R.string.live_report, onReport)
                    RoomIcon(if (state.muted) R.drawable.ic_drama_audio_muted else R.drawable.ic_live_room_sound,
                        if (state.muted) R.string.live_unmute else R.string.live_mute, onMute)
                    RoomIcon(R.drawable.ic_live_room_close, R.string.live_close, onClose)
                }
            }
            // The chat yields space to the header and controls on short screens and with the IME open.
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(Modifier.align(Alignment.BottomStart).widthIn(max = 315.dp).fillMaxWidth().heightIn(max = minOf(210.dp, maxHeight)),
                    state = scroll, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.messages, key = { it.id }) { message -> RoomMessage(message) }
                }
            }
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                state.error?.let {
                    Text(it, color = Color.White)
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.live_retry)) }
                }
                if (!state.ready && state.error == null) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).size(28.dp), color = LiveRoomCyan)
                if (state.privateRoom) Text(stringResource(R.string.live_welcome, state.name),
                    Modifier.clip(RoundedCornerShape(16.dp)).background(LiveRoomGlass).padding(12.dp), color = Color.White, fontSize = 12.sp)
                val send = { if (draft.isNotBlank() && state.ready && !state.busy) onSend(draft) }
                Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).roomGlass(CircleShape, LiveRoomCyan)
                    .padding(start = 16.dp, end = 7.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val hint = stringResource(R.string.live_message_hint)
                    BasicTextField(draft, { draft = it }, Modifier.weight(1f).semantics { contentDescription = hint },
                        enabled = state.ready && !state.busy, singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 14.sp),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(LiveRoomCyan),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
                        decorationBox = { field -> Box { if (draft.isEmpty()) Text(hint, color = Color(0xFF94A3B8), fontSize = 14.sp); field() } })
                    IconButton(onClick = { send() }, enabled = draft.isNotBlank() && state.ready && !state.busy,
                        modifier = Modifier.size(36.dp).background(Brush.linearGradient(listOf(LiveRoomCyan, Color(0xFF00B8D4))), CircleShape)) {
                        Icon(painterResource(R.drawable.ic_live_room_send), stringResource(R.string.live_send), Modifier.size(16.dp),
                            tint = Color(0xFF0B0B18).copy(alpha = if (draft.isNotBlank() && !state.busy) 1f else .4f))
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!state.privateRoom) OutlinedButton(onClick = onTip, enabled = state.ready && !state.busy,
                        modifier = Modifier.height(48.dp), shape = CircleShape,
                        border = androidx.compose.foundation.BorderStroke(1.dp, LiveRoomPurple.copy(alpha = .45f)),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = LiveRoomGlass, contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 16.dp)) {
                        Text("💡", fontSize = 16.sp)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.live_tip), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                    Button(onClick = if (state.privateRoom) onActions else onPrivate, enabled = state.ready && !state.busy,
                        modifier = Modifier.weight(1f).height(48.dp)
                            .shadow(10.dp, CircleShape, ambientColor = LiveRoomPink.copy(alpha = .4f), spotColor = LiveRoomPurple.copy(alpha = .5f))
                            .background(Brush.horizontalGradient(listOf(Color(0xFFAB28D6), Color(0xFFE024C3), Color(0xFF7928CA))), CircleShape),
                        shape = CircleShape, border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x66F9A8D4)),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, disabledContainerColor = Color.Black.copy(alpha = .45f)),
                        contentPadding = PaddingValues(horizontal = 10.dp)) {
                        Icon(painterResource(R.drawable.ic_live_room_lock), null, Modifier.size(16.dp), tint = Color.White)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(if (state.privateRoom) R.string.live_actions else R.string.live_start_private),
                            color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

private fun Modifier.roomGlass(shape: androidx.compose.ui.graphics.Shape, accent: Color) =
    shadow(6.dp, shape, ambientColor = accent.copy(alpha = .18f), spotColor = accent.copy(alpha = .18f))
        .clip(shape).background(LiveRoomGlass).border(1.dp, accent.copy(alpha = .38f), shape)

@Composable
private fun RoomMessage(message: LiveMessageUi) {
    val accent = if (message.own) LiveRoomPurple else if (message.gift) LiveRoomPink else LiveRoomCyan
    val icon = message.giftIcon?.takeIf { message.gift && it.isNotBlank() }
    val fallback = stringResource(R.string.live_gift_icon)
    val inline = if (icon == null) emptyMap() else mapOf("gift" to InlineTextContent(
        Placeholder(28.sp, 28.sp, PlaceholderVerticalAlign.Center)) {
        SubcomposeAsyncImage(model = icon, contentDescription = message.text,
            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
            loading = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(fallback) } },
            error = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(fallback) } })
    })
    Text(buildAnnotatedString {
        withStyle(SpanStyle(color = if (message.own) LiveRoomPink else if (message.gift) LiveRoomMint else LiveRoomCyan, fontWeight = FontWeight.Bold)) {
            append(if (message.own) stringResource(R.string.live_you) else message.name.ifBlank { stringResource(R.string.live_comment_viewer) })
            append(": ")
        }
        if (icon != null) {
            appendInlineContent("gift", fallback)
            append(" ")
            append(message.text)
        } else append(if (message.gift) stringResource(R.string.live_gift_message, message.text) else message.text)
    }, Modifier.roomGlass(RoundedCornerShape(16.dp), accent).padding(horizontal = 14.dp, vertical = 8.dp),
        color = Color(0xFFF1F5F9), fontSize = 13.5.sp, lineHeight = 18.5.sp, inlineContent = inline)
}

@Composable
private fun RoomIcon(icon: Int, label: Int, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(40.dp).clip(CircleShape).background(Color(0x990F172A))) {
        Icon(painterResource(icon), stringResource(label), Modifier.size(20.dp), tint = Color.White)
    }
}
