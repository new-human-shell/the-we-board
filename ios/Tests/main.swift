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
for bad in ["z_abc", "part2", "@example", "a.com", "can'", "'foo", "עברית", "🇺🇸"] {
    precondition(Typing.word(before: bad, after: "") == nil)
}
precondition(Typing.word(before: "midd", after: "le") == nil)
precondition(Typing.word(before: "🙂 I don’t", after: " mind") == "don’t")
precondition(Typing.word(before: "it's", after: "") == "it's")
for (word, guess, correct) in [
    ("Teh", "the", "The"), ("helo", "hello", "hello"), ("donT", "don't", ""),
    ("dont", "don't", "don't"), ("hte", "the", "the"), ("axc", "abc", "abc"),
    ("thenn", "then", "then"), ("AI", "a", ""), ("foo", "bar", ""),
    ("i", "I", "I"), ("rseturant", "restaurant", "restaurant"), ("xyztant", "restaurant", ""), ("mesasgge", "message", "message"),
    ("json", "jason", "jason"), ("abc", "abc", ""), ("USA", "use", ""),
] {
    precondition((Typing.replacement(for: word, guesses: [guess]) ?? "") == correct, "Failed \(word)")
}
let strip = Typing.suggestions(
    word: "girl", known: true, guesses: ["girl"], completions: ["girls", "girls", "girly", "girlish"], shortcuts: ["𒊩"])
precondition(strip.items == ["girl", "girls", "𒊩", "girly", "girlish"])
let complete = Typing.suggestions(word: "restau", known: false, guesses: ["rescue"], completions: ["restaurant", "restaurants"],
    shortcuts: ["餐館", "𒈣", "餐館", "café", "CAFÉ"])
precondition(complete.items == ["restaurant", "restaurants", "餐館", "𒈣", "café", "CAFÉ", "rescue"])
let typo = Typing.suggestions(word: "Teh", known: false, guesses: ["the", "ten"], completions: ["Tehran"], shortcuts: ["𒈣"])
precondition(typo.items == ["The", "Tehran", "𒈣", "Ten"])
precondition(Typing.suggestions(word: "he", known: true, guesses: [], completions: ["hello", "her"],
    shortcuts: ["他"]).items == ["hello", "he", "他", "her"])
precondition(Typing.suggestions(word: "hello", known: true, guesses: [], completions: [],
    shortcuts: ["你好"]).items == ["hello", "你好"])
let bundledURL = URL(fileURLWithPath: "../app/src/main/assets/dictionary.txt")
let bundled = Typing.bundledShortcuts(try String(contentsOf: bundledURL, encoding: .utf8))
precondition(bundled["girl"]?.starts(with: ["𒊩", "女"]) == true)
let all = Typing.suggestions(word: "girl", known: true, guesses: [], completions: ["girls", "girly"],
    shortcuts: ["my girl"] + (bundled["girl"] ?? []))
precondition(all.items.starts(with: ["girl", "girls", "my girl", "𒊩", "女"]) && all.items.contains("𓁐"))
precondition(Typing.suggestions(word: "nihao", known: false, guesses: [], completions: [], shortcuts: bundled["nihao"] ?? []).items.contains("你好"))
let pronoun = Typing.suggestions(word: "i", known: true, guesses: [], completions: ["it"], shortcuts: bundled["i"] ?? [])
precondition(pronoun.items.first == "I")
precondition(all.shouldAddSpace(afterAccepting: "girls", following: "") && all.shouldAddSpace(afterAccepting: "girl", following: nil))
for following in [" ", ",", ". next", "more"] { precondition(!all.shouldAddSpace(afterAccepting: "girls", following: following)) }
precondition(!all.shouldAddSpace(afterAccepting: "my girl", following: "") && !all.shouldAddSpace(afterAccepting: "女", following: ""))
let document = UUID()
let space = Typing.InsertedSpace(document: document, suffix: "Hello girls ")
precondition(space.canReplace(with: ",", in: document, before: "Hello girls ", after: ""))
precondition(!space.canReplace(with: ",", in: UUID(), before: "Hello girls ", after: ""))
precondition(!space.canReplace(with: ".", in: document, before: "Other girls ", after: ""))
precondition(!space.canReplace(with: "!", in: document, before: "Hello girls  ", after: ""))
precondition(!space.canReplace(with: "?", in: document, before: "Hello girls ", after: "later"))
precondition(!space.canReplace(with: " ", in: document, before: "Hello girls ", after: ""))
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

// A GPT result replaces the current version while preserving the recognized words and older passages.
var savedDictations = [DictationDraft]()
let firstDictation = DictationDraft(id: UUID(), original: "first thought", polished: nil)
var secondDictation = DictationDraft(id: UUID(), original: "another thought", polished: nil)
savedDictations.save(firstDictation)
savedDictations.save(secondDictation)
secondDictation.polished = "Another thought."
savedDictations.save(secondDictation)
let recoveredDictations = try JSONDecoder().decode([DictationDraft].self, from: JSONEncoder().encode(savedDictations))
precondition(recoveredDictations == [secondDictation, firstDictation])
precondition(recoveredDictations[0].original == "another thought" && recoveredDictations[0].text == "Another thought.")
precondition(recoveredDictations[1].text == "first thought")

var endpoint = DictationEndpoint()
precondition(!endpoint.finished(at: 4, power: -70))
precondition(!endpoint.finished(at: 5, power: -30))
precondition(!endpoint.finished(at: 6.8, power: -65))
precondition(!endpoint.finished(at: 7, power: -22))
precondition(!endpoint.finished(at: 8.8, power: -65))
precondition(endpoint.finished(at: 9.5, power: -65))
var silentStart = DictationEndpoint()
precondition(!silentStart.finished(at: 3, power: -60))
precondition(silentStart.finished(at: 12, power: -60))
print("Dictation endpoint, draft recovery and original preservation tests passed.")

let originalGroup = "group.org.weboard.ime"
let teamGroup = originalGroup + ".TEAM123456"
let hostInfo = ["WeBoardGroup": originalGroup, "CFBundleIdentifier": "org.weboard.ime"]
let extensionInfo = ["WeBoardGroup": originalGroup, "CFBundleIdentifier": "org.weboard.ime.keyboard"]
let plist = try PropertyListSerialization.data(fromPropertyList: [
    "Entitlements": ["com.apple.security.application-groups": ["group.org.weboard.ime2", teamGroup]]
], format: .xml, options: 0)
let signedProfile = Data([0x30, 0x80]) + plist + Data([0, 0])
for info in [hostInfo, extensionInfo] {
    precondition(SigningGroup.identifier(in: info, profile: signedProfile) == teamGroup)
    precondition(SigningGroup.identifier(in: info, profile: nil) == originalGroup)
}
let altInfo: [String: Any] = ["WeBoardGroup": originalGroup, "ALTAppGroups": ["group.other", teamGroup]]
precondition(SigningGroup.identifier(in: altInfo, profile: Data()) == teamGroup)
precondition(SigningGroup.identifier(in: [:], profile: signedProfile) == nil)
print("Personal-signing shared keyboard group checks passed.")
