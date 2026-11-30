// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "MaoP3Core",
    products: [.library(name: "MaoP3Core", targets: ["MaoP3Core"])],
    targets: [
        .target(name: "MaoP3Core", path: "MaoP3/Core"),
        .testTarget(name: "MaoP3CoreTests", dependencies: ["MaoP3Core"], path: "Tests/Core")
    ]
)
