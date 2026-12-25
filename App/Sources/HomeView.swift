import SwiftUI

extension Color {
    static let lamp = Color(red: 1, green: 0.87, blue: 0.62)
}

struct Status: Equatable {
    enum Lamp { case off, dim, on }
    let title: String
    let detail: String
    let lamp: Lamp

    init(_ phase: MeterLink.Phase, phoneMode: Bool) {
        switch phase {
        case .bluetoothOff(let message): (title, detail, lamp) = ("No Bluetooth", message, .off)
        case .noBike: (title, detail, lamp) = ("No bike yet", "Pair your CB350 to start.", .off)
        case .scanning: (title, detail, lamp) = ("Looking for your bike", "Keep the phone near the meter.", .dim)
        case .waiting: (title, detail, lamp) = ("Waiting for ignition", "Turn the key. The app connects by itself.", .off)
        case .settingUp: (title, detail, lamp) = ("Connecting", "Setting up the handlebar buttons.", .dim)
        case .ready where phoneMode: (title, detail, lamp) = ("Ready to ride", "The left switch controls your music.", .on)
        case .ready: (title, detail, lamp) = ("Connected", "The meter has the buttons. Hold left to send them to the phone.", .dim)
        case .failed(let message): (title, detail, lamp) = ("Not connected", message, .off)
        }
    }
}

struct HomeView<Action: View>: View {
    let status: Status
    let lastPress: ButtonPress?
    let press: (HandlebarButton) -> Void
    @ViewBuilder let action: Action

    var body: some View {
        ScrollView {
            VStack(spacing: 28) {
                Headlight(lamp: status.lamp)
                    .frame(width: 210, height: 210)
                    .padding(.top, 12)
                VStack(spacing: 6) {
                    Text(status.title).font(.title.bold())
                    Text(status.detail).foregroundStyle(.secondary)
                }
                .multilineTextAlignment(.center)
                action
                    .buttonStyle(.borderedProminent)
                    .foregroundStyle(.black)
                SwitchPad(lastPress: lastPress, press: press)
                Text("Tap a key to test it with your music app.")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
            .frame(maxWidth: .infinity)
            .padding(20)
        }
        .background(Color(red: 0.06, green: 0.065, blue: 0.07))
    }
}

/// The CB350's round headlight. It is lit when the buttons control the phone.
private struct Headlight: View {
    let lamp: Status.Lamp

    private var glow: Double {
        switch lamp {
        case .off: return 0
        case .dim: return 0.35
        case .on: return 1
        }
    }

    var body: some View {
        ZStack {
            Circle()
                .fill(AngularGradient(colors: [.white, .gray, .white, Color(white: 0.3), .white, .gray, .white], center: .center))
            Circle().fill(Color(white: 0.08)).padding(9)
            Circle()
                .fill(RadialGradient(colors: [.white, .lamp, .lamp.opacity(0.45)], center: .center, startRadius: 4, endRadius: 95))
                .opacity(glow)
                .padding(15)
            Circle().stroke(Color(white: 0.5).opacity(0.6), lineWidth: 2).padding(34)
            Circle().stroke(Color(white: 0.5).opacity(0.6), lineWidth: 2).padding(72)
        }
        .shadow(color: .lamp.opacity(glow * 0.6), radius: 45)
        .animation(.easeOut(duration: 0.5), value: lamp)
        .accessibilityHidden(true)
    }
}

/// The left switch, laid out as it is on the bike.
private struct SwitchPad: View {
    let lastPress: ButtonPress?
    let press: (HandlebarButton) -> Void

    var body: some View {
        VStack(spacing: 10) {
            key(.up, "Up", "Previous", "backward.end.fill")
            HStack(spacing: 10) {
                key(.left, "Left", "Play / pause", "playpause.fill")
                key(.right, "Right", "Play / pause", "playpause.fill")
            }
            key(.down, "Down", "Next", "forward.end.fill")
            key(.holdDown, "Hold down", "Pause", "pause.fill")
        }
    }

    private func key(_ button: HandlebarButton, _ name: String, _ action: String, _ symbol: String) -> some View {
        Button { press(button) } label: {
            HStack(spacing: 12) {
                Image(systemName: symbol).frame(width: 24)
                VStack(alignment: .leading, spacing: 2) {
                    Text(name).font(.caption).opacity(0.7)
                    Text(action).font(.subheadline.weight(.semibold))
                }
            }
            .padding(.leading, 18)
            .frame(width: 155, height: 60, alignment: .leading)
        }
        .buttonStyle(KeyStyle(press: lastPress?.button == button ? lastPress : nil))
        .accessibilityLabel("\(name): \(action)")
    }
}

/// Lights up for a moment after each press, from the bike or from the screen.
private struct KeyStyle: ButtonStyle {
    let press: ButtonPress?
    @State private var lit = false

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .foregroundStyle(lit ? .black : .white)
            .background(lit ? Color.lamp : Color(white: 0.15), in: RoundedRectangle(cornerRadius: 14))
            .task(id: press?.id) {
                guard press != nil else { lit = false; return }
                lit = true
                try? await Task.sleep(for: .milliseconds(600))
                withAnimation(.easeOut(duration: 0.4)) { lit = false }
            }
    }
}
