package com.nexusai.mobile.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexusai.mobile.core.ChatMessage
import com.nexusai.mobile.core.EyeTheme
import com.nexusai.mobile.core.MessageRole
import com.nexusai.mobile.ui.components.BlueprintBackdrop
import com.nexusai.mobile.ui.theme.AnekFont
import com.nexusai.mobile.ui.theme.NexusColors
import com.nexusai.mobile.ui.theme.OxaniumFont
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ChatScreen(
    messages: List<ChatMessage>,
    eyeTheme: EyeTheme,
    onSearch: (String) -> Unit,
    onSend: (String) -> Unit,
    onExportMarkdown: () -> String,
    onClearAll: () -> Unit
) {
    val context = LocalContext.current
    val accent = NexusColors.accentFor(eyeTheme)
    var searchQuery by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    BlueprintBackdrop(eyeTheme = eyeTheme) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("CHAT HISTORY", fontFamily = OxaniumFont, fontSize = 15.sp, letterSpacing = 2.sp, color = accent)
                    Text("Auto-saved locally on device (SQLite)", fontFamily = AnekFont, fontSize = 12.sp, color = NexusColors.InkDim)
                }
                Row {
                    IconButton(onClick = {
                        val md = onExportMarkdown()
                        val share = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "Nexus AI Chat History")
                            putExtra(Intent.EXTRA_TEXT, md)
                        }
                        context.startActivity(Intent.createChooser(share, "Export chat history"))
                    }) {
                        Icon(Icons.Rounded.IosShare, contentDescription = "Export", tint = accent)
                    }
                    IconButton(onClick = onClearAll) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Clear", tint = NexusColors.InkDim)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it; onSearch(it) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = NexusColors.InkDim) },
                placeholder = { Text("Search saved messages…", fontFamily = AnekFont, fontSize = 13.sp, color = NexusColors.InkFaint) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(6.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accent,
                    unfocusedBorderColor = NexusColors.borderFor(eyeTheme),
                    focusedContainerColor = NexusColors.Surface,
                    unfocusedContainerColor = NexusColors.Surface,
                    focusedTextColor = NexusColors.Ice,
                    unfocusedTextColor = NexusColors.Ice
                )
            )

            Spacer(Modifier.height(12.dp))

            if (messages.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("Every voice and typed conversation is saved here privately.", fontFamily = AnekFont, fontSize = 14.sp, color = NexusColors.InkDim)
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(messages, key = { it.id }) { msg ->
                        val isUser = msg.role == MessageRole.USER
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isUser) accent.copy(alpha = 0.14f) else NexusColors.glassTintFor(eyeTheme).copy(alpha = 0.85f))
                                    .border(0.9.dp, if (isUser) accent.copy(alpha = 0.55f) else NexusColors.borderFor(eyeTheme), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 13.dp, vertical = 10.dp)
                            ) {
                                Column {
                                    Text(msg.text, fontFamily = AnekFont, fontSize = 15.sp, lineHeight = 21.sp, color = NexusColors.Ice)
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = buildString {
                                            append(if (isUser) "You" else "Nexus AI")
                                            append(" · ")
                                            append(timeFmt.format(Date(msg.createdAt)))
                                            if (msg.provider.isNotBlank()) { append(" · "); append(msg.provider) }
                                        },
                                        fontFamily = OxaniumFont,
                                        fontSize = 9.sp,
                                        color = NexusColors.InkFaint
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = { Text("Ask Nexus AI…", fontFamily = AnekFont, fontSize = 14.sp, color = NexusColors.InkFaint) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(6.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = accent,
                        unfocusedBorderColor = NexusColors.borderFor(eyeTheme),
                        focusedContainerColor = NexusColors.Surface,
                        unfocusedContainerColor = NexusColors.Surface,
                        focusedTextColor = NexusColors.Ice,
                        unfocusedTextColor = NexusColors.Ice
                    )
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(accent.copy(alpha = if (draft.isBlank()) 0.25f else 1f))
                        .clickable(enabled = draft.isNotBlank()) { onSend(draft); draft = "" },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Send, contentDescription = "Send", tint = NexusColors.BgDeep, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}
