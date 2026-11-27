package dev.vfyjxf.cloudlib.cloudtest;

import com.google.errorprone.CompilationTestHelper;
import org.junit.jupiter.api.Test;

class TestConditionalAssertionTest {

    private CompilationTestHelper helper() {
        return CompilationTestHelper.newInstance(TestConditionalAssertion.class, getClass());
    }

    @Test
    void reportsAnAssertionGuardedByIf() {
        helper().addSourceLines(
                "Test.java",
                "import static org.junit.jupiter.api.Assertions.assertEquals;",
                "class Test {",
                "  void guarded(boolean wide, int size) {",
                "    if (wide) {",
                "      // BUG: Diagnostic contains: 断言位于 if 块内",
                "      assertEquals(2, size);",
                "    }",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void reportsAnAssertionInAnIfInsideTry() {
        helper().addSourceLines(
                "Test.java",
                "import static org.junit.jupiter.api.Assertions.assertTrue;",
                "class Test {",
                "  void guarded(java.util.List<String> items) {",
                "    try {",
                "      if (!items.isEmpty()) {",
                "        // BUG: Diagnostic contains: 断言位于 if 块内",
                "        assertTrue(items.size() > 1);",
                "      }",
                "    } finally {",
                "      items.clear();",
                "    }",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void ignoresAPairedFilterInsideALoop() {
        // PlanDagSwimlaneAndLoopTest: for -> for -> for -> if (left.layer() < right.layer()) assertTrue(...)
        helper().addSourceLines(
                "Test.java",
                "import java.util.ArrayList;",
                "import java.util.List;",
                "import java.util.Map;",
                "import java.util.TreeMap;",
                "import static org.junit.jupiter.api.Assertions.assertTrue;",
                "class Test {",
                "  record Box(int lane, int layer, int x) {}",
                "  void laneNodesAdvance(List<Box> nodes) {",
                "    Map<Integer, List<Box>> byLane = new TreeMap<>();",
                "    for (Box node : nodes) {",
                "      byLane.computeIfAbsent(node.lane(), key -> new ArrayList<>()).add(node);",
                "    }",
                "    for (var entry : byLane.entrySet()) {",
                "      List<Box> lane = entry.getValue();",
                "      for (Box left : lane) {",
                "        for (Box right : lane) {",
                "          if (left.layer() < right.layer()) {",
                "            assertTrue(left.x() < right.x());",
                "          }",
                "        }",
                "      }",
                "    }",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void ignoresAnAssertionInALoopBody() {
        helper().addSourceLines(
                "Test.java",
                "import java.util.List;",
                "import static org.junit.jupiter.api.Assertions.assertEquals;",
                "class Test {",
                "  void each(List<String> values) {",
                "    for (String value : values) {",
                "      assertEquals(value, value.trim());",
                "    }",
                "  }",
                "}")
                .doTest();
    }
}
