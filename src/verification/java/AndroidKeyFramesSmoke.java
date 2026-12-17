import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.URLClassLoader;
import java.nio.file.Path;

/** 检查原版关键帧排序、插值系数和区间外取值。 */
public class AndroidKeyFramesSmoke {
    private static void check(float expected, float actual) {
        if (expected != actual) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }

    /**
     * 在独立类加载器中调用命名 JAR 的关键帧实现。
     *
     * @param args 唯一参数为重映射后的 Android JAR
     * @throws Throwable 方法或字段缺失、原版调用失败时抛出
     */
    public static void main(String[] args) throws Throwable {
        if (args.length != 1) {
            throw new IllegalArgumentException("Usage: AndroidKeyFramesSmoke named-android.jar");
        }
        try (var loader = new URLClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            var prefix = "com.corrodinggames.rts.game.units.custom.AnimationKeyFrame";
            var track = loader.loadClass(prefix + "Set");
            var frame = loader.loadClass(prefix);
            var lookup = MethodHandles.publicLookup();
            var sample = lookup.findVirtual(track, "sampleValue", MethodType.methodType(float.class, float.class));
            var add = lookup.findVirtual(track, "addKeyFrame",
                    MethodType.methodType(void.class, float.class, float.class));
            var frames = lookup.findConstructor(track, MethodType.methodType(void.class)).invoke();
            // 首个非零时间点触发原版补零帧，随后逆序插入并检查下降区间。
            add.invoke(frames, 6f, 2f);
            add.invoke(frames, 2f, 10f);
            lookup.findVirtual(track, "compile", MethodType.methodType(void.class)).invoke(frames);
            var keys = (Object[]) lookup.findGetter(track, "keyFrames", frame.arrayType()).invoke(frames);
            if (keys.length != 3) {
                throw new AssertionError("Unexpected frame count " + keys.length);
            }
            // 原版帧类为包可见，轨道的公开接口仍用 publicLookup 检查。
            var frameLookup = MethodHandles.privateLookupIn(frame, MethodHandles.lookup());
            check(0.25f, (float) frameLookup.findGetter(frame, "inverseTimeDelta", float.class).invoke(keys[2]));
            check(-8f, (float) frameLookup.findGetter(frame, "valueDelta", float.class).invoke(keys[2]));
            check(0f, (float) sample.invoke(frames, -1f));
            check(5f, (float) sample.invoke(frames, 1f));
            check(10f, (float) sample.invoke(frames, 2f));
            check(6f, (float) sample.invoke(frames, 4f));
            check(2f, (float) sample.invoke(frames, 8f));
            System.out.println("Verified key frame sorting, interpolation and endpoints");
        }
    }
}
