# Kanıta dayalı JUnit hata analizi

İlk hata analizi sürümü mevcut JUnit/Surefire XML raporlarını okur. Sonuç, gözlenen
hata türünün sınıflandırmasıdır; kök neden tanısı değildir. Test sonucu, beklenen
değer, Registry ve senaryo kaynakları değiştirilmez. Her sınıflandırmada
`rootCause: "unconfirmed"` ve `automaticMaintenanceAllowed: false` bulunur.

## Kullanım

`projects/testtr` altında bileşenleri kurun:

```powershell
./mvnw.cmd --batch-mode -pl maven-plugin,runner-support -am install
```

Test modülünde önce normal test komutunu çalıştırın. Koşum başarısız olsa da mevcut
raporları daha sonra ayrı bir komutla inceleyebilirsiniz:

```powershell
./mvnw.cmd -f example-tests/pom.xml dev.testtr:testtr-maven-plugin:0.1.0-SNAPSHOT:analyze
```

Varsayılan girdi `${project.build.directory}/surefire-reports`, çıktı
`${project.build.directory}/testtr-analysis.json` olur. `testtr.analysisReports`
ve `testtr.analysisOutput` ile değiştirilebilir. Unix'te `sh ./mvnw` kullanın.
Hedef test çalıştırmaz; analiz üretiminin başarılı olması testlerin geçtiği anlamına
gelmez. Eksik rapor dizini hatadır; mevcut ama boş dizin sıfır test olarak raporlanır.
Girdi JUnit dosyasının üzerine analiz çıktısı yazılamaz.

İç içe `testsuite` ve `testsuites` paketleri belge sırasıyla okunur. Çıktıdaki
`suites` listesi düz tutulur; her paketin yalnızca doğrudan içerdiği testcase'ler
sayılır. Üst paketlerdeki toplamlar testleri ikinci kez saydırmaz. Boş
`testsuites` kapsayıcısı sıfır test olarak raporlanır.

TestTR MCP server'ında `read_results`, yeni koşumun JUnit sonuçlarına aynı analizi
ekler. `analyze_results` aracı, `reportsDirectory` ile açıkça seçilen mevcut raporları
Maven kurulumu gerektirmeden okur. VS Code'da **TestTR: MCP ile JUnit hata analizini
aç** komutu, test modülünün `mcp.reportsDirectory` ayarını (varsayılan
`target/surefire-reports`) kullanır. Sonuçtan kaynağa dönüş listesinde de mevcut
koşum sınıflandırması gösterilir.

## Tanı sözleşmesi

Koşum desteği, UI gözlemleri ve eksik çalışma zamanı girdileri için tipli hatalar
üretir. `ScenarioContext.failure` bunları `ScenarioFailure` ile kaynak satırına
bağlar. JUnit hata türü `dev.testtr.runtime.ScenarioFailure`, hata mesajının sonu da
`[TESTTR_DIAGNOSTIC:<KOD>]` olur. Bu işaret yalnızca enum kodunu içerir; locator,
beklenen/gözlenen değer, parola veya sır içermez. Sır kullanılan koşumlarda asıl
neden zinciri gizlenir; tanı kodu korunur. İç içe ortak adımlar kodu taşır.

| Gözlenen kanıt | Kategori | Yorum |
|---|---|---|
| `ASSERTION_MISMATCH`, `URL_MISMATCH` | `application-behavior` | Gözlenen davranış beklentiden farklıdır. Gereksinimin, test verisinin ve ortamın doğruluğu ayrıca incelenir. |
| `LOCATOR_AMBIGUOUS` | `locator` | Locator birden fazla öğe bulmuştur. DOM'un değişmesi de bu duruma neden olabilir; otomatik onarım izni değildir. |
| `DATA_MISSING` | `test-data` | Gerekli ayar, sır, değişken veya yardımcı işlem sonucu sağlanamamıştır. |
| `ENVIRONMENT_FAILURE` | `environment` | Tanınan tarayıcı oturumu/sürücü veya JVM uyumluluk hatası vardır. |
| `ELEMENT_MISSING`, `ELEMENT_TYPE_MISMATCH`, `ACTION_NOT_READY`, `OPTION_*` | `uncertain` | Locator, uygulama, veri veya ortam nedenlerini ayıracak yeterli kanıt yoktur. |
| Aynı JUnit testcase içinde başarısız denemeden sonra başarıyı bildiren `flakyFailure`/`flakyError` | `unstable-run` | Sonuç yeniden denemede değişmiştir. Nedenin uygulama, veri veya ortam olduğu bilinmez. |
| Genel assertion/timeout, eski sürümün kodsuz hatası, birden fazla birincil hata | `uncertain` | Serbest hata metninden neden tahmini yapılmaz. |

Ortam için izin verilen tam exception türleri: Selenium `SessionNotCreatedException`,
`org.openqa.selenium.remote.NoSuchDriverException`, JVM `UnsupportedClassVersionError`
ve `UnsatisfiedLinkError`. Genel `PlaywrightException`, `TimeoutException`, bağlantı
ve assertion mesajları kendi başlarına sınıflandırma kanıtı değildir.

Sınıflandırıcı yalnızca birincil JUnit `failure`/`error` öğesinin türünü ve tanı kodunu
kullanır. Suppressed temizlik hatası birincil hatanın kategorisini değiştirmez.
Başarısız kalan yeniden denemeler (`rerunFailure`) tek başına kararsızlık kanıtı
sayılmaz. Farklı rapor dosyalarındaki başarılı/başarısız sonuçlar da aynı girdi ve
koşulları kanıtlamadığından birleştirilerek kararsızlık tanısı konmaz.

## Sonuç ve sınırlar

Her testcase önceki `status` alanını korur ve bir `analysis` nesnesi alır:

```json
{
  "category": "uncertain",
  "certainty": "insufficient-evidence",
  "rootCause": "unconfirmed",
  "automaticMaintenanceAllowed": false,
  "evidenceCodes": ["ELEMENT_MISSING"],
  "possibleCategories": ["application-behavior", "locator", "test-data", "environment"]
}
```

TestTR senaryosu tek bir tipli hatayla başarısız olduysa testcase'in `location` alanı
Türkçe kaynak dosyasını ve satırı gösterir (`giris.testtr:4`).

Raporun `analysisSummary` alanı test, başarısızlık, açık yeniden deneme kararsızlığı
ve belirsiz sonuç sayılarını içerir. MCP yeni koşumda yalnızca o iş sırasında
oluşturulan/değişen raporları analiz eder. Yeni test kanıtı olmadan başarısız olan
veya zaman aşımına uğrayan MCP işi `executionAnalysis.category: "uncertain"` döndürür.
Mevcut rapor dizinini okuyan Maven hedefi ve `analyze_results`, dosyaların farklı
koşumlardan gelebileceğini `reportScope` alanında belirtir.

Her testcase'in `retryFailures` listesi, doğrudan içerdiği `flakyFailure`,
`flakyError`, `rerunFailure` ve `rerunError` kayıtlarını XML sırasıyla gösterir.
Her kayıtta `kind` ve aynı tipli kanıt kurallarıyla üretilmiş `analysis` bulunur;
ham hata ayrıntıları aktarılmaz. Kayıt yoksa liste boştur. Bu kayıtların analizi
testcase'in nihai `status` ve `analysis` alanlarını değiştirmez. Örneğin yeniden
denemede geçen bir test `unstable-run` kalırken önceki hatanın gözlenen kategorisi
ayrıca görülebilir. Başarısız kalan yeniden denemeler kararsızlık sayılmaz.

`analysisSummary.retryFailureCount`, bu dört türdeki XML kayıtlarının toplamıdır;
ilk başarısızlık, başarılı denemeler veya toplam çalıştırma sayısı değildir.
`testCount`, `failedCount`, `flakyCount`, `uncertainCount` ve `categories` yalnızca
testcase sonuçlarını sayar; yeniden deneme kanıtları bu sayıları şişirmez.

Ham hata mesajı, stack trace, JUnit sistem özellikleri, stdout/stderr ve değerler
analiz çıktısına aktarılmaz. Test/sınıf adları ve suite özetleri normal sonuç
kimlikleri olarak korunur; adlara sır yazılmamalıdır. Tam hata kanıtları yerel JUnit
raporunda kalır. Dış XML varlıkları/DOCTYPE kapalıdır; rapor başına 4 MB, analiz
başına 1000 XML dosyası sınırı vardır. Bu sınır veya bozuk XML analiz hatasıdır;
başarılı/boş sonuç gibi gösterilmez.

## Doğrulanmış locator ile seçmeli deneme koşumu

Discovery ile `suggest-registry` ve `validate-registry` çalıştırın. Öneri
diff’inde eski ve yeni CSS’i inceleyip denenecek `locator-change` adayının
`id` değerini seçin. TestTR `generate` hedefinin yaşam döngüsüne bağlı olduğu
tek test modülünde, normal tarayıcı profilinizle çalıştırın:

```shell
mvn -f example-tests/pom.xml -Pplaywright "-Dtesttr.locatorProposal=/tam/yol/validated.json" "-Dtesttr.locatorCandidate=ADAY_KIMLIGI" test
```

Maven eklentisi önerinin Registry özetini, önceki obje kaydını ve iki tekil
tarayıcı doğrulamasını kontrol eder. Yalnızca seçilen objenin CSS alanını
bellekte değiştirir. Derleyici aynı kaynakları iki Registry ile çözümler.
Ortak adımlar, önkoşullar ve temizlik dahil çözümlenmiş adımları değişen
senaryolar Surefire ile çalışır. Eşleşen senaryo yoksa deneme hata verir.
Eski Registry veya doğrulanmamış aday için yeni öneri ve doğrulama gerekir.

Sonuçlar normal JUnit raporlarına yazılır. Ürün davranışı beklenen değerle
çelişirse test başarısız kalır; `testtr:analyze` ilgili testcase için gözlenen
farkı sınıflandırır. Önceki koşumların XML dosyalarını ayırmak için temiz bir
rapor dizini kullanın. `clean test` kullanıyorsanız doğrulanmış öneriyi
`target/` dışında saklayın. Parametresiz sonraki Maven koşumu kaynak Registry’yi
kullanır. Kalıcı bir Registry snapshot’ı oluşturmak ayrı bir Discovery işlemidir.

Gerçek tarayıcı kabul testi için TestTR Maven eklentisi ve runner-support
yerel Maven deposuna kurulmuş, Discovery JAR’ı paketlenmiş ve Chrome ile
Discovery Chromium kurulmuş olmalıdır. TestTR dizininden
`python maven-plugin/src/test/acceptance/locator_trial.py` çalıştırın.

## Kontrollü Registry güncellemesi

Tek modüllü, Playwright profilli projelerde `src/test/registry.json` için
TestTR dizininden çalıştırın. Discovery JAR'ını önce paketleyin. Modülde
TestTR generate ve Surefire bağlı olmalı. Çok dosyalı Registry'ler için
ayrı snapshot akışını kullanın.

1. Discovery ile doğrulanmış öneriyi üretin. `review-locators` çıktısında
   kararı ve doğruluk değerlendirmesini kaydedin. `measure-locators` ile
   sonuçları inceleyin. Çalışan bir CSS'in eşdeğerini reddedin.
2. [Discovery politikasında](../testtr-discovery/README.md) izin verilen
   objeleri belirleyin. Aktif dosyaya yazmayı açmak için `enabled` yanında
   `"promote": true` kullanın. Bu alan yoksa güncelleme kapalıdır.
3. Öneri, karar ve politika dosyalarını Maven'ın temizlediği `target` dışında
   tutun. Güvenilen bir çalışma kopyasında, eşzamanlı yazan başka bir süreç
   olmadan çalıştırın.

```powershell
python promote_locator.py D:\proje validated.json locator-policy.json review.json
```

Betik ölçümü yeniden hesaplar. Politikanın seçtiği tek adayın kararı
`accepted`, değerlendirmesi `correct` olmalıdır. Yalnızca bu adayın etkilediği
senaryolar `clean test` ile çalışır. Başarısız, atlanan, yeniden deneme hatası
içeren veya boş koşum güncellemeyi durdurur. Başarıda politika ve kanıt süresi
tekrar kontrol edilir. Girdiler değişmemişse özgün dosya `registry.json.bak`
olarak saklanır ve yeni Registry aynı dosya sisteminde tek işlemle yerleştirilir.
Mevcut yedeğin üzerine yazılmaz. Sonraki güncellemeden önce yedeği arşivleyin.

Geri almak için arada başka düzenleme yapılmadığını kontrol edin ve modül
dizininde aşağıdaki komutu çalıştırın. Sonra normal test koşumunu tekrarlayın.

```powershell
Copy-Item -LiteralPath src/test/registry.json.bak -Destination src/test/registry.json -Force
```
