# Tomevo (Lexpira) — Faz Bazlı Görev Listesi (`task.md`)

> Bu görev listesi [implementation_plan.md](implementation_plan.md) belgesindeki mimari kararlarla birebir eşleşir. Her faz küçük, bağımsız derlenebilir ve test edilebilir bir teslimat birimidir; bir sonraki faza geçmeden önce ilgili fazın **Doğrulama (Verification)** maddelerinin tamamı yeşil olmalıdır.

---

## Faz 1 — Çekirdek Stabilizasyon, Gizli Hazinelerin Açılması, Lokalizasyon & Gizlilik Uyumu

### 1.1 Okuyucu İçi Arama Tamiri
- [x] `core/document/.../DocumentEngine.kt`: `SearchHit` içine `bounds: List<PageRect> = emptyList()` ekle.
- [x] `core/pdf/.../AndroidxPdfEngine.kt`: `searchDocument` sonucundaki `PageMatchBounds.bounds` verilerini `SearchHit.bounds` olarak döndür.
- [x] `feature/reader/.../ReaderViewModel.kt`: `250ms` debounce + `searchJob` iptali + `SearchUiState` (`hits`, `activeHitIndex`, `isSearching`) + `nextSearchHit()` / `previousSearchHit()` / `selectSearchHit()` ekle.
- [x] `feature/reader/.../ReaderScreen.kt`: `searchResultCount.value` hatasını `collectAsState()` ile düzelt; `SearchPanel` içine ileri/geri butonları, `aktif / toplam` sayacı ve bağlam önizleme listesi ekle.
- [x] `feature/reader/`: Sayfa üzerinde aktif (turuncu) ve pasif (sarı) arama eşleşmelerini `PdfReaderView.pdfToView` ile çizen `SearchMatchOverlay` ekle.

### 1.2 Kütüphane, Okuyucu & PDF Export Hataları
- [x] `core/database/.../DocumentDao.kt` & `core/document/.../DefaultDocumentRepository.kt`: `LibrarySort.PROGRESS_DESC` sıralamasını gerçek ilerleme oranına göre uygula.
- [x] `core/database/.../DocumentDao.kt` & `DefaultDocumentRepository.kt`: Kütüphane aramasına `reading_positions` join'i ve aktif sıralama desteği ekle (arama sırasında `%0` sıfırlanmasını gider).
- [x] `core/document/.../DefaultDocumentRepository.kt`: İçe aktarmada SHA-256 `contentHash` / `sourceUri` ile kopya PDF kontrolü ekle.
- [x] `feature/library/.../LibraryScreen.kt`: Belge silmede etkilenen veri özetli onay diyaloğu ve `OpenMultipleDocuments` çoklu PDF içe aktarma ekle.
- [x] `app/src/main/AndroidManifest.xml` & `MainActivity.kt`: `ACTION_SEND` (`application/pdf`) desteği ekle; `handleViewIntent` içinde `prefs.copyImportedDocuments` tercihine uy ve hataları kullanıcıya göster.
- [x] `feature/reader/.../ReaderViewModel.kt` & `ReaderScreen.kt`: Açılışta `position.pageOffsetFraction` konumunu geri yükle; `PasswordPrompt` için `PasswordVisualTransformation` ekle; global görünüm değişikliklerini reaktif dinle ve `AppearancePicker`'a "Genel varsayılana sıfırla" ekle.
- [x] `core/pdf/.../TextMarkPdfExportService.kt` & `AnnotationExportService.kt`: `PdfWriteHandle.close()` çağrısını `try / finally` içine al; isteğe bağlı `password: String?` ile şifreli PDF dışa aktarımını destekle.
- [x] `feature/settings/.../SettingsScreen.kt`: "Hakkında & Gizlilik" bağlantısını doğru bölüme taşı; `.selectableGroup()` kapsamını yalnızca radyo listesine daralt.

### 1.3 Kodda Hazır Ama UI'a Bağlanmamış Altyapıları Açmak
- [x] `feature/annotate/.../TextAnnotationLayers.kt`: `HighlightCanvas` çizimini `HighlightRegionBuilder.mergeQuads` + `resolveOverlaps` üzerinden geçir; `HighlightSemantic.CUSTOM` ile özel alt-çizgi/üstü-çizili rengini UI'da aç.
- [x] `feature/reader/.../ReaderScreen.kt` & `ContextualAnnotationToolbar.kt`: `onMarginNote` aksiyonunu `textAnnotationViewModel.marginNoteSelection()` çağrısına bağla; `onAddTag` için gerçek `QuickTagPickerSheet` ekle; metin işaretleri için dokunmatik Geri Al / Yinele butonları ekle.
- [x] `feature/annotate/.../MarginNotesPanel.kt`: `MarginNoteLayoutEngine` çıktısındaki `placement.top` ve `isVirtual` yerleşimini uygula (`Float.NaN` görünmeyen sayfa korumasıyla).
- [x] `core/annotation/.../AnnotationModule.kt`, `MarginNotesPanel.kt`, `ResearchNotebookScreen.kt`: `DefaultAnchorHistoryRepository` bağla; `AnchorResolver` ile yetim/belirsiz çapa rozetini ve `reanchorToCurrentSelection()` onarım akışını UI'a bağla.
- [x] `core/ink/.../InkOverlayView.kt`: Kement 4 köşe tutamacına dokunma algılama ve `AnnotationViewModel.resizeSelection()` bağlantısı ekle.
- [x] `feature/research/.../ResearchNotebookViewModel.kt` & `ExportCoreAdapter.kt`: `restoreFromJson` içinde `tagAssignments`, `collectionMemberships`, `commentThreads`, `comments` ve `categories` verilerini orijinal ID'leriyle geri yükle; dışa aktarmaya kategorileri ve isteğe bağlı vurguları dahil et.
- [x] `core/annotation/.../DefaultCommentThreadRepository.kt` & `NotebookReducer.kt`: Yorum ekleme/düzenleme işlemlerini `ResearchIndexer` ile `research_fts`'ye indeksle; arama sonuç satırlarında not başlığını göster.
- [x] `feature/research/.../ResearchNotebookScreen.kt`: `FilterSheet` belge listesi ve tarih filtresi durum hatalarını düzelt; `TagsCollectionsPanel`, `NoteCategory` yönetimi ve `AnnotationRelation` temel görüntüleme/ekleme arayüzünü bağla (`ResearchModels.kt` `allowsCycles` tutarlılığını düzelt).

### 1.4 Öğrenme Stüdyosu Düzeltmeleri & Tam Lokalizasyon
- [x] `core/common/.../AppStrings.kt`, `StringsEn.kt`, `StringsTr.kt`: `LearningStrings` ekle ve `:feature:learning` ekranlarındaki tüm sabit İngilizce metinleri `LocalAppStrings.current` üzerinden bağla.
- [x] `feature/learning/.../StudySessionViewModel.kt` & `StudySessionScreen.kt`: Yazılı cevap değerlendirmesini `sourceLanguage` ile düzelt; cevap metin alanı odaklıyken `onPreviewKeyEvent` tek harfli kısayollarını bastır.
- [x] `core/learning/.../LearningSessionManager.kt`: Günlük `newCardsPerDay` limitini aynı `studyDay` içindeki önceki oturumlardan düş; `completedToday` sayımını deste bazlı yap; `OVERDUE_FIRST` gerçek gecikme oranıyla sırala.
- [x] `core/learning/.../RoomLearningRepositories.kt`: `convertCaptureToNoteAndCards` sırasında `text_anchors.extractionMethod` (`OCR_TEXT`) ve `partOfSpeech` alanlarını koru.
- [x] `feature/learning/ui/`: `MyVocabularyTab` eksik 4 filtresini (Belge, Dil Çifti, Alan, Etiket), `CardEditorScreen` POS seçicisi ve eksik 3 `AiCardAssistTask` butonunu, `DecksTab` arşivlemeyi, `InsightsTab` `frequentLapseCards` + `practiceAttemptsByMode` bölümlerini, Ayarlar ekranında sessiz saat/sıklık/TTS/REPLACE_ALL seçeneklerini bağla.
- [x] `core/learning/.../StudyReminderWorker.kt`: `@HiltWorker` singleton DB kullanımına geç ve bildirim tıklamasına `Routes.VOCABULARY` deep-link'i ekle.
- [x] `feature/dictionary/.../VocabularyScreen.kt`: Eski Faz 4 SM-2 tekrar arayüzünü Faz 5 Öğrenme Stüdyosu yönlendirmesine çevir.

### 1.5 Gizlilik & AI Sözleşmesi Uyumlaştırması
- [x] `core/database/` & `DefaultDocumentRepository.kt`: Belge silindiğinde `aiResponseCache.clearForDocument(documentId)` çağır (ve `ai_response_cache` indeksini Faz 2 v7 migrasyonunda `(requestHash, documentId)` olarak güncellemeye hazırla).
- [x] `feature/ai-settings/.../AiSettingsViewModel.kt`, `DictionaryLanguageActions.kt`, `TranslationViewModel.kt`, `HoverTranslationOrchestrator.kt`, `RegionOcrSheet.kt`: Anahtar/sağlayıcı kaydında sessiz `rememberConsent`/`sendSelectedTextOnly` değişimini kaldır; onay kutusu varsayılanını `false` yap; tüm inline ML Kit etkinleştirmelerini standart teşhis bilgilendirme diyaloğundan geçir.
- [x] `feature/reader/.../ReaderViewModel.kt` & `core/ai/domain/.../ExplainWordService.kt`: `prefs.contextLengthChars` sınırını gerçekten uygula (`1500` taban zorlamasını kaldır) ve `effectiveModelIdFor()` kullan.
- [x] `app/src/main/assets/legal/privacy.txt`, `docs/security/ai-data-privacy.md`, `StringsEn.kt`, `StringsTr.kt`, `AiSettingsScreen.kt`: `HttpWebLexicalLookupClient` bildirimini ekle, `hoverPreviewSubtitle` metnini düzelt, `strings.language` kontrolünü kullan.

### Doğrulama (Verification) — Faz 1
- [x] Yeni/güncellenmiş birim ve UI testleri yaz: `SearchPanel` ileri/geri/vurgulama, `LibrarySort.PROGRESS_DESC`, `pageOffsetFraction` geri yükleme, `restoreFromJson` tam kurtarma, `StudySessionScreen` klavye/dil düzeltmesi, gizlilik onay/önbellek testleri.
- [x] `./gradlew testDebugUnitTest` çalıştır ve tüm modüllerde 0 hata ile geçmesini doğrula.
- [x] `./gradlew :app:lintDebug` ve `./gradlew :app:assembleDebug` çalıştır (0 lint hatası, temiz APK).
- [x] Türkçe (`AppLanguage.TURKISH`) ve İngilizce (`AppLanguage.ENGLISH`) modlarında `:feature:learning` ekranlarında eksik çeviri kalmadığını testle doğrula (`AppStringsTest` + Compose UI testi).

---

## Faz 2 — Okuyucu Gezinme, Düzen Modları, Görsel-Korumalı Görünüm & Çevrimdışı Sesli Okuma

### 2.1 Room Şeması `v6 → v7`
- [ ] `core/database/entity/ReaderNavEntities.kt` & `dao/`: `DocumentBookmarkEntity`, `DocumentTocCacheEntity`, `ReadingSessionEntity` ve DAO'larını ekle; `AiCacheEntity` indeksini `UNIQUE(requestHash, documentId)` yap.
- [ ] `core/database/Migrations.kt`, `LexpiraDatabase.kt`, `DatabaseModule.kt`: `MIGRATION_6_7` yaz, `version = 7` yap ve `schemas/.../7.json` şemasını üret.

### 2.2 PDF Outline Okuyucu, Belge İnceleme Çekmecesi & Hızlı Sayfa Atlama
- [ ] `core/pdf/.../PdfCatalogParser.kt` & `HeuristicTocExtractor.kt`: Saf-Kotlin salt-okunur PDF `/Outlines` okuyucu ve outline olmayan PDF'ler için başlık sezgisel çıkarıcısı yaz; `document_toc_cache` ile önbellekle.
- [ ] `core/pdf/.../PdfThumbnailGenerator.kt`: Disk önbellekli (`cacheDir/thumbnails/`) arka plan sayfa küçük resmi üreticisi yaz.
- [ ] `feature/reader/.../DocumentInspectorDrawer.kt`: 4 sekmeli çekmece (İçindekiler, Rozetli Sayfa Küçük Resimleri, Yer İmleri CRUD, Filtreli İşaret Özeti + "Sadece İşaretlediklerimi Oku / Highlight Digest" görünümü).
- [ ] `feature/reader/`: Tıklanabilir `Sayfa X / Y` hapı, `GoToPageDialog` (`Ctrl+G`), `Ctrl+B` yer imi kısayolu ve önizlemeli `FilmstripScrubber` ekle.

### 2.3 PDF İçi Bağlantılar & Navigasyon Yığını
- [ ] `core/document/.../DocumentEngine.kt` & `core/pdf/.../AndroidxPdfEngine.kt`: `DocumentSession.pageLinks(pageIndex)` sözleşmesini `PdfDocument.getPageLinks()` ile uygula.
- [ ] `core/pdf/.../PdfReaderView.kt` & `feature/reader/.../NavigationHistoryStack.kt`: `PdfView.LinkClickListener` bağlantısı, dış link onay diyaloğu, iç `GoTo` zıplama, yüzen `"← Sayfa X'e dön"` hapı ve `Alt+Sol / Alt+Sağ` kısayollarını ekle.

### 2.4 Okuma Düzenleri & Görünüm 2.0
- [ ] `core/common/.../UserPreferences.kt`, `PdfReaderView.kt`, `ReaderViewModel.kt`: `ReaderLayoutMode` (`SINGLE_CONTINUOUS`, `TWO_PAGE_SPREAD` via `pagesPerRow = 2`, `TWO_PAGE_COVER_FIRST`), `lockHorizontalPan`, gerçek `Fit Width`/`Fit Page` ve canlı yakınlaştırma yüzdesi ekle.
- [ ] `feature/reader/`: Metin sınırlarından akıllı kenar kırpma / iki sütun odaklama (Column Snap) ve yan tablolar için `RotatedPageInspectDialog` (90° döndürülebilir yüksek DPI inceleme) ekle.
- [ ] `core/document/.../ReadingAppearance.kt` & `core/pdf/.../LuminanceAwareThemeProcessor.kt`: Hue-korumalı karanlık `ColorMatrix` modu, `ID_SAGE_GREEN` düzeltmesi ve basılı tutarak "Orijinal Renk Önizleme (Peek Original)" özelliği ekle.
- [ ] `feature/reader/` & `feature/settings/`: Tek dokunuşla Tam Ekran (Immersive Mode), sadeleştirilmiş adaptif TopAppBar, ayarlanabilir `ReadingRulerOverlay`, `appThemeMode` (`SYSTEM | LIGHT | DARK`) ve otomatik gece PDF teması geçişi ekle.

### 2.5 Okuyucu İçi Çevrimdışı Sesli Okuma (Read-Aloud TTS)
- [ ] `core/learning/.../PronunciationService.kt` & `feature/dictionary/LocalSpeech.kt`: Tek paylaşılan çevrimdışı TTS servisinde birleştir; hız ve ses seçimlerini kalıcı yap.
- [ ] `core/common/.../PdfTextCleaner.kt` & `feature/reader/.../ReadAloudController.kt`: Sesli okuma metin temizleyici, cümle bazlı sayfa vurgusu, otomatik sayfa çevirme, alt mini oynatıcı çubuğu ve `MediaSession` kilit ekranı kontrolü ekle.

### Doğrulama (Verification) — Faz 2
- [ ] `Migration6To7Test` + tam `v1 → v7` migrasyon zinciri testi yaz ve doğrula.
- [ ] `PdfCatalogParserTest`, `NavigationHistoryStackTest`, `LuminanceAwareThemeProcessorTest` (`ID_SAGE_GREEN` dahil), `ReadAloudControllerTest` ve `DocumentInspectorDrawer` Compose UI testlerini yaz.
- [ ] `./gradlew :core:database:testDebugUnitTest :core:pdf:testDebugUnitTest :core:document:testDebugUnitTest :feature:reader:testDebugUnitTest` ve `./gradlew testDebugUnitTest :app:lintDebug` çalıştır (0 hata).
- [ ] API 37 emülatörde çift sayfa düzeni, TOC/yer imi çekmecesi, iç link geri dönüş hapı, tam ekran geçişi ve hue-korumalı karanlık modu görsel olarak kontrol et.

---

## Faz 3 — Kütüphane 2.0, Bibliyografya, Atıf Motoru & Split Workspace 2.0

### 3.1 Room Şeması `v7 → v8`
- [ ] `core/database/entity/BibliographyEntities.kt` & `dao/`: `DocumentMetadataEntity`, `LibraryShelfEntity`, `ShelfDocumentEntity` ve DAO'larını ekle.
- [ ] `core/database/Migrations.kt`, `LexpiraDatabase.kt`, `DatabaseModule.kt`: `MIGRATION_7_8` yaz, `version = 8` yap ve `schemas/.../8.json` şemasını üret.

### 3.2 Kütüphane 2.0 & Suçluluksuz Okuma Analitiği
- [ ] `feature/library/.../LibraryScreen.kt` & `LibraryViewModel.kt`: `PdfThumbnailGenerator` ile kapak küçük resmi gösterimi, Izgara ↔ Kompakt Akademik Tablo görünüm geçişi, belge yeniden adlandırma ve çoklu seçim toplu işlemleri (rafa taşı, durum değiştir, BibTeX dışa aktar, sil).
- [ ] `feature/library/`: Proje/Ders Rafları CRUD (`library_shelves`), Okuma Durumu (`TO_READ`, `READING`, `COMPLETED`, `PINNED`) filtreleri ve `@citekey` / yazar / yıl araması ekle.
- [ ] `feature/reader/` & `feature/library/`: `reading_sessions` kaydı, belge başına tahmini kalan süre göstergesi ve opsiyonel Pomodoro / Derin Okuma zamanlayıcısı ekle.

### 3.3 Bibliyografya, DOI/arXiv Çözümleme & Atıf Motoru
- [ ] `core/document/.../bibliography/IdentifierExtractor.kt`: PDF ilk 2 sayfası + `PdfCatalogParser` `/Info`/XMP alanlarından çevrimdışı DOI / arXiv / ISBN çıkarıcı yaz.
- [ ] `core/document/.../bibliography/RemoteMetadataResolver.kt`: Açık kullanıcı onayıyla (yalnızca DOI/arXiv ID göndererek) Crossref, arXiv ve OpenAlex üzerinden künye çekme + önizleme/onay diyaloğu ekle.
- [ ] `core/document/.../bibliography/BibTexRisCodec.kt`: `.bib` (BibTeX) ve `.ris` dışa aktarma + Zotero/Mendeley `.bib` içe aktarma/eşleştirme yaz.
- [ ] `core/annotation/.../export/AcademicCitationStyles.kt`: `CitationStyle` uygulamaları — APA 7, IEEE, MLA 9, Chicago, Harvard, Vancouver, BibTeX ve Obsidian/Logseq Markdown (YAML frontmatter + `[[wiki-link]]` + `tomevo://doc/{id}#page={p}`) ekle; atıf biçimi seçiciyi `NoteDetailCard`, `LibraryScreen` ve `ResearchExportDialog`'a bağla.

### 3.4 Citation & Figure Peek + Split Workspace 2.0
- [ ] `feature/reader/.../CitationPeekResolver.kt` & `CitationPeekCard.kt`: `[14]`, `(Author, 2023)`, `Fig. 3`, `Table 2`, `Eq. (7)` referansları için hedef sayfa kaynakça metni veya filtresiz kırpılmış şekil önizleme kartı ("Yan Panelde Aç" ve "Nota Kırp" aksiyonlarıyla) ekle.
- [ ] `feature/reader/.../ReaderWorkspaceScreen.kt`: Aynı PDF'i iki panelde açma kısıtını kaldır + "Aynı Makaleyi Yan Panelde Aç" kısayolu ekle.
- [ ] `feature/reader/.../ReaderWorkspaceScreen.kt`: Sürüklenebilir bölme ayırıcısı (`30/70` – `70/30`), gerçek belge başlıkları, senkronize kaydırma (Sync Scroll), **PDF + Canlı Araştırma Not Editörü yan yana modu** ve üstte açık Belge Sekmeleri (`Ctrl+1..5`, `Ctrl+W`) ekle.

### Doğrulama (Verification) — Faz 3
- [ ] `Migration7To8Test` + `v1 → v8` zincir testi yaz ve doğrula.
- [ ] `IdentifierExtractorTest`, `RemoteMetadataResolverTest` (`MockWebServer` ile — PDF içeriği gönderilmediğini doğrulayan gizlilik testi dahil), `BibTexRisCodecTest`, `AcademicCitationStylesTest` (APA/IEEE/MLA/Chicago/Obsidian altın vektör testleri), `CitationPeekResolverTest` ve `WorkspaceIsolationTest` genişletmelerini yaz.
- [ ] `./gradlew testDebugUnitTest :app:lintDebug :app:assembleDebug` çalıştır (0 hata).
- [ ] Emülatörde geniş ekranda (`>= 1000dp`) aynı PDF çift panel, ayarlanabilir ayırıcı ve PDF + Not Editörü yan yana akışını doğrula.

---

## Faz 4 — Araştırma Çalışma Alanı 2.0: Sentez Notları, Sentez Matrisi, Bilgi Grafiği & Zengin Editör

### 4.1 Room Şeması `v8 → v9`
- [ ] `core/database/entity/AnnotationEntities.kt` & `SynthesisEntities.kt`: `annotations.documentId` sütununu nullable yap; `FigureExcerptEntity`, `SynthesisMatrixEntity`, `MatrixColumnEntity`, `MatrixCellEntity` ve DAO'larını ekle.
- [ ] `core/database/Migrations.kt`, `LexpiraDatabase.kt`, `DatabaseModule.kt`: `MIGRATION_8_9` yaz (tüm mevcut anotasyon, çapa, yorum, etiket ve koleksiyon verilerini koruyarak), `version = 9` yap ve `schemas/.../9.json` şemasını üret.

### 4.2 Bağımsız Sentez Notları & Şekil Kırpma Gömme
- [ ] `core/annotation/.../DefaultAnnotationRepository.kt` & `ResearchNotebookScreen.kt`: `documentId == null` olan bağımsız `SYNTHESIS_NOTE` kaydına izin ver; "Yeni Sentez Notu" oluşturma akışı ekle.
- [ ] `core/annotation/.../FigureExcerptRepository.kt`, `RegionOcrSheet.kt`, `CitationPeekCard.kt`: Kement/şekil kırpmalarını `filesDir/excerpts/` içine kaydedip notlara `![caption](excerpt://<id>)` sözdizimiyle (tıklanabilir PDF kaynağıyla) gömme desteği ekle.

### 4.3 Literatür Sentez Matrisi
- [ ] `feature/research/matrix/SynthesisMatrixViewModel.kt` & `SynthesisMatrixScreen.kt`: Makale satırları × özelleştirilebilir akademik sütunlar tablosu, hücre düzenleme, bağlı vurgu bağlantıları ve Markdown / CSV / LaTeX `tabular` dışa aktarma ekle.
- [ ] `feature/annotate/.../ContextualAnnotationToolbar.kt` & `ReaderScreen.kt`: "Matrise Gönder" aksiyonunu ekle.

### 4.4 Argüman & Bilgi Grafiği, Backlinks & Akademik Şablonlar
- [ ] `feature/research/graph/KnowledgeGraphViewModel.kt` & `KnowledgeGraphScreen.kt`: Compose `Canvas` tabanlı yakınlaştırılabilir `AnnotationRelation` düğüm grafiği (renk kodlu `SUPPORTS`/`CONTRADICTS`/`EXPLAINS`/`DERIVED_FROM`/`REFERENCES`), ilişki ekle/sil ve düğüm önizleme paneli ekle.
- [ ] `feature/research/`: `[[` yazınca not/belge otomatik tamamlama, kaydetmede otomatik `REFERENCES` ilişki senkronizasyonu ve `NoteDetailCard` altında "Geri Bağlantılar (Backlinks)" bölümü ekle.
- [ ] `feature/research/.../AcademicNoteTemplates.kt`: Keshav 3-Pass, IMRaD, PICO ve CASP şablon seçicisini `NoteEditorScreen`'e ekle.

### 4.5 Zengin Akademik Markdown & LaTeX Editörü
- [ ] `feature/research/.../RichAcademicMarkdown.kt`: H1–H3, kalın/italik/üstü çizili/satır içi kod, etkileşimli kontrol listesi (`- [ ]`), Markdown tabloları, yerel `excerpt://` görsel gömme ve çevrimdışı `$...$` / `$$...$$` matematik formül görselleştirme ekle.
- [ ] `feature/research/.../NoteEditorScreen.kt`: Üst biçimlendirme araç çubuğu (`H1/H2`, `B`, `I`, `Liste`, `Görev`, `Tablo`, `Formül`, `[[Bağlantı]]`, `Şekil`, `Şablon`) ekle.

### Doğrulama (Verification) — Faz 4
- [ ] `Migration8To9Test` + `v1 → v9` zincir testi yaz (mevcut belge anotasyonları + bağımsız sentez notu birlikte doğrulanmalı).
- [ ] `SynthesisMatrixExportTest` (Markdown/CSV/LaTeX `tabular`), `WikiLinkSyncTest`, `KnowledgeGraphBuilderTest` ve `RichAcademicMarkdownTest` birim/UI testlerini yaz.
- [ ] `./gradlew testDebugUnitTest :app:lintDebug` ve `tools/release/check_release.sh` lisans kapısı kontrolünü çalıştır (0 hata, 0 GPL/AGPL uyarısı).

---

## Faz 5 — S Pen & Mürekkep 2.0: Geometrik Şekiller, Genişletilmiş Kenar Boşluğu & Birleşik PDF Export

### 5.1 Hold-to-Snap Şekiller & Düz Vurgulayıcı
- [ ] `core/ink/.../ShapeSnapRecognizer.kt`: `400ms` sabit tutma algılamasıyla düz çizgi, ok, dikdörtgen, elips ve kenar parantezi (`]`/`[`) tanıma + temiz `InkStroke` yeniden örneklemesi yaz.
- [ ] `core/ink/.../InkOverlayView.kt` & `feature/annotate/.../AnnotationToolbar.kt`: Hold-to-Snap ayarı ve vurgulayıcı için "Düz Satır Kilidi" toggle'ı ekle.

### 5.2 Genişletilmiş Sanal Kenar Boşluğu (Extended Virtual Margin)
- [ ] `core/ink/.../ExtendedMarginGeometry.kt`, `CompletedStrokesView.kt`, `InkOverlayView.kt`: PDF sayfasının sağına/soluna sanal kenar şeridi (`0%`, `25%`, `40%`, düz/çizgili/noktalı arka plan) ve `PdfPageSpace` taşma koordinat desteği ekle.
- [ ] `feature/reader/`: Belge bazlı sanal kenar boşluğu toggle'ı ve görünüm yerleşimi ekle.

### 5.3 Gelişmiş Silgi, Kalem Stüdyosu & Sayfalar Arası Kement
- [ ] `core/ink/.../PartialStrokeEraser.kt`: `EraserMode.PARTIAL` segment bölme algoritması + tek atomik `InkHistoryManager` geri alma desteği + `eraserHighlighterOnly` filtresi + silgi çapı kaydırıcısı (`8..48dp`) ekle.
- [ ] `feature/annotate/.../AnnotationToolbar.kt` & `InkOverlayView.kt`: HSV/Hex özel renk seçici, gelişmiş uç ayarları (`slantDegrees`, `pinch`, `tipScaleX/Y`), kement döndürme tutamacı ve `InkClipboard` sayfalar arası Kes/Kopyala/Yapıştır ekle.

### 5.4 S Pen Donanım Özelleştirme & Birleşik PDF Dışa Aktarma
- [ ] `core/common/.../UserPreferences.kt`, `feature/settings/`, `core/ink/InkOverlayView.kt`: `SPenButtonAction` özelleştirme ayarı, Android 14+ `PointerIcon` hover işaretçisi, DeX sağ tık menüsü ve güvenli yetenek kontrollü `SpenAirActionBridge` ekle.
- [ ] `core/pdf/.../UnifiedPdfExportService.kt` & `feature/reader/`: Mürekkep (vektör/damga/yok), metin vurguları, alt/üstü çizgi yaklaşımları, genişletilmiş kenar ve sayfa aralığı seçimli tek birleşik PDF dışa aktarma diyaloğu ekle.

### Doğrulama (Verification) — Faz 5
- [ ] `ShapeSnapRecognizerTest`, `PartialStrokeEraserTest` (segment bölme + undo/redo bütünlüğü), `ExtendedMarginGeometryTest`, `InkClipboardTest` ve `UnifiedPdfExportServiceTest` (never-overwrite-source + şifreli PDF dahil) yaz.
- [ ] `./gradlew :core:ink:testDebugUnitTest :core:input:testDebugUnitTest :core:pdf:testDebugUnitTest :feature:annotate:testDebugUnitTest` ve `./gradlew testDebugUnitTest :app:lintDebug` çalıştır (0 hata).
- [ ] Mevcut `InkPipelineEnhancementsTest` ve `LassoBugFixesTest` regresyonlarını yeşil doğrula.

---

## Faz 6 — Birleşik FSRS-6 Öğrenme Ekosistemi, Kavramsal Kartlar, Image Occlusion & Artımlı Okuma

### 6.1 Room Şeması `v9 → v10`
- [ ] `core/database/entity/LearningEntities.kt`: `learning_notes` tablosuna `noteKind`, `promptFront`, `answerBack`, `formulaLatex`, `imageExcerptId`, `occlusionMasksJson`, `sourceAnnotationId` ekle; `LearningNoteTagEntity` (`learning_note_tags`) ve `IncrementalReadingItemEntity` (`incremental_reading_items`) ekle.
- [ ] `core/database/Migrations.kt`, `LexpiraDatabase.kt`, `DatabaseModule.kt`: `MIGRATION_9_10` yaz (`tagsJson` → `tags` + `learning_note_tags` veri aktarımı dahil), `version = 10` yap ve `schemas/.../10.json` şemasını üret.
- [ ] `core/annotation/.../ResearchModels.kt`: `RefType.LEARNING_NOTE` ekle ve `DefaultResearchLinkRepository` içinde doğrula.

### 6.2 Okuyucu & Araştırma → FSRS Tek Tık Köprüsü
- [ ] `feature/reader`, `feature/annotate`, `feature/research`, `feature/dictionary`: `LearningCaptureBridge` bağlantısıyla vurgu, kenar notu, yorum, AI açıklaması, bölge OCR ve araştırma notundan tek tıkla "FSRS Kartı Oluştur" (deste seçici + isteğe bağlı AI `PROPOSE_CARDS_FROM_NOTE`) ekle.
- [ ] `feature/reader/` & `feature/dictionary/`: Kelime kaydında "Doğrudan FSRS Kartı Oluştur" (varsayılan açık) seçeneğini ekle.
- [ ] `core/dictionary/.../VocabularySourceResolver.kt`: `vocabulary_captures` silinse bile `learning_notes.documentAnchorId` / `sourceAnnotationId` üzerinden kaynak çözümlemesi yap.
- [ ] `feature/learning/ui/`: `VocabularyStudioScreen`'e manuel "Yeni Kart Ekle" (`FAB`) akışı ekle; birleşik `tags` tablosuyla etiket filtreleme/yönetimi senkronize et.

### 6.3 Kavramsal Kart Tipleri & S Pen Image Occlusion
- [ ] `core/learning/.../domain/LearningModels.kt` & `CardTemplateRenderer.kt`: `CONCEPT_QA`, `MULTI_CLOZE_PASSAGE`, `FORMULA_RECALL`, `IMAGE_OCCLUSION_ONE`, `IMAGE_OCCLUSION_ALL` kart tiplerini ve render mantığını ekle.
- [ ] `feature/learning/ui/ImageOcclusionEditorScreen.kt`: Kırpılan PDF diyagramı üzerinde S Pen/dokunma ile dikdörtgen maske çizme, gruplama, etiketleme ve çoklu FSRS kart üretme ekranı; `StudySessionScreen`'de görsel örtme ön/arka yüz çizimi ekle.

### 6.4 Cihaz İçi FSRS-6 Optimizasyonu, Artımlı Okuma & `.apkg`
- [ ] `core/learning/.../scheduler/Fsrs6ParameterOptimizer.kt` & `WorkloadSimulator.kt`: `review_events` geçmişinden (≥400 tekrar korumalı) 21 FSRS-6 parametresi cihaz içi optimizasyonu, LogLoss/RMSE raporu ve 90 günlük hedef tutma oranı yük simülatörü yaz.
- [ ] `feature/learning/ui/`: Çoklu `SchedulerPreset` oluşturma/deste atama UI'ı ve `FsrsOptimizerScreen` ekle.
- [ ] `core/learning/.../IncrementalReadingRepository.kt` & `feature/learning/ui/IncrementalReadingTab.kt`: `TO_REVIEW` / `QUESTION` notları ve pasajlar için öncelik/aralık tabanlı Artımlı Okuma kuyruğu ekle.
- [ ] `core/learning/.../interoperability/anki/ApkgCodec.kt`: Medya + görsel örtme dahil `.apkg` dışa aktarma ve `.apkg` / Anki headered TSV içe aktarma ekle.

### Doğrulama (Verification) — Faz 6
- [ ] `Migration9To10Test` (`tagsJson` → `learning_note_tags` kayıpsız aktarım + `v1 → v10` zinciri) yaz ve doğrula.
- [ ] `ImageOcclusionCardTest`, `MultiClozePassageTest`, `Fsrs6ParameterOptimizerTest` (sentetik tekrar loguyla LogLoss iyileşmesi + sınır doğrulaması), `IncrementalReadingTest`, `ApkgCodecRoundTripTest` ve `LearningPerformanceBenchmarkTest` (10.000 kart performans kapısı) çalıştır.
- [ ] `./gradlew :core:learning:testDebugUnitTest :feature:learning:testDebugUnitTest` ve `./gradlew testDebugUnitTest :app:lintDebug` çalıştır (0 hata).

---

## Faz 7 — Gizlilik Korumalı AI 2.0 (Vision, Streaming, Sokratik Mod), Çok Dilli OCR & Çapraz-PDF Arama

### 7.1 AI Streaming, Sağlayıcı Eşitliği & AICore İyileştirmesi
- [ ] `core/ai/api/.../Inference.kt`: `AiImageAttachment` (≤1 MB kırpılmış görsel) ve `AIProvider.streamComplete(request): Flow<AIStreamEvent>` ekle.
- [ ] `core/ai/provider-openai/.../OpenAiCompatibleHttpClient.kt` & `core/ai/provider-evren/.../EvrenHttpClient.kt`: `OpenAiCompatibleHttpClient` iptal edilebilir çağrı + sınırlı retry + `temperature` + boş `systemPrompt` düzeltmesi; her iki sağlayıcıda SSE streaming ve multimodal vision mesaj desteği ekle.
- [ ] `feature/ai-settings/.../AiSettingsViewModel.kt`: `testChatCompletion()` sonrası `CapabilityEvidence.CONFIRMED_BY_TEST` kaydet, çift `refresh()` çağrısını kaldır.
- [ ] `core/dictionary/.../LocalSummaryService.kt` & `ReaderScreen.kt`: `SummaryUi.Preview` açılışında `checkFeatureStatus()` ön kontrolü ve model indirme yüzde çubuğu ekle.

### 7.2 BYOK Vision (LaTeX / Tablo / Grafik) & Sokratik Okuma
- [ ] `core/ai/domain/.../VisionAcademicService.kt` & `feature/reader/RegionOcrSheet.kt`: Kırpılmış küçük görselin açık önizleme/onay diyaloğu (`VisionConsentDialog`) ile `EQUATION_TO_LATEX`, `TABLE_TO_MARKDOWN_CSV` ve `FIGURE_EXPLANATION` akışlarını bağla (çıktıyı nota, Sentez Matrisine veya Formül Kartına tek tıkla aktarma).
- [ ] `core/ai/domain/.../SocraticReadingService.kt` & `ExplainWordService.kt`: `document_metadata.domainHint` aktarımını bağla; Sokratik Anlama Soruları, Metodolojik Sınırlılık Analizi ve Düzey Uyarlama modlarını `ExplanationCard`'a ekle (SSE streaming ile).

### 7.3 Çok Dilli OCR, Taranmış PDF Native Seçimi & Sözlük Genellemesi
- [ ] `core/dictionary/.../MlKitLanguageTools.kt`: İsteğe bağlı Latin-dışı on-device OCR script seçici (Yunanca/Kiril/Devanagari/CJK, lisans ve boyut kontrollü) ekle.
- [ ] `core/pdf/.../ConsentGatedPdfOcrProvider.kt` & `PdfReaderView.kt`: Onay kapılı `OcrProvider` uygulamasını `PdfView.setOcrProvider(...)` ile bağlayarak taranmış PDF'lerde yerel metin seçimi ve arama sağla.
- [ ] `core/dictionary/` & `feature/dictionary/`: `PackCapability` / `PackValidator` ve UI `targetLanguage == "tr"` sabitini tüm `SupportedLanguages` dillerine genelleştir; kırık `app/src/main/assets/dictionary/oewn-en-2025.json` dosyasını düzelt veya temizle.

### 7.4 Çapraz-PDF Tam Metin İndeksi & Yerel Semantik İlişki Önerisi
- [ ] `core/database/`: Room `v10 → v11` migrasyonu (`pdf_page_fts`, `pdf_index_status`, `note_embeddings`, `sync_changelog`, `sync_peer_state` — Faz 8 tablolarıyla birlikte tek temiz `MIGRATION_10_11` veya v11/v12), `schemas/.../11.json` üret.
- [ ] `core/pdf/.../PdfFullTextIndexWorker.kt`: Arka plan `WorkManager` cihaz içi sayfa metni indeksleyici + `LibraryScreen` & `ResearchNotebookScreen` "PDF İçeriğinde Ara" sekmesi ekle.
- [ ] `core/annotation/.../RelatedNotesEngine.kt`: Çevrimdışı BM25/TF-IDF ilişkili not önerisi + opsiyonel yerel Ollama / BYOK `AICapability.EMBEDDING` semantik benzerlik desteği ekle.

### Doğrulama (Verification) — Faz 7
- [ ] `Migration10To11Test` + `v1 → v11` tam migrasyon testi yaz ve doğrula.
- [ ] `OpenAiStreamingAndCancelTest`, `VisionAcademicServiceTest` (boyut limiti + onay önizleme + XSS/injection temizliği), `SocraticReadingServiceTest`, `ConsentGatedPdfOcrProviderTest`, `PdfFullTextSearchTest` ve `RelatedNotesEngineTest` yaz.
- [ ] `./gradlew testDebugUnitTest :app:lintDebug` ve `tools/release/check_release.sh` çalıştır (0 hata, 0 lisans/16 KiB uyarısı).

---

## Faz 8 — Birleşik Yedekleme, Hesapsız Senkronizasyon (BYOS) & Fiziksel Cihaz Kabul Doğrulaması

### 8.1 Birleşik `.tomevo-backup` (ZIP) Tam Yedekleme & Geri Yükleme
- [ ] `UnifiedWorkspaceBackupService`: Mürekkep çizimleri, metin vurguları, yorumlar, araştırma notları, sentez matrisleri, şekil kırpmaları, bibliyografya/raflar/yer imleri, FSRS tüm tabloları ve tercihleri (+ opsiyonel PDF'ler) tek ZIP arşivinde birleştir; API anahtarlarının asla dahil edilmediğini zorunlu kıl.
- [ ] İsteğe bağlı parola tabanlı AES-256-GCM şifreleme, SHA-256 manifest doğrulama, path-traversal koruması, kuru çalıştırma (dry-run) raporu ve `SKIP_EXISTING | MERGE_NEWEST | REPLACE_ALL` çatışma politikası ekle.
- [ ] `feature/settings/`: Birleşik Yedekleme & Geri Yükleme ekranını bağla.

### 8.2 Hesapsız Senkronizasyon (BYOS — SAF Klasörü / WebDAV)
- [ ] `SyncChangelogRecorder` & `SyncEngine`: Değişiklikleri `sync_changelog`'a HLC zaman damgasıyla kaydet; SAF klasörü (Syncthing/Drive/Nextcloud klasörü) ve HTTPS WebDAV (Keystore kimlik bilgili) üzerinden cihaz bazlı append-only JSONL delta paylaşımı ve deterministik birleştirme (`review_events` idempotent merge + `Fsrs6Scheduler.replayHistory`) uygula.
- [ ] `feature/settings/`: BYOS Senkronizasyon yapılandırma, manuel tetikleme, `WorkManager` periyodik senkronizasyon ve çakışma/durum günlüğü ekranını ekle.

### 8.3 Fiziksel Samsung Galaxy Tab S10 Ultra & Sürüm Kabul Doğrulaması
- [ ] `docs/testing/spen-device-test-plan.md` & `docs/testing/phase-5-device-checklist.md` dosyalarını Faz 1–8 doğrulama maddeleriyle güncelle.
- [ ] Fiziksel Galaxy Tab S10 Ultra üzerinde (`./tools/connect-tablet.sh --install`): S Pen gecikme, avuç içi reddi, Hold-to-Snap, genişletilmiş kenar boşluğu, kısmi silgi, yan tuş/Air Actions, DeX pencereleme, çift PDF + Not Editörü split view, hue-korumalı karanlık mod, çevrimdışı Read-Aloud TTS, AICore özet ve TalkBack doğrulaması yap.
- [ ] Üretilen `.apkg` ve `.bib`/Obsidian Markdown dosyalarını gerçek Anki Desktop, Zotero ve Obsidian üzerinde uçtan uca içe aktarma testiyle doğrula.

### Doğrulama (Verification) — Faz 8
- [ ] `UnifiedWorkspaceBackupTest` (şifreli/şifresiz round-trip, anahtar dışlama, path-traversal reddi, büyük veri seti) ve `ByosSyncConflictTest` (iki sanal cihazda eşzamanlı FSRS + not + mürekkep düzenleme birleştirmesi) yaz.
- [ ] `./gradlew testDebugUnitTest :app:lintDebug :app:assembleSmoke :app:bundleRelease` çalıştır.
- [ ] `./tools/release/check_release.sh` (tüm JVM + Python testleri, Lint 0 hata, R8, 16 KiB native alignment, üçüncü parti lisans kapısı) tam geçişini doğrula.
- [ ] Fiziksel cihaz kabul raporunu `docs/testing/` altına işleyerek yalnızca gerçekten cihazda doğrulanmış maddeleri işaretle.
