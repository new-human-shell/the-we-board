import Foundation
#if canImport(zlib)
import zlib
#endif

/// Local supplement to UITextChecker. All entries are read from the same frequency list as Android.
final class EnglishTyping {
    private struct Entry {
        let text: String
        let letters: [UInt8]
        let weight: Int
        let mask: UInt32
    }
    struct Matches {
        let guesses: [String]
        let leading: Int
        let automatic: Bool
    }

    private let entries: [Entry]
    private let indices: [String: Int]
    private let otherSpellings: Set<String>
    private let buckets: [Int: [Int]]
    private let short: [Int]
    private let near: [[Bool]]

    static func loadBundled() -> EnglishTyping? {
        #if canImport(zlib)
        guard let url = Bundle.main.url(forResource: "en-US.tsv", withExtension: "gzip"),
              let file = gzopen(url.path, "rb") else { return nil }
        defer { gzclose(file) }
        var bytes = Data(), buffer = [UInt8](repeating: 0, count: 32_768)
        while bytes.count < 8_388_608 {
            let count = buffer.withUnsafeMutableBytes { gzread(file, $0.baseAddress, UInt32($0.count)) }
            if count < 0 { return nil }
            if count == 0 { return String(data: bytes, encoding: .utf8).map(EnglishTyping.init(tsv:)) }
            bytes.append(buffer, count: Int(count))
        }
        #endif
        return nil
    }

    init(tsv: String) {
        var other = Set<String>()
        var words = [Entry](), index = [String: Int](), buckets = [Int: [Int]](), short = [Int]()
        for line in tsv.split(separator: "\n") {
            let fields = line.split(separator: "\t", maxSplits: 3, omittingEmptySubsequences: false)
            guard fields.count >= 2, let weight = Int(fields[1]) else { continue }
            let text = String(fields[0]), letters = Array(text.utf8)
            guard weight >= 60, fields.count < 3 || fields[2].isEmpty,
                  (2...25).contains(letters.count), letters.allSatisfy({ (97...122).contains($0) }) else {
                other.insert(text)
                continue
            }
            let id = words.count
            index[text] = id
            words.append(Entry(text: text, letters: letters, weight: weight, mask: Self.mask(letters)))
            if weight < 80 { continue }
            if letters.count < 5 { short.append(id) }
            else { for signature in Self.signatures(letters) { buckets[signature, default: []].append(id) } }
        }
        entries = words; indices = index; otherSpellings = other; self.buckets = buckets; self.short = short
        let rows = ["qwertyuiop", "asdfghjkl", "zxcvbnm"]
        var positions = Array(repeating: (0.0, 0.0), count: 26)
        for (y,row) in rows.enumerated() {
            for (x,letter) in row.utf8.enumerated() { positions[Int(letter)-97] = (Double(x) - Double(row.count) / 2, Double(y)) }
        }
        near = positions.map { a in positions.map { b in hypot(a.0-b.0, a.1-b.1) <= 1.5 } }
    }

    private static func mask(_ letters: [UInt8]) -> UInt32 {
        letters.reduce(0) { $0 | (1 << UInt32($1 - 97)) }
    }

    /// Two errors in the first five keys still leave a three-letter subsequence in common.
    private static func signatures(_ letters: [UInt8]) -> Set<Int> {
        let length = min(5,letters.count)
        var keys = Set<Int>()
        guard length >= 3 else { return keys }
        for i in 0..<(length-2) {
            for j in (i+1)..<(length-1) {
                for k in (j+1)..<length {
                    keys.insert((Int(letters[i])*26 + Int(letters[j]))*26 + Int(letters[k]))
                }
            }
        }
        return keys
    }

    private func weight(_ word: String) -> Int {
        indices[word.lowercased()].map { entries[$0].weight } ?? 0
    }

    func recognizes(_ word: String) -> Bool {
        let key = word.lowercased()
        return indices[key] != nil || otherSpellings.contains(key)
    }

    private func prefixIndex(_ key: String) -> Int {
        var first = 0, end = entries.count
        while first < end {
            let mid = (first + end) / 2
            if entries[mid].text < key { first = mid + 1 } else { end = mid }
        }
        return first
    }

    func completions(_ native: [String], for word: String,
                     context: [EnglishContext.Prediction] = []) -> [String] {
        let key = word.lowercased()
        var scored = [String: Int]()
        for (i, item) in native.enumerated() {
            scored[item] = max(weight(item), 83) - 6 * item.count + max(0, 12-i)
        }
        let bonuses = Dictionary(uniqueKeysWithValues: context.map { ($0.word.lowercased(), $0.strength) })
        for candidate in context {
            let w = candidate.word.lowercased()
            if w != key && w.hasPrefix(key) {
                scored[candidate.word] = max(scored[candidate.word] ?? Int.min,
                    max(weight(w), 88) - 6 * w.count + candidate.strength)
            }
        }
        var local = [(text: String, score: Int)]()
        var i = prefixIndex(key)
        while i < entries.count && entries[i].text.hasPrefix(key) {
            let entry = entries[i]
            let score = entry.weight - 6 * entry.letters.count + (bonuses[entry.text] ?? 0)
            if entry.text != key, local.count < 12 || score > local[11].score {
                let slot = local.firstIndex { $0.score < score } ?? local.endIndex
                local.insert((entry.text, score), at: slot)
                if local.count > 12 { local.removeLast() }
            }
            i += 1
        }
        for (text, score) in local { scored[text] = max(score, scored[text] ?? Int.min) }
        if local.isEmpty && scored.isEmpty && !recognizes(key) {
            for (text, score) in fuzzyCompletions(key) { scored[text] = score }
        }
        return scored.keys.sorted {
            let a = scored[$0]!, b = scored[$1]!
            return a != b ? a > b : $0 < $1
        }.prefix(12).map { $0 }
    }

    /// Recover a single mistap inside an unfinished prefix. These are tap-only options.
    private func fuzzyCompletions(_ key: String) -> [String: Int] {
        let typed = Array(key.utf8)
        guard (4...12).contains(typed.count), typed.allSatisfy({ (97...122).contains($0) }) else { return [:] }
        var prefixes = [String: Int]()
        func offer(_ letters: [UInt8], cost: Int) {
            let variant = String(decoding: letters, as: UTF8.self)
            prefixes[variant] = min(cost, prefixes[variant] ?? Int.max)
        }
        for i in typed.indices {
            if i > 0 && typed[i] != typed[i-1] {
                var letters = typed
                letters.swapAt(i-1, i)
                offer(letters, cost: 13)
            }
            var shorter = typed
            shorter.remove(at: i)
            offer(shorter, cost: i > 0 && typed[i] == typed[i-1] ? 12 : 25)
            for letter in UInt8(97)...UInt8(122) {
                if letter != typed[i] && near[Int(letter)-97][Int(typed[i])-97] {
                    var letters = typed
                    letters[i] = letter
                    offer(letters, cost: 20)
                }
                // Appending an extra untyped letter would just repeat normal prefix search.
                var longer = typed
                longer.insert(letter, at: i)
                offer(longer, cost: 24)
            }
        }
        var found = [String: Int]()
        for (prefix, cost) in prefixes {
            var i = prefixIndex(prefix)
            let end = min(entries.count, i + 64)
            while i < end && entries[i].text.hasPrefix(prefix) {
                let entry = entries[i]
                if entry.letters.count >= max(prefix.utf8.count + 1, typed.count + 2) {
                    let score = entry.weight - cost - 6 * (entry.letters.count - typed.count)
                    if score >= 64 { found[entry.text] = max(score, found[entry.text] ?? Int.min) }
                }
                i += 1
            }
        }
        return found
    }

    func prefersCompletions(for word: String, among choices: [String]) -> Bool {
        guard word.count >= 2, word.count <= 5, weight(word) < 83, let first = choices.first else { return false }
        return weight(first) - 6 * (first.count - word.count) >= 110
    }

    func matches(_ word: String, known: Bool, guesses: [String],
                 context: [EnglishContext.Prediction] = []) -> Matches {
        let key = word.lowercased()
        let typed = Array(key.utf8)
        guard !known, !recognizes(key), (3...22).contains(typed.count),
              typed.allSatisfy({ (97...122).contains($0) }) else {
            return Matches(guesses: guesses, leading: 0, automatic: !known && !recognizes(key))
        }
        let limit = typed.count >= 8 ? 3 : 2
        // Include lower-frequency native guesses in the local ranking.
        var ids = Set(guesses.compactMap { indices[$0.lowercased()] })
        if typed.count <= 6 { ids.formUnion(short) }
        for signature in Self.signatures(typed) { ids.formUnion(buckets[signature] ?? []) }
        let native = Array(guesses.prefix(10))
        var nativeBonus = [String: Int]()
        for (i, guess) in native.enumerated() { nativeBonus[guess.lowercased()] = max(0, 16 - 3*i) }
        let mask = Self.mask(typed)
        let bonuses = Dictionary(uniqueKeysWithValues: context.map { ($0.word.lowercased(), $0.strength / 2) })
        var choices = [(text: String, score: Int, base: Int, edits: Int, penalty: Int)]()
        var buffer = Array(repeating: 0, count: 3*28)
        for id in ids {
            let entry = entries[id]
            guard abs(entry.letters.count-typed.count) <= limit,
                (mask & ~entry.mask).nonzeroBitCount <= limit, (entry.mask & ~mask).nonzeroBitCount <= limit else { continue }
            let cost = distance(typed, entry.letters, limit: limit, buffer: &buffer)
            let edits = cost / 512, penalty = cost % 512
            guard edits > 0, edits <= limit else { continue }
            let score = entry.weight - penalty + (nativeBonus[entry.text] ?? 0)
            choices.append((entry.text,score + (bonuses[entry.text] ?? 0),score,edits,penalty))
        }
        // Keep native contraction guesses and names outside the compact frequency list.
        if let first = guesses.first, indices[first.lowercased()] == nil,
           Typing.replacement(for: word, guesses: [first]) != nil {
            return Matches(guesses: guesses, leading: 1, automatic: true)
        }
        choices.sort { a,b in a.score != b.score ? a.score > b.score : a.text < b.text }
        guard let best = choices.first else { return Matches(guesses: guesses, leading: 0, automatic: false) }
        // Context may promote a suggestion. Automatic replacement still needs its original margin.
        let runnerUp = choices.dropFirst().map(\.base).max()
        let lead = runnerUp.map { best.base - $0 } ?? Int.max
        let appleAgrees = best.text == guesses.first?.lowercased()
        let prefix = prefixIndex(key)
        let completing = prefix < entries.count && entries[prefix].text.hasPrefix(key)
        let plausible = appleAgrees || (!completing && word.first?.isUppercase != true &&
            (best.penalty <= 24 || best.edits > 1))
        let safe = plausible && (best.edits == 1 ? (best.base >= 53 && lead >= 18) :
            (best.edits == 2 && typed.count >= 7 && best.penalty <= 128 && lead >= 28 &&
             (appleAgrees || !choices.contains(where: { $0.edits == 1 })) &&
             best.text.first == key.first && best.text.last == key.last))
        let top = choices.prefix(6).map(\.text)
        return Matches(guesses: top + guesses.filter { !top.contains($0.lowercased()) }, leading: min(2,top.count),
                       automatic: safe && !(typed.count <= 4 && typed[0] == typed[1]))
    }

    /// High bits count edits; low bits compare keyboard distance, swaps and repeated letters.
    private func distance(_ typed: [UInt8], _ word: [UInt8], limit: Int, buffer: inout [Int]) -> Int {
        let edit = 512, far = 2048, n = word.count
        var older = 0, prev = 28, row = 56
        for j in 0...n { buffer[prev+j] = j*(edit+60) }
        for i in 1...typed.count {
            let first = max(1,i-limit), last = min(n,i+limit), letter = typed[i-1]
            buffer[row+first-1] = first == 1 ? i*(edit+60) : far
            if last < n { buffer[row+last+1] = far }
            var best = far
            let deletion = edit + (i > 1 && typed[i-2] == letter ? 22 : 60)
            for j in first...last {
                let actual = word[j-1]
                let insertion = edit + (j > 1 && word[j-2] == actual ? 22 : 60)
                let replacement = letter == actual ? 0 : edit + (near[Int(letter)-97][Int(actual)-97] ? 37 : 83)
                var cost = min(buffer[prev+j]+deletion, buffer[row+j-1]+insertion, buffer[prev+j-1]+replacement)
                if i > 1 && j > 1 && typed[i-2] == actual && letter == word[j-2] {
                    cost = min(cost,buffer[older+j-2]+edit+24)
                }
                buffer[row+j] = cost
                best = min(best,cost)
            }
            if best >= (limit+1)*edit { return far }
            (older,prev,row) = (prev,row,older)
        }
        return buffer[prev+n]
    }
}
