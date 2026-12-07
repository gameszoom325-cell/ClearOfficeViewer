import SwiftUI
import ClearOfficeCore

/// Exact Stitch tokens shared cleanly across Mobile (iPhone/iPad) and Desktop (macOS).
public struct ClearOfficeColors {
    public let isDark: Bool
    public let appBackground: Color
    public let canvasBackground: Color
    public let toolbarBackground: Color
    public let surface: Color
    public let surfaceSecondary: Color
    public let surfaceHover: Color
    public let onSurface: Color
    public let onSurfaceMuted: Color
    public let border: Color
    public let accent: Color
    public let onAccent: Color
    public let accentContainer: Color
    public let onAccentContainer: Color

    public let pdfTint = Color(hex: 0xFCE8E6)
    public let pdfInk = Color(hex: 0xC5221F)
    public let docTint = Color(hex: 0xE8F0FE)
    public let docInk = Color(hex: 0x1967D2)
    public let pptTint = Color(hex: 0xFEEFE3)
    public let pptInk = Color(hex: 0xC2410C)
    public let xlsTint = Color(hex: 0xE6F4EA)
    public let xlsInk = Color(hex: 0x137333)
    public let imgTint = Color(hex: 0xF3E8FD)
    public let imgInk = Color(hex: 0x7627BB)

    public let highlightYellow = Color(hex: 0xFEF08A)
    public let highlightGreen = Color(hex: 0xBBF7D0)
    public let highlightBlue = Color(hex: 0xBFDBFE)

    public let annoYellow = Color(hex: 0xFDE047)
    public let annoGreen = Color(hex: 0x86EFAC)
    public let annoBlue = Color(hex: 0x93C5FD)
    public let annoPink = Color(hex: 0xF9A8D4)
    public let annoOrange = Color(hex: 0xFDBA74)

    public let error = Color(hex: 0xD93025)
    public let success = Color(hex: 0x137333)
    public let warning = Color(hex: 0xB06000)

    public static func mobile(dark: Bool) -> ClearOfficeColors {
        if dark {
            return ClearOfficeColors(
                isDark: true,
                appBackground: Color(hex: 0x202124),
                canvasBackground: Color(hex: 0x202124),
                toolbarBackground: Color(hex: 0x292A2D),
                surface: Color(hex: 0x292A2D),
                surfaceSecondary: Color(hex: 0x252629),
                surfaceHover: Color(hex: 0x2E3132),
                onSurface: Color(hex: 0xE8EAED),
                onSurfaceMuted: Color(hex: 0x9AA0A6),
                border: Color(hex: 0x3C4043),
                accent: Color(hex: 0x7BAAF7),
                onAccent: Color(hex: 0x001A41),
                accentContainer: Color(hex: 0x002E69),
                onAccentContainer: Color(hex: 0xD8E2FF)
            )
        } else {
            return ClearOfficeColors(
                isDark: false,
                appBackground: Color(hex: 0xF3F4F6),
                canvasBackground: Color(hex: 0xF3F4F6),
                toolbarBackground: Color(hex: 0xFFFFFF),
                surface: Color(hex: 0xFFFFFF),
                surfaceSecondary: Color(hex: 0xF8F9FA),
                surfaceHover: Color(hex: 0xF0F1F3),
                onSurface: Color(hex: 0x202124),
                onSurfaceMuted: Color(hex: 0x6B7280),
                border: Color(hex: 0xDADCE0),
                accent: Color(hex: 0x356AC3),
                onAccent: Color(hex: 0xFFFFFF),
                accentContainer: Color(hex: 0xD8E2FF),
                onAccentContainer: Color(hex: 0x001A41)
            )
        }
    }

    public static func desktop(dark: Bool) -> ClearOfficeColors {
        if dark {
            return ClearOfficeColors(
                isDark: true,
                appBackground: Color(hex: 0x202124),
                canvasBackground: Color(hex: 0x17181A),
                toolbarBackground: Color(hex: 0x292A2D),
                surface: Color(hex: 0x252629),
                surfaceSecondary: Color(hex: 0x292A2D),
                surfaceHover: Color(hex: 0x2E3132),
                onSurface: Color(hex: 0xE8EAED),
                onSurfaceMuted: Color(hex: 0x9AA0A6),
                border: Color(hex: 0x3C4043),
                accent: Color(hex: 0x7BAAF7),
                onAccent: Color(hex: 0x002E69),
                accentContainer: Color(hex: 0x1F3051),
                onAccentContainer: Color(hex: 0xD8E2FF)
            )
        } else {
            return ClearOfficeColors(
                isDark: false,
                appBackground: Color(hex: 0xF3F4F6),
                canvasBackground: Color(hex: 0xE7E8EB),
                toolbarBackground: Color(hex: 0xFFFFFF),
                surface: Color(hex: 0xFFFFFF),
                surfaceSecondary: Color(hex: 0xF8F9FA),
                surfaceHover: Color(hex: 0xF0F1F3),
                onSurface: Color(hex: 0x202124),
                onSurfaceMuted: Color(hex: 0x6B7280),
                border: Color(hex: 0xDADCE0),
                accent: Color(hex: 0x356AC3),
                onAccent: Color(hex: 0xFFFFFF),
                accentContainer: Color(hex: 0xD8E2FF),
                onAccentContainer: Color(hex: 0x001A41)
            )
        }
    }

    public func badgeColors(for kind: DocumentKind) -> (bg: Color, fg: Color) {
        switch kind {
        case .pdf: return (pdfTint, pdfInk)
        case .word: return (docTint, docInk)
        case .powerpoint: return (pptTint, pptInk)
        case .excel: return (xlsTint, xlsInk)
        case .image: return (imgTint, imgInk)
        case .html, .unknown: return (surfaceSecondary, onSurfaceMuted)
        }
    }
}

public extension Color {
    init(hex: UInt32, alpha: Double = 1.0) {
        let r = Double((hex >> 16) & 0xFF) / 255.0
        let g = Double((hex >> 8) & 0xFF) / 255.0
        let b = Double(hex & 0xFF) / 255.0
        self.init(.sRGB, red: r, green: g, blue: b, opacity: alpha)
    }
}

public func symbolName(for kind: DocumentKind) -> String {
    switch kind {
    case .pdf: return "doc.richtext"
    case .word: return "doc.text"
    case .powerpoint: return "play.rectangle"
    case .excel: return "tablecells"
    case .image: return "photo"
    case .html, .unknown: return "doc"
    }
}

public struct ClearOfficeLogoMark: View {
    public let size: CGFloat
    public let accent: Color
    public let checkColor: Color

    public init(size: CGFloat = 24, accent: Color, checkColor: Color) {
        self.size = size
        self.accent = accent
        self.checkColor = checkColor
    }

    public var body: some View {
        Canvas { ctx, sz in
            let sx = sz.width / 28.0
            let sy = sz.height / 28.0

            let docRect = RoundedRectangle(cornerRadius: 2 * sx)
                .path(in: CGRect(x: 3 * sx, y: 2 * sy, width: 18 * sx, height: 24 * sy))
            ctx.stroke(docRect, with: .color(accent), lineWidth: 2 * sx)

            var lines = Path()
            lines.move(to: CGPoint(x: 8 * sx, y: 9 * sy))
            lines.addLine(to: CGPoint(x: 16 * sx, y: 9 * sy))
            lines.move(to: CGPoint(x: 8 * sx, y: 14 * sy))
            lines.addLine(to: CGPoint(x: 16 * sx, y: 14 * sy))
            lines.move(to: CGPoint(x: 8 * sx, y: 19 * sy))
            lines.addLine(to: CGPoint(x: 13 * sx, y: 19 * sy))
            ctx.stroke(lines, with: .color(accent), style: StrokeStyle(lineWidth: 2 * sx, lineCap: .round))

            let badgeRect = RoundedRectangle(cornerRadius: 1.5 * sx)
                .path(in: CGRect(x: 15 * sx, y: 13 * sy, width: 10 * sx, height: 12 * sy))
            ctx.fill(badgeRect, with: .color(accent))

            var check = Path()
            check.move(to: CGPoint(x: 18 * sx, y: 19 * sy))
            check.addLine(to: CGPoint(x: 20 * sx, y: 21 * sy))
            check.addLine(to: CGPoint(x: 23 * sx, y: 17 * sy))
            ctx.stroke(check, with: .color(checkColor), style: StrokeStyle(lineWidth: 1.6 * sx, lineCap: .round, lineJoin: .round))
        }
        .frame(width: size, height: size)
    }
}

public struct FormatBadgeView: View {
    public let kind: DocumentKind
    public let colors: ClearOfficeColors
    public let size: CGFloat

    public init(kind: DocumentKind, colors: ClearOfficeColors, size: CGFloat = 40) {
        self.kind = kind
        self.colors = colors
        self.size = size
    }

    public var body: some View {
        let pair = colors.badgeColors(for: kind)
        ZStack {
            RoundedRectangle(cornerRadius: 8)
                .fill(pair.bg)
            Image(systemName: symbolName(for: kind))
                .font(.system(size: size * 0.45, weight: .medium))
                .foregroundColor(pair.fg)
        }
        .frame(width: size, height: size)
    }
}
