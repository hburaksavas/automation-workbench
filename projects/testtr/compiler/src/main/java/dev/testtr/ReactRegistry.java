package dev.testtr;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Finds Registry candidates in the React source of each Registry page. The objects list has the shape of a
 * Discovery report, so the same proposal, browser validation and explicit selection steps apply to it.
 */
public final class ReactRegistry {
    /** Matches counts elements with this locator in the page's source; it is not a browser observation. */
    public record Candidate(String name, String css, String type, String quality, int matches, boolean interacted,
                            boolean mainFrame, String frame, String page, String url, String file, int line) {}
    public record Skipped(String page, String file, int line, String element, String reason) {}
    public record Report(int schemaVersion, String origin, List<Candidate> objects, List<Skipped> skipped,
                         List<String> pagesWithoutSource, List<String> routesWithoutPage, List<String> uncertainties) {}
    private record Item(String file, JsxReader.Node node, List<JsxReader.Node> labels) {}
    private static final class Skip extends Exception {
        Skip(String reason) { super(reason, null, false, false); }
    }

    private static final List<String> LOCATORS = List.of("data-testid", "data-test", "data-qa", "id", "name", "aria-label");
    private static final Set<String> LABELABLE = Set.of("button", "input", "select", "textarea");
    private static final Set<String> CONTROL_ATTRIBUTES = Set.of("data-testid", "data-test", "data-qa", "id", "href", "to", "name",
            "label", "placeholder", "checked", "defaultChecked", "defaultValue");
    private static final Pattern CONTROL_NAME = Pattern.compile(
            "(?:Button|Link|Field|Input|Select|Checkbox|Radio|Switch|Autocomplete|Combobox|ComboBox|Textarea|TextArea|Picker|Slider|MenuItem)$");
    private static final Pattern EVENT = Pattern.compile("on[A-Z].*");
    private static final Pattern SOURCE = Pattern.compile("(?i).+\\.(?:[cm]?js|jsx|ts|tsx)");
    private static final Pattern SPACE = Pattern.compile("[\\s\\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000\\ufeff]+");

    public Report find(Path repository, ObjectRegistry registry, JsonNode config, String baseUrl) throws Exception {
        Path root = repository.toAbsolutePath().normalize();
        if (config == null || !config.isObject() || config.path("schemaVersion").asInt() != 1 || !config.path("pages").isObject())
            throw new IllegalArgumentException("Etki ayarında schemaVersion: 1 ve pages nesnesi gereklidir.");
        if (!config.has("imports")) throw new IllegalArgumentException("React kaynağını okumak için imports ayarı gereklidir.");
        var mappings = new LinkedHashMap<String, List<Pattern>>();
        for (var fields = config.path("pages").fields(); fields.hasNext(); ) {
            var field = fields.next();
            if (registry.page(field.getKey()).isMissingNode()) throw new IllegalArgumentException("Etki eşlemesinde bilinmeyen sayfa: " + field.getKey());
            mappings.put(field.getKey(), ImpactAnalyzer.patterns(field.getValue()));
        }
        var routing = config.has("routes") ? RouteImpact.read(root, config, registry, List.of(), null) : null;
        var imports = ImportGraph.build(root, config.get("imports"), mappings, routing == null ? List.of() : routing.entries());
        var uncertainties = new LinkedHashSet<>(imports.uncertainties());
        var files = new LinkedHashMap<String, Set<String>>();
        imports.pages().forEach((page, found) -> files.computeIfAbsent(page, key -> new TreeSet<>()).addAll(found.keySet()));
        var routesWithoutPage = new LinkedHashSet<String>();
        if (routing != null) {
            uncertainties.addAll(routing.uncertainties());
            routesWithoutPage.addAll(imports.routes().keySet());
            routesWithoutPage.removeAll(routing.redirects());
            routing.pages().forEach((page, labels) -> labels.forEach(label -> {
                routesWithoutPage.remove(label);
                files.computeIfAbsent(page, key -> new TreeSet<>()).addAll(imports.routes().getOrDefault(label, Map.of()).keySet());
            }));
        }
        var sources = new LinkedHashMap<String, JsxReader.Result>();
        var objects = new ArrayList<Candidate>();
        var skipped = new ArrayList<Skipped>();
        var without = new ArrayList<String>();
        for (var pages = registry.snapshot().fields(); pages.hasNext(); ) {
            var page = pages.next();
            var items = new ArrayList<Item>();
            for (String file : files.getOrDefault(page.getKey(), Set.of())) {
                if (!SOURCE.matcher(file).matches()) continue;
                var result = sources.get(file);
                if (result == null) {
                    boolean inside = root.resolve(file).toRealPath().startsWith(root.toRealPath());
                    if (!inside) uncertainties.add("Depo dışına bağlanan dosya okunmadı: " + file);
                    result = JsxReader.read(inside ? Files.readString(root.resolve(file)) : "");
                    sources.put(file, result);
                    for (int line : result.unreadableLines()) uncertainties.add("JSX olarak okunamayan bölüm: " + file + ":" + line);
                }
                for (var element : result.elements()) collect(file, element, List.of(), items);
            }
            if (items.isEmpty()) { without.add(page.getKey()); continue; }
            String url = address(page.getKey(), page.getValue().path("url").asText(""), baseUrl);
            var seen = new LinkedHashSet<List<String>>();
            for (Item item : items) {
                var node = item.node();
                try {
                    if (!interactive(node)) continue;
                    String name = name(item, items);
                    String css = null;
                    int matches = 0;
                    for (String attribute : LOCATORS) {
                        String value = node.attributes.get(attribute);
                        if (value == null || value.isEmpty()) continue;
                        int count = (int) items.stream().filter(other -> value.equals(other.node().attributes.get(attribute))).count();
                        if (css == null || count == 1) { css = "[" + attribute + "=\"" + escape(value) + "\"]"; matches = count; }
                        if (count == 1) break;
                    }
                    if (css == null) throw new Skip("Sabit değerli bir locator özelliği yok: " + String.join(", ", LOCATORS));
                    String type = type(node);
                    // Repeated identical elements stay one candidate; matches shows that it is not unique.
                    if (seen.add(List.of(name, css, type)))
                        objects.add(new Candidate(name, css, type, "attribute", matches, false, true, "source", page.getKey(), url, item.file(), node.line));
                } catch (Skip skip) {
                    skipped.add(new Skipped(page.getKey(), item.file(), node.line, node.tag, skip.getMessage()));
                }
            }
        }
        return new Report(1, "react-source", List.copyOf(objects), List.copyOf(skipped), List.copyOf(without),
                List.copyOf(routesWithoutPage), List.copyOf(uncertainties));
    }

    private static String address(String page, String url, String baseUrl) {
        try {
            URI target = URI.create(url);
            if (!target.isAbsolute()) {
                if (baseUrl == null || baseUrl.isBlank()) throw new IllegalArgumentException("göreli adres için testtr.baseUrl gereklidir");
                URI base = URI.create(baseUrl);
                if (!base.isAbsolute()) throw new IllegalArgumentException("testtr.baseUrl tam adres olmalıdır");
                target = base.resolve(target);
            }
            return target.toString();
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Sayfa adresi çözülemedi (" + page + "): " + exception.getMessage(), exception);
        }
    }

    private static void collect(String file, JsxReader.Node node, List<JsxReader.Node> labels, List<Item> items) {
        if (node.tag != null && !node.tag.isEmpty()) items.add(new Item(file, node, labels));
        var inner = labels;
        if ("label".equals(node.tag)) {
            inner = new ArrayList<>(labels);
            inner.add(node);
        }
        for (var child : node.children) collect(file, child, inner, items);
        for (var child : node.nested) collect(file, child, List.of(), items);
    }

    /** The same elements that Discovery records in the browser. */
    private static boolean interactive(JsxReader.Node node) throws Skip {
        if (node.component()) {
            if (looksInteractive(node))
                throw new Skip("Özel bileşenin ürettiği HTML kaynaktan bilinemiyor");
            return false;
        }
        String role = node.attributes.getOrDefault("role", "");
        boolean found = switch (node.tag) {
            case "input", "button", "select", "textarea" -> true;
            case "a" -> node.attributes.containsKey("href") || "button".equals(role);
            default -> role != null && Set.of("button", "textbox", "combobox").contains(role)
                    || "true".equals(node.attributes.get("contentEditable"));
        };
        if (!found) return false;
        if (node.spread) throw new Skip("Özellikler başka bir değerden genişletiliyor");
        return !(node.tag.equals("input") && literal(node, "type").equalsIgnoreCase("hidden"));
    }

    /** A hint for the report only: it may list a component that turns out to render no control. */
    private static boolean looksInteractive(JsxReader.Node node) {
        String name = node.tag.substring(node.tag.lastIndexOf('.') + 1);
        if (name.equals("Navigate") || name.endsWith("Route")) return false;
        // React Router's older Switch groups routes; a form switch has no children.
        if (name.equals("Switch") && !node.children.isEmpty()) return false;
        return CONTROL_NAME.matcher(name).find()
                || node.attributes.keySet().stream().anyMatch(key -> CONTROL_ATTRIBUTES.contains(key) || EVENT.matcher(key).matches());
    }

    /** Follows the naming order of Discovery; an unknown earlier source is never replaced by a later one. */
    private static String name(Item item, List<Item> items) throws Skip {
        var node = item.node();
        String name = "";
        if (LABELABLE.contains(node.tag)) {
            String id = literal(node, "id");
            var labels = new LinkedHashSet<>(item.labels());
            if (!id.isEmpty()) for (Item other : items)
                if (other.file().equals(item.file()) && "label".equals(other.node().tag) && id.equals(other.node().attributes.get("htmlFor"))) labels.add(other.node());
            var texts = new LinkedHashSet<String>();
            for (var label : labels) {
                String text = label.labelText();
                if (text == null) throw new Skip("Etiket metni sabit değil");
                texts.add(clean(text));
            }
            if (texts.size() > 1) throw new Skip("Birden fazla etiket var");
            if (!texts.isEmpty()) name = texts.iterator().next();
        }
        if (name.isEmpty()) name = clean(literal(node, "aria-label"));
        if (name.isEmpty() && node.attributes.containsKey("aria-labelledby")) throw new Skip("aria-labelledby ile verilen ad kaynaktan çözülmüyor");
        if (name.isEmpty()) name = clean(literal(node, "placeholder"));
        if (name.isEmpty() && (node.tag.equals("button") || node.tag.equals("a") || literal(node, "role").equals("button"))) {
            String text = node.content();
            if (text == null) throw new Skip("Görünen metin sabit değil");
            name = clean(text);
        }
        if (name.isEmpty()) name = clean(literal(node, "name"));
        if (name.isEmpty()) name = clean(literal(node, "id"));
        if (name.isEmpty()) name = node.tag;
        return name.length() > 160 ? name.substring(0, 160) : name;
    }

    private static String type(JsxReader.Node node) throws Skip {
        String input = node.tag.equals("input") ? literal(node, "type").toLowerCase(java.util.Locale.ROOT) : "";
        String role = literal(node, "role");
        if (node.tag.equals("select")) return "select";
        if (input.equals("checkbox") || input.equals("radio")) return input;
        if (node.tag.equals("button") || role.equals("button") || input.equals("submit") || input.equals("button")) return "button";
        if (node.tag.equals("input") || node.tag.equals("textarea") || role.equals("textbox")
                || literal(node, "contentEditable").equals("true")) return "input";
        return "text";
    }

    private static String literal(JsxReader.Node node, String attribute) throws Skip {
        if (!node.attributes.containsKey(attribute)) return "";
        String value = node.attributes.get(attribute);
        if (value == null) throw new Skip("Özellik değeri sabit değil: " + attribute);
        return value;
    }

    private static String clean(String text) { return SPACE.matcher(text).replaceAll(" ").strip(); }

    /** The result of the browser's CSS.escape, which Discovery uses for its locators. */
    static String escape(String value) {
        var result = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean digit = c >= '0' && c <= '9';
            if (c == 0) result.append('\uFFFD');
            else if (c < 0x20 || c == 0x7f || digit && (i == 0 || i == 1 && value.charAt(0) == '-'))
                result.append('\\').append(Integer.toHexString(c)).append(' ');
            else if (c >= 0x80 || digit || c == '_' || c == '-' && value.length() > 1 || c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z')
                result.append(c);
            else result.append('\\').append(c);
        }
        return result.toString();
    }
}
