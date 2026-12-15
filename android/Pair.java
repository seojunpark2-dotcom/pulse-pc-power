package kr.pulse.power;

import android.os.Bundle;

public class Pair extends Main {
    public void onCreate(Bundle saved) {
        super.onCreate(saved);
        String nonce = getIntent().getStringExtra("nonce");
        if (saved == null && nonce != null && nonce.matches("[0-9A-F]{64}")) {
            new Thread(() -> pair(nonce)).start();
        }
    }
}
