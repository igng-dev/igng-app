// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "IGNGBBS",
    platforms: [.iOS("17.4"), .macOS(.v14)],
    products: [.library(name: "IGNGBBS", targets: ["IGNGBBS"])],
    dependencies: [.package(path: "../Core")],
    targets: [
        .target(name: "IGNGBBS", dependencies: [.product(name: "IGNGCore", package: "Core")]),
        .testTarget(
            name: "IGNGBBSTests",
            dependencies: ["IGNGBBS", .product(name: "IGNGCore", package: "Core")]
        )
    ]
)
