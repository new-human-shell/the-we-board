import Foundation

/// The keys are the v2 dictionary's language tags. Personal shortcuts stay separate.
struct ScriptAxis: Identifiable {
    let id: String
    let name: String

    static let inputs: [ScriptAxis] = [
        .init(id: "english", name: "English"), .init(id: "korean", name: "Korean"),
        .init(id: "pinyin", name: "Pinyin"), .init(id: "romaji", name: "Rōmaji"),
        .init(id: "sumerian", name: "Sumerian"), .init(id: "egyptian", name: "Egyptian"),
        .init(id: "proto_sinaitic", name: "Proto-Sinaitic"), .init(id: "paleo_hebrew", name: "Paleo-Hebrew")
    ]

    static let outputs: [ScriptAxis] = [
        .init(id: "hangul", name: "Hangul"), .init(id: "hanzi", name: "Hanzi"),
        .init(id: "kanji", name: "Kanji"), .init(id: "cuneiform", name: "Cuneiform"),
        .init(id: "egyptian", name: "Egyptian"), .init(id: "proto_sinaitic", name: "Proto-Sinaitic"),
        .init(id: "paleo_hebrew", name: "Paleo-Hebrew"), .init(id: "other", name: "Other")
    ]

    var row: Set<String> { Set(Self.outputs.map { id + ">" + $0.id }) }
    var column: Set<String> {
        var pairs = Set(Self.inputs.map { $0.id + ">" + id })
        if id == "cuneiform" { pairs.insert("book_sumerian>cuneiform") }
        return pairs
    }
}

struct ScriptIndex {
    private(set) var exact = [String: [String]]()
    private var completions = [String: [String]]()
    private var previews = [String: Set<String>]()

    func matches(_ key: String) -> [String] {
        (exact[key] ?? []) + (completions[key] ?? [])
    }

    /// A Hangul reading can also be English without punctuation or a space.
    /// Non-Korean exact mappings and personal shortcuts still protect the trigger.
    func allowsCorrection(of word: String, to correction: String) -> Bool {
        let key = word.lowercased()
        guard let outputs = exact[key], word != "i" else { return true }
        let spelling = correction.lowercased().filter { $0 != "'" && $0 != " " }
        return spelling == key && correction.count == word.count + 1 && outputs.allSatisfy {
            $0.unicodeScalars.allSatisfy { (0xAC00...0xD7A3).contains($0.value) || (0x3130...0x318F).contains($0.value) }
        }
    }

    func usesEarlyLetter(_ value: String, for key: String) -> Bool {
        previews[key]?.contains(value) == true
    }

    private static func inferred(_ key: String, _ value: String) -> [String] {
        guard key.allSatisfy({ $0.isASCII }) else { return [] }
        for scalar in value.unicodeScalars {
            switch scalar.value {
            case 0x12000...0x1254F, 0x10380...0x1039F: return ["english>cuneiform"]
            case 0x13000...0x143FF: return ["english>egyptian"]
            case 0x10900...0x1091F: return ["english>paleo_hebrew"]
            case 0x3040...0x30FF: return ["english>kanji"]
            case 0x3400...0x9FFF: return ["english>hanzi", "english>kanji"]
            case 0x3130...0x318F, 0xAC00...0xD7A3: return ["english>hangul"]
            default: continue
            }
        }
        return value.unicodeScalars.contains(where: { !$0.isASCII }) ? ["english>other"] : []
    }

    init(dictionary: String = "", hangul: String = "", disabled: Set<String> = []) {
        // Keep exact syllables easy to find among the many readings for e.g. “han”.
        for (source, supplement) in [(hangul, true), (dictionary, false)] {
            for line in source.split(whereSeparator: \.isNewline) where line.first != "#" {
                let parts = line.split(separator: "\t", maxSplits: 2, omittingEmptySubsequences: false)
                guard parts.count >= 2, !parts[0].isEmpty, !parts[1].isEmpty else { continue }
                let key = parts[0].lowercased(), value = String(parts[1])
                let routes: [String]
                if parts.count == 3 && parts[2].hasPrefix("#@") {
                    let tags = parts[2].dropFirst(2).prefix { !$0.isWhitespace }
                    routes = tags.split(separator: ",").map(String.init)
                } else {
                    routes = Self.inferred(key, value)
                }
                guard routes.isEmpty || routes.contains(where: { !disabled.contains($0) }) else { continue }
                exact[key, default: []].append(value)
                if routes.contains(where: { $0.hasSuffix(">proto_sinaitic") && !disabled.contains($0) }) {
                    previews[key, default: []].insert(value)
                }
                guard supplement, routes.contains(where: { $0.hasSuffix(">hangul") }) else { continue }
                for length in 1..<key.count {
                    completions[String(key.prefix(length)), default: []].append(value)
                }
            }
        }
    }
}
