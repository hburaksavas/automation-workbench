# Yerel olay işleyicisi

`orchestrate.py` onaylı gereksinim ve PR olaylarını aynı Playwright
koşumuna bağlar. Her çağrı tek bir JSON olayı işler. Olayı yerel bir
komut veya CI adımı sağlar. GitHub Actions içindeki `verify.yml` PR olayında
`GITHUB_SHA` ile checkout edilen revizyonu örnek modülde doğrular. CI iş
kayıtları yalnızca o runner'ın geçici dizininde yaşar. Farklı runner'lar
arasında tekrar önleme yoktur. İşleyici model çağırmaz, PR açmaz ve
Registry yazmaz.

Python 3.10+, Git, JDK 17+, Chrome ve TestTR Maven bileşenleri gerekir.
Yalnızca güvenilen bir checkout kullanın. Maven, POM ve test kodunu
çalıştırır. Geçici dizin güvenlik izolasyonu sağlamaz. Modülün
`pom.xml` ve `src` ile tek başına çalışabilmesi gerekir. Git'e eklenmemiş
değişiklikler çalıştırılmaz. Politika ve kalıcı durum dizini olayın
göndereni tarafından belirlenmemelidir.

TestTR dizininde PowerShell ile örnek koşum

```powershell
./mvnw.cmd -pl maven-plugin,runner-support -am install
$state = Join-Path $HOME 'testtr-jobs/example-tests'
New-Item -ItemType Directory -Force $state | Out-Null
@{allowedEvents=@('requirement','pr'); attempts=2; timeoutSeconds=600; modelBudget=0} |
  ConvertTo-Json | Set-Content "$state/policy.json" -Encoding ascii
@{type='requirement'; id="delivery-$(git rev-parse HEAD)"; revision=(git rev-parse HEAD); requirement='REQ-GIRIS-001'; version='1'} |
  ConvertTo-Json | Set-Content "$state/event.json" -Encoding ascii
python orchestrate.py example-tests $state "$state/policy.json" "$state/event.json"
python -B workflow_metrics.py $state
python -B -m unittest test_orchestrate
```

PR olayı için yalnızca `type` (`pr`), `id` ve `revision` alanlarını gönderin.
Her yeni teslimatta benzersiz bir kimlik kullanın. Tekrar gönderimde aynı
kimliği koruyun. Tam commit kimliği HEAD ile eşleşmelidir. Her çalışmada
Git arşivinden yeni bir dizin açılır. Maven `clean test` çalıştırır.
Gereksinim için katalog durumu, sürüm ve dosya özeti de doğrulanır.

İş kaydı modül yolu, olay türü ve kimliğiyle bulunur. Aynı girdilerde
kayıt döner. Değişmiş girdi veya politika ayrı bir çelişki dosyasına yazılır.
`verified` çıkış kodu 0 verir. `review` veya `running` başarılı sayılmaz.
Deneme sayısı 1–3, her deneme için süre 1–3600 saniyedir. Zaman aşımı
otomatik yeniden denenir. Test hatası doğrudan incelemeye gider.

Bu işleyici modülün bütün testlerini çalıştırır. Yalnızca değişiklikten
etkilenen senaryolar için [tek komutla değişiklik koşumunu](etki-analizi.md#tek-komutla-değişiklik-koşumu) kullanın.

## Kesilen işi sürdürme

Aynı olay yeniden teslim edildiğinde veya aşağıdaki komut çağrıldığında
işleyici yarım işleri kalan deneme bütçesiyle temiz dizinde baştan çalıştırır.

```powershell
python orchestrate.py example-tests $state "$state/policy.json" --resume
```

Komut tek seferliktir. Bir zamanlayıcı kurmaz. İşleyici açıkken yerel
dosya kilidi ikinci işleyiciyi engeller. İşleyici zorla sonlandırıldıysa
bağımsız kalmış Maven süreçlerinin durduğunu kontrol edin. Yalnızca tekrar
çalıştırılabilir testlerle ve yerel diskte kullanın. Yarım deneme
`interrupted` sayılır. Bütçe dolmuşsa iş incelemeye gider. Politika veya
revizyon değiştiğinde eski iş yeni girdilerle sürdürülmez.

İş kaydı sınıf, senaryo, sonuç, hata kodu, senaryo satırı ve süre bilgilerini saklar. Ham Maven çıktısı
ve geçici XML dosyaları tutulmaz. `workflow_metrics.py` tamamlanmış Maven
koşumlarının başarı oranını, zaman aşımını, tekrar denemeyle geçen testleri
ve model maliyetini raporlar. İsteğe bağlı olarak durum dizininden sonra
Discovery inceleme dosyalarını verin. Bu dosyalar ayrı bir örneklem olarak
ölçülür. Ölçüm kendiliğinden yazma izni vermez.

## Ölçüme bağlı bakım kapsamı

[Registry güncelleme politikasına](hata-analizi.md#kontrollü-registry-güncellemesi)
isteğe bağlı olarak şu alanı ekleyin. Geçmiş dosyalarının yolları politika
dosyasına göredir. Yalnızca aynı projenin güvenilir ve eksiksiz inceleme
geçmişini kullanın.

```json
{
  "expansion": {
    "minimumRegistries": 2,
    "eligibleObjects": {"Giriş": ["Kaydet"]},
    "reviews": ["geçmiş/karar-1.json", "geçmiş/karar-2.json"]
  }
}
```

`promote_locator.py` geçmişi Discovery ile doğrular. Sayfa ve obje adı
birebir eşleşmelidir. Güncel Registry hesaba katılmaz. En az iki farklı
Registry özeti gerekir. Eşiği artırabilirsiniz. İlgili geçmiş kayıtlarının
tamamı tarayıcıda doğrulanmış, kabul edilmiş ve doğru bulunmuş olmalıdır.
Tek bir bekleyen, reddedilen veya hatalı kayıt genişlemeyi engeller.
Eşik yalnızca geçmişe dayanarak eklenen objeleri etkiler. Açık
`allowedObjects` izinleri korunur.

Ek izin o denemeye özeldir. Kalıcı politika değişmez. Güncel önerinin
incelemesi, iki tarayıcı geçişi, tek aday sınırı, Maven doğrulaması ve
yedekleme geçerlidir. Kullanılan ek izinler `expanded` çıktısında görünür.
