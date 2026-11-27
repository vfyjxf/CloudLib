package dev.vfyjxf.cloudlib.cloudtest;

import static com.google.errorprone.BugPattern.SeverityLevel.ERROR;

import java.util.Set;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.tools.javac.code.Symbol;

/**
 * A {@code @Test} method that runs production code and checks nothing passes whatever the code does.
 *
 * <p>An effective check is a call that resolved to JUnit's {@code Assertions}/{@code Assumptions},
 * to AssertJ, or to Mockito's {@code verify}. A call to a helper declared in the same class counts
 * when the helper's own body contains such a call - two levels deep, which covers the local
 * assertion helpers of this code base without turning the check into a whole-program analysis.
 */
@BugPattern(summary = "A test method has no effective assertion", severity = ERROR, suppressionAnnotations = {})
public final class TestNoEffectiveAssertion extends TestBugChecker implements BugChecker.MethodTreeMatcher {

    private static final Set<String> TEST_ANNOTATIONS = Set.of(
            "org.junit.jupiter.api.Test",
            "org.junit.jupiter.params.ParameterizedTest",
            "org.junit.jupiter.api.RepeatedTest",
            "org.junit.jupiter.api.TestFactory",
            "org.junit.jupiter.api.TestTemplate",
            "org.junit.Test");

    private static final int MAX_HELPER_DEPTH = 2;

    @Override
    public Description matchMethod(MethodTree tree, VisitorState state) {
        if (tree.getBody() == null || !isTest(tree)) {
            return Description.NO_MATCH;
        }
        ClassTree owner = ASTHelpers.findEnclosingNode(state.getPath(), ClassTree.class);
        if (hasEffectiveAssertion(tree.getBody(), owner, MAX_HELPER_DEPTH)) {
            return Description.NO_MATCH;
        }
        if (exempted(TestCheckIds.NO_EFFECTIVE_ASSERTION, state)) {
            return Description.NO_MATCH;
        }
        return violation(tree,
                "@Test 方法没有任何断言、assertThrows、AssertJ 断言或 Mockito verify："
                        + "它跑完生产代码却什么都不检查，回归照样绿。补上测试名承诺的断言，或删掉这个测试。");
    }

    private static boolean isTest(MethodTree method) {
        for (AnnotationTree annotation : method.getModifiers().getAnnotations()) {
            Symbol symbol = ASTHelpers.getSymbol(annotation.getAnnotationType());
            if (symbol != null && TEST_ANNOTATIONS.contains(symbol.getQualifiedName().toString())) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasEffectiveAssertion(Tree body, ClassTree owner, int depth) {
        for (MethodInvocationTree invocation : TestCheckSupport.invocationsIn(body)) {
            if (TestCheckSupport.isFrameworkAssertion(invocation)) {
                return true;
            }
        }
        if (depth <= 1 || owner == null) {
            return false;
        }
        for (MethodInvocationTree invocation : TestCheckSupport.invocationsIn(body)) {
            Symbol.MethodSymbol symbol = TestCheckSupport.methodSymbol(invocation);
            if (symbol == null) {
                continue;
            }
            MethodTree helper = helperDeclaration(owner, symbol.getSimpleName().toString());
            if (helper == null || helper.getBody() == null) {
                continue;
            }
            if (hasEffectiveAssertion(helper.getBody(), owner, depth - 1)) {
                return true;
            }
        }
        return false;
    }

    private static MethodTree helperDeclaration(ClassTree owner, String name) {
        for (Tree member : owner.getMembers()) {
            if (member instanceof MethodTree method && name.contentEquals(method.getName())) {
                return method;
            }
        }
        return null;
    }
}
