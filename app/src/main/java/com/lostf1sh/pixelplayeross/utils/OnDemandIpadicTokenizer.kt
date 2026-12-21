package com.lostf1sh.pixelplayeross.utils

import android.content.Context
import com.atilika.kuromoji.TokenBase
import com.atilika.kuromoji.TokenizerBase
import com.atilika.kuromoji.dict.Dictionary
import com.atilika.kuromoji.util.ResourceResolver
import com.atilika.kuromoji.viterbi.TokenFactory
import com.atilika.kuromoji.viterbi.ViterbiNode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
import java.util.zip.ZipInputStream

internal class IpadicToken(
    wordId: Int,
    surface: String?,
    type: ViterbiNode.Type,
    position: Int,
    dictionary: Dictionary
) : TokenBase(wordId, surface, type, position, dictionary) {
    val partOfSpeechLevel1: String?
        get() = getFeature(0)

    val partOfSpeechLevel2: String?
        get() = getFeature(1)

    val reading: String?
        get() = getFeature(7)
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
        override fun <T : TokenizerBase> build(): T {
            loadDictionaries()
            return OnDemandIpadicTokenizer(this) as T
        }
    }

    companion object {
        private const val IPADIC_DIR_NAME = "kuromoji-ipadic-v1"
        private const val READY_MARKER = ".ready"
        private const val IPADIC_JAR_URL =
            "https://repo1.maven.org/maven2/com/atilika/kuromoji/kuromoji-ipadic/0.9.0/kuromoji-ipadic-0.9.0.jar"
        private const val EXPECTED_SHA256 =
            "24909fd751c0b439f7af5131b080eb65bc85062f0c4977ca4a71c76abe74e0b6"

        private val REQUIRED_DICT_FILES = setOf(
            "characterDefinitions.bin",
            "connectionCosts.bin",
            "doubleArrayTrie.bin",
            "tokenInfoDictionary.bin",
            "tokenInfoFeaturesMap.bin",
            "tokenInfoPartOfSpeechMap.bin",
            "tokenInfoTargetMap.bin",
            "unknownDictionary.bin"
        )

        private val lock = Any()
        private val downloadInFlight = AtomicBoolean(false)
        private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        @Volatile
        private var appFilesDir: File? = null

        @Volatile
        private var tokenizerRef: SoftReference<OnDemandIpadicTokenizer>? = null

        fun initialize(context: Context) {
            appFilesDir = context.applicationContext.filesDir
        }

        internal fun dictionaryDirOrNull(): File? {
            val base = appFilesDir ?: return null
            return File(base, IPADIC_DIR_NAME)
        }

        internal fun isDictionaryReady(dir: File): Boolean {
            if (!File(dir, READY_MARKER).isFile) return false
            return REQUIRED_DICT_FILES.all { File(dir, it).let { f -> f.isFile && f.length() > 0L } }
        }

        /**
         * Returns the cached full IPADIC tokenizer if its dictionary files have already been
         * downloaded to `filesDir`, or kicks off a one-time background download (verified by
         * SHA-256, extracting only `.bin` data files) and returns `null` so callers can use the
         * immediate zero-byte Android ICU fallback until ready.
         */
        fun getOrStartDownload(): OnDemandIpadicTokenizer? {
            tokenizerRef?.get()?.let { return it }
            val dir = dictionaryDirOrNull() ?: return null
            if (!isDictionaryReady(dir)) {
                triggerBackgroundDownload(dir)
                return null
            }
            return synchronized(lock) {
                tokenizerRef?.get() ?: runCatching {
                    Builder(dir).build<OnDemandIpadicTokenizer>().also {
                        tokenizerRef = SoftReference(it)
                    }
                }.onFailure { Timber.w(it, "Failed to load cached Kuromoji IPADIC dictionary") }
                    .getOrNull()
            }
        }

        private fun triggerBackgroundDownload(targetDir: File) {
            if (!downloadInFlight.compareAndSet(false, true)) return
            downloadScope.launch {
                try {
                    downloadAndExtractDictionary(targetDir)
                } catch (t: Throwable) {
                    Timber.w(t, "On-demand Kuromoji IPADIC download failed; ICU fallback remains active")
                } finally {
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
                            if (baseName in REQUIRED_DICT_FILES && entry.name.startsWith("com/atilika/kuromoji/ipadic/")) {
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
                if (extractedCount != REQUIRED_DICT_FILES.size) {
                    Timber.e("IPADIC archive missing dictionary files ($extractedCount/${REQUIRED_DICT_FILES.size})")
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
