package com.pranshulgg.weather_master_app.widgets.daily

import androidx.glance.appwidget.GlanceAppWidgetReceiver

class DailyForecastWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = DailyForecastWidget()
}
