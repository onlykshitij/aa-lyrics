package dev.lyricdrive.car

import android.content.ComponentName
import android.content.Intent
import android.util.Log
import android.content.pm.ApplicationInfo
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SessionInfo
import androidx.car.app.validation.HostValidator

/** Registered under the NAVIGATION category: takes the navigation slot (replaces Maps). */
open class LyricsCarAppService : CarAppService() {
    override fun createHostValidator(): HostValidator =
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            // Lets the Desktop Head Unit and sideloaded hosts connect to debug builds.
            HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        } else {
            HostValidator.Builder(applicationContext)
                .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
                .build()
        }

    override fun onCreate() {
        super.onCreate()
        CarDiagnostics.mark(this, CarDiagnostics.Step.SERVICE)
    }

    override fun onCreateSession(sessionInfo: SessionInfo): Session {
        CarDiagnostics.mark(this, CarDiagnostics.Step.SESSION)
        return LyricsCarSession()
    }
}

/**
 * Same app registered under the WEATHER category: Android Auto keeps Maps in the navigation slot
 * and shows this beside it in split view, still with a full drawing surface.
 */
class LyricsWeatherCarAppService : LyricsCarAppService()

class LyricsCarSession : Session() {
    override fun onCreateScreen(intent: Intent): Screen {
        val app = carContext.applicationContext as dev.lyricdrive.LyricDriveApp
        if (app.startupFailure != null) return object : Screen(carContext) {
            override fun onGetTemplate(): androidx.car.app.model.Template =
                androidx.car.app.model.MessageTemplate.Builder(carContext.getString(dev.lyricdrive.R.string.recovery_car))
                    .setTitle("LyricDrive")
                    .setHeaderAction(androidx.car.app.model.Action.APP_ICON)
                    .build()
        }
        openFullScreenIfAsked(intent)
        return LyricsCarScreen(carContext)
    }

    override fun onNewIntent(intent: Intent) = openFullScreenIfAsked(intent)

    /**
     * The "Open lyrics?" prompt has to go through the weather twin (Android Auto hides notifications
     * from a navigation app that isn't navigating); in full-screen mode it then hands over here.
     */
    private fun openFullScreenIfAsked(intent: Intent) {
        if (!intent.getBooleanExtra(EXTRA_OPEN_FULL_SCREEN, false)) return
        try {
            carContext.startCarApp(Intent(Intent.ACTION_VIEW).setComponent(ComponentName(carContext, LyricsCarAppService::class.java)))
        } catch (e: RuntimeException) {
            Log.w("LyricsCarSession", "Host refused to open the full-screen view; staying beside Maps", e)
        }
    }

    companion object {
        const val EXTRA_OPEN_FULL_SCREEN = "dev.lyricdrive.OPEN_FULL_SCREEN"
    }
}
