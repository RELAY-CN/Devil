import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.URLClassLoader;
import java.nio.file.Path;

/** 用原版触发器检查地图中的任一激活、全部激活和状态复位。 */
public class AndroidTriggersSmoke {
    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    /**
     * 直接构造关联组，避免依赖 Android 地图渲染环境。
     *
     * @param args 唯一参数为重映射后的 Android JAR
     * @throws Throwable 关联声明不可用或状态判断错误
     */
    public static void main(String[] args) throws Throwable {
        require(args.length == 1, "Usage: AndroidTriggersSmoke named-android.jar");
        var prefix = "com.corrodinggames.rts.gameFramework.trigger.";
        try (var loader = new URLClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            var trigger = loader.loadClass(prefix + "MapTrigger");
            var links = loader.loadClass(prefix + "TriggerLinks");
            var lookup = MethodHandles.publicLookup();
            var create = lookup.findConstructor(trigger, MethodType.methodType(void.class));
            var active = lookup.findSetter(trigger, "active", boolean.class);
            var first = create.invoke();
            var second = create.invoke();
            var group = lookup.findGetter(trigger, "activatedBy", links).invoke(first);
            var all = links.getDeclaredField("requireAll");
            all.setAccessible(true);
            var add = lookup.findVirtual(links, "add", MethodType.methodType(void.class, trigger));
            var satisfied = lookup.findVirtual(links, "isSatisfied", MethodType.methodType(boolean.class));
            require(!(boolean) satisfied.invoke(group), "empty group");
            all.setBoolean(group, true);
            require(!(boolean) satisfied.invoke(group), "empty group with requireAll");
            add.invoke(group, first);
            add.invoke(group, second);
            active.invoke(second, true);
            require(!(boolean) satisfied.invoke(group), "one of two active");
            all.setBoolean(group, false);
            require((boolean) satisfied.invoke(group), "any active");
            all.setBoolean(group, true);
            active.invoke(first, true);
            require((boolean) satisfied.invoke(group), "all active");
            active.invoke(second, false);
            require(!(boolean) satisfied.invoke(group), "deactivation");
            System.out.println("Verified map trigger activation groups: " + args[0]);
        }
    }
}
