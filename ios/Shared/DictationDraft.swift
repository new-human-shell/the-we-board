import Foundation

struct DictationDraft: Codable, Identifiable, Equatable {
    let id: UUID
    var original: String
    var polished: String?
    var text: String { polished ?? original }
}

extension Array where Element == DictationDraft {
    mutating func save(_ draft: DictationDraft) {
        removeAll { $0.id == draft.id }
        insert(draft, at: 0)
    }
}

struct DictationEndpoint {
    private var lastVoice: TimeInterval?

    mutating func finished(at time: TimeInterval, power: Float) -> Bool {
        if power > -44 { lastVoice = time }
        if let lastVoice { return time - lastVoice >= 2.2 }
        return time >= 12
    }
}
