@file:OptIn(ExperimentalForeignApi::class)

package app.kimono.ios

import androidx.compose.ui.window.ComposeUIViewController
import app.kimono.KimonoApp
import app.kimono.data.PickedFile
import app.kimono.data.DriveNode
import app.kimono.data.UploadStatus
import app.kimono.data.Uploads
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import app.kimono.data.Platform
import app.kimono.data.Session
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localTimeZone
import platform.Foundation.currentLocale
import platform.Foundation.create
import platform.UIKit.UIViewController
import platform.posix.memcpy
import kotlin.coroutines.resume

/**
 * What the iPhone shell (iosApp/, in Swift) does for the shared app: the
 * Keychain, the sign-in sheet, the photo picker. Plain callbacks, so Swift
 * implements it without touching coroutines.
 */
interface IosHost {
    /** A value kept in the Keychain, shared with the Files app extension. */
    fun readKept(key: String): String?
    /** What Kimono Photos or Kimono Watch ([bundleId]) left in the shared keychain group: its version and build, a line each; null if it hasn't. */
    fun installedApp(bundleId: String): String?
    fun keep(key: String, value: String?)
    fun randomBytes(count: Int): NSData
    fun sha256(data: NSData): NSData
    /** Opens the sign-in page in ASWebAuthenticationSession; [done] gets the return address, or null if closed. */
    fun openSignIn(url: String, redirect: String, done: (String?) -> Unit)
    /** A photo from the picker, squared to a 512×512 PNG, or null. */
    fun pickPicture(done: (NSData?) -> Unit)
    /** A photo from the picker, cut 3:1 from the middle to a 2400×800 JPEG, or null. */
    fun pickBanner(done: (NSData?) -> Unit)
    /** A photo from the picker, whole and upright, its longest side at most 2400px, as a JPEG; or null. */
    fun pickPhoto(done: (NSData?) -> Unit)
    fun openUrl(url: String)
    fun cacheDir(): String
    /** Shows a downloaded file in Quick Look, with its share button. */
    fun openFile(path: String)
    /** The share sheet with a downloaded file: Save Video, Save to Files, or another app. */
    fun saveFile(path: String)
    /** The app's build number (CFBundleVersion). */
    fun appBuild(): Long
    /** The share sheet, with a link or some text. */
    fun share(text: String)
    fun driveAvailable(on: Boolean)
    /** Files from the document picker, copied somewhere the app can read. */
    fun pickFiles(done: (List<IosPickedFile>) -> Unit)
    /** Photos and videos from the system's photo picker, copied somewhere the app can read. */
    fun pickMedia(done: (List<IosPickedFile>) -> Unit)
    /** Whether the phone has a camera to take a photo with. */
    fun hasCamera(): Boolean
    /** One photo from the camera, saved as a JPEG somewhere the app can read; empty if cancelled. */
    fun takePhoto(done: (List<IosPickedFile>) -> Unit)
    /** Whether a picture or file is copied (asked without reading it, so iOS shows no paste notice). */
    fun pasteboardHasFiles(): Boolean
    /** The copied pictures and files, saved somewhere the app can read; empty when there are none. */
    fun pastedFiles(done: (List<IosPickedFile>) -> Unit)
    /** Up to [max] bytes of the file at [path], from [offset]. */
    fun readFile(path: String, offset: Long, max: Int): NSData
    /** Hands a picked file to iOS's background uploads; the file is moved, not copied. */
    fun startUpload(name: String, path: String, size: Long, folderId: String)
    fun dismissUpload(id: String)
    fun retryUpload(id: String)
    fun observeUploads(callback: (List<IosUploadStatus>) -> Unit)
    /** A thumbnail's local path, from the thumbnails the Files app shares; null when there can't be one. */
    fun thumbnail(id: String, contentVersion: Long, name: String, mime: String?, size: Long, pixels: Long, done: (String?) -> Unit)
    /** A frame of the local video at [path], saved as a JPEG, and how long the video runs; null when AVFoundation can't. */
    fun videoFrame(path: String, pixels: Long, done: (IosVideoFrame?) -> Unit)
    /** Starts recording from the microphone (asking the first time); [done] gets a problem to show, or null once it listens. */
    fun startRecording(done: (String?) -> Unit)
    /** How loud it is now, 0 to 1. */
    fun recordingLevel(): Float
    /** Stops; [done] gets the recording's path (AAC in MP4) when [keep], else null. */
    fun stopRecording(keep: Boolean, done: (String?) -> Unit)
    /** Roughly where the phone is, as "lat,lon", asking the first time (when in use, reduced accuracy is fine); null if it won't say. */
    fun whereAmI(done: (String?) -> Unit)
    /** Times' notifications from now on, soonest first: these replace any set before. */
    fun scheduleTimes(alerts: List<IosPrayerAlert>)
    /** Asks for notifications the first time; whether they're allowed. */
    fun askNotifications(done: (Boolean) -> Unit)
}

/** One of Times' notifications, for UNUserNotificationCenter: [at] is seconds since 1970. */
class IosPrayerAlert(val id: String, val at: Double, val title: String, val body: String, val silent: Boolean)

/** A video's poster, as the Swift side makes it: where the JPEG is, and the length in seconds (0 when unknown). */
class IosVideoFrame(val path: String, val seconds: Double)

/** An upload's state, as the Swift uploader reports it. */
class IosUploadStatus(val id: String, val name: String, val size: Long, val sent: Long, val folderId: String, val waiting: Boolean, val failed: String?, val done: Boolean)

private class IosUploads(private val host: IosHost) : Uploads {
    private val state = MutableStateFlow<List<UploadStatus>>(emptyList())
    override val statuses: StateFlow<List<UploadStatus>> = state

    init {
        host.observeUploads { list ->
            state.value = list.map { UploadStatus(it.id, it.name, it.size, it.sent, it.folderId, it.waiting, it.failed, it.done) }
        }
    }

    override fun start(files: List<PickedFile>, folderId: String) {
        files.filterIsInstance<IosFile>().forEach { host.startUpload(it.name, it.path, it.size, folderId) }
    }

    override fun dismiss(id: String) = host.dismissUpload(id)

    override fun retry(id: String) = host.retryUpload(id)
}

private class IosFile(val path: String, override val name: String, override val size: Long, override val mimeType: String?, private val host: IosHost) : PickedFile {
    override suspend fun read(offset: Long, max: Int) = host.readFile(path, offset, max).toByteArray()
}

/** A file the person picked on iPhone; the Swift side fills it in. */
class IosPickedFile(val name: String, val path: String, val size: Long, val mimeType: String?)

private class IosPlatform(private val host: IosHost) : Platform {
    override suspend fun readKept(key: String) = host.readKept(key)
    override suspend fun keep(key: String, value: String?) = host.keep(key, value)
    override fun randomBytes(count: Int) = host.randomBytes(count).toByteArray()
    override fun sha256(bytes: ByteArray) = host.sha256(bytes.toNSData()).toByteArray()
    override suspend fun openSignIn(url: String, redirect: String): String? =
        suspendCancellableCoroutine { waiting -> host.openSignIn(url, redirect) { waiting.resume(it) } }
    override suspend fun pickPicture(): ByteArray? =
        suspendCancellableCoroutine { waiting -> host.pickPicture { waiting.resume(it?.toByteArray()) } }
    override suspend fun pickBanner(): ByteArray? =
        suspendCancellableCoroutine { waiting -> host.pickBanner { waiting.resume(it?.toByteArray()) } }
    override suspend fun pickPhoto(): app.kimono.data.PickedPhoto? {
        val bytes = suspendCancellableCoroutine<ByteArray?> { waiting -> host.pickPhoto { waiting.resume(it?.toByteArray()) } } ?: return null
        val image = runCatching { org.jetbrains.skia.Image.makeFromEncoded(bytes) }.getOrNull() ?: return null
        return app.kimono.data.PickedPhoto(bytes, image.width, image.height)
    }
    override suspend fun cropPhoto(photo: app.kimono.data.PickedPhoto, x: Int, y: Int, w: Int, h: Int, outW: Int, outH: Int, png: Boolean): ByteArray? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val image = org.jetbrains.skia.Image.makeFromEncoded(photo.bytes)
            val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(outW, outH)
            surface.canvas.drawImageRect(image, org.jetbrains.skia.Rect.makeXYWH(x.toFloat(), y.toFloat(), w.toFloat(), h.toFloat()), org.jetbrains.skia.Rect.makeWH(outW.toFloat(), outH.toFloat()))
            surface.makeImageSnapshot().encodeToData(if (png) org.jetbrains.skia.EncodedImageFormat.PNG else org.jetbrains.skia.EncodedImageFormat.JPEG, if (png) 100 else 86)?.bytes
        }
    override val os = "ios"
    override fun openUrl(url: String) = host.openUrl(url)
    /* Only for the schemes listed under LSApplicationQueriesSchemes; any other answers false. */
    /* Kimono Photos and Kimono Watch leave their version in the keychain group they share with Kimono, each time they open. */
    override fun installedVersion(packageId: String): String? = host.installedApp(packageId)?.lines()?.getOrNull(0)?.takeIf { it.isNotBlank() }
    override fun installedBuild(packageId: String): String? = host.installedApp(packageId)?.lines()?.getOrNull(1)?.takeIf { it.isNotBlank() }
    override fun canOpen(url: String): Boolean? = platform.Foundation.NSURL.URLWithString(url)?.let { platform.UIKit.UIApplication.sharedApplication.canOpenURL(it) }
    override fun cacheDir() = host.cacheDir()
    override val musicAudio: app.kimono.music.MusicAudio by lazy { IosMusicAudio() }
    /* Application Support: kept, and not shown in the Files app. */
    override fun keepDir(): String {
        val url = platform.Foundation.NSFileManager.defaultManager.URLsForDirectory(platform.Foundation.NSApplicationSupportDirectory, platform.Foundation.NSUserDomainMask).firstOrNull() as? platform.Foundation.NSURL
        val path = url?.path ?: return host.cacheDir()
        platform.Foundation.NSFileManager.defaultManager.createDirectoryAtPath(path, true, null, null)
        return path
    }
    @OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
    override fun freeBytes(): Long? = runCatching {
        (platform.Foundation.NSFileManager.defaultManager.attributesOfFileSystemForPath(keepDir(), null)?.get(platform.Foundation.NSFileSystemFreeSize) as? platform.Foundation.NSNumber)?.longLongValue
    }.getOrNull()
    override fun openFile(path: String, mimeType: String?) = host.openFile(path)
    override suspend fun saveFile(path: String, name: String, mimeType: String?): String? { host.saveFile(path); return null }
    override fun share(text: String) = host.share(text)
    override fun driveAvailable(on: Boolean) = host.driveAvailable(on)
    override val reduceMotion: Boolean get() = platform.UIKit.UIAccessibilityIsReduceMotionEnabled()
    override fun utcOffsetMillis(at: Long): Long =
        NSTimeZone.localTimeZone.secondsFromGMTForDate(NSDate.dateWithTimeIntervalSince1970(at / 1000.0)) * 1000L
    override val build: Long get() = host.appBuild()
    override val version: String get() = (platform.Foundation.NSBundle.mainBundle.infoDictionary?.get("CFBundleShortVersionString") as? String) ?: ""
    override suspend fun pickFiles(): List<PickedFile> =
        suspendCancellableCoroutine<List<IosPickedFile>> { waiting -> host.pickFiles { waiting.resume(it) } }
            .map { IosFile(it.path, it.name, it.size, it.mimeType, host) }
    override val photoPicker = true
    override suspend fun pickMedia(): List<PickedFile> =
        suspendCancellableCoroutine<List<IosPickedFile>> { waiting -> host.pickMedia { waiting.resume(it) } }
            .map { IosFile(it.path, it.name, it.size, it.mimeType, host) }
    override val camera: Boolean get() = host.hasCamera()
    override suspend fun takePhoto(): List<PickedFile> =
        suspendCancellableCoroutine<List<IosPickedFile>> { waiting -> host.takePhoto { waiting.resume(it) } }
            .map { IosFile(it.path, it.name, it.size, it.mimeType, host) }
    override fun clipboardHasFiles(): Boolean = host.pasteboardHasFiles()
    override suspend fun pastedFiles(): List<PickedFile> =
        suspendCancellableCoroutine<List<IosPickedFile>> { waiting -> host.pastedFiles { waiting.resume(it) } }
            .map { IosFile(it.path, it.name, it.size, it.mimeType, host) }
    override val uploads: Uploads = IosUploads(host)
    override val canRecord = true
    override suspend fun startRecording(): String? = suspendCancellableCoroutine { waiting -> host.startRecording { waiting.resume(it) } }
    override fun recordingLevel(): Float = host.recordingLevel()
    override suspend fun stopRecording(keep: Boolean): ByteArray? {
        val path = suspendCancellableCoroutine<String?> { waiting -> host.stopRecording(keep) { waiting.resume(it) } } ?: return null
        return host.readFile(path, 0, 24 * 1024 * 1024).toByteArray().takeIf { it.isNotEmpty() }
    }
    @androidx.compose.runtime.Composable
    override fun WebFrame(url: String, modifier: androidx.compose.ui.Modifier, control: app.kimono.data.WebFrameControl?, keepLinks: Boolean, onMessage: (String) -> Unit, onLoaded: () -> Unit) =
        IosWebFrame(url, modifier, control, keepLinks, ::openUrl, onMessage, onLoaded)
    @androidx.compose.runtime.Composable
    override fun LoopingVideo(url: String, modifier: androidx.compose.ui.Modifier) = IosLoopingVideo(url, modifier)
    override fun prayerAlerts(alerts: List<app.kimono.prayer.PrayerAlert>) =
        host.scheduleTimes(alerts.map { IosPrayerAlert(it.id, it.at / 1000.0, it.title, it.body, it.silent) })
    override suspend fun allowNotifications(): Boolean = suspendCancellableCoroutine { waiting -> host.askNotifications { waiting.resume(it) } }
    override suspend fun whereAmI(): app.kimono.data.Position? = suspendCancellableCoroutine<String?> { waiting -> host.whereAmI { waiting.resume(it) } }
        ?.split(',')?.mapNotNull { it.trim().toDoubleOrNull() }?.takeIf { it.size == 2 }?.let { app.kimono.data.Position(it[0], it[1]) }
    /* A 12-hour phone writes "a" (AM/PM) in its hour pattern. */
    override val clock24: Boolean get() =
        platform.Foundation.NSDateFormatter.dateFormatFromTemplate("j", 0u, platform.Foundation.NSLocale.currentLocale)?.contains('a') != true
    override suspend fun thumbnail(node: DriveNode, pixels: Int): String? = suspendCancellableCoroutine { waiting ->
        host.thumbnail(node.id, node.contentVersion.toLong(), node.name, node.mime, node.size, pixels.toLong()) { waiting.resume(it) }
    }
    override suspend fun videoFrame(path: String, pixels: Int): app.kimono.data.VideoFrame? {
        val made = suspendCancellableCoroutine<IosVideoFrame?> { waiting -> host.videoFrame(path, pixels.toLong()) { waiting.resume(it) } } ?: return null
        val picture = host.readFile(made.path, 0, 8 * 1024 * 1024).toByteArray()
        return if (picture.isEmpty()) null else app.kimono.data.VideoFrame(picture, made.seconds.takeIf { it > 0 })
    }
}

fun NSData.toByteArray(): ByteArray = ByteArray(length.toInt()).also { out ->
    if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), this.bytes, length) }
}

fun ByteArray.toNSData(): NSData = usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }

/** The whole app, for the Swift shell to put on screen. */
fun MainViewController(host: IosHost): UIViewController {
    val platform = IosPlatform(host)
    val session = Session(platform, HttpClient(Darwin) { followRedirects = true })
    /* Each screen keeps what's being typed above the keyboard itself; the whole window never slides up under its top bar. */
    return ComposeUIViewController(configure = { onFocusBehavior = androidx.compose.ui.uikit.OnFocusBehavior.DoNothing }) { KimonoApp(session, platform, null) {} }
}
