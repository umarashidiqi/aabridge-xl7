import CoreGraphics
import CoreText
import CoreVideo
import Foundation

/// Phase 1's whole car screen: colour bars, a running clock, a moving block and a dot wherever the
/// car screen was touched. Enough to prove picture, motion and touch over the real link before any
/// dashboard exists.
public final class TestPattern: @unchecked Sendable {
    public let width: Int
    public let height: Int
    private var pool: CVPixelBufferPool?
    private let lock = NSLock()
    private var touches: [(x: Double, y: Double, at: Date, down: Bool)] = []
    private var frame = 0
    public var headline = "Bridge Drive -- test pattern"

    public init?(width: Int, height: Int) {
        self.width = width
        self.height = height
        let attrs: [CFString: Any] = [
            kCVPixelBufferPixelFormatTypeKey: kCVPixelFormatType_32BGRA,
            kCVPixelBufferWidthKey: width,
            kCVPixelBufferHeightKey: height,
            kCVPixelBufferIOSurfacePropertiesKey: [:] as CFDictionary,
            kCVPixelBufferCGBitmapContextCompatibilityKey: true,
        ]
        guard CVPixelBufferPoolCreate(nil, nil, attrs as CFDictionary, &pool) == kCVReturnSuccess else { return nil }
    }

    /// [x], [y] in this pattern's pixels, origin top-left as the car reports them.
    public func touch(x: Double, y: Double, down: Bool) {
        lock.lock()
        touches.append((x, y, Date(), down))
        if touches.count > 40 { touches.removeFirst(touches.count - 40) }
        lock.unlock()
    }

    public func render() -> CVPixelBuffer? {
        guard let pool else { return nil }
        var out: CVPixelBuffer?
        guard CVPixelBufferPoolCreatePixelBuffer(nil, pool, &out) == kCVReturnSuccess, let buffer = out else { return nil }
        CVPixelBufferLockBaseAddress(buffer, [])
        defer { CVPixelBufferUnlockBaseAddress(buffer, []) }
        guard let ctx = CGContext(
            data: CVPixelBufferGetBaseAddress(buffer), width: width, height: height, bitsPerComponent: 8,
            bytesPerRow: CVPixelBufferGetBytesPerRow(buffer), space: CGColorSpaceCreateDeviceRGB(),
            bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue
        ) else { return nil }
        draw(ctx)
        frame += 1
        return buffer
    }

    private func draw(_ ctx: CGContext) {
        let w = CGFloat(width), h = CGFloat(height)
        // CoreGraphics is y-up; flip once so everything below is top-left like the car.
        ctx.translateBy(x: 0, y: h)
        ctx.scaleBy(x: 1, y: -1)

        ctx.setFillColor(rgb(0.07, 0.08, 0.10))
        ctx.fill(CGRect(x: 0, y: 0, width: w, height: h))

        let bars: [(CGFloat, CGFloat, CGFloat)] = [(1, 1, 1), (1, 1, 0), (0, 1, 1), (0, 1, 0), (1, 0, 1), (1, 0, 0), (0, 0, 1), (0.2, 0.2, 0.2)]
        let barW = w / CGFloat(bars.count)
        for (i, c) in bars.enumerated() {
            ctx.setFillColor(rgb(c.0, c.1, c.2))
            ctx.fill(CGRect(x: CGFloat(i) * barW, y: 0, width: barW + 1, height: h * 0.22))
        }

        // A block sweeping across the bottom: stutter and dropped frames show up as jumps.
        let travel = w - h * 0.12
        let phase = CGFloat(frame % 120) / 119
        ctx.setFillColor(rgb(0.25, 0.55, 1))
        ctx.fill(CGRect(x: travel * phase, y: h * 0.84, width: h * 0.12, height: h * 0.12))

        let clock = DateFormatter.localizedString(from: Date(), dateStyle: .none, timeStyle: .medium)
        text(ctx, clock, size: h * 0.2, x: w / 2, y: h * 0.5, centered: true)
        text(ctx, headline, size: h * 0.05, x: w / 2, y: h * 0.3, centered: true)
        text(ctx, "\(width)x\(height)  frame \(frame)  -- touch the screen", size: h * 0.04, x: w / 2, y: h * 0.72, centered: true)

        lock.lock()
        let now = Date()
        touches.removeAll { now.timeIntervalSince($0.at) > 3 }
        let dots = touches
        lock.unlock()
        for t in dots {
            let age = CGFloat(now.timeIntervalSince(t.at) / 3)
            let r = h * (t.down ? 0.05 : 0.03)
            ctx.setFillColor(CGColor(red: 1, green: 0.3, blue: 0.2, alpha: 1 - age))
            ctx.fillEllipse(in: CGRect(x: t.x - r, y: t.y - r, width: r * 2, height: r * 2))
        }
        if let last = dots.last {
            text(ctx, "touch \(Int(last.x)),\(Int(last.y))", size: h * 0.04, x: 16, y: h * 0.78, centered: false)
        }
    }

    private func text(_ ctx: CGContext, _ string: String, size: CGFloat, x: CGFloat, y: CGFloat, centered: Bool) {
        let font = CTFontCreateWithName("Helvetica-Bold" as CFString, size, nil)
        let attrs: [NSAttributedString.Key: Any] = [
            NSAttributedString.Key(kCTFontAttributeName as String): font,
            NSAttributedString.Key(kCTForegroundColorAttributeName as String): rgb(1, 1, 1),
        ]
        let line = CTLineCreateWithAttributedString(NSAttributedString(string: string, attributes: attrs))
        let width = CTLineGetTypographicBounds(line, nil, nil, nil)
        ctx.saveGState()
        // Text draws y-up, so undo the flip locally around the baseline.
        ctx.translateBy(x: centered ? x - CGFloat(width) / 2 : x, y: y + size / 3)
        ctx.scaleBy(x: 1, y: -1)
        ctx.textPosition = .zero
        CTLineDraw(line, ctx)
        ctx.restoreGState()
    }

    private func rgb(_ r: CGFloat, _ g: CGFloat, _ b: CGFloat) -> CGColor { CGColor(red: r, green: g, blue: b, alpha: 1) }
}
