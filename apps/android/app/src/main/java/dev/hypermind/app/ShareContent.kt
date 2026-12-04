package dev.hypermind.app

import android.content.Intent

data class SharedContent(
    val url: String? = null,
    val text: String? = null,
    val sharedText: String? = null,
)

private val sharedUrlPattern = Regex("https?://[^\\s<>]+", RegexOption.IGNORE_CASE)

/** Converts standard Android text shares into the URL/text shape accepted by POST /v1/items. */
fun readSharedContent(intent: Intent): SharedContent? {
    if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) return null

    val parts = mutableListOf<String>()
    intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString()?.trim()
        ?.takeIf(String::isNotBlank)?.let(parts::add)
    if (intent.action == Intent.ACTION_SEND) {
        intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim()
            ?.takeIf(String::isNotBlank)?.let(parts::add)
    } else {
        @Suppress("DEPRECATION")
        intent.getCharSequenceArrayListExtra(Intent.EXTRA_TEXT)
            ?.map { it.toString().trim() }
            ?.filter(String::isNotBlank)
            ?.forEach(parts::add)
    }

    val dataUrl = intent.dataString?.takeIf {
        it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
    }
    if (dataUrl != null && parts.none { it.contains(dataUrl) }) parts.add(dataUrl)

    val payload = parts.distinct().joinToString("\n").trim()
    if (payload.isBlank()) return null

    val match = sharedUrlPattern.find(payload) ?: return SharedContent(text = payload)
    val url = match.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}')
    if (url.isBlank()) return SharedContent(text = payload)
    val remainder = payload.removeRange(match.range).trim()
    return SharedContent(url = url, sharedText = remainder.ifBlank { null })
}
