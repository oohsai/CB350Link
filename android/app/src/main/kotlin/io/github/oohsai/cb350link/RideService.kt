package io.github.oohsai.cb350link

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.KeyEvent

/** Keeps the link to the meter for the whole ride, with the screen off. */
class RideService : Service(), MeterLink.Listener {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var store: Store
    private lateinit var audio: AudioManager
    private lateinit var wakeLock: PowerManager.WakeLock
    private var link: MeterLink? = null
    private var destroyed = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        store = Store(this)
        audio = getSystemService(AudioManager::class.java)
        wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "cb350link:ride")
        wakeLock.setReferenceCounted(false)
        registerReceiver(bluetoothReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        // The boot message can arrive while the app already pairs, and a second link would lose the clock subscription.
        if (link == null || link?.device?.address != store.bike || Dash.state == MeterLink.State.FAILED) openLink()
        return START_STICKY
    }

    override fun onDestroy() {
        destroyed = true
        unregisterReceiver(bluetoothReceiver)
        link?.stop()
        endRide()
        Dash.state = null
        Dash.problem = null
    }

    private fun openLink() {
        link?.close()
        endRide()
        val adapter = getSystemService(BluetoothManager::class.java).adapter
        val bike = store.bike ?: return stopSelf()
        if (!adapter.isEnabled) return onState(MeterLink.State.FAILED, "Turn Bluetooth on.")
        // The link closes shortly after the service ends, so it needs a context that lives longer.
        link = MeterLink(applicationContext, adapter.getRemoteDevice(bike), store.clockFollowed, this).also { it.start() }
    }

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                BluetoothAdapter.STATE_ON -> openLink()
                BluetoothAdapter.STATE_TURNING_OFF -> {
                    link?.close()
                    link = null
                    onState(MeterLink.State.FAILED, "Turn Bluetooth on.")
                }
            }
        }
    }

    // Every second is enough for the fastest thing the meter shows: a blinking icon.
    private val tick = object : Runnable {
        override fun run() {
            updateMeter()
            main.postDelayed(this, 1000)
        }
    }

    private fun updateMeter() = link?.show(show(store.settings, Dash.phone(this)))

    override fun onState(state: MeterLink.State, problem: String?) {
        if (destroyed) return
        Dash.state = state
        Dash.problem = problem
        if (state == MeterLink.State.READY) {
            Dash.connectedAt = SystemClock.elapsedRealtime()
            wakeLock.acquire(MAX_RIDE_MS)
            main.post(tick)
        } else {
            endRide()
            // The meter reads the clock as soon as it connects, before the link is ready.
            if (state == MeterLink.State.SETTING_UP) updateMeter()
        }
        getSystemService(NotificationManager::class.java).notify(1, notification())
    }

    private fun endRide() {
        main.removeCallbacks(tick)
        if (wakeLock.isHeld) wakeLock.release()
        Dash.connectedAt = null
        Dash.phoneMode = false
    }

    override fun onButton(button: MeterButton) {
        when (button) {
            MeterButton.UP -> mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            MeterButton.DOWN -> mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
            MeterButton.RIGHT -> mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            MeterButton.LEFT -> store.settings = store.settings.run { copy(face = face.next()) }
            MeterButton.HOLD_DOWN -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0)
            MeterButton.PHONE_MODE_ON -> Dash.phoneMode = true
            MeterButton.PHONE_MODE_OFF -> Dash.phoneMode = false
            MeterButton.HOLD_LEFT -> Unit
        }
    }

    private fun mediaKey(code: Int) {
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    override fun onClockFollowed(following: Boolean) {
        store.clockFollowed = following
    }

    override fun note(text: String) = Dash.note(text)

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("ride", "Bike connection", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "ride")
            .setSmallIcon(R.drawable.ic_bluetooth)
            .setContentTitle(statusTitle(Dash.state))
            .setContentText(Dash.problem)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val MAX_RIDE_MS = 12 * 60 * 60 * 1000L

        fun start(context: Context) {
            val allowed = context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
            if (allowed && Store(context).bike != null) context.startForegroundService(Intent(context, RideService::class.java))
        }

        fun stop(context: Context) = context.stopService(Intent(context, RideService::class.java))
    }
}

fun statusTitle(state: MeterLink.State?) = when (state) {
    null -> "Not connected"
    MeterLink.State.WAITING -> "Waiting for ignition"
    MeterLink.State.PAIRING -> "Pairing"
    MeterLink.State.SETTING_UP -> "Connecting"
    MeterLink.State.READY -> "Connected to the meter"
    MeterLink.State.FAILED -> "Not connected"
}

/** Waits for the bike again after the phone restarts. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) RideService.start(context)
    }
}
