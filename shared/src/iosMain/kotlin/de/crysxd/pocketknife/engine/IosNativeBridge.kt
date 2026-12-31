package de.crysxd.pocketknife.engine

import de.crysxd.pocketknife.native.pk_cancel
import de.crysxd.pocketknife.native.pk_debug_crash
import de.crysxd.pocketknife.native.pk_arrange
import de.crysxd.pocketknife.native.pk_flush_matrix
import de.crysxd.pocketknife.native.pk_wipe_tower
import de.crysxd.pocketknife.native.pk_export_3mf_plate
import de.crysxd.pocketknife.native.pk_export_gcode_3mf
import de.crysxd.pocketknife.native.pk_load_3mf
import de.crysxd.pocketknife.native.pk_buffer
import de.crysxd.pocketknife.native.pk_buffer_free
import de.crysxd.pocketknife.native.pk_paint_clear
import de.crysxd.pocketknife.native.pk_paint_close
import de.crysxd.pocketknife.native.pk_paint_get
import de.crysxd.pocketknife.native.pk_paint_open
import de.crysxd.pocketknife.native.pk_paint_preview
import de.crysxd.pocketknife.native.pk_paint_remap
import de.crysxd.pocketknife.native.pk_paint_render
import de.crysxd.pocketknife.native.pk_paint_set
import de.crysxd.pocketknife.native.pk_paint_step
import de.crysxd.pocketknife.native.pk_result
import de.crysxd.pocketknife.native.pk_set_log_callback
import de.crysxd.pocketknife.native.pk_slice
import de.crysxd.pocketknife.native.pk_slice_plate
import de.crysxd.pocketknife.native.pk_version
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.value
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.DoubleVar
import kotlinx.cinterop.LongVar
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toKString
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.reinterpret
import platform.posix.memcpy

/** cinterop binding to PocketKnife.framework (native/pocketknife/pocketknife.h). */
@OptIn(ExperimentalForeignApi::class)
internal class IosNativeBridge : NativeBridge {

    override val version: String by lazy { pk_version()?.toKString() ?: "unknown" }

    override fun slice(
        workDir: String,
        modelPath: String?,
        configPath: String?,
        overrides: String?,
        outputPath: String,
        onProgress: (percent: Int, message: String) -> Unit,
    ): NativeResult = runSlice(onProgress) { callback, user, result, error, errorLength ->
        pk_slice(
            work_dir = workDir,
            model_path = modelPath,
            config_path = configPath,
            overrides = overrides,
            out_path = outputPath,
            progress = callback,
            user = user,
            result = result,
            error = error,
            error_len = errorLength.toULong(),
        )
    }

    override fun slicePlate(
        workDir: String,
        platePath: String,
        configPath: String?,
        overrides: String?,
        outputPath: String,
        onProgress: (percent: Int, message: String) -> Unit,
    ): NativeResult = runSlice(onProgress) { callback, user, result, error, errorLength ->
        pk_slice_plate(
            work_dir = workDir,
            plate_path = platePath,
            config_path = configPath,
            overrides = overrides,
            out_path = outputPath,
            progress = callback,
            user = user,
            result = result,
            error = error,
            error_len = errorLength.toULong(),
        )
    }

    private fun runSlice(
        onProgress: (percent: Int, message: String) -> Unit,
        call: (
            callback: kotlinx.cinterop.CPointer<kotlinx.cinterop.CFunction<(Int, CPointer<ByteVar>?, COpaquePointer?) -> Unit>>,
            user: COpaquePointer?,
            result: CPointer<pk_result>,
            error: CPointer<ByteVar>,
            errorLength: Int,
        ) -> Int,
    ): NativeResult {
        val callbackRef = StableRef.create(onProgress)
        try {
            return memScoped {
                val errorLength = 1024
                val error = allocArray<ByteVar>(errorLength)
                val result = alloc<pk_result>()
                val code = call(staticCFunction(::onNativeProgress), callbackRef.asCPointer(), result.ptr, error, errorLength)
                NativeResult(
                    code = code,
                    error = error.toKString().takeIf { code != NativeResult.CODE_OK },
                    printTimeSeconds = result.print_time_s,
                    filamentGrams = result.filament_g,
                    filamentMillimetres = result.filament_mm,
                )
            }
        } finally {
            callbackRef.dispose()
        }
    }

    private var logRef: StableRef<(Int, String) -> Unit>? = null

    override fun setLogListener(listener: ((level: Int, message: String) -> Unit)?) {
        // pk_set_log_callback drains its queue and joins its thread before it returns, so the old ref is unused afterwards.
        val previous = logRef
        logRef = listener?.let { StableRef.create(it) }
        pk_set_log_callback(logRef?.let { staticCFunction(::onNativeLog) }, logRef?.asCPointer())
        previous?.dispose()
    }

    override fun cancel() = pk_cancel()

    override fun debugCrash() = pk_debug_crash()

    override fun load3mf(workDir: String, path: String, outDir: String, manifestPath: String): String? = memScoped {
        val errorLength = 1024
        val error = allocArray<ByteVar>(errorLength)
        val code = pk_load_3mf(workDir, path, outDir, manifestPath, error, errorLength.toULong())
        if (code == NativeResult.CODE_OK) null else error.toKString().ifEmpty { "3MF failed" }
    }

    /** Copies and frees an engine buffer. */
    private fun take(buffer: pk_buffer): ByteArray {
        val size = buffer.size.toInt()
        val bytes = ByteArray(size)
        val data = buffer.data
        if (size > 0 && data != null) bytes.usePinned { memcpy(it.addressOf(0), data, size.toULong()) }
        pk_buffer_free(buffer.ptr)
        return bytes
    }

    /** Runs a pk_paint_* call: [block] gets an error buffer and an output buffer and returns the PK_* code. */
    private fun paintCall(
        hit: Boolean = false,
        handle: Long = 0L,
        block: MemScope.(error: CPointer<ByteVar>, errorLength: ULong, buffer: pk_buffer) -> Int,
    ): PaintCall = memScoped {
        val errorLength = 1024
        val error = allocArray<ByteVar>(errorLength)
        val buffer = alloc<pk_buffer>()
        buffer.data = null
        buffer.size = 0u
        val code = block(error, errorLength.toULong(), buffer)
        PaintCall(
            code = code,
            error = if (code == NativeResult.CODE_OK) null else error.toKString().ifEmpty { "paint failed" },
            bytes = take(buffer),
            hit = hit,
            handle = handle,
        )
    }

    override fun paintOpen(specJson: String): PaintCall = memScoped {
        val handle = alloc<LongVar>()
        val call = paintCall { error, length, buffer -> pk_paint_open(specJson, handle.ptr, buffer.ptr, error, length) }
        PaintCall(code = call.code, error = call.error, bytes = call.bytes, hit = false, handle = handle.value)
    }

    override fun paintStep(handle: Long, stepJson: String): PaintCall = memScoped {
        val hit = alloc<IntVar>()
        val distance = alloc<DoubleVar>()
        val call = paintCall { error, length, buffer -> pk_paint_step(handle, stepJson, hit.ptr, distance.ptr, buffer.ptr, error, length) }
        PaintCall(code = call.code, error = call.error, bytes = call.bytes, hit = hit.value != 0, handle = 0L, distance = distance.value)
    }

    override fun paintGet(handle: Long, mesh: Int, mode: Int): PaintCall = paintCall { error, length, buffer ->
        pk_paint_get(handle, mesh, mode, buffer.ptr, error, length)
    }

    override fun paintSet(handle: Long, mesh: Int, mode: Int, paint: ByteArray): PaintCall = paintCall { error, length, buffer ->
        if (paint.isEmpty()) {
            pk_paint_set(handle, mesh, mode, null, 0u, buffer.ptr, error, length)
        } else {
            paint.usePinned { pk_paint_set(handle, mesh, mode, it.addressOf(0).reinterpret<UByteVar>(), paint.size.toULong(), buffer.ptr, error, length) }
        }
    }

    override fun paintClear(handle: Long, mode: Int): PaintCall = paintCall { error, length, buffer ->
        pk_paint_clear(handle, mode, buffer.ptr, error, length)
    }

    override fun paintRender(handle: Long): PaintCall = paintCall { error, length, buffer ->
        pk_paint_render(handle, buffer.ptr, error, length)
    }

    override fun paintClose(handle: Long) = pk_paint_close(handle)

    override fun paintRemapRaw(specJson: String): PaintCall = paintCall { error, length, buffer ->
        pk_paint_remap(specJson, buffer.ptr, error, length)
    }

    override fun paintPreview(meshPath: String, part: Boolean, supportPath: String?, seamPath: String?, colorPath: String?): PaintCall = paintCall { error, length, buffer ->
        pk_paint_preview(meshPath, if (part) 1 else 0, supportPath, seamPath, colorPath, buffer.ptr, error, length)
    }

    override fun export3mfPlate(
        workDir: String,
        platePath: String,
        configPath: String?,
        overrides: String?,
        outPath: String,
    ): String? = memScoped {
        val errorLength = 1024
        val error = allocArray<ByteVar>(errorLength)
        val code = pk_export_3mf_plate(workDir, platePath, configPath, overrides, outPath, error, errorLength.toULong())
        if (code == NativeResult.CODE_OK) null else error.toKString().ifEmpty { "3MF failed" }
    }

    override fun exportGcode3mf(
        workDir: String,
        platePath: String,
        configPath: String?,
        overrides: String?,
        gcodePath: String,
        thumbnailPath: String?,
        printerModelId: String,
        predictionSeconds: Int,
        weightGrams: Double,
        filamentMillimetres: Double,
        outPath: String,
    ): String? = memScoped {
        val errorLength = 1024
        val error = allocArray<ByteVar>(errorLength)
        val code = pk_export_gcode_3mf(
            workDir, platePath, configPath, overrides, gcodePath, thumbnailPath, printerModelId,
            predictionSeconds, weightGrams, filamentMillimetres, outPath, error, errorLength.toULong(),
        )
        if (code == NativeResult.CODE_OK) null else error.toKString().ifEmpty { "sliced 3MF failed" }
    }

    override fun arrange(requestPath: String, resultPath: String): String? = memScoped {
        val errorLength = 1024
        val error = allocArray<ByteVar>(errorLength)
        val code = pk_arrange(requestPath, resultPath, error, errorLength.toULong())
        if (code == NativeResult.CODE_OK) null else error.toKString().ifEmpty { "arrange failed" }
    }

    override fun wipeTower(workDir: String, platePath: String, configPath: String?, overrides: String?, resultPath: String): String? = memScoped {
        val errorLength = 1024
        val error = allocArray<ByteVar>(errorLength)
        val code = pk_wipe_tower(workDir, platePath, configPath, overrides, resultPath, error, errorLength.toULong())
        if (code == NativeResult.CODE_OK) null else error.toKString().ifEmpty { "prime tower estimate failed" }
    }

    override fun flushMatrix(workDir: String, configPath: String?, overrides: String?, resultPath: String): String? = memScoped {
        val errorLength = 1024
        val error = allocArray<ByteVar>(errorLength)
        val code = pk_flush_matrix(workDir, configPath, overrides, resultPath, error, errorLength.toULong())
        if (code == NativeResult.CODE_OK) null else error.toKString().ifEmpty { "flush matrix failed" }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun onNativeProgress(percent: Int, message: CPointer<ByteVar>?, user: COpaquePointer?) {
    val callback = user?.asStableRef<(Int, String) -> Unit>()?.get() ?: return
    callback(percent, message?.toKString().orEmpty())
}

@OptIn(ExperimentalForeignApi::class)
private fun onNativeLog(level: Int, message: CPointer<ByteVar>?, user: COpaquePointer?) {
    val callback = user?.asStableRef<(Int, String) -> Unit>()?.get() ?: return
    callback(level, message?.toKString().orEmpty())
}
