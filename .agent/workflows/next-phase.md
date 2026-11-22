---
description: Planın sıradaki tamamlanmamış fazını uygular, doğrular ve task.md dosyasını günceller.
---

1. `docs/implementation_plan.md` ve `docs/task.md` dosyalarını oku.
2. `docs/task.md` içindeki işaretlenmemiş (`- [ ]`) **ilk fazı** tespit et.
3. YALNIZCA bu fazın kapsamındaki dosyaları oluştur veya güncelle. Sonraki fazlara kesinlikle geçme.
4. Placeholder, `TODO` veya eksik implementasyon bırakma; üretime hazır (production-ready) kod yaz.
5. Faz bitiminde ilgili build, typecheck, linter veya test komutlarını terminalde çalıştır.
6. Tüm kontroller hatasız geçerse `docs/task.md` içindeki ilgili maddeleri `- [x]` olarak işaretle.
7. Değiştirilen dosyaların listesini, çalıştırılan doğrulama komutlarının çıktısını ve sıradaki fazın özetini raporla; ardından DUR ve onay bekle.
