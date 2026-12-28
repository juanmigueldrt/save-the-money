// swift-tools-version: 5.10
import PackageDescription

// Colores, tipografías, espaciados y componentes de Save the Money,
// sacados de las variables y estilos de texto del archivo de diseño.
let package = Package(
    name: "STMUI",
    defaultLocalization: "es",
    platforms: [.iOS(.v17), .macOS(.v14)],
    products: [
        .library(name: "STMUI", targets: ["STMUI"]),
    ],
    dependencies: [
        .package(path: "../STMCore"),
    ],
    targets: [
        .target(
            name: "STMUI",
            dependencies: ["STMCore"],
            // Figtree y Outfit (licencia SIL OFL 1.1, texto al lado de cada fuente).
            resources: [.copy("Fonts"), .process("Localizable.xcstrings")]
        ),
        .testTarget(name: "STMUITests", dependencies: ["STMUI"])
    ]
)
