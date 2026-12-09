import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collection;
import java.util.ConcurrentModificationException;
import java.util.List;

/** 在隔离类加载器中调用具名 Android 集合与统计历史，不依赖图形运行时。 */
public class AndroidCollectionsSmoke {
    private static final String UTILITY = "com.corrodinggames.rts.gameFramework.utility.";
    private static final String FRAMEWORK = "com.corrodinggames.rts.gameFramework.";

    private static void require(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }

    private static Field field(Object object, String name) throws Exception {
        var field = object.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    @SuppressWarnings("unchecked")
    private static void lists(ClassLoader loader) throws Exception {
        var type = loader.loadClass(UTILITY + "FastArrayList");
        var list = (List<Object>) type.getConstructor().newInstance();
        for (int i = 0; i < 100; i++) {
            list.add(i);
        }
        require(100 == field(list, "size").getInt(list), "list size after growth");
        require(field(list, "items").get(list) == type.getMethod("items").invoke(list), "backing array getter");
        require(Integer.valueOf(99).equals(type.getMethod("pop").invoke(list)), "pop returns last item");
        require(99 == list.size(), "pop decrements size");
        require(((Object[]) field(list, "items").get(list))[99] == null, "pop releases reference");
        var iterator = list.iterator();
        require(Integer.valueOf(0).equals(iterator.next()), "iterator first item");
        require(98 == field(iterator, "remaining").getInt(iterator), "iterator remaining");
        iterator.remove();
        require(Integer.valueOf(1).equals(list.get(0)), "iterator removes returned item");
        var stale = list.iterator();
        list.add("changed");
        try {
            stale.next();
            throw new AssertionError("stale iterator accepted");
        } catch (ConcurrentModificationException expected) {
            require(99 == list.size(), "failed iteration preserves size");
        }
        list.clear();
        try {
            type.getMethod("pop").invoke(list);
            throw new AssertionError("empty pop accepted");
        } catch (InvocationTargetException error) {
            require(error.getCause() instanceof IndexOutOfBoundsException, "empty pop exception");
        }

        var deferredType = loader.loadClass(UTILITY + "DeferredArrayList");
        var deferred = (List<Object>) deferredType.getConstructor().newInstance();
        var add = deferredType.getMethod("deferredAdd", Object.class);
        var remove = deferredType.getMethod("deferredRemove", Object.class);
        var apply = deferredType.getMethod("applyChanges");
        add.invoke(deferred, "first");
        add.invoke(deferred, "second");
        require(deferred.isEmpty(), "changes are deferred");
        require(2 == ((List<?>) field(deferred, "changes").get(deferred)).size(), "queued changes");
        apply.invoke(deferred);
        require(List.of("first", "second").equals(deferred), "apply preserves insertion order");
        require(((List<?>) field(deferred, "changes").get(deferred)).isEmpty(), "queue drained");
        require(2 == ((List<?>) field(deferred, "recycledChanges").get(deferred)).size(), "changes recycled");
        remove.invoke(deferred, "first");
        require(2 == deferred.size(), "remove waits for apply");
        apply.invoke(deferred);
        require(List.of("second").equals(deferred), "deferred removal");
        System.out.println("Verified list growth, pop, iterator mutation and deferred changes");
    }

    @SuppressWarnings("unchecked")
    private static void queue(ClassLoader loader) throws Exception {
        var type = loader.loadClass(UTILITY + "FastQueue");
        var queue = (Collection<Object>) type.getConstructor().newInstance();
        for (int i = 0; i < 100; i++) {
            queue.add(i);
        }
        for (int i = 0; i < 70; i++) {
            require(queue.remove(i), "remove queue head " + i);
        }
        for (int i = 100; i < 180; i++) {
            queue.add(i);
        }
        var values = queue.toArray();
        require(110 == values.length, "queue size after wraparound");
        for (int i = 0; i < values.length; i++) {
            require(Integer.valueOf(70 + i).equals(values[i]), "queue wraparound order " + i);
        }
        var iterator = queue.iterator();
        require(Integer.valueOf(70).equals(iterator.next()), "queue iterator first");
        iterator.remove();
        require(109 == queue.size() && !queue.contains(70), "queue iterator removal");
        try {
            queue.add(null);
            throw new AssertionError("queue accepted null");
        } catch (NullPointerException expected) {
            require(109 == queue.size(), "null rejection preserves queue");
        }
        System.out.println("Verified queue growth, wraparound, iterator removal and null rejection");
    }

    private static void bufferAndPool(ClassLoader loader) throws Exception {
        var type = loader.loadClass(UTILITY + "FastByteArrayOutputStream");
        try (var output = (OutputStream) type.getConstructor(int.class).newInstance(1)) {
            output.write(7);
            output.write(new byte[]{90, 8, 9, 91}, 1, 2);
            require(3 == (int) type.getMethod("size").invoke(output), "written byte count");
            var buffer = (byte[]) field(output, "buffer").get(output);
            require(Arrays.equals(new byte[]{7, 8, 9}, Arrays.copyOf(buffer, 3)), "sliced bytes after growth");
            try {
                output.write(new byte[2], 1, 2);
                throw new AssertionError("invalid byte slice accepted");
            } catch (IndexOutOfBoundsException expected) {
                require(3 == (int) type.getMethod("size").invoke(output), "invalid write preserves count");
            }
            type.getMethod("reset").invoke(output);
            require(0 == (int) type.getMethod("size").invoke(output), "reset count");
            require(buffer == field(output, "buffer").get(output), "reset reuses buffer");
        }
        var poolType = loader.loadClass(UTILITY + "ObjectPool");
        var pool = poolType.getConstructor().newInstance();
        var free = poolType.getMethod("free", Object.class);
        var items = (Object[]) field(pool, "items").get(pool);
        require(15 == items.length, "pool capacity");
        for (int i = 0; i < items.length; i++) {
            require((boolean) free.invoke(pool, i), "pool accepts item " + i);
            require(Integer.valueOf(i).equals(items[i]), "pool stores item " + i);
        }
        require(!(boolean) free.invoke(pool, "overflow"), "full pool rejects item");
        require(15 == field(pool, "size").getInt(pool), "full pool preserves size");
        System.out.println("Verified byte buffer growth, bounds, reset and object pool capacity");
    }

    @SuppressWarnings("unchecked")
    private static void history(ClassLoader loader) throws Exception {
        var type = loader.loadClass(FRAMEWORK + "StatsHandlerTeamHistory");
        var historyType = loader.loadClass(FRAMEWORK + "StatsHandlerHistoryType");
        var itemType = loader.loadClass(FRAMEWORK + "StatsHandlerHistoryItem");
        var history = type.getConstructor().newInstance();
        var category = historyType.getEnumConstants()[0];
        var list = (List<Object>) type.getMethod("getHistoryList", historyType).invoke(history, category);
        var value = type.getMethod("getValueAtTime", historyType, int.class);
        var hasHistory = type.getMethod("hasHistory");
        require(0 == (int) value.invoke(history, category, 10), "empty history value");
        list.add(itemType.getConstructor(int.class, int.class).newInstance(10, 7));
        list.add(itemType.getConstructor(int.class, int.class).newInstance(20, 12));
        // 早于首项时原实现返回首值；两项以上且队伍有效才被视为可显示历史。
        for (int time : new int[]{-1, 10, 19}) {
            require(7 == (int) value.invoke(history, category, time), "history before next sample " + time);
        }
        for (int time : new int[]{20, 99}) {
            require(12 == (int) value.invoke(history, category, time), "history at or after last sample " + time);
        }
        require(!(boolean) hasHistory.invoke(history), "unassigned team has no displayed history");
        type.getField("teamId").setInt(history, 0);
        require((boolean) hasHistory.invoke(history), "assigned team with two samples");
        type.getMethod("initHistoryLists").invoke(history);
        require(!(boolean) hasHistory.invoke(history), "history initialization clears samples");
        require(0 == (int) value.invoke(history, category, 99), "reset history value");
        System.out.println("Verified history time boundaries, team assignment and reset");
    }

    /**
     * 验证真实具名集合和历史实现，结束后关闭隔离类加载器。
     *
     * @param args 唯一参数为重建后的 Android 命名 JAR
     * @throws Exception 类加载、反射或真实实现调用失败时抛出
     */
    public static void main(String[] args) throws Exception {
        require(args.length == 1, "Usage: AndroidCollectionsSmoke named-android.jar");
        try (var loader = new URLClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            lists(loader);
            queue(loader);
            bufferAndPool(loader);
            history(loader);
        }
    }
}
