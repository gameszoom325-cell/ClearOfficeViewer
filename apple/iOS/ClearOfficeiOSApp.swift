import SwiftUI
import ClearOfficeCore

@main
struct ClearOfficeiOSApp: App {
    @StateObject private var model = ClearOfficeWorkspaceModel()

    var body: some Scene {
        WindowGroup {
            iOSRootRouterView(model: model)
                .preferredColorScheme(colorSchemeFor(model.settingsStore.settings.themeMode))
                .onOpenURL { url in
                    model.openURL(url, importCopy: true)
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

struct iOSRootRouterView: View {
    @ObservedObject var model: ClearOfficeWorkspaceModel
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass
    @Environment(\.colorScheme) private var envColorScheme

    private var colors: ClearOfficeColors {
        let dark = envColorScheme == .dark || model.settingsStore.settings.themeMode == .dark
        return ClearOfficeColors.mobile(dark: dark)
    }

    var body: some View {
        Group {
            if horizontalSizeClass == .regular {
                // Dedicated iPad Adaptive Split-View + Multi-Tab + Apple Pencil Workspace
                iPadWorkspaceView(model: model, colors: colors)
            } else {
                // Exact Stitch Mobile Design for iPhone (All 15 Screens)
                iPhoneRootView(model: model, colors: colors)
            }
        }
        .alert("Document Error", isPresented: Binding(
            get: { model.errorAlertMessage != nil },
            set: { if !$0 { model.errorAlertMessage = nil } }
        )) {
            Button("OK", role: .cancel) { model.errorAlertMessage = nil }
        } message: {
            Text(model.errorAlertMessage ?? "")
        }
    }
}
