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
        let row: UInt32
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
    private let followers: [String: String]
    private let pairs: EnglishPairs?
    private let contractions: [String: String]

    // These are deliberate shorthand. Offer the expansion without silently
    // changing an abbreviation on Space, even if the native checker objects.
    private static let shorthand = [
        "pls": "please", "plz": "please", "thx": "thanks", "ty": "thank you",
        "idk": "I don't know", "omw": "on my way", "lmk": "let me know",
        "brb": "be right back", "btw": "by the way", "imo": "in my opinion",
        "rn": "right now", "tbh": "to be honest", "msg": "message",
        "tmr": "tomorrow", "bday": "birthday", "nvm": "never mind",
        "lol": "laughing out loud", "omg": "oh my god", "ttyl": "talk to you later",
        "thnx": "thanks", "tysm": "thank you so much", "np": "no problem",
        "ikr": "I know right", "fyi": "for your information", "asap": "as soon as possible",
        "tmrw": "tomorrow", "sry": "sorry", "wya": "where are you", "hru": "how are you"
    ]

    static func loadBundled() -> EnglishTyping? {
        guard let data = uncompressed("en-US.tsv"), let tsv = String(data: data, encoding: .utf8) else { return nil }
        return EnglishTyping(tsv: tsv, pairData: uncompressed("english-pairs.bin"))
    }

    private static func uncompressed(_ resource: String) -> Data? {
        #if canImport(zlib)
        guard let url = Bundle.main.url(forResource: resource, withExtension: "gzip"),
              let file = gzopen(url.path, "rb") else { return nil }
        defer { gzclose(file) }
        var bytes = Data(), buffer = [UInt8](repeating: 0, count: 32_768)
        while bytes.count < 8_388_608 {
            let count = buffer.withUnsafeMutableBytes { gzread(file, $0.baseAddress, UInt32($0.count)) }
            if count < 0 { return nil }
            if count == 0 { return bytes }
            bytes.append(buffer, count: Int(count))
        }
        #endif
        return nil
    }

    init(tsv: String, pairData: Data? = nil) {
        var other = Set<String>()
        var followers = [String: String](), contractions = [String: String]()
        var words = [Entry](), index = [String: Int](), buckets = [Int: [Int]](), short = [Int]()
        let lines = tsv.split(separator: "\n")
        pairs = pairData.flatMap { EnglishPairs(data: $0, lexicon: tsv, lines: lines) }
        for (row, line) in lines.enumerated() {
            let fields = line.split(separator: "\t", maxSplits: 3, omittingEmptySubsequences: false)
            guard fields.count >= 2, let weight = Int(fields[1]) else { continue }
            let text = String(fields[0]), letters = Array(text.utf8)
            if fields.count == 4 {
                followers[text] = String(fields[3])
            }
            if text.contains("'") && Self.isContraction(text) {
                contractions[text.replacingOccurrences(of: "'", with: "")] =
                    fields.count >= 3 && !fields[2].isEmpty ? String(fields[2]) : text
            }
            guard weight >= 60, fields.count < 3 || fields[2].isEmpty,
                  (2...25).contains(letters.count), letters.allSatisfy({ (97...122).contains($0) }) else {
                other.insert(text)
                continue
            }
            let id = words.count
            index[text] = id
            words.append(Entry(text: text, letters: letters, weight: weight, mask: Self.mask(letters), row: UInt32(row)))
            if weight < 80 { continue }
            if letters.count < 5 { short.append(id) }
            else { for signature in Self.signatures(letters) { buckets[signature, default: []].append(id) } }
        }
        self.followers = followers
        self.contractions = contractions
        entries = words; indices = index; otherSpellings = other; self.buckets = buckets; self.short = short
        let rows = ["qwertyuiop", "asdfghjkl", "zxcvbnm"]
        var positions = Array(repeating: (0.0, 0.0), count: 26)
        for (y,row) in rows.enumerated() {
            for (x,letter) in row.utf8.enumerated() { positions[Int(letter)-97] = (Double(x) - Double(row.count) / 2, Double(y)) }
        }
        near = positions.map { a in positions.map { b in hypot(a.0-b.0, a.1-b.1) <= 1.5 } }
    }

    private static func isContraction(_ text: String) -> Bool {
        let parts = text.split(separator: "'")
        guard parts.count == 2 else { return false }
        switch parts[1] {
        case "t": return parts[0].hasSuffix("n")
        case "s": return ["it", "he", "she", "that", "there", "here", "where", "what",
                          "when", "who", "how", "let"].contains(parts[0])
        case "m", "ll", "re", "d", "ve":
            return ["i", "you", "we", "they", "he", "she", "it", "there", "that",
                    "who", "how", "what", "could", "would", "should", "might", "must"].contains(parts[0])
        default: return text == "y'all"
        }
    }

    // The fourth lexicon column covers phrases missing from the two-word
    // context table. Keep the more specific predictions in their original order.
    func predictions(after previous: String, context: [EnglishContext.Prediction]) -> [EnglishContext.Prediction] {
        let key = previous.lowercased().replacingOccurrences(of: "’", with: "'")
        guard let row = followers[key] else { return context }
        var result = context
        let keys = context.map { $0.word.lowercased() }
        for (rank, next) in row.split(separator: " ").enumerated() {
            let word = String(next), strength = max(6, 20 - rank * 2)
            if let index = keys.firstIndex(of: word.lowercased()) {
                if result[index].strength < strength {
                    result[index] = .init(word: result[index].word, strength: strength)
                }
            } else {
                result.append(.init(word: word, strength: strength))
            }
        }
        return result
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
        return indices[key] != nil || otherSpellings.contains(key) || Self.shorthand[key] != nil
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
                     context: [EnglishContext.Prediction] = [], previous: String = "") -> [String] {
        let key = word.lowercased()
        let pairs = self.pairs?.after(previous)
        var scored = [String: Int]()
        for (i, item) in native.enumerated() {
            scored[item] = max(weight(item), 83) - 5 * item.count + max(0, 12-i)
        }
        var bonuses = [String: Int]()
        var buffer = Array(repeating: 0, count: 3*28)
        let typed = Array(key.utf8)
        let canRepair = (3...12).contains(typed.count) && typed.allSatisfy { (97...122).contains($0) }
        for (rank, candidate) in context.enumerated() {
            let w = candidate.word.lowercased()
            let bonus = candidate.strength * 2 + max(0, 26 - rank * 3)
            bonuses[w] = max(bonuses[w] ?? 0, bonus)
            guard w != key else { continue }
            var cost = 0
            if !w.hasPrefix(key) {
                // A likely continuation is still useful after a mistap, even
                // when the literal prefix happens to begin another real word.
                let short = typed.count == 2 && rank < 3 && candidate.strength >= 10 &&
                    typed.first == w.utf8.first && typed.allSatisfy { (97...122).contains($0) }
                guard (canRepair && candidate.strength >= 10) || short, w.utf8.count > typed.count else { continue }
                let letters = Array(w.utf8)
                guard letters.allSatisfy({ (97...122).contains($0) }) else { continue }
                var best = Int.max
                let start = short ? typed.count : typed.count - 1
                let end = min(typed.count + 1, short ? letters.count : letters.count - 1)
                for length in start...end {
                    best = min(best, distance(typed, Array(letters.prefix(length)), limit: 1, buffer: &buffer))
                }
                guard best <= 512 + 60 else { continue }
                cost = 30 + (best - 512) / 2
            }
            let evidence = candidate.strength >= 8 ? 184 : 112
            scored[candidate.word] = max(scored[candidate.word] ?? Int.min,
                max(weight(w), evidence) - 5 * w.count + bonus - cost)
        }
        var local = [(text: String, score: Int)]()
        var i = prefixIndex(key)
        while i < entries.count && entries[i].text.hasPrefix(key) {
            let entry = entries[i]
            var score = entry.weight - 5 * entry.letters.count + (bonuses[entry.text] ?? 0)
            if let pairs, local.count < 12 || score + 40 > local[11].score {
                score += EnglishPairs.bonus(pairs, word: entry.row)
            }
            if entry.text != key, local.count < 12 || score > local[11].score {
                let slot = local.firstIndex { $0.score < score } ?? local.endIndex
                local.insert((entry.text, score), at: slot)
                if local.count > 12 { local.removeLast() }
            }
            i += 1
        }
        for (text, score) in local { scored[text] = max(score, scored[text] ?? Int.min) }
        if canRepair && !recognizes(key) && (local.first?.score ?? 0) + 5 * typed.count < 100 {
            let penalty = local.isEmpty ? 0 : 44
            for (text, score) in fuzzyCompletions(typed, pairs: pairs) {
                scored[text] = max(scored[text] ?? Int.min, score - penalty)
            }
        }
        return scored.keys.sorted {
            let a = scored[$0]!, b = scored[$1]!
            return a != b ? a > b : $0 < $1
        }.prefix(12).map { $0 }
    }

    /// Recover a single mistap inside an unfinished prefix. These are tap-only options.
    private func fuzzyCompletions(_ typed: [UInt8], pairs: ArraySlice<UInt32>?) -> [String: Int] {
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
            let duplicate = i > 0 && typed[i] == typed[i-1]
            if shorter.count >= 3 || duplicate { offer(shorter, cost: duplicate ? 12 : 34) }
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
                if entry.letters.count > max(prefix.utf8.count, typed.count) {
                    let lift = pairs.map { EnglishPairs.bonus($0, word: entry.row) } ?? 0
                    let score = entry.weight - cost - 5 * entry.letters.count + lift
                    if score + 5 * typed.count >= 60 { found[entry.text] = max(score, found[entry.text] ?? Int.min) }
                }
                i += 1
            }
        }
        return found
    }

    func prefersCompletions(for word: String, among choices: [String]) -> Bool {
        let key = word.lowercased()
        guard Self.shorthand[key] == nil, contractions[key] == nil,
              word.count >= 2, weight(key) < 83, let first = choices.first,
              first.lowercased().hasPrefix(word.lowercased()) else { return false }
        return weight(first) - 5 * (first.count - word.count) >= 90
    }

    func matches(_ word: String, known: Bool, guesses: [String],
                 context: [EnglishContext.Prediction] = [], model: EnglishContext? = nil) -> Matches {
        let key = word.lowercased()
        if let expansion = Self.shorthand[key] {
            return Matches(guesses: [expansion] + guesses, leading: 1, automatic: false)
        }
        if let contraction = contractions[key] {
            // "its", "were" and "ill" all have legitimate literal uses.
            let automatic = !known && !recognizes(key)
            return Matches(guesses: [contraction] + guesses, leading: 1, automatic: automatic)
        }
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
        let bonuses = Dictionary(context.map { ($0.word.lowercased(), $0.strength) }, uniquingKeysWith: max)
        var choices = [(text: String, score: Int, base: Int, edits: Int, penalty: Int, split: Bool)]()
        var buffer = Array(repeating: 0, count: 3*28)
        for id in ids {
            let entry = entries[id]
            guard abs(entry.letters.count-typed.count) <= limit,
                (mask & ~entry.mask).nonzeroBitCount <= limit, (entry.mask & ~mask).nonzeroBitCount <= limit else { continue }
            let cost = distance(typed, entry.letters, limit: limit, buffer: &buffer)
            let edits = cost / 512, penalty = cost % 512
            guard edits > 0, edits <= limit else { continue }
            let score = entry.weight - penalty + (nativeBonus[entry.text] ?? 0)
            choices.append((entry.text,score + (bonuses[entry.text] ?? 0),score,edits,penalty,false))
        }
        // Compare a missed space with complete words. Phrase evidence must
        // support an automatic split. Frequency alone is only a tap suggestion.
        if typed.count >= 5 {
            for cut in 1...(typed.count - 2) {
                let left = String(key.prefix(cut)), right = String(key.dropFirst(cut))
                let a = left == "a" || left == "i" ? 206 : weight(left), b = weight(right)
                guard min(a,b) >= 100 else { continue }
                let strength = model?.after("", left).first { $0.word == right }?.strength ?? 0
                let common = followers[left]?.split(separator: " ").contains { $0 == right } == true
                let evidence = max(strength, common ? 16 : 0)
                if typed.count < 7 && evidence < 6 { continue }
                // A rare accidental division of a misspelling should stay
                // behind a plausible spelling, even if both halves exist.
                let weak = evidence == 0 && min(a,b) < 120
                let score = min(a,b) - (weak ? 175 : 65) + evidence * 2
                let phrase = (left == "i" ? "I" : left) + " " + right
                let supported = evidence >= (typed.count >= 7 ? 14 : 24) && min(a,b) >= 120
                choices.append((phrase, score, score, 0, 0, supported))
            }
        }
        // Keep native contraction guesses and names outside the compact frequency list.
        if let first = guesses.first, indices[first.lowercased()] == nil,
           !first.contains(" "), Typing.replacement(for: word, guesses: [first]) != nil {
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
        let safe: Bool
        if best.text.contains(" ") {
            safe = best.split && !completing && lead >= 28
        } else if best.edits == 1 {
            let obvious = best.penalty <= 24 && best.base >= 53
            let anchored = best.text.first == key.first && best.text.last == key.last
            let frequent = weight(best.text) >= 145
            let internalSlip = typed.count >= 8 || (anchored && typed.count >= (frequent ? 6 : 7))
            let strongContext = anchored && typed.count >= 4 && (bonuses[best.text] ?? 0) >= 12
            let mistap = (internalSlip || strongContext) && best.penalty <= 60 && best.base >= 58 &&
                lead >= 32 && best.text.utf8.count >= typed.count
            let capital = word.first?.isUppercase == true
            let doubled = best.penalty == 22 && best.base >= 122 && best.text.utf8.count > typed.count
            safe = lead >= 18 && ((appleAgrees && best.base >= 53) ||
                ((!completing || doubled) && (!capital || best.base >= 130) && (obvious || mistap)))
        } else {
            safe = (appleAgrees || (!completing && word.first?.isUppercase != true)) &&
                best.edits == 2 && typed.count >= 7 && best.penalty <= 128 && lead >= 28 &&
                (appleAgrees || !choices.contains(where: { $0.edits == 1 })) &&
                best.text.first == key.first && best.text.last == key.last
        }
        let top = choices.prefix(6).map(\.text)
        let weak = best.edits >= 2 && best.base < 64
        return Matches(guesses: top + guesses.filter { !top.contains($0.lowercased()) }, leading: weak ? 0 : min(2,top.count),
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
