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

/// Sparse rows of the same WBP1 word-pair table as Android. Positions refer to
/// lines in the original lexicon, before the spelling index filters entries.
struct EnglishPairs {
    private let ranges: [String: Range<Int>]
    private let packed: [UInt32]

    init?(data: Data, lexicon: String, lines: [Substring]) {
        guard data.count >= 16, data.count <= 4_000_016, data.count.isMultiple(of: 4) else { return nil }
        let values = data.withUnsafeBytes { (raw: UnsafeRawBufferPointer) in
            stride(from: 0, to: raw.count, by: 4).map {
                UInt32(bigEndian: raw.loadUnaligned(fromByteOffset: $0, as: UInt32.self))
            }
        }
        guard values[0] == 0x57425031, values[2] == lines.count, (1...500_000).contains(values[3]),
              values[1] == Self.checksum(lexicon) else { return nil }
        var rows = [String: Range<Int>]()
        var row = -1, start = 0, last = -1, count = 0
        func finish(_ end: Int) {
            let key = String(lines[row].prefix { $0 != "\t" })
            rows[key] = start..<end
        }
        for i in 4..<values.count {
            let value = values[i]
            if value & 0x80000000 != 0 {
                if row >= 0 { finish(i) }
                let next = Int(value & 0x7fffffff)
                guard next > row, next < lines.count else { return nil }
                row = next
                start = i + 1
                last = -1
            } else {
                let word = Int(value >> 8)
                guard row >= 0, word > last, word < lines.count, value & 255 <= 40 else { return nil }
                count += 1
                last = word
            }
        }
        guard count == values[3], start < values.count else { return nil }
        finish(values.count)
        packed = values
        ranges = rows
    }

    // Standard CRC-32, also available to the portable Foundation test target.
    private static func checksum(_ text: String) -> UInt32 {
        let table = (0..<256).map { value -> UInt32 in
            var crc = UInt32(value)
            for _ in 0..<8 { crc = crc & 1 == 0 ? crc >> 1 : (crc >> 1) ^ 0xedb88320 }
            return crc
        }
        var crc = UInt32.max
        for byte in text.utf8 { crc = table[Int((crc ^ UInt32(byte)) & 255)] ^ (crc >> 8) }
        return ~crc
    }

    func after(_ word: String) -> ArraySlice<UInt32>? {
        let key = word.lowercased().replacingOccurrences(of: "’", with: "'")
        guard let range = ranges[key] else { return nil }
        return packed[range]
    }

    static func bonus(_ row: ArraySlice<UInt32>, word: UInt32) -> Int {
        var lo = row.startIndex, hi = row.endIndex
        while lo < hi {
            let mid = (lo + hi) / 2
            let id = row[mid] >> 8
            if id < word { lo = mid + 1 }
            else if id > word { hi = mid }
            else { return Int(row[mid] & 255) }
        }
        return 0
    }
}
