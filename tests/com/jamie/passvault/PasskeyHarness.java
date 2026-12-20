package com.jamie.passvault;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.util.Base64;

public final class PasskeyHarness {
    static int pass, fail;
    static void ck(String name, boolean ok) {
        if (ok) pass++; else { fail++; System.out.println("FAIL " + name); }
    }

    public static void main(String[] args) throws Exception {
        String challenge = Passkey.b64url("0123456789abcdef0123456789abcdef"
                .getBytes(StandardCharsets.UTF_8));
        String userId = Passkey.b64url("user-1".getBytes(StandardCharsets.UTF_8));
        String create = new JSONObject()
                .put("challenge", challenge)
                .put("rp", new JSONObject().put("id", "example.com")
                        .put("name", "Example"))
                .put("user", new JSONObject().put("id", userId)
                        .put("name", "jamie@example.com")
                        .put("displayName", "Jamie"))
                .put("pubKeyCredParams", new JSONArray()
                        .put(new JSONObject().put("type", "public-key")
                                .put("alg", -7)))
                .toString();
        Vault.Item item = Passkey.createItem(create);
        ck("create identity", "passkey".equals(item.type)
                && "example.com".equals(item.passkeyRpId)
                && "jamie@example.com".equals(item.user)
                && !item.passkeyPrivateKey.isEmpty());
        JSONObject reg = new JSONObject(Passkey.registrationJson(item,
                create, "https://example.com", null, true));
        JSONObject regResp = reg.optJSONObject("response");
        byte[] authData = Passkey.b64urlDecode(
                regResp.optString("authenticatorData"));
        ck("registration authData", authData.length > 37
                && (authData[32] & 0x45) == 0x45
                && regResp.optInt("publicKeyAlgorithm", 0) == -7);
        ck("attestation none bytes", Passkey.b64urlDecode(
                regResp.optString("attestationObject")).length > authData.length);

        byte[] clientHash = java.security.MessageDigest.getInstance("SHA-256")
                .digest("client".getBytes(StandardCharsets.UTF_8));
        String get = new JSONObject().put("challenge", challenge)
                .put("rpId", "example.com")
                .put("allowCredentials", new JSONArray().put(
                        new JSONObject().put("type", "public-key")
                                .put("id", item.passkeyCredentialId)))
                .toString();
        JSONObject assertion = new JSONObject(Passkey.authenticationJson(
                item, get, "https://login.example.com", clientHash, true));
        JSONObject resp = assertion.optJSONObject("response");
        byte[] assertionAuth = Passkey.b64urlDecode(
                resp.optString("authenticatorData"));
        ck("counter increments", item.passkeyCounter == 1
                && assertionAuth[36] == 1);
        byte[] raw = Base64.getDecoder().decode(item.passkeyPublicKey);
        ECGenParameterSpec spec = new ECGenParameterSpec("secp256r1");
        java.security.AlgorithmParameters params =
                java.security.AlgorithmParameters.getInstance("EC");
        params.init(spec);
        ECParameterSpec ecSpec = params.getParameterSpec(ECParameterSpec.class);
        java.math.BigInteger x = new java.math.BigInteger(1,
                java.util.Arrays.copyOfRange(raw, 1, 33));
        java.math.BigInteger y = new java.math.BigInteger(1,
                java.util.Arrays.copyOfRange(raw, 33, 65));
        java.security.PublicKey pub = KeyFactory.getInstance("EC")
                .generatePublic(new ECPublicKeySpec(new ECPoint(x, y), ecSpec));
        Signature verify = Signature.getInstance("SHA256withECDSA");
        verify.initVerify(pub);
        verify.update(assertionAuth);
        verify.update(clientHash);
        ck("assertion signature verifies", verify.verify(
                Passkey.b64urlDecode(resp.optString("signature"))));
        ck("origin suffix", Passkey.originMatchesRp(
                "https://login.example.com", "example.com")
                && !Passkey.originMatchesRp(
                        "https://example.com.evil.test", "example.com"));
        ck("allow list", Passkey.allowsCredential(
                new JSONObject(get), item.passkeyCredentialId));
        boolean rejected = false;
        try {
            Passkey.authenticationJson(item,
                    new JSONObject().put("challenge", challenge)
                            .put("rpId", "other.example").toString(),
                    "https://other.example", clientHash, true);
        } catch (Exception e) { rejected = true; }
        ck("rp mismatch rejected", rejected && item.passkeyCounter == 1);
        System.out.println("PasskeyHarness " + pass + "/" + (pass + fail));
        if (fail > 0) System.exit(1);
    }
}
