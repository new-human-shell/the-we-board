import Foundation

enum Typing {
    static func word(before: String, after: String) -> String? {
        // Limit replacements to whole English words, including contractions.
        guard after.first.map({ $0.isWhitespace || ".,!?:;)]}".contains($0) }) ?? true else { return nil }
        let word = String(before.reversed().prefix {
            ($0.isASCII && $0.isLetter) || $0 == "'" || $0 == "’"
        }.reversed())
        guard (1...32).contains(word.count), word.first?.isLetter == true,
            word.last?.isLetter == true
        else { return nil }
        if let previous = before.dropLast(word.count).last,
            !previous.isWhitespace && !"([{\"“".contains(previous)
        {
            return nil
        }
        return word
    }

    struct Input: Equatable {
        let word: String
        let previous: String
        let older: String
    }

    /// Inspect at most two words in this clause, with no state shared between editors.
    static func input(before: String, after: String) -> Input? {
        let query = word(before: before, after: after) ?? ""
        if query.isEmpty {
            guard before.last == " ", after.isEmpty || after.first?.isWhitespace == true else { return nil }
        }
        var head = before.dropLast(query.count).suffix(100)
        func popWord() -> String {
            guard head.last == " " else { return "" }
            while head.last == " " { head = head.dropLast() }
            guard let token = word(before: String(head), after: "") else { return "" }
            head = head.dropLast(token.count)
            return token
        }
        let previous = popWord()
        if query.isEmpty && previous.isEmpty { return nil }
        return Input(word: query, previous: previous, older: previous.isEmpty ? "" : popWord())
    }

    static func startsSentence(_ before: String) -> Bool {
        guard let last = before.last else { return true }
        guard last.isWhitespace else { return false }
        let previous = before.reversed().first { !$0.isWhitespace || $0.isNewline }
        return previous.map { $0.isNewline || ".!?".contains($0) } ?? true
    }

    private static func matchCase(_ candidate: String, to word: String) -> String {
        if word.count > 1 && word == word.uppercased() { return candidate.uppercased() }
        if word.first?.isUppercase == true { return candidate.prefix(1).uppercased() + candidate.dropFirst() }
        return candidate
    }

    static func replacement(for word: String, guesses: [String]) -> String? {
        if word == "i" { return "I" }
        guard word.count >= 3, word.dropFirst() == word.dropFirst().lowercased(),
            let guess = guesses.first, (1...34).contains(guess.count),
            guess.allSatisfy({ ($0.isASCII && $0.isLetter) || $0 == "'" || $0 == "’" })
        else { return nil }
        let distance = editDistance(word, guess)
        guard distance > 0 && distance <= (word.count >= 6 ? 2 : 1) else { return nil }
        return matchCase(guess, to: word)
    }

    // Adjacent transpositions count as one mistap. Only the system checker's
    // most probable guess is considered for automatic replacement.
    private static func editDistance(_ first: String, _ second: String) -> Int {
        let a = Array(first.lowercased()), b = Array(second.lowercased())
        var previous = Array(0...b.count)
        var older = previous
        for (i, letter) in a.enumerated() {
            var row = [i + 1]
            for (j, other) in b.enumerated() {
                var cost = min(previous[j] + (letter == other ? 0 : 1), previous[j + 1] + 1, row[j] + 1)
                if i > 0 && j > 0 && letter == b[j - 1] && a[i - 1] == other {
                    cost = min(cost, older[j - 1] + 1)
                }
                row.append(cost)
            }
            older = previous
            previous = row
        }
        return previous[b.count]
    }

    struct Suggestions {
        let items: [String]
        let standard: Set<String>

        func shouldAddSpace(afterAccepting title: String, following: String?) -> Bool {
            standard.contains(title) && (following?.isEmpty ?? true) && title.last?.isWhitespace == false
        }
    }

    struct InsertedSpace {
        let document: UUID
        let suffix: String

        func canReplace(with punctuation: String, in id: UUID, before: String?, after: String?) -> Bool {
            [".", ",", "!", "?", ";", ":"].contains(punctuation) && id == document &&
                before?.hasSuffix(suffix) == true && (after?.isEmpty ?? true)
        }
    }

    static func suggestions(word: String, known: Bool, guesses: [String], completions: [String], shortcuts: [String],
                            leadingGuesses: Int = 0, allowAutomatic: Bool = true, preferCompletions: Bool = false) -> Suggestions {
        let close = (allowAutomatic || word == "i") ? replacement(for: word, guesses: guesses).map { [$0] } ?? [] : []
        var standard = [String]()
        var seen = Set<String>()
        // Keep a likely correction and an actual completion reachable together.
        let leading = guesses.prefix(preferCompletions ? 0 : (completions.isEmpty ? leadingGuesses : min(leadingGuesses, 1)))
        for item in close + leading + completions + guesses where !item.isEmpty {
            let display = matchCase(item, to: word)
            if display != word && seen.insert(display.lowercased()).inserted { standard.append(display) }
        }
        if known && close.isEmpty && (word.count > 1 || ["a", "i"].contains(word.lowercased())) {
            standard.removeAll { $0.lowercased() == word.lowercased() }
            // A short word like "he" often starts a longer one.
            let slot = preferCompletions ? 2 : (word.count <= 2 ? 1 : 0)
            standard.insert(word, at: min(slot, standard.count))
        }
        // Preserve case-sensitive custom outputs. They can intentionally differ
        // only in case or expand into phrases and other writing systems.
        var outputs = Set(standard)
        let custom = shortcuts.filter { !$0.isEmpty && outputs.insert($0).inserted }
        return Suggestions(items: Array(standard.prefix(2)) + custom + Array(standard.dropFirst(2)), standard: Set(standard))
    }

    static func bundledShortcuts(_ source: String) -> [String: [String]] {
        var result = [String: [String]]()
        for line in source.split(whereSeparator: \.isNewline) where line.first != "#" {
            let parts = line.split(separator: "\t", maxSplits: 2, omittingEmptySubsequences: false)
            guard parts.count >= 2, !parts[0].isEmpty, !parts[1].isEmpty else { continue }
            let key = parts[0].lowercased()
            result[key, default: []].append(String(parts[1]))
        }
        return result
    }
}
