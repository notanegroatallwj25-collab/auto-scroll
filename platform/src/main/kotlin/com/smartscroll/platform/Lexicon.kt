package com.smartscroll.platform

import java.text.Normalizer
import java.util.Locale

/** Localised words the detectors look for. Everything is compared after [normalize]. */
object Lexicon {
    private val marks = Regex("\\p{Mn}+")
    private val spaces = Regex("\\s+")

    /** Lower-cases, strips diacritics/tashkeel and maps every digit script to ASCII. */
    fun normalize(raw: String): String {
        val decomposed = Normalizer.normalize(raw.lowercase(Locale.ROOT), Normalizer.Form.NFKD)
        val sb = StringBuilder(decomposed.length)
        for (c in decomposed) {
            when {
                c == '\u0640' || Character.getType(c) == Character.FORMAT.toInt() -> Unit // tatweel, bidi marks
                Character.isDigit(c) -> sb.append(Character.digit(c, 10))
                else -> sb.append(c)
            }
        }
        return sb.toString().replace(marks, "").replace(spaces, " ").trim()
    }

    private fun words(vararg w: String) = w.map(::normalize).toSet()

    /** Unambiguous disclosure labels. */
    val sponsored = words(
        "Sponsored", "Promoted", "Advertisement", "Promoted content",
        "مُموَّل", "إعلان مُموَّل", "إعلان ممول", "برعاية", "محتوى ممول",
        "Sponsorisé", "Commandité", "Publicité",
        "Patrocinado", "Publicidad", "Publicidade", "Promocionado",
        "Gesponsert", "Werbung", "Anzeige", "Sponsorizzato", "Gesponsord",
        "Sponsorlu", "Bersponsor", "Disponsori", "Реклама", "प्रायोजित", "広告", "광고", "赞助内容", "贊助",
    )

    /** Short labels that are probably an ad badge but need a second clue. */
    val adBadge = words("Ad", "Ads", "إعلان", "Anuncio", "Anúncio", "Annonce", "Iklan", "Reklam")

    /** Buttons that normally accompany an ad. */
    val callToAction = words(
        "Learn more", "Shop now", "Install", "Install now", "Download", "Sign up", "Order now",
        "Book now", "Get offer", "Get quote", "Visit site", "Visit website", "Visit advertiser",
        "Contact us", "Apply now", "Subscribe now", "Play game", "Send message", "Open app",
        "لمعرفة المزيد", "معرفة المزيد", "اعرف المزيد", "تسوق الآن", "تثبيت", "تنزيل", "اشتراك",
        "زيارة الموقع", "اطلب الآن", "احجز الآن", "اتصل بنا",
        "En savoir plus", "Acheter", "Installer", "Télécharger", "Más información", "Comprar", "Instalar",
        "Saiba mais", "Mehr dazu", "Mehr erfahren", "Jetzt einkaufen", "Installieren", "Daha fazla bilgi",
    )

    /** The two buttons on an ad's end card. */
    val viewButton = callToAction + words("View", "View now", "Voir", "Ver", "Ansehen", "Görüntüle")
    val closeButton = words("Close", "Fermer", "Cerrar", "Fechar", "Schließen", "Chiudi", "Kapat", "Replay")

    /** Sentences that appear only on a live broadcast in the feed. */
    private val liveInvitation = words(
        "Tap to watch LIVE", "Watch LIVE", "LIVE now", "Join LIVE", "Tap to join LIVE",
        "انقر لمشاهدة البث المباشر", "اضغط لمشاهدة البث المباشر", "شاهد البث المباشر", "مباشر الآن", "بث مباشر الآن",
        "Regarder le LIVE", "Ver LIVE", "LIVE ansehen", "LIVE izle", "CANLI izle",
    )
    private val liveBadge = words("LIVE", "مباشر", "بث مباشر", "CANLI", "EN DIRECT", "EN VIVO")

    /** Short labels only, so a caption that mentions a live event does not count. */
    fun isLiveInvitation(text: String) = text.length <= 45 && liveInvitation.any { it in text }
    fun isLiveBadge(text: String) = text in liveBadge

    val loading = words("Loading", "Loading…", "Loading...", "جارٍ التحميل", "جاري التحميل", "Chargement", "Cargando", "Wird geladen")

    private val photoWord = words(
        "photo", "image", "picture", "slide", "صورة", "الصورة", "foto", "imagen", "imagem", "bild", "fotoğraf", "gambar",
    )
    private val photoBy = words("photo by", "image by", "صورة بواسطة", "foto de", "photo de", "foto von")
    private val playback = words(
        "play or pause", "pause video", "play video", "video player", "double tap to play", "تشغيل أو إيقاف", "إيقاف الفيديو",
    )

    private val number = Regex("\\d{1,5}")
    private val counter = Regex("^(\\d{1,2}) ?[/\u2044] ?(\\d{1,2})$")
    private val spokenCounter = Regex("(\\d{1,2}) ?(?:of|/|من|de|von|di|sur|dari) ?(\\d{1,2})(?!\\d)")

    /** Parses "2/7" (exact label only). [text] must already be normalised. */
    fun exactPage(text: String): PageInfo? = counter.find(text)?.toPage()

    /** Parses "Photo 2 of 7 by ...", which is only trusted next to a word meaning photo. */
    fun spokenPage(text: String): PageInfo? =
        if (photoWord.any { it in text }) spokenCounter.find(text)?.toPage() else null

    /**
     * Parses a spoken playback position: "2 minutes 15 seconds of 2 minutes 37 seconds" or "0:15 / 2:37".
     * Only number order matters, so it works in any language. [text] must already be normalised.
     */
    fun playbackPosition(text: String): Float? {
        val numbers = number.findAll(text).map { it.value.toLong() }.toList()
        if (numbers.size !in setOf(2, 4, 6)) return null
        fun seconds(parts: List<Long>) = parts.fold(0L) { acc, n -> acc * 60 + n }
        val elapsed = seconds(numbers.take(numbers.size / 2))
        val total = seconds(numbers.drop(numbers.size / 2))
        return if (total > 0 && elapsed <= total) elapsed.toFloat() / total else null
    }

    fun isPhotoCredit(text: String) = photoBy.any(text::startsWith)
    fun isPhotoBadge(text: String) = text in photoWord
    fun isPlaybackHint(text: String) = playback.any { it in text }

    private fun MatchResult.toPage(): PageInfo? {
        val (current, total) = destructured.let { (a, b) -> a.toInt() to b.toInt() }
        return PageInfo(current, total).takeIf { total in 2..MAX_PAGES && current in 1..total }
    }

    /** TikTok allows 35 photos and Instagram 20; anything larger is not a page counter. */
    const val MAX_PAGES = 40
}
