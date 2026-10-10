package dev.vfyjxf.cloudlib.uitest.agent.eval;

import java.util.Optional;

/**
 * Renders a JVM generic signature ({@code Ljava/util/List<Ljava/lang/String;>;}) as Java source
 * text ({@code java.util.List<java.lang.String>}). The snippet compiler prefers this over the
 * erased type name for captured parameters, because javac's lambda parameter inference needs the
 * real type arguments — {@code List} raw would make {@code list.stream().filter(x -> ...)} infer
 * {@code x} as {@code Object}. Anything outside the supported subset (type variables, malformed
 * input) yields empty and the caller falls back to the erased name.
 */
final class TypeSignatures {

    private TypeSignatures() {}

    /** The source text for a field or local variable signature, or empty to use the erased name. */
    static Optional<String> toSource(String signature) {
        Parser parser = new Parser(signature);
        StringBuilder out = new StringBuilder();
        if (!parser.fieldType(out) || parser.hasMore()) {
            return Optional.empty();
        }
        return Optional.of(out.toString());
    }

    private static final class Parser {
        private final String text;
        private int pos;

        Parser(String text) {
            this.text = text;
        }

        boolean hasMore() {
            return pos < text.length();
        }

        private char peek() {
            return text.charAt(pos);
        }

        boolean fieldType(StringBuilder out) {
            if (!hasMore()) {
                return false;
            }
            char c = peek();
            if (c == 'L') {
                return classType(out);
            }
            if (c == '[') {
                pos++;
                StringBuilder element = new StringBuilder();
                if (!fieldType(element)) {
                    return false;
                }
                out.append(element).append("[]");
                return true;
            }
            String primitive = switch (c) {
                case 'B' -> "byte";
                case 'C' -> "char";
                case 'D' -> "double";
                case 'F' -> "float";
                case 'I' -> "int";
                case 'J' -> "long";
                case 'S' -> "short";
                case 'Z' -> "boolean";
                default -> null;
            };
            if (primitive == null) {
                return false;
            }
            pos++;
            out.append(primitive);
            return true;
        }

        private boolean classType(StringBuilder out) {
            pos++; // 'L'
            StringBuilder name = new StringBuilder();
            while (hasMore() && peek() != ';' && peek() != '<') {
                char c = text.charAt(pos++);
                name.append(c == '/' ? '.' : c);
            }
            if (!hasMore()) {
                return false;
            }
            // Inner classes: Outer$Inner becomes Outer.Inner for source.
            out.append(name.toString().replace('$', '.'));
            if (peek() == '<') {
                pos++;
                out.append('<');
                boolean first = true;
                while (hasMore() && peek() != '>') {
                    if (!first) {
                        out.append(", ");
                    }
                    first = false;
                    if (!typeArgument(out)) {
                        return false;
                    }
                }
                if (!hasMore()) {
                    return false;
                }
                pos++; // '>'
                out.append('>');
            }
            if (peek() != ';') {
                return false;
            }
            pos++;
            return true;
        }

        private boolean typeArgument(StringBuilder out) {
            char c = peek();
            if (c == '*') {
                pos++;
                out.append('?');
                return true;
            }
            if (c == '+' || c == '-') {
                pos++;
                out.append(c == '+' ? "? extends " : "? super ");
                return fieldType(out);
            }
            if (c == 'T') {
                return false; // type variables are unnameable in a snippet; caller falls back
            }
            return fieldType(out);
        }
    }
}
