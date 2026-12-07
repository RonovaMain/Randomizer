package dev.ronova.randomizer

import android.app.Application
import dev.ronova.randomizer.data.AccountManager

class RandomizerApp : Application() {
    lateinit var accounts: AccountManager
    lateinit var feedback: Feedback

    override fun onCreate() {
        super.onCreate()
        accounts = AccountManager(this)
        feedback = Feedback(this, accounts.workspace(accounts.currentId).prefs)
    }
}
