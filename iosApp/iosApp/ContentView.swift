import SwiftUI
import Shared
import UIKit

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        SharedFeatureViewControllerKt.SharedFeatureViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

struct ContentView: View {
    init() {
        let config = FeatureLaunchConfig(
            shopId: "sample-shop-001",
            userId: "sample-user"
        )
        SharedFeatureBootstrapKt.installHostContext(config: config)
        let apiKey = Bundle.main.object(forInfoDictionaryKey: "DEEPSEEK_API_KEY") as? String ?? ""
        CloudAccess.shared.install(apiKey: apiKey)
        IosAssistantBridgeKt.installIosAssistantEngineIfEmpty(value: BundledAssistantEngine())
    }

    var body: some View {
        ComposeView()
            .ignoresSafeArea()
    }
}
