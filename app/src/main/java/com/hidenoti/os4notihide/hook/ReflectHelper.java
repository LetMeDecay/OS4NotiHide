package com.hidenoti.os4notihide.hook;

import androidx.annotation.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public final class ReflectHelper {
    private ReflectHelper() {
    }

    private static final ConcurrentHashMap<FieldKey, Optional<Field>> FIELD_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<MethodKey, Optional<Method>> METHOD_CACHE = new ConcurrentHashMap<>();

    private static final class FieldKey {
        final Class<?> clazz;
        final String name;
        final int hash;

        FieldKey(Class<?> clazz, String name) {
            this.clazz = clazz;
            this.name = name;
            this.hash = Objects.hash(clazz, name);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof FieldKey other)) return false;
            return Objects.equals(clazz, other.clazz) && Objects.equals(name, other.name);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    private static final class MethodKey {
        final Class<?> clazz;
        final String name;
        final Class<?>[] params;
        final boolean exact;
        final int hash;

        MethodKey(Class<?> clazz, String name, Class<?>[] params, boolean exact) {
            this.clazz = clazz;
            this.name = name;
            this.params = params;
            this.exact = exact;
            this.hash = 31 * Objects.hash(clazz, name, exact) + Arrays.hashCode(params);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof MethodKey other)) return false;
            return exact == other.exact
                    && Objects.equals(clazz, other.clazz)
                    && Objects.equals(name, other.name)
                    && Arrays.equals(params, other.params);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    public static Class<?> findClass(String className, @Nullable ClassLoader classLoader) {
        ClassLoader loader = classLoader != null ? classLoader : ReflectHelper.class.getClassLoader();
        try {
            return Class.forName(className, false, loader);
        } catch (ClassNotFoundException e) {
            throw new RuntimeException("Class not found: " + className, e);
        }
    }

    @Nullable
    public static Class<?> findClassIfExists(String className, @Nullable ClassLoader classLoader) {
        ClassLoader loader = classLoader != null ? classLoader : ReflectHelper.class.getClassLoader();
        try {
            return Class.forName(className, false, loader);
        } catch (ClassNotFoundException e) {
            return null;
        }
    }

    @Nullable
    public static Field findFieldIfExists(Class<?> clazz, String fieldName) {
        FieldKey key = new FieldKey(clazz, fieldName);
        return FIELD_CACHE.computeIfAbsent(key, k -> {
            Class<?> current = k.clazz;
            while (current != null) {
                try {
                    Field f = current.getDeclaredField(k.name);
                    f.setAccessible(true);
                    return Optional.of(f);
                } catch (NoSuchFieldException ignored) {
                    current = current.getSuperclass();
                }
            }
            return Optional.empty();
        }).orElse(null);
    }

    public static Field findField(Class<?> clazz, String fieldName) {
        Field field = findFieldIfExists(clazz, fieldName);
        if (field == null) {
            throw new NoSuchFieldError(clazz.getName() + "#" + fieldName);
        }
        return field;
    }

    @Nullable
    public static Object getObjectFieldIfExists(@Nullable Object obj, String fieldName) {
        if (obj == null) return null;
        Field f = findFieldIfExists(obj.getClass(), fieldName);
        if (f == null) return null;
        try {
            return f.get(obj);
        } catch (IllegalAccessException e) {
            return null;
        }
    }

    public static Object getObjectField(Object obj, String fieldName) {
        try {
            return findField(obj.getClass(), fieldName).get(obj);
        } catch (IllegalAccessException e) {
            throw new IllegalAccessError(e.getMessage());
        }
    }

    public static boolean getBooleanField(Object obj, String fieldName) {
        try {
            return findField(obj.getClass(), fieldName).getBoolean(obj);
        } catch (IllegalAccessException e) {
            throw new IllegalAccessError(e.getMessage());
        }
    }

    @Nullable
    public static Boolean getBooleanFieldIfExists(@Nullable Object obj, String fieldName) {
        Object val = getObjectFieldIfExists(obj, fieldName);
        return val instanceof Boolean b ? b : null;
    }

    public static int getIntField(Object obj, String fieldName) {
        Object val = getObjectField(obj, fieldName);
        if (val instanceof Number number) {
            return number.intValue();
        }
        throw new IllegalArgumentException("Field " + fieldName + " is not numeric: " + val);
    }

    public static int getIntFieldOrDefault(@Nullable Object obj, String fieldName, int defaultValue) {
        Object val = getObjectFieldIfExists(obj, fieldName);
        return val instanceof Number number ? number.intValue() : defaultValue;
    }

    public static void setObjectField(Object obj, String fieldName, @Nullable Object value) {
        try {
            findField(obj.getClass(), fieldName).set(obj, value);
        } catch (IllegalAccessException e) {
            throw new IllegalAccessError(e.getMessage());
        }
    }

    public static boolean setObjectFieldIfExists(@Nullable Object obj, String fieldName, @Nullable Object value) {
        if (obj == null) return false;
        Field f = findFieldIfExists(obj.getClass(), fieldName);
        if (f == null) return false;
        try {
            f.set(obj, value);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static Object getStaticObjectField(Class<?> clazz, String fieldName) {
        try {
            return findField(clazz, fieldName).get(null);
        } catch (IllegalAccessException e) {
            throw new IllegalAccessError(e.getMessage());
        }
    }

    @Nullable
    public static Object getStaticObjectFieldIfExists(@Nullable Class<?> clazz, String fieldName) {
        if (clazz == null) return null;
        Field f = findFieldIfExists(clazz, fieldName);
        if (f == null) return null;
        try {
            return f.get(null);
        } catch (Throwable t) {
            return null;
        }
    }

    public static Method findMethodExact(Class<?> clazz, String methodName, Class<?>... parameterTypes) {
        MethodKey key = new MethodKey(clazz, methodName, parameterTypes, true);
        return METHOD_CACHE.computeIfAbsent(key, k -> {
            Class<?> current = k.clazz;
            boolean considerPrivate = true;
            while (current != null) {
                try {
                    Method m = current.getDeclaredMethod(k.name, k.params);
                    if (considerPrivate || !Modifier.isPrivate(m.getModifiers())) {
                        m.setAccessible(true);
                        return Optional.of(m);
                    }
                } catch (NoSuchMethodException ignored) {
                }
                considerPrivate = false;
                current = current.getSuperclass();
            }
            return Optional.empty();
        }).orElseThrow(() -> new NoSuchMethodError(clazz.getName() + "#" + methodName + Arrays.toString(parameterTypes)));
    }

    @Nullable
    public static Method findMethodBestMatchIfExists(Class<?> clazz, String methodName, Class<?>... argTypes) {
        try {
            return findMethodExact(clazz, methodName, argTypes);
        } catch (NoSuchMethodError ignored) {
        }

        MethodKey key = new MethodKey(clazz, methodName, argTypes, false);
        return METHOD_CACHE.computeIfAbsent(key, k -> {
            Method bestMatch = null;
            int bestScore = Integer.MIN_VALUE;
            Class<?> current = k.clazz;
            boolean considerPrivate = true;

            while (current != null) {
                for (Method candidate : current.getDeclaredMethods()) {
                    if (!considerPrivate && Modifier.isPrivate(candidate.getModifiers())) {
                        continue;
                    }
                    if (!candidate.getName().equals(k.name)) {
                        continue;
                    }
                    int score = matchScore(k.params, candidate.getParameterTypes());
                    if (score >= 0 && (bestMatch == null || score > bestScore)) {
                        bestMatch = candidate;
                        bestScore = score;
                    }
                }
                considerPrivate = false;
                current = current.getSuperclass();
            }

            if (bestMatch != null) {
                bestMatch.setAccessible(true);
                return Optional.of(bestMatch);
            }
            return Optional.empty();
        }).orElse(null);
    }

    public static Method findMethodBestMatch(Class<?> clazz, String methodName, Class<?>... argTypes) {
        Method m = findMethodBestMatchIfExists(clazz, methodName, argTypes);
        if (m == null) {
            throw new NoSuchMethodError(clazz.getName() + "#" + methodName + Arrays.toString(argTypes));
        }
        return m;
    }

    public static Object callMethod(Object obj, String methodName, Object... args) {
        try {
            Class<?>[] argTypes = getArgTypes(args);
            return findMethodBestMatch(obj.getClass(), methodName, argTypes).invoke(obj, args);
        } catch (IllegalAccessException e) {
            throw new IllegalAccessError(e.getMessage());
        } catch (InvocationTargetException e) {
            throw new RuntimeException(e.getCause());
        }
    }

    @Nullable
    public static Object callMethodIfExists(@Nullable Object obj, String methodName, Object... args) {
        if (obj == null) return null;
        try {
            Class<?>[] argTypes = getArgTypes(args);
            Method m = findMethodBestMatchIfExists(obj.getClass(), methodName, argTypes);
            if (m == null) return null;
            return m.invoke(obj, args);
        } catch (Throwable t) {
            return null;
        }
    }

    public static Object callStaticMethod(Class<?> clazz, String methodName, Object... args) {
        try {
            Class<?>[] argTypes = getArgTypes(args);
            return findMethodBestMatch(clazz, methodName, argTypes).invoke(null, args);
        } catch (IllegalAccessException e) {
            throw new IllegalAccessError(e.getMessage());
        } catch (InvocationTargetException e) {
            throw new RuntimeException(e.getCause());
        }
    }

    private static Class<?>[] getArgTypes(Object... args) {
        Class<?>[] types = new Class<?>[args.length];
        for (int i = 0; i < args.length; i++) {
            types[i] = args[i] != null ? args[i].getClass() : null;
        }
        return types;
    }

    private static int matchScore(Class<?>[] actual, Class<?>[] formal) {
        if (actual.length != formal.length) {
            return -1;
        }
        int score = 0;
        for (int i = 0; i < actual.length; i++) {
            Class<?> a = actual[i];
            Class<?> f = formal[i];
            if (a == null) {
                if (f.isPrimitive()) {
                    return -1;
                }
                score += 1;
                continue;
            }
            if (a == f) {
                score += 100;
                continue;
            }
            Class<?> aWrap = toWrapper(a);
            Class<?> fWrap = toWrapper(f);
            if (aWrap == fWrap) {
                score += 90;
                continue;
            }
            if (fWrap.isAssignableFrom(aWrap)) {
                score += f == Object.class ? 10 : 50;
                continue;
            }
            return -1;
        }
        return score;
    }

    private static Class<?> toWrapper(Class<?> type) {
        if (!type.isPrimitive()) {
            return type;
        }
        if (type == boolean.class) return Boolean.class;
        if (type == int.class) return Integer.class;
        if (type == long.class) return Long.class;
        if (type == float.class) return Float.class;
        if (type == double.class) return Double.class;
        if (type == byte.class) return Byte.class;
        if (type == short.class) return Short.class;
        if (type == char.class) return Character.class;
        return type;
    }
}
