package com.example.model

enum class VoiceGender {
    FEMALE,
    MALE,
}

data class DubbingVoice(
    val id: String,
    val apiVoiceName: String,
    val displayName: String,
    val gender: VoiceGender,
    val toneLabel: String,
    val description: String,
    val samplePhrase: String,
    val isDefault: Boolean = false,
)

object VoiceCatalog {
    val voices: List<DubbingVoice> = listOf(
        DubbingVoice(
            id = "aoede",
            apiVoiceName = "Aoede",
            displayName = "ليلى",
            gender = VoiceGender.FEMALE,
            toneLabel = "واضح وطبيعي",
            description = "صوت أنثوي دافئ ونقي مناسب للأفلام والوثائقيات والحوارات اليومية.",
            samplePhrase = "أهلاً بك، هذا صوت ليلى. أترجم وأدبلج المحتوى إلى عربية فصحى مبسطة وواضحة.",
            isDefault = true,
        ),
        DubbingVoice(
            id = "kore",
            apiVoiceName = "Kore",
            displayName = "سلمى",
            gender = VoiceGender.FEMALE,
            toneLabel = "متزن وحازم",
            description = "نبرة أنثوية واضحة ومتزنة مثالية للمحاضرات والأخبار والمحتوى التعليمي.",
            samplePhrase = "مرحباً بك، هذا صوت سلمى. أسلوب سلس ومباشر يجعل المتابعة مريحة للغاية.",
        ),
        DubbingVoice(
            id = "leda",
            apiVoiceName = "Leda",
            displayName = "نور",
            gender = VoiceGender.FEMALE,
            toneLabel = "حيوي وعصري",
            description = "صوت أنثوي شاب ومشرق يناسب البودكاست ومقاطع اليوتيوب والترفيه.",
            samplePhrase = "أهلاً! معك نور، صوت حيوي وطبيعي يواكب إيقاع الفيديو بسلاسة.",
        ),
        DubbingVoice(
            id = "zephyr",
            apiVoiceName = "Zephyr",
            displayName = "ياسمين",
            gender = VoiceGender.FEMALE,
            toneLabel = "هادئ وناعم",
            description = "نبرة أنثوية هادئة ومريحة للاستماع الطويل والقصص والوثائقيات.",
            samplePhrase = "أهلاً بك في صدى عربي. هذا صوت ياسمين الهادئ لمشاهدة ممتعة ومريحة.",
        ),
        DubbingVoice(
            id = "charon",
            apiVoiceName = "Charon",
            displayName = "طارق",
            gender = VoiceGender.MALE,
            toneLabel = "إخباري وعميق",
            description = "صوت ذكوري عميق وواثق يناسب التقارير والوثائقيات والمشاهد الدرامية.",
            samplePhrase = "مرحباً بك، هذا صوت طارق. نبرة عميقة وواضحة تناسب الوثائقيات والبرامج الحوارية.",
        ),
        DubbingVoice(
            id = "puck",
            apiVoiceName = "Puck",
            displayName = "عمر",
            gender = VoiceGender.MALE,
            toneLabel = "طبيعي وودود",
            description = "صوت ذكوري قريب وطبيعي مثالي للشروحات والمراجعات والمحتوى التقني.",
            samplePhrase = "أهلاً بك، معك عمر. سأقدم لك الدبلجة العربية بصوت طبيعي وسهل الفهم.",
        ),
        DubbingVoice(
            id = "orus",
            apiVoiceName = "Orus",
            displayName = "كريم",
            gender = VoiceGender.MALE,
            toneLabel = "رصين وهادئ",
            description = "نبرة ذكورية هادئة ومتماسكة تمنح وضوحاً عالياً دون إجهاد السمع.",
            samplePhrase = "مرحباً، هذا صوت كريم. دبلجة متزنة وواضحة تحافظ على متعة المشاهدة.",
        ),
    )

    val defaultVoice: DubbingVoice = voices.first { it.isDefault }

    fun findById(id: String): DubbingVoice =
        voices.firstOrNull { it.id == id } ?: defaultVoice
}
