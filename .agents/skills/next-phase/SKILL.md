---
name: next-phase
description: Planın sıradaki tamamlanmamış fazını uygular, doğrular ve task.md dosyasını günceller.
---

# Next Phase

1. `docs/implementation_plan.md` ve `docs/task.md` dosyalarını oku.
2. `docs/task.md` içindeki işaretlenmemiş (`- [ ]`) **ilk fazı** tespit et.
3. Tespit edilen fazın başlığında veya `docs/implementation_plan.md` bölümünde `docs/prompts/*.md` altında bir **Referans Master Prompt** bağlantısı varsa, uygulamaya başlamadan önce ilgili prompt dosyasını da oku. Kapsam, mühendislik kuralları, doğrulama kapıları ve beklenen doküman çıktıları için her iki belgeyi birlikte esas al (çakışma hâlinde mevcut çoklu AI sağlayıcı mimarisi ve `docs/implementation_plan.md` Bölüm 0 değişmez ilkeleri önceliklidir).
4. YALNIZCA bu fazın kapsamındaki dosyaları oluştur veya güncelle. Sonraki fazlara kesinlikle geçme.
5. Placeholder, `TODO` veya eksik implementasyon bırakma; üretime hazır (production-ready) kod yaz.
6. Faz bitiminde ilgili build, typecheck, linter veya test komutlarını terminalde çalıştır.
7. Tüm kontroller hatasız geçerse `docs/task.md` içindeki ilgili maddeleri `- [x]` olarak işaretle (fiziksel cihaz gerektiren maddeleri yalnızca gerçek cihazda doğrulandıysa işaretle).
8. Değiştirilen dosyaların listesini, çalıştırılan doğrulama komutlarının çıktısını ve sıradaki fazın özetini raporla; ardından DUR ve onay bekle.
