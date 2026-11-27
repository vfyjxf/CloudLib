package dev.vfyjxf.cloudlib.cloudtest;

import static com.google.errorprone.BugPattern.SeverityLevel.ERROR;

import java.util.ArrayList;
import java.util.List;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IfTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import com.sun.tools.javac.code.Symbol;

/**
 * {@code assertTrue(query(">zen").stream().allMatch(p))} is true for an empty stream: if the query
 * stopped returning anything, the assertion reports success.
 *
 * <p>The stream chain decides. {@code filter(...)} is a guard - the caller already restricted the
 * stream - and a non-empty guard on the same value ({@code assertFalse(list.isEmpty())},
 * {@code assertTrue(list.size() > 0)}, {@code assertTrue(list.isNotEmpty())}, an early
 * {@code return} on {@code isEmpty()}) is a guard as well. Without either, the assertion is vacuous.
 */
@BugPattern(summary = "allMatch/noneMatch over a stream that may be empty is vacuously true",
        severity = ERROR, suppressionAnnotations = {})
public final class TestVacuousStreamAssertion extends TestBugChecker
        implements BugChecker.MethodInvocationTreeMatcher {

    @Override
    public Description matchMethodInvocation(MethodInvocationTree tree, VisitorState state) {
        String name = TestCheckSupport.methodName(tree);
        if (!"allMatch".equals(name) && !"noneMatch".equals(name)) {
            return Description.NO_MATCH;
        }
        if (!(tree.getMethodSelect() instanceof MemberSelectTree select)) {
            return Description.NO_MATCH;
        }
        ExpressionTree receiver = select.getExpression();
        List<String> chain = chainNames(receiver);
        if (!chain.contains("stream") && !chain.contains("parallelStream")) {
            return Description.NO_MATCH;
        }
        if (chain.contains("filter")) {
            return Description.NO_MATCH;
        }
        if (TestCheckSupport.enclosingAssertion(state.getPath()) == null) {
            return Description.NO_MATCH;
        }
        MethodTree method = ASTHelpers.findEnclosingNode(state.getPath(), MethodTree.class);
        Symbol source = sourceSymbol(receiver);
        if (source != null && hasNonEmptyGuard(method, source, state)) {
            return Description.NO_MATCH;
        }
        if (exempted(TestCheckIds.VACUOUS_STREAM_ASSERTION, state)) {
            return Description.NO_MATCH;
        }
        return violation(tree,
                "对可能为空的流调用 " + name + "，空流恒为真，查询不再返回数据时断言照样通过。"
                        + "先断言流非空（或 filter 之后取 toList 断言内容），再判断元素；"
                        + "如果只是想过滤，把断言放进非空守卫之后。");
    }

    private static List<String> chainNames(ExpressionTree receiver) {
        List<String> names = new ArrayList<>();
        ExpressionTree current = TestCheckSupport.strip(receiver);
        while (current instanceof MethodInvocationTree invocation) {
            names.add(String.valueOf(TestCheckSupport.methodName(invocation)));
            if (!(invocation.getMethodSelect() instanceof MemberSelectTree select)) {
                break;
            }
            current = TestCheckSupport.strip(select.getExpression());
        }
        return names;
    }

    private static ExpressionTree streamSource(ExpressionTree receiver) {
        ExpressionTree current = TestCheckSupport.strip(receiver);
        while (current instanceof MethodInvocationTree invocation
                && invocation.getMethodSelect() instanceof MemberSelectTree select) {
            current = TestCheckSupport.strip(select.getExpression());
        }
        while (current instanceof MemberSelectTree select) {
            current = TestCheckSupport.strip(select.getExpression());
        }
        return current;
    }

    /** The value the stream is derived from, looking through a chained factory such as assertThat(x). */
    private static Symbol sourceSymbol(ExpressionTree receiver) {
        ExpressionTree source = streamSource(receiver);
        Symbol symbol = TestCheckSupport.rootSymbol(source);
        if (symbol != null) {
            return symbol;
        }
        if (source instanceof MethodInvocationTree invocation && invocation.getArguments().size() == 1) {
            return TestCheckSupport.rootSymbol(invocation.getArguments().get(0));
        }
        return null;
    }

    private static boolean hasNonEmptyGuard(MethodTree method, Symbol source, VisitorState state) {
        if (method == null || method.getBody() == null) {
            return false;
        }
        TreePath methodPath = TreePath.getPath(state.getPath().getCompilationUnit(), method);
        if (methodPath == null) {
            return false;
        }
        boolean[] guarded = {false};
        new TreePathScanner<Void, Void>() {
            @Override
            public Void visitMethodInvocation(MethodInvocationTree node, Void unused) {
                if (guarded[0]) {
                    return null;
                }
                String name = TestCheckSupport.methodName(node);
                if (name != null && ("isEmpty".equals(name) || "isNotEmpty".equals(name) || "size".equals(name))
                        && node.getMethodSelect() instanceof MemberSelectTree select) {
                    ExpressionTree receiver = select.getExpression();
                    boolean sameValue = source.equals(TestCheckSupport.rootSymbol(receiver))
                            || (receiver instanceof MethodInvocationTree chained
                                    && chained.getArguments().size() == 1
                                    && source.equals(TestCheckSupport.rootSymbol(chained.getArguments().get(0))));
                    if (sameValue) {
                        if ("isNotEmpty".equals(name) || "size".equals(name)) {
                            guarded[0] = true;
                            return null;
                        }
                        Tree parent = getCurrentPath().getParentPath() == null
                                ? null
                                : getCurrentPath().getParentPath().getLeaf();
                        if (parent instanceof UnaryTree unary && unary.getKind() == Tree.Kind.LOGICAL_COMPLEMENT) {
                            guarded[0] = true;
                        } else if (parent instanceof ParenthesizedTree
                                && getCurrentPath().getParentPath().getParentPath() != null) {
                            Tree grandparent = getCurrentPath().getParentPath().getParentPath().getLeaf();
                            guarded[0] = isNonEmptyGuardContext(grandparent);
                        } else {
                            guarded[0] = isNonEmptyGuardContext(parent);
                        }
                    }
                }
                return super.visitMethodInvocation(node, unused);
            }
        }.scan(methodPath, null);
        return guarded[0];
    }

    private static boolean isNonEmptyGuardContext(Tree tree) {
        if (tree instanceof IfTree) {
            return true;
        }
        if (tree instanceof MethodInvocationTree invocation) {
            String name = TestCheckSupport.methodName(invocation);
            return "assertFalse".equals(name) || "assertNotEquals".equals(name);
        }
        return false;
    }
}
