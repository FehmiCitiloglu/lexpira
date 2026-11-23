package com.lexpira.feature.research

import com.lexpira.core.common.preferences.AppLanguage

enum class AcademicTemplateId {
    KESHAV_THREE_PASS,
    IMRAD,
    PICO,
    CASP_CRITICAL_APPRAISAL,
}

data class AcademicNoteTemplate(
    val id: AcademicTemplateId,
    val name: String,
    val subtitle: String,
    val markdownBody: String,
)

/**
 * Built-in academic reading and critical appraisal templates (Keshav 3-Pass, IMRaD, PICO, CASP),
 * localized for Turkish and English with zero network dependency.
 */
object AcademicNoteTemplates {

    fun forLanguage(language: AppLanguage): List<AcademicNoteTemplate> =
        if (language == AppLanguage.TURKISH) turkishTemplates else englishTemplates

    private val englishTemplates: List<AcademicNoteTemplate> = listOf(
        AcademicNoteTemplate(
            id = AcademicTemplateId.KESHAV_THREE_PASS,
            name = "Keshav 3-Pass Method",
            subtitle = "Structured paper reading: 5 Cs, figures/assumptions, virtual re-implementation",
            markdownBody = """
                # Keshav 3-Pass Reading Note

                ## Pass 1 — Bird's-Eye View (5 Cs)
                - **Category:** What type of paper is this?
                - **Context:** Which other papers is it related to? [[Related Paper]]
                - **Correctness:** Do the assumptions appear valid?
                - **Contributions:** What are the main contributions?
                - **Clarity:** Is the paper well written?

                ## Pass 2 — Grasp the Content
                - Key figures, tables, and diagrams:
                - Unread references to follow up:
                - [ ] Verify core experimental setup
                - [ ] Check key baseline comparisons

                ## Pass 3 — Virtual Re-implementation
                - Hidden assumptions and failure modes:
                - Ideas for future work / synthesis:
            """.trimIndent(),
        ),
        AcademicNoteTemplate(
            id = AcademicTemplateId.IMRAD,
            name = "IMRaD Summary",
            subtitle = "Introduction, Methods, Results, and Discussion",
            markdownBody = """
                # IMRaD Paper Summary

                ## Introduction & Research Question
                - Problem statement:
                - Core hypothesis / gap addressed:

                ## Methods
                - Study design / model architecture:
                - Dataset & evaluation metrics:

                ## Results
                | Metric | Baseline | Proposed |
                | --- | --- | --- |
                | Primary | - | - |

                ## Discussion & Limitations
                - Main takeaways:
                - Limitations / threats to validity:
            """.trimIndent(),
        ),
        AcademicNoteTemplate(
            id = AcademicTemplateId.PICO,
            name = "PICO Evidence Extraction",
            subtitle = "Population, Intervention, Comparison, Outcome",
            markdownBody = """
                # PICO Evidence Note

                - **P — Population / Problem:** Describe participants, sample size, or domain.
                - **I — Intervention / Exposure:** Treatment, method, or independent variable.
                - **C — Comparison / Control:** Baseline, placebo, or alternative approach.
                - **O — Outcome:** Primary and secondary endpoints with effect size.

                ## Clinical / Practical Relevance
                - Confidence in evidence:
                - [ ] Cross-check with systematic review or meta-analysis
            """.trimIndent(),
        ),
        AcademicNoteTemplate(
            id = AcademicTemplateId.CASP_CRITICAL_APPRAISAL,
            name = "CASP Critical Appraisal",
            subtitle = "Validity, precision of results, and local applicability checklist",
            markdownBody = """
                # CASP Critical Appraisal

                ## Section A — Are the results valid?
                - [ ] Clearly focused research question?
                - [ ] Appropriate methodology and recruitment/sampling?
                - [ ] Potential confounders and bias adequately controlled?

                ## Section B — What are the results?
                - Effect size and confidence intervals:
                - Precision and statistical power:

                ## Section C — Will the results help locally?
                - [ ] Applicable to target population / setting?
                - [ ] All important outcomes considered?
                - Overall appraisal notes:
            """.trimIndent(),
        ),
    )

    private val turkishTemplates: List<AcademicNoteTemplate> = listOf(
        AcademicNoteTemplate(
            id = AcademicTemplateId.KESHAV_THREE_PASS,
            name = "Keshav 3-Geçiş Yöntemi",
            subtitle = "Yapılandırılmış makale okuma: 5C özeti, şekil/varsayım analizi, derin eleştiri",
            markdownBody = """
                # Keshav 3-Geçiş Okuma Notu

                ## 1. Geçiş — Kuş Bakışı (5C)
                - **Kategori:** Makalenin türü nedir?
                - **Bağlam:** Hangi çalışmalarla ilişkili? [[İlgili Makale]]
                - **Doğruluk:** Varsayımlar geçerli görünüyor mu?
                - **Katkılar:** Temel katkılar nelerdir?
                - **Açıklık:** Makale anlaşılır yazılmış mı?

                ## 2. Geçiş — İçeriği Kavrama
                - Kritik şekiller, tablolar ve diyagramlar:
                - İncelenecek kaynakçalar:
                - [ ] Deneysel kurulumu doğrula
                - [ ] Temel kıyaslama (baseline) sonuçlarını kontrol et

                ## 3. Geçiş — Sanal Yeniden Uygulama
                - Gizli varsayımlar ve olası hata durumları:
                - Gelecek çalışma / sentez fikirleri:
            """.trimIndent(),
        ),
        AcademicNoteTemplate(
            id = AcademicTemplateId.IMRAD,
            name = "IMRaD Özeti",
            subtitle = "Giriş, Yöntem, Bulgular ve Tartışma",
            markdownBody = """
                # IMRaD Makale Özeti

                ## Giriş ve Araştırma Sorusu
                - Problem tanımı:
                - Temel hipotez / literatür boşluğu:

                ## Yöntem (Methods)
                - Araştırma tasarımı / model mimarisi:
                - Veri seti ve değerlendirme metrikleri:

                ## Bulgular (Results)
                | Metrik | Temel Model | Önerilen |
                | --- | --- | --- |
                | Birincil | - | - |

                ## Tartışma ve Sınırlılıklar
                - Ana çıkarımlar:
                - Sınırlılıklar / geçerlilik tehditleri:
            """.trimIndent(),
        ),
        AcademicNoteTemplate(
            id = AcademicTemplateId.PICO,
            name = "PICO Kanıt Çıkarımı",
            subtitle = "Popülasyon, Müdahale, Karşılaştırma, Sonuç",
            markdownBody = """
                # PICO Kanıt Notu

                - **P — Popülasyon / Problem:** Katılımcılar, örneklem büyüklüğü veya alan.
                - **I — Müdahale / Maruziyet:** Uygulanan yöntem, tedavi veya bağımsız değişken.
                - **C — Karşılaştırma / Kontrol:** Kontrol grubu veya alternatif yaklaşım.
                - **O — Sonuç (Outcome):** Birincil ve ikincil çıktılar, etki büyüklüğü.

                ## Klinik / Pratik Önem
                - Kanıt güven düzeyi:
                - [ ] Sistematik derleme veya meta-analiz ile çapraz kontrol yap
            """.trimIndent(),
        ),
        AcademicNoteTemplate(
            id = AcademicTemplateId.CASP_CRITICAL_APPRAISAL,
            name = "CASP Eleştirel Değerlendirme",
            subtitle = "Geçerlilik, sonuç hassasiyeti ve uygulanabilirlik kontrol listesi",
            markdownBody = """
                # CASP Eleştirel Değerlendirme

                ## Bölüm A — Sonuçlar geçerli mi?
                - [ ] Araştırma sorusu net biçimde tanımlanmış mı?
                - [ ] Metodoloji ve örnekleme uygun mu?
                - [ ] Karıştırıcı etkenler ve yanlılık (bias) kontrol edilmiş mi?

                ## Bölüm B — Sonuçlar nelerdir?
                - Etki büyüklüğü ve güven aralıkları:
                - Hassasiyet ve istatistiksel güç:

                ## Bölüm C — Sonuçlar yerel bağlamda yararlı mı?
                - [ ] Hedef popülasyona / alana uygulanabilir mi?
                - [ ] Tüm önemli çıktılar dikkate alınmış mı?
                - Genel değerlendirme notları:
            """.trimIndent(),
        ),
    )
}
