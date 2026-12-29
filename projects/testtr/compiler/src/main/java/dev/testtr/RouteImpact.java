package dev.testtr;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Connects Registry pages to React routes and compares route files with the base revision. */
final class RouteImpact {
    /** Gap tells whether a missing scenario for this hit should be listed as a coverage gap. */
    record Hit(String page, String route, String reason, boolean gap) {}
    private record Changed(String file, String route, boolean removed, Set<String> pages) {}
    private final Map<String, Set<String>> pages = new LinkedHashMap<>();
    private final Map<String, Set<String>> labels = new LinkedHashMap<>();
    private final List<ImportGraph.Entry> entries = new ArrayList<>();
    private final Set<String> uncertainties = new LinkedHashSet<>();
    private final Set<String> redirects = new LinkedHashSet<>();
    private final Set<String> files = new LinkedHashSet<>();
    private final List<Changed> changes = new ArrayList<>();

    List<ImportGraph.Entry> entries() { return entries; }
    Set<String> uncertainties() { return uncertainties; }
    /** Page names with the labels of the routes that open them. */
    Map<String, Set<String>> pages() { return pages; }
    /** Addresses that only forward to another route, so they have no screen to test. */
    Set<String> redirects() { return redirects; }
    boolean explains(String change) { return files.contains(change); }

    static RouteImpact read(Path root, JsonNode config, ObjectRegistry registry, List<String> changed,
                            ImpactAnalyzer.BaseSource base) throws Exception {
        JsonNode options = config.path("routes");
        if (!options.isObject() || !options.path("files").isArray() || options.path("files").isEmpty()
                || options.has("basename") && !options.path("basename").isTextual())
            throw new IllegalArgumentException("routes.files boş olmayan yol dizisi, routes.basename metin olmalıdır.");
        if (!config.has("imports")) throw new IllegalArgumentException("routes için imports ayarı gereklidir.");
        var result = new RouteImpact();
        var current = new ArrayList<RouteMap.Route>();
        var previous = new ArrayList<RouteMap.Route>();
        var owner = new LinkedHashMap<RouteMap.Route, String>();
        for (JsonNode node : options.path("files")) {
            if (!node.isTextual()) throw new IllegalArgumentException("Route dosyası metin olmalıdır.");
            String file = ImpactAnalyzer.normalize(node.textValue());
            if (!Files.isRegularFile(root.resolve(file))) throw new IOException("Route dosyası bulunamadı: " + file);
            result.files.add(file);
            var now = RouteMap.parse(file, Files.readString(root.resolve(file)));
            result.uncertainties.addAll(now.uncertainties());
            current.addAll(now.routes());
            for (var route : now.routes()) {
                owner.put(route, file);
                result.entries.add(new ImportGraph.Entry(file, label(route), route.modules().values()));
            }
            if (!changed.contains(file)) { previous.addAll(now.routes()); continue; }
            String text = base == null ? null : base.read(file);
            if (text == null) {
                result.uncertainties.add("Route dosyasının önceki sürümü yok: " + file);
                continue;
            }
            var before = RouteMap.parse(file, text);
            result.uncertainties.addAll(before.uncertainties());
            previous.addAll(before.routes());
            for (var route : before.routes()) owner.putIfAbsent(route, file);
            if (!before.remainder().equals(now.remainder()))
                result.uncertainties.add("Route dosyasında route tanımı dışında değişiklik var: " + file);
            // Older React Router versions pick the first match, so order can change behavior.
            var oldKeys = keys(before.routes());
            var newKeys = keys(now.routes());
            oldKeys.retainAll(keys(now.routes()));
            newKeys.retainAll(oldKeys);
            if (!List.copyOf(oldKeys).equals(List.copyOf(newKeys))) result.uncertainties.add("Route sırası değişti: " + file);
        }
        for (var route : current) {
            var same = current.stream().filter(other -> other.path().equals(route.path())).toList();
            // An index route, when present, decides what the parent's address shows.
            var shown = same.stream().anyMatch(RouteMap.Route::index) ? same.stream().filter(RouteMap.Route::index).toList() : same;
            if (shown.stream().allMatch(RouteMap.Route::redirect)) result.redirects.add(label(route));
        }
        String basename = options.path("basename").asText("");
        var affected = new LinkedHashMap<String, Set<RouteMap.Route>>();
        registry.snapshot().fields().forEachRemaining(page -> {
            String url = page.getValue().path("url").asText("");
            if (!page.getValue().path("url").isTextual()) return;
            var now = RouteMap.match(current, url, basename);
            var before = RouteMap.match(previous, url, basename);
            if (!now.isEmpty() || !before.isEmpty()) {
                var labels = new LinkedHashSet<String>();
                now.forEach(route -> labels.add(label(route)));
                result.pages.put(page.getKey(), labels);
                labels.forEach(label -> result.labels.computeIfAbsent(label, key -> new LinkedHashSet<>()).add(page.getKey()));
            }
            if (signatures(now).equals(signatures(before))) return;
            var routes = new LinkedHashSet<>(now);
            routes.addAll(before);
            affected.put(page.getKey(), routes);
        });
        var oldRoutes = signatures(previous);
        var newRoutes = signatures(current);
        var reported = new LinkedHashSet<String>();
        for (var route : java.util.stream.Stream.concat(current.stream(), previous.stream()).toList()) {
            if (oldRoutes.contains(signature(route)) && newRoutes.contains(signature(route)) || !reported.add(route.key())) continue;
            var names = new LinkedHashSet<String>();
            affected.forEach((page, routes) -> { if (routes.contains(route) || routes.stream().anyMatch(r -> r.key().equals(route.key()))) names.add(page); });
            result.changes.add(new Changed(owner.get(route), label(route), !keys(current).contains(route.key()), names));
        }
        return result;
    }

    List<Hit> hits(String change, Map<String, Map<String, String>> dependencies) {
        var result = new LinkedHashSet<Hit>();
        for (Changed item : changes) {
            if (!item.file().equals(change)) continue;
            String reason = "Route değişikliği: " + item.route();
            if (item.pages().isEmpty()) result.add(new Hit(null, item.route(), reason, !item.removed() && !redirects.contains(item.route())));
            for (String page : item.pages()) result.add(new Hit(page, item.route(), reason, !item.removed()));
        }
        dependencies.forEach((label, files) -> {
            String chain = files.get(change);
            if (chain == null) return;
            var names = labels.getOrDefault(label, Set.of());
            if (names.isEmpty()) result.add(new Hit(null, label, "Route bağımlılığı: " + chain, !redirects.contains(label)));
            for (String page : names) result.add(new Hit(page, label, "Route bağımlılığı: " + chain, true));
        });
        return List.copyOf(result);
    }

    private static String label(RouteMap.Route route) { return route.path(); }
    private static String signature(RouteMap.Route route) { return route.key() + "\n" + route.signature(); }
    private static Set<String> signatures(List<RouteMap.Route> routes) {
        var result = new LinkedHashSet<String>();
        routes.forEach(route -> result.add(signature(route)));
        return result;
    }
    private static LinkedHashSet<String> keys(List<RouteMap.Route> routes) {
        var result = new LinkedHashSet<String>();
        routes.forEach(route -> result.add(route.key()));
        return result;
    }
}
