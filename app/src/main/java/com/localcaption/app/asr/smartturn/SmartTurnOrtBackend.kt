package com.localcaption.app.asr.smartturn

import ai.onnxruntime.NodeInfo
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.util.Log
import java.io.File
import java.nio.FloatBuffer

/**
 * ONNX Runtime implementation of the official Smart Turn v3.2 model.
 *
 * The model consumes `input_features: float32[1, 80, 800]` and returns an already
 * sigmoid-activated completion probability (the output is named `logits` in the
 * exported graph, but its values are probabilities). No further sigmoid is applied.
 *
 * CPU is the stable default. When NNAPI is requested we try to create the session with
 * the NNAPI execution provider; any initialization failure falls back to CPU. If a
 * NNAPI session initializes but cannot execute an operator, inference also rebuilds the
 * session on CPU and retries once. NNAPI may execute only part of the graph on the NPU,
 * so telemetry reports the session backend (`nnapi`) after a successful inference and the
 * UI labels it as "NNAPI（含CPU）"; it never claims a pure-NPU delegate ratio, which the ORT
 * Java API does not expose.
 *
 * One session instance is reused for the whole capture session and closed with the
 * pipeline. Execution is sequential with one inter-op and one intra-op thread, matching
 * the official Python analyzer defaults.
 */
class SmartTurnOrtBackend(
    private val modelFile: File,
    private val preferNnapi: Boolean = false,
) : SmartTurnRuntime {

    private val environment: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }

    @Volatile
    private var session: OrtSession? = null

    @Volatile
    private var inputName: String = INPUT_NAME

    @Volatile
    private var outputName: String? = null

    @Volatile
    private var closed = false

    @Volatile
    override var activeProvider: String = PROVIDER_CPU
        private set

    @Volatile
    override var fellBackFromNnapi: Boolean = false
        private set

    @Volatile
    private var initializationError: String? = null

    override val isAvailable: Boolean
        get() = !closed && session != null

    init {
        initialize()
    }

    /** Human readable reason the session could not be created, if any. */
    val error: String?
        get() = initializationError

    private fun initialize() {
        if (closed || session != null) return
        if (!modelFile.isFile) {
            initializationError = "Smart Turn model is missing: ${modelFile.absolutePath}"
            return
        }

        val result = runCatching {
            if (preferNnapi) {
                try {
                    createSession(useNnapi = true)
                } catch (throwable: Throwable) {
                    Log.w(TAG, "NNAPI Smart Turn session failed; falling back to CPU", throwable)
                    fellBackFromNnapi = true
                    createSession(useNnapi = false)
                }
            } else {
                createSession(useNnapi = false)
            }
        }

        result.onFailure { throwable ->
            initializationError = throwable.message ?: throwable.javaClass.simpleName
            Log.w(TAG, "Unable to initialize Smart Turn ONNX session", throwable)
        }
    }

    private fun createSession(useNnapi: Boolean) {
        val options = OrtSession.SessionOptions()
        try {
            options.setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
            options.setInterOpNumThreads(1)
            options.setIntraOpNumThreads(1)
            options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            if (useNnapi) {
                // Do not force FP16: keep the session's float32 behavior as close as
                // possible to CPU for the golden comparison. NNAPI may still delegate only
                // part of the graph, and unsupported ops run on CPU.
                options.addNnapi()
            }

            val created = environment.createSession(modelFile.absolutePath, options)
            try {
                validateSession(created)
            } catch (throwable: Throwable) {
                runCatching { created.close() }
                throw throwable
            }
            val previous = session
            session = created
            activeProvider = if (useNnapi) PROVIDER_NNAPI else PROVIDER_CPU
            initializationError = null
            if (!useNnapi && preferNnapi) fellBackFromNnapi = true
            previous?.let { runCatching { it.close() } }
        } finally {
            runCatching { options.close() }
        }
    }

    private fun validateSession(candidate: OrtSession) {
        val inputs = candidate.inputInfo
        val input = inputs[INPUT_NAME] ?: inputs.values.firstOrNull()
            ?: error("Smart Turn model has no inputs")
        inputName = inputs.entries.firstOrNull { it.value === input }?.key ?: INPUT_NAME
        val inputInfo = input.info as? TensorInfo
            ?: error("Smart Turn input is not a tensor")
        if (inputInfo.type != ai.onnxruntime.OnnxJavaType.FLOAT) {
            error("Unexpected Smart Turn input type ${inputInfo.type}; expected float32")
        }
        val inputShape = inputInfo.shape
        if (inputShape.size != 3 ||
            inputShape[1].takeIf { it > 0 } != N_MELS.toLong() ||
            inputShape[2].takeIf { it > 0 } != N_FRAMES.toLong() ||
            (inputShape[0] > 0 && inputShape[0] != 1L)
        ) {
            error(
                "Unexpected Smart Turn input shape ${inputShape.contentToString()}; " +
                    "expected [1, 80, 800] float32",
            )
        }

        val outputs = candidate.outputInfo
        val output = outputs.values.firstOrNull()
            ?: error("Smart Turn model has no outputs")
        outputName = outputs.entries.firstOrNull { it.value === output }?.key
        val outputInfo = output.info as? TensorInfo
            ?: error("Smart Turn output is not a tensor")
        if (outputInfo.type != ai.onnxruntime.OnnxJavaType.FLOAT) {
            error("Unexpected Smart Turn output type ${outputInfo.type}; expected float32")
        }
        val outputShape = outputInfo.shape
        // A single completion probability: scalar, [1], or [1,1] (the official graph
        // uses [batch,1] with a symbolic batch). Reject any known non-1 dimension.
        if (outputShape.size > 2 || outputShape.any { it > 0 && it != 1L }) {
            error(
                "Unexpected Smart Turn output shape ${outputShape.contentToString()}; " +
                    "expected one float probability",
            )
        }
    }

    @Synchronized
    override fun infer(features: FloatArray): Float {
        check(!closed) { "SmartTurnOrtBackend is closed" }
        require(features.size == FEATURE_COUNT) {
            "Expected $FEATURE_COUNT features, got ${features.size}"
        }
        val candidate = session ?: error(initializationError ?: "Smart Turn session is not initialized")

        return try {
            runSession(candidate, features)
        } catch (throwable: Throwable) {
            if (activeProvider == PROVIDER_NNAPI) {
                Log.w(TAG, "NNAPI Smart Turn inference failed; retrying on CPU", throwable)
                fellBackFromNnapi = true
                try {
                    createSession(useNnapi = false)
                    val cpuSession = session ?: error("CPU fallback session is unavailable")
                    runSession(cpuSession, features)
                } catch (cpuFailure: Throwable) {
                    initializationError = cpuFailure.message ?: cpuFailure.javaClass.simpleName
                    closed = true
                    runCatching { session?.close() }
                    session = null
                    throw cpuFailure
                }
            } else {
                initializationError = throwable.message ?: throwable.javaClass.simpleName
                closed = true
                runCatching { session?.close() }
                session = null
                throw throwable
            }
        }
    }

    private fun runSession(candidate: OrtSession, features: FloatArray): Float {
        val tensor = OnnxTensor.createTensor(
            environment,
            FloatBuffer.wrap(features),
            longArrayOf(1, N_MELS.toLong(), N_FRAMES.toLong()),
        )
        tensor.use { input ->
            val inputs = buildMap<String, OnnxTensor> { put(inputName, input) }
            candidate.run(inputs).use { result ->
                val output = result.get(0) as? OnnxTensor
                    ?: error("Smart Turn output is not a tensor")
                val buffer = output.floatBuffer
                if (buffer.remaining() <= 0) error("Smart Turn output is empty")
                return buffer.get(0)
            }
        }
    }

    override fun close() {
        synchronized(this) {
            if (closed) return
            closed = true
            runCatching { session?.close() }
            session = null
        }
    }

    companion object {
        private const val TAG = "SmartTurnOrt"
        private const val INPUT_NAME = "input_features"
        private const val FEATURE_COUNT = 80 * 800
        private const val N_MELS = 80
        private const val N_FRAMES = 800
        const val PROVIDER_CPU = "cpu"
        const val PROVIDER_NNAPI = "nnapi"

        /** `true` when the ONNX Runtime Java/native bridge can be loaded in this process. */
        fun isRuntimeAvailable(): Boolean = try {
            OrtEnvironment.getEnvironment()
            true
        } catch (throwable: Throwable) {
            Log.w(TAG, "ONNX Runtime is unavailable", throwable)
            false
        }

        /**
         * Loads [modelFile] with a CPU session and checks the expected input/output
         * tensor shapes. Used by the model manager after download/import.
         */
        fun verifyModelFile(modelFile: File): Result<Unit> = runCatching {
            require(modelFile.isFile) { "Smart Turn model file does not exist" }
            val backend = SmartTurnOrtBackend(modelFile, preferNnapi = false)
            try {
                check(backend.isAvailable) {
                    backend.error ?: "Smart Turn ONNX session could not be created"
                }
                val features = FloatArray(FEATURE_COUNT)
                val probability = backend.infer(features)
                check(probability.isFinite()) { "Smart Turn model returned a non-finite value" }
                check(probability in 0f..1f) {
                    "Smart Turn model output $probability is not a completion probability"
                }
            } finally {
                backend.close()
            }
        }

        /**
         * Computes a streaming SHA-256. Kept here so the model download path and tests
         * share the exact same implementation.
         */
        fun sha256(file: File): String {
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered(64 * 1024).use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") {
                (it.toInt() and 0xff).toString(16).padStart(2, '0')
            }
        }
    }
}
