package dev.vfyjxf.cloudlib.cloudtest;

import com.google.errorprone.CompilationTestHelper;
import org.junit.jupiter.api.Test;

class TestRawReflectionTest {

    private CompilationTestHelper helper() {
        return CompilationTestHelper.newInstance(TestRawReflection.class, getClass());
    }

    @Test
    void reportsGetDeclaredFieldOnClass() {
        helper().addSourceLines(
                "Test.java",
                "class Test {",
                "  Object read() throws Exception {",
                "    // BUG: Diagnostic contains: 裸反射",
                "    return String.class.getDeclaredField(\"value\");",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void reportsGetDeclaredMethodOnClass() {
        helper().addSourceLines(
                "Test.java",
                "class Test {",
                "  Object read(Class<?> type) throws Exception {",
                "    // BUG: Diagnostic contains: 裸反射",
                "    return type.getDeclaredMethod(\"size\");",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void ignoresAFakeWithTheSameName() {
        helper().addSourceLines(
                "Test.java",
                "class Test {",
                "  static final class Registry {",
                "    Object getDeclaredField(String name) { return name; }",
                "  }",
                "  Object read(Registry registry) {",
                "    return registry.getDeclaredField(\"value\");",
                "  }",
                "}")
                .doTest();
    }

    @Test
    void ignoresOrdinaryFieldAccess() {
        helper().addSourceLines(
                "Test.java",
                "class Test {",
                "  static final class Holder {",
                "    final int size = 3;",
                "  }",
                "  int read(Holder holder) {",
                "    return holder.size;",
                "  }",
                "}")
                .doTest();
    }
}
