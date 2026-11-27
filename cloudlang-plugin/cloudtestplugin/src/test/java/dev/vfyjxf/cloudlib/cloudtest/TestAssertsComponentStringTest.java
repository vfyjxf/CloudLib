package dev.vfyjxf.cloudlib.cloudtest;

import com.google.errorprone.CompilationTestHelper;
import org.junit.jupiter.api.Test;

class TestAssertsComponentStringTest {

    private CompilationTestHelper helper() {
        return CompilationTestHelper.newInstance(TestAssertsComponentString.class, getClass());
    }

    @Test
    void reportsResolvedTextOfAComponent() {
        helper().addSourceLines(
                "Test.java",
                "import net.minecraft.network.chat.Component;",
                "import static org.junit.jupiter.api.Assertions.assertEquals;",
                "class Test {",
                "  void render(Component component) {",
                "    // BUG: Diagnostic contains: getString",
                "    assertEquals(\"hello\", component.getString());",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void reportsTranslatableComponentInsideAssertJ() {
        helper().addSourceLines(
                "Test.java",
                "import net.minecraft.network.chat.Component;",
                "import static org.assertj.core.api.Assertions.assertThat;",
                "class Test {",
                "  void render() {",
                "    // BUG: Diagnostic contains: getString",
                "    assertThat(Component.translatable(\"cirrus.quests\").getString()).isEqualTo(\"quests\");",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void ignoresGetStringOnAValueType() {
        helper().addSourceLines(
                "Test.java",
                "import static org.junit.jupiter.api.Assertions.assertEquals;",
                "public class Test {",
                "  static final class Hint {",
                "    String getString() { return \"from the test\"; }",
                "  }",
                "  void read(Hint hint) {",
                "    assertEquals(\"from the test\", hint.getString());",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void ignoresGetStringOutsideAssertions() {
        helper().addSourceLines(
                "Test.java",
                "import net.minecraft.network.chat.Component;",
                "public class Test {",
                "  String describe(Component component) {",
                "    return component.getString();",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void theExemptionSilencesTheCheck() {
        StringBuilder reason = new StringBuilder();
        for (int word = 0; word < 20; word++) {
            reason.append("because ");
        }
        helper().addSourceLines(
                "Test.java",
                "import net.minecraft.network.chat.Component;",
                "import dev.vfyjxf.cirrus.testutil.AllowWeakTest;",
                "import static org.junit.jupiter.api.Assertions.assertEquals;",
                "class Test {",
                "  @AllowWeakTest(reason = \"" + reason.toString().trim() + "\", rules = {\"TestAssertsComponentString\"})",
                "  void render(Component component) {",
                "    assertEquals(\"hello\", component.getString());",
                "  }",
                "}")
                .doTest();
    }
}
