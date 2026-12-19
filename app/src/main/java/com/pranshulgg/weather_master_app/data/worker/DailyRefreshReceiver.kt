package com.pranshulgg.weather_master_app.data.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.pranshulgg.weather_master_app.core.prefs.helper.PreferencesHelper

class DailyRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        PreferencesHelper.init(context)
        WeatherBackgroundUpdateScheduler.enqueueDailyRefresh(context)
        WeatherBackgroundUpdateScheduler.scheduleDailyRefresh(context)
    }
}
