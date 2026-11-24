# Tomevo (Lexpira) — Kapsamlı Uygulama Planı (Implementation Plan)

- **Temel Sürüm / Referans Commit:** `627f4f0` (`main`, Room şema `v6`, 24 Gradle modülü, 706+ JVM testi)
- **Hedef Platform:** Android (`minSdk 28`, `targetSdk 36`, `compileSdk 37`), birincil odak **Samsung Galaxy Tab S10 Ultra (14.6", S Pen, DeX)**
- **Teknoloji Yığını:** Kotlin 2.4 · Jetpack Compose · Material 3 · Hilt · Room 2.8 · DataStore · WorkManager · AndroidX PDF `1.0.0-beta01` · Jetpack Ink `1.0.0` · Kotlinx Serialization · OkHttp 5

---

## 0. Değişmez Mimari İlkeler ve Kısıtlar

Tüm fazlar aşağıdaki bağlayıcı ilkelere tam uyumlu tasarlanmıştır:

1. **Çevrimdışı Öncelikli & Hesapsız:** Tüm temel okuma, not alma, çizim, PDF düzenleme, arama, sözlük ve FSRS-6 işlevleri internet veya kullanıcı hesabı olmadan eksiksiz çalışır.
2. **Çoklu Sağlayıcılı BYOK & Açık Onaylı AI:** Varsayılan sağlayıcı `NoAiProvider` (`"disabled"`) kalır; EVREN tek sağlayıcı değildir ve mevcut çoklu sağlayıcı mimarisi (OpenAI, Anthropic, Gemini, EVREN, Ollama/LM Studio, özel OpenAI-uyumlu, cihaz içi) korunur. Uzak AI veya web/bibliyografya sorguları yalnızca kullanıcı açık onayıyla, önizlenebilir sınırlı içerikle (seçili metin, kırpılmış küçük görsel veya yalnızca DOI/ID) çalışır. **Tam PDF dosyası asla sessizce uzak sunucuya yüklenmez.**
3. **Sıfır GPL/AGPL Bağımlılığı:** Eklenen tüm üçüncü parti kütüphaneler Apache-2.0 / MIT / BSD uyumlu olmalı ve `tools/release/check_release.sh` lisans kapısından 0 uyarı ile geçmelidir.
4. **Veri Mülkiyeti & Kayıpsız Migrasyon:** Room şeması `v6 → v7 → v8 → v9 → v10 → v11 → v12 → v13` zinciriyle geriye uyumlu yükseltilir (`exportSchema = true`, her adım için `MigrationTestHelper` testi zorunlu). Kaynak PDF baytları asla sessizce yerinde değiştirilmez; düzenlemeler tahribatsız çalışma revizyonu ve doğrulanmış aşamalı kayıt (`Save As` / kopya dışa aktarma) üzerinden yürür.
5. **AndroidX PDF (`1.0.0-beta01`) Sınırlarına Sadakat & Ayrı Düzenleme Motoru:**
   - Doğrulanmış okuma API'leri: `PdfView.pagesPerRow` (1–2), `PdfDocument.getPageLinks()` (`PdfPageGotoLinkContent`, `PdfPageLinkContent`), `PdfView.LinkClickListener`, `PdfView.setOcrProvider(...)`, `HighlightAnnotation`, `StampAnnotation`, `PathPdfObject`, `ImagePdfObject`.
   - Eksik okuma API'leri: PDF `/Info`, `/Metadata` (XMP), `/Outlines` (TOC) ve per-page rotation API'si bulunmadığından TOC/metadata için hafif saf-Kotlin PDF katalog/outline okuyucu yazılır; Faz 7'de gerçek PDF mutasyonları için `DocumentEngine`'den ayrık bir `PdfEditEngine` katmanı (Apache-2.0/MIT uyumlu adaylar: `PDFBox-Android`, `qpdf`) değerlendirilip doğrulanır.
6. **Kanıta Dayalı Doğrulama:** Fiziksel S Pen/DeX/AICore doğrulaması cihaz bağlı olmadan "doğrulandı" olarak işaretlenmez; sahte benchmark, sahte redaksiyon (siyah kutu) veya sahte metin düzenleme (beyaz dikdörtgen) yapılmaz; JVM/Robolectric/Compose testleri ile fiziksel cihaz kabul maddeleri ayrı takip edilir.

---

## 1. Modül ve Veritabanı Evrim Haritası

### 1.1 Yeni veya Genişletilecek Modüller

Mevcut 24 modül yapısı temel alınır; gereksiz modül enflasyonundan kaçınılarak yeni yetenekler temiz katman sınırlarına yerleştirilir (yalnızca Faz 7'de izole PDF mutasyon motoru gerekirse `:core:pdf-edit` ve Faz 10'da Android Macrobenchmark/Baseline Profiles için `:benchmark` / `:baselineprofile` modülleri eklenir):

| Modül | Yeni Sorumluluklar |
|---|---|
| `:core:common` | `AppStrings` öğrenme/akademik lokalizasyon anahtarları, `AppThemeMode`, `SPenButtonAction`, `ReaderLayoutMode`, genişletilmiş `UserPreferences`, birleşik yedekleme sözleşmeleri |
| `:core:database` | Room `v7` → `v13` migrasyonları, yeni entity & DAO'lar (`document_bookmarks`, `document_metadata`, `library_shelves`, `synthesis_matrices`, `figure_excerpts`, `learning_note_tags`, `incremental_reading_items`, `document_revisions`, `document_page_identities`, `pdf_edit_sessions`, `imported_pdf_annotations`, `ocr_page_cache`, `pdf_page_fts`, `research_chunks`, `embedding_profiles`, `chunk_embeddings`, `ai_provider_connections`, `ai_task_routes`, `research_concepts`, `sync_changelog`) |
| `:core:document` | Genişletilmiş `DocumentEngine`/`DocumentSession` (`pageLinks`, `pageBitmap`), `PdfOutlineItem`, `DocumentBookmark`, `BibliographicMetadata`, `LibraryShelf`, `ReadingStatus`, `DocumentRevision`, `DocumentPageIdentity`, `DocumentRepository` genişletmeleri |
| `:core:pdf` *(ve gerekirse `:core:pdf-edit`)* | Saf-Kotlin `PdfCatalogParser` (`/Info`, XMP, `/Outlines`), `PdfLinkBridge`, `PdfThumbnailGenerator`, `ConsentGatedPdfOcrProvider`, `LuminanceAwareThemeProcessor` düzeltmesi, `UnifiedPdfExportService`, `PdfFullTextExtractor`, ayrık `PdfEditEngine` / `PdfEditSession` / `PdfAnnotationCodec` / `PdfFormEditor` / `PdfOcrLayerWriter` / `PdfValidationService` / `PdfSignatureInspector` |
| `:core:ink` | `ShapeSnapRecognizer` (Hold-to-Snap), `PartialStrokeEraser`, `InkClipboard`, `ExtendedMarginGeometry`, kement boyutlandırma/döndürme dönüşümleri, S Pen düşük gecikme/profilleme optimizasyonları |
| `:core:input` | `SPenButtonAction` yönlendirmesi, `HoverButtonScrollController` (hover yan tuşu ile sayfa kaydırma), `PointerIcon` çözümleyici, opsiyonel `SpenAirActionBridge`, `EDIT`/`PAGES` modları için resmi jest durum makinesi |
| `:core:annotation` | Bağımsız sentez notu desteği, `CitationStyle` (APA/IEEE/MLA/Chicago/Harvard/Vancouver/BibTeX/RIS/Obsidian), `SynthesisMatrixRepository`, `FigureExcerptRepository`, `KnowledgeGraphBuilder`, `UnifiedTagBridge`, kararlı sayfa kimliğiyle çapa yeniden eşleme (`AnchorRemapper`), `RelatedNotesEngine` |
| `:core:dictionary` | Çok dilli `PackCapability` genellemesi, opsiyonel Latin-dışı ML Kit OCR modülleri, belge düzeyi toplu OCR akışı, `LocalSpeech` → `PronunciationService` birleştirmesi, `LocalSummaryService` durum ön kontrolü + indirme ilerlemesi |
| `:core:learning` | Non-lexical `LearningNoteKind` (kavram/formül/pasaj/image-occlusion), `ImageOcclusionMask`, cihaz içi `Fsrs6ParameterOptimizer`, `WorkloadSimulator`, `IncrementalReadingRepository`, `ApkgCodec` (`.apkg`), birleşik etiket köprüsü |
| `:core:ai:api` / `:core:ai:domain` / `:core:ai:provider-*` | Çoklu sağlayıcı bağlantıları (`ProviderDefinition`/`ProviderConnection`), yetenek arayüzleri (`TextGeneration/Embedding/Reranking/Vision/Streaming`), protokol adaptörleri (OpenAI, Anthropic, Gemini, EVREN, Ollama/LM Studio LAN), görev bazlı yönlendirme & gizlilik-farkındalıklı fallback, `VisionAcademicService`, `SocraticReadingService`, Hibrit RAG (anlamsal parçalama, `EmbeddingProfile`, `VectorIndex`, BM25+Dense RRF, reranking), kaynak doğrulamalı `AcademicCitationEngine`, `DocumentComparisonEngine`, prompt-injection savunması & kullanım gözlemlenebilirliği |
| `:feature:reader` | `SearchPanel`, `DocumentInspectorDrawer`, `CitationPeekCard`, `ReadAloudController`, `ReadingRulerOverlay`, `ExtendedMarginOverlay`, `ReaderWorkspaceScreen` 2.0, 4-modlu belge alanı (`READ | ANNOTATE | EDIT | PAGES`), `PageOrganizerScreen`, PDF Merge/Split, FreeText/Form/Nesne editörü, yan panelde kaynak bağlantılı `AskPdfPanel` |
| `:feature:library` | Kapak önizlemeli kart/tablo, `LibraryShelves`, `BibliographicMetadataDialog`, `ReadingAnalyticsBanner` + Odak Zamanlayıcı, Çapraz-PDF FTS ve Hibrit Semantik Arama |
| `:feature:annotate` | Gerçek etiket seçici, `MARGIN_NOTE` oluşturma, `HighlightRegionBuilder` ve `MarginNoteLayoutEngine` tam bağlantısı, yetim çapa onarımı, Şekil/Silgi/Kement araçları, standart PDF anotasyon içe/dışa aktarım uyumluluk uyarıları |
| `:feature:research` | `SynthesisMatrixScreen`, `KnowledgeGraphScreen`, `AcademicTemplatePicker`, zengin `MarkdownMathEditor`, `AnnotationRelation` UI, tam `restoreFromJson`, Çoklu Belge Karşılaştırma & Araştırma Defteri AI zekâsı (`ResearchConcept` katmanı) |
| `:feature:learning` | Tam `AppStrings` lokalizasyonu, `ImageOcclusionEditorScreen`, `ManualCardCreatorScreen`, `FsrsOptimizerScreen`, `IncrementalReadingTab`, okuyucu/araştırma tek-tık kart oluşturma |
| `:feature:settings` / `:feature:ai-settings` | Uygulama teması, S Pen ayarları, TTS ses/hız seçici, `domainHint`, çoklu AI bağlantı/görev yönlendirme/fallback/LAN tanı/kullanım ekranları, Birleşik `.tomevo-backup` + BYOS senkronizasyon, AI üretimi içerik bildirim akışı |
| `:benchmark` / `:baselineprofile` *(Faz 10)* | Jetpack Macrobenchmark, Baseline Profiles, büyük PDF ve S Pen performans ölçüm senaryoları |

### 1.2 Room Şema Evrim Planı (`v6 → v13`)

| Versiyon | Hedef Faz | Şema Değişiklikleri | Migrasyon Garantisi |
|---|---|---|---|
| **v7** | Faz 1 + Faz 2 | `ai_response_cache` yeniden oluşturma (unique `(requestHash, documentId)` + `documentId` indeks), `document_bookmarks`, `document_toc_cache`, `reading_sessions` | Mevcut `v1..v6` verisi sıfır kayıpla taşınır; `Migration6To7Test` |
| **v8** | Faz 3 | `document_metadata` (DOI, arXiv, ISBN, authorsJson, year, venue, citekey, abstract, readingStatus, pinned, domainHint), `library_shelves`, `shelf_documents` | `documents` satırlarına varsayılan `readingStatus = READING/UNREAD` atanır; `Migration7To8Test` |
| **v9** | Faz 4 | `annotations` tablosunda `documentId` nullable yapılması (tablo yeniden oluşturma ile FK korunarak), `figure_excerpts`, `synthesis_matrices`, `matrix_columns`, `matrix_cells` | Tüm mevcut `annotations`, `text_anchors`, `comment_threads`, `annotation_tags`, `collection_items` korunur; `Migration8To9Test` |
| **v10** | Faz 6 | `learning_notes` yeni sütunlar (`noteKind`, `promptFront`, `answerBack`, `formulaLatex`, `imageExcerptId`, `occlusionMasksJson`, `sourceAnnotationId`), `learning_note_tags` (FK → `learning_notes` + `tags`), `incremental_reading_items` | Mevcut `learning_notes.tagsJson` verisi `tags` + `learning_note_tags` içine kayıpsız aktarılır; `Migration9To10Test` |
| **v11** | Faz 7 | `document_revisions`, `document_page_identities` (`stablePageId`, `currentPageIndex`, `sourcePageId`, `pageFingerprint`), `pdf_edit_sessions`, `pdf_pending_operations`, `imported_pdf_annotations`, `ocr_page_cache` | Mevcut belgeler için başlangıç `ORIGINAL` revizyonu ve kararlı sayfa kimlikleri kayıpsız üretilir; `Migration10To11Test` |
| **v12** | Faz 8 | `pdf_page_fts` (`@Fts4`), `pdf_index_status`, `ai_provider_connections`, `ai_task_routes`, `research_chunks`, `research_chunks_fts` (`@Fts4`), `embedding_profiles`, `chunk_embeddings`, `note_embeddings`, `research_concepts`, `concept_occurrences`, `ai_usage_metrics` | Mevcut AI ayarları ve kullanıcı verisi korunur; indeksler boş başlar ve profil/boyut izolasyonu zorunludur; `Migration11To12Test` |
| **v13** | Faz 9 | `sync_changelog`, `sync_peer_state` | BYOS senkronizasyon tabloları temiz eklenir; `Migration12To13Test` ve tam `v1 → v13` zincir testi |

---

## 2. Faz Bazlı Mimari Detaylar

### Faz 1 — Çekirdek Stabilizasyon, Gizli Hazinelerin Açılması, Lokalizasyon & Gizlilik Uyumu

**Amaç:** Yeni büyük özelliklere geçmeden önce kodda hâlihazırda var olan ama UI'a bağlanmamış altyapıları görünür kılmak, kullanıcı deneyimini kıran somut hataları gidermek ve gizlilik sözleşmesi ile kod davranışını %100 eşitlemek.

#### 1.1 Okuyucu İçi Arama Tamiri
- **Model değişikliği:** `core/document/src/main/java/com/lexpira/core/document/DocumentEngine.kt` içinde `SearchHit` veri sınıfına `val bounds: List<PageRect> = emptyList()` alanı eklenir.
- **Motor:** `core/pdf/src/main/java/com/lexpira/core/pdf/AndroidxPdfEngine.kt` içinde `searchDocument` çıktısındaki `PageMatchBounds.bounds` değerleri `PageRect` listesine dönüştürülerek saklanır.
- **ViewModel:** `feature/reader/src/main/java/com/lexpira/feature/reader/ReaderViewModel.kt` içinde:
  - `searchJob: Job?` ile önceki arama iptali + `250ms` debounce.
  - `StateFlow<SearchUiState>` (`query`, `hits: List<SearchHit>`, `activeHitIndex: Int`, `isSearching: Boolean`).
  - `nextSearchHit()`, `previousSearchHit()`, `selectSearchHit(index)` — aktif eşleşmenin sayfasına ve dikey konumuna kaydırır.
- **UI:** `feature/reader/src/main/java/com/lexpira/feature/reader/ReaderScreen.kt` içinde:
  - `viewModel.searchResultCount.value` doğrudan okuma hatası kaldırılıp `collectAsState()` kullanılır.
  - `SearchPanel`'e `activeIndex / total`, Önceki (`↑`), Sonraki (`↓`) butonları ve açılabilir bağlam önizleme listesi eklenir.
  - `HighlightCanvas` veya ayrı `SearchMatchOverlay` aktif eşleşmeyi belirgin turuncu, diğer eşleşmeleri yarı saydam sarı kutu olarak `PdfReaderView.pdfToView` ile çizer.

#### 1.2 Kütüphane, Okuyucu & PDF Export Hata Düzeltmeleri
- `core/database/src/main/java/com/lexpira/core/database/dao/DocumentDao.kt` ve `core/document/src/main/java/com/lexpira/core/document/DefaultDocumentRepository.kt`:
  - `LibrarySort.PROGRESS_DESC` için SQL sıralama (`CASE WHEN pageCount > 0 THEN (COALESCE(p.pageIndex, 0) + COALESCE(p.pageOffsetFraction, 0.0)) / pageCount ELSE 0.0 END DESC`).
  - `search(query, sort)` sorgusu `LEFT JOIN reading_positions` ile pozisyon bilgisini korur ve aktif sıralamayı uygular.
  - SHA-256 `contentHash` / `sourceUri` eşleşmesiyle aynı PDF tekrar eklendiğinde kopya kayıt yerine mevcut belgeyi açma veya kullanıcıya "Zaten kütüphanede" uyarısı verme.
- `feature/library/src/main/java/com/lexpira/feature/library/LibraryScreen.kt`:
  - Belge silmede onay `AlertDialog` (kaç not/mürekkep silineceği bilgisiyle; FSRS kartlarının korunacağı notuyla).
  - `ActivityResultContracts.OpenMultipleDocuments()` ile çoklu PDF içe aktarma (birden fazla dosya seçildiğinde kütüphanede kalıp özet snackbar gösterir).
- `app/src/main/AndroidManifest.xml` & `app/src/main/java/com/lexpira/MainActivity.kt`:
  - `Intent.ACTION_SEND` (`application/pdf`) intent-filter eklenir.
  - `handleViewIntent` `prefs.copyImportedDocuments` tercihine uyar ve hataları kullanıcıya snackbar/dialog ile gösterir.
- `feature/reader/src/main/java/com/lexpira/feature/reader/ReaderViewModel.kt` & `ReaderScreen.kt`:
  - Açılışta `position.pageOffsetFraction` değeri `scrollToPassage(pageIndex, 0f, pageHeight * fraction)` ile geri yüklenir.
  - `PasswordPrompt` `PasswordVisualTransformation()` + göster/gizle ikonu + `KeyboardType.Password` kullanır.
  - Global görünüm tercihleri `preferencesStore.preferences` akışından reaktif dinlenir; `AppearancePicker`'a "Genel varsayılana sıfırla" (`setAppearanceOverride(id, null)`) eklenir.
- `core/pdf/src/main/java/com/lexpira/core/pdf/TextMarkPdfExportService.kt` & `AnnotationExportService.kt`:
  - `TextMarkPdfExportService` `handle.close()` çağrısı `try / finally` bloğuna alınır.
  - Her iki servis isteğe bağlı `password: String?` parametresi alarak şifreli PDF'lerin işaretli dışa aktarımını destekler.
- `feature/settings/src/main/java/com/lexpira/feature/settings/SettingsScreen.kt`:
  - `onOpenAbout` butonu doğru "Hakkında & Gizlilik" bölümüne taşınır; `.selectableGroup()` yalnızca radyo listesine daraltılır.

#### 1.3 Kodda Hazır Ama UI'a Bağlanmamış Altyapıları Açmak
- **Çakışan Vurgular (`HighlightRegionBuilder`):** `feature/annotate/src/main/java/com/lexpira/feature/annotate/text/TextAnnotationLayers.kt` içinde `HighlightCanvas` ham dörtgenler yerine `HighlightRegionBuilder.mergeQuads` + `resolveOverlaps` çıktısını çizer; `HighlightSemantic.CUSTOM` ve özel alt-çizgi/üstü-çizili rengi `ContextualAnnotationToolbar` + `MarkInspectorCard`'da açılır.
- **Gerçek Kenar Notu (`MARGIN_NOTE`) & Etiketleme:**
  - `ReaderScreen.kt` içinde `ContextualAnnotationToolbar.onMarginNote` `textAnnotationViewModel.marginNoteSelection(...)` çağrısına bağlanır.
  - `ContextualAnnotationToolbar.onAddTag` yorum penceresi yerine hafif `QuickTagPickerSheet` açarak `attachTag`/`detachTag`/`createTag` kullanır.
  - `feature/annotate/src/main/java/com/lexpira/feature/annotate/text/MarginNotesPanel.kt` `MarginNoteLayoutEngine.layout(...)` tarafından hesaplanan `placement.top` ve `isVirtual` değerlerini kullanarak kartları görünür PDF çapasının hizasında konumlandırır (görünmeyen sayfalarda `Float.NaN` koruması ile liste moduna temiz düşüş).
  - Dokunmatik Metin İşareti Geri Al / Yinele butonları (Study üst barında veya bağlam çubuğunda).
- **Yetim Çapa Onarımı (`ReanchorService`):**
  - `core/annotation/src/main/java/com/lexpira/core/annotation/di/AnnotationModule.kt` içinde `DefaultAnchorHistoryRepository` bağlanır.
  - Belge açıldığında `AnchorResolver` ile çözümlenemeyen (`ORPHANED`/`AMBIGUOUS`) anotasyonlar için `MarginNotesPanel` ve `ResearchNotebookScreen`'de "Yeniden Bağla" aksiyonu `textAnnotationViewModel.reanchorToCurrentSelection()` ile bağlanır.
- **Kement Boyutlandırma:** `core/ink/src/main/java/com/lexpira/core/ink/InkOverlayView.kt` içindeki 4 köşe tutamacına dokunma algılama ve `onSelectionResized` → `AnnotationViewModel.resizeSelection(...)` bağlantısı eklenir.
- **Araştırma Defteri Tamir & UI Tamamlama:**
  - `feature/research/src/main/java/com/lexpira/feature/research/ResearchNotebookViewModel.kt`: `restoreFromJson` tüm `tagAssignments`, `collectionMemberships`, `commentThreads`, `comments` ve `categories` verilerini orijinal ID'leriyle atomik transaction içinde geri yükler; `ExportCoreAdapter` kategorileri ve gerçek `documentRevision` bilgisini dahil eder; `assembleBundle` isteğe bağlı metin vurgularını (highlights) da dışa aktarabilir.
  - `core/annotation/src/main/java/com/lexpira/core/annotation/repository/impl/DefaultCommentThreadRepository.kt`: `ResearchIndexer` enjekte edilerek yorum yanıtları ve düzenlemeleri `research_fts`'ye anlık indekslenir; `SearchResult` içine not başlığı eklenir.
  - `feature/research/src/main/java/com/lexpira/feature/research/ResearchNotebookScreen.kt`: `FilterSheet` belge listesini tüm kütüphaneden, tarih filtresini kalıcı enum (`DatePreset`) durumundan okur; `TagsCollectionsPanel`, `NoteCategory` CRUD ve `AnnotationRelation` temel ekle/görüntüle bölümü `NoteDetailCard`'a bağlanır (`ResearchModels.kt:72` `allowsCycles` tutarsızlığı belgeyle hizalanır).

#### 1.4 Öğrenme Stüdyosu (`:feature:learning` & `:core:learning`) Düzeltme & Lokalizasyon
- `core/common/src/main/java/com/lexpira/core/common/i18n/AppStrings.kt`, `StringsEn.kt`, `StringsTr.kt`: Yeni `LearningStrings` yapısı eklenir; `VocabularyStudioScreen`, `StudySessionScreen`, `CardEditorScreen`, `LearningSettingsAndExportScreen`, `StudyHandwritingPad` ve `LearningFormatters` içindeki tüm sabit İngilizce metinler `LocalAppStrings.current.learning` üzerinden okunur.
- `feature/learning/src/main/java/com/lexpira/feature/learning/StudySessionViewModel.kt`: `revealAnswer()` içindeki yazılı cevap değerlendirmesi `details.note.sourceLanguage` ve yalnızca kaynak dil alternatifleri ile yapılır.
- `feature/learning/src/main/java/com/lexpira/feature/learning/ui/StudySessionScreen.kt`: Yazılı cevap `OutlinedTextField` odaklıyken (`isAnswerFieldFocused`) `onPreviewKeyEvent` tek harfli kısayolları (`Space`, `R`, `H`, `F`, `U`, `/`) yakalamaz (`Enter` cevap gönderir).
- `core/learning/src/main/java/com/lexpira/core/learning/review/LearningSessionManager.kt`: Günlük `newCardsPerDay` limiti aynı `studyDay` içindeki önceki oturumlarda görülen yeni kartları düşer; `completedToday` deste bazlı hesaplanır; `OVERDUE_FIRST` gerçek gecikme oranı (`elapsed / scheduled`) ile sıralanır.
- `core/learning/src/main/java/com/lexpira/core/learning/domain/RoomLearningRepositories.kt`: `convertCaptureToNoteAndCards` bağlı `text_anchors.extractionMethod` değerini (`OCR_TEXT` dahil) ve `partOfSpeech` bilgisini korur.
- `feature/learning/src/main/java/com/lexpira/feature/learning/ui/VocabularyStudioScreen.kt`, `CardEditorScreen.kt`, `LearningSettingsAndExportScreen.kt`:
  - `MyVocabularyTab`'da eksik 4 filtre (Belge, Dil Çifti, Akademik Alan, Etiket) çipleri bağlanır.
  - `CardEditorScreen`'de `PartOfSpeech` seçici, eksik 3 `AiCardAssistTask` (`CLOZE_SUGGESTION`, `PLAUSIBLE_DISTRACTORS`, `PROPOSE_CARDS_FROM_NOTE`) ve `SIMPLIFY_EXPLANATION`/`MEANING_DIFFERENCE` kaydetme desteği açılır.
  - `DecksTab`'da arşivleme + alan etiketi; `InsightsTab`'da `frequentLapseCards` ve `practiceAttemptsByMode`; Ayarlarda sessiz saatler, hatırlatma sıklığı, TTS ses/hız seçici ve `REPLACE_ALL` geri yükleme seçeneği açılır.
- `core/learning/src/main/java/com/lexpira/core/learning/reminders/StudyReminderWorker.kt`: `@HiltWorker` ile singleton `LexpiraDatabase` enjekte edilir, bildirime tıklama `Routes.VOCABULARY` deep-link'ine gider.
- `feature/dictionary/src/main/java/com/lexpira/feature/dictionary/VocabularyScreen.kt`: Eski Faz 4 SM-2 kart tekrar arayüzü kaldırılıp "Öğrenme Stüdyosunda Çalış" yönlendirmesi konulur (veri silinmez, migrasyon korunur).

#### 1.5 Gizlilik & AI Sözleşmesi Uyumlaştırması
- **Room v7 parçası (veya Faz 1 sonu v7):** `AiCacheEntity` (`ai_response_cache`) üzerinde `UNIQUE(requestHash, documentId)` ve `DefaultDocumentRepository.delete()` içinde `aiResponseCache.clearForDocument(documentId)` çağrısı.
- `feature/ai-settings/src/main/java/com/lexpira/feature/aisettings/AiSettingsViewModel.kt`: API anahtarı kaydederken veya sağlayıcı eklerken `rememberConsent = true` / `sendSelectedTextOnly = false` sessizce değiştirilmez; açık kullanıcı toggle'ına bırakılır.
- `feature/dictionary/src/main/java/com/lexpira/feature/dictionary/DictionaryLanguageActions.kt` & `TranslationViewModel.kt`: Onay diyaloğunda `rememberConsentChecked` varsayılan `false` yapılır; inline ML Kit etkinleştirmeleri (`TranslationViewModel`, `HoverTranslationOrchestrator`, `RegionOcrSheet`) standart Google ML Kit teşhis bilgilendirme diyaloğundan geçer.
- `feature/reader/src/main/java/com/lexpira/feature/reader/ReaderViewModel.kt` & `core/ai/domain/src/main/java/com/lexpira/core/ai/domain/ExplainWordService.kt`: `prefs.contextLengthChars` sınırı (`maxOf(..., 1500)` zorlaması kaldırılarak) gerçekten uygulanır; `ExplainWordService` `prefs.effectiveModelIdFor(provider.providerId)` kullanır.
- `app/src/main/assets/legal/privacy.txt`, `docs/security/ai-data-privacy.md`, `StringsEn.kt`, `StringsTr.kt`: `HttpWebLexicalLookupClient` (Wiktionary / Free Dictionary / Wikipedia) şeffafça belgelenir; `hoverPreviewSubtitle` metni bulut AI aktifken ağ isteği olabileceğini dürüstçe belirtir; `AiSettingsScreen.kt:1087` `strings.language` kullanır.

---

### Faz 2 — Okuyucu Gezinme, Düzen Modları, Görsel-Korumalı Görünüm & Çevrimdışı Sesli Okuma

**Amaç:** Günlük PDF okuma deneyimini masaüstü/iPad kalitesine çıkarmak ve temel eksik gezinme araçlarını (TOC, yer imi, thumbnail, iç linkler, çift sayfa, sesli okuma) sağlam bir altyapıyla eklemek.

#### 2.1 Veritabanı Şeması (Room `v6 → v7`)
Yeni tablolar (`core/database/src/main/java/com/lexpira/core/database/entity/ReaderNavEntities.kt`):
- `document_bookmarks`: `bookmarkId (PK)`, `documentId (FK CASCADE)`, `pageIndex`, `pageOffsetFraction`, `label`, `colorArgb`, `createdAt`, `updatedAt`.
- `document_toc_cache`: `documentId (PK, FK CASCADE)`, `contentHash`, `source` (`PDF_OUTLINE | HEURISTIC`), `entriesJson` (hiyerarşik `List<TocEntry>`), `extractedAt`.
- `reading_sessions`: `sessionId (PK)`, `documentId (FK CASCADE)`, `startedAt`, `endedAt`, `durationMs`, `pagesRead`, `startPage`, `endPage` (Faz 3 analitik altyapısı için şimdiden hafif kayıt).
- `ai_response_cache` yeniden yapılandırma: `UNIQUE(requestHash, documentId)`.

#### 2.2 PDF Katalog / Outline Okuyucu & Belge İnceleme Çekmecesi
- **Saf-Kotlin PDF Outline Parser (`core/pdf/src/main/java/com/lexpira/core/pdf/PdfCatalogParser.kt`):**
  - Harici GPL kütüphane olmadan PDF trailer → `/Root` → `/Outlines` ağacını ve `/Info` + XMP akışını salt-okunur okur (sıkıştırılmış FlateDecode nesne akışları için standart `java.util.zip.Inflater` kullanır; şifreli/bozuk akışlarda güvenle `emptyList()` döner).
  - PDF içinde `/Outlines` yoksa arka planda sayfa metinlerinden numaralı bölüm başlıklarını (`1. Introduction`, `2.1 Methods`, `References` vb.) çıkaran `HeuristicTocExtractor` yedek olarak çalışır ve `source = HEURISTIC` olarak etiketlenir.
- **Birleşik İnceleme Çekmecesi (`feature/reader/src/main/java/com/lexpira/feature/reader/DocumentInspectorDrawer.kt`):**
  - 4 sekmeli yan çekmece (geniş ekranda sabitlenebilir 340dp yan panel, dar ekranda modal drawer):
    1. **İçindekiler (TOC):** Katlanabilir başlık ağacı, aktif bölüm vurgusu.
    2. **Sayfalar (Thumbnails):** Disk önbellekli düşük çözünürlüklü ızgara (`PdfThumbnailGenerator`), her sayfada vurgu/not/mürekkep/yer imi mini rozetleri.
    3. **Yer İmleri (Bookmarks):** Tek tıkla ekle/adlandır/renklendir/sil (`Ctrl+B`).
    4. **İşaret Özeti (Annotations Outline + Highlight Digest):** Belgedeki tüm vurgular, yorumlar ve kenar notları sayfa sırasıyla; `HighlightSemantic` filtresi + **"Sadece İşaretlediklerimi Oku (Digest)"** tam sayfa temiz okuma görünümü ve filtreli Markdown dışa aktarma.
- **Hızlı Sayfa Atlama (`GoToPageDialog` + `FilmstripScrubber`):** Üst bardaki `Sayfa X / Y` hapı tıklanabilir olur (`Ctrl+G`); alt kenarda küçük sayfa önizlemeli hızlı kaydırıcı + "Önceki konuma dön" işareti.

#### 2.3 PDF İçi Bağlantılar & Navigasyon Yığını
- **Motor genişletme (`core/document/.../DocumentEngine.kt`, `core/pdf/.../AndroidxPdfEngine.kt`, `PdfReaderView.kt`):**
  - `DocumentSession.pageLinks(pageIndex): AppResult<PageLinks>` (`gotoLinks: List<GotoLink>`, `externalLinks: List<ExternalLink>`).
  - `PdfReaderView` `PdfView.LinkClickListener` ile dış bağlantılarda onaylı tarayıcı açma diyaloğu, iç `GoTo` bağlantılarında hedefe atlama + konum geçmişi kaydı.
- **Navigasyon Yığını (`feature/reader/src/main/java/com/lexpira/feature/reader/NavigationHistoryStack.kt`):**
  - Sayfa atlaması (`|hedef - mevcut| >= 2` veya TOC/arama/link zıplaması) gerçekleştiğinde önceki `(pageIndex, offsetFraction)` konumu yığına atılır.
  - Sol alt köşede 6 saniye veya kapatılana kadar duran ince yüzen hap: `← Sayfa 4'e dön` + donanım klavyesinde `Alt+Left` / `Alt+Right`.

#### 2.4 Okuma Düzenleri & Görünüm 2.0
- **Düzen Denetimleri (`core/common/.../UserPreferences.kt`, `PdfReaderView.kt`, `ReaderViewModel.kt`):**
  - `ReaderLayoutMode`: `SINGLE_CONTINUOUS`, `TWO_PAGE_SPREAD` (`PdfView.pagesPerRow = 2`), `TWO_PAGE_COVER_FIRST`.
  - `lockHorizontalPan: Boolean` (yakınlaştırılmış okurken yatay kaymayı kilitleme).
  - Gerçek `Fit Width` / `Fit Page` hesaplaması ve More menüsünde canlı yakınlaştırma yüzdesi (`"${(zoom * 100).roundToInt()}%"`).
  - **İki Sütun Odaklama (Column Snap) & Akıllı Kenar Kırpma:** Sayfa metin dörtgenlerinden (`getPageContent`) içerik sınırlayıcı kutusu (`contentBounds`) ve 2-sütun orta boşluğu algılanır; tek tuşla kenar boşluklarını dışarıda bırakacak hedef zoom/pan uygulanır.
  - **90° Görünüm Döndürme:** `androidx.pdf` native sayfa döndürme sunmadığından tablo/şekil incelemesi için yüksek DPI sayfa/bölge inceleme diyaloğunda 90° döndürülebilir yakınlaştırma görünümü (`RotatedPageInspectDialog`).
- **Görsel-Korumalı Karanlık Mod & Göz Konforu:**
  - `core/document/src/main/java/com/lexpira/core/document/ReadingAppearance.kt`: Karanlık temalar için saf RGB ters çevirme yerine **Parlaklık Ters Çevirme + 180° Renk Tonu Koruma (Luminance-Invert + Hue-Preserve)** `ColorMatrix` seçeneği (renkli grafik ve fotoğrafları bozmadan arka planı karartır).
  - `core/pdf/src/main/java/com/lexpira/core/pdf/LuminanceAwareThemeProcessor.kt`: `ID_SAGE_GREEN` `DarkContentMode.KEEP` hatası düzeltilir; kırpılmış figür/önizleme ve "Orijinal Renk Önizleme (Peek Original)" basılı-tut düğmesiyle anında filtresiz renk gösterimi eklenir.
  - **Tam Ekran (Immersive Mode):** Sayfa ortasına tek dokunuşla üst araç çubuğu ve sistem çubuklarını gizleme/gösterme (`WindowInsetsControllerCompat`); Study üst çubuğunun dar pencerelerde taşmasını önleyen dinamik taşma politikası.
  - **Satır Odak Cetveli (`ReadingRulerOverlay`):** Açılıp kapanabilir, sürüklenebilir/S Pen hover takip eden yarı saydam okuma bandı (yükseklik ve karartma opaklığı ayarlanabilir).
  - **Uygulama Teması & Otomatik Gece Geçişi:** `UserPreferences.appThemeMode` (`SYSTEM | LIGHT | DARK`) ve `autoNightAppearanceId` (sistem koyu moda geçince otomatik karanlık PDF temasına geç).

#### 2.5 Okuyucu İçi Çevrimdışı Sesli Okuma (Read-Aloud TTS)
- **Birleşik Ses Servisi:** `feature/dictionary/LocalSpeech.kt` kaldırılıp `:core:learning`'deki `AndroidPronunciationService` ortak `:core:common` veya `:core:dictionary` ses katmanına (veya paylaşılan `OfflineSpeechEngine`'e) taşınır; hız (`0.5x–2.0x`) ve tercih edilen çevrimdışı sesler `SettingsScreen` + `LearningSettings` arasında senkronize edilir.
- **Okuyucu Akışı (`feature/reader/src/main/java/com/lexpira/feature/reader/ReadAloudController.kt`):**
  - Seçili paragraftan veya mevcut sayfadan cümle cümle okuma (`PdfTextCleaner.cleanForReadAloud` ile üst/alt bilgi, sayfa numarası ve opsiyonel `[12, 13]` atıf gürültüsü temizliği).
  - Okunan cümlenin sayfa üstünde canlı vurgulanması + sayfa bitince otomatik sonraki sayfaya geçiş.
  - Alt mini oynatıcı çubuğu (Oynat/Duraklat, Önceki/Sonraki Cümle, Hız, Kapat) + `MediaSession` bildirimiyle kilit ekranı kontrolü.

---

### Faz 3 — Kütüphane 2.0, Bibliyografya, Atıf Motoru & Split Workspace 2.0

**Amaç:** Kütüphaneyi akademik koleksiyon ve künye yöneticisine dönüştürmek; makale okurken referans/şekil önizlemesi ve yan yana çalışma ergonomisini üst düzeye çıkarmak.

#### 3.1 Veritabanı Şeması (Room `v7 → v8`)
Yeni tablolar (`core/database/src/main/java/com/lexpira/core/database/entity/BibliographyEntities.kt`):
- `document_metadata`: `documentId (PK, FK CASCADE)`, `displayTitle`, `authorsJson` (`List<AuthorName>`), `publicationYear: Int?`, `venue: String?`, `volume: String?`, `issue: String?`, `pages: String?`, `doi: String?`, `arxivId: String?`, `isbn: String?`, `citekey: String?`, `abstractText: String?`, `readingStatus` (`TO_READ | READING | COMPLETED`), `pinned: Boolean`, `domainHint: String?`, `metadataSource` (`USER | PDF_INFO | CROSSREF | ARXIV | OPENALEX | BIBTEX`), `updatedAt`.
- `library_shelves`: `shelfId (PK)`, `name`, `description`, `colorArgb`, `sortOrder`, `createdAt`.
- `shelf_documents`: `shelfId (FK CASCADE)`, `documentId (FK CASCADE)` (composite PK).

#### 3.2 Kütüphane 2.0 & Suçluluksuz Okuma Analitiği
- **Kapak Küçük Resimleri (`core/pdf/.../PdfThumbnailGenerator.kt`):** PDF 1. sayfasını arka planda `360px` genişlikte WebP/PNG olarak `cacheDir/thumbnails/<docId>.webp` altına önbellekler; `LibraryScreen` kartlarında gerçek kapak görünür.
- **Raf, Durum Filtresi & Akademik Tablo Görünümü:**
  - `LibraryScreen`'de sol/üst raf çipleri (Tümü, Sabitlenenler, Okunacak, Okunuyor, Tamamlandı + Kullanıcı Rafları).
  - Kart Izgarası ↔ Kompakt Akademik Liste görünüm geçişi (Yazar · Yıl · Başlık · Dergi · İlerleme · Not Sayısı · `@citekey` araması).
  - Çoklu seçim modu (toplu rafa ekle, okundu işaretle, BibTeX dışa aktar, sil).
- **Sakin Okuma Analitiği & Odak Zamanlayıcı:**
  - `reading_sessions` verisinden belge başına tahmini kalan süre (`pageRate * remainingPages`), toplam okuma süresi ve opsiyonel Pomodoro/Derin Okuma zamanlayıcısı (suçluluk/seri baskısı yok).

#### 3.3 Bibliyografya, DOI/arXiv Çözümleme & Atıf Motoru
- **Yerel & Açık Onaylı Künye Çözümleyici (`core/document/src/main/java/com/lexpira/core/document/bibliography/`):**
  - `IdentifierExtractor`: PDF ilk 2 sayfasından çevrimdışı DOI (`10.\d{4,9}/...`), arXiv (`arXiv:\d{4}\.\d{4,5}`), ISBN çıkarır + `PdfCatalogParser` `/Info`/XMP alanlarını okur.
  - `RemoteMetadataResolver` (açık kullanıcı aksiyonu ile — yalnızca DOI/arXiv ID gönderilir, PDF metni gönderilmez): Crossref REST, arXiv Atom API ve OpenAlex API üzerinden künye çeker, kullanıcı onay diyaloğunda önizletip `document_metadata`'ya kaydeder.
  - `BibTexRisCodec`: `.bib` ve `.ris` dışa aktarma + Zotero/Mendeley `.bib` dosyasından kütüphane künyesi eşleştirme/içe aktarma.
- **Standart `CitationStyle` Uygulamaları (`core/annotation/src/main/java/com/lexpira/core/annotation/export/AcademicCitationStyles.kt`):**
  - Mevcut `CitationStyle` arayüzünü uygulayan: `Apa7CitationStyle`, `IeeeCitationStyle`, `Mla9CitationStyle`, `ChicagoCitationStyle`, `HarvardCitationStyle`, `VancouverCitationStyle`, `BibTeXCitationStyle`, `ObsidianMarkdownStyle` (YAML frontmatter + `[[wiki-link]]` + `tomevo://doc/{id}#page={p}` derin bağlantıları).
  - `NoteDetailCard`, `LibraryScreen` ve `ResearchExportDialog` üzerinden atıf biçimi seçici.

#### 3.4 Citation & Figure Peek + Split Workspace 2.0
- **Citation & Figure Peek (`feature/reader/src/main/java/com/lexpira/feature/reader/CitationPeekResolver.kt` & `CitationPeekCard.kt`):**
  - `GoTo` bağlantısı veya metin deseni (`[14]`, `(Author, 2023)`, `Fig. 3`, `Figure 3`, `Table 2`, `Eq. (7)`) hedef sayfada çözülür:
    - Kaynakça hedefiyse ilgili referans paragrafı metin olarak kartta gösterilir.
    - Şekil/Tablo/Denklem hedefiyse hedef sayfadaki ilgili bölge bitmap olarak kırpılıp filtresiz orijinal rengiyle kartta gösterilir (ek olarak "Yan Panelde Aç" ve "Nota Kırp" aksiyonları).
- **Split Workspace 2.0 (`feature/reader/src/main/java/com/lexpira/feature/reader/ReaderWorkspaceScreen.kt`):**
  - **Aynı Belgeyi İki Panelde Açma:** `primary != secondary` kısıtı kaldırılır; ikinci panel bağımsız viewport/session ile aynı PDF'in farklı sayfasını (örn. Referanslar/Şekiller) gösterebilir ("Aynı Makaleyi Yan Panelde Aç" tek tık).
  - **Ayarlanabilir Bölme Oranı:** Sürüklenebilir orta tutamaç (`0.30f..0.70f` arası, çift dokunuşta `0.50f`).
  - **PDF + Canlı Araştırma Not Editörü Yan Yana Modu:** İkinci panel tipi `WorkspacePane.Pdf(docId)` yanında `WorkspacePane.ResearchNotebook` veya `WorkspacePane.NoteEditor(annotationId)` destekler; sol PDF'ten metin seçilip tek tıkla sağdaki açık nota kaynak bağlantılı alıntı eklenebilir.
  - **Senkronize Kaydırma (Sync Scroll):** İki farklı PDF açıkken (ör. İngilizce orijinal + Türkçe çeviri) oransal dikey kaydırma kilidi.
  - **Açık Belge Sekmeleri (Document Tabs):** Üst şeritte gerçek belge başlıklarıyla açık makale sekmeleri (`Ctrl+1..5` ile geçiş, `Ctrl+W` ile kapatma).

---

### Faz 4 — Araştırma Çalışma Alanı 2.0: Sentez Notları, Sentez Matrisi, Bilgi Grafiği & Zengin Editör

**Amaç:** Araştırma Defterini tekil belge notlarından çıkarıp çapraz-belge literatür sentezi, argüman haritalaması ve zengin akademik yazım platformuna yükseltmek.

#### 4.1 Veritabanı Şeması (Room `v8 → v9`)
- `annotations`: `documentId: String?` (nullable — belgeden bağımsız sentez notlarına izin verir; bağlı belge silinirse mevcut belge anotasyonları için önceki davranış korunur veya açık politika uygulanır, bağımsız sentez notları `documentId = null` ile güvende kalır).
- `figure_excerpts`: `excerptId (PK)`, `documentId (FK SET_NULL)`, `documentTitleSnapshot`, `pageIndex`, `cropRectJson` (`PageRect`), `imageFileName` (`filesDir/excerpts/<id>.png`), `caption`, `ocrText`, `createdAt`.
- `synthesis_matrices`: `matrixId (PK)`, `title`, `description`, `collectionId`, `createdAt`, `updatedAt`.
- `matrix_columns`: `columnId (PK)`, `matrixId (FK CASCADE)`, `title`, `sortOrder`, `columnType` (`TEXT | RATING | TAGS`).
- `matrix_cells`: `cellId (PK)`, `matrixId (FK CASCADE)`, `documentId`, `columnId (FK CASCADE)`, `content`, `linkedAnnotationIdsJson`, `updatedAt`.

#### 4.2 Bağımsız Sentez Notları & Şekil Kırpmaları
- `core/annotation/src/main/java/com/lexpira/core/annotation/repository/impl/DefaultAnnotationRepository.kt`: `documentId == null` olan `SYNTHESIS_NOTE` tipindeki çapasız notlara izin verilir; `ResearchNotebookScreen` üst barına **"Yeni Sentez Notu"** (`FAB`) eklenir.
- Okuyucudaki kement (`LassoRegion`) veya `CitationPeekCard` üzerinden seçilen şekil/tablo/formül `figure_excerpts` olarak `filesDir/excerpts/` altına kaydedilir ve herhangi bir not içine `![Açıklama](excerpt://<id>)` sözdizimiyle gömülür (orijinal PDF sayfasına tıklanabilir bağlantıyla).

#### 4.3 Literatür Sentez Matrisi (`feature/research/matrix/`)
- `SynthesisMatrixScreen.kt` + `SynthesisMatrixViewModel.kt`:
  - Satırlarda seçili makaleler, sütunlarda hazır veya özel akademik başlıklar (*Araştırma Sorusu, Metodoloji, Veri Seti, Temel Bulgu, Sınırlılık, Kendi Notum*).
  - Okuyucudaki `ContextualAnnotationToolbar` ve `MarkInspectorCard`'a **"Matrise Gönder"** aksiyonu (seçili vurgu, sayfa atfıyla ilgili makalenin seçilen sütun hücresine eklenir).
  - Tek tıkla **Markdown tablosu, RFC-4180 CSV ve LaTeX `tabular`** dışa aktarma.

#### 4.4 Argüman & Bilgi Grafiği + Backlinks + Akademik Şablonlar
- `feature/research/graph/KnowledgeGraphScreen.kt` + `KnowledgeGraphViewModel.kt`:
  - `AnnotationRelation` (`SUPPORTS`, `CONTRADICTS`, `EXPLAINS`, `DERIVED_FROM`, `REFERENCES`) düğüm-kenar grafiği (Compose `Canvas` + yakınlaştırma/kaydırma + kuvvet/katman yerleşimi, sıfır WebView).
  - Renk kodlu kenarlar, ilişki tipi filtresi, düğüme dokununca yan panelde not detayı.
- **Wiki-Links & Backlinks:** Not editöründe `[[` yazınca mevcut not/belge başlıklarından otomatik tamamlama; kaydedildiğinde otomatik `REFERENCES` ilişkisi senkronizasyonu; `NoteDetailCard` altında **"Geri Bağlantılar (Backlinks)"** listesi.
- **Hazır Akademik Şablonlar (`AcademicNoteTemplates.kt`):** Keshav *3-Pass Method*, *IMRaD*, *PICO*, *CASP Eleştirel Değerlendirme* tek tıkla not şablonu enjeksiyonu.

#### 4.5 Zengin Akademik Markdown & LaTeX Editörü
- `feature/research/src/main/java/com/lexpira/feature/research/MarkdownLite.kt` → `RichAcademicMarkdown.kt`:
  - Desteklenen bloklar: H1–H3, madde/numaralı liste, etkileşimli kontrol listesi (`- [ ]` / `- [x]`), blok alıntı, kod bloğu, Markdown tablosu, `![caption](excerpt://<id>)` yerel şekil gömme, blok formül (`$$...$$`).
  - Desteklenen satır içi öğeler: `**kalın**`, `*italik*`, `~~üstü çizili~~`, `` `kod` ``, `[[not bağlantısı]]`, satır içi matematik (`$...$`).
  - **Çevrimdışı Matematik Render:** Apache-2.0/MIT uyumlu hafif Android/JVM LaTeX-to-Compose/Drawable çözümleyici (ör. Apache-2.0 / MIT lisanslı formül render kütüphanesi lisans kapısından geçirilerek; geçiş aşamasında saf-Kotlin Unicode/sembol + kesir/alt-üst indis çizici) — WebView ve ağ bağlantısı gerektirmez.
  - `NoteEditorScreen` üstüne klavye/S Pen dostu biçimlendirme araç çubuğu (`H1/H2`, `B`, `I`, `Liste`, `Görev`, `Tablo`, `Formül`, `[[Bağlantı]]`, `Şekil Ekle`, `Şablon`).

---

### Faz 5 — S Pen & Mürekkep 2.0: Şekiller, Genişletilmiş Kenar Boşluğu & Birleşik PDF Export

**Amaç:** Samsung Galaxy Tab S10 Ultra'nın S Pen deneyimini sınıfının en iyisi seviyesine taşımak; dar kenarlıklı akademik PDF'lerde el yazısı almayı zahmetsizleştirmek.

#### 5.1 Tut-ve-Düzelt (Hold-to-Snap) Şekiller & Düz Vurgulayıcı
- `core/ink/src/main/java/com/lexpira/core/ink/ShapeSnapRecognizer.kt`:
  - Çizim sonunda kalem ucu `400ms` boyunca `< 6px` hareketle sabit tutulursa ham `StylusSample` dizisi geometrik olarak analiz edilir:
    - **Düz çizgi / Ok** (doğrusallık hatası eşiği + uç açısı),
    - **Dikdörtgen** (4 köşe + kapanma oranı),
    - **Elips / Daire** (radyal varyans),
    - **Dikey Kenar Parantezi (`]` / `[`)** (akademik paragraf işaretleme için).
  - Yakalanan şekil standart vektör `InkStroke` (yeniden örneklenmiş temiz noktalar) olarak kaydedilir; böylece mevcut `StrokeCodec`, `InkHistoryManager`, silgi, kement ve PDF dışa aktarma motorlarıyla %100 uyumlu kalır (şema değişikliği gerektirmez).
  - Vurgulayıcı fırçasında isteğe bağlı **"Düz Satır Kilidi"** toggle'ı (yatay sapmayı bastırarak cetvel gibi vurgular).

#### 5.2 Genişletilmiş Sanal Kenar Boşluğu (Extended Virtual Margin)
- `core/ink/src/main/java/com/lexpira/core/ink/ExtendedMarginGeometry.kt` & `feature/reader/.../ExtendedMarginOverlay.kt`:
  - Belge başına veya genel ayar olarak PDF sayfasının sağına/soluna sanal kenar şeridi genişliği (`0%`, `25%`, `40%`) tanımlanır.
  - `PdfPageSpace` koordinatları sayfa genişliğinin ötesine (ör. `x > pageWidthPoints` veya `x < 0`) doğal olarak uzandığından, çizimler mevcut `ink_strokes` tablosunda hiç şema değişikliği olmadan güvenle saklanır!
  - `CompletedStrokesView` ve `InkOverlayView` sanal şerit arka planını (aktif tema renginde ince çizgili/noktalı kâğıt seçeneğiyle) çizer; dışa aktarmada kullanıcı sanal kenarı PDF sayfasını genişleterek dahil etmeyi seçebilir.

#### 5.3 Gelişmiş Silgi, Kalem Stüdyosu & Sayfalar Arası Kement
- **Kısmi (Parça) Silgi (`core/ink/src/main/java/com/lexpira/core/ink/PartialStrokeEraser.kt`):**
  - Mevcut tam-çizgi silgiye ek olarak `EraserMode.PARTIAL` (bir çizgiyi silgi çemberiyle kesişen segmentlerden bölüp 0..N alt-çizgiye ayırır; tek bir `Composite` `InkHistoryManager` komutuyla geri alınabilir).
  - `eraserHighlighterOnly: Boolean` filtresi + silgi çapı kaydırıcısı (`8..48dp`).
- **Kalem Stüdyosu & Kement:**
  - `feature/annotate/AnnotationToolbar.kt`: HSV renk seçici + Hex girişi; `BrushSpec` üzerinde zaten tanımlı olan `slantDegrees`, `pinch`, `tipScaleX/Y` gelişmiş kaligrafi ayarları.
  - `InkClipboard`: Kement seçimi Kes / Kopyala / Farklı Sayfaya Yapıştır + döndürme tutamacı.

#### 5.4 S Pen Donanım Özelleştirme & Birleşik PDF Export
- `core/common/.../UserPreferences.kt` & `core/ink/InkOverlayView.kt`:
  - `SPenButtonAction`: `ERASER` (varsayılan), `LASSO`, `TEXT_SELECT`, `TOGGLE_LAST_BRUSH`, `QUICK_TRANSLATE`.
  - Android 14+ `View.onResolvePointerIcon` hover kalem/silgi işaretçisi; DeX fare sağ tık menüsü.
  - Opsiyonel Samsung S Pen Air Actions (`SpenAirActionBridge` — reflection/güvenli yetenek kontrolüyle; yalnızca destekleyen Samsung tabletlerde aktif olur, diğer cihazlarda sıfır etki: tek basış sonraki sayfa, çift basış önceki sayfa).
- **Birleşik PDF Dışa Aktarma (`core/pdf/src/main/java/com/lexpira/core/pdf/UnifiedPdfExportService.kt`):**
  - Tek diyalogda mürekkep modu (Vektör / Görünüm Damgası / Yok), metin vurguları, alt/üstü çizgi yaklaşımları, genişletilmiş kenar dahil etme ve sayfa aralığı seçimi.

---

### Faz 6 — Birleşik FSRS-6 Öğrenme Ekosistemi, Kavramsal Kartlar, Image Occlusion & Artımlı Okuma

**Amaç:** Okuma/araştırma ile aralıklı tekrar (FSRS-6) arasındaki duvarı tamamen kaldırmak; yalnızca kelime değil her türlü akademik bilgiyi (kavram, teorem, formül, diyagram) kalıcı hafızaya almak.

#### 6.1 Veritabanı Şeması (Room `v9 → v10`)
- `learning_notes` genişletme:
  - `noteKind: String = "VOCABULARY"` (`VOCABULARY | CONCEPT_QA | PASSAGE_CLOZE | FORMULA | IMAGE_OCCLUSION`)
  - `promptFront: String? = null`, `answerBack: String? = null`, `formulaLatex: String? = null`
  - `imageExcerptId: String? = null` (bağlı `figure_excerpts` kaydı; `CASCADE` değil, görsel kopyası korunur)
  - `occlusionMasksJson: String = "[]"` (`List<OcclusionRect(id, x, y, width, height, label, groupId)>`)
  - `sourceAnnotationId: String? = null` (araştırma/vurgu köprüsü; `CASCADE` değil)
- `learning_note_tags`: `noteId (FK CASCADE → learning_notes)`, `tagId (FK CASCADE → tags)` — Araştırma ve Öğrenme etiketlerini birleştirir.
- `incremental_reading_items`: `itemId (PK)`, `documentId`, `documentTitleSnapshot`, `annotationId`, `pageIndex`, `excerptText`, `priority` (`1..100`), `stability`, `difficulty`, `dueAt`, `lastReviewedAt`, `status` (`ACTIVE | EXTRACTED | DONE`), `createdAt`.
- `RefType` enum'una `LEARNING_NOTE` eklenir (`annotation_relations` ile doğrudan bağlantı).

#### 6.2 Okuyucu & Araştırma → FSRS Tek Tık Köprüsü
- `:feature:reader`, `:feature:annotate`, `:feature:research` ve `:feature:dictionary` modüllerine hafif `:core:learning` (veya ortak `LearningCaptureBridge` arayüzü) bağımlılığı eklenir.
- **Okuyucudan Anında Kart:** `ContextualAnnotationToolbar`, `MarkInspectorCard`, `MarginNotesPanel`, `ExplanationCard`, `RegionOcrSheet` ve `NoteDetailCard` üzerinden:
  - **"Çalışma Kartı Oluştur"** (manuel hızlı ön/arka yüz + deste seçici + isteğe bağlı AI `PROPOSE_CARDS_FROM_NOTE` önizlemesi).
  - Kelime kaydında "Doğrudan FSRS Kartı Oluştur" (varsayılan açık seçenek) — ara "Convert All" adımını ortadan kaldırır.
- **Kaynak Navigasyonu Tamiri:** `VocabularySourceResolver` hem `vocabulary_captures` hem de `learning_notes.documentAnchorId` / `sourceAnnotationId` üzerinden PDF sayfası ve quad çözümlemesi yapar.
- **Manuel Kart Oluşturma:** `VocabularyStudioScreen` üzerine **"Yeni Kart Ekle"** (`FAB`) — PDF olmadan da kavram, kelime, formül veya görsel kart ekleme.

#### 6.3 Yeni Kart Tipleri & S Pen Image Occlusion
- `CardType` genişletme (`core/learning/.../domain/LearningModels.kt` & `CardTemplateRenderer.kt`):
  - `CONCEPT_QA`, `MULTI_CLOZE_PASSAGE` (`{{c1::...}}`, `{{c2::...}}` her indeks için ayrı kardeş kart), `FORMULA_RECALL`, `IMAGE_OCCLUSION_ONE` (aktif kutuyu gizle, diğerlerini göster), `IMAGE_OCCLUSION_ALL` (tüm kutuları gizle, aktif kutuyu vurgula).
- **Image Occlusion Editörü (`feature/learning/src/main/java/com/lexpira/feature/learning/ui/ImageOcclusionEditorScreen.kt`):**
  - PDF'ten kementle kırpılan (veya galeriden seçilen) diyagram üzerinde parmak veya **S Pen ile dikdörtgen örtme kutuları** çizme, gruplama, etiketleme; kaydetmede her kutu/grup için otomatik FSRS-6 `StudyCard` üretimi.

#### 6.4 Cihaz İçi FSRS-6 Parametre Optimizasyonu, Artımlı Okuma & `.apkg`
- **Cihaz İçi Optimizer (`core/learning/src/main/java/com/lexpira/core/learning/scheduler/Fsrs6ParameterOptimizer.kt`):**
  - `review_events` tablosundaki aktif (`!undone`) tekrar geçmişini kullanarak (minimum ≥400 tekrar korumasıyla) saf Kotlin L-BFGS / Adam döngüsüyle 21 FSRS-6 ağırlığını optimize eder; öncesinde/sonrasında LogLoss ve RMSE karşılaştırmasını gösterir; kullanıcı onaylarsa yeni `SchedulerPreset` olarak kaydeder ve `replayHistory` ile kartları günceller.
  - **Yük Simülatörü (`WorkloadSimulator`):** Seçilen `desiredRetention` (`0.75..0.97`) için 90 günlük tahmini günlük tekrar sayısını grafikte gösterir.
  - Çoklu `SchedulerPreset` oluşturma ve deste bazlı atama UI'ı açılır.
- **Artımlı Okuma (`IncrementalReadingTab`):** `TO_REVIEW` / `QUESTION` notlarını ve işaretlenen pasajları öncelik + FSRS aralığıyla günün okuma kuyruğuna getirir; kullanıcı pasajı okuyup alt-alıntı çıkarabilir, karta dönüştürebilir veya "Tamamlandı" olarak işaretleyebilir.
- **Tam `.apkg` Codec (`core/learning/src/main/java/com/lexpira/core/learning/interoperability/anki/ApkgCodec.kt`):**
  - Standart SQLite (`collection.anki21` / `collection.anki2`) + `media` haritası + ZIP paketi ile medya ve görsel örtme dahil `.apkg` dışa aktarma ve temel `.apkg` / Anki headered TSV içe aktarma.

---

### Faz 7 — Gelişmiş PDF Düzenleme, Belge Revizyonları, Sayfa Düzenleyici, Formlar & Aranabilir OCR PDF

> **Referans Master Prompt:** [phase6-advanced-pdf-editing-documentation-intelligence.md](prompts/phase6-advanced-pdf-editing-documentation-intelligence.md) *(34 bölüm — PDF düzenleme motoru, tahribatsız revizyonlar, sayfa yönetimi, birleştirme/bölme, Acrobat/Foxit anotasyon birlikte çalışabilirliği, FreeText, AcroForm, aranabilir OCR PDF, güvenlik/imza farkındalığı. Not: Master Prompt Bölüm 31'deki EVREN ifadeleri mevcut çoklu AI sağlayıcı mimarisiyle uyumlu olarak sağlayıcıdan bağımsız uygulanır.)*

**Amaç:** Lexpira'yı yalnızca okuyan ve üzerine çizim yapan bir araçtan, orijinal belgeyi ve akademik not/kelime çapalarını koruyarak gerçek, bağımsız doğrulanmış PDF mutasyonları yapabilen profesyonel bir PDF düzenleme çalışma alanına dönüştürmek.

#### 7.1 Ön Denetim, PDF Düzenleme Motoru Değerlendirmesi & Room `v10 → v11`
- **Hazırlık & Motor Kararı:** `docs/research/phase-6-readiness.md` ve `docs/research/pdf-editing-engine-evaluation.md` hazırlanır. AndroidX PDF (`EditablePdfViewerFragment`, `PdfWriteHandle`) ile Apache-2.0 adayları (`PDFBox-Android`, `qpdf`) 20 kriter üzerinden karşılaştırılır; **AGPL lisanslı MuPDF açık lisans kararı olmadan kesinlikle eklenmez**. Okuma (`DocumentEngine`) ve mutasyon (`PdfEditEngine`) katmanları kesin çizgiyle ayrılır.
- **Çekirdek Sözleşmeler (`:core:pdf` / `:core:pdf-edit`):** `PdfEditEngine`, `PdfEditSession`, `PdfDocumentMutation`, `PdfPageMutation`, `PdfAnnotationCodec`, `PdfObjectEditor`, `PdfFormEditor`, `PdfOcrLayerWriter`, `PdfValidationService`, `PdfSignatureInspector`, `PdfDocumentRevisionManager`.
- **Room `v10 → v11`:** `document_revisions` (`id`, `documentId`, `parentRevisionId`, `sourceFingerprint`, `outputFingerprint`, `operationSummary`, `pageIdentityMapJson`, `exportLocation`, `revisionState`), `document_page_identities` (`documentId`, `revisionId`, `stablePageId`, `currentPageIndex`, `sourcePageId`, `sourceDocumentId`, `pageFingerprint`), `pdf_edit_sessions`, `pdf_pending_operations`, `imported_pdf_annotations`, `ocr_page_cache`.

#### 7.2 Tahribatsız Düzenleme, Aşamalı Güvenli Kayıt & Kararlı Sayfa Kimliği
- **Tahribatsız Akış:** `Orijinal PDF → PdfEditSession (Pending Operations) → Çalışma Revizyonu → Aşamalı Geçici Dosya → Bağımsız PDF Parser/Renderer Doğrulaması → SAF Save As / Export Copy`. Kaynak PDF baytları varsayılan olarak asla değiştirilmez; kesintiye uğrayan oturumlar kurtarılır; dış SAF sağlayıcıları için sahte atomik yazma iddiasında bulunulmaz.
- **Kararlı Sayfa Kimliği (`DocumentPageIdentity`) & Çapa Yeniden Eşleme:** Sayfa sıralaması değiştiğinde, sayfa çoğaltıldığında veya silindiğinde yorumlar, vurgular, mürekkep çizimleri, araştırma notları ve FSRS kelime kartı kaynakları sessizce kırılmaz ya da silinmez; eşleşmeler `stablePageId` üzerinden güncellenir, silinen sayfalardaki alıntılar korunarak `ORPHANED` işaretlenir ve yeniden bağlama akışı sunulur.

#### 7.3 Sayfa Düzenleyici (`PAGES` Modu) & PDF Birleştirme / Bölme (Merge & Split)
- **Sayfa Düzenleyici (`PageOrganizerScreen`):** Tembel (lazy) sınırlı önbellekli sayfa küçük resmi ızgarası; çoklu seçim, S Pen/parmak sürükle-bırak, klavye/fare desteği, sıralama, sola/sağa döndürme, silme (etkilenen not uyarısıyla), çoğaltma, boş sayfa ekleme, görseli sayfa olarak ekleme, başka PDF'ten sayfa içe aktarma ve geri al/yinele.
- **Birleştirme (Merge) & Bölme (Split):** Birden fazla PDF seçme, dosya/sayfa aralığı sıralama, farklı sayfa boyutları/yönleri/fontlar/anotasyonlar/yer imleri/form çakışmaları/imzalar için açık raporlama; sayfa aralığına, seçili sayfalara veya her N sayfaya göre bölme + korunacak/aktarılmayacak Lexpira verisi özeti.

#### 7.4 Standart PDF Anotasyon Birlikte Çalışabilirliği (Acrobat / Foxit İçe & Dışa Aktarım)
- **Çift Yönlü Sürümlü Codec (`PdfAnnotationCodec`):** `Lexpira Annotation ↔ Standard PDF Annotation` (`Ink`, `Highlight`, `Underline`, `StrikeOut`, `Text`, `FreeText`, `Square`, `Circle`, `Line`). Düzenlenebilir PDF Ink ile açık kullanıcı seçimiyle düzleştirilmiş (flattened) Ink ayrı tutulur; kayıplı dönüşümlerde uyarı gösterilir.
- **Üçüncü Parti Anotasyon İçe Aktarma:** Adobe Acrobat / Foxit ve standart PDF okuyucularda eklenmiş anotasyonları köken-farkındalıklı (tekrarsız) biçimde Lexpira'ya aktarır; bilinmeyen/desteklenmeyen anotasyon tiplerini silmeden PDF içinde korur.
- **Yorum & Araştırma Notu Taşınabilirliği:** `FULLY_PORTABLE`, `PARTIALLY_PORTABLE`, `LEXPIRA_ONLY` sınıflandırması; okuma temaları dışa aktarılan PDF renklerine asla otomatik uygulanmaz.

#### 7.5 Metin Kutusu (`FreeText`), Nesne/Görsel Ekleme, AcroForm, Hover Tuşlu Kaydırma & Mevcut Metin Fizibilitesi (`EDIT` Modu)
- **4-Modlu Çalışma Alanı:** `READ | ANNOTATE | EDIT | PAGES` tek belge görünümünde; S Pen nesne tutamaçları ve resmi jest durum makinesi (`READ_IDLE`, `HOVER_SCROLLING`, `TEXT_SELECTION`, `INK_DRAWING`, `OBJECT_SELECTED`, `OBJECT_DRAGGING`, `OBJECT_RESIZING`, `FORM_EDITING`, `PAGE_DRAGGING`, `SAVE_IN_PROGRESS`).
- **S Pen Hover Tuşlu Sayfa Kaydırma (`core/input/.../HoverButtonScrollController.kt` & `feature/reader/`):**
  - BLE/Air Actions gerektirmeden standart EMR/USI `ACTION_HOVER_MOVE` + `MotionEvent.BUTTON_STYLUS_PRIMARY` üzerinden çalışır (pasif S Pen dahil tüm hover destekli kalemlerle uyumlu).
  - **Bölge Duyarlı Mod (`ZONE_TAP_HOLD` — önerilen varsayılan):** Kalem havadayken yan tuşa basıldığında viewport'un alt bölgesinde (`%60–%100`, ör. sayfa sonuna okurken) aşağı, üst bölgesinde (`%0–%40`) yukarı, orta bölgede kullanıcı tercihine göre nötr veya adım-aşağı kaydırır. Kısa basışta (`< 280ms`, tuş havada bırakılınca) yumuşak animasyonlu adım kaydırma (`%30 / %50 / %75` ekran yüksekliği); basılı tutmada (`≥ 280ms`) `Choreographer`/`withFrameNanos` üzerinden akıcı sürekli kaydırma (kenara yaklaştıkça kademeli hızlanma).
  - **Havada Sürükle-Kaydır Modu (`HOVER_DRAG_PAN` — opsiyonel):** Havada yan tuş basılıyken kalemi yukarı/aşağı oynatarak sayfayı doğrudan kaydırma.
  - **Çakışma Koruması & Ergonomi:** (1) Tuş havada basılıyken kalem ekrana değerse (`ACTION_DOWN`) hover kaydırma anında iptal edilir ve temas `SPenButtonAction` (silgi/kement vb.) devralır — yanlış kaydırma olmaz; (2) kaydırma boyunca `HoverWordPipeline` sözlük/çeviri balonu bastırılır (`~300ms` cooldown); (3) Split View'da yalnızca hover altındaki aktif PDF paneli kaydırılır; (4) üst/alt kenarda minimal `↑` / `↓` yön göstergesi, ince dokunsal geri bildirim, `UserPreferences` (`hoverButtonScrollMode`: `OFF | ZONE_TAP_HOLD | HOVER_DRAG_PAN`, adım/hız ayarı) ve Samsung One UI Air Command olası çakışması için Ayarlar ipucu eklenir (Room şema değişikliği gerektirmez).
- **Metin Kutusu & Nesne Editörü:** Standart `FreeText` anotasyonu olarak taşınabilir/boyutlandırılabilir/biçimlendirilebilir metin kutuları; EXIF yönü ve en-boy oranı korunarak kullanıcı görseli ve temel şekil ekleme.
- **AcroForm Doldurma:** Metin, onay kutusu, radyo düğmesi, seçim listesi, çok satırlı, zorunlu/salt-okunur form alanlarını algılama, düzenleme ve görünüm akışlarıyla kaydetme (varsayılan olarak düzleştirilmez; XFA ve gömülü PDF JavaScript yürütülmez ve açıkça uyarılır).
- **Mevcut Metin Düzenleme Fizibilitesi (`docs/research/native-pdf-text-editing-feasibility.md`):** Beyaz dikdörtgenle üstünü kapatmak asla metin düzenleme olarak sunulmaz; yalnızca seçilen motorun güvenle desteklediği dar alt küme uygulanır, aksi hâlde devre dışı açıklama + FreeText alternatifi sunulur.

#### 7.6 Belge Düzeyi OCR, Gerçek Aranabilir PDF Katmanı & Güvenlik/İmza/Redaksiyon Politikası
- **Belge Düzeyi OCR & Aranabilir Metin Katmanı (`PdfOcrLayerWriter`):** Seçili veya tüm sayfalarda iptal edilebilir toplu OCR, iki sütunlu akademik okuma sırası, kullanıcı OCR düzeltme arayüzü ve doğrulanmış bir yazıcı mevcutsa taranmış görüntüyü bozmadan gerçek seçilebilir/aranabilir görünmez metin katmanı ekleme (bağımsız çıkarıcıyla doğrulama; güvenilir yazıcı yoksa yalnızca yan OCR arama korunup aranabilir PDF dışa aktarımı dürüstçe ertelenir).
- **Şifreleme, Dijital İmza & Redaksiyon:** Erişim durumları (`UNPROTECTED`, `PASSWORD_REQUIRED`, `OPENED_WITH_PERMISSIONS`, `EDITING_NOT_ALLOWED`, `UNSUPPORTED_ENCRYPTION`), sahip kısıtlarını aşmama; kriptografik dijital imza tespiti ve düzenleme öncesi geçersizlik uyarısı; gerçek içerik temizleme doğrulanmadıkça siyah kutu ile **"Güvenli Redaksiyon" (Secure Redaction) kesinlikle sunulmaz**.
- **Bağımsız Doğrulama & Raporlama:** Çıktılar yazan kütüphaneden bağımsız bir PDF ayrıştırıcı/araç (`qpdf`, `PDFBox` vb.) ile doğrulanır; `docs/PHASE_6_COMPLETION.md` ve mimari belgeler (`pdf-edit-engine.md`, `document-revisions.md`, `page-identity.md`, `annotation-interoperability.md`) üretilir.

---

### Faz 8 — Çok Sağlayıcılı AI 2.0, Hibrit RAG, Kaynaklı Araştırma Asistanı & Çok Dilli OCR

> **Referans Master Prompt:** [phase7-multi-provider-ai-research-assistant-semantic-knowledge-engine.md](prompts/phase7-multi-provider-ai-research-assistant-semantic-knowledge-engine.md) *(33 bölüm — Çok sağlayıcılı protokol adaptörleri, görev bazlı yönlendirme, gizlilik-farkındalıklı fallback, düzen-farkındalıklı anlamsal parçalama, embedding profil izolasyonu, Hibrit RAG + RRF + Reranking, kaynak doğrulamalı akademik atıf motoru, Ask PDF UX, çoklu belge karşılaştırma, prompt-injection güvenliği ve RAG değerlendirme paketi.)*

**Amaç:** Mevcut AI 2.0 yeteneklerini (`VISION`, `STREAMING`, `STRUCTURED_OUTPUT`, `EMBEDDING`), çok dilli OCR/sözlük genellemesini ve çapraz-PDF aramayı; herhangi bir tek AI sağlayıcısına bağımlı olmayan, kaynak doğrulamalı (halüsinasyon/uydurma atıf karşıtı) tam bir **Hibrit RAG & Akademik Araştırma Asistanı** mimarisiyle birleştirmek.

#### 8.1 Çok Sağlayıcılı AI Mimarisi 2.0, Protokol Adaptörleri, Streaming & Görev Yönlendirme
- **Mevcut Sağlayıcı Denetimi:** `docs/research/phase-7-readiness.md` ve `docs/research/existing-provider-architecture.md` hazırlanır. Mevcut tüm sağlayıcılar (EVREN, OpenAI-uyumlu vb.), Keystore kimlik bilgileri ve kullanıcı ayarları eksiksiz korunur; EVREN hiçbir zaman tek veya zorunlu varsayılan yapılmaz.
- **Bağlantı & Yetenek Ayrımı (`:core:ai:api`):** `ProviderDefinition` ↔ çoklu örnekli `ProviderConnection` (kimlik izolasyonu + sıkı HTTPS/yönlendirme/özel URL doğrulaması; Ollama/LM Studio için tablet `localhost` vs LAN teşhisleri). Tek dev arayüz yerine bileşimsel arayüzler (`TextGenerationProvider`, `EmbeddingProvider`, `RerankingProvider`, `VisionProvider`, `StructuredOutputProvider`, `StreamingProvider`).
- **Protokol Eşitliği & Streaming:** `AIInferenceRequest.imageAttachments` (≤1 MB) ve `AIProvider.streamComplete(): Flow<AIStreamEvent>` (SSE); `OpenAiCompatibleHttpClient` iptal edilebilir çağrı, sınırlı backoff retry, `temperature`, boş `systemPrompt` düzeltmesi; OpenAI Chat/Responses/Embeddings, Anthropic Messages, Google Gemini native, EVREN ve Ollama/LM Studio adaptörleri; `ModelDescriptor` doğrulama durumları (`VERIFIED | REPORTED_BY_API | CONFIGURED_BY_USER | UNKNOWN | UNSUPPORTED`); `AiSettingsViewModel` test sonrası `CONFIRMED_BY_TEST` kaydı.
- **Görev Bazlı Yönlendirme & Fallback Politikası:** Her görev için ayrı sağlayıcı/model seçimi (`DOCUMENT_QA`, `DOCUMENT_SUMMARIZATION`, `ACADEMIC_EXPLANATION`, `CONTEXTUAL_TRANSLATION`, `EMBEDDING`, `RERANKING`, `VISION_ANALYSIS`, `OCR_ASSISTANCE`, `RESEARCH_COMPARISON`, `NOTE_SYNTHESIS`, `KNOWLEDGE_EXTRACTION`); açık gizlilik fallback modları (`DISABLED`, `SAME_PROVIDER_ONLY`, `APPROVED_PROVIDERS_ONLY`, `LOCAL_ONLY` — yerel moddan buluta sessiz geçiş ve vision→text sessiz düşürme yasaktır).
- **AICore İyileştirmesi:** `LocalSummaryService` için `SummaryUi.Preview` öncesi `checkFeatureStatus()` kontrolü ve model indirme yüzde akışı (`Flow<LocalSummaryProgress>`).

#### 8.2 Room `v11 → v12`, Belge Alımı (Ingestion), Düzen-Farkındalıklı Parçalama & Çok Dilli OCR/Sözlük
- **Room `v11 → v12`:** `pdf_page_fts` (`@Fts4`), `pdf_index_status`, `ai_provider_connections`, `ai_task_routes`, `research_chunks`, `research_chunks_fts` (`@Fts4`), `embedding_profiles`, `chunk_embeddings`, `note_embeddings`, `research_concepts`, `concept_occurrences`, `ai_usage_metrics`.
- **Belge Alımı & Anlamsal Parçalama (`ResearchChunk`):** PDF gömülü metni, OCR metni, vurgular, paragraf yorumları, kenar notları ve araştırma notları (özel öğrenme geçmişi varsayılan olarak hariç); iki sütunlu makale okuma sırası, başlık hiyerarşisi (`headingPath`), tablo/şekil altyazısı/dipnot/kaynakça farkındalığı, `documentRevisionId`, `stablePageIds`, `sourceTextAnchor`, `geometryQuads`, `contentHash`, `chunkingVersion`.
- **Çapraz-PDF FTS Arama (`PdfFullTextIndexWorker`):** Duraklatılabilir/sınırlı arka plan `WorkManager` cihaz içi indeksleme + `LibraryScreen` & `ResearchNotebookScreen` "PDF İçeriğinde Ara" sekmesi.
- **Çok Dilli On-Device OCR & Sözlük Genellemesi:** `MlKitLanguageTools` Latin-dışı isteğe bağlı script seçici (lisans/boyut kontrollü); `ConsentGatedPdfOcrProvider` → `PdfView.setOcrProvider(...)` (taranmış PDF'lerde yerel metin seçimi/arama); `PackCapability`/`PackValidator` ve UI `targetLanguage` sabitinin tüm `SupportedLanguages` dillerine genelleştirilmesi; kırık `app/src/main/assets/dictionary/oewn-en-2025.json` dosyasının düzeltilmesi veya temizlenmesi.

#### 8.3 Embedding Profilleri, Vektör Deposu, Hibrit RAG (BM25 + Dense + RRF) & Yeniden Sıralama
- **Model İzole Embedding (`EmbeddingEngine` & `EmbeddingProfile`):** Vektörler `(providerConnectionId, modelId, modelRevision, dimensions, distanceMetric, preprocessingVersion)` profiliyle saklanır; farklı modellerin vektörleri asla karıştırılmaz, model değiştiğinde uyumlu indeks veya açık yeniden indeksleme istenir. Uzak sağlayıcı ile toplu embedding kullanıcı açık onayı olmadan başlamaz.
- **Değiştirilebilir Vektör Deposu (`VectorIndex`):** `docs/research/android-vector-index-options.md` ile değerlendirme (16 KB uyumluluk & lisans dahil; başlangıç kütüphaneleri için kesin/exact vektör araması veya doğrulanmış gömülü indeks).
- **Hibrit Geri Getirme & Reranking:** Yerel FTS/BM25 + Yoğun Vektör araması **Reciprocal Rank Fusion (RRF)** ile birleştirilir (ham skorlar ölçeklemeden toplanmaz); kapsam filtreleri (mevcut belge, seçili belgeler, koleksiyon, tüm kütüphane, yalnızca notlar, etiketler, alanlar); opsiyonel `RerankingProvider` + belgelendirilmiş reranker-dışı geri dönüş.
- **Yerel İlişkili Not Önerisi (`RelatedNotesEngine`):** Varsayılan %100 çevrimdışı BM25/TF-IDF kosinüs benzerliği + isteğe bağlı embedding tabanlı semantik öneri.

#### 8.4 Kaynaklı Akademik Atıf Motoru, Ask PDF UX, Çoklu Belge Karşılaştırma, Sokratik Mod & BYOK Vision
- **Akademik Atıf Motoru & Kanıt Doğrulama (`AcademicCitationEngine`):** Yalnızca geri getirilen gerçek parçalara uygulama tarafından güvenilir kaynak kimlikleri atanır; modelin uydurduğu atıf ID'leri temizlenir; iddia-kanıt durumu (`SUPPORTED`, `PARTIALLY_SUPPORTED`, `INSUFFICIENT_EVIDENCE`, `UNVERIFIED`) ve cevap modları (`SOURCE_GROUNDED` varsayılan, `GENERAL_EXPLANATION`, `MIXED_WITH_EXPLICIT_LABELS`) ayrıştırılır.
- **PDF Kaynak Gezinmesi:** Atıfa dokunulduğunda `Belge → Revizyon Doğrulama → stablePageId → DocumentAnchor → Sayfaya Git & Bölgeyi Vurgula` akışı çalışır; silinen/değişen sayfalarda korunan alıntı ve açık uyarı gösterilir.
- **Ask PDF & Çoklu Belge Karşılaştırma:** Büyük tablette PDF'i kapatmayan yan araştırma paneli (sayfa/paragraf/bölüm/belge/koleksiyon soruları, token bütçeli konuşma, kapsam denetleyici); `DocumentComparisonEngine` (`ResearchQuestion`, `Hypothesis`, `Methodology`, `Dataset`, `SampleSize`, `Findings`, `Limitations`, `FutureWork` — belgede olmayan alan uydurulmaz, "mevcut değil" raporlanır); uzun belgeler için hiyerarşik bölüm→sentez özetleme.
- **Araştırma Defteri Zekâsı & Kavram Katmanı:** Kullanıcı notu, AI önerisi (kaydetmeden önce önizleme/onay) ve kaynak alıntısı kesin ayrılır; kaynak destekli `ResearchConcept` / `ConceptOccurrence` ilişkileri.
- **BYOK Vision & Sokratik Okuma:** `VisionAcademicService` + zorunlu görsel önizlemeli `VisionConsentDialog` (`EQUATION_TO_LATEX`, `TABLE_TO_MARKDOWN_CSV`, `FIGURE_EXPLANATION` — nota/Matrise/Formül Kartına tek tık aktarım); `SocraticReadingService` (`document_metadata.domainHint` bağlantılı Sokratik Sorular, Metodolojik Sınırlılık, Düzey Uyarlama — SSE streaming ile).

#### 8.5 Prompt Injection Güvenliği, Gözlemlenebilirlik & RAG Değerlendirme Paketi
- **Prompt Injection Savunması:** PDF/OCR/not metinleri kesinlikle talimat değil veri olarak işlenir; belge metni araç çalıştıramaz veya sağlayıcı ayarlarını değiştiremez; Markdown/URL sterilizasyonu ve JSON şema doğrulaması zorunludur (`docs/security/rag-prompt-injection.md`).
- **Maliyet & Gecikme Gözlemlenebilirliği:** Sağlayıcı ve görev bazında gerçek ölçümler (`RequestDuration`, `TimeToFirstToken`, yalnızca sağlayıcıdan dönen veya belgelenmiş token sayıları, bütçe/eşzamanlılık/iptal kontrolleri; uydurma maliyet/token gösterilmez).
- **RAG Değerlendirme Paketi & Raporlama:** Sabit değerlendirme derlemiyle `Recall@K`, `Precision@K`, `MRR`, `nDCG`, atıf geçerliliği ve adversarial prompt-injection testleri; `docs/PHASE_7_COMPLETION.md` ve mimari/test belgeleri üretilir.

---

### Faz 9 — Birleşik Yedekleme (`.tomevo-backup`) & Hesapsız Senkronizasyon (BYOS)

**Amaç:** Kullanıcının PDF kütüphanesi, belge revizyonları, mürekkep, araştırma notları, sentez matrisleri, FSRS-6 tekrar geçmişi ve gizli olmayan AI yönlendirme tercihlerini tek güvenli arşivle korumak ve hesapsız/sunucusuz çoklu cihaz senkronizasyonu sunmak.

#### 9.1 Room `v12 → v13` & Birleşik `.tomevo-backup` (ZIP) Tam Yedekleme / Kurtarma
- **Room `v12 → v13`:** `sync_changelog` (`changeId`, `entityType`, `entityId`, `operation`, `payloadJson`, `hlcTimestamp`, `deviceId`, `synced`) ve `sync_peer_state` (`peerId`, `backendType`, `endpointUri`, `lastSyncedAt`, `lastMergedClock`, `status`) tabloları + `Migration12To13Test`.
- **Birleşik Arşiv (`UnifiedWorkspaceBackupService`):** `JsonBackupService` ve `LearningBackupService` tek sürümlü atomik `.tomevo-backup` ZIP konteynerinde birleştirilir:
  - `manifest.json` (format sürümü, SHA-256 doğrulama özetleri, şifreleme bayrağı)
  - `library_metadata.json` (`documents`, `document_metadata`, `library_shelves`, `document_bookmarks`, `reading_positions`, `document_revisions`, `document_page_identities`)
  - `ink_strokes.bin` / `ink_strokes.json` (`ink_strokes`, `ink_brush_presets`)
  - `research.json` (tüm anotasyonlar, vurgular, yorumlar, etiketler, koleksiyonlar, ilişkiler, kategoriler, sentez matrisleri, araştırma kavramları)
  - `learning.json` (FSRS preset/deste/not/kart/durum/review_events/incremental_reading/ayarlar)
  - `ai_config.json` (yalnızca sağlayıcı tanımları, görev yönlendirmeleri ve gizli olmayan tercihler — **API anahtarları ve Keystore sırları asla yedeklenmez**; geri yüklemede kimlik bilgisi yeniden yapılandırması istenir)
  - `excerpts/` (`figure_excerpts` görselleri) ve opsiyonel `pdfs/`
- **Güvenlik & Kurtarma:** İsteğe bağlı parola tabanlı AES-256-GCM şifreleme, path-traversal koruması, kuru çalıştırma (dry-run) raporu, çatışma politikası (`SKIP_EXISTING | MERGE_NEWEST | REPLACE_ALL`) ve süreç ölümü / düşük depolama / bozuk içe aktarma kurtarma testleri.

#### 9.2 Hesapsız Senkronizasyon (BYOS — Bring Your Own Sync)
- **SAF Klasör Sağlayıcısı:** Kullanıcının seçtiği herhangi bir klasöre (Syncthing, Nextcloud, Google Drive yerel klasörü) cihaz bazlı append-only JSONL delta dosyaları (`device-<id>.jsonl`) yazar ve diğer cihazların deltalarını deterministik HLC (Hybrid Logical Clock) zaman damgasıyla birleştirir.
- **WebDAV Sağlayıcısı (HTTPS):** Keystore korumalı kimlik bilgileriyle kendi WebDAV sunucusu üzerinden aynı delta formatını senkronize eder.
- **Deterministik FSRS Birleştirme:** `review_events` `eventId` ile idempotent birleştirilir ve ardından `Fsrs6Scheduler.replayHistory` ile sıfır olay kayıplı durum yeniden hesaplanır; `WorkManager` periyodik senkronizasyon + çakışma/durum günlüğü ekranı eklenir.

---

### Faz 10 — Üretim Sertleştirme, Samsung Galaxy Tab Optimizasyonu, Erişilebilirlik & Mağaza Yayını (Play + Galaxy Store)

> **Referans Master Prompt:** [phase8-production-hardening-samsung-optimization-store-release.md](prompts/phase8-production-hardening-samsung-optimization-store-release.md) *(34 bölüm — Faz 1–9 envanter denetimi, sürüm kalite kapıları, Macrobenchmark & Baseline Profiles, büyük PDF ve S Pen düşük gecikme optimizasyonu, Samsung DeX, erişilebilirlik, çoklu AI/RAG/FSRS regresyon, güvenlik sertleştirme, 16 KiB native denetimi, Google Play AI İçerik Politikası, Samsung Galaxy Store ve CI/CD.)*

**Amaç:** Büyük yeni özellik eklemek yerine tüm uygulamayı günlük akademik kullanıma hazır, hızlı, erişilebilir, güvenli, kanıtlanmış ve mağaza politikalarına tam uyumlu bir sürüm adayına (Release Candidate) dönüştürmek. *(Sahibin açık onayı olmadan mağazaya otomatik yayın yapılmaz.)*

#### 10.1 Kapsamlı Envanter Denetimi & Sürüm Kalite Kapıları
- `docs/audit/phase-8-feature-inventory.md` (tüm Faz 1–9 özellikleri `WORKING_AND_VERIFIED` .. `UNVERIFIED` sınıflandırmasıyla), `docs/audit/architecture-health.md` ve `docs/release/release-quality-gates.md` (P0/P1/P2/P3 hata sınıflandırması ve engelleyici kapılar). Tüm P0 ve engelleyici P1 hataları çözülür.

#### 10.2 Performans Ölçüm Altyapısı, Macrobenchmark, Baseline Profiles & Büyük PDF / S Pen Optimizasyonu
- **Ölçüm & Profilleme:** `:benchmark` / `:baselineprofile` modülleriyle Jetpack Macrobenchmark, Baseline Profiles paketlemesi ve gerçek P50/P90/P95 ölçümleri (uydurma benchmark kesinlikle yasak).
- **PDF & Bellek Optimizasyonu:** Küçük resimler, görünür sayfa karoları, metin geometrisi, OCR ve anotasyon katmanları için ayrı sınırlı önbellekler; 50 / 200 / 500 / 1.000 sayfalık ve binlerce anotasyonlu büyük PDF stres testleri; eski belge revizyonlarının önbellekte kalmasını önleme.
- **S Pen, Hover & Pil/Termal Denetimi:** Kritik çizim yolunda sıfır gereksiz Compose recomposition / ağ / DB işi; hover sözlük önbellek ve iptal optimizasyonu; arka plan OCR/RAG indeksleme için duraklatma, sınırlı eşzamanlılık ve aktif okuyucu önceliği.

#### 10.3 Premium Tablet UX, Samsung S Pen Air Actions (Hareket Jestleri), Samsung DeX & Erişilebilirlik Denetimi
- **Uyarlanabilir Tablet & DeX (`docs/ux/tablet-ux-audit.md`, `docs/ux/dex-compatibility.md`):** Galaxy Tab S10 Ultra yatay/dikey, bölünmüş ekran, yüzen pencere ve Samsung DeX yeniden boyutlandırılabilir pencerelerde belgeyi yeniden yüklemeden durum koruma; donanım klavye kısayolları (`Ctrl+O/F/S/Shift+S/Z/Y/Esc`), fare hover/tekerlek/sağ tık ve sürükle-bırak doğrulaması.
- **Tam Samsung S Pen Air Actions (Temassız Hareket Eylemleri):** Mevcut `app/src/main/res/xml/spen_remote_actions.xml` yalnızca `click` / `double_click` bildirdiği için One UI'nin havada yukarı/aşağı/sola/sağa sallama hareketlerinde verdiği *"Bu ekran söz konusu eylemi desteklemiyor"* uyarısını gidermek üzere `swipe_up`, `swipe_down`, `swipe_left`, `swipe_right` (ve isteğe bağlı `circle_cw` / `circle_ccw`) Remote Action tanımları + `SpenAirActionBridge` `KeyEvent` yönlendirmesi (yukarı/aşağı yumuşak kaydırma, önceki/sonraki sayfa, yakınlaştırma/uzaklaştırma) + Ayarlar kişiselleştirmesi eklenir.
- **Erişilebilirlik (`docs/ux/accessibility-audit.md`):** TalkBack semantikleri, Switch Access, yalnızca klavye ile gezinme, dinamik yazı tipi ölçekleme, kontrast; yalnızca hover / S Pen / sürükleme / kement ile yapılabilen tüm akışlar için erişilebilir alternatifler ve OCR/indeksleme ilerleme anonsları.

#### 10.4 Multi-Provider AI, RAG, FSRS, Galaxy AI Yetenek & Güvenlik Sertleştirme Denetimi
- **Regresyon Denetimi:** Tüm yapılandırılmış AI sağlayıcıları (EVREN, OpenAI, Anthropic, Gemini, Ollama/LM Studio LAN) korunur; embedding profil izolasyonu, kaynaklı RAG atıf güvenilirliği, FSRS saat dilimi/DST/yeniden başlatma/silinmiş belge dayanıklılığı test edilir (`docs/ai/provider-regression.md`, `docs/ai/rag-grounding-evaluation.md`).
- **Galaxy AI & Cihaz İçi Yetenek Raporu (`docs/ai/galaxy-ai-capability-audit.md`):** Yalnızca kamuya açık Android/ML Kit/AICore/Samsung API'leri çalışma zamanı yetenek keşfiyle sınıflandırılır (`SUPPORTED_AND_TESTED` .. `UNKNOWN`); özel Samsung servisleri kullanılmaz.
- **Güvenlik Sertleştirme (`docs/security/security-audit.md`, `credential-audit.md`, `privacy-review.md`):** Manifest izinleri, dışa açık bileşenler, Intent/deep link güvenliği, ağ güvenlik yapılandırması, güvenilmeyen PDF savunmaları, hassas log temizliği, süreç ölümü ve migrasyon kurtarma testleri.

#### 10.5 Sürüm Mühendisliği, 16 KiB Uyumluluk, Google Play (AI Politikası dahil), Galaxy Store & CI
- **Resmi Gereksinimler & 16 KiB Native Denetimi:** Güncel Google Play target SDK (API 36+) ve kapalı test gereksinimleri resmi kaynaklardan doğrulanır; release AAB/APK içindeki tüm native kütüphanelerin (PDFium, PDF düzenleme/vektör/OCR kütüphaneleri) 64-bit ve 16 KiB ELF sayfa hizalaması doğrulanır.
- **Google Play AI-Generated Content Politikası:** Uygulamanın AI üreten özellikleri politika açısından değerlendirilir; kapsama giren AI çıktıları için uygulama içi işaretleme/bildirim mekanizması (özel PDF içeriğini veya API anahtarlarını asla sızdırmadan, açık onaylı) uygulanır.
- **Mağaza Varlıkları, Galaxy Store & CI:** Google Play ve Samsung Galaxy Store kontrol listeleri (`docs/release/google-play-checklist.md`, `galaxy-store-checklist.md`, `signing-strategy.md`, `store-metadata.md`, `rollback-plan.md`), EN/TR mağaza metinleri (çevrimdışı vs opsiyonel AI net ayrımı, sahte iletişim bilgisi olmadan), manuel onay kapılı dağıtım şablonu ve GitHub Actions CI doğrulama iş akışı.

#### 10.6 Fiziksel Samsung Galaxy Tab S10 Ultra Kabul Testi & Nihai Yayın Kararı
- `docs/testing/spen-device-test-plan.md`, `docs/testing/phase-5-device-checklist.md` ve `docs/testing/device-test-matrix.md` güncellenir.
- Fiziksel Galaxy Tab S10 Ultra (`./tools/connect-tablet.sh --install`) üzerinde S Pen (hover yan tuş kaydırma ve One UI Air Command etkileşimi dahil), DeX, büyük PDF, çift panel, hue-korumalı karanlık mod, Read-Aloud TTS, PDF düzenleme, RAG ve TalkBack + gerçek Anki Desktop / Zotero / Obsidian / Acrobat-Foxit birlikte çalışabilirlik testleri yapılır (cihaz bağlı değilse donanım maddeleri dürüstçe `UNVERIFIED` bırakılır).
- `./tools/release/check_release.sh` tam geçişi ile `docs/PHASE_8_COMPLETION.md` içinde kanıta dayalı nihai yayın kararı (`READY_FOR_INTERNAL_TESTING | READY_FOR_CLOSED_TESTING | READY_FOR_STORE_REVIEW | BLOCKED_BY_CRITICAL_ISSUES`) raporlanır.

---

## 3. Çapraz Faz Riskleri ve Azaltma Stratejileri

| Risk | Etkilenen Fazlar | Azaltma Stratejisi |
|---|---|---|
| `androidx.pdf:1.0.0-beta01` API değişikliği / `@ExperimentalPdfApi` kırılması | Faz 1, 2, 5, 7, 8 | Tüm `androidx.pdf` çağrıları `:core:pdf` arkasında izole tutulur; `ReaderViewModel`'daki `AndroidxPdfSession` downcast'ı `DocumentSession` arayüzüne taşınır. |
| Room `v6 → v13` migrasyon zincirinde veri kaybı veya FK kırılması | Faz 2, 3, 4, 6, 7, 8, 9 | Her şema artışı ayrı fazda yapılır, `schemas/<N>.json` repoda saklanır ve `v1 → vN` tam zincir `MigrationTest` zorunlu tutulur. |
| PDF düzenleme/kaydetme sırasında kaynak PDF bozulması veya çapa kopması | Faz 7, 10 | Tahribatsız çalışma kopyası + geçici dosyada aşamalı yazma + bağımsız parser doğrulaması + `DocumentRevision` & `DocumentPageIdentity` ile kayıpsız çapa eşleme. |
| Saf-Kotlin PDF katalog/outline okuyucunun egzotik PDF'lerde başarısız olması | Faz 2, 3 | Sıkı boyut/zaman aşımı koruması, tüm hataları yutarak `HeuristicTocExtractor` ve kullanıcı düzenlenebilir künye formuna zarif düşüş. |
| Çok dilli ML Kit OCR, LaTeX veya PDF/vektör bağımlılıklarının APK boyutunu / lisans / 16 KiB kapısını bozması | Faz 4, 7, 8, 10 | Her yeni bağımlılık öncesi lisans kontrolü (`Apache-2.0/MIT/BSD`, sıfır GPL/AGPL) ve `check_release.sh` ile 16 KiB ELF + lisans doğrulaması. |
| FSRS-6 optimizasyonunun yanlış ağırlık üretmesi | Faz 6 | Minimum ≥400 tekrar eşiği, `Fsrs6Scheduler.validateConfiguration` sınır koruması, yalnızca LogLoss iyileşiyorsa öneri ve tek tıkla `DEFAULT_6_1_0` geri dönüşü. |
| Embedding model değişiminde indeks bozulması, halüsinasyon atıf veya PDF içi prompt injection | Faz 8, 10 | `EmbeddingProfile` bazlı ayrı vektör indeksleri, yalnızca uygulama onaylı kaynak ID'leri ile atıf doğrulaması, belge metninin salt veri olarak izolasyonu ve adversarial RAG test paketi. |
| BYOS senkronizasyonda çakışma veya API anahtarı sızıntısı | Faz 9, 10 | `review_events` `eventId` idempotent birleştirme + `replayHistory`, HLC son-yazan-kazanır kuralı, yedekleme/senkronizasyondan Keystore sırlarının kesin dışlanması. |
| Mağaza politika uyumsuzluğu (AI içerik bildirimi, 16 KiB, doğrulanmamış cihaz iddiaları) | Faz 10 | Resmi Play / Galaxy Store gereksinimlerinin güncel denetimi, uygulama içi gizlilik korumalı AI bildirim akışı ve donanım kanıtı olmadan asla doğrulama işareti koymama. |
