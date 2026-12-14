package sheridan.dheripu.fitnutrition.data

import android.content.Context
import android.util.Log
import android.util.LruCache
import com.google.mediapipe.tasks.core.BaseOptions
import sheridan.dheripu.fitnutrition.model.recommendation.TextEmbedder
import com.google.mediapipe.tasks.text.textembedder.TextEmbedder as MediaPipeEmbedder

/**
 * Runs the Universal Sentence Encoder from assets on the phone with MediaPipe. Loads on
 * first use. If it fails we return null and the engines rank without it.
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
            // don't retry, just rank without the model from now on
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

/** Holds the app's one embedder so ViewModels don't need a Context. Null in unit tests. */
object OnDeviceAi {
    @Volatile
    var embedder: TextEmbedder? = null
        private set

    fun init(context: Context) {
        if (embedder == null) embedder = OnDeviceTextEmbedder(context.applicationContext)
    }
}
