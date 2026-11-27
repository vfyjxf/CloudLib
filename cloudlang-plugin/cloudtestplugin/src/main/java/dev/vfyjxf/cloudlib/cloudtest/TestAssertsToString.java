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
 * {@code assertEquals("[a, b]", list.toString())} pins the collection's formatting and each element's
 * {@code toString}, and a substring check on it can match something that is not an element at all.
 *
 * <p>Only a receiver whose attributed type is a collection, a map, an array or a record is reported.
 * A value type with a stable textual form - {@code ResourceLocation}, {@code Identifier}, an enum
 * constant, a UUID - is what toString is for, and stays silent.
 */
@BugPattern(summary = "An assertion compares the toString of a data structure", severity = ERROR, suppressionAnnotations = {})
public final class TestAssertsToString extends TestBugChecker
        implements BugChecker.MethodInvocationTreeMatcher {

    @Override
    public Description matchMethodInvocation(MethodInvocationTree tree, VisitorState state) {
        if (!"toString".equals(TestCheckSupport.methodName(tree))) {
            return Description.NO_MATCH;
        }
        if (!(tree.getMethodSelect() instanceof MemberSelectTree select)) {
            return Description.NO_MATCH;
        }
        ExpressionTree receiver = select.getExpression();
        if (!TestCheckSupport.isDataCarrier(ASTHelpers.getType(receiver), state)) {
            return Description.NO_MATCH;
        }
        if (TestCheckSupport.enclosingAssertion(state.getPath()) == null) {
            return Description.NO_MATCH;
        }
        if (exempted(TestCheckIds.ASSERTS_TO_STRING, state)) {
            return Description.NO_MATCH;
        }
        return violation(tree,
                "断言的是集合/数组/Map/record 的 toString：元素格式一变就红，元素错了却可能不变。"
                        + "改为逐个断言元素，或 assertIterableEquals / 对 record 断言其组件。");
    }
}
