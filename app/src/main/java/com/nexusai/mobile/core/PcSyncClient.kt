package com.nexusai.mobile.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Optional zero-knowledge sync client talking to the user's own Cloudflare Worker (`cloud/worker.js`).
 * Everything is encrypted with `PcSyncCrypto` before leaving the phone.
 */
class PcSyncClient(private val prefs: SecurePrefs) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    val isPaired: Boolean
        get() = prefs.syncUrl.isNotEmpty() && prefs.syncMasterKey.length >= 43

    sealed class SyncResult {
        data class Ok(val snapshot: PcSnapshot?, val flushed: Int) : SyncResult()
        data class Unauthorized(val message: String) : SyncResult()
        data class Error(val message: String) : SyncResult()
    }

    fun pair(pairingLink: String): Boolean {
        val parsed = PcSyncCrypto.parsePairingLink(pairingLink) ?: return false
        prefs.syncUrl = parsed.first
        prefs.syncMasterKey = parsed.second
        return true
    }

    fun unpair() {
        prefs.clearSync()
    }

    fun enqueueTask(text: String) {
        val q = prefs.loadSyncQueue().toMutableList()
        q.add(PendingSyncItem(UUID.randomUUID().toString(), "task", text.trim()))
        prefs.saveSyncQueue(q)
    }

    fun enqueueNote(text: String) {
        val q = prefs.loadSyncQueue().toMutableList()
        q.add(PendingSyncItem(UUID.randomUUID().toString(), "note", text.trim()))
        prefs.saveSyncQueue(q)
    }

    fun enqueueDone(taskId: String, title: String) {
        val q = prefs.loadSyncQueue().toMutableList()
        q.add(PendingSyncItem(UUID.randomUUID().toString(), "done", title, taskId))
        prefs.saveSyncQueue(q)
    }

    suspend fun syncNow(): SyncResult = withContext(Dispatchers.IO) {
        if (!isPaired) return@withContext SyncResult.Error("Not paired yet. Paste your PC pairing link first.")
        val url = prefs.syncUrl
        val crypto = runCatching { PcSyncCrypto(prefs.syncMasterKey) }
            .getOrElse { return@withContext SyncResult.Error("Saved pairing key is invalid.") }

        var flushed = 0
        val remaining = prefs.loadSyncQueue().toMutableList()
        for (item in prefs.loadSyncQueue()) {
            val payload = JSONObject()
                .put("id", item.id)
                .put("kind", item.kind)
                .put("at", item.createdAt)
                .apply {
                    if (item.kind == "done") put("task", item.taskId).put("title", item.text)
                    else put("text", item.text)
                }
            val sealed = crypto.seal("inbox:${item.id}", payload.toString())
            val body = JSONObject().put("id", item.id).put("box", sealed).toString()
            val req = Request.Builder()
                .url("$url/v1/inbox")
                .header("Authorization", "Bearer ${crypto.phoneToken}")
                .post(body.toRequestBody(jsonType))
                .build()
            runCatching { http.newCall(req).execute() }.onSuccess { resp ->
                resp.use {
                    if (it.code == 401) {
                        return@withContext SyncResult.Unauthorized("Access withdrawn by PC. Pair again from desktop Settings.")
                    }
                    if (it.isSuccessful) {
                        remaining.removeAll { r -> r.id == item.id }
                        flushed++
                    }
                }
            }.onFailure {
                return@withContext SyncResult.Error("Could not reach cloud node: ${it.message ?: "offline"}")
            }
        }
        prefs.saveSyncQueue(remaining)

        val getReq = Request.Builder()
            .url("$url/v1/snapshot")
            .header("Authorization", "Bearer ${crypto.phoneToken}")
            .get()
            .build()
        return@withContext runCatching {
            http.newCall(getReq).execute().use { resp ->
                when (resp.code) {
                    401 -> SyncResult.Unauthorized("Access withdrawn by PC. Pair again from desktop Settings.")
                    404 -> SyncResult.Ok(prefs.loadSnapshot(), flushed)
                    in 200..299 -> {
                        val raw = resp.body?.string().orEmpty()
                        val o = JSONObject(raw)
                        val seq = o.getLong("seq")
                        val currentSeq = prefs.loadSnapshot()?.seq ?: 0L
                        if (seq > currentSeq) {
                            val opened = crypto.open("snapshot:$seq", o.getString("box"))
                            prefs.saveSnapshot(opened, seq)
                        }
                        SyncResult.Ok(prefs.loadSnapshot(), flushed)
                    }
                    else -> SyncResult.Error("Cloud node returned HTTP ${resp.code}.")
                }
            }
        }.getOrElse {
            SyncResult.Error("Offline: ${it.message ?: "network error"}")
        }
    }
}
