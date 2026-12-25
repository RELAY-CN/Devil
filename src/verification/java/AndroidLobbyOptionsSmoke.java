import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentLinkedQueue;
import sun.misc.Unsafe;

/** 在本地验证 Android 大厅选项、命令分派和连接限制。 */
public class AndroidLobbyOptionsSmoke {
    private static void check(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }

    /**
     * 调用原版选项、文本和连接检查方法，所有输入均在内存中构造。
     *
     * @param args 重映射后的 Android JAR 和 Android SDK 平台的 android.jar
     * @throws Throwable 无法访问具名成员、原版调用失败或结果不匹配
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

            // 直接执行原版命令分派，不打开调试端口。
            var debug = loader.loadClass("com.corrodinggames.rts.gameFramework.debug.DebugServer");
            var command = lookup.findStatic(debug, "handleCommand",
                    MethodType.methodType(String.class, String.class));
            check("pong", command.invoke("ping"));
            check("pong", command.invoke("PING ignored"));
            check("todo", command.invoke("script example"));
            check("todo", command.invoke("function example"));
            check("todo", command.invoke("functionNoTimeout example"));
            check("unknown command", command.invoke(""));
            check("unknown command", command.invoke(" ping"));
            checkConnectionLimits(loader, engine);
            System.out.println("Verified lobby options, network text, debug commands and IP attempt limits");
        }
    }

    private static void checkConnectionLimits(ClassLoader loader, Class<?> engine) throws Throwable {
        var workerType = loader.loadClass("com.corrodinggames.rts.gameFramework.network.NewConnectionWorker");
        var workerLookup = MethodHandles.privateLookupIn(workerType, MethodHandles.lookup());
        var worker = workerLookup.findConstructor(workerType, MethodType.methodType(void.class, engine))
                .invoke((Object) null);
        var enabled = workerLookup.findStaticVarHandle(workerType, "connectionThrottleEnabled", boolean.class);
        var allowed = workerLookup.findVirtual(workerType, "isIpAllowed",
                MethodType.methodType(boolean.class, java.net.InetAddress.class, boolean.class));
        var ip = java.net.InetAddress.getByAddress(new byte[]{127, 0, 0, 1});
        check(true, enabled.get());
        enabled.set(false);
        check(true, allowed.invoke(worker, ip, true));
        enabled.set(true);
        // 预置当前窗口和日志标记，让拒绝分支可以在没有 Android 日志服务的 JVM 中运行。
        workerLookup.findVarHandle(workerType, "lastIpAttemptResetMillis", long.class)
                .set(worker, System.currentTimeMillis());
        var attemptType = loader.loadClass("com.corrodinggames.rts.gameFramework.network.NewConnectionAttempt");
        var attemptLookup = MethodHandles.privateLookupIn(attemptType, MethodHandles.lookup());
        var attempt = attemptLookup.findConstructor(attemptType, MethodType.methodType(void.class, workerType))
                .invoke(worker);
        attemptLookup.findVarHandle(attemptType, "address", java.net.InetAddress.class).set(attempt, ip);
        var count = attemptLookup.findVarHandle(attemptType, "attemptCount", int.class);
        count.set(attempt, 30);
        attemptLookup.findVarHandle(attemptType, "limitLogged", boolean.class).set(attempt, true);
        attemptLookup.findVarHandle(attemptType, "excessiveLogged", boolean.class).set(attempt, true);
        workerLookup.findVarHandle(workerType, "ipConnectionAttempts", ArrayList.class)
                .set(worker, new ArrayList<>(List.of(attempt)));
        check(false, allowed.invoke(worker, ip, true));
        check(31, count.get(attempt));
        check(0, workerLookup.findVarHandle(workerType, "acceptedCount", int.class).get(worker));
        count.set(attempt, 300);
        check(false, allowed.invoke(worker, ip, false));
        check(301, count.get(attempt));
        check(0, workerLookup.findVarHandle(workerType, "acceptedCount", int.class).get(worker));

        checkSameIpConnectionLimit(loader, engine, ip, 20, true);
        checkSameIpConnectionLimit(loader, engine, ip, 21, false);
    }

    private static void checkSameIpConnectionLimit(ClassLoader loader, Class<?> engine, java.net.InetAddress ip,
                                                   int existingConnections, boolean expected) throws Throwable {
        var lookup = MethodHandles.privateLookupIn(engine, MethodHandles.lookup());
        var network = allocateWithoutConstructor(engine);
        var connectionType = loader.loadClass("com.corrodinggames.rts.gameFramework.network.Connection");
        var connectionLookup = MethodHandles.privateLookupIn(connectionType, MethodHandles.lookup());
        var connections = lookup.findVarHandle(engine, "connections", ConcurrentLinkedQueue.class);
        var remoteAddress = connectionLookup.findVarHandle(connectionType, "remoteAddress", java.net.InetAddress.class);
        var queue = new ConcurrentLinkedQueue<>();
        for (int index = 0; index < existingConnections; index++) {
            var connection = allocateWithoutConstructor(connectionType);
            remoteAddress.set(connection, ip);
            queue.add(connection);
        }
        connections.set(network, queue);

        var workerType = loader.loadClass("com.corrodinggames.rts.gameFramework.network.NewConnectionWorker");
        var workerLookup = MethodHandles.privateLookupIn(workerType, MethodHandles.lookup());
        var worker = workerLookup.findConstructor(workerType, MethodType.methodType(void.class, engine))
                .invoke(network);
        var allowed = workerLookup.findVirtual(workerType, "isIpAllowed",
                MethodType.methodType(boolean.class, java.net.InetAddress.class, boolean.class));
        // 固定在当前窗口，避免首次检查重置日志标志后调用 Android 的 Log.d stub。
        workerLookup.findVarHandle(workerType, "lastIpAttemptResetMillis", long.class)
                .set(worker, System.currentTimeMillis());
        workerLookup.findVarHandle(workerType, "sameIpLimitLogged", boolean.class).set(worker, true);
        check(expected, allowed.invoke(worker, ip, true));
        check(expected ? 1 : 0, workerLookup.findVarHandle(workerType, "acceptedCount", int.class).get(worker));
    }

    private static Object allocateWithoutConstructor(Class<?> type) throws ReflectiveOperationException {
        // shortcut: 仅初始化限流读取的字段，连接生命周期验证需改用 Android 运行环境。
        var unsafeField = Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        return ((Unsafe) unsafeField.get(null)).allocateInstance(type);
    }
}
