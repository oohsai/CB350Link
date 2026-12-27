package io.github.oohsai.cb350link

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ScrollView
import android.widget.Space
import android.widget.Switch
import android.widget.TextView
import android.provider.Settings as SystemSettings

class MainActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var store: Store
    private var settings = Settings()
    private var scanning = false

    private lateinit var meter: MeterView
    private lateinit var status: TextView
    private lateinit var detail: TextView
    private lateinit var connect: Button
    private lateinit var found: LinearLayout
    private lateinit var faceHelp: TextView
    private lateinit var picker: LinearLayout
    private lateinit var access: Button
    private lateinit var faces: Choice<Face>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        settings = store.settings
        setContentView(buildPage())
        if (Dash.state == null) RideService.start(this)
    }

    override fun onStart() {
        super.onStart()
        refresh.run()
    }

    override fun onStop() {
        super.onStop()
        main.removeCallbacks(refresh)
        stopScan()
    }

    /** The preview runs the same code as the service, so it also works without the bike. */
    private val refresh = object : Runnable {
        override fun run() {
            settings = store.settings // The left button on the bike changes it too.
            render()
            main.postDelayed(this, 500)
        }
    }

    private fun change(next: Settings) {
        settings = next
        store.settings = next
        render()
    }

    private fun render() {
        meter.shown = show(settings, Dash.phone(this))
        val state = Dash.state
        status.text = if (scanning) "Looking for your bike" else statusTitle(state)
        detail.text = when {
            scanning -> "Bluetooth reset must be set to YES on the meter."
            Dash.problem != null -> Dash.problem
            store.bike == null -> "Preview only. Pair the bike to show this on the meter."
            state == null -> "Preview only."
            state == MeterLink.State.READY && !store.clockFollowed ->
                "The icons are live. If the digits do not change, turn the ignition off and on."
            state == MeterLink.State.READY -> "The meter shows this now."
            else -> "The app connects when you turn the key."
        }
        connect.text = when {
            scanning -> "Stop"
            store.bike == null -> "Find my bike"
            state == null -> "Connect"
            state == MeterLink.State.FAILED -> "Try again"
            else -> "Disconnect"
        }
        faces.select(settings.face)
        faceHelp.text = when (settings.face) {
            Face.TIME -> "The real time."
            Face.DATE -> "Month on the left, day on the right: 12:25 is 25 December."
            Face.RIDE -> "Hours and minutes since the bike connected. 12 on the left means 0."
            Face.BATTERY -> "Tens on the left, ones on the right: 8:07 is 87 %, 10:00 is 100 %."
            Face.CUSTOM -> "Any digits from 1:00 to 12:59."
        }
        picker.visibility = if (settings.face == Face.CUSTOM) View.VISIBLE else View.GONE
        access.visibility = if (watchesNotifications()) View.GONE else View.VISIBLE
    }

    // region Page

    private fun buildPage(): View {
        meter = MeterView(this)
        status = text("", 22f, Palette.LIT)
        detail = text("", 15f, Palette.QUIET)
        connect = button("") { onConnect() }
        found = column()
        faceHelp = text("", 14f, Palette.QUIET)
        picker = buildPicker()
        access = button("Allow notification access") { openNotificationAccess() }
        faces = Choice(listOf(Face.TIME to "Time", Face.DATE to "Date", Face.RIDE to "Ride", Face.BATTERY to "Battery", Face.CUSTOM to "My digits")) {
            change(settings.copy(face = it))
        }
        val turns = Switch(this).apply {
            text = "Next turn"
            textSize = 16f
            setTextColor(Palette.LIT)
            minHeight = dp(48)
            isChecked = settings.showTurns
            setOnCheckedChangeListener { _, on -> change(settings.copy(showTurns = on)) }
        }
        val page = column(
            meter, space(16), status, space(4), detail, space(12), connect, found,
            heading("Clock digits"), faces.view, space(8), faceHelp, picker, space(8), turns,
            text("While you navigate, the last digit is the direction:\n3:51 is left in 350 m\n3:50 is right in 350 m\n3:55 is 350 m, but look at the map: a roundabout, a U-turn or an unknown arrow\nFrom 1 km, the digits above come back.", 14f, Palette.QUIET),
            heading("Icons"),
        )
        for (icon in MeterIcon.entries) page.addView(iconRow(icon))
        for (view in listOf(
            space(4), text("Auto follows the phone. Navigation, messages and turns need notification access.", 14f, Palette.QUIET),
            space(8), access,
            heading("Left switch"),
            text("Up: previous track\nDown: next track\nRight: play or pause\nLeft: change the clock digits\nHold down: mute", 16f, Palette.LIT),
            heading("Bike"),
            text("Turn the ignition on. Hold SEL and SET until the display flashes. Go to Bluetooth reset, choose YES and confirm. When the Bluetooth icon flashes, find the bike.", 14f, Palette.QUIET),
            space(12), button("Pair another bike") { startScan() },
            space(8), button("Share Bluetooth log") { shareLog() },
        )) page.addView(view)
        page.setPadding(dp(20), dp(16), dp(20), dp(32))
        return ScrollView(this).apply {
            setBackgroundColor(Palette.PAGE)
            addView(page)
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
    }

    private fun buildPicker(): LinearLayout {
        fun number(from: Int, to: Int, start: Int, change: (Int) -> Unit) = NumberPicker(this).apply {
            minValue = from
            maxValue = to
            value = start
            setOnValueChangedListener { _, _, value -> change(value) }
        }
        val hour = number(1, 12, settings.custom.hour) { change(settings.copy(custom = settings.custom.copy(hour = it))) }
        val minute = number(0, 59, settings.custom.minute) { change(settings.copy(custom = settings.custom.copy(minute = it))) }
        minute.setFormatter { "%02d".format(it) }
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(hour)
            addView(text(":", 24f, Palette.LIT).apply { setPadding(dp(12), 0, dp(12), 0) })
            addView(minute)
        }
    }

    private fun iconRow(icon: MeterIcon): View {
        val modes = listOf(IconMode.AUTO to "Auto", IconMode.ON to "On", IconMode.BLINK to "Blink", IconMode.OFF to "Off")
        val choice = Choice(modes, icon.label) { change(settings.copy(icons = settings.icons + (icon to it))) }
        choice.select(settings.icons[icon] ?: IconMode.AUTO)
        val picture = ImageView(this).apply {
            setImageResource(icon.picture)
            setColorFilter(Palette.LIT)
        }
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
            addView(picture, LinearLayout.LayoutParams(dp(24), dp(24)))
            addView(space(12))
            addView(choice.view, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
    }

    /** One row of options, with one of them selected. */
    private inner class Choice<T>(options: List<Pair<T, String>>, group: String? = null, onPick: (T) -> Unit) {
        private val buttons: Map<T, TextView> = options.associate { (value, name) ->
            value to text(name, 14f, Palette.LIT).apply {
                gravity = Gravity.CENTER
                minHeight = dp(48)
                contentDescription = listOfNotNull(group, name).joinToString(": ")
                setOnClickListener {
                    select(value)
                    onPick(value)
                }
            }
        }
        val view = LinearLayout(this@MainActivity).apply {
            background = rounded(Palette.CONTROL)
            buttons.values.forEach { addView(it, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)) }
        }

        fun select(value: T) = buttons.forEach { (option, button) ->
            val on = option == value
            if (button.isSelected == on) return@forEach
            button.isSelected = on
            button.background = if (on) rounded(Palette.LAMP) else null
            button.setTextColor(if (on) Palette.PAGE else Palette.LIT)
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(12).toFloat()
    }

    private fun column(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        views.forEach { addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
    }

    private fun space(size: Int) = Space(this).apply { minimumWidth = dp(size); minimumHeight = dp(size) }

    private fun text(content: String, size: Float, color: Int) = TextView(this).apply {
        text = content
        textSize = size
        setTextColor(color)
        setLineSpacing(0f, 1.15f)
    }

    private fun heading(content: String) = text(content, 18f, Palette.LAMP).apply {
        setPadding(0, dp(32), 0, dp(12))
        isAccessibilityHeading = true
    }

    private fun button(name: String, onClick: () -> Unit) = Button(this).apply {
        text = name
        isAllCaps = false
        textSize = 16f
        setTextColor(Palette.LIT)
        background = rounded(Palette.CONTROL)
        stateListAnimator = null
        minHeight = dp(52)
        setOnClickListener { onClick() }
    }

    // endregion
    // region Actions

    private fun onConnect() {
        when {
            scanning -> stopScan()
            store.bike == null -> startScan()
            Dash.state == null || Dash.state == MeterLink.State.FAILED -> RideService.start(this)
            else -> RideService.stop(this)
        }
        render()
    }

    private fun hasPermissions() = permissions().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun permissions() = listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)

    private fun startScan() {
        if (!hasPermissions()) {
            val notifications = if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()
            return requestPermissions((permissions() + notifications).toTypedArray(), 1)
        }
        scan()
    }

    override fun onRequestPermissionsResult(request: Int, permissions: Array<out String>, results: IntArray) {
        if (hasPermissions()) scan() else detail.text = "Allow Nearby devices to find the bike."
    }

    @SuppressLint("MissingPermission") // startScan checks first.
    private fun scan() {
        val adapter = getSystemService(BluetoothManager::class.java).adapter
        val scanner = adapter?.bluetoothLeScanner
        if (scanner == null) {
            Dash.problem = "Turn Bluetooth on."
            return render()
        }
        Dash.problem = null
        found.removeAllViews()
        adapter.bondedDevices.filter { Meter.isMeter(it.name) }.forEach { offer(it, it.name) }
        scanner.startScan(scanCallback)
        scanning = true
        main.postDelayed(stopScanning, 30_000)
        render()
    }

    private val stopScanning = Runnable { stopScan() }

    @SuppressLint("MissingPermission") // Only set after startScan checked.
    private fun stopScan() {
        if (!scanning) return
        scanning = false
        main.removeCallbacks(stopScanning)
        getSystemService(BluetoothManager::class.java).adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        if (found.childCount == 0) Dash.problem = "No meter found. Check that its Bluetooth icon flashes."
        render()
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(type: Int, result: ScanResult) {
            val name = result.scanRecord?.deviceName
            if (Meter.isMeter(name)) offer(result.device, name)
        }
    }

    private fun offer(device: BluetoothDevice, name: String?) {
        if (found.findViewWithTag<View>(device.address) != null) return
        val button = button(Meter.cleanName(name) ?: "Honda meter") {
            store.bike = device.address
            stopScan()
            found.removeAllViews()
            RideService.start(this)
        }
        button.tag = device.address
        found.addView(space(8))
        found.addView(button)
    }

    private fun watchesNotifications() =
        SystemSettings.Secure.getString(contentResolver, "enabled_notification_listeners").orEmpty()
            .contains(ComponentName(this, NotificationWatcher::class.java).flattenToString())

    private fun openNotificationAccess() = startActivity(Intent(SystemSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS))

    private fun shareLog() {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Dash.log.joinToString("\n"))
        startActivity(Intent.createChooser(send, null))
    }

    // endregion
}
