package com.hidenoti.os4notihide.hook;

import android.util.Log;

import androidx.annotation.Nullable;

import com.hidenoti.os4notihide.Constants;

import java.lang.reflect.Constructor;
import java.lang.reflect.Member;
import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;

public final class HookHelper {
    private HookHelper() {
    }

    private static volatile XposedInterface module;

    public static void init(XposedInterface xposedInterface) {
        module = xposedInterface;
    }

    public static void logInfo(String message) {
        XposedInterface inst = module;
        if (inst != null) {
            inst.log(Log.INFO, Constants.TAG, message);
        } else {
            Log.i(Constants.TAG, message);
        }
    }

    public static void logError(String message, @Nullable Throwable tr) {
        XposedInterface inst = module;
        if (inst != null) {
            if (tr != null) {
                inst.log(Log.ERROR, Constants.TAG, message, tr);
            } else {
                inst.log(Log.ERROR, Constants.TAG, message);
            }
        } else if (tr != null) {
            Log.e(Constants.TAG, message, tr);
        } else {
            Log.e(Constants.TAG, message);
        }
    }

    public static final class MethodHookParam {
        private final Member member;
        private final Object thisObject;
        private final Object[] args;
        private Object result;
        private boolean returnEarly;
        private boolean afterPhase;

        MethodHookParam(Member member, Object thisObject, Object[] args) {
            this.member = member;
            this.thisObject = thisObject;
            this.args = args;
        }

        public Member getMember() {
            return member;
        }

        public Object getThisObject() {
            return thisObject;
        }

        public Object[] getArgs() {
            return args;
        }

        public Object getResult() {
            return result;
        }

        public void setResult(Object result) {
            this.result = result;
        }

        public void returnAndSkip(Object result) {
            if (afterPhase) {
                throw new IllegalStateException("returnAndSkip can only be called in before()");
            }
            this.result = result;
            this.returnEarly = true;
        }

        boolean isReturnEarly() {
            return returnEarly;
        }

        void enterAfterPhase(Object result) {
            this.result = result;
            this.afterPhase = true;
        }
    }

    public static abstract class MethodHook {
        final int priority;

        protected MethodHook() {
            this(XposedInterface.PRIORITY_DEFAULT);
        }

        protected MethodHook(int priority) {
            this.priority = priority;
        }

        protected void before(MethodHookParam param) throws Throwable {
        }

        protected void after(MethodHookParam param) throws Throwable {
        }
    }

    private static XposedInterface.Hooker newHooker(MethodHook hook) {
        return chain -> {
            Member member = chain.getExecutable();
            Object[] args = chain.getArgs().toArray(new Object[0]);
            MethodHookParam param = new MethodHookParam(member, chain.getThisObject(), args);

            try {
                hook.before(param);
            } catch (Throwable t) {
                logError("before hook failed on " + member, t);
            }

            Object result;
            if (param.isReturnEarly()) {
                result = param.getResult();
            } else {
                result = chain.proceed(param.getArgs());
            }

            param.enterAfterPhase(result);
            try {
                hook.after(param);
            } catch (Throwable t) {
                logError("after hook failed on " + member, t);
            }

            return param.getResult();
        };
    }

    public static void findAndHookMethod(
            String className,
            ClassLoader classLoader,
            String methodName,
            Object... parameterTypesAndCallback
    ) {
        try {
            if (parameterTypesAndCallback.length == 0
                    || !(parameterTypesAndCallback[parameterTypesAndCallback.length - 1] instanceof MethodHook callback)) {
                throw new IllegalArgumentException("Last argument must be MethodHook");
            }
            int paramCount = parameterTypesAndCallback.length - 1;
            Class<?>[] paramTypes = new Class<?>[paramCount];
            for (int i = 0; i < paramCount; i++) {
                Object type = parameterTypesAndCallback[i];
                if (type instanceof Class<?> cls) {
                    paramTypes[i] = cls;
                } else if (type instanceof String name) {
                    paramTypes[i] = ReflectHelper.findClass(name, classLoader);
                } else {
                    throw new IllegalArgumentException("Unsupported parameter type: " + type);
                }
            }
            Class<?> targetClass = ReflectHelper.findClass(className, classLoader);
            Method method = ReflectHelper.findMethodExact(targetClass, methodName, paramTypes);
            module.hook(method)
                    .setPriority(callback.priority)
                    .intercept(newHooker(callback));
        } catch (Throwable t) {
            logError("Failed to hook " + className + "#" + methodName, t);
        }
    }

    public static void hookAllMethods(
            String className,
            ClassLoader classLoader,
            String methodName,
            MethodHook callback
    ) {
        try {
            Class<?> targetClass = ReflectHelper.findClassIfExists(className, classLoader);
            if (targetClass == null) {
                logError("Class not found: " + className, null);
                return;
            }
            int count = 0;
            for (Method method : targetClass.getDeclaredMethods()) {
                if (method.getName().equals(methodName)) {
                    module.hook(method)
                            .setPriority(callback.priority)
                            .intercept(newHooker(callback));
                    count++;
                }
            }
            if (count == 0) {
                logError("No method named " + methodName + " found in " + className, null);
            }
        } catch (Throwable t) {
            logError("Failed to hook all " + className + "#" + methodName, t);
        }
    }

    public static void hookAllConstructors(
            String className,
            ClassLoader classLoader,
            MethodHook callback
    ) {
        try {
            Class<?> targetClass = ReflectHelper.findClassIfExists(className, classLoader);
            if (targetClass == null) {
                logError("Class not found: " + className, null);
                return;
            }
            int count = 0;
            for (Constructor<?> ctor : targetClass.getDeclaredConstructors()) {
                module.hook(ctor)
                        .setPriority(callback.priority)
                        .intercept(newHooker(callback));
                count++;
            }
            if (count == 0) {
                logError("No constructor found in " + className, null);
            }
        } catch (Throwable t) {
            logError("Failed to hook constructors of " + className, t);
        }
    }
}
