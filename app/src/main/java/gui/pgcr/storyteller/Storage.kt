package gui.pgcr.storyteller

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import androidx.compose.ui.unit.em
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*

internal const val PREFS_NAME = "lyron_story_data"
internal const val USER_STORIES_KEY = "user_stories"
internal const val STORY_STATS_KEY = "story_reading_stats"
internal const val USER_PROFILE_KEY = "user_profile"
internal const val FAVORITE_IDS_KEY = "favorite_story_ids"

internal fun loadStoryStats(context: PlatformContext): Map<String, StoryStats> {
    val raw = context.keyValueStore(PREFS_NAME)
        .getString(STORY_STATS_KEY, null) ?: return emptyMap()
    return runCatching {
        val root = JSONObject(raw)
        buildMap {
            val keys = root.keys()
            while (keys.hasNext()) {
                val storyId = keys.next()
                val json = root.optJSONObject(storyId) ?: continue
                fun readCounts(name: String): Map<String, Int> {
                    val counts = json.optJSONObject(name) ?: JSONObject()
                    return buildMap {
                        val countKeys = counts.keys()
                        while (countKeys.hasNext()) {
                            val key = countKeys.next()
                            put(key, counts.optInt(key).coerceAtLeast(0))
                        }
                    }
                }
                put(storyId, StoryStats(
                    chapterVisits = readCounts("chapterVisits"),
                    pathTraversals = readCounts("pathTraversals"),
                    endingVisits = readCounts("endingVisits"),
                    completedReadings = json.optInt("completedReadings").coerceAtLeast(0)
                ))
            }
        }
    }.getOrDefault(emptyMap())
}

internal fun saveStoryStats(context: PlatformContext, stats: Map<String, StoryStats>) {
    val root = JSONObject()
    stats.forEach { (storyId, value) ->
        fun toJson(counts: Map<String, Int>) = JSONObject().apply {
            counts.forEach { (key, count) -> put(key, count.coerceAtLeast(0)) }
        }
        root.put(storyId, JSONObject()
            .put("chapterVisits", toJson(value.chapterVisits))
            .put("pathTraversals", toJson(value.pathTraversals))
            .put("endingVisits", toJson(value.endingVisits))
            .put("completedReadings", value.completedReadings.coerceAtLeast(0)))
    }
    context.keyValueStore(PREFS_NAME)
        .edit().putString(STORY_STATS_KEY, root.toString()).apply()
}

internal fun loadUserStories(context: PlatformContext): List<Story> {
    val raw = context.keyValueStore(PREFS_NAME)
        .getString(USER_STORIES_KEY, null) ?: return emptyList()
    return try {
        val array = JSONArray(raw)
        buildList {
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                val chaptersJson = item.optJSONArray("chapters") ?: JSONArray()
                val chapters = buildList {
                    for (j in 0 until chaptersJson.length()) {
                        val chapter = chaptersJson.getJSONObject(j)
                        val spansJson = chapter.optJSONArray("spans") ?: JSONArray()
                        val spans = buildList {
                            for (k in 0 until spansJson.length()) {
                                val span = spansJson.getJSONObject(k)
                                add(RichSpan(span.optInt("start"), span.optInt("end"), span.optBoolean("bold"), span.optBoolean("italic"), span.optBoolean("underline"), span.optBoolean("strikethrough"), span.optInt("heading")))
                            }
                        }
                        val paragraphsJson = chapter.optJSONArray("paragraphs") ?: JSONArray()
                        val paragraphs = buildList {
                            for (k in 0 until paragraphsJson.length()) {
                                val paragraph = paragraphsJson.getJSONObject(k)
                                add(RichParagraph(paragraph.optInt("start"), paragraph.optInt("end"), paragraph.optString("alignment", "left")))
                            }
                        }
                        val choicesJson = chapter.optJSONArray("choices") ?: JSONArray()
                        val choices = buildList {
                            for (c in 0 until choicesJson.length()) {
                                val choice = choicesJson.getJSONObject(c)
                                add(StoryChoice(
                                    text = choice.optString("text"),
                                    nextChapterId = choice.optString("nextChapterId").takeIf { it.isNotBlank() && it != "null" },
                                    endsStory = choice.optBoolean("endsStory"),
                                    id = choice.optString("id").takeIf { it.isNotBlank() && it != "null" } ?: run {
                                        UUID.nameUUIDFromBytes("$j|${chapter.optString("title")}|${chapter.optString("body")}|$c|${choice.optString("text")}|${choice.optString("nextChapterId")}".toByteArray()).toString()
                                    }
                                ))
                            }
                        }
                        val imagesJson = chapter.optJSONArray("images") ?: JSONArray()
                        val images = buildList {
                            for (imageIndex in 0 until imagesJson.length()) {
                                val image = imagesJson.getJSONObject(imageIndex)
                                val uri = image.optString("uri").takeIf { it.isNotBlank() && it != "null" }
                                if (uri != null) add(ChapterImage(
                                    uri = uri,
                                    position = image.optInt("position").coerceAtLeast(0),
                                    caption = image.optString("caption"),
                                    id = image.optString("id").ifBlank { UUID.randomUUID().toString() }
                                ))
                            }
                        }
                        add(Chapter(chapter.optString("title"), chapter.optString("body"), spans, paragraphs,
                            chapter.optString("id").takeIf { it.isNotBlank() && it != "null" } ?: run {
                                UUID.nameUUIDFromBytes("$j|${chapter.optString("title").trim()}|${chapter.optString("body")}".toByteArray()).toString()
                            }, choices,
                            chapter.optBoolean("isEnding", false),
                            chapter.optString("endingMessage", "Você chegou a um desfecho desta história."), images,
                            chapter.optBoolean("isDraft", false),
                            chapter.optString("curiosities")))
                    }
                }
                val tagsJson = item.optJSONArray("tags") ?: JSONArray()
                val tags = buildList {
                    for (t in 0 until tagsJson.length()) {
                        val tag = tagsJson.optString(t).trim()
                        if (tag.isNotBlank()) add(tag)
                    }
                }.distinct()
                val classificationsJson = item.optJSONArray("classifications") ?: JSONArray()
                val classifications = buildList {
                    for (c in 0 until classificationsJson.length()) {
                        val value = classificationsJson.optString(c).trim()
                        if (value in STORY_CLASSIFICATIONS) add(value)
                    }
                }.distinct()
                val genresJson = item.optJSONArray("genres")
                val genres = if (genresJson != null) {
                    buildList {
                        for (g in 0 until genresJson.length()) {
                            val value = genresJson.optString(g).trim()
                            if (value.isNotBlank()) add(value)
                        }
                    }.distinct().take(MAX_STORY_GENRES)
                } else {
                    item.optString("genre").trim().takeIf { it.isNotBlank() }?.let { listOf(it) }.orEmpty()
                }
                add(Story(
                    title = item.optString("title"),
                    author = item.optString("author"),
                    genres = genres,
                    description = item.optString("description"),
                    rating = item.optString("rating", "Livre"),
                    chapters = chapters,
                    coverImageUri = item.optString("coverImageUri").takeIf { it.isNotBlank() && it != "null" },
                    tags = tags,
                    classifications = classifications,
                    contentWarnings = item.optString("contentWarnings").ifBlank {
                        defaultContentWarningFor(item.optString("rating", "Livre"))
                    },
                    status = item.optString("status", STATUS_IN_PROGRESS).takeIf { it in STORY_STATUSES } ?: STATUS_IN_PROGRESS,
                    editable = item.optBoolean("editable", true),
                    lastUpdated = item.optLong("lastUpdated", System.currentTimeMillis()),
                    remoteId = item.optString("remoteId").takeIf { it.isNotBlank() && it != "null" },
                    remoteUpdatedAt = item.optString("remoteUpdatedAt").takeIf { it.isNotBlank() && it != "null" },
                    remoteOwnerId = item.optString("remoteOwnerId").takeIf { it.isNotBlank() && it != "null" },
                    curiosities = item.optString("curiosities"),
                    id = item.optString("id").takeIf { it.isNotBlank() && it != "null" } ?: run {
                        UUID.nameUUIDFromBytes("$i|${item.toString()}".toByteArray()).toString()
                    }
                ))
            }
        }
    } catch (_: Exception) { emptyList() }
}

internal fun loadUserProfile(context: PlatformContext): UserProfile {
    val raw = context.keyValueStore(PREFS_NAME)
        .getString(USER_PROFILE_KEY, null) ?: return UserProfile()
    return runCatching {
        val json = JSONObject(raw)
        UserProfile(
            fullName = json.optString("fullName"),
            nickname = json.optString("nickname"),
            useFullNameAsAuthor = json.optBoolean("useFullNameAsAuthor", false),
            photoUri = json.optString("photoUri").takeIf { it.isNotBlank() && it != "null" },
            username = json.optString("username"),
            avatarPath = json.optString("avatarPath").takeIf { it.isNotBlank() && it != "null" },
            bio = json.optString("bio"),
            publicBio = json.optBoolean("publicBio", true),
            publicWritten = json.optBoolean("publicWritten", true),
            publicFavorites = json.optBoolean("publicFavorites", false)
        )
    }.getOrDefault(UserProfile())
}

internal fun saveUserProfile(context: PlatformContext, profile: UserProfile) {
    val json = JSONObject()
        .put("fullName", profile.fullName)
        .put("nickname", profile.nickname)
        .put("useFullNameAsAuthor", profile.useFullNameAsAuthor)
        .put("photoUri", profile.photoUri ?: JSONObject.NULL)
        .put("username", profile.username)
        .put("avatarPath", profile.avatarPath ?: JSONObject.NULL)
        .put("bio", profile.bio)
        .put("publicBio", profile.publicBio)
        .put("publicWritten", profile.publicWritten)
        .put("publicFavorites", profile.publicFavorites)
    context.keyValueStore(PREFS_NAME)
        .edit().putString(USER_PROFILE_KEY, json.toString()).apply()
}

internal const val APP_SETTINGS_KEY = "app_settings"


internal const val READING_PROGRESS_KEY = "reading_progress_map"

internal fun loadReadingProgressMap(context: PlatformContext): Map<String, ReadingProgress> {
    val raw = context.keyValueStore(PREFS_NAME)
        .getString(READING_PROGRESS_KEY, null) ?: return emptyMap()
    return runCatching {
        val json = JSONObject(raw)
        buildMap {
            json.keys().forEach { key ->
                val obj = json.optJSONObject(key) ?: return@forEach
                put(
                    key,
                    ReadingProgress(
                        chapterIndex = obj.optInt("chapterIndex", 0),
                        pageIndex = obj.optInt("pageIndex", 0),
                        updatedAt = obj.optLong("updatedAt", 0L),
                        bodyOffset = obj.optInt("bodyOffset", -1),
                        scrollFraction = obj.optDouble("scrollFraction", -1.0).toFloat()
                    )
                )
            }
        }
    }.getOrDefault(emptyMap())
}

internal fun saveReadingProgress(
    context: PlatformContext,
    storyId: String,
    chapterIndex: Int,
    pageIndex: Int,
    bodyOffset: Int = -1,
    scrollFraction: Float = -1f
) {
    if (storyId.isBlank()) return
    val prefs = context.keyValueStore(PREFS_NAME)
    val map = loadReadingProgressMap(context).toMutableMap()
    map[storyId] = ReadingProgress(chapterIndex, pageIndex, System.currentTimeMillis(), bodyOffset, scrollFraction)
    val json = JSONObject()
    map.forEach { (id, p) ->
        json.put(
            id,
            JSONObject()
                .put("chapterIndex", p.chapterIndex)
                .put("pageIndex", p.pageIndex)
                .put("updatedAt", p.updatedAt)
                .put("bodyOffset", p.bodyOffset)
                .put("scrollFraction", p.scrollFraction.toDouble())
        )
    }
    prefs.edit().putString(READING_PROGRESS_KEY, json.toString()).apply()
}

private const val READING_RESTART_BASELINE_KEY = "reading_restart_baseline"

/** Contagem de finais (StoryStats.endCount) no momento em que a pessoa escolheu "Ler novamente"/"Começar leitura". */
internal fun loadRestartBaseline(context: PlatformContext, storyId: String): Int {
    val raw = context.keyValueStore(PREFS_NAME)
        .getString(READING_RESTART_BASELINE_KEY, null) ?: return 0
    return runCatching { JSONObject(raw).optInt(storyId, 0) }.getOrDefault(0)
}

internal fun saveRestartBaseline(context: PlatformContext, storyId: String, endCount: Int) {
    if (storyId.isBlank()) return
    val prefs = context.keyValueStore(PREFS_NAME)
    val json = runCatching { JSONObject(prefs.getString(READING_RESTART_BASELINE_KEY, null) ?: "{}") }
        .getOrDefault(JSONObject())
    json.put(storyId, endCount)
    prefs.edit().putString(READING_RESTART_BASELINE_KEY, json.toString()).apply()
}

internal fun clearReadingProgress(context: PlatformContext, storyId: String) {
    if (storyId.isBlank()) return
    val prefs = context.keyValueStore(PREFS_NAME)
    val map = loadReadingProgressMap(context).toMutableMap()
    if (map.remove(storyId) != null) {
        val json = JSONObject()
        map.forEach { (id, p) ->
            json.put(
                id,
                JSONObject()
                    .put("chapterIndex", p.chapterIndex)
                    .put("pageIndex", p.pageIndex)
                    .put("updatedAt", p.updatedAt)
            )
        }
        prefs.edit().putString(READING_PROGRESS_KEY, json.toString()).apply()
    }
}

internal fun loadAppSettings(context: PlatformContext): AppSettings {
    val raw = context.keyValueStore(PREFS_NAME)
        .getString(APP_SETTINGS_KEY, null) ?: return AppSettings()
    return runCatching {
        val json = JSONObject(raw)
        AppSettings(
            themeId = json.optString("themeId", "dark").let { if (it == "night_blue_light") "soft_light" else it },
            amoled = json.optBoolean("amoled", false),
            customDarkPrimary = json.optLong("customDarkPrimary", 0xFFB69CFF),
            customDarkSecondary = json.optLong("customDarkSecondary", 0xFF101014),
            customDarkTertiary = json.optLong("customDarkTertiary", 0xFFAAA7B5),
            customLightPrimary = json.optLong("customLightPrimary", 0xFF6B4EFF),
            customLightSecondary = json.optLong("customLightSecondary", 0xFFF4F1EA),
            customLightTertiary = json.optLong("customLightTertiary", 0xFF6A6475),
            defaultReaderFontSize = json.optDouble("defaultReaderFontSize", 18.0).toFloat().coerceIn(8f, 32f),
            showSampleStories = json.optBoolean("showSampleStories", false),
            confirmBeforeExport = json.optBoolean("confirmBeforeExport", true),
            readerThemeId = json.optString("readerThemeId", "amethyst_night"),
            readerMode = json.optString("readerMode", "continuous"),
            readerFontFamily = json.optString("readerFontFamily", "system"),
            appFontFamily = json.optString("appFontFamily", "system"),
            loadCustomFonts = json.optBoolean("loadCustomFonts", true),
            readerLineHeight = json.optDouble("readerLineHeight", 1.55).toFloat().coerceIn(1.2f, 2.2f),
            readerMarginDp = json.optDouble("readerMarginDp", 20.0).toFloat().coerceIn(8f, 48f),
            notifyFavorites = json.optBoolean("notifyFavorites", true),
            notifyFollowedAuthors = json.optBoolean("notifyFollowedAuthors", true),
            notifyCommentsOnStory = json.optBoolean("notifyCommentsOnStory", true),
            notifyRepliesToComments = json.optBoolean("notifyRepliesToComments", true),
            textOutline = json.optBoolean("textOutline", true),
            shelfView = json.optBoolean("shelfView", false),
            readerTextColor = json.optLong("readerTextColor", 0L),
            bookOpenAnimation = json.optBoolean("bookOpenAnimation", true),
            readerOrientation = json.optString("readerOrientation", "portrait")
                .takeIf { id -> READER_ORIENTATION_OPTIONS.any { it.first == id } } ?: "portrait",
            readerDualPage = json.optBoolean("readerDualPage", false),
            tvMode = json.optString("tvMode", "auto").takeIf { id -> TV_MODE_OPTIONS.any { it.first == id } } ?: "auto"
        )
    }.getOrDefault(AppSettings())
}

internal fun saveAppSettings(context: PlatformContext, settings: AppSettings) {
    val json = JSONObject()
        .put("themeId", settings.themeId)
        .put("amoled", settings.amoled)
        .put("customDarkPrimary", settings.customDarkPrimary)
        .put("customDarkSecondary", settings.customDarkSecondary)
        .put("customDarkTertiary", settings.customDarkTertiary)
        .put("customLightPrimary", settings.customLightPrimary)
        .put("customLightSecondary", settings.customLightSecondary)
        .put("customLightTertiary", settings.customLightTertiary)
        .put("defaultReaderFontSize", settings.defaultReaderFontSize.toDouble())
        .put("showSampleStories", settings.showSampleStories)
        .put("confirmBeforeExport", settings.confirmBeforeExport)
        .put("readerThemeId", settings.readerThemeId)
        .put("readerMode", settings.readerMode)
        .put("readerFontFamily", settings.readerFontFamily)
        .put("appFontFamily", settings.appFontFamily)
        .put("loadCustomFonts", settings.loadCustomFonts)
        .put("readerLineHeight", settings.readerLineHeight.toDouble())
        .put("readerMarginDp", settings.readerMarginDp.toDouble())
        .put("notifyFavorites", settings.notifyFavorites)
        .put("notifyFollowedAuthors", settings.notifyFollowedAuthors)
        .put("notifyCommentsOnStory", settings.notifyCommentsOnStory)
        .put("notifyRepliesToComments", settings.notifyRepliesToComments)
        .put("textOutline", settings.textOutline)
        .put("shelfView", settings.shelfView)
        .put("readerTextColor", settings.readerTextColor)
        .put("bookOpenAnimation", settings.bookOpenAnimation)
        .put("readerOrientation", settings.readerOrientation)
        .put("readerDualPage", settings.readerDualPage)
        .put("tvMode", settings.tvMode)
    context.keyValueStore(PREFS_NAME)
        .edit().putString(APP_SETTINGS_KEY, json.toString()).apply()
}

internal fun loadFavoriteIds(context: PlatformContext): Set<String> {
    val raw = context.keyValueStore(PREFS_NAME)
        .getString(FAVORITE_IDS_KEY, null) ?: return emptySet()
    return runCatching {
        val array = JSONArray(raw)
        buildSet {
            for (i in 0 until array.length()) {
                val id = array.optString(i)
                if (id.isNotBlank()) add(id)
            }
        }
    }.getOrDefault(emptySet())
}

internal fun saveFavoriteIds(context: PlatformContext, ids: Set<String>) {
    val array = JSONArray()
    ids.forEach { array.put(it) }
    context.keyValueStore(PREFS_NAME)
        .edit().putString(FAVORITE_IDS_KEY, array.toString()).apply()
}

internal fun saveUserStories(context: PlatformContext, stories: List<Story>) {
    val array = JSONArray()
    stories.forEach { story ->
        val chapters = JSONArray()
        story.chapters.forEach { chapter ->
            val spans = JSONArray()
            chapter.spans.forEach { span ->
                spans.put(JSONObject().put("start", span.start).put("end", span.end)
                    .put("bold", span.bold).put("italic", span.italic).put("underline", span.underline).put("strikethrough", span.strikethrough).put("heading", span.heading))
            }
            val paragraphs = JSONArray()
            chapter.paragraphs.forEach { paragraph ->
                paragraphs.put(JSONObject().put("start", paragraph.start).put("end", paragraph.end)
                    .put("alignment", paragraph.alignment))
            }
            val choices = JSONArray()
            chapter.choices.forEach { choice ->
                choices.put(JSONObject().put("text", choice.text)
                    .put("nextChapterId", choice.nextChapterId ?: JSONObject.NULL)
                    .put("endsStory", choice.endsStory).put("id", choice.id))
            }
            val images = JSONArray()
            chapter.images.forEach { image ->
                images.put(JSONObject().put("uri", image.uri).put("position", image.position).put("caption", image.caption).put("id", image.id))
            }
            chapters.put(JSONObject().put("title", chapter.title).put("body", chapter.body)
                .put("spans", spans).put("paragraphs", paragraphs).put("id", chapter.id)
                .put("choices", choices).put("isEnding", chapter.isEnding)
                .put("endingMessage", chapter.endingMessage).put("images", images).put("isDraft", chapter.isDraft)
                .put("curiosities", chapter.curiosities))
        }
        val tagsJson = JSONArray()
        story.tags.forEach { tagsJson.put(it) }
        val classificationsJson = JSONArray()
        story.classifications.forEach { classificationsJson.put(it) }
        val genresJson = JSONArray()
        story.genres.forEach { genresJson.put(it) }
        array.put(JSONObject()
            .put("title", story.title)
            .put("author", story.author)
            .put("genre", story.genre)
            .put("genres", genresJson)
            .put("description", story.description)
            .put("rating", story.rating)
            .put("chapters", chapters)
            .put("coverImageUri", story.coverImageUri ?: JSONObject.NULL)
            .put("tags", tagsJson)
            .put("classifications", classificationsJson)
            .put("contentWarnings", story.contentWarnings)
            .put("status", story.status)
            .put("editable", story.editable)
            .put("lastUpdated", story.lastUpdated)
            .put("remoteId", story.remoteId ?: JSONObject.NULL)
            .put("remoteUpdatedAt", story.remoteUpdatedAt ?: JSONObject.NULL)
            .put("remoteOwnerId", story.remoteOwnerId ?: JSONObject.NULL)
            .put("curiosities", story.curiosities)
            .put("id", story.id))
    }
    context.keyValueStore(PREFS_NAME)
        .edit().putString(USER_STORIES_KEY, array.toString()).apply()
}
