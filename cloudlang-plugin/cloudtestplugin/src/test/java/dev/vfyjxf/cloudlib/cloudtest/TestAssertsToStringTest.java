package dev.vfyjxf.cloudlib.cloudtest;

import com.google.errorprone.CompilationTestHelper;
import org.junit.jupiter.api.Test;

class TestAssertsToStringTest {

    private CompilationTestHelper helper() {
        return CompilationTestHelper.newInstance(TestAssertsToString.class, getClass());
    }

    @Test
    void reportsCollectionToString() {
        helper().addSourceLines(
                "Test.java",
                "import java.util.List;",
                "import static org.junit.jupiter.api.Assertions.assertEquals;",
                "class Test {",
                "  void render(List<String> values) {",
                "    // BUG: Diagnostic contains: toString",
                "    assertEquals(\"[a, b]\", values.toString());",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void reportsRecordToString() {
        helper().addSourceLines(
                "Test.java",
                "import static org.junit.jupiter.api.Assertions.assertEquals;",
                "class Test {",
                "  record Point(int x, int y) {}",
                "  void render() {",
                "    // BUG: Diagnostic contains: toString",
                "    assertEquals(\"Point[x=1, y=2]\", new Point(1, 2).toString());",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void ignoresADomainTypeWithAStableTextForm() {
        // RecipeClassifierTest: assertTrue(specs.stream().anyMatch(rule -> rule.id().toString().equals("cirrus:quests")))
        helper().addSourceLines(
                "Test.java",
                "import net.minecraft.resources.ResourceLocation;",
                "import static org.junit.jupiter.api.Assertions.assertTrue;",
                "class Test {",
                "  record RuleSpec(ResourceLocation id) {}",
                "  void builtin(RuleSpec rule) {",
                "    assertTrue(rule.id().toString().equals(\"cirrus:quests\"));",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void ignoresEnumToString() {
        helper().addSourceLines(
                "Test.java",
                "import static org.junit.jupiter.api.Assertions.assertEquals;",
                "class Test {",
                "  enum Mode { on, off }",
                "  void mode(Mode mode) {",
                "    assertEquals(\"on\", mode.toString());",
                "  }",
                "}")
                .doTest();
    }
}
