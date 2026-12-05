import AVFoundation
import Foundation

/// Lecture des réponses à voix haute avec une voix française du système.
@MainActor
final class Speaker {
    static let shared = Speaker()

    private let synthesizer = AVSpeechSynthesizer()
    /// Le délégué du synthétiseur est une référence faible : on le garde ici.
    private let releaser = AudioSessionReleaser()

    func speak(_ text: String) {
        let clean = Self.speakable(text)
        guard !clean.isEmpty else { return }
        synthesizer.delegate = releaser
        synthesizer.stopSpeaking(at: .immediate)
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .spokenAudio, options: [.duckOthers])
        try? AVAudioSession.sharedInstance().setActive(true)
        let utterance = AVSpeechUtterance(string: clean)
        utterance.voice = AVSpeechSynthesisVoice(language: "fr-FR")
        synthesizer.speak(utterance)
    }

    func stop() {
        synthesizer.stopSpeaking(at: .immediate)
    }

    /// Sans Markdown, liens ni identifiants techniques. L'appli PC (`speech.ts`) retire en plus les blocs de code
    /// et les émojis.
    static func speakable(_ text: String) -> String {
        var result = text
        let replacements: [(String, String)] = [
            (#"\[([^\]]+)\]\([^)]+\)"#, "$1"),
            (#"https?://\S+"#, "le lien"),
            (#"\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\b"#, ""),
            (#"[*_#>`|]"#, " "),
            (#"\s+"#, " "),
        ]
        for (pattern, template) in replacements {
            result = result.replacingOccurrences(of: pattern, with: template, options: .regularExpression)
        }
        return result.trimmingCharacters(in: .whitespacesAndNewlines)
    }
}

/// Fin ou arrêt d'une lecture : la session audio est rendue, pour que la musique ou le podcast baissés
/// par .duckOthers reprennent leur volume.
private final class AudioSessionReleaser: NSObject, AVSpeechSynthesizerDelegate {
    func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didFinish utterance: AVSpeechUtterance) {
        releaseSession(after: synthesizer)
    }

    func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didCancel utterance: AVSpeechUtterance) {
        releaseSession(after: synthesizer)
    }

    /// Ne rend la session que si plus rien n'est lu et qu'elle est encore réglée pour la lecture :
    /// la dictée (SpeechInput) a pu la reprendre entre-temps.
    private func releaseSession(after synthesizer: AVSpeechSynthesizer) {
        DispatchQueue.main.async {
            let session = AVAudioSession.sharedInstance()
            guard !synthesizer.isSpeaking, session.category == .playback else { return }
            try? session.setActive(false, options: .notifyOthersOnDeactivation)
        }
    }
}
