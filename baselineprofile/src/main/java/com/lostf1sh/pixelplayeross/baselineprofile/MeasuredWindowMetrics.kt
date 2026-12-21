package com.lostf1sh.pixelplayeross.baselineprofile

import android.os.Build
import android.os.Trace
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.Metric
import androidx.benchmark.macro.TraceMetric
import androidx.benchmark.traceprocessor.TraceProcessor

private const val WINDOW_PREFIX = "PixelPlayerWindow:"
private const val SURFACE_FLINGER = "/system/bin/surfaceflinger"

/** Uploads of at least this many pixels count as large: a layer near screen size, not artwork or text. */
private const val LARGE_TEXTURE_PIXELS = 1_000_000

/**
 * Runs [block] as a measured window called [name].
 *
 * The window is a trace section of the benchmark's own process, which Macrobenchmark records along
 * with the app, so the same benchmark runs against any build of the app. Look nothing up on screen
 * inside [block]: UiAutomator reads the accessibility tree on the app's main thread.
 */
internal inline fun measuredWindow(name: String, block: () -> Unit) {
    Trace.beginSection(WINDOW_PREFIX + name)
    try {
        block()
    } finally {
        Trace.endSection()
    }
}

/**
 * Frames the app started inside the measured windows, without the ones drawn between them.
 *
 * `frameDurationCpuMs` and `frameOverrunMs` have the meaning they have in
 * [androidx.benchmark.macro.FrameTimingMetric]. `appDeadlineMissed*` counts the frames whose jank
 * type in the frame timeline contains `App Deadline Missed`, in total and per window name.
 *
 * @param expectedWindows how many windows of each name one iteration has; any other number fails.
 */
@OptIn(ExperimentalMetricApi::class)
internal class WindowFrameMetric(private val expectedWindows: Map<String, Int>) : TraceMetric() {

    override fun getMeasurements(
        captureInfo: Metric.CaptureInfo,
        traceSession: TraceProcessor.Session
    ): List<Metric.Measurement> {
        traceSession.checkMeasuredWindows(captureInfo, expectedWindows)
        var frameCount = 0
        val missedByWindow = expectedWindows.keys.associateWithTo(LinkedHashMap()) { 0 }
        val cpuMs = mutableListOf<Double>()
        val overrunMs = mutableListOf<Double>()
        traceSession.query(measuredFramesSql(captureInfo.targetPackageName)).forEach { row ->
            frameCount++
            if (row.long("missed") != 0L) {
                missedByWindow.merge(row.string("window_name"), 1, Int::plus)
            }
            row.nullableDouble("cpu_ms")?.let { cpuMs += it }
            row.nullableDouble("overrun_ms")?.let { overrunMs += it }
        }
        check(cpuMs.isNotEmpty() && overrunMs.isNotEmpty()) {
            "The app drew no frames that can be measured in the windows ${expectedWindows.keys}; $frameCount in total"
        }

        val missed = missedByWindow.values.sum()
        return buildList {
            add(Metric.Measurement("frameCount", frameCount.toDouble()))
            add(Metric.Measurement("frameDurationCpuMs", cpuMs))
            add(Metric.Measurement("frameOverrunMs", overrunMs))
            add(Metric.Measurement("appDeadlineMissedCount", missed.toDouble()))
            add(Metric.Measurement("appDeadlineMissedPercent", 100.0 * missed / frameCount))
            missedByWindow.forEach { (window, count) ->
                add(Metric.Measurement("appDeadlineMissedCount_$window", count.toDouble()))
            }
        }
    }
}

/** Graphics memory work on the app's RenderThread inside the measured windows. */
@OptIn(ExperimentalMetricApi::class)
internal class WindowGraphicsMemoryMetric(private val expectedWindows: Map<String, Int>) : TraceMetric() {

    override fun getMeasurements(
        captureInfo: Metric.CaptureInfo,
        traceSession: TraceProcessor.Session
    ): List<Metric.Measurement> {
        traceSession.checkMeasuredWindows(captureInfo, expectedWindows)
        val row = traceSession.query(graphicsMemorySql(captureInfo.targetPackageName)).single()
        return listOf(
            Metric.Measurement("vkAllocateMemoryCount", row.long("allocation_count").toDouble()),
            Metric.Measurement("vkAllocateMemoryMs", row.double("allocation_ms")),
            Metric.Measurement("largeTextureUploadCount", row.long("upload_count").toDouble()),
            Metric.Measurement("largeTextureUploadMs", row.double("upload_ms"))
        )
    }
}

/**
 * What a still screen costs per second: frames of the app, running time of all its threads, and
 * running time of all SurfaceFlinger threads if the trace has them.
 */
@OptIn(ExperimentalMetricApi::class)
internal class WindowIdleCostMetric(private val expectedWindows: Map<String, Int>) : TraceMetric() {

    override fun getMeasurements(
        captureInfo: Metric.CaptureInfo,
        traceSession: TraceProcessor.Session
    ): List<Metric.Measurement> {
        traceSession.checkMeasuredWindows(captureInfo, expectedWindows)
        val row = traceSession.query(idleCostSql(captureInfo.targetPackageName)).single()
        val seconds = row.double("window_s")
        // An app that draws nothing is a valid result, but even that app has threads that run.
        val appCpuMs = checkNotNull(row.nullableDouble("app_cpu_ms")) {
            "The trace has no scheduling data for ${captureInfo.targetPackageName}"
        }
        return buildList {
            add(Metric.Measurement("framesPerSecond", row.long("frame_count") / seconds))
            add(Metric.Measurement("appCpuMsPerSecond", appCpuMs / seconds))
            row.nullableDouble("surface_flinger_cpu_ms")?.let {
                add(Metric.Measurement("surfaceFlingerCpuMsPerSecond", it / seconds))
            }
        }
    }
}

@OptIn(ExperimentalMetricApi::class)
private fun TraceProcessor.Session.checkMeasuredWindows(
    captureInfo: Metric.CaptureInfo,
    expectedWindows: Map<String, Int>
) {
    check(captureInfo.apiLevel >= Build.VERSION_CODES.S) {
        "Measured windows need the frame timeline, which Android records from API 31"
    }
    val windows = query("$MEASURED_WINDOWS SELECT name, COUNT(*) AS n FROM measured_window GROUP BY name")
        .associate { it.string("name") to it.long("n").toInt() }
    check(windows == expectedWindows) {
        "The trace has the measured windows $windows, but the benchmark ran $expectedWindows"
    }
}

// The SQL below runs on the trace processor inside benchmark-macro (Perfetto v50 in 1.4.1). To try
// it on a trace on a computer, paste it into trace_processor_shell.

private const val MEASURED_WINDOWS = """
    WITH measured_window AS MATERIALIZED (
        SELECT SUBSTR(name, LENGTH('$WINDOW_PREFIX') + 1) AS name, ts, ts + dur AS end_ts
        FROM slice
        WHERE name GLOB '$WINDOW_PREFIX*' AND dur > 0
    )"""

private fun isApp(packageName: String) =
    "(process.name = '$packageName' OR process.name GLOB '$packageName:*')"

/**
 * One row per frame. A frame's token is the vsync id that ends the name of its `Choreographer#doFrame`
 * and `DrawFrames` slices. If the choreographer moves a late frame to a newer vsync, only the nested
 * `resynced to` slice has the final id, but the work started with the slice around it.
 */
internal fun measuredFramesSql(packageName: String) = """
    $MEASURED_WINDOWS,
    app AS MATERIALIZED (SELECT upid FROM process WHERE ${isApp(packageName)}),
    app_slice AS MATERIALIZED (
        SELECT slice.name, slice.ts, slice.dur, slice.parent_id, thread.is_main_thread
        FROM app
        JOIN thread USING (upid)
        JOIN thread_track USING (utid)
        JOIN slice ON slice.track_id = thread_track.id
        WHERE (thread.is_main_thread AND slice.name GLOB 'Choreographer#doFrame*')
            OR (thread.name = 'RenderThread' AND slice.name GLOB 'DrawFrames [0-9]*')
    ),
    frame AS (
        SELECT
            actual.surface_frame_token AS token,
            measured_window.name AS window_name,
            MIN(actual.ts) AS ts,
            MAX(actual.ts + actual.dur) AS end_ts,
            MAX(actual.jank_type GLOB '*App Deadline Missed*') AS missed
        FROM measured_window
        JOIN actual_frame_timeline_slice AS actual
            ON actual.ts >= measured_window.ts AND actual.ts < measured_window.end_ts
        WHERE actual.upid IN app
        GROUP BY token, window_name
    ),
    expected AS (
        SELECT surface_frame_token AS token, MAX(ts + dur) AS end_ts
        FROM expected_frame_timeline_slice
        WHERE upid IN app
        GROUP BY token
    ),
    ui AS (
        SELECT token, MIN(ts) AS ts
        FROM (
            SELECT CAST(SUBSTR(name, LENGTH('Choreographer#doFrame ') + 1) AS INT) AS token, ts
            FROM app_slice
            WHERE name GLOB 'Choreographer#doFrame [0-9]*'
            UNION ALL
            SELECT
                CAST(SUBSTR(app_slice.name, LENGTH('Choreographer#doFrame - resynced to ') + 1) AS INT) AS token,
                do_frame.ts
            FROM app_slice
            JOIN slice AS do_frame ON do_frame.id = app_slice.parent_id
            WHERE app_slice.name GLOB 'Choreographer#doFrame - resynced to [0-9]*'
        )
        GROUP BY token
    ),
    draw AS (
        SELECT CAST(SUBSTR(name, LENGTH('DrawFrames ') + 1) AS INT) AS token, MAX(ts + dur) AS end_ts
        FROM app_slice
        WHERE NOT is_main_thread
        GROUP BY token
    )
    SELECT
        frame.window_name,
        frame.missed,
        (draw.end_ts - ui.ts) / 1e6 AS cpu_ms,
        (frame.end_ts - expected.end_ts) / 1e6 AS overrun_ms
    FROM frame
    LEFT JOIN ui USING (token)
    LEFT JOIN draw USING (token)
    LEFT JOIN expected USING (token)
    ORDER BY frame.ts"""

/** The upload slices are named `Texture upload(id) WIDTHxHEIGHT`. */
internal fun graphicsMemorySql(packageName: String) = """
    $MEASURED_WINDOWS,
    render_slice AS (
        SELECT
            slice.dur,
            slice.name GLOB 'vkAllocateMemory*' AS is_allocation,
            SUBSTR(slice.name, INSTR(slice.name, ') ') + 2) AS size
        FROM process
        JOIN thread USING (upid)
        JOIN thread_track USING (utid)
        JOIN slice ON slice.track_id = thread_track.id
        JOIN measured_window
            ON slice.ts >= measured_window.ts AND slice.ts < measured_window.end_ts
        WHERE ${isApp(packageName)}
            AND thread.name = 'RenderThread'
            AND (slice.name GLOB 'vkAllocateMemory*' OR slice.name GLOB 'Texture upload(*) *x*')
    ),
    counted AS (
        SELECT dur, is_allocation
        FROM render_slice
        WHERE is_allocation
            OR CAST(size AS INT) * CAST(SUBSTR(size, INSTR(size, 'x') + 1) AS INT) >= $LARGE_TEXTURE_PIXELS
    )
    SELECT
        IFNULL(SUM(is_allocation), 0) AS allocation_count,
        IFNULL(SUM(IIF(is_allocation, dur, 0)), 0) / 1e6 AS allocation_ms,
        IFNULL(SUM(NOT is_allocation), 0) AS upload_count,
        IFNULL(SUM(IIF(is_allocation, 0, dur)), 0) / 1e6 AS upload_ms
    FROM counted"""

/** Running time comes from the scheduler, cut at the window edges; it is NULL for a missing process. */
internal fun idleCostSql(packageName: String) = """
    $MEASURED_WINDOWS,
    measured_thread AS MATERIALIZED (
        SELECT thread.utid, process.name = '$SURFACE_FLINGER' AS is_surface_flinger
        FROM process
        JOIN thread USING (upid)
        WHERE ${isApp(packageName)} OR process.name = '$SURFACE_FLINGER'
    ),
    run AS MATERIALIZED (
        SELECT utid, ts, IIF(dur < 0, trace_end(), ts + dur) AS end_ts FROM sched
    ),
    running AS (
        SELECT
            is_surface_flinger,
            MIN(run.end_ts, measured_window.end_ts) - MAX(run.ts, measured_window.ts) AS dur
        FROM run
        JOIN measured_window ON run.ts < measured_window.end_ts AND run.end_ts > measured_window.ts
        JOIN measured_thread USING (utid)
    )
    SELECT
        (SELECT SUM(end_ts - ts) / 1e9 FROM measured_window) AS window_s,
        (
            SELECT COUNT(DISTINCT surface_frame_token)
            FROM actual_frame_timeline_slice AS actual
            JOIN process USING (upid)
            JOIN measured_window
                ON actual.ts >= measured_window.ts AND actual.ts < measured_window.end_ts
            WHERE ${isApp(packageName)}
        ) AS frame_count,
        (SELECT SUM(dur) / 1e6 FROM running WHERE NOT is_surface_flinger) AS app_cpu_ms,
        (SELECT SUM(dur) / 1e6 FROM running WHERE is_surface_flinger) AS surface_flinger_cpu_ms"""
