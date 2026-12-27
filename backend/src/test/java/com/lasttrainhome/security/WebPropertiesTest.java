package com.lasttrainhome.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class WebPropertiesTest {

    @ParameterizedTest
    @ValueSource(strings = {"https://trains.example", "http://trains.example", "http://localhost.trains.example"})
    void aPublicAddressNeedsSecureCookies(String address) {
        assertThrows(IllegalArgumentException.class, () -> properties(address, false));
        assertDoesNotThrow(() -> properties(address, true));
    }

    @Test
    void localDevelopmentCanDoWithoutThem() {
        assertDoesNotThrow(() -> properties("http://localhost:5173", false));
    }

    private static WebProperties properties(String address, boolean secureCookies) {
        return new WebProperties(address, secureCookies, List.of(), 1, 1, 1, 1);
    }
}
