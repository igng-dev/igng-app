import IGNGInk
import IGNGCore
import SwiftUI

@main
struct InkApp: App {
    var body: some Scene {
        WindowGroup {
            BentoRoot(auth: .application) {
                InkHome()
            }
        }
    }
}
