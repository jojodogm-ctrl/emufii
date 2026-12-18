package eu.emufii.app.nativeds.edition

/**
 * The DSi editions this phone plays through the native runner: our BPS over the player's own
 * dump, then the game's own lobby. Both run on the same resident and take the same network
 * profile (`emufii-kart-profile-v1`); only the catalogue entry and the admission intent differ.
 */
enum class EditionGame(
    val gameId: String,
    /** Exact base cartridge (game code) the catalogue's BPS applies to. */
    val baseGameCode: String,
    val gameName: String,
    /** Admission intent: Kart asks for a public room, Emufio Bros for its "play" lobby. */
    val intent: String,
) {
    KART(NativeEdition.KART, "AMCP", "Mario Kart DS", "public"),
    BROS(NativeEdition.BROS, "A2DP", "New Super Mario Bros.", "play");

    val title: String get() = "$gameName Emufii"

    companion object {
        fun of(gameId: String?): EditionGame? = entries.firstOrNull { it.gameId == gameId }
    }
}
