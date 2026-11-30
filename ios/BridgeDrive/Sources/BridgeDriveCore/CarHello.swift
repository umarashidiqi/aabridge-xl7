import Foundation

/// CarbitLink's ECP_PXC_MDNS_RESPOND: asks the car to connect back to the phone. Port of wireless/CarHello.kt.
///
/// The car opens the three mirror ports to whoever sent this, so the phone never dials them itself.
/// `phoneType` stays "Android": this head unit's phone-link page only offers itself to Android.
public enum CarHello {
    /// Documented default. The car's `_EasyConn._tcp` record names the real one (10931 in a logged drive).
    public static let defaultPort: UInt16 = 10930
    public static let request: UInt32 = 0x7000_0010
    public static let answer: UInt32 = 0x7000_0011
    public static let carbitLinkPackage = "net.easyconn.carman.wws"

    /// Ports a phone-link client may listen on for the hello, most likely first.
    public static let helloPorts: [UInt16] = [10931, 10930, 10922]

    public static func packet(phoneType: String = "Android", packageName: String = carbitLinkPackage) -> Data {
        // Package names and "Android"/"iOS" are [A-Za-z0-9._], so no JSON escaping is needed.
        let body = Data("{\"phoneType\":\"\(phoneType)\",\"packageName\":\"\(packageName)\"}".utf8)
        let total = UInt32(16 + body.count)
        var w = LEWriter()
        w.u32(request)
        w.u32(total)
        w.u32(request ^ total)
        w.u32(0)
        w.bytes(body)
        return w.data
    }

    /// The command of a reply, or nil when fewer than the 16 header bytes arrived.
    public static func answerCommand(_ reply: Data) -> UInt32? {
        reply.count < 16 ? nil : reply.u32LE(at: 0)
    }
}
