# ClearOffice Viewer

**A fast, offline-first native Windows desktop document viewer and PDF editor for PDFs, Word documents (`.doc`, `.docx`), PowerPoint presentations (`.ppt`, `.pptx`), Excel/CSV spreadsheets (`.xls`, `.xlsx`, `.csv`), Images (`.png`, `.jpg`, `.jpeg`, `.webp`, `.bmp`, `.gif`), and local HTML pages (`.html`, `.htm`).**

Built with C#, .NET 9, WPF, `Windows.Data.Pdf`, `UglyToad.PdfPig`, `PDFsharp-WPF`, `DocumentFormat.OpenXml`, `OpenMcdf`, `NPOI`, `SixLabors.ImageSharp`, `Microsoft.Data.Sqlite`, and Microsoft Edge WebView2.

---

## Features

### Native Windows Desktop Shell
- **Standard OS Window Controls**: Uses the native Windows title bar with DWM Light/Dark caption synchronization (`DWMWA_USE_IMMERSIVE_DARK_MODE` and `DWMWA_CAPTION_COLOR`)—no duplicated custom caption buttons.
- **Multi-Tab Document Workspace**: Open multiple documents simultaneously, switch tabs with `Ctrl+Tab` / `Ctrl+Shift+Tab`, and drag-and-drop files anywhere into the window.
- **Light, Dark, and Windows System Themes**: Clean high-density desktop palette (`#F3F4F6` Light / `#202124` Dark) matching Windows desktop conventions.

### PDF Viewing, Annotations & Editing
- **Layouts & Navigation**: Single-page, Continuous Scrolling, Two-Page, and Two-Page Continuous views, zoom (`25%–400%`), Fit Width/Page, 90° rotation, page thumbnails, and PDF bookmarks/Table of Contents.
- **Document Search**: Full-text search across pages with Match Case (`Aa`), Whole Word (`\b`), match snippets, page numbers, and match stepping (`Enter` / `Shift+Enter`).
- **Annotations (Saved into PDF)**: Highlight, Underline, Strikethrough, Sticky Notes, Text Comments, Text Boxes, Freehand Ink, Rectangles, Circles, Arrows, and Eraser with a 5-color palette (`#FDE047`, `#86EFAC`, `#93C5FD`, `#F9A8D4`, `#FDBA74`), opacity control, and `/AP` appearance streams compatible with external PDF viewers.
- **PDF Text Editing**: Replace selected PDF text or insert new text with customizable font size and color, saved permanently into the PDF (`Ctrl+S` / `Ctrl+Shift+S`). Displays an OCR notice on scanned/image-only pages where no text layer exists.

### Unified Format Support
| Category | Extensions | Engine | Capabilities |
| --- | --- | --- | --- |
| **PDF** | `.pdf` | `Windows.Data.Pdf` + `PdfPig` + `PDFsharp-WPF` | Multi-layout viewing, thumbnails, TOC, search, text selection, annotations, text editing & save, print |
| **Word** | `.docx`, `.doc` | `DocumentFormat.OpenXml` + `OpenMcdf` / RTF | Paragraphs, headings, lists, tables (colspan/rowspan), images, hyperlinks, search, zoom, print |
| **PowerPoint** | `.pptx`, `.ppt` | `DocumentFormat.OpenXml` + `OpenMcdf` | Slide thumbnails, shapes, theme colors, tables, images, speaker notes, fullscreen mode (`F5`), search, print |
| **Spreadsheets** | `.xlsx`, `.xls`, `.csv` | `NPOI` + RFC-4180 CSV parser | Multi-worksheet tabs, preserved cell styling, formula bar, virtualized grid, zoom, search, print |
| **Images** | `.png`, `.jpg`, `.jpeg`, `.webp`, `.bmp`, `.gif` | WPF WIC + `SixLabors.ImageSharp` | Zoom (`10%–800%`), fit to window/width, 90° rotation, sibling image navigation, fullscreen (`F11`), print |
| **Web** | `.html`, `.htm` | `Microsoft.Web.WebView2` | Full HTML5/CSS3/JS local rendering, zoom, find, print |

### Document Library & Persistent History
- **Document Library**: Browse Recent Files, Pinned documents, Local Documents, and user-added folders in Grid or List view with real file metadata, search filtering, and sorting.
- **Persistent SQLite History**: Dedicated **History** tab backed by `%LOCALAPPDATA%\ClearOfficeViewer\history.db`, tracking every opened file, format, location, open count, last opened timestamp, and last viewed page/slide across restarts, with search, sorting, single-entry removal, and clear confirmation.

### Keyboard Shortcuts
| Shortcut | Action |
| --- | --- |
| `Ctrl + O` | Open document(s) |
| `Ctrl + S` / `Ctrl + Shift + S` | Save / Save As edited PDF |
| `Ctrl + P` | Print active document |
| `Ctrl + F` | Search active document |
| `Ctrl + G` | Focus Go to Page input |
| `Ctrl + +` / `Ctrl + -` / `Ctrl + 0` | Zoom In / Zoom Out / Fit Page |
| `Ctrl + Tab` / `Ctrl + Shift + Tab` | Next / Previous open document tab |
| `Ctrl + W` | Close active document tab |
| `F5` / `F11` | Fullscreen presentation / image mode |
| `F9` | Toggle Left Sidebar |
| `Esc` | Exit fullscreen or close active search/panel |

---

## Installation

### Windows 10 / 11 x64
1. Download the latest release from [**GitHub Releases**](https://github.com/gameszoom325-cell/ClearOfficeViewer/releases):
   - **`ClearOfficeViewer-Setup.exe`**: Self-contained Windows installer (no .NET runtime download required) with Start Menu shortcut, optional Desktop shortcut, Windows **Open With** file associations, and standard Windows uninstaller.
   - **`ClearOfficeViewer-Portable.exe`**: Self-contained single-file executable requiring no installation.
2. You can also launch from PowerShell or File Explorer:
   ```powershell
   ClearOfficeViewer.exe "C:\path\to\document.pdf"
   ```

### Android (APK — Android 8.0+ / API 26+)
1. Download **`ClearOfficeViewer-Android.apk`** from [**GitHub Releases**](https://github.com/gameszoom325-cell/ClearOfficeViewer/releases) and install on your Android phone.
2. Features mobile-native Jetpack Compose UI (`android/`):
   - **Home Library, Recent Documents, File Browser, History (SQLite), & Settings** with Light, Dark, and System themes.
   - **PDF Reader, Annotations & Text Editing**: Continuous/single-page views, pinch-to-zoom, thumbnails, TOC, search, sticky notes, highlights/underlines/strikes/shapes/freehand draw, and in-place PDF text replacement (`PdfRenderer` + `PdfBox-Android`).
   - **Office & Media Viewers**: Word (`.doc`/`.docx`), PowerPoint (`.ppt`/`.pptx`) with full-screen present mode, Excel/Spreadsheets (`.xls`/`.xlsx`/`.csv`) with multi-sheet tabs and formula bar, and Images (`.png`/`.jpg`/`.webp`/`.bmp`/`.gif`).

### iOS (iPhone & iPad — iOS 16+) & macOS (macOS 13+)
Native Swift & SwiftUI apps live in [`apple/`](apple/):
- **Shared Core (`apple/ClearOfficeCore/`)**: Pure Swift 5.9 package using `PDFKit`, CoreGraphics/CoreText, Apple `Vision` (`VNRecognizeTextRequest`) OCR, `Compression` zlib OOXML parsing (`.docx`, `.pptx`, `.xlsx`, `.csv`, `.doc`/`.ppt`/`.xls` fallbacks), `ImageIO`/`CGImageSource` EXIF extraction, security-scoped bookmarks, and `SQLite3` history (`clearoffice_history.db`).
- **iPhone (`apple/iOS/`)**: Matches the Stitch Mobile UI (`Home`, `Recents`, `Files`, `History`, `Settings`, PDF Reader, Annotation Mode, Text Editing Mode, PDF Search, Word/PowerPoint/Excel/Image viewers, Light & Dark themes).
- **iPad (`apple/iOS/Views/iPadWorkspaceView.swift`)**: Adapts cleanly to large displays with `NavigationSplitView`, multi-document tab strip, Quick Formats rail, thumbnail sidebar, trackpad/keyboard shortcuts (`⌘O`), and `PencilKit` Apple Pencil annotation support.
- **macOS (`apple/macOS/`)**: Native macOS desktop window (`.windowStyle(.titleBar)` + traffic-light controls), native Menu Bar (`⌘O`, `⌘W`, `⌘S`, `⇧⌘S`, `⌘P`, `⌘F`, `⌘+`/`-`/`0`, `⌃⌘L`, `⌃⌘I`), Finder open-with / drag-and-drop, multi-tab workspace, 4-tab left sidebar, 5-color annotation bar, right properties inspector, Document Library (`Add Folder`), History, and 5-tab Settings.

---

## Building from Source

### Windows Prerequisites & Build
- Windows 10 (build 19041+) or Windows 11 (x64)
- [.NET 9 SDK](https://dotnet.microsoft.com/download/dotnet/9.0) (`9.0.300+`)
- [Inno Setup 6](https://jrsoftware.org/isinfo.php) (required only for building `ClearOfficeViewer-Setup.exe`)
- Microsoft Edge WebView2 Runtime (pre-installed on Windows 11)

### Build, Test & Run
```powershell
git clone https://github.com/gameszoom325-cell/ClearOfficeViewer.git
cd ClearOfficeViewer

dotnet restore ClearOfficeViewer.sln
dotnet test ClearOfficeViewer.sln -c Release
dotnet build ClearOfficeViewer.sln -c Release
dotnet run --project src/ClearOfficeViewer.App/ClearOfficeViewer.App.csproj -c Release
```

### Build Windows Installer & Portable Executable
```powershell
powershell -ExecutionPolicy Bypass -File .\installer\build-release.ps1
```
Outputs are written to `installer\Output\`:
- `ClearOfficeViewer-Setup.exe`
- `ClearOfficeViewer-Portable.exe`
- `SHA256SUMS.txt`

### Android Prerequisites & Build
- JDK 17+ and Android SDK (API 35, `minSdk = 26`)

```powershell
cd android
.\gradlew.bat assembleRelease
```
The release APK is written to `android\app\build\outputs\apk\release\app-release.apk`.

### Apple (iOS & macOS) Prerequisites & Build
Requires a Mac running **macOS 13+** with **Xcode 15+** (and an Apple Developer Team ID / signing identity for signed `.ipa` distribution or notarized `.dmg`).

1. **Open in Xcode**:
   ```bash
   open apple/ClearOfficeViewer.xcodeproj
   ```
   Select scheme **`ClearOfficeViewer-iOS`** (iPhone/iPad) or **`ClearOfficeViewer-macOS`** (Universal Mac app).
2. **Run Core Unit Tests**:
   ```bash
   cd apple/ClearOfficeCore
   swift test
   ```
3. **Build & Package macOS DMG**:
   ```bash
   chmod +x apple/scripts/build-macos-dmg.sh
   ./apple/scripts/build-macos-dmg.sh
   # Optional signing & notarization:
   # APPLE_TEAM_ID=YOURTEAMID APPLE_DEVELOPER_ID_APP="Developer ID Application: ..." APPLE_NOTARY_PROFILE="notary" ./apple/scripts/build-macos-dmg.sh
   ```
4. **Build iOS Archive & IPA**:
   ```bash
   chmod +x apple/scripts/build-ios-ipa.sh
   APPLE_TEAM_ID=YOURTEAMID IOS_EXPORT_METHOD=app-store-connect ./apple/scripts/build-ios-ipa.sh
   ```

---

## License

MIT License — see [LICENSE](LICENSE).
