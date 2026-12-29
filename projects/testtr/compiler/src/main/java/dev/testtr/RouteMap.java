package dev.testtr;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/** Reads literal React Router definitions. Anything it cannot read exactly becomes an uncertainty. */
final class RouteMap {
    /** Modules maps an identifier used by the route or its parents to its import specifier. */
    record Route(String path, boolean index, Map<String, String> modules, String signature, boolean redirect) {
        String key() { return path + (index ? " (index)" : ""); }
    }
    /** The remainder is the source without routes and their imports, so other edits stay visible. */
    record Result(List<Route> routes, List<String> uncertainties, String remainder) {}
    private record Import(int start, int end, Set<String> names, String specifier) {}
    private record Property(String name, String value, int start, int end) {}
    private record Parent(String path, String text) {}

    private static final Pattern IMPORT = Pattern.compile("\\bimport\\s+([\\p{L}\\p{N}_$*{},\\s]+?)\\s+from\\s*(['\"])([^'\"\\r\\n]+)\\2\\s*;?");
    private static final Pattern LAZY = Pattern.compile("\\b(?:const|let|var)\\s+([\\p{L}\\p{N}_$]+)\\s*=\\s*(?:React\\s*\\.\\s*)?lazy\\s*\\(");
    private static final Pattern DYNAMIC = Pattern.compile("\\bimport\\s*\\(\\s*(['\"])([^'\"\\r\\n]+)\\1\\s*\\)");
    private static final Pattern TAG = Pattern.compile("<((?:[A-Z][\\w$]*)?Route)(?![\\w$.])");
    private static final Pattern IDENTIFIER = Pattern.compile("(?<![\\w$.])[\\p{L}_$][\\p{L}\\p{N}_$]*");
    private static final Pattern NAMED = Pattern.compile("^\\s*(['\"]?)([\\p{L}_$][\\p{L}\\p{N}_$]*)\\1\\s*:");
    private static final Pattern METHOD = Pattern.compile("^\\s*(?:async\\s+)?([\\p{L}_$][\\p{L}\\p{N}_$]*)\\s*\\(");
    private static final Pattern REDIRECT = Pattern.compile("\\belement\\s*[:=]\\s*\\{?\\s*<Navigate\\s[^<>]*/>\\s*[,}]");
    private static final Set<String> CONTENT = Set.of("element", "Component", "component", "lazy");
    private final String label;
    private final String source;
    private final String masked;
    private final List<Import> imports = new ArrayList<>();
    private final Map<String, String> bindings = new LinkedHashMap<>();
    private final Set<String> used = new LinkedHashSet<>();
    private final List<Route> routes = new ArrayList<>();
    private final Set<String> uncertainties = new LinkedHashSet<>();

    private RouteMap(String label, String source) {
        this.label = label;
        this.source = source;
        this.masked = mask();
    }

    static Result parse(String label, String source) {
        return new RouteMap(label, source).read();
    }

    private Result read() {
        readImports();
        var definitions = new ArrayList<int[]>();
        int index = 0;
        while (index < masked.length()) {
            int end = route(index, masked.length(), List.of());
            if (end < 0) { index++; continue; }
            definitions.add(new int[]{index, end});
            index = end;
        }
        if (routes.isEmpty()) uncertain("route tanımı bulunamadı");
        var removed = new ArrayList<>(definitions);
        for (Import item : imports) if (used.containsAll(item.names())) removed.add(new int[]{item.start(), item.end()});
        String outside = without(masked, 0, masked.length(), definitions);
        if (Pattern.compile("[\\[,]\\s*\\.\\.\\.").matcher(outside).find()
                || Pattern.compile("(?s)<(Routes|Switch)\\b.*?(?<!=)\\{\\s*(?:\\.\\.\\.\\s*)?[\\p{L}_$][\\w$.]*\\s*(?:\\([^)]*\\))?\\s*}.*?</\\1").matcher(outside).find())
            uncertain("route listesi başka bir değerden genişletiliyor");
        return new Result(List.copyOf(routes), List.copyOf(uncertainties),
                without(source, 0, source.length(), removed).replaceAll("[\\s,]+", " ").strip());
    }

    /** Blanks comments and string contents without moving any position. */
    private String mask() {
        char[] text = source.toCharArray();
        for (int i = 0; i < text.length; i++) {
            char c = text[i];
            if (c == '/' && i + 1 < text.length && (text[i + 1] == '/' || text[i + 1] == '*')) {
                boolean line = text[i + 1] == '/';
                int end = line ? source.indexOf('\n', i) : source.indexOf("*/", i + 2);
                end = end < 0 ? text.length : line ? end : end + 2;
                for (; i < end; i++) if (text[i] != '\n') text[i] = ' ';
                i--;
            } else if (c == '"' || c == '\'' || c == '`') {
                int start = i;
                while (++i < text.length && text[i] != c && (c == '`' || text[i] != '\n')) {
                    if (text[i] == '\\' && i + 1 < text.length) text[i++] = '_';
                    if (text[i] != '\n') text[i] = '_';
                }
                if (i >= text.length || text[i] != c || TAG.matcher(source.substring(start, i)).find())
                    uncertain("metin veya tırnak sınırı çözülemedi");
            }
        }
        return new String(text);
    }

    private void readImports() {
        var statement = IMPORT.matcher(source);
        while (statement.find()) {
            if (!masked.startsWith("import", statement.start())) continue;
            var names = new LinkedHashSet<String>();
            for (String part : statement.group(1).split("[{},]")) {
                String[] words = part.strip().split("\\s+");
                String name = words[words.length - 1];
                if (!name.isEmpty() && !name.equals("type")) names.add(name);
            }
            add(new Import(statement.start(), statement.end(), names, statement.group(3)));
        }
        var lazy = LAZY.matcher(masked);
        while (lazy.find()) {
            int end = close(lazy.end() - 1, masked.length());
            if (end < 0) continue;
            var module = DYNAMIC.matcher(source).region(lazy.end(), end);
            if (!module.find()) continue;
            if (end < masked.length() && masked.charAt(end) == ';') end++;
            add(new Import(lazy.start(), end, Set.of(lazy.group(1)), module.group(2)));
        }
    }

    private void add(Import item) {
        imports.add(item);
        for (String name : item.names()) bindings.put(name, item.specifier());
    }

    /** Returns the end of the route starting here, or -1. */
    private int route(int start, int limit, List<Parent> parents) {
        char c = masked.charAt(start);
        if (c == '<') {
            var tag = TAG.matcher(masked).region(start, limit);
            return tag.lookingAt() ? element(start, tag.end(), limit, tag.group(1), parents) : -1;
        }
        return c == '{' ? object(start, limit, parents) : -1;
    }

    private int element(int start, int index, int limit, String tag, List<Parent> parents) {
        String path = null;
        boolean indexRoute = false;
        while (true) {
            while (index < limit && Character.isWhitespace(masked.charAt(index))) index++;
            if (index >= limit) return unreadable(start, limit);
            if (masked.startsWith("/>", index) || masked.charAt(index) == '>') break;
            if (masked.charAt(index) == '{') {
                uncertain("route özellikleri başka bir değerden genişletiliyor");
                index = close(index, limit);
                if (index < 0) return unreadable(start, limit);
                continue;
            }
            int nameStart = index;
            while (index < limit && (Character.isJavaIdentifierPart(masked.charAt(index)) || "-:".indexOf(masked.charAt(index)) >= 0)) index++;
            if (index == nameStart) return unreadable(start, limit);
            String name = source.substring(nameStart, index);
            String value = null;
            if (index < limit && masked.charAt(index) == '=') {
                int valueStart = ++index;
                if (valueStart >= limit) return unreadable(start, limit);
                char open = masked.charAt(valueStart);
                index = open == '{' ? close(valueStart, limit) : open == '"' || open == '\'' ? masked.indexOf(open, valueStart + 1) + 1 : -1;
                if (index <= valueStart || index > limit) return unreadable(start, limit);
                value = open == '{' ? source.substring(valueStart + 1, index - 1) : source.substring(valueStart, index);
            }
            if (name.equals("path")) path = literal(value);
            if (name.equals("index")) indexRoute = !"false".equals(value);
        }
        int before = routes.size();
        if (masked.startsWith("/>", index)) {
            // A route without a path stays in the surrounding text, so changes to it are still noticed.
            if (path == null && !indexRoute) return -1;
            finish(path, indexRoute, start, index + 2, List.of(), parents);
            return index + 2;
        }
        int body = index + 1;
        int end = body;
        int depth = 1;
        var next = Pattern.compile("<(/?)" + Pattern.quote(tag) + "(?![\\w$.])").matcher(masked).region(body, limit);
        while (depth > 0) {
            if (!next.find()) return unreadable(start, limit);
            end = next.start();
            if (!next.group(1).isEmpty()) depth--;
            else if (!selfClosing(next.end(), limit)) depth++;
        }
        int close = masked.indexOf('>', end) + 1;
        if (close <= 0 || close > limit) return unreadable(start, limit);
        children(path, indexRoute, start, close, body, end, parents, false);
        return path == null && !indexRoute && routes.size() == before ? -1 : close;
    }

    private boolean selfClosing(int index, int limit) {
        while (index < limit) {
            char c = masked.charAt(index);
            if (c == '{') { index = close(index, limit); if (index < 0) return false; continue; }
            if (c == '>') return masked.charAt(index - 1) == '/';
            index++;
        }
        return false;
    }

    private int object(int start, int limit, List<Parent> parents) {
        int end = close(start, limit);
        if (end < 0) return -1;
        var properties = new LinkedHashMap<String, Property>();
        boolean exact = true;
        for (int[] part : split(start + 1, end - 1)) {
            String raw = source.substring(part[0], part[1]);
            if (masked.substring(part[0], part[1]).isBlank()) continue;
            var named = NAMED.matcher(raw);
            var method = METHOD.matcher(raw);
            if (named.find()) properties.put(named.group(2), new Property(named.group(2), raw.substring(named.end()), part[0] + named.end(), part[1]));
            else if (method.find()) properties.put(method.group(1), new Property(method.group(1), raw, part[0], part[1]));
            else if (raw.strip().matches("[\\p{L}_$][\\p{L}\\p{N}_$]*")) properties.put(raw.strip(), new Property(raw.strip(), null, part[0], part[1]));
            else exact = false;
        }
        boolean content = CONTENT.stream().anyMatch(properties::containsKey);
        boolean children = properties.containsKey("children");
        boolean located = properties.containsKey("path") || properties.containsKey("index");
        if (!(located && (content || children)) && !(children && content)) return -1;
        // Destructured parameters such as ({ children, element }) are not route definitions.
        if (properties.values().stream().allMatch(property -> property.value() == null)) return -1;
        if (!exact) uncertain("route nesnesi başka bir değerden genişletiliyor");
        String path = properties.containsKey("path") ? literal(properties.get("path").value()) : null;
        boolean indexRoute = properties.containsKey("index") && !"false".equals(String.valueOf(properties.get("index").value()).strip());
        int before = routes.size();
        if (!children) {
            finish(path, indexRoute, start, end, List.of(), parents);
            return end;
        }
        Property nested = properties.get("children");
        int from = nested.start();
        while (from < nested.end() && Character.isWhitespace(masked.charAt(from))) from++;
        int to = from < nested.end() && masked.charAt(from) == '[' ? close(from, nested.end()) : -1;
        if (to < 0 || !masked.substring(to, nested.end()).isBlank()) {
            uncertain("alt route listesi sabit değil");
            finish(path, indexRoute, start, end, List.of(), parents);
        } else children(path, indexRoute, start, end, from + 1, to - 1, parents, true);
        return !located && routes.size() == before ? -1 : end;
    }

    private void children(String path, boolean index, int start, int end, int from, int to, List<Parent> parents, boolean array) {
        var ranges = new ArrayList<int[]>();
        // Separators in a child array belong to no route; other content there is reported as uncertain below.
        List<int[]> own = array ? List.of(new int[]{from, to}) : ranges;
        var nested = new ArrayList<Parent>(parents);
        nested.add(null);
        // The parent's own text must exclude its children, so their positions are collected first.
        int before = routes.size();
        var pending = new ArrayList<Route>();
        for (int pass = 0; pass < 2; pass++) {
            if (pass == 1) {
                routes.subList(before, routes.size()).clear();
                nested.set(nested.size() - 1, new Parent(path, without(source, start, end, own)));
            } else nested.set(nested.size() - 1, new Parent(path, ""));
            for (int i = from; i < to; ) {
                int stop = route(i, to, nested);
                if (stop < 0) { i++; continue; }
                if (pass == 0) ranges.add(new int[]{i, stop});
                i = stop;
            }
        }
        pending.addAll(routes.subList(before, routes.size()));
        routes.subList(before, routes.size()).clear();
        String rest = without(masked, from, to, ranges);
        if (array ? !rest.replace(",", "").isBlank() : Pattern.compile("(?<!=)\\{\\s*(?:\\.\\.\\.\\s*)?[\\p{L}_$][\\w$.]*\\s*(?:\\([^)]*\\))?\\s*}").matcher(rest).find())
            uncertain("alt route listesi sabit değil");
        finish(path, index, start, end, own, parents);
        routes.addAll(pending);
    }

    private void finish(String path, boolean index, int start, int end, List<int[]> children, List<Parent> parents) {
        if (path == null && !index) return;
        String full = "";
        var text = new StringBuilder();
        for (Parent parent : parents) {
            full = join(full, parent.path());
            text.append(parent.text()).append('\n');
        }
        full = join(full, path);
        String own = without(source, start, end, children);
        text.append(own);
        if (full.contains("?")) uncertain("isteğe bağlı route bölümü desteklenmiyor");
        var modules = new TreeMap<String, String>();
        String definition = RouteMap.maskOnly(text.toString());
        var identifier = IDENTIFIER.matcher(definition);
        while (identifier.find()) {
            String name = identifier.group();
            if (bindings.containsKey(name)) { modules.put(name, bindings.get(name)); used.add(name); }
            else if (Pattern.compile("\\b(?:const|let|var|function|class)\\s+" + Pattern.quote(name) + "(?![\\p{L}\\p{N}_$])").matcher(masked).find())
                uncertain("route aynı dosyadaki bir tanımı kullanıyor: " + name);
        }
        var dynamic = DYNAMIC.matcher(text);
        while (dynamic.find()) modules.put("import(" + dynamic.group(2) + ")", dynamic.group(2));
        routes.add(new Route("/" + full, index, modules, text.toString().replaceAll("\\s+", " ") + modules,
                bindings.getOrDefault("Navigate", "").startsWith("react-router") && REDIRECT.matcher(own).find()));
    }

    private static String maskOnly(String text) { return new RouteMap("", text).masked; }

    private static String join(String parent, String child) {
        if (child == null || child.isEmpty()) return parent;
        String value = trim(child);
        if (child.startsWith("/")) return value;
        String base = parent.endsWith("*") ? trim(parent.substring(0, parent.length() - 1)) : parent;
        return base.isEmpty() ? value : value.isEmpty() ? base : base + "/" + value;
    }
    private static String trim(String path) { return path.replaceAll("^/+|/+$", ""); }

    private String literal(String value) {
        var text = Pattern.compile("^\\s*(['\"`])([^'\"`\\\\$]*)\\1\\s*$").matcher(value == null ? "" : value);
        if (text.matches()) return text.group(2);
        uncertain("route yolu sabit metin değil");
        return null;
    }

    private int unreadable(int start, int limit) {
        uncertain("route yazımı çözülemedi");
        return Math.min(start + 1, limit);
    }

    private void uncertain(String reason) { uncertainties.add("Route belirsiz (" + label + "): " + reason); }

    /** Returns the position after the bracket matching the one at start, or -1. */
    private int close(int start, int limit) {
        int depth = 0;
        for (int i = start; i < limit; i++) {
            char c = masked.charAt(i);
            if (c == '{' || c == '[' || c == '(') depth++;
            else if ((c == '}' || c == ']' || c == ')') && --depth == 0) return i + 1;
        }
        return -1;
    }

    private List<int[]> split(int start, int end) {
        var parts = new ArrayList<int[]>();
        int from = start;
        for (int i = start; i < end; i++) {
            char c = masked.charAt(i);
            if (c == '{' || c == '[' || c == '(') {
                int next = close(i, end);
                if (next < 0) break;
                i = next - 1;
            } else if (c == ',') { parts.add(new int[]{from, i}); from = i + 1; }
        }
        parts.add(new int[]{from, end});
        return parts;
    }

    private static String without(String text, int start, int end, List<int[]> ranges) {
        var result = new StringBuilder();
        int from = start;
        for (int[] range : ranges.stream().sorted(java.util.Comparator.comparingInt(r -> r[0])).toList()) {
            if (range[0] > from) result.append(text, from, range[0]);
            from = Math.max(from, range[1]);
        }
        return result.append(text, from, Math.max(from, end)).toString();
    }

    /** Best matches by React Router's ranking; ties are all returned. */
    static List<Route> match(List<Route> routes, String url, String basename) {
        List<String> address = address(url, basename);
        if (address == null) return List.of();
        // A catch-all page says nothing about which screen the address opens.
        routes = routes.stream().filter(route -> !route.path().equals("/*")).toList();
        int best = Integer.MIN_VALUE;
        var result = new ArrayList<Route>();
        for (Route route : routes) {
            Integer score = score(route, address);
            if (score == null || score < best) continue;
            if (score > best) { best = score; result.clear(); }
            result.add(route);
        }
        return result;
    }

    private static List<String> address(String url, String basename) {
        String value = url;
        int hash = value.indexOf("#/");
        if (hash >= 0) value = value.substring(hash + 1);
        else value = value.replaceFirst("^[A-Za-z][A-Za-z0-9+.-]*://[^/?#]*", "");
        value = trim(value.split("[?#]", 2)[0].replaceFirst("^\\./", "")).replaceFirst("(?:^|/)index\\.html$", "");
        String base = trim(basename);
        if (hash < 0 && !base.isEmpty()) {
            if (!(value + "/").toLowerCase(Locale.ROOT).startsWith(base.toLowerCase(Locale.ROOT) + "/")) return null;
            value = trim(value.substring(base.length()));
        }
        return value.isEmpty() ? List.of() : List.of(value.split("/"));
    }

    private static Integer score(Route route, List<String> address) {
        String path = trim(route.path());
        List<String> segments = path.isEmpty() ? List.of() : List.of(path.split("/"));
        boolean splat = !segments.isEmpty() && segments.get(segments.size() - 1).equals("*");
        if (splat ? address.size() < segments.size() - 1 : address.size() != segments.size()) return null;
        int score = segments.size() + (route.index() ? 2 : 0) + (splat ? -2 : 0);
        for (int i = 0; i < segments.size() - (splat ? 1 : 0); i++) {
            if (segments.get(i).startsWith(":")) score += 3;
            else if (segments.get(i).equalsIgnoreCase(address.get(i))) score += 10;
            else return null;
        }
        return score;
    }
}
