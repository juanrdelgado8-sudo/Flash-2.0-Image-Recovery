package com.example.usbimagerecovery

import android.content.ContentValues
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.documentfile.provider.DocumentFile
import java.io.ByteArrayOutputStream
import java.util.Locale

class MainActivity : ComponentActivity() {
    private lateinit var status: TextView
    private lateinit var details: TextView
    private var usbRoot: DocumentFile? = null
    private var imageFiles: List<DocumentFile> = emptyList()
    private var videoFiles: List<DocumentFile> = emptyList()
    @Volatile private var paused = false
    @Volatile private var restoring = false
    private val pauseLock = java.lang.Object()
    private var restoreThread: Thread? = null
    private lateinit var pauseButton: Button

    private val chooseUsb = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (_: Exception) { }
            usbRoot = DocumentFile.fromTreeUri(this, uri)
            status.text = "USB folder selected. Ready to scan."
            details.text = "The app will read the selected drive and save copies on the phone. It will not intentionally delete or modify source files."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 36, 36, 36)
        }
        val heading = TextView(this).apply {
            text = "Flash 2.0 Image Recovery"
            textSize = 26f
            gravity = Gravity.CENTER
        }
        status = TextView(this).apply { text = "Connect your USB flash drive using a USB-C OTG adapter, then select it."; textSize = 16f }
        details = TextView(this).apply { textSize = 14f }
        layout.addView(heading)
        layout.addView(status)
        layout.addView(details)
        addButton(layout, "1. Select USB flash drive") { chooseUsb.launch(null) }
        addButton(layout, "2. Scan for images (including accessible hidden folders)") { scan() }
        addButton(layout, "3. Copy found images to Pictures/restored") { copyImages() }
        addButton(layout, "4. Scan USB for videos") { scanVideos() }
        addButton(layout, "5. Copy found videos to Pictures/recovered/videos") { copyVideos() }
        pauseButton = Button(this).apply {
            text = "Pause restoration"
            isEnabled = false
            setOnClickListener { togglePause() }
        }
        layout.addView(pauseButton)
        addButton(layout, "6. Attempt repair of damaged images") { repairImages() }
        addButton(layout, "Deleted-file recovery information") {
            details.text = "This Android app can find files still present on the USB, including files in folders marked hidden when Android exposes them. It cannot safely read unallocated USB sectors through the standard Android file picker, so it cannot promise recovery of files already deleted from the file system. Stop using the USB and use a dedicated computer-based raw-disk recovery tool for that case. Do not format the drive."
        }
        setContentView(ScrollView(this).apply { addView(layout) })
    }

    private fun addButton(parent: LinearLayout, label: String, action: () -> Unit) {
        parent.addView(Button(this).apply { text = label; setOnClickListener { action() } })
    }

    @Volatile private var scanning = false

    private fun scan() {
        val root = usbRoot
        if (root == null) {
            status.text = "Select the USB drive first."
            return
        }
        if (scanning) {
            status.text = "Scan is already running. Please wait."
            return
        }
        scanning = true
        imageFiles = emptyList()
        status.text = "Scanning USB drive… Please wait."
        details.text = "Reading folders and looking for image files. Large drives may take a while."
        Thread {
            val found = mutableListOf<DocumentFile>()
            var foldersRead = 0
            var errors = 0
            fun walk(dir: DocumentFile, depth: Int) {
                if (depth > 20) return
                val children = try {
                    dir.listFiles().also { foldersRead++ }
                } catch (_: Exception) {
                    errors++
                    emptyArray()
                }
                for (f in children) {
                    try {
                        if (f.isDirectory) walk(f, depth + 1)
                        else if (f.isFile && isImage(f.name ?: "")) found.add(f)
                    } catch (_: Exception) {
                        errors++
                    }
                }
            }
            try {
                if (!root.exists() || !root.isDirectory) {
                    throw Exception("The selected USB folder is no longer accessible. Select the USB drive again.")
                }
                walk(root, 0)
                imageFiles = found
                runOnUiThread {
                    status.text = "Scan complete: ${found.size} image file(s) found."
                    details.text = (if (found.isEmpty()) "No accessible image files were found. Check that you selected the USB drive's main folder. Deleted files and unallocated disk space are not scanned." else
                        found.take(30).joinToString("\n") { "• ${it.name ?: "Image"}" } +
                        if (found.size > 30) "\n…and ${found.size - 30} more." else "") +
                        "\nFolders checked: $foldersRead. Folder errors: $errors."
                    scanning = false
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Scan could not start."
                    details.text = e.message ?: "USB access failed. Reconnect the drive and select its main folder again."
                    scanning = false
                }
            }
        }.start()
    }

    private fun scanVideos() {
        val root = usbRoot
        if (root == null) {
            status.text = "Select the USB drive first."
            return
        }
        if (scanning) {
            status.text = "A scan is already running. Please wait."
            return
        }
        scanning = true
        videoFiles = emptyList()
        status.text = "Scanning USB drive for videos… Please wait."
        details.text = "Looking for accessible video files. Large drives may take a while."
        Thread {
            val found = mutableListOf<DocumentFile>()
            var foldersRead = 0
            var errors = 0
            fun walk(dir: DocumentFile, depth: Int) {
                if (depth > 20) return
                val children = try {
                    dir.listFiles().also { foldersRead++ }
                } catch (_: Exception) {
                    errors++
                    emptyArray()
                }
                for (file in children) {
                    try {
                        if (file.isDirectory) walk(file, depth + 1)
                        else if (file.isFile && isVideo(file.name ?: "")) found.add(file)
                    } catch (_: Exception) {
                        errors++
                    }
                }
            }
            try {
                if (!root.exists() || !root.isDirectory) {
                    throw Exception("The selected USB folder is no longer accessible. Select the USB drive again.")
                }
                walk(root, 0)
                videoFiles = found
                runOnUiThread {
                    status.text = "Video scan complete: ${found.size} video file(s) found."
                    details.text = (if (found.isEmpty()) "No accessible video files were found. Deleted files and unallocated disk space are not scanned." else
                        found.take(30).joinToString("\\n") { "• ${it.name ?: "Video"}" } +
                        if (found.size > 30) "\\n…and ${found.size - 30} more." else "") +
                        "\\nFolders checked: $foldersRead. Folder errors: $errors."
                    scanning = false
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Video scan could not start."
                    details.text = e.message ?: "USB access failed. Reconnect the drive and select its main folder again."
                    scanning = false
                }
            }
        }.start()
    }

    private fun isVideo(name: String): Boolean {
        val n = name.lowercase(Locale.US)
        return listOf(".mp4", ".m4v", ".mov", ".3gp", ".mkv", ".avi", ".webm", ".ts", ".mpeg", ".mpg").any { n.endsWith(it) }
    }

    private fun videoMimeFromName(name: String): String = when (name.substringAfterLast('.', "").lowercase(Locale.US)) {
        "m4v" -> "video/x-m4v"; "mov" -> "video/quicktime"; "3gp" -> "video/3gpp"
        "mkv" -> "video/x-matroska"; "avi" -> "video/x-msvideo"; "webm" -> "video/webm"
        "ts" -> "video/mp2t"; "mpeg", "mpg" -> "video/mpeg"; else -> "video/mp4"
    }

    private fun copyVideos() {
        if (videoFiles.isEmpty()) {
            status.text = "Scan the USB for videos first; no videos are queued."
            return
        }
        if (restoring) {
            status.text = "A restoration task is already running."
            return
        }
        paused = false
        restoring = true
        pauseButton.isEnabled = true
        pauseButton.text = "Pause restoration"
        val files = videoFiles.toList()
        restoreThread = Thread {
            var saved = 0
            var failed = 0
            for ((index, file) in files.withIndex()) {
                try {
                    waitIfPaused()
                    val name = safeName(file.name ?: "recovered_video.mp4")
                    val mime = contentResolver.getType(file.uri) ?: videoMimeFromName(name)
                    val values = ContentValues().apply {
                        put(MediaStore.Video.Media.DISPLAY_NAME, uniqueName(name))
                        put(MediaStore.Video.Media.MIME_TYPE, mime)
                        put(MediaStore.Video.Media.RELATIVE_PATH, "Pictures/recovered/videos")
                        put(MediaStore.Video.Media.IS_PENDING, 1)
                    }
                    val dest = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                        ?: throw Exception("Could not create destination")
                    try {
                        contentResolver.openInputStream(file.uri).use { input ->
                            contentResolver.openOutputStream(dest).use { output ->
                                if (input == null || output == null) throw Exception("Could not open video")
                                val buffer = ByteArray(128 * 1024)
                                while (true) {
                                    waitIfPaused()
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    output.write(buffer, 0, count)
                                }
                                output.flush()
                            }
                        }
                        contentResolver.update(dest, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                        saved++
                    } catch (e: Exception) {
                        contentResolver.delete(dest, null, null)
                        throw e
                    }
                } catch (_: InterruptedException) {
                    failed++
                    break
                } catch (_: Exception) { failed++ }
                val currentSaved = saved
                val currentFailed = failed
                runOnUiThread {
                    status.text = if (paused) "Video copy paused" else "Copying videos ${index + 1}/${files.size} — $currentSaved saved, $currentFailed failed."
                }
            }
            synchronized(pauseLock) { paused = false; restoring = false }
            runOnUiThread {
                pauseButton.isEnabled = false
                pauseButton.text = "Pause restoration"
                status.text = "Video copy finished: $saved saved; $failed failed."
                details.text = "Destination: Pictures/recovered/videos\\nOriginal USB videos are left in place."
            }
        }.apply { start() }
    }

    private fun isImage(name: String): Boolean {
        val n = name.lowercase(Locale.US)
        return listOf(".jpg", ".jpeg", ".png", ".webp", ".gif", ".bmp", ".heic", ".heif", ".tif", ".tiff").any { n.endsWith(it) }
    }

    private fun togglePause() {
        if (!restoring) return
        paused = !paused
        pauseButton.text = if (paused) "Resume restoration" else "Pause restoration"
        status.text = if (paused) "Restoration paused. Your completed files are safe." else "Restoration resumed."
        synchronized(pauseLock) { pauseLock.notifyAll() }
    }

    private fun waitIfPaused() {
        synchronized(pauseLock) {
            while (paused) pauseLock.wait()
        }
    }

    private fun copyImages() {
        if (imageFiles.isEmpty()) {
            status.text = "Scan the USB first; no images are queued."
            return
        }
        if (restoring) {
            status.text = "A restoration task is already running."
            return
        }
        paused = false
        restoring = true
        pauseButton.isEnabled = true
        pauseButton.text = "Pause restoration"
        val files = imageFiles.toList()
        restoreThread = Thread {
            var saved = 0
            var failed = 0
            for ((index, file) in files.withIndex()) {
                try {
                    waitIfPaused()
                    val name = safeName(file.name ?: "recovered_image.jpg")
                    val mime = contentResolver.getType(file.uri) ?: mimeFromName(name)
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, uniqueName(name))
                        put(MediaStore.Images.Media.MIME_TYPE, mime)
                        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/restored")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    val dest = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                        ?: throw Exception("Could not create destination")
                    try {
                        contentResolver.openInputStream(file.uri).use { input ->
                            contentResolver.openOutputStream(dest).use { output ->
                                if (input == null || output == null) throw Exception("Could not open file")
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    waitIfPaused()
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    output.write(buffer, 0, count)
                                }
                                output.flush()
                            }
                        }
                        contentResolver.update(dest, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
                        saved++
                    } catch (e: Exception) {
                        contentResolver.delete(dest, null, null)
                        throw e
                    }
                } catch (_: InterruptedException) {
                    failed++
                    break
                } catch (_: Exception) { failed++ }
                val currentSaved = saved
                val currentFailed = failed
                runOnUiThread {
                    status.text = if (paused) "Paused" else "Restoring ${index + 1}/${files.size} — $currentSaved saved, $currentFailed failed."
                }
            }
            synchronized(pauseLock) { paused = false; restoring = false }
            runOnUiThread {
                pauseButton.isEnabled = false
                pauseButton.text = "Pause restoration"
                status.text = "Copy finished: $saved saved; $failed failed."
                details.text = "Destination: Pictures/restored\nOriginal USB files are left in place."
            }
        }.apply { start() }
    }

    private fun repairImages() {
        if (imageFiles.isEmpty()) {
            status.text = "Scan the USB first."
            return
        }
        if (restoring) {
            status.text = "A restoration task is already running."
            return
        }
        paused = false
        restoring = true
        pauseButton.isEnabled = true
        pauseButton.text = "Pause restoration"
        val files = imageFiles.toList()
        restoreThread = Thread {
            var repaired = 0
            var failed = 0
            for ((index, file) in files.withIndex()) {
                try {
                    waitIfPaused()
                    val input = contentResolver.openInputStream(file.uri) ?: throw Exception()
                    val bitmap = input.use { BitmapFactory.decodeStream(it) } ?: throw Exception()
                    val format = when ((file.name ?: "").substringAfterLast('.', "").lowercase(Locale.US)) {
                        "png" -> android.graphics.Bitmap.CompressFormat.PNG
                        "webp" -> android.graphics.Bitmap.CompressFormat.WEBP
                        else -> android.graphics.Bitmap.CompressFormat.JPEG
                    }
                    val bytes = ByteArrayOutputStream()
                    if (!bitmap.compress(format, 95, bytes)) throw Exception()
                    waitIfPaused()
                    saveBytes(bytes.toByteArray(), safeName(file.name ?: "repaired.jpg"), mimeFromName(file.name ?: "repaired.jpg"))
                    bitmap.recycle()
                    repaired++
                } catch (_: InterruptedException) {
                    failed++
                    break
                } catch (_: Exception) { failed++ }
                val r = repaired
                val f = failed
                runOnUiThread { status.text = if (paused) "Repair paused" else "Repairing ${index + 1}/${files.size} — $r repaired, $f failed." }
            }
            synchronized(pauseLock) { paused = false; restoring = false }
            runOnUiThread {
                pauseButton.isEnabled = false
                pauseButton.text = "Pause restoration"
                status.text = "Repair attempt finished: $repaired re-encoded; $failed could not be decoded."
                details.text = "Re-encoding may make some decodable images usable, but cannot reconstruct missing image data. Copies are saved in Pictures/restored."
            }
        }.apply { start() }
    }

    private fun saveBytes(bytes: ByteArray, name: String, mime: String) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, uniqueName(name.substringBeforeLast('.') + "_repaired." + name.substringAfterLast('.', "jpg")))
            put(MediaStore.Images.Media.MIME_TYPE, mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/restored")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri: Uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: throw Exception()
        contentResolver.openOutputStream(uri).use { out ->
            if (out == null) throw Exception()
            out.write(bytes)
        }
        contentResolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
    }

    private fun safeName(s: String) = s.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "recovered.jpg" }
    private fun uniqueName(name: String) = "${System.currentTimeMillis()}_$name"
    private fun mimeFromName(name: String): String = when (name.substringAfterLast('.', "").lowercase(Locale.US)) {
        "png" -> "image/png"; "webp" -> "image/webp"; "gif" -> "image/gif"; "bmp" -> "image/bmp"
        "heic" -> "image/heic"; "heif" -> "image/heif"; "tif", "tiff" -> "image/tiff"; else -> "image/jpeg"
    }
}
