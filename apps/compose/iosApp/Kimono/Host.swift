import AuthenticationServices
import AVFoundation
import CoreLocation
import CryptoKit
import FileProvider
import PhotosUI
import QuickLook
import UniformTypeIdentifiers
import UserNotifications
import Security
import Shared
import UIKit

/// What the shared app needs from iOS: the Keychain, the sign-in sheet, the photo picker.
final class Host: NSObject, IosHost, @unchecked Sendable {
    static let shared = Host()

    // MARK: Keychain

    /// Shared with the Files app extension, so one sign-in serves both.
    private let group = Bundle.main.object(forInfoDictionaryKey: "KimonoKeychainGroup") as? String

    private func query(_ key: String, grouped: Bool) -> [String: Any] {
        var q: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: "app.kimono", kSecAttrAccount as String: key]
        if grouped, let group, !group.hasPrefix("$(") { q[kSecAttrAccessGroup as String] = group }
        return q
    }

    /// What Kimono Photos or Kimono Watch left in the shared group when it last opened: "version\nbuild".
    func installedApp(bundleId: String) -> String? {
        guard let group, !group.hasPrefix("$(") else { return nil }
        let q: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: "app.kimono.installed", kSecAttrAccount as String: bundleId,
            kSecAttrAccessGroup as String: group, kSecReturnData as String: true, kSecMatchLimit as String: kSecMatchLimitOne,
        ]
        var out: AnyObject?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let data = out as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    func readKept(key: String) -> String? {
        for grouped in [true, false] {
            var q = query(key, grouped: grouped)
            q[kSecReturnData as String] = true
            q[kSecMatchLimit as String] = kSecMatchLimitOne
            var out: AnyObject?
            let status = SecItemCopyMatching(q as CFDictionary, &out)
            if status == errSecSuccess, let data = out as? Data { return String(data: data, encoding: .utf8) }
            if status != errSecMissingEntitlement { return nil }
        }
        return nil
    }

    func keep(key: String, value: String?) {
        defer { if key == "kimono.refresh" { Host.showInFiles(value != nil) } }
        for grouped in [true, false] {
            let q = query(key, grouped: grouped)
            let deleted = SecItemDelete(q as CFDictionary)
            if deleted == errSecMissingEntitlement { continue }
            guard let value else { return }
            var add = q
            add[kSecValueData as String] = Data(value.utf8)
            add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
            if SecItemAdd(add as CFDictionary, nil) != errSecMissingEntitlement { return }
        }
    }

    func randomBytes(count: Int32) -> Data {
        var bytes = [UInt8](repeating: 0, count: Int(count))
        _ = SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes)
        return Data(bytes)
    }

    func sha256(data: Data) -> Data { Data(SHA256.hash(data: data)) }

    // MARK: Links and files

    func openUrl(url: String) {
        guard let target = URL(string: url) else { return }
        DispatchQueue.main.async { UIApplication.shared.open(target) }
    }

    func cacheDir() -> String {
        FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].path
    }

    private var previewing: URL?

    func openFile(path: String) {
        DispatchQueue.main.async {
            self.previewing = URL(fileURLWithPath: path)
            let preview = QLPreviewController()
            preview.dataSource = self
            Host.top()?.present(preview, animated: true)
        }
    }

    func saveFile(path: String) {
        DispatchQueue.main.async {
            guard let top = Host.top() else { return }
            let sheet = UIActivityViewController(activityItems: [URL(fileURLWithPath: path)], applicationActivities: nil)
            /* On iPad, a popover from the middle of the screen, as share(text:) explains. */
            if let popover = sheet.popoverPresentationController {
                popover.sourceView = top.view
                popover.sourceRect = CGRect(x: top.view.bounds.midX, y: top.view.bounds.midY, width: 0, height: 0)
                popover.permittedArrowDirections = []
            }
            top.present(sheet, animated: true)
        }
    }

    func appBuild() -> Int64 { Int64(Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "") ?? 0 }

    /// Drive switched on or off on the server: Kimono joins or leaves the Files app to match.
    func driveAvailable(on: Bool) {
        guard Host.driveOn != on else { return }
        UserDefaults.standard.set(on, forKey: "kimono.driveOn")
        Host.showInFiles(readKept(key: "kimono.refresh") != nil)
    }

    static var driveOn: Bool { UserDefaults.standard.object(forKey: "kimono.driveOn") as? Bool ?? true }

    func share(text: String) {
        DispatchQueue.main.async {
            guard let top = Host.top() else { return }
            let sheet = UIActivityViewController(activityItems: [URL(string: text) ?? text], applicationActivities: nil)
            /*
             * On iPad the share sheet is a popover, and UIKit throws if it has nowhere to point.
             * Compose draws everything in one view, so there's no button to anchor to: it rises
             * from the middle of the screen with no arrow. On iPhone this is ignored.
             */
            if let popover = sheet.popoverPresentationController {
                popover.sourceView = top.view
                popover.sourceRect = CGRect(x: top.view.bounds.midX, y: top.view.bounds.midY, width: 0, height: 0)
                popover.permittedArrowDirections = []
            }
            top.present(sheet, animated: true)
        }
    }

    func pickFiles(done: @escaping ([IosPickedFile]) -> Void) {
        DispatchQueue.main.async { Attach.shared.files(done) }
    }

    func pickMedia(done: @escaping ([IosPickedFile]) -> Void) {
        DispatchQueue.main.async { Attach.shared.photos(done) }
    }

    func hasCamera() -> Bool { UIImagePickerController.isSourceTypeAvailable(.camera) }

    func takePhoto(done: @escaping ([IosPickedFile]) -> Void) {
        DispatchQueue.main.async { Attach.shared.camera(done) }
    }

    func pasteboardHasFiles() -> Bool { Attach.pasteboardHasFiles() }

    func pastedFiles(done: @escaping ([IosPickedFile]) -> Void) {
        DispatchQueue.main.async { Attach.shared.pasted(done) }
    }

    func readFile(path: String, offset: Int64, max: Int32) -> Data {
        guard let handle = FileHandle(forReadingAtPath: path) else { return Data() }
        defer { try? handle.close() }
        try? handle.seek(toOffset: UInt64(offset))
        return (try? handle.read(upToCount: Int(max))) ?? Data()
    }

    // MARK: Background uploads

    func startUpload(name: String, path: String, size: Int64, folderId: String) {
        BackgroundUploader.shared.start(name: name, path: path, size: size, folderId: folderId)
    }

    func dismissUpload(id: String) { BackgroundUploader.shared.dismiss(id) }

    func retryUpload(id: String) { BackgroundUploader.shared.retry(id) }

    func thumbnail(id: String, contentVersion: Int64, name: String, mime: String?, size: Int64, pixels: Int64, done: @escaping (String?) -> Void) {
        Task {
            let made = try? await Thumbnails.shared.make(id: id, contentVersion: Int(contentVersion), name: name, mime: mime, size: size, pixels: Int(pixels))
            await MainActor.run { done(made?.path) }
        }
    }

    func videoFrame(path: String, pixels: Int64, done: @escaping (IosVideoFrame?) -> Void) {
        Task {
            let asset = AVURLAsset(url: URL(fileURLWithPath: path))
            let generator = AVAssetImageGenerator(asset: asset)
            generator.appliesPreferredTrackTransform = true
            generator.maximumSize = CGSize(width: Int(pixels), height: Int(pixels))
            generator.requestedTimeToleranceAfter = CMTime(seconds: 1, preferredTimescale: 600)
            /* Half a second in: the very first frame is often black. */
            let image = try? await generator.image(at: CMTime(seconds: 0.5, preferredTimescale: 600)).image
            let length = (try? await asset.load(.duration)).map(CMTimeGetSeconds) ?? 0
            var made: IosVideoFrame?
            if let image, let jpeg = UIImage(cgImage: image).jpegData(compressionQuality: 0.82) {
                let out = URL(fileURLWithPath: path).deletingPathExtension().appendingPathExtension("frame.jpg")
                if (try? jpeg.write(to: out, options: .atomic)) != nil {
                    made = IosVideoFrame(path: out.path, seconds: length.isFinite ? length : 0)
                }
            }
            await MainActor.run { done(made) }
        }
    }

    func observeUploads(callback: @escaping ([IosUploadStatus]) -> Void) { BackgroundUploader.shared.observe(callback) }

    // MARK: Files app

    private static let domain: NSFileProviderDomain = {
        let domain = NSFileProviderDomain(identifier: NSFileProviderDomainIdentifier("kimono"), displayName: "Kimono")
        #if DEBUG
        /* Test builds skip the Files app's own switch; people turn Kimono on there once. */
        domain.testingModes = [.alwaysEnabled]
        #endif
        return domain
    }()

    /// Kimono appears in the Files app while signed in, and leaves it (with its copies) on signing out.
    static func showInFiles(_ signedIn: Bool) {
        if signedIn && driveOn {
            NSFileProviderManager.add(domain) { error in
                if let error { NSLog("Kimono couldn't join the Files app: \(error.localizedDescription)") }
                NSFileProviderManager(for: domain)?.signalEnumerator(for: .workingSet) { _ in }
            }
        } else {
            NSFileProviderManager.remove(domain) { _ in }
        }
    }

    /// Whenever the app comes to the front: the Files app looks for changes now, rather than whenever it next would.
    func cameForward() {
        BackgroundUploader.shared.resume()
        guard readKept(key: "kimono.refresh") != nil else { return }
        NSFileProviderManager(for: Host.domain)?.signalEnumerator(for: .workingSet) { error in
            if let error { NSLog("Kimono couldn't nudge the Files app: \(error.localizedDescription)") }
        }
    }

    /// On launch: still signed in means still in the Files app, and worth a fresh look for changes.
    func launched() {
        guard readKept(key: "kimono.refresh") != nil else { return }
        #if DEBUG
        /* A test build re-adds Kimono so the testing switch takes effect on a domain added before it
           (or, launched with -freshFilesDomain, so the Files app picks up a new icon). */
        NSFileProviderManager.getDomainsWithCompletionHandler { domains, _ in
            let fresh = ProcessInfo.processInfo.arguments.contains("-freshFilesDomain")
            if fresh || domains.contains(where: { $0.identifier == Host.domain.identifier && !$0.userEnabled }) {
                NSFileProviderManager.remove(Host.domain) { _ in Host.showInFiles(true) }
            } else {
                Host.showInFiles(true)
            }
        }
        #else
        Host.showInFiles(true)
        #endif
    }

    // MARK: Sign-in

    private var signIn: ASWebAuthenticationSession?

    func openSignIn(url: String, redirect: String, done: @escaping (String?) -> Void) {
        DispatchQueue.main.async {
            guard let address = URL(string: url), let scheme = URL(string: redirect)?.scheme else { return done(nil) }
            let session = ASWebAuthenticationSession(url: address, callbackURLScheme: scheme) { [weak self] returned, _ in
                self?.signIn = nil
                done(returned?.absoluteString)
            }
            session.presentationContextProvider = self
            /* Its own cookie jar: no "wants to use … to sign in" prompt, and the Portal asks for the password anyway. */
            session.prefersEphemeralWebBrowserSession = true
            self.signIn = session
            if !session.start() { self.signIn = nil; done(nil) }
        }
    }

    // MARK: Speaking a message

    private var recorder: AVAudioRecorder?

    func startRecording(done: @escaping (String?) -> Void) {
        AVAudioApplication.requestRecordPermission { allowed in
            DispatchQueue.main.async {
                guard allowed else { done("Kimono can't hear you. Allow the microphone in Settings, then try again."); return }
                do {
                    let session = AVAudioSession.sharedInstance()
                    try session.setCategory(.playAndRecord, mode: .spokenAudio, options: [.defaultToSpeaker, .allowBluetoothHFP])
                    try session.setActive(true)
                    let url = FileManager.default.temporaryDirectory.appendingPathComponent("spoken.m4a")
                    try? FileManager.default.removeItem(at: url)
                    let made = try AVAudioRecorder(url: url, settings: [
                        AVFormatIDKey: kAudioFormatMPEG4AAC,
                        AVSampleRateKey: 24_000,
                        AVNumberOfChannelsKey: 1,
                        AVEncoderBitRateKey: 48_000,
                    ])
                    made.isMeteringEnabled = true
                    guard made.record() else { done("The microphone didn't start. Try again."); return }
                    self.recorder = made
                    done(nil)
                } catch {
                    done("The microphone didn't start. Try again.")
                }
            }
        }
    }

    func recordingLevel() -> Float {
        guard let recorder, recorder.isRecording else { return 0 }
        recorder.updateMeters()
        /* decibels, -160…0, to a 0…1 the ink can draw */
        let power = max(recorder.averagePower(forChannel: 0), -50)
        return min(1, sqrt(pow(10, power / 20)) * 1.4)
    }

    func stopRecording(keep: Bool, done: @escaping (String?) -> Void) {
        DispatchQueue.main.async {
            guard let recorder = self.recorder else { done(nil); return }
            self.recorder = nil
            recorder.stop()
            try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
            if keep { done(recorder.url.path) } else { recorder.deleteRecording(); done(nil) }
        }
    }

    // MARK: Times' notifications

    /// Replaces Times' pending notifications with these (at most 64 are kept, so the shared code sends a window).
    func scheduleTimes(alerts: [IosPrayerAlert]) {
        let center = UNUserNotificationCenter.current()
        center.getPendingNotificationRequests { pending in
            let old = pending.map(\.identifier).filter { $0.hasPrefix("times-") }
            center.removePendingNotificationRequests(withIdentifiers: old)
            for alert in alerts {
                let content = UNMutableNotificationContent()
                content.title = alert.title
                content.body = alert.body
                content.sound = alert.silent ? nil : .default
                content.interruptionLevel = alert.silent ? .passive : .active
                content.threadIdentifier = "times"
                content.userInfo = ["route": "prayer"]
                let when = Calendar.current.dateComponents([.year, .month, .day, .hour, .minute, .second], from: Date(timeIntervalSince1970: alert.at))
                center.add(UNNotificationRequest(identifier: alert.id, content: content, trigger: UNCalendarNotificationTrigger(dateMatching: when, repeats: false)))
            }
        }
    }

    func askNotifications(done: @escaping (KotlinBoolean) -> Void) {
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge]) { allowed, _ in
            DispatchQueue.main.async { done(KotlinBoolean(bool: allowed)) }
        }
    }

    // MARK: Where you are (Prayer's nearby places)

    private let locator = Locator()

    func whereAmI(done: @escaping (String?) -> Void) {
        DispatchQueue.main.async { self.locator.locate(done) }
    }

    // MARK: Photos

    private var picked: ((Data?) -> Void)?
    /// What the picked photo becomes: a square picture, a 3:1 banner, or itself, whole, for Kimono's cropper.
    private enum PickShape { case square, banner, whole }
    private var pickShape = PickShape.square

    func pickPicture(done: @escaping (Data?) -> Void) { pick(.square, done: done) }
    func pickBanner(done: @escaping (Data?) -> Void) { pick(.banner, done: done) }
    func pickPhoto(done: @escaping (Data?) -> Void) { pick(.whole, done: done) }

    private func pick(_ shape: PickShape, done: @escaping (Data?) -> Void) {
        DispatchQueue.main.async {
            self.pickShape = shape
            var config = PHPickerConfiguration()
            config.filter = .images
            config.selectionLimit = 1
            let picker = PHPickerViewController(configuration: config)
            picker.delegate = self
            self.picked = done
            Host.top()?.present(picker, animated: true)
        }
    }

    /// Cut square from the middle and scaled to the 512×512 PNG the Portal stores.
    private static func square(_ image: UIImage) -> Data? {
        let side = min(image.size.width, image.size.height)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        return UIGraphicsImageRenderer(size: CGSize(width: 512, height: 512), format: format).pngData { _ in
            let scale = 512 / side
            let size = CGSize(width: image.size.width * scale, height: image.size.height * scale)
            image.draw(in: CGRect(x: (512 - size.width) / 2, y: (512 - size.height) / 2, width: size.width, height: size.height))
        }
    }

    /// The photo upright (its orientation drawn in), its longest side at most 2400px, as a JPEG.
    fileprivate static func whole(_ image: UIImage) -> Data? {
        let scale = min(1, 2400 / max(image.size.width, image.size.height))
        let size = CGSize(width: (image.size.width * scale).rounded(), height: (image.size.height * scale).rounded())
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        return UIGraphicsImageRenderer(size: size, format: format).jpegData(withCompressionQuality: 0.92) { _ in
            image.draw(in: CGRect(origin: .zero, size: size))
        }
    }

    /// Cut 3:1 from the middle and scaled to the 2400×800 JPEG the Portal keeps as a banner.
    fileprivate static func banner(_ image: UIImage) -> Data? {
        let w = min(image.size.width, image.size.height * 3)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        return UIGraphicsImageRenderer(size: CGSize(width: 2400, height: 800), format: format).jpegData(withCompressionQuality: 0.86) { _ in
            let scale = 2400 / w
            let size = CGSize(width: image.size.width * scale, height: image.size.height * scale)
            image.draw(in: CGRect(x: (2400 - size.width) / 2, y: (800 - size.height) / 2, width: size.width, height: size.height))
        }
    }

    static func top() -> UIViewController? {
        let window = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }.first
        var top = window?.rootViewController
        while let shown = top?.presentedViewController { top = shown }
        return top
    }
}

extension Host: ASWebAuthenticationPresentationContextProviding {
    func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor {
        MainActor.assumeIsolated {
            UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }.first ?? ASPresentationAnchor()
        }
    }
}

extension Host: PHPickerViewControllerDelegate {
    func picker(_ picker: PHPickerViewController, didFinishPicking results: [PHPickerResult]) {
        picker.dismiss(animated: true)
        let done = picked
        let shape = pickShape
        picked = nil
        guard let provider = results.first?.itemProvider, provider.canLoadObject(ofClass: UIImage.self) else { done?(nil); return }
        provider.loadObject(ofClass: UIImage.self) { image, _ in
            let made = (image as? UIImage).flatMap(shape == .banner ? Host.banner : shape == .whole ? Host.whole : Host.square)
            DispatchQueue.main.async { done?(made) }
        }
    }
}

extension Host: QLPreviewControllerDataSource {
    func numberOfPreviewItems(in controller: QLPreviewController) -> Int { previewing == nil ? 0 : 1 }
    func previewController(_ controller: QLPreviewController, previewItemAt index: Int) -> QLPreviewItem { previewing! as NSURL }
}

/// One rough fix for Prayer's nearby places: asked only when in use, and a kilometre is plenty.
final class Locator: NSObject, CLLocationManagerDelegate {
    private let manager = CLLocationManager()
    private var waiting: [(String?) -> Void] = []

    override init() {
        super.init()
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyKilometer
    }

    func locate(_ done: @escaping (String?) -> Void) {
        waiting.append(done)
        guard waiting.count == 1 else { return }
        ask()
    }

    private func ask() {
        switch manager.authorizationStatus {
        case .notDetermined: manager.requestWhenInUseAuthorization()
        case .denied, .restricted: finish(nil)
        default: manager.requestLocation()
        }
    }

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        guard !waiting.isEmpty, manager.authorizationStatus != .notDetermined else { return }
        ask()
    }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard let at = locations.last else { return finish(nil) }
        finish("\(at.coordinate.latitude),\(at.coordinate.longitude)")
    }

    func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) { finish(nil) }

    private func finish(_ value: String?) {
        let all = waiting
        waiting = []
        all.forEach { $0(value) }
    }
}
