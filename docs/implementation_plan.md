# Tomevo (Lexpira) — Kapsamlı Uygulama Planı (Implementation Plan)

- **Temel Sürüm / Referans Commit:** `627f4f0` (`main`, Room şema `v6`, 24 Gradle modülü, 706+ JVM testi)
- **Hedef Platform:** Android (`minSdk 28`, `targetSdk 36`, `compileSdk 37`), birincil odak **Samsung Galaxy Tab S10 Ultra (14.6", S Pen, DeX)**
- **Teknoloji Yığını:** Kotlin 2.4 · Jetpack Compose · Material 3 · Hilt · Room 2.8 · DataStore · WorkManager · AndroidX PDF `1.0.0-beta01` · Jetpack Ink `1.0.0` · Kotlinx Serialization · OkHttp 5

---

## 0. Değişmez Mimari İlkeler ve Kısıtlar

Tüm fazlar aşağıdaki bağlayıcı ilkelere tam uyumlu tasarlanmıştır:

1. **Çevrimdışı Öncelikli & Hesapsız:** Tüm temel okuma, not alma, çizim, arama, sözlük ve FSRS-6 işlevleri internet veya kullanıcı hesabı olmadan eksiksiz çalışır.
2. **BYOK & Açık Onaylı AI:** Varsayılan sağlayıcı `NoAiProvider` (`"disabled"`) kalır. Uzak AI veya web/bibliyografya sorguları yalnızca kullanıcı açık onayıyla, önizlenebilir sınırlı içerikle (seçili metin, kırpılmış küçük görsel veya yalnızca DOI/ID) çalışır. **Tam PDF dosyası asla uzak sunucuya yüklenmez.**
3. **Sıfır GPL/AGPL Bağımlılığı:** Eklenen tüm üçüncü parti kütüphaneler Apache-2.0 / MIT / BSD uyumlu olmalı ve `tools/release/check_release.sh` lisans kapısından 0 uyarı ile geçmelidir.
4. **Veri Mülkiyeti & Kayıpsız Migrasyon:** Room şeması `v6 → v7 → v8 → v9 → v10 → v11` zinciriyle geriye uyumlu yükseltilir (`exportSchema = true`, her adım için `MigrationTestHelper` testi zorunlu). Kaynak PDF baytları asla yerinde değiştirilmez.
5. **AndroidX PDF (`1.0.0-beta01`) Sınırlarına Sadakat:**
   - Doğrulanmış API'ler: `PdfView.pagesPerRow` (1–2), `PdfDocument.getPageLinks()` (`PdfPageGotoLinkContent`, `PdfPageLinkContent`), `PdfView.LinkClickListener`, `PdfView.setOcrProvider(...)`, `HighlightAnnotation`, `StampAnnotation`, `PathPdfObject`, `ImagePdfObject`.
   - Eksik API'ler: PDF `/Info`, `/Metadata` (XMP), `/Outlines` (TOC) ve per-page rotation API'si bulunmadığından TOC/metadata için hafif saf-Kotlin PDF katalog/outline okuyucu yazılır; sayfa/tablo döndürme görünüm/önizleme katmanında güvenli biçimde ele alınır.
6. **Kanıta Dayalı Doğrulama:** Fiziksel S Pen/DeX/AICore doğrulaması cihaz bağlı olmadan "doğrulandı" olarak işaretlenmez; JVM/Robolectric/Compose testleri ile fiziksel cihaz kabul maddeleri ayrı takip edilir.

---

## 1. Modül ve Veritabanı Evrim Haritası

### 1.1 Yeni veya Genişletilecek Modüller

Mevcut 24 modül yapısı korunur; gereksiz modül enflasyonundan kaçınılarak yeni yetenekler mevcut temiz katman sınırlarına yerleştirilir:

| Modül | Yeni Sorumluluklar |
|---|---|
| `:core:common` | `AppStrings` öğrenme/akademik lokalizasyon anahtarları, `AppThemeMode`, `SPenButtonAction`, `ReaderLayoutMode`, genişletilmiş `UserPreferences` |
| `:core:database` | Room `v7` → `v11` migrasyonları, yeni entity & DAO'lar (`document_bookmarks`, `document_metadata`, `library_shelves`, `synthesis_matrices`, `figure_excerpts`, `learning_note_tags`, `incremental_reading_items`, `pdf_page_fts`, `sync_changelog`) |
| `:core:document` | Genişletilmiş `DocumentEngine`/`DocumentSession` (`pageLinks`, `pageBitmap`), `PdfOutlineItem`, `DocumentBookmark`, `BibliographicMetadata`, `LibraryShelf`, `ReadingStatus`, `DocumentRepository` genişletmeleri |
| `:core:pdf` | Saf-Kotlin `PdfCatalogParser` (`/Info`, XMP, `/Outlines`), `PdfLinkBridge`, `PdfThumbnailGenerator`, `ConsentGatedPdfOcrProvider`, `LuminanceAwareThemeProcessor` düzeltmesi, birleşik `UnifiedPdfExportService`, `PdfFullTextExtractor` |
| `:core:ink` | `ShapeSnapRecognizer` (Hold-to-Snap), `PartialStrokeEraser`, `InkClipboard`, `ExtendedMarginGeometry`, kement boyutlandırma/döndürme dönüşümleri |
| `:core:input` | `SPenButtonAction` yönlendirmesi, `PointerIcon` çözümleyici, opsiyonel `SpenAirActionBridge` |
| `:core:annotation` | Bağımsız sentez notu desteği, `CitationStyle` (APA/IEEE/MLA/Chicago/Harvard/Vancouver/BibTeX/RIS/Obsidian), `SynthesisMatrixRepository`, `FigureExcerptRepository`, `KnowledgeGraphBuilder`, `UnifiedTagBridge` |
| `:core:dictionary` | Çok dilli `PackCapability` genellemesi, opsiyonel Latin-dışı ML Kit OCR modülleri, `LocalSpeech` → `PronunciationService` birleştirmesi, `LocalSummaryService` durum ön kontrolü + indirme ilerlemesi |
| `:core:learning` | Non-lexical `LearningNoteKind` (kavram/formül/pasaj/image-occlusion), `ImageOcclusionMask`, cihaz içi `Fsrs6ParameterOptimizer`, `WorkloadSimulator`, `IncrementalReadingRepository`, `ApkgCodec` (`.apkg`), birleşik etiket köprüsü |
| `:core:ai:api` / `:core:ai:domain` / `:core:ai:provider-*` | `AIProvider.streamComplete` (SSE), `VisionImageAttachment` (`AICapability.VISION`), `VisionAcademicService` (LaTeX/Tablo/Grafik), `SocraticReadingService`, `EmbeddingService`, `OpenAiCompatibleHttpClient` iptal/retry/temperature eşitliği |
| `:feature:reader` | Çalışan `SearchPanel`, `DocumentInspectorDrawer`, `CitationPeekCard`, `ReadAloudController`, `ReadingRulerOverlay`, `ExtendedMarginOverlay`, `ReaderWorkspaceScreen` 2.0 (aynı PDF, ayarlanabilir bölme, PDF+Not Editörü, Belge Sekmeleri) |
| `:feature:library` | Kapak önizlemeli kart/tablo, `LibraryShelves`, `BibliographicMetadataDialog`, `ReadingAnalyticsBanner` + Odak Zamanlayıcı, Çapraz-PDF FTS arama |
| `:feature:annotate` | Gerçek etiket seçici, `MARGIN_NOTE` oluşturma, `HighlightRegionBuilder` ve `MarginNoteLayoutEngine` tam bağlantısı, yetim çapa onarımı, Şekil/Silgi/Kement araçları |
| `:feature:research` | `SynthesisMatrixScreen`, `KnowledgeGraphScreen`, `AcademicTemplatePicker`, zengin `MarkdownMathEditor` (inline + LaTeX + toolbar), `AnnotationRelation` UI, tam `restoreFromJson` |
| `:feature:learning` | Tam `AppStrings` lokalizasyonu, `ImageOcclusionEditorScreen`, `ManualCardCreatorScreen`, `FsrsOptimizerScreen`, `IncrementalReadingTab`, okuyucu/araştırma tek-tık kart oluşturma |
| `:feature:settings` / `:feature:ai-settings` | Uygulama teması, S Pen tuş/hava hareketi ayarları, TTS ses/hız seçici, `domainHint`, Birleşik `.tomevo-backup` + BYOS senkronizasyon ekranı |

### 1.2 Room Şema Evrim Planı (`v6 → v11`)

| Versiyon | Hedef Faz | Şema Değişiklikleri | Migrasyon Garantisi |
|---|---|---|---|
| **v7** | Faz 1 + Faz 2 | `ai_response_cache` yeniden oluşturma (unique `(requestHash, documentId)` + `documentId` indeks), `document_bookmarks`, `document_toc_cache`, `reading_sessions` | Mevcut `v1..v6` verisi sıfır kayıpla taşınır; `Migration6To7Test` |
| **v8** | Faz 3 | `document_metadata` (DOI, arXiv, ISBN, authorsJson, year, venue, citekey, abstract, readingStatus, pinned, domainHint), `library_shelves`, `shelf_documents` | `documents` satırlarına varsayılan `readingStatus = READING/UNREAD` atanır; `Migration7To8Test` |
| **v9** | Faz 4 | `annotations` tablosunda `documentId` nullable yapılması (tablo yeniden oluşturma ile FK korunarak `SET NULL` veya ayrı `standalone_notes` yerine birleşik modelde nullable FK), `figure_excerpts`, `synthesis_matrices`, `matrix_columns`, `matrix_cells` | Tüm mevcut `annotations`, `text_anchors`, `comment_threads`, `annotation_tags`, `collection_items` korunur; `Migration8To9Test` |
| **v10** | Faz 6 | `learning_notes` yeni sütunlar (`noteKind`, `promptFront`, `answerBack`, `formulaLatex`, `imageExcerptId`, `occlusionMasksJson`, `sourceAnnotationId`), `learning_note_tags` (FK → `learning_notes` + `tags`), `incremental_reading_items` | Mevcut `learning_notes.tagsJson` verisi `tags` + `learning_note_tags` içine kayıpsız aktarılır; `Migration9To10Test` |
| **v11** | Faz 7 + Faz 8 | `pdf_page_fts` (`@Fts4`), `pdf_index_status`, `note_embeddings`, `sync_changelog`, `sync_peer_state` | Arka plan indeksleme boş başlar, kullanıcı verisini etkilemez; `Migration10To11Test` |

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

### Faz 7 — Gizlilik Korumalı AI 2.0 (Vision, Streaming, Sokratik Mod), Çok Dilli OCR & Çapraz-PDF Arama

**Amaç:** `core/ai/api` içinde tanımlı ama kullanılmayan `VISION`, `STREAMING`, `STRUCTURED_OUTPUT`, `EMBEDDING` yeteneklerini gizlilik ilkelerini koruyarak hayata geçirmek; çok dilli OCR/sözlük ve tüm kütüphanede çevrimdışı tam metin arama kazandırmak.

#### 7.1 AI Streaming, Sağlayıcı Eşitliği & AICore İyileştirmesi
- `core/ai/api/src/main/java/com/lexpira/core/ai/api/Inference.kt`:
  - `AIInferenceRequest` içine opsiyonel `val imageAttachments: List<AiImageAttachment> = emptyList()` (kırpılmış küçük PNG/JPEG baytları + MIME tipi + boyut limiti ≤1 MB).
  - `AIProvider` içine varsayılan geri dönüşlü `fun streamComplete(request: AIInferenceRequest): Flow<AIStreamEvent>` (`Delta(text)`, `Completed(response)`, `Failed(error)`).
- `core/ai/provider-openai/.../OpenAiCompatibleHttpClient.kt` & `core/ai/provider-evren/.../EvrenHttpClient.kt`:
  - `OpenAiCompatibleHttpClient`: `suspendCancellableCoroutine` ile iptal edilebilir OkHttp çağrısı, sınırlı backoff retry, `request.temperature` aktarımı, boş `systemPrompt` atlanması, SSE (`text/event-stream`) streaming ve multimodal `image_url` / Anthropic `image` blok desteği.
  - `EvrenProvider`: SSE streaming + `/v1/chat/completions` vision mesajı (`qwen3-vl-30b` gibi `VISION` destekli modeller için).
  - `AiSettingsViewModel`: `testChatCompletion()` başarısı sonrası `CapabilityEvidence.CONFIRMED_BY_TEST` kaydı; çift `refresh()` kaldırılması.
- `core/dictionary/.../language/LocalSummaryService.kt`: `SummaryUi.Preview` açılmadan `checkFeatureStatus()` ön kontrolü ve model indirme sırasında gerçek yüzde ilerleme akışı (`Flow<LocalSummaryProgress>`).

#### 7.2 BYOK Vision (Denklem → LaTeX, Tablo → Markdown/CSV, Şekil Yorumlama) & Sokratik Okuma
- `core/ai/domain/src/main/java/com/lexpira/core/ai/domain/VisionAcademicService.kt`:
  - Yalnızca kement (`LassoRegion`) veya `CitationPeekCard` ile kırpılmış küçük görseli işler; gönderim öncesi **kırpılmış görselin kendisini + istemi gösteren zorunlu onay önizlemesi** (`VisionConsentDialog`).
  - 3 yapılandırılmış görev (`VisionTask`):
    1. `EQUATION_TO_LATEX`: Temiz LaTeX kodu + her sembolün bağlamsal açıklaması (kopyala / nota göm / formül kartı yap).
    2. `TABLE_TO_MARKDOWN_CSV`: Yapılandırılmış Markdown tablosu & RFC-4180 CSV (kopyala / Sentez Matrisine aktar).
    3. `FIGURE_EXPLANATION`: Grafik/diyagramın eksenler, eğilimler ve temel bulgu açısından analizi (nota kaydet).
- `core/ai/domain/src/main/java/com/lexpira/core/ai/domain/SocraticReadingService.kt`:
  - `domainHint` (`document_metadata.domainHint` veya AI ayarları varsayılanı) tüm `ExplainWordService` çağrılarına bağlanır.
  - Seçili pasaj için 3 akademik mod: **Sokratik Anlama Soruları** (3 derin soru + gizli ipuçları), **Metodolojik Varsayım & Sınırlılık Analizi**, **Düzey Uyarlama** (Lisans / Lisansüstü / Alan Dışı).

#### 7.3 Çok Dilli On-Device OCR, Taranmış PDF Native Seçimi & Sözlük Genellemesi
- **Çok Dilli OCR (`core/dictionary/.../language/MlKitLanguageTools.kt`):**
  - Latin dışında isteğe bağlı script seçici (`LATIN`, `GREEK_CYRILLIC` / `DEVANAGARI`, `CJK` — Google Play/ML Kit bağımsız script tanıyıcıları lisans ve APK boyutu gözetilerek).
  - `core/pdf/src/main/java/com/lexpira/core/pdf/ConsentGatedPdfOcrProvider.kt`: `androidx.pdf`'nin `OcrProvider` arayüzünü Tomevo'nun ML Kit onay kapısı arkasında uygular ve `PdfView.setOcrProvider(...)` ile bağlar (taranmış PDF'lerde doğrudan metin seçimi + arama!).
- **Çok Dilli Sözlük Genellemesi (`core/dictionary/` & `feature/dictionary/`):**
  - `PackCapability` ve `PackValidator` sabit EN/TR ayrımından genel `(sourceLanguage, targetLanguage)` çiftine geçirilir.
  - `DictionarySheet.kt`, `DictionaryViewModel.kt`, `HoverTranslationOrchestrator.kt` içindeki `targetLanguage == "tr"` sabiti aktif hedef dile (`TranslationLanguageResolver`) bağlanır.
  - Bozuk/eşleşmeyen `app/src/main/assets/dictionary/oewn-en-2025.json` dosyası düzeltilir veya temizlenir.

#### 7.4 Çapraz-PDF Tam Metin İndeksi & Yerel Semantik İlişki Önerisi
- **Room `v10 → v11`:**
  - `pdf_page_fts` (`@Fts4`): `documentId`, `pageIndex`, `documentTitle`, `pageText`.
  - `pdf_index_status`: `documentId (PK, FK CASCADE)`, `contentHash`, `indexedPageCount`, `totalPageCount`, `status` (`PENDING | INDEXING | READY | FAILED`), `updatedAt`.
  - `note_embeddings`: `annotationId (PK, FK CASCADE)`, `modelId`, `dimensions`, `vectorBlob: ByteArray`, `updatedAt`.
- **Arka Plan İndeksleyici (`core/pdf/.../PdfFullTextIndexWorker.kt`):**
  - Yeni PDF içe aktarıldığında düşük öncelikli `WorkManager` göreviyle sayfa metinlerini cihaz içinde çıkarıp `pdf_page_fts`'ye yazar.
  - `LibraryScreen` ve `ResearchNotebookScreen`'de "PDF İçeriğinde Ara" sekmesi — tüm kütüphanede eşleşen sayfaları bağlam parçacığıyla gösterip doğrudan o sayfaya atlatır.
- **Yerel İlişkili Not Önerisi (`core/annotation/.../RelatedNotesEngine.kt`):**
  - Varsayılan: %100 çevrimdışı BM25 / TF-IDF kosinüs benzerliği (tüm not/alıntılar arası).
  - İsteğe bağlı: Kullanıcının kendi yerel Ollama veya BYOK sağlayıcısının `AICapability.EMBEDDING` modeliyle semantik benzerlik (`note_embeddings`).

---

### Faz 8 — Birleşik Yedekleme, Hesapsız Senkronizasyon (BYOS) & Fiziksel Cihaz Kabul Doğrulaması

**Amaç:** Kullanıcının tüm akademik hafızasını tek güvenli arşivle korumak, hesapsız/sunucusuz çoklu cihaz senkronizasyonu sunmak ve Galaxy Tab S10 Ultra üzerinde donanım kabulünü tamamlamak.

#### 8.1 Birleşik `.tomevo-backup` (ZIP) Tam Yedekleme & Geri Yükleme
- `core/common/` veya `app/` altında `UnifiedWorkspaceBackupService`:
  - Mevcut iki ayrı yedeği (`JsonBackupService` + `LearningBackupService`) tek atomik ZIP konteynerinde birleştirir:
    - `manifest.json` (format sürümü, SHA-256 doğrulama özetleri, şifreleme bayrağı)
    - `library_metadata.json` (`documents` metadata + `document_metadata`, `library_shelves`, `document_bookmarks`, `reading_positions`)
    - `ink_strokes.bin` / `ink_strokes.json` (`ink_strokes`, `ink_brush_presets`)
    - `research.json` (tüm anotasyonlar, vurgular, yorumlar, etiketler, koleksiyonlar, ilişkiler, kategoriler, sentez matrisleri)
    - `learning.json` (FSRS preset/deste/not/kart/durum/review_events/incremental_reading/ayarlar)
    - `excerpts/` (`figure_excerpts` görselleri)
    - Opsiyonel: `pdfs/` (kullanıcı isterse kopyalanmış PDF'leri dahil eder)
  - İsteğe bağlı parola tabanlı AES-256-GCM şifreleme (PBKDF2/Argon2 benzeri Android Keystore/JCA türetmesi); API anahtarları asla yedeklenmez.
  - Kuru çalıştırma (dry-run) doğrulama raporu + çatışma politikası (`SKIP_EXISTING | MERGE_NEWEST | REPLACE_ALL`).

#### 8.2 Hesapsız Senkronizasyon (BYOS — Bring Your Own Sync)
- **Room `v11` tabloları:**
  - `sync_changelog`: `changeId (PK)`, `entityType`, `entityId`, `operation` (`UPSERT | DELETE`), `payloadJson`, `hlcTimestamp`, `deviceId`, `synced`.
  - `sync_peer_state`: `peerId (PK)`, `backendType` (`SAF_FOLDER | WEBDAV`), `endpointUri`, `lastSyncedAt`, `lastMergedClock`, `status`.
- **Senkronizasyon Motoru (`SyncEngine`):**
  - **SAF Klasör Sağlayıcısı:** Kullanıcının seçtiği herhangi bir klasöre (Syncthing, Nextcloud, Google Drive yerel klasörü) cihaz bazlı append-only JSONL delta dosyaları (`device-<id>.jsonl`) yazar ve diğer cihazların deltalarını deterministik HLC (Hybrid Logical Clock) zaman damgasıyla birleştirir.
  - **WebDAV Sağlayıcısı (HTTPS):** Kendi Nextcloud/ownCloud/WebDAV sunucusu olan kullanıcılar için Keystore korumalı kimlik bilgileriyle aynı delta formatını senkronize eder.
  - FSRS `review_events` append-only olduğu için birleştirmede olay kaybı yaşanmaz; ardından `Fsrs6Scheduler.replayHistory` ile deterministik durum yeniden hesaplanır!

#### 8.3 Fiziksel Galaxy Tab S10 Ultra & Sürüm Doğrulaması
- `docs/testing/spen-device-test-plan.md` ve `docs/testing/phase-5-device-checklist.md` yeni faz maddeleriyle güncellenir.
- Fiziksel Galaxy Tab S10 Ultra üzerinde S Pen gecikme, avuç içi reddi, Hold-to-Snap, genişletilmiş kenar boşluğu, DeX pencereleme, AICore, Anki Desktop `.apkg`/TSV içe aktarma ve TalkBack erişilebilirliği doğrulanır.
- `tools/release/check_release.sh` (R8, 16 KiB native alignment, lisans kapısı, Lint 0 hata) tam geçişiyle sürüm hazırlanır.

---

## 3. Çapraz Faz Riskleri ve Azaltma Stratejileri

| Risk | Etkilenen Fazlar | Azaltma Stratejisi |
|---|---|---|
| `androidx.pdf:1.0.0-beta01` API değişikliği / `@ExperimentalPdfApi` kırılması | Faz 1, 2, 5, 7 | Tüm `androidx.pdf` çağrıları `:core:pdf` arkasında izole tutulur; `ReaderViewModel`'daki `AndroidxPdfSession` downcast'ı `DocumentSession` arayüzüne taşınır. |
| Room `v6 → v11` migrasyon zincirinde veri kaybı veya FK kırılması | Faz 2, 3, 4, 6, 7 | Her şema artışı ayrı küçük fazda yapılır, `schemas/<N>.json` repoda saklanır ve `v1 → vN` tam zincir `MigrationTest` zorunlu tutulur. |
| Saf-Kotlin PDF katalog/outline okuyucunun egzotik PDF'lerde başarısız olması | Faz 2, 3 | Sıkı boyut/zaman aşımı koruması, tüm hataları yutarak `HeuristicTocExtractor` ve kullanıcı düzenlenebilir künye formuna zarif düşüş. |
| Çok dilli ML Kit OCR veya LaTeX bağımlılıklarının APK boyutunu / lisans kapısını bozması | Faz 4, 7 | Her yeni bağımlılık öncesi lisans kontrolü (`Apache-2.0/MIT/BSD`), OCR script modüllerinin isteğe bağlı veya hafif tutulması, `check_release.sh` ile 16 KiB + lisans doğrulaması. |
| FSRS-6 optimizasyonunun yanlış ağırlık üretmesi | Faz 6 | Minimum ≥400 tekrar eşiği, `Fsrs6Scheduler.validateConfiguration` sınır koruması, yalnızca LogLoss iyileşiyorsa öneri ve tek tıkla `DEFAULT_6_1_0` geri dönüşü. |
| BYOS senkronizasyonda çakışma veya tekrarlanan FSRS olayları | Faz 8 | `review_events` `eventId` idempotent birleştirme + `replayHistory`, varlık bazlı HLC son-yazan-kazanır kuralı ve senkronizasyon öncesi otomatik yerel anlık görüntü. |
