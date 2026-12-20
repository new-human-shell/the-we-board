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

    #if !KEYBOARD_EXTENSION
        static func save(_ settings: Settings) throws {
            _ = try settings.mappings()
            try JSONEncoder().encode(settings).write(to: url(), options: .atomic)
        }
    #endif
}
