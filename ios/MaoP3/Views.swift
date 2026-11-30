import SwiftUI
import Foundation
import UniformTypeIdentifiers

struct RootView: View {
    @EnvironmentObject private var library: MusicLibrary
    @EnvironmentObject private var player: MusicPlayer
    @State private var tab = 0
    @State private var folderPicker = false
    @State private var filePicker = false
    @State private var sourcesSheet = false
    @State private var scanned = false

    var body: some View {
        VStack(spacing: 8) {
            header
                .fileImporter(isPresented: $folderPicker, allowedContentTypes: [.folder], allowsMultipleSelection: false) { result in
                    do { if let url = try result.get().first { library.addFolder(url) } }
                    catch { if (error as NSError).code != NSUserCancelledError { library.message = "Impossibile aprire la cartella." } }
                }
            Picker("Sezione", selection: $tab) {
                Text("Cartelle").tag(0); Text("Playlist").tag(1); Text("Preferiti").tag(2)
            }.pickerStyle(.segmented).padding(.horizontal)
            NavigationStack {
                switch tab {
                case 1: PlaylistsView()
                case 2: TrackListView(source: .favorites)
                default: FoldersView()
                }
            }.id(tab)
                .fileImporter(isPresented: $filePicker, allowedContentTypes: [.mp3], allowsMultipleSelection: true) { result in
                    do { library.importMP3(try result.get()) }
                    catch { if (error as NSError).code != NSUserCancelledError { library.message = "Impossibile importare i file." } }
                }
            PlayerBar()
        }
        .background(Color(red: 0.067, green: 0.098, blue: 0.114))
        .sheet(isPresented: $sourcesSheet) { SourcesView() }
        .alert("MaoP3", isPresented: Binding(get: { library.message != nil || player.message != nil }, set: { if !$0 { library.message = nil; player.message = nil } })) {
            Button("OK") { library.message = nil; player.message = nil }
        } message: { Text(library.message ?? player.message ?? "") }
        .task { if !scanned { scanned = true; library.scan() } }
    }

    private var header: some View {
        HStack(spacing: 10) {
            Image("CatArtwork").resizable().scaledToFill().frame(width: 40, height: 40).clipShape(RoundedRectangle(cornerRadius: 10)).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 1) {
                Text("MaoP3").font(.title2.bold())
                Text("La tua musica, offline").font(.caption).foregroundStyle(.secondary)
            }
            Spacer()
            if library.busy { ProgressView().accessibilityLabel("Lettura dei file in corso") }
            Menu {
                Button("Scansiona", systemImage: "arrow.clockwise") { library.scan() }.disabled(library.busy)
                Button("Aggiungi cartella", systemImage: "folder.badge.plus") { folderPicker = true }.disabled(library.busy)
                Button("Importa MP3", systemImage: "square.and.arrow.down") { filePicker = true }.disabled(library.busy)
                Button("Cartelle collegate", systemImage: "folder") { sourcesSheet = true }
                Divider()
                Button("Ferma riproduzione", systemImage: "stop.fill") { player.stop() }
            } label: { Image(systemName: "ellipsis.circle").font(.title2).frame(width: 44, height: 44) }
            .accessibilityLabel("Opzioni MaoP3")
        }.padding(.horizontal).padding(.top, 6)
    }
}

private struct FolderGroup: Identifiable {
    let id: String
    let name: String
    let count: Int
}

struct FoldersView: View {
    @EnvironmentObject private var library: MusicLibrary
    @State private var query = ""
    private var groups: [FolderGroup] {
        Dictionary(grouping: library.catalog, by: \.folderID).compactMap { id, tracks in
            guard let first = tracks.first else { return nil }
            return FolderGroup(id: id, name: first.folderName, count: tracks.count)
        }.filter { query.isEmpty || $0.name.localizedCaseInsensitiveContains(query) }
         .sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
    }
    var body: some View {
        List {
            if library.catalog.isEmpty {
                Text("Apri ⋯ per aggiungere una cartella o importare MP3. Per l'ascolto offline scegli file in 'Su questo iPhone'.")
                    .foregroundStyle(.secondary)
            } else {
                NavigationLink("Tutti gli MP3 (\(library.catalog.count))") { TrackListView(source: .all) }
                ForEach(groups) { folder in
                    NavigationLink { TrackListView(source: .folder(id: folder.id, name: folder.name)) } label: {
                        VStack(alignment: .leading, spacing: 4) {
                            Label(folder.name, systemImage: "folder")
                            Text("\(folder.count) file MP3").font(.caption).foregroundStyle(.secondary)
                        }.padding(.vertical, 3)
                    }
                }
            }
        }.listStyle(.plain).searchable(text: $query, prompt: "Cerca una cartella")
            .navigationTitle("Cartelle").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .topBarTrailing) {
                Button("Scansiona", systemImage: "arrow.clockwise") { library.scan() }.disabled(library.busy)
            } }
    }
}

enum TrackSource {
    case all
    case favorites
    case folder(id: String, name: String)
    case playlist(String)
}

struct TrackListView: View {
    let source: TrackSource
    @EnvironmentObject private var library: MusicLibrary
    @EnvironmentObject private var player: MusicPlayer
    @Environment(\.dismiss) private var dismiss
    @State private var query = ""
    @State private var adding: LocalTrack?
    @State private var renaming = false
    @State private var newName = ""
    @State private var deleting = false

    private var playlistID: String? { if case .playlist(let id) = source { return id }; return nil }
    private var title: String {
        switch source {
        case .all: return "Tutti gli MP3"
        case .favorites: return "Preferiti"
        case .folder(_, let name): return name
        case .playlist(let id): return library.playlists.first(where: { $0.id == id })?.name ?? "Playlist"
        }
    }
    private var tracks: [LocalTrack] {
        switch source {
        case .all: return sorted(library.catalog)
        case .favorites: return sorted(library.favorites)
        case .folder(let id, _): return sorted(library.catalog.filter { $0.folderID == id })
        case .playlist(let id): return library.playlists.first(where: { $0.id == id })?.tracks ?? []
        }
    }
    private var visible: [LocalTrack] { tracks.filter { query.isEmpty || $0.fileName.localizedCaseInsensitiveContains(query) } }
    private func sorted(_ items: [LocalTrack]) -> [LocalTrack] {
        items.sorted { $0.fileName.localizedStandardCompare($1.fileName) == .orderedAscending }
    }
    var body: some View {
        List {
            if visible.isEmpty {
                Text(query.isEmpty ? "Nessun MP3 in questo elenco. Usa la stella per i preferiti e ⋯ accanto ai file per le playlist." : "Nessun risultato.")
                    .foregroundStyle(.secondary)
            }
            ForEach(visible) { track in row(track) }
        }.listStyle(.plain)
            .navigationTitle(title).navigationBarTitleDisplayMode(.inline)
            .searchable(text: $query, prompt: "Cerca nell'elenco")
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Riproduci tutti", systemImage: "play.fill") { player.playQueue(visible) }.disabled(visible.isEmpty)
                }
                if playlistID != nil {
                    ToolbarItem(placement: .topBarTrailing) {
                        Menu {
                            Button("Rinomina") { newName = title; renaming = true }
                            Button("Elimina playlist", role: .destructive) { deleting = true }
                        } label: { Image(systemName: "ellipsis.circle") }.accessibilityLabel("Opzioni playlist")
                    }
                }
            }
            .sheet(item: $adding) { ChoosePlaylistView(track: $0) }
            .alert("Rinomina playlist", isPresented: $renaming) {
                TextField("Nome", text: $newName)
                Button("Salva") { if let id = playlistID { library.renamePlaylist(id, to: newName) } }
                Button("Annulla", role: .cancel) {}
            }
            .confirmationDialog("Eliminare la playlist? I file MP3 rimangono sul dispositivo.", isPresented: $deleting, titleVisibility: .visible) {
                Button("Elimina playlist", role: .destructive) { if let id = playlistID { library.deletePlaylist(id); dismiss() } }
            }
    }

    private func row(_ track: LocalTrack) -> some View {
        HStack(spacing: 8) {
            Button {
                if let index = visible.firstIndex(where: { $0.id == track.id }) { player.playQueue(visible, start: index) }
            } label: {
                VStack(alignment: .leading, spacing: 4) {
                    Text(track.fileName).foregroundStyle(player.current?.id == track.id ? Color.mint : Color.primary).lineLimit(2)
                    Text(track.folderName).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                }.frame(maxWidth: .infinity, alignment: .leading).contentShape(Rectangle())
            }.buttonStyle(.plain)
            Button { library.toggleFavorite(track) } label: {
                Image(systemName: library.isFavorite(track) ? "star.fill" : "star").frame(width: 40, height: 44)
            }.buttonStyle(.borderless).accessibilityLabel(library.isFavorite(track) ? "Rimuovi dai preferiti" : "Aggiungi ai preferiti")
            Menu {
                Button("Aggiungi a playlist") { adding = track }
                Button(library.isFavorite(track) ? "Rimuovi dai preferiti" : "Aggiungi ai preferiti") { library.toggleFavorite(track) }
                if let id = playlistID {
                    Button("Sposta su") { library.move(track, in: id, direction: -1) }
                    Button("Sposta giù") { library.move(track, in: id, direction: 1) }
                    Button("Rimuovi dalla playlist", role: .destructive) { library.remove(track, from: id) }
                }
            } label: { Image(systemName: "ellipsis").frame(width: 32, height: 44) }.accessibilityLabel("Opzioni del file")
        }.padding(.vertical, 3)
    }
}

struct PlaylistsView: View {
    @EnvironmentObject private var library: MusicLibrary
    @State private var creating = false
    @State private var name = ""
    @State private var query = ""
    private var visible: [LocalPlaylist] { library.playlists.filter { query.isEmpty || $0.name.localizedCaseInsensitiveContains(query) } }
    var body: some View {
        List {
            if library.playlists.isEmpty { Text("Crea una playlist, poi usa ⋯ accanto agli MP3 per aggiungere i brani.").foregroundStyle(.secondary) }
            ForEach(visible) { list in
                NavigationLink { TrackListView(source: .playlist(list.id)) } label: {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(list.name); Text("\(list.tracks.count) file MP3").font(.caption).foregroundStyle(.secondary)
                    }
                }
            }
        }.listStyle(.plain).searchable(text: $query, prompt: "Cerca una playlist")
            .navigationTitle("Playlist").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .topBarTrailing) { Button("Nuova", systemImage: "plus") { name = ""; creating = true } } }
            .alert("Nuova playlist", isPresented: $creating) {
                TextField("Nome della playlist", text: $name)
                Button("Crea") { library.createPlaylist(name) }
                Button("Annulla", role: .cancel) {}
            }
    }
}

struct ChoosePlaylistView: View {
    let track: LocalTrack
    @EnvironmentObject private var library: MusicLibrary
    @Environment(\.dismiss) private var dismiss
    @State private var creating = false
    @State private var name = ""
    var body: some View {
        NavigationStack {
            List {
                Button("Nuova playlist", systemImage: "plus") { creating = true }
                ForEach(library.playlists) { list in
                    Button(list.name) { library.add(track, to: list.id); dismiss() }
                }
            }.navigationTitle("Aggiungi a playlist").navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Annulla") { dismiss() } } }
                .alert("Nuova playlist", isPresented: $creating) {
                    TextField("Nome", text: $name)
                    Button("Crea") { if library.createPlaylist(name, adding: track) != nil { dismiss() } }
                    Button("Annulla", role: .cancel) {}
                }
        }
    }
}

struct SourcesView: View {
    @EnvironmentObject private var library: MusicLibrary
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        NavigationStack {
            List {
                Section("Sempre disponibile") { Text("File → Su questo iPhone → MaoP3 → MP3") }
                Section("Cartelle scelte in File") {
                    if library.sources.isEmpty { Text("Nessuna cartella collegata.").foregroundStyle(.secondary) }
                    ForEach(library.sources) { source in Text(source.name) }
                        .onDelete { offsets in
                            let ids = offsets.compactMap { library.sources.indices.contains($0) ? library.sources[$0].id : nil }
                            for id in ids { library.removeSource(id) }
                        }.disabled(library.busy)
                }
                Text("Rimuovere un collegamento non cancella i file originali. Per l'ascolto senza connessione scegli cartelle locali in 'Su questo iPhone'.")
                    .font(.footnote).foregroundStyle(.secondary)
            }.navigationTitle("Cartelle collegate").navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Fine") { dismiss() } } }
        }
    }
}

struct PlayerBar: View {
    @EnvironmentObject private var library: MusicLibrary
    @EnvironmentObject private var player: MusicPlayer
    @State private var scrubbing = false
    @State private var draft: Double = 0
    private var shownPosition: TimeInterval { scrubbing ? draft : player.position }
    var body: some View {
        VStack(spacing: 6) {
            HStack {
                Text(player.current?.fileName ?? "Scegli un MP3").font(.headline).lineLimit(2).frame(maxWidth: .infinity, alignment: .leading)
                Button { if let current = player.current { library.toggleFavorite(current) } } label: {
                    Image(systemName: player.current.map { library.isFavorite($0) } == true ? "star.fill" : "star").frame(width: 44, height: 44)
                }.disabled(player.current == nil).accessibilityLabel("Preferito del brano attuale")
            }
            Text(player.queueDescription).font(.caption).foregroundStyle(.secondary).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
            Slider(value: Binding(get: { min(max(0, shownPosition), max(1, player.duration)) }, set: { draft = $0 }),
                   in: 0...max(1, player.duration), onEditingChanged: { editing in
                if editing { draft = player.position; scrubbing = true }
                else { player.seek(draft); scrubbing = false }
            }).disabled(player.duration <= 0).accessibilityLabel("Posizione nel brano")
            HStack { Text(clock(shownPosition)); Spacer(); Text(clock(player.duration)) }.font(.caption.monospacedDigit()).foregroundStyle(.secondary)
            HStack(spacing: 24) {
                Button("Precedente", systemImage: "backward.end.fill") { player.previous() }.labelStyle(.iconOnly).font(.title2).frame(width: 44, height: 44)
                Button(player.isPlaying ? "Pausa" : "Riproduci", systemImage: player.isPlaying ? "pause.fill" : "play.fill") { player.toggle() }
                    .font(.headline).buttonStyle(.borderedProminent).foregroundStyle(.black).controlSize(.large)
                Button("Successivo", systemImage: "forward.end.fill") { player.next() }.labelStyle(.iconOnly).font(.title2).frame(width: 44, height: 44)
            }.disabled(player.current == nil)
            HStack {
                Button(player.shuffled ? "Casuale: sì" : "Casuale: no", systemImage: "shuffle") { player.toggleShuffle() }
                Spacer()
                Button(player.repeatMode.label, systemImage: player.repeatMode == .one ? "repeat.1" : "repeat") { player.cycleRepeat() }
            }.font(.caption).padding(.top, 2)
        }.padding(12).background(.regularMaterial)
    }
    private func clock(_ seconds: TimeInterval) -> String {
        let value = max(0, Int(seconds))
        return value >= 3600 ? String(format: "%d:%02d:%02d", value / 3600, (value / 60) % 60, value % 60)
            : String(format: "%d:%02d", value / 60, value % 60)
    }
}
