import SwiftUI
import ComposeApp

/// Bettet die Compose-Oberfläche (Kotlin, MainViewController.kt) in SwiftUI ein.
struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController { MainViewControllerKt.MainViewController() }
    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

struct ContentView: View {
    var body: some View {
        ComposeView().ignoresSafeArea(.keyboard) // Compose behandelt die Systemleisten selbst
    }
}
