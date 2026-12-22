import IGNGBBS
import IGNGCore
import SwiftUI

@main
struct BBSApp: App {
    var body: some Scene {
        WindowGroup {
            BentoRoot(auth: .application) {
                BBSHome()
            }
        }
    }
}
