import AVFoundation
import SwiftUI
import VisionKit

/// Only the first QR payload is consumed. The scanner never opens URLs or retains photographs.
struct SeatScanner: View {
    @Environment(\.dismiss) private var dismiss
    @State private var authorized = false
    @State private var unavailable = false
    let scanned: (SeatCode?) -> Void
    var body: some View {
        NavigationStack {
            Group {
                if unavailable {
                    VStack(spacing: 18) {
                        Image(systemName: "qrcode.viewfinder").font(.largeTitle)
                        Text("当前无法使用相机，请在地图中输入座位号。")
                        Button("返回地图") { dismiss() }
                    }.padding(22)
                } else if authorized {
                    Camera { text in
                        scanned(SeatCode(text))
                        dismiss()
                    } failed: {
                        unavailable = true
                    }
                } else {
                    ProgressView()
                }
            }.navigationTitle("扫码选座").navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .cancellationAction) { Button("取消") { dismiss() } } }
        }.task {
            guard DataScannerViewController.isSupported,
                await AVCaptureDevice.requestAccess(for: .video),
                DataScannerViewController.isAvailable
            else {
                unavailable = true
                return
            }
            authorized = true
        }
    }

    private struct Camera: UIViewControllerRepresentable {
        let receive: (String) -> Void
        let failed: () -> Void
        final class Coordinator: NSObject, DataScannerViewControllerDelegate {
            let parent: Camera
            var consumed = false
            init(_ parent: Camera) { self.parent = parent }
            func dataScanner(
                _ dataScanner: DataScannerViewController, didAdd added: [RecognizedItem],
                allItems: [RecognizedItem]
            ) {
                guard !consumed else { return }
                for case .barcode(let item) in added {
                    guard let text = item.payloadStringValue else { continue }
                    consumed = true
                    dataScanner.stopScanning()
                    parent.receive(text)
                    return
                }
            }
            func dataScanner(
                _ scanner: DataScannerViewController,
                becameUnavailableWithError error: DataScannerViewController.ScanningUnavailable
            ) {
                parent.failed()
            }
        }
        func makeCoordinator() -> Coordinator { Coordinator(self) }
        func makeUIViewController(context: Context) -> DataScannerViewController {
            let scanner = DataScannerViewController(
                recognizedDataTypes: [.barcode(symbologies: [.qr])],
                recognizesMultipleItems: false, isHighlightingEnabled: true)
            scanner.delegate = context.coordinator
            Task { @MainActor [weak scanner] in
                guard let scanner, scanner.delegate != nil else { return }
                do { try scanner.startScanning() } catch { failed() }
            }
            return scanner
        }
        func updateUIViewController(_ scanner: DataScannerViewController, context: Context) {}
        static func dismantleUIViewController(_ scanner: DataScannerViewController, coordinator: Coordinator) {
            scanner.delegate = nil
            scanner.stopScanning()
        }
    }
}
