# Lexpira / Tomevo — Store Metadata, Brand Identity & EN/TR Localization

**Date:** 2026-11-26
**Status:** Preparation draft — verify trademark/package availability and capture live screenshots from an actual tablet build before publication.

---

## 1. Product Identity & Visual Specification

- **Current Package ID:** `com.tomevo.app` *(verify brand & package availability prior to irreversible store creation)*
- **In-App Brand / Display Name:** Tomevo *(Project codename: Lexpira; unify display title before store submission per owner brand decision)*
- **Proposed Subtitle (EN):** Academic PDF Reader & Smart Notes
- **Proposed Subtitle (TR):** Akademik PDF Okuyucu ve Akıllı Notlar
- **Proposed Tagline (EN):** Read deeper. Remember more.
- **Proposed Tagline (TR):** Daha derin oku. Daha kalıcı öğren.
- **Category:** Education / Productivity
- **Pricing / Monetization:** Free / Offline-first, zero ads, zero mandatory account, zero in-app subscription (external BYOK AI providers bill users directly under their own terms).
- **Icon & Adaptive Icon:** `app/src/main/res/mipmap-anydpi/ic_launcher.xml` + `ic_launcher_foreground.xml` (vector adaptive icon).
- **Theme & Typography:** Material 3 design tokens (`core/designsystem/Theme.kt`, independent app Light/Dark/System theme decoupled from PDF reading appearances).
- **Support Contact & Privacy URL (Verified from repo `privacy.txt` / `PLAY_RELEASE.md`):**
  - Support contact: `fehmi@kaizokuoni.com` *(confirm active before publishing; never publish fake placeholders)*
  - Privacy Policy URL: `https://fehmicitiloglu.github.io/tomevo-privacy-policy/`

---

## 2. English Store Listing (`en-US`)

**Short description (≤ 80 chars — 74 chars):**
> Offline-first academic PDF reader, S Pen notes, research & FSRS-6 study.

**Full description:**
> Tomevo is an offline-first native Android workspace designed for academic reading, S Pen handwriting, non-destructive PDF editing, structured research notes, and FSRS-6 spaced repetition — built with large tablets and desktop/DeX workflows in mind.
>
> **Core Offline Features (No Account, No Internet Required)**
> • **Calm Academic PDF Reader:** Single-page, 2-page spread, cover-first spread, column snap, TOC & heuristic outline, bookmarks, thumbnails, internal link jump history, reading ruler, hue-preserving dark themes (including OLED Dark) with press-and-hold Original Color Peek, and offline Read-Aloud TTS.
> • **Native S Pen & Stylus Notes:** Low-latency Jetpack Ink drawing with pressure & tilt support, palm rejection, Hold-to-Snap geometric shapes, straight-line highlighter, partial & whole-stroke eraser, extended virtual margins, cross-page lasso clipboard, hover side-button scrolling, and optional Samsung S Pen Air Actions.
> • **Non-Destructive PDF Editing:** Page Organizer (reorder, rotate, duplicate, delete with anchor-impact warning, insert blank/image/PDF pages), Merge & Split, FreeText boxes, AcroForm filling, standard PDF annotation import/export, and Safe Save As — original PDF files are never overwritten silently.
> • **Research Workspace 2.0:** Highlights, paragraph comments, margin notes, standalone synthesis notes, figure excerpts, Literature Synthesis Matrix (Markdown/CSV/LaTeX export), native Knowledge Graph, wiki-links & backlinks, APA/IEEE/MLA/Chicago/Obsidian citations, and offline cross-PDF full-text search.
> • **Learning Studio (FSRS-6):** Source-linked vocabulary cards, conceptual Q&A, multi-cloze, formula recall, S Pen Image Occlusion, on-device FSRS-6 parameter optimizer, incremental reading queue, and `.apkg` / CSV export.
> • **Data Ownership:** Encrypted `.tomevo-backup` ZIP backups and accountless Bring-Your-Own-Sync (SAF folder or HTTPS WebDAV).
>
> **Optional External & On-Device AI Features (Disabled by Default)**
> • On-device Google ML Kit OCR (multi-script), on-device Google Translate (50+ languages), and supported AICore on-device English summarization are OFF by default and require explicit privacy opt-in and model download.
> • External AI assistance (Ask PDF with clickable citations, contextual explanations, Socratic reading, cropped-region Vision analysis, and optional embeddings) is OFF by default. Connect your own API key or local server (built-in EVREN, OpenAI, Anthropic Claude, Google Gemini, OpenRouter, Groq, DeepSeek, Mistral, Ollama, LM Studio, or custom HTTPS OpenAI-compatible endpoints). Only bounded selections, cropped regions, or retrieved passages are sent with your confirmation — whole PDFs are never silently uploaded. AI outputs are labeled, include an in-app flagging tool, and may be inaccurate. External providers may charge separately.
>
> Interface available in English and Turkish. Dictionary packs and offline speech voices are installed separately.

---

## 3. Turkish Store Listing (`tr-TR`)

**Kısa açıklama (≤ 80 karakter — 78 karakter):**
> Çevrimdışı akademik PDF okuyucu, S Pen notları, araştırma ve FSRS-6 çalışma.

**Tam açıklama:**
> Tomevo; akademik PDF okuma, S Pen el yazısı, tahribatsız PDF düzenleme, yapılandırılmış araştırma notları ve FSRS-6 aralıklı tekrar çalışmasını tek bir yerel çalışma alanında birleştiren çevrimdışı öncelikli Android uygulamasıdır. Büyük tabletler ve Samsung DeX masaüstü kullanımı için optimize edilmiştir.
>
> **Temel Çevrimdışı Özellikler (Hesap ve İnternet Gerektirmez)**
> • **Sakin Akademik PDF Okuyucu:** Tek sayfa, çift sayfa, kapaklı çift sayfa, iki sütun odaklama, İçindekiler/yer imi/küçük resim çekmecesi, iç bağlantı geri dönüş geçmişi, satır odak cetveli, grafik renklerini koruyan karanlık modlar (OLED dahil), Orijinal Renk Önizleme ve çevrimdışı sesli okuma (TTS).
> • **Doğal S Pen ve Kalem Deneyimi:** Basınç ve eğim duyarlı Jetpack Ink çizimi, avuç içi reddi, Tut-ve-Düzelt şekiller, düz vurgulayıcı, kısmi/tam silgi, genişletilmiş sanal kenar boşluğu, sayfalar arası kement, havada yan tuş kaydırma ve destekleyen Samsung cihazlarda S Pen Air Actions.
> • **Tahribatsız PDF Düzenleme:** Sayfa Düzenleyici (sıralama, döndürme, çoğaltma, etki uyarılı silme, boş/görsel/PDF sayfası ekleme), Birleştir/Böl, FreeText metin kutuları, AcroForm doldurma, standart PDF anotasyon içe/dışa aktarımı ve Güvenli Farklı Kaydet — orijinal PDF dosyalarınız asla sessizce değiştirilmez.
> • **Araştırma Çalışma Alanı 2.0:** Vurgular, paragraf yorumları, kenar notları, bağımsız sentez notları, şekil kırpma, Literatür Sentez Matrisi (Markdown/CSV/LaTeX), yerel Bilgi Grafiği, wiki bağlantıları, APA/IEEE/MLA/Chicago/Obsidian atıfları ve çevrimdışı çapraz-PDF tam metin arama.
> • **Öğrenme Stüdyosu (FSRS-6):** Kaynağa bağlı kelime kartları, kavram/formül/çoklu boşluk doldurma, S Pen Görsel Örtme (Image Occlusion), cihaz içi FSRS-6 optimizasyonu, artımlı okuma ve `.apkg` / CSV dışa aktarma.
> • **Veri Mülkiyeti:** Parola şifreli `.tomevo-backup` yedekleme ve hesapsız BYOS (SAF klasörü veya HTTPS WebDAV) senkronizasyonu.
>
> **İsteğe Bağlı Cihaz İçi ve Harici Yapay Zeka Özellikleri (Varsayılan Kapalı)**
> • Cihaz içi Google ML Kit OCR, çevrimdışı Google Çeviri (50+ dil) ve destekleyen cihazlarda AICore özetleme varsayılan olarak KAPALIDIR ve ayrı gizlilik onayı gerektirir.
> • Harici yapay zeka asistanı (tıklanabilir `[S#]` kaynaklı PDF'e Sor, bağlamsal açıklama, Sokratik okuma, kırpılmış görsel analizi) varsayılan olarak KAPALIDIR. Kendi API anahtarınız veya yerel sunucunuzla (EVREN, OpenAI, Anthropic Claude, Google Gemini, Ollama, LM Studio veya özel HTTPS OpenAI-uyumlu uç noktalar) çalışır. Yalnızca onayladığınız sınırlı pasajlar veya kırpılmış görseller gönderilir; tüm PDF dosyası asla sessizce yüklenmez. AI çıktıları etiketlenir, uygulama içi bildirim seçeneği içerir ve hatalı olabilir.
>
> Arayüz İngilizce ve Türkçe destekler. Sözlük paketleri ve çevrimdışı TTS sesleri ayrıca eklenir.

---

## 4. Required Real-Device Screenshot Capture Plan (Before Publication)

Capture on physical Galaxy Tab S10 Ultra (2960×1848 landscape + portrait) and a standard Android phone from an actual signed/smoke build:
1. Academic PDF reading in Hue-Preserving Dark Mode + S Pen Hover Dictionary card.
2. Split Workspace 2.0: PDF on left + live Research Note Editor / Ask PDF with `[S#]` citations on right.
3. S Pen Ink annotation with Extended Virtual Margin & Hold-to-Snap diagrams.
4. Page Organizer (`PAGES` mode) with thumbnails & non-destructive revision toolbar.
5. Research Notebook: Literature Synthesis Matrix & Knowledge Graph.
6. Learning Studio: FSRS-6 review session & S Pen Image Occlusion editor.
7. Samsung DeX resizable desktop window with keyboard shortcuts dialog.
