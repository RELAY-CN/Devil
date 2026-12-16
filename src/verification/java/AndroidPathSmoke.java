import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.List;

/** 在命名 JAR 上验证寻路队列的回收顺序和流场的坐标索引。 */
public class AndroidPathSmoke {
    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    /**
     * 直接操作原版队列的两个分组，避开依赖 Android 图形类的距离计算器。
     *
     * @param args 唯一参数为重映射后的 Android JAR
     * @throws ReflectiveOperationException 命名声明缺失或调用失败
     * @throws java.io.IOException 无法加载或关闭 JAR
     */
    public static void main(String[] args) throws ReflectiveOperationException, java.io.IOException {
        require(args.length == 1, "Usage: AndroidPathSmoke named-android.jar");
        var prefix = "com.corrodinggames.rts.gameFramework.path.";
        try (var loader = new URLClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            var open = loader.loadClass(prefix + "PathOpenList");
            var constructor = open.getDeclaredConstructor();
            constructor.setAccessible(true);
            var list = constructor.newInstance();
            var reset = open.getMethod("reset", int.class, int.class);
            var poll = open.getMethod("poll");
            reset.invoke(list, 3, 5);
            require(poll.invoke(list) == null, "empty open list");
            var pool = (List<?>) field(list, "nodePool");
            int capacity = pool.size();
            var queue = field(list, "queue");
            var minima = field(queue, "minScoreNodes");
            var rest = field(queue, "otherNodes");
            var node = loader.loadClass(prefix + "PathOpenListNode");
            var add = rest.getClass().getMethod("addWithoutModCount", node);
            var score = node.getField("score");
            for (int value : new int[]{9, 4, 7, 4}) {
                var entry = pool.removeLast();
                score.setInt(entry, value);
                add.invoke(rest, entry);
            }
            for (int expected : new int[]{4, 4, 7}) {
                require(score.getInt(poll.invoke(list)) == expected, "poll score " + expected);
            }
            require(pool.size() == capacity - 1, "return polled nodes to pool");
            add.invoke(minima, pool.removeLast());
            reset.invoke(list, 0, 0);
            require(pool.size() == capacity && poll.invoke(list) == null, "reset recycles both groups");

            var grid = loader.loadClass(prefix + "FlowFieldGrid");
            var flow = grid.getConstructor(int.class, int.class).newInstance(3, 2);
            var point = loader.loadClass(prefix + "PathSolverNode");
            var at = point.getConstructor(short.class, short.class);
            var first = at.newInstance((short) 1, (short) 0);
            var second = at.newInstance((short) 0, (short) 1);
            var direction = grid.getMethod("getDirection", point);
            var unset = grid.getMethod("hasNoDirection", point);
            var closed = grid.getMethod("isClosed", point);
            require((boolean) unset.invoke(flow, first), "direction initially unset");
            grid.getMethod("setDirection", point, byte.class).invoke(flow, first, (byte) 6);
            grid.getMethod("setClosed", point, boolean.class).invoke(flow, second, true);
            require((byte) direction.invoke(flow, first) == 6 && !(boolean) unset.invoke(flow, first),
                    "stored direction");
            require((boolean) unset.invoke(flow, second) && (boolean) closed.invoke(flow, second)
                    && !(boolean) closed.invoke(flow, first), "independent cells and flags");
            System.out.println("Verified path queue recycling and flow field cells: " + args[0]);
        }
    }

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        var field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }
}
