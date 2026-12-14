package com.tubetax.app

/**
 * Recognises YouTube playing outside the YouTube app (Chrome, Samsung Internet, Firefox, …).
 * Browsers publish a media session + media notification for a playing video, and for
 * YouTube that notification carries the site (e.g. "m.youtube.com").
 */
object Browser {

    private val YT_HOSTS = listOf("youtube.com", "youtu.be", "youtube-nocookie.com")

    /** A host like youtube.com / m.youtube.com / music.youtube.com / youtu.be anywhere in the text. */
    private val YT_HOST_IN_TEXT = Regex(
        "(?<![\\w.-])(?:[a-z0-9-]+\\.)*(?:youtube\\.com|youtu\\.be|youtube-nocookie\\.com)(?![\\w-])"
    )

    /** True for youtube.com, m.youtube.com, music.youtube.com, youtu.be… but not "google.com/search?q=youtube.com". */
    fun isYoutubeUrl(raw: String): Boolean {
        var t = raw.trim().lowercase()
        t = t.substringAfter("://", t)
        val host = t.substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':')
        if (host.isEmpty() || host.contains(' ')) return false
        return YT_HOSTS.any { host == it || host.endsWith(".$it") }
    }

    private val INSTA_HOST_IN_TEXT = Regex("(?<![\\w.-])(?:[a-z0-9-]+\\.)*(?:instagram\\.com|instagr\\.am)(?![\\w-])")

    /** Does a media notification / metadata text show an Instagram site? */
    fun mentionsInstagram(text: String): Boolean = mentionsHost(text.lowercase(), INSTA_HOST_IN_TEXT)

    private val NETFLIX_HOST_IN_TEXT = Regex("(?<![\\w.-])(?:[a-z0-9-]+\\.)*netflix\\.com(?![\\w-])")

    /** Does a media notification / metadata text show the Netflix site? */
    fun mentionsNetflix(text: String): Boolean = mentionsHost(text.lowercase(), NETFLIX_HOST_IN_TEXT)

    /** YouTube, Instagram or Netflix: the sites whose playback counts toward the budget. */
    fun mentionsLimitedSite(text: String) = mentionsYoutube(text) || mentionsInstagram(text) || mentionsNetflix(text)

    private fun mentionsHost(t: String, re: Regex) = re.findAll(t).any { m ->
        val before = t.substring(0, m.range.first)
        !before.endsWith("=") && !before.endsWith("q=")
    }

    /** Does a media notification / metadata text show a YouTube site? */
    fun mentionsYoutube(text: String): Boolean {
        val t = text.lowercase()
        // Don't count a search page that merely mentions youtube.com in its query.
        return YT_HOST_IN_TEXT.findAll(t).any { m ->
            val before = t.substring(0, m.range.first)
            !before.endsWith("=") && !before.endsWith("q=")
        }
    }
}
