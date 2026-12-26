import Foundation

struct DictationDraft: Codable, Identifiable, Equatable {
    let id: UUID
    var original: String
    var polished: String?
    var text: String { polished ?? original }

    private static let spacedAlphabet = try? NSRegularExpression(pattern:
        #"^[0-9\p{Latin}\p{Cyrillic}\p{Greek}\p{Armenian}\p{Georgian}\p{Hebrew}\p{Arabic}\p{Devanagari}\p{Bengali}\p{Gurmukhi}\p{Gujarati}\p{Oriya}\p{Tamil}\p{Telugu}\p{Kannada}\p{Malayalam}\p{Sinhala}\p{Ethiopic}\p{Hangul}]"#)

    func insertion(before: String?, after: String?) -> String {
        func word(_ character: Character?) -> Bool {
            guard let character, character.isLetter || character.isNumber else { return false }
            let value = String(character)
            return Self.spacedAlphabet?.firstMatch(in: value, range: NSRange(value.startIndex..., in: value)) != nil
        }
        func separator(_ left: Character?, _ right: Character?) -> String {
            guard let left, word(right) else { return "" }
            return word(left) || ".,;:!?)]}…؟".contains(left) ? " " : ""
        }
        let left = before?.last, right = after?.first
        guard !text.isEmpty, !(word(left) && word(right)) else { return text }
        return separator(left, text.first) + text + separator(text.last, right)
    }
}

extension Array where Element == DictationDraft {
    mutating func save(_ draft: DictationDraft) {
        removeAll { $0.id == draft.id }
        insert(draft, at: 0)
    }
}

// Used only on a saved recording after Stop. Give Apple Speech short requests,
// preferentially ending at a pause. Every sample is accounted for in order.
struct DictationWindow {
    var frames = 0
    var lastVoice = 0
    var hasAudio = false

    mutating func add(frames count: Int, peak: Float, rate: Int) -> Bool {
        frames += count
        if peak > 0 { hasAudio = true }
        if peak > 0.002 { lastVoice = frames }
        if lastVoice > 0 { return frames - lastVoice >= rate * 3 / 4 || frames >= rate * 25 }
        return frames >= rate * 3
    }

    // Apple can return a final result before the end of the supplied audio.
    // Process the remaining voiced tail separately, making forward progress.
    func resumeFrame(after seconds: Double, rate: Int) -> Int? {
        guard seconds.isFinite, seconds > 0, seconds <= Double(frames) / Double(rate) else { return nil }
        let covered = Int((seconds * Double(rate)).rounded(.up))
        return covered >= max(1, rate / 10) && lastVoice - covered > rate / 2 ? covered : nil
    }
}
