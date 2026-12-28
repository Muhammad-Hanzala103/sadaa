package io.github.muhammadhanzala103.sadaa.data

import androidx.annotation.StringRes
import io.github.muhammadhanzala103.sadaa.R
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

val AppJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/** One slider of a filter. The key is the name that the engine knows. */
class FilterParam(val key: String, @StringRes val label: Int, val unit: String, val min: Float, val max: Float, val default: Float, val step: Float = 1f)

/** Every filter with its sliders, in the order in which they usually make sense. */
enum class FilterType(val id: String, @StringRes val label: Int, @StringRes val what: Int, @StringRes val whenToUse: Int, val params: List<FilterParam>) {
    LowCut(
        "lowCut", R.string.f_lowcut, R.string.f_lowcut_what, R.string.f_lowcut_when,
        listOf(FilterParam("hz", R.string.p_frequency, "Hz", 20f, 400f, 80f, 5f)),
    ),
    Hum(
        "hum", R.string.f_hum, R.string.f_hum_what, R.string.f_hum_when,
        listOf(FilterParam("hz", R.string.p_frequency, "Hz", 50f, 60f, 50f, 10f)),
    ),
    Steady(
        "steady", R.string.f_steady, R.string.f_steady_what, R.string.f_steady_when,
        listOf(FilterParam("reductionDb", R.string.p_strength, "dB", 3f, 40f, 15f)),
    ),
    Noise(
        "noise", R.string.f_noise, R.string.f_noise_what, R.string.f_noise_when,
        listOf(FilterParam("reductionDb", R.string.p_strength, "dB", 3f, 60f, 24f)),
    ),
    Gate(
        "gate", R.string.f_gate, R.string.f_gate_what, R.string.f_gate_when,
        listOf(
            FilterParam("openDb", R.string.p_open, "dB", -80f, 0f, -36f),
            FilterParam("closeDb", R.string.p_close, "dB", -80f, 0f, -42f),
            FilterParam("attackMs", R.string.p_attack, "ms", 1f, 200f, 10f),
            FilterParam("holdMs", R.string.p_hold, "ms", 0f, 2000f, 200f, 10f),
            FilterParam("releaseMs", R.string.p_release, "ms", 10f, 2000f, 150f, 10f),
        ),
    ),
    Expander(
        "expander", R.string.f_expander, R.string.f_expander_what, R.string.f_expander_when,
        listOf(
            FilterParam("thresholdDb", R.string.p_threshold, "dB", -80f, 0f, -40f),
            FilterParam("ratio", R.string.p_ratio, ":1", 1f, 20f, 2f, 0.5f),
            FilterParam("attackMs", R.string.p_attack, "ms", 1f, 100f, 10f),
            FilterParam("releaseMs", R.string.p_release, "ms", 10f, 1000f, 50f, 10f),
            FilterParam("gainDb", R.string.p_output, "dB", -30f, 30f, 0f),
        ),
    ),
    Equalizer(
        "eq", R.string.f_eq, R.string.f_eq_what, R.string.f_eq_when,
        listOf(
            FilterParam("lowDb", R.string.p_low, "dB", -20f, 20f, 0f),
            FilterParam("midDb", R.string.p_mid, "dB", -20f, 20f, 0f),
            FilterParam("highDb", R.string.p_high, "dB", -20f, 20f, 0f),
        ),
    ),
    Upward(
        "upward", R.string.f_upward, R.string.f_upward_what, R.string.f_upward_when,
        listOf(
            FilterParam("thresholdDb", R.string.p_threshold, "dB", -60f, 0f, -20f),
            FilterParam("ratio", R.string.p_ratio, "", 0f, 1f, 0.5f, 0.05f),
            FilterParam("kneeDb", R.string.p_knee, "dB", 0f, 20f, 10f),
            FilterParam("attackMs", R.string.p_attack, "ms", 1f, 500f, 10f),
            FilterParam("releaseMs", R.string.p_release, "ms", 10f, 1000f, 50f, 10f),
            FilterParam("gainDb", R.string.p_output, "dB", -30f, 30f, 0f),
        ),
    ),
    Compressor(
        "compressor", R.string.f_compressor, R.string.f_compressor_what, R.string.f_compressor_when,
        listOf(
            FilterParam("thresholdDb", R.string.p_threshold, "dB", -60f, 0f, -18f),
            FilterParam("ratio", R.string.p_ratio, ":1", 1f, 32f, 4f, 0.5f),
            FilterParam("attackMs", R.string.p_attack, "ms", 1f, 500f, 6f),
            FilterParam("releaseMs", R.string.p_release, "ms", 10f, 1000f, 60f, 10f),
            FilterParam("gainDb", R.string.p_output, "dB", -30f, 30f, 0f),
        ),
    ),
    Level(
        "level", R.string.f_level, R.string.f_level_what, R.string.f_level_when,
        listOf(
            FilterParam("targetDb", R.string.p_target, "dB", -40f, -8f, -20f),
            FilterParam("maxGainDb", R.string.p_max_gain, "dB", 0f, 40f, 18f),
        ),
    ),
    Gain(
        "gain", R.string.f_gain, R.string.f_gain_what, R.string.f_gain_when,
        listOf(FilterParam("gainDb", R.string.p_volume, "dB", -30f, 30f, 0f, 0.5f)),
    ),
    Invert("invert", R.string.f_invert, R.string.f_invert_what, R.string.f_invert_when, emptyList()),
    Limiter(
        "limiter", R.string.f_limiter, R.string.f_limiter_what, R.string.f_limiter_when,
        listOf(
            FilterParam("ceilingDb", R.string.p_ceiling, "dB", -30f, 0f, -1f, 0.5f),
            FilterParam("releaseMs", R.string.p_release, "ms", 10f, 1000f, 60f, 10f),
        ),
    );

    companion object {
        fun of(id: String) = entries.firstOrNull { it.id == id }
    }
}

@Serializable
data class FilterSetting(val type: String, val enabled: Boolean = false, val params: Map<String, Float> = emptyMap()) {
    fun value(param: FilterParam) = params[param.key] ?: param.default
}

/** The part of the settings that the encoder needs; the names are those of the engine. */
@Serializable
data class EncoderSetting(
    val bitrate: Int = 24_000,
    val mode: String = "vbr",
    val channels: Int = 1,
    val sampleRate: Int = 48_000,
    val complexity: Int = 10,
    val frameMs: Int = 20,
    val signal: String = "auto",
    val dtx: Boolean = false,
    val title: String = "",
) {
    /** Bytes for one hour: the sound, plus what the container needs for every packet and every second. */
    val bytesPerHour: Long get() = 3600L * (bitrate / 8 + 1000 / frameMs + 27)

    companion object {
        const val MIN_BITRATE = 6_000
        const val MAX_BITRATE = 510_000

        /** The bitrate with which a recording of this length gets this size. */
        fun bitrateFor(hours: Float, megabytes: Float, frameMs: Int): Int {
            val perSecond = megabytes * 1_000_000 / (hours * 3600)
            return ((perSecond - 1000f / frameMs - 27) * 8).toInt().coerceIn(MIN_BITRATE, MAX_BITRATE)
        }
    }
}

enum class MicSource { Standard, Raw, Voice, Camcorder }

@Serializable
data class RecordSettings(
    /** The engine sets noise reduction, level and bitrate by itself. */
    val auto: Boolean = false,
    val encoder: EncoderSetting = EncoderSetting(),
    val source: MicSource = MicSource.Standard,
    /** Volume change before all filters. */
    val inputGainDb: Float = 0f,
    val keepOriginal: Boolean = false,
    val filters: List<FilterSetting> = emptyList(),
) {
    /** Every known filter exactly once: those that were saved first, in their order, then the others, switched off. */
    val allFilters: List<FilterSetting>
        get() {
            val known = filters.filter { FilterType.of(it.type) != null }.distinctBy { it.type }
            return known + FilterType.entries.filter { t -> known.none { it.type == t.id } }.map { FilterSetting(it.id) }
        }

    fun toEngineJson(title: String): String =
        AppJson.encodeToString(EngineConfig(encoder.copy(title = title), engineFilters(), auto))

    fun filtersJson(): String = AppJson.encodeToString(engineFilters())

    fun engineFilters(): List<FilterSetting> = buildList {
        if (inputGainDb != 0f) add(FilterSetting("gain", true, mapOf("gainDb" to inputGainDb)))
        addAll(filters.filter { it.enabled })
    }

    @Serializable
    private data class EngineConfig(val encoder: EncoderSetting, val filters: List<FilterSetting>, val auto: Boolean)
}

/** The five choices on the first page. */
enum class Mode(val id: String, @StringRes val label: Int, @StringRes val short: Int, @StringRes val what: Int, @StringRes val whenToUse: Int, val settings: RecordSettings) {
    Auto(
        "auto", R.string.m_auto, R.string.m_auto_short, R.string.m_auto_what, R.string.m_auto_when,
        RecordSettings(auto = true, encoder = EncoderSetting(bitrate = 16_000)),
    ),
    Voice(
        "voice", R.string.m_voice, R.string.m_voice_short, R.string.m_voice_what, R.string.m_voice_when,
        RecordSettings(
            encoder = EncoderSetting(bitrate = 24_000, signal = "voice"),
            filters = listOf(
                on("lowCut", "hz" to 80f),
                on("steady", "reductionDb" to 12f),
                on("compressor", "thresholdDb" to -24f, "ratio" to 3f, "gainDb" to 6f),
                on("limiter", "ceilingDb" to -1f),
            ),
        ),
    ),
    Lecture(
        "lecture", R.string.m_lecture, R.string.m_lecture_short, R.string.m_lecture_what, R.string.m_lecture_when,
        RecordSettings(
            encoder = EncoderSetting(bitrate = 16_000, signal = "voice"),
            filters = listOf(
                on("lowCut", "hz" to 100f),
                on("steady", "reductionDb" to 15f),
                on("noise", "reductionDb" to 18f),
                on("level", "targetDb" to -20f, "maxGainDb" to 26f),
                on("limiter", "ceilingDb" to -1f),
            ),
        ),
    ),
    Music(
        "music", R.string.m_music, R.string.m_music_short, R.string.m_music_what, R.string.m_music_when,
        RecordSettings(
            encoder = EncoderSetting(bitrate = 128_000, channels = 2, signal = "music"),
            source = MicSource.Raw,
            filters = listOf(on("limiter", "ceilingDb" to -1f)),
        ),
    ),
    Small(
        "small", R.string.m_small, R.string.m_small_short, R.string.m_small_what, R.string.m_small_when,
        RecordSettings(
            encoder = EncoderSetting(bitrate = 12_000, signal = "voice", sampleRate = 16_000, frameMs = 40),
            filters = listOf(
                on("lowCut", "hz" to 100f),
                on("steady", "reductionDb" to 15f),
                on("level", "targetDb" to -20f, "maxGainDb" to 20f),
                on("limiter", "ceilingDb" to -1f),
            ),
        ),
    );

    companion object {
        fun of(id: String) = entries.firstOrNull { it.id == id }
    }
}

private fun on(type: String, vararg params: Pair<String, Float>) = FilterSetting(type, true, params.toMap())

/** Settings that the user saved under a name. */
@Serializable
data class SavedPreset(val id: String, val name: String, val settings: RecordSettings)
