import Foundation

public enum RepeatMode: Int, Codable, CaseIterable, Sendable {
    case off, all, one
    public var label: String {
        switch self { case .off: return "Ripeti: no"; case .all: return "Ripeti: tutti"; case .one: return "Ripeti: uno" }
    }
}

public struct PlaybackOrder: Sendable {
    public private(set) var count = 0
    public private(set) var index: Int? = nil
    public private(set) var shuffled = false
    public var repeatMode: RepeatMode = .off
    private var remaining: [Int] = []
    private var history: [Int] = []
    public init() {}

    public mutating func reset(count: Int, start: Int) {
        self.count = max(0, count)
        index = self.count == 0 ? nil : max(0, min(self.count - 1, start))
        history.removeAll(); refill()
    }
    private mutating func refill() {
        remaining = (0..<count).filter { $0 != index }.shuffled()
    }
    public mutating func setShuffle(_ enabled: Bool) {
        guard shuffled != enabled else { return }
        shuffled = enabled; history.removeAll(); refill()
    }
    public mutating func next(manual: Bool) -> Int? {
        guard let current = index, count > 0 else { return nil }
        if !manual && repeatMode == .one { return current }
        let target: Int
        if shuffled {
            if remaining.isEmpty {
                guard repeatMode == .all else { return nil }
                refill()
                if remaining.isEmpty { return current }
            }
            target = remaining.removeFirst()
        } else if current + 1 < count {
            target = current + 1
        } else {
            guard repeatMode == .all else { return nil }
            target = 0
        }
        history.append(current)
        if history.count > 10_000 { history.removeFirst() }
        index = target
        return target
    }
    public mutating func previous() -> Int? {
        guard let current = index, count > 0 else { return nil }
        if let previous = history.popLast() {
            index = previous
            if shuffled {
                remaining.removeAll { $0 == previous }
                remaining.insert(current, at: 0)
            }
        } else if !shuffled {
            index = current > 0 ? current - 1 : (repeatMode == .all ? count - 1 : 0)
        }
        return index
    }
}
