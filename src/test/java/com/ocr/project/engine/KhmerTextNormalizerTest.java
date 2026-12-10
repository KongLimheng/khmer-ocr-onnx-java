package com.ocr.project.engine;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class KhmerTextNormalizerTest {

    @Test
    void normalize_whenSplitVowelsPresent_shouldComposeToSingleVowel() {
        // ក + េ + ី -> កើ ; ក + េ + ា -> កោ
        assertThat(KhmerTextNormalizer.normalize("ក\u17C1\u17B8")).isEqualTo("ក\u17BE");
        assertThat(KhmerTextNormalizer.normalize("ក\u17C1\u17B6")).isEqualTo("ក\u17C4");
    }

    @Test
    void normalize_whenMarksOutOfOrder_shouldReorderCanonically() {
        // vowel + coeng + base -> base + coeng + vowel
        String input = "ស\u17B6\u17D2រ"; // ស + ា + ្ + រ
        assertThat(KhmerTextNormalizer.normalize(input)).isEqualTo("ស\u17D2រ\u17B6");
    }

    @Test
    void normalize_whenCoengDaPresent_shouldUnifyToCoengTa() {
        String input = "ក\u17D2\u178A"; // ក + ្ + ដ
        assertThat(KhmerTextNormalizer.normalize(input)).isEqualTo("ក\u17D2\u178F");
    }

    @Test
    void normalize_whenInvisibleAndFullwidthCharsPresent_shouldCleanAndCollapseSpaces() {
        String input = "Hello\u200B  Ｗｏｒｌｄ\uFEFF  ‘test’";
        assertThat(KhmerTextNormalizer.normalize(input)).isEqualTo("Hello World 'test'");
    }
}
