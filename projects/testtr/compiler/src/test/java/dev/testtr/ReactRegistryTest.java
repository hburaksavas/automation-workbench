package dev.testtr;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ReactRegistryTest {
    @TempDir Path root;
    private static final String CONFIG = """
            {"schemaVersion":1,"pages":{},"imports":{"roots":["src"],"external":["react-router-dom"]},"routes":{"files":["src/App.jsx"]}}
            """;

    private ReactRegistry.Report find(String component) throws Exception {
        Files.createDirectories(root.resolve("src"));
        Files.writeString(root.resolve("src/App.jsx"), """
                import { Route } from 'react-router-dom';
                import Page from './Page';
                export default <><Route path="/a" element={<Page />} /><Route path="/b" element={<Page />} /></>;
                """);
        Files.writeString(root.resolve("src/Page.tsx"), component);
        Files.writeString(root.resolve("registry.json"), "{\"pages\":{\"A\":{\"url\":\"a\",\"objects\":{}},\"Yok\":{\"url\":\"/none\"}}}");
        return new ReactRegistry().find(root, ObjectRegistry.load(root.resolve("registry.json")),
                new ObjectMapper().readTree(CONFIG), "https://example.test/");
    }
    private static String text(ReactRegistry.Report report) {
        return report.objects().stream().map(o -> o.name() + "|" + o.css() + "|" + o.type() + "|" + o.matches()).collect(Collectors.joining("\n"));
    }
    private static List<String> reasons(ReactRegistry.Report report) { return report.skipped().stream().map(ReactRegistry.Skipped::reason).toList(); }

    @Test void readsNamesTypesAndLocatorsLikeDiscovery() throws Exception {
        var report = find("""
                // Müşteri'nin "sayfası" <button id="comment">Yok</button>
                const pattern = /<button>'/g, less = 1 < 2;
                const load = (key: string): Array<string> => cache<string>(key);
                export default function Page() {
                  return <form onSubmit={e => { e.preventDefault(); }}>
                    <p>Müşteri'nin bilgileri</p>
                    <label htmlFor="no">Müşteri
                      No</label>
                    <input id="no" placeholder="Yaz" />
                    <label>Şehir <select data-testid="1 il"><option>Ankara</option></select></label>
                    <input type="checkbox" name="onay" aria-label={'Onay'} />
                    <input type="hidden" id="gizli" />
                    <textarea name="not" {/* yorum */...{}} />
                    {open && <button data-testid="kaydet" id="k" onClick={() => a > b}><b>Kaydet</b>{' '}&amp; Çık</button>}
                    <a href="/x" id="link">Geri</a><div role="textbox" id="zengin" />
                    <div id="kutu">Metin</div>
                  </form>;
                }
                """);
        assertEquals("""
                Müşteri No|[id="no"]|input|1
                Şehir|[data-testid="\\31 \\ il"]|select|1
                Onay|[name="onay"]|checkbox|1
                Kaydet & Çık|[data-testid="kaydet"]|button|1
                Geri|[id="link"]|text|1
                zengin|[id="zengin"]|input|1""", text(report));
        assertEquals(List.of("Özellikler başka bir değerden genişletiliyor"), reasons(report));
        assertEquals(List.of(), report.uncertainties());
        assertEquals("https://example.test/a", report.objects().get(0).url());
        assertEquals("src/Page.tsx", report.objects().get(0).file());
        assertEquals(9, report.objects().get(0).line());
        assertEquals(List.of("Yok"), report.pagesWithoutSource());
        assertEquals(List.of("/b"), report.routesWithoutPage());
    }

    @Test void neverGuessesUnknownNamesOrLocators() throws Exception {
        var report = find("""
                export default ({ t, id }) => <>
                  <button id="a">{t('save')}</button>
                  <button id="b"><Icon /> Sil</button>
                  <input id="c" aria-label={t('c')} placeholder="C" />
                  <input id={id} placeholder="D" />
                  <input id="e" type={id} placeholder="E" />
                  <input id="f" aria-labelledby="x" />
                  <button>Locator yok</button>
                  <Button data-testid="g">Özel</Button>
                </>;
                """);
        assertEquals("", text(report));
        assertEquals(8, report.skipped().size(), report.skipped().toString());
    }

    @Test void labelNameExcludesOptionsOfTheControlInside() throws Exception {
        var report = find("""
                export default () => <>
                  <label>Tür <select name="tur">{types.map(t => <option key={t}>{t}</option>)}</select></label>
                  <label>Not <textarea name="not">Eski</textarea> (isteğe bağlı)</label>
                  <label><select name="yil" aria-label="Yıl"><option>2026</option></select></label>
                </>;
                """);
        assertEquals("Tür|[name=\"tur\"]|select|1\nNot (isteğe bağlı)|[name=\"not\"]|input|1\nYıl|[name=\"yil\"]|select|1", text(report));
    }

    @Test void reportsComponentsThatLookInteractive() throws Exception {
        var report = find("""
                export default () => <Card title="Form">
                  <TextField label="Ad" /><FormControlLabel control={<Switch />} label="Bildirim" />
                  <NavLink to="/a">A</NavLink><UI.Button>Kaydet</UI.Button><Tabs onSelect={open} />
                  <Icon /><Navigate to="/b" /><Switch><Route path="/x" /></Switch>
                </Card>;
                """);
        assertEquals(List.of("TextField", "FormControlLabel", "Switch", "NavLink", "UI.Button", "Tabs"),
                report.skipped().stream().map(ReactRegistry.Skipped::element).toList());
    }

    @Test void marksRepeatedLocatorsAndPrefersAUniqueOne() throws Exception {
        var report = find("""
                export default () => <>
                  <button data-testid="x" id="one">Bir</button><button data-testid="x">İki</button>
                </>;
                """);
        assertEquals("Bir|[id=\"one\"]|button|1\nİki|[data-testid=\"x\"]|button|2", text(report));
    }

    @Test void reportsUnreadableSourceAndKeepsReading() throws Exception {
        var report = find("""
                const broken = <div><span></div>;
                const generic = <T,>(value: T) => value;
                export default () => <button id="ok">Tamam</button>;
                """);
        assertEquals("Tamam|[id=\"ok\"]|button|1", text(report));
        assertEquals(2, report.uncertainties().size(), report.uncertainties().toString());
        assertTrue(JsxReader.read("<a>".repeat(5000)).elements().isEmpty());
    }

    @Test void requiresBaseUrlForRelativePages() throws Exception {
        find("export default () => <button id=\"ok\">Tamam</button>;");
        var error = assertThrows(IllegalArgumentException.class, () -> new ReactRegistry().find(root,
                ObjectRegistry.load(root.resolve("registry.json")), new ObjectMapper().readTree(CONFIG), null));
        assertTrue(error.getMessage().contains("testtr.baseUrl"));
    }
}
