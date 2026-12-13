import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.Arrays;

/** 用具名 Android JAR 的原始实现验证枚举字段、解析和虚方法分派。 */
public class AndroidEnumsSmoke {
    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    /**
     * 在独立类加载器中调用不需要设备的枚举逻辑。
     *
     * @param args 唯一参数为重映射后的 Android JAR
     * @throws Throwable 找不到具名声明或原始实现执行失败时抛出
     */
    public static void main(String[] args) throws Throwable {
        require(args.length == 1, "Usage: AndroidEnumsSmoke named-android.jar");
        var units = "com.corrodinggames.rts.game.units.";
        var framework = "com.corrodinggames.rts.gameFramework.";
        try (var loader = new URLClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            var ping = loader.loadClass(units + "actions.MapPingType");
            var localeKey = ping.getMethod("getLocaleKey");
            var pings = ping.getEnumConstants();
            require(pings.length == 11, "ping count");
            for (var value : pings) {
                var name = ((Enum<?>) value).name();
                require(value == ping.getField(name).get(null), "ping field " + name);
                require(("menus.ingame.ping.type." + name).equals(localeKey.invoke(value)), "ping key " + name);
            }

            var trigger = loader.loadClass(framework + "trigger.TriggerType");
            var parse = trigger.getMethod("fromString", String.class);
            var move = trigger.getField("event_move").get(null);
            require(move == parse.invoke(null, "MoVe"), "case-insensitive trigger lookup");
            require("move".equals(trigger.getMethod("getSerializedName").invoke(move)), "serialized trigger name");
            require(trigger.getField("trigger_basic").get(null) == parse.invoke(null, "basic"), "basic trigger");
            require(parse.invoke(null, "event_move") == null, "reject internal trigger name");

            var mapType = loader.loadClass(framework + "network.GameSetupMapType");
            require(Arrays.equals(new String[]{"Skirmish Map", "Custom Map", "Saved Game"},
                    (String[]) mapType.getMethod("getDisplayNames").invoke(null)), "map type display order");
            var terrain = loader.loadClass(units + "TerrainType");
            var sand = terrain.getField("sand").get(null);
            require("terrain/Sand.tsx".equals(terrain.getMethod("getTilesetName").invoke(sand)), "sand tileset");
            var ridge = terrain.getMethod("getRidgeTilesetName");
            require("ridges/Sand Nothing - Flat.tsx".equals(ridge.invoke(sand)), "sand ridge");
            require(ridge.invoke(terrain.getField("grass").get(null)) == null, "grass has no ridge");

            var priority = loader.loadClass(framework + "effects.Priority");
            var lower = priority.getMethod("isLowerPriorityThan", priority);
            var low = priority.getField("low").get(null);
            var high = priority.getField("high").get(null);
            require((boolean) lower.invoke(low, high) && !(boolean) lower.invoke(high, low)
                    && !(boolean) lower.invoke(low, low), "strict priority order");
            require((boolean) lower.invoke(low, (Object) null), "null priority");

            // 精确解析接口方法，避免反射加载绘制方法引用的设备类型。
            var unitType = loader.loadClass(units + "UnitType");
            var type = loader.loadClass(units + "UnitTypeInterface");
            var lookup = MethodHandles.publicLookup();
            var extractor = lookup.findStaticGetter(unitType, "extractor", unitType).invoke();
            require(extractor.getClass() == loader.loadClass(units + "UnitType$Extractor"), "extractor subclass");
            var price = lookup.findVirtual(type, "getPriceValue", MethodType.methodType(int.class));
            var upgrade = lookup.findVirtual(unitType, "getUpgradePrice", MethodType.methodType(int.class, int.class));
            require((int) price.invoke(extractor) == 700, "extractor base price");
            require((int) upgrade.invoke(extractor, 2) == 1200 && (int) upgrade.invoke(extractor, 3) == 2500,
                    "extractor upgrade prices");
            System.out.println("Verified ping keys, triggers, map types, terrain and unit prices: " + args[0]);
        }
    }
}
