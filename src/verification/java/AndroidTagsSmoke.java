import java.io.DataInputStream;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Array;
import java.lang.reflect.InvocationTargetException;
import java.net.URLClassLoader;
import java.nio.file.Path;

/** 调用原版具名实现，核对标签集合方向、增删及网络序列化，不启动游戏。 */
public class AndroidTagsSmoke {
    private static void require(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }

    /**
     * 使用隔离类加载器验证 Android 标签映射，不依赖编译时的游戏 JAR。
     *
     * @param args 唯一参数为重建后的 Android 命名 JAR
     * @throws Throwable 类加载、符号解析或真实实现调用失败时抛出
     */
    public static void main(String[] args) throws Throwable {
        require(args.length == 1, "Usage: AndroidTagsSmoke named-android.jar");
        try (var loader = new URLClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            var tag = loader.loadClass("com.corrodinggames.rts.game.units.custom.CustomTag");
            var list = loader.loadClass("com.corrodinggames.rts.game.units.custom.CustomTagCustomTagList");
            var builderType = loader.loadClass(
                    "com.corrodinggames.rts.game.units.custom.CustomTagCustomTagListBuilder");
            var configError = loader.loadClass("com.corrodinggames.rts.game.units.custom.UnitConfigException");
            var inputType = loader.loadClass("com.corrodinggames.rts.gameFramework.net.InputNetStream");
            var outputType = loader.loadClass("com.corrodinggames.rts.gameFramework.net.OutputNetStream");
            var intern = tag.getMethod("intern", String.class);
            var parse = tag.getMethod("parse", String.class);
            var air = intern.invoke(null, " AIR ");
            require(air == intern.invoke(null, "air"), "intern ignores case and whitespace");
            require("air".equals(tag.getField("name").get(air)), "normalized name");
            var tags = parse.invoke(null, "air, ground, air");
            var onlyAir = parse.invoke(null, "AIR");
            var onlySea = parse.invoke(null, "sea");
            require(Array.getLength(list.getField("tags").get(tags)) == 2, "parse removes duplicates");
            require((boolean) tag.getMethod("contains", tag, list).invoke(null, air, tags), "contains tag");
            var intersects = tag.getMethod("intersects", list, list);
            require((boolean) intersects.invoke(null, tags, onlyAir)
                    && !(boolean) intersects.invoke(null, tags, onlySea), "intersection");
            var subset = tag.getMethod("isSubsetOf", list, list);
            // 第一个参数是待检查的子集，交换参数必须得到不同结果。
            require((boolean) subset.invoke(null, onlyAir, tags)
                    && !(boolean) subset.invoke(null, tags, onlyAir), "subset direction");
            var sameSet = list.getMethod("sameSet", list);
            require((boolean) sameSet.invoke(tags, parse.invoke(null, "ground, air")), "unordered equality");
            require((boolean) list.getMethod("isEmpty").invoke(tag.getField("emptyTags").get(null)), "empty tags");
            try {
                tag.getMethod("internSingle", String.class).invoke(null, "air,ground");
                throw new AssertionError("multiple single tags accepted");
            } catch (InvocationTargetException error) {
                require(configError.isInstance(error.getCause()), "single-tag exception type");
                require(error.getCause().getMessage().contains("single tag"), "single-tag diagnostics");
            }
            var builder = builderType.getConstructor().newInstance();
            var addAll = builderType.getMethod("addAll", list);
            require((boolean) addAll.invoke(builder, onlyAir)
                    && !(boolean) addAll.invoke(builder, onlyAir), "builder uniqueness");
            require((boolean) addAll.invoke(builder, tags), "builder adds missing tag");
            require((boolean) builderType.getMethod("removeAll", list).invoke(builder, onlyAir),
                    "builder removes requested tags");
            require((boolean) sameSet.invoke(builderType.getMethod("toCustomTagTags").invoke(builder),
                    parse.invoke(null, "ground")), "builder result");
            var output = outputType.getConstructor().newInstance();
            // 精确解析流方法，避免普通反射枚举无关方法时要求 Android 图形类型。
            var lookup = MethodHandles.publicLookup();
            var toBytes = lookup.findVirtual(outputType, "toByteArray", MethodType.methodType(byte[].class));
            var close = lookup.findVirtual(outputType, "close", MethodType.methodType(void.class));
            try {
                var write = tag.getMethod("write", list, outputType);
                write.invoke(null, tags, output);
                write.invoke(null, null, output);
                var bytes = (byte[]) toBytes.invoke(output);
                var input = inputType.getConstructor(byte[].class).newInstance((Object) bytes);
                try (var stream = (DataInputStream) inputType.getField("currentStream").get(input)) {
                    var read = tag.getMethod("read", inputType);
                    require((boolean) sameSet.invoke(tags, read.invoke(null, input)), "tag serialization roundtrip");
                    require(read.invoke(null, input) == null && stream.read() == -1, "nullable tag and exhaustion");
                }
            } finally {
                close.invoke(output);
            }
            System.out.println("Verified tag normalization, set direction, builder mutations, invalid single tags "
                    + "and serialization: " + args[0]);
        }
    }
}
