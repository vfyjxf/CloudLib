package dev.vfyjxf.cloudlib.cloudtest;

import com.google.errorprone.CompilationTestHelper;
import org.junit.jupiter.api.Test;

class TestAllowWeakTestMisuseTest {

    private CompilationTestHelper helper() {
        return CompilationTestHelper.newInstance(TestAllowWeakTestMisuse.class, getClass());
    }

    private static String words(int count) {
        StringBuilder reason = new StringBuilder();
        for (int word = 0; word < count; word++) {
            reason.append("because ");
        }
        return reason.toString().trim();
    }

    @Test
    void reportsAReasonWithTooFewWords() {
        helper().addSourceLines(
                "Test.java",
                "import dev.vfyjxf.cirrus.testutil.AllowWeakTest;",
                "class Test {",
                "  // BUG: Diagnostic contains: 实际 3 词 / 需要 20",
                "  @AllowWeakTest(reason = \"too short here\", rules = {\"TestAssertsToString\"})",
                "  void weak() {}",
                "}")
                .doTest();
    }

    @Test
    void reportsNonAsciiReason() {
        helper().addSourceLines(
                "Test.java",
                "import dev.vfyjxf.cirrus.testutil.AllowWeakTest;",
                "class Test {",
                "  // BUG: Diagnostic contains: 不可打印字符",
                "  @AllowWeakTest(reason = \"" + words(20) + " 中文\", rules = {\"TestAssertsToString\"})",
                "  void weak() {}",
                "}")
                .doTest();
    }

    @Test
    void reportsAMissingRulesList() {
        helper().addSourceLines(
                "Test.java",
                "import dev.vfyjxf.cirrus.testutil.AllowWeakTest;",
                "class Test {",
                "  // BUG: Diagnostic contains: rules 必须点名",
                "  @AllowWeakTest(reason = \"" + words(20) + "\")",
                "  void weak() {}",
                "}")
                .doTest();
    }

    @Test
    void reportsAnUnknownRuleId() {
        helper().addSourceLines(
                "Test.java",
                "import dev.vfyjxf.cirrus.testutil.AllowWeakTest;",
                "class Test {",
                "  // BUG: Diagnostic contains: 不是本检查集的 id",
                "  @AllowWeakTest(reason = \"" + words(20) + "\", rules = {\"TestGoneAway\"})",
                "  void weak() {}",
                "}")
                .doTest();
    }

    @Test
    void reportsSuppressWarningsThatNamesACheck() {
        helper().addSourceLines(
                "Test.java",
                "class Test {",
                "  // BUG: Diagnostic contains: 不是本检查集的出口",
                "  @SuppressWarnings(\"TestAssertsToString\")",
                "  void weak() {}",
                "}")
                .doTest();
    }

    @Test
    void acceptsAWellFormedExemption() {
        helper().addSourceLines(
                "Test.java",
                "import dev.vfyjxf.cirrus.testutil.AllowWeakTest;",
                "class Test {",
                "  @AllowWeakTest(reason = \"" + words(20) + "\", rules = {\"TestAssertsToString\"})",
                "  void weak() {}",
                "}")
                .doTest();
    }

    @Test
    void acceptsUnrelatedSuppressWarnings() {
        helper().addSourceLines(
                "Test.java",
                "class Test {",
                "  @SuppressWarnings(\"unchecked\")",
                "  void weak() {}",
                "}")
                .doTest();
    }
}
