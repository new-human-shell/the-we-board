import UIKit
#if canImport(DarwinNotify)
import DarwinNotify
#else
import notify
#endif

final class KeyboardViewController: UIInputViewController, UITableViewDataSource, UITableViewDelegate {
    private var settings = Settings()
    private var layer = KeyboardLayer()
    private var dictation: DictationDraft?
    private var dictationRow: UIStackView?
    private var dictationObserver: Int32?
    private let usedDraftKey = "inserted-dictation-id"
    private var literals = [UIButton: String]()
    private var customRowViews = [UIStackView]()
    private var customHeight: CGFloat { CGFloat(layer.keyHeight ?? 49) }
    private func color(_ hex: String?) -> UIColor? {
        guard let hex, hex.count == 7, let value = UInt32(hex.dropFirst(), radix: 16) else { return nil }
        return UIColor(red: CGFloat(value >> 16) / 255, green: CGFloat((value >> 8) & 255) / 255,
                       blue: CGFloat(value & 255) / 255, alpha: 1)
    }
    private var personal = [String: [String]]()
    private var shortcuts = [String: [String]]()
    private var bundled = ScriptIndex()
    private var requestedPairs: Set<String>?
    private lazy var earlyLetters = UIImage(named: "proto-sinaitic-preview")?.cgImage
    private var generation = 0
    private let dictionaryQueue = DispatchQueue(label: "org.weboard.english", qos: .userInitiated)
    private var stripRevision = 0
    private var offeredCorrection: String?
    private var english: EnglishTyping?
    private var englishContext: EnglishContext?
    private let checker = UITextChecker()
    private let feedback = UIImpactFeedbackGenerator(style: .light)
    private let rows = UIStackView()
    private var height: NSLayoutConstraint!
    private var candidates = [UIButton]()
    private var moreButton: UIButton?
    private let allSuggestions = UITableView(frame: .zero, style: .plain)
    private var suggestions = Typing.Suggestions(items: [], standard: [])
    private var items: [String] { suggestions.items }
    private var insertedSpace: Typing.InsertedSpace?
    private var keepLiteral: (id: UUID, word: String)?
    private var letters = [UIButton]()
    private var shift: UIButton?
    private var symbols = false
    private var extra = false
    private var shifted = false
    private var offered: (id: UUID, input: Typing.Input)?
    private var undo: (id: UUID, text: String, original: String)?
    private var lastSpace: TimeInterval?
    private var pending: DispatchWorkItem?

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .systemGray5
        rows.axis = .vertical
        rows.spacing = 6
        rows.distribution = .fillEqually
        rows.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(rows)
        height = view.heightAnchor.constraint(equalToConstant: 254)
        allSuggestions.dataSource = self
        allSuggestions.delegate = self
        allSuggestions.rowHeight = 44
        allSuggestions.register(UITableViewCell.self, forCellReuseIdentifier: "candidate")
        allSuggestions.translatesAutoresizingMaskIntoConstraints = false
        allSuggestions.isHidden = true
        // Parse the same vocabulary shipped by the Android keyboard once, off the typing path.
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            let lexicon = EnglishTyping.loadBundled()
            let context = EnglishContext.loadBundled()
            DispatchQueue.main.async { [weak self] in
                guard let self else { return }
                self.english = lexicon
                self.englishContext = context
                if self.viewIfLoaded?.window != nil { self.updateStrip() }
            }
        }
        height.priority = .defaultHigh
        NSLayoutConstraint.activate([
            height, rows.topAnchor.constraint(equalTo: view.topAnchor, constant: 4),
            rows.bottomAnchor.constraint(equalTo: view.bottomAnchor, constant: -6),
            rows.leadingAnchor.constraint(equalTo: view.safeAreaLayoutGuide.leadingAnchor, constant: 4),
            rows.trailingAnchor.constraint(equalTo: view.safeAreaLayoutGuide.trailingAnchor, constant: -4),
        ])
    }

    private func loadSuggestions(disabled: Set<String>) {
        guard requestedPairs != disabled else { return }
        requestedPairs = disabled
        bundled = ScriptIndex()
        dictionaryQueue.async { [weak self] in
            func read(_ name: String) -> String {
                Bundle.main.url(forResource: name, withExtension: "txt")
                    .flatMap { try? String(contentsOf: $0, encoding: .utf8) } ?? ""
            }
            let index = ScriptIndex(dictionary: read("dictionary"), hangul: read("hangul"), disabled: disabled)
            DispatchQueue.main.async { [weak self] in
                guard let self, self.requestedPairs == disabled else { return }
                self.bundled = index
                if self.viewIfLoaded?.window != nil { self.updateStrip() }
            }
        }
    }

    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        layer = (try? AppGroup.layer()) ?? KeyboardLayer()
        settings = layer.apply(to: (try? AppGroup.read()) ?? Settings())
        loadSuggestions(disabled: settings.disabledPairs ?? [])
        switch layer.theme {
        case "dark", "slate": overrideUserInterfaceStyle = .dark
        case "light": overrideUserInterfaceStyle = .light
        default: overrideUserInterfaceStyle = .unspecified
        }
        view.backgroundColor = layer.theme == "slate" ? UIColor.darkGray : .systemGray5
        personal = (try? settings.mappings()) ?? [:]
        if dictationObserver == nil {
            var token: Int32 = 0
            if notify_register_dispatch(AppGroup.dictationNotification, &token, .main, { [weak self] _ in
                guard let self else { return }
                self.dictation = (try? AppGroup.dictations())?.first
                self.buildRows()
                self.refresh()
            }) == NOTIFY_STATUS_OK { dictationObserver = token }
        }
        dictation = (try? AppGroup.dictations())?.first
        symbols = false
        buildRows()
        refresh()
        guard settings.useSystemShortcuts && settings[.suggestions] else { return }
        let current = generation
        requestSupplementaryLexicon { [weak self] lexicon in
            guard let self, self.generation == current else { return }
            // Only use explicit replacement pairs. Ignore unpaired names and words.
            for entry in lexicon.entries where entry.userInput != entry.documentText {
                self.shortcuts[entry.userInput.lowercased(), default: []].append(entry.documentText)
            }
            self.updateStrip()
        }
    }

    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        if let token = dictationObserver { notify_cancel(token); dictationObserver = nil }
        dictation = nil
        generation += 1
        pending?.cancel()
        shortcuts.removeAll()
        insertedSpace = nil
        keepLiteral = nil
        clearStrip()
        undo = nil
        lastSpace = nil
    }

    override func textWillChange(_ textInput: UITextInput?) {
        super.textWillChange(textInput)
        pending?.cancel()
        clearStrip()
        insertedSpace = nil
        keepLiteral = nil
        undo = nil
        lastSpace = nil
    }

    override func textDidChange(_ textInput: UITextInput?) {
        super.textDidChange(textInput)
        if isViewLoaded { refresh() }
    }

    private var prose: Bool {
        let proxy = textDocumentProxy
        guard proxy.isSecureTextEntry != true, proxy.autocorrectionType != .no,
            proxy.selectedText?.isEmpty != false
        else { return false }
        switch proxy.keyboardType ?? .default {
        case .default, .twitter, .webSearch: return true
        default: return false
        }
    }

    private var typingInput: Typing.Input? {
        guard prose, let before = textDocumentProxy.documentContextBeforeInput else { return nil }
        return Typing.input(before: before, after: textDocumentProxy.documentContextAfterInput ?? "")
    }

    private var word: String? {
        guard let word = typingInput?.word, !word.isEmpty else { return nil }
        return word
    }

    private func buildRows() {
        allSuggestions.removeFromSuperview()
        moreButton = nil
        for row in rows.arrangedSubviews { row.removeFromSuperview() }
        literals.removeAll()
        customRowViews.removeAll()
        candidates = []
        letters = []
        shift = nil
        dictationRow = nil
        if let dictation, UserDefaults.standard.string(forKey: usedDraftKey) != dictation.id.uuidString {
            let insert = makeKey("Insert dictation", action: #selector(insertDictation))
            dictationRow = addRow([insert])
        }
        if settings[.suggestions] {
            candidates = (0..<3).map { _ in
                let button = makeKey("", action: #selector(choose))
                button.titleLabel?.font = .systemFont(ofSize: 17, weight: .medium)
                button.backgroundColor = .clear
                return button
            }
            let more = makeKey("", action: #selector(toggleCandidates))
            more.backgroundColor = .clear
            let row = addRow(candidates + [more])
            row.distribution = .fill
            let width = more.widthAnchor.constraint(equalToConstant: 44)
            width.priority = UILayoutPriority(999)
            width.isActive = true
            for button in candidates.dropFirst() {
                button.widthAnchor.constraint(equalTo: candidates[0].widthAnchor).isActive = true
            }
            moreButton = more
            view.addSubview(allSuggestions)
            NSLayoutConstraint.activate([
                allSuggestions.topAnchor.constraint(equalTo: row.bottomAnchor, constant: 3),
                allSuggestions.leadingAnchor.constraint(equalTo: rows.leadingAnchor),
                allSuggestions.trailingAnchor.constraint(equalTo: rows.trailingAnchor),
                allSuggestions.bottomAnchor.constraint(equalTo: rows.bottomAnchor),
            ])
        }
        if !symbols {
            if let symbols = layer.symbols, !symbols.isEmpty {
                let keys = symbols.prefix(10).map { literalButton(String($0), output: String($0)) }
                customRowViews.append(addRow(keys))
            }
            for keys in layer.rows ?? [] {
                let buttons = keys.map { k -> UIButton in
                    let b = literalButton(k.label, output: k.text)
                    if let c = color(k.color) { b.setTitleColor(c, for: .normal) }
                    if let c = color(k.background) { b.backgroundColor = c }
                    return b
                }
                let row = addRow(buttons)
                if keys.contains(where: { ($0.width ?? 1) > 1 }), let first = buttons.first {
                    row.distribution = .fill
                    for (k, button) in zip(keys.dropFirst(), buttons.dropFirst()) {
                        button.widthAnchor.constraint(equalTo: first.widthAnchor,
                            multiplier: CGFloat(k.width ?? 1) / CGFloat(keys[0].width ?? 1)).isActive = true
                    }
                }
                customRowViews.append(row)
            }
        }
        if settings[.numbers] && !symbols { addRow(keys("1234567890")) }
        let toggle = makeKey(symbols ? (extra ? "123" : "#+=") : "⇧", action: #selector(toggleShift))
        if symbols {
            addRow(keys(extra ? "[]{}#%^*+=" : "1234567890"))
            addRow(keys(extra ? "_\\|~<>`&@\"" : "-/:;()$&@\""))
            toggle.titleLabel?.font = .systemFont(ofSize: 14)
        } else {
            addRow(keys("qwertyuiop"))
            addRow(keys("asdfghjkl"))
            toggle.accessibilityLabel = "Shift"
            shift = toggle
        }
        let erase = makeKey("⌫", action: #selector(backspace))
        erase.accessibilityLabel = "Delete"
        let third = keys(symbols ? "#%*+=!?" : "zxcvbnm")
        addRow([toggle] + third + [erase])

        let mode = makeKey(symbols ? "ABC" : "123", action: #selector(toggleSymbols))
        let globe = makeKey("🌐", action: #selector(handleInputModeList(from:with:)), event: .allTouchEvents)
        globe.accessibilityLabel = "Switch keyboard"
        let space = makeKey("space", action: #selector(typeKey))
        let enter = makeKey("return", action: #selector(typeKey))
        enter.backgroundColor = color(layer.accent) ?? .systemBlue
        enter.setTitleColor(.white, for: .normal)
        let bottom = [mode, globe] + keys(",") + [space] + keys(".'") + [enter]
        let row = addRow(bottom)
        row.distribution = .fill
        for button in bottom where button !== space {
            let width: CGFloat = button === enter ? 0.16 : (button === mode ? 0.14 : 0.094)
            button.widthAnchor.constraint(equalTo: row.widthAnchor, multiplier: width).isActive = true
        }
        updateCustomVisibility()
    }

    @objc private func insertDictation() {
        guard acceptsDictation, let draft = dictation,
            let current = (try? AppGroup.dictations())?.first, current.id == draft.id,
            UserDefaults.standard.string(forKey: usedDraftKey) != draft.id.uuidString else { return }
        let proxy = textDocumentProxy
        proxy.insertText(current.insertion(before: proxy.documentContextBeforeInput, after: proxy.documentContextAfterInput))
        UserDefaults.standard.set(draft.id.uuidString, forKey: usedDraftKey)
        dictation = nil
        undo = nil
        lastSpace = nil
        buildRows()
        refresh()
    }

    private var acceptsDictation: Bool {
        guard textDocumentProxy.isSecureTextEntry != true, textDocumentProxy.selectedText?.isEmpty != false else { return false }
        switch textDocumentProxy.keyboardType ?? .default {
        case .default, .twitter, .webSearch: return true
        default: return false
        }
    }

    private func literalButton(_ label: String, output: String) -> UIButton {
        let button = makeKey(label, action: #selector(insertLiteral(_:)))
        literals[button] = output
        return button
    }

    @objc private func insertLiteral(_ sender: UIButton) {
        guard prose, let text = literals[sender] else { return }
        insertedSpace = nil
        textDocumentProxy.insertText(text)
        undo = nil; lastSpace = nil
        refresh()
    }

    private func updateCustomVisibility() {
        dictationRow?.isHidden = !acceptsDictation
        for row in customRowViews { row.isHidden = !prose }
        let visible = rows.arrangedSubviews.filter { !$0.isHidden }.count
        height.constant = CGFloat(visible) * customHeight + 4
    }

    private func keys(_ text: String) -> [UIButton] {
        text.map { character in
            let key = makeKey(String(character), action: #selector(typeKey))
            if character.isLetter { letters.append(key) }
            return key
        }
    }

    @discardableResult
    private func addRow(_ buttons: [UIButton]) -> UIStackView {
        let row = UIStackView(arrangedSubviews: buttons)
        row.spacing = 4
        row.distribution = .fillEqually
        rows.addArrangedSubview(row)
        return row
    }

    private func makeKey(_ title: String, action: Selector, event: UIControl.Event = .touchUpInside) -> UIButton {
        let button = UIButton(type: .system)
        button.setTitle(title, for: .normal)
        button.setTitleColor(.label, for: .normal)
        button.backgroundColor = .secondarySystemGroupedBackground
        button.layer.cornerRadius = CGFloat(layer.cornerRadius ?? 6)
        if layer.keyBorders == true { button.layer.borderWidth = 1; button.layer.borderColor = UIColor.separator.cgColor }
        let size = CGFloat(title.count > 1 ? 16 : 22) * CGFloat(layer.fontPercent ?? 100) / 100
        let base = UIFont.systemFont(ofSize: size, weight: layer.fontFamily == "sans-serif-medium" ? .medium : .regular)
        let design: UIFontDescriptor.SystemDesign = layer.fontFamily == "monospace" ? .monospaced : layer.fontFamily == "serif" ? .serif : .default
        button.titleLabel?.font = UIFont(descriptor: base.fontDescriptor.withDesign(design) ?? base.fontDescriptor, size: size)
        button.titleLabel?.adjustsFontSizeToFitWidth = true
        button.titleLabel?.minimumScaleFactor = 0.6
        button.addTarget(self, action: #selector(touch(_:)), for: .touchDown)
        button.addTarget(self, action: #selector(releaseKey(_:)), for: [.touchCancel, .touchUpOutside, .touchUpInside])
        button.addTarget(self, action: action, for: event)
        return button
    }

    @objc private func touch(_ key: UIButton) {
        if settings[.haptics] { feedback.impactOccurred() }
        guard settings[.preview], prose, letters.contains(key) else { return }
        let bubble = UILabel(frame: key.bounds.insetBy(dx: -4, dy: 0).offsetBy(dx: 0, dy: -key.bounds.height))
        bubble.tag = 73
        bubble.text = key.currentTitle
        bubble.textAlignment = .center
        bubble.font = .systemFont(ofSize: 28)
        bubble.backgroundColor = .systemBackground
        bubble.layer.cornerRadius = 8
        bubble.clipsToBounds = true
        if let row = key.superview { rows.bringSubviewToFront(row) }
        key.addSubview(bubble)
    }

    @objc private func releaseKey(_ key: UIButton) { key.viewWithTag(73)?.removeFromSuperview() }
    @objc private func toggleSymbols() {
        symbols.toggle()
        extra = false
        buildRows()
        refresh()
    }

    @objc private func toggleShift() {
        if symbols {
            extra.toggle()
            buildRows()
            refresh()
        } else {
            setShift(!shifted)
        }
    }

    private func setShift(_ value: Bool) {
        shifted = value
        shift?.backgroundColor = value ? .systemGray3 : .secondarySystemGroupedBackground
        for key in letters {
            key.setTitle(value ? key.currentTitle?.uppercased() : key.currentTitle?.lowercased(), for: .normal)
        }
    }

    private func refresh() {
        updateCustomVisibility()
        let proxy = textDocumentProxy
        let before = prose ? (proxy.documentContextBeforeInput ?? "") : ""
        let mode = proxy.autocapitalizationType ?? .sentences
        let capital =
            mode == .allCharacters || (mode == .words && (before.last?.isWhitespace ?? true))
            || (mode == .sentences && Typing.startsSentence(before))
        setShift(settings[.caps] && prose && capital)
        pending?.cancel()
        clearStrip()
        guard settings[.suggestions] && prose else { return }
        // UITextChecker is main-actor isolated. Coalesce rapid thumb taps.
        let work = DispatchWorkItem { [weak self] in self?.updateStrip() }
        pending = work
        DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(45), execute: work)
    }

    // Give UITextChecker the preceding text when available. Its ranges
    // are UTF-16 offsets, including when an emoji precedes the active word.
    private func checkerInput(_ word: String) -> (text: String, range: NSRange) {
        let text = String((textDocumentProxy.documentContextBeforeInput ?? word).suffix(160))
        guard text.hasSuffix(word) else { return (word, NSRange(location: 0, length: word.utf16.count)) }
        return (text, NSRange(location: text.utf16.count - word.utf16.count, length: word.utf16.count))
    }

    private func spelling(_ input: (text: String, range: NSRange)) -> (known: Bool, guesses: [String]) {
        let marked = checker.rangeOfMisspelledWord(in: input.text, range: input.range,
            startingAt: input.range.location, wrap: false, language: "en_US")
        guard marked == input.range else { return (marked.location == NSNotFound, []) }
        return (false, checker.guesses(forWordRange: input.range, in: input.text, language: "en_US") ?? [])
    }

    private func correction(_ word: String) -> String? {
        if word == "i" { return "I" }
        let input = typingInput
        if let offered, offered.input == input && offered.id == textDocumentProxy.documentIdentifier {
            return offeredCorrection
        }
        // Space can arrive before the coalesced strip, or while suggestions are hidden.
        let checked = spelling(checkerInput(word))
        guard let english else { return Typing.replacement(for: word, guesses: checked.guesses) }
        return dictionaryQueue.sync {
            let context = input.flatMap { englishContext?.after($0.older, $0.previous) } ?? []
            let predicted = english.predictions(after: input?.previous ?? "", context: context)
            let match = english.matches(word, known: checked.known, guesses: checked.guesses, context: predicted, model: englishContext)
            return match.automatic ? Typing.replacement(for: word, guesses: match.guesses) : nil
        }
    }

    private func clearStrip() {
        stripRevision &+= 1
        offeredCorrection = nil
        offered = nil
        suggestions = Typing.Suggestions(items: [], standard: [])
        if !allSuggestions.isHidden { allSuggestions.reloadData() }
        allSuggestions.isHidden = true
        moreButton?.isEnabled = false
        moreButton?.isHidden = true
        for button in candidates {
            button.setTitle(nil, for: .normal)
            button.setImage(nil, for: .normal)
            button.accessibilityLabel = nil
            button.isEnabled = false
        }
    }

    private func updateStrip() {
        clearStrip()
        guard settings[.suggestions], !candidates.isEmpty, let current = typingInput else { return }
        let word = current.word
        let id = textDocumentProxy.documentIdentifier, revision = stripRevision
        let lexicon = english, model = englishContext
        let input = word.isEmpty ? nil : checkerInput(word)
        let checked = input.map(spelling) ?? (known: false, guesses: [])
        let completions = input.flatMap {
            checker.completions(forPartialWordRange: $0.range, in: $0.text, language: "en_US")
        } ?? []
        let key = word.lowercased()
        let shortcutsForKey = (personal[key] ?? []) + (shortcuts[key] ?? [])
        let index = bundled
        dictionaryQueue.async { [weak self] in
            let matches = shortcutsForKey + index.matches(key)
            let context = model?.after(current.older, current.previous) ?? []
            let predicted = lexicon?.predictions(after: current.previous, context: context) ?? context
            let ranked: Typing.Suggestions
            var correction: String?
            if word.isEmpty {
                let next = predicted.map(\.word)
                ranked = Typing.Suggestions(items: next, standard: Set(next))
            } else {
                let match = lexicon?.matches(word, known: checked.known, guesses: checked.guesses, context: predicted, model: model)
                    ?? EnglishTyping.Matches(guesses: checked.guesses, leading: 0, automatic: true)
                let completed = lexicon?.completions(completions, for: word, context: predicted, previous: current.previous) ?? completions
                let prefer = lexicon?.prefersCompletions(for: word, among: completed) == true
                ranked = Typing.suggestions(word: word, known: checked.known || lexicon?.recognizes(word) == true,
                    guesses: match.guesses, completions: completed, shortcuts: matches, leadingGuesses: match.leading,
                    allowAutomatic: match.automatic, preferCompletions: prefer)
                if match.automatic { correction = Typing.replacement(for: word, guesses: match.guesses) }
            }
            DispatchQueue.main.async { [weak self, correction] in
                guard let self, self.stripRevision == revision, self.textDocumentProxy.documentIdentifier == id,
                      self.typingInput == current else { return }
                self.offered = (id, current)
                self.offeredCorrection = correction
                self.suggestions = ranked
                self.showCandidates()
            }
        }
    }

    // These are pictures only. Selection always commits the original Unicode mnemonic.
    private func earlyLetter(_ title: String) -> UIImage? {
        guard title.count == 1, let sign = title.first, let key = offered?.input.word.lowercased(),
              bundled.usesEarlyLetter(title, for: key), let sheet = earlyLetters,
              let index = Array("𓃾𓉐𓌙𓉿𓀠𓌉𓏭𓉗𓄤𓂝𓂧𓍢𓈖𓆓𓊽𓁹𓂋𓇉𓎗𓁶𓌔𓏴").firstIndex(of: sign)
        else { return nil }
        let size = CGFloat(sheet.width) / 6
        let tile = CGRect(x: CGFloat(index % 6) * size, y: CGFloat(index / 6) * size, width: size, height: size)
        guard let glyph = sheet.cropping(to: tile) else { return nil }
        return UIImage(cgImage: glyph, scale: size / 26, orientation: .up).withRenderingMode(.alwaysTemplate)
    }

    private func showCandidates() {
        for (button, title) in zip(candidates, items) {
            let picture = earlyLetter(title)
            button.setImage(picture, for: .normal)
            button.setTitle(picture == nil ? title : nil, for: .normal)
            button.accessibilityLabel = title
            button.isEnabled = true
        }
        if items.count > candidates.count {
            moreButton?.isHidden = false
            moreButton?.isEnabled = true
            updateDisclosure()
        }
    }

    private func updateDisclosure() {
        let open = !allSuggestions.isHidden
        moreButton?.setImage(UIImage(systemName: open ? "chevron.up" : "chevron.down"), for: .normal)
        moreButton?.accessibilityLabel = open ? "Close suggestions" : "More suggestions"
    }

    @objc private func toggleCandidates() {
        guard let offered, offered.id == textDocumentProxy.documentIdentifier, typingInput == offered.input else {
            clearStrip()
            return
        }
        allSuggestions.isHidden.toggle()
        if !allSuggestions.isHidden {
            allSuggestions.reloadData()
            allSuggestions.setContentOffset(.zero, animated: false)
        }
        updateDisclosure()
    }

    func tableView(_ tableView: UITableView, numberOfRowsInSection section: Int) -> Int { items.count }

    func tableView(_ tableView: UITableView, cellForRowAt indexPath: IndexPath) -> UITableViewCell {
        let cell = tableView.dequeueReusableCell(withIdentifier: "candidate", for: indexPath)
        var content = cell.defaultContentConfiguration()
        let value = items[indexPath.row]
        content.image = earlyLetter(value)
        content.text = content.image == nil ? value : nil
        cell.accessibilityLabel = value
        cell.contentConfiguration = content
        return cell
    }

    func tableView(_ tableView: UITableView, didSelectRowAt indexPath: IndexPath) {
        guard items.indices.contains(indexPath.row) else { return }
        accept(items[indexPath.row])
    }

    private func replace(_ old: String, with new: String) {
        for _ in old { textDocumentProxy.deleteBackward() }
        textDocumentProxy.insertText(new)
    }

    @objc private func choose(_ key: UIButton) {
        guard let index = candidates.firstIndex(of: key), items.indices.contains(index) else { return }
        accept(items[index])
    }

    private func accept(_ title: String) {
        let proxy = textDocumentProxy
        guard let offered, offered.id == proxy.documentIdentifier, typingInput == offered.input,
            let before = proxy.documentContextBeforeInput, before.hasSuffix(offered.input.word)
        else { return }
        undo = nil
        lastSpace = nil
        insertedSpace = nil
        if suggestions.shouldAddSpace(afterAccepting: title, following: proxy.documentContextAfterInput) {
            let output = title + " "
            let suffix = String((before.dropLast(offered.input.word.count) + output).suffix(48))
            replace(offered.input.word, with: output)
            insertedSpace = Typing.InsertedSpace(document: offered.id, suffix: suffix)
            keepLiteral = nil
        } else {
            replace(offered.input.word, with: title)
            keepLiteral = (offered.id, title)
        }
        refresh()
    }

    @objc private func backspace() {
        insertedSpace = nil
        let proxy = textDocumentProxy
        if let undo, prose, undo.id == proxy.documentIdentifier,
            proxy.documentContextBeforeInput?.hasSuffix(undo.text) == true
        {
            replace(undo.text, with: undo.original)
            keepLiteral = (undo.id, undo.original)
        } else {
            keepLiteral = nil
            proxy.deleteBackward()
        }
        undo = nil
        lastSpace = nil
        refresh()
    }

    @objc private func typeKey(_ key: UIButton) {
        guard let title = key.currentTitle else { return }
        let input = title == "space" ? " " : title == "return" ? "\n" : title
        let proxy = textDocumentProxy
        let now = ProcessInfo.processInfo.systemUptime
        let previousSpace = lastSpace
        let space = insertedSpace
        insertedSpace = nil
        let literal = keepLiteral
        keepLiteral = nil
        undo = nil
        lastSpace = nil
        if prose, let space, space.canReplace(with: input, in: proxy.documentIdentifier,
            before: proxy.documentContextBeforeInput, after: proxy.documentContextAfterInput)
        {
            replace(" ", with: input)
        } else if input == " ", settings[.doubleSpace], let previousSpace, now - previousSpace < 0.65, prose,
            let before = proxy.documentContextBeforeInput, before.last == " ",
            let previous = before.dropLast().last, previous.isLetter || previous.isNumber
        {
            replace(" ", with: ". ")
            undo = (proxy.documentIdentifier, ". ", " ")
        } else if settings[.correction], " .,!?;:\n".contains(input), let word,
            personal[word.lowercased()] == nil, shortcuts[word.lowercased()] == nil,
            !(literal?.id == proxy.documentIdentifier && literal?.word == word),
            let corrected = correction(word), bundled.allowsCorrection(of: word, to: corrected)
        {
            replace(word, with: corrected + input)
            undo = (proxy.documentIdentifier, corrected + input, word)
        } else {
            proxy.insertText(input)
            if input == " " { lastSpace = now }
        }
        if symbols && (input == " " || input == "'") {
            symbols = false
            buildRows()
        }
        refresh()
    }
}

