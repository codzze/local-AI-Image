package com.example.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.example.data.local.EngineType
import com.example.data.local.LocalModelEntity
import com.example.data.local.QuantizationType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

data class TransferProgress(
    val title: String,
    val bytesProcessed: Long,
    val totalBytes: Long,
    val stageLabel: String
) {
    val fraction: Float?
        get() = if (totalBytes > 0L) (bytesProcessed.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else null
}

data class RemoteRepoFile(
    val path: String,
    val sizeBytes: Long,
    val downloadUrl: String
) {
    val fileName: String
        get() = path.substringAfterLast('/')
}

data class ModelDirectoryInspection(
    val textEncoderFile: File?,
    val unetFile: File?,
    val vaeDecoderFile: File?,
    val vocabFile: File?,
    val mergesFile: File?,
    val totalSizeBytes: Long,
    val quantization: QuantizationType,
    val engineType: EngineType
)

class ModelFileStorageManager(private val context: Context) {

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val modelsRootDir: File
        get() = File(context.filesDir, "models").apply {
            if (!exists()) mkdirs()
            ensureNoMedia(this)
        }

    val vaultRootDir: File
        get() = File(context.filesDir, "vault").apply {
            if (!exists()) mkdirs()
            ensureNoMedia(this)
        }

    fun calculateModelsStorageBytes(): Long = computeDirectorySize(modelsRootDir)

    fun calculateVaultStorageBytes(): Long = computeDirectorySize(vaultRootDir)

    fun inspectModelDirectory(dir: File): ModelDirectoryInspection {
        val allFiles = if (dir.exists()) {
            dir.walkTopDown().filter { it.isFile && it.name != ".nomedia" }.toList()
        } else {
            emptyList()
        }

        val onnxFiles = allFiles.filter { it.extension.equals("onnx", ignoreCase = true) }
        val textEncoder = onnxFiles.firstOrNull {
            val n = it.name.lowercase(Locale.US)
            val p = it.parentFile?.name?.lowercase(Locale.US).orEmpty()
            n.contains("text_encoder") || p.contains("text_encoder") || n.contains("clip")
        }
        val unet = onnxFiles.firstOrNull {
            val n = it.name.lowercase(Locale.US)
            val p = it.parentFile?.name?.lowercase(Locale.US).orEmpty()
            n.contains("unet") || p.contains("unet")
        }
        val vae = onnxFiles.firstOrNull {
            val n = it.name.lowercase(Locale.US)
            val p = it.parentFile?.name?.lowercase(Locale.US).orEmpty()
            n.contains("vae_decoder") || (n.contains("vae") && !n.contains("encoder")) || p.contains("vae_decoder")
        }
        val vocab = allFiles.firstOrNull { it.name.equals("vocab.json", ignoreCase = true) }
        val merges = allFiles.firstOrNull { it.name.equals("merges.txt", ignoreCase = true) }

        val joinedNames = allFiles.joinToString(" ") { it.path.lowercase(Locale.US) }
        val hasMnnOrQnn = allFiles.any {
            it.extension.equals("mnn", ignoreCase = true) ||
                it.name.lowercase(Locale.US).contains("qnn") ||
                it.extension.equals("bin", ignoreCase = true)
        }

        val quant = when {
            joinedNames.contains("qnn") -> QuantizationType.QNN
            joinedNames.contains("mnn") -> QuantizationType.MNN
            joinedNames.contains("int8") || joinedNames.contains("q8") -> QuantizationType.INT8
            joinedNames.contains("fp16") || joinedNames.contains("f16") -> QuantizationType.FP16
            joinedNames.contains("fp32") || joinedNames.contains("f32") -> QuantizationType.FP32
            else -> QuantizationType.CUSTOM
        }

        val engine = if (onnxFiles.isNotEmpty() || !hasMnnOrQnn) {
            EngineType.ONNX_LOCAL
        } else {
            EngineType.LOCAL_DREAM_IPC
        }

        return ModelDirectoryInspection(
            textEncoderFile = textEncoder,
            unetFile = unet,
            vaeDecoderFile = vae,
            vocabFile = vocab,
            mergesFile = merges,
            totalSizeBytes = allFiles.sumOf { it.length() },
            quantization = quant,
            engineType = engine
        )
    }

    suspend fun importFromDirectoryUri(
        treeUri: Uri,
        onProgress: (TransferProgress) -> Unit
    ): LocalModelEntity = withContext(Dispatchers.IO) {
        val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IllegalArgumentException("Unable to read selected folder.")
        val modelId = UUID.randomUUID().toString()
        val displayName = rootDoc.name?.trim().takeIf { !it.isNullOrBlank() } ?: "Local Weights"
        val destDir = File(modelsRootDir, modelId).apply { mkdirs() }

        try {
            val fileList = mutableListOf<Pair<DocumentFile, String>>()
            collectDocumentFiles(rootDoc, "", fileList)
            if (fileList.isEmpty()) {
                throw IllegalArgumentException("Selected folder contains no files.")
            }
            val totalBytes = fileList.sumOf { it.first.length().coerceAtLeast(0L) }
            var copiedBytes = 0L

            for ((doc, relPath) in fileList) {
                coroutineContext.ensureActive()
                val targetFile = safeResolveChild(destDir, relPath)
                targetFile.parentFile?.mkdirs()
                context.contentResolver.openInputStream(doc.uri)?.use { input ->
                    copiedBytes += copyStreamWithProgress(input, targetFile, copiedBytes) { current ->
                        onProgress(
                            TransferProgress(
                                title = displayName,
                                bytesProcessed = current,
                                totalBytes = totalBytes,
                                stageLabel = "Importing ${doc.name ?: "weight"}"
                            )
                        )
                    }
                }
            }

            onProgress(
                TransferProgress(
                    title = displayName,
                    bytesProcessed = totalBytes,
                    totalBytes = totalBytes,
                    stageLabel = "Computing SHA-256 integrity…"
                )
            )
            buildModelEntity(modelId, displayName, destDir)
        } catch (t: Throwable) {
            destDir.deleteRecursively()
            throw t
        }
    }

    suspend fun importFromFileUri(
        fileUri: Uri,
        onProgress: (TransferProgress) -> Unit
    ): LocalModelEntity = withContext(Dispatchers.IO) {
        val fileName = queryDisplayName(fileUri) ?: "local_weights.onnx"
        val displayName = fileName.substringBeforeLast('.').ifBlank { fileName }
        val modelId = UUID.randomUUID().toString()
        val destDir = File(modelsRootDir, modelId).apply { mkdirs() }

        try {
            val totalSize = queryFileSize(fileUri)
            if (fileName.endsWith(".zip", ignoreCase = true)) {
                context.contentResolver.openInputStream(fileUri)?.use { input ->
                    extractZipSafely(input, destDir, displayName, totalSize, onProgress)
                } ?: throw IllegalArgumentException("Cannot open selected archive.")
            } else {
                val target = safeResolveChild(destDir, fileName)
                context.contentResolver.openInputStream(fileUri)?.use { input ->
                    copyStreamWithProgress(input, target, 0L) { bytes ->
                        onProgress(
                            TransferProgress(
                                title = displayName,
                                bytesProcessed = bytes,
                                totalBytes = totalSize,
                                stageLabel = "Copying $fileName"
                            )
                        )
                    }
                } ?: throw IllegalArgumentException("Cannot open selected file.")
            }

            onProgress(
                TransferProgress(
                    title = displayName,
                    bytesProcessed = totalSize,
                    totalBytes = totalSize,
                    stageLabel = "Computing SHA-256…"
                )
            )
            buildModelEntity(modelId, displayName, destDir)
        } catch (t: Throwable) {
            destDir.deleteRecursively()
            throw t
        }
    }

    suspend fun downloadFromUrl(
        url: String,
        customName: String?,
        airGapLockEnabled: Boolean,
        onProgress: (TransferProgress) -> Unit
    ): LocalModelEntity = withContext(Dispatchers.IO) {
        val trimmedUrl = url.trim()
        require(trimmedUrl.startsWith("https://", ignoreCase = true) || trimmedUrl.startsWith("http://", ignoreCase = true)) {
            "Enter a valid http:// or https:// weight URL."
        }
        val parsedUri = Uri.parse(trimmedUrl)
        val host = parsedUri.host.orEmpty().lowercase(Locale.US)
        val isLoopback = host == "127.0.0.1" || host == "localhost"
        if (airGapLockEnabled && !isLoopback) {
            throw IllegalStateException("Air-Gap Lock is enabled. Disable it in System to download remote weights.")
        }

        val urlFileName = parsedUri.lastPathSegment?.substringAfterLast('/')
            ?.takeIf { it.isNotBlank() } ?: "downloaded_model.zip"
        val displayName = customName?.trim()?.takeIf { it.isNotBlank() }
            ?: urlFileName.substringBeforeLast('.').ifBlank { "Downloaded Model" }

        val modelId = UUID.randomUUID().toString()
        val destDir = File(modelsRootDir, modelId).apply { mkdirs() }
        val tempFile = File(destDir, "_download_tmp_$urlFileName")

        try {
            val request = Request.Builder()
                .url(trimmedUrl)
                .header("User-Agent", "OffGridForge/1.0")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Download failed with HTTP ${response.code}")
                }
                val body = response.body ?: throw IllegalStateException("Empty download body.")
                val totalBytes = body.contentLength()
                body.byteStream().use { input ->
                    copyStreamWithProgress(input, tempFile, 0L) { downloaded ->
                        onProgress(
                            TransferProgress(
                                title = displayName,
                                bytesProcessed = downloaded,
                                totalBytes = totalBytes,
                                stageLabel = "Downloading weights…"
                            )
                        )
                    }
                }
            }

            if (urlFileName.endsWith(".zip", ignoreCase = true)) {
                val archiveSize = tempFile.length()
                FileInputStream(tempFile).use { fis ->
                    extractZipSafely(fis, destDir, displayName, archiveSize, onProgress)
                }
                tempFile.delete()
            } else {
                val finalFile = safeResolveChild(destDir, urlFileName)
                if (!tempFile.renameTo(finalFile)) {
                    tempFile.copyTo(finalFile, overwrite = true)
                    tempFile.delete()
                }
            }

            onProgress(
                TransferProgress(
                    title = displayName,
                    bytesProcessed = 1L,
                    totalBytes = 1L,
                    stageLabel = "Computing SHA-256…"
                )
            )
            buildModelEntity(modelId, displayName, destDir)
        } catch (t: Throwable) {
            destDir.deleteRecursively()
            throw t
        }
    }

    suspend fun listHuggingFaceRepoFiles(
        repoId: String,
        revision: String = "main",
        airGapLockEnabled: Boolean
    ): List<RemoteRepoFile> = withContext(Dispatchers.IO) {
        if (airGapLockEnabled) {
            throw IllegalStateException("Air-Gap Lock is enabled. Unlock downloads to browse Hugging Face files.")
        }
        val apiUrl = "https://huggingface.co/api/models/$repoId/tree/$revision?recursive=true"
        val request = Request.Builder()
            .url(apiUrl)
            .header("User-Agent", "OffGridForge/1.0")
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Hugging Face returned HTTP ${response.code} for $repoId")
            }
            val bodyStr = response.body?.string().orEmpty()
            val arr = org.json.JSONArray(bodyStr)
            val result = mutableListOf<RemoteRepoFile>()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                if (item.optString("type") != "file") continue
                val path = item.optString("path")
                if (path.isBlank()) continue
                val lfsObj = item.optJSONObject("lfs")
                val size = lfsObj?.optLong("size", 0L)?.takeIf { it > 0L }
                    ?: item.optLong("size", 0L)
                result.add(
                    RemoteRepoFile(
                        path = path,
                        sizeBytes = size,
                        downloadUrl = "https://huggingface.co/$repoId/resolve/$revision/$path"
                    )
                )
            }
            result
        }
    }

    suspend fun downloadHuggingFaceOnnxPipeline(
        displayName: String,
        repoId: String,
        revision: String = "main",
        airGapLockEnabled: Boolean,
        onProgress: (TransferProgress) -> Unit
    ): LocalModelEntity = withContext(Dispatchers.IO) {
        if (airGapLockEnabled) {
            throw IllegalStateException("Air-Gap Lock is enabled. Unlock downloads to fetch model weights.")
        }
        onProgress(
            TransferProgress(
                title = displayName,
                bytesProcessed = 0L,
                totalBytes = -1L,
                stageLabel = "Fetching Hugging Face file manifest…"
            )
        )
        val allFiles = listHuggingFaceRepoFiles(repoId, revision, airGapLockEnabled = false)

        // Automatically exclude safety_checker for uncensored local generation and keep essential stages
        val requiredFiles = allFiles.filter { f ->
            val lower = f.path.lowercase(Locale.US)
            val isSafety = lower.contains("safety_checker") || lower.contains("feature_extractor")
            val isEssentialStage =
                lower.startsWith("text_encoder/") ||
                    lower.startsWith("unet/") ||
                    lower.startsWith("vae_decoder/") ||
                    lower.endsWith("vocab.json") ||
                    lower.endsWith("merges.txt") ||
                    lower.endsWith(".onnx") ||
                    lower.endsWith(".onnx_data") ||
                    lower.endsWith("weights.pb")
            !isSafety && isEssentialStage && !lower.startsWith("vae_encoder/")
        }

        if (requiredFiles.isEmpty()) {
            throw IllegalStateException("No compatible ONNX pipeline files found in $repoId.")
        }

        val totalBytes = requiredFiles.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        val modelId = UUID.randomUUID().toString()
        val destDir = File(modelsRootDir, modelId).apply { mkdirs() }
        var cumulativeBytes = 0L

        try {
            for ((index, remoteFile) in requiredFiles.withIndex()) {
                coroutineContext.ensureActive()
                val targetFile = safeResolveChild(destDir, remoteFile.path)
                targetFile.parentFile?.mkdirs()

                val request = Request.Builder()
                    .url(remoteFile.downloadUrl)
                    .header("User-Agent", "OffGridForge/1.0")
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("Failed downloading ${remoteFile.path} (HTTP ${response.code})")
                    }
                    val body = response.body ?: throw IllegalStateException("Empty body for ${remoteFile.path}")
                    val fileOffset = cumulativeBytes
                    val downloaded = body.byteStream().use { input ->
                        copyStreamWithProgress(input, targetFile, fileOffset) { currentTotal ->
                            onProgress(
                                TransferProgress(
                                    title = displayName,
                                    bytesProcessed = currentTotal,
                                    totalBytes = totalBytes.coerceAtLeast(currentTotal),
                                    stageLabel = "[${index + 1}/${requiredFiles.size}] ${remoteFile.path}"
                                )
                            )
                        }
                    }
                    cumulativeBytes += downloaded
                }
            }

            onProgress(
                TransferProgress(
                    title = displayName,
                    bytesProcessed = cumulativeBytes,
                    totalBytes = cumulativeBytes,
                    stageLabel = "Computing SHA-256 integrity…"
                )
            )
            buildModelEntity(modelId, displayName, destDir)
        } catch (t: Throwable) {
            destDir.deleteRecursively()
            throw t
        }
    }

    suspend fun computeDirectorySha256(dir: File): Pair<String, Long> = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("SHA-256")
        val files = if (dir.exists()) {
            dir.walkTopDown()
                .filter { it.isFile && it.name != ".nomedia" }
                .sortedBy { it.relativeTo(dir).path }
                .toList()
        } else {
            emptyList()
        }
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        for (file in files) {
            coroutineContext.ensureActive()
            total += file.length()
            digest.update(file.relativeTo(dir).path.toByteArray())
            FileInputStream(file).use { fis ->
                while (true) {
                    val read = fis.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        hex to total
    }

    suspend fun deleteModelFiles(directoryPath: String) = withContext(Dispatchers.IO) {
        val dir = File(directoryPath)
        if (dir.exists() && dir.canonicalPath.startsWith(modelsRootDir.canonicalPath)) {
            dir.deleteRecursively()
        }
    }

    suspend fun saveBitmapToVault(bitmap: Bitmap, imageId: String): File = withContext(Dispatchers.IO) {
        val file = File(vaultRootDir, "forge_$imageId.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        file
    }

    suspend fun deleteVaultFile(filePath: String) = withContext(Dispatchers.IO) {
        val file = File(filePath)
        if (file.exists() && file.canonicalPath.startsWith(vaultRootDir.canonicalPath)) {
            file.delete()
        }
    }

    suspend fun wipeAllVaultFiles() = withContext(Dispatchers.IO) {
        vaultRootDir.listFiles()?.forEach { child ->
            if (child.name != ".nomedia") child.deleteRecursively()
        }
        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
    }

    suspend fun exportImageToPhotos(filePath: String, displayName: String): Uri = withContext(Dispatchers.IO) {
        val sourceFile = File(filePath)
        require(sourceFile.exists()) { "Vault image file not found on disk." }

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$displayName.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/OffGridForge")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Could not create MediaStore entry.")

        resolver.openOutputStream(uri)?.use { output ->
            FileInputStream(sourceFile).use { input ->
                input.copyTo(output, bufferSize = 32 * 1024)
            }
        } ?: throw IllegalStateException("Could not write image to Photos.")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val doneValues = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            resolver.update(uri, doneValues, null, null)
        }
        uri
    }

    private suspend fun buildModelEntity(
        id: String,
        displayName: String,
        destDir: File
    ): LocalModelEntity {
        val inspection = inspectModelDirectory(destDir)
        val (sha256, totalSize) = computeDirectorySha256(destDir)
        return LocalModelEntity(
            id = id,
            displayName = displayName,
            engineType = inspection.engineType.name,
            quantization = inspection.quantization.name,
            directoryPath = destDir.absolutePath,
            sizeBytes = totalSize,
            sha256 = sha256,
            hasTextEncoder = inspection.textEncoderFile != null,
            hasUnet = inspection.unetFile != null,
            hasVae = inspection.vaeDecoderFile != null,
            hasTokenizer = inspection.vocabFile != null && inspection.mergesFile != null
        )
    }

    private fun collectDocumentFiles(
        doc: DocumentFile,
        prefix: String,
        out: MutableList<Pair<DocumentFile, String>>
    ) {
        for (child in doc.listFiles()) {
            val name = child.name ?: continue
            val rel = if (prefix.isEmpty()) name else "$prefix/$name"
            if (child.isDirectory) {
                collectDocumentFiles(child, rel, out)
            } else if (child.isFile) {
                out.add(child to rel)
            }
        }
    }

    private suspend fun extractZipSafely(
        inputStream: InputStream,
        destDir: File,
        displayName: String,
        totalBytes: Long,
        onProgress: (TransferProgress) -> Unit
    ) {
        var extractedBytes = 0L
        val buffer = ByteArray(32 * 1024)
        ZipInputStream(inputStream).use { zis ->
            while (true) {
                coroutineContext.ensureActive()
                val entry = zis.nextEntry ?: break
                if (entry.isDirectory) {
                    zis.closeEntry()
                    continue
                }
                val target = safeResolveChild(destDir, entry.name)
                target.parentFile?.mkdirs()
                FileOutputStream(target).use { fos ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = zis.read(buffer)
                        if (read <= 0) break
                        fos.write(buffer, 0, read)
                        extractedBytes += read
                        onProgress(
                            TransferProgress(
                                title = displayName,
                                bytesProcessed = extractedBytes,
                                totalBytes = totalBytes.coerceAtLeast(extractedBytes),
                                stageLabel = "Extracting ${target.name}"
                            )
                        )
                    }
                }
                zis.closeEntry()
            }
        }
    }

    private suspend fun copyStreamWithProgress(
        input: InputStream,
        target: File,
        baseOffset: Long,
        onBytes: (Long) -> Unit
    ): Long {
        val buffer = ByteArray(64 * 1024)
        var written = 0L
        var lastEmit = 0L
        FileOutputStream(target).use { out ->
            while (true) {
                coroutineContext.ensureActive()
                val read = input.read(buffer)
                if (read <= 0) break
                out.write(buffer, 0, read)
                written += read
                if (written - lastEmit >= 256 * 1024) {
                    lastEmit = written
                    onBytes(baseOffset + written)
                }
            }
        }
        onBytes(baseOffset + written)
        return written
    }

    private fun safeResolveChild(parentDir: File, relativePath: String): File {
        val clean = relativePath.replace('\\', '/').trimStart('/')
        val candidate = File(parentDir, clean)
        val parentCanonical = parentDir.canonicalPath
        val candidateCanonical = candidate.canonicalPath
        if (!candidateCanonical.startsWith(parentCanonical + File.separator) && candidateCanonical != parentCanonical) {
            throw SecurityException("Blocked unsafe path traversal entry: $relativePath")
        }
        return candidate
    }

    private fun queryDisplayName(uri: Uri): String? {
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        } ?: uri.lastPathSegment
    }

    private fun queryFileSize(uri: Uri): Long {
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else -1L
        } ?: -1L
    }

    private fun computeDirectorySize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile && it.name != ".nomedia" }.sumOf { it.length() }
    }

    private fun ensureNoMedia(dir: File) {
        val marker = File(dir, ".nomedia")
        if (!marker.exists()) {
            runCatching { marker.createNewFile() }
        }
    }
}

fun formatByteSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
        bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
        bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
        else -> "$bytes B"
    }
}
