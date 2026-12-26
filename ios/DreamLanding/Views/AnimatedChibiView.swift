import SwiftUI
import UIKit
import ImageIO

final class APNGFrameCache {
    static let shared = APNGFrameCache()
    private var cache: [String: (images: [UIImage], duration: TimeInterval)] = [:]

    func load(named name: String) -> (images: [UIImage], duration: TimeInterval)? {
        if let cached = cache[name] { return cached }
        guard let url = Bundle.main.url(forResource: name, withExtension: "png", subdirectory: "Animations")
                ?? Bundle.main.url(forResource: name, withExtension: "png"),
              let source = CGImageSourceCreateWithURL(url as CFURL, nil) else {
            return nil
        }
        let count = CGImageSourceGetCount(source)
        guard count > 0 else { return nil }

        var images: [UIImage] = []
        var totalDuration: TimeInterval = 0

        for i in 0..<count {
            guard let cgImage = CGImageSourceCreateImageAtIndex(source, i, nil) else { continue }
            images.append(UIImage(cgImage: cgImage))

            var frameDuration: TimeInterval = 0.083
            if let props = CGImageSourceCopyPropertiesAtIndex(source, i, nil) as? [CFString: Any],
               let pngDict = props[kCGImagePropertyPNGDictionary] as? [CFString: Any] {
                if let unclamped = pngDict[kCGImagePropertyAPNGUnclampedDelayTime] as? Double, unclamped > 0 {
                    frameDuration = unclamped
                } else if let delay = pngDict[kCGImagePropertyAPNGDelayTime] as? Double, delay > 0 {
                    frameDuration = delay
                }
            }
            totalDuration += max(frameDuration, 0.02)
        }

        guard !images.isEmpty else { return nil }
        let entry = (images: images, duration: totalDuration > 0 ? totalDuration : Double(images.count) * 0.083)
        cache[name] = entry
        return entry
    }
}

struct AnimatedChibiView: UIViewRepresentable {
    let name: String

    func makeUIView(context: Context) -> UIView {
        let container = UIView()
        container.backgroundColor = .clear
        container.clipsToBounds = false

        let imageView = UIImageView()
        imageView.translatesAutoresizingMaskIntoConstraints = false
        imageView.contentMode = .scaleAspectFit
        imageView.backgroundColor = .clear
        imageView.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        imageView.setContentCompressionResistancePriority(.defaultLow, for: .vertical)
        imageView.tag = 1001

        container.addSubview(imageView)
        NSLayoutConstraint.activate([
            imageView.leadingAnchor.constraint(equalTo: container.leadingAnchor),
            imageView.trailingAnchor.constraint(equalTo: container.trailingAnchor),
            imageView.topAnchor.constraint(equalTo: container.topAnchor),
            imageView.bottomAnchor.constraint(equalTo: container.bottomAnchor)
        ])

        updateImageView(imageView, name: name)
        return container
    }

    func updateUIView(_ uiView: UIView, context: Context) {
        guard let imageView = uiView.viewWithTag(1001) as? UIImageView else { return }
        if uiView.accessibilityIdentifier != name {
            uiView.accessibilityIdentifier = name
            updateImageView(imageView, name: name)
        }
    }

    private func updateImageView(_ imageView: UIImageView, name: String) {
        imageView.stopAnimating()
        if let animated = APNGFrameCache.shared.load(named: name) {
            imageView.animationImages = animated.images
            imageView.animationDuration = animated.duration
            imageView.animationRepeatCount = 0
            imageView.image = animated.images.first
            imageView.startAnimating()
        } else {
            imageView.animationImages = nil
            imageView.image = UIImage(named: name)
        }
    }
}
