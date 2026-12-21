package com.lostf1sh.pixelplayeross.data.equalizer

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.util.zip.GZIPInputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One bundled AutoEq result. Filters stay in their compact text form until the profile is picked,
 * so the full list (~9k entries) stays light enough to search in memory.
 */
data class AutoEqEntry(
    val name: String,
    val source: String,
    val rig: String,
    val recommended: Boolean,
    val preampDb: Double,
    private val filters: String,
) {
    val id: String get() = "$source/$rig/$name"

    fun toProfile(): HeadphoneProfile = HeadphoneProfile(
        name = name,
        source = source,
        rig = rig,
        preampDb = preampDb,
        filters = AutoEqProfileParser.parseFilters(filters),
        recommended = recommended,
    )
}

/**
 * Reads the asset written by tools/autoeq/build_autoeq_asset.py: '#' comment lines, then one
 * tab-separated profile per line: name, source, rig, recommended (0/1), preamp dB, filters as
 * comma-separated TYPE:FC:GAIN:Q with TYPE P (peaking), L (low shelf) or H (high shelf).
 */
object AutoEqProfileParser {

    fun parse(reader: BufferedReader): List<AutoEqEntry> {
        val entries = ArrayList<AutoEqEntry>(9_000)
        reader.lineSequence().forEachIndexed { index, line ->
            if (line.isEmpty() || line.startsWith('#')) return@forEachIndexed
            val fields = line.split('\t')
            require(fields.size == 6) { "AutoEq line ${index + 1}: expected 6 fields, got ${fields.size}" }
            entries += AutoEqEntry(
                name = fields[0],
                source = fields[1],
                rig = fields[2],
                recommended = fields[3] == "1",
                preampDb = fields[4].toDouble(),
                filters = fields[5],
            )
        }
        return entries
    }

    fun parseFilters(filters: String): List<ParametricFilter> {
        val parsed = filters.split(',').map { filter ->
            val parts = filter.split(':')
            require(parts.size == 4) { "AutoEq filter '$filter': expected TYPE:FC:GAIN:Q" }
            val type = when (parts[0]) {
                "P" -> ParametricFilterType.PEAKING
                "L" -> ParametricFilterType.LOW_SHELF
                "H" -> ParametricFilterType.HIGH_SHELF
                else -> throw IllegalArgumentException("AutoEq filter '$filter': unknown type")
            }
            ParametricFilter(type, parts[1].toDouble(), parts[2].toDouble(), parts[3].toDouble())
        }
        require(parsed.size <= EqualizerDsp.MAX_CORRECTION_FILTERS) { "AutoEq profile with ${parsed.size} filters" }
        return parsed
    }
}

/** The bundled AutoEq headphone correction database. */
@Singleton
class AutoEqRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /** Every bundled profile, sorted by name with AutoEq's recommended measurement first. */
    suspend fun loadEntries(): List<AutoEqEntry> = withContext(Dispatchers.IO) {
        context.assets.open(ASSET_PATH).use { raw ->
            GZIPInputStream(raw).bufferedReader(Charsets.UTF_8).use(AutoEqProfileParser::parse)
        }
    }

    companion object {
        // Not ".gz": the Android build would store such an asset decompressed under another name.
        const val ASSET_PATH = "autoeq/autoeq_profiles.tsv.gzip"
    }
}
