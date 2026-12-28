package org.aeronavis.summary

import java.io.InputStream

enum class NoticeType(val resourceName: String, val title: String) {
    PRIVACY("notices/privacy.txt", "Privacy Notice"),
    TERMS("notices/terms.txt", "Terms of Use"),
    ATTRIBUTION("notices/attribution.txt", "Open-Source & Map Attributions")
}

data class NoticeDocument(
    val type: NoticeType,
    val title: String,
    val body: String,
    val availableOffline: Boolean
)

/**
 * Loads replaceable bundled notice text independently of UI or persistence logic.
 */
interface NoticeProvider {
    fun loadNotice(type: NoticeType): NoticeDocument
    fun loadAllNotices(): List<NoticeDocument> = NoticeType.entries.map(::loadNotice)
}

class BundledNoticeProvider(
    private val resourceOpener: (String) -> InputStream? = { path ->
        BundledNoticeProvider::class.java.classLoader?.getResourceAsStream(path)
    }
) : NoticeProvider {

    override fun loadNotice(type: NoticeType): NoticeDocument {
        val stream = resourceOpener(type.resourceName)
            ?: return NoticeDocument(
                type = type,
                title = type.title,
                body = "Bundled notice '${type.resourceName}' is unavailable.",
                availableOffline = false
            )

        return stream.bufferedReader(Charsets.UTF_8).use { reader ->
            val text = reader.readText().trim()
            if (text.isEmpty()) {
                NoticeDocument(
                    type = type,
                    title = type.title,
                    body = "Bundled notice '${type.resourceName}' is empty.",
                    availableOffline = false
                )
            } else {
                NoticeDocument(
                    type = type,
                    title = type.title,
                    body = text,
                    availableOffline = true
                )
            }
        }
    }
}
