using System.IO;
using System.Runtime.InteropServices.WindowsRuntime;
using System.Text;
using System.Windows;
using System.Windows.Documents;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using ClearOfficeViewer.Core.Services;
using UglyToad.PdfPig.Content;
using Windows.Data.Pdf;
using Windows.Storage;
using Windows.Storage.Streams;
using PigPdfDocument = UglyToad.PdfPig.PdfDocument;
using WinPdfDocument = Windows.Data.Pdf.PdfDocument;
using WinRect = Windows.Foundation.Rect;
using WinBitmapEncoder = Windows.Graphics.Imaging.BitmapEncoder;

namespace ClearOfficeViewer.PdfEngine;

public sealed class PdfDocumentSession : IDisposable
{
    private readonly string _filePath;
    private readonly WinPdfDocument _winPdf;
    private readonly SemaphoreSlim _renderGate = new(1, 1);
    private readonly Dictionary<int, IReadOnlyList<PdfWordBox>> _wordCache = [];
    private readonly object _pigLock = new();
    private PigPdfDocument? _pigPdf;
    private bool _disposed;

    public string FilePath => _filePath;
    public int PageCount => (int)_winPdf.PageCount;
    public IReadOnlyList<PdfPageMetadata> Pages { get; }
    public string PdfVersion { get; }
    public long FileSizeBytes { get; }

    private PdfDocumentSession(string filePath, WinPdfDocument winPdf, PigPdfDocument? pigPdf)
    {
        _filePath = filePath;
        _winPdf = winPdf;
        _pigPdf = pigPdf;

        try
        {
            FileSizeBytes = new FileInfo(filePath).Length;
        }
        catch
        {
            FileSizeBytes = 0;
        }

        PdfVersion = _pigPdf != null ? _pigPdf.Version.ToString("0.0", System.Globalization.CultureInfo.InvariantCulture) : "1.7";

        var pages = new List<PdfPageMetadata>(PageCount);
        for (uint i = 0; i < _winPdf.PageCount; i++)
        {
            using var page = _winPdf.GetPage(i);
            var size = page.Size;
            pages.Add(new PdfPageMetadata(
                PageIndex: (int)i,
                PageNumber: (int)i + 1,
                WidthDip: size.Width > 0 ? size.Width : 612,
                HeightDip: size.Height > 0 ? size.Height : 792));
        }
        Pages = pages;
    }

    public static async Task<PdfDocumentSession> OpenAsync(string filePath, string? password = null, CancellationToken ct = default)
    {
        if (!File.Exists(filePath))
            throw new FileNotFoundException("PDF file not found.", filePath);

        string fullPath = Path.GetFullPath(filePath);
        WinPdfDocument winPdf;
        try
        {
            var storageFile = await StorageFile.GetFileFromPathAsync(fullPath).AsTask(ct);
            winPdf = string.IsNullOrEmpty(password)
                ? await WinPdfDocument.LoadFromFileAsync(storageFile).AsTask(ct)
                : await WinPdfDocument.LoadFromFileAsync(storageFile, password).AsTask(ct);
        }
        catch (Exception ex) when (ex is not OperationCanceledException)
        {
            // Fallback via stream in case StorageFile path broker has restrictions
            using var fs = new FileStream(fullPath, FileMode.Open, FileAccess.Read, FileShare.ReadWrite);
            using var ms = new MemoryStream();
            await fs.CopyToAsync(ms, ct);
            ms.Position = 0;
            var ras = new InMemoryRandomAccessStream();
            await ras.WriteAsync(ms.ToArray().AsBuffer()).AsTask(ct);
            ras.Seek(0);
            winPdf = string.IsNullOrEmpty(password)
                ? await WinPdfDocument.LoadFromStreamAsync(ras).AsTask(ct)
                : await WinPdfDocument.LoadFromStreamAsync(ras, password).AsTask(ct);
        }

        PigPdfDocument? pigPdf = null;
        try
        {
            var parsingOptions = string.IsNullOrEmpty(password)
                ? new UglyToad.PdfPig.ParsingOptions { SkipMissingFonts = true }
                : new UglyToad.PdfPig.ParsingOptions { Password = password, SkipMissingFonts = true };
            pigPdf = PigPdfDocument.Open(fullPath, parsingOptions);
        }
        catch (Exception ex)
        {
            AppLogger.Instance.Warn(nameof(PdfDocumentSession), $"PdfPig text layer unavailable for '{fullPath}': {ex.Message}");
        }

        return new PdfDocumentSession(fullPath, winPdf, pigPdf);
    }

    public async Task<BitmapSource> RenderPageAsync(int pageIndex, uint destinationWidthPx, CancellationToken ct = default)
    {
        ObjectDisposedException.ThrowIf(_disposed, this);
        if (pageIndex < 0 || pageIndex >= PageCount)
            throw new ArgumentOutOfRangeException(nameof(pageIndex));

        await _renderGate.WaitAsync(ct);
        try
        {
            ObjectDisposedException.ThrowIf(_disposed, this);
            using var page = _winPdf.GetPage((uint)pageIndex);
            var size = page.Size;
            uint safeWidth = Math.Clamp(destinationWidthPx, 64u, 4800u);
            uint safeHeight = (uint)Math.Max(64, Math.Round(safeWidth * (size.Height / Math.Max(1.0, size.Width))));

            using var ras = new InMemoryRandomAccessStream();
            var options = new PdfPageRenderOptions
            {
                DestinationWidth = safeWidth,
                DestinationHeight = safeHeight,
                BackgroundColor = Windows.UI.Color.FromArgb(255, 255, 255, 255),
                BitmapEncoderId = WinBitmapEncoder.PngEncoderId
            };

            await page.RenderToStreamAsync(ras, options).AsTask(ct);
            ras.Seek(0);

            using var netStream = ras.AsStreamForRead();
            var bmp = new BitmapImage();
            bmp.BeginInit();
            bmp.CacheOption = BitmapCacheOption.OnLoad;
            bmp.StreamSource = netStream;
            bmp.EndInit();
            bmp.Freeze();
            return bmp;
        }
        finally
        {
            _renderGate.Release();
        }
    }

    public async Task<BitmapSource> RenderPageRegionAsync(
        int pageIndex,
        Rect normalizedRegion,
        uint tileDestinationWidthPx,
        CancellationToken ct = default)
    {
        ObjectDisposedException.ThrowIf(_disposed, this);
        if (pageIndex < 0 || pageIndex >= PageCount)
            throw new ArgumentOutOfRangeException(nameof(pageIndex));

        await _renderGate.WaitAsync(ct);
        try
        {
            ObjectDisposedException.ThrowIf(_disposed, this);
            using var page = _winPdf.GetPage((uint)pageIndex);
            var size = page.Size;
            double pw = Math.Max(1.0, size.Width);
            double ph = Math.Max(1.0, size.Height);

            double nx = Math.Clamp(normalizedRegion.X, 0.0, 0.96);
            double ny = Math.Clamp(normalizedRegion.Y, 0.0, 0.96);
            double nw = Math.Clamp(normalizedRegion.Width, 0.04, 1.0 - nx);
            double nh = Math.Clamp(normalizedRegion.Height, 0.04, 1.0 - ny);

            var srcRect = new WinRect(nx * pw, ny * ph, nw * pw, nh * ph);
            uint safeW = Math.Clamp(tileDestinationWidthPx, 64u, 3840u);
            uint safeH = (uint)Math.Clamp(Math.Round(safeW * (srcRect.Height / Math.Max(1.0, srcRect.Width))), 64, 3840);

            using var ras = new InMemoryRandomAccessStream();
            var options = new PdfPageRenderOptions
            {
                SourceRect = srcRect,
                DestinationWidth = safeW,
                DestinationHeight = safeH,
                BackgroundColor = Windows.UI.Color.FromArgb(255, 255, 255, 255),
                BitmapEncoderId = WinBitmapEncoder.PngEncoderId
            };

            await page.RenderToStreamAsync(ras, options).AsTask(ct);
            ras.Seek(0);

            using var netStream = ras.AsStreamForRead();
            var bmp = new BitmapImage();
            bmp.BeginInit();
            bmp.CacheOption = BitmapCacheOption.OnLoad;
            bmp.StreamSource = netStream;
            bmp.EndInit();
            bmp.Freeze();
            return bmp;
        }
        finally
        {
            _renderGate.Release();
        }
    }

    public IReadOnlyList<PdfWordBox> GetPageWords(int pageIndex)
    {
        ObjectDisposedException.ThrowIf(_disposed, this);
        if (pageIndex < 0 || pageIndex >= PageCount)
            return [];

        lock (_pigLock)
        {
            if (_wordCache.TryGetValue(pageIndex, out var cached))
                return cached;

            if (_pigPdf == null)
            {
                _wordCache[pageIndex] = [];
                return [];
            }

            try
            {
                Page pigPage = _pigPdf.GetPage(pageIndex + 1);
                double pw = pigPage.Width > 0 ? pigPage.Width : 1;
                double ph = pigPage.Height > 0 ? pigPage.Height : 1;

                var list = new List<PdfWordBox>();
                foreach (var word in pigPage.GetWords())
                {
                    if (string.IsNullOrWhiteSpace(word.Text))
                        continue;

                    var r = word.BoundingBox;
                    double nx = Math.Clamp(r.Left / pw, 0, 1);
                    double ny = Math.Clamp(1.0 - (r.Top / ph), 0, 1);
                    double nw = Math.Clamp(r.Width / pw, 0.001, 1 - nx);
                    double nh = Math.Clamp(r.Height / ph, 0.002, 1 - ny);

                    double fontSize = word.Letters.Count > 0 && word.Letters[0].PointSize > 1
                        ? word.Letters[0].PointSize
                        : Math.Clamp(r.Height * 0.85, 6, 72);
                    string fontName = word.Letters.Count > 0 ? (word.Letters[0].FontName ?? string.Empty) : string.Empty;

                    list.Add(new PdfWordBox(word.Text, nx, ny, nw, nh, fontSize, fontName));
                }

                _wordCache[pageIndex] = list;
                return list;
            }
            catch (Exception ex)
            {
                AppLogger.Instance.Warn(nameof(PdfDocumentSession), $"Failed extracting words on page {pageIndex + 1}: {ex.Message}");
                _wordCache[pageIndex] = [];
                return [];
            }
        }
    }

    public string GetSelectedText(int pageIndex, Rect normalizedRect)
    {
        var words = GetPageWords(pageIndex);
        if (words.Count == 0)
            return string.Empty;

        var selected = new List<PdfWordBox>();
        foreach (var w in words)
        {
            var wr = new Rect(w.NormX, w.NormY, w.NormWidth, w.NormHeight);
            if (wr.IntersectsWith(normalizedRect))
            {
                selected.Add(w);
            }
        }

        if (selected.Count == 0)
            return string.Empty;

        var sb = new StringBuilder();
        double? lastY = null;
        foreach (var w in selected)
        {
            if (lastY.HasValue && Math.Abs(w.NormY - lastY.Value) > Math.Max(w.NormHeight * 0.65, 0.012))
            {
                sb.AppendLine();
            }
            else if (sb.Length > 0)
            {
                sb.Append(' ');
            }
            sb.Append(w.Text);
            lastY = w.NormY;
        }
        return sb.ToString();
    }

    public IReadOnlyList<PdfSearchMatch> Search(string query, CancellationToken ct = default) =>
        Search(query, new PdfSearchOptions(), ct);

    public IReadOnlyList<PdfSearchMatch> Search(string query, PdfSearchOptions options, CancellationToken ct = default)
    {
        if (string.IsNullOrWhiteSpace(query))
            return [];

        string[] tokens = query.Trim().Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries);
        if (tokens.Length == 0)
            return [];

        var cmp = options.MatchCase ? StringComparison.Ordinal : StringComparison.OrdinalIgnoreCase;
        var matches = new List<PdfSearchMatch>();

        for (int p = 0; p < PageCount; p++)
        {
            ct.ThrowIfCancellationRequested();
            var words = GetPageWords(p);
            if (words.Count == 0)
                continue;

            if (tokens.Length == 1)
            {
                string term = tokens[0];
                for (int i = 0; i < words.Count; i++)
                {
                    string cleanWord = words[i].Text.Trim('.', ',', ';', ':', '!', '?', '"', '\'', '(', ')');
                    bool matched = options.WholeWord
                        ? string.Equals(cleanWord, term, cmp)
                        : words[i].Text.Contains(term, cmp);

                    if (matched)
                    {
                        string snippet = BuildSnippet(words, i, i);
                        matches.Add(new PdfSearchMatch(p, p + 1, [words[i]], snippet));
                    }
                }
            }
            else
            {
                for (int i = 0; i <= words.Count - tokens.Length; i++)
                {
                    bool allMatch = true;
                    for (int t = 0; t < tokens.Length; t++)
                    {
                        string wText = words[i + t].Text;
                        string clean = wText.Trim('.', ',', ';', ':', '!', '?', '"', '\'', '(', ')');
                        bool ok;
                        if (options.WholeWord)
                        {
                            ok = string.Equals(clean, tokens[t], cmp);
                        }
                        else
                        {
                            ok = t == 0
                                ? wText.EndsWith(tokens[t], cmp) || wText.Contains(tokens[t], cmp)
                                : t == tokens.Length - 1
                                    ? wText.StartsWith(tokens[t], cmp) || wText.Contains(tokens[t], cmp)
                                    : string.Equals(clean, tokens[t], cmp);
                        }

                        if (!ok)
                        {
                            allMatch = false;
                            break;
                        }
                    }

                    if (allMatch)
                    {
                        var span = words.Skip(i).Take(tokens.Length).ToArray();
                        matches.Add(new PdfSearchMatch(p, p + 1, span, BuildSnippet(words, i, i + tokens.Length - 1)));
                    }
                }
            }
        }

        return matches;
    }

    public IReadOnlyList<PdfOutlineItem> GetOutline()
    {
        ObjectDisposedException.ThrowIf(_disposed, this);
        lock (_pigLock)
        {
            if (_pigPdf == null) return [];
            try
            {
                if (!_pigPdf.TryGetBookmarks(out var bookmarks) || bookmarks == null)
                    return [];
                return ConvertOutlineNodes(bookmarks.Roots, 0);
            }
            catch (Exception ex)
            {
                AppLogger.Instance.Warn(nameof(PdfDocumentSession), $"Bookmark extraction warning: {ex.Message}");
                return [];
            }
        }
    }

    private static List<PdfOutlineItem> ConvertOutlineNodes(IEnumerable<UglyToad.PdfPig.Outline.BookmarkNode> nodes, int level)
    {
        var list = new List<PdfOutlineItem>();
        foreach (var node in nodes)
        {
            int pageIdx = 0;
            if (node is UglyToad.PdfPig.Outline.DocumentBookmarkNode docNode)
                pageIdx = Math.Max(0, docNode.PageNumber - 1);

            var children = node.Children != null
                ? ConvertOutlineNodes(node.Children, level + 1)
                : [];
            list.Add(new PdfOutlineItem(node.Title ?? "Section", pageIdx, level, children));
        }
        return list;
    }

    public bool IsPageScannedOrImageOnly(int pageIndex)
    {
        ObjectDisposedException.ThrowIf(_disposed, this);
        if (pageIndex < 0 || pageIndex >= PageCount) return false;
        if (GetPageWords(pageIndex).Count > 0) return false;

        lock (_pigLock)
        {
            if (_pigPdf == null) return true;
            try
            {
                var page = _pigPdf.GetPage(pageIndex + 1);
                return page.GetImages().Any();
            }
            catch
            {
                return false;
            }
        }
    }

    public IReadOnlyList<PdfAnnotationModel> LoadAnnotations()
    {
        ObjectDisposedException.ThrowIf(_disposed, this);
        return PdfAnnotationAndEditPersistence.LoadAnnotations(_filePath);
    }

    public IReadOnlyList<PdfWordBox> GetWordsIntersecting(int pageIndex, Rect normalizedRect)
    {
        var words = GetPageWords(pageIndex);
        if (words.Count == 0) return [];

        var result = new List<PdfWordBox>();
        foreach (var w in words)
        {
            var wr = new Rect(w.NormX, w.NormY, w.NormWidth, w.NormHeight);
            if (wr.IntersectsWith(normalizedRect))
                result.Add(w);
        }
        return result;
    }

    public Task SaveEditedPdfAsync(
        string outputPath,
        IReadOnlyList<PdfAnnotationModel> annotations,
        IReadOnlyList<PdfTextEditModel> textEdits,
        CancellationToken ct = default)
    {
        ObjectDisposedException.ThrowIf(_disposed, this);
        string src = _filePath;
        return Task.Run(() =>
        {
            ct.ThrowIfCancellationRequested();
            PdfAnnotationAndEditPersistence.SavePdf(src, outputPath, annotations, textEdits);
        }, ct);
    }

    public DocumentPaginator CreatePrintPaginator(Size pageSize)
    {
        ObjectDisposedException.ThrowIf(_disposed, this);
        return new PdfPrintPaginator(this, pageSize);
    }

    private static string BuildSnippet(IReadOnlyList<PdfWordBox> words, int startIdx, int endIdx)
    {
        int from = Math.Max(0, startIdx - 3);
        int to = Math.Min(words.Count - 1, endIdx + 3);
        return string.Join(' ', words.Skip(from).Take(to - from + 1).Select(w => w.Text));
    }

    public void Dispose()
    {
        if (_disposed) return;
        _disposed = true;
        lock (_pigLock)
        {
            _pigPdf?.Dispose();
            _pigPdf = null;
        }
        _renderGate.Dispose();
    }

    private sealed class PdfPrintPaginator : DocumentPaginator
    {
        private readonly PdfDocumentSession _session;
        private Size _pageSize;

        public PdfPrintPaginator(PdfDocumentSession session, Size pageSize)
        {
            _session = session;
            _pageSize = pageSize;
        }

        public override bool IsPageCountValid => true;
        public override int PageCount => _session.PageCount;

        public override Size PageSize
        {
            get => _pageSize;
            set => _pageSize = value;
        }

        public override IDocumentPaginatorSource? Source => null;

        public override DocumentPage GetPage(int pageNumber)
        {
            // Render synchronously on print thread at ~200 DPI
            uint renderWidth = (uint)Math.Clamp(Math.Round(_pageSize.Width / 96.0 * 200.0), 800, 3000);
            var bmp = Task.Run(() => _session.RenderPageAsync(pageNumber, renderWidth)).GetAwaiter().GetResult();

            var dv = new DrawingVisual();
            using (var dc = dv.RenderOpen())
            {
                double scale = Math.Min(_pageSize.Width / bmp.PixelWidth, _pageSize.Height / bmp.PixelHeight);
                double drawW = bmp.PixelWidth * scale;
                double drawH = bmp.PixelHeight * scale;
                double x = (_pageSize.Width - drawW) / 2.0;
                double y = (_pageSize.Height - drawH) / 2.0;
                dc.DrawImage(bmp, new Rect(x, y, drawW, drawH));
            }

            return new DocumentPage(dv, _pageSize, new Rect(_pageSize), new Rect(_pageSize));
        }
    }
}
