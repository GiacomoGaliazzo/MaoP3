import SwiftUI

@main
@MainActor
struct MaoP3App: App {
    @StateObject private var library: MusicLibrary
    @StateObject private var player: MusicPlayer
    @Environment(\.scenePhase) private var scenePhase

    init() {
        let library = MusicLibrary()
        _library = StateObject(wrappedValue: library)
        _player = StateObject(wrappedValue: MusicPlayer(library: library))
    }

    var body: some Scene {
        WindowGroup {
            RootView().environmentObject(library).environmentObject(player)
                .tint(Color(red: 0.44, green: 0.89, blue: 0.78))
                .preferredColorScheme(.dark)
                .onChange(of: scenePhase) { _, phase in
                    if phase != .active { player.checkpoint(); library.save() }
                }
        }
    }
}
