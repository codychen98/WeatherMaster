package com.pranshulgg.weather_master_app.data.worker

import android.Manifest
import android.content.Context
import androidx.annotation.RequiresPermission
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.pranshulgg.weather_master_app.core.model.domain.alerts.Alert
import com.pranshulgg.weather_master_app.core.model.domain.weather.Weather
import com.pranshulgg.weather_master_app.core.model.domain.weather.WeatherUnits
import com.pranshulgg.weather_master_app.core.model.weather.WeatherResult
import com.pranshulgg.weather_master_app.core.model.weather.alerts.AlertResult
import com.pranshulgg.weather_master_app.core.prefs.helper.PreferencesHelper
import com.pranshulgg.weather_master_app.data.provider.SourceRepositoryProvider
import com.pranshulgg.weather_master_app.data.repository.WeatherContextRepository
import com.pranshulgg.weather_master_app.data.repository.WeatherUnitsRepository
import com.pranshulgg.weather_master_app.data.repository.data.SourceDataRepository
import com.pranshulgg.weather_master_app.data.worker.gadgetbridge.sendGadgetBridgeWeatherData
import com.pranshulgg.weather_master_app.data.worker.notification.BackgroundWeatherUpdateNotification
import com.pranshulgg.weather_master_app.data.worker.notification.BackgroundWeatherUpdateNotification.showErrorNotification
import com.pranshulgg.weather_master_app.data.worker.widgets.WeatherWidgetUpdater
import com.pranshulgg.weather_master_app.data.worker.widgets.widgetWeatherMapper
import com.pranshulgg.weather_master_app.feature.notifications.alert.AlertNotification
import com.pranshulgg.weather_master_app.feature.notifications.alert.AlertNotificationIdHelper
import com.pranshulgg.weather_master_app.feature.notifications.ongoing.OnGoingNotification
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

@HiltWorker
class WeatherWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val weatherContextRepository: WeatherContextRepository,
    private val appVisibility: AppVisibility,
    private val weatherUnitsRepository: WeatherUnitsRepository,
    private val sourceDataRepository: SourceDataRepository
) : CoroutineWorker(context, params) {

    @RequiresPermission(Manifest.permission.POST_NOTIFICATIONS)
    override suspend fun doWork(): Result {

        val isDailyRefresh = inputData.getBoolean(KEY_IS_DAILY_REFRESH, false)

        // Only run if app is backgrounded
        if (appVisibility.isForeground) {
            if (isDailyRefresh) recordDailyRefresh("Skipped: app was open (app refreshed widgets itself)")
            return Result.success()
        }

        PreferencesHelper.init(applicationContext)

        // Re-arming on every run also restores the 00:05 alarm after a reboot.
        if (PreferencesHelper.getBool("backgroundUpdatesEnabled") == true) {
            WeatherBackgroundUpdateScheduler.scheduleDailyRefresh(applicationContext)
        }

        return try {

            val sendDataToGadgetBridge = PreferencesHelper.getBool(
                "isSendDataToGadgetbridge"
            ) ?: false
            val isOnGoingNotificationEnabled = PreferencesHelper.getBool(
                "isOnGoingNotificationEnabled"
            ) ?: false

            val isAlertNotificationEnabled =
                PreferencesHelper.getBool("isAlertNotificationEnabled") ?: false
            val alertNotification = AlertNotification(context = applicationContext)


            // Get the locations and units
            val locations = weatherContextRepository.getLocationsOnce()
            val default = locations.find { it.isDefault }
            val units = weatherUnitsRepository.getUnitsOnce()


            if (default == null || units == null) {
                if (isDailyRefresh) recordDailyRefresh("Skipped: no default location")
                return Result.success()
            }

            /**
             * Show a notification whenever the worker runs
             * Don't really need it but why not, i wanna know if its working
             */
            if (!isDailyRefresh) {
                BackgroundWeatherUpdateNotification.showNotification(default.name, applicationContext)
            }


            var weather: Weather? = null
            var alerts: List<Alert> = emptyList()
            var fetchError: String? = null

            sourceDataRepository.getData(
                location = default,
                isManualRefresh = true,
                onAlerts = {
                    if (it is AlertResult.Success) {
                        alerts = it.alerts
                    }
                },
                onAirQuality = {},
                onWeather = {
                    if (it is WeatherResult.RefreshNotAvailable) {
                        weather = it.weather
                    } else if (it is WeatherResult.Success) {
                        weather = it.weather
                    } else if (it is WeatherResult.Error) {
                        fetchError = it.exception.message ?: it.exception.javaClass.simpleName
                    }
                }
            )

            if (weather == null) {
                if (isDailyRefresh) return retryDailyRefresh("Fetch failed: ${fetchError ?: "no data"}")
                return Result.success()
            }

            if (sendDataToGadgetBridge) {
                sendGadgetBridgeWeatherData(applicationContext, weather)
            }

            if (isOnGoingNotificationEnabled) {
                OnGoingNotification.update(weather, applicationContext, units)
            }

            if (isAlertNotificationEnabled && alerts.isNotEmpty()) {
                for (alert in alerts) {
                    alertNotification.show(
                        alert,
                        AlertNotificationIdHelper.getNextId()
                    )
                }
            }

            if (isAlertNotificationEnabled && alerts.isNotEmpty()) {
                val previousAlerts = PreferencesHelper.getStringList("PREVIOUS_ALERTS")
                    ?: emptyList()

                val currentAlerts = alerts.map { fingerprintForAlert(it) }

                val newAlerts = alerts.filter {
                    fingerprintForAlert(it) !in previousAlerts
                }

                for (alert in newAlerts) {
                    alertNotification.show(
                        alert,
                        AlertNotificationIdHelper.getNextId()
                    )
                }

                PreferencesHelper.setStringList(
                    "PREVIOUS_ALERTS",
                    currentAlerts
                )
            }


            updateAllWidgets(applicationContext, weather, units)

            PreferencesHelper.setLong("LAST_WORKER_SUCCESS_RUN", System.currentTimeMillis())
            PreferencesHelper.setString(
                "LAST_WORKER_SUCCESS_SOURCE",
                if (isDailyRefresh) "Scheduled 00:05 refresh" else "Hourly update"
            )
            if (isDailyRefresh) recordDailyRefresh("Success: widgets updated")

            return Result.success()

        } catch (e: Exception) {
            if (isDailyRefresh) return retryDailyRefresh("Error: ${e.message}")
            showErrorNotification(e.message, applicationContext)
            Result.failure()
        } finally {
            BackgroundWeatherUpdateNotification.hideNotification(applicationContext)
        }
    }

    private fun retryDailyRefresh(reason: String): Result {
        // Backoff starts at 30s and doubles; give up after a few tries so it can't loop all day.
        return if (runAttemptCount < MAX_DAILY_RETRIES) {
            recordDailyRefresh("$reason (attempt ${runAttemptCount + 1}, retrying)")
            Result.retry()
        } else {
            recordDailyRefresh("$reason (attempt ${runAttemptCount + 1}, gave up)")
            Result.failure()
        }
    }

    private fun recordDailyRefresh(result: String) {
        PreferencesHelper.init(applicationContext)
        PreferencesHelper.setLong("LAST_DAILY_REFRESH_AT", System.currentTimeMillis())
        PreferencesHelper.setString("LAST_DAILY_REFRESH_RESULT", result)
    }

    companion object {
        const val KEY_IS_DAILY_REFRESH = "is_daily_refresh"
        private const val MAX_DAILY_RETRIES = 5

        suspend fun updateAllWidgets(
            context: Context,
            data: Weather,
            units: WeatherUnits,
        ) {
            val json = widgetWeatherMapper(data, context, units)

            WeatherWidgetUpdater(context).update(json)
        }

    }
}


// This is to prevent duplicate alerts
private fun fingerprintForAlert(alert: Alert): String {
    return "${alert.event}_${alert.effective}_${alert.expires}_${alert.description}"
}