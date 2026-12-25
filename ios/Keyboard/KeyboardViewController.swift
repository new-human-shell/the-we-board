import UIKit

final class KeyboardViewController: UIInputViewController {
    private var settings = Settings()
    private var layer = KeyboardLayer()
    private var literals = [UIButton: String]()
    private var customRowViews = [UIStackView]()
    private var customHeight: CGFloat { CGFloat(layer.keyHeight ?? 49) }
    private func color(_ hex: String?) -> UIColor? {
        guard let hex, hex.count == 7, let value = UInt32(hex.dropFirst(), radix: 16) else { return nil }
        return UIColor(red: CGFloat(value >> 16) / 255, green: CGFloat((value >> 8) & 255) / 255,
                       blue: CGFloat(value & 255) / 255, alpha: 1)
    }
    private var personal = [String: [String]]()
    private var shortcuts = [String: String]()
    private var generation = 0
    private let checker = UITextChecker()
    private let feedback = UIImpactFeedbackGenerator(style: .light)
    private let rows = UIStackView()
    private var height: NSLayoutConstraint!
    private var candidates = [UIButton]()
    private var letters = [UIButton]()
    private var shift: UIButton?
    private var symbols = false
    private var extra = false
    private var shifted = false
    private var offered: (id: UUID, word: String)?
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
        height.priority = .defaultHigh
        NSLayoutConstraint.activate([
            height, rows.topAnchor.constraint(equalTo: view.topAnchor, constant: 4),
            rows.bottomAnchor.constraint(equalTo: view.bottomAnchor, constant: -6),
            rows.leadingAnchor.constraint(equalTo: view.safeAreaLayoutGuide.leadingAnchor, constant: 4),
            rows.trailingAnchor.constraint(equalTo: view.safeAreaLayoutGuide.trailingAnchor, constant: -4),
        ])
    }

    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        layer = (try? AppGroup.layer()) ?? KeyboardLayer()
        settings = layer.apply(to: (try? AppGroup.read()) ?? Settings())
        switch layer.theme {
        case "dark", "slate": overrideUserInterfaceStyle = .dark
        case "light": overrideUserInterfaceStyle = .light
        default: overrideUserInterfaceStyle = .unspecified
        }
        view.backgroundColor = layer.theme == "slate" ? UIColor.darkGray : .systemGray5
        personal = (try? settings.mappings()) ?? [:]
        symbols = false
        buildRows()
        refresh()
        guard settings.useSystemShortcuts && settings[.suggestions] else { return }
        let current = generation
        requestSupplementaryLexicon { [weak self] lexicon in
            guard let self, self.generation == current else { return }
            // Only use explicit replacement pairs. Ignore unpaired names and words.
            for entry in lexicon.entries where entry.userInput != entry.documentText {
                self.shortcuts[entry.userInput.lowercased()] = entry.documentText
            }
            self.updateStrip()
        }
    }

    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        generation += 1
        pending?.cancel()
        shortcuts.removeAll()
        clearStrip()
        undo = nil
        lastSpace = nil
    }

    override func textWillChange(_ textInput: UITextInput?) {
        super.textWillChange(textInput)
        pending?.cancel()
        clearStrip()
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

    private var word: String? {
        guard prose, let before = textDocumentProxy.documentContextBeforeInput else { return nil }
        return Typing.word(before: before, after: textDocumentProxy.documentContextAfterInput ?? "")
    }

    private func buildRows() {
        for row in rows.arrangedSubviews { row.removeFromSuperview() }
        literals.removeAll()
        customRowViews.removeAll()
        candidates = []
        letters = []
        shift = nil
        if settings[.suggestions] {
            candidates = (0..<3).map { _ in
                let button = makeKey("", action: #selector(choose))
                button.titleLabel?.font = .systemFont(ofSize: 17, weight: .medium)
                button.backgroundColor = .clear
                return button
            }
            addRow(candidates)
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

    private func literalButton(_ label: String, output: String) -> UIButton {
        let button = makeKey(label, action: #selector(insertLiteral(_:)))
        literals[button] = output
        return button
    }

    @objc private func insertLiteral(_ sender: UIButton) {
        guard prose, let text = literals[sender] else { return }
        textDocumentProxy.insertText(text)
        undo = nil; lastSpace = nil
        refresh()
    }

    private func updateCustomVisibility() {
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
        let before = proxy.documentContextBeforeInput ?? ""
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

    private func guesses(_ word: String) -> [String] {
        let range = NSRange(location: 0, length: word.utf16.count)
        let marked = checker.rangeOfMisspelledWord(
            in: word, range: range, startingAt: 0, wrap: false, language: "en_US")
        guard marked == range else { return [] }
        return checker.guesses(forWordRange: range, in: word, language: "en_US") ?? []
    }

    private func clearStrip() {
        offered = nil
        for button in candidates {
            button.setTitle(nil, for: .normal)
            button.isEnabled = false
        }
    }

    private func updateStrip() {
        clearStrip()
        guard !candidates.isEmpty, let word else { return }
        let range = NSRange(location: 0, length: word.utf16.count)
        let completions = checker.completions(forPartialWordRange: range, in: word, language: "en_US") ?? []
        var matches = personal[word.lowercased()] ?? []
        if let shortcut = shortcuts[word.lowercased()] { matches.append(shortcut) }
        let items = Typing.suggestions(word: word, guesses: guesses(word), completions: completions, shortcuts: matches)
        offered = (textDocumentProxy.documentIdentifier, word)
        for (button, title) in zip(candidates, items) {
            button.setTitle(title, for: .normal)
            button.isEnabled = true
        }
    }

    private func replace(_ old: String, with new: String) {
        for _ in old { textDocumentProxy.deleteBackward() }
        textDocumentProxy.insertText(new)
    }

    @objc private func choose(_ key: UIButton) {
        guard let offered, let title = key.currentTitle, offered.id == textDocumentProxy.documentIdentifier,
            word == offered.word
        else { return }
        undo = nil
        lastSpace = nil
        replace(offered.word, with: title)
        refresh()
    }

    @objc private func backspace() {
        let proxy = textDocumentProxy
        if let undo, prose, undo.id == proxy.documentIdentifier,
            proxy.documentContextBeforeInput?.hasSuffix(undo.text) == true
        {
            replace(undo.text, with: undo.original)
        } else {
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
        undo = nil
        lastSpace = nil
        if input == " ", settings[.doubleSpace], let previousSpace, now - previousSpace < 0.65, prose,
            let before = proxy.documentContextBeforeInput, before.last == " ",
            let previous = before.dropLast().last, previous.isLetter || previous.isNumber
        {
            replace(" ", with: ". ")
            undo = (proxy.documentIdentifier, ". ", " ")
        } else if settings[.correction], " .,!?;:\n".contains(input), let word,
            personal[word.lowercased()] == nil, shortcuts[word.lowercased()] == nil,
            let corrected = Typing.replacement(for: word, guesses: guesses(word))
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

