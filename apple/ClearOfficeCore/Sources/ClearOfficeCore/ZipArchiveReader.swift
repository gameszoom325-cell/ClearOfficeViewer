import Foundation
import Compression

/// Zero-dependency pure-Swift ZIP reader powered by Apple's native Compression framework (`COMPRESSION_ZLIB`).
/// Used cleanly across iPhone, iPad, and macOS for `.docx`, `.pptx`, and `.xlsx` OOXML parsing.
public final class ZipArchiveReader {
    private let data: Data
    private var entriesByPath: [String: EntryRecord] = [:]

    private struct EntryRecord {
        let name: String
        let compressionMethod: UInt16
        let compressedSize: Int
        let uncompressedSize: Int
        let localHeaderOffset: Int
    }

    public init(url: URL) throws {
        self.data = try Data(contentsOf: url, options: .mappedIfSafe)
        parseCentralDirectory()
    }

    public init(data: Data) {
        self.data = data
        parseCentralDirectory()
    }

    public var allEntryNames: [String] {
        Array(entriesByPath.keys)
    }

    public func readEntry(named path: String) -> Data? {
        guard let record = entriesByPath[path] else { return nil }
        return extract(record)
    }

    private func parseCentralDirectory() {
        let count = data.count
        guard count >= 22 else { return }

        // Find End of Central Directory (PK\x05\x06) scanning backwards
        let minOffset = max(0, count - 65_557)
        var eocdOffset = -1
        for i in stride(from: count - 22, through: minOffset, by: -1) {
            if readUInt32(at: i) == 0x06054B50 {
                eocdOffset = i
                break
            }
        }
        guard eocdOffset >= 0 else { return }

        let totalEntries = Int(readUInt16(at: eocdOffset + 10))
        let cdOffset = Int(readUInt32(at: eocdOffset + 16))
        guard cdOffset >= 0, cdOffset < count else { return }

        var cursor = cdOffset
        for _ in 0..<totalEntries {
            guard cursor + 46 <= count, readUInt32(at: cursor) == 0x02014B50 else { break }
            let method = readUInt16(at: cursor + 10)
            let compSize = Int(readUInt32(at: cursor + 20))
            let uncompSize = Int(readUInt32(at: cursor + 24))
            let nameLen = Int(readUInt16(at: cursor + 28))
            let extraLen = Int(readUInt16(at: cursor + 30))
            let commentLen = Int(readUInt16(at: cursor + 32))
            let localOffset = Int(readUInt32(at: cursor + 42))

            let nameStart = cursor + 46
            let nameEnd = nameStart + nameLen
            guard nameEnd <= count else { break }

            if let name = String(data: data.subdata(in: nameStart..<nameEnd), encoding: .utf8), !name.hasSuffix("/") {
                entriesByPath[name] = EntryRecord(
                    name: name,
                    compressionMethod: method,
                    compressedSize: compSize,
                    uncompressedSize: uncompSize,
                    localHeaderOffset: localOffset
                )
            }
            cursor = nameEnd + extraLen + commentLen
        }
    }

    private func extract(_ rec: EntryRecord) -> Data? {
        let off = rec.localHeaderOffset
        guard off + 30 <= data.count, readUInt32(at: off) == 0x04034B50 else { return nil }
        let nameLen = Int(readUInt16(at: off + 26))
        let extraLen = Int(readUInt16(at: off + 28))
        let payloadStart = off + 30 + nameLen + extraLen
        let payloadEnd = payloadStart + rec.compressedSize
        guard payloadStart >= 0, payloadEnd <= data.count else { return nil }

        let compressedSlice = data.subdata(in: payloadStart..<payloadEnd)
        if rec.compressionMethod == 0 {
            return compressedSlice
        } else if rec.compressionMethod == 8 {
            return decompressRawDeflate(compressedSlice, expectedSize: rec.uncompressedSize)
        }
        return nil
    }

    private func decompressRawDeflate(_ compressed: Data, expectedSize: Int) -> Data? {
        let cap = max(expectedSize + 1024, compressed.count * 4, 4096)
        var destination = Data(count: cap)
        let decodedCount = compressed.withUnsafeBytes { srcBuf -> Int in
            guard let srcPtr = srcBuf.baseAddress?.assumingMemoryBound(to: UInt8.self) else { return 0 }
            return destination.withUnsafeMutableBytes { dstBuf -> Int in
                guard let dstPtr = dstBuf.baseAddress?.assumingMemoryBound(to: UInt8.self) else { return 0 }
                return compression_decode_buffer(
                    dstPtr,
                    cap,
                    srcPtr,
                    compressed.count,
                    nil,
                    COMPRESSION_ZLIB
                )
            }
        }
        guard decodedCount > 0 else { return nil }
        destination.count = decodedCount
        return destination
    }

    private func readUInt16(at offset: Int) -> UInt16 {
        let b0 = UInt16(data[offset])
        let b1 = UInt16(data[offset + 1]) << 8
        return b0 | b1
    }

    private func readUInt32(at offset: Int) -> UInt32 {
        let b0 = UInt32(data[offset])
        let b1 = UInt32(data[offset + 1]) << 8
        let b2 = UInt32(data[offset + 2]) << 16
        let b3 = UInt32(data[offset + 3]) << 24
        return b0 | b1 | b2 | b3
    }
}
