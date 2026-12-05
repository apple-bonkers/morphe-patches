package app.applepatches.extension.applemusic.discord;

import android.app.Activity;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.List;

final class DiscordRpcReflection {
    private DiscordRpcReflection() {}

    static Activity getActivity(Object fragment) {
        if (fragment == null) return null;
        try {
            Method m = fragment.getClass().getMethod("getActivity");
            Object res = m.invoke(fragment);
            return res instanceof Activity ? (Activity) res : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    static Object createSettingsCategory(String categoryTitle, String entryTitle, Runnable onClick)
            throws ReflectiveOperationException {
        Class<?> actionClass = Class.forName("com.apple.android.music.settings2.model.b$b$b");
        Class<?> categoryClass = Class.forName("com.apple.android.music.settings2.model.b$a");

        Constructor<?> actionCtor = null;
        Class<?> function0Interface = null;
        for (Constructor<?> ctor : actionClass.getDeclaredConstructors()) {
            Class<?>[] params = ctor.getParameterTypes();
            if (params.length == 7
                    && params[0] == String.class
                    && params[2] == boolean.class
                    && params[5].isInterface()
                    && params[6] == int.class) {
                actionCtor = ctor;
                function0Interface = params[5];
                break;
            }
        }
        if (actionCtor == null || function0Interface == null) {
            throw new NoSuchMethodException("Could not locate settings2 action constructor");
        }
        actionCtor.setAccessible(true);

        Object unitInstance = getKotlinUnitInstance();
        Object callback = Proxy.newProxyInstance(
                function0Interface.getClassLoader(),
                new Class<?>[]{function0Interface},
                (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        if ("toString".equals(method.getName())) return "DiscordRpcSettingsAction";
                        if ("hashCode".equals(method.getName())) return System.identityHashCode(proxy);
                        if ("equals".equals(method.getName())) return proxy == (args != null && args.length > 0 ? args[0] : null);
                    }
                    onClick.run();
                    return unitInstance;
                }
        );

        Object actionItem = actionCtor.newInstance(entryTitle, null, false, null, null, callback, 382);

        Constructor<?> categoryCtor = null;
        for (Constructor<?> ctor : categoryClass.getDeclaredConstructors()) {
            Class<?>[] params = ctor.getParameterTypes();
            if (params.length == 4
                    && params[0] == String.class
                    && List.class.isAssignableFrom(params[1])
                    && params[3] == int.class) {
                categoryCtor = ctor;
                break;
            }
        }
        if (categoryCtor == null) {
            throw new NoSuchMethodException("Could not locate settings2 category constructor");
        }
        categoryCtor.setAccessible(true);
        return categoryCtor.newInstance(categoryTitle, Collections.singletonList(actionItem), null, 58);
    }

    private static Object getKotlinUnitInstance() throws ReflectiveOperationException {
        Class<?> unitClass = Class.forName("kotlin.Unit");
        for (Field f : unitClass.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) && f.getType() == unitClass) {
                f.setAccessible(true);
                Object val = f.get(null);
                if (val != null) return val;
            }
        }
        throw new NoSuchFieldException("kotlin.Unit singleton not found");
    }
}
