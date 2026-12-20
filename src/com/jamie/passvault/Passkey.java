package com.jamie.passvault;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

/** 通行密钥 WebAuthn 纯逻辑：ES256 创建、注册响应、登录签名。
 *  私钥只进整库加密的 Vault.Item；本类不落盘、不联网。 */
final class Passkey {
    private Passkey() {}

    static final String TYPE = "androidx.credentials.TYPE_PUBLIC_KEY_CREDENTIAL";
    static final String TYPE_ALT = "android.credentials.TYPE_PUBLIC_KEY_CREDENTIAL";
    static final String KEY_REQUEST_JSON =
            "androidx.credentials.BUNDLE_KEY_REQUEST_JSON";
    static final String KEY_CLIENT_DATA_HASH =
            "androidx.credentials.BUNDLE_KEY_CLIENT_DATA_HASH";
    static final String KEY_AUTH_RESPONSE_JSON =
            "androidx.credentials.BUNDLE_KEY_AUTHENTICATION_RESPONSE_JSON";
    static final String KEY_REG_RESPONSE_JSON =
            "androidx.credentials.BUNDLE_KEY_REGISTRATION_RESPONSE_JSON";
    static final String KEY_SUBTYPE =
            "androidx.credentials.BUNDLE_KEY_SUBTYPE";

    private static final SecureRandom RANDOM = new SecureRandom();

    static boolean isPublicKeyType(String type) {
        return TYPE.equals(type) || TYPE_ALT.equals(type);
    }

    static String b64url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(bytes);
    }

    static byte[] b64urlDecode(String value) {
        String v = value == null ? "" : value.trim()
                .replaceAll("=+$", "");
        int rem = v.length() % 4;
        if (rem == 1) throw new IllegalArgumentException("bad base64url");
        if (rem > 0) v += "====".substring(rem);
        return Base64.getUrlDecoder().decode(v);
    }

    static String normalizeCredentialId(String value) {
        try {
            return b64url(b64urlDecode(value));
        } catch (Exception e) {
            return value == null ? "" : value.trim().replaceAll("=+$", "");
        }
    }

    static JSONObject parseRequest(String requestJson) throws Exception {
        if (requestJson == null || requestJson.trim().isEmpty())
            throw new IllegalArgumentException("empty request");
        JSONObject root = new JSONObject(requestJson);
        if (root.optString("challenge").isEmpty())
            throw new IllegalArgumentException("missing challenge");
        b64urlDecode(root.optString("challenge"));
        return root;
    }

    static String rpId(JSONObject root, boolean create) {
        if (create) {
            JSONObject rp = root.optJSONObject("rp");
            return rp == null ? "" : rp.optString("id").trim().toLowerCase();
        }
        return root.optString("rpId").trim().toLowerCase();
    }

    static boolean validRpId(String rpId) {
        if ("localhost".equals(rpId)) return true;
        return rpId != null && rpId.length() >= 3
                && rpId.contains(".")
                && rpId.matches("[a-z0-9.-]+")
                && !rpId.startsWith(".") && !rpId.endsWith(".")
                && !rpId.contains("..");
    }

    static boolean originMatchesRp(String origin, String rpId) {
        if (origin == null || rpId == null) return false;
        try {
            java.net.URI uri = new java.net.URI(origin);
            if (!"https".equalsIgnoreCase(uri.getScheme())) return false;
            String host = uri.getHost();
            if (host == null) return false;
            host = host.toLowerCase();
            return host.equals(rpId) || host.endsWith("." + rpId);
        } catch (Exception e) {
            return false;
        }
    }

    static boolean credentialListed(JSONArray list, String credentialId) {
        if (list == null) return false;
        String wanted = normalizeCredentialId(credentialId);
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = null;
            try { o = list.getJSONObject(i); } catch (Exception e) { }
            if (o != null && wanted.equals(
                    normalizeCredentialId(o.optString("id"))))
                return true;
        }
        return false;
    }

    static boolean allowsCredential(JSONObject root, String credentialId) {
        JSONArray allow = root.optJSONArray("allowCredentials");
        return allow == null || allow.length() == 0
                || credentialListed(allow, credentialId);
    }

    private static void requireEs256(JSONObject root) {
        JSONArray params = root.optJSONArray("pubKeyCredParams");
        if (params == null || params.length() == 0) return;
        for (int i = 0; i < params.length(); i++) {
            JSONObject p = null;
            try { p = params.getJSONObject(i); } catch (Exception e) { }
            if (p != null && p.optInt("alg", 0) == -7
                    && "public-key".equals(p.optString("type", "public-key")))
                return;
        }
        throw new IllegalArgumentException("ES256 not offered");
    }

    static Vault.Item createItem(String requestJson) throws Exception {
        JSONObject root = parseRequest(requestJson);
        String rpId = rpId(root, true);
        if (!validRpId(rpId))
            throw new IllegalArgumentException("bad rpId");
        requireEs256(root);
        JSONObject user = root.optJSONObject("user");
        if (user == null || user.optString("id").isEmpty())
            throw new IllegalArgumentException("missing user");
        b64urlDecode(user.optString("id"));

        KeyPairGenerator gen = KeyPairGenerator.getInstance("EC");
        gen.initialize(new ECGenParameterSpec("secp256r1"), RANDOM);
        KeyPair pair = gen.generateKeyPair();
        byte[] credentialId = new byte[32];
        RANDOM.nextBytes(credentialId);

        Vault.Item item = new Vault.Item();
        item.type = "passkey";
        JSONObject rp = root.optJSONObject("rp");
        item.title = rp == null || rp.optString("name").trim().isEmpty()
                ? rpId : rp.optString("name").trim();
        item.user = user.optString("name");
        item.url = "https://" + rpId;
        item.passkeyCredentialId = b64url(credentialId);
        item.passkeyRpId = rpId;
        item.passkeyUserId = normalizeCredentialId(user.optString("id"));
        item.passkeyDisplayName = user.optString("displayName");
        item.passkeyPrivateKey = Base64.getEncoder()
                .encodeToString(pair.getPrivate().getEncoded());
        item.passkeyPublicKey = Base64.getEncoder()
                .encodeToString(rawPublicKey((ECPublicKey) pair.getPublic()));
        item.passkeyCounter = 0;
        item.passkeyAlgorithm = -7;
        item.passkeyBackupEligible = true;
        item.passkeyBackupState = false;
        return item;
    }

    static String registrationJson(Vault.Item item, String requestJson,
            String origin, byte[] clientDataHash,
            boolean userVerified) throws Exception {
        JSONObject root = parseRequest(requestJson);
        if (!item.passkeyRpId.equals(rpId(root, true)))
            throw new IllegalArgumentException("rpId mismatch");
        byte[] credentialId = b64urlDecode(item.passkeyCredentialId);
        byte[] cose = cosePublicKey(Base64.getDecoder()
                .decode(item.passkeyPublicKey));
        byte[] authData = authenticatorData(item, credentialId, cose,
                userVerified);
        JSONObject response = new JSONObject();
        response.put("clientDataJSON", clientDataJson("webauthn.create",
                root.optString("challenge"), origin, clientDataHash));
        response.put("attestationObject", b64url(attestationObject(authData)));
        response.put("authenticatorData", b64url(authData));
        response.put("publicKey", b64url(cose));
        response.put("publicKeyAlgorithm", -7);
        response.put("transports", new JSONArray().put("internal"));
        return credentialJson(item, response);
    }

    static String authenticationJson(Vault.Item item, String requestJson,
            String origin, byte[] clientDataHash,
            boolean userVerified) throws Exception {
        return authenticationJson(item, requestJson, origin,
                clientDataHash, userVerified, true);
    }

    /** counter 已先递增并落盘时用，避免签名后保存失败回滚。 */
    static String authenticationJsonAfterCounterPersisted(
            Vault.Item item, String requestJson, String origin,
            byte[] clientDataHash, boolean userVerified) throws Exception {
        return authenticationJson(item, requestJson, origin,
                clientDataHash, userVerified, false);
    }

    private static String authenticationJson(Vault.Item item,
            String requestJson, String origin, byte[] clientDataHash,
            boolean userVerified, boolean incrementCounter)
            throws Exception {
        JSONObject root = parseRequest(requestJson);
        String rpId = rpId(root, false);
        if (!rpId.isEmpty() && !item.passkeyRpId.equals(rpId))
            throw new IllegalArgumentException("rpId mismatch");
        if (!allowsCredential(root, item.passkeyCredentialId))
            throw new IllegalArgumentException("credential not allowed");
        if (incrementCounter) item.passkeyCounter++;
        byte[] authData = authenticatorData(item, null, null,
                userVerified);
        byte[] hash = clientDataHash != null && clientDataHash.length > 0
                ? clientDataHash
                : sha256(Base64.getUrlDecoder().decode(pad(
                        clientDataJson("webauthn.get",
                                root.optString("challenge"), origin, null))));
        ByteArrayOutputStream signed = new ByteArrayOutputStream();
        signed.write(authData);
        signed.write(hash);
        Signature sig = Signature.getInstance("SHA256withECDSA");
        sig.initSign(privateKey(item.passkeyPrivateKey));
        sig.update(signed.toByteArray());
        JSONObject response = new JSONObject();
        response.put("clientDataJSON", clientDataJson("webauthn.get",
                root.optString("challenge"), origin, clientDataHash));
        response.put("authenticatorData", b64url(authData));
        response.put("signature", b64url(sig.sign()));
        if (item.passkeyUserId == null || item.passkeyUserId.isEmpty())
            response.put("userHandle", JSONObject.NULL);
        else response.put("userHandle", item.passkeyUserId);
        return credentialJson(item, response);
    }

    private static String credentialJson(Vault.Item item,
            JSONObject response) throws Exception {
        JSONObject out = new JSONObject();
        out.put("id", item.passkeyCredentialId);
        out.put("rawId", item.passkeyCredentialId);
        out.put("type", "public-key");
        out.put("authenticatorAttachment", "platform");
        out.put("response", response);
        out.put("clientExtensionResults", new JSONObject());
        return out.toString();
    }

    private static String pad(String value) {
        String v = value.replaceAll("=+$", "");
        int rem = v.length() % 4;
        return rem == 0 ? v : v + "====".substring(rem);
    }

    private static String clientDataJson(String type, String challenge,
            String origin, byte[] clientDataHash) throws Exception {
        // 特权浏览器已给出 clientDataHash：响应里放占位，浏览器
        // 以真实 clientDataJSON 为准，避免本地拼的与哈希对不上。
        if (clientDataHash != null && clientDataHash.length > 0)
            return b64url("{}".getBytes(StandardCharsets.UTF_8));
        if (origin == null || origin.isEmpty())
            throw new IllegalArgumentException("missing origin");
        JSONObject o = new JSONObject();
        o.put("type", type);
        o.put("challenge", challenge);
        o.put("origin", origin);
        o.put("crossOrigin", false);
        return b64url(o.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] authenticatorData(Vault.Item item,
            byte[] credentialId, byte[] cose, boolean userVerified)
            throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(sha256(item.passkeyRpId.getBytes(StandardCharsets.UTF_8)));
        int flags = 0x01; // UP
        if (userVerified) flags |= 0x04; // UV
        if (item.passkeyBackupEligible) flags |= 0x08; // BE
        if (item.passkeyBackupEligible && item.passkeyBackupState)
            flags |= 0x10; // BS
        if (credentialId != null) flags |= 0x40; // AT
        out.write(flags);
        long counter = item.passkeyCounter;
        out.write((int) (counter >>> 24) & 0xff);
        out.write((int) (counter >>> 16) & 0xff);
        out.write((int) (counter >>> 8) & 0xff);
        out.write((int) counter & 0xff);
        if (credentialId != null) {
            out.write(new byte[16]); // fmt=none，AAGUID 置零
            out.write((credentialId.length >>> 8) & 0xff);
            out.write(credentialId.length & 0xff);
            out.write(credentialId);
            out.write(cose);
        }
        return out.toByteArray();
    }

    private static byte[] attestationObject(byte[] authData)
            throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        cborType(out, 5, 3);
        cborText(out, "fmt");
        cborText(out, "none");
        cborText(out, "attStmt");
        cborType(out, 5, 0);
        cborText(out, "authData");
        cborBytes(out, authData);
        return out.toByteArray();
    }

    static byte[] cosePublicKey(byte[] raw) throws Exception {
        if (raw == null || raw.length != 65 || raw[0] != 0x04)
            throw new IllegalArgumentException("bad P-256 public key");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        cborType(out, 5, 5);
        cborInt(out, 1); cborInt(out, 2);
        cborInt(out, 3); cborInt(out, -7);
        cborInt(out, -1); cborInt(out, 1);
        cborInt(out, -2); cborBytes(out, slice(raw, 1, 32));
        cborInt(out, -3); cborBytes(out, slice(raw, 33, 32));
        return out.toByteArray();
    }

    private static byte[] rawPublicKey(ECPublicKey key) {
        byte[] out = new byte[65];
        out[0] = 0x04;
        System.arraycopy(fixed(key.getW().getAffineX(), 32), 0, out, 1, 32);
        System.arraycopy(fixed(key.getW().getAffineY(), 32), 0, out, 33, 32);
        return out;
    }

    private static byte[] fixed(BigInteger value, int length) {
        byte[] raw = value.toByteArray();
        byte[] out = new byte[length];
        int copy = Math.min(raw.length, length);
        System.arraycopy(raw, raw.length - copy, out, length - copy, copy);
        return out;
    }

    private static PrivateKey privateKey(String encoded) throws Exception {
        return KeyFactory.getInstance("EC").generatePrivate(
                new PKCS8EncodedKeySpec(Base64.getDecoder().decode(encoded)));
    }

    private static byte[] sha256(byte[] data) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(data);
    }

    private static byte[] slice(byte[] data, int offset, int length) {
        byte[] out = new byte[length];
        System.arraycopy(data, offset, out, 0, length);
        return out;
    }

    private static void cborText(ByteArrayOutputStream out, String value)
            throws Exception {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        cborType(out, 3, bytes.length);
        out.write(bytes);
    }

    private static void cborBytes(ByteArrayOutputStream out, byte[] bytes)
            throws Exception {
        cborType(out, 2, bytes.length);
        out.write(bytes);
    }

    private static void cborInt(ByteArrayOutputStream out, int value)
            throws Exception {
        if (value >= 0) cborType(out, 0, value);
        else cborType(out, 1, -1 - value);
    }

    private static void cborType(ByteArrayOutputStream out, int major,
            int value) throws Exception {
        int prefix = major << 5;
        if (value < 24) {
            out.write(prefix | value);
        } else if (value < 256) {
            out.write(prefix | 24);
            out.write(value);
        } else if (value < 65536) {
            out.write(prefix | 25);
            out.write((value >>> 8) & 0xff);
            out.write(value & 0xff);
        } else {
            out.write(prefix | 26);
            out.write((value >>> 24) & 0xff);
            out.write((value >>> 16) & 0xff);
            out.write((value >>> 8) & 0xff);
            out.write(value & 0xff);
        }
    }
}
