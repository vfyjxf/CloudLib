package dev.vfyjxf.cloudlib.uitest.agent.eval;

import com.github.javaparser.ast.expr.ArrayAccessExpr;
import com.github.javaparser.ast.expr.AssignExpr;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.BooleanLiteralExpr;
import com.github.javaparser.ast.expr.CastExpr;
import com.github.javaparser.ast.expr.CharLiteralExpr;
import com.github.javaparser.ast.expr.ConditionalExpr;
import com.github.javaparser.ast.expr.DoubleLiteralExpr;
import com.github.javaparser.ast.expr.EnclosedExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.InstanceOfExpr;
import com.github.javaparser.ast.expr.IntegerLiteralExpr;
import com.github.javaparser.ast.expr.LongLiteralExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.NullLiteralExpr;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import com.github.javaparser.ast.expr.TextBlockLiteralExpr;
import com.github.javaparser.ast.expr.ThisExpr;
import com.github.javaparser.ast.expr.UnaryExpr;
import com.github.javaparser.ast.type.PrimitiveType;
import com.github.javaparser.ast.type.Type;
import com.google.gson.JsonElement;
import com.sun.jdi.AbsentInformationException;
import com.sun.jdi.ArrayReference;
import com.sun.jdi.ArrayType;
import com.sun.jdi.BooleanValue;
import com.sun.jdi.ByteValue;
import com.sun.jdi.CharValue;
import com.sun.jdi.ClassNotLoadedException;
import com.sun.jdi.ClassType;
import com.sun.jdi.DoubleValue;
import com.sun.jdi.Field;
import com.sun.jdi.FloatValue;
import com.sun.jdi.IncompatibleThreadStateException;
import com.sun.jdi.IntegerValue;
import com.sun.jdi.InterfaceType;
import com.sun.jdi.InvalidStackFrameException;
import com.sun.jdi.InvalidTypeException;
import com.sun.jdi.InvocationException;
import com.sun.jdi.LocalVariable;
import com.sun.jdi.LongValue;
import com.sun.jdi.Method;
import com.sun.jdi.ObjectCollectedException;
import com.sun.jdi.ObjectReference;
import com.sun.jdi.PrimitiveValue;
import com.sun.jdi.ReferenceType;
import com.sun.jdi.ShortValue;
import com.sun.jdi.StackFrame;
import com.sun.jdi.StringReference;
import com.sun.jdi.ThreadReference;
import com.sun.jdi.VMDisconnectedException;
import com.sun.jdi.Value;
import com.sun.jdi.VirtualMachine;
import com.sun.jdi.VoidValue;
import dev.vfyjxf.cloudlib.uitest.agent.debug.ValueRenderer;
import org.jspecify.annotations.Nullable;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tier 1 of the expression evaluator ({@link EvalEngine}): a JDI-mirror interpreter. It walks the
 * parsed expression and computes the answer from the suspended frame and the debuggee's mirrors —
 * no bytecode is generated, and unless the caller allowed invocations no code runs either.
 *
 * <p><b>Why this tier exists next to a compiler.</b> A compiled snippet is checked by javac, so it
 * can never name a private member and can never name a local the compiler of the original source
 * renamed away. JDI reads ignore access control and reach exactly the variables the frame
 * actually holds, which is what a debugging expression needs most; the price is that overload
 * resolution, widening and boxing have to be reproduced here instead of being inherited from javac.
 *
 * <p><b>Values.</b> An evaluated node is either a {@link Mirror} — the debuggee's own value, which
 * is the only form that can read fields or elements — or a {@link Scalar}, a host-side Java value
 * ({@code null}, a boolean, a char, a number or a string). Everything the interpreter *computes*
 * (an arithmetic result, a concatenation) is host-side first, because the JLS defines those
 * operations on the primitive values themselves, and it is mirrored back into the debuggee when a
 * session exists so that a later member access or argument still sees a real value. A host scalar
 * never exists while a session does, except for the null literal; that invariant is what lets
 * {@link #render} send mirrors to {@link ValueRenderer#render} and detached scalars to
 * {@link ValueRenderer#renderObject}, which produce the same JSON shape by construction.
 *
 * <p><b>Side effects.</b> Reading a field or an array element runs no debuggee code and is always
 * allowed — that is the whole point of the tier. A method call does run code, so it is refused
 * outright unless {@code allowInvoke} is set, and even then it is invoked
 * {@link ObjectReference#INVOKE_SINGLE_THREADED} so no other thread of the debuggee is resumed
 * behind the debugger's back.
 *
 * <p><b>Known deviations, all deliberate.</b> Two strings always compare by their text, because a
 * literal the interpreter mirrored into the debuggee can never be identical to the object the
 * expression's own {@code ==} would have compared against; {@code +} with a non-string operand
 * appends the renderer's JSON rather than calling {@code toString}, because calling it would be a
 * debuggee invocation this tier must not hide; qualified {@code this} and array types as
 * {@code instanceof}/{@code cast} targets are refused with a message saying so.
 */
public final class EvalInterpreter {

    /** Names an unknown-name error lists before it is cut short. */
    private static final int maxListedNames = 24;

    /** Members a no-such-member error lists before it is cut short. */
    private static final int maxListedMembers = 12;

    /** Characters of the offending node an error message repeats. */
    private static final int maxNodeText = 120;

    /** Overload signatures a no-such-overload error lists before it is cut short. */
    private static final int maxListedSignatures = 8;

    private final @Nullable StackFrame frame;

    private final @Nullable ThreadReference thread;

    private final boolean allowInvoke;

    /** The frame's visible variables and their values, read once and only if a name needs them. */
    private @Nullable Map<String, @Nullable Value> visibleLocals;

    private EvalInterpreter(@Nullable StackFrame frame, @Nullable ThreadReference thread, boolean allowInvoke) {
        this.frame = frame;
        this.thread = thread;
        this.allowInvoke = allowInvoke;
    }

    /**
     * Evaluates {@code expression} against {@code frame} (null = context-free) on the suspended
     * {@code thread}. {@code allowInvoke} gates method calls; field reads are always allowed — a
     * JDI field read runs no debuggee code and ignores access control.
     *
     * <p>A null thread means the expression is evaluated without a target VM at all: it may use
     * only literal operands, and anything that needs the debuggee (a name, a member, an
     * invocation) is an error naming that need. That is the mode the unit tests drive, and the
     * reason no failure ever escapes this method as an exception.
     */
    public static EvalOutcome eval(
        Expression expression,
        @Nullable StackFrame frame,
        @Nullable ThreadReference thread,
        boolean allowInvoke
    ) {
        EvalInterpreter interpreter = new EvalInterpreter(frame, thread, allowInvoke);
        try {
            return EvalOutcome.ok(render(interpreter.evaluate(expression)), EvalOutcome.tierInterpreter);
        } catch (EvalFailure failure) {
            return EvalOutcome.error(failure.reason(), EvalOutcome.tierInterpreter);
        } catch (ObjectCollectedException collected) {
            return EvalOutcome.error(
                "a value of '" + node(expression) + "' was collected while it was read: " + collected.getMessage(),
                EvalOutcome.tierInterpreter
            );
        } catch (VMDisconnectedException disconnected) {
            return EvalOutcome.error(
                "the debuggee disconnected while evaluating '" + node(expression) + "'",
                EvalOutcome.tierInterpreter
            );
        } catch (RuntimeException unexpected) {
            return EvalOutcome.error(
                "the interpreter failed on '" + node(expression) + "': " + unexpected,
                EvalOutcome.tierInterpreter
            );
        }
    }

    // region the value model

    /** One computed value: either a detached host scalar or a value that lives in the debuggee. */
    private sealed interface Operand permits Scalar, Mirror {}

    /**
     * A host-side value — {@code null}, a boolean, a char, a number or a string. It needs no target
     * VM, which is what lets a context-free expression be evaluated at all, and it is never
     * produced while a session exists except for the null literal.
     */
    private record Scalar(@Nullable Object value) implements Operand {}

    /** The debuggee's own value; only a mirror can read a field or an array element. */
    private record Mirror(Value value) implements Operand {}

    /** What a member access or a call runs against: an object, or a class for a static member. */
    private record Subject(@Nullable ObjectReference instance, @Nullable ReferenceType type) {}

    /** One formal parameter of a candidate {@link Method}, reduced to what classification needs. */
    private record Parameter(String name, boolean primitive) {}

    /** How one host scalar crosses the boxing boundary. */
    private record Wrapper(String typeName, String valueOfSignature, String unboxMethod) {}

    /** An evaluation that cannot produce a value; the reason becomes the outcome's error text. */
    private static final class EvalFailure extends RuntimeException {

        private static final long serialVersionUID = 1L;

        private final String reason;

        EvalFailure(String reason) {
            super(reason);
            this.reason = reason;
        }

        String reason() {
            return reason;
        }
    }

    // endregion

    // region dispatch

    private Operand evaluate(Expression expression) {
        if (expression instanceof EnclosedExpr enclosed) {
            return evaluate(enclosed.getInner());
        }
        if (expression instanceof NullLiteralExpr) {
            return new Scalar(null);
        }
        if (expression instanceof BooleanLiteralExpr literal) {
            return value(literal.getValue());
        }
        if (expression instanceof CharLiteralExpr literal) {
            return value(literal.asChar());
        }
        if (expression instanceof StringLiteralExpr literal) {
            return value(literal.asString());
        }
        if (expression instanceof TextBlockLiteralExpr literal) {
            return value(literal.asString());
        }
        if (expression instanceof IntegerLiteralExpr literal) {
            return value(literal.asNumber());
        }
        if (expression instanceof LongLiteralExpr literal) {
            return value(longLiteral(literal));
        }
        if (expression instanceof DoubleLiteralExpr literal) {
            return value(floatingLiteral(literal));
        }
        if (expression instanceof UnaryExpr unary) {
            return evaluateUnary(unary);
        }
        if (expression instanceof BinaryExpr binary) {
            return evaluateBinary(binary);
        }
        if (expression instanceof ConditionalExpr conditional) {
            return evaluateConditional(conditional);
        }
        if (expression instanceof CastExpr cast) {
            return evaluateCast(cast);
        }
        if (expression instanceof InstanceOfExpr isInstance) {
            return value(instanceOf(evaluate(isInstance.getExpression()), isInstance.getType(), isInstance));
        }
        if (expression instanceof ArrayAccessExpr access) {
            return evaluateArrayAccess(access);
        }
        if (expression instanceof FieldAccessExpr access) {
            return evaluateFieldAccess(access);
        }
        if (expression instanceof NameExpr name) {
            return evaluateName(name);
        }
        if (expression instanceof ThisExpr self) {
            return evaluateThis(self);
        }
        if (expression instanceof MethodCallExpr call) {
            return evaluateCall(call);
        }
        if (expression instanceof AssignExpr) {
            throw failure(
                "the interpreter cannot evaluate '" + node(expression)
                        + "': it would write to the debuggee, and this tier only reads"
            );
        }
        throw failure("the interpreter does not support the expression node " + node(expression));
    }

    /**
     * A floating literal keeps its written form, so {@code 1.5f} is a float and {@code 1.5} a
     * double — JavaParser stores the text unchanged, which is why its own {@code asDouble()} throws
     * on the suffix.
     */
    private static Object floatingLiteral(DoubleLiteralExpr literal) {
        String text = literal.getValue().replace("_", "");
        if (text.isEmpty()) {
            throw failure("the literal '" + literal + "' has no value");
        }
        char suffix = text.charAt(text.length() - 1);
        if (suffix == 'f' || suffix == 'F') {
            return Float.parseFloat(text);
        }
        if (suffix == 'd' || suffix == 'D') {
            return Double.parseDouble(text.substring(0, text.length() - 1));
        }
        return Double.parseDouble(text);
    }

    /**
     * A long literal, through the parser's own accessor rather than the deprecated {@code asLong}.
     * The one literal that does not fit the type — {@code 9223372036854775808L}, legal only under a
     * unary minus — comes back as a {@code BigInteger}; its {@code longValue()} is exactly the
     * {@code Long.MIN_VALUE} the JLS gives that literal, which the surrounding unary minus then
     * leaves alone, overflowing back onto itself exactly as javac does.
     */
    private static Object longLiteral(LongLiteralExpr literal) {
        Number number = literal.asNumber();
        if (number instanceof BigInteger wide) {
            return wide.longValue();
        }
        return number.longValue();
    }

    // endregion

    // region operators

    private Operand evaluateUnary(UnaryExpr unary) {
        UnaryExpr.Operator operator = unary.getOperator();
        if (operator == UnaryExpr.Operator.PREFIX_INCREMENT
                || operator == UnaryExpr.Operator.PREFIX_DECREMENT
                || operator == UnaryExpr.Operator.POSTFIX_INCREMENT
                || operator == UnaryExpr.Operator.POSTFIX_DECREMENT) {
            throw failure(
                "the interpreter cannot run '" + operator.asString() + "' in '" + node(unary)
                        + "': it would write to the debuggee"
            );
        }
        Operand operand = evaluate(unary.getExpression());
        if (operator == UnaryExpr.Operator.LOGICAL_COMPLEMENT) {
            return value(!booleanOf(operand, unary));
        }
        @Nullable
        Object value = comparable(operand);
        if (!isNumeric(value)) {
            throw failure(
                "'" + operator.asString() + "' in '" + node(unary) + "' needs a number, not " + describe(operand)
            );
        }
        return switch (operator) {
            case PLUS -> value(promoted(value));
            case MINUS -> value(negate(value));
            case BITWISE_COMPLEMENT -> value(complement(value));
            default -> throw failure("the interpreter does not support the unary '" + operator.asString() + "'");
        };
    }

    private Operand evaluateBinary(BinaryExpr binary) {
        BinaryExpr.Operator operator = binary.getOperator();
        if (operator == BinaryExpr.Operator.AND) {
            return value(
                booleanOf(evaluate(binary.getLeft()), binary.getLeft())
                        && booleanOf(evaluate(binary.getRight()), binary.getRight())
            );
        }
        if (operator == BinaryExpr.Operator.OR) {
            return value(
                booleanOf(evaluate(binary.getLeft()), binary.getLeft())
                        || booleanOf(evaluate(binary.getRight()), binary.getRight())
            );
        }
        Operand left = evaluate(binary.getLeft());
        Operand right = evaluate(binary.getRight());
        return switch (operator) {
            case EQUALS -> value(equal(left, right));
            case NOT_EQUALS -> value(!equal(left, right));
            case LESS, GREATER, LESS_EQUALS, GREATER_EQUALS -> value(compare(operator, left, right, binary));
            case PLUS, MINUS, MULTIPLY, DIVIDE, REMAINDER -> arithmetic(operator, left, right, binary);
            default -> throw failure(
                "the interpreter does not support the operator '" + operator.asString() + "' in '" + node(binary) + "'"
            );
        };
    }

    private Operand evaluateConditional(ConditionalExpr conditional) {
        Expression condition = conditional.getCondition();
        if (booleanOf(evaluate(condition), condition)) {
            return evaluate(conditional.getThenExpr());
        }
        return evaluate(conditional.getElseExpr());
    }

    private Operand arithmetic(BinaryExpr.Operator operator, Operand left, Operand right, Expression source) {
        @Nullable
        Object a = comparable(left);
        @Nullable
        Object b = comparable(right);
        if (isTextLike(a) || isTextLike(b)) {
            if (operator != BinaryExpr.Operator.PLUS) {
                throw failure(
                    "'" + operator.asString() + "' is not defined between " + describe(left) + " and " + describe(right)
                            + " in '" + node(source) + "'"
                );
            }
            return value(concat(a) + concat(b));
        }
        if (!isNumeric(a) || !isNumeric(b)) {
            throw failure(
                "'" + operator.asString() + "' in '" + node(source) + "' needs two numbers or a string, not "
                        + describe(left) + " and " + describe(right)
            );
        }
        if (isFloating(a) || isFloating(b)) {
            double x = asDouble(a);
            double y = asDouble(b);
            return value(switch (operator) {
                case PLUS -> x + y;
                case MINUS -> x - y;
                case MULTIPLY -> x * y;
                case DIVIDE -> x / y;
                default -> x % y;
            });
        }
        boolean wide = a instanceof Long || b instanceof Long;
        long x = asLong(a);
        long y = asLong(b);
        if (y == 0L && (operator == BinaryExpr.Operator.DIVIDE || operator == BinaryExpr.Operator.REMAINDER)) {
            throw failure("'" + node(source) + "' divides by zero");
        }
        long result = switch (operator) {
            case PLUS -> x + y;
            case MINUS -> x - y;
            case MULTIPLY -> x * y;
            case DIVIDE -> x / y;
            default -> x % y;
        };
        return value(wide ? (Object) result : (Object) (int) result);
    }

    private boolean compare(BinaryExpr.Operator operator, Operand left, Operand right, Expression source) {
        @Nullable
        Object a = comparable(left);
        @Nullable
        Object b = comparable(right);
        if (!isNumeric(a) || !isNumeric(b)) {
            throw failure(
                "'" + operator.asString() + "' in '" + node(source) + "' needs two numbers, not " + describe(left)
                        + " and " + describe(right)
            );
        }
        int sign = isFloating(a) || isFloating(b)
                ? Double.compare(asDouble(a), asDouble(b))
                : Long.compare(asLong(a), asLong(b));
        return switch (operator) {
            case LESS -> sign < 0;
            case GREATER -> sign > 0;
            case LESS_EQUALS -> sign <= 0;
            case GREATER_EQUALS -> sign >= 0;
            default -> throw failure("'" + operator.asString() + "' is not a comparison");
        };
    }

    private boolean equal(Operand left, Operand right) {
        @Nullable
        Object a = comparable(left);
        @Nullable
        Object b = comparable(right);
        if (a == null || b == null) {
            return a == null && b == null;
        }
        if (isTextLike(a) || isTextLike(b)) {
            return isTextLike(a) && isTextLike(b) && textOf(a).equals(textOf(b));
        }
        if (isNumeric(a) && isNumeric(b)) {
            return isFloating(a) || isFloating(b) ? asDouble(a) == asDouble(b) : asLong(a) == asLong(b);
        }
        return a.equals(b);
    }

    // endregion

    // region casts and type tests

    private Operand evaluateCast(CastExpr cast) {
        Type target = cast.getType();
        Operand base = evaluate(cast.getExpression());
        if (target.isPrimitiveType()) {
            return value(narrow(target.asPrimitiveType().getType(), base, cast));
        }
        if (!target.isArrayType() && !target.isClassOrInterfaceType()) {
            throw failure("the interpreter cannot cast to '" + target.asString() + "' in '" + node(cast) + "'");
        }
        @Nullable
        Object value = comparable(base);
        if (value == null) {
            return base;
        }
        String written = typeName(target);
        if (value instanceof ObjectReference reference) {
            ReferenceType actual = reference.referenceType();
            List<ReferenceType> targets = resolveClasses(written);
            if (targets.isEmpty()) {
                throw failure(
                    "the cast in '" + node(cast) + "' needs '" + written + "' in the debuggee" + noSessionHint()
                );
            }
            for (ReferenceType candidate : targets) {
                if (isSubtypeOf(actual, candidate.name())) {
                    return base;
                }
            }
            throw failure(
                "the cast in '" + node(cast) + "' cannot work: the value is a " + actual.name() + ", which is not a "
                        + written
            );
        }
        @Nullable
        String boxed = boxedNameOf(value);
        if (boxed != null) {
            for (String candidate : classNames(written)) {
                if (boxedMatches(candidate, boxed)) {
                    return base;
                }
            }
        }
        throw failure(
            "the cast in '" + node(cast) + "' cannot work: the value is " + describe(base) + ", which is not a "
                    + written
        );
    }

    /**
     * A narrowing or widening primitive conversion. Java narrows a floating source by rounding
     * toward zero and then saturating at the <em>target's</em> range, so the conversion has to be
     * made per target type: {@code (int) 1e30} is {@code Integer.MAX_VALUE}, not the
     * {@code Long.MAX_VALUE}-then-truncate an intermediate {@code long} would produce, while
     * {@code (byte) 1e30} really does go through {@code int} and lands on {@code -1}.
     */
    private Object narrow(PrimitiveType.Primitive primitive, Operand base, CastExpr cast) {
        @Nullable
        Object value = comparable(base);
        if (primitive == PrimitiveType.Primitive.BOOLEAN) {
            if (value instanceof Boolean bool) {
                return bool;
            }
            throw failure("the cast in '" + node(cast) + "' cannot turn " + describe(base) + " into a boolean");
        }
        if (!isNumeric(value)) {
            throw failure(
                "the cast in '" + node(cast) + "' cannot turn " + describe(base) + " into a " + primitive.asString()
            );
        }
        boolean floating = isFloating(value);
        return switch (primitive) {
            case BYTE -> floating ? (byte) (int) asDouble(value) : (byte) asLong(value);
            case SHORT -> floating ? (short) (int) asDouble(value) : (short) asLong(value);
            case INT -> floating ? (int) asDouble(value) : (int) asLong(value);
            case LONG -> floating ? (long) asDouble(value) : asLong(value);
            case CHAR -> floating ? (char) (int) asDouble(value) : (char) asLong(value);
            case FLOAT -> (float) asDouble(value);
            case DOUBLE -> asDouble(value);
            case BOOLEAN ->
                throw failure("the cast in '" + node(cast) + "' cannot turn " + describe(base) + " into a boolean");
        };
    }

    private boolean instanceOf(Operand operand, Type target, InstanceOfExpr isInstance) {
        String written = typeName(target);
        @Nullable
        Object value = comparable(operand);
        if (value == null) {
            return false;
        }
        if (value instanceof ObjectReference reference) {
            ReferenceType actual = reference.referenceType();
            List<ReferenceType> targets = resolveClasses(written);
            if (targets.isEmpty()) {
                throw failure(
                    "instanceof in '" + node(isInstance) + "' needs '" + written + "' in the debuggee" + noSessionHint()
                );
            }
            for (ReferenceType candidate : targets) {
                if (isSubtypeOf(actual, candidate.name())) {
                    return true;
                }
            }
            return false;
        }
        @Nullable
        String boxed = boxedNameOf(value);
        if (boxed == null) {
            return false;
        }
        for (String candidate : classNames(written)) {
            if (boxedMatches(candidate, boxed)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether {@code type} is {@code targetName} or a subtype of it. Walks the superclass chain and
     * every implemented interface, which is the only honest answer when the target may be an
     * interface the value merely implements.
     */
    private static boolean isSubtypeOf(ReferenceType type, String targetName) {
        if (type.name().equals(targetName)) {
            return true;
        }
        if (type instanceof ArrayType) {
            return targetName.equals("java.lang.Object")
                    || targetName.equals("java.lang.Cloneable")
                    || targetName.equals("java.io.Serializable");
        }
        if (type instanceof ClassType classType) {
            @Nullable
            ClassType superclass = classType.superclass();
            if (superclass != null && isSubtypeOf(superclass, targetName)) {
                return true;
            }
            for (InterfaceType implemented : classType.allInterfaces()) {
                if (isSubtypeOf(implemented, targetName)) {
                    return true;
                }
            }
            return false;
        }
        if (type instanceof InterfaceType interfaceType) {
            for (InterfaceType parent : interfaceType.superinterfaces()) {
                if (isSubtypeOf(parent, targetName)) {
                    return true;
                }
            }
            return false;
        }
        return false;
    }

    // endregion

    // region member access

    private Operand evaluateArrayAccess(ArrayAccessExpr access) {
        Operand base = evaluate(access.getName());
        Operand index = evaluate(access.getIndex());
        if (!(base instanceof Mirror mirror) || !(mirror.value() instanceof ArrayReference array)) {
            throw failure(
                "'" + node(access.getName()) + "' cannot be indexed: it is " + describe(base) + ", not an array"
            );
        }
        @Nullable
        Object position = comparable(index);
        if (!isNumeric(position)) {
            throw failure("the index in '" + node(access) + "' is " + describe(index) + ", not a number");
        }
        int slot = (int) asLong(position);
        if (slot < 0 || slot >= array.length()) {
            throw failure(
                "the index " + slot + " in '" + node(access) + "' is outside the array of length " + array.length()
            );
        }
        return operand(array.getValue(slot));
    }

    private Operand evaluateFieldAccess(FieldAccessExpr access) {
        String name = access.getName().asString();
        Expression scope = access.getScope();
        Operand base;
        try {
            base = evaluate(scope);
        } catch (EvalFailure notAValue) {
            return readStatic(scope, name, notAValue);
        }
        return readMember(base, name, access);
    }

    /**
     * One member of a value: {@code length} of an array, or a field of an object — private fields
     * included, which no compiled snippet could name.
     */
    private Operand readMember(Operand base, String name, Expression source) {
        if (!(base instanceof Mirror mirror)) {
            throw failure(
                "'" + node(source) + "' reads '" + name + "' from " + describe(base)
                        + ", which is not a value in the debuggee"
            );
        }
        if (mirror.value() instanceof ArrayReference array) {
            if ("length".equals(name)) {
                return value(array.length());
            }
            throw failure("an array has no member '" + name + "'; only 'length' and '[index]' are available");
        }
        if (!(mirror.value() instanceof ObjectReference object)) {
            throw failure("'" + name + "' cannot be read from " + describe(base));
        }
        ReferenceType type = object.referenceType();
        @Nullable
        Field field = fieldOf(type, name);
        if (field == null) {
            throw failure("no field '" + name + "' on " + type.name() + "; fields: " + fieldNames(type));
        }
        return operand(readField(object, field));
    }

    /**
     * A member read off a class name rather than a value. The scope is retried as a dotted type
     * name, which is what lets {@code com.foo.Bar.CONSTANT} and a nested class
     * {@code com.foo.Bar.Nested.CONSTANT} both resolve: the inner {@code com.foo.Bar} has no static
     * field {@code Nested}, so it falls through to the textual name and the whole chain is resolved
     * at once.
     */
    private Operand readStatic(Expression scope, String name, EvalFailure notAValue) {
        @Nullable
        String owner = dottedName(scope);
        if (owner == null) {
            throw failure(notAValue.reason());
        }
        List<ReferenceType> owners = resolveClasses(owner);
        if (owners.isEmpty()) {
            throw failure(
                "cannot read '" + name + "': " + notAValue.reason() + ", and no class named '" + owner
                        + "' is loaded in the debuggee" + noSessionHint()
            );
        }
        for (ReferenceType type : owners) {
            @Nullable
            Field field = fieldOf(type, name);
            if (field != null && field.isStatic()) {
                return operand(field.declaringType().getValue(field));
            }
        }
        throw failure("no static field '" + name + "' in '" + owner + "'; static fields: " + staticFieldNames(owners));
    }

    private Operand evaluateName(NameExpr name) {
        String simple = name.getName().asString();
        Map<String, @Nullable Value> locals = locals();
        if (locals.containsKey(simple)) {
            return operand(locals.get(simple));
        }
        @Nullable
        ObjectReference self = thisObject();
        if (self != null) {
            @Nullable
            Field field = fieldOf(self.referenceType(), simple);
            if (field != null) {
                return operand(readField(self, field));
            }
        }
        @Nullable
        ReferenceType declaring = declaringType();
        if (declaring != null) {
            @Nullable
            Field field = fieldOf(declaring, simple);
            if (field != null && field.isStatic()) {
                return operand(field.declaringType().getValue(field));
            }
        }
        if (!resolveClasses(simple).isEmpty()) {
            throw failure(
                "'" + simple + "' names a class, and the interpreter has no value for a class; "
                        + "read a static member of it instead, such as " + simple + ".SOME_FIELD"
            );
        }
        throw failure(
            "no name '" + simple + "' is visible in '" + scopeDescription() + "'; available: " + availableNames()
        );
    }

    private Operand evaluateThis(ThisExpr self) {
        if (self.getTypeName().isPresent()) {
            throw failure(
                "a qualified 'this' ('" + node(self) + "') is not supported; read the enclosing "
                        + "instance through the synthetic field the compiler generated for it"
            );
        }
        @Nullable
        ObjectReference object = thisObject();
        if (object == null) {
            throw failure("'this' has no value here (" + scopeDescription() + ")");
        }
        return new Mirror(object);
    }

    // endregion

    // region method calls

    private Operand evaluateCall(MethodCallExpr call) {
        if (!allowInvoke) {
            throw failure("method calls need allowInvoke");
        }
        String name = call.getName().asString();
        ThreadReference thread = requireThread("a method call");
        List<Operand> arguments = new ArrayList<>();
        for (Expression argument : call.getArguments()) {
            arguments.add(evaluate(argument));
        }
        Subject subject = callSubject(call.getScope().orElse(null), name, call);
        List<Method> candidates = subject.instance() != null
                ? subject.instance().referenceType().methodsByName(name)
                : staticMethods(subject.type(), name);
        if (candidates.isEmpty()) {
            throw failure("no method '" + name + "' on " + subjectName(subject) + "; methods: " + methodNames(subject));
        }
        List<Method> arity = new ArrayList<>();
        for (Method candidate : candidates) {
            if (candidate.argumentTypeNames().size() == arguments.size()) {
                arity.add(candidate);
            }
        }
        if (arity.isEmpty()) {
            throw failure(
                "no overload of '" + name + "' on " + subjectName(subject) + " takes " + arguments.size()
                        + " argument(s); overloads: " + signatures(candidates)
            );
        }
        List<Method> applicable = new ArrayList<>();
        for (Method candidate : arity) {
            if (accepts(candidate, arguments)) {
                applicable.add(candidate);
            }
        }
        if (applicable.isEmpty()) {
            throw failure(
                "no overload of '" + name + "' on " + subjectName(subject) + " accepts (" + argumentTypes(arguments)
                        + "); overloads: " + signatures(arity)
            );
        }
        Method chosen = pickOverload(applicable, arguments, name, subject);
        return invoke(subject, chosen, arguments, thread);
    }

    private Subject callSubject(@Nullable Expression scope, String name, MethodCallExpr call) {
        if (scope == null) {
            @Nullable
            ObjectReference self = thisObject();
            if (self != null) {
                return new Subject(self, null);
            }
            @Nullable
            ReferenceType declaring = declaringType();
            if (declaring != null) {
                return new Subject(null, declaring);
            }
            throw failure("'" + node(call) + "' has no receiver and the expression has no frame");
        }
        Operand base;
        try {
            base = evaluate(scope);
        } catch (EvalFailure notAValue) {
            return staticSubject(scope, name, notAValue);
        }
        if (base instanceof Mirror mirror && mirror.value() instanceof ObjectReference object) {
            return new Subject(object, null);
        }
        throw failure("cannot call '" + name + "' on " + describe(base) + " in '" + node(call) + "'");
    }

    private Subject staticSubject(Expression scope, String name, EvalFailure notAValue) {
        @Nullable
        String owner = dottedName(scope);
        if (owner == null) {
            throw failure(notAValue.reason());
        }
        List<ReferenceType> owners = resolveClasses(owner);
        if (owners.isEmpty()) {
            throw failure(
                "cannot call '" + name + "': " + notAValue.reason() + ", and no class named '" + owner
                        + "' is loaded in the debuggee" + noSessionHint()
            );
        }
        return new Subject(null, owners.get(0));
    }

    private static List<Method> staticMethods(@Nullable ReferenceType type, String name) {
        if (type == null) {
            return List.of();
        }
        List<Method> statics = new ArrayList<>();
        for (Method method : type.methodsByName(name)) {
            if (method.isStatic()) {
                statics.add(method);
            }
        }
        return statics;
    }

    /**
     * Whether one candidate can take these arguments: by arity, then by the JLS widening the
     * parameter allows — a primitive parameter accepts a host scalar that widens into it, and a
     * reference parameter accepts a subtype or a boxed scalar.
     */
    private boolean accepts(Method method, List<Operand> arguments) {
        List<Parameter> parameters = declaredParameters(method);
        for (int i = 0; i < arguments.size(); i++) {
            if (!assignable(arguments.get(i), parameters.get(i))) {
                return false;
            }
        }
        return true;
    }

    private boolean assignable(Operand argument, Parameter parameter) {
        @Nullable
        Object value = comparable(argument);
        if (value == null) {
            return !parameter.primitive();
        }
        if (parameter.primitive()) {
            @Nullable
            String actual = primitiveNameOf(value);
            return actual != null && widensTo(actual, parameter.name());
        }
        if (value instanceof ObjectReference reference) {
            return isSubtypeOf(reference.referenceType(), parameter.name());
        }
        return boxedMatches(parameter.name(), boxedNameOf(value));
    }

    /**
     * Picks the one overload to call. A single candidate wins outright; when several survived the
     * assignability filter an exact signature match is preferred, because {@code f(int)} and
     * {@code f(long)} are not equally good for an {@code int}; anything still tied is reported as
     * ambiguous rather than guessed at.
     */
    private Method pickOverload(List<Method> applicable, List<Operand> arguments, String name, Subject subject) {
        if (applicable.size() == 1) {
            return applicable.get(0);
        }
        List<Method> exact = new ArrayList<>();
        for (Method candidate : applicable) {
            if (exactMatch(candidate, arguments)) {
                exact.add(candidate);
            }
        }
        if (exact.size() == 1) {
            return exact.get(0);
        }
        List<Method> tied = exact.isEmpty() ? applicable : exact;
        throw failure(
            "the call to '" + name + "' on " + subjectName(subject) + " is ambiguous: " + signatures(tied)
                    + " all accept (" + argumentTypes(arguments) + "); cast an argument to pick one"
        );
    }

    private static boolean exactMatch(Method method, List<Operand> arguments) {
        List<Parameter> parameters = declaredParameters(method);
        if (parameters.size() != arguments.size()) {
            return false;
        }
        for (int i = 0; i < arguments.size(); i++) {
            @Nullable
            String actual = parameterName(arguments.get(i));
            if (actual == null || !actual.equals(parameters.get(i).name())) {
                return false;
            }
        }
        return true;
    }

    private Operand invoke(Subject subject, Method method, List<Operand> arguments, ThreadReference thread) {
        List<Parameter> parameters = declaredParameters(method);
        List<Value> values = new ArrayList<>();
        for (int i = 0; i < arguments.size(); i++) {
            values.add(argumentValue(arguments.get(i), parameters.get(i), thread));
        }
        Value result;
        try {
            @Nullable
            ObjectReference instance = subject.instance();
            if (instance != null) {
                result = instance.invokeMethod(thread, method, values, ObjectReference.INVOKE_SINGLE_THREADED);
            } else if (subject.type() instanceof ClassType classType) {
                result = classType.invokeMethod(thread, method, values, ObjectReference.INVOKE_SINGLE_THREADED);
            } else if (subject.type() instanceof InterfaceType interfaceType) {
                result = interfaceType.invokeMethod(thread, method, values, ObjectReference.INVOKE_SINGLE_THREADED);
            } else {
                throw failure("a static call needs a class, and " + subjectName(subject) + " is not one");
            }
        } catch (InvocationException thrown) {
            throw failure("'" + method.name() + "' threw " + exceptionName(thrown) + " in the debuggee");
        } catch (IncompatibleThreadStateException | InvalidTypeException | ClassNotLoadedException failed) {
            throw failure("could not invoke '" + method.name() + "' on " + subjectName(subject) + ": " + failed);
        }
        return operand(result);
    }

    /** The exception's own class name, read off its mirror — the one thing a caller wants back. */
    private static String exceptionName(InvocationException thrown) {
        return thrown.exception().referenceType().name();
    }

    /**
     * One argument as a JDI value. A host scalar is mirrored, a wrapper the parameter wants is
     * boxed and a wrapper standing in for a primitive parameter is unboxed, because JDI's own
     * invocation does no boxing of its own.
     */
    private @Nullable Value argumentValue(Operand argument, Parameter parameter, ThreadReference thread) {
        @Nullable
        Object value = comparable(argument);
        if (value == null) {
            return null;
        }
        if (value instanceof ObjectReference reference) {
            return parameter.primitive() ? unbox(reference, parameter, thread) : reference;
        }
        if (value instanceof String || parameter.primitive()) {
            return mirrorOf(value);
        }
        return box(value, thread);
    }

    private Value box(Object host, ThreadReference thread) {
        @Nullable
        Wrapper wrapper = wrapperOf(host);
        if (wrapper == null) {
            return mirrorOf(host);
        }
        List<ReferenceType> types = resolveClasses(wrapper.typeName());
        for (ReferenceType type : types) {
            if (type instanceof ClassType classType) {
                @Nullable
                Method valueOf = classType.concreteMethodByName("valueOf", wrapper.valueOfSignature());
                if (valueOf != null) {
                    try {
                        return classType.invokeMethod(
                            thread,
                            valueOf,
                            List.of(mirrorOf(host)),
                            ObjectReference.INVOKE_SINGLE_THREADED
                        );
                    } catch (InvocationException | IncompatibleThreadStateException | InvalidTypeException
                            | ClassNotLoadedException failed) {
                        throw failure(
                            "could not box " + describe(host) + " into " + wrapper.typeName() + ": " + failed
                        );
                    }
                }
            }
        }
        throw failure(
            "cannot box " + describe(host) + " into " + wrapper.typeName() + ": the debuggee has not loaded it"
        );
    }

    private Value unbox(ObjectReference boxed, Parameter parameter, ThreadReference thread) {
        @Nullable
        Wrapper wrapper = wrapperOfPrimitive(parameter.name());
        String methodName = wrapper == null ? parameter.name() + "Value" : wrapper.unboxMethod();
        for (Method candidate : boxed.referenceType().methodsByName(methodName)) {
            if (candidate.isStatic() || !candidate.argumentTypeNames().isEmpty()) {
                continue;
            }
            try {
                return boxed.invokeMethod(thread, candidate, List.<Value>of(), ObjectReference.INVOKE_SINGLE_THREADED);
            } catch (InvocationException | IncompatibleThreadStateException | InvalidTypeException
                    | ClassNotLoadedException failed) {
                throw failure(
                    "could not unbox a " + boxed.referenceType().name() + " to " + parameter.name() + ": " + failed
                );
            }
        }
        throw failure(
            "cannot unbox a " + boxed.referenceType().name() + " to " + parameter.name() + ": it has no " + methodName
                    + " method"
        );
    }

    // endregion

    // region the debuggee's values

    /**
     * The connection a mirror needs. Without a thread there is no target VM at all — the mode a
     * context-free expression runs in — and the message says which operation needed one.
     */
    private ThreadReference requireThread(String what) {
        if (thread == null) {
            throw failure(what + " needs a session; the expression is being evaluated without one");
        }
        return thread;
    }

    /**
     * Wraps a computed host value: mirrored into the debuggee when a session exists, so a later
     * member access or argument still sees a real value, and kept detached otherwise.
     */
    private Operand value(@Nullable Object host) {
        if (host == null) {
            return new Scalar(null);
        }
        if (thread == null) {
            return new Scalar(host);
        }
        return new Mirror(mirrorOf(host));
    }

    private Value mirrorOf(Object host) {
        VirtualMachine vm = requireThread("creating a value").virtualMachine();
        if (host instanceof Boolean bool) {
            return vm.mirrorOf(bool);
        }
        if (host instanceof Byte single) {
            return vm.mirrorOf(single);
        }
        if (host instanceof Character character) {
            return vm.mirrorOf(character);
        }
        if (host instanceof Short small) {
            return vm.mirrorOf(small);
        }
        if (host instanceof Integer integer) {
            return vm.mirrorOf(integer);
        }
        if (host instanceof Long wide) {
            return vm.mirrorOf(wide);
        }
        if (host instanceof Float single) {
            return vm.mirrorOf(single);
        }
        if (host instanceof Double wide) {
            return vm.mirrorOf(wide);
        }
        if (host instanceof String text) {
            return vm.mirrorOf(text);
        }
        throw failure("the interpreter has no mirror for a " + host.getClass().getName() + " value");
    }

    private Operand operand(@Nullable Value value) {
        if (value == null || value instanceof VoidValue) {
            return new Scalar(null);
        }
        return new Mirror(value);
    }

    /**
     * The comparable form of an operand: a host scalar for everything the interpreter computes
     * itself, the unwrapped host scalar behind a primitive mirror, and the mirror itself for a
     * reference — which is what keeps {@code ==} on two objects a reference comparison.
     */
    private static @Nullable Object comparable(Operand operand) {
        if (operand instanceof Scalar scalar) {
            return scalar.value();
        }
        Value value = ((Mirror) operand).value();
        if (value instanceof PrimitiveValue primitive) {
            return hostValue(primitive);
        }
        return value;
    }

    private static Object hostValue(PrimitiveValue value) {
        if (value instanceof BooleanValue bool) {
            return bool.value();
        }
        if (value instanceof ByteValue single) {
            return single.byteValue();
        }
        if (value instanceof CharValue character) {
            return character.charValue();
        }
        if (value instanceof ShortValue small) {
            return small.shortValue();
        }
        if (value instanceof IntegerValue integer) {
            return integer.intValue();
        }
        if (value instanceof LongValue wide) {
            return wide.longValue();
        }
        if (value instanceof FloatValue single) {
            return single.floatValue();
        }
        if (value instanceof DoubleValue wide) {
            return wide.doubleValue();
        }
        return value.type().name();
    }

    private static @Nullable Field fieldOf(ReferenceType type, String name) {
        @Nullable
        Field visible = type.fieldByName(name);
        if (visible != null) {
            return visible;
        }
        for (Field field : type.allFields()) {
            if (field.name().equals(name)) {
                return field;
            }
        }
        return null;
    }

    private static @Nullable Value readField(ObjectReference object, Field field) {
        if (field.isStatic()) {
            return field.declaringType().getValue(field);
        }
        return object.getValue(field);
    }

    /**
     * The classes a written name may denote. A nested type is written with dots in an expression
     * but carries a {@code $} in the debuggee, so every position where an upper-case identifier
     * starts is also offered; a bare name is offered under {@code java.lang} too, because that is
     * where {@code String} and friends are and an expression rarely spells them out.
     */
    private static List<String> classNames(String name) {
        List<String> candidates = new ArrayList<>();
        candidates.add(name);
        int dot = name.indexOf('.');
        while (dot >= 0 && dot + 1 < name.length()) {
            if (Character.isUpperCase(name.charAt(dot + 1))) {
                String nested = name.substring(0, dot) + '$' + name.substring(dot + 1);
                if (!candidates.contains(nested)) {
                    candidates.add(nested);
                }
            }
            dot = name.indexOf('.', dot + 1);
        }
        if (!name.contains(".")) {
            candidates.add("java.lang." + name);
        }
        return candidates;
    }

    private List<ReferenceType> resolveClasses(String name) {
        if (thread == null) {
            return List.of();
        }
        VirtualMachine vm = thread.virtualMachine();
        List<ReferenceType> found = new ArrayList<>();
        for (String candidate : classNames(name)) {
            for (ReferenceType type : vm.classesByName(candidate)) {
                if (!containsType(found, type.name())) {
                    found.add(type);
                }
            }
        }
        return found;
    }

    private static boolean containsType(List<ReferenceType> types, String name) {
        for (ReferenceType type : types) {
            if (type.name().equals(name)) {
                return true;
            }
        }
        return false;
    }

    /** The dotted name a scope spells, or null when the scope is anything but names and dots. */
    private static @Nullable String dottedName(Expression expression) {
        if (expression instanceof NameExpr name) {
            return name.getName().asString();
        }
        if (expression instanceof FieldAccessExpr access) {
            @Nullable
            String scope = dottedName(access.getScope());
            return scope == null ? null : scope + "." + access.getName().asString();
        }
        return null;
    }

    private static String typeName(Type type) {
        if (type.isClassOrInterfaceType()) {
            return type.asClassOrInterfaceType().getNameWithScope();
        }
        return type.asString();
    }

    // endregion

    // region the frame

    private Map<String, @Nullable Value> locals() {
        if (visibleLocals != null) {
            return visibleLocals;
        }
        Map<String, @Nullable Value> byName = new LinkedHashMap<>();
        if (frame != null) {
            try {
                List<LocalVariable> variables = frame.visibleVariables();
                Map<LocalVariable, Value> values = frame.getValues(variables);
                for (LocalVariable variable : variables) {
                    byName.put(variable.name(), values.get(variable));
                }
            } catch (AbsentInformationException | InvalidStackFrameException ignored) {
                // No variable table, or the frame went away: the expression still reaches `this`
                // and the static members of the declaring type.
            }
        }
        visibleLocals = byName;
        return visibleLocals;
    }

    private @Nullable ObjectReference thisObject() {
        return frame == null ? null : frame.thisObject();
    }

    private @Nullable ReferenceType declaringType() {
        return frame == null ? null : frame.location().declaringType();
    }

    private String scopeDescription() {
        if (frame == null) {
            return "an expression with no frame";
        }
        return frame.location().declaringType().name() + "." + frame.location().method().name();
    }

    private String availableNames() {
        Map<String, @Nullable Value> locals = locals();
        if (locals.isEmpty()) {
            return frame == null ? "(no frame, so no names are in scope)" : "(no visible locals)";
        }
        List<String> names = new ArrayList<>(locals.keySet());
        if (names.size() > maxListedNames) {
            return String.join(", ", names.subList(0, maxListedNames)) + ", … (" + names.size() + " total)";
        }
        return String.join(", ", names);
    }

    // endregion

    // region messages

    private String noSessionHint() {
        return thread == null ? " (a class name is resolved through the target VM, so this needs a session)" : "";
    }

    private static EvalFailure failure(String reason) {
        return new EvalFailure(reason);
    }

    /** The offending node, printed back so the caller can see which part of the expression failed. */
    private static String node(Expression expression) {
        String text;
        try {
            text = expression.toString().replace('\n', ' ').trim();
        } catch (RuntimeException unprintable) {
            text = expression.getClass().getSimpleName();
        }
        return text.length() <= maxNodeText ? text : text.substring(0, maxNodeText) + "…";
    }

    private static String describe(Operand operand) {
        if (operand instanceof Mirror mirror) {
            return "a value of type " + mirror.value().type().name();
        }
        return describe(((Scalar) operand).value());
    }

    private static String describe(@Nullable Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof String) {
            return "a string";
        }
        if (value instanceof Boolean) {
            return "a boolean";
        }
        if (value instanceof Character) {
            return "a char";
        }
        if (value instanceof Byte) {
            return "a byte";
        }
        if (value instanceof Short) {
            return "a short";
        }
        if (value instanceof Integer) {
            return "an int";
        }
        if (value instanceof Long) {
            return "a long";
        }
        if (value instanceof Float) {
            return "a float";
        }
        if (value instanceof Double) {
            return "a double";
        }
        return "a " + value.getClass().getName();
    }

    private static String subjectName(Subject subject) {
        @Nullable
        ObjectReference instance = subject.instance();
        if (instance != null) {
            return instance.referenceType().name();
        }
        @Nullable
        ReferenceType type = subject.type();
        return type == null ? "an unknown receiver" : type.name();
    }

    private static String fieldNames(ReferenceType type) {
        List<String> names = new ArrayList<>();
        for (Field field : type.allFields()) {
            if (names.size() >= maxListedMembers) {
                break;
            }
            if (!field.isSynthetic()) {
                names.add(field.name());
            }
        }
        return names.isEmpty() ? "none" : String.join(", ", names);
    }

    private static String staticFieldNames(List<ReferenceType> types) {
        List<String> names = new ArrayList<>();
        for (ReferenceType type : types) {
            for (Field field : type.allFields()) {
                if (names.size() >= maxListedMembers) {
                    return String.join(", ", names) + ", …";
                }
                if (field.isStatic() && !field.isSynthetic()) {
                    names.add(field.name());
                }
            }
        }
        return names.isEmpty() ? "none" : String.join(", ", names);
    }

    private static String methodNames(Subject subject) {
        @Nullable
        ReferenceType type = subject.instance() != null ? subject.instance().referenceType() : subject.type();
        if (type == null) {
            return "none";
        }
        List<String> names = new ArrayList<>();
        for (Method method : type.methods()) {
            if (names.size() >= maxListedMembers) {
                return String.join(", ", names) + ", …";
            }
            if (!method.isStatic() || subject.instance() == null) {
                names.add(method.name());
            }
        }
        return names.isEmpty() ? "none" : String.join(", ", names);
    }

    private static String signatures(List<Method> methods) {
        List<String> rendered = new ArrayList<>();
        for (Method method : methods) {
            if (rendered.size() >= maxListedSignatures) {
                rendered.add("…");
                break;
            }
            rendered.add(method.name() + "(" + String.join(", ", method.argumentTypeNames()) + ")");
        }
        return String.join(", ", rendered);
    }

    private static String argumentTypes(List<Operand> arguments) {
        List<String> names = new ArrayList<>();
        for (Operand argument : arguments) {
            @Nullable
            String name = parameterName(argument);
            names.add(name == null ? "null" : name);
        }
        return String.join(", ", names);
    }

    /** The exact type name an argument presents to overload resolution. */
    private static @Nullable String parameterName(Operand operand) {
        if (operand instanceof Mirror mirror) {
            return mirror.value().type().name();
        }
        @Nullable
        Object value = ((Scalar) operand).value();
        if (value == null) {
            return null;
        }
        @Nullable
        String primitive = primitiveNameOf(value);
        return primitive == null ? boxedNameOf(value) : primitive;
    }

    /**
     * The parameters a candidate declares. The loaded types are the good source, because they tell
     * a boxed {@code java.lang.Integer} from an {@code int}; when the debuggee has not loaded one of
     * them the names still do, and a name is enough to tell a primitive from a reference — which is
     * the one decision the boxing of an argument turns on.
     */
    private static List<Parameter> declaredParameters(Method method) {
        @Nullable
        List<Parameter> loaded = parameterTypes(method);
        if (loaded != null) {
            return loaded;
        }
        List<Parameter> parameters = new ArrayList<>();
        for (String name : method.argumentTypeNames()) {
            parameters.add(new Parameter(name, isPrimitiveName(name)));
        }
        return parameters;
    }

    /** The parameter types of a candidate, or null when the debuggee never loaded them. */
    private static @Nullable List<Parameter> parameterTypes(Method method) {
        try {
            List<Parameter> parameters = new ArrayList<>();
            for (var type : method.argumentTypes()) {
                String name = type.name();
                parameters.add(new Parameter(name, isPrimitiveName(name)));
            }
            return parameters;
        } catch (ClassNotLoadedException notLoaded) {
            return null;
        }
    }

    // endregion

    // region scalars

    private static boolean isPrimitiveName(String name) {
        return switch (name) {
            case "boolean", "byte", "char", "short", "int", "long", "float", "double" -> true;
            default -> false;
        };
    }

    private static boolean isNumeric(@Nullable Object value) {
        return value instanceof Number || value instanceof Character;
    }

    private static boolean isFloating(@Nullable Object value) {
        return value instanceof Float || value instanceof Double;
    }

    private static boolean isTextLike(@Nullable Object value) {
        return value instanceof String || value instanceof StringReference;
    }

    private static double asDouble(@Nullable Object value) {
        return value instanceof Character character ? character : ((Number) value).doubleValue();
    }

    private static long asLong(@Nullable Object value) {
        return value instanceof Character character ? character : ((Number) value).longValue();
    }

    private static boolean widensTo(String actual, String target) {
        if (actual.equals(target)) {
            return true;
        }
        return switch (actual) {
            case "byte" -> target.equals("short")
                    || target.equals("int")
                    || target.equals("long")
                    || target.equals("float")
                    || target.equals("double");
            case "short", "char" ->
                target.equals("int") || target.equals("long") || target.equals("float") || target.equals("double");
            case "int" -> target.equals("long") || target.equals("float") || target.equals("double");
            case "long" -> target.equals("float") || target.equals("double");
            case "float" -> target.equals("double");
            default -> false;
        };
    }

    private static Object promoted(Object value) {
        if (value instanceof Long || value instanceof Float || value instanceof Double) {
            return value;
        }
        return (int) asLong(value);
    }

    private static Object negate(Object value) {
        if (value instanceof Double wide) {
            return -wide;
        }
        if (value instanceof Float single) {
            return -single;
        }
        if (value instanceof Long wide) {
            return -wide;
        }
        return -(int) asLong(value);
    }

    private static Object complement(Object value) {
        if (value instanceof Long wide) {
            return ~wide;
        }
        return ~(int) asLong(value);
    }

    private boolean booleanOf(Operand operand, Expression source) {
        @Nullable
        Object value = comparable(operand);
        if (value instanceof Boolean bool) {
            return bool;
        }
        throw failure("'" + node(source) + "' needs a boolean, and " + describe(operand) + " is not one");
    }

    /**
     * One side of a {@code +} as text. A string contributes its own characters; anything else
     * contributes the renderer's JSON, because calling the value's own {@code toString} would be
     * an invocation this tier must not hide behind a plain {@code +}.
     */
    private static String concat(@Nullable Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof String text) {
            return text;
        }
        if (value instanceof StringReference text) {
            return text.value();
        }
        if (value instanceof Value mirror) {
            return ValueRenderer.render(mirror, false).toString();
        }
        return String.valueOf(value);
    }

    private static String textOf(Object value) {
        if (value instanceof StringReference text) {
            return text.value();
        }
        return String.valueOf(value);
    }

    private static @Nullable String primitiveNameOf(@Nullable Object value) {
        if (value instanceof Boolean) {
            return "boolean";
        }
        if (value instanceof Byte) {
            return "byte";
        }
        if (value instanceof Character) {
            return "char";
        }
        if (value instanceof Short) {
            return "short";
        }
        if (value instanceof Integer) {
            return "int";
        }
        if (value instanceof Long) {
            return "long";
        }
        if (value instanceof Float) {
            return "float";
        }
        if (value instanceof Double) {
            return "double";
        }
        return null;
    }

    private static @Nullable String boxedNameOf(@Nullable Object value) {
        if (value instanceof String) {
            return "java.lang.String";
        }
        @Nullable
        Wrapper wrapper = wrapperOf(value);
        return wrapper == null ? null : wrapper.typeName();
    }

    private static @Nullable Wrapper wrapperOf(@Nullable Object host) {
        if (host == null) {
            return null;
        }
        return switch (host) {
            case Boolean ignored -> new Wrapper("java.lang.Boolean", "(Z)Ljava/lang/Boolean;", "booleanValue");
            case Byte ignored -> new Wrapper("java.lang.Byte", "(B)Ljava/lang/Byte;", "byteValue");
            case Character ignored -> new Wrapper("java.lang.Character", "(C)Ljava/lang/Character;", "charValue");
            case Short ignored -> new Wrapper("java.lang.Short", "(S)Ljava/lang/Short;", "shortValue");
            case Integer ignored -> new Wrapper("java.lang.Integer", "(I)Ljava/lang/Integer;", "intValue");
            case Long ignored -> new Wrapper("java.lang.Long", "(J)Ljava/lang/Long;", "longValue");
            case Float ignored -> new Wrapper("java.lang.Float", "(F)Ljava/lang/Float;", "floatValue");
            case Double ignored -> new Wrapper("java.lang.Double", "(D)Ljava/lang/Double;", "doubleValue");
            default -> null;
        };
    }

    private static @Nullable Wrapper wrapperOfPrimitive(String primitiveName) {
        return switch (primitiveName) {
            case "boolean" -> new Wrapper("java.lang.Boolean", "(Z)Ljava/lang/Boolean;", "booleanValue");
            case "byte" -> new Wrapper("java.lang.Byte", "(B)Ljava/lang/Byte;", "byteValue");
            case "char" -> new Wrapper("java.lang.Character", "(C)Ljava/lang/Character;", "charValue");
            case "short" -> new Wrapper("java.lang.Short", "(S)Ljava/lang/Short;", "shortValue");
            case "int" -> new Wrapper("java.lang.Integer", "(I)Ljava/lang/Integer;", "intValue");
            case "long" -> new Wrapper("java.lang.Long", "(J)Ljava/lang/Long;", "longValue");
            case "float" -> new Wrapper("java.lang.Float", "(F)Ljava/lang/Float;", "floatValue");
            case "double" -> new Wrapper("java.lang.Double", "(D)Ljava/lang/Double;", "doubleValue");
            default -> null;
        };
    }

    /**
     * Whether a host scalar's wrapper is assignable to a parameter's type. A host scalar has no
     * mirror to walk, so the shape of the wrapper classes — all final, all implementing
     * {@code Comparable} and {@code Serializable} — is what the answer is read off.
     */
    private static boolean boxedMatches(String targetName, @Nullable String boxedName) {
        if (boxedName == null) {
            return false;
        }
        if (targetName.equals(boxedName) || targetName.equals("java.lang.Object")) {
            return true;
        }
        if (targetName.equals("java.lang.Comparable") || targetName.equals("java.io.Serializable")) {
            return true;
        }
        if (targetName.equals("java.lang.CharSequence")) {
            return boxedName.equals("java.lang.String");
        }
        if (targetName.equals("java.lang.Number")) {
            return switch (boxedName) {
                case "java.lang.Byte", "java.lang.Short", "java.lang.Integer", "java.lang.Long", "java.lang.Float",
                        "java.lang.Double" ->
                    true;
                default -> false;
            };
        }
        return false;
    }

    // endregion

    // region the outcome

    /**
     * Renders the result through the one owner of the JSON shape. A mirror goes to
     * {@link ValueRenderer#render} and a detached scalar — which only a session-free evaluation
     * produces — to {@link ValueRenderer#renderObject}, whose branches emit exactly the same JSON
     * for the same value; the null literal is the one case they agree on by hand.
     */
    private static JsonElement render(Operand operand) {
        if (operand instanceof Mirror mirror) {
            return ValueRenderer.render(mirror.value(), false);
        }
        @Nullable
        Object value = ((Scalar) operand).value();
        if (value == null) {
            return ValueRenderer.render(null, false);
        }
        return ValueRenderer.renderObject(value);
    }

    // endregion
}
