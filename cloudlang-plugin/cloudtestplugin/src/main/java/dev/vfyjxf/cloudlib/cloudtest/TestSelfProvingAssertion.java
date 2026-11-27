package dev.vfyjxf.cloudlib.cloudtest;

import static com.google.errorprone.BugPattern.SeverityLevel.ERROR;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.tools.javac.code.Symbol;

/**
 * {@code assertEquals("Storage snapshot changed", hint.summary().getString())} compares a literal the
 * test itself injected with a projection of the value carrying it, so it passes for any
 * implementation that copies the input through.
 *
 * <p>The expected side must be a compile-time constant. The actual side is traced through the method:
 * its receiver chain and the initialisers of the locals it reads are collected, and a hit is a
 * value the test constructed around that constant ({@code new ReTranslationHint(Component.literal("..."))}).
 * A value that came back from production without the test putting a literal into it has no such
 * construction and stays silent. Two identical expressions are the same defect and are reported too.
 */
@BugPattern(summary = "An assertion compares a value with something the test itself constructed",
        severity = ERROR, suppressionAnnotations = {})
public final class TestSelfProvingAssertion extends TestBugChecker
        implements BugChecker.MethodInvocationTreeMatcher {

    private static final int MAX_DEPTH = 3;

    /** Accessors that resolve a component or an entry into text; the echo only shows up through one. */
    private static final Set<String> RENDERING_CALLS = Set.of("getString", "string", "text");

    @Override
    public Description matchMethodInvocation(MethodInvocationTree tree, VisitorState state) {
        if (!"assertEquals".equals(TestCheckSupport.methodName(tree)) || !TestCheckSupport.isJUnitAssertion(tree)) {
            return Description.NO_MATCH;
        }
        ExpressionTree[] pair = TestCheckSupport.expectedAndActual(tree);
        if (pair == null) {
            return Description.NO_MATCH;
        }
        ExpressionTree expected = pair[0];
        ExpressionTree actual = pair[1];
        if (sameExpression(expected, actual, state)) {
            return exempted(TestCheckIds.SELF_PROVING_ASSERTION, state)
                    ? Description.NO_MATCH
                    : violation(tree, "assertEquals 的两个实参是同一表达式，断言恒为真，只是看起来有覆盖。"
                            + "改为用一个独立期望值与实际值比较。");
        }
        Object constant = ASTHelpers.constValue(TestCheckSupport.strip(expected));
        if (!(constant instanceof String)) {
            return Description.NO_MATCH;
        }
        if (!(TestCheckSupport.strip(actual) instanceof MethodInvocationTree rendered)
                || !RENDERING_CALLS.contains(TestCheckSupport.methodName(rendered))) {
            return Description.NO_MATCH;
        }
        MethodTree method = ASTHelpers.findEnclosingNode(state.getPath(), MethodTree.class);
        if (method == null) {
            return Description.NO_MATCH;
        }
        List<ExpressionTree> chain = new ArrayList<>();
        TestCheckSupport.collectReceiverChain(actual, method, MAX_DEPTH, chain);
        for (ExpressionTree candidate : chain) {
            if (TestCheckSupport.containsConstructedLiteral(candidate, constant)) {
                if (exempted(TestCheckIds.SELF_PROVING_ASSERTION, state)) {
                    return Description.NO_MATCH;
                }
                return violation(tree,
                        "断言值由同一方法里测试自己构造的字面量决定，实现只要把输入原样带出就能通过。"
                                + "改为断言代码从输入推导出的字段，或换一个不由测试写死的期望值。");
            }
        }
        return Description.NO_MATCH;
    }

    private static boolean sameExpression(ExpressionTree expected, ExpressionTree actual, VisitorState state) {
        ExpressionTree left = TestCheckSupport.strip(expected);
        ExpressionTree right = TestCheckSupport.strip(actual);
        if (isVariableRead(left) && isVariableRead(right)) {
            Symbol leftSymbol = ASTHelpers.getSymbol(left);
            return leftSymbol != null && leftSymbol.equals(ASTHelpers.getSymbol(right));
        }
        String leftSource = state.getSourceForNode(left);
        String rightSource = state.getSourceForNode(right);
        return leftSource != null && leftSource.equals(rightSource);
    }

    /** Only a field or local read carries a value identity; a call is a fresh result every time. */
    private static boolean isVariableRead(ExpressionTree tree) {
        return tree instanceof com.sun.source.tree.IdentifierTree
                || tree instanceof com.sun.source.tree.MemberSelectTree;
    }
}
