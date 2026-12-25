import CoreBluetooth

/// The parts of Honda's meter protocol that the CB350 needs. See docs/PROTOCOL.md.
enum Meter {
    static let vehicleInfoService = CBUUID(string: "4D87B1EA-528B-4798-B002-E2E1442A2E86")
    static let vehicleInfo: [CBUUID: String] = [
        CBUUID(string: "0AD39E0B-B78D-4252-9917-1AA31A915DA7"): "display capability",
        CBUUID(string: "DDD14E97-636D-4338-A798-94CF7CE13667"): "switch type",
        CBUUID(string: "5074E0E8-006F-41AC-AA0F-DE6E4649A830"): "series code",
    ]

    static let assignmentService = CBUUID(string: "F0746E98-61D6-4570-BE7E-7635C65C21CB")
    static let assignmentControl = CBUUID(string: "4F5FBE6B-474B-4820-833F-95BFBF525D9F")

    static let dataService = CBUUID(string: "8536E103-6771-4D4B-9702-287CB5E1340F")
    static let dataControl = CBUUID(string: "D2E23443-F1AD-4293-A70B-A9FD163F7B00")
    static let buttons = CBUUID(string: "6C060578-D1D9-460A-B86F-EB97F01B2227")

    /// Discovery is limited to these, so the app never even sees the firmware-update service.
    static let services = [vehicleInfoService, assignmentService, dataService]
    static let subscriptions: Set<CBUUID> = [assignmentControl, dataControl, buttons]

    static func phoneModeRequest(id: UInt8) -> [UInt8] { [0x0A, id] }

    /// Shows exactly these icons and turns the others off.
    static func showIcons(_ icons: Set<MeterIcon>, id: UInt8) -> [UInt8] {
        [0x03, id, 0, icons.reduce(0) { $0 | $1.rawValue }]
    }

    /// The CB350 pads its advertised name with NUL characters.
    static func cleanName(_ name: String?) -> String? {
        guard let name else { return nil }
        let printable = name.unicodeScalars.prefix { $0.value >= 0x20 && $0.value < 0x7F }
        let cleaned = String(String.UnicodeScalarView(printable)).trimmingCharacters(in: .whitespaces)
        return cleaned.isEmpty ? nil : cleaned
    }

    static func isMeter(name: String?, services: [CBUUID]) -> Bool {
        services.contains(vehicleInfoService) || (name?.uppercased().hasPrefix("HONDA BTU") ?? false)
    }
}

/// The icons the phone can turn on. The CB350's LCD has fixed segments, so it can't show anything else.
enum MeterIcon: UInt8, CaseIterable {
    case phone = 0x01, navigation = 0x02, music = 0x04, message = 0x08, mute = 0x10, noNetwork = 0x20
}

/// One byte per press. The meter itself tells a press from a hold.
enum HandlebarButton: UInt8 {
    case up = 1, down, left, right
    case holdDown = 7, holdLeft
    case phoneModeOn, phoneModeOff

    var command: MediaCommand? {
        switch self {
        case .up: return .previous
        case .down: return .next
        case .left, .right: return .togglePlayPause
        case .holdDown: return .pause
        case .holdLeft, .phoneModeOn, .phoneModeOff: return nil
        }
    }
}

/// Registers the button functions, one frame at a time. The meter forgets them at ignition-off.
struct ButtonRegistration {
    enum Step: Equatable {
        case send([UInt8])
        case finished
        case rejected(status: UInt8)
        case ignored
    }

    static let endFrame: [UInt8] = [0x03]

    static let frames: [[UInt8]] = {
        // Volume up/down go out as keyboard usages 0x80/0x81, everything else as a notification (0x02).
        let functions: [[UInt8]] = [[5, 1, 7, 0x80, 0], [6, 1, 7, 0x81, 0]]
            + [1, 2, 3, 4, 7, 8, 9, 10].map { [$0, 2] }
        return functions.enumerated().map { index, function in [0x01, UInt8(index + 1), 0] + function }
    }()

    private var remaining = frames[...]
    var current: [UInt8]? { remaining.first }

    /// Result: [command, request ID low, request ID high, status]. 1 = OK, 13 = already registered.
    mutating func receive(_ result: [UInt8]) -> Step {
        guard let sent = current, result.count >= 4, result != sent, result[..<3] == sent[..<3] else { return .ignored }
        guard result[3] == 1 || result[3] == 13 else { return .rejected(status: result[3]) }
        remaining.removeFirst()
        return current.map(Step.send) ?? .finished
    }
}

extension Sequence where Element == UInt8 {
    var hex: String { map { String(format: "%02X", $0) }.joined(separator: " ") }
}
