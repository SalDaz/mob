package local.lens.study;

import android.content.*;
import android.security.keystore.*;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.*;

final class Vault {
  private static SecretKey key() throws Exception {
    KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
    ks.load(null);
    String alias = "linza.device.v1";
    if (ks.containsAlias(alias)) return (SecretKey) ks.getKey(alias, null);
    KeyGenerator generator = KeyGenerator.getInstance("AES", "AndroidKeyStore");
    generator.init(
        new KeyGenParameterSpec.Builder(
                alias, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build());
    return generator.generateKey();
  }

  static SharedPreferences prefs(Context c) {
    return c.getSharedPreferences("local", 0);
  }

  static synchronized void put(Context c, String name, String value) throws Exception {
    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(Cipher.ENCRYPT_MODE, key());
    cipher.updateAAD(name.getBytes(StandardCharsets.UTF_8));
    byte[] data = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
    prefs(c)
        .edit()
        .putString(
            name, Base64.encodeToString(cipher.getIV(), 2) + "." + Base64.encodeToString(data, 2))
        .apply();
  }

  static synchronized String get(Context c, String name) {
    try {
      String[] blob = prefs(c).getString(name, "").split("\\.");
      if (blob.length != 2) return "";
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(blob[0], 2)));
      cipher.updateAAD(name.getBytes(StandardCharsets.UTF_8));
      return new String(cipher.doFinal(Base64.decode(blob[1], 2)), StandardCharsets.UTF_8);
    } catch (Exception e) {
      return "";
    }
  }

  static synchronized void forget(Context c, String name) {
    prefs(c).edit().remove(name).apply();
  }

  static synchronized void saveAnswer(Context c, String response) throws Exception {
    if (!prefs(c).getBoolean("history", false)) return;
    JSONObject entry = new JSONObject(response);
    String q = entry.optString("question");
    if (q.isEmpty()) return;
    String old = get(c, "answers");
    JSONArray items = new JSONArray().put(entry.put("time", System.currentTimeMillis()));
    if (!old.isEmpty()) {
      JSONArray rows = new JSONArray(old);
      for (int i = 0; i < rows.length() && items.length() < 60; i++) {
        JSONObject r = rows.getJSONObject(i);
        if (!r.optString("question").equals(q)) items.put(r);
      }
    }
    put(c, "answers", items.toString());
  }
}
