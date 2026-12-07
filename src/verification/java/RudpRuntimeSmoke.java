import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.Socket;
import java.net.SocketException;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** 调用具名 Timer 与流实现，核对状态和缓存；仅打开并关闭本地未连接 UDP socket。 */
public class RudpRuntimeSmoke {
    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static Field field(Object object, String name) throws Exception {
        var field = object.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static Method method(Class<?> type, String name, Class<?>... args) throws Exception {
        var method = type.getDeclaredMethod(name, args);
        method.setAccessible(true);
        return method;
    }

    private static void timer(ClassLoader loader) throws Exception {
        var type = loader.loadClass("net.rudp.impl.Timer");
        var constructor = type.getConstructor(String.class, Runnable.class);
        var timer = constructor.newInstance("state-check", (Runnable) () -> {});
        var schedule = method(type, "schedule", long.class, long.class);
        schedule.invoke(timer, 60000L, 30000L);
        require(field(timer, "delayMillis").getLong(timer) == 60000L, "delay");
        require(field(timer, "periodMillis").getLong(timer) == 30000L, "period");
        require((boolean) method(type, "isScheduled").invoke(timer), "scheduled");
        require(!(boolean) method(type, "isIdle").invoke(timer), "not idle");
        try {
            schedule.invoke(timer, 60000L, 30000L);
            throw new AssertionError("duplicate schedule accepted");
        } catch (InvocationTargetException error) {
            require(error.getCause() instanceof IllegalStateException, "duplicate schedule rejected");
        }
        method(type, "reset").invoke(timer);
        require(field(timer, "resetRequested").getBoolean(timer), "reset state");
        method(type, "cancel").invoke(timer);
        require(field(timer, "cancelled").getBoolean(timer), "cancel state");
        require((boolean) method(type, "isIdle").invoke(timer), "idle after cancel");
        method(type, "terminate").invoke(timer);
        require(field(timer, "terminated").getBoolean(timer), "termination state");

        var completed = new CountDownLatch(1);
        var failure = new AtomicReference<Throwable>();
        var holder = new AtomicReference<Object>();
        String threadName = "RudpRuntimeSmoke-" + System.nanoTime();
        Runnable task = () -> {
            try {
                // 回调自行取消，避免单次调度的旧实现再次进入运行循环。
                method(type, "cancel").invoke(holder.get());
            } catch (Exception error) {
                failure.set(error);
            } finally {
                completed.countDown();
            }
        };
        var active = constructor.newInstance(threadName, task);
        holder.set(active);
        method(type, "start").invoke(active);
        var thread = Thread.getAllStackTraces().keySet().stream()
                .filter(candidate -> candidate.getName().equals(threadName)).findFirst().orElseThrow();
        try {
            require(thread.isDaemon() && field(active, "started").getBoolean(active), "started daemon");
            method(type, "schedule", long.class).invoke(active, 0L);
            require(completed.await(5, TimeUnit.SECONDS), "timer callback timeout");
            require(failure.get() == null, "timer callback: " + failure.get());
        } finally {
            method(type, "terminate").invoke(active);
            thread.join(5000L);
            require(!thread.isAlive(), "timer thread did not terminate");
        }
    }

    private static void streams(ClassLoader loader) throws Exception {
        var socketType = loader.loadClass("net.rudp.ReliableSocket");
        try (var socket = (Socket) socketType.getConstructor().newInstance()) {
            var inputType = loader.loadClass("net.rudp.ReliableSocketInputStream");
            var inputConstructor = inputType.getDeclaredConstructor(socketType);
            inputConstructor.setAccessible(true);
            var input = (InputStream) inputConstructor.newInstance(socket);
            byte[] buffer = (byte[]) field(input, "buffer").get(input);
            System.arraycopy(new byte[]{0, (byte) 254, 2, 3}, 0, buffer, 0, 4);
            field(input, "bufferLimit").setInt(input, 4);
            field(input, "readPosition").setInt(input, 1);
            require(input.available() == 3 && input.read() == 254, "input unsigned byte and remaining count");
            byte[] read = new byte[4];
            require(input.read(read, 1, 2) == 2 && Arrays.equals(new byte[]{0, 2, 3, 0}, read), "input slice");
            require(input.available() == 0 && !input.markSupported(), "input exhausted");
            var outputType = loader.loadClass("net.rudp.ReliableSocketOutputStream");
            var outputConstructor = outputType.getDeclaredConstructor(socketType);
            outputConstructor.setAccessible(true);
            var output = (OutputStream) outputConstructor.newInstance(socket);
            output.write(511);
            output.write(new byte[]{7, 8, 9}, 1, 2);
            require(field(output, "bufferedByteCount").getInt(output) == 3, "output count");
            require(Arrays.equals(new byte[]{(byte) 255, 8, 9},
                    Arrays.copyOf((byte[]) field(output, "buffer").get(output), 3)), "output buffer");
            try {
                output.flush();
                throw new AssertionError("unconnected socket accepted output");
            } catch (SocketException expected) {
                require(field(output, "bufferedByteCount").getInt(output) == 3, "failed flush retains data");
            }
        }
    }

    public static void main(String[] args) throws Exception {
        require(args.length == 1, "Usage: RudpRuntimeSmoke named.jar");
        try (var loader = new URLClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            timer(loader);
            streams(loader);
            System.out.println("Verified Timer state/callback/termination and stream buffer/error behavior: " + args[0]);
        }
    }
}
