package app.carmanager

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaRecorder
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

object Media {
    fun dir(context: Context): File = File(context.filesDir, "media").apply { mkdirs() }

    fun file(context: Context, path: String) = File(dir(context), path)

    fun newFile(context: Context, ext: String): File =
        File(dir(context), "${System.currentTimeMillis()}_${newId().take(6)}.$ext")

    fun uriOf(context: Context, f: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.files", f)

    fun mimeOf(type: MediaType) = when (type) {
        MediaType.PHOTO -> "image/jpeg"
        MediaType.VIDEO -> "video/mp4"
        MediaType.AUDIO -> "audio/mp4"
    }

    /** ギャラリー等から選んだファイルをアプリ内にコピーする。 */
    fun importUri(context: Context, uri: Uri): Attachment? = try {
        val mime = context.contentResolver.getType(uri).orEmpty()
        val type = when {
            mime.startsWith("video") -> MediaType.VIDEO
            mime.startsWith("audio") -> MediaType.AUDIO
            else -> MediaType.PHOTO
        }
        val ext = when (type) { MediaType.PHOTO -> "jpg"; MediaType.VIDEO -> "mp4"; MediaType.AUDIO -> "m4a" }
        val f = newFile(context, ext)
        context.contentResolver.openInputStream(uri)?.use { input -> f.outputStream().use { input.copyTo(it) } }
        if (f.length() > 0) Attachment(f.name, type) else null
    } catch (e: Exception) {
        null
    }

    fun delete(context: Context, a: Attachment) = deletePath(context, a.path)
    fun deletePath(context: Context, path: String) { try { file(context, path).delete() } catch (_: Exception) {} }

    /** サムネイル（小さめに読み込む）。 */
    fun thumbnail(context: Context, a: Attachment, px: Int = 320): Bitmap? = try {
        val f = file(context, a.path)
        when {
            !f.exists() -> null
            a.type == MediaType.PHOTO -> decodeSampled(f, px)
            a.type == MediaType.VIDEO && Build.VERSION.SDK_INT >= 29 -> ThumbnailUtils.createVideoThumbnail(f, Size(px, px), null)
            else -> null
        }
    } catch (e: Exception) {
        null
    }

    fun decodeSampled(f: File, maxPx: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, o)
        var s = 1
        while (o.outWidth / (s * 2) >= maxPx && o.outHeight / (s * 2) >= maxPx) s *= 2
        return BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = s })
    }

    fun open(context: Context, a: Attachment) {
        val f = file(context, a.path)
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uriOf(context, f), mimeOf(a.type))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { context.startActivity(i) } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, "開けるアプリがありません", Toast.LENGTH_SHORT).show()
        }
    }

    /** 文章と添付ファイルをメール・LINE などで送る。 */
    fun share(context: Context, subject: String, text: String, attachments: List<Attachment>, extraFiles: List<File> = emptyList()) {
        val uris = ArrayList<Uri>()
        attachments.map { file(context, it.path) }.filter { it.exists() }.forEach { uris.add(uriOf(context, it)) }
        extraFiles.filter { it.exists() }.forEach { uris.add(uriOf(context, it)) }
        val i = if (uris.isEmpty()) {
            Intent(Intent.ACTION_SEND).setType("text/plain")
        } else {
            val allImages = attachments.all { it.type == MediaType.PHOTO } && extraFiles.all { it.name.endsWith(".png") || it.name.endsWith(".jpg") }
            Intent(Intent.ACTION_SEND_MULTIPLE).setType(if (allImages) "image/*" else "*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris).also {
                val clip = ClipData.newRawUri("", uris[0])
                uris.drop(1).forEach { u -> clip.addItem(ClipData.Item(u)) }
                it.clipData = clip
            }
        }
        i.putExtra(Intent.EXTRA_SUBJECT, subject).putExtra(Intent.EXTRA_TEXT, text)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(i, "送信先を選ぶ"))
    }

    fun shareDir(context: Context): File = File(context.cacheDir, "share").apply { mkdirs() }

    fun saveBitmapForShare(context: Context, bmp: Bitmap, name: String): File {
        val f = File(shareDir(context), name)
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return f
    }

    fun cameraPhotoIntentAvailable(context: Context) =
        Intent(MediaStore.ACTION_IMAGE_CAPTURE).resolveActivity(context.packageManager) != null
}

/** 音声の録音（故障時の異音などを残す）。 */
class AudioRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var current: File? = null

    val isRecording get() = recorder != null

    fun start(): Boolean = try {
        val f = Media.newFile(context, "m4a")
        @Suppress("DEPRECATION")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setAudioEncodingBitRate(128_000)
        r.setAudioSamplingRate(44_100)
        r.setOutputFile(f.absolutePath)
        r.prepare()
        r.start()
        recorder = r
        current = f
        true
    } catch (e: Exception) {
        recorder?.release(); recorder = null; false
    }

    fun stop(): Attachment? {
        val r = recorder ?: return null
        recorder = null
        return try {
            r.stop(); r.release()
            current?.let { Attachment(it.name, MediaType.AUDIO) }
        } catch (e: Exception) {
            r.release(); current?.delete(); null
        }
    }
}
