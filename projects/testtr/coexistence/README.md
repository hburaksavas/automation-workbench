# Mevcut Maven projesine aşamalı geçiş

Pilot, [Cucumber Java Skeleton](https://github.com/cucumber/cucumber-java-skeleton/tree/63cf130ccd4b4095cdaa1e696452e956f1152087)
üzerine kuruldu. Özgün beş kaynak dosyası ve [MIT lisansı](LICENSE) korundu.
Şablonun `a few cukes` senaryosu tamamlanmamış adımda
`TestAbortedException` fırlattığı için başlangıçtan itibaren atlanır.
Şablonda kurumsal oturum, giriş veya tarayıcı servisi bulunmuyor.
Bu örnekte yerel HTML, bir Java testi, iki ek Gherkin senaryosu ve
Playwright kullanan bir hesap servisi bu rolleri üstlenir.

## Çalıştırma

JDK 17, Chrome ve kabul betiği için Python 3.10+ gerekir. Örnekte
JUnit 6.1.3, Cucumber 8.1.0, Surefire 3.6.1 ve Playwright Java 1.51.0
kullanılır. Failsafe bu şablonda yoktur. Komutları `projects/testtr`
dizininde çalıştırın. Unix'te `./mvnw` kullanın.

```powershell
./mvnw.cmd -pl maven-plugin,runner-support -am install
./mvnw.cmd -f coexistence/pom.xml clean test
./mvnw.cmd -f coexistence/pom.xml -Ptesttr "-Dtest=Scenario_*Test" clean test
./mvnw.cmd -f coexistence/pom.xml -Ptesttr clean test
./mvnw.cmd -f coexistence/pom.xml test
python -B coexistence/verify.py
```

| Koşum | Geçen | Atlanan |
|---|---|---|
| İndirilen özgün şablon | Yok | Belly |
| Tarayıcı örneği eklendi, profil henüz yok | Bakiye, yardım, Java | Belly |
| Profil kapalı veya tekrar kapatılmış | Bakiye, yardım, Java | Belly |
| Yalnız TestTR | Türkçe bakiye | Yok |
| Birlikte | Türkçe bakiye, yardım, Java | Belly ve filtrelenen Gherkin bakiye |

Varsayılan raporlar `target/surefire-reports`, profil raporları
`target/testtr/surefire-reports` altındadır. CI'da yalnızca ilgili dizini
okuyun. Profilin ayrı çıktı dizini, `clean` yapılmadan profile son verildiğinde
üretilmiş sınıfların eski koşuma sızmasını önler. Kabul betiği geçici bir
kopyada bu geçişi sınar. Son olarak ekrandaki tutarı 119 TL yapar.
Beklenen 120 TL korunur ve hata `bakiye.testtr:4` konumunda aranır.

## Kendi projenize uyarlama

1. TestTR eklemeden önce normal CI komutlarını çalıştırın. Surefire ve varsa
   Failsafe raporlarında test adlarını, etiket seçimini, sonuçları ve atlamaları
   saklayın. Runner, hook, veri ve tarayıcı sahipliğini inceleyin.
2. [POM](pom.xml) içinden yalnızca `testtr` profilini uyarlayın. Mevcut
   bağımlılık yönetimini koruyun. Bu pilot JUnit Jupiter ve Playwright'ın
   mevcut olduğunu varsayar. Üretilen Java `target/testtr/generated-test-sources`
   altına gider. TestTR'nin Java köprüsü yalnızca profilde derlenir.
3. [Gherkin senaryosunu](src/test/resources/features/account.feature)
   koruyarak [Türkçe karşılığını](src/test/testtr/bakiye.testtr) yazın.
   Burada `not @pilot` birlikte koşumda eşdeğer Gherkin senaryosunu dışlar.
   Başka filtreleriniz varsa bu koşulu mevcut etiket ifadenizle birleştirin.
4. Cucumber hook'ları üretilen JUnit testlerinde çalışmaz.
   [Hook ve adımlar](src/test/java/pilot/Steps.java) ile
   [adaptör](src/adapter/java/pilot/AccountAdapter.java) aynı
   [Account](src/test/java/pilot/Account.java) servisini kullanır.
   Her senaryo kendi oturumunda giriş yapar. Yardımcı işlem
   `context.session(AccountAdapter.class)` ile aynı oturumu kullanır.
   Sayfa yeniden yüklendiğinde tarayıcıdaki oturum verisi korunur.
5. `testtr.playwrightAdapter` parametresini genel, parametresiz bir
   [BrowserSession](../runner-support/src/main/java/dev/testtr/runtime/BrowserSession.java)
   sınıfına ayarlayın. Kaynakları yapıcıda açmayın. `prepare` içinde sayfayı
   alın ve gerekirse girişten önce `context.markSensitive()` çağırın.
   Sırları kaynak koduna veya loglara yazmayın. Hazırlık yarıda kalırsa da
   `close` çağrılır. Temizlik hatası birincil hatayı değiştirmez.
6. Her senaryoya ayrı adaptör ve sayfa verin. Paralel koşumda değişebilir
   statik alanları paylaşmayın. TestTR adaptörün verdiği sayfayı kapatmaz.
   Örnekte oturumu açan servis kapatır. Ödünç oturumlarda `close` yalnızca
   kullanım hakkını iade etmelidir. Parametre verilmezse TestTR bağımsız
   Playwright yönetimine döner. Hatalı sınıf adı ek tarayıcı açılmasına yol açmaz.
