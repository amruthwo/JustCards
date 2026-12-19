// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards

import android.app.Application
import io.github.amruthwo.justcards.play.HostTable
import io.github.amruthwo.justcards.host.Discovery
import io.github.amruthwo.justcards.ui.Design

class JustCardsApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Design.load(this)
        io.github.amruthwo.justcards.ui.cards.Courts.init(this)
        Settings.init(this)
        // Packs before the table: a saved table may be playing a pack's game.
        io.github.amruthwo.justcards.packs.PackStore.init(this)
        io.github.amruthwo.justcards.packs.Gallery.init(this)
        HostTable.init(this)
        Discovery.init(this)
        io.github.amruthwo.justcards.ui.Feel.init(this)
    }
}
