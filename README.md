# OA Işık

Odadaki ışıkları tek yerden yönetmek için kişisel proje.

## OA Işık Merkez (Windows) — asıl yol

Bilgisayarda çalışan küçük bir program (`merkez/`). Işıklarla o konuşur, telefon ve bilgisayar
aynı web panelini kullanır.

- **Neon İp:** Wi-Fi (Govee LAN API). Tarama bilgisayarın her ağ kartından yapılır, Mobil etkin nokta dahil.
- **Govee Şerit:** Bluetooth (deneysel). Govee Home telefonda açıkken bağlanamayabilir.
- **Tuya Şerit:** sonraki sürümde.
- Efektler (Nefes, Gökkuşağı) ve modlar bilgisayarda çalışır, telefonun açık kalması gerekmez.
- NFC etiketleri için hazır adresler: `http://<bilgisayar>:8642/mod/uyku` gibi.

### Kurulum
1. Releases → **OA Işık Merkez** sayfasından `OA-Isik-Merkez.exe`'yi indir ve çalıştır.
   Windows "bilinmeyen yayımcı" uyarısı verirse **Ek bilgi → Yine de çalıştır**.
2. Windows Güvenlik Duvarı sorarsa **Özel ve Ortak** ağların ikisine de izin ver.
3. Panel tarayıcıda açılır (`http://localhost:8642`). Telefonda panelde yazan adresi aç,
   tarayıcı menüsünden **Ana ekrana ekle**.
4. Saatin yanındaki simgeye sağ tıkla → **Windows açılınca başlat**.

Ayarlar ve kayıt: `%APPDATA%\OA Isik\`.

## Android uygulaması (`app/`) — ilk deneme

## Şu anki sürüm (0.1)

- **Govee Neon İp** ev Wi-Fi'ında kendiliğinden bulunur (Govee LAN API).
- Aç/kapat, parlaklık, renk tonu çubuğu ve 8 hazır renk.
- İki efekt: **Nefes** ve **Gökkuşağı** (telefon çalıştırır, uygulama açıkken sürer).
- Işık bulunamazsa IP adresi elle girilebilir.
- Govee Şerit (Bluetooth) ve Tuya Şerit sonraki sürümlerde.

## Kurulum

1. Govee Home'da Neon İp'in ayarlarından **LAN Control**'ü aç.
2. Bu depoda **Releases → Son sürüm** sayfasından `oa-isik.apk`'yı telefona indir.
3. Dosyayı aç, Android "bilinmeyen uygulamalar" izni isterse ver ve kur.
4. Telefon ev Wi-Fi'ındayken uygulamayı aç.

Her `main` gönderiminde GitHub Actions APK'yı yeniden derler ve "Son sürüm" sayfasını günceller.
Uygulama her seferinde aynı anahtarla imzalanır, yeni APK eskisinin üstüne kurulur.

## Yol haritası

1. ~~Altyapı ve derleme~~
2. ~~Neon İp: Wi-Fi kontrolü~~
3. Neon İp: bölge bölge kendi animasyonlarımız
4. Govee Şerit: Bluetooth + Govee sahneleri
5. Tuya Şerit: local key ile Wi-Fi kontrolü
6. Modlar (gün doğumu, gün batımı, Pomodoro) ve NFC etiketleri
7. Bilgisayar: Wake-on-LAN ve Windows yardımcı programı
8. Akıllı prizler ve IR kumanda
