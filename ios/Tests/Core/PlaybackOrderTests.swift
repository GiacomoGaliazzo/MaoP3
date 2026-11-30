import XCTest
@testable import MaoP3Core

final class PlaybackOrderTests: XCTestCase {
    func testEmptyAndInvalidRestoredIndex() {
        var q = PlaybackOrder()
        q.reset(count: 0, start: 99)
        XCTAssertNil(q.index); XCTAssertNil(q.next(manual: false)); XCTAssertNil(q.previous())
        q.reset(count: 3, start: 99); XCTAssertEqual(q.index, 2)
        q.reset(count: 3, start: -99); XCTAssertEqual(q.index, 0)
    }
    func testEndAndPreviousKeepSelection() {
        var q = PlaybackOrder(); q.reset(count: 3, start: 0)
        XCTAssertEqual(q.next(manual: false), 1)
        XCTAssertEqual(q.next(manual: false), 2)
        XCTAssertNil(q.next(manual: false)); XCTAssertEqual(q.index, 2)
        XCTAssertEqual(q.previous(), 1)
    }
    func testRepeatAndManualSkip() {
        var q = PlaybackOrder(); q.reset(count: 3, start: 2); q.repeatMode = .all
        XCTAssertEqual(q.next(manual: false), 0); XCTAssertEqual(q.previous(), 2)
        q.repeatMode = .one; q.reset(count: 3, start: 1)
        XCTAssertEqual(q.next(manual: false), 1); XCTAssertEqual(q.next(manual: true), 2)
    }
    func testShuffleVisitsEveryTrackOnce() {
        var q = PlaybackOrder(); q.reset(count: 40, start: 8); q.setShuffle(true)
        var seen = Set([8])
        for _ in 1..<40 {
            guard let next = q.next(manual: false) else { return XCTFail("Early end") }
            XCTAssertTrue(seen.insert(next).inserted)
        }
        XCTAssertEqual(seen.count, 40); XCTAssertNil(q.next(manual: false))
        let end = q.index; q.repeatMode = .all
        let next = q.next(manual: false)
        XCTAssertNotEqual(next, end); XCTAssertEqual(q.previous(), end)
        XCTAssertEqual(q.next(manual: true), next)
    }
    func testSingleTrackAndNewQueue() {
        var q = PlaybackOrder(); q.reset(count: 1, start: 0); q.setShuffle(true)
        XCTAssertNil(q.next(manual: false)); q.repeatMode = .all
        XCTAssertEqual(q.next(manual: false), 0)
        q.reset(count: 3, start: 1); q.setShuffle(false)
        XCTAssertEqual(q.previous(), 0)
    }
    func testLibraryAndBookmarkRoundTrip() throws {
        let a = LocalTrack(sourceID: "documents", sourceName: "MaoP3", relativePath: "Rock/01_A.mp3")
        let b = LocalTrack(sourceID: "documents", sourceName: "MaoP3", relativePath: "Rock/02_B.MP3")
        XCTAssertTrue(LocalTrack.isMP3(b.fileName)); XCTAssertFalse(LocalTrack.isMP3("a.mp3.txt"))
        var snapshot = LibrarySnapshot(); snapshot.catalog = [a, b]; snapshot.favorites = [b]
        snapshot.playlists = [LocalPlaylist(name: "Viaggio", tracks: [b, a])]
        let copy = try JSONDecoder().decode(LibrarySnapshot.self, from: JSONEncoder().encode(snapshot))
        XCTAssertEqual(copy.playlists[0].tracks, [b, a]); XCTAssertEqual(copy.favorites, [b])
        XCTAssertEqual(a.folderName, "MaoP3 / Rock")
        let saved = PlaybackBookmark(tracks: [b, a], index: 1, position: 12.5, shuffled: true, repeatMode: .one)
        let restored = try JSONDecoder().decode(PlaybackBookmark.self, from: JSONEncoder().encode(saved))
        XCTAssertEqual(restored.position, 12.5); XCTAssertEqual(restored.repeatMode, .one)
    }
}
