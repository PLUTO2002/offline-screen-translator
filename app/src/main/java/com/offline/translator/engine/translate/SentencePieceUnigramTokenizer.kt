package com.offline.translator.engine.translate

import org.json.JSONObject
import java.io.File

class SentencePieceUnigramTokenizer private constructor(
    private val pieceToId: Map<String, Int>,
    private val idToPiece: Map<Int, String>,
    private val pieceScores: Map<String, Float>,
    val padId: Int,
    val eosId: Int,
    val unkId: Int,
    val decoderStartTokenId: Int
) {
    companion object {
        private const val SPIECE_UNDERLINE = "\u2581"

        fun loadFromJsonFile(file: File): SentencePieceUnigramTokenizer? {
            if (!file.exists() || file.length() < 32L) return null
            return runCatching {
                val root = JSONObject(file.readText(Charsets.UTF_8))
                val vocabObj = root.getJSONObject("vocab")
                val scoresObj = root.optJSONObject("scores")
                val pieceToId = HashMap<String, Int>(vocabObj.length())
                val idToPiece = HashMap<Int, String>(vocabObj.length())
                val pieceScores = HashMap<String, Float>(vocabObj.length())

                val keys = vocabObj.keys()
                while (keys.hasNext()) {
                    val piece = keys.next()
                    val id = vocabObj.getInt(piece)
                    pieceToId[piece] = id
                    idToPiece[id] = piece
                    pieceScores[piece] = scoresObj?.optDouble(piece, -10.0)?.toFloat() ?: -10.0f
                }

                val padId = root.optInt("pad_token_id", pieceToId["<pad>"] ?: 0)
                val eosId = root.optInt("eos_token_id", pieceToId["</s>"] ?: 1)
                val unkId = root.optInt("unk_token_id", pieceToId["<unk>"] ?: 2)
                val decStartId = root.optInt("decoder_start_token_id", padId)

                SentencePieceUnigramTokenizer(
                    pieceToId = pieceToId,
                    idToPiece = idToPiece,
                    pieceScores = pieceScores,
                    padId = padId,
                    eosId = eosId,
                    unkId = unkId,
                    decoderStartTokenId = decStartId
                )
            }.getOrNull()
        }
    }

    fun encode(text: String, maxLen: Int = 128): LongArray {
        val normalized = SPIECE_UNDERLINE + text.trim().replace(Regex("\\s+"), SPIECE_UNDERLINE)
        val n = normalized.length
        if (n == 0) return longArrayOf(eosId.toLong())

        val bestScore = FloatArray(n + 1) { Float.NEGATIVE_INFINITY }
        val bestPrev = IntArray(n + 1) { -1 }
        val bestTokenId = IntArray(n + 1) { unkId }
        bestScore[0] = 0f

        for (i in 0 until n) {
            if (bestScore[i].isInfinite()) continue
            val maxEnd = minOf(n, i + 24)
            var matchedAny = false
            for (end in (i + 1)..maxEnd) {
                val sub = normalized.substring(i, end)
                val id = pieceToId[sub]
                if (id != null) {
                    matchedAny = true
                    val score = bestScore[i] + (pieceScores[sub] ?: -8f)
                    if (score > bestScore[end]) {
                        bestScore[end] = score
                        bestPrev[end] = i
                        bestTokenId[end] = id
                    }
                }
            }
            if (!matchedAny) {
                val end = i + 1
                val score = bestScore[i] - 25f
                if (score > bestScore[end]) {
                    bestScore[end] = score
                    bestPrev[end] = i
                    bestTokenId[end] = unkId
                }
            }
        }

        val ids = ArrayList<Long>()
        var cursor = n
        while (cursor > 0 && bestPrev[cursor] >= 0) {
            ids.add(bestTokenId[cursor].toLong())
            cursor = bestPrev[cursor]
        }
        ids.reverse()
        if (ids.size >= maxLen) {
            ids.subList(maxLen - 1, ids.size).clear()
        }
        ids.add(eosId.toLong())
        return ids.toLongArray()
    }

    fun decode(ids: List<Int>): String {
        val sb = StringBuilder()
        for (id in ids) {
            if (id == padId || id == eosId || id == decoderStartTokenId) continue
            val piece = idToPiece[id] ?: continue
            if (piece.startsWith("<") && piece.endsWith(">")) continue
            sb.append(piece)
        }
        return sb.toString()
            .replace(SPIECE_UNDERLINE, " ")
            .trim()
    }
}
