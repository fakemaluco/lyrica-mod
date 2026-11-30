import AudioToolbox
import CoreGraphics
import CoreMedia
import Darwin
import Foundation
import ScreenCaptureKit

private func report(_ message: String) {
    FileHandle.standardError.write(Data(("Lyrica macOS: " + message + "\n").utf8))
}

private func status(_ stage: String) {
    let message = "{\"type\":\"rhythm_capture_status\",\"stage\":\"\(stage)\"}\n"
    FileHandle.standardOutput.write(Data(message.utf8))
}

// A Hann window gives a steadier low-frequency estimate than the short visual meter.
private final class BandMeter {
    private static let size = 2048
    private static let edges: [Double] = [20, 180, 630, 2500, 8000]
    private let window = (0..<BandMeter.size).map { 0.5 - 0.5 * cos(2 * .pi * Double($0) / Double(BandMeter.size)) }
    private let cosine = (0..<(BandMeter.size / 2)).map { cos(-2 * .pi * Double($0) / Double(BandMeter.size)) }
    private let sine = (0..<(BandMeter.size / 2)).map { sin(-2 * .pi * Double($0) / Double(BandMeter.size)) }
    private let reversed = (0..<BandMeter.size).map { value -> Int in
        var bits = value
        var result = 0
        for _ in 0..<11 {
            result = (result << 1) | (bits & 1)
            bits >>= 1
        }
        return result
    }
    private var ring = [Double](repeating: 0, count: BandMeter.size)
    private var real = [Double](repeating: 0, count: BandMeter.size)
    private var imaginary = [Double](repeating: 0, count: BandMeter.size)
    private var written = 0
    private var untilSample = BandMeter.size
    private var sampleRate: Double = 0

    func accept(_ value: Double, rate: Double, endTime: Double) {
        let size = Self.size
        if rate != sampleRate {
            sampleRate = rate
            written = 0
            untilSample = size
        }
        ring[written] = value.isFinite ? value : 0
        written = (written + 1) & (size - 1)
        untilSample -= 1
        guard untilSample == 0 else { return }
        untilSample = max(1, Int(rate * 0.025))

        let levels = measure(rate: rate)
        let hostTime = CMTimeGetSeconds(CMClockGetTime(CMClockGetHostTimeClock()))
        let age = hostTime - (endTime - Double(size / 2) / rate)
        guard age.isFinite, age >= -0.02, age <= 0.45 else { return }
        let ageNanos = Int(max(0, age) * 1_000_000_000)
        let bands = levels.map { String($0) }.joined(separator: ",")
        let message = "{\"type\":\"rhythm_audio_levels\",\"levels\":[\(bands)],\"capturedAgeNanos\":\(ageNanos)}\n"
        FileHandle.standardOutput.write(Data(message.utf8))
    }

    private func measure(rate: Double) -> [Int] {
        let size = Self.size
        for index in 0..<size {
            real[reversed[index]] = ring[(written + index) & (size - 1)] * window[index]
            imaginary[index] = 0
        }
        var length = 2
        while length <= size {
            let half = length / 2
            let stride = size / length
            for start in Swift.stride(from: 0, to: size, by: length) {
                for bin in 0..<half {
                    let a = start + bin
                    let b = a + half
                    let phase = bin * stride
                    let re = real[b] * cosine[phase] - imaginary[b] * sine[phase]
                    let im = real[b] * sine[phase] + imaginary[b] * cosine[phase]
                    real[b] = real[a] - re
                    imaginary[b] = imaginary[a] - im
                    real[a] += re
                    imaginary[a] += im
                }
            }
            length *= 2
        }
        let edges = Self.edges + [rate / 2]
        return (0..<5).map { band in
            let first = max(1, min(size / 2, Int(ceil(edges[band] * Double(size) / rate))))
            let end = max(first, min(size / 2, Int(ceil(edges[band + 1] * Double(size) / rate))))
            var power = 0.0
            for bin in first..<end {
                power += real[bin] * real[bin] + imaginary[bin] * imaginary[bin]
            }
            let rms = sqrt(2 * power / 0.375) / Double(size)
            let decibels = 20 * log10(max(rms, 1e-12))
            return Int((min(1, max(0, (decibels + 54) / 44)) * 10_000).rounded())
        }
    }
}

@available(macOS 13.0, *)
private final class MusicOutput: NSObject, SCStreamOutput, SCStreamDelegate {
    private let meter = BandMeter()
    private var callbacks = 0
    private var framesRead = 0
    private var peak = 0.0

    func health() -> String {
        defer { callbacks = 0; framesRead = 0; peak = 0 }
        if callbacks == 0 { return "no_buffers" }
        if framesRead == 0 { return "format" }
        return peak < 0.0001 ? "silence" : "receiving"
    }

    private func consume(_ sample: Double, rate: Double, time: Double) {
        if sample.isFinite { peak = max(peak, abs(sample)) }
        framesRead += 1
        meter.accept(sample, rate: rate, endTime: time)
    }

    func stream(_ stream: SCStream, didOutputSampleBuffer buffer: CMSampleBuffer, of type: SCStreamOutputType) {
        guard type == .audio else { return }
        callbacks += 1
        guard CMSampleBufferIsValid(buffer), CMSampleBufferDataIsReady(buffer),
              let format = CMSampleBufferGetFormatDescription(buffer),
              let audio = CMAudioFormatDescriptionGetStreamBasicDescription(format)?.pointee,
              audio.mFormatID == kAudioFormatLinearPCM,
              audio.mSampleRate >= 8_000, audio.mSampleRate <= 192_000 else { return }
        let float32 = audio.mFormatFlags & kAudioFormatFlagIsFloat != 0 && audio.mBitsPerChannel == 32
        let signed16 = audio.mFormatFlags & kAudioFormatFlagIsSignedInteger != 0 && audio.mBitsPerChannel == 16
        guard float32 || signed16 else { return }
        let frames = CMSampleBufferGetNumSamples(buffer)
        let rate = audio.mSampleRate
        let pts = CMSampleBufferGetPresentationTimeStamp(buffer)
        let hostClock = CMClockGetHostTimeClock()
        let hostPTS = stream.synchronizationClock.map { CMSyncConvertTime(pts, from: $0, to: hostClock) } ?? pts
        guard frames > 0 else { return }
        let hostNow = CMTimeGetSeconds(CMClockGetTime(hostClock))
        let duration = Double(frames) / rate
        let captureStart = CMTimeGetSeconds(hostPTS)
        let packetAge = hostNow - captureStart - duration
        // Some endpoint/OS combinations never publish comparable PTS values. Keep their
        // input usable by locating the packet on the local clock using its own frame count.
        let timestamp = packetAge.isFinite && packetAge >= -0.01 && packetAge < 0.35
            ? captureStart : hostNow - duration

        try? buffer.withAudioBufferList { buffers, _ in
            // ScreenCaptureKit is configured for mono. A stereo buffer is still safe to read
            // if macOS delivers one, using the first channel with its native frame stride.
            guard let first = buffers.first, let data = first.mData else { return }
            let stride = max(1, Int(first.mNumberChannels))
            let bytes = float32 ? MemoryLayout<Float>.size : MemoryLayout<Int16>.size
            let count = min(frames, Int(first.mDataByteSize) / (stride * bytes))
            if float32 {
                let samples = data.assumingMemoryBound(to: Float.self)
                for frame in 0..<count {
                    consume(Double(samples[frame * stride]), rate: rate, time: timestamp + Double(frame + 1) / rate)
                }
            } else {
                let samples = data.assumingMemoryBound(to: Int16.self)
                for frame in 0..<count {
                    consume(Double(samples[frame * stride]) / 32_768, rate: rate, time: timestamp + Double(frame + 1) / rate)
                }
            }
        }
    }

    func stream(_ stream: SCStream, didStopWithError error: Error) {
        status("stream_error")
        report(error.localizedDescription)
        exit(1)
    }
}

@main
struct LyricaMacRhythm {
    static func main() async {
        guard #available(macOS 13.0, *), CommandLine.arguments.count == 2 else { exit(1) }
        let bundle = CommandLine.arguments[1]
        guard bundle == "com.spotify.client" || bundle == "com.apple.Music" else { exit(1) }
        do {
            status("opening")
            let content = try await SCShareableContent.excludingDesktopWindows(false, onScreenWindowsOnly: false)
            let apps = content.applications.filter { $0.bundleIdentifier == bundle }
            let window = content.windows.first { $0.isOnScreen && $0.owningApplication?.bundleIdentifier == bundle }
            let playerDisplay = window.flatMap { item in content.displays.first { $0.frame.intersects(item.frame) } }
            guard !apps.isEmpty, let display = playerDisplay ?? content.displays.first(where: { $0.displayID == CGMainDisplayID() })
                    ?? content.displays.first else {
                status("player_missing")
                report("Abra o app de música e mantenha uma tela conectada.")
                exit(1)
            }
            let filter = SCContentFilter(display: display, including: apps, exceptingWindows: [])
            let config = SCStreamConfiguration()
            config.capturesAudio = true
            config.excludesCurrentProcessAudio = true
            config.sampleRate = 48_000
            config.channelCount = 1
            config.width = 64
            config.height = 64
            config.minimumFrameInterval = CMTime(value: 1, timescale: 1)
            config.showsCursor = false

            let output = MusicOutput()
            let stream = SCStream(filter: filter, configuration: config, delegate: output)
            let queue = DispatchQueue(label: "dev.lyrica.macos.rhythm", qos: .userInitiated)
            try stream.addStreamOutput(output, type: .audio, sampleHandlerQueue: queue)
            try await stream.startCapture()
            defer { withExtendedLifetime((stream, output)) {} }
            status("waiting_buffers")
            var previous = ""
            while true {
                try await Task.sleep(nanoseconds: 2_000_000_000)
                let health = queue.sync { output.health() }
                if health != previous {
                    status(health)
                    previous = health
                }
            }
        } catch {
            let errorDetails = error as NSError
            if errorDetails.domain == SCStreamError.errorDomain && errorDetails.code == SCStreamError.Code.userDeclined.rawValue {
                status("permission")
                _ = CGRequestScreenCaptureAccess()
            } else {
                status("stream_error")
            }
            report("\(errorDetails.domain) \(errorDetails.code): \(errorDetails.localizedDescription)")
            exit(1)
        }
    }
}
