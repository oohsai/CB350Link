import CoreBluetooth
import UIKit

struct FoundBike: Identifiable {
    let peripheral: CBPeripheral
    let name: String
    var id: UUID { peripheral.identifier }
}

struct ButtonPress: Equatable {
    let id = UUID()
    let button: HandlebarButton
}

/// Connects to the CB350's meter, registers the buttons and turns presses into media commands.
/// Everything is driven by Bluetooth events, because those are what wake the app in the background.
@MainActor
final class MeterLink: NSObject, ObservableObject {
    enum Phase: Equatable {
        case bluetoothOff(String)
        case noBike
        case scanning
        case waiting
        case settingUp
        case ready
        case failed(String)
    }

    enum IconResult: Equatable {
        case notSent, sent, accepted
        case refused(status: UInt8)
    }

    @Published private(set) var phase: Phase = .noBike
    @Published private(set) var phoneMode = false
    @Published private(set) var icons: Set<MeterIcon> = []
    @Published private(set) var iconResult: IconResult = .notSent
    @Published private(set) var found: [FoundBike] = []
    @Published private(set) var lastPress: ButtonPress?
    @Published private(set) var log: [String] = []

    private var central: CBCentralManager!
    private var peripheral: CBPeripheral?
    private var characteristics: [CBUUID: CBCharacteristic] = [:]
    private var undiscoveredServices = 0
    private var pendingSubscriptions: Set<CBUUID> = []
    private var registration = ButtonRegistration()
    private var requestID: UInt8 = 0
    private var iconRequestID: UInt8?
    private var retry: Task<Void, Never>?
    private var backgroundTask: UIBackgroundTaskIdentifier = .invalid

    private static let bikeKey = "bike"

    override init() {
        super.init()
        central = CBCentralManager(delegate: self, queue: .main,
                                   options: [CBCentralManagerOptionRestoreIdentifierKey: "cb350link.central"])
    }

    // MARK: Rider actions

    func startScan() {
        guard central.state == .poweredOn else { return }
        dropConnection()
        found = []
        phase = .scanning
        note("Scanning")
        // iOS may already hold the link to a paired meter, which then doesn't advertise.
        for peripheral in central.retrieveConnectedPeripherals(withServices: [Meter.vehicleInfoService]) {
            add(peripheral, name: peripheral.name)
        }
        central.scanForPeripherals(withServices: nil)
    }

    func stopScan() {
        guard phase == .scanning else { return }
        central.stopScan()
        connectToSavedBike()
    }

    func connect(_ bike: FoundBike) {
        central.stopScan()
        connect(bike.peripheral)
    }

    func tryAgain() {
        guard let peripheral else { return connectToSavedBike() }
        dropConnection()
        connect(peripheral)
    }

    func forgetBike() {
        dropConnection()
        UserDefaults.standard.removeObject(forKey: Self.bikeKey)
        phase = .noBike
        note("Bike forgotten")
    }

    func perform(_ button: HandlebarButton) {
        lastPress = ButtonPress(button: button)
        guard let command = button.command else { return }
        note("\(command): \(MediaControl.send(command) ? "sent" : "refused by iOS")")
    }

    func setIcon(_ icon: MeterIcon, on: Bool) {
        if on { icons.insert(icon) } else { icons.remove(icon) }
        sendIcons()
    }

    private func sendIcons() {
        guard phase == .ready, let control = characteristics[Meter.dataControl] else { return }
        requestID &+= 1
        iconRequestID = requestID
        iconResult = .sent
        write(Meter.showIcons(icons, id: requestID), to: control)
    }

    /// The meter only forwards the buttons in phone mode. Asks again if it doesn't answer.
    func requestPhoneMode() {
        guard phase == .ready, !phoneMode, let control = characteristics[Meter.dataControl] else { return }
        extendBackgroundTime()
        startRetrying(every: 5, attempts: 3) { [weak self] in
            guard let self else { return }
            requestID &+= 1
            write(Meter.phoneModeRequest(id: requestID), to: control)
        } onGiveUp: { [weak self] in
            self?.note("The meter did not switch to phone mode")
            self?.endBackgroundTime()
        }
    }

    // MARK: Connection

    private func connectToSavedBike() {
        guard let saved = UserDefaults.standard.string(forKey: Self.bikeKey).flatMap(UUID.init),
              let peripheral = central.retrievePeripherals(withIdentifiers: [saved]).first
        else { phase = .noBike; return }
        connect(peripheral)
    }

    /// The request never expires: iOS completes it when the ignition comes on.
    private func connect(_ peripheral: CBPeripheral) {
        self.peripheral = peripheral
        peripheral.delegate = self
        phase = .waiting
        central.connect(peripheral)
        note("Waiting for \(Meter.cleanName(peripheral.name) ?? "the bike")")
    }

    private func dropConnection() {
        resetSession()
        if let peripheral { central.cancelPeripheralConnection(peripheral) }
        peripheral = nil
    }

    private func resetSession() {
        retry?.cancel()
        characteristics = [:]
        phoneMode = false
        iconRequestID = nil
        iconResult = .notSent
        endBackgroundTime()
    }

    private func setUp(_ peripheral: CBPeripheral) {
        resetSession()
        extendBackgroundTime()
        phase = .settingUp
        pendingSubscriptions = Meter.subscriptions
        registration = ButtonRegistration()
        peripheral.discoverServices(Meter.services)
    }

    private func subscribe(_ peripheral: CBPeripheral) {
        guard Meter.subscriptions.allSatisfy({ characteristics[$0] != nil }) else {
            return fail("This device is not a RoadSync meter.")
        }
        for uuid in Meter.vehicleInfo.keys {
            if let characteristic = characteristics[uuid] { peripheral.readValue(for: characteristic) }
        }
        for uuid in Meter.subscriptions { peripheral.setNotifyValue(true, for: characteristics[uuid]!) }
    }

    private func register(_ frame: [UInt8]) {
        guard let control = characteristics[Meter.assignmentControl] else { return }
        startRetrying(every: 3, attempts: 3) { [weak self] in
            self?.write(frame, to: control)
        } onGiveUp: { [weak self] in
            self?.fail("The meter did not answer. Turn the ignition off and on.")
        }
    }

    private func finishRegistration() {
        guard let peripheral, let control = characteristics[Meter.assignmentControl] else { return }
        retry?.cancel()
        write(ButtonRegistration.endFrame, to: control)
        UserDefaults.standard.set(peripheral.identifier.uuidString, forKey: Self.bikeKey)
        phase = .ready
        note("Buttons registered")
        if !icons.isEmpty { sendIcons() }
        if phoneMode { finishSetup() } else { requestPhoneMode() }
    }

    private func finishSetup() {
        retry?.cancel()
        endBackgroundTime()
    }

    private func fail(_ message: String) {
        finishSetup()
        phase = .failed(message)
        note("Failed: \(message)")
    }

    private func write(_ bytes: [UInt8], to characteristic: CBCharacteristic) {
        note("→ \(bytes.hex)")
        peripheral?.writeValue(Data(bytes), for: characteristic,
                               type: characteristic.properties.contains(.writeWithoutResponse) ? .withoutResponse : .withResponse)
    }

    private func startRetrying(every seconds: Int, attempts: Int,
                               _ action: @escaping @MainActor () -> Void, onGiveUp: @escaping @MainActor () -> Void) {
        retry?.cancel()
        retry = Task {
            for _ in 0..<attempts {
                action()
                try? await Task.sleep(for: .seconds(seconds))
                if Task.isCancelled { return }
            }
            onGiveUp()
        }
    }

    // MARK: Events

    private func received(_ bytes: [UInt8], from uuid: CBUUID) {
        note("← \(Meter.vehicleInfo[uuid].map { "\($0) " } ?? "")\(bytes.hex)")
        switch uuid {
        case Meter.assignmentControl where phase == .settingUp:
            switch registration.receive(bytes) {
            case .send(let frame): register(frame)
            case .finished: finishRegistration()
            case .rejected(let status): fail("The meter refused a button (status \(status)).")
            case .ignored: break
            }
        case Meter.dataControl:
            // Receipt: [command, request ID, status]. 1 = OK.
            guard bytes.count >= 3, bytes[0] == 0x03, bytes[1] == iconRequestID else { return }
            iconResult = bytes[2] == 1 ? .accepted : .refused(status: bytes[2])
        case Meter.buttons:
            guard let button = bytes.first.flatMap(HandlebarButton.init) else { return }
            switch button {
            case .phoneModeOn:
                phoneMode = true
                if phase == .ready { finishSetup() }
            case .phoneModeOff:
                phoneMode = false
            default:
                perform(button)
            }
        default:
            break
        }
    }

    private func add(_ peripheral: CBPeripheral, name: String?) {
        guard !found.contains(where: { $0.id == peripheral.identifier }) else { return }
        let name = Meter.cleanName(name) ?? "Honda meter"
        found.append(FoundBike(peripheral: peripheral, name: name))
        note("Found \(name)")
    }

    private func note(_ text: String) {
        log.append("\(Date().formatted(date: .omitted, time: .standard))  \(text)")
        if log.count > 1000 { log.removeFirst(log.count - 1000) }
    }

    // MARK: Background time

    /// Lets setup finish when iOS wakes the app with the phone locked.
    private func extendBackgroundTime() {
        guard backgroundTask == .invalid else { return }
        backgroundTask = UIApplication.shared.beginBackgroundTask { [weak self] in self?.endBackgroundTime() }
    }

    private func endBackgroundTime() {
        guard backgroundTask != .invalid else { return }
        UIApplication.shared.endBackgroundTask(backgroundTask)
        backgroundTask = .invalid
    }
}

// MARK: - CoreBluetooth (delivered on the main queue)

extension MeterLink: @preconcurrency CBCentralManagerDelegate {
    func centralManager(_ central: CBCentralManager, willRestoreState state: [String: Any]) {
        peripheral = (state[CBCentralManagerRestoredStatePeripheralsKey] as? [CBPeripheral])?.first
        peripheral?.delegate = self
    }

    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        switch central.state {
        case .poweredOn:
            guard let peripheral else { return connectToSavedBike() }
            if peripheral.state == .connected { setUp(peripheral) } else { connect(peripheral) }
        case .unauthorized:
            phase = .bluetoothOff("Allow Bluetooth for CB350Link in Settings.")
        case .unsupported:
            phase = .bluetoothOff("This device has no Bluetooth Low Energy.")
        default:
            resetSession()
            phase = .bluetoothOff("Turn Bluetooth on.")
        }
    }

    func centralManager(_ central: CBCentralManager, didDiscover peripheral: CBPeripheral,
                        advertisementData: [String: Any], rssi: NSNumber) {
        let name = advertisementData[CBAdvertisementDataLocalNameKey] as? String ?? peripheral.name
        let services = advertisementData[CBAdvertisementDataServiceUUIDsKey] as? [CBUUID] ?? []
        if Meter.isMeter(name: name, services: services) { add(peripheral, name: name) }
    }

    func centralManager(_ central: CBCentralManager, didConnect peripheral: CBPeripheral) {
        guard peripheral == self.peripheral else { return }
        note("Connected")
        setUp(peripheral)
    }

    func centralManager(_ central: CBCentralManager, didFailToConnect peripheral: CBPeripheral, error: Error?) {
        guard peripheral == self.peripheral else { return }
        fail(Self.explain(error))
    }

    func centralManager(_ central: CBCentralManager, didDisconnectPeripheral peripheral: CBPeripheral, error: Error?) {
        guard peripheral == self.peripheral else { return }
        note("Disconnected\(error.map { ": \($0.localizedDescription)" } ?? "")")
        let pairingLost = (error as? CBError)?.code == .peerRemovedPairingInformation
        resetSession()
        if pairingLost { fail(Self.explain(error)) } else { connect(peripheral) }
    }

    private static func explain(_ error: Error?) -> String {
        if (error as? CBError)?.code == .peerRemovedPairingInformation || error is CBATTError {
            return "Pairing failed. Forget HONDA BTU in Settings → Bluetooth, reset Bluetooth on the meter, then try again."
        }
        return error?.localizedDescription ?? "Connection failed."
    }
}

extension MeterLink: @preconcurrency CBPeripheralDelegate {
    func peripheral(_ peripheral: CBPeripheral, didDiscoverServices error: Error?) {
        let services = peripheral.services ?? []
        guard error == nil, !services.isEmpty else {
            return fail(error.map(Self.explain) ?? "This device is not a RoadSync meter.")
        }
        undiscoveredServices = services.count
        for service in services { peripheral.discoverCharacteristics(nil, for: service) }
    }

    func peripheral(_ peripheral: CBPeripheral, didDiscoverCharacteristicsFor service: CBService, error: Error?) {
        for characteristic in service.characteristics ?? [] { characteristics[characteristic.uuid] = characteristic }
        undiscoveredServices -= 1
        if undiscoveredServices == 0 { subscribe(peripheral) }
    }

    func peripheral(_ peripheral: CBPeripheral, didUpdateNotificationStateFor characteristic: CBCharacteristic, error: Error?) {
        if let error {
            note("Subscribe error: \(error.localizedDescription)")
            return fail(Self.explain(error))
        }
        guard pendingSubscriptions.remove(characteristic.uuid) != nil, pendingSubscriptions.isEmpty,
              let first = registration.current else { return }
        register(first)
    }

    func peripheral(_ peripheral: CBPeripheral, didUpdateValueFor characteristic: CBCharacteristic, error: Error?) {
        guard error == nil, let value = characteristic.value else { return }
        received([UInt8](value), from: characteristic.uuid)
    }
}
