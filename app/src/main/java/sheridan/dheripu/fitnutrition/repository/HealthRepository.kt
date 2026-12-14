package sheridan.dheripu.fitnutrition.repository

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import sheridan.dheripu.fitnutrition.model.HealthMetrics
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Saves and reads daily health metrics in Firestore, one doc per day. */
class HealthRepository {

    private val db = FirebaseFirestore.getInstance()
    private val auth = FirebaseAuth.getInstance()

    private fun metricsCollection(userId: String) =
        db.collection("users").document(userId).collection(COLLECTION)

    /** Doc id is the date, so syncing the same day again just overwrites it. */
    fun saveHealthMetrics(metrics: HealthMetrics): Flow<Result<Unit>> = callbackFlow {
        val userId = auth.currentUser?.uid ?: run {
            trySend(Result.failure(Exception("User not authenticated")))
            close()
            return@callbackFlow
        }

        val date = metrics.date.ifEmpty { today() }

        metricsCollection(userId).document(date)
            .set(metrics.copy(date = date))
            .addOnSuccessListener {
                trySend(Result.success(Unit))
                close()
            }
            .addOnFailureListener { error ->
                trySend(Result.failure(error))
                close()
            }

        awaitClose()
    }

    /** Today's metrics. Sends an empty day if nothing is saved yet. */
    fun observeHealthMetrics(): Flow<Result<HealthMetrics>> = callbackFlow {
        val userId = auth.currentUser?.uid ?: run {
            trySend(Result.failure(Exception("User not authenticated")))
            close()
            return@callbackFlow
        }

        val today = today()
        val registration = metricsCollection(userId).document(today)
            .addSnapshotListener { snapshot, error ->
                when {
                    error != null -> trySend(Result.failure(error))
                    else -> {
                        val metrics = runCatching {
                            snapshot?.toObject(HealthMetrics::class.java)
                        }.getOrNull()
                        trySend(Result.success(metrics ?: HealthMetrics(date = today)))
                    }
                }
            }

        awaitClose { registration.remove() }
    }

    /** Last 7 saved days, newest first. */
    fun getWeeklyHealthMetrics(): Flow<Result<List<HealthMetrics>>> = callbackFlow {
        val userId = auth.currentUser?.uid ?: run {
            trySend(Result.failure(Exception("User not authenticated")))
            close()
            return@callbackFlow
        }

        val registration = metricsCollection(userId)
            .orderBy("date", Query.Direction.DESCENDING)
            .limit(WEEK_DAYS)
            .addSnapshotListener { snapshot, error ->
                when {
                    error != null -> {
                        Log.w(TAG, "Weekly health metrics unavailable: ${error.message}")
                        trySend(Result.failure(error))
                    }
                    else -> {
                        val days = snapshot?.documents.orEmpty().mapNotNull { document ->
                            runCatching { document.toObject(HealthMetrics::class.java) }.getOrNull()
                        }
                        trySend(Result.success(days))
                    }
                }
            }

        awaitClose { registration.remove() }
    }

    /** The newest [limit] saved days, newest first, read once. */
    fun recentDays(
        limit: Long,
        onSuccess: (List<HealthMetrics>) -> Unit,
        onError: (String) -> Unit
    ) {
        val userId = auth.currentUser?.uid ?: return onError("User not authenticated")
        metricsCollection(userId)
            .orderBy("date", Query.Direction.DESCENDING)
            .limit(limit)
            .get()
            .addOnSuccessListener { snapshot ->
                onSuccess(
                    snapshot.documents.mapNotNull { document ->
                        runCatching { document.toObject(HealthMetrics::class.java) }.getOrNull()
                    }
                )
            }
            .addOnFailureListener { error -> onError(error.message ?: "Health history unavailable") }
    }

    private fun today(): String = dateFormatter.format(Date())

    private val dateFormatter get() = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    private companion object {
        const val TAG = "HealthRepository"
        const val COLLECTION = "healthMetrics"
        const val WEEK_DAYS = 7L
    }
}
