// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards

import android.app.Application
import io.github.amruthwo.justcards.sandbox.Sandbox
import io.github.amruthwo.justcards.ui.Design

class JustCardsApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Design.load(this)
        io.github.amruthwo.justcards.ui.cards.Courts.init(this)
        Settings.init(this)
        Sandbox.init(this)
    }
}
