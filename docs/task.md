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
- [x] `core/database/entity/ReaderNavEntities.kt` & `dao/`: `DocumentBookmarkEntity`, `DocumentTocCacheEntity`, `ReadingSessionEntity` ve DAO'larını ekle; `AiCacheEntity` indeksini `UNIQUE(requestHash, documentId)` yap.
- [x] `core/database/Migrations.kt`, `LexpiraDatabase.kt`, `DatabaseModule.kt`: `MIGRATION_6_7` yaz, `version = 7` yap ve `schemas/.../7.json` şemasını üret.

### 2.2 PDF Outline Okuyucu, Belge İnceleme Çekmecesi & Hızlı Sayfa Atlama
- [x] `core/pdf/.../PdfCatalogParser.kt` & `HeuristicTocExtractor.kt`: Saf-Kotlin salt-okunur PDF `/Outlines` okuyucu ve outline olmayan PDF'ler için başlık sezgisel çıkarıcısı yaz; `document_toc_cache` ile önbellekle.
- [x] `core/pdf/.../PdfThumbnailGenerator.kt`: Disk önbellekli (`cacheDir/thumbnails/`) arka plan sayfa küçük resmi üreticisi yaz.
- [x] `feature/reader/.../DocumentInspectorDrawer.kt`: 4 sekmeli çekmece (İçindekiler, Rozetli Sayfa Küçük Resimleri, Yer İmleri CRUD, Filtreli İşaret Özeti + "Sadece İşaretlediklerimi Oku / Highlight Digest" görünümü).
- [x] `feature/reader/`: Tıklanabilir `Sayfa X / Y` hapı, `GoToPageDialog` (`Ctrl+G`), `Ctrl+B` yer imi kısayolu ve önizlemeli `FilmstripScrubber` ekle.

### 2.3 PDF İçi Bağlantılar & Navigasyon Yığını
- [x] `core/document/.../DocumentEngine.kt` & `core/pdf/.../AndroidxPdfEngine.kt`: `DocumentSession.pageLinks(pageIndex)` sözleşmesini `PdfDocument.getPageLinks()` ile uygula.
- [x] `core/pdf/.../PdfReaderView.kt` & `feature/reader/.../NavigationHistoryStack.kt`: `PdfView.LinkClickListener` bağlantısı, dış link onay diyaloğu, iç `GoTo` zıplama, yüzen `"← Sayfa X'e dön"` hapı ve `Alt+Sol / Alt+Sağ` kısayollarını ekle.

### 2.4 Okuma Düzenleri & Görünüm 2.0
- [x] `core/common/.../UserPreferences.kt`, `PdfReaderView.kt`, `ReaderViewModel.kt`: `ReaderLayoutMode` (`SINGLE_CONTINUOUS`, `TWO_PAGE_SPREAD` via `pagesPerRow = 2`, `TWO_PAGE_COVER_FIRST`), `lockHorizontalPan`, gerçek `Fit Width`/`Fit Page` ve canlı yakınlaştırma yüzdesi ekle.
- [x] `feature/reader/`: Metin sınırlarından akıllı kenar kırpma / iki sütun odaklama (Column Snap) ve yan tablolar için `RotatedPageInspectDialog` (90° döndürülebilir yüksek DPI inceleme) ekle.
- [x] `core/document/.../ReadingAppearance.kt` & `core/pdf/.../LuminanceAwareThemeProcessor.kt`: Hue-korumalı karanlık `ColorMatrix` modu, `ID_SAGE_GREEN` düzeltmesi ve basılı tutarak "Orijinal Renk Önizleme (Peek Original)" özelliği ekle.
- [x] `feature/reader/` & `feature/settings/`: Tek dokunuşla Tam Ekran (Immersive Mode), sadeleştirilmiş adaptif TopAppBar, ayarlanabilir `ReadingRulerOverlay`, `appThemeMode` (`SYSTEM | LIGHT | DARK`) ve otomatik gece PDF teması geçişi ekle.

### 2.5 Okuyucu İçi Çevrimdışı Sesli Okuma (Read-Aloud TTS)
- [x] `core/learning/.../PronunciationService.kt` & `feature/dictionary/LocalSpeech.kt`: Tek paylaşılan çevrimdışı TTS servisinde birleştir; hız ve ses seçimlerini kalıcı yap.
- [x] `core/common/.../PdfTextCleaner.kt` & `feature/reader/.../ReadAloudController.kt`: Sesli okuma metin temizleyici, cümle bazlı sayfa vurgusu, otomatik sayfa çevirme, alt mini oynatıcı çubuğu ve `MediaSession` kilit ekranı kontrolü ekle.

### Doğrulama (Verification) — Faz 2
- [x] `Migration6To7Test` + tam `v1 → v7` migrasyon zinciri testi yaz ve doğrula.
- [x] `PdfCatalogParserTest`, `NavigationHistoryStackTest`, `LuminanceAwareThemeProcessorTest` (`ID_SAGE_GREEN` dahil), `ReadAloudControllerTest` ve `DocumentInspectorDrawer` Compose UI testlerini yaz.
- [x] `./gradlew :core:database:testDebugUnitTest :core:pdf:testDebugUnitTest :core:document:testDebugUnitTest :feature:reader:testDebugUnitTest` ve `./gradlew testDebugUnitTest :app:lintDebug` çalıştır (0 hata).
- [x] API 37 emülatörde çift sayfa düzeni, TOC/yer imi çekmecesi, iç link geri dönüş hapı, tam ekran geçişi ve hue-korumalı karanlık modu görsel olarak kontrol et.

---

## Faz 3 — Kütüphane 2.0, Bibliyografya, Atıf Motoru & Split Workspace 2.0

### 3.1 Room Şeması `v7 → v8`
- [x] `core/database/entity/BibliographyEntities.kt` & `dao/`: `DocumentMetadataEntity`, `LibraryShelfEntity`, `ShelfDocumentEntity` ve DAO'larını ekle.
- [x] `core/database/Migrations.kt`, `LexpiraDatabase.kt`, `DatabaseModule.kt`: `MIGRATION_7_8` yaz, `version = 8` yap ve `schemas/.../8.json` şemasını üret.

### 3.2 Kütüphane 2.0 & Suçluluksuz Okuma Analitiği
- [x] `feature/library/.../LibraryScreen.kt` & `LibraryViewModel.kt`: `PdfThumbnailGenerator` ile kapak küçük resmi gösterimi, Izgara ↔ Kompakt Akademik Tablo görünüm geçişi, belge yeniden adlandırma ve çoklu seçim toplu işlemleri (rafa taşı, durum değiştir, BibTeX dışa aktar, sil).
- [x] `feature/library/`: Proje/Ders Rafları CRUD (`library_shelves`), Okuma Durumu (`TO_READ`, `READING`, `COMPLETED`, `PINNED`) filtreleri ve `@citekey` / yazar / yıl araması ekle.
- [x] `feature/reader/` & `feature/library/`: `reading_sessions` kaydı, belge başına tahmini kalan süre göstergesi ve opsiyonel Pomodoro / Derin Okuma zamanlayıcısı ekle.

### 3.3 Bibliyografya, DOI/arXiv Çözümleme & Atıf Motoru
- [x] `core/document/.../bibliography/IdentifierExtractor.kt`: PDF ilk 2 sayfası + `PdfCatalogParser` `/Info`/XMP alanlarından çevrimdışı DOI / arXiv / ISBN çıkarıcı yaz.
- [x] `core/document/.../bibliography/RemoteMetadataResolver.kt`: Açık kullanıcı onayıyla (yalnızca DOI/arXiv ID göndererek) Crossref, arXiv ve OpenAlex üzerinden künye çekme + önizleme/onay diyaloğu ekle.
- [x] `core/document/.../bibliography/BibTexRisCodec.kt`: `.bib` (BibTeX) ve `.ris` dışa aktarma + Zotero/Mendeley `.bib` içe aktarma/eşleştirme yaz.
- [x] `core/annotation/.../export/AcademicCitationStyles.kt`: `CitationStyle` uygulamaları — APA 7, IEEE, MLA 9, Chicago, Harvard, Vancouver, BibTeX ve Obsidian/Logseq Markdown (YAML frontmatter + `[[wiki-link]]` + `tomevo://doc/{id}#page={p}`) ekle; atıf biçimi seçiciyi `NoteDetailCard`, `LibraryScreen` ve `ResearchExportDialog`'a bağla.

### 3.4 Citation & Figure Peek + Split Workspace 2.0
- [x] `feature/reader/.../CitationPeekResolver.kt` & `CitationPeekCard.kt`: `[14]`, `(Author, 2023)`, `Fig. 3`, `Table 2`, `Eq. (7)` referansları için hedef sayfa kaynakça metni veya filtresiz kırpılmış şekil önizleme kartı ("Yan Panelde Aç" ve "Nota Kırp" aksiyonlarıyla) ekle.
- [x] `feature/reader/.../ReaderWorkspaceScreen.kt`: Aynı PDF'i iki panelde açma kısıtını kaldır + "Aynı Makaleyi Yan Panelde Aç" kısayolu ekle.
- [x] `feature/reader/.../ReaderWorkspaceScreen.kt`: Sürüklenebilir bölme ayırıcısı (`30/70` – `70/30`), gerçek belge başlıkları, senkronize kaydırma (Sync Scroll), **PDF + Canlı Araştırma Not Editörü yan yana modu** ve üstte açık Belge Sekmeleri (`Ctrl+1..5`, `Ctrl+W`) ekle.

### Doğrulama (Verification) — Faz 3
- [x] `Migration7To8Test` + `v1 → v8` zincir testi yaz ve doğrula.
- [x] `IdentifierExtractorTest`, `RemoteMetadataResolverTest` (`MockWebServer` ile — PDF içeriği gönderilmediğini doğrulayan gizlilik testi dahil), `BibTexRisCodecTest`, `AcademicCitationStylesTest` (APA/IEEE/MLA/Chicago/Obsidian altın vektör testleri), `CitationPeekResolverTest` ve `WorkspaceIsolationTest` genişletmelerini yaz.
- [x] `./gradlew testDebugUnitTest :app:lintDebug :app:assembleDebug` çalıştır (0 hata).
- [x] Emülatörde geniş ekranda (`>= 1000dp`) aynı PDF çift panel, ayarlanabilir ayırıcı ve PDF + Not Editörü yan yana akışını doğrula.

---

## Faz 4 — Araştırma Çalışma Alanı 2.0: Sentez Notları, Sentez Matrisi, Bilgi Grafiği & Zengin Editör

### 4.1 Room Şeması `v8 → v9`
- [x] `core/database/entity/AnnotationEntities.kt` & `SynthesisEntities.kt`: `annotations.documentId` sütununu nullable yap; `FigureExcerptEntity`, `SynthesisMatrixEntity`, `MatrixColumnEntity`, `MatrixCellEntity` ve DAO'larını ekle.
- [x] `core/database/Migrations.kt`, `LexpiraDatabase.kt`, `DatabaseModule.kt`: `MIGRATION_8_9` yaz (tüm mevcut anotasyon, çapa, yorum, etiket ve koleksiyon verilerini koruyarak), `version = 9` yap ve `schemas/.../9.json` şemasını üret.

### 4.2 Bağımsız Sentez Notları & Şekil Kırpma Gömme
- [x] `core/annotation/.../DefaultAnnotationRepository.kt` & `ResearchNotebookScreen.kt`: `documentId == null` olan bağımsız `SYNTHESIS_NOTE` kaydına izin ver; "Yeni Sentez Notu" oluşturma akışı ekle.
- [x] `core/annotation/.../FigureExcerptRepository.kt`, `RegionOcrSheet.kt`, `CitationPeekCard.kt`: Kement/şekil kırpmalarını `filesDir/excerpts/` içine kaydedip notlara `![caption](excerpt://<id>)` sözdizimiyle (tıklanabilir PDF kaynağıyla) gömme desteği ekle.

### 4.3 Literatür Sentez Matrisi
- [x] `feature/research/matrix/SynthesisMatrixViewModel.kt` & `SynthesisMatrixScreen.kt`: Makale satırları × özelleştirilebilir akademik sütunlar tablosu, hücre düzenleme, bağlı vurgu bağlantıları ve Markdown / CSV / LaTeX `tabular` dışa aktarma ekle.
- [x] `feature/annotate/.../ContextualAnnotationToolbar.kt` & `ReaderScreen.kt`: "Matrise Gönder" aksiyonunu ekle.

### 4.4 Argüman & Bilgi Grafiği, Backlinks & Akademik Şablonlar
- [x] `feature/research/graph/KnowledgeGraphViewModel.kt` & `KnowledgeGraphScreen.kt`: Compose `Canvas` tabanlı yakınlaştırılabilir `AnnotationRelation` düğüm grafiği (renk kodlu `SUPPORTS`/`CONTRADICTS`/`EXPLAINS`/`DERIVED_FROM`/`REFERENCES`), ilişki ekle/sil ve düğüm önizleme paneli ekle.
- [x] `feature/research/`: `[[` yazınca not/belge otomatik tamamlama, kaydetmede otomatik `REFERENCES` ilişki senkronizasyonu ve `NoteDetailCard` altında "Geri Bağlantılar (Backlinks)" bölümü ekle.
- [x] `feature/research/.../AcademicNoteTemplates.kt`: Keshav 3-Pass, IMRaD, PICO ve CASP şablon seçicisini `NoteEditorScreen`'e ekle.

### 4.5 Zengin Akademik Markdown & LaTeX Editörü
- [x] `feature/research/.../RichAcademicMarkdown.kt`: H1–H3, kalın/italik/üstü çizili/satır içi kod, etkileşimli kontrol listesi (`- [ ]`), Markdown tabloları, yerel `excerpt://` görsel gömme ve çevrimdışı `$...$` / `$$...$$` matematik formül görselleştirme ekle.
- [x] `feature/research/.../NoteEditorScreen.kt`: Üst biçimlendirme araç çubuğu (`H1/H2`, `B`, `I`, `Liste`, `Görev`, `Tablo`, `Formül`, `[[Bağlantı]]`, `Şekil`, `Şablon`) ekle.

### Doğrulama (Verification) — Faz 4
- [x] `Migration8To9Test` + `v1 → v9` zincir testi yaz (mevcut belge anotasyonları + bağımsız sentez notu birlikte doğrulanmalı).
- [x] `SynthesisMatrixExportTest` (Markdown/CSV/LaTeX `tabular`), `WikiLinkSyncTest`, `KnowledgeGraphBuilderTest` ve `RichAcademicMarkdownTest` birim/UI testlerini yaz.
- [x] `./gradlew testDebugUnitTest :app:lintDebug` ve `tools/release/check_release.sh` lisans kapısı kontrolünü çalıştır (0 hata, 0 GPL/AGPL uyarısı).

---

## Faz 5 — S Pen & Mürekkep 2.0: Geometrik Şekiller, Genişletilmiş Kenar Boşluğu & Birleşik PDF Export

### 5.1 Hold-to-Snap Şekiller & Düz Vurgulayıcı
- [x] `core/ink/.../ShapeSnapRecognizer.kt`: `400ms` sabit tutma algılamasıyla düz çizgi, ok, dikdörtgen, elips ve kenar parantezi (`]`/`[`) tanıma + temiz `InkStroke` yeniden örneklemesi yaz.
- [x] `core/ink/.../InkOverlayView.kt` & `feature/annotate/.../AnnotationToolbar.kt`: Hold-to-Snap ayarı ve vurgulayıcı için "Düz Satır Kilidi" toggle'ı ekle.

### 5.2 Genişletilmiş Sanal Kenar Boşluğu (Extended Virtual Margin)
- [x] `core/ink/.../ExtendedMarginGeometry.kt`, `CompletedStrokesView.kt`, `InkOverlayView.kt`: PDF sayfasının sağına/soluna sanal kenar şeridi (`0%`, `25%`, `40%`, düz/çizgili/noktalı arka plan) ve `PdfPageSpace` taşma koordinat desteği ekle.
- [x] `feature/reader/`: Belge bazlı sanal kenar boşluğu toggle'ı ve görünüm yerleşimi ekle.

### 5.3 Gelişmiş Silgi, Kalem Stüdyosu & Sayfalar Arası Kement
- [x] `core/ink/.../PartialStrokeEraser.kt`: `EraserMode.PARTIAL` segment bölme algoritması + tek atomik `InkHistoryManager` geri alma desteği + `eraserHighlighterOnly` filtresi + silgi çapı kaydırıcısı (`8..48dp`) ekle.
- [x] `feature/annotate/.../AnnotationToolbar.kt` & `InkOverlayView.kt`: HSV/Hex özel renk seçici, gelişmiş uç ayarları (`slantDegrees`, `pinch`, `tipScaleX/Y`), kement döndürme tutamacı ve `InkClipboard` sayfalar arası Kes/Kopyala/Yapıştır ekle.

### 5.4 S Pen Donanım Özelleştirme & Birleşik PDF Dışa Aktarma
- [x] `core/common/.../UserPreferences.kt`, `feature/settings/`, `core/ink/InkOverlayView.kt`: `SPenButtonAction` özelleştirme ayarı, Android 14+ `PointerIcon` hover işaretçisi, DeX sağ tık menüsü ve güvenli yetenek kontrollü `SpenAirActionBridge` ekle.
- [x] `core/pdf/.../UnifiedPdfExportService.kt` & `feature/reader/`: Mürekkep (vektör/damga/yok), metin vurguları, alt/üstü çizgi yaklaşımları, genişletilmiş kenar ve sayfa aralığı seçimli tek birleşik PDF dışa aktarma diyaloğu ekle.

### Doğrulama (Verification) — Faz 5
- [x] `ShapeSnapRecognizerTest`, `PartialStrokeEraserTest` (segment bölme + undo/redo bütünlüğü), `ExtendedMarginGeometryTest`, `InkClipboardTest` ve `UnifiedPdfExportServiceTest` (never-overwrite-source + şifreli PDF dahil) yaz.
- [x] `./gradlew :core:ink:testDebugUnitTest :core:input:testDebugUnitTest :core:pdf:testDebugUnitTest :feature:annotate:testDebugUnitTest` ve `./gradlew testDebugUnitTest :app:lintDebug` çalıştır (0 hata).
- [x] Mevcut `InkPipelineEnhancementsTest` ve `LassoBugFixesTest` regresyonlarını yeşil doğrula.

---

## Faz 6 — Birleşik FSRS-6 Öğrenme Ekosistemi, Kavramsal Kartlar, Image Occlusion & Artımlı Okuma

### 6.1 Room Şeması `v9 → v10`
- [x] `core/database/entity/LearningEntities.kt`: `learning_notes` tablosuna `noteKind`, `promptFront`, `answerBack`, `formulaLatex`, `imageExcerptId`, `occlusionMasksJson`, `sourceAnnotationId` ekle; `LearningNoteTagEntity` (`learning_note_tags`) ve `IncrementalReadingItemEntity` (`incremental_reading_items`) ekle.
- [x] `core/database/Migrations.kt`, `LexpiraDatabase.kt`, `DatabaseModule.kt`: `MIGRATION_9_10` yaz (`tagsJson` → `tags` + `learning_note_tags` veri aktarımı dahil), `version = 10` yap ve `schemas/.../10.json` şemasını üret.
- [x] `core/annotation/.../ResearchModels.kt`: `RefType.LEARNING_NOTE` ekle ve `DefaultResearchLinkRepository` içinde doğrula.

### 6.2 Okuyucu & Araştırma → FSRS Tek Tık Köprüsü
- [x] `feature/reader`, `feature/annotate`, `feature/research`, `feature/dictionary`: `LearningCaptureBridge` bağlantısıyla vurgu, kenar notu, yorum, AI açıklaması, bölge OCR ve araştırma notundan tek tıkla "FSRS Kartı Oluştur" (deste seçici + isteğe bağlı AI `PROPOSE_CARDS_FROM_NOTE`) ekle.
- [x] `feature/reader/` & `feature/dictionary/`: Kelime kaydında "Doğrudan FSRS Kartı Oluştur" (varsayılan açık) seçeneğini ekle.
- [x] `core/dictionary/.../VocabularySourceResolver.kt`: `vocabulary_captures` silinse bile `learning_notes.documentAnchorId` / `sourceAnnotationId` üzerinden kaynak çözümlemesi yap.
- [x] `feature/learning/ui/`: `VocabularyStudioScreen`'e manuel "Yeni Kart Ekle" (`FAB`) akışı ekle; birleşik `tags` tablosuyla etiket filtreleme/yönetimi senkronize et.

### 6.3 Kavramsal Kart Tipleri & S Pen Image Occlusion
- [x] `core/learning/.../domain/LearningModels.kt` & `CardTemplateRenderer.kt`: `CONCEPT_QA`, `MULTI_CLOZE_PASSAGE`, `FORMULA_RECALL`, `IMAGE_OCCLUSION_ONE`, `IMAGE_OCCLUSION_ALL` kart tiplerini ve render mantığını ekle.
- [x] `feature/learning/ui/ImageOcclusionEditorScreen.kt`: Kırpılan PDF diyagramı üzerinde S Pen/dokunma ile dikdörtgen maske çizme, gruplama, etiketleme ve çoklu FSRS kart üretme ekranı; `StudySessionScreen`'de görsel örtme ön/arka yüz çizimi ekle.

### 6.4 Cihaz İçi FSRS-6 Optimizasyonu, Artımlı Okuma & `.apkg`
- [x] `core/learning/.../scheduler/Fsrs6ParameterOptimizer.kt` & `WorkloadSimulator.kt`: `review_events` geçmişinden (≥400 tekrar korumalı) 21 FSRS-6 parametresi cihaz içi optimizasyonu, LogLoss/RMSE raporu ve 90 günlük hedef tutma oranı yük simülatörü yaz.
- [x] `feature/learning/ui/`: Çoklu `SchedulerPreset` oluşturma/deste atama UI'ı ve `FsrsOptimizerScreen` ekle.
- [x] `core/learning/.../IncrementalReadingRepository.kt` & `feature/learning/ui/IncrementalReadingTab.kt`: `TO_REVIEW` / `QUESTION` notları ve pasajlar için öncelik/aralık tabanlı Artımlı Okuma kuyruğu ekle.
- [x] `core/learning/.../interoperability/anki/ApkgCodec.kt`: Medya + görsel örtme dahil `.apkg` dışa aktarma ve `.apkg` / Anki headered TSV içe aktarma ekle.

### Doğrulama (Verification) — Faz 6
- [x] `Migration9To10Test` (`tagsJson` → `learning_note_tags` kayıpsız aktarım + `v1 → v10` zinciri) yaz ve doğrula.
- [x] `ImageOcclusionCardTest`, `MultiClozePassageTest`, `Fsrs6ParameterOptimizerTest` (sentetik tekrar loguyla LogLoss iyileşmesi + sınır doğrulaması), `IncrementalReadingTest`, `ApkgCodecRoundTripTest` ve `LearningPerformanceBenchmarkTest` (10.000 kart performans kapısı) çalıştır.
- [x] `./gradlew :core:learning:testDebugUnitTest :feature:learning:testDebugUnitTest` ve `./gradlew testDebugUnitTest :app:lintDebug` çalıştır (0 hata).

---

## Faz 7 — Gelişmiş PDF Düzenleme, Belge Revizyonları, Sayfa Düzenleyici, Formlar & Aranabilir OCR PDF

> **Referans Master Prompt:** [phase6-advanced-pdf-editing-documentation-intelligence.md](prompts/phase6-advanced-pdf-editing-documentation-intelligence.md) *(Uygulamaya başlamadan önce oku; Bölüm 31 EVREN referanslarını mevcut çoklu AI sağlayıcı mimarisiyle sağlayıcıdan bağımsız uygula.)*

### 7.1 Ön Denetim, PDF Düzenleme Motoru Değerlendirmesi & Room `v10 → v11`
- [x] Depo denetimi ve motor değerlendirmesi yap: `docs/research/phase-6-readiness.md` ve `docs/research/pdf-editing-engine-evaluation.md` oluştur (AndroidX PDF vs Apache-2.0 `PDFBox-Android` / `qpdf`, 20 kriter, sıfır GPL/AGPL MuPDF).
- [x] `core/pdf/` *(veya `:core:pdf-edit`)*: Okuma motorundan (`DocumentEngine`) ayrık `PdfEditEngine`, `PdfEditSession`, `PdfDocumentMutation`, `PdfPageMutation`, `PdfAnnotationCodec`, `PdfObjectEditor`, `PdfFormEditor`, `PdfOcrLayerWriter`, `PdfValidationService`, `PdfSignatureInspector`, `PdfDocumentRevisionManager` sözleşmelerini oluştur.
- [x] `core/database/`: Room `v10 → v11` migrasyonu (`document_revisions`, `document_page_identities`, `pdf_edit_sessions`, `pdf_pending_operations`, `imported_pdf_annotations`, `ocr_page_cache`), `version = 11`, `schemas/.../11.json` üret.

### 7.2 Tahribatsız Düzenleme, Aşamalı Güvenli Kayıt & Kararlı Sayfa Kimliği
- [x] `PdfEditSession` & `PdfDocumentRevisionManager`: Orijinal PDF'i varsayılan olarak hiç değiştirmeden bekleyen operasyon kuyruğu, çalışma revizyonu, kesintiye uğrayan oturum kurtarma, geçici dosyada aşamalı yazma, bağımsız PDF ayrıştırıcı doğrulaması ve SAF `Save As` / kopya dışa aktarma akışını uygula.
- [x] `DocumentPageIdentity` & `AnchorRemapper`: Sayfa sıralama, çoğaltma, silme ve dışa aktarma sırasında yorumların, vurguların, mürekkep çizimlerinin, araştırma notlarının ve FSRS kelime çapalarının `stablePageId` üzerinden yeniden eşlenmesini (silinen sayfalarda alıntıyı koruyup `ORPHANED` işaretleme + yeniden bağlama akışıyla) uygula.

### 7.3 Sayfa Düzenleyici (`PAGES` Modu) & PDF Birleştirme / Bölme (Merge & Split)
- [x] `feature/reader/`: Sınırlı tembel küçük resim önbellekli `PageOrganizerScreen` (`PAGES` modu) ekle — çoklu seçim, S Pen/parmak sürükle-bırak, klavye/fare, sıralama, sola/sağa döndürme, silme (etkilenen not uyarısı), çoğaltma, boş sayfa ekleme, görselden sayfa ekleme, başka PDF'ten sayfa içe aktarma ve geri al/yinele.
- [x] `core/pdf/` & `feature/reader/`: Çoklu PDF birleştirme (Merge: dosya sıralama, sayfa aralıkları, boyut/yön/anotasyon/yer imi/form çakışması/imza raporu) ve bölme (Split: sayfa aralığı, seçili sayfalar, her N sayfa + korunacak veri özeti) iş akışlarını uygula.

### 7.4 Standart PDF Anotasyon Birlikte Çalışabilirliği (Acrobat / Foxit İçe & Dışa Aktarım)
- [x] `PdfAnnotationCodec`: Sürümlü çift yönlü `Lexpira ↔ Standard PDF Annotation` (`Ink`, `Highlight`, `Underline`, `StrikeOut`, `Text`, `FreeText`, `Square`, `Circle`, `Line`) dışa/içe aktarımını uygula; düzenlenebilir Ink ile açık kullanıcı seçimiyle düzleştirilmiş (flattened) Ink modlarını ayır, okuma temasını dışa aktarılan PDF renklerine asla otomatik uygulama.
- [x] Üçüncü parti PDF anotasyon içe aktarma (Acrobat/Foxit vb.): Köken-farkındalıklı tekrarsız içe aktarma, bilinmeyen anotasyon tiplerini silmeden koruma ve yorum/araştırma notları için `FULLY_PORTABLE | PARTIALLY_PORTABLE | LEXPIRA_ONLY` uyumluluk uyarısı ekle.

### 7.5 Metin Kutusu (`FreeText`), Nesne/Görsel Ekleme, AcroForm, Hover Tuşlu Kaydırma & Mevcut Metin Fizibilitesi (`EDIT` Modu)
- [x] `feature/reader/` & `core/input/`: 4-modlu çalışma alanı (`READ | ANNOTATE | EDIT | PAGES`), S Pen nesne seçme/taşıma/boyutlandırma tutamaçları ve resmi jest durum makinesi (`HOVER_SCROLLING`, `OBJECT_SELECTED`, `OBJECT_DRAGGING`, `OBJECT_RESIZING`, `FORM_EDITING`, `PAGE_DRAGGING`) ekle.
- [x] `core/input/.../HoverButtonScrollController.kt`, `feature/reader/` & `feature/settings/`: S Pen hover modundayken yan tuşla (`BUTTON_STYLUS_PRIMARY`) bölge duyarlı aşağı/yukarı kaydırma (`ZONE_TAP_HOLD`: kısa basış yumuşak adım + basılı tutmada akıcı sürekli kaydırma) ve opsiyonel havada sürükle-kaydır (`HOVER_DRAG_PAN`) akışını ekle; ekrana temasta silgi/kement önceliğini, `HoverWordPipeline` geçici bastırmayı (`300ms` cooldown), Split View aktif panel izolasyonunu, `↑/↓` kenar göstergesini ve `UserPreferences` ayarlarını (`OFF | ZONE_TAP_HOLD | HOVER_DRAG_PAN`, adım boyutu, hız + Air Command ipucu) bağla.
- [x] `FreeText` metin kutusu editörü (ekle/taşı/boyutlandır/yazı tipi boyutu/renk/hizalama/arka plan/kenarlık/sil/çoğalt) ile EXIF yönünü ve en-boy oranını koruyan kullanıcı görseli/şekil ekleme akışını uygula.
- [x] `PdfFormEditor`: AcroForm alanlarını (metin, onay kutusu, radyo, seçim listesi, çok satırlı, zorunlu/salt-okunur) algılama, doldurma, görünüm akışlarıyla kaydetme ve isteğe bağlı düzleştirme ekle (XFA ve gömülü PDF JavaScript yürütülmez, açıkça uyarılır).
- [x] `docs/research/native-pdf-text-editing-feasibility.md` oluştur; mevcut PDF metnini yalnızca motorun güvenle desteklediği dar alt kümede uygula (beyaz dikdörtgenle sahte metin düzenleme kesinlikle yasak; desteklenmeyen belgelerde devre dışı açıklama + FreeText yönlendirmesi sun).

### 7.6 Belge Düzeyi OCR, Gerçek Aranabilir PDF Katmanı & Güvenlik/İmza/Redaksiyon Politikası
- [x] `core/dictionary/` & `core/pdf/`: Seçili/tüm sayfalarda iptal edilebilir toplu OCR, iki sütunlu okuma sırası, OCR düzeltme arayüzü ve doğrulanmış yazıcı mevcutsa `PdfOcrLayerWriter` ile gerçek seçilebilir/aranabilir görünmez metin katmanı ekle (bağımsız çıkarıcıyla doğrulama; güvenilir yazıcı yoksa yan OCR aramasını koruyup aranabilir PDF dışa aktarımını dürüstçe ertele).
- [x] `PdfSignatureInspector` & güvenlik politikası: Şifreleme/izin durumları (`UNPROTECTED | PASSWORD_REQUIRED | OPENED_WITH_PERMISSIONS | EDITING_NOT_ALLOWED | UNSUPPORTED_ENCRYPTION`), kriptografik dijital imza tespiti + geçersizlik uyarısı; doğrulanmış gerçek redaksiyon motoru yoksa siyah kutu ile "Güvenli Redaksiyon" sunma.
- [x] Mimari dokümanları (`docs/architecture/pdf-edit-engine.md`, `document-revisions.md`, `page-identity.md`, `annotation-interoperability.md`) ve `docs/PHASE_6_COMPLETION.md` raporunu oluştur.

### Doğrulama (Verification) — Faz 7
- [x] `Migration10To11Test` + `v1 → v11` migrasyon testi yaz ve doğrula.
- [x] PDF mutasyon testleri (sayfa ekle/sil/çoğalt/sırala/döndür, merge/split, undo/redo, kesinti kurtarma), `AnchorRemapperTest` (silinen/taşınan sayfada not ve kelime kartı koruması), `HoverButtonScrollTest` (üst/alt bölge yönü, kısa basış vs basılı tutma, temasta silgiye güvenli devir, hover sözlük bastırma/cooldown), anotasyon round-trip / tekrarsız içe aktarma testi, AcroForm kayıt testi ve OCR/aranabilir katman testlerini yaz.
- [x] Bağımsız PDF ayrıştırıcı/araç (örn. `qpdf` / `PDFBox`) ile dışa aktarılan PDF'lerin sayfa sayısı, metin çıkarımı, anotasyon ve form değerlerini doğrula.
- [x] `./gradlew testDebugUnitTest :app:lintDebug` ve `./tools/release/check_release.sh` çalıştır (0 hata, 0 GPL/AGPL, 16 KiB native hizalama yeşil).

---

## Faz 8 — Çok Sağlayıcılı AI 2.0, Hibrit RAG, Kaynaklı Araştırma Asistanı & Çok Dilli OCR

> **Referans Master Prompt:** [phase7-multi-provider-ai-research-assistant-semantic-knowledge-engine.md](prompts/phase7-multi-provider-ai-research-assistant-semantic-knowledge-engine.md) *(Uygulamaya başlamadan önce oku; mevcut tüm AI sağlayıcılarını ve kullanıcı yapılandırmalarını eksiksiz koru.)*

### 8.1 Çok Sağlayıcılı AI Mimarisi 2.0, Protokol Adaptörleri, Streaming & Görev Yönlendirme
- [x] Mevcut AI mimarisini denetle: `docs/research/phase-7-readiness.md`, `docs/research/existing-provider-architecture.md` ve `docs/research/multi-provider-protocol-compatibility.md` oluştur.
- [x] `core/ai/api/`: `ProviderDefinition` / çoklu örnekli `ProviderConnection`, bileşimsel yetenek arayüzleri (`TextGenerationProvider`, `EmbeddingProvider`, `RerankingProvider`, `VisionProvider`, `StructuredOutputProvider`, `StreamingProvider`), `AiImageAttachment` (≤1 MB), `AIProvider.streamComplete(): Flow<AIStreamEvent>` ve `ModelDescriptor` doğrulama durumlarını (`VERIFIED | REPORTED_BY_API | CONFIGURED_BY_USER | UNKNOWN | UNSUPPORTED`) ekle.
- [x] `core/ai/provider-*`: `OpenAiCompatibleHttpClient` iptal edilebilir çağrı + sınırlı retry + `temperature` + boş `systemPrompt` düzeltmesi; OpenAI Chat/Responses/Embeddings, Anthropic Messages, Google Gemini native, EVREN ve Ollama/LM Studio LAN (Keystore kimlik izolasyonu, HTTPS/yönlendirme doğrulaması, tablet `localhost` vs LAN teşhisleri) adaptörleri ile SSE streaming ve multimodal vision desteği ekle.
- [x] Görev bazlı model yönlendirme (`DOCUMENT_QA`, `DOCUMENT_SUMMARIZATION`, `ACADEMIC_EXPLANATION`, `CONTEXTUAL_TRANSLATION`, `EMBEDDING`, `RERANKING`, `VISION_ANALYSIS`, `OCR_ASSISTANCE`, `RESEARCH_COMPARISON`, `NOTE_SYNTHESIS`, `KNOWLEDGE_EXTRACTION`), açık gizlilik fallback politikası (`DISABLED | SAME_PROVIDER_ONLY | APPROVED_PROVIDERS_ONLY | LOCAL_ONLY`), `AiSettingsViewModel` `CONFIRMED_BY_TEST` kaydı ve çift `refresh()` düzeltmesini uygula.
- [x] `core/dictionary/.../LocalSummaryService.kt` & `ReaderScreen.kt`: `SummaryUi.Preview` açılışında `checkFeatureStatus()` ön kontrolü ve model indirme yüzde çubuğu ekle.

### 8.2 Room `v11 → v12`, Belge Alımı (Ingestion), Düzen-Farkındalıklı Parçalama & Çok Dilli OCR/Sözlük
- [x] `core/database/`: Room `v11 → v12` migrasyonu (`pdf_page_fts`, `pdf_index_status`, `ai_provider_connections`, `ai_task_routes`, `research_chunks`, `research_chunks_fts`, `embedding_profiles`, `chunk_embeddings`, `note_embeddings`, `research_concepts`, `concept_occurrences`, `ai_usage_metrics`), `version = 12`, `schemas/.../12.json` üret.
- [x] Düzen-farkındalıklı `ResearchChunk` alım ve parçalama hattını yaz (PDF metni, OCR, vurgular, yorumlar, kenar/araştırma notları; iki sütunlu okuma sırası, başlık yolu `headingPath`, tablo/şekil altyazısı/dipnot, `documentRevisionId`, `stablePageIds`, `sourceTextAnchor`, `geometryQuads`).
- [x] `core/pdf/.../PdfFullTextIndexWorker.kt`: Duraklatılabilir/sınırlı arka plan `WorkManager` indeksleyici + `LibraryScreen` & `ResearchNotebookScreen` "PDF İçeriğinde Ara" sekmesi ekle.
- [x] `core/dictionary/.../MlKitLanguageTools.kt`, `core/pdf/.../ConsentGatedPdfOcrProvider.kt`, `PdfReaderView.kt`: İsteğe bağlı Latin-dışı OCR script seçici, onay kapılı `PdfView.setOcrProvider(...)` bağlantısı, çok dilli `PackCapability`/`PackValidator` genellemesi ve kırık `app/src/main/assets/dictionary/oewn-en-2025.json` temizliği/düzeltmesi.

### 8.3 Embedding Profilleri, Vektör Deposu, Hibrit RAG (BM25 + Dense + RRF) & Reranking
- [x] `EmbeddingEngine` & `EmbeddingProfile`: Vektörleri model/revizyon/boyut/metrik profiliyle izole et (uyumsuz modeller asla karıştırılmaz, kesintiden devam edilebilir, uzak sağlayıcıda toplu embedding için açık kullanıcı onayı zorunlu).
- [x] `docs/research/android-vector-index-options.md` oluştur ve değiştirilebilir `VectorIndex` uygulamasını (16 KiB uyumlu, test edilebilir) kur.
- [x] Hibrit Geri Getirme (FTS/BM25 + Dense → Reciprocal Rank Fusion + tekilleştirme + kapsam filtreleri), opsiyonel `RerankingProvider` (belgelenmiş reranker-dışı geri dönüşle) ve `RelatedNotesEngine` (çevrimdışı BM25/TF-IDF + opsiyonel embedding) uygula.

### 8.4 Kaynaklı Akademik Atıf Motoru, Ask PDF UX, Çoklu Belge Karşılaştırma, Sokratik Mod & BYOK Vision
- [x] `AcademicCitationEngine`: Güvenilir uygulama-atamalı parça ID'leri, `SourceCitation` doğrulaması, uydurma atıf temizliği, kanıt durumları (`SUPPORTED | PARTIALLY_SUPPORTED | INSUFFICIENT_EVIDENCE | UNVERIFIED`), cevap modları (`SOURCE_GROUNDED` varsayılan / `GENERAL_EXPLANATION` / `MIXED_WITH_EXPLICIT_LABELS`) ve tıklamada revizyon/çapa doğrulamalı PDF kaynak vurgulaması ekle.
- [x] `feature/reader/` & `feature/research/`: Büyük tablette PDF'i örtmeyen yan panel `AskPdfPanel` (sayfa/paragraf/bölüm/belge/çoklu belge soruları, token bütçesi, kapsam denetleyici), yapılandırılmış `DocumentComparisonEngine`, uzun belge hiyerarşik özetleme ve Araştırma Defteri AI zekâsı (`ResearchConcept` / `ConceptOccurrence` + önizleme/onaylı not üretimi) ekle.
- [x] `core/ai/domain/.../VisionAcademicService.kt` & `SocraticReadingService.kt`: Zorunlu görsel önizlemeli `VisionConsentDialog` ile `EQUATION_TO_LATEX`, `TABLE_TO_MARKDOWN_CSV`, `FIGURE_EXPLANATION`; `document_metadata.domainHint` bağlantılı Sokratik Anlama Soruları, Metodolojik Sınırlılık ve Düzey Uyarlama modlarını (SSE streaming ile) ekle.

### 8.5 Prompt Injection Güvenliği, Gözlemlenebilirlik & RAG Değerlendirme Paketi
- [x] Prompt-injection savunması (belge/OCR metni salt veri, Markdown/URL sterilizasyonu, JSON şema doğrulama, uygulama içi yetki zorlaması) + sağlayıcı/görev bazlı gerçek gecikme/TTFT/token/bütçe gözlemlenebilirliği ekle.
- [x] Mimari, güvenlik ve değerlendirme dokümanlarını (`docs/architecture/multi-provider-ai.md`, `hybrid-rag.md`, `evidence-and-citations.md`, `docs/security/rag-prompt-injection.md`, `docs/testing/rag-evaluation.md`, `docs/PHASE_7_COMPLETION.md`) oluştur.

### Doğrulama (Verification) — Faz 8
- [x] `Migration11To12Test` + `v1 → v12` tam migrasyon testi yaz ve doğrula.
- [x] Çoklu sağlayıcı mock-server testleri (eşzamanlı bağlantılar, kimlik izolasyonu, SSE streaming, iptal, fallback/LOCAL_ONLY koruması), `VisionAcademicServiceTest`, `SocraticReadingServiceTest`, `ConsentGatedPdfOcrProviderTest`, `PdfFullTextSearchTest`, `EmbeddingProfileIsolationTest` ve `RelatedNotesEngineTest` yaz.
- [x] Sabit değerlendirme derlemiyle RAG metrik testleri (`Recall@K`, `MRR`, `nDCG`, atıf geçerliliği, silinen/değişen sayfa uyarısı ve adversarial prompt-injection testleri) yaz ve çalıştır.
- [x] `./gradlew testDebugUnitTest :app:lintDebug` ve `./tools/release/check_release.sh` çalıştır (0 hata, 0 lisans/16 KiB uyarısı).

---

## Faz 9 — Birleşik Yedekleme (`.tomevo-backup`) & Hesapsız Senkronizasyon (BYOS)

### 9.1 Room `v12 → v13` & Birleşik `.tomevo-backup` (ZIP) Tam Yedekleme / Kurtarma
- [x] `core/database/`: Room `v12 → v13` migrasyonu (`sync_changelog`, `sync_peer_state`), `version = 13`, `schemas/.../13.json` üret.
- [x] `UnifiedWorkspaceBackupService`: Kütüphane/künye/raf/yer imi/belge revizyonları, mürekkep çizimleri, metin vurguları, yorumlar, araştırma notları/matrisler/kavramlar, şekil kırpmaları, FSRS tüm tabloları ve gizli olmayan AI yönlendirme tercihlerini (+ opsiyonel PDF'ler) tek sürümlü ZIP arşivinde birleştir; **API anahtarlarının asla dahil edilmediğini zorunlu kıl**.
- [x] Parola tabanlı AES-256-GCM şifreleme, SHA-256 manifest doğrulama, path-traversal koruması, kuru çalıştırma (dry-run) raporu ve `SKIP_EXISTING | MERGE_NEWEST | REPLACE_ALL` çatışma politikası ile `feature/settings/` yedekleme/kurtarma ekranını ekle.

### 9.2 Hesapsız Senkronizasyon (BYOS — SAF Klasörü & HTTPS WebDAV)
- [x] `SyncChangelogRecorder` & `SyncEngine`: Değişiklikleri `sync_changelog`'a HLC zaman damgasıyla kaydet; SAF klasörü ve HTTPS WebDAV (Keystore kimlik bilgili) üzerinden cihaz bazlı append-only JSONL delta paylaşımı ve deterministik birleştirme (`review_events` idempotent merge + `Fsrs6Scheduler.replayHistory`) uygula.
- [x] `feature/settings/`: BYOS Senkronizasyon yapılandırma, manuel tetikleme, `WorkManager` periyodik senkronizasyon ve çakışma/durum günlüğü ekranını ekle.

### Doğrulama (Verification) — Faz 9
- [x] `Migration12To13Test` + `v1 → v13` tam migrasyon zinciri testi yaz ve doğrula.
- [x] `UnifiedWorkspaceBackupTest` (şifreli/şifresiz round-trip, API anahtarı dışlama, path-traversal reddi, büyük veri seti, süreç ölümü/düşük depolama kurtarma) ve `ByosSyncConflictTest` (iki sanal cihazda eşzamanlı FSRS + not + mürekkep birleştirmesi) yaz.
- [x] `./gradlew testDebugUnitTest :app:lintDebug` çalıştır (0 hata).

---

## Faz 10 — Üretim Sertleştirme, Samsung Optimizasyonu, Erişilebilirlik & Mağaza Yayını (Play + Galaxy Store)

> **Referans Master Prompt:** [phase8-production-hardening-samsung-optimization-store-release.md](prompts/phase8-production-hardening-samsung-optimization-store-release.md) *(Uygulamaya başlamadan önce oku; büyük yeni özellik ekleme, yalnızca P0/P1 düzeltmeleri, performans, güvenlik, erişilebilirlik ve yayın hazırlığına odaklan; sahibinin açık onayı olmadan otomatik yayın yapma.)*

### 10.1 Kapsamlı Envanter Denetimi & Sürüm Kalite Kapıları
- [x] Faz 1–9 tam denetimini yap: `docs/audit/phase-8-feature-inventory.md`, `docs/audit/architecture-health.md` ve `docs/release/release-quality-gates.md` (P0/P1/P2/P3 sınıflandırması) oluştur; tüm P0 ve engelleyici P1 hatalarını çöz.

### 10.2 Performans Ölçüm Altyapısı, Macrobenchmark, Baseline Profiles & Büyük PDF / S Pen Optimizasyonu
- [x] Jetpack Macrobenchmark & Baseline Profiles yapılandırmasını kur (`docs/performance/baseline-profiles.md`, `pdf-rendering.md`, `spen-latency.md`, `hover-dictionary.md`, `memory-analysis.md`, `battery-and-thermal.md`); gerçek P50/P90/P95 ölçümlerini kaydet (uydurma sonuç yasak). *(JVM kritik yol P50/P90/P95 ölçümleri kaydedildi; `:benchmark` derlendi ve `baseline.prof` APK/AAB'ye gömüldü; cihaz-üzeri Macrobenchmark fiziksel test penceresini bekliyor.)*
- [x] PDF önbellek katmanlarını (küçük resim, karo, metin geometrisi, OCR, anotasyon) belge revizyonuna göre ayrıştır; 50–1.000 sayfalık ve binlerce anotasyonlu stres senaryoları, S Pen çizim yolu gecikme/hover optimizasyonu ve pil/arka plan iş sınırlandırmasını doğrula.

### 10.3 Premium Tablet UX, Samsung S Pen Air Actions, Samsung DeX & Erişilebilirlik Denetimi
- [x] `docs/ux/tablet-ux-audit.md`, `docs/ux/dex-compatibility.md`, `docs/ux/accessibility-audit.md` ve `docs/ux/reading-ergonomics.md` denetimlerini tamamla; yatay/dikey/split-screen/yüzen pencere ve Samsung DeX (`Ctrl+O/F/S/Shift+S/Z/Y/Esc`, fare hover/tekerlek/sağ tık, sürükle-bırak) düzen geçişlerinde belgeyi yeniden yüklemeden durum korumasını doğrula.
- [x] `app/src/main/res/xml/spen_remote_actions.xml`, `core/input/.../SpenAirActionBridge.kt` & `feature/reader/`: Samsung S Pen Air Actions (Temassız Eylemler) havada hareket jestlerini (`swipe_up`, `swipe_down`, `swipe_left`, `swipe_right`, isteğe bağlı `circle_cw` / `circle_ccw`) tanımlayıp `KeyEvent` üzerinden okuyucu kaydırma / sayfa geçişi / yakınlaştırma aksiyonlarına bağla; One UI'nin *"Bu ekran söz konusu eylemi desteklemiyor"* uyarısını gider ve birim testleriyle doğrula.
- [x] TalkBack semantikleri, Switch Access, yalnızca klavye gezinmesi, kontrast/dinamik yazı tipi, OCR/indeksleme erişilebilirlik anonsları ile hover/S Pen/sürükleme/kement akışlarının erişilebilir alternatiflerini eksiksiz uygula ve Compose erişilebilirlik testleriyle doğrula.

### 10.4 Multi-Provider AI, RAG, FSRS, Galaxy AI Yetenek & Güvenlik Sertleştirme Denetimi
- [x] `docs/ai/provider-regression.md`, `model-routing-validation.md`, `galaxy-ai-capability-audit.md`, `rag-grounding-evaluation.md` denetimlerini tamamla; çoklu AI sağlayıcıları, LAN tanılaması, embedding profil izolasyonu, kaynaklı RAG atıfları ve FSRS saat dilimi/DST/yeniden başlatma/silinmiş belge regresyonlarını doğrula.
- [x] `docs/security/security-audit.md`, `privacy-review.md`, `credential-audit.md`, `backup-and-recovery.md` güvenlik denetimini tamamla (Manifest izinleri, dışa açık bileşenler, Intent/deep link, güvenilmeyen PDF savunmaları, ağ güvenlik yapılandırması, hassas log temizliği, süreç ölümü ve yükseltme kurtarma).

### 10.5 Sürüm Mühendisliği, 16 KiB Uyumluluk, Google Play (AI Politikası dahil), Galaxy Store & CI
- [x] Resmi Google Play gereksinimlerini (API 36+ target SDK, kapalı test kuralları, 16 KiB native ELF hizalaması) ve **Google Play AI-Generated Content Politikası** kapsamını doğrula; gerekli uygulama içi gizlilik korumalı AI içerik bildirim/işaretleme mekanizmasını (özel PDF/anahtar sızdırmadan) ekle.
- [x] Google Play & Samsung Galaxy Store yayın paketini ve dokümanlarını hazırla (`docs/release/google-play-checklist.md`, `galaxy-store-checklist.md`, `signing-strategy.md`, `store-metadata.md`, `release-notes.md`, `rollback-plan.md`, EN/TR mağaza metinleri, manuel onay kapılı dağıtım betiği — sahte iletişim bilgisi ve otomatik yayın kesinlikle yasak).
- [x] GitHub Actions CI doğrulama iş akışını kur (statik analiz, format, birim + migrasyon testleri, lisans kapısı, 16 KiB native kontrolü, debug/RC artifact doğrulaması).

### 10.6 Fiziksel Samsung Galaxy Tab S10 Ultra Kabul Testi & Nihai Yayın Kararı
- [x] `docs/testing/spen-device-test-plan.md`, `docs/testing/phase-5-device-checklist.md`, `docs/testing/device-test-matrix.md` ve `docs/testing/regression-report.md` dosyalarını Faz 1–10 maddeleriyle güncelle.
- [ ] Fiziksel Galaxy Tab S10 Ultra üzerinde (`./tools/connect-tablet.sh --install`): S Pen gecikme, avuç içi reddi, Hold-to-Snap, genişletilmiş kenar boşluğu, kısmi silgi, yan tuş/hover tuşlu kaydırma (One UI Air Command etkileşimi dahil)/Air Actions, DeX pencereleme, çift PDF + Not Editörü split view, PDF düzenleme/sayfa sıralama, hue-korumalı karanlık mod, çevrimdışı Read-Aloud TTS, RAG/AI ve TalkBack doğrulaması yap *(UNVERIFIED — SM-X920 salt-okunur ADB ile gözlendi ancak kullanıcı aktif oturumda olduğundan etkileşimli test başlatılmadı)*.
- [ ] Üretilen PDF anotasyonları, `.apkg` ve `.bib`/Obsidian Markdown dosyalarını gerçek Adobe Acrobat/Foxit, Anki Desktop, Zotero ve Obsidian üzerinde uçtan uca birlikte çalışabilirlik testiyle doğrula *(UNVERIFIED — otomatik PDFBox/SQLite/BibTeX/Markdown testleri geçti; masaüstü uygulama kontrolü sahip onayını bekliyor)*.

### Doğrulama (Verification) — Faz 10
- [x] `./gradlew testDebugUnitTest :app:lintDebug :app:assembleSmoke :app:bundleRelease` çalıştır.
- [x] `./tools/release/check_release.sh` (tüm JVM + Python testleri, Lint 0 hata, R8, 16 KiB native alignment, üçüncü parti lisans kapısı) tam geçişini doğrula.
- [x] `docs/testing/performance-results.md`, `docs/testing/release-candidate-validation.md` ve `docs/PHASE_8_COMPLETION.md` içinde kanıta dayalı nihai sürüm kararını (`READY_FOR_INTERNAL_TESTING | READY_FOR_CLOSED_TESTING | READY_FOR_STORE_REVIEW | BLOCKED_BY_CRITICAL_ISSUES`) raporla. *(Karar: `READY_FOR_INTERNAL_TESTING`)*
