import CoreFoundation
import Foundation

enum Option: String, CaseIterable {
    case caps = "auto_caps"
    case correction = "auto_correct"
    case suggestions = "show_suggestions"
    case haptics
    case numbers = "number_row"
    case doubleSpace = "double_space_period"
    case preview = "key_preview"

    var label: String {
        switch self {
        case .caps: return "Auto-capitalization"
        case .correction: return "Auto-correction"
        case .suggestions: return "Show suggestions"
        case .haptics: return "Haptic feedback"
        case .numbers: return "Number row"
        case .doubleSpace: return "Double-space period"
        case .preview: return "Character preview"
        }
    }
}

enum Profile: String, CaseIterable {
    case apple = "Apple Keyboard"
    case google = "Gboard"
    case samsung = "Samsung Keyboard"
}

enum SetupError: LocalizedError {
    case invalidFile, tooLarge, noOptions, noContainer
    case badShortcut(Int)

    var errorDescription: String? {
        switch self {
        case .invalidFile: return "Choose a valid We Board settings JSON file."
        case .tooLarge: return "Choose a settings file smaller than 64 KB."
        case .noOptions: return "This file contains no supported iOS settings."
        case .noContainer: return "The app and keyboard need the same App Group. Check the build’s signing settings."
        case .badShortcut(let line):
            return "Enter an English keyword and a replacement on line \(line), separated by =."
        }
    }
}

struct Settings: Codable, Equatable {
    private var flags = [String: Bool]()
    var useSystemShortcuts = false
    var shortcuts = ""
    var disabledPairs: Set<String>? // Absent on older installs, with all routes enabled.

    init(_ profile: Profile = .apple) {
        apply(profile)
    }

    subscript(option: Option) -> Bool {
        get { flags[option.rawValue] ?? false }
        set { flags[option.rawValue] = newValue }
    }

    mutating func apply(_ profile: Profile) {
        for option in Option.allCases { self[option] = true }
        self[.haptics] = profile != .apple
        self[.numbers] = profile == .samsung
    }

    static let format = "weboard-settings-v1"
    static let maxBytes = 65536

    // Keep device-only shortcuts and opt-ins out of portable files.
    func export() throws -> Data {
        var object: [String: Any] = ["format": Self.format]
        for option in Option.allCases { object[option.rawValue] = self[option] }
        return try JSONSerialization.data(withJSONObject: object, options: [.prettyPrinted, .sortedKeys])
    }

    func importing(_ data: Data) throws -> (settings: Settings, count: Int) {
        guard data.count < Self.maxBytes else { throw SetupError.tooLarge }
        guard let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
            json["format"] as? String == Self.format
        else { throw SetupError.invalidFile }
        var result = self
        var count = 0
        for option in Option.allCases {
            guard let raw = json[option.rawValue] else { continue }
            // NSNumber also bridges 0 and 1 to Bool. Only true and false are valid.
            guard let number = raw as? NSNumber, CFGetTypeID(number) == CFBooleanGetTypeID()
            else { throw SetupError.invalidFile }
            result[option] = number.boolValue
            count += 1
        }
        guard count > 0 else { throw SetupError.noOptions }
        return (result, count)
    }

    func mappings() throws -> [String: [String]] {
        var result = [String: [String]]()
        for (index, line) in shortcuts.components(separatedBy: .newlines).enumerated() {
            if line.trimmingCharacters(in: .whitespaces).isEmpty { continue }
            let pair = line.split(separator: "=", maxSplits: 1, omittingEmptySubsequences: false).map {
                $0.trimmingCharacters(in: .whitespaces)
            }
            guard pair.count == 2, !pair[0].isEmpty, !pair[1].isEmpty, pair[0].count <= 32,
                pair[0].allSatisfy({ $0.isASCII && $0.isLetter })
            else { throw SetupError.badShortcut(index + 1) }
            let key = pair[0].lowercased()
            if result[key]?.contains(pair[1]) != true { result[key, default: []].append(pair[1]) }
        }
        return result
    }
}
