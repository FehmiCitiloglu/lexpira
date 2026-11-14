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

        // ---- High-frequency general, book, startup, and interdisciplinary EN-TR vocabulary ----
        entry(
            "team", "/tiːm/", null, listOf("teams", "teamed", "teaming"),
            SenseSpec(PartOfSpeech.NOUN, "a group of people working together toward a shared goal", "ekip, takım, çalışma grubu", AcademicDomain.GENERAL_ACADEMIC, listOf("group", "crew", "unit", "squad"), "Every founding team shares tight focus.", "Her kurucu ekip sıkı bir odak paylaşır."),
            SenseSpec(PartOfSpeech.VERB, "to join forces or collaborate in a team", "iş birliği yapmak, ekip kurmak", AcademicDomain.GENERAL_ACADEMIC, listOf("collaborate", "partner", "unite")),
        ),
        entry(
            "found", "/faʊnd/", null, listOf("founds", "founded", "founding", "founder", "founders"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "establishing or originating an institution, venture, or movement", "kurucu, kuruluş aşamasındaki, ilk", AcademicDomain.ECONOMICS, listOf("establishing", "originating", "pioneering"), "Every founding team should stop and reflect.", "Her kurucu ekip durup değerlendirme yapmalıdır."),
            SenseSpec(PartOfSpeech.VERB, "to establish or bring a company, organization, or theory into existence", "kurmak, temelini atmak, tesis etmek", AcademicDomain.ECONOMICS, listOf("establish", "launch", "institute"), "They founded the startup in a small studio.", "Girişimi küçük bir stüdyoda kurdular."),
            SenseSpec(PartOfSpeech.NOUN, "the act or process of creating and launching an organization", "kuruluş, kurma, tesis etme", AcademicDomain.ECONOMICS, listOf("establishment", "inception", "creation")),
        ),
        entry(
            "find", "/faɪnd/", null, listOf("finds", "finding", "findings"),
            SenseSpec(PartOfSpeech.VERB, "to discover, locate, or reach through search or observation", "bulmak, keşfetmek, saptamak", AcademicDomain.GENERAL_ACADEMIC, listOf("discover", "locate", "uncover", "detect")),
            SenseSpec(PartOfSpeech.VERB, "to consider or judge from experience or evidence", "görmek, bulmak, kanaatine varmak", AcademicDomain.GENERAL_ACADEMIC, listOf("judge", "observe", "conclude")),
        ),
        entry(
            "every", "/ˈev.ri/", null, listOf(),
            SenseSpec(PartOfSpeech.DETERMINER, "used to refer to all individual members of a group without exception", "her, her bir, bütün", AcademicDomain.GENERAL_ACADEMIC, listOf("each", "all")),
        ),
        entry(
            "happen", "/ˈhæp.ən/", null, listOf("happens", "happened", "happening", "happenings"),
            SenseSpec(PartOfSpeech.VERB, "to take place or come about, especially without prior certainty", "olmak, meydana gelmek, gerçekleşmek", AcademicDomain.GENERAL_ACADEMIC, listOf("occur", "take place", "transpire", "arise"), "Startups happen in the messy space between past and future.", "Girişimler geçmişle gelecek arasındaki karmaşık alanda gerçekleşir."),
            SenseSpec(PartOfSpeech.VERB, "to chance or come across by coincidence", "tesadüf etmek, rastlamak", AcademicDomain.GENERAL_ACADEMIC, listOf("chance", "coincide")),
        ),
        entry(
            "startup", "/ˈstɑːr.tʌp/", null, listOf("startups", "start-up", "start-ups"),
            SenseSpec(PartOfSpeech.NOUN, "an early-stage venture searching for a repeatable, scalable business model", "yeni kurulan girişim, startup", AcademicDomain.ECONOMICS, listOf("venture", "new business", "enterprise"), "Validated learning drives startup progress.", "Doğrulanmış öğrenme girişim ilerlemesini yönlendirir."),
        ),
        entry(
            "lean", "/liːn/", null, listOf("leans", "leaned", "leaning", "leaner"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "focused on maximizing value while minimizing wasted time and resources", "yalın, israftan arındırılmış", AcademicDomain.ECONOMICS, listOf("efficient", "streamlined", "agile")),
            SenseSpec(PartOfSpeech.ADJECTIVE, "thin and without excess weight or surplus", "ince, yağsız, sade", AcademicDomain.OTHER, listOf("slim", "spare")),
            SenseSpec(PartOfSpeech.VERB, "to incline, tilt, or rely upon for support", "yaslanmak, eğilmek; dayanmak", AcademicDomain.GENERAL_ACADEMIC, listOf("incline", "rely", "depend")),
        ),
        entry(
            "venture", "/ˈven.tʃər/", null, listOf("ventures", "ventured", "venturing"),
            SenseSpec(PartOfSpeech.NOUN, "a risky or innovative commercial or research undertaking", "girişim, riskli iş / teşebbüs", AcademicDomain.ECONOMICS, listOf("enterprise", "undertaking", "project")),
            SenseSpec(PartOfSpeech.VERB, "to dare to undertake something uncertain or uncharted", "göze almak, cesaret etmek", AcademicDomain.GENERAL_ACADEMIC, listOf("dare", "risk", "attempt")),
        ),
        entry(
            "entrepreneur", "/ˌɒn.trə.prəˈnɜːr/", null, listOf("entrepreneurs", "entrepreneurial", "entrepreneurship"),
            SenseSpec(PartOfSpeech.NOUN, "person who organizes and operates a venture, taking on financial risk", "girişimci, müteşebbis", AcademicDomain.ECONOMICS, listOf("founder", "innovator", "creator")),
        ),
        entry(
            "company", "/ˈkʌm.pə.ni/", null, listOf("companies"),
            SenseSpec(PartOfSpeech.NOUN, "a commercial business or legally incorporated enterprise", "şirket, firma, işletme", AcademicDomain.ECONOMICS, listOf("firm", "corporation", "enterprise")),
            SenseSpec(PartOfSpeech.NOUN, "companionship or the state of being with another person", "eşlik, arkadaşlık, refakat", AcademicDomain.OTHER, listOf("fellowship", "presence")),
        ),
        entry(
            "partnership", "/ˈpɑːrt.nər.ʃɪp/", null, listOf("partnerships", "partner", "partners"),
            SenseSpec(PartOfSpeech.NOUN, "formal cooperative association between individuals or organizations", "ortaklık, iş birliği, partnerlik", AcademicDomain.ECONOMICS, listOf("alliance", "collaboration", "association")),
        ),
        entry(
            "business", "/ˈbɪz.nəs/", null, listOf("businesses"),
            SenseSpec(PartOfSpeech.NOUN, "commercial activity, enterprise, or trade", "iş, ticaret, işletme", AcademicDomain.ECONOMICS, listOf("commerce", "enterprise", "trade")),
            SenseSpec(PartOfSpeech.NOUN, "specific affair, duty, or matter of concern", "mesele, görev, konu", AcademicDomain.GENERAL_ACADEMIC, listOf("matter", "affair", "concern")),
        ),
        entry(
            "innovation", "/ˌɪn.əˈveɪ.ʃən/", null, listOf("innovations", "innovate", "innovative"),
            SenseSpec(PartOfSpeech.NOUN, "a new method, idea, product, or technological breakthrough", "yenilik, inovasyon, yenilikçilik", AcademicDomain.ECONOMICS, listOf("novelty", "breakthrough", "invention")),
        ),
        entry(
            "industry", "/ˈɪn.dəs.tri/", null, listOf("industries", "industrial", "industrialized"),
            SenseSpec(PartOfSpeech.NOUN, "economic sector producing goods or structured commercial services", "sanayi, endüstri, sektör", AcademicDomain.ECONOMICS, listOf("sector", "manufacturing", "trade")),
            SenseSpec(PartOfSpeech.ADJECTIVE, "relating to large-scale manufacturing or mechanized production", "endüstriyel, sınai, sanayiye özgü", AcademicDomain.ECONOMICS, listOf("manufacturing", "commercial")),
        ),
        entry(
            "revolution", "/ˌrev.əˈluː.ʃən/", null, listOf("revolutions", "revolutionary"),
            SenseSpec(PartOfSpeech.NOUN, "fundamental transformation in social, economic, or scientific systems", "devrim, köklü dönüşüm", AcademicDomain.GENERAL_ACADEMIC, listOf("transformation", "upheaval", "shift")),
            SenseSpec(PartOfSpeech.NOUN, "one complete circular rotation around an axis or center", "tam tur, devir, dönme", AcademicDomain.PHYSICS, listOf("rotation", "orbit", "cycle")),
        ),
        entry(
            "decade", "/ˈdek.eɪd/", null, listOf("decades"),
            SenseSpec(PartOfSpeech.NOUN, "a period of ten years", "on yıl, on yıllık dönem", AcademicDomain.GENERAL_ACADEMIC, listOf("ten years", "era")),
        ),
        entry(
            "century", "/ˈsen.tʃər.i/", null, listOf("centuries"),
            SenseSpec(PartOfSpeech.NOUN, "a period of one hundred years", "yüzyıl, asır", AcademicDomain.GENERAL_ACADEMIC, listOf("hundred years", "era")),
        ),
        entry(
            "road", "/rəʊd/", null, listOf("roads", "roadmap"),
            SenseSpec(PartOfSpeech.NOUN, "a pathway, route, or course of progress toward an outcome", "yol, güzergah, ilerleme hattı", AcademicDomain.GENERAL_ACADEMIC, listOf("path", "route", "course")),
        ),
        entry(
            "map", "/mæp/", null, listOf("maps", "mapped", "mapping"),
            SenseSpec(PartOfSpeech.NOUN, "structured visual plan, diagram, or mathematical correspondence", "harita, yol haritası; gönderim", AcademicDomain.MATHEMATICS, listOf("chart", "diagram", "projection")),
            SenseSpec(PartOfSpeech.VERB, "to associate elements cleanly from one space to another", "eşleştirmek, haritalamak", AcademicDomain.COMPUTER_SCIENCE, listOf("associate", "project", "chart")),
        ),
        entry(
            "idea", "/aɪˈdɪə/", null, listOf("ideas"),
            SenseSpec(PartOfSpeech.NOUN, "a thought, conceptual plan, or suggestion for action", "fikir, düşünce, tasarı", AcademicDomain.GENERAL_ACADEMIC, listOf("concept", "notion", "thought")),
        ),
        entry(
            "lesson", "/ˈles.ən/", null, listOf("lessons"),
            SenseSpec(PartOfSpeech.NOUN, "knowledge or insight gained through study or experience", "ders, çıkarılan ders, ibret", AcademicDomain.GENERAL_ACADEMIC, listOf("takeaway", "teaching", "instruction")),
        ),
        entry(
            "key", "/kiː/", null, listOf("keys"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "critically important or central to understanding or success", "kilit, temel, çok önemli, anahtar", AcademicDomain.GENERAL_ACADEMIC, listOf("essential", "crucial", "central", "pivotal"), "The key lesson is relentless validated learning.", "Temel ders amansız doğrulanmış öğrenmedir."),
            SenseSpec(PartOfSpeech.NOUN, "unique identifier used to index, sort, or encrypt data", "anahtar, arama anahtarı", AcademicDomain.COMPUTER_SCIENCE, listOf("identifier", "token", "index")),
            SenseSpec(PartOfSpeech.NOUN, "metal instrument or button pressed on a lock or keyboard", "anahtar; tuş", AcademicDomain.OTHER, listOf("opener", "button")),
        ),
        entry(
            "book", "/bʊk/", null, listOf("books", "booked", "booking"),
            SenseSpec(PartOfSpeech.NOUN, "a bound written or printed work of study or literature", "kitap, eser", AcademicDomain.GENERAL_ACADEMIC, listOf("volume", "text", "monograph")),
            SenseSpec(PartOfSpeech.VERB, "to reserve a place, ticket, or financial entry in advance", "ayırtmak, rezervasyon yapmak; deftere işlemek", AcademicDomain.ECONOMICS, listOf("reserve", "schedule", "record")),
        ),
        entry(
            "read", "/riːd/", null, listOf("reads", "reading", "reader", "readers"),
            SenseSpec(PartOfSpeech.VERB, "to look at and comprehend written words, symbols, or data", "okumak, anlamak, incelemek", AcademicDomain.GENERAL_ACADEMIC, listOf("peruse", "study", "interpret")),
            SenseSpec(PartOfSpeech.NOUN, "a reading session or period of perusal", "okuma, okunacak metin", AcademicDomain.GENERAL_ACADEMIC, listOf("reading", "perusal")),
        ),
        entry(
            "stop", "/stɒp/", null, listOf("stops", "stopped", "stopping"),
            SenseSpec(PartOfSpeech.VERB, "to halt an ongoing action, movement, or process", "durmak, durdurmak, bırakmak", AcademicDomain.GENERAL_ACADEMIC, listOf("halt", "cease", "pause")),
            SenseSpec(PartOfSpeech.NOUN, "a pause, station, or point of termination", "durak, durma noktası", AcademicDomain.OTHER, listOf("halt", "pause")),
        ),
        entry(
            "messy", "/ˈmes.i/", null, listOf("mess", "messes", "messier"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "disorderly, ambiguous, or hard to separate cleanly", "karmaşık, dağınık, düzensiz", AcademicDomain.GENERAL_ACADEMIC, listOf("chaotic", "untidy", "tangled", "complex")),
        ),
        entry(
            "present", "/ˈprez.ənt/", null, listOf("presents", "presented", "presenting", "presentation"),
            SenseSpec(PartOfSpeech.NOUN, "the current moment or period occurring right now", "şimdiki zaman, günümüz, bugünkü durum", AcademicDomain.GENERAL_ACADEMIC, listOf("now", "current era")),
            SenseSpec(PartOfSpeech.ADJECTIVE, "existing or occurring in this place or at this time", "mevcut, şimdiki, hazır bulunan", AcademicDomain.GENERAL_ACADEMIC, listOf("current", "existing", "attending")),
            SenseSpec(PartOfSpeech.VERB, "to introduce, submit, or display formally", "sunmak, takdim etmek, ortaya koymak", AcademicDomain.GENERAL_ACADEMIC, listOf("show", "introduce", "submit")),
        ),
        entry(
            "past", "/pɑːst/", null, listOf(),
            SenseSpec(PartOfSpeech.NOUN, "the time and events before the present moment", "geçmiş, mazi", AcademicDomain.GENERAL_ACADEMIC, listOf("history", "yesterday")),
            SenseSpec(PartOfSpeech.ADJECTIVE, "gone by in time and no longer current", "geçmişteki, önceki, geride kalmış", AcademicDomain.GENERAL_ACADEMIC, listOf("former", "previous", "prior")),
        ),
        entry(
            "future", "/ˈfjuː.tʃər/", null, listOf("futures"),
            SenseSpec(PartOfSpeech.NOUN, "time or events yet to come after the present", "gelecek, istikbal", AcademicDomain.GENERAL_ACADEMIC, listOf("tomorrow", "prospect")),
            SenseSpec(PartOfSpeech.ADJECTIVE, "expected or destined to exist later", "gelecekteki, ilerideki", AcademicDomain.GENERAL_ACADEMIC, listOf("upcoming", "prospective")),
        ),
        entry(
            "between", "/bɪˈtwiːn/", null, listOf(),
            SenseSpec(PartOfSpeech.PREPOSITION, "in the interval separating two points, values, or concepts", "arasında, ikisinin ortasında", AcademicDomain.GENERAL_ACADEMIC, listOf("amid", "connecting")),
        ),
        entry(
            "where", "/weər/", null, listOf(),
            SenseSpec(PartOfSpeech.CONJUNCTION, "in, at, or to the place or situation in which", "nerede, ... olduğu yerde", AcademicDomain.GENERAL_ACADEMIC, listOf("wherein", "in which")),
        ),
        entry(
            "nothing", "/ˈnʌθ.ɪŋ/", null, listOf(),
            SenseSpec(PartOfSpeech.PRONOUN, "not anything; no single element or effect", "hiçbir şey, sıfır", AcademicDomain.GENERAL_ACADEMIC, listOf("zero", "none", "naught")),
        ),
        entry(
            "according", "/əˈkɔːr.dɪŋ/", null, listOf("accord", "accords", "accordingly"),
            SenseSpec(PartOfSpeech.PREPOSITION, "as stated, shaped, or prescribed by a source or plan", "...'e göre, uyarınca", AcademicDomain.GENERAL_ACADEMIC, listOf("pursuant to", "per", "following")),
        ),
        entry(
            "react", "/riˈækt/", null, listOf("reacts", "reacted", "reacting", "reaction"),
            SenseSpec(PartOfSpeech.VERB, "to respond or act in return to an external stimulus or feedback", "tepki vermek, karşılık vermek, reaksiyon göstermek", AcademicDomain.GENERAL_ACADEMIC, listOf("respond", "reply", "counter")),
        ),
        entry(
            "approach", "/əˈprəʊtʃ/", null, listOf("approaches", "approached", "approaching"),
            SenseSpec(PartOfSpeech.NOUN, "a method or way of dealing with a problem or task", "yaklaşım, yöntem, tutum", AcademicDomain.GENERAL_ACADEMIC, listOf("method", "strategy", "technique")),
            SenseSpec(PartOfSpeech.VERB, "to come nearer in distance, time, or value", "yaklaşmak, ele almak", AcademicDomain.MATHEMATICS, listOf("near", "converge", "address")),
        ),
        entry(
            "sport", "/spɔːrt/", null, listOf("sports", "sporting"),
            SenseSpec(PartOfSpeech.NOUN, "competitive athletic or skill-based physical contest", "spor, müsabaka", AcademicDomain.OTHER, listOf("athletics", "game", "contest")),
        ),
        entry(
            "relentless", "/rɪˈlent.ləs/", null, listOf("relentlessly", "relentlessness"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "continuously intense and unyielding without easing off", "amansız, kesintisiz, yılmaz, kararlı", AcademicDomain.GENERAL_ACADEMIC, listOf("unyielding", "persistent", "incessant", "tenacious")),
        ),
        entry(
            "focus", "/ˈfəʊ.kəs/", null, listOf("focuses", "focused", "focusing", "focal"),
            SenseSpec(PartOfSpeech.NOUN, "the central point of concentrated attention or clarity", "odak, odak noktası, yoğunlaşma", AcademicDomain.GENERAL_ACADEMIC, listOf("concentration", "center", "spotlight")),
            SenseSpec(PartOfSpeech.VERB, "to direct attention or effort toward one specific area", "odaklanmak, yoğunlaşmak", AcademicDomain.GENERAL_ACADEMIC, listOf("concentrate", "center", "converge")),
        ),
        entry(
            "learn", "/lɜːrn/", null, listOf("learns", "learned", "learnt", "learning", "learner"),
            SenseSpec(PartOfSpeech.VERB, "to acquire knowledge, skill, or validated insight through study or testing", "öğrenmek, bilgi edinmek, kavramak", AcademicDomain.GENERAL_ACADEMIC, listOf("acquire", "study", "grasp", "master")),
            SenseSpec(PartOfSpeech.NOUN, "the cognitive or statistical process of updating from evidence", "öğrenme, öğrenim", AcademicDomain.ARTIFICIAL_INTELLIGENCE, listOf("training", "acquisition", "study")),
        ),
        entry(
            "never", "/ˈnev.ər/", null, listOf(),
            SenseSpec(PartOfSpeech.ADVERB, "at no time or under no circumstances", "asla, hiçbir zaman, katiyen", AcademicDomain.GENERAL_ACADEMIC, listOf("not ever", "at no point")),
        ),
        entry(
            "ending", "/ˈen.dɪŋ/", null, listOf("end", "ends", "ended", "never-ending"),
            SenseSpec(PartOfSpeech.NOUN, "the final part, conclusion, or termination point", "son, bitiş, sonlanış", AcademicDomain.GENERAL_ACADEMIC, listOf("conclusion", "finish", "termination")),
            SenseSpec(PartOfSpeech.VERB, "to bring or come to a close or limit", "bitirmek, sona erdirmek, son bulmak", AcademicDomain.GENERAL_ACADEMIC, listOf("conclude", "terminate", "finish")),
        ),
        entry(
            "quest", "/kwest/", null, listOf("quests"),
            SenseSpec(PartOfSpeech.NOUN, "a long determined search or pursuit for discovery or truth", "arayış, uzun soluklu çaba, keşif yolculuğu", AcademicDomain.GENERAL_ACADEMIC, listOf("pursuit", "search", "mission")),
        ),
        entry(
            "toward", "/tɔːrd/", null, listOf("towards"),
            SenseSpec(PartOfSpeech.PREPOSITION, "in the direction of, moving closer to, or aimed at", "...'e doğru, yönünde, amacıyla", AcademicDomain.GENERAL_ACADEMIC, listOf("towards", "facing", "concerning")),
        ),
        entry(
            "unknown", "/ˌʌnˈnəʊn/", null, listOf("unknowns"),
            SenseSpec(PartOfSpeech.NOUN, "something unfamiliar, unmeasured, or not yet discovered", "bilinmeyen, meçhul olan", AcademicDomain.GENERAL_ACADEMIC, listOf("mystery", "uncertainty", "variable")),
            SenseSpec(PartOfSpeech.ADJECTIVE, "not known, identified, or verified beforehand", "bilinmeyen, tanınmayan, meçhul", AcademicDomain.MATHEMATICS, listOf("unfamiliar", "unidentified", "uncharted")),
        ),
        entry(
            "should", "/ʃʊd/", null, listOf(),
            SenseSpec(PartOfSpeech.VERB, "modal verb expressing duty, recommendation, or expectation", "...meli / ...malı, gerekirdi", AcademicDomain.GENERAL_ACADEMIC, listOf("ought to", "must")),
        ),
        entry(
            "help", "/help/", null, listOf("helps", "helped", "helping", "helpful"),
            SenseSpec(PartOfSpeech.VERB, "to assist, enable, or contribute to achieving something", "yardım etmek, desteklemek, kolaylaştırmak", AcademicDomain.GENERAL_ACADEMIC, listOf("assist", "aid", "support")),
            SenseSpec(PartOfSpeech.NOUN, "assistance, support, or useful remedy", "yardım, destek, çare", AcademicDomain.GENERAL_ACADEMIC, listOf("assistance", "aid", "support")),
        ),
        entry(
            "create", "/kriˈeɪt/", null, listOf("creates", "created", "creating", "creation", "creative"),
            SenseSpec(PartOfSpeech.VERB, "to bring something new into existence or produce an effect", "yaratmak, oluşturmak, üretmek", AcademicDomain.GENERAL_ACADEMIC, listOf("produce", "generate", "design", "build")),
        ),
        entry(
            "next", "/nekst/", null, listOf(),
            SenseSpec(PartOfSpeech.ADJECTIVE, "coming immediately after the current one in order or time", "bir sonraki, gelecek, sıradaki", AcademicDomain.GENERAL_ACADEMIC, listOf("following", "subsequent", "upcoming")),
        ),
        entry(
            "serious", "/ˈsɪə.ri.əs/", null, listOf("seriously"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "important, earnest, or requiring careful thought", "ciddi, önemli, ağırbaşlı", AcademicDomain.GENERAL_ACADEMIC, listOf("earnest", "grave", "critical")),
            SenseSpec(PartOfSpeech.ADVERB, "with genuine commitment or without trivializing", "ciddi olarak, cidden, gerçekten", AcademicDomain.GENERAL_ACADEMIC, listOf("earnestly", "gravely", "genuinely")),
        ),
        entry(
            "now", "/naʊ/", null, listOf(),
            SenseSpec(PartOfSpeech.ADVERB, "at the present moment; immediately without delay", "şimdi, şu anda, hemen", AcademicDomain.GENERAL_ACADEMIC, listOf("currently", "presently", "immediately")),
        ),
        entry(
            "lecturer", "/ˈlek.tʃər.ər/", null, listOf("lecture", "lectures", "lectured"),
            SenseSpec(PartOfSpeech.NOUN, "an academic teacher or speaker who gives university lectures", "öğretim görevlisi, okutman, konuşmacı", AcademicDomain.GENERAL_ACADEMIC, listOf("instructor", "professor", "speaker")),
        ),
        entry(
            "university", "/ˌjuː.nɪˈvɜːr.sə.ti/", null, listOf("universities"),
            SenseSpec(PartOfSpeech.NOUN, "higher-education and research institution granting academic degrees", "üniversite, yükseköğretim kurumu", AcademicDomain.GENERAL_ACADEMIC, listOf("academy", "college", "institute")),
        ),
        entry(
            "school", "/skuːl/", null, listOf("schools"),
            SenseSpec(PartOfSpeech.NOUN, "educational institution, faculty, or shared intellectual tradition", "okul, fakülte, ekol", AcademicDomain.GENERAL_ACADEMIC, listOf("academy", "faculty", "tradition")),
        ),
        entry(
            "build", "/bɪld/", null, listOf("builds", "built", "building"),
            SenseSpec(PartOfSpeech.VERB, "to construct, assemble, or develop progressively", "inşa etmek, kurmak, geliştirmek", AcademicDomain.SOFTWARE_ENGINEERING, listOf("construct", "develop", "assemble")),
        ),
        entry(
            "measure", "/ˈmeʒ.ər/", null, listOf("measures", "measured", "measuring", "measurement"),
            SenseSpec(PartOfSpeech.VERB, "to ascertain size, extent, or empirical impact quantitatively", "ölçmek, değerlendirmek, saptamak", AcademicDomain.GENERAL_ACADEMIC, listOf("quantify", "gauge", "assess")),
            SenseSpec(PartOfSpeech.NOUN, "metric, standard unit, or deliberate action taken", "ölçü, ölçüt, önlem, tedbir", AcademicDomain.MATHEMATICS, listOf("metric", "gauge", "step")),
        ),
        entry(
            "value", "/ˈvæl.juː/", null, listOf("values", "valued", "valuing", "valuable"),
            SenseSpec(PartOfSpeech.NOUN, "usefulness, monetary worth, or numerical quantity assigned to a variable", "değer, kıymet; sayısal değer", AcademicDomain.ECONOMICS, listOf("worth", "utility", "magnitude")),
            SenseSpec(PartOfSpeech.VERB, "to estimate worth or regard highly", "değer biçmek, önem vermek", AcademicDomain.GENERAL_ACADEMIC, listOf("appraise", "esteem", "prize")),
        ),
        entry(
            "customer", "/ˈkʌs.tə.mər/", null, listOf("customers"),
            SenseSpec(PartOfSpeech.NOUN, "person or organization purchasing or using a product or service", "müşteri, alıcı, kullanıcı", AcademicDomain.ECONOMICS, listOf("client", "buyer", "patron")),
        ),
        entry(
            "product", "/ˈprɒd.ʌkt/", null, listOf("products", "production", "productive"),
            SenseSpec(PartOfSpeech.NOUN, "artifact, software, or good created to serve a user need", "ürün, mamul", AcademicDomain.ECONOMICS, listOf("good", "offering", "output")),
            SenseSpec(PartOfSpeech.NOUN, "result of multiplying two or more numbers or vectors", "çarpım", AcademicDomain.MATHEMATICS, listOf("multiple", "result")),
        ),
        entry(
            "market", "/ˈmɑːr.kɪt/", null, listOf("markets", "marketed", "marketing"),
            SenseSpec(PartOfSpeech.NOUN, "arena or aggregate demand where buyers and sellers exchange value", "pazar, piyasa, borsa", AcademicDomain.ECONOMICS, listOf("marketplace", "arena", "demand")),
            SenseSpec(PartOfSpeech.VERB, "to promote, position, and offer a product for adoption", "pazarlamak, tanıtmak", AcademicDomain.ECONOMICS, listOf("promote", "advertise", "sell")),
        ),
        entry(
            "growth", "/ɡrəʊθ/", null, listOf("grow", "grows", "grew", "grown", "growing"),
            SenseSpec(PartOfSpeech.NOUN, "measurable increase in size, revenue, user base, or complexity", "büyüme, artış, gelişme", AcademicDomain.ECONOMICS, listOf("expansion", "increase", "gain")),
        ),
        entry(
            "experiment", "/ɪkˈsper.ɪ.mənt/", null, listOf("experiments", "experimented", "experimenting", "experimental"),
            SenseSpec(PartOfSpeech.NOUN, "controlled test designed to test a hypothesis or measure causation", "deney, test çalışması", AcademicDomain.GENERAL_ACADEMIC, listOf("trial", "test", "study")),
            SenseSpec(PartOfSpeech.VERB, "to try new configurations systematically to discover what works", "deney yapmak, denemek", AcademicDomain.GENERAL_ACADEMIC, listOf("test", "trial", "probe")),
        ),
        entry(
            "feedback", "/ˈfiːd.bæk/", null, listOf(),
            SenseSpec(PartOfSpeech.NOUN, "information about results returned to adjust and improve a system", "geri bildirim, dönüt, geribesleme", AcademicDomain.GENERAL_ACADEMIC, listOf("response", "evaluation", "input")),
        ),
        entry(
            "iterate", "/ˈɪt.ə.reɪt/", null, listOf("iterates", "iterated", "iterating", "iteration", "iterative"),
            SenseSpec(PartOfSpeech.VERB, "to repeat a refinement cycle to move closer to a goal", "yinelemek, adım adım iyileştirmek", AcademicDomain.SOFTWARE_ENGINEERING, listOf("repeat", "refine", "cycle")),
        ),
        entry(
            "process", "/ˈprəʊ.ses/", null, listOf("processes", "processed", "processing"),
            SenseSpec(PartOfSpeech.NOUN, "ordered series of actions producing a result", "süreç, işlem, yöntem", AcademicDomain.GENERAL_ACADEMIC, listOf("procedure", "workflow", "mechanism")),
            SenseSpec(PartOfSpeech.VERB, "to handle, transform, or compute systematically", "işlemek, işlemden geçirmek", AcademicDomain.COMPUTER_SCIENCE, listOf("handle", "compute", "transform")),
        ),
        entry(
            "system", "/ˈsɪs.təm/", null, listOf("systems", "systematic"),
            SenseSpec(PartOfSpeech.NOUN, "interconnected set of parts functioning as an organized whole", "sistem, düzen, dizge", AcademicDomain.GENERAL_ACADEMIC, listOf("framework", "network", "architecture")),
        ),
        entry(
            "principle", "/ˈprɪn.sə.pəl/", null, listOf("principles"),
            SenseSpec(PartOfSpeech.NOUN, "fundamental truth, rule, or guiding proposition", "ilke, prensip, temel kural", AcademicDomain.GENERAL_ACADEMIC, listOf("rule", "tenet", "law", "axiom")),
        ),
        entry(
            "concept", "/ˈkɒn.sept/", null, listOf("concepts", "conceptual"),
            SenseSpec(PartOfSpeech.NOUN, "an abstract idea or general mental construct", "kavram, konsept, düşünce", AcademicDomain.GENERAL_ACADEMIC, listOf("notion", "idea", "construct")),
        ),
        entry(
            "practice", "/ˈpræk.tɪs/", null, listOf("practices", "practiced", "practicing", "practical"),
            SenseSpec(PartOfSpeech.NOUN, "actual application or habitual execution of a method", "uygulama, pratik, alıştırma", AcademicDomain.GENERAL_ACADEMIC, listOf("application", "exercise", "custom")),
            SenseSpec(PartOfSpeech.VERB, "to exercise repeatedly to achieve mastery", "uygulamak, pratik yapmak", AcademicDomain.GENERAL_ACADEMIC, listOf("apply", "rehearse", "perform")),
        ),
        entry(
            "experience", "/ɪkˈspɪə.ri.əns/", null, listOf("experiences", "experienced", "experiencing"),
            SenseSpec(PartOfSpeech.NOUN, "practical knowledge or observation accumulated over time", "deneyim, tecrübe, yaşantı", AcademicDomain.GENERAL_ACADEMIC, listOf("practice", "exposure", "know-how")),
            SenseSpec(PartOfSpeech.VERB, "to undergo or encounter directly", "deneyimlemek, yaşamak, tecrübe etmek", AcademicDomain.GENERAL_ACADEMIC, listOf("undergo", "encounter")),
        ),
        entry(
            "knowledge", "/ˈnɒl.ɪdʒ/", null, listOf(),
            SenseSpec(PartOfSpeech.NOUN, "justified understanding, facts, or skills acquired through inquiry", "bilgi, birikim, malumat", AcademicDomain.GENERAL_ACADEMIC, listOf("understanding", "expertise", "insight")),
        ),
        entry(
            "research", "/rɪˈsɜːrtʃ/", null, listOf("researches", "researched", "researching", "researcher"),
            SenseSpec(PartOfSpeech.NOUN, "systematic investigation aimed at discovering new facts or principles", "araştırma, bilimsel inceleme", AcademicDomain.GENERAL_ACADEMIC, listOf("study", "inquiry", "investigation")),
            SenseSpec(PartOfSpeech.VERB, "to investigate systematically and critically", "araştırmak, incelemek", AcademicDomain.GENERAL_ACADEMIC, listOf("investigate", "examine", "explore")),
        ),
        entry(
            "study", "/ˈstʌd.i/", null, listOf("studies", "studied", "studying"),
            SenseSpec(PartOfSpeech.NOUN, "detailed examination, experiment, or published academic work", "çalışma, araştırma, inceleme", AcademicDomain.GENERAL_ACADEMIC, listOf("investigation", "paper", "analysis")),
            SenseSpec(PartOfSpeech.VERB, "to devote time to learning, analyzing, or observing carefully", "çalışmak, incelemek, öğrenmek", AcademicDomain.GENERAL_ACADEMIC, listOf("examine", "learn", "investigate")),
        ),
        entry(
            "problem", "/ˈprɒb.ləm/", null, listOf("problems", "problematic"),
            SenseSpec(PartOfSpeech.NOUN, "difficulty, unresolved question, or gap requiring solution", "sorun, problem, mesele", AcademicDomain.GENERAL_ACADEMIC, listOf("issue", "challenge", "dilemma")),
        ),
        entry(
            "solution", "/səˈluː.ʃən/", null, listOf("solutions", "solve", "solved", "solving"),
            SenseSpec(PartOfSpeech.NOUN, "an answer, method, or fix resolving a difficulty", "çözüm, çare", AcademicDomain.GENERAL_ACADEMIC, listOf("resolution", "answer", "remedy")),
            SenseSpec(PartOfSpeech.NOUN, "homogeneous liquid mixture where solute dissolves in solvent", "çözelti, solüsyon", AcademicDomain.PHYSICS, listOf("mixture", "suspension")),
        ),
        entry(
            "challenge", "/ˈtʃæl.ɪndʒ/", null, listOf("challenges", "challenged", "challenging"),
            SenseSpec(PartOfSpeech.NOUN, "demanding obstacle or test of capability", "zorluk, meydan okuma, sınama", AcademicDomain.GENERAL_ACADEMIC, listOf("obstacle", "hurdle", "test")),
            SenseSpec(PartOfSpeech.VERB, "to question the validity of or invite to contest", "sorgulamak, itiraz etmek, meydan okumak", AcademicDomain.GENERAL_ACADEMIC, listOf("question", "dispute", "contest")),
        ),
        entry(
            "opportunity", "/ˌɒp.ərˈtuː.nə.ti/", null, listOf("opportunities"),
            SenseSpec(PartOfSpeech.NOUN, "favorable circumstance or opening for progress", "fırsat, olanak, imkan", AcademicDomain.ECONOMICS, listOf("chance", "opening", "prospect")),
        ),
        entry(
            "risk", "/rɪsk/", null, listOf("risks", "risked", "risky"),
            SenseSpec(PartOfSpeech.NOUN, "exposure to potential loss, hazard, or uncertainty", "risk, tehlike, belirsizlik olasılığı", AcademicDomain.ECONOMICS, listOf("hazard", "uncertainty", "exposure")),
            SenseSpec(PartOfSpeech.VERB, "to expose to danger or chance of loss", "riske atmak, göze almak", AcademicDomain.GENERAL_ACADEMIC, listOf("hazard", "venture", "jeopardize")),
        ),
        entry(
            "impact", "/ˈɪm.pækt/", null, listOf("impacts", "impacted", "impacting"),
            SenseSpec(PartOfSpeech.NOUN, "marked effect, influence, or collision force", "etki, tesir; çarpışma", AcademicDomain.GENERAL_ACADEMIC, listOf("effect", "influence", "consequence")),
            SenseSpec(PartOfSpeech.VERB, "to strongly affect or alter an outcome", "etkilemek, etki yapmak", AcademicDomain.GENERAL_ACADEMIC, listOf("affect", "influence", "shape")),
        ),
        entry(
            "change", "/tʃeɪndʒ/", null, listOf("changes", "changed", "changing"),
            SenseSpec(PartOfSpeech.NOUN, "transition, modification, or difference over time", "değişim, değişiklik, dönüşüm", AcademicDomain.GENERAL_ACADEMIC, listOf("shift", "alteration", "transition")),
            SenseSpec(PartOfSpeech.VERB, "to make or become different; alter or exchange", "değişmek, değiştirmek, dönüştürmek", AcademicDomain.GENERAL_ACADEMIC, listOf("alter", "modify", "transform")),
        ),
        entry(
            "decision", "/dɪˈsɪʒ.ən/", null, listOf("decisions", "decide", "decided", "deciding"),
            SenseSpec(PartOfSpeech.NOUN, "a conclusion or resolution reached after deliberation", "karar, hüküm, tercih", AcademicDomain.GENERAL_ACADEMIC, listOf("choice", "judgment", "resolution")),
        ),
        entry(
            "strategy", "/ˈstræt.ə.dʒi/", null, listOf("strategies", "strategic", "strategically"),
            SenseSpec(PartOfSpeech.NOUN, "coherent long-term plan of action designed to achieve goals", "strateji, uzun vadeli plan", AcademicDomain.ECONOMICS, listOf("plan", "tactic", "policy")),
        ),
        entry(
            "plan", "/plæn/", null, listOf("plans", "planned", "planning"),
            SenseSpec(PartOfSpeech.NOUN, "detailed proposal or blueprint for achieving an aim", "plan, tasarı, program", AcademicDomain.GENERAL_ACADEMIC, listOf("blueprint", "scheme", "strategy")),
            SenseSpec(PartOfSpeech.VERB, "to design, intend, or organize beforehand", "planlamak, tasarlamak", AcademicDomain.GENERAL_ACADEMIC, listOf("design", "schedule", "devise")),
        ),
        entry(
            "goal", "/ɡəʊl/", null, listOf("goals"),
            SenseSpec(PartOfSpeech.NOUN, "desired aim or target outcome toward which effort is directed", "hedef, amaç, gaye", AcademicDomain.GENERAL_ACADEMIC, listOf("aim", "objective", "target")),
        ),
        entry(
            "purpose", "/ˈpɜːr.pəs/", null, listOf("purposes", "purposeful"),
            SenseSpec(PartOfSpeech.NOUN, "the reason something exists, is done, or is created", "amaç, gaye, maksat", AcademicDomain.GENERAL_ACADEMIC, listOf("aim", "intent", "objective")),
        ),
        entry(
            "reason", "/ˈriː.zən/", null, listOf("reasons", "reasoned", "reasoning"),
            SenseSpec(PartOfSpeech.NOUN, "cause, justification, or logical explanation", "sebep, neden, gerekçe; akıl", AcademicDomain.GENERAL_ACADEMIC, listOf("cause", "rationale", "motive")),
            SenseSpec(PartOfSpeech.VERB, "to think logically and draw conclusions from evidence", "akıl yürütmek, mantık kurmak", AcademicDomain.GENERAL_ACADEMIC, listOf("deduce", "infer", "argue")),
        ),
        entry(
            "result", "/rɪˈzʌlt/", null, listOf("results", "resulted", "resulting"),
            SenseSpec(PartOfSpeech.NOUN, "outcome or consequence brought about by an action or experiment", "sonuç, netice, çıktı", AcademicDomain.GENERAL_ACADEMIC, listOf("outcome", "finding", "consequence")),
            SenseSpec(PartOfSpeech.VERB, "to occur as a consequence of something", "sonuçlanmak, yol açmak", AcademicDomain.GENERAL_ACADEMIC, listOf("arise", "follow", "ensue")),
        ),
        entry(
            "effect", "/ɪˈfekt/", null, listOf("effects", "effective", "effectively"),
            SenseSpec(PartOfSpeech.NOUN, "a change that is a result or consequence of a cause", "etki, sonuç, tesir", AcademicDomain.GENERAL_ACADEMIC, listOf("impact", "outcome", "consequence")),
            SenseSpec(PartOfSpeech.ADJECTIVE, "successful in producing the intended or desired result", "etkili, verimli, sonuç veren", AcademicDomain.GENERAL_ACADEMIC, listOf("efficient", "potent", "productive")),
        ),
        entry(
            "affect", "/əˈfekt/", null, listOf("affects", "affected", "affecting"),
            SenseSpec(PartOfSpeech.VERB, "to have an influence on or produce a change in something", "etkilemek, tesir etmek, değiştirmek", AcademicDomain.GENERAL_ACADEMIC, listOf("influence", "impact", "alter")),
        ),
        entry(
            "require", "/rɪˈkwaɪər/", null, listOf("requires", "required", "requiring", "requirement"),
            SenseSpec(PartOfSpeech.VERB, "to need or make necessary as a condition", "gerektirmek, ihtiyaç duymak, şart koşmak", AcademicDomain.GENERAL_ACADEMIC, listOf("need", "demand", "necessitate")),
        ),
        entry(
            "provide", "/prəˈvaɪd/", null, listOf("provides", "provided", "providing"),
            SenseSpec(PartOfSpeech.VERB, "to supply, make available, or furnish", "sağlamak, sunmak, temin etmek", AcademicDomain.GENERAL_ACADEMIC, listOf("supply", "offer", "deliver")),
        ),
        entry(
            "include", "/ɪnˈkluːd/", null, listOf("includes", "included", "including", "inclusion"),
            SenseSpec(PartOfSpeech.VERB, "to contain as part of a whole", "içermek, kapsamak, dahil etmek", AcademicDomain.GENERAL_ACADEMIC, listOf("contain", "comprise", "encompass")),
        ),
        entry(
            "consider", "/kənˈsɪd.ər/", null, listOf("considers", "considered", "considering", "consideration"),
            SenseSpec(PartOfSpeech.VERB, "to think carefully about, evaluate, or regard in a specific way", "düşünmek, göz önünde bulundurmak, saymak", AcademicDomain.GENERAL_ACADEMIC, listOf("evaluate", "regard", "contemplate")),
        ),
        entry(
            "suggest", "/səɡˈdʒest/", null, listOf("suggests", "suggested", "suggesting", "suggestion"),
            SenseSpec(PartOfSpeech.VERB, "to put forward for consideration or indicate indirectly", "önermek; işaret etmek, ima etmek", AcademicDomain.GENERAL_ACADEMIC, listOf("propose", "recommend", "imply")),
        ),
        entry(
            "explain", "/ɪkˈspleɪn/", null, listOf("explains", "explained", "explaining", "explanation"),
            SenseSpec(PartOfSpeech.VERB, "to make clear or account for reasons and mechanisms", "açıklamak, izah etmek, gerekçesini ortaya koymak", AcademicDomain.GENERAL_ACADEMIC, listOf("clarify", "elucidate", "account for")),
        ),
        entry(
            "describe", "/dɪˈskraɪb/", null, listOf("describes", "described", "describing", "description"),
            SenseSpec(PartOfSpeech.VERB, "to represent features, structure, or events in detail", "betimlemek, tanımlamak, anlatmak", AcademicDomain.GENERAL_ACADEMIC, listOf("depict", "characterize", "outline")),
        ),
        entry(
            "compare", "/kəmˈpeər/", null, listOf("compares", "compared", "comparing", "comparison"),
            SenseSpec(PartOfSpeech.VERB, "to examine similarities and differences between items", "karşılaştırmak, kıyaslamak", AcademicDomain.GENERAL_ACADEMIC, listOf("contrast", "benchmark", "juxtapose")),
        ),
        entry(
            "develop", "/dɪˈvel.əp/", null, listOf("develops", "developed", "developing", "development"),
            SenseSpec(PartOfSpeech.VERB, "to grow, elaborate, or build systematically over time", "geliştirmek, gelişmek, ilerletmek", AcademicDomain.SOFTWARE_ENGINEERING, listOf("evolve", "create", "cultivate")),
        ),
        entry(
            "design", "/dɪˈzaɪn/", null, listOf("designs", "designed", "designing", "designer"),
            SenseSpec(PartOfSpeech.NOUN, "intentional plan, blueprint, or structural layout", "tasarım, dizayn, plan", AcademicDomain.SOFTWARE_ENGINEERING, listOf("architecture", "blueprint", "layout")),
            SenseSpec(PartOfSpeech.VERB, "to conceive and plan form and function deliberately", "tasarlamak, planlamak, kurgulamak", AcademicDomain.GENERAL_ACADEMIC, listOf("architect", "craft", "devise")),
        ),
        entry(
            "improve", "/ɪmˈpruːv/", null, listOf("improves", "improved", "improving", "improvement"),
            SenseSpec(PartOfSpeech.VERB, "to make or become better in quality or performance", "iyileştirmek, geliştirmek, ilerleme kaydetmek", AcademicDomain.GENERAL_ACADEMIC, listOf("enhance", "refine", "upgrade")),
        ),
        entry(
            "increase", "/ɪnˈkriːs/", null, listOf("increases", "increased", "increasing"),
            SenseSpec(PartOfSpeech.VERB, "to grow larger in size, amount, or intensity", "artırmak, çoğaltmak, yükselmek", AcademicDomain.GENERAL_ACADEMIC, listOf("raise", "expand", "boost")),
            SenseSpec(PartOfSpeech.NOUN, "an upward rise or addition", "artış, yükselme, büyüme", AcademicDomain.ECONOMICS, listOf("growth", "gain", "rise")),
        ),
        entry(
            "reduce", "/rɪˈdjuːs/", null, listOf("reduces", "reduced", "reducing", "reduction"),
            SenseSpec(PartOfSpeech.VERB, "to make smaller in amount, degree, or complexity", "azaltmak, düşürmek, indirgemek", AcademicDomain.GENERAL_ACADEMIC, listOf("decrease", "minimize", "curtail")),
        ),
        entry(
            "work", "/wɜːrk/", null, listOf("works", "worked", "working"),
            SenseSpec(PartOfSpeech.VERB, "to operate effectively, perform labor, or function", "çalışmak, işlemek, işe yaramak", AcademicDomain.GENERAL_ACADEMIC, listOf("operate", "function", "succeed")),
            SenseSpec(PartOfSpeech.NOUN, "effort, employment, or produced intellectual output", "iş, çalışma, eser", AcademicDomain.GENERAL_ACADEMIC, listOf("labor", "study", "effort")),
        ),
        entry(
            "make", "/meɪk/", null, listOf("makes", "made", "making"),
            SenseSpec(PartOfSpeech.VERB, "to produce, form, cause, or compel", "yapmak, üretmek, oluşturmak, kılmak", AcademicDomain.GENERAL_ACADEMIC, listOf("create", "produce", "render")),
        ),
        entry(
            "take", "/teɪk/", null, listOf("takes", "took", "taken", "taking"),
            SenseSpec(PartOfSpeech.VERB, "to grasp, require, adopt, or accept", "almak, üstlenmek, gerektirmek", AcademicDomain.GENERAL_ACADEMIC, listOf("acquire", "require", "adopt")),
        ),
        entry(
            "give", "/ɡɪv/", null, listOf("gives", "gave", "given", "giving"),
            SenseSpec(PartOfSpeech.VERB, "to transfer, supply, yield, or grant", "vermek, sunmak, sağlamak", AcademicDomain.GENERAL_ACADEMIC, listOf("provide", "grant", "yield")),
        ),
        entry(
            "think", "/θɪŋk/", null, listOf("thinks", "thought", "thinking"),
            SenseSpec(PartOfSpeech.VERB, "to reason, believe, reflect, or form a judgment", "düşünmek, inanmak, akıl yormak", AcademicDomain.GENERAL_ACADEMIC, listOf("reflect", "reason", "consider")),
        ),
        entry(
            "know", "/nəʊ/", null, listOf("knows", "knew", "known", "knowing"),
            SenseSpec(PartOfSpeech.VERB, "to possess certainty, familiarity, or verified understanding", "bilmek, tanımak, haberdar olmak", AcademicDomain.GENERAL_ACADEMIC, listOf("understand", "recognize", "comprehend")),
        ),
        entry(
            "need", "/niːd/", null, listOf("needs", "needed", "needing"),
            SenseSpec(PartOfSpeech.VERB, "to require something essential or indispensable", "ihtiyaç duymak, gerektirmek, gerek olmak", AcademicDomain.GENERAL_ACADEMIC, listOf("require", "necessitate")),
            SenseSpec(PartOfSpeech.NOUN, "a condition lacking something necessary or desired", "ihtiyaç, gereksinim", AcademicDomain.ECONOMICS, listOf("requirement", "necessity", "demand")),
        ),
        entry(
            "use", "/juːz/", null, listOf("uses", "used", "using", "useful", "usage"),
            SenseSpec(PartOfSpeech.VERB, "to employ or utilize for a practical purpose", "kullanmak, faydalanmak, uygulamak", AcademicDomain.GENERAL_ACADEMIC, listOf("employ", "utilize", "apply")),
            SenseSpec(PartOfSpeech.NOUN, "practical utility, purpose, or act of employing", "kullanım, fayda, yarar", AcademicDomain.GENERAL_ACADEMIC, listOf("utility", "application", "usage")),
        ),
        entry(
            "try", "/traɪ/", null, listOf("tries", "tried", "trying"),
            SenseSpec(PartOfSpeech.VERB, "to make an attempt or test empirically", "denemek, çabalamak, sınamak", AcademicDomain.GENERAL_ACADEMIC, listOf("attempt", "test", "endeavor")),
        ),
        entry(
            "mean", "/miːn/", null, listOf("means", "meant", "meaning", "meaningful"),
            SenseSpec(PartOfSpeech.VERB, "to signify, denote, or intend", "anlamına gelmek, kastetmek, demek istemek", AcademicDomain.GENERAL_ACADEMIC, listOf("signify", "denote", "intend")),
            SenseSpec(PartOfSpeech.NOUN, "statistical arithmetic average of a collection of numbers", "aritmetik ortalama", AcademicDomain.MATHEMATICS, listOf("average", "expectation")),
        ),
        entry(
            "show", "/ʃəʊ/", null, listOf("shows", "showed", "shown", "showing"),
            SenseSpec(PartOfSpeech.VERB, "to reveal, prove, display, or guide", "göstermek, kanıtlamak, ortaya koymak", AcademicDomain.GENERAL_ACADEMIC, listOf("demonstrate", "reveal", "display")),
        ),
        entry(
            "keep", "/kiːp/", null, listOf("keeps", "kept", "keeping"),
            SenseSpec(PartOfSpeech.VERB, "to retain, preserve, continue, or maintain", "tutmak, korumak, sürdürmek", AcademicDomain.GENERAL_ACADEMIC, listOf("retain", "maintain", "preserve")),
        ),
        entry(
            "hold", "/həʊld/", null, listOf("holds", "held", "holding"),
            SenseSpec(PartOfSpeech.VERB, "to grasp, contain, remain valid, or convene", "tutmak, elinde bulundurmak; geçerli olmak", AcademicDomain.GENERAL_ACADEMIC, listOf("maintain", "apply", "retain")),
        ),
        entry(
            "begin", "/bɪˈɡɪn/", null, listOf("begins", "began", "begun", "beginning"),
            SenseSpec(PartOfSpeech.VERB, "to commence or initiate the first stage", "başlamak, başlatmak", AcademicDomain.GENERAL_ACADEMIC, listOf("start", "commence", "initiate")),
        ),
        entry(
            "start", "/stɑːrt/", null, listOf("starts", "started", "starting"),
            SenseSpec(PartOfSpeech.VERB, "to begin a process, movement, or enterprise", "başlamak, başlatmak, girişmek", AcademicDomain.GENERAL_ACADEMIC, listOf("begin", "initiate", "launch")),
            SenseSpec(PartOfSpeech.NOUN, "the beginning point or early stage", "başlangıç, başlangıç noktası", AcademicDomain.GENERAL_ACADEMIC, listOf("beginning", "outset", "onset")),
        ),
        entry(
            "lead", "/liːd/", null, listOf("leads", "led", "leading", "leader", "leadership"),
            SenseSpec(PartOfSpeech.VERB, "to guide, direct, or bring about a result", "öncülük etmek, yönetmek; yol açmak", AcademicDomain.GENERAL_ACADEMIC, listOf("guide", "direct", "cause")),
            SenseSpec(PartOfSpeech.NOUN, "front-running position, clue, or prospect", "öncülük, ipucu, potansiyel müşteri", AcademicDomain.ECONOMICS, listOf("advantage", "clue", "prospect")),
        ),
        entry(
            "follow", "/ˈfɒl.əʊ/", null, listOf("follows", "followed", "following"),
            SenseSpec(PartOfSpeech.VERB, "to come after, obey, or trace logically", "takip etmek, izlemek, uymak; sonuç olarak çıkmak", AcademicDomain.GENERAL_ACADEMIC, listOf("pursue", "trace", "ensue")),
        ),
        entry(
            "share", "/ʃeər/", null, listOf("shares", "shared", "sharing"),
            SenseSpec(PartOfSpeech.VERB, "to divide, distribute, or communicate in common", "paylaşmak, ortak kullanmak", AcademicDomain.GENERAL_ACADEMIC, listOf("distribute", "divide", "partake")),
            SenseSpec(PartOfSpeech.NOUN, "portion belonging to a holder or equity unit in a company", "pay, hisse, hisse senedi", AcademicDomain.ECONOMICS, listOf("portion", "equity", "stake")),
        ),
        entry(
            "support", "/səˈpɔːrt/", null, listOf("supports", "supported", "supporting"),
            SenseSpec(PartOfSpeech.VERB, "to uphold, corroborate with evidence, or assist", "desteklemek, doğrulamak, ayakta tutmak", AcademicDomain.GENERAL_ACADEMIC, listOf("back", "corroborate", "assist")),
            SenseSpec(PartOfSpeech.NOUN, "help, backing, or empirical corroboration", "destek, dayanak", AcademicDomain.GENERAL_ACADEMIC, listOf("backing", "aid", "validation")),
        ),
        entry(
            "scale", "/skeɪl/", null, listOf("scales", "scaled", "scaling"),
            SenseSpec(PartOfSpeech.NOUN, "relative magnitude, graduated measurement system, or ratio", "ölçek, boyut, kademe", AcademicDomain.MATHEMATICS, listOf("magnitude", "proportion", "range")),
            SenseSpec(PartOfSpeech.VERB, "to expand capacity or output sustainably with demand", "ölçeklemek, büyütmek", AcademicDomain.ECONOMICS, listOf("expand", "grow", "multiply")),
        ),
        entry(
            "success", "/səkˈses/", null, listOf("succeed", "succeeds", "succeeded", "successful"),
            SenseSpec(PartOfSpeech.NOUN, "accomplishment of an intended aim or favorable outcome", "başarı, muvaffakiyet", AcademicDomain.GENERAL_ACADEMIC, listOf("achievement", "triumph", "attainment")),
        ),
        entry(
            "failure", "/ˈfeɪl.jər/", null, listOf("failures", "fail", "fails", "failed", "failing"),
            SenseSpec(PartOfSpeech.NOUN, "lack of success, breakdown, or unmet requirement", "başarısızlık, aksama, arıza", AcademicDomain.GENERAL_ACADEMIC, listOf("defeat", "breakdown", "shortfall")),
        ),
        entry(
            "achieve", "/əˈtʃiːv/", null, listOf("achieves", "achieved", "achieving", "achievement"),
            SenseSpec(PartOfSpeech.VERB, "to successfully reach a desired objective through effort", "başarmak, ulaşmak, elde etmek", AcademicDomain.GENERAL_ACADEMIC, listOf("accomplish", "attain", "realize")),
        ),
        entry(
            "progress", "/ˈprəʊ.ɡres/", null, listOf("progresses", "progressed", "progressing", "progressive"),
            SenseSpec(PartOfSpeech.NOUN, "forward movement toward a goal or higher stage", "ilerleme, gelişme, aşama kaydetme", AcademicDomain.GENERAL_ACADEMIC, listOf("advancement", "headway", "momentum")),
            SenseSpec(PartOfSpeech.VERB, "to move forward or develop gradually", "ilerlemek, gelişmek", AcademicDomain.GENERAL_ACADEMIC, listOf("advance", "proceed", "evolve")),
        ),
        entry(
            "factor", "/ˈfæk.tər/", null, listOf("factors", "factored", "factoring"),
            SenseSpec(PartOfSpeech.NOUN, "a circumstance, variable, or element contributing to a result", "etken, faktör, unsur", AcademicDomain.GENERAL_ACADEMIC, listOf("element", "determinant", "cause")),
            SenseSpec(PartOfSpeech.NOUN, "number or polynomial dividing another evenly", "çarpan, bölen", AcademicDomain.MATHEMATICS, listOf("divisor", "coefficient")),
        ),
        entry(
            "pattern", "/ˈpæt.ərn/", null, listOf("patterns", "patterned"),
            SenseSpec(PartOfSpeech.NOUN, "regularly recurring structure, trend, or reusable design", "örüntü, kalıp, model, desen", AcademicDomain.COMPUTER_SCIENCE, listOf("structure", "template", "regularity")),
        ),
        entry(
            "structure", "/ˈstrʌk.tʃər/", null, listOf("structures", "structured", "structural"),
            SenseSpec(PartOfSpeech.NOUN, "arrangement and relations among parts of a complex whole", "yapı, düzen, kurgu, iskelet", AcademicDomain.GENERAL_ACADEMIC, listOf("framework", "organization", "architecture")),
        ),
        entry(
            "level", "/ˈlev.əl/", null, listOf("levels", "leveled"),
            SenseSpec(PartOfSpeech.NOUN, "height, degree, rank, or tier on a scale", "düzey, seviye, kademe", AcademicDomain.GENERAL_ACADEMIC, listOf("tier", "degree", "grade")),
            SenseSpec(PartOfSpeech.ADJECTIVE, "horizontal, flat, or equal in degree", "düz, yatay, eşit", AcademicDomain.GENERAL_ACADEMIC, listOf("flat", "even", "uniform")),
        ),
        entry(
            "rate", "/reɪt/", null, listOf("rates", "rated", "rating"),
            SenseSpec(PartOfSpeech.NOUN, "ratio measuring speed, frequency, or cost per unit", "oran, hız, tarife, kur", AcademicDomain.MATHEMATICS, listOf("ratio", "pace", "frequency")),
            SenseSpec(PartOfSpeech.VERB, "to evaluate or assign a score/grade", "değerlendirmek, puanlamak, derecelendirmek", AcademicDomain.GENERAL_ACADEMIC, listOf("evaluate", "rank", "grade")),
        ),
        entry(
            "role", "/rəʊl/", null, listOf("roles"),
            SenseSpec(PartOfSpeech.NOUN, "the function assumed or part played in a process", "rol, görev, işlev", AcademicDomain.GENERAL_ACADEMIC, listOf("function", "part", "capacity")),
        ),
        entry(
            "case", "/keɪs/", null, listOf("cases"),
            SenseSpec(PartOfSpeech.NOUN, "particular instance, situation, or legal dispute", "durum, vaka, örnek; dava", AcademicDomain.GENERAL_ACADEMIC, listOf("instance", "example", "scenario")),
        ),
        entry(
            "fact", "/fækt/", null, listOf("facts", "factual"),
            SenseSpec(PartOfSpeech.NOUN, "verified piece of reality or indisputable observation", "gerçek, olgu, vaka", AcademicDomain.GENERAL_ACADEMIC, listOf("truth", "reality", "datum")),
        ),
        entry(
            "point", "/pɔɪnt/", null, listOf("points", "pointed", "pointing"),
            SenseSpec(PartOfSpeech.NOUN, "essential idea, exact position, or moment", "nokta; ana fikir, husus, derece", AcademicDomain.GENERAL_ACADEMIC, listOf("position", "argument", "aspect")),
            SenseSpec(PartOfSpeech.VERB, "to direct attention or indicate direction", "işaret etmek, göstermek", AcademicDomain.GENERAL_ACADEMIC, listOf("indicate", "aim", "direct")),
        ),
        entry(
            "way", "/weɪ/", null, listOf("ways"),
            SenseSpec(PartOfSpeech.NOUN, "method, manner, path, or direction", "yol, yöntem, biçim, tarz", AcademicDomain.GENERAL_ACADEMIC, listOf("method", "manner", "route")),
        ),
        entry(
            "time", "/taɪm/", null, listOf("times", "timed", "timing"),
            SenseSpec(PartOfSpeech.NOUN, "indefinite continued progress of existence, duration, or occasion", "zaman, süre, vakit; kez, defa", AcademicDomain.GENERAL_ACADEMIC, listOf("duration", "period", "occasion")),
        ),
        entry(
            "world", "/wɜːrld/", null, listOf("worlds"),
            SenseSpec(PartOfSpeech.NOUN, "the earth, human society, or a distinct domain of activity", "dünya, yeryüzü; alem, alan", AcademicDomain.GENERAL_ACADEMIC, listOf("globe", "realm", "domain")),
        ),
        entry(
            "group", "/ɡruːp/", null, listOf("groups", "grouped", "grouping"),
            SenseSpec(PartOfSpeech.NOUN, "collection of people, objects, or entities sharing traits", "grup, küme, topluluk", AcademicDomain.GENERAL_ACADEMIC, listOf("cluster", "team", "set")),
            SenseSpec(PartOfSpeech.NOUN, "algebraic set with an associative binary operation and inverses", "grup (cebir)", AcademicDomain.MATHEMATICS, listOf("algebraic structure")),
        ),
        entry(
            "organization", "/ˌɔːr.ɡən.əˈzeɪ.ʃən/", null, listOf("organizations", "organize", "organized"),
            SenseSpec(PartOfSpeech.NOUN, "structured institution, company, or systematic arrangement", "kurum, kuruluş, organizasyon, düzenleme", AcademicDomain.ECONOMICS, listOf("institution", "enterprise", "body")),
        ),
        entry(
            "community", "/kəˈmjuː.nə.ti/", null, listOf("communities"),
            SenseSpec(PartOfSpeech.NOUN, "group of people sharing geography, interests, or discipline", "topluluk, camia, cemaat", AcademicDomain.GENERAL_ACADEMIC, listOf("society", "collective", "network")),
        ),
        entry(
            "important", "/ɪmˈpɔːr.tənt/", null, listOf("importance", "importantly"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "of great significance, consequence, or value", "önemli, mühim, kayda değer", AcademicDomain.GENERAL_ACADEMIC, listOf("significant", "crucial", "vital")),
        ),
        entry(
            "different", "/ˈdɪf.ər.ənt/", null, listOf("difference", "differ", "differently"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "not identical; distinct in nature, form, or quality", "farklı, değişik, ayrı", AcademicDomain.GENERAL_ACADEMIC, listOf("distinct", "diverse", "dissimilar")),
        ),
        entry(
            "similar", "/ˈsɪm.ɪ.lər/", null, listOf("similarity", "similarly"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "resembling without being identical", "benzer, aynı türden, andıran", AcademicDomain.GENERAL_ACADEMIC, listOf("alike", "comparable", "analogous")),
        ),
        entry(
            "common", "/ˈkɒm.ən/", null, listOf("commonly"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "frequently encountered, shared across members, or ordinary", "yaygın, ortak, sıradan", AcademicDomain.GENERAL_ACADEMIC, listOf("widespread", "shared", "frequent")),
        ),
        entry(
            "specific", "/spəˈsɪf.ɪk/", null, listOf("specifically", "specify", "specification"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "clearly defined, precise, or particular to one item", "belirli, özgül, spesifik, kesin", AcademicDomain.GENERAL_ACADEMIC, listOf("particular", "exact", "explicit")),
        ),
        entry(
            "general", "/ˈdʒen.ər.əl/", null, listOf("generally"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "widespread, overall, or concerning all cases rather than details", "genel, umumi, yaygın", AcademicDomain.GENERAL_ACADEMIC, listOf("broad", "universal", "overall")),
        ),
        entry(
            "clear", "/klɪər/", null, listOf("clearly", "clarity"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "easy to perceive, unambiguous, and transparent", "açık, net, berrak, anlaşılır", AcademicDomain.GENERAL_ACADEMIC, listOf("lucid", "explicit", "transparent")),
            SenseSpec(PartOfSpeech.VERB, "to remove obstructions or resolve doubt", "temizlemek, açıklığa kavuşturmak", AcademicDomain.GENERAL_ACADEMIC, listOf("clarify", "empty", "resolve")),
        ),
        entry(
            "simple", "/ˈsɪm.pəl/", null, listOf("simply", "simplicity", "simplify"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "uncomplicated, direct, and easy to understand", "basit, sade, yalın", AcademicDomain.GENERAL_ACADEMIC, listOf("plain", "straightforward", "elementary")),
        ),
        entry(
            "complex", "/ˈkɒm.pleks/", null, listOf("complexity"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "consisting of many intricately connected parts; not simple", "karmaşık, çok katmanlı, kompleks", AcademicDomain.GENERAL_ACADEMIC, listOf("intricate", "complicated", "multifaceted")),
        ),
        entry(
            "possible", "/ˈpɒs.ə.bəl/", null, listOf("possibly", "possibility"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "able to exist, occur, or be achieved", "mümkün, olası, olanaklı", AcademicDomain.GENERAL_ACADEMIC, listOf("feasible", "viable", "potential")),
        ),
        entry(
            "likely", "/ˈlaɪk.li/", null, listOf("likelihood"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "having a high probability of occurring or being true", "muhtemel, olası", AcademicDomain.GENERAL_ACADEMIC, listOf("probable", "expected", "plausible")),
        ),
        entry(
            "necessary", "/ˈnes.ə.ser.i/", null, listOf("necessarily", "necessity"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "essential and required for an outcome", "gerekli, zorunlu, şart", AcademicDomain.GENERAL_ACADEMIC, listOf("essential", "required", "mandatory")),
        ),
        entry(
            "real", "/rɪəl/", null, listOf("really", "reality", "realize"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "actually existing in fact rather than imagined", "gerçek, hakiki, reel", AcademicDomain.GENERAL_ACADEMIC, listOf("actual", "genuine", "tangible")),
        ),
        entry(
            "true", "/truː/", null, listOf("truly", "truth"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "in accordance with fact, reality, or logical validity", "doğru, gerçek, hakiki", AcademicDomain.GENERAL_ACADEMIC, listOf("accurate", "valid", "genuine")),
        ),
        entry(
            "new", "/njuː/", null, listOf("newer", "newest", "newly"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "recently made, discovered, or unfamiliar", "yeni, taze, güncel", AcademicDomain.GENERAL_ACADEMIC, listOf("novel", "recent", "fresh")),
        ),
        entry(
            "right", "/raɪt/", null, listOf("rights", "rightly"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "morally just, factually accurate, or opposite of left", "doğru, haklı; sağ", AcademicDomain.GENERAL_ACADEMIC, listOf("correct", "proper", "valid")),
            SenseSpec(PartOfSpeech.NOUN, "legal, moral, or institutional entitlement", "hak, yetki, imtiyaz", AcademicDomain.LAW, listOf("entitlement", "privilege", "claim")),
        ),
        entry(
            "good", "/ɡʊd/", null, listOf("better", "best"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "of high quality, beneficial, or valid", "iyi, kaliteli, yararlı", AcademicDomain.GENERAL_ACADEMIC, listOf("beneficial", "sound", "favorable")),
        ),
        entry(
            "great", "/ɡreɪt/", null, listOf("greater", "greatest", "greatly"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "of notable size, importance, or excellence", "büyük, harika, önemli", AcademicDomain.GENERAL_ACADEMIC, listOf("considerable", "major", "eminent")),
        ),
        entry(
            "high", "/haɪ/", null, listOf("higher", "highest", "highly"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "elevated in amount, quality, level, or rank", "yüksek, üst, fazla", AcademicDomain.GENERAL_ACADEMIC, listOf("elevated", "tall", "intense")),
        ),
        entry(
            "low", "/ləʊ/", null, listOf("lower", "lowest"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "small in degree, quantity, rank, or height", "düşük, alçak, az", AcademicDomain.GENERAL_ACADEMIC, listOf("minimal", "reduced", "modest")),
        ),
        entry(
            "large", "/lɑːrdʒ/", null, listOf("larger", "largest", "largely"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "of considerable size, extent, or capacity", "büyük, geniş, kapsamlı", AcademicDomain.GENERAL_ACADEMIC, listOf("substantial", "vast", "extensive")),
        ),
        entry(
            "small", "/smɔːl/", null, listOf("smaller", "smallest"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "limited in size, scale, amount, or importance", "küçük, az, sınırlı", AcademicDomain.GENERAL_ACADEMIC, listOf("minor", "compact", "modest")),
        ),
        entry(
            "early", "/ˈɜːr.li/", null, listOf("earlier", "earliest"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "occurring near the beginning of a time period or process", "erken, ilk, başlangıçtaki", AcademicDomain.GENERAL_ACADEMIC, listOf("initial", "preliminary", "prior")),
        ),
        entry(
            "late", "/leɪt/", null, listOf("later", "latest", "lately"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "occurring near the end or after expected time", "geç, sonraki, son", AcademicDomain.GENERAL_ACADEMIC, listOf("delayed", "recent", "subsequent")),
        ),
        entry(
            "modern", "/ˈmɒd.ərn/", null, listOf("modernize"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "relating to the present or contemporary era", "modern, çağdaş, güncel", AcademicDomain.GENERAL_ACADEMIC, listOf("contemporary", "current", "up-to-date")),
        ),
        entry(
            "however", "/haʊˈev.ər/", null, listOf(),
            SenseSpec(PartOfSpeech.ADVERB, "used to introduce a contrast with a preceding statement", "ancak, buna karşın, yine de, ne var ki", AcademicDomain.GENERAL_ACADEMIC, listOf("nevertheless", "nonetheless", "yet")),
        ),
        entry(
            "therefore", "/ˈðeər.fɔːr/", null, listOf(),
            SenseSpec(PartOfSpeech.ADVERB, "for that reason; consequently", "bu nedenle, dolayısıyla, bu yüzden", AcademicDomain.GENERAL_ACADEMIC, listOf("consequently", "thus", "hence")),
        ),
        entry(
            "although", "/ɔːlˈðəʊ/", null, listOf(),
            SenseSpec(PartOfSpeech.CONJUNCTION, "in spite of the fact that; even though", "...-e rağmen, gerçi, her ne kadar", AcademicDomain.GENERAL_ACADEMIC, listOf("though", "even though", "whereas")),
        ),
        entry(
            "because", "/bɪˈkɒz/", null, listOf(),
            SenseSpec(PartOfSpeech.CONJUNCTION, "for the reason that; since", "çünkü, ...-dığı için, dolayısıyla", AcademicDomain.GENERAL_ACADEMIC, listOf("since", "as", "given that")),
        ),
        entry(
            "through", "/θruː/", null, listOf(),
            SenseSpec(PartOfSpeech.PREPOSITION, "moving in one side and out the other, or by means of", "arasından, boyunca; aracılığıyla, vasıtasıyla", AcademicDomain.GENERAL_ACADEMIC, listOf("via", "by means of", "across")),
        ),
        entry(
            "across", "/əˈkrɒs/", null, listOf(),
            SenseSpec(PartOfSpeech.PREPOSITION, "extending from one side to another or throughout a domain", "karşısında, boyunca, genelinde", AcademicDomain.GENERAL_ACADEMIC, listOf("throughout", "over", "spanning")),
        ),
        entry(
            "within", "/wɪˈðɪn/", null, listOf(),
            SenseSpec(PartOfSpeech.PREPOSITION, "inside the boundaries, time limit, or scope of", "içinde, bünyesinde, dahilinde", AcademicDomain.GENERAL_ACADEMIC, listOf("inside", "under", "among")),
        ),
        entry(
            "despite", "/dɪˈspaɪt/", null, listOf(),
            SenseSpec(PartOfSpeech.PREPOSITION, "without being prevented by; in spite of", "...-e rağmen, karşın", AcademicDomain.GENERAL_ACADEMIC, listOf("in spite of", "notwithstanding")),
        ),
        entry(
            "essential", "/ɪˈsen.ʃəl/", null, listOf("essentially"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "absolutely necessary, core, or fundamental", "temel, vazgeçilmez, asli, elzem", AcademicDomain.GENERAL_ACADEMIC, listOf("indispensable", "vital", "fundamental")),
        ),
        entry(
            "critical", "/ˈkrɪt.ɪ.kəl/", null, listOf("critically", "critique"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "decisive, crucial, or expressing analytical judgment", "kritik, belirleyici; eleştirel", AcademicDomain.GENERAL_ACADEMIC, listOf("crucial", "decisive", "analytical")),
        ),
        entry(
            "relevant", "/ˈrel.ə.vənt/", null, listOf("relevance"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "closely connected or appropriate to the topic at hand", "ilgili, alakalı, konuya uygun", AcademicDomain.GENERAL_ACADEMIC, listOf("pertinent", "applicable", "germane")),
        ),
        entry(
            "primary", "/ˈpraɪ.mer.i/", null, listOf("primarily"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "of chief importance, earliest in order, or original", "birincil, temel, başlıca, ilk", AcademicDomain.GENERAL_ACADEMIC, listOf("main", "principal", "chief")),
        ),
        entry(
            "initial", "/ɪˈnɪʃ.əl/", null, listOf("initially", "initiate"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "existing or occurring at the start", "ilk, başlangıçtaki, öndeki", AcademicDomain.GENERAL_ACADEMIC, listOf("first", "opening", "preliminary")),
        ),
        entry(
            "final", "/ˈfaɪ.nəl/", null, listOf("finally"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "coming at the end of a sequence or conclusive", "son, nihai, kesin", AcademicDomain.GENERAL_ACADEMIC, listOf("ultimate", "conclusive", "last")),
        ),
        entry(
            "current", "/ˈkʌr.ənt/", null, listOf("currently"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "belonging to the present time; actively in use", "güncel, şimdiki, mevcut, geçerli", AcademicDomain.GENERAL_ACADEMIC, listOf("present", "ongoing", "contemporary")),
            SenseSpec(PartOfSpeech.NOUN, "continuous flow of electric charge, fluid, or opinion", "akım, akıntı", AcademicDomain.PHYSICS, listOf("flow", "stream", "flux")),
        ),
        entry(
            "recent", "/ˈriː.sənt/", null, listOf("recently"),
            SenseSpec(PartOfSpeech.ADJECTIVE, "having happened or begun only a short time ago", "yakın tarihli, son, yeni", AcademicDomain.GENERAL_ACADEMIC, listOf("fresh", "latest", "modern")),
        ),
        entry(
            "issue", "/ˈɪʃ.uː/", null, listOf("issues", "issued", "issuing"),
            SenseSpec(PartOfSpeech.NOUN, "important topic, unresolved problem, or published edition", "konu, mesele, sorun; sayı, basım", AcademicDomain.GENERAL_ACADEMIC, listOf("matter", "concern", "edition")),
            SenseSpec(PartOfSpeech.VERB, "to supply, distribute, or publish officially", "yayımlamak, çıkarmak, düzenlemek", AcademicDomain.LAW, listOf("publish", "release", "emit")),
        ),
        entry(
            "term", "/tɜːrm/", null, listOf("terms", "termed"),
            SenseSpec(PartOfSpeech.NOUN, "word with specialized meaning, fixed duration, or contractual condition", "terim, kavram; dönem; şart, koşul", AcademicDomain.GENERAL_ACADEMIC, listOf("concept", "period", "condition")),
        ),
        entry(
            "data", "/ˈdeɪ.tə/", null, listOf("datum"),
            SenseSpec(PartOfSpeech.NOUN, "facts, measurements, or digital records gathered for analysis", "veri, veriler, bilgi kayıtları", AcademicDomain.COMPUTER_SCIENCE, listOf("records", "measurements", "evidence")),
        ),
        entry(
            "information", "/ˌɪn.fərˈmeɪ.ʃən/", null, listOf(),
            SenseSpec(PartOfSpeech.NOUN, "structured facts or signals reducing uncertainty", "bilgi, enformasyon, veri", AcademicDomain.COMPUTER_SCIENCE, listOf("knowledge", "data", "intelligence")),
        ),
        entry(
            "review", "/rɪˈvjuː/", null, listOf("reviews", "reviewed", "reviewing"),
            SenseSpec(PartOfSpeech.NOUN, "critical evaluation, survey, or study repetition session", "inceleme, eleştiri, gözden geçirme; tekrar", AcademicDomain.GENERAL_ACADEMIC, listOf("evaluation", "survey", "assessment")),
            SenseSpec(PartOfSpeech.VERB, "to examine critically or revisit material", "gözden geçirmek, incelemek, tekrarlamak", AcademicDomain.GENERAL_ACADEMIC, listOf("examine", "assess", "revisit")),
        ),
        entry(
            "note", "/nəʊt/", null, listOf("notes", "noted", "noting"),
            SenseSpec(PartOfSpeech.NOUN, "brief written record, observation, or margin commentary", "not, kenar notu, gözlem", AcademicDomain.GENERAL_ACADEMIC, listOf("annotation", "remark", "memo")),
            SenseSpec(PartOfSpeech.VERB, "to observe carefully or record in writing", "not etmek, belirtmek, dikkat çekmek", AcademicDomain.GENERAL_ACADEMIC, listOf("observe", "remark", "record")),
        ),
        entry(
            "claim", "/kleɪm/", null, listOf("claims", "claimed", "claiming"),
            SenseSpec(PartOfSpeech.NOUN, "assertion presented as true or right demanded", "iddia, sav, hak talebi", AcademicDomain.GENERAL_ACADEMIC, listOf("assertion", "thesis", "demand")),
            SenseSpec(PartOfSpeech.VERB, "to assert without proof yet or formally demand", "iddia etmek, öne sürmek, talep etmek", AcademicDomain.GENERAL_ACADEMIC, listOf("assert", "contend", "state")),
        ),
        entry(
            "author", "/ˈɔː.θər/", null, listOf("authors", "authored"),
            SenseSpec(PartOfSpeech.NOUN, "creator of a written work, study, or software artifact", "yazar, müellif, oluşturucu", AcademicDomain.GENERAL_ACADEMIC, listOf("writer", "creator", "originator")),
        ),
        entry(
            "quote", "/kwəʊt/", null, listOf("quotes", "quoted", "quoting", "quotation"),
            SenseSpec(PartOfSpeech.VERB, "to repeat exact words from a source or give a price estimate", "alıntı yapmak, aktarmak; fiyat vermek", AcademicDomain.GENERAL_ACADEMIC, listOf("cite", "excerpt", "reference")),
            SenseSpec(PartOfSpeech.NOUN, "excerpt cited directly from text or speech", "alıntı, iktibas", AcademicDomain.GENERAL_ACADEMIC, listOf("citation", "excerpt")),
        ),
        entry(
            "cite", "/saɪt/", null, listOf("cites", "cited", "citing", "citation"),
            SenseSpec(PartOfSpeech.VERB, "to reference an authoritative source as evidence", "atıfta bulunmak, kaynak göstermek", AcademicDomain.GENERAL_ACADEMIC, listOf("reference", "quote", "invoke")),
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
            fun addDeDoubledOrBase(base: String) {
                if (base.length < 2) return
                add(base)
                add(base + "e")
                if (base.length >= 3 && base.last() == base[base.length - 2] && base.last().isLetter()) {
                    add(base.dropLast(1))
                }
            }
            if (word.endsWith("ies") && word.length > 4) add(word.dropLast(3) + "y")
            if (word.endsWith("ied") && word.length > 4) add(word.dropLast(3) + "y")
            if (word.endsWith("es") && word.length > 3) add(word.dropLast(2))
            if (word.endsWith("s") && word.length > 2 && !word.endsWith("ss")) add(word.dropLast(1))
            if (word.endsWith("ing") && word.length > 5) addDeDoubledOrBase(word.dropLast(3))
            if (word.endsWith("ed") && word.length > 4) addDeDoubledOrBase(word.dropLast(2))
            if (word.endsWith("ly") && word.length > 4) {
                val base = word.dropLast(2)
                if (base.endsWith("i") && base.length > 2) add(base.dropLast(1) + "y") else add(base)
            }
            if (word.endsWith("er") && word.length > 4) addDeDoubledOrBase(word.dropLast(2))
            if (word.endsWith("est") && word.length > 5) addDeDoubledOrBase(word.dropLast(3))
        }.distinct()
    }
}
