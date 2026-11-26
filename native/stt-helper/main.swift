// Speech-to-text helper. Usage: stt-helper [locale]
// Prints one JSON object per line: {"type":"partial"|"final"|"error","text":"..."}.
// Writing "stop" to stdin (or closing it) ends the capture and produces the final result.
import AVFoundation
import Foundation
import Speech

func emit(_ type: String, _ text: String) {
    guard let data = try? JSONSerialization.data(withJSONObject: ["type": type, "text": text]) else { return }
    FileHandle.standardOutput.write(data + Data("\n".utf8))
}

func fail(_ message: String) -> Never {
    emit("error", message)
    exit(1)
}

final class Session {
    private let engine = AVAudioEngine()
    private let request = SFSpeechAudioBufferRecognitionRequest()
    private var task: SFSpeechRecognitionTask?
    private var transcript = ""
    private var silence: Timer?
    private var stopping = false

    func start(_ recognizer: SFSpeechRecognizer) {
        request.shouldReportPartialResults = true
        request.requiresOnDeviceRecognition = recognizer.supportsOnDeviceRecognition

        let input = engine.inputNode
        let format = input.outputFormat(forBus: 0)
        guard format.sampleRate > 0, format.channelCount > 0 else { fail("Nenhum microfone disponível.") }
        input.installTap(onBus: 0, bufferSize: 1024, format: format) { [request] buffer, _ in
            request.append(buffer)
        }
        task = recognizer.recognitionTask(with: request) { [weak self] result, error in
            DispatchQueue.main.async { self?.handle(result, error) }
        }
        do {
            engine.prepare()
            try engine.start()
        } catch {
            fail("Não consegui abrir o microfone: \(error.localizedDescription)")
        }
        Timer.scheduledTimer(withTimeInterval: 60, repeats: false) { [weak self] _ in self?.stop() }
    }

    func stop() {
        guard !stopping else { return }
        stopping = true
        engine.stop()
        engine.inputNode.removeTap(onBus: 0)
        request.endAudio()
        // Some recognizers never deliver a final result after silence.
        Timer.scheduledTimer(withTimeInterval: 3, repeats: false) { [weak self] _ in self?.finish() }
    }

    private func handle(_ result: SFSpeechRecognitionResult?, _ error: Error?) {
        if let result {
            let text = result.bestTranscription.formattedString
            if !text.isEmpty { transcript = text }
            if result.isFinal { finish() }
            emit("partial", transcript)
            silence?.invalidate()
            silence = Timer.scheduledTimer(withTimeInterval: 2.5, repeats: false) { [weak self] _ in self?.stop() }
        } else if let error {
            if stopping || !transcript.isEmpty { finish() }
            fail("Falha no reconhecimento: \(error.localizedDescription)")
        }
    }

    private func finish() -> Never {
        emit("final", transcript)
        exit(0)
    }
}

let locale = CommandLine.arguments.count > 1 ? CommandLine.arguments[1] : "pt-BR"
let session = Session()

SFSpeechRecognizer.requestAuthorization { status in
    guard status == .authorized else {
        fail("Permita o Reconhecimento de Fala em Ajustes › Privacidade e Segurança.")
    }
    AVCaptureDevice.requestAccess(for: .audio) { granted in
        guard granted else { fail("Permita o Microfone em Ajustes › Privacidade e Segurança.") }
        DispatchQueue.main.async {
            guard let recognizer = SFSpeechRecognizer(locale: Locale(identifier: locale)), recognizer.isAvailable else {
                fail("Reconhecimento de voz indisponível para \(locale).")
            }
            session.start(recognizer)
        }
    }
}

Thread.detachNewThread {
    while let line = readLine() {
        if line == "stop" { break }
    }
    DispatchQueue.main.async { session.stop() }
}

RunLoop.main.run()
