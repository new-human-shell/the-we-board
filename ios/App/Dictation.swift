import AVFoundation
import Speech
import SwiftUI

@MainActor
final class Dictation: NSObject, ObservableObject, AVAudioRecorderDelegate {
    enum Phase { case ready, permission, listening, recognizing, polishing }
    @Published private(set) var phase = Phase.ready
    @Published private(set) var drafts: [DictationDraft] = []
    @Published private(set) var pending: URL?
    @Published private(set) var message = ""
    @Published private(set) var preview = ""
    private var recorder: AVAudioRecorder?
    @Published private(set) var recordings: [URL] = []
    private var input: AVAudioFile?
    private var window = DictationWindow()
    private var windowStart: AVAudioFramePosition = 0
    private var batch: UUID?
    private var accumulated = ""
    private var interim = ""
    private var interimEnd: Double = 0
    private var incomplete = false
    private var recognizer: SFSpeechRecognizer?
    private var recognition: SFSpeechRecognitionTask?
    private var processing: UUID?
    private var recognitionTimeout: DispatchWorkItem?
    private var background: UIBackgroundTaskIdentifier = .invalid
    private var editing: Task<Void, Never>?

    private func beginFinishing() {
        guard background == .invalid else { return }
        background = UIApplication.shared.beginBackgroundTask(withName: "Finish We Board dictation") { [weak self] in
            guard let self else { return }
            self.recognitionTimeout?.cancel()
            self.processing = nil
            self.batch = nil
            self.input = nil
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
            recordings = try FileManager.default.contentsOfDirectory(at: directory(),
                includingPropertiesForKeys: [.creationDateKey]).filter { $0.pathExtension == "caf" }.sorted {
                let a = try? $0.resourceValues(forKeys: [.creationDateKey]).creationDate
                let b = try? $1.resourceValues(forKeys: [.creationDateKey]).creationDate
                return (a ?? .distantPast) > (b ?? .distantPast)
            }
            drafts = try AppGroup.dictations()
        } catch { message = error.localizedDescription }
    }

    func toggle() {
        if phase == .listening { finish(); return }
        guard phase == .ready else { return }
        message = ""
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
        let file = dir.appendingPathComponent(UUID().uuidString).appendingPathExtension("caf")
        let session = AVAudioSession.sharedInstance()
        try session.setCategory(.record, mode: .measurement)
        try session.setActive(true)
        let audio = try AVAudioRecorder(url: file, settings: [
            AVFormatIDKey: kAudioFormatLinearPCM, AVSampleRateKey: 16000, AVNumberOfChannelsKey: 1,
            AVLinearPCMBitDepthKey: 16, AVLinearPCMIsFloatKey: false
        ])
        audio.delegate = self
        guard audio.record() else { throw PlanFailure("Couldn’t start the microphone.") }
        recorder = audio; pending = file; preview = ""
        recordings.insert(file, at: 0)
        phase = .listening
    }

    nonisolated func audioRecorderDidFinishRecording(_ recorder: AVAudioRecorder, successfully flag: Bool) {
        Task { @MainActor in
            if self.recorder === recorder { self.finish(interrupted: true) }
        }
    }

    nonisolated func audioRecorderEncodeErrorDidOccur(_ recorder: AVAudioRecorder, error: Error?) {
        Task { @MainActor in
            if self.recorder === recorder { self.finish(interrupted: true) }
        }
    }

    func finish(interrupted: Bool = false) {
        guard phase == .listening else { return }
        recorder?.stop(); recorder = nil
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        if interrupted {
            phase = .ready
            pending = nil
            message = "Recording interrupted. Your audio is saved for transcription."
            reload()
        } else if let file = pending { transcribe(file) }
    }

    func retry(_ file: URL) {
        guard phase == .ready, recordings.contains(file) else { return }
        pending = file
        transcribe(file)
    }

    private func transcribe(_ file: URL) {
        phase = .recognizing
        beginFinishing()
        let ticket = UUID()
        processing = ticket
        accumulated = ""; interim = ""; preview = ""; message = ""; incomplete = false
        Task {
            let permission = await withCheckedContinuation { reply in
                SFSpeechRecognizer.requestAuthorization { reply.resume(returning: $0) }
            }
            guard processing == ticket else { return }
            do {
                guard permission == .authorized else { throw PlanFailure("Allow speech recognition in Settings.") }
                guard let speech = SFSpeechRecognizer(), speech.isAvailable else {
                    throw PlanFailure("Speech recognition is unavailable.")
                }
                recognizer = speech
                input = try AVAudioFile(forReading: file, commonFormat: .pcmFormatFloat32, interleaved: false)
                nextWindow(file, ticket: ticket)
            } catch { fail(error) }
        }
    }

    private func fail(_ error: Error) {
        recognitionTimeout?.cancel()
        processing = nil; batch = nil; input = nil
        recognition?.cancel(); recognition = nil; recognizer = nil
        phase = .ready; pending = nil
        message = "Recording saved for retry. " + error.localizedDescription
        endFinishing()
    }

    private func nextWindow(_ file: URL, ticket: UUID) {
        guard processing == ticket, let input, let recognizer else { return }
        if input.framePosition >= input.length { complete(file); return }
        do {
            windowStart = input.framePosition
            let rate = Int(input.processingFormat.sampleRate)
            guard rate > 0, let buffer = AVAudioPCMBuffer(pcmFormat: input.processingFormat,
                        frameCapacity: AVAudioFrameCount(rate * 25)) else { throw PlanFailure("Invalid audio format.") }
            try input.read(into: buffer)
            guard let channel = buffer.floatChannelData?[0], buffer.frameLength > 0 else {
                throw PlanFailure("Couldn’t read the recording.")
            }
            window = DictationWindow()
            let available = Int(buffer.frameLength)
            while window.frames < available {
                let start = window.frames, end = min(start + max(rate / 20, 1), available)
                var peak: Float = 0
                for i in start..<end { peak = max(peak, abs(channel[i])) }
                if window.add(frames: end - start, peak: peak, rate: rate) { break }
            }
            buffer.frameLength = AVAudioFrameCount(window.frames)
            input.framePosition = windowStart + AVAudioFramePosition(window.frames)
            if !window.hasAudio {
                DispatchQueue.main.async { [weak self] in self?.nextWindow(file, ticket: ticket) }
                return
            }
            let request = SFSpeechAudioBufferRecognitionRequest()
            request.shouldReportPartialResults = true
            request.taskHint = .dictation
            if recognizer.supportsOnDeviceRecognition { request.requiresOnDeviceRecognition = true }
            let current = UUID()
            batch = current; interim = ""; interimEnd = 0
            let timeout = DispatchWorkItem { [weak self] in
                guard let self, self.batch == current else { return }
                self.recognized(file, ticket: ticket, batch: current, text: nil, final: false,
                                covered: 0, failed: true)
            }
            recognitionTimeout = timeout
            DispatchQueue.main.asyncAfter(deadline: .now() + 90, execute: timeout)
            recognition = recognizer.recognitionTask(with: request) { [weak self] result, error in
                let text = result?.bestTranscription.formattedString
                let final = result?.isFinal == true
                let end = result?.bestTranscription.segments.last.map { $0.timestamp + $0.duration } ?? 0
                Task { @MainActor in
                    self?.recognized(file, ticket: ticket, batch: current, text: text, final: final,
                                     covered: end, failed: error != nil)
                }
            }
            request.append(buffer)
            request.endAudio()
        } catch { fail(error) }
    }

    private func joined(_ tail: String) -> String {
        if accumulated.isEmpty { return tail }
        if tail.isEmpty { return accumulated }
        let language = recognizer?.locale.languageCode ?? ""
        return accumulated + (["zh", "ja", "th", "lo", "km", "my"].contains(language) ? "" : " ") + tail
    }

    private func recognized(_ file: URL, ticket: UUID, batch current: UUID, text: String?,
                            final: Bool, covered: Double, failed: Bool) {
        guard processing == ticket, batch == current, let input else { return }
        if let text, !text.isEmpty {
            interim = text
            interimEnd = covered
            preview = joined(text)
        }
        guard final || failed else { return }
        batch = nil
        recognitionTimeout?.cancel(); recognitionTimeout = nil
        if !final { recognition?.cancel() }
        recognition = nil
        if !interim.isEmpty,
           let frame = window.resumeFrame(after: interimEnd, rate: Int(input.processingFormat.sampleRate)) {
            input.framePosition = windowStart + AVAudioFramePosition(frame)
        } else if (!final || interim.isEmpty) && window.lastVoice > 0 {
            incomplete = true
        }
        accumulated = joined(interim)
        preview = accumulated
        DispatchQueue.main.async { [weak self] in self?.nextWindow(file, ticket: ticket) }
    }

    private func complete(_ file: URL) {
        processing = nil; batch = nil; recognition = nil; recognizer = nil; input = nil
        pending = nil
        guard !accumulated.isEmpty, let id = UUID(uuidString: file.deletingPathExtension().lastPathComponent) else {
            fail(PlanFailure("Speech recognition returned no words."))
            return
        }
        let draft = DictationDraft(id: id, original: accumulated, polished: nil)
        do {
            // A failed retry must not overwrite an earlier successful transcript.
            let previous = try AppGroup.dictations().first(where: { $0.id == id })
            if !incomplete || previous == nil { try save(draft) }
        } catch { fail(error); return }
        preview = ""
        if incomplete {
            phase = .ready; endFinishing()
            message = "Some audio could not be transcribed. The original recording is available to retry or export."
        } else { polish(draft) }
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
            if let file = recording(for: draft) { try FileManager.default.removeItem(at: file) }
            reload()
        } catch { message = error.localizedDescription }
    }

    func recording(for draft: DictationDraft) -> URL? {
        recordings.first { UUID(uuidString: $0.deletingPathExtension().lastPathComponent) == draft.id }
    }

    func discardRecording(_ file: URL) {
        guard phase == .ready, recordings.contains(file) else { return }
        do {
            try FileManager.default.removeItem(at: file)
            message = ""; reload()
        } catch { message = error.localizedDescription }
    }

}

@MainActor
struct DictationSection: View {
    @ObservedObject var dictation: Dictation
    @Environment(\.scenePhase) private var scene
    @State private var discard: URL?

    private var label: String {
        switch dictation.phase {
        case .ready: return "Record dictation"
        case .permission: return "Waiting for microphone access…"
        case .listening: return "Listening · Tap to finish"
        case .recognizing: return "Transcribing…"
        case .polishing: return "Editing dictation…"
        }
    }

    var body: some View {
        Section {
            Button { dictation.toggle() } label: {
                if dictation.phase == .ready { Image(systemName: "mic.fill").accessibilityLabel(label) }
                else { Label(label, systemImage: dictation.phase == .listening ? "stop.circle.fill" : "waveform") }
            }
            .disabled(dictation.phase != .ready && dictation.phase != .listening)
            if !dictation.preview.isEmpty { Text(dictation.preview).textSelection(.enabled) }
            if !dictation.message.isEmpty { Text(dictation.message).font(.footnote) }
            if dictation.phase == .ready {
                ForEach(dictation.recordings.filter { file in
                    !dictation.drafts.contains { $0.id.uuidString == file.deletingPathExtension().lastPathComponent }
                }, id: \.self) { file in
                    VStack(alignment: .leading, spacing: 8) {
                        if let date = try? file.resourceValues(forKeys: [.creationDateKey]).creationDate {
                            Text(date.formatted()).font(.caption)
                        }
                        Button("Transcribe saved recording") { dictation.retry(file) }
                        ShareLink("Export recording", item: file)
                        Button("Delete recording", role: .destructive) { discard = file }
                    }.buttonStyle(.borderless)
                }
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
                            if let file = dictation.recording(for: draft) {
                                ShareLink("Export recording", item: file)
                                if dictation.phase == .ready {
                                    Button("Transcribe again") { dictation.retry(file) }
                                }
                            }
                            if draft.polished == nil, dictation.phase == .ready {
                                Button("Clean up with GPT") { dictation.polish(draft) }
                            }
                        }.buttonStyle(.borderless).swipeActions(allowsFullSwipe: false) {
                            if dictation.phase == .ready {
                                Button("Delete", role: .destructive) { dictation.remove(draft) }
                            }
                        }
                    }.navigationTitle("Saved dictation")
                }
            }
        } header: { Text("Dictation") } footer: {
            Text("Tap the mic, speak, then tap Stop. Pauses are kept in the recording. We Board saves your words and sends the transcript to your connected ChatGPT account for cleanup. Return to your text field and tap Insert dictation.")
        }
        .onAppear { dictation.reload() }
        .onChange(of: scene) { next in
            if next == .background { dictation.finish(interrupted: true) }
            if next == .active { dictation.reload() }
        }
        .onReceive(NotificationCenter.default.publisher(for: AVAudioSession.interruptionNotification)) { note in
            if (note.userInfo?[AVAudioSessionInterruptionTypeKey] as? NSNumber)?.uintValue == AVAudioSession.InterruptionType.began.rawValue {
                dictation.finish(interrupted: true)
            }
        }
        .confirmationDialog("Delete this recording?", isPresented: Binding(
            get: { discard != nil }, set: { if !$0 { discard = nil } }), presenting: discard) { file in
            Button("Delete recording", role: .destructive) { dictation.discardRecording(file) }
        }
    }
}
