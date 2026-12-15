import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;

/** 在命名 JAR 上检查原版存档和回放文件名的解析及排序。 */
public class AndroidFileNamesSmoke {
    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    /**
     * 直接调用两个页面用于文件列表排序的包内比较器。
     *
     * @param args 唯一参数为重映射后的 Android JAR
     * @throws Throwable 比较器缺失、调用失败或结果不符合预期时抛出
     */
    public static void main(String[] args) throws Throwable {
        require(args.length == 1, "Usage: AndroidFileNamesSmoke named-android.jar");
        try (var loader = new URLClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            for (var name : List.of("SaveNameComparator", "ReplayNameComparator")) {
                check(loader.loadClass("com.corrodinggames.rts.appFramework." + name));
            }
            System.out.println("Verified save and replay filename dates and ordering: " + args[0]);
        }
    }

    private static void check(Class<?> type) throws Throwable {
        var lookup = MethodHandles.privateLookupIn(type, MethodHandles.lookup());
        var comparator = lookup.findConstructor(type, MethodType.methodType(void.class)).invoke();
        var parse = lookup.findVirtual(type, "parseDate", MethodType.methodType(Date.class, String.class));
        var compare = lookup.findVirtual(type, "compare", MethodType.methodType(int.class, Object.class, Object.class));
        // 原版用默认时区解析英文日期，预期值独立按本地时间构造。
        var expected = Date.from(LocalDateTime.of(2024, 2, 29, 12, 34, 56).atZone(ZoneId.systemDefault()).toInstant());
        for (var date : List.of("29 Feb 2024 12.34.56", "29 Feb 2024 12:34:56", "29 Feb 2024 12_34_56",
                "29 Feb 2024 12-34-56", "29 Feb. 2024 12.34.56")) {
            require(expected.equals(parse.invoke(comparator, "map (" + date + ").rwsave")), type + " " + date);
        }
        var older = "A (28 Feb 2024 12:34:56)";
        var newer = "Z (29 Feb 2024 12.34.56)";
        require(parse.invoke(comparator, "manual") == null, type + " undated");
        require((int) compare.invoke(comparator, "A", "B") < 0, type + " alphabetical");
        require((int) compare.invoke(comparator, "manual", older) < 0, type + " undated first");
        require((int) compare.invoke(comparator, older, "manual") > 0, type + " dated last");
        require((int) compare.invoke(comparator, newer, older) < 0, type + " newest first");
        require((int) compare.invoke(comparator, older, "B (28 Feb 2024 12_34_56)") == 0, type + " equal dates");
    }
}
