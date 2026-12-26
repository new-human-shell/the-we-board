import Foundation
#if canImport(DarwinNotify)
import DarwinNotify
#else
import notify
#endif

// A keyboard without Full Access can read the containing app’s shared files.
// Only the containing app writes shared files.
enum AppGroup {
    private static let group: String? = {
        let bundle = Bundle.main
        let profile = bundle.url(forResource: "embedded", withExtension: "mobileprovision")
        return SigningGroup.identifier(in: bundle.infoDictionary ?? [:],
                                       profile: profile.flatMap { try? Data(contentsOf: $0) })
    }()

    private static func url() throws -> URL {
        guard let group,
            let folder = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: group)
        else { throw SetupError.noContainer }
        return folder.appendingPathComponent("settings.json")
    }

    static func read() throws -> Settings? {
        let file = try url()
        guard FileManager.default.fileExists(atPath: file.path) else { return nil }
        return try JSONDecoder().decode(Settings.self, from: Data(contentsOf: file))
    }

    static func layer() throws -> KeyboardLayer {
        let file = try url().deletingLastPathComponent().appendingPathComponent("agent-layer.json")
        guard FileManager.default.fileExists(atPath: file.path) else { return KeyboardLayer() }
        return try JSONDecoder().decode(KeyboardLayer.self, from: Data(contentsOf: file))
    }

    static let dictationNotification = "org.weboard.ime.dictation.updated"

    private static func dictationURL() throws -> URL {
        try url().deletingLastPathComponent().appendingPathComponent("dictation.json")
    }

    static func dictations() throws -> [DictationDraft] {
        let file = try dictationURL()
        guard FileManager.default.fileExists(atPath: file.path) else { return [] }
        return try JSONDecoder().decode([DictationDraft].self, from: Data(contentsOf: file))
    }

    #if !KEYBOARD_EXTENSION
        static func saveDictations(_ drafts: [DictationDraft]) throws {
            let file = try dictationURL()
            try JSONEncoder().encode(drafts).write(to: file, options: [.atomic, .completeFileProtection])
            var sharedFile = file
            var values = URLResourceValues()
            values.isExcludedFromBackup = true
            try sharedFile.setResourceValues(values)
            notify_post(dictationNotification)
        }


        static func setLayer(_ raw: String) throws {
            let data = Data(raw.utf8)
            guard data.count <= Settings.maxBytes else { throw SetupError.tooLarge }
            let layer = try JSONDecoder().decode(KeyboardLayer.self, from: data)
            try layer.validate()
            let file = try url().deletingLastPathComponent().appendingPathComponent("agent-layer.json")
            try data.write(to: file, options: [.atomic, .completeFileProtection])
        }

        static func save(_ settings: Settings) throws {
            _ = try settings.mappings()
            try JSONEncoder().encode(settings).write(to: url(), options: .atomic)
        }
    #endif
}

