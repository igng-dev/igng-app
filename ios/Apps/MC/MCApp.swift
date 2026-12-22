import IGNGMC
import IGNGCore
import SwiftUI

@main
struct MCApp: App {
    var body: some Scene {
        WindowGroup {
            BentoRoot(auth: .application) {
                MCHome()
            }
        }
    }
}
