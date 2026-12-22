// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "IGNGCore",
    platforms: [.iOS("17.4"), .macOS(.v14)],
    products: [.library(name: "IGNGCore", targets: ["IGNGCore"])],
    dependencies: [],
    targets: [
        .target(name: "IGNGCore"),
        .testTarget(name: "IGNGCoreTests", dependencies: ["IGNGCore"])
    ]
)
