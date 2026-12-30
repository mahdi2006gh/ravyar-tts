package com.ganji.tts

import android.content.Context
import android.system.Os
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipInputStream

class LoadedCilla(val tts: PhononTTS, val speakers: List<String>) : AutoCloseable {
    @Volatile var isClosed: Boolean = false
        private set
    val defaultSpeaker: String
        get() = when {
            "parisa" in speakers -> "parisa"
            "voice1" in speakers -> "voice1"
            else -> speakers.firstOrNull() ?: "default"
        }
    override fun close() {
        synchronized(this) {
            if (!isClosed) {
                isClosed = true
                tts.close()
            }
        }
    }
}

object CillaStore {
    private const val DIR_NAME = "cilla_model"
    private val lock = Any()
    @Volatile private var loaded: LoadedCilla? = null

    fun modelDir(ctx: Context): File = File(ctx.applicationContext.filesDir, DIR_NAME)
    fun isInstalled(ctx: Context): Boolean = validateDir(modelDir(ctx)) == null
    fun isReady(ctx: Context): Boolean = DeviceCapabilities.supportsCilla() && isInstalled(ctx)

    fun installedSpeakers(ctx: Context): List<String> {
        if (!isInstalled(ctx)) return emptyList()
        val voicesDir = File(modelDir(ctx), "voices")
        val files = voicesDir.listFiles { f -> f.isFile && f.name.endsWith(".safetensors") } ?: return emptyList()
        return files.map { it.name.removeSuffix(".safetensors") }.sorted()
    }

    fun speakerDisplayName(id: String): String = when (id.lowercase(Locale.ROOT)) {
        "parisa" -> "پریسا (زن)"
        "voice1" -> "صدای ۱ (زن)"
        "voice2" -> "صدای ۲ (مرد)"
        else -> id
    }

    fun installedSizeMb(ctx: Context): Double {
        val dir = modelDir(ctx)
        if (!dir.exists()) return 0.0
        var total = 0L
        dir.walkTopDown().forEach { if (it.isFile) total += it.length() }
        return total / (1024.0 * 1024.0)
    }

    fun awaitLoaded(ctx: Context): LoadedCilla? {
        if (!isReady(ctx)) return null
        loaded?.let { return it }
        synchronized(lock) {
            loaded?.let { return it }
            if (!isReady(ctx)) return null
            Os.setenv("RAYON_NUM_THREADS", "2", false)
            val tts = PhononTTS(modelDir(ctx).absolutePath, "none")
            tts.setTemperature(0.3f)
            val inst = LoadedCilla(tts, tts.voices)
            loaded = inst
            return inst
        }
    }

    fun preloadAsync(ctx: Context) {
        if (!isReady(ctx) || loaded != null) return
        val appCtx = ctx.applicationContext
        Thread({ try { awaitLoaded(appCtx) } catch (_: Exception) {} }, "RavyarCillaPreload").start()
    }

    fun unload() {
        val toClose = synchronized(lock) {
            val cur = loaded
            loaded = null
            cur
        }
        try { toClose?.close() } catch (_: Exception) {}
    }

    fun deleteModel(ctx: Context) {
        if (RavyarPrefs.getActiveFaEngine(ctx) == "cilla") {
            RavyarPrefs.setActiveFaEngine(ctx, "piper")
        }
        unload()
        synchronized(lock) {
            val stray = loaded
            loaded = null
            if (stray != null) try { stray.close() } catch (_: Exception) {}
            val dir = modelDir(ctx)
            if (dir.exists()) dir.deleteRecursively()
        }
    }

    fun importFromZipFile(ctx: Context, zipFile: File): List<String> {
        if (!DeviceCapabilities.supportsCilla()) {
            throw IllegalStateException("گوشی شما از موتور پیشرفته Cilla-Mini پشتیبانی نمی‌کند.")
        }
        val tmpRoot = File(ctx.applicationContext.filesDir, "${DIR_NAME}_tmp")
        try {
            if (tmpRoot.exists()) tmpRoot.deleteRecursively()
            tmpRoot.mkdirs()
            val canonicalRoot = tmpRoot.canonicalPath + File.separator
            ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val name = entry.name.replace('\\', '/').trimStart('/')
                    if (name.isEmpty() || name.startsWith("__MACOSX/") || name.contains("..")) {
                        zis.closeEntry(); continue
                    }
                    val outFile = File(tmpRoot, name)
                    if (!outFile.canonicalPath.startsWith(canonicalRoot)) {
                        zis.closeEntry(); continue
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { fos ->
                            while (true) {
                                val n = zis.read(buf)
                                if (n <= 0) break
                                fos.write(buf, 0, n)
                            }
                        }
                    }
                    zis.closeEntry()
                }
            }
            val validRoot = findValidModelRoot(tmpRoot, depth = 0)
                ?: throw IllegalStateException("فایل‌های مدل Cilla-Mini داخل بسته ZIP پیدا نشد.")
            unload()
            synchronized(lock) {
                val stray = loaded
                loaded = null
                if (stray != null) try { stray.close() } catch (_: Exception) {}
                val dest = modelDir(ctx)
                if (dest.exists()) dest.deleteRecursively()
                if (!validRoot.renameTo(dest)) {
                    validRoot.copyRecursively(dest, overwrite = true)
                }
                if (tmpRoot.exists()) tmpRoot.deleteRecursively()
            }
            val speakers = installedSpeakers(ctx)
            val defSpk = when {
                "parisa" in speakers -> "parisa"
                "voice1" in speakers -> "voice1"
                else -> speakers.firstOrNull() ?: "default"
            }
            RavyarPrefs.setActiveFaEngine(ctx, "cilla")
            RavyarPrefs.setCillaSpeaker(ctx, defSpk)
            return speakers
        } catch (e: Exception) {
            tmpRoot.deleteRecursively()
            throw e
        }
    }

    private fun findValidModelRoot(base: File, depth: Int): File? {
        if (validateDir(base) == null) return base
        if (depth >= 2) return null
        base.listFiles()?.filter { it.isDirectory }?.forEach { sub ->
            val found = findValidModelRoot(sub, depth + 1)
            if (found != null) return found
        }
        return null
    }

    private fun validateDir(dir: File): String? {
        if (!dir.isDirectory) return "missing_dir"
        if (!File(dir, "config.json").isFile) return "config.json"
        if (!File(dir, "tokenizer.json").isFile) return "tokenizer.json"
        if (!File(dir, "model.safetensors").isFile && !File(dir, "model.q8.gguf").isFile) return "model"
        return null
    }
}
