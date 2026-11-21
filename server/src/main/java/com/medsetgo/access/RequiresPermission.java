package com.medsetgo.access;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares what a customer API needs. The caller must hold at least one of the
 * listed permissions; an empty list means any signed-in customer user.
 *
 * Customer APIs are deny-by-default: a handler without this annotation (on the
 * method or its class) is refused, so a new endpoint cannot ship unguarded.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
public @interface RequiresPermission {

    Permission[] value() default {};
}
