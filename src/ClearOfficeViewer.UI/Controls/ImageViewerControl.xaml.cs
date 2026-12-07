using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using ClearOfficeViewer.Core.Models;
using ClearOfficeViewer.Core.Services;
using SixLabors.ImageSharp.Formats.Png;
using ImageSharpImage = SixLabors.ImageSharp.Image;

namespace ClearOfficeViewer.UI.Controls;

public partial class ImageViewerControl : UserControl, IViewerControl
{
    private string _filePath = string.Empty;
    private BitmapSource? _bitmap;
    private List<string> _siblingImages = [];
    private int _siblingIndex;
    private double _zoom = 1.0;
    private int _rotationDegrees;
    private DefaultZoomBehavior? _pendingDefaultZoom;
    private bool _disposed;

    public event EventHandler? StatusChanged;
    public event EventHandler<string>? ActiveImageFileChanged;

    public string StatusPrimaryText
    {
        get
        {
            if (_bitmap == null) return "No image loaded";
            string pos = _siblingImages.Count > 1 ? $" ({_siblingIndex + 1} / {_siblingImages.Count})" : string.Empty;
            return $"{_bitmap.PixelWidth} × {_bitmap.PixelHeight} px{pos}";
        }
    }

    public double ZoomPercent => Math.Round(_zoom * 100.0);
    public int CurrentPageNumber => _siblingImages.Count > 0 ? _siblingIndex + 1 : 1;
    public int TotalPagesOrSlides => Math.Max(1, _siblingImages.Count);
    public bool SupportsFind => false;
    public bool SupportsPrint => _bitmap != null;
    public bool SupportsPresentation => _bitmap != null;
    public bool SupportsSave => false;
    public bool SupportsRotate => _bitmap != null;
    public bool SupportsPageLayout => false;
    public bool SupportsAnnotations => false;
    public bool HasUnsavedChanges => false;
    public int UnsavedChangeCount => 0;
    public PdfPageLayoutMode PageLayout { get; set; } = PdfPageLayoutMode.SinglePage;

    public ImageViewerControl()
    {
        InitializeComponent();
        SizeChanged += OnControlSizeChanged;
    }

    private void OnControlSizeChanged(object sender, SizeChangedEventArgs e)
    {
        if (_disposed) return;
        if (_pendingDefaultZoom.HasValue && ImageScrollViewer.ActualWidth > 120)
        {
            var dz = _pendingDefaultZoom.Value;
            _pendingDefaultZoom = null;
            if (dz == DefaultZoomBehavior.ActualSize) SetZoomPercent(100);
            else FitPage();
        }
    }

    public async Task LoadAsync(string filePath, DefaultZoomBehavior defaultZoom, CancellationToken ct = default)
    {
        if (!File.Exists(filePath))
            throw new FileNotFoundException("Image file not found.", filePath);

        string fullPath = Path.GetFullPath(filePath);
        _filePath = fullPath;
        _rotationDegrees = 0;

        var siblings = await Task.Run(() =>
        {
            string? dir = Path.GetDirectoryName(fullPath);
            if (string.IsNullOrEmpty(dir) || !Directory.Exists(dir))
                return [fullPath];
            return Directory.EnumerateFiles(dir)
                .Where(FileFormatDetector.IsImageExtension)
                .OrderBy(p => p, StringComparer.OrdinalIgnoreCase)
                .ToList();
        }, ct);

        var bmp = await Task.Run(() => DecodeImage(fullPath), ct);
        if (_disposed || ct.IsCancellationRequested)
            return;

        _siblingImages = siblings;
        _siblingIndex = Math.Max(0, _siblingImages.FindIndex(p => string.Equals(p, fullPath, StringComparison.OrdinalIgnoreCase)));
        _bitmap = bmp;
        DisplayImage.Source = bmp;

        if (ImageScrollViewer.ActualWidth > 120)
        {
            _pendingDefaultZoom = null;
            if (defaultZoom == DefaultZoomBehavior.ActualSize) SetZoomPercent(100);
            else FitPage();
        }
        else
        {
            _pendingDefaultZoom = defaultZoom;
            SetZoomPercent(100);
        }

        RaiseStatusChanged();
    }

    public static BitmapSource DecodeImage(string path)
    {
        string ext = Path.GetExtension(path).ToLowerInvariant();
        if (ext != ".webp")
        {
            try
            {
                byte[] bytes = File.ReadAllBytes(path);
                using var ms = new MemoryStream(bytes);
                var bmp = new BitmapImage();
                bmp.BeginInit();
                bmp.CacheOption = BitmapCacheOption.OnLoad;
                bmp.StreamSource = ms;
                bmp.EndInit();
                bmp.Freeze();
                return bmp;
            }
            catch
            {
                // Fall back to ImageSharp below if WIC fails.
            }
        }

        // Pure .NET decoding (handles WebP and fallback formats cleanly offline)
        using var img = ImageSharpImage.Load(path);
        using var outMs = new MemoryStream();
        img.Save(outMs, new PngEncoder());
        outMs.Position = 0;

        var fallbackBmp = new BitmapImage();
        fallbackBmp.BeginInit();
        fallbackBmp.CacheOption = BitmapCacheOption.OnLoad;
        fallbackBmp.StreamSource = outMs;
        fallbackBmp.EndInit();
        fallbackBmp.Freeze();
        return fallbackBmp;
    }

    private void ApplyDimensions()
    {
        if (_bitmap == null) return;
        bool rotatedQuarter = (_rotationDegrees % 180) != 0;
        double baseW = rotatedQuarter ? _bitmap.PixelHeight : _bitmap.PixelWidth;
        double baseH = rotatedQuarter ? _bitmap.PixelWidth : _bitmap.PixelHeight;
        ImageFrame.Width = Math.Max(8, baseW * _zoom);
        ImageFrame.Height = Math.Max(8, baseH * _zoom);
        DisplayImage.LayoutTransform = _rotationDegrees == 0 ? Transform.Identity : new RotateTransform(_rotationDegrees);
    }

    public void ZoomIn() => SetZoomPercent(ZoomPercent + 15);
    public void ZoomOut() => SetZoomPercent(ZoomPercent - 15);

    public void FitWidth()
    {
        if (_bitmap == null) return;
        double availW = Math.Max(200, ImageScrollViewer.ActualWidth - 64);
        bool rotatedQuarter = (_rotationDegrees % 180) != 0;
        double w = rotatedQuarter ? _bitmap.PixelHeight : _bitmap.PixelWidth;
        SetZoomPercent((availW / Math.Max(1, w)) * 100.0);
    }

    public void FitPage()
    {
        if (_bitmap == null) return;
        double availW = Math.Max(200, ImageScrollViewer.ActualWidth - 64);
        double availH = Math.Max(200, ImageScrollViewer.ActualHeight - 64);
        bool rotatedQuarter = (_rotationDegrees % 180) != 0;
        double w = rotatedQuarter ? _bitmap.PixelHeight : _bitmap.PixelWidth;
        double h = rotatedQuarter ? _bitmap.PixelWidth : _bitmap.PixelHeight;
        double scale = Math.Min(1.0, Math.Min(availW / Math.Max(1, w), availH / Math.Max(1, h)));
        SetZoomPercent(scale * 100.0);
    }

    public void SetZoomPercent(double percent)
    {
        _zoom = Math.Clamp(percent, 10, 800) / 100.0;
        ApplyDimensions();
        RaiseStatusChanged();
    }

    public void RotateClockwise()
    {
        _rotationDegrees = (_rotationDegrees + 90) % 360;
        ApplyDimensions();
        RaiseStatusChanged();
    }

    public void FirstPage() => NavigateSibling(0);
    public void PreviousPage() => NavigateSibling(_siblingIndex - 1);
    public void NextPage() => NavigateSibling(_siblingIndex + 1);
    public void LastPage() => NavigateSibling(_siblingImages.Count - 1);
    public void GoToPage(int pageNumber) => NavigateSibling(pageNumber - 1);

    private async void NavigateSibling(int targetIndex)
    {
        if (_siblingImages.Count <= 1) return;
        int wrapped = (targetIndex + _siblingImages.Count) % _siblingImages.Count;
        if (wrapped == _siblingIndex) return;

        string targetPath = _siblingImages[wrapped];
        try
        {
            await LoadAsync(targetPath, DefaultZoomBehavior.FitPage);
            ActiveImageFileChanged?.Invoke(this, targetPath);
        }
        catch (Exception ex)
        {
            AppLogger.Instance.Warn(nameof(ImageViewerControl), $"Sibling image load warning: {ex.Message}");
        }
    }

    public void ShowFind() { }

    public void Print()
    {
        if (_bitmap == null) return;
        var dlg = new PrintDialog();
        if (dlg.ShowDialog() != true) return;

        var dv = new DrawingVisual();
        using (var dc = dv.RenderOpen())
        {
            double scale = Math.Min(dlg.PrintableAreaWidth / _bitmap.PixelWidth, dlg.PrintableAreaHeight / _bitmap.PixelHeight);
            double w = _bitmap.PixelWidth * scale;
            double h = _bitmap.PixelHeight * scale;
            dc.DrawImage(_bitmap, new Rect((dlg.PrintableAreaWidth - w) / 2.0, (dlg.PrintableAreaHeight - h) / 2.0, w, h));
        }
        dlg.PrintVisual(dv, Path.GetFileName(_filePath));
    }

    public void StartPresentation()
    {
        if (_bitmap == null) return;
        var win = new ImageFullscreenWindow(_bitmap, Path.GetFileName(_filePath), _rotationDegrees)
        {
            Owner = Window.GetWindow(this)
        };
        win.ShowDialog();
    }

    public Task SaveAsync(string? outputPath = null, CancellationToken ct = default) => Task.CompletedTask;

    public ViewerDocumentInfo GetDocumentInfo()
    {
        long size = 0;
        try { if (File.Exists(_filePath)) size = new FileInfo(_filePath).Length; } catch { }
        string dims = _bitmap != null ? $"{_bitmap.PixelWidth} × {_bitmap.PixelHeight} px" : "—";
        string ext = Path.GetExtension(_filePath).TrimStart('.').ToUpperInvariant();
        return new ViewerDocumentInfo(ext, dims, $"{_siblingImages.Count} image(s) in folder", size, TotalPagesOrSlides);
    }

    public IReadOnlyList<ViewerSearchResult> ExecuteSearch(string query, bool matchCase, bool wholeWord) => [];
    public int ActiveSearchIndex => -1;
    public void NavigateSearchMatch(int delta) { }
    public void JumpToSearchMatch(int index) { }
    public void ClearSearch() { }

    private void ImageScrollViewer_PreviewMouseWheel(object sender, MouseWheelEventArgs e)
    {
        if ((Keyboard.Modifiers & ModifierKeys.Control) == ModifierKeys.Control)
        {
            if (e.Delta > 0) ZoomIn();
            else ZoomOut();
            e.Handled = true;
        }
    }

    private void UserControl_PreviewKeyDown(object sender, KeyEventArgs e)
    {
        switch (e.Key)
        {
            case Key.Right:
            case Key.PageDown:
                NextPage();
                e.Handled = true;
                break;
            case Key.Left:
            case Key.PageUp:
                PreviousPage();
                e.Handled = true;
                break;
            case Key.F11:
                StartPresentation();
                e.Handled = true;
                break;
        }
    }

    private void RaiseStatusChanged() => StatusChanged?.Invoke(this, EventArgs.Empty);

    public void Dispose()
    {
        if (_disposed) return;
        _disposed = true;
        SizeChanged -= OnControlSizeChanged;
        DisplayImage.Source = null;
        _bitmap = null;
    }
}
