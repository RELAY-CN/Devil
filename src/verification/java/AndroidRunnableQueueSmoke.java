import java.net.URLClassLoader;
import java.nio.file.Path;

/** 验证引擎每帧保留的任务和执行一次后清空的任务。 */
public class AndroidRunnableQueueSmoke {
    /**
     * 用原版队列执行两组任务，检查顺序、清空和再次使用。
     *
     * @param args 唯一参数为重映射后的 Android JAR
     * @throws Exception 队列声明不可用或任务调用失败
     */
    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            throw new IllegalArgumentException("Usage: AndroidRunnableQueueSmoke named-android.jar");
        }
        try (var loader = new URLClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            var type = loader.loadClass("com.corrodinggames.rts.gameFramework.RunnableQueue");
            var queue = type.getConstructor().newInstance();
            var add = type.getMethod("add", Runnable.class);
            var run = type.getMethod("runAll");
            var drain = type.getMethod("runAndClear");
            var log = new StringBuilder();
            add.invoke(queue, (Runnable) () -> log.append('A'));
            add.invoke(queue, (Runnable) () -> log.append('B'));
            run.invoke(queue);
            run.invoke(queue);
            if (!"ABAB".contentEquals(log)) {
                throw new AssertionError("runAll: " + log);
            }
            drain.invoke(queue);
            run.invoke(queue);
            drain.invoke(queue);
            add.invoke(queue, (Runnable) () -> log.append('C'));
            drain.invoke(queue);
            if (!"ABABABC".contentEquals(log)) {
                throw new AssertionError("runAndClear: " + log);
            }
            System.out.println("Verified retained and one-shot engine tasks: " + args[0]);
        }
    }
}
