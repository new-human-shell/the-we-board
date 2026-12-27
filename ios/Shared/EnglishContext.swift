import Foundation

/// Sorted on-disk rows shared with Android. Index the rows once, decode only the requested context.
struct EnglishContext {
    struct Prediction {
        let word: String
        let strength: Int
    }

    private let table: Data
    private let offsets: [Int32]

    static func loadBundled() -> EnglishContext? {
        Bundle.main.url(forResource: "english-context", withExtension: "tsv")
            .flatMap { try? Data(contentsOf: $0, options: .mappedIfSafe) }
            .flatMap(EnglishContext.init)
    }

    init?(table: Data) {
        guard table.count <= 5 * 1024 * 1024 else { return nil }
        self.table = table
        offsets = table.withUnsafeBytes { (raw: UnsafeRawBufferPointer) in
            var starts = [Int32]()
            if raw.count > 0 { starts.append(0) }
            for i in 0..<max(0, raw.count - 1) where raw[i] == 10 {
                starts.append(Int32(i + 1))
            }
            return starts
        }
    }

    func after(_ older: String, _ previous: String) -> [Prediction] {
        func folded(_ word: String) -> String {
            let key = word.replacingOccurrences(of: "’", with: "'").lowercased()
            return key.utf8.count <= 30 && key.utf8.allSatisfy { $0 == 39 || (97...122).contains($0) } ? key : ""
        }
        let last = folded(previous)
        guard !last.isEmpty else { return [] }
        let first = folded(older)
        let row = (!first.isEmpty ? find(first + " " + last) : nil) ?? find(last)
        guard let i = row else { return [] }
        let end = i + 1 < offsets.count ? Int(offsets[i + 1]) : table.count
        let data = table[Int(offsets[i])..<end]
        guard let tab = data.firstIndex(of: 9) else { return [] }
        return String(decoding: data[(tab+1)...], as: UTF8.self)
            .split(whereSeparator: { $0.isWhitespace })
            .compactMap { pair in
                guard let colon = pair.firstIndex(of: ":"), colon > pair.startIndex,
                      let strength = Int(pair[pair.index(after: colon)...]),
                      (1...32).contains(strength) else { return nil }
                return Prediction(word: String(pair[..<colon]), strength: strength)
            }
    }

    private func find(_ key: String) -> Int? {
        let bytes = Array(key.utf8)
        return table.withUnsafeBytes { (raw: UnsafeRawBufferPointer) in
            var lo = 0, hi = offsets.count
            while lo < hi {
                let mid = (lo + hi) / 2
                var offset = Int(offsets[mid])
                var diff = 0
                for letter in bytes {
                    if offset == raw.count || raw[offset] == 9 { diff = -1; break }
                    diff = Int(raw[offset]) - Int(letter)
                    if diff != 0 { break }
                    offset += 1
                }
                if diff == 0 {
                    if offset < raw.count && raw[offset] == 9 { return mid }
                    diff = 1
                }
                if diff < 0 { lo = mid + 1 } else { hi = mid }
            }
            return nil
        }
    }
}
