package com.ambiance.hycross.sound.brain

/** What can be read from a song's name without asking anyone. */
object SongText {
    private val SPACES = Regex("""\s+""")
    private val BRACKETS = Regex("""\s*[(\[{][^)\]}]*[)\]}]""")
    private val TAIL = Regex("""\s+(?:feat\.?|ft\.?|featuring|with)\s+.*$|\s*[|–—-]\s+(?:from|official|lyric|full|audio|video|remaster|original|soundtrack|title).*$""", RegexOption.IGNORE_CASE)
    private val NAMES = Regex("""\s*(?:,|&|\+|/|;| x | and | feat\.? | ft\.? )\s*""", RegexOption.IGNORE_CASE)

    private fun plain(text: String) = text.lowercase().replace(SPACES, " ").trim()

    /** What a song is saved under. Its version words stay in: an unplugged version sounds different. */
    fun key(title: String, artist: String): String = plain(title) + "\n" + plain(artist)

    /** The bare title, to search with: no brackets, no "from the film", no "feat.". */
    fun bare(title: String): String = title.replace(BRACKETS, "").replace(TAIL, "").trim().ifEmpty { title.trim() }

    /** Each artist by themselves. */
    fun artists(artist: String): List<String> = artist.split(NAMES).map { plain(it) }.filter { it.isNotEmpty() }

    private fun words(list: String) = Regex("""(?<![\p{L}\p{N}])(?:$list)(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)

    // The first that matches wins: a "lofi remix" is lo-fi, and a podcast about dance music is talk.
    private val TITLE_WORDS = listOf(
        words("""podcast|episode|ep\.? ?\d+|audio ?book|chapter \d+|interview|news|pravachan|satsang|katha|sermon|stand-?up""") to Style.SPEECH,
        words("""lo-?fi|slowed|reverb|chill ?mix|jukebox lofi|sleep|rain sounds""") to Style.LOFI,
        words("""unplugged|acoustic|stripped|piano version|guitar version|raw version""") to Style.ACOUSTIC,
        words("""bass ?boost(?:ed)?""") to Style.NEUTRAL,
        words("""remix|club mix|extended mix|dance mix|party mix|mashup|bhangra|dhol|garba|dandiya|tapori|dj""") to Style.DANCE,
        words("""raag|raga|bhajan|aarti|arti|mantra|stotram|chalisa|kirtan|shloka|suprabhatam|ghazal|thumri|qawwali|naat|shabad|gurbani|symphony|sonata|concerto|nocturne|prelude|adagio""") to Style.CLASSICAL,
    )

    /** Words in the title that say how the song sounds, or in the album for those a whole album has. Null when none does. */
    fun fromTitle(title: String, album: String): Style? =
        title.replace(GUESTS, "").let { bare -> TITLE_WORDS.firstOrNull { it.first.containsMatchIn(bare) }?.second }
            ?: TITLE_WORDS.firstOrNull { it.second in FROM_ALBUM && it.first.containsMatchIn(album) }?.second

    /** "feat. DJ Snake" says who sings, not that it is a remix. */
    private val GUESTS = Regex("""[(\[]?(?<![\p{L}\p{N}])(?:feat|ft|featuring)(?![\p{L}\p{N}])[^)\]]*[)\]]?""", RegexOption.IGNORE_CASE)

    private val FROM_ALBUM = setOf(Style.SPEECH, Style.LOFI, Style.CLASSICAL, Style.ACOUSTIC)

    /** A few well known names, for when there is no internet. Only a first guess. */
    private val ARTISTS: Map<String, Style> = buildMap {
        fun all(style: Style, names: String) = names.split(',').forEach { put(it.trim(), style) }
        all(
            Style.FILM,
            "arijit singh, shreya ghoshal, atif aslam, kk, sonu nigam, jubin nautiyal, darshan raval, armaan malik, lata mangeshkar, asha bhosle, " +
                "kishore kumar, mohammed rafi, mukesh, kumar sanu, alka yagnik, udit narayan, sunidhi chauhan, mohit chauhan, pritam, vishal-shekhar, " +
                "a.r. rahman, a. r. rahman, ar rahman, sachin-jigar, amit trivedi, b praak, neha kakkar, sid sriram, s.p. balasubrahmanyam, k. s. chithra, " +
                "vijay prakash, sonu kakkar, rahat fateh ali khan, papon, ankit tiwari, stebin ben, vishal mishra",
        )
        all(
            Style.HIPHOP,
            "sidhu moose wala, ap dhillon, karan aujla, shubh, divine, raftaar, badshah, yo yo honey singh, honey singh, king, kr\$na, emiway bantai, " +
                "mc stan, naezy, seedhe maut, ikka, bohemia, drake, eminem, kendrick lamar, travis scott, 50 cent, j. cole, kanye west, jay-z, post malone, " +
                "future, lil baby, 21 savage, nicki minaj, cardi b",
        )
        all(Style.DANCE, "diljit dosanjh, mika singh, daler mehndi, guru randhawa, imran khan, jazzy b, tesher, major lazer, dj snake, pitbull, sean paul")
        all(
            Style.EDM,
            "martin garrix, avicii, marshmello, alan walker, david guetta, calvin harris, the chainsmokers, tiësto, tiesto, skrillex, kygo, zedd, swedish house mafia, " +
                "nucleya, ritviz, kshmr, lost stories, deadmau5, hardwell, fred again.., illenium",
        )
        all(Style.POP, "justin bieber, taylor swift, ed sheeran, dua lipa, ariana grande, shawn mendes, charlie puth, the weeknd, bruno mars, billie eilish, maroon 5, bts, blackpink, harry styles")
        all(Style.ROCK, "metallica, ac/dc, linkin park, nirvana, queen, guns n' roses, green day, foo fighters, iron maiden, pink floyd, led zeppelin, arctic monkeys, imagine dragons, coldplay, the local train, indian ocean")
        all(Style.CLASSICAL, "jagjit singh, ghulam ali, pankaj udhas, anup jalota, bhimsen joshi, m. s. subbulakshmi, m.s. subbulakshmi, nusrat fateh ali khan, hariprasad chaurasia, ravi shankar, zakir hussain, ludwig van beethoven, wolfgang amadeus mozart, johann sebastian bach")
        all(Style.ACOUSTIC, "prateek kuhad, anuv jain, osho jain, raghav meattle, jack johnson, passenger, ben howard")
    }

    fun fromArtist(artist: String): Style? = ARTISTS[plain(artist)] ?: artists(artist).firstNotNullOfOrNull { ARTISTS[it] }
}
