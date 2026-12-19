import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** 在本地验证 Android 大厅选项与实际游戏值的对应关系。 */
public class AndroidLobbyOptionsSmoke {
    private static void check(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }

    /**
     * 调用原版静态选项和文本处理方法，不创建网络连接。
     *
     * @param args 重映射后的 Android JAR 和 Android SDK 平台的 android.jar
     * @throws Throwable 无法访问具名方法、原版调用失败或选项值不匹配
     */
    public static void main(String[] args) throws Throwable {
        if (args.length != 2) {
            throw new IllegalArgumentException("Usage: AndroidLobbyOptionsSmoke named-android.jar android.jar");
        }
        // JVM 校验 NetworkEngine 时需要解析通知等 Android 类型，选项计算本身不调用平台 API。
        var jars = new java.net.URL[]{Path.of(args[0]).toUri().toURL(), Path.of(args[1]).toUri().toURL()};
        try (var loader = new URLClassLoader(jars, ClassLoader.getPlatformClassLoader())) {
            var engine = loader.loadClass("com.corrodinggames.rts.gameFramework.net.NetworkEngine");
            var lookup = MethodHandles.publicLookup();
            var label = MethodType.methodType(String.class, int.class);
            var fog = lookup.findStatic(engine, "getFogModeName", label);
            var difficulty = lookup.findStatic(engine, "getAIDifficultyName", label);
            var levels = lookup.findStatic(engine, "getAIDifficultyOptions", MethodType.methodType(ArrayList.class));
            var units = lookup.findStatic(engine, "getStartingUnitsName", label);
            var credits = lookup.findStatic(engine, "getStartingCreditsForOption",
                    MethodType.methodType(int.class, int.class));
            check("off", fog.invoke(0));
            check("basic", fog.invoke(1));
            check("los", fog.invoke(2));
            check("Unknown", fog.invoke(3));
            check(List.of(-2, -1, 0, 1, 2, 3), levels.invoke());
            check("Very Easy", difficulty.invoke(-2));
            check("Medium", difficulty.invoke(0));
            check("Impossible", difficulty.invoke(3));
            check("Unknown", difficulty.invoke(4));
            check("Normal (1 builder)", units.invoke(1));
            check("3 Engineers (No Command Center)", units.invoke(4));
            // 资金下拉框的第一项是默认值，第二项才是零资金。
            int[] amounts = {4000, 0, 1000, 2000, 5000, 10000, 50000, 100000, 200000};
            for (int index = 0; index < amounts.length; index++) {
                check(amounts[index], credits.invoke(index));
            }
            check(999, credits.invoke(-1));
            check(999, credits.invoke(amounts.length));

            var sanitize = lookup.findStatic(engine, "sanitizeNetworkText",
                    MethodType.methodType(String.class, String.class));
            check(null, sanitize.invoke((String) null));
            check("测试 abc", sanitize.invoke("测试 abc"));
            check("A?B.CD", sanitize.invoke("A\nB\0C\t\r\u007f\u0085D"));
            // 原版先截取 250 个 UTF-16 代码单元，再移除其间的控制字符。
            var prefix = "x".repeat(249);
            check(prefix + "y", sanitize.invoke(prefix + "yz"));
            check(prefix, sanitize.invoke(prefix + "\tz"));
            System.out.println("Verified lobby options and network text handling");
        }
    }
}
