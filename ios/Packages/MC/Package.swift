// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "IGNGMC",
    platforms: [.iOS("17.4")],
    products: [.library(name: "IGNGMC", targets: ["IGNGMC"])],
    dependencies: [.package(path: "../Core")],
    targets: [
        .target(name: "IGNGMC", dependencies: [.product(name: "IGNGCore", package: "Core")])
    ]
)
