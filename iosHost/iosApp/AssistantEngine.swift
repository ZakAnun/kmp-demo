import Foundation
import UIKit
import Shared
import LiteRTLM
import FoundationModels

final class BundledAssistantEngine: NSObject, IosAssistantEngine {
    private var engine: Engine?

    func prepare(fileName: String) -> Bool {
        guard let path = Bundle.main.path(forResource: (fileName as NSString).deletingPathExtension, ofType: "litertlm") else {
            return false
        }
        do {
            let config = try EngineConfig(modelPath: path, backend: .cpu(), cacheDir: NSTemporaryDirectory())
            let created = Engine(engineConfig: config)
            try awaitInitialize(created)
            engine = created
            return true
        } catch {
            return false
        }
    }

    func complete(utterance: String) -> String {
        guard let engine else { return "" }
        do {
            let conversation = try awaitCreate(engine)
            let response = try awaitSend(conversation, utterance)
            return response
        } catch {
            return ""
        }
    }

    func systemAvailable() -> Bool {
        if #available(iOS 26.0, *) {
            return SystemLanguageModel.default.isAvailable
        }
        return false
    }

    func systemComplete(utterance: String) -> String {
        if #available(iOS 26.0, *), SystemLanguageModel.default.isAvailable {
            return awaitSystem(utterance)
        }
        return ""
    }

    func execute(command: String, text: String) -> String {
        let kind = IosExecutionKt.classifyIosCommand(command: OsCommand(command: command, parameters: [:]))
        if kind is IosExecutionShare {
            return presentShare(text: text) ? "" : "当前系统无法执行"
        }
        if let open = kind as? IosExecutionOpenUrl {
            guard let destination = URL(string: open.url) else { return "当前系统无法执行" }
            UIApplication.shared.open(destination)
            return ""
        }
        return "当前系统无法执行"
    }

    private func presentShare(text: String) -> Bool {
        let controller = UIActivityViewController(activityItems: [text], applicationActivities: nil)
        guard let scene = UIApplication.shared.connectedScenes.first as? UIWindowScene,
              let root = scene.windows.first?.rootViewController else {
            return false
        }
        root.present(controller, animated: true)
        return true
    }

    private func awaitInitialize(_ created: Engine) throws {
        let box = ResultBox<Error>()
        let semaphore = DispatchSemaphore(value: 0)
        Task.detached {
            do {
                try await created.initialize()
            } catch {
                box.value = error
            }
            semaphore.signal()
        }
        semaphore.wait()
        if let error = box.value {
            throw error
        }
    }

    private func awaitCreate(_ engine: Engine) throws -> Conversation {
        let box = ResultBox<Result<Conversation, Error>>()
        let semaphore = DispatchSemaphore(value: 0)
        Task.detached {
            do {
                box.value = .success(try await engine.createConversation())
            } catch {
                box.value = .failure(error)
            }
            semaphore.signal()
        }
        semaphore.wait()
        switch box.value {
        case .success(let conversation)?:
            return conversation
        case .failure(let error)?:
            throw error
        case nil:
            throw CancellationError()
        }
    }

    private func awaitSend(_ conversation: Conversation, _ utterance: String) throws -> String {
        let box = ResultBox<Result<String, Error>>()
        let semaphore = DispatchSemaphore(value: 0)
        Task.detached {
            do {
                let response = try await conversation.sendMessage(Message(utterance))
                box.value = .success(response.toString)
            } catch {
                box.value = .failure(error)
            }
            semaphore.signal()
        }
        semaphore.wait()
        switch box.value {
        case .success(let text)?:
            return text
        case .failure(let error)?:
            throw error
        case nil:
            return ""
        }
    }

    @available(iOS 26.0, *)
    private func awaitSystem(_ utterance: String) -> String {
        let box = ResultBox<String>()
        let semaphore = DispatchSemaphore(value: 0)
        Task.detached {
            do {
                let response = try await LanguageModelSession().respond(to: utterance)
                box.value = response.content
            } catch {
                box.value = ""
            }
            semaphore.signal()
        }
        semaphore.wait()
        return box.value ?? ""
    }
}

private final class ResultBox<T> {
    var value: T?
}
