package com.nexusai.mobile.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexusai.mobile.core.EyeTheme
import com.nexusai.mobile.core.PcSnapshot
import com.nexusai.mobile.core.PendingSyncItem
import com.nexusai.mobile.ui.components.BlueprintBackdrop
import com.nexusai.mobile.ui.components.ChamferGlassCard
import com.nexusai.mobile.ui.theme.AnekFont
import com.nexusai.mobile.ui.theme.NexusColors
import com.nexusai.mobile.ui.theme.OxaniumFont

@Composable
fun SyncScreen(
    isPaired: Boolean,
    syncUrl: String,
    snapshot: PcSnapshot?,
    queue: List<PendingSyncItem>,
    statusMessage: String,
    eyeTheme: EyeTheme,
    onPair: (String) -> Boolean,
    onUnpair: () -> Unit,
    onSyncNow: () -> Unit,
    onAddTask: (String) -> Unit,
    onAddNote: (String) -> Unit,
    onMarkDone: (String, String) -> Unit
) {
    val accent = NexusColors.accentFor(eyeTheme)
    var linkInput by remember { mutableStateOf("") }
    var itemInput by remember { mutableStateOf("") }
    var isNote by remember { mutableStateOf(false) }
    var pairError by remember { mutableStateOf<String?>(null) }

    BlueprintBackdrop(eyeTheme = eyeTheme) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("ENCRYPTED PC SYNC", fontFamily = OxaniumFont, fontSize = 15.sp, letterSpacing = 2.sp, color = accent)
            Text(
                text = "Optional zero-knowledge link to your Windows Nexus AI PC via your own Cloudflare mailbox. End-to-end encrypted with HKDF + AES-256-GCM.",
                fontFamily = AnekFont,
                fontSize = 13.sp,
                color = NexusColors.InkDim
            )

            if (!isPaired) {
                ChamferGlassCard(eyeTheme = eyeTheme) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Pair with Windows PC", fontFamily = AnekFont, fontSize = 16.sp, color = NexusColors.Ice)
                        Text(
                            "On your PC, open Nexus AI Settings → Connections → Phone, then paste the pairing link (https://…/#k=…).",
                            fontFamily = AnekFont,
                            fontSize = 13.sp,
                            color = NexusColors.InkDim
                        )
                        OutlinedTextField(
                            value = linkInput,
                            onValueChange = { linkInput = it; pairError = null },
                            placeholder = { Text("https://your-node.workers.dev/#k=…", fontSize = 12.sp) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            shape = RoundedCornerShape(6.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = accent,
                                unfocusedBorderColor = NexusColors.borderFor(eyeTheme),
                                focusedTextColor = NexusColors.Ice,
                                unfocusedTextColor = NexusColors.Ice
                            )
                        )
                        if (pairError != null) {
                            Text(pairError!!, fontFamily = AnekFont, fontSize = 12.sp, color = NexusColors.Amber)
                        }
                        Button(
                            onClick = {
                                if (!onPair(linkInput)) pairError = "Invalid pairing link. Expected https://…/#k=<43-char key>."
                                else linkInput = ""
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = NexusColors.BgDeep),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("PAIR SECURELY", fontFamily = OxaniumFont)
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(syncUrl, fontFamily = OxaniumFont, fontSize = 11.sp, color = NexusColors.Green, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = onSyncNow) { Text("SYNC", fontFamily = OxaniumFont, fontSize = 11.sp, color = accent) }
                    Spacer(Modifier.width(6.dp))
                    OutlinedButton(onClick = onUnpair) { Text("UNPAIR", fontFamily = OxaniumFont, fontSize = 11.sp, color = NexusColors.InkDim) }
                }

                if (statusMessage.isNotBlank()) {
                    Text(statusMessage, fontFamily = AnekFont, fontSize = 12.sp, color = NexusColors.InkDim)
                }

                ChamferGlassCard(eyeTheme = eyeTheme) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("FROM YOUR PC", fontFamily = OxaniumFont, fontSize = 10.sp, letterSpacing = 1.2.sp, color = accent)
                        Text(snapshot?.lead ?: "Waiting for your PC's first encrypted snapshot.", fontFamily = AnekFont, fontSize = 18.sp, color = NexusColors.Ice)
                        if (!snapshot?.why.isNullOrBlank()) Text(snapshot!!.why, fontFamily = AnekFont, fontSize = 13.sp, color = NexusColors.InkDim)
                        snapshot?.leadId?.let { id ->
                            OutlinedButton(onClick = { onMarkDone(id, snapshot.lead) }) {
                                Text("MARK DONE", fontFamily = OxaniumFont, fontSize = 11.sp, color = NexusColors.Green)
                            }
                        }
                    }
                }

                if (!snapshot?.next.isNullOrEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("UP NEXT", fontFamily = OxaniumFont, fontSize = 10.sp, letterSpacing = 1.2.sp, color = NexusColors.InkDim)
                        snapshot!!.next.forEach { t ->
                            ChamferGlassCard(eyeTheme = eyeTheme, chamfer = 8.dp) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(t.title, fontFamily = AnekFont, fontSize = 14.sp, color = NexusColors.Ice)
                                        Text(t.whenLabel, fontFamily = AnekFont, fontSize = 12.sp, color = if (t.late) NexusColors.Amber else NexusColors.InkDim)
                                    }
                                    Text(
                                        text = "DONE",
                                        fontFamily = OxaniumFont,
                                        fontSize = 10.sp,
                                        color = accent,
                                        modifier = Modifier.clickable { onMarkDone(t.id, t.title) }.padding(6.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                ChamferGlassCard(eyeTheme = eyeTheme) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ModePill("Task", !isNote, accent) { isNote = false }
                            ModePill("Note / Remember", isNote, accent) { isNote = true }
                        }
                        OutlinedTextField(
                            value = itemInput,
                            onValueChange = { itemInput = it },
                            placeholder = { Text(if (isNote) "Save a note to your PC…" else "Add a task for your PC…") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            shape = RoundedCornerShape(6.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = accent,
                                unfocusedBorderColor = NexusColors.borderFor(eyeTheme),
                                focusedTextColor = NexusColors.Ice,
                                unfocusedTextColor = NexusColors.Ice
                            )
                        )
                        Button(
                            onClick = {
                                if (itemInput.isNotBlank()) {
                                    if (isNote) onAddNote(itemInput) else onAddTask(itemInput)
                                    itemInput = ""
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = NexusColors.BgDeep),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (isNote) "QUEUE ENCRYPTED NOTE" else "QUEUE ENCRYPTED TASK", fontFamily = OxaniumFont)
                        }
                    }
                }

                if (queue.isNotEmpty()) {
                    Text("WAITING FOR PC (${queue.size})", fontFamily = OxaniumFont, fontSize = 10.sp, color = NexusColors.Amber)
                    queue.forEach { q -> Text("• ${q.kind.uppercase()}: ${q.text}", fontFamily = AnekFont, fontSize = 13.sp, color = NexusColors.InkDim) }
                }
            }
        }
    }
}

@Composable
private fun ModePill(
    label: String,
    selected: Boolean,
    accent: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(if (selected) accent.copy(alpha = 0.2f) else NexusColors.Bg)
            .border(1.dp, if (selected) accent else NexusColors.LineDim, RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(label, fontFamily = AnekFont, fontSize = 12.sp, color = if (selected) accent else NexusColors.InkDim)
    }
}
