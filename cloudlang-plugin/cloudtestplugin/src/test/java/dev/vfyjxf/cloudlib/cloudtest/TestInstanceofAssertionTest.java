package dev.vfyjxf.cloudlib.cloudtest;

import com.google.errorprone.CompilationTestHelper;
import org.junit.jupiter.api.Test;

class TestInstanceofAssertionTest {

    private CompilationTestHelper helper() {
        return CompilationTestHelper.newInstance(TestInstanceofAssertion.class, getClass());
    }

    @Test
    void reportsInstanceofOfAFinalType() {
        helper().addSourceLines(
                "Test.java",
                "import static org.junit.jupiter.api.Assertions.assertTrue;",
                "class Test {",
                "  void kind(String value) {",
                "    // BUG: Diagnostic contains: 静态类型已经是 final",
                "    assertTrue(value instanceof String);",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void reportsInstanceofOfAnEnum() {
        helper().addSourceLines(
                "Test.java",
                "import static org.junit.jupiter.api.Assertions.assertTrue;",
                "class Test {",
                "  enum Mode { on, off }",
                "  void mode(Mode mode) {",
                "    // BUG: Diagnostic contains: 静态类型已经是 final",
                "    assertTrue(mode instanceof Mode);",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void ignoresAnInterfaceTypedInstanceof() {
        helper().addSourceLines(
                "Test.java",
                "import static org.junit.jupiter.api.Assertions.assertTrue;",
                "class Test {",
                "  interface Shape {}",
                "  void shape(Shape shape) {",
                "    assertTrue(shape instanceof Shape);",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void ignoresAnObjectTypedInstanceof() {
        helper().addSourceLines(
                "Test.java",
                "import static org.junit.jupiter.api.Assertions.assertTrue;",
                "class Test {",
                "  void any(Object value) {",
                "    assertTrue(value instanceof String);",
                "  }",
                "}")
                .doTest();
    }
}
