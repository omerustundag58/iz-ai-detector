package com.omer.izdetector.data

/** Shared contract for the two on-device tokenizers. */
interface TextTokenizer {
    /** Padding token id used when batching variable-length sequences. */
    val padId: Int

    /** True for BERT-style models that also expect `token_type_ids`. */
    val needsTokenTypeIds: Boolean

    /** Encodes [text] with special tokens, truncated to 512 tokens. */
    fun encode(text: String): IntArray
}

internal fun isUnicodeWhitespace(codePoint: Int): Boolean {
    if (codePoint == ' '.code || codePoint == '\t'.code || codePoint == '\n'.code || codePoint == '\r'.code) {
        return true
    }
    return Character.getType(codePoint) == Character.SPACE_SEPARATOR.toInt()
}

internal fun isUnicodeControl(codePoint: Int): Boolean {
    return when (Character.getType(codePoint)) {
        Character.CONTROL.toInt(),
        Character.FORMAT.toInt(),
        Character.SURROGATE.toInt(),
        Character.PRIVATE_USE.toInt(),
        Character.UNASSIGNED.toInt(),
        -> true
        else -> false
    }
}

internal fun isUnicodePunctuation(codePoint: Int): Boolean {
    if ((codePoint in 33..47) || (codePoint in 58..64) || (codePoint in 91..96) || (codePoint in 123..126)) {
        return true
    }
    return when (Character.getType(codePoint)) {
        Character.CONNECTOR_PUNCTUATION.toInt(),
        Character.DASH_PUNCTUATION.toInt(),
        Character.START_PUNCTUATION.toInt(),
        Character.END_PUNCTUATION.toInt(),
        Character.INITIAL_QUOTE_PUNCTUATION.toInt(),
        Character.FINAL_QUOTE_PUNCTUATION.toInt(),
        Character.OTHER_PUNCTUATION.toInt(),
        -> true
        else -> false
    }
}

internal fun isChineseCodePoint(codePoint: Int): Boolean {
    return (codePoint in 0x4E00..0x9FFF) ||
        (codePoint in 0x3400..0x4DBF) ||
        (codePoint in 0x20000..0x2A6DF) ||
        (codePoint in 0x2A700..0x2B73F) ||
        (codePoint in 0x2B740..0x2B81F) ||
        (codePoint in 0x2B820..0x2CEAF) ||
        (codePoint in 0xF900..0xFAFF) ||
        (codePoint in 0x2F800..0x2FA1F)
}
