package ly.anoma.hex.speech

/**
 * Telegram TinyASR (`dkaraush/tinyasr`) on-device Zipformer engine for Android,
 * supporting both English (`en-es-it-pt.tzf`) and Hindi (`hi-mr-ur.tzf`) model
 * packs (plus `silero_vad.onnx` and optional `tinypar.tpar`).
 *
 * Loaded lazily on first use from `libhextinyasr.so`.
 */
internal object TinyAsr {
    init { System.loadLibrary("hextinyasr") }

    const val ENGLISH_MODEL_FILE = "en-es-it-pt.tzf"
    const val HINDI_MODEL_FILE = "hi-mr-ur.tzf"
    const val VAD_FILE = "silero_vad.onnx"
    const val PARA_FILE = "tinypar.tpar"
    const val LID_FILE = "tinylid.bin"

    val SUPPORTED_LANGUAGES = setOf("en", "es", "it", "pt", "hi", "mr", "ur")

    fun modelFileFor(language: String): String = when (language.lowercase().substringBefore('-')) {
        "hi", "mr", "ur" -> HINDI_MODEL_FILE
        else -> ENGLISH_MODEL_FILE
    }

    /** Load a `.tzf` model pack + Silero VAD ONNX (and optional `.tpar` paragraphing model). Returns handle or 0. */
    external fun load(asrPath: String, vadPath: String, paraPath: String?, threads: Int): Long

    /** Free a handle returned by [load]. */
    external fun free(handle: Long)

    /**
     * Transcribe 16 kHz mono PCM (`count` samples in [pcm]) in [language] (single ISO code such as `"en"` or `"hi"`).
     * Returns UTF-8 text (or null on failure / abort).
     */
    external fun decode(
        handle: Long,
        pcm: ShortArray,
        count: Int,
        language: String,
        beam: Int,
        job: Long,
    ): String?

    /** Abort an in-flight decode matching [job]. */
    external fun abort(job: Long)

    /** Last error string from [load] or [decode], if any. */
    external fun lastError(): String?

    /** Load `tinylid.bin` (with optional `silero_vad.onnx` path) for automatic English/Hindi detection. Returns handle or 0. */
    external fun loadLid(lidPath: String, vadPath: String?, threads: Int): Long

    /** Free a handle returned by [loadLid]. */
    external fun freeLid(handle: Long)

    /** Detect the spoken language among comma-separated [candidates] (e.g. `"en,hi"`). Returns `"en"`, `"hi"`, or null. */
    external fun detectLanguage(handle: Long, pcm: ShortArray, count: Int, candidates: String): String?
}
