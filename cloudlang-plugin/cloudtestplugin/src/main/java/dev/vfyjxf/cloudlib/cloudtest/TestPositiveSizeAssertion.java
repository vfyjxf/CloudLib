package dev.vfyjxf.cloudlib.cloudtest;

import static com.google.errorprone.BugPattern.SeverityLevel.ERROR;

import java.util.Set;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.Type;

/**
 * {@code assertTrue(list.size() > 0)} and {@code assertTrue(list.size() >= 1)} pass for any
 * non-empty collection, so a missing or duplicated element stays green. A bare
 * {@code assertFalse(list.isEmpty())} is not reported: it is the precondition form, not a size
 * judgement.
 *
 * <p>The receiver must resolve to an {@code Iterable}, {@code Map} or array type, which is what
 * keeps a numeric comparison such as {@code assertTrue(ratio >= MIN_RATIO)} out. A method that
 * already asserts the same variable with {@code assertEquals}, {@code assertIterableEquals},
 * {@code assertArrayEquals} or {@code assertLinesMatch} is not reported either: the exact-size
 * assertion carries the content.
 */
@BugPattern(summary = "A collection assertion only proves the collection is non-empty", severity = ERROR, suppressionAnnotations = {})
public final class TestPositiveSizeAssertion extends TestBugChecker
        implements BugChecker.MethodInvocationTreeMatcher {

    private static final Set<String> EXACT_SIZE_ASSERTIONS = Set.of(
            "assertEquals",
            "assertIterableEquals",
            "assertArrayEquals",
            "assertLinesMatch",
            "containsExactly",
            "hasSize");

    @Override
    public Description matchMethodInvocation(MethodInvocationTree tree, VisitorState state) {
        if (!"assertTrue".equals(TestCheckSupport.methodName(tree))) {
            return Description.NO_MATCH;
        }
        if (!TestCheckSupport.isJUnitAssertion(tree)) {
            return Description.NO_MATCH;
        }
        ExpressionTree condition = TestCheckSupport.booleanCondition(tree);
        if (condition == null) {
            return Description.NO_MATCH;
        }
        ExpressionTree collection = weakPositiveTarget(condition);
        if (collection == null) {
            return Description.NO_MATCH;
        }
        Type type = ASTHelpers.getType(collection);
        if (!TestCheckSupport.isIterableOrMap(type, state)) {
            return Description.NO_MATCH;
        }
        Symbol receiver = TestCheckSupport.rootSymbol(collection);
        MethodTree method = ASTHelpers.findEnclosingNode(state.getPath(), MethodTree.class);
        if (receiver != null && assertsSameVariable(method, receiver)) {
            return Description.NO_MATCH;
        }
        if (exempted(TestCheckIds.POSITIVE_SIZE_ASSERTION, state)) {
            return Description.NO_MATCH;
        }
        return violation(tree,
                "只把集合的 size 与 0/1 比较，元素缺失或重复都能通过。改为断言具体 size 或直接断言元素；"
                        + "assertTrue(list.size() > 0) 证明不了内容。");
    }

    /** The collection whose size the condition compares with zero or one, or {@code null}. */
    private static ExpressionTree weakPositiveTarget(ExpressionTree condition) {
        ExpressionTree stripped = TestCheckSupport.strip(condition);
        if (!(stripped instanceof BinaryTree binary)) {
            return null;
        }
        Tree.Kind kind = binary.getKind();
        if ((kind == Tree.Kind.GREATER_THAN || kind == Tree.Kind.GREATER_THAN_EQUAL)
                && isMinimumLiteral(binary.getRightOperand()) && isSizeExpression(binary.getLeftOperand())) {
            return receiverOf(TestCheckSupport.strip(binary.getLeftOperand()));
        }
        if ((kind == Tree.Kind.LESS_THAN || kind == Tree.Kind.LESS_THAN_EQUAL)
                && isMinimumLiteral(binary.getLeftOperand()) && isSizeExpression(binary.getRightOperand())) {
            return receiverOf(TestCheckSupport.strip(binary.getRightOperand()));
        }
        return null;
    }

    private static boolean isSizeExpression(ExpressionTree tree) {
        ExpressionTree stripped = TestCheckSupport.strip(tree);
        if (stripped instanceof MethodInvocationTree invocation) {
            return "size".equals(TestCheckSupport.methodName(invocation)) && invocation.getArguments().isEmpty();
        }
        return stripped instanceof MemberSelectTree select && "length".equals(select.getIdentifier().toString());
    }

    private static boolean isMinimumLiteral(ExpressionTree tree) {
        Integer value = ASTHelpers.constValue(TestCheckSupport.strip(tree), Integer.class);
        return value != null && (value == 0 || value == 1);
    }

    private static ExpressionTree receiverOf(ExpressionTree tree) {
        if (tree instanceof MethodInvocationTree invocation
                && invocation.getMethodSelect() instanceof MemberSelectTree select) {
            return select.getExpression();
        }
        return tree instanceof MemberSelectTree select ? select.getExpression() : null;
    }

    private static boolean assertsSameVariable(MethodTree method, Symbol receiver) {
        if (method == null || method.getBody() == null) {
            return false;
        }
        for (MethodInvocationTree invocation : TestCheckSupport.invocationsIn(method.getBody())) {
            if (!TestCheckSupport.isFrameworkAssertion(invocation)) {
                continue;
            }
            String name = TestCheckSupport.methodName(invocation);
            if (name == null || !EXACT_SIZE_ASSERTIONS.contains(name)) {
                continue;
            }
            for (ExpressionTree argument : invocation.getArguments()) {
                if (TestCheckSupport.treeContainsSymbol(argument, receiver)) {
                    return true;
                }
            }
        }
        return false;
    }
}
