package dev.vfyjxf.cloudlib.cloudtest;

import com.google.errorprone.CompilationTestHelper;
import org.junit.jupiter.api.Test;

class TestNoEffectiveAssertionTest {

    private CompilationTestHelper helper() {
        return CompilationTestHelper.newInstance(TestNoEffectiveAssertion.class, getClass());
    }

    @Test
    void reportsATestWithoutAnyAssertion() {
        helper().addSourceLines(
                "Test.java",
                "import org.junit.jupiter.api.Test;",
                "class Scratch {",
                "  static final class Service {",
                "    int compute() { return 2; }",
                "  }",
                "  @Test",
                "  // BUG: Diagnostic contains: 没有任何断言",
                "  void computes() {",
                "    new Service().compute();",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void reportsAParameterizedTestWithoutAnyAssertion() {
        helper().addSourceLines(
                "Test.java",
                "import org.junit.jupiter.params.ParameterizedTest;",
                "import org.junit.jupiter.params.provider.ValueSource;",
                "class Scratch {",
                "  @ParameterizedTest",
                "  @ValueSource(ints = {1, 2})",
                "  // BUG: Diagnostic contains: 没有任何断言",
                "  void each(int value) {",
                "    Integer.valueOf(value);",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void acceptsJUnitAndAssertjAndMockito() {
        helper().addSourceLines(
                "Test.java",
                "import org.junit.jupiter.api.Test;",
                "import static org.assertj.core.api.Assertions.assertThat;",
                "import static org.junit.jupiter.api.Assertions.assertEquals;",
                "import static org.mockito.Mockito.verify;",
                "class Scratch {",
                "  interface Service { void run(int value); }",
                "  @Test void junit(int value) { assertEquals(2, value); }",
                "  @Test void assertj(int value) { assertThat(value).isEqualTo(2); }",
                "  @Test void mockito(Service service) { verify(service).run(2); }",
                "}")
                .doTest();
    }

    @Test
    void acceptsAnAssertionInAHelperOfTheSameClass() {
        helper().addSourceLines(
                "Test.java",
                "import org.junit.jupiter.api.Test;",
                "import static org.junit.jupiter.api.Assertions.assertEquals;",
                "class Scratch {",
                "  @Test",
                "  void computes() {",
                "    check(2);",
                "  }",
                "  void check(int value) {",
                "    assertEquals(2, value);",
                "  }",
                "}")
                .doTest();
    }
}
