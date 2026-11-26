package pet.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pet.domain.ChatMessage
import pet.domain.Hotkey

class ChatActions(
    val onInput: (String) -> Unit,
    val onSubmit: () -> Unit,
    val onMicrophone: () -> Unit,
    val onConfirm: () -> Unit,
    val onReject: () -> Unit,
    val onClose: () -> Unit,
    val onToggleVoice: () -> Unit,
    val onToggleSessions: () -> Unit,
    val onNewSession: () -> Unit,
    val onOpenSession: (Long) -> Unit,
    val onDeleteSession: (Long) -> Unit,
    val onTogglePause: () -> Unit = {},
)

@Composable
fun ChatPanel(state: ChatUiState, actions: ChatActions) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(state.panelOpen) { if (state.panelOpen) focus.requestFocus() }
    val shape = RoundedCornerShape(14.dp)

    Column(
        Modifier.fillMaxSize()
            .background(PetColors.Paper, shape)
            .border(2.dp, PetColors.Ink, shape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Header(state, actions)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (state.showingSessions) Sessions(state, actions) else Messages(state)
        }
        state.pending?.let { Confirmation(it, actions) }
        if (state.speaking) PauseButton(state.paused, state.pauseHotkey, actions.onTogglePause)
        if (state.thinking) LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = state.input,
                onValueChange = actions.onInput,
                modifier = Modifier.weight(1f).focusRequester(focus),
                placeholder = { Text(if (state.listening) "Ouvindo…" else "Fale comigo…", fontSize = 13.sp) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { actions.onSubmit() }),
            )
            FilledTonalButton(onClick = actions.onMicrophone, enabled = !state.thinking) {
                Text(if (state.listening) "■" else "🎤")
            }
        }
    }
}

@Composable
private fun Header(state: ChatUiState, actions: ChatActions) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(state.petName, Modifier.weight(1f), fontWeight = FontWeight.Bold, color = PetColors.Ink, maxLines = 1)
        HeaderButton(if (state.showingSessions) "Voltar" else "Conversas", actions.onToggleSessions)
        HeaderButton("+ Nova", actions.onNewSession)
        HeaderButton(if (state.voiceEnabled) "🔊" else "🔇", actions.onToggleVoice)
        Text("✕", Modifier.clickable(onClick = actions.onClose).padding(4.dp), color = PetColors.Ink)
    }
}

@Composable
private fun HeaderButton(label: String, onClick: () -> Unit) {
    Text(
        label,
        Modifier.background(PetColors.Soft, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        fontSize = 12.sp,
        color = PetColors.Ink,
    )
}

@Composable
private fun Sessions(state: ChatUiState, actions: ChatActions) {
    // Deleting asks once more, on the same row.
    var deleting by remember { mutableStateOf<Long?>(null) }
    if (state.sessions.isEmpty()) {
        Text("Nenhuma conversa guardada ainda.", fontSize = 12.sp, color = PetColors.Ink.copy(alpha = 0.6f))
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(state.sessions, key = { it.id }) { session ->
            Row(
                Modifier.fillMaxWidth()
                    .background(
                        if (session.id == state.sessionId) PetColors.Soft else Color.White,
                        RoundedCornerShape(10.dp),
                    )
                    .clickable { actions.onOpenSession(session.id) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    session.title,
                    Modifier.weight(1f).padding(end = 8.dp),
                    fontSize = 13.sp,
                    color = PetColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val confirming = deleting == session.id
                Text(
                    if (confirming) "Apagar?" else "🗑",
                    Modifier.clickable { if (confirming) actions.onDeleteSession(session.id) else deleting = session.id }
                        .padding(horizontal = 4.dp),
                    fontSize = 12.sp,
                    fontWeight = if (confirming) FontWeight.Bold else FontWeight.Normal,
                    color = if (confirming) PetColors.Accent else PetColors.Ink,
                )
            }
        }
    }
}

@Composable
private fun Messages(state: ChatUiState) {
    val list = rememberLazyListState()
    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) list.animateScrollToItem(state.messages.lastIndex)
    }
    if (state.messages.isEmpty()) {
        Text(
            "Pergunte algo, peça \"abra o Safari\" ou diga \"lembre que…\". Enter envia, Esc fecha.",
            fontSize = 12.sp,
            color = PetColors.Ink.copy(alpha = 0.6f),
        )
    }
    LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(state.messages) { message ->
            Box(
                Modifier.fillMaxWidth(),
                contentAlignment = if (message.fromUser) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                SelectionContainer {
                    Text(
                        message.text,
                        Modifier.widthIn(max = 270.dp)
                            .background(
                                if (message.fromUser) PetColors.Soft else Color.White,
                                RoundedCornerShape(10.dp),
                            )
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        fontSize = 13.sp,
                        color = PetColors.Ink,
                    )
                }
            }
        }
    }
}

@Composable
private fun Confirmation(pending: PendingAction, actions: ChatActions) {
    Column(
        Modifier.fillMaxWidth().background(PetColors.Soft, RoundedCornerShape(10.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("Confirma?", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = PetColors.Ink)
        Text(pending.summary, fontSize = 12.sp, maxLines = 8, color = PetColors.Ink)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = actions.onReject) { Text("Cancelar") }
            Button(onClick = actions.onConfirm) { Text("Confirmar") }
        }
    }
}

@Composable
private fun PauseButton(paused: Boolean, hotkey: String, onClick: () -> Unit) {
    HeaderButton(if (paused) "▶ Continuar ($hotkey)" else "⏸ Pausar ($hotkey)", onClick)
}

@Composable
fun SpeechBubble(
    bubble: Bubble,
    onExpand: () -> Unit,
    onDismiss: () -> Unit,
    speaking: Boolean = false,
    paused: Boolean = false,
    onTogglePause: () -> Unit = {},
    pauseHotkey: String = Hotkey.PAUSE_SPEECH.label,
) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.widthIn(max = 260.dp)
            .background(PetColors.Paper, shape)
            .border(2.dp, PetColors.Ink, shape)
            .clickable(onClick = if (bubble.truncated) onExpand else onDismiss)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(bubble.preview, fontSize = 13.sp, color = PetColors.Ink)
        if (bubble.truncated) Text("ver mais", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = PetColors.Accent)
        if (speaking) Box(Modifier.padding(top = 6.dp)) { PauseButton(paused, pauseHotkey, onTogglePause) }
    }
}
