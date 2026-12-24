package com.github.jankoran90.showlyfin.feature.listen.player

data class PlayerState(
    val isActive: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val title: String = "",
    val author: String? = null,
    /** F9: kdo knihu čte (z ABS relace), série a číslo dílu — řádek pod autorem v přehrávači. */
    val narrator: String? = null,
    /** N96: hraje díl audioknihy z YouTube — přehrávač ji ukáže jako knihu („Autor · čte X“, Verze). */
    val book: EpisodeBook? = null,
    /** N101 (tester 2.0.35): název pořadu hraného dílu — mini přehrávač ho ukáže pod názvem dílu. */
    val showTitle: String? = null,
    val seriesName: String? = null,
    val seriesSequence: String? = null,
    /** Hraje stažená kopie v telefonu (lokální relace bez serveru). */
    val isOfflineCopy: Boolean = false,
    val coverUrl: String? = null,
    /** Vyparsovaný host (+profese) právě hrané epizody — poutač v přehrávači/mini-playeru. */
    val guest: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1f,
    val currentChapterTitle: String? = null,
    val currentChapterIndex: Int? = null,
    val sleepMinutesLeft: Int? = null,
    /** Sleep timer „do konce kapitoly/epizody" je aktivní. */
    val sleepAtEnd: Boolean = false,
    /** True = hraje podcast epizoda (single track, fronta) místo audioknihy (kapitoly). */
    val isPodcastEpisode: Boolean = false,
    /** ABS itemId právě hrané položky (kniha/podcast) — pro highlight v detailu. */
    val currentItemId: String? = null,
    /** episodeId právě hrané podcast epizody — pro highlight ve frontě. */
    val currentEpisodeId: String? = null,
    /** Velikost přeskoku ◀▶ v sekundách (z nastavení). */
    val skipSeconds: Int = 30,
    /** Zobrazovat zbývající čas místo celkové délky (z nastavení). */
    val showRemainingTime: Boolean = false,
    /** Zobrazit tlačítko rychlosti / časovače v přehrávači (z nastavení). */
    val showSpeedButton: Boolean = true,
    val showSleepButton: Boolean = true,
    /** Akce swipe doprava ve frontě: 0=stáhnout, 1=přehrát, 2=na začátek (z nastavení). */
    val queueSwipeAction: Int = 0,
    /** Swipe doleva / doprava ve frontě: 0 vypnuto, 1 odebrat, 2 stáhnout, 3 přehrát, 4 na začátek. */
    val queueSwipeLeft: Int = 0,
    val queueSwipeRight: Int = 0,
    /** AMPHORA F4: zesílení hlasu jen pro tento pořad / knihu (null = jako v Nastavení). */
    val showBoost: Int? = null,
    /** AMPHORA F4: po spánku nabídnout návrat na místo, kde jsi ještě nespal. */
    val wakeOffer: ListenPlayerPrefs.WakeMark? = null,
)
