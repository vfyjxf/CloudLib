package dev.vfyjxf.cloudlib.cloudtest;

import com.google.errorprone.CompilationTestHelper;
import org.junit.jupiter.api.Test;

class TestAssertsExceptionMessageTest {

    private CompilationTestHelper helper() {
        return CompilationTestHelper.newInstance(TestAssertsExceptionMessage.class, getClass());
    }

    @Test
    void reportsAssertedExceptionMessage() {
        helper().addSourceLines(
                "Test.java",
                "import static org.junit.jupiter.api.Assertions.assertEquals;",
                "class Test {",
                "  void failure(IllegalStateException failure) {",
                "    // BUG: Diagnostic contains: message",
                "    assertEquals(\"boom\", failure.getMessage());",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void reportsMessageInsideAssertTrue() {
        helper().addSourceLines(
                "Test.java",
                "import static org.junit.jupiter.api.Assertions.assertTrue;",
                "class Test {",
                "  void failure(RuntimeException failure) {",
                "    // BUG: Diagnostic contains: message",
                "    assertTrue(failure.getMessage().contains(\"boom\"));",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void ignoresAMessageReadOutsideAnAssertion() {
        helper().addSourceLines(
                "Test.java",
                "class Test {",
                "  String describe(RuntimeException failure) {",
                "    return failure.getMessage();",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void ignoresANonThrowableMessage() {
        helper().addSourceLines(
                "Test.java",
                "import static org.junit.jupiter.api.Assertions.assertEquals;",
                "class Test {",
                "  record Reply(String message) {",
                "    String getMessage() { return message; }",
                "  }",
                "  void reply(Reply reply) {",
                "    assertEquals(\"ok\", reply.getMessage());",
                "  }",
                "}")
                .doTest();
    }
}
