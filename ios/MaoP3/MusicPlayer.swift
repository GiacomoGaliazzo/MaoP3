import Foundation
import Combine
import AVFoundation
import MediaPlayer
import UIKit

@MainActor
final class MusicPlayer: NSObject, ObservableObject, AVAudioPlayerDelegate {
    @Published private(set) var current: LocalTrack?
    @Published private(set) var isPlaying = false
    @Published private(set) var position: TimeInterval = 0
    @Published private(set) var duration: TimeInterval = 0
    @Published private(set) var shuffled = false
    @Published private(set) var repeatMode: RepeatMode = .off
    @Published private(set) var queueDescription = "Tocca un file nell'elenco"
    @Published var message: String?
    private let library: MusicLibrary
    private var tracks: [LocalTrack] = []
    private var order = PlaybackOrder()
    private var audio: AVAudioPlayer?
    private var timer: Timer?
    private var lastCheckpoint = Date.distantPast
    private var resumeAfterInterruption = false
    private var commandTokens: [(MPRemoteCommand, Any)] = []
    private let stateURL: URL

    init(library: MusicLibrary) {
        self.library = library
        self.stateURL = library.supportURL.appendingPathComponent("playback.json")
        super.init()
        restore()
        installCommands()
        NotificationCenter.default.addObserver(self, selector: #selector(interruptionReceived(_:)),
            name: AVAudioSession.interruptionNotification, object: nil)
        NotificationCenter.default.addObserver(self, selector: #selector(routeReceived(_:)),
            name: AVAudioSession.routeChangeNotification, object: nil)
        timer = Timer.scheduledTimer(withTimeInterval: 0.5, repeats: true) { [weak self] _ in
            DispatchQueue.main.async { self?.tick() }
        }
    }

    deinit {
        timer?.invalidate()
        NotificationCenter.default.removeObserver(self)
        for (command, token) in commandTokens { command.removeTarget(token) }
    }

    func playQueue(_ list: [LocalTrack], start: Int = 0) {
        guard !list.isEmpty else { return }
        tracks = list; order.reset(count: list.count, start: start)
        position = 0; loadCurrent(autoplay: true, at: 0)
    }

    private func activateSession() throws {
        let session = AVAudioSession.sharedInstance()
        try session.setCategory(.playback, mode: .default)
        try session.setActive(true)
    }

    private func loadCurrent(autoplay: Bool, at requestedPosition: TimeInterval) {
        guard let index = order.index, tracks.indices.contains(index) else { return }
        audio?.delegate = nil; audio?.stop(); audio = nil
        current = tracks[index]; isPlaying = false
        position = requestedPosition; duration = 0
        queueDescription = "\(index + 1) di \(tracks.count) · \(tracks[index].folderName)"
        do {
            guard let url = library.url(for: tracks[index]), url.isFileURL else { throw CocoaError(.fileReadNoPermission) }
            if autoplay { try activateSession() }
            let player = try AVAudioPlayer(contentsOf: url)
            player.delegate = self
            guard player.prepareToPlay() else { throw CocoaError(.fileReadCorruptFile) }
            audio = player; duration = player.duration
            player.currentTime = requestedPosition < duration ? max(0, requestedPosition) : 0
            position = player.currentTime
            if autoplay {
                guard player.play() else { throw CocoaError(.fileReadUnknown) }
                isPlaying = true
            }
            updateNowPlaying(); checkpoint()
        } catch {
            audio?.delegate = nil; audio = nil; isPlaying = false
            message = "MP3 non accessibile. Controlla che sia presente sul dispositivo e che la cartella sia ancora collegata."
            try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
            updateNowPlaying()
        }
    }

    func play() {
        resumeAfterInterruption = false
        guard current != nil else { return }
        guard let audio else { loadCurrent(autoplay: true, at: position); return }
        do {
            try activateSession()
            guard audio.play() else { throw CocoaError(.fileReadUnknown) }
            isPlaying = true; updateNowPlaying(); checkpoint()
        } catch { message = "Audio non disponibile. Riprova al termine della chiamata o dell'altra riproduzione." }
    }

    func pause(deactivate: Bool = true) {
        audio?.pause(); isPlaying = false
        if let audio { position = audio.currentTime }
        if deactivate {
            resumeAfterInterruption = false
            try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        }
        updateNowPlaying(); checkpoint()
    }
    func toggle() { isPlaying ? pause() : play() }
    func stop() { pause(); audio?.delegate = nil; audio?.stop(); audio = nil }

    func next() {
        guard order.next(manual: true) != nil else { pause(); return }
        loadCurrent(autoplay: true, at: 0)
    }
    func previous() {
        if position > 3 { seek(0); return }
        guard order.previous() != nil else { return }
        loadCurrent(autoplay: true, at: 0)
    }
    func seek(_ value: TimeInterval) {
        guard current != nil else { return }
        position = max(0, min(value, max(0, duration)))
        audio?.currentTime = position
        updateNowPlaying(); checkpoint()
    }
    func toggleShuffle() {
        shuffled.toggle(); order.setShuffle(shuffled); checkpoint()
    }
    func cycleRepeat() {
        repeatMode = RepeatMode(rawValue: (repeatMode.rawValue + 1) % 3) ?? .off
        order.repeatMode = repeatMode; checkpoint()
    }

    private func tick() {
        if let audio {
            position = audio.currentTime; duration = audio.duration; isPlaying = audio.isPlaying
        }
        if isPlaying && Date().timeIntervalSince(lastCheckpoint) >= 15 { checkpoint() }
    }

    nonisolated func audioPlayerDidFinishPlaying(_ player: AVAudioPlayer, successfully flag: Bool) {
        let finished = ObjectIdentifier(player)
        DispatchQueue.main.async { [weak self] in
            guard let self, self.audio.map({ ObjectIdentifier($0) }) == finished else { return }
            if flag && self.order.next(manual: false) != nil {
                self.loadCurrent(autoplay: true, at: 0)
            } else {
                self.audio?.currentTime = 0; self.position = 0; self.pause()
                if !flag { self.message = "Questo MP3 non è stato riprodotto completamente." }
            }
        }
    }
    nonisolated func audioPlayerDecodeErrorDidOccur(_ player: AVAudioPlayer, error: Error?) {
        let failed = ObjectIdentifier(player)
        DispatchQueue.main.async { [weak self] in
            guard let self, self.audio.map({ ObjectIdentifier($0) }) == failed else { return }
            self.pause(); self.message = "Il file MP3 è danneggiato o non supportato."
        }
    }

    @objc nonisolated private func interruptionReceived(_ note: Notification) {
        let type = (note.userInfo?[AVAudioSessionInterruptionTypeKey] as? NSNumber)?.uintValue
        let flags = (note.userInfo?[AVAudioSessionInterruptionOptionKey] as? NSNumber)?.uintValue ?? 0
        DispatchQueue.main.async { [weak self] in
            guard let self, let type else { return }
            if type == AVAudioSession.InterruptionType.began.rawValue {
                let shouldResume = self.isPlaying
                self.pause(deactivate: false); self.resumeAfterInterruption = shouldResume
            } else if type == AVAudioSession.InterruptionType.ended.rawValue {
                let shouldResume = self.resumeAfterInterruption && AVAudioSession.InterruptionOptions(rawValue: flags).contains(.shouldResume)
                self.resumeAfterInterruption = false
                if shouldResume { self.play() }
            }
        }
    }
    @objc nonisolated private func routeReceived(_ note: Notification) {
        let reason = (note.userInfo?[AVAudioSessionRouteChangeReasonKey] as? NSNumber)?.uintValue
        if reason == AVAudioSession.RouteChangeReason.oldDeviceUnavailable.rawValue {
            DispatchQueue.main.async { [weak self] in self?.pause() }
        }
    }

    private func installCommands() {
        let center = MPRemoteCommandCenter.shared()
        func add(_ command: MPRemoteCommand, handler: @escaping (MPRemoteCommandEvent) -> MPRemoteCommandHandlerStatus) {
            command.isEnabled = true
            commandTokens.append((command, command.addTarget(handler: handler)))
        }
        add(center.playCommand) { [weak self] _ in DispatchQueue.main.async { self?.play() }; return .success }
        add(center.pauseCommand) { [weak self] _ in DispatchQueue.main.async { self?.pause() }; return .success }
        add(center.togglePlayPauseCommand) { [weak self] _ in DispatchQueue.main.async { self?.toggle() }; return .success }
        add(center.nextTrackCommand) { [weak self] _ in DispatchQueue.main.async { self?.next() }; return .success }
        add(center.previousTrackCommand) { [weak self] _ in DispatchQueue.main.async { self?.previous() }; return .success }
        add(center.stopCommand) { [weak self] _ in DispatchQueue.main.async { self?.stop() }; return .success }
        add(center.changePlaybackPositionCommand) { [weak self] event in
            guard let event = event as? MPChangePlaybackPositionCommandEvent else { return .commandFailed }
            let time = event.positionTime
            DispatchQueue.main.async { self?.seek(time) }; return .success
        }
    }

    private func updateNowPlaying() {
        guard let current else { MPNowPlayingInfoCenter.default().nowPlayingInfo = nil; return }
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: current.fileName,
            MPMediaItemPropertyAlbumTitle: current.folderName,
            MPMediaItemPropertyArtist: "MaoP3",
            MPMediaItemPropertyPlaybackDuration: duration,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: position,
            MPNowPlayingInfoPropertyPlaybackRate: isPlaying ? 1.0 : 0.0,
            MPNowPlayingInfoPropertyDefaultPlaybackRate: 1.0,
            MPNowPlayingInfoPropertyPlaybackQueueIndex: order.index ?? 0,
            MPNowPlayingInfoPropertyPlaybackQueueCount: tracks.count
        ]
        if let image = UIImage(named: "CatArtwork") {
            info[MPMediaItemPropertyArtwork] = MPMediaItemArtwork(boundsSize: image.size) { _ in image }
        }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }

    func checkpoint() {
        guard let index = order.index, !tracks.isEmpty else { return }
        let saved = PlaybackBookmark(tracks: tracks, index: index, position: position, shuffled: shuffled, repeatMode: repeatMode)
        do {
            let data = try JSONEncoder().encode(saved)
            try data.write(to: stateURL, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
            lastCheckpoint = Date()
        } catch { message = "Impossibile salvare la posizione. Controlla lo spazio libero." }
    }
    private func restore() {
        guard FileManager.default.fileExists(atPath: stateURL.path) else { return }
        do {
            let saved = try JSONDecoder().decode(PlaybackBookmark.self, from: Data(contentsOf: stateURL))
            tracks = saved.tracks; order.reset(count: tracks.count, start: saved.index)
            shuffled = saved.shuffled; order.setShuffle(shuffled)
            repeatMode = saved.repeatMode; order.repeatMode = repeatMode
            if let index = order.index {
                current = tracks[index]; position = max(0, saved.position)
                queueDescription = "\(index + 1) di \(tracks.count) · \(tracks[index].folderName)"
            }
        } catch { /* A fresh queue is safer than automatically starting sound. */ }
    }
}
