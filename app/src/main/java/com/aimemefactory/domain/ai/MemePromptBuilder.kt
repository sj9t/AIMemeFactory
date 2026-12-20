package com.aimemefactory.domain.ai

/**
 * Builds structured Qwen2.5 ChatML prompts for batch meme caption generation, parses
 * numbered/bulleted completions cleanly, and supplies a zero-RAM rule-based fallback
 * (especially important because Qwen2.5-1.5B is weaker at Hindi & Hinglish fluency).
 */
object MemePromptBuilder {

    data class VisionPromptParts(
        val systemPrompt: String,
        val userPrompt: String,
    )

    /**
     * Builds multimodal prompt parts containing the `mtmd` media marker (`<__media__>`)
     * for offline vision-language models (SmolVLM / Qwen2-VL).
     */
    fun buildVisionPromptParts(
        analysis: ImageAnalysisResult,
        language: CaptionLanguage,
        mood: CaptionStyleMood,
        userTopic: String,
        batchCount: Int = 5,
    ): VisionPromptParts {
        val safeCount = batchCount.coerceIn(2, 6)
        val ocrSection = if (analysis.fullOcrText.isBlank()) "None" else analysis.fullOcrText
        val topicLine = if (userTopic.isBlank()) "Invent relatable meme angles directly from what you see in this image" else userTopic.trim()

        val languageGuidance = when (language) {
            CaptionLanguage.ENGLISH ->
                "Write in crisp, funny English meme style. Max 12 words per caption."
            CaptionLanguage.HINGLISH ->
                "Write in casual Roman Hinglish (Hindi words in English letters mixed with English). Max 12 words each."
            CaptionLanguage.HINDI_DEVANAGARI ->
                "Write short Hindi meme captions in Devanagari script. Max 10 words each."
        }

        val systemPrompt = buildString {
            append("You are a sharp meme caption writer looking directly at an image. ")
            append("Look closely at the characters, facial expressions, mood, lighting, and action in the picture. ")
            append("Write $safeCount short, funny meme captions directly reacting to what is happening in the image. ")
            append("Tone: ${mood.instructionHint}. ")
            append(languageGuidance)
            append(" Output ONLY a numbered list 1..$safeCount with no intro, no explanations, and no hashtags.")
        }

        val userPrompt = buildString {
            appendLine("<__media__>")
            appendLine("Visible text in image: $ocrSection")
            appendLine("Focus / topic hint: $topicLine")
            append("Write $safeCount distinct meme captions matching this exact image:")
        }

        return VisionPromptParts(systemPrompt = systemPrompt, userPrompt = userPrompt)
    }

    fun buildBatchPrompt(
        analysis: ImageAnalysisResult,
        language: CaptionLanguage,
        mood: CaptionStyleMood,
        userTopic: String,
        batchCount: Int = 5,
    ): String {
        val safeCount = batchCount.coerceIn(2, 6)
        val tagsText = if (analysis.uniqueTagLabels.isEmpty()) {
            "general everyday scene"
        } else {
            analysis.uniqueTagLabels.joinToString(", ")
        }
        val ocrSection = if (analysis.fullOcrText.isBlank()) {
            "None"
        } else {
            analysis.fullOcrText
        }
        val topicLine = if (userTopic.isBlank()) "Auto-detect funny meme angle" else userTopic.trim()

        val languageGuidance = when (language) {
            CaptionLanguage.ENGLISH ->
                "Write in crisp, natural English meme style. Max 12 words per caption."
            CaptionLanguage.HINGLISH ->
                "Write in casual Roman Hinglish (mix of everyday Hindi words in English letters + English, e.g. 'Jab weekend pe bhi client call aa jaye'). Keep grammar simple and punchy, max 12 words each."
            CaptionLanguage.HINDI_DEVANAGARI ->
                "Write short, simple Hindi captions in Devanagari script (e.g. 'जब चाय ठंडी हो जाए और काम बाकी हो'). Keep sentences short and clear, max 10 words each."
        }

        val fewShotExample = when (language) {
            CaptionLanguage.ENGLISH ->
                "1. Me pretending I understood the meeting\n2. Brain at 2 AM vs brain at 9 AM"
            CaptionLanguage.HINGLISH ->
                "1. Subah ka alarm vs meri neend\n2. Chai peene ke baad hi dimag chalta hai"
            CaptionLanguage.HINDI_DEVANAGARI ->
                "1. जब सोमवार सुबह अलार्म बजता है\n2. चाय के बिना ज़िंदगी अधूरी है"
        }

        val systemPrompt = buildString {
            append("You are an offline meme caption generator. ")
            append("Generate exactly $safeCount distinct, short meme captions or punchlines. ")
            append("Tone: ${mood.instructionHint}. ")
            append(languageGuidance)
            append(" Output ONLY a numbered list 1..$safeCount with no explanations or hashtags.")
        }

        val userPrompt = buildString {
            appendLine("Detected scene tags: $tagsText")
            appendLine("Text visible in image: $ocrSection")
            appendLine("Topic / context: $topicLine")
            appendLine("Example format:")
            appendLine(fewShotExample)
            append("Now generate $safeCount fresh captions:")
        }

        return "<|im_start|>system\n$systemPrompt<|im_end|>\n" +
            "<|im_start|>user\n$userPrompt<|im_end|>\n" +
            "<|im_start|>assistant\n"
    }

    /**
     * Parses raw LLM output into clean, deduplicated single/two-line captions.
     */
    fun parseBatchOutput(raw: String, maxCount: Int = 5): List<String> {
        if (raw.isBlank()) return emptyList()
        val linePrefixRegex = Regex("^\\s*(?:\\d+[.)\\]:-]?|[-*•])\\s*")
        val quoteTrimRegex = Regex("^[\"'“”‘’]+|[\"'“”‘’]+$")
        val hashtagRegex = Regex("\\s*#\\w+")

        return raw
            .replace("<|im_end|>", "")
            .replace("<|endoftext|>", "")
            .replace("<end_of_utterance>", "")
            .lines()
            .map { it.replace(linePrefixRegex, "").replace(hashtagRegex, "").trim() }
            .map { it.replace(quoteTrimRegex, "").trim() }
            .filter { line ->
                line.length in 6..120 &&
                    !line.startsWith("Here are", ignoreCase = true) &&
                    !line.startsWith("Sure", ignoreCase = true) &&
                    !line.startsWith("Note:", ignoreCase = true)
            }
            .distinct()
            .take(maxCount)
    }

    /**
     * Checks whether a Devanagari-requested output actually contains Devanagari characters
     * rather than slipping entirely back into English (a common Qwen 1.5B failure mode).
     */
    fun hasDevanagariScript(text: String): Boolean =
        text.any { ch -> ch in '\u0900'..'\u097F' }

    /**
     * Deterministic, zero-RAM fallback generator using detected object tags & OCR keywords
     * when RAM is constrained, model is unloaded, or Qwen 1.5B fails Hindi/Hinglish validation.
     */
    fun generateFallbackBatch(
        analysis: ImageAnalysisResult,
        language: CaptionLanguage,
        mood: CaptionStyleMood,
        userTopic: String,
        maxCount: Int = 5,
    ): List<String> {
        val primaryTag = analysis.uniqueTagLabels.firstOrNull()
        val subject = when {
            userTopic.isNotBlank() -> userTopic.trim()
            primaryTag != null -> primaryTag.lowercase()
            else -> "Monday"
        }

        val pool = when (language) {
            CaptionLanguage.ENGLISH -> listOf(
                "Me trying to act normal around $subject",
                "Nobody: / Absolutely nobody: / My brain about $subject:",
                "Expectation: calm $subject. Reality: pure chaos.",
                "POV: $subject just ruined your whole weekend plan",
                "That moment when $subject hits harder than Monday morning",
                "Step 1: Ignore $subject. Step 2: Panic.",
            )

            CaptionLanguage.HINGLISH -> listOf(
                "Jab $subject dekhte hi mood off ho jaye",
                "Expectation vs Reality: $subject edition",
                "Dost: bhai sab sorted hai. Le $subject:",
                "Mera dimag: mat kar. Dil: ek baar $subject try kar lete hain",
                "Subah ka plan vs raat ka $subject scene",
                "Bhai ye $subject toh out of syllabus aa gaya!",
            )

            CaptionLanguage.HINDI_DEVANAGARI -> listOf(
                "जब सब कुछ ठीक चल रहा हो और अचानक नया ड्रामा आ जाए",
                "उम्मीद बनाम हक़ीक़त — असली कहानी",
                "दिमाग़: अब सो जाओ। दिल: एक और मीम बना लेते हैं।",
                "दोस्त: प्लान पक्का है न? मैं: बस निकल ही रहा हूँ!",
                "सोमवार की सुबह और मेरी नींद — कभी न खत्म होने वाली जंग",
                "चाय ठंडी हो गई पर काम अभी भी बाकी है",
            )
        }

        val moodPrefix = when (mood) {
            CaptionStyleMood.SARCASTIC -> listOf("Totally fine. Everything about $subject is fine.")
            CaptionStyleMood.WHOLESOME -> listOf(
                when (language) {
                    CaptionLanguage.HINDI_DEVANAGARI -> "छोटी खुशियाँ और एक कप गरम चाय"
                    CaptionLanguage.HINGLISH -> "Chhoti khushiyan aur ek cup garam chai"
                    CaptionLanguage.ENGLISH -> "Little wins that make the whole week better"
                },
            )
            else -> emptyList()
        }

        return (moodPrefix + pool).distinct().take(maxCount)
    }
}
