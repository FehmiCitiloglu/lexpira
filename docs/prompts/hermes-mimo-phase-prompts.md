# Lexpira · Samsung Galaxy Tab S10 Ultra İçin Phase-by-Phase Hermes & EVREN Geliştirme Rehberi

Bu doküman, **Lexpira** Android/Jetpack Compose PDF okuyucu ve akademik dil öğrenme uygulamasını **Samsung Galaxy Tab S10 Ultra (`SM-X920`)** üzerinde:
- **Samsung Notes** kalem & katman deneyimi,
- **Tureng + Akademik Sözlük** çok anlamlı hover, bağlamsal sıralama ve kelime kartı sistemi,
- **Medium / Foxit Reader** paragraf/kenar notları ve göz yormayan karanlık okuma modları,
- **Samsung Galaxy AI / Native Android** sistem entegrasyonu

vizyonuyla faz faz geliştirmek veya ileride yeni modüller eklemek üzere **Hermes Agent + Güncel EVREN Modelleri** iş akışına uygun, doğrudan kopyalayıp yapıştırılabilir mühendislik prompt'ları içerir.

> **Güncel EVREN Model Politikası (`mimo-v2.6-pro` Kaldırıldı)**: EVREN sağlayıcısı `mimo-v2.6-pro` modelini kaldırmıştır. Güncel canlı modeller:
> - **Hızlı Varsayılan / Yönlendirici**: `auto` (`chat`, `load: "bos"`) ve `qwen3-vl-30b` (`vision_chat`, `thinking: false`, `load: "hafif"`)
> - **Çok Dilli / Akademik Sohbet**: `gemma-4-31b` (`chat`, `262K` ctx), `qwen3.8-flash-next` (`chat`, `262K` ctx), `glm-5.3` (`chat`, `524K` ctx), `deepseek-v4.1-flash` (`chat`, `1M` ctx)
> - **Özel Endpoint Modelleri (Chat routing'e DAHİL ETME)**: `dots-ocr`, `deepseek-ocr-2` (`/v1/ocr`), `qwen3-embedding-8b` (`/v1/embeddings`), `qwen3-reranker-8b` (`/v1/rerank`), `qwen3-asr-1.7b` (`/v1/audio/transcriptions`), `voxcpm2` (`/v1/audio/speech`), `qwen3-guard-4b`, `laya`, `clef`.
> - **AI Güvenilirlik Kuralı**: Reasoning modelleri için satır içi çeviri/açıklama isteklerinde `thinking: false` gönder, zaman aşımını `>= 60_000 ms` ve `max_tokens >= 1024` tut, `<think>` blokları ve Markdown çitlerini temizleyen dayanıklı JSON ayrıştırma kullan, emekli edilmiş/meşgul modellerde `"auto"` yedeklemesi yap.

> **Önemli SDK Kuralı ([docs/research/galaxy-ai-public-api-matrix.md](../research/galaxy-ai-public-api-matrix.md) & [docs/research/spen-capabilities.md](../research/spen-capabilities.md))**:
> Galaxy AI / Samsung Notes için üçüncü parti uygulamalara açık özel bir SDK yoktur; tüm sistem entegrasyonu **resmi Android API'leri** (`ACTION_PROCESS_TEXT`, `ACTION_SEND`, `MotionEvent.TOOL_TYPE_STYLUS`, `TOOL_TYPE_ERASER`, `BUTTON_STYLUS_PRIMARY`, `ACTION_HOVER_*`, `androidx.ink`, `androidx.pdf`, Google ML Kit On-Device Translation/OCR) ile kurulmalıdır. Hidden/reflection tabanlı Samsung API çağrıları kesinlikle yasaktır.

---

## Yol Haritası Özeti (6 Faz)

| Faz | Odak | Temel Modüller / Dosyalar | Başlıca Çıktı |
| --- | --- | --- | --- |
| **Phase 1** | Kusursuz Touch, Scroll, Zoom & Viewport Senkronu | `ReaderScreen.kt`, `PdfReaderView.kt`, `TextAnnotationLayers.kt` | Parmakla 120Hz kaydırma, pinch-to-zoom, hover & ink viewport hizalaması |
| **Phase 2** | Samsung Notes Deneyimi: S Pen Stüdyo & Barrel Silgi | `InkOverlayView.kt`, `BrushPresets.kt`, `AnnotationToolbar.kt` | Kalıcı S Pen dock, 5 fırça, ıslak-kuru kalınlık eşitleme, S Pen yan tuş silgisi |
| **Phase 3** | Tureng + Akademik Hover & Bağlamsal Anlam Sıralama | `HoverWordPipeline.kt`, `BuiltInAcademicLexicon.kt`, `ContextualSenseRanker.kt` | Hover'da IPA + çoklu TR/EN anlam + eş anlamlı + bağlam cümlesi + 1 dokunuşta kart |
| **Phase 4** | Kelime Kartı, Aralıklı Tekrar & PDF Kaynağına Dönüş | `DictionarySheet.kt`, `DictionaryViewModel.kt`, `VocabularyScreen.kt` | Özel kart oluşturma, alternativeMeanings/synonyms görüntüleme, SM-2 tekrar |
| **Phase 5** | Foxit / Medium Paragraf Notları & Göz Dostu Dark Modlar | `ReadingAppearance.kt`, `ContextualAnnotationToolbar.kt`, `MarginNotesPanel.kt` | OLED Dark / Forest Night / Eye Care Green, 1-tap highlight/comment/margin note |
| **Phase 6** | Samsung Galaxy AI Native Interop & Tablet UX Cilası | `ReaderScreen.kt`, `ContextualAnnotationToolbar.kt`, `ReaderWorkspaceScreen.kt` | `ACTION_PROCESS_TEXT` (Galaxy AI/Çeviri), Sharesheet, Split-Screen S Pen hover |

---

## Hermes + EVREN İçin Global Sistem Bağlamı (Her Fazın Başına Ekleyin)

```text
Sen Samsung Galaxy Tab S10 Ultra (2960x1848 AMOLED, 120Hz, S Pen destekli) odaklı kıdemli Android / Jetpack Compose / Kotlin mühendisisin.
Proje kökü: Lexpira (Jetpack Compose, Hilt, Room, androidx.pdf 1.0, androidx.ink 1.0, ML Kit).
Kurallar:
1. Gizli/private Samsung API'leri veya reflection kullanma (docs/research/galaxy-ai-public-api-matrix.md ile uyumlu kal).
2. Mürekkep (Ink) katmanını asla PDF dosyasının kendisine gömme; sayfa koordinatlı ayrı katmanda sakla (export hariç).
3. Parmağın kaydırma/yakınlaştırma hakkını ASLA tam ekran Compose `Modifier.pointerInput` ile engelleme (`sharePointerInputWithSiblings = false` tuzağına düşme).
4. Room veritabanı şemasını (migration olmadan) kırma.
5. Her faz sonunda `./gradlew testDebugUnitTest :app:assembleDebug` çalıştır ve cihazda doğrula.
```

---

## Phase 1 Prompt — Kusursuz Parmak Kaydırma, Pinch-Zoom & Hover/Viewport Motoru

```text
AMAÇ: PDF okuyucuda parmakla kaydırma, fling, iki parmakla zoom (pinch-to-zoom), metin seçimi ve S Pen hover olaylarının eksiksiz çalışmasını sağla; highlight ve mürekkep katmanlarını canlı viewport ile kilitle.

GÖREVLER:
1. Hit-Test Engelini Kaldır:
   - `feature/annotate/src/main/java/com/lexpira/feature/annotate/text/TextAnnotationLayers.kt` içinde `CommentMarkerLayer`'daki tam ekran `Canvas(Modifier.fillMaxSize().pointerInput(...))` yapısını KALDIR. Bunun yerine yalnızca görünür not rozetlerinin (`24.dp` dairesel `Surface`) konumlandığı, arka planı pointer-geçirgen bir `Layout` kullan. Böylece rozet dışındaki tüm dokunuşlar `InkOverlayView` ve `PdfReaderView`'a aksın.
   - `feature/reader/src/main/java/com/lexpira/feature/reader/ReaderScreen.kt` içinde `Scaffold` üzerindeki tam ekran `.pointerInput(documentId)` dinleyicisini kaldır (`PdfReaderView.setOnTouchListener` zaten odak aktivasyonunu yapıyor).
2. Hover İletimini Düzelt (`AndroidView` / `PointerInteropFilter`):
   - `core/pdf/src/main/java/com/lexpira/core/pdf/PdfReaderView.kt` içinde `ACTION_HOVER_ENTER`, `ACTION_HOVER_MOVE` ve `ACTION_HOVER_EXIT` olaylarını hem `dispatchHoverEvent` hem de `dispatchGenericMotionEvent` içinden tekilleştirilmiş (`eventTime + actionMasked + x + y`) şekilde yakalayan `forwardHoverIfNeeded(event)` ve `handleExternalHoverEvent(event)` ekle.
   - `core/ink/src/main/java/com/lexpira/core/ink/InkOverlayView.kt` içinde `onHoverMotionEvent` callback'i tanımla; `dispatchHoverEvent`, `dispatchGenericMotionEvent` ve `onHoverEvent` içinden hover olaylarını tüketmeden (`return false`) okuyucuya aktar. `ACTION_SCROLL` olayını da tüketme ki fare/trackpad zoom/scroll çalışsın.
3. Canlı Viewport Senkronizasyonu:
   - `ReaderScreen.kt` içinde `PdfReaderView.onViewportChanged` tetiklendiğinde `viewportTick`'i artır ve `rememberUpdatedState` üzerinden güncel stroke listesinin `PdfViewInkBridge` matrislerini anında `inkOverlay?.submitStrokes(...)` ile güncelle.
   - `viewportTick: Int = 0` parametresini `HighlightCanvas` ve `CommentMarkerLayer` içine geçir ki highlight/not işaretçileri kaydırma sırasında kaymasın.

KABUL KRİTERLERİ:
- Tek parmakla dikey/yatay kaydırma ve fling pürüzsüz çalışır.
- İki parmakla yakınlaştırma/uzaklaştırma (pinch) tüm katmanları (PDF + highlight + ink + not rozetleri) eşzamanlı ölçekler.
- S Pen ekrana değmeden gezdirildiğinde `ACTION_HOVER_MOVE` olayları düşmez ve 300ms bekleme sonrası kelime adayı üretilir.
```

---

## Phase 2 Prompt — Samsung Notes S Pen Deneyimi, Islak/Kuru Eşitleme & Yan Tuş Silgisi

```text
AMAÇ: Tab S10 Ultra'da Samsung Notes hissi veren, her zaman erişilebilir bir S Pen çizim stüdyosu ve avuç içi reddi (palm rejection) kur.

GÖREVLER:
1. Akıllı Giriş Ayrımı & Barrel-Button Silgi (`InkOverlayView.kt`):
   - Varsayılan olarak `STYLUS` kalem çizerken `TOUCH` (parmak/avuç içi) PDF kaydırma/zoom/seçime aksın.
   - Opsiyonel `allowFingerDrawing: Boolean` bayrağı ekle: aktifken tek parmak çizim yapar, 2. parmak geldiğinde aktif parmak çizimini iptal edip (`cancelActiveWork()`) zoom/scroll'u `PdfView`'a bırakır.
   - `isEraserTip(event, pointerIndex)` metodunu hem `MotionEvent.TOOL_TYPE_ERASER` hem de S Pen yan düğmesi `(event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0` için true döndürecek şekilde genişlet. `READ` modunda bile yan düğme basılıyken var olan çizgilerin silinebilmesini sağla.
2. Islak (Wet) ve Kuru (Dry) Kalem Kalınlığı & Dark Mode Kontrastı:
   - `onPenDown` içinde `pageTransformsProvider(pageIndex)?.scaleX` değerini okuyup `InProgressStrokesView` fırçasının `thickness` değerini ekran piksel ölçeğine göre çarp. Ayrıca `darkAppearance == true` ve seçilen mürekkep çok koyu ise ıslak çizim rengini de `CompletedStrokesView` ile tutarlı olacak şekilde açığa çıkar.
3. Samsung Notes Tarzı Kalıcı S Pen Dock (`AnnotationToolbar.kt` & `ReaderScreen.kt`):
   - Araç çubuğunu 3 nokta menüsüne saklama! Study modunda alt kenarda yüzen tek satırlık yatay kaydırılabilir pill dock göster (`TopAppBar`'da tek dokunuşla aç/kapa ikonu bulundur).
   - Dock üzerinde şunlar tek dokunuşta olsun: `Select / Pan`, `Ballpoint`, `Fountain`, `Pencil`, `Marker`, `Highlighter`, `Eraser`, `Lasso`, hızlı renk noktaları (koyu arka plan uyumlu beyaz/altın dahil), `Undo`, `Redo`, `Finger: Scroll/Draw` chip'i, `Tip Size` (slider + hızlı 1.5/3/6/12pt butonları) ve `Export Vector/Appearance PDF`.

KABUL KRİTERLERİ:
- Çizim sırasında kalemi kaldırınca çizgi kalınlığı veya parlaklığı zıplamaz.
- S Pen yan düğmesine basılı tutarak çizgiler tek seferde silinebilir.
- Kalem seçiliyken parmakla sayfa kaydırılabilir (avuç içi yanlışlıkla çizgi atmaz).
```

---

## Phase 3 Prompt — Tureng + Akademik Çok Anlamlı Hover & Bağlamsal Akıllı Sıralama

```text
AMAÇ: Kalemi bir kelimenin üzerinde tutunca (hover) tek düz tanım göstermek yerine; kelimenin kökü, IPA okunuşu, bağlama göre sıralanmış birden fazla Türkçe/İngilizce anlamı, eş anlamlıları (synonyms), örnek cümlesi ve 1 dokunuşla kelime kartı ekleme sun.

GÖREVLER:
1. Gömülü Akademik & Çok Anlamlı Çekirdek Sözlük (`BuiltInAcademicLexicon.kt`):
   - `core/dictionary/src/main/java/com/lexpira/core/dictionary/provider/BuiltInAcademicLexicon.kt` oluştur ve çok anlamlı akademik/teknik/günlük kelimeler (`model`, `bank`, `abstract`, `argument`, `state`, `run`, `lemma`, `context`, `bias`, `weight`, `inference`, `marginal`, `orthogonal`, `stochastic`, `heuristic`, `ablation`, `tradeoff`, vb.) için çoklu TR/EN anlamlar, IPA, domain etiketleri, eş anlamlılar ve örnek cümleler tanımla.
   - `DefaultDictionaryRepository` constructor'ına varsayılanı boş olan `builtInProviders: List<DictionaryDataProvider> = emptyList()` parametresi ekle (`DictionaryModule` içinde `BuiltInAcademicLexicon.provider()` bağla, saf birim test sözleşmesini bozma).
2. Zengin Hover Önizleme & Bağlamsal Sıralama (`ReaderViewModel.kt`):
   - `HoverSenseItem` ve `HoverLexicalPreview` modellerini tanımla.
   - `hoverLexicalPreview(candidate)` içinde `ContextualSenseRanker.rank(lookup, sentence)` kullanarak bağlama en uygun anlamları (`★ Bağlam` etiketiyle) öne çıkar; `languagePreferences.mlKitEnabled` aktifse on-device ML Kit ile kelime ve bağlam cümlesi Türkçe çevirisini paralel ekle.
   - `quickSaveHoverWord(candidate, preview)` metoduyla kelimenin seçili anlamını, diğer anlamlarını (`alternativeMeanings`), eş anlamlılarını (`selectedSynonyms`), IPA bilgisini ve kaynak cümle anchor'ını tek dokunuşla `RoomVocabularyCaptureRepository` üzerinden kaydet.
3. Tureng + Akademik Hover Kartı (`ReaderScreen.kt`):
   - Study modunda kalem `WRITE` modundayken bile (çizim aktif değilken) S Pen hover kartının açılmasına izin ver.
   - Kartta en fazla 3–4 sıralı anlam (sözcük türü + alan etiketi + kalın Türkçe anlam + İngilizce akademik tanım + `≈ eş anlamlılar`), kaynak bağlam cümlesi, ve alt satırda `+ Kelime Kartı`, `AI Bağlam`, `Sözlük` aksiyonlarını göster.

KABUL KRİTERLERİ:
- Harici sözlük paketi yüklenmemiş olsa dahi akademik kelimelerde çoklu anlam, IPA, TR karşılık ve eş anlamlılar hover'da anında görünür.
- `"Central bank rates..."` ile `"river bank..."` cümlelerinde aynı kelimenin farklı anlamı `#1` sıraya yerleşir.
```

---

## Phase 4 Prompt — Tureng Tarzı Kelime Kartları, Özel Kart Ekleme & Aralıklı Tekrar

```text
AMAÇ: Kullanıcı herhangi bir kelimeyi (sözlük paketinde olmasa bile) bağlam cümlesi, kendi anlamı, diğer anlamları ve eş anlamlılarıyla kelime kartına dönüştürebilsin ve flashcard tekrar ekranında görebilsin.

GÖREVLER:
1. Özel Kelime Kartı Oluşturma (`DictionaryViewModel.kt` & `DictionarySheet.kt`):
   - `DictionaryViewModel.saveCustom(customMeaning, synonymsInput, alternativeMeaningsInput, sentenceTranslation)` metodunu ekle (`LexicalProvenance.UserAuthored` ile).
   - `DictionarySheet` içinde anlamları `rankedSenses` sırasına göre numaralandırıp Türkçe gloss'ları öne çıkar ve `+ Özel kelime kartı ekle (bağlam + eş anlamlı)` formunu ekle.
2. Zengin Kelime Kartı & Flashcard Görünümü (`VocabularyScreen.kt`):
   - Hem liste kartlarında hem de `ReviewCard` arka yüzünde (Reveal sonrası): `pronunciation?.ipa`, `lemma`, `contextualMeaning`, `alternativeMeanings` ("Diğer anlamlar"), `selectedSynonyms` ("Eş anlamlılar"), `sourceSentence` ("Bağlam"), `translatedSentence` ve `Open source passage` bağlantısını eksiksiz göster.

KABUL KRİTERLERİ:
- Sözlükten veya hover kartından kaydedilen her kelimenin diğer anlamları ve eş anlamlıları Vocabulary ve Review ekranında görünür; kaynağa dön butonuna basıldığında PDF doğrudan ilgili sayfa ve pasaja kayar.
```

---

## Phase 5 Prompt — Foxit / Medium Paragraf Notları & Göz Dostu Karanlık Okuma Modları

```text
AMAÇ: Uzun akademik okumalarda göz yorgunluğunu azaltan OLED Dark / Forest Night / Eye Care Green temaları ile Foxit/Medium tarzı pasaj notu ve kenar notu akışını tek dokunuşa indir.

GÖREVLER:
1. Göz Koruyucu & Karanlık Temalar (`ReadingAppearance.kt` & `PdfReaderView.kt`):
   - Mevcut 6 ön ayara (`Original`, `Ivory`, `Sepia`, `Ice Blue`, `Slate Dark`, `OLED Dark`) ek olarak `ID_FOREST_DARK` (`Forest Night`, koyu yeşil zemin üstüne yumuşak açık metin) ve `ID_SAGE_GREEN` (`Eye Care Green`, klasik yumuşak yeşil okuma kağıdı) ekle.
   - `PdfReaderView.setAppearance` içinde renk matrisini `pdfView` donanım katmanına uygularken dış `FrameLayout` arka plan rengini doğrudan hedef `pageTint` rengine ayarla; böylece sayfa dışındaki boşluklar siyah üstünde beyaz metin temasında tam siyah kalır.
   - `ReaderScreen` üst barına tek dokunuşlu `Dark / Theme` ve `Notes (sayı)` butonları ekle.
2. Medium & Foxit Paragraf Notu + Contextual Toolbar (`ContextualAnnotationToolbar.kt`):
   - Metin seçildiğinde açılan bağlamsal barda `Sözlük`, semantik highlight chipleri, `Alt Çizgi`, `Üstü Çiz`, `+ Not / Yorum`, `AI Bağlam` ve `Özet` aksiyonlarını tek satırda erişilebilir yap; taşan ikincil aksiyonlar menüde kalsın.

KABUL KRİTERLERİ:
- `OLED Dark` seçildiğinde sayfa siyah zemin üzerinde okunaklı açık metne döner, mürekkep kalemi karanlık zeminde görünür kalır.
- Paragrafa eklenen notlar hem sayfa içi rozetten hem `Notes` yan panelinden açılabilir.
```

---

## Phase 6 Prompt — Samsung Galaxy AI Native Interop & Tablet Verimlilik Cilası

```text
AMAÇ: Samsung'un kamuya açık Android sistem kanalları üzerinden Galaxy AI / Writing Assist / Interpreter / Samsung Notes ve on-device ML Kit yeteneklerini sorunsuz şekilde Lexpira deneyimine bağla.

GÖREVLER:
1. Resmi Android Text-Process & Share Akışı (`ContextualAnnotationToolbar.kt`):
   - Seçilen akademik pasaj veya paragraf üzerinde `Galaxy AI / Sistem` butonu koy: `Intent(Intent.ACTION_PROCESS_TEXT)` (`EXTRA_PROCESS_TEXT`, `EXTRA_PROCESS_TEXT_READONLY = true`) ile Sistem Chooser'ı tetikle. Samsung Tab S10 Ultra üzerinde One UI sisteminin sunduğu Galaxy AI / Çeviri / Sözlük eylemleri resmi API ile çalışır.
   - Ayrıca `Intent.ACTION_SEND` ile hızlı metin paylaşımı, mevcut `PdfShareService` ile de Samsung Notes'a anotasyonlu PDF aktarımı sun.
2. Çoklu Pencere & Split-Screen Testi:
   - `ReaderWorkspaceScreen` üzerinde yan yana iki PDF açılıyken (aynı makale + ek/ekler) aktif odak, bağımsız kalem/highlight/sözlük durumu ve keyboard shortcut (`Ctrl+Tab`, `Ctrl+F`, `Ctrl+Z`) geçişlerini test et.

SON DOĞRULAMA KOMUTU:
`./gradlew testDebugUnitTest :app:assembleDebug`
`adb install -r app/build/outputs/apk/debug/app-debug.apk`
```
