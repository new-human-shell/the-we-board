import Foundation

enum SigningGroup {
    // A personal signer can register a team-specific version of the shared group.
    // The app and extension each discover their own system-granted container.
    static func identifier(in info: [String: Any], profile: Data?) -> String? {
        guard let group = info["WeBoardGroup"] as? String, !group.isEmpty else { return nil }
        for groups in [profileGroups(profile), info["ALTAppGroups"] as? [String] ?? []] {
            if let match = groups.first(where: { $0 == group || $0.hasPrefix(group + ".") }) {
                return match
            }
        }
        return group
    }

    private static func profileGroups(_ data: Data?) -> [String] {
        guard let data,
              let start = data.range(of: Data("<?xml".utf8)),
              let end = data.range(of: Data("</plist>".utf8), in: start.upperBound..<data.endIndex),
              let plist = try? PropertyListSerialization.propertyList(
                  from: data[start.lowerBound..<end.upperBound], format: nil) as? [String: Any],
              let entitlements = plist["Entitlements"] as? [String: Any]
        else { return [] }
        return entitlements["com.apple.security.application-groups"] as? [String] ?? []
    }
}
