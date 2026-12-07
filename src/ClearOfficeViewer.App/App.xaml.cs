using System.IO;
using System.Text;
using System.Windows;
using System.Windows.Media;
using ClearOfficeViewer.Core.Models;
using ClearOfficeViewer.Core.Services;
using ClearOfficeViewer.UI.Interop;

namespace ClearOfficeViewer.App;

public partial class App : Application
{
    public SettingsService Settings { get; } = new();
    public HistoryService History { get; } = new();

    protected override void OnStartup(StartupEventArgs e)
    {
        Encoding.RegisterProvider(CodePagesEncodingProvider.Instance);

        DispatcherUnhandledException += (_, args) =>
        {
            AppLogger.Instance.Error("UnhandledUI", "Unhandled dispatcher exception.", args.Exception);
            MessageBox.Show(
                $"An unexpected error occurred:\n\n{args.Exception.Message}",
                "ClearOffice Viewer",
                MessageBoxButton.OK,
                MessageBoxImage.Error);
            args.Handled = true;
        };

        base.OnStartup(e);
        ApplyThemePreference(Settings.Current.Theme);

        string? initialFile = null;
        if (e.Args.Length > 0)
        {
            string candidate = e.Args[0].Trim('"');
            if (File.Exists(candidate))
            {
                initialFile = candidate;
            }
            else
            {
                AppLogger.Instance.Warn(nameof(App), $"Startup file argument not found: '{candidate}'.");
            }
        }

        var mainWindow = new MainWindow(Settings, History, initialFile);
        MainWindow = mainWindow;
        mainWindow.Show();
    }

    public void ApplyThemePreference(AppThemePreference preference)
    {
        bool isDark = TransparencyEngine.ResolveIsDark(preference);
        ThemeMode = isDark ? ThemeMode.Dark : ThemeMode.Light;

        if (isDark)
        {
            SetBrush("AppBgBrush", Color.FromRgb(0x20, 0x21, 0x24));
            SetBrush("ToolbarBrush", Color.FromRgb(0x29, 0x2A, 0x2D));
            SetBrush("CanvasBrush", Color.FromRgb(0x17, 0x18, 0x1A));
            SetBrush("SurfaceBrush", Color.FromRgb(0x25, 0x26, 0x29));
            SetBrush("OnSurfaceBrush", Color.FromRgb(0xE8, 0xEA, 0xED));
            SetBrush("OnSurfaceMutedBrush", Color.FromRgb(0x9A, 0xA0, 0xA6));
            SetBrush("BorderBrush", Color.FromRgb(0x3C, 0x40, 0x43));
            SetBrush("SurfaceHoverBrush", Color.FromRgb(0x2E, 0x31, 0x32));
            SetBrush("PrimaryBrush", Color.FromRgb(0x7B, 0xAA, 0xF7));
            SetBrush("OnPrimaryBrush", Color.FromRgb(0x00, 0x2E, 0x69));
            SetBrush("PrimaryContainerBrush", Color.FromRgb(0x1F, 0x30, 0x51));
            SetBrush("OnPrimaryContainerBrush", Color.FromRgb(0xD8, 0xE2, 0xFF));
        }
        else
        {
            SetBrush("AppBgBrush", Color.FromRgb(0xF3, 0xF4, 0xF6));
            SetBrush("ToolbarBrush", Color.FromRgb(0xFF, 0xFF, 0xFF));
            SetBrush("CanvasBrush", Color.FromRgb(0xE7, 0xE8, 0xEB));
            SetBrush("SurfaceBrush", Color.FromRgb(0xFF, 0xFF, 0xFF));
            SetBrush("OnSurfaceBrush", Color.FromRgb(0x20, 0x21, 0x24));
            SetBrush("OnSurfaceMutedBrush", Color.FromRgb(0x6B, 0x72, 0x80));
            SetBrush("BorderBrush", Color.FromRgb(0xDA, 0xDC, 0xE0));
            SetBrush("SurfaceHoverBrush", Color.FromRgb(0xF0, 0xF1, 0xF3));
            SetBrush("PrimaryBrush", Color.FromRgb(0x35, 0x6A, 0xC3));
            SetBrush("OnPrimaryBrush", Color.FromRgb(0xFF, 0xFF, 0xFF));
            SetBrush("PrimaryContainerBrush", Color.FromRgb(0xD8, 0xE2, 0xFF));
            SetBrush("OnPrimaryContainerBrush", Color.FromRgb(0x00, 0x1A, 0x41));
        }
    }

    private void SetBrush(string key, Color color)
    {
        var brush = new SolidColorBrush(color);
        brush.Freeze();
        Resources[key] = brush;
    }
}
