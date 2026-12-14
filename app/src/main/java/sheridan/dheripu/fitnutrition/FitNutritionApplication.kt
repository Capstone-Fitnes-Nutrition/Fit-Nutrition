package sheridan.dheripu.fitnutrition

import android.app.Application
import com.google.firebase.Firebase
import com.google.firebase.initialize

class FitNutritionApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Firebase.initialize(context = this)
    }
}