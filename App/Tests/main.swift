import CoreBluetooth
import Foundation

var failures = 0
func check(_ ok: Bool, _ name: String) {
    print(ok ? "PASS" : "FAIL", name)
    if !ok { failures += 1 }
}

// Frames registered on the CB350, in RoadSync's order.
check(ButtonRegistration.frames.map(\.hex) == [
    "01 01 00 05 01 07 80 00",
    "01 02 00 06 01 07 81 00",
    "01 03 00 01 02",
    "01 04 00 02 02",
    "01 05 00 03 02",
    "01 06 00 04 02",
    "01 07 00 07 02",
    "01 08 00 08 02",
    "01 09 00 09 02",
    "01 0A 00 0A 02",
], "ten button frames, no colours")

// A meter that accepts everything, with one frame already registered.
var registration = ButtonRegistration()
var sent: [[UInt8]] = []
var step = registration.current.map(ButtonRegistration.Step.send) ?? .ignored
while case .send(let frame) = step {
    sent.append(frame)
    step = registration.receive(Array(frame[..<3]) + [sent.count == 4 ? 13 : 1])
}
check(step == .finished && sent == ButtonRegistration.frames, "registration runs to the end")
check(registration.receive([1, 10, 0, 1]) == .ignored, "late results are ignored")

registration = ButtonRegistration()
check(registration.receive(registration.current!) == .ignored, "echo of the frame is ignored")
check(registration.receive([1, 9, 0, 1]) == .ignored, "result for another request is ignored")
check(registration.receive([1, 1]) == .ignored, "short result is ignored")
check(registration.receive([1, 1, 0, 12, 3]) == .rejected(status: 12), "refusal is reported")
check(registration.current == ButtonRegistration.frames[0], "refusal does not advance")

// Codes recorded on a CB350RS.
let codes: [(UInt8, HandlebarButton, MediaCommand?)] = [
    (1, .up, .previous), (2, .down, .next), (3, .left, .togglePlayPause), (4, .right, .togglePlayPause),
    (7, .holdDown, .pause), (8, .holdLeft, nil), (9, .phoneModeOn, nil), (10, .phoneModeOff, nil),
]
for (byte, button, command) in codes {
    check(HandlebarButton(rawValue: byte) == button && button.command == command, "button \(byte) = \(button)")
}
check([0, 5, 6, 11].allSatisfy { HandlebarButton(rawValue: $0) == nil }, "other codes are not buttons")

check(Meter.phoneModeRequest(id: 7) == [0x0A, 7], "phone mode request")
check(Meter.showIcons([.music, .navigation], id: 5) == [3, 5, 0, 0x06], "music and navigation icons")
check(Meter.showIcons(Set(MeterIcon.allCases), id: 1) == [3, 1, 0, 0x3F], "all icons")
check(Meter.showIcons([], id: 2) == [3, 2, 0, 0], "all icons off")
check(Meter.cleanName("HONDA BTU 2040\0\0") == "HONDA BTU 2040", "NUL padding removed from the name")
check(Meter.cleanName("\0") == nil && Meter.cleanName(nil) == nil, "empty name")
check(Meter.isMeter(name: "HONDA BTU 2040\0\0", services: []), "meter found by name")
check(Meter.isMeter(name: nil, services: [Meter.vehicleInfoService]), "meter found by service")
check(!Meter.isMeter(name: "Honda Civic", services: []), "other Honda devices are not meters")
check(!Meter.services.contains(CBUUID(string: "0EA1BD92-5C48-41AD-9B8F-70DA1BD08F35")), "firmware service is never discovered")

exit(failures == 0 ? 0 : 1)
