using System.IO;
using System.Text;
using System.Text.RegularExpressions;
using System.Xml;
using System.Xml.Linq;

namespace ClearOfficeViewer.DocumentEngine;

public sealed record ParsedXmlDocument(
    string FilePath,
    string FileName,
    IReadOnlyList<string> Lines,
    string RootElementName,
    int ElementCount,
    long FileSizeBytes,
    bool IsWellFormed,
    bool IsTruncated,
    string FormattedText);

public static class XmlDocumentParser
{
    private const int MaxBytesToLoad = 8 * 1024 * 1024;
    private const int MaxLines = 30_000;

    public static ParsedXmlDocument Load(string filePath)
    {
        if (!File.Exists(filePath))
            throw new FileNotFoundException("XML file not found.", filePath);

        string fullPath = Path.GetFullPath(filePath);
        long size = new FileInfo(fullPath).Length;
        bool readTruncated = size > MaxBytesToLoad;

        string raw;
        using (var fs = new FileStream(fullPath, FileMode.Open, FileAccess.Read, FileShare.ReadWrite))
        {
            int cap = readTruncated ? MaxBytesToLoad : (int)Math.Min(size, int.MaxValue);
            byte[] buf = new byte[cap];
            int total = 0;
            while (total < cap)
            {
                int read = fs.Read(buf, total, cap - total);
                if (read <= 0) break;
                total += read;
            }
            if (total != buf.Length)
                Array.Resize(ref buf, total);

            Encoding enc = DetectBomEncoding(buf);
            raw = enc.GetString(buf).TrimStart('\uFEFF');
        }

        var (formatted, wellFormed) = PrettyFormat(raw);
        var splitLines = formatted.Replace("\r\n", "\n").Split('\n').ToList();
        bool truncated = readTruncated || splitLines.Count > MaxLines;
        if (splitLines.Count > MaxLines)
            splitLines = splitLines.Take(MaxLines).ToList();

        string strippedHeader = Regex.Replace(raw.TrimStart(), @"^<\?[^>]*\?>\s*", string.Empty);
        var rootMatch = Regex.Match(strippedHeader, @"<([A-Za-z_][\w:.-]*)");
        string rootName = rootMatch.Success ? rootMatch.Groups[1].Value : "xml";
        int elementCount = Regex.Matches(formatted, @"<[A-Za-z_][\w:.-]*").Count;

        return new ParsedXmlDocument(
            FilePath: fullPath,
            FileName: Path.GetFileName(fullPath),
            Lines: splitLines,
            RootElementName: rootName,
            ElementCount: elementCount,
            FileSizeBytes: size,
            IsWellFormed: wellFormed,
            IsTruncated: truncated,
            FormattedText: string.Join(Environment.NewLine, splitLines));
    }

    public static (string Text, bool WellFormed) PrettyFormat(string raw)
    {
        if (string.IsNullOrWhiteSpace(raw))
            return (string.Empty, true);

        try
        {
            var settings = new XmlReaderSettings
            {
                DtdProcessing = DtdProcessing.Prohibit,
                IgnoreWhitespace = true
            };
            using var sr = new StringReader(raw);
            using var reader = XmlReader.Create(sr, settings);
            var doc = XDocument.Load(reader, LoadOptions.PreserveWhitespace | LoadOptions.SetLineInfo);

            var sb = new StringBuilder();
            if (doc.Declaration != null)
            {
                sb.AppendLine(doc.Declaration.ToString());
            }

            var writerSettings = new XmlWriterSettings
            {
                Indent = true,
                IndentChars = "  ",
                OmitXmlDeclaration = doc.Declaration == null,
                NewLineChars = "\n",
                NewLineHandling = NewLineHandling.Replace
            };

            using var sw = new StringWriter();
            using (var xw = XmlWriter.Create(sw, writerSettings))
            {
                doc.Save(xw);
            }

            string result = sw.ToString().TrimEnd();
            if (!string.IsNullOrWhiteSpace(result))
                return (result, true);
        }
        catch
        {
            // Fall through to structured raw formatting
        }

        return (FallbackIndent(raw), false);
    }

    private static string FallbackIndent(string raw)
    {
        string normalized = raw.Replace("\r\n", "\n");
        if (normalized.Split('\n').Length > 2)
            return normalized.TrimEnd();

        normalized = Regex.Replace(normalized, @">\s*<", ">\n<");
        var sb = new StringBuilder();
        int indent = 0;
        foreach (string line in normalized.Split('\n'))
        {
            string t = line.Trim();
            if (t.Length == 0) continue;
            if (t.StartsWith("</", StringComparison.Ordinal))
                indent = Math.Max(0, indent - 1);

            sb.Append(' ', indent * 2).Append(t).Append('\n');

            bool isOpening = t.StartsWith("<", StringComparison.Ordinal)
                             && !t.StartsWith("</", StringComparison.Ordinal)
                             && !t.StartsWith("<?", StringComparison.Ordinal)
                             && !t.StartsWith("<!", StringComparison.Ordinal)
                             && !t.EndsWith("/>", StringComparison.Ordinal)
                             && !t.Contains("</", StringComparison.Ordinal);
            if (isOpening)
                indent++;
        }
        return sb.ToString().TrimEnd();
    }

    private static Encoding DetectBomEncoding(byte[] bytes)
    {
        if (bytes.Length >= 2 && bytes[0] == 0xFE && bytes[1] == 0xFF)
            return Encoding.BigEndianUnicode;
        if (bytes.Length >= 2 && bytes[0] == 0xFF && bytes[1] == 0xFE)
            return Encoding.Unicode;
        return Encoding.UTF8;
    }
}
