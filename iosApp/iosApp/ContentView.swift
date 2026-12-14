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
        IosAssistantBridgeKt.installIosAssistantEngine(value: BundledAssistantEngine())
    }

    var body: some View {
        ComposeView()
            .ignoresSafeArea()
            .onDisappear {
                SharedFeatureBootstrapKt.clearHostContext()
                IosAssistantBridgeKt.clearIosAssistantEngine()
            }
    }
}
