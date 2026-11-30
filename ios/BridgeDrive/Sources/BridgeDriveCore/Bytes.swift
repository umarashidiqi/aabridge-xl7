import Foundation

/// Little-endian writer: every integer CarbitLink puts on the wire is LE.
struct LEWriter {
    private(set) var data = Data()

    mutating func u8(_ v: Int) { data.append(UInt8(truncatingIfNeeded: v)) }
    mutating func u16(_ v: Int) { append(UInt16(truncatingIfNeeded: v).littleEndian) }
    mutating func u32(_ v: UInt32) { append(v.littleEndian) }
    mutating func i32(_ v: Int) { append(UInt32(truncatingIfNeeded: v).littleEndian) }
    mutating func bytes(_ d: Data) { data.append(d) }

    private mutating func append<T>(_ value: T) {
        withUnsafeBytes(of: value) { data.append(contentsOf: $0) }
    }
}

extension Data {
    /// Offsets are from the start of this value, so slices (whose indices don't start at 0) read right.
    func u8(at o: Int) -> Int { Int(self[startIndex + o]) }
    func u16LE(at o: Int) -> Int { u8(at: o) | u8(at: o + 1) << 8 }
    func i16LE(at o: Int) -> Int { Int(Int16(bitPattern: UInt16(u16LE(at: o)))) }
    func u32LE(at o: Int) -> UInt32 {
        UInt32(u8(at: o)) | UInt32(u8(at: o + 1)) << 8 | UInt32(u8(at: o + 2)) << 16 | UInt32(u8(at: o + 3)) << 24
    }
    func i32LE(at o: Int) -> Int { Int(Int32(bitPattern: u32LE(at: o))) }

    /// A copy from [from, from+count) that starts at index 0.
    func sub(_ from: Int, _ count: Int) -> Data { Data(self[(startIndex + from)..<(startIndex + from + count)]) }

    var hexPreview: String { prefix(48).map { String(format: "%02X", $0) }.joined(separator: " ") }
}

func hex8(_ v: UInt32) -> String { String(format: "%08X", v) }
