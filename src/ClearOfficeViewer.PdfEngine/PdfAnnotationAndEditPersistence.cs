using System.Globalization;
using System.IO;
using System.Text;
using System.Windows;
using ClearOfficeViewer.Core.Services;
using PdfSharp.Drawing;
using PdfSharp.Drawing.Layout;
using PdfSharp.Pdf;
using PdfSharp.Pdf.Advanced;
using PdfSharp.Pdf.Annotations;
using PdfSharp.Pdf.Content;
using PdfSharp.Pdf.Content.Objects;
using PdfSharp.Pdf.IO;

namespace ClearOfficeViewer.PdfEngine;

internal static class PdfAnnotationAndEditPersistence
{
    private static readonly HashSet<string> ManagedSubtypes = new(StringComparer.OrdinalIgnoreCase)
    {
        "/Highlight",
        "/Underline",
        "/StrikeOut",
        "/Text",
        "/FreeText",
        "/Ink",
        "/Square",
        "/Circle",
        "/Line"
    };

    private sealed class ClearOfficePdfAnnotation(PdfDocument doc) : PdfAnnotation(doc);

    public static List<PdfAnnotationModel> LoadAnnotations(string filePath)
    {
        var result = new List<PdfAnnotationModel>();
        try
        {
            byte[] bytes = File.ReadAllBytes(filePath);
            using var ms = new MemoryStream(bytes);
            using var doc = PdfReader.Open(ms, PdfDocumentOpenMode.Modify);

            for (int pageIdx = 0; pageIdx < doc.PageCount; pageIdx++)
            {
                var page = doc.Pages[pageIdx];
                double pw = Math.Max(1, page.Width.Point);
                double ph = Math.Max(1, page.Height.Point);

                foreach (PdfAnnotation annot in page.Annotations)
                {
                    string subtype = annot.Elements.GetName("/Subtype");
                    if (string.IsNullOrEmpty(subtype) || !ManagedSubtypes.Contains(subtype))
                        continue;

                    var model = ParseAnnotationDict(annot, pageIdx, pw, ph, subtype);
                    if (model != null)
                        result.Add(model);
                }
            }
        }
        catch (Exception ex)
        {
            AppLogger.Instance.Warn(nameof(PdfAnnotationAndEditPersistence), $"Could not read annotations from '{filePath}': {ex.Message}");
        }

        return result;
    }

    private static PdfAnnotationModel? ParseAnnotationDict(PdfDictionary dict, int pageIndex, double pw, double ph, string subtype)
    {
        PdfAnnotationKind kind = subtype switch
        {
            "/Highlight" => PdfAnnotationKind.Highlight,
            "/Underline" => PdfAnnotationKind.Underline,
            "/StrikeOut" => PdfAnnotationKind.Strikethrough,
            "/Text" => dict.Elements.GetString("/ClearOfficeKind") == "Comment" ? PdfAnnotationKind.Comment : PdfAnnotationKind.StickyNote,
            "/FreeText" => PdfAnnotationKind.TextBox,
            "/Ink" => PdfAnnotationKind.Freehand,
            "/Square" => PdfAnnotationKind.Rectangle,
            "/Circle" => PdfAnnotationKind.Circle,
            "/Line" => PdfAnnotationKind.Arrow,
            _ => PdfAnnotationKind.Highlight
        };

        var model = new PdfAnnotationModel
        {
            PageIndex = pageIndex,
            Kind = kind,
            IsFromFile = true,
            Author = NullIfEmpty(dict.Elements.GetString("/T")) ?? Environment.UserName,
            Contents = dict.Elements.GetString("/Contents") ?? string.Empty,
            QuotedText = dict.Elements.GetString("/ClearOfficeQuoted") ?? string.Empty,
            Opacity = dict.Elements.ContainsKey("/CA") ? Math.Clamp(dict.Elements.GetReal("/CA"), 0.1, 1.0) : (kind == PdfAnnotationKind.Highlight ? 0.85 : 1.0)
        };

        double fontSize = dict.Elements.GetReal("/ClearOfficeFontSize");
        if (fontSize > 1) model.FontSizePt = fontSize;

        string modStr = dict.Elements.GetString("/M");
        if (TryParsePdfDate(modStr, out var modUtc))
            model.ModifiedUtc = modUtc;

        var colorArr = dict.Elements.GetArray("/C");
        if (colorArr != null && colorArr.Elements.Count >= 3)
        {
            byte r = ToByteColor(GetArrayDouble(colorArr, 0));
            byte g = ToByteColor(GetArrayDouble(colorArr, 1));
            byte b = ToByteColor(GetArrayDouble(colorArr, 2));
            model.ColorHex = $"#{r:X2}{g:X2}{b:X2}";
        }

        var bs = dict.Elements.GetDictionary("/BS");
        if (bs != null && bs.Elements.ContainsKey("/W"))
        {
            double w = bs.Elements.GetReal("/W");
            if (w > 0) model.StrokeWidthPt = w;
        }

        if (kind is PdfAnnotationKind.Highlight or PdfAnnotationKind.Underline or PdfAnnotationKind.Strikethrough)
        {
            var quads = dict.Elements.GetArray("/QuadPoints");
            if (quads != null && quads.Elements.Count >= 8)
            {
                for (int i = 0; i + 7 < quads.Elements.Count; i += 8)
                {
                    double minX = double.MaxValue, minY = double.MaxValue;
                    double maxX = double.MinValue, maxY = double.MinValue;
                    for (int p = 0; p < 4; p++)
                    {
                        double qx = GetArrayDouble(quads, i + p * 2);
                        double qy = GetArrayDouble(quads, i + p * 2 + 1);
                        minX = Math.Min(minX, qx);
                        maxX = Math.Max(maxX, qx);
                        minY = Math.Min(minY, qy);
                        maxY = Math.Max(maxY, qy);
                    }
                    model.NormalizedRects.Add(PdfRectToNorm(minX, minY, maxX, maxY, pw, ph));
                }
            }
        }
        else if (kind == PdfAnnotationKind.Freehand)
        {
            var inkList = dict.Elements.GetArray("/InkList");
            if (inkList != null)
            {
                foreach (var pathObj in inkList.Elements)
                {
                    PdfArray? ptsArr = pathObj as PdfArray ?? (pathObj as PdfReference)?.Value as PdfArray;
                    if (ptsArr == null || ptsArr.Elements.Count < 2) continue;

                    var pts = new List<Point>();
                    for (int i = 0; i + 1 < ptsArr.Elements.Count; i += 2)
                    {
                        double px = GetArrayDouble(ptsArr, i);
                        double py = GetArrayDouble(ptsArr, i + 1);
                        pts.Add(new Point(Math.Clamp(px / pw, 0, 1), Math.Clamp(1.0 - (py / ph), 0, 1)));
                    }
                    if (pts.Count > 0)
                        model.NormalizedInkPaths.Add(pts);
                }
            }
        }
        else if (kind == PdfAnnotationKind.Arrow)
        {
            var lineArr = dict.Elements.GetArray("/L");
            if (lineArr != null && lineArr.Elements.Count >= 4)
            {
                // Store exact start & end points in NormalizedInkPaths[0] so arrow direction is preserved!
                double x1 = GetArrayDouble(lineArr, 0);
                double y1 = GetArrayDouble(lineArr, 1);
                double x2 = GetArrayDouble(lineArr, 2);
                double y2 = GetArrayDouble(lineArr, 3);
                model.NormalizedInkPaths.Add([
                    new Point(Math.Clamp(x1 / pw, 0, 1), Math.Clamp(1.0 - (y1 / ph), 0, 1)),
                    new Point(Math.Clamp(x2 / pw, 0, 1), Math.Clamp(1.0 - (y2 / ph), 0, 1))
                ]);
            }
        }

        if (model.NormalizedRects.Count == 0)
        {
            var rectArr = dict.Elements.GetArray("/Rect");
            if (rectArr != null && rectArr.Elements.Count >= 4)
            {
                double llx = GetArrayDouble(rectArr, 0);
                double lly = GetArrayDouble(rectArr, 1);
                double urx = GetArrayDouble(rectArr, 2);
                double ury = GetArrayDouble(rectArr, 3);
                model.NormalizedRects.Add(PdfRectToNorm(Math.Min(llx, urx), Math.Min(lly, ury), Math.Max(llx, urx), Math.Max(lly, ury), pw, ph));
            }
        }

        return model;
    }

    public static void SavePdf(
        string sourcePath,
        string outputPath,
        IReadOnlyList<PdfAnnotationModel> annotations,
        IReadOnlyList<PdfTextEditModel> textEdits)
    {
        byte[] sourceBytes = File.ReadAllBytes(sourcePath);
        using var ms = new MemoryStream(sourceBytes);
        using var doc = PdfReader.Open(ms, PdfDocumentOpenMode.Modify);

        // 1. Apply real PDF text replacements and text additions
        var editsByPage = textEdits.GroupBy(e => e.PageIndex).ToDictionary(g => g.Key, g => g.ToList());
        foreach (var (pageIdx, pageEdits) in editsByPage)
        {
            if (pageIdx < 0 || pageIdx >= doc.PageCount) continue;
            var page = doc.Pages[pageIdx];
            double pw = Math.Max(1, page.Width.Point);
            double ph = Math.Max(1, page.Height.Point);

            var replacements = pageEdits.Where(e => e.IsReplacement && !string.IsNullOrWhiteSpace(e.OriginalText)).ToList();
            if (replacements.Count > 0)
            {
                TryStripReplacedTextFromContentStream(page, replacements);
            }

            using var gfx = XGraphics.FromPdfPage(page, XGraphicsPdfPageOptions.Append);
            var formatter = new XTextFormatter(gfx);

            foreach (var edit in pageEdits)
            {
                double x = edit.NormalizedBounds.X * pw;
                double y = edit.NormalizedBounds.Y * ph;
                double w = Math.Max(24, edit.NormalizedBounds.Width * pw);
                double h = Math.Max(14, edit.NormalizedBounds.Height * ph);

                if (edit.IsReplacement)
                {
                    var bgColor = ParseXColor(edit.BackgroundHex, XColors.White);
                    gfx.DrawRectangle(new XSolidBrush(bgColor), x - 1.5, y - 1.5, w + 3.0, h + 3.0);
                }

                if (!string.IsNullOrEmpty(edit.NewText))
                {
                    double fontSize = Math.Clamp(edit.FontSizePt, 6, 72);
                    var font = CreateSafeFont(edit.FontFamily, fontSize);
                    var fgColor = ParseXColor(edit.ColorHex, XColor.FromArgb(25, 28, 30));

                    // Expand target width slightly if replacement text is longer so text doesn't clip unnecessarily
                    double drawWidth = edit.IsReplacement ? Math.Max(w * 1.6, pw - x - 12) : w;
                    double drawHeight = Math.Max(h * 1.4, fontSize * 1.6);
                    var layoutRect = new XRect(x, y, drawWidth, drawHeight);
                    formatter.DrawString(edit.NewText, font, new XSolidBrush(fgColor), layoutRect, XStringFormats.TopLeft);
                }
            }
        }

        // 2. Persist real PDF annotations (/Annots + /AP appearance streams)
        var annotsByPage = annotations.GroupBy(a => a.PageIndex).ToDictionary(g => g.Key, g => g.ToList());
        for (int pageIdx = 0; pageIdx < doc.PageCount; pageIdx++)
        {
            var page = doc.Pages[pageIdx];
            double pw = Math.Max(1, page.Width.Point);
            double ph = Math.Max(1, page.Height.Point);

            for (int i = page.Annotations.Count - 1; i >= 0; i--)
            {
                var existing = page.Annotations[i];
                string st = existing.Elements.GetName("/Subtype");
                if (ManagedSubtypes.Contains(st))
                {
                    page.Annotations.Remove(existing);
                }
            }

            if (!annotsByPage.TryGetValue(pageIdx, out var pageAnnots) || pageAnnots.Count == 0)
                continue;

            foreach (var model in pageAnnots)
            {
                var annot = BuildPdfAnnotationDict(doc, page, model, pw, ph);
                page.Annotations.Add(annot);
            }
        }

        string? outDir = Path.GetDirectoryName(outputPath);
        if (!string.IsNullOrEmpty(outDir))
            Directory.CreateDirectory(outDir);

        string tempPath = outputPath + ".tmp";
        doc.Save(tempPath);
        File.Move(tempPath, outputPath, overwrite: true);
    }

    private static void TryStripReplacedTextFromContentStream(PdfPage page, List<PdfTextEditModel> replacements)
    {
        try
        {
            var sequence = ContentReader.ReadContent(page);
            bool modified = false;

            var targetStrings = replacements
                .Select(r => r.OriginalText.Trim())
                .Where(s => !string.IsNullOrEmpty(s))
                .ToList();

            void Walk(CSequence seq)
            {
                var btTextOps = new List<COperator>();
                bool inTextObj = false;

                for (int i = 0; i < seq.Count; i++)
                {
                    if (seq[i] is CSequence nested)
                    {
                        Walk(nested);
                        continue;
                    }

                    if (seq[i] is not COperator op) continue;
                    string opName = op.OpCode.Name;

                    if (opName == "BT")
                    {
                        inTextObj = true;
                        btTextOps.Clear();
                        continue;
                    }
                    if (opName == "ET")
                    {
                        if (btTextOps.Count > 0)
                            TryStripFromOperatorGroup(btTextOps, targetStrings, ref modified);
                        btTextOps.Clear();
                        inTextObj = false;
                        continue;
                    }

                    if (opName is ("Tj" or "TJ" or "'" or "\""))
                    {
                        if (inTextObj)
                        {
                            btTextOps.Add(op);
                        }
                        else
                        {
                            TryStripFromOperatorGroup([op], targetStrings, ref modified);
                        }
                    }
                }

                if (btTextOps.Count > 0)
                    TryStripFromOperatorGroup(btTextOps, targetStrings, ref modified);
            }

            Walk(sequence);

            if (modified)
            {
                page.Contents.ReplaceContent(sequence);
            }
        }
        catch (Exception ex)
        {
            AppLogger.Instance.Warn(nameof(PdfAnnotationAndEditPersistence), $"Content stream rewrite skipped (fallback cover active): {ex.Message}");
        }
    }

    private static void TryStripFromOperatorGroup(List<COperator> ops, List<string> targetStrings, ref bool modified)
    {
        // First check individual operators
        foreach (var op in ops)
        {
            string? opText = ExtractOperatorText(op);
            if (string.IsNullOrWhiteSpace(opText)) continue;
            foreach (string target in targetStrings)
            {
                if (opText.Contains(target, StringComparison.Ordinal) && ReplaceInOperator(op, target))
                    modified = true;
            }
        }

        // Then check concatenated text across the BT..ET group for split Tj/TJ calls
        var combined = new StringBuilder();
        foreach (var op in ops)
        {
            string? t = ExtractOperatorText(op);
            if (!string.IsNullOrEmpty(t)) combined.Append(t);
        }
        string full = combined.ToString();
        string normalizedFull = string.Join(' ', full.Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries));
        foreach (string target in targetStrings)
        {
            string normTarget = string.Join(' ', target.Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries));
            if (normTarget.Length >= 3 && (full.Contains(target, StringComparison.Ordinal) || normalizedFull.Contains(normTarget, StringComparison.Ordinal)))
            {
                foreach (var op in ops)
                {
                    string? t = ExtractOperatorText(op);
                    if (string.IsNullOrWhiteSpace(t)) continue;
                    if (normTarget.Contains(t.Trim(), StringComparison.Ordinal) || t.Contains(normTarget, StringComparison.Ordinal))
                    {
                        ClearOperatorText(op);
                        modified = true;
                    }
                }
            }
        }
    }

    private static void ClearOperatorText(COperator op)
    {
        if (op.Operands.Count == 0) return;
        if (op.Operands[0] is CString cs) cs.Value = string.Empty;
        else if (op.Operands[0] is CArray arr)
        {
            foreach (var item in arr)
            {
                if (item is CString s) s.Value = string.Empty;
            }
        }
    }

    private static string? ExtractOperatorText(COperator op)
    {
        if (op.Operands.Count == 0) return null;
        if (op.Operands[0] is CString cs) return cs.Value;
        if (op.Operands[0] is CArray arr)
        {
            var sb = new StringBuilder();
            foreach (var item in arr)
            {
                if (item is CString s) sb.Append(s.Value);
            }
            return sb.ToString();
        }
        return null;
    }

    private static bool ReplaceInOperator(COperator op, string target)
    {
        if (op.Operands.Count == 0) return false;
        if (op.Operands[0] is CString cs)
        {
            if (!cs.Value.Contains(target, StringComparison.Ordinal)) return false;
            cs.Value = cs.Value.Replace(target, new string(' ', Math.Min(target.Length, 1)), StringComparison.Ordinal);
            return true;
        }
        if (op.Operands[0] is CArray arr)
        {
            var sb = new StringBuilder();
            foreach (var item in arr)
            {
                if (item is CString s) sb.Append(s.Value);
            }
            string full = sb.ToString();
            if (!full.Contains(target, StringComparison.Ordinal)) return false;

            // Blank out matching CStrings inside the TJ array
            foreach (var item in arr)
            {
                if (item is CString s)
                    s.Value = string.Empty;
            }
            return true;
        }
        return false;
    }

    private static PdfAnnotation BuildPdfAnnotationDict(PdfDocument doc, PdfPage page, PdfAnnotationModel model, double pw, double ph)
    {
        var dict = new ClearOfficePdfAnnotation(doc);
        dict.Elements["/Type"] = new PdfName("/Annot");
        dict.Elements["/Subtype"] = new PdfName(model.Kind switch
        {
            PdfAnnotationKind.Highlight => "/Highlight",
            PdfAnnotationKind.Underline => "/Underline",
            PdfAnnotationKind.Strikethrough => "/StrikeOut",
            PdfAnnotationKind.StickyNote or PdfAnnotationKind.Comment => "/Text",
            PdfAnnotationKind.TextBox => "/FreeText",
            PdfAnnotationKind.Freehand => "/Ink",
            PdfAnnotationKind.Rectangle => "/Square",
            PdfAnnotationKind.Circle => "/Circle",
            PdfAnnotationKind.Arrow => "/Line",
            _ => "/Highlight"
        });

        var bounds = model.GetBoundingRect();
        double llx = Math.Clamp(bounds.X, 0, 1) * pw;
        double urx = Math.Clamp(bounds.Right, 0, 1) * pw;
        double lly = (1.0 - Math.Clamp(bounds.Bottom, 0, 1)) * ph;
        double ury = (1.0 - Math.Clamp(bounds.Y, 0, 1)) * ph;
        if (urx - llx < 4) urx = llx + 12;
        if (ury - lly < 4) ury = lly + 12;

        dict.Elements["/Rect"] = new PdfRectangle(new XPoint(llx, lly), new XPoint(urx, ury));
        dict.Elements["/F"] = new PdfInteger(4); // Print flag
        dict.Elements["/CA"] = new PdfReal(Math.Clamp(model.Opacity, 0.1, 1.0));
        dict.Elements["/T"] = new PdfString(model.Author ?? string.Empty);
        dict.Elements["/Contents"] = new PdfString(model.Contents ?? string.Empty);
        dict.Elements["/M"] = new PdfString($"D:{model.ModifiedUtc.UtcDateTime:yyyyMMddHHmmss}Z");

        var xColor = ParseXColor(model.ColorHex, XColor.FromArgb(253, 224, 71));
        var cArr = new PdfArray(doc);
        cArr.Elements.Add(new PdfReal(xColor.R / 255.0));
        cArr.Elements.Add(new PdfReal(xColor.G / 255.0));
        cArr.Elements.Add(new PdfReal(xColor.B / 255.0));
        dict.Elements["/C"] = cArr;

        if (!string.IsNullOrEmpty(model.QuotedText))
            dict.Elements["/ClearOfficeQuoted"] = new PdfString(model.QuotedText);

        if (model.Kind == PdfAnnotationKind.Comment)
            dict.Elements["/ClearOfficeKind"] = new PdfString("Comment");

        if (model.Kind == PdfAnnotationKind.TextBox)
        {
            dict.Elements["/ClearOfficeFontSize"] = new PdfReal(model.FontSizePt);
            dict.Elements["/DA"] = new PdfString(string.Create(CultureInfo.InvariantCulture, $"/Helv {model.FontSizePt:0.#} Tf {xColor.R / 255.0:0.##} {xColor.G / 255.0:0.##} {xColor.B / 255.0:0.##} rg"));
        }

        if (model.Kind is PdfAnnotationKind.Highlight or PdfAnnotationKind.Underline or PdfAnnotationKind.Strikethrough)
        {
            var quads = new PdfArray(doc);
            var rects = model.NormalizedRects.Count > 0 ? model.NormalizedRects : [bounds];
            foreach (var r in rects)
            {
                double qx1 = r.X * pw;
                double qx2 = r.Right * pw;
                double qyTop = (1.0 - r.Y) * ph;
                double qyBot = (1.0 - r.Bottom) * ph;
                // QuadPoints order per PDF spec: top-left, top-right, bottom-left, bottom-right
                quads.Elements.Add(new PdfReal(qx1));
                quads.Elements.Add(new PdfReal(qyTop));
                quads.Elements.Add(new PdfReal(qx2));
                quads.Elements.Add(new PdfReal(qyTop));
                quads.Elements.Add(new PdfReal(qx1));
                quads.Elements.Add(new PdfReal(qyBot));
                quads.Elements.Add(new PdfReal(qx2));
                quads.Elements.Add(new PdfReal(qyBot));
            }
            dict.Elements["/QuadPoints"] = quads;
        }
        else if (model.Kind == PdfAnnotationKind.Freehand)
        {
            var inkList = new PdfArray(doc);
            foreach (var stroke in model.NormalizedInkPaths)
            {
                var arr = new PdfArray(doc);
                foreach (var pt in stroke)
                {
                    arr.Elements.Add(new PdfReal(pt.X * pw));
                    arr.Elements.Add(new PdfReal((1.0 - pt.Y) * ph));
                }
                inkList.Elements.Add(arr);
            }
            dict.Elements["/InkList"] = inkList;
            var bs = new PdfDictionary(doc);
            bs.Elements["/W"] = new PdfReal(model.StrokeWidthPt);
            dict.Elements["/BS"] = bs;
        }
        else if (model.Kind == PdfAnnotationKind.Arrow)
        {
            Point p1 = new(bounds.X, bounds.Bottom);
            Point p2 = new(bounds.Right, bounds.Y);
            if (model.NormalizedInkPaths.Count > 0 && model.NormalizedInkPaths[0].Count >= 2)
            {
                p1 = model.NormalizedInkPaths[0][0];
                p2 = model.NormalizedInkPaths[0][^1];
            }
            var lArr = new PdfArray(doc);
            lArr.Elements.Add(new PdfReal(p1.X * pw));
            lArr.Elements.Add(new PdfReal((1.0 - p1.Y) * ph));
            lArr.Elements.Add(new PdfReal(p2.X * pw));
            lArr.Elements.Add(new PdfReal((1.0 - p2.Y) * ph));
            dict.Elements["/L"] = lArr;

            var leArr = new PdfArray(doc);
            leArr.Elements.Add(new PdfName("/None"));
            leArr.Elements.Add(new PdfName("/OpenArrow"));
            dict.Elements["/LE"] = leArr;

            var bs = new PdfDictionary(doc);
            bs.Elements["/W"] = new PdfReal(model.StrokeWidthPt);
            dict.Elements["/BS"] = bs;
        }
        else if (model.Kind is PdfAnnotationKind.Rectangle or PdfAnnotationKind.Circle)
        {
            var bs = new PdfDictionary(doc);
            bs.Elements["/W"] = new PdfReal(model.StrokeWidthPt);
            dict.Elements["/BS"] = bs;
        }
        else if (model.Kind is PdfAnnotationKind.StickyNote or PdfAnnotationKind.Comment)
        {
            dict.Elements["/Name"] = new PdfName("/Comment");
            dict.Elements["/Open"] = new PdfBoolean(false);
        }

        // Generate an /AP normal appearance stream so Windows.Data.Pdf & external viewers render it accurately
        var apForm = BuildAppearanceStream(doc, model, llx, lly, urx, ury, pw, ph, xColor);
        if (apForm != null)
        {
            doc.Internals.AddObject(apForm);
            var apDict = new PdfDictionary(doc);
            apDict.Elements["/N"] = apForm.Reference!;
            dict.Elements["/AP"] = apDict;
        }

        return dict;
    }

    private static PdfDictionary? BuildAppearanceStream(
        PdfDocument doc,
        PdfAnnotationModel model,
        double llx, double lly, double urx, double ury,
        double pw, double ph,
        XColor baseColor)
    {
        try
        {
            double boxW = Math.Max(4, urx - llx);
            double boxH = Math.Max(4, ury - lly);
            double r = baseColor.R / 255.0;
            double g = baseColor.G / 255.0;
            double b = baseColor.B / 255.0;

            var ops = new StringBuilder();
            double opVal = Math.Clamp(model.Opacity, 0.1, 1.0);
            bool isHighlight = model.Kind == PdfAnnotationKind.Highlight;
            double effectiveAlpha = isHighlight ? Math.Clamp(opVal * 0.45, 0.12, 0.72) : opVal;

            var inv = CultureInfo.InvariantCulture;
            ops.AppendLine("q");
            ops.AppendLine("/GS0 gs");

            switch (model.Kind)
            {
                case PdfAnnotationKind.Highlight:
                {
                    ops.AppendLine(string.Create(inv, $"{r:0.###} {g:0.###} {b:0.###} rg"));
                    foreach (var nr in model.NormalizedRects)
                    {
                        double rx = nr.X * pw - llx;
                        double ryBot = (1.0 - nr.Bottom) * ph - lly;
                        double rw = nr.Width * pw;
                        double rh = nr.Height * ph;
                        ops.AppendLine(string.Create(inv, $"{rx:0.##} {ryBot:0.##} {rw:0.##} {rh:0.##} re f"));
                    }
                    break;
                }
                case PdfAnnotationKind.Underline:
                {
                    ops.AppendLine(string.Create(inv, $"{r:0.###} {g:0.###} {b:0.###} RG 1.8 w"));
                    foreach (var nr in model.NormalizedRects)
                    {
                        double rx = nr.X * pw - llx;
                        double ry = (1.0 - nr.Bottom) * ph - lly + 1.0;
                        double rw = nr.Width * pw;
                        ops.AppendLine(string.Create(inv, $"{rx:0.##} {ry:0.##} m {rx + rw:0.##} {ry:0.##} l S"));
                    }
                    break;
                }
                case PdfAnnotationKind.Strikethrough:
                {
                    ops.AppendLine(string.Create(inv, $"{r:0.###} {g:0.###} {b:0.###} RG 1.8 w"));
                    foreach (var nr in model.NormalizedRects)
                    {
                        double rx = nr.X * pw - llx;
                        double ryMid = (1.0 - (nr.Y + nr.Height * 0.5)) * ph - lly;
                        double rw = nr.Width * pw;
                        ops.AppendLine(string.Create(inv, $"{rx:0.##} {ryMid:0.##} m {rx + rw:0.##} {ryMid:0.##} l S"));
                    }
                    break;
                }
                case PdfAnnotationKind.Rectangle:
                {
                    ops.AppendLine(string.Create(inv, $"{r:0.###} {g:0.###} {b:0.###} RG {model.StrokeWidthPt:0.##} w"));
                    ops.AppendLine(string.Create(inv, $"1 1 {Math.Max(2, boxW - 2):0.##} {Math.Max(2, boxH - 2):0.##} re S"));
                    break;
                }
                case PdfAnnotationKind.Circle:
                {
                    ops.AppendLine(string.Create(inv, $"{r:0.###} {g:0.###} {b:0.###} RG {model.StrokeWidthPt:0.##} w"));
                    double cx = boxW / 2.0, cy = boxH / 2.0;
                    double rx = Math.Max(1, (boxW - 2) / 2.0), ry = Math.Max(1, (boxH - 2) / 2.0);
                    const double k = 0.5522847498;
                    ops.AppendLine(string.Create(inv, $"{cx + rx:0.##} {cy:0.##} m"));
                    ops.AppendLine(string.Create(inv, $"{cx + rx:0.##} {cy + ry * k:0.##} {cx + rx * k:0.##} {cy + ry:0.##} {cx:0.##} {cy + ry:0.##} c"));
                    ops.AppendLine(string.Create(inv, $"{cx - rx * k:0.##} {cy + ry:0.##} {cx - rx:0.##} {cy + ry * k:0.##} {cx - rx:0.##} {cy:0.##} c"));
                    ops.AppendLine(string.Create(inv, $"{cx - rx:0.##} {cy - ry * k:0.##} {cx - rx * k:0.##} {cy - ry:0.##} {cx:0.##} {cy - ry:0.##} c"));
                    ops.AppendLine(string.Create(inv, $"{cx + rx * k:0.##} {cy - ry:0.##} {cx + rx:0.##} {cy - ry * k:0.##} {cx + rx:0.##} {cy:0.##} c S"));
                    break;
                }
                case PdfAnnotationKind.Freehand:
                {
                    ops.AppendLine(string.Create(inv, $"{r:0.###} {g:0.###} {b:0.###} RG {model.StrokeWidthPt:0.##} w 1 J 1 j"));
                    foreach (var stroke in model.NormalizedInkPaths)
                    {
                        if (stroke.Count < 2) continue;
                        double x0 = stroke[0].X * pw - llx;
                        double y0 = (1.0 - stroke[0].Y) * ph - lly;
                        ops.AppendLine(string.Create(inv, $"{x0:0.##} {y0:0.##} m"));
                        for (int i = 1; i < stroke.Count; i++)
                        {
                            double xi = stroke[i].X * pw - llx;
                            double yi = (1.0 - stroke[i].Y) * ph - lly;
                            ops.AppendLine(string.Create(inv, $"{xi:0.##} {yi:0.##} l"));
                        }
                        ops.AppendLine("S");
                    }
                    break;
                }
                case PdfAnnotationKind.Arrow:
                {
                    ops.AppendLine(string.Create(inv, $"{r:0.###} {g:0.###} {b:0.###} RG {model.StrokeWidthPt:0.##} w 1 J"));
                    if (model.NormalizedInkPaths.Count > 0 && model.NormalizedInkPaths[0].Count >= 2)
                    {
                        var p1 = model.NormalizedInkPaths[0][0];
                        var p2 = model.NormalizedInkPaths[0][^1];
                        double x1 = p1.X * pw - llx;
                        double y1 = (1.0 - p1.Y) * ph - lly;
                        double x2 = p2.X * pw - llx;
                        double y2 = (1.0 - p2.Y) * ph - lly;
                        ops.AppendLine(string.Create(inv, $"{x1:0.##} {y1:0.##} m {x2:0.##} {y2:0.##} l S"));

                        double angle = Math.Atan2(y2 - y1, x2 - x1);
                        double headLen = 10;
                        double a1 = angle + Math.PI * 0.82;
                        double a2 = angle - Math.PI * 0.82;
                        ops.AppendLine(string.Create(inv, $"{x2 + headLen * Math.Cos(a1):0.##} {y2 + headLen * Math.Sin(a1):0.##} m {x2:0.##} {y2:0.##} l {x2 + headLen * Math.Cos(a2):0.##} {y2 + headLen * Math.Sin(a2):0.##} l S"));
                    }
                    break;
                }
                case PdfAnnotationKind.StickyNote or PdfAnnotationKind.Comment:
                {
                    ops.AppendLine(string.Create(inv, $"{r:0.###} {g:0.###} {b:0.###} rg 0.27 0.28 0.29 RG 1 w"));
                    ops.AppendLine(string.Create(inv, $"1 1 {Math.Max(10, boxW - 2):0.##} {Math.Max(10, boxH - 2):0.##} re B"));
                    break;
                }
                case PdfAnnotationKind.TextBox:
                {
                    // /FreeText appearance: subtle border + font text
                    ops.AppendLine(string.Create(inv, $"1 1 1 rg {r:0.###} {g:0.###} {b:0.###} RG 0.8 w"));
                    ops.AppendLine(string.Create(inv, $"0.5 0.5 {Math.Max(4, boxW - 1):0.##} {Math.Max(4, boxH - 1):0.##} re B"));
                    string safeText = (model.Contents ?? string.Empty).Replace("\\", "\\\\").Replace("(", "\\(").Replace(")", "\\)").Replace("\r", " ").Replace("\n", " ");
                    double fs = Math.Clamp(model.FontSizePt, 8, 36);
                    ops.AppendLine(string.Create(inv, $"BT /F1 {fs:0.#} Tf {r:0.###} {g:0.###} {b:0.###} rg 4 {Math.Max(4, boxH - fs - 3):0.##} Td ({safeText}) Tj ET"));
                    break;
                }
            }

            ops.AppendLine("Q");

            var formDict = new PdfDictionary(doc);
            formDict.Elements["/Type"] = new PdfName("/XObject");
            formDict.Elements["/Subtype"] = new PdfName("/Form");
            formDict.Elements["/BBox"] = new PdfRectangle(new XPoint(0, 0), new XPoint(boxW, boxH));

            var gs0 = new PdfDictionary(doc);
            gs0.Elements["/Type"] = new PdfName("/ExtGState");
            gs0.Elements["/CA"] = new PdfReal(effectiveAlpha);
            gs0.Elements["/ca"] = new PdfReal(effectiveAlpha);
            if (isHighlight)
                gs0.Elements["/BM"] = new PdfName("/Multiply");

            var extGState = new PdfDictionary(doc);
            extGState.Elements["/GS0"] = gs0;

            var resources = new PdfDictionary(doc);
            resources.Elements["/ExtGState"] = extGState;

            if (model.Kind == PdfAnnotationKind.TextBox)
            {
                var f1 = new PdfDictionary(doc);
                f1.Elements["/Type"] = new PdfName("/Font");
                f1.Elements["/Subtype"] = new PdfName("/Type1");
                f1.Elements["/BaseFont"] = new PdfName("/Helvetica");
                var fonts = new PdfDictionary(doc);
                fonts.Elements["/F1"] = f1;
                resources.Elements["/Font"] = fonts;
            }

            formDict.Elements["/Resources"] = resources;
            formDict.CreateStream(Encoding.ASCII.GetBytes(ops.ToString()));
            return formDict;
        }
        catch (Exception ex)
        {
            AppLogger.Instance.Warn(nameof(PdfAnnotationAndEditPersistence), $"Appearance stream build skipped: {ex.Message}");
            return null;
        }
    }

    private static XFont CreateSafeFont(string family, double sizePt)
    {
        try
        {
            return new XFont(string.IsNullOrWhiteSpace(family) ? "Arial" : family, sizePt);
        }
        catch
        {
            return new XFont("Arial", sizePt);
        }
    }

    private static XColor ParseXColor(string? hex, XColor fallback)
    {
        if (string.IsNullOrWhiteSpace(hex)) return fallback;
        string s = hex.Trim().TrimStart('#');
        if (s.Length == 6 &&
            byte.TryParse(s[..2], NumberStyles.HexNumber, null, out byte r) &&
            byte.TryParse(s[2..4], NumberStyles.HexNumber, null, out byte g) &&
            byte.TryParse(s[4..6], NumberStyles.HexNumber, null, out byte b))
        {
            return XColor.FromArgb(255, r, g, b);
        }
        return fallback;
    }

    private static Rect PdfRectToNorm(double llx, double lly, double urx, double ury, double pw, double ph)
    {
        double nx = Math.Clamp(llx / pw, 0, 1);
        double ny = Math.Clamp(1.0 - (ury / ph), 0, 1);
        double nw = Math.Clamp((urx - llx) / pw, 0.002, 1 - nx);
        double nh = Math.Clamp((ury - lly) / ph, 0.002, 1 - ny);
        return new Rect(nx, ny, nw, nh);
    }

    private static double GetArrayDouble(PdfArray arr, int idx)
    {
        if (idx < 0 || idx >= arr.Elements.Count) return 0;
        return arr.Elements[idx] switch
        {
            PdfReal r => r.Value,
            PdfInteger i => i.Value,
            _ => 0
        };
    }

    private static byte ToByteColor(double unit) => (byte)Math.Clamp((int)Math.Round(unit * 255.0), 0, 255);
    private static string? NullIfEmpty(string? s) => string.IsNullOrWhiteSpace(s) ? null : s;

    private static bool TryParsePdfDate(string? raw, out DateTimeOffset dto)
    {
        dto = DateTimeOffset.UtcNow;
        if (string.IsNullOrWhiteSpace(raw)) return false;
        string s = raw.StartsWith("D:", StringComparison.Ordinal) ? raw[2..] : raw;
        if (s.Length >= 14 && DateTimeOffset.TryParseExact(s[..14], "yyyyMMddHHmmss", CultureInfo.InvariantCulture, DateTimeStyles.AssumeUniversal | DateTimeStyles.AdjustToUniversal, out var parsed))
        {
            dto = parsed;
            return true;
        }
        return false;
    }
}
