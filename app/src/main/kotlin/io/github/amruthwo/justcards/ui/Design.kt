// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui

import android.content.Context
import androidx.compose.ui.graphics.Color
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** design/cards.json: card geometry shared with the web client. */
@Serializable
data class CardGeometry(
    val width: Float,
    val height: Float,
    val radius: Float,
    val border: Float,
    val suits: Map<String, String>,
    val star: String,
    val index: IndexSpec,
    val pips: PipSpec,
    val court: CourtSpec,
    val switch: SwitchSpec,
    val tee: TeeSpec,
) {
    /** Tee Time's deck: band colors, the Eagle's and Mulligan's colors and glyphs, and sizes in card units. */
    @Serializable data class TeeSpec(
        val bands: Map<String, String>, val eagle: String, val mulligan: String, val glyphs: Map<String, String>,
        val ball: Float, val dimple: Float, val centreText: Float, val cornerText: Float, val cornerGlyph: Float,
    )
    @Serializable data class IndexSpec(val x: Float, val rankBaseline: Float, val rankSize: Float, val pipTop: Float, val pipSize: Float)
    @Serializable data class PipSpec(val size: Float, val aceSize: Float, val layouts: Map<String, List<List<Float>>>)
    /** Switcheroo's deck: colors, each color's symbol, action glyphs, and sizes in card units. */
    @Serializable data class SwitchSpec(
        val colours: Map<String, String>, val wild: String, val symbols: Map<String, String>, val glyphs: Map<String, String>,
        val panel: Panel, val centreText: Float, val cornerText: Float, val cornerSymbol: Float, val wheel: Float,
    ) { @Serializable data class Panel(val size: Float, val radius: Float) }
    @Serializable data class CourtSpec(val insetX: Float, val insetY: Float, val radius: Float, val letterSize: Float, val pipSize: Float)
}

/** design/themes.json: colors, motion and layout tokens shared with the web client. */
@Serializable
data class DesignTokens(
    val themes: List<ThemeSpec>,
    val fourColor: Map<String, String>,
    val fourColorDark: Map<String, String>,
    val wildCard: WildCard,
    val motion: Motion,
    val layout: Layout,
    /** Profile circle colors; index 0 means "let the host pick". */
    val avatarColors: List<String>,
    val avatarEmoji: List<String>,
) {
    /** The circle color for a player's [color] index (wraps; 0 and unknown get a stable pick from [fallback]). */
    fun avatar(color: Int, fallback: Int = 0): String {
        val n = avatarColors.size - 1
        val i = if (color in 1..n) color else 1 + Math.floorMod(fallback, n)
        return avatarColors[i]
    }

    /** A round's wild cards (5-Star Rummy) are drawn on amber, the same in every theme, with the light cards' suit colors. */
    @Serializable data class WildCard(val face: String, val edge: String, val ink: String, val red: String, val court: String, val courtLine: String)
    @Serializable data class Motion(val move: SpringSpec, val lift: SpringSpec, val dealStaggerMs: Int)
    @Serializable data class SpringSpec(val damping: Float, val stiffness: Float)
    @Serializable data class Layout(val cardAspect: Float, val handOverlapMin: Float, val handMaxRotate: Float, val liftFraction: Float)
}

@Serializable
data class ThemeSpec(
    val id: String,
    val name: String,
    val dark: Boolean,
    val table: TableColors,
    val card: CardColors,
    val ui: UiColors,
) {
    @Serializable data class TableColors(val base: String, val center: String, val line: String)
    @Serializable data class CardColors(
        val face: String, val edge: String, val ink: String, val red: String,
        val court: String, val courtLine: String,
        val back: String, val backPattern: String, val backAccent: String,
        val selected: String, val font: String,
    )
    @Serializable data class UiColors(
        val primary: String, val onPrimary: String, val secondary: String, val tertiary: String,
        val surface: String, val onSurface: String, val onTable: String,
        val primaryContainer: String = primary, val onPrimaryContainer: String = onPrimary,
        val secondaryContainer: String = surface, val onSecondaryContainer: String = onSurface,
        val tertiaryContainer: String = surface, val onTertiaryContainer: String = onSurface,
        val surfaceContainerHigh: String = surface,
    )
}

/** "#RRGGBB" to a Compose color. */
fun hex(s: String): Color = Color(0xFF000000 or s.removePrefix("#").toLong(16))

/** Loaded once from assets; tiny files. */
object Design {
    private val json = Json { ignoreUnknownKeys = true }
    lateinit var cards: CardGeometry; private set
    lateinit var tokens: DesignTokens; private set

    fun load(context: Context) {
        if (::cards.isInitialized) return
        cards = json.decodeFromString(context.assets.open("design/cards.json").bufferedReader().readText())
        tokens = json.decodeFromString(context.assets.open("design/themes.json").bufferedReader().readText())
    }

    /** For tests on the JVM: the same design files, read as text. */
    fun loadFrom(cardsJson: String, themesJson: String) {
        cards = json.decodeFromString(cardsJson)
        tokens = json.decodeFromString(themesJson)
    }

    fun theme(id: String): ThemeSpec = tokens.themes.firstOrNull { it.id == id } ?: tokens.themes.first()
}
