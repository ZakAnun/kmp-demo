import Foundation
import UIKit
import Shared
import LiteRTLM
import FoundationModels
import EventKit
import EventKitUI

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
            NSLog("AssistantModel Gemma\n%@", response)
            return response
        } catch {
            NSLog("AssistantModel Gemma error %@", "\(error)")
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
        if let editor = kind as? IosExecutionCalendarEditor {
            return CalendarEditorHost.shared.present(editor)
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
                NSLog("AssistantModel System\n%@", response.content)
                box.value = response.content
            } catch {
                NSLog("AssistantModel System error %@", "\(error)")
                box.value = ""
            }
            semaphore.signal()
        }
        semaphore.wait()
        return box.value ?? ""
    }
}

private final class CalendarEditorHost: NSObject, EKEventEditViewDelegate {
    static let shared = CalendarEditorHost()
    private let store = EKEventStore()

    func present(_ editor: IosExecutionCalendarEditor) -> String {
        let granted = requestAccess()
        if !granted { return "当前系统无法执行" }
        let shown: Bool
        if Thread.isMainThread {
            shown = show(editor)
        } else {
            shown = DispatchQueue.main.sync { show(editor) }
        }
        return shown ? "" : "当前系统无法执行"
    }

    private func requestAccess() -> Bool {
        let box = ResultBox<Bool>()
        let semaphore = DispatchSemaphore(value: 0)
        let finish: (Bool) -> Void = { granted in
            box.value = granted
            semaphore.signal()
        }
        if #available(iOS 17.0, *) {
            store.requestFullAccessToEvents { granted, _ in finish(granted) }
        } else {
            store.requestAccess(to: .event) { granted, _ in finish(granted) }
        }
        semaphore.wait()
        return box.value == true
    }

    private func show(_ editor: IosExecutionCalendarEditor) -> Bool {
        guard let presenter = presenter() else { return false }
        let start = Date(timeIntervalSince1970: Double(editor.startMillis) / 1000.0)
        let end = Date(timeIntervalSince1970: Double(editor.endMillis) / 1000.0)
        let event: EKEvent
        if editor.mode == "edit" {
            let predicate = store.predicateForEvents(withStart: start, end: end, calendars: nil)
            event = store.events(matching: predicate).first ?? EKEvent(eventStore: store)
        } else {
            event = EKEvent(eventStore: store)
        }
        if event.calendar == nil {
            event.calendar = store.defaultCalendarForNewEvents
        }
        guard event.calendar != nil else { return false }
        event.title = editor.title
        event.notes = [editor.content, editor.notes].filter { !$0.isEmpty }.joined(separator: "\n")
        event.startDate = start
        event.endDate = end
        let controller = EKEventEditViewController()
        controller.eventStore = store
        controller.event = event
        controller.editViewDelegate = self
        presenter.present(controller, animated: true)
        return true
    }

    private func presenter() -> UIViewController? {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let scene = scenes.first {
            $0.activationState == .foregroundActive || $0.activationState == .foregroundInactive
        } ?? scenes.first
        guard var controller = (scene?.keyWindow ?? scene?.windows.first)?.rootViewController else {
            return nil
        }
        while let presented = controller.presentedViewController {
            controller = presented
        }
        return controller
    }

    func eventEditViewController(
        _ controller: EKEventEditViewController,
        didCompleteWith action: EKEventEditViewAction
    ) {
        controller.dismiss(animated: true)
    }
}

private final class ResultBox<T> {
    var value: T?
}
