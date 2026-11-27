package dev.vfyjxf.cloudlib.cloudtest;

import static com.google.errorprone.BugPattern.SeverityLevel.ERROR;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;

/**
 * {@code assertEquals("...", thrown.getMessage())} pins prose that is written for humans and reworded
 * without notice, and it verifies neither the exception type nor the state it carries.
 *
 * <p>The receiver must resolve to {@code java.lang.Throwable} or a subtype; a {@code getMessage()} on
 * a protocol message, a JSON node or a test double is silent.
 */
@BugPattern(summary = "An assertion compares an exception message", severity = ERROR, suppressionAnnotations = {})
public final class TestAssertsExceptionMessage extends TestBugChecker
        implements BugChecker.MethodInvocationTreeMatcher {

    @Override
    public Description matchMethodInvocation(MethodInvocationTree tree, VisitorState state) {
        if (!"getMessage".equals(TestCheckSupport.methodName(tree))) {
            return Description.NO_MATCH;
        }
        if (!(tree.getMethodSelect() instanceof MemberSelectTree select)) {
            return Description.NO_MATCH;
        }
        ExpressionTree receiver = select.getExpression();
        if (!TestCheckSupport.isSubtypeOf(ASTHelpers.getType(receiver), "java.lang.Throwable", state)) {
            return Description.NO_MATCH;
        }
        if (TestCheckSupport.enclosingAssertion(state.getPath()) == null) {
            return Description.NO_MATCH;
        }
        if (exempted(TestCheckIds.ASSERTS_EXCEPTION_MESSAGE, state)) {
            return Description.NO_MATCH;
        }
        return violation(tree,
                "断言异常 message 的文本：文案随时会改，而故障类型与它携带的字段没被验证。"
                        + "改为断言异常类型，以及它携带的字段（错误码、位置、参数）。");
    }
}
