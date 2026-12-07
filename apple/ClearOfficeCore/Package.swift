// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "ClearOfficeCore",
    platforms: [
        .iOS(.v16),
        .macOS(.v13)
    ],
    products: [
        .library(
            name: "ClearOfficeCore",
            targets: ["ClearOfficeCore"]
        )
    ],
    targets: [
        .target(
            name: "ClearOfficeCore",
            path: "Sources/ClearOfficeCore",
            linkerSettings: [
                .linkedLibrary("sqlite3")
            ]
        ),
        .testTarget(
            name: "ClearOfficeCoreTests",
            dependencies: ["ClearOfficeCore"],
            path: "Tests/ClearOfficeCoreTests"
        )
    ]
)
