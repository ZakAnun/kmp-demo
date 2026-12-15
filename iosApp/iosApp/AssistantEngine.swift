import Foundation
import UIKit
import Shared
import LiteRTLM
import FoundationModels

final class BundledAssistantEngine: NSObject, IosAssistantEngine {
    private static let unavailable = "当前系统无法执行"
    private static let backendGpu = "gpu"
    private static let backendCpu = "cpu"
    private var engine: Engine?
    private var openedBackend = ""

    func prepare(fileName: String) -> Bool {
        guard let path = bundledModelPath(fileName) else { return false }
        if openBackend(path: path, backend: .gpu, name: Self.backendGpu) { return true }
        return openBackend(path: path, backend: .cpu(), name: Self.backendCpu)
    }

    func prepareCpu(fileName: String) -> Bool {
        guard let path = bundledModelPath(fileName) else { return false }
        return openBackend(path: path, backend: .cpu(), name: Self.backendCpu)
    }

    func liveBackend() -> String {
        openedBackend
    }

    func bundledFileBytes(fileName: String) -> Int64 {
        guard let path = bundledModelPath(fileName) else { return 0 }
        guard let attributes = try? FileManager.default.attributesOfItem(atPath: path),
              let size = attributes[.size] as? NSNumber else {
            return 0
        }
        return size.int64Value
    }

    func releasePrepared() {
        engine = nil
        openedBackend = ""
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
            let presented = invokeOnMain { presentShare(text: text) }
            return presented ? "" : Self.unavailable
        }
        if let open = kind as? IosExecutionOpenUrl {
            guard let destination = URL(string: open.url) else { return Self.unavailable }
            return openObserved(destination)
        }
        return Self.unavailable
    }

    private func bundledModelPath(_ fileName: String) -> String? {
        Bundle.main.path(
            forResource: (fileName as NSString).deletingPathExtension,
            ofType: "litertlm"
        )
    }

    private func openBackend(path: String, backend: Backend, name: String) -> Bool {
        releasePrepared()
        do {
            let config = try EngineConfig(modelPath: path, backend: backend, cacheDir: NSTemporaryDirectory())
            let created = Engine(engineConfig: config)
            do {
                try awaitInitialize(created)
            } catch {
                return false
            }
            engine = created
            openedBackend = name
            return true
        } catch {
            return false
        }
    }

    private func invokeOnMain<T>(_ work: () -> T) -> T {
        if Thread.isMainThread {
            return work()
        }
        return DispatchQueue.main.sync(execute: work)
    }

    private func openObserved(_ url: URL) -> String {
        if Thread.isMainThread {
            return waitForOpen(url)
        }
        let box = ResultBox<String>()
        let semaphore = DispatchSemaphore(value: 0)
        DispatchQueue.main.async {
            self.finishOpen(url) { value in
                box.value = value
                semaphore.signal()
            }
        }
        semaphore.wait()
        return box.value ?? Self.unavailable
    }

    private func waitForOpen(_ url: URL) -> String {
        var outcome: String?
        finishOpen(url) { outcome = $0 }
        while outcome == nil {
            RunLoop.current.run(mode: .default, before: Date(timeIntervalSinceNow: 0.05))
        }
        return outcome ?? Self.unavailable
    }

    private func finishOpen(_ url: URL, done: @escaping (String) -> Void) {
        UIApplication.shared.open(url, options: [:]) { success in
            done(success ? "" : Self.unavailable)
        }
    }

    private func presentShare(text: String) -> Bool {
        let controller = UIActivityViewController(activityItems: [text], applicationActivities: nil)
        guard let presenter = sharePresenter(),
              let anchor = presenter.viewIfLoaded,
              anchor.window != nil else {
            return false
        }
        if let popover = controller.popoverPresentationController {
            popover.sourceView = anchor
            popover.sourceRect = CGRect(x: anchor.bounds.midX, y: anchor.bounds.midY, width: 1, height: 1)
            popover.permittedArrowDirections = []
        }
        presenter.present(controller, animated: true)
        return true
    }

    private func sharePresenter() -> UIViewController? {
        let scenes = UIApplication.shared.connectedScenes
        let windowScenes = scenes.compactMap { $0 as? UIWindowScene }
        let scene = windowScenes.first {
            $0.activationState == .foregroundActive || $0.activationState == .foregroundInactive
        } ?? (scenes.first as? UIWindowScene)
        guard let scene else { return nil }
        guard var presenter = (scene.keyWindow ?? scene.windows.first)?.rootViewController else {
            return nil
        }
        while let presented = presenter.presentedViewController {
            presenter = presented
        }
        return presenter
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
