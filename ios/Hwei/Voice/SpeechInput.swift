import AVFoundation
import Foundation
import Speech

/// Dictée en français avec la reconnaissance vocale d'Apple, sur l'appareil quand c'est possible.
@MainActor
@Observable
final class SpeechInput {
    enum State: Equatable {
        case idle
        case listening
        case unavailable(String)
    }

    private(set) var state: State = .idle
    private(set) var transcript = ""

    @ObservationIgnored private let recognizer = SFSpeechRecognizer(locale: Locale(identifier: "fr-FR"))
    @ObservationIgnored private let engine = AVAudioEngine()
    @ObservationIgnored private var request: SFSpeechAudioBufferRecognitionRequest?
    @ObservationIgnored private var task: SFSpeechRecognitionTask?
    /// Numéro de l'écoute en cours, changé à chaque arrêt : les rappels d'une écoute terminée sont ignorés.
    @ObservationIgnored private var generation = 0

    func start() async {
        guard state != .listening else { return }
        transcript = ""
        guard await Self.authorize() else {
            state = .unavailable("Autorise le micro et la reconnaissance vocale dans Réglages > Hwei.")
            return
        }
        guard let recognizer, recognizer.isAvailable else {
            state = .unavailable("La reconnaissance vocale n'est pas disponible pour le moment.")
            return
        }
        do {
            let session = AVAudioSession.sharedInstance()
            try session.setCategory(.playAndRecord, mode: .measurement, options: [.duckOthers, .defaultToSpeaker])
            try session.setActive(true, options: .notifyOthersOnDeactivation)

            let request = SFSpeechAudioBufferRecognitionRequest()
            request.shouldReportPartialResults = true
            if recognizer.supportsOnDeviceRecognition {
                request.requiresOnDeviceRecognition = true // la voix ne quitte pas l'iPhone
            }
            self.request = request

            let input = engine.inputNode
            input.removeTap(onBus: 0)
            input.installTap(onBus: 0, bufferSize: 1024, format: input.outputFormat(forBus: 0)) { buffer, _ in
                request.append(buffer)
            }
            engine.prepare()
            try engine.start()
            state = .listening

            // Le rappel arrive plus tard sur le fil principal : celui d'une écoute annulée (arrêt puis reprise
            // rapide) ne doit ni écraser le texte ni couper la nouvelle écoute.
            let current = generation
            task = recognizer.recognitionTask(with: request) { [weak self] result, error in
                Task { @MainActor in
                    guard let self, self.generation == current else { return }
                    if let result {
                        self.transcript = result.bestTranscription.formattedString
                    }
                    if error != nil || result?.isFinal == true {
                        self.teardown()
                    }
                }
            }
        } catch {
            teardown()
            state = .unavailable("Impossible d'utiliser le micro : \(error.localizedDescription)")
        }
    }

    /// Arrête l'écoute et renvoie le texte dicté.
    func stop() -> String {
        request?.endAudio()
        let text = transcript.trimmingCharacters(in: .whitespacesAndNewlines)
        teardown()
        return text
    }

    private func teardown() {
        generation += 1
        if engine.isRunning {
            engine.stop()
        }
        engine.inputNode.removeTap(onBus: 0)
        task?.cancel()
        task = nil
        request = nil
        if state == .listening {
            state = .idle
        }
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }

    private static func authorize() async -> Bool {
        let speech = await withCheckedContinuation { continuation in
            SFSpeechRecognizer.requestAuthorization { continuation.resume(returning: $0 == .authorized) }
        }
        guard speech else { return false }
        return await AVAudioApplication.requestRecordPermission()
    }
}
