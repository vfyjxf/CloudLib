package dev.vfyjxf.cloudlib.cloudtest;

import static com.google.errorprone.BugPattern.SeverityLevel.ERROR;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.matchers.Description;
import com.sun.source.tree.MethodInvocationTree;

/**
 * An assertion inside {@code if} runs on one branch only, so the test still passes when the branch
 * is not taken and a regression disappears silently.
 *
 * <p>The enclosing path decides: an assertion with an {@code if} above it and no loop in between is
 * reported. An assertion inside a loop body is a paired filter over a collection - {@code for}
 * walking a list and asserting the ordering of each pair - and is silent.
 */
@BugPattern(summary = "An assertion inside an if only runs on one branch", severity = ERROR, suppressionAnnotations = {})
public final class TestConditionalAssertion extends TestBugChecker
        implements BugChecker.MethodInvocationTreeMatcher {

    @Override
    public Description matchMethodInvocation(MethodInvocationTree tree, VisitorState state) {
        if (!TestCheckSupport.isFrameworkAssertion(tree)) {
            return Description.NO_MATCH;
        }
        if (!TestCheckSupport.isConditionallyExecuted(state.getPath())) {
            return Description.NO_MATCH;
        }
        if (exempted(TestCheckIds.CONDITIONAL_ASSERTION, state)) {
            return Description.NO_MATCH;
        }
        return violation(tree,
                "断言位于 if 块内，分支不走到时测试静默通过，回归也跟着消失。"
                        + "改为构造确定的输入，把取到的值先取出，再在块外断言它。");
    }
}
