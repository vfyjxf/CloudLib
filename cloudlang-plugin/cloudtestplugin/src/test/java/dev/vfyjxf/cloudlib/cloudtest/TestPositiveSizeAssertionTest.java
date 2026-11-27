package dev.vfyjxf.cloudlib.cloudtest;

import com.google.errorprone.CompilationTestHelper;
import org.junit.jupiter.api.Test;

class TestPositiveSizeAssertionTest {

    private CompilationTestHelper helper() {
        return CompilationTestHelper.newInstance(TestPositiveSizeAssertion.class, getClass());
    }

    @Test
    void reportsSizeGreaterThanZero() {
        helper().addSourceLines(
                "Test.java",
                "import java.util.List;",
                "import static org.junit.jupiter.api.Assertions.assertTrue;",
                "class Test {",
                "  void empty(List<String> items) {",
                "    // BUG: Diagnostic contains: 只把集合的 size 与 0/1 比较",
                "    assertTrue(items.size() > 0);",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void ignoresAssertFalseIsEmpty() {
        // the precondition form: it says the fixture produced something, not how much
        helper().addSourceLines(
                "Test.java",
                "import java.util.Map;",
                "import static org.junit.jupiter.api.Assertions.assertFalse;",
                "class Test {",
                "  void empty(Map<String, String> items) {",
                "    assertFalse(items.isEmpty());",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void reportsArrayLengthGreaterOrEqualOne() {
        helper().addSourceLines(
                "Test.java",
                "import static org.junit.jupiter.api.Assertions.assertTrue;",
                "class Test {",
                "  void empty(String[] values) {",
                "    // BUG: Diagnostic contains: 只把集合的 size 与 0/1 比较",
                "    assertTrue(values.length >= 1);",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void ignoresANumberComparison() {
        // WorkbenchZenModeTest: assertTrue(stageRatio(...) >= ZEN_MIN_STAGE_AREA_RATIO)
        helper().addSourceLines(
                "Test.java",
                "import static org.junit.jupiter.api.Assertions.assertTrue;",
                "class Test {",
                "  static final double ZEN_MIN = 0.6;",
                "  static double stageRatio(int width, int height) { return 0.75; }",
                "  void zen(int width, int height) {",
                "    assertTrue(stageRatio(width, height) >= ZEN_MIN);",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void ignoresACollectionThatAlsoAssertsItsSize() {
        helper().addSourceLines(
                "Test.java",
                "import java.util.List;",
                "import static org.junit.jupiter.api.Assertions.assertEquals;",
                "import static org.junit.jupiter.api.Assertions.assertTrue;",
                "class Test {",
                "  void empty(List<String> items) {",
                "    assertTrue(items.size() > 0);",
                "    assertEquals(3, items.size());",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void ignoresANonCollectionEmptiness() {
        helper().addSourceLines(
                "Test.java",
                "import static org.junit.jupiter.api.Assertions.assertFalse;",
                "class Test {",
                "  void blank(String text) {",
                "    assertFalse(text.isEmpty());",
                "  }",
                "}")
                .doTest();
    }
}
