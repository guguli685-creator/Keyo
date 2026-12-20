package org.json;

/** harness 桩用极简 JSON 解析/序列化。 */
class JsonParser {
    private final String s;
    private int p;
    JsonParser(String s) { this.s = s == null ? "" : s; }

    Object parseValue() throws Exception {
        skip();
        if (p >= s.length()) return null;
        char c = s.charAt(p);
        if (c == '{') return parseObject();
        if (c == '[') return parseArray();
        if (c == '"') return parseString();
        if (s.startsWith("true", p)) { p += 4; return Boolean.TRUE; }
        if (s.startsWith("false", p)) { p += 5; return Boolean.FALSE; }
        if (s.startsWith("null", p)) { p += 4; return null; }
        int start = p;
        while (p < s.length() && "-+0123456789.eE".indexOf(s.charAt(p)) >= 0) p++;
        String num = s.substring(start, p);
        try { return Long.parseLong(num); }
        catch (Exception e) { return Double.parseDouble(num); }
    }

    private JSONObject parseObject() throws Exception {
        JSONObject o = new JSONObject();
        p++; skip();
        if (p < s.length() && s.charAt(p) == '}') { p++; return o; }
        while (true) {
            skip();
            String k = parseString();
            skip();
            if (p < s.length() && s.charAt(p) == ':') p++;
            o.map.put(k, parseValue());
            skip();
            if (p < s.length() && s.charAt(p) == ',') { p++; continue; }
            if (p < s.length() && s.charAt(p) == '}') p++;
            return o;
        }
    }

    private JSONArray parseArray() throws Exception {
        JSONArray a = new JSONArray();
        p++; skip();
        if (p < s.length() && s.charAt(p) == ']') { p++; return a; }
        while (true) {
            a.list.add(parseValue());
            skip();
            if (p < s.length() && s.charAt(p) == ',') { p++; continue; }
            if (p < s.length() && s.charAt(p) == ']') p++;
            return a;
        }
    }

    private String parseString() {
        StringBuilder sb = new StringBuilder();
        p++; // opening quote
        while (p < s.length()) {
            char c = s.charAt(p++);
            if (c == '"') break;
            if (c == '\\' && p < s.length()) {
                char e = s.charAt(p++);
                switch (e) {
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case 't': sb.append('\t'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'u':
                        sb.append((char) Integer.parseInt(
                                s.substring(p, p + 4), 16));
                        p += 4;
                        break;
                    default: sb.append(e);
                }
            } else sb.append(c);
        }
        return sb.toString();
    }

    private void skip() {
        while (p < s.length() && Character.isWhitespace(s.charAt(p))) p++;
    }

    static String write(Object v) {
        StringBuilder sb = new StringBuilder();
        write(sb, v);
        return sb.toString();
    }

    private static void write(StringBuilder sb, Object v) {
        if (v == null) { sb.append("null"); return; }
        if (v instanceof JSONObject) {
            sb.append('{');
            boolean first = true;
            for (java.util.Map.Entry<String, Object> e
                    : ((JSONObject) v).map.entrySet()) {
                if (!first) sb.append(',');
                first = false;
                write(sb, e.getKey());
                sb.append(':');
                write(sb, e.getValue());
            }
            sb.append('}');
            return;
        }
        if (v instanceof JSONArray) {
            sb.append('[');
            boolean first = true;
            for (Object e : ((JSONArray) v).list) {
                if (!first) sb.append(',');
                first = false;
                write(sb, e);
            }
            sb.append(']');
            return;
        }
        if (v instanceof Number || v instanceof Boolean) {
            sb.append(v);
            return;
        }
        sb.append('"');
        String str = String.valueOf(v);
        for (int i = 0; i < str.length(); i++) {
            char c = str.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        sb.append('"');
    }
}
