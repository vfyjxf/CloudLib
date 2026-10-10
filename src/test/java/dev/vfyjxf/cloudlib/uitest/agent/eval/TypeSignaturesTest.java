package dev.vfyjxf.cloudlib.uitest.agent.eval;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Signature-to-source rendering: the generic path, the erased fallbacks and the refusals. */
class TypeSignaturesTest {

    @Test
    void plainClass() {
        assertEquals(Optional.of("java.lang.String"), TypeSignatures.toSource("Ljava/lang/String;"));
    }

    @Test
    void parameterizedClass() {
        assertEquals(
            Optional.of("java.util.List<java.lang.String>"),
            TypeSignatures.toSource("Ljava/util/List<Ljava/lang/String;>;")
        );
    }

    @Test
    void nestedGenericsAndInnerClasses() {
        assertEquals(
            Optional.of("java.util.Map<java.lang.String, java.util.List<net.minecraft.world.item.Item>>"),
            TypeSignatures
                    .toSource("Ljava/util/Map<Ljava/lang/String;Ljava/util/List<Lnet/minecraft/world/item/Item;>;>;")
        );
        assertEquals(
            Optional.of("java.util.Map.Entry<java.lang.String, java.lang.Integer>"),
            TypeSignatures.toSource("Ljava/util/Map$Entry<Ljava/lang/String;Ljava/lang/Integer;>;")
        );
    }

    @Test
    void wildcards() {
        assertEquals(
            Optional.of("java.util.List<? extends java.lang.Number>"),
            TypeSignatures.toSource("Ljava/util/List<+Ljava/lang/Number;>;")
        );
        assertEquals(
            Optional.of("java.util.List<? super java.lang.Number>"),
            TypeSignatures.toSource("Ljava/util/List<-Ljava/lang/Number;>;")
        );
        assertEquals(Optional.of("java.util.List<?>"), TypeSignatures.toSource("Ljava/util/List<*>;"));
    }

    @Test
    void arraysAndPrimitives() {
        assertEquals(Optional.of("int[]"), TypeSignatures.toSource("[I"));
        assertEquals(Optional.of("java.lang.String[][]"), TypeSignatures.toSource("[[Ljava/lang/String;"));
        assertEquals(Optional.of("long"), TypeSignatures.toSource("J"));
    }

    @Test
    void typeVariablesFallBack() {
        assertTrue(TypeSignatures.toSource("TT;").isEmpty());
        assertTrue(TypeSignatures.toSource("Ljava/util/List<TT;>;").isEmpty());
        assertTrue(TypeSignatures.toSource("garbage").isEmpty());
        assertTrue(TypeSignatures.toSource("Ljava/util/List<").isEmpty());
    }
}
