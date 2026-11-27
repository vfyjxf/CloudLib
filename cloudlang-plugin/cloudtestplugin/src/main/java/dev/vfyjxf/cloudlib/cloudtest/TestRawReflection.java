package dev.vfyjxf.cloudlib.cloudtest;

import static com.google.errorprone.BugPattern.SeverityLevel.ERROR;

import java.util.Set;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.matchers.Description;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.tools.javac.code.Symbol;

/**
 * A hand-rolled {@code getClass().getDeclaredField("x").setAccessible(true)} chain fails with a
 * NullPointerException at the assertion site and names neither the class nor the member.
 *
 * <p>The called method must resolve to {@code java.lang.Class}; a project-local {@code Class}
 * look-alike or a test double with the same method names is not reported.
 */
@BugPattern(summary = "Raw reflection instead of the shared Reflect helper", severity = ERROR, suppressionAnnotations = {})
public final class TestRawReflection extends TestBugChecker implements BugChecker.MethodInvocationTreeMatcher {

    private static final Set<String> RAW_LOOKUPS = Set.of(
            "getDeclaredField",
            "getDeclaredMethod",
            "getDeclaredConstructor");

    @Override
    public Description matchMethodInvocation(MethodInvocationTree tree, VisitorState state) {
        Symbol.MethodSymbol symbol = TestCheckSupport.methodSymbol(tree);
        if (symbol == null || !RAW_LOOKUPS.contains(symbol.getSimpleName().toString())) {
            return Description.NO_MATCH;
        }
        if (!"java.lang.Class".equals(TestCheckSupport.ownerName(symbol))) {
            return Description.NO_MATCH;
        }
        if (exempted(TestCheckIds.RAW_REFLECTION, state)) {
            return Description.NO_MATCH;
        }
        return violation(tree,
                "裸反射查找在断言处才以 NPE 暴露，且不带类名与成员名。"
                        + "改用 dev.vfyjxf.cirrus.testutil.Reflect，查找失败会报出类、成员与可用成员。");
    }
}
