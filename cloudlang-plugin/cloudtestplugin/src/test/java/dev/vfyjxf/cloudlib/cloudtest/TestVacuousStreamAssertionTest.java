package dev.vfyjxf.cloudlib.cloudtest;

import com.google.errorprone.CompilationTestHelper;
import org.junit.jupiter.api.Test;

class TestVacuousStreamAssertionTest {

    private CompilationTestHelper helper() {
        return CompilationTestHelper.newInstance(TestVacuousStreamAssertion.class, getClass());
    }

    @Test
    void reportsAllMatchWithoutAGuard() {
        helper().addSourceLines(
                "Test.java",
                "import java.util.List;",
                "import static org.junit.jupiter.api.Assertions.assertTrue;",
                "class Test {",
                "  void prefixes(List<String> items) {",
                "    // BUG: Diagnostic contains: 空流恒为真",
                "    assertTrue(items.stream().allMatch(item -> item.startsWith(\"res:\")));",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void reportsNoneMatchWithoutAGuard() {
        helper().addSourceLines(
                "Test.java",
                "import java.util.List;",
                "import static org.junit.jupiter.api.Assertions.assertTrue;",
                "class Test {",
                "  void prefixes(List<String> items) {",
                "    // BUG: Diagnostic contains: 空流恒为真",
                "    assertTrue(items.stream().noneMatch(item -> item.startsWith(\"res:\")));",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void ignoresAStreamWithFilter() {
        helper().addSourceLines(
                "Test.java",
                "import java.util.List;",
                "import static org.junit.jupiter.api.Assertions.assertTrue;",
                "class Test {",
                "  void prefixes(List<String> items) {",
                "    assertTrue(items.stream().filter(item -> item.length() > 1)",
                "        .allMatch(item -> item.startsWith(\"res:\")));",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void ignoresAStreamAfterAnEarlyReturnGuard() {
        helper().addSourceLines(
                "Test.java",
                "import java.util.List;",
                "import static org.junit.jupiter.api.Assertions.assertTrue;",
                "class Test {",
                "  void prefixes(List<String> items) {",
                "    if (items.isEmpty()) {",
                "      return;",
                "    }",
                "    assertTrue(items.stream().allMatch(item -> item.startsWith(\"res:\")));",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void ignoresAStreamAfterAnAssertedNonEmptyGuard() {
        helper().addSourceLines(
                "Test.java",
                "import java.util.List;",
                "import static org.junit.jupiter.api.Assertions.assertFalse;",
                "import static org.junit.jupiter.api.Assertions.assertTrue;",
                "class Test {",
                "  void prefixes(List<String> items) {",
                "    assertFalse(items.isEmpty());",
                "    assertTrue(items.stream().allMatch(item -> item.startsWith(\"res:\")));",
                "  }",
                "}")
                .doTest();
    }
}
