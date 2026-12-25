import Foundation

struct LiteralKey: Decodable {
    var label: String
    var text: String
    var width: Int?
    var color: String?
    var background: String?

    private enum Fields: String, CodingKey { case label, text, width, color, background }
    init(from decoder: Decoder) throws {
        if let s = try? decoder.singleValueContainer().decode(String.self) {
            label = s; text = s
        } else {
            let fields = try decoder.container(keyedBy: Fields.self)
            label = try fields.decode(String.self, forKey: .label)
            text = try fields.decode(String.self, forKey: .text)
            width = try fields.decodeIfPresent(Int.self, forKey: .width)
            color = try fields.decodeIfPresent(String.self, forKey: .color)
            background = try fields.decodeIfPresent(String.self, forKey: .background)
        }
    }
}

struct KeyboardLayer: Decodable {
    var numberRow, autoCorrect, autoCapitalize, keyPreview, doubleSpacePeriod, haptics, showSuggestions, keyBorders: Bool?
    var keyHeight, fontPercent, cornerRadius: Int?
    var theme, accent, fontFamily, symbols: String?
    var rows: [[LiteralKey]]?

    func apply(to base: Settings) -> Settings {
        var s = base
        let flags: [(Option, Bool?)] = [(.numbers,numberRow),(.caps,autoCapitalize),(.correction,autoCorrect),(.preview,keyPreview),
                                       (.haptics,haptics),(.doubleSpace,doubleSpacePeriod),(.suggestions,showSuggestions)]
        for (option, flag) in flags { if let flag { s[option] = flag } }
        return s
    }

    func validate() throws {
        func color(_ s: String?) -> Bool { s == nil || s!.range(of: "^#[0-9A-Fa-f]{6}$", options: .regularExpression) != nil }
        func literal(_ s: String, limit: Int) -> Bool {
            !s.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && s.unicodeScalars.count <= limit &&
                s.rangeOfCharacter(from: .controlCharacters) == nil
        }
        guard color(accent), (40...68).contains(keyHeight ?? 49), (80...140).contains(fontPercent ?? 100),
              (0...22).contains(cornerRadius ?? 6), ["dark","light","system","slate"].contains(theme ?? "system"),
              ["monospace","sans-serif","sans-serif-medium","serif"].contains(fontFamily ?? "sans-serif"),
              (rows?.count ?? 0) <= 3, symbols.map({ literal($0,limit:32) }) ?? true else { throw SetupError.invalidFile }
        for row in rows ?? [] {
            guard (1...10).contains(row.count) else { throw SetupError.invalidFile }
            for k in row {
                guard literal(k.label,limit:12),literal(k.text,limit:100),(1...3).contains(k.width ?? 1),
                      color(k.color),color(k.background) else { throw SetupError.invalidFile }
            }
        }
    }
}
