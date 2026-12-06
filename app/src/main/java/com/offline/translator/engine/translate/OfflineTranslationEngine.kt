package com.offline.translator.engine.translate

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.LruCache
import com.offline.translator.domain.model.BundledModelInfo
import com.offline.translator.domain.model.SourceLanguage
import com.offline.translator.domain.model.TargetLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.LongBuffer

class OfflineTranslationEngine(private val context: Context) {

    private val translationCache = LruCache<String, String>(600)
    private val modelMutex = Mutex()
    private val ortEnv: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }

    private data class LoadedPairRuntime(
        val encoderSession: OrtSession,
        val decoderSession: OrtSession,
        val tokenizer: SentencePieceUnigramTokenizer
    )

    private val loadedRuntimes = mutableMapOf<String, LoadedPairRuntime>()

    private val modelRegistry = listOf(
        ModelSpec("en-th", SourceLanguage.ENGLISH, "en_th_encoder_int8.onnx", "en_th_decoder_int8.onnx", "vocab_en_th.json", 48.5),
        ModelSpec("ja-th", SourceLanguage.JAPANESE, "ja_th_encoder_int8.onnx", "ja_th_decoder_int8.onnx", "vocab_ja_th.json", 54.0),
        ModelSpec("zh-th", SourceLanguage.CHINESE, "zh_th_encoder_int8.onnx", "zh_th_decoder_int8.onnx", "vocab_zh_th.json", 52.0),
        ModelSpec("ko-th", SourceLanguage.KOREAN, "ko_th_encoder_int8.onnx", "ko_th_decoder_int8.onnx", "vocab_ko_th.json", 51.5)
    )

    private data class ModelSpec(
        val pairCode: String,
        val sourceLang: SourceLanguage,
        val encoderFile: String,
        val decoderFile: String,
        val vocabFile: String,
        val expectedSizeMb: Double
    )

    fun getBundledModelsStatus(): List<BundledModelInfo> {
        val assetFiles = runCatching { context.assets.list("models")?.toSet() ?: emptySet() }
            .getOrDefault(emptySet())
        val internalDir = File(context.filesDir, "offline_models")

        return modelRegistry.map { spec ->
            val inAssets = assetFiles.contains(spec.encoderFile) &&
                assetFiles.contains(spec.decoderFile) &&
                assetFiles.contains(spec.vocabFile)

            val encInternal = File(internalDir, spec.encoderFile)
            val decInternal = File(internalDir, spec.decoderFile)
            val vocInternal = File(internalDir, spec.vocabFile)
            val inInternal = encInternal.exists() && decInternal.exists() && vocInternal.exists() &&
                encInternal.length() > 1024L && decInternal.length() > 1024L

            val totalBytes = if (inInternal) {
                encInternal.length() + decInternal.length() + vocInternal.length()
            } else 0L

            BundledModelInfo(
                pairCode = spec.pairCode,
                sourceLang = spec.sourceLang,
                targetLang = TargetLanguage.THAI,
                assetFileName = "${spec.encoderFile} + ${spec.decoderFile}",
                expectedSizeMb = spec.expectedSizeMb,
                isInstalledInAssets = inAssets,
                isExtractedToInternal = inInternal,
                actualSizeBytes = totalBytes
            )
        }
    }

    suspend fun extractBundledModelsToInternal(): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val internalDir = File(context.filesDir, "offline_models").apply { mkdirs() }
            val assetFiles = context.assets.list("models")?.toSet() ?: emptySet()
            var extractedPairs = 0

            for (spec in modelRegistry) {
                val needed = listOf(spec.encoderFile, spec.decoderFile, spec.vocabFile)
                if (needed.all { assetFiles.contains(it) }) {
                    for (fn in needed) {
                        val outFile = File(internalDir, fn)
                        if (!outFile.exists() || outFile.length() == 0L) {
                            context.assets.open("models/$fn").use { input ->
                                FileOutputStream(outFile).use { output -> input.copyTo(output) }
                            }
                        }
                    }
                    extractedPairs++
                }
            }
            extractedPairs
        }
    }

    suspend fun translateOffline(
        text: String,
        sourceLang: SourceLanguage
    ): Pair<String, Boolean> = withContext(Dispatchers.Default) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return@withContext "" to false

        val resolvedLang = if (sourceLang == SourceLanguage.AUTO) SourceLanguage.ENGLISH else sourceLang
        val cacheKey = "${resolvedLang.code}->$cleanText"
        translationCache.get(cacheKey)?.let { cached ->
            return@withContext cached to false
        }

        val spec = modelRegistry.find { it.sourceLang == resolvedLang }
        val status = getBundledModelsStatus().find { it.sourceLang == resolvedLang }
        if (spec == null || status == null || !status.isReadyOffline) {
            val notice = "[ไม่พบไฟล์โมเดล Offline: ${spec?.pairCode ?: resolvedLang.code}] $cleanText"
            return@withContext notice to true
        }

        val runtime = getOrLoadRuntime(spec)
            ?: return@withContext "[โหลดโมเดลไม่สำเร็จ: ${spec.pairCode}] $cleanText" to true

        val translated = runCatching {
            runSeq2SeqGreedyDecode(runtime, cleanText)
        }.getOrElse { err ->
            "[ข้อผิดพลาดขณะแปล: ${err.localizedMessage}] $cleanText"
        }

        val isFallback = translated.startsWith("[ข้อผิดพลาดขณะแปล")
        if (!isFallback) {
            translationCache.put(cacheKey, translated)
        }
        translated to isFallback
    }

    private suspend fun getOrLoadRuntime(spec: ModelSpec): LoadedPairRuntime? = modelMutex.withLock {
        loadedRuntimes[spec.pairCode]?.let { return it }

        val internalDir = File(context.filesDir, "offline_models").apply { mkdirs() }
        val needed = listOf(spec.encoderFile, spec.decoderFile, spec.vocabFile)
        val assetFiles = runCatching { context.assets.list("models")?.toSet() ?: emptySet() }.getOrDefault(emptySet())

        for (fn in needed) {
            val outFile = File(internalDir, fn)
            if (!outFile.exists() && assetFiles.contains(fn)) {
                runCatching {
                    context.assets.open("models/$fn").use { input ->
                        FileOutputStream(outFile).use { output -> input.copyTo(output) }
                    }
                }
            }
            if (!outFile.exists()) return null
        }

        return runCatching {
            val tokenizer = SentencePieceUnigramTokenizer.loadFromJsonFile(File(internalDir, spec.vocabFile))
                ?: return null

            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(2)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            val encSession = ortEnv.createSession(File(internalDir, spec.encoderFile).absolutePath, opts)
            val decSession = ortEnv.createSession(File(internalDir, spec.decoderFile).absolutePath, opts)

            LoadedPairRuntime(encSession, decSession, tokenizer).also {
                loadedRuntimes[spec.pairCode] = it
            }
        }.getOrNull()
    }

    private fun runSeq2SeqGreedyDecode(runtime: LoadedPairRuntime, inputText: String): String {
        val inputIds = runtime.tokenizer.encode(inputText, maxLen = 96)
        val seqLen = inputIds.size.toLong()
        val attentionMask = LongArray(inputIds.size) { 1L }

        val inputIdsTensor = OnnxTensor.createTensor(ortEnv, LongBuffer.wrap(inputIds), longArrayOf(1L, seqLen))
        val attnMaskTensor = OnnxTensor.createTensor(ortEnv, LongBuffer.wrap(attentionMask), longArrayOf(1L, seqLen))

        var encoderHiddenTensor: OnnxTensor? = null
        try {
            val encInputs = mapOf(
                "input_ids" to inputIdsTensor,
                "attention_mask" to attnMaskTensor
            )
            val encResult = runtime.encoderSession.run(encInputs)
            encoderHiddenTensor = encResult.get(0) as OnnxTensor

            val generatedIds = mutableListOf(runtime.tokenizer.decoderStartTokenId)
            val maxTargetTokens = 96

            for (step in 0 until maxTargetTokens) {
                val decIdsArr = generatedIds.map { it.toLong() }.toLongArray()
                val decTensor = OnnxTensor.createTensor(
                    ortEnv,
                    LongBuffer.wrap(decIdsArr),
                    longArrayOf(1L, decIdsArr.size.toLong())
                )
                try {
                    val decInputs = mutableMapOf<String, OnnxTensor>(
                        "input_ids" to decTensor,
                        "encoder_hidden_states" to encoderHiddenTensor
                    )
                    if (runtime.decoderSession.inputNames.contains("encoder_attention_mask")) {
                        decInputs["encoder_attention_mask"] = attnMaskTensor
                    }
                    val decResult = runtime.decoderSession.run(decInputs)
                    decResult.use { res ->
                        @Suppress("UNCHECKED_CAST")
                        val logits = res.get(0).value as Array<Array<FloatArray>>
                        val lastStepLogits = logits[0][logits[0].size - 1]
                        var bestId = 0
                        var bestScore = Float.NEGATIVE_INFINITY
                        for (i in lastStepLogits.indices) {
                            if (lastStepLogits[i] > bestScore) {
                                bestScore = lastStepLogits[i]
                                bestId = i
                            }
                        }
                        if (bestId == runtime.tokenizer.eosId) {
                            return runtime.tokenizer.decode(generatedIds)
                        }
                        generatedIds.add(bestId)
                    }
                } finally {
                    decTensor.close()
                }
            }
            return runtime.tokenizer.decode(generatedIds)
        } finally {
            encoderHiddenTensor?.close()
            inputIdsTensor.close()
            attnMaskTensor.close()
        }
    }

    fun releaseMemory() {
        loadedRuntimes.values.forEach {
            runCatching { it.encoderSession.close() }
            runCatching { it.decoderSession.close() }
        }
        loadedRuntimes.clear()
        translationCache.evictAll()
    }
}
