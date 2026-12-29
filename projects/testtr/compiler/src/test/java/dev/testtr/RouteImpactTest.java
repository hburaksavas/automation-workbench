package dev.testtr;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class RouteImpactTest {
    @TempDir Path root;
    private static final String JSX = """
            import { Routes, Route } from 'react-router-dom';
            import Login from './Login';
            import { Users } from './Users';
            const Reports = lazy(() => import('./Reports'));
            export default () => <Routes>
              <Route path="/login" element={<Login mode="a" />} />
              {/* <Route path="/old" element={<Old />} /> */}
              <Route path="users" element={<Users />}>
                <Route index element={<Reports />} />
                <Route path=":id" element={<Reports detail={true} />} />
              </Route>
            </Routes>;
            """;
    private static final String CONFIG = """
            {"schemaVersion":1,"pages":{},"imports":{"roots":["src"],"external":["react-router-dom"]},"routes":{"files":["src/App.jsx"]}}
            """;

    private void file(String path, String text) throws Exception {
        Files.createDirectories(root.resolve(path).getParent());
        Files.writeString(root.resolve(path), text);
    }

    @BeforeEach void setup() throws Exception {
        file("src/App.jsx", JSX);
        file("src/Login.jsx", "import Card from './Card'; export default Card;");
        file("src/Users.tsx", "export const Users = () => null;");
        file("src/Reports.js", "export default () => null;");
        file("src/Card.jsx", "export default () => null;");
        file("registry.json", "{\"pages\":{\"Giriş\":{\"url\":\"/login?x=1\"},\"Kullanıcı\":{\"url\":\"#/users/42\"}}}");
        file("tests/giris.testtr", "Senaryo: \"Giriş testi\".\n\"Giriş\" sayfası açılır.\nSenaryo sonu.\n");
        file("tests/kullanici.testtr", "Senaryo: \"Kullanıcı testi\".\n\"Kullanıcı\" sayfası açılır.\nSenaryo sonu.\n");
    }

    private ImpactAnalyzer.Report analyze(String base, String... changes) throws Exception {
        return new ImpactAnalyzer().analyze(root, root.resolve("tests"), ObjectRegistry.load(root.resolve("registry.json")),
                root.resolve("helpers.json"), null, new ObjectMapper().readTree(CONFIG), List.of(changes), List.of(), path -> base);
    }
    private static List<String> names(ImpactAnalyzer.Report report) {
        return report.selected().stream().map(ImpactAnalyzer.Selection::name).toList();
    }
    private static List<String> paths(RouteMap.Result result) { return result.routes().stream().map(RouteMap.Route::key).toList(); }

    @Test void routeConnectsPageToComponentWithoutManualMapping() throws Exception {
        var report = analyze(JSX, "src/Card.jsx");
        assertEquals("selected", report.mode(), report.fallbackReasons().toString());
        assertEquals(List.of("Giriş testi"), names(report));
        assertTrue(report.selected().get(0).reasons().get(0).contains("src/App.jsx (/login) → src/Login.jsx → src/Card.jsx"));
        // The layout of a nested route is part of the opened page.
        var layout = analyze(JSX, "src/Users.tsx");
        assertEquals("selected", layout.mode());
        assertEquals(List.of("Kullanıcı testi"), names(layout));
        assertEquals(List.of(new ImpactAnalyzer.Gap(null, "/users", List.of("src/Users.tsx"))), layout.coverageGaps());
        assertEquals("none", analyze(JSX).mode());
    }

    @Test void routeDiffSelectsOnlyChangedRoutes() throws Exception {
        file("src/App.jsx", JSX.replace("mode=\"a\"", "mode=\"b\""));
        var report = analyze(JSX, "src/App.jsx");
        assertEquals("selected", report.mode(), report.fallbackReasons().toString());
        assertEquals(List.of("Giriş testi"), names(report));
        assertTrue(report.selected().get(0).reasons().get(0).startsWith("Route değişikliği: /login"));
        file("src/App.jsx", JSX.replace("'./Users'", "'./Reports'"));
        assertTrue(analyze(JSX, "src/App.jsx").selected().stream().anyMatch(s -> s.name().equals("Kullanıcı testi")));
        // Formatting alone does not change any route.
        file("src/App.jsx", JSX.replace("\n", "\n  "));
        assertEquals("none", analyze(JSX, "src/App.jsx").mode());
    }

    @Test void newRouteWithoutPageOrScenarioIsAGapAndWidens() throws Exception {
        file("src/App.jsx", JSX.replace("  <Route path=\"/login\"", "  <Route path=\"/new\" element={<Reports />} />\n  <Route path=\"/login\""));
        var report = analyze(JSX, "src/App.jsx");
        assertEquals("all", report.mode());
        assertEquals(List.of(new ImpactAnalyzer.Gap(null, "/new", List.of("src/App.jsx"))), report.coverageGaps());
        assertTrue(report.unknownFiles().isEmpty());
        file("src/App.jsx", JSX);
        file("registry.json", "{\"pages\":{\"Giriş\":{\"url\":\"/login\"},\"Kullanıcı\":{\"url\":\"/users/42\"},\"Liste\":{\"url\":\"/users\"}}}");
        assertTrue(analyze(JSX, "src/Reports.js").coverageGaps().contains(new ImpactAnalyzer.Gap("Liste", "/users", List.of("src/Reports.js"))));
    }

    @Test void changedChildListLeavesSiblingsAndRedirectParentAlone() throws Exception {
        String routes = """
                import { Navigate } from 'react-router-dom';
                import Login from './Login';
                import { Users } from './Users';
                import Reports from './Reports';
                export const router = createBrowserRouter([
                  { path: '/login', element: <Login /> },
                  { path: '/', element: <Users />, children: [
                    { index: true, element: <Navigate to="/users/1" replace /> },
                    { path: 'users/:id', element: <Reports /> },
                    { path: 'settings', element: <Login /> },
                  ] },
                ]);
                """;
        String added = routes.replace("    { path: 'settings'", "    { path: 'new', element: <Reports /> },\n    { path: 'settings'");
        file("src/App.jsx", added);
        var report = analyze(routes, "src/App.jsx");
        assertEquals(List.of(new ImpactAnalyzer.Gap(null, "/new", List.of("src/App.jsx"))), report.coverageGaps());
        assertTrue(report.fallbackReasons().stream().allMatch(reason -> reason.contains(": /new (")), report.fallbackReasons().toString());
        // Removing a sibling is symmetric.
        file("src/App.jsx", routes);
        assertEquals(List.of(), analyze(added, "src/App.jsx").coverageGaps());
        // The layout is covered through its child; its own address only redirects.
        var layout = analyze(routes, "src/Users.tsx");
        assertEquals("selected", layout.mode(), layout.fallbackReasons().toString());
        assertEquals(List.of("Kullanıcı testi"), names(layout));
        assertEquals(List.of(new ImpactAnalyzer.Gap(null, "/settings", List.of("src/Users.tsx"))), layout.coverageGaps());
        // A changed redirect has no screen of its own, but it must still widen the selection.
        file("src/App.jsx", routes.replace("to=\"/users/1\"", "to=\"/settings\""));
        var redirect = analyze(routes, "src/App.jsx");
        assertEquals("all", redirect.mode());
        assertEquals(List.of(), redirect.coverageGaps());
    }

    @Test void removedRouteSelectsItsOldPage() throws Exception {
        file("src/App.jsx", JSX.replace("  <Route path=\"/login\" element={<Login mode=\"a\" />} />\n", "").replace("import Login from './Login';\n", ""));
        var report = analyze(JSX, "src/App.jsx");
        assertEquals("selected", report.mode(), report.fallbackReasons().toString());
        assertEquals(List.of("Giriş testi"), names(report));
    }

    @Test void unexplainedOrUncertainRouteChangesSelectAll() throws Exception {
        for (String source : List.of(
                JSX.replace("export default", "startAnalytics();\nexport default"),
                JSX.replace("path=\"/login\"", "path={LOGIN}"),
                JSX.replace("</Routes>", "{adminRoutes}</Routes>"),
                JSX.replace("</Routes>", "<Route component={Users} /></Routes>"),
                "export default routes;")) {
            assertNotEquals(JSX, source);
            file("src/App.jsx", source);
            assertEquals("all", analyze(JSX, "src/App.jsx").mode(), source);
        }
        file("src/App.jsx", JSX);
        assertEquals("all", analyze(null, "src/App.jsx").mode());
        file("registry.json", "{\"pages\":{\"Giriş\":{\"url\":\"/login\"},\"Kullanıcı\":{\"url\":\"/elsewhere\"}}}");
        assertTrue(analyze(JSX, "src/Card.jsx").fallbackReasons().get(0).contains("hiçbir route ile eşleşmedi: Kullanıcı"));
    }

    @Test void readsRouteObjectsAndTheirParents() {
        var result = RouteMap.parse("routes.ts", """
                import Shell, { type Props } from './Shell';
                import * as pages from './pages';
                const menu = [{ path: '/menu', label: "Don't" }];
                export const router = createBrowserRouter([
                  { path: '/', element: <Shell />, children: [
                    { index: true, Component: pages.Home },
                    { "path": 'orders/:id', lazy: () => import('./Order'), loader: async ({ params }) => load(params.id) },
                  ] },
                  { path: '*', element: <pages.Missing /> },
                ]);
                """);
        assertEquals(List.of(), result.uncertainties());
        assertEquals(List.of("/", "/ (index)", "/orders/:id", "/*"), paths(result));
        assertEquals(java.util.Map.of("Shell", "./Shell", "import(./Order)", "./Order"), result.routes().get(2).modules());
        assertEquals("/ (index)", RouteMap.match(result.routes(), "https://example.test/", "").get(0).key());
        assertEquals("/orders/:id", RouteMap.match(result.routes(), "/app/orders/7", "/app").get(0).key());
        assertTrue(RouteMap.match(result.routes(), "/orders/7", "/app").isEmpty());
        assertTrue(RouteMap.match(result.routes(), "/unknown", "").isEmpty());
    }

    @Test void olderSyntaxAndUnreadableDefinitions() {
        var old = RouteMap.parse("v5.js", """
                import A from './A'; import PrivateRoute from './PrivateRoute';
                const x = <Switch><Route exact path="/a"><A size={3} /></Route><PrivateRoute path='/b' component={A} /></Switch>;
                """);
        assertEquals(List.of(), old.uncertainties());
        assertEquals(List.of("/a", "/b"), paths(old));
        assertEquals("./A", old.routes().get(0).modules().get("A"));
        assertEquals("./PrivateRoute", old.routes().get(1).modules().get("PrivateRoute"));
        for (String source : List.of(
                "const r = [{ path: '/a', element: <A />, ...extra }];",
                "const r = [{ path: '/a', children: adminRoutes }];",
                "const r = [...publicRoutes, { path: '/a', element: <A /> }];",
                "const r = [{ path: `/${name}`, element: <A /> }];",
                "const r = [{ path, element: <A /> }];",
                "const r = [{ path: '/a/:id?', element: <A /> }];",
                "const Page = () => <A />; const r = [{ path: '/a', element: <Page /> }];",
                "const r = <Route {...props} path='/a' />;",
                "const r = <Route path='/a' element={<A />;"))
            assertFalse(RouteMap.parse("r.js", source).uncertainties().isEmpty(), source);
    }
}
