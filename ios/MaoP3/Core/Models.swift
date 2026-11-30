import Foundation

public struct LocalTrack: Codable, Hashable, Identifiable, Sendable {
    public let id: String
    public let sourceID: String
    public let sourceName: String
    public let relativePath: String

    public init(sourceID: String, sourceName: String, relativePath: String) {
        self.sourceID = sourceID
        self.sourceName = sourceName
        self.relativePath = relativePath
        self.id = sourceID + "|" + relativePath
    }

    public var fileName: String { URL(fileURLWithPath: relativePath).lastPathComponent }
    public var relativeFolder: String {
        let parent = (relativePath as NSString).deletingLastPathComponent
        return parent == "." ? "" : parent
    }
    public var folderID: String { sourceID + "|" + relativeFolder }
    public var folderName: String {
        relativeFolder.isEmpty ? sourceName : sourceName + " / " + relativeFolder
    }
    public static func isMP3(_ name: String) -> Bool {
        (name as NSString).pathExtension.lowercased() == "mp3"
    }
}

public struct FolderSource: Codable, Identifiable, Hashable, Sendable {
    public let id: String
    public var name: String
    public var bookmark: Data
    public init(id: String = UUID().uuidString, name: String, bookmark: Data) {
        self.id = id; self.name = name; self.bookmark = bookmark
    }
}

public struct LocalPlaylist: Codable, Identifiable, Hashable, Sendable {
    public let id: String
    public var name: String
    public var tracks: [LocalTrack]
    public init(id: String = UUID().uuidString, name: String, tracks: [LocalTrack] = []) {
        self.id = id; self.name = name; self.tracks = tracks
    }
}

public struct LibrarySnapshot: Codable, Sendable {
    public var schemaVersion = 1
    public var sources: [FolderSource] = []
    public var catalog: [LocalTrack] = []
    public var favorites: [LocalTrack] = []
    public var playlists: [LocalPlaylist] = []
    public init() {}
}

public struct PlaybackBookmark: Codable, Sendable {
    public var tracks: [LocalTrack]
    public var index: Int
    public var position: TimeInterval
    public var shuffled: Bool
    public var repeatMode: RepeatMode
    public init(tracks: [LocalTrack], index: Int, position: TimeInterval, shuffled: Bool, repeatMode: RepeatMode) {
        self.tracks = tracks; self.index = index; self.position = position
        self.shuffled = shuffled; self.repeatMode = repeatMode
    }
}
