# MLBB Koç

Mobile Legends: Bang Bang maçını ekrandan izler, Gemini ile analiz eder.

- **Canlı:** Oyunun üstündeki panelde anlık uyarı (⚠), güçlü yön (✔), eksik (✖)
- **Maç sonu:** Puanlı rapor: güçlü yönler, eksikler, kritik anlar, 3 öneri
- **Odak:** Savaş/pozisyon, harita/hedefler (Turtle, Lord, kule, rotasyon)

## Kurulum
1. [Releases](../../releases/latest) → `MlbbAnaliz.apk` indir, kur.
2. Ücretsiz API anahtarı al: https://aistudio.google.com/apikey → uygulamaya yapıştır → **Bağlantıyı test et**.
3. **Başlat** → panel izni ve ekran kaydı iznini ver → MLBB otomatik açılır.
4. Maç bitince paneldeki **■** veya bildirimdeki **Maçı bitir** → rapor uygulamada.

## Notlar
- Analiz aralığı 5–30 sn. Ücretsiz kotada "Kota doldu" görürsen aralığı artır.
- Model alanı boşsa `gemini-flash-latest` kullanılır.
- Oyun üstü panel Moonton kurallarına göre ban riski taşıyabilir.
