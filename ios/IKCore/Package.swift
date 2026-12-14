// swift-tools-version:5.9
import PackageDescription

let package = Package(
    name: "IKCore",
    platforms: [.iOS(.v16), .macOS(.v13)],
    products: [.library(name: "IKCore", targets: ["IKCore"])],
    targets: [
        .target(name: "IKCore"),
        .testTarget(name: "IKCoreTests", dependencies: ["IKCore"]),
    ]
)
