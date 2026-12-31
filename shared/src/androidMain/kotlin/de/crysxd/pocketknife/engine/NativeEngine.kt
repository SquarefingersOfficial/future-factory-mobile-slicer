package de.crysxd.pocketknife.engine

/** JNI bindings to libpocketknife.so (native/pocketknife/pocketknife_jni.cpp). Names must match the C symbols. */
internal object NativeEngine : NativeBridge {

    init {
        System.loadLibrary("pocketknife")
    }

    fun interface ProgressListener {
        fun onProgress(percent: Int, message: String)
    }

    fun interface LogListener {
        fun onLog(level: Int, message: String)
    }

    /** Constructed from native code — keep constructor signature in sync with pocketknife_jni.cpp. */
    class Result(
        val code: Int,
        val error: String?,
        val printTimeS: Double,
        val filamentG: Double,
        val filamentMm: Double,
    )

    @JvmStatic
    private external fun nativeSlice(
        workDir: String,
        modelPath: String?,
        configPath: String?,
        overrides: String?,
        outPath: String,
        listener: ProgressListener?,
    ): Result

    @JvmStatic
    private external fun nativeLoad3mf(workDir: String, path: String, outDir: String, manifestPath: String): String?

    @JvmStatic
    private external fun nativePaintOpen(spec: String): PaintCall

    @JvmStatic
    private external fun nativePaintStep(handle: Long, step: String): PaintCall

    @JvmStatic
    private external fun nativePaintGet(handle: Long, mesh: Int, mode: Int): PaintCall

    @JvmStatic
    private external fun nativePaintSet(handle: Long, mesh: Int, mode: Int, paint: ByteArray): PaintCall

    @JvmStatic
    private external fun nativePaintClear(handle: Long, mode: Int): PaintCall

    @JvmStatic
    private external fun nativePaintRender(handle: Long): PaintCall

    @JvmStatic
    private external fun nativePaintClose(handle: Long)

    @JvmStatic
    private external fun nativePaintPreview(mesh: String, part: Boolean, support: String?, seam: String?, color: String?): PaintCall

    @JvmStatic
    private external fun nativePaintRemap(spec: String): PaintCall

    @JvmStatic
    private external fun nativeSlicePlate(
        workDir: String,
        platePath: String,
        configPath: String?,
        overrides: String?,
        outPath: String,
        listener: ProgressListener?,
    ): Result

    @JvmStatic
    private external fun nativeExportGcode3mf(
        workDir: String,
        platePath: String,
        configPath: String?,
        overrides: String?,
        gcodePath: String,
        thumbnailPath: String?,
        printerModelId: String,
        predictionSeconds: Int,
        weightGrams: Double,
        filamentMm: Double,
        outPath: String,
    ): String?

    @JvmStatic
    private external fun nativeExport3mfPlate(
        workDir: String,
        platePath: String,
        configPath: String?,
        overrides: String?,
        outPath: String,
    ): String?

    @JvmStatic
    private external fun nativeArrange(requestPath: String, resultPath: String): String?

    @JvmStatic
    private external fun nativeWipeTower(workDir: String, platePath: String, configPath: String?, overrides: String?, resultPath: String): String?

    @JvmStatic
    private external fun nativeFlushMatrix(workDir: String, configPath: String?, overrides: String?, resultPath: String): String?

    @JvmStatic
    private external fun nativeSetLogListener(listener: LogListener?)

    @JvmStatic
    private external fun nativeCancel()

    @JvmStatic
    private external fun nativeDebugCrash()

    @JvmStatic
    private external fun nativeVersion(): String

    override val version: String by lazy { nativeVersion() }

    override fun slice(
        workDir: String,
        modelPath: String?,
        configPath: String?,
        overrides: String?,
        outputPath: String,
        onProgress: (percent: Int, message: String) -> Unit,
    ): NativeResult {
        val result = nativeSlice(
            workDir = workDir,
            modelPath = modelPath,
            configPath = configPath,
            overrides = overrides,
            outPath = outputPath,
            listener = ProgressListener(onProgress),
        )
        return NativeResult(
            code = result.code,
            error = result.error,
            printTimeSeconds = result.printTimeS,
            filamentGrams = result.filamentG,
            filamentMillimetres = result.filamentMm,
        )
    }

    override fun setLogListener(listener: ((level: Int, message: String) -> Unit)?) =
        nativeSetLogListener(listener?.let { LogListener(it) })

    override fun cancel() = nativeCancel()

    override fun debugCrash() = nativeDebugCrash()

    override fun load3mf(workDir: String, path: String, outDir: String, manifestPath: String): String? =
        nativeLoad3mf(workDir, path, outDir, manifestPath)

    override fun paintOpen(specJson: String): PaintCall = nativePaintOpen(specJson)

    override fun paintStep(handle: Long, stepJson: String): PaintCall = nativePaintStep(handle, stepJson)

    override fun paintGet(handle: Long, mesh: Int, mode: Int): PaintCall = nativePaintGet(handle, mesh, mode)

    override fun paintSet(handle: Long, mesh: Int, mode: Int, paint: ByteArray): PaintCall = nativePaintSet(handle, mesh, mode, paint)

    override fun paintClear(handle: Long, mode: Int): PaintCall = nativePaintClear(handle, mode)

    override fun paintRender(handle: Long): PaintCall = nativePaintRender(handle)

    override fun paintClose(handle: Long) = nativePaintClose(handle)

    override fun paintPreview(meshPath: String, part: Boolean, supportPath: String?, seamPath: String?, colorPath: String?): PaintCall =
        nativePaintPreview(meshPath, part, supportPath, seamPath, colorPath)

    override fun paintRemapRaw(specJson: String): PaintCall = nativePaintRemap(specJson)

    override fun slicePlate(
        workDir: String,
        platePath: String,
        configPath: String?,
        overrides: String?,
        outputPath: String,
        onProgress: (percent: Int, message: String) -> Unit,
    ): NativeResult {
        val result = nativeSlicePlate(
            workDir = workDir,
            platePath = platePath,
            configPath = configPath,
            overrides = overrides,
            outPath = outputPath,
            listener = ProgressListener(onProgress),
        )
        return NativeResult(
            code = result.code,
            error = result.error,
            printTimeSeconds = result.printTimeS,
            filamentGrams = result.filamentG,
            filamentMillimetres = result.filamentMm,
        )
    }

    override fun export3mfPlate(
        workDir: String,
        platePath: String,
        configPath: String?,
        overrides: String?,
        outPath: String,
    ): String? = nativeExport3mfPlate(workDir, platePath, configPath, overrides, outPath)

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
    ): String? = nativeExportGcode3mf(
        workDir, platePath, configPath, overrides, gcodePath, thumbnailPath, printerModelId,
        predictionSeconds, weightGrams, filamentMillimetres, outPath,
    )

    override fun arrange(requestPath: String, resultPath: String): String? = nativeArrange(requestPath, resultPath)

    override fun wipeTower(workDir: String, platePath: String, configPath: String?, overrides: String?, resultPath: String): String? =
        nativeWipeTower(workDir, platePath, configPath, overrides, resultPath)

    override fun flushMatrix(workDir: String, configPath: String?, overrides: String?, resultPath: String): String? =
        nativeFlushMatrix(workDir, configPath, overrides, resultPath)
}
