package com.example.service

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log

/**
 * Diffs active media sessions and manages per-controller observer lifecycle so every
 * background/inactive session is monitored without duplicate registrations or callback leaks.
 */
internal class SessionCallbackRegistry<TController, TCallback>(
    private val register: (token: Any, controller: TController) -> TCallback?,
    private val unregister: (controller: TController, callback: TCallback) -> Unit
) {
    private data class Entry<C, Cb>(val controller: C, val callback: Cb)

    private val entries = LinkedHashMap<Any, Entry<TController, TCallback>>()

    fun isTokenTracked(token: Any?): Boolean = token != null && entries.containsKey(token)

    fun trackedCount(): Int = entries.size

    fun sync(activeControllers: List<Pair<Any, TController>>) {
        val activeTokens = HashSet<Any>(activeControllers.size)
        for ((token, _) in activeControllers) {
            activeTokens.add(token)
        }

        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val item = iterator.next()
            if (item.key !in activeTokens) {
                try {
                    unregister(item.value.controller, item.value.callback)
                } catch (_: Exception) {}
                iterator.remove()
            }
        }

        for ((token, controller) in activeControllers) {
            if (!entries.containsKey(token)) {
                val callback = try {
                    register(token, controller)
                } catch (_: Exception) {
                    null
                }
                if (callback != null) {
                    entries[token] = Entry(controller, callback)
                }
            }
        }
    }

    fun clear() {
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val item = iterator.next()
            try {
                unregister(item.value.controller, item.value.callback)
            } catch (_: Exception) {}
            iterator.remove()
        }
    }
}

class MediaListenerService : NotificationListenerService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var sessionManager: MediaSessionManager? = null
    private lateinit var playbackManager: MediaPlaybackManager
    private var listenerConnected = false

    private val refreshRunnable = Runnable {
        if (listenerConnected) {
            refreshActiveSessions()
        }
    }

    private val callbackRegistry = SessionCallbackRegistry<MediaController, MediaController.Callback>(
        register = { token, controller ->
            val monitorCallback = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) {
                    if (!isTokenActiveObserver(token)) return
                    if (!isCurrentlyAttachedToken(token)) {
                        scheduleSessionRefresh()
                    }
                }

                override fun onMetadataChanged(metadata: MediaMetadata?) {
                    if (!isTokenActiveObserver(token)) return
                    if (!isCurrentlyAttachedToken(token)) {
                        scheduleSessionRefresh()
                    }
                }

                override fun onSessionDestroyed() {
                    if (!isTokenActiveObserver(token)) return
                    scheduleSessionRefresh()
                }
            }
            controller.registerCallback(monitorCallback, mainHandler)
            monitorCallback
        },
        unregister = { controller, callback ->
            controller.unregisterCallback(callback)
        }
    )

    private val sessionListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        runOnMain {
            if (listenerConnected) {
                findAndAttachActiveController(controllers)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        playbackManager = MediaPlaybackManager.getInstance(this)
        sessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
        playbackManager.onSessionDestroyedListener = {
            scheduleSessionRefresh()
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        runOnMain {
            listenerConnected = true
            try {
                val componentName = ComponentName(this, MediaListenerService::class.java)
                sessionManager?.addOnActiveSessionsChangedListener(sessionListener, componentName, mainHandler)
                val controllers = sessionManager?.getActiveSessions(componentName)
                findAndAttachActiveController(controllers)
            } catch (e: Exception) {
                Log.w("MediaListenerService", "Exception requesting active sessions: ${e.message}")
            }
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        runOnMain {
            listenerConnected = false
            mainHandler.removeCallbacks(refreshRunnable)
            callbackRegistry.clear()
            try {
                sessionManager?.removeOnActiveSessionsChangedListener(sessionListener)
            } catch (_: Exception) {}
            playbackManager.handleNoActiveSessions()
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        // Re-evaluate active sessions on main thread if a media app posts/updates its notification
        scheduleSessionRefresh()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        super.onNotificationRemoved(sbn)
        scheduleSessionRefresh()
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun scheduleSessionRefresh() {
        mainHandler.removeCallbacks(refreshRunnable)
        mainHandler.post(refreshRunnable)
    }

    private fun isTokenActiveObserver(token: Any): Boolean =
        listenerConnected && callbackRegistry.isTokenTracked(token)

    private fun isCurrentlyAttachedToken(token: Any): Boolean {
        val currentToken = try {
            playbackManager.activeController?.sessionToken
        } catch (_: Exception) {
            null
        }
        return currentToken == token
    }

    private fun refreshActiveSessions() {
        try {
            val componentName = ComponentName(this, MediaListenerService::class.java)
            val controllers = sessionManager?.getActiveSessions(componentName)
            findAndAttachActiveController(controllers)
        } catch (_: Exception) {}
    }

    private fun findAndAttachActiveController(controllers: List<MediaController>?) {
        if (controllers.isNullOrEmpty()) {
            callbackRegistry.clear()
            playbackManager.handleNoActiveSessions()
            return
        }

        val pm = packageManager
        val tokenPairs = ArrayList<Pair<Any, MediaController>>(controllers.size)
        val candidates = controllers.map { controller ->
            val token: MediaSession.Token? = try {
                controller.sessionToken
            } catch (_: Exception) {
                null
            }
            if (token != null) {
                tokenPairs.add(token to controller)
            }
            val snapshot = MediaSessionEligibilityEvaluator.fromMediaController(controller, pm)
            MediaControllerCandidate(
                token = token,
                snapshot = snapshot,
                ref = controller
            )
        }

        // Sync background session observers for all active sessions so state/metadata transitions
        // inside YouTube, Chrome, or other already-registered controllers trigger re-evaluation.
        callbackRegistry.sync(tokenPairs)

        val currentToken = try {
            playbackManager.activeController?.sessionToken
        } catch (_: Exception) {
            null
        }

        val selection = MediaSessionSelector.selectBestController(
            candidates = candidates,
            currentToken = currentToken
        )

        val chosen = selection.selected?.ref
        if (chosen != null) {
            playbackManager.attachMediaController(chosen)
        } else {
            playbackManager.handleNoActiveSessions()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        listenerConnected = false
        mainHandler.removeCallbacks(refreshRunnable)
        callbackRegistry.clear()
        playbackManager.onSessionDestroyedListener = null
        try {
            sessionManager?.removeOnActiveSessionsChangedListener(sessionListener)
        } catch (_: Exception) {}
        playbackManager.handleNoActiveSessions()
    }
}
