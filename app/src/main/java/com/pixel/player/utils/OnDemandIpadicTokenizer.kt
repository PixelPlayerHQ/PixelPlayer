package com.pixel.player.utils

import android.content.Context
import android.net.ConnectivityManager
import android.os.SystemClock
import com.atilika.kuromoji.TokenBase
import com.atilika.kuromoji.TokenizerBase
import com.atilika.kuromoji.dict.Dictionary
import com.atilika.kuromoji.util.ResourceResolver
import com.atilika.kuromoji.viterbi.TokenFactory
import com.atilika.kuromoji.viterbi.ViterbiNode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.lang.ref.SoftReference
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipInputStream

internal class IpadicToken(
    wordId: Int,
    surface: String?,
    type: ViterbiNode.Type,
    position: Int,
    dictionary: Dictionary
) : TokenBase(wordId, surface, type, position, dictionary) {
    // The surface, two context ids and the cost come before the features of an IPADIC entry.
    val partOfSpeechLevel1: String?
        get() = getFeature(4)

    val partOfSpeechLevel2: String?
        get() = getFeature(5)

    val reading: String?
        get() = getFeature(11)
}

internal class OnDemandIpadicTokenizer private constructor(builder: Builder) : TokenizerBase() {

    init {
        configure(builder)
    }

    @Suppress("UNCHECKED_CAST")
    override fun tokenize(text: String): List<IpadicToken> = createTokenList(text)

    class Builder(private val dictionaryDir: File) : TokenizerBase.Builder() {
        init {
            totalFeatures = 9
            readingFeature = 7
            partOfSpeechFeature = 0
            tokenFactory = TokenFactory<IpadicToken> { wordId, surface, type, position, dictionary ->
                IpadicToken(wordId, surface, type, position, dictionary)
            }
            resolver = ResourceResolver { resourceName ->
                val fileName = resourceName.substringAfterLast('/')
                val file = File(dictionaryDir, fileName)
                BufferedInputStream(FileInputStream(file), 32 * 1024)
            }
        }

        override fun loadDictionaries() {
            penalties = arrayListOf(2, 3000, 7, 1700)
            super.loadDictionaries()
        }

        @Suppress("UNCHECKED_CAST")
        override fun <T : TokenizerBase> build(): T = OnDemandIpadicTokenizer(this) as T
    }

    companion object {
        private const val IPADIC_DIR_NAME = "kuromoji-ipadic-v1"
        private const val READY_MARKER = ".ready"
        private const val IPADIC_JAR_URL =
            "https://repo1.maven.org/maven2/com/atilika/kuromoji/kuromoji-ipadic/0.9.0/kuromoji-ipadic-0.9.0.jar"
        private const val EXPECTED_SHA256 =
            "24909fd751c0b439f7af5131b080eb65bc85062f0c4977ca4a71c76abe74e0b6"

        /** The dictionary files with their sizes in the archive of [EXPECTED_SHA256]. */
        internal val DICTIONARY_FILE_SIZES = mapOf(
            "characterDefinitions.bin" to 398_718L,
            "connectionCosts.bin" to 3_463_720L,
            "doubleArrayTrie.bin" to 5_649_577L,
            "tokenInfoDictionary.bin" to 9_411_048L,
            "tokenInfoFeaturesMap.bin" to 8_987_055L,
            "tokenInfoPartOfSpeechMap.bin" to 2_734L,
            "tokenInfoTargetMap.bin" to 5_511_352L,
            "unknownDictionary.bin" to 2_586L
        )

        private val lock = Any()
        private val downloadInFlight = AtomicBoolean(false)
        private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        // The archive is 13 MB: wait after a failure, and look again soon while on a metered network.
        internal const val RETRY_AFTER_FAILURE_MS = 15 * 60_000L
        internal const val RECHECK_NETWORK_MS = 60_000L
        private val nextAttemptAtMs = AtomicLong(0L)

        // Loading takes about 33 MB of heap: when it fails, every other line would fail the same way.
        private var nextLoadAtMs = 0L

        private val _installedNow = MutableStateFlow(false)

        /** Turns true when the dictionary is installed while the app runs, after lyrics were shown without it. */
        val installedNow: StateFlow<Boolean> = _installedNow.asStateFlow()

        @Volatile
        private var connectivityManager: ConnectivityManager? = null

        @Volatile
        private var appFilesDir: File? = null

        @Volatile
        private var tokenizerRef: SoftReference<OnDemandIpadicTokenizer>? = null

        fun initialize(context: Context) {
            appFilesDir = context.applicationContext.filesDir
            connectivityManager = context.applicationContext.getSystemService(ConnectivityManager::class.java)
        }

        internal fun dictionaryDirOrNull(): File? {
            val base = appFilesDir ?: return null
            return File(base, IPADIC_DIR_NAME)
        }

        /** A cut-off file still loads, but gives wrong readings, so the sizes must match. */
        internal fun isDictionaryReady(dir: File): Boolean =
            File(dir, READY_MARKER).isFile &&
                DICTIONARY_FILE_SIZES.all { (name, size) -> File(dir, name).length() == size }

        /**
         * Returns the cached full IPADIC tokenizer if its dictionary files have already been
         * downloaded to `filesDir`, or kicks off a one-time background download (verified by
         * SHA-256, extracting only `.bin` data files, on unmetered networks only) and returns
         * `null` so callers can use the immediate zero-byte Android ICU fallback until ready.
         */
        fun getOrStartDownload(): OnDemandIpadicTokenizer? {
            tokenizerRef?.get()?.let { return it }
            val dir = dictionaryDirOrNull() ?: return null
            if (!isDictionaryReady(dir)) {
                val mayDownload = mayStartDownload(SystemClock.elapsedRealtime()) {
                    // Also true without a network.
                    connectivityManager?.isActiveNetworkMetered != false
                }
                if (mayDownload) triggerBackgroundDownload(dir)
                return null
            }
            return load(dir)
        }

        /** Like [getOrStartDownload], but only uses a dictionary that is already there. */
        fun getIfInstalled(): OnDemandIpadicTokenizer? =
            tokenizerRef?.get() ?: dictionaryDirOrNull()?.takeIf(::isDictionaryReady)?.let(::load)

        private fun load(dir: File): OnDemandIpadicTokenizer? {
            return synchronized(lock) {
                tokenizerRef?.get()?.let { return it }
                if (SystemClock.elapsedRealtime() < nextLoadAtMs) return null
                runCatching {
                    Builder(dir).build<OnDemandIpadicTokenizer>().also {
                        tokenizerRef = SoftReference(it)
                    }
                }.onFailure {
                    nextLoadAtMs = SystemClock.elapsedRealtime() + RETRY_AFTER_FAILURE_MS
                    Timber.w(it, "Failed to load cached Kuromoji IPADIC dictionary")
                }.getOrNull()
            }
        }

        /** Called for every lyric line, so [isMetered] is only asked once per [RECHECK_NETWORK_MS]. */
        internal fun mayStartDownload(nowMs: Long, isMetered: () -> Boolean): Boolean {
            val dueAtMs = nextAttemptAtMs.get()
            if (nowMs < dueAtMs || !nextAttemptAtMs.compareAndSet(dueAtMs, nowMs + RECHECK_NETWORK_MS)) return false
            return !isMetered()
        }

        internal fun postponeDownload(nowMs: Long) = nextAttemptAtMs.set(nowMs + RETRY_AFTER_FAILURE_MS)

        private fun triggerBackgroundDownload(targetDir: File) {
            if (!downloadInFlight.compareAndSet(false, true)) return
            downloadScope.launch {
                try {
                    downloadAndExtractDictionary(targetDir)
                } catch (t: Throwable) {
                    Timber.w(t, "On-demand Kuromoji IPADIC download failed; ICU fallback remains active")
                } finally {
                    if (isDictionaryReady(targetDir)) {
                        _installedNow.value = true
                    } else {
                        postponeDownload(SystemClock.elapsedRealtime())
                    }
                    downloadInFlight.set(false)
                }
            }
        }

        private fun downloadAndExtractDictionary(targetDir: File) {
            val parent = targetDir.parentFile ?: return
            parent.mkdirs()
            val tempJar = File(parent, "$IPADIC_DIR_NAME.jar.tmp")
            val stagingDir = File(parent, "$IPADIC_DIR_NAME.staging")
            try {
                if (stagingDir.exists()) stagingDir.deleteRecursively()
                stagingDir.mkdirs()

                val connection = (URL(IPADIC_JAR_URL).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                }
                try {
                    if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                        Timber.w("IPADIC download HTTP ${connection.responseCode}")
                        return
                    }
                    val digest = MessageDigest.getInstance("SHA-256")
                    connection.inputStream.use { input ->
                        FileOutputStream(tempJar).use { output ->
                            val buf = ByteArray(32 * 1024)
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                digest.update(buf, 0, read)
                                output.write(buf, 0, read)
                            }
                        }
                    }
                    val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
                    if (!actualSha256.equals(EXPECTED_SHA256, ignoreCase = true)) {
                        Timber.e("IPADIC SHA-256 mismatch: expected=$EXPECTED_SHA256 actual=$actualSha256")
                        return
                    }
                } finally {
                    connection.disconnect()
                }

                // Extract ONLY the 8 whitelisted .bin dictionary data files (zero bytecode).
                var extractedCount = 0
                ZipInputStream(BufferedInputStream(FileInputStream(tempJar), 32 * 1024)).use { zis ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val entry = zis.nextEntry ?: break
                        if (!entry.isDirectory) {
                            val baseName = entry.name.substringAfterLast('/')
                            if (baseName in DICTIONARY_FILE_SIZES && entry.name.startsWith("com/atilika/kuromoji/ipadic/")) {
                                val outFile = File(stagingDir, baseName)
                                FileOutputStream(outFile).use { fos ->
                                    while (true) {
                                        val r = zis.read(buf)
                                        if (r <= 0) break
                                        fos.write(buf, 0, r)
                                    }
                                }
                                extractedCount++
                            }
                        }
                        zis.closeEntry()
                    }
                }
                if (extractedCount != DICTIONARY_FILE_SIZES.size) {
                    Timber.e("IPADIC archive missing dictionary files ($extractedCount/${DICTIONARY_FILE_SIZES.size})")
                    return
                }
                File(stagingDir, READY_MARKER).writeText("1")

                synchronized(lock) {
                    if (targetDir.exists()) targetDir.deleteRecursively()
                    if (!stagingDir.renameTo(targetDir)) {
                        stagingDir.copyRecursively(targetDir, overwrite = true)
                        stagingDir.deleteRecursively()
                    }
                }
                Timber.i("On-demand Kuromoji IPADIC dictionary installed (${targetDir.absolutePath})")
            } finally {
                tempJar.delete()
                if (stagingDir.exists()) stagingDir.deleteRecursively()
            }
        }
    }
}
