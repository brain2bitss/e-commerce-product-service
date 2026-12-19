package com.example.product_service.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TextSanitizerTest {

    private final TextSanitizer sanitizer = new TextSanitizer();

    @Test
    void returnsNullWhenInputIsNull() {
        assertThat(sanitizer.sanitizePlainDescription(null)).isNull();
    }

    @Test
    void preservesPlainText() {
        assertThat(sanitizer.sanitizePlainDescription("Flagship smartphone 256GB"))
                .isEqualTo("Flagship smartphone 256GB");
    }

    @Test
    void stripsScriptAndHtmlTags() {
        String dirty = "<script>alert(1)</script><p>Safe <b>description</b></p><iframe src=\"x\"></iframe>";
        assertThat(sanitizer.sanitizePlainDescription(dirty))
                .isEqualTo("Safe description");
    }
}
