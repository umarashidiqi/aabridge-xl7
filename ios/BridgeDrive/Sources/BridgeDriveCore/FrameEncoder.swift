import CoreMedia
import Foundation
import VideoToolbox

/// H.264 encoder whose output is Annex-B NAL units, which is what the head unit's mirror data
/// channel carries. Port of video/CarVideoEncoder.kt on VideoToolbox: Baseline profile, real-time,
/// no B-frames, a keyframe every 2 s.
public final class FrameEncoder: @unchecked Sendable {
    public let width: Int
    public let height: Int
    private let fps: Int
    private let log = Logger("encoder")
    /// Called on a VideoToolbox thread.
    private let onFrame: (_ data: Data, _ isConfig: Bool, _ isKey: Bool) -> Void

    private var session: VTCompressionSession?
    private let lock = NSLock()
    private var forceKey = true
    private var lastConfig: Data?
    private var frameIndex: Int64 = 0

    public init?(width: Int, height: Int, fps: Int, bitRate: Int,
                 onFrame: @escaping (_ data: Data, _ isConfig: Bool, _ isKey: Bool) -> Void) {
        self.width = width
        self.height = height
        self.fps = fps
        self.onFrame = onFrame

        var created: VTCompressionSession?
        let status = VTCompressionSessionCreate(
            allocator: nil, width: Int32(width), height: Int32(height), codecType: kCMVideoCodecType_H264,
            encoderSpecification: nil, imageBufferAttributes: nil, compressedDataAllocator: nil,
            outputCallback: nil, refcon: nil, compressionSessionOut: &created)
        guard status == noErr, let created else {
            Logger("encoder")("VTCompressionSessionCreate failed: \(status)")
            return nil
        }
        session = created
        let props: [CFString: Any] = [
            kVTCompressionPropertyKey_RealTime: true,
            kVTCompressionPropertyKey_ProfileLevel: kVTProfileLevel_H264_Baseline_AutoLevel,
            kVTCompressionPropertyKey_AllowFrameReordering: false,
            kVTCompressionPropertyKey_AverageBitRate: bitRate,
            // Bytes per second, so a burst can't swamp the car's Wi-Fi or its decoder.
            kVTCompressionPropertyKey_DataRateLimits: [bitRate * 3 / 2 / 8, 1] as CFArray,
            kVTCompressionPropertyKey_ExpectedFrameRate: fps,
            kVTCompressionPropertyKey_MaxKeyFrameInterval: fps * 2,
            kVTCompressionPropertyKey_MaxKeyFrameIntervalDuration: 2,
        ]
        for (key, value) in props {
            let s = VTSessionSetProperty(created, key: key, value: value as CFTypeRef)
            if s != noErr { log("property \(key) not accepted: \(s)") }
        }
        VTCompressionSessionPrepareToEncodeFrames(created)
        log("H.264 \(width)x\(height) \(fps) fps \(bitRate / 1000) kbps")
    }

    public func requestKeyFrame() {
        lock.lock(); forceKey = true; lock.unlock()
    }

    public func encode(_ pixelBuffer: CVPixelBuffer) {
        guard let session else { return }
        lock.lock()
        let key = forceKey
        forceKey = false
        let pts = CMTime(value: frameIndex, timescale: CMTimeScale(fps))
        frameIndex += 1
        lock.unlock()
        let options = key ? [kVTEncodeFrameOptionKey_ForceKeyFrame: true] as CFDictionary : nil
        let status = VTCompressionSessionEncodeFrame(
            session, imageBuffer: pixelBuffer, presentationTimeStamp: pts, duration: .invalid,
            frameProperties: options, infoFlagsOut: nil
        ) { [weak self] status, _, sample in
            guard let self else { return }
            guard status == noErr, let sample else {
                self.log("encode failed: \(status)")
                return
            }
            self.emit(sample)
        }
        if status != noErr {
            // Usually kVTInvalidSessionErr after the app went to the background on iOS.
            log("EncodeFrame rejected: \(status)")
            if key { requestKeyFrame() }
        }
    }

    public func invalidate() {
        guard let session else { return }
        VTCompressionSessionCompleteFrames(session, untilPresentationTimeStamp: .invalid)
        VTCompressionSessionInvalidate(session)
        self.session = nil
    }

    deinit { invalidate() }

    private func emit(_ sample: CMSampleBuffer) {
        let isKey = Self.isKeyFrame(sample)
        if isKey, let format = CMSampleBufferGetFormatDescription(sample), let config = Self.parameterSets(format) {
            lock.lock()
            let changed = config != lastConfig
            lastConfig = config
            lock.unlock()
            if changed { onFrame(config, true, false) }
        }
        guard let block = CMSampleBufferGetDataBuffer(sample), let annexB = Self.annexB(block) else { return }
        onFrame(annexB, false, isKey)
    }

    static func isKeyFrame(_ sample: CMSampleBuffer) -> Bool {
        guard let attachments = CMSampleBufferGetSampleAttachmentsArray(sample, createIfNecessary: false) as? [[CFString: Any]],
              let first = attachments.first else { return true }
        return !(first[kCMSampleAttachmentKey_NotSync] as? Bool ?? false)
    }

    static let startCode = Data([0, 0, 0, 1])

    /// SPS and PPS, each behind a start code: what the car's decoder needs before the first frame.
    static func parameterSets(_ format: CMFormatDescription) -> Data? {
        var count = 0
        guard CMVideoFormatDescriptionGetH264ParameterSetAtIndex(
            format, parameterSetIndex: 0, parameterSetPointerOut: nil, parameterSetSizeOut: nil,
            parameterSetCountOut: &count, nalUnitHeaderLengthOut: nil) == noErr else { return nil }
        var out = Data()
        for i in 0..<count {
            var pointer: UnsafePointer<UInt8>?
            var size = 0
            guard CMVideoFormatDescriptionGetH264ParameterSetAtIndex(
                format, parameterSetIndex: i, parameterSetPointerOut: &pointer, parameterSetSizeOut: &size,
                parameterSetCountOut: nil, nalUnitHeaderLengthOut: nil) == noErr, let pointer else { return nil }
            out.append(startCode)
            out.append(pointer, count: size)
        }
        return out
    }

    /// VideoToolbox writes AVCC (4-byte big-endian lengths); the car wants start codes.
    static func annexB(_ block: CMBlockBuffer) -> Data? {
        var length = 0
        var pointer: UnsafeMutablePointer<CChar>?
        guard CMBlockBufferGetDataPointer(block, atOffset: 0, lengthAtOffsetOut: nil, totalLengthOut: &length,
                                          dataPointerOut: &pointer) == noErr, let pointer else { return nil }
        return avccToAnnexB(Data(bytes: pointer, count: length))
    }

    static func avccToAnnexB(_ avcc: Data) -> Data? {
        var out = Data(capacity: avcc.count + 16)
        var offset = 0
        while offset + 4 <= avcc.count {
            let n = Int(avcc.u8(at: offset)) << 24 | Int(avcc.u8(at: offset + 1)) << 16 |
                Int(avcc.u8(at: offset + 2)) << 8 | Int(avcc.u8(at: offset + 3))
            offset += 4
            guard n > 0, offset + n <= avcc.count else { return nil }
            out.append(startCode)
            out.append(avcc.sub(offset, n))
            offset += n
        }
        return out
    }
}
