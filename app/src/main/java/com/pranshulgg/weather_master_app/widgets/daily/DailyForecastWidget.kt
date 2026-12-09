package com.pranshulgg.weather_master_app.widgets.daily

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.pranshulgg.weather_master_app.MainActivity
import com.pranshulgg.weather_master_app.R
import com.pranshulgg.weather_master_app.widgets.WeatherWidgetStateDefinition
import com.pranshulgg.weather_master_app.widgets.WeatherWidgetStateJson
import com.pranshulgg.weather_master_app.widgets.model.WidgetDailyItem
import com.pranshulgg.weather_master_app.widgets.model.WidgetWeather
import com.pranshulgg.weather_master_app.widgets.ui.ReloadButton
import kotlinx.serialization.json.Json

class DailyForecastWidget : GlanceAppWidget() {

    companion object {
        const val EXTRA_DAILY_INDEX = "widget_daily_index"
        private val DailyIndexKey = ActionParameters.Key<Int>(EXTRA_DAILY_INDEX)
    }

    override val sizeMode = SizeMode.Exact

    override val stateDefinition = WeatherWidgetStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val json = currentState<WeatherWidgetStateJson>().json
            val state = json?.let { Json.decodeFromString<WidgetWeather>(it) }

            if (state == null) {
                ReloadButton()
                return@provideContent
            }

            val size = LocalSize.current
            // Fit as many ~70dp day pills as the widget width allows.
            val itemCount = ((size.width.value - 24f) / 70f).toInt()
                .coerceIn(1, state.daily.size.coerceAtLeast(1))
            val showHeader = size.height >= 250.dp

            Column(
                GlanceModifier
                    .fillMaxSize()
                    .roundedBackground(GlanceTheme.colors.widgetBackground, null)
                    .padding(12.dp)
                    .clickable(actionStartActivity<MainActivity>())
            ) {
                if (showHeader) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = GlanceModifier.padding(start = 6.dp, top = 4.dp, bottom = 10.dp)
                    ) {
                        Image(
                            provider = ImageProvider(R.drawable.date_range_24px),
                            contentDescription = null,
                            colorFilter = ColorFilter.tint(GlanceTheme.colors.onSurfaceVariant),
                            modifier = GlanceModifier.size(22.dp)
                        )
                        Spacer(GlanceModifier.width(8.dp))
                        Text(
                            context.getString(R.string.weather_daily_forecast),
                            style = TextStyle(
                                color = GlanceTheme.colors.onSurfaceVariant,
                                fontWeight = FontWeight.Medium,
                                fontSize = 16.sp
                            )
                        )
                    }
                }

                Row(GlanceModifier.fillMaxWidth().defaultWeight()) {
                    state.daily.take(itemCount).forEachIndexed { index, item ->
                        if (index > 0) Spacer(GlanceModifier.width(6.dp))
                        DailyPill(
                            item,
                            GlanceModifier.defaultWeight().fillMaxHeight().clickable(
                                actionStartActivity<MainActivity>(
                                    actionParametersOf(DailyIndexKey to index)
                                )
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DailyPill(item: WidgetDailyItem, modifier: GlanceModifier) {
    Box(
        modifier.roundedBackground(GlanceTheme.colors.surfaceVariant, 100.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = GlanceModifier.fillMaxHeight().padding(vertical = 18.dp)
        ) {
            Text(item.tempMax, style = textStyle(GlanceTheme.colors.onSurface, 16))
            Text(item.tempMin, style = textStyle(GlanceTheme.colors.onSurfaceVariant, 16))
            Spacer(GlanceModifier.defaultWeight())
            Image(
                provider = ImageProvider(item.conditionIcon),
                contentDescription = item.conditionName,
                modifier = GlanceModifier.size(34.dp)
            )
            Spacer(GlanceModifier.height(6.dp))
            Text(
                item.precipitationProbability?.let { "$it%" } ?: "",
                style = textStyle(GlanceTheme.colors.primary, 14)
            )
            Spacer(GlanceModifier.height(2.dp))
            Text(item.time, style = textStyle(GlanceTheme.colors.onSurface, 16))
            item.date?.let {
                Text(it, style = textStyle(GlanceTheme.colors.onSurfaceVariant, 12))
            }
        }
    }
}

private fun textStyle(color: ColorProvider, size: Int) =
    TextStyle(color = color, fontSize = size.sp, fontWeight = FontWeight.Medium)

private fun GlanceModifier.roundedBackground(
    color: ColorProvider,
    radius: Dp?
): GlanceModifier {
    return if (Build.VERSION.SDK_INT >= 31) {
        val rounded = if (radius == null) {
            cornerRadius(android.R.dimen.system_app_widget_background_radius)
        } else {
            cornerRadius(radius)
        }
        rounded.background(color)
    } else {
        background(
            ImageProvider(R.drawable.weather_widget_background),
            colorFilter = ColorFilter.tint(color)
        )
    }
}
