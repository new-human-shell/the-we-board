import AVFoundation
import Speech
import SwiftUI

@MainActor
final class Dictation: ObservableObject {
    enum Phase { case ready, permission, listening, recognizing, polishing }
    @Published private(set) var phase = Phase.ready
    @Published private(set) var drafts: [DictationDraft] = []
    @Published private(set) var pending: URL?
    @Published private(set) var message = ""
    @Published private(set) var preview = ""
    private var recorder: AVAudioRecorder?
    private var meter: Timer?
    private var recognizer: SFSpeechRecognizer?
    private var recognition: SFSpeechRecognitionTask?
    private var processing: UUID?
    private var endpoint = DictationEndpoint()
    private var recognitionTimeout: DispatchWorkItem?
    private var background: UIBackgroundTaskIdentifier = .invalid
    private var editing: Task<Void, Never>?

    private func beginFinishing() {
        guard background == .invalid else { return }
        background = UIApplication.shared.beginBackgroundTask(withName: "Finish We Board dictation") { [weak self] in
            guard let self else { return }
            self.recognitionTimeout?.cancel()
            self.processing = nil
            self.recognition?.cancel()
            self.recognition = nil
            self.recognizer = nil
            self.editing?.cancel()
            self.phase = .ready
            self.message = self.pending == nil ? "Your original words are ready to insert." : "Your recording is saved for retry."
            self.endFinishing()
        }
    }

    private func endFinishing() {
        guard background != .invalid else { return }
        UIApplication.shared.endBackgroundTask(background)
        background = .invalid
    }


    private func directory() throws -> URL {
        var dir = try FileManager.default.url(for: .applicationSupportDirectory, in: .userDomainMask,
                                              appropriateFor: nil, create: true).appendingPathComponent("Dictation", isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true,
                                               attributes: [.protectionKey: FileProtectionType.complete])
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try dir.setResourceValues(values)
        return dir
    }

    func reload() {
        guard phase == .ready else { return }
        do {
            drafts = try AppGroup.dictations()
            pending = try FileManager.default.contentsOfDirectory(at: directory(), includingPropertiesForKeys: nil)
                .first { $0.pathExtension == "caf" }
        } catch { message = error.localizedDescription }
    }

    func toggle() {
        if phase == .listening { finish(); return }
        guard phase == .ready else { return }
        message = ""
        if pending != nil { requestRecognition(); return }
        phase = .permission
        Task {
            let allowed = await withCheckedContinuation { reply in
                AVAudioSession.sharedInstance().requestRecordPermission { reply.resume(returning: $0) }
            }
            guard allowed else { phase = .ready; message = "Allow microphone access in Settings to dictate."; return }
            guard UIApplication.shared.applicationState != .background else { phase = .ready; return }
            do { try record() }
            catch {
                recorder?.stop(); recorder = nil
                try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
                phase = .ready; reload(); message = error.localizedDescription
            }
        }
    }

    private func record() throws {
        let dir = try directory()
        // Recover an interrupted capture before opening any new file.
        if let old = try FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: nil)
            .first(where: { $0.pathExtension == "caf" }) {
            pending = old; requestRecognition(); return
        }
        let file = dir.appendingPathComponent(UUID().uuidString).appendingPathExtension("caf")
        let session = AVAudioSession.sharedInstance()
        try session.setCategory(.record, mode: .measurement)
        try session.setActive(true)
        let audio = try AVAudioRecorder(url: file, settings: [
            AVFormatIDKey: kAudioFormatLinearPCM, AVSampleRateKey: 16000, AVNumberOfChannelsKey: 1,
            AVLinearPCMBitDepthKey: 16, AVLinearPCMIsFloatKey: false
        ])
        audio.isMeteringEnabled = true
        guard audio.record() else { throw PlanFailure("Couldn’t start the microphone.") }
        recorder = audio; pending = file; preview = ""; endpoint = DictationEndpoint()
        phase = .listening
        meter = Timer.scheduledTimer(withTimeInterval: 0.2, repeats: true) { [weak self] _ in
            Task { @MainActor in self?.meterTick() }
        }
    }

    private func meterTick() {
        guard let audio = recorder else { return }
        guard audio.isRecording else { finish(); return }
        audio.updateMeters()
        if endpoint.finished(at: audio.currentTime, power: audio.averagePower(forChannel: 0)) { finish() }
    }

    func finish() {
        guard phase == .listening else { return }
        meter?.invalidate(); meter = nil
        recorder?.stop(); recorder = nil
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        requestRecognition()
    }

    private func scheduleRecognitionTimeout(file: URL, ticket: UUID) {
        recognitionTimeout?.cancel()
        let timeout = DispatchWorkItem { [weak self] in
            guard let self, self.processing == ticket else { return }
            self.recognition?.cancel()
            self.recognized(text: nil, final: false, error: PlanFailure("Speech recognition timed out."), file: file, ticket: ticket)
        }
        recognitionTimeout = timeout
        DispatchQueue.main.asyncAfter(deadline: .now() + 90, execute: timeout)
    }

    private func requestRecognition() {
        guard let file = pending else { phase = .ready; return }
        phase = .recognizing
        beginFinishing()
        let ticket = UUID()
        processing = ticket
        Task {
            let permission = await withCheckedContinuation { reply in
                SFSpeechRecognizer.requestAuthorization { reply.resume(returning: $0) }
            }
            guard processing == ticket else { return }
            guard permission == .authorized, let speech = SFSpeechRecognizer(), speech.isAvailable else {
                phase = .ready; endFinishing()
                message = permission == .authorized ? "Speech recognition is unavailable. Your recording is saved." :
                    "Allow speech recognition in Settings to transcribe your saved recording."
                return
            }
            let request = SFSpeechURLRecognitionRequest(url: file)
            request.shouldReportPartialResults = true
            request.taskHint = .dictation
            if speech.supportsOnDeviceRecognition { request.requiresOnDeviceRecognition = true }
            recognizer = speech
            scheduleRecognitionTimeout(file: file, ticket: ticket)
            recognition = speech.recognitionTask(with: request) { [weak self] result, error in
                let text = result?.bestTranscription.formattedString
                let final = result?.isFinal == true
                Task { @MainActor in
                    self?.recognized(text: text, final: final, error: error, file: file, ticket: ticket)
                }
            }
        }
    }

    private func recognized(text: String?, final: Bool, error: Error?, file: URL, ticket: UUID) {
        guard processing == ticket, phase == .recognizing else { return }
        if let text, !text.isEmpty {
            preview = text
            scheduleRecognitionTimeout(file: file, ticket: ticket)
        }
        guard final || error != nil else { return }
        recognitionTimeout?.cancel(); recognitionTimeout = nil
        processing = nil; recognition = nil; recognizer = nil
        guard !preview.isEmpty, let id = UUID(uuidString: file.deletingPathExtension().lastPathComponent) else {
            phase = .ready; endFinishing(); message = "Speech recognition returned no words. Your recording is saved for retry."
            return
        }
        let draft = DictationDraft(id: id, original: preview, polished: nil)
        do {
            try save(draft)
            if final { try FileManager.default.removeItem(at: file); pending = nil }
        } catch { phase = .ready; endFinishing(); message = error.localizedDescription; return }
        preview = ""
        guard final else {
            phase = .ready; endFinishing(); message = "The partial transcript is ready to insert. Retry the saved recording for the rest."
            return
        }
        polish(draft)
    }

    private func save(_ draft: DictationDraft) throws {
        var updated = try AppGroup.dictations()
        updated.save(draft)
        try AppGroup.saveDictations(updated)
        drafts = updated
    }

    func polish(_ draft: DictationDraft) {
        phase = .polishing
        beginFinishing()
        editing = Task {
            do {
                var edited = draft
                edited.polished = try await PlanBridge.polishDictation(draft.original)
                try Task.checkCancellation()
                try save(edited)
                message = "Ready to insert with We Board."
            } catch {
                guard !Task.isCancelled else { return }
                message = "Original ready to insert. " + error.localizedDescription
            }
            phase = .ready
            editing = nil
            endFinishing()
        }
    }

    func remove(_ draft: DictationDraft) {
        guard phase == .ready else { return }
        do {
            let kept = try AppGroup.dictations().filter { $0.id != draft.id }
            try AppGroup.saveDictations(kept)
            drafts = kept
        } catch { message = error.localizedDescription }
    }

    func discardRecording() {
        guard phase == .ready, let file = pending else { return }
        do {
            try FileManager.default.removeItem(at: file)
            pending = nil; preview = ""; message = ""
        } catch { message = error.localizedDescription }
    }
}

@MainActor
struct DictationSection: View {
    @ObservedObject var dictation: Dictation
    @Environment(\.scenePhase) private var scene
    @State private var confirmDiscard = false

    private var label: String {
        switch dictation.phase {
        case .ready: return dictation.pending == nil ? "Dictate with GPT" : "Retry saved recording"
        case .permission: return "Waiting for microphone access…"
        case .listening: return "Listening · Tap to finish"
        case .recognizing: return "Transcribing…"
        case .polishing: return "Cleaning up with GPT…"
        }
    }

    var body: some View {
        Section {
            Button { dictation.toggle() } label: {
                Label(label, systemImage: dictation.phase == .listening ? "stop.circle.fill" : "mic.fill")
            }
            .disabled(dictation.phase != .ready && dictation.phase != .listening)
            if !dictation.preview.isEmpty { Text(dictation.preview).textSelection(.enabled) }
            if !dictation.message.isEmpty { Text(dictation.message).font(.footnote) }
            if dictation.phase == .ready, let file = dictation.pending {
                ShareLink("Export saved recording", item: file)
                Button("Discard recording", role: .destructive) { confirmDiscard = true }
            }
            if let latest = dictation.drafts.first {
                Text(latest.text).textSelection(.enabled)
                NavigationLink("Saved dictation") {
                    List(dictation.drafts) { draft in
                        VStack(alignment: .leading, spacing: 8) {
                            Text(draft.text).textSelection(.enabled)
                            if draft.polished != nil && draft.polished != draft.original {
                                DisclosureGroup("Original") { Text(draft.original).textSelection(.enabled) }
                            }
                            ShareLink("Share text", item: draft.text)
                            if draft.polished == nil, dictation.phase == .ready {
                                Button("Clean up with GPT") { dictation.polish(draft) }
                            }
                        }.swipeActions {
                            if dictation.phase == .ready {
                                Button("Delete", role: .destructive) { dictation.remove(draft) }
                            }
                        }
                    }.navigationTitle("Saved dictation")
                }
            }
        } header: { Text("Dictation") } footer: {
            Text("Speak, then pause. We Board saves your words and sends the transcript to your connected ChatGPT account for cleanup. Return to your text field and tap Insert dictation.")
        }
        .onAppear { dictation.reload() }
        .onChange(of: scene) { next in
            if next == .background { dictation.finish() }
            if next == .active { dictation.reload() }
        }
        .onReceive(NotificationCenter.default.publisher(for: AVAudioSession.interruptionNotification)) { note in
            if (note.userInfo?[AVAudioSessionInterruptionTypeKey] as? NSNumber)?.uintValue == AVAudioSession.InterruptionType.began.rawValue {
                dictation.finish()
            }
        }
        .confirmationDialog("Discard this recording?", isPresented: $confirmDiscard) {
            Button("Discard recording", role: .destructive) { dictation.discardRecording() }
        }
    }
}
