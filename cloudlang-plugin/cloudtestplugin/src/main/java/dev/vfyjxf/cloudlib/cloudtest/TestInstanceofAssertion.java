package dev.vfyjxf.cloudlib.cloudtest;

import static com.google.errorprone.BugPattern.SeverityLevel.ERROR;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.matchers.Description;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MethodInvocationTree;

/**
 * {@code assertTrue(value instanceof FinalClass)} cannot fail: javac already knows the static type
 * is that final type, so the check restates the declaration instead of testing behaviour.
 *
 * <p>The left-hand static type is read from the attributed tree. A left-hand side whose static type
 * is an interface or a non-final class is a real polymorphic dispatch, and stays silent.
 */
@BugPattern(summary = "An instanceof assertion restates the static type instead of testing behaviour",
        severity = ERROR, suppressionAnnotations = {})
public final class TestInstanceofAssertion extends TestBugChecker
        implements BugChecker.MethodInvocationTreeMatcher {

    @Override
    public Description matchMethodInvocation(MethodInvocationTree tree, VisitorState state) {
        if (!"assertTrue".equals(TestCheckSupport.methodName(tree)) || !TestCheckSupport.isJUnitAssertion(tree)) {
            return Description.NO_MATCH;
        }
        ExpressionTree condition = TestCheckSupport.booleanCondition(tree);
        if (condition == null || !TestCheckSupport.isDeterminedInstanceof(condition)) {
            return Description.NO_MATCH;
        }
        if (exempted(TestCheckIds.INSTANCEOF_ASSERTION, state)) {
            return Description.NO_MATCH;
        }
        return violation(tree,
                "instanceof 的左侧静态类型已经是 final，它总为真，测不到对象内容。"
                        + "改为断言对象内容，或调用当初判类型的那个方法。");
    }
}
