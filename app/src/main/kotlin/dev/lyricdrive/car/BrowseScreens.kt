package dev.lyricdrive.car

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.support.v4.media.MediaBrowserCompat
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import dev.lyricdrive.LyricDriveApp
import dev.lyricdrive.R

/** How many rows the host allows in a list right now (fewer while driving on some cars). */
private fun CarContext.listLimit(): Int =
    runCatching { getCarService(ConstraintManager::class.java).getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST) }.getOrDefault(6)

private fun CarContext.playerLabel(packageName: String): String =
    runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString() }.getOrDefault(packageName)

/** The followed player's queue, from the current song on. Tapping a song jumps to it and returns to the lyrics. */
class QueueScreen(carContext: CarContext) : Screen(carContext) {
    private val nowPlaying = (carContext.applicationContext as LyricDriveApp).graph.nowPlaying

    override fun onGetTemplate(): Template {
        val player = nowPlaying.player.value
        val list = ItemList.Builder()
        if (player == null) {
            list.setNoItemsMessage(carContext.getString(R.string.car_no_player))
        } else {
            val queue = player.controls.queue
            val active = player.controls.activeQueueItemId
            val start = queue.indexOfFirst { it.queueId == active }.coerceAtLeast(0)
            queue.drop(start).take(carContext.listLimit()).forEach { item ->
                val row = Row.Builder().setTitle(item.description.title?.toString().orEmpty().ifBlank { " " })
                item.description.subtitle?.toString()?.takeIf { it.isNotBlank() }?.let(row::addText)
                if (item.queueId == active) row.addText(carContext.getString(R.string.car_now_playing))
                row.setOnClickListener {
                    player.controls.skipToQueueItem(item.queueId)
                    screenManager.pop()
                }
                list.addItem(row.build())
            }
            list.setNoItemsMessage(carContext.getString(R.string.car_queue_empty, carContext.playerLabel(player.packageName)))
        }
        @Suppress("DEPRECATION")
        return ListTemplate.Builder()
            .setTitle(carContext.getString(R.string.car_queue))
            .setHeaderAction(Action.BACK)
            .setSingleList(list.build())
            .build()
    }
}

/**
 * Browses the followed player's library through its media browser service, the same tree Android
 * Auto shows for it. Folders open a deeper level; a song plays and returns to the lyrics.
 */
class LibraryScreen private constructor(
    carContext: CarContext,
    private val library: PlayerLibrary?,
    private val parentId: String?,
    private val title: String,
    private val ownsLibrary: Boolean,
) : Screen(carContext) {
    /** The top level: connects to the followed player's library. */
    constructor(carContext: CarContext) : this(
        carContext,
        (carContext.applicationContext as LyricDriveApp).graph.nowPlaying.player.value?.packageName?.let { PlayerLibrary(carContext, it) },
        parentId = null,
        title = carContext.getString(R.string.car_library),
        ownsLibrary = true,
    )

    private var items: List<MediaBrowserCompat.MediaItem>? = null
    private var message: String? = null

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) = load()
            override fun onDestroy(owner: LifecycleOwner) {
                if (ownsLibrary) library?.disconnect()
            }
        })
    }

    private fun load() {
        val lib = library ?: return show(emptyList(), carContext.getString(R.string.car_no_player))
        lib.children(parentId) { children ->
            if (children == null) show(emptyList(), carContext.getString(R.string.car_library_unavailable, carContext.playerLabel(lib.packageName)))
            else show(children, carContext.getString(R.string.car_library_empty))
        }
    }

    private fun show(children: List<MediaBrowserCompat.MediaItem>, empty: String) {
        items = children
        message = empty
        invalidate()
    }

    override fun onGetTemplate(): Template {
        @Suppress("DEPRECATION")
        val template = ListTemplate.Builder().setTitle(title).setHeaderAction(Action.BACK)
        val loaded = items ?: return template.setLoading(true).build()
        val list = ItemList.Builder().setNoItemsMessage(message.orEmpty())
        loaded.take(carContext.listLimit()).forEach { item ->
            val name = item.description.title?.toString().orEmpty().ifBlank { " " }
            val row = Row.Builder().setTitle(name)
            item.description.subtitle?.toString()?.takeIf { it.isNotBlank() }?.let(row::addText)
            val id = item.mediaId
            when {
                item.isBrowsable && id != null -> row.setBrowsable(true).setOnClickListener {
                    screenManager.push(LibraryScreen(carContext, library, id, name, ownsLibrary = false))
                }
                item.isPlayable && id != null -> row.setOnClickListener {
                    (carContext.applicationContext as LyricDriveApp).graph.nowPlaying.player.value?.controls?.playFromMediaId(id)
                    screenManager.popToRoot()
                }
            }
            list.addItem(row.build())
        }
        return template.setSingleList(list.build()).build()
    }
}

/** A connection to a player's media browser service (the one Android Auto uses to browse it). */
class PlayerLibrary(private val context: Context, val packageName: String) {
    private var browser: MediaBrowserCompat? = null
    private var root: String? = null
    private var failed = false
    private val waiting = mutableListOf<() -> Unit>()

    /** Children of [parentId] (null = the root), or null when the player doesn't allow browsing. */
    fun children(parentId: String?, onResult: (List<MediaBrowserCompat.MediaItem>?) -> Unit) {
        whenConnected {
            val b = browser
            val id = parentId ?: root
            if (failed || b == null || id == null) return@whenConnected onResult(null)
            b.subscribe(id, object : MediaBrowserCompat.SubscriptionCallback() {
                override fun onChildrenLoaded(parent: String, children: List<MediaBrowserCompat.MediaItem>) {
                    b.unsubscribe(parent)
                    onResult(children)
                }

                override fun onError(parent: String) = onResult(null)
            })
        }
    }

    private fun whenConnected(block: () -> Unit) {
        if (browser?.isConnected == true || failed) return block()
        waiting += block
        if (browser != null) return
        val service = context.packageManager
            .queryIntentServices(Intent("android.media.browse.MediaBrowserService").setPackage(packageName), 0)
            .firstOrNull()?.serviceInfo
        if (service == null) return fail()
        lateinit var created: MediaBrowserCompat
        created = MediaBrowserCompat(context, ComponentName(service.packageName, service.name), object : MediaBrowserCompat.ConnectionCallback() {
            override fun onConnected() {
                root = created.root
                flush()
            }

            override fun onConnectionFailed() = fail()
        }, Bundle())
        browser = created
        runCatching { created.connect() }.onFailure { fail() }
    }

    private fun fail() {
        failed = true
        flush()
    }

    private fun flush() {
        val pending = waiting.toList()
        waiting.clear()
        pending.forEach { it() }
    }

    fun disconnect() {
        runCatching { browser?.disconnect() }
        browser = null
    }
}
