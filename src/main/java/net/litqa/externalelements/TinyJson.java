package net.litqa.externalelements;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the JSON documents of a mod jar without pulling in a JSON library.
 *
 * <p>Models and blockstates are small and regular, so a few hundred lines of recursive descent are enough and the
 * plugin stays free of third party dependencies, which is what the plugin guidelines ask for.
 */
final class TinyJson {

    private final String text;
    private int index;

    private TinyJson(String text) {
        this.text = text;
    }

    /**
     * Parses a document into maps, lists, strings, doubles, booleans and nulls.
     *
     * @return the parsed document, or null when the text is not valid JSON
     */
    static Object parse(String text) {
        if (text == null) {
            return null;
        }
        TinyJson parser = new TinyJson(text);
        try {
            parser.skipWhitespace();
            Object value = parser.readValue();
            parser.skipWhitespace();
            return value;
        } catch (IllegalStateException exception) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> object(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    @SuppressWarnings("unchecked")
    static List<Object> array(Object value) {
        return value instanceof List<?> list ? (List<Object>) list : List.of();
    }

    static String string(Object value) {
        return value instanceof String text ? text : null;
    }

    static double number(Object value, double fallback) {
        return value instanceof Number number ? number.doubleValue() : fallback;
    }

    static List<Double> numbers(Object value) {
        List<Double> numbers = new ArrayList<>();
        for (Object element : array(value)) {
            if (element instanceof Number number) {
                numbers.add(number.doubleValue());
            }
        }
        return numbers;
    }

    private Object readValue() {
        if (index >= text.length()) {
            throw new IllegalStateException("Unexpected end of JSON");
        }
        char current = text.charAt(index);
        return switch (current) {
            case '{' -> readObject();
            case '[' -> readArray();
            case '"' -> readString();
            case 't' -> readLiteral("true", Boolean.TRUE);
            case 'f' -> readLiteral("false", Boolean.FALSE);
            case 'n' -> readLiteral("null", null);
            default -> readNumber();
        };
    }

    private Map<String, Object> readObject() {
        Map<String, Object> result = new LinkedHashMap<>();
        index++;
        skipWhitespace();
        if (peek() == '}') {
            index++;
            return result;
        }
        while (true) {
            skipWhitespace();
            String key = readString();
            skipWhitespace();
            expect(':');
            skipWhitespace();
            result.put(key, readValue());
            skipWhitespace();
            char next = next();
            if (next == '}') {
                return result;
            }
            if (next != ',') {
                throw new IllegalStateException("Expected , or } at " + index);
            }
        }
    }

    private List<Object> readArray() {
        List<Object> result = new ArrayList<>();
        index++;
        skipWhitespace();
        if (peek() == ']') {
            index++;
            return result;
        }
        while (true) {
            skipWhitespace();
            result.add(readValue());
            skipWhitespace();
            char next = next();
            if (next == ']') {
                return result;
            }
            if (next != ',') {
                throw new IllegalStateException("Expected , or ] at " + index);
            }
        }
    }

    private String readString() {
        expect('"');
        StringBuilder value = new StringBuilder();
        while (index < text.length()) {
            char current = text.charAt(index++);
            if (current == '"') {
                return value.toString();
            }
            if (current != '\\') {
                value.append(current);
                continue;
            }
            if (index >= text.length()) {
                break;
            }
            char escaped = text.charAt(index++);
            switch (escaped) {
                case 'n' -> value.append('\n');
                case 't' -> value.append('\t');
                case 'r' -> value.append('\r');
                case 'b' -> value.append('\b');
                case 'f' -> value.append('\f');
                case 'u' -> {
                    if (index + 4 <= text.length()) {
                        try {
                            value.append((char) Integer.parseInt(text.substring(index, index + 4), 16));
                            index += 4;
                        } catch (NumberFormatException exception) {
                            value.append("\\u");
                        }
                    }
                }
                default -> value.append(escaped);
            }
        }
        throw new IllegalStateException("Unterminated string at " + index);
    }

    private Double readNumber() {
        int start = index;
        while (index < text.length() && "-+.eE0123456789".indexOf(text.charAt(index)) >= 0) {
            index++;
        }
        if (start == index) {
            throw new IllegalStateException("Unexpected character at " + index);
        }
        return Double.parseDouble(text.substring(start, index));
    }

    private Object readLiteral(String literal, Object value) {
        if (!text.startsWith(literal, index)) {
            throw new IllegalStateException("Expected " + literal + " at " + index);
        }
        index += literal.length();
        return value;
    }

    private void expect(char expected) {
        if (next() != expected) {
            throw new IllegalStateException("Expected " + expected + " at " + (index - 1));
        }
    }

    private char next() {
        if (index >= text.length()) {
            throw new IllegalStateException("Unexpected end of JSON");
        }
        return text.charAt(index++);
    }

    private char peek() {
        return index < text.length() ? text.charAt(index) : '\0';
    }

    private void skipWhitespace() {
        while (index < text.length() && Character.isWhitespace(text.charAt(index))) {
            index++;
        }
    }
}
