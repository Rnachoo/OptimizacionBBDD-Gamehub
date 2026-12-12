package com.inventory.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class SecurityConfigTest {

    private final SecurityConfig config = new SecurityConfig();

    @Test
    @DisplayName("Debe fallar si falta el secreto JWT")
    public void shouldRejectBlankSecret() {
        assertThatThrownBy(() -> config.jwtDecoder("  "))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET");
    }

    @Test
    @DisplayName("Debe fallar si el secreto JWT es demasiado corto")
    public void shouldRejectShortSecret() {
        assertThatThrownBy(() -> config.jwtDecoder("corto"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 caracteres");
    }

    @Test
    @DisplayName("Debe crear el decodificador con un secreto válido")
    public void shouldCreateDecoderWithValidSecret() {
        assertThat(config.jwtDecoder("ClaveSoloParaPruebasDeAlMenos32Caracteres")).isNotNull();
    }
}