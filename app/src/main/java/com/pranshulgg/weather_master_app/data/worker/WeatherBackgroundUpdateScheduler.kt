package com.pranshulgg.weather_master_app.data.worker

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.pranshulgg.weather_master_app.core.model.domain.weather.Weather
import com.pranshulgg.weather_master_app.core.model.domain.weather.WeatherUnits
import com.pranshulgg.weather_master_app.core.prefs.helper.PreferencesHelper
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

object WeatherBackgroundUpdateScheduler {

    const val WORK_NAME = "@pranshulgg_weather_master_updates"
    const val DAILY_WORK_NAME = "@pranshulgg_weather_master_daily_refresh"
    private const val DAILY_ALARM_REQUEST_CODE = 7305
    private val DAILY_REFRESH_TIME: LocalTime = LocalTime.of(0, 5)

    fun scheduleWeatherUpdates(
        context: Context,
        repeatInterval: Int,
    ) {

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request =
            PeriodicWorkRequestBuilder<WeatherWorker>(
                repeatInterval.toLong(),
                TimeUnit.MINUTES
            ).setConstraints(constraints)
                .build()


        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
        scheduleDailyRefresh(context)
    }

    fun disableWeatherUpdates(context: Context) {
        WorkManager.getInstance(context)
            .cancelUniqueWork(WORK_NAME)
        cancelDailyRefresh(context)
    }

    fun scheduleDailyRefresh(context: Context) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val now = ZonedDateTime.now()
        var next = now.with(DAILY_REFRESH_TIME)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val triggerAt = next.toInstant().toEpochMilli()

        // Without the exact alarm permission, fall back to an inexact alarm that may be delayed in Doze.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()) {
            alarmManager.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP, triggerAt, dailyAlarmIntent(context)
            )
        } else {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP, triggerAt, dailyAlarmIntent(context)
            )
        }
        PreferencesHelper.setLong("NEXT_DAILY_REFRESH", triggerAt)
    }

    private fun cancelDailyRefresh(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(dailyAlarmIntent(context))
        WorkManager.getInstance(context).cancelUniqueWork(DAILY_WORK_NAME)
        PreferencesHelper.remove("NEXT_DAILY_REFRESH")
    }

    fun enqueueDailyRefresh(context: Context) {
        val builder = OneTimeWorkRequestBuilder<WeatherWorker>()
            .setInputData(workDataOf(WeatherWorker.KEY_IS_DAILY_REFRESH to true))
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            )
        // Below API 31 expedited work needs a foreground notification, so run it as normal work there.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        }
        WorkManager.getInstance(context)
            .enqueueUniqueWork(DAILY_WORK_NAME, ExistingWorkPolicy.REPLACE, builder.build())
    }

    private fun dailyAlarmIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            DAILY_ALARM_REQUEST_CODE,
            Intent(context, DailyRefreshReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    suspend fun updateAllWidgets(
        context: Context,
        data: Weather,
        units: WeatherUnits,
    ) {
        WeatherWorker.updateAllWidgets(context, data, units)
    }
}