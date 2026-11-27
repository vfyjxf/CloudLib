package dev.vfyjxf.cloudlib.cloudtest;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.lang.model.element.ElementKind;
import javax.lang.model.element.Modifier;

import com.google.errorprone.VisitorState;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.InstanceOfTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.StatementTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreeScanner;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.code.TypeTag;

/**
 * Type, symbol and method-local data-flow answers shared by the test checks.
 *
 * <p>Every judgement here reads the attributed tree: a call is what javac resolved it to, a type is
 * the type mirror javac attributed, and a data-flow question is answered by walking the local
 * variable initialisers and call arguments of one method. Names are only used to pick the member
 * once its owner has been resolved.
 */
public final class TestCheckSupport {

    public static final String COMPONENT = "net.minecraft.network.chat.Component";
    public static final String ALLOW_WEAK_TEST = "dev.vfyjxf.cirrus.testutil.AllowWeakTest";

    private static final String JUNIT_JUPITER_ASSERTIONS = "org.junit.jupiter.api.Assertions";
    private static final String JUNIT_JUPITER_ASSUMPTIONS = "org.junit.jupiter.api.Assumptions";
    private static final String JUNIT4_ASSERT = "org.junit.Assert";
    private static final String JUNIT4_ASSUME = "org.junit.Assume";
    private static final String ASSERTJ = "org.assertj.core.api.";
    private static final String MOCKITO = "org.mockito.Mockito";

    private TestCheckSupport() {}

    // ------------------------------------------------------------------ symbols and calls

    /** The resolved method symbol of {@code tree}, or {@code null} when the call did not resolve. */
    public static Symbol.MethodSymbol methodSymbol(MethodInvocationTree tree) {
        Symbol symbol = ASTHelpers.getSymbol(tree);
        return symbol instanceof Symbol.MethodSymbol method ? method : null;
    }

    /** The resolved member name, or {@code null} when the call did not resolve. */
    public static String methodName(MethodInvocationTree tree) {
        Symbol.MethodSymbol symbol = methodSymbol(tree);
        return symbol == null ? null : symbol.getSimpleName().toString();
    }

    /** The canonical name of the class that declares {@code symbol}, or {@code ""}. */
    public static String ownerName(Symbol symbol) {
        if (symbol == null || symbol.owner == null) {
            return "";
        }
        return symbol.owner.getQualifiedName().toString();
    }

    public static boolean isJUnitAssertion(MethodInvocationTree tree) {
        String owner = ownerName(methodSymbol(tree));
        return JUNIT_JUPITER_ASSERTIONS.equals(owner) || JUNIT_JUPITER_ASSUMPTIONS.equals(owner)
                || JUNIT4_ASSERT.equals(owner) || JUNIT4_ASSUME.equals(owner);
    }

    public static boolean isFrameworkAssertion(MethodInvocationTree tree) {
        Symbol.MethodSymbol symbol = methodSymbol(tree);
        if (symbol == null) {
            return false;
        }
        String owner = ownerName(symbol);
        if (JUNIT_JUPITER_ASSERTIONS.equals(owner) || JUNIT_JUPITER_ASSUMPTIONS.equals(owner)
                || JUNIT4_ASSERT.equals(owner) || JUNIT4_ASSUME.equals(owner)) {
            return true;
        }
        if (owner.startsWith(ASSERTJ)) {
            return true;
        }
        return MOCKITO.equals(owner) && "verify".equals(symbol.getSimpleName().toString());
    }

    /** The boolean an {@code assertTrue}/{@code assertFalse} judges. */
    public static ExpressionTree booleanCondition(MethodInvocationTree tree) {
        List<? extends ExpressionTree> arguments = tree.getArguments();
        if (arguments.isEmpty()) {
            return null;
        }
        String owner = ownerName(methodSymbol(tree));
        if ((JUNIT4_ASSERT.equals(owner) || JUNIT4_ASSUME.equals(owner)) && arguments.size() > 1) {
            return arguments.get(arguments.size() - 1);
        }
        return arguments.get(0);
    }

    /** {@code {expected, actual}} of an {@code assertEquals}, or {@code null}. */
    public static ExpressionTree[] expectedAndActual(MethodInvocationTree tree) {
        List<? extends ExpressionTree> arguments = tree.getArguments();
        String owner = ownerName(methodSymbol(tree));
        boolean messageFirst = JUNIT4_ASSERT.equals(owner);
        int expectedIndex = messageFirst && arguments.size() >= 3 ? 1 : 0;
        if (arguments.size() < expectedIndex + 2) {
            return null;
        }
        return new ExpressionTree[] {arguments.get(expectedIndex), arguments.get(expectedIndex + 1)};
    }

    /** The nearest enclosing framework assertion of the node behind {@code path}. */
    public static MethodInvocationTree enclosingAssertion(TreePath path) {
        for (TreePath current = path == null ? null : path.getParentPath(); current != null;
                current = current.getParentPath()) {
            Tree leaf = current.getLeaf();
            if (leaf instanceof MethodInvocationTree invocation && isFrameworkAssertion(invocation)) {
                return invocation;
            }
            if (leaf instanceof StatementTree || leaf instanceof MethodTree || leaf instanceof ClassTree) {
                return null;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ types

    /** Whether {@code type} is {@code qualifiedName} or a subtype of it, by walking javac's supertypes. */
    public static boolean isSubtypeOf(Type type, String qualifiedName, VisitorState state) {
        if (type == null || type.isErroneous() || qualifiedName == null) {
            return false;
        }
        Deque<Type> pending = new ArrayDeque<>();
        Set<Symbol> seen = new HashSet<>();
        pending.add(type);
        while (!pending.isEmpty()) {
            Type current = pending.removeFirst();
            if (current == null || current.isErroneous() || current.isPrimitive()) {
                continue;
            }
            Symbol symbol = current.asElement();
            if (symbol == null || !seen.add(symbol)) {
                continue;
            }
            if (qualifiedName.contentEquals(symbol.getQualifiedName())) {
                return true;
            }
            try {
                pending.addAll(state.getTypes().directSupertypes(current));
            } catch (RuntimeException | AssertionError ignored) {
                // a supertype missing from the classpath says nothing either way
            }
        }
        return false;
    }

    public static boolean isArray(Type type) {
        return type != null && type.hasTag(TypeTag.ARRAY);
    }

    public static boolean isIterableOrMap(Type type, VisitorState state) {
        return isArray(type) || isSubtypeOf(type, "java.lang.Iterable", state)
                || isSubtypeOf(type, "java.util.Map", state);
    }

    public static boolean isDataCarrier(Type type, VisitorState state) {
        return isArray(type) || isSubtypeOf(type, "java.lang.Iterable", state)
                || isSubtypeOf(type, "java.util.Map", state) || isRecord(type);
    }

    public static boolean isRecord(Type type) {
        if (type == null || type.isErroneous()) {
            return false;
        }
        Symbol symbol = type.asElement();
        return symbol != null && symbol.getKind() == ElementKind.RECORD;
    }

    /** Whether the static type already pins the runtime type, so an {@code instanceof} cannot vary. */
    public static boolean isCompileTimeFinal(Type type) {
        if (type == null || type.isErroneous() || isArray(type)) {
            return isArray(type);
        }
        Symbol symbol = type.asElement();
        if (symbol == null) {
            return false;
        }
        ElementKind kind = symbol.getKind();
        if (kind == ElementKind.ENUM || kind == ElementKind.RECORD) {
            return true;
        }
        return symbol.getModifiers().contains(Modifier.FINAL);
    }

    // ------------------------------------------------------------------ expressions and data flow

    public static ExpressionTree strip(ExpressionTree tree) {
        ExpressionTree current = tree;
        while (true) {
            if (current instanceof ParenthesizedTree parenthesized) {
                current = parenthesized.getExpression();
            } else if (current instanceof TypeCastTree cast && !(cast.getType() instanceof com.sun.source.tree.PrimitiveTypeTree)) {
                current = cast.getExpression();
            } else {
                return current;
            }
        }
    }

    /** The value an expression is derived from: the innermost identifier or field of a select chain. */
    public static Symbol rootSymbol(ExpressionTree tree) {
        ExpressionTree current = tree;
        while (current != null) {
            current = strip(current);
            if (current instanceof MethodInvocationTree invocation) {
                ExpressionTree select = invocation.getMethodSelect();
                if (!(select instanceof MemberSelectTree memberSelect)) {
                    return null;
                }
                current = memberSelect.getExpression();
            } else if (current instanceof MemberSelectTree memberSelect) {
                current = memberSelect.getExpression();
            } else if (current instanceof ArrayAccessTree arrayAccess) {
                current = arrayAccess.getExpression();
            } else {
                return ASTHelpers.getSymbol(current);
            }
        }
        return null;
    }

    public static List<MethodInvocationTree> invocationsIn(Tree tree) {
        List<MethodInvocationTree> found = new ArrayList<>();
        if (tree == null) {
            return found;
        }
        tree.accept(new TreeScanner<Void, Void>() {
            @Override
            public Void visitMethodInvocation(MethodInvocationTree node, Void unused) {
                found.add(node);
                return super.visitMethodInvocation(node, unused);
            }
        }, null);
        return found;
    }

    public static boolean treeContainsSymbol(Tree tree, Symbol symbol) {
        if (tree == null || symbol == null) {
            return false;
        }
        boolean[] hit = {false};
        tree.accept(new TreeScanner<Void, Void>() {
            @Override
            public Void visitIdentifier(IdentifierTree node, Void unused) {
                if (symbol.equals(ASTHelpers.getSymbol(node))) {
                    hit[0] = true;
                }
                return null;
            }

            @Override
            public Void visitMemberSelect(MemberSelectTree node, Void unused) {
                if (symbol.equals(ASTHelpers.getSymbol(node))) {
                    hit[0] = true;
                }
                return super.visitMemberSelect(node, unused);
            }
        }, null);
        return hit[0];
    }

    /** Local variable initialisers of one method, by symbol. */
    public static Map<Symbol, ExpressionTree> localInitialisers(MethodTree method) {
        Map<Symbol, ExpressionTree> initialisers = new java.util.LinkedHashMap<>();
        if (method == null || method.getBody() == null) {
            return initialisers;
        }
        method.getBody().accept(new TreeScanner<Void, Void>() {
            @Override
            public Void visitVariable(com.sun.source.tree.VariableTree node, Void unused) {
                ExpressionTree initializer = node.getInitializer();
                Symbol symbol = ASTHelpers.getSymbol(node);
                if (initializer != null && symbol != null) {
                    initialisers.put(symbol, initializer);
                }
                return super.visitVariable(node, unused);
            }
        }, null);
        return initialisers;
    }

    /** Symbols assigned after their declaration inside {@code method}: their value is not one value. */
    public static Set<Symbol> reassignedSymbols(MethodTree method) {
        Set<Symbol> reassigned = new LinkedHashSet<>();
        if (method == null || method.getBody() == null) {
            return reassigned;
        }
        method.getBody().accept(new TreeScanner<Void, Void>() {
            @Override
            public Void visitAssignment(AssignmentTree node, Void unused) {
                Symbol symbol = rootSymbol(node.getVariable());
                if (symbol != null) {
                    reassigned.add(symbol);
                }
                return super.visitAssignment(node, unused);
            }

            @Override
            public Void visitCompoundAssignment(com.sun.source.tree.CompoundAssignmentTree node, Void unused) {
                Symbol symbol = rootSymbol(node.getVariable());
                if (symbol != null) {
                    reassigned.add(symbol);
                }
                return super.visitCompoundAssignment(node, unused);
            }
        }, null);
        return reassigned;
    }

    /**
     * Whether a value built in this method carries {@code expected} as a literal: a {@code new} or a
     * static factory call (a call on a type, not on a value) somewhere under {@code tree} has it.
     *
     * <p>A bare literal argument is deliberately not enough: {@code assertEquals(2, counter.add(2))}
     * passes a constant in without constructing a value from it.
     */
    public static boolean containsConstructedLiteral(Tree tree, Object expected) {
        if (tree == null || expected == null) {
            return false;
        }
        boolean[] hit = {false};
        tree.accept(new TreeScanner<Void, Void>() {
            @Override
            public Void visitNewClass(NewClassTree node, Void unused) {
                if (hit[0]) {
                    return null;
                }
                if (containsValue(node, expected)) {
                    hit[0] = true;
                    return null;
                }
                return super.visitNewClass(node, unused);
            }

            @Override
            public Void visitMethodInvocation(MethodInvocationTree node, Void unused) {
                if (hit[0]) {
                    return null;
                }
                if (isStaticCall(node) && !returnsPrimitive(node) && containsValue(node, expected)) {
                    hit[0] = true;
                    return null;
                }
                return super.visitMethodInvocation(node, unused);
            }
        }, null);
        return hit[0];
    }

    private static boolean returnsPrimitive(MethodInvocationTree tree) {
        Type type = ASTHelpers.getType(tree);
        return type == null || type.isPrimitive() || type.isErroneous();
    }

    private static boolean containsValue(Tree tree, Object expected) {
        boolean[] found = {false};
        tree.accept(new TreeScanner<Void, Void>() {
            @Override
            public Void visitLiteral(LiteralTree node, Void unused) {
                if (expected.equals(node.getValue())) {
                    found[0] = true;
                }
                return null;
            }
        }, null);
        return found[0];
    }

    /**
     * The values an accessor chain reads, in order: each receiver and the initialiser of every local
     * it passes through. Arguments are not followed - they are inputs to a call, not the value.
     */
    public static void collectReceiverChain(ExpressionTree expression, MethodTree method, int depth,
            List<ExpressionTree> into) {
        if (expression == null || depth < 0) {
            return;
        }
        ExpressionTree current = strip(expression);
        if (current == null) {
            return;
        }
        into.add(current);
        if (current instanceof MethodInvocationTree invocation) {
            if (invocation.getMethodSelect() instanceof MemberSelectTree select) {
                collectReceiverChain(select.getExpression(), method, depth, into);
            }
            return;
        }
        if (current instanceof MemberSelectTree select) {
            collectReceiverChain(select.getExpression(), method, depth, into);
            return;
        }
        if (current instanceof IdentifierTree) {
            Symbol symbol = ASTHelpers.getSymbol(current);
            if (symbol != null) {
                ExpressionTree initializer = localInitialisers(method).get(symbol);
                if (initializer != null && !reassignedSymbols(method).contains(symbol)) {
                    collectReceiverChain(initializer, method, depth - 1, into);
                }
            }
        }
    }

    /** Whether the call is written on a type rather than on a value. */
    public static boolean isStaticCall(MethodInvocationTree tree) {
        Symbol.MethodSymbol symbol = methodSymbol(tree);
        if (symbol == null) {
            return false;
        }
        if (!symbol.isStatic()) {
            return false;
        }
        ExpressionTree select = tree.getMethodSelect();
        if (!(select instanceof MemberSelectTree memberSelect)) {
            return true;
        }
        Symbol receiver = ASTHelpers.getSymbol(memberSelect.getExpression());
        return receiver instanceof Symbol.ClassSymbol;
    }

    // ------------------------------------------------------------------ path shapes

    public static boolean isLoop(Tree tree) {
        return tree instanceof com.sun.source.tree.ForLoopTree
                || tree instanceof com.sun.source.tree.EnhancedForLoopTree
                || tree instanceof com.sun.source.tree.WhileLoopTree
                || tree instanceof com.sun.source.tree.DoWhileLoopTree;
    }

    /**
     * Whether an assertion sits inside an {@code if} that no loop encloses: a method-level guard.
     *
     * <p>The nearest {@code if} is what makes the assertion conditional; a loop anywhere between that
     * {@code if} and the method body means the assertion is a paired filter over a collection and
     * runs for every pair, which is not a guard.
     */
    public static boolean isConditionallyExecuted(TreePath path) {
        if (path == null) {
            return false;
        }
        TreePath guard = null;
        for (TreePath current = path.getParentPath(); current != null; current = current.getParentPath()) {
            Tree leaf = current.getLeaf();
            if (leaf instanceof ClassTree) {
                return false;
            }
            if (leaf instanceof MethodTree || leaf instanceof com.sun.source.tree.LambdaExpressionTree) {
                break;
            }
            if (leaf instanceof com.sun.source.tree.IfTree) {
                guard = current;
                break;
            }
        }
        if (guard == null) {
            return false;
        }
        for (TreePath current = guard.getParentPath(); current != null; current = current.getParentPath()) {
            Tree leaf = current.getLeaf();
            if (leaf instanceof MethodTree || leaf instanceof ClassTree) {
                return true;
            }
            if (isLoop(leaf)) {
                return false;
            }
        }
        return true;
    }

    /** Whether the assertion runs on a literal boolean, so it cannot fail. */
    public static boolean isLiteralBoolean(ExpressionTree condition) {
        ExpressionTree stripped = strip(condition);
        return stripped instanceof LiteralTree literal && literal.getValue() instanceof Boolean;
    }

    /** Whether an {@code instanceof} judges a condition javac already knows. */
    public static boolean isDeterminedInstanceof(ExpressionTree condition) {
        ExpressionTree stripped = strip(condition);
        if (!(stripped instanceof InstanceOfTree typeTest)) {
            return false;
        }
        return isCompileTimeFinal(ASTHelpers.getType(typeTest.getExpression()));
    }

    // ------------------------------------------------------------------ the exemption

    public static boolean isExempt(String checkId, VisitorState state) {
        TreePath path = state.getPath();
        if (path == null) {
            return false;
        }
        MethodTree method = ASTHelpers.findEnclosingNode(path, MethodTree.class);
        ClassTree type = ASTHelpers.findEnclosingNode(path, ClassTree.class);
        return namesCheck(method == null ? null : method.getModifiers().getAnnotations(), checkId)
                || namesCheck(type == null ? null : type.getModifiers().getAnnotations(), checkId);
    }

    private static boolean namesCheck(List<? extends AnnotationTree> annotations, String checkId) {
        if (annotations == null) {
            return false;
        }
        for (AnnotationTree annotation : annotations) {
            Symbol symbol = ASTHelpers.getSymbol(annotation.getAnnotationType());
            if (!ALLOW_WEAK_TEST.contentEquals(symbol == null ? null : symbol.getQualifiedName())) {
                continue;
            }
            for (String value : ruleNames(annotation)) {
                if (checkId.equals(value)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The {@code rules} of a {@code @AllowWeakTest}, as written. */
    public static List<String> ruleNames(AnnotationTree annotation) {
        List<String> names = new ArrayList<>();
        for (ExpressionTree argument : annotation.getArguments()) {
            if (!(argument instanceof AssignmentTree assignment)) {
                continue;
            }
            if (!"rules".equals(assignment.getVariable().toString())) {
                continue;
            }
            ExpressionTree value = assignment.getExpression();
            if (value instanceof NewArrayTree array) {
                for (ExpressionTree element : array.getInitializers()) {
                    String text = ASTHelpers.constValue(element, String.class);
                    if (text != null) {
                        names.add(text);
                    }
                }
            } else {
                String text = ASTHelpers.constValue(value, String.class);
                if (text != null) {
                    names.add(text);
                }
            }
        }
        return names;
    }

    /** The {@code reason} of a {@code @AllowWeakTest}, or {@code null} when it is not a literal. */
    public static String reason(AnnotationTree annotation) {
        for (ExpressionTree argument : annotation.getArguments()) {
            if (argument instanceof AssignmentTree assignment
                    && "reason".equals(assignment.getVariable().toString())) {
                return ASTHelpers.constValue(assignment.getExpression(), String.class);
            }
        }
        return null;
    }

    /** The string values of an annotation member, for {@code @SuppressWarnings} and similar. */
    public static List<String> stringValues(AnnotationTree annotation) {
        List<String> values = new ArrayList<>();
        for (ExpressionTree argument : annotation.getArguments()) {
            ExpressionTree value = argument instanceof AssignmentTree assignment
                    ? assignment.getExpression()
                    : argument;
            if (value instanceof NewArrayTree array) {
                for (ExpressionTree element : array.getInitializers()) {
                    String text = ASTHelpers.constValue(element, String.class);
                    if (text != null) {
                        values.add(text);
                    }
                }
            } else {
                String text = ASTHelpers.constValue(value, String.class);
                if (text != null) {
                    values.add(text);
                }
            }
        }
        return values;
    }

    /** The assertion calls of a method body. */
    public static List<MethodInvocationTree> assertionsIn(MethodTree method) {
        List<MethodInvocationTree> assertions = new ArrayList<>();
        for (MethodInvocationTree invocation : invocationsIn(method.getBody())) {
            if (isFrameworkAssertion(invocation)) {
                assertions.add(invocation);
            }
        }
        return assertions;
    }
}
