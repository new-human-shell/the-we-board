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
let originalDictionary = try String(contentsOf: bundledURL, encoding: .utf8)
let supplement = try String(contentsOfFile: "../app/src/main/assets/hangul.txt", encoding: .utf8)
let index = ScriptIndex(dictionary: originalDictionary, hangul: supplement)
let bundled = index.exact
precondition(Typing.word(before: "한geul", after: "") == "geul")
precondition(index.matches("ga").contains("가") && index.matches("g").contains("ㄱ"))
precondition(index.matches("han").first == "한" && index.matches("han").contains("한글"))
precondition(index.matches("annyeong").contains("안녕"))
precondition(index.usesEarlyLetter("𓉐", for: "b"))
let filteredIndex = ScriptIndex(dictionary: originalDictionary, hangul: supplement, disabled: ["korean>hangul"])
precondition(!filteredIndex.matches("han").contains("한") && !filteredIndex.matches("han").contains("한글"))
precondition(filteredIndex.matches("water").contains("물") && filteredIndex.matches("mul").contains("水"))
precondition(filteredIndex.usesEarlyLetter("𓉐", for: "b"))
let noHangul = ScriptIndex(hangul: supplement, disabled: ScriptAxis.outputs.first { $0.id == "hangul" }!.column)
precondition(!noHangul.matches("water").contains("물") && noHangul.matches("mul").contains("水"))
let noKorean = ScriptIndex(hangul: supplement, disabled: ScriptAxis.inputs.first { $0.id == "korean" }!.row)
precondition(noKorean.matches("water").contains("물") && !noKorean.matches("mul").contains("水"))
let previousSettings = try JSONEncoder().encode(Settings())
var savedGrid = try JSONDecoder().decode(Settings.self, from: previousSettings)
precondition(savedGrid.disabledPairs == nil)
savedGrid.disabledPairs = ["korean>hangul"]
let reloadedGrid = try JSONDecoder().decode(Settings.self, from: JSONEncoder().encode(savedGrid))
precondition(savedGrid == reloadedGrid)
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

precondition(secondDictation.insertion(before: "Hello.", after: nil) == " Another thought.")
precondition(secondDictation.insertion(before: "Hello  ", after: nil) == "Another thought.")
precondition(secondDictation.insertion(before: "", after: "Next") == "Another thought. ")
let literalChinese = DictationDraft(id: UUID(), original: "世界", polished: nil)
precondition(literalChinese.insertion(before: "你好", after: "。") == "世界")

// Scan a complete saved take, including a silence long enough to end several
// native requests, long continuous speech and a final short phrase.
let sampleRate = 100
var levels = [Float](repeating: 0.4, count: 40)
levels += [Float](repeating: 0, count: 200)
levels += [Float](repeating: 0.4, count: 600)
levels += [Float](repeating: 0, count: 40)
levels += [0.9, 0.9]
var windows = [DictationWindow]()
var window = DictationWindow()
for peak in levels {
    if window.add(frames: 5, peak: peak, rate: sampleRate) {
        windows.append(window)
        window = DictationWindow()
    }
}
if window.frames > 0 { windows.append(window) }
precondition(windows.reduce(0) { $0 + $1.frames } == levels.count * 5)
precondition(windows.allSatisfy { $0.frames <= 25 * sampleRate })
precondition(windows.contains(where: { !$0.hasAudio }))
precondition(windows.last?.hasAudio == true)
let longWindow = windows.first { $0.frames == 25 * sampleRate }!
precondition(longWindow.resumeFrame(after: 4.5, rate: sampleRate) == 450)
precondition(longWindow.resumeFrame(after: 24.9, rate: sampleRate) == nil)
precondition(longWindow.resumeFrame(after: 0, rate: sampleRate) == nil)
print("Continuous dictation windows, early final recovery and saved draft tests passed.")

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

// Exercise the packaged lexicon even when UITextChecker supplies no guesses for an unknown spelling.
let enSource = try String(contentsOfFile: CommandLine.arguments[1], encoding: .utf8)
let pairData = try Data(contentsOf: URL(fileURLWithPath: CommandLine.arguments[3]))
let english = EnglishTyping(tsv: enSource, pairData: pairData)
let errors = try String(contentsOfFile: "../tests/english-thumb-errors.tsv", encoding: .utf8)
var exactCount = 0, topTwoCount = 0, wrongAutomatic = 0, sampleCount = 0
for line in errors.split(whereSeparator: \.isNewline) where !line.hasPrefix("#") {
    let pair = line.split(separator: "\t").map(String.init)
    let word = pair[0], intended = pair[1]
    let match = english.matches(word, known: false, guesses: [])
    let completions = english.completions([], for: word)
    let suggestions = Typing.suggestions(word: word, known: english.recognizes(word), guesses: match.guesses,
        completions: completions, shortcuts: [], leadingGuesses: match.leading, allowAutomatic: match.automatic,
        preferCompletions: english.prefersCompletions(for: word, among: completions))
    if suggestions.items.first == intended { exactCount += 1 }
    if suggestions.items.prefix(2).contains(intended) { topTwoCount += 1 }
    if match.automatic, let corrected = Typing.replacement(for: word, guesses: match.guesses), corrected != intended {
        wrongAutomatic += 1
    }
    sampleCount += 1
}
print("English typo sample: first \(exactCount), top two \(topTwoCount)/\(sampleCount), wrong automatic \(wrongAutomatic).")
precondition(sampleCount == 542 && topTwoCount >= 410 && wrongAutomatic <= 12)
let protectedWords = try String(contentsOfFile: "../tests/english-keep-literal.txt", encoding: .utf8)
for line in protectedWords.split(whereSeparator: \.isNewline) where !line.hasPrefix("#") {
    let q = String(line)
    let result = english.matches(q, known: false, guesses: [])
    precondition(!result.automatic || Typing.replacement(for: q, guesses: result.guesses) == nil, q)
}
precondition(english.completions([], for: "keybo").prefix(2).contains("keyboard"))
precondition(english.matches("gppd", known: false, guesses: []).guesses.first == "good")

let hel = english.completions([], for: "hel")
let helChoices = Typing.suggestions(word: "hel", known: true, guesses: [], completions: hel,
    shortcuts: ["𒀭"], preferCompletions: english.prefersCompletions(for: "hel", among: hel)).items
precondition(helChoices.starts(with: ["help", "hello", "𒀭"]) && helChoices.contains("hel"))

let contextURL = URL(fileURLWithPath: CommandLine.arguments[2])
let context = EnglishContext(table: try Data(contentsOf: contextURL))!
precondition(context.after("thank", "you").prefix(2).map(\.word).contains("for"))
precondition(context.after("I", "don’t").first?.word == "know")
precondition(context.after("how", "are").first?.word == "you")
precondition(context.after("madeupword", "forward").first?.word == "to")
precondition(context.after("how", "are you").isEmpty)
let about = EnglishContext(table: Data("about\twe:18 they:14".utf8))!
precondition(about.after("", "about").count == 2)
precondition(Typing.input(before: "I would l", after: "") == Typing.Input(word: "l", previous: "would", older: "I"))
precondition(Typing.input(before: "Meet. See you ", after: "") == Typing.Input(word: "", previous: "you", older: "See"))
precondition(Typing.input(before: "Meet. You ", after: "") == Typing.Input(word: "", previous: "You", older: ""))
for boundary in ["Meet! ", "Next\n", "who@where.com ", "https://example ", "123 ", "   "] {
    precondition(Typing.input(before: boundary, after: "") == nil, boundary)
}
precondition(Typing.input(before: "see you ", after: "someone") == nil)
let predicted = context.after("I", "would")
precondition(english.completions([], for: "li", context: predicted).prefix(2).contains("like"))
let fuzzyKeys = english.completions([], for: "keyba")
let fuzzyMessage = english.completions([], for: "messga")
print("Typo-prefix samples", fuzzyKeys.prefix(2), fuzzyMessage.prefix(2))
precondition(fuzzyKeys.prefix(2).contains("keyboard"))
precondition(fuzzyMessage.prefix(2).contains("message") || fuzzyMessage.prefix(2).contains("messages"))
print("Context, next-word boundaries and mixed typo-prefix completion passed.")
for literal in ["theatre", "colour", "fuck", "shit"] {
    precondition(english.recognizes(literal), literal)
    let ranked = english.matches(literal, known: false, guesses: ["other"], context: predicted)
    precondition(!ranked.automatic, literal)
}

// Header, source checksum and record count must all agree before row IDs are safe.
let lines = enSource.split(separator: "\n")
let phrases = EnglishPairs(data: pairData, lexicon: enSource, lines: lines)!
let morning = UInt32(lines.firstIndex { $0.hasPrefix("morning\t") }!)
precondition(EnglishPairs.bonus(phrases.after("Good")!, word: morning) > 0)
precondition(EnglishPairs(data: pairData, lexicon: enSource + " ", lines: lines) == nil)
precondition(EnglishPairs(data: Data(pairData.dropLast(4)), lexicon: enSource, lines: lines) == nil)
precondition(EnglishPairs(data: Data(), lexicon: "", lines: []) == nil)

func commitment(_ word: String, known: Bool = false, native: [String] = []) -> String? {
    let result = english.matches(word, known: known, guesses: native, model: context)
    guard result.automatic, let replacement = Typing.replacement(for: word, guesses: result.guesses),
          index.allowsCorrection(of: word, to: replacement) else { return nil }
    return replacement
}
for (input, expected) in [("dont", "don't"), ("Im", "I'm"), ("ive", "I've"), ("youre", "you're"),
                          ("didnt", "didn't"), ("Teh", "The"), ("thsnks", "thanks"), ("togther", "together"),
                          ("goodmorning", "good morning"), ("Thankyou", "Thank you"), ("letme", "let me")] {
    precondition(commitment(input) == expected, input)
}
for valid in ["its", "ill", "were", "well", "shell", "lets", "ID", "IM", "youRe", "WeBoard", "anyway", "already"] {
    precondition(commitment(valid) == nil, valid)
}
precondition(commitment("dont", known: true) == nil)
precondition(index.matches("im").contains("임") && index.matches("thankyou").contains("고마워"))
precondition(!index.allowsCorrection(of: "girl", to: "girls"))
precondition(Typing.replacement(for: "helthere", guesses: ["hello there"]) == nil)
for (abbr, expansion) in [("pls", "please"), ("omw", "on my way"), ("lmk", "let me know"), ("brb", "be right back")] {
    let result = english.matches(abbr, known: false, guesses: ["other"])
    precondition(!result.automatic && result.guesses.first == expansion, abbr)
}
for (a, b, prefix, expected) in [
    ("", "good", "m", "morning"), ("", "coffee", "sh", "shop"), ("", "San", "fr", "Francisco"),
    ("on", "my", "w", "way"), ("I", "don't", "kon", "know"), ("see", "you", "tmo", "tomorrow"),
    ("", "", "keyba", "keyboard"), ("", "", "messga", "message")
] {
    let next = english.predictions(after: b, context: context.after(a,b))
    let choices = english.completions([prefix + "z"], for: prefix, context: next, previous: b)
    precondition(choices.prefix(2).contains(expected), "\(a) \(b) \(prefix): \(choices)")
}
print("English pair ranking, tap-only expansions, run-together words and contraction checks passed.")
