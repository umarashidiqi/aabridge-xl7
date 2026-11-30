import BridgeDriveCore
import SwiftUI

struct ContentView: View {
    @ObservedObject var model: SessionModel

    var body: some View {
        NavigationStack {
            VStack(alignment: .leading, spacing: 16) {
                statusCard
                if !model.running { steps }
                Toggle("Answer as an Android phone", isOn: $model.answerAsAndroid)
                    .disabled(model.running)
                Button(action: { model.running ? model.stop() : model.start() }) {
                    Text(model.running ? "Stop" : "Start")
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 6)
                }
                .buttonStyle(.borderedProminent)
                .tint(model.running ? .red : .accentColor)
                logView
            }
            .padding()
            .navigationTitle("Bridge Drive")
            .toolbar {
                ShareLink(item: model.logURL) { Label("Share log", systemImage: "square.and.arrow.up") }
            }
        }
    }

    private var statusCard: some View {
        HStack(spacing: 12) {
            Image(systemName: icon).font(.title2)
            VStack(alignment: .leading) {
                Text(title).font(.headline)
                Text(detail).font(.subheadline).foregroundStyle(.secondary)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding()
        .background(.thinMaterial, in: RoundedRectangle(cornerRadius: 12))
    }

    private var steps: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text("1. Turn on Personal Hotspot.")
            Text("2. On the car screen, join this iPhone's hotspot.")
            Text("3. Open CarbitLink's phone-link page on the car.")
            Text("4. Tap Start and keep this app open.")
        }
        .font(.subheadline)
    }

    private var logView: some View {
        ScrollViewReader { proxy in
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 2) {
                    ForEach(Array(model.lines.enumerated()), id: \.offset) { i, line in
                        Text(line).font(.system(size: 10, design: .monospaced)).id(i)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .onChange(of: model.lines.count) { count in
                if count > 0 { proxy.scrollTo(count - 1, anchor: .bottom) }
            }
        }
    }

    private var icon: String {
        switch model.status {
        case .waitingForCar: return "wifi"
        case .carConnected: return "car"
        case .streaming: return "play.rectangle.fill"
        case .stopped: return "stop.circle"
        }
    }

    private var title: String {
        switch model.status {
        case .waitingForCar: return "Waiting for your car"
        case .carConnected(let name): return "Connected to \(name)"
        case .streaming: return "Showing the test pattern"
        case .stopped: return "Not running"
        }
    }

    private var detail: String {
        switch model.status {
        case .waitingForCar: return "Looking on the hotspot and asking the car to connect"
        case .carConnected: return "Waiting for the car to ask for the picture"
        case .streaming: return "Touch the car screen: a red dot should appear"
        case .stopped(let reason): return reason
        }
    }
}
