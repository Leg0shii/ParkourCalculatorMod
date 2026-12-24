package de.legoshi.parkourcalc.core.routesearch;

import java.lang.reflect.Constructor;
import java.util.function.Supplier;

final class RouteParts {

    private RouteParts() {
    }

    static <T> Supplier<T> named(String name, Class<T> kind) {
        String own = RouteParts.class.getName();
        try {
            Constructor<? extends T> made = Class.forName(name.indexOf('.') < 0 ? own.substring(0, own.lastIndexOf('.') + 1) + name : name).asSubclass(kind).getDeclaredConstructor();
            made.setAccessible(true);
            return () -> {
                try {
                    return made.newInstance();
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            };
        } catch (ReflectiveOperationException e) {
            return () -> {
                throw new IllegalArgumentException("no " + kind.getSimpleName() + " " + name + ": " + e);
            };
        }
    }
}
