package com.lexpira.core.dictionary.provider

import com.lexpira.core.dictionary.domain.AcademicDomain
import com.lexpira.core.dictionary.domain.DictionaryDataProvider
import com.lexpira.core.dictionary.domain.DictionaryPack
import com.lexpira.core.dictionary.domain.EntryId
import com.lexpira.core.dictionary.domain.InflectedForm
import com.lexpira.core.dictionary.domain.LexicalEntry
import com.lexpira.core.dictionary.domain.LexicalProvenance
import com.lexpira.core.dictionary.domain.LexicalSense
import com.lexpira.core.dictionary.domain.PackCapability
import com.lexpira.core.dictionary.domain.PackId
import com.lexpira.core.dictionary.domain.PartOfSpeech
import com.lexpira.core.dictionary.domain.Pronunciation
import com.lexpira.core.dictionary.domain.RelationKind
import com.lexpira.core.dictionary.domain.SenseExample
import com.lexpira.core.dictionary.domain.SenseId
import com.lexpira.core.dictionary.domain.SenseRelation
import com.lexpira.core.dictionary.domain.TranslatedGloss

/**
 * Curated offline EN-TR academic, technical, and polysemous lexicon bundled inside the app
 * so S Pen hover, multi-sense dictionary lookups, contextual ranking, synonyms, and
 * flashcard creation work immediately out-of-the-box before importing large SQLite packs.
 */
object BuiltInAcademicLexicon {

    private const val SOURCE_ID = "lexpira-builtin-academic"

    private val provenance = LexicalProvenance.Dataset(
        sourceId = SOURCE_ID,
        sourceVersion = "2026.1",
        licenseId = "CC-BY-SA-4.0",
        attribution = "Lexpira Built-in Academic Lexicon (EN-TR)",
    )

    private data class SenseSpec(
        val pos: PartOfSpeech,
        val gloss: String,
        val tr: String,
        val domain: AcademicDomain? = AcademicDomain.GENERAL_ACADEMIC,
        val synonyms: List<String> = emptyList(),
        val example: String? = null,
        val exampleTr: String? = null,
    )

    private fun entry(
        lemma: String,
        ipa: String? = null,
        etymology: String? = null,
        forms: List<String> = emptyList(),
        vararg senses: SenseSpec,
    ): LexicalEntry {
        val entryId = EntryId("builtin:en:$lemma")
        val lexicalSenses = senses.mapIndexed { index, spec ->
            val senseId = SenseId("builtin:en:$lemma:$index")
            LexicalSense(
                id = senseId,
                lexicalEntryId = entryId,
                partOfSpeech = spec.pos,
                gloss = spec.gloss,
                translatedGlosses = listOf(TranslatedGloss("tr", spec.tr, provenance)),
                domain = spec.domain,
                usageLabels = listOfNotNull(spec.domain?.name?.lowercase()?.replace('_', ' ')),
                synonyms = spec.synonyms.map { syn ->
                    SenseRelation(
                        text = syn,
                        targetSenseId = null,
                        relationKind = RelationKind.SYNONYM,
                        usageNote = null,
                        provenance = provenance,
                    )
                },
                antonyms = emptyList(),
                examples = listOfNotNull(
                    spec.example?.let { SenseExample(it, spec.exampleTr, provenance) },
                ),
                provenance = provenance,
                sourceSenseId = senseId.value,
            )
        }
        return LexicalEntry(
            id = entryId,
            language = "en",
            lemma = lemma,
            normalizedLemma = lemma,
            displayForm = lemma,
            pronunciation = ipa?.let { Pronunciation(it) },
            etymology = etymology,
            forms = forms.distinct().map { InflectedForm(it, it.lowercase(), null, null) },
            senses = lexicalSenses,
            provenance = provenance,
        )
    }

    private val ENTRIES: List<LexicalEntry> = listOf(
        // ---- Polysemous & core academic reading words ------------------------
        entry(
            "model", "/ˈmɒd.əl/", null, listOf("models", "modeled", "modelled", "modeling"),
            SenseSpec(PartOfSpeech.NOUN, "a mathematical or computational system trained to make predictions", "yapay zeka / hesaplamalı model", AcademicDomain.ARTIFICIAL_INTELLIGENCE, listOf("architecture", "network", "system"), "The language model generalizes across domains.", "Dil modeli alanlar arasında genelleme yapar."),
            SenseSpec(PartOfSpeech.NOUN, "a simplified theoretical representation of a phenomenon", "kuramsal model, şema, örneklem", AcademicDomain.GENERAL_ACADEMIC, listOf("framework", "paradigm", "representation")),
            SenseSpec(PartOfSpeech.VERB, "to represent or simulate the behavior of a system", "modellemek, benzetim kurmak", AcademicDomain.MATHEMATICS, listOf("simulate", "represent", "formulate")),
            SenseSpec(PartOfSpeech.ADJECTIVE, "serving as an ideal or exemplary standard", "örnek, ideal", AcademicDomain.GENERAL_ACADEMIC, listOf("exemplary", "ideal", "canonical")),
        ),
        entry(
            "bank", "/bæŋk/", null, listOf("banks", "banked", "banking"),
            SenseSpec(PartOfSpeech.NOUN, "a financial institution that accepts deposits and makes loans", "banka", AcademicDomain.ECONOMICS, listOf("institution", "lender"), "Central bank rates shaped credit growth.", "Merkez bankası faizleri kredi büyümesini şekillendirdi."),
            SenseSpec(PartOfSpeech.NOUN, "the sloping land alongside a river or stream", "nehir kıyısı, sahil şeridi, set", AcademicDomain.OTHER, listOf("shore", "margin", "embankment")),
            SenseSpec(PartOfSpeech.NOUN, "an organized collection or repository of data, items, or questions", "bilgi bankası, havuz, depo", AcademicDomain.COMPUTER_SCIENCE, listOf("repository", "corpus", "archive")),
            SenseSpec(PartOfSpeech.VERB, "to rely on or count on an outcome", "bel bağlamak, güvenmek", AcademicDomain.GENERAL_ACADEMIC, listOf("rely", "depend")),
        ),
        entry(
            "abstract", "/ˈæb.strækt/", null, listOf("abstracts", "abstracted", "abstracting"),
            SenseSpec(PartOfSpeech.NOUN, "a concise summary of a research paper or article", "özet, bildiri özeti", AcademicDomain.GENERAL_ACADEMIC, listOf("summary", "synopsis", "overview")),
            SenseSpec(PartOfSpeech.ADJECTIVE, "existing in thought or theory rather than concrete reality", "soyut, kuramsal", AcademicDomain.MATHEMATICS, listOf("theoretical", "conceptual", "intangible")),
            SenseSpec(PartOfSpeech.VERB, "to extract underlying structure or remove detail", "soyutlamak, özetini çıkarmak", AcademicDomain.COMPUTER_SCIENCE, listOf("generalize", "encapsulate", "extract")),
        ),
        entry(
            "argument", "/ˈɑːrɡ.jʊ.mənt/", null, listOf("arguments"),
            SenseSpec(PartOfSpeech.NOUN, "a value or reference passed into a function or procedure", "argüman, parametre değeri", AcademicDomain.COMPUTER_SCIENCE, listOf("parameter", "input", "operand")),
            SenseSpec(PartOfSpeech.NOUN, "a structured set of reasons supporting a claim or conclusion", "sav, argüman, gerekçe", AcademicDomain.LAW, listOf("claim", "reasoning", "premise")),
            SenseSpec(PartOfSpeech.NOUN, "a disagreement or heated dispute", "tartışma, çekişme", AcademicDomain.GENERAL_ACADEMIC, listOf("dispute", "debate", "controversy")),
        ),
        entry(
            "state", "/steɪt/", null, listOf("states", "stated", "stating"),
            SenseSpec(PartOfSpeech.NOUN, "the internal condition or snapshot of a system at a given moment", "durum, sistem durumu", AcademicDomain.COMPUTER_SCIENCE, listOf("condition", "status", "configuration")),
            SenseSpec(PartOfSpeech.VERB, "to express clearly or declare in writing or speech", "belirtmek, ifade etmek, beyan etmek", AcademicDomain.GENERAL_ACADEMIC, listOf("declare", "assert", "specify")),
            SenseSpec(PartOfSpeech.NOUN, "a politically organized sovereign territory or nation", "devlet, ülke; eyalet", AcademicDomain.LAW, listOf("nation", "sovereign", "government")),
            SenseSpec(PartOfSpeech.NOUN, "a physical condition of matter such as solid, liquid, or gas", "madde hali, faz", AcademicDomain.PHYSICS, listOf("phase", "regime")),
        ),
        entry(
            "run", "/rʌn/", null, listOf("runs", "ran", "running"),
            SenseSpec(PartOfSpeech.VERB, "to execute a program, algorithm, or experiment", "çalıştırmak, yürütmek", AcademicDomain.COMPUTER_SCIENCE, listOf("execute", "evaluate", "operate")),
            SenseSpec(PartOfSpeech.NOUN, "a single execution or trial of an experiment or pipeline", "deney turu, çalıştırma, koşu", AcademicDomain.ARTIFICIAL_INTELLIGENCE, listOf("trial", "execution", "iteration")),
            SenseSpec(PartOfSpeech.VERB, "to function or manage continuously", "işletmek, yönetmek, devam etmek", AcademicDomain.GENERAL_ACADEMIC, listOf("operate", "manage", "extend")),
        ),
        entry(
            "lemma", "/ˈlem.ə/", null, listOf("lemmas", "lemmata"),
            SenseSpec(PartOfSpeech.NOUN, "a subsidiary proven proposition used to prove a larger theorem", "yardımcı teorem, ön sav", AcademicDomain.MATHEMATICS, listOf("proposition", "theorem", "corollary")),
            SenseSpec(PartOfSpeech.NOUN, "the canonical dictionary headword form of a set of inflected words", "sözlükbirim, kök biçim", AcademicDomain.GENERAL_ACADEMIC, listOf("headword", "base form", "root")),
        ),
        entry(
            "context", "/ˈkɒn.tekst/", null, listOf("contexts", "contextual"),
            SenseSpec(PartOfSpeech.NOUN, "the surrounding text or situation that determines a word's meaning", "bağlam, çevre metin", AcademicDomain.GENERAL_ACADEMIC, listOf("setting", "environment", "surroundings")),
            SenseSpec(PartOfSpeech.NOUN, "the active state or window held by a thread or language model", "bağlam penceresi, yürütme bağlamı", AcademicDomain.ARTIFICIAL_INTELLIGENCE, listOf("window", "scope", "environment")),
        ),
        entry(
            "sense", "/sens/", null, listOf("senses", "sensed", "sensing"),
            SenseSpec(PartOfSpeech.NOUN, "one of the distinct meanings a word can convey", "anlam, sözcük anlamı", AcademicDomain.GENERAL_ACADEMIC, listOf("meaning", "definition", "import")),
            SenseSpec(PartOfSpeech.NOUN, "a logical intuition or faculty of perception", "duyu, algı, sezgi", AcademicDomain.BIOLOGY, listOf("perception", "faculty", "awareness")),
            SenseSpec(PartOfSpeech.VERB, "to detect or measure a physical signal", "algılamak, sezmek", AcademicDomain.PHYSICS, listOf("detect", "perceive", "measure")),
        ),
        entry(
            "bias", "/ˈbaɪ.əs/", null, listOf("biases", "biased"),
            SenseSpec(PartOfSpeech.NOUN, "systematic error or deviation of an estimator from true value", "yanlılık, sapma (istatistik)", AcademicDomain.MATHEMATICS, listOf("offset", "systematic error", "skew")),
            SenseSpec(PartOfSpeech.NOUN, "a learned additive offset parameter in a neural layer", "sapma terimi, eşik ağırlığı", AcademicDomain.ARTIFICIAL_INTELLIGENCE, listOf("offset", "intercept")),
            SenseSpec(PartOfSpeech.NOUN, "unfair inclination or prejudice toward one perspective", "önyargı, tarafgirlik", AcademicDomain.GENERAL_ACADEMIC, listOf("prejudice", "partiality", "inclination")),
        ),
        entry(
            "weight", "/weɪt/", null, listOf("weights", "weighted", "weighting"),
            SenseSpec(PartOfSpeech.NOUN, "a learnable scalar parameter scaling a signal or connection", "ağırlık katsayısı, parametre", AcademicDomain.ARTIFICIAL_INTELLIGENCE, listOf("coefficient", "parameter", "multiplier")),
            SenseSpec(PartOfSpeech.NOUN, "relative importance or emphasis assigned to evidence", "önem derecesi, ağırlık", AcademicDomain.GENERAL_ACADEMIC, listOf("importance", "significance", "emphasis")),
            SenseSpec(PartOfSpeech.NOUN, "gravitational force acting on a mass", "ağırlık", AcademicDomain.PHYSICS, listOf("heaviness", "load")),
        ),
        entry(
            "loss", "/lɒs/", null, listOf("losses"),
            SenseSpec(PartOfSpeech.NOUN, "a scalar objective measuring prediction error during optimization", "kayıp fonksiyonu değeri, hata skoru", AcademicDomain.ARTIFICIAL_INTELLIGENCE, listOf("error", "cost", "penalty")),
            SenseSpec(PartOfSpeech.NOUN, "reduction or disappearance of energy, information, or capital", "kayıp, zarar, azalma", AcademicDomain.ECONOMICS, listOf("deficit", "depletion", "attenuation")),
        ),
        entry(
            "gradient", "/ˈɡreɪ.di.ənt/", null, listOf("gradients"),
            SenseSpec(PartOfSpeech.NOUN, "vector of partial derivatives pointing toward steepest ascent", "gradyan, yönlü türev vektörü", AcademicDomain.MATHEMATICS, listOf("derivative", "slope", "tangent")),
            SenseSpec(PartOfSpeech.NOUN, "a smooth spatial transition in color, concentration, or pressure", "eğim, geçişim, kademeli değişim", AcademicDomain.PHYSICS, listOf("incline", "progression")),
        ),
        entry(
            "attention", "/əˈten.ʃən/", null, listOf(),
            SenseSpec(PartOfSpeech.NOUN, "mechanism weighting relevance across sequence tokens", "dikkat mekanizması (attention)", AcademicDomain.ARTIFICIAL_INTELLIGENCE, listOf("self-attention", "weighting")),
            SenseSpec(PartOfSpeech.NOUN, "focused cognitive concentration on a stimulus or detail", "dikkat, özen, odak", AcademicDomain.MEDICINE, listOf("focus", "concentration", "scrutiny")),
        ),
        entry(
            "token", "/ˈtəʊ.kən/", null, listOf("tokens", "tokenize"),
            SenseSpec(PartOfSpeech.NOUN, "minimal subword or lexical unit processed by a language model", "jeton, simge birimi (token)", AcademicDomain.ARTIFICIAL_INTELLIGENCE, listOf("subword", "symbol", "lexeme")),
            SenseSpec(PartOfSpeech.NOUN, "a cryptographic credential or access artifact", "belirteç, erişim anahtarı", AcademicDomain.SOFTWARE_ENGINEERING, listOf("credential", "ticket", "badge")),
        ),
        entry(
            "embedding", "/ɪmˈbed.ɪŋ/", null, listOf("embeddings", "embed", "embedded"),
            SenseSpec(PartOfSpeech.NOUN, "dense continuous vector representation of discrete items", "gömme vektörü, vektör temsili", AcademicDomain.ARTIFICIAL_INTELLIGENCE, listOf("vector", "representation", "encoding")),
            SenseSpec(PartOfSpeech.NOUN, "structure-preserving injective map between mathematical spaces", "gömme gönderimi", AcademicDomain.MATHEMATICS, listOf("injection", "mapping")),
        ),
        entry(
            "inference", "/ˈɪn.fər.əns/", null, listOf("inferences", "infer", "inferred"),
            SenseSpec(PartOfSpeech.NOUN, "the process of generating predictions from a trained model", "çıkarım (model çalıştırma aşaması)", AcademicDomain.ARTIFICIAL_INTELLIGENCE, listOf("prediction", "evaluation", "decoding")),
            SenseSpec(PartOfSpeech.NOUN, "logical deduction reached from premises and evidence", "çıkarım, istidlal, akıl yürütme", AcademicDomain.GENERAL_ACADEMIC, listOf("deduction", "conclusion", "reasoning")),
        ),
        entry(
            "distribution", "/ˌdɪs.trɪˈbjuː.ʃən/", null, listOf("distributions", "distribute", "distributed"),
            SenseSpec(PartOfSpeech.NOUN, "a mathematical function describing probabilities of outcomes", "olasılık dağılımı", AcademicDomain.MATHEMATICS, listOf("density", "law", "spread")),
            SenseSpec(PartOfSpeech.NOUN, "the allocation or dispersal of resources or artifacts", "dağıtım, yayılım, bölüşüm", AcademicDomain.ECONOMICS, listOf("allocation", "dissemination")),
        ),
        entry(
            "variance", "/ˈveə.ri.əns/", null, listOf("variances"),
            SenseSpec(PartOfSpeech.NOUN, "expected squared deviation of a random variable from its mean", "varyans, dağılım genişliği", AcademicDomain.MATHEMATICS, listOf("dispersion", "spread", "deviation")),
            SenseSpec(PartOfSpeech.NOUN, "discrepancy or divergence between expected and observed values", "sapma, uyumsuzluk, farklılık", AcademicDomain.GENERAL_ACADEMIC, listOf("discrepancy", "difference")),
        ),
        entry(
            "entropy", "/ˈen.trə.pi/", null, listOf(),
            SenseSpec(PartOfSpeech.NOUN, "expected information content or uncertainty of a distribution", "bilgi entropisi, belirsizlik ölçüsü", AcademicDomain.COMPUTER_SCIENCE, listOf("uncertainty", "information")),
            SenseSpec(PartOfSpeech.NOUN, "thermodynamic measure of disorder in a physical system", "entropi, düzensizlik ölçüsü", AcademicDomain.PHYSICS, listOf("disorder", "randomness")),
        ),
        entry(
            "hypothesis", "/haɪˈpɒθ.ə.sɪs/", null, listOf("hypotheses"),
            SenseSpec(PartOfSpeech.NOUN, "a testable proposed explanation subject to empirical verification", "hipotez, denence, varsayım", AcademicDomain.GENERAL_ACADEMIC, listOf("conjecture", "premise", "postulate")),
        ),
        entry(
            "evidence", "/ˈev.ɪ.dəns/", null, listOf("evidences", "evident"),
            SenseSpec(PartOfSpeech.NOUN, "empirical data or facts supporting or refuting a claim", "kanıt, bulgu, delil", AcademicDomain.GENERAL_ACADEMIC, listOf("proof", "data", "corroboration")),
        ),
        entry(
            "significant", "/sɪɡˈnɪf.ɪ.kənt/", null, listOf("significance", "significantly"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "unlikely to have arisen solely by random chance under a null model", "istatistiksel olarak anlamlı", AcademicDomain.MATHEMATICS, listOf("statistically reliable", "non-trivial")),
            SenseSpec(PartOfSpeech.ADJECTIVE, "important, notable, or large enough to merit attention", "önemli, kayda değer, belirgin", AcademicDomain.GENERAL_ACADEMIC, listOf("considerable", "notable", "substantial")),
        ),
        entry(
            "marginal", "/ˈmɑːr.dʒɪ.nəl/", null, listOf("marginally", "margin", "margins"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "obtained by summing or integrating out other variables", "marjinal (olasılık / dağılım)", AcademicDomain.MATHEMATICS, listOf("integrated", "unconditional")),
            SenseSpec(PartOfSpeech.ADJECTIVE, "incremental change from one additional unit", "marjinal, ek birimsel", AcademicDomain.ECONOMICS, listOf("incremental", "differential")),
            SenseSpec(PartOfSpeech.ADJECTIVE, "minor, borderline, or situated in the page margin", "kenarda kalan, marjinal, küçük", AcademicDomain.GENERAL_ACADEMIC, listOf("slight", "borderline", "peripheral")),
        ),
        entry(
            "robust", "/rəʊˈbʌst/", null, listOf("robustness", "robustly"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "maintaining accuracy and stability under noise or perturbation", "gürbüz, dayanıklı, kararlı", AcademicDomain.SOFTWARE_ENGINEERING, listOf("resilient", "stable", "fault-tolerant")),
        ),
        entry(
            "scalable", "/ˈskeɪ.lə.bəl/", null, listOf("scalability", "scale"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "capable of growing smoothly as data, users, or load increases", "ölçeklenebilir", AcademicDomain.SOFTWARE_ENGINEERING, listOf("extensible", "elastic", "expandable")),
        ),
        entry(
            "coherent", "/kəʊˈhɪə.rənt/", null, listOf("coherence", "coherently"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "logically unified, consistent, and clearly connected", "tutarlı, bütünlüklü, bağdaşık", AcademicDomain.GENERAL_ACADEMIC, listOf("consistent", "unified", "logical")),
            SenseSpec(PartOfSpeech.ADJECTIVE, "maintaining constant phase relationship across waves", "uyumlu, eşfazlı", AcademicDomain.PHYSICS, listOf("in-phase", "synchronized")),
        ),
        entry(
            "explicit", "/ɪkˈsplɪs.ɪt/", null, listOf("explicitly"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "stated clearly and in detail without hidden assumptions", "açık, belirgin, sarih", AcademicDomain.GENERAL_ACADEMIC, listOf("clear", "overt", "unambiguous")),
        ),
        entry(
            "implicit", "/ɪmˈplɪs.ɪt/", null, listOf("implicitly"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "implied or understood indirectly though not plainly stated", "örtük, zımni, dolaylı", AcademicDomain.GENERAL_ACADEMIC, listOf("tacit", "implied", "latent")),
        ),
        entry(
            "intrinsic", "/ɪnˈtrɪn.zɪk/", null, listOf("intrinsically"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "belonging naturally and essentially to a thing itself", "içsel, özünde var olan, asli", AcademicDomain.GENERAL_ACADEMIC, listOf("inherent", "innate", "essential")),
        ),
        entry(
            "inherent", "/ɪnˈhɪə.rənt/", null, listOf("inherently"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "existing as a permanent, inseparable characteristic", "doğasında olan, içkin, ayrılmaz", AcademicDomain.GENERAL_ACADEMIC, listOf("intrinsic", "built-in", "native")),
        ),
        entry(
            "arbitrary", "/ˈɑːr.bɪ.trer.i/", null, listOf("arbitrarily"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "chosen without constraint or fixed rule; general", "keyfi, rastgele, herhangi bir", AcademicDomain.MATHEMATICS, listOf("unconstrained", "random", "capricious")),
        ),
        entry(
            "canonical", "/kəˈnɒn.ɪ.kəl/", null, listOf("canonically"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "standard, unique, or most natural normalized representation", "kurallı, standart biçimli, kanonik", AcademicDomain.COMPUTER_SCIENCE, listOf("standard", "normalized", "orthodox")),
        ),
        entry(
            "empirical", "/ɪmˈpɪr.ɪ.kəl/", null, listOf("empirically"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "verified by observation, experiment, or measurement rather than pure theory", "deneysel, görgül, ampirik", AcademicDomain.GENERAL_ACADEMIC, listOf("observational", "experimental", "practical")),
        ),
        entry(
            "theoretical", "/ˌθɪəˈret.ɪ.kəl/", null, listOf("theoretically", "theory"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "concerned with abstract principles rather than immediate application", "kuramsal, teorik", AcademicDomain.GENERAL_ACADEMIC, listOf("conceptual", "abstract", "hypothetical")),
        ),
        entry(
            "novel", "/ˈnɒv.əl/", null, listOf("novelty"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "new, original, and previously unseen in the literature", "özgün, yeni, ilk kez sunulan", AcademicDomain.GENERAL_ACADEMIC, listOf("original", "innovative", "fresh")),
            SenseSpec(PartOfSpeech.NOUN, "a long fictional prose work", "roman", AcademicDomain.OTHER, listOf("fiction", "story")),
        ),
        entry(
            "feasible", "/ˈfiː.zə.bəl/", null, listOf("feasibility"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "possible and practical to accomplish given real constraints", "uygulanabilir, olası, yapılabilir", AcademicDomain.GENERAL_ACADEMIC, listOf("viable", "practical", "achievable")),
            SenseSpec(PartOfSpeech.ADJECTIVE, "satisfying all constraints of an optimization problem", "olurlu (kısıtları sağlayan)", AcademicDomain.MATHEMATICS, listOf("valid", "admissible")),
        ),
        entry(
            "tractable", "/ˈtræk.tə.bəl/", null, listOf("tractability"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "solvable within reasonable polynomial time or analytic effort", "hesaplanabilir, ele alınabilir, yönetilebilir", AcademicDomain.COMPUTER_SCIENCE, listOf("manageable", "solvable", "computable")),
        ),
        entry(
            "ambiguous", "/æmˈbɪɡ.ju.əs/", null, listOf("ambiguity"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "open to more than one interpretation; unclear", "belirsiz, çok anlamlı, muğlak", AcademicDomain.GENERAL_ACADEMIC, listOf("equivocal", "vague", "unclear")),
        ),
        entry(
            "salient", "/ˈseɪ.li.ənt/", null, listOf("salience"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "most noticeable, prominent, or important", "öne çıkan, belirgin, göze çarpan", AcademicDomain.GENERAL_ACADEMIC, listOf("prominent", "conspicuous", "key")),
        ),
        entry(
            "crucial", "/ˈkruː.ʃəl/", null, listOf("crucially"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "decisive or essential to the success or outcome", "kritik, çok önemli, belirleyici", AcademicDomain.GENERAL_ACADEMIC, listOf("pivotal", "critical", "essential")),
        ),
        entry(
            "ubiquitous", "/juːˈbɪk.wɪ.təs/", null, listOf("ubiquity"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "present, appearing, or found everywhere simultaneously", "her yerde bulunan, yaygın", AcademicDomain.GENERAL_ACADEMIC, listOf("omnipresent", "pervasive", "universal")),
        ),
        entry(
            "prevalent", "/ˈprev.əl.ənt/", null, listOf("prevalence"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "widespread in a particular domain or population", "yaygın, sık görülen, hakim", AcademicDomain.GENERAL_ACADEMIC, listOf("widespread", "common", "predominant")),
        ),
        entry(
            "negligible", "/ˈneɡ.lɪ.dʒə.bəl/", null, listOf("negligibly"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "so small or unimportant as to be safely ignored", "ihmal edilebilir, önemsiz düzeyde", AcademicDomain.MATHEMATICS, listOf("insignificant", "trivial", "minimal")),
        ),
        entry(
            "substantial", "/səbˈstæn.ʃəl/", null, listOf("substantially"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "of considerable importance, size, or value", "önemli ölçüde, kayda değer, esaslı", AcademicDomain.GENERAL_ACADEMIC, listOf("considerable", "significant", "material")),
        ),
        entry(
            "stochastic", "/stəˈkæs.tɪk/", null, listOf("stochastically"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "involving a random probability variable or nondeterministic process", "olasılıksal, stokastik, rastlantısal", AcademicDomain.MATHEMATICS, listOf("probabilistic", "random")),
        ),
        entry(
            "deterministic", "/dɪˌtɜː.mɪˈnɪs.tɪk/", null, listOf("determinism"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "producing identical output for identical initial conditions with no randomness", "deterministik, belirlenimci", AcademicDomain.COMPUTER_SCIENCE, listOf("predictable", "exact")),
        ),
        entry(
            "heuristic", "/hjʊəˈrɪs.tɪk/", null, listOf("heuristics"),
            SenseSpec(PartOfSpeech.NOUN, "a practical shortcut method that yields good solutions quickly without optimality guarantee", "buluşsal yöntem, sezgisel yaklaşım", AcademicDomain.COMPUTER_SCIENCE, listOf("rule of thumb", "approximation")),
        ),
        entry(
            "orthogonal", "/ɔːˈθɒɡ.ən.əl/", null, listOf("orthogonality"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "mutually independent or statistically uncorrelated", "birbirinden bağımsız, ortogonal", AcademicDomain.SOFTWARE_ENGINEERING, listOf("independent", "decoupled")),
            SenseSpec(PartOfSpeech.ADJECTIVE, "meeting at right angles with zero inner product", "dik açılı, dikey", AcademicDomain.MATHEMATICS, listOf("perpendicular", "normal")),
        ),
        entry(
            "invariant", "/ɪnˈveə.ri.ənt/", null, listOf("invariants", "invariance"),
            SenseSpec(PartOfSpeech.NOUN, "a property or quantity that remains unchanged under transformations", "değişmez özellik, sabit koşul (invariant)", AcademicDomain.MATHEMATICS, listOf("constant", "preserved property")),
        ),
        entry(
            "paradigm", "/ˈpær.ə.daɪm/", null, listOf("paradigms"),
            SenseSpec(PartOfSpeech.NOUN, "a fundamental philosophical or scientific framework shaping research", "paradigma, kuramsal çerçeve", AcademicDomain.GENERAL_ACADEMIC, listOf("framework", "model", "worldview")),
        ),
        entry(
            "methodology", "/ˌmeθ.əˈdɒl.ə.dʒi/", null, listOf("methodologies", "method"),
            SenseSpec(PartOfSpeech.NOUN, "a systematic body of principles and procedures used in a discipline", "yöntembilim, metodoloji", AcademicDomain.GENERAL_ACADEMIC, listOf("approach", "procedure", "framework")),
        ),
        entry(
            "phenomenon", "/fɪˈnɒm.ɪ.nɒn/", null, listOf("phenomena"),
            SenseSpec(PartOfSpeech.NOUN, "an observable event or fact worthy of scientific inquiry", "olgu, fenomen, görüngü", AcademicDomain.GENERAL_ACADEMIC, listOf("occurrence", "event", "manifestation")),
        ),
        entry(
            "mechanism", "/ˈmek.ə.nɪ.zəm/", null, listOf("mechanisms"),
            SenseSpec(PartOfSpeech.NOUN, "the underlying physical or algorithmic process by which something works", "mekanizma, işleyiş düzeni", AcademicDomain.GENERAL_ACADEMIC, listOf("process", "apparatus", "pipeline")),
        ),
        entry(
            "benchmark", "/ˈbentʃ.mɑːrk/", null, listOf("benchmarks", "benchmarked"),
            SenseSpec(PartOfSpeech.NOUN, "a standardized reference suite used to measure and compare performance", "kıyaslama ölçütü, performans testi", AcademicDomain.COMPUTER_SCIENCE, listOf("standard", "baseline", "evaluation suite")),
        ),
        entry(
            "baseline", "/ˈbeɪs.laɪn/", null, listOf("baselines"),
            SenseSpec(PartOfSpeech.NOUN, "an existing minimum or reference method used for comparison", "temel referans modeli, başlangıç çizgisi", AcademicDomain.ARTIFICIAL_INTELLIGENCE, listOf("reference", "control", "benchmark")),
        ),
        entry(
            "ablation", "/əˈbleɪ.ʃən/", null, listOf("ablations"),
            SenseSpec(PartOfSpeech.NOUN, "systematic removal of model components to measure each part's contribution", "çıkarma deneyi, ablasyon analizi", AcademicDomain.ARTIFICIAL_INTELLIGENCE, listOf("component study", "sensitivity check")),
        ),
        entry(
            "tradeoff", "/ˈtreɪd.ɒf/", null, listOf("tradeoffs", "trade-off"),
            SenseSpec(PartOfSpeech.NOUN, "a compromise balancing two desirable but competing properties", "ödünleşim, dengeleme tercihi", AcademicDomain.SOFTWARE_ENGINEERING, listOf("compromise", "balance")),
        ),
        entry(
            "bottleneck", "/ˈbɒt.əl.nek/", null, listOf("bottlenecks"),
            SenseSpec(PartOfSpeech.NOUN, "the slowest or narrowest stage limiting overall throughput", "darboğaz, tıkanma noktası", AcademicDomain.COMPUTER_SCIENCE, listOf("constraint", "choke point")),
        ),
        entry(
            "overhead", "/ˌəʊ.vəˈhed/", null, listOf(),
            SenseSpec(PartOfSpeech.NOUN, "extra computational time, memory, or metadata beyond useful payload", "ek yük, işlem maliyeti", AcademicDomain.SOFTWARE_ENGINEERING, listOf("cost", "footprint", "extra work")),
        ),
        entry(
            "latency", "/ˈleɪ.tən.si/", null, listOf("latencies", "latent"),
            SenseSpec(PartOfSpeech.NOUN, "the time delay between an input trigger and the resulting response", "gecikme süresi, tepki zamanı", AcademicDomain.COMPUTER_SCIENCE, listOf("delay", "lag", "response time")),
        ),
        entry(
            "throughput", "/ˈθruː.pʊt/", null, listOf(),
            SenseSpec(PartOfSpeech.NOUN, "rate of completed operations or bytes processed per unit time", "işlem hacmi, veri aktarım hızı", AcademicDomain.COMPUTER_SCIENCE, listOf("bandwidth", "capacity", "output rate")),
        ),
        entry(
            "precision", "/prɪˈsɪʒ.ən/", null, listOf("precise"),
            SenseSpec(PartOfSpeech.NOUN, "fraction of positive predictions that are actually correct", "kesinlik (doğru pozitif oranı)", AcademicDomain.ARTIFICIAL_INTELLIGENCE, listOf("positive predictive value", "exactness")),
            SenseSpec(PartOfSpeech.NOUN, "exactness or reproducibility of repeated measurements", "hassasiyet, duyarlılık", AcademicDomain.GENERAL_ACADEMIC, listOf("accuracy", "rigor")),
        ),
        entry(
            "recall", "/rɪˈkɔːl/", null, listOf("recalls", "recalled"),
            SenseSpec(PartOfSpeech.NOUN, "fraction of actual positive instances successfully retrieved", "duyarlılık / geri çağırma oranı", AcademicDomain.ARTIFICIAL_INTELLIGENCE, listOf("sensitivity", "coverage")),
            SenseSpec(PartOfSpeech.VERB, "to remember or bring previously learned knowledge back to mind", "hatırlamak, anımsamak", AcademicDomain.GENERAL_ACADEMIC, listOf("remember", "recollect", "retrieve")),
        ),
        entry(
            "convergence", "/kənˈvɜː.dʒəns/", null, listOf("converge", "converged", "converging"),
            SenseSpec(PartOfSpeech.NOUN, "process of iterates or optimization approaching a stable limit", "yakınsama, kararlı noktaya ulaşma", AcademicDomain.MATHEMATICS, listOf("stabilization", "limit approach")),
        ),
        entry(
            "optimization", "/ˌɒp.tɪ.maɪˈzeɪ.ʃən/", null, listOf("optimize", "optimized"),
            SenseSpec(PartOfSpeech.NOUN, "finding parameter values minimizing or maximizing an objective", "eniyileme, optimizasyon", AcademicDomain.MATHEMATICS, listOf("tuning", "minimization")),
        ),
        entry(
            "constraint", "/kənˈstreɪnt/", null, listOf("constraints", "constrain", "constrained"),
            SenseSpec(PartOfSpeech.NOUN, "a boundary condition or rule restricting valid solutions", "kısıt, sınırlama koşulu", AcademicDomain.MATHEMATICS, listOf("restriction", "limitation", "bound")),
        ),
        entry(
            "architecture", "/ˈɑːr.kɪ.tek.tʃər/", null, listOf("architectures", "architectural"),
            SenseSpec(PartOfSpeech.NOUN, "high-level structural organization of modules and data flow", "mimari, sistem yapısı", AcademicDomain.SOFTWARE_ENGINEERING, listOf("design", "structure", "topology")),
        ),
        entry(
            "pipeline", "/ˈpaɪp.laɪn/", null, listOf("pipelines"),
            SenseSpec(PartOfSpeech.NOUN, "chained sequence of processing stages passing output to next stage", "işlem hattı, veri akış boru hattı", AcademicDomain.SOFTWARE_ENGINEERING, listOf("workflow", "chain", "stage sequence")),
        ),
        entry(
            "consistency", "/kənˈsɪs.tən.si/", null, listOf("consistent", "consistently"),
            SenseSpec(PartOfSpeech.NOUN, "property that distributed replicas or axioms never contradict", "tutarlılık", AcademicDomain.COMPUTER_SCIENCE, listOf("coherence", "uniformity", "integrity")),
        ),
        entry(
            "concurrency", "/kənˈkʌr.ən.si/", null, listOf("concurrent", "concurrently"),
            SenseSpec(PartOfSpeech.NOUN, "execution of multiple independent tasks overlapping in time", "eşzamanlılık", AcademicDomain.COMPUTER_SCIENCE, listOf("parallelism", "multitasking")),
        ),
        entry(
            "encapsulation", "/ɪnˌkæp.sjʊˈleɪ.ʃən/", null, listOf("encapsulate", "encapsulated"),
            SenseSpec(PartOfSpeech.NOUN, "bundling state with behavior while hiding internal details", "kapsülleme, bilgi gizleme", AcademicDomain.SOFTWARE_ENGINEERING, listOf("abstraction", "isolation")),
        ),
        entry(
            "polymorphism", "/ˌpɒl.iˈmɔː.fɪ.zəm/", null, listOf("polymorphic"),
            SenseSpec(PartOfSpeech.NOUN, "allowing one interface to operate uniformly across different concrete types", "çok biçimlilik (polimorfizm)", AcademicDomain.SOFTWARE_ENGINEERING, listOf("subtyping", "generic dispatch")),
        ),
        entry(
            "interface", "/ˈɪn.tə.feɪs/", null, listOf("interfaces"),
            SenseSpec(PartOfSpeech.NOUN, "contract defining how software components interact", "arayüz, sözleşme", AcademicDomain.SOFTWARE_ENGINEERING, listOf("contract", "boundary", "API")),
        ),
        entry(
            "dependency", "/dɪˈpen.dən.si/", null, listOf("dependencies", "depend"),
            SenseSpec(PartOfSpeech.NOUN, "component, library, or variable required for another module to function", "bağımlılık", AcademicDomain.SOFTWARE_ENGINEERING, listOf("requirement", "prerequisite")),
        ),
        entry(
            "protocol", "/ˈprəʊ.tə.kɒl/", null, listOf("protocols"),
            SenseSpec(PartOfSpeech.NOUN, "formal specification governing message format and timing between peers", "iletişim kuralı, protokol", AcademicDomain.COMPUTER_SCIENCE, listOf("specification", "standard")),
            SenseSpec(PartOfSpeech.NOUN, "written experimental or clinical trial procedure", "uygulama yönergesi, deney protokolü", AcademicDomain.MEDICINE, listOf("procedure", "guideline")),
        ),
        entry(
            "schema", "/ˈskiː.mə/", null, listOf("schemas", "schemata"),
            SenseSpec(PartOfSpeech.NOUN, "formal structural definition of tables, types, and constraints", "veri tabanı şeması, yapı tanımı", AcademicDomain.COMPUTER_SCIENCE, listOf("blueprint", "structure", "specification")),
        ),
        entry(
            "index", "/ˈɪn.deks/", null, listOf("indexes", "indices", "indexed"),
            SenseSpec(PartOfSpeech.NOUN, "auxiliary data structure accelerating key lookup", "dizin, indeks", AcademicDomain.COMPUTER_SCIENCE, listOf("directory", "lookup table")),
            SenseSpec(PartOfSpeech.NOUN, "position indicator or numerical ratio", "gösterge, sıra numarası, katsayı", AcademicDomain.ECONOMICS, listOf("indicator", "metric", "subscript")),
        ),
        entry(
            "query", "/ˈkwɪə.ri/", null, listOf("queries", "queried"),
            SenseSpec(PartOfSpeech.NOUN, "a structured request to retrieve or transform stored information", "sorgu", AcademicDomain.COMPUTER_SCIENCE, listOf("request", "lookup", "question")),
        ),
        entry(
            "corpus", "/ˈkɔː.pəs/", null, listOf("corpora"),
            SenseSpec(PartOfSpeech.NOUN, "a large curated body of written texts used for analysis or training", "derlem, metin havuzu", AcademicDomain.GENERAL_ACADEMIC, listOf("collection", "dataset", "archive")),
        ),
        entry(
            "semantics", "/sɪˈmæn.tɪks/", null, listOf("semantic"),
            SenseSpec(PartOfSpeech.NOUN, "study or specification of meaning in language or code", "anlambilim, semantik", AcademicDomain.GENERAL_ACADEMIC, listOf("meaning", "interpretation")),
        ),
        entry(
            "syntax", "/ˈsɪn.tæks/", null, listOf("syntactic"),
            SenseSpec(PartOfSpeech.NOUN, "formal grammatical rules governing valid token arrangement", "sözdizimi, sentaks", AcademicDomain.COMPUTER_SCIENCE, listOf("grammar", "structure")),
        ),
        // ---- Key Academic Verbs ----------------------------------------------
        entry(
            "analyze", "/ˈæn.ə.laɪz/", null, listOf("analyzes", "analyzed", "analyzing", "analyse", "analysis"),
            SenseSpec(PartOfSpeech.VERB, "to examine methodically by separating into constituent components", "çözümlemek, analiz etmek, incelemek", AcademicDomain.GENERAL_ACADEMIC, listOf("examine", "investigate", "dissect")),
        ),
        entry(
            "synthesize", "/ˈsɪn.θə.saɪz/", null, listOf("synthesizes", "synthesized", "synthesis"),
            SenseSpec(PartOfSpeech.VERB, "to combine separate ideas, signals, or elements into a coherent whole", "sentezlemek, birleştirmek", AcademicDomain.GENERAL_ACADEMIC, listOf("integrate", "combine", "generate")),
        ),
        entry(
            "demonstrate", "/ˈdem.ən.streɪt/", null, listOf("demonstrates", "demonstrated", "demonstrating"),
            SenseSpec(PartOfSpeech.VERB, "to show clearly through proof or experiment", "kanıtlamak, göstermek, ortaya koymak", AcademicDomain.GENERAL_ACADEMIC, listOf("prove", "illustrate", "establish")),
        ),
        entry(
            "indicate", "/ˈɪn.dɪ.keɪt/", null, listOf("indicates", "indicated", "indicating", "indication"),
            SenseSpec(PartOfSpeech.VERB, "to point out, suggest, or serve as evidence for", "işaret etmek, göstermek, belirtmek", AcademicDomain.GENERAL_ACADEMIC, listOf("signal", "denote", "suggest")),
        ),
        entry(
            "propose", "/prəˈpəʊz/", null, listOf("proposes", "proposed", "proposing", "proposal"),
            SenseSpec(PartOfSpeech.VERB, "to put forward a method, hypothesis, or design for consideration", "önermek, ortaya atmak, sunmak", AcademicDomain.GENERAL_ACADEMIC, listOf("suggest", "introduce", "formulate")),
        ),
        entry(
            "evaluate", "/ɪˈvæl.ju.eɪt/", null, listOf("evaluates", "evaluated", "evaluating", "evaluation"),
            SenseSpec(PartOfSpeech.VERB, "to assess quality, accuracy, or numerical value systematically", "değerlendirmek, ölçmek, hesaplamak", AcademicDomain.GENERAL_ACADEMIC, listOf("assess", "benchmark", "measure")),
        ),
        entry(
            "validate", "/ˈvæl.ɪ.deɪt/", null, listOf("validates", "validated", "validating", "validation"),
            SenseSpec(PartOfSpeech.VERB, "to confirm soundness, correctness, or generalizability on held-out data", "doğrulamak, geçerlemek", AcademicDomain.GENERAL_ACADEMIC, listOf("verify", "corroborate", "confirm")),
        ),
        entry(
            "verify", "/ˈver.ɪ.faɪ/", null, listOf("verifies", "verified", "verifying", "verification"),
            SenseSpec(PartOfSpeech.VERB, "to check formally that a specification or claim holds", "teyit etmek, kanıtlamak, doğrulamak", AcademicDomain.COMPUTER_SCIENCE, listOf("confirm", "prove", "validate")),
        ),
        entry(
            "assume", "/əˈsjuːm/", null, listOf("assumes", "assumed", "assuming", "assumption"),
            SenseSpec(PartOfSpeech.VERB, "to take as true without proof as a starting premise", "varsaymak, kabul etmek", AcademicDomain.GENERAL_ACADEMIC, listOf("presume", "suppose", "postulate")),
        ),
        entry(
            "derive", "/dɪˈraɪv/", null, listOf("derives", "derived", "deriving", "derivation"),
            SenseSpec(PartOfSpeech.VERB, "to obtain a formula or result by logical or mathematical steps", "türetmek, elde etmek", AcademicDomain.MATHEMATICS, listOf("deduce", "infer", "obtain")),
        ),
        entry(
            "establish", "/ɪˈstæb.lɪʃ/", null, listOf("establishes", "established"),
            SenseSpec(PartOfSpeech.VERB, "to prove convincingly or set up firmly", "tespit etmek, kanıtlamak, tesis etmek", AcademicDomain.GENERAL_ACADEMIC, listOf("prove", "confirm", "institute")),
        ),
        entry(
            "corroborate", "/kəˈrɒb.ə.reɪt/", null, listOf("corroborates", "corroborated"),
            SenseSpec(PartOfSpeech.VERB, "to support a claim or finding with independent evidence", "doğrulamak, desteklemek, teyit etmek", AcademicDomain.GENERAL_ACADEMIC, listOf("substantiate", "confirm", "back up")),
        ),
        entry(
            "refute", "/rɪˈfjuːt/", null, listOf("refutes", "refuted"),
            SenseSpec(PartOfSpeech.VERB, "to prove a statement or theory to be false", "çürütmek, aksini kanıtlamak", AcademicDomain.GENERAL_ACADEMIC, listOf("disprove", "rebut", "falsify")),
        ),
        entry(
            "mitigate", "/ˈmɪt.ɪ.ɡeɪt/", null, listOf("mitigates", "mitigated", "mitigation"),
            SenseSpec(PartOfSpeech.VERB, "to make less severe, harmful, or costly", "azaltmak, hafifletmek, etkisini kırmak", AcademicDomain.GENERAL_ACADEMIC, listOf("alleviate", "reduce", "attenuate")),
        ),
        entry(
            "exacerbate", "/ɪɡˈzæs.ə.beɪt/", null, listOf("exacerbates", "exacerbated"),
            SenseSpec(PartOfSpeech.VERB, "to make a problem, instability, or symptom worse", "kötüleştirmek, şiddetlendirmek", AcademicDomain.GENERAL_ACADEMIC, listOf("worsen", "aggravate", "amplify")),
        ),
        entry(
            "facilitate", "/fəˈsɪl.ɪ.teɪt/", null, listOf("facilitates", "facilitated"),
            SenseSpec(PartOfSpeech.VERB, "to make a process or interaction easier or smoother", "kolaylaştırmak, olanak sağlamak", AcademicDomain.GENERAL_ACADEMIC, listOf("enable", "assist", "streamline")),
        ),
        entry(
            "leverage", "/ˈliː.vər.ɪdʒ/", null, listOf("leverages", "leveraged", "leveraging"),
            SenseSpec(PartOfSpeech.VERB, "to use an existing capability or resource to maximum advantage", "yararlanmak, değerlendirmek, kaldıraç gibi kullanmak", AcademicDomain.GENERAL_ACADEMIC, listOf("exploit", "utilize", "harness")),
        ),
        entry(
            "yield", "/jiːld/", null, listOf("yields", "yielded", "yielding"),
            SenseSpec(PartOfSpeech.VERB, "to produce or return a result, value, or signal", "üretmek, ortaya çıkarmak, sonuç vermek", AcademicDomain.GENERAL_ACADEMIC, listOf("produce", "generate", "deliver")),
        ),
        entry(
            "induce", "/ɪnˈdjuːs/", null, listOf("induces", "induced", "inducing"),
            SenseSpec(PartOfSpeech.VERB, "to cause, trigger, or infer a general law from instances", "tetiklemek, yol açmak; tümevarımla çıkarmak", AcademicDomain.GENERAL_ACADEMIC, listOf("trigger", "cause", "elicit")),
        ),
        entry(
            "entail", "/ɪnˈteɪl/", null, listOf("entails", "entailed"),
            SenseSpec(PartOfSpeech.VERB, "to involve or logically require as an inevitable consequence", "gerektirmek, zorunlu kılmak, beraberinde getirmek", AcademicDomain.GENERAL_ACADEMIC, listOf("necessitate", "require", "imply")),
        ),
        entry(
            "preclude", "/prɪˈkluːd/", null, listOf("precludes", "precluded"),
            SenseSpec(PartOfSpeech.VERB, "to prevent or rule out from happening in advance", "önlemek, olanaksız kılmak, dışlamak", AcademicDomain.GENERAL_ACADEMIC, listOf("prevent", "rule out", "prohibit")),
        ),
        entry(
            "approximate", "/əˈprɒk.sɪ.mət/", null, listOf("approximates", "approximated", "approximation"),
            SenseSpec(PartOfSpeech.VERB, "to estimate closely though not with total exactness", "yakınsamak, yaklaşık olarak hesaplamak", AcademicDomain.MATHEMATICS, listOf("estimate", "approach", "model")),
        ),
        entry(
            "generalize", "/ˈdʒen.rəl.aɪz/", null, listOf("generalizes", "generalized", "generalization"),
            SenseSpec(PartOfSpeech.VERB, "to perform accurately beyond training samples or infer broader rules", "genelleme yapmak, yeni örneklere uyum sağlamak", AcademicDomain.ARTIFICIAL_INTELLIGENCE, listOf("extrapolate", "broaden")),
        ),
        entry(
            "overfit", "/ˌəʊ.vərˈfɪt/", null, listOf("overfits", "overfitting", "overfitted"),
            SenseSpec(PartOfSpeech.VERB, "to memorize training noise at the expense of unseen generalization", "aşırı öğrenmek, ezberlemek (overfit)", AcademicDomain.ARTIFICIAL_INTELLIGENCE, listOf("memorize", "over-specialize")),
        ),
        entry(
            "implication", "/ˌɪm.plɪˈkeɪ.ʃən/", null, listOf("implications", "imply", "implied"),
            SenseSpec(PartOfSpeech.NOUN, "a likely consequence or conclusion that can be drawn", "çıkarım, olası sonuç, doğurgusu", AcademicDomain.GENERAL_ACADEMIC, listOf("consequence", "ramification", "inference")),
        ),
        entry(
            "limitation", "/ˌlɪm.ɪˈteɪ.ʃən/", null, listOf("limitations", "limit"),
            SenseSpec(PartOfSpeech.NOUN, "a restricting boundary or weakness in scope or validity", "kısıt, sınırlılık, zayıf yön", AcademicDomain.GENERAL_ACADEMIC, listOf("shortcoming", "constraint", "caveat")),
        ),
        entry(
            "insight", "/ˈɪn.saɪt/", null, listOf("insights"),
            SenseSpec(PartOfSpeech.NOUN, "a deep and accurate understanding of a complex mechanism", "içgörü, derin anlayış, tespit", AcademicDomain.GENERAL_ACADEMIC, listOf("understanding", "intuition", "revelation")),
        ),
        entry(
            "criterion", "/kraɪˈtɪə.ri.ən/", null, listOf("criteria"),
            SenseSpec(PartOfSpeech.NOUN, "a principle or standard by which something is judged", "ölçüt, kriter", AcademicDomain.GENERAL_ACADEMIC, listOf("benchmark", "standard", "measure")),
        ),
        entry(
            "conclusion", "/kənˈkluː.ʒən/", null, listOf("conclusions", "conclude", "concluded"),
            SenseSpec(PartOfSpeech.NOUN, "final judgment or closing section synthesizing findings", "sonuç, yargı, kapanış bölümü", AcademicDomain.GENERAL_ACADEMIC, listOf("finding", "verdict", "outcome")),
        ),
        entry(
            "annotation", "/ˌæn.əˈteɪ.ʃən/", null, listOf("annotations", "annotate", "annotated"),
            SenseSpec(PartOfSpeech.NOUN, "a critical explanatory note, highlight, or label attached to text", "açıklama notu, kenar notu, etiketleme", AcademicDomain.GENERAL_ACADEMIC, listOf("note", "commentary", "gloss")),
        ),
        entry(
            "summary", "/ˈsʌm.ər.i/", null, listOf("summaries", "summarize"),
            SenseSpec(PartOfSpeech.NOUN, "a brief statement covering the main points of a passage", "özet, kısa anlatım", AcademicDomain.GENERAL_ACADEMIC, listOf("abstract", "synopsis", "digest")),
        ),
        entry(
            "prior", "/ˈpraɪ.ər/", null, listOf("priors"),
            SenseSpec(PartOfSpeech.NOUN, "probability distribution encoding beliefs before observing data", "önsellik dağılımı (prior)", AcademicDomain.MATHEMATICS, listOf("prior belief", "initial distribution")),
            SenseSpec(PartOfSpeech.ADJECTIVE, "existing or occurring earlier in time or sequence", "önceki, ön", AcademicDomain.GENERAL_ACADEMIC, listOf("previous", "preceding", "antecedent")),
        ),
        entry(
            "posterior", "/pɒsˈtɪə.ri.ər/", null, listOf(),
            SenseSpec(PartOfSpeech.NOUN, "updated probability distribution conditioned on observed evidence", "sonsal dağılım (posterior)", AcademicDomain.MATHEMATICS, listOf("conditional belief", "updated distribution")),
        ),
        entry(
            "correlation", "/ˌkɒr.əˈleɪ.ʃən/", null, listOf("correlate", "correlated"),
            SenseSpec(PartOfSpeech.NOUN, "statistical association indicating two variables vary together", "korelasyon, karşılıklı ilişki", AcademicDomain.MATHEMATICS, listOf("association", "covariation")),
        ),
        entry(
            "causality", "/kɔːˈzæl.ə.ti/", null, listOf("causal", "cause"),
            SenseSpec(PartOfSpeech.NOUN, "relationship whereby one intervention produces an effect on another", "nedensellik, sebep-sonuç ilişkisi", AcademicDomain.GENERAL_ACADEMIC, listOf("causation", "agency")),
        ),
    )

    private val BY_KEY: Map<String, List<LexicalEntry>> by lazy {
        val map = LinkedHashMap<String, MutableList<LexicalEntry>>()
        fun addKey(key: String, entry: LexicalEntry) {
            val clean = key.trim().lowercase()
            if (clean.isNotEmpty()) {
                val list = map.getOrPut(clean) { mutableListOf() }
                if (list.none { it.id == entry.id }) list += entry
            }
        }
        ENTRIES.forEach { entry ->
            addKey(entry.normalizedLemma, entry)
            entry.forms.forEach { addKey(it.normalizedForm, entry) }
        }
        map
    }

    val pack: DictionaryPack = DictionaryPack(
        id = PackId("builtin-academic-en-tr"),
        sourceLanguage = "en",
        targetLanguage = "tr",
        version = "2026.1",
        formatVersion = DictionaryPack.CURRENT_FORMAT_VERSION,
        licenseId = "CC-BY-SA-4.0",
        attribution = "Lexpira Built-in Academic & Polysemous EN-TR Lexicon",
        checksumSha256 = "0".repeat(64),
        installedAt = 0L,
        sizeBytes = 0L,
        capabilities = listOf(
            PackCapability.EN_DEFINITIONS,
            PackCapability.EN_SYNONYMS,
            PackCapability.EN_EXAMPLES,
            PackCapability.EN_IPA,
            PackCapability.EN_FORMS,
            PackCapability.TR_GLOSSES,
        ),
        sourceId = SOURCE_ID,
        displayName = "Built-in Academic Lexicon (EN-TR)",
    )

    fun provider(): DictionaryDataProvider = Provider

    fun lookup(surfaceForm: String): List<LexicalEntry> = Provider.entriesFor(surfaceForm)

    private object Provider : DictionaryDataProvider {
        override val pack: DictionaryPack get() = BuiltInAcademicLexicon.pack

        override fun entriesFor(normalizedLemma: String): List<LexicalEntry> {
            val clean = normalizedLemma.trim().lowercase().trim { !it.isLetterOrDigit() }
            if (clean.isEmpty()) return emptyList()
            BY_KEY[clean]?.let { return it }
            for (stem in fallbackStems(clean)) {
                BY_KEY[stem]?.let { return it }
            }
            return emptyList()
        }

        override fun search(query: String, limit: Int): List<LexicalEntry> {
            if (limit <= 0) return emptyList()
            val q = query.trim().lowercase()
            if (q.isEmpty()) return ENTRIES.take(limit)
            val prefix = ENTRIES.filter {
                it.lemma.startsWith(q, ignoreCase = true) ||
                    it.forms.any { f -> f.normalizedForm.startsWith(q) }
            }
            val contains = ENTRIES.filter {
                it !in prefix && (
                    it.lemma.contains(q, ignoreCase = true) ||
                        it.senses.any { s ->
                            s.gloss.contains(q, ignoreCase = true) ||
                                s.translatedGlosses.any { g -> g.text.contains(q, ignoreCase = true) }
                        }
                    )
            }
            return (prefix + contains).take(limit)
        }

        override fun sensesFor(entryId: EntryId): List<LexicalSense> =
            ENTRIES.firstOrNull { it.id == entryId }?.senses.orEmpty()

        override fun relationsFor(senseId: SenseId, kind: RelationKind): List<SenseRelation> {
            val sense = ENTRIES.asSequence().flatMap { it.senses.asSequence() }.firstOrNull { it.id == senseId }
                ?: return emptyList()
            return when (kind) {
                RelationKind.SYNONYM -> sense.synonyms
                RelationKind.ANTONYM -> sense.antonyms
                else -> emptyList()
            }
        }

        override fun close() = Unit

        private fun fallbackStems(word: String): List<String> = buildList {
            if (word.endsWith("ies") && word.length > 4) add(word.dropLast(3) + "y")
            if (word.endsWith("ied") && word.length > 4) add(word.dropLast(3) + "y")
            if (word.endsWith("es") && word.length > 3) add(word.dropLast(2))
            if (word.endsWith("s") && word.length > 3) add(word.dropLast(1))
            if (word.endsWith("ing") && word.length > 5) {
                val base = word.dropLast(3)
                add(base)
                add(base + "e")
            }
            if (word.endsWith("ed") && word.length > 4) {
                val base = word.dropLast(2)
                add(base)
                add(base + "e")
            }
            if (word.endsWith("ly") && word.length > 4) add(word.dropLast(2))
        }
    }
}
