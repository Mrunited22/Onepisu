package com.mrunited.onepisu.model

import java.util.UUID

enum class ServiceCategory(val label: String) {
    AI("AI"),
    SOCIAL("Sosial & Mail")
}

data class ServiceDef(
    val id: String,
    val name: String,
    val url: String,
    val category: ServiceCategory,
    val badgeColorHex: Long,
    val isCustom: Boolean = false
)

data class CookieEntry(
    val url: String,
    val domain: String,
    val name: String,
    val value: String,
    val path: String = "/"
)

data class AccountSlot(
    val id: String = UUID.randomUUID().toString(),
    val serviceId: String,
    val label: String,
    val isFavorite: Boolean = false,
    val cookies: List<CookieEntry> = emptyList(),
    val visitedOrigins: List<String> = emptyList()
)

data class AppState(
    val services: List<ServiceDef>,
    val accounts: List<AccountSlot>,
    val activeAccountId: String? = null
)

object DefaultCatalog {
    val defaultServices = listOf(
        ServiceDef("chatgpt", "ChatGPT", "https://chatgpt.com", ServiceCategory.AI, 0xFF10A37F),
        ServiceDef("gemini", "Gemini", "https://gemini.google.com", ServiceCategory.AI, 0xFF4285F4),
        ServiceDef("claude", "Claude", "https://claude.ai", ServiceCategory.AI, 0xFFD97757),
        ServiceDef("museai", "Muse AI", "https://muse.ai", ServiceCategory.AI, 0xFF2563EB),
        ServiceDef("aistudio", "Google AI Studio", "https://aistudio.google.com", ServiceCategory.AI, 0xFF1A73E8),
        ServiceDef("dola", "Dola", "https://www.cici.com", ServiceCategory.AI, 0xFF8B5CF6),
        ServiceDef("deepseek", "DeepSeek", "https://chat.deepseek.com", ServiceCategory.AI, 0xFF4F46E5),
        ServiceDef("grok", "Grok", "https://grok.com", ServiceCategory.AI, 0xFF64748B),
        ServiceDef("facebook", "Facebook", "https://m.facebook.com", ServiceCategory.SOCIAL, 0xFF1877F2),
        ServiceDef("gmail", "Gmail", "https://mail.google.com/mail/u/0/", ServiceCategory.SOCIAL, 0xFFEA4335),
        ServiceDef("instagram", "Instagram", "https://www.instagram.com", ServiceCategory.SOCIAL, 0xFFE4405F),
        ServiceDef("tiktok", "TikTok", "https://www.tiktok.com", ServiceCategory.SOCIAL, 0xFF334155),
        ServiceDef("youtube", "YouTube", "https://m.youtube.com", ServiceCategory.SOCIAL, 0xFFFF0000),
        ServiceDef("x", "X", "https://x.com", ServiceCategory.SOCIAL, 0xFF475569),
        ServiceDef("github", "GitHub", "https://github.com", ServiceCategory.SOCIAL, 0xFF24292E),
        ServiceDef("threads", "Threads", "https://www.threads.net", ServiceCategory.SOCIAL, 0xFF3F3F46),
        ServiceDef("gdrive", "Google Drive", "https://drive.google.com", ServiceCategory.SOCIAL, 0xFF1FA463),
        ServiceDef("shopee", "Shopee", "https://shopee.co.id", ServiceCategory.SOCIAL, 0xFFEE4D2D),
        ServiceDef("messenger", "Messenger", "https://www.messenger.com", ServiceCategory.SOCIAL, 0xFF0084FF),
        ServiceDef("whatsapp", "WhatsApp Web", "https://web.whatsapp.com", ServiceCategory.SOCIAL, 0xFF25D366)
    )

    fun createInitialState(): AppState {
        val initialAccounts = defaultServices.map { svc ->
            AccountSlot(
                id = "init_${svc.id}_1",
                serviceId = svc.id,
                label = "1 ${svc.name}",
                visitedOrigins = listOf(svc.url)
            )
        }
        return AppState(
            services = defaultServices,
            accounts = initialAccounts,
            activeAccountId = null
        )
    }
}
