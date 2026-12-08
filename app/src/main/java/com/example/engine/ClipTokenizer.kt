package com.example.engine

import org.json.JSONObject
import java.io.File
import java.util.Locale

class ClipTokenizer(
    private val vocab: Map<String, Int>,
    private val bpeRanks: Map<Pair<String, String>, Int>
) {
    companion object {
        const val MAX_LENGTH = 77
        const val BOS_TOKEN_ID = 49406
        const val EOS_TOKEN_ID = 49407
        private val TOKEN_PATTERN = Regex(
            "<\\|startoftext\\|>|<\\|endoftext\\|>|'s|'t|'re|'ve|'m|'ll|'d|[\\p{L}]+|[\\p{N}]|[^\\s\\p{L}\\p{N}]+"
        )

        fun loadFromFiles(vocabFile: File?, mergesFile: File?): ClipTokenizer {
            val vocabMap = mutableMapOf<String, Int>()
            if (vocabFile != null && vocabFile.exists()) {
                runCatching {
                    val json = JSONObject(vocabFile.readText(Charsets.UTF_8))
                    val keys = json.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        vocabMap[key] = json.getInt(key)
                    }
                }
            }

            val ranksMap = mutableMapOf<Pair<String, String>, Int>()
            if (mergesFile != null && mergesFile.exists()) {
                runCatching {
                    mergesFile.useLines(Charsets.UTF_8) { lines ->
                        var rank = 0
                        lines.drop(1).forEach { line ->
                            val parts = line.trim().split(' ')
                            if (parts.size == 2) {
                                ranksMap[parts[0] to parts[1]] = rank++
                            }
                        }
                    }
                }
            }
            return ClipTokenizer(vocabMap, ranksMap)
        }
    }

    /**
     * Tokenizes raw prompt text verbatim with zero content filtering or blocklists.
     */
    fun encode(text: String, maxLength: Int = MAX_LENGTH): IntArray {
        val result = IntArray(maxLength) { EOS_TOKEN_ID }
        result[0] = BOS_TOKEN_ID

        val normalized = text.trim()
            .replace(Regex("\\s+"), " ")
            .lowercase(Locale.US)

        if (normalized.isEmpty()) {
            return result
        }

        val tokenIds = mutableListOf<Int>()
        if (vocab.isNotEmpty()) {
            for (match in TOKEN_PATTERN.findAll(normalized)) {
                val piece = match.value
                for (bpeToken in bpe(piece)) {
                    val id = vocab[bpeToken]
                    if (id != null) {
                        tokenIds.add(id)
                    } else {
                        for (ch in bpeToken) {
                            tokenIds.add(vocab[ch.toString()] ?: (ch.code % 49000).coerceAtLeast(1))
                        }
                    }
                }
            }
        } else {
            // Deterministic fallback when model directory omits vocab.json
            val words = normalized.split(' ').filter { it.isNotBlank() }
            for (word in words) {
                var hash = 2166136261u
                for (b in word.toByteArray(Charsets.UTF_8)) {
                    hash = (hash xor b.toUInt()) * 16777619u
                }
                tokenIds.add(((hash % 49000u).toInt()).coerceAtLeast(1))
            }
        }

        val count = minOf(tokenIds.size, maxLength - 2)
        for (i in 0 until count) {
            result[i + 1] = tokenIds[i]
        }
        result[count + 1] = EOS_TOKEN_ID
        return result
    }

    private fun bpe(token: String): List<String> {
        if (token.isEmpty()) return emptyList()
        val wholeWord = "$token</w>"
        if (vocab.containsKey(wholeWord)) return listOf(wholeWord)
        var word = token.map { it.toString() }.toMutableList()
        word[word.lastIndex] = word.last() + "</w>"
        if (bpeRanks.isEmpty() || word.size == 1) return word

        while (word.size > 1) {
            var bestPair: Pair<String, String>? = null
            var bestRank = Int.MAX_VALUE
            for (i in 0 until word.size - 1) {
                val pair = word[i] to word[i + 1]
                val rank = bpeRanks[pair]
                if (rank != null && rank < bestRank) {
                    bestRank = rank
                    bestPair = pair
                }
            }
            val pairToMerge = bestPair ?: break
            val nextWord = mutableListOf<String>()
            var i = 0
            while (i < word.size) {
                if (i < word.size - 1 && word[i] == pairToMerge.first && word[i + 1] == pairToMerge.second) {
                    nextWord.add(pairToMerge.first + pairToMerge.second)
                    i += 2
                } else {
                    nextWord.add(word[i])
                    i += 1
                }
            }
            word = nextWord
        }
        return word
    }
}
