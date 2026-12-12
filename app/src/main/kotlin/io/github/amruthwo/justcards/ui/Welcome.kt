// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.amruthwo.justcards.Settings
import kotlinx.coroutines.launch

private data class Page(val image: String, val title: String, val text: String)

private val pages = listOf(
    Page("freeplay", "A deck of cards in your pocket", "Deal, draw, play and pass, just like at a real table. No accounts, no ads, and no internet needed."),
    Page("launcher", "Friends join from any phone", "Host from your Android phone. Friends scan the QR code, type the six-digit code at amruthwo.github.io/JustCards, or find your game in the app."),
    Page("give", "Drag, tap and give", "Drag a card to play it, tap cards to select them, and drop a card on someone's seat to hand it to them face down."),
    Page("crazy-eights", "Real games, with hints", "Crazy Eights, Go Fish, Blackjack, two kinds of poker, Hearts, Spades, Euchre and three solitaires. The app keeps the rules, suggests a move if you like, and says why when something isn't allowed."),
    Page("blackjack", "Play money only", "Blackjack chips never cost anything. A tablet or laptop can be the shared table, latecomers wait for the next game, and hosting can move to another phone."),
)

/** A short tour with screenshots, shown on first launch and from Settings or Home. */
@Composable
fun Welcome(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val state = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    val images = remember {
        pages.associate { p -> p.image to runCatching { ctx.assets.open("welcome/${p.image}.webp").use { BitmapFactory.decodeStream(it) }?.asImageBitmap() }.getOrNull() }
    }
    fun finish() { Settings.setSeenWelcome(true); onDone() }
    BackHandler { if (state.currentPage > 0) scope.launch { state.animateScrollToPage(state.currentPage - 1) } else finish() }
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).windowInsetsPadding(WindowInsets.safeDrawing).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { TextButton(onClick = ::finish) { Text("Skip") } }
        HorizontalPager(state, Modifier.weight(1f).fillMaxWidth()) { i ->
            val p = pages[i]
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    images[p.image]?.let {
                        Image(it, null, Modifier.widthIn(max = 300.dp).shadow(8.dp, RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp)), contentScale = ContentScale.Fit)
                    }
                }
                Text(p.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(p.text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 480.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(pages.size) { i ->
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (i == state.currentPage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant))
            }
        }
        Spacer(Modifier.height(16.dp))
        val last = state.currentPage == pages.lastIndex
        Button(onClick = { if (last) finish() else scope.launch { state.animateScrollToPage(state.currentPage + 1) } }, Modifier.fillMaxWidth().widthIn(max = 480.dp)) {
            Text(if (last) "Let's play" else "Next")
        }
    }
}
