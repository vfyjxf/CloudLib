package dev.vfyjxf.cloudlib.cloudtest;

import com.google.errorprone.CompilationTestHelper;
import org.junit.jupiter.api.Test;

class TestSelfProvingAssertionTest {

    private CompilationTestHelper helper() {
        return CompilationTestHelper.newInstance(TestSelfProvingAssertion.class, getClass());
    }

    @Test
    void reportsAValueProjectedFromATestConstructedLiteral() {
        helper().addSourceLines(
                "Test.java",
                "import net.minecraft.network.chat.Component;",
                "import static org.junit.jupiter.api.Assertions.assertEquals;",
                "class Test {",
                "  static final class Hint {",
                "    private final Component summary;",
                "    Hint(Component summary) { this.summary = summary; }",
                "    Component summary() { return summary; }",
                "  }",
                "  void retranslate() {",
                "    Hint hint = new Hint(Component.literal(\"Storage snapshot changed\"));",
                "    // BUG: Diagnostic contains: 测试自己构造的字面量",
                "    assertEquals(\"Storage snapshot changed\", hint.summary().getString());",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void reportsTwoIdenticalArguments() {
        helper().addSourceLines(
                "Test.java",
                "import static org.junit.jupiter.api.Assertions.assertEquals;",
                "class Test {",
                "  void selfSafe(int size) {",
                "    // BUG: Diagnostic contains: 同一表达式",
                "    assertEquals(size, size);",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void ignoresAValueThatCameBackFromProduction() {
        helper().addSourceLines(
                "Test.java",
                "import net.minecraft.network.chat.Component;",
                "import static org.junit.jupiter.api.Assertions.assertEquals;",
                "class Test {",
                "  static final class Hint {",
                "    private final Component summary;",
                "    Hint(Component summary) { this.summary = summary; }",
                "    Component summary() { return summary; }",
                "  }",
                "  static final class Runtime {",
                "    Hint request() { return new Hint(Component.literal(\"whatever\")); }",
                "  }",
                "  void retranslate(Runtime runtime) {",
                "    Hint hint = runtime.request();",
                "    assertEquals(\"Storage snapshot changed\", hint.summary().getString());",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void ignoresAnExpectedValueFromALocalVariable() {
        helper().addSourceLines(
                "Test.java",
                "import static org.junit.jupiter.api.Assertions.assertEquals;",
                "class Test {",
                "  static final class Service {",
                "    String name() { return \"cirrus\"; }",
                "  }",
                "  void name(Service service) {",
                "    String expected = \"cirrus\";",
                "    assertEquals(expected, service.name());",
                "  }",
                "}")
                .doTest();
    }
}
