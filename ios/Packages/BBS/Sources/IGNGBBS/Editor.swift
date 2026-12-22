import ImageIO
import PhotosUI
import SwiftUI
import WebKit

/// Local composition probe. No remote content, cookies, navigation or persistent drafts.
struct Editor: View {
    @State private var photo: PhotosPickerItem?
    @State private var browser = LocalEditor.makeBrowser()
    @State private var failed = false

    var body: some View {
        LocalEditor(browser: browser)
            .navigationTitle("试写")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { PhotosPicker("插入图片", selection: $photo, matching: .images) }
            .task(id: photo) {
                guard let photo else { return }
                defer { self.photo = nil }
                do {
                    guard let data = try await photo.loadTransferable(type: Data.self),
                          let source = CGImageSourceCreateWithData(data as CFData, nil),
                          let image = CGImageSourceCreateThumbnailAtIndex(source, 0, [
                            kCGImageSourceCreateThumbnailFromImageAlways: true,
                            kCGImageSourceCreateThumbnailWithTransform: true,
                            kCGImageSourceThumbnailMaxPixelSize: 1280
                          ] as CFDictionary),
                          let jpeg = UIImage(cgImage: image).jpegData(compressionQuality: 0.8) else {
                        failed = true
                        return
                    }
                    try Task.checkCancellation()
                    _ = try await browser.callAsyncJavaScript(
                        "const img = new Image(); img.src = src; document.body.append(img);",
                        arguments: ["src": "data:image/jpeg;base64," + jpeg.base64EncodedString()],
                        in: nil, contentWorld: .defaultClient
                    )
                } catch { failed = !Task.isCancelled }
            }
            .alert("无法插入图片，请重试", isPresented: $failed) { Button("好") {} }
    }
}

private struct LocalEditor: UIViewRepresentable {
    let browser: WKWebView

    static func makeBrowser() -> WKWebView {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .nonPersistent()
        return WKWebView(frame: .zero, configuration: config)
    }

    func makeUIView(context: Context) -> WKWebView {
        browser.navigationDelegate = context.coordinator
        browser.loadHTMLString("""
            <!doctype html><meta name="viewport" content="width=device-width, initial-scale=1">
            <meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src data:; style-src 'unsafe-inline'">
            <style>:root {color-scheme:light dark} body {font: -apple-system-body; line-height:1.6;
            padding:16px; min-height:70vh} img {display:block;max-width:100%}</style>
            <body contenteditable="true" role="textbox" aria-label="帖子正文"></body>
            """, baseURL: nil)
        return browser
    }

    func updateUIView(_ uiView: WKWebView, context: Context) {}
    func makeCoordinator() -> Coordinator { Coordinator() }

    final class Coordinator: NSObject, WKNavigationDelegate {
        func webView(_ webView: WKWebView, decidePolicyFor navigationAction: WKNavigationAction,
                     decisionHandler: @escaping @MainActor (WKNavigationActionPolicy) -> Void) {
            decisionHandler(navigationAction.request.url?.absoluteString == "about:blank" ? .allow : .cancel)
        }
    }
}
