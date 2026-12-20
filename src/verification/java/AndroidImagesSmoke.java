import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Array;
import java.net.URLClassLoader;
import java.nio.file.Path;

/** 在 JVM 上检查原版图像的内存像素、尺寸与队伍着色缓存。 */
public class AndroidImagesSmoke {
    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    /**
     * 使用独立类加载器调用不依赖设备位图的图像方法。
     *
     * @param args 唯一参数为重映射后的 Android JAR
     * @throws Throwable 声明缺失、调用失败或结果不符合预期时抛出
     */
    public static void main(String[] args) throws Throwable {
        require(args.length == 1, "Usage: AndroidImagesSmoke named-android.jar");
        var render = "com.corrodinggames.rts.gameFramework.render.";
        try (var loader = new URLClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            // 只解析所需签名，避免枚举方法时触发 android.graphics.Bitmap 的类加载。
            var image = loader.loadClass(render + "BitmapOrTexture");
            var mode = loader.loadClass("com.corrodinggames.rts.game.TeamColorMode");
            var lookup = MethodHandles.publicLookup();
            var source = lookup.findConstructor(image, MethodType.methodType(void.class)).invoke();
            var filter = lookup.findGetter(image, "filterBitmap", boolean.class);
            var setFilter = lookup.findVirtual(image, "setFilterBitmap",
                    MethodType.methodType(void.class, boolean.class));
            require(!(boolean) filter.invoke(source), "filter initially off");
            setFilter.invoke(source, true);
            require((boolean) filter.invoke(source), "enable filtering");
            setFilter.invoke(source, false);
            require(!(boolean) filter.invoke(source), "disable filtering");
            lookup.findSetter(image, "width", int.class).invoke(source, 5);
            lookup.findSetter(image, "height", int.class).invoke(source, 3);
            lookup.findVirtual(image, "computeHalfSizes", MethodType.methodType(void.class)).invoke(source);
            require((int) lookup.findGetter(image, "halfWidth", int.class).invoke(source) == 2, "half width");
            require((int) lookup.findGetter(image, "halfHeight", int.class).invoke(source) == 1, "half height");
            require((int) lookup.findVirtual(image, "getMemoryUsage", MethodType.methodType(int.class))
                    .invoke(source) == 120, "image memory estimate");

            int[] pixels = new int[15];
            lookup.findSetter(image, "pixelData", int[].class).invoke(source, pixels);
            var write = lookup.findVirtual(image, "setPixel",
                    MethodType.methodType(void.class, int.class, int.class, int.class));
            var read = lookup.findVirtual(image, "getPixel", MethodType.methodType(int.class, int.class, int.class));
            write.invoke(source, 3, 1, 0xff12ab34);
            require(pixels[8] == 0xff12ab34, "row stride");
            pixels[14] = 0x80432177;
            require((int) read.invoke(source, 4, 2) == 0x80432177, "last pixel");
            lookup.findVirtual(image, "freePixelData", MethodType.methodType(void.class)).invoke(source);
            require(lookup.findGetter(image, "pixelData", int[].class).invoke(source) == null, "release pixels");

            var cache = lookup.findVirtual(image, "setTeamImages",
                    MethodType.methodType(void.class, mode, image.arrayType()));
            var cached = lookup.findVirtual(image, "getTeamImages", MethodType.methodType(image.arrayType(), mode));
            Object[] modes = {mode.getField("pureGreen").get(null), mode.getField("hueAdd").get(null),
                    mode.getField("hueShift").get(null)};
            var variants = new Object[modes.length];
            for (int i = 0; i < modes.length; i++) {
                variants[i] = Array.newInstance(image, 10);
                cache.invoke(source, modes[i], variants[i]);
            }
            for (int i = 0; i < modes.length; i++) {
                require(cached.invoke(source, modes[i]) == variants[i], "separate cache for " + modes[i]);
            }

            var lazy = loader.loadClass(render + "BitmapOrTextureLazyColoring");
            lookup.findSetter(image, "name", String.class).invoke(source, "sample");
            var colored = lookup.findConstructor(lazy,
                    MethodType.methodType(void.class, image, int.class, mode, int.class))
                    .invoke(source, 0xff00ff00, modes[0], 7);
            require((int) lookup.findVirtual(image, "getWidth", MethodType.methodType(int.class)).invoke(colored) == 5
                    && (int) lookup.findVirtual(image, "getHeight", MethodType.methodType(int.class))
                    .invoke(colored) == 3, "copied dimensions");
            require((float) lookup.findGetter(image, "halfWidthFloat", float.class).invoke(colored) == 2.5f
                    && (float) lookup.findGetter(image, "halfHeightFloat", float.class).invoke(colored) == 1.5f,
                    "fractional center");
            var getName = lookup.findVirtual(image, "getName", MethodType.methodType(String.class));
            require("LazyColoring(7):sample".equals(getName.invoke(colored)), "lazy image name");
            System.out.println("Verified image dimensions, pixels, team caches and lazy coloring metadata: " + args[0]);
        }
    }
}
