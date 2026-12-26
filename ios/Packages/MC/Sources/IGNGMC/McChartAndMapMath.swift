import CoreGraphics
import Foundation

// MARK: - Status Chart Scaling & Drag Index Math

public struct McChartDomain: Equatable, Sendable {
    public let minY: Double
    public let maxY: Double
    public var span: Double { max(0.0001, maxY - minY) }

    public init(minY: Double, maxY: Double) {
        self.minY = minY
        self.maxY = max(maxY, minY + 0.0001)
    }

    public func normalizedY(for value: Double) -> CGFloat {
        let ratio = (value - minY) / span
        return CGFloat(min(1, max(0, 1 - ratio)))
    }
}

public enum McChartMath {
    public static func computeDomain(
        values: [Double],
        referenceValue: Double? = nil,
        fixedMin: Double? = nil,
        fixedMax: Double? = nil
    ) -> McChartDomain {
        var all = values
        if let referenceValue { all.append(referenceValue) }
        guard let rawMin = all.min(), let rawMax = all.max() else {
            return McChartDomain(minY: fixedMin ?? 0, maxY: fixedMax ?? 20)
        }
        let spread = rawMax - rawMin
        let pad = spread > 0 ? spread * 0.14 : max(1.0, abs(rawMax) * 0.15)
        let lo = fixedMin ?? max(0, rawMin - pad)
        let hi = fixedMax ?? (rawMax + pad)
        return McChartDomain(minY: lo, maxY: max(hi, lo + 1))
    }

    /// Maps a drag horizontal position to a clamped sample index in `[0, count - 1]`.
    public static func selectedIndex(locationX: CGFloat, width: CGFloat, count: Int) -> Int? {
        guard count > 0, width > 0 else { return nil }
        if count == 1 { return 0 }
        let step = width / CGFloat(count - 1)
        guard step > 0 else { return 0 }
        let raw = Int((locationX / step).rounded())
        return min(count - 1, max(0, raw))
    }
}

// MARK: - WorldMap Viewport Clamping & Focal Zoom Math

public enum McMapViewportMath {
    public static func clampScale(_ scale: CGFloat, minScale: CGFloat = 1, maxScale: CGFloat = 6) -> CGFloat {
        min(maxScale, max(minScale, scale))
    }

    /// Clamps translation so content never leaves the visible viewport completely.
    public static func clampedOffset(
        _ offset: CGSize,
        scale: CGFloat,
        viewportSize: CGSize,
        imageSize: CGSize? = nil
    ) -> CGSize {
        guard scale > 1.01, viewportSize.width > 0, viewportSize.height > 0 else {
            return .zero
        }
        let image = imageSize ?? viewportSize
        guard image.width > 0, image.height > 0 else { return .zero }
        let fit = min(viewportSize.width / image.width, viewportSize.height / image.height)
        let maxX = max(0, (image.width * fit * scale - viewportSize.width) / 2)
        let maxY = max(0, (image.height * fit * scale - viewportSize.height) / 2)
        return CGSize(
            width: min(maxX, max(-maxX, offset.width)),
            height: min(maxY, max(-maxY, offset.height))
        )
    }

    /// Anchors pinch magnification around `anchor` (in viewport coordinates) relative to `viewportSize`.
    public static func anchoredZoom(
        currentZoom: CGFloat,
        currentOffset: CGSize,
        pinchScale: CGFloat,
        anchor: CGPoint,
        viewportSize: CGSize,
        imageSize: CGSize? = nil,
        minScale: CGFloat = 1,
        maxScale: CGFloat = 6
    ) -> (zoom: CGFloat, offset: CGSize) {
        let nextZoom = clampScale(currentZoom * pinchScale, minScale: minScale, maxScale: maxScale)
        guard currentZoom > 0, nextZoom > 1.01 else {
            return (nextZoom, .zero)
        }
        let ratio = nextZoom / currentZoom
        let centerX = viewportSize.width / 2
        let centerY = viewportSize.height / 2
        let deltaFromCenterX = anchor.x - centerX
        let deltaFromCenterY = anchor.y - centerY

        let nextOffset = CGSize(
            width: (currentOffset.width - deltaFromCenterX) * ratio + deltaFromCenterX,
            height: (currentOffset.height - deltaFromCenterY) * ratio + deltaFromCenterY
        )
        return (nextZoom, clampedOffset(nextOffset, scale: nextZoom, viewportSize: viewportSize, imageSize: imageSize))
    }
}
