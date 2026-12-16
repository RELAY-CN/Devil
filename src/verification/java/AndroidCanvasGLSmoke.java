import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.URLClassLoader;
import java.nio.IntBuffer;
import java.nio.file.Path;

/** 在 JVM 上验证 CanvasGL 的纹理尺寸和字形顶点缓冲，不创建 GLES 上下文。 */
public class AndroidCanvasGLSmoke {
    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    /**
     * 从命名 JAR 调用原版纹理构造器及文字顶点写入方法。
     *
     * @param args 唯一参数为重映射后的 Android JAR
     * @throws Throwable 无法调用原版方法或运行结果与预期不符时抛出
     */
    public static void main(String[] args) throws Throwable {
        require(args.length == 1, "Usage: AndroidCanvasGLSmoke named-android.jar");
        var gl = "com.corrodinggames.rts.gameFramework.canvasgl.";
        try (var loader = new URLClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            // 只解析用到的签名，避免加载引用 Android 图形类型的其他方法。
            var lookup = MethodHandles.publicLookup();
            var texture = loader.loadClass(gl + "RawTexture");
            var makeTexture = lookup.findConstructor(texture, MethodType.methodType(void.class, int.class, int.class));
            var image = makeTexture.invoke(5, 13);
            var getInt = MethodType.methodType(int.class);
            var width = lookup.findVirtual(texture, "getTextureWidth", getInt);
            var height = lookup.findVirtual(texture, "getTextureHeight", getInt);
            require((int) lookup.findVirtual(texture, "getWidth", getInt).invoke(image) == 5, "image width");
            require((int) lookup.findVirtual(texture, "getHeight", getInt).invoke(image) == 13, "image height");
            require((int) width.invoke(image) == 8 && (int) height.invoke(image) == 16, "power-of-two allocation");
            var empty = makeTexture.invoke(0, 8);
            require((int) width.invoke(empty) == 0 && (int) height.invoke(empty) == 8, "zero and exact power of two");

            var type = loader.loadClass(gl + "gltext.GlyphVertexBuffer");
            var buffer = lookup.findConstructor(type, MethodType.methodType(void.class)).invoke();
            var write = lookup.findVirtual(type, "setVertices",
                    MethodType.methodType(void.class, float[].class, int.class));
            var count = lookup.findGetter(type, "vertexCount", int.class);
            var bits = (IntBuffer) lookup.findGetter(type, "vertices", IntBuffer.class).invoke(buffer);
            float[] data = {1.25f, -4f, 0f, 1f, 7f, 2f, 0.5f, -0f};
            write.invoke(buffer, data, data.length);
            require((int) count.invoke(buffer) == 2 && bits.remaining() == data.length, "two glyph vertices");
            for (int i = 0; i < data.length; i++) {
                require(bits.get(i) == Float.floatToRawIntBits(data[i]), "vertex bits at " + i);
            }
            // 模拟渲染器读过部分数据，新一批必须重置游标并丢弃旧尾部。
            bits.position(6);
            data[0] = -3f;
            write.invoke(buffer, data, 4);
            require((int) count.invoke(buffer) == 1 && bits.position() == 0 && bits.limit() == 4, "shorter batch");
            require(bits.get(0) == Float.floatToRawIntBits(-3f), "updated first vertex");
            write.invoke(buffer, data, 0);
            require((int) count.invoke(buffer) == 0 && !bits.hasRemaining(), "empty batch");
            System.out.println("Verified texture sizes and glyph vertex data: " + args[0]);
        }
    }
}
