package io.github.oohsai.cb350link

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.util.UUID

/**
 * One meter: reads its buttons, sets its icons, and serves the time that its clock shows.
 * All state is on the main thread. The caller holds BLUETOOTH_CONNECT.
 */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION") // The replacements need Android 13, and the app supports Android 12.
class MeterLink(
    private val context: Context,
    private val device: BluetoothDevice,
    /** A paired meter subscribes once and expects the phone to remember it, also after a restart. */
    private var clockSubscribed: Boolean,
    private val listener: Listener,
) {
    enum class State { WAITING, PAIRING, SETTING_UP, READY, FAILED }

    interface Listener {
        fun onState(state: State, problem: String?)
        fun onButton(button: MeterButton)

        /** The meter asked for clock changes, so new digits reach it at once. */
        fun onClockFollowed(following: Boolean)
        fun note(text: String)
    }

    private val main = Handler(Looper.getMainLooper())
    private val bluetooth = context.getSystemService(BluetoothManager::class.java)
    private var state = State.WAITING
    private var closed = false

    private var gatt: BluetoothGatt? = null
    private val characteristics = mutableMapOf<UUID, BluetoothGattCharacteristic>()
    private var registration = Registration()
    private var requestId = 0
    private var phoneMode = false

    private var server: BluetoothGattServer? = null
    private var shown: Shown? = null
    private var sentDigits: Digits? = null
    private var sentDigitsAt = 0L
    private var sentIcons: Set<MeterIcon>? = null

    // region Lifecycle

    /** The time service must exist before the meter connects, because the meter reads it at once. */
    fun start() {
        context.registerReceiver(bondReceiver, IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED))
        val time = BluetoothGattService(Meter.TIME_SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        val current = BluetoothGattCharacteristic(
            Meter.CURRENT_TIME,
            BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_READ,
        )
        current.addDescriptor(
            BluetoothGattDescriptor(
                Meter.NOTIFY_CONFIG,
                BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE,
            ),
        )
        time.addCharacteristic(current)
        time.addCharacteristic(
            BluetoothGattCharacteristic(
                Meter.LOCAL_TIME_INFO,
                BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ,
            ),
        )
        server = bluetooth.openGattServer(context, serverCallback)
        if (server?.addService(time) != true) fail("The phone could not offer its clock to the meter.")
    }

    /** Gives the meter its real time back before it lets go. */
    fun stop() {
        if (closed) return
        if (state == State.READY) {
            show(Shown(LocalDateTime.now(), realTime = true, emptySet()))
            main.postDelayed(::close, 500)
        } else {
            close()
        }
    }

    fun close() {
        if (closed) return
        closed = true
        main.removeCallbacksAndMessages(null)
        context.unregisterReceiver(bondReceiver)
        gatt?.disconnect()
        gatt?.close()
        server?.close()
    }

    private fun pairThenConnect() {
        if (device.bondState == BluetoothDevice.BOND_BONDED) return connect()
        clockSubscribed = false
        listener.onClockFollowed(false)
        moveTo(State.PAIRING)
        if (device.bondState != BluetoothDevice.BOND_BONDING && !device.createBond()) fail(PAIRING_FAILED)
    }

    private val bondReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val changed = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
            if (changed != device || state != State.PAIRING) return
            when (intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)) {
                BluetoothDevice.BOND_BONDED -> connect()
                BluetoothDevice.BOND_NONE -> fail(PAIRING_FAILED)
            }
        }
    }

    /** autoConnect never times out: Android completes it when the ignition comes on. */
    private fun connect() {
        moveTo(State.WAITING)
        gatt = device.connectGatt(
            context, true, gattCallback, BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, main,
        )
    }

    private fun moveTo(next: State, problem: String? = null) {
        if (closed) return
        state = next
        listener.note(problem ?: next.name)
        listener.onState(next, problem)
    }

    private fun fail(problem: String) {
        main.removeCallbacksAndMessages(SESSION)
        moveTo(State.FAILED, problem)
    }

    // endregion
    // region What the meter shows

    /** Sends only what changed. Call it every second. */
    fun show(next: Shown) {
        shown = next
        if (state != State.READY) return
        if (next.icons != sentIcons) {
            sentIcons = next.icons
            write(Meter.DATA_CONTROL, Meter.showIcons(next.icons, nextId()))
        }
        // The meter's clock runs by itself, so digits that must stand still are sent again before the minute ends.
        val now = SystemClock.elapsedRealtime()
        if (next.digits != sentDigits || (!next.realTime && now - sentDigitsAt >= 20_000)) {
            sentDigits = next.digits
            sentDigitsAt = now
            notifyClock(next.time)
        }
    }

    private fun notifyClock(time: LocalDateTime) {
        if (!clockSubscribed) return
        val current = server?.getService(Meter.TIME_SERVICE)?.getCharacteristic(Meter.CURRENT_TIME) ?: return
        current.value = Meter.currentTime(time)
        if (server?.notifyCharacteristicChanged(device, current, false) != true) sentDigits = null
    }

    private val serverCallback = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            main.post {
                if (closed) return@post
                if (status == BluetoothGatt.GATT_SUCCESS) pairThenConnect() else fail("The phone could not offer its clock to the meter.")
            }
        }

        override fun onCharacteristicReadRequest(
            from: BluetoothDevice, request: Int, offset: Int, characteristic: BluetoothGattCharacteristic,
        ) {
            main.post {
                val isMeter = from.address == device.address
                // Another device, such as a watch, must always get the real time.
                val override = shown?.takeIf { isMeter && !it.realTime }?.time
                val value = when (characteristic.uuid) {
                    Meter.CURRENT_TIME -> Meter.currentTime(override ?: LocalDateTime.now())
                    else -> Meter.localTimeInfo(OffsetDateTime.now().offset)
                }
                if (offset > value.size) return@post reply(from, request, BluetoothGatt.GATT_INVALID_OFFSET, offset)
                reply(from, request, BluetoothGatt.GATT_SUCCESS, offset, value.copyOfRange(offset, value.size))
                if (isMeter && characteristic.uuid == Meter.CURRENT_TIME) {
                    listener.note("The meter read the clock: ${value.hex()}")
                }
            }
        }

        override fun onDescriptorReadRequest(from: BluetoothDevice, request: Int, offset: Int, descriptor: BluetoothGattDescriptor) {
            main.post {
                val on = clockSubscribed && from.address == device.address
                reply(from, request, BluetoothGatt.GATT_SUCCESS, offset, byteArrayOf(if (on) 1 else 0, 0))
            }
        }

        override fun onDescriptorWriteRequest(
            from: BluetoothDevice, request: Int, descriptor: BluetoothGattDescriptor,
            prepared: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray,
        ) {
            main.post {
                if (responseNeeded) reply(from, request, BluetoothGatt.GATT_SUCCESS, offset, value)
                if (from.address != device.address) return@post
                clockSubscribed = value.firstOrNull() == 1.toByte()
                sentDigits = null
                listener.note("The meter ${if (clockSubscribed) "follows" else "stopped following"} clock changes")
                listener.onClockFollowed(clockSubscribed)
            }
        }
    }

    private fun reply(to: BluetoothDevice, request: Int, status: Int, offset: Int, value: ByteArray? = null) {
        if (!closed) server?.sendResponse(to, request, status, offset, value)
    }

    // endregion
    // region Setup and buttons

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(from: BluetoothGatt, status: Int, newState: Int) {
            if (from != gatt || closed) return
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                moveTo(State.SETTING_UP)
                from.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                listener.note("Disconnected (status $status)")
                resetSession()
                from.close()
                gatt = null
                moveTo(State.WAITING)
                main.postDelayed(::pairThenConnect, SESSION, 1000)
            }
        }

        override fun onServicesDiscovered(from: BluetoothGatt, status: Int) {
            if (from != gatt || closed) return
            // Only these three are ever used, so the app cannot write to the firmware-update service.
            for ((service, id) in listOf(
                Meter.ASSIGNMENT_SERVICE to Meter.ASSIGNMENT_CONTROL,
                Meter.DATA_SERVICE to Meter.DATA_CONTROL,
                Meter.DATA_SERVICE to Meter.BUTTONS,
            )) {
                characteristics[id] = from.getService(service)?.getCharacteristic(id)
                    ?: return fail("This device is not a RoadSync meter.")
            }
            characteristics.values.forEach(::subscribe)
            registerNext()
        }

        override fun onDescriptorWrite(from: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (from != gatt || closed) return
            if (status == BluetoothGatt.GATT_SUCCESS) finishOperation() else fail("$PAIRING_FAILED (status $status)")
        }

        override fun onCharacteristicWrite(from: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            if (from != gatt || closed) return
            if (status != BluetoothGatt.GATT_SUCCESS) listener.note("Write failed (status $status)")
            finishOperation()
        }

        @Deprecated("Needed below Android 13")
        override fun onCharacteristicChanged(from: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (from == gatt && !closed) received(characteristic.uuid, characteristic.value ?: return)
        }
    }

    private fun resetSession() {
        main.removeCallbacksAndMessages(SESSION)
        main.removeCallbacks(operationTimeout)
        operations.clear()
        busy = false
        characteristics.clear()
        registration = Registration()
        phoneMode = false
        sentIcons = null
        sentDigits = null
    }

    private fun registerNext(attempt: Int = 1) {
        val frame = registration.current ?: return
        if (attempt > 3) return fail("The meter did not answer. Turn the ignition off and on.")
        write(Meter.ASSIGNMENT_CONTROL, frame)
        main.postDelayed({ registerNext(attempt + 1) }, SESSION, 3000)
    }

    private fun received(from: UUID, bytes: ByteArray) {
        listener.note("← ${bytes.hex()}")
        when (from) {
            Meter.ASSIGNMENT_CONTROL -> when (val step = registration.receive(bytes)) {
                Registration.Step.Next -> {
                    main.removeCallbacksAndMessages(SESSION)
                    registerNext()
                }
                Registration.Step.Finished -> {
                    main.removeCallbacksAndMessages(SESSION)
                    write(Meter.ASSIGNMENT_CONTROL, Registration.END)
                    moveTo(State.READY)
                    requestPhoneMode()
                }
                is Registration.Step.Rejected -> fail("The meter refused a button (status ${step.status}).")
                Registration.Step.Ignored -> Unit
            }
            Meter.DATA_CONTROL -> {
                // Receipt: command, request ID, status. 1 = OK.
                if (bytes.size >= 3 && bytes[0] == 3.toByte() && bytes[2] != 1.toByte()) listener.note("The meter refused the icons")
            }
            Meter.BUTTONS -> {
                val button = MeterButton.of(bytes.firstOrNull()?.toInt() ?: return) ?: return
                if (button == MeterButton.PHONE_MODE_ON) phoneMode = true
                if (button == MeterButton.PHONE_MODE_OFF) phoneMode = false
                listener.onButton(button)
            }
        }
    }

    /** The meter only forwards the buttons in phone mode. */
    private fun requestPhoneMode(attempt: Int = 1) {
        if (phoneMode || state != State.READY || attempt > 3) return
        write(Meter.DATA_CONTROL, Meter.phoneModeRequest(nextId()))
        main.postDelayed({ requestPhoneMode(attempt + 1) }, SESSION, 5000)
    }

    private fun nextId(): Int {
        requestId = (requestId + 1) and 0xFF
        return requestId
    }

    // endregion
    // region Operation queue: Android accepts one GATT operation at a time

    private val operations = ArrayDeque<(BluetoothGatt) -> Boolean>()
    private var busy = false
    private val operationTimeout = Runnable {
        listener.note("Bluetooth operation timed out")
        finishOperation()
    }

    private fun subscribe(characteristic: BluetoothGattCharacteristic) = enqueue { gatt ->
        gatt.setCharacteristicNotification(characteristic, true)
        val config = characteristic.getDescriptor(Meter.NOTIFY_CONFIG)
        config != null && config.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) && gatt.writeDescriptor(config)
    }

    private fun write(to: UUID, bytes: ByteArray) = enqueue { gatt ->
        val characteristic = characteristics[to] ?: return@enqueue false
        listener.note("→ ${bytes.hex()}")
        characteristic.value = bytes
        gatt.writeCharacteristic(characteristic)
    }

    private fun enqueue(operation: (BluetoothGatt) -> Boolean) {
        operations.addLast(operation)
        runNextOperation()
    }

    private fun runNextOperation() {
        while (!busy) {
            val gatt = gatt ?: return
            val operation = operations.removeFirstOrNull() ?: return
            busy = operation(gatt)
            if (busy) main.postDelayed(operationTimeout, 5000) else listener.note("Bluetooth operation refused")
        }
    }

    private fun finishOperation() {
        main.removeCallbacks(operationTimeout)
        busy = false
        runNextOperation()
    }

    // endregion

    private companion object {
        /** Marks delayed work that must not outlive the connection. */
        val SESSION = Any()
        const val PAIRING_FAILED =
            "Pairing failed. Remove HONDA BTU in the phone's Bluetooth settings, reset Bluetooth on the meter, then try again."
    }
}
