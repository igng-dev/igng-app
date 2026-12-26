// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "IGNGInk",
    platforms: [.iOS("17.4"), .macOS(.v14)],
    products: [.library(name: "IGNGInk", targets: ["IGNGInk"])],
    dependencies: [.package(path: "../Core")],
    targets: [
        .target(name: "IGNGInk", dependencies: [.product(name: "IGNGCore", package: "Core")]),
        .testTarget(
            name: "IGNGInkTests",
            dependencies: ["IGNGInk", .product(name: "IGNGCore", package: "Core")]
        )
    ]
)
