package dev.testtr;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Reads JSX elements without running code. Values that are not literals stay unknown. */
final class JsxReader {
    /** Tag is null for text and expressions and empty for fragments; text is null when unknown. */
    static final class Node {
        final String tag;
        final String text;
        final int line;
        /** A null value means the attribute exists but its value is not a literal. */
        final Map<String, String> attributes = new LinkedHashMap<>();
        final List<Node> children = new ArrayList<>();
        /** Elements inside attribute values; they are not part of this element's text. */
        final List<Node> nested = new ArrayList<>();
        boolean spread;
        Node(String tag, String text, int line) { this.tag = tag; this.text = text; this.line = line; }
        boolean component() { return tag != null && !tag.isEmpty() && (Character.isUpperCase(tag.charAt(0)) || tag.indexOf('.') >= 0); }

        /** Text as the browser's textContent would hold it, or null when it cannot be known. */
        String content() { return content(Set.of()); }

        /** Text of a label without the options or initial value of the controls inside it. */
        String labelText() { return content(CONTROLS); }

        private String content(Set<String> ignored) {
            if (tag == null) return text;
            if (ignored.contains(tag)) return "";
            if (component() || spread || attributes.containsKey("dangerouslySetInnerHTML") || attributes.containsKey("children")) return null;
            var result = new StringBuilder();
            for (Node child : children) {
                String value = child.content(ignored);
                if (value == null) return null;
                result.append(value);
            }
            return result.toString();
        }
    }
    record Result(List<Node> elements, List<Integer> unreadableLines) {}
    private static final class Unreadable extends RuntimeException {
        Unreadable() { super(null, null, false, false); }
    }

    private static final Set<String> CONTROLS = Set.of("select", "textarea", "datalist");
    private static final Set<String> OPERATORS = Set.of("return", "case", "default", "else", "do", "in", "of", "typeof",
            "void", "delete", "new", "await", "yield", "instanceof", "throw", "extends");
    private static final Pattern STRING = Pattern.compile("(?s)\\s*(?:'([^'\\\\\\n]*)'|\"([^\"\\\\\\n]*)\"|`([^`\\\\$]*)`)\\s*");
    private static final Pattern ENTITY = Pattern.compile("&(#\\d{1,7}|#[xX][0-9a-fA-F]{1,6}|[A-Za-z][A-Za-z0-9]*);");
    private static final Map<String, String> ENTITIES = Map.of("amp", "&", "lt", "<", "gt", ">", "quot", "\"", "apos", "'", "nbsp", "\u00a0");
    private static final int MAX_DEPTH = 300;
    private final String source;
    private int position;
    private int depth;

    private JsxReader(String source) { this.source = source; }

    static Result read(String source) {
        var reader = new JsxReader(source);
        var elements = new ArrayList<Node>();
        var unreadable = new ArrayList<Integer>();
        reader.script(elements, unreadable);
        return new Result(elements, unreadable);
    }

    /** Scans script code up to the closing brace of the current expression, or to the end at the top level. */
    private void script(List<Node> elements, List<Integer> unreadable) {
        if (++depth > MAX_DEPTH) throw new Unreadable();
        int braces = 0;
        boolean operand = false;
        while (position < source.length()) {
            char c = source.charAt(position);
            if (Character.isWhitespace(c)) { position++; continue; }
            if (comment()) continue;
            if (c == '\'' || c == '"') { quoted(c); operand = true; continue; }
            if (c == '`') { template(elements, unreadable); operand = true; continue; }
            if (c == '/' && !operand && regex()) { operand = true; continue; }
            if (Character.isJavaIdentifierPart(c)) {
                int start = position;
                while (position < source.length() && Character.isJavaIdentifierPart(source.charAt(position))) position++;
                operand = !OPERATORS.contains(source.substring(start, position)) || start > 0 && source.charAt(start - 1) == '.';
                continue;
            }
            if (c == '<' && !operand && position + 1 < source.length()
                    && (Character.isLetter(source.charAt(position + 1)) || source.charAt(position + 1) == '>')) {
                int start = position;
                int level = depth;
                try {
                    elements.add(element());
                } catch (Unreadable exception) {
                    // Only the outermost scan recovers, so broken input is not retried at every level.
                    if (unreadable == null) throw exception;
                    unreadable.add(line(start));
                    depth = level;
                    position = start + 1;
                }
                operand = true;
                continue;
            }
            if (c == '{') braces++;
            if (c == '}' && --braces < 0) {
                if (unreadable == null) { depth--; return; }
                braces = 0;
            }
            operand = c == ')' || c == ']';
            position++;
        }
        if (unreadable == null) throw new Unreadable();
        depth--;
    }

    private Node element() {
        if (++depth > MAX_DEPTH) throw new Unreadable();
        int line = line(position++);
        var node = new Node(name(), null, line);
        while (true) {
            space();
            if (take("/>")) { depth--; return node; }
            if (take(">")) break;
            if (take("{")) {
                space();
                if (!source.startsWith("...", position)) throw new Unreadable();
                script(node.nested, null);
                position++;
                node.spread = true;
                continue;
            }
            String attribute = name();
            if (attribute.isEmpty()) throw new Unreadable();
            space();
            String value = "true";
            if (take("=")) {
                space();
                char c = current();
                if (c == '"' || c == '\'') {
                    int end = source.indexOf(c, position + 1);
                    if (end < 0) throw new Unreadable();
                    value = decode(source.substring(position + 1, end));
                    position = end + 1;
                } else if (c == '{') {
                    var expression = expression();
                    value = expression == null ? "" : expression.text;
                    if (expression != null) node.nested.addAll(expression.children);
                } else if (c == '<') {
                    node.nested.add(element());
                    value = null;
                } else throw new Unreadable();
            }
            node.attributes.put(attribute, value);
        }
        while (true) {
            char c = current();
            if (source.startsWith("</", position)) {
                position += 2;
                space();
                if (!name().equals(node.tag)) throw new Unreadable();
                space();
                if (!take(">")) throw new Unreadable();
                depth--;
                return node;
            }
            if (c == '<') node.children.add(element());
            else if (c == '{') {
                var expression = expression();
                // Booleans render nothing as children.
                if (expression != null && !"true".equals(expression.text) && !"false".equals(expression.text)) node.children.add(expression);
            } else {
                int start = position;
                while (current() != '<' && current() != '{') position++;
                node.children.add(new Node(null, text(source.substring(start, position)), line(start)));
            }
        }
    }

    /** Returns null for an empty expression such as a comment. */
    private Node expression() {
        int start = ++position;
        var elements = new ArrayList<Node>();
        script(elements, null);
        String code = source.substring(start, position++);
        var literal = STRING.matcher(code);
        if (literal.matches()) {
            for (int group = 1; group <= 3; group++)
                if (literal.group(group) != null) return new Node(null, literal.group(group), line(start));
        }
        if (code.isBlank() || code.strip().startsWith("/*") && code.indexOf("*/") == code.stripTrailing().length() - 2) return null;
        if (code.strip().equals("true") || code.strip().equals("false")) return new Node(null, code.strip(), line(start));
        var result = new Node(null, null, line(start));
        result.children.addAll(elements);
        return result;
    }

    private String name() {
        int start = position;
        while (position < source.length() && (Character.isJavaIdentifierPart(source.charAt(position)) || "-.:".indexOf(source.charAt(position)) >= 0)) position++;
        return source.substring(start, position);
    }

    private void space() {
        while (position < source.length() && (Character.isWhitespace(source.charAt(position)) || comment()))
            if (position < source.length() && Character.isWhitespace(source.charAt(position))) position++;
    }

    private char current() {
        if (position >= source.length()) throw new Unreadable();
        return source.charAt(position);
    }

    private boolean take(String value) {
        if (!source.startsWith(value, position)) return false;
        position += value.length();
        return true;
    }

    private boolean comment() {
        boolean single = source.startsWith("//", position);
        if (!single && !source.startsWith("/*", position)) return false;
        int end = source.indexOf(single ? "\n" : "*/", position + 2);
        position = end < 0 ? source.length() : end + (single ? 1 : 2);
        return true;
    }

    private void quoted(char quote) {
        int index = position + 1;
        while (index < source.length() && source.charAt(index) != quote && source.charAt(index) != '\n')
            index += source.charAt(index) == '\\' ? 2 : 1;
        // An unclosed quote is ordinary text left over from an unreadable element.
        position = index < source.length() && source.charAt(index) == quote ? index + 1 : position + 1;
    }

    private void template(List<Node> elements, List<Integer> unreadable) {
        int start = position++;
        while (position < source.length()) {
            char c = source.charAt(position);
            if (c == '\\') position += 2;
            else if (c == '`') { position++; return; }
            else if (take("${")) {
                try {
                    script(elements, null);
                    position++;
                } catch (Unreadable exception) {
                    if (unreadable == null) throw exception;
                    unreadable.add(line(start));
                    position = source.length();
                }
            } else position++;
        }
        if (unreadable == null) throw new Unreadable();
    }

    private boolean regex() {
        boolean group = false;
        for (int index = position + 1; index < source.length() && source.charAt(index) != '\n'; index++) {
            char c = source.charAt(index);
            if (c == '\\') index++;
            else if (c == '[') group = true;
            else if (c == ']') group = false;
            else if (c == '/' && !group) { position = index + 1; return true; }
        }
        return false;
    }

    private int line(int index) {
        int result = 1;
        for (int i = 0; i < index; i++) if (source.charAt(i) == '\n') result++;
        return result;
    }

    /** JSX drops line breaks together with the indentation around them. */
    private static String text(String raw) {
        String[] lines = raw.split("\\r?\\n", -1);
        var kept = new ArrayList<String>();
        for (int i = 0; i < lines.length; i++) {
            String value = lines[i];
            if (i > 0) value = value.replaceFirst("^[ \\t]+", "");
            if (i < lines.length - 1) value = value.replaceFirst("[ \\t]+$", "");
            if (!value.isEmpty()) kept.add(value);
        }
        return decode(String.join(" ", kept));
    }

    private static String decode(String raw) {
        var matcher = ENTITY.matcher(raw);
        var result = new StringBuilder();
        while (matcher.find()) {
            String name = matcher.group(1);
            String value = ENTITIES.get(name);
            if (name.startsWith("#")) {
                int code = name.substring(1, 2).equalsIgnoreCase("x") ? Integer.parseInt(name.substring(2), 16) : Integer.parseInt(name.substring(1));
                value = Character.isValidCodePoint(code) ? Character.toString(code) : null;
            }
            if (value == null) return null;
            matcher.appendReplacement(result, java.util.regex.Matcher.quoteReplacement(value));
        }
        return matcher.appendTail(result).toString();
    }
}
