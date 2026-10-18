// swift-tools-version:5.9
// Cœur de l'appli iPhone, sans dépendance à UIKit : modèles, lecture SSE, dates, erreurs et requêtes.
// Testable sur macOS comme sur Linux (CI bon marché).
import PackageDescription

let package = Package(
    name: "HweiCore",
    platforms: [.iOS(.v17), .macOS(.v14)],
    products: [
        .library(name: "HweiCore", targets: ["HweiCore"]),
    ],
    targets: [
        .target(name: "HweiCore"),
        .testTarget(name: "HweiCoreTests", dependencies: ["HweiCore"]),
    ],
    swiftLanguageVersions: [.v5]
)
