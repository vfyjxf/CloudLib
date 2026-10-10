package dev.vfyjxf.cloudlib.uitest.agent.eval;

/**
 * Defines compiled snippet classes into this JVM. A plain child loader whose parent is the class
 * loader of the frame the expression is evaluated against, so a snippet sees exactly what that
 * frame's class sees — including the transformed Minecraft classes, which no classpath the JDK
 * compiler knows about could provide at define time. One loader per parent keeps every snippet of
 * one debugging session in one runtime package space; the loader cache lives in
 * {@link EvalSnippetCompiler}.
 */
final class EvalClassLoader extends ClassLoader {

    EvalClassLoader(ClassLoader parent) {
        super(parent);
    }

    Class<?> define(String binaryName, byte[] bytes) {
        return defineClass(binaryName, bytes, 0, bytes.length);
    }
}
