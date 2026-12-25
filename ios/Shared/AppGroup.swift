import Foundation

// A keyboard without Full Access can read the containing app’s shared files.
// Only the settings app writes this file. No keystrokes are stored.
enum AppGroup {
    private static func url() throws -> URL {
        guard let group = Bundle.main.object(forInfoDictionaryKey: "WeBoardGroup") as? String,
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

    #if !KEYBOARD_EXTENSION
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

