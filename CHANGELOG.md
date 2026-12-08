# Değişiklikler

## 1.3.1

- Ship24 `400/422/403` hata yanıtlarındaki gerçek API hata detayı (`errors[0].message`) artık doğrudan ekranda gösteriliyor.
- Ship24 `Per-Call` ücretsiz plan kullanan hesaplar için `403` yanıtında otomatik `/tracking/search` yedek uç noktası eklendi.
- İlk sorgu hata verdiğinde gönderi detayındaki başlık etiketi artık doğru sağlayıcıyı (`SHIP24 · TAŞIYICI HAREKETLERİ`) gösteriyor.

## 1.3.0

- **Ship24 API desteği:** Ayarlar → Canlı takip bağlantısı altından artık **17TRACK** veya **Ship24 (Gmail)** sağlayıcısı seçilebiliyor.
- Her sağlayıcının API anahtarı Android Keystore AES-GCM ile cihazda ayrı ve şifreli olarak saklanır; yedeklere ve kaynak koda eklenmez.
- Gönderi detayındaki durum rozeti ve hareket başlığı verinin geldiği kaynağı (`17TRACK` veya `Ship24`) dinamik olarak gösterir.
- Ship24 yanıt ayrıştırıcısı ve sağlayıcı geçişi için yeni Java birim testleri ve Playwright arayüz testleri eklendi.

## 1.2.0

### Hata Düzeltmeleri
- Arka plan `JobScheduler` kontrolü artık uygulama her açıldığında zamanlayıcıyı sıfırlamıyor; yalnızca iş yoksa veya aralık değiştiyse yeniden planlanıyor.
- 60 saniyelik yenileme beklemesi artık yalnızca başarılı sorgulara uygulanıyor; ağ/anahtar hatalarından sonra anında tekrar denenebiliyor ve bekleme durumunda doğru bilgi mesajı gösteriliyor.
- Ön planda elle yapılan yenilemelerde tekrar bildirim gönderilmesi engellendi.
- Arka plan ve manuel sorgular ayrı iş parçacığı kuyruklarına taşındı; arka plan taraması manuel yenilemeyi bloklamıyor.
- Ana ekrandaki "Teslim aldığın" sayacı arşivlenmiş gönderileri hariç tutacak şekilde düzeltildi; 17TRACK `Delivered` rozeti tamamlandı stiliyle gösteriliyor.
- Sonradan eklenen posta kodu / telefon son 4 hane bilgileri 17TRACK `changeparam` uç noktasıyla güncelleniyor.
- Yedek dosyası üzerine yazarken Android SAF `"wt"` kesme modu eklendi.
- Koyu tema açılışındaki beyaz ekran parlaması giderildi; `receiveTracking` değişiklik olmadığında açık formu veya haritayı sıfırlamıyor.

### Yeni Özellikler
- **Akıllı takip ekleme:** Takip numarası biçimine göre otomatik firma önerisi, tek dokunuşla panodan takip numarası/firma ayıklama ve Android **Paylaş → KargoPilot** (`ACTION_SEND`) desteği.
- **Toplu yenileme ve ilerleme görünümü:** Ana ekranda "Hepsini yenile", gönderilerde 4 aşamalı ilerleme çubuğu, göreli hareket zamanı ve 4+ gün hareketsizlik uyarısı.
- **Harita iyileştirmeleri:** Tek gönderi haritasında duraklar arası kesikli rota çizgisi (polyline) ve koyu tema harita görünümü.
- **Özel firma yönetimi, yön & sıralama:** Özel firmaları düzenleme/silme, Gelen/Giden kargo etiketi, son eklenen / son hareket / A–Z sıralaması ve teslim edilenler için otomatik arşivleme (7/14/30 gün).
- **Bildirim özelleştirme:** 2/6/12 saat kontrol sıklığı, sessiz saatler (23:00–08:00) ve yalnızca önemli durumlar filtresi.
- **Native Android geliştirmeleri:** Ana ekran Widget'ı, Android 15 (`targetSdk 35`) edge-to-edge uyumu, Android 13+ predictive back desteği, Material You Adaptive/Monochrome ikon, R8 küçültme (`minifyEnabled true`), destekleyen uluslararası firmalarda `{num}` ile doğrudan takip bağlantısı ve isteğe bağlı GitHub Releases güncelleme kontrolü.

## 1.1.2

- Önceki koyu tema görünümü geri geldi. Arka plan ve kartlarda füme tonları, paket çiziminde ve ana düğmelerde daha yumuşak yeşil kullanıldı.

## 1.1.1

- Firma logoları küçük ve sabit kutulara sığdırıldı. Yüklenmeyen görsellerde firma kısaltması gösteriliyor.
- Yurtiçi Kargo, Trendyol Express, CEVA ve YunExpress logoları eklendi.
- Koyu tema füme yüzeyler ve hafif mavi vurgularla yenilendi.
- Gönderi detayından API hesabı olmadan resmî takip sayfasına veya numarası hazır 17TRACK sorgusuna geçilebiliyor. Kolay Gelsin bağlantısı doğrudan gönderi sorgulama formunu açıyor.

## 1.1.0 — 2026-11-22

- Kalıcı açık / koyu / sistem teması ve uyumlu Android sistem çubukları.
- 17TRACK kayıt / sorgu istemcisi; taşıyıcı durumu, hareket geçmişi, kaynak ve zaman bilgileri.
- Android Keystore ile kişisel API anahtarı saklama; anahtarların yedekten ve kaynak koddan ayrılması.
- Android bildirim kanalı, izin akışı, test bildirimi ve 6 saatlik JobScheduler kontrolü; değişmeyen hareketler için tekrar bildirim engeli.
- Koordinat sağlanan hareketlerin OpenStreetMap haritası; koordinat yoksa açık boş durum.
- 31 kaynaklı PNG marka görseli, isteğe bağlı ek sorgu alanları ve eski yedek uyumluluğu.
- 9 Java birim testi; açık/koyu tema, harita ve servis hata durumları için arayüz testleri.

Gerçek taşıyıcı testi API hesabı sağlanamadığından doğrulanmadı; sentetik yanıt testleri gerçek gönderi sonucu olarak sunulmaz.

## 1.0.2 — 2026-11-21

- GitHub Android SDK kurulumu artık kaldırılan eski `tools` paketini istemiyor; yalnızca gerekli platform araçlarını kuruyor.

## 1.0.1 — 2026-11-21

- GitHub derleme ortamı, Playwright ile uyumlu Ubuntu 24.04 sürümüne sabitlendi.
- Netlog ve CEVA / Borusan resmî bağlantıları güncellendi.
- Güncel resmî adresi doğrulanamayan Kargomsende için açıkça belirtilen 17TRACK alternatifi kullanıldı; sonuç garantisi verilmez.

## 1.0.0 — 2026-11-21

- Türkçe, çevrimdışı çalışan gönderi düzenleme arayüzü.
- Türkiye ve dünyadan 35 firma, 17TRACK seçeneği ve özel HTTPS firma bağlantıları.
- Takip numarası kopyalama ve resmî sorgulama sayfasını tarayıcıda açma.
- Gönderi adları, notlar, düzenleme, arşiv ve kullanıcının teslim işareti.
- Firma arama, favoriler, JSON yedekleme ve geri yükleme.
- İmzalı Android APK ve etiketlerle GitHub Releases yayımlama iş akışı.

Bu sürüm taşıyıcı API’lerinden canlı durum almaz ve otomatik bildirim göndermez.
