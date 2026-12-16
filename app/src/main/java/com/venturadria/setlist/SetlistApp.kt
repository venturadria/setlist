package com.venturadria.setlist

import android.app.Application
import com.venturadria.setlist.data.Repository

class SetlistApp : Application() {
    lateinit var repo: Repository
        private set
    lateinit var player: Player
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        repo = Repository(this)
        player = Player(this, repo)
    }

    companion object {
        lateinit var instance: SetlistApp
            private set
    }
}
