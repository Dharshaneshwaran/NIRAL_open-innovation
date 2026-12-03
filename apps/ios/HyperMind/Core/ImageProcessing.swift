import UIKit

enum ImageProcessing {
    static func optimizedJPEG(_ data: Data, maximumDimension: CGFloat = 2048) throws -> Data {
        guard let image = UIImage(data: data) else {
            throw APIError(message: "The selected image could not be decoded.")
        }
        let longestSide = max(image.size.width, image.size.height)
        let scale = min(1, maximumDimension / max(longestSide, 1))
        let size = CGSize(width: image.size.width * scale, height: image.size.height * scale)
        let renderer = UIGraphicsImageRenderer(size: size)
        return renderer.jpegData(withCompressionQuality: 0.82) { _ in
            image.draw(in: CGRect(origin: .zero, size: size))
        }
    }
}
