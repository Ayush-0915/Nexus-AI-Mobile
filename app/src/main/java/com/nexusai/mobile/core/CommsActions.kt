package com.nexusai.mobile.core

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import java.net.URLEncoder
import java.util.Locale

/**
 * Voice-first Call, SMS & WhatsApp actions with a mandatory Confirm / Cancel guard.
 * Supports English, Hindi & Hinglish phrasing and resolves contact names via Android ContactsContract.
 */
object CommsActions {

    enum class Channel(val label: String) {
        CALL("CALL"),
        SMS("SMS"),
        WHATSAPP("WHATSAPP")
    }

    data class ParsedCommand(
        val channel: Channel,
        val target: String,
        val message: String = ""
    )

    data class ContactMatch(
        val name: String,
        val phone: String
    )

    sealed interface Resolution {
        data class Ready(val action: PendingCommAction) : Resolution
        data class NeedContactsPermission(val command: ParsedCommand) : Resolution
        data class Ambiguous(val names: List<String>) : Resolution
        data class NotFound(val query: String) : Resolution
    }

    private val confirmPhrases = setOf(
        "yes", "yeah", "yep", "confirm", "send", "send it", "call", "call now",
        "go ahead", "do it", "okay send", "ok send", "ok call", "okay", "ok",
        "haan", "ha", "haan bhejo", "bhej do", "bhejo", "kar do", "call karo",
        "हां", "हाँ", "भेज दो", "कॉल करो", "कर दो"
    )

    private val cancelPhrases = setOf(
        "no", "nope", "cancel", "stop", "abort", "dont send", "don't send",
        "never mind", "nevermind", "skip", "dismiss",
        "nahi", "mat bhejo", "rehne do", "ruko", "cancel karo",
        "नहीं", "मत भेजो", "रुको", "रद्द"
    )

    fun isConfirmPhrase(raw: String): Boolean {
        val norm = normalizeDecision(raw)
        return norm in confirmPhrases || confirmPhrases.any { norm.startsWith("$it ") }
    }

    fun isCancelPhrase(raw: String): Boolean {
        val norm = normalizeDecision(raw)
        return norm in cancelPhrases || cancelPhrases.any { norm.startsWith("$it ") }
    }

    private fun normalizeDecision(raw: String): String =
        raw.lowercase(Locale.US)
            .replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    fun parse(raw: String): ParsedCommand? {
        val cleaned = raw.trim().replace(Regex("[.!?।]+$"), "").trim()
        if (cleaned.isEmpty()) return null
        val lower = cleaned.lowercase(Locale.US)

        // 1. WhatsApp (English + Hinglish)
        Regex("^(?:send\\s+)?(?:a\\s+)?whatsapp(?:\\s+message)?\\s+(?:to\\s+)?([^,:]+?)(?:\\s+(?:saying|that|message|:)|,)\\s+(.+)$", RegexOption.IGNORE_CASE)
            .find(cleaned)?.let { m ->
                val target = m.groupValues[1].trim()
                val msg = m.groupValues[2].trim()
                if (target.isNotEmpty() && msg.isNotEmpty()) {
                    return ParsedCommand(Channel.WHATSAPP, target, msg)
                }
            }
        Regex("^(?:whatsapp)\\s+(mom|dad|mama|papa|mummy|bhai|didi|sis|bro|\\+?[0-9][0-9\\s-]{6,}|[a-z]+)\\s+(.+)$", RegexOption.IGNORE_CASE)
            .find(cleaned)?.let { m ->
                val target = m.groupValues[1].trim()
                val msg = m.groupValues[2].trim().replace(Regex("^(?i)(saying|that)\\s+"), "")
                if (target.isNotEmpty() && msg.isNotEmpty() && target.lowercase(Locale.US) !in setOf("open", "kholo", "to", "message")) {
                    return ParsedCommand(Channel.WHATSAPP, target, msg)
                }
            }
        Regex("^(.+?)\\s+ko\\s+whatsapp(?:\\s+message)?\\s+(?:karo|bhejo|send\\s+karo)(?:\\s+(?:ki|saying|:))?\\s*(.+)$", RegexOption.IGNORE_CASE)
            .find(cleaned)?.let { m ->
                val target = m.groupValues[1].trim()
                val msg = m.groupValues[2].trim()
                if (target.isNotEmpty() && msg.isNotEmpty()) {
                    return ParsedCommand(Channel.WHATSAPP, target, msg)
                }
            }

        // 2. SMS / Text (English + Hinglish)
        Regex("^(?:send\\s+)?(?:an?\\s+)?(?:sms|text|message)(?:\\s+to)?\\s+([^,:]+?)(?:\\s+(?:saying|that|:)|,)\\s+(.+)$", RegexOption.IGNORE_CASE)
            .find(cleaned)?.let { m ->
                val target = m.groupValues[1].trim()
                val msg = m.groupValues[2].trim()
                if (target.isNotEmpty() && msg.isNotEmpty()) {
                    return ParsedCommand(Channel.SMS, target, msg)
                }
            }
        Regex("^(?:text|sms)\\s+(mom|dad|mama|papa|mummy|bhai|didi|sis|bro|\\+?[0-9][0-9\\s-]{6,}|[a-z]+)\\s+(.+)$", RegexOption.IGNORE_CASE)
            .find(cleaned)?.let { m ->
                val target = m.groupValues[1].trim()
                val msg = m.groupValues[2].trim()
                if (target.isNotEmpty() && msg.isNotEmpty() && target.lowercase(Locale.US) !in setOf("to", "message")) {
                    return ParsedCommand(Channel.SMS, target, msg)
                }
            }
        Regex("^(.+?)\\s+ko\\s+(?:sms|message|msg)\\s+(?:karo|bhejo|send\\s+karo)(?:\\s+(?:ki|saying|:))?\\s*(.+)$", RegexOption.IGNORE_CASE)
            .find(cleaned)?.let { m ->
                val target = m.groupValues[1].trim()
                val msg = m.groupValues[2].trim()
                if (target.isNotEmpty() && msg.isNotEmpty()) {
                    return ParsedCommand(Channel.SMS, target, msg)
                }
            }

        // 3. Call / Dial (English + Hinglish)
        Regex("^(?:call|phone|dial|ring)\\s+(.+)$", RegexOption.IGNORE_CASE)
            .find(cleaned)?.let { m ->
                val target = m.groupValues[1].trim()
                val tLow = target.lowercase(Locale.US)
                if (target.isNotEmpty() && !tLow.startsWith("back") && tLow !in setOf("history", "log", "me")) {
                    return ParsedCommand(Channel.CALL, target)
                }
            }
        Regex("^(.+?)\\s+ko\\s+(?:call|phone)\\s+(?:karo|lagao|laga\\s+do)$", RegexOption.IGNORE_CASE)
            .find(cleaned)?.let { m ->
                val target = m.groupValues[1].trim()
                if (target.isNotEmpty()) return ParsedCommand(Channel.CALL, target)
            }
        if (lower.startsWith("make a call to ")) {
            val target = cleaned.substring(15).trim()
            if (target.isNotEmpty()) return ParsedCommand(Channel.CALL, target)
        }
        return null
    }

    fun resolve(context: Context, command: ParsedCommand): Resolution {
        // Direct phone number skips ContactsContract lookup completely
        val rawDigits = command.target.replace(Regex("[^0-9+]"), "")
        val digitCount = rawDigits.count { it.isDigit() }
        if (digitCount >= 7 && command.target.all { it.isDigit() || it in "+- ()" }) {
            return Resolution.Ready(
                PendingCommAction(
                    channel = command.channel,
                    contactName = command.target.trim(),
                    phoneNumber = rawDigits,
                    message = command.message
                )
            )
        }

        val hasContacts = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasContacts) return Resolution.NeedContactsPermission(command)

        val matches = findContacts(context, command.target)
        return when {
            matches.isEmpty() -> Resolution.NotFound(command.target)
            matches.size == 1 -> Resolution.Ready(
                PendingCommAction(
                    channel = command.channel,
                    contactName = matches[0].name,
                    phoneNumber = matches[0].phone,
                    message = command.message
                )
            )
            else -> {
                // Exact single name match wins over partial matches
                val exact = matches.filter { it.name.equals(command.target.trim(), ignoreCase = true) }
                if (exact.size == 1) {
                    Resolution.Ready(
                        PendingCommAction(command.channel, exact[0].name, exact[0].phone, command.message)
                    )
                } else {
                    Resolution.Ambiguous(matches.take(4).map { it.name })
                }
            }
        }
    }

    fun execute(context: Context, action: PendingCommAction): String {
        return try {
            when (action.channel) {
                Channel.CALL -> {
                    val hasCallPerm = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.CALL_PHONE
                    ) == PackageManager.PERMISSION_GRANTED
                    val intentAction = if (hasCallPerm) Intent.ACTION_CALL else Intent.ACTION_DIAL
                    val intent = Intent(intentAction, Uri.parse("tel:${Uri.encode(action.phoneNumber)}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    if (hasCallPerm) "Calling ${action.contactName}…" else "Opening dialer for ${action.contactName}."
                }
                Channel.SMS -> {
                    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(action.phoneNumber)}")).apply {
                        putExtra("sms_body", action.message)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                    "Opening SMS to ${action.contactName}."
                }
                Channel.WHATSAPP -> {
                    val digits = normalizeWhatsAppPhone(action.phoneNumber)
                    val encodedText = URLEncoder.encode(action.message, "UTF-8")
                    val uri = Uri.parse("https://api.whatsapp.com/send?phone=$digits&text=$encodedText")
                    val pm = context.packageManager
                    val waIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                        setPackage("com.whatsapp")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    val target = when {
                        waIntent.resolveActivity(pm) != null -> waIntent
                        else -> Intent(Intent.ACTION_VIEW, uri).apply {
                            setPackage("com.whatsapp.w4b")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }.takeIf { it.resolveActivity(pm) != null }
                            ?: Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(target)
                    "Opening WhatsApp to ${action.contactName}."
                }
            }
        } catch (e: Exception) {
            "Couldn't launch ${action.channel.label}: ${e.message ?: "app unavailable"}"
        }
    }

    fun formatConfirmationPrompt(action: PendingCommAction): String = when (action.channel) {
        Channel.CALL -> "Call ${action.contactName}? Say Confirm to dial, or Cancel."
        Channel.SMS -> "Send SMS to ${action.contactName}: \"${action.message}\". Say Confirm or Cancel."
        Channel.WHATSAPP -> "Send WhatsApp to ${action.contactName}: \"${action.message}\". Say Confirm or Cancel."
    }

    fun normalizeWhatsAppPhone(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return when {
            digits.length == 10 -> "91$digits" // Default India country code for 10-digit mobile numbers
            digits.length == 11 && digits.startsWith("0") -> "91${digits.drop(1)}"
            else -> digits
        }
    }

    private fun findContacts(context: Context, query: String): List<ContactMatch> {
        val needle = query.trim().lowercase(Locale.US)
        if (needle.isEmpty()) return emptyList()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
        val args = arrayOf("%${query.trim()}%")

        val seenNumbers = mutableSetOf<String>()
        val exact = mutableListOf<ContactMatch>()
        val starts = mutableListOf<ContactMatch>()
        val contains = mutableListOf<ContactMatch>()

        runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                selection,
                args,
                null
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIdx)?.trim().orEmpty()
                    val num = cursor.getString(numIdx)?.trim().orEmpty()
                    if (name.isEmpty() || num.isEmpty()) continue
                    val norm = num.filter { it.isDigit() }.takeLast(10)
                    if (!seenNumbers.add("$name|$norm")) continue
                    val match = ContactMatch(name, num)
                    val nLow = name.lowercase(Locale.US)
                    when {
                        nLow == needle -> exact.add(match)
                        nLow.startsWith(needle) -> starts.add(match)
                        else -> contains.add(match)
                    }
                }
            }
        }
        return (exact + starts + contains)
    }
}
