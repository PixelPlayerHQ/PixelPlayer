package timber.log

/** As much of Timber as the shared files of the Android app use. */
object Timber {
    fun w(error: Throwable, message: String) = System.err.println("$message ($error)")
}
