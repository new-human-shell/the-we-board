import Foundation

func expectFailure(_ work: () throws -> Void) {
    do {
        try work()
        fatalError("Invalid input succeeded")
    } catch is SetupError {
        // Expected a settings validation error.
    } catch {
        fatalError("Unexpected error: \(error)")
    }
}

var original = Settings(.samsung)
precondition(original[.numbers] && original[.haptics])
original.shortcuts = "girl=𒊩\ngirl=女\nGirl = 女\ncloud=🌧"
original.useSystemShortcuts = true
let pairs = try original.mappings()
precondition(pairs["girl"] == ["𒊩", "女"] && pairs["cloud"] == ["🌧"])
let stored = try JSONEncoder().encode(original)
let loaded = try JSONDecoder().decode(Settings.self, from: stored)
precondition(loaded == original)
let exported = try original.export()
let json = try JSONSerialization.jsonObject(with: exported) as! [String: Any]
precondition(Set(json.keys) == Set(Option.allCases.map(\.rawValue) + ["format"]))
let roundTrip = try Settings(.apple).importing(exported)
precondition(roundTrip.count == 7 && !roundTrip.settings.useSystemShortcuts && roundTrip.settings.shortcuts.isEmpty)
for option in Option.allCases { precondition(original[option] == roundTrip.settings[option]) }

let android = Data(
    """
    {"format":"weboard-settings-v1","auto_caps":false,"show_suggestions":false,
     "glide_typing":true,"languages":["en-US","zh-CN"],"sound":true,"number_row":false}
    """.utf8)
let transfer = try original.importing(android)
precondition(transfer.count == 3 && !transfer.settings[.numbers] && !transfer.settings[.caps])
precondition(!transfer.settings[.suggestions] && transfer.settings[.correction])
precondition(transfer.settings.shortcuts == original.shortcuts && transfer.settings.useSystemShortcuts)
precondition(original[.numbers])  // no mutations before the user saves
for bad in [
    "{}", "[]", "not JSON", #"{"format":"other","auto_caps":true}"#,
    #"{"format":"weboard-settings-v1","languages":["en-US"]}"#,
    #"{"format":"weboard-settings-v1","auto_correct":1}"#,
    #"{"format":"weboard-settings-v1","number_row":null}"#,
    #"{"format":"weboard-settings-v1","auto_caps":"yes"}"#,
] {
    expectFailure { _ = try original.importing(Data(bad.utf8)) }
}
expectFailure { _ = try original.importing(Data(repeating: 32, count: Settings.maxBytes)) }
for invalid in ["one", "a=", "=x", "bad key=x", "123=x"] {
    var test = original
    test.shortcuts = invalid
    expectFailure { _ = try test.mappings() }
}
original.apply(.apple)
precondition(!original[.numbers] && !original[.haptics] && original[.correction])
original.apply(.google)
precondition(!original[.numbers] && original[.haptics] && original.shortcuts.contains("女"))

precondition(Typing.startsSentence("") && Typing.startsSentence("Done! ") && Typing.startsSentence("line\n"))
precondition(!Typing.startsSentence("abc") && !Typing.startsSentence("two "))
precondition(Typing.word(before: "the quik", after: " brown") == "quik")
for bad in ["z_abc", "part2", "@example", "a.com", "don't", "עברית", "🇺🇸"] {
    precondition(Typing.word(before: bad, after: "") == nil)
}
precondition(Typing.word(before: "midd", after: "le") == nil)
for (word, guess, correct) in [
    ("Teh", "the", "The"), ("helo", "hello", "hello"), ("donT", "don't", ""),
    ("dont", "don't", "don't"), ("hte", "the", "the"), ("axc", "abc", "abc"),
    ("thenn", "then", "then"), ("AI", "a", ""), ("foo", "bar", ""),
    ("json", "jason", "jason"), ("abc", "abc", ""), ("USA", "use", ""),
] {
    precondition((Typing.replacement(for: word, guesses: [guess]) ?? "") == correct, "Failed \(word)")
}
let strip = Typing.suggestions(
    word: "girl", guesses: ["girl"], completions: ["girls", "girls", "girly", "girlish"], shortcuts: ["𒊩"])
precondition(strip == ["girls", "girly", "𒊩"])
print("Settings transfer, profiles, private shortcuts and typing tests passed.")


let keyboardJSON = ##"{"numberRow":true,"autoCorrect":false,"rows":[["𒊩",{"label":"Hello","text":"Hello, World!","width":2,"color":"#ff7700"}]],"theme":"dark"}"##
let layer = try JSONDecoder().decode(KeyboardLayer.self, from: Data(keyboardJSON.utf8))
try layer.validate()
var base = Settings(.apple)
base.shortcuts = "girl=𒊩"
let active = layer.apply(to: base)
precondition(active[.numbers] && !active[.correction] && active.shortcuts == base.shortcuts)
precondition(layer.rows?[0][1].text == "Hello, World!" && layer.rows?[0][1].width == 2)
precondition(KeyboardLayer().apply(to: base) == base)
for invalid in [##"{"keyHeight":999}"##, ##"{"rows":[[{"label":"x","text":"y","width":0}]]}"##, ##"{"accent":"#f00"}"##] {
    let l = try JSONDecoder().decode(KeyboardLayer.self, from: Data(invalid.utf8))
    do { try l.validate(); preconditionFailure("Invalid keyboard change accepted") } catch {}
}
print("Live keyboard override, literal key, rollback and bounds checks passed.")
