package com.example.mail.service;
import com.goterl.lazysodium.interfaces.Box;
import com.goterl.lazysodium.utils.Key;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.Base64;

@Service
@RequiredArgsConstructor
public class ExternalEmailEncryptionService {

    private final Box.Native sealedBox;

    public String encrypt(
            byte[] plaintext,
            String recipientPublicKey
    ) {

        // Decode the recipient's Base64 public key
        byte[] publicKey = Key
                .fromBase64String(recipientPublicKey)
                .getAsBytes();

        // Validate X25519 public key size
        if (!Box.Checker.checkPublicKey(publicKey.length)) {
            throw new IllegalArgumentException(
                    "Invalid recipient public key"
            );
        }

        // Sealed box adds Box.SEALBYTES bytes
        byte[] ciphertext = new byte[
                plaintext.length + Box.SEALBYTES
                ];

        boolean success = sealedBox.cryptoBoxSeal(
                ciphertext,
                plaintext,
                plaintext.length,
                publicKey
        );

        if (!success) {
            throw new IllegalStateException(
                    "Email encryption failed"
            );
        }

        return Base64.getEncoder()
                .encodeToString(ciphertext);
    }
}