package app.needtoknow.ai

import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory

/**
 * Debug builds use the App Check debug provider. The first cloud call logs a debug token in
 * Logcat (tag DebugAppCheckProvider); register it in the Firebase console under App Check.
 */
object AppCheckSetup {
    const val PROVIDER = "App Check debug provider"

    fun install(app: FirebaseApp) {
        FirebaseAppCheck.getInstance(app).installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance())
    }
}
