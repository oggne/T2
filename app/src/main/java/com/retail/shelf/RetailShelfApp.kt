package com.retail.shelf

import android.app.Application
import com.retail.shelf.data.navigation.StoreMapStore
import com.retail.shelf.data.vision.PriceHistoryStore
import com.retail.shelf.domain.game.PilotProfileManager
import com.retail.shelf.domain.game.WeeklyGroceryPlanner
import com.retail.shelf.domain.manager.AppDiagnosticsLog
import com.retail.shelf.domain.manager.SettingsManager
import com.retail.shelf.domain.manager.TargetManager
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class RetailShelfApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppDiagnosticsLog.installCrashHandler(this)
        SettingsManager.init(this)
        TargetManager.init(this)
        PilotProfileManager.init(this)
        StoreMapStore.init(this)
        WeeklyGroceryPlanner.init(this)
        PriceHistoryStore.init(this)
        AppDiagnosticsLog.record("APP", "Startup complete (${SettingsManager.displayMode.name})")
    }
}
