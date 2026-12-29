# Türkçe UI test otomasyonu geliştirme planı

## Faz 1 — Çalışan proje

**Uygulama durumu.** Maven entegrasyonu, JSON Registry ve üç framework için ekran işlemleri çalışıyor. Dosya içe alma, parametreli ortak adımlar ve hazırlık/temizlik blokları eklendi. Çalışma zamanı değişkenleri, ayar ve sır okuma, tip kontrollü Java yardımcı işlem çağrıları ve senaryo başına koşum bağlamı uygulanmıştır. Aynı dosyada birden fazla senaryo desteklenir. Ortak adımlar çağrı bağlamına göre özelleştirilmiş Java metotları olarak üretilir. Sayfa adresi ve DOM doğrulamaları üç hedefte ortak kuralları kullanır. Güncel kapsam ve koşum bilgileri README.md, örnekler ve Java karşılıkları dil-sozlesmesi.md içindedir.

İlk teslimde kullanıcı UTF-8 bir `.testtr` dosyasına tam Türkçe cümlelerle senaryo yazar ve kendi Object Registry dosyasını test projesine ekler. Projenin normal Maven test yaşam döngüsü Türkçe senaryoları Java'ya dönüştürür, derler ve POM'da seçilen Selenide, Playwright Java veya Selenium WebDriver hedefiyle tarayıcıda çalıştırır.

### 1. Java projesini kur

**Yerleşim.** Maven kök projesinde `compiler`, `maven-plugin`, `runner-support` ve `example-tests` modülleri kullan. Derleyici dosya girdilerini ve tanıları yönetir. Maven eklentisi derleyiciyi test kaynakları üretilirken çağırır. Koşum desteği kaynak konumlarını, sır okumayı ve yardımcı işlem çağrılarını sağlar. Örnek test modülü üretilen kaynakları Maven test kaynaklarına ekler.

**Bağımlılık yönü.** Maven eklentisi derleyiciyi kullanır. Üretilen Java testleri koşum desteğine, JUnit 5'e ve seçilen framework'e bağlanır. Derleyicinin bir tarayıcıya veya test projesine erişmesi gerekmez.

**Çıkış ölçütü.** Windows'ta `mvnw.cmd clean verify`, Unix ortamında `./mvnw clean verify` JDK 17 ile çalışır. Örnek test modülü Maven eklentisini POM üzerinden kullanır. Windows doğrulaması tamamlandı. Ubuntu ve Windows koşumları [23 Aralık 2026 CI koşumunda](https://github.com/hburaksavas/automation-workbench/actions/runs/51175472531) üç profilde de geçti.

- [x] Java 17 ve Maven Wrapper ile Windows ve CI üzerinde kullanılabilen bir proje kur. Derleme hedefini Java 17 olarak sabitle.
- [x] Java 17 ile uyumlu JUnit 5, Selenide, Playwright Java ve Selenium WebDriver sürümlerini seç ve sabitle. İlk tarayıcı hedefi Chrome olsun.
- [x] Derleyici çekirdeğini Maven entegrasyonundan ayır ve Java kütüphanesi olarak paketle.

### 2. Türkçe dil sözleşmesini yaz

**Belge düzeni.** Dosya başında kullanımlar, ardından ortak adımlar, hazırlık, senaryolar ve temizlik gelir. Hazırlık ve temizlik dosya başına en fazla bir kez tanımlanır. Bir dosya birden fazla senaryo içerebilir. Girintiler okunabilirlik içindir. Adım başına bir satır, cümle sonunda nokta ve blok başlıklarında tanımlı ayraç kullanılır. Çift tırnak içindeki değerlerde tırnak ve ters eğik çizgi kaçışları desteklenir.

| İşlev | Standart kalıp örnekleri |
|---|---|
| Dosya ve blok | `"ortak/oturum.testtr" dosyası kullanılır.` · `Senaryo: "Kredi açılır".` · `Senaryo sonu.` |
| Yaşam döngüsü | `Her senaryodan önce:` · `Hazırlık sonu.` · `Her senaryodan sonra:` · `Temizlik sonu.` |
| Ortak adım | `Ortak adım: "Uygulamaya giriş yap".` · `"Kullanıcı adı" adlı metin alınır.` · `"Parola" adlı gizli değer alınır.` · `Ortak adım sonu.` |
| Çağrı | `"Uygulamaya giriş yap" ortak adımı uygulanır:` · `"Parola" girdisine "Parola" değişkeninin değeri verilir.` · `Ortak adım çağrısı sonu.` |
| Yardımcı işlem | `"Test müşterisi oluştur" yardımcı işlemi çalıştırılır:` · `"Müşteri türü" girdisine "Bireysel" verilir.` · `Sonuç "Müşteri numarası" değişkenine alınır.` · `Yardımcı işlem çağrısı sonu.` |
| Değer alma | `"Kullanıcı adı" ayarı "Kullanıcı" değişkenine alınır.` · `"Parola" sırrı "Parola" değişkenine alınır.` · `"Müşteri Numarası" alanının değeri "Numara" değişkenine alınır.` |
| Gezinme | `"Giriş" sayfası açılır.` · `"Ana Sayfa" sayfası açık olmalıdır.` |
| Alan ve tıklama | `"Tutar" alanına "1000" yazılır.` · `"Tutar" alanına "Değer" değişkeninin değeri yazılır.` · `"Tutar" alanı temizlenir.` · `"Tutar" alanından sekme tuşuyla çıkılır.` · `"Kaydet" düğmesine tıklanır.` |
| Seçim | `"Para Birimi" listesinden "Türk Lirası" seçilir.` · `"Onay" onay kutusu işaretlenir.` · `"Onay" onay kutusunun işareti kaldırılır.` |
| Durum doğrulama | `"Mesaj" görünür olmalıdır.` · `"Mesaj" görünür olmamalıdır.` · `"Kaydet" düğmesi etkin olmalıdır.` · `"Kaydet" düğmesi devre dışı olmalıdır.` |
| Metin ve değer doğrulama | `"Mesaj" metni "Tamamlandı" olmalıdır.` · `"Mesaj" metni "tamam" ifadesini içermelidir.` · `"Tutar" alanının değeri "1000" olmalıdır.` · `"Tutar" alanı boş olmalıdır.` |
| Seçim doğrulama | `"Para Birimi" listesinde "Türk Lirası" seçili olmalıdır.` · `"Onay" onay kutusu işaretli olmalıdır.` · `"Onay" onay kutusu işaretsiz olmalıdır.` |

**İşlem anlamları.** Alan doldurma mevcut değeri değiştirir. Seçim görünen seçenek metnini kullanır. Boş alan doğrulaması alanın değerini kontrol eder. Onay kutusuna istenen durum zaten sağlanıyorsa işlem yapmaz. Sayfa doğrulamasında Registry'deki adres ve mevcut tarayıcı adresi için yol, sorgu ve son eğik çizgi karşılaştırma kuralları açıkça tanımlanır. Metin doğrulamasında büyük-küçük harf ve boşluk davranışı, üç hedefteki uygulamasıyla birlikte sözleşmeye yazılır.

**Çıkış ölçütü.** Her kalıp için geçerli örnek, bozuk örnek ve beklenen Java işlemi tanımlanır.

- [x] Dosya içe alma, senaryo, ortak adım, hazırlık ve temizlik bloklarının tam sözcüklü yazımını tanımla.
- [x] Sayfa açma, tıklama, alan doldurma ve temizleme, Tab ile odaktan çıkma, listeden seçim ve onay kutusu işlemlerini tanımla.
- [x] Sayfa, görünürlük, tam ve kısmi metin, alan değeri, boşluk, etkinlik ve seçim durumu doğrulamalarını tanımla. Her kalıbın üç framework'teki karşılığını ve karşılaştırma davranışını belirt.
- [x] Tırnak içindeki metinlerde kaçışları, boş satırları ve Türkçe karakterleri tanımla. Desteklenen her kalıp için örnek ver.

### 3. Ayrıştırma ve doğrulama katmanını geliştir

**İş sırası.** Önce UTF-8 dosyayı oku ve blok sınırlarını tanı. Sonra adımları tipli kayıtlara dönüştür. Ardından içe alma grafiğini çöz, değişkenleri ve çağrı imzalarını denetle, Registry'deki referansları bağla. Bir tanı varsa koşumu başlatma.

**Object Registry.** İlk biçim olarak UTF-8 JSON önerilir. Sayfa adı ve adresi ile sayfaya bağlı obje adı, tipi ve locator bilgisi yeterli. Kullanıcı dosyayı kendisi düzenler. İlk sürümde aynı sayfadaki farklı objeler benzersiz adlarla tanımlanır. Derleyici sayfa açma ve sayfa doğrulama adımları üzerinden kapsamı izler. Ortak adımın bir objeyi kullanmadan önce hangi sayfada çalıştığı açıkça belirlenebilmelidir.

**Tanılar.** Dosya, satır, mümkünse sütun, hata kodu ve Türkçe açıklama üret. Örnek `kredi.testtr:7:3 [NESNE_BULUNAMADI] "Kaydet" düğmesi "Kredi Açılış" sayfasında tanımlı değil.`

**Çıkış ölçütü.** Türkçe karakterler ve Windows satır sonları doğru işlenir. Tekrarlı tanım, bozuk tırnak, döngüsel çağrı, eksik parametre ve yanlış obje tipi ayrı ayrı doğrulanır.

- [x] Satır bazlı parser ile senaryo, adım, değer ve çağrıları tipli bir modele dönüştür. Her düğümün kaynak dosyasını ve satırını sakla.
- [x] Kullanıcının hazırladığı Object Registry için tek bir dosya biçimi seç ve örneğini ver. Sayfa ve obje başvurularını doğrula. Eksik veya belirsiz eşleşmeleri ilgili Türkçe satırda göster.
- [x] İçe alınan dosyaları, ortak adım çağrılarını, zorunlu girdileri, tipleri ve değişken kapsamını doğrula. Döngüsel içe alma ve ortak adım çağrılarını derleme hatası olarak bildir.

### 4. Ortak akışları ve yardımcı işlemleri bağla

**Giriş akışı.** Ortak giriş dosyası kullanıcı adı ve parola alır, giriş sayfasını açar, alanları doldurur ve beklenen sayfanın açıldığını doğrular. Her senaryoda giriş gereken dosyalarda hazırlıktan çağrılır. Giriş davranışının kendisini sınayan senaryolar giriş adımını kendi akışında kullanır.

**Değişken kapsamı.** Hazırlığın ürettiği değerler ilgili senaryoda kullanılabilir. Ortak adım kendi yerel değerleri ve parametreleriyle çalışır. Temizlik, hazırlık tamamlanmadan da çağrılabileceği için koşum kimliğine göre çalışır ve eksik veriyi güvenli biçimde ele alır.

**Yardımcı işlem sözleşmesi.** Ad, izin verilen girdiler, tipler ve varsa dönüş değeri test projesinde kayıt altına alınır. Derleyici bu imzaları okur. Koşumda kayıtlı Java uygulaması çağrılır. Örnek proje müşteri oluşturmayı ve koşum kimliğine bağlı temizliği gösterir. Sırlar ortamdan okunur ve sır kullanan adımlarda raporlanan değerler maskelenir.

**Çıkış ölçütü.** Giriş akışı iki senaryoda tekrar kullanılır. Yardımcı işlemin sonucu sonraki bir alan adımına aktarılır. Hazırlık hatasında temizlik çalışır ve ilk hata raporda korunur.

- [x] Parametreli ortak adımları destekle. Giriş akışını ayrı bir `.testtr` dosyasında tanımla ve hem senaryodan hem hazırlık bloğundan çağırmayı göster.
- [x] Ayarları ve sırları çalışma anında çöz. Parola gibi sırların üretilen Java koduna, hata mesajlarına ve raporlara yazılmasını engelle.
- [x] Test projesinde kayıtlı Java yardımcı işlemlerine tipli girdi ve sonuç bağla. Bir mevcut betik gerekiyorsa çağrısını bu Java işleminin arkasında tut.
- [x] Hazırlık ve temizliği senaryo başına çalıştır. Hazırlık yarıda kaldığında da temizliği dene. Test ve temizlik birlikte başarısız olursa iki hatayı da raporla.

### 5. Java kod üretimini tamamla

**Üretim kuralları.** Her senaryoyu seçilebilir bir JUnit testi olarak üret. Türkçe görünen adı koru ve Java sınıf ve metot adlarını kararlı, çakışmasız biçimde üret. Kodu örnek projenin `target/generated-test-sources` alanında tut. Her koşumda yalnızca seçilen güncel kaynakları test derlemesine ekle.

**Kaynak eşleme.** Üretilen adımın Java konumunu Türkçe kaynak konumuyla ilişkilendir. Ortak çağrıda çağrı zincirini koru. JUnit sonucunda senaryo adı, adım ve beklenen ile gözlenen değerler mevcutsa gösterilir. Sır içeren değerler maskelenir.

**Çıkış ölçütü.** Aynı senaryo, Registry ve yardımcı işlem sözleşmesi iki derlemede aynı Java çıktısını verir. Tırnak, ters eğik çizgi ve Türkçe karakter içeren değerlerle üretilen kaynak JDK 17'de derlenir.

- [x] Doğrulanmış modelden okunabilir seçilen framework için Java 17 ve JUnit 5 kaynak kodu üret. Ortak adımları yardımcı metotlara dönüştür.
- [x] Aynı girdilerle aynı çıktıyı üret. Üretilen dosyaları kullanıcı kaynaklarından ayrı tut ve Türkçe metinleri Java koduna güvenli biçimde aktar.
- [x] Java koşum hatasını Türkçe kaynak satırına bağla. Ortak adım hatasında çağrı satırını ve ortak dosyadaki başarısız satırı göster.

### Kod üretim hedefleri ve ortak sözleşme

- [x] Derleyici, Türkçe senaryoyu sayfa, çözülmüş obje, aksiyon, doğrulama, ortak çağrı ve kaynak konumu içeren framework bağımsız bir modele dönüştürür.
- [x] Selenide, Playwright Java ve Selenium WebDriver için ayrı Java kod üreticileri geliştir. Her üretici seçilen framework'ün çağrılarını ve gereken tarayıcı yaşam döngüsünü üretir. JUnit, yardımcı işlemler ve Türkçe kaynak eşleme ortak kalır.
- [x] Hedefi POM'da açıkça seç. Maven eklentisi ilgili üreticiyi çağırır. Test projesi seçtiği hedefin koşum bağımlılıklarını kullanır. Örnek projede üç ayrı Maven profiliyle her hedefi bağımsız doğrula.
- [x] Registry için üç hedefte kullanılabilen locator türlerini tanımla. Bir hedefin desteklemediği locator veya işlem varsa kaynak üretiminde Türkçe dosya ve satırla hata ver.
- [x] Bekleme, tam metin eşleşmesi, görünmezlik, etkinlik ve seçim davranışlarını ortak dil sözleşmesinde tanımla. Her hedefte aynı anlamı doğrula. Selenium tarafında gereken açık beklemeleri üret.
- [x] Aynı senaryo ve Registry ile üç hedefi ayrı ayrı çalıştır. Ortak giriş akışı geçmeli, bilinçli bozulan doğrulama üçünde de aynı Türkçe adımda başarısız olmalı ve elle yazılmış JUnit testleri normal Maven akışında çalışmalı.

**Uygulama sırası.** Önce Selenide ile Maven kaynak üretimi ve tarayıcı koşumunu uçtan uca doğrula. Ardından Playwright Java ve Selenium üreticilerini ekle. Faz 1 kabulü üç hedefin de aynı dil sözleşmesini karşılamasını gerektirir.
### 6. Maven test yaşam döngüsüne entegre et

| Maven aşaması | Yapılacak iş |
|---|---|
| `generate-test-sources` | Projenin POM'unda yapılandırılan entegrasyon Java derleyici çekirdeğini çağırır. Senaryoları, Registry'yi ve yardımcı işlem imzalarını doğrular. Java kaynaklarını `target` altında üretir ve Maven'a test kaynağı olarak kaydeder. |
| `test-compile` | Maven Compiler Plugin, üretilen testleri ve mevcut Java testlerini projenin JDK 17 ayarlarıyla derler. |
| `test` | Surefire, mevcut JUnit testleriyle birlikte yapılandırmaya dahil edilen UI testlerini çalıştırır. Sonuçlar normal Maven test raporlarında görünür. |

**Proje ayarları.** Senaryo dizini, Registry yolu ve üretilen kaynak dizini POM'da tanımlanır. Test projesi taban adresini ve tarayıcı ayarlarını sağlar. Tarayıcı gerektiren testler proje profiliyle ayrıca seçilebilir. UI testlerini entegrasyon testi olarak ayıran projelerde aynı kaynak üretim aşaması kullanılır ve tarayıcı koşumu Failsafe'e bağlanabilir.

**Çıkış ölçütü.** Maven test yaşam döngüsü hem elle yazılmış hem üretilen testleri derleyip çalıştırır. Türkçe senaryoda hata varsa Maven derlemesi `generate-test-sources` aşamasında ilgili dosya ve satırla durur. Tarayıcıda başarısız olan bir doğrulama JUnit raporunda Türkçe kaynak konumuyla görünür.

- [x] Maven kaynak üretimini üç hedefle çalıştırılabilen örnek Maven test projesinin POM'una bağla ve silinen senaryoların eski Java çıktılarının koşuma girmediğini doğrula.
- [x] Örnek projede mevcut bir Java birim testiyle üretilen UI testinin Maven yaşam döngüsünde birlikte çalıştığını göster.
- [x] DSL hatalarını Maven kaynak üretimi hatası olarak, başarısız doğrulamaları ise JUnit test sonucu olarak raporla.

### 7. İlk teslimi uçtan uca doğrula

| Durum | Beklenen sonuç |
|---|---|
| Geçerli senaryo ve ortak giriş | Java üretilir, Chrome açılır ve test geçer. |
| İş kuralına aykırı UI davranışı | Test başarısız olur ve Türkçe doğrulama satırı gösterilir. |
| Ortak giriş adımı başarısız | Rapor senaryodaki çağrı ve ortak dosyadaki hata satırını gösterir. |
| Hatalı Türkçe cümle veya eksik obje | Konumlu hata gösterilir ve koşum başlamaz. |
| Eksik sır veya başarısız hazırlık | Hata kaydedilir ve temizlik bloğu denenir. |
| Test ve temizlik birlikte başarısız | Birincil hata ile temizlik hatası ayrı görünür. |
| Ardışık koşumlar | Önceki üretimden kalan testler sonraki seçime karışmaz. |

**Teslim içeriği.** Kaynak kodu, Java 17 uyumlu Maven eklentisi, Maven Wrapper, dil sözleşmesi, üç hedefle çalıştırılabilen örnek Maven test projesi, yerelde çalıştırılabilen test ekranı, örnek Registry ve ortak giriş ile yardımcı işlem kullanan senaryolar. README kurulum, derleme, koşum ve hata okuma adımlarını kapsar.

- [x] JDK 17 ile temiz ortamda Maven Wrapper üzerinden projeyi derle ve test yaşam döngüsünü çalıştır.
- [x] Örnek test uygulamasında ortak giriş adımını kullanan başarılı bir senaryoyu tarayıcıda çalıştır.
- [x] Beklenen iş davranışı karşılanmadığında koşumun başarısız olduğunu ve doğru Türkçe doğrulama satırını gösterdiğini doğrula.
- [x] Hatalı Türkçe adım veya eksik Registry kaydı bulunduğunda tarayıcı koşumunun başlamadığını doğrula.
- [x] Kayıtlı yardımcı işlemle test verisi oluşturma, dönen değeri kullanma ve başarısız koşumdan sonra veriyi temizleme akışını doğrula.
- [x] Kurulumdan koşuma kadar gerekli komutları, örnek senaryoları ve Registry dosyasını projeyle birlikte teslim et.

## Faz 2 — VS Code eklentisi

- [x] TypeScript eklentisinde sözdizimi renklendirme, tam cümle şablonları, ortak adım ve obje adı önerileri ekle.
- [x] Derleyici çekirdeği üzerinden hata gösterimi ve Java önizlemesi ekle. Editörden test çalıştırmayı projenin Maven yaşam döngüsüne bağla. Dil kurallarını derleyicide tut.

## Uzun vadeli hedef

Onaylı bir gereksinim veya kod değişikliği geldiğinde sistem etkiyi belirler, mevcut kapsamı kontrol eder, eksik senaryoları üretir, gerekiyorsa obje ve test verisi hazırlar, Maven üzerinden testleri çalıştırır ve sonucu kanıtlarıyla kaydeder. Başarısız koşumlarda neden sınıflandırılır ve doğrulanabilir bakım değişiklikleri uygulanır. Yetki sınırları ve incelemeye düşen durumlar proje politikasıyla belirlenir.

## Faz 3 — İzlenebilir ve tekrarlanabilir CI koşumu

- [x] Senaryo kimliğini ve gereksinim bağlantısını kaynak dosyadan JUnit raporuna kadar taşı. Koşum kaydına kod, Registry ve derleyici sürümünü ekle.
- [x] CI'da Maven test akışını çalıştır. Test ortamı, kullanıcı ve veri hazırlığını kayıtlı yardımcı işlemlere bağla. Her koşuma ayrı veri kapsamı ver ve temizlik sonucunu kaydet.
- [x] Başarısız adımın Türkçe konumunu ve uygun tarayıcı kanıtını sakla. Sırları ve hassas test verisini raporlarda maskele.

Windows'ta CI için kullanılan Maven komutları ve XML dışa aktarımı üç profilde yerel olarak doğrulandı. Ubuntu ve Windows koşumları ile XML çıktılarının yüklenmesi [23 Aralık 2026 CI koşumunda](https://github.com/hburaksavas/automation-workbench/actions/runs/51175472531) doğrulandı.

**Kabul ölçütü.** Aynı sürümlerle koşum tekrarlanabilir. Bir rapordan ilgili senaryoya, gereksinime ve kullanılan girdilere ulaşılabilir.

Her senaryo kendi `runId` değeriyle ayrı veri kullanır. Ortam ve kullanıcı gibi ortak hazırlıklar, `helpers.json` kaydındaki `"scope": "run"` ile koşumda bir kez yapılır ve son senaryodan sonra temizlenir. `testtr.runScope` bütün koşumu tanımlar; CI bunu koşum numarasından üretir. Ortak verinin temizlik sonucu `target/testtr-run` altına yazılır, temizlik hatası Maven koşumunu başarısız yapar. 29 Aralık 2026'da Windows'ta üç tarayıcı profilinde, ayrıca hazırlığın ve temizliğin başarısız olduğu gerçek koşumlarda doğrulandı. Zorla kapatılan koşumun artıkları kimlikle bulunabilir, ama kendiliğinden silinmez.

## Faz 4 — AI ile gereksinimden senaryo üretimi

İlk altyapı adımı uygulandı: isteğe bağlı `requirements.json` kataloğu kimlik, sürüm, onay durumu ve gereksinim metnini alır. Maven bilinmeyen veya onaylanmamış senaryo bağlantılarını kaynak satırında reddeder; onaylı bağlantının sürümünü ve katalog özetini JUnit kaydına taşır. Ayrıntılar `gereksinimler.md` içindedir. AI öneri akışının güncel durumu aşağıdadır. Katalog testleri [23 Aralık 2026 CI koşumunda](https://github.com/hburaksavas/automation-workbench/actions/runs/51175472531) Ubuntu'da da geçti.

`testtr:draft` ile ilk AI öneri akışı eklendi: Responses API'ye onaylı gereksinimler, Registry ve mevcut senaryolar verilir; yapılandırılmış taslaklar mevcut derleyicide doğrulanır, sınırlı düzeltme denemesi yapılır ve belirsizlikler inceleme listesine ayrılır. Taslaklar ayrı dizinde kalır; normal test kaynaklarına otomatik alınmaz. Çevrimdışı kabul akışı bağımsız tüketici projede örnek taslağı tarayıcıda çalıştırır. `run_drafts.py` taslakları modülün geçici kopyasında Maven ile çalıştırır; gereksinim, durulan adım ve gözlenen değerle arayüz uyuşmazlığını inceleme raporuna yazar. Geçen, çelişen ve tamamlanamayan hazır taslaklar 26 Aralık 2026'da Windows'ta gerçek tarayıcıyla doğrulandı. Canlı deneme için gereksinim şablonu, inceleme kaydı ve kabul ölçümü `canli-deneme/README.md` içinde hazırdır. Canlı model çağrısı ve gerçek gereksinimlerle kapsam kalitesi henüz doğrulanmadığından Faz 4 kabulü tamamlanmış sayılmaz. Ayrıntılar `ai-taslaklar.md` içindedir.

- [ ] Onaylı gereksinimleri kimlik ve sürümüyle al. AI, mevcut senaryoları dikkate alarak eksik pozitif, negatif ve sınır durumları için Türkçe senaryo taslakları üretir.
- [ ] Her beklenen sonucu bir gereksinim veya kullanıcı onayına bağla. Çelişkili gereksinimleri ve tanımsız adımları inceleme kuyruğuna ayır.
- [ ] Taslakları mevcut derleyiciye ver. Derleme tanılarıyla sınırlı düzeltme denemeleri yap, ardından Maven ile çalıştır ve farkı incelemeye sun.

**Kabul ölçütü.** Bir gereksinim değişikliğinden izlenebilir, derlenebilir ve çalıştırılmış bir senaryo önerisi çıkar. Çalışan UI ile gereksinim çelişirse rapor bu farkı gösterir.

## Faz 5 — Değişiklik etkisi ve otomatik obje keşfi

İlk sürüm uygulandı: `testtr:impact` temel Git revizyonundan mevcut çalışma ağacına değişiklikleri alır; dosya kalıplarıyla sayfa eşlemesi, ortak adım çağrı zincirleri ve yaşam döngüsü adımları üzerinden gerekçeli senaryo listesi üretir. `.js`, `.jsx`, `.ts`, `.tsx` veya başka uzantılar desteklenir. Ortak girdiler ve belirsiz değişiklikler tüm TestTR senaryolarını seçtirir. Canlı DOM keşfi ve Registry önerisi bağımsız Discovery projesinde uygulanmıştır; React kaynağından aday çıkarma da eklendi. Gerçek bir React projesinde denenmediğinden ve kapsam boşluğu taslak üretimine kendiliğinden bağlanmadığından faz tamamlanmış sayılmaz. Ayrıntılar `etki-analizi.md` içindedir.

Seçilen testlerin koşumu eklendi: tek test modülünde `testtr:select test`, güncel etki raporundaki senaryoları aynı Maven oturumunda Surefire'a aktarır. Boş seçim testleri atlar; geniş seçim tüm TestTR senaryolarını çalıştırır. Elle yazılmış Java ve Cucumber testleri yalnızca bu açık seçim komutunda kapsam dışındadır; normal Maven komutu değişmez. Import bağlantılarının güncel durumu aşağıdadır.

İsteğe bağlı statik import grafiği eklendi: yapılandırılan kaynak köklerinde sayfaya eşlenen dosyalardan yerel import/re-export zincirleri izlenir. JavaScript ve TypeScript, dizin index dosyaları, açık alias eşlemeleri ve sabit metinli dinamik importlar desteklenir. Bileşen değişiklikleri gerekçeli dosya zinciriyle sayfa testlerine bağlanır. Çözülemeyen/dinamik bağlantılar geniş seçime neden olur. React Router tanımları isteğe bağlı olarak okunur: Registry adresleri route bileşenlerine bağlanır, route dosyası temel revizyonla karşılaştırılır ve senaryosu olmayan etkilenmiş route'lar `coverageGaps` listesine yazılır. Tam AST/bundler çözümlemesi ve dosya tabanlı route'lar henüz desteklenmiyor; kapsam boşluğu Faz 4'ü kendiliğinden tetiklemez. Registry önerisi canlı DOM'dan Discovery ile, React kaynağından `testtr:react-registry` ile üretilir.

Tek komutlu akış eklendi: `change_flow.py`, değişikliği ortak atayla karşılaştırır, seçilen senaryoları çalıştırır ve her kapsam boşluğu için sıradaki eksiği (Registry sayfası, obje, gereksinim) veya taslak üretimine hazır olduğunu raporlar. Model çağırmaz. 28 Aralık 2026'da Windows'ta küçük bir Git/Maven projesinde gerçek tarayıcıyla doğrulandı. Aynı değerlendirme MCP'de `check_change` aracıyla ve VS Code'da ayrı bir komutla da kullanılabilir; kabul testi iki yolun aynı kararı verdiğini sınar.

29 Aralık 2026'da Windows'ta Vite, TypeScript, React Router ve Material UI kullanan, girişle korunan beş sayfalık bir deneme uygulamasında sınandı. On iki değişikliğin hiçbirinde gerekli senaryo kaçmadı. Bulunan beş sorun düzeltildi: girişten sonra başka sayfada kalan Registry doğrulaması, React'in ürettiği geçici id'nin locator olarak önerilmesi, route eklenince kardeş route'ların değişmiş sayılması, bazı özel bileşenlerin raporlanmadan atlanması ve liste seçeneklerinin obje adına karışması. Düzeltmeden sonra kaynaktan çıkan sekiz adayın sekizi de giriş akışıyla doğrulandı. Uygulama bu deneme için yazıldı; dış bir projede deneme bekliyor.

- [ ] React diff'i ile route, bileşen, Registry ve mevcut testler arasındaki bağlantıları çıkar. Önce ilgili testleri çalıştır, kapsam boşluğu varsa Faz 4'ü tetikle. Etki belirsizse daha geniş test kümesine dön.
- [x] React kaynağından ve canlı UI'dan Registry adayları çıkar. Locator'ı hedef sayfa ve kapsamda tarayıcıyla doğrula. İlk aşamada değişikliği diff olarak sun.

  Canlı DOM keşfinin ilk bağımsız sürümü `../testtr-discovery/` projesinde eklendi:
  otomatik başlangıç/değişiklik taraması, kullanıcı etkileşim kaydı, frame/sayfa
  kapsamlı JSON raporu ve CLI akış çalıştırma bulunuyor. Registry önerisi/diff'i,
  iki bağımsız tarayıcı context'inde locator doğrulaması, seçilen adayları ayrı
  Registry snapshot'ına aktarma ve stdio MCP server eklendi. MCP ve VS Code
  komut entegrasyonu aşağıdaki bölümde tamamlanmıştır. `testtr:react-registry`
  aynı öneri ve doğrulama akışına React kaynağından aday sağlar. 27 Aralık 2026'da
  Windows'ta küçük bir React Router uygulamasında doğrulandı: sekiz adaydan altısı
  iki tarayıcı context'inde geçti, tekrarlanan ve gizli iki düğme elendi. Özel
  bileşenlerin HTML'i kaynaktan bilinmez. Kaynak taraması MCP'de
  `find_react_candidates` aracıyla, VS Code'da ayrı bir komutla da kullanılabilir.
  Iframe Registry desteği bekliyor.
- [x] Test veri ihtiyacını senaryo önkoşullarından çıkar. Kayıtlı veri hazırlama işlemlerini seç, çalıştır ve temizlik kanıtını sakla.

  Senaryodaki `"..." verisi gereklidir` adımı, `helpers.json` içinde bu veriyi
  sağlayan tek kaydı ve temizliğini seçer. Hazırlık ve temizlik sonucu veri değeri
  olmadan `TESTTR_DATA` kaydıyla JUnit raporuna yazılır. 27 Aralık 2026'da Windows'ta
  üç tarayıcı profilinde ve hem senaryonun hem temizlik bloğunun başarısız olduğu
  koşumda doğrulandı. İhtiyaç senaryoda açıkça yazılır; gereksinim metninden
  çıkarılmaz. AI taslakları da yalnızca kayıtlı verileri bu adımla isteyebilir;
  bu yol hazır yanıtlarla doğrulandı, canlı modelle denenmedi.

**Kabul ölçütü.** Bir PR değişikliğinden etkilenen testler, varsa eksik senaryo ve doğrulanmış Registry adayı gerekçeleriyle üretilir.

### Registry önerisi ve MCP erişimi

**Yerleşim.** Registry önerisi için yeni proje açılmaz; `projects/testtr-discovery` içinde CLI ve MCP tarafından paylaşılan Java servisleri kullanılır. CLI ve MCP girişleri aynı Java servislerini çağırır. Discovery ve TestTR ayrı MCP server olarak çalışabilir; VS Code eklentisi bu server'ları kullanan istemci olur. Mevcut CLI ve Maven kullanımına devam edilir.

**Uygulama sırası.** Önce Discovery'nin keşif ve öneri işlemlerini ortak servislere ayır, ardından Discovery MCP girişini ekle. Sonra TestTR işlemlerini MCP üzerinden sun ve VS Code istemcisini bağla.

- [x] Discovery JSON'u ve mevcut Registry'yi alan `suggest-registry` CLI komutunu ekle. URL/sayfa ve obje türü eşlemelerini yap; yeni obje, aynı kayıt, locator değişikliği ve belirsiz eşleşmeleri gerekçeleriyle JSON öneri dosyası ve HTML diff raporuna yaz. İlk sürüm mevcut Registry'yi değiştirmesin.
- [x] Locator adaylarını desteklenen ana frame kapsamında iki bağımsız tarayıcı context'inde doğrula; tekillik, obje adı/türü ve her denemenin kanıtını sakla. Desteklenmeyen iframe/bilinmeyen frame kapsamlarını ve belirsiz ad/tür eşleşmelerini incelemeye ayır. Kullanıcının etkileştiği objeleri önceliklendir; etkileşim kaydından iş kuralı veya beklenen sonuç türetme.
- [x] Kabul edilen önerilerin Registry'ye uygulanmasını ayrı bir işlem olarak ekle. Önerinin üretildiği Registry sürümünü kontrol et; arada değişiklik varsa yeniden karşılaştırma iste. Uygulama öncesi diff'i ve geri alınabilir çıktıyı koru. Uygulama mevcut Registry'yi değiştirmek yerine yeni tam snapshot dosyası oluşturur.
- [x] Discovery için MCP server girişi ekle: keşif oturumu başlatma/durdurma, durum sorgulama, obje ve etkileşim sonuçlarını okuma, Registry önerisi üretme ve locator doğrulama işlemlerini yapılandırılmış girdiler/çıktılarla sun.
- [x] TestTR için ayrı MCP server girişi ekle: senaryo doğrulama, Java üretme, değişiklik etkisini hesaplama, test seçme/çalıştırma ve sonuçları okuma işlemlerini mevcut derleyici ve koşum servislerine bağla.
- [x] Discovery'nin uzun süren keşif ve locator doğrulama işlemlerinde iş/oturum kimliği döndür; durum, sonuç, iptal, zaman aşımı ve kaynak temizliği yaşam döngüsünü tanımla. İptalde yalnızca ilgili işin sahip olduğu tarayıcı/context kaynaklarını kapat.
- [x] TestTR test koşumlarını da aynı iş/oturum yaşam döngüsüyle MCP üzerinden yönet.
- [x] Discovery MCP için ilk taşıma olarak stdio desteğini ve istemci kurulum örneklerini ekle. Proje kökü, çıktı yolları ve çalıştırılabilir işlemleri yapılandır; değer kaydetmeme kuralını koru ve protokol çıktısını uygulama loglarından ayır.
- [x] VS Code eklentisini MCP istemcisi olarak bağla; keşif, öneri inceleme ve test sonuçlarını ilgili kaynaklarla ilişkilendir. CLI ve MCP'nin aynı girdide eşdeğer sonuç verdiğini, hata/iptal davranışını ve iki server'ın bağımsız çalıştığını doğrula.

TestTR MCP ilk sürümü `mcp-server/` Maven modülündedir. Yedi stdio aracı; mevcut derleyiciyle dosya yazmadan doğrulama/Java önizlemesi, mevcut Maven hedefleriyle etki analizi ve normal veya etki bazlı seçmeli test koşumu, iş durumu/iptal ve değişmez sonuç okuma sunar. Maven kurulumu server başlangıcında seçilir. Aynı server'da tek Maven işi, 1–3600 saniye zaman aşımı ve sahip olunan alt süreçlerin temizliği uygulanır. JUnit özetleri yeni/değişen raporlardan alınır; ham loglar MCP'ye taşınmaz. Üç framework için derleyici eşdeğerliği ve gerçek Maven süreçleriyle başarı/hata/boş seçim/iptal/zaman aşımı/kapanış kabul testleri Windows'ta geçti. Aynı kabul testleri [23 Aralık 2026 CI koşumunda](https://github.com/hburaksavas/automation-workbench/actions/runs/51175472531) Ubuntu ve Windows'ta geçti. Kurulum, girdi yolları ve ilk sürüm sınırları `mcp-server/README.md` içindedir.

VS Code istemcisi `../testtr-vscode/` içinde eklendi. İki ayrı stdio bağlantısı, MCP doğrulama/Java önizlemesi, etki bazlı koşum, sonuçtan kaynak senaryoya dönüş, Discovery keşfi, Registry önerisi/yerel diff incelemesi, iki context'te doğrulama ve açık aday seçimiyle ayrı snapshot oluşturma komutları bulunur. Aynı workspace'teki Maven/MCP komutları çakıştırılmaz; iptal sonrasında terminal durum beklenir. 12 protokol/komut testi ve iki gerçek server'la keşif → doğrulanmış snapshot → TestTR önizleme/etki/Maven sonucu/bağımsız iptal kabul testi Windows'ta geçti. CI iki işletim sistemi için genişletildi; VSIX paketi oluşturuldu. Gerçek VS Code Extension Host başlatma denemesi otomatik onay denetimince engellendi; canlı arayüz kontrolü henüz yapılmadı. Ayarlar ve sınırlar eklenti README'sindedir.

**Kabul ölçütü.** Bir MCP istemcisi Discovery oturumundan objeleri okuyup mevcut Registry'ye karşı gerekçeli öneri üretir; TestTR server'ında bir senaryoyu doğrular ve seçili testin sonucunu alır. Registry yalnızca ayrı uygulama işlemiyle değişir. CLI/Maven akışları çalışmaya devam eder; iptal ve hata durumlarında oturum kaynakları temizlenir.

## Faz 6 — Hata analizi ve kontrollü bakım

- [x] Koşum hatalarını uygulama davranışı, locator, veri, ortam ve kararsız koşum olarak sınıflandır. Kanıt yetersizse sonucu belirsiz olarak işaretle.
- [x] Locator değişikliğini sınırlı kapsamda öner ve etkilenen testleri yeniden çalıştır. İş kuralına ait doğrulamayı ve beklenen değeri koru. Ürün davranışıyla gereksinim arasındaki farkı hata olarak raporla.
- [x] Önce öneri modunda ölçüm yap. Sonra yalnızca proje politikasının izin verdiği, tarayıcıda doğrulanmış ve geri alınabilir değişiklikleri otomatik uygula.

İlk hata analizi sürümü, tipli ve değer içermeyen runtime tanı kodlarını JUnit sonuçlarına taşır. Sır maskelenirken kod korunur; serbest hata metni neden olarak yorumlanmaz. Ortak analiz çekirdeği `testtr:analyze`, MCP `analyze_results`/`read_results` ve VS Code hata analizi komutunda kullanılır. Bulunamayan obje, genel timeout ve eski kodsuz raporlar belirsiz kalır. Kararsızlık yalnızca aynı testcase içindeki açık başarısız-deneme/başarı kaydıyla gözlenir; farklı koşumlar birleştirilmez. Birincil hata ve test sonucu korunur; tüm sonuçlarda kök neden doğrulanmamıştır ve otomatik bakım kapalıdır. Ayrıntılar `hata-analizi.md` içindedir.

Windows doğrulaması: Playwright ve MCP kabul profiliyle tam `clean verify` 91 testle geçti; Selenium ve Selenide örnek test koşumları da başarılı. VS Code tarafında 13 protokol/komut testi ve gerçek server'larla, sırlı koşumdaki tipli hatanın JUnit → MCP → istemci analizine taşınmasını da içeren kabul testi geçti (toplam 14). Maven `analyze` hedefi gerçek örnek raporlarında doğrulandı. VS Code tarafındaki 14 test [23 Aralık 2026 CI koşumunda](https://github.com/hburaksavas/automation-workbench/actions/runs/51175472531) Ubuntu'da da geçti. Canlı Extension Host kontrolü henüz yapılmadı.

Yeniden deneme kanıtları `retryFailures` alanıyla ayrı sunulur. Her kaydın tipli
hata analizi ve rapor genelinde `retryFailureCount` bulunur; nihai test sonucu ve
test bazındaki kategori sayaçları korunur. Bu kayıtlar otomatik yeniden koşum veya
bakım başlatmaz.
21 Kasım 2026 Windows doğrulamasında `-pl compiler,maven-plugin,mcp-server -am test
-Pmcp-acceptance` ile 75 test geçti; atlanan test olmadı. Maven JSON çıktısı ve
MCP yanıtında yeniden deneme kanıtı ile hassas ayrıntıların gizlenmesi doğrulandı.

28 Kasım 2026 Windows kabul testinde Discovery, değişen düğmenin locator’ını iki
tarayıcı context’inde doğruladı. Açıkça seçilen adayla Maven, iki senaryodan
yalnızca etkilenen senaryoyu çalıştırdı. Locator denemesi geçti; düğme devre
dışı bırakıldığında aynı senaryo başarısız kaldı ve JUnit analizi farkı
`application-behavior` olarak raporladı. Kaynak Registry korundu. Kullanım
örneği `hata-analizi.md` içindedir.

Discovery CLI’daki `review-locators` ve `measure-locators` komutları,
locator önerilerinin kabul oranını ve inceleyenin hatalı bulduğu önerilerin
oranını ayrı hesaplar. Bekleyen kararlar ve doğruluğu bilinmeyen adaylar
sayılarıyla gösterilir. Kullanım ve payda tanımları
[Discovery README](../testtr-discovery/README.md) içindedir.

7 Aralık 2026'da Discovery CLI'ya `apply-locator-policy` eklendi. Politika
izin verilen objeleri, doğrulama süresini ve değişiklik sayısını sınırlar.
Komut kaynak Registry'yi korur ve ayrı bir snapshot üretir.

13 Aralık 2026'da depodaki `example-tests` projesinin `index.html` sayfası
mevcut `src/test/registry` ile karşılaştırıldı. Dokuz adaydan altısı yeni
obje olduğundan locator ölçümüne girmedi. Giriş Yap, Parola ve Onay için
önerilen CSS'ler aynı ID'leri farklı biçimde seçiyordu. İki tarayıcı geçişinde
de eski ve yeni CSS aynı tek öğeye ulaştı. Üç öneri de doğru ancak gereksiz
olarak değerlendirildi. `measure-locators` kabul oranını 0/3, hatalı öneri
oranını 0/3 olarak ölçtü. Bu küçük örnek üretim kalitesini göstermez.

Bu ölçüm sonucunda iki geçişte de eski CSS'in sıfır eşleşme verdiğini
kanıtlama koşulu eklendi. Üç objeye de izin verildiğinde yeni politika
üçünü de incelemeye ayırdı ve dosya üretmedi. Aktif güncelleme kapsamı
tek dosyalı Registry'de açıkça izin verilen ve incelemeden geçmiş tek
bir değişiklikle sınırlıdır. [Uygulama ve geri dönüş](hata-analizi.md#kontrollü-registry-güncellemesi)
ayrı bir komutla yürütülür. Dış projelerde politika varsayılan olarak kapalıdır.

13 Aralık 2026 Windows doğrulamasında Discovery `verify` ile 21 test geçti.
`locator_trial.py` tarayıcı kabul testinde devre dışı düğme güncellemeyi
engelledi ve `application-behavior` bulgusu korundu. Düğme etkinleştirildiğinde
yalnızca etkilenen senaryo denendi. Güncellemeden sonra iki senaryo da normal
koşumda geçti. Yedekten dönüş özgün dosyayı geri getirdi ve Registry değişince
eski öneri reddedildi.

**Kabul ölçütü.** Kontrollü locator değişikliği Registry güncellemesiyle giderilir. Kontrollü iş kuralı ihlalinde doğrulama başarısız kalır ve doğru bulgu raporlanır.

## Faz 7 — Otonom orkestrasyon

- [x] Gereksinim ve PR olaylarını tek iş akışına bağla. Her işin durumunu, girdi sürümlerini ve kararlarını kaydet. Aynı olay tekrar geldiğinde mükerrer öneri veya PR üretme.
- [x] Aşamaları yeniden denenebilir kıl. Deneme ve model bütçesi, koşum zaman aşımı ve yetkileri proje bazında sınırla. Çelişki, yetki dışı işlem veya belirsiz eşleşmeyi incelemeye yönlendir.
- [x] Derleme başarısı, kabul edilen öneri oranı, yanlış bakım önerisi, kararsız koşum ve maliyeti izle. Otomatik uygulama kapsamını ölçülen sonuçlara göre genişlet.

**Kabul ölçütü.** Tanımlı bir değişiklik türü, tetiklenmeden doğrulanmış test çıktısına kadar elle müdahale gerektirmeden ilerler. İstisnalar kanıtıyla incelemeye düşer.

13 Aralık 2026'da [yerel olay işleyicisi](orkestrasyon.md) ile örnek modülde
bir gereksinim ve bir PR olayı doğrulandı. Her koşumda yedi TestTR senaryosu
ve bir Java testi geçti. Tekrarlanan PR olayı aynı sonucu döndürdü. İşleyici
öneri veya PR oluşturmuyor. Zaman aşımında temiz çalışma alanında yeniden
deneme, izin denetimi ve ölçüm raporu mevcut. Model bütçesi sıfırdır.

Windows'ta 11 birim testi geçti. Kesintisi canlandırılan iş aynı kimlikle
ikinci denemede sekiz testi geçti. Aynı olayın yeniden teslimi veya
`--resume` yarım işi kalan bütçeyle sürdürür. Gerçek tarayıcı kabul testinde
iki kontrollü geçmiş Registry sürümüyle izin kapsamı tek deneme için
genişletildi. Etkilenen test, güncelleme sonrası tam koşum ve geri alma
doğrulandı. Proje politikası ve güncel inceleme zorunlu kalır. PR tetikleyicisi
CI yapılandırmasına eklendi. PR adımı
[23 Aralık 2026 CI koşumunda](https://github.com/hburaksavas/automation-workbench/actions/runs/51175472531)
Ubuntu ve Windows'ta geçti.

## Faz 8 — Mevcut Maven projelerine mevcut testleri koruyarak entegrasyon

**Amaç.** TestTR, kurumun Gherkin/Cucumber ve Java testlerini barındıran Maven projesine isteğe bağlı bir katman olarak eklenir. Geçiş senaryo bazında yapılır; mevcut testlerin topluca dönüştürülmesi veya giriş altyapısının yeniden yazılması gerekmez. Kullanıcı kararıyla bu faz en son uygulanacaktır.

- [x] Mevcut projenin POM'unu, Cucumber runner'larını, hook'larını, tarayıcı/oturum yönetimini, giriş kodunu, test verisi hazırlığını ve raporlama akışını incele. TestTR eklenmeden önce mevcut Maven komutlarıyla test seçimini ve sonuçlarını başlangıç kaydı olarak sakla.
- [x] TestTR kaynak üretimini ayrı ve açıkça etkinleştirilen bir Maven profiline bağla. `.feature` ve elle yazılmış Java kaynaklarını koru; `.testtr` dosyalarını ayrı dizinde, üretilen Java'yı yalnızca `target/` altında tut. Mevcut Surefire/Failsafe ve Cucumber test seçimini, bağımlılık sürümlerini ve normal CI komutlarını koruyacak yapılandırmayı doğrula.
- [x] Kurumun tarayıcı ve giriş altyapısına bağlanan bir Java adaptör sözleşmesi geliştir. Tarayıcı oturumunun oluşturulması, giriş yapılması, kullanılması ve kapatılmasının hangi katmana ait olduğunu açıkça belirle. Dışarıdan sağlanan oturumu TestTR'nin yeniden açmasını veya izinsiz kapatmasını engelle; senaryo izolasyonunu ve paralel koşum davranışını tanımla. Mevcut bağımsız TestTR tarayıcı yönetimi de kullanılabilir kalsın.
- [x] Mevcut Java işlemlerini TestTR adımlarıyla eşle. Cucumber hook'larının üretilen JUnit testlerinde kendiliğinden çalışmadığını dikkate al; ortak giriş/hazırlık/temizlik servisleri varsa bunlara bağlan. Kod yalnızca hook içindeyse davranışını mevcut Cucumber testleriyle doğrulayarak ortak servise çıkar. Sır yönetimini, başarısız hazırlıkta temizliği ve birincil hatanın korunmasını sürdür.
- [x] Bir `.feature` senaryosunu pilot olarak `.testtr` biçimine dönüştür. Aynı ortam, test verisi, kurumun giriş akışı ve aynı tarayıcı oturumuyla işlemleri ve doğrulamaları karşılaştır. Pilot doğrulanana kadar mevcut senaryoyu koru; eşdeğer iki senaryonun aynı koşumda iki kez çalışmasını açık test seçimiyle yönet.
- [x] TestTR kapalı, yalnızca mevcut testler, yalnızca pilot TestTR testi ve birlikte koşum durumlarını doğrula. Desteklenen JDK, JUnit, Cucumber ve tarayıcı kütüphanesi sürümlerini belgeleyip profil kapatılarak eski akışa dönüşü göster. Entegrasyon ve aşamalı geçiş rehberini örnek POM ve adaptörle teslim et.

**Kabul ölçütü.** TestTR profili kapalıyken mevcut test komutları, seçilen testler ve davranışlar başlangıç kaydıyla aynı kalır. Profil açıkken pilot TestTR senaryosu kurumun mevcut giriş ve tarayıcı altyapısıyla başarılı çalışır; mevcut Gherkin ve Java testleri de çalışmaya devam eder. Beklenmeyen ek tarayıcı oturumu, mükerrer senaryo koşumu veya başka bir senaryoya ait oturumun kapatılması oluşmaz. Pilotun hatası kendi Türkçe kaynak satırına bağlanır ve mevcut raporlama akışı korunur.

**17 Aralık 2026 – Şablon pilotu.** Bu bölümdeki işaretler indirilen
[Cucumber Java Skeleton](https://github.com/cucumber/cucumber-java-skeleton/tree/63cf130ccd4b4095cdaa1e696452e956f1152087)
üzerindeki [örnek entegrasyonu](coexistence/README.md) kapsar. Kurumun
gerçek giriş sistemi ve CI ortamı bu çalışmaya dahil değildir. Şablonda
oturum ve giriş kodu olmadığı için örneğe yerel hesap servisi eklendi.
Orijinal beş kaynak dosyası korundu. Tamamlanmamış Belly adımı ilk koşumda
da atlanıyordu. Profil kapalıyken üç test geçti ve bir test atlandı.
Birlikte koşumda üç test geçti. Belly ve eşdeğer Gherkin senaryosu atlandı.
Yalnız pilot koşumu, temizlemeden geri dönüş ve kontrollü hata için
Türkçe kaynak konumu doğrulandı. Adaptör ilk sürümde Playwright içindir.

## Değerlendirmeye açık ilk faz önerileri

1. **Maven entegrasyonunu erken doğrula.** Faz 1 kapsamını koruyarak önce bir Türkçe senaryoyu `generate-test-sources` → `test-compile` → `test` hattından geçir. Tam dil kapsamını, ortak adımları ve yardımcı işlemleri bu çalışan akışa ekle.
2. **Otomasyonun ihtiyaç duyacağı bilgileri ilk günden sakla.** Kararlı senaryo kimliği, kaynak konumu ve makinece okunabilir derleyici tanıları erken tanımlansın. Gereksinim bağlantısı isteğe bağlı başlayabilir. Merkezi servis ve veri tabanı sonraki fazlarda değerlendirilsin.
3. **Tarayıcı koşumunu proje politikasıyla seçilebilir yap.** Örnek proje mevcut birim testleriyle üretilen Selenide testlerinin birlikte çalıştığını göstersin. Hedef projeler tarayıcı testlerini profil veya Failsafe ile ayırabilsin.
4. **VS Code ile otomasyon altyapısı arasında zorunlu bağımlılık kurma.** VS Code sonraki fazda kalsın. Maven ve raporlama hattı hazır olduğunda CI çalışmaları editör eklentisinden bağımsız ilerleyebilsin.
