package com.netflixpro.tv.data.model

enum class SourceEngine(val badge: String, val displayName: String) {
    STALKER("STALKER", "Stalker Portal"),
    XTREAM("XTREAM", "Xtream IPTV"),
    STREMIO("STREMIO", "Stremio Addon"),
    CLOUD("CLOUD", "Cloud Direct")
}

data class XtreamAccountConfig(
    val id: String,
    val name: String,
    val baseUrl: String,
    val username: String,
    val password: String,
    val fromGist: Boolean = false,
    val enabled: Boolean = true
)

data class StalkerPortalConfig(
    val id: String,
    val name: String,
    val portalUrl: String,
    val macAddress: String,
    val deviceId: String = "",
    val deviceId2: String = "",
    val serialNumber: String = "",
    val fromGist: Boolean = false,
    val enabled: Boolean = true
)

data class StremioAddonConfig(
    val id: String,
    val name: String,
    val manifestUrl: String,
    val fromGist: Boolean = false,
    val enabled: Boolean = true
)

data class GistProviderBundle(
    val gistUrl: String,
    val xtreamAccounts: List<XtreamAccountConfig> = emptyList(),
    val stalkerPortals: List<StalkerPortalConfig> = emptyList(),
    val stremioAddons: List<StremioAddonConfig> = emptyList(),
    val directCloudUrls: List<String> = emptyList(),
    val fetchedAtMs: Long = System.currentTimeMillis(),
    val error: String? = null
) {
    val totalCount: Int
        get() = xtreamAccounts.size + stalkerPortals.size + stremioAddons.size
}

data class StalkerPlaybackMeta(
    val portal: StalkerPortalConfig,
    val cmd: String,
    val mediaType: String = "vod",
    val episodeNum: Int? = null,
    val movieId: String = "",
    val isSeries: Boolean = false
)

data class ResolvedStream(
    val id: String,
    val title: String,
    val url: String,
    val engine: SourceEngine,
    val sourceName: String,
    val quality: String = "HD",
    val languageLabel: String = "Global",
    val categoryName: String = "",
    val isHindiPriority: Boolean = false,
    val matchScore: Int = 80,
    val isVerifiedReachable: Boolean = false,
    val priorityScore: Int = 0,
    val headers: Map<String, String> = emptyMap(),
    val subtitleUrls: List<String> = emptyList(),
    val stalkerMeta: StalkerPlaybackMeta? = null
) {
    val isLazyStalkerUrl: Boolean
        get() = url.startsWith("stalker://lazy/")
}

data class SourceScanEntry(
    val sourceName: String,
    val engine: SourceEngine,
    val foundCount: Int,
    val note: String = ""
)

data class PlaybackSession(
    val sessionId: String = java.util.UUID.randomUUID().toString(),
    val mediaItem: MediaItem,
    val streams: List<ResolvedStream> = emptyList(),
    val activeStreamIndex: Int = 0,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeTitle: String? = null,
    val seasonEpisodes: List<EpisodeInfo> = emptyList(),
    val startPositionMs: Long = 0L,
    val isResolvingMore: Boolean = false,
    val resolutionStatus: String = "",
    val completedSources: Int = 0,
    val totalSources: Int = 0,
    val resolutionError: String? = null,
    val isLiveStream: Boolean = false,
    val checkedSources: List<SourceScanEntry> = emptyList()
) {
    val displayTitle: String
        get() = if (seasonNumber != null && episodeNumber != null) {
            "${mediaItem.title} • S${seasonNumber}E${episodeNumber}"
        } else {
            mediaItem.title
        }

    val nextEpisode: EpisodeInfo?
        get() {
            if (seasonNumber == null || episodeNumber == null) return null
            return seasonEpisodes
                .sortedBy { it.episodeNumber }
                .firstOrNull { it.episodeNumber > episodeNumber }
        }
}
