package com.farbod.mahsa.bridge;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

final class MahsaDecoder {
    private static final String KEY_SOURCE = "cnfhjkreewbnkis43hza65r4354756hgbfvdrsgfk";
    private static final String IV = "lvcas56410c97lpb";

    private MahsaDecoder() { }

    static List<ConfigItem> decodeResponse(byte[] responseBody) throws Exception {
        String text = new String(responseBody, StandardCharsets.UTF_8).trim();
        String plain = null;
        if (text.startsWith("{")) {
            plain = text;
        } else {
            byte[] encrypted = Base64.decode(text, Base64.DEFAULT);
            String digest = hex(MessageDigest.getInstance("MD5").digest(KEY_SOURCE.getBytes(StandardCharsets.UTF_8)));
            String key = digest.substring(0, 7) + digest.substring(10, 19);
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.DECRYPT_MODE,
                    new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "AES"),
                    new IvParameterSpec(IV.getBytes(StandardCharsets.UTF_8)));
            plain = new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8).trim();
        }

        JSONObject root = new JSONObject(plain);
        JSONArray configs = root.optJSONArray("configs");
        if (configs == null) {
            JSONObject data = root.optJSONObject("data");
            if (data != null) configs = data.optJSONArray("configs");
        }
        if (configs == null) throw new IllegalArgumentException("No configs array in response");
        ArrayList<ConfigItem> result = new ArrayList<>();
        for (int i = 0; i < configs.length(); i++) {
            JSONObject object = configs.optJSONObject(i);
            if (object == null) continue;
            String url = object.optString("url", "");
            if (url.isEmpty()) continue;
            result.add(new ConfigItem(url, object.optString("alias", "Config"), object.optString("hash", "")));
        }
        return result;
    }

    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) out.append(String.format(java.util.Locale.US, "%02x", value & 0xff));
        return out.toString();
    }
}
