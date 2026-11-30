package com.example.mail.Config;
import com.goterl.lazysodium.LazySodiumJava;
import com.goterl.lazysodium.SodiumJava;
import com.goterl.lazysodium.interfaces.Box;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.charset.StandardCharsets;

@Configuration
public class SodiumConfig {

    @Bean
    public LazySodiumJava lazySodium() {
        return new LazySodiumJava(
                new SodiumJava(),
                StandardCharsets.UTF_8
        );
    }

    @Bean
    public Box.Native sealedBox(LazySodiumJava lazySodium) {
        return (Box.Native) lazySodium;
    }
}