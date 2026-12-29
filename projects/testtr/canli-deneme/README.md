# Faz 4 canlı model denemesi

Amaç, modelin gerçek gereksinimlerden ürettiği taslakların ne kadarının işe yaradığını ölçmek. `draft_trial.py` model çağırmaz ve taslak kabul etmez. Kararları inceleyen verir.

## 1. Gereksinimleri hazırla

Arayüzü çalışan ve Registry'si hazır bir TestTR modülü seç. [Şablonu](gereksinim-sablonu.json) modülün `src/test/requirements.json` dosyasına uyarla. Katalog zaten varsa üzerine yazma, kayıtları ona ekle.

5–10 gereksinim yeterli bir başlangıçtır. Şunları karıştır:

- Olumlu akış, hata durumu ve sınır değeri
- Mevcut testlerin kısmen kapsadığı en az bir gereksinim
- Bilerek belirsiz bırakılmış en az bir gereksinim; modelin soru sorması beklenir

Her kayıtta tek bir davranış anlat. Ekrandaki metni birebir yaz ve arayüzdeki adları Registry'deki adlarla eşleştir. Gerçek kişi, müşteri veya parola bilgisi yazma.

Gereksinim hazır bir kullanıcı veya kayıt istiyorsa bunu önce `helpers.json` içinde [veri olarak kaydet](../ai-taslaklar.md#taslakta-test-verisi). Kayıtlı olmayan veri için modelin soru sorması beklenir.

Şablondaki kayıtlar `draft` durumundadır ve modele gönderilmez. Metni gözden geçirdikten sonra durumu `approved` yap.

## 2. Gidecek verileri kontrol et

TestTR dizininde:

```powershell
python draft_trial.py check <modül>
```

Komut onaylı gereksinimleri ve varsayılan yollarda içeriği modele gidecek Registry ve senaryo dosyalarını listeler. `dataNeeds`, modele adı ve açıklaması gidecek test verilerini gösterir. Onaylı kayıtta `<...>` yer tutucusu kalmışsa durur. Listelenen dosyaları aç ve paylaşılması uygun olmayan metin bulunmadığını doğrula. Bu içerik OpenAI'a gider.

## 3. Ölçütleri önceden yaz

Sonuçları görmeden önce geçme eşiğini belirle. Başlangıç önerisi:

- Kabul oranı en az 0,70
- `invented-rule` sayısı 0
- Kapsama oranı en az 0,60

Bunlar ölçülmüş değerler değil, tartışılacak önerilerdir. 5–10 gereksinimlik bir deneme genel başarı oranını kanıtlamaz; ilerlemeye değip değmediğini gösterir.

Her gereksinim için beklediğin test durumlarını da şimdi listele. Eksik durumları bu listeye göre sayacaksın.

## 4. Taslakları üret

Bu adım ücretli API çağrısı yapar. TestTR bileşenlerini [kurulum adımıyla](../ai-taslaklar.md#çalıştırma) yükle, `OPENAI_API_KEY` değişkenini kendi ortamında tanımla ve modeli seç:

```powershell
$deneme = Join-Path $HOME 'testtr-deneme/tur-1'
```

```powershell
./mvnw.cmd -f <modül>/pom.xml dev.testtr:testtr-maven-plugin:0.1.0-SNAPSHOT:draft "-Dtesttr.aiModel=MODEL_ID" "-Dtesttr.aiMaxOutputTokens=16000" "-Dtesttr.draftDirectory=$deneme"
```

Her komut en fazla iki model çağrısı yapar. Yanıt tamamlanmazsa gereksinimleri azalt. Taslak dizini depo dışında olduğu için `mvn clean` ile silinmez ve yanlışlıkla commit edilmez.

Model, gereksinimler, Registry, `helpers.json` veya derleyici sürümü değişirse `tur-2` gibi yeni bir dizin kullan. Başarısız üretimlerin dizinlerini silme; ölçüme dahildir.

## 5. Çalıştır ve incele

Üretilen her `<kimlik>` dizini için:

```powershell
python run_drafts.py <modül> "$deneme/<kimlik>" --maven-arg=-Pplaywright
```

```powershell
python draft_trial.py start "$deneme/<kimlik>"
```

Üretim yalnızca soru döndürdüyse Maven çalışmaz, rapor yine yazılır. Modelin hiç yanıt vermediği onaylı gereksinimler de `coverage` listesinde yer alır.

`run-report.md` dosyasını okuyup `review.json` içindeki kararları doldur. Kararı test sonucuna göre değil, gereksinime göre ver: doğru bir taslak uygulamadaki bir hata yüzünden `ui-mismatch` olabilir, yanlış bir taslak da geçebilir.

| Alan | Değer |
|---|---|
| `drafts[].decision` | Değiştirmeden kabul ediyorsan `accepted`, düzeltme gerekiyorsa `rejected` |
| `drafts[].issue` | Yalnızca rette: `wrong-expectation`, `invented-rule`, `duplicate`, `wrong-steps` veya `other` |
| `questions[].decision` | Modelin sorusu yerindeyse `accepted`, gereksizse `rejected` |
| `coverage[].missingCases` | 3. adımdaki listede olup kabul edilen taslaklarda veya mevcut testlerde bulunmayan durum sayısı |

## 6. Ölç

```powershell
python draft_trial.py measure $deneme
```

- `acceptanceRate`: kabul / (kabul + ret)
- `coverageRate`: kabul / (kabul + eksik durum)
- `usefulQuestionRate`: yerinde sorular / karar verilmiş sorular
- `failedGenerations`: geçerli taslak veya soru üretemeyen çalıştırmalar
- `validOnFirstAttempt`: ilk yanıtı derleyiciden geçen çalıştırmalar

`complete: false` ise inceleme bitmemiştir ve oranlar geçicidir. `origin` değeri `openai` değilse sonuç canlı modele ait değildir. Farklı girdilerle üretilmiş sonuçlar tek ölçümde birleştirilmez.
