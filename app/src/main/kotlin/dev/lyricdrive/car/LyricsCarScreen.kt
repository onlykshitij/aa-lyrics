package dev.lyricdrive.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import dev.lyricdrive.LyricDriveApp
import dev.lyricdrive.R

/**
 * Full-screen lyrics. The template only carries a few controls; the lyrics themselves are drawn
 * on the car surface by [LyricsSurfaceRenderer]. The template is invalidated only when a control
 * changes (follow), never per lyric line, so it stays far below host refresh limits.
 */
class LyricsCarScreen(carContext: CarContext) : Screen(carContext) {
    private val graph = (carContext.applicationContext as LyricDriveApp).graph
    private val nowPlaying = graph.nowPlaying
    private val driving = DrivingStateMonitor(carContext)
    private val renderer = LyricsSurfaceRenderer(carContext, graph, driving) { invalidate() }

    init {
        CarDiagnostics.mark(carContext, CarDiagnostics.Step.SCREEN)
        lifecycle.addObserver(driving)
        lifecycle.addObserver(renderer)
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { graph.carPrompt.carScreenVisible = true }
            override fun onStop(owner: LifecycleOwner) { graph.carPrompt.carScreenVisible = false }
        })
        nowPlaying.refreshSessions()
    }

    override fun onGetTemplate(): Template {
        CarDiagnostics.mark(carContext, CarDiagnostics.Step.TEMPLATE)
        // Play/pause and skip live on the cover panel; the strip opens the queue and the library.
        val strip = ActionStrip.Builder()
            .addAction(iconAction(R.drawable.ic_queue) { screenManager.push(QueueScreen(carContext)) })
            .addAction(iconAction(R.drawable.ic_library) { screenManager.push(LibraryScreen(carContext)) })
            .apply { if (!renderer.isFollowing) addAction(iconAction(R.drawable.ic_follow) { renderer.resumeFollowing() }) }
            .build()

        // PAN enables surface scroll gestures on hosts that gate them behind pan mode.
        val mapStrip = ActionStrip.Builder()
            .apply { if (nowPlaying.canSwitchLyricsSource) addAction(iconAction(R.drawable.ic_swap_source) { nowPlaying.toggleLyricsSource() }) }
            .addAction(Action.PAN)
            .build()

        return NavigationTemplate.Builder()
            .setActionStrip(strip)
            .setMapActionStrip(mapStrip)
            .setPanModeListener { inPanMode -> renderer.onPanModeChanged(inPanMode) }
            .build()
    }

    private fun iconAction(icon: Int, onClick: () -> Unit): Action =
        Action.Builder()
            .setIcon(CarIcon.Builder(IconCompat.createWithResource(carContext, icon)).build())
            .setOnClickListener { onClick() }
            .build()
}
