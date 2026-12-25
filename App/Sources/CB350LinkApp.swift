import SwiftUI

@main
struct CB350LinkApp: App {
    @StateObject private var link = MeterLink()

    var body: some Scene {
        WindowGroup {
            NavigationStack {
                HomeView(status: Status(link.phase, phoneMode: link.phoneMode), lastPress: link.lastPress,
                         press: link.perform) {
                    switch link.phase {
                    case .noBike, .scanning:
                        NavigationLink("Set up my bike") { SetupView() }
                    case .failed:
                        Button("Try again") { link.tryAgain() }
                    case .ready where !link.phoneMode:
                        Button("Send buttons to phone") { link.requestPhoneMode() }
                    default:
                        EmptyView()
                    }
                }
                .toolbar {
                    NavigationLink { IconsView() } label: { Label("Meter icons", systemImage: "gauge.with.dots.needle.33percent") }
                    NavigationLink { SetupView() } label: { Label("Bike setup", systemImage: "wrench.adjustable") }
                }
            }
            .environmentObject(link)
            .preferredColorScheme(.dark)
            .tint(.lamp)
        }
    }
}
