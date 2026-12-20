import Foundation

enum Typing {
    static func word(before: String, after: String) -> String? {
        // Work only on whole English words. Avoid changing identifiers, addresses,
        // numbers, or the first half of a word after the cursor moves.
        guard after.first.map({ $0.isWhitespace || ".,!?:;)]}".contains($0) }) ?? true else { return nil }
        let word = String(before.reversed().prefix { $0.isASCII && $0.isLetter }.reversed())
        guard (1...32).contains(word.count) else { return nil }
        if let previous = before.dropLast(word.count).last,
            !previous.isWhitespace && !"([{\"“".contains(previous)
        {
            return nil
        }
        return word
    }

    static func startsSentence(_ before: String) -> Bool {
        guard let last = before.last else { return true }
        guard last.isWhitespace else { return false }
        let previous = before.reversed().first { !$0.isWhitespace || $0.isNewline }
        return previous.map { $0.isNewline || ".!?".contains($0) } ?? true
    }

    static func replacement(for word: String, guesses: [String]) -> String? {
        guard word.count >= 3, word.dropFirst() == word.dropFirst().lowercased(),
            let guess = guesses.first, guess.allSatisfy({ $0.isASCII && ($0.isLetter || $0 == "'") }),
            oneEdit(Array(word.lowercased()), Array(guess.lowercased()))
        else { return nil }
        return word.first?.isUppercase == true ? guess.prefix(1).uppercased() + guess.dropFirst() : guess
    }

    private static func oneEdit(_ a: [Character], _ b: [Character]) -> Bool {
        if a.count > b.count { return oneEdit(b, a) }
        guard b.count - a.count <= 1 else { return false }
        let i = a.indices.first { a[$0] != b[$0] } ?? a.count
        if a.count < b.count { return a[i...] == b[(i + 1)...] }
        guard i < a.count else { return false }
        if a[(i + 1)...] == b[(i + 1)...] { return true }
        return i + 1 < a.count && a[i] == b[i + 1] && a[i + 1] == b[i]
            && a[(i + 2)...] == b[(i + 2)...]
    }

    static func suggestions(
        word: String, guesses: [String], completions: [String],
        shortcuts: [String]
    ) -> [String] {
        var items = [String]()
        for item in guesses + completions where item.lowercased() != word.lowercased() {
            if !items.contains(item) { items.append(item) }
            if items.count == (shortcuts.isEmpty ? 3 : 2) { break }
        }
        for shortcut in shortcuts where !items.contains(shortcut) {
            items.append(shortcut)
            if items.count == 3 { break }
        }
        return items
    }
}
