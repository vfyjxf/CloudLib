package dev.vfyjxf.cloudlib.cloudtest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

class TestCheckIdsTest {

    @Test
    void publishedResourceMatchesTheEnum() throws IOException {
        try (InputStream stream = TestCheckIds.class.getResourceAsStream("/META-INF/cloudtestplugin/checks.txt")) {
            assertNotNull(stream);
            List<String> published = Arrays.stream(new String(stream.readAllBytes(), StandardCharsets.UTF_8)
                    .split("\\R"))
                    .map(String::trim)
                    .filter(line -> !line.isEmpty())
                    .toList();
            assertEquals(TestCheckIds.ALL, published);
        }
    }

    @Test
    void everyPublishedIdHasAServiceEntry() throws IOException {
        try (InputStream stream = TestCheckIds.class.getResourceAsStream(
                "/META-INF/services/com.google.errorprone.bugpatterns.BugChecker")) {
            assertNotNull(stream);
            List<String> providers = Arrays.stream(new String(stream.readAllBytes(), StandardCharsets.UTF_8)
                    .split("\\R"))
                    .map(String::trim)
                    .filter(line -> !line.isEmpty())
                    .toList();
            assertEquals(TestCheckIds.ALL.size(), providers.size());
            for (String id : TestCheckIds.ALL) {
                assertEquals(true, providers.contains("dev.vfyjxf.cloudlib.cloudtest." + id), id);
            }
        }
    }
}
