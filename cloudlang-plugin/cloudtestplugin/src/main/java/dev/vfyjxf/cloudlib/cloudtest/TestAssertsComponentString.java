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
 * An assertion on {@code Component.getString()} pins the rendered text of the installed language
 * table instead of the value the code decided.
 *
 * <p>The receiver is judged by its attributed type: only a receiver that is
 * {@code net.minecraft.network.chat.Component} (or a subtype) counts. A different {@code getString()}
 * on a value type, a JSON reader or a test helper is silent.
 */
@BugPattern(
        summary = "An assertion compares the resolved text of a Component instead of its key and arguments",
        severity = ERROR, suppressionAnnotations = {})
public final class TestAssertsComponentString extends TestBugChecker
        implements BugChecker.MethodInvocationTreeMatcher {

    @Override
    public Description matchMethodInvocation(MethodInvocationTree tree, VisitorState state) {
        if (!"getString".equals(TestCheckSupport.methodName(tree))) {
            return Description.NO_MATCH;
        }
        if (!(tree.getMethodSelect() instanceof MemberSelectTree select)) {
            return Description.NO_MATCH;
        }
        ExpressionTree receiver = select.getExpression();
        if (!TestCheckSupport.isSubtypeOf(ASTHelpers.getType(receiver), TestCheckSupport.COMPONENT, state)) {
            return Description.NO_MATCH;
        }
        if (TestCheckSupport.enclosingAssertion(state.getPath()) == null) {
            return Description.NO_MATCH;
        }
        if (exempted(TestCheckIds.ASSERTS_COMPONENT_STRING, state)) {
            return Description.NO_MATCH;
        }
        return violation(tree,
                "断言了 Component.getString() 的解析结果，语言表或格式化一变就假红，"
                        + "而 key 或参数错了它又看不出来。改为断言 TranslatableContents.key() 与 args()，"
                        + "或断言组件树的节点类型与内容。");
    }
}
