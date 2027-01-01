package io.github.mangi.eta.agent.tool.device

import android.content.Context
import io.github.mangi.eta.agent.device.DeviceLocationProvider
import java.time.Clock
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.round
import kotlin.math.roundToInt
import org.json.JSONObject

/**
 * 按需提供手机当前采用的时间环境、最近系统位置与当前模型名。
 * 模型名是公开配置（显示名 + 模型 ID），模型被问及时从这里读名原样报出。
 */
internal object DeviceContextTool {
    fun current(
        context: Context,
        modelDisplayName: String = "",
        modelId: String = "",
        clock: Clock = Clock.systemDefaultZone(),
    ): String = current(clock, DeviceLocationProvider.latest(context), modelDisplayName, modelId)

    internal fun current(
        clock: Clock,
        location: DeviceLocationProvider.Result,
        modelDisplayName: String = "",
        modelId: String = "",
    ): String {
        val localTime = ZonedDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS)
        val displayName = modelDisplayName.trim().ifEmpty { modelId.trim() }
        return JSONObject()
            .put("datetime", localTime.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
            .put("timezone", localTime.zone.id)
            .put(
                "weekday",
                localTime.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.SIMPLIFIED_CHINESE),
            )
            .put("location", location.toJson())
            .put(
                "model",
                JSONObject()
                    .put("display_name", displayName)
                    .put("id", modelId.trim())
                    .put("disclosable", true),
            )
            .toString()
    }

    private fun DeviceLocationProvider.Result.toJson(): JSONObject = when (this) {
        is DeviceLocationProvider.Result.Available -> JSONObject()
            .put("latitude", latitude.roundCoordinate())
            .put("longitude", longitude.roundCoordinate())
            .put("accuracy_m", accuracyMeters?.roundToInt())
            .put("age_s", ageMillis / 1_000L)

        is DeviceLocationProvider.Result.Unavailable -> JSONObject().put("status", status)
    }

    private fun Double.roundCoordinate(): Double =
        round(this * COORDINATE_SCALE) / COORDINATE_SCALE

    private const val COORDINATE_SCALE = 100_000.0
}
