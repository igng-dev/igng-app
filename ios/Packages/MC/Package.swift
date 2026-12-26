// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "IGNGMC",
    platforms: [.iOS("17.4"), .macOS(.v14)],
    products: [.library(name: "IGNGMC", targets: ["IGNGMC"])],
    dependencies: [.package(path: "../Core")],
    targets: [
        .target(name: "IGNGMC", dependencies: [.product(name: "IGNGCore", package: "Core")]),
        .testTarget(name: "IGNGMCTests", dependencies: ["IGNGMC"])
    ]
)
