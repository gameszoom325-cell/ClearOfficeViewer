import SwiftUI
import AppKit
import ClearOfficeCore

@main
struct ClearOfficeMacApp: App {
    @StateObject private var model = ClearOfficeWorkspaceModel()
    @NSApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate

    var body: some Scene {
        WindowGroup("ClearOfficeViewer") {
            macOSMainWindowView(model: model)
                .preferredColorScheme(colorSchemeFor(model.settingsStore.settings.themeMode))
                .frame(minWidth: 960, minHeight: 640)
                .onOpenURL { url in
                    model.openURL(url)
                }
                .onAppear {
                    appDelegate.onOpenFiles = { urls in
                        model.openMultipleURLs(urls, importCopy: false)
                    }
                }
        }
        .windowStyle(.titleBar)
        .commands {
            CommandGroup(replacing: .newItem) {
                Button("Open Document...") {
                    NotificationCenter.default.post(name: .clearOfficeOpenFile, object: nil)
                }
                .keyboardShortcut("o", modifiers: .command)

                Button("Close Tab") {
                    model.closeActiveDocument()
                }
                .keyboardShortcut("w", modifiers: .command)
                .disabled(model.activeTab == nil)
            }

            CommandGroup(replacing: .saveItem) {
                Button("Save") {
                    NotificationCenter.default.post(name: .clearOfficeSavePdf, object: nil)
                }
                .keyboardShortcut("s", modifiers: .command)

                Button("Save As...") {
                    NotificationCenter.default.post(name: .clearOfficeSaveAsPdf, object: nil)
                }
                .keyboardShortcut("s", modifiers: [.command, .shift])

                Divider()

                Button("Print...") {
                    NotificationCenter.default.post(name: .clearOfficePrintDoc, object: nil)
                }
                .keyboardShortcut("p", modifiers: .command)
            }

            CommandGroup(after: .textEditing) {
                Button("Find in Document") {
                    NotificationCenter.default.post(name: .clearOfficeToggleFind, object: nil)
                }
                .keyboardShortcut("f", modifiers: .command)
            }

            CommandMenu("View") {
                Button("Zoom In") {
                    NotificationCenter.default.post(name: .clearOfficeZoomIn, object: nil)
                }
                .keyboardShortcut("+", modifiers: .command)

                Button("Zoom Out") {
                    NotificationCenter.default.post(name: .clearOfficeZoomOut, object: nil)
                }
                .keyboardShortcut("-", modifiers: .command)

                Button("Actual Size / Fit Width") {
                    NotificationCenter.default.post(name: .clearOfficeZoomReset, object: nil)
                }
                .keyboardShortcut("0", modifiers: .command)

                Divider()

                Button("Toggle Left Sidebar") {
                    NotificationCenter.default.post(name: .clearOfficeToggleSidebar, object: nil)
                }
                .keyboardShortcut("l", modifiers: [.command, .control])

                Button("Toggle Properties Inspector") {
                    NotificationCenter.default.post(name: .clearOfficeToggleProperties, object: nil)
                }
                .keyboardShortcut("i", modifiers: [.command, .control])
            }
        }
    }

    private func colorSchemeFor(_ mode: ThemeMode) -> ColorScheme? {
        switch mode {
        case .light: return .light
        case .dark: return .dark
        case .system: return nil
        }
    }
}

final class AppDelegate: NSObject, NSApplicationDelegate {
    var onOpenFiles: (([URL]) -> Void)?

    func application(_ application: NSApplication, open urls: [URL]) {
        onOpenFiles?(urls)
    }
}

extension Notification.Name {
    static let clearOfficeOpenFile = Notification.Name("clearOfficeOpenFile")
    static let clearOfficeSavePdf = Notification.Name("clearOfficeSavePdf")
    static let clearOfficeSaveAsPdf = Notification.Name("clearOfficeSaveAsPdf")
    static let clearOfficePrintDoc = Notification.Name("clearOfficePrintDoc")
    static let clearOfficeToggleFind = Notification.Name("clearOfficeToggleFind")
    static let clearOfficeZoomIn = Notification.Name("clearOfficeZoomIn")
    static let clearOfficeZoomOut = Notification.Name("clearOfficeZoomOut")
    static let clearOfficeZoomReset = Notification.Name("clearOfficeZoomReset")
    static let clearOfficeToggleSidebar = Notification.Name("clearOfficeToggleSidebar")
    static let clearOfficeToggleProperties = Notification.Name("clearOfficeToggleProperties")
}
