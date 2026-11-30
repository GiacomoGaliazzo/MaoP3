import Foundation
import Combine

@MainActor
final class MusicLibrary: ObservableObject {
    static let documentsID = "documents"
    @Published private(set) var snapshot = LibrarySnapshot()
    @Published private(set) var busy = false
    @Published var message: String?
    let documentsURL: URL
    let supportURL: URL
    private let stateURL: URL
    private let worker = DispatchQueue(label: "MaoP3.files", qos: .utility)
    private let writer = DispatchQueue(label: "MaoP3.persistence", qos: .utility)
    private struct Access: Sendable { let url: URL; let scoped: Bool }
    private var access: [String: Access] = [:]

    var catalog: [LocalTrack] { snapshot.catalog }
    var favorites: [LocalTrack] { snapshot.favorites }
    var playlists: [LocalPlaylist] { snapshot.playlists }
    var sources: [FolderSource] { snapshot.sources }

    init() {
        let fm = FileManager.default
        documentsURL = fm.urls(for: .documentDirectory, in: .userDomainMask)[0].appendingPathComponent("MP3", isDirectory: true)
        supportURL = fm.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("MaoP3", isDirectory: true)
        stateURL = supportURL.appendingPathComponent("library.json")
        do {
            try fm.createDirectory(at: documentsURL, withIntermediateDirectories: true)
            try fm.createDirectory(at: supportURL, withIntermediateDirectories: true)
            try fm.setAttributes([.protectionKey: FileProtectionType.completeUntilFirstUserAuthentication], ofItemAtPath: documentsURL.path)
            if fm.fileExists(atPath: stateURL.path) {
                snapshot = try JSONDecoder().decode(LibrarySnapshot.self, from: Data(contentsOf: stateURL))
            }
        } catch { message = "Impossibile recuperare o salvare gli elenchi. Controlla lo spazio libero sul dispositivo." }
        restoreAccess()
    }

    deinit {
        for entry in access.values where entry.scoped { entry.url.stopAccessingSecurityScopedResource() }
    }

    private func restoreAccess() {
        for i in snapshot.sources.indices {
            do {
                var stale = false
                let url = try URL(resolvingBookmarkData: snapshot.sources[i].bookmark, options: .withoutUI,
                                  relativeTo: nil, bookmarkDataIsStale: &stale)
                let scoped = url.startAccessingSecurityScopedResource()
                guard scoped || FileManager.default.isReadableFile(atPath: url.path) else { continue }
                access[snapshot.sources[i].id] = Access(url: url, scoped: scoped)
                if stale {
                    snapshot.sources[i].bookmark = try url.bookmarkData(options: .minimalBookmark,
                        includingResourceValuesForKeys: nil, relativeTo: nil)
                }
            } catch { /* The saved folder stays visible so the user can reconnect it. */ }
        }
    }

    func addFolder(_ url: URL) {
        guard !busy else { return }
        let scoped = url.startAccessingSecurityScopedResource()
        if url.standardizedFileURL == documentsURL.standardizedFileURL {
            if scoped { url.stopAccessingSecurityScopedResource() }
            scan(); return
        }
        if access.values.contains(where: { $0.url.standardizedFileURL == url.standardizedFileURL }) {
            if scoped { url.stopAccessingSecurityScopedResource() }
            scan(); return
        }
        do {
            guard scoped || FileManager.default.isReadableFile(atPath: url.path) else {
                throw CocoaError(.fileReadNoPermission)
            }
            let bookmark = try url.bookmarkData(options: .minimalBookmark, includingResourceValuesForKeys: nil, relativeTo: nil)
            let source = FolderSource(name: url.lastPathComponent, bookmark: bookmark)
            snapshot.sources.append(source); access[source.id] = Access(url: url, scoped: scoped)
            save(); scan()
        } catch {
            if scoped { url.stopAccessingSecurityScopedResource() }
            message = "Cartella non accessibile. Sceglila di nuovo in File. Per l'ascolto offline usa 'Su questo iPhone'."
        }
    }

    func removeSource(_ id: String) {
        guard !busy else { return }
        if let entry = access.removeValue(forKey: id), entry.scoped { entry.url.stopAccessingSecurityScopedResource() }
        snapshot.sources.removeAll { $0.id == id }
        snapshot.catalog.removeAll { $0.sourceID == id }
        save()
    }

    func url(for track: LocalTrack) -> URL? {
        let root: URL
        if track.sourceID == Self.documentsID { root = documentsURL }
        else if let entry = access[track.sourceID] { root = entry.url }
        else { return nil }
        let url = root.appendingPathComponent(track.relativePath).standardizedFileURL
        guard url.path.hasPrefix(root.standardizedFileURL.path + "/") else { return nil }
        return url
    }

    func scan() {
        guard !busy else { return }
        busy = true
        var inputs = [(id: String, name: String, url: URL)]()
        inputs.append((Self.documentsID, "MaoP3", documentsURL))
        for source in snapshot.sources {
            if let entry = access[source.id] { inputs.append((source.id, source.name, entry.url)) }
        }
        let missingCount = snapshot.sources.count - (inputs.count - 1)
        worker.async { [weak self] in
            var found: [LocalTrack] = [], warnings: [String] = []
            var seenPaths = Set<String>()
            for input in inputs {
                let result = Self.scanFiles(sourceID: input.id, name: input.name, root: input.url)
                for track in result.tracks {
                    let path = input.url.appendingPathComponent(track.relativePath).standardizedFileURL.path
                    if seenPaths.insert(path).inserted { found.append(track) }
                }
                warnings.append(contentsOf: result.warnings)
            }
            found.sort { $0.fileName.localizedStandardCompare($1.fileName) == .orderedAscending }
            let scannedTracks = found, scanWarnings = warnings
            DispatchQueue.main.async {
                guard let self else { return }
                self.snapshot.catalog = scannedTracks
                let fresh = Dictionary(scannedTracks.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
                self.snapshot.favorites = self.snapshot.favorites.map { fresh[$0.id] ?? $0 }
                for i in self.snapshot.playlists.indices {
                    self.snapshot.playlists[i].tracks = self.snapshot.playlists[i].tracks.map { fresh[$0.id] ?? $0 }
                }
                self.busy = false; self.save()
                if missingCount > 0 { self.message = "Una cartella salvata non è accessibile. Rimuovila da Cartelle collegate e selezionala di nuovo." }
                else if let first = scanWarnings.first { self.message = first }
            }
        }
    }

    nonisolated private static func scanFiles(sourceID: String, name: String, root: URL) -> (tracks: [LocalTrack], warnings: [String]) {
        var tracks: [LocalTrack] = [], warnings: [String] = []
        let keys: Set<URLResourceKey> = [.isRegularFileKey, .isSymbolicLinkKey, .isUbiquitousItemKey, .ubiquitousItemDownloadingStatusKey]
        guard let enumerator = FileManager.default.enumerator(at: root, includingPropertiesForKeys: Array(keys),
            options: [.skipsHiddenFiles, .skipsPackageDescendants], errorHandler: { _, _ in
                warnings.append("Non è stato possibile leggere tutti i file di " + name + "."); return true
            }) else { return ([], ["Cartella non accessibile: " + name]) }
        let prefix = root.standardizedFileURL.path + "/"
        for case let url as URL in enumerator {
            guard LocalTrack.isMP3(url.lastPathComponent) else { continue }
            do {
                let values = try url.resourceValues(forKeys: keys)
                guard values.isRegularFile == true, values.isSymbolicLink != true else { continue }
                if values.isUbiquitousItem == true && values.ubiquitousItemDownloadingStatus != .current && values.ubiquitousItemDownloadingStatus != .downloaded {
                    warnings.append("Alcuni MP3 non sono scaricati. Salvali prima in 'Su questo iPhone'."); continue
                }
                let path = url.standardizedFileURL.path
                guard path.hasPrefix(prefix) else { continue }
                tracks.append(LocalTrack(sourceID: sourceID, sourceName: name, relativePath: String(path.dropFirst(prefix.count))))
            } catch { warnings.append("Un MP3 non è accessibile nella cartella " + name + ".") }
        }
        return (tracks, warnings)
    }

    func importMP3(_ urls: [URL]) {
        guard !busy else { return }
        busy = true
        let destination = documentsURL.appendingPathComponent("Importati", isDirectory: true)
        worker.async { [weak self] in
            var failures = 0
            do { try FileManager.default.createDirectory(at: destination, withIntermediateDirectories: true) }
            catch { failures = urls.count }
            if failures == 0 {
                for url in urls where LocalTrack.isMP3(url.lastPathComponent) {
                    let scoped = url.startAccessingSecurityScopedResource()
                    defer { if scoped { url.stopAccessingSecurityScopedResource() } }
                    do {
                        let values = try url.resourceValues(forKeys: [.isUbiquitousItemKey, .ubiquitousItemDownloadingStatusKey])
                        if values.isUbiquitousItem == true && values.ubiquitousItemDownloadingStatus != .current && values.ubiquitousItemDownloadingStatus != .downloaded {
                            failures += 1; continue
                        }
                        var target = destination.appendingPathComponent(url.lastPathComponent)
                        var suffix = 2
                        while FileManager.default.fileExists(atPath: target.path) {
                            let stem = url.deletingPathExtension().lastPathComponent
                            target = destination.appendingPathComponent(stem + "_" + String(suffix) + ".mp3"); suffix += 1
                        }
                        var coordinationError: NSError?, copyError: Error?
                        NSFileCoordinator().coordinate(readingItemAt: url, options: .withoutChanges, error: &coordinationError) { readable in
                            do { try FileManager.default.copyItem(at: readable, to: target) }
                            catch { copyError = error }
                        }
                        if let error = coordinationError { throw error }
                        if let error = copyError { throw error }
                        try FileManager.default.setAttributes([.protectionKey: FileProtectionType.completeUntilFirstUserAuthentication], ofItemAtPath: target.path)
                    } catch { failures += 1 }
                }
            }
            DispatchQueue.main.async {
                guard let self else { return }
                self.busy = false
                if failures > 0 { self.message = "Alcuni file non sono stati importati. Scegli MP3 già scaricati e controlla lo spazio libero." }
                self.scan()
            }
        }
    }

    func isFavorite(_ track: LocalTrack) -> Bool { snapshot.favorites.contains { $0.id == track.id } }
    func toggleFavorite(_ track: LocalTrack) {
        if isFavorite(track) { snapshot.favorites.removeAll { $0.id == track.id } }
        else { snapshot.favorites.append(track) }
        save()
    }

    @discardableResult func createPlaylist(_ rawName: String, adding track: LocalTrack? = nil) -> LocalPlaylist? {
        let name = rawName.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !name.isEmpty, name.count <= 120 else { message = "Inserisci un nome da 1 a 120 caratteri."; return nil }
        guard !snapshot.playlists.contains(where: { $0.name.caseInsensitiveCompare(name) == .orderedSame }) else {
            message = "Esiste già una playlist con questo nome."; return nil
        }
        let list = LocalPlaylist(name: name, tracks: track.map { [$0] } ?? [])
        snapshot.playlists.append(list); save(); return list
    }
    func renamePlaylist(_ id: String, to rawName: String) {
        let name = rawName.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !name.isEmpty, name.count <= 120 else { message = "Inserisci un nome da 1 a 120 caratteri."; return }
        guard !snapshot.playlists.contains(where: { $0.id != id && $0.name.caseInsensitiveCompare(name) == .orderedSame }) else {
            message = "Esiste già una playlist con questo nome."; return
        }
        guard let i = snapshot.playlists.firstIndex(where: { $0.id == id }) else { return }
        snapshot.playlists[i].name = name; save()
    }
    func deletePlaylist(_ id: String) { snapshot.playlists.removeAll { $0.id == id }; save() }
    func add(_ track: LocalTrack, to id: String) {
        guard let i = snapshot.playlists.firstIndex(where: { $0.id == id }) else { return }
        guard !snapshot.playlists[i].tracks.contains(where: { $0.id == track.id }) else { message = "Il brano è già nella playlist."; return }
        snapshot.playlists[i].tracks.append(track); save()
    }
    func remove(_ track: LocalTrack, from id: String) {
        guard let i = snapshot.playlists.firstIndex(where: { $0.id == id }) else { return }
        snapshot.playlists[i].tracks.removeAll { $0.id == track.id }; save()
    }
    func move(_ track: LocalTrack, in id: String, direction: Int) {
        guard let i = snapshot.playlists.firstIndex(where: { $0.id == id }),
              let at = snapshot.playlists[i].tracks.firstIndex(where: { $0.id == track.id }) else { return }
        let target = at + direction
        guard snapshot.playlists[i].tracks.indices.contains(target) else { return }
        snapshot.playlists[i].tracks.swapAt(at, target); save()
    }

    func save() {
        do {
            let data = try JSONEncoder().encode(snapshot), url = stateURL
            writer.async { [weak self] in
                do { try data.write(to: url, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication]) }
                catch { DispatchQueue.main.async { self?.message = "Impossibile salvare gli elenchi. Controlla lo spazio libero." } }
            }
        } catch { message = "Impossibile salvare gli elenchi." }
    }
}
