import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

/** 在原版动态属性注册表上检查字段归属与共享模板的复制行为。 */
public class AndroidUnitDataSmoke {
    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    /**
     * 只解析动态属性所需的方法，避免初始化游戏和 Android 绘图环境。
     *
     * @param args 唯一参数为重映射后的 Android JAR
     * @throws Throwable 声明不可用或实际行为与预期不符
     */
    public static void main(String[] args) throws Throwable {
        require(args.length == 1, "Usage: AndroidUnitDataSmoke named-android.jar");
        var prefix = "com.corrodinggames.rts.game.units.custom.";
        try (var loader = new URLClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            var lookup = MethodHandles.publicLookup();
            var data = loader.loadClass(prefix + "DynamicMetadata");
            var template = lookup.findConstructor(data, MethodType.methodType(void.class)).invoke();
            var shared = lookup.findGetter(data, "shared", boolean.class);
            var copy = lookup.findVirtual(data, "copy", MethodType.methodType(data)).invoke(template);
            require((boolean) shared.invoke(template) && !(boolean) shared.invoke(copy), "copy becomes mutable");
            var all = registry(data, "fieldsByName");
            var synced = registry(data, "syncedFieldsByName");
            var local = Set.of("energy", "hp", "shield");
            require(all.size() == 19 && synced.size() == 16 && all.keySet().containsAll(local), "field count");
            var type = loader.loadClass(prefix + "DynamicMetadataDynamicField");
            var unitField = lookup.findVirtual(type, "isUnitField", MethodType.methodType(boolean.class));
            for (var entry : all.entrySet()) {
                var key = entry.getKey();
                boolean direct = local.contains(key);
                require(direct == (boolean) unitField.invoke(entry.getValue()), "owner of " + key);
                require(direct ? !synced.containsKey(key) : synced.get(key) == entry.getValue(), "sync " + key);
            }
            var field = loader.loadClass(prefix + "DynamicMetadataMetadataDynamicField");
            var speed = synced.get("movespeed");
            var read = lookup.findVirtual(field, "getValue", MethodType.methodType(double.class, data));
            var write = lookup.findVirtual(field, "setValue", MethodType.methodType(void.class, data, double.class));
            write.invoke(speed, copy, 3.25);
            require((double) read.invoke(speed, copy) == 3.25 && data.getField("moveSpeed").getFloat(copy) == 3.25f,
                    "move speed accessor");
            require((double) read.invoke(speed, template) == 0, "template unchanged");
            System.out.println("Verified dynamic fields and move speed copy isolation: " + args[0]);
        }
    }

    private static Map<?, ?> registry(Class<?> type, String name) throws ReflectiveOperationException {
        var field = type.getDeclaredField(name);
        field.setAccessible(true);
        return (Map<?, ?>) field.get(null);
    }
}
