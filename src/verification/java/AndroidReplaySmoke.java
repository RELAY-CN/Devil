import java.net.URLClassLoader;
import java.nio.file.Path;

/** 在未打开文件的回放引擎上核对录制、播放与停止状态。 */
public class AndroidReplaySmoke {
    private static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }

    /**
     * 验证自动保存标志对停止操作的影响和重复停止后的状态。
     *
     * @param args 唯一参数为重建后的 Android 命名 JAR
     * @throws ReflectiveOperationException 缺少名称或原版调用失败
     * @throws java.io.IOException 无法定位或关闭命名 JAR
     */
    public static void main(String[] args) throws ReflectiveOperationException, java.io.IOException {
        if (args.length != 1) {
            throw new IllegalArgumentException("Usage: AndroidReplaySmoke named-android.jar");
        }
        try (var loader = new URLClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            var engine = loader.loadClass("com.corrodinggames.rts.gameFramework.ReplayEngine");
            var replay = engine.getConstructor().newInstance();
            var stop = engine.getMethod("stopUnlessAutoSaveDone");
            var playing = engine.getMethod("isPlayingReplay");
            var recording = engine.getMethod("isRecordingReplay");
            var active = engine.getField("replayActive");
            var playback = engine.getField("isPlayingMode");
            var saved = engine.getField("autoSaveDone");
            var frame = engine.getField("lastReadCommandFrame");
            var count = engine.getField("commandsRead");
            var speed = engine.getField("playbackSpeedMultiplier");

            active.setBoolean(replay, true);
            check(true, recording.invoke(replay));
            check(false, playing.invoke(replay));
            playback.setBoolean(replay, true);
            frame.setInt(replay, 123);
            count.setInt(replay, 7);
            speed.setInt(replay, 4);

            // 已自动保存时保留播放进度，解除保护后才重置到尚未读入命令的状态。
            saved.setBoolean(replay, true);
            stop.invoke(replay);
            check(true, playing.invoke(replay));
            check(false, recording.invoke(replay));
            check(123, frame.getInt(replay));
            check(7, count.getInt(replay));
            check(4, speed.getInt(replay));
            saved.setBoolean(replay, false);
            for (int attempt = 0; attempt < 2; attempt++) {
                stop.invoke(replay);
                check(false, active.getBoolean(replay));
                check(false, playback.getBoolean(replay));
                check(false, playing.invoke(replay));
                check(false, recording.invoke(replay));
                check(-1, frame.getInt(replay));
                check(0, count.getInt(replay));
                check(1, speed.getInt(replay));
            }
            System.out.println("Verified replay modes, auto-save guard and repeated stop");
        }
    }
}
