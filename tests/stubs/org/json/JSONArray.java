package org.json;
import java.util.ArrayList;
import java.util.List;
public class JSONArray {
    final List<Object> list = new ArrayList<>();
    public JSONArray put(Object v) { list.add(v); return this; }
    public int length() { return list.size(); }
    public JSONObject getJSONObject(int i) throws Exception {
        return (JSONObject) list.get(i);
    }
    public String optString(int i) {
        Object v = list.get(i); return v == null ? "" : String.valueOf(v);
    }
    public String toString() { return JsonParser.write(this); }
}
