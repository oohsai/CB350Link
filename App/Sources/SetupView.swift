import SwiftUI

struct SetupView: View {
    @EnvironmentObject private var link: MeterLink
    @Environment(\.dismiss) private var dismiss

    private let steps = [
        "Remove Honda RoadSync, or turn off its Bluetooth permission.",
        "In Settings → Bluetooth, forget any HONDA BTU device.",
        "Turn the ignition on. Hold both buttons on the left of the meter until the display flashes.",
        "Go to Bluetooth reset, change it to Yes, and confirm.",
        "When the Bluetooth icon flashes, tap Find my bike.",
    ]

    var body: some View {
        List {
            Section("Pair the bike") {
                ForEach(Array(steps.enumerated()), id: \.offset) { index, step in
                    Label(step, systemImage: "\(index + 1).circle")
                }
            }
            Section {
                if link.phase == .scanning {
                    HStack { ProgressView(); Text("Looking for HONDA BTU…").padding(.leading, 6) }
                } else {
                    Button("Find my bike", systemImage: "dot.radiowaves.left.and.right") { link.startScan() }
                }
                ForEach(link.found) { bike in
                    Button(bike.name, systemImage: "link") {
                        link.connect(bike)
                        dismiss()
                    }
                }
            } footer: {
                Text("Accept the pairing request if iOS shows one.")
            }
            Section("Diagnostics") {
                NavigationLink("Bluetooth log") { LogView() }
                Button("Forget this bike", role: .destructive) { link.forgetBike() }
            }
        }
        .navigationTitle("Bike setup")
        .onDisappear { link.stopScan() }
    }
}

private struct LogView: View {
    @EnvironmentObject private var link: MeterLink

    var body: some View {
        ScrollView {
            Text(link.log.joined(separator: "\n"))
                .font(.caption.monospaced())
                .textSelection(.enabled)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding()
        }
        .defaultScrollAnchor(.bottom)
        .navigationTitle("Bluetooth log")
        .toolbar { ShareLink(item: link.log.joined(separator: "\n")) }
    }
}
