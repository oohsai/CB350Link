import SwiftUI

struct IconsView: View {
    @EnvironmentObject private var link: MeterLink

    private let rows: [(icon: MeterIcon, name: String, symbol: String)] = [
        (.phone, "Phone", "phone.fill"),
        (.navigation, "Navigation", "location.fill"),
        (.music, "Music", "music.note"),
        (.message, "Message", "envelope.fill"),
        (.mute, "Mute", "speaker.slash.fill"),
        (.noNetwork, "No network", "antenna.radiowaves.left.and.right.slash"),
    ]

    private var result: String {
        switch link.iconResult {
        case .notSent where link.phase == .ready: return "Turn an icon on to show it on the meter."
        case .notSent: return "The app sends your choice when the bike connects."
        case .sent: return "Sent. The meter has not answered yet."
        case .accepted: return "The meter accepted the icons."
        case .refused(let status): return "The meter refused the icons (status \(status))."
        }
    }

    var body: some View {
        List {
            Section {
                ForEach(rows, id: \.icon) { row in
                    Toggle(isOn: Binding { link.icons.contains(row.icon) } set: { link.setIcon(row.icon, on: $0) }) {
                        Label(row.name, systemImage: row.symbol)
                    }
                }
            } footer: {
                Text(result)
            }
            Section {
                Text("The CB350 meter has fixed segments. A phone can change these icons, but not add text or pictures.")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
        }
        .navigationTitle("Meter icons")
    }
}
