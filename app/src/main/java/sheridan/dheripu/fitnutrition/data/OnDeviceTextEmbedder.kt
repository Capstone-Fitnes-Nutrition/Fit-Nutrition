package sheridan.dheripu.fitnutrition.data

import android.content.Context
import android.util.Log
import android.util.LruCache
import com.google.mediapipe.tasks.core.BaseOptions
import sheridan.dheripu.fitnutrition.model.recommendation.TextEmbedder
import com.google.mediapipe.tasks.text.textembedder.TextEmbedder as MediaPipeEmbedder

/**
 * Runs the Universal Sentence Encoder (bundled in assets) on the phone through MediaPipe, so
 * the recommendation engine can compare meanings of text with no network call.
 *
 * The model loads on first use. Any failure to load or run it returns null, and the engines
 * then rank on their own weights alone.
 */
class OnDeviceTextEmbedder(private val appContext: Context) : TextEmbedder {

    private val cache = LruCache<String, FloatArray>(CACHE_SIZE)
    private var model: MediaPipeEmbedder? = null
    private var failed = false

    @Synchronized
    override fun embed(text: String): FloatArray? {
        cache.get(text)?.let { return it }
        val embedder = loaded() ?: return null
        return try {
            embedder.embed(text).embeddingResult().embeddings().firstOrNull()
                ?.floatEmbedding()
                ?.also { cache.put(text, it) }
        } catch (error: RuntimeException) {
            Log.w(TAG, "Embedding failed", error)
            null
        }
    }

    private fun loaded(): MediaPipeEmbedder? {
        if (failed) return null
        model?.let { return it }
        return try {
            val options = MediaPipeEmbedder.TextEmbedderOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath(MODEL_ASSET).build())
                .setL2Normalize(true)
                .build()
            MediaPipeEmbedder.createFromOptions(appContext, options).also { model = it }
        } catch (error: RuntimeException) {
            // Reason: a missing or unreadable model must not break recommendations, only
            // remove the semantic feature. Not retried, so each ranking run stays fast.
            Log.w(TAG, "Could not load $MODEL_ASSET", error)
            failed = true
            null
        }
    }

    private companion object {
        const val TAG = "OnDeviceTextEmbedder"
        const val MODEL_ASSET = "universal_sentence_encoder.tflite"
        const val CACHE_SIZE = 256
    }
}

/**
 * Holds the app's single embedder. Set from the activity with the application context, so the
 * ViewModels can use it without holding a Context themselves. Null in JVM tests.
 */
object OnDeviceAi {
    @Volatile
    var embedder: TextEmbedder? = null
        private set

    fun init(context: Context) {
        if (embedder == null) embedder = OnDeviceTextEmbedder(context.applicationContext)
    }
}
