package com.venturadria.setlist

import android.app.Application
import com.venturadria.setlist.data.Repository

class SetlistApp : Application() {
    lateinit var repo: Repository
        private set
    lateinit var player: Player
        private set
    lateinit var sync: SyncManager
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        com.venturadria.setlist.data.Diag.init(this)
        repo = Repository(this)
        player = Player(this, repo)
        sync = SyncManager(repo, player)
    }

    companion object {
        lateinit var instance: SetlistApp
            private set
    }
}
