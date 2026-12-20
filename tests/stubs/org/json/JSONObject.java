package org.json;
import java.util.LinkedHashMap;
import java.util.Map;
/** 桌面 harness JSON 桩：真序列化/解析，够载荷往返核对。 */
public class JSONObject {
    public static final Object NULL = new Object() {
        public String toString() { return "null"; }
    };
    final Map<String, Object> map = new LinkedHashMap<>();
    public boolean has(String k) { return map.containsKey(k); }
    public Object get(String k) throws Exception {
        if (!map.containsKey(k)) throw new Exception("no key " + k);
        return map.get(k);
    }
    public java.util.Iterator<String> keys() { return map.keySet().iterator(); }
    public Object remove(String k) { return map.remove(k); }
    public int length() { return map.size(); }
    public JSONObject() {}
    public JSONObject(String s) throws Exception {
        Object v = new JsonParser(s).parseValue();
        if (v instanceof JSONObject)
            map.putAll(((JSONObject) v).map);
    }
    public JSONObject put(String k, Object v) { map.put(k, v); return this; }
    public JSONObject put(String k, int v) { map.put(k, v); return this; }
    public JSONObject put(String k, long v) { map.put(k, v); return this; }
    public JSONObject put(String k, boolean v) { map.put(k, v); return this; }
    public String optString(String k) { return optString(k, ""); }
    public String optString(String k, String d) {
        Object v = map.get(k); return v == null ? d : String.valueOf(v);
    }
    public int optInt(String k, int d) {
        Object v = map.get(k); return v instanceof Number ? ((Number) v).intValue() : d;
    }
    public long optLong(String k, long d) {
        Object v = map.get(k); return v instanceof Number ? ((Number) v).longValue() : d;
    }
    public boolean optBoolean(String k) { return optBoolean(k, false); }
    public boolean optBoolean(String k, boolean d) {
        Object v = map.get(k); return v instanceof Boolean ? (Boolean) v : d;
    }
    public JSONArray optJSONArray(String k) {
        Object v = map.get(k); return v instanceof JSONArray ? (JSONArray) v : null;
    }
    public JSONObject optJSONObject(String k) {
        Object v = map.get(k); return v instanceof JSONObject ? (JSONObject) v : null;
    }
    public String toString() { return JsonParser.write(this); }
    public String toString(int indent) { return JsonParser.write(this); }
}
