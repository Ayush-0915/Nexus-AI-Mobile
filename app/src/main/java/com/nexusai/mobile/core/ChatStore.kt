package com.nexusai.mobile.core

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Local-first SQLite chat storage matching Nexus AI desktop guarantees:
 * every voice and typed turn is auto-saved on-device with search and full Markdown/TXT export.
 */
class ChatStore(context: Context) : SQLiteOpenHelper(context, "nexus_mobile.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE messages (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                role TEXT NOT NULL,
                text TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                provider TEXT NOT NULL DEFAULT '',
                language TEXT NOT NULL DEFAULT 'en-IN',
                spoken INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_messages_time ON messages(created_at DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun append(
        role: MessageRole,
        text: String,
        provider: String = "",
        language: String = "en-IN",
        spoken: Boolean = false
    ): ChatMessage {
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("role", role.id)
            put("text", text)
            put("created_at", now)
            put("provider", provider)
            put("language", language)
            put("spoken", if (spoken) 1 else 0)
        }
        val id = writableDatabase.insert("messages", null, values)
        return ChatMessage(id, role, text, now, provider, language, spoken)
    }

    fun listRecent(limit: Int = 200, query: String = ""): List<ChatMessage> {
        val clean = query.trim()
        val sql: String
        val args: Array<String>
        if (clean.isEmpty()) {
            sql = "SELECT id, role, text, created_at, provider, language, spoken FROM messages ORDER BY id DESC LIMIT ?"
            args = arrayOf(limit.toString())
        } else {
            sql = "SELECT id, role, text, created_at, provider, language, spoken FROM messages WHERE text LIKE ? ORDER BY id DESC LIMIT ?"
            args = arrayOf("%$clean%", limit.toString())
        }
        val out = mutableListOf<ChatMessage>()
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                out.add(
                    ChatMessage(
                        id = c.getLong(0),
                        role = MessageRole.from(c.getString(1)),
                        text = c.getString(2),
                        createdAt = c.getLong(3),
                        provider = c.getString(4),
                        language = c.getString(5),
                        spoken = c.getInt(6) == 1
                    )
                )
            }
        }
        return out.asReversed()
    }

    fun exportAll(markdown: Boolean): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        val sb = StringBuilder()
        if (markdown) {
            sb.appendLine("# Nexus AI Mobile Chat History")
            sb.appendLine()
        }
        readableDatabase.rawQuery(
            "SELECT role, text, created_at, provider FROM messages ORDER BY id ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val role = when (MessageRole.from(c.getString(0))) {
                    MessageRole.USER -> "You"
                    MessageRole.ASSISTANT -> "Nexus AI"
                    MessageRole.SYSTEM -> "System"
                }
                val ts = fmt.format(Date(c.getLong(2)))
                val text = c.getString(1)
                if (markdown) {
                    sb.appendLine("### $role · $ts")
                    sb.appendLine(text)
                    sb.appendLine()
                } else {
                    sb.appendLine("[$ts] $role: $text")
                }
            }
        }
        return sb.toString()
    }

    fun clearAll() {
        writableDatabase.delete("messages", null, null)
    }
}
