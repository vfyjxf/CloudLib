package dev.vfyjxf.cirrus.testutil;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Test fixture: the exemption annotation the consuming project ships. */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
public @interface AllowWeakTest {

    String reason();

    String[] rules() default {};
}
