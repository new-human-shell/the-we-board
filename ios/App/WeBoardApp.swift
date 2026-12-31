import SwiftUI
import UniformTypeIdentifiers

@main
struct WeBoardApp: App {
    var body: some Scene {
        WindowGroup { SetupView() }
    }
}

private struct SettingsFile: FileDocument {
    static var readableContentTypes: [UTType] { [.json] }
    var bytes: Data
    init(_ settings: Settings) throws { bytes = try settings.export() }
    init(configuration: ReadConfiguration) throws {
        guard let data = configuration.file.regularFileContents else { throw SetupError.invalidFile }
        bytes = data
    }
    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: bytes)
    }
}

@MainActor
private struct SetupView: View {
    @State private var saved: Settings?
    @State private var draft = Settings()
    @StateObject private var dictation = Dictation()
    @State private var reviewing = false
    @State private var workshop = false
    @State private var status = ""
    @State private var choosing = false
    @State private var exporting = false
    @State private var file: SettingsFile?
    @State private var error = ""
    @State private var testText = ""
    @State private var loaded = false

    var body: some View {
        NavigationStack {
            Form {
                if reviewing {
                    review
                } else {
                    DictationSection(dictation: dictation)
                    Section("Agent workshop") {
                        Button("Connect agent · My tools") { workshop = true }
                            .disabled(dictation.phase != .ready)
                    }
                    if saved == nil {
                        Section {
                            Text("Match your current keyboard?").font(.title2.bold())
                            Text(
                                "Start with a familiar layout or import a We Board file. Review every switch before saving."
                            )
                        }
                    } else {
                        Section("Keyboard") {
                            Button("Edit settings and shortcuts") {
                                beginReview(saved ?? Settings(), "Your current settings")
                            }
                            Text(
                                "Add We Board in Settings → General → Keyboard → Keyboards → Add New Keyboard. Hold the globe to switch."
                            )
                            TextField("Try We Board here", text: $testText)
                        }
                    }
                    Section {
                        ForEach(Profile.allCases, id: \.self) { profile in
                            Button(profile.rawValue) {
                                var candidate = saved ?? Settings()
                                candidate.apply(profile)
                                beginReview(candidate, "\(profile.rawValue) starting values")
                            }
                        }
                    } header: {
                        Text("Match a keyboard")
                    } footer: {
                        Text(
                            "iOS keeps other keyboards’ settings private. These presets are editable estimates. English (US) is supported."
                        )
                    }
                    Section {
                        Button("Import We Board settings…") { choosing = true }
                        if let saved {
                            Button("Export saved settings…") {
                                do {
                                    file = try SettingsFile(saved)
                                    exporting = true
                                } catch { self.error = error.localizedDescription }
                            }
                        }
                    } footer: {
                        Text("Transfer switches with We Board on Android or iOS. Files exclude personal shortcuts.")
                    }
                    if saved == nil {
                        Button("Skip and use defaults") { save(Settings()) }
                    }
                }
            }
            .navigationTitle(reviewing ? "Review settings" : "We Board")
            .toolbar {
                if reviewing {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("Cancel") { reviewing = false }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Save") { save(draft) }
                    }
                }
            }
            .onAppear {
                guard !loaded else { return }
                loaded = true
                do { saved = try AppGroup.read() } catch { self.error = error.localizedDescription }
            }
            .sheet(isPresented: $workshop) {
                WorkshopScreen(onClose: { workshop = false })
            }
            .fileImporter(isPresented: $choosing, allowedContentTypes: [.json]) { result in
                do {
                    let url = try result.get()
                    let granted = url.startAccessingSecurityScopedResource()
                    defer { if granted { url.stopAccessingSecurityScopedResource() } }
                    let handle = try FileHandle(forReadingFrom: url)
                    defer { try? handle.close() }
                    let bytes = try handle.read(upToCount: Settings.maxBytes) ?? Data()
                    let transfer = try (saved ?? Settings()).importing(bytes)
                    beginReview(
                        transfer.settings,
                        "Read \(transfer.count) switches. Unsupported options such as languages, sound and glide typing are skipped."
                    )
                } catch { self.error = error.localizedDescription }
            }
            .fileExporter(
                isPresented: $exporting, document: file, contentType: .json,
                defaultFilename: "weboard-settings"
            ) { result in
                if case .failure(let failure) = result { self.error = failure.localizedDescription }
            }
            .alert("Settings", isPresented: Binding(get: { !error.isEmpty }, set: { if !$0 { error = "" } })) {
                Button("OK") { error = "" }
            } message: {
                Text(error)
            }
        }
    }

    @ViewBuilder private var review: some View {
        Section {
            ForEach(Option.allCases, id: \.self) { option in
                Toggle(option.label, isOn: Binding(get: { draft[option] }, set: { draft[option] = $0 }))
            }
        } header: {
            Text(status)
        } footer: {
            Text("Haptic feedback depends on iOS and your device.")
        }
        Section {
            NavigationLink("Suggestion languages") { SuggestionGrid(settings: $draft) }
        }
        Section {
            Toggle("Use iOS text shortcuts", isOn: $draft.useSystemShortcuts)
            TextEditor(text: $draft.shortcuts)
                .autocorrectionDisabled()
                .textInputAutocapitalization(.never)
                .frame(minHeight: 90)
                .accessibilityLabel("Personal shortcuts")
        } header: {
            Text("Personal shortcuts")
        } footer: {
            Text(
                "Add one shortcut per line, like girl=𒊩. Turn on suggestions to see matches. The optional iOS lexicon supplies additional shortcuts in memory."
            )
        }
    }

    private func beginReview(_ settings: Settings, _ summary: String) {
        draft = settings
        status = summary
        reviewing = true
    }

    private func save(_ settings: Settings) {
        do {
            try AppGroup.save(settings)
            saved = settings
            reviewing = false
        } catch { self.error = error.localizedDescription }
    }
}

